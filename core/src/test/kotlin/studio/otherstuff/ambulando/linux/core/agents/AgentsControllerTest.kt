package studio.otherstuff.ambulando.linux.core.agents

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.core.session.WorkspaceView
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class AgentsControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val installationNpub = NostrKeys.npub(NostrKeys.publicKeyHex(ByteArray(32) { 0x22 }))!!
    private val installationId = AutopilotControlPlane.installationId(installationNpub)!!

    @After fun tearDown() = scope.cancel()

    private fun session(locked: Boolean = false, workspace: String? = "ws-a") = SessionState(
        identity = if (locked) IdentityView.Locked("npub1me") else IdentityView.Unlocked("npub1me"),
        activeWorkspaceId = workspace,
        workspaces = listOf(WorkspaceView("ws-a", "c", "w", "Studio", "nstack.example", true, false), WorkspaceView("ws-b", "c", "w2", "Lab", "nstack.example", true, false)),
    )

    private inner class FakeSource : AgentsSource {
        var stored = listOf(AutopilotControlPlane.StoredConnection("conn-1", "Desk Autopilot", installationId, "https://autopilot.example", installationNpub))
        var advertisedList = emptyList<String>()
        var gate: CompletableDeferred<Unit>? = null
        var failure: Exception? = null
        val reads = CopyOnWriteArrayList<String>()
        override suspend fun storedConnections(boundaryId: String) = stored.also { reads += "stored:$boundaryId" }
        override suspend fun advertised(boundaryId: String) = advertisedList.also { reads += "advertised:$boundaryId" }
        override suspend fun status(boundaryId: String, target: AutopilotControlPlane.Target.Endpoint): AutopilotControlPlane.Status {
            reads += "status:$boundaryId:${target.origin.url}"
            gate?.await()
            failure?.let { throw it }
            return AutopilotControlPlane.Status(target.origin.url, installationId, installationNpub, listOf(AutopilotControlPlane.Agent("a", installationNpub, "Helper", "", true)))
        }
    }

    private fun AgentsController.await(what: String, check: (AgentsState) -> Boolean): AgentsState = runBlocking {
        try { withTimeout(5_000) { while (!check(state.value)) delay(10); state.value } }
        catch (e: Exception) { throw AssertionError("Timed out waiting for $what; state was ${state.value}", e) }
    }

    @Test fun checkReadsTheSingleStoredAutopilot() {
        val source = FakeSource()
        val c = AgentsController(MutableStateFlow(session()), source, scope).also { it.start() }
        c.await("available") { it.available }
        c.check()
        val s = c.await("status") { it.status != null && !it.checking }
        assertEquals("Desk Autopilot", s.status!!.storedName)
        assertEquals(listOf("Helper"), s.status!!.agents.map { it.name })
        assertEquals("Studio", s.workspaceLabel)
        assertTrue(source.reads.none { it.startsWith("advertised") }, "the descriptor hint is not read when a connection is stored")
    }

    @Test fun nothingStoredAndNothingTypedAsksForAnAddress() {
        val source = FakeSource().apply { stored = emptyList() }
        val c = AgentsController(MutableStateFlow(session()), source, scope).also { it.start() }
        c.await("available") { it.available }
        c.check()
        val s = c.await("problem") { it.problem != null && !it.checking }
        assertNull(s.status)
        assertTrue(source.reads.none { it.startsWith("status") })
        c.select(AutopilotControlPlane.MANUAL)
        c.updateAddress("https://typed.example")
        c.check()
        c.await("typed status") { it.status?.origin == "https://typed.example" }
    }

    @Test fun lockAndWorkspaceSwitchClearTheStatus() {
        val source = FakeSource()
        val flow = MutableStateFlow(session())
        val c = AgentsController(flow, source, scope).also { it.start() }
        c.await("available") { it.available }
        c.check()
        c.await("status") { it.status != null }
        flow.value = session(workspace = "ws-b")
        val switched = c.await("cleared") { it.status == null && it.workspaceLabel == "Lab" }
        assertTrue(switched.available)
        c.check()
        c.await("status b") { it.status != null }
        flow.value = session(locked = true)
        val locked = c.await("locked") { !it.available }
        assertNull(locked.status)
        assertTrue(locked.stored.isEmpty())
    }

    @Test fun aReadFinishingAfterLockIsDropped() {
        val source = FakeSource().apply { gate = CompletableDeferred() }
        val flow = MutableStateFlow(session())
        val c = AgentsController(flow, source, scope).also { it.start() }
        c.await("available") { it.available }
        c.check()
        runBlocking { withTimeout(2_000) { while (source.reads.none { it.startsWith("status") }) delay(10) } }
        flow.value = session(locked = true)
        c.await("locked") { !it.available }
        source.gate!!.complete(Unit)
        runBlocking { delay(200) }
        assertNull(c.state.value.status)
    }

    @Test fun failuresAreShownInPlainWords() {
        val source = FakeSource().apply { failure = AutopilotControlPlane.Failure.NoReadAuthority() }
        val c = AgentsController(MutableStateFlow(session()), source, scope).also { it.start() }
        c.await("available") { it.available }
        c.check()
        val s = c.await("problem") { it.problem != null && !it.checking }
        assertTrue(s.problem!!.contains("read access"))
    }
}
