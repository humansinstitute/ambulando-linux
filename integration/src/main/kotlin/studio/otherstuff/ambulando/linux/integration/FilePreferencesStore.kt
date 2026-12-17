package studio.otherstuff.ambulando.linux.integration

import studio.otherstuff.ambulando.linux.core.PreferencesLoad
import studio.otherstuff.ambulando.linux.core.PreferencesStore
import studio.otherstuff.ambulando.linux.core.UiPreferences
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.attribute.PosixFilePermissions

/**
 * Stores interface preferences as JSON in the XDG config directory. The file
 * holds no secrets. Writes go to a temporary file that atomically replaces the
 * old one, so a crash never leaves half a file. A damaged file is kept aside
 * and reported, and defaults are used.
 *
 * Verified: unit tests on a temporary directory.
 */
class FilePreferencesStore(private val file: File) : PreferencesStore {
    override fun load(): PreferencesLoad {
        if (!file.exists()) return PreferencesLoad(UiPreferences())
        return try {
            PreferencesLoad(UiPreferences.decode(file.readText()))
        } catch (error: Exception) {
            val aside = File(file.parentFile, "${file.name}.unreadable")
            runCatching { Files.move(file.toPath(), aside.toPath(), StandardCopyOption.REPLACE_EXISTING) }
            PreferencesLoad(UiPreferences(), "saved preferences were unreadable and were set aside; defaults in use")
        }
    }

    override fun save(preferences: UiPreferences) {
        val directory = file.parentFile
        directory.mkdirs()
        runCatching { Files.setPosixFilePermissions(directory.toPath(), PosixFilePermissions.fromString("rwx------")) }
        val temporary = File.createTempFile(file.name, ".tmp", directory)
        try {
            temporary.writeText(UiPreferences.encode(preferences))
            try {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            temporary.delete()
        }
    }
}
