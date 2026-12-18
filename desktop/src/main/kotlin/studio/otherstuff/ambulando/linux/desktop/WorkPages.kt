package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Sort
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Html
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.ViewAgenda
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactsController
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactsState
import studio.otherstuff.ambulando.linux.core.artefacts.ViewerAvailability
import studio.otherstuff.ambulando.linux.core.work.ArtefactGrouping
import studio.otherstuff.ambulando.linux.core.work.ArtefactItem
import studio.otherstuff.ambulando.linux.core.work.ArtefactKind
import studio.otherstuff.ambulando.linux.core.work.ArtefactSort
import studio.otherstuff.ambulando.linux.core.work.ArtefactTable
import studio.otherstuff.ambulando.linux.core.work.FileEntry
import studio.otherstuff.ambulando.linux.core.work.FileGrouping
import studio.otherstuff.ambulando.linux.core.work.FileItem
import studio.otherstuff.ambulando.linux.core.work.FileKind
import studio.otherstuff.ambulando.linux.core.work.FileSort
import studio.otherstuff.ambulando.linux.core.work.FileTable
import studio.otherstuff.ambulando.linux.core.work.TableTime
import studio.otherstuff.ambulando.linux.core.work.TaskGrouping
import studio.otherstuff.ambulando.linux.core.work.TaskItem
import studio.otherstuff.ambulando.linux.core.work.TaskSort
import studio.otherstuff.ambulando.linux.core.work.TaskStatus
import studio.otherstuff.ambulando.linux.core.work.TaskTable
import studio.otherstuff.ambulando.linux.core.work.WorkController
import studio.otherstuff.ambulando.linux.core.work.WorkKind
import studio.otherstuff.ambulando.linux.core.work.WorkState

/*
 * The Mac's Tasks, Artefacts and Files pages (`TasksViews`/`MacTaskList`, `DocsViews`/`MacDocList`,
 * `FilesViews`/`MacFileList`) over the workspace's local lists. Search, sort, grouping and folding work on the local
 * rows; creating and changing items stays on the Mac and Android apps for now, and those controls say so.
 */

/** Mac `ListHeaderBar`: the toolbar row, padding 16 × 6, on the page background. */
@Composable
private fun ListHeaderBar(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().background(LocalAmbColors.current.background).padding(horizontal = 16.dp, vertical = 6.dp).testTag("list-header")) { content() }
}

