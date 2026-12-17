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
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.MessageView
import studio.otherstuff.ambulando.linux.core.session.PendingState
import studio.otherstuff.ambulando.linux.core.session.PendingView
import studio.otherstuff.ambulando.linux.core.session.SessionState

/**
 * The open conversation: a channel's posts or a thread's messages, unsent
 * messages and the composer. Everything shown comes from the local store;
 * opening a channel shows what is cached at once while its catch-up runs.
 */
@Composable
fun ChatScreen(state: SessionState, session: LinuxSession, focus: FocusRegions, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    val chat = state.chat
    Column(modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 18.dp)) {
        if (chat == null) {
            ScreenTitle("Chat", focus.content, Modifier.testTag("screen-title"))
            Spacer(Modifier.padding(6.dp))
            Notice(state, session)
            Text(
                if (state.activeWorkspace == null) "Open a workspace to see its channels." else "Choose a channel in the sidebar.",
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
                Modifier.testTag("screen-title"),
            )
            Spacer(Modifier.weight(1f))
            val status = when {
                state.conversation.fetchProblem != null -> "Could not update: ${state.conversation.fetchProblem}"
                state.conversation.fetching -> "Updating…"
                !state.unlocked -> "Locked: showing saved messages"
                else -> null
            }
            status?.let { Text(it, color = colors.mutedForeground, fontSize = 12.sp, modifier = Modifier.testTag("chat-status")) }
        }
        Spacer(Modifier.padding(4.dp))
        Notice(state, session)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MessageList(state, session)
        }
        HorizontalDivider(color = colors.border)
        Composer(state, session)
    }
}

@Composable
private fun MessageList(state: SessionState, session: LinuxSession) {
    val colors = LocalAmbColors.current
    val conversation = state.conversation
    val listState = rememberLazyListState()
    val total = conversation.messages.size + conversation.pending.size
    LaunchedEffect(state.chat, total) { if (total > 0) listState.scrollToItem(total - 1) }
    if (!conversation.loaded) {
        Text("Loading saved messages…", color = colors.mutedForeground, fontSize = 13.sp)
        return
    }
    if (total == 0) {
        Text(
            if (conversation.fetching) "Loading messages…" else "No messages yet.",
            color = colors.mutedForeground, fontSize = 13.sp, modifier = Modifier.testTag("chat-no-messages"),
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize().testTag("message-list"), state = listState, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        items(conversation.messages, key = { it.id }) { message -> MessageRow(message, inThread = state.chat?.threadId != null, session) }
        items(conversation.pending, key = { "pending-" + it.id }) { pending -> PendingRow(pending, session) }
    }
}

@Composable
private fun MessageRow(message: MessageView, inThread: Boolean, session: LinuxSession) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxWidth().testTag("message-${message.id}")) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message.sender, color = colors.foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(displayTime(message.createdAt), color = colors.faint, fontSize = 11.sp)
        }
        SelectionContainer { Text(message.body, color = colors.foreground, fontSize = 14.sp) }
        val thread = message.threadId
        if (!inThread && thread != null && message.replyCount > 0) {
            val label = if (message.replyCount == 1) "1 reply" else "${message.replyCount} replies"
            Text(
                label,
                Modifier.clickable { session.openThread(thread) }
                    .semantics { contentDescription = "Open thread, $label" }
                    .testTag("open-thread-${message.id}")
                    .padding(top = 2.dp),
                color = colors.link, fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun PendingRow(pending: PendingView, session: LinuxSession) {
    val colors = LocalAmbColors.current
    val label = when (pending.state) {
        PendingState.Locked -> "Waiting for unlock"
        PendingState.Queued -> "Queued"
        PendingState.Sending -> "Sending…"
        PendingState.Retrying -> "Not sent yet; retrying"
        PendingState.Failed -> "Not sent" + (pending.problem?.let { ": $it" } ?: "")
    }
    Column(
        Modifier.fillMaxWidth().background(colors.sidebar, RoundedCornerShape(AmbMetrics.radiusControl)).padding(8.dp).testTag("pending-${pending.id}"),
    ) {
        Text("You · $label", color = if (pending.state == PendingState.Failed) colors.warning else colors.mutedForeground, fontSize = 12.sp)
        SelectionContainer { Text(pending.body, color = colors.foreground, fontSize = 14.sp) }
        if (pending.state == PendingState.Failed || pending.state == PendingState.Retrying) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                OutlinedButton(onClick = { session.retry(pending.id) }, Modifier.testTag("retry-${pending.id}")) { Text("Retry") }
                OutlinedButton(onClick = { session.editPending(pending.id) }) { Text("Edit") }
                OutlinedButton(onClick = { session.removePending(pending.id) }, Modifier.testTag("remove-${pending.id}")) { Text("Remove") }
            }
        }
    }
}

@Composable
private fun Composer(state: SessionState, session: LinuxSession) {
    val canSend = state.unlocked && state.draft.isNotBlank()
    Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
            value = state.draft,
            onValueChange = { session.updateDraft(it) },
            label = { Text(if (state.chat?.threadId != null) "Reply" else "Message #${state.chat?.channelLabel.orEmpty()}") },
            modifier = Modifier.weight(1f).heightIn(min = 56.dp, max = 200.dp).testTag("composer")
                .onPreviewKeyEvent { event ->
                    // Enter sends; Shift+Enter starts a new line.
                    if (event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter) && !event.isShiftPressed) {
                        if (canSend) session.send()
                        true
                    } else false
                },
        )
        Button(onClick = { session.send() }, enabled = canSend, modifier = Modifier.width(96.dp).testTag("send")) { Text("Send") }
    }
    if (!state.unlocked) {
        Text("Unlock to send. Your draft is kept.", color = LocalAmbColors.current.mutedForeground, fontSize = 12.sp)
    }
}

/** "2026-12-17T06:01:00.000Z" → "2026-12-17 06:01" in the computer's time zone. */
internal fun displayTime(iso: String): String = runCatching {
    val instant = java.time.Instant.parse(iso)
    java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(java.time.ZoneId.systemDefault()).format(instant)
}.getOrDefault(iso)
