package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.ui.unit.sp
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

/**
 * The Agents section on Linux, read-only: the Autopilot connected to this
 * workspace (stored connection, or an address the person types) and the agents
 * it reports for the workspace owner, as the Mac's Agents setup reads them.
 * Nothing here starts, stops or instructs an agent.
 */
@Composable
fun AgentsScreen(controller: AgentsController, focus: FocusRegions) {
    val state by controller.state.collectAsState()
    val colors = LocalAmbColors.current
    // Opening the section reads the status once; Check again repeats it.
    LaunchedEffect(state.available, state.workspaceLabel) {
        if (state.available && state.status == null && !state.checking && state.problem == null) controller.check()
    }
    PageHeader(AppSection.Agents.title, focus.content) {
        if (state.available) {
            AmbButton(if (state.checking) "Checking…" else "Check again", controller::check, Modifier.testTag("agents-check"), compact = true, enabled = !state.checking, icon = Icons.Outlined.Refresh)
        }
    }
    Column(Modifier.padding(horizontal = 28.dp, vertical = 20.dp).widthIn(max = AmbMetrics.contentMaxWidth), verticalArrangement = gap) {
        Muted(
            "Read-only status of the Autopilot serving ${state.workspaceLabel ?: "this workspace"}. " +
                "Ambulando for Linux does not start, stop or instruct agents yet.",
        )
        if (!state.available) {
            Muted("Unlock and open a workspace to see its agents.")
            return@Column
        }
        TargetChoice(state, controller)
        state.problem?.let { NoticeBox(it, NoticeTone.Warning, textTag = "agents-problem") }
        state.status?.let { status ->
            SectionLabel("Autopilot")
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
            if (status.agents.isEmpty()) {
                Muted("This Autopilot reports no agents for the workspace owner.", Modifier.testTag("agents-empty"))
            } else {
                SectionLabel("In this workspace")
                Panel(padding = 0.dp) {
                    status.agents.forEachIndexed { i, agent ->
                        if (i > 0) HorizontalDivider(color = colors.border)
                        AgentRow(agent)
                    }
                }
            }
        }
    }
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
private fun AgentRow(agent: AgentView) {
    val colors = LocalAmbColors.current
    // Mac Agents list: a round accent badge with the sparkles glyph, the name, then status lines.
    Row(Modifier.fillMaxWidth().testTag("agent-row").padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).background(colors.primaryButton, CircleShape), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.AutoAwesome, null, Modifier.size(16.dp), tint = colors.primaryForeground)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(agent.name, color = colors.foreground, fontSize = AmbType.body, fontWeight = FontWeight.SemiBold)
            if (agent.description.isNotBlank()) Muted(agent.description)
            Text(
                "${if (agent.canInstruct) "Accepts instructions from you" else "Read only for you"} · ${LinuxSession.shortNpub(agent.botNpub)}",
                color = if (agent.canInstruct) colors.success else colors.mutedForeground, fontSize = AmbType.caption,
            )
        }
    }
}