/** [ActionLabelButton]'s look for a Mac action Linux cannot perform yet: faint, announced as disabled with the reason. */
@Composable
internal fun UnavailableActionLabel(title: String, icon: ImageVector, reason: String, tag: String) {
    val colors = LocalAmbColors.current
    UnavailableControl(title, reason, tag) {
        Row(
            Modifier.heightIn(min = 32.dp)
                .background(DisabledPrimary.fill, RoundedCornerShape(AmbMetrics.radiusControl))
                .border(1.dp, DisabledPrimary.border, RoundedCornerShape(AmbMetrics.radiusControl))
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Icon(icon, null, Modifier.size(13.dp), tint = DisabledPrimary.ink)
            Text(title, color = DisabledPrimary.ink, fontSize = AmbType.caption, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

/** Mac `EmptyNote` (a `ContentUnavailableView` in muted colours). */
@Composable
private fun EmptyNote(icon: ImageVector, title: String, detail: String, tag: String) {
    val colors = LocalAmbColors.current
    Column(
        Modifier.fillMaxWidth().padding(top = 96.dp, start = 24.dp, end = 24.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(icon, null, Modifier.size(32.dp), tint = colors.mutedForeground)
        Text(title, color = colors.foreground, fontSize = AmbType.headline, fontWeight = FontWeight.SemiBold)
        Text(detail, color = colors.mutedForeground, fontSize = AmbType.footnote)
    }
}

/** Refreshes [kinds] once when the page comes to the front for a workspace (user priority, sync runs behind). */
@Composable
private fun RefreshOnShow(work: WorkController, state: WorkState, kinds: Set<WorkKind>) {
    LaunchedEffect(state.boundaryId) { if (state.boundaryId != null) work.refresh(kinds) }
}

// MARK: Tasks

@Composable
fun TasksPage(work: WorkController, focus: FocusRegions) {
    val state by work.state.collectAsState()
    val colors = LocalAmbColors.current
    RefreshOnShow(work, state, setOf(WorkKind.Tasks))
    var search by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(TaskSort.Updated) }
    var grouping by rememberSaveable { mutableStateOf(TaskGrouping.Status) }
    var board by rememberSaveable { mutableStateOf(false) }
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    Column(Modifier.fillMaxSize().background(colors.background).testTag("tasks-page")) {
        ListHeaderBar {
            TableToolbar(
                search = { ChannelSearchField(search, { search = it }, "Search tasks", Modifier.fillMaxWidth(), tag = "tasks-search", focusRequester = focus.content) },
                controls = buildList {
                    if (!board) {
                        add { TableMenu("Sort", Icons.AutoMirrored.Outlined.Sort, TaskSort.entries, sort, { it.label }, { sort = it }, "tasks-sort") }
                        add { TableMenu("Group", Icons.Outlined.ViewAgenda, TaskGrouping.entries, grouping, { it.label }, { grouping = it }, "tasks-group") }
                    }
                    add { Segments(listOf(false, true), board, { if (it) "Board" else "List" }, { board = it }, tagPrefix = "tasks-layout-") }
                },
                trailing = setOf(if (board) 0 else 2),
                action = { UnavailableActionLabel("New task", Icons.Outlined.Add, NotOnLinux.NEW_TASK, "tasks-new") },
                keys = if (board) listOf("layout") else listOf("sort", "group", "layout"),
            )
        }
        val snapshot = state.snapshot
        when {
            !state.loaded -> TableNote("Loading tasks saved on this computer…", "tasks-loading")
            snapshot.tasks.isEmpty() -> EmptyNote(Icons.Outlined.Checklist, "No tasks", "Tasks in this workspace appear here.", "tasks-empty")
            board -> TaskBoard(TaskTable.filtered(snapshot, search), snapshot)
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val scale = textScale()
                val drop = if (grouping == TaskGrouping.Status) listOf("status", "updated", "channel", "assignee", "size") else listOf("updated", "channel", "assignee", "status", "size")
                val columns = ListLayout.fitting(
                    listOf(
                        "status" to ListLayout.statusColumn(scale), "assignee" to ListLayout.personColumn(scale), "size" to ListLayout.sizeColumn(scale),
                        "channel" to ListLayout.placeColumn(scale), "updated" to ListLayout.timeColumn(scale),
                    ),
                    drop, maxWidth,
                )
                val groups = TaskTable.groups(snapshot, search, sort, grouping)
                Column(Modifier.fillMaxSize()) {
                    TableLabels {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            TableCheckbox("Select all tasks", "tasks-select-all")
                            Gap(ListLayout.titleIndent)
                            SortLabel("Task", sort == TaskSort.Title, ascending = true, { sort = if (sort == TaskSort.Title) TaskSort.Updated else TaskSort.Title }, "tasks-sort-title")
                        }
                        if ("status" in columns) LabelText("Status", Modifier.width(ListLayout.statusColumn(scale)))
                        if ("assignee" in columns) LabelText("Assignee", Modifier.width(ListLayout.personColumn(scale)))
                        if ("size" in columns) SortLabel("Size", sort == TaskSort.Size, ascending = false, { sort = if (sort == TaskSort.Size) TaskSort.Updated else TaskSort.Size }, "tasks-sort-size", Modifier.width(ListLayout.sizeColumn(scale)))
                        if ("channel" in columns) LabelText("Channel", Modifier.width(ListLayout.placeColumn(scale)))
                        if ("updated" in columns) Row(Modifier.width(ListLayout.timeColumn(scale)), horizontalArrangement = Arrangement.End) {
                            SortLabel("Updated", sort == TaskSort.Updated, ascending = false, { sort = TaskSort.Updated }, "tasks-sort-updated")
                        }
                        Gap(ListLayout.actionColumn)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                        groups.forEach { group ->
                            val key = "${group.kind.name}:${group.id}"
                            val closed = key in collapsed
                            if (group.kind != TaskGrouping.None) {
                                TableGroupRow(group.id, group.title, group.rows.size, closed, { collapsed = if (closed) collapsed - key else collapsed + key }) {
                                    when (group.kind) {
                                        TaskGrouping.Status -> TaskStatusRing(group.status ?: TaskStatus.New)
                                        TaskGrouping.Size -> TaskSizeDot(group.id)
                                        TaskGrouping.Assignee -> if (group.id == "unassigned") {
                                            Box(Modifier.size(16.dp).border(1.dp, colors.faint, androidx.compose.foundation.shape.CircleShape))
                                        } else InitialsAvatar(group.title, 16.dp)
                                        else -> Unit
                                    }
                                }
                            }
                            if (group.kind == TaskGrouping.None || !closed) group.rows.forEach { TaskRowView(it, snapshot.channelLabel(it.channelId), columns, scale) }
                        }
                        if (groups.isEmpty() && search.isNotBlank()) TableNote("No tasks match “${search.trim()}”.", "tasks-no-match")
                    }
                }
            }
        }
    }
}

@Composable
private fun TaskRowView(task: TaskItem, channel: String?, columns: Set<String>, scale: Float) {
    val colors = LocalAmbColors.current
    val status = TaskStatus.of(task.state)
    TableRow(
        tag = "task-row-${task.id}",
        description = "${task.title}, ${status.label}, ${task.assigneeName ?: "Unassigned"}, ${task.priority}",
        onClick = null,
    ) {
        Gap(ListLayout.gutter)
        TableCheckbox("Select ${task.title}", "task-select-${task.id}")
        Gap(ListLayout.titleIndent)
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ListLayout.rowGap), verticalAlignment = Alignment.CenterVertically) {
            Text(
                task.title, Modifier.weight(1f), color = if (status.terminal) colors.secondaryForeground else colors.foreground,
                fontSize = AmbType.body, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if ("status" in columns) Row(Modifier.width(ListLayout.statusColumn(scale)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                TaskStatusRing(status)
                CellText(status.label)
            }
            if ("assignee" in columns) Row(Modifier.width(ListLayout.personColumn(scale)), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val name = task.assigneeName
                if (name != null) { InitialsAvatar(name, 18.dp * minOf(scale, 1.3f)); CellText(name) } else CellText("Unassigned")
            }
            if ("size" in columns) TaskSizeLabel(task.priority, Modifier.width(ListLayout.sizeColumn(scale)))
            if ("channel" in columns) CellText(channel?.let { "#$it" }.orEmpty(), Modifier.width(ListLayout.placeColumn(scale)))
            if ("updated" in columns) Row(Modifier.width(ListLayout.timeColumn(scale)), horizontalArrangement = Arrangement.End) { CellText(TableTime.label(task.updatedAt)) }
            RowActions("Task actions", "task-actions-${task.id}", NotOnLinux.TASK_DETAIL, emptyList())
        }
    }
}

/** The Mac task board, read-only: a column per status with the tasks as cards. */
@Composable
private fun TaskBoard(rows: List<TaskItem>, snapshot: studio.otherstuff.ambulando.linux.core.work.WorkSnapshot) {
    val colors = LocalAmbColors.current
    val columns = listOf(TaskStatus.New, TaskStatus.Ready, TaskStatus.InProgress, TaskStatus.Review, TaskStatus.Blocked, TaskStatus.Done)
    val byStatus = rows.groupBy { TaskStatus.of(it.state).let { s -> if (s == TaskStatus.Backlog) TaskStatus.New else if (s == TaskStatus.Archived) TaskStatus.Done else s } }
    Row(
        Modifier.fillMaxSize().horizontalScroll(rememberScrollState()).padding(16.dp).testTag("tasks-board"),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        columns.forEach { status ->
            val cards = TaskTable.sorted(byStatus[status].orEmpty(), TaskSort.Updated)
            Column(
                Modifier.width(260.dp).fillMaxHeight().background(colors.muted, RoundedCornerShape(AmbMetrics.radiusPanel)).padding(10.dp)
                    .testTag("tasks-board-${status.wire}"),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)) {
                    TaskStatusRing(status)
                    Text(status.label, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold)
                    Text("${cards.size}", color = colors.mutedForeground, fontSize = AmbType.subheadline)
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    cards.forEach { task ->
                        Column(
                            Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(AmbMetrics.radiusPanel))
                                .border(1.dp, colors.border, RoundedCornerShape(AmbMetrics.radiusPanel)).padding(12.dp)
                                .semantics(mergeDescendants = true) { contentDescription = "${task.title}, ${status.label}" }
                                .testTag("board-card-${task.id}"),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(task.title, color = colors.foreground, fontSize = AmbType.body, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                TaskSizeLabel(task.priority)
                                Spacer(Modifier.weight(1f))
                                snapshot.channelLabel(task.channelId)?.let { CellText("#$it", color = colors.mutedForeground) }
                                task.assigneeName?.let { InitialsAvatar(it, 18.dp) }
                            }
                        }
                    }
                }
            }
        }
    }
}

