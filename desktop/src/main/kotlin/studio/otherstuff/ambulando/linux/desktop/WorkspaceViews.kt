package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.otherstuff.ambulando.linux.core.PanePlan
import studio.otherstuff.ambulando.linux.core.PaneSizing
import studio.otherstuff.ambulando.linux.core.PanelMode
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.palette.CommandPalette
import studio.otherstuff.ambulando.linux.core.palette.PaletteEntry
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.core.session.TabView
import studio.otherstuff.ambulando.linux.core.session.ThreadPanelView
import java.awt.Cursor

/**
 * A pane divider that resizes by pointer drag or by keyboard: focus it (Tab)
 * and use Left/Right, Shift for larger steps. [width] is the pane's current
 * width; [grow] is +1 when dragging right widens it (a pane on the left) and
 * −1 when dragging left widens it (a pane on the right).
 */
@Composable
fun ResizeHandle(width: Float, grow: Int, description: String, tag: String, onResize: (Float) -> Unit) {
    val colors = LocalAmbColors.current
    val density = LocalDensity.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val current by rememberUpdatedState(width)
    var dragged by remember { mutableStateOf<Float?>(null) }
    val drag = rememberDraggableState { deltaPx ->
        val start = dragged ?: current
        val next = start + grow * with(density) { deltaPx.toDp().value }
        dragged = next
        onResize(next)
    }
    Box(
        Modifier.width(7.dp).fillMaxHeight()
            .testTag(tag)
            .pointerHoverIcon(PointerIcon(Cursor(Cursor.E_RESIZE_CURSOR)))
            .hoverable(interaction)
            .draggable(drag, Orientation.Horizontal, interactionSource = interaction, onDragStarted = { dragged = current }, onDragStopped = { dragged = null })
            .onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val step = if (event.isShiftPressed) PaneSizing.KEY_STEP_LARGE else PaneSizing.KEY_STEP
                when (event.key) {
                    Key.DirectionRight -> { onResize(current + grow * step); true }
                    Key.DirectionLeft -> { onResize(current - grow * step); true }
                    else -> false
                }
            }
            .focusable(interactionSource = interaction)
            .semantics { contentDescription = "$description. Left and Right arrows resize." },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(if (focused || hovered) 3.dp else 1.dp).fillMaxHeight()
                .background(if (focused) colors.focusRing else colors.border),
        )
    }
}

/**
 * The Chat section of the desktop workspace: conversation tabs, the
 * conversation in front and the thread panel beside it (or over it when the
 * window is too narrow for both).
 */
@Composable
fun ChatWorkspace(shell: ShellState, plan: PanePlan, state: SessionState, session: LinuxSession, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val colors = LocalAmbColors.current
    val panel = state.panel
    SideEffect { focus.panelShown = plan.panel != PanelMode.Hidden }
    Column(modifier) {
        if (state.tabs.isNotEmpty()) {
            TabStrip(state.tabs, session, controller)
            HorizontalDivider(color = colors.border)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.fillMaxSize()) {
                ChatScreen(
                    state, session, focus, Modifier.weight(1f).fillMaxHeight(),
                    onShowPanel = if (panel != null && shell.preferences.panelCollapsed) ({ controller.dispatch(ShellCommand.TogglePanel) }) else null,
                )
                if (plan.panel == PanelMode.Beside && panel != null) {
                    ResizeHandle(plan.panelWidth, grow = -1, description = "Resize thread panel", tag = "panel-divider") {
                        controller.dispatch(ShellCommand.ResizePanel(it))
                    }
                    ThreadPanel(panel, state.unlocked, overlay = false, session, controller, focus, Modifier.width(plan.panelWidth.dp).fillMaxHeight())
                }
            }
            if (plan.panel == PanelMode.Overlay && panel != null) {
                ThreadPanel(panel, state.unlocked, overlay = true, session, controller, focus, Modifier.fillMaxSize())
            }
        }
    }
}

@Composable
private fun TabStrip(tabs: List<TabView>, session: LinuxSession, controller: AppController) {
    val colors = LocalAmbColors.current
    Row(
        Modifier.fillMaxWidth().background(colors.background).testTag("tab-strip")
            .semantics { paneTitle = "Conversation tabs" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp).semantics { selectableGroup() },
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            tabs.forEachIndexed { index, tab -> ConversationTab(tab, index, session) }
        }
        SmallButton("+", "New tab: choose a conversation (Ctrl+T)", "tab-new") { controller.dispatch(ShellCommand.OpenPalette(newTab = true)) }
        Spacer(Modifier.width(8.dp))
    }
}

