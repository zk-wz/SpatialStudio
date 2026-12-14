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
import com.zkwz.spatialstudio.runtime.api.WindowId

@Composable
internal fun ImmersiveScene.desktopModeForControls(): ShellDesktopMode {
    val desktop = shell.desktop.state.collectAsStateWithLifecycle()
    return remember(desktop) { derivedStateOf(structuralEqualityPolicy()) { desktop.value.mode } }.value
}

internal data class ShellSelectionWindows(val records: Map<WindowId, WindowRecord>, val candidates: List<WindowId>)

/** The glass height and its list must use the same candidate pass. Only Add excludes current members. */
@Composable
internal fun rememberShellSelectionWindows(scene: ImmersiveScene, flow: ShellModeSelection.Flow): ShellSelectionWindows {
    val records = scene.host.registry.windows.collectAsStateWithLifecycle()
    val desktop = if (flow.additive) scene.shell.desktop.state.collectAsStateWithLifecycle() else null
    val candidates by remember(scene, records, desktop, flow) {
        derivedStateOf(structuralEqualityPolicy()) {
            ModelRenderTrace.section("ss.nav.members.candidates") {
                val members = desktop?.value?.membership
                records.value.keys.filter { id ->
                    (members == null || id !in members) && scene.shell.canSelectEnvironmentWindow(id)
                }
            }
        }
    }
    return remember(records.value, candidates) { ShellSelectionWindows(records.value, candidates) }
}

/** One shared, bounded selector. Full mode replacement and incremental Add have explicit scopes. */
@Composable
internal fun ShellWindowSelectionPage(scene: ImmersiveScene, flow: ShellModeSelection.Flow,
    modifier: Modifier = Modifier, enabled: Boolean = true,
    reducedMotion: Boolean = false, onCancelled: () -> Unit = {}, onAccepted: () -> Unit = {},
    windows: ShellSelectionWindows = rememberShellSelectionWindows(scene, flow)) {
    val selection = scene.modeSelection
    val secondary = androidx.compose.ui.graphics.Color.White.copy(alpha = .84f)
    val (records, candidates) = windows
    val currentCandidates by rememberUpdatedState(candidates)
    val allSelected by remember(selection, candidates) {
        derivedStateOf(structuralEqualityPolicy()) { candidates.isNotEmpty() && candidates.all { it in selection.selected } }
    }
    val fallback = stringResource(R.string.model_application_window)
    fun cancel() { scene.shell.cancelPreview(); selection.finish(); onCancelled() }
    fun toggleAll() {
        if (scene.shell.preview != null) scene.shell.cancelPreview()
        if (currentCandidates.all { it in selection.selected }) selection.clear() else selection.selectAll(currentCandidates)
    }
    ModelPresentationFrame(flow, windows, enabled)
    SelectionCheckFrame(selection)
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
                        val checked by remember(selection, id) {
                            derivedStateOf(structuralEqualityPolicy()) { id in selection.selected }
                        }
                        ShellWindowSelectionRow(
                            title = name, detail = title.takeIf { it.isNotBlank() && it != name },
                            selected = checked, enabled = enabled,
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
        fun confirm() = ModelRenderTrace.section<Unit>("ss.nav.members.confirm") {
            val command = selection.confirmation(flow, currentCandidates, scene.shell.desktop.state.value)
            val requested = command?.let(scene.shell::request) ?: ShellCommandResult.Unchanged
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
private fun SelectionCheckFrame(selection: ShellModeSelection) {
    ModelPresentationFrame(selection.selected)
}

@Composable
internal fun ImmersiveScene.selectionRejection(): ShellPlanRejection? =
    remember(this) { derivedStateOf(structuralEqualityPolicy()) { (shell.result as? ShellCommandResult.Rejected)?.reason } }.value

@Composable
internal fun SelectionFailure(scene: ImmersiveScene) {
    val reason = scene.selectionRejection()
    ModelPresentationFrame(reason)
    if (reason == null) return
    Text(stringResource(reason.labelRes()), style = PicoTheme.typography.bodySmall,
        color = androidx.compose.ui.graphics.Color.White.copy(alpha = .84f))
}
