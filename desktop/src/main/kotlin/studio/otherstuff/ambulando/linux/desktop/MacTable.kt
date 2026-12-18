package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layoutId
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.work.TaskSize
import studio.otherstuff.ambulando.linux.core.work.TaskStatus

/*
 * The Mac content tables (`native-ip` `Theme/AmbTable.swift`): a toolbar of search, sort and group menus and the
 * page's action; a labels row; group rows (fold, mark, name, count); one-line rows with edge-to-edge hairlines and
 * hover fills; and a ••• menu. Sizes follow the app text size, and columns give way before the title does.
 */

/** Mac `Amb.ListLayout` and `AmbTable` metrics. Widths that scale with the text size take [scale]. */
internal object ListLayout {
    val leading = 20.dp
    val trailing = 16.dp
    val sectionTop = 18.dp
    val rowGap = 10.dp
    val actionColumn = 28.dp
    val gutter = 20.dp
    val titleIndent = 48.dp
    val titleMinimum = 200.dp
    fun rowHeight(scale: Float) = 38.dp * scale
    fun labelsHeight(scale: Float) = 32.dp * scale
    fun sizeColumn(scale: Float) = 88.dp * scale
    fun placeColumn(scale: Float) = 120.dp * scale
    fun personColumn(scale: Float) = 140.dp * scale
    fun statusColumn(scale: Float) = 116.dp * scale
    fun timeColumn(scale: Float) = 84.dp * scale
    fun kindColumn(scale: Float) = 96.dp * scale

    /**
     * Mac `AmbTable.fitting`: the columns that fit in [width] with the title at its minimum. Columns leave in [dropOrder]
     * until the rest fit.
     */
    fun <C> fitting(columns: List<Pair<C, Dp>>, dropOrder: List<C>, width: Dp, titleIndent: Dp = this.titleIndent): Set<C> {
        val shown = columns.toMutableList()
        if (width <= 0.dp) return shown.map { it.first }.toSet()
        val fixed = gutter + 16.dp + titleIndent + titleMinimum + rowGap + actionColumn + trailing
        fun needed(): Dp = shown.fold(fixed) { acc, c -> acc + c.second + rowGap }
        for (column in dropOrder) if (needed() > width) shown.removeAll { it.first == column }
        return shown.map { it.first }.toSet()
    }
}

/** The app text-size factor (Ctrl+= / Ctrl+-), for Mac metrics that scale with the text. */
@Composable
internal fun textScale(): Float = LocalDensity.current.fontScale

/**
 * Mac `MacChannelToolbar` / `ChannelBarLayout`: the search field (at most 260 wide), the menus, trailing segments, and
 * the page's action at the far right. When the menus would leave the search under 220 they wrap onto a second line.
 * [trailing] marks which [controls] sit at the right edge (the Mac's segmented controls). [keys] names each control so
 * one that stays when others come and go keeps its state and keyboard focus.
 */
