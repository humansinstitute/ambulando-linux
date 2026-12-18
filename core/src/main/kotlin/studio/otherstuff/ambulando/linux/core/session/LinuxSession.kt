package studio.otherstuff.ambulando.linux.core.session

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import studio.otherstuff.ambulando.core.chat.MentionCodec
import studio.otherstuff.ambulando.core.chat.catchUpChannel
import studio.otherstuff.ambulando.core.chat.refreshThread
import studio.otherstuff.ambulando.core.context.WorkContext
import studio.otherstuff.ambulando.core.crypto.IdentityError
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.crypto.IdentityState
import studio.otherstuff.ambulando.core.crypto.VaultReadProblem
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.store.ChatTarget
import studio.otherstuff.ambulando.core.store.ConnectionRecord
import studio.otherstuff.ambulando.core.store.ConversationFilter
import studio.otherstuff.ambulando.core.store.ConversationInvalidation
import studio.otherstuff.ambulando.core.store.ConversationQuery
import studio.otherstuff.ambulando.core.store.ConversationRow
import studio.otherstuff.ambulando.core.store.conversations
import studio.otherstuff.ambulando.core.store.Draft
import studio.otherstuff.ambulando.core.store.FlaggedTable
import studio.otherstuff.ambulando.core.store.LocalStore
import studio.otherstuff.ambulando.core.store.OutboxRemoval
import studio.otherstuff.ambulando.core.store.OutboxState
import studio.otherstuff.ambulando.core.store.outboxItem
import studio.otherstuff.ambulando.core.store.ScreenInvalidation
import studio.otherstuff.ambulando.core.store.StoreTable
import studio.otherstuff.ambulando.core.store.WorkspaceStorePool
import studio.otherstuff.ambulando.core.store.captureDraft
import studio.otherstuff.ambulando.core.store.channelFeed
import studio.otherstuff.ambulando.core.store.connections
import studio.otherstuff.ambulando.core.store.draft
import studio.otherstuff.ambulando.core.store.isAccessRemoved
import studio.otherstuff.ambulando.core.store.liveQuery
import studio.otherstuff.ambulando.core.store.outbox
import studio.otherstuff.ambulando.core.store.people
import studio.otherstuff.ambulando.core.store.saveDraft
import studio.otherstuff.ambulando.core.store.setState
import studio.otherstuff.ambulando.core.store.state
import studio.otherstuff.ambulando.core.store.thread
import studio.otherstuff.ambulando.core.store.threadMessages
import studio.otherstuff.ambulando.core.sync.SyncEngine
import studio.otherstuff.ambulando.core.sync.SyncPriority
import studio.otherstuff.ambulando.core.sync.WorkspaceSync
import studio.otherstuff.ambulando.core.transport.ConnectionFailure
import studio.otherstuff.ambulando.core.transport.DiagnosticsLog
import studio.otherstuff.ambulando.core.transport.EventStreamTransport
import studio.otherstuff.ambulando.core.transport.HttpTransport
import studio.otherstuff.ambulando.core.transport.MessageRecord
import studio.otherstuff.ambulando.core.transport.ObservedTransport
import studio.otherstuff.ambulando.core.transport.TowerOrigin
import studio.otherstuff.ambulando.core.workspaces.NavSnapshot
import studio.otherstuff.ambulando.core.workspaces.RuntimeEnvironment
import studio.otherstuff.ambulando.core.workspaces.WorkspaceCatalog
import studio.otherstuff.ambulando.core.workspaces.WorkspaceListing
import studio.otherstuff.ambulando.core.workspaces.WorkspacePreferences
import studio.otherstuff.ambulando.core.workspaces.WorkspaceRuntime
import studio.otherstuff.ambulando.core.workspaces.WorkspaceRuntimes
import studio.otherstuff.ambulando.linux.core.workspace.TabKey
import studio.otherstuff.ambulando.linux.core.workspace.WorkspaceLayout
import java.io.File
import kotlin.coroutines.AbstractCoroutineContextElement
import kotlin.coroutines.CoroutineContext

/**
 * What a session needs from the computer it runs on. Production passes the
 * keyring-backed identity and real HTTPS transports; tests pass fixtures.
 */
class SessionEnvironment(
    /** The private data directory (XDG data home), holding the catalog and one partition per workspace. */
    val dataDirectory: File,
    val identity: IdentityService,
    val transport: HttpTransport,
    val events: EventStreamTransport,
    /** Reports whether the desktop keyring answers; never reads a secret. Null when the caller does not check. */
    val keyringStatus: (suspend () -> KeyringView)? = null,
    /** Where composer staging work resumes (the UI dispatcher in the app, a test dispatcher in tests). */
    val mainDispatcher: CoroutineDispatcher,
)

/**
 * The account and its workspaces on this computer: identity, NStack
 * connections, the enabled workspace runtimes and the open conversation.
 *
 * It reuses Android `core` as it is: [IdentityService] for the PIN vault and
 * trusted-device session, [WorkspaceRuntimes] for one isolated partition and
 * sync lifecycle per workspace boundary, the durable outbox for sends and the
 * event stream for live updates. This class only decides what is in front and
 * projects local state into [SessionState]. Behaviour follows the Mac app:
 * startup restores the unlocked session and the workspace, opens Home, and
 * offers the conversation left open rather than reopening it.
 *
 * **Lock gate.** While the identity is not unlocked the session is *sealed*:
 * [state] holds only the identity and keyring status, and nothing read from a
 * workspace is published. [lock] seals at once on the caller's thread, without
 * waiting for the command lane, so a stalled network request cannot delay it.
 * Every command and observer carries the gate epoch it started under; a result
 * that arrives after a Lock (or after a later unlock) is discarded instead of
 * published or written. Unlock returns to the workspace and conversation that
 * were in front, with its live updates and the draft typed there.
 *
 * **Tabs and the thread panel.** The workspace in front has conversation tabs
 * ([WorkspaceLayout], saved by ID inside that workspace's own partition) and
 * a channel tab may show one of its threads in a panel beside it. This session
 * stays the only owner: one observer for the conversation in front and one for
 * the panel; tabs not in front run no queries. Each conversation keeps its own
 * draft, whichever composer it was typed in.
 */
class LinuxSession(private val env: SessionEnvironment, private val scope: CoroutineScope) {
    private val _state = MutableStateFlow(SessionState())
    val state: StateFlow<SessionState> = _state.asStateFlow()

    private val identity: IdentityService get() = env.identity
    private val storeDirectory = File(env.dataDirectory, "store")
    val catalog = LocalStore(storeDirectory)
    private val diagnostics = DiagnosticsLog(file = File(env.dataDirectory, "diagnostics/connection.json"))
    private val engine = SyncEngine(maxConcurrent = 4, reservedForeground = 1, maxPerGroup = 3, retryEvent = diagnostics::retry)
    private val transport = ObservedTransport(env.transport, diagnostics)
    private val catalogSync = WorkspaceSync(catalog, engine, identity, transport)
    private val pool = WorkspaceStorePool(catalog, File(storeDirectory, "Workspaces"))
    val runtimes = WorkspaceRuntimes(catalog, pool) { hook ->
        RuntimeEnvironment(
            engine, identity, transport, env.events, transfers = null,
            attachmentsStaging = File(env.dataDirectory, "attachments"),
            uploadsStaging = File(env.dataDirectory, "uploads"),
            composerStaging = File(env.dataDirectory, "composer-uploads"),
            // Public profiles come from Nostr relays; Linux does not contact relays in this build.
            profileSource = null,
            mainDispatcher = env.mainDispatcher,
            discovery = hook,
        )
    }

    /** One lane for commands that change identity, connections or what is in front. Lock never waits for it. */
    private val lane = Mutex()
    /** Orders draft writes before draft reads, so a conversation reopened at once shows the text just typed in it. */
    private val draftLock = Mutex()

