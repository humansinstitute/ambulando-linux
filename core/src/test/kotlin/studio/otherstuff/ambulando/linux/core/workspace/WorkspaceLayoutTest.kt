package studio.otherstuff.ambulando.linux.core.workspace

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkspaceLayoutTest {
    private fun keys(l: WorkspaceLayout) = l.tabs.map { it.channelId + (it.threadId?.let { t -> "/$t" } ?: "") }

    @Test fun theFirstConversationMakesATabAndLaterOnesReplaceTheTabInFront() {
        val one = WorkspaceLayout().focusOrReplace("a", null)
        assertEquals(listOf("a"), keys(one))
        val replaced = one.focusOrReplace("b", null)
        assertEquals(listOf("b"), keys(replaced))
        assertEquals(0, replaced.active)
    }

    @Test fun anExistingTabComesForwardInsteadOfADuplicate() {
        val l = WorkspaceLayout().focusOrReplace("a", null).openInNewTab("b", null)!!.openInNewTab("c", null)!!
        assertEquals(listOf("a", "b", "c"), keys(l))
        assertEquals(2, l.active)
        assertEquals(0, l.focusOrReplace("a", null).active)
        assertEquals(listOf("a", "b", "c"), keys(l.openInNewTab("b", null)!!))
        assertEquals(1, l.openInNewTab("b", null)!!.active)
        // A thread is a different conversation from its channel.
        assertEquals(listOf("a", "b", "c", "a/t"), keys(l.openInNewTab("a", "t")!!))
    }

    @Test fun newTabsOpenAfterTheOneInFrontUpToTheLimit() {
        var l = WorkspaceLayout().focusOrReplace("c0", null)
        for (n in 1 until WorkspaceLayout.MAX_TABS) l = l.openInNewTab("c$n", null)!!
        assertEquals(WorkspaceLayout.MAX_TABS, l.tabs.size)
        assertNull(l.openInNewTab("one-too-many", null))
        val middle = l.select(2).openInNewTab("c2", "thread")
        assertNull(middle, "full is full, wherever the new tab would go")
        val inserted = WorkspaceLayout().focusOrReplace("a", null).openInNewTab("c", null)!!.select(0).openInNewTab("b", null)!!
        assertEquals(listOf("a", "b", "c"), keys(inserted))
        assertEquals(1, inserted.active)
    }

    @Test fun closingFollowsEditorConventions() {
        val l = WorkspaceLayout(tabs = listOf("a", "b", "c", "d").map { TabTarget(it) }, active = 1)
        // Closing the tab in front brings its right-hand neighbour forward.
        assertEquals(listOf("a", "c", "d") to 1, l.close(1).let { keys(it) to it.active })
        // The last tab closing brings the left one forward.
        assertEquals(listOf("a", "b", "c") to 2, l.select(3).close(3).let { keys(it) to it.active })
        // Closing a tab before the one in front keeps the same tab in front.
        assertEquals("b", l.close(0).activeTab?.channelId)
        assertEquals("b", l.close(3).activeTab?.channelId)
        assertEquals(WorkspaceLayout(tabs = emptyList(), active = 0), WorkspaceLayout(tabs = listOf(TabTarget("a"))).close(0))
        assertEquals(l, l.close(9))
    }

    @Test fun nextPreviousAndMoveWrapAndStayInBounds() {
        val l = WorkspaceLayout(tabs = listOf("a", "b", "c").map { TabTarget(it) }, active = 2)
        assertEquals(0, l.next().active)
        assertEquals(1, l.previous().active)
        assertEquals(2, l.select(0).previous().active)
        assertEquals(listOf("a", "c", "b"), keys(l.moveActive(-1)))
        assertEquals(1, l.moveActive(-1).active)
        assertEquals(l, l.moveActive(1))
        assertEquals(l, l.select(7))
    }

    @Test fun onlyChannelTabsHaveAPanelAndItTravelsWithItsTab() {
        val l = WorkspaceLayout().focusOrReplace("a", null).withPanel("t1").openInNewTab("b", null)!!
        assertEquals("t1", l.tabs[0].panelThreadId)
        assertNull(l.tabs[1].panelThreadId)
        assertEquals("t1", l.focusOrReplace("a", null).activeTab?.panelThreadId)
        val threadTab = l.openInNewTab("a", "t2")!!
        assertEquals(threadTab, threadTab.withPanel("t3"))
        assertNull(l.select(0).withPanel(null).tabs[0].panelThreadId)
    }

    @Test fun validationDropsUnknownMalformedDuplicateAndExcessTabs() {
        val saved = WorkspaceLayout(
            tabs = listOf(
                TabTarget("gone"),
                TabTarget("a", panelThreadId = "t1"),
                TabTarget("a"),
                TabTarget("bad id"),
                TabTarget("b", threadId = "x\u0000"),
                TabTarget("b", threadId = "t2", panelThreadId = "panel-on-a-thread"),
            ) + (1..20).map { TabTarget("c$it") },
            active = 5,
        )
        val known = setOf("a", "b") + (1..20).map { "c$it" }
        val v = saved.validated { it in known }
        assertEquals(WorkspaceLayout.MAX_TABS, v.tabs.size)
        assertEquals(listOf("a", "b/t2"), keys(v).take(2))
        assertEquals("t1", v.tabs[0].panelThreadId)
        assertNull(v.tabs[1].panelThreadId)
        // The tab in front stays in front when it survives.
        assertEquals("b", v.activeTab?.channelId)
        assertEquals(WorkspaceLayout(), WorkspaceLayout(tabs = listOf(TabTarget("x")), active = 4).validated { false })
    }

    @Test fun decodingRefusesAnythingUnexpected() {
        val l = WorkspaceLayout().focusOrReplace("a", null).withPanel("t").openInNewTab("b", null)!!
        assertEquals(l, WorkspaceLayout.decode(WorkspaceLayout.encode(l)))
        assertNull(WorkspaceLayout.decode(null))
        assertNull(WorkspaceLayout.decode(""))
        assertNull(WorkspaceLayout.decode("{ not json"))
        assertNull(WorkspaceLayout.decode("""{"schema":99,"tabs":[]}"""))
        assertNull(WorkspaceLayout.decode("x".repeat(WorkspaceLayout.MAX_ENCODED_LENGTH + 1)))
        // Newer fields are ignored, not fatal.
        assertEquals(listOf("a"), WorkspaceLayout.decode("""{"schema":1,"tabs":[{"channelId":"a","colour":"red"}],"active":0,"zoom":2}""")?.tabs?.map { it.channelId })
        assertTrue(WorkspaceLayout.encode(l).length < 400, "IDs only")
    }
}
