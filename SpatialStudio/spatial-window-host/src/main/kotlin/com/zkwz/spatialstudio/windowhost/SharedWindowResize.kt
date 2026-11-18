package com.zkwz.spatialstudio.windowhost

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.unit.IntSize
import com.pico.spatial.ui.platform.containers.LocalWindowContainerParamsUpdater
import com.pico.spatial.ui.platform.containers.WindowContainerParamsUpdater
import com.pico.spatial.ui.platform.resize.ContainerResizeRestriction
import com.pico.spatial.ui.platform.resize.SpatialContainerUtils
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Resize the native outer frame for a content-owner event, then lock its actual ratio again. */
@Composable
internal fun SharedWindowResize(
    context: Context,
    id: WindowId,
    target: IntSize,
    measured: () -> IntSize,
): Boolean {
    val updater = LocalWindowContainerParamsUpdater.current
    var locked by remember(context, id, target, updater) { mutableStateOf(false) }
    LaunchedEffect(context, id, target, updater) {
        updater.setResizeRestriction(ContainerResizeRestriction.NonUniformResizable)
        if (SpatialContainerUtils.resizeCurrentWindowContainer(context, target.width, target.height)) {
            // The SDK request can return before Android lays out the new window.
            withTimeoutOrNull(1_000) {
                snapshotFlow(measured).first {
                    kotlin.math.abs(it.width - target.width) <= 1 && kotlin.math.abs(it.height - target.height) <= 1
                }
            }
        } else {
            StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "shared_window_resize",
                windowId = id.raw, result = "failed")
        }
        locked = updater.setResizeRestriction(ContainerResizeRestriction.UniformResizable) ==
            WindowContainerParamsUpdater.UpdateResult.Success
    }
    return locked
}
