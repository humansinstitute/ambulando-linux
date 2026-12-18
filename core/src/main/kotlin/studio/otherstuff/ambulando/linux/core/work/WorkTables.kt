package studio.otherstuff.ambulando.linux.core.work

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/*
 * Search, sort and grouping for the Mac content tables, as pure functions of the loaded rows (`native-ip`
 * `MacTaskTable`, `MacDocTable`, `MacFileTable`), so they can be checked without a view.
 */

/** Task statuses in the Mac's order and colours (sol `TASK_STATUS_COLORS`, `TaskState.statusRGB`). */
enum class TaskStatus(val wire: String, val label: String, val rgb: Long) {
    Backlog("backlog", "Backlog", 0x9CA3AF),
    New("new", "New", 0x9CA3AF),
    Ready("ready", "Ready", 0xF87171),
    InProgress("in_progress", "In progress", 0xFB923C),
    Review("review", "Review", 0x34D399),
    Blocked("blocked", "Blocked", 0xC026D3),
    Done("done", "Done", 0x60A5FA),
    Archived("archived", "Archived", 0x60A5FA),
    ;

    val terminal: Boolean get() = this == Done || this == Archived

    companion object {
        fun of(wire: String?): TaskStatus = when (wire) {
            "archive" -> Archived
            else -> entries.firstOrNull { it.wire == wire } ?: New
        }

        /** Group order of the status grouping: Backlog, then the board columns. */
        val groupOrder: List<TaskStatus> = listOf(Backlog, New, Ready, InProgress, Review, Blocked, Done)
    }
}

/** Task size (wire `priority`): Rock, Pebble, Sand, and the older priority words. */
object TaskSize {
    fun rank(priority: String): Int = when (priority) {
        "rock", "urgent", "high" -> 0
        "pebble", "normal" -> 1
        "sand", "low" -> 2
        else -> 3
    }
    fun label(priority: String): String = priority.replaceFirstChar { it.uppercase() }
    fun heavy(priority: String): Boolean = rank(priority) == 0
}

enum class TaskSort(val label: String) { Updated("Updated"), Size("Size"), Title("Title") }
enum class TaskGrouping(val label: String) { Status("Status"), Size("Size"), Assignee("Assignee"), Channel("Channel"), None("None") }

data class TaskGroup(val id: String, val title: String, val rows: List<TaskItem>, val kind: TaskGrouping, val status: TaskStatus? = null)

object TaskTable {
    private fun matches(row: TaskItem, q: String, snapshot: WorkSnapshot): Boolean =
        row.title.lowercase().contains(q) ||
            row.description?.lowercase()?.contains(q) == true ||
            snapshot.channelLabel(row.channelId)?.lowercase()?.contains(q) == true ||
            row.assigneeName?.lowercase()?.contains(q) == true

    fun filtered(snapshot: WorkSnapshot, query: String): List<TaskItem> {
        val q = query.trim().lowercase()
        return if (q.isEmpty()) snapshot.tasks else snapshot.tasks.filter { matches(it, q, snapshot) }
    }

    fun sorted(rows: List<TaskItem>, sort: TaskSort): List<TaskItem> = when (sort) {
        TaskSort.Title -> rows.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
        TaskSort.Updated -> rows.sortedByDescending { it.updatedAt }
        TaskSort.Size -> rows.sortedBy { TaskSize.rank(it.priority) }
    }

    fun groups(snapshot: WorkSnapshot, query: String, sort: TaskSort, grouping: TaskGrouping): List<TaskGroup> {
        val rows = filtered(snapshot, query)
        val made: List<TaskGroup> = when (grouping) {
            TaskGrouping.Status -> {
                val byState = rows.groupBy { TaskStatus.of(it.state).let { s -> if (s == TaskStatus.Archived) TaskStatus.Done else s } }
                TaskStatus.groupOrder.mapNotNull { s -> byState[s]?.takeIf { it.isNotEmpty() }?.let { TaskGroup(s.wire, s.label, it, grouping, s) } }
            }
            TaskGrouping.Size -> {
                val order = listOf("rock", "pebble", "sand")
                val bySize = rows.groupBy { if (it.priority in order) it.priority else "other" }
                (order + "other").mapNotNull { size ->
                    bySize[size]?.takeIf { it.isNotEmpty() }?.let { TaskGroup(size, if (size == "other") "Other" else TaskSize.label(size), it, grouping) }
                }
            }
            TaskGrouping.Assignee -> {
                val byPerson = rows.groupBy { it.assigneeNpub.orEmpty() }
                val people = byPerson.keys.filter { it.isNotEmpty() }
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { npub -> byPerson.getValue(npub).first().assigneeName.orEmpty() })
                (people + "").mapNotNull { npub ->
                    byPerson[npub]?.takeIf { it.isNotEmpty() }?.let { rs ->
                        TaskGroup(npub.ifEmpty { "unassigned" }, if (npub.isEmpty()) "Unassigned" else rs.first().assigneeName ?: "Member", rs, grouping)
                    }
                }
            }
            TaskGrouping.Channel -> {
                val byChannel = rows.groupBy { it.channelId }
                byChannel.keys.sortedBy { snapshot.channelLabel(it).orEmpty() }.map { id ->
                    TaskGroup(id, snapshot.channelLabel(id)?.let { "#$it" } ?: "Channel", byChannel.getValue(id), grouping)
                }
            }
            TaskGrouping.None -> if (rows.isEmpty()) emptyList() else listOf(TaskGroup("all", "All tasks", rows, grouping))
        }
        return made.map { it.copy(rows = sorted(it.rows, sort)) }
    }

    /** The Deck's In progress: tasks being worked on, most recently updated first, at most [limit]. */
    fun inProgress(snapshot: WorkSnapshot, limit: Int = 5): List<TaskItem> =
        snapshot.tasks.filter { TaskStatus.of(it.state) == TaskStatus.InProgress }.sortedByDescending { it.updatedAt }.take(limit)

    fun inProgressCount(snapshot: WorkSnapshot): Int = snapshot.tasks.count { TaskStatus.of(it.state) == TaskStatus.InProgress }
}