@Composable
internal fun TableToolbar(
    search: @Composable () -> Unit,
    controls: List<@Composable () -> Unit>,
    trailing: Set<Int> = emptySet(),
    action: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    keys: List<Any>? = null,
) {
    Layout(
        content = {
            Box(Modifier.layoutId("search")) { search() }
            controls.forEachIndexed { i, c -> key(keys?.getOrNull(i) ?: i) { Box(Modifier.layoutId(i)) { c() } } }
            Box(Modifier.layoutId("action")) { action() }
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val gap = 10.dp.roundToPx()
        val rowGap = 8.dp.roundToPx()
        val width = constraints.maxWidth
        val loose = Constraints()
        val actionPlace = measurables.first { it.layoutId == "action" }.measure(loose)
        val controlPlaces = controls.indices.map { i -> measurables.first { it.layoutId == i }.measure(loose) }
        val needed = controlPlaces.sumOf { it.width + gap }
        val available = width - actionPlace.width - gap
        val wrap = available - needed < 220.dp.roundToPx()
        val searchWidth = maxOf(0, minOf(260.dp.roundToPx(), available - if (wrap) 0 else needed))
        val searchPlace = measurables.first { it.layoutId == "search" }.measure(Constraints.fixedWidth(searchWidth))
        var height = maxOf(searchPlace.height, actionPlace.height)
        val positions = ArrayList<Pair<Int, Int>>()
        var x = searchWidth + gap
        var y = 0
        var lineHeight = 0
        controlPlaces.forEachIndexed { i, p ->
            if (wrap && (i == 0 || x + p.width > width)) {
                y = height + rowGap
                x = 0
            }
            if (i in trailing) x = (if (wrap) width else available) - p.width
            positions += x to y
            x += p.width + gap
            lineHeight = maxOf(lineHeight, y + p.height)
            height = maxOf(height, y + p.height)
        }
        layout(width, height) {
            val firstLine = maxOf(searchPlace.height, actionPlace.height)
            searchPlace.place(0, (firstLine - searchPlace.height) / 2)
            actionPlace.place(width - actionPlace.width, (firstLine - actionPlace.height) / 2)
            controlPlaces.forEachIndexed { i, p ->
                val (px, py) = positions[i]
                val line = if (py == 0) firstLine else p.height
                p.place(px, py + (line - p.height) / 2)
            }
        }
    }
}


/**
 * Mac `AmbTableToolbarMenu`: a muted chip reading "Sort  Updated ⌄"; its menu ticks the current choice. At large text
 * sizes it shows its [icon] alone (the full text stays its accessible name).
 */
@Composable
internal fun <T> TableMenu(
    title: String,
    icon: ImageVector,
    values: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    tag: String,
) {
    val colors = LocalAmbColors.current
    var open by remember { mutableStateOf(false) }
    val compact = textScale() >= 1.3f
    Box {
        ChannelControl("$title: ${label(selected)}", { open = true }, tag = tag) {
            if (compact) Icon(icon, null, Modifier.size(13.dp), tint = colors.secondaryForeground)
            else {
                Text(title, color = colors.foreground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium, maxLines = 1)
                Text(label(selected), color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium, maxLines = 1)
            }
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(12.dp), tint = colors.secondaryForeground)
        }
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = colors.raised, shape = RoundedCornerShape(AmbMetrics.radiusPanel),
            border = BorderStroke(1.dp, colors.borderStrong),
        ) {
            values.forEach { value ->
                MenuRow(label(value), if (value == selected) Icons.Outlined.Check else null, "$tag-${label(value).lowercase().replace(' ', '-')}") {
                    open = false; onSelect(value)
                }
            }
        }
    }
}

/** Mac table labels row: footnote medium muted, 32 tall, a hairline under it. */
@Composable
internal fun TableLabels(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
    val colors = LocalAmbColors.current
    Row(
        modifier.fillMaxWidth().height(ListLayout.labelsHeight(textScale()))
            .padding(start = ListLayout.gutter, end = ListLayout.trailing).testTag("table-labels"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(ListLayout.rowGap),
        content = content,
    )
    Hairline()
}

/** A column label in the labels row ("Status"). */
@Composable
internal fun LabelText(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.footnote, fontWeight = FontWeight.Medium, maxLines = 1)
}

/** Mac `sortLabel`: a column label that sorts by it; the active one is ink with an arrow. */
@Composable
internal fun SortLabel(text: String, active: Boolean, ascending: Boolean, onClick: () -> Unit, tag: String, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        modifier.focusOutline(focused)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = "Sort by ${text.lowercase()}" }
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Text(text, color = if (active) colors.foreground else colors.mutedForeground, fontSize = AmbType.footnote, fontWeight = FontWeight.Medium, maxLines = 1)
        if (active) Icon(if (ascending) Icons.Outlined.ArrowUpward else Icons.Outlined.ArrowDownward, null, Modifier.size(10.dp), tint = colors.foreground)
    }
}

@Composable
internal fun Hairline(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(LocalAmbColors.current.border))
}

