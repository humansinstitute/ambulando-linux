package studio.otherstuff.ambulando.linux.integration

import java.util.concurrent.TimeUnit

enum class SystemColorScheme { Dark, Light, NoPreference, Unknown }

/** The scheme plus how it was found, for Diagnostics. */
data class ColorSchemeReading(val scheme: SystemColorScheme, val detail: String)

/** Runs a command with a time limit. A fake replaces it in tests. */
fun interface CommandRunner {
    /** Returns stdout, or null when the command is missing, fails or times out. */
    fun run(command: List<String>, timeoutMillis: Long): String?

    companion object {
        val Real = CommandRunner { command, timeoutMillis ->
            runCatching {
                val process = ProcessBuilder(command).redirectErrorStream(false).start()
                process.outputStream.close()
                if (!process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS)) {
                    process.destroyForcibly()
                    null
                } else if (process.exitValue() != 0) {
                    null
                } else {
                    process.inputStream.bufferedReader().readText()
                }
            }.getOrNull()
        }
    }
}

/**
 * Reads the desktop's light/dark preference from the XDG desktop portal
 * (`org.freedesktop.appearance color-scheme`) using `gdbus`. If the portal or
 * `gdbus` is missing, it reports [SystemColorScheme.Unknown] and the app uses
 * its light theme; it never blocks startup. Call it off the UI thread.
 *
 * Verified: unit tests with fakes. Real-session check on Omarchy and Ubuntu is pending.
 */
class ColorSchemePortal(private val runner: CommandRunner = CommandRunner.Real) {
    fun read(): ColorSchemeReading {
        val output = runner.run(COMMAND, TIMEOUT_MILLIS)
            ?: return ColorSchemeReading(SystemColorScheme.Unknown, "desktop portal not reachable through gdbus")
        return parse(output)
    }

    companion object {
        const val TIMEOUT_MILLIS = 1500L
        val COMMAND = listOf(
            "gdbus", "call", "--session",
            "--dest", "org.freedesktop.portal.Desktop",
            "--object-path", "/org/freedesktop/portal/desktop",
            "--method", "org.freedesktop.portal.Settings.ReadOne",
            "org.freedesktop.appearance", "color-scheme",
        )

        private val uint = Regex("""uint32\s+(\d+)""")

        /** Parses gdbus output such as `(<uint32 1>,)` or `(<<uint32 1>>,)`. */
        fun parse(output: String): ColorSchemeReading {
            val value = uint.find(output)?.groupValues?.get(1)?.toIntOrNull()
                ?: return ColorSchemeReading(SystemColorScheme.Unknown, "unrecognised portal reply")
            return when (value) {
                1 -> ColorSchemeReading(SystemColorScheme.Dark, "portal: prefer dark")
                2 -> ColorSchemeReading(SystemColorScheme.Light, "portal: prefer light")
                0 -> ColorSchemeReading(SystemColorScheme.NoPreference, "portal: no preference")
                else -> ColorSchemeReading(SystemColorScheme.Unknown, "portal: unknown value $value")
            }
        }
    }
}
