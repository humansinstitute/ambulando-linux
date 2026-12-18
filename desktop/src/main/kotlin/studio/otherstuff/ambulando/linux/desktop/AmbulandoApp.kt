package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.LocalScrollbarStyle
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.VerticalScrollbar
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selectableGroup
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.AppSection
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.Repeat
import androidx.compose.material.icons.outlined.AdminPanelSettings
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.automirrored.outlined.LibraryBooks
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Close
import androidx.compose.ui.graphics.vector.ImageVector
import studio.otherstuff.ambulando.linux.core.Destination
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
        CompositionLocalProvider(LocalDensity provides scaled, LocalFocusVisible provides focus.keyboardModality) {
            BoxWithConstraints(
                Modifier.fillMaxSize().background(LocalAmbColors.current.background)
                    // A pointer press hides focus outlines until the keyboard moves focus again (Mac behaviour).
                    .pointerInput(focus) {
                        awaitPointerEventScope {
                            while (true) {
                                if (awaitPointerEvent(PointerEventPass.Initial).type == PointerEventType.Press) focus.keyboardModality = false
                            }
                        }
                    }
                    .onPreviewKeyEvent { focus.noteKey(it); false },
            ) {
                val widthClass = WidthClass.of(maxWidth.value)
                LaunchedEffect(widthClass) { controller.dispatch(ShellCommand.WidthChanged(widthClass)) }
                val session by controller.sessionState.collectAsState()
                val account = controller.session
                val identity = session.identity
                when {
                    // Mac RootView: an existing identity that is locked or unreadable gets a full-screen screen of its
                    // own, never the workspace shell. Nothing from a workspace is shown or reachable behind it.
                    account != null && identity is IdentityView.Locked -> {
                        LockedShell { UnlockScreen(identity, session, account, focus, sheetOpen = state.route == Route.Settings) }
                        // Settings asked for while locked (Ctrl+,): the Mac's unlock sheet; Settings opens once unlocked.
                        if (state.route == Route.Settings) UnlockSheet(identity, session, account) { controller.dispatch(ShellCommand.Back) }
                    }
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
    // Centred in the window, as the Mac `LockScreen`; it still scrolls when the window is too short.
    BoxWithConstraints(Modifier.fillMaxSize().testTag("locked-shell").focusGroup().semantics { paneTitle = "Locked" }) {
        val minHeight = maxHeight
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).heightIn(min = minHeight).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Column(Modifier.widthIn(max = AmbMetrics.onboardingWidth).fillMaxWidth()) { content() }
        }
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
            Text("·", color = colors.faint, fontSize = AmbType.caption)
            FooterLink("Diagnostics", "Diagnostics (Ctrl+Shift+D)", "onboarding-diagnostics") { controller.dispatch(ShellCommand.Open(Route.Diagnostics)) }
            Text("·", color = colors.faint, fontSize = AmbType.caption)
            Text("Build ${controller.build.build}", Modifier.padding(horizontal = 6.dp).testTag("sidebar-build"), color = colors.faint, fontSize = AmbType.caption)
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
        color = if (hovered) colors.mutedForeground else colors.faint,
        fontSize = AmbType.caption,
    )
}

