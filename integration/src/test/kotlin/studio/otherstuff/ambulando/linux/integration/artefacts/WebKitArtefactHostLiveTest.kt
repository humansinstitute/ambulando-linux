package studio.otherstuff.ambulando.linux.integration.artefacts

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assume.assumeTrue
import org.junit.Test
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostEvent
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostExit
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostPolicy
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactWindowListener
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue
import kotlin.test.fail

/**
 * The real viewer on a real Linux display: WebKitGTK 6.0, bubblewrap and a
 * loopback sentinel that logs every request reaching it. Skipped unless
 * `AMBULANDO_LIVE_VIEWER=1`; run it with `packaging/linux/tests/artefact-host-live.sh`
 * on a disposable machine or a real target, never against real content.
 *
 * - `AMBULANDO_LIVE_SENTINEL`: loopback origin of the sentinel, for example `http://127.0.0.1:18089`
 * - `AMBULANDO_LIVE_SENTINEL_LOG`: the sentinel's log file
 * - `AMBULANDO_LIVE_HELPER`: the helper to test (default: the tracked one)
 * - `AMBULANDO_LIVE_INPUT=xdotool`: also send real X11 pointer and key input (XTEST)
 */
class WebKitArtefactHostLiveTest {
    private val enabled = System.getenv("AMBULANDO_LIVE_VIEWER") == "1"
    private val sentinel = System.getenv("AMBULANDO_LIVE_SENTINEL").orEmpty()
    private val sentinelLog = System.getenv("AMBULANDO_LIVE_SENTINEL_LOG")?.let(::File)
    private val python = WebKitArtefactHost.systemPython()
    private val helper = System.getenv("AMBULANDO_LIVE_HELPER")?.let(::File)
        ?: listOf(File("artefact-host/artefact-host.py"), File("integration/artefact-host/artefact-host.py")).map { it.absoluteFile }.firstOrNull { it.isFile } ?: File("artefact-host/artefact-host.py").absoluteFile

    private fun requireLive() {
        assumeTrue("set AMBULANDO_LIVE_VIEWER=1 to run the live viewer checks", enabled)
        assertTrue(sentinel.matches(Regex("http://127\\.0\\.0\\.1:\\d+")), "AMBULANDO_LIVE_SENTINEL must be a loopback origin")
        assertTrue(sentinelLog?.isFile == true, "AMBULANDO_LIVE_SENTINEL_LOG must name the sentinel's log")
        assertNotNull(python, "system python3 not found")
        assertTrue(helper.isFile, "helper not found at $helper")
    }

    private fun probeHtml(): String =
        javaClass.getResource("/artefacts/probe-artefact.html")!!.readText().replace("SENTINEL", sentinel)

    private fun sentinelLines(): Int = sentinelLog!!.readLines().size

    private class Recorder : ArtefactWindowListener {
        val events = CopyOnWriteArrayList<ArtefactHostEvent>()
        val exited = CountDownLatch(1)
        @Volatile var exit: ArtefactHostExit? = null
        override fun onEvent(event: ArtefactHostEvent) { events += event }
        override fun onExit(exit: ArtefactHostExit) { this.exit = exit; exited.countDown() }
        fun awaitExit(seconds: Long = 40): ArtefactHostExit {
            assertTrue(exited.await(seconds, TimeUnit.SECONDS), "viewer did not exit; events $events")
            return exit!!
        }
        fun awaitEvent(seconds: Long = 30, predicate: (ArtefactHostEvent) -> Boolean): ArtefactHostEvent {
            val end = System.currentTimeMillis() + seconds * 1000
            while (true) {
                events.firstOrNull(predicate)?.let { return it }
                if (exited.count == 0L) fail("viewer exited first: $exit; events $events")
                if (System.currentTimeMillis() > end) fail("event not seen; events $events")
                Thread.sleep(20)
            }
        }
    }

