package studio.otherstuff.ambulando.linux.core

/**
 * Identity of the running build. The values are generated at build time from
 * `gradle.properties` (the single version source) and the Git commit.
 */
data class BuildInfo(
    val version: String,
    val build: Int,
    val commit: String,
    val dirty: Boolean,
) {
    /** "0.1.0 (build 1)", as shown in About and Diagnostics. */
    val label: String get() = "$version (build $build)"

    /** Label plus the source commit, marking an uncommitted tree. */
    val fullLabel: String get() = "$label · ${commit}${if (dirty) " (modified)" else ""}"

    companion object {
        const val RESOURCE = "/ambulando-build.properties"

        /** Used when the generated resource is missing, so the UI can say so. */
        val UNKNOWN = BuildInfo(version = "unknown", build = 0, commit = "unknown", dirty = false)

        fun parse(text: String): BuildInfo {
            val values = text.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") && '=' in it }
                .associate { line -> line.substringBefore('=').trim() to line.substringAfter('=').trim() }
            val version = values["version"]?.takeIf { it.isNotEmpty() }
                ?: throw IllegalArgumentException("build info has no version")
            val build = values["build"]?.toIntOrNull()?.takeIf { it > 0 }
                ?: throw IllegalArgumentException("build info has no positive build number")
            return BuildInfo(
                version = version,
                build = build,
                commit = values["commit"]?.takeIf { it.isNotEmpty() } ?: "unknown",
                dirty = values["dirty"] == "true",
            )
        }

        /** Reads the generated resource; [UNKNOWN] if it is absent or malformed. */
        fun load(): BuildInfo = runCatching {
            BuildInfo::class.java.getResourceAsStream(RESOURCE)?.use { parse(it.readBytes().decodeToString()) }
        }.getOrNull() ?: UNKNOWN
    }
}
