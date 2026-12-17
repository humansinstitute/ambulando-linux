package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.otherstuff.ambulando.linux.core.session.ConnectView
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.KeyringView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionState
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection

private val gap = Arrangement.spacedBy(14.dp)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.mutedForeground, fontSize = 13.sp)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.foreground, fontSize = 14.sp)
}

@Composable
fun Notice(state: SessionState, session: LinuxSession) {
    val notice = state.notice ?: return
    val colors = LocalAmbColors.current
    Panel(background = colors.warningBackground) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(notice, Modifier.weight(1f).testTag("session-notice"), color = colors.warning, fontSize = 14.sp)
            OutlinedButton(onClick = { session.clearNotice() }) { Text("Dismiss") }
        }
    }
}

@Composable
private fun SecretField(label: String, value: String, onChange: (String) -> Unit, tag: String) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().testTag(tag),
    )
}

/**
 * First run: import an existing Nostr key and seal it with a PIN (Mac
 * ImportIdentityView). The key is stored only through the desktop keyring.
 */
@Composable
fun ImportIdentityScreen(state: SessionState, session: LinuxSession, focus: FocusRegions) {
    var nsec by remember { mutableStateOf("") }
    var pin by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    val colors = LocalAmbColors.current
    val keyringDown = state.keyring as? KeyringView.Unavailable
    Column(Modifier.widthIn(max = 520.dp), verticalArrangement = gap) {
        ScreenTitle("Sign in to Ambulando", focus.content, Modifier.testTag("screen-title"))
        Body("Import your Nostr key. Ambulando seals it with a PIN and keeps it in your desktop keyring (Secret Service). It is never written to a file in the clear.")
        if (keyringDown != null) {
            Panel(background = colors.warningBackground) {
                Text("The desktop keyring is not available", color = colors.warning, fontSize = 15.sp)
                Spacer(Modifier.height(6.dp))
                Body(keyringDown.reason)
                Spacer(Modifier.height(4.dp))
                Body("Ambulando does not store keys anywhere else. Start GNOME Keyring or another Secret Service provider, then try again.")
            }
        }
        Notice(state, session)
        SecretField("nsec1…", nsec, { nsec = it }, "identity-nsec")
        SecretField("PIN (4–12 digits)", pin, { pin = it.filter(Char::isDigit).take(12) }, "identity-pin")
        SecretField("Confirm PIN", confirm, { confirm = it.filter(Char::isDigit).take(12) }, "identity-confirm")
        Button(
            onClick = {
                session.importIdentity(nsec, pin, confirm)
                nsec = ""; pin = ""; confirm = ""
            },
            enabled = !state.working && nsec.isNotBlank() && pin.length >= 4 && confirm.isNotEmpty(),
            modifier = Modifier.testTag("identity-import"),
        ) { Text(if (state.working) "Importing…" else "Import") }
        Muted("Creating a new identity and importing an encrypted backup (ncryptsec) are not available on Linux yet.")
    }
}

/** Unlock with the PIN (Mac LockScreen). Cached workspace data stays on this computer while locked. */
@Composable
fun UnlockScreen(state: SessionState, session: LinuxSession, focus: FocusRegions) {
    var pin by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 440.dp), verticalArrangement = gap) {
        ScreenTitle("Locked", focus.content, Modifier.testTag("screen-title"))
        Body("Enter your PIN to open your workspaces. Ambulando stays unlocked on this computer until you choose Lock (Ctrl+Shift+L).")
        Notice(state, session)
        SecretField("PIN", pin, { pin = it.filter(Char::isDigit).take(12) }, "unlock-pin")
        Button(
            onClick = { session.unlock(pin); pin = "" },
            enabled = !state.working && pin.length >= 4,
            modifier = Modifier.testTag("unlock-submit"),
        ) { Text(if (state.working) "Unlocking…" else "Unlock") }
    }
}

