package com.zkwz.spatialstudio.windowhost

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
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
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button
import kotlin.math.abs

@StringRes
internal fun ShellDesktopMode.productNameRes(): Int = when (this) {
    ShellDesktopMode.FREEFORM -> R.string.desktop_mode_freeform
    ShellDesktopMode.TILED -> R.string.desktop_mode_boundless
    ShellDesktopMode.FOCUS -> R.string.desktop_mode_focus
}

@StringRes
internal fun ShellPlanRejection.labelRes(): Int = when (this) {
    ShellPlanRejection.EMPTY_SELECTION -> R.string.desktop_reject_empty_selection
    ShellPlanRejection.UNKNOWN_WINDOW -> R.string.desktop_reject_unknown_window
    ShellPlanRejection.BUSY -> R.string.desktop_reject_busy
    ShellPlanRejection.MODAL_ACTIVE -> R.string.desktop_reject_modal_active
    ShellPlanRejection.INVALID_CONSTRAINTS -> R.string.desktop_reject_invalid_constraints
    ShellPlanRejection.NO_FEASIBLE_LAYOUT -> R.string.desktop_reject_no_feasible_layout
    ShellPlanRejection.STALE_REVISION -> R.string.desktop_reject_stale_revision
    ShellPlanRejection.CONTENT_NOT_READY -> R.string.desktop_reject_content_not_ready
    ShellPlanRejection.PRESENTATION_UNAVAILABLE -> R.string.desktop_reject_presentation_unavailable
}

@StringRes
internal fun ShellTransitionPhase.labelRes(): Int = when (this) {
    ShellTransitionPhase.IDLE -> R.string.desktop_phase_idle
    ShellTransitionPhase.PRECHECK -> R.string.desktop_phase_precheck
    ShellTransitionPhase.PREPARING_CONTENT -> R.string.desktop_phase_preparing
    ShellTransitionPhase.COMMITTING -> R.string.desktop_phase_committing
    ShellTransitionPhase.MOVING -> R.string.desktop_phase_moving
    ShellTransitionPhase.FAILED -> R.string.desktop_phase_failed
}

internal fun shellWindowTitle(scene: ImmersiveScene, id: WindowId, fallback: String): String =
    modelWindowTitle(scene.host.registry.windows.value, id, fallback)

/** Real currently-accepted constraints versus the planned content size, for the visible preview. */
internal fun shellPreviewResizeCount(scene: ImmersiveScene, plan: ShellDesktopPlan): Int =
    plan.windows.count { (id, planned) ->
        scene.shell.facts(id)?.let { it.sizing.width != planned.size.width || it.sizing.height != planned.size.height } == true
    }