// MARK: Artefacts

/**
 * Mac Artefacts (`DocsViews` table): documents and artefact files. An HTML artefact opens in its own sandboxed viewer
 * window ([artefacts]); the others open on the Mac and Android apps for now.
 */
@Composable
fun ArtefactsPage(work: WorkController, artefacts: ArtefactsController?, focus: FocusRegions) {
    val state by work.state.collectAsState()
    val viewer = artefacts?.state?.collectAsState()?.value
    val colors = LocalAmbColors.current
    RefreshOnShow(work, state, setOf(WorkKind.Docs, WorkKind.Files))
    var search by rememberSaveable { mutableStateOf("") }
    var type by remember { mutableStateOf<ArtefactKind?>(null) }
    var sort by rememberSaveable { mutableStateOf(ArtefactSort.Updated) }
    var grouping by rememberSaveable { mutableStateOf(ArtefactGrouping.None) }
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    Column(Modifier.fillMaxSize().background(colors.background).testTag("artefacts-page")) {
        ListHeaderBar {
            TableToolbar(
                search = { ChannelSearchField(search, { search = it }, "Search artefacts", Modifier.fillMaxWidth(), tag = "artefacts-search", focusRequester = focus.content) },
                controls = listOf(
                    { TableMenu("Type", Icons.Outlined.FilterList, ArtefactTable.typeChoices, type, { it?.label ?: "All" }, { type = it }, "artefacts-type") },
                    { TableMenu("Sort", Icons.AutoMirrored.Outlined.Sort, ArtefactSort.entries, sort, { it.label }, { sort = it }, "artefacts-sort") },
                    { TableMenu("Group", Icons.Outlined.ViewAgenda, ArtefactGrouping.entries, grouping, { it.label }, { grouping = it }, "artefacts-group") },
                ),
                action = { UnavailableActionLabel("New artefact", Icons.Outlined.Add, NotOnLinux.NEW_ARTEFACT, "artefacts-new") },
            )
        }
        if (artefacts != null && viewer != null) ViewerStrips(viewer, artefacts)
        val snapshot = state.snapshot
        when {
            !state.loaded -> TableNote("Loading artefacts saved on this computer…", "artefacts-loading")
            snapshot.artefacts.isEmpty() -> EmptyNote(Icons.Outlined.Description, "No artefacts", "Documents, whiteboards and HTML in this workspace appear here.", "artefacts-empty")
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val scale = textScale()
                val indent = if (grouping == ArtefactGrouping.None) 16.dp else 24.dp
                val columns = ListLayout.fitting(
                    listOf("type" to ListLayout.kindColumn(scale), "channel" to ListLayout.placeColumn(scale), "updated" to ListLayout.timeColumn(scale)),
                    listOf("channel", "type", "updated"), maxWidth, titleIndent = indent,
                )
                val groups = ArtefactTable.groups(snapshot, search, type, sort, grouping)
                val canOpen = viewer?.viewer is ViewerAvailability.Available && viewer.opening == null
                Column(Modifier.fillMaxSize()) {
                    TableLabels {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Gap(indent)
                            SortLabel("Title", sort == ArtefactSort.Title, ascending = true, { sort = ArtefactSort.Title }, "artefacts-sort-title")
                        }
                        if ("type" in columns) LabelText("Type", Modifier.width(ListLayout.kindColumn(scale)))
                        if ("channel" in columns) LabelText("Channel", Modifier.width(ListLayout.placeColumn(scale)))
                        if ("updated" in columns) Row(Modifier.width(ListLayout.timeColumn(scale)), horizontalArrangement = Arrangement.End) {
                            SortLabel("Updated", sort == ArtefactSort.Updated, ascending = false, { sort = ArtefactSort.Updated }, "artefacts-sort-updated")
                        }
                        Gap(ListLayout.actionColumn)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                        groups.forEach { group ->
                            val closed = group.id in collapsed
                            if (grouping != ArtefactGrouping.None) {
                                TableGroupRow(group.id, group.title, group.rows.size, closed, { collapsed = if (closed) collapsed - group.id else collapsed + group.id })
                            }
                            if (grouping == ArtefactGrouping.None || !closed) group.rows.forEach { item ->
                                ArtefactRowView(item, snapshot.channelLabel(item.channelId), columns, scale, indent, canOpen, item.fileId != null && viewer?.opening == item.fileId) {
                                    item.fileId?.let { artefacts?.open(it) }
                                }
                            }
                        }
                        if (groups.isEmpty()) TableNote("No artefacts match “${search.trim()}”.", "artefacts-no-match")
                    }
                }
            }
        }
    }
}

