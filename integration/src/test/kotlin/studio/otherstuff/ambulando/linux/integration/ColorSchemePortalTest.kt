package studio.otherstuff.ambulando.linux.integration

import kotlin.test.Test
import kotlin.test.assertEquals

class ColorSchemePortalTest {
    @Test
    fun parsesPortalReplies() {
        assertEquals(SystemColorScheme.Dark, ColorSchemePortal.parse("(<<uint32 1>>,)\n").scheme)
        assertEquals(SystemColorScheme.Light, ColorSchemePortal.parse("(<uint32 2>,)").scheme)
        assertEquals(SystemColorScheme.NoPreference, ColorSchemePortal.parse("(<uint32 0>,)").scheme)
        assertEquals(SystemColorScheme.Unknown, ColorSchemePortal.parse("(<uint32 7>,)").scheme)
        assertEquals(SystemColorScheme.Unknown, ColorSchemePortal.parse("Error: no such interface").scheme)
    }

    @Test
    fun missingPortalDegradesToUnknown() {
        var seen: List<String>? = null
        val reading = ColorSchemePortal { command, timeout ->
            seen = command
            assertEquals(ColorSchemePortal.TIMEOUT_MILLIS, timeout)
            null
        }.read()
        assertEquals(SystemColorScheme.Unknown, reading.scheme)
        assertEquals("gdbus", seen?.first())
    }
}
