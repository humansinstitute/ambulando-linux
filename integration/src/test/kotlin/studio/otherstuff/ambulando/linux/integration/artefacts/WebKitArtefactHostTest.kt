package studio.otherstuff.ambulando.linux.integration.artefacts

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import studio.otherstuff.ambulando.linux.core.TargetKind
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostAvailability
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostEvent
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostExit
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactHostPolicy
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactWindowListener
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/**
 * The viewer launcher with a fake viewer script (no display, no WebKit), and the
 * real `artefact-host.py` for everything it decides before WebKit starts:
 * its policy constants, its refusal of an unsafe environment and of a document
 * without the CSP. The isolation of the real viewer is checked on Linux by
 * `WebKitArtefactHostLiveTest` (`packaging/linux/tests/artefact-host-live.sh`).
 */
class WebKitArtefactHostTest {
    @get:Rule val temp = TemporaryFolder()

    private val python = WebKitArtefactHost.systemPython()
    /** Tests run in the module directory; the helper is tracked beside the sources. */
    private val realHelper = listOf(File("artefact-host/artefact-host.py"), File("integration/artefact-host/artefact-host.py"))
        .map { it.absoluteFile }.firstOrNull { it.isFile } ?: File("artefact-host/artefact-host.py").absoluteFile

    private class Recorder : ArtefactWindowListener {
        val events = CopyOnWriteArrayList<ArtefactHostEvent>()
        val exited = CountDownLatch(1)
        @Volatile var exit: ArtefactHostExit? = null
        override fun onEvent(event: ArtefactHostEvent) { events += event }
        override fun onExit(exit: ArtefactHostExit) { this.exit = exit; exited.countDown() }
        fun awaitExit(): ArtefactHostExit { assertTrue(exited.await(15, TimeUnit.SECONDS), "viewer did not exit; events $events"); return exit!! }
        fun awaitEvent(predicate: (ArtefactHostEvent) -> Boolean) {
            val end = System.currentTimeMillis() + 10_000
            while (events.none(predicate)) { assertTrue(System.currentTimeMillis() < end, "event not seen; events $events"); Thread.sleep(10) }
        }
    }

    /** A stand-in viewer: same protocol, configurable misbehaviour, records the environment it was given. */
    private fun fake(mode: String): File {
        val dir = temp.newFolder()
        val script = File(dir, "artefact-host.py")
        script.writeText(
            """
            import json, os, sys
            here = os.path.dirname(os.path.abspath(sys.argv[0]))
            with open(os.path.join(here, "env.json"), "w") as f: json.dump(sorted(os.environ.keys()), f)
            def emit(e, **k):
                k["event"] = e; sys.stdout.write(json.dumps(k) + "\n"); sys.stdout.flush()
            spec = json.loads(sys.stdin.readline())
            with open(os.path.join(here, "spec.json"), "w") as f: json.dump(spec, f)
            emit("ready"); emit("loaded")
            mode = "$mode"
            if mode == "crash": os._exit(3)
            if mode == "noise": sys.stdout.write("x" * 200000 + "\n"); emit("navigation-refused", url="https://a.example/", user_gesture=True)
            for line in sys.stdin:
                if mode == "stubborn": continue
                if json.loads(line).get("cmd") == "close": emit("closed", reason="app-request"); sys.exit(0)
            if mode == "stubborn":
                import time; time.sleep(60)
            emit("closed", reason="stdin-closed")
            """.trimIndent(),
        )
        return script
    }

    private fun host(helper: File, env: Map<String, String> = mapOf("HOME" to "/home/t", "DISPLAY" to ":9"), grace: Long = 1_000) =
        WebKitArtefactHost(helper, python, "Install it with: test", env, graceMillis = grace)

    private fun spec(): JsonObject = ArtefactHostPolicy.hostSpec("Synthetic", "<p>x</p>")

    @Test fun childEnvironmentDropsAnythingThatCouldWeakenTheSandbox() {
        val env = mapOf(
            "HOME" to "/h", "DISPLAY" to ":0", "WAYLAND_DISPLAY" to "wayland-1", "XDG_RUNTIME_DIR" to "/run/user/1", "LC_ALL" to "C.UTF-8",
            "DBUS_SESSION_BUS_ADDRESS" to "unix:path=/run/user/1/bus",
            "WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS" to "1", "WEBKIT_FORCE_SANDBOX" to "0", "LD_PRELOAD" to "/tmp/x.so",
            "PYTHONPATH" to "/tmp", "GI_TYPELIB_PATH" to "/tmp", "GTK_MODULES" to "x", "AMBULANDO_TOKEN" to "secret",
        )
        val child = WebKitArtefactHost(null, python, null, env).childEnvironment()
        assertEquals(setOf("HOME", "DISPLAY", "WAYLAND_DISPLAY", "XDG_RUNTIME_DIR", "LC_ALL", "DBUS_SESSION_BUS_ADDRESS"), child.keys)
    }