/**
 * Mac `AmbTableGroupRow`: fold chevron, a mark, the name (subheadline semibold) and its count, a hairline under it.
 * Linux cannot create items yet, so the Mac's "+" (shown only to someone who can write) is left out.
 */
@Composable
internal fun TableGroupRow(id: String, title: String, count: Int, closed: Boolean, onToggle: () -> Unit, mark: (@Composable () -> Unit)? = null) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.fillMaxWidth().padding(start = ListLayout.gutter, end = ListLayout.trailing, top = ListLayout.sectionTop, bottom = 8.dp)
            .semantics(mergeDescendants = true) { heading() }.testTag("table-group-$id"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(16.dp).focusOutline(focused)
                .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onToggle)
                .semantics { contentDescription = (if (closed) "Show " else "Hide ") + title }
                .testTag("table-group-toggle-$id"),
            contentAlignment = Alignment.Center,
        ) { Icon(if (closed) Icons.Outlined.ChevronRight else Icons.Outlined.ExpandMore, null, Modifier.size(14.dp), tint = colors.mutedForeground) }
        mark?.invoke()
        Text(title, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text("$count", color = colors.mutedForeground, fontSize = AmbType.subheadline)
    }
    Hairline()
}

/**
 * Mac `AmbTableRule`: a one-line row with hover and selected fills edge to edge and a hairline under it. [onClick]
 * makes the row a button (Enter or a click); without it the row is text only.
 */
@Composable
internal fun TableRow(
    tag: String,
    description: String,
    onClick: (() -> Unit)?,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    start: Dp = 0.dp,
    content: @Composable RowScope.() -> Unit,
) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier.fillMaxWidth().heightIn(min = ListLayout.rowHeight(textScale()))
                .background(if (selected) colors.selectedFill else if (hovered) colors.hoverFill else Color.Transparent)
                .focusOutline(focused, RoundedCornerShape(0.dp))
                .hoverable(interaction)
                .then(
                    if (onClick != null) Modifier.clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
                    else Modifier,
                )
                .semantics(mergeDescendants = true) { contentDescription = description }
                .testTag(tag)
                .padding(start = start, end = ListLayout.trailing),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
        Hairline()
    }
}

/** Secondary text in a row cell (footnote, Mac `secondaryForeground`). */
@Composable
internal fun CellText(text: String, modifier: Modifier = Modifier, color: Color? = null) {
    Text(text, modifier, color = color ?: LocalAmbColors.current.secondaryForeground, fontSize = AmbType.footnote, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Mac `AmbTableCheckbox`, disabled: Linux has no bulk actions yet, so the box keeps its place but cannot be ticked. */
@Composable
internal fun TableCheckbox(label: String, tag: String) {
    val colors = LocalAmbColors.current
    UnavailableControl(label, NotOnLinux.BULK, tag) {
        Box(Modifier.size(16.dp, 28.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(16.dp).border(1.25.dp, colors.mutedForeground.copy(alpha = DISABLED_ALPHA), RoundedCornerShape(4.dp)))
        }
    }
}

/** The ••• menu of a row. [actions] are the real actions Linux offers; with none, the button says why. */
@Composable
internal fun RowActions(label: String, tag: String, reason: String, actions: List<Pair<String, () -> Unit>>) {
    val colors = LocalAmbColors.current
    if (actions.isEmpty()) {
        UnavailableIconButton(Icons.Outlined.MoreHoriz, label, reason, tag, width = ListLayout.actionColumn, height = 24.dp, iconSize = 15.dp)
        return
    }
    var open by remember { mutableStateOf(false) }
    Box {
        AmbIconButton(Icons.Outlined.MoreHoriz, label, { open = true }, Modifier.testTag(tag), size = ListLayout.actionColumn, iconSize = 15.dp)
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = colors.raised, shape = RoundedCornerShape(AmbMetrics.radiusPanel),
            border = BorderStroke(1.dp, colors.borderStrong),
        ) {
            actions.forEach { (title, action) -> MenuRow(title, null, "$tag-${title.lowercase().replace(' ', '-')}") { open = false; action() } }
        }
    }
}

/** Mac `TaskStatusRing`: a ring in the status colour; half filled in progress and review, filled when done. */
@Composable
internal fun TaskStatusRing(status: TaskStatus, size: Dp = 12.dp) {
    val color = Color(0xFF000000 or status.rgb)
    Canvas(Modifier.size(size)) {
        val stroke = 1.75.dp.toPx()
        val r = this.size.minDimension / 2 - stroke / 2
        if (status == TaskStatus.Backlog) {
            drawCircle(color, r, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(2.dp.toPx(), 2.dp.toPx()))))
        } else drawCircle(color, r, style = Stroke(stroke))
        when (status) {
            TaskStatus.InProgress, TaskStatus.Review -> {
                val inset = 3.dp.toPx()
                drawArc(color, -90f, 180f, true, Offset(inset, inset), Size(this.size.width - 2 * inset, this.size.height - 2 * inset))
            }
            TaskStatus.Done, TaskStatus.Archived -> drawCircle(color, this.size.minDimension / 2)
            else -> Unit
        }
    }
}