    /** Guards [sealed], [epoch], [returnPoint] and [pendingDraft] transitions. */
    private val gate = Any()
    /** True while the identity is not unlocked: nothing from a workspace is published. */
    @Volatile private var sealed = true
    /** Raised by every lock and unlock; work started under an older epoch publishes and writes nothing. */
    @Volatile private var epoch = 0L
    /** The command holding [lane], cancelled by [lock]. */
    @Volatile private var running: Job? = null
    /** IDs only: where the person was when they locked, so unlock returns there. */
    private var returnPoint: ReturnPoint? = null
    /** Composer text not yet saved (the debounce is running). Saved before any switch, send, lock or close. */
    private var pendingDraft: PendingDraft? = null

    private var listings: List<WorkspaceListing> = emptyList()
    private var preferences = WorkspacePreferences()
    private var catalogJob: Job? = null
    private var navigationJob: Job? = null
    private var conversationJob: Job? = null
    /** Observes the thread in the panel beside the conversation in front. */
    private var panelJob: Job? = null
    /** Observes the conversation inbox of the workspace in front. */
    private var inboxJob: Job? = null
    /** Observes the Chat inbox search, while it has a query. */
    private var searchJob: Job? = null
    /** The tabs of the workspace in front. Replaced (never mutated) on the command lane; read by observers. */
    @Volatile private var layout = WorkspaceLayout()
    private var statusJob: Job? = null
    private var draftJob: Job? = null
    /** The background half of the last [lock]: pause, revoke the session key, lock the identity. */
    @Volatile private var lockJob: Job? = null
    /** Startup opens Home and offers the saved conversation; later workspace switches restore it directly. */
    private var startupOffered = false

    private val signer: String? get() = (_state.value.identity as? IdentityView.Unlocked)?.npub
        ?: (_state.value.identity as? IdentityView.Locked)?.npub

    // MARK: Startup and identity

    /** Reads the vault and the trusted-device session, then restores connections and workspaces from local state. */
    fun start() = command(showWorking = false, whileSealed = true) {
        watchStatus()
        env.keyringStatus?.let { probe -> val keyring = probe(); _state.update { it.copy(keyring = keyring) } }
        enter(identity.refreshAvailability(), resume = false)
    }

    /** Imports an existing Nostr key, sealed with a PIN. Refuses to replace another account's local data. */
    fun importIdentity(nsec: String, pin: String, confirm: String) = command(whileSealed = true) {
        if (pin != confirm) throw UserProblem("The PINs do not match.")
        val retained = catalog.reader.connections().map { it.signerNpub }.distinct()
        val required = retained.singleOrNull()
        if (retained.size > 1) throw UserProblem("This computer holds data for several accounts. Remove it before importing another key.")
        enter(identity.importIdentity(nsec.trim(), pin, required), resume = false)
    }

    fun unlock(pin: String) = command(whileSealed = true) {
        enter(identity.unlock(pin), resume = true)
    }

    /**
     * Lock (Mac ⇧⌘L). Takes effect at once, whatever is running: the session
     * is sealed and [state] cleared to the lock screen before this returns. The
     * running command is cancelled and its late results are discarded. Then,
     * in the background, every workspace pauses, the session key is revoked
     * and the identity is locked, so the PIN is needed again. The draft being
     * typed is saved to its conversation first.
     */
    fun lock(): Job {
        val draft: PendingDraft?
        val sealedAt: Long
        synchronized(gate) {
            val npub = signer
            sealed = true
            sealedAt = ++epoch
            draft = takePendingDraft()
            val s = _state.value
            s.activeWorkspaceId?.let { active ->
                returnPoint = ReturnPoint(active, s.chat?.let { Front.Conversation(it.channelId, it.threadId) } ?: s.resume?.let { Front.Offer(it) } ?: Front.None)
            }
            _state.update { sealedView(it, npub) }
        }
        running?.cancel()
        navigationJob?.cancel(); conversationJob?.cancel(); panelJob?.cancel(); inboxJob?.cancel(); searchJob?.cancel()
        return scope.launch {
            // Revocation first: the session key must be gone (or blocked by its marker) even if the app quits now.
            identity.lock()
            draft?.let { saveDraft(it) }
            runtimes.pauseAll()
            engine.cancelAll()
            val locked = identity.state()
            val incomplete = identity.revocationIncomplete()
            synchronized(gate) {
                if (epoch != sealedAt) return@synchronized
                (locked as? IdentityState.Locked)?.let { l -> _state.update { it.copy(identity = IdentityView.Locked(l.npub)) } }
                if (incomplete) _state.update { it.copy(notice = "Locked. The desktop keyring could not delete the saved session; it stays blocked and deletion is retried.") }
            }
        }.also { lockJob = it }
    }

    /**
     * Publishes an identity result. An unlocked identity opens the gate and the
     * workspaces again, unless a Lock arrived while it was being read: then the
     * Lock wins and the identity is locked again.
     */
    private suspend fun enter(result: IdentityState, resume: Boolean) {
        val issued = ticket() ?: epoch
        if (result !is IdentityState.Unlocked) {
            val view = identityView(result)
            synchronized(gate) { if (epoch == issued) _state.update { it.copy(identity = view) } }
            return
        }
        val opened: Long? = synchronized(gate) {
            if (epoch != issued) null else {
                sealed = false
                _state.update { it.copy(identity = IdentityView.Unlocked(result.npub)) }
                ++epoch
            }
        }
        if (opened == null) {
            identity.lock()
            return
        }
        withContext(Ticket(opened)) {
            restore()
            returnToWhereLocked()
            if (resume) resumeEnabled()
        }
    }

    private suspend fun identityView(state: IdentityState): IdentityView = when (state) {
        IdentityState.None -> IdentityView.None
        IdentityState.Unavailable -> IdentityView.Unavailable(
            when (identity.vaultProblem()) {
                VaultReadProblem.DAMAGED -> "The identity file on this computer could not be read. It has been kept as it is."
                else -> "Your identity is on this computer but cannot be read right now."
            },
        )
        is IdentityState.Locked -> IdentityView.Locked(state.npub)
        is IdentityState.Unlocked -> IdentityView.Unlocked(state.npub)
    }

    /** What the lock screen may know: who is locked and whether the keyring answers. Nothing from a workspace. */
    private fun sealedView(s: SessionState, npub: String?) = SessionState(
        identity = npub?.let { IdentityView.Locked(it) } ?: s.identity,
        keyring = s.keyring,
    )

    // MARK: Connections and workspaces

    /**
     * Connects to an NStack by address. Linux uses the typed Flight Deck PG
     * contract, as Android does whenever the descriptor does not offer only the
     * newer core workspace contract. The account then lists the workspaces it
     * belongs to.
     */
    fun connect(address: String) = command {
        val npub = (identity.state() as? IdentityState.Unlocked)?.npub ?: throw IdentityError.Locked
        val origin = try { TowerOrigin(address.trim()) } catch (e: Exception) {
            throw UserProblem("Enter the NStack address, for example https://nstack.example.")
        }
        show { it.copy(connect = ConnectView.Checking(origin.url)) }
        try {
            val descriptor = catalogSync.checkDescriptor(origin)
            val capabilities = descriptor.tower?.capabilities.orEmpty()
            // As on Android: a backend that offers only the newer core workspace contract is not the typed path.
            if (CORE_WORKSPACES in capabilities && FLIGHTDECK_PG !in capabilities) {
                throw UserProblem("This NStack offers only the newer workspace setup ($CORE_WORKSPACES), which Ambulando for Linux does not support yet.")
            }
            ensureCurrent()
            val existing = catalog.reader.connections().firstOrNull { it.origin == origin.url && it.signerNpub == npub }
            if (existing == null) WorkspaceCatalog.prepareExplicitConnection(catalog)
            val connection = existing ?: catalogSync.connect(origin)
            ensureCurrent()
            startCatalogObserver()
            runtimes.discover(connection, SyncPriority.USER, true)
            show { it.copy(connect = ConnectView.Checking(origin.url)) }
            awaitDiscovery(connection)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            show { it.copy(connect = ConnectView.Failed(origin.url, describe(e))) }
            throw e
        }
    }

