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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material3.Icon
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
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
    Column(modifier.fillMaxSize().background(colors.background)) {
        if (chat == null) {
            PageHeader("Chat", focus.content)
            Column(Modifier.padding(horizontal = 24.dp, vertical = 12.dp)) { Notice(state, session) }
            EmptyState(
                Icons.Outlined.Forum, "No conversation open",
                when {
                    state.activeWorkspace == null -> "Open a workspace to see its channels."
                    state.tabs.isNotEmpty() -> "Choose a tab, or a channel in the sidebar (Ctrl+K to search)."
                    else -> "Choose a channel in the sidebar (Ctrl+K to search)."
                },
                titleTag = "chat-empty",
            )
            return@Column
        }
        // The conversation's own line under the header: the thread's way back and title, status and the panel toggle.
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (chat.threadId != null) {
                AmbButton(
                    "#${chat.channelLabel}", { session.closeThread() }, Modifier.testTag("thread-back"),
                    kind = AmbButtonKind.Ghost, compact = true, icon = Icons.AutoMirrored.Outlined.ArrowBack,
                    description = "Back to #${chat.channelLabel}",
                )
            }
            ScreenTitle(
                if (chat.threadId == null) "# ${chat.channelLabel}" else (chat.threadTitle?.takeIf { it.isNotBlank() } ?: "Thread"),
                focus.content,
                Modifier.weight(1f, fill = false).testTag("screen-title"),
                size = AmbType.headline,
            )
            Spacer(Modifier.weight(1f))
            val status = when {
                state.conversation.fetchProblem != null -> "Could not update: ${state.conversation.fetchProblem}"
                state.conversation.fetching -> "Updating…"
                else -> null
            }
            status?.let { Text(it, color = colors.mutedForeground, fontSize = AmbType.caption, maxLines = 1, modifier = Modifier.testTag("chat-status")) }
            onShowPanel?.let { show ->
                AmbButton("Show thread", show, Modifier.testTag("show-thread-panel"), compact = true, description = "Show thread panel (Ctrl+Backslash)")
            }
        }
        HorizontalDivider(color = colors.border)
        state.notice?.let { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Notice(state, session) } }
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
        Text("Loading saved messages…", Modifier.fillMaxWidth().padding(24.dp), color = colors.mutedForeground, fontSize = AmbType.callout, textAlign = TextAlign.Center)
        return
    }
    if (total == 0) {
        Text(
            if (conversation.fetching) "Loading messages…" else "No messages yet. Start a conversation below.",
            Modifier.fillMaxWidth().padding(24.dp).testTag("$tag-empty"),
            color = colors.mutedForeground, fontSize = AmbType.callout, textAlign = TextAlign.Center,
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize().testTag(tag), state = listState, contentPadding = PaddingValues(vertical = 8.dp)) {
        var lastDay: String? = null
        conversation.messages.forEach { message ->
            val day = displayDay(message.createdAt)
            if (day != null && day != lastDay) {
                val label = day
                item(key = "day-$label-${message.id}") { DaySeparator(label) }
            }
            lastDay = day ?: lastDay
            item(key = message.id) { MessageRow(message, inThread, onOpenThread, tag) }
        }
        items(conversation.pending, key = { "pending-" + it.id }) { pending -> PendingRow(pending, session, tag) }
    }
}

/** Mac chat day separator: a hairline either side of a muted date. */
@Composable
private fun DaySeparator(label: String) {
    val colors = LocalAmbColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(Modifier.weight(1f), color = colors.border)
        Text(label, color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium)
        HorizontalDivider(Modifier.weight(1f), color = colors.border)
    }
}

/**
 * Mac `MessageRow`: everyone else's messages are a flat row with a round avatar, the sender in semibold and a muted
 * time; your own sit on the right in a soft accent bubble.
 */
