package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.io.File

data class DebugLinuxWindowTarget(
    val windowId: String,
    val title: String,
    val appId: String,
    val state: String,
    val visibility: Int,
    val width: Int,
    val height: Int,
    val surfaceValid: Boolean,
    val displayLabel: String,
    val nameSource: String,
    val peerPid: Int,
    val contentReady: Boolean,
)

/** Debug-only capture of the actual Linux SurfaceView pixels. */
object DebugLinuxWindowCapture {
    /** Main-thread snapshot, with no editor text or candidate contents. */
    fun keyboardState(host: SpatialWindowHost): org.json.JSONArray = org.json.JSONArray().apply {
        host.linuxSurfacesForDebug().forEach { (id, surface) ->
            val activity = surface.context as? LinuxContainerActivity ?: return@forEach
            val root = surface.parent as? android.view.ViewGroup ?: return@forEach
            val editor = (0 until root.childCount).map { root.getChildAt(it) }
                .filterIsInstance<LinuxImeView>().firstOrNull() ?: return@forEach
            put(org.json.JSONObject().put("windowId", id.raw)
                .put("softInputMode", activity.window.attributes.softInputMode)
                .put("editorActive", editor.onCheckIsTextEditor())
                .put("editorFocused", editor.hasFocus()).put("windowFocused", surface.hasWindowFocus()))
        }
    }

    fun recreateActivity(host: SpatialWindowHost, windowId: WindowId, completed: (Boolean) -> Unit): Boolean {
        val oldSurface = host.linuxSurfaceForDebug(windowId) ?: return false
        val activity = oldSurface.context as? LinuxContainerActivity ?: return false
        if (activity.isFinishing || activity.isDestroyed) return false
        activity.recreate()
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val deadline = android.os.SystemClock.uptimeMillis() + 15_000
        handler.post(object : Runnable {
            override fun run() {
                val fresh = host.linuxSurfaceForDebug(windowId)
                if (fresh != null && fresh !== oldSurface && fresh.holder.surface.isValid) completed(true)
                else if (host.registry.windows.value[windowId] == null || android.os.SystemClock.uptimeMillis() >= deadline) completed(false)
                else handler.postDelayed(this, 100)
            }
        })
        return true
    }

    fun hasWindowFocus(host: SpatialWindowHost, windowId: WindowId): Boolean =
        host.linuxSurfaceForDebug(windowId)?.hasWindowFocus() == true

    fun targets(host: SpatialWindowHost): List<DebugLinuxWindowTarget> {
        val records = host.registry.windows.value
        return host.linuxSurfacesForDebug().map { (windowId, surface) ->
            val record = records[windowId]
            DebugLinuxWindowTarget(
                windowId = windowId.raw,
                title = record?.title.orEmpty(),
                appId = record?.appId.orEmpty(),
                state = record?.state?.name ?: "UNREGISTERED",
                visibility = record?.visibility ?: -1,
                width = surface.width,
                height = surface.height,
                surfaceValid = surface.width > 0 && surface.height > 0 && surface.holder.surface.isValid,
                displayLabel = record?.displayLabel().orEmpty(),
                nameSource = record?.nameSource.orEmpty(),
                peerPid = record?.peerPid ?: 0,
                contentReady = record?.contentReady ?: false,
            )
        }.sortedWith(compareBy({ it.title.lowercase() }, { it.windowId }))
    }

    fun capture(
        context: Context,
        host: SpatialWindowHost,
        windowId: WindowId,
        requestId: String,
        captureUi: Boolean = false,
        onComplete: (File?) -> Unit,
    ): Boolean {
        val surface = host.linuxSurfaceForDebug(windowId) ?: return false
        val width = surface.width
        val height = surface.height
        if (width <= 0 || height <= 0 || !surface.holder.surface.isValid) return false
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val callback = PixelCopy.OnPixelCopyFinishedListener { result ->
                if (result != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    log(windowId, requestId, width, height, "pixel_copy_$result", null, captureUi)
                    onComplete(null)
                    return@OnPixelCopyFinishedListener
                }
                Thread({
                    val safeId = requestId.replace(Regex("[^A-Za-z0-9._-]"), "_").take(96)
                    val directory = File(context.cacheDir, "window-captures")
                    val output = File(directory, "$safeId.png")
                    val saved = runCatching {
                        check(directory.exists() || directory.mkdirs())
                        output.outputStream().buffered().use {
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                        output
                    }.getOrNull()
                    bitmap.recycle()
                    log(
                        windowId,
                        requestId,
                        width,
                        height,
                        if (saved == null) "save_failed" else "ok",
                        saved,
                        captureUi,
                    )
                    Handler(Looper.getMainLooper()).post { onComplete(saved) }
                }, "linux-window-capture").start()
            }
        if (captureUi) {
            val activity = surface.context as? LinuxContainerActivity ?: return false
            val location = IntArray(2)
            surface.getLocationInWindow(location)
            PixelCopy.request(activity.window, android.graphics.Rect(location[0], location[1],
                location[0] + width, location[1] + height), bitmap, callback, Handler(Looper.getMainLooper()))
        } else PixelCopy.request(surface, bitmap, callback, Handler(Looper.getMainLooper()))
        return true
    }

    private fun log(
        windowId: WindowId,
        requestId: String,
        width: Int,
        height: Int,
        result: String,
        output: File?,
        captureUi: Boolean,
    ) {
        StructuredLog.event(
            if (output != null) LogLevel.INFO else LogLevel.WARN,
            Component.WINDOW_HOST,
            Events.WINDOW_CAPTURE_RESULT,
            windowId = windowId.raw,
            result = result,
            fields = mapOf(
                "capture" to if (captureUi) "android_window_ui_png" else "surface_png",
                "requestId" to requestId.take(96),
                "size" to "${width}x$height",
                "relativePath" to (output?.let { "cache/window-captures/${it.name}" } ?: ""),
            ),
        )
    }
}
