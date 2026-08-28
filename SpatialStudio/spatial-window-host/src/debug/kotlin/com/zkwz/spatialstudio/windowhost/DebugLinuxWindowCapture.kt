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

/** Debug-only capture of the actual Linux SurfaceView pixels. */
object DebugLinuxWindowCapture {
    fun capture(
        context: Context,
        host: SpatialWindowHost,
        windowId: WindowId,
        requestId: String,
        onComplete: (File?) -> Unit,
    ): Boolean {
        val surface = host.linuxSurfaceForDebug(windowId) ?: return false
        val width = surface.width
        val height = surface.height
        if (width <= 0 || height <= 0 || !surface.holder.surface.isValid) return false
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        PixelCopy.request(
            surface,
            bitmap,
            { result ->
                if (result != PixelCopy.SUCCESS) {
                    bitmap.recycle()
                    log(windowId, requestId, width, height, "pixel_copy_$result", null)
                    onComplete(null)
                    return@request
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
                    )
                    Handler(Looper.getMainLooper()).post { onComplete(saved) }
                }, "linux-window-capture").start()
            },
            Handler(Looper.getMainLooper()),
        )
        return true
    }

    private fun log(
        windowId: WindowId,
        requestId: String,
        width: Int,
        height: Int,
        result: String,
        output: File?,
    ) {
        StructuredLog.event(
            if (output != null) LogLevel.INFO else LogLevel.WARN,
            Component.WINDOW_HOST,
                    Events.SURFACE_CHANGED,
            windowId = windowId.raw,
            result = result,
            fields = mapOf(
                "capture" to "surface_png",
                "requestId" to requestId.take(96),
                "size" to "${width}x$height",
                "relativePath" to (output?.let { "cache/window-captures/${it.name}" } ?: ""),
            ),
        )
    }
}
