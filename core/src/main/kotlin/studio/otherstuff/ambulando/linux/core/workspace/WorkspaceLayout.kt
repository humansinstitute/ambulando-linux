package studio.otherstuff.ambulando.linux.core.workspace

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * A conversation tab: a channel, or a thread of that channel. A channel tab
 * may also have a thread open in the panel beside it ([panelThreadId]).
 * IDs only: titles come from local navigation when the tab is shown.
 */
@Serializable
data class TabTarget(val channelId: String, val threadId: String? = null, val panelThreadId: String? = null) {
    /** The same conversation, whatever its panel shows. */
    fun sameConversation(channelId: String, threadId: String?): Boolean = this.channelId == channelId && this.threadId == threadId

    val key: TabKey get() = TabKey(channelId, threadId)
}

/** Identifies a tab by its conversation. Two tabs never show the same conversation. */
data class TabKey(val channelId: String, val threadId: String?)

/**
 * The conversation tabs of one workspace for one account, and which is in
 * front. Saved inside that workspace's own private partition (server, account,
 * application and workspace), so another account or workspace never reads it,
 * and it is read only while the session is unlocked.
 *
 * Every operation returns a new, valid layout. Tabs are unique by
 * conversation, there are at most [MAX_TABS], and [active] is always a valid
 * index (or 0 when there are no tabs).
 */
@Serializable
data class WorkspaceLayout(
    val schema: Int = CURRENT_SCHEMA,
    val tabs: List<TabTarget> = emptyList(),
    val active: Int = 0,
) {
    val activeTab: TabTarget? get() = tabs.getOrNull(active)

    fun indexOf(channelId: String, threadId: String?): Int = tabs.indexOfFirst { it.sameConversation(channelId, threadId) }

    /**
     * Opens a conversation where the person is: its existing tab comes to the
     * front, otherwise it replaces the conversation of the tab in front (the
     * first conversation creates the first tab).
     */
    fun focusOrReplace(channelId: String, threadId: String?): WorkspaceLayout {
        val existing = indexOf(channelId, threadId)
        if (existing >= 0) return copy(active = existing)
        if (tabs.isEmpty()) return copy(tabs = listOf(TabTarget(channelId, threadId)), active = 0)
        return copy(tabs = tabs.toMutableList().also { it[active] = TabTarget(channelId, threadId) })
    }

    /**
     * Opens a conversation in a new tab after the one in front. An existing
     * tab comes to the front instead. Null when [MAX_TABS] are already open:
     * the caller says so rather than closing one silently.
     */
    fun openInNewTab(channelId: String, threadId: String?): WorkspaceLayout? {
        val existing = indexOf(channelId, threadId)
        if (existing >= 0) return copy(active = existing)
        if (tabs.size >= MAX_TABS) return null
        val at = if (tabs.isEmpty()) 0 else active + 1
        return copy(tabs = tabs.toMutableList().also { it.add(at, TabTarget(channelId, threadId)) }, active = at)
    }

    fun select(index: Int): WorkspaceLayout = if (index in tabs.indices) copy(active = index) else this

    fun select(key: TabKey): WorkspaceLayout = select(indexOf(key.channelId, key.threadId))

    /** The next tab, wrapping round (Ctrl+Tab). */
    fun next(): WorkspaceLayout = if (tabs.size < 2) this else copy(active = (active + 1) % tabs.size)

    /** The previous tab, wrapping round (Ctrl+Shift+Tab). */
    fun previous(): WorkspaceLayout = if (tabs.size < 2) this else copy(active = Math.floorMod(active - 1, tabs.size))

    /**
     * Closes a tab. Closing the tab in front brings its right-hand neighbour
     * forward (the left one when it was last), as browsers and editors do.
     */
    fun close(index: Int): WorkspaceLayout {
        if (index !in tabs.indices) return this
        val remaining = tabs.toMutableList().also { it.removeAt(index) }
        val nextActive = when {
            remaining.isEmpty() -> 0
            index < active -> active - 1
            index == active -> index.coerceAtMost(remaining.lastIndex)
            else -> active
        }
        return copy(tabs = remaining, active = nextActive)
    }

    fun close(key: TabKey): WorkspaceLayout = close(indexOf(key.channelId, key.threadId))

    /** Moves the tab in front one place left (−1) or right (+1); it stays in front. */
    fun moveActive(delta: Int): WorkspaceLayout {
        val to = active + delta
        if (activeTab == null || to !in tabs.indices) return this
        val reordered = tabs.toMutableList().also { it.add(to, it.removeAt(active)) }
        return copy(tabs = reordered, active = to)
    }

    /** Sets (or clears) the thread in the panel beside the channel tab in front. Thread tabs have no panel. */
    fun withPanel(threadId: String?): WorkspaceLayout {
        val tab = activeTab ?: return this
        if (tab.threadId != null && threadId != null) return this
        return copy(tabs = tabs.toMutableList().also { it[active] = tab.copy(panelThreadId = threadId) })
    }

    /**
     * Keeps only well-formed tabs whose channel [knownChannel] still lists, at
     * most once each and at most [MAX_TABS]. A layout read from disk always
     * passes through here before it is used.
     */
    fun validated(knownChannel: (String) -> Boolean): WorkspaceLayout {
        val activeKey = activeTab?.key
        val kept = ArrayList<TabTarget>()
        for (tab in tabs) {
            if (kept.size >= MAX_TABS) break
            if (!isId(tab.channelId) || (tab.threadId != null && !isId(tab.threadId))) continue
            if (!knownChannel(tab.channelId)) continue
            if (kept.any { it.sameConversation(tab.channelId, tab.threadId) }) continue
            val panel = tab.panelThreadId?.takeIf { tab.threadId == null && isId(it) }
            kept += tab.copy(panelThreadId = panel)
        }
        val newActive = activeKey?.let { key -> kept.indexOfFirst { it.key == key } }?.takeIf { it >= 0 }
            ?: active.coerceIn(0, (kept.size - 1).coerceAtLeast(0))
        return WorkspaceLayout(CURRENT_SCHEMA, kept, if (kept.isEmpty()) 0 else newActive)
    }

    companion object {
        const val CURRENT_SCHEMA = 1
        const val MAX_TABS = 12
        /** A saved layout larger than this is not a layout this app wrote; it is ignored. */
        const val MAX_ENCODED_LENGTH = 16 * 1024
        private const val MAX_ID_LENGTH = 200

        private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

        fun encode(layout: WorkspaceLayout): String = json.encodeToString(serializer(), layout)

        /** Reads a saved layout. Anything unreadable, oversized or from an unknown schema gives null (start afresh). */
        fun decode(text: String?): WorkspaceLayout? {
            if (text.isNullOrBlank() || text.length > MAX_ENCODED_LENGTH) return null
            val decoded = runCatching { json.decodeFromString(serializer(), text) }.getOrNull() ?: return null
            return decoded.takeIf { it.schema == CURRENT_SCHEMA }
        }

        /** NStack record IDs are short printable tokens; anything else is not used as one. */
        internal fun isId(value: String): Boolean =
            value.isNotBlank() && value.length <= MAX_ID_LENGTH && value.none { it.isISOControl() || it.isWhitespace() }
    }
}
