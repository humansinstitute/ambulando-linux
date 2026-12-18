package studio.otherstuff.ambulando.linux.core.palette

import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.session.ChannelView
import studio.otherstuff.ambulando.linux.core.session.ChatTargetView
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.NavigationView
import studio.otherstuff.ambulando.linux.core.session.ScopeView
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.core.session.TabView
import studio.otherstuff.ambulando.linux.core.session.ThreadPanelView
import studio.otherstuff.ambulando.linux.core.session.WorkspaceView
import studio.otherstuff.ambulando.linux.core.workspace.TabKey
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CommandPaletteTest {
    private val studio = WorkspaceView("b-studio", "c1", "w-studio", "Studio", "nstack.example", enabled = true, accessRemoved = false)
    private val lab = WorkspaceView("b-lab", "c1", "w-lab", "Lab", "nstack.example", enabled = true, accessRemoved = false)
    private val paused = WorkspaceView("b-paused", "c1", "w-paused", "Paused", "nstack.example", enabled = false, accessRemoved = false)
    private val chat = ChatTargetView("w-studio", "general", "general")

    private val open = SessionState(
        identity = IdentityView.Unlocked("npub1me"),
        workspaces = listOf(studio, lab, paused),
        activeWorkspaceId = "b-studio",
        navigation = NavigationView(
            loaded = true,
            groups = listOf(
                ScopeView("s1", "Ambulando", false, listOf(ChannelView("general", "s1", "general", false), ChannelView("design", "s1", "design", true))),
                ScopeView("dm", "Direct messages", true, listOf(ChannelView("dm-ana", "dm", "Ana", false))),
            ),
        ),
        chat = chat,
        tabs = listOf(TabView(TabKey("general", null), "#general", active = true, unread = false, hasPanel = true), TabView(TabKey("design", null), "#design", false, true, false)),
        panel = ThreadPanelView(chat.copy(threadId = "t1")),
    )

    private fun titles(entries: List<PaletteEntry>) = entries.map { it.title }

    @Test fun listsTabsChannelsWorkspacesAndRealCommands() {
        val entries = CommandPalette.entries(ShellState(route = Route.Section(AppSection.Chat)), open)
        val t = titles(entries)
        assertEquals(listOf("#general", "#design"), t.take(2))
        assertTrue("#design" in t && "Ana" in t, "channels and direct messages: $t")
        assertTrue("Switch to Lab" in t)
        assertFalse(t.any { "Paused" in it } || t.any { "Studio" in it }, "only other enabled workspaces: $t")
        assertTrue(listOf("Open thread in a tab", "Close thread panel", "Collapse thread panel", "Close tab", "Next tab", "Lock", "Refresh data").all { it in t }, "$t")
        assertEquals("Ctrl+K".let { null }, entries.first { it.title == "#general" }.shortcut)
        assertEquals("Ctrl+W", entries.first { it.title == "Close tab" }.shortcut)
        assertEquals("Ctrl+Shift+L", entries.first { it.title == "Lock" }.shortcut)
        assertEquals(PaletteAction.Shell(ShellCommand.Open(Route.Settings)), entries.first { it.title == "Settings" }.action)
        assertEquals(entries.size, entries.map { it.id }.toSet().size, "ids are unique")
    }

    @Test fun lockedOrSignedOutListsNothingFromAWorkspace() {
        val locked = SessionState(identity = IdentityView.Locked("npub1me"))
        val t = titles(CommandPalette.entries(ShellState(), locked))
        assertFalse(t.any { it.startsWith("#") || it.startsWith("Switch to") || it == "Lock" || it == "Close tab" || "thread" in it }, "$t")
        assertTrue("Settings" in t && "Diagnostics" in t)
        // Even a stale state that still names channels lists none of them unless unlocked.
        val stale = open.copy(identity = IdentityView.Locked("npub1me"))
        assertFalse(titles(CommandPalette.entries(ShellState(), stale)).any { it.startsWith("#") || it == "Ana" })
    }

    @Test fun commandsThatWouldDoNothingAreNotOffered() {
        val single = open.copy(tabs = open.tabs.take(1), panel = null)
        val t = titles(CommandPalette.entries(ShellState(), single))
        assertFalse("Next tab" in t || "Close thread panel" in t || "Back" in t, "$t")
    }

    /** Review finding: Close tab acts only while the tab strip is on screen, so it is offered only then. */
    @Test fun closeTabIsOfferedOnlyWhereItWorks() {
        val chatShown = ShellState(route = Route.Section(AppSection.Chat))
        assertTrue("Close tab" in titles(CommandPalette.entries(chatShown, open)))
        assertFalse("Close tab" in titles(CommandPalette.entries(ShellState(route = Route.Settings), open)))
        assertFalse("Close tab" in titles(CommandPalette.entries(ShellState(route = Route.Home), open)))
    }

    @Test fun filteringMatchesInOrderAndRanksPrefixesFirst() {
        val entries = CommandPalette.entries(ShellState(), open)
        assertEquals("#design", CommandPalette.filter(entries, "des").first().title)
        assertEquals("#design", CommandPalette.filter(entries, "#des").first().title)
        assertEquals("Lock", CommandPalette.filter(entries, "lock").first().title)
        assertTrue(CommandPalette.filter(entries, "dgn").any { it.title == "#design" }, "subsequence")
        assertTrue(CommandPalette.filter(entries, "zzzz").isEmpty())
        // A scattered match from a word start ranks above one that starts mid-word.
        assertTrue(CommandPalette.score("deploys", "des")!! > CommandPalette.score("hide sidebar", "des")!!)
        assertEquals(entries.take(CommandPalette.MAX_RESULTS), CommandPalette.filter(entries, "  "))
    }
}
