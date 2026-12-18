package studio.otherstuff.ambulando.linux.core

/** A place the shell can show. */
sealed interface Route {
    val storageKey: String

    data object Home : Route { override val storageKey = "home" }

    data class Section(val section: AppSection) : Route { override val storageKey = "section:${section.storageKey}" }

    data object Settings : Route { override val storageKey = "settings" }

    data object Diagnostics : Route { override val storageKey = "diagnostics" }

    /** A sidebar destination that is not a section tab (Mac `SidebarContent` shortcuts). */
    data class Place(val destination: Destination) : Route { override val storageKey = "place:${destination.storageKey}" }

    /** Connect an NStack and choose a workspace (Mac "Add a workspace"). */
    data object AddWorkspace : Route { override val storageKey = "add-workspace" }

    companion object {
        fun fromStorageKey(key: String?): Route? = when {
            key == null -> null
            key == Home.storageKey -> Home
            key == Settings.storageKey -> Settings
            key == Diagnostics.storageKey -> Diagnostics
            key == AddWorkspace.storageKey -> AddWorkspace
            key.startsWith("section:") -> AppSection.fromStorageKey(key.removePrefix("section:"))?.let(::Section)
            key.startsWith("place:") -> Destination.fromStorageKey(key.removePrefix("place:"))?.let(::Place)
            else -> null
        }
    }
}

/**
 * The Mac sidebar's destinations beside the section tabs, in its order: the workspace shortcuts (Inbox, Goals,
 * Routines), the Solo group (Chief of Staff, Note to self, Topics) and Manage scopes. [solo] marks the Solo group.
 */
enum class Destination(val title: String, val storageKey: String, val solo: Boolean = false) {
    Inbox("Inbox", "inbox"),
    Goals("Goals", "goals"),
    Routines("Routines", "routines"),
    ChiefOfStaff("Chief of Staff", "chief-of-staff", solo = true),
    NoteToSelf("Note to self", "note-to-self", solo = true),
    Topics("Topics", "topics", solo = true),
    ManageScopes("Manage scopes", "manage-scopes"),
    ;

    companion object {
        fun fromStorageKey(key: String?): Destination? = entries.firstOrNull { it.storageKey == key }
    }
}
