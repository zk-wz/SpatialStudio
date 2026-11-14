package com.zkwz.spatialstudio.windowhost

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button
import java.util.Locale

/**
 * The region's shared bottom bar: one menu switch and one arrange switch, no mode menu inline.
 */
@Composable
internal fun ShellRegionBar(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.barKey, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    ModelRasterScope(raster) {
        ModelPresentationFrame(state.revision, region.menuOpen, state.arranging)
        Row(Modifier.fillMaxSize().modelOcclusionLayer(region.barOcclusion, raster) { 1f }
                .workspacePanelBackground(RoundedCornerShape(16.dp)).padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            DesktopButton(R.string.desktop_menu, { region.toggleMenu() },
                Modifier.weight(1f), primary = region.menuOpen)
            DesktopButton(if (state.arranging) R.string.desktop_finish_arrange else R.string.desktop_organize, {
                scene.shell.request(ShellDesktopCommand.Arrange(!state.arranging))
            }, Modifier.weight(1f), primary = state.arranging)
        }
    }
}

/**
 * The region's single management menu, opened below the bar. It owns mode selection, the dynamic
 * workspace index, both navigation groups, the member index, preview apply/cancel and explicit
 * viewport commands; it never becomes a second state. The old right-hand face is gone.
 */
@Composable
internal fun ShellRegionMenu(scene: ImmersiveScene, region: ShellRegionPresentation) {
    val raster = rememberModelHostRaster(scene, region.menuKey, null)
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val preview = scene.shell.preview
    val result = scene.shell.result
    val phase by scene.shell.transitions.phases.collectAsStateWithLifecycle()
    val colors = workspaceComponentColors()
    val selection = scene.workbenchSelection.selected
    val toggle: (WindowId, Boolean) -> Unit = { id, checked -> scene.workbenchSelection.toggle(id, checked) }
    val fallback = stringResource(R.string.model_application_window)
    val rejection = result as? ShellCommandResult.Rejected
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val preferences by provider.desktopSettings.collectAsStateWithLifecycle(initialValue = provider.desktopPreferences)
    val updatePreferences: (DesktopPreferences) -> Unit = { value ->
        provider.setDesktopPreferences(value)
        // The debug panel is a live tuning surface; the settings page keeps its Apply preview.
        scene.shell.immediatePreferenceApply = true
    }
    ModelRasterScope(raster) {
        // A live surface change must request its own Host frame; state revisions do not move.
        ModelPresentationFrame(state.revision, preview?.first, result, phase, selection, region.menuOpen, preferences)
        Column(Modifier.fillMaxSize().modelOcclusionLayer(region.menuOcclusion, raster) { 1f }
                .workspacePanelBackground(RoundedCornerShape(16.dp)).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.desktop_menu_title, stringResource(state.mode.productNameRes())),
                style = PicoTheme.typography.titleSmall, color = colors.labelPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            DesktopModeChooser(scene, state, selection)
            Text(regionCaption(state), style = PicoTheme.typography.bodySmall,
                color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            // The band's real bounds are the region's pointer geometry; the index stays out of it.
            Box(Modifier.fillMaxWidth().onGloballyPositioned { region.setNavigationBand(it.boundsInRoot()) }) {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DesktopButton(R.string.desktop_prev_window, {
                            scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_WINDOW))
                        }, Modifier.weight(1f))
                        DesktopButton(R.string.desktop_next_window, {
                            scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW))
                        }, Modifier.weight(1f))
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        DesktopButton(desktopContextLabel(state.mode, true), {
                            scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT))
                        }, Modifier.weight(1f))
                        DesktopButton(desktopContextLabel(state.mode, false), {
                            scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT))
                        }, Modifier.weight(1f))
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DesktopButton(R.string.desktop_overview, {
                    scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.OVERVIEW))
                }, Modifier.weight(1f))
                DesktopButton(R.string.desktop_center, {
                    scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.CENTER))
                }, Modifier.weight(1f))
                DesktopButton(R.string.desktop_relocate, {
                    scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.RELOCATE))
                }, Modifier.weight(1f))
            }
            LazyColumn(Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item("region-surface") { SurfacePreferences(preferences, updatePreferences) }
                if (selection.isNotEmpty()) item("region-selection") {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(stringResource(R.string.desktop_selected, selection.size), Modifier.weight(1f),
                            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1)
                        DesktopButton(R.string.desktop_clear_selection, {
                            scene.workbenchSelection.clear()
                        })
                    }
                }
                if (preview != null) {
                    item("region-preview-detail") {
                        Text(stringResource(R.string.desktop_preview_detail,
                            preview.second.affected.size, shellPreviewResizeCount(scene, preview.second)),
                            style = PicoTheme.typography.bodySmall, color = colors.labelPrimary, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                    }
                    desktopPreviewWindowItems(scene, preview.second)
                } else when (state.mode) {
                    ShellDesktopMode.TILED -> tiledRegionItems(scene, state, selection, toggle, fallback)
                    ShellDesktopMode.FOCUS -> focusRegionItems(scene, state, selection, toggle, fallback)
                    ShellDesktopMode.FREEFORM -> Unit
                }
                if (rejection != null) item("region-reject") {
                    Text(
                        if (rejection.windows.isEmpty()) stringResource(rejection.reason.labelRes())
                        else stringResource(rejection.reason.labelRes()) + " · " +
                            stringResource(R.string.desktop_affected, rejection.windows.size),
                        style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                }
                if (phase != ShellTransitionPhase.IDLE) item("region-phase") {
                    Text(stringResource(R.string.desktop_phase, stringResource(phase.labelRes())),
                        style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis)
                }
            }
            if (preview != null) Row(Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                DesktopButton(R.string.desktop_apply, { scene.shell.applyPreview() },
                    Modifier.weight(1f), primary = true)
                DesktopButton(R.string.desktop_cancel, { scene.shell.cancelPreview() }, Modifier.weight(1f))
            }
        }
    }
}

