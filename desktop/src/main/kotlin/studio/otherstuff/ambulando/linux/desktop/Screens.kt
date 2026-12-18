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

/**
 * Home for the workspace in front. The Mac's Home is the workspace Deck, which Linux does not have yet; this page keeps
 * the same header and card surfaces and shows what Linux has: the workspace, its sync, and a way back to the last
 * conversation.
 */
@Composable
fun HomeScreen(controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    val session by controller.sessionState.collectAsState()
    val active = session.activeWorkspace?.takeIf { session.unlocked }
    PageHeader(active?.label ?: if (controller.session == null) "Ambulando for Linux" else "Home", focus.content)
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 20.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(Modifier.widthIn(max = AmbMetrics.contentMaxWidth), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            controller.session?.let { account -> Notice(session, account) }
            val resume = session.resume
            if (resume != null && controller.session != null) {
                Panel(background = colors.accent) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            if (resume.threadId != null) "Resume your thread in #${resume.channelLabel}" else "Resume #${resume.channelLabel}",
                            Modifier.weight(1f), color = colors.accentForeground, fontSize = AmbType.body, fontWeight = FontWeight.SemiBold,
                        )
                        AmbButton(
                            "Resume",
                            {
                                controller.session.resume()
                                controller.dispatch(ShellCommand.Open(Route.Section(AppSection.Chat)))
                            },
                            Modifier.testTag("resume-conversation"), kind = AmbButtonKind.Primary, compact = true,
                        )
                        AmbButton("Not now", { controller.session.dismissResume() }, kind = AmbButtonKind.Ghost, compact = true)
                    }
                }
            }
            if (active == null) {
                EmptyState(
                    Icons.Outlined.ViewSidebar, "No workspace open",
                    if (controller.session == null) "Ambulando for Linux ${controller.build.label}. Sign-in is not available in this build."
                    else "Open a workspace from the workspace menu at the foot of the sidebar, or add one.",
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Workspace")
                    Panel {
                        KeyValueRow("Workspace", active.label)
                        KeyValueRow("Server", active.server)
                        KeyValueRow("Sync", when {
                            session.sync.problem != null -> "problem: ${session.sync.problem}"
                            session.sync.active -> "updating"
                            else -> "up to date"
                        })
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SectionLabel("Channels")
                    val unread = session.navigation.groups.flatMap { it.channels }.filter { it.unread }
                    Panel(padding = 6.dp) {
                        if (unread.isEmpty()) {
                            Muted("Nothing unread. Open a scope in the sidebar to choose a channel, or press Ctrl+K.", Modifier.padding(10.dp))
                        } else {
                            unread.take(8).forEach { channel ->
                                SidebarRow("# ${channel.label}", false, { controller.openChannel(channel.id) }, unread = true, modifier = Modifier.testTag("home-unread-${channel.id}"))
                            }
                        }
                    }
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Keyboard")
                Panel {
                    Keymap.shortcuts.take(6).forEach { shortcut ->
                        KeyValueRow(shortcut.description, shortcut.chords.joinToString(" or ") { it.label })
                    }
                    Spacer(Modifier.height(6.dp))
                    Muted("All shortcuts are listed in Settings › Keyboard. Tab moves between controls; Enter or Space activates.")
                }
            }
        }
    }
}

/** A section that Linux does not have yet: its header and the Mac's unavailable state, saying when it arrives. */
@Composable
fun SectionScreen(section: AppSection, focus: FocusRegions) {
    PageHeader(section.title, focus.content)
    EmptyState(section.icon(), SectionCatalog.NOT_YET_AVAILABLE, "${section.summary}. Planned in ${SectionCatalog.milestone(section)}.", titleTag = "section-status")
}

private enum class SettingsPane(val title: String, val icon: ImageVector, val group: String) {
    Appearance("Appearance", Icons.Outlined.Palette, "Personal"),
    Navigation("Navigation", Icons.Outlined.ViewSidebar, "Personal"),
    Identity("Identity", Icons.Outlined.Key, "Personal"),
    Keyboard("Keyboard", Icons.Outlined.Keyboard, "System"),
    About("About", Icons.Outlined.Info, "System"),
}

/**
 * Settings, laid out as the Mac's settings window: categories on the left (Personal, System), the chosen pane on the
 * right with its title and grouped cards. [standalone] is the signed-out window, where it sits in the onboarding column.
 */
@Composable
fun SettingsScreen(state: ShellState, controller: AppController, focus: FocusRegions, standalone: Boolean = false) {
    val colors = LocalAmbColors.current
    var pane by rememberSaveable { mutableStateOf(SettingsPane.Appearance) }
    Row(Modifier.let { if (standalone) it.fillMaxWidth().height(640.dp) else it.fillMaxSize() }.testTag("settings")) {
        Column(
            Modifier.width(if (standalone) 180.dp else 240.dp).fillMaxHeight().background(colors.card)
                .verticalScroll(rememberScrollState()).padding(10.dp).selectableGroup(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SettingsPane.entries.groupBy { it.group }.forEach { (group, panes) ->
                SidebarHeading(group, Modifier.padding(top = 8.dp))
                panes.forEach { p ->
                    SidebarRow(p.title, pane == p, { pane = p }, icon = p.icon, weight = FontWeight.Normal, modifier = Modifier.testTag("settings-pane-${p.name.lowercase()}"))
                }
            }
        }
        VerticalDivider(color = colors.border)
        Column(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 18.dp)) {
            ScreenTitle(pane.title, focus.content, Modifier.testTag("screen-title"), size = AmbType.title2)
            Spacer(Modifier.height(16.dp))
            Column(Modifier.widthIn(max = 600.dp).padding(start = if (standalone) 0.dp else 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                    SettingsPane.About -> {
                        SectionLabel("About")
                        Panel {
                            KeyValueRow("Version", controller.build.fullLabel)
                            KeyValueRow("Platform", "Linux (Compose Desktop)")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AmbButton("Diagnostics", { controller.dispatch(ShellCommand.Open(Route.Diagnostics)) }, Modifier.testTag("settings-diagnostics"))
                        }
                    }
                }
            }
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
    Muted("Desktop preference: ${reading?.detail ?: "checking"}")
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
            .border(if (selected || focused) 2.dp else 1.dp, if (selected || focused) colors.primary else if (hovered) colors.borderStrong else colors.border, shape)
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
