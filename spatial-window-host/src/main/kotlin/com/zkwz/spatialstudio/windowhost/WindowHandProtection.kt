@file:Suppress("INVISIBLE_MEMBER", "INVISIBLE_REFERENCE")

package com.zkwz.spatialstudio.windowhost

import android.view.InputDevice
import android.view.MotionEvent
import android.view.Window
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerEventPass
import com.pico.spatial.ui.foundation.hover.disableSpatialHoverEffect
import com.pico.spatial.ui.input.pointer.getSpacePointerInfo

/** Only positive hand/head sources are blocked. Controller-assisted gaze remains a controller. */
internal object HandInputPolicy {
    // OS 6.2 adds hand-ray kinds absent from Spatial UI 1.2.5's enum mapping.
    // Read only the original enum name; never infer ray ownership from SOURCE_MOUSE.
    private val sourceField by lazy { Class.forName("android.view.SpacePointerInfo").getField("interactionKindExtra") }
    internal fun rawKind(event: MotionEvent, index: Int): String? {
        val info: Any = event.getSpacePointerInfo(index)
        return (sourceField.get(info) as? Enum<*>)?.name
    }
    fun isHandRaw(kind: String?): Boolean = kind != null && !kind.startsWith("GAZE_HANDLE_") &&
        (kind.startsWith("HAND_") || kind.startsWith("HMD_") || kind.startsWith("HEAD_") || kind.startsWith("GAZE_"))

    fun isHand(event: MotionEvent): Boolean {
        for (index in 0 until event.pointerCount) {
            val raw = try { rawKind(event, index) }
                catch (_: ReflectiveOperationException) { null }
                catch (_: LinkageError) { null }
                catch (_: RuntimeException) { null }
            if (raw != null && raw != "NONE" && !raw.startsWith("RESERVED_")) {
                if (isHandRaw(raw)) return true
            } else if (event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN) &&
                event.getToolType(index) == MotionEvent.TOOL_TYPE_FINGER) return true
        }
        return false
    }

}

/** A single window callback. Separate Augment windows (especially unlock) remain interactive. */
internal class WindowHandGuard(val target: Window.Callback,
    private val isHandEvent: (MotionEvent) -> Boolean = HandInputPolicy::isHand,
) : Window.Callback by target {
    var enabled = false
        private set
    fun setEnabled(value: Boolean) {
        if (!value) {
            setLocked(false)
            handTouches.values.forEach(MotionEvent::recycle)
            handButtons.values.forEach(MotionEvent::recycle)
            handTouches.clear(); handButtons.clear()
        }
        enabled = value
    }
    var locked = false
        private set
    private data class Stream(val device: Int, val time: Long)
    var windowKey: String = ""
    private val blocked = mutableSetOf<Stream>()
    private val handTouches = mutableMapOf<Stream, MotionEvent>()
    private val handButtons = mutableMapOf<Pair<Int, Int>, MotionEvent>()
    private val blockedButtons = mutableSetOf<Pair<Int, Int>>()

    fun setLocked(value: Boolean) {
        if (locked == value) return
        locked = value
        if (value) {
            // Cancel only hand streams already delivered; leave mouse buttons and keys held.
            handTouches.forEach { (stream, event) ->
                blocked.add(stream)
                event.action = MotionEvent.ACTION_CANCEL
                target.dispatchTouchEvent(event)
                event.recycle()
            }
            handTouches.clear()
            handButtons.forEach { (button, event) ->
                blockedButtons.add(button)
                event.action = MotionEvent.ACTION_BUTTON_RELEASE
                target.dispatchGenericMotionEvent(event)
                event.recycle()
            }
            handButtons.clear()
        }
    }

    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (!enabled && blocked.isEmpty()) return target.dispatchTouchEvent(event)
        val stream = Stream(event.deviceId, event.downTime)
        val ends = event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            blocked.remove(stream)
            handTouches.remove(stream)?.recycle()
        }
        val hand = handTouches.containsKey(stream) || (enabled && isHandEvent(event))
        val consume = stream in blocked || (locked && hand)
        if (consume) {
            if (!ends && blocked.size < 32) blocked.add(stream)
            if (ends) blocked.remove(stream)
            return true
        }
        if (hand && !ends && handTouches.size < 32) {
            handTouches.put(stream, MotionEvent.obtain(event))?.recycle()
        }
        if (ends) handTouches.remove(stream)?.recycle()
        return target.dispatchTouchEvent(event)
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (!enabled && blockedButtons.isEmpty()) return target.dispatchGenericMotionEvent(event)
        if (!locked && event.actionMasked != MotionEvent.ACTION_BUTTON_PRESS &&
            event.actionMasked != MotionEvent.ACTION_BUTTON_RELEASE) return target.dispatchGenericMotionEvent(event)
        val button = event.deviceId to event.actionButton
        val release = event.actionMasked == MotionEvent.ACTION_BUTTON_RELEASE
        if (button in blockedButtons) {
            if (release) blockedButtons.remove(button)
            return true
        }
        val hand = handButtons.containsKey(button) || (enabled && isHandEvent(event))
        if (locked && hand) {
            if (event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && blockedButtons.size < 32) blockedButtons.add(button)
            return true
        }
        if (hand && event.actionMasked == MotionEvent.ACTION_BUTTON_PRESS && handButtons.size < 32) {
            handButtons.put(button, MotionEvent.obtain(event))?.recycle()
        }
        if (release) handButtons.remove(button)?.recycle()
        return target.dispatchGenericMotionEvent(event)
    }


    fun dispose() {
        setLocked(true)
        handTouches.values.forEach(MotionEvent::recycle)
        handButtons.values.forEach(MotionEvent::recycle)
        handTouches.clear(); handButtons.clear(); blocked.clear(); blockedButtons.clear()
    }
}

/** Popup content inherits the owning window's protection; side controls deliberately omit this modifier. */
internal val LocalWindowHandLocked = staticCompositionLocalOf { false }
@Composable
internal fun Modifier.handProtectedContent(): Modifier {
    val locked = LocalWindowHandLocked.current
    val base = disableSpatialHoverEffect(locked)
    return if (!locked) base else base.pointerInput(Unit) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.motionEvent?.let(HandInputPolicy::isHand) == true) event.changes.forEach { it.consume() }
            }
        }
    }
}
