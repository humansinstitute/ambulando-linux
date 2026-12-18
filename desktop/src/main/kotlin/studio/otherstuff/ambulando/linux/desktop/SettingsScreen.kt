package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.PeopleOutline
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SettingsSuggest
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.NonRestartableComposable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Keymap
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.TextScale
import studio.otherstuff.ambulando.linux.core.ThemePreference
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.integration.SystemColorScheme

/*
 * Settings, laid out as the Mac's Settings window (`native-ip` `Views/SettingsView.swift`): an index on the plain
 * background (Search settings; Personal, Workspace and System, the Mac's 13 pages in its order) and the chosen page on
 * the recessed canvas, its title at `title2` bold and grouped form sections (header, white rows with hairlines,
 * explanatory footer) in a readable column. Every Mac page is here. Controls Linux can back work; the rest keep their
 * Mac place, are visibly disabled and say why, so nothing pretends to work.
 */

/** Mac `SettingsView.Page`: name, glyph, group and search terms, in the Mac's order. */
internal enum class SettingsPage(val title: String, val icon: ImageVector, val group: String, val terms: String) {
    Profile("Profile", Icons.Outlined.AccountCircle, "Personal", "nostr public names pictures refresh"),
    Appearance("Appearance", Icons.Outlined.Palette, "Personal", "theme light dark system text size zoom"),
    Notifications("Notifications", Icons.Outlined.Notifications, "Personal", "inbox unread sound alerts push"),
    Navigation("Navigation", Icons.Outlined.ViewSidebar, "Personal", "sections chat context sidebar tabs keyboard shortcuts keys"),
    Documents("Documents", Icons.Outlined.Description, "Personal", "open view edit default"),
    Identity("Identity", Icons.Outlined.Key, "Personal", "lock encrypted backup back up remove public key npub account"),
    Usage("Usage & Billing", Icons.Outlined.BarChart, "Personal", "AI cost billing tokens account"),
    Workspace("Manage Workspace", Icons.Outlined.PeopleOutline, "Workspace", "members permissions groups roles invites workspaces open"),
    Attention("Attention", Icons.Outlined.Inbox, "Workspace", "inbox types unread mentions"),
    Agents("Agents", Icons.Outlined.AutoAwesome, "Workspace", "local helper model folders internet trust autopilot"),
    Connection("Connection", Icons.Outlined.Language, "System", "tower nstack server transport live updates disconnect refresh add workspace"),
    Advanced("Advanced", Icons.Outlined.SettingsSuggest, "System", "app data autopilot origin sync diagnostics export errors"),
    About("About", Icons.Outlined.Info, "System", "version platform build"),
    ;

    /** Stable test and automation name (`settings-pane-<key>`). */
    val key: String get() = name.lowercase()

    companion object {
        val groups = listOf("Personal", "Workspace", "System")

        /** The pages whose group, title or search terms contain [query] (all of them for a blank query). */
        fun matching(query: String): List<SettingsPage> {
            val q = query.trim()
            return entries.filter { q.isEmpty() || "${it.group} ${it.title} ${it.terms}".contains(q, ignoreCase = true) }
        }
    }
}

/** Why a Mac setting is shown disabled on Linux. One place for the wording. */
internal object SettingsNotOnLinux {
    const val NOSTR_PROFILES = "Linux does not read public Nostr profiles yet, so nothing is requested from relays or picture hosts."
    const val NOTIFICATIONS = "The notification inbox is not available on Linux yet."
    const val DOCUMENTS = "Documents open read-only in the Artefacts tab on Linux; choosing View or Edit is not available yet."
    const val BACKUP = "Backing up the identity (ncryptsec) is not available on Linux yet."
    const val REMOVE = "Removing the identity from this computer is not available on Linux yet. Nothing is removed."
    const val USAGE = "AI usage and billing are not available on Linux yet."
    const val MEMBERS = "Members, permissions, groups and invitations are not available on Linux yet."
    const val ATTENTION = "Choosing attention types is not available on Linux yet. Every record type counts as unread."
    const val DISCONNECT = "Disconnecting and clearing local data is not available on Linux yet. Nothing is removed."
    const val APP_DATA = "App Data routes are not available on Linux yet; Linux uses the usual typed routes only."
    const val AUTOPILOT_ORIGIN = "Managed app activation is not available on Linux yet."
}

