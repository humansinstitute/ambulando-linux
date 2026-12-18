package studio.otherstuff.ambulando.linux.desktop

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
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material.icons.outlined.AlternateEmail
import androidx.compose.material.icons.outlined.AttachFile
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.session.ConversationView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.MessageView
import studio.otherstuff.ambulando.linux.core.session.PendingState
import studio.otherstuff.ambulando.linux.core.session.PendingView
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

/**
 * The channel in front (Mac channel view, reached from the sidebar): its posts, unsent messages and the composer.
 * Everything shown comes from the local store; opening a channel shows what is cached at once while its catch-up
 * runs. A post's replies open in the thread modal. The breadcrumb above names the channel, so there is no second
 * title band. A thread opened in a tab of its own (Linux) gets a slim row with the way back to its channel.
 */
@Composable
fun ChatScreen(
    state: SessionState,
    session: LinuxSession,
    controller: AppController,
    focus: FocusRegions,
    modifier: Modifier = Modifier,
) {
    val colors = LocalAmbColors.current
    val chat = state.chat ?: return
    Column(modifier.fillMaxSize().background(colors.background)) {
        val status = when {
            state.conversation.fetchProblem != null -> "Could not update: ${state.conversation.fetchProblem}"
            state.conversation.fetching -> "Updating…"
            else -> null
        }
        val shell by controller.state.collectAsState()
        // A thread open for this channel but hidden (Ctrl+Backslash): offer to show it again.
        val hiddenThread = state.panel != null && shell.preferences.panelCollapsed
        if (chat.threadId != null || status != null || hiddenThread) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 36.dp).padding(horizontal = 16.dp, vertical = 4.dp),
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
                Spacer(Modifier.weight(1f))
                status?.let { Text(it, color = colors.mutedForeground, fontSize = AmbType.caption, maxLines = 1, modifier = Modifier.testTag("chat-status")) }
                if (hiddenThread) {
                    AmbButton("Show thread", { controller.dispatch(studio.otherstuff.ambulando.linux.core.ShellCommand.TogglePanel) }, Modifier.testTag("show-thread-panel"), compact = true, description = "Show thread (Ctrl+Backslash)")
                }
            }
        }
        state.notice?.let { Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) { Notice(state, session) } }
        // The heading F6 lands on, for keyboard and screen-reader users; the breadcrumb is its visible title.
        HiddenHeading(if (chat.threadId == null) "# ${chat.channelLabel}" else (chat.threadTitle?.takeIf { it.isNotBlank() } ?: "Thread"), focus.content)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            MessageList(
                conversation = state.conversation,
                conversationKey = chat,
                inThread = chat.threadId != null,
                session = session,
                onOpenThread = { controller.openConversation(chat.channelId, it) },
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

/**
 * A conversation's messages, oldest first, with day separators. [separated] is the Mac thread view: hairlines
 * between messages and the accent "N replies" label after the opening post.
 */
@Composable
internal fun MessageList(
    conversation: ConversationView,
    conversationKey: Any?,
    inThread: Boolean,
    session: LinuxSession,
    onOpenThread: (String) -> Unit,
    tag: String,
    separated: Boolean = false,
) {
    val colors = LocalAmbColors.current
    val listState = rememberLazyListState()
    val total = conversation.messages.size + conversation.pending.size
    LaunchedEffect(conversationKey, total) { if (total > 0) listState.scrollToItem(total + 1) }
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
        conversation.messages.forEachIndexed { index, message ->
            val day = displayDay(message.createdAt)
            if (day != null && day != lastDay) {
                item(key = "day-$day-${message.id}") { DaySeparator(day) }
            } else if (separated && index > 0) {
                item(key = "line-${message.id}") { HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = colors.border) }
            }
            lastDay = day ?: lastDay
            item(key = message.id) { MessageRow(message, inThread, onOpenThread, tag) }
            if (separated && index == 0 && conversation.messages.size > 1) {
                val replies = conversation.messages.size - 1
                item(key = "replies-${message.id}") { RepliesRule(if (replies == 1) "1 reply" else "$replies replies") }
            }
        }
        items(conversation.pending, key = { "pending-" + it.id }) { pending -> PendingRow(pending, session, tag) }
    }
}

/**
 * The channel view's heading for keyboard and screen-reader users. It takes no space and draws nothing (the location
 * bar shows the same name) until it has keyboard focus, when it shows its name with the focus ring.
 */
