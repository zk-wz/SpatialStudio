package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text

internal fun shellSelectionCandidates(scene: ImmersiveScene, records: Map<com.zkwz.spatialstudio.runtime.api.WindowId, WindowRecord>,
    state: ShellDesktopSnapshot, flow: ShellModeSelection.Flow) = records.keys.filter { id ->
    scene.shell.facts(id)?.let { it.manageable && it.canJoinEnvironment } == true &&
        (!flow.additive || id !in state.membership)
}

/** One shared, bounded selector. Full mode replacement and incremental Add have explicit scopes. */
@Composable
internal fun ShellWindowSelectionPage(scene: ImmersiveScene, flow: ShellModeSelection.Flow,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    reducedMotion: Boolean = false, onCancelled: () -> Unit = {}, onAccepted: () -> Unit = {}) {
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val selection = scene.modeSelection
    val secondary = androidx.compose.ui.graphics.Color.White.copy(alpha = .84f)
    val candidates = shellSelectionCandidates(scene, records, state, flow)
    val selected = selection.selected.intersect(candidates.toSet())
    val allSelected = candidates.isNotEmpty() && selected.size == candidates.size
    val fallback = stringResource(R.string.model_application_window)
    fun cancel() { scene.shell.cancelPreview(); selection.finish(); onCancelled() }
    fun toggleAll() {
        if (scene.shell.preview != null) scene.shell.cancelPreview()
        if (allSelected) selection.clear() else selection.selectAll(candidates)
    }
    ModelPresentationFrame(flow, selected, candidates, records, scene.shell.result)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NavigationOperationHeader(::cancel, enabled, reducedMotion) {
            NavigationSelectAll(allSelected, enabled && candidates.isNotEmpty(), reducedMotion, ::toggleAll)
        }
        // Header and footer are outside the only scroll viewport. The remaining bounded
        // height is reserved for the list, including while the glass is expanding.
        Box(Modifier.fillMaxWidth().weight(1f).clipToBounds(), contentAlignment = Alignment.Center) {
            if (candidates.isEmpty()) {
                Text(stringResource(R.string.desktop_no_windows), style = PicoTheme.typography.bodyMedium, color = secondary)
            } else {
                LazyColumn(Modifier.fillMaxSize(), userScrollEnabled = enabled,
                    verticalArrangement = Arrangement.spacedBy(ShellControlAppearance.SectionGap)) {
                    items(candidates, key = { it.raw }) { id ->
                        val title = records[id]?.title.orEmpty()
                        val name = modelWindowTitle(records, id, fallback)
                        ShellWindowSelectionRow(
                            title = name, detail = title.takeIf { it.isNotBlank() && it != name },
                            selected = id in selected, enabled = enabled,
                            onSelectedChange = {
                                if (scene.shell.preview != null) scene.shell.cancelPreview()
                                selection.toggle(id, it)
                            },
                        )
                    }
                }
            }
        }
        SelectionFailure(scene)
        fun confirm() {
            val requested = if (flow.additive && selected.isEmpty()) ShellCommandResult.Unchanged
            else if (flow.additive && flow.mode == ShellDesktopMode.FOCUS) scene.shell.addToCurrentTask(selected.toList())
            else {
                val command = if (!flow.additive) ShellDesktopCommand.SwitchMode(flow.mode, selected.toList())
                else when (flow.mode) {
                    ShellDesktopMode.TILED -> ShellDesktopCommand.Join(selected.toList(), ShellDestination.Workspace(state.activeRow))
                    ShellDesktopMode.CANOPY -> ShellDesktopCommand.Join(selected.toList(), ShellDestination.Canopy())
                    ShellDesktopMode.FOCUS -> ShellDesktopCommand.Join(selected.toList(), ShellDestination.Task(state.activeTask))
                    ShellDesktopMode.FREEFORM -> return
                }
                scene.shell.request(command)
            }
            val outcome = if (requested is ShellCommandResult.Preview) scene.shell.applyPreview() else requested
            if (outcome is ShellCommandResult.Accepted || outcome == ShellCommandResult.Unchanged) {
                selection.finish()
                onAccepted()
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NavigationModeAction(R.string.desktop_cancel, ::cancel, Modifier.weight(1f), enabled = enabled, reducedMotion = reducedMotion)
            NavigationModeAction(R.string.desktop_confirm, ::confirm, Modifier.weight(1f), primary = true, enabled = enabled, reducedMotion = reducedMotion)
        }
    }
}

@Composable
internal fun SelectionFailure(scene: ImmersiveScene) {
    val result = scene.shell.result as? ShellCommandResult.Rejected ?: return
    Text(stringResource(result.reason.labelRes()), style = PicoTheme.typography.bodySmall,
        color = androidx.compose.ui.graphics.Color.White.copy(alpha = .84f))
}
