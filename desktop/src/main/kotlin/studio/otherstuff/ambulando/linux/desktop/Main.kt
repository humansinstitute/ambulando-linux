package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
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
import studio.otherstuff.ambulando.linux.core.session.KeyringView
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
    val session = LinuxSession(
        SessionEnvironment(
            dataDirectory = paths.data,
            identity = keyringIdentity.identityService(),
            transport = OkHttpTransport(),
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
                        capabilities = Capabilities.report(facts, inputs.colorScheme, Toolkit.getDefaultToolkit().javaClass.name, inputs.session),
                        preferences = inputs.preferences,
                        preferencesProblem = inputs.preferencesProblem,
                        homeDirectory = System.getProperty("user.home"),
                    )
                },
                session = session,
            )
        }
        Window(
            onCloseRequest = {
                // Let queued writes stay queued: they are durable and resume at the next start.
                runBlocking { withTimeoutOrNull(3_000) { session.close() } }
                sessionScope.cancel()
                exitApplication()
            },
            title = "Ambulando",
            icon = icon,
            onPreviewKeyEvent = { handleShellKey(it, controller, focus) },
        ) {
            // A floor that keeps the compact layout usable; the window manager decides the actual size.
            window.minimumSize = Dimension(360, 420)
            AmbulandoApp(controller, focus)
        }
    }
}
