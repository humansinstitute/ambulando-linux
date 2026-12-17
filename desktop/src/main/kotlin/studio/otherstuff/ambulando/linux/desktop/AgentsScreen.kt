package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
    Text(text, modifier, color = LocalAmbColors.current.mutedForeground, fontSize = 13.sp)
}

@Composable
private fun Body(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, color = LocalAmbColors.current.foreground, fontSize = 14.sp)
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
    Column(verticalArrangement = gap) {
        ScreenTitle(AppSection.Agents.title, focus.content, Modifier.testTag("screen-title"))
        Muted(
            "Read-only status of the Autopilot serving ${state.workspaceLabel ?: "this workspace"}. " +
                "Ambulando for Linux does not start, stop or instruct agents yet.",
        )
        if (!state.available) {
            Muted("Unlock and open a workspace to see its agents.")
            return@Column
        }
        TargetChoice(state, controller)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = controller::check, enabled = !state.checking, modifier = Modifier.testTag("agents-check")) {
                Text(if (state.checking) "Checking…" else "Check again")
            }
        }
        state.problem?.let {
            Panel(background = colors.warningBackground) {
                Text(it, color = colors.warning, fontSize = 14.sp, modifier = Modifier.testTag("agents-problem"))
            }
        }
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
                Panel {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { status.agents.forEach { AgentRow(it) } }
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
        OutlinedTextField(
            value = state.address,
            onValueChange = controller::updateAddress,
            label = { Text("Autopilot HTTPS address") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("agents-address"),
        )
    }
}

@Composable
private fun ChoiceRow(label: String, selected: Boolean, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Body(label)
    }
}

@Composable
private fun AgentRow(agent: AgentView) {
    Column(Modifier.fillMaxWidth().testTag("agent-row")) {
        Body(agent.name)
        if (agent.description.isNotBlank()) Muted(agent.description)
        Muted("${if (agent.canInstruct) "Accepts instructions from you" else "Read only for you"} · ${LinuxSession.shortNpub(agent.botNpub)}")
    }
}
