package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/*
 * The Mac pages Linux cannot fill yet (`PersonalInboxView`, `GoalsOverview`, `MacRoutines`, `ToolboxView`). Each keeps
 * the Mac header, controls and placement, and in place of the content says plainly that it is not on Linux yet. No
 * sample rows are shown, and every Mac control that would act is disabled with its reason.
 */

/** A centred Mac `ContentUnavailableView`: glyph, headline and a footnote, with an optional plain status tag. */
@Composable
private fun Unavailable(icon: ImageVector, title: String, detail: String, tag: String, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    Column(
        modifier.fillMaxWidth().padding(24.dp).testTag(tag),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(icon, null, Modifier.size(32.dp), tint = colors.mutedForeground)
        Text(title, color = colors.foreground, fontSize = AmbType.headline, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
        Text(detail, Modifier.widthIn(max = 460.dp), color = colors.mutedForeground, fontSize = AmbType.footnote, textAlign = TextAlign.Center)
        Text(
            "Not available on Linux yet",
            Modifier.background(colors.muted, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp).testTag("section-status"),
            color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium,
        )
    }
}

/** Mac `PersonalInboxView` status strip: a muted rounded band of small text (no icon), as above the Mac tray. */
@Composable
private fun NoticeStrip(text: String, tag: String, modifier: Modifier = Modifier) {
    val colors = LocalAmbColors.current
    Text(
        text,
        modifier.fillMaxWidth().background(colors.muted, RoundedCornerShape(AmbMetrics.radiusControl + 2.dp)).padding(horizontal = 10.dp, vertical = 9.dp).testTag(tag),
        color = colors.secondaryForeground, fontSize = AmbType.subheadline,
    )
}

/** A page title that takes the content focus (F6), in the Mac size and weight for the page. */
@Composable
private fun PageTitle(text: String, focus: FocusRegions, size: TextUnit, weight: FontWeight) {
    ScreenTitle(text, focus.content, Modifier.testTag("screen-title"), size = size, weight = weight)
}

/** A text-only Mac tab button ("Active (0)", "Processed"), disabled: the Inbox has nothing to switch on Linux. */
@Composable
private fun DisabledTab(title: String, selected: Boolean, reason: String, tag: String) {
    val colors = LocalAmbColors.current
    UnavailableControl(title, reason, tag) {
        Text(
            title,
            Modifier.background(if (selected) colors.selectedFill else colors.muted, RoundedCornerShape(AmbMetrics.radiusControl))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            color = (if (selected) colors.foreground else colors.mutedForeground).copy(alpha = if (selected) 0.8f else DISABLED_ALPHA + 0.2f),
            fontSize = AmbType.footnote, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, maxLines = 1,
        )
    }
}

/** A bordered secondary Mac button that Linux cannot use yet. */
@Composable
private fun DisabledButton(title: String, reason: String, tag: String, icon: ImageVector? = null) {
    val colors = LocalAmbColors.current
    UnavailableControl(title, reason, tag) {
        Row(
            Modifier.heightIn(min = 28.dp)
                .background(colors.muted, RoundedCornerShape(AmbMetrics.radiusControl))
                .border(1.dp, colors.borderStrong.copy(alpha = 0.6f), RoundedCornerShape(AmbMetrics.radiusControl))
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            icon?.let { Icon(it, null, Modifier.size(13.dp), tint = colors.foreground.copy(alpha = 0.45f)) }
            Text(title, color = colors.foreground.copy(alpha = 0.45f), fontSize = AmbType.callout, fontWeight = FontWeight.Medium, maxLines = 1)
        }
    }
}

// MARK: Inbox

/**
 * Mac `PersonalInboxView`: "Inbox" (title3 bold), Active and Processed, refresh and Capture; then the tray empty
 * state. Linux has no personal Inbox engine yet, so nothing here claims to have checked it.
 */
@Composable
fun InboxPage(focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxSize().background(colors.background).testTag("inbox-page")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PageTitle("Inbox", focus, AmbType.title3, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            DisabledTab("Active", selected = true, NotOnLinux.INBOX, "inbox-tab-active")
            DisabledTab("Processed", selected = false, NotOnLinux.INBOX, "inbox-tab-processed")
            UnavailableIconButton(Icons.Outlined.Refresh, "Refresh Inbox", NotOnLinux.INBOX, "inbox-refresh", width = 30.dp, height = 30.dp, iconSize = 15.dp)
            UnavailableActionLabel("Capture", Icons.Outlined.Add, NotOnLinux.CAPTURE, "inbox-capture")
        }
        NoticeStrip(
            "The Inbox is kept on the Mac and Android apps. Captures and Chief of Staff proposals made there are not read on Linux yet.",
            "inbox-unavailable", Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp),
        )
        Hairline()
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Unavailable(Icons.Outlined.Inbox, "Inbox isn’t on Linux yet", "Use Capture in the Mac or Android app to save a thought without deciding where it belongs.", "inbox-empty")
        }
    }
}

// MARK: Goals

/**
 * Mac `GoalsOverview`: "Goals" (title semibold) and New goal, the Cards / Table / Split / Tree switch, then the goals.
 * Linux does not read the private Goals space yet.
 */
