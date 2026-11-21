package com.zkwz.spatialstudio.windowhost

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

@StringRes
internal fun ShellDesktopMode.productNameRes(): Int = when (this) {
    ShellDesktopMode.FREEFORM -> R.string.desktop_mode_freeform
    ShellDesktopMode.CANOPY -> R.string.desktop_mode_canopy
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
    ShellPlanRejection.SNAP_GROUP -> R.string.desktop_reject_snap_group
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

@Composable
internal fun ShellWindowSelectionRow(
    title: String,
    detail: String?,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = workspaceComponentColors()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.SectionGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WorkspaceCheckbox(checked = selected, onCheckedChange = onSelectedChange)
        Column(Modifier.weight(1f)) {
            Text(title, style = PicoTheme.typography.bodyMedium, color = colors.labelPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = PicoTheme.typography.bodySmall,
                color = colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

@Composable
internal fun ShellWindowSelectionSummary(count: Int, actions: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.SectionGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(R.string.desktop_selected, count), Modifier.weight(1f),
            style = PicoTheme.typography.bodySmall, color = workspaceComponentColors().labelSecondary,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** One press of a focus size button: real content pixels, never tile cells. */

/** One press of a focus position button, in focus-frame meters. */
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

@Composable
internal fun desktopWindowState(scene: ImmersiveScene, id: WindowId, records: Map<WindowId, WindowRecord>): String {
    val window = scene.windows[id]
    if (window == null && scene.shell.residency.state(id) == ShellResidencyState.PARKED) return stringResource(R.string.desktop_parked)
    if (window?.minimized == true) return stringResource(R.string.desktop_minimized)
    if (window?.resizePhase == ModelResizeMotion.Phase.FAILED) return stringResource(R.string.desktop_waiting_frame)
    if (records[id]?.contentReady == false) return stringResource(R.string.desktop_waiting_frame)
    return stringResource(R.string.desktop_visible)
}

/** Content-motion directions; row indices advance when the visible band moves upward. */
internal enum class ShellOperation(val label: Int, val action: DesktopAction) {
    ROTATE_LEFT(R.string.desktop_rotate_left, DesktopAction.NEXT_WINDOW),
    ROTATE_RIGHT(R.string.desktop_rotate_right, DesktopAction.PREVIOUS_WINDOW),
    MOVE_UP(R.string.desktop_move_up, DesktopAction.NEXT_CONTEXT),
    MOVE_DOWN(R.string.desktop_move_down, DesktopAction.PREVIOUS_CONTEXT),
}

@Composable
internal fun ShellDirectionalOperations(scene: ImmersiveScene) {
    Column(Modifier.fillMaxWidth().onGloballyPositioned { scene.region.setNavigationBand(it.boundsInRoot()) },
        verticalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
        ShellOperation.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellDockAppearance.RowGap)) {
                pair.forEach { operation ->
                    DesktopButton(operation.label, { scene.shell.request(ShellDesktopCommand.Navigate(operation.action)) },
                        Modifier.weight(1f))
                }
            }
        }
    }
}
