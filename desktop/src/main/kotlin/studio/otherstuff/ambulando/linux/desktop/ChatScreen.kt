package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import studio.otherstuff.ambulando.linux.core.session.ConversationView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.MessageView
import studio.otherstuff.ambulando.linux.core.session.PendingState
import studio.otherstuff.ambulando.linux.core.session.PendingView
import studio.otherstuff.ambulando.linux.core.session.SessionState

/**
 * The open conversation: a channel's posts or a thread's messages, unsent
 * messages and the composer. Everything shown comes from the local store;
 * opening a channel shows what is cached at once while its catch-up runs.
 * A post's replies open in the thread panel beside it ([LinuxSession.openThreadPanel]).
 */
@Composable
fun ChatScreen(
    state: SessionState,
    session: LinuxSession,
    focus: FocusRegions,
    modifier: Modifier = Modifier,
    /** Set when a thread is open beside this conversation but its panel is collapsed: shows it again. */
    onShowPanel: (() -> Unit)? = null,
) {
    val colors = LocalAmbColors.current
    val chat = state.chat
    Column(modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
        if (chat == null) {
            ScreenTitle("Chat", focus.content, Modifier.testTag("screen-title"))
            Spacer(Modifier.padding(6.dp))
            Notice(state, session)
            Text(
                when {
                    state.activeWorkspace == null -> "Open a workspace to see its channels."
                    state.tabs.isNotEmpty() -> "Choose a tab, or a channel in the sidebar (Ctrl+K to search)."
                    else -> "Choose a channel in the sidebar (Ctrl+K to search)."
                },
                color = colors.mutedForeground, fontSize = 14.sp, modifier = Modifier.testTag("chat-empty"),
            )
            return@Column
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (chat.threadId != null) {
                OutlinedButton(onClick = { session.closeThread() }, Modifier.testTag("thread-back")) { Text("Back to #${chat.channelLabel}") }
            }
            ScreenTitle(
                if (chat.threadId == null) "#${chat.channelLabel}" else (chat.threadTitle?.takeIf { it.isNotBlank() } ?: "Thread"),
                focus.content,
                Modifier.weight(1f, fill = false).testTag("screen-title"),
            )
            Spacer(Modifier.weight(1f))
            val status = when {
                state.conversation.fetchProblem != null -> "Could not update: ${state.conversation.fetchProblem}"
                state.conversation.fetching -> "Updating…"
                else -> null
            }
            status?.let { Text(it, color = colors.mutedForeground, fontSize = 12.sp, maxLines = 1, modifier = Modifier.testTag("chat-status")) }
            onShowPanel?.let { show ->
                OutlinedButton(onClick = show, Modifier.testTag("show-thread-panel").semantics { contentDescription = "Show thread panel (Ctrl+Backslash)" }) { Text("Show thread") }
            }
        }
        Spacer(Modifier.padding(4.dp))
        Notice(state, session)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MessageList(
                conversation = state.conversation,
                conversationKey = chat,
                inThread = chat.threadId != null,
                session = session,
                onOpenThread = { session.openThreadPanel(it) },
                tag = "message-list",
            )
        }
        HorizontalDivider(color = colors.border)
        Composer(
            draft = state.draft,
            label = if (chat.threadId != null) "Reply" else "Message #${chat.channelLabel}",
            enabled = state.unlocked,
            // The conversation this composer shows: text typed during a switch is kept with it.
            onChange = { session.updateDraft(it, chat) },
            onSend = { session.send(chat) },
            tag = "composer",
            sendTag = "send",
            focusRequester = focus.composer,
        )
    }
}

