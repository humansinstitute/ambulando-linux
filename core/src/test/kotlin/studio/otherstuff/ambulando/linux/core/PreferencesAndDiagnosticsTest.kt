package studio.otherstuff.ambulando.linux.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PreferencesAndDiagnosticsTest {
    @Test
    fun preferencesRoundTripAndIgnoreNewerFields() {
        val prefs = UiPreferences(theme = ThemePreference.Dark, textScaleStep = 2, sidebarVisible = false, lastRoute = "settings", showAgents = true)
        assertEquals(prefs, UiPreferences.decode(UiPreferences.encode(prefs)))
        val newer = """{"schema":2,"theme":"light","futureField":{"x":1},"textScaleStep":99}"""
        val decoded = UiPreferences.decode(newer)
        assertEquals(ThemePreference.Light, decoded.theme)
        assertEquals(TextScale.maxStep, decoded.textScaleStep)
    }

    @Test
    fun sidebarDestinationsRoundTripAsSavedRoutes() {
        Destination.entries.forEach { destination ->
            val route = Route.Place(destination)
            assertEquals(route, Route.fromStorageKey(route.storageKey))
        }
        assertEquals("place:manage-scopes", Route.Place(Destination.ManageScopes).storageKey)
        assertEquals(null, Route.fromStorageKey("place:no-such-place"))
        assertEquals(Route.Place(Destination.Goals), ShellState.restore(UiPreferences(lastRoute = "place:goals")).route)
        assertEquals(listOf(Destination.ChiefOfStaff, Destination.NoteToSelf, Destination.Topics), Destination.entries.filter { it.solo })
    }

    private val platform = PlatformFacts(
        osName = "Linux", osVersion = "6.12", architecture = "amd64", javaVersion = "21.0.5", javaVendor = "Arch Linux",
        distribution = "Arch Linux", target = TargetKind.Omarchy, sessionType = "wayland", desktop = "Hyprland", compositor = "Hyprland",
    )

    @Test
    fun diagnosticsRedactHomeAndStateIntegrationsHonestly() {
        val report = DiagnosticsReport.build(
            build = BuildInfo("0.1.0", 4, "abc", dirty = false),
            platform = platform,
            paths = listOf("Config" to "/home/someone/.config/ambulando", "Other" to "/home/someoneelse/x", "Root" to "/home/someone"),
            capabilities = listOf(Capability("NStack connection", CapabilityStatus.NotImplemented, "arrives in M1B")),
            preferences = UiPreferences(),
            preferencesProblem = null,
            homeDirectory = "/home/someone/",
        ).render()
        assertTrue("Config: ~/.config/ambulando" in report)
        assertTrue("Other: /home/someoneelse/x" in report)
        assertTrue("Root: ~" in report)
        assertTrue("Version: 0.1.0 (build 4)" in report)
        assertTrue("Target: Omarchy (first supported target)" in report)
        assertTrue("NStack connection: not implemented: arrives in M1B" in report)
        assertFalse("/home/someone/" in report)
    }
}
