package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.v2.runComposeUiTest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.JsonObject
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.linux.core.agents.AgentsController
import studio.otherstuff.ambulando.linux.core.agents.AgentsSource
import studio.otherstuff.ambulando.linux.core.agents.AutopilotControlPlane
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactEntry
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHost
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostAvailability
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostEvent
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostExit
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactList
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactSource
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactWindowHandle
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactWindowListener
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactsController
import studio.otherstuff.ambulando.linux.core.artefacts.VerifiedHtml
import studio.otherstuff.ambulando.linux.core.artefacts.ViewerAvailability
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.work.ArtefactItem
import studio.otherstuff.ambulando.linux.core.work.ArtefactKind
import studio.otherstuff.ambulando.linux.core.work.ChannelRef
import studio.otherstuff.ambulando.linux.core.work.WorkController
import studio.otherstuff.ambulando.linux.core.work.WorkKind
import studio.otherstuff.ambulando.linux.core.work.WorkSnapshot
import studio.otherstuff.ambulando.linux.core.work.WorkSource
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.core.session.WorkspaceView
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The Artefacts and Agents screens over their controllers, with a fake source, viewer and Autopilot. Compose only. */
@OptIn(ExperimentalTestApi::class)
class ArtefactsAgentsUiTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @AfterTest fun tearDown() = scope.cancel()

    private val session = MutableStateFlow(
        SessionState(
            identity = IdentityView.Unlocked("npub1me"),
            activeWorkspaceId = "ws-a",
            workspaces = listOf(WorkspaceView("ws-a", "c", "w", "Studio", "nstack.example", true, false)),
        ),
    )

    private class Source : ArtefactSource {
        override fun observe(boundaryId: String, channelId: String?): Flow<ArtefactList> =
            flowOf(ArtefactList(listOf(ArtefactEntry("f1", "Launch plan.html", "c1", "2026-12-17T10:00:00Z", 2048L)), 2))
        override suspend fun refresh(boundaryId: String, scopeId: String?) = Unit
        override suspend fun html(boundaryId: String, fileId: String) = VerifiedHtml(fileId, "v1", 4, "<p>synthetic</p>")
    }

    private class Host(private val availability: ArtefactHostAvailability) : ArtefactHost {
        val listeners = CopyOnWriteArrayList<ArtefactWindowListener>()
        val closed = CopyOnWriteArrayList<Boolean>()
        override suspend fun availability() = availability
        override fun open(spec: JsonObject, listener: ArtefactWindowListener): ArtefactWindowHandle {
            listeners += listener
            return object : ArtefactWindowHandle {
                override val alive = true
                override fun close() { closed += true; listener.onExit(ArtefactHostExit(0, true, "app-request")) }
            }
        }
    }

    @Test fun artefactsOpenInAViewerWindowAndCloseFromTheList() = runComposeUiTest {
        val host = Host(ArtefactHostAvailability.Available("WebKitGTK 2.52"))
        val opened = CopyOnWriteArrayList<String>()
        val controller = ArtefactsController(session, Source(), host, scope) { opened += it; null }.also { it.start() }
        setContent { AmbulandoTheme(dark = false) { ArtefactsScreen(controller, FocusRegions()) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefact-row").fetchSemanticsNodes().size == 1 }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefacts-viewer-available").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Launch plan.html").assertExists()
        onNodeWithTag("artefacts-other").assertExists()
        onNodeWithTag("artefact-open").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefact-window").fetchSemanticsNodes().size == 1 }
        // A link the person clicked inside the artefact is offered, and opens only after confirmation.
        host.listeners.single().onEvent(ArtefactHostEvent.NavigationRefused("https://docs.example/x", userGesture = true, newWindow = false))
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefacts-external-offer").fetchSemanticsNodes().isNotEmpty() }
        assertTrue(opened.isEmpty())
        onNodeWithTag("artefacts-open-external").performClick()
        waitUntil(timeoutMillis = 5_000) { opened.isNotEmpty() }
        assertEquals("https://docs.example/x", opened.single())
        onNode(hasContentDescription("Close the Launch plan.html window")).performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefact-window").fetchSemanticsNodes().isEmpty() }
        assertEquals(1, host.closed.size)
    }

    @Test fun unavailableViewerExplainsWhatToInstallAndDisablesOpen() = runComposeUiTest {
        val host = Host(ArtefactHostAvailability.Unavailable("bubblewrap is not installed, so web content cannot be sandboxed.", "Install it with: sudo apt-get install -y bubblewrap"))
        val controller = ArtefactsController(session, Source(), host, scope) { null }.also { it.start() }
        setContent { AmbulandoTheme(dark = false) { ArtefactsScreen(controller, FocusRegions()) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefacts-viewer-unavailable").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Install it with: sudo apt-get install -y bubblewrap").assertExists()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefact-open").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithTag("artefact-open").assertIsNotEnabled()
        assertTrue(host.listeners.isEmpty())
    }

    @Test fun agentsShowTheVerifiedAutopilotReadOnly() = runComposeUiTest {
        val installation = NostrKeys.npub(NostrKeys.publicKeyHex(ByteArray(32) { 0x22 }))!!
        val id = AutopilotControlPlane.installationId(installation)!!
        val source = object : AgentsSource {
            override suspend fun storedConnections(boundaryId: String) =
                listOf(AutopilotControlPlane.StoredConnection("conn-1", "Desk Autopilot", id, "https://autopilot.example", installation))
            override suspend fun advertised(boundaryId: String) = emptyList<String>()
            override suspend fun status(boundaryId: String, target: AutopilotControlPlane.Target.Endpoint) = AutopilotControlPlane.Status(
                target.origin.url, id, installation,
                listOf(AutopilotControlPlane.Agent("helper", installation, "Synthetic helper", "Answers questions", canInstruct = false)),
            )
        }
        val controller = AgentsController(session, source, scope).also { it.start() }
        setContent { AmbulandoTheme(dark = false) { AgentsScreen(controller, FocusRegions()) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("agents-status").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Synthetic helper").assertExists()
        onNodeWithText("Read only for you", substring = true).assertExists()
        onNodeWithText("Desk Autopilot").assertExists()
    }

    private class Work : WorkSource {
        val snapshot = WorkSnapshot(
            artefacts = listOf(
                ArtefactItem("a-html", ArtefactKind.Html, "Launch plan", "c1", "2026-12-17T10:00:00Z", "f1"),
                ArtefactItem("a-doc", ArtefactKind.Document, "Field notes", "c1", "2026-12-16T10:00:00Z", null),
            ),
            channels = listOf(ChannelRef("c1", "general", false)),
        )
        override fun observe(boundaryId: String): Flow<WorkSnapshot> = flowOf(snapshot)
        override suspend fun refresh(boundaryId: String, kinds: Set<WorkKind>) = Unit
    }

    @Test fun artefactsPageOpensHtmlRowsInTheViewerAndLeavesDocumentsDisabled() = runComposeUiTest {
        val host = Host(ArtefactHostAvailability.Available("WebKitGTK 2.52"))
        val artefacts = ArtefactsController(session, Source(), host, scope) { null }.also { it.start() }
        val work = WorkController(session, Work(), scope).also { it.start() }
        setContent { AmbulandoTheme(dark = false) { ArtefactsPage(work, artefacts, FocusRegions()) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefact-row-a-html").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Field notes").assertExists()
        onNodeWithTag("artefacts-new").assertIsNotEnabled()
        // Nothing is opening yet: no row says so (a document has no file to open).
        assertTrue(onAllNodesWithText("Opening…").fetchSemanticsNodes().isEmpty())
        waitUntil(timeoutMillis = 5_000) { artefacts.state.value.viewer is ViewerAvailability.Available }
        onNodeWithTag("artefact-row-a-html").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefact-window").fetchSemanticsNodes().size == 1 }
        assertEquals(1, host.listeners.size)
        // A document has no Linux viewer: clicking it opens nothing.
        onNodeWithTag("artefact-row-a-doc").performClick()
        waitForIdle()
        assertEquals(1, host.listeners.size)
    }

    @Test fun artefactsPageNeverOpensWhenTheViewerIsUnavailable() = runComposeUiTest {
        val host = Host(ArtefactHostAvailability.Unavailable("bubblewrap is not installed, so web content cannot be sandboxed.", "Install it with: sudo apt-get install -y bubblewrap"))
        val artefacts = ArtefactsController(session, Source(), host, scope) { null }.also { it.start() }
        val work = WorkController(session, Work(), scope).also { it.start() }
        setContent { AmbulandoTheme(dark = false) { ArtefactsPage(work, artefacts, FocusRegions()) } }
        waitUntil(timeoutMillis = 5_000) { onAllNodesWithTag("artefacts-viewer-unavailable").fetchSemanticsNodes().isNotEmpty() }
        onNodeWithText("Install it with: sudo apt-get install -y bubblewrap", substring = true).assertExists()
        onNodeWithTag("artefact-row-a-html").performClick()
        waitForIdle()
        assertTrue(host.listeners.isEmpty())
    }
}
