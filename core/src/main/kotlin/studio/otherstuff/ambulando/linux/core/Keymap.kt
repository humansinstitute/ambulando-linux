package studio.otherstuff.ambulando.linux.core

/**
 * A key press, independent of any UI toolkit. [key] is a printable character
 * ("1", "[", ",") or a named key ("Left", "F6", "Escape").
 */
data class KeyChord(val key: String, val ctrl: Boolean = false, val shift: Boolean = false, val alt: Boolean = false) {
    val label: String get() = buildList {
        if (ctrl) add("Ctrl")
        if (alt) add("Alt")
        if (shift) add("Shift")
        add(if (key.length == 1) key.uppercase() else key)
    }.joinToString("+")
}

data class Shortcut(val chords: List<KeyChord>, val description: String, val command: (Int) -> ShellCommand)

/**
 * Keyboard shortcuts. The Mac's Command key maps to Ctrl, following Linux
 * convention; the letters follow the Mac menus where the Mac has the same
 * command. Only commands the Linux shell actually performs are bound.
 */
object Keymap {
    private val digits = (1..9).map { it.toString() }

    /** Shortcuts as shown in Settings › Keyboard shortcuts. */
    val shortcuts: List<Shortcut> = listOf(
        Shortcut(listOf(KeyChord("1", ctrl = true)), "Open numbered section (Ctrl+1 to Ctrl+9)") { ShellCommand.GoToNumberedSection(it) },
        Shortcut(listOf(KeyChord("H", ctrl = true, shift = true)), "Home") { ShellCommand.Home },
        Shortcut(listOf(KeyChord("[", ctrl = true), KeyChord("Left", alt = true)), "Back") { ShellCommand.Back },
        Shortcut(listOf(KeyChord("S", ctrl = true, shift = true)), "Show or hide sidebar") { ShellCommand.ToggleSidebar },
        Shortcut(listOf(KeyChord(",", ctrl = true)), "Settings") { ShellCommand.Open(Route.Settings) },
        Shortcut(listOf(KeyChord("D", ctrl = true, shift = true)), "Diagnostics") { ShellCommand.Open(Route.Diagnostics) },
        Shortcut(listOf(KeyChord("R", ctrl = true)), "Refresh data") { ShellCommand.RefreshData },
        Shortcut(listOf(KeyChord("L", ctrl = true, shift = true)), "Lock") { ShellCommand.Lock },
        Shortcut(listOf(KeyChord("=", ctrl = true), KeyChord("+", ctrl = true)), "Increase text size") { ShellCommand.TextLarger },
        Shortcut(listOf(KeyChord("-", ctrl = true)), "Decrease text size") { ShellCommand.TextSmaller },
        Shortcut(listOf(KeyChord("0", ctrl = true)), "Actual text size") { ShellCommand.TextReset },
        Shortcut(listOf(KeyChord("F6")), "Move focus to next area (strip, sidebar, content)") { ShellCommand.CycleFocus(forward = true) },
        Shortcut(listOf(KeyChord("F6", shift = true)), "Move focus to previous area") { ShellCommand.CycleFocus(forward = false) },
        Shortcut(listOf(KeyChord("Escape")), "Close the sidebar overlay") { ShellCommand.CloseOverlays },
    )

    /** The command for [chord], or null when the key is not a shortcut. */
    fun commandFor(chord: KeyChord): ShellCommand? {
        val normalized = chord.copy(key = chord.key.uppercaseIfLetter())
        if (normalized.ctrl && !normalized.alt && !normalized.shift && normalized.key in digits) {
            return ShellCommand.GoToNumberedSection(normalized.key.toInt())
        }
        // Shift is part of producing "+" on most layouts, so accept Ctrl+Shift+= and Ctrl+Shift++ too.
        if (normalized.ctrl && !normalized.alt && normalized.key in setOf("=", "+")) return ShellCommand.TextLarger
        for (shortcut in shortcuts) {
            if (shortcut.chords.any { it == normalized }) return shortcut.command(0)
        }
        return null
    }

    private fun String.uppercaseIfLetter() = if (length == 1 && this[0].isLetter()) uppercase() else this
}