/**
 * Settings. [standalone] is the signed-out window, where it sits in the onboarding column instead of the Settings
 * window over the app.
 */
@Composable
fun SettingsScreen(state: ShellState, controller: AppController, focus: FocusRegions, standalone: Boolean = false) {
    val colors = LocalAmbColors.current
    var page by rememberSaveable { mutableStateOf(SettingsPage.Profile) }
    var search by remember { mutableStateOf("") }
    val matches = SettingsPage.matching(search)
    if (page !in matches) matches.firstOrNull()?.let { page = it }
    Row(Modifier.let { if (standalone) it.fillMaxWidth().height(640.dp) else it.fillMaxSize() }.testTag("settings")) {
        // Mac: `.frame(minWidth: 200, idealWidth: 220, maxWidth: 260)` on `Amb.background`.
        Column(Modifier.width(if (standalone) 200.dp else 230.dp).fillMaxHeight().background(colors.background)) {
            AmbTextField(
                search, { search = it }, "Search settings",
                Modifier.padding(12.dp).fillMaxWidth().testTag("settings-search"),
                leading = { Icon(Icons.Outlined.Search, null, Modifier.size(14.dp), tint = colors.mutedForeground) },
                outline = colors.border, minHeight = 32.dp, fontSize = AmbType.body,
                onSubmit = { matches.firstOrNull()?.let { page = it } },
            )
            // The signed-out column has a fixed height, so its index uses tighter rows to fit all thirteen pages; when larger
            // text still overflows, a scroll indicator shows that more pages follow.
            val indexScroll = rememberScrollState()
            Box(Modifier.weight(1f).fillMaxWidth().testTag("settings-index")) {
            Column(
                Modifier.fillMaxSize().verticalScroll(indexScroll).padding(start = 10.dp, end = 10.dp, bottom = 12.dp).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(if (standalone) 1.dp else 3.dp),
            ) {
                if (matches.isEmpty()) Text("No matching settings", Modifier.padding(10.dp).testTag("settings-no-match"), color = colors.mutedForeground, fontSize = AmbType.body)
                SettingsPage.groups.forEach { group ->
                    val items = matches.filter { it.group == group }
                    if (items.isNotEmpty()) {
                        Text(
                            group, Modifier.padding(start = 10.dp, top = if (standalone) 8.dp else 12.dp, bottom = if (standalone) 2.dp else 0.dp).semantics { heading() },
                            color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Bold,
                        )
                        items.forEach { p -> SettingsIndexRow(p, page == p, compact = standalone) { page = p } }
                    }
                }
            }
            if (indexScroll.maxValue > 0) {
                VerticalScrollbar(
                    rememberScrollbarAdapter(indexScroll),
                    Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp).testTag("settings-index-scrollbar"),
                    style = LocalScrollbarStyle.current.copy(
                        thickness = 6.dp, shape = RoundedCornerShape(3.dp),
                        unhoverColor = colors.borderStrong.copy(alpha = 0.9f), hoverColor = colors.mutedForeground.copy(alpha = 0.6f),
                    ),
                )
            }
            }
        }
        VerticalDivider(color = colors.border)
        // Mac: the page on `Amb.canvas` (the recessed surface the sidebar also uses), white grouped rows on it.
        Column(Modifier.weight(1f).fillMaxHeight().background(colors.sidebar).verticalScroll(rememberScrollState())) {
            ScreenTitle(
                page.title, focus.content, Modifier.padding(start = 20.dp, end = 20.dp, top = 20.dp).testTag("screen-title"),
                size = AmbType.title2, weight = FontWeight.Bold,
            )
            Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 600.dp).fillMaxWidth().testTag("settings-page-${page.key}"), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    when (page) {
                        SettingsPage.Profile -> ProfilePage(controller)
                        SettingsPage.Appearance -> AppearancePage(state, controller)
                        SettingsPage.Notifications -> NotificationsPage()
                        SettingsPage.Navigation -> NavigationPage(state, controller)
                        SettingsPage.Documents -> DocumentsPage()
                        SettingsPage.Identity -> IdentityPage(controller)
                        SettingsPage.Usage -> UsagePage(controller)
                        SettingsPage.Workspace -> WorkspacePage(controller)
                        SettingsPage.Attention -> AttentionPage(controller)
                        SettingsPage.Agents -> AgentsPage(controller)
                        SettingsPage.Connection -> ConnectionPage(controller)
                        SettingsPage.Advanced -> AdvancedPage(controller)
                        SettingsPage.About -> AboutPage(controller)
                    }
                }
            }
        }
    }
}