private fun tabTag(tab: TabView) = "tab-${tab.key.channelId}" + (tab.key.threadId?.let { "-$it" } ?: "")

@Composable
private fun ConversationTab(tab: TabView, index: Int, session: LinuxSession) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusControl)
    val number = if (index < 9) " (Alt+${index + 1})" else ""
    Row(
        Modifier.heightIn(min = 32.dp)
            .background(if (tab.active) colors.selectedFill else if (hovered) colors.hoverFill else Color.Transparent, shape)
            .border(2.dp, if (focused) colors.focusRing else Color.Transparent, shape)
            .hoverable(interaction)
            .selectable(selected = tab.active, interactionSource = interaction, indication = null, role = Role.Tab) { session.selectTab(tab.key) }
            .semantics { contentDescription = "Tab ${tab.title}" + (if (tab.unread) ", unread" else "") + (if (tab.hasPanel) ", thread open beside it" else "") + number }
            .testTag(tabTag(tab))
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            tab.title + if (tab.unread) "  •" else "",
            Modifier.widthIn(max = 220.dp),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (tab.active) colors.foreground else colors.secondaryForeground,
            fontWeight = if (tab.active) FontWeight.SemiBold else FontWeight.Normal,
            fontSize = 13.sp,
        )
        SmallButton("×", "Close tab ${tab.title}" + if (tab.active) " (Ctrl+W)" else "", "${tabTag(tab)}-close") { session.closeTab(tab.key) }
    }
}

/** A compact, labelled, keyboard-reachable button. */
@Composable
private fun SmallButton(text: String, description: String, tag: String, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusControl)
    Box(
        Modifier.size(26.dp)
            .background(if (hovered) colors.hoverFill else Color.Transparent, shape)
            .border(2.dp, if (focused) colors.focusRing else Color.Transparent, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = colors.mutedForeground, fontSize = 15.sp) }
}

/**
 * The thread beside the channel in front: its messages, unsent replies and a
 * composer whose text is the thread's own draft. In a narrow window it covers
 * the conversation; Escape or "Back" returns to the channel.
 */
@Composable
private fun ThreadPanel(panel: ThreadPanelView, unlocked: Boolean, overlay: Boolean, session: LinuxSession, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val colors = LocalAmbColors.current
    val target = panel.target
    val title = target.threadTitle?.takeIf { it.isNotBlank() } ?: "Thread"
    Column(
        modifier.background(colors.background).testTag("thread-panel").focusGroup()
            .semantics { paneTitle = "Thread" }
            .let { m ->
                if (!overlay) m else m.onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyDown && e.key == Key.Escape) { session.closeThreadPanel(); true } else false
                }
            }
            .padding(horizontal = 18.dp, vertical = 14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (overlay) {
                OutlinedButton(onClick = { session.closeThreadPanel() }, Modifier.testTag("thread-panel-back")) { Text("Back to #${target.channelLabel}", maxLines = 1) }
            }
            Column(Modifier.weight(1f)) {
                PanelTitle(title, focus.panel)
                Text("in #${target.channelLabel}", color = colors.mutedForeground, fontSize = 12.sp, maxLines = 1)
            }
            SmallButton("⇱", "Open thread in a tab", "thread-panel-tab") { session.openPanelThreadInTab() }
            if (!overlay) SmallButton("›", "Collapse thread panel (Ctrl+Backslash)", "thread-panel-collapse") { controller.dispatch(ShellCommand.TogglePanel) }
            SmallButton("×", "Close thread panel", "thread-panel-close") { session.closeThreadPanel() }
        }
        val status = when {
            panel.conversation.fetchProblem != null -> "Could not update: ${panel.conversation.fetchProblem}"
            panel.conversation.fetching -> "Updating…"
            else -> null
        }
        status?.let { Text(it, color = colors.mutedForeground, fontSize = 12.sp, modifier = Modifier.testTag("thread-panel-status")) }
        Spacer(Modifier.padding(4.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MessageList(panel.conversation, target, inThread = true, session, onOpenThread = {}, tag = "panel-list")
        }
        HorizontalDivider(color = colors.border)
        Composer(
            draft = panel.draft,
            label = "Reply in thread",
            enabled = unlocked,
            onChange = { session.updateDraft(it, target) },
            onSend = { session.send(target) },
            tag = "panel-composer",
            sendTag = "panel-send",
        )
    }
}

