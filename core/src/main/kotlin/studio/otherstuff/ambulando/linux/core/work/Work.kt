package studio.otherstuff.ambulando.linux.core.work

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import studio.otherstuff.ambulando.core.store.ScreenInvalidation
import studio.otherstuff.ambulando.core.store.docs
import studio.otherstuff.ambulando.core.store.files
import studio.otherstuff.ambulando.core.store.folders
import studio.otherstuff.ambulando.core.store.liveQuery
import studio.otherstuff.ambulando.core.store.people
import studio.otherstuff.ambulando.core.store.tasks
import studio.otherstuff.ambulando.core.surfaces.ArtefactType
import studio.otherstuff.ambulando.core.sync.SyncPriority
import studio.otherstuff.ambulando.core.sync.refreshDocs
import studio.otherstuff.ambulando.core.sync.refreshFiles
import studio.otherstuff.ambulando.core.sync.refreshTasks
import studio.otherstuff.ambulando.core.transport.DocRecord
import studio.otherstuff.ambulando.core.transport.FileRecord
import studio.otherstuff.ambulando.core.transport.FolderRecord
import studio.otherstuff.ambulando.core.transport.TaskRecord
import studio.otherstuff.ambulando.core.workspaces.NavSnapshot
import studio.otherstuff.ambulando.core.workspaces.WorkspaceRuntimes

/**
 * The workspace's tasks, artefacts and files as the Mac tables show them (`MacTaskList`, `MacDocList`,
 * `MacFileList`), read from the local store only. Records the account can no longer see are left out. Nothing here
 * writes; creating and editing stay on the Mac and Android apps for now.
 */
data class WorkSnapshot(
    val tasks: List<TaskItem> = emptyList(),
    val artefacts: List<ArtefactItem> = emptyList(),
    val files: List<FileItem> = emptyList(),
    val folders: List<FolderItem> = emptyList(),
    /** The workspace's channels in sidebar order, with their display labels (DM names resolved). */
    val channels: List<ChannelRef> = emptyList(),
) {
    fun channelLabel(id: String): String? = channels.firstOrNull { it.id == id }?.label
}

data class ChannelRef(val id: String, val label: String, val directMessage: Boolean)

/** One task row. [state] and [priority] are the NStack wire values ("in_progress", "rock"). */
data class TaskItem(
    val id: String,
    val title: String,
    val description: String?,
    val state: String,
    val priority: String,
    val assigneeNpub: String?,
    /** The assignee's display name from the workspace directory ("You" for the account itself). */
    val assigneeName: String?,
    val channelId: String,
    /** ISO-8601. */
    val updatedAt: String,
)

/** The Mac's artefact kinds: Documents plus the built-in artefact files. */
enum class ArtefactKind(val label: String) {
    Document("Document"), Whiteboard("Whiteboard"), Html("HTML"), SystemFlow("System Flow");
}

/** A document or an artefact file. [fileId] is set for artefact files (an HTML artefact opens in the viewer by it). */
data class ArtefactItem(
    val id: String,
    val kind: ArtefactKind,
    val title: String,
    val channelId: String,
    val updatedAt: String,
    val fileId: String?,
)

/** A channel file that is not an artefact. */
data class FileItem(
    val id: String,
    val name: String,
    val contentType: String?,
    val sizeBytes: Long?,
    val channelId: String,
    val folderId: String?,
    val updatedAt: String,
)

data class FolderItem(val id: String, val title: String, val channelId: String, val parentId: String?, val updatedAt: String)

/** What a page asks NStack to refresh when it comes to the front. */
enum class WorkKind { Tasks, Docs, Files }

/** Where the work lists come from. Production reads Android `core` partitions; tests may fake it. */
interface WorkSource {
    /** The work of workspace [boundaryId], from local state only, re-read whenever the store changes. */
    fun observe(boundaryId: String): Flow<WorkSnapshot>

    /** Asks NStack for the lists of [kinds] at user priority. Returns at once; sync runs behind and the store follows. */
    suspend fun refresh(boundaryId: String, kinds: Set<WorkKind>)
}

/**
 * Production [WorkSource] over the workspace runtimes of Android `core`. Lists come from the local `tasks`, `docs`,
 * `files` and `folders` tables, kept by Android's own `refreshTasks`, `refreshDocs` and `refreshFiles` (the routes the
 * Mac and Android use; no Linux-specific contract).
 */