@Composable
internal fun DesktopButton(
    @StringRes label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    Button(
        colors = if (primary) shellDockPrimaryButtonColors() else shellDockQuietButtonColors(),
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = ButtonDefaults.Small,
        contentPadding = ShellDockAppearance.RowActionPadding,
    ) {
        Text(stringResource(label), style = PicoTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun DesktopLabelButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        colors = shellDockQuietButtonColors(),
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = ButtonDefaults.Small,
        contentPadding = ShellDockAppearance.RowActionPadding,
    ) {
        Text(label, style = PicoTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/**
 * One full-width scope action plus the sentence that states its real reach. Every scope action is
 * its own list row, so a narrow workbench wraps text instead of squeezing four labels into one line.
 */
@Composable
internal fun DesktopScopeAction(
    @StringRes label: Int,
    caption: String?,
    onClick: () -> Unit,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    val colors = workspaceComponentColors()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        DesktopButton(label, onClick, Modifier.fillMaxWidth(), enabled, primary)
        if (caption != null) Text(caption, style = PicoTheme.typography.bodySmall,
            color = colors.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** One press of a focus size button: real content pixels, never tile cells. */
private const val FOCUS_SIZE_STEP_PX = 64

/** One press of a focus position button, in focus-frame meters. */
private const val FOCUS_MOVE_STEP_M = .10

/**
 * Focus 7.3 editing of one member of the active task. Position is the body centre inside the focus
 * frame and size is real content pixels. Every press only queues the shared Preview; nothing here
 * writes a window pose, a root transform or a surface size.
 */
@Composable
private fun FocusMemberEditor(scene: ImmersiveScene, member: ShellTaskMember) {
    val facts = scene.shell.facts(member.id) ?: return
    val sizing = facts.sizing
    val colors = workspaceComponentColors()
    val halfWidth = ShellDesktopDefaults.FOCUS_WIDTH_M / 2
    val halfHeight = ShellDesktopDefaults.FOCUS_HEIGHT_M / 2
    fun move(xM: Double, yM: Double) =
        scene.shell.request(ShellDesktopCommand.MoveFocusMember(member.id, xM, yM))
    fun resize(width: Int, height: Int) =
        scene.shell.request(ShellDesktopCommand.ResizeFocusMember(member.id, width, height))
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        Text(stringResource(R.string.desktop_focus_edit), style = PicoTheme.typography.bodySmall,
            color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(stringResource(R.string.desktop_focus_position, member.xM, member.yM) + " · " +
            stringResource(R.string.desktop_focus_size, sizing.width, sizing.height),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_focus_left, { move(member.xM - FOCUS_MOVE_STEP_M, member.yM) },
                Modifier.weight(1f), enabled = abs(member.xM - FOCUS_MOVE_STEP_M) <= halfWidth)
            DesktopButton(R.string.desktop_focus_right, { move(member.xM + FOCUS_MOVE_STEP_M, member.yM) },
                Modifier.weight(1f), enabled = abs(member.xM + FOCUS_MOVE_STEP_M) <= halfWidth)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_focus_up, { move(member.xM, member.yM + FOCUS_MOVE_STEP_M) },
                Modifier.weight(1f), enabled = abs(member.yM + FOCUS_MOVE_STEP_M) <= halfHeight)
            DesktopButton(R.string.desktop_focus_down, { move(member.xM, member.yM - FOCUS_MOVE_STEP_M) },
                Modifier.weight(1f), enabled = abs(member.yM - FOCUS_MOVE_STEP_M) <= halfHeight)
        }
        // A fixed axis reports min == max after normalization, so both directions disable themselves.
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_focus_width_minus, { resize(sizing.width - FOCUS_SIZE_STEP_PX, sizing.height) },
                Modifier.weight(1f), enabled = sizing.width - FOCUS_SIZE_STEP_PX >= sizing.minWidth)
            DesktopButton(R.string.desktop_focus_width_plus, { resize(sizing.width + FOCUS_SIZE_STEP_PX, sizing.height) },
                Modifier.weight(1f), enabled = sizing.width + FOCUS_SIZE_STEP_PX <= sizing.maxWidth)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_focus_height_minus, { resize(sizing.width, sizing.height - FOCUS_SIZE_STEP_PX) },
                Modifier.weight(1f), enabled = sizing.height - FOCUS_SIZE_STEP_PX >= sizing.minHeight)
            DesktopButton(R.string.desktop_focus_height_plus, { resize(sizing.width, sizing.height + FOCUS_SIZE_STEP_PX) },
                Modifier.weight(1f), enabled = sizing.height + FOCUS_SIZE_STEP_PX <= sizing.maxHeight)
        }
        if (sizing.minWidth == sizing.maxWidth || sizing.minHeight == sizing.maxHeight) Text(
            stringResource(R.string.desktop_focus_fixed_axis), style = PicoTheme.typography.bodySmall,
            color = colors.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Mode entry plus an explicit scope sentence: local selection or the whole managed desktop. */
@Composable
internal fun DesktopModeChooser(
    scene: ImmersiveScene,
    state: ShellDesktopSnapshot,
    selection: Set<WindowId>,
) {
    val colors = workspaceComponentColors()
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            ShellDesktopMode.entries.forEach { mode ->
                Button(
                    colors = shellDockSelectedColors(state.mode == mode),
                    onClick = {
                        if(state.mode==ShellDesktopMode.FREEFORM && mode==ShellDesktopMode.FOCUS)
                            scene.shell.organizeSelection(mode,selection.toList())
                        else scene.shell.request(ShellDesktopCommand.SwitchMode(
                            mode, if (state.mode == ShellDesktopMode.FREEFORM) selection.toList() else emptyList()))
                    },
                    modifier = Modifier.weight(1f),
                    size = ButtonDefaults.Small,
                    contentPadding = PaddingValues(horizontal = 4.dp),
                ) {
                    Text(stringResource(mode.productNameRes()), style = PicoTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Text(
            if (state.mode == ShellDesktopMode.FREEFORM) stringResource(R.string.desktop_scope_local)
            else stringResource(R.string.desktop_scope_global, state.membership.size),
            style = PicoTheme.typography.bodySmall,
            color = colors.labelSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Preview counts, queued acceptance and the real rejection reason stay visible above the list. */
@Composable
internal fun DesktopStatus(
    scene: ImmersiveScene,
    phase: ShellTransitionPhase,
    result: ShellCommandResult,
    preview: Pair<Long, ShellDesktopPlan>?,
    focusWindow: WindowId? = null,
    onApplied: (() -> Unit)? = null,
) {
    val colors = workspaceComponentColors()
    if (preview != null) {
        Text(stringResource(R.string.desktop_preview_detail, preview.second.affected.size, shellPreviewResizeCount(scene, preview.second)),
            style = PicoTheme.typography.bodySmall, color = colors.labelPrimary, maxLines = 1,
            overflow = TextOverflow.Ellipsis)
        // The pending plan's real pixels stay visibly separate from the currently accepted ones.
        val planned = focusWindow?.let(preview.second.windows::get)
        val actual = focusWindow?.let { scene.shell.facts(it)?.sizing }
        if (planned != null && actual != null &&
            (planned.size.width != actual.width || planned.size.height != actual.height))
            Text(stringResource(R.string.desktop_focus_planned_size, planned.size.width, planned.size.height) + " · " +
                stringResource(R.string.desktop_focus_size, actual.width, actual.height),
                style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_apply, {
                val applied = scene.shell.applyPreview()
                if (applied is ShellCommandResult.Accepted) onApplied?.invoke()
            }, Modifier.weight(1f), primary = true)
            DesktopButton(R.string.desktop_cancel, { scene.shell.cancelPreview() }, Modifier.weight(1f))
        }
    }
    when (result) {
        is ShellCommandResult.Rejected -> Text(
            if (result.windows.isEmpty()) stringResource(result.reason.labelRes())
            else stringResource(result.reason.labelRes()) + " · " + stringResource(R.string.desktop_affected, result.windows.size),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
        else -> Unit
    }
    if (phase != ShellTransitionPhase.IDLE) Text(
        stringResource(R.string.desktop_phase, stringResource(phase.labelRes())),
        style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1,
        overflow = TextOverflow.Ellipsis)
}

/** Every affected window of the pending plan, not a truncated sample. */
internal fun LazyListScope.desktopPreviewWindowItems(scene: ImmersiveScene, plan: ShellDesktopPlan) {
    items(plan.affected.toList(), key = { "preview-window-${it.raw}" }) { id ->
        val colors = workspaceComponentColors()
        val fallback = stringResource(R.string.model_application_window)
        val planned = plan.windows[id]
        val actual = scene.shell.facts(id)?.sizing
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(shellWindowTitle(scene, id, fallback), Modifier.weight(1f),
                style = PicoTheme.typography.bodyMedium, color = colors.labelPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Column(horizontalAlignment = Alignment.End) {
                if (planned != null) Text(
                    stringResource(R.string.desktop_focus_planned_size, planned.size.width, planned.size.height),
                    style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                if (actual != null) Text(stringResource(R.string.desktop_focus_size, actual.width, actual.height),
                    style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** One bounded preview page: title row plus every affected window in a single scroll. */
@Composable
private fun DesktopPreviewPage(scene: ImmersiveScene, plan: ShellDesktopPlan, modifier: Modifier) {
    val colors = workspaceComponentColors()
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        item("preview-title") {
            Text(stringResource(R.string.desktop_preview_title) + " · " +
                stringResource(plan.topology.mode.productNameRes()),
                style = PicoTheme.typography.bodySmall, color = colors.labelPrimary, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        desktopPreviewWindowItems(scene, plan)
    }
}

private sealed interface DesktopIndexEntry {
    data class Workspace(val row: ShellDesktopRow, val index: Int, val active: Boolean) : DesktopIndexEntry
    data class Column(val row: ShellDesktopRow, val column: ShellColumn, val index: Int) : DesktopIndexEntry
    data class Member(val id: WindowId, val row: ShellDesktopRow, val column: ShellColumn, val order: Int) : DesktopIndexEntry
    data class TaskHeader(val task: ShellTask, val index: Int, val active: Boolean) : DesktopIndexEntry
    data class TaskMember(val id: WindowId, val active: Boolean) : DesktopIndexEntry
    data class FreeWindow(val id: WindowId) : DesktopIndexEntry
}

/** Registry is the only source: parked and minimized business windows never disappear. */
@Composable
private fun FreeOrganize(
    scene: ImmersiveScene,
    selected: Set<WindowId>,
    toggle: (WindowId, Boolean) -> Unit,
    modifier: Modifier,
) {
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val colors = workspaceComponentColors()
    val fallback = stringResource(R.string.model_application_window)
    val candidates = records.keys.filter { records[it]?.parentId == PARENT_ID_MAIN }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        item("free-hint") {
            Text(stringResource(R.string.desktop_select_windows), style = PicoTheme.typography.bodySmall,
                color = colors.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (candidates.isEmpty()) item("desktop-empty") {
            Text(stringResource(R.string.desktop_no_windows), style = PicoTheme.typography.bodySmall,
                color = colors.labelSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        items(candidates, key = { "desktop-free-${it.raw}" }) { id ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                WorkspaceCheckbox(checked = id in selected, onCheckedChange = { toggle(id, it) })
                Text(modelWindowTitle(records, id, fallback), Modifier.weight(1f), style = PicoTheme.typography.bodyMedium,
                    color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(desktopWindowState(scene, id, records), style = PicoTheme.typography.bodySmall,
                    color = colors.labelSecondary, maxLines = 1)
            }
        }
        if (selected.isNotEmpty()) {
            item("free-organize-boundless") {
                DesktopScopeAction(R.string.desktop_mode_boundless,
                    stringResource(R.string.desktop_scope_local),
                    { scene.shell.organizeSelection(ShellDesktopMode.TILED, selected.toList()) })
            }
            item("free-organize-focus") {
                DesktopScopeAction(R.string.desktop_create_focus_task,
                    stringResource(R.string.desktop_scope_create_task),
                    { scene.shell.organizeSelection(ShellDesktopMode.FOCUS, selected.toList()) },
                    primary = true)
            }
        }
    }
}

@Composable
internal fun desktopWindowState(scene: ImmersiveScene, id: WindowId, records: Map<WindowId, WindowRecord>): String {
    val window = scene.windows[id]
    if (window == null && scene.shell.residency.state(id) == ShellResidencyState.PARKED) return stringResource(R.string.desktop_parked)
    if (window?.minimized == true) return stringResource(R.string.desktop_minimized)
    if (window?.resizePhase == ModelResizeMotion.Phase.FAILED) return stringResource(R.string.desktop_waiting_frame)
    if (records[id]?.contentReady == false) return stringResource(R.string.desktop_waiting_frame)
    return stringResource(R.string.desktop_visible)
}

/** One group of context buttons: workspaces in TILED, tasks in FOCUS; FREEFORM never shows it. */
internal fun desktopContextLabel(mode: ShellDesktopMode, previous: Boolean): Int = when (mode) {
    ShellDesktopMode.TILED -> if (previous) R.string.desktop_prev_workspace else R.string.desktop_next_workspace
    ShellDesktopMode.FOCUS -> if (previous) R.string.desktop_prev_task else R.string.desktop_next_task
    ShellDesktopMode.FREEFORM -> if (previous) R.string.desktop_prev_task else R.string.desktop_next_task
}

/**
 * Shared navigation as list rows: two readable buttons per row, plus the sentence that names what
 * the context buttons switch in the active strategy.
 */
internal fun LazyListScope.desktopNavigationItems(scene: ImmersiveScene, state: ShellDesktopSnapshot) {
    if (state.mode == ShellDesktopMode.FREEFORM) return
    item("nav-scope") {
        val colors = workspaceComponentColors()
        Text(stringResource(
            if (state.mode == ShellDesktopMode.TILED) R.string.desktop_nav_scope_tiled
            else R.string.desktop_nav_scope_focus),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 2,
            overflow = TextOverflow.Ellipsis)
    }
    item("nav-prev") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_prev_window,
                { scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_WINDOW)) }, Modifier.weight(1f))
            DesktopButton(R.string.desktop_next_window,
                { scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_WINDOW)) }, Modifier.weight(1f))
        }
    }
    item("nav-context") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(desktopContextLabel(state.mode, true),
                { scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.PREVIOUS_CONTEXT)) }, Modifier.weight(1f))
            DesktopButton(desktopContextLabel(state.mode, false),
                { scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.NEXT_CONTEXT)) }, Modifier.weight(1f))
        }
    }
    item("nav-view") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_overview,
                { scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.OVERVIEW)) }, Modifier.weight(1f))
            DesktopButton(R.string.desktop_center,
                { scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.CENTER)) }, Modifier.weight(1f))
        }
    }
    item("nav-place") {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_relocate,
                { scene.shell.request(ShellDesktopCommand.Navigate(DesktopAction.RELOCATE)) }, Modifier.weight(1f))
            DesktopButton(if (state.arranging) R.string.desktop_finish_arrange else R.string.desktop_start_arrange,
                { scene.shell.request(ShellDesktopCommand.Arrange(!state.arranging)) }, Modifier.weight(1f),
                primary = state.arranging)
        }
    }
}