private fun ArtefactKind.icon(): ImageVector = when (this) {
    ArtefactKind.Document -> Icons.Outlined.Description
    ArtefactKind.Whiteboard -> Icons.Outlined.Dashboard
    ArtefactKind.Html -> Icons.Outlined.Html
    ArtefactKind.SystemFlow -> Icons.Outlined.AccountTree
}

@Composable
private fun ArtefactRowView(item: ArtefactItem, channel: String?, columns: Set<String>, scale: Float, indent: Dp, canOpen: Boolean, opening: Boolean, open: () -> Unit) {
    val colors = LocalAmbColors.current
    val html = item.kind == ArtefactKind.Html && item.fileId != null
    val action = if (html && canOpen) open else null
    TableRow(
        tag = "artefact-row-${item.id}",
        description = "${item.title}, ${item.kind.label}" + when {
            html && canOpen -> ". Opens in a viewer window"
            html -> ". The artefact viewer is not available on this computer"
            else -> ". " + NotOnLinux.ARTEFACT_OPEN
        },
        onClick = action,
        start = ListLayout.gutter + indent - 16.dp,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ListLayout.rowGap), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.width(18.dp), contentAlignment = Alignment.Center) { Icon(item.kind.icon(), null, Modifier.size(13.dp), tint = colors.mutedForeground) }
                Text(item.title, Modifier.weight(1f, fill = false), color = colors.foreground, fontSize = AmbType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (opening) Text("Opening…", color = colors.mutedForeground, fontSize = AmbType.caption)
            }
            if ("type" in columns) CellText(item.kind.label, Modifier.width(ListLayout.kindColumn(scale)))
            if ("channel" in columns) CellText(channel?.let { "#$it" }.orEmpty(), Modifier.width(ListLayout.placeColumn(scale)))
            if ("updated" in columns) Row(Modifier.width(ListLayout.timeColumn(scale)), horizontalArrangement = Arrangement.End) { CellText(TableTime.label(item.updatedAt)) }
            RowActions(
                "Artefact actions", "artefact-actions-${item.id}",
                if (html) "The artefact viewer is not available on this computer." else NotOnLinux.ARTEFACT_OPEN,
                if (action != null) listOf("Open in viewer window" to action) else emptyList(),
            )
        }
    }
}