    @Test fun opensWithOnlyTheSpecAndClosesOnRequest() {
        assumeTrue(python != null)
        val helper = fake("normal")
        val recorder = Recorder()
        val window = host(helper, mapOf("HOME" to "/home/t", "DISPLAY" to ":9", "LD_PRELOAD" to "/tmp/x.so", "WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS" to "1")).open(spec(), recorder)
        recorder.awaitEvent { it == ArtefactHostEvent.Loaded }
        assertTrue(window.alive)
        val written = Json.parseToJsonElement(File(helper.parentFile, "spec.json").readText()).jsonObject
        assertEquals(setOf("protocol", "title", "app_id", "document"), written.keys)
        val env = Json.parseToJsonElement(File(helper.parentFile, "env.json").readText()).jsonArray.map { it.jsonPrimitive.content }
        assertFalse(env.any { it.startsWith("WEBKIT_") || it.startsWith("LD_") }, "env was $env")
        window.close()
        val exit = recorder.awaitExit()
        assertEquals(0, exit.code)
        assertTrue(exit.requested)
        assertEquals("app-request", exit.lastClosedReason)
        assertFalse(window.alive)
    }

    @Test fun aCrashedViewerIsReportedAsUnrequested() {
        assumeTrue(python != null)
        val recorder = Recorder()
        host(fake("crash")).open(spec(), recorder)
        val exit = recorder.awaitExit()
        assertEquals(3, exit.code)
        assertFalse(exit.requested)
    }

