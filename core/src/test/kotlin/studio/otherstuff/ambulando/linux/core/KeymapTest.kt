package studio.otherstuff.ambulando.linux.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KeymapTest {
    @Test
    fun mapsLinuxShortcuts() {
        assertEquals(ShellCommand.GoToNumberedSection(3), Keymap.commandFor(KeyChord("3", ctrl = true)))
        assertEquals(ShellCommand.Back, Keymap.commandFor(KeyChord("[", ctrl = true)))
        assertEquals(ShellCommand.Back, Keymap.commandFor(KeyChord("Left", alt = true)))
        assertEquals(ShellCommand.Home, Keymap.commandFor(KeyChord("h", ctrl = true, shift = true)))
        assertEquals(ShellCommand.ToggleSidebar, Keymap.commandFor(KeyChord("S", ctrl = true, shift = true)))
        assertEquals(ShellCommand.Open(Route.Settings), Keymap.commandFor(KeyChord(",", ctrl = true)))
        assertEquals(ShellCommand.Open(Route.Diagnostics), Keymap.commandFor(KeyChord("d", ctrl = true, shift = true)))
        assertEquals(ShellCommand.TextLarger, Keymap.commandFor(KeyChord("=", ctrl = true)))
        assertEquals(ShellCommand.TextLarger, Keymap.commandFor(KeyChord("+", ctrl = true, shift = true)))
        assertEquals(ShellCommand.TextSmaller, Keymap.commandFor(KeyChord("-", ctrl = true)))
        assertEquals(ShellCommand.TextReset, Keymap.commandFor(KeyChord("0", ctrl = true)))
        assertEquals(ShellCommand.CycleFocus(true), Keymap.commandFor(KeyChord("F6")))
        assertEquals(ShellCommand.CycleFocus(false), Keymap.commandFor(KeyChord("F6", shift = true)))
        assertEquals(ShellCommand.CloseOverlays, Keymap.commandFor(KeyChord("Escape")))
        assertEquals(ShellCommand.RefreshData, Keymap.commandFor(KeyChord("r", ctrl = true)))
        assertEquals(ShellCommand.Lock, Keymap.commandFor(KeyChord("L", ctrl = true, shift = true)))
    }

    @Test
    fun ignoresOrdinaryTyping() {
        assertNull(Keymap.commandFor(KeyChord("3")))
        assertNull(Keymap.commandFor(KeyChord("s", ctrl = true)))
        assertNull(Keymap.commandFor(KeyChord("3", ctrl = true, alt = true)))
        assertNull(Keymap.commandFor(KeyChord("[")))
    }

    @Test
    fun labels() {
        assertEquals("Ctrl+Shift+H", KeyChord("h", ctrl = true, shift = true).label)
        assertEquals("Alt+Left", KeyChord("Left", alt = true).label)
    }
}