enum class ArtefactSort(val label: String) { Updated("Updated"), Title("Title") }
enum class ArtefactGrouping(val label: String) { None("None"), Channel("Channel"), Updated("Updated") }

data class ArtefactGroup(val id: String, val title: String, val rows: List<ArtefactItem>)

object ArtefactTable {
    /** The Mac type menu: All, Document, Whiteboard, HTML (System Flows count as artefacts but have no menu entry). */
    val typeChoices: List<ArtefactKind?> = listOf(null, ArtefactKind.Document, ArtefactKind.Whiteboard, ArtefactKind.Html)

    fun rows(snapshot: WorkSnapshot, query: String, type: ArtefactKind?): List<ArtefactItem> {
        val q = query.trim()
        return snapshot.artefacts.filter { (type == null || it.kind == type) && (q.isEmpty() || it.title.contains(q, ignoreCase = true)) }
    }

    fun sorted(rows: List<ArtefactItem>, sort: ArtefactSort): List<ArtefactItem> = when (sort) {
        ArtefactSort.Updated -> rows.sortedWith(compareByDescending<ArtefactItem> { it.updatedAt }.thenBy { it.id })
        ArtefactSort.Title -> rows.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    }

    fun groups(snapshot: WorkSnapshot, query: String, type: ArtefactKind?, sort: ArtefactSort, grouping: ArtefactGrouping, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): List<ArtefactGroup> {
        val rows = sorted(rows(snapshot, query, type), sort)
        if (rows.isEmpty()) return emptyList()
        return when (grouping) {
            ArtefactGrouping.None -> listOf(ArtefactGroup("all", "All", rows))
            ArtefactGrouping.Channel -> rows.groupBy { it.channelId }.let { by ->
                by.keys.sortedBy { snapshot.channelLabel(it).orEmpty() }.map { id ->
                    ArtefactGroup(id, snapshot.channelLabel(id)?.let { "#$it" } ?: "Channel", by.getValue(id))
                }
            }
            ArtefactGrouping.Updated -> {
                val today = now.atZone(zone).toLocalDate()
                fun bucket(row: ArtefactItem): Int {
                    val at = runCatching { Instant.parse(row.updatedAt) }.getOrNull() ?: return 2
                    if (at.atZone(zone).toLocalDate() == today) return 0
                    return if (now.epochSecond - at.epochSecond < 7 * 86_400) 1 else 2
                }
                val by = rows.groupBy(::bucket)
                listOf(0 to "Today", 1 to "This week", 2 to "Earlier").mapNotNull { (i, title) ->
                    by[i]?.takeIf { it.isNotEmpty() }?.let { ArtefactGroup("$i", title, it) }
                }
            }
        }
    }
}

enum class FileSort(val label: String, val ascending: Boolean) { Updated("Updated", false), Name("Name", true), Size("Size", false), Kind("Kind", true) }
enum class FileGrouping(val label: String) { Channel("Channel"), Kind("Kind"), None("None") }

/** A row of the Files table: a folder (with its files) or a file. */
sealed interface FileEntry {
    val key: String
    data class Folder(val folder: FolderItem, val files: List<FileItem>) : FileEntry { override val key = "folder:${folder.id}" }
    data class File(val file: FileItem, val folder: FolderItem?, val nested: Boolean) : FileEntry { override val key = "file:${file.id}" }
}

data class FileGroup(val id: String, val title: String, val count: Int, val entries: List<FileEntry>, val channel: Boolean = false)

object FileTable {
    fun matches(file: FileItem, query: String): Boolean = query.isBlank() || file.name.contains(query.trim(), ignoreCase = true)

