package com.zkwz.spatialstudio.windowhost

import android.graphics.*
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import kotlin.math.*

internal object ModelControlDimensions {
    const val CORNER_SIZE_M=.064f
    const val VISUAL_PLANE_Z_M=.004f
    // Quiet neutral affordances; intensity follows the actual interaction state.
    val CORNER_COLOR=Color.rgb(206,216,230)
}

internal object WindowDragHandleVisual {
    val contours by lazy {
        ModelContours.pill(ShellFrameLayout.HANDLE_VISUAL_HEIGHT / (2f * ShellFrameLayout.HANDLE_VISUAL_WIDTH))
    }

    fun create(scene: ImmersiveScene, entity: Entity) = ModelControlVisual(
        scene.occlusion.controlExecutor, entity, scene.resources.controlSquareMesh(ShellFrameLayout.HANDLE_VISUAL_WIDTH),
        scene.resources.takeControlTarget(ModelControlAppearance.HANDLE), contours,
        ModelWindowChrome.HANDLE_COLOR, ModelControlAppearance.HANDLE,
    )
}

/** Normalised visible contours, used by both the control presentation and the group caster. */
internal object ModelContours {
    val rectangle=listOf(listOf(0f to 0f,1f to 0f,1f to 1f,0f to 1f))
    fun pill(radiusX: Float): List<List<Pair<Float,Float>>> {
        require(radiusX>0f && radiusX<=.5f)
        val points=ArrayList<Pair<Float,Float>>(18)
        for(i in 0..8) {val a=-PI.toFloat()/2f+PI.toFloat()*i/8f;points+=(1f-radiusX)+radiusX*cos(a) to .5f+.5f*sin(a)}
        for(i in 0..8) {val a=PI.toFloat()/2f+PI.toFloat()*i/8f;points+=radiusX+radiusX*cos(a) to .5f+.5f*sin(a)}
        return listOf(points)
    }
    fun corner(side: Int): List<List<Pair<Float,Float>>> {
        val vertex=ShellFrameLayout.CORNER_VERTEX_OFFSET
        val radius=.018f;val leg=.017f;val halfStroke=.0013f
        val cx=vertex-radius;val cy=-vertex+radius
        val start=cx-leg;val end=cy+leg
        val points=ArrayList<Pair<Float,Float>>(48)
        fun point(x: Float,y: Float) {
            points+=(.5f+side*x/ModelControlDimensions.CORNER_SIZE_M) to
                (.5f-y/ModelControlDimensions.CORNER_SIZE_M)
        }
        point(start,-vertex-halfStroke);point(cx,-vertex-halfStroke)
        for(i in 0..12) {
            val a=-PI.toFloat()/2f+i*PI.toFloat()/24f
            point(cx+(radius+halfStroke)*cos(a),cy+(radius+halfStroke)*sin(a))
        }
        point(vertex+halfStroke,end)
        for(i in 0..6) {
            val a=i*PI.toFloat()/6f
            point(vertex+halfStroke*cos(a),end+halfStroke*sin(a))
        }
        point(vertex-halfStroke,cy)
        for(i in 12 downTo 0) {
            val a=-PI.toFloat()/2f+i*PI.toFloat()/24f
            point(cx+(radius-halfStroke)*cos(a),cy+(radius-halfStroke)*sin(a))
        }
        point(start,-vertex+halfStroke)
        for(i in 0..6) {
            val a=PI.toFloat()/2f+i*PI.toFloat()/6f
            point(start+halfStroke*cos(a),-vertex+halfStroke*sin(a))
        }
        return listOf(points)
    }
}

/** Unbound GPU resources have no input identity and transfer to exactly one control visual. */
internal class ModelControlTarget(val appearance: ModelControlAppearance) : AutoCloseable {
    val width=when(appearance) {
        ModelControlAppearance.HANDLE ->256
        // 8:1 matches the 18 x 2.2 cm shared handle, so its end caps stay circular.
        ModelControlAppearance.CAPSULE ->512
        ModelControlAppearance.GAZE_DOT ->64
        else ->128
    }
    val height=when(appearance) {
        ModelControlAppearance.HANDLE,ModelControlAppearance.GAZE_DOT,ModelControlAppearance.CAPSULE ->64
        else ->128
    }
    val texture=ModelRenderTrace.section("ss.control.texture_create") {SurfaceRenderTexture(width,height).also {it.toGlobal()}}
    val surface=ModelRenderTrace.section("ss.control.surface_acquire") {checkNotNull(texture.acquireSurface())}
    val material=ModelRenderTrace.section("ss.control.material_create") {VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).also {
        it.bindSurfaceRenderTexture(texture);it.setDepthTest(false);it.setDepthWrite(false);it.toGlobal()
    }}
    override fun close() {surface.release();texture.close();material.close()}
}

/** A tiny GPU-backed visual leaf keeps the existing collision owner and hover transform.
 * This replaces unmaskable opaque model leaves; it never creates an Android input window. */
