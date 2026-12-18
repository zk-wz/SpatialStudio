package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

internal fun modelWindowTitle(records: Map<WindowId, WindowRecord>, id: WindowId, fallback: String): String {
    val record = records[id]
    return record?.applicationName?.takeIf { it.isNotBlank() }
        ?: record?.title?.takeIf { it.isNotBlank() }
        ?: fallback
}

internal fun shellWindowTitle(scene: ImmersiveScene, id: WindowId, fallback: String): String =
    modelWindowTitle(scene.host.registry.windows.value, id, fallback)

@Composable
internal fun DesktopButton(
    @StringRes label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    primary: Boolean = false,
) {
    Button(
        colors = if (primary) shellControlPrimaryButtonColors() else shellControlQuietButtonColors(),
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = ButtonDefaults.Small,
        contentPadding = ShellControlAppearance.RowActionPadding,
    ) {
        Text(stringResource(label), style = PicoTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
internal fun ShellWindowSelectionRow(
    title: String,
    detail: String?,
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ShellControlAppearance.SectionGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WorkspaceCheckbox(checked = selected, onCheckedChange = onSelectedChange, enabled = enabled,
            colors = com.pico.spatial.ui.design.CheckBoxDefaults.checkboxColors().copy(
                backgroundColor = Color.White, contentColor = Color.Black, borderColor = Color.White))
        Column(Modifier.weight(1f)) {
            Text(title, style = PicoTheme.typography.bodyMedium, color = Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = PicoTheme.typography.bodySmall,
                color = Color.White.copy(alpha = .84f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
}

/** Content-motion directions; row indices advance when the visible band moves upward. */
internal enum class ShellOperation(val label: Int, val keyCode: Int, val action: DesktopAction) {
    ROTATE_LEFT(R.string.desktop_rotate_left, KeyEvent.KEYCODE_DPAD_LEFT, DesktopAction.NEXT_WINDOW),
    ROTATE_RIGHT(R.string.desktop_rotate_right, KeyEvent.KEYCODE_DPAD_RIGHT, DesktopAction.PREVIOUS_WINDOW),
    MOVE_UP(R.string.desktop_move_up, KeyEvent.KEYCODE_DPAD_UP, DesktopAction.NEXT_CONTEXT),
    MOVE_DOWN(R.string.desktop_move_down, KeyEvent.KEYCODE_DPAD_DOWN, DesktopAction.PREVIOUS_CONTEXT);

    // Buttons and keys select a destination. Swipes still move the content.
    fun targetAction(mode: ShellDesktopMode): DesktopAction? = when (mode) {
        ShellDesktopMode.TILED -> when (this) {
            ROTATE_LEFT -> DesktopAction.PREVIOUS_WINDOW
            ROTATE_RIGHT -> DesktopAction.NEXT_WINDOW
            MOVE_UP -> DesktopAction.PREVIOUS_CONTEXT
            MOVE_DOWN -> DesktopAction.NEXT_CONTEXT
        }
        ShellDesktopMode.CANOPY -> when (this) {
            ROTATE_LEFT -> DesktopAction.PREVIOUS_CONTEXT
            ROTATE_RIGHT -> DesktopAction.NEXT_CONTEXT
            MOVE_UP, MOVE_DOWN -> null
        }
        else -> null
    }
}

internal fun shellRegionOperations(mode: ShellDesktopMode): List<ShellOperation> =
    if (mode == ShellDesktopMode.CANOPY) listOf(ShellOperation.ROTATE_LEFT, ShellOperation.ROTATE_RIGHT)
    else ShellOperation.entries

@Composable
internal fun ShellDirectionalOperations(scene: ImmersiveScene, state: ShellDesktopSnapshot, reducedMotion: Boolean) {
    val canopy = state.mode == ShellDesktopMode.CANOPY
    val operations = shellRegionOperations(state.mode)
    @Composable fun Direction(operation: ShellOperation, modifier: Modifier = Modifier) {
        val rotation = when (operation) {
            ShellOperation.ROTATE_LEFT -> 0f
            ShellOperation.ROTATE_RIGHT -> 180f
            ShellOperation.MOVE_UP -> 90f
            ShellOperation.MOVE_DOWN -> 270f
        }
        val label = if (canopy) {
            if (operation == ShellOperation.ROTATE_LEFT) R.string.desktop_previous_canopy else R.string.desktop_next_canopy
        } else operation.label
        val left = operation == ShellOperation.ROTATE_LEFT
        val action = operation.targetAction(state.mode) ?: operation.action
        val lessonNext=scene.onboarding.managedOperationInput(operation)
        val directionAvailable = when {
            canopy -> state.activeCanopy.adjacent(if (left) -1 else 1) != null
            action == DesktopAction.PREVIOUS_CONTEXT -> state.adjacentTrack(-1) != null
            action == DesktopAction.NEXT_CONTEXT -> state.adjacentTrack(1) != null
            else -> true
        }
        val enabled = (scene.acceptsInput || lessonNext) && directionAvailable
        val targetModifier=if(scene.onboarding.active)modifier.onGloballyPositioned {
            scene.onboarding.recordManagedDirectionBounds(operation,it.boundsInRoot())
        } else modifier
        NavigationRailButton(stringResource(label), R.drawable.ic_workspace_back,
            targetModifier.size(if(canopy) 42.dp else 36.dp).rotate(rotation), enabled, null,
            if (enabled) 1f else .42f, reducedMotion, if(canopy) 26.dp else 24.dp) {
            when {
                scene.onboarding.active -> scene.onboarding.clickManagedOperation(operation)
                state.mode == ShellDesktopMode.TILED -> scene.shell.enqueue(action)
                else -> scene.shell.request(ShellDesktopCommand.Navigate(action))
            }
        }
    }
    if (ShellOperation.MOVE_UP in operations) {
        // Equal 36dp centre-to-centre offsets on both axes, with non-overlapping button bounds.
        Box(Modifier.fillMaxWidth().onGloballyPositioned {
            scene.region.setNavigationBand(it.boundsInRoot())
        }, contentAlignment = Alignment.Center) {
            Box(Modifier.size(108.dp)) {
                Direction(ShellOperation.MOVE_UP, Modifier.align(Alignment.TopCenter))
                Direction(ShellOperation.ROTATE_LEFT, Modifier.align(Alignment.CenterStart))
                Direction(ShellOperation.ROTATE_RIGHT, Modifier.align(Alignment.CenterEnd))
                Direction(ShellOperation.MOVE_DOWN, Modifier.align(Alignment.BottomCenter))
                state.activeRow?.let { row ->
                    Text(row.raw.toString(), Modifier.align(Alignment.Center),
                        style = PicoTheme.typography.bodyMedium, color = Color.White)
                }
            }
        }
    } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(22.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically) {
        Direction(ShellOperation.ROTATE_LEFT)
        Text("${state.activeCanopy.ordinal + 1}/${ShellCanopyWorkspace.entries.size}",
            style = PicoTheme.typography.bodyMedium, color = Color.White)
        Direction(ShellOperation.ROTATE_RIGHT)
    }
}
