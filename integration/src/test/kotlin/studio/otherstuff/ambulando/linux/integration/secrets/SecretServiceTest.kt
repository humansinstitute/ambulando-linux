package studio.otherstuff.ambulando.linux.integration.secrets

import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import studio.otherstuff.ambulando.core.crypto.IdentityError
import java.io.File
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The keyring adapter against a fake `secret-tool`; no session bus is needed. */
class SecretServiceTest {
    @get:Rule val temp = TemporaryFolder()

    /** Behaves like libsecret's tool over an in-memory collection. */
    private class FakeTool : SecretTool {
        val items = HashMap<List<String>, ByteArray>()
        val calls = mutableListOf<List<String>>()
        var unavailable: String? = null
        var dropStores = false

        override fun run(arguments: List<String>, stdin: ByteArray?): SecretToolResult {
            calls += arguments
            unavailable?.let { return SecretToolResult(1, ByteArray(0), "secret-tool: $it\n") }
            val command = arguments.first()
            val attributes = arguments.drop(1).filterNot { it.startsWith("--") }
            return when (command) {
                "lookup" -> items[attributes]?.let { SecretToolResult(0, it.copyOf(), "") } ?: SecretToolResult(1, ByteArray(0), "")
                "store" -> { if (!dropStores) items[attributes] = stdin!!.copyOf(); SecretToolResult(0, ByteArray(0), "") }
                "clear" -> { items.remove(attributes); SecretToolResult(0, ByteArray(0), "") }
                else -> SecretToolResult(2, ByteArray(0), "unknown")
            }
        }
    }

    @Test fun storeLookupAndClearUseOnlyStdinAndStdoutForTheSecret() {
        val tool = FakeTool()
        val service = SecretService(tool, "profile-1234")
        val secret = byteArrayOf(0, 1, 2, -1, 10, 13)
        service.store("vault-secret", "Ambulando identity vault key", secret)
        assertContentEquals(secret, service.lookup("vault-secret"))
        // The secret never appears among the arguments.
        val encoded = java.util.Base64.getEncoder().encodeToString(secret)
        assertTrue(tool.calls.flatten().none { it.contains(encoded) })
        assertEquals(
            listOf("store", "--label=Ambulando identity vault key", "application", SecretService.APPLICATION, "ambulando-profile", "profile-1234", "ambulando-purpose", "vault-secret"),
            tool.calls.first(),
        )
        service.clear("vault-secret")
        assertNull(service.lookup("vault-secret"))
    }

    @Test fun profilesKeepItemsApart() {
        val tool = FakeTool()
        SecretService(tool, "profile-aaaa").store("session-key", "x", byteArrayOf(1))
        assertNull(SecretService(tool, "profile-bbbb").lookup("session-key"))
    }

    @Test fun aServiceErrorIsReportedNotTreatedAsAbsent() {
        val tool = FakeTool().apply { unavailable = "Cannot autolaunch D-Bus without X11 \$DISPLAY" }
        val service = SecretService(tool, "profile-1234")
        val error = assertFailsWith<SecretServiceUnavailable> { service.lookup("vault-secret") }
        assertTrue(error.message!!.contains("Cannot autolaunch D-Bus"))
        assertIs<SecretServiceStatus.Unavailable>(service.probe())
    }

    @Test fun aStoreTheKeyringDidNotKeepFails() {
        val tool = FakeTool().apply { dropStores = true }
        assertFailsWith<SecretServiceUnavailable> { SecretService(tool, "profile-1234").store("vault-secret", "x", byteArrayOf(1, 2)) }
    }

    @Test fun aMissingClientFailsClosedWithInstallAdvice() {
        val tool = ProcessSecretTool(executable = "secret-tool", path = temp.newFolder("empty-path").path)
        val error = assertFailsWith<SecretServiceUnavailable> { SecretService(tool, "profile-1234").lookup("vault-secret") }
        assertTrue(error.message!!.contains("libsecret"))
    }

