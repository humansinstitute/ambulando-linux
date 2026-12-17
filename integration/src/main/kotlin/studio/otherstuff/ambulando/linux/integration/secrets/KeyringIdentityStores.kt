package studio.otherstuff.ambulando.linux.integration.secrets

import studio.otherstuff.ambulando.core.crypto.IdentityError
import studio.otherstuff.ambulando.core.crypto.IdentityService
import studio.otherstuff.ambulando.core.crypto.SessionKey
import studio.otherstuff.ambulando.core.crypto.SessionKeyStore
import studio.otherstuff.ambulando.core.crypto.VaultSecretStore
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions
import java.util.UUID

/**
 * Where the Linux identity lives, and how Android `core`'s [IdentityService]
 * reaches the desktop keyring.
 *
 * - The PIN-sealed vault (`vault.json`) and its public-key hint are files in
 *   [directory] (XDG data, mode 0700). They hold no usable secret on their own.
 * - The per-install vault secret and the trusted-device session key are items
 *   in the Secret Service, under this directory's [profile] ID.
 *
 * Fails closed: without a working Secret Service nothing is created, nothing
 * is unlocked from a session, and no file ever holds a secret instead.
 */
class KeyringIdentity(val directory: File, private val service: (profile: String) -> SecretService) {
    val vaultFile: File get() = File(directory, VAULT_FILE)

    /** A non-secret identifier that keeps this data directory's keyring items apart from another's. */
    val profile: String by lazy { readOrCreateProfile() }

    val keyring: SecretService by lazy { service(profile) }

    fun identityService(): IdentityService {
        ensurePrivateDirectory(directory)
        return IdentityService(
            vaultFile,
            KeyringVaultSecretStore(keyring, File(directory, VAULT_SECRET_MARKER)),
            backgroundStore = null,
            sessionStore = KeyringSessionKeyStore(keyring),
        )
    }

    private fun readOrCreateProfile(): String {
        ensurePrivateDirectory(directory)
        val file = File(directory, PROFILE_FILE)
        file.takeIf { it.isFile }?.readText()?.trim()?.takeIf { valid(it) }?.let { return it }
        val created = UUID.randomUUID().toString()
        writeAtomically(file, created.toByteArray())
        return file.readText().trim().takeIf { valid(it) } ?: error("Could not record the keyring profile")
    }

    private fun valid(value: String) = value.length in 8..64 && value.all { it.isLetterOrDigit() || it == '-' }

    companion object {
        const val VAULT_FILE = "vault.json"
        const val PROFILE_FILE = "keyring-profile"
        const val VAULT_SECRET_MARKER = "vault-secret.stored"

        fun ensurePrivateDirectory(directory: File) {
            directory.mkdirs()
            runCatching { Files.setPosixFilePermissions(directory.toPath(), PosixFilePermissions.fromString("rwx------")) }
        }

        fun writeAtomically(file: File, bytes: ByteArray) {
            val temp = File(file.parentFile, ".${file.name}.tmp")
            temp.writeBytes(bytes)
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        }
    }
}

/**
 * The per-install secret combined with the PIN to open the vault.
 *
 * [marker] records (without any secret) that the item was stored. With the
 * marker present, a missing or unreadable item is reported as
 * [IdentityError.KeychainUnavailable], never as "absent": the vault would
 * otherwise be paired with a freshly generated secret it cannot open.
 */
class KeyringVaultSecretStore(private val keyring: SecretService, private val marker: File) : VaultSecretStore {
    override fun read(): ByteArray? {
        val stored = try {
            keyring.lookup(PURPOSE)
        } catch (e: SecretServiceUnavailable) {
            throw IdentityError.KeychainUnavailable
        }
        if (stored == null && marker.exists()) throw IdentityError.KeychainUnavailable
        return stored
    }

    override fun write(data: ByteArray) {
        try {
            keyring.store(PURPOSE, LABEL, data)
        } catch (e: SecretServiceUnavailable) {
            throw IdentityError.KeychainUnavailable
        }
        KeyringIdentity.writeAtomically(marker, "stored\n".toByteArray())
    }

    companion object {
        const val PURPOSE = "vault-secret"
        const val LABEL = "Ambulando identity vault key"
    }
}

/**
 * The trusted-device session: the unlocked key, kept in the desktop keyring so
 * Ambulando stays unlocked across restarts until Lock, as on the Mac. The
 * keyring is itself locked with the desktop login. [read] returns null when the
 * item is absent or cannot be read now, which leaves the identity locked.
 */
class KeyringSessionKeyStore(private val keyring: SecretService) : SessionKeyStore {
    override fun read(): SessionKey? {
        val bytes = try { keyring.lookup(PURPOSE) } catch (e: SecretServiceUnavailable) { null } ?: return null
        return try { SessionKey.decode(bytes) } finally { bytes.fill(0) }
    }

    override fun write(key: SessionKey) {
        val bytes = key.encode()
        try {
            keyring.store(PURPOSE, LABEL, bytes)
        } finally {
            bytes.fill(0)
        }
    }

    override fun delete() = keyring.clear(PURPOSE)

    companion object {
        const val PURPOSE = "session-key"
        const val LABEL = "Ambulando unlocked session"
    }
}
