package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.content.ClipDescription
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Point
import android.graphics.RectF
import android.view.DragEvent
import android.view.SurfaceView
import android.view.View
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.nio.ByteBuffer
import kotlin.math.max
import kotlin.math.min

private const val GUEST_DRAG_MIME = "application/x-spatialstudio-wayland-dnd"

/** One Activity's Android endpoint; the single-seat session remains in compositor-host. */
internal class LinuxGuestDrag(
    private val windowId: WindowId,
    private val root: View,
    private val surface: SurfaceView,
    private val bufferSize: () -> Pair<Int, Int>,
    private val sink: () -> LinuxSurfaceSink?,
) : LinuxDragEndpoint {
    private var sourceId: String? = null
    private var receivedId: String? = null
    private var icon: Bitmap? = null
    private var lastMotionLog = 0L

    init { root.setOnDragListener { _, event -> onDrag(event) } }

    override fun startGuestDrag(request: GuestDragRequest): Boolean {
        val unavailable = when {
            request.sourceWindowId != windowId.raw -> "wrong_source"
            !root.isAttachedToWindow -> "detached"
            !surface.holder.surface.isValid -> "surface_unavailable"
            else -> null
        }
        if (unavailable != null) {
            log("system_start", request.dragId, mapOf("accepted" to "false", "reason" to unavailable))
            return false
        }
        sourceId = request.dragId
        val clip = ClipData(ClipDescription(request.dragId, arrayOf(GUEST_DRAG_MIME)), ClipData.Item(request.dragId))
        val attempt = runCatching { root.startDragAndDrop(clip, shadow(), null, View.DRAG_FLAG_GLOBAL) }
        val started = attempt.getOrDefault(false)
        log("system_start", request.dragId, mapOf("accepted" to started.toString(), "reason" to when {
            attempt.isFailure -> "exception_${attempt.exceptionOrNull()?.javaClass?.simpleName}"
            started -> "accepted"
            else -> "system_rejected"
        }))
        if (!started) sourceId = null
        return started
    }

    override fun updateGuestDragIcon(dragId: String, width: Int, height: Int, rgba: ByteArray) {
        if (sourceId != dragId || width !in 1..512 || height !in 1..512 || rgba.size != width * height * 4) return
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bitmap.copyPixelsFromBuffer(ByteBuffer.wrap(rgba))
        icon = bitmap
        runCatching { root.updateDragShadow(shadow()) }
    }

    override fun endGuestDrag(dragId: String) {
        if (sourceId != dragId) return
        sourceId = null
        icon = null
        runCatching { root.cancelDragAndDrop() }
    }

    fun detach() {
        sourceId?.let { send(it, null, GuestDragAction.CANCEL, 0f, 0f) }
        sourceId = null
        receivedId = null
        icon = null
        root.setOnDragListener(null)
    }

    private fun onDrag(event: DragEvent): Boolean {
        if (event.action == DragEvent.ACTION_DRAG_STARTED) {
            val id = event.clipDescription?.takeIf { it.hasMimeType(GUEST_DRAG_MIME) }?.label?.toString() ?: return false
            if (id.length != 36 || sink()?.acceptsGuestDrag(id) != true) return false
            receivedId = id
            log("started", id)
            return true
        }
        val id = receivedId ?: return false
        when (event.action) {
            DragEvent.ACTION_DRAG_ENTERED -> log("entered", id)
            DragEvent.ACTION_DRAG_LOCATION -> {
                motion(id, event.x, event.y, GuestDragAction.MOTION)
                val now = android.os.SystemClock.uptimeMillis()
                if (now - lastMotionLog >= 1000) { log("motion", id); lastMotionLog = now }
            }
            DragEvent.ACTION_DRAG_EXITED -> {
                send(id, null, GuestDragAction.MOTION, 0f, 0f)
                log("exited", id)
            }
            DragEvent.ACTION_DROP -> {
                val clip = event.clipData
                if (clip == null || clip.itemCount != 1 || clip.getItemAt(0).text?.toString() != id || sink()?.acceptsGuestDrag(id) != true) return false
                val inContent = motion(id, event.x, event.y, GuestDragAction.DROP)
                log("drop_forwarded", id, mapOf("inContent" to inContent.toString()))
                // A bridge receipt, not proof that the Wayland target accepts.
                // Smithay's validated drop upcall supplies that separate result.
                return inContent
            }
            DragEvent.ACTION_DRAG_ENDED -> {
                log("android_ended", id, mapOf("androidResult" to event.result.toString()))
                // If DROP already went to native this duplicate CANCEL is
                // ignored by the single-seat terminal gate, regardless of result.
                send(id, null, GuestDragAction.CANCEL, 0f, 0f)
                receivedId = null
                if (sourceId == id) { sourceId = null; icon = null }
            }
        }
        return true
    }

    private fun motion(id: String, x: Float, y: Float, action: GuestDragAction): Boolean {
        val localX = x - surface.left
        val localY = y - surface.top
        val inside = localX >= 0 && localY >= 0 && localX < surface.width && localY < surface.height
        if (!inside) {
            send(id, null, if (action == GuestDragAction.DROP) GuestDragAction.CANCEL else GuestDragAction.MOTION, 0f, 0f)
            return false
        }
        val (width, height) = bufferSize()
        val coords = toBufferCoords(localX, localY, surface.width, surface.height, width, height)
        send(id, windowId, action, coords.first, coords.second)
        return true
    }

    private fun send(id: String, target: WindowId?, action: GuestDragAction, x: Float, y: Float) {
        sink()?.onGuestDragEvent(id, target, action, x, y, android.os.SystemClock.uptimeMillis())
    }

    private fun log(event: String, id: String, extra: Map<String, String> = emptyMap()) {
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "guest_drag_$event", windowId = windowId.raw,
            fields = extra + mapOf("dragId" to id, "version" to "1"))
    }

    private fun shadow(): View.DragShadowBuilder = GuestDragShadow(root, icon)
}

/** Actual client icon when readable; crisp neutral fallback for optional/unsupported icons. */
private class GuestDragShadow(view: View, private val icon: Bitmap?) : View.DragShadowBuilder(view) {
    private val density = view.resources.displayMetrics.density
    private val maximum = (96 * density).toInt().coerceAtLeast(32)
    private val scale = icon?.let { min(1.0, maximum.toDouble() / max(it.width, it.height)) } ?: 1.0
    private val width = icon?.let { max(1, (it.width * scale).toInt()) } ?: (48 * density).toInt()
    private val height = icon?.let { max(1, (it.height * scale).toInt()) } ?: (60 * density).toInt()
    override fun onProvideShadowMetrics(size: Point, touch: Point) {
        size.set(width.coerceAtLeast(1), height.coerceAtLeast(1))
        touch.set(width / 2, height / 2)
    }
    override fun onDrawShadow(canvas: Canvas) {
        if (icon != null) {
            canvas.drawBitmap(icon, null, RectF(0f, 0f, width.toFloat(), height.toFloat()), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        } else {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(235, 244, 255) }
            canvas.drawRoundRect(2f, 2f, width - 2f, height - 2f, 6 * density, 6 * density, paint)
            paint.color = Color.rgb(70, 119, 178); paint.strokeWidth = 3 * density
            for (line in 1..3) canvas.drawLine(width * .2f, height * (.23f + line * .15f), width * .8f, height * (.23f + line * .15f), paint)
        }
    }
}
