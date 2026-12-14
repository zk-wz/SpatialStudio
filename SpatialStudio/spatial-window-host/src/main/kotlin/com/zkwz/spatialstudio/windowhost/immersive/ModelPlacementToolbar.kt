package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

internal object ModelPlacementToolbarLayout {
    private const val paddingDp = ModelWindowChrome.ACTION_PADDING_DP
    private const val columnGapDp = 18
    private const val rowGapDp = 4
    private const val widthDp = 2 * ModelWindowChrome.ACTION_SIZE_DP + columnGapDp + 2 * paddingDp
    private const val heightDp = 2 * ModelWindowChrome.ACTION_SIZE_DP + rowGapDp + 2 * paddingDp
    private const val compactDp = ModelWindowChrome.ACTION_SIZE_DP + 2 * paddingDp
    fun width(locked: Boolean, widget: Boolean = false) = (when {
        locked -> compactDp
        widget -> 3 * ModelWindowChrome.ACTION_SIZE_DP + 2 * columnGapDp + 2 * paddingDp
        else -> widthDp
    }).dp
    fun height(locked: Boolean) = (if (locked) compactDp else heightDp).dp
    /** Attachment declarations and mounting use the exact same immutable toolbar identity. */
    fun pixelSize(key: ModelPlacementToolbarKey, density: Density): IntSize = with(density) {
        IntSize(width(key.locked, key.widgetId != null).roundToPx(), height(key.locked).roundToPx())
    }
    val padding = paddingDp.dp
    val columnGap = columnGapDp.dp
    val rowGap = rowGapDp.dp
    fun widthM(locked: Boolean, widget: Boolean = false) = ModelWindowChrome.WIDTH_M * width(locked, widget).value / ModelWindowChrome.WIDTH_DP
    fun heightM(locked: Boolean) = ModelWindowChrome.WIDTH_M * height(locked).value / ModelWindowChrome.WIDTH_DP
}

internal const val MODEL_SELECTION_PADDING = 1.12f

@Composable
internal fun ModelPlacementToolbar(scene: ImmersiveScene, key: ModelPlacementToolbarKey) {
    val raster = rememberModelHostRaster(scene, key, null)
    val visual = remember { ModelOcclusionVisual() }
    val placement = scene.modelPlacement
    val tutorial=scene.onboarding.active
    val reducedMotion = windowControlsReducedMotion(scene)
    val turnEnabled = !tutorial || scene.onboarding.environmentTurnInput
    val deleteEnabled = !tutorial || scene.onboarding.environmentDeleteInput
    val menuOpen = if (key.widgetId != null && !key.locked) {
        val windows = scene.host.registry.windows
        val menu = remember(windows, key.widgetId) {
            windows.map { records -> records.values.any { it.isOpenMenu(key.widgetId) } }.distinctUntilChanged()
        }
        val initial = remember(menu) { windows.value.values.any { it.isOpenMenu(key.widgetId) } }
        menu.collectAsStateWithLifecycle(initialValue = initial).value
    } else false
    ModelRasterScope(raster) {
        ModelPresentationFrame(key.locked, menuOpen, turnEnabled, deleteEnabled, tutorial, reducedMotion)
        val corner = if (key.locked) 24.dp else 16.dp
        val dismiss = if (tutorial) Modifier else Modifier.clickable(
            interactionSource = null, indication = null, onClickLabel = stringResource(R.string.model_placement_hide_tools),
        ) { placement.dismissToolbar(key) }
        Column(
            Modifier.fillMaxSize().modelOcclusionLayer(visual, raster) { 1f }
                .workspaceClearGlassBackground(corner).then(dismiss).padding(ModelPlacementToolbarLayout.padding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ModelPlacementToolbarLayout.rowGap),
        ) {
            if (key.locked) {
                ModelLockButton(placement, key, reducedMotion)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(ModelPlacementToolbarLayout.columnGap)) {
                    ModelTurnButton(R.drawable.ic_model_rotate_left, stringResource(R.string.model_placement_left),
                        1f, key, placement, turnEnabled, tutorial, reducedMotion)
                    ModelTurnButton(R.drawable.ic_model_rotate_right, stringResource(R.string.model_placement_right),
                        -1f, key, placement, turnEnabled, tutorial, reducedMotion)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(ModelPlacementToolbarLayout.columnGap)) {
                    ChromeButton(R.drawable.ic_model_delete, stringResource(
                        if (key.widgetId != null) R.string.placement_widget_remove else R.string.model_placement_delete),
                        enabled = deleteEnabled, windowChrome = true, reducedMotion = reducedMotion) { placement.delete(key) }
                    if (!tutorial) ModelLockButton(placement, key, reducedMotion)
                    if (key.widgetId != null) ChromeButton(R.drawable.ic_widget_panel,
                        stringResource(if (menuOpen) R.string.placement_widget_collapse else R.string.placement_widget_expand),
                        enabled = true, selected = menuOpen, windowChrome = true, reducedMotion = reducedMotion) {
                        placement.toggleWidgetMenu(key)
                    }
                }
            }
        }
    }
}

private fun WindowRecord.isOpenMenu(widgetId: String) =
    widgetMenu?.widgetId == widgetId && widgetMenu.libraryFor == null &&
        (state == WindowState.OPEN || state == WindowState.OPENING)

@Composable
private fun ModelLockButton(placement: ImmersiveModelPlacement, key: ModelPlacementToolbarKey, reducedMotion: Boolean) {
    ChromeButton(if (key.locked) R.drawable.ic_window_locked else R.drawable.ic_window_unlocked,
        stringResource(if (key.locked) R.string.model_placement_unlock else R.string.model_placement_lock),
        enabled = true, windowChrome = true, reducedMotion = reducedMotion) { placement.toggleLock(key) }
}

@Composable
private fun ModelTurnButton(icon: Int, label: String, direction: Float, key: ModelPlacementToolbarKey,
    placement: ImmersiveModelPlacement, enabled: Boolean, holdOnly: Boolean, reducedMotion: Boolean) {
    var holding by remember(key) { mutableStateOf(false) }
    ChromeButton(icon, label, enabled = enabled, windowChrome = true, reducedMotion = reducedMotion,
        onClick = { if (!holdOnly && !holding) placement.rotate(key, direction) },
        modifier = if (!enabled) Modifier else Modifier.pointerInput(key, direction, holdOnly) {
            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    holding = false
                    placement.touchToolbar(key)
                    var rotation: AutoCloseable? = null
                    val longPress = launch {
                        delay(180L)
                        holding = true
                        rotation = placement.beginContinuousTurn(key, direction)
                    }
                    try {
                        do {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val pressed = event.changes.any { it.id == down.id && it.pressed &&
                                it.position.x in 0f..size.width.toFloat() && it.position.y in 0f..size.height.toFloat() }
                        } while (pressed)
                    } finally {
                        longPress.cancel()
                        rotation?.close()
                    }
                }
            }
        })
}
