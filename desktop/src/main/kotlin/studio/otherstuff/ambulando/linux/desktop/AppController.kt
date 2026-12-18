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
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.palette.PaletteAction
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellReducer
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.ThemePreference
import studio.otherstuff.ambulando.linux.core.UiPreferences
import studio.otherstuff.ambulando.linux.core.agents.AgentsController
import studio.otherstuff.ambulando.linux.core.work.WorkController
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
    /** Local tasks, artefacts and files for the active workspace. Null where the work pages are not wired. */
    val work: WorkController? = null,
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

    /**
     * Chat's place (Mac section memory): true shows the conversation inbox, false the channel in front. Choosing a
     * channel moves into it; choosing the Chat tab while Chat is shown goes back to the inbox.
     */
    private val _chatAtRoot = MutableStateFlow(true)
    val chatAtRoot: StateFlow<Boolean> = _chatAtRoot.asStateFlow()

    /** The Mac "New thread" modal is open (choose a channel, then write the first message). */
    private val _newThread = MutableStateFlow(false)
    val newThread: StateFlow<Boolean> = _newThread.asStateFlow()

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
        _chatAtRoot.value = false
        dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
    }

    /**
     * Opens a conversation card from the Chat inbox or the Deck: a thread opens over the window as the Mac's thread
     * modal, with its channel in front behind it; a channel message that has not started a thread opens its channel.
     */
    fun openConversation(channelId: String, threadId: String?) {
        val account = session ?: return
        account.openConversationThread(channelId, threadId)
        if (threadId == null) {
            _chatAtRoot.value = false
            dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
        } else if (_state.value.preferences.panelCollapsed) {
            dispatch(ShellCommand.TogglePanel)
        }
    }

    /** A section tab: choosing Chat while Chat is shown returns to its inbox (Mac: the selected tab pops to its root). */
    fun selectSection(section: AppSection) {
        if (section == AppSection.Chat && _state.value.route == Route.Section(AppSection.Chat)) _chatAtRoot.value = true
        // The Deck is the workspace Home (Mac unified Deck).
        if (section == AppSection.Deck) dispatch(ShellCommand.Home) else dispatch(ShellCommand.Open(Route.Section(section)))
    }

    /** The thread modal is on screen: a thread is open for the channel in front and has not been hidden (Ctrl+Backslash). */
    fun threadModalShown(session: SessionState = sessionState.value): Boolean =
        session.unlocked && session.panel != null && !_state.value.preferences.panelCollapsed

    fun closeThreadModal() { session?.closeThreadPanel() }

    /** Shows the channel view of Chat (the conversation in front), as after resuming a conversation. */
    fun showChannel() {
        _chatAtRoot.value = false
        dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
    }

    /** Moves the thread in the modal into a conversation tab of its own, in front of Chat. */
    fun openThreadInTab() {
        val account = session ?: return
        account.openPanelThreadInTab()
        _chatAtRoot.value = false
        dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
    }

    fun openNewThread() { if (sessionState.value.unlocked && sessionState.value.activeWorkspace != null) _newThread.value = true }
    fun closeNewThread() { _newThread.value = false }

    /**
     * Escape: closes the top-most overlay (palette, new thread, thread, Settings or Diagnostics). Returns false when
     * there is none, so the focused control keeps the key.
     */
    fun dismissTop(): Boolean {
        val state = _state.value
        when {
            state.palette != null || state.compactSidebarOpen -> dispatch(ShellCommand.CloseOverlays)
            _newThread.value -> closeNewThread()
            threadModalShown() -> closeThreadModal()
            state.route == Route.Settings || state.route == Route.Diagnostics -> dispatch(ShellCommand.Back)
            else -> return false
        }
        return true
    }

    /**
     * Applies [command]. Focus movement is the UI's job and is ignored here.
     * Tab commands go to the account session, which owns the workspace's tabs;
     * the ones that change what is shown bring Chat to the front.
     */
    fun dispatch(command: ShellCommand) {
        // The palette is modal: window-level tab shortcuts must not change the tabs behind it.
        if (_state.value.palette != null && command.actsOnTabs()) return
        when (command) {
            is ShellCommand.CycleFocus -> return
            // Lock seals the session at once; the reducer then closes the palette, which lists channels.
            ShellCommand.Lock -> session?.takeIf { it.state.value.unlocked }?.lock()
            ShellCommand.RefreshData -> { session?.refresh(); return }
            ShellCommand.NextTab -> { session?.nextTab(); showChat(); return }
            ShellCommand.PreviousTab -> { session?.previousTab(); showChat(); return }
            is ShellCommand.SelectTab -> { session?.selectTabNumber(command.number); showChat(); return }
            // Closing and moving act on the tab strip only while it is on screen.
            ShellCommand.CloseTab -> { if (chatInFront()) session?.closeTab(); return }
            is ShellCommand.MoveTab -> { if (chatInFront()) session?.moveTab(command.delta); return }
            // Nothing to collapse without a thread open beside the conversation.
            ShellCommand.TogglePanel -> if (sessionState.value.panel == null) return
            is ShellCommand.OpenPalette -> if (!paletteAllowed()) return
            else -> Unit
        }
        val before = _state.value
        val after = ShellReducer.reduce(before, command)
        if (after == before) return
        _state.value = after
        if (after.preferences != before.preferences) pendingSaves.trySend(after.preferences)
        if (after.route == Route.Diagnostics && before.route != Route.Diagnostics) refreshDiagnostics()
    }

    private fun ShellCommand.actsOnTabs() = when (this) {
        ShellCommand.NextTab, ShellCommand.PreviousTab, ShellCommand.CloseTab, is ShellCommand.SelectTab, is ShellCommand.MoveTab -> true
        else -> false
    }

    /** The palette lists workspace content, so it is never offered over a locked or unreadable identity. */
    private fun paletteAllowed(): Boolean {
        val identity = sessionState.value.identity
        return session == null || (identity !is IdentityView.Locked && identity !is IdentityView.Unavailable && identity !is IdentityView.Loading)
    }

    /** The channel view of Chat is on screen (not its inbox, and not another section). */
    private fun chatInFront(): Boolean = _state.value.route == Route.Section(AppSection.Chat) && !_chatAtRoot.value && sessionState.value.chat != null

    private fun showChat() {
        if (sessionState.value.tabs.isNotEmpty()) {
            _chatAtRoot.value = false
            dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
        }
    }

    /** Performs a palette choice. The palette closes first, so focus returns to the window. */
    fun perform(action: PaletteAction) {
        val newTab = _state.value.palette?.newTab == true
        dispatch(ShellCommand.ClosePalette)
        when (action) {
            is PaletteAction.Shell -> dispatch(action.command)
            is PaletteAction.OpenChannel -> {
                session?.openChannel(action.channelId, newTab)
                _chatAtRoot.value = false
                dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
            }
            is PaletteAction.SelectTab -> {
                session?.selectTab(action.key)
                _chatAtRoot.value = false
                dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
            }
            is PaletteAction.OpenWorkspace -> session?.openWorkspace(action.boundaryId)
            PaletteAction.CloseThreadPanel -> session?.closeThreadPanel()
            PaletteAction.OpenPanelThreadInTab -> session?.openPanelThreadInTab()
        }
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
