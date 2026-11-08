package com.zkwz.spatialstudio.windowhost

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.RectF
import kotlin.math.min

internal enum class ModelControlAppearance { SOLID, GAZE_DOT, GLOW_HORIZONTAL, GLOW_VERTICAL, GLOW_CORNER }

/** App-owned visual tokens, confined to one transparent 64px plane; never a 3D light or hit shape. */
internal class ModelControlPaint(contours: List<List<Pair<Float,Float>>>,color: Int,private val appearance: ModelControlAppearance) {
    private val edge=appearance==ModelControlAppearance.GLOW_HORIZONTAL || appearance==ModelControlAppearance.GLOW_VERTICAL
    private val paths=Array(if(edge)min(1,contours.size)else contours.size) {index ->Path().apply {
        contours[index].forEachIndexed {i,(x,y) ->if(i==0)moveTo(x*64f,y*64f)else lineTo(x*64f,y*64f)}
        close()
    }}
    private val dots=Array(if(edge)(contours.size-1).coerceAtLeast(0)else 0) {index ->
        val bounds=RectF(Float.POSITIVE_INFINITY,Float.POSITIVE_INFINITY,Float.NEGATIVE_INFINITY,Float.NEGATIVE_INFINITY)
        for((x,y)in contours[index+1]) {
            bounds.left=minOf(bounds.left,x*64f);bounds.right=maxOf(bounds.right,x*64f)
            bounds.top=minOf(bounds.top,y*64f);bounds.bottom=maxOf(bounds.bottom,y*64f)
        }
        bounds
    }
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=color;strokeJoin=Paint.Join.ROUND;strokeCap=Paint.Cap.ROUND}
    private val white=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=Color.WHITE}
    private val black=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=Color.rgb(12,14,18)}
    private val halo=if(appearance==ModelControlAppearance.GAZE_DOT)Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader=RadialGradient(32f,32f,25f,intArrayOf(0x66ffffff,0x20ffffff,0x00ffffff),floatArrayOf(0f,.52f,1f),Shader.TileMode.CLAMP)
    }else null
    private val dotHalos=if(edge)Array(2) {state ->Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader=RadialGradient(0f,0f,1f,
            if(state==0)intArrayOf(0x70ffffff,0x20ffffff,0x00ffffff)
            else intArrayOf(0xb0ffffff.toInt(),0x48ffffff,0x00ffffff),
            floatArrayOf(0f,.42f,1f),Shader.TileMode.CLAMP)
    }}else emptyArray()
    private val edgeColors=if(edge)intArrayOf(color and 0x00ffffff,color,color,color and 0x00ffffff)else null
    private val edgeStops=if(edge)floatArrayOf(0f,.22f,.78f,1f)else null
    private var fadeStart=Float.NaN
    private var fadeEnd=Float.NaN

    fun draw(canvas: Canvas,grabbed: Boolean=false,clipStart: Float=0f,clipEnd: Float=1f) {
        if(appearance==ModelControlAppearance.GAZE_DOT) {
            canvas.drawCircle(32f,32f,25f,checkNotNull(halo))
            canvas.drawCircle(32f,32f,11f,white)
            canvas.drawCircle(32f,32f,8f,black)
            return
        }
        val checkpoint=canvas.save()
        var start=0f;var end=64f
        if(edge) {
            val half=if(grabbed).5f else ShellFrameLayout.EDGE_SEGMENT_LENGTH/ShellFrameLayout.EDGE_GLOW_LENGTH/2f
            start=maxOf(clipStart,.5f-half)*64f
            end=minOf(clipEnd,.5f+half)*64f
            // Fade the visible activation span, not the larger backing plane cropped around it.
            if(start!=fadeStart || end!=fadeEnd) {
                val horizontal=appearance==ModelControlAppearance.GLOW_HORIZONTAL
                paint.shader=LinearGradient(if(horizontal)start else 32f,if(horizontal)32f else start,
                    if(horizontal)end else 32f,if(horizontal)32f else end,
                    edgeColors!!,edgeStops!!,Shader.TileMode.CLAMP)
                fadeStart=start;fadeEnd=end
            }
            if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)canvas.clipRect(start,0f,end,64f)
            else canvas.clipRect(0f,start,64f,end)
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
        paint.style=Paint.Style.FILL;paint.alpha=255
        for(path in paths)canvas.drawPath(path,paint)
        for(dot in dots) {
            val cx=dot.centerX();val cy=dot.centerY()
            val rx=dot.width()/2f;val ry=dot.height()/2f
            val along=if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)cx else cy
            val intensity=(min(along-start,end-along)/((end-start)*.22f)).coerceIn(0f,1f)
            val glow=dotHalos[if(grabbed)1 else 0];glow.alpha=(255f*intensity).toInt()
            val saved=canvas.save()
            canvas.translate(cx,cy);canvas.scale(rx*(if(grabbed)1.7f else 1f),ry*(if(grabbed)1.7f else 1f))
            canvas.drawCircle(0f,0f,1f,glow)
            canvas.restoreToCount(saved)
            white.alpha=((if(grabbed)255f else 220f)*intensity).toInt()
            canvas.drawOval(cx-rx*.33f,cy-ry*.33f,cx+rx*.33f,cy+ry*.33f,white)
        }
        canvas.restoreToCount(checkpoint)
    }
}
