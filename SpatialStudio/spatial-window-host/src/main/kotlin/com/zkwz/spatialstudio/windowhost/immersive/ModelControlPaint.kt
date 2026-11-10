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

internal enum class ModelControlAppearance { SOLID, GAZE_DOT, GLOW_HORIZONTAL, GLOW_VERTICAL, GLOW_CORNER, HANDLE, CAPSULE }

/** App-owned visual tokens in 64 virtual units, sampled at the control's physical raster density. */
internal class ModelControlPaint(contours: List<List<Pair<Float,Float>>>,color: Int,private val appearance: ModelControlAppearance) {
    private val edge=appearance==ModelControlAppearance.GLOW_HORIZONTAL || appearance==ModelControlAppearance.GLOW_VERTICAL
    private val handle=appearance==ModelControlAppearance.HANDLE
    private val capsule=appearance==ModelControlAppearance.CAPSULE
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
    // The first edge contour is a thin closed strip. Its bounds carry the real visual centre and
    // thickness, so the core is one open centre line instead of two separately stroked side walls.
    private val lineBounds=if(edge && paths.isNotEmpty())RectF().also {paths[0].computeBounds(it,true)}else null
    private val lineCenter=lineBounds?.let {if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)it.centerY() else it.centerX()}?:32f
    private val lineThickness=(lineBounds?.let {if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)it.height() else it.width()}?:1f).coerceAtLeast(.5f)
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
    // Discovered and confirmed halos stay at the existing widths/opacities; the clear core is last.
    private val edgeHaloWidthsNormal=floatArrayOf(10f,6f,2.5f)
    private val edgeHaloAlphasNormal=intArrayOf(32,62,110)
    private val edgeHaloWidthsGrabbed=floatArrayOf(18f,11f,4f)
    private val edgeHaloAlphasGrabbed=intArrayOf(64,108,172)
    // A handle is a filled capsule with restrained rims, never the corner's wide wrapped stroke.
    private val handleHaloWidthsNormal=floatArrayOf(4f,1.5f)
    private val handleHaloAlphasNormal=intArrayOf(62,110)
    private val handleHaloWidthsGrabbed=floatArrayOf(6f,2.5f)
    private val handleHaloAlphasGrabbed=intArrayOf(108,172)
    private val edgeStops=FloatArray(9).also {for(i in it.indices)it[i]=i/8f}
    private val baseAlpha=Color.alpha(color)
    private val baseRed=Color.red(color)
    private val baseGreen=Color.green(color)
    private val baseBlue=Color.blue(color)
    private val edgeProfile=IntArray(edgeStops.size) {i ->
        val t=edgeStops[i]*2f-1f
        Color.argb((baseAlpha*(1f-t*t)).toInt(),baseRed,baseGreen,baseBlue)
    }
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
        if(capsule) {
            // One clean fill only: no rim stroke, no inset core, so the shared handle can never
            // read as a second semi-transparent capsule clipped by its own texture.
            paint.style=Paint.Style.FILL
            paint.alpha=if(grabbed)255 else 214
            for(path in paths)canvas.drawPath(path,paint)
            canvas.restoreToCount(checkpoint)
            return
        }
        if(edge) {
            val half=if(grabbed).5f else ShellFrameLayout.EDGE_SEGMENT_LENGTH/ShellFrameLayout.EDGE_GLOW_LENGTH/2f
            val start=(maxOf(clipStart,.5f-half)*64f).coerceIn(0f,64f)
            val end=(minOf(clipEnd,.5f+half)*64f).coerceIn(0f,64f)
            if(end>start) {
                if(start!=fadeStart || end!=fadeEnd) {
                    // Multi-stop sampling of the single-peak 1-t^2 envelope; ends are transparent.
                    paint.shader=LinearGradient(
                        if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)start else 32f,
                        if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)32f else start,
                        if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)end else 32f,
                        if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)32f else end,
                        edgeProfile,edgeStops,Shader.TileMode.CLAMP)
                    fadeStart=start;fadeEnd=end
                }
                val horizontal=appearance==ModelControlAppearance.GLOW_HORIZONTAL
                if(horizontal)canvas.clipRect(start,0f,end,64f)
                else canvas.clipRect(0f,start,64f,end)
                paint.style=Paint.Style.STROKE
                val widths=if(grabbed)edgeHaloWidthsGrabbed else edgeHaloWidthsNormal
                val alphas=if(grabbed)edgeHaloAlphasGrabbed else edgeHaloAlphasNormal
                for(i in widths.indices) {
                    paint.strokeWidth=widths[i];paint.alpha=alphas[i]
                    if(horizontal)canvas.drawLine(start,lineCenter,end,lineCenter,paint)
                    else canvas.drawLine(lineCenter,start,lineCenter,end,paint)
                }
                paint.strokeWidth=lineThickness;paint.alpha=255
                if(horizontal)canvas.drawLine(start,lineCenter,end,lineCenter,paint)
                else canvas.drawLine(lineCenter,start,lineCenter,end,paint)
                drawDots(canvas,grabbed,start,end)
            }
            canvas.restoreToCount(checkpoint)
            return
        }
        if(handle) {
            paint.style=Paint.Style.STROKE
            val widths=if(grabbed)handleHaloWidthsGrabbed else handleHaloWidthsNormal
            val alphas=if(grabbed)handleHaloAlphasGrabbed else handleHaloAlphasNormal
            for(i in widths.indices) {
                paint.strokeWidth=widths[i];paint.alpha=alphas[i]
                for(path in paths)canvas.drawPath(path,paint)
            }
            // A full-bleed pill clips any centred outer stroke, so the restrained halo stays just
            // inside the silhouette; the core is inset by the same small ratio to expose that rim.
            paint.style=Paint.Style.FILL;paint.alpha=255
            val core=canvas.save()
            canvas.scale(.96f,.96f,32f,32f)
            for(path in paths)canvas.drawPath(path,paint)
            canvas.restoreToCount(core)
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
        paint.style=Paint.Style.FILL;paint.alpha=255
        for(path in paths)canvas.drawPath(path,paint)
        canvas.restoreToCount(checkpoint)
    }

    private fun drawDots(canvas: Canvas,grabbed: Boolean,start: Float,end: Float) {
        for(dot in dots) {
            val cx=dot.centerX();val cy=dot.centerY()
            val rx=dot.width()/2f;val ry=dot.height()/2f
            val along=if(appearance==ModelControlAppearance.GLOW_HORIZONTAL)cx else cy
            val intensity=envelope(along,start,end)
            if(intensity<=0f)continue
            val glow=dotHalos[if(grabbed)1 else 0];glow.alpha=(255f*intensity).toInt()
            val saved=canvas.save()
            canvas.translate(cx,cy);canvas.scale(rx*(if(grabbed)1.7f else 1f),ry*(if(grabbed)1.7f else 1f))
            canvas.drawCircle(0f,0f,1f,glow)
            canvas.restoreToCount(saved)
            white.alpha=((if(grabbed)255f else 220f)*intensity).toInt()
            canvas.drawOval(cx-rx*.33f,cy-ry*.33f,cx+rx*.33f,cy+ry*.33f,white)
        }
    }

    /** 1-t^2 across the actually displayed span; zero at both ends and outside, one peak at its middle. */
    private fun envelope(value: Float,start: Float,end: Float): Float {
        if(end<=start)return 0f
        val t=((value-start)/(end-start))*2f-1f
        return (1f-t*t).coerceAtLeast(0f)
    }
}
