package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.ui.unit.sp
import androidx.compose.runtime.collectAsState
import androidx.compose.foundation.layout.heightIn
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import studio.otherstuff.ambulando.core.deck.DeckActivity
import studio.otherstuff.ambulando.linux.core.work.TableTime
import studio.otherstuff.ambulando.linux.core.work.TaskStatus
import studio.otherstuff.ambulando.linux.core.work.TaskTable
import studio.otherstuff.ambulando.linux.core.work.WorkController
import studio.otherstuff.ambulando.linux.core.session.ConversationSummaryView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Mac `MacUnifiedDeckView` for the workspace (Home): the greeting and date, the private Daily briefing card, then two
 * columns from 860 dp — Latest updates (the last five days of conversation activity, by day) and the supporting
 * column (Goals, Pinned, In progress) — or one column below that.
 *
 * Everything shown is real local data: Latest updates are the workspace's conversations from the local store. Linux
 * has no briefings, goals or pins yet, so those cards say so instead of showing placeholders. In progress lists the
 * workspace's local in-progress tasks.
 */
@Composable
fun DeckScreen(state: SessionState, session: LinuxSession, controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    // The clock for the greeting and the five-day window, refreshed every minute (Mac `TimelineView(.periodic)`).
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); now = System.currentTimeMillis() } }
    BoxWithConstraints(Modifier.fillMaxSize().background(colors.deckPage).testTag("deck")) {
        val wide = maxWidth >= 860.dp
        val contentWidth = minOf(1180.dp, (maxWidth - if (wide) 64.dp else 32.dp).coerceAtLeast(320.dp))
        val sideWidth = (contentWidth * 0.32f).coerceIn(250.dp, 350.dp)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = if (wide) 32.dp else 16.dp, vertical = 20.dp),
        ) {
            Column(Modifier.widthIn(max = 1180.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                GreetingHeader(state.viewerName, now, focus.content)
                state.notice?.let { Notice(state, session) }
                BriefingCard()
                if (wide) {
                    Row(horizontalArrangement = Arrangement.spacedBy(36.dp), verticalAlignment = Alignment.Top) {
                        ActivityColumn(state, session, controller, now, Modifier.width(contentWidth - sideWidth - 36.dp))
                        SupportingColumn(controller, Modifier.width(sideWidth))
                    }
                } else {
                    ActivityColumn(state, session, controller, now, Modifier.fillMaxWidth())
                    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(colors.deckDivider))
                    SupportingColumn(controller, Modifier.fillMaxWidth())
                }
            }
        }
    }
}

/** Mac `UnifiedGreetingHeader`: "Good morning, Ada" (title2 bold) and the date beside it. */
@Composable
private fun GreetingHeader(viewerName: String?, now: Long, focusRequester: FocusRequester) {
    val colors = LocalAmbColors.current
    val at = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault())
    val first = viewerName?.trim()?.split(Regex("\\s+"))?.firstOrNull()?.takeIf { it.isNotBlank() }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ScreenTitle(
            greeting(at.hour) + (first?.let { ", $it" } ?: ""), focusRequester,
            Modifier.testTag("screen-title"), size = AmbType.title2, weight = FontWeight.Bold,
        )
        Text(
            at.format(DateTimeFormatter.ofPattern("EEEE d MMMM")),
            Modifier.padding(bottom = 3.dp).testTag("home-date"), color = colors.mutedForeground, fontSize = AmbType.subheadline,
        )
    }
}

/**
 * Mac `UnifiedBriefingCard`: the private Daily briefing, readable only by you. Linux cannot read briefings yet, so the
 * card says that; it never shows sample content.
 */
