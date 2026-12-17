package studio.otherstuff.ambulando.linux.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class BuildInfoTest {
    @Test
    fun parsesGeneratedProperties() {
        val info = BuildInfo.parse("version=0.1.0\nbuild=7\ncommit=abc123\ndirty=true\n")
        assertEquals(BuildInfo("0.1.0", 7, "abc123", dirty = true), info)
        assertEquals("0.1.0 (build 7)", info.label)
        assertEquals("0.1.0 (build 7) · abc123 (modified)", info.fullLabel)
    }

    @Test
    fun rejectsMissingOrNonPositiveBuild() {
        assertFailsWith<IllegalArgumentException> { BuildInfo.parse("version=0.1.0\n") }
        assertFailsWith<IllegalArgumentException> { BuildInfo.parse("version=0.1.0\nbuild=0\n") }
        assertFailsWith<IllegalArgumentException> { BuildInfo.parse("build=3\n") }
    }

    @Test
    fun generatedResourceMatchesTheSingleVersionSource() {
        // The build generates this resource from gradle.properties; a test run must see it.
        val info = BuildInfo.load()
        assertTrue(info.build > 0, "generated build info should be on the classpath")
        assertTrue(info.version.matches(Regex("""\d+\.\d+\.\d+""")))
    }
}