    /** Asks the server for the account's workspace list again (Mac "Check again"). */
    fun checkAgain(connectionId: String) = command {
        val connection = catalog.reader.connections().firstOrNull { it.id == connectionId } ?: return@command
        runtimes.discover(connection, SyncPriority.USER, true)
        awaitDiscovery(connection)
    }

    fun dismissConnect() { _state.update { it.copy(connect = ConnectView.Idle) } }

    private suspend fun awaitDiscovery(connection: ConnectionRecord) {
        val key = WorkspaceSync.discoverKey(connection.id)
        while (true) {
            val snapshot = engine.snapshot()
            if (key !in snapshot.running && key !in snapshot.queued) {
                snapshot.errors[key]?.let { throw UserProblem(it) }
                break
            }
            delay(50)
        }
        ensureCurrent()
        applyListings()
        val server = serverName(connection.origin)
        val mine = listings.filter { it.connection.id == connection.id && !it.workspace.accessRemoved }
        show {
            it.copy(connect = if (mine.isEmpty()) ConnectView.NoWorkspaces(connection.id, server, connection.signerNpub) else ConnectView.Connected(connection.id, server))
        }
        // One workspace: open it, as choosing it would. Several: the person chooses.
        if (mine.size == 1 && _state.value.activeWorkspaceId == null) openWorkspaceLocked(mine.single().id)
    }

    /** Enables (if needed) and brings a workspace to the front. Other enabled workspaces keep syncing. */
    fun openWorkspace(boundaryId: String) = command { openWorkspaceLocked(boundaryId) }

    private suspend fun openWorkspaceLocked(boundaryId: String) {
        val listing = listings.firstOrNull { it.id == boundaryId } ?: throw UserProblem("That workspace is no longer listed.")
        ensureCurrent()
        if (boundaryId !in preferences.enabled) {
            preferences = preferences.withEnabled(boundaryId, true)
            WorkspaceCatalog.save(catalog, preferences)
        }
        val runtime = ensureRuntime(listing) ?: return
        activate(runtime, Front.Saved)
        publishWorkspaces()
    }

    /** Pauses a workspace on this computer; its data stays and it can be opened again. */
    fun pauseWorkspace(boundaryId: String) = command {
        preferences = preferences.withEnabled(boundaryId, false)
        WorkspaceCatalog.save(catalog, preferences)
        runtimes.disable(boundaryId)
        if (_state.value.activeWorkspaceId == boundaryId) clearActive()
        chooseFallback()
        publishWorkspaces()
    }

    private suspend fun restore() {
        val npub = signer ?: return
        if (sealed) return
        if (catalog.reader.connections().none { it.signerNpub == npub }) {
            publishWorkspaces()
            return
        }
        startCatalogObserver()
        // Unlock returns to where the person locked; only a cold start chooses the workspace in front.
        applyListings(chooseFront = synchronized(gate) { returnPoint == null })
        catalog.reader.connections().filter { it.signerNpub == npub }.forEach { runtimes.discover(it, SyncPriority.VISIBLE, false) }
    }

    /** After unlock: the workspace, conversation (or offer) that was in front when the person locked. */
    private suspend fun returnToWhereLocked() {
        val back = synchronized(gate) { returnPoint.also { returnPoint = null } } ?: return
        val listing = listings.firstOrNull { it.id == back.boundaryId && it.id in preferences.enabled }
        val runtime = listing?.let { ensureRuntime(it) }
        if (runtime == null) chooseFallback() else activate(runtime, back.front)
        publishWorkspaces()
    }

    private fun startCatalogObserver() {
        if (catalogJob?.isActive == true) return
        catalogJob = scope.launch {
            catalog.liveQuery({ it.table == StoreTable.WORKSPACES || it.table == StoreTable.CONNECTIONS }) {
                WorkspaceCatalog.listings(catalog, signer)
            }.collect {
                lane.withLock {
                    if (sealed) return@withLock
                    withContext(Ticket(epoch)) { runCatching { applyListings() } }
                }
            }
        }
    }

    /** Catalog listings → enabled runtimes and (unless [chooseFront] is false) the workspace in front. */
    private suspend fun applyListings(chooseFront: Boolean = true) {
        val npub = signer ?: return
        ensureCurrent()
        listings = WorkspaceCatalog.listings(catalog, npub)
        var prefs = WorkspaceCatalog.preferences(catalog)
        if (prefs == null && listings.isNotEmpty()) {
            prefs = WorkspaceCatalog.initialPreferences(catalog, listings)
            WorkspaceCatalog.save(catalog, prefs)
        }
        preferences = prefs ?: WorkspacePreferences()
        for (listing in listings) if (listing.id in preferences.enabled) ensureRuntime(listing)
        val active = _state.value.activeWorkspaceId
        if (chooseFront && (active == null || active !in preferences.enabled || listings.none { it.id == active })) chooseFallback()
        publishWorkspaces()
    }

    private suspend fun ensureRuntime(listing: WorkspaceListing): WorkspaceRuntime? = try {
        ensureCurrent()
        runtimes.enable(listing.connection, listing.workspace)
    } catch (e: Exception) {
        if (e is CancellationException) throw e
        show { it.copy(notice = "Could not open ${listing.workspace.label} safely: ${describe(e)}") }
        null
    }

    private suspend fun chooseFallback() {
        val saved = WorkspaceCatalog.selected(catalog)
        val enabled = preferences.sorted(listings.map { it.id }).filter { it in preferences.enabled }
        val next = enabled.firstOrNull { it == saved } ?: enabled.firstOrNull()
        val runtime = next?.let { runtimes.runtime(it) }
        if (runtime != null) activate(runtime, if (startupOffered) Front.Saved else Front.OfferSaved) else clearActive()
    }

    private suspend fun publishWorkspaces() {
        val ordered = preferences.sorted(listings.map { it.id }).mapNotNull { id -> listings.firstOrNull { it.id == id } }
        val connections = listings.map { it.connection }.distinctBy { it.id }
        show { s ->
            s.copy(
                connections = connections.map { ConnectionView(it.id, it.origin, serverName(it.origin)) },
                workspaces = ordered.map { l ->
                    WorkspaceView(l.id, l.connection.id, l.workspace.id, l.workspace.label, serverName(l.connection.origin), l.id in preferences.enabled, l.workspace.accessRemoved)
                },
            )
        }
    }

    private suspend fun clearActive() {
        flushDraft()
        navigationJob?.cancel(); conversationJob?.cancel(); panelJob?.cancel(); inboxJob?.cancel(); searchJob?.cancel()
        layout = WorkspaceLayout()
        show {
            it.copy(
                activeWorkspaceId = null, navigation = NavigationView(), chat = null, conversation = ConversationView(), draft = "", resume = null,
                tabs = emptyList(), panel = null, inbox = InboxView(), inboxSearch = null, viewerName = null,
            )
        }
    }

