package com.zkwz.spatialstudio.windowhost

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.LinearGradient
import androidx.compose.ui.graphics.toArgb
import android.graphics.Shader

internal enum class ModelControlAppearance { GAZE_DOT, GLOW_CORNER, HANDLE }

/** App-owned visual tokens in 64 virtual units, sampled at the control's physical raster density. */
internal class ModelControlPaint(contours: List<List<Pair<Float,Float>>>,private val appearance: ModelControlAppearance) {
    private val handle=appearance==ModelControlAppearance.HANDLE
    private var source=contours
    private var paths=buildPaths(contours)
    private fun buildPaths(contours: List<List<Pair<Float,Float>>>)=Array(contours.size) {index ->Path().apply {
        contours[index].forEachIndexed {i,(x,y) ->if(i==0)moveTo(x*64f,y*64f)else lineTo(x*64f,y*64f)}
        close()
    }}
    fun updateContours(contours: List<List<Pair<Float,Float>>>) {
        if(source===contours)return
        source=contours
        paths=buildPaths(contours)
    }
    private val white=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=Color.WHITE}
    private val black=Paint(Paint.ANTI_ALIAS_FLAG).apply {this.color=Color.rgb(12,14,18)}
    private val halo=if(appearance==ModelControlAppearance.GAZE_DOT)Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader=RadialGradient(32f,32f,25f,intArrayOf(0x66ffffff,0x20ffffff,0x00ffffff),floatArrayOf(0f,.52f,1f),Shader.TileMode.CLAMP)
    }else null
    private val glassEnabled = appearance != ModelControlAppearance.GAZE_DOT
    private val glassFill = if (glassEnabled) Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    } else null
    private val glassNormal = if (glassEnabled) glassGradient(false) else null
    private val glassGrabbed = if (glassEnabled) glassGradient(true) else null
    private val glassRim = if (glassEnabled) Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = WorkspacePanelMaterial.clearGlassRimOuter.toArgb()
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        strokeWidth = .64f
    } else null

    private val glassCornerHalo = if (glassEnabled && !handle) Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = ShellPreviewAppearance.rim.toArgb()
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        // Local edge lift, much narrower than the legacy 10/18-unit glow.
        strokeWidth = 2.1f
    } else null

    private fun glassGradient(grabbed: Boolean): LinearGradient {
        val tints = if (handle) with(WorkspacePanelMaterial) {
            intArrayOf((if (grabbed) androidx.compose.ui.graphics.Color.White else clearGlassRimLight).toArgb(),
                (if (grabbed) clearGlassRimLight else clearGlassRimMiddle).toArgb(),
                (if (grabbed) clearGlassRimMiddle else clearGlassRimShade).toArgb())
        } else with(ShellPreviewAppearance) {
            // The glyph itself stays luminous across the whole arc, including the lower leg.
            intArrayOf((if (grabbed) androidx.compose.ui.graphics.Color.White else corner).toArgb(),
                corner.toArgb(), rim.copy(alpha = .96f).toArgb())
        }
        return LinearGradient(0f, 0f, if (handle) 0f else 64f, 64f,
            tints, floatArrayOf(0f, .42f, 1f), Shader.TileMode.CLAMP)
    }
    fun draw(canvas: Canvas,grabbed: Boolean=false) {
        if(appearance==ModelControlAppearance.GAZE_DOT) {
            canvas.drawCircle(32f,32f,25f,checkNotNull(halo))
            canvas.drawCircle(32f,32f,11f,white)
            canvas.drawCircle(32f,32f,8f,black)
            return
        }
        val checkpoint=canvas.save()
        val fill = checkNotNull(glassFill)
        fill.shader = if (grabbed) glassGrabbed else glassNormal
        if (handle) {
            // The collapsed handle is precisely one rounded glass fill; never add another silhouette.
            val radius=32f*ShellFrameLayout.HANDLE_VISUAL_HEIGHT/ShellFrameLayout.HANDLE_VISUAL_WIDTH
            canvas.drawRoundRect(0f,0f,64f,64f,radius,32f,fill)
        } else {
            // A small local halo and contrast bevel keep the thin arc visible on bright and dark content.
            val halo = checkNotNull(glassCornerHalo)
            halo.alpha = if (grabbed) 90 else 50
            for (path in paths) canvas.drawPath(path,halo)
            for (path in paths) canvas.drawPath(path,checkNotNull(glassRim))
            for (path in paths) canvas.drawPath(path,fill)
        }
        canvas.restoreToCount(checkpoint)
    }
}