@Composable
private fun TiledIndex(
    scene: ImmersiveScene,
    state: ShellDesktopSnapshot,
    records: Map<WindowId, WindowRecord>,
    modifier: Modifier,
) {
    val colors = workspaceComponentColors()
    val fallback = stringResource(R.string.model_application_window)
    val entries = remember(state) { buildList {
        state.rows.forEachIndexed { rowIndex, row ->
            add(DesktopIndexEntry.Workspace(row, rowIndex, row.id == state.activeRow))
            row.columns.forEachIndexed { columnIndex, column ->
                add(DesktopIndexEntry.Column(row, column, columnIndex))
                column.members.forEachIndexed { memberIndex, slot ->
                    add(DesktopIndexEntry.Member(slot.id, row, column, memberIndex))
                }
            }
        }
    } }
    var target by remember { mutableStateOf<WindowId?>(null) }
    val targetMember = entries.filterIsInstance<DesktopIndexEntry.Member>().firstOrNull { it.id == target }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        items(entries, key = {
            when (it) {
                is DesktopIndexEntry.Workspace -> "workspace-${it.row.id.raw}"
                is DesktopIndexEntry.Column -> "column-${it.column.id.raw}"
                is DesktopIndexEntry.Member -> "member-${it.id.raw}"
                else -> "other"
            }
        }) { entry ->
            when (entry) {
                is DesktopIndexEntry.Workspace -> Text(
                    stringResource(R.string.desktop_workspace, entry.index + 1) + " · " +
                        stringResource(R.string.desktop_columns, entry.row.columns.size) + " · " +
                        stringResource(R.string.desktop_member_count, entry.row.columns.sumOf { it.members.size }),
                    style = PicoTheme.typography.bodySmall,
                    color = if (entry.active) colors.labelPrimary else colors.labelSecondary,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                is DesktopIndexEntry.Column -> Column(
                    Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(stringResource(R.string.desktop_column, entry.index + 1) + " · " +
                        stringResource(R.string.desktop_column_width, entry.column.widthCells),
                        style = PicoTheme.typography.bodySmall, color = colors.labelSecondary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (state.arranging) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            DesktopButton(R.string.desktop_column_left, {
                                scene.shell.request(ShellDesktopCommand.ReorderColumn(entry.row.id, entry.column.id, entry.index - 1))
                            }, Modifier.weight(1f), enabled = entry.index > 0)
                            DesktopButton(R.string.desktop_column_right, {
                                scene.shell.request(ShellDesktopCommand.ReorderColumn(entry.row.id, entry.column.id, entry.index + 1))
                            }, Modifier.weight(1f), enabled = entry.index < entry.row.columns.lastIndex)
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            val narrower = scene.shell.nextColumnWidth(entry.row.id, entry.column.id, -1)
                            val wider = scene.shell.nextColumnWidth(entry.row.id, entry.column.id, 1)
                            DesktopButton(R.string.desktop_narrower, {
                                narrower?.let { scene.shell.request(ShellDesktopCommand.ResizeColumn(entry.row.id, entry.column.id, it)) }
                            }, Modifier.weight(1f), enabled = narrower != null)
                            DesktopButton(R.string.desktop_wider, {
                                wider?.let { scene.shell.request(ShellDesktopCommand.ResizeColumn(entry.row.id, entry.column.id, it)) }
                            }, Modifier.weight(1f), enabled = wider != null)
                        }
                    }
                }
                is DesktopIndexEntry.Member -> Column(
                    Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Button(colors = shellDockSelectedColors(target == entry.id), onClick = { target = entry.id },
                        modifier = Modifier.fillMaxWidth(), size = ButtonDefaults.Small,
                        contentPadding = PaddingValues(horizontal = 6.dp)) {
                        Text(modelWindowTitle(records, entry.id, fallback), style = PicoTheme.typography.bodyMedium,
                            color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.arranging && target == entry.id) {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                            val shorter = scene.shell.nextMemberHeight(entry.id, -1)
                            val taller = scene.shell.nextMemberHeight(entry.id, 1)
                            DesktopButton(R.string.desktop_shorter, {
                                shorter?.let { scene.shell.request(ShellDesktopCommand.ResizeMember(entry.id, it)) }
                            }, Modifier.weight(1f), enabled = shorter != null)
                            DesktopButton(R.string.desktop_taller, {
                                taller?.let { scene.shell.request(ShellDesktopCommand.ResizeMember(entry.id, it)) }
                            }, Modifier.weight(1f), enabled = taller != null)
                        }
                    }
                }
                else -> Unit
            }
        }
        if (state.arranging && targetMember != null) {
            item("tiled-target-actions") {
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                        DesktopButton(R.string.desktop_move_up, {
                            scene.shell.request(ShellDesktopCommand.Move(listOf(targetMember.id),
                                ShellDestination.Workspace(targetMember.row.id, targetMember.column.id, targetMember.order - 1)))
                        }, Modifier.weight(1f), enabled = targetMember.order > 0)
                        DesktopButton(R.string.desktop_move_down, {
                            scene.shell.request(ShellDesktopCommand.Move(listOf(targetMember.id),
                                ShellDestination.Workspace(targetMember.row.id, targetMember.column.id, targetMember.order + 1)))
                        }, Modifier.weight(1f), enabled = targetMember.order < targetMember.column.members.lastIndex)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                        DesktopButton(R.string.desktop_new_column, {
                            scene.shell.request(ShellDesktopCommand.Move(listOf(targetMember.id),
                                ShellDestination.Workspace(targetMember.row.id, null, targetMember.row.columns.indexOfFirst { it.id == targetMember.column.id } + 1)))
                        }, Modifier.weight(1f))
                        DesktopButton(R.string.desktop_remove_free, {
                            scene.shell.request(ShellDesktopCommand.Remove(listOf(targetMember.id)))
                        }, Modifier.weight(1f), primary = true)
                    }
                    val columnIndex = targetMember.row.columns.indexOfFirst { it.id == targetMember.column.id }
                    val previousColumn = targetMember.row.columns.getOrNull(columnIndex - 1)
                    val nextColumn = targetMember.row.columns.getOrNull(columnIndex + 1)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                        DesktopButton(R.string.desktop_insert_prev_column, {
                            previousColumn?.let {
                                scene.shell.request(ShellDesktopCommand.Move(listOf(targetMember.id),
                                    ShellDestination.Workspace(targetMember.row.id, it.id)))
                            }
                        }, Modifier.weight(1f), enabled = previousColumn != null)
                        DesktopButton(R.string.desktop_insert_next_column, {
                            nextColumn?.let {
                                scene.shell.request(ShellDesktopCommand.Move(listOf(targetMember.id),
                                    ShellDestination.Workspace(targetMember.row.id, it.id)))
                            }
                        }, Modifier.weight(1f), enabled = nextColumn != null)
                    }
                    DesktopButton(R.string.desktop_move_new_workspace, {
                        scene.shell.request(ShellDesktopCommand.Move(listOf(targetMember.id), ShellDestination.Workspace(null)))
                    }, Modifier.fillMaxWidth())
                }
            }
            // Every other workspace is its own reachable row, not a truncated pair.
            state.rows.filterNot { it.id == targetMember.row.id }.forEach { row ->
                item("tiled-target-workspace-${row.id.raw}") {
                    DesktopLabelButton(
                        stringResource(R.string.desktop_workspace, state.rows.indexOfFirst { it.id == row.id } + 1),
                        {
                            scene.shell.request(ShellDesktopCommand.Move(listOf(targetMember.id),
                                ShellDestination.Workspace(row.id)))
                        }, Modifier.fillMaxWidth())
                }
            }
        }
        desktopNavigationItems(scene, state)
    }
}