@Composable
private fun HiddenHeading(text: String, focusRequester: FocusRequester) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    Box(
        Modifier.fillMaxWidth().focusRequester(focusRequester).focusable(interactionSource = interaction)
            .semantics { heading(); this.text = AnnotatedString(text) }
            .testTag("screen-title"),
    ) {
        if (focused && LocalFocusVisible.current) {
            Text(
                text, Modifier.padding(horizontal = 16.dp, vertical = 4.dp).focusOutline(true).padding(horizontal = 4.dp),
                color = colors.foreground, fontSize = AmbType.headline, fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/** Mac chat day separator: a hairline either side of a muted date ("Fri, 23 Oct"). */
@Composable
private fun DaySeparator(label: String) {
    val colors = LocalAmbColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        HorizontalDivider(Modifier.weight(1f), color = colors.border)
        Text(label, color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.SemiBold)
        HorizontalDivider(Modifier.weight(1f), color = colors.border)
    }
}

/** Mac thread view: the accent reply count after the opening post, with a hairline to the edge. */
@Composable
private fun RepliesRule(label: String) {
    val colors = LocalAmbColors.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(label, color = colors.primaryText, fontSize = AmbType.caption, fontWeight = FontWeight.SemiBold)
        HorizontalDivider(Modifier.weight(1f), color = colors.border)
    }
}

/**
 * Mac `MessageRow`: everyone else's messages are a flat row with a 34 dp round avatar, the sender in semibold and a
 * muted time; your own sit on the right in a soft accent bubble. At the trailing edge, the green dot says NStack has
 * the message, and `…` holds what Linux can do with it (copy its text).
 */
@Composable
private fun MessageRow(message: MessageView, inThread: Boolean, onOpenThread: (String) -> Unit, listTag: String) {
    val colors = LocalAmbColors.current
    // The main list keeps its original tags; the modal's are prefixed so both can be in the tree together.
    val prefix = if (listTag == "message-list") "" else "$listTag-"
    Row(
        Modifier.fillMaxWidth().padding(start = 24.dp, end = 16.dp, top = 12.dp, bottom = 12.dp).testTag("${prefix}message-${message.id}"),
        verticalAlignment = Alignment.Top,
    ) {
        if (message.mine) Spacer(Modifier.weight(1f).widthIn(min = 40.dp))
        if (!message.mine) {
            PersonMonogram(message.sender, 34.dp)
            Spacer(Modifier.width(10.dp))
        }
        Column(
            Modifier.let {
                if (message.mine) it.widthIn(max = 560.dp).background(colors.accent, RoundedCornerShape(12.dp)).padding(horizontal = 14.dp, vertical = 10.dp)
                else it.weight(1f)
            },
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(message.sender, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(messageTime(message.createdAt), color = colors.mutedForeground, fontSize = AmbType.caption, modifier = Modifier.testTag("${prefix}time-${message.id}"))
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
                        .focusOutline(focused)
                        .clickable(interactionSource = interaction, indication = null, role = Role.Button) { onOpenThread(thread) }
                        .semantics { contentDescription = "Open thread, $label" }
                        .testTag("${prefix}open-thread-${message.id}")
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(12.dp), tint = colors.primaryText)
                    Text(label, color = colors.primaryText, fontSize = AmbType.callout, fontWeight = FontWeight.Medium)
                }
            }
            UnavailableReactions(message.id, prefix)
        }
        if (message.mine) {
            Spacer(Modifier.width(10.dp))
            PersonMonogram(message.sender, 34.dp)
        }
        Row(Modifier.padding(start = 10.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            DeliveredDot(Modifier.semantics { contentDescription = "Delivered" })
            MessageMenu(message, prefix)
        }
    }
}

/**
 * Mac `ReactionBar` with no reactions yet: the quick thumbs-up and the add-reaction buttons, 32 dp bordered squares.
 * Linux does not sync or send reactions yet, so both are shown disabled with the reason.
 */
@Composable
private fun UnavailableReactions(messageId: String, prefix: String) {
    val colors = LocalAmbColors.current
    val shape = RoundedCornerShape(AmbMetrics.radiusControl)
    Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(
            Triple(Icons.Outlined.ThumbUp, "React with thumbs up", "${prefix}reaction-quick-$messageId"),
            Triple(Icons.Outlined.Add, "Add reaction", "${prefix}reaction-add-$messageId"),
        ).forEach { (icon, label, tag) ->
            UnavailableControl(label, NotOnLinux.REACTIONS, tag) {
                Box(
                    Modifier.size(32.dp).background(colors.card, shape).border(1.dp, colors.border, shape),
                    contentAlignment = Alignment.Center,
                ) { Icon(icon, null, Modifier.size(13.dp), tint = colors.mutedForeground.copy(alpha = DISABLED_ALPHA)) }
            }
        }
    }
}

