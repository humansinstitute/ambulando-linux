package studio.otherstuff.ambulando.linux.integration.secrets

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * The freedesktop Secret Service (GNOME Keyring, KWallet's Secret Service
 * provider, KeePassXC), reached through libsecret's `secret-tool`.
 *
 * libsecret is the reference client: it opens an encrypted transfer session
 * with the service and asks the desktop to unlock a locked collection. Secrets
 * cross the process boundary only through the child's stdin and stdout pipes,
 * never through arguments, the environment or a file.
 *
 * Items are identified by attributes: the application ID, an install
 * [profile] and a [purpose]. Nothing here falls back to another store: every
 * failure is reported as [SecretServiceUnavailable].
 *
 * Verified on: Ubuntu 24.04 container with gnome-keyring, and the Ubuntu
 * 24.04 sway VM with gnome-keyring 46.1 and a dismissed unlock prompt (see
 * integration/README.md). Not yet verified on Omarchy.
 */
class SecretService(private val tool: SecretTool, private val profile: String) {
    init {
        require(profile.isNotBlank() && profile.all { it.isLetterOrDigit() || it == '-' }) { "profile must be a plain identifier" }
    }

    private fun attributes(purpose: String): List<String> {
        require(purpose.isNotBlank() && purpose.all { it.isLetterOrDigit() || it == '-' })
        return listOf(ATTR_APPLICATION, APPLICATION, ATTR_PROFILE, profile, ATTR_PURPOSE, purpose)
    }

    /**
     * Returns the stored bytes, or null when no item exists. Throws
     * [SecretServiceUnavailable] when the service cannot answer, and when the
     * item exists but stays locked (its unlock prompt was dismissed): a locked
     * item is never reported as absent, so nothing is created to replace it.
     */
    fun lookup(purpose: String): ByteArray? {
        val result = tool.run(listOf("lookup") + attributes(purpose), stdin = null)
        try {
            if (result.exitCode == 0) {
                if (result.stdout.isNotEmpty()) return decode(result.stdout)
            } else if (result.exitCode != 1 || result.stderr.isNotBlank()) {
                throw SecretServiceUnavailable(result.describe("look up"))
            }
        } finally {
            result.stdout.fill(0)
        }
        // libsecret's tool says nothing (exit 1, no message) both when no item matches and when the matching item is in
        // a locked collection whose unlock prompt was dismissed (Ubuntu 24.04, libsecret 0.21.4). Tell them apart.
        if (exists(purpose)) throw SecretServiceUnavailable(LOCKED)
        return null
    }

    /**
     * Whether an item exists under [purpose], locked or not. Uses a search that
     * does not unlock, so no prompt appears; a locked item's secret is not
     * read, and any output is cleared.
     */
    fun exists(purpose: String): Boolean {
        val result = tool.run(listOf("search") + attributes(purpose), stdin = null)
        try {
            if (result.exitCode != 0) throw SecretServiceUnavailable(result.describe("search for"))
            // Each match is listed on stdout from its object path ("[/1]") onwards; no match prints nothing.
            return result.stdout.any { !it.toInt().toChar().isWhitespace() }
        } finally {
            result.stdout.fill(0)
        }
    }

    /** Stores [secret] under [purpose], replacing an existing item. The caller keeps and clears [secret]. */
    fun store(purpose: String, label: String, secret: ByteArray) {
        require(label.isNotBlank() && '\n' !in label)
        val encoded = java.util.Base64.getEncoder().encode(secret)
        try {
            val result = tool.run(listOf("store", "--label=$label") + attributes(purpose), stdin = encoded)
            result.stdout.fill(0)
            if (result.exitCode != 0) throw SecretServiceUnavailable(result.describe("store"))
        } finally {
            encoded.fill(0)
        }
        // Read back: a store that a dismissed prompt or a read-only collection silently refused must not look saved.
        val readBack = lookup(purpose) ?: throw SecretServiceUnavailable("The desktop keyring did not keep the item it was given.")
        try {
            if (!readBack.contentEquals(secret)) throw SecretServiceUnavailable("The desktop keyring returned a different item than it was given.")
        } finally {
            readBack.fill(0)
        }
    }

    /**
     * Deletes the item under [purpose]. Deleting an absent item succeeds. An
     * item the service kept (libsecret skips a locked item without a message)
     * is reported as [SecretServiceUnavailable], never as deleted.
     */
    fun clear(purpose: String) {
        val result = tool.run(listOf("clear") + attributes(purpose), stdin = null)
        result.stdout.fill(0)
        if (result.exitCode != 0 && (result.exitCode != 1 || result.stderr.isNotBlank())) throw SecretServiceUnavailable(result.describe("delete"))
        if (exists(purpose)) throw SecretServiceUnavailable("The desktop keyring is locked, so the item could not be deleted. It is deleted when the keyring is unlocked.")
    }