@Composable
private fun Shell(state: ShellState, controller: AppController, focus: FocusRegions, windowWidth: Dp) {
    val colors = LocalAmbColors.current
    val session by controller.sessionState.collectAsState()
    val chatAtRoot by controller.chatAtRoot.collectAsState()
    val newThread by controller.newThread.collectAsState()
    // Sidebar widths for this window. A thread never sits beside the conversation: it opens as the Mac's modal.
    val plan = PanePlan.of(state, windowWidth.value, panelOpen = false)
    val threadModal = controller.session != null && controller.threadModalShown(session)
    focus.panelShown = threadModal
    // Settings and Diagnostics open over the place they were opened from (the Mac's separate Settings window).
    val modalRoute = state.route.takeIf { it == Route.Settings || it == Route.Diagnostics }
    val shown = if (modalRoute == null) state.route else state.backStack.lastOrNull { it != Route.Settings && it != Route.Diagnostics } ?: Route.Home
    val modalOpen = threadModal || newThread || modalRoute != null
    // When the palette or a modal closes, keyboard focus returns to the conversation's composer (or the content heading).
    val overlayOpen = state.palette != null || modalOpen
    var overlayWasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(overlayOpen) {
        if (overlayOpen) overlayWasOpen = true
        else if (overlayWasOpen) {
            overlayWasOpen = false
            // The place behind may be recomposed by the same change (New thread shows its channel): wait a frame.
            withFrameNanos { }
            if (!focus.composer.tryFocus()) focus.content.tryFocus()
        }
    }
    // Behind the Settings and Diagnostics windows the page keeps its own focus targets, so F6 and the window's
    // heading reach the window, not the page underneath.
    val behind = remember { FocusRegions() }
    val pageFocus = if (modalRoute != null) behind else focus
    val chatChannel = shown == Route.Section(AppSection.Chat) && !chatAtRoot && session.chat != null
    Box(Modifier.fillMaxSize()) {
        // Mac `MacWorkspaceShell`: the sidebar runs the full window height; the header sits over the content only.
        // Under a modal the window is inert for assistive technology (Mac `.isModal`): only the modal is announced.
        Row(Modifier.fillMaxSize().then(if (modalOpen) Modifier.clearAndSetSemantics { } else Modifier)) {
            if (plan.sidebar == SidebarMode.Inline) {
                Sidebar(state, shown, chatChannel, controller, focus, Modifier.width(plan.sidebarWidth.dp).fillMaxHeight())
                ResizeHandle(plan.sidebarWidth, grow = 1, description = "Resize sidebar", tag = "sidebar-divider") {
                    controller.dispatch(ShellCommand.ResizeSidebar(it))
                }
            }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                SectionBar(state, shown, chatChannel, session, controller, focus)
                Box(Modifier.fillMaxWidth().height(1.dp).background(colors.deckDivider))
                Content(state, shown, chatChannel, controller, pageFocus, Modifier.weight(1f).fillMaxWidth())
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
            Sidebar(state, shown, chatChannel, controller, focus, Modifier.width(plan.sidebarWidth.dp).fillMaxHeight())
        }
        val account = controller.session
        if (account != null && session.unlocked) {
            if (threadModal) session.panel?.let { ThreadModal(it, session, account, controller, focus) }
            if (newThread) NewThreadModal(session, account, controller, focus)
        }
        val windowClose = remember { FocusRequester() }
        when (modalRoute) {
            Route.Settings -> ModalCard(false, { controller.dispatch(ShellCommand.Back) }, "settings-window", "Settings", first = windowClose, maxWidth = 980.dp, maxHeight = 742.dp) {
                SettingsWindowHeader("Settings", windowClose) { controller.dispatch(ShellCommand.Back) }
                Box(Modifier.weight(1f).fillMaxWidth().testTag("content").semantics { paneTitle = "Settings" }) { SettingsScreen(state, controller, focus) }
            }
            Route.Diagnostics -> ModalCard(false, { controller.dispatch(ShellCommand.Back) }, "diagnostics-window", "Diagnostics", first = windowClose, maxWidth = 980.dp, maxHeight = 690.dp) {
                SettingsWindowHeader("Diagnostics", windowClose) { controller.dispatch(ShellCommand.Back) }
                Column(Modifier.weight(1f).fillMaxWidth().testTag("content").verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 18.dp)) {
                    DiagnosticsScreen(controller, focus)
                }
            }
            else -> Unit
        }
    }
}

/** The title row of the Settings and Diagnostics windows (shown over the app): the title and a close button. */
@Composable
private fun SettingsWindowHeader(title: String, closeFocus: FocusRequester, onClose: () -> Unit) {
    val colors = LocalAmbColors.current
    Row(
        Modifier.fillMaxWidth().height(44.dp).padding(start = 16.dp, end = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), color = colors.foreground, fontSize = AmbType.headline, fontWeight = FontWeight.SemiBold)
        AmbIconButton(Icons.Outlined.Close, "Close $title (Escape)", onClose, Modifier.focusRequester(closeFocus).testTag("window-close"), size = 32.dp, iconSize = 15.dp, tint = colors.foreground)
    }
    HorizontalDivider(color = colors.border)
}

/**
 * The Mac's two-line header (`MacSectionBar`): line 1 is the sidebar toggle, the workspace avatar that goes Home, the
 * location breadcrumb and trailing actions; line 2 is the underlined section tabs.
 */
