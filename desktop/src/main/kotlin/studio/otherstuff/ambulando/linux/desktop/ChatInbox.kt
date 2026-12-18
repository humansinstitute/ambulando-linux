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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloseFullscreen
import androidx.compose.material.icons.outlined.OpenInFull
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Tag
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.session.ConversationSummaryView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState

/** Mac `ConversationFilter`: every conversation, the unread ones, or the ones you are in. */
internal enum class InboxFilter(val title: String) {
    All("All"), Unread("Unread"), Mine("Mine");

    fun keeps(row: ConversationSummaryView): Boolean = when (this) {
        All -> true
        Unread -> row.unread
        Mine -> row.mine
    }
}

/**
 * Mac `ConversationInbox`, the root of Chat: the toolbar (Search chats, All / Unread / Mine, New thread) over one card
 * per conversation of the workspace in front, newest first, read from the local store. A card opens its thread as
 * the thread modal; a channel post that has not started a thread opens its channel. Search covers downloaded history
 * only (Mac: "No matches in downloaded history").
 */
@Composable
fun ConversationInbox(state: SessionState, session: LinuxSession, controller: AppController, focus: FocusRegions, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(InboxFilter.All) }
    val searching = query.isNotBlank()
    // A short pause between keystrokes before the local full-text search runs; leaving Chat ends the search.
    LaunchedEffect(query) {
        if (query.isNotBlank()) delay(SEARCH_PAUSE_MILLIS)
        session.searchConversations(query)
    }
    val currentSession by rememberUpdatedState(session)
    DisposableEffect(Unit) { onDispose { currentSession.searchConversations("") } }
    val search = state.inboxSearch?.takeIf { searching && it.query == query.trim() }
    val loaded = if (searching) search?.loaded == true else state.inbox.loaded
    val rows = (if (searching) search?.rows.orEmpty() else state.inbox.rows).filter(filter::keeps)
    Column(modifier.fillMaxSize().background(colors.background)) {
        // Mac `ListHeaderBar` with `MacChannelToolbar`.
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("chat-inbox-toolbar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Mac `MacChannelToolbar`: the search on the left (at most 260 pt), the filter and the action on the right.
            Box(Modifier.weight(1f)) {
                ChannelSearchField(query, { query = it }, "Search chats", Modifier.widthIn(max = 260.dp).fillMaxWidth(), tag = "chat-inbox-search", focusRequester = focus.content)
            }
            Segments(InboxFilter.entries, filter, { it.title }, { filter = it }, tagPrefix = "chat-inbox-filter-")
            ActionLabelButton("New thread", { controller.openNewThread() }, tag = "chat-inbox-new")
        }
        state.notice?.let { Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) { Notice(state, session) } }
        search?.problem?.let { NoticeBox("Search: $it", NoticeTone.Warning, Modifier.padding(horizontal = 16.dp, vertical = 4.dp), textTag = "chat-inbox-search-problem") }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                Modifier.widthIn(max = 1100.dp).fillMaxSize().testTag("chat-inbox"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(rows, key = { it.channelId + "/" + it.id }) { row ->
                    ConversationCard(row) { controller.openConversation(row.channelId, row.threadId) }
                }
                if (!loaded) {
                    item(key = "loading") { InboxNote(if (searching) "Searching downloaded history…" else "Loading conversations…", "chat-inbox-loading") }
                } else if (rows.isEmpty()) {
                    item(key = "empty") { InboxNote(if (searching) "No matches in downloaded history." else "No conversations in this view.", "chat-inbox-empty") }
                }
            }
        }
        if (state.sync.active || state.sync.problem != null) {
            Text(
                state.sync.problem?.let { "Could not update: $it" } ?: "Updating…",
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).testTag("chat-inbox-sync"),
                color = colors.mutedForeground, fontSize = AmbType.caption,
            )
        }
    }
}

private const val SEARCH_PAUSE_MILLIS = 200L

@Composable
private fun InboxNote(text: String, tag: String) {
    Text(text, Modifier.fillMaxWidth().padding(32.dp).testTag(tag), color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.body)
}

