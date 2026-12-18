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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.session.ConnectView
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.KeyringView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection

/*
 * Identity, lock and connection screens, laid out as the Mac's (`native-ip` `Views/IdentityViews.swift`,
 * `Views/ConnectView.swift`): the brand header above one card, fields on the muted fill, a full-width primary button.
 */

/** Mac identity form wells are about 42 pt tall. */
private val FORM_FIELD_HEIGHT = 42.dp

private const val MOTTO = "Solvitur ambulando — it is solved by walking."

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier, center: Boolean = false) {
    Text(
        text, modifier, color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.footnote,
        textAlign = if (center) TextAlign.Center else TextAlign.Start,
    )
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.foreground, fontSize = AmbType.body)
}

/** The session's notice (a failed import, a wrong PIN, a refused connection) in the Mac's error palette. */
@Composable
fun Notice(state: SessionState, session: LinuxSession) {
    val notice = state.notice ?: return
    NoticeBox(notice, NoticeTone.Error, Modifier.testTag("session-notice-box"), textTag = "session-notice") {
        AmbButton("Dismiss", { session.clearNotice() }, compact = true)
    }
}

/**
 * First run: import an existing Nostr key and seal it with a PIN (Mac `ImportIdentityView`). The key is stored only
 * through the desktop keyring. Enter in the last field imports.
 */
@Composable
fun ImportIdentityScreen(state: SessionState, session: LinuxSession, focus: FocusRegions) {
    var nsec by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val keyringDown = state.keyring as? KeyringView.Unavailable
    val ready = !state.working && nsec.isNotBlank() && pin.length >= 4 && confirm.isNotEmpty()
    val submit = {
        if (ready) {
            session.importIdentity(nsec, pin, confirm)
            nsec = ""; pin = ""; confirm = ""
        }
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        BrandHeader(MOTTO, Modifier.padding(top = 32.dp))
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ScreenTitle("Import your identity", focus.content, Modifier.testTag("screen-title"))
                Muted("Paste the nsec you use with Ambulando. It is encrypted on this computer with your PIN, kept in your desktop keyring (Secret Service), and never leaves this app.")
                if (keyringDown != null) {
                    NoticeBox("The desktop keyring is not available: ${keyringDown.reason} Ambulando does not store keys anywhere else. Start GNOME Keyring or another Secret Service provider, then try again.", NoticeTone.Warning, Modifier.testTag("keyring-unavailable"))
                }
                AmbTextField(nsec, { nsec = it }, "nsec1…", Modifier.fillMaxWidth().testTag("identity-nsec"), secret = true, monospace = true, focusRequester = first, onSubmit = submit, minHeight = FORM_FIELD_HEIGHT, well = true)
                AmbTextField(pin, { pin = it.filter(Char::isDigit).take(12) }, "PIN (4–12 digits)", Modifier.fillMaxWidth().testTag("identity-pin"), secret = true, numeric = true, onSubmit = submit, minHeight = FORM_FIELD_HEIGHT, well = true)
                AmbTextField(confirm, { confirm = it.filter(Char::isDigit).take(12) }, "Confirm PIN", Modifier.fillMaxWidth().testTag("identity-confirm"), secret = true, numeric = true, onSubmit = submit, minHeight = FORM_FIELD_HEIGHT, well = true)
                // Mac `ImportIdentityView`: the error sits after the fields, just above the button.
                Notice(state, session)
                AmbButton(
                    if (state.working) "Importing…" else "Import and encrypt", submit, Modifier.testTag("identity-import"),
                    kind = AmbButtonKind.Primary, enabled = ready, fill = true, large = true,
                )
                Muted("Creating a new identity and importing an encrypted backup (ncryptsec) are not available on Linux yet.")
            }
        }
    }
}

/**
 * Full-screen unlock whenever an existing identity is locked (Mac `LockScreen`). The PIN field is focused at once; a
 * wrong PIN says so and keeps the field ready for another try. Nothing of the workspace is shown behind it.
 */