@Composable
private fun PanelTitle(text: String, focusRequester: FocusRequester) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Text(
        text,
        Modifier.focusRequester(focusRequester).focusable(interactionSource = interaction)
            .border(2.dp, if (focused) colors.focusRing else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl))
            .testTag("thread-panel-title").padding(2.dp),
        fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

/**
 * The command palette (Ctrl+K): type to filter, Up/Down to choose, Enter to
 * run, Escape to close. Ctrl+T opens it to choose a conversation for a new tab.
 */
@Composable
fun CommandPaletteOverlay(shell: ShellState, session: SessionState, controller: AppController, windowWidth: Dp) {
    val colors = LocalAmbColors.current
    val request = shell.palette ?: return
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableIntStateOf(0) }
    val all = remember(shell, session) { CommandPalette.entries(shell, session) }
    val shown = remember(all, query) { CommandPalette.filter(all, query) }
    if (selected > shown.lastIndex) selected = shown.lastIndex.coerceAtLeast(0)
    val field = remember { FocusRequester() }
    val list = rememberLazyListState()
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    LaunchedEffect(selected, shown) { if (shown.isNotEmpty()) list.animateScrollToItem(selected) }
    Box(
        Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.28f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { controller.dispatch(ShellCommand.ClosePalette) }
            .testTag("palette-scrim"),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.padding(top = 56.dp, start = 12.dp, end = 12.dp)
                .width(minOf(560.dp, windowWidth - 24.dp))
                .background(colors.card, RoundedCornerShape(AmbMetrics.radiusPanel))
                .border(1.dp, colors.border, RoundedCornerShape(AmbMetrics.radiusPanel))
                // Swallow clicks so they do not reach the scrim.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .testTag("palette").semantics { paneTitle = "Command palette" }
                .padding(10.dp),
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it; selected = 0 },
                singleLine = true,
                label = { Text(if (request.newTab) "Open in a new tab" else "Go to a tab, channel or command") },
                modifier = Modifier.fillMaxWidth().focusRequester(field).testTag("palette-query")
                    .onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> { if (shown.isNotEmpty()) selected = (selected + 1) % shown.size; true }
                            Key.DirectionUp -> { if (shown.isNotEmpty()) selected = Math.floorMod(selected - 1, shown.size); true }
                            Key.Enter, Key.NumPadEnter -> { shown.getOrNull(selected)?.let { controller.perform(it.action) }; true }
                            Key.Escape -> { controller.dispatch(ShellCommand.ClosePalette); true }
                            else -> false
                        }
                    },
            )
            Spacer(Modifier.padding(3.dp))
            if (shown.isEmpty()) {
                Text("Nothing matches.", Modifier.padding(8.dp).testTag("palette-empty"), color = colors.mutedForeground, fontSize = 13.sp)
            }
            LazyColumn(Modifier.heightIn(max = 380.dp).fillMaxWidth(), state = list) {
                itemsIndexed(shown, key = { _, e -> e.id }) { index, entry ->
                    PaletteRow(entry, index == selected) { controller.perform(entry.action) }
                }
            }
        }
    }
}

@Composable
private fun PaletteRow(entry: PaletteEntry, selected: Boolean, onChoose: () -> Unit) {
    val colors = LocalAmbColors.current
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.selectedFill else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl))
            .clickable(role = Role.Button, onClick = onChoose)
            .semantics { contentDescription = entry.kind.label + ": " + entry.title + (entry.shortcut?.let { ", $it" } ?: "") }
            .testTag("palette-entry-${entry.id}")
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(entry.title, Modifier.weight(1f), color = colors.foreground, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
        entry.detail?.let { Text(it, color = colors.mutedForeground, fontSize = 12.sp, maxLines = 1) }
        Text(entry.shortcut ?: entry.kind.label, color = colors.faint, fontSize = 11.sp, maxLines = 1)
    }
}