@Composable
private fun FocusIndex(
    scene: ImmersiveScene,
    state: ShellDesktopSnapshot,
    records: Map<WindowId, WindowRecord>,
    selected: Set<WindowId>,
    toggle: (WindowId, Boolean) -> Unit,
    target: WindowId?,
    onTarget: (WindowId) -> Unit,
    modifier: Modifier,
) {
    val colors = workspaceComponentColors()
    val fallback = stringResource(R.string.model_application_window)
    val activeTask = state.tasks.firstOrNull { it.id == state.activeTask }
    // The hoisted target is only a UI affordance: it never becomes a second desktop source and it
    // survives the Preview→Apply round trip so repeated 64px/0.1m steps stay one tap apart.
    val editMember = activeTask?.members?.firstOrNull { it.id == target }
    val entries = remember(state, records) { buildList {
        state.tasks.forEachIndexed { taskIndex, task ->
            val active = task.id == state.activeTask
            add(DesktopIndexEntry.TaskHeader(task, taskIndex, active))
            task.members.forEach { add(DesktopIndexEntry.TaskMember(it.id, active)) }
        }
        val managed = state.membership.keys
        records.keys.filter { it !in managed && records[it]?.parentId == PARENT_ID_MAIN }
            .forEach { add(DesktopIndexEntry.FreeWindow(it)) }
    } }
    LazyColumn(modifier, verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        items(entries, key = {
            when (it) {
                is DesktopIndexEntry.TaskHeader -> "task-${it.task.id.raw}"
                is DesktopIndexEntry.TaskMember -> "task-member-${it.id.raw}"
                is DesktopIndexEntry.FreeWindow -> "free-${it.id.raw}"
                else -> "other"
            }
        }) { entry ->
            when (entry) {
                is DesktopIndexEntry.TaskHeader -> Button(
                    colors = shellDockSelectedColors(entry.active),
                    onClick = { entry.task.members.firstOrNull()?.let { scene.shell.request(ShellDesktopCommand.Select(it.id)) } },
                    modifier = Modifier.fillMaxWidth(), size = ButtonDefaults.Small,
                    contentPadding = ShellDockAppearance.RowActionPadding) {
                    Text("▣ " + stringResource(R.string.desktop_task, entry.index + 1) + " · " +
                        stringResource(R.string.desktop_member_count, entry.task.members.size),
                        Modifier.weight(1f), style = PicoTheme.typography.bodySmall,
                        color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    entry.task.members.firstOrNull()?.let {
                        Text(modelWindowTitle(records, it.id, fallback), style = PicoTheme.typography.bodySmall,
                            color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                is DesktopIndexEntry.TaskMember -> Column(
                    Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        WorkspaceCheckbox(checked = entry.id in selected, onCheckedChange = { toggle(entry.id, it) })
                        // Only the active task exposes editing; background cards stay read-only index rows.
                        if (entry.active) Button(
                            colors = shellDockSelectedColors(target == entry.id),
                            onClick = { onTarget(entry.id) },
                            modifier = Modifier.weight(1f), size = ButtonDefaults.Small,
                            contentPadding = PaddingValues(horizontal = 6.dp)) {
                            Text(modelWindowTitle(records, entry.id, fallback), style = PicoTheme.typography.bodyMedium,
                                color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        } else Text(modelWindowTitle(records, entry.id, fallback), Modifier.weight(1f),
                            style = PicoTheme.typography.bodyMedium, color = colors.labelPrimary,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (state.arranging) Row(Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        DesktopButton(R.string.desktop_minimize,
                            { scene.shell.request(ShellDesktopCommand.Minimize(entry.id)) }, Modifier.weight(1f))
                        DesktopButton(R.string.desktop_close_window,
                            { scene.closeWindow(entry.id) }, Modifier.weight(1f))
                    }
                }
                is DesktopIndexEntry.FreeWindow -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    WorkspaceCheckbox(checked = entry.id in selected, onCheckedChange = { toggle(entry.id, it) })
                    Text(modelWindowTitle(records, entry.id, fallback), Modifier.weight(1f), style = PicoTheme.typography.bodyMedium,
                        color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(stringResource(R.string.desktop_free_window), style = PicoTheme.typography.bodySmall,
                        color = colors.labelSecondary, maxLines = 1)
                }
                else -> Unit
            }
        }
        // The active member editor is one list row, so it can never squeeze the index to zero.
        if (editMember != null) item("focus-editor") { FocusMemberEditor(scene, editMember) }
        if (selected.isNotEmpty()) {
            item("focus-create-task") {
                DesktopScopeAction(R.string.desktop_create_focus_task,
                    stringResource(R.string.desktop_scope_create_task),
                    { scene.shell.organizeSelection(ShellDesktopMode.FOCUS, selected.toList()) })
            }
            if (state.activeTask != null) item("focus-add-current-task") {
                DesktopScopeAction(R.string.desktop_add_current_task, null,
                    { scene.shell.addToCurrentTask(selected.toList()) })
            }
            item("focus-remove-free") {
                DesktopButton(R.string.desktop_remove_free,
                    { scene.shell.request(ShellDesktopCommand.Remove(selected.toList())) },
                    Modifier.fillMaxWidth())
            }
            // Every other task is one explicit destination row.
            state.tasks.filterNot { it.id == state.activeTask }.forEach { task ->
                item("focus-move-task-${task.id.raw}") {
                    DesktopLabelButton(
                        stringResource(R.string.desktop_task, state.tasks.indexOfFirst { it.id == task.id } + 1),
                        { scene.shell.request(ShellDesktopCommand.MergeTask(selected.toList(), task.id)) },
                        Modifier.fillMaxWidth())
                }
            }
        }
        state.activeTask?.let { task ->
            item("focus-dissolve") {
                DesktopButton(R.string.desktop_dissolve_task, {
                    scene.shell.request(ShellDesktopCommand.DissolveTask(task))
                }, Modifier.fillMaxWidth())
            }
        }
        desktopNavigationItems(scene, state)
    }
}

/**
 * Task mode of the persistent workbench. Every page is one bounded [LazyColumn]; the selection is
 * the shared stage owner supplied by the dock, never a second local set. There is no thumbnail
 * Surface and no second manager.
 */
@Composable
internal fun ShellDesktopControls(
    scene: ImmersiveScene,
    selected: Set<WindowId>,
    onToggle: (WindowId, Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val preview = scene.shell.preview
    val result = scene.shell.result
    val phase by scene.shell.transitions.phases.collectAsStateWithLifecycle()
    // The pending plan, rejection and transition phase all change this page's pixels; the dock
    // raster only redraws when its own frame is requested.
    ModelPresentationFrame(state.revision, preview?.first, result, phase, selected)
    var editTarget by remember { mutableStateOf<WindowId?>(null) }
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        DesktopModeChooser(scene, state, selected)
        if (selected.isNotEmpty()) Text(stringResource(R.string.desktop_selected, selected.size),
            style = PicoTheme.typography.bodySmall, color = workspaceComponentColors().labelSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        DesktopStatus(scene, phase, result, preview, editTarget)
        if (preview != null) {
            DesktopPreviewPage(scene, preview.second, Modifier.fillMaxWidth().weight(1f))
        } else when (state.mode) {
            ShellDesktopMode.FREEFORM -> FreeOrganize(scene, selected, onToggle,
                Modifier.fillMaxWidth().weight(1f))
            ShellDesktopMode.TILED -> TiledIndex(scene, state, records,
                Modifier.fillMaxWidth().weight(1f))
            ShellDesktopMode.FOCUS -> FocusIndex(scene, state, records, selected, onToggle, editTarget,
                { editTarget = it }, Modifier.fillMaxWidth().weight(1f))
        }
    }
}

/** Window-local entry: the same commands, with an explicit global-scope sentence for managed members. */
@Composable
internal fun ShellDesktopWindowMenu(scene: ImmersiveScene, window: ModelWindow, onDismiss: () -> Unit) {
    val state by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val preview = scene.shell.preview
    val result = scene.shell.result
    val phase by scene.shell.transitions.phases.collectAsStateWithLifecycle()
    val colors = workspaceComponentColors()
    val managed = window.id in state.membership
    val initiallyManaged = remember { managed }
    // Applying a layout changes this window's role; the old free-window menu must not float on.
    LaunchedEffect(managed) { if (managed && !initiallyManaged) onDismiss() }
    // This menu is the single local confirmation surface: a preview keeps it open and adds the
    // pending plan plus Apply/Cancel here, instead of closing and moving the decision elsewhere.
    ModelPresentationFrame(preview?.first, result, phase)
    val membership = state.membership[window.id]
    // Only the active Focus task may edit position/size; a background task member keeps its own card.
    val focusMember = if (state.mode == ShellDesktopMode.FOCUS)
        state.tasks.firstOrNull { it.id == state.activeTask }?.members?.firstOrNull { it.id == window.id } else null
    // design-style: opaque-root — bounded Full attachment, using the existing panel surface.
    Column(Modifier.width(340.dp).workspacePanelBackground(RoundedCornerShape(ShellDockAppearance.RootCorner))
        .padding(ShellDockAppearance.RootPadding),
        verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.ListGap)) {
        Text(stringResource(R.string.desktop_menu_title, stringResource(state.mode.productNameRes())),
            style = PicoTheme.typography.titleSmall, color = colors.labelPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(if (managed) stringResource(R.string.desktop_scope_global, state.membership.size)
            else stringResource(R.string.desktop_scope_local),
            style = PicoTheme.typography.bodySmall, color = colors.labelSecondary, maxLines = 2)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            ShellDesktopMode.entries.filter { it != state.mode }.forEach { mode ->
                Button(colors = shellDockQuietButtonColors(), onClick = {
                    scene.shell.request(ShellDesktopCommand.SwitchMode(
                        mode, if (state.mode == ShellDesktopMode.FREEFORM) listOf(window.id) else emptyList()))
                }, modifier = Modifier.weight(1f),
                    size = ButtonDefaults.Small, contentPadding = PaddingValues(horizontal = 4.dp)) {
                    Text(stringResource(mode.productNameRes()), style = PicoTheme.typography.labelMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // The pending plan and its single Apply/Cancel stay in this menu, right under the mode row,
        // so choosing a mode never removes the only visible way to confirm it.
        DesktopStatus(scene, phase, result, preview, focusMember?.id) { onDismiss() }
        if (managed) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                DesktopButton(R.string.desktop_remove_free, {
                    scene.shell.request(ShellDesktopCommand.Remove(listOf(window.id)))
                }, Modifier.weight(1f))
                DesktopButton(R.string.desktop_minimize, {
                    scene.shell.request(ShellDesktopCommand.Minimize(window.id))
                }, Modifier.weight(1f))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                when (membership) {
                    is ShellMembership.Tiled -> {
                        DesktopButton(R.string.desktop_new_column, {
                            scene.shell.request(ShellDesktopCommand.Move(listOf(window.id),
                                ShellDestination.Workspace(membership.workspace, null)))
                        }, Modifier.weight(1f))
                        DesktopButton(R.string.desktop_move_new_workspace, {
                            scene.shell.request(ShellDesktopCommand.Move(listOf(window.id), ShellDestination.Workspace(null)))
                        }, Modifier.weight(1f))
                    }
                    is ShellMembership.Focus -> {
                        DesktopButton(R.string.desktop_new_task, {
                            scene.shell.organizeSelection(ShellDesktopMode.FOCUS, listOf(window.id))
                        }, Modifier.weight(1f))
                        DesktopButton(R.string.desktop_move_task, {
                            scene.shell.request(ShellDesktopCommand.Move(listOf(window.id), ShellDestination.Task(null)))
                        }, Modifier.weight(1f))
                    }
                    null -> Unit
                }
            }
        } else {
            when (state.mode) {
                ShellDesktopMode.TILED -> {
                    val row = state.activeRow
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                        DesktopButton(R.string.desktop_join_workspace, {
                            scene.shell.request(ShellDesktopCommand.Join(listOf(window.id), ShellDestination.Workspace(row)))
                        }, Modifier.weight(1f))
                        DesktopButton(R.string.desktop_join_new_workspace, {
                            scene.shell.request(ShellDesktopCommand.Join(listOf(window.id), ShellDestination.Workspace(null)))
                        }, Modifier.weight(1f))
                    }
                }
                ShellDesktopMode.FOCUS -> {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                        DesktopButton(R.string.desktop_add_current_task, {
                            scene.shell.addToCurrentTask(listOf(window.id))
                        }, Modifier.weight(1f))
                        DesktopButton(R.string.desktop_join_new_task, {
                            scene.shell.organizeSelection(ShellDesktopMode.FOCUS, listOf(window.id))
                        }, Modifier.weight(1f))
                    }
                }
                ShellDesktopMode.FREEFORM -> Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                    DesktopButton(R.string.desktop_join_workspace, {
                        scene.shell.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.TILED, listOf(window.id)))
                    }, Modifier.weight(1f))
                    DesktopButton(R.string.desktop_join_task, {
                        scene.shell.request(ShellDesktopCommand.SwitchMode(ShellDesktopMode.FOCUS, listOf(window.id)))
                    }, Modifier.weight(1f))
                }
            }
        }
        if (focusMember != null) FocusMemberEditor(scene, focusMember)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
            DesktopButton(R.string.desktop_close_window, {
                scene.closeWindow(window.id)
                onDismiss()
            }, Modifier.weight(1f))
            DesktopButton(R.string.desktop_cancel, onDismiss, Modifier.weight(1f), primary = true)
        }
    }
}