/**
 * Live surface tuning for the debug pass: distance and curvature are the real viewport inputs, so a
 * change re-plans the current desktop immediately and is persisted with the other desktop settings.
 */
@Composable
private fun SurfacePreferences(preferences: DesktopPreferences, onChange: (DesktopPreferences) -> Unit) {
    val colors = workspaceComponentColors()
    // A local copy makes repeated taps accumulate before the asynchronous settings save lands.
    var shown by remember { mutableStateOf(preferences) }
    LaunchedEffect(preferences) { shown = preferences }
    fun apply(value: DesktopPreferences) { shown = value; onChange(value) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(R.string.desktop_surface_title), style = PicoTheme.typography.bodySmall,
            color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        SurfaceParameter(R.string.desktop_surface_distance,
            String.format(Locale.US, "%.2f m", shown.distanceM),
            onMinus = { apply(shown.copy(distanceM = step(shown.distanceM, -.05f, .9f, 3.5f))) },
            onPlus = { apply(shown.copy(distanceM = step(shown.distanceM, .05f, .9f, 3.5f))) })
        SurfaceParameter(R.string.desktop_surface_horizontal,
            String.format(Locale.US, "%.2f", shown.horizontalCurvature),
            onMinus = { apply(shown.copy(horizontalCurvature = step(shown.horizontalCurvature, -.05f, 0f, 1f))) },
            onPlus = { apply(shown.copy(horizontalCurvature = step(shown.horizontalCurvature, .05f, 0f, 1f))) })
        SurfaceParameter(R.string.desktop_surface_vertical,
            String.format(Locale.US, "%.2f", shown.verticalCurvature),
            onMinus = { apply(shown.copy(verticalCurvature = step(shown.verticalCurvature, -.05f, 0f, 1f))) },
            onPlus = { apply(shown.copy(verticalCurvature = step(shown.verticalCurvature, .05f, 0f, 1f))) })
        DesktopButton(R.string.desktop_surface_reset, { apply(DesktopPreferences()) }, Modifier.fillMaxWidth())
    }
}

