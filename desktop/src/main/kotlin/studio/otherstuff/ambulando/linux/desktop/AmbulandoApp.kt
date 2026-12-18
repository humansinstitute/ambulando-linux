package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material.icons.outlined.ViewSidebar
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.PanePlan
import studio.otherstuff.ambulando.linux.core.Route
import studio.otherstuff.ambulando.linux.core.ShellCommand
import studio.otherstuff.ambulando.linux.core.ShellState
import studio.otherstuff.ambulando.linux.core.SidebarMode
import studio.otherstuff.ambulando.linux.core.TextScale
import studio.otherstuff.ambulando.linux.core.WidthClass
import studio.otherstuff.ambulando.linux.core.session.IdentityView
import studio.otherstuff.ambulando.linux.core.session.SessionState

/**
 * The application window, laid out as the Mac app's `RootView` and `MacWorkspaceShell`: identity and connection
 * screens fill the window on their own (no navigation around them); an open account gets the sidebar beside a
 * two-line header (location bar, section tabs) and the section content. It renders local state only and never waits
 * on network, signing or cryptography.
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
                    account != null && identity is IdentityView.Locked -> LockedShell { UnlockScreen(identity, session, account, focus) }
                    account != null && identity is IdentityView.Unavailable -> LockedShell { IdentityUnavailableScreen(identity, session, account, focus) }
                    account != null && identity == IdentityView.Loading -> LockedShell { StartingScreen() }
                    // No identity yet, or one with no workspace open: the Mac's import and connect screens, alone in
                    // the window. Settings and Diagnostics stay reachable from a quiet footer (and Ctrl+, / Ctrl+Shift+D).
                    account != null && (identity == IdentityView.None || (identity is IdentityView.Unlocked && session.activeWorkspaceId == null)) ->
                        OnboardingShell(state, controller, focus) {
                            if (identity == IdentityView.None) ImportIdentityScreen(session, account, focus)
                            else AddWorkspaceScreen(session, account, focus, onboarding = true)
                        }
                    // Render with the measured width class immediately, so the first frame is already adaptive.
                    else -> Shell(state.copy(widthClass = widthClass), controller, focus, maxWidth)
                }
                // Over everything. Only an open shell or onboarding can show it: the lock screen replaces both.
                if (state.palette != null && (account == null || session.unlocked || identity == IdentityView.None)) {
                    CommandPaletteOverlay(state, session, controller, maxWidth)
                }
            }
        }
    }
}

/** The whole window for a locked or unreadable identity: no navigation strip, sidebar or workspace content. */
@Composable
private fun LockedShell(content: @Composable () -> Unit) {
    Box(
        Modifier.fillMaxSize().testTag("locked-shell").focusGroup().semantics { paneTitle = "Locked" }
            .verticalScroll(rememberScrollState()).padding(24.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(Modifier.widthIn(max = AmbMetrics.onboardingWidth).fillMaxWidth()) { content() }
    }
}

@Composable
private fun StartingScreen() {
    Column(Modifier.fillMaxWidth().padding(top = 96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        PassageMark(48.dp)
        Spacer(Modifier.height(12.dp))
        Text("Opening…", color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.callout, modifier = Modifier.testTag("starting"))
    }
}

/**
 * Identity and connection screens (Mac `onboardingWidth`): a 620 dp column centred in the window, with no navigation
 * around it. Settings and Diagnostics open in the same column, with a way back.
 */
@Composable
private fun OnboardingShell(state: ShellState, controller: AppController, focus: FocusRegions, content: @Composable () -> Unit) {
    val colors = LocalAmbColors.current
    Column(Modifier.fillMaxSize().testTag("onboarding-shell").focusGroup().semantics { paneTitle = "Content" }) {
        Box(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), contentAlignment = Alignment.TopCenter) {
            Column(Modifier.widthIn(max = AmbMetrics.onboardingWidth).fillMaxWidth().testTag("content")) {
                when (state.route) {
                    Route.Settings, Route.Diagnostics -> {
                        AmbButton(
                            "Back", { controller.dispatch(ShellCommand.Back) }, Modifier.testTag("onboarding-back"),
                            kind = AmbButtonKind.Ghost, icon = Icons.AutoMirrored.Outlined.ArrowBack,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (state.route == Route.Settings) SettingsScreen(state, controller, focus, standalone = true)
                        else DiagnosticsScreen(controller, focus)
                    }
                    else -> content()
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp).testTag("onboarding-footer"),
            horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FooterLink("Settings", "Settings (Ctrl+,)", "sidebar-settings") { controller.dispatch(ShellCommand.Open(Route.Settings)) }
            Text("·", color = colors.faint, fontSize = AmbType.callout)
            FooterLink("Diagnostics", "Diagnostics (Ctrl+Shift+D)", "onboarding-diagnostics") { controller.dispatch(ShellCommand.Open(Route.Diagnostics)) }
            Text("·", color = colors.faint, fontSize = AmbType.callout)
            Text("Build ${controller.build.build}", Modifier.padding(horizontal = 6.dp).testTag("sidebar-build"), color = colors.faint, fontSize = AmbType.callout)
        }
    }
}

@Composable
private fun FooterLink(text: String, description: String, tag: String, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    Text(
        text,
        Modifier.focusOutline(focused).hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }.testTag(tag).padding(horizontal = 6.dp, vertical = 4.dp),
        color = if (hovered) colors.foreground else colors.mutedForeground,
        fontSize = AmbType.callout,
    )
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
        // Mac `MacWorkspaceShell`: the sidebar runs the full window height; the header sits over the content only.
        Row(Modifier.fillMaxSize()) {
            if (plan.sidebar == SidebarMode.Inline) {
                Sidebar(state, controller, focus, Modifier.width(plan.sidebarWidth.dp).fillMaxHeight())
                ResizeHandle(plan.sidebarWidth, grow = 1, description = "Resize sidebar", tag = "sidebar-divider") {
                    controller.dispatch(ShellCommand.ResizeSidebar(it))
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                SectionBar(state, session, controller, focus)
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.deckDivider))
                Content(state, plan, controller, focus, Modifier.weight(1f).fillMaxWidth())
            }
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

/**
 * The Mac's two-line header (`MacSectionBar`): line 1 is the sidebar toggle, the workspace avatar that goes Home, the
 * location breadcrumb and trailing actions; line 2 is the underlined section tabs.
 */
@Composable
private fun SectionBar(state: ShellState, session: SessionState, controller: AppController, focus: FocusRegions) {
    val colors = LocalAmbColors.current
    val workspace = session.activeWorkspace?.takeIf { session.unlocked }
    Column(Modifier.fillMaxWidth().background(colors.deckPage).testTag("section-bar")) {
        Row(
            Modifier.fillMaxWidth().height(AmbMetrics.locationBarHeight).padding(horizontal = 14.dp).focusGroup()
                .semantics { paneTitle = "Navigation" }.testTag("location-bar"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AmbIconButton(
                Icons.Outlined.ViewSidebar,
                if (state.sidebarMode == SidebarMode.Hidden) "Show sidebar (Ctrl+Shift+S)" else "Hide sidebar (Ctrl+Shift+S)",
                { controller.dispatch(ShellCommand.ToggleSidebar) },
                Modifier.testTag("strip-sidebar").focusRequester(focus.strip),
                size = 30.dp, iconSize = 16.dp,
            )
            HomeAvatarButton(workspace?.label ?: "Ambulando", state.route == Route.Home) { controller.dispatch(ShellCommand.Home) }
            Breadcrumb(state, session, controller, Modifier.weight(1f))
            val status = when {
                session.sync.problem != null && workspace != null -> "Sync problem"
                session.sync.active && workspace != null -> "Updating…"
                else -> null
            }
            status?.let { Text(it, color = colors.mutedForeground, fontSize = AmbType.subheadline, maxLines = 1, modifier = Modifier.testTag("header-sync")) }
            if (controller.session != null) {
                AmbIconButton(
                    Icons.Outlined.Refresh, "Refresh data (Ctrl+R)", { controller.dispatch(ShellCommand.RefreshData) },
                    Modifier.testTag("header-refresh"), enabled = workspace != null, iconSize = 15.dp,
                )
            }
        }
        // Line 2: the section tabs, inset to line up past the sidebar toggle (Mac `leadingInset: 38`).
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(start = 30.dp, end = 8.dp)
                .testTag("strip").semantics { selectableGroup(); paneTitle = "Sections" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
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

/** Mac `MacHomeButton`: the workspace avatar; selected only at Home. */
@Composable
private fun HomeAvatarButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusControl)
    Box(
        Modifier.size(28.dp)
            .background(if (hovered) colors.hoverFill else Color.Transparent, shape)
            .focusOutline(focused)
            .hoverable(interaction)
            .selectable(selected = selected, interactionSource = interaction, indication = null, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = "Home (Ctrl+Shift+H)" }
            .testTag("strip-home"),
        contentAlignment = Alignment.Center,
    ) { WorkspaceAvatar(label, 22.dp) }
}

/** Mac `MacBreadcrumb`: muted parent, a faint "›", and the current place in semibold ink. */
@Composable
private fun Breadcrumb(state: ShellState, session: SessionState, controller: AppController, modifier: Modifier) {
    val colors = LocalAmbColors.current
    val workspace = session.activeWorkspace?.takeIf { session.unlocked }
    val chat = session.chat?.takeIf { session.unlocked && state.route == Route.Section(AppSection.Chat) }
    val (parent, current) = when {
        chat != null -> {
            val scope = session.navigation.groups.firstOrNull { g -> g.channels.any { it.id == chat.channelId } }
            val dm = scope?.directMessages == true
            (scope?.name ?: workspace?.label ?: "Workspace") to ((if (dm) "" else "# ") + chat.channelLabel)
        }
        state.route == Route.Home -> "Home" to workspace?.label
        else -> (workspace?.label ?: "Ambulando") to routeTitle(state.route)
    }
    Row(
        modifier.semantics(mergeDescendants = true) {}.testTag("header-location"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (state.route == Route.Home) {
            Text(parent, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1)
            current?.let {
                Text("›", color = colors.faint, fontSize = AmbType.subheadline)
                Text(it, color = colors.mutedForeground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text(parent, color = colors.mutedForeground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            current?.let {
                Text("›", color = colors.faint, fontSize = AmbType.subheadline)
                Text(it, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private fun routeTitle(route: Route): String = when (route) {
    Route.Home -> "Home"
    is Route.Section -> route.section.title
    Route.Settings -> "Settings"
    Route.Diagnostics -> "Diagnostics"
    Route.AddWorkspace -> "Add a workspace"
}

/**
 * The Mac sidebar (`SidebarContent` on the card surface): fixed shortcuts with a 24 dp icon column, then the
 * selected workspace's Unread & Active channels, its scopes (one open at a time, closed to start) and DMs, and the
 * workspace chooser at the foot.
 */
@Composable
private fun Sidebar(state: ShellState, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val colors = LocalAmbColors.current
    val session by controller.sessionState.collectAsState()
    Column(modifier.background(colors.card).testTag("sidebar").focusGroup().semantics { paneTitle = "Sidebar" }) {
        Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SidebarRow(
                "Home", state.route == Route.Home, { controller.dispatch(ShellCommand.Home) },
                icon = Icons.Outlined.Home, description = "Home (Ctrl+Shift+H)", focusRequester = focus.sidebar, modifier = Modifier.testTag("sidebar-home"),
            )
            SidebarRow(
                "Apps", state.route == Route.Section(AppSection.Apps), { controller.dispatch(ShellCommand.Open(Route.Section(AppSection.Apps))) },
                icon = Icons.Outlined.GridView, modifier = Modifier.testTag("sidebar-apps"),
            )
            SidebarRow(
                "Agents", state.route == Route.Section(AppSection.Agents), { controller.dispatch(ShellCommand.Open(Route.Section(AppSection.Agents))) },
                icon = Icons.Outlined.AutoAwesome, modifier = Modifier.testTag("sidebar-agents"),
            )
            HorizontalDivider(Modifier.padding(top = 4.dp), color = colors.border)
        }
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            WorkspaceNavigation(state, session, controller)
        }
        WorkspaceFooter(state, session, controller)
    }
}

@Composable
private fun WorkspaceNavigation(state: ShellState, session: SessionState, controller: AppController) {
    val colors = LocalAmbColors.current
    // Only an unlocked session lists a workspace (the session itself publishes none while locked).
    val active = session.activeWorkspace?.takeIf { session.unlocked }
    when {
        controller.session == null -> {
            SidebarHeading("Scopes")
            Text("Not available in this build", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = colors.mutedForeground, fontSize = AmbType.callout)
            return
        }
        !session.unlocked -> {
            Text("Sign in to connect", Modifier.padding(horizontal = 10.dp, vertical = 6.dp).testTag("sidebar-signed-out"), color = colors.mutedForeground, fontSize = AmbType.callout)
            return
        }
        active == null -> {
            Text("No workspace open", Modifier.padding(horizontal = 10.dp, vertical = 6.dp), color = colors.mutedForeground, fontSize = AmbType.callout)
            return
        }
    }
    val inChat = state.route == Route.Section(AppSection.Chat)
    val selectedChannel = session.chat?.channelId?.takeIf { inChat }
    val scopes = session.navigation.groups.filter { !it.directMessages }
    val dms = session.navigation.groups.filter { it.directMessages }.flatMap { it.channels }
    val unread = session.navigation.groups.flatMap { g -> g.channels.filter { it.unread }.map { g.directMessages to it } }
    if (!session.navigation.loaded) {
        Text("Loading channels…", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = colors.mutedForeground, fontSize = AmbType.callout)
    }
    if (unread.isNotEmpty()) {
        SidebarHeading("Unread & Active")
        unread.forEach { (dm, channel) ->
            ChannelRow(channel.label, dm, unread = true, selected = selectedChannel == channel.id, tag = "unread-${channel.id}") { controller.openChannel(channel.id) }
        }
    }
    SidebarHeading("Scopes", Modifier.padding(top = 4.dp))
    // One scope open at a time, closed to start; selecting a channel never opens one implicitly (Mac sidebar).
    var expanded by rememberSaveable(active.id) { mutableStateOf<String?>(null) }
    scopes.forEach { group ->
        val open = expanded == group.id
        SidebarRow(
            group.name, selected = false, onClick = { expanded = if (open) null else group.id },
            description = (if (open) "Collapse " else "Expand ") + "${group.name} channels",
            icon = if (open) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
            weight = FontWeight.ExtraBold,
            modifier = Modifier.padding(top = 4.dp).testTag("scope-${group.id}"),
        )
        if (open) {
            if (group.channels.isEmpty()) {
                Text("No channels visible", Modifier.padding(start = 34.dp, top = 4.dp, bottom = 4.dp), color = colors.mutedForeground, fontSize = AmbType.caption)
            }
            group.channels.forEach { channel ->
                ChannelRow(channel.label, dm = false, unread = channel.unread, selected = selectedChannel == channel.id, tag = "channel-${channel.id}") {
                    controller.openChannel(channel.id)
                }
            }
        }
    }
    if (scopes.isEmpty() && session.navigation.loaded) {
        Text("No scopes visible", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = colors.mutedForeground, fontSize = AmbType.caption)
    }
    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.border)
    SidebarHeading("DMs")
    var directory by rememberSaveable(active.id) { mutableStateOf(false) }
    SidebarRow(
        "Directory", selected = false, onClick = { directory = !directory },
        description = if (directory) "Collapse DM directory" else "Expand DM directory",
        icon = if (directory) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
        weight = FontWeight.Normal,
        modifier = Modifier.testTag("sidebar-dm-directory"),
    )
    if (directory) {
        if (dms.isEmpty()) Text("No direct messages available", Modifier.padding(10.dp), color = colors.mutedForeground, fontSize = AmbType.caption)
        dms.forEach { channel ->
            ChannelRow(channel.label, dm = true, unread = channel.unread, selected = selectedChannel == channel.id, tag = "channel-${channel.id}") {
                controller.openChannel(channel.id)
            }
        }
    }
}

/** Mac `ChannelRow`: indented 28 dp, a muted "#" (or people glyph for a DM), a bold label when open, an unread dot. */
@Composable
private fun ChannelRow(label: String, dm: Boolean, unread: Boolean, selected: Boolean, tag: String, onClick: () -> Unit) {
    SidebarRow(
        label, selected, onClick,
        leadingText = if (dm) "@" else "#",
        indent = 18.dp,
        unread = unread,
        description = (if (dm) "Conversation " else "Channel ") + label + if (unread) ", unread" else "",
        modifier = Modifier.testTag(tag),
    )
}

/**
 * Mac `WorkspaceFooter`: the workspace card at the foot of the sidebar. Its menu switches workspaces and holds the
 * account actions the Mac keeps in its menu bar: add a workspace, Settings, Diagnostics and Lock.
 */
@Composable
private fun WorkspaceFooter(state: ShellState, session: SessionState, controller: AppController) {
    val colors = LocalAmbColors.current
    val account = controller.session
    val active = session.activeWorkspace?.takeIf { session.unlocked }
    var menu by remember { mutableStateOf(false) }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    val shape = RoundedCornerShape(AmbMetrics.radiusControl)
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = colors.border, thickness = 0.5.dp)
        Box(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth()
                    .background(if (hovered) colors.selectedFill else colors.muted, shape)
                    .focusOutline(focused)
                    .hoverable(interaction)
                    .clickable(interactionSource = interaction, indication = null, role = Role.Button) { menu = true }
                    .semantics { contentDescription = "Workspace: ${active?.label ?: "none"}. Workspaces, Settings and Lock" }
                    .testTag("sidebar-workspace-menu")
                    .padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                WorkspaceAvatar(active?.label ?: "Ambulando", 32.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text("Workspace", color = colors.mutedForeground, fontSize = AmbType.caption)
                    Text(
                        active?.label ?: "Ambulando", color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag(if (active != null) "sidebar-workspace" else "sidebar-no-workspace"),
                    )
                }
                Icon(Icons.Outlined.UnfoldMore, null, Modifier.size(14.dp), tint = colors.mutedForeground)
            }
            DropdownMenu(
                expanded = menu, onDismissRequest = { menu = false },
                modifier = Modifier.widthIn(min = 236.dp).background(colors.raised).testTag("workspace-menu"),
                containerColor = colors.raised,
                shape = RoundedCornerShape(AmbMetrics.radiusPanel),
                border = androidx.compose.foundation.BorderStroke(1.dp, colors.borderStrong),
            ) {
                if (account != null && session.unlocked) {
                    session.workspaces.filter { !it.accessRemoved }.forEach { w ->
                        MenuRow(w.label, if (w.id == session.activeWorkspaceId) Icons.Outlined.Check else null, "menu-workspace-${w.workspaceId}") {
                            menu = false
                            if (w.id != session.activeWorkspaceId) account.openWorkspace(w.id)
                        }
                    }
                    MenuRow("Add a workspace…", Icons.Outlined.Add, "sidebar-add-workspace") {
                        menu = false; controller.dispatch(ShellCommand.Open(Route.AddWorkspace))
                    }
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.border)
                }
                MenuRow("Settings…", Icons.Outlined.Settings, "sidebar-settings", shortcut = "Ctrl+,") {
                    menu = false; controller.dispatch(ShellCommand.Open(Route.Settings))
                }
                MenuRow("Diagnostics", Icons.Outlined.MonitorHeart, "sidebar-diagnostics", shortcut = "Ctrl+Shift+D") {
                    menu = false; controller.dispatch(ShellCommand.Open(Route.Diagnostics))
                }
                if (account != null && session.unlocked) {
                    HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.border)
                    MenuRow("Lock", Icons.Outlined.Lock, "sidebar-lock", shortcut = "Ctrl+Shift+L") {
                        menu = false; controller.dispatch(ShellCommand.Lock)
                    }
                }
                HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.border)
                Text("Build ${controller.build.build}", Modifier.padding(horizontal = 14.dp, vertical = 4.dp).testTag("sidebar-build"), color = colors.faint, fontSize = AmbType.caption)
            }
        }
    }
}

/** A compact menu row (Mac menus): a 16 dp glyph column, the title, a faint shortcut; hover and focus fills. */
@Composable
private fun MenuRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, tag: String, shortcut: String? = null, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp)
            .heightIn(min = 30.dp)
            .background(if (hovered || focused) colors.selectedFill else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl))
            .hoverable(interaction)
            .clickable(interactionSource = interaction, indication = null, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = text + (shortcut?.let { " ($it)" } ?: "") }
            .testTag(tag)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(Modifier.size(16.dp), contentAlignment = Alignment.Center) {
            if (icon != null) Icon(icon, null, Modifier.size(15.dp), tint = colors.mutedForeground)
        }
        Text(text, Modifier.weight(1f), color = colors.foreground, fontSize = AmbType.body, maxLines = 1, overflow = TextOverflow.Ellipsis)
        shortcut?.let { Text(it, color = colors.faint, fontSize = AmbType.caption, maxLines = 1) }
    }
}

@Composable
private fun Content(state: ShellState, plan: PanePlan, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val session by controller.sessionState.collectAsState()
    val account = controller.session
    val colors = LocalAmbColors.current
    // Chat owns its own scrolling (tabs, message lists and composers), so it is not inside the scrolling column.
    if (account != null && session.unlocked && state.route == Route.Section(AppSection.Chat)) {
        Box(modifier.background(colors.background).testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
            ChatWorkspace(state, plan, session, account, controller, focus, Modifier.fillMaxSize())
        }
        return
    }
    // Settings is two panes (categories beside the chosen pane), as the Mac's settings window.
    if (state.route == Route.Settings) {
        Box(modifier.background(colors.background).testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
            SettingsScreen(state, controller, focus)
        }
        return
    }
    Box(modifier.background(colors.background).testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            when (val route = state.route) {
                Route.Home -> HomeScreen(controller, focus)
                is Route.Section -> SectionRoute(route.section, controller, session.unlocked, focus)
                Route.Settings -> Unit
                Route.Diagnostics -> PagedScreen { DiagnosticsScreen(controller, focus) }
                Route.AddWorkspace -> PagedScreen {
                    if (account != null) AddWorkspaceScreen(session, account, focus, onboarding = false) else HomeScreen(controller, focus)
                }
            }
        }
    }
}

/** Page padding and a readable maximum width for single-column screens. */
@Composable
internal fun PagedScreen(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 22.dp)) {
        Column(Modifier.widthIn(max = AmbMetrics.contentMaxWidth).fillMaxWidth()) { content() }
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
