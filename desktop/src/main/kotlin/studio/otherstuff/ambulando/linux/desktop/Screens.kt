package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Keyboard
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.Lan
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SettingsSuggest
import androidx.compose.ui.semantics.heading
import studio.otherstuff.ambulando.linux.core.Destination
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.integration.SystemColorScheme
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Keymap
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.SectionCatalog
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.TextScale
import studio.otherstuff.ambulando.linux.core.ThemePreference
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.callout)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.foreground, fontSize = AmbType.body)
}

/** The icon each section uses in its header and empty state (Android Outlined glyphs for the Mac's symbols). */
internal fun AppSection.icon(): ImageVector = when (this) {
    AppSection.Deck -> Icons.Outlined.ViewQuilt
    AppSection.Chat -> Icons.Outlined.Forum
    AppSection.Tasks -> Icons.Outlined.Checklist
    AppSection.Artefacts -> Icons.Outlined.Description
    AppSection.Files -> Icons.Outlined.Folder
    AppSection.Agents -> Icons.Outlined.AutoAwesome
    AppSection.Context -> Icons.Outlined.AccountTree
    AppSection.Apps -> Icons.Outlined.GridView
}

/** Mac greeting by hour: morning to 11:59, afternoon to 17:59, evening after. */
internal fun greeting(hour: Int): String = when {
    hour < 12 -> "Good morning"
    hour < 18 -> "Good afternoon"
    else -> "Good evening"
}

/**
 * Home with no workspace open (the Deck needs one): the way to open or add a workspace, and a conversation left open
 * in an earlier run.
 */
@Composable
fun NoWorkspaceScreen(controller: AppController, focus: FocusRegions) {
    val session by controller.sessionState.collectAsState()
    val account = controller.session
    PagedScreen {
        account?.let { Notice(session, it) }
        EmptyState(
            Icons.Outlined.ViewSidebar,
            if (account == null) "Ambulando for Linux" else "No workspace open",
            if (account == null) "Ambulando for Linux ${controller.build.label}. Sign-in is not available in this build."
            else "Open a workspace from the workspace menu at the foot of the sidebar, or add one.",
            titleTag = "screen-title", focusRequester = focus.content,
        ) {
            if (account != null && session.unlocked) {
                Spacer(Modifier.height(6.dp))
                AmbButton("Add a workspace", { controller.dispatch(ShellCommand.Open(Route.AddWorkspace)) }, Modifier.testTag("home-add-workspace"), kind = AmbButtonKind.Primary)
            }
        }
    }
}

/** A section that Linux does not have yet: the Mac's unavailable state, saying where it is available. */
@Composable
fun SectionScreen(section: AppSection, focus: FocusRegions) {
    EmptyState(
        section.icon(), section.title,
        "${section.summary} are on the Mac and Android apps. They are not in this Linux build yet.",
        Modifier.padding(top = 48.dp), titleTag = "screen-title", focusRequester = focus.content,
    ) { UnavailableTag() }
}

/** The plain status line under an unavailable page's title. */
@Composable
private fun UnavailableTag() {
    Text(
        SectionCatalog.NOT_YET_AVAILABLE,
        Modifier.background(LocalAmbColors.current.muted, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 3.dp).testTag("section-status"),
        color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Medium,
    )
}

/**
 * A sidebar destination (Inbox, Goals, Routines, the Solo pages, Manage scopes). Manage scopes lists the workspace's
 * scopes read-only from the local store; the others are not in this Linux build and say so.
 */
