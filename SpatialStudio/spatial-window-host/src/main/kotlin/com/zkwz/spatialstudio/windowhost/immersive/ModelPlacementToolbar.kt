package com.zkwz.spatialstudio.windowhost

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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal object ModelPlacementToolbarLayout {
    private const val paddingDp = ModelWindowChrome.ACTION_PADDING_DP
    private const val columnGapDp = 24
    private const val rowGapDp = 4
    private const val widthDp = 2 * ModelWindowChrome.ACTION_SIZE_DP + columnGapDp + 2 * paddingDp
    private const val heightDp = 2 * ModelWindowChrome.ACTION_SIZE_DP + rowGapDp + 2 * paddingDp
    val width = widthDp.dp
    val height = heightDp.dp
    val padding = paddingDp.dp
    val columnGap = columnGapDp.dp
    val rowGap = rowGapDp.dp
    const val widthM = ModelWindowChrome.WIDTH_M * widthDp / ModelWindowChrome.WIDTH_DP
    const val heightM = ModelWindowChrome.WIDTH_M * heightDp / ModelWindowChrome.WIDTH_DP
}

internal const val MODEL_SELECTION_PADDING = 1.12f

@Composable
internal fun ModelPlacementToolbar(scene: ImmersiveScene, key: ModelPlacementToolbarKey) {
    val raster = rememberModelHostRaster(scene, key, null)
    val visual = remember { ModelOcclusionVisual() }
    val placement = scene.modelPlacement
    val tutorial=scene.onboarding.active
    val turnEnabled=!tutorial || scene.onboarding.environmentTurnInput
    val deleteEnabled=!tutorial || scene.onboarding.environmentDeleteInput
    ModelRasterScope(raster) {
        ModelPresentationFrame(turnEnabled,deleteEnabled,tutorial)
        Column(
            Modifier.fillMaxSize().modelOcclusionLayer(visual, raster) { 1f }
                .workspaceManagementPanelBackground(RoundedCornerShape(16.dp)).padding(ModelPlacementToolbarLayout.padding),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(ModelPlacementToolbarLayout.rowGap),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(ModelPlacementToolbarLayout.columnGap)) {
                ModelTurnButton(R.drawable.ic_model_rotate_left, stringResource(R.string.model_placement_left), -1f, key, placement,turnEnabled,tutorial)
                ModelTurnButton(R.drawable.ic_model_rotate_right, stringResource(R.string.model_placement_right), 1f, key, placement,turnEnabled,tutorial)
            }
            ChromeButton(R.drawable.ic_model_delete, stringResource(R.string.model_placement_delete), enabled = deleteEnabled) {
                placement.delete(key)
            }
        }
    }
}

@Composable
private fun ModelTurnButton(icon: Int, label: String, direction: Float, key: ModelPlacementToolbarKey,
    placement: ImmersiveModelPlacement,enabled:Boolean,holdOnly:Boolean) {
    var holding by remember(key) { mutableStateOf(false) }
    ChromeButton(icon, label, enabled = enabled, onClick = { if (!holdOnly && !holding) placement.rotate(key, direction) },
        modifier = if(!enabled)Modifier else Modifier.pointerInput(key, direction,holdOnly) {
            coroutineScope {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    holding = false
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