@Composable
fun UnlockScreen(identity: IdentityView.Locked, state: SessionState, session: LinuxSession, focus: FocusRegions, sheetOpen: Boolean = false) {
    var pin by remember { mutableStateOf("") }
    val colors = LocalAmbColors.current
    val field = remember { FocusRequester() }
    // Focused on appear, and again when the unlock sheet over it closes, so typing and shortcuts reach the window.
    LaunchedEffect(sheetOpen) { if (!sheetOpen) runCatching { field.requestFocus() } }
    val unlock = { if (!state.working && pin.length >= 4) { session.unlock(pin); pin = "" } }
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(28.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PassageMark(88.dp)
            Text("Ambulando", color = colors.foreground, fontSize = AmbType.largeTitle, fontWeight = FontWeight.SemiBold)
            ScreenTitle("Locked", focus.content, Modifier.testTag("screen-title"), size = AmbType.headline)
            MonoText(LinuxSession.shortNpub(identity.npub), colors.mutedForeground, AmbType.callout, Modifier.testTag("lock-npub"))
        }
        Column(Modifier.widthIn(max = 360.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AmbTextField(
                pin, { pin = it.filter(Char::isDigit).take(12) }, "PIN", Modifier.fillMaxWidth().testTag("unlock-pin"),
                secret = true, numeric = true, centered = true, fontSize = AmbType.title3, focusRequester = field, onSubmit = unlock, minHeight = 44.dp,
            )
            Notice(state, session)
            AmbButton(
                if (state.working) "Unlocking…" else "Unlock", unlock, Modifier.testTag("unlock-submit"),
                kind = AmbButtonKind.Primary, enabled = !state.working && pin.length >= 4, fill = true, large = true,
            )
            Muted("Enter your PIN to open your workspaces. Ambulando stays unlocked on this computer until you choose Lock (Ctrl+Shift+L).", center = true)
        }
    }
}

/** The identity is on this computer but cannot be read now (Mac `IdentityUnavailableView`). Nothing is replaced. */
@Composable
fun IdentityUnavailableScreen(view: IdentityView.Unavailable, state: SessionState, session: LinuxSession, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxWidth().padding(top = 48.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PassageMark(88.dp)
            Text("Ambulando", color = colors.foreground, fontSize = AmbType.largeTitle, fontWeight = FontWeight.SemiBold)
            ScreenTitle("Your identity is on this computer", focus.content, Modifier.testTag("screen-title"), size = AmbType.headline)
        }
        Column(Modifier.widthIn(max = 360.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(view.reason, color = colors.foreground, fontSize = AmbType.callout, textAlign = TextAlign.Center)
            Notice(state, session)
            AmbButton("Try again", { session.start() }, Modifier.testTag("identity-retry"), kind = AmbButtonKind.Primary, fill = true)
            Muted("If your desktop keyring is locked, unlock it and try again. Nothing has been replaced or removed.", center = true)
        }
    }
}

/**
 * Connect an NStack and choose a workspace (Mac `ConnectView` / `AddWorkspaceView`). With [onboarding] it stands alone
 * in the window under the brand header, as on the Mac before the first workspace; otherwise it is a page in the shell.
 * Linux accepts an NStack address; connection codes and QR images are not supported yet.
 */
