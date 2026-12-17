package studio.otherstuff.ambulando.linux.integration.artefacts

import kotlinx.coroutines.runBlocking
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PortalUriOpenerTest {
    private class FakeRunner(vararg val codes: Int?) : CommandRunner {
        val commands = mutableListOf<List<String>>()
        override fun run(command: List<String>): Int? { commands += command; return codes.getOrNull(commands.size - 1) }
    }

    @Test fun opensThroughThePortalWithTheUrlAsOneQuotedArgument() = runBlocking<Unit> {
        val runner = FakeRunner(0)
        assertNull(PortalUriOpener(runner).open("https://docs.example/a?b=1"))
        val command = runner.commands.single()
        assertEquals("gdbus", command.first())
        assertTrue("org.freedesktop.portal.OpenURI.OpenURI" in command)
        assertTrue("'https://docs.example/a?b=1'" in command)
    }

    @Test fun fallsBackToXdgOpenThenReportsAProblem() = runBlocking<Unit> {
        val fallback = FakeRunner(1, 0)
        assertNull(PortalUriOpener(fallback).open("https://docs.example/"))
        assertEquals(listOf("xdg-open", "https://docs.example/"), fallback.commands[1])
        val none = FakeRunner(null, null)
        assertNotNull(PortalUriOpener(none).open("https://docs.example/"))
    }

    @Test fun neverHandsOverAnythingButPlainHttps() = runBlocking<Unit> {
        val runner = FakeRunner(0)
        listOf("http://a.example/", "file:///etc/passwd", "javascript:alert(1)", "https://u:p@a.example/", "http://npub1x.fips/").forEach {
            assertNotNull(PortalUriOpener(runner).open(it), it)
        }
        assertTrue(runner.commands.isEmpty())
    }

    @Test fun browserLauncherGetsOnlyTheDesktopSessionEnvironment() {
        val env = CommandRunner.launcherEnvironment(
            mapOf(
                "DISPLAY" to ":0", "WAYLAND_DISPLAY" to "wayland-1", "DBUS_SESSION_BUS_ADDRESS" to "unix:path=/run/user/1/bus",
                "LC_ALL" to "C.UTF-8", "BROWSER" to "firefox", "HOME" to "/home/person",
                "AMBULANDO_TOKEN" to "synthetic", "SSH_AUTH_SOCK" to "/tmp/agent", "GNUPGHOME" to "/g", "LD_PRELOAD" to "/x.so",
                "JAVA_TOOL_OPTIONS" to "-javaagent:x", "WEBKIT_DISABLE_SANDBOX_THIS_IS_DANGEROUS" to "1", "AWS_SECRET_ACCESS_KEY" to "synthetic",
            ),
        )
        assertEquals(setOf("DISPLAY", "WAYLAND_DISPLAY", "DBUS_SESSION_BUS_ADDRESS", "LC_ALL", "BROWSER", "HOME"), env.keys)
    }

    @Test fun gvariantQuotingEscapesQuotesAndBackslashes() {
        assertEquals("'a\\'b\\\\c'", PortalUriOpener.gvariantString("a'b\\c"))
    }
}
