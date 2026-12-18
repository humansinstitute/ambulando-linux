package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.core.session.ThreadPanelView

/**
 * Mac `ThreadFocus` in its `ModalCard`: a thread over the window, wherever it was opened from (a reply count in a
 * channel, a Chat inbox card or a Deck update). Its header has the speech-bubble glyph, the thread title, then
 * refresh, `…`, expand and close at 44 dp. Its messages are separated by hairlines, and its composer writes the
 * thread's own durable draft. Escape, the close button or a click on the backdrop closes it; the draft stays.
 */
@Composable
fun ThreadModal(panel: ThreadPanelView, state: SessionState, session: LinuxSession, controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    val target = panel.target
    val title = target.threadTitle?.takeIf { it.isNotBlank() } ?: "Thread"
    var expanded by remember { mutableStateOf(false) }
    val composer = remember { FocusRequester() }
    // Keyboard focus moves into the thread when it opens (Mac: the reply field is first responder).
    LaunchedEffect(target.threadId) { runCatching { composer.requestFocus() } }
    ModalCard(
        expanded = expanded,
        onDismiss = { controller.closeThreadModal() },
        tag = "thread-panel",
        title = "Thread: $title",
        first = focus.panel,
    ) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).padding(start = 18.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Icon(Icons.Outlined.Forum, null, Modifier.size(17.dp), tint = colors.mutedForeground)
            Box(Modifier.size(8.dp))
            ThreadTitle(title, focus.panel, Modifier.weight(1f))
            HeaderButton(Icons.Outlined.Refresh, "Refresh (Ctrl+R)", "thread-panel-refresh") { controller.dispatch(ShellCommand.RefreshData) }
            // Mac pin toggle and thread artefacts panel, in their Mac places; Linux has neither yet.
            UnavailableIconButton(Icons.Outlined.PushPin, "Pin thread", NotOnLinux.PIN, "thread-panel-pin", width = 36.dp, height = 44.dp)
            UnavailableIconButton(Icons.Outlined.ContentPaste, "Thread artefacts", NotOnLinux.THREAD_ARTEFACTS, "thread-panel-artefacts", width = 36.dp, height = 44.dp)
            ThreadMenu(controller)
            HeaderButton(
                if (expanded) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                if (expanded) "Restore thread size" else "Expand thread to the window", "thread-panel-expand",
            ) { expanded = !expanded }
            HeaderButton(Icons.Outlined.Close, "Close thread (Escape)", "thread-panel-close") { controller.closeThreadModal() }
        }
        HorizontalDivider(color = colors.border)
        // Mac thread conversation header: the channel, then up to five people in the thread.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("thread-panel-channel"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(target.channelLabel, Modifier.weight(1f), color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            panel.conversation.messages.map { it.sender }.distinct().take(5).forEach { SquareMonogram(it, 24.dp, Modifier.semantics { contentDescription = it }) }
        }
        HorizontalDivider(color = colors.border)
        val status = when {
            panel.conversation.fetchProblem != null -> "Could not update: ${panel.conversation.fetchProblem}"
            panel.conversation.fetching -> "Updating…"
            else -> null
        }
        status?.let { Text(it, color = colors.mutedForeground, fontSize = AmbType.caption, modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp).testTag("thread-panel-status")) }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MessageList(panel.conversation, target, inThread = true, session, onOpenThread = {}, tag = "panel-list", separated = true)
        }
        Composer(
            draft = panel.draft,
            label = "Reply",
            enabled = state.unlocked,
            onChange = { session.updateDraft(it, target) },
            onSend = { session.send(target) },
            tag = "panel-composer",
            sendTag = "panel-send",
            focusRequester = composer,
        )
    }
}

/** The thread title (headline); the modal's heading, where F6 lands. */
@Composable
private fun ThreadTitle(title: String, focusRequester: FocusRequester, modifier: Modifier) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Column(
        modifier.focusRequester(focusRequester).focusable(interactionSource = interaction)
            .focusOutline(focused, RoundedCornerShape(AmbMetrics.radiusControl))
            .semantics(mergeDescendants = true) { heading() }
            .testTag("thread-panel-title").padding(2.dp),
    ) {
        Text(title, fontSize = AmbType.headline, fontWeight = FontWeight.SemiBold, color = colors.foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun HeaderButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, tag: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    AmbIconButton(icon, description, onClick, modifier.testTag(tag), size = 44.dp, iconSize = 17.dp, tint = LocalAmbColors.current.foreground)
}

/** The thread's `…` menu: what Linux can do with a thread here (open it in a tab of its own). */
@Composable
private fun ThreadMenu(controller: AppController) {
    val colors = LocalAmbColors.current
    var open by remember { mutableStateOf(false) }
    Box {
        HeaderButton(Icons.Outlined.MoreHoriz, "More thread actions", "thread-panel-more") { open = true }
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = colors.raised, shape = RoundedCornerShape(AmbMetrics.radiusPanel),
            border = BorderStroke(1.dp, colors.borderStrong),
        ) {
            MenuRow("Open in a tab", Icons.AutoMirrored.Outlined.OpenInNew, "thread-panel-tab") { open = false; controller.openThreadInTab() }
        }
    }
}
