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
import com.pico.spatial.core.math.Vector2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.ln
import kotlin.math.exp
import kotlin.math.roundToInt

internal data class OnboardingHighlightTarget(val pose: ShellPose,val widthM: Float,val heightM: Float,
    val region: Boolean=false)

/** The existing circle artwork has a centreline at .402 of its texture diameter.
 * Keep that projected radius tied to the button, and scale only radial ink/halo. */
internal object OnboardingRingAppearance {
    const val TextureRadius=.402f
    const val ReferenceDiameter=.10f
    fun strokeRatio(worldDiameter:Float,distance:Float)=
        ReferenceDiameter*ModelWindowPlacement.poseScale(distance)/worldDiameter
    fun radialPosition(textureRadius:Float,strokeRatio:Float)=
        (TextureRadius+(textureRadius-TextureRadius)*strokeRatio).coerceAtLeast(0f)
    // Render mesh buckets differ by ~3.2% (less than 1.6% rounding error), avoiding GPU uploads for sub-pixel head jitter.
    fun meshRatio(ratio:Float)=exp((ln(ratio)*32f).roundToInt()/32f)
}

/** Sample one immutable texture on three concentric vertex rows. The middle row stays
 * at the actual target radius; the inner/outer rows vary radially, preserving stroke
 * shape and optical width without resizing the target or regenerating a bitmap. */
private fun onboardingRingMesh(ratio:Float):MeshModel {
    val segments=96
    val center=OnboardingRingAppearance.TextureRadius
    val radii=floatArrayOf(maxOf(.26f,center-center/ratio),center,.5f)
    val positions=ArrayList<Vector3>((segments+1)*radii.size)
    val uv=ArrayList<Vector2>((segments+1)*radii.size)
    val indices=ArrayList<Int>(segments*(radii.size-1)*6)
    for(i in 0..segments) {
        val angle=i*(2.0*Math.PI/segments)
        val x=cos(angle).toFloat();val y=sin(angle).toFloat()
        for(r in radii) {
            val actual=OnboardingRingAppearance.radialPosition(r,ratio)
            positions+=Vector3(x*actual,y*actual,0f)
            uv+=Vector2(.5f+x*r,.5f-y*r)
        }
        if(i>0)for(j in 0 until radii.lastIndex) {
            val a=(i-1)*radii.size+j;val b=i*radii.size+j
            indices.add(a);indices.add(b);indices.add(a+1)
            indices.add(a+1);indices.add(b);indices.add(b+1)
        }
    }
    return MeshModel(positions,indices,uv0=uv)
}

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
        private var mesh=scene.resources.surfaceMesh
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
        fun setVisual(value: Material,geometry:MeshResource=scene.resources.surfaceMesh) {
            if(material===value && mesh===geometry)return
            material=value;mesh=geometry
            entity.components.set(ModelComponent(geometry,value))
            scene.drawLayers.refresh(entity)
        }
        fun refreshGeometry() {
            entity.components.get<ModelComponent>()?.mesh=mesh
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
    private var ringMesh:MeshResource?=null
    private var ringRatio:Float?=null

    private fun updateRingGeometry(target:OnboardingHighlightTarget):MeshResource {
        val viewer=scene.smallContainerViewer()
        val diameter=target.widthM*target.pose.scale
        val ratio=viewer?.let {OnboardingRingAppearance.meshRatio(
            OnboardingRingAppearance.strokeRatio(diameter,(target.pose.position-it).length()))}
            ?: ringRatio ?: 1f
        if(ratio!=ringRatio) {
            val model=onboardingRingMesh(ratio)
            val old=ringMesh
            if(old!=null && old.replaceWithMeshModel(model)) {
                base.refreshGeometry();light.refreshGeometry()
            } else {
                ringMesh=MeshResource.createWithMeshModel(model,name="onboarding-reticle").also {it.toGlobal()}
                // Transfer both leaves before releasing the old shared mesh.
                base.setVisual(ring,checkNotNull(ringMesh));light.setVisual(sweep,checkNotNull(ringMesh))
                old?.close()
            }
            ringRatio=ratio
        }
        return checkNotNull(ringMesh)
    }

    fun show(value: OnboardingHighlightTarget?,opacity: Float,time: Long=0L,reduced: Boolean=false) {
        if(value==null || opacity<=0f) {base.hide();light.hide();return}
        val pose=value.pose
        if(value.region) {
            val aspect=(value.widthM/value.heightM*20f).roundToInt().coerceAtLeast(1)
            val frame=frames.getOrPut(aspect) {
                val texture=frameTexture(aspect/20f)
                Frame(texture,material(texture))
            }
            base.setVisual(frame.material)
            base.present(value,pose.rotation,opacity)
            light.hide()
        } else {
            val geometry=updateRingGeometry(value)
            base.setVisual(ring,geometry)
            light.setVisual(sweep,geometry)
            base.present(value,pose.rotation,opacity)
            val angle=if(reduced)0f else ((time%4_600_000_000L)/4_600_000_000.0*2.0*Math.PI).toFloat()
            light.present(value,pose.rotation.times(Quat(Vector3(0f,0f,1f),angle)).normalize(),opacity)
        }
    }
    override fun close() {
        light.close();base.close();ringMesh?.close();ringMesh=null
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
    val radius=size*OnboardingRingAppearance.TextureRadius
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
