package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

/** The mode home owns no member tree, parameter controls or persistent selection. */
@Composable
internal fun ShellDesktopControls(scene: ImmersiveScene, modifier: Modifier = Modifier) {
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val selection = scene.workbenchSelection
    val flow = selection.flow?.takeUnless { it.additive }
    var leaveManaged by remember { mutableStateOf(false) }
    var comingSoon by remember { mutableStateOf<Int?>(null) }
    ModelPresentationFrame(state.revision, flow, selection.selected, leaveManaged, comingSoon, scene.shell.result)
    Column(modifier, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        when {
            flow != null -> ShellWindowSelectionPage(scene, flow, Modifier.weight(1f))
            leaveManaged -> {
                Text(stringResource(R.string.desktop_leave_managed), style = PicoTheme.typography.bodyMedium)
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DesktopButton(R.string.desktop_cancel, { leaveManaged = false }, Modifier.weight(1f))
                    DesktopButton(R.string.desktop_apply, {
                        val result = scene.shell.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FREEFORM))
                        if (result is ShellCommandResult.Preview) scene.shell.applyPreview()
                        if (scene.shell.result !is ShellCommandResult.Rejected) leaveManaged = false
                    }, Modifier.weight(1f), primary = true)
                }
                SelectionFailure(scene)
            }
            else -> {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        R.string.desktop_mode_freeform to ShellDesktopMode.FREEFORM,
                        R.string.desktop_mode_canopy to ShellDesktopMode.CANOPY,
                        R.string.desktop_mode_focus to null,
                        R.string.desktop_mode_boundless to ShellDesktopMode.TILED,
                    ).forEach { (name, mode) ->
                        Button(colors = shellDockSelectedColors(state.mode == mode), onClick = {
                            comingSoon = if (mode == null) name else null
                            if (mode == ShellDesktopMode.FREEFORM) leaveManaged = state.mode != mode
                            else if (mode != null) {
                                scene.shell.cancelPreview()
                                selection.begin(mode, additive = false, initial = state.membership.keys)
                            }
                        }, modifier = Modifier.weight(1f), size = ButtonDefaults.Regular) {
                            Text(stringResource(name), style = PicoTheme.typography.bodyMedium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                comingSoon?.let { name ->
                    Text(stringResource(R.string.desktop_mode_coming_soon, stringResource(name)),
                        style = PicoTheme.typography.bodyMedium, color = workspaceComponentColors().labelSecondary)
                }
                Spacer(Modifier.weight(1f))
            }
        }
    }
}

/** One shared, bounded selector. Full mode replacement and incremental Add have explicit scopes. */
@Composable
internal fun ShellWindowSelectionPage(scene: ImmersiveScene, flow: ShellWorkbenchSelection.Flow,
    modifier: Modifier = Modifier) {
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val selection = scene.workbenchSelection
    val colors = workspaceComponentColors()
    val candidates = records.keys.filter { id ->
        scene.shell.facts(id)?.manageable == true && (!flow.additive || id !in state.membership)
    }
    val selected = selection.selected.intersect(candidates.toSet())
    val fallback = stringResource(R.string.model_application_window)
    var previewOpen by remember(flow) { mutableStateOf(false) }
    fun cancel() { scene.shell.cancelPreview(); selection.finish() }
    ModelPresentationFrame(flow, selected, records, scene.shell.preview?.first, scene.shell.result, previewOpen)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            DesktopButton(R.string.desktop_selection_back, ::cancel)
            Text(stringResource(if (flow.additive) R.string.desktop_add_windows else R.string.desktop_select_mode_windows,
                stringResource(flow.mode.productNameRes())), Modifier.weight(1f).padding(start = 8.dp),
                style = PicoTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (candidates.isEmpty()) item("empty") {
                Text(stringResource(if (flow.additive) R.string.desktop_no_addable_windows else R.string.desktop_zero_selection_hint),
                    style = PicoTheme.typography.bodyMedium, color = colors.labelSecondary)
            }
            items(candidates, key = { it.raw }) { id ->
                val title = records[id]?.title.orEmpty()
                val name = modelWindowTitle(records, id, fallback)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WorkspaceCheckbox(checked = id in selected, onCheckedChange = {
                        if (scene.shell.preview != null) scene.shell.cancelPreview()
                        selection.toggle(id, it)
                    })
                    Column(Modifier.weight(1f)) {
                        Text(name, style = PicoTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (title.isNotBlank() && title != name) Text(title, style = PicoTheme.typography.bodySmall,
                            color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (previewOpen) scene.shell.preview?.let { desktopPreviewWindowItems(scene, it.second) }
        }
        if (!flow.additive) Text(stringResource(R.string.desktop_selection_effect,
            selected.count { it !in state.membership }, state.membership.keys.count { it !in selected }),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary)
        SelectionFailure(scene)
        fun prepare(): ShellCommandResult {
            if (flow.additive && selected.isEmpty()) return ShellCommandResult.Unchanged
            if (flow.additive && flow.mode == ShellDesktopMode.FOCUS) return scene.shell.addToCurrentTask(selected.toList())
            val command = if (!flow.additive) ShellDesktopCommand.SwitchMode(flow.mode, selected.toList())
                else when (flow.mode) {
                    ShellDesktopMode.TILED -> ShellDesktopCommand.Join(selected.toList(), ShellDestination.Workspace(state.activeRow))
                    ShellDesktopMode.CANOPY -> ShellDesktopCommand.Join(selected.toList(), ShellDestination.Canopy)
                    ShellDesktopMode.FOCUS -> ShellDesktopCommand.Join(selected.toList(), ShellDestination.Task(state.activeTask))
                    ShellDesktopMode.FREEFORM -> return ShellCommandResult.Unchanged
                }
            return scene.shell.request(command)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.desktop_selected, selected.size), Modifier.weight(1f),
                style = PicoTheme.typography.bodySmall)
            DesktopButton(R.string.desktop_preview_title, { prepare(); previewOpen = !previewOpen })
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DesktopButton(R.string.desktop_cancel, ::cancel, Modifier.weight(1f))
            DesktopButton(if (!flow.additive && selected.isEmpty()) R.string.desktop_apply_empty else R.string.desktop_apply, {
                val requested = prepare()
                val outcome = if (requested is ShellCommandResult.Preview) scene.shell.applyPreview() else requested
                if (outcome is ShellCommandResult.Accepted || outcome == ShellCommandResult.Unchanged) selection.finish()
            }, Modifier.weight(1f), primary = true)
        }
    }
}

@Composable
private fun SelectionFailure(scene: ImmersiveScene) {
    val result = scene.shell.result as? ShellCommandResult.Rejected ?: return
    Text(stringResource(result.reason.labelRes()), style = PicoTheme.typography.bodySmall,
        color = workspaceComponentColors().labelSecondary)
}
