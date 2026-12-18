package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.withKeyDown
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import studio.otherstuff.ambulando.linux.core.BuildInfo
import studio.otherstuff.ambulando.linux.core.Capability
import studio.otherstuff.ambulando.linux.core.CapabilityStatus
import studio.otherstuff.ambulando.linux.core.DiagnosticsReport
import studio.otherstuff.ambulando.linux.core.PlatformFacts
import studio.otherstuff.ambulando.linux.core.PreferencesLoad
import studio.otherstuff.ambulando.linux.core.PreferencesStore
import studio.otherstuff.ambulando.linux.core.TargetKind
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.ThemePreference
import studio.otherstuff.ambulando.linux.core.UiPreferences
import studio.otherstuff.ambulando.linux.integration.ColorSchemeReading
import studio.otherstuff.ambulando.linux.integration.SystemColorScheme
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
class ShellUiTest {
    private class MemoryStore : PreferencesStore {
        val saved = mutableListOf<UiPreferences>()
        override fun load() = PreferencesLoad(saved.lastOrNull() ?: UiPreferences())
        override fun save(preferences: UiPreferences) { saved += preferences }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val store = MemoryStore()
    private val build = BuildInfo("0.1.0", 42, "abc123", dirty = false)

    @AfterTest
    fun tearDown() = scope.cancel()

    private fun controller(preferences: UiPreferences = UiPreferences()) = AppController(
        initial = PreferencesLoad(preferences),
        store = store,
        scope = scope,
        io = Dispatchers.Unconfined,
        build = build,
        readColorScheme = { ColorSchemeReading(SystemColorScheme.Dark, "portal: prefer dark") },
        gatherDiagnostics = { inputs ->
            DiagnosticsReport.build(
                build = build,
                platform = PlatformFacts("Linux", "6.12", "amd64", "21", "test", "Arch Linux", TargetKind.Omarchy, "wayland (XWayland available)", "Hyprland", "Hyprland"),
                paths = listOf("Config" to "/home/tester/.config/ambulando"),
                capabilities = listOf(Capability("NStack connection", CapabilityStatus.NotImplemented, "secure chat sync arrives in M1B")),
                preferences = inputs.preferences,
                preferencesProblem = inputs.preferencesProblem,
                homeDirectory = "/home/tester",
            )
        },
    )

    /** Hosts the app like the window does: shortcuts are handled before the focused control sees them. */
    private fun ComposeUiTest.show(controller: AppController, widthDp: Int = 1200, heightDp: Int = 800) {
        val focus = FocusRegions()
        setContent {
            val root = remember { FocusRequester() }
            Box(
                Modifier.size(widthDp.dp, heightDp.dp)
                    .onPreviewKeyEvent { handleShellKey(it, controller, focus) }
                    .focusRequester(root)
                    .focusable(),
            ) { AmbulandoApp(controller, focus) }
            LaunchedEffect(Unit) { root.requestFocus() }
        }
        waitForIdle()
    }

    private fun ComposeUiTest.ctrl(key: Key, shift: Boolean = false) {
        onRoot().performKeyInput {
            withKeyDown(Key.CtrlLeft) {
                if (shift) withKeyDown(Key.ShiftLeft) { pressKey(key) } else pressKey(key)
            }
        }
        waitForIdle()
    }

    @Test
    fun startsAtHomeWithBuildNumberAndHonestConnectionState() = runComposeUiTest {
        show(controller())
        onNodeWithTag("screen-title").assertTextEquals("Ambulando for Linux")
        onNodeWithTag("strip-home").assertIsSelected()
        // The build is in the workspace menu at the foot of the sidebar (the Mac keeps it in About).
        onNodeWithTag("sidebar-workspace-menu").performClick()
        onNodeWithTag("sidebar-build").assertTextEquals("Build 42")
        onNodeWithTag("sidebar-workspace-menu").performClick()
        waitForIdle()
        // Without an account session (shell-only), Home and the sidebar say so plainly.
        onAllNodesWithText("Sign-in is not available in this build", substring = true).assertCountEquals(1)
        onAllNodesWithText("Not available in this build").assertCountEquals(1)
    }

    @Test
    fun numberedShortcutsOpenSectionsAndBackReturns() = runComposeUiTest {
        val controller = controller()
        show(controller)
        ctrl(Key.Two)
        onNodeWithTag("screen-title").assertTextEquals("Chat")
        onNodeWithTag("strip-chat").assertIsSelected()
        onNodeWithTag("strip-home").assertIsNotSelected()
        onNodeWithTag("section-status").assertTextEquals("Not available on Linux yet")
        ctrl(Key.Four)
        onNodeWithTag("screen-title").assertTextEquals("Artefacts")
        ctrl(Key.LeftBracket)
        onNodeWithTag("screen-title").assertTextEquals("Chat")
        ctrl(Key.H, shift = true)
        onNodeWithTag("screen-title").assertTextEquals("Ambulando for Linux")
        assertEquals("home", store.saved.last().lastRoute, "navigation is saved off the UI thread")
    }

