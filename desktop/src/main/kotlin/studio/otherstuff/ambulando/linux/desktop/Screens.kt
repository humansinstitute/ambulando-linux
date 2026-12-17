package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Keymap
import studio.otherstuff.ambulando.linux.core.SectionCatalog
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.TextScale
import studio.otherstuff.ambulando.linux.core.ThemePreference

private val gap = Arrangement.spacedBy(16.dp)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.mutedForeground, fontSize = 13.sp)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.foreground, fontSize = 14.sp)
}

@Composable
fun HomeScreen(controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    val session by controller.sessionState.collectAsState()
    Column(verticalArrangement = gap) {
        ScreenTitle(session.activeWorkspace?.label ?: "Ambulando for Linux", focus.content, Modifier.testTag("screen-title"))
        Muted("Version ${controller.build.label}")
        controller.session?.let { account -> Notice(session, account) }
        val resume = session.resume
        if (resume != null && controller.session != null) {
            Panel(background = colors.infoBackground) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        if (resume.threadId != null) "Resume your thread in #${resume.channelLabel}" else "Resume #${resume.channelLabel}",
                        Modifier.weight(1f), color = colors.info, fontSize = 15.sp,
                    )
                    OutlinedButton(
                        onClick = {
                            controller.session.resume()
                            controller.dispatch(ShellCommand.Open(studio.otherstuff.ambulando.linux.core.Route.Section(AppSection.Chat)))
                        },
                        modifier = Modifier.testTag("resume-conversation"),
                    ) { Text("Resume") }
                    OutlinedButton(onClick = { controller.session.dismissResume() }) { Text("Not now") }
                }
            }
        }
        val active = session.activeWorkspace
        Panel(background = if (active == null) colors.infoBackground else null) {
            if (active == null) {
                Text("No workspace open", color = colors.info, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                Body("Add a workspace from the sidebar, or open one you have added. Chat is available; the other sections arrive in later builds.")
            } else {
                KeyValueRow("Workspace", active.label)
                KeyValueRow("Server", active.server)
                KeyValueRow("Sync", when {
                    session.sync.problem != null -> "problem: ${session.sync.problem}"
                    session.sync.active -> "updating"
                    else -> "up to date"
                })
                Spacer(Modifier.height(4.dp))
                Muted("Choose a channel in the sidebar to open Chat. Ctrl+Shift+L locks Ambulando; Ctrl+R refreshes.")
            }
        }
        SectionLabel("Keyboard")
        Panel {
            Keymap.shortcuts.take(6).forEach { shortcut ->
                KeyValueRow(shortcut.chords.joinToString(" or ") { it.label }, shortcut.description)
            }
            Spacer(Modifier.height(4.dp))
            Muted("All shortcuts are listed in Settings. Tab moves between controls; Enter or Space activates.")
        }
    }
}

@Composable
fun SectionScreen(section: AppSection, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Column(verticalArrangement = gap) {
        ScreenTitle(section.title, focus.content, Modifier.testTag("screen-title"))
        Muted(section.summary)
        Panel(background = colors.warningBackground) {
            Text(SectionCatalog.NOT_YET_AVAILABLE, color = colors.warning, fontSize = 15.sp, modifier = Modifier.testTag("section-status"))
            Spacer(Modifier.height(6.dp))
            Body("Planned in ${SectionCatalog.milestone(section)}. The Mac app is the reference for how this section will behave.")
        }
    }
}

