package com.zkwz.spatialstudio.windowhost

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
internal fun DesktopLabelButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    Button(
        colors = shellControlQuietButtonColors(),
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        size = ButtonDefaults.Small,
        contentPadding = ShellControlAppearance.RowActionPadding,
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
    navigation: Boolean = false,
    enabled: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = workspaceComponentColors()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ShellControlAppearance.SectionGap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        WorkspaceCheckbox(checked = selected, onCheckedChange = onSelectedChange, enabled = enabled,
            colors = if (navigation) com.pico.spatial.ui.design.CheckBoxDefaults.checkboxColors().copy(
                backgroundColor = Color.White, contentColor = Color.Black, borderColor = Color.White)
            else com.pico.spatial.ui.design.CheckBoxDefaults.checkboxColors())
        Column(Modifier.weight(1f)) {
            Text(title, style = PicoTheme.typography.bodyMedium, color = if (navigation) Color.White else colors.labelPrimary,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (detail != null) Text(detail, style = PicoTheme.typography.bodySmall,
                color = if (navigation) Color.White.copy(alpha = .84f) else colors.labelSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        actions()
    }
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
        verticalArrangement = Arrangement.spacedBy(ShellControlAppearance.RowGap)) {
        ShellOperation.entries.chunked(2).forEach { pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ShellControlAppearance.RowGap)) {
                pair.forEach { operation ->
                    DesktopButton(operation.label, { scene.shell.request(ShellDesktopCommand.Navigate(operation.action)) },
                        Modifier.weight(1f))
                }
            }
        }
    }
}