@Composable
private fun BriefingCard() {
    val colors = LocalAmbColors.current
    val shape = RoundedCornerShape(AmbMetrics.radiusPanel)
    // Collapsing is local, as on the Mac; it survives navigation within the window.
    var collapsed by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().background(colors.deckBriefing, shape).border(1.dp, colors.deckDivider, shape).padding(horizontal = 18.dp, vertical = 14.dp).testTag("home-briefing"),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Mac: with no saved briefing the author avatar is the "R" monogram tile.
            Box(Modifier.size(22.dp).background(colors.monogram, RoundedCornerShape(5.dp)).testTag("home-briefing-monogram"), contentAlignment = Alignment.Center) {
                Text("R", color = colors.monogramForeground, fontSize = glyphSize(22.dp, 0.5f), fontWeight = FontWeight.Bold)
            }
            Text("Daily briefing", Modifier.semantics { heading() }, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold)
            Row(
                Modifier.background(colors.muted, RoundedCornerShape(50)).padding(horizontal = 6.dp, vertical = 2.dp)
                    .semantics(mergeDescendants = true) { contentDescription = "Only you can read it" },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Icon(Icons.Outlined.Lock, null, Modifier.size(9.dp), tint = colors.mutedForeground)
                Text("Only you", color = colors.mutedForeground, fontSize = AmbType.footnote, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.weight(1f))
            // Mac day navigation and refresh: Linux has no briefings to page through or fetch yet.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                UnavailableIconButton(Icons.Outlined.ChevronLeft, "Previous day", NotOnLinux.BRIEFING_DAYS, "home-briefing-previous", width = 24.dp, height = 24.dp, iconSize = 15.dp)
                Text("Today", color = colors.secondaryForeground.copy(alpha = DISABLED_ALPHA + 0.2f), fontSize = AmbType.caption, fontWeight = FontWeight.Medium)
                UnavailableIconButton(Icons.Outlined.ChevronRight, "Next day", NotOnLinux.BRIEFING_DAYS, "home-briefing-next", width = 24.dp, height = 24.dp, iconSize = 15.dp)
                UnavailableIconButton(Icons.Outlined.Refresh, "Refresh briefing", NotOnLinux.BRIEFING, "home-briefing-refresh", width = 24.dp, height = 24.dp, iconSize = 14.dp)
                AmbIconButton(
                    if (collapsed) Icons.Outlined.KeyboardArrowDown else Icons.Outlined.KeyboardArrowUp,
                    if (collapsed) "Expand briefing" else "Collapse briefing", { collapsed = !collapsed },
                    Modifier.testTag("home-briefing-collapse"), size = 24.dp, iconSize = 15.dp,
                )
            }
        }
        if (!collapsed) Text(
            "Your private briefing is not available in this Linux build yet. Read it in the Mac or Android app.",
            Modifier.testTag("home-briefing-unavailable"), color = colors.mutedForeground, fontSize = AmbType.subheadline,
        )
    }
}

/** Mac `DeckActivity.ScopeFilter`. */
private enum class DeckScope(val title: String) { All("All"), Unread("Unread"), Mine("Mine") }

/** Mac `DeckInbox.pageSize`: rows shown before "Show more". */
private const val PAGE_SIZE = 50