@Composable
fun SettingsScreen(state: ShellState, controller: AppController, focus: FocusRegions) {
    val reading by controller.systemColorScheme.collectAsState()
    val prefs = state.preferences
    Column(verticalArrangement = gap) {
        ScreenTitle("Settings", focus.content, Modifier.testTag("screen-title"))

        SectionLabel("Appearance")
        Panel {
            Column(Modifier.selectableGroup()) {
                ThemePreference.entries.forEach { theme ->
                    Row(
                        Modifier.fillMaxWidth()
                            .selectable(selected = prefs.theme == theme, role = Role.RadioButton) { controller.dispatch(ShellCommand.SetTheme(theme)) }
                            .testTag("theme-${theme.name.lowercase()}")
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = prefs.theme == theme, onClick = null)
                        Body(theme.label, Modifier.padding(start = 8.dp))
                    }
                }
            }
            Muted("Desktop preference: ${reading?.detail ?: "checking"}")
        }

        SectionLabel("Text size")
        Panel {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { controller.dispatch(ShellCommand.TextSmaller) }) { Text("Smaller") }
                OutlinedButton(onClick = { controller.dispatch(ShellCommand.TextReset) }) { Text("Actual size") }
                OutlinedButton(onClick = { controller.dispatch(ShellCommand.TextLarger) }) { Text("Larger") }
                Body("${(TextScale.factor(prefs.textScaleStep) * 100).toInt()}%", Modifier.testTag("text-scale"))
            }
        }

        SectionLabel("Sections")
        Panel {
            listOf(AppSection.Chat, AppSection.Agents, AppSection.Context).forEach { section ->
                val visible = prefs.sections.isVisible(section)
                Row(
                    Modifier.fillMaxWidth()
                        .toggleable(value = visible, role = Role.Checkbox) { controller.dispatch(ShellCommand.SetSectionVisible(section, it)) }
                        .testTag("show-${section.storageKey}")
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(checked = visible, onCheckedChange = null)
                    Body("Show ${section.title}", Modifier.padding(start = 8.dp))
                }
            }
        }

        SectionLabel("Keyboard shortcuts")
        Panel {
            Keymap.shortcuts.forEach { shortcut ->
                KeyValueRow(shortcut.chords.joinToString(" or ") { it.label }, shortcut.description)
            }
        }

        val account by controller.sessionState.collectAsState()
        val npub = (account.identity as? studio.otherstuff.ambulando.linux.core.session.IdentityView.Unlocked)?.npub
            ?: (account.identity as? studio.otherstuff.ambulando.linux.core.session.IdentityView.Locked)?.npub
        if (controller.session != null && npub != null) {
            SectionLabel("Account")
            Panel {
                KeyValueRow("Account ID", studio.otherstuff.ambulando.linux.core.session.LinuxSession.shortNpub(npub))
                KeyValueRow("Key storage", "PIN-sealed vault; unlocked session in the desktop keyring")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { copyText(npub) }, Modifier.testTag("settings-copy-account")) { Text("Copy account ID") }
                    OutlinedButton(
                        onClick = { controller.dispatch(ShellCommand.Lock) },
                        enabled = account.unlocked,
                        modifier = Modifier.testTag("settings-lock"),
                    ) { Text("Lock (Ctrl+Shift+L)") }
                }
            }
        }

        SectionLabel("About")
        Panel {
            KeyValueRow("Version", controller.build.fullLabel)
        }
    }
}

@Composable
fun DiagnosticsScreen(controller: AppController, focus: FocusRegions) {
    val report by controller.diagnostics.collectAsState()
    Column(verticalArrangement = gap) {
        ScreenTitle("Diagnostics", focus.content, Modifier.testTag("screen-title"))
        Muted("Versions, platform and integration states only. No keys, messages or account identities are included.")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { controller.refreshDiagnostics() }, Modifier.testTag("diagnostics-refresh")) { Text("Refresh") }
            OutlinedButton(
                onClick = { report?.let { copyToClipboard(it.render()) } },
                enabled = report != null,
                modifier = Modifier.testTag("diagnostics-copy"),
            ) { Text("Copy report") }
        }
        val current = report
        if (current == null) {
            Muted("Gathering…")
        } else {
            current.sections.forEach { section ->
                SectionLabel(section.title)
                Panel {
                    section.entries.forEach { (key, value) -> KeyValueRow(key, value) }
                }
            }
        }
    }
}

/** Copies plain text to the desktop clipboard (X11 CLIPBOARD selection, also under XWayland). */
private fun copyToClipboard(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}
