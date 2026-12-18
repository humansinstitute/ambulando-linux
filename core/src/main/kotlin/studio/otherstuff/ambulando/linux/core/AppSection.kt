package studio.otherstuff.ambulando.linux.core

/**
 * The workspace sections, in the Mac app's order and with its titles
 * (`native-ip` `AppMode`). [storageKey] matches the Mac's stored raw values so
 * saved navigation stays comparable across clients.
 */
enum class AppSection(val title: String, val storageKey: String, val summary: String) {
    Deck("Deck", "deck", "Briefing, latest updates, goals and pinned items"),
    Chat("Chat", "chat", "Channels, conversations and direct messages"),
    Tasks("Tasks", "tasks", "Task lists and boards for the current context"),
    Artefacts("Artefacts", "docs", "Documents, whiteboards and HTML artefacts"),
    Files("Files", "files", "Channel files and folders"),
    Agents("Agents", "agents", "Installed agents and their activity"),
    Context("Context", "context", "The scope's context outline"),
    Apps("Apps", "toolbox", "Your WApps and napplets"),
    ;

    companion object {
        fun fromStorageKey(key: String?): AppSection? = entries.firstOrNull { it.storageKey == key }

        /**
         * Sections in the navigation strip. Apps and Agents live in the sidebar
         * and are always reachable there, as on the Mac (Apps since source build
         * 202; Agents is "always visible on Mac" in `WorkspacePeerLinks`). Their
         * position here is their number: Ctrl+1 opens the first.
         */
        fun strip(visibility: SectionVisibility): List<AppSection> = entries.filter { section ->
            when (section) {
                Apps, Agents -> false
                Chat -> visibility.chat
                Context -> visibility.context
                else -> true
            }
        }

        /** Sidebar destinations: not strip tabs, never hidden. */
        val sidebarSections: Set<AppSection> = setOf(Apps, Agents)
    }
}

/**
 * Device-local section options, with the Mac's defaults (Context off). [agents] is kept for saved preferences from
 * earlier builds; Agents is now a sidebar destination and always visible, as on the Mac.
 */
data class SectionVisibility(val chat: Boolean = true, val agents: Boolean = false, val context: Boolean = false) {
    fun isVisible(section: AppSection): Boolean = section in AppSection.sidebarSections || section in AppSection.strip(this)
}

/**
 * Where each section stands on Linux. Chat works from M1B; Artefacts (HTML
 * artefacts in a sandboxed viewer window) and Agents (read-only Autopilot status)
 * from M1C. Every other section says plainly that its data is not available yet
 * and which milestone brings it.
 */
object SectionCatalog {
    const val NOT_YET_AVAILABLE = "Not available on Linux yet"

    /** Sections with a working Linux screen. */
    fun isAvailable(section: AppSection): Boolean = section in setOf(AppSection.Chat, AppSection.Artefacts, AppSection.Agents)

    fun milestone(section: AppSection): String = when (section) {
        AppSection.Chat -> "M1B: secure NStack chat (available)"
        AppSection.Artefacts -> "M1C: HTML artefacts in a sandboxed viewer (available); whiteboards, flows and editing in M2"
        AppSection.Agents -> "M1C: read-only Autopilot and agent status (available); agent setup and instructions later"
        AppSection.Apps -> "M2 and later: WApps and napplets"
        else -> "M2 and later: Mac workflow parity"
    }
}
