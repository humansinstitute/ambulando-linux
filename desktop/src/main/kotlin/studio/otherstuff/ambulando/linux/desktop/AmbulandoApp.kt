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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import studio.otherstuff.ambulando.linux.core.PanePlan
import androidx.compose.ui.unit.Dp
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.SidebarMode
import studio.otherstuff.ambulando.linux.core.TextScale
import studio.otherstuff.ambulando.linux.core.WidthClass
import studio.otherstuff.ambulando.linux.core.session.IdentityView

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
                val session by controller.sessionState.collectAsState()
                val account = controller.session
                val identity = session.identity
                when {
                    // Mac RootView: an existing identity that is locked or unreadable gets a full-screen screen of its
                    // own, never the workspace shell. Nothing from a workspace is shown or reachable behind it.
                    account != null && identity is IdentityView.Locked -> LockedShell(focus) { UnlockScreen(session, account, focus) }
                    account != null && identity is IdentityView.Unavailable -> LockedShell(focus) { IdentityUnavailableScreen(identity, session, account, focus) }
                    // Render with the measured width class immediately, so the first frame is already adaptive.
                    else -> Shell(state.copy(widthClass = widthClass), controller, focus, maxWidth)
                }
            }
        }
    }
}

/** The whole window for a locked or unreadable identity: no navigation strip, sidebar or workspace content. */
@Composable
private fun LockedShell(focus: FocusRegions, content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().testTag("locked-shell").focusGroup().semantics { paneTitle = "Locked" }
            .verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 48.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = AmbMetrics.contentMaxWidth)) { content() }
    }
}

@Composable
private fun Shell(state: ShellState, controller: AppController, focus: FocusRegions, windowWidth: Dp) {
    val colors = LocalAmbColors.current
    val session by controller.sessionState.collectAsState()
    val chatInFront = state.route == Route.Section(AppSection.Chat) && controller.session != null && session.unlocked
    // Widths for this window: tiled halves keep the thread beside the conversation, narrower windows put it over.
    val plan = PanePlan.of(state, windowWidth.value, panelOpen = chatInFront && session.panel != null)
    if (!chatInFront) focus.panelShown = false
    // When the palette closes, keyboard focus returns to the conversation's composer (or the content heading).
    val paletteOpen = state.palette != null
    var paletteWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(paletteOpen) {
        if (paletteOpen) paletteWasOpen = true
        else if (paletteWasOpen) {
            paletteWasOpen = false
            if (runCatching { focus.composer.requestFocus() }.isFailure) runCatching { focus.content.requestFocus() }
        }
    }
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize()) {
        NavigationStrip(state, controller, focus)
        HorizontalDivider(color = colors.border)
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Row(Modifier.fillMaxSize()) {
                if (plan.sidebar == SidebarMode.Inline) {
                    Sidebar(state, controller, focus, Modifier.width(plan.sidebarWidth.dp).fillMaxHeight())
                    ResizeHandle(plan.sidebarWidth, grow = 1, description = "Resize sidebar", tag = "sidebar-divider") {
                        controller.dispatch(ShellCommand.ResizeSidebar(it))
                    }
                }
                Content(state, plan, controller, focus, Modifier.weight(1f).fillMaxHeight())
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
                Sidebar(state, controller, focus, Modifier.width(plan.sidebarWidth.dp).fillMaxHeight())
            }
        }
    }
    // Over everything, including the sidebar overlay. Only an open shell can show it: the lock screen replaces the shell.
    if (state.palette != null && (controller.session == null || session.unlocked || session.identity == IdentityView.None)) {
        CommandPaletteOverlay(state, session, controller, windowWidth)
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
        WorkspaceSidebar(state, controller)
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
private fun WorkspaceSidebar(state: ShellState, controller: AppController) {
    val colors = LocalAmbColors.current
    val session by controller.sessionState.collectAsState()
    SectionLabel("Workspace", Modifier.padding(horizontal = 12.dp))
    // Only an unlocked session lists a workspace (the session itself publishes none while locked).
    val active = session.activeWorkspace?.takeIf { session.unlocked }
    when {
        controller.session == null -> Text("Not available in this build", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = colors.mutedForeground, fontSize = 13.sp)
        !session.unlocked ->
            Text("Sign in to connect", Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag("sidebar-signed-out"), color = colors.mutedForeground, fontSize = 13.sp)
        active == null -> Text("No workspace open", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), color = colors.mutedForeground, fontSize = 13.sp)
        else -> Text(active.label, Modifier.padding(horizontal = 12.dp, vertical = 6.dp).testTag("sidebar-workspace"), color = colors.foreground, fontSize = 13.sp)
    }
    if (active != null) {
        session.navigation.groups.forEach { group ->
            Text(
                group.name,
                Modifier.padding(start = 12.dp, top = 8.dp, bottom = 2.dp),
                color = colors.mutedForeground, fontSize = 11.sp,
            )
            group.channels.forEach { channel ->
                val selected = state.route == Route.Section(AppSection.Chat) && session.chat?.channelId == channel.id
                NavItem(
                    label = (if (group.directMessages) "" else "# ") + channel.label + if (channel.unread) "  •" else "",
                    selected = selected,
                    onClick = { controller.openChannel(channel.id) },
                    description = "Channel ${channel.label}" + if (channel.unread) ", unread" else "",
                    fill = true,
                    modifier = Modifier.testTag("channel-${channel.id}"),
                )
            }
        }
        if (!session.navigation.loaded) Text("Loading channels…", Modifier.padding(horizontal = 12.dp), color = colors.mutedForeground, fontSize = 12.sp)
    }
    if (session.unlocked) {
        Spacer(Modifier.height(6.dp))
        NavItem(
            "Add a workspace…", state.route == Route.AddWorkspace, { controller.dispatch(ShellCommand.Open(Route.AddWorkspace)) },
            fill = true, modifier = Modifier.testTag("sidebar-add-workspace"),
        )
    }
}

