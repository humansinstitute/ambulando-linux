package studio.otherstuff.ambulando.linux.core.artefacts

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import studio.otherstuff.ambulando.core.browser.WebContentPolicy
import studio.otherstuff.ambulando.core.transport.ConnectionFailure
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.util.concurrent.atomic.AtomicLong

/** What the Artefacts section shows. Empty whenever the account is locked. */
data class ArtefactsState(
    val viewer: ViewerAvailability = ViewerAvailability.Checking,
    /** The channel whose artefacts are listed, or null for the whole workspace. */
    val channelLabel: String? = null,
    val loaded: Boolean = false,
    val items: List<ArtefactEntry> = emptyList(),
    /** Whiteboards and System Flows here, which Linux cannot open yet. */
    val otherArtefacts: Int = 0,
    val windows: List<ArtefactWindowView> = emptyList(),
    /** The artefact being fetched before its window opens. */
    val opening: String? = null,
    val notice: String? = null,
    /** A link the person clicked inside an artefact, offered to the system browser after confirmation. */
    val externalOffer: ExternalOffer? = null,
)

sealed interface ViewerAvailability {
    data object Checking : ViewerAvailability
    data class Available(val detail: String) : ViewerAvailability
    data class Unavailable(val reason: String, val advice: String?) : ViewerAvailability
}

data class ArtefactWindowView(val windowId: String, val fileId: String, val title: String, val versionNumber: Int, val shown: Boolean)

/** A clicked HTTPS link waiting for confirmation. It lasts only while the window it came from is open. */
data class ExternalOffer(val url: String, val host: String, val artefactTitle: String, val windowId: String)

/** Opens a confirmed HTTPS link in the system browser. Returns a problem to show, or null when it was handed over. */
fun interface ExternalOpener {
    suspend fun open(url: String): String?
}

/**
 * The Artefacts section: lists the HTML artefacts of the open channel (or the
 * workspace) from local state, and opens each in its own sandboxed viewer
 * window. Every viewer window belongs to the unlocked account and the workspace
 * in front when it opened. Lock, an account change, a workspace switch and app
 * exit close them all; a viewer that stops on its own is reported and removed.
 */
