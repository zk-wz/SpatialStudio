package com.zkwz.spatialstudio.supervisor

import android.content.Context
import android.content.ContextWrapper
import android.view.View
import android.view.inspector.WindowInspector
import androidx.lifecycle.findViewTreeLifecycleOwner
import org.json.JSONArray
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
                fun owner(view: View): Activity? {
                    (view.findViewTreeLifecycleOwner() as? Activity)?.let { return it }
                    var context: Context? = view.context
                    repeat(12) {
                        if (context is Activity) return context as Activity
                        context = (context as? ContextWrapper)?.baseContext
                    }
                    return null
                }
                fun screenshotOverlays(view: View): Int {
                    var count = if(view.javaClass.name.startsWith("com.zkwz.spatialstudio.windowhost.") && view.javaClass.simpleName in setOf("SelectionView","ScreenshotEditor")) 1 else 0
                    if(view is android.view.ViewGroup) for(i in 0 until view.childCount) count += screenshotOverlays(view.getChildAt(i))
                    return count
                }
                val roots = WindowInspector.getGlobalWindowViews().filter { it.isAttachedToWindow && owner(it) === activity }
                if (method == "management_resize") {
                    val width = requireNotNull(extras?.getString("width")).toInt()
                    val height = requireNotNull(extras.getString("height")).toInt()
                    com.zkwz.spatialstudio.windowhost.DebugLauncherWindow.resize(activity, width, height)
                    complete(JSONObject().put("result", "ok").put("requestedWidth", width).put("requestedHeight", height))
                    return@post
                }
                if (method == "management_windows") {
                    complete(JSONObject().put("result", "ok").put("screenshotOverlays",screenshotOverlays(activity.window.decorView)).put("roots", JSONArray(roots.map { root ->
                        JSONObject().put("rootId", System.identityHashCode(root)).put("width", root.width).put("height", root.height)
                            .put("source", if (root === activity.window.decorView) "window" else "augment")
                    })))
                    return@post
                }
                if (method == "management_settings" || method == "management_home") {
                    fun navigator(view: View): com.zkwz.spatialstudio.content.ManagementNavigator? {
                        ((view.getTag(com.zkwz.spatialstudio.R.id.debug_management_navigator) as? WeakReference<*>)?.get() as? com.zkwz.spatialstudio.content.ManagementNavigator)?.let { return it }
                        if(view is android.view.ViewGroup) for(i in 0 until view.childCount) navigator(view.getChildAt(i))?.let { return it }
                        return null
                    }
                    val target = checkNotNull(navigator(activity.window.decorView))
                    val tab = extras?.getString("tab")?.let(com.zkwz.spatialstudio.content.ManagementTab::valueOf)
                        ?: if(method == "management_settings") com.zkwz.spatialstudio.content.ManagementTab.SETTINGS else com.zkwz.spatialstudio.content.ManagementTab.HOME
                    target.select(tab)
                    extras?.getString("desktop_id")?.let { id ->
                        require(tab == com.zkwz.spatialstudio.content.ManagementTab.APPS)
                        require((app.graph.catalog.store.value.installed + app.graph.catalog.store.value.discover).any { it.desktopId == id })
                        target.showDetail(id)
                    }
                    extras?.getString("section")?.let { raw ->
                        val section = com.zkwz.spatialstudio.content.SettingsSection.valueOf(raw)
                        fun select(view: View): ((com.zkwz.spatialstudio.content.SettingsSection) -> Unit)? {
                            @Suppress("UNCHECKED_CAST")
                            val callback = view.getTag(com.zkwz.spatialstudio.R.id.debug_settings_section) as? (com.zkwz.spatialstudio.content.SettingsSection) -> Unit
                            if(callback != null) return callback
                            if(view is android.view.ViewGroup) for(i in 0 until view.childCount) select(view.getChildAt(i))?.let { return it }
                            return null
                        }
                        checkNotNull(select(activity.window.decorView))(section)
                    }
                    complete(JSONObject().put("result","ok"))
                    return@post
                }
                val view = extras?.getString("root_id")?.toInt()?.let { id -> roots.single { System.identityHashCode(it) == id } }
                    ?: activity.window.decorView
                check(view.isAttachedToWindow && view.width > 0 && view.height > 0)
                val body = JSONObject().put("width", view.width).put("height", view.height)
                if (method == "management_key") {
                    val code = requireNotNull(extras?.getString("key_code")).toInt()
                    require(code in setOf(111,131,132,133,134))
                    val now = SystemClock.uptimeMillis()
                    for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                        val event = android.view.KeyEvent(now,now,action,code,0)
                        if (view === activity.window.decorView) activity.dispatchKeyEvent(event) else view.dispatchKeyEvent(event)
                    }
                    complete(body.put("result","ok"))
                } else if (method == "management_capture") {
                    val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                    fun captured(code: Int) {
                        try {
                            check(code == PixelCopy.SUCCESS) { "PixelCopy=$code" }
                            val png = File(result.parentFile, "${result.nameWithoutExtension}.png")
                            png.parentFile?.mkdirs()
                            png.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
                            complete(body.put("captureSource", if (view === activity.window.decorView) "window-pixelcopy" else "augment-view").put("result", "ok").put("png", png.relativeTo(app.dataDir).invariantSeparatorsPath))
                        } catch (error: Exception) {
                            complete(body.put("result", "error").put("reason", error.message))
                        } finally { bitmap.recycle() }
                    }
                    if (view === activity.window.decorView) PixelCopy.request(activity.window, bitmap, ::captured, handler)
                    else {
                        view.draw(android.graphics.Canvas(bitmap))
                        captured(PixelCopy.SUCCESS)
                    }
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
