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
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import studio.otherstuff.ambulando.core.crypto.IdentityError
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.crypto.SessionKey
import studio.otherstuff.ambulando.core.crypto.SessionKeyStore
import studio.otherstuff.ambulando.core.crypto.VaultSecretStore
import studio.otherstuff.ambulando.core.nostr.Bech32
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import studio.otherstuff.ambulando.core.sample.SampleHosts
import studio.otherstuff.ambulando.core.sample.SampleIds
import studio.otherstuff.ambulando.core.sample.SampleTower
import studio.otherstuff.ambulando.linux.core.BuildInfo
import studio.otherstuff.ambulando.linux.core.DiagnosticsReport
import studio.otherstuff.ambulando.linux.core.PreferencesLoad
import studio.otherstuff.ambulando.linux.core.PreferencesStore
import studio.otherstuff.ambulando.linux.core.UiPreferences
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionEnvironment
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
 * The account and chat screens driven like a person would, over the real
 * session and Android `core`, against Android's in-process SampleTower. The
 * keyring is in memory. Simulated evidence, not a live NStack result.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ChatUiTest {
    private val data: File = Files.createTempDirectory("ambulando-ui").toFile()
    private val tower = SampleTower(File(data, "tower"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val nsec: String
    private val npub: String
    private var vaultSecret: ByteArray? = null
    private var sessionKey: SessionKey? = null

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

    private val build = BuildInfo("0.1.0", 2, "abc123", dirty = false)

    private fun controller() = AppController(
        initial = PreferencesLoad(UiPreferences()),
        store = object : PreferencesStore {
            override fun load() = PreferencesLoad(UiPreferences())
            override fun save(preferences: UiPreferences) {}
        },
        scope = scope,
        io = Dispatchers.Unconfined,
        build = build,
        readColorScheme = { ColorSchemeReading(SystemColorScheme.Light, "test") },
        gatherDiagnostics = { DiagnosticsReport(emptyList()) },
        session = session,
    )

    private fun ComposeUiTest.show(controller: AppController) {
        val focus = FocusRegions()
        setContent {
            val root = remember { FocusRequester() }
            Box(
                Modifier.size(1200.dp, 800.dp)
                    .onPreviewKeyEvent { handleShellKey(it, controller, focus) }
                    .focusRequester(root)
                    .focusable(),
            ) { AmbulandoApp(controller, focus) }
            LaunchedEffect(Unit) { root.requestFocus() }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.waitForTag(tag: String) = waitUntil(timeoutMillis = 20_000) { runCatching { onNodeWithTag(tag).assertExists() }.isSuccess }
    private fun ComposeUiTest.waitForText(text: String) = waitUntil(timeoutMillis = 20_000) { runCatching { onNodeWithText(text, substring = true).assertExists() }.isSuccess }

    @Test
    fun signInConnectOpenAChannelAndSendAndReceive() = runComposeUiTest {
        session.start()
        val controller = controller()
        show(controller)

        // First run: import the key with a PIN.
        waitForTag("identity-nsec")
        onNodeWithTag("identity-nsec").performTextInput(nsec)
        onNodeWithTag("identity-pin").performTextInput("4826")
        onNodeWithTag("identity-confirm").performTextInput("4826")
        onNodeWithTag("identity-import").performClick()

        // Then the NStack address; the account belongs to two workspaces there.
        waitForTag("connect-address")
        // Mac AddWorkspaceView: Paste from clipboard works; Choose QR image is shown disabled with its reason.
        onNodeWithTag("connect-paste").assertExists()
        onNodeWithTag("connect-qr").assertIsNotEnabled()
        onNodeWithTag("connect-address").performTextInput(SampleHosts.ORIGIN)
        onNodeWithTag("connect-continue").performClick()
        waitForTag("open-workspace-${SampleIds.STUDIO}")
        onNodeWithTag("open-workspace-${SampleIds.STUDIO}").performClick()

        // The workspace opens on its Deck (Mac Home): greeting, private briefing card and Latest updates.
        waitForTag("deck")
        onNodeWithTag("deck-latest").assertExists()
        onNodeWithTag("home-briefing").assertExists()

        // Channels appear in the sidebar from the workspace's own partition.
        // Scopes start closed, as on the Mac: open the one holding #general, then choose the channel.
        waitUntil(timeoutMillis = 20_000) { session.state.value.navigation.channel(SampleIds.GENERAL) != null }
        val scope = session.state.value.navigation.channel(SampleIds.GENERAL)!!.scopeId
        waitForTag("scope-$scope")
        onNodeWithTag("scope-$scope").performClick()
        waitForTag("channel-${SampleIds.GENERAL}")
        onNodeWithTag("channel-${SampleIds.GENERAL}").performClick()
        waitForTag("message-list")
        onNodeWithTag("screen-title").assertExists()

        // Type and press Enter: the message goes through the outbox to the server.
        onNodeWithTag("composer").performTextInput("Typed on Linux")
        waitUntil(timeoutMillis = 5_000) { session.state.value.draft == "Typed on Linux" }
        onNodeWithTag("composer").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 20_000) { "Typed on Linux" in tower.messageBodies(SampleIds.STUDIO) }
        waitUntil(timeoutMillis = 20_000) { session.state.value.conversation.messages.any { it.mine && it.body == "Typed on Linux" } }
        assertEquals("", session.state.value.draft)

        // Someone else posts: it arrives over the event stream and is shown.
        tower.postAsMember(SampleIds.GENERAL, "Hello Linux, from Ana")
        waitForText("Hello Linux, from Ana")

        // Choosing the Chat tab again returns to its root, the conversation inbox, which lists the conversation.
        onNodeWithTag("strip-chat").performClick()
        waitForTag("chat-inbox-toolbar")
        waitForText("Hello Linux, from Ana")

        // New thread: choose #general, write the first message and send; it is posted and the channel shows it.
        onNodeWithTag("chat-inbox-new").performClick()
        waitForTag("new-thread")
        onNodeWithTag("new-thread-option-${SampleIds.GENERAL}").performClick()
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.channelId == SampleIds.GENERAL }
        onNodeWithTag("new-thread-composer").performTextInput("A new thread from Linux")
        waitUntil(timeoutMillis = 5_000) { session.state.value.draft == "A new thread from Linux" }
        onNodeWithTag("new-thread-composer").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 20_000) { "A new thread from Linux" in tower.messageBodies(SampleIds.STUDIO) }
        onNodeWithTag("new-thread").assertDoesNotExist()
        waitForTag("message-list")

        // Ctrl+Shift+L locks; the unlock screen replaces the content.
        onNodeWithTag("composer").performKeyInput {
            withKeyDown(Key.CtrlLeft) { withKeyDown(Key.ShiftLeft) { pressKey(Key.L) } }
        }
        waitUntil(timeoutMillis = 10_000) { session.state.value.identity is IdentityView.Locked }
        waitForTag("unlock-pin")
        // Full-screen lock (Mac RootView): no navigation strip, sidebar, channel list or conversation behind it.
        onNodeWithTag("locked-shell").assertExists()
        onNodeWithTag("sidebar").assertDoesNotExist()
        onNodeWithTag("strip").assertDoesNotExist()
        onNodeWithTag("channel-${SampleIds.GENERAL}").assertDoesNotExist()
        onNodeWithTag("message-list").assertDoesNotExist()
        onNodeWithText("Hello Linux, from Ana", substring = true).assertDoesNotExist()
        waitUntil(timeoutMillis = 10_000) { sessionKey == null }
        onNodeWithTag("unlock-pin").performTextInput("4826")
        onNodeWithTag("unlock-submit").performClick()
        waitUntil(timeoutMillis = 10_000) { session.state.value.identity is IdentityView.Unlocked }
        onNodeWithText("Unlock", substring = false).assertDoesNotExistIfPresent()

        // Unlock returns to the open channel, and it is live again.
        waitForTag("message-list")
        assertEquals(SampleIds.GENERAL, session.state.value.chat?.channelId)
        onNodeWithTag("sidebar").assertExists()
        tower.postAsMember(SampleIds.GENERAL, "After unlock, from Ana")
        waitForText("After unlock, from Ana")
    }

    @Test
    fun withoutAKeyringImportIsRefusedAndSaysWhy() = runComposeUiTest {
        val broken = LinuxSession(
            SessionEnvironment(
                dataDirectory = File(data, "broken"),
                identity = IdentityService(
                    File(data, "broken/identity/vault.json"),
                    object : VaultSecretStore {
                        override fun read(): ByteArray? = throw IdentityError.KeychainUnavailable
                        override fun write(data: ByteArray) = throw IdentityError.KeychainUnavailable
                    },
                ),
                transport = tower,
                events = tower.events,
                keyringStatus = { studio.otherstuff.ambulando.linux.core.session.KeyringView.Unavailable("No Secret Service is running.") },
                mainDispatcher = Dispatchers.Default,
            ),
            scope,
        )
        broken.start()
        val controller = AppController(
            initial = PreferencesLoad(UiPreferences()),
            store = object : PreferencesStore {
                override fun load() = PreferencesLoad(UiPreferences())
                override fun save(preferences: UiPreferences) {}
            },
            scope = scope, io = Dispatchers.Unconfined, build = build,
            readColorScheme = { ColorSchemeReading(SystemColorScheme.Light, "test") },
            gatherDiagnostics = { DiagnosticsReport(emptyList()) },
            session = broken,
        )
        show(controller)
        waitForText("The desktop keyring is not available")
        onNodeWithTag("identity-nsec").performTextInput(nsec)
        onNodeWithTag("identity-pin").performTextInput("4826")
        onNodeWithTag("identity-confirm").performTextInput("4826")
        onNodeWithTag("identity-import").performClick()
        waitForTag("session-notice")
        onNodeWithTag("session-notice").assert(hasText(IdentityError.KeychainUnavailable.message!!))
        assertTrue(!File(data, "broken/identity/vault.json").exists())
        runBlocking { broken.close() }
    }
}

private fun androidx.compose.ui.test.SemanticsNodeInteraction.assertDoesNotExistIfPresent() = runCatching { assertDoesNotExist() }
