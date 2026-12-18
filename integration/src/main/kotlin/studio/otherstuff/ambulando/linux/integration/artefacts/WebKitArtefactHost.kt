package studio.otherstuff.ambulando.linux.integration.artefacts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHost
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostAvailability
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostEvent
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostExit
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactWindowHandle
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactWindowListener
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.io.OutputStream
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The Linux artefact viewer: one `artefact-host.py` process (WebKitGTK 6.0 in a
 * GTK 4 window, web process sandboxed by bubblewrap) per open artefact. This is
 * the only place Ambulando renders HTML; product UI stays in Compose.
 *
 * Protocol (JSON lines): the app writes the spec from `ArtefactHostPolicy.hostSpec`,
 * then optionally `{"cmd":"close"}`; the viewer answers with event lines. Closing
 * stdin, which also happens when this JVM exits or crashes, ends the viewer.
 *
 * The child gets a minimal environment ([ALLOWED_ENV]); nothing that could
 * disable the WebKit sandbox (`WEBKIT_*`), preload code (`LD_*`) or change
 * Python's import path reaches it, and Python runs isolated (`-I`).
 *
 * Verified on: Ubuntu 24.04 container (Xvfb and headless sway); see
 * `integration/README.md`. Not yet verified on Omarchy.
 */
