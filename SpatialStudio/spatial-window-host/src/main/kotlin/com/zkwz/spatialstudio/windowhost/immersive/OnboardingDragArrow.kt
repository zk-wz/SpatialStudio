package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.floor

/** All dimensions are Stage metres, not the changing visual scale of the dragged window. */
internal object OnboardingDragAppearance {
    const val DashLength=.034f
    const val DashGap=.034f
    const val DashStroke=.0045f
    const val DashTextureWidth=.060f
    const val DashTextureHeight=.030f
    const val HeadSize=.076f
    const val HeadReserve=.068f
    const val TravelSpeed=.045f // Stage metres per second, independent of route length.
    const val EdgeFade=.022f
    val pitch get()=DashLength+DashGap

    fun travelOffset(timeNanos: Long): Float {
        val period=pitch.toDouble()/TravelSpeed
        val seconds=timeNanos/1_000_000_000.0
        return ((seconds%period)*TravelSpeed).toFloat()
    }
    fun dashCount(length: Float,offset: Float=0f): Int =
        floor((length-HeadReserve+DashGap-offset)/pitch).toInt().coerceAtLeast(0)
    fun dashCenter(index: Int,offset: Float=0f): Float =
        index*pitch+DashLength/2f+offset
    fun dashCenters(length: Float,offset: Float=0f): List<Float> =
        List(dashCount(length,offset)){dashCenter(it,offset)}

}

internal data class GuideCurveSample(val position: Vector3,val tangent: Vector3)

/** A gently bowed cubic in Stage coordinates. The arc-length table makes sampling independent
 * of the nonlinear Bezier parameter and of the distance/scale of either window. */
internal class OnboardingGuideCurve(val start: Vector3,val end: Vector3,normal: Vector3,up: Vector3=Vector3(0f,1f,0f)) {
    companion object {private const val Steps=64}
    private val chord=end-start
    private val direction=chord.normalize()
    // A small secondary bend in the target's actual 3D reference frame keeps even a depth-only
    // route curved. Continuously blend it in as the primary screen-plane bow becomes smaller.
    private val lateral=Vector3.cross(normal,direction)
    private val auxiliary=Vector3.cross(up,direction)*((1f-lateral.length().coerceIn(0f,1f))*.75f)
    private val amplitude=minOf(chord.length()*.31f,.32f)
    private val first=start+chord/3f+(lateral+auxiliary*.65f)*amplitude
    private val second=start+chord*(2f/3f)+(lateral+auxiliary)*amplitude
    private val cumulative=FloatArray(Steps+1).also {table ->
        var previous=start
        for(i in 1..Steps) {
            val point=position(i.toFloat()/Steps)
            table[i]=table[i-1]+(point-previous).length()
            previous=point
        }
    }
    val length get()=cumulative.last()

    private fun position(t: Float): Vector3 {
        val u=1f-t
        return start*(u*u*u)+first*(3f*u*u*t)+second*(3f*u*t*t)+end*(t*t*t)
    }

    fun sample(distance: Float): GuideCurveSample {
        val arc=distance.coerceIn(0f,length)
        val found=cumulative.binarySearch(arc)
        val upper=(if(found>=0)found else -found-1).coerceIn(1,Steps)
        val fraction=(arc-cumulative[upper-1])/(cumulative[upper]-cumulative[upper-1])
        val t=(upper-1+fraction)/Steps
        val u=1f-t
        val tangent=((first-start)*(3f*u*u)+(second-first)*(6f*u*t)+(end-second)*(3f*t*t)).normalize()
        return GuideCurveSample(position(t),tangent)
    }
}

private fun perpendicular(direction: Vector3,normal: Vector3): Vector3 {
    var side=Vector3.cross(normal,direction)
    if(side.length()<.001f) {
        val axis=if(abs(direction.y)<.9f)Vector3(0f,1f,0f) else Vector3(0f,0f,1f)
        side=Vector3.cross(axis,direction)
    }
    return side.normalize()
}

/** The shared surface mesh and two immutable glow textures are reused by a variable number
 * of input-free leaves. Dragging updates transforms, never rebuilds/stretches a dash mesh. */
