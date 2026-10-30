package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.content.ContextWrapper
import android.os.SystemClock
import android.view.InputDevice
import android.view.MotionEvent
import android.view.inspector.WindowInspector

/** Explicit Debug gesture on one selected content window; never starts an application. */
object DebugDragScroll {
    fun gesture(windowId: String, source: String, x: Float, y: Float, dx: Float, dy: Float, cancel: Boolean): Boolean {
        val activity = WindowInspector.getGlobalWindowViews().mapNotNull { view ->
            var context: Context? = view.context
            var owner: android.app.Activity? = null
            repeat(12) {
                if (context is LinuxContainerActivity || context is FileManagerActivity || context is MediaPlayerActivity) owner = context as android.app.Activity
                context = (context as? ContextWrapper)?.baseContext
            }
            owner
        }.distinct().singleOrNull { activity ->
            activity.intent.getBundleExtra(EXTRA_DATA_BUNDLE_KEY)?.getString(BUNDLE_KEY_WINDOW_ID) == windowId
        } ?: return false
        val root = activity.window.decorView
        val (deviceSource, tool) = when (source) {
            "hand" -> InputDevice.SOURCE_TOUCHSCREEN to MotionEvent.TOOL_TYPE_FINGER
            "controller" -> InputDevice.SOURCE_GAMEPAD to MotionEvent.TOOL_TYPE_UNKNOWN
            "mouse", "mouse-paired" -> InputDevice.SOURCE_MOUSE to MotionEvent.TOOL_TYPE_MOUSE
            else -> return false
        }
        val start = SystemClock.uptimeMillis()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val setActionButton = if (source == "mouse-paired") try {
            MotionEvent::class.java.getMethod("setActionButton", Int::class.javaPrimitiveType)
        } catch (_: ReflectiveOperationException) { return false } else null
        // Spaced input samples allow real clients to draw and flush frame callbacks.
        for (step in 0..8) handler.postDelayed({
            if (!root.isAttachedToWindow || activity.isDestroyed) return@postDelayed
            val action = when (step) {
                0 -> MotionEvent.ACTION_DOWN
                8 -> if (cancel) MotionEvent.ACTION_CANCEL else MotionEvent.ACTION_UP
                else -> MotionEvent.ACTION_MOVE
            }
            val fraction = step / 8f
            val props = MotionEvent.PointerProperties().apply { id = 0; toolType = tool }
            val coords = MotionEvent.PointerCoords().apply {
                this.x = x + dx * fraction; this.y = y + dy * fraction; pressure = 1f; size = 1f
            }
            val buttons = if (source.startsWith("mouse") && step < 8) MotionEvent.BUTTON_PRIMARY else 0
            fun sendGeneric() {
                val genericAction = when (step) {
                    0 -> MotionEvent.ACTION_BUTTON_PRESS
                    8 -> MotionEvent.ACTION_BUTTON_RELEASE
                    else -> MotionEvent.ACTION_HOVER_MOVE
                }
                val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), genericAction, 1, arrayOf(props), arrayOf(coords),
                    0, buttons, 1f, 1f, 19, 0, deviceSource, 0)
                try {
                    if (step == 0 || step == 8) setActionButton!!.invoke(event, MotionEvent.BUTTON_PRIMARY)
                    root.dispatchGenericMotionEvent(event)
                } finally { event.recycle() }
            }
            if (setActionButton != null && step == 8 && !cancel) sendGeneric()
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, 1, arrayOf(props), arrayOf(coords),
                0, buttons, 1f, 1f, 19, 0, deviceSource, 0)
            try { root.dispatchTouchEvent(event) } finally { event.recycle() }
            if (setActionButton != null && step < 8) sendGeneric()
        }, step * 60L)
        return true
    }
}