@Composable
private fun Content(state: ShellState, plan: PanePlan, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val session by controller.sessionState.collectAsState()
    val account = controller.session
    // Chat owns its own scrolling (tabs, message lists and composers), so it is not inside the scrolling column.
    if (account != null && session.unlocked && state.route == Route.Section(AppSection.Chat)) {
        Box(modifier.testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
            ChatWorkspace(state, plan, session, account, controller, focus, Modifier.fillMaxSize())
        }
        return
    }
    Box(modifier.testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 28.dp, vertical = 24.dp),
        ) {
            Column(Modifier.widthIn(max = AmbMetrics.contentMaxWidth).fillMaxWidth()) {
                val identity = session.identity
                val gated = account != null && state.route !in setOf(Route.Settings, Route.Diagnostics)
                when {
                    gated && identity == IdentityView.None -> ImportIdentityScreen(session, account!!, focus)
                    gated && session.activeWorkspaceId == null && identity is IdentityView.Unlocked -> AddWorkspaceScreen(session, account!!, focus)
                    else -> when (val route = state.route) {
                        Route.Home -> HomeScreen(controller, focus)
                        is Route.Section -> SectionRoute(route.section, controller, session.unlocked, focus)
                        Route.Settings -> SettingsScreen(state, controller, focus)
                        Route.Diagnostics -> DiagnosticsScreen(controller, focus)
                        Route.AddWorkspace -> if (account != null) AddWorkspaceScreen(session, account, focus) else HomeScreen(controller, focus)
                    }
                }
            }
        }
    }
}

/** Sections with a Linux screen show it to an unlocked account; the others say when they arrive. */
@Composable
private fun SectionRoute(section: AppSection, controller: AppController, unlocked: Boolean, focus: FocusRegions) {
    val artefacts = controller.artefacts
    val agents = controller.agents
    when {
        section == AppSection.Artefacts && artefacts != null && unlocked -> ArtefactsScreen(artefacts, focus)
        section == AppSection.Agents && agents != null && unlocked -> AgentsScreen(agents, focus)
        else -> SectionScreen(section, focus)
    }
}
