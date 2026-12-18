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
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.graphics.toAwtImage
import javax.imageio.ImageIO
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import androidx.compose.ui.test.performTextClearance
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import studio.otherstuff.ambulando.linux.core.work.RuntimeWorkSource
import studio.otherstuff.ambulando.linux.core.work.WorkController
import studio.otherstuff.ambulando.core.sample.SampleHosts
import studio.otherstuff.ambulando.core.sample.SampleIds
import studio.otherstuff.ambulando.core.sample.SampleTower
import studio.otherstuff.ambulando.linux.core.BuildInfo
import studio.otherstuff.ambulando.linux.core.agents.AgentsController
import studio.otherstuff.ambulando.linux.core.agents.AgentsSource
import studio.otherstuff.ambulando.linux.core.agents.AutopilotControlPlane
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
 * The screens Pete compares with the Mac, rendered at the Mac capture sizes (the 1280 × 820 main window and a 900-wide half tile) in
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

    /**
     * The renders carry the generated build metadata (from `ambulando.build` and Git), never a test constant, so a
     * stale resource or a missed bump fails here instead of showing the wrong build in the evidence.
     */
    private val realBuild: BuildInfo = BuildInfo.load().also { info ->
        assertTrue(info != BuildInfo.UNKNOWN, "generated build metadata is missing")
        System.getProperty("ambulando.expectedBuild")?.toIntOrNull()?.let { expected ->
            assertEquals(expected, info.build, "generated build metadata is stale")
        }
    }

    /**
     * The read-only Agents section over a synthetic Autopilot (example host, throwaway key), so the walk proves the
     * sidebar still reaches the real Agents screen rather than a placeholder.
     */
    private val agents: AgentsController by lazy {
        val installation = NostrKeys.npub(NostrKeys.publicKeyHex(ByteArray(32) { 0x22 }))!!
        val id = AutopilotControlPlane.installationId(installation)!!
        AgentsController(
            session.state,
            object : AgentsSource {
                override suspend fun storedConnections(boundaryId: String) =
                    listOf(AutopilotControlPlane.StoredConnection("conn-1", "Sample Autopilot", id, "https://autopilot.example", installation))
                override suspend fun advertised(boundaryId: String) = emptyList<String>()
                override suspend fun status(boundaryId: String, target: AutopilotControlPlane.Target.Endpoint) = AutopilotControlPlane.Status(
                    target.origin.url, id, installation,
                    listOf(AutopilotControlPlane.Agent("helper", installation, "Synthetic helper", "Answers questions", canInstruct = false)),
                )
            },
            scope,
        ).also { it.start() }
    }

    /** Tasks, artefacts and files from the session's local store, refreshed from the SampleTower. */
    private val work: WorkController by lazy { WorkController(session.state, RuntimeWorkSource(session.runtimes), scope).also { it.start() } }

    private fun controller(theme: ThemePreference) = AppController(
        initial = PreferencesLoad(UiPreferences(theme = theme, lastRoute = "home")),
        store = object : PreferencesStore {
            override fun load() = PreferencesLoad(UiPreferences(theme = theme))
            override fun save(preferences: UiPreferences) {}
        },
        scope = scope,
        io = Dispatchers.Unconfined,
        build = realBuild,
        readColorScheme = { ColorSchemeReading(SystemColorScheme.Light, "test") },
        gatherDiagnostics = { DiagnosticsReport(emptyList()) },
        session = session,
        agents = agents,
        work = work,
    )

    private fun ComposeUiTest.show(controller: AppController, width: Dp, height: Dp, textScale: Float) {
        val focus = FocusRegions()
        setContent {
          val density = LocalDensity.current
          CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * textScale)) {
            val root = remember { FocusRequester() }
            Box(
                Modifier.size(width, height)
                    .onPreviewKeyEvent { handleShellKey(it, controller, focus) }
                    .focusRequester(root)
                    .focusable(),
            ) { AmbulandoApp(controller, focus) }
            LaunchedEffect(Unit) { root.requestFocus() }
          }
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

    private fun ComposeUiTest.assertShowsRealBuild() {
        val builds = onAllNodesWithTag("sidebar-build").fetchSemanticsNodes()
        assertTrue(builds.isNotEmpty(), "no build caption shown")
        onAllNodesWithTag("sidebar-build").fetchSemanticsNodes().forEach { node ->
            val text = node.config.getOrElseNullable(androidx.compose.ui.semantics.SemanticsProperties.Text) { null }?.joinToString { it.text }
            assertEquals("Build ${realBuild.build}", text)
        }
    }

    /** Waits until [count] is positive and unchanged for a second: the queued NStack list reads have landed. */
    private fun ComposeUiTest.settled(what: String, count: () -> Int) {
        var last = -1
        var since = System.currentTimeMillis()
        runCatching {
            waitUntil(timeoutMillis = 30_000) {
                val now = count()
                if (now != last) { last = now; since = System.currentTimeMillis() }
                now > 0 && System.currentTimeMillis() - since >= 1_000
            }
        }.onFailure { throw AssertionError("$what never settled; last count $last", it) }
        waitForIdle()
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

    private fun walk(theme: ThemePreference, width: Int, height: Int, textScale: Float = 1f) = runDesktopComposeUiTest(width = width, height = height) {
        val suffix = "${theme.name.lowercase()}-$width" + if (textScale != 1f) "-text${(textScale * 100).toInt()}" else ""
        val controller = controller(theme)
        session.start()
        await("no identity") { it.identity == IdentityView.None }
        show(controller, width.dp, height.dp, textScale)

        // Signed out: the Mac's import screen alone in the window, no navigation around it.
        waitForTag("identity-nsec")
        onNodeWithTag("sidebar").assertDoesNotExist()
        onNodeWithTag("strip").assertDoesNotExist()
        onNodeWithTag("onboarding-shell").assertExists()
        screenshot("01-signed-out-$suffix")

        // Signed-out Settings: the last index row (About) is either wholly inside the index, or the index shows a
        // scroll indicator; at the default text size every page fits without scrolling.
        onNodeWithTag("sidebar-settings").performClick()
        waitForTag("settings-index")
        val index = onNodeWithTag("settings-index").fetchSemanticsNode().boundsInRoot
        val about = onNodeWithTag("settings-pane-about").fetchSemanticsNode().boundsInRoot
        val aboutVisible = about.top >= index.top && about.bottom <= index.bottom
        if (textScale == 1f) assertTrue(aboutVisible, "About row clipped: $about outside $index")
        else assertTrue(aboutVisible || exists("settings-index-scrollbar"), "About row clipped with no scroll indicator")
        screenshot("01b-signed-out-settings-$suffix")
        onNodeWithTag("settings-pane-about").performScrollTo().performClick()
        waitForTag("settings-page-about")
        screenshot("01c-signed-out-settings-about-$suffix")
        onNodeWithTag("onboarding-back").performClick()
        waitForTag("identity-nsec")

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
        assertShowsRealBuild()
        screenshot("04-connect-$suffix")
        session.connect(SampleHosts.ORIGIN)
        val listed = await("workspaces") { s -> s.connect is ConnectView.Connected && s.workspaces.any { it.workspaceId == SampleIds.STUDIO } }
        waitForTag("open-workspace-${SampleIds.STUDIO}")
        screenshot("05-choose-workspace-$suffix")
        session.openWorkspace(listed.workspaces.first { it.workspaceId == SampleIds.STUDIO }.id)
        await("navigation") { it.navigation.channel(SampleIds.GENERAL) != null }

        // Signed in: sidebar, two-line header and the Deck (Mac Home). A sample member posts so Latest updates has
        // something from the last five days; the rest of the sample workspace is older.
        tower.postAsMember(SampleIds.GENERAL, "Can we review the launch checklist today?")
        waitForTag("sidebar")
        waitForTag("deck")
        onNodeWithTag("location-bar").assertExists()
        waitUntil(timeoutMillis = 20_000) { session.state.value.inbox.rows.any { "launch checklist" in it.excerpt || "launch checklist" in it.title } }
        val fresh = session.state.value.inbox.rows.first { "launch checklist" in it.excerpt || "launch checklist" in it.title }
        waitForTag("deck-row-${fresh.id}")
        screenshot("06-deck-$suffix")

        // Chat opens at the conversation inbox.
        onNodeWithTag("strip-chat").performClick()
        waitForTag("chat-inbox-toolbar")
        waitForTag("conversation-${fresh.id}")
        screenshot("07-chat-inbox-$suffix")

        // A scope opened in the sidebar and a channel in Chat.
        val scopeId = session.state.value.navigation.channel(SampleIds.GENERAL)!!.scopeId
        onNodeWithTag("scope-$scopeId").performClick()
        waitForTag("channel-${SampleIds.GENERAL}")
        onNodeWithTag("channel-${SampleIds.GENERAL}").performClick()
        val shown = await("general with a thread") { s -> s.chat?.channelId == SampleIds.GENERAL && s.conversation.messages.any { it.replyCount > 0 } }
        waitForTag("message-list")
        onNodeWithTag("composer").performTextInput("A draft typed on Linux")
        screenshot("08-channel-$suffix")

        // The thread as the Mac modal over the window.
        val root = shown.conversation.messages.first { it.replyCount > 0 }
        onNodeWithTag("open-thread-${root.id}").performClick()
        waitForTag("thread-panel")
        waitForTag("panel-list")
        // Mac controls Linux cannot use yet are present, disabled and say why.
        for (tag in listOf("panel-composer-files", "panel-composer-mention", "thread-panel-pin", "panel-list-reaction-quick-${root.id}")) {
            onNodeWithTag(tag).assertIsNotEnabled().assert(hasContentDescription("not available on Linux yet", substring = true))
        }
        screenshot("09-thread-modal-$suffix")
        onNodeWithTag("panel-composer").performKeyInput { pressKey(Key.Escape) }
        waitUntil(timeoutMillis = 5_000) { !exists("thread-panel") }

        // New thread from the inbox: choose a channel, then the composer.
        onNodeWithTag("strip-chat").performClick()
        waitForTag("chat-inbox-new")
        onNodeWithTag("chat-inbox-new").performClick()
        waitForTag("new-thread")
        screenshot("10-new-thread-choose-$suffix")
        onNodeWithTag("new-thread-option-${SampleIds.GENERAL}").performClick()
        waitUntil(timeoutMillis = 10_000) { session.state.value.chat?.channelId == SampleIds.GENERAL }
        screenshot("11-new-thread-compose-$suffix")
        onNodeWithTag("new-thread-cancel").performClick()
        waitUntil(timeoutMillis = 5_000) { !exists("new-thread") }

        // The command palette over the shell.
        onNodeWithTag("chat-inbox-search").requestFocus()
        chord(listOf(Key.CtrlLeft, Key.K))
        waitForTag("palette")
        onNodeWithTag("palette-query").performTextInput("des")
        screenshot("12-palette-$suffix")
        chord(listOf(Key.Escape))

        // Tasks (Ctrl+3): the Mac list over the sample workspace's real tasks, then the board.
        chord(listOf(Key.CtrlLeft, Key.Three))
        runCatching { waitForTag("tasks-page") }
            .onFailure { throw AssertionError("after Ctrl+3 the route was ${controller.state.value.route}", it) }
        settled("tasks") { work.state.value.snapshot.tasks.size }
        val task = work.state.value.snapshot.tasks.first()
        waitForTag("task-row-${task.id}")
        onNodeWithTag("tasks-new").assertIsNotEnabled().assert(hasContentDescription("not available on Linux yet", substring = true))
        onNodeWithTag("section-status").assertDoesNotExist()
        screenshot("13-tasks-$suffix")
        // The search filters the local list.
        onNodeWithTag("tasks-search").performTextInput(task.title)
        waitForIdle()
        onNodeWithTag("task-row-${task.id}").assertExists()
        screenshot("13b-tasks-search-$suffix")
        onNodeWithTag("tasks-search").performTextClearance()
        onNodeWithTag("tasks-layout-board").performClick()
        waitForTag("tasks-board")
        screenshot("13c-tasks-board-$suffix")
        onNodeWithTag("tasks-layout-list").performClick()

        // Artefacts (Ctrl+4) and Files (Ctrl+5): the sample docs, artefact files, folders and files.
        // The test root takes keys only through a focused node (the real window takes them at window level).
        onNodeWithTag("tasks-search").requestFocus()
        chord(listOf(Key.CtrlLeft, Key.Four))
        runCatching { waitForTag("artefacts-page") }
            .onFailure { throw AssertionError("after Ctrl+4 the route was ${controller.state.value.route}", it) }
        settled("artefacts") { work.state.value.snapshot.artefacts.size }
        waitForTag("artefact-row-${work.state.value.snapshot.artefacts.first().id}")
        screenshot("13d-artefacts-$suffix")
        onNodeWithTag("artefacts-search").requestFocus()
        chord(listOf(Key.CtrlLeft, Key.Five))
        waitForTag("files-page")
        settled("files") { work.state.value.snapshot.files.size + work.state.value.snapshot.folders.size }
        screenshot("13e-files-$suffix")

        // The Mac place pages Linux cannot fill yet: the Mac frame, disabled controls, no rows.
        onNodeWithTag("sidebar-inbox").performClick()
        waitForTag("inbox-page")
        onNodeWithTag("inbox-capture").assertIsNotEnabled()
        screenshot("14a-inbox-$suffix")
        onNodeWithTag("sidebar-goals").performClick()
        waitUntil(timeoutMillis = 5_000) { controller.state.value.route == Route.Place(studio.otherstuff.ambulando.linux.core.Destination.Goals) }
        waitForTag("goals-page")
        screenshot("14-goals-$suffix")
        onNodeWithTag("sidebar-routines").performClick()
        waitForTag("routines-page")
        screenshot("14c-routines-$suffix")
        onNodeWithTag("sidebar-apps").performClick()
        waitForTag("apps-page")
        screenshot("14d-apps-$suffix")
        // Agents stays the supported read-only section, reached from the sidebar, now in the Mac roster layout.
        onNodeWithTag("sidebar-agents").performClick()
        waitForTag("agents-status")
        onNodeWithText("Synthetic helper").assertExists()
        screenshot("14b-agents-$suffix")
        onNodeWithTag("agent-row").performClick()
        waitForTag("agent-detail")
        assertTrue(onAllNodesWithText("Read only for you").fetchSemanticsNodes().size >= 2)
        screenshot("14e-agent-detail-$suffix")
        onNodeWithTag("agents-settings").performClick()
        waitForTag("agents-status")
        // The Deck's In progress lists the local in-progress tasks.
        onNodeWithTag("sidebar-home").performClick()
        waitForTag("deck-in-progress")
        screenshot("06b-deck-in-progress-$suffix")
        onNodeWithTag("sidebar-workspace-menu").performClick()
        waitForTag("sidebar-lock")
        assertShowsRealBuild()
        screenshot("15-workspace-menu-$suffix")
        onNodeWithTag("sidebar-settings").performClick()
        waitUntil(timeoutMillis = 5_000) { onAllNodes(isRoot()).fetchSemanticsNodes().size == 1 }
        runCatching { waitUntil(timeoutMillis = 5_000) { controller.state.value.route == Route.Settings } }
            .onFailure { throw AssertionError("route after the Settings menu item was ${controller.state.value.route}", it) }
        waitForTag("settings")
        screenshot("16-settings-$suffix")
        onNodeWithTag("window-close").performClick()
        waitUntil(timeoutMillis = 5_000) { !exists("settings") }
        onNodeWithTag("screen-title").requestFocus()
        chord(listOf(Key.CtrlLeft, Key.ShiftLeft, Key.D))
        waitForTag("diagnostics-window")
        screenshot("17-diagnostics-$suffix")
        onNodeWithTag("window-close").performClick()
        waitUntil(timeoutMillis = 5_000) { !exists("diagnostics-window") }
        onNodeWithTag("screen-title").requestFocus()

        // Lock: the full-window lock screen replaces everything.
        chord(listOf(Key.CtrlLeft, Key.ShiftLeft, Key.L))
        await("locked") { it.identity is IdentityView.Locked }
        waitForTag("unlock-pin")
        onNodeWithTag("sidebar").assertDoesNotExist()
        screenshot("18-locked-$suffix")
        onNodeWithTag("unlock-pin").performTextInput("1111")
        onNodeWithTag("unlock-submit").performClick()
        waitForTag("session-notice")
        screenshot("19-locked-wrong-pin-$suffix")
    }

    @Test fun lightAtTheMacWindowSize() = walk(ThemePreference.Light, DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT)
    @Test fun darkAtTheMacWindowSize() = walk(ThemePreference.Dark, DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT)
    @Test fun lightAtAHalfTile() = walk(ThemePreference.Light, 900, 820)
    @Test fun darkAtAHalfTile() = walk(ThemePreference.Dark, 900, 820)
    @Test fun lightAtTheNarrowWidth() = walk(ThemePreference.Light, 760, 820)
    @Test fun darkAtTheNarrowWidth() = walk(ThemePreference.Dark, 760, 820)
    @Test fun lightWithLargerText() = walk(ThemePreference.Light, DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT, 1.3f)
    @Test fun lightWithLargestText() = walk(ThemePreference.Light, DEFAULT_WINDOW_WIDTH, DEFAULT_WINDOW_HEIGHT, 1.75f)
    @Test fun darkWithLargestTextNarrow() = walk(ThemePreference.Dark, 760, 820, 1.75f)
}
