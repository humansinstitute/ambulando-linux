package studio.otherstuff.ambulando.linux.desktop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import studio.otherstuff.ambulando.linux.core.AppSection
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactEntry
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactWindowView
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactsController
import studio.otherstuff.ambulando.linux.core.artefacts.ArtefactsState
import studio.otherstuff.ambulando.linux.core.artefacts.ViewerAvailability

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
 * The Artefacts section on Linux: the HTML artefacts of the open channel (or
 * the workspace), from local state. Each opens in its own sandboxed viewer
 * window beside the app, as an independent Mac artefact window does. Whiteboards
 * and System Flows are counted but not opened yet. Everything here is Compose;
 * only the artefact's own content renders in the viewer process.
 */
@Composable
fun ArtefactsScreen(controller: ArtefactsController, focus: FocusRegions) {
    val state by controller.state.collectAsState()
    val colors = LocalAmbColors.current
    // The local list shows at once; when it is in front, ask NStack for this channel's files behind it (user priority).
    LaunchedEffect(state.loaded, state.channelLabel) { if (state.loaded) controller.refresh() }
    Column(verticalArrangement = gap) {
        ScreenTitle(AppSection.Artefacts.title, focus.content, Modifier.testTag("screen-title"))
        Muted(state.channelLabel?.let { "HTML artefacts in $it." } ?: "HTML artefacts in this workspace. Open a channel to see only its artefacts.")
        ViewerStatus(state, controller)
        state.notice?.let { notice ->
            Panel(background = colors.warningBackground) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(notice, Modifier.weight(1f).testTag("artefacts-notice"), color = colors.warning, fontSize = 14.sp)
                    OutlinedButton(onClick = controller::clearNotice) { Text("Dismiss") }
                }
            }
        }
        state.externalOffer?.let { offer ->
            Panel(background = colors.warningBackground) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("artefacts-external-offer")) {
                    Body("${offer.artefactTitle} links to ${offer.host}. Open it in your browser, outside Ambulando?")
                    Muted(offer.url)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = controller::openExternal, modifier = Modifier.testTag("artefacts-open-external")) { Text("Open in browser") }
                        OutlinedButton(onClick = controller::dismissExternal) { Text("Stay here") }
                    }
                }
            }
        }
        if (state.windows.isNotEmpty()) {
            SectionLabel("Open windows")
            Panel {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.windows.forEach { WindowRow(it, controller) }
                    OutlinedButton(onClick = { controller.closeAll("person") }, modifier = Modifier.testTag("artefacts-close-all")) { Text("Close all artefact windows") }
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SectionLabel("Artefacts", Modifier.weight(1f))
            OutlinedButton(onClick = controller::refresh, modifier = Modifier.testTag("artefacts-refresh")) { Text("Refresh") }
        }
        when {
            !state.loaded -> Muted("Loading the artefacts saved on this computer…")
            state.items.isEmpty() -> Muted("No HTML artefacts here yet.", Modifier.testTag("artefacts-empty"))
            else -> Panel {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.items.forEach { ArtefactRow(it, state, controller) }
                }
            }
        }
        if (state.otherArtefacts > 0) {
            Muted(
                "${state.otherArtefacts} whiteboard or System Flow artefact${if (state.otherArtefacts == 1) "" else "s"} here open on the Mac for now.",
                Modifier.testTag("artefacts-other"),
            )
        }
    }
}

@Composable
private fun ViewerStatus(state: ArtefactsState, controller: ArtefactsController) {
    val colors = LocalAmbColors.current
    when (val v = state.viewer) {
        ViewerAvailability.Checking -> Muted("Checking the artefact viewer…")
        is ViewerAvailability.Available -> Muted("Artefacts open in a sandboxed viewer window without network, storage or access to your account (${v.detail}).", Modifier.testTag("artefacts-viewer-available"))
        is ViewerAvailability.Unavailable -> Panel(background = colors.warningBackground) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.testTag("artefacts-viewer-unavailable")) {
                Text("Artefacts cannot be opened on this computer: ${v.reason}", color = colors.warning, fontSize = 14.sp)
                v.advice?.let { Body(it) }
                OutlinedButton(onClick = controller::checkViewer) { Text("Check again") }
            }
        }
    }
}

@Composable
private fun ArtefactRow(entry: ArtefactEntry, state: ArtefactsState, controller: ArtefactsController) {
    val opening = state.opening == entry.fileId
    val canOpen = state.viewer is ViewerAvailability.Available && state.opening == null
    Row(
        Modifier.fillMaxWidth().testTag("artefact-row"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Body(entry.name)
            Muted(listOfNotNull("HTML", entry.updatedAt.takeIf { it.isNotBlank() }?.let { "updated " + displayTime(it) }, entry.sizeBytes?.let(::sizeLabel)).joinToString(" · "))
        }
        Button(
            onClick = { controller.open(entry.fileId) },
            enabled = canOpen,
            modifier = Modifier.testTag("artefact-open").semantics { contentDescription = "Open ${entry.name} in a viewer window" },
        ) { Text(if (opening) "Opening…" else "Open") }
    }
}

@Composable
private fun WindowRow(window: ArtefactWindowView, controller: ArtefactsController) {
    Row(Modifier.fillMaxWidth().testTag("artefact-window"), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Body(window.title)
            Muted("Version ${window.versionNumber} · ${if (window.shown) "showing" else "starting"}")
        }
        OutlinedButton(
            onClick = { controller.close(window.windowId) },
            modifier = Modifier.semantics { contentDescription = "Close the ${window.title} window" },
        ) { Text("Close") }
    }
}

internal fun sizeLabel(bytes: Long): String = when {
    bytes < 1024 -> "$bytes B"
    bytes < 1024 * 1024 -> "${bytes / 1024} KB"
    else -> String.format("%.1f MB", bytes / (1024.0 * 1024.0))
}
