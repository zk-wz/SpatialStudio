package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.gestures.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.platform.LocalContext
import kotlin.math.hypot

internal val LocalHostDragScrollEnabled = compositionLocalOf { false }

internal class HostDragScrollMode(val available: Boolean, val enabled: Boolean, val change: (Boolean) -> Unit)

/** Same persisted defaults and explicit app choices as Linux windows, with window-local active state. */
@Composable
internal fun rememberHostDragScrollMode(windowKey: String, appId: String): HostDragScrollMode {
    val provider = LocalContext.current.applicationContext as SpatialWindowHostProvider
    val preferences by provider.dragScrollPreferences.collectAsState<DragScrollPreferences, DragScrollPreferences?>(null)
    var chosen by rememberSaveable(windowKey) { mutableStateOf<Boolean?>(null) }
    val available = preferences?.provided == true
    val enabled = available && (chosen ?: preferences?.initialMode(appId) ?: false)
    return HostDragScrollMode(available, enabled) { value ->
        chosen = value
        if (preferences?.rememberApplications == true) provider.rememberApplicationDragScrollMode(appId, value)
    }
}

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
                    state.dispatchRawDelta(last.y - change.position.y)
                    change.consume()
                }
                last = change.position
            } while (change.pressed)
        }
    }
}