    @Test fun theProcessClientPassesStdinAndReadsStdout() {
        // A stand-in executable with secret-tool's interface: `store` saves stdin, `lookup` prints it.
        val dir = temp.newFolder("bin")
        val saved = File(dir, "saved")
        val script = File(dir, "secret-tool")
        script.writeText(
            """
            #!/bin/sh
            case "${'$'}1" in
              store) cat > "${saved.path}" ;;
              lookup) [ -f "${saved.path}" ] && cat "${saved.path}" || exit 1 ;;
              clear) rm -f "${saved.path}" ;;
            esac
            """.trimIndent() + "\n",
        )
        script.setExecutable(true)
        val service = SecretService(ProcessSecretTool(executable = "secret-tool", path = dir.path), "profile-1234")
        assertNull(service.lookup("vault-secret"))
        service.store("vault-secret", "label", byteArrayOf(7, 8, 9))
        assertContentEquals(byteArrayOf(7, 8, 9), service.lookup("vault-secret"))
        service.clear("vault-secret")
        assertNull(service.lookup("vault-secret"))
    }

    @Test fun theVaultSecretIsNeverReportedAbsentOnceStored() {
        val tool = FakeTool()
        val identity = KeyringIdentity(temp.newFolder("identity")) { SecretService(tool, it) }
        val store = KeyringVaultSecretStore(identity.keyring, File(identity.directory, KeyringIdentity.VAULT_SECRET_MARKER))
        assertNull(store.read())
        store.write(byteArrayOf(4, 5, 6))
        assertContentEquals(byteArrayOf(4, 5, 6), store.read())
        // The item disappears (another keyring, a wiped collection): fail closed instead of creating a new secret.
        tool.items.clear()
        assertFailsWith<IdentityError.KeychainUnavailable> { store.read() }
        tool.unavailable = "no service"
        assertFailsWith<IdentityError.KeychainUnavailable> { store.read() }
    }

    @Test fun theIdentityDirectoryIsPrivateAndItsProfileStable() {
        val dir = File(temp.root, "data/identity")
        val first = KeyringIdentity(dir) { SecretService(FakeTool(), it) }
        val profile = first.profile
        assertEquals(profile, KeyringIdentity(dir) { SecretService(FakeTool(), it) }.profile)
        val permissions = java.nio.file.Files.getPosixFilePermissions(dir.toPath())
        assertEquals(java.nio.file.attribute.PosixFilePermissions.fromString("rwx------"), permissions)
        assertFalse(File(dir, KeyringIdentity.PROFILE_FILE).readText().isBlank())
    }

    @Test fun anIdentityImportedThroughTheKeyringUnlocksFromTheSessionAfterRestart() = kotlinx.coroutines.runBlocking {
        val tool = FakeTool()
        val dir = temp.newFolder("id2")
        val random = java.security.SecureRandom()
        val secret = ByteArray(32)
        do { random.nextBytes(secret) } while (!studio.otherstuff.ambulando.core.nostr.NostrKeys.isValidSecret(secret))
        val nsec = studio.otherstuff.ambulando.core.nostr.Bech32.encode("nsec", secret)
        val first = KeyringIdentity(dir) { SecretService(tool, it) }.identityService()
        val imported = first.importIdentity(nsec, "4826")
        assertIs<studio.otherstuff.ambulando.core.crypto.IdentityState.Unlocked>(imported)
        // Nothing secret is written to the identity directory in the clear.
        val onDisk = dir.listFiles()!!.filter { it.isFile }.joinToString("\n") { it.readText() }
        assertFalse(onDisk.contains(nsec))
        assertFalse(onDisk.contains(studio.otherstuff.ambulando.core.nostr.Hex.encode(secret)))
        val restarted = KeyringIdentity(dir) { SecretService(tool, it) }.identityService()
        assertEquals(imported, restarted.refreshAvailability())
        restarted.lock()
        val again = KeyringIdentity(dir) { SecretService(tool, it) }.identityService()
        assertIs<studio.otherstuff.ambulando.core.crypto.IdentityState.Locked>(again.refreshAvailability())
        secret.fill(0)
    }
}
