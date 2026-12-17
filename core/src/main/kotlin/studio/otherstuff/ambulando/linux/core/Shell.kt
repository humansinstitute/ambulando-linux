package studio.otherstuff.ambulando.linux.core

/** Window width classes for the adaptive layout, in density-independent pixels. */
enum class WidthClass {
    Compact,
    Medium,
    Expanded,
    ;

    companion object {
        const val COMPACT_BELOW_DP = 720f
        const val MEDIUM_BELOW_DP = 1100f

        fun of(widthDp: Float): WidthClass = when {
            widthDp < COMPACT_BELOW_DP -> Compact
            widthDp < MEDIUM_BELOW_DP -> Medium
            else -> Expanded
        }
    }
}

/** How the sidebar is presented for a given state. */
enum class SidebarMode { Hidden, Inline, Overlay }

/** Everything the shell renders. Held by the desktop controller, changed only by [ShellReducer]. */
data class ShellState(
    val route: Route = Route.Home,
    val backStack: List<Route> = emptyList(),
    val preferences: UiPreferences = UiPreferences(),
    val widthClass: WidthClass = WidthClass.Expanded,
    /** In a compact window the sidebar is a temporary overlay, not a preference. */
    val compactSidebarOpen: Boolean = false,
    /** The command palette, when open (Ctrl+K, or Ctrl+T to open the choice in a new tab). Never open while locked. */
    val palette: PaletteRequest? = null,
) {
    val stripSections: List<AppSection> get() = AppSection.strip(preferences.sections)

    val sidebarMode: SidebarMode get() = when {
        widthClass == WidthClass.Compact -> if (compactSidebarOpen) SidebarMode.Overlay else SidebarMode.Hidden
        preferences.sidebarVisible -> SidebarMode.Inline
        else -> SidebarMode.Hidden
    }

    val canGoBack: Boolean get() = backStack.isNotEmpty()

    companion object {
        /** Restores the saved route when it is still valid for the saved section options. */
        fun restore(preferences: UiPreferences): ShellState {
            val saved = Route.fromStorageKey(preferences.lastRoute)
            val route = when (saved) {
                is Route.Section -> saved.takeIf { preferences.sections.isVisible(it.section) } ?: Route.Home
                null -> Route.Home
                else -> saved
            }
            return ShellState(route = route, preferences = preferences)
        }
    }
}

/** An open command palette. [newTab] opens a chosen conversation in a new tab rather than the one in front. */
data class PaletteRequest(val newTab: Boolean = false)

sealed interface ShellCommand {
    /** Ctrl+[number]: the numbered strip section, if there is one. */
    data class GoToNumberedSection(val number: Int) : ShellCommand
    data class Open(val route: Route) : ShellCommand
    data object Back : ShellCommand
    data object Home : ShellCommand
    data object ToggleSidebar : ShellCommand
    data object CloseOverlays : ShellCommand
    data object TextLarger : ShellCommand
    data object TextSmaller : ShellCommand
    data object TextReset : ShellCommand
    data class SetTheme(val theme: ThemePreference) : ShellCommand
    data class SetSectionVisible(val section: AppSection, val visible: Boolean) : ShellCommand
    data class WidthChanged(val widthClass: WidthClass) : ShellCommand

    /** Moves keyboard focus between strip, sidebar and content. Handled by the UI, not the reducer. */
    data class CycleFocus(val forward: Boolean) : ShellCommand

    /** Lock the identity (Mac ⇧⌘L). Performed by the account session; the shell state is unchanged. */
    data object Lock : ShellCommand

    /** Refresh Data (Mac ⌘R) for the workspace in front. Performed by the account session. */
    data object RefreshData : ShellCommand

    /** Ctrl+K (or Ctrl+T, choosing for a new tab): the command palette. */
    data class OpenPalette(val newTab: Boolean = false) : ShellCommand
    data object ClosePalette : ShellCommand

    /** Collapses or restores the thread panel beside the conversation (Ctrl+Backslash). The thread stays open. */
    data object TogglePanel : ShellCommand
    data class ResizeSidebar(val width: Float) : ShellCommand
    data class ResizePanel(val width: Float) : ShellCommand

    // Conversation tabs. Performed by the account session (tabs belong to the workspace); the shell state is unchanged.
    data object NextTab : ShellCommand
    data object PreviousTab : ShellCommand
    data object CloseTab : ShellCommand
    /** Alt+[number]: the numbered tab, if there is one. */
    data class SelectTab(val number: Int) : ShellCommand
    /** Ctrl+Shift+Page Up/Down: moves the tab in front left (−1) or right (+1). */
    data class MoveTab(val delta: Int) : ShellCommand
}