/** Mac activity column: the Latest updates bar, then the updates by day, each a row with a hairline under it. */
@Composable
private fun ActivityColumn(state: SessionState, session: LinuxSession, controller: AppController, now: Long, modifier: Modifier) {
    val colors = LocalAmbColors.current
    var scope by remember { mutableStateOf(DeckScope.All) }
    var history by remember { mutableStateOf(false) }
    var searchOpen by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var visible by remember { mutableIntStateOf(PAGE_SIZE) }
    val text = query.trim()
    val filtered = state.inbox.rows.filter { row ->
        (history || DeckActivity.withinWindow(row.latestAt, now)) &&
            when (scope) { DeckScope.All -> true; DeckScope.Unread -> row.unread; DeckScope.Mine -> row.mine } &&
            (text.isEmpty() || listOf(row.title, row.excerpt, row.channelLabel).any { it.contains(text, ignoreCase = true) })
    }
    Column(modifier.testTag("deck-activity"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        ActivityBar(history, { history = it }, scope, { scope = it }, searchOpen || query.isNotEmpty(), { searchOpen = !searchOpen }, { controller.openNewThread() })
        if (searchOpen || query.isNotEmpty()) {
            ChannelSearchField(query, { query = it }, "Filter workspace updates…", Modifier.fillMaxWidth(), tag = "deck-search")
        }
        state.resume?.let { resume ->
            Row(
                Modifier.fillMaxWidth().background(colors.accent, RoundedCornerShape(AmbMetrics.radiusControl + 2.dp)).padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    if (resume.threadId != null) "Resume your thread in #${resume.channelLabel}" else "Resume #${resume.channelLabel}",
                    Modifier.weight(1f), color = colors.accentForeground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold,
                )
                AmbButton("Resume", { session.resume(); controller.showChannel() }, Modifier.testTag("resume-conversation"), kind = AmbButtonKind.Primary, compact = true)
                AmbButton("Not now", { session.dismissResume() }, kind = AmbButtonKind.Ghost, compact = true)
            }
        }
        if (state.sync.problem != null) NoticeBox("Could not update: ${state.sync.problem}", NoticeTone.Warning, textTag = "deck-sync-problem")
        if (filtered.isEmpty()) {
            QuietState(
                message = when {
                    !state.inbox.loaded -> "Loading activity…"
                    text.isNotEmpty() -> "No matches for “$text”."
                    scope == DeckScope.Unread -> "You’re all caught up — nothing unread here."
                    scope == DeckScope.Mine -> "Nothing you are in here."
                    history -> "No activity here yet."
                    else -> "Quiet over the last ${DeckActivity.WINDOW_DAYS} days."
                },
                showAll = state.inbox.loaded && !history && text.isEmpty() && scope == DeckScope.All,
                onShowAll = { history = true },
                onShowAllScope = if (scope != DeckScope.All) ({ scope = DeckScope.All }) else null,
                onNewThread = { controller.openNewThread() },
                loaded = state.inbox.loaded,
            )
        } else {
            Column {
                var lastDay: String? = null
                filtered.take(visible).forEachIndexed { index, row ->
                    val day = daySection(row.latestAt, now)
                    if (day != lastDay) {
                        lastDay = day
                        Text(
                            day, Modifier.padding(top = if (index == 0) 6.dp else 16.dp, bottom = 6.dp).semantics { heading() }.testTag("deck-day-$day"),
                            color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium,
                        )
                    }
                    ActivityRow(row) { controller.openConversation(row.channelId, row.threadId) }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.deckDivider))
                }
            }
            if (filtered.size > visible) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    AccentTextButton(if (history) "Load older activity" else "Show more", { visible += PAGE_SIZE }, "deck-more")
                }
            }
        }
    }
}

/**
 * Mac `workspaceActivityBar`: "Latest updates" with its window, the filter chip (what is shown, and the window), the
 * All / Unread / Mine segments, the filter-search toggle and New thread. Narrow columns put the chip and segments on
 * a second line.
 */
@Composable
private fun ActivityBar(
    history: Boolean, onHistory: (Boolean) -> Unit,
    scope: DeckScope, onScope: (DeckScope) -> Unit,
    searchShown: Boolean, onToggleSearch: () -> Unit,
    onNewThread: () -> Unit,
) {
    val colors = LocalAmbColors.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val title = @Composable {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Latest updates", Modifier.semantics { heading() }.testTag("deck-latest"), color = colors.foreground, fontSize = AmbType.headline, fontWeight = FontWeight.SemiBold)
                Text(
                    if (history) "all activity" else "last ${DeckActivity.WINDOW_DAYS} days",
                    Modifier.padding(bottom = 1.dp).testTag("deck-window"), color = colors.mutedForeground, fontSize = AmbType.caption,
                )
            }
        }
        val trailing = @Composable {
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                AmbIconButton(Icons.Outlined.Search, "Filter updates", onToggleSearch, Modifier.testTag("deck-search-toggle"), size = 28.dp, iconSize = 15.dp,
                    tint = if (searchShown) colors.primaryText else colors.mutedForeground)
                AmbIconButton(Icons.Outlined.Add, "New thread", onNewThread, Modifier.testTag("deck-new"), size = 28.dp, iconSize = 16.dp, tint = colors.mutedForeground)
            }
        }
        if (maxWidth >= 560.dp) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                title()
                Spacer(Modifier.weight(1f))
                FilterChip(history, onHistory)
                Segments(DeckScope.entries, scope, { it.title }, onScope, tagPrefix = "deck-scope-")
                trailing()
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) { title(); Spacer(Modifier.weight(1f)); trailing() }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(history, onHistory)
                    Spacer(Modifier.weight(1f))
                    Segments(DeckScope.entries, scope, { it.title }, onScope, tagPrefix = "deck-scope-")
                }
            }
        }
    }
}

