package com.zkwz.spatialstudio.translation

import android.app.Activity
import android.os.SystemClock
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inspector.WindowInspector
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zkwz.spatialstudio.platform.SpatialApplication
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import com.zkwz.spatialstudio.windowhost.FileManagerActivity
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.zkwz.spatialstudio.runtime.api.WindowId

/** One own content window and its attached panel; stable physical pointer across real surface resizes. */
@RunWith(AndroidJUnit4::class)
class TranslationResizeDeviceTest {
    @Test fun resizingCommitsEachSizeAndHoldingPointerCannotOscillate() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val app = context.applicationContext as SpatialApplication
        instrumentation.startActivitySync(context.packageManager.getLaunchIntentForPackage(context.packageName)!!)
        fun await(check: () -> Boolean) {
            val deadline = SystemClock.uptimeMillis() + 5000
            while (SystemClock.uptimeMillis() < deadline) {
                var ready = false
                instrumentation.runOnMainSync { ready = check() }
                if (ready) return
                Thread.sleep(25)
            }
            var sizes = ""
            instrumentation.runOnMainSync { sizes = WindowInspector.getGlobalWindowViews().joinToString { "${it.javaClass.simpleName}:${System.identityHashCode(it)}:${it.width}x${it.height}/${it.isAttachedToWindow}" } }
            fail("translation resize condition timed out; roots=$sizes")
        }
        var ownId: WindowId? = null
        instrumentation.runOnMainSync { ownId = app.graph.windowHost.openFileManager() }
        var owner: Activity? = null
        await {
            owner = WindowInspector.getGlobalWindowViews().mapNotNull { it.findViewTreeLifecycleOwner() as? FileManagerActivity }.firstOrNull()
            owner != null
        }
        val activity = owner!!
        fun key(code: Int, meta: Int = 0) = instrumentation.runOnMainSync {
            val now = SystemClock.uptimeMillis()
            for (edge in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) activity.dispatchKeyEvent(KeyEvent(now, now + edge, edge, code, 0, meta))
        }
        fun containsInput(view: View): Boolean = view.tag == "translation-input" || view is ViewGroup && (0 until view.childCount).any { containsInput(view.getChildAt(it)) }
        var panel: View? = null
        key(KeyEvent.KEYCODE_2, KeyEvent.META_ALT_ON)
        await { panel = WindowInspector.getGlobalWindowViews().firstOrNull(::containsInput); panel != null && panel!!.width > 0 }
        val root = panel!!
        var initialWidth = 0; var initialHeight = 0
        instrumentation.runOnMainSync { initialWidth = root.width; initialHeight = root.height }
        val downTime = SystemClock.uptimeMillis()
        // Source center is fixed. Transform physical y back to the current resized root each time.
        fun pointer(action: Int, dx: Float, dy: Float) = instrumentation.runOnMainSync {
            val properties = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_FINGER })
            val coordinates = arrayOf(MotionEvent.PointerCoords().apply {
                x = initialWidth - 16f + dx
                y = root.height / 2f + initialHeight / 2f - 16f + dy
                pressure = 1f; size = 1f
            })
            val event = MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), action, 1, properties, coordinates,
                0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0)
            try {
                val accepted = root.dispatchTouchEvent(event)
                android.util.Log.i("TranslationResizeTest", "event=$action delta=$dx,$dy root=${System.identityHashCode(root)} size=${root.width}x${root.height} attached=${root.isAttachedToWindow} accepted=$accepted")
            } finally { event.recycle() }
        }
        try {
            pointer(MotionEvent.ACTION_DOWN, 0f, 0f)
            pointer(MotionEvent.ACTION_MOVE, 20f, 20f)
            Thread.sleep(100)
            pointer(MotionEvent.ACTION_MOVE, 60f, 40f)
            await { root.width == initialWidth + 60 && root.height == initialHeight + 80 }
            Thread.sleep(100)
            var width1 = 0; var height1 = 0
            instrumentation.runOnMainSync { width1 = root.width; height1 = root.height }
            pointer(MotionEvent.ACTION_MOVE, 100f, 60f)
            await { root.width >= width1 + 39 && root.height >= height1 + 39 }
            Thread.sleep(100)
            var width2 = 0; var height2 = 0
            instrumentation.runOnMainSync { width2 = root.width; height2 = root.height }
            assertEquals(40, width2 - width1)
            assertEquals(40, height2 - height1)
            repeat(3) {
                pointer(MotionEvent.ACTION_MOVE, 100f, 60f)
                Thread.sleep(80)
                instrumentation.runOnMainSync { assertEquals(width2, root.width); assertEquals(height2, root.height) }
            }
            pointer(MotionEvent.ACTION_MOVE, 60f, 40f)
            await { root.width == width1 && root.height == height1 }
            pointer(MotionEvent.ACTION_UP, 60f, 40f)
            instrumentation.runOnMainSync { assertEquals(initialHeight, activity.window.decorView.height) }
            key(KeyEvent.KEYCODE_ESCAPE)
            await { WindowInspector.getGlobalWindowViews().none(::containsInput) }
            // Keep the same source window and also cover its ordinary close with a panel open.
            key(KeyEvent.KEYCODE_2, KeyEvent.META_ALT_ON)
            await { WindowInspector.getGlobalWindowViews().any(::containsInput) }
        } finally {
            instrumentation.runOnMainSync { ownId?.let(app.graph.windowHost::closeWindow) }
        }
        await { activity.isDestroyed && WindowInspector.getGlobalWindowViews().none(::containsInput) }
    }
}