/** Rounded step so repeated taps never accumulate float noise into the persisted value. */
private fun step(value: Float, delta: Float, minimum: Float, maximum: Float): Float =
    (kotlin.math.round((value + delta).coerceIn(minimum, maximum) * 100f) / 100f)

@Composable
private fun SurfaceParameter(@StringRes label: Int, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    val colors = workspaceComponentColors()
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(stringResource(label), Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
            color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        DesktopLabelButton("−", onMinus)
        Text(value, Modifier.width(62.dp), style = PicoTheme.typography.bodySmall,
            color = colors.labelSecondary, maxLines = 1, textAlign = TextAlign.End)
        DesktopLabelButton("+", onPlus)
    }
}

@Composable
private fun regionCaption(state: ShellDesktopSnapshot): String = when (state.mode) {
    ShellDesktopMode.TILED -> stringResource(R.string.desktop_workspace,
        state.rows.indexOfFirst { it.id == state.activeRow }.coerceAtLeast(0) + 1) + " / " +
        state.rows.size
    ShellDesktopMode.FOCUS -> stringResource(R.string.desktop_task,
        state.tasks.indexOfFirst { it.id == state.activeTask }.coerceAtLeast(0) + 1) + " / " +
        state.tasks.size
    ShellDesktopMode.FREEFORM -> stringResource(R.string.desktop_mode_freeform)
}

/** Column header and its member rows are separate scroll items; nothing is pinned over the index. */
private fun LazyListScope.tiledRegionItems(
    scene: ImmersiveScene,
    state: ShellDesktopSnapshot,
    selected: Set<WindowId>,
    toggle: (WindowId, Boolean) -> Unit,
    fallback: String,
) {
    val active = state.rows.firstOrNull { it.id == state.activeRow }
    if (state.arranging && active != null) active.columns.forEach { column ->
        item("region-column-${column.id.raw}") {
            val colors = workspaceComponentColors()
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.desktop_column_width, column.widthCells),
                    style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    val narrower = scene.shell.nextColumnWidth(active.id, column.id, -1)
                    val wider = scene.shell.nextColumnWidth(active.id, column.id, 1)
                    DesktopButton(R.string.desktop_narrower, {
                        narrower?.let { scene.shell.request(ShellDesktopCommand.ResizeColumn(active.id, column.id, it)) }
                    }, Modifier.weight(1f), enabled = narrower != null)
                    DesktopButton(R.string.desktop_wider, {
                        wider?.let { scene.shell.request(ShellDesktopCommand.ResizeColumn(active.id, column.id, it)) }
                    }, Modifier.weight(1f), enabled = wider != null)
                }
            }
        }
        column.members.forEach { slot ->
            item("region-member-${slot.id.raw}") {
                val colors = workspaceComponentColors()
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        WorkspaceCheckbox(checked = slot.id in selected, onCheckedChange = { toggle(slot.id, it) })
                        Text(shellWindowTitle(scene, slot.id, fallback), Modifier.weight(1f),
                            style = PicoTheme.typography.bodySmall, color = colors.labelPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        val shorter = scene.shell.nextMemberHeight(slot.id, -1)
                        val taller = scene.shell.nextMemberHeight(slot.id, 1)
                        DesktopButton(R.string.desktop_shorter, {
                            shorter?.let { scene.shell.request(ShellDesktopCommand.ResizeMember(slot.id, it)) }
                        }, Modifier.weight(1f), enabled = shorter != null)
                        DesktopButton(R.string.desktop_taller, {
                            taller?.let { scene.shell.request(ShellDesktopCommand.ResizeMember(slot.id, it)) }
                        }, Modifier.weight(1f), enabled = taller != null)
                    }
                }
            }
        }
    }
    // Other workspaces are bounded index rows, never a second body render.
    items(state.rows.filterNot { it.id == state.activeRow }, key = { "region-workspace-${it.id.raw}" }) { row ->
        val colors = workspaceComponentColors()
        val first = row.columns.firstNotNullOfOrNull { it.members.firstOrNull() }?.id
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("▤ " + stringResource(R.string.desktop_workspace, state.rows.indexOfFirst { it.id == row.id } + 1) +
                " · " + stringResource(R.string.desktop_member_count, row.columns.sumOf { it.members.size }),
                style = PicoTheme.typography.bodySmall, color = colors.labelSecondary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                if (first != null) DesktopButton(R.string.model_show, {
                    scene.shell.request(ShellDesktopCommand.Select(first))
                }, Modifier.weight(1f))
                if (state.arranging && selected.isNotEmpty()) DesktopButton(R.string.desktop_move_here, {
                    scene.shell.request(ShellDesktopCommand.Move(selected.toList(), ShellDestination.Workspace(row.id)))
                }, Modifier.weight(1f))
            }
        }
    }
    if (state.arranging && selected.isNotEmpty()) {
        item("region-new-column") {
            DesktopButton(R.string.desktop_new_column, {
                scene.shell.request(ShellDesktopCommand.Move(selected.toList(),
                    ShellDestination.Workspace(state.activeRow, null)))
            }, Modifier.fillMaxWidth())
        }
        item("region-remove-free") {
            DesktopButton(R.string.desktop_remove_free, {
                scene.shell.request(ShellDesktopCommand.Remove(selected.toList()))
            }, Modifier.fillMaxWidth(), primary = true)
        }
    }
}