    @Test
    fun pointerNavigationWorks() = runComposeUiTest {
        show(controller())
        onNodeWithTag("strip-tasks").performClick()
        onNodeWithTag("screen-title").assertTextEquals("Tasks")
        onNodeWithTag("sidebar-agents").performClick()
        onNodeWithTag("screen-title").assertTextEquals("Agents")
        onNodeWithTag("sidebar-workspace-menu").performClick()
        onNodeWithTag("sidebar-settings").performClick()
        // Settings opens on its first page, Profile, as the Mac's settings window does.
        onNodeWithTag("screen-title").assertTextEquals("Profile")
        onNodeWithTag("settings-pane-navigation").performClick()
        onNodeWithTag("screen-title").assertTextEquals("Navigation")
        onNodeWithText("Keyboard shortcuts").assertExists()
    }

    @Test
    fun sidebarIsInlineWhenWideAndAnOverlayWhenCompact() = runComposeUiTest {
        val controller = controller()
        show(controller, widthDp = 600)
        onNodeWithTag("sidebar").assertDoesNotExist()
        ctrl(Key.S, shift = true)
        onNodeWithTag("sidebar").assertExists()
        onRoot().performKeyInput { pressKey(Key.Escape) }
        waitForIdle()
        onNodeWithTag("sidebar").assertDoesNotExist()
        assertTrue(controller.state.value.preferences.sidebarVisible, "the compact overlay leaves the saved preference alone")
    }

    @Test
    fun wideSidebarToggleIsRemembered() = runComposeUiTest {
        val controller = controller()
        show(controller, widthDp = 1200)
        onNodeWithTag("sidebar").assertExists()
        ctrl(Key.S, shift = true)
        onNodeWithTag("sidebar").assertDoesNotExist()
        assertEquals(false, store.saved.last().sidebarVisible)
    }

    @Test
    fun f6MovesFocusBetweenAreas() = runComposeUiTest {
        show(controller())
        onRoot().performKeyInput { pressKey(Key.F6) }
        waitForIdle()
        onNodeWithTag("strip-sidebar").assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.F6) }
        waitForIdle()
        onNodeWithTag("sidebar-home").assertIsFocused()
        onRoot().performKeyInput { pressKey(Key.F6) }
        waitForIdle()
        onNodeWithTag("screen-title").assertIsFocused()
    }

    @Test
    fun settingsChangeThemeTextSizeAndSections() = runComposeUiTest {
        val controller = controller()
        show(controller)
        ctrl(Key.Comma)
        onNodeWithTag("screen-title").assertTextEquals("Profile")
        onNodeWithTag("settings-pane-appearance").performClick()
        onNodeWithTag("screen-title").assertTextEquals("Appearance")
        onNodeWithTag("system-scheme").assertTextEquals("System is currently Dark.")
        onNodeWithTag("theme-light").performClick()
        assertEquals(ThemePreference.Light, controller.state.value.preferences.theme)
        ctrl(Key.Equals)
        onNodeWithTag("text-scale").assertTextEquals("110%")
        ctrl(Key.Zero)
        onNodeWithTag("text-scale").assertTextEquals("100%")
        onNodeWithTag("settings-pane-navigation").performClick()
        assertTrue(!controller.state.value.preferences.sections.isVisible(AppSection.Context))
        onNodeWithTag("show-context").performClick()
        assertTrue(controller.state.value.preferences.sections.isVisible(AppSection.Context))
        // Close the Settings window (it is modal); the tab is in the strip behind it.
        onNodeWithTag("window-close").performClick()
        waitForIdle()
        onNodeWithTag("strip-context").assertExists()
        // Agents is a sidebar row on the Mac, never a tab.
        onNodeWithTag("strip-agents").assertDoesNotExist()
        ctrl(Key.Six)
        onNodeWithTag("screen-title").assertTextEquals("Context")
    }

    @Test
    fun diagnosticsShowBuildAndRedactHome() = runComposeUiTest {
        show(controller())
        ctrl(Key.D, shift = true)
        onNodeWithTag("screen-title").assertTextEquals("Diagnostics")
        onNodeWithText("0.1.0 (build 42)").assertExists()
        onNodeWithText("Omarchy (first supported target)").assertExists()
        onNodeWithText("~/.config/ambulando").assertExists()
        onNodeWithText("not implemented: secure chat sync arrives in M1B").assertExists()
    }

    @Test
    fun restoresTheSavedSection() = runComposeUiTest {
        show(controller(UiPreferences(lastRoute = "section:files")))
        onNodeWithTag("screen-title").assertTextEquals("Files")
        onNodeWithTag("strip-files").assertIsSelected()
    }
}
