package studio.otherstuff.ambulando.linux.core.work

import org.junit.Test
import studio.otherstuff.ambulando.core.transport.DocRecord
import studio.otherstuff.ambulando.core.transport.FileRecord
import studio.otherstuff.ambulando.core.transport.FolderRecord
import studio.otherstuff.ambulando.core.transport.TaskRecord
import java.time.Instant
import java.time.ZoneOffset
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class WorkTablesTest {
    private val general = ChannelRef("c1", "general", false)
    private val design = ChannelRef("c2", "design", false)

    private fun task(id: String, state: String, priority: String = "pebble", updated: String = "2026-12-10T10:00:00Z", assignee: String? = null, name: String? = null, channel: String = "c1", title: String = "Task $id") =
        TaskItem(id, title, null, state, priority, assignee, name, channel, updated)

    @Test fun statusGroupsFollowTheMacOrderAndFoldArchivedIntoDone() {
        val snapshot = WorkSnapshot(
            tasks = listOf(task("a", "done"), task("b", "in_progress"), task("c", "archived"), task("d", "ready"), task("e", "unknown")),
            channels = listOf(general),
        )
        val groups = TaskTable.groups(snapshot, "", TaskSort.Updated, TaskGrouping.Status)
        assertEquals(listOf("new", "ready", "in_progress", "done"), groups.map { it.id })
        assertEquals(setOf("a", "c"), groups.last().rows.map { it.id }.toSet())
    }

    @Test fun searchMatchesTitleAndChannelOnly() {
        val snapshot = WorkSnapshot(tasks = listOf(task("a", "new", title = "Launch checklist"), task("b", "new", channel = "c2")), channels = listOf(general, design))
        assertEquals(listOf("a"), TaskTable.filtered(snapshot, "launch").map { it.id })
        assertEquals(listOf("b"), TaskTable.filtered(snapshot, "design").map { it.id })
        assertTrue(TaskTable.filtered(snapshot, "nothing like this").isEmpty())
    }

    @Test fun sizeSortPutsRocksFirst() {
        val rows = listOf(task("s", "new", "sand"), task("r", "new", "rock"), task("p", "new", "pebble"))
        assertEquals(listOf("r", "p", "s"), TaskTable.sorted(rows, TaskSort.Size).map { it.id })
    }

    @Test fun assigneeGroupsNamePeopleAndKeepUnassignedLast() {
        val snapshot = WorkSnapshot(tasks = listOf(task("a", "new"), task("b", "new", assignee = "npub1x", name = "Ada")), channels = listOf(general))
        val groups = TaskTable.groups(snapshot, "", TaskSort.Updated, TaskGrouping.Assignee)
        assertEquals(listOf("Ada", "Unassigned"), groups.map { it.title })
    }

    @Test fun deckInProgressIsAtMostFiveNewestFirstWithTheFullCount() {
        val tasks = (1..7).map { task("t$it", "in_progress", updated = "2026-12-1${it}T10:00:00Z") } + task("x", "review")
        val snapshot = WorkSnapshot(tasks = tasks, channels = listOf(general))
        assertEquals(listOf("t7", "t6", "t5", "t4", "t3"), TaskTable.inProgress(snapshot).map { it.id })
        assertEquals(7, TaskTable.inProgressCount(snapshot))
    }

    @Test fun artefactTypeFilterAndUpdatedBuckets() {
        val now = Instant.parse("2026-12-18T12:00:00Z")
        val snapshot = WorkSnapshot(
            artefacts = listOf(
                ArtefactItem("h", ArtefactKind.Html, "Plan", "c1", "2026-12-18T09:00:00Z", "h"),
                ArtefactItem("d", ArtefactKind.Document, "Notes", "c1", "2026-11-01T09:00:00Z", null),
            ),
            channels = listOf(general),
        )
        assertEquals(listOf("h"), ArtefactTable.rows(snapshot, "", ArtefactKind.Html).map { it.id })
        val groups = ArtefactTable.groups(snapshot, "", null, ArtefactSort.Updated, ArtefactGrouping.Updated, now, ZoneOffset.UTC)
        assertEquals(listOf("Today", "Earlier"), groups.map { it.title })
    }

    @Test fun filesGroupByChannelWithFoldersOpenedOnRequestAndFlatWhileSearching() {
        val folder = FolderItem("f", "Brand", "c1", null, "2026-12-01T00:00:00Z")
        val snapshot = WorkSnapshot(
            files = listOf(
                FileItem("1", "logo.png", "image/png", 2048, "c1", "f", "2026-12-02T00:00:00Z"),
                FileItem("2", "notes.txt", "text/plain", 48, "c1", null, "2026-12-03T00:00:00Z"),
            ),
            folders = listOf(folder),
            channels = listOf(general, design),
        )
        val closed = FileTable.groups(snapshot, "", FileSort.Name, FileGrouping.Channel, emptySet())
        assertEquals(1, closed.size)
        assertEquals(listOf("folder:f", "file:2"), closed.single().entries.map { it.key })
        val open = FileTable.groups(snapshot, "", FileSort.Name, FileGrouping.Channel, setOf("f"))
        assertEquals(listOf("folder:f", "file:1", "file:2"), open.single().entries.map { it.key })
        val searching = FileTable.groups(snapshot, "logo", FileSort.Name, FileGrouping.Channel, emptySet())
        assertEquals(listOf("file:1"), searching.single().entries.map { it.key })
        assertEquals("PNG", FileKind.badge(snapshot.files[0]))
        assertEquals("Plain text", FileKind.word(snapshot.files[1]))
        assertEquals("48 bytes", FileKind.size(48))
        assertEquals("2 KB", FileKind.size(2048))
    }

    @Test fun assembleDropsRemovedArchivedAndHiddenRecordsAndSplitsArtefactFiles() {
        val channels = listOf(general)
        val tasks = listOf(
            TaskRecord("w", "t1", null, "c1", title = "Visible", description = null, state = "new", priority = "rock", assignedToNpub = "npub1me", rowVersion = 1, createdAt = "", updatedAt = ""),
            TaskRecord("w", "t2", null, "c1", title = "Gone", description = null, state = "new", priority = "rock", assignedToNpub = null, rowVersion = 1, createdAt = "", updatedAt = "", accessRemoved = true),
            TaskRecord("w", "t3", null, "hidden", title = "Elsewhere", description = null, state = "new", priority = "rock", assignedToNpub = null, rowVersion = 1, createdAt = "", updatedAt = ""),
        )
        val docs = listOf(
            DocRecord("w", "d1", null, "c1", null, "Doc", null, rowVersion = 1, createdAt = "", updatedAt = ""),
            DocRecord("w", "d2", null, "c1", null, "Archived doc", null, archived = true, rowVersion = 1, createdAt = "", updatedAt = ""),
        )
        val files = listOf(
            FileRecord("w", "f1", null, "c1", null, null, "page.html", contentType = "text/html", sizeBytes = 10, sha256 = null, createdAt = "", updatedAt = ""),
            FileRecord("w", "f2", null, "c1", null, null, "photo.png", contentType = "image/png", sizeBytes = 10, sha256 = null, createdAt = "", updatedAt = ""),
            FileRecord("w", "f3", null, "c1", null, null, "old.png", contentType = "image/png", sizeBytes = 10, sha256 = null, archived = true, createdAt = "", updatedAt = ""),
        )
        val folders = listOf(
            FolderRecord("w", "fo1", "c1", null, "Kept", updatedAt = ""),
            FolderRecord("w", "fo2", "c1", null, "Deleted", deleted = true, updatedAt = ""),
        )
        val snapshot = RuntimeWorkSource.assemble("npub1me", emptyMap(), channels, tasks, docs, files, folders)
        assertEquals(listOf("t1"), snapshot.tasks.map { it.id })
        assertEquals("You", snapshot.tasks.single().assigneeName)
        assertEquals(listOf("d1" to ArtefactKind.Document, "f1" to ArtefactKind.Html), snapshot.artefacts.map { it.id to it.kind })
        assertEquals(listOf("f2"), snapshot.files.map { it.id })
        assertEquals(listOf("fo1"), snapshot.folders.map { it.id })
    }
}