class ArtefactsController(
    private val session: StateFlow<SessionState>,
    private val source: ArtefactSource,
    private val host: ArtefactHost,
    private val scope: CoroutineScope,
    private val opener: ExternalOpener,
) {
    private val _state = MutableStateFlow(ArtefactsState())
    val state: StateFlow<ArtefactsState> = _state.asStateFlow()

    /** The account and workspace windows may belong to; null while locked or with no workspace in front. */
    data class Boundary(val accountNpub: String, val workspaceBoundaryId: String)

    private class OpenWindow(val id: String, val boundary: Boundary, val fileId: String, val title: String, val version: Int, val handle: ArtefactWindowHandle) {
        @Volatile var shown = false
        @Volatile var closing = false
    }

    private val lock = Any()
    private var current: Boundary? = null
    private val windows = LinkedHashMap<String, OpenWindow>()
    private val ids = AtomicLong()
    private var listJob: Job? = null
    private var openJob: Job? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        checkViewer()
        scope.launch {
            session.map { boundaryOf(it) to it.chat?.channelId }.distinctUntilChanged().collect { (boundary, channel) ->
                onContext(boundary, channel)
            }
        }
    }

    // MARK: Viewer availability

    fun checkViewer() {
        _state.update { it.copy(viewer = ViewerAvailability.Checking) }
        scope.launch {
            val result = try {
                when (val a = host.availability()) {
                    is ArtefactHostAvailability.Available -> ViewerAvailability.Available(a.detail)
                    is ArtefactHostAvailability.Unavailable -> ViewerAvailability.Unavailable(a.reason, a.advice)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ViewerAvailability.Unavailable("The artefact viewer could not be checked.", null)
            }
            _state.update { it.copy(viewer = result) }
        }
    }

    // MARK: Boundary and list

    private fun onContext(boundary: Boundary?, channelId: String?) {
        val changed = synchronized(lock) {
            val was = current
            current = boundary
            was != boundary
        }
        if (changed) {
            // Lock, another account or another workspace: nothing from the old boundary stays open or visible.
            openJob?.cancel()
            closeWindows(reasonFor(boundary)) { it.boundary != boundary }
            _state.update { it.copy(items = emptyList(), otherArtefacts = 0, loaded = false, opening = null, externalOffer = null, notice = null, channelLabel = null) }
        }
        listJob?.cancel()
        if (boundary == null) return
        val label = channelId?.let { session.value.navigation.channel(it)?.label }
        _state.update { it.copy(channelLabel = label, loaded = false) }
        listJob = scope.launch {
            source.observe(boundary.workspaceBoundaryId, channelId).collect { list ->
                if (synchronized(lock) { current } != boundary) return@collect
                _state.update { it.copy(items = list.html, otherArtefacts = list.otherArtefacts, loaded = true) }
            }
        }
    }

    private fun reasonFor(boundary: Boundary?): String = if (boundary == null) "lock" else "workspace-changed"

    /** Refresh: ask NStack for this channel's scope files again. The list follows local state. */
    fun refresh() {
        val boundary = synchronized(lock) { current } ?: return
        val scopeId = session.value.chat?.channelId?.let { session.value.navigation.channel(it)?.scopeId }
        scope.launch {
            try {
                source.refresh(boundary.workspaceBoundaryId, scopeId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice(describe(e))
            }
        }
    }

    // MARK: Windows

    /** Fetches the saved HTML and opens it in a new sandboxed viewer window. */
    fun open(fileId: String) {
        val boundary = synchronized(lock) { current } ?: return
        val entry = _state.value.items.firstOrNull { it.fileId == fileId } ?: return
        if (_state.value.viewer !is ViewerAvailability.Available) {
            notice("The artefact viewer is not available on this computer, so nothing was opened.")
            return
        }
        synchronized(lock) { windows.values.firstOrNull { it.fileId == fileId && it.boundary == boundary && !it.closing } }?.let {
            notice("${it.title} is already open in its own window.")
            return
        }
        if (synchronized(lock) { windows.size } >= MAX_WINDOWS) {
            notice("Close an artefact window first; at most $MAX_WINDOWS can be open.")
            return
        }
        openJob?.cancel()
        _state.update { it.copy(opening = fileId, notice = null) }
        openJob = scope.launch {
            try {
                val verified = source.html(boundary.workspaceBoundaryId, fileId)
                val title = ArtefactHostPolicy.windowTitle(entry.name)
                val spec = ArtefactHostPolicy.hostSpec(title, verified.html)
                synchronized(lock) {
                    // Locked, switched or signed out while fetching: open nothing.
                    if (current != boundary) return@launch
                    val id = "w" + ids.incrementAndGet()
                    val listener = Listener(id)
                    val handle = host.open(spec, listener)
                    windows[id] = OpenWindow(id, boundary, fileId, title, verified.versionNumber, handle)
                    listener.ready()
                }
                publishWindows()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notice(describe(e))
            } finally {
                _state.update { if (it.opening == fileId) it.copy(opening = null) else it }
            }
        }
    }

    fun close(windowId: String) {
        val w = synchronized(lock) { windows[windowId] } ?: return
        w.closing = true
        withdrawOffer(windowId)
        w.handle.close()
    }

    /** A link offer never outlives the window it came from. */
    private fun withdrawOffer(windowId: String) {
        _state.update { if (it.externalOffer?.windowId == windowId) it.copy(externalOffer = null) else it }
    }

    /** Closes every viewer window, for example on app exit. Blocks until each has been asked to close. */
    fun closeAll(reason: String = "exit") {
        closeWindows(reason) { true }
    }

    private fun closeWindows(@Suppress("UNUSED_PARAMETER") reason: String, which: (OpenWindow) -> Boolean) {
        val targets = synchronized(lock) { windows.values.filter(which).onEach { it.closing = true } }
        targets.forEach { withdrawOffer(it.id); runCatching { it.handle.close() } }
        if (targets.isNotEmpty()) publishWindows()
    }

    private fun publishWindows() {
        val views = synchronized(lock) {
            windows.values.filter { !it.closing && it.boundary == current }.map { ArtefactWindowView(it.id, it.fileId, it.title, it.version, it.shown) }
        }
        _state.update { it.copy(windows = views) }
    }

    private inner class Listener(private val id: String) : ArtefactWindowListener {
        private val early = mutableListOf<ArtefactHostEvent>()
        private var registered = false

        /** Events can arrive before the window is registered; replay them once it is. Called under [lock]. */
        fun ready() {
            registered = true
            val pending = synchronized(early) { early.toList().also { early.clear() } }
            pending.forEach { handle(it) }
        }

        override fun onEvent(event: ArtefactHostEvent) {
            if (!registered) {
                synchronized(early) { if (!registered) { early += event; return } }
            }
            handle(event)
        }

        private fun handle(event: ArtefactHostEvent) {
            val w = synchronized(lock) { windows[id] } ?: return
            when (event) {
                ArtefactHostEvent.Loaded -> { w.shown = true; publishWindows() }
                is ArtefactHostEvent.NavigationRefused -> offer(w, event.url, event.userGesture)
                is ArtefactHostEvent.PopupRefused -> offer(w, event.url, userGesture = false)
                ArtefactHostEvent.WebProcessTerminated -> notice("The page in ${w.title} stopped. Its window was closed; open it again to retry.")
                is ArtefactHostEvent.Failed -> notice("${w.title} could not be shown: ${event.message}")
                else -> Unit
            }
        }

        override fun onExit(exit: ArtefactHostExit) {
            val w = synchronized(lock) { windows.remove(id) } ?: return
            val expected = w.closing || exit.requested || exit.lastClosedReason == "window"
            if (!expected && (exit.code ?: 1) != 0) notice("The viewer for ${w.title} stopped unexpectedly. Nothing else was affected.")
            withdrawOffer(id)
            publishWindows()
        }
    }

    /** Only a link the person clicked, and only plain HTTPS, is offered; the latest click replaces an older offer. */
    private fun offer(w: OpenWindow, url: String, userGesture: Boolean) {
        if (!userGesture || w.boundary != synchronized(lock) { current }) return
        val safe = ArtefactHostPolicy.refused(url).offerExternal ?: return
        val host = runCatching { java.net.URI(safe).host }.getOrNull() ?: return
        _state.update { it.copy(externalOffer = ExternalOffer(safe, host, w.title, w.id)) }
    }

    fun dismissExternal() { _state.update { it.copy(externalOffer = null) } }

    /** The person confirmed: hand the link to the system browser. */
    fun openExternal() {
        val offer = _state.value.externalOffer ?: return
        _state.update { it.copy(externalOffer = null) }
        val url = WebContentPolicy.launchURL(offer.url)?.toString() ?: return
        scope.launch {
            val problem = try { opener.open(url) } catch (e: CancellationException) { throw e } catch (e: Exception) { "The browser could not be opened." }
            if (problem != null) notice(problem)
        }
    }

    fun clearNotice() { _state.update { it.copy(notice = null) } }

    private fun notice(text: String) { _state.update { it.copy(notice = text) } }

    companion object {
        const val MAX_WINDOWS = 8

        fun boundaryOf(state: SessionState): Boundary? {
            val npub = (state.identity as? IdentityView.Unlocked)?.npub ?: return null
            val workspace = state.activeWorkspaceId ?: return null
            return Boundary(npub, workspace)
        }

        fun describe(e: Throwable): String = when (e) {
            is ArtefactProblem -> e.message.orEmpty()
            is IllegalArgumentException -> "This artefact cannot be opened here."
            else -> studio.otherstuff.ambulando.linux.core.session.LinuxSession.describe(e)
        }
    }
}