@Composable
private fun SectionBar(state: ShellState, shown: Route, chatChannel: Boolean, session: SessionState, controller: AppController, focus: FocusRegions) {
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
            HomeAvatarButton(workspace?.label ?: "Ambulando", shown == Route.Home) { controller.dispatch(ShellCommand.Home) }
            Breadcrumb(chatChannel, session, controller, Modifier.weight(1f))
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
                // The Deck is the workspace Home: its tab is underlined there (Mac unified Deck).
                val selected = shown == Route.Section(section) || (section == AppSection.Deck && shown == Route.Home)
                NavItem(
                    label = section.title,
                    selected = selected,
                    onClick = { controller.selectSection(section) },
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

/**
 * Mac `MacBreadcrumb`: where you are, not which tab is chosen. In a channel: its scope (muted) › `# channel` in
 * semibold ink. Elsewhere: "Home" in semibold ink › the workspace (muted).
 */
@Composable
private fun Breadcrumb(chatChannel: Boolean, session: SessionState, controller: AppController, modifier: Modifier) {
    val colors = LocalAmbColors.current
    val workspace = session.activeWorkspace?.takeIf { session.unlocked }
    val chat = session.chat?.takeIf { session.unlocked && chatChannel }
    Row(
        modifier.semantics(mergeDescendants = true) {}.testTag("header-location"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (chat != null) {
            val scope = session.navigation.groups.firstOrNull { g -> g.channels.any { it.id == chat.channelId } }
            val dm = scope?.directMessages == true
            Text(scope?.name ?: workspace?.label ?: "Workspace", color = colors.mutedForeground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("›", color = colors.faint, fontSize = AmbType.subheadline)
            Text((if (dm) "" else "# ") + chat.channelLabel, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            chat.threadId?.let {
                Text("›", color = colors.faint, fontSize = AmbType.subheadline)
                Text(chat.threadTitle?.takeIf { t -> t.isNotBlank() } ?: "Thread", color = colors.foreground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        } else {
            Text("Home", color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1)
            workspace?.label?.let {
                Text("›", color = colors.faint, fontSize = AmbType.subheadline)
                Text(it, color = colors.mutedForeground, fontSize = AmbType.subheadline, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** The Mac's outline symbols for the sidebar destinations. */
internal fun Destination.icon(): ImageVector = when (this) {
    Destination.Inbox -> Icons.Outlined.Inbox
    Destination.Goals -> Icons.Outlined.TrackChanges
    Destination.Routines -> Icons.Outlined.Repeat
    Destination.ChiefOfStaff -> Icons.Outlined.AdminPanelSettings
    Destination.NoteToSelf -> Icons.Outlined.EditNote
    Destination.Topics -> Icons.AutoMirrored.Outlined.LibraryBooks
    Destination.ManageScopes -> Icons.Outlined.Tune
}

/**
 * The Mac sidebar (`SidebarContent` on the card surface): Home, Inbox, Goals, Routines, Apps and Agents; the Solo
 * group; Unread & Active; the workspace's scopes (one open at a time, closed to start) and Manage scopes; DMs; and the
 * workspace chooser at the foot.
 */
@Composable
private fun Sidebar(state: ShellState, shown: Route, chatChannel: Boolean, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val colors = LocalAmbColors.current
    val session by controller.sessionState.collectAsState()
    Column(modifier.background(colors.card).testTag("sidebar").focusGroup().semantics { paneTitle = "Sidebar" }) {
      // When expanded scopes or larger text overflow the sidebar, a thin scroll indicator shows there is more below
      // (the Mac's overlay scroller); rows are never cut off without one.
      val sidebarScroll = rememberScrollState()
      Box(Modifier.weight(1f).fillMaxWidth()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(sidebarScroll).padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            SidebarRow(
                "Home", shown == Route.Home, { controller.dispatch(ShellCommand.Home) },
                icon = Icons.Outlined.Home, description = "Home (Ctrl+Shift+H)", focusRequester = focus.sidebar, modifier = Modifier.testTag("sidebar-home"),
            )
            listOf(Destination.Inbox, Destination.Goals, Destination.Routines).forEach { DestinationRow(it, shown, controller) }
            SidebarRow(
                "Apps", shown == Route.Section(AppSection.Apps), { controller.dispatch(ShellCommand.Open(Route.Section(AppSection.Apps))) },
                icon = Icons.Outlined.GridView, modifier = Modifier.testTag("sidebar-apps"),
            )
            SidebarRow(
                "Agents", shown == Route.Section(AppSection.Agents), { controller.dispatch(ShellCommand.Open(Route.Section(AppSection.Agents))) },
                icon = Icons.Outlined.AutoAwesome, modifier = Modifier.testTag("sidebar-agents"),
            )
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.border)
            SidebarHeading("Solo")
            Destination.entries.filter { it.solo }.forEach { DestinationRow(it, shown, controller) }
            HorizontalDivider(Modifier.padding(vertical = 4.dp), color = colors.border)
            WorkspaceNavigation(shown, chatChannel, session, controller)
        }
        if (sidebarScroll.maxValue > 0) {
            VerticalScrollbar(
                rememberScrollbarAdapter(sidebarScroll),
                Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 4.dp, horizontal = 2.dp).testTag("sidebar-scrollbar"),
                style = LocalScrollbarStyle.current.copy(
                    thickness = 6.dp, shape = RoundedCornerShape(3.dp),
                    unhoverColor = colors.borderStrong.copy(alpha = 0.7f), hoverColor = colors.mutedForeground.copy(alpha = 0.6f),
                ),
            )
        }
      }
        WorkspaceFooter(state, session, controller)
    }
}

@Composable
private fun DestinationRow(destination: Destination, shown: Route, controller: AppController, large: Boolean = false) {
    SidebarRow(
        destination.title, shown == Route.Place(destination), { controller.dispatch(ShellCommand.Open(Route.Place(destination))) },
        icon = destination.icon(), modifier = Modifier.testTag("sidebar-${destination.storageKey}"),
        weight = if (large) FontWeight.Normal else null, large = large,
    )
}

@Composable
private fun WorkspaceNavigation(shown: Route, chatChannel: Boolean, session: SessionState, controller: AppController) {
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
    val selectedChannel = session.chat?.channelId?.takeIf { chatChannel }
    val scopes = session.navigation.groups.filter { !it.directMessages }
    val dms = session.navigation.groups.filter { it.directMessages }.flatMap { it.channels }
    val unread = session.navigation.groups.flatMap { g -> g.channels.filter { it.unread }.map { g.directMessages to it } }
    if (!session.navigation.loaded) {
        Text("Loading channels…", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = colors.mutedForeground, fontSize = AmbType.callout)
    }
    // One scope open at a time, closed to start; selecting a channel never opens one implicitly (Mac sidebar).
    var expanded by rememberSaveable(active.id) { mutableStateOf<String?>(null) }
    var directory by rememberSaveable(active.id) { mutableStateOf(false) }
    // The open channel is marked once: in its scope (or the DM directory) when that is expanded, otherwise under
    // Unread & Active, so the sidebar never shows two selected rows.
    val shownBelow = selectedChannel != null && (
        scopes.any { it.id == expanded && it.channels.any { c -> c.id == selectedChannel } } ||
            (directory && dms.any { it.id == selectedChannel })
        )
    if (unread.isNotEmpty()) {
        SidebarHeading("Unread & Active")
        unread.forEach { (dm, channel) ->
            ChannelRow(channel.label, dm, unread = true, selected = selectedChannel == channel.id && !shownBelow, tag = "unread-${channel.id}") { controller.openChannel(channel.id) }
        }
    }
    SidebarHeading("Scopes", Modifier.padding(top = 4.dp))
    scopes.forEach { group ->
        val open = expanded == group.id
        // Mac scope heading: footnote, heavy, muted; then its "Create channel" plus.
        Row(verticalAlignment = Alignment.CenterVertically) {
            SidebarRow(
                group.name, selected = false, onClick = { expanded = if (open) null else group.id },
                description = (if (open) "Collapse " else "Expand ") + "${group.name} channels",
                icon = if (open) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
                weight = FontWeight.ExtraBold, smallIcon = true,
                labelSize = AmbType.footnote, labelColor = colors.mutedForeground,
                modifier = Modifier.weight(1f).testTag("scope-${group.id}"),
            )
            UnavailableIconButton(
                Icons.Outlined.Add, "Create channel in ${group.name}", NotOnLinux.NEW_CHANNEL, "scope-add-${group.id}",
                width = 30.dp, height = 32.dp, iconSize = 14.dp,
            )
        }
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
    DestinationRow(Destination.ManageScopes, shown, controller, large = true)
    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = colors.border)
    SidebarHeading("DMs")
    SidebarRow(
        "Directory", selected = false, onClick = { directory = !directory },
        description = if (directory) "Collapse DM directory" else "Expand DM directory",
        icon = if (directory) Icons.Outlined.ExpandMore else Icons.Outlined.ChevronRight,
        weight = FontWeight.Normal, large = true, smallIcon = true,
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
                    .background(if (hovered || menu) colors.selectedFill else colors.muted, shape)
                    // The menu itself shows where focus is; the card draws no ring while it is open.
                    .focusOutline(focused && !menu)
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

/** A compact menu row (Mac menus): a 16 dp glyph column, the title, a faint shortcut; hover and keyboard-focus fills. */
@Composable
internal fun MenuRow(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, tag: String, shortcut: String? = null, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 6.dp)
            .heightIn(min = 30.dp)
            .background(if (hovered || (focused && LocalFocusVisible.current)) colors.selectedFill else Color.Transparent, RoundedCornerShape(AmbMetrics.radiusControl))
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
private fun Content(state: ShellState, shown: Route, chatChannel: Boolean, controller: AppController, focus: FocusRegions, modifier: Modifier) {
    val session by controller.sessionState.collectAsState()
    val account = controller.session
    val colors = LocalAmbColors.current
    val open = account != null && session.unlocked && session.activeWorkspace != null
    // Chat owns its own scrolling (inbox, message list, composer), so it is not inside the scrolling column.
    if (open && shown == Route.Section(AppSection.Chat)) {
        // Mac: the Chat inbox and channel sit on the plain background, not the Deck page.
        Box(modifier.background(colors.background).testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
            if (chatChannel) ChatWorkspace(state, session, account, controller, focus, Modifier.fillMaxSize())
            else ConversationInbox(session, account, controller, focus, Modifier.fillMaxSize())
        }
        return
    }
    // The Deck and the Agents and Artefacts pages own their layout and scrolling.
    if (open && (shown == Route.Home || shown == Route.Section(AppSection.Deck))) {
        Box(modifier.background(colors.deckPage).testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
            DeckScreen(session, account, controller, focus)
        }
        return
    }
    // The Mac list pages (Tasks, Artefacts, Files), the Agents split and the place pages own their layout and scrolling.
    val page: (@Composable () -> Unit)? = if (!open) null else when (shown) {
        Route.Section(AppSection.Tasks) -> controller.work?.let { work -> { TasksPage(work, focus) } }
        Route.Section(AppSection.Artefacts) -> controller.work?.let { work -> { ArtefactsPage(work, controller.artefacts, focus) } }
        Route.Section(AppSection.Files) -> controller.work?.let { work -> { FilesPage(work, focus) } }
        Route.Section(AppSection.Agents) -> controller.agents?.let { agents -> { AgentsScreen(agents, focus) } }
        Route.Section(AppSection.Apps) -> { { AppsPage(focus) } }
        Route.Place(Destination.Inbox) -> { { InboxPage(focus) } }
        Route.Place(Destination.Goals) -> { { GoalsPage(focus) } }
        Route.Place(Destination.Routines) -> { { RoutinesPage(focus) } }
        else -> null
    }
    if (page != null) {
        Box(modifier.background(colors.background).testTag("content").focusGroup().semantics { paneTitle = "Content" }) { page() }
        return
    }
    Box(modifier.background(colors.deckPage).testTag("content").focusGroup().semantics { paneTitle = "Content" }) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
            when (shown) {
                Route.Home -> NoWorkspaceScreen(controller, focus)
                is Route.Section -> SectionRoute(shown.section, controller, session.unlocked, focus)
                is Route.Place -> PlaceScreen(shown.destination, session, controller, focus)
                Route.Settings, Route.Diagnostics -> Unit
                Route.AddWorkspace -> PagedScreen {
                    if (account != null) AddWorkspaceScreen(session, account, focus, onboarding = false) else NoWorkspaceScreen(controller, focus)
                }
            }
        }
    }
}

/** Page padding and a readable maximum width for single-column screens. */
@Composable
internal fun PagedScreen(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 22.dp)) {
        Column(Modifier.widthIn(max = AmbMetrics.contentMaxWidth).fillMaxWidth()) { content() }
    }
}

/** Sections with a Linux screen show it to an unlocked account; the others say so plainly. */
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
