package studio.otherstuff.ambulando.linux.desktop

import java.awt.Toolkit

/** The X11 WM_CLASS, matching `StartupWMClass` in the desktop entry and usable in Hyprland window rules. */
const val WINDOW_CLASS = "ambulando"

/**
 * Java's X11 toolkit derives the window class from the main class name. Setting
 * it here gives launchers and compositors a stable class. It needs
 * `--add-opens java.desktop/sun.awt.X11=ALL-UNNAMED` (set in the build) and does
 * nothing on other toolkits. Returns whether the class was set.
 */
fun applyX11WindowClass(name: String = WINDOW_CLASS): Boolean = runCatching {
    val toolkit = Toolkit.getDefaultToolkit()
    if (toolkit.javaClass.name != "sun.awt.X11.XToolkit") return false
    val field = toolkit.javaClass.getDeclaredField("awtAppClassName")
    field.isAccessible = true
    field.set(null, name)
    true
}.getOrDefault(false)