@Composable
fun PlaceScreen(destination: Destination, state: SessionState, controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    if (destination == Destination.ManageScopes && state.unlocked && state.activeWorkspace != null) {
        PagedScreen {
            ScreenTitle("Manage scopes", focus.content, Modifier.testTag("screen-title"), size = AmbType.title2)
            Spacer(Modifier.height(6.dp))
            Muted("Scopes and their channels in ${state.activeWorkspace?.label}. Creating, renaming and archiving scopes and channels is not in this Linux build yet; use the Mac or Android app.")
            Spacer(Modifier.height(16.dp))
            val scopes = state.navigation.groups
            if (!state.navigation.loaded) Muted("Loading scopes…")
            else if (scopes.isEmpty()) Muted("No scopes in this workspace yet.")
            else Panel(padding = 6.dp) {
                scopes.forEachIndexed { i, scope ->
                    if (i > 0) HorizontalDivider(color = colors.border)
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 9.dp).testTag("manage-scope-${scope.id}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Body(scope.name, Modifier.weight(1f))
                        Muted(if (scope.channels.size == 1) "1 channel" else "${scope.channels.size} channels")
                    }
                }
            }
        }
        return
    }
    val what = when (destination) {
        Destination.Inbox -> "Your personal Inbox"
        Destination.Goals -> "Goals"
        Destination.Routines -> "Routines"
        Destination.ChiefOfStaff -> "Chief of Staff"
        Destination.NoteToSelf -> "Note to self"
        Destination.Topics -> "Topics"
        Destination.ManageScopes -> "Scope management"
    }
    val verb = if (destination == Destination.Inbox || destination == Destination.Goals || destination == Destination.Routines || destination == Destination.Topics) "are" else "is"
    EmptyState(
        destination.icon(), destination.title,
        "$what $verb on the Mac and Android apps. ${if (verb == "are") "They are" else "It is"} not in this Linux build yet.",
        Modifier.padding(top = 48.dp), titleTag = "screen-title", focusRequester = focus.content,
    ) {
        UnavailableTag()
        Spacer(Modifier.height(6.dp))
        AmbButton("Go to Chat", { controller.selectSection(AppSection.Chat) }, Modifier.testTag("place-go-chat"))
    }
}

/** Mac `SettingsView.Page`, the ones Linux has: name, glyph, group and search terms. */
private enum class SettingsPane(val title: String, val icon: ImageVector, val group: String, val terms: String) {
    Appearance("Appearance", Icons.Outlined.Palette, "Personal", "theme light dark system text size zoom"),
    Navigation("Navigation", Icons.Outlined.ViewSidebar, "Personal", "sections chat context sidebar tabs"),
    Identity("Identity", Icons.Outlined.Key, "Personal", "lock public key npub account"),
    Keyboard("Keyboard", Icons.Outlined.Keyboard, "Personal", "shortcuts keys"),
    Workspace("Manage Workspace", Icons.Outlined.Groups, "Workspace", "workspaces server open"),
    Connection("Connection", Icons.Outlined.Lan, "System", "tower nstack server connect add workspace"),
    Advanced("Advanced", Icons.Outlined.SettingsSuggest, "System", "diagnostics report sync errors"),
    About("About", Icons.Outlined.Info, "System", "version platform build"),
}

/** Mac settings pages not in this Linux build yet, named in the index so their absence is plain. */
private const val SETTINGS_NOT_ON_LINUX = "Profile, Notifications, Documents, Usage & Billing, Attention and Agents settings are on the Mac and Android apps."

/**
 * Settings, as the Mac's Settings window: an index on the left (Search settings; Personal, Workspace and System), the
 * chosen page on the right with its title and grouped cards. [standalone] is the signed-out window, where it sits in
 * the onboarding column.
 */