/** A Mac settings index row: glyph and name, padding 9, the selected one on the selected fill in the accent ink. */
@Composable
private fun SettingsIndexRow(page: SettingsPage, selected: Boolean, compact: Boolean = false, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val ink = if (selected) colors.primaryText else colors.foreground
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.selectedFill else if (hovered) colors.hoverFill else Color.Transparent, shape)
            .focusOutline(focused, shape)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = page.title }
            .testTag("settings-pane-${page.key}")
            .padding(horizontal = 9.dp, vertical = if (compact) 6.dp else 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(page.icon, null, Modifier.size(15.dp), tint = ink)
        Text(page.title, color = ink, fontSize = AmbType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---- Mac grouped form parts ---------------------------------------------------------------------------------------

/**
 * A Mac grouped-form `Section`: an optional header above white rows in a hairline-bordered group, separated by
 * hairlines, and an optional explanatory footer below at body size.
 */
@Composable
private fun FormSection(
    header: String?,
    footer: String? = null,
    modifier: Modifier = Modifier,
    footerTag: String? = null,
    rows: @Composable FormRows.() -> Unit,
) {
    val colors = LocalAmbColors.current
    val shape = RoundedCornerShape(AmbMetrics.radiusControl)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (header != null) {
            Text(header, Modifier.padding(start = 10.dp).semantics { heading() }, color = colors.foreground, fontSize = AmbType.body, fontWeight = FontWeight.Medium)
        }
        Column(Modifier.fillMaxWidth().background(colors.card, shape).border(1.dp, colors.border, shape)) {
            FormRows().rows()
        }
        if (footer != null) {
            Text(footer, Modifier.padding(top = 2.dp).let { if (footerTag != null) it.testTag(footerTag) else it }, color = colors.secondaryForeground, fontSize = AmbType.body)
        }
    }
}

/** Builds the rows of a [FormSection], drawing the hairline between consecutive rows. */
private class FormRows {
    // The rows are non-restartable: they only recompose with the whole section, so the count starts at 0 each time.
    private var count = 0

    @Composable
    @NonRestartableComposable
    fun Row(modifier: Modifier = Modifier, content: @Composable RowScope.() -> Unit) {
        if (count++ > 0) HorizontalDivider(Modifier.padding(horizontal = 10.dp), color = LocalAmbColors.current.border)
        androidx.compose.foundation.layout.Row(
            modifier.fillMaxWidth().heightIn(min = 38.dp).padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) { content() }
    }

    /** Mac `LabeledContent`: the name on the left, the value secondary on the right. */
    @Composable
    @NonRestartableComposable
    fun Labeled(label: String, value: String, tag: String? = null, valueColor: Color? = null, mono: Boolean = false) = Row(
        Modifier.let { if (tag != null) it.testTag(tag) else it }.semantics(mergeDescendants = true) { },
    ) {
        // The label keeps its whole width (it never breaks inside a word); the value takes the rest, right-aligned,
        // wrapping to two lines before it ellipsizes.
        Text(label, Modifier.padding(end = 12.dp), color = LocalAmbColors.current.foreground, fontSize = AmbType.body, maxLines = 1, softWrap = false)
        Text(
            value, Modifier.weight(1f), color = valueColor ?: LocalAmbColors.current.mutedForeground, fontSize = AmbType.body,
            textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis,
            fontFamily = if (mono) AmbFonts.mono else AmbFonts.sans,
        )
    }

    /** A Mac `Toggle` row. [enabled] false keeps the switch in place, dimmed; [reason] says why. */
    @Composable
    @NonRestartableComposable
    fun Toggle(label: String, checked: Boolean, tag: String, enabled: Boolean = true, reason: String? = null, onChange: (Boolean) -> Unit = {}) {
        val colors = LocalAmbColors.current
        Row(
            Modifier
                .toggleable(value = checked, enabled = enabled, role = Role.Switch) { onChange(it) }
                .semantics { contentDescription = if (reason != null) "$label. $reason" else label }
                .testTag(tag),
        ) {
            Text(label, Modifier.weight(1f), color = colors.foreground.copy(alpha = if (enabled) 1f else 0.55f), fontSize = AmbType.body)
            MacSwitch(checked, enabled)
        }
    }

    /** A row holding Mac bordered buttons. */
    @Composable
    @NonRestartableComposable
    fun Buttons(content: @Composable RowScope.() -> Unit) = Row { content() }

    /** A plain explanatory line inside a group. */
    @Composable
    @NonRestartableComposable
    fun Note(text: String, tag: String? = null) = Row(Modifier.let { if (tag != null) it.testTag(tag) else it }) {
        Text(text, Modifier.weight(1f), color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.callout)
    }
}

/** The small macOS switch (about 26 × 15): accent track when on, muted when off, dimmed when disabled. */
@Composable
private fun MacSwitch(checked: Boolean, enabled: Boolean) {
    val colors = LocalAmbColors.current
    val alpha = if (enabled) 1f else 0.45f
    Box(
        Modifier.size(width = 28.dp, height = 16.dp)
            .background((if (checked) colors.primaryButton else colors.borderStrong).copy(alpha = alpha), RoundedCornerShape(50))
            .padding(2.dp),
        contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
    ) {
        Box(Modifier.size(12.dp).background(Color.White.copy(alpha = if (enabled) 1f else 0.8f), CircleShape))
    }
}

/** A disabled Mac bordered button with its reason as tooltip and accessible name; never a working control. */
@Composable
private fun UnavailableButton(label: String, reason: String, tag: String, destructive: Boolean = false) {
    val colors = LocalAmbColors.current
    UnavailableControl(label, reason, tag) {
        Text(
            label,
            Modifier.background(colors.muted, RoundedCornerShape(AmbMetrics.radiusControl))
                .border(1.dp, colors.borderStrong.copy(alpha = DISABLED_ALPHA), RoundedCornerShape(AmbMetrics.radiusControl))
                .padding(horizontal = 8.dp, vertical = 3.dp),
            color = (if (destructive) colors.destructive else colors.foreground).copy(alpha = DISABLED_ALPHA),
            fontSize = AmbType.callout, fontWeight = FontWeight.Medium, maxLines = 1,
        )
    }
}

// ---- Pages ----------------------------------------------------------------------------------------------------------

/** Mac Profile: the profile header, then Nostr profiles (shown off: Linux never reads public profiles). */
@Composable
private fun ProfilePage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val colors = LocalAmbColors.current
    val npub = session.npub()
    if (controller.session != null && npub != null) {
        val workspaceName = session.viewerName?.takeIf { session.unlocked }
        val name = workspaceName ?: LinuxSession.shortNpub(npub)
        val source = when {
            !session.unlocked -> "Unlock to see your name in this workspace"
            workspaceName != null -> "Your name in this workspace"
            session.activeWorkspace == null -> "Open a workspace to see your name there"
            else -> "No name in this workspace"
        }
        FormSection("Profile") {
            Row(Modifier.testTag("profile-header").semantics(mergeDescendants = true) { }) {
                PersonMonogram(name, 52.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(name, Modifier.testTag("profile-name"), color = colors.foreground, fontSize = AmbType.headline, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(source, Modifier.testTag("profile-source"), color = colors.mutedForeground, fontSize = AmbType.caption)
                }
            }
        }
    } else {
        FormSection("Profile") { Note("No identity on this computer yet.", "profile-none") }
    }
    FormSection(
        "Nostr profiles",
        "Names come from your workspaces. ${SettingsNotOnLinux.NOSTR_PROFILES}",
    ) {
        Toggle("Public Nostr profiles", checked = false, tag = "settings-profiles-toggle", enabled = false, reason = SettingsNotOnLinux.NOSTR_PROFILES)
        Buttons { UnavailableButton("Refresh Nostr profiles", SettingsNotOnLinux.NOSTR_PROFILES, "settings-profiles-refresh") }
        Labeled("Saved on this computer", "0", "settings-profiles-saved")
    }
}

@Composable
private fun AppearancePage(state: ShellState, controller: AppController) {
    val reading by controller.systemColorScheme.collectAsState()
    val prefs = state.preferences
    FormSection(
        "Theme",
        when (reading?.scheme) {
            SystemColorScheme.Dark -> "System is currently Dark."
            SystemColorScheme.Light -> "System is currently Light."
            SystemColorScheme.NoPreference -> "The desktop has no light or dark preference; System uses Light."
            SystemColorScheme.Unknown -> "The desktop's light or dark preference could not be read; System uses Light."
            null -> "Checking the desktop's light or dark preference…"
        },
        footerTag = "system-scheme",
    ) {
        Row(Modifier.selectableGroup().padding(vertical = 4.dp)) {
            ThemePreference.entries.forEach { theme ->
                ThemeCard(theme, prefs.theme == theme, reading?.scheme == SystemColorScheme.Dark, Modifier.weight(1f)) { controller.dispatch(ShellCommand.SetTheme(theme)) }
            }
        }
    }
    FormSection("Text size", "Changes apply immediately.") {
        Row {
            Text("${(TextScale.factor(prefs.textScaleStep) * 100).toInt()}%", Modifier.weight(1f).testTag("text-scale"), color = LocalAmbColors.current.foreground, fontSize = AmbType.body)
            AmbButton("Smaller", { controller.dispatch(ShellCommand.TextSmaller) }, compact = true, description = "Smaller text (Ctrl+Minus)")
            AmbButton("Reset", { controller.dispatch(ShellCommand.TextReset) }, compact = true, enabled = prefs.textScaleStep != 0, description = "Actual size (Ctrl+0)")
            AmbButton("Larger", { controller.dispatch(ShellCommand.TextLarger) }, compact = true, description = "Larger text (Ctrl+Plus)")
        }
    }
}

/** Mac's theme choice: a preview with "Aa", an accent bar and a muted bar, the name below, an accent ring when chosen. */
@Composable
private fun ThemeCard(theme: ThemePreference, selected: Boolean, systemDark: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusPanel)
    val preview = when (theme) {
        ThemePreference.Light -> LightAmbColors
        ThemePreference.Dark -> DarkAmbColors
        // Mac: System previews what the desktop currently prefers (Light when it says nothing).
        else -> if (systemDark) DarkAmbColors else LightAmbColors
    }
    val ring = selected || (focused && LocalFocusVisible.current)
    Column(
        modifier
            .border(2.dp, if (ring) colors.primary else if (hovered) colors.borderStrong else colors.border, shape)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "${theme.label} theme" }
            .testTag("theme-${theme.name.lowercase()}")
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(88.dp).background(preview.background, RoundedCornerShape(9.dp)).padding(10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.width(24.dp).fillMaxHeight().background(preview.selectedFill, RoundedCornerShape(4.dp)))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Aa", color = preview.foreground, fontSize = AmbType.title2, fontWeight = FontWeight.Bold)
                Box(Modifier.fillMaxWidth().height(5.dp).background(preview.primary, RoundedCornerShape(50)))
                Box(Modifier.fillMaxWidth().height(5.dp).background(preview.mutedForeground.copy(alpha = 0.3f), RoundedCornerShape(50)))
            }
        }
        Text(theme.label, color = colors.foreground, fontSize = AmbType.body)
    }
}