/**
 * The artefact viewer's state as quiet strips under the toolbar: the viewer is missing (and what to install), a
 * problem, a link waiting for confirmation, and the viewer windows that are open.
 */
@Composable
private fun ViewerStrips(state: ArtefactsState, controller: ArtefactsController) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when (val v = state.viewer) {
            is ViewerAvailability.Unavailable -> NoticeBox(
                "HTML artefacts cannot be opened on this computer: ${v.reason}" + (v.advice?.let { " $it" } ?: ""),
                NoticeTone.Warning, Modifier.testTag("artefacts-viewer-unavailable"),
            ) { AmbButton("Check again", controller::checkViewer, compact = true) }
            is ViewerAvailability.Available -> Unit
            ViewerAvailability.Checking -> Unit
        }
        state.notice?.let { notice ->
            NoticeBox(notice, NoticeTone.Warning, textTag = "artefacts-notice") { AmbButton("Dismiss", controller::clearNotice, compact = true) }
        }
        state.externalOffer?.let { offer ->
            NoticeBox("${offer.artefactTitle} links to ${offer.host}. Open it in your browser, outside Ambulando?", NoticeTone.Info, Modifier.testTag("artefacts-external-offer")) {
                AmbButton("Open in browser", controller::openExternal, Modifier.testTag("artefacts-open-external"), kind = AmbButtonKind.Primary, compact = true)
                AmbButton("Stay here", controller::dismissExternal, compact = true)
            }
        }
        if (state.windows.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().background(colors.muted, RoundedCornerShape(AmbMetrics.radiusControl)).padding(horizontal = 10.dp, vertical = 6.dp).testTag("artefacts-windows"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Open in viewer windows:", color = colors.mutedForeground, fontSize = AmbType.footnote)
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    state.windows.forEach { window ->
                        Row(Modifier.testTag("artefact-window"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text("${window.title} · v${window.versionNumber}", color = colors.foreground, fontSize = AmbType.footnote, maxLines = 1)
                            AmbButton("Close", { controller.close(window.windowId) }, compact = true, kind = AmbButtonKind.Ghost, description = "Close the ${window.title} window")
                        }
                    }
                }
                AmbButton("Close all", { controller.closeAll("person") }, Modifier.testTag("artefacts-close-all"), compact = true)
            }
        }
    }
}

