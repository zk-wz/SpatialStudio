package com.zkwz.spatialstudio.windowhost

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader

internal enum class ModelControlAppearance { SOLID, GAZE_DOT, GLOW_CORNER, GLOW_ARC, HANDLE, CAPSULE }

/** App-owned visual tokens in 64 virtual units, sampled at the control's physical raster density. */
internal class ModelControlPaint(contours: List<List<Pair<Float,Float>>>,color: Int,private val appearance: ModelControlAppearance) {
    private val handle=appearance==ModelControlAppearance.HANDLE
    private val capsule=appearance==ModelControlAppearance.CAPSULE
    private val arc=appearance==ModelControlAppearance.GLOW_ARC
    private var source=contours
    private var paths=buildPaths(contours)
    private fun buildPaths(contours: List<List<Pair<Float,Float>>>)=Array(contours.size) {index ->Path().apply {
        contours[index].forEachIndexed {i,(x,y) ->if(i==0)moveTo(x*64f,y*64f)else lineTo(x*64f,y*64f)}
        if(!arc)close()
    }}
    fun updateContours(contours: List<List<Pair<Float,Float>>>) {
        if(source===contours)return
        source=contours
        paths=buildPaths(contours)
    }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=color;strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND}
    private val white=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=Color.WHITE}
    private val black=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=Color.rgb(12,14,18)}
    private val halo=if(appearance==ModelControlAppearance.GAZE_DOT)Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader=RadialGradient(32f,32f,25f,intArrayOf(0x66ffffff,0x20ffffff,0x00ffffff),floatArrayOf(0f,.52f,1f),Shader.TileMode.CLAMP)
    }else null
    fun draw(canvas: Canvas,grabbed: Boolean=false) {
        if(appearance==ModelControlAppearance.GAZE_DOT) {
            canvas.drawCircle(32f,32f,25f,checkNotNull(halo))
            canvas.drawCircle(32f,32f,11f,white)
            canvas.drawCircle(32f,32f,8f,black)
            return
        }
        val checkpoint=canvas.save()
        if(capsule) {
            // One clean fill only: no rim stroke, no inset core, so the shared handle can never
            // read as a second semi-transparent capsule clipped by its own texture.
            paint.style=Paint.Style.FILL
            paint.alpha=if(grabbed)255 else 214
            for(path in paths)canvas.drawPath(path,paint)
            canvas.restoreToCount(checkpoint)
            return
        }
        if(handle) {
            // Analytic round caps avoid polygon corners; no halo can inflate this thin handle.
            paint.style=Paint.Style.FILL;paint.alpha=255
            val radius=32f*ShellFrameLayout.HANDLE_VISUAL_HEIGHT/ShellFrameLayout.HANDLE_VISUAL_WIDTH
            canvas.drawRoundRect(0f,0f,64f,64f,radius,32f,paint)
            canvas.restoreToCount(checkpoint)
            return
        }
        if(appearance!=ModelControlAppearance.SOLID) {
            paint.style=Paint.Style.STROKE
            paint.alpha=if(grabbed)64 else 32;paint.strokeWidth=if(grabbed)18f else 10f
            for(path in paths)canvas.drawPath(path,paint)
            paint.alpha=if(grabbed)108 else 62;paint.strokeWidth=if(grabbed)11f else 6f
            for(path in paths)canvas.drawPath(path,paint)
            paint.alpha=if(grabbed)172 else 110;paint.strokeWidth=if(grabbed)4f else 2.5f
            for(path in paths)canvas.drawPath(path,paint)
        }
        paint.style=if(arc)Paint.Style.STROKE else Paint.Style.FILL
        paint.strokeWidth=2.6f
        paint.alpha=255
        for(path in paths)canvas.drawPath(path,paint)
        canvas.restoreToCount(checkpoint)
    }

}
