package studio.otherstuff.ambulando.linux.core.work

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.SessionState

/** What the Tasks, Artefacts and Files pages and the Deck's In progress show. Empty whenever the account is locked. */
data class WorkState(
    /** An unlocked account has a workspace in front. */
    val available: Boolean = false,
    /** The workspace boundary the lists belong to. */
    val boundaryId: String? = null,
    /** The local store has answered for this workspace (its lists may still be empty). */
    val loaded: Boolean = false,
    val snapshot: WorkSnapshot = WorkSnapshot(),
    /** A user-facing problem reading the local lists. Never contains record content. */
    val problem: String? = null,
)

/**
 * Follows the unlocked account's workspace in front and keeps its work lists from local state. Lock, an account change
 * and a workspace switch drop the lists at once, before anything of the next workspace is read.
 */
class WorkController(
    private val session: StateFlow<SessionState>,
    private val source: WorkSource,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(WorkState())
    val state: StateFlow<WorkState> = _state.asStateFlow()

    private data class Boundary(val accountNpub: String, val workspaceBoundaryId: String)

    @Volatile private var current: Boundary? = null
    private var started = false

    @OptIn(ExperimentalCoroutinesApi::class)
    fun start() {
        if (started) return
        started = true
        scope.launch {
            session.map(::boundaryOf).distinctUntilChanged()
                .onEach { boundary ->
                    current = boundary
                    _state.value = WorkState(available = boundary != null, boundaryId = boundary?.workspaceBoundaryId)
                }
                .flatMapLatest { boundary ->
                    if (boundary == null) emptyFlow()
                    else source.observe(boundary.workspaceBoundaryId)
                        .map { snapshot -> boundary to snapshot }
                        .catch { e ->
                            if (e is CancellationException) throw e
                            if (current == boundary) _state.value = _state.value.copy(loaded = true, problem = "The saved lists could not be read on this computer.")
                        }
                }
                .collect { (boundary, snapshot) ->
                    if (current == boundary) _state.value = WorkState(true, boundary.workspaceBoundaryId, loaded = true, snapshot = snapshot)
                }
        }
    }

    /** Asks NStack for fresh lists of [kinds] for the workspace in front. Nothing happens while locked. */
    fun refresh(kinds: Set<WorkKind>) {
        val boundary = current ?: return
        scope.launch {
            try {
                source.refresh(boundary.workspaceBoundaryId, kinds)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Sync reports its own failures through the session's sync state; the local lists stay as they are.
            }
        }
    }

    private fun boundaryOf(state: SessionState): Boundary? {
        val npub = (state.identity as? IdentityView.Unlocked)?.npub ?: return null
        val workspace = state.activeWorkspace?.takeIf { !it.accessRemoved } ?: return null
        return Boundary(npub, workspace.id)
    }
}