internal class ModelControlVisual(private val executor: java.util.concurrent.Executor,entity: Entity,mesh: MeshResource,private val target: ModelControlTarget,
    contours: List<List<Pair<Float,Float>>>,color: Int,appearance: ModelControlAppearance=ModelControlAppearance.SOLID) : AutoCloseable {
    private val surface=target.surface
    private val material=target.material
    // Private nodes contain no Compose/View subtree. Construct, record and retire on the same queue.
    // The immutable mesh is borrowed from ModelResources and closes with the Scene, not this leaf.
    private var renderer: HardwareRenderer?=null
    private var node: RenderNode?=null
    private val maskShader=ModelMaskShader()
    private val maskPaint=Paint().apply {blendMode=BlendMode.DST_OUT}
    private val baseContours=contours
    private val controlPaint=ModelControlPaint(contours,color,appearance)
    private data class Frame(val mask: ModelFeatherMask?,val previous: ModelFeatherMask?,val blend: Float,
        val grabbed: Boolean=false,val contours: List<List<Pair<Float,Float>>>?=null)
    @Volatile private var applied: Frame?=null
    @Volatile private var drawn=false
    val prepared get()=drawn
    @Volatile private var closed=false
    @Volatile private var failed=false
    @Volatile private var requested=Frame(null,null,1f)
    private val queued=java.util.concurrent.atomic.AtomicBoolean(false)
    init {entity.components.set(VideoComponent(mesh,material));draw(null)}
    fun draw(mask: ModelFeatherMask?,previous: ModelFeatherMask?=null,blend: Float=1f,
        grabbed: Boolean=false,contours: List<List<Pair<Float,Float>>>?=null) {
        if(closed)return
        val current=requested
        if(current.mask===mask && current.previous===previous && current.blend==blend &&
            current.grabbed==grabbed && current.contours===contours) {enqueue();return}
        requested=Frame(mask,previous,blend,grabbed,contours)
        enqueue()
    }
    private fun enqueue() {
        if(closed || failed || drawn && applied==requested || !queued.compareAndSet(false,true))return
        executor.execute {
            val frame=requested
            try {if(!closed)render(frame)}
            finally {queued.set(false);if(!closed && !failed && requested!==frame)enqueue()}
        }
    }
    private fun render(frame: Frame) {
        val renderer=renderer?:ModelRenderTrace.section("ss.control.renderer_create") {
            HardwareRenderer().apply {setOpaque(false);setSurface(surface)}
        }.also {renderer=it}
        val width=target.width;val height=target.height
        val node=node?:RenderNode("window-control").apply {setPosition(0,0,width,height)}.also {node=it}
        val mask=frame.mask
        val canvas=node.beginRecording(width,height)
        canvas.drawColor(Color.TRANSPARENT,BlendMode.CLEAR)
        val layer=canvas.saveLayer(0f,0f,width.toFloat(),height.toFloat(),null)
        val normalized=canvas.save()
        canvas.scale(width/64f,height/64f)
        controlPaint.updateContours(frame.contours?:baseContours)
        controlPaint.draw(canvas,frame.grabbed)
        canvas.restoreToCount(normalized)
        if(mask!=null || frame.previous!=null) {
            maskPaint.shader=maskShader.shader(mask,width.toFloat(),height.toFloat(),previous=frame.previous,blend=frame.blend)
            canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),maskPaint)
        }
        canvas.restoreToCount(layer);node.endRecording()
        renderer.setContentRoot(node)
        val flags=renderer.createRenderRequest().setVsyncTime(java.lang.System.nanoTime())
            .setFrameCommitCallback(executor) {if(!closed && !failed)drawn=true}.syncAndDraw()
        if(flags and (HardwareRenderer.SYNC_CONTEXT_IS_STOPPED or HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND)!=0) {
            failed=true;drawn=false
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "control_ui_raster",result="failed",fields=mapOf("flags" to flags.toString()))
        }
        applied=if(flags and (HardwareRenderer.SYNC_REDRAW_REQUESTED or HardwareRenderer.SYNC_FRAME_DROPPED)==0)frame else null
    }
    /** Explicit Debug capture of the real submitted control Surface, never production readback. */
    fun captureFrame(complete: (Bitmap?,Int)->Unit) {
        executor.execute {android.os.Handler(android.os.Looper.getMainLooper()).post {
            if(closed) {complete(null,android.view.PixelCopy.ERROR_SOURCE_NO_DATA);return@post}
            val bitmap=Bitmap.createBitmap(target.width,target.height,Bitmap.Config.ARGB_8888)
            android.view.PixelCopy.request(surface,bitmap,{code ->complete(bitmap,code)},android.os.Handler(android.os.Looper.getMainLooper()))
        }}
    }
    override fun close() {
        closed=true
        executor.execute {
            renderer?.destroy();renderer=null;node?.discardDisplayList();node=null
            android.os.Handler(android.os.Looper.getMainLooper()).post {target.close()}
        }
    }
}