/**
 * Mac `filterDropdownButton`: what the Deck shows and over what time. Linux's Deck has conversations only (tasks,
 * docs and files are not on Linux yet), so the chip says "Chats"; its menu switches between the last five days and
 * all activity.
 */
@Composable
private fun FilterChip(history: Boolean, onHistory: (Boolean) -> Unit) {
    val colors = LocalAmbColors.current
    var open by remember { mutableStateOf(false) }
    val window = if (history) "All" else "${DeckActivity.WINDOW_DAYS} days"
    Box {
        ChannelControl("Showing chats, $window. Change", { open = true }, tag = "deck-filter") {
            Text("Chats", color = colors.foreground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium)
            Text("· $window", color = colors.mutedForeground, fontSize = AmbType.caption)
            Icon(Icons.Outlined.KeyboardArrowDown, null, Modifier.size(12.dp), tint = colors.mutedForeground)
        }
        DropdownMenu(
            expanded = open, onDismissRequest = { open = false },
            containerColor = colors.raised, shape = RoundedCornerShape(AmbMetrics.radiusPanel),
            border = BorderStroke(1.dp, colors.borderStrong),
        ) {
            MenuRow("Last ${DeckActivity.WINDOW_DAYS} days", if (!history) Icons.Outlined.Check else null, "deck-filter-window") { open = false; onHistory(false) }
            MenuRow("All activity", if (history) Icons.Outlined.Check else null, "deck-filter-all") { open = false; onHistory(true) }
            Text(
                "Tasks, docs and files are not in the Linux Deck yet.",
                Modifier.padding(horizontal = 12.dp, vertical = 6.dp).widthIn(max = 240.dp),
                color = colors.mutedForeground, fontSize = AmbType.caption,
            )
        }
    }
}

/** Mac `quietEmptyState`. */
@Composable
private fun QuietState(message: String, showAll: Boolean, onShowAll: () -> Unit, onShowAllScope: (() -> Unit)?, onNewThread: () -> Unit, loaded: Boolean) {
    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(message, Modifier.testTag("deck-empty"), color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.subheadline)
        if (loaded) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (showAll) AccentTextButton("Show all activity", onShowAll, "deck-empty-show-all", filled = true)
                onShowAllScope?.let { AccentTextButton("Show All", it, "deck-empty-show-every") }
                AccentTextButton("Start a new thread", onNewThread, "deck-empty-new-thread")
            }
        }
    }
}

/**
 * Mac `UnifiedActivityRow` for a conversation: the unread dot and speech-bubble glyph, the title (semibold when
 * unread) with its time, the latest message, and "# channel · N replies" (or "Channel post").
 */
