package studio.otherstuff.ambulando.linux.integration

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals

class XdgPathsTest {
    @Test
    fun fallsBackToSpecDefaults() {
        val paths = XdgPaths.resolve(emptyMap(), "/home/u")
        assertEquals(File("/home/u/.config/ambulando"), paths.config)
        assertEquals(File("/home/u/.local/share/ambulando"), paths.data)
        assertEquals(File("/home/u/.local/state/ambulando"), paths.state)
        assertEquals(File("/home/u/.cache/ambulando"), paths.cache)
        assertEquals(File("/home/u/.config/ambulando/preferences.json"), paths.preferencesFile)
    }

    @Test
    fun honoursAbsoluteVariablesAndIgnoresEmptyOrRelativeOnes() {
        val paths = XdgPaths.resolve(
            mapOf("XDG_CONFIG_HOME" to "/cfg", "XDG_DATA_HOME" to "", "XDG_STATE_HOME" to "relative/state", "XDG_CACHE_HOME" to "/c"),
            "/home/u",
        )
        assertEquals(File("/cfg/ambulando"), paths.config)
        assertEquals(File("/home/u/.local/share/ambulando"), paths.data)
        assertEquals(File("/home/u/.local/state/ambulando"), paths.state)
        assertEquals(File("/c/ambulando"), paths.cache)
    }
}