    private fun selfTest(holdMillis: Int, during: (Recorder) -> Unit = {}): JsonObject {
        val host = WebKitArtefactHost(helper, python, null, extraArguments = listOf("--selftest", holdMillis.toString()))
        val recorder = Recorder()
        host.open(ArtefactHostPolicy.hostSpec("Synthetic counter", probeHtml()), recorder)
        recorder.awaitEvent { it is ArtefactHostEvent.Loaded }
        during(recorder)
        val result = recorder.awaitEvent(holdMillis / 1000L + 30) { it is ArtefactHostEvent.SelfTest } as ArtefactHostEvent.SelfTest
        val exit = recorder.awaitExit()
        assertEquals(0, exit.code, "viewer exit; events ${recorder.events}")
        return result.raw
    }

    private fun JsonObject.probe(key: String): String? = (this["probe"]?.jsonObject?.get(key) as? JsonPrimitive)?.content

    @Test fun productionViewerSendsNothingAndExposesNothing() {
        requireLive()
        val before = sentinelLines()
        val raw = selfTest(6_000)
        Thread.sleep(1_500) // late requests would still reach the sentinel
        assertEquals(before, sentinelLines(), "requests escaped the viewer: ${sentinelLog!!.readLines().drop(before)}")
        println("live-selftest " + raw)
        assertEquals("true", raw.probe("script"))
        assertEquals("2", raw.probe("interactive_counter"))
        listOf("bridge_webkit", "bridge_nostr", "bridge_amb_review").forEach { assertEquals("undefined", raw.probe(it), it) }
        assertEquals("null", raw.probe("origin"))
        assertEquals("null", raw.probe("local_storage"))
        assertEquals("null", raw.probe("window_open"))
        assertEquals("value=", raw.probe("cookie"))
        assertTrue(raw.probe("eval")!!.startsWith("threw:"), "eval must be blocked")
        listOf("fetch_http", "fetch_file", "xhr", "websocket", "eventsource", "img_http", "script_src", "stylesheet", "geolocation", "clipboard")
            .forEach { assertTrue(raw.probe(it)!!.let { v -> v.startsWith("rejected") || v == "timeout" }, "$it = ${raw.probe(it)}") }
        assertEquals("resolved:load", raw.probe("img_data_positive_control"))
        assertEquals("about:blank", raw["uri"]?.jsonPrimitive?.content)
        val web = raw["sandbox"]!!.jsonObject["web_processes"]!!.jsonArray
        assertTrue(web.isNotEmpty(), "no web process found")
        // WebKit keeps the IPC namespace on X11 (shared memory with the X server); on Wayland it is separate too.
        val wayland = System.getenv("WAYLAND_DISPLAY") != null && System.getenv("GDK_BACKEND") != "x11"
        web.forEach { p ->
            (listOf("mnt", "net", "pid", "user") + if (wayland) listOf("ipc") else emptyList()).forEach { ns ->
                assertEquals("true", p.jsonObject["separate_${ns}_ns"]?.jsonPrimitive?.content, "web process shares the $ns namespace")
            }
            assertEquals("2", p.jsonObject["seccomp"]?.jsonPrimitive?.content, "web process has no seccomp filter")
            assertEquals("false", p.jsonObject["app_channel_inherited"]?.jsonPrimitive?.content, "web process holds the app's pipes")
        }
        // The viewer inspected the web process on a blank page before the artefact reached it.
        val probed = raw["verified_before_content"]?.jsonObject?.get("web_processes")?.jsonArray
        assertTrue(probed != null && probed.isNotEmpty(), "sandbox not verified before content: ${raw["verified_before_content"]}")
    }

