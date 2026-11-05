package com.zkwz.spatialstudio.windowhost

import android.graphics.*
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import kotlin.math.*

/** Normalised visible contours, used by both the control presentation and the group caster. */
internal object ModelContours {
    val rectangle=listOf(listOf(0f to 0f,1f to 0f,1f to 1f,0f to 1f))
    val handle=listOf((0..32).map {i ->
        val a=i*PI.toFloat()/16
        ((if(cos(a)>=0f).965f else .035f)+.035f*cos(a)) to (.5f+.5f*sin(a))
    })
    private fun circle(x: Float,y: Float,r: Float)=(0..31).map {val a=it*PI.toFloat()/16;(x+r*cos(a)) to (y+r*sin(a))}
    fun corner(side: Int): List<List<Pair<Float,Float>>> {
        fun point(x: Float,y: Float)=(.5f+(x+side*.019f)/.064f) to (.5f-(y-.019f)/.064f)
        fun rect(x: Float,y: Float,w: Float,h: Float)=listOf(point(x-w/2,y+h/2),point(x+w/2,y+h/2),point(x+w/2,y-h/2),point(x-w/2,y-h/2))
        val shapes=mutableListOf(rect(-side*.022f,.003f,.032f,.006f),rect(-side*.003f,.022f,.006f,.032f))
        for(i in 0..6) {
            val a=i*PI.toFloat()/12;val p=point(-side*(.01f-.007f*cos(a)),.01f-.007f*sin(a))
            shapes+=circle(p.first,p.second,.0032f/.064f)
        }
        return shapes
    }
}

/** A tiny GPU-backed visual leaf keeps the existing collision owner and hover transform.
 * This replaces unmaskable opaque model leaves; it never creates an Android input window. */
internal class ModelControlVisual(private val executor: java.util.concurrent.Executor,entity: Entity,width: Float,private val contours: List<List<Pair<Float,Float>>>,private val color: Int,height: Float=width) : AutoCloseable {
    private val texture=SurfaceRenderTexture(64,64).also {it.toGlobal()}
    private val surface=checkNotNull(texture.acquireSurface())
    private val mesh=MeshResource.createPlane(width,height).also {it.toGlobal()}
    private val material=VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).also {
        it.bindSurfaceRenderTexture(texture);it.setDepthTest(false);it.setDepthWrite(false);it.toGlobal()
    }
    private val renderer=HardwareRenderer().apply {setOpaque(false);setSurface(surface)}
    private val node=RenderNode("window-control").apply {setPosition(0,0,64,64)}
    private val maskShader=ModelMaskShader()
    private data class Frame(val mask: ModelFeatherMask?,val previous: ModelFeatherMask?,val blend: Float)
    @Volatile private var applied: Frame?=null
    @Volatile private var drawn=false
    @Volatile private var closed=false
    @Volatile private var requested=Frame(null,null,1f)
    private val queued=java.util.concurrent.atomic.AtomicBoolean(false)
    init {entity.components.set(VideoComponent(mesh,material));draw(null)}
    fun draw(mask: ModelFeatherMask?,previous: ModelFeatherMask?=null,blend: Float=1f) {
        if(closed)return
        requested=Frame(mask,previous,blend)
        enqueue()
    }
    private fun enqueue() {
        if(closed || drawn && applied==requested || !queued.compareAndSet(false,true))return
        executor.execute {
            try {if(!closed)render(requested)}
            finally {queued.set(false);if(!closed && applied!=requested)enqueue()}
        }
    }
    private fun render(frame: Frame) {
        val mask=frame.mask
        val canvas=node.beginRecording(64,64)
        canvas.drawColor(Color.TRANSPARENT,BlendMode.CLEAR)
        val layer=canvas.saveLayer(0f,0f,64f,64f,null)
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=this@ModelControlVisual.color}
        for(contour in contours) {
            val path=Path();contour.forEachIndexed {i,p ->if(i==0)path.moveTo(p.first*64,p.second*64)else path.lineTo(p.first*64,p.second*64)};path.close()
            canvas.drawPath(path,paint)
        }
        if(mask!=null || frame.previous!=null)canvas.drawRect(0f,0f,64f,64f,Paint().apply {shader=maskShader.shader(mask,64f,64f,previous=frame.previous,blend=frame.blend);blendMode=BlendMode.DST_OUT})
        canvas.restoreToCount(layer);node.endRecording()
        renderer.setContentRoot(node)
        renderer.createRenderRequest().setVsyncTime(java.lang.System.nanoTime()).syncAndDraw()
        drawn=true;applied=frame
    }
    override fun close() {
        closed=true
        executor.execute {
            renderer.destroy();node.discardDisplayList();surface.release()
            android.os.Handler(android.os.Looper.getMainLooper()).post {texture.close();material.close();mesh.close()}
        }
    }
}