    fun comparator(sort: FileSort): Comparator<FileItem> = when (sort) {
        FileSort.Updated -> compareByDescending { it.updatedAt }
        FileSort.Name -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }
        FileSort.Size -> compareByDescending { it.sizeBytes ?: 0 }
        FileSort.Kind -> compareBy<FileItem, String>(String.CASE_INSENSITIVE_ORDER) { FileKind.word(it) }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name }
    }

    fun groups(snapshot: WorkSnapshot, query: String, sort: FileSort, grouping: FileGrouping, openFolders: Set<String>): List<FileGroup> {
        val searching = query.isNotBlank()
        val order = comparator(sort)
        val folders = snapshot.folders.associateBy { it.id }
        fun flat(files: List<FileItem>) = files.filter { matches(it, query) }.sortedWith(order).map { FileEntry.File(it, it.folderId?.let(folders::get), nested = false) }
        return when (grouping) {
            FileGrouping.Channel -> snapshot.channels.mapNotNull { channel ->
                val all = snapshot.files.filter { it.channelId == channel.id }
                val channelFolders = snapshot.folders.filter { it.channelId == channel.id }
                val entries: List<FileEntry> = if (searching) flat(all) else buildList {
                    channelFolders.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }).forEach { folder ->
                        val inside = all.filter { it.folderId == folder.id }
                        add(FileEntry.Folder(folder, inside))
                        if (folder.id in openFolders) inside.sortedWith(order).forEach { add(FileEntry.File(it, folder, nested = true)) }
                    }
                    all.filter { it.folderId == null || folders[it.folderId] == null }.sortedWith(order).forEach { add(FileEntry.File(it, null, nested = false)) }
                }
                if (entries.isEmpty()) null
                else FileGroup(channel.id, channel.label, if (searching) entries.size else all.size, entries, channel = true)
            }
            FileGrouping.Kind -> snapshot.files.filter { matches(it, query) }.groupBy { FileKind.word(it) }.let { by ->
                by.keys.sortedWith(String.CASE_INSENSITIVE_ORDER).map { kind -> flat(by.getValue(kind)).let { FileGroup(kind, kind, it.size, it) } }
            }
            FileGrouping.None -> flat(snapshot.files).let { if (it.isEmpty()) emptyList() else listOf(FileGroup("all", "All", it.size, it)) }
        }
    }
}

/** How the tables name a file's type: a short badge ("PNG") and a word ("PNG image"). */
object FileKind {
    private fun extension(name: String): String = name.substringAfterLast('.', "").takeIf { it != name && it.isNotEmpty() }.orEmpty()

    fun badge(file: FileItem): String {
        val ext = extension(file.name).ifEmpty { file.contentType?.substringAfter('/')?.substringBefore(';').orEmpty() }.ifEmpty { "file" }
        return ext.uppercase().take(4)
    }

    fun word(file: FileItem): String {
        val mime = file.contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val ext = extension(file.name).lowercase()
        return when {
            mime == "text/plain" || ext == "txt" -> "Plain text"
            mime == "text/csv" || ext == "csv" -> "CSV document"
            mime == "text/markdown" || ext == "md" -> "Markdown document"
            mime == "application/pdf" || ext == "pdf" -> "PDF document"
            mime == "application/json" || ext == "json" -> "JSON document"
            mime == "application/zip" || ext == "zip" -> "ZIP archive"
            mime.startsWith("image/") -> (ext.ifEmpty { mime.substringAfter('/') }).uppercase() + " image"
            mime.startsWith("audio/") -> "Audio"
            mime.startsWith("video/") -> "Video"
            ext.isNotEmpty() -> ext.uppercase() + " file"
            else -> "File"
        }
    }

    /** "48 bytes", "12 KB", "1.2 MB" (Mac `ByteCountFormatter` file style, decimal units). */
    fun size(bytes: Long?): String = when {
        bytes == null -> ""
        bytes == 1L -> "1 byte"
        bytes < 1000 -> "$bytes bytes"
        bytes < 1_000_000 -> "${(bytes + 500) / 1000} KB"
        bytes < 1_000_000_000 -> String.format(Locale.ROOT, "%.1f MB", bytes / 1_000_000.0)
        else -> String.format(Locale.ROOT, "%.1f GB", bytes / 1_000_000_000.0)
    }
}

/** Mac `TableTime`: the time today, else "24 Oct", with the year when it is not this one. */
object TableTime {
    fun label(iso: String, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
        val at = runCatching { Instant.parse(iso) }.getOrNull()?.atZone(zone) ?: return ""
        val today = now.atZone(zone)
        return when {
            at.toLocalDate() == today.toLocalDate() -> DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withLocale(locale).format(at)
            at.year == today.year -> DateTimeFormatter.ofPattern("d MMM", locale).format(at)
            else -> DateTimeFormatter.ofPattern("d MMM yyyy", locale).format(at)
        }
    }
}
