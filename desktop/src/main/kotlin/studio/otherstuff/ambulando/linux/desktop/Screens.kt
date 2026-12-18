package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.ViewQuilt
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.size
import studio.otherstuff.ambulando.linux.core.Destination
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.SectionCatalog
import studio.otherstuff.ambulando.linux.core.ShellCommand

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
