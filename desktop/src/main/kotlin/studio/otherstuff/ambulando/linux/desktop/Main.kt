package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.window.application
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import studio.otherstuff.ambulando.core.transport.OkHttpEventStreamTransport
import studio.otherstuff.ambulando.core.transport.OkHttpTransport
import studio.otherstuff.ambulando.linux.core.agents.AgentsController
import studio.otherstuff.ambulando.linux.core.agents.RuntimeAgentsSource
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactsController
import studio.otherstuff.ambulando.linux.core.work.RuntimeWorkSource
import studio.otherstuff.ambulando.linux.core.work.WorkController
import studio.otherstuff.ambulando.linux.core.artefacts.RuntimeArtefactSource
import studio.otherstuff.ambulando.linux.core.session.KeyringView
import studio.otherstuff.ambulando.linux.integration.artefacts.PortalUriOpener
import studio.otherstuff.ambulando.linux.integration.artefacts.WebKitArtefactHost
import studio.otherstuff.ambulando.linux.core.session.LinuxSession
import studio.otherstuff.ambulando.linux.core.session.SessionEnvironment
import studio.otherstuff.ambulando.linux.integration.secrets.KeyringIdentity
import studio.otherstuff.ambulando.linux.integration.secrets.ProcessSecretTool
import studio.otherstuff.ambulando.linux.integration.secrets.SecretService
import studio.otherstuff.ambulando.linux.integration.secrets.SecretServiceStatus
import java.io.File
import studio.otherstuff.ambulando.linux.core.BuildInfo
import studio.otherstuff.ambulando.linux.core.DiagnosticsReport
import studio.otherstuff.ambulando.linux.integration.Capabilities
import studio.otherstuff.ambulando.linux.integration.ColorSchemePortal
import studio.otherstuff.ambulando.linux.integration.FilePreferencesStore
import studio.otherstuff.ambulando.linux.integration.PlatformProbe
import studio.otherstuff.ambulando.linux.integration.XdgPaths
import java.awt.Dimension
import java.awt.Toolkit
import javax.imageio.ImageIO

fun main(args: Array<String>) {
    val build = BuildInfo.load()
    if ("--version" in args) {
        println("Ambulando ${build.fullLabel}")
        return
    }

    applyX11WindowClass()
    val paths = XdgPaths.current()
    val store = FilePreferencesStore(paths.preferencesFile)
    // A small local file read; it does not touch the network.
    val initial = store.load()
    val probe = PlatformProbe.current()
    val portal = ColorSchemePortal()
    // The account: PIN-sealed vault in XDG data, secrets in the desktop keyring, NIP-98 over HTTPS.
    // Cached workspace data lives beside it, so the whole data directory is private to this user.
    KeyringIdentity.ensurePrivateDirectory(paths.data)
    val keyringIdentity = KeyringIdentity(File(paths.data, "identity")) { profile -> SecretService(ProcessSecretTool(), profile) }
    val sessionScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val identityService = keyringIdentity.identityService()
    val transport = OkHttpTransport()
    val session = LinuxSession(
        SessionEnvironment(
            dataDirectory = paths.data,
            identity = identityService,
            transport = transport,
            events = OkHttpEventStreamTransport(),
            keyringStatus = {
                withContext(Dispatchers.IO) {
                    when (val status = keyringIdentity.keyring.probe()) {
                        SecretServiceStatus.Available -> KeyringView.Available
                        is SecretServiceStatus.Unavailable -> KeyringView.Unavailable(status.reason)
                    }
                }
            },
            mainDispatcher = Dispatchers.Main,
        ),
        sessionScope,
    )
    session.start()
    // HTML artefacts render only in the sandboxed viewer process installed with the app image; product UI stays Compose.
    val artefacts = ArtefactsController(
        session.state,
        RuntimeArtefactSource(session.runtimes, identityService),
        WebKitArtefactHost(
            helper = WebKitArtefactHost.installedHelper(System.getProperty("ambulando.appHome")),
            python = WebKitArtefactHost.systemPython(),
            installAdvice = WebKitArtefactHost.installAdvice(probe.facts().target),
        ),
        sessionScope,
        PortalUriOpener(),
    ).also { it.start() }
    // Read-only Autopilot status, signed by the unlocked account (never a bot identity).
    val agents = AgentsController(session.state, RuntimeAgentsSource(session.runtimes, identityService, transport), sessionScope).also { it.start() }
    // Tasks, artefacts and files from the local store, refreshed through the existing NStack record routes.
    val work = WorkController(session.state, RuntimeWorkSource(session.runtimes), sessionScope).also { it.start() }
    val icon = Thread.currentThread().contextClassLoader.getResourceAsStream("ambulando-icon.png")
        ?.use { ImageIO.read(it) }
        ?.let { BitmapPainter(it.toComposeImageBitmap()) }

    application {
        val scope = rememberCoroutineScope()
        val focus = remember { FocusRegions() }
        val controller = remember {
            AppController(
                initial = initial,
                store = store,
                scope = scope,
                io = Dispatchers.IO,
                build = build,
                readColorScheme = { portal.read() },
                gatherDiagnostics = { inputs ->
                    val facts = probe.facts()
                    DiagnosticsReport.build(
                        build = build,
                        platform = facts,
                        paths = paths.describe() + ("Preferences file" to paths.preferencesFile.path) + ("Identity" to keyringIdentity.directory.path),
                        capabilities = Capabilities.report(facts, inputs.colorScheme, Toolkit.getDefaultToolkit().javaClass.name, inputs.session, artefacts.state.value.viewer),
                        preferences = inputs.preferences,
                        preferencesProblem = inputs.preferencesProblem,
                        homeDirectory = System.getProperty("user.home"),
                    )
                },
                session = session,
                artefacts = artefacts,
                agents = agents,
                work = work,
            )
        }
        Window(
            onCloseRequest = {
                // Artefact viewer windows belong to this app; they close with it.
                artefacts.closeAll()
                // Let queued writes stay queued: they are durable and resume at the next start.
                runBlocking { withTimeoutOrNull(3_000) { session.close() } }
                sessionScope.cancel()
                exitApplication()
            },
            title = "Ambulando",
            icon = icon,
            // The Mac's default window size; the window manager may tile or resize it.
            state = rememberWindowState(size = DpSize(DEFAULT_WINDOW_WIDTH.dp, DEFAULT_WINDOW_HEIGHT.dp)),
            onPreviewKeyEvent = { handleShellKey(it, controller, focus) },
        ) {
            // A floor that keeps the compact layout usable; the window manager decides the actual size.
            window.minimumSize = Dimension(360, 420)
            AmbulandoApp(controller, focus)
        }
    }
}

/** The Mac main window's default size, used for the first window and for review captures. */
const val DEFAULT_WINDOW_WIDTH = 1280
const val DEFAULT_WINDOW_HEIGHT = 820
