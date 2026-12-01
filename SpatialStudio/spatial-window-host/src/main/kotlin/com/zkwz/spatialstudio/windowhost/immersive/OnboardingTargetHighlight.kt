package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.SweepGradient
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.roundToInt

internal data class OnboardingHighlightTarget(val pose: ShellPose,val widthM: Float,val heightM: Float,
    val region: Boolean=false)

/** Two co-planar, input-free leaves: the stationary reticle and its circular traveling highlight. */
internal class OnboardingTargetHighlight(private val scene: ImmersiveScene): AutoCloseable {
    private val ringTexture=ringTexture(false)
    private val sweepTexture=ringTexture(true)
    private fun material(texture: TextureResource)=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColorTexture(texture)
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false);setDepthTest(false);toGlobal()
    }
    private inner class Leaf(private var material: Material,order: Long): AutoCloseable {
        private val transform=TransformComponent()
        private val alpha=OpacityControllerComponent(0f)
        private val entity=Entity().also {
            scene.owner.addChild(it)
            it.components.set(transform)
            it.components.set(alpha)
            it.components.set(ModelComponent(scene.resources.surfaceMesh,material))
            it.enabled=false
        }
        private val draw=scene.drawLayers.register(entity,entity,alwaysOnTop=true){order}
        fun setMaterial(value: Material) {
            if(material===value)return
            material=value
            entity.components.set(ModelComponent(scene.resources.surfaceMesh,value))
            scene.drawLayers.refresh(entity)
        }
        fun present(target: OnboardingHighlightTarget,rotation: Quat,opacity: Float) {
            val pose=target.pose
            // Both passes share the control's plane/depth; only a sub-millimetre surface
            // offset is needed. Draw ordering already keeps the marker legible.
            val position=pose.position+pose.rotation.rotateVector(Vector3(0f,0f,.0006f))
            val scale=Vector3(target.widthM*pose.scale,target.heightM*pose.scale,1f)
            if(transform.position!=position)transform.position=position
            if(transform.quaternion!=rotation)transform.quaternion=rotation
            if(transform.scaleVector!=scale)transform.scaleVector=scale
            if(alpha.opacity!=opacity)alpha.opacity=opacity
            entity.enabled=true
        }
        fun hide() {entity.enabled=false}
        override fun close() {draw.close();entity.destroy()}
    }
    private val ring=material(ringTexture)
    private val sweep=material(sweepTexture)
    private data class Frame(val texture: TextureResource,val material: Material)
    // Stable geometry aspect, not Stage distance: re-use the same artwork through movement.
    private val frames=mutableMapOf<Int,Frame>()
    private val base=Leaf(ring,1L)
    private val light=Leaf(sweep,2L)

    fun show(value: OnboardingHighlightTarget?,opacity: Float,time: Long=0L,reduced: Boolean=false) {
        if(value==null || opacity<=0f) {base.hide();light.hide();return}
        val pose=value.pose
        if(value.region) {
            val aspect=(value.widthM/value.heightM*20f).roundToInt().coerceAtLeast(1)
            val frame=frames.getOrPut(aspect) {
                val texture=frameTexture(aspect/20f)
                Frame(texture,material(texture))
            }
            base.setMaterial(frame.material)
            base.present(value,pose.rotation,opacity)
            light.hide()
        } else {
            base.setMaterial(ring)
            base.present(value,pose.rotation,opacity)
            val angle=if(reduced)0f else ((time%4_600_000_000L)/4_600_000_000.0*2.0*Math.PI).toFloat()
            light.present(value,pose.rotation.times(Quat(Vector3(0f,0f,1f),angle)).normalize(),opacity)
        }
    }
    override fun close() {
        light.close();base.close()
        frames.values.forEach {it.material.close();it.texture.close()}
        frames.clear();ring.close();sweep.close();ringTexture.close();sweepTexture.close()
    }
}

private fun glowPaint()=Paint(Paint.ANTI_ALIAS_FLAG).apply {
    style=Paint.Style.STROKE;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
}

private fun uploadedTexture(bitmap: Bitmap): TextureResource =
    try {TextureResource.create(bitmap).also {it.toGlobal()}} finally {bitmap.recycle()}

