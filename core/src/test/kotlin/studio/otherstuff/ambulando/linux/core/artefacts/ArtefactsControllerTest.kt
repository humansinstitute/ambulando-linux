package studio.otherstuff.ambulando.linux.core.artefacts

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Test
import studio.otherstuff.ambulando.linux.core.session.ChannelView
import studio.otherstuff.ambulando.linux.core.session.ChatTargetView
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.NavigationView
import studio.otherstuff.ambulando.linux.core.session.ScopeView
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The Artefacts section's lifecycle with a fake source and a fake viewer: what
 * is listed for which boundary, what reaches the viewer, and that lock, account
 * change, workspace switch and exit close every window.
 */
class ArtefactsControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val alice = "npub1alice"
    private val bob = "npub1bob"

    @After fun tearDown() = scope.cancel()

    private fun session(npub: String? = alice, locked: Boolean = false, workspace: String? = "ws-a", channel: String? = "c1") = SessionState(
        identity = when {
            npub == null -> IdentityView.None
            locked -> IdentityView.Locked(npub)
            else -> IdentityView.Unlocked(npub)
        },
        activeWorkspaceId = workspace,
        navigation = NavigationView(true, listOf(ScopeView("s1", "Scope", false, listOf(ChannelView("c1", "s1", "general", false), ChannelView("c2", "s1", "design", false))))),
        chat = channel?.let { ChatTargetView("w", it, if (it == "c1") "general" else "design") },
    )

    private class FakeSource : ArtefactSource {
        val lists = MutableStateFlow<Map<Pair<String, String?>, ArtefactList>>(emptyMap())
        val fetched = CopyOnWriteArrayList<Pair<String, String>>()
        val refreshed = CopyOnWriteArrayList<Pair<String, String?>>()
        var gate: CompletableDeferred<Unit>? = null
        var html = "<p id=x>synthetic</p>"
        var failure: Exception? = null

        override fun observe(boundaryId: String, channelId: String?): Flow<ArtefactList> =
            lists.map { it[boundaryId to channelId] ?: ArtefactList(emptyList(), 0) }

        override suspend fun refresh(boundaryId: String, scopeId: String?) { refreshed += boundaryId to scopeId }

        override suspend fun html(boundaryId: String, fileId: String): VerifiedHtml {
            fetched += boundaryId to fileId
            gate?.await()
            failure?.let { throw it }
            return VerifiedHtml(fileId, "v-$fileId", 3, html)
        }
    }

    private class FakeHost(var availability: ArtefactHostAvailability = ArtefactHostAvailability.Available("WebKitGTK test")) : ArtefactHost {
        inner class Window(val spec: JsonObject, val listener: ArtefactWindowListener) : ArtefactWindowHandle {
            @Volatile var closed = false
            override val alive: Boolean get() = !closed
            override fun close() {
                if (closed) return
                closed = true
                listener.onEvent(ArtefactHostEvent.Closed("app-request"))
                listener.onExit(ArtefactHostExit(0, requested = true, lastClosedReason = "app-request"))
            }
        }

        val windows = CopyOnWriteArrayList<Window>()
        override suspend fun availability() = availability
        override fun open(spec: JsonObject, listener: ArtefactWindowListener): ArtefactWindowHandle = Window(spec, listener).also { windows += it }
    }

    private val entry1 = ArtefactEntry("f1", "Report\u0007.html", "c1", "2026-12-17T10:00:00Z", 120)
    private val entry2 = ArtefactEntry("f2", "Chart.html", "c1", "2026-12-17T10:00:00Z", 80)

    private fun setup(state: SessionState = session()): Triple<ArtefactsController, FakeSource, FakeHost> {
        val source = FakeSource()
        source.lists.value = mapOf(
            ("ws-a" to "c1") to ArtefactList(listOf(entry1, entry2), 1),
            ("ws-b" to "c1") to ArtefactList(listOf(ArtefactEntry("f9", "Other.html", "c1", "", null)), 0),
        )
        val host = FakeHost()
        val flow = MutableStateFlow(state)
        val opened = CopyOnWriteArrayList<String>()
        val controller = ArtefactsController(flow, source, host, scope) { url -> opened += url; null }
        sessions[controller] = flow
        openedLinks[controller] = opened
        controller.start()
        return Triple(controller, source, host)
    }

    private val sessions = HashMap<ArtefactsController, MutableStateFlow<SessionState>>()
    private val openedLinks = HashMap<ArtefactsController, MutableList<String>>()

    private fun ArtefactsController.await(what: String, check: (ArtefactsState) -> Boolean): ArtefactsState = runBlocking {
        try {
            withTimeout(5_000) {
                while (!check(state.value)) delay(10)
                state.value
            }
        } catch (e: Exception) {
            throw AssertionError("Timed out waiting for $what; state was ${state.value}", e)
        }
    }

    private fun ArtefactsController.openShown(fileId: String, host: FakeHost): FakeHost.Window {
        val before = host.windows.size
        open(fileId)
        await("window for $fileId") { s -> s.windows.any { it.fileId == fileId } }
        return host.windows[before]
    }

    @Test fun listsTheOpenChannelsHtmlArtefactsForTheUnlockedAccount() {
        val (c, _, _) = setup()
        val s = c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        assertEquals(listOf("f1", "f2"), s.items.map { it.fileId })
        assertEquals(1, s.otherArtefacts)
        assertEquals("general", s.channelLabel)
    }

    @Test fun lockedAccountSeesNothing() {
        val (c, source, _) = setup(session(locked = true))
        c.await("viewer checked") { it.viewer is ViewerAvailability.Available }
        runBlocking { delay(100) }
        assertTrue(c.state.value.items.isEmpty())
        c.open("f1")
        runBlocking { delay(100) }
        assertTrue(source.fetched.isEmpty())
    }

    @Test fun openSendsOnlyTheCspDocumentAndACleanTitle() {
        val (c, source, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val w = c.openShown("f1", host)
        assertEquals(listOf("ws-a" to "f1"), source.fetched.toList())
        assertEquals(setOf("protocol", "title", "app_id", "document"), w.spec.keys)
        assertEquals("Report.html", w.spec["title"]!!.jsonPrimitive.content)
        val doc = w.spec["document"]!!.jsonPrimitive.content
        assertTrue(doc.startsWith(ArtefactHostPolicy.documentPrefix))
        assertTrue(doc.endsWith("<p id=x>synthetic</p></body></html>"))
        assertEquals(3, c.state.value.windows.single().versionNumber)
        w.listener.onEvent(ArtefactHostEvent.Loaded)
        c.await("shown") { it.windows.single().shown }
    }

    @Test fun lockClosesEveryWindowAndClearsTheList() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        val b = c.openShown("f2", host)
        sessions.getValue(c).value = session(locked = true)
        val s = c.await("locked") { it.windows.isEmpty() && it.items.isEmpty() }
        assertTrue(a.closed && b.closed)
        assertNull(s.channelLabel)
        assertNull(s.notice, "a requested close is not reported as a problem")
    }

    @Test fun workspaceSwitchClosesWindowsAndShowsTheOtherWorkspace() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        sessions.getValue(c).value = session(workspace = "ws-b")
        val s = c.await("other workspace") { it.items.map { i -> i.fileId } == listOf("f9") }
        assertTrue(a.closed)
        assertTrue(s.windows.isEmpty())
    }

    @Test fun accountChangeClosesWindows() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        sessions.getValue(c).value = session(npub = bob)
        c.await("closed") { it.windows.isEmpty() }
        assertTrue(a.closed)
    }

    @Test fun channelSwitchKeepsWindowsOfTheSameWorkspace() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        sessions.getValue(c).value = session(channel = "c2")
        c.await("design list") { it.channelLabel == "design" && it.loaded }
        assertTrue(!a.closed)
        assertEquals(1, c.state.value.windows.size)
    }

    @Test fun lockWhileFetchingOpensNothing() {
        val (c, source, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        source.gate = CompletableDeferred()
        c.open("f1")
        c.await("opening") { it.opening == "f1" }
        sessions.getValue(c).value = session(locked = true)
        c.await("cleared") { it.items.isEmpty() }
        source.gate!!.complete(Unit)
        runBlocking { delay(200) }
        assertTrue(host.windows.isEmpty(), "no viewer started after the account locked")
    }

    @Test fun unavailableViewerRefusesWithoutFetching() {
        val source = FakeSource().apply { lists.value = mapOf(("ws-a" to "c1") to ArtefactList(listOf(entry1), 0)) }
        val host = FakeHost(ArtefactHostAvailability.Unavailable("bubblewrap is not installed", "Install it with: x"))
        val c = ArtefactsController(MutableStateFlow(session()), source, host, scope) { null }
        c.start()
        val s = c.await("unavailable") { it.loaded && it.viewer is ViewerAvailability.Unavailable }
        assertEquals("Install it with: x", (s.viewer as ViewerAvailability.Unavailable).advice)
        c.open("f1")
        c.await("notice") { it.notice != null }
        assertTrue(source.fetched.isEmpty())
        assertTrue(host.windows.isEmpty())
    }

    @Test fun fetchFailureIsReportedAndNothingOpens() {
        val (c, source, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        source.failure = ArtefactProblem("This artefact did not match its saved digest, so it was not opened.")
        c.open("f1")
        val s = c.await("notice") { it.notice != null && it.opening == null }
        assertTrue(s.notice!!.contains("digest"))
        assertTrue(host.windows.isEmpty())
    }

    @Test fun unexpectedViewerExitIsReportedButAWindowCloseIsNot() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        a.listener.onEvent(ArtefactHostEvent.Closed("window"))
        a.listener.onExit(ArtefactHostExit(0, requested = false, lastClosedReason = "window"))
        c.await("removed") { it.windows.isEmpty() }
        assertNull(c.state.value.notice)
        val b = c.openShown("f2", host)
        b.listener.onExit(ArtefactHostExit(139, requested = false, lastClosedReason = null))
        val s = c.await("crash noticed") { it.windows.isEmpty() && it.notice != null }
        assertTrue(s.notice!!.contains("stopped unexpectedly"))
    }

    @Test fun webProcessCrashIsReported() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        a.listener.onEvent(ArtefactHostEvent.WebProcessTerminated)
        c.await("notice") { it.notice?.contains("stopped") == true }
    }

    @Test fun onlyClickedHttpsLinksAreOfferedAndOpenedAfterConfirmation() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        a.listener.onEvent(ArtefactHostEvent.NavigationRefused("https://scripted.example/", userGesture = false, newWindow = false))
        a.listener.onEvent(ArtefactHostEvent.NavigationRefused("http://plain.example/", userGesture = true, newWindow = false))
        a.listener.onEvent(ArtefactHostEvent.NavigationRefused("https://u:p@cred.example/", userGesture = true, newWindow = false))
        runBlocking { delay(50) }
        assertNull(c.state.value.externalOffer)
        a.listener.onEvent(ArtefactHostEvent.NavigationRefused("https://docs.example/page", userGesture = true, newWindow = true))
        val offer = assertNotNull(c.await("offer") { it.externalOffer != null }.externalOffer)
        assertEquals("docs.example", offer.host)
        assertTrue(openedLinks.getValue(c).isEmpty(), "nothing opens before the person confirms")
        c.openExternal()
        runBlocking { withTimeout(2_000) { while (openedLinks.getValue(c).isEmpty()) delay(10) } }
        assertEquals(listOf("https://docs.example/page"), openedLinks.getValue(c).toList())
        assertNull(c.state.value.externalOffer)
    }

    @Test fun linkOfferIsWithdrawnWhenItsWindowCloses() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        val b = c.openShown("f2", host)
        a.listener.onEvent(ArtefactHostEvent.NavigationRefused("https://docs.example/a", userGesture = true, newWindow = false))
        c.await("offer from a") { it.externalOffer?.url == "https://docs.example/a" }
        // Another window closing leaves a's offer alone.
        c.close(c.state.value.windows.first { it.fileId == "f2" }.windowId)
        assertTrue(b.closed)
        assertNotNull(c.state.value.externalOffer)
        // The person closes a's viewer window themselves: its exit withdraws the offer.
        a.listener.onExit(ArtefactHostExit(0, requested = false, lastClosedReason = "window"))
        c.await("withdrawn") { it.externalOffer == null }
        c.openExternal()
        runBlocking { delay(100) }
        assertTrue(openedLinks.getValue(c).isEmpty(), "a withdrawn offer opens nothing")
    }

    @Test fun lockWithdrawsALinkOffer() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        a.listener.onEvent(ArtefactHostEvent.NavigationRefused("https://docs.example/b", userGesture = true, newWindow = false))
        c.await("offer") { it.externalOffer != null }
        sessions.getValue(c).value = session(locked = true)
        c.await("locked") { it.externalOffer == null && it.windows.isEmpty() }
        assertTrue(a.closed)
    }

    @Test fun sameArtefactIsNotOpenedTwiceAndWindowsAreBounded() {
        val (c, source, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        c.openShown("f1", host)
        c.open("f1")
        c.await("already open") { it.notice?.contains("already open") == true }
        assertEquals(1, source.fetched.size)
        // Fill up to the limit with distinct files.
        val many = (1..ArtefactsController.MAX_WINDOWS).map { ArtefactEntry("m$it", "M$it.html", "c1", "", null) }
        source.lists.value = source.lists.value + (("ws-a" to "c1") to ArtefactList(listOf(entry1) + many, 0))
        c.await("many") { it.items.size == many.size + 1 }
        many.take(ArtefactsController.MAX_WINDOWS - 1).forEach { c.openShown(it.fileId, host) }
        c.clearNotice()
        c.open(many.last().fileId)
        c.await("limit") { it.notice?.contains("at most") == true }
        assertEquals(ArtefactsController.MAX_WINDOWS, host.windows.size)
    }

    @Test fun closeAllOnExitClosesEveryWindow() {
        val (c, _, host) = setup()
        c.await("list") { it.loaded && it.viewer is ViewerAvailability.Available }
        val a = c.openShown("f1", host)
        val b = c.openShown("f2", host)
        c.closeAll()
        c.await("closed") { it.windows.isEmpty() }
        assertTrue(a.closed && b.closed)
    }

    @Test fun refreshAsksForTheOpenChannelsScope() {
        val (c, source, _) = setup()
        c.await("list") { it.loaded }
        c.refresh()
        runBlocking { withTimeout(2_000) { while (source.refreshed.isEmpty()) delay(10) } }
        assertEquals("ws-a" to "s1", source.refreshed.single())
    }

    @Test fun boundaryNeedsAnUnlockedAccountAndAWorkspace() {
        assertNull(ArtefactsController.boundaryOf(session(locked = true)))
        assertNull(ArtefactsController.boundaryOf(session(workspace = null)))
        assertIs<ArtefactsController.Boundary>(ArtefactsController.boundaryOf(session()))
    }
}