// MARK: Files

@Composable
fun FilesPage(work: WorkController, focus: FocusRegions) {
    val state by work.state.collectAsState()
    val colors = LocalAmbColors.current
    RefreshOnShow(work, state, setOf(WorkKind.Files))
    var search by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(FileSort.Updated) }
    var grouping by rememberSaveable { mutableStateOf(FileGrouping.Channel) }
    var collapsed by remember { mutableStateOf(emptySet<String>()) }
    var openFolders by remember { mutableStateOf(emptySet<String>()) }
    Column(Modifier.fillMaxSize().background(colors.background).testTag("files-page")) {
        ListHeaderBar {
            TableToolbar(
                search = { ChannelSearchField(search, { search = it }, "Search files", Modifier.fillMaxWidth(), tag = "files-search", focusRequester = focus.content) },
                controls = listOf(
                    { TableMenu("Sort", Icons.AutoMirrored.Outlined.Sort, FileSort.entries, sort, { it.label }, { sort = it }, "files-sort") },
                    { TableMenu("Group", Icons.Outlined.ViewAgenda, FileGrouping.entries, grouping, { it.label }, { grouping = it }, "files-group") },
                ),
                action = { UnavailableActionLabel("Upload file", Icons.Outlined.ArrowUpward, NotOnLinux.UPLOAD, "files-upload") },
            )
        }
        val snapshot = state.snapshot
        when {
            !state.loaded -> TableNote("Loading files saved on this computer…", "files-loading")
            snapshot.files.isEmpty() && snapshot.folders.isEmpty() -> EmptyNote(Icons.Outlined.Folder, "No files", "Files in this workspace appear here.", "files-empty")
            else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                val scale = textScale()
                val nameIndent = if (grouping == FileGrouping.None) 0.dp else 24.dp
                val kindWidth = 110.dp * scale
                val sizeWidth = 96.dp * scale
                val columns = ListLayout.fitting(
                    listOf("kind" to kindWidth, "size" to sizeWidth, "channel" to ListLayout.placeColumn(scale), "updated" to ListLayout.timeColumn(scale)),
                    listOf("channel", "kind", "size", "updated"), maxWidth, titleIndent = maxOf(nameIndent - 16.dp, 0.dp),
                )
                val groups = FileTable.groups(snapshot, search, sort, grouping, openFolders)
                fun sortBy(value: FileSort) { sort = if (sort == value) FileSort.Updated else value }
                Column(Modifier.fillMaxSize()) {
                    TableLabels {
                        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                            Gap(nameIndent)
                            SortLabel("Name", sort == FileSort.Name, ascending = true, { sortBy(FileSort.Name) }, "files-sort-name")
                        }
                        if ("kind" in columns) SortLabel("Kind", sort == FileSort.Kind, ascending = true, { sortBy(FileSort.Kind) }, "files-sort-kind", Modifier.width(kindWidth))
                        if ("size" in columns) Row(Modifier.width(sizeWidth).padding(end = 20.dp), horizontalArrangement = Arrangement.End) {
                            SortLabel("Size", sort == FileSort.Size, ascending = false, { sortBy(FileSort.Size) }, "files-sort-size")
                        }
                        if ("channel" in columns) LabelText("Channel", Modifier.width(ListLayout.placeColumn(scale)))
                        if ("updated" in columns) Row(Modifier.width(ListLayout.timeColumn(scale)), horizontalArrangement = Arrangement.End) {
                            SortLabel("Updated", sort == FileSort.Updated, ascending = false, { sortBy(FileSort.Updated) }, "files-sort-updated")
                        }
                        Gap(ListLayout.actionColumn)
                    }
                    Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 32.dp)) {
                        groups.forEach { group ->
                            val closed = group.id in collapsed
                            if (grouping != FileGrouping.None) {
                                TableGroupRow(group.id, group.title, group.count, closed, { collapsed = if (closed) collapsed - group.id else collapsed + group.id }) {
                                    if (group.channel) Text("#", color = colors.mutedForeground, fontSize = AmbType.subheadline)
                                }
                            }
                            if (grouping == FileGrouping.None || !closed) group.entries.forEach { entry ->
                                when (entry) {
                                    is FileEntry.Folder -> FolderRowView(entry, entry.folder.id in openFolders, nameIndent, columns, kindWidth, sizeWidth, scale) {
                                        openFolders = if (entry.folder.id in openFolders) openFolders - entry.folder.id else openFolders + entry.folder.id
                                    }
                                    is FileEntry.File -> FileRowView(entry, snapshot.channelLabel(entry.file.channelId), nameIndent, columns, kindWidth, sizeWidth, scale)
                                }
                            }
                        }
                        if (groups.isEmpty()) TableNote("No files match “${search.trim()}”.", "files-no-match")
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderRowView(entry: FileEntry.Folder, open: Boolean, nameIndent: Dp, columns: Set<String>, kindWidth: Dp, sizeWidth: Dp, scale: Float, toggle: () -> Unit) {
    val colors = LocalAmbColors.current
    TableRow(
        tag = "folder-row-${entry.folder.id}",
        description = "Folder ${entry.folder.title}, ${entry.files.size} files, " + if (open) "open" else "closed",
        onClick = toggle,
        start = ListLayout.gutter + nameIndent - 20.dp,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ListLayout.rowGap), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (open) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight, null, Modifier.size(12.dp), tint = colors.mutedForeground)
                Box(Modifier.width(30.dp), contentAlignment = Alignment.Center) {
                    Icon(if (open) Icons.Outlined.FolderOpen else Icons.Outlined.Folder, null, Modifier.size(14.dp), tint = colors.mutedForeground)
                }
                Gap(8.dp)
                Text(entry.folder.title, color = colors.foreground, fontSize = AmbType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Gap(8.dp)
                Text("${entry.files.size}", color = colors.mutedForeground, fontSize = AmbType.footnote)
            }
            if ("kind" in columns) CellText("Folder", Modifier.width(kindWidth))
            if ("size" in columns) Gap(sizeWidth)
            if ("channel" in columns) Gap(ListLayout.placeColumn(scale))
            if ("updated" in columns) Row(Modifier.width(ListLayout.timeColumn(scale)), horizontalArrangement = Arrangement.End) { CellText(TableTime.label(entry.folder.updatedAt)) }
            Gap(ListLayout.actionColumn)
        }
    }
}

