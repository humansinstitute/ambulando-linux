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
         * Sections in the navigation strip. Apps lives in the sidebar, as on the
         * Mac since source build 202. Their position here is their number:
         * Ctrl+1 opens the first.
         */
        fun strip(visibility: SectionVisibility): List<AppSection> = entries.filter { section ->
            when (section) {
                Apps -> false
                Chat -> visibility.chat
                Agents -> visibility.agents
                Context -> visibility.context
                else -> true
            }
        }
    }
}

/** Device-local section options, with the Mac's defaults (Agents and Context off). */
data class SectionVisibility(val chat: Boolean = true, val agents: Boolean = false, val context: Boolean = false) {
    fun isVisible(section: AppSection): Boolean = section == AppSection.Apps || section in AppSection.strip(this)
}

/**
 * Where each section stands on Linux. Chat works from M1B; every other section
 * says plainly that its data is not available yet and which milestone brings it.
 */
object SectionCatalog {
    const val NOT_YET_AVAILABLE = "Not available on Linux yet"

    /** Sections with a working Linux screen. */
    fun isAvailable(section: AppSection): Boolean = section == AppSection.Chat

    fun milestone(section: AppSection): String = when (section) {
        AppSection.Chat -> "M1B: secure NStack chat (available)"
        AppSection.Agents, AppSection.Apps -> "M1C: browser, Autopilot and local agents"
        else -> "M2 and later: Mac workflow parity"
    }
}