/** Focus rail: finite title/member-count cards; an explicit click switches the active task. */
private fun LazyListScope.focusRegionItems(
    scene: ImmersiveScene,
    state: ShellDesktopSnapshot,
    selected: Set<WindowId>,
    toggle: (WindowId, Boolean) -> Unit,
    fallback: String,
) {
    items(state.tasks, key = { "region-task-${it.id.raw}" }) { task ->
        val colors = workspaceComponentColors()
        val title = task.members.firstOrNull()?.let { shellWindowTitle(scene, it.id, fallback) }
            ?: stringResource(R.string.desktop_task_empty)
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Button(colors = shellDockSelectedColors(task.id == state.activeTask),
                    onClick = { task.members.firstOrNull()?.let { scene.shell.request(ShellDesktopCommand.Select(it.id)) } },
                    modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
                    contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text("▣ $title", Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
                        color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.desktop_member_count, task.members.size),
                        style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1)
                }
                if (state.arranging && selected.isNotEmpty()) DesktopButton(R.string.desktop_move_here, {
                    scene.shell.request(ShellDesktopCommand.Move(selected.toList(), ShellDestination.Task(task.id)))
                })
            }
            if (state.arranging && task.id == state.activeTask) task.members.forEach { member ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    WorkspaceCheckbox(checked = member.id in selected, onCheckedChange = { toggle(member.id, it) })
                    Text(shellWindowTitle(scene, member.id, fallback), Modifier.weight(1f),
                        style = PicoTheme.typography.bodySmall, color = colors.labelPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    DesktopButton(R.string.desktop_close_window, { scene.closeWindow(member.id) })
                }
            }
        }
    }
    if (state.arranging) {
        item("region-create-task") {
            DesktopButton(R.string.desktop_create_focus_task, {
                scene.shell.organizeSelection(ShellDesktopMode.FOCUS, selected.toList())
            }, Modifier.fillMaxWidth(), enabled = selected.isNotEmpty())
        }
        if (selected.isNotEmpty() && state.activeTask != null) item("region-add-current-task") {
            DesktopButton(R.string.desktop_add_current_task, {
                scene.shell.addToCurrentTask(selected.toList())
            }, Modifier.fillMaxWidth())
        }
        state.activeTask?.let { task ->
            item("region-dissolve-task") {
                DesktopButton(R.string.desktop_dissolve_task, {
                    scene.shell.request(ShellDesktopCommand.DissolveTask(task))
                }, Modifier.fillMaxWidth())
            }
        }
    }
}
