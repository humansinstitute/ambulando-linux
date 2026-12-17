package studio.otherstuff.ambulando.linux.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Tiled and floating window widths, from a quarter tile to a wide monitor. */
class PanesTest {
    private fun shell(width: Float, prefs: UiPreferences = UiPreferences(), compactOpen: Boolean = false) =
        ShellState(preferences = prefs, widthClass = WidthClass.of(width), compactSidebarOpen = compactOpen)

    @Test fun wideWindowsShowSidebarConversationAndPanelSideBySide() {
        val plan = PanePlan.of(shell(1600f), 1600f, panelOpen = true)
        assertEquals(SidebarMode.Inline, plan.sidebar)
        assertEquals(PaneSizing.SIDEBAR_DEFAULT, plan.sidebarWidth)
        assertEquals(PanelMode.Beside, plan.panel)
        assertEquals(PaneSizing.PANEL_DEFAULT, plan.panelWidth)
    }

    @Test fun aHalfTileStillFitsThePanelBesideTheConversation() {
        // 1920 px monitor split in two by a tiling compositor.
        val plan = PanePlan.of(shell(960f), 960f, panelOpen = true)
        assertEquals(SidebarMode.Inline, plan.sidebar)
        assertEquals(PanelMode.Beside, plan.panel)
        val conversation = 960f - plan.sidebarWidth - plan.panelWidth - 2 * PanePlan.DIVIDER
        assertTrue(conversation >= PaneSizing.CONVERSATION_MIN, "conversation $conversation")
    }

    @Test fun narrowContentPutsThePanelOverTheConversation() {
        // Medium width but a wide sidebar leaves too little room for both.
        val prefs = UiPreferences(sidebarWidth = PaneSizing.SIDEBAR_MAX)
        assertEquals(PanelMode.Overlay, PanePlan.of(shell(800f, prefs), 800f, panelOpen = true).panel)
        // A quarter tile: compact, the sidebar is an overlay or hidden and the panel covers the conversation.
        val quarter = PanePlan.of(shell(480f), 480f, panelOpen = true)
        assertEquals(SidebarMode.Hidden, quarter.sidebar)
        assertEquals(PanelMode.Overlay, quarter.panel)
        assertEquals(SidebarMode.Overlay, PanePlan.of(shell(480f, compactOpen = true), 480f, panelOpen = false).sidebar)
    }

    @Test fun collapsedOrAbsentPanelsTakeNoSpace() {
        assertEquals(PanelMode.Hidden, PanePlan.of(shell(1600f), 1600f, panelOpen = false).panel)
        val collapsed = PanePlan.of(shell(1600f, UiPreferences(panelCollapsed = true)), 1600f, panelOpen = true)
        assertEquals(PanelMode.Hidden, collapsed.panel)
        assertEquals(0f, collapsed.panelWidth)
    }

    @Test fun savedWidthsAreClampedToTheirRangesAndToTheWindow() {
        val huge = UiPreferences(sidebarWidth = 5000f, panelWidth = 5000f)
        val plan = PanePlan.of(shell(1300f, huge), 1300f, panelOpen = true)
        assertTrue(plan.sidebarWidth <= PaneSizing.SIDEBAR_MAX)
        assertTrue(plan.sidebarWidth <= 1300f * PaneSizing.SIDEBAR_MAX_SHARE)
        assertTrue(1300f - plan.sidebarWidth - plan.panelWidth - 2 >= PaneSizing.CONVERSATION_MIN)
        val tiny = PanePlan.of(shell(1600f, UiPreferences(sidebarWidth = 1f, panelWidth = 1f)), 1600f, panelOpen = true)
        assertEquals(PaneSizing.SIDEBAR_MIN, tiny.sidebarWidth)
        assertEquals(PaneSizing.PANEL_MIN, tiny.panelWidth)
        assertEquals(PaneSizing.SIDEBAR_DEFAULT, PaneSizing.clampSidebar(Float.NaN))
    }

    @Test fun resizingAndCollapsingAreSavedPreferences() {
        var s = ShellState()
        s = ShellReducer.reduce(s, ShellCommand.ResizeSidebar(300f))
        s = ShellReducer.reduce(s, ShellCommand.ResizePanel(9999f))
        s = ShellReducer.reduce(s, ShellCommand.TogglePanel)
        assertEquals(300f, s.preferences.sidebarWidth)
        assertEquals(PaneSizing.PANEL_MAX, s.preferences.panelWidth)
        assertTrue(s.preferences.panelCollapsed)
        val decoded = UiPreferences.decode(UiPreferences.encode(s.preferences))
        assertEquals(s.preferences, decoded)
        // Hand-edited or older files are brought back into range; files from builds without these fields keep defaults.
        assertEquals(PaneSizing.SIDEBAR_MAX, UiPreferences.decode("""{"schema":1,"sidebarWidth":99999}""").sidebarWidth)
        assertEquals(PaneSizing.PANEL_DEFAULT, UiPreferences.decode("""{"schema":1}""").panelWidth)
    }

    @Test fun thePaletteClosesOnLockAndEscape() {
        val open = ShellReducer.reduce(ShellState(), ShellCommand.OpenPalette(newTab = true))
        assertEquals(PaletteRequest(newTab = true), open.palette)
        assertEquals(null, ShellReducer.reduce(open, ShellCommand.Lock).palette)
        assertEquals(null, ShellReducer.reduce(open, ShellCommand.CloseOverlays).palette)
        assertEquals(null, ShellReducer.reduce(open, ShellCommand.ClosePalette).palette)
    }
}
