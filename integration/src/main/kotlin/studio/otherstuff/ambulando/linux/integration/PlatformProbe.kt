package studio.otherstuff.ambulando.linux.integration

import studio.otherstuff.ambulando.linux.core.PlatformFacts
import studio.otherstuff.ambulando.linux.core.TargetKind
import java.io.File

/** Read-only access to the few files the probe looks at, so tests can supply fakes. */
interface HostFiles {
    fun readText(path: String): String?
    fun isDirectory(path: String): Boolean

    object Real : HostFiles {
        override fun readText(path: String): String? = runCatching { File(path).takeIf { it.isFile }?.readText() }.getOrNull()
        override fun isDirectory(path: String): Boolean = File(path).isDirectory
    }
}

/**
 * Describes the machine and desktop session from environment variables, Java
 * system properties and `/etc/os-release`. It reads nothing else and makes no
 * network or bus calls.
 *
 * Verified: unit tests with fakes. Real-session check on Omarchy and Ubuntu is pending.
 */
class PlatformProbe(
    private val env: Map<String, String>,
    private val properties: Map<String, String>,
    private val files: HostFiles,
) {
    fun facts(): PlatformFacts {
        val osName = properties["os.name"].orEmpty()
        val osRelease = parseOsRelease(files.readText("/etc/os-release") ?: files.readText("/usr/lib/os-release"))
        return PlatformFacts(
            osName = osName.ifEmpty { "unknown" },
            osVersion = properties["os.version"] ?: "unknown",
            architecture = properties["os.arch"] ?: "unknown",
            javaVersion = properties["java.runtime.version"] ?: properties["java.version"] ?: "unknown",
            javaVendor = properties["java.vendor"] ?: "unknown",
            distribution = osRelease["PRETTY_NAME"] ?: osRelease["NAME"] ?: if (osName == "Linux") "unknown" else osName,
            target = target(osName, osRelease),
            sessionType = sessionType(),
            desktop = env["XDG_CURRENT_DESKTOP"]?.takeIf { it.isNotBlank() } ?: env["DESKTOP_SESSION"]?.takeIf { it.isNotBlank() } ?: "unknown",
            compositor = compositor(),
        )
    }

    /** Omarchy is Arch Linux with Omarchy installed in the user's data directory. */
    private fun target(osName: String, osRelease: Map<String, String>): TargetKind {
        if (osName != "Linux") return TargetKind.NotLinux
        val ids = (listOfNotNull(osRelease["ID"]) + osRelease["ID_LIKE"].orEmpty().split(' ')).filter { it.isNotBlank() }
        val home = properties["user.home"]
        val omarchyInstalled = env["OMARCHY_PATH"]?.let(files::isDirectory) == true ||
            (home != null && files.isDirectory("$home/.local/share/omarchy"))
        return when {
            "arch" in ids && omarchyInstalled -> TargetKind.Omarchy
            osRelease["ID"] == "ubuntu" -> TargetKind.Ubuntu
            else -> TargetKind.OtherLinux
        }
    }

    private fun sessionType(): String {
        val declared = env["XDG_SESSION_TYPE"]?.takeIf { it.isNotBlank() }
        val wayland = !env["WAYLAND_DISPLAY"].isNullOrBlank()
        val x11 = !env["DISPLAY"].isNullOrBlank()
        val type = declared ?: when {
            wayland -> "wayland"
            x11 -> "x11"
            else -> "none"
        }
        return if (type == "wayland") {
            if (x11) "wayland (XWayland available)" else "wayland (no XWayland display)"
        } else {
            type
        }
    }

    private fun compositor(): String = when {
        !env["HYPRLAND_INSTANCE_SIGNATURE"].isNullOrBlank() -> "Hyprland"
        !env["SWAYSOCK"].isNullOrBlank() -> "sway"
        else -> "unknown"
    }

    companion object {
        fun current(): PlatformProbe = PlatformProbe(
            env = System.getenv(),
            properties = System.getProperties().stringPropertyNames().associateWith { System.getProperty(it) },
            files = HostFiles.Real,
        )

        /** Parses `os-release` (shell-style `KEY=value` with optional quotes). */
        fun parseOsRelease(text: String?): Map<String, String> = text.orEmpty().lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
            .associate { line ->
                val key = line.substringBefore('=')
                val raw = line.substringAfter('=')
                key to raw.removeSurrounding("\"").removeSurrounding("'")
            }
    }
}
