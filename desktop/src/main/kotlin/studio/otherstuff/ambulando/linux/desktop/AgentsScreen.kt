package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.agents.AgentView
import studio.otherstuff.ambulando.linux.core.agents.AgentsController
import studio.otherstuff.ambulando.linux.core.agents.AgentsState
import studio.otherstuff.ambulando.linux.core.agents.AutopilotControlPlane
import studio.otherstuff.ambulando.linux.core.session.LinuxSession

private val gap = Arrangement.spacedBy(14.dp)

@Composable
private fun Muted(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.mutedForeground, fontSize = AmbType.callout)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.foreground, fontSize = AmbType.body)
}

/** Mac `AgentFilter`. Linux runs no agents itself, so This device is always empty here. */
private enum class AgentShow(val label: String) { All("All"), Mine("Mine"), ThisDevice("This device"), Workspace("Workspace") }

/** Mine on Linux: the agents that accept instructions from you (the Mac also counts agents you own on other Macs). */
private fun AgentView.shownBy(show: AgentShow): Boolean = when (show) {
    AgentShow.All, AgentShow.Workspace -> true
    AgentShow.Mine -> canInstruct
    AgentShow.ThisDevice -> false
}

private fun AgentView.matches(query: String): Boolean =
    query.isBlank() || name.contains(query.trim(), ignoreCase = true) || description.contains(query.trim(), ignoreCase = true)

/**
 * The Agents section on Linux, in the Mac `AgentsView.macPage` layout: a header (title, Show, Find agent, settings and
 * +), a divider, the roster column (a bordered card list and All activity) and the detail pane. It is read-only: the
 * Autopilot connected to this workspace (stored connection, or an address the person types) and the agents it
 * reports for the workspace owner. Nothing here starts, stops or instructs an agent. With no agent selected the
 * detail shows that Autopilot (the Mac shows workspace activity, which Linux does not read).
 */
@Composable
fun AgentsScreen(controller: AgentsController, focus: FocusRegions) {
    val state by controller.state.collectAsState()
    val colors = LocalAmbColors.current
    var show by remember { mutableStateOf(AgentShow.All) }
    var query by remember { mutableStateOf("") }
    var selectedId by remember(state.workspaceLabel) { mutableStateOf<String?>(null) }
    // Opening the section reads the status once; Check again repeats it.
    LaunchedEffect(state.available, state.workspaceLabel) {
        if (state.available && state.status == null && !state.checking && state.problem == null) controller.check()
    }
    val agents = state.status?.agents.orEmpty()
    val selected = agents.firstOrNull { it.agentId == selectedId }
    Column(Modifier.fillMaxSize().background(colors.background).testTag("agents-page")) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            ScreenTitle(AppSection.Agents.title, focus.content, Modifier.testTag("screen-title"), size = AmbType.title2, weight = FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            TableMenu("Show", Icons.Outlined.FilterList, AgentShow.entries, show, { it.label }, { show = it }, "agents-filter")
            ChannelSearchField(query, { query = it }, "Find agent", Modifier.widthIn(min = 90.dp, max = 240.dp).weight(1f, fill = false), "agents-search")
            ChannelControl("Autopilot connection", { selectedId = null }, "agents-settings") {
                Icon(Icons.Outlined.Settings, null, Modifier.size(15.dp), tint = colors.foreground)
            }
            UnavailableIconButton(Icons.Outlined.Add, "New agent", NotOnLinux.NEW_AGENT, "agents-new", width = 30.dp, height = 30.dp, iconSize = 16.dp)
        }
        Hairline()
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            // Mac `MacAgentsColumns`: the roster is 220 wide, between 180 and 268, leaving the detail at least ~350.
            val rosterWidth = 220.dp.coerceAtMost(maxOf(180.dp, minOf(268.dp, maxWidth - 358.dp)))
            Row(Modifier.fillMaxSize()) {
                Column(
                    Modifier.width(rosterWidth).fillMaxHeight().verticalScroll(rememberScrollState()).padding(12.dp).testTag("agents-roster"),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Roster(state, agents.filter { it.shownBy(show) && it.matches(query) }, selected?.agentId) { selectedId = it }
                    UnavailableControl("All activity", NotOnLinux.AGENT_ACTIVITY, "agents-all-activity") {
                        Text(
                            "All activity",
                            Modifier.background(colors.card, RoundedCornerShape(5.dp)).border(1.dp, colors.borderStrong.copy(alpha = 0.6f), RoundedCornerShape(5.dp))
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                            color = colors.foreground.copy(alpha = 0.45f), fontSize = AmbType.callout,
                        )
                    }
                }
                Box(Modifier.width(8.dp).fillMaxHeight(), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(1.dp).fillMaxHeight().background(colors.border))
                }
                Column(
                    Modifier.weight(1f).fillMaxHeight().background(colors.deckPage).verticalScroll(rememberScrollState()).padding(20.dp).testTag("agents-detail"),
                    verticalArrangement = gap,
                ) {
                    if (selected != null) AgentDetail(selected, state) else AutopilotDetail(state, controller)
                }
            }
        }
    }
}