class RuntimeWorkSource(private val runtimes: WorkspaceRuntimes) : WorkSource {
    override fun observe(boundaryId: String): Flow<WorkSnapshot> {
        val runtime = runtimes.runtime(boundaryId) ?: return emptyFlow()
        val w = runtime.workspace.id
        val matches = listOf(
            ScreenInvalidation.tasks(w), ScreenInvalidation.docs(w), ScreenInvalidation.files(w),
            ScreenInvalidation.people(w), ScreenInvalidation.navigation(w),
        )
        return runtime.store.liveQuery({ key -> matches.any { it(key) } }) {
            val reader = runtime.store.reader
            val nav = NavSnapshot.load(runtime.store, runtime.connection, runtime.workspace)
            val channels = nav.groups.flatMap { g -> g.channels.map { ChannelRef(it.id, nav.label(it), g.isDirectMessages) } }
            val names = reader.people(runtime.connection.id, w).names
            val folders = channels.filter { !it.directMessage }.flatMap { reader.folders(w, it.id) }
            assemble(
                me = runtime.connection.signerNpub,
                names = names,
                channels = channels,
                tasks = reader.tasks(w, limit = TASK_LIMIT),
                docs = reader.docs(w, limit = LIST_LIMIT),
                files = reader.files(w, limit = LIST_LIMIT),
                folders = folders,
            )
        }
    }

    override suspend fun refresh(boundaryId: String, kinds: Set<WorkKind>) {
        val runtime = runtimes.runtime(boundaryId) ?: return
        if (runtime.workspace.accessRemoved) return
        val c = runtime.connection
        val w = runtime.workspace
        if (WorkKind.Tasks in kinds) runtime.sync.refreshTasks(c, w, priority = SyncPriority.USER)
        if (WorkKind.Docs in kinds) runtime.sync.refreshDocs(c, w, priority = SyncPriority.USER)
        if (WorkKind.Files in kinds) runtime.sync.refreshFiles(c, w, priority = SyncPriority.USER)
    }

    companion object {
        const val LIST_LIMIT = 500
        const val TASK_LIMIT = 2000

        /** Builds the snapshot from store records; only records in a visible channel, and never flagged ones. */
        fun assemble(
            me: String?,
            names: Map<String, String>,
            channels: List<ChannelRef>,
            tasks: List<TaskRecord>,
            docs: List<DocRecord>,
            files: List<FileRecord>,
            folders: List<FolderRecord>,
        ): WorkSnapshot {
            val visible = channels.map { it.id }.toSet()
            fun person(npub: String?): String? = when {
                npub.isNullOrBlank() -> null
                names[npub] != null -> names.getValue(npub)
                npub == me -> "You"
                else -> shortNpub(npub)
            }
            val taskItems = tasks.filter { !it.accessRemoved && it.channelId in visible }.map { t ->
                TaskItem(t.id, t.title, t.description, t.state, t.priority, t.assignedToNpub?.takeIf { it.isNotBlank() }, person(t.assignedToNpub), t.channelId, t.updatedAt)
            }
            val liveFiles = files.filter { !it.archived && !it.accessRemoved && it.channelId in visible }
            val artefactFiles = liveFiles.mapNotNull { f -> ArtefactType.of(f)?.let { f to it } }
            val artefacts = docs.filter { !it.archived && !it.accessRemoved && it.channelId in visible }
                .map { ArtefactItem(it.id, ArtefactKind.Document, it.title, it.channelId, it.updatedAt, fileId = null) } +
                artefactFiles.map { (f, type) -> ArtefactItem(f.id, kindOf(type), f.displayName, f.channelId, f.updatedAt, fileId = f.id) }
            val artefactIds = artefactFiles.map { it.first.id }.toSet()
            val plainFiles = liveFiles.filter { it.id !in artefactIds }.map {
                FileItem(it.id, it.displayName, it.contentType, it.sizeBytes, it.channelId, it.folderId, it.updatedAt)
            }
            val folderItems = folders.filter { !it.deleted && !it.archived && !it.accessRemoved && it.channelId in visible }
                .map { FolderItem(it.id, it.title, it.channelId, it.parentFolderId, it.updatedAt) }
            return WorkSnapshot(taskItems, artefacts, plainFiles, folderItems, channels)
        }

        fun kindOf(type: ArtefactType): ArtefactKind = when (type) {
            ArtefactType.HTML -> ArtefactKind.Html
            ArtefactType.WHITEBOARD -> ArtefactKind.Whiteboard
            ArtefactType.SYSTEM_FLOW -> ArtefactKind.SystemFlow
        }

        fun shortNpub(npub: String): String = if (npub.length > 16) npub.take(10) + "…" + npub.takeLast(4) else npub
    }
}
