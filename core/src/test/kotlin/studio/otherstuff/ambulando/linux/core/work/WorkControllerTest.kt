package studio.otherstuff.ambulando.linux.core.work

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Test
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.core.session.WorkspaceView
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WorkControllerTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    @After fun tearDown() = scope.cancel()

    private fun session(locked: Boolean = false, workspace: String? = "ws-a") = SessionState(
        identity = if (locked) IdentityView.Locked("npub1me") else IdentityView.Unlocked("npub1me"),
        activeWorkspaceId = workspace,
        workspaces = listOf(WorkspaceView("ws-a", "c", "w", "Studio", "nstack.example", true, false), WorkspaceView("ws-b", "c", "w2", "Lab", "nstack.example", true, false)),
    )

    private class Source(val failFor: String? = null) : WorkSource {
        val refreshes = CopyOnWriteArrayList<Pair<String, Set<WorkKind>>>()
        override fun observe(boundaryId: String): Flow<WorkSnapshot> =
            if (boundaryId == failFor) flow { throw IllegalStateException("store") }
            else flowOf(WorkSnapshot(tasks = listOf(TaskItem("t-$boundaryId", "Task", null, "new", "pebble", null, null, "c1", ""))))
        override suspend fun refresh(boundaryId: String, kinds: Set<WorkKind>) { refreshes += boundaryId to kinds }
    }

    private fun WorkController.await(what: String, check: (WorkState) -> Boolean): WorkState = runBlocking {
        try { withTimeout(5_000) { while (!check(state.value)) delay(10); state.value } }
        catch (e: Exception) { throw AssertionError("Timed out waiting for $what; state was ${state.value}", e) }
    }

    @Test fun listsFollowTheWorkspaceAndClearOnLock() {
        val flow = MutableStateFlow(session())
        val c = WorkController(flow, Source(), scope).also { it.start() }
        c.await("ws-a lists") { it.loaded && it.snapshot.tasks.singleOrNull()?.id == "t-ws-a" }
        flow.value = session(workspace = "ws-b")
        c.await("ws-b lists") { it.snapshot.tasks.singleOrNull()?.id == "t-ws-b" }
        flow.value = session(locked = true, workspace = "ws-b")
        val locked = c.await("cleared") { !it.available }
        assertTrue(locked.snapshot.tasks.isEmpty())
        assertFalse(locked.loaded)
    }

    @Test fun refreshGoesToTheWorkspaceInFrontAndNothingWhileLocked() {
        val flow = MutableStateFlow(session(locked = true))
        val source = Source()
        val c = WorkController(flow, source, scope).also { it.start() }
        c.refresh(setOf(WorkKind.Tasks))
        Thread.sleep(100)
        assertTrue(source.refreshes.isEmpty())
        flow.value = session()
        c.await("available") { it.available }
        c.refresh(setOf(WorkKind.Docs, WorkKind.Files))
        runBlocking { withTimeout(5_000) { while (source.refreshes.isEmpty()) delay(10) } }
        assertEquals("ws-a" to setOf(WorkKind.Docs, WorkKind.Files), source.refreshes.single())
    }

    @Test fun aStoreFailureIsReportedWithoutContent() {
        val c = WorkController(MutableStateFlow(session()), Source(failFor = "ws-a"), scope).also { it.start() }
        val failed = c.await("problem") { it.problem != null }
        assertTrue(failed.loaded)
        assertTrue(failed.snapshot.tasks.isEmpty())
    }
}