/** Mac Notifications: the Inbox row and its explanation. Linux has no notification inbox yet. */
@Composable
private fun NotificationsPage() {
    FormSection("Notifications", SettingsNotOnLinux.NOTIFICATIONS + " Unread chats still show in the sidebar and on the Deck.") {
        Labeled("Inbox", "Not on Linux yet", "settings-notifications-inbox")
        Buttons { UnavailableButton("Start my inbox", SettingsNotOnLinux.NOTIFICATIONS, "settings-notifications-start") }
    }
}

/** Mac Navigation › Sections, plus the Linux keyboard shortcuts (Linux has no menu bar that lists them). */
@Composable
private fun NavigationPage(state: ShellState, controller: AppController) {
    val prefs = state.preferences
    FormSection(
        "Sections",
        "Chat and Context navigation buttons are hidden unless you turn them on. Agents is always in the sidebar. Hiding Chat keeps your conversations available from Deck and links.",
    ) {
        listOf(AppSection.Chat, AppSection.Context).forEach { section ->
            Toggle(
                if (section == AppSection.Chat) "Show Chat" else section.title,
                prefs.sections.isVisible(section), "show-${section.storageKey}",
            ) { controller.dispatch(ShellCommand.SetSectionVisible(section, it)) }
        }
    }
    FormSection("Keyboard shortcuts", "Ctrl takes the place of the Mac's Command key.") {
        Keymap.shortcuts.forEach { shortcut ->
            Labeled(shortcut.description, shortcut.chords.joinToString(" or ") { it.label })
        }
    }
}