@Composable
fun IdentityUnavailableScreen(view: IdentityView.Unavailable, state: SessionState, session: LinuxSession, focus: FocusRegions) {
    Column(Modifier.widthIn(max = 520.dp), verticalArrangement = gap) {
        ScreenTitle("Your identity is on this computer", focus.content, Modifier.testTag("screen-title"))
        Body(view.reason)
        Body("If your desktop keyring is locked, unlock it and try again. Nothing has been replaced or removed.")
        Notice(state, session)
        OutlinedButton(onClick = { session.start() }) { Text("Try again") }
    }
}

/**
 * Connect an NStack and choose a workspace (Mac AddWorkspaceView). Linux
 * accepts an NStack address; connection codes and QR images are not
 * supported yet.
 */
@Composable
fun AddWorkspaceScreen(state: SessionState, session: LinuxSession, focus: FocusRegions) {
    var address by remember { mutableStateOf("") }
    Column(Modifier.widthIn(max = 560.dp), verticalArrangement = gap) {
        ScreenTitle("Add a workspace", focus.content, Modifier.testTag("screen-title"))
        Notice(state, session)
        when (val connect = state.connect) {
            is ConnectView.Checking -> Body("Checking ${LinuxSession.serverName(connect.origin)}…", Modifier.testTag("connect-checking"))
            is ConnectView.NoWorkspaces -> {
                Body("You're connected to ${connect.server}, but your account (${LinuxSession.shortNpub(connect.accountNpub)}) isn't in any workspace yet. Ask the NStack admin to add you.", Modifier.testTag("connect-empty"))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { copyText(connect.accountNpub) }, Modifier.testTag("copy-account")) { Text("Copy my account ID") }
                    OutlinedButton(onClick = { session.checkAgain(connect.connectionId) }, enabled = !state.working, modifier = Modifier.testTag("check-again")) { Text("Check again") }
                    OutlinedButton(onClick = { session.dismissConnect() }) { Text("Back") }
                }
            }
            is ConnectView.Connected -> {
                Body("Choose a workspace on ${connect.server}")
                WorkspaceChoices(state, session, connect.connectionId)
            }
            else -> {
                Muted("Enter the address of your NStack. Your account must already have access to a workspace there.")
                OutlinedTextField(
                    value = address,
                    onValueChange = { address = it.trim() },
                    label = { Text("https://your-nstack.example") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("connect-address"),
                )
                (state.connect as? ConnectView.Failed)?.let { failed ->
                    Text(
                        "Could not connect to ${LinuxSession.serverName(failed.origin)}: ${failed.message}",
                        color = LocalAmbColors.current.warning, fontSize = 13.sp, modifier = Modifier.testTag("connect-failed"),
                    )
                }
                Button(
                    onClick = { session.connect(address) },
                    enabled = !state.working && address.isNotBlank(),
                    modifier = Modifier.testTag("connect-continue"),
                ) { Text("Continue") }
                Muted("Connection codes, QR images and FIPS routes are not supported on Linux yet.")
            }
        }
        if (state.workspaces.isNotEmpty() && state.connect !is ConnectView.Connected) {
            SectionLabel("Workspaces on this computer")
            WorkspaceChoices(state, session, connectionId = null)
        }
    }
}

@Composable
private fun WorkspaceChoices(state: SessionState, session: LinuxSession, connectionId: String?) {
    Panel {
        state.workspaces.filter { connectionId == null || it.connectionId == connectionId }.forEach { w ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) {
                    Body(w.label)
                    Muted(w.server + when {
                        w.accessRemoved -> " · no longer available to you"
                        w.id == state.activeWorkspaceId -> " · open"
                        w.enabled -> " · syncing on this computer"
                        else -> ""
                    })
                }
                OutlinedButton(
                    onClick = { session.openWorkspace(w.id) },
                    enabled = !state.working && !w.accessRemoved && w.id != state.activeWorkspaceId,
                    modifier = Modifier.testTag("open-workspace-${w.workspaceId}").semantics { contentDescription = "Open ${w.label}" },
                ) { Text("Open") }
            }
        }
    }
}

internal fun copyText(text: String) {
    runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
}