object ShellReducer {
    const val MAX_BACK_STACK = 50

    fun reduce(state: ShellState, command: ShellCommand): ShellState = when (command) {
        is ShellCommand.GoToNumberedSection ->
            state.stripSections.getOrNull(command.number - 1)?.let { open(state, Route.Section(it)) } ?: state
        is ShellCommand.Open -> open(state, command.route)
        ShellCommand.Back -> back(state)
        ShellCommand.Home -> open(state, Route.Home)
        ShellCommand.ToggleSidebar -> if (state.widthClass == WidthClass.Compact) {
            state.copy(compactSidebarOpen = !state.compactSidebarOpen)
        } else {
            state.withPreferences(state.preferences.copy(sidebarVisible = !state.preferences.sidebarVisible))
        }
        ShellCommand.CloseOverlays -> state.copy(compactSidebarOpen = false, palette = null)
        is ShellCommand.OpenPalette -> state.copy(palette = PaletteRequest(command.newTab), compactSidebarOpen = false)
        ShellCommand.ClosePalette -> state.copy(palette = null)
        ShellCommand.TogglePanel -> state.withPreferences(state.preferences.copy(panelCollapsed = !state.preferences.panelCollapsed))
        is ShellCommand.ResizeSidebar -> state.withPreferences(state.preferences.copy(sidebarWidth = PaneSizing.clampSidebar(command.width)))
        is ShellCommand.ResizePanel -> state.withPreferences(state.preferences.copy(panelWidth = PaneSizing.clampPanel(command.width)))
        // Lock leaves nothing of the workspace open in the shell: the palette lists channels, so it closes.
        ShellCommand.Lock -> state.copy(palette = null, compactSidebarOpen = false)
        ShellCommand.TextLarger -> state.withTextStep(state.preferences.textScaleStep + 1)
        ShellCommand.TextSmaller -> state.withTextStep(state.preferences.textScaleStep - 1)
        ShellCommand.TextReset -> state.withTextStep(0)
        is ShellCommand.SetTheme -> state.withPreferences(state.preferences.copy(theme = command.theme))
        is ShellCommand.SetSectionVisible -> setSectionVisible(state, command.section, command.visible)
        is ShellCommand.WidthChanged -> state.copy(
            widthClass = command.widthClass,
            compactSidebarOpen = state.compactSidebarOpen && command.widthClass == WidthClass.Compact,
        )
        is ShellCommand.CycleFocus, ShellCommand.RefreshData,
        ShellCommand.NextTab, ShellCommand.PreviousTab, ShellCommand.CloseTab, is ShellCommand.SelectTab, is ShellCommand.MoveTab -> state
    }

    private fun open(state: ShellState, route: Route): ShellState {
        if (route is Route.Section && !state.preferences.sections.isVisible(route.section)) return state
        if (route == state.route) return state.copy(compactSidebarOpen = false)
        return state.copy(
            route = route,
            backStack = (state.backStack + state.route).takeLast(MAX_BACK_STACK),
            compactSidebarOpen = false,
            preferences = state.preferences.copy(lastRoute = route.storageKey),
        )
    }

    private fun back(state: ShellState): ShellState {
        // Skip entries hidden since they were visited.
        val stack = state.backStack.toMutableList()
        while (stack.isNotEmpty()) {
            val previous = stack.removeAt(stack.lastIndex)
            if (previous !is Route.Section || state.preferences.sections.isVisible(previous.section)) {
                return state.copy(
                    route = previous,
                    backStack = stack,
                    compactSidebarOpen = false,
                    preferences = state.preferences.copy(lastRoute = previous.storageKey),
                )
            }
        }
        return state.copy(backStack = emptyList())
    }

    private fun setSectionVisible(state: ShellState, section: AppSection, visible: Boolean): ShellState {
        val updated = state.withPreferences(state.preferences.withSection(section, visible))
        val current = updated.route
        return if (current is Route.Section && !updated.preferences.sections.isVisible(current.section)) {
            updated.copy(route = Route.Home, preferences = updated.preferences.copy(lastRoute = Route.Home.storageKey))
        } else {
            updated
        }
    }

    private fun ShellState.withPreferences(preferences: UiPreferences) = copy(preferences = preferences)

    private fun ShellState.withTextStep(step: Int) = withPreferences(preferences.copy(textScaleStep = TextScale.clamp(step)))
}