    @Test fun aViewerThatIgnoresCloseIsStoppedAfterTheGracePeriod() {
        assumeTrue(python != null)
        val recorder = Recorder()
        val window = host(fake("stubborn"), grace = 300).open(spec(), recorder)
        recorder.awaitEvent { it == ArtefactHostEvent.Loaded }
        val started = System.nanoTime()
        window.close()
        val exit = recorder.awaitExit()
        assertTrue(exit.requested)
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 10_000)
        assertFalse(window.alive)
    }

    @Test fun oversizedLinesAreIgnoredAndLaterEventsStillArrive() {
        assumeTrue(python != null)
        val recorder = Recorder()
        val window = host(fake("noise")).open(spec(), recorder)
        recorder.awaitEvent { it is ArtefactHostEvent.NavigationRefused }
        window.close()
        recorder.awaitExit()
    }

    @Test fun missingHelperIsUnavailable() = runBlocking<Unit> {
        val a = WebKitArtefactHost(File(temp.root, "absent.py"), python, null).availability()
        assertIs<ArtefactHostAvailability.Unavailable>(a)
        val b = WebKitArtefactHost(null, python, null).availability()
        assertIs<ArtefactHostAvailability.Unavailable>(b)
    }

    @Test fun checkReportsAreMappedConservatively() {
        assertIs<ArtefactHostAvailability.Available>(WebKitArtefactHost.interpretCheck("""{"ok":true,"webkit":"2.52.6","gtk":"4.14.2"}""", null))
        val bwrap = WebKitArtefactHost.interpretCheck("""{"ok":false,"problem":"bwrap"}""", "Install it with: x")
        assertIs<ArtefactHostAvailability.Unavailable>(bwrap)
        assertEquals("Install it with: x", bwrap.advice)
        // Ubuntu 24.04's AppArmor user-namespace restriction: bubblewrap is installed but cannot build the sandbox.
        val blocked = WebKitArtefactHost.interpretCheck(
            """{"ok":false,"bwrap":true,"sandbox":"bwrap: setting up uid map: Permission denied","problem":"sandbox"}""", "Install it with: x",
        )
        assertIs<ArtefactHostAvailability.Unavailable>(blocked)
        assertTrue(blocked.reason.contains("sandbox"))
        assertTrue(blocked.advice!!.contains("AppArmor"), "installing packages would not help, so the advice must say why")
        assertIs<ArtefactHostAvailability.Unavailable>(WebKitArtefactHost.interpretCheck("Traceback (most recent call last):", null))
        assertIs<ArtefactHostAvailability.Unavailable>(WebKitArtefactHost.interpretCheck("""{"ok":"yes"}""", null))
        assertTrue(WebKitArtefactHost.installAdvice(TargetKind.Omarchy)!!.contains("webkitgtk-6.0"))
        assertTrue(WebKitArtefactHost.installAdvice(TargetKind.Ubuntu)!!.contains("gir1.2-webkit-6.0"))
    }

    // ---- the real helper, up to the point where WebKit would start --------------------------------

    private fun helperConstants(): JsonObject {
        val p = ProcessBuilder(
            python, "-I", "-c",
            "import json,runpy,sys; m=runpy.run_path(sys.argv[1]); print(json.dumps({k: m[k] for k in ('CSP','DOCUMENT_PREFIX','CONTENT_FILTER','PROTOCOL','APP_ID')}))",
            realHelper.absolutePath,
        ).redirectErrorStream(true).start()
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue(p.waitFor(20, TimeUnit.SECONDS))
        return Json.parseToJsonElement(out.trim().lines().last()).jsonObject
    }

    @Test fun realHelperPolicyMatchesTheApp() {
        assumeTrue(python != null && realHelper.isFile)
        val c = helperConstants()
        assertEquals(ArtefactHostPolicy.CSP, c["CSP"]!!.jsonPrimitive.content)
        assertEquals(ArtefactHostPolicy.documentPrefix, c["DOCUMENT_PREFIX"]!!.jsonPrimitive.content)
        assertEquals(ArtefactHostPolicy.PROTOCOL, c["PROTOCOL"]!!.jsonPrimitive.int)
        assertEquals(ArtefactHostPolicy.WINDOW_APP_ID, c["APP_ID"]!!.jsonPrimitive.content)
    }

    /** Evaluates the content-blocker rules the way WebKit does for these simple url-filter/block rules. */
    @Test fun realHelperContentFilterBlocksEveryNetworkAndFileScheme() {
        assumeTrue(python != null && realHelper.isFile)
        val rules = Json.parseToJsonElement(helperConstants()["CONTENT_FILTER"]!!.jsonPrimitive.content).jsonArray
        fun blocked(url: String) = rules.any { rule ->
            val o = rule.jsonObject
            o["action"]!!.jsonObject["type"]!!.jsonPrimitive.content == "block" &&
                Regex(o["trigger"]!!.jsonObject["url-filter"]!!.jsonPrimitive.content).containsMatchIn(url)
        }
        listOf("http://127.0.0.1:8/x", "https://example.invalid/", "ws://127.0.0.1/", "wss://relay.example/", "ftp://x/", "file:///etc/passwd")
            .forEach { assertTrue(blocked(it), it) }
        listOf("data:image/png;base64,AA==", "blob:null/1234", "about:blank").forEach { assertFalse(blocked(it), it) }
    }

    private fun runRealHelper(stdin: String, env: Map<String, String>): Pair<Int, List<ArtefactHostEvent>> {
        val pb = ProcessBuilder(python, "-I", realHelper.absolutePath).redirectError(ProcessBuilder.Redirect.DISCARD)
        pb.environment().clear()
        pb.environment().putAll(env)
        val p = pb.start()
        p.outputStream.use { it.write(stdin.toByteArray()) }
        val out = p.inputStream.readBytes().toString(Charsets.UTF_8)
        assertTrue(p.waitFor(20, TimeUnit.SECONDS))
        return p.exitValue() to out.lines().mapNotNull { ArtefactHostEvent.parse(it) }
    }

    @Test fun realHelperRefusesAnEnvironmentThatDisablesTheSandbox() {
        assumeTrue(python != null && realHelper.isFile)
        val (code, events) = runRealHelper(spec().toString() + "\n", mapOf("HOME" to temp.root.path, "WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS" to "1"))
        assertEquals(2, code)
        assertTrue((events.single() as ArtefactHostEvent.Failed).message.contains("WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS"))
    }

    @Test fun realHelperRefusesDocumentsWithoutTheCspAndOtherProtocols() {
        assumeTrue(python != null && realHelper.isFile)
        val env = mapOf("HOME" to temp.root.path)
        val noCsp = buildJsonObject { put("protocol", 2); put("title", "x"); put("document", "<!doctype html><html><head></head><body><script>fetch('https://x')</script></body></html>") }
        val (code, events) = runRealHelper(noCsp.toString() + "\n", env)
        assertEquals(2, code)
        assertTrue((events.single() as ArtefactHostEvent.Failed).message.contains("Content-Security-Policy"))
        val oldProtocol = JsonObject(spec() + ("protocol" to JsonPrimitive(1)))
        val (code2, events2) = runRealHelper(oldProtocol.toString() + "\n", env)
        assertEquals(2, code2)
        assertTrue((events2.single() as ArtefactHostEvent.Failed).message.contains("unsupported"))
        val (code3, events3) = runRealHelper("", env)
        assertEquals(2, code3)
        assertNotNull(events3.singleOrNull() as? ArtefactHostEvent.Failed)
    }

    @Test fun realHelperCheckReportIsParsed() = runBlocking<Unit> {
        assumeTrue(python != null && realHelper.isFile)
        val availability = WebKitArtefactHost(realHelper, python, "advice", mapOf("HOME" to temp.root.path)).availability()
        // Without WebKitGTK (development Mac) or without a display (CI), the viewer is unavailable; on a desktop it is available.
        if (!File("/usr/bin/bwrap").exists()) assertIs<ArtefactHostAvailability.Unavailable>(availability)
    }
}
