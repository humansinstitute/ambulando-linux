package studio.otherstuff.ambulando.linux.integration

import studio.otherstuff.ambulando.linux.core.Capability
import studio.otherstuff.ambulando.linux.core.CapabilityStatus
import studio.otherstuff.ambulando.linux.core.PlatformFacts
import studio.otherstuff.ambulando.linux.core.artefacts.ViewerAvailability
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.KeyringView
import studio.otherstuff.ambulando.linux.core.session.SessionState

/**
 * The integration capabilities reported in Diagnostics. Each entry states what
 * this build actually does; nothing is reported as available without a check.
 */
object Capabilities {
    fun report(platform: PlatformFacts, colorScheme: ColorSchemeReading?, awtToolkit: String, session: SessionState? = null, viewer: ViewerAvailability? = null): List<Capability> = listOf(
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
        keyring(session?.keyring),
        account(session),
        connection(session),
        artefactViewer(viewer),
        Capability("Autopilot status", CapabilityStatus.Available, "read-only, signed by the unlocked account; no agent commands"),
        Capability("Notifications and URL handler", CapabilityStatus.NotImplemented, "not started"),
    )

    private fun keyring(view: KeyringView?): Capability = when (view) {
        KeyringView.Available -> Capability("Secret Service (keyring)", CapabilityStatus.Available, "answers; identity secrets are kept there")
        is KeyringView.Unavailable -> Capability("Secret Service (keyring)", CapabilityStatus.Unavailable, view.reason + " Nothing is stored elsewhere.")
        KeyringView.Unknown, null -> Capability("Secret Service (keyring)", CapabilityStatus.Unknown, "not checked yet")
    }

    private fun artefactViewer(viewer: ViewerAvailability?): Capability = when (viewer) {
        is ViewerAvailability.Available -> Capability("HTML artefact viewer", CapabilityStatus.Available, "separate sandboxed window: ${viewer.detail}")
        is ViewerAvailability.Unavailable -> Capability("HTML artefact viewer", CapabilityStatus.Unavailable, viewer.reason + (viewer.advice?.let { " $it" } ?: ""))
        ViewerAvailability.Checking, null -> Capability("HTML artefact viewer", CapabilityStatus.Unknown, "not checked yet")
    }

    /** The identity's state only: no key, account ID or workspace name is included. */
    private fun account(session: SessionState?): Capability = when (session?.identity) {
        is IdentityView.Unlocked -> Capability("Identity", CapabilityStatus.Available, "unlocked")
        is IdentityView.Locked -> Capability("Identity", CapabilityStatus.Available, "locked")
        is IdentityView.Unavailable -> Capability("Identity", CapabilityStatus.Unavailable, "present but not readable now")
        IdentityView.None -> Capability("Identity", CapabilityStatus.Unknown, "none on this computer")
        IdentityView.Loading, null -> Capability("Identity", CapabilityStatus.Unknown, "not read yet")
    }

    private fun connection(session: SessionState?): Capability {
        if (session == null || session.connections.isEmpty()) return Capability("NStack connection", CapabilityStatus.Unknown, "not connected")
        val enabled = session.workspaces.count { it.enabled }
        val sync = when {
            session.sync.problem != null -> "last sync problem: ${session.sync.problem}"
            session.sync.active -> "syncing"
            else -> "idle"
        }
        return Capability(
            "NStack connection",
            if (session.sync.problem == null) CapabilityStatus.Available else CapabilityStatus.Unavailable,
            "${session.connections.size} server(s), ${session.workspaces.size} workspace(s) listed, $enabled enabled; $sync",
        )
    }

    private fun displayDetail(platform: PlatformFacts, awtToolkit: String): String {
        val toolkit = awtToolkit.substringAfterLast('.')
        return if (platform.sessionType.startsWith("wayland") && toolkit.contains("X11", ignoreCase = true)) {
            "$toolkit through XWayland; native Wayland is M1C work"
        } else {
            "$toolkit on ${platform.sessionType}"
        }
    }
}