    /**
     * Whether the service answers at all. Looks up an item that never exists,
     * so no unlock prompt appears and no secret is read.
     */
    fun probe(): SecretServiceStatus = try {
        lookup(PROBE_PURPOSE)
        SecretServiceStatus.Available
    } catch (e: SecretServiceUnavailable) {
        SecretServiceStatus.Unavailable(e.message ?: "unavailable")
    }

    private fun decode(stdout: ByteArray): ByteArray {
        // Items are written base64-encoded, so a trailing newline from a terminal is the only whitespace possible.
        var end = stdout.size
        while (end > 0 && (stdout[end - 1] == '\n'.code.toByte() || stdout[end - 1] == '\r'.code.toByte())) end--
        val trimmed = stdout.copyOf(end)
        return try {
            java.util.Base64.getDecoder().decode(trimmed)
        } catch (e: IllegalArgumentException) {
            throw SecretServiceUnavailable("The desktop keyring item is not one Ambulando wrote.")
        } finally {
            trimmed.fill(0)
        }
    }

    companion object {
        const val APPLICATION = "studio.otherstuff.ambulando.linux"
        const val ATTR_APPLICATION = "application"
        const val ATTR_PROFILE = "ambulando-profile"
        const val ATTR_PURPOSE = "ambulando-purpose"
        private const val PROBE_PURPOSE = "availability-probe"
        const val LOCKED = "The desktop keyring is locked. Unlock it (or accept its unlock prompt) and try again. Nothing has been replaced."
    }
}

sealed interface SecretServiceStatus {
    data object Available : SecretServiceStatus
    data class Unavailable(val reason: String) : SecretServiceStatus
}

/** The Secret Service could not complete an operation. Nothing was stored anywhere else. */
class SecretServiceUnavailable(message: String) : IOException(message)

/** Output of one `secret-tool` run. [stdout] may hold secret bytes; the receiver clears it. */
class SecretToolResult(val exitCode: Int, val stdout: ByteArray, val stderr: String) {
    fun describe(action: String): String {
        val detail = stderr.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() }
            ?.removePrefix("secret-tool:")?.trim()?.take(200)
        return "Could not $action the item in the desktop keyring" + (detail?.let { ": $it" } ?: " (exit $exitCode)") + "."
    }
}

/** Runs libsecret's command-line client. A seam so tests use a fake instead of a session bus. */
fun interface SecretTool {
    fun run(arguments: List<String>, stdin: ByteArray?): SecretToolResult
}

/**
 * The real `secret-tool` process. [executable] is resolved on `PATH` when it
 * has no slash. A run that exceeds [timeoutSeconds] (an unlock prompt left
 * open, a hung bus) is killed and reported as unavailable.
 */
class ProcessSecretTool(
    private val executable: String = "secret-tool",
    private val timeoutSeconds: Long = 120,
    private val path: String? = System.getenv("PATH"),
) : SecretTool {
    /** The resolved executable, or null when it is not installed. */
    fun locate(): File? {
        if ('/' in executable) return File(executable).takeIf { it.canExecute() }
        return path.orEmpty().split(File.pathSeparatorChar).filter { it.isNotEmpty() }
            .map { File(it, executable) }.firstOrNull { it.isFile && it.canExecute() }
    }

    override fun run(arguments: List<String>, stdin: ByteArray?): SecretToolResult {
        val binary = locate() ?: throw SecretServiceUnavailable(
            "The Secret Service client (secret-tool) is not installed. Install libsecret (Omarchy/Arch: libsecret; Ubuntu: libsecret-tools).",
        )
        val process = try {
            ProcessBuilder(listOf(binary.path) + arguments).redirectErrorStream(false).start()
        } catch (e: IOException) {
            throw SecretServiceUnavailable("The Secret Service client could not start: ${e.message}")
        }
        val stdout = ByteArrayOutputStream()
        val stderr = ByteArrayOutputStream()
        val outReader = Thread { process.inputStream.use { it.copyTo(stdout) } }.apply { isDaemon = true; start() }
        val errReader = Thread { process.errorStream.use { it.copyTo(stderr) } }.apply { isDaemon = true; start() }
        try {
            process.outputStream.use { out -> if (stdin != null) out.write(stdin) }
        } catch (e: IOException) {
            // The tool exited before reading its input; its exit status explains why.
        }
        if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            throw SecretServiceUnavailable("The desktop keyring did not answer within $timeoutSeconds seconds.")
        }
        outReader.join(5_000)
        errReader.join(5_000)
        val bytes = stdout.toByteArray()
        // ByteArrayOutputStream keeps its own buffer; overwrite it before it is released.
        stdout.reset(); stdout.write(ByteArray(bytes.size))
        return SecretToolResult(process.exitValue(), bytes, stderr.toString(Charsets.UTF_8))
    }
}
