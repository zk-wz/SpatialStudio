package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import kotlin.math.hypot

internal val LocalHostDragScrollEnabled = compositionLocalOf { false }

/** Real list scrolling for mouse/controller primary drags; a stationary press stays a normal click. */
@Composable
internal fun Modifier.hostDragScroll(state: ScrollableState): Modifier {
    val enabled = LocalHostDragScrollEnabled.current
    return if (!enabled) this else pointerInput(state) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            if (down.type == PointerType.Mouse && !currentEvent.buttons.isPrimaryPressed) return@awaitEachGesture
            val origin = down.position
            var last = origin
            var dragging = false
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (event.changes.count { it.pressed } > 1) break
                val delta = change.position - origin
                if (!dragging && hypot(delta.x, delta.y) > viewConfiguration.touchSlop) dragging = true
                if (dragging) {
                    state.dispatchRawDelta((last.y - change.position.y) * DRAG_SCROLL_DISTANCE_FACTOR)
                    change.consume()
                }
                last = change.position
            } while (change.pressed)
        }
    }
}
