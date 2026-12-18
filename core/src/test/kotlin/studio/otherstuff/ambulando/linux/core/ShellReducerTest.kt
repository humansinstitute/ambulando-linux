package studio.otherstuff.ambulando.linux.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertSame
import kotlin.test.assertTrue

class ShellReducerTest {
    private fun ShellState.run(vararg commands: ShellCommand) = commands.fold(this) { s, c -> ShellReducer.reduce(s, c) }

    @Test
    fun stripMatchesMacOrderAndDefaults() {
        assertEquals(
            listOf(AppSection.Deck, AppSection.Chat, AppSection.Tasks, AppSection.Artefacts, AppSection.Files),
            AppSection.strip(SectionVisibility()),
        )
        assertEquals(
            listOf("Deck", "Chat", "Tasks", "Artefacts", "Files", "Context"),
            AppSection.strip(SectionVisibility(agents = true, context = true)).map { it.title },
        )
    }

    @Test
    fun numberedSectionsFollowTheVisibleStrip() {
        val state = ShellState().run(ShellCommand.GoToNumberedSection(2))
        assertEquals(Route.Section(AppSection.Chat), state.route)

        val withoutChat = ShellState(preferences = UiPreferences(showChat = false)).run(ShellCommand.GoToNumberedSection(2))
        assertEquals(Route.Section(AppSection.Tasks), withoutChat.route)

        val outOfRange = ShellState().run(ShellCommand.GoToNumberedSection(9))
        assertEquals(Route.Home, outOfRange.route)
    }

    @Test
    fun backReturnsThroughHistoryAndStopsAtTheStart() {
        val state = ShellState().run(
            ShellCommand.GoToNumberedSection(1),
            ShellCommand.Open(Route.Settings),
            ShellCommand.Back,
        )
        assertEquals(Route.Section(AppSection.Deck), state.route)
        val start = state.run(ShellCommand.Back)
        assertEquals(Route.Home, start.route)
        assertFalse(start.canGoBack)
        assertEquals(Route.Home, start.run(ShellCommand.Back).route)
    }

    @Test
    fun reopeningTheCurrentRouteDoesNotGrowHistory() {
        val state = ShellState().run(ShellCommand.GoToNumberedSection(1), ShellCommand.GoToNumberedSection(1))
        assertEquals(listOf<Route>(Route.Home), state.backStack)
    }

    @Test
    fun historyIsBounded() {
        var state = ShellState()
        repeat(ShellReducer.MAX_BACK_STACK + 20) { i -> state = state.run(ShellCommand.GoToNumberedSection(1 + i % 3)) }
        assertEquals(ShellReducer.MAX_BACK_STACK, state.backStack.size)
    }

    @Test
    fun hidingTheCurrentSectionReturnsHomeAndBackSkipsIt() {
        val start = ShellState(preferences = UiPreferences(showContext = true))
        val onContext = start.run(ShellCommand.Open(Route.Section(AppSection.Context)), ShellCommand.Open(Route.Settings))
        val hidden = onContext.run(ShellCommand.SetSectionVisible(AppSection.Context, false))
        assertEquals(Route.Settings, hidden.route)
        assertEquals(Route.Home, hidden.run(ShellCommand.Back).route)

        val onChat = ShellState().run(ShellCommand.GoToNumberedSection(2), ShellCommand.SetSectionVisible(AppSection.Chat, false))
        assertEquals(Route.Home, onChat.route)
    }

    @Test
    fun agentsAndAppsAreSidebarDestinationsThatAreAlwaysReachable() {
        // As on the Mac: Agents and Apps are sidebar rows, never strip tabs, and opening them never depends on a setting.
        val state = ShellState(preferences = UiPreferences(showAgents = false))
        assertEquals(Route.Section(AppSection.Agents), state.run(ShellCommand.Open(Route.Section(AppSection.Agents))).route)
        assertEquals(Route.Section(AppSection.Apps), state.run(ShellCommand.Open(Route.Section(AppSection.Apps))).route)
        assertTrue(AppSection.Agents !in AppSection.strip(SectionVisibility(agents = true)))
    }

    @Test
    fun hiddenSectionsCannotBeOpened() {
        val state = ShellState()
        assertSame(state, ShellReducer.reduce(state, ShellCommand.Open(Route.Section(AppSection.Context))))
    }

    @Test
    fun sidebarToggleIsAPreferenceWhenWideAndAnOverlayWhenCompact() {
        val wide = ShellState(widthClass = WidthClass.Expanded)
        assertEquals(SidebarMode.Inline, wide.sidebarMode)
        val hidden = wide.run(ShellCommand.ToggleSidebar)
        assertEquals(SidebarMode.Hidden, hidden.sidebarMode)
        assertFalse(hidden.preferences.sidebarVisible)

        val compact = ShellState(widthClass = WidthClass.Compact)
        assertEquals(SidebarMode.Hidden, compact.sidebarMode)
        val overlay = compact.run(ShellCommand.ToggleSidebar)
        assertEquals(SidebarMode.Overlay, overlay.sidebarMode)
        assertTrue(overlay.preferences.sidebarVisible, "the overlay must not change the saved preference")
        assertEquals(SidebarMode.Hidden, overlay.run(ShellCommand.GoToNumberedSection(1)).sidebarMode)
        assertEquals(SidebarMode.Hidden, overlay.run(ShellCommand.CloseOverlays).sidebarMode)
        assertEquals(SidebarMode.Inline, overlay.run(ShellCommand.WidthChanged(WidthClass.Medium)).sidebarMode)
    }

    @Test
    fun widthClasses() {
        assertEquals(WidthClass.Compact, WidthClass.of(719f))
        assertEquals(WidthClass.Medium, WidthClass.of(720f))
        assertEquals(WidthClass.Expanded, WidthClass.of(1100f))
    }

    @Test
    fun textScaleIsClamped() {
        var state = ShellState()
        repeat(20) { state = state.run(ShellCommand.TextLarger) }
        assertEquals(TextScale.maxStep, state.preferences.textScaleStep)
        assertEquals(1.5f, TextScale.factor(state.preferences.textScaleStep))
        repeat(20) { state = state.run(ShellCommand.TextSmaller) }
        assertEquals(0.85f, TextScale.factor(state.preferences.textScaleStep))
        assertEquals(1.0f, TextScale.factor(state.run(ShellCommand.TextReset).preferences.textScaleStep))
    }

    @Test
    fun navigationIsRememberedAndRestored() {
        val state = ShellState().run(ShellCommand.GoToNumberedSection(3))
        assertEquals("section:tasks", state.preferences.lastRoute)
        assertEquals(Route.Section(AppSection.Tasks), ShellState.restore(state.preferences).route)
        // Agents is a sidebar destination that is always available (Mac), so it restores; a hidden tab does not.
        assertEquals(Route.Section(AppSection.Agents), ShellState.restore(UiPreferences(lastRoute = "section:agents")).route)
        assertEquals(Route.Home, ShellState.restore(UiPreferences(lastRoute = "section:context")).route)
        assertEquals(Route.Home, ShellState.restore(UiPreferences(lastRoute = "nonsense")).route)
        assertEquals(Route.Diagnostics, ShellState.restore(UiPreferences(lastRoute = "diagnostics")).route)
    }
}