    /**
     * Puts [runtime] in front. Navigation is read from its partition first, so
     * the sidebar shows cached channels at once; sync runs behind it. [front]
     * says which conversation opens (or is offered) in it.
     */
    private suspend fun activate(runtime: WorkspaceRuntime, front: Front) {
        ensureCurrent()
        val boundary = runtime.boundary
        if (_state.value.activeWorkspaceId == boundary.id && navigationJob?.isActive == true) return
        flushDraft()
        conversationJob?.cancel(); panelJob?.cancel(); searchJob?.cancel()
        val saved = WorkContext.decode(runtime.store.reader.state(WorkContext.stateKey(runtime.connection.id, runtime.workspace.id)))
        val savedThread = runtime.store.reader.state(threadStateKey(runtime))
        val first = NavSnapshot.load(runtime.store, runtime.connection, runtime.workspace)
        val navigation = navigationView(first)
        // This workspace's own tabs, checked against its channels; another workspace's tabs never carry over.
        val restoredLayout = (WorkspaceLayout.decode(runtime.store.reader.state(layoutStateKey(runtime))) ?: WorkspaceLayout())
            .validated { id -> !navigation.loaded || navigation.channel(id) != null }
        val restoredTitles = threadTitles(runtime, restoredLayout)
        ensureCurrent()
        layout = restoredLayout
        show {
            it.copy(
                activeWorkspaceId = boundary.id, navigation = navigation, chat = null, conversation = ConversationView(), draft = "", resume = null,
                tabs = tabViews(runtime, navigation, restoredLayout, null, restoredTitles), panel = null,
                inbox = InboxView(), inboxSearch = null, viewerName = null,
            )
        }
        WorkspaceCatalog.saveSelected(catalog, boundary.id)
        observeNavigation(runtime)
        observeInbox(runtime)
        val savedChannel = saved?.channelId?.let { navigation.channel(it) }
        val savedTab = restoredLayout.activeTab?.takeIf { navigation.channel(it.channelId) != null }
        when (front) {
            Front.Saved -> when {
                savedTab != null -> openConversation(runtime, savedTab.channelId, savedTab.threadId)
                savedChannel != null -> openConversation(runtime, savedChannel.id, savedThread)
            }
            // Cold start: Home, with the conversation offered (Mac startup recovery).
            Front.OfferSaved -> if (savedChannel != null) show { it.copy(resume = ResumeOffer(runtime.workspace.id, savedChannel.id, savedChannel.label, savedThread)) }
            is Front.Conversation -> openConversation(runtime, front.channelId, front.threadId)
            is Front.Offer -> if (navigation.channel(front.offer.channelId) != null) show { it.copy(resume = front.offer) }
            Front.None -> Unit
        }
        startupOffered = true
        refresh(runtime)
    }

    private suspend fun observeNavigation(runtime: WorkspaceRuntime) {
        navigationJob?.cancel()
        val ticket = ticket()
        navigationJob = scope.launch {
            runtime.store.liveQuery(ScreenInvalidation.navSnapshot(runtime.workspace.id)) {
                NavSnapshot.load(runtime.store, runtime.connection, runtime.workspace)
            }.collect { snapshot ->
                val view = navigationView(snapshot)
                val current = layout
                val tabs = tabViews(runtime, view, current, _state.value.chat, threadTitles(runtime, current))
                publish(ticket) { s ->
                    if (s.activeWorkspaceId != runtime.boundary.id) return@publish s
                    val chat = s.chat?.let { c -> view.channel(c.channelId)?.let { c.copy(channelLabel = it.label) } ?: c }
                    val panel = s.panel?.let { p -> view.channel(p.target.channelId)?.let { p.copy(target = p.target.copy(channelLabel = it.label)) } ?: p }
                    // A tab whose channel is no longer listed is not shown (access removed, channel deleted).
                    s.copy(navigation = view, chat = chat, panel = panel, tabs = tabs.map { t -> t.copy(active = chat?.let { c -> t.key == TabKey(c.channelId, c.threadId) } == true) })
                }
            }
        }
    }

    /**
     * The workspace's conversations, newest first, from the same local conversation index as the Mac and Android Chat
     * inbox (Android `core` `conversations`). Deleted and removed records are excluded there; unread comes from the
     * stored view states. The viewer's own name is read with it, for the Deck greeting.
     */
    private suspend fun observeInbox(runtime: WorkspaceRuntime) {
        inboxJob?.cancel()
        val ticket = ticket()
        inboxJob = scope.launch {
            runtime.store.liveQuery({ it.table in ConversationInvalidation.rows || it.table == StoreTable.MEMBERS }) {
                val names = runtime.store.reader.people(runtime.connection.id, runtime.workspace.id).names
                inboxRows(runtime, query = "", filter = ConversationFilter.ALL) to names[runtime.connection.signerNpub]
            }.collect { (rows, me) ->
                publish(ticket) { s ->
                    if (s.activeWorkspaceId != runtime.boundary.id) s
                    else s.copy(inbox = InboxView(loaded = true, rows = rows), viewerName = studio.otherstuff.ambulando.core.profiles.PersonNamePolicy.usable(me))
                }
            }
        }
    }

    /**
     * Searches the downloaded conversations of the workspace in front (Mac "Search chats": words, quoted phrases,
     * `title:` and `body:`). A blank [query] ends the search. Only local history is searched.
     */
    fun searchConversations(query: String) {
        if (sealed) return
        val runtime = activeRuntime() ?: return
        searchJob?.cancel()
        val text = query.trim()
        if (text.isEmpty()) {
            _state.update { s -> if (sealed) s else s.copy(inboxSearch = null) }
            return
        }
        val problem = ConversationQuery.parse(text).error
        _state.update { s -> if (sealed) s else s.copy(inboxSearch = InboxSearchView(text, loaded = problem != null, problem = problem)) }
        if (problem != null) return
        val issued = epoch
        searchJob = scope.launch {
            runtime.store.liveQuery({ it.table in ConversationInvalidation.rows }) {
                inboxRows(runtime, text, ConversationFilter.ALL)
            }.collect { rows ->
                publish(issued) { s ->
                    if (s.activeWorkspaceId != runtime.boundary.id || s.inboxSearch?.query != text) s
                    else s.copy(inboxSearch = InboxSearchView(text, loaded = true, rows = rows))
                }
            }
        }
    }

    private suspend fun inboxRows(runtime: WorkspaceRuntime, query: String, filter: ConversationFilter): List<ConversationSummaryView> {
        val w = runtime.workspace.id
        val snapshot = NavSnapshot.load(runtime.store, runtime.connection, runtime.workspace)
        val channels = snapshot.groups.flatMap { g -> g.channels.map { it.id to (snapshot.label(it) to g.isDirectMessages) } }.toMap()
        if (channels.isEmpty()) return emptyList()
        val names = runtime.store.reader.people(runtime.connection.id, w).names
        val me = runtime.connection.signerNpub
        return runtime.store.reader.conversations(w, channels.keys, me, query, filter).map { row ->
            summaryView(row, channels[row.channelId], names, me)
        }
    }

    private fun summaryView(row: ConversationRow, channel: Pair<String, Boolean>?, names: Map<String, String>, me: String): ConversationSummaryView {
        // Labels pair with senders only when each sender has one label; otherwise names come from the people directory.
        val labels = row.participants.takeIf { it.size == row.participantNpubs.size }
        val people = row.participantNpubs.mapIndexed { i, npub -> npub to labels?.get(i).orEmpty() }.map { (npub, label) ->
            when {
                npub == me -> "You"
                names[npub] != null -> names.getValue(npub)
                label.isNotBlank() && label != npub -> label
                else -> shortNpub(npub)
            }
        }.ifEmpty { row.participants.map { if (it.startsWith("npub1")) shortNpub(it) else it } }
        return ConversationSummaryView(
            id = row.id, threadId = row.threadId, channelId = row.channelId,
            channelLabel = channel?.first ?: "Conversation", directMessage = channel?.second == true,
            title = firstLine(MentionCodec.plain(row.title)).ifBlank { "Conversation" },
            participants = people.distinct().take(4), replyCount = row.replyCount,
            excerpt = firstLine(MentionCodec.plain(row.excerpt)),
            latestAt = row.latestAt, unread = row.unread, mine = row.mine,
        )
    }

