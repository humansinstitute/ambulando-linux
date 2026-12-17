package studio.otherstuff.ambulando.linux.core

/** The Linux targets, in support order. */
enum class TargetKind(val label: String) {
    Omarchy("Omarchy (first supported target)"),
    Ubuntu("Ubuntu (second supported target)"),
    OtherLinux("Other Linux (not a supported target)"),
    NotLinux("Not Linux (development only)"),
}

/** Facts about the machine and session, gathered by `integration/`. */
data class PlatformFacts(
    val osName: String,
    val osVersion: String,
    val architecture: String,
    val javaVersion: String,
    val javaVendor: String,
    val distribution: String,
    val target: TargetKind,
    val sessionType: String,
    val desktop: String,
    val compositor: String,
)

enum class CapabilityStatus(val label: String) {
    Available("available"),
    Unavailable("unavailable"),
    NotImplemented("not implemented"),
    Unknown("unknown"),
}

/** One integration and whether it works here, stated without guessing. */
data class Capability(val name: String, val status: CapabilityStatus, val detail: String)

data class DiagnosticsSection(val title: String, val entries: List<Pair<String, String>>)

/**
 * A diagnostics report safe to copy into a bug report: counts, versions and
 * states only. It never contains keys, tokens, message text or identities, and
 * the home directory is shown as `~`.
 */
data class DiagnosticsReport(val sections: List<DiagnosticsSection>) {
    fun render(): String = sections.joinToString("\n\n") { section ->
        buildString {
            append(section.title)
            section.entries.forEach { (key, value) -> append("\n  ").append(key).append(": ").append(value) }
        }
    }

    companion object {
        fun build(
            build: BuildInfo,
            platform: PlatformFacts,
            paths: List<Pair<String, String>>,
            capabilities: List<Capability>,
            preferences: UiPreferences,
            preferencesProblem: String?,
            homeDirectory: String?,
        ): DiagnosticsReport {
            val redact = PathRedactor(homeDirectory)
            return DiagnosticsReport(
                listOf(
                    DiagnosticsSection(
                        "Build",
                        listOf(
                            "Version" to build.label,
                            "Source" to build.commit + if (build.dirty) " (modified tree)" else "",
                        ),
                    ),
                    DiagnosticsSection(
                        "Platform",
                        listOf(
                            "Target" to platform.target.label,
                            "Distribution" to platform.distribution,
                            "Kernel" to "${platform.osName} ${platform.osVersion} (${platform.architecture})",
                            "Session" to platform.sessionType,
                            "Desktop" to platform.desktop,
                            "Compositor" to platform.compositor,
                            "Java runtime" to "${platform.javaVersion} (${platform.javaVendor})",
                        ),
                    ),
                    DiagnosticsSection("Storage locations", paths.map { (name, path) -> name to redact(path) }),
                    DiagnosticsSection(
                        "Integrations",
                        capabilities.map { it.name to "${it.status.label}: ${it.detail}" },
                    ),
                    DiagnosticsSection(
                        "Interface",
                        listOf(
                            "Theme" to preferences.theme.label,
                            "Text size" to "${(TextScale.factor(preferences.textScaleStep) * 100).toInt()}%",
                            "Sections" to AppSection.strip(preferences.sections).joinToString(", ") { it.title },
                            "Preferences" to (preferencesProblem ?: "loaded"),
                        ),
                    ),
                ),
            )
        }
    }
}

/** Shows paths under the home directory as `~/…` so reports do not reveal user names. */
class PathRedactor(private val home: String?) {
    operator fun invoke(path: String): String {
        val base = home?.trimEnd('/')?.takeIf { it.isNotEmpty() } ?: return path
        return when {
            path == base -> "~"
            path.startsWith("$base/") -> "~" + path.removePrefix(base)
            else -> path
        }
    }
}