@Composable
fun SettingsScreen(state: ShellState, controller: AppController, focus: FocusRegions, standalone: Boolean = false) {
    val colors = LocalAmbColors.current
    var pane by rememberSaveable { mutableStateOf(SettingsPane.Appearance) }
    var search by remember { mutableStateOf("") }
    val query = search.trim()
    val matches = SettingsPane.entries.filter { query.isEmpty() || "${it.group} ${it.title} ${it.terms}".contains(query, ignoreCase = true) }
    if (pane !in matches) matches.firstOrNull()?.let { pane = it }
    Row(Modifier.let { if (standalone) it.fillMaxWidth().height(640.dp) else it.fillMaxSize() }.testTag("settings")) {
        Column(Modifier.width(if (standalone) 200.dp else 230.dp).fillMaxHeight().background(colors.background)) {
            AmbTextField(
                search, { search = it }, "Search settings",
                Modifier.padding(12.dp).fillMaxWidth().testTag("settings-search"),
                leading = { androidx.compose.material3.Icon(Icons.Outlined.Search, null, Modifier.size(14.dp), tint = colors.mutedForeground) },
                outline = colors.border, minHeight = 32.dp, fontSize = AmbType.callout,
                onSubmit = { matches.firstOrNull()?.let { pane = it } },
            )
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(start = 10.dp, end = 10.dp, bottom = 12.dp).selectableGroup(),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                if (matches.isEmpty()) Muted("No matching settings", Modifier.padding(10.dp))
                listOf("Personal", "Workspace", "System").forEach { group ->
                    val items = matches.filter { it.group == group }
                    if (items.isNotEmpty()) {
                        Text(
                            group, Modifier.padding(start = 10.dp, top = 12.dp).semantics { heading() },
                            color = colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Bold,
                        )
                        items.forEach { p -> SettingsPageRow(p, pane == p) { pane = p } }
                    }
                }
                Text(SETTINGS_NOT_ON_LINUX, Modifier.padding(start = 10.dp, end = 6.dp, top = 16.dp).testTag("settings-not-on-linux"), color = colors.faint, fontSize = AmbType.caption)
            }
        }
        VerticalDivider(color = colors.border)
        Column(Modifier.weight(1f).fillMaxHeight().background(colors.deckPage).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 18.dp)) {
            ScreenTitle(pane.title, focus.content, Modifier.testTag("screen-title"), size = AmbType.title2)
            Spacer(Modifier.height(16.dp))
            Column(Modifier.widthIn(max = 600.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (pane) {
                    SettingsPane.Appearance -> AppearancePane(state, controller)
                    SettingsPane.Navigation -> NavigationPane(state, controller)
                    SettingsPane.Identity -> IdentityPane(controller)
                    SettingsPane.Keyboard -> {
                        SectionLabel("Keyboard shortcuts")
                        Panel {
                            Keymap.shortcuts.forEach { shortcut ->
                                KeyValueRow(shortcut.description, shortcut.chords.joinToString(" or ") { it.label })
                            }
                        }
                    }
                    SettingsPane.Workspace -> WorkspacePane(controller)
                    SettingsPane.Connection -> ConnectionPane(controller)
                    SettingsPane.Advanced -> {
                        SectionLabel("Diagnostics")
                        Panel {
                            Muted("Versions, platform and integration states, for a support request. No keys, messages or account identities are included.")
                            Spacer(Modifier.height(8.dp))
                            AmbButton("Open Diagnostics", { controller.dispatch(ShellCommand.Open(Route.Diagnostics)) }, Modifier.testTag("settings-diagnostics"), compact = true, description = "Open Diagnostics (Ctrl+Shift+D)")
                        }
                    }
                    SettingsPane.About -> {
                        SectionLabel("About")
                        Panel {
                            KeyValueRow("Version", controller.build.fullLabel)
                            KeyValueRow("Platform", "Linux")
                        }
                    }
                }
            }
        }
    }
}

/** A Mac settings index row: glyph and name, the selected one on the selected fill in the accent ink. */
@Composable
private fun SettingsPageRow(pane: SettingsPane, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(8.dp)
    val ink = if (selected) colors.primaryText else colors.foreground
    Row(
        Modifier.fillMaxWidth()
            .background(if (selected) colors.selectedFill else if (hovered) colors.hoverFill else androidx.compose.ui.graphics.Color.Transparent, shape)
            .focusOutline(focused, shape)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = pane.title }
            .testTag("settings-pane-${pane.name.lowercase()}")
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        androidx.compose.material3.Icon(pane.icon, null, Modifier.size(15.dp), tint = ink)
        Text(pane.title, color = ink, fontSize = AmbType.body, maxLines = 1)
    }
}