@Composable
private fun ActivityRow(row: ConversationSummaryView, onOpen: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusControl + 2.dp)
    val channel = if (row.directMessage) row.channelLabel else "# ${row.channelLabel}"
    val kind = when {
        row.replyCount > 0 -> if (row.replyCount == 1) "1 reply" else "${row.replyCount} replies"
        row.threadId == null -> "Channel post"
        else -> "Thread"
    }
    Row(
        Modifier.fillMaxWidth()
            .background(if (hovered) colors.hoverFill else Color.Transparent, shape)
            .focusOutline(focused, shape)
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onOpen)
            .semantics(mergeDescendants = true) {
                contentDescription = row.title + (if (row.unread) ", unread" else "") + ", $channel, $kind, " + messageTime(row.latestAt)
            }
            .testTag("deck-row-${row.id}")
            .padding(horizontal = 10.dp, vertical = 11.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(6.dp).background(if (row.unread) colors.primary else Color.Transparent, CircleShape))
            Icon(Icons.Outlined.ChatBubbleOutline, null, Modifier.size(15.dp), tint = colors.mutedForeground)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    row.title, Modifier.weight(1f), color = colors.foreground, fontSize = AmbType.subheadline,
                    fontWeight = if (row.unread) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                Text(messageTime(row.latestAt), color = colors.mutedForeground, fontSize = AmbType.caption, maxLines = 1)
            }
            // A conversation of one message has the same title and latest message: show it once.
            if (row.excerpt.isNotBlank() && row.excerpt.trim() != row.title.trim()) {
                Text(highlighted(row.excerpt, colors.foreground), color = colors.secondaryForeground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("$channel · $kind", color = colors.mutedForeground, fontSize = AmbType.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Mac supporting column: Goals, Pinned and In progress. Linux does not read goals or pins yet, and those cards say so
 * rather than showing counts or sample items. In progress is Mac `UnifiedInProgressSection`: the workspace's
 * in-progress tasks from the local store (at most five, newest first), the total, and View all to open Tasks.
 */
@Composable
private fun SupportingColumn(controller: AppController, modifier: Modifier) {
    Column(modifier.testTag("deck-supporting"), verticalArrangement = Arrangement.spacedBy(26.dp)) {
        SupportingSection("Goals", "Goals are not in this Linux build yet. Set and follow them in the Mac or Android app.", "deck-goals")
        SupportingSection("Pinned", "Pins are not in this Linux build yet.", "deck-pinned")
        val work = controller.work
        if (work == null) SupportingSection("In progress", "Tasks are not in this Linux build yet.", "deck-in-progress")
        else InProgressSection(work, controller)
    }
}

@Composable
private fun InProgressSection(work: WorkController, controller: AppController) {
    val colors = LocalAmbColors.current
    val state by work.state.collectAsState()
    val visible = TaskTable.inProgress(state.snapshot)
    Column(Modifier.testTag("deck-in-progress"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("In progress", Modifier.semantics { heading() }, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold)
            Text("${TaskTable.inProgressCount(state.snapshot)}", Modifier.testTag("deck-in-progress-count"), color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            ViewAllLink("View all", "deck-in-progress-view-all") { controller.dispatch(ShellCommand.Open(Route.Section(AppSection.Tasks))) }
        }
        if (visible.isEmpty()) {
            Text(
                if (state.loaded) "No tasks currently in progress." else "Reading tasks…",
                Modifier.padding(vertical = 4.dp).testTag("deck-in-progress-empty"), color = colors.mutedForeground, fontSize = AmbType.caption,
            )
        } else {
            Column {
                visible.forEach { task ->
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 30.dp).padding(vertical = 5.dp).testTag("deck-in-progress-row"),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val name = task.assigneeName
                        if (name != null) InitialsAvatar(name, 18.dp) else Box(Modifier.size(18.dp), contentAlignment = Alignment.Center) { TaskStatusRing(TaskStatus.InProgress, 13.dp) }
                        Text(task.title, Modifier.weight(1f), color = colors.foreground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val first = name?.split(' ')?.firstOrNull()?.takeIf { it.isNotBlank() }
                        Text(
                            listOfNotNull(first, TableTime.label(task.updatedAt).takeIf { it.isNotEmpty() }).joinToString(" · "),
                            color = colors.mutedForeground, fontSize = AmbType.caption, maxLines = 1,
                        )
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(colors.deckDivider))
                }
            }
        }
    }
}

@Composable
private fun SupportingSection(title: String, note: String, tag: String) {
    val colors = LocalAmbColors.current
    Column(Modifier.testTag(tag), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, Modifier.semantics { heading() }, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold)
        Text(note, Modifier.padding(vertical = 4.dp), color = colors.mutedForeground, fontSize = AmbType.caption)
        Box(Modifier.fillMaxWidth().height(1.dp).background(colors.deckDivider))
    }
}

/**
 * Mac `DeckActivity.daySection`: "Today", "Yesterday", the weekday within the week, otherwise "23 Oct" (with the year
 * when it differs); "Earlier" when the time cannot be read.
 */
internal fun daySection(iso: String, now: Long, zone: ZoneId = ZoneId.systemDefault(), locale: Locale = Locale.getDefault()): String {
    val date = runCatching { Instant.parse(iso).atZone(zone).toLocalDate() }.getOrNull() ?: return "Earlier"
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return when (val days = ChronoUnit.DAYS.between(date, today)) {
        0L -> "Today"
        1L -> "Yesterday"
        in 2L..6L -> date.dayOfWeek.getDisplayName(TextStyle.FULL, locale)
        else -> DateTimeFormatter.ofPattern(if (date.year == today.year) "d MMM" else "d MMM yyyy", locale).format(date)
    }
}
