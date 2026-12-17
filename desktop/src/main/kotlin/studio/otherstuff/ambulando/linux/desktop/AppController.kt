package studio.otherstuff.ambulando.linux.desktop

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import studio.otherstuff.ambulando.linux.core.BuildInfo
import studio.otherstuff.ambulando.linux.core.DiagnosticsReport
import studio.otherstuff.ambulando.linux.core.PreferencesLoad
import studio.otherstuff.ambulando.linux.core.PreferencesStore
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellReducer
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.ThemePreference
import studio.otherstuff.ambulando.linux.core.UiPreferences
import studio.otherstuff.ambulando.linux.core.agents.AgentsController
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactsController
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.integration.ColorSchemeReading
import studio.otherstuff.ambulando.linux.integration.SystemColorScheme

/** Inputs Diagnostics needs that change while the app runs. */
data class DiagnosticsInputs(
    val preferences: UiPreferences,
    val preferencesProblem: String?,
    val colorScheme: ColorSchemeReading?,
    val session: SessionState?,
)

/**
 * Holds the shell state. The UI only observes [state]; commands change it
 * through [ShellReducer]. Disk and process work (saving preferences, reading the
 * portal, gathering diagnostics) runs on [io], never on the UI thread.
 */
class AppController(
    initial: PreferencesLoad,
    private val store: PreferencesStore,
    private val scope: CoroutineScope,
    private val io: CoroutineDispatcher,
    val build: BuildInfo,
    private val readColorScheme: suspend () -> ColorSchemeReading,
    private val gatherDiagnostics: suspend (DiagnosticsInputs) -> DiagnosticsReport,
    /** The account session: identity, workspaces and chat. Null only in shell-only tests. */
    val session: LinuxSession? = null,
    /** The Artefacts section (HTML artefacts in sandboxed viewer windows). Null where the section is not wired. */
    val artefacts: ArtefactsController? = null,
    /** The read-only Agents section. Null where the section is not wired. */
    val agents: AgentsController? = null,
) {
    /** Account and chat state; a fixed empty state when there is no session. */
    val sessionState: StateFlow<SessionState> = session?.state ?: MutableStateFlow(SessionState(identity = IdentityView.None)).asStateFlow()

    private val _state = MutableStateFlow(ShellState.restore(initial.preferences))
    val state: StateFlow<ShellState> = _state.asStateFlow()

    private val _systemColorScheme = MutableStateFlow<ColorSchemeReading?>(null)
    val systemColorScheme: StateFlow<ColorSchemeReading?> = _systemColorScheme.asStateFlow()

    private val _diagnostics = MutableStateFlow<DiagnosticsReport?>(null)
    val diagnostics: StateFlow<DiagnosticsReport?> = _diagnostics.asStateFlow()

    private val _preferencesProblem = MutableStateFlow(initial.problem)
    val preferencesProblem: StateFlow<String?> = _preferencesProblem.asStateFlow()

    private val pendingSaves = Channel<UiPreferences>(Channel.CONFLATED)

    init {
        scope.launch(io) {
            for (preferences in pendingSaves) {
                runCatching { store.save(preferences) }
                    .onFailure { _preferencesProblem.value = "preferences could not be saved: ${it.javaClass.simpleName}" }
            }
        }
        scope.launch(io) { _systemColorScheme.value = readColorScheme() }
        if (_state.value.route == Route.Diagnostics) refreshDiagnostics()
    }

    /**
     * Opens a channel of the workspace in front in the Chat section. Navigation
     * is local: the conversation shows cached messages while sync runs.
     */
    fun openChannel(channelId: String) {
        session?.openChannel(channelId)
        dispatch(ShellCommand.Open(Route.Section(studio.otherstuff.ambulando.linux.core.AppSection.Chat)))
    }

    /** Applies [command]. Focus movement is the UI's job and is ignored here. */
    fun dispatch(command: ShellCommand) {
        when (command) {
            is ShellCommand.CycleFocus -> return
            ShellCommand.Lock -> { session?.takeIf { it.state.value.unlocked }?.lock(); return }
            ShellCommand.RefreshData -> { session?.refresh(); return }
            else -> Unit
        }
        val before = _state.value
        val after = ShellReducer.reduce(before, command)
        if (after == before) return
        _state.value = after
        if (after.preferences != before.preferences) pendingSaves.trySend(after.preferences)
        if (after.route == Route.Diagnostics && before.route != Route.Diagnostics) refreshDiagnostics()
    }

    fun refreshDiagnostics() {
        val inputs = DiagnosticsInputs(_state.value.preferences, _preferencesProblem.value, _systemColorScheme.value, session?.state?.value)
        scope.launch(io) { _diagnostics.value = gatherDiagnostics(inputs) }
    }

    /** Whether to use the dark palette, given the saved choice and the desktop's preference. */
    fun isDark(state: ShellState, reading: ColorSchemeReading?): Boolean = when (state.preferences.theme) {
        ThemePreference.Dark -> true
        ThemePreference.Light -> false
        ThemePreference.System -> reading?.scheme == SystemColorScheme.Dark
    }
}