/** Mac `MacUnifiedAgentList`: a bordered card of rows, or "No agents yet." / "No agents match.". */
@Composable
private fun Roster(state: AgentsState, visible: List<AgentView>, selected: String?, onSelect: (String) -> Unit) {
    val colors = LocalAmbColors.current
    val all = state.status?.agents.orEmpty()
    Column(
        Modifier.fillMaxWidth().background(colors.card, RoundedCornerShape(AmbMetrics.radiusPanel))
            .border(1.dp, colors.border, RoundedCornerShape(AmbMetrics.radiusPanel)),
    ) {
        if (visible.isEmpty()) {
            val text = when {
                !state.available -> "Unlock and open a workspace to see its agents."
                state.status == null -> if (state.checking) "Checking the Autopilot…" else "Connect an Autopilot to see its agents."
                all.isEmpty() -> "No agents yet."
                else -> "No agents match."
            }
            Text(text, Modifier.padding(12.dp).testTag("agents-roster-empty"), color = colors.mutedForeground, fontSize = AmbType.footnote)
        }
        visible.forEachIndexed { i, agent ->
            if (i > 0) Hairline(Modifier.padding(start = 60.dp))
            AgentRow(agent, agent.agentId == selected) { onSelect(agent.agentId) }
        }
    }
}

/** The Autopilot serving this workspace: the connection choice, Check again and the verified status. */
@Composable
private fun AutopilotDetail(state: AgentsState, controller: AgentsController) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Autopilot", Modifier.weight(1f), color = LocalAmbColors.current.foreground, fontSize = AmbType.title2, fontWeight = FontWeight.Bold)
        if (state.available) {
            AmbButton(if (state.checking) "Checking…" else "Check again", controller::check, Modifier.testTag("agents-check"), compact = true, enabled = !state.checking, icon = Icons.Outlined.Refresh)
        }
    }
    Muted(
        "Read-only status of the Autopilot serving ${state.workspaceLabel ?: "this workspace"}. " +
            "Ambulando for Linux does not start, stop or instruct agents yet.",
    )
    if (!state.available) {
        Muted("Unlock and open a workspace to see its agents.")
        return
    }
    TargetChoice(state, controller)
    state.problem?.let { NoticeBox(it, NoticeTone.Warning, textTag = "agents-problem") }
    state.status?.let { status ->
        Panel(modifier = Modifier.testTag("agents-status")) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                KeyValueRow("Reachable", "yes, identity verified")
                status.storedName?.let { KeyValueRow("Stored as", it) }
                KeyValueRow("Address", status.origin)
                KeyValueRow("Installation", status.installationId)
                KeyValueRow("Installation key", LinuxSession.shortNpub(status.installationNpub))
                KeyValueRow("Agents", "${status.agents.size} (${status.agents.count { it.canInstruct }} accept instructions from you)")
            }
        }
        if (status.agents.isEmpty()) Muted("This Autopilot reports no agents for the workspace owner.", Modifier.testTag("agents-empty"))
    }
}

/** Mac agent panel header and Overview, limited to what the Autopilot status reports. */
@Composable
private fun AgentDetail(agent: AgentView, state: AgentsState) {
    val colors = LocalAmbColors.current
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.testTag("agent-detail")) {
        AgentAvatar(44.dp)
        Column(Modifier.weight(1f)) {
            Text(agent.name, color = colors.foreground, fontSize = AmbType.title2, fontWeight = FontWeight.Bold, maxLines = 2)
            InstructLine(agent)
        }
    }
    if (agent.description.isNotBlank()) Body(agent.description)
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            KeyValueRow("Agent", agent.agentId)
            KeyValueRow("Key", LinuxSession.shortNpub(agent.botNpub))
            state.status?.let { KeyValueRow("Autopilot", it.storedName ?: it.origin) }
            KeyValueRow("Shown in", "Workspace")
        }
    }
    Muted("Access, activity and advanced settings are managed in the Mac app.")
}

@Composable
private fun AgentAvatar(size: androidx.compose.ui.unit.Dp) {
    val colors = LocalAmbColors.current
    Box(Modifier.size(size).background(colors.primary, CircleShape), contentAlignment = Alignment.Center) {
        Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(size * 0.44f), tint = colors.primaryForeground)
    }
}

@Composable
private fun InstructLine(agent: AgentView) {
    val colors = LocalAmbColors.current
    Text(
        if (agent.canInstruct) "Accepts instructions from you" else "Read only for you",
        color = if (agent.canInstruct) colors.success else colors.mutedForeground, fontSize = AmbType.caption, fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun TargetChoice(state: AgentsState, controller: AgentsController) {
    if (state.storedLoaded && state.stored.isNotEmpty()) {
        SectionLabel("Connected Autopilots")
        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            val effective = state.selected ?: state.stored.singleOrNull()?.id
            state.stored.forEach { stored ->
                ChoiceRow(stored.name + (stored.endpoint?.let { " · $it" } ?: " · no HTTPS address"), effective == stored.id) { controller.select(stored.id) }
            }
            ChoiceRow("Another address", state.selected == AutopilotControlPlane.MANUAL) { controller.select(AutopilotControlPlane.MANUAL) }
        }
    }
    val manual = state.selected == AutopilotControlPlane.MANUAL || (state.storedLoaded && state.stored.isEmpty())
    if (manual) {
        AmbTextField(state.address, controller::updateAddress, "Autopilot HTTPS address", Modifier.fillMaxWidth().testTag("agents-address"), onSubmit = controller::check)
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, colors = RadioButtonDefaults.colors(selectedColor = LocalAmbColors.current.primary))
        Body(label)
    }
}

@Composable
private fun AgentRow(agent: AgentView, selected: Boolean, onClick: () -> Unit) {
    val colors = LocalAmbColors.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    // Mac `MacUnifiedAgentList` row: avatar 36, name, status, badges; selected or hovered rows take the selection fill.
    Row(
        Modifier.fillMaxWidth().testTag("agent-row")
            .background(if (selected || hovered) colors.selectedFill else Color.Transparent)
            .hoverable(interaction)
            .selectable(selected = selected, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AgentAvatar(36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(agent.name, color = colors.foreground, fontSize = AmbType.subheadline, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            InstructLine(agent)
            Text("Workspace", color = colors.mutedForeground, fontSize = AmbType.caption, maxLines = 1)
        }
    }
}
