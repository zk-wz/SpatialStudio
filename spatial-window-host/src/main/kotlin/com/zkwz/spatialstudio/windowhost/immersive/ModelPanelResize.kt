package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.roundToInt

internal data class ModelPanelResizeSpec(val size: TranslationPanelSize,val begin: ()->Unit,
    val commit: (Float,Float)->Unit)

/** The ordinary frame and resize timeline, with an attached panel's left hinge and center anchor. */
internal class ModelPanelResize(val scene: ImmersiveScene,val window: ModelWindow,val entry: ModelPanelEntry) : AutoCloseable {
    val root=Entity().also {window.root.addChild(it);it.enabled=false}
    private val roundedPreview=ShellRoundedPreviewMesh()
    private val preview=Entity().also {
        root.addChild(it)
        it.components.set(ModelComponent(scene.resources.previewMesh,scene.resources.resizePreviewMaterial))
        it.enabled=false
    }
    private val previewOpacity=OpacityControllerComponent(0f).also {preview.components.set(it)}
    private val motion=ModelResizeMotion()
    private val frame=ShellWindowFrame(window,this)
    private var committed=entry.resizeSpec!!.size
    private var draft=committed
    private var initial=committed
    private var delta=Vector3.ZERO
    private var plane: ModelGesturePlane?=null
    private var active: ModelControl?=null
    private var dragging=false
    private var closed=false
    private var hinge=Vector3.ZERO
    private var baseRotation=Quat()
    private var shown=false
    private var ticket=0L
    private var geometrySize=draft
    var geometry=geometry(draft,1L);private set
    private val drawLease=scene.drawLayers.register(preview,window.id,
        {if(preview.enabledInHierarchy)ModelGeometry(geometry.widthPx,geometry.heightPx,geometry.revision,1f,1f)else null},
        sceneDepth={read ->preview.components.get<ModelComponent>()?.materials?.set(0,scene.resources.previewMaterial(ShellPreviewFace.RESIZE,read))}
    ) {scene.inputChildOrder(entry.key)}
    val alpha get()=motion.alpha
    val busy get()=motion.busy
    val visible get()=!closed && shown && !entry.retiring && window.root.enabledInHierarchy && !window.minimized
    val canResize get()=visible && motion.canBegin && (!motion.busy || !motion.released) && window.contentInteractive && scene.shell.isInteractive(window.id)

    init {frame.start()}

    private fun geometry(size: TranslationPanelSize,revision: Long)=ModelGeometry(
        (size.width*entry.pixelsPerDp).roundToInt(),(size.height*entry.pixelsPerDp).roundToInt(),revision,
        size.width*FULL_TRANSLATION_WIDTH_M/FULL_TRANSLATION_WIDTH_DP,
        size.height*FULL_TRANSLATION_WIDTH_M/FULL_TRANSLATION_WIDTH_DP)

    fun componentContext(control: ModelControl): ShellComponentContext {
        val owner=scene.shell.componentContext(window,control)
        val ready=scene.hostRasters[entry.key]?.framePrepared==true && !busy && window.contentInteractive
        return owner.copy(role=ShellComponentRole.FREE_WINDOW,ready=ready,frameReady=ready,
            visible=owner.visible && visible,captured=scene.confirmedControl(window.id,this)==control,ownerFrame=false)
    }

    /** Called by the existing panel placement path; its measured left edge remains the reference. */
    fun place(position: Vector3,rotation: Quat,widthM: Float,visible: Boolean) {
        baseRotation=rotation;hinge=position-rotation.rotateVector(Vector3(widthM/2f,0f,0f));shown=visible
        if(!busy && !dragging) {
            committed=entry.resizeSpec!!.size
            draft=committed
        }
        layout()
    }

    private fun layout() {
        if(geometrySize!=draft) {geometrySize=draft;geometry=geometry(draft,geometry.revision+1)}
        scene.setPanelTransform(root,hinge+baseRotation.rotateVector(Vector3(geometry.widthM/2f,0f,0f)),Vector3(1f),baseRotation)
        root.enabled=visible
        if(roundedPreview.update(preview,geometry.widthM,geometry.heightM,
            WORKSPACE_MANAGEMENT_CORNER_DP*FULL_TRANSLATION_WIDTH_M/FULL_TRANSLATION_WIDTH_DP,scene.resources.resizePreviewMaterial))
            scene.drawLayers.refresh(preview)
        preview.components.get<TransformComponent>()!!.apply {
            position=Vector3(0f,0f,.003f);scaleVector=Vector3(geometry.widthM,geometry.heightM,1f)
        }
        frame.layout()
    }