/** The message's `…` menu: the actions Linux supports for a message (copy its text). */
@Composable
private fun MessageMenu(message: MessageView, prefix: String) {
    var open by remember { mutableStateOf(false) }
    val colors = LocalAmbColors.current
    Box {
        AmbIconButton(Icons.Outlined.MoreHoriz, "Message actions", { open = true }, Modifier.testTag("${prefix}message-menu-${message.id}"), size = 24.dp, iconSize = 15.dp)
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = colors.raised, shape = RoundedCornerShape(AmbMetrics.radiusPanel),
            border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderStrong),
        ) {
            MenuRow("Copy text", Icons.Outlined.ContentCopy, "${prefix}copy-${message.id}") { open = false; copyText(message.body) }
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
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 62.dp, top = 8.dp, bottom = 8.dp), horizontalArrangement = Arrangement.End) {
        Column(
            Modifier.widthIn(max = 560.dp)
                .background(colors.accent.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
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
 * The Mac composer: one row on the card surface, the draft in a muted field with 18 dp corners and no border, and
 * the round send arrow (accent when there is something to send, the border colour otherwise). The Mac's tool glyphs
 * (routines, photos, voice, files, mention) sit before the field in their Mac order, disabled with the reason, because
 * Linux does not support them yet. Enter sends, Shift+Enter starts a new line. Its text is the durable draft of one
 * conversation.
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
    Column(modifier.fillMaxWidth().background(colors.card)) {
        HorizontalDivider(color = colors.border)
        Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ComposerTools(tag)
            AmbTextField(
                value = draft,
                onValueChange = onChange,
                placeholder = label,
                enabled = enabled,
                singleLine = false,
                shape = RoundedCornerShape(18.dp),
                minHeight = 32.dp,
                horizontalPadding = 12.dp,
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

/** Mac `composerTools`, 34 × 32 each with no gap: Routines, Photos, Voice, Files and Mention, all unavailable on Linux. */
@Composable
private fun ComposerTools(tag: String) {
    Row(Modifier.testTag("$tag-tools")) {
        UnavailableIconButton(Icons.Outlined.Repeat, "Review Routine proposals", NotOnLinux.ROUTINES, "$tag-routines")
        UnavailableIconButton(Icons.Outlined.Image, "Attach photos", NotOnLinux.PHOTOS, "$tag-photo")
        UnavailableIconButton(Icons.Outlined.Mic, "Record voice", NotOnLinux.VOICE, "$tag-voice")
        UnavailableIconButton(Icons.Outlined.AttachFile, "Attach files", NotOnLinux.FILES, "$tag-files")
        UnavailableIconButton(Icons.Outlined.AlternateEmail, "Mention someone", NotOnLinux.MENTION, "$tag-mention")
    }
}

/** Mac `arrow.up.circle.fill` at 30 pt: the accent when there is something to send, the border colour otherwise. */
@Composable
private fun SendButton(canSend: Boolean, onSend: () -> Unit, tag: String) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    Box(
        Modifier.size(32.dp)
            .focusOutline(focused, CircleShape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, enabled = canSend, role = Role.Button, onClick = onSend)
            .semantics { contentDescription = "Send" }
            .testTag(tag),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.size(30.dp).background(if (canSend) (if (hovered) colors.primary else colors.primaryText) else colors.border, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Outlined.ArrowUpward, null, Modifier.size(17.dp), tint = if (canSend) colors.background else colors.card)
        }
    }
}

/** "2026-12-17T06:01:00.000Z" → "Today", "Yesterday" or "Thu, 17 Dec" in the computer's time zone; null if unreadable. */
internal fun displayDay(iso: String, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String? = runCatching {
    val date = Instant.parse(iso).atZone(zone).toLocalDate()
    when (date) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> DateTimeFormatter.ofPattern(if (date.year == today.year) "EEE, d MMM" else "EEE, d MMM yyyy").format(date)
    }
}.getOrNull()

/**
 * Mac `ChatTime.label`: the time alone today ("4:39 pm"), otherwise the day with it ("23 Oct at 4:39 pm"), in the
 * computer's time zone and locale.
 */
internal fun messageTime(iso: String, zone: ZoneId = ZoneId.systemDefault(), today: LocalDate = LocalDate.now(zone)): String = runCatching {
    val at = Instant.parse(iso).atZone(zone)
    val time = DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(at)
    if (at.toLocalDate() == today) time
    else DateTimeFormatter.ofPattern(if (at.year == today.year) "d MMM" else "d MMM yyyy").format(at) + " at " + time
}.getOrDefault(iso)

/** "2026-12-17T06:01:00.000Z" → "06:01"-style short time in the computer's time zone and locale. */
internal fun displayTime(iso: String): String = runCatching {
    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).withZone(ZoneId.systemDefault()).format(Instant.parse(iso))
}.getOrDefault(iso)