/** Mac Documents: the default opening mode. Linux opens documents read-only. */
@Composable
private fun DocumentsPage() {
    FormSection(
        "Documents",
        "Choose how existing documents open. ${SettingsNotOnLinux.DOCUMENTS}",
    ) {
        Row(Modifier.testTag("settings-documentOpeningMode")) {
            Text("Default document opening mode", Modifier.weight(1f), color = LocalAmbColors.current.foreground.copy(alpha = 0.55f), fontSize = AmbType.body)
            UnavailableControl("Default document opening mode: View", SettingsNotOnLinux.DOCUMENTS, "settings-documentOpeningMode-picker") {
                Text("View", color = LocalAmbColors.current.mutedForeground.copy(alpha = DISABLED_ALPHA), fontSize = AmbType.body)
            }
        }
    }
}

/** Mac Identity: public key, Lock now, backup and remove (the last two not on Linux yet). */
@Composable
private fun IdentityPage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val npub = session.npub()
    if (controller.session == null || npub == null) {
        FormSection("Identity") { Labeled("Public key", "None", "settings-public-key") }
        return
    }
    FormSection(
        "Identity",
        "Your key is sealed with your PIN on this computer and kept in the desktop keyring. ${SettingsNotOnLinux.REMOVE}",
    ) {
        Labeled("Public key", LinuxSession.shortNpub(npub), "settings-public-key", mono = true)
        Buttons {
            if (session.unlocked) {
                AmbButton("Lock now", {
                    // Close Settings first: asked for while locked, Settings is the unlock sheet.
                    controller.dispatch(ShellCommand.Back)
                    controller.dispatch(ShellCommand.Lock)
                }, Modifier.testTag("settings-lock"), compact = true, description = "Lock now (Ctrl+Shift+L)")
            }
            AmbButton("Copy public key", { copyText(npub) }, Modifier.testTag("settings-copy-account"), compact = true)
        }
        if (session.unlocked) Buttons { UnavailableButton("Back up identity (encrypted)…", SettingsNotOnLinux.BACKUP, "settings-backup-identity") }
        Buttons { UnavailableButton("Remove identity from this computer", SettingsNotOnLinux.REMOVE, "settings-remove-identity", destructive = true) }
    }
}