/** Mac "Manage Workspace", the part Linux has: the workspaces on this computer and which is open. */
@Composable
private fun WorkspacePane(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val colors = LocalAmbColors.current
    SectionLabel("Workspaces on this computer")
    if (!session.unlocked || session.workspaces.isEmpty()) {
        Panel { Muted(if (!session.unlocked) "Unlock to see your workspaces." else "No workspaces yet. Add one under Connection.") }
    } else {
        Panel(padding = 6.dp) {
            session.workspaces.forEachIndexed { i, w ->
                if (i > 0) HorizontalDivider(color = colors.border)
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp).testTag("settings-workspace-${w.workspaceId}"), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Body(w.label)
                        Muted(w.server)
                    }
                    Muted(when {
                        w.accessRemoved -> "Access removed"
                        w.id == session.activeWorkspaceId -> "Open"
                        !w.enabled -> "Paused"
                        else -> "Syncing"
                    })
                }
            }
        }
    }
    Muted("Members, permissions, groups and invitations are managed in the Mac and Android apps.")
}

/** Mac "Connection": the NStack servers this account is connected to, and adding a workspace. */
@Composable
private fun ConnectionPane(controller: AppController) {
    val session by controller.sessionState.collectAsState()
    val colors = LocalAmbColors.current
    SectionLabel("Servers")
    Panel(padding = 6.dp) {
        if (session.connections.isEmpty()) Muted(if (session.unlocked) "Not connected to a server yet." else "Unlock to see your connections.", Modifier.padding(10.dp))
        session.connections.forEachIndexed { i, c ->
            if (i > 0) HorizontalDivider(color = colors.border)
            Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Body(c.server, Modifier.weight(1f))
                Muted(c.origin)
            }
        }
    }
    if (controller.session != null && session.unlocked) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmbButton("Add a workspace", { controller.dispatch(ShellCommand.Open(Route.AddWorkspace)) }, Modifier.testTag("settings-add-workspace"), compact = true)
            AmbButton("Refresh", { controller.dispatch(ShellCommand.RefreshData) }, Modifier.testTag("settings-refresh"), compact = true, description = "Refresh (Ctrl+R)")
        }
    }
}

@Composable
private fun AppearancePane(state: ShellState, controller: AppController) {
    val reading by controller.systemColorScheme.collectAsState()
    val prefs = state.preferences
    SectionLabel("Theme")
    Panel(padding = 8.dp) {
        Row(Modifier.selectableGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ThemePreference.entries.forEach { theme ->
                ThemeCard(theme, prefs.theme == theme, Modifier.weight(1f)) { controller.dispatch(ShellCommand.SetTheme(theme)) }
            }
        }
    }
    Muted(
        when (reading?.scheme) {
            SystemColorScheme.Dark -> "System is currently Dark."
            SystemColorScheme.Light -> "System is currently Light."
            SystemColorScheme.NoPreference -> "The desktop has no light or dark preference; System uses Light."
            SystemColorScheme.Unknown -> "The desktop's light or dark preference could not be read; System uses Light."
            null -> "Checking the desktop's light or dark preference…"
        },
        Modifier.testTag("system-scheme"),
    )
    Spacer(Modifier.height(10.dp))
    SectionLabel("Text size")
    Panel(padding = 10.dp) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Body("${(TextScale.factor(prefs.textScaleStep) * 100).toInt()}%", Modifier.weight(1f).testTag("text-scale"))
            AmbButton("Smaller", { controller.dispatch(ShellCommand.TextSmaller) }, compact = true, description = "Smaller text (Ctrl+Minus)")
            AmbButton("Reset", { controller.dispatch(ShellCommand.TextReset) }, compact = true, enabled = prefs.textScaleStep != 0, description = "Actual size (Ctrl+0)")
            AmbButton("Larger", { controller.dispatch(ShellCommand.TextLarger) }, compact = true, description = "Larger text (Ctrl+Plus)")
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp), color = LocalAmbColors.current.border)
        Muted("Changes apply immediately.")
    }
}