@Composable
private fun MessageRow(message: MessageView, inThread: Boolean, onOpenThread: (String) -> Unit, listTag: String) {
    val colors = LocalAmbColors.current
    // The main list keeps its original tags; the panel's are prefixed so both can be on screen together.
    val prefix = if (listTag == "message-list") "" else "$listTag-"
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = if (message.mine) 20.dp else 24.dp, top = 8.dp, bottom = 8.dp).testTag("${prefix}message-${message.id}"),
        horizontalArrangement = Arrangement.spacedBy(10.dp, if (message.mine) Alignment.End else Alignment.Start),
    ) {
        if (!message.mine) PersonMonogram(message.sender, 32.dp)
        Column(
            Modifier.let { if (message.mine) it.widthIn(max = 560.dp).background(colors.accent, RoundedCornerShape(AmbMetrics.radiusControl * 2)).padding(horizontal = 14.dp, vertical = 10.dp) else it.weight(1f, fill = false) },
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message.sender, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(displayTime(message.createdAt), color = colors.mutedForeground, fontSize = AmbType.caption)
            }
            SelectionContainer { Text(message.body, color = colors.foreground, fontSize = AmbType.body, lineHeight = AmbType.body * 1.45f) }
            val thread = message.threadId
            if (!inThread && thread != null && message.replyCount > 0) {
                val label = if (message.replyCount == 1) "1 reply" else "${message.replyCount} replies"
                val interaction = remember { MutableInteractionSource() }
                val focused by interaction.collectIsFocusedAsState()
                Row(
                    Modifier.padding(top = 4.dp)
                        .background(colors.muted, RoundedCornerShape(AmbMetrics.radiusControl))
                        .border(2.dp, if (focused) colors.focusRing else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl))
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onOpenThread(thread) }
                        .semantics { contentDescription = "Open thread beside the channel, $label" }
                        .testTag("${prefix}open-thread-${message.id}")
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(12.dp), tint = colors.primaryText)
                    Text(label, color = colors.primaryText, fontSize = AmbType.callout, fontWeight = FontWeight.Medium)
                }
            }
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
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp), horizontalArrangement = Arrangement.End) {
        Column(
            Modifier.widthIn(max = 560.dp)
                .background(colors.accent.copy(alpha = 0.6f), RoundedCornerShape(AmbMetrics.radiusControl * 2))
                .padding(horizontal = 14.dp, vertical = 10.dp).testTag("${prefix}pending-${pending.id}"),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text("You · $label", color = if (pending.state == PendingState.Failed) colors.destructive else colors.mutedForeground, fontSize = AmbType.caption)
            SelectionContainer { Text(pending.body, color = colors.foreground, fontSize = AmbType.body) }
            if (pending.state == PendingState.Failed || pending.state == PendingState.Retrying) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 4.dp)) {
                    AmbButton("Retry", { session.retry(pending.id) }, Modifier.testTag("${prefix}retry-${pending.id}"), compact = true)
                    AmbButton("Edit", { session.editPending(pending.id) }, compact = true)
                    AmbButton("Remove", { session.removePending(pending.id) }, Modifier.testTag("${prefix}remove-${pending.id}"), compact = true, kind = AmbButtonKind.Destructive)
                }
            }
        }
    }
}

/**
 * The Mac composer: the draft in a muted box with 18 dp corners and the round accent send button beside it.
 * Enter sends, Shift+Enter starts a new line. Its text is the durable draft of one conversation.
 */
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
    val colors = LocalAmbColors.current
    val canSend = enabled && draft.isNotBlank()
    Column(modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.border)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AmbTextField(
                value = draft,
                onValueChange = onChange,
                placeholder = label,
                enabled = enabled,
                singleLine = false,
                shape = RoundedCornerShape(18.dp),
                minHeight = 36.dp,
                modifier = Modifier.weight(1f).heightIn(max = 200.dp).testTag(tag)
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown && (event.key == Key.Enter || event.key == Key.NumPadEnter) && !event.isShiftPressed) {
                            if (canSend) onSend()
                            true
                        } else false
                    },
                focusRequester = focusRequester,
            )
            SendButton(canSend, onSend, sendTag)
        }
    }
}

/** Mac `arrow.up.circle.fill` at 30 pt: the accent when there is something to send, the border colour otherwise. */
@Composable
private fun SendButton(canSend: Boolean, onSend: () -> Unit, tag: String) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier.size(36.dp)
            .border(2.dp, if (focused) colors.focusRing else Color.Transparent, CircleShape)
            .clickable(interactionSource = interaction, indication = null, enabled = canSend, role = Role.Button, onClick = onSend)
            .semantics { contentDescription = "Send" }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(30.dp).background(if (canSend) colors.primaryText else colors.border, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(18.dp), tint = if (canSend) colors.background else colors.card)
        }
    }
}

/** "2026-12-17T06:01:00.000Z" → "Today", "Yesterday" or "17 Dec" in the computer's time zone; null if unreadable. */
internal fun displayDay(iso: String): String? = runCatching {
    val zone = java.time.ZoneId.systemDefault()
    val date = java.time.Instant.parse(iso).atZone(zone).toLocalDate()
    val today = java.time.LocalDate.now(zone)
    when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> java.time.format.DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy").format(date)
    }
}.getOrNull()

/** "2026-12-17T06:01:00.000Z" → "06:01" in the computer's time zone (the day is on the separator above). */
internal fun displayTime(iso: String): String = runCatching {
    val instant = java.time.Instant.parse(iso)
    java.time.format.DateTimeFormatter.ofPattern("HH:mm").withZone(java.time.ZoneId.systemDefault()).format(instant)
}.getOrDefault(iso)