@Composable
fun AddWorkspaceScreen(state: SessionState, session: LinuxSession, focus: FocusRegions, onboarding: Boolean = false) {
    var address by remember { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(20.dp)) {
        if (onboarding) {
            val npub = (state.identity as? IdentityView.Unlocked)?.npub
            BrandHeader(npub?.let { "Signed in as ${LinuxSession.shortNpub(it)}" } ?: MOTTO, Modifier.padding(top = 32.dp))
        }
        Panel {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ScreenTitle("Add a workspace", focus.content, Modifier.testTag("screen-title"))
                Notice(state, session)
                when (val connect = state.connect) {
                    is ConnectView.Checking -> Body("Checking ${LinuxSession.serverName(connect.origin)}…", Modifier.testTag("connect-checking"))
                    is ConnectView.NoWorkspaces -> {
                        Body("You're connected to ${connect.server}, but your account (${LinuxSession.shortNpub(connect.accountNpub)}) isn't in any workspace yet. Ask the NStack admin to add you.", Modifier.testTag("connect-empty"))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AmbButton("Copy my account ID", { copyText(connect.accountNpub) }, Modifier.testTag("copy-account"))
                            AmbButton("Check again", { session.checkAgain(connect.connectionId) }, Modifier.testTag("check-again"), enabled = !state.working)
                            AmbButton("Back", { session.dismissConnect() }, kind = AmbButtonKind.Ghost)
                        }
                    }
                    is ConnectView.Connected -> {
                        Muted("Choose a workspace on ${connect.server}")
                        WorkspaceChoices(state, session, connect.connectionId)
                    }
                    else -> {
                        Muted("Enter the address of your NStack. Your account must already have access to a workspace there.")
                        val go = { if (!state.working && address.isNotBlank()) session.connect(address) }
                        AmbTextField(address, { address = it.trim() }, "https://your-nstack.example", Modifier.fillMaxWidth().testTag("connect-address"), onSubmit = go, minHeight = FORM_FIELD_HEIGHT, well = true)
                        // Mac `AddWorkspaceView`: bordered "Paste from clipboard" and "Choose QR image…" under the field.
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            AmbButton(
                                "Paste from clipboard", { pastedText()?.let { address = it.trim() } }, Modifier.testTag("connect-paste"),
                                compact = true, enabled = !state.working,
                            )
                            UnavailableControl("Choose QR image…", QR_NOT_ON_LINUX, "connect-qr") {
                                Text(
                                    "Choose QR image…",
                                    Modifier.background(LocalAmbColors.current.muted, RoundedCornerShape(AmbMetrics.radiusControl))
                                        .border(1.dp, LocalAmbColors.current.borderStrong.copy(alpha = DISABLED_ALPHA), RoundedCornerShape(AmbMetrics.radiusControl))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    color = LocalAmbColors.current.foreground.copy(alpha = DISABLED_ALPHA), fontSize = AmbType.callout, fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                        (state.connect as? ConnectView.Failed)?.let { failed ->
                            NoticeBox("Could not connect to ${LinuxSession.serverName(failed.origin)}: ${failed.message}", NoticeTone.Warning, Modifier.testTag("connect-failed"))
                        }
                        AmbButton("Continue", go, Modifier.testTag("connect-continue"), kind = AmbButtonKind.Primary, enabled = !state.working && address.isNotBlank(), fill = true, large = true)
                        Muted("Connection codes, QR images and FIPS routes are not supported on Linux yet; enter the address.")
                    }
                }
            }
        }
        if (state.workspaces.isNotEmpty() && state.connect !is ConnectView.Connected) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SectionLabel("Workspaces on this computer")
                WorkspaceChoices(state, session, connectionId = null)
            }
        }
    }
}

@Composable
private fun WorkspaceChoices(state: SessionState, session: LinuxSession, connectionId: String?) {
    Panel(padding = 6.dp) {
        state.workspaces.filter { connectionId == null || it.connectionId == connectionId }.forEach { w ->
            Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                WorkspaceAvatar(w.label, 32.dp)
                Column(Modifier.weight(1f)) {
                    Text(w.label, color = LocalAmbColors.current.foreground, fontSize = AmbType.body, fontWeight = FontWeight.SemiBold)
                    Muted(w.server + when {
                        w.accessRemoved -> " · no longer available to you"
                        w.id == state.activeWorkspaceId -> " · open"
                        w.enabled -> " · syncing on this computer"
                        else -> ""
                    })
                }
                AmbButton(
                    "Open", { session.openWorkspace(w.id) },
                    Modifier.testTag("open-workspace-${w.workspaceId}").semantics { contentDescription = "Open ${w.label}" },
                    kind = AmbButtonKind.Primary, compact = true,
                    enabled = !state.working && !w.accessRemoved && w.id != state.activeWorkspaceId,
                    description = "Open ${w.label}",
                )
            }
        }
    }
}

internal fun copyText(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}

/** Plain text on the desktop clipboard, or null when there is none or it cannot be read. */
internal fun pastedText(): String? = runCatching {
    Toolkit.getDefaultToolkit().systemClipboard.getData(DataFlavor.stringFlavor) as? String
}.getOrNull()?.takeIf { it.isNotBlank() }

private const val QR_NOT_ON_LINUX = "Reading a connection QR image is not available on Linux yet. Enter the NStack address instead."