    fun targeted(control: ModelControl?,point: Vector3?) {frame.targeted(control,point)}
    fun controlSample(point: Vector3,source: Vector3)=
        if(scene.panels.modal(window.id))null else frame.controlSample(point,source)

    fun begin(control: ModelControl,point: Vector3,mouse: Boolean,viewer: Vector3?): Boolean {
        if(!canResize || !control.isResize)return false
        initial=entry.resizeSpec!!.size;committed=initial;draft=initial;delta=Vector3.ZERO
        active=control;dragging=true
        val origin=root.convertPositionTo(Vector3.ZERO,scene.owner)
        val rotation=root.convertRotationTo(Quat(),scene.owner)
        plane=if(mouse && viewer!=null)ModelGesturePlane(origin,rotation.rotateVector(Vector3(0f,0f,1f)),point,viewer)else null
        entry.resizeSpec!!.begin()
        motion.begin(java.lang.System.nanoTime())
        entry.attachmentResizing=busy
        return true
    }

    /** Accumulated movement is measured in the original plane, never in a relaid-out UI viewport. */
    fun drag(stageDelta: Vector3,viewer: Vector3?) {
        if(!dragging)return
        val control=active?:return
        val movement=if(viewer!=null)plane?.move(stageDelta,viewer)?:stageDelta else stageDelta
        delta+=root.convertPositionFrom(movement,scene.owner)-root.convertPositionFrom(Vector3.ZERO,scene.owner)
        val dpPerMeter=FULL_TRANSLATION_WIDTH_DP/FULL_TRANSLATION_WIDTH_M
        draft=TranslationPanelSize((initial.width+delta.x*dpPerMeter).coerceIn(300f,translationMaxWidthDp),
            (initial.height+2f*control.resizeY*delta.y*dpPerMeter).coerceIn(240f,1200f))
    }

    fun end(cancelled: Boolean) {
        if(closed || !dragging)return
        dragging=false;plane=null
        if(cancelled)draft=initial
        motion.release()
    }

    fun tick(now: Long) {
        if(closed)return
        val previous=motion.phase
        motion.advance(now)
        if(previous!=ModelResizeMotion.Phase.FAILED && motion.phase==ModelResizeMotion.Phase.FAILED) {
            val raster=scene.hostRasters[entry.key]
            val expected=geometry(draft,geometry.revision)
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "translation_resize",windowId=window.id.raw,result="frame_timeout",
                fields=mapOf("expected_width" to expected.widthPx.toString(),"expected_height" to expected.heightPx.toString(),
                    "actual_width" to (raster?.inputSize?.width?:0).toString(),"actual_height" to (raster?.inputSize?.height?:0).toString(),
                    "content_frame" to (raster?.contentFrameCommitted==true).toString()))
        }
        if(motion.needsCommit) {
            // No Compose size changes occur during the physical drag. The measured hinge
            // remains identical for both the old and the finally resized attachment.
            committed=draft
            ticket=motion.commit(now)
            entry.resizeSpec!!.commit(draft.width,draft.height)
            scene.hostRasters[entry.key]?.requestFrame()
        }
        if(motion.phase==ModelResizeMotion.Phase.WAITING_FRAME || motion.phase==ModelResizeMotion.Phase.FAILED) {
            val raster=scene.hostRasters[entry.key]
            val expected=geometry(draft,geometry.revision)
            if(raster?.contentFrameCommitted==true && raster.inputSize?.let {it.width==expected.widthPx && it.height==expected.heightPx}==true)
                motion.frame(ticket,now)
        }
        layout()
        preview.enabled=visible && busy
        previewOpacity.opacity=(1f-alpha)*entry.alpha
        frame.tick(now,dragging,active)
        entry.attachmentResizing=busy
        if(!busy)active=null
    }

    override fun close() {
        if(closed)return
        closed=true
        entry.attachmentResizing=false
        frame.close();drawLease.close()
        root.destroy();roundedPreview.close()
    }
}
