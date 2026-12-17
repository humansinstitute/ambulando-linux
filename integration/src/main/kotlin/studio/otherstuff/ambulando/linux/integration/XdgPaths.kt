package studio.otherstuff.ambulando.linux.integration

import java.io.File

/**
 * Ambulando's directories under the XDG Base Directory specification. A variable
 * that is unset, empty or not absolute is ignored, as the specification requires.
 *
 * Verified: unit tests only. Real-session check on Omarchy and Ubuntu is pending.
 */
data class XdgPaths(val config: File, val data: File, val state: File, val cache: File) {
    val preferencesFile: File get() = File(config, "preferences.json")

    fun describe(): List<Pair<String, String>> = listOf(
        "Config" to config.path,
        "Data" to data.path,
        "State" to state.path,
        "Cache" to cache.path,
    )

    companion object {
        const val APP_DIRECTORY = "ambulando"

        fun resolve(env: Map<String, String>, home: String): XdgPaths {
            fun base(variable: String, fallback: String): File =
                env[variable]?.takeIf { it.isNotEmpty() && File(it).isAbsolute }?.let(::File) ?: File(home, fallback)
            return XdgPaths(
                config = File(base("XDG_CONFIG_HOME", ".config"), APP_DIRECTORY),
                data = File(base("XDG_DATA_HOME", ".local/share"), APP_DIRECTORY),
                state = File(base("XDG_STATE_HOME", ".local/state"), APP_DIRECTORY),
                cache = File(base("XDG_CACHE_HOME", ".cache"), APP_DIRECTORY),
            )
        }

        fun current(): XdgPaths = resolve(System.getenv(), System.getProperty("user.home"))
    }
}