@Composable
fun GoalsPage(focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxSize().background(colors.background).padding(18.dp).testTag("goals-page"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PageTitle("Goals", focus, AmbType.title, FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            UnavailableActionLabel("New goal", Icons.Outlined.Add, NotOnLinux.NEW_GOAL, "goals-new")
        }
        Row(
            Modifier.widthIn(max = 410.dp).fillMaxWidth().background(colors.muted, RoundedCornerShape(AmbMetrics.radiusControl + 2.dp)).padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            listOf("Cards", "Table", "Split", "Tree").forEachIndexed { i, title ->
                UnavailableControl(title, NotOnLinux.GOALS, "goals-view-${title.lowercase()}", Modifier.weight(1f)) {
                    Box(
                        Modifier.fillMaxWidth().heightIn(min = 24.dp)
                            .background(if (i == 0) colors.selectedFill else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(title, color = colors.mutedForeground.copy(alpha = if (i == 0) 0.9f else 0.6f), fontSize = AmbType.caption, fontWeight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal)
                    }
                }
            }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Unavailable(Icons.Outlined.TrackChanges, "Goals aren’t on Linux yet", "A goal has a name, a few checkpoints and the chats, tasks and documents that move it forward. Set and follow goals in the Mac or Android app.", "goals-unavailable")
        }
    }
}

// MARK: Routines

/**
 * Mac `MacRoutines`: "Routines" (title2 bold) and Refresh; the page buttons (Overview, All Routines, Schedule, Recent
 * Runs, Functions, Devices); a divider; the content. Routines run on an enrolled Mac, and Linux reads none yet.
 */
@Composable
fun RoutinesPage(focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxSize().background(colors.background).padding(20.dp).testTag("routines-page"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            PageTitle("Routines", focus, AmbType.title2, FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            DisabledButton("Refresh", NotOnLinux.ROUTINES_PAGE, "routines-refresh", Icons.Outlined.Refresh)
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Overview", "All Routines", "Schedule", "Recent Runs", "Functions", "Devices").forEach { page ->
                DisabledButton(page, NotOnLinux.ROUTINES_PAGE, "routines-page-${page.lowercase().replace(' ', '-')}")
            }
        }
        Hairline()
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            Unavailable(Icons.Outlined.Repeat, "Routines aren’t on Linux yet", "Routines are built, tested and run on an enrolled Mac. Their schedules, runs and devices are not read on Linux yet.", "routines-unavailable")
        }
    }
}

// MARK: Apps

/**
 * Mac `ToolboxView` ("Manage apps"): grouped sections for workspace apps, file apps, built-in apps, workspace napplets
 * and your WApps, with the WApps footnote. Linux cannot open apps yet: every section says so and lists nothing.
 */
@Composable
fun AppsPage(focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxSize().background(colors.deckPage).verticalScroll(rememberScrollState()).testTag("apps-page")) {
        Column(Modifier.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PageTitle("Manage apps", focus, AmbType.title2, FontWeight.SemiBold)
            NoticeBox(NotOnLinux.APPS, NoticeTone.Info, Modifier.padding(top = 6.dp, bottom = 4.dp), textTag = "apps-unavailable")
            GroupedSection("Workspace apps") { SectionNote("Workspace apps are not listed on Linux yet.") }
            GroupedSection("File apps") { SectionNote("File apps are not listed on Linux yet.") }
            GroupedSection("Built-in apps") {
                DisabledRow(Icons.Outlined.Insights, "Workspace Report", "apps-workspace-report")
                Hairline(Modifier.padding(start = 44.dp))
                DisabledRow(Icons.Outlined.BarChart, "Daily Metrics", "apps-daily-metrics")
            }
            GroupedSection("Workspace napplets") { SectionNote("Installed napplets are not listed on Linux yet.") }
            GroupedSection("WApps") { SectionNote("WApps you add in the web app are not listed on Linux yet.") }
            Text(
                "WApps are web apps their publishers own. On the Mac and Android they open as tabs in the Ambulando browser, where a WApp must ask before it can see your Nostr key and you approve each signature. Adding, editing and placing WApps is done in the web app.",
                Modifier.padding(horizontal = 4.dp), color = colors.mutedForeground, fontSize = AmbType.caption,
            )
        }
    }
}

/** A Mac grouped-list section: a footnote heading over an inset card. */
@Composable
private fun GroupedSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = LocalAmbColors.current
    Text(title, Modifier.padding(start = 4.dp, top = 14.dp, bottom = 2.dp).semantics { heading() }, color = colors.mutedForeground, fontSize = AmbType.footnote, fontWeight = FontWeight.SemiBold)
    Column(
        Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(AmbMetrics.radiusPanel))
            .border(1.dp, colors.border, RoundedCornerShape(AmbMetrics.radiusPanel)),
        content = content,
    )
}

@Composable
private fun SectionNote(text: String) {
    Text(text, Modifier.padding(horizontal = 14.dp, vertical = 11.dp), color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.caption)
}

@Composable
private fun DisabledRow(icon: ImageVector, title: String, tag: String) {
    val colors = LocalAmbColors.current
    UnavailableControl(title, NotOnLinux.APPS, tag, Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(icon, null, Modifier.size(18.dp), tint = colors.primaryText.copy(alpha = 0.5f))
            Text(title, color = colors.foreground.copy(alpha = 0.5f), fontSize = AmbType.body)
        }
    }
}
