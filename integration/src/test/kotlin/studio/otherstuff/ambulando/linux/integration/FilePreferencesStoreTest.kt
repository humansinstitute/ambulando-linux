package studio.otherstuff.ambulando.linux.integration

import studio.otherstuff.ambulando.linux.core.ThemePreference
import studio.otherstuff.ambulando.linux.core.UiPreferences
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FilePreferencesStoreTest {
    private val directory: File = Files.createTempDirectory("ambulando-prefs-test").toFile()

    @AfterTest
    fun cleanUp() {
        directory.deleteRecursively()
    }

    @Test
    fun missingFileGivesDefaults() {
        val load = FilePreferencesStore(File(directory, "config/preferences.json")).load()
        assertEquals(UiPreferences(), load.preferences)
        assertNull(load.problem)
    }

    @Test
    fun savesAtomicallyAndReloads() {
        val file = File(directory, "config/preferences.json")
        val store = FilePreferencesStore(file)
        val prefs = UiPreferences(theme = ThemePreference.Dark, lastRoute = "section:tasks")
        store.save(prefs)
        store.save(prefs.copy(textScaleStep = 1))
        assertEquals(prefs.copy(textScaleStep = 1), store.load().preferences)
        assertEquals(listOf("preferences.json"), file.parentFile.list()!!.toList(), "no temporary files are left behind")
    }

    @Test
    fun damagedFileIsSetAsideAndReported() {
        val file = File(directory, "preferences.json").apply { writeText("{not json") }
        val load = FilePreferencesStore(file).load()
        assertEquals(UiPreferences(), load.preferences)
        assertNotNull(load.problem)
        assertFalse(file.exists())
        assertTrue(File(directory, "preferences.json.unreadable").exists())
    }
}
