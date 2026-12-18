package studio.otherstuff.ambulando.linux.core.palette

import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Keymap
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.session.SessionState
import studio.otherstuff.ambulando.linux.core.workspace.TabKey

/** What choosing a palette entry does. Every action is one the app really performs now. */
sealed interface PaletteAction {
    data class Shell(val command: ShellCommand) : PaletteAction
    /** Opens a channel of the workspace in front: in the tab in front, or a new tab when the palette was opened for one. */
    data class OpenChannel(val channelId: String) : PaletteAction
    data class SelectTab(val key: TabKey) : PaletteAction
    data class OpenWorkspace(val boundaryId: String) : PaletteAction
    data object CloseThreadPanel : PaletteAction
    data object OpenPanelThreadInTab : PaletteAction
}

enum class PaletteKind(val label: String) { Tab("Tab"), Channel("Channel"), Workspace("Workspace"), Command("Command") }

data class PaletteEntry(
    /** Stable within one listing; used as a UI key and test tag. */
    val id: String,
    val title: String,
    val kind: PaletteKind,
    val action: PaletteAction,
    val detail: String? = null,
    val shortcut: String? = null,
)

/**
 * The command palette (Ctrl+K): open tabs, channels and workspaces of the
 * account, and the shell's commands. Built from local state only. Nothing from
 * a workspace is listed unless the session is unlocked, and only commands that
 * do something in the current state are offered (no placeholders).
 */
object CommandPalette {
    const val MAX_RESULTS = 50

    fun entries(shell: ShellState, session: SessionState): List<PaletteEntry> = buildList {
        val unlocked = session.unlocked
        val active = session.activeWorkspace?.takeIf { unlocked }
        if (active != null) {
            session.tabs.forEach { tab ->
                add(PaletteEntry("tab:${tab.key.channelId}:${tab.key.threadId.orEmpty()}", tab.title, PaletteKind.Tab, PaletteAction.SelectTab(tab.key), detail = if (tab.active) "Open tab" else "Tab"))
            }
            session.navigation.groups.forEach { group ->
                group.channels.forEach { channel ->
                    val title = (if (group.directMessages) "" else "#") + channel.label
                    add(PaletteEntry("channel:${channel.id}", title, PaletteKind.Channel, PaletteAction.OpenChannel(channel.id), detail = group.name))
                }
            }
            session.panel?.let {
                add(PaletteEntry("panel:tab", "Open thread in a tab", PaletteKind.Command, PaletteAction.OpenPanelThreadInTab))
                add(PaletteEntry("panel:close", "Close thread panel", PaletteKind.Command, PaletteAction.CloseThreadPanel))
                add(command("panel:toggle", if (shell.preferences.panelCollapsed) "Show thread panel" else "Collapse thread panel", ShellCommand.TogglePanel))
            }
            // Close tab acts only while the tab strip is on screen (see AppController), so it is offered only then.
            if (session.tabs.isNotEmpty() && session.chat != null && shell.route == Route.Section(AppSection.Chat)) add(command("tab:close", "Close tab", ShellCommand.CloseTab))
            if (session.tabs.size > 1) {
                add(command("tab:next", "Next tab", ShellCommand.NextTab))
                add(command("tab:previous", "Previous tab", ShellCommand.PreviousTab))
            }
        }
        if (unlocked) {
            session.workspaces.filter { it.enabled && !it.accessRemoved && it.id != session.activeWorkspaceId }.forEach { w ->
                add(PaletteEntry("workspace:${w.id}", "Switch to ${w.label}", PaletteKind.Workspace, PaletteAction.OpenWorkspace(w.id), detail = w.server))
            }
        }
        shell.stripSections.forEachIndexed { index, section ->
            add(PaletteEntry("section:${section.storageKey}", "Go to ${section.title}", PaletteKind.Command, PaletteAction.Shell(ShellCommand.Open(Route.Section(section))), shortcut = "Ctrl+${index + 1}"))
        }
        add(command("home", "Home", ShellCommand.Home))
        if (shell.canGoBack) add(command("back", "Back", ShellCommand.Back))
        add(command("sidebar", if (shell.preferences.sidebarVisible) "Hide sidebar" else "Show sidebar", ShellCommand.ToggleSidebar))
        add(PaletteEntry("apps", "Go to Apps", PaletteKind.Command, PaletteAction.Shell(ShellCommand.Open(Route.Section(AppSection.Apps)))))
        add(PaletteEntry("agents", "Go to Agents", PaletteKind.Command, PaletteAction.Shell(ShellCommand.Open(Route.Section(AppSection.Agents)))))
        add(command("settings", "Settings", ShellCommand.Open(Route.Settings)))
        add(command("diagnostics", "Diagnostics", ShellCommand.Open(Route.Diagnostics)))
        if (unlocked) {
            add(PaletteEntry("add-workspace", "Add a workspace…", PaletteKind.Command, PaletteAction.Shell(ShellCommand.Open(Route.AddWorkspace))))
            if (session.activeWorkspace != null) add(command("refresh", "Refresh data", ShellCommand.RefreshData))
            add(command("lock", "Lock", ShellCommand.Lock))
        }
        add(command("text-larger", "Increase text size", ShellCommand.TextLarger))
        add(command("text-smaller", "Decrease text size", ShellCommand.TextSmaller))
        add(command("text-reset", "Actual text size", ShellCommand.TextReset))
    }

    private fun command(id: String, title: String, command: ShellCommand) =
        PaletteEntry(id, title, PaletteKind.Command, PaletteAction.Shell(command), shortcut = shortcutFor(command))

    private fun shortcutFor(command: ShellCommand): String? =
        Keymap.shortcuts.firstOrNull { runCatching { it.command(0) }.getOrNull() == command }?.chords?.firstOrNull()?.label

    /**
     * Filters [entries] by [query]: every query character must appear in the
     * title in order (case-insensitive). Prefix and word-start matches rank
     * first; ties keep the listing order (tabs, channels, workspaces, commands).
     */
    fun filter(entries: List<PaletteEntry>, query: String): List<PaletteEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return entries.take(MAX_RESULTS)
        return entries.mapIndexedNotNull { index, entry -> score(entry.title.lowercase().removePrefix("#"), q)?.let { Triple(entry, it, index) } }
            .sortedWith(compareBy({ -it.second }, { it.third }))
            .map { it.first }
            .take(MAX_RESULTS)
    }

    private const val WORD_START_BONUS = 50

    /** Higher is better; null when [query] is not a subsequence of [title]. */
    internal fun score(title: String, query: String): Int? {
        val q = query.removePrefix("#")
        if (q.isEmpty()) return 0
        if (title.startsWith(q)) return 1000 - title.length
        val word = title.indexOf(" $q")
        if (word >= 0) return 800 - word
        val contained = title.indexOf(q)
        if (contained >= 0) return 600 - contained
        var at = 0
        var gaps = 0
        var start = -1
        for (c in q) {
            val found = title.indexOf(c, at)
            if (found < 0) return null
            if (start < 0) start = found
            gaps += found - at
            at = found + 1
        }
        // A scattered match that begins a word ("des" in "deploys") beats one starting mid-word ("hiDE Sidebar").
        val wordStart = start == 0 || title[start - 1] == ' '
        return 400 - gaps + if (wordStart) WORD_START_BONUS else 0
    }
}
