package studio.otherstuff.ambulando.linux.core.agents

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
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState

/** What the Agents section shows. Cleared on lock and when the workspace in front changes. */
data class AgentsState(
    val available: Boolean = false,
    val workspaceLabel: String? = null,
    val stored: List<StoredConnectionView> = emptyList(),
    val storedLoaded: Boolean = false,
    /** A stored connection ID, [AutopilotControlPlane.MANUAL] for a typed address, or null for the default choice. */
    val selected: String? = null,
    val address: String = "",
    val checking: Boolean = false,
    val status: AutopilotStatusView? = null,
    val problem: String? = null,
)

data class StoredConnectionView(val id: String, val name: String, val endpoint: String?)

data class AutopilotStatusView(
    val origin: String,
    val installationId: String,
    val installationNpub: String,
    val storedName: String?,
    val agents: List<AgentView>,
)

data class AgentView(val agentId: String, val name: String, val description: String, val botNpub: String, val canInstruct: Boolean)

/**
 * The Agents section, read-only: which Autopilot serves this workspace and which
 * agents it reports for the workspace owner. It never starts, stops or instructs
 * an agent. Reads run only on request (opening the section or Check again) and
 * are signed by the unlocked account.
 */
class AgentsController(
    private val session: StateFlow<SessionState>,
    private val source: AgentsSource,
    private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(AgentsState())
    val state: StateFlow<AgentsState> = _state.asStateFlow()

    private data class Boundary(val accountNpub: String, val workspaceBoundaryId: String)

    @Volatile private var current: Boundary? = null
    private var job: Job? = null
    private var started = false

    fun start() {
        if (started) return
        started = true
        scope.launch {
            session.map(::boundaryOf).distinctUntilChanged().collect { boundary ->
                job?.cancel()
                current = boundary
                _state.value = AgentsState(
                    available = boundary != null,
                    workspaceLabel = boundary?.let { b -> session.value.workspaces.firstOrNull { it.id == b.workspaceBoundaryId }?.label },
                )
            }
        }
    }

    fun select(connectionId: String?) { _state.update { it.copy(selected = connectionId, problem = null) } }

    fun updateAddress(text: String) { _state.update { it.copy(address = text.take(512)) } }

    /** Reads the stored connections, picks the target and reads its status. */
    fun check() {
        val boundary = current ?: return
        job?.cancel()
        _state.update { it.copy(checking = true, problem = null) }
        job = scope.launch {
            try {
                val stored = source.storedConnections(boundary.workspaceBoundaryId)
                if (current != boundary) return@launch
                _state.update { s -> s.copy(stored = stored.map { StoredConnectionView(it.id, it.name, it.httpsEndpoint) }, storedLoaded = true) }
                val s = _state.value
                val advertised = if (stored.isEmpty() && s.selected == null && s.address.isBlank()) source.advertised(boundary.workspaceBoundaryId) else emptyList()
                when (val target = AutopilotControlPlane.selectTarget(stored, s.selected, s.address, advertised)) {
                    is AutopilotControlPlane.Target.NeedsChoice -> _state.update { it.copy(status = null, problem = target.reason) }
                    is AutopilotControlPlane.Target.Endpoint -> {
                        val status = source.status(boundary.workspaceBoundaryId, target)
                        if (current != boundary) return@launch
                        _state.update {
                            it.copy(
                                status = AutopilotStatusView(
                                    status.origin, status.installationId, status.installationNpub, target.stored?.name,
                                    status.agents.map { a -> AgentView(a.agentId, a.name, a.description, a.botNpub, a.canInstruct) },
                                ),
                                problem = null,
                            )
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (current == boundary) _state.update { it.copy(status = null, problem = describe(e)) }
            } finally {
                if (current == boundary) _state.update { it.copy(checking = false) }
            }
        }
    }

    companion object {
        private fun boundaryOf(state: SessionState): Boundary? {
            val npub = (state.identity as? IdentityView.Unlocked)?.npub ?: return null
            return state.activeWorkspaceId?.let { Boundary(npub, it) }
        }

        fun describe(e: Throwable): String = when (e) {
            is AgentsProblem, is AutopilotControlPlane.Failure -> e.message.orEmpty()
            else -> LinuxSession.describe(e)
        }
    }
}
