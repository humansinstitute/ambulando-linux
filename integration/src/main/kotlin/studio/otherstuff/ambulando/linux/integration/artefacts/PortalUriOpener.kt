package studio.otherstuff.ambulando.linux.integration.artefacts

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import studio.otherstuff.ambulando.core.browser.WebContentPolicy
import studio.otherstuff.ambulando.linux.core.artefacts.ExternalOpener
import java.util.concurrent.TimeUnit

/** Runs a command and returns its exit code, or null when it could not run or timed out. */
fun interface CommandRunner {
    fun run(command: List<String>): Int?

    companion object {
        val Process = CommandRunner { command ->
            try {
                val p = ProcessBuilder(command).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
                p.outputStream.close()
                if (p.waitFor(10, TimeUnit.SECONDS)) p.exitValue() else { p.destroyForcibly(); null }
            } catch (_: Exception) {
                null
            }
        }
    }
}

/**
 * Opens a confirmed HTTPS link in the person's browser through the XDG desktop
 * portal (`org.freedesktop.portal.OpenURI`), which works under Wayland and
 * sandboxing; `xdg-open` is the fallback. Only plain HTTPS (no FIPS, no
 * credentials) is ever handed over, and the URL is passed as one argument,
 * never through a shell.
 *
 * Verified on: not yet verified on a real Omarchy or Ubuntu desktop session
 * (fake runner only).
 */
class PortalUriOpener(private val runner: CommandRunner = CommandRunner.Process) : ExternalOpener {
    override suspend fun open(url: String): String? = withContext(Dispatchers.IO) {
        val safe = WebContentPolicy.launchURL(url)?.toString() ?: return@withContext "Only HTTPS links can be opened in the browser."
        if (runner.run(portalCommand(safe)) == 0) return@withContext null
        if (runner.run(listOf("xdg-open", safe)) == 0) return@withContext null
        "No browser could be opened. Copy the address from the artefact instead."
    }

    companion object {
        fun portalCommand(url: String): List<String> = listOf(
            "gdbus", "call", "--session",
            "--dest", "org.freedesktop.portal.Desktop",
            "--object-path", "/org/freedesktop/portal/desktop",
            "--method", "org.freedesktop.portal.OpenURI.OpenURI",
            // parent_window (none), uri, options: each argument in GVariant text format.
            "''", gvariantString(url), "@a{sv} {}",
        )

        /** A GVariant text-format string literal. */
        fun gvariantString(value: String): String = "'" + value.replace("\\", "\\\\").replace("'", "\\'") + "'"
    }
}