/** Mac Usage & Billing › Account. */
@Composable
private fun UsagePage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    FormSection("Account", SettingsNotOnLinux.USAGE) {
        session.npub()?.let { Labeled("Personal account", LinuxSession.shortNpub(it), mono = true) }
        Buttons { UnavailableButton("View AI usage & billing", SettingsNotOnLinux.USAGE, "settings-usage-open") }
    }
}

/** Mac Manage Workspace, plus the workspaces on this computer (which Linux can open). */
@Composable
private fun WorkspacePage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val account = controller.session
    val active = session.activeWorkspace?.takeIf { session.unlocked }
    FormSection("Workspace", SettingsNotOnLinux.MEMBERS) {
        if (active == null) Note(if (!session.unlocked) "Unlock to manage your workspace." else "No workspace open.")
        else {
            Buttons { UnavailableButton("Manage Workspace", SettingsNotOnLinux.MEMBERS, "settings-manage-workspace") }
            Labeled("Open", active.label, "settings-workspace-open")
        }
    }
    if (account != null && session.unlocked && session.workspaces.isNotEmpty()) {
        FormSection("Workspaces on this computer") {
            session.workspaces.forEach { w ->
                Row(Modifier.testTag("settings-workspace-${w.workspaceId}")) {
                    WorkspaceAvatar(w.label, 22.dp)
                    Column(Modifier.weight(1f)) {
                        Text(w.label, color = LocalAmbColors.current.foreground, fontSize = AmbType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(w.server, color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.caption, maxLines = 1)
                    }
                    when {
                        w.accessRemoved -> Text("Access removed", color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.callout)
                        w.id == session.activeWorkspaceId -> Text("Open", color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.callout)
                        else -> AmbButton(
                            "Open", { account.openWorkspace(w.id) }, Modifier.testTag("settings-open-workspace-${w.workspaceId}"),
                            compact = true, enabled = !session.working, description = "Open ${w.label}",
                        )
                    }
                }
            }
        }
    }
}