@Composable
internal fun MessageList(
    conversation: ConversationView,
    conversationKey: Any?,
    inThread: Boolean,
    session: LinuxSession,
    onOpenThread: (String) -> Unit,
    tag: String,
) {
    val colors = LocalAmbColors.current
    val listState = rememberLazyListState()
    val total = conversation.messages.size + conversation.pending.size
    LaunchedEffect(conversationKey, total) { if (total > 0) listState.scrollToItem(total - 1) }
    if (!conversation.loaded) {
        Text("Loading saved messages…", color = colors.mutedForeground, fontSize = 13.sp)
        return
    }
    if (total == 0) {
        Text(
            if (conversation.fetching) "Loading messages…" else "No messages yet.",
            color = colors.mutedForeground, fontSize = 13.sp, modifier = Modifier.testTag("$tag-empty"),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize().testTag(tag), state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(conversation.messages, key = { it.id }) { message -> MessageRow(message, inThread, onOpenThread, tag) }
        items(conversation.pending, key = { "pending-" + it.id }) { pending -> PendingRow(pending, session, tag) }
    }
}

@Composable
private fun MessageRow(message: MessageView, inThread: Boolean, onOpenThread: (String) -> Unit, listTag: String) {
    val colors = LocalAmbColors.current
    // The main list keeps its original tags; the panel's are prefixed so both can be on screen together.
    val prefix = if (listTag == "message-list") "" else "$listTag-"
    Column(Modifier.fillMaxWidth().testTag("${prefix}message-${message.id}")) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message.sender, color = colors.foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(displayTime(message.createdAt), color = colors.faint, fontSize = 11.sp)
        }
        SelectionContainer { Text(message.body, color = colors.foreground, fontSize = 14.sp) }
        val thread = message.threadId
        if (!inThread && thread != null && message.replyCount > 0) {
            val label = if (message.replyCount == 1) "1 reply" else "${message.replyCount} replies"
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            Text(
                label,
                Modifier
                    .border(2.dp, if (focused) colors.focusRing else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl))
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onOpenThread(thread) }
                    .semantics { contentDescription = "Open thread beside the channel, $label" }
                    .testTag("${prefix}open-thread-${message.id}")
                    .padding(horizontal = 2.dp, vertical = 2.dp),
                color = colors.link, fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun PendingRow(pending: PendingView, session: LinuxSession, listTag: String) {
    val colors = LocalAmbColors.current
    val prefix = if (listTag == "message-list") "" else "$listTag-"
    val label = when (pending.state) {
        PendingState.Waiting -> "Waiting to send"
        PendingState.Sending -> "Sending…"
        PendingState.Retrying -> "Not sent yet; retrying"
        PendingState.Failed -> "Not sent" + (pending.problem?.let { ": $it" } ?: "")
    }
    Column(
        Modifier.fillMaxWidth().background(colors.sidebar, RoundedCornerShape(AmbMetrics.radiusControl)).padding(8.dp).testTag("${prefix}pending-${pending.id}"),
    ) {
        Text("You · $label", color = if (pending.state == PendingState.Failed) colors.warning else colors.mutedForeground, fontSize = 12.sp)
        SelectionContainer { Text(pending.body, color = colors.foreground, fontSize = 14.sp) }
        if (pending.state == PendingState.Failed || pending.state == PendingState.Retrying) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                OutlinedButton(onClick = { session.retry(pending.id) }, Modifier.testTag("${prefix}retry-${pending.id}")) { Text("Retry") }
                OutlinedButton(onClick = { session.editPending(pending.id) }) { Text("Edit") }
                OutlinedButton(onClick = { session.removePending(pending.id) }, Modifier.testTag("${prefix}remove-${pending.id}")) { Text("Remove") }
            }
        }
    }
}

/** A composer: Enter sends, Shift+Enter starts a new line. Its text is the durable draft of one conversation. */
@Composable
internal fun Composer(
    draft: String,
    label: String,
    enabled: Boolean,
    onChange: (String) -> Unit,
    onSend: () -> Unit,
    tag: String,
    sendTag: String,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
) {
    val canSend = enabled && draft.isNotBlank()
    Row(modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = draft,
            onValueChange = onChange,
            label = { Text(label, maxLines = 1) },
            modifier = Modifier.weight(1f).heightIn(min = 56.dp, max = 200.dp).testTag(tag)
                .let { m -> if (focusRequester != null) m.focusRequester(focusRequester) else m }
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter) && !event.isShiftPressed) {
                        if (canSend) onSend()
                        true
                    } else false
                },
        )
        Button(onClick = onSend, enabled = canSend, modifier = Modifier.width(96.dp).testTag(sendTag)) { Text("Send") }
    }
}

/** "2026-12-17T06:01:00.000Z" → "2026-12-17 06:01" in the computer's time zone. */
internal fun displayTime(iso: String): String = runCatching {
    val instant = java.time.Instant.parse(iso)
    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault()).format(instant)
}.getOrDefault(iso)