    @Test fun viewerRefusesWhenTheWebProcessIsNotSandboxed() {
        requireLive()
        val wrapper = File(javaClass.getResource("/artefacts/unsandboxed-viewer.py")!!.toURI())
        val before = sentinelLines()
        val pb = ProcessBuilder(python, "-I", wrapper.path, helper.path).redirectError(ProcessBuilder.Redirect.INHERIT)
        pb.environment().clear()
        pb.environment().putAll(WebKitArtefactHost(helper, python, null).childEnvironment())
        pb.environment()["WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS"] = "1"
        val p = pb.start()
        // Keep stdin open, as the app does: closing it would end the viewer before the check runs.
        p.outputStream.write((ArtefactHostPolicy.hostSpec("Unsandboxed", probeHtml()).toString() + "\n").toByteArray())
        p.outputStream.flush()
        val out = p.inputStream.bufferedReader().readText()
        assertTrue(p.waitFor(60, TimeUnit.SECONDS), "viewer did not stop")
        runCatching { p.outputStream.close() }
        Thread.sleep(1_500)
        println("live-unsandboxed " + out.lines().filter { it.isNotBlank() }.joinToString(" | "))
        val events = out.lines().mapNotNull { ArtefactHostEvent.parse(it) }
        assertTrue(events.any { it is ArtefactHostEvent.Failed && it.message.contains("sandbox not verified") }, "no refusal: $events")
        assertTrue(events.contains(ArtefactHostEvent.Closed("sandbox-unverified")), "not closed as unverified: $events")
        assertTrue(events.none { it == ArtefactHostEvent.Loaded }, "artefact content was shown without a sandbox")
        assertEquals(before, sentinelLines(), "the unsandboxed run reached the network")
    }

    @Test fun unprotectedControlIsDetectedBySentinel() {
        requireLive()
        val control = File(javaClass.getResource("/artefacts/unprotected-control.py")!!.toURI())
        val page = File.createTempFile("probe", ".html").apply { writeText(probeHtml()); deleteOnExit() }
        val before = sentinelLines()
        val p = ProcessBuilder(python, "-I", control.path, page.path, "6").inheritIO().start()
        assertTrue(p.waitFor(60, TimeUnit.SECONDS))
        Thread.sleep(1_000)
        page.delete()
        val hits = sentinelLines() - before
        println("live-control sentinel hits=$hits")
        assertTrue(hits > 0, "the probe reached nothing without protection; the sentinel check is not sensitive")
    }

    @Test fun closingFromTheAppEndsTheViewerAndItsWebProcesses() {
        requireLive()
        val host = WebKitArtefactHost(helper, python, null)
        val windows = (1..2).map { i ->
            val r = Recorder()
            val handle = host.open(ArtefactHostPolicy.hostSpec("Artefact $i", probeHtml()), r)
            r.awaitEvent { it is ArtefactHostEvent.Loaded }
            Triple(handle, r, descendantsOfHelpers())
        }
        val tree = windows.flatMap { it.third }.distinct()
        assertTrue(tree.any { it.info().command().orElse("").contains("WebKitWebProcess") }, "no web process started")
        windows.forEach { it.first.close() }
        windows.forEach { (_, r, _) ->
            val exit = r.awaitExit(10)
            assertTrue(exit.requested)
            assertEquals("app-request", exit.lastClosedReason)
        }
        assertGone(tree, 10)
    }

    @Test fun killingTheAppProcessEndsTheViewer() {
        requireLive()
        val java = ProcessHandle.current().info().command().orElse("java")
        val driver = ProcessBuilder(java, "-cp", System.getProperty("java.class.path"), LiveViewerDriver::class.java.name, helper.path, python!!, sentinel)
            .redirectError(ProcessBuilder.Redirect.INHERIT).start()
        val loaded = driver.inputStream.bufferedReader().readLine()
        assertEquals("LOADED", loaded)
        Thread.sleep(1_000)
        val tree = driver.toHandle().descendants().toList()
        assertTrue(tree.any { it.info().command().orElse("").contains("python") }, "viewer not running under the driver")
        assertTrue(tree.any { it.info().command().orElse("").contains("WebKitWebProcess") }, "no web process under the driver")
        driver.destroyForcibly() // SIGKILL: no shutdown hook runs
        assertTrue(driver.waitFor(10, TimeUnit.SECONDS))
        assertGone(tree, 10)
    }

