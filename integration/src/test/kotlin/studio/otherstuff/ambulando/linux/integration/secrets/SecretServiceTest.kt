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
        /** The collection is locked and every unlock prompt is dismissed (libsecret 0.21.4 behaviour on Ubuntu 24.04). */
        var lockedAndDismissed = false

        override fun run(arguments: List<String>, stdin: ByteArray?): SecretToolResult {
            calls += arguments
            unavailable?.let { return SecretToolResult(1, ByteArray(0), "secret-tool: $it\n") }
            val command = arguments.first()
            val attributes = arguments.drop(1).filterNot { it.startsWith("--") }
            if (lockedAndDismissed) return when (command) {
                // Exit 1 without a message, exactly as for a missing item.
                "lookup", "clear" -> SecretToolResult(1, ByteArray(0), "")
                "store" -> SecretToolResult(1, ByteArray(0), "secret-tool: Cannot create an item in a locked collection\n")
                "search" -> if (attributes in items) SecretToolResult(0, "[/1]\nlabel = x\n".toByteArray(), "secret-tool: Cannot get secret of a locked object\n")
                    else SecretToolResult(0, ByteArray(0), "")
                else -> SecretToolResult(2, ByteArray(0), "unknown")
            }
            return when (command) {
                "lookup" -> items[attributes]?.let { SecretToolResult(0, it.copyOf(), "") } ?: SecretToolResult(1, ByteArray(0), "")
                "search" -> if (attributes in items) SecretToolResult(0, "[/1]\nlabel = x\nsecret = redacted\n".toByteArray(), "") else SecretToolResult(0, ByteArray(0), "")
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

    /** Review 2, finding 6: a locked keyring whose unlock prompt was dismissed fails closed and nothing replaces its items. */
    @Test fun aDismissedUnlockPromptIsNeverReadAsAMissingItem() {
        val tool = FakeTool()
        val service = SecretService(tool, "profile-1234")
        service.store(KeyringVaultSecretStore.PURPOSE, "x", byteArrayOf(7, 7))
        service.store(KeyringSessionKeyStore.PURPOSE, "y", byteArrayOf(8))
        tool.lockedAndDismissed = true

        val error = assertFailsWith<SecretServiceUnavailable> { service.lookup(KeyringVaultSecretStore.PURPOSE) }
        assertEquals(SecretService.LOCKED, error.message)
        // An item that really is absent is still absent, without a prompt.
        assertNull(service.lookup("never-stored"))

        // Without its marker file, the vault secret store still refuses rather than returning "absent".
        val vault = KeyringVaultSecretStore(service, File(temp.root, "no-marker"))
        assertFailsWith<IdentityError.KeychainUnavailable> { vault.read() }
        // The session store leaves the identity locked (the PIN is asked), and deleting it is not reported as done.
        val session = KeyringSessionKeyStore(service)
        assertNull(session.read())
        assertFailsWith<SecretServiceUnavailable> { session.delete() }

        tool.lockedAndDismissed = false
        assertContentEquals(byteArrayOf(7, 7), service.lookup(KeyringVaultSecretStore.PURPOSE))
        assertEquals(2, tool.items.size)
        // Nothing was stored while it was locked.
        assertEquals(2, tool.calls.count { it.first() == "store" })
    }

    @Test fun anIdentityOverALockedKeyringStaysLockedAndIsNotReplaced() {
        val tool = FakeTool()
        val dir = temp.newFolder("identity")
        val keyring = KeyringIdentity(dir) { SecretService(tool, it) }
        val identity = keyring.identityService()
        val secret = ByteArray(32).also { java.security.SecureRandom().nextBytes(it); it[0] = 1 }
        val nsec = studio.otherstuff.ambulando.core.nostr.Bech32.encode("nsec", secret)
        kotlinx.coroutines.runBlocking {
            identity.importIdentity(nsec, "4826")
            val vaultBefore = keyring.vaultFile.readBytes()
            val itemsBefore = tool.items.mapValues { it.value.copyOf() }
            tool.lockedAndDismissed = true
            // A fresh start over the locked keyring: no session, so the PIN is asked; the PIN cannot open the vault.
            val restarted = KeyringIdentity(dir) { SecretService(tool, it) }.identityService()
            assertIs<studio.otherstuff.ambulando.core.crypto.IdentityState.Locked>(restarted.refreshAvailability())
            assertFailsWith<IdentityError.KeychainUnavailable> { restarted.unlock("4826") }
            assertContentEquals(vaultBefore, keyring.vaultFile.readBytes())
            assertEquals(itemsBefore.keys, tool.items.keys)
            itemsBefore.forEach { (k, v) -> assertContentEquals(v, tool.items.getValue(k)) }
            // Once the keyring is unlocked, the same identity opens with the PIN.
            tool.lockedAndDismissed = false
            assertIs<studio.otherstuff.ambulando.core.crypto.IdentityState.Unlocked>(restarted.unlock("4826"))
        }
        secret.fill(0)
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
