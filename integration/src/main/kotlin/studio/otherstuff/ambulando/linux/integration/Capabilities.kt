package studio.otherstuff.ambulando.linux.integration

import studio.otherstuff.ambulando.linux.core.Capability
import studio.otherstuff.ambulando.linux.core.CapabilityStatus
import studio.otherstuff.ambulando.linux.core.PlatformFacts

/**
 * The integration capabilities reported in Diagnostics. Each entry states what
 * this build actually does; nothing is reported as available without a check.
 */
object Capabilities {
    fun report(platform: PlatformFacts, colorScheme: ColorSchemeReading?, awtToolkit: String): List<Capability> = listOf(
        Capability(
            "Display",
            if (awtToolkit.contains("Headless", ignoreCase = true)) CapabilityStatus.Unavailable else CapabilityStatus.Available,
            displayDetail(platform, awtToolkit),
        ),
        when (val reading = colorScheme) {
            null -> Capability("Light/dark preference", CapabilityStatus.Unknown, "not read yet")
            else -> Capability(
                "Light/dark preference",
                if (reading.scheme == SystemColorScheme.Unknown) CapabilityStatus.Unavailable else CapabilityStatus.Available,
                reading.detail,
            )
        },
        Capability("Secret Service (keyring)", CapabilityStatus.NotImplemented, "identity storage arrives with M1B; no keys are stored"),
        Capability("NStack connection", CapabilityStatus.NotImplemented, "secure chat sync arrives in M1B"),
        Capability("Browser and Autopilot", CapabilityStatus.NotImplemented, "arrives in M1C"),
        Capability("Notifications and URL handler", CapabilityStatus.NotImplemented, "not started"),
    )

    private fun displayDetail(platform: PlatformFacts, awtToolkit: String): String {
        val toolkit = awtToolkit.substringAfterLast('.')
        return if (platform.sessionType.startsWith("wayland") && toolkit.contains("X11", ignoreCase = true)) {
            "$toolkit through XWayland; native Wayland is M1C work"
        } else {
            "$toolkit on ${platform.sessionType}"
        }
    }
}
