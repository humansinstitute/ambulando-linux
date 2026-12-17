package studio.otherstuff.ambulando.linux.core

/**
 * Pane widths in density-independent pixels. The sidebar range follows the
 * Mac (`MacSidebarSizing`: 168 to 380, 228 at first). The thread panel and the
 * conversation beside it keep readable minimums; when both do not fit, the
 * panel covers the conversation instead of squeezing it.
 */
object PaneSizing {
    const val SIDEBAR_MIN = 168f
    const val SIDEBAR_DEFAULT = 228f
    const val SIDEBAR_MAX = 380f
    /** An inline sidebar never takes more than this share of the window. */
    const val SIDEBAR_MAX_SHARE = 0.4f

    const val PANEL_MIN = 300f
    const val PANEL_DEFAULT = 380f
    const val PANEL_MAX = 640f

    /** The narrowest conversation shown beside a panel. */
    const val CONVERSATION_MIN = 360f

    /** Keyboard resizing: arrow keys move a focused divider by this much, Shift+arrow by [KEY_STEP_LARGE]. */
    const val KEY_STEP = 16f
    const val KEY_STEP_LARGE = 64f

    fun clampSidebar(width: Float): Float = if (width.isFinite()) width.coerceIn(SIDEBAR_MIN, SIDEBAR_MAX) else SIDEBAR_DEFAULT
    fun clampPanel(width: Float): Float = if (width.isFinite()) width.coerceIn(PANEL_MIN, PANEL_MAX) else PANEL_DEFAULT
}

/** How the thread panel is shown. */
enum class PanelMode {
    /** No thread is open beside the conversation, or the person collapsed the panel. */
    Hidden,
    /** Beside the conversation, with a draggable divider. */
    Beside,
    /** Over the conversation, full width of the content area (narrow or tiled windows). */
    Overlay,
}

/** The widths the shell lays out for one window size. */
data class PanePlan(
    val sidebar: SidebarMode,
    /** Width of the sidebar when [sidebar] is inline or an overlay. */
    val sidebarWidth: Float,
    val panel: PanelMode,
    /** Width of the panel when [panel] is [PanelMode.Beside]. */
    val panelWidth: Float,
) {
    companion object {
        /**
         * Plans the panes for a window [windowWidth] wide. [panelOpen] is true
         * when a thread is open beside the conversation in front; the saved
         * widths are the person's last drag, kept within the ranges above and
         * within what the window can hold.
         */
        fun of(shell: ShellState, windowWidth: Float, panelOpen: Boolean): PanePlan {
            val prefs = shell.preferences
            val sidebarMode = shell.sidebarMode
            val sidebarWidth = when (sidebarMode) {
                SidebarMode.Inline -> PaneSizing.clampSidebar(prefs.sidebarWidth)
                    .coerceAtMost((windowWidth * PaneSizing.SIDEBAR_MAX_SHARE).coerceAtLeast(PaneSizing.SIDEBAR_MIN))
                SidebarMode.Overlay -> PaneSizing.clampSidebar(prefs.sidebarWidth).coerceAtMost(windowWidth)
                SidebarMode.Hidden -> 0f
            }
            val content = windowWidth - if (sidebarMode == SidebarMode.Inline) sidebarWidth + DIVIDER else 0f
            val panel = when {
                !panelOpen || prefs.panelCollapsed -> PanelMode.Hidden
                content >= PaneSizing.CONVERSATION_MIN + PaneSizing.PANEL_MIN + DIVIDER -> PanelMode.Beside
                else -> PanelMode.Overlay
            }
            val panelWidth = if (panel == PanelMode.Beside) {
                PaneSizing.clampPanel(prefs.panelWidth).coerceAtMost(content - PaneSizing.CONVERSATION_MIN - DIVIDER)
            } else 0f
            return PanePlan(sidebarMode, sidebarWidth, panel, panelWidth)
        }

        /** The divider between panes. */
        const val DIVIDER = 1f
    }
}