internal class OnboardingDragArrow(private val scene: ImmersiveScene) : AutoCloseable {
    private val dashTexture=directionTexture(false)
    private val headTexture=directionTexture(true)
    private fun material(texture: TextureResource)=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColorTexture(texture)
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthWrite(false);setDepthTest(false);toGlobal()
    }
    private val dashMaterial=material(dashTexture)
    private val headMaterial=material(headTexture)

    private inner class Leaf(material: Material,width: Float,height: Float) : AutoCloseable {
        val transform=TransformComponent().apply {scaleVector=Vector3(width,height,1f)}
        val alpha=OpacityControllerComponent(0f)
        val entity=Entity().also {
            scene.owner.addChild(it)
            it.components.set(transform)
            it.components.set(alpha)
            it.components.set(ModelComponent(scene.resources.surfaceMesh,material))
            it.enabled=false
        }
        // Independent top-most glyphs do not create one enormous family depth span.
        val draw=scene.drawLayers.register(entity,entity,alwaysOnTop=true) {0L}

        fun present(position: Vector3,tangent: Vector3,viewer: Vector3,opacity: Float) {
            val toward=viewer-position
            val projected=toward-tangent*Vector3.dot(toward,tangent)
            val y=if(projected.length()>.001f)Vector3.cross(projected.normalize(),tangent)
                else perpendicular(tangent,Vector3(0f,0f,1f))
            val z=Vector3.cross(tangent,y)
            val rotation=ModelSpatialDrag.rotationFromBasis(tangent,y,z)
            if(transform.position!=position)transform.position=position
            if(transform.quaternion!=rotation)transform.quaternion=rotation
            if(alpha.opacity!=opacity)alpha.opacity=opacity
            if(entity.enabled!=(opacity>0f))entity.enabled=opacity>0f
        }
        fun hide() {if(entity.enabled)entity.enabled=false}
        override fun close() {draw.close();entity.destroy()}
    }

    private data class CurveKey(val start: Vector3,val end: Vector3,val normal: Vector3,val up: Vector3)
    private data class Route(val curve: OnboardingGuideCurve,val tip: GuideCurveSample)
    private var routeKey: CurveKey?=null
    private var route: Route?=null
    private val dashes=ArrayList<Leaf>()
    private val head=Leaf(headMaterial,OnboardingDragAppearance.HeadSize,OnboardingDragAppearance.HeadSize)

    fun show(start: Vector3,end: Vector3,normal: Vector3,up: Vector3,viewer: Vector3,opacity: Float,phase: Float?,motionTimeNanos: Long?) {
        val appearance=OnboardingDragAppearance
        if((end-start).length()<=appearance.HeadReserve) {hide();return}
        val key=CurveKey(start,end,normal,up)
        if(key!=routeKey) {
            val curve=OnboardingGuideCurve(start,end,normal,up)
            route=Route(curve,curve.sample(curve.length))
            routeKey=key
            // Prepare the initial path during the existing cue-reading delay; no per-frame allocation
            // of entities unless the required number of fixed-length dashes actually grows.
            while(dashes.size<appearance.dashCount(curve.length))dashes+=Leaf(dashMaterial,appearance.DashTextureWidth,appearance.DashTextureHeight)
        }
        val active=checkNotNull(route)
        if(opacity<=0f) {hide();return}
        val length=active.curve.length
        val offset=motionTimeNanos?.let(appearance::travelOffset) ?: 0f
        val count=appearance.dashCount(length,offset)
        fun flow(distance: Float): Float {
            val p=phase?:return 0f
            val wave=minOf((p/.10f).coerceIn(0f,1f),((1f-p)/.12f).coerceIn(0f,1f))
            val crest=(1f-abs(distance/length-p)/.20f).coerceIn(0f,1f)
            return crest*crest*wave
        }
        for(index in 0 until count) {
            // Continuous arc-length translation; the immutable glyphs retain their physical width.
            // A complete segment fades in at the source and fades out before reaching the tip.
            val distance=appearance.dashCenter(index,offset)
            val sample=active.curve.sample(distance)
            val remaining=length-appearance.HeadReserve-distance-appearance.DashLength/2f
            val endFade=(remaining/appearance.EdgeFade).coerceIn(0f,1f)
            val startFade=if(motionTimeNanos==null)1f else
                ((distance-appearance.DashLength/2f)/appearance.EdgeFade).coerceIn(0f,1f)
            dashes[index].present(sample.position,sample.tangent,viewer,
                opacity*minOf(startFade,endFade)*(.54f+.46f*flow(distance)))
        }
        for(i in count until dashes.size)dashes[i].hide()
        // The front chevron's actual tip, not the centre of its texture, lies at the destination.
        val headCenter=active.tip.position-active.tip.tangent*((.5f-guideLeadChevron.tip)*appearance.HeadSize)
        head.present(headCenter,active.tip.tangent,viewer,opacity*(.88f+.12f*flow(length*.94f)))
    }

    fun hide() {dashes.forEach {it.hide()};head.hide()}
    override fun close() {
        dashes.forEach {it.close()};head.close()
        dashMaterial.close();headMaterial.close();dashTexture.close();headTexture.close()
    }
}