    @Test fun realPointerAndKeyInputReachTheArtefact() {
        requireLive()
        assumeTrue("set AMBULANDO_LIVE_INPUT=xdotool on an X11 display", System.getenv("AMBULANDO_LIVE_INPUT") == "xdotool")
        var linkClick: ArtefactHostEvent? = null
        val raw = selfTest(14_000) { recorder ->
            Thread.sleep(2_000)
            val id = run("xdotool", "search", "--sync", "--classname", ArtefactHostPolicy.WINDOW_APP_ID).lines().first().trim()
            val geometry = run("xdotool", "getwindowgeometry", "--shell", id).lines().associate { it.substringBefore('=') to it.substringAfter('=') }
            val width = geometry.getValue("WIDTH").toInt()
            // The probe's button sits at the left of a 560 px card centred in the window.
            val x = (width / 2 - 280 + 20 + 45).coerceAtLeast(70)
            run("xdotool", "windowfocus", "--sync", id)
            run("xdotool", "mousemove", "--window", id, x.toString(), "155", "click", "1")
            Thread.sleep(300)
            run("xdotool", "key", "space")
            Thread.sleep(300)
            // A real click on the probe's fixed HTTPS link in the top-left corner (below any title bar): refused in the viewer, reported as a gesture.
            run("xdotool", "mousemove", "--window", id, "40", "64", "click", "1")
            linkClick = recorder.awaitEvent(10) { it is ArtefactHostEvent.NavigationRefused && it.url.startsWith("https://example.invalid/clicked") }
        }
        println("live-input counter_now=${raw.probe("counter_now")} link=$linkClick")
        assertEquals("4", raw.probe("counter_now"), "two scripted clicks, one real click and one real key press")
        val click = linkClick as ArtefactHostEvent.NavigationRefused
        assertTrue(click.userGesture, "a real click must be reported as a user gesture")
        assertEquals("https://example.invalid/clicked", ArtefactHostPolicy.refused(click.url).offerExternal, "a clicked HTTPS link is offerable")
        assertEquals("about:blank", raw["uri"]?.jsonPrimitive?.content, "the viewer must stay on the artefact")
    }

    private fun run(vararg command: String): String {
        val p = ProcessBuilder(*command).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        assertTrue(p.waitFor(20, TimeUnit.SECONDS) && p.exitValue() == 0, "${command.joinToString(" ")} failed: $out")
        return out
    }

    private fun descendantsOfHelpers(): List<ProcessHandle> =
        ProcessHandle.current().descendants().filter { it.info().command().isPresent }.toList()

    /** Running, not merely exited and waiting to be reaped (a container whose PID 1 never reaps leaves zombies). */
    private fun running(p: ProcessHandle): Boolean =
        p.isAlive && runCatching { File("/proc/${p.pid()}/stat").readText().substringAfterLast(')').trim().first() != 'Z' }.getOrDefault(false)

    private fun assertGone(processes: List<ProcessHandle>, seconds: Long) {
        val end = System.currentTimeMillis() + seconds * 1000
        while (processes.any(::running) && System.currentTimeMillis() < end) Thread.sleep(100)
        val left = processes.filter(::running).map { "${it.pid()} ${it.info().command().orElse("?")}" }
        assertTrue(left.isEmpty(), "processes left running: $left")
    }
}

/** Child JVM for [WebKitArtefactHostLiveTest.killingTheAppProcessEndsTheViewer]: opens one window and waits to be killed. */
object LiveViewerDriver {
    @JvmStatic fun main(args: Array<String>) {
        val (helper, python, sentinel) = args
        val html = LiveViewerDriver::class.java.getResource("/artefacts/probe-artefact.html")!!.readText().replace("SENTINEL", sentinel)
        val loaded = CountDownLatch(1)
        WebKitArtefactHost(File(helper), python, null).open(
            ArtefactHostPolicy.hostSpec("Killed with the app", html),
            object : ArtefactWindowListener {
                override fun onEvent(event: ArtefactHostEvent) { if (event is ArtefactHostEvent.Loaded) loaded.countDown() }
                override fun onExit(exit: ArtefactHostExit) = Unit
            },
        )
        check(loaded.await(30, TimeUnit.SECONDS)) { "viewer did not load" }
        println("LOADED")
        System.out.flush()
        Thread.sleep(Long.MAX_VALUE)
    }
}