/** Mac Attention › Unread and Mentions: the record types, disabled on Linux. */
@Composable
private fun AttentionPage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val active = session.activeWorkspace?.takeIf { session.unlocked }
    FormSection(
        "Unread and Mentions",
        "Choose record types for attention lists, badges and unread Deck activity. ${SettingsNotOnLinux.ATTENTION}",
    ) {
        if (active == null) Note("Select a workspace to choose attention types.")
        else {
            Note(active.label)
            listOf("chat" to "Chats", "document" to "Documents", "task" to "Tasks", "file" to "Files", "other" to "Other").forEach { (kind, label) ->
                Toggle(label, checked = true, tag = "settings-attentionTypes-$kind", enabled = false, reason = SettingsNotOnLinux.ATTENTION)
            }
        }
    }
}

/** Mac Agents › On this Mac: opens the Agents page. Linux shows Autopilot status read-only. */
@Composable
private fun AgentsPage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val canOpen = controller.agents != null && session.unlocked && session.activeWorkspace != null
    FormSection(
        "On this computer",
        "Agents on Linux show the workspace's Autopilot and its agents read-only. Creating agents and managing their profile, workspace access, folders and model are not available on Linux yet.",
    ) {
        Buttons {
            AmbButton(
                "Open Agents",
                {
                    controller.dispatch(ShellCommand.Back)
                    controller.selectSection(AppSection.Agents)
                },
                Modifier.testTag("settings-open-agents"), compact = true, enabled = canOpen,
            )
        }
        if (!canOpen) Note(if (!session.unlocked) "Unlock and open a workspace to see its agents." else "Open a workspace to see its agents.")
    }
}

/** Mac Connection: the server, transport, workspaces, status, refresh and add; disconnect is not on Linux yet. */
@Composable
private fun ConnectionPage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val colors = LocalAmbColors.current
    val unlocked = controller.session != null && session.unlocked
    val active = session.activeWorkspace?.takeIf { session.unlocked }
    val connection = session.connections.firstOrNull { it.id == active?.connectionId } ?: session.connections.firstOrNull()
    FormSection("Connection", if (connection != null) SettingsNotOnLinux.DISCONNECT else null) {
        if (connection == null) Note(if (unlocked) "Not connected to an NStack yet." else "Unlock to see your connection.", "settings-connection-none")
        else {
            Labeled("NStack", connection.origin, "settings-connection-origin")
            Labeled("Transport", if (connection.origin.startsWith("https://")) "HTTPS + NIP-98" else "NIP-98")
            Labeled("Workspaces", "${session.workspaces.count { it.connectionId == connection.id }}")
            Labeled(
                "Status",
                when {
                    session.sync.problem != null -> session.sync.problem!!
                    session.sync.active -> "Syncing…"
                    else -> "Connected"
                },
                "settings-connection-status",
                valueColor = if (session.sync.problem != null) colors.warning else colors.foreground,
            )
        }
        if (unlocked) Buttons {
            AmbButton("Refresh now", { controller.dispatch(ShellCommand.RefreshData) }, Modifier.testTag("settings-refresh"), compact = true, enabled = active != null, description = "Refresh now (Ctrl+R)")
            AmbButton(
                "Add a workspace",
                {
                    controller.dispatch(ShellCommand.Back)
                    controller.dispatch(ShellCommand.Open(Route.AddWorkspace))
                },
                Modifier.testTag("settings-add-workspace"), compact = true,
            )
        }
        if (connection != null) Buttons { UnavailableButton("Disconnect and clear local data", SettingsNotOnLinux.DISCONNECT, "settings-disconnect", destructive = true) }
    }
    FormSection(
        "Updates",
        "While Ambulando is running on this computer, open workspaces sync in the background and unsent messages are retried. Quitting stops updates until it is opened again.",
    ) {
        Labeled("Live updates", if (active == null) "—" else if (session.sync.problem != null) "Interrupted" else "On while running", "settings-liveStatus")
    }
}

