package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.view.View

/** Host-painted waiting surface; no guest pixels or text are fabricated. */
internal class LinuxLoadingView(context: Context, private val cornerRadiusPx: Int) : View(context) {
    private val backdrop = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(27, 31, 37) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(226, 231, 239)
        style = Paint.Style.STROKE
        strokeWidth = resources.displayMetrics.density * 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val startedAt = SystemClock.uptimeMillis()
    var animate = true
        set(value) {
            if (field == value) return
            field = value
            if (value && isShown) invalidate()
        }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        isClickable = true
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(),
            cornerRadiusPx.toFloat(), cornerRadiusPx.toFloat(), backdrop)
        val radius = resources.displayMetrics.density * 18f
        val x = width / 2f
        val y = height / 2f
        val rotation = ((SystemClock.uptimeMillis() - startedAt) % 1200L) * 360f / 1200f
        canvas.drawArc(x - radius, y - radius, x + radius, y + radius, rotation, 260f, false, ring)
        if (animate && isShown && windowVisibility == VISIBLE) postInvalidateOnAnimation()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) invalidate()
    }
}
