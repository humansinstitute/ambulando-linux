package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import kotlinx.coroutines.Dispatchers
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
                        paths = paths.describe() + ("Preferences file" to paths.preferencesFile.path),
                        capabilities = Capabilities.report(facts, inputs.colorScheme, Toolkit.getDefaultToolkit().javaClass.name),
                        preferences = inputs.preferences,
                        preferencesProblem = inputs.preferencesProblem,
                        homeDirectory = System.getProperty("user.home"),
                    )
                },
            )
        }
        Window(
            onCloseRequest = ::exitApplication,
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
