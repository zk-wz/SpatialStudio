package com.zkwz.spatialstudio.windowhost

import android.view.ViewConfiguration
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.exp

/** Shared wheel easing and the window's optional primary-drag mode; native scroll stays Compose-owned. */
@Composable
fun Modifier.workspaceScrollMotion(state: ScrollableState, horizontal: Boolean = false): Modifier {
    val context = LocalContext.current
    val configuration = ViewConfiguration.get(context)
    // Stage has already mapped hardware axes, including the ones delivered to Compose.
    val shared = if (workspaceUsesRaster()) null else context.applicationContext as? SpatialWindowHostProvider
    val rtl = horizontal && LocalLayoutDirection.current == LayoutDirection.Rtl
    val factor = if (horizontal) configuration.scaledHorizontalScrollFactor * (if (rtl) -1f else 1f) else configuration.scaledVerticalScrollFactor
    val requestFrame = LocalModelHostFrameRequest.current
    val raster = LocalModelHoverRaster.current
    // Our offscreen HardwareRenderer needs frames throughout native drag/fling animations too.
    LaunchedEffect(state, raster, requestFrame) {
        if (raster != null) snapshotFlow { state.isScrollInProgress }.collectLatest { scrolling ->
            if (scrolling) while (true) withFrameNanos { requestFrame() }
        }
    }
    val wheel = pointerInput(state, horizontal, factor, requestFrame, shared) {
        coroutineScope {
            val scope = this
            var animation: Job? = null
            var remaining = 0f
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type == PointerEventType.Press) {
                        animation?.cancel()
                        remaining = 0f
                    }
                    if (event.type != PointerEventType.Scroll || event.changes.any { it.isConsumed }) continue
                    // Match Android's scroll distance and direction; ease the motion, not the speed.
                    val reverse = shared?.mouseWheelMode == MouseWheelMode.MAC &&
                        event.motionEvent?.hasTouchpadScroll() != true
                    val delta = event.changes.sumOf {
                        (if (horizontal) it.scrollDelta.x else it.scrollDelta.y).toDouble()
                    }.toFloat() * factor * (if (reverse) -1f else 1f)
                    if (!delta.isFinite() || delta == 0f) continue
                    if (if (delta > 0f) !state.canScrollForward else !state.canScrollBackward) {
                        // Do not let Compose retry the original, opposite direction at the edge.
                        if (reverse) event.changes.forEach { it.consume() }
                        continue
                    }
                    if (animation?.isActive != true || remaining * delta < 0f) remaining = 0f
                    remaining += delta
                    event.changes.forEach { it.consume() }
                    if (animation?.isActive == true) continue
                    animation = scope.launch {
                        state.scroll(MutatePriority.UserInput) {
                            var previousFrame = 0L
                            while (remaining != 0f) {
                                val frame = withFrameNanos { it }
                                val scale = currentCoroutineContext()[MotionDurationScale]?.scaleFactor ?: 1f
                                val elapsed = if (previousFrame == 0L) 1f / 60f else
                                    ((frame - previousFrame) / 1_000_000_000f).coerceIn(0f, 0.064f)
                                previousFrame = frame
                                // Exponential approach merges successive ticks without restarting a tween.
                                val step = if (scale <= 0f || abs(remaining) < 0.5f) remaining else
                                    remaining * (1f - exp(-elapsed / (0.065f * scale)))
                                val consumed = scrollBy(step)
                                remaining -= step
                                requestFrame()
                                if (abs(consumed - step) > 0.5f) remaining = 0f
                            }
                        }
                    }
                }
            }
        }
    }
    return if(horizontal) wheel else wheel.hostDragScroll(state)
}