/** Mac `TaskSizeDot`: 9, 6 or 4 wide; the warning colour for Rock. */
@Composable
internal fun TaskSizeDot(priority: String) {
    val colors = LocalAmbColors.current
    val d = when (TaskSize.rank(priority)) { 0 -> 9.dp; 1 -> 6.dp; else -> 4.dp }
    Box(Modifier.width(10.dp), contentAlignment = Alignment.Center) {
        Box(Modifier.size(d).background(if (TaskSize.heavy(priority)) colors.warning else colors.mutedForeground, CircleShape))
    }
}

/** Mac `TaskSizeLabel`: the dot and the word, in the warning colour for Rock. */
@Composable
internal fun TaskSizeLabel(priority: String, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TaskSizeDot(priority)
        CellText(TaskSize.label(priority), color = if (TaskSize.heavy(priority)) colors.warning else colors.secondaryForeground)
    }
}

/** Mac `FileBadge`: the file's extension (at most four letters) on a small muted plate. */
@Composable
internal fun FileBadge(text: String) {
    val colors = LocalAmbColors.current
    val scale = minOf(textScale(), 1.5f)
    Box(Modifier.size(30.dp * scale, 18.dp * scale).background(colors.muted, RoundedCornerShape(3.dp)), contentAlignment = Alignment.Center) {
        Text(text, color = colors.secondaryForeground, fontSize = AmbType.caption, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * Text drawn inside a fixed-size shape (initials, a monogram): sized from the shape, so larger text settings never push
 * it outside. The shape itself grows where its caller scales it.
 */
@Composable
internal fun glyphSize(shape: Dp, ratio: Float): TextUnit = with(LocalDensity.current) { (shape * ratio).toSp() }

/** An initials circle (Mac `InitialsAvatar`) for assignees. */
@Composable
internal fun InitialsAvatar(name: String, size: Dp) {
    val colors = LocalAmbColors.current
    Box(Modifier.size(size).background(colors.monogram, CircleShape), contentAlignment = Alignment.Center) {
        Text(initials(name), color = colors.monogramForeground, fontSize = glyphSize(size, 0.42f), fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Mac "View all →" style trailing link. */
@Composable
internal fun ViewAllLink(text: String, tag: String, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Row(
        Modifier.focusOutline(focused).clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = text }.testTag(tag).padding(2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(text, color = colors.mutedForeground, fontSize = AmbType.caption)
        Icon(Icons.AutoMirrored.Outlined.ArrowForward, null, Modifier.size(11.dp), tint = colors.mutedForeground)
    }
}

/** A quiet centred message inside a table ("No tasks match …"). */
@Composable
internal fun TableNote(text: String, tag: String) {
    Box(Modifier.fillMaxWidth().padding(vertical = 40.dp), contentAlignment = Alignment.Center) {
        Text(text, Modifier.testTag(tag).widthIn(max = 520.dp), color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.footnote)
    }
}

@Composable
internal fun Gap(width: Dp) = Spacer(Modifier.width(width))