    private fun navigationView(snapshot: NavSnapshot) = NavigationView(
        loaded = snapshot.loaded,
        groups = snapshot.groups.map { group ->
            ScopeView(
                group.scope.id, group.scope.name, group.isDirectMessages,
                group.channels.map { ChannelView(it.id, it.scopeId, snapshot.label(it), it.id in snapshot.unread) },
            )
        },
    )

    // MARK: Conversation

    /**
     * Opens a channel of the workspace in front (its channel-level
     * conversation). Its existing tab comes to the front; otherwise it opens in
     * the tab in front, or in a new tab when [newTab] is true.
     */
    fun openChannel(channelId: String, newTab: Boolean = false) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        openConversation(runtime, channelId, null, if (newTab) Placement.NewTab else Placement.Here)
    }

    /** Opens a thread of the open channel in place of the channel, in the same tab. */
    fun openThread(threadId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val channelId = _state.value.chat?.channelId ?: return@command
        openConversation(runtime, channelId, threadId)
    }

    /** Back from a thread to its channel. */
    fun closeThread() = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val channelId = _state.value.chat?.channelId ?: return@command
        openConversation(runtime, channelId, null)
    }

    /** Accepts the startup offer and opens the saved conversation. */
    fun resume() = command(showWorking = false) {
        val offer = _state.value.resume ?: return@command
        val runtime = activeRuntime() ?: return@command
        if (runtime.workspace.id != offer.workspaceId) return@command
        openConversation(runtime, offer.channelId, offer.threadId)
    }

    fun dismissResume() { _state.update { it.copy(resume = null) } }

    // MARK: Tabs

    /** Brings a tab's conversation (and the thread in its panel) to the front. */
    fun selectTab(key: TabKey) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        if (layout.indexOf(key.channelId, key.threadId) < 0) return@command
        openConversation(runtime, key.channelId, key.threadId)
    }

    /** Alt+[number]: the numbered tab as shown. */
    fun selectTabNumber(number: Int) {
        val tab = _state.value.tabs.getOrNull(number - 1) ?: return
        selectTab(tab.key)
    }

    fun nextTab() = stepTab(forward = true)
    fun previousTab() = stepTab(forward = false)

    private fun stepTab(forward: Boolean) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val shown = _state.value.tabs
        if (shown.size < 2) return@command
        val at = shown.indexOfFirst { it.active }
        val next = if (at < 0) shown.first() else shown[Math.floorMod(at + if (forward) 1 else -1, shown.size)]
        openConversation(runtime, next.key.channelId, next.key.threadId)
    }

    /**
     * Closes a tab (the one in front when [key] is null). Its draft stays with
     * its conversation. Closing the tab in front brings the next one forward;
     * closing the last leaves no conversation open.
     */
    fun closeTab(key: TabKey? = null) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val chat = _state.value.chat
        val closing = key ?: chat?.let { TabKey(it.channelId, it.threadId) } ?: return@command
        val index = layout.indexOf(closing.channelId, closing.threadId)
        if (index < 0) return@command
        val inFront = chat != null && closing == TabKey(chat.channelId, chat.threadId)
        flushDraft()
        ensureCurrent()
        val next = layout.close(index)
        layout = next
        saveLayout(runtime)
        if (!inFront) {
            val titles = threadTitles(runtime, next)
            show { it.copy(tabs = tabViews(runtime, it.navigation, next, it.chat, titles)) }
            return@command
        }
        val following = next.activeTab
        if (following != null) {
            openConversation(runtime, following.channelId, following.threadId)
        } else {
            conversationJob?.cancel(); panelJob?.cancel()
            show { it.copy(chat = null, conversation = ConversationView(), draft = "", panel = null, tabs = emptyList()) }
        }
    }

    /** Moves the tab in front left (−1) or right (+1). */
    fun moveTab(delta: Int) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val chat = _state.value.chat ?: return@command
        if (layout.activeTab?.sameConversation(chat.channelId, chat.threadId) != true) return@command
        ensureCurrent()
        val next = layout.moveActive(delta)
        if (next == layout) return@command
        layout = next
        saveLayout(runtime)
        val titles = threadTitles(runtime, next)
        show { it.copy(tabs = tabViews(runtime, it.navigation, next, it.chat, titles)) }
    }

    // MARK: Thread panel

    /**
     * Opens a thread of the channel in front in the panel beside it, with its
     * own messages, live updates and draft. In a thread tab (which has no
     * panel) the thread opens in place instead.
     */
    fun openThreadPanel(threadId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val chat = _state.value.chat ?: return@command
        if (chat.threadId != null) {
            openConversation(runtime, chat.channelId, threadId)
            return@command
        }
        if (layout.activeTab?.sameConversation(chat.channelId, null) != true) return@command
        ensureCurrent()
        layout = layout.withPanel(threadId)
        saveLayout(runtime)
        openPanel(runtime, chat.channelId, threadId)
    }

    /**
     * Opens a conversation from the Chat inbox or the Deck: its channel comes to the front (in the tab in front, or
     * its own tab) with the thread open over it, as the Mac's thread modal. A [threadId] of null (a channel message
     * that has not started a thread) opens the channel itself.
     */
    fun openConversationThread(channelId: String, threadId: String?) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        if (_state.value.navigation.channel(channelId) == null) throw UserProblem("This conversation is no longer available.")
        openConversation(runtime, channelId, null)
        if (threadId == null) return@command
        if (layout.activeTab?.sameConversation(channelId, null) != true) return@command
        ensureCurrent()
        layout = layout.withPanel(threadId)
        saveLayout(runtime)
        openPanel(runtime, channelId, threadId)
    }

    /** Closes the thread panel. The thread's draft stays with the thread. */
    fun closeThreadPanel() = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        if (_state.value.panel == null) return@command
        flushDraft()
        ensureCurrent()
        panelJob?.cancel()
        layout = layout.withPanel(null)
        saveLayout(runtime)
        val current = layout
        val titles = threadTitles(runtime, current)
        show { it.copy(panel = null, tabs = tabViews(runtime, it.navigation, current, it.chat, titles)) }
    }

    /** Moves the thread in the panel into a tab of its own, in front. */
    fun openPanelThreadInTab() = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val panel = _state.value.panel?.target ?: return@command
        val threadId = panel.threadId ?: return@command
        ensureCurrent()
        val withoutPanel = layout.withPanel(null)
        // Refuse before changing anything when the tabs are full.
        if (withoutPanel.openInNewTab(panel.channelId, threadId) == null) throw UserProblem(TABS_FULL)
        layout = withoutPanel
        openConversation(runtime, panel.channelId, threadId, Placement.NewTab)
    }

    private suspend fun openPanel(runtime: WorkspaceRuntime, channelId: String, threadId: String) {
        ensureCurrent()
        val w = runtime.workspace
        val label = _state.value.navigation.channel(channelId)?.label ?: return
        // Text just typed in the composer being left (or in the previous panel thread) stays with its conversation.
        flushDraft()
        val thread = runtime.store.reader.thread(w.id, threadId)
        val target = ChatTarget(runtime.connection.id, w.id, channelId, threadId)
        val draft = draftLock.withLock { runtime.store.reader.draft(target)?.text.orEmpty() }
        ensureCurrent()
        val view = ChatTargetView(w.id, channelId, label, threadId, thread?.title)
        val current = layout
        val titles = threadTitles(runtime, current)
        show { it.copy(panel = ThreadPanelView(view, ConversationView(), draft), tabs = tabViews(runtime, it.navigation, current, it.chat, titles)) }
        observePanel(runtime, target)
        fetchConversation(runtime, target)
    }

    private suspend fun openConversation(runtime: WorkspaceRuntime, channelId: String, threadId: String?, placement: Placement = Placement.Here) {
        ensureCurrent()
        val w = runtime.workspace
        val label = _state.value.navigation.channel(channelId)?.label ?: return
        val nextLayout = when (placement) {
            Placement.Here -> layout.focusOrReplace(channelId, threadId)
            Placement.NewTab -> layout.openInNewTab(channelId, threadId) ?: throw UserProblem(TABS_FULL)
        }
        // The text just typed in the conversation being left is saved to it, not dropped.
        flushDraft()
        val thread = threadId?.let { runtime.store.reader.thread(w.id, it) }
        val target = ChatTarget(runtime.connection.id, w.id, channelId, threadId)
        val draft = draftLock.withLock { runtime.store.reader.draft(target)?.text.orEmpty() }
        val titles = threadTitles(runtime, nextLayout)
        ensureCurrent()
        layout = nextLayout
        val chat = ChatTargetView(w.id, channelId, label, threadId, thread?.title)
        panelJob?.cancel()
        show {
            it.copy(
                chat = chat, conversation = ConversationView(), draft = draft, resume = null,
                panel = null, tabs = tabViews(runtime, it.navigation, nextLayout, chat, titles),
            )
        }
        saveLayout(runtime)
        val scopeId = _state.value.navigation.channel(channelId)?.scopeId
        runtime.store.writer.setState(WorkContext.stateKey(runtime.connection.id, w.id), WorkContext(scopeId, channelId).encoded())
        runtime.store.writer.setState(threadStateKey(runtime), threadId)
        observeConversation(runtime, target)
        fetchConversation(runtime, target)
        // The thread this tab had open beside it comes back with it.
        nextLayout.activeTab?.panelThreadId?.let { openPanel(runtime, channelId, it) }
    }

    /** Messages and unsent sends of one conversation, from the local store, re-read when they change. */
    private fun conversationQuery(runtime: WorkspaceRuntime, target: ChatTarget) = run {
        val w = runtime.workspace.id
        val me = runtime.connection.signerNpub
        val matches = ScreenInvalidation.conversation(w, target.channelId)
        runtime.store.liveQuery({ it.table == StoreTable.OUTBOX || it.table == StoreTable.THREADS || matches(it) }) {
            val names = runtime.store.reader.people(runtime.connection.id, w).names
            val threadId = target.threadId
            val messages = if (threadId == null) {
                runtime.store.reader.channelFeed(w, target.channelId, CONVERSATION_WINDOW).map { post ->
                    messageView(post.message, me, names, post.message.threadId.takeIf { post.replyCount > 0 }, post.replyCount)
                }
            } else {
                runtime.store.reader.threadMessages(w, threadId, CONVERSATION_WINDOW).map { messageView(it, me, names, null, 0) }
            }
            val pending = runtime.store.reader.outbox(target).map { item ->
                PendingView(item.id, MentionCodec.plain(item.body), pendingState(item.state), item.lastError)
            }
            messages to pending
        }
    }

    private suspend fun observeConversation(runtime: WorkspaceRuntime, target: ChatTarget) {
        conversationJob?.cancel()
        val ticket = ticket()
        val w = runtime.workspace.id
        conversationJob = scope.launch {
            conversationQuery(runtime, target).collect { (messages, pending) ->
                publish(ticket) { s ->
                    if (s.chat?.let { it.workspaceId == w && it.channelId == target.channelId && it.threadId == target.threadId } != true) s
                    else s.copy(conversation = s.conversation.copy(loaded = true, messages = messages, pending = pending))
                }
            }
        }
    }

    private suspend fun observePanel(runtime: WorkspaceRuntime, target: ChatTarget) {
        panelJob?.cancel()
        val ticket = ticket()
        val w = runtime.workspace.id
        panelJob = scope.launch {
            conversationQuery(runtime, target).collect { (messages, pending) ->
                publish(ticket) { s ->
                    val panel = s.panel
                    if (panel == null || panel.target.workspaceId != w || panel.target.channelId != target.channelId || panel.target.threadId != target.threadId) s
                    else s.copy(panel = panel.copy(conversation = panel.conversation.copy(loaded = true, messages = messages, pending = pending)))
                }
            }
        }
    }

    /** The tabs as shown: titles from local navigation, and which one is in front. */
    private fun tabViews(runtime: WorkspaceRuntime, navigation: NavigationView, layout: WorkspaceLayout, chat: ChatTargetView?, titles: Map<String, String>): List<TabView> =
        layout.tabs.mapNotNull { tab ->
            val channel = navigation.channel(tab.channelId)
            if (channel == null && navigation.loaded) return@mapNotNull null
            val direct = navigation.groups.any { g -> g.directMessages && g.channels.any { it.id == tab.channelId } }
            val channelTitle = (if (direct) "" else "#") + (channel?.label ?: "Channel")
            val title = tab.threadId?.let { id ->
                (titles[id] ?: "Thread") + " · " + channelTitle
            } ?: channelTitle
            TabView(
                key = tab.key,
                title = title,
                active = chat != null && chat.workspaceId == runtime.workspace.id && tab.sameConversation(chat.channelId, chat.threadId),
                unread = tab.threadId == null && channel?.unread == true,
                hasPanel = tab.panelThreadId != null,
            )
        }

    /** Titles of the thread tabs in [layout], read from the local store. */
    private suspend fun threadTitles(runtime: WorkspaceRuntime, layout: WorkspaceLayout): Map<String, String> =
        layout.tabs.mapNotNull { it.threadId }.associateWith { id ->
            runCatching { runtime.store.reader.thread(runtime.workspace.id, id)?.title }.getOrNull().orEmpty()
        }.filterValues { it.isNotBlank() }

    /** Saves the tabs inside the workspace's own partition. Never while locked. */
    private suspend fun saveLayout(runtime: WorkspaceRuntime) {
        ensureCurrent()
        runtime.store.writer.setState(layoutStateKey(runtime), WorkspaceLayout.encode(layout))
    }

    /** A targeted read of the open conversation at user priority, ahead of background work. */
    private suspend fun fetchConversation(runtime: WorkspaceRuntime, target: ChatTarget) {
        if (sealed || runtime.workspace.accessRemoved) return
        val c = runtime.connection; val w = runtime.workspace
        val threadId = target.threadId
        if (threadId == null) runtime.sync.catchUpChannel(c, w, target.channelId, SyncPriority.USER)
        else runtime.sync.refreshThread(c, w, target.channelId, threadId)
    }

    /**
     * The composer changed. The text is kept as a durable draft of the
     * conversation it was typed in ([typedIn], the conversation the composer
     * showed; the one in front when null). It is saved after a short pause, and
     * at once when the person switches conversation, sends, locks or quits.
     * Text typed in a conversation that has just been left is saved to that
     * conversation, never to the one now in front.
     */
    fun updateDraft(text: String, typedIn: ChatTargetView? = null) {
        if (sealed) return
        val current = _state.value.chat ?: return
        val chat = typedIn ?: current
        val runtime = activeRuntime()?.takeIf { it.workspace.id == chat.workspaceId } ?: return
        val target = ChatTarget(runtime.connection.id, chat.workspaceId, chat.channelId, chat.threadId)
        if (chat.sameConversation(current)) _state.update { s -> if (sealed || s.chat?.sameConversation(chat) != true) s else s.copy(draft = text) }
        else _state.update { s ->
            val panel = s.panel
            if (sealed || panel == null || !panel.target.sameConversation(chat)) s else s.copy(panel = panel.copy(draft = text))
        }
        val pending = PendingDraft(runtime, target, text)
        synchronized(gate) {
            if (sealed) return
            // A pending draft of another conversation is saved now rather than replaced.
            val other = pendingDraft?.takeIf { it.target != target }
            pendingDraft = pending
            draftJob?.cancel()
            draftJob = scope.launch {
                other?.let { saveDraft(it) }
                delay(DRAFT_SAVE_DELAY_MILLIS)
                val due = synchronized(gate) { (pendingDraft === pending).also { if (it) pendingDraft = null } }
                if (due) saveDraft(pending)
            }
        }
    }

    /** Takes the unsaved draft, if any, and stops its timer. The caller saves it. */
    private fun takePendingDraft(): PendingDraft? = synchronized(gate) {
        draftJob?.cancel()
        pendingDraft.also { pendingDraft = null }
    }

    private suspend fun flushDraft() { takePendingDraft()?.let { saveDraft(it) } }

    /** Saves a draft to its own conversation. Not cancelled part-way: the text is the person's. */
    private suspend fun saveDraft(draft: PendingDraft) = withContext(NonCancellable) {
        draftLock.withLock { runCatching { draft.runtime.store.writer.saveDraft(draft.target, Draft(draft.text, emptyList())) } }
    }

    /**
     * Sends the composer text of [from] (the conversation in front when null,
     * or the thread in the panel). The message and its outbox entry are
     * written in one local transaction first; the outbox signs and sends it,
     * retrying with the same request after a network failure.
     */
    fun send(from: ChatTargetView? = null) = command(showWorking = false) {
        val front = _state.value.chat ?: return@command
        val panel = _state.value.panel
        val inPanel = from != null && !from.sameConversation(front)
        if (inPanel && (panel == null || !panel.target.sameConversation(from!!))) return@command
        val chat = if (inPanel) panel!!.target else front
        val text = if (inPanel) panel!!.draft else _state.value.draft
        if (text.isBlank()) return@command
        val runtime = activeRuntime() ?: throw UserProblem("That workspace is not open on this computer.")
        val c = runtime.connection; val w = runtime.workspace
        val unlocked = identity.state() as? IdentityState.Unlocked
        if (unlocked?.npub != c.signerNpub) throw UserProblem("Unlock the account to send. Nothing was sent; your draft is kept.")
        if (w.accessRemoved) throw UserProblem("You no longer have access to this workspace. Nothing was sent; your draft is kept.")
        val target = ChatTarget(c.id, w.id, chat.channelId, chat.threadId)
        if (runtime.store.reader.isAccessRemoved(w.id, FlaggedTable.CHANNELS, chat.channelId) ||
            chat.threadId?.let { runtime.store.reader.isAccessRemoved(w.id, FlaggedTable.THREADS, it) } == true
        ) throw UserProblem("This conversation is no longer available. Nothing was sent; your draft is kept.")
        // The capture below records this conversation's text; a pending save of another conversation is kept.
        takePendingDraft()?.takeIf { it.target != target }?.let { saveDraft(it) }
        ensureCurrent()
        val snapshot = draftLock.withLock { runtime.store.writer.captureDraft(target, Draft(text, emptyList())) } ?: Draft("", emptyList(), revision = -1)
        ensureCurrent()
        runtime.outbox.send(text, emptyList(), target, c, w, expectedDraft = snapshot)
        show { s ->
            when {
                !inPanel -> if (s.chat == chat) s.copy(draft = "") else s
                s.panel?.target?.sameConversation(chat) == true -> s.copy(panel = s.panel.copy(draft = ""))
                else -> s
            }
        }
    }

    /** Sends a failed message again with its original request. */
    fun retry(pendingId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        runtime.outbox.retry(pendingId, runtime.connection)
    }

    /**
     * Takes an unsent message back into the empty composer. A message whose
     * signed request may already have reached the server stays queued (Android
     * rule); the person can retry or remove it instead.
     */
    fun editPending(pendingId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val item = runtime.store.reader.outboxItem(pendingId) ?: return@command
        flushDraft()
        ensureCurrent()
        when (val result = runtime.outbox.discard(item.id, restoreDraft = true, confirmedRequest = item.request)) {
            is OutboxRemoval.Removed -> {
                result.draft?.let { draft ->
                    show { s ->
                        when {
                            s.chat?.let { it.channelId == item.channelId && it.threadId == item.threadId } == true -> s.copy(draft = draft.text)
                            s.panel?.target?.let { it.channelId == item.channelId && it.threadId == item.threadId } == true -> s.copy(panel = s.panel.copy(draft = draft.text))
                            else -> s
                        }
                    }
                }
                if (runtime.canSend) runtime.outbox.kick(runtime.connection)
            }
            else -> throw UserProblem(removalProblem(result))
        }
    }

    /** Removes an unsent message after the person chose to. It is not sent. */
    fun removePending(pendingId: String) = command(showWorking = false) {
        val runtime = activeRuntime() ?: return@command
        val item = runtime.store.reader.outboxItem(pendingId) ?: return@command
        ensureCurrent()
        when (val result = runtime.outbox.discard(item.id, restoreDraft = false, confirmedRequest = item.request)) {
            is OutboxRemoval.Removed -> if (runtime.canSend) runtime.outbox.kick(runtime.connection)
            else -> throw UserProblem(removalProblem(result))
        }
    }

    private fun removalProblem(result: OutboxRemoval): String = when (result) {
        is OutboxRemoval.Removed -> ""
        OutboxRemoval.Missing -> "This send is no longer in the queue."
        OutboxRemoval.SendMayHaveStarted -> "This message may already be sending or delivered. The saved send is kept."
        OutboxRemoval.DraftOccupied -> "Finish your current draft first. Both messages are kept."
        OutboxRemoval.CannotRestore -> "This message could not be restored. The saved send is kept."
    }

    /** Refresh Data: the workspace in front and its open conversation. */
    fun refresh() = command(showWorking = false) { activeRuntime()?.let { refresh(it, force = true) } }

    private suspend fun refresh(runtime: WorkspaceRuntime, force: Boolean = false) {
        if (sealed || runtime.workspace.accessRemoved) return
        ensureCurrent()
        val c = runtime.connection; val w = runtime.workspace
        if (force && !runtime.validated) runtime.start(foreground = true, force = true) else runtime.resumeWrites()
        runtime.sync.refreshWorkspace(c, w, force = force)
        _state.value.chat?.takeIf { it.workspaceId == w.id }?.let { chat ->
            fetchConversation(runtime, ChatTarget(c.id, w.id, chat.channelId, chat.threadId))
        }
        _state.value.panel?.target?.takeIf { it.workspaceId == w.id }?.let { p ->
            fetchConversation(runtime, ChatTarget(c.id, w.id, p.channelId, p.threadId))
        }
        runtime.kickSenders()
    }

    private suspend fun resumeEnabled() {
        for (id in preferences.enabled) {
            val listing = listings.firstOrNull { it.id == id } ?: continue
            ensureRuntime(listing)?.resumeWrites()
        }
        activeRuntime()?.let { refresh(it) }
    }

    private fun watchStatus() {
        if (statusJob?.isActive == true) return
        statusJob = scope.launch {
            engine.status.collect { snapshot ->
                val chat = _state.value.chat
                val runtime = activeRuntime()
                val conversationKey = if (chat == null || runtime == null) null else if (chat.threadId == null)
                    WorkspaceSync.messagesKey(chat.workspaceId, chat.channelId) else WorkspaceSync.threadKey(chat.workspaceId, chat.threadId)
                val fetching = conversationKey != null && snapshot.running.any { it.endsWith(conversationKey) } ||
                    conversationKey != null && snapshot.queued.any { it.endsWith(conversationKey) }
                val problem = conversationKey?.let { key -> snapshot.errors.entries.firstOrNull { it.key.endsWith(key) }?.value }
                val anyProblem = snapshot.errors.values.firstOrNull()
                val panelKey = _state.value.panel?.target?.let { p -> p.threadId?.let { WorkspaceSync.threadKey(p.workspaceId, it) } }
                val panelFetching = panelKey != null && (snapshot.running.any { it.endsWith(panelKey) } || snapshot.queued.any { it.endsWith(panelKey) })
                val panelProblem = panelKey?.let { key -> snapshot.errors.entries.firstOrNull { it.key.endsWith(key) }?.value }
                publish(null) {
                    it.copy(
                        conversation = it.conversation.copy(fetching = fetching, fetchProblem = problem),
                        sync = SyncView(active = !snapshot.isIdle, problem = anyProblem),
                        panel = it.panel?.copy(conversation = it.panel.conversation.copy(fetching = panelFetching, fetchProblem = panelProblem)),
                    )
                }
            }
        }
    }

    // MARK: Helpers

    fun clearNotice() { _state.update { it.copy(notice = null) } }

    private fun activeRuntime(): WorkspaceRuntime? = _state.value.activeWorkspaceId?.let { runtimes.runtime(it) }

    private fun threadStateKey(runtime: WorkspaceRuntime) = "linux.chat.thread:${runtime.connection.id}:${runtime.workspace.id}"

    /** The tabs of this account's workspace, in that workspace's own partition. */
    private fun layoutStateKey(runtime: WorkspaceRuntime) = "linux.workspace.layout.v1:${runtime.connection.id}:${runtime.workspace.id}"

    private fun messageView(m: MessageRecord, me: String, names: Map<String, String>, threadId: String?, replies: Int): MessageView {
        val mine = m.senderNpub == me
        val sender = when {
            mine -> "You"
            !m.senderLabel.isNullOrBlank() -> m.senderLabel!!
            m.senderNpub != null && names[m.senderNpub] != null -> names.getValue(m.senderNpub!!)
            m.senderNpub != null -> shortNpub(m.senderNpub!!)
            else -> "Unknown sender"
        }
        return MessageView(m.id, sender, mine, MentionCodec.plain(m.body), m.createdAt, threadId, replies)
    }

    /** The gate epoch the current command or observer started under; null outside one. */
    private suspend fun ticket(): Long? = currentCoroutineContext()[Ticket]?.epoch

    /**
     * Publishes [change] unless the session is sealed or [ticket] is older than
     * the gate: a result that arrives after Lock (or after a later unlock) is
     * dropped. The check runs inside the atomic update, so it cannot race Lock.
     */
    private fun publish(ticket: Long?, change: (SessionState) -> SessionState) {
        _state.update { s -> if (sealed || (ticket != null && ticket != epoch)) s else change(s) }
    }

    private suspend fun show(change: (SessionState) -> SessionState) = publish(ticket(), change)

    /** Stops the current command before it writes or starts anything once the session has been locked. */
    private suspend fun ensureCurrent() {
        val ticket = ticket()
        if (sealed || (ticket != null && ticket != epoch)) throw CancellationException("The session was locked")
    }

    /**
     * Runs [block] on the command lane under the current gate epoch. Commands
     * that need an open session are dropped when they were issued before a
     * Lock or while sealed. Expected problems become a notice; nothing here is
     * retried silently.
     */
    private fun command(showWorking: Boolean = true, whileSealed: Boolean = false, block: suspend () -> Unit): Job {
        val issued = epoch
        // Undispatched: the lane request is made on the caller's thread, so commands run in the order they were
        // issued (the mutex is fair). A plain launch on a multi-threaded dispatcher let two quick commands, such as
        // two tab switches, reach the lane in either order, so the last request did not always win. The yield
        // moves the work off the caller's thread (the UI thread) once the place in the queue is held.
        return scope.launch(start = CoroutineStart.UNDISPATCHED) {
            lane.withLock {
                yield()
                if (epoch != issued || (!whileSealed && sealed)) return@withLock
                val me = currentCoroutineContext().job
                running = me
                if (showWorking) _state.update { it.copy(working = true, notice = null) }
                try {
                    withContext(Ticket(issued)) { block() }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    val message = describe(e)
                    _state.update { s ->
                        val current = if (whileSealed) epoch == issued || !sealed else !sealed && epoch == issued
                        if (current) s.copy(notice = message) else s
                    }
                } finally {
                    if (running === me) running = null
                    if (showWorking) _state.update { it.copy(working = false) }
                }
            }
        }
    }

    /** Quits: a Lock still finishing completes first, then the unsaved draft is saved and everything stops. */
    suspend fun close() {
        lockJob?.join()
        flushDraft()
        listOfNotNull(catalogJob, navigationJob, conversationJob, panelJob, inboxJob, searchJob, statusJob, draftJob).forEach { it.cancel() }
        runtimes.close()
        engine.cancelAll()
        catalog.close()
    }

    /** A refusal worded for the person; shown as it is. */
    class UserProblem(message: String) : Exception(message)

    /** The gate epoch a command or observer was started under. */
    private class Ticket(val epoch: Long) : AbstractCoroutineContextElement(Ticket) {
        companion object Key : CoroutineContext.Key<Ticket>
    }

    /** Which conversation opens when a workspace comes to the front. */
    private sealed interface Front {
        /** The conversation last open in this workspace, opened directly. */
        data object Saved : Front
        /** The conversation last open in this workspace, offered on Home (cold start). */
        data object OfferSaved : Front
        data class Conversation(val channelId: String, val threadId: String?) : Front
        data class Offer(val offer: ResumeOffer) : Front
        data object None : Front
    }

    /** IDs only: the workspace and what was open in it when the person locked. */
    private class ReturnPoint(val boundaryId: String, val front: Front)

    private class PendingDraft(val runtime: WorkspaceRuntime, val target: ChatTarget, val text: String)

    /** Where a conversation opens: in the tab in front (or its existing tab), or in a new tab. */
    private enum class Placement { Here, NewTab }

    companion object {
        const val FLIGHTDECK_PG = "flightdeck.pg"
        const val CORE_WORKSPACES = "workspaces.core.v1"
        const val CONVERSATION_WINDOW = 200
        const val DRAFT_SAVE_DELAY_MILLIS = 300L
        val TABS_FULL = "${WorkspaceLayout.MAX_TABS} tabs are open. Close one (Ctrl+W) to open another."

        fun describe(e: Throwable): String = when (e) {
            is UserProblem -> e.message.orEmpty()
            is IdentityError -> e.message.orEmpty()
            else -> ConnectionFailure.userMessage(e) ?: "Something went wrong. Nothing was lost; try again."
        }

        fun serverName(origin: String): String = runCatching { java.net.URI(origin).host }.getOrNull() ?: origin

        /**
         * A one-line preview as the Mac's `lineLimit(1)` inbox text shows it: the first non-blank line, followed by "…"
         * when more text follows, so a multi-line markdown message never spills its later lines into the card.
         */
        fun firstLine(text: String): String {
            val lines = text.lines().map { it.trim() }.dropWhile { it.isEmpty() }
            val first = lines.firstOrNull().orEmpty()
            return if (lines.drop(1).any { it.isNotEmpty() }) "$first…" else first
        }

        fun shortNpub(npub: String): String = if (npub.length > 16) npub.take(10) + "…" + npub.takeLast(4) else npub

        /** The account ID for display, checked to be a valid npub. */
        fun accountId(npub: String): String? = npub.takeIf(NostrKeys::isValidNpub)

        /**
         * How an unsent message is described. Only an open (unlocked) session
         * shows a conversation, so an item still waiting for its signature is
         * simply waiting to send: the outbox signs it when it next runs.
         */
        fun pendingState(state: OutboxState): PendingState = when (state) {
            OutboxState.AWAITING_SIGNATURE, OutboxState.QUEUED -> PendingState.Waiting
            OutboxState.SENDING -> PendingState.Sending
            OutboxState.RETRYING -> PendingState.Retrying
            OutboxState.FAILED -> PendingState.Failed
        }
    }
}