/** Fine ice-blue reticle with a genuinely feathered halo, not concentric opaque thick outlines. */
private fun ringTexture(traveling: Boolean): TextureResource {
    val size=384
    val bitmap=Bitmap.createBitmap(size,size,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val paint=glowPaint()
    val center=size/2f
    fun circle(radius: Float,color: Color,width: Float,blur: Float=0f) {
        paint.shader=null;paint.color=color.toArgb();paint.strokeWidth=width
        paint.maskFilter=if(blur>0f)BlurMaskFilter(blur,BlurMaskFilter.Blur.NORMAL)else null
        canvas.drawCircle(center,center,radius,paint)
    }
    fun arc(radius: Float,start: Float,length: Float,color: Color,width: Float,blur: Float=0f) {
        paint.shader=null;paint.color=color.toArgb();paint.strokeWidth=width
        paint.maskFilter=if(blur>0f)BlurMaskFilter(blur,BlurMaskFilter.Blur.NORMAL)else null
        canvas.drawArc(RectF(center-radius,center-radius,center+radius,center+radius),start,length,false,paint)
    }
    val radius=size*.402f
    if(traveling) {
        arc(radius,-32f,64f,guidePointerAccent.copy(alpha=.87f),13f,12f)
        paint.maskFilter=null
        paint.strokeWidth=4.8f
        paint.shader=SweepGradient(center,center,
            intArrayOf(Color.White.toArgb(),guidePointerAccent.copy(alpha=.9f).toArgb(),Color.Transparent.toArgb(),
                Color.Transparent.toArgb(),guidePointerAccent.copy(alpha=.25f).toArgb(),Color.White.toArgb()),
            floatArrayOf(0f,.045f,.16f,.84f,.94f,1f))
        canvas.drawCircle(center,center,radius,paint)
        paint.shader=null
        arc(radius+size*.036f,-13f,26f,Color.White.copy(alpha=.88f),2.2f)
    } else {
        circle(radius,guidePointerAccent.copy(alpha=.82f),15f,12f)
        circle(radius,guidePointerAccent.copy(alpha=.8f),5f,3f)
        circle(radius,guidePointerAccent.copy(alpha=.72f),2.1f)
        repeat(4) {index ->
            val start=index*90f-33f
            arc(radius+size*.036f,start,66f,guidePointerAccent.copy(alpha=.48f),2.6f)
            arc(radius+size*.036f,start+23f,20f,guidePointerAccent.copy(alpha=.72f),4f,4f)
            arc(radius-size*.026f,start+24f,18f,Color.White.copy(alpha=.86f),2.5f)
        }
    }
    return uploadedTexture(bitmap)
}

/** Preserve physical corner radius and stroke proportions even for a wide category row. */
private fun frameTexture(aspect: Float): TextureResource {
    val width=(384f*minOf(aspect,1f)).roundToInt()
    val height=(384f*minOf(1f,1f/aspect)).roundToInt()
    val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val paint=glowPaint()
    val unit=minOf(width,height).toFloat()
    val inset=unit*.11f
    val rect=RectF(inset,inset,width-inset,height-inset)
    val radius=unit*.18f
    fun frame(color: Color,stroke: Float,blur: Float=0f) {
        paint.color=color.toArgb();paint.strokeWidth=unit*stroke
        paint.maskFilter=if(blur>0f)BlurMaskFilter(unit*blur,BlurMaskFilter.Blur.NORMAL)else null
        canvas.drawRoundRect(rect,radius,radius,paint)
    }
    frame(guidePointerAccent.copy(alpha=.82f),.055f,.045f)
    frame(guidePointerAccent.copy(alpha=.66f),.012f)
    val corners=listOf(
        RectF(rect.left,rect.top,rect.left+2*radius,rect.top+2*radius) to 180f,
        RectF(rect.right-2*radius,rect.top,rect.right,rect.top+2*radius) to 270f,
        RectF(rect.right-2*radius,rect.bottom-2*radius,rect.right,rect.bottom) to 0f,
        RectF(rect.left,rect.bottom-2*radius,rect.left+2*radius,rect.bottom) to 90f)
    for((bounds,start) in corners) {
        paint.color=guidePointerAccent.toArgb();paint.strokeWidth=unit*.032f
        paint.maskFilter=BlurMaskFilter(unit*.026f,BlurMaskFilter.Blur.NORMAL)
        canvas.drawArc(bounds,start,90f,false,paint)
        paint.maskFilter=null;paint.color=Color.White.copy(alpha=.93f).toArgb();paint.strokeWidth=unit*.013f
        canvas.drawArc(bounds,start,90f,false,paint)
    }
    return uploadedTexture(bitmap)
}
