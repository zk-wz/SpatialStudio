package com.zkwz.spatialstudio.windowhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.zkwz.spatialstudio.runtime.api.WindowId

/**
 * Debug-only smoke driver: opens/closes the placeholder container via
 * `adb shell am broadcast`. Lives in the debug source set, so release builds
 * never contain this class or its manifest entry.
 */
class DevProbeReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_OPEN_TEST_WINDOW = "com.zkwz.spatialstudio.action.OPEN_TEST_WINDOW"
        const val ACTION_CLOSE_TEST_WINDOW = "com.zkwz.spatialstudio.action.CLOSE_TEST_WINDOW"
        const val ACTION_RESTORE_WINDOW = "com.zkwz.spatialstudio.action.RESTORE_WINDOW"
        const val ACTION_SET_VISIBILITY = "com.zkwz.spatialstudio.action.SET_VISIBILITY"
        const val ACTION_INPUT_INJECT = "com.zkwz.spatialstudio.action.INPUT_INJECT"

        // Linux evdev button codes (matches LinuxContainerActivity)
        private const val BTN_LEFT = 0x110

        @Volatile
        private var lastOpenedWindowId: WindowId? = null
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? SpatialWindowHostProvider ?: return
        val host = app.windowHost
        val sink = app.surfaceSink
        when (intent.action) {
            ACTION_OPEN_TEST_WINDOW -> {
                lastOpenedWindowId = host.openLinuxWindow()
            }
            ACTION_CLOSE_TEST_WINDOW -> {
                lastOpenedWindowId?.let { host.closeWindow(it) }
                lastOpenedWindowId = null
            }
            ACTION_RESTORE_WINDOW -> {
                val wid = intent.getStringExtra("window_id") ?: return
                host.restoreWindow(WindowId(wid))
            }
            ACTION_INPUT_INJECT -> {
                // deterministic pointer injection for popup-grab tests:
                // kind 0 = motion, 1 = press, 2 = release, 3 = axis,
                // 4 = evdev key (debug-only window-targeted keyboard tests).
                val wid = intent.getStringExtra("window_id") ?: return
                val id = WindowId(wid)
                val kind = intent.getIntExtra("kind", 0)
                val x = intent.getFloatExtra("x", 0f)
                val y = intent.getFloatExtra("y", 0f)
                val button = intent.getIntExtra("button", BTN_LEFT)
                val scanCode = intent.getIntExtra("scan_code", 0)
                val pressed = intent.getBooleanExtra("pressed", false)
                val now = android.os.SystemClock.uptimeMillis()
                when (kind) {
                    0 -> sink?.onPointerMotion(id, x, y, now)
                    1 -> sink?.onPointerButton(id, button, true, now)
                    2 -> sink?.onPointerButton(id, button, false, now)
                    3 -> sink?.onPointerAxis(id, y, x, PointerAxisSource.WHEEL, now)
                    4 -> if (scanCode in 1..767) sink?.onKey(id, scanCode, pressed, now)
                }
                if (kind in 0..3) sink?.onPointerFrame(id, now)
            }
        }
    }

}
