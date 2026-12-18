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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toAwtImage
import javax.imageio.ImageIO
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertWidthIsEqualTo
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
import studio.otherstuff.ambulando.core.sample.SampleHosts
import studio.otherstuff.ambulando.core.sample.SampleIds
import studio.otherstuff.ambulando.core.sample.SampleTower
import studio.otherstuff.ambulando.linux.core.BuildInfo
import studio.otherstuff.ambulando.linux.core.DiagnosticsReport
import studio.otherstuff.ambulando.linux.core.PaneSizing
import studio.otherstuff.ambulando.linux.core.PreferencesLoad
import studio.otherstuff.ambulando.linux.core.PreferencesStore
import studio.otherstuff.ambulando.linux.core.UiPreferences
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ThemePreference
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The M2 desktop workspace driven by keyboard and pointer at real window
 * widths (a wide monitor, a half tile and a quarter tile), over the real
 * session and Android `core` against the in-process SampleTower. Simulated
 * evidence, not a live NStack or a real compositor.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class WorkspaceUiTest {
    private val data: File = Files.createTempDirectory("ambulando-m2-ui").toFile()
    private val tower = SampleTower(File(data, "tower"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val nsec: String
    private val npub: String
    @Volatile private var vaultSecret: ByteArray? = null
    @Volatile private var sessionKey: SessionKey? = null
    private val saved = mutableListOf<UiPreferences>()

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

    /** Signs in through the session (the sign-in screens have their own test) and opens General. */
    private fun signedInAtGeneral(): MessageView {
        session.start()
        await("no identity") { it.identity == IdentityView.None }
        session.importIdentity(nsec, "4826", "4826")
        await("unlocked") { it.unlocked }
        session.connect(SampleHosts.ORIGIN)
        val listed = await("workspaces") { s -> s.connect is ConnectView.Connected && s.workspaces.any { it.workspaceId == SampleIds.STUDIO } }
        session.openWorkspace(listed.workspaces.first { it.workspaceId == SampleIds.STUDIO }.id)
        await("navigation") { it.navigation.channel(SampleIds.GENERAL) != null }
        session.openChannel(SampleIds.GENERAL)
        return await("thread with replies") { s -> s.chat?.channelId == SampleIds.GENERAL && s.conversation.messages.any { it.replyCount > 0 } }
            .conversation.messages.first { it.replyCount > 0 }
    }

    private fun controller(prefs: UiPreferences = UiPreferences(lastRoute = "section:chat")) = AppController(
        initial = PreferencesLoad(prefs),
        store = object : PreferencesStore {
            override fun load() = PreferencesLoad(prefs)
            override fun save(preferences: UiPreferences) { synchronized(saved) { saved += preferences } }
        },
        scope = scope,
        io = Dispatchers.Unconfined,
        build = BuildInfo("0.1.0", 5, "abc123", dirty = false),
        readColorScheme = { ColorSchemeReading(SystemColorScheme.Light, "test") },
        gatherDiagnostics = { DiagnosticsReport(emptyList()) },
        session = session,
    )

    /** The test window is created at [width] by [runDesktopComposeUiTest]; the box matches it. */
    private fun ComposeUiTest.show(controller: AppController, width: Dp, height: Dp = 820.dp) {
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

    /**
     * Visual evidence for a review: with AMBULANDO_SCREENSHOT_DIR set, saves the
     * window as a PNG. Without it (the normal build) nothing is written.
     */
    private fun ComposeUiTest.screenshot(name: String) {
        val dir = System.getenv("AMBULANDO_SCREENSHOT_DIR")?.takeIf { it.isNotBlank() } ?: return
        waitForIdle()
        val image = onRoot().captureToImage().toAwtImage()
        File(dir).mkdirs()
        ImageIO.write(image, "png", File(dir, "$name.png"))
    }

    private fun ComposeUiTest.exists(tag: String) = runCatching { onNodeWithTag(tag).assertExists() }.isSuccess
    private fun ComposeUiTest.waitForTag(tag: String) = waitUntil(timeoutMillis = 20_000) { exists(tag) }
    private fun ComposeUiTest.waitForNoTag(tag: String) = waitUntil(timeoutMillis = 20_000) { !exists(tag) }
    private fun ComposeUiTest.keys(tag: String, modifiers: List<Key>, key: Key) {
        onNodeWithTag(tag).performKeyInput {
            fun press(i: Int) { if (i == modifiers.size) pressKey(key) else withKeyDown(modifiers[i]) { press(i + 1) } }
            press(0)
        }
    }

    @Test
    fun aThreadOpensAsTheMacModalOverTheChannelWithItsOwnDraft() = runDesktopComposeUiTest(width = 1280, height = 820) {
        val root = signedInAtGeneral()
        val controller = controller().also { it.showChannel() }
        show(controller, 1280.dp)
        waitForTag("message-list")
        // One conversation: no Linux tab strip (it appears with a second tab).
        onNodeWithTag("tab-strip").assertDoesNotExist()

        // The channel's draft, typed before the thread opens over it.
        onNodeWithTag("composer").performTextInput("for the channel")
        waitUntil(timeoutMillis = 5_000) { session.state.value.draft == "for the channel" }
        onNodeWithTag("open-thread-${root.id}").performClick()
        waitForTag("thread-panel")
        waitForTag("panel-list")
        // Under the modal the window is inert for assistive technology: only the thread is announced.
        onNodeWithTag("message-list").assertDoesNotExist()
        // Mac `ModalCard`: a dimmed backdrop over the window and a card min(window − 96, 1120) wide, window − 40 tall.
        onNodeWithTag("thread-panel-backdrop").assertExists()
        onNodeWithTag("thread-panel").assertWidthIsEqualTo(1120.dp).assertHeightIsEqualTo(780.dp)
        onNodeWithTag("thread-panel-channel").assertExists()
        assertNull(session.state.value.chat?.threadId)
        screenshot("b7-thread-modal-1280")

        onNodeWithTag("panel-composer").performTextInput("for the thread")
        waitUntil(timeoutMillis = 5_000) { session.state.value.draft == "for the channel" && session.state.value.panel?.draft == "for the thread" }
        onNodeWithTag("panel-composer").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 20_000) { "for the thread" in tower.messageBodies(SampleIds.STUDIO) }
        waitUntil(timeoutMillis = 10_000) { session.state.value.panel?.draft == "" }
        assertEquals("for the channel", session.state.value.draft)
        assertTrue("for the channel" !in tower.messageBodies(SampleIds.STUDIO))

        // Expand fills the window; again restores the card.
        onNodeWithTag("thread-panel-expand").performClick()
        onNodeWithTag("thread-panel").assertWidthIsEqualTo(1280.dp)
        onNodeWithTag("thread-panel-expand").performClick()
        onNodeWithTag("thread-panel").assertWidthIsEqualTo(1120.dp)

        // Ctrl+Backslash hides the thread (it stays open) and shows it again.
        keys("panel-composer", listOf(Key.CtrlLeft), key = Key.Backslash)
        waitForNoTag("thread-panel")
        onNodeWithTag("show-thread-panel").assertExists()
        assertTrue(session.state.value.panel != null)
        onNodeWithTag("show-thread-panel").performClick()
        waitForTag("thread-panel")

        // `…` › Open in a tab moves the thread into a tab of its own; the tab strip appears with the second tab.
        onNodeWithTag("thread-panel-more").performClick()
        waitForTag("thread-panel-tab")
        onNodeWithTag("thread-panel-tab").performClick()
        waitForTag("tab-${SampleIds.GENERAL}-${root.threadId}")
        waitForNoTag("thread-panel")
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.threadId == root.threadId }
    }

    @Test
    fun aQuarterTileShowsTheThreadOverTheWholeWindowAndEscapeCloses() = runDesktopComposeUiTest(width = 480, height = 820) {
        val root = signedInAtGeneral()
        val controller = controller().also { it.showChannel() }
        show(controller, 480.dp)
        waitForTag("message-list")
        // Compact: no inline sidebar.
        onNodeWithTag("sidebar").assertDoesNotExist()
        onNodeWithTag("open-thread-${root.id}").performClick()
        waitForTag("thread-panel")
        // Under 600 dp the modal fills the window (Mac compact presentation).
        onNodeWithTag("thread-panel").assertWidthIsEqualTo(480.dp)
        waitForTag("panel-list")
        screenshot("b7-quarter-480-thread")
        onNodeWithTag("panel-composer").performTextInput("narrow reply draft")
        waitUntil(timeoutMillis = 5_000) { session.state.value.panel?.draft == "narrow reply draft" }
        onNodeWithTag("panel-composer").performKeyInput { pressKey(Key.Escape) }
        waitForNoTag("thread-panel")
        waitUntil(timeoutMillis = 5_000) { session.state.value.panel == null }
        // The thread's draft stays with the thread.
        onNodeWithTag("open-thread-${root.id}").performClick()
        waitForTag("thread-panel")
        waitUntil(timeoutMillis = 5_000) { session.state.value.panel?.draft == "narrow reply draft" }
        // A click on the close button closes it too.
        onNodeWithTag("thread-panel-close").performClick()
        waitForNoTag("thread-panel")
    }

    @Test
    fun aHalfTileSizesTheModalAndTheSidebarResizesFromTheKeyboard() = runDesktopComposeUiTest(width = 960, height = 820) {
        val root = signedInAtGeneral()
        val controller = controller().also { it.showChannel() }
        show(controller, 960.dp)
        waitForTag("message-list")
        onNodeWithTag("sidebar").assertExists()
        onNodeWithTag("sidebar-divider").requestFocus()
        onNodeWithTag("sidebar-divider").performKeyInput { withKeyDown(Key.ShiftLeft) { pressKey(Key.DirectionRight); pressKey(Key.DirectionRight) } }
        waitUntil(timeoutMillis = 5_000) { controller.state.value.preferences.sidebarWidth == PaneSizing.SIDEBAR_DEFAULT + 2 * PaneSizing.KEY_STEP_LARGE }
        onNodeWithTag("open-thread-${root.id}").performClick()
        waitForTag("thread-panel")
        onNodeWithTag("thread-panel").assertWidthIsEqualTo(864.dp)
        waitForTag("panel-list")
        screenshot("b7-half-960-thread")
    }

    @Test
    fun theChatInboxAndTheDeckListConversationsAndOpenTheThreadModal() = runDesktopComposeUiTest(width = 1280, height = 820) {
        val root = signedInAtGeneral()
        val controller = controller()
        show(controller, 1280.dp)
        // Chat opens at its root, the conversation inbox (Mac `ConversationInbox`).
        waitForTag("chat-inbox-toolbar")
        waitUntil(timeoutMillis = 20_000) { session.state.value.let { s -> s.inbox.loaded && s.inbox.rows.any { it.threadId == root.threadId } } }
        val row = session.state.value.inbox.rows.first { it.threadId == root.threadId }
        waitForTag("conversation-${row.id}")
        screenshot("b7-chat-inbox-1280")

        // A card opens its thread as the modal over the inbox.
        onNodeWithTag("conversation-${row.id}").performClick()
        waitForTag("thread-panel")
        waitForTag("panel-list")
        onNodeWithTag("panel-composer").performKeyInput { pressKey(Key.Escape) }
        waitForNoTag("thread-panel")
        // The inbox was behind it.
        onNodeWithTag("chat-inbox-toolbar").assertExists()

        // Unread keeps only unread conversations; All shows them all again.
        onNodeWithTag("chat-inbox-filter-unread").performClick()
        session.state.value.inbox.rows.filter { !it.unread }.forEach { onNodeWithTag("conversation-${it.id}").assertDoesNotExist() }
        onNodeWithTag("chat-inbox-filter-all").performClick()
        waitForTag("conversation-${row.id}")

        // Search covers downloaded history.
        onNodeWithTag("chat-inbox-search").performTextInput("zzqx-no-such-words")
        waitForTag("chat-inbox-empty")
        onNodeWithText("No matches in downloaded history.").assertExists()

        // Someone posts now: the Deck's Latest updates (last five days) shows it, and opens it.
        tower.postAsMember(SampleIds.GENERAL, "Fresh on the Deck, from Ana")
        onNodeWithTag("strip-deck").performClick()
        waitForTag("deck")
        onNodeWithTag("deck-latest").assertExists()
        onNodeWithTag("deck-goals").assertExists()
        waitUntil(timeoutMillis = 20_000) { session.state.value.inbox.rows.any { "Fresh on the Deck" in it.excerpt || "Fresh on the Deck" in it.title } }
        val fresh = session.state.value.inbox.rows.first { "Fresh on the Deck" in it.excerpt || "Fresh on the Deck" in it.title }
        waitForTag("deck-row-${fresh.id}")
        screenshot("b7-deck-1280")
        onNodeWithTag("deck-scope-mine").performClick()
        onNodeWithTag("deck-row-${fresh.id}").assertDoesNotExist()
        onNodeWithTag("deck-scope-all").performClick()
        onNodeWithTag("deck-row-${fresh.id}").performClick()
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.channelId == SampleIds.GENERAL }
    }

    @Test
    fun thePaletteAndTabShortcutsWorkFromTheKeyboard() = runDesktopComposeUiTest(width = 1200, height = 820) {
        signedInAtGeneral()
        val controller = controller().also { it.showChannel() }
        show(controller, 1200.dp)
        waitForTag("message-list")

        // Ctrl+K, type, Enter: Design opens in the tab in front.
        keys("composer", listOf(Key.CtrlLeft), key = Key.K)
        waitForTag("palette-query")
        onNodeWithTag("palette-query").performTextInput("design")
        onNodeWithTag("palette-entry-channel:${SampleIds.DESIGN}").assertExists()
        screenshot("m2-palette-1200dp")
        onNodeWithTag("palette-query").performKeyInput { pressKey(Key.Enter) }
        waitForNoTag("palette")
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.channelId == SampleIds.DESIGN && session.state.value.tabs.size == 1 }

        // Ctrl+T chooses for a new tab.
        keys("composer", listOf(Key.CtrlLeft), key = Key.T)
        waitForTag("palette-query")
        onNodeWithTag("palette-query").performTextInput("general")
        onNodeWithTag("palette-query").performKeyInput { pressKey(Key.Enter) }
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.channelId == SampleIds.GENERAL && session.state.value.tabs.size == 2 }
        waitForTag("tab-${SampleIds.DESIGN}")
        waitForTag("tab-${SampleIds.GENERAL}")
        screenshot("m2-tabs-1200dp")

        // Alt+1 and Ctrl+Tab switch; Ctrl+W closes the tab in front.
        keys("composer", listOf(Key.AltLeft), key = Key.One)
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.channelId == SampleIds.DESIGN }
        keys("composer", listOf(Key.CtrlLeft), key = Key.Tab)
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.channelId == SampleIds.GENERAL }
        keys("composer", listOf(Key.CtrlLeft), key = Key.W)
        waitUntil(timeoutMillis = 10_000) { session.state.value.tabs.size == 1 && session.state.value.chat?.channelId == SampleIds.DESIGN }
        waitForNoTag("tab-${SampleIds.GENERAL}")

        // Escape closes the palette without doing anything.
        keys("composer", listOf(Key.CtrlLeft), key = Key.K)
        waitForTag("palette-query")
        onNodeWithTag("palette-query").performKeyInput { pressKey(Key.Escape) }
        waitForNoTag("palette")
        assertEquals(SampleIds.DESIGN, session.state.value.chat?.channelId)
    }

    /** Review finding: the palette is modal, so window-level tab shortcuts must not act on the tabs behind it. */
    @Test
    fun theOpenPaletteIsModalSoTabShortcutsDoNothingBehindIt() {
        signedInAtGeneral()
        session.openChannel(SampleIds.DESIGN, newTab = true)
        await("Design tab") { it.chat?.channelId == SampleIds.DESIGN && it.tabs.size == 2 }
        val controller = controller()
        controller.dispatch(studio.otherstuff.ambulando.linux.core.ShellCommand.OpenPalette())
        assertTrue(controller.state.value.palette != null)
        listOf(
            studio.otherstuff.ambulando.linux.core.ShellCommand.NextTab,
            studio.otherstuff.ambulando.linux.core.ShellCommand.PreviousTab,
            studio.otherstuff.ambulando.linux.core.ShellCommand.SelectTab(1),
            studio.otherstuff.ambulando.linux.core.ShellCommand.MoveTab(-1),
            studio.otherstuff.ambulando.linux.core.ShellCommand.CloseTab,
        ).forEach { controller.dispatch(it) }
        runBlocking { delay(1_000) }
        val after = session.state.value
        assertEquals(SampleIds.DESIGN, after.chat?.channelId, "the tab in front did not change behind the palette")
        assertEquals(2, after.tabs.size, "no tab was closed behind the palette")
        assertEquals(SampleIds.GENERAL, after.tabs.first().key.channelId, "tabs were not moved behind the palette")
    }

    @Test
    fun lockHidesTabsPanelAndPaletteAndUnlockRestoresThem() = runDesktopComposeUiTest(width = 1400, height = 820) {
        val root = signedInAtGeneral()
        session.openChannel(SampleIds.DESIGN, newTab = true)
        await("Design tab") { it.chat?.channelId == SampleIds.DESIGN && it.tabs.size == 2 }
        session.selectTabNumber(1)
        await("General") { it.chat?.channelId == SampleIds.GENERAL && it.conversation.loaded }
        val controller = controller().also { it.showChannel() }
        show(controller, 1400.dp)
        waitForTag("open-thread-${root.id}")
        onNodeWithTag("open-thread-${root.id}").performClick()
        waitForTag("panel-composer")
        onNodeWithTag("panel-composer").performTextInput("typed right before lock")
        keys("panel-composer", listOf(Key.CtrlLeft), key = Key.K)
        waitForTag("palette")

        // Lock from the keyboard while the palette is open.
        keys("palette-query", listOf(Key.CtrlLeft, Key.ShiftLeft), key = Key.L)
        waitForTag("locked-shell")
        waitUntil(timeoutMillis = 10_000) { session.state.value.identity is IdentityView.Locked }
        listOf("palette", "tab-strip", "thread-panel", "message-list", "sidebar", "strip").forEach { onNodeWithTag(it).assertDoesNotExist() }
        onNodeWithText("#design", substring = true).assertDoesNotExist()
        onNodeWithText("typed right before lock", substring = true).assertDoesNotExist()
        screenshot("m2-locked-1400dp")
        assertNull(controller.state.value.palette)
        // The palette cannot be opened over the lock screen.
        keys("unlock-pin", listOf(Key.CtrlLeft), key = Key.K)
        waitForIdle()
        assertNull(controller.state.value.palette)
        onNodeWithTag("palette").assertDoesNotExist()

        onNodeWithTag("unlock-pin").performTextInput("4826")
        onNodeWithTag("unlock-submit").performClick()
        waitForTag("thread-panel")
        waitUntil(timeoutMillis = 10_000) { session.state.value.tabs.size == 2 }
        waitUntil(timeoutMillis = 10_000) { session.state.value.panel?.draft == "typed right before lock" }
        assertEquals(SampleIds.GENERAL, session.state.value.chat?.channelId)
        // Live again after unlock.
        tower.postAsMember(SampleIds.GENERAL, "Live after unlock, behind the thread")
        waitUntil(timeoutMillis = 20_000) { session.state.value.conversation.messages.any { it.body == "Live after unlock, behind the thread" } }
        // Closing the thread shows it in the channel.
        onNodeWithTag("thread-panel-close").performClick()
        waitForTag("tab-${SampleIds.DESIGN}")
        waitUntil(timeoutMillis = 20_000) { runCatching { onNodeWithText("Live after unlock, behind the thread", substring = true).assertExists() }.isSuccess }
    }

    @Test
    fun settingsHasEveryMacPageWithWorkingAndHonestlyDisabledControlsAndLockedSettingsIsTheUnlockSheet() = runDesktopComposeUiTest(width = 1280, height = 820) {
        signedInAtGeneral()
        val controller = controller(UiPreferences(lastRoute = "home"))
        show(controller, 1280.dp)
        waitForTag("sidebar")
        keys("sidebar", listOf(Key.CtrlLeft), key = Key.Comma)
        waitForTag("settings")
        // Profile first, with the name the workspace knows and where it comes from.
        onNodeWithTag("screen-title").assertTextEquals("Profile")
        onNodeWithTag("profile-header").assertExists()
        onNodeWithTag("profile-source", useUnmergedTree = true).assertExists()
        onNodeWithTag("settings-profiles-toggle").assertIsNotEnabled()
        screenshot("b8-settings-profile-light-1280")
        // The Mac's 13 pages, in its order and groups.
        val pages = SettingsPage.entries
        assertEquals(
            listOf("Profile", "Appearance", "Notifications", "Navigation", "Documents", "Identity", "Usage & Billing",
                "Manage Workspace", "Attention", "Agents", "Connection", "Advanced", "About"),
            pages.map { it.title },
        )
        pages.forEach { page ->
            onNodeWithTag("settings-pane-${page.key}").performClick()
            onNodeWithTag("screen-title").assertTextEquals(page.title)
            onNodeWithTag("settings-page-${page.key}").assertExists()
            screenshot("b8-settings-${page.key}-light-1280")
        }
        // Working controls back real functions; unsupported ones are disabled.
        onNodeWithTag("settings-pane-connection").performClick()
        onNodeWithText(SampleHosts.ORIGIN).assertExists()
        onNodeWithTag("settings-refresh").assertIsEnabled()
        onNodeWithTag("settings-pane-attention").performClick()
        onNodeWithTag("settings-attentionTypes-chat").assertIsNotEnabled()
        onNodeWithTag("settings-pane-identity").performClick()
        onNodeWithTag("settings-lock").assertIsEnabled()
        // Search narrows the index; Enter opens the first match.
        onNodeWithTag("settings-search").performTextInput("billing")
        onNodeWithTag("settings-pane-usage").assertExists()
        onNodeWithTag("settings-pane-profile").assertDoesNotExist()
        onNodeWithTag("screen-title").assertTextEquals("Usage & Billing")
        onNodeWithTag("settings-search").performTextInput("zzzz")
        onNodeWithTag("settings-no-match").assertExists()
        onNodeWithTag("window-close").performClick()
        waitForNoTag("settings")

        // Dark, at the Mac reference's matched size.
        controller.dispatch(ShellCommand.SetTheme(ThemePreference.Dark))
        keys("sidebar", listOf(Key.CtrlLeft), key = Key.Comma)
        waitForTag("settings")
        screenshot("b8-settings-profile-dark-1280")
        onNodeWithTag("settings-pane-appearance").performClick()
        screenshot("b8-settings-appearance-dark-1280")
        onNodeWithTag("settings-pane-identity").performClick()
        // Lock now closes Settings and shows the lock screen alone.
        onNodeWithTag("settings-lock").performClick()
        waitForTag("locked-shell")
        waitUntil(timeoutMillis = 10_000) { session.state.value.identity is IdentityView.Locked }
        onNodeWithTag("unlock-sheet").assertDoesNotExist()
        controller.dispatch(ShellCommand.SetTheme(ThemePreference.Light))
        waitForIdle()
        screenshot("b8-locked-before-sheet-light-1280")
        // Settings asked for while locked is the Mac's unlock sheet; nothing of a workspace is behind it.
        keys("unlock-pin", listOf(Key.CtrlLeft), key = Key.Comma)
        waitForTag("unlock-sheet")
        onNodeWithTag("unlock-sheet-title").assertTextEquals("Unlock to sync")
        onNodeWithTag("unlock-sheet-submit").assertIsNotEnabled()
        listOf("sidebar", "strip", "settings").forEach { onNodeWithTag(it).assertDoesNotExist() }
        screenshot("b8-unlock-sheet-light-1280")
        // Close returns to the lock screen; asking again and unlocking opens Settings.
        onNodeWithTag("unlock-sheet-close").performClick()
        waitForNoTag("unlock-sheet")
        keys("unlock-pin", listOf(Key.CtrlLeft), key = Key.Comma)
        waitForIdle()
        waitForTag("unlock-sheet")
        onNodeWithTag("unlock-sheet-pin").performTextInput("0000")
        onNodeWithTag("unlock-sheet-submit").performClick()
        waitForTag("unlock-sheet-notice")
        screenshot("b8-unlock-sheet-wrong-pin-light-1280")
        onNodeWithTag("unlock-sheet-pin").performTextInput("4826")
        onNodeWithTag("unlock-sheet-submit").performClick()
        waitForTag("settings")
        onNodeWithTag("unlock-sheet").assertDoesNotExist()
        onNodeWithTag("screen-title").assertTextEquals("Profile")
    }
}