/** Mac Advanced: App Data, the Autopilot origin, Sync and Diagnostics. */
@Composable
private fun AdvancedPage(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    FormSection("App Data (advanced)", SettingsNotOnLinux.APP_DATA) {
        Toggle("Use App Data on this NStack", checked = false, tag = "settings-appData-toggle", enabled = false, reason = SettingsNotOnLinux.APP_DATA)
    }
    FormSection("Advanced connection", SettingsNotOnLinux.AUTOPILOT_ORIGIN) {
        Row(Modifier.testTag("settings-autopilot-origin")) {
            UnavailableControl("Autopilot HTTPS origin", SettingsNotOnLinux.AUTOPILOT_ORIGIN, "settings-autopilot-origin-field", Modifier.weight(1f)) {
                Text(
                    "Autopilot HTTPS origin",
                    Modifier.fillMaxWidth().background(LocalAmbColors.current.muted, RoundedCornerShape(AmbMetrics.radiusControl)).padding(horizontal = 8.dp, vertical = 5.dp),
                    color = LocalAmbColors.current.faint.copy(alpha = 0.7f), fontSize = AmbType.body,
                )
            }
        }
    }
    FormSection("Sync") {
        Labeled("Running", if (session.sync.active) "1" else "0", "settings-sync-running")
        session.sync.problem?.let { Labeled("Problem", it, "settings-sync-problem", valueColor = LocalAmbColors.current.destructive) }
    }
    FormSection(
        "Diagnostics",
        "Diagnostics are versions, platform and integration states, for a support request. They contain no keys, messages or account identities, and nothing is sent unless you copy and share them.",
    ) {
        Buttons {
            AmbButton(
                "Open Diagnostics", { controller.dispatch(ShellCommand.Open(Route.Diagnostics)) },
                Modifier.testTag("settings-diagnostics"), compact = true, description = "Open Diagnostics (Ctrl+Shift+D)",
            )
        }
    }
}

@Composable
private fun AboutPage(controller: AppController) {
    FormSection("About") {
        Labeled("Version", controller.build.version, "settings-version")
        Labeled("Build", "${controller.build.build}", "settings-build")
        Labeled("Source", controller.build.commit + if (controller.build.dirty) " (modified)" else "", "settings-commit", mono = true)
        Labeled("Platform", "Linux", "settings-platform")
        Note("FIPS transport is not part of this build. This app uses HTTPS only.")
    }
}

private fun SessionState.npub(): String? = when (val id = identity) {
    is IdentityView.Unlocked -> id.npub
    is IdentityView.Locked -> id.npub
    else -> null
}

/**
 * The Mac's in-shell unlock sheet (`UnlockView(embedded: true)` in a 480-wide sheet with Close), shown when Settings
 * is asked for while the identity is locked. Nothing from a workspace is behind it; after unlocking, Settings opens.
 */
@Composable
fun UnlockSheet(identity: IdentityView.Locked, state: SessionState, session: LinuxSession, onClose: () -> Unit) {
    val colors = LocalAmbColors.current
    var pin by remember { mutableStateOf("") }
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    val unlock = { if (!state.working && pin.length >= 4) { session.unlock(pin); pin = "" } }
    ModalCard(false, onClose, "unlock-sheet", "Unlock to sync", first = field, maxWidth = 480.dp, maxHeight = 472.dp) {
        Row(Modifier.fillMaxWidth().height(44.dp).padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Spacer(Modifier.weight(1f))
            AmbButton("Close", onClose, Modifier.testTag("unlock-sheet-close"), compact = true, description = "Close (Escape)")
        }
        Box(Modifier.weight(1f).fillMaxWidth().background(colors.background).padding(20.dp), contentAlignment = Alignment.Center) {
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Unlock to sync", Modifier.semantics { heading() }.testTag("unlock-sheet-title"), color = colors.foreground, fontSize = AmbType.title2, fontWeight = FontWeight.Bold)
                    Text(
                        "Open and unlock Ambulando to manage settings. Nothing from your workspaces is shown while locked; unlocking lets Ambulando sign requests to your NStack as ${LinuxSession.shortNpub(identity.npub)}.",
                        color = colors.mutedForeground, fontSize = AmbType.footnote,
                    )
                    AmbTextField(
                        pin, { pin = it.filter(Char::isDigit).take(12) }, "PIN", Modifier.fillMaxWidth().testTag("unlock-sheet-pin"),
                        secret = true, numeric = true, focusRequester = field, onSubmit = unlock, minHeight = 42.dp, well = true,
                    )
                    state.notice?.let { NoticeBox(it, NoticeTone.Error, textTag = "unlock-sheet-notice") }
                    AmbButton(
                        if (state.working) "Unlocking…" else "Unlock", unlock, Modifier.testTag("unlock-sheet-submit"),
                        kind = AmbButtonKind.Primary, enabled = !state.working && pin.length >= 4, fill = true, large = true,
                    )
                }
            }
        }
    }
}