/**
 * One Mac conversation card: unread dot, title (bold when unread), the "Unread" capsule and the date; then the channel,
 * up to four participants, the reply count and the latest message. Unread cards have the accent border and tint.
 */
@Composable
private fun ConversationCard(row: ConversationSummaryView, onOpen: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusPanel)
    val replies = if (row.replyCount == 1) "1 reply" else "${row.replyCount} replies"
    val excerpt = remember(row.excerpt) { highlighted(row.excerpt, colors.foreground) }
    val description = buildString {
        append(row.title)
        if (row.unread) append(", unread")
        append(", in ").append(if (row.directMessage) row.channelLabel else "#${row.channelLabel}")
        append(", ").append(replies)
        if (row.participants.isNotEmpty()) append(", with ").append(row.participants.joinToString())
    }
    Column(
        Modifier.fillMaxWidth()
            .background(colors.card, shape)
            .background(if (row.unread) colors.primary.copy(alpha = 0.06f) else if (hovered) colors.hoverFill else Color.Transparent, shape)
            .border(if (row.unread) 1.5.dp else 0.8.dp, if (row.unread) colors.primary.copy(alpha = 0.8f) else colors.border, shape)
            .focusOutline(focused, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) { contentDescription = description }
            .testTag("conversation-${row.id}")
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (row.unread) Box(Modifier.size(9.dp).background(colors.primary, CircleShape))
            Text(
                row.title, Modifier.weight(1f), color = colors.foreground, fontSize = AmbType.body,
                fontWeight = if (row.unread) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            if (row.unread) {
                Text(
                    "Unread",
                    Modifier.background(colors.primary.copy(alpha = 0.14f), RoundedCornerShape(50)).padding(horizontal = 7.dp, vertical = 2.dp),
                    color = colors.primaryText, fontSize = AmbType.footnote, fontWeight = FontWeight.SemiBold,
                )
            }
            Text(row.latestAt.take(10), color = colors.mutedForeground, fontSize = AmbType.caption, modifier = Modifier.testTag("conversation-${row.id}-date"))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(row.channelLabel, color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium, maxLines = 1)
            row.participants.take(4).forEach { SquareMonogram(it, 20.dp) }
            Text(replies, color = colors.mutedForeground, fontSize = AmbType.caption, maxLines = 1)
            Text(excerpt, Modifier.weight(1f), color = colors.mutedForeground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Full-text search marks its hits with ⟦ and ⟧ (Android core / Mac `highlighted`): shown bold on a soft yellow. */
internal fun highlighted(text: String, hitColor: Color): AnnotatedString = buildAnnotatedString {
    var hit = false
    val buffer = StringBuilder()
    fun flush() {
        if (buffer.isEmpty()) return
        if (hit) withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = hitColor, background = Color(0xFFFFD60A).copy(alpha = 0.25f))) { append(buffer.toString()) }
        else append(buffer.toString())
        buffer.clear()
    }
    for (c in text) {
        when (c) {
            '⟦' -> { flush(); hit = true }
            '⟧' -> { flush(); hit = false }
            else -> buffer.append(c)
        }
    }
    flush()
}

/**
 * Mac `DeckThreadComposer` in a `ModalCard`: "New thread", a channel chooser, then the composer for the first message.
 * The message is the chosen channel's draft until it is sent; sending posts it to the channel (through the outbox, so
 * it is kept on this computer until NStack has it) and shows the channel with the new post.
 */
@Composable
fun NewThreadModal(state: SessionState, session: LinuxSession, controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    val shell by controller.state.collectAsState()
    val chatAtRoot by controller.chatAtRoot.collectAsState()
    val channels = state.navigation.groups.flatMap { group -> group.channels.map { group to it } }
    // Mac: the channel of the context it opens from, or the only eligible one; otherwise the member chooses.
    val inChannel = shell.route == Route.Section(AppSection.Chat) && !chatAtRoot && state.chat?.threadId == null
    var chosen by remember {
        mutableStateOf(
            state.chat?.channelId?.takeIf { inChannel } ?: channels.singleOrNull()?.second?.id
        )
    }
    var choosing by remember { mutableStateOf(chosen == null) }
    var expanded by remember { mutableStateOf(false) }
    val first = remember { FocusRequester() }
    val last = remember { FocusRequester() }
    val chooser = remember { FocusRequester() }
    // The chosen channel comes to the front so the composer writes its durable draft.
    LaunchedEffect(chosen) {
        val id = chosen ?: return@LaunchedEffect
        val front = state.chat
        if (front?.channelId != id || front.threadId != null) session.openChannel(id)
    }
    LaunchedEffect(choosing) { runCatching { (if (choosing) chooser else last).requestFocus() } }
    val front = state.chat
    val ready = chosen != null && !choosing && front != null && front.channelId == chosen && front.threadId == null
    val label = chosen?.let { state.navigation.channel(it)?.label }
    ModalCard(expanded, { controller.closeNewThread() }, "new-thread", "New thread", first = first) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 52.dp).background(colors.card).padding(start = 18.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(Icons.Outlined.Edit, null, Modifier.size(16.dp), tint = colors.mutedForeground)
            ScreenTitle("New thread", first, Modifier.weight(1f).testTag("new-thread-title"), size = AmbType.headline)
            AmbIconButton(
                if (expanded) Icons.Outlined.CloseFullscreen else Icons.Outlined.OpenInFull,
                if (expanded) "Restore size" else "Expand to the window", { expanded = !expanded },
                Modifier.testTag("new-thread-expand"), size = 44.dp, iconSize = 16.dp,
            )
            AmbIconButton(Icons.Outlined.Close, "Cancel (Escape)", { controller.closeNewThread() }, Modifier.testTag("new-thread-cancel"), size = 44.dp, iconSize = 17.dp, tint = colors.foreground)
        }
        HorizontalDivider(color = colors.border)
        Column(Modifier.weight(1f).fillMaxWidth().background(colors.background).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            // Mac: a bordered "Choose channel" button with the up-down chevrons, showing the chosen channel.
            AmbButton(
                label?.let { "#$it" } ?: "Choose channel", { choosing = true },
                Modifier.focusRequester(chooser).testTag("new-thread-channel"),
                kind = AmbButtonKind.Secondary, large = true, icon = Icons.Outlined.UnfoldMore,
                description = "Channel: " + (label?.let { "#$it" } ?: "none chosen"),
            )
            if (choosing || chosen == null) {
                Text(
                    if (channels.isEmpty()) "No channels in this workspace." else "Choose a channel here to start your thread.",
                    color = colors.foreground, fontSize = AmbType.body,
                )
                // Mac: a plain list of channel buttons separated by hairlines.
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).testTag("new-thread-channels")) {
                    channels.forEachIndexed { i, (group, channel) ->
                        if (i > 0) HorizontalDivider(color = colors.border)
                        Box(Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 3.dp)) {
                            AmbButton(
                                (if (group.directMessages) "" else "#") + channel.label, { chosen = channel.id; choosing = false },
                                Modifier.testTag("new-thread-option-${channel.id}"), compact = true,
                                description = (if (group.directMessages) "" else "#") + channel.label + " in " + group.name,
                            )
                        }
                    }
                }
            } else {
                Spacer(Modifier.weight(1f))
            }
        }
        // The message field and Send appear once a channel is chosen (Mac).
        if (ready) Composer(
            draft = state.draft,
            label = label?.let { "Start a new thread in #$it…" } ?: "Start a new thread…",
            enabled = state.unlocked,
            onChange = { session.updateDraft(it, state.chat) },
            onSend = {
                val target = state.chat
                if (target != null) {
                    session.send(target)
                    controller.closeNewThread()
                    controller.openChannel(target.channelId)
                }
            },
            tag = "new-thread-composer",
            sendTag = "new-thread-send",
            focusRequester = last,
        )
    }
}
