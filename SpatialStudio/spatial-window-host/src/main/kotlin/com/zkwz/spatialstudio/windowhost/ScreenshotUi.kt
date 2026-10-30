package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.graphics.*
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.content.res.ColorStateList
import android.view.Gravity
import android.widget.Button

/** Same neutral surface, ink and rounded controls as the management window. */
internal object ScreenshotUi {
    const val INK = 0xff243548.toInt()
    const val SURFACE = 0xf2eff4f9.toInt()
    const val SELECTED = 0xffd5e2ef.toInt()
    fun dp(context: Context, value: Int) = (context.resources.displayMetrics.density * value).toInt()
    fun background(context: Context, color: Int = SURFACE, radius: Int = 12) = GradientDrawable().apply {
        setColor(color); cornerRadius = dp(context, radius).toFloat()
    }
    fun button(context: Context, label: Int, icon: Boolean = true, action: () -> Unit): Button = Button(context).apply {
        contentDescription = context.getString(label)
        tooltipText = null
        text = if (icon) "" else context.getString(label)
        textSize = 14f
        setTextColor(ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled), intArrayOf()), intArrayOf(0x66243548, INK)))
        background = android.graphics.drawable.StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), background(context, SELECTED, 10))
            addState(intArrayOf(android.R.attr.state_selected), background(context, SELECTED, 10))
            addState(intArrayOf(), background(context, Color.TRANSPARENT, 10))
        }
        minWidth = 0; minimumWidth = 0; minHeight = 0; minimumHeight = 0
        setPadding(dp(context, 8), 0, dp(context, 8), 0)
        gravity = Gravity.CENTER
        if (icon) setCompoundDrawablesRelativeWithIntrinsicBounds(Icon(context, label), null, null, null)
        setOnClickListener { action() }
    }
    private class Icon(context: Context, private val label: Int) : Drawable() {
        private val size = dp(context, 20)
        private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = INK; style = Paint.Style.STROKE; strokeWidth = 1.7f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        override fun getIntrinsicWidth() = size
        override fun getIntrinsicHeight() = size
        override fun draw(canvas: Canvas) {
            val count = canvas.save(); canvas.translate(bounds.left.toFloat(), bounds.top.toFloat()); canvas.scale(bounds.width() / 24f, bounds.height() / 24f)
            pen.alpha = if (state.contains(-android.R.attr.state_enabled)) 90 else 255
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) = canvas.drawLine(x1,y1,x2,y2,pen)
            fun path(vararg xy: Float) { val p = Path(); p.moveTo(xy[0],xy[1]); for(i in 2 until xy.size step 2) p.lineTo(xy[i],xy[i+1]); canvas.drawPath(p,pen) }
            when(label) {
                R.string.screenshot_select_tool -> { canvas.drawRect(4f,4f,20f,20f,pen); for(x in listOf(4f,20f)) for(y in listOf(4f,20f)) canvas.drawRect(x-1.5f,y-1.5f,x+1.5f,y+1.5f,pen) }
                R.string.screenshot_brush -> { path(5f,17f,16f,4f,20f,8f,9f,20f,4f,21f,5f,17f); line(14f,7f,18f,11f) }
                R.string.screenshot_rectangle -> canvas.drawRoundRect(4f,5f,20f,19f,1f,1f,pen)
                R.string.screenshot_oval -> canvas.drawOval(3f,5f,21f,19f,pen)
                R.string.screenshot_line -> line(4f,20f,20f,4f)
                R.string.screenshot_arrow -> { path(4f,20f,20f,4f,20f,13f); line(20f,4f,11f,4f) }
                R.string.screenshot_text -> { line(5f,5f,19f,5f);line(12f,5f,12f,20f);line(8f,20f,16f,20f) }
                R.string.screenshot_undo, R.string.screenshot_redo -> {
                    if(label == R.string.screenshot_redo) { canvas.translate(24f,0f);canvas.scale(-1f,1f) }
                    path(8f,4f,3f,9f,8f,14f);path(3f,9f,14f,9f,19f,12f,20f,17f,18f,20f)
                }
                R.string.screenshot_copy -> { canvas.drawRoundRect(8f,7f,20f,21f,2f,2f,pen);path(15f,4f,5f,4f,4f,5f,4f,16f) }
                R.string.screenshot_save -> { path(5f,3f,17f,3f,21f,7f,21f,21f,3f,21f,3f,3f,5f,3f);canvas.drawRect(7f,3f,16f,9f,pen);canvas.drawRect(7f,14f,17f,21f,pen) }
                R.string.screenshot_pin -> { path(8f,3f,18f,3f,16f,10f,20f,14f,4f,14f,8f,10f,8f,3f);line(12f,14f,12f,22f) }
                R.string.screenshot_cancel, R.string.screenshot_close_pin -> { line(5f,5f,19f,19f);line(19f,5f,5f,19f) }
                R.string.screenshot_thinner -> line(5f,12f,19f,12f)
                R.string.screenshot_thicker -> {line(5f,12f,19f,12f);line(12f,5f,12f,19f)}
            }
            canvas.restoreToCount(count)
        }
        override fun setAlpha(alpha: Int) { pen.alpha = alpha }
        override fun setColorFilter(filter: ColorFilter?) { pen.colorFilter = filter }
        override fun getOpacity() = PixelFormat.TRANSLUCENT
    }
}

/** Four transformed corners, rotation handle and center, all in frozen-document coordinates. */
internal fun screenshotTextPoints(view: android.view.View): FloatArray {
    val gap = ScreenshotUi.dp(view.context,24) / view.scaleY.coerceAtLeast(0.2f)
    val points = floatArrayOf(0f,0f, view.width.toFloat(),0f, view.width.toFloat(),view.height.toFloat(), 0f,view.height.toFloat(),
        view.width/2f,-gap, view.width/2f,view.height/2f)
    view.matrix.mapPoints(points)
    for(i in points.indices step 2) { points[i] += view.left;points[i+1] += view.top }
    return points
}