@Composable
private fun FileRowView(entry: FileEntry.File, channel: String?, nameIndent: Dp, columns: Set<String>, kindWidth: Dp, sizeWidth: Dp, scale: Float) {
    val colors = LocalAmbColors.current
    val file: FileItem = entry.file
    TableRow(
        tag = "file-row-${file.id}",
        description = "${file.name}, ${FileKind.word(file)}, ${FileKind.size(file.sizeBytes)}",
        onClick = null,
        start = ListLayout.gutter + nameIndent + if (entry.nested) 26.dp else 0.dp,
    ) {
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(ListLayout.rowGap), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FileBadge(FileKind.badge(file))
                Text(file.name, Modifier.weight(1f, fill = false), color = colors.foreground, fontSize = AmbType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!entry.nested) entry.folder?.let { Text("in ${it.title}", color = colors.mutedForeground, fontSize = AmbType.footnote, maxLines = 1) }
            }
            if ("kind" in columns) CellText(FileKind.word(file), Modifier.width(kindWidth))
            if ("size" in columns) Row(Modifier.width(sizeWidth).padding(end = 20.dp), horizontalArrangement = Arrangement.End) { CellText(FileKind.size(file.sizeBytes)) }
            if ("channel" in columns) CellText(channel?.let { "#$it" }.orEmpty(), Modifier.width(ListLayout.placeColumn(scale)))
            if ("updated" in columns) Row(Modifier.width(ListLayout.timeColumn(scale)), horizontalArrangement = Arrangement.End) { CellText(TableTime.label(file.updatedAt)) }
            RowActions("File actions", "file-actions-${file.id}", NotOnLinux.FILE_OPEN, emptyList())
        }
    }
}
