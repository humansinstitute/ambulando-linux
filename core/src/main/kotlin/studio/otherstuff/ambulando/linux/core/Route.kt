package studio.otherstuff.ambulando.linux.core

/** A place the shell can show. */
sealed interface Route {
    val storageKey: String

    data object Home : Route { override val storageKey = "home" }

    data class Section(val section: AppSection) : Route { override val storageKey = "section:${section.storageKey}" }

    data object Settings : Route { override val storageKey = "settings" }

    data object Diagnostics : Route { override val storageKey = "diagnostics" }

    companion object {
        fun fromStorageKey(key: String?): Route? = when {
            key == null -> null
            key == Home.storageKey -> Home
            key == Settings.storageKey -> Settings
            key == Diagnostics.storageKey -> Diagnostics
            key.startsWith("section:") -> AppSection.fromStorageKey(key.removePrefix("section:"))?.let(::Section)
            else -> null
        }
    }
}
