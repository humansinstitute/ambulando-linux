package studio.otherstuff.ambulando.linux.integration.secrets

import kotlinx.coroutines.runBlocking
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import studio.otherstuff.ambulando.core.crypto.IdentityError
import studio.otherstuff.ambulando.core.crypto.IdentityState
import studio.otherstuff.ambulando.core.nostr.Bech32
import studio.otherstuff.ambulando.core.nostr.Hex
import studio.otherstuff.ambulando.core.nostr.NostrKeys
import java.security.SecureRandom
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull

/**
 * The keyring adapter against the real `secret-tool` and a real Secret Service.
 *
 * Skipped unless `AMBULANDO_SECRET_SERVICE_TEST` is set, because it writes to the
 * user's keyring. Run it only in a disposable session:
 * - `available`: inside `dbus-run-session` with an unlocked keyring daemon
 *   (for example `gnome-keyring-daemon --unlock --components=secrets`).
 * - `absent`: with no session bus, to check that every path fails closed.
 *
 * Each run uses a fresh random profile and a throwaway key, and removes its items.
 */
class SecretServiceLiveTest {
    @get:Rule val temp = TemporaryFolder()

    private val mode: String? = System.getenv(MODE_VARIABLE)

    private fun throwawayNsec(): Pair<String, ByteArray> {
        val secret = ByteArray(32)
        do { SecureRandom().nextBytes(secret) } while (!NostrKeys.isValidSecret(secret))
        return Bech32.encode("nsec", secret) to secret
    }

    @Test fun realKeyringStoresAndReturnsSecretsOverStdio() {
        assumeTrue(mode == "available")
        val service = SecretService(ProcessSecretTool(), "live-test-${java.util.UUID.randomUUID()}")
        assertIs<SecretServiceStatus.Available>(service.probe())
        val secret = ByteArray(32).also { SecureRandom().nextBytes(it) }
        try {
            assertNull(service.lookup("vault-secret"))
            service.store("vault-secret", "Ambulando live test", secret)
            assertContentEquals(secret, service.lookup("vault-secret"))
        } finally {
            service.clear("vault-secret")
        }
        assertNull(service.lookup("vault-secret"))
    }

    @Test fun realKeyringUnlocksTheIdentityAfterRestartUntilLocked() = runBlocking<Unit> {
        assumeTrue(mode == "available")
        val dir = temp.newFolder("identity")
        val factory = { profile: String -> SecretService(ProcessSecretTool(), profile) }
        val (nsec, secret) = throwawayNsec()
        val first = KeyringIdentity(dir, factory)
        try {
            val imported = first.identityService().importIdentity(nsec, "4826")
            assertIs<IdentityState.Unlocked>(imported)
            val onDisk = dir.walkTopDown().filter { it.isFile }.joinToString("\n") { it.readText() }
            assertFalse(onDisk.contains(nsec))
            assertFalse(onDisk.contains(Hex.encode(secret)))
            // A new process: the trusted session in the keyring unlocks without the PIN.
            val restarted = KeyringIdentity(dir, factory).identityService()
            assertEquals(imported, restarted.refreshAvailability())
            restarted.lock()
            val locked = KeyringIdentity(dir, factory).identityService()
            assertIs<IdentityState.Locked>(locked.refreshAvailability())
            assertIs<IdentityState.Unlocked>(locked.unlock("4826"))
        } finally {
            first.keyring.clear(KeyringVaultSecretStore.PURPOSE)
            first.keyring.clear(KeyringSessionKeyStore.PURPOSE)
            secret.fill(0)
        }
    }

    @Test fun withoutASecretServiceEveryPathFailsClosed() = runBlocking<Unit> {
        assumeTrue(mode == "absent")
        val dir = temp.newFolder("identity")
        val identity = KeyringIdentity(dir) { SecretService(ProcessSecretTool(timeoutSeconds = 30), it) }
        assertIs<SecretServiceStatus.Unavailable>(identity.keyring.probe())
        val (nsec, secret) = throwawayNsec()
        assertFailsWith<IdentityError.KeychainUnavailable> { identity.identityService().importIdentity(nsec, "4826") }
        // Nothing was persisted in place of the keyring.
        assertFalse(identity.vaultFile.exists())
        assertFalse(java.io.File(dir, KeyringIdentity.VAULT_SECRET_MARKER).exists())
        secret.fill(0)
    }

    private companion object {
        const val MODE_VARIABLE = "AMBULANDO_SECRET_SERVICE_TEST"
    }
}
