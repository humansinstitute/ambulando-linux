package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import studio.otherstuff.ambulando.linux.core.KeyChord
import studio.otherstuff.ambulando.linux.core.Keymap
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.SidebarMode

private val keyNames: Map<Key, String> = buildMap {
    listOf(Key.Zero, Key.One, Key.Two, Key.Three, Key.Four, Key.Five, Key.Six, Key.Seven, Key.Eight, Key.Nine)
        .forEachIndexed { digit, key -> put(key, digit.toString()) }
    put(Key.H, "H")
    put(Key.S, "S")
    put(Key.D, "D")
    put(Key.L, "L")
    put(Key.R, "R")
    put(Key.K, "K")
    put(Key.T, "T")
    put(Key.W, "W")
    put(Key.Tab, "Tab")
    put(Key.PageUp, "PageUp")
    put(Key.PageDown, "PageDown")
    put(Key.Backslash, "\\")
    put(Key.LeftBracket, "[")
    put(Key.Comma, ",")
    put(Key.Equals, "=")
    put(Key.Plus, "+")
    put(Key.NumPadAdd, "+")
    put(Key.Minus, "-")
    put(Key.NumPadSubtract, "-")
    put(Key.DirectionLeft, "Left")
    put(Key.F6, "F6")
    put(Key.Escape, "Escape")
}

/** The toolkit-independent chord for a key press, or null for releases and unmapped keys. */
fun KeyEvent.toChord(): KeyChord? {
    if (type != KeyEventType.KeyDown) return null
    val name = keyNames[key] ?: return null
    return KeyChord(name, ctrl = isCtrlPressed, shift = isShiftPressed, alt = isAltPressed)
}

/** Focus targets for F6 cycling: navigation strip, sidebar, content and (when shown) the thread panel. */
class FocusRegions {
    val strip = FocusRequester()
    val sidebar = FocusRequester()
    val content = FocusRequester()
    val panel = FocusRequester()
    /** The composer of the conversation in front, where focus returns after the palette closes. */
    val composer = FocusRequester()
    /** Set by the layout: the thread panel is on screen (beside or over the conversation). */
    @Volatile var panelShown: Boolean = false
    private var index = -1

    fun cycle(forward: Boolean, sidebarShown: Boolean) {
        val regions = listOfNotNull(strip, sidebar.takeIf { sidebarShown }, content, panel.takeIf { panelShown })
        index = Math.floorMod(index + if (forward) 1 else -1, regions.size)
        runCatching { regions[index].requestFocus() }
    }
}

/** Handles window-level shortcuts. Returns true when the key was a shortcut. */
fun handleShellKey(event: KeyEvent, controller: AppController, focus: FocusRegions): Boolean {
    val command = event.toChord()?.let(Keymap::commandFor) ?: return false
    val state = controller.state.value
    if (command is ShellCommand.CycleFocus) {
        focus.cycle(command.forward, state.sidebarMode != SidebarMode.Hidden)
    } else if (command == ShellCommand.CloseOverlays && !state.compactSidebarOpen && state.palette == null) {
        // Leave Escape to the focused control when there is no overlay to close.
        return false
    } else {
        controller.dispatch(command)
    }
    return true
}