/** Mac's theme choice: a small preview card with "Aa", an accent bar and the theme's name; an accent ring when chosen. */
@Composable
private fun ThemeCard(theme: ThemePreference, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusPanel)
    val preview = when (theme) {
        ThemePreference.Light -> LightAmbColors
        ThemePreference.Dark -> DarkAmbColors
        else -> colors
    }
    Column(
        modifier
            .border(if (selected || (focused && LocalFocusVisible.current)) 2.dp else 1.dp, if (selected || (focused && LocalFocusVisible.current)) colors.primary else if (hovered) colors.borderStrong else colors.border, shape)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = "${theme.label} theme" }
            .testTag("theme-${theme.name.lowercase()}")
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().height(70.dp).background(preview.background, RoundedCornerShape(AmbMetrics.radiusControl))
                .border(1.dp, preview.border, RoundedCornerShape(AmbMetrics.radiusControl)).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.width(18.dp).fillMaxHeight().background(preview.muted, RoundedCornerShape(3.dp)))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Aa", color = preview.foreground, fontSize = AmbType.title3, fontWeight = FontWeight.Bold)
                Box(Modifier.fillMaxWidth().height(4.dp).background(preview.primary, RoundedCornerShape(2.dp)))
                Box(Modifier.fillMaxWidth(0.8f).height(4.dp).background(preview.selectedFill, RoundedCornerShape(2.dp)))
            }
        }
        Text(theme.label, color = colors.foreground, fontSize = AmbType.callout)
    }
}

@Composable
private fun NavigationPane(state: ShellState, controller: AppController) {
    val colors = LocalAmbColors.current
    val prefs = state.preferences
    SectionLabel("Section tabs")
    Panel(padding = 6.dp) {
        listOf(AppSection.Chat, AppSection.Context).forEachIndexed { i, section ->
            if (i > 0) HorizontalDivider(color = colors.border)
            val visible = prefs.sections.isVisible(section)
            Row(
                Modifier.fillMaxWidth()
                    .toggleable(value = visible, role = Role.Switch) { controller.dispatch(ShellCommand.SetSectionVisible(section, it)) }
                    .testTag("show-${section.storageKey}")
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Body("Show ${section.title}", Modifier.weight(1f))
                Switch(
                    checked = visible, onCheckedChange = null,
                    colors = SwitchDefaults.colors(checkedTrackColor = colors.primaryButton, checkedThumbColor = colors.primaryForeground, uncheckedTrackColor = colors.muted, uncheckedBorderColor = colors.borderStrong, uncheckedThumbColor = colors.mutedForeground),
                )
            }
        }
    }
    Muted("Apps and Agents are always in the sidebar, as on the Mac. Ctrl+1 to Ctrl+9 open the tabs in order.")
}

@Composable
private fun IdentityPane(controller: AppController) {
    val account by controller.sessionState.collectAsState()
    val npub = (account.identity as? IdentityView.Unlocked)?.npub ?: (account.identity as? IdentityView.Locked)?.npub
    SectionLabel("Account")
    if (controller.session == null || npub == null) {
        Panel { Muted("No identity on this computer yet.") }
        return
    }
    Panel {
        KeyValueRow("Account ID", LinuxSession.shortNpub(npub))
        KeyValueRow("Key storage", "PIN-sealed vault; unlocked session in the desktop keyring")
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmbButton("Copy account ID", { copyText(npub) }, Modifier.testTag("settings-copy-account"), compact = true)
            AmbButton(
                "Lock", { controller.dispatch(ShellCommand.Lock) }, Modifier.testTag("settings-lock"),
                compact = true, enabled = account.unlocked, description = "Lock (Ctrl+Shift+L)",
            )
        }
    }
}

@Composable
fun DiagnosticsScreen(controller: AppController, focus: FocusRegions) {
    val report by controller.diagnostics.collectAsState()
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ScreenTitle("Diagnostics", focus.content, Modifier.weight(1f).testTag("screen-title"))
            AmbButton("Refresh", { controller.refreshDiagnostics() }, Modifier.testTag("diagnostics-refresh"), compact = true)
            AmbButton(
                "Copy report", { report?.let { copyToClipboard(it.render()) } }, Modifier.testTag("diagnostics-copy"),
                compact = true, enabled = report != null,
            )
        }
        Muted("Versions, platform and integration states only. No keys, messages or account identities are included.")
        val current = report
        if (current == null) {
            Muted("Gathering…")
        } else {
            current.sections.forEach { section ->
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SectionLabel(section.title)
                    Panel {
                        section.entries.forEach { (key, value) -> KeyValueRow(key, value) }
                    }
                }
            }
        }
    }
}

/** Copies plain text to the desktop clipboard (X11 CLIPBOARD selection, also under XWayland). */
private fun copyToClipboard(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}