/** Same ice-blue/white dual chevrons, rounds, shadow and local glow as GuidePointer. The drawing
 * is generated once on the CPU; the Stage only samples the immutable texture afterwards. */
private fun directionTexture(head: Boolean): TextureResource {
    val size=128
    val height=if(head)size else size/2
    val bitmap=Bitmap.createBitmap(size,height,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }
    fun stroke(path: Path,width: Float,color: Color) {
        paint.shader=null;paint.style=Paint.Style.STROKE;paint.strokeWidth=width;paint.color=color.toArgb()
        canvas.drawPath(path,paint)
    }
    fun luminousStroke(path: Path,width: Float,color: Color) {
        stroke(path,width+8f,Color.Black.copy(alpha=.20f))
        stroke(path,width+16f,guidePointerAccent.copy(alpha=.045f))
        stroke(path,width+9f,guidePointerAccent.copy(alpha=.12f))
        stroke(path,width+4f,guidePointerAccent.copy(alpha=.27f))
        stroke(path,width,color)
    }
    if(head) {
        val haloX=.76f*size;val centerY=.5f*size
        paint.style=Paint.Style.FILL
        paint.shader=RadialGradient(haloX,centerY,.39f*size,
            intArrayOf(guidePointerAccent.copy(alpha=.27f).toArgb(),guidePointerAccent.copy(alpha=.10f).toArgb(),Color.Transparent.toArgb()),
            floatArrayOf(0f,.46f,1f),Shader.TileMode.CLAMP)
        canvas.drawCircle(haloX,centerY,.39f*size,paint)
        fun chevron(spec: GuideChevron,color: Color) {
            val path=Path().apply {
                moveTo((1f-spec.shoulder)*size,(.5f-spec.halfSpan)*size)
                lineTo((1f-spec.tip)*size,.5f*size)
                lineTo((1f-spec.shoulder)*size,(.5f+spec.halfSpan)*size)
            }
            luminousStroke(path,spec.stroke*size/42f,color)
        }
        chevron(guideRearChevron,guidePointerAccent.copy(alpha=.82f))
        chevron(guideLeadChevron,Color.White)
    } else {
        val appearance=OnboardingDragAppearance
        val thickness=appearance.DashStroke/appearance.DashTextureWidth*size
        val span=appearance.DashLength/appearance.DashTextureWidth*size
        val centerY=height/2f
        val start=(size-span)/2f
        val end=(size+span)/2f
        // A tapered, rounded light trace. Its positive-X end follows the real curve tangent,
        // so even between pulses the subtle gradient indicates which way to drag.
        fun trace(half: Float,extension: Float,colors: IntArray) {
            val left=start-extension
            val right=end+extension
            val span=right-left
            val path=Path().apply {
                moveTo(left,centerY)
                cubicTo(left+span*.22f,centerY-half*.16f,right-span*.37f,centerY-half,right-half,centerY-half)
                cubicTo(right-half*.42f,centerY-half,right,centerY-half*.55f,right,centerY)
                cubicTo(right,centerY+half*.55f,right-half*.42f,centerY+half,right-half,centerY+half)
                cubicTo(right-span*.37f,centerY+half,left+span*.22f,centerY+half*.16f,left,centerY)
                close()
            }
            paint.style=Paint.Style.FILL
            paint.shader=LinearGradient(left,centerY,right,centerY,colors,floatArrayOf(0f,.38f,.80f,1f),Shader.TileMode.CLAMP)
            canvas.drawPath(path,paint)
            paint.shader=null
        }
        // Feathered halos are intentionally low contrast; the delicate core is brighter
        // at the nose but never has the harsh rectangular stroke of a road marking.
        trace(thickness*1.75f,thickness*.85f,intArrayOf(
            Color.Transparent.toArgb(),guidePointerAccent.copy(alpha=.025f).toArgb(),
            guidePointerAccent.copy(alpha=.10f).toArgb(),Color.Transparent.toArgb()))
        trace(thickness*1.05f,thickness*.40f,intArrayOf(
            Color.Transparent.toArgb(),guidePointerAccent.copy(alpha=.10f).toArgb(),
            guidePointerAccent.copy(alpha=.30f).toArgb(),guidePointerAccent.copy(alpha=.08f).toArgb()))
        trace(thickness*.5f,0f,intArrayOf(
            Color.Transparent.toArgb(),guidePointerAccent.copy(alpha=.48f).toArgb(),
            guidePointerAccent.copy(alpha=.94f).toArgb(),Color.White.copy(alpha=.90f).toArgb()))
    }
    return try {TextureResource.create(bitmap).also {it.toGlobal()}} finally {bitmap.recycle()}
}
