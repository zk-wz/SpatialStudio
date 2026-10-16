package com.zkwz.spatialstudio.supervisor

import android.app.Activity
import android.graphics.Bitmap
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.PixelCopy
import com.zkwz.spatialstudio.platform.SpatialApplication
import java.io.File
import java.lang.ref.WeakReference
import org.json.JSONObject

/** Shell-only inspection of the already bound management Activity; never selects a Linux window. */
internal object ManagementWindowDebug {
    fun run(app: SpatialApplication, method: String, extras: Bundle?, result: File, complete: (JSONObject) -> Unit) {
        val handler = Handler(Looper.getMainLooper())
        handler.post {
            try {
                // Inspect our own private binding only in Debug; no Android hidden API or product IPC.
                val field = app.graph.windowHost.javaClass.getDeclaredField("launcherActivity").apply { isAccessible = true }
                val activity = (field.get(app.graph.windowHost) as? WeakReference<*>)?.get() as? Activity
                    ?: error("management Activity unavailable")
                check(!activity.isDestroyed && !activity.isFinishing)
                val view = activity.window.decorView
                check(view.isAttachedToWindow && view.width > 0 && view.height > 0)
                val body = JSONObject().put("width", view.width).put("height", view.height)
                if (method == "management_capture") {
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    PixelCopy.request(activity.window, bitmap, { code ->
                        try {
                            check(code == PixelCopy.SUCCESS) { "PixelCopy=$code" }
                            val png = File(result.parentFile, "${result.nameWithoutExtension}.png")
                            png.parentFile?.mkdirs()
                            png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            complete(body.put("result", "ok").put("png", png.relativeTo(app.dataDir).invariantSeparatorsPath))
                        } catch (error: Exception) {
                            complete(body.put("result", "error").put("reason", error.message))
                        } finally { bitmap.recycle() }
                    }, handler)
                } else {
                    val x = requireNotNull(extras?.getString("x")).toFloat()
                    val y = requireNotNull(extras.getString("y")).toFloat()
                    val endY = if (method == "management_swipe") requireNotNull(extras.getString("end_y")).toFloat() else y
                    require(x >= 0 && x < view.width && y >= 0 && y < view.height && endY >= 0 && endY < view.height)
                    val start = SystemClock.uptimeMillis()
                    fun send(action: Int, atY: Float) {
                        val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, atY, 0)
                        try { view.dispatchTouchEvent(event) } finally { event.recycle() }
                    }
                    send(MotionEvent.ACTION_DOWN, y)
                    val steps = if (method == "management_swipe") 20 else 1
                    for (step in 1..steps) handler.postDelayed({
                        if (!view.isAttachedToWindow) {
                            if (step == steps) complete(body.put("result", "error").put("reason", "management view detached"))
                        } else {
                            send(if (step == steps) MotionEvent.ACTION_UP else MotionEvent.ACTION_MOVE,
                                y + (endY - y) * step / steps)
                            if (step == steps) complete(body.put("result", "ok"))
                        }
                    }, step * 25L)
                }
            } catch (error: Exception) {
                complete(JSONObject().put("result", "error").put("reason", error.message))
            }
        }
    }
}
