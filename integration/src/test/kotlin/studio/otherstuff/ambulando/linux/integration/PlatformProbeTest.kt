package studio.otherstuff.ambulando.linux.integration

import studio.otherstuff.ambulando.linux.core.TargetKind
import kotlin.test.Test
import kotlin.test.assertEquals

class PlatformProbeTest {
    private class FakeFiles(val texts: Map<String, String> = emptyMap(), val dirs: Set<String> = emptySet()) : HostFiles {
        override fun readText(path: String) = texts[path]
        override fun isDirectory(path: String) = path in dirs
    }

    private val linux = mapOf("os.name" to "Linux", "os.version" to "6.12.1", "os.arch" to "amd64", "user.home" to "/home/u", "java.version" to "21.0.5")
    private val arch = "NAME=\"Arch Linux\"\nPRETTY_NAME=\"Arch Linux\"\nID=arch\n"
    private val ubuntu = "PRETTY_NAME=\"Ubuntu 24.04.1 LTS\"\nNAME=\"Ubuntu\"\nVERSION_ID=\"24.04\"\nID=ubuntu\nID_LIKE=debian\n"

    @Test
    fun recognisesOmarchyOnHyprland() {
        val facts = PlatformProbe(
            env = mapOf("XDG_SESSION_TYPE" to "wayland", "WAYLAND_DISPLAY" to "wayland-1", "DISPLAY" to ":0", "XDG_CURRENT_DESKTOP" to "Hyprland", "HYPRLAND_INSTANCE_SIGNATURE" to "sig"),
            properties = linux,
            files = FakeFiles(mapOf("/etc/os-release" to arch), setOf("/home/u/.local/share/omarchy")),
        ).facts()
        assertEquals(TargetKind.Omarchy, facts.target)
        assertEquals("Arch Linux", facts.distribution)
        assertEquals("wayland (XWayland available)", facts.sessionType)
        assertEquals("Hyprland", facts.compositor)
        assertEquals("Hyprland", facts.desktop)
    }

    @Test
    fun plainArchIsNotOmarchy() {
        val facts = PlatformProbe(emptyMap(), linux, FakeFiles(mapOf("/etc/os-release" to arch))).facts()
        assertEquals(TargetKind.OtherLinux, facts.target)
        assertEquals("none", facts.sessionType)
    }

    @Test
    fun recognisesUbuntuFromFallbackOsRelease() {
        val facts = PlatformProbe(
            mapOf("XDG_SESSION_TYPE" to "x11", "DISPLAY" to ":0", "XDG_CURRENT_DESKTOP" to "ubuntu:GNOME"),
            linux,
            FakeFiles(mapOf("/usr/lib/os-release" to ubuntu)),
        ).facts()
        assertEquals(TargetKind.Ubuntu, facts.target)
        assertEquals("Ubuntu 24.04.1 LTS", facts.distribution)
        assertEquals("x11", facts.sessionType)
    }

    @Test
    fun waylandWithoutXWaylandIsReported() {
        val facts = PlatformProbe(mapOf("WAYLAND_DISPLAY" to "wayland-0"), linux, FakeFiles()).facts()
        assertEquals("wayland (no XWayland display)", facts.sessionType)
    }

    @Test
    fun nonLinuxIsDevelopmentOnly() {
        val facts = PlatformProbe(emptyMap(), mapOf("os.name" to "Mac OS X"), FakeFiles()).facts()
        assertEquals(TargetKind.NotLinux, facts.target)
        assertEquals("Mac OS X", facts.distribution)
    }

    @Test
    fun parsesQuotedOsRelease() {
        assertEquals(mapOf("A" to "x y", "B" to "z", "C" to "plain"), PlatformProbe.parseOsRelease("# c\nA=\"x y\"\nB='z'\nC=plain\n\n"))
    }
}