class WebKitArtefactHost(
    /** The installed helper script; null or missing means the viewer is unavailable. */
    private val helper: File?,
    /** Absolute path of the system Python 3 (needs PyGObject); see [systemPython]. */
    private val python: String?,
    /** Install advice for the target, shown when something is missing. */
    private val installAdvice: String?,
    private val environment: Map<String, String> = System.getenv(),
    /** Test only: extra helper arguments (for example `--selftest`). */
    private val extraArguments: List<String> = emptyList(),
    private val graceMillis: Long = 3_000,
) : ArtefactHost {
    private val live: MutableSet<Window> = Collections.synchronizedSet(LinkedHashSet())

    init {
        // Best effort on normal JVM exit; a crash closes the pipes and the viewer stops by itself.
        Runtime.getRuntime().addShutdownHook(Thread({ synchronized(live) { live.toList() }.forEach { it.terminateNow() } }, "artefact-host-shutdown"))
    }

    fun command(vararg arguments: String): List<String> =
        listOf(python ?: "python3", "-I", helper?.absolutePath ?: "artefact-host.py") + arguments

    /** The child environment: only what a GTK window needs to find the session, display and locale. */
    fun childEnvironment(): Map<String, String> = environment.filter { (k, _) -> k in ALLOWED_ENV || k.startsWith("LC_") }

    override suspend fun availability(): ArtefactHostAvailability = withContext(Dispatchers.IO) {
        if (helper == null || !helper.isFile) return@withContext ArtefactHostAvailability.Unavailable("The artefact viewer is not installed with this build.", null)
        if (python == null) return@withContext ArtefactHostAvailability.Unavailable("Python 3 is not installed.", installAdvice)
        val pb = ProcessBuilder(command("--check")).redirectError(ProcessBuilder.Redirect.DISCARD)
        pb.environment().clear()
        pb.environment().putAll(childEnvironment())
        val process = try { pb.start() } catch (e: Exception) {
            return@withContext ArtefactHostAvailability.Unavailable("The artefact viewer could not start.", installAdvice)
        }
        process.outputStream.close()
        // The report is one short line, far below the pipe buffer, so waiting first cannot block the child.
        if (!process.waitFor(15, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            return@withContext ArtefactHostAvailability.Unavailable("The artefact viewer did not answer.", installAdvice)
        }
        val out = process.inputStream.use { it.readNBytes(16 * 1024).toString(Charsets.UTF_8) }
        interpretCheck(out, installAdvice)
    }

    override fun open(spec: JsonObject, listener: ArtefactWindowListener): ArtefactWindowHandle {
        val h = helper?.takeIf { it.isFile } ?: throw IllegalStateException("artefact viewer not installed")
        val pb = ProcessBuilder(listOf(python ?: "python3", "-I", h.absolutePath) + extraArguments)
            .redirectError(ProcessBuilder.Redirect.INHERIT)
        pb.environment().clear()
        pb.environment().putAll(childEnvironment())
        val process = pb.start()
        val window = Window(process, listener)
        live += window
        window.start(spec)
        return window
    }

    private inner class Window(private val process: Process, private val listener: ArtefactWindowListener) : ArtefactWindowHandle {
        private val requested = AtomicBoolean(false)
        private val stdin: OutputStream = process.outputStream
        @Volatile private var lastClosed: String? = null

        override val alive: Boolean get() = process.isAlive

        fun start(spec: JsonObject) {
            Thread({ readEvents() }, "artefact-host-events").apply { isDaemon = true; start() }
            try {
                synchronized(stdin) {
                    stdin.write((spec.toString() + "\n").toByteArray(Charsets.UTF_8))
                    stdin.flush()
                }
            } catch (e: Exception) {
                // The viewer refused or ended early; its exit is reported by the reader.
                terminateNow()
            }
        }

        private fun readEvents() {
            try {
                BufferedReader(InputStreamReader(process.inputStream, Charsets.UTF_8)).use { reader ->
                    while (true) {
                        val line = readBoundedLine(reader) ?: break
                        val event = ArtefactHostEvent.parse(line) ?: continue
                        if (event is ArtefactHostEvent.Closed) lastClosed = event.reason
                        runCatching { listener.onEvent(event) }
                    }
                }
            } catch (_: Exception) {
                // Stream closed: the process is ending.
            }
            val code = try {
                if (process.waitFor(graceMillis, TimeUnit.MILLISECONDS)) process.exitValue() else { terminateNow(); null }
            } catch (_: InterruptedException) { null }
            live.remove(this)
            runCatching { listener.onExit(ArtefactHostExit(code, requested.get(), lastClosed)) }
        }

        override fun close() {
            if (!requested.compareAndSet(false, true)) return
            try {
                synchronized(stdin) {
                    stdin.write(CLOSE_COMMAND)
                    stdin.flush()
                    stdin.close()
                }
            } catch (_: Exception) {
                // Already gone.
            }
            Thread({
                try {
                    if (!process.waitFor(graceMillis, TimeUnit.MILLISECONDS)) terminateNow()
                } catch (_: InterruptedException) {
                    terminateNow()
                }
            }, "artefact-host-close").apply { isDaemon = true; start() }
        }

        /** Ends the viewer and its WebKit children without waiting for a clean close. */
        fun terminateNow() {
            requested.set(true)
            runCatching { stdin.close() }
            process.descendants().forEach { runCatching { it.destroyForcibly() } }
            process.destroyForcibly()
        }
    }

    companion object {
        private val CLOSE_COMMAND = "{\"cmd\":\"close\"}\n".toByteArray(Charsets.UTF_8)

        /** What a GTK 4 window needs from the session. Everything else, including WEBKIT_*, LD_* and PYTHON*, is dropped. */
        val ALLOWED_ENV = setOf(
            "HOME", "USER", "LOGNAME", "LANG", "LANGUAGE", "PATH",
            "DISPLAY", "XAUTHORITY", "WAYLAND_DISPLAY", "XDG_RUNTIME_DIR", "XDG_SESSION_TYPE", "XDG_CURRENT_DESKTOP",
            "XDG_DATA_DIRS", "XDG_CONFIG_DIRS", "XDG_DATA_HOME", "XDG_CONFIG_HOME", "XDG_CACHE_HOME", "XDG_STATE_HOME",
            "DBUS_SESSION_BUS_ADDRESS", "GDK_BACKEND", "GDK_SCALE", "GDK_DPI_SCALE", "GTK_THEME", "XCURSOR_THEME", "XCURSOR_SIZE",
        )

        private const val MAX_LINE = ArtefactHostEvent.MAX_LINE

        /** Reads one line, discarding oversized ones; null at end of stream. */
        internal fun readBoundedLine(reader: BufferedReader): String? {
            val sb = StringBuilder()
            var overflow = false
            while (true) {
                val c = reader.read()
                if (c < 0) return if (sb.isEmpty() && !overflow) null else if (overflow) "" else sb.toString()
                if (c == '\n'.code) return if (overflow) "" else sb.toString()
                if (sb.length < MAX_LINE) sb.append(c.toChar()) else overflow = true
            }
        }

        /** Maps the helper's `--check` report to what the Artefacts section shows. Anything unclear is unavailable. */
        fun interpretCheck(output: String, advice: String?): ArtefactHostAvailability {
            val report = runCatching { Json.parseToJsonElement(output.trim().lines().lastOrNull().orEmpty()).jsonObject }.getOrNull()
                ?: return ArtefactHostAvailability.Unavailable("WebKitGTK 6.0 for Python is not installed.", advice)
            fun s(k: String) = (report[k] as? JsonPrimitive)?.takeIf { it.isString }?.content
            if ((report["ok"] as? JsonPrimitive)?.booleanOrNull == true) {
                return ArtefactHostAvailability.Available("WebKitGTK ${s("webkit") ?: "?"}, GTK ${s("gtk") ?: "?"}, bubblewrap sandbox")
            }
            return when (s("problem")) {
                "webkit" -> ArtefactHostAvailability.Unavailable("WebKitGTK 6.0 for Python is not installed.", advice)
                "bwrap" -> ArtefactHostAvailability.Unavailable("bubblewrap is not installed, so web content cannot be sandboxed.", advice)
                "sandbox" -> ArtefactHostAvailability.Unavailable(
                    "This system does not let bubblewrap create the web content sandbox, so artefacts stay closed.",
                    SANDBOX_BLOCKED_ADVICE,
                )
                "environment" -> ArtefactHostAvailability.Unavailable("The environment would weaken the web content sandbox.", null)
                "display" -> ArtefactHostAvailability.Unavailable("No graphical session was found for the viewer window.", null)
                else -> ArtefactHostAvailability.Unavailable("The artefact viewer cannot run here.", advice)
            }
        }

        /** The packages the viewer needs on each target (also installed by `install.sh --install-deps`). */
        fun installAdvice(target: studio.otherstuff.ambulando.linux.core.TargetKind): String? = when (target) {
            studio.otherstuff.ambulando.linux.core.TargetKind.Omarchy -> "Install it with: sudo pacman -S --needed $OMARCHY_PACKAGES"
            studio.otherstuff.ambulando.linux.core.TargetKind.Ubuntu -> "Install it with: sudo apt-get install -y $UBUNTU_PACKAGES"
            else -> null
        }

        /** Shown when the system blocks the sandbox (for example Ubuntu 24.04's AppArmor user-namespace restriction). */
        const val SANDBOX_BLOCKED_ADVICE =
            "On Ubuntu 24.04 and later, AppArmor blocks the unprivileged user namespaces the sandbox needs. Ambulando does not change that policy for you; see the artefact viewer section of packaging/linux/README.md."

        const val OMARCHY_PACKAGES = "webkitgtk-6.0 python-gobject bubblewrap xdg-dbus-proxy"
        const val UBUNTU_PACKAGES = "gir1.2-webkit-6.0 gir1.2-gtk-4.0 python3-gi bubblewrap xdg-dbus-proxy"

        /** The system Python 3, never a user shim that may lack PyGObject. */
        fun systemPython(candidates: List<String> = listOf("/usr/bin/python3", "/bin/python3", "/usr/local/bin/python3")): String? =
            candidates.firstOrNull { File(it).canExecute() }

        /** The helper inside an installed app image (`<app>/libexec/artefact-host/artefact-host.py`). */
        fun installedHelper(appHome: String?): File? =
            appHome?.let { File(it, "libexec/artefact-host/artefact-host.py") }?.takeIf { it.isFile }
    }
}
