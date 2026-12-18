package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DesktopComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toAwtImage
import javax.imageio.ImageIO
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.crypto.SessionKey
import studio.otherstuff.ambulando.core.crypto.SessionKeyStore
import studio.otherstuff.ambulando.core.crypto.VaultSecretStore
import studio.otherstuff.ambulando.core.nostr.Bech32
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.linux.core.ThemePreference
import studio.otherstuff.ambulando.linux.core.Route
import androidx.compose.ui.test.performTextInput
import studio.otherstuff.ambulando.core.sample.SampleHosts
import studio.otherstuff.ambulando.core.sample.SampleIds
import studio.otherstuff.ambulando.core.sample.SampleTower
import studio.otherstuff.ambulando.linux.core.BuildInfo
import studio.otherstuff.ambulando.linux.core.DiagnosticsReport
import studio.otherstuff.ambulando.linux.core.PaneSizing
import studio.otherstuff.ambulando.linux.core.PreferencesLoad
import studio.otherstuff.ambulando.linux.core.PreferencesStore
import studio.otherstuff.ambulando.linux.core.UiPreferences
import studio.otherstuff.ambulando.linux.core.session.ConnectView
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.MessageView
import studio.otherstuff.ambulando.linux.core.session.SessionEnvironment
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.integration.ColorSchemeReading
import studio.otherstuff.ambulando.linux.integration.SystemColorScheme
import java.io.File
import java.nio.file.Files
import java.security.SecureRandom
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * The screens Pete compares with the Mac, rendered at the Mac capture sizes (1440 × 900 and a 900-wide half tile) in
 * light and dark, over the real session and Android `core` against the in-process SampleTower. A throwaway key is
 * generated per run; no real account, workspace or message is used. With AMBULANDO_SCREENSHOT_DIR set each state is
 * saved as a PNG for the side-by-side review; without it the walk still runs as a test of the visible states.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ParityScreensTest {
    private val data: File = Files.createTempDirectory("ambulando-parity-ui").toFile()
    private val tower = SampleTower(File(data, "tower"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val nsec: String
    private val npub: String
    @Volatile private var vaultSecret: ByteArray? = null
    @Volatile private var sessionKey: SessionKey? = null

    init {
        val secret = ByteArray(32)
        val random = SecureRandom()
        do { random.nextBytes(secret) } while (!NostrKeys.isValidSecret(secret))
        nsec = Bech32.encode("nsec", secret)
        npub = NostrKeys.npub(NostrKeys.publicKeyHex(secret))!!
        secret.fill(0)
        tower.prepare(npub)
    }

    private val session = LinuxSession(
        SessionEnvironment(
            dataDirectory = File(data, "app"),
            identity = IdentityService(
                File(data, "app/identity/vault.json"),
                object : VaultSecretStore {
                    override fun read() = vaultSecret?.copyOf()
                    override fun write(data: ByteArray) { vaultSecret = data.copyOf() }
                },
                null,
                object : SessionKeyStore {
                    override fun read() = sessionKey
                    override fun write(key: SessionKey) { sessionKey = SessionKey.decode(key.encode()) }
                    override fun delete() { sessionKey = null }
                },
            ),
            transport = tower,
            events = tower.events,
            mainDispatcher = Dispatchers.Default,
        ),
        scope,
    )

    @AfterTest
    fun tearDown() {
        runBlocking { session.close() }
        scope.cancel()
        data.deleteRecursively()
    }

    private fun await(what: String, check: (SessionState) -> Boolean): SessionState = runBlocking {
        try {
            withTimeout(20_000) { while (!check(session.state.value)) delay(20); session.state.value }
        } catch (e: Exception) {
            throw AssertionError("Timed out waiting for $what; state was ${session.state.value}", e)
        }
    }

    private fun controller(theme: ThemePreference) = AppController(
        initial = PreferencesLoad(UiPreferences(theme = theme, lastRoute = "home")),
        store = object : PreferencesStore {
            override fun load() = PreferencesLoad(UiPreferences(theme = theme))
            override fun save(preferences: UiPreferences) {}
        },
        scope = scope,
        io = Dispatchers.Unconfined,
        build = BuildInfo("0.1.0", 6, "parity", dirty = false),
        readColorScheme = { ColorSchemeReading(SystemColorScheme.Light, "test") },
        gatherDiagnostics = { DiagnosticsReport(emptyList()) },
        session = session,
    )

    private fun ComposeUiTest.show(controller: AppController, width: Dp, height: Dp) {
        val focus = FocusRegions()
        setContent {
            val root = remember { FocusRequester() }
            Box(
                Modifier.size(width, height)
                    .onPreviewKeyEvent { handleShellKey(it, controller, focus) }
                    .focusRequester(root)
                    .focusable(),
            ) { AmbulandoApp(controller, focus) }
            LaunchedEffect(Unit) { root.requestFocus() }
        }
        waitForIdle()
    }

    /** The whole scene, popups and menus included. */
    private fun DesktopComposeUiTest.screenshot(name: String) {
        val dir = System.getenv("AMBULANDO_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() } ?: return
        waitForIdle()
        Thread.sleep(150)
        waitForIdle()
        val image = captureToImage().toAwtImage()
        File(dir).mkdirs()
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }

    private fun ComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag).assertExists() }.isSuccess
    private fun ComposeUiTest.waitForTag(tag: String) = waitUntil(timeoutMillis = 20_000) { exists(tag) }
    private fun ComposeUiTest.chord(keys: List<Key>) {
        onRoot().performKeyInput {
            fun press(i: Int) { if (i == keys.lastIndex) pressKey(keys[i]) else withKeyDown(keys[i]) { press(i + 1) } }
            press(0)
        }
        waitForIdle()
    }

    private fun walk(theme: ThemePreference, width: Int, height: Int) = runDesktopComposeUiTest(width = width, height = height) {
        val suffix = "${theme.name.lowercase()}-$width"
        val controller = controller(theme)
        session.start()
        await("no identity") { it.identity == IdentityView.None }
        show(controller, width.dp, height.dp)

        // Signed out: the Mac's import screen alone in the window, no navigation around it.
        waitForTag("identity-nsec")
        onNodeWithTag("sidebar").assertDoesNotExist()
        onNodeWithTag("strip").assertDoesNotExist()
        onNodeWithTag("onboarding-shell").assertExists()
        screenshot("01-signed-out-$suffix")

        // Validation: mismatched PINs are refused with a notice, and nothing is imported.
        onNodeWithTag("identity-nsec").performTextInput(nsec)
        onNodeWithTag("identity-pin").performTextInput("4826")
        onNodeWithTag("identity-confirm").performTextInput("4827")
        screenshot("02-signed-out-filled-$suffix")
        onNodeWithTag("identity-import").performClick()
        waitForTag("session-notice")
        assertTrue(session.state.value.identity == IdentityView.None)
        screenshot("03-signed-out-pin-mismatch-$suffix")

        // Import for real (through the session; the screens are tested elsewhere), then connect: still no shell.
        session.clearNotice()
        session.importIdentity(nsec, "4826", "4826")
        await("unlocked") { it.unlocked }
        waitForTag("connect-address")
        onNodeWithTag("sidebar").assertDoesNotExist()
        screenshot("04-connect-$suffix")
        session.connect(SampleHosts.ORIGIN)
        val listed = await("workspaces") { s -> s.connect is ConnectView.Connected && s.workspaces.any { it.workspaceId == SampleIds.STUDIO } }
        waitForTag("open-workspace-${SampleIds.STUDIO}")
        screenshot("05-choose-workspace-$suffix")
        session.openWorkspace(listed.workspaces.first { it.workspaceId == SampleIds.STUDIO }.id)
        await("navigation") { it.navigation.channel(SampleIds.GENERAL) != null }

        // Signed in: sidebar, two-line header and Home.
        waitForTag("sidebar")
        onNodeWithTag("location-bar").assertExists()
        screenshot("06-home-$suffix")

        // A scope opened in the sidebar and a channel in Chat.
        val scopeId = session.state.value.navigation.channel(SampleIds.GENERAL)!!.scopeId
        onNodeWithTag("scope-$scopeId").performClick()
        waitForTag("channel-${SampleIds.GENERAL}")
        onNodeWithTag("channel-${SampleIds.GENERAL}").performClick()
        val shown = await("general with a thread") { s -> s.chat?.channelId == SampleIds.GENERAL && s.conversation.messages.any { it.replyCount > 0 } }
        waitForTag("message-list")
        onNodeWithTag("composer").performTextInput("A draft typed on Linux")
        screenshot("07-chat-$suffix")

        // The thread beside the conversation.
        val root = shown.conversation.messages.first { it.replyCount > 0 }
        onNodeWithTag("open-thread-${root.id}").performClick()
        waitForTag("thread-panel")
        screenshot("08-thread-panel-$suffix")

        // The command palette over the shell.
        chord(listOf(Key.CtrlLeft, Key.K))
        waitForTag("palette")
        onNodeWithTag("palette-query").performTextInput("des")
        screenshot("09-palette-$suffix")
        chord(listOf(Key.Escape))

        // A section Linux does not have yet, Agents, and Settings.
        chord(listOf(Key.CtrlLeft, Key.Three))
        waitForTag("section-status")
        screenshot("10-tasks-unavailable-$suffix")
        // The window handles shortcuts whatever has focus; the test host needs a focused node to receive keys.
        onNodeWithTag("screen-title").requestFocus()
        chord(listOf(Key.CtrlLeft, Key.Comma))
        runCatching { waitUntil(timeoutMillis = 5_000) { controller.state.value.route == Route.Settings } }
            .onFailure { throw AssertionError("route after Ctrl+, was ${controller.state.value.route}", it) }
        waitForTag("settings")
        screenshot("11-settings-$suffix")
        onNodeWithTag("sidebar-workspace-menu").performClick()
        waitForTag("sidebar-lock")
        screenshot("12-workspace-menu-$suffix")
        // Choosing Settings from the menu closes it (Settings is already in front).
        onNodeWithTag("sidebar-settings").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(isRoot()).fetchSemanticsNodes().size == 1 }
        onNodeWithTag("screen-title").requestFocus()

        // Lock: the full-window lock screen replaces everything.
        chord(listOf(Key.CtrlLeft, Key.ShiftLeft, Key.L))
        await("locked") { it.identity is IdentityView.Locked }
        waitForTag("unlock-pin")
        onNodeWithTag("sidebar").assertDoesNotExist()
        screenshot("13-locked-$suffix")
        onNodeWithTag("unlock-pin").performTextInput("1111")
        onNodeWithTag("unlock-submit").performClick()
        waitForTag("session-notice")
        screenshot("14-locked-wrong-pin-$suffix")
    }

    @Test fun lightAtTheMacWindowSize() = walk(ThemePreference.Light, 1440, 900)
    @Test fun darkAtTheMacWindowSize() = walk(ThemePreference.Dark, 1440, 900)
    @Test fun lightAtAHalfTile() = walk(ThemePreference.Light, 900, 820)
}
