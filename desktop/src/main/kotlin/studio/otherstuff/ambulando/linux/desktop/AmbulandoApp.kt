package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.SidebarMode
import studio.otherstuff.ambulando.linux.core.TextScale
import studio.otherstuff.ambulando.linux.core.WidthClass

/**
 * The application shell: navigation strip, sidebar and content. It renders
 * local state only and never waits on network, signing or cryptography.
 */
@Composable
fun AmbulandoApp(controller: AppController, focus: FocusRegions) {
    val state by controller.state.collectAsState()
    val reading by controller.systemColorScheme.collectAsState()
    AmbulandoTheme(dark = controller.isDark(state, reading)) {
        val density = LocalDensity.current
        val scaled = Density(density.density, density.fontScale * TextScale.factor(state.preferences.textScaleStep))
        CompositionLocalProvider(LocalDensity provides scaled) {
            BoxWithConstraints(Modifier.fillMaxSize().background(LocalAmbColors.current.background)) {
                val widthClass = WidthClass.of(maxWidth.value)
                LaunchedEffect(widthClass) { controller.dispatch(ShellCommand.WidthChanged(widthClass)) }
                // Render with the measured width class immediately, so the first frame is already adaptive.
                Shell(state.copy(widthClass = widthClass), controller, focus)
            }
        }
    }
}

@Composable
private fun Shell(state: ShellState, controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxSize()) {
        NavigationStrip(state, controller, focus)
        HorizontalDivider(color = colors.border)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.fillMaxSize()) {
                if (state.sidebarMode == SidebarMode.Inline) {
                    val width = if (state.widthClass == WidthClass.Expanded) AmbMetrics.sidebarWidthExpanded else AmbMetrics.sidebarWidthMedium
                    Sidebar(state, controller, focus, Modifier.width(width).fillMaxHeight())
                    VerticalDivider(color = colors.border)
                }
                Content(state, controller, focus, Modifier.weight(1f).fillMaxHeight())
            }
            if (state.sidebarMode == SidebarMode.Overlay) {
                Box(
                    Modifier.fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.32f))
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                            controller.dispatch(ShellCommand.CloseOverlays)
                        }
                        .semantics { contentDescription = "Close sidebar" },
                )
                Sidebar(state, controller, focus, Modifier.width(AmbMetrics.sidebarWidthMedium).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun NavigationStrip(state: ShellState, controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    Row(
        Modifier.fillMaxWidth()
            .background(colors.background)
            .testTag("strip")
            .focusGroup()
            .semantics { paneTitle = "Navigation" }
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        NavItem(
            label = "Sidebar",
            selected = false,
            onClick = { controller.dispatch(ShellCommand.ToggleSidebar) },
            description = if (state.sidebarMode == SidebarMode.Hidden) "Show sidebar (Ctrl+Shift+S)" else "Hide sidebar (Ctrl+Shift+S)",
            role = androidx.compose.ui.semantics.Role.Button,
            modifier = Modifier.testTag("strip-sidebar"),
            focusRequester = focus.strip,
        )
        NavItem(
            label = "Home",
            selected = state.route == Route.Home,
            onClick = { controller.dispatch(ShellCommand.Home) },
            description = "Home (Ctrl+Shift+H)",
            modifier = Modifier.testTag("strip-home"),
        )
        Row(Modifier.semantics { selectableGroup() }, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            state.stripSections.forEachIndexed { index, section ->
                NavItem(
                    label = section.title,
                    selected = state.route == Route.Section(section),
                    onClick = { controller.dispatch(ShellCommand.Open(Route.Section(section))) },
                    description = "${section.title} (Ctrl+${index + 1})",
                    modifier = Modifier.testTag("strip-${section.storageKey}"),
                )
            }
        }
    }
}

@Composable
private fun Sidebar(state: ShellState, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val colors = LocalAmbColors.current
    Column(
        modifier
            .background(colors.sidebar)
            .testTag("sidebar")
            .focusGroup()
            .semantics { paneTitle = "Sidebar" }
            .verticalScroll(rememberScrollState())
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        NavItem("Home", state.route == Route.Home, { controller.dispatch(ShellCommand.Home) }, fill = true, focusRequester = focus.sidebar, modifier = Modifier.testTag("sidebar-home"))
        Spacer(Modifier.height(14.dp))
        SectionLabel("Workspace", Modifier.padding(horizontal = 12.dp))
        Text(
            "No workspace connected",
            Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            color = colors.foreground,
            fontSize = 13.sp,
        )
        Text(
            "Connecting to NStack arrives in M1B.",
            Modifier.padding(horizontal = 12.dp),
            color = colors.mutedForeground,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(14.dp))
        NavItem("Apps", state.route == Route.Section(AppSection.Apps), { controller.dispatch(ShellCommand.Open(Route.Section(AppSection.Apps))) }, fill = true, modifier = Modifier.testTag("sidebar-apps"))
        NavItem("Settings", state.route == Route.Settings, { controller.dispatch(ShellCommand.Open(Route.Settings)) }, description = "Settings (Ctrl+,)", fill = true, modifier = Modifier.testTag("sidebar-settings"))
        NavItem("Diagnostics", state.route == Route.Diagnostics, { controller.dispatch(ShellCommand.Open(Route.Diagnostics)) }, description = "Diagnostics (Ctrl+Shift+D)", fill = true, modifier = Modifier.testTag("sidebar-diagnostics"))
        Spacer(Modifier.height(14.dp))
        Text(
            "Build ${controller.build.build}",
            Modifier.padding(horizontal = 12.dp).testTag("sidebar-build"),
            color = colors.faint,
            fontSize = 11.sp,
        )
    }
}

@Composable
private fun Content(state: ShellState, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    Box(modifier.testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
        ) {
            Column(Modifier.widthIn(max = AmbMetrics.contentMaxWidth).fillMaxWidth()) {
                when (val route = state.route) {
                    Route.Home -> HomeScreen(controller, focus)
                    is Route.Section -> SectionScreen(route.section, focus)
                    Route.Settings -> SettingsScreen(state, controller, focus)
                    Route.Diagnostics -> DiagnosticsScreen(controller, focus)
                }
            }
        }
    }
}
