package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color

import android.view.Surface
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.*
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

internal data class ModelHit(val window: ModelWindow, val control: ModelControl, val panel: ModelPanelResize? = null)

internal fun hostFrameMatchesLogicalSize(requested: ShellContentSize, committed: ShellContentSize?,
    logicalRevision: Long, rasterRevision: Long, confirmedRevision: Long): Boolean =
    committed == requested && confirmedRevision == logicalRevision && confirmedRevision == rasterRevision

/** Fit the real drawing surface, not the logical window. Density uses the unrounded
 * uniform fit; deriving it again from the truncated pixel width changes dp layout. */
internal fun ModelGeometry.hostBodyRaster(maxWidth: Int,maxHeight: Int,uiScale: Float): ModelGeometry {
    val fit=minOf(1f,maxWidth.toFloat()/widthPx,maxHeight.toFloat()/heightPx)
    if(fit==1f && hostRenderScale==uiScale)return this
    return ModelGeometry((widthPx*fit).toInt().coerceAtLeast(1),(heightPx*fit).toInt().coerceAtLeast(1),
        revision,widthM,heightM,hostRenderScale=fit*uiScale)
}

private val loadingPreviewTint = Color(.48f,.50f,.53f,.58f)

/** One scene-owned resource pool; instance transforms and hit shapes remain independent. */
internal class ModelResources : AutoCloseable {
    val passthroughParticleTextures = PassthroughParticleTextures()
    private val orbResources = lazy(::ShellOrbResources)
    val orb get() = orbResources.value
    val surfaceMesh=ModelRenderTrace.section("ss.surface.mesh_create") {MeshResource.createPlane(1f,1f).also {it.toGlobal()}}
    val previewMesh=MeshResource.createPlane(1f,1f,.012f).also {it.toGlobal()}
    private fun loadingMaterial(depthTest: Boolean)=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(loadingPreviewTint.red,loadingPreviewTint.green,loadingPreviewTint.blue,1f));setCullingMode(MaterialCullingMode.NONE)
        setOpacity(loadingPreviewTint.alpha);setDepthWrite(false);setDepthTest(depthTest);toGlobal()
    }
    val loadingPreviewMaterial=loadingMaterial(false)
    private val depthLoadingMaterial=lazy { loadingMaterial(true) }
    // Preview glass textures and the separate cold-loading placeholder are Stage-owned.
    private val resizeGlassTexture = lazy { ShellPreviewAppearance.texture(ShellPreviewFace.RESIZE) }
    private val landingGlassTexture = lazy { ShellPreviewAppearance.texture(ShellPreviewFace.LANDING) }
    private val managedResizeGlassTexture = lazy { ShellPreviewAppearance.texture(ShellPreviewFace.MANAGED_RESIZE) }
    private val resizeGlassMaterial = lazy { ShellPreviewAppearance.material(resizeGlassTexture.value) }
    private val landingGlassMaterial = lazy { ShellPreviewAppearance.material(landingGlassTexture.value) }
    private val managedResizeGlassMaterial = lazy { ShellPreviewAppearance.material(managedResizeGlassTexture.value) }
    private val depthResizeMaterial = lazy { ShellPreviewAppearance.material(resizeGlassTexture.value, depthTest=true) }
    private val depthManagedResizeMaterial = lazy { ShellPreviewAppearance.material(managedResizeGlassTexture.value, depthTest=true) }
    val resizePreviewMaterial get() = resizeGlassMaterial.value
    val landingPreviewMaterial get() = landingGlassMaterial.value
    fun previewMaterial(face: ShellPreviewFace?, readDepth: Boolean = false) = when (face) {
        ShellPreviewFace.MANAGED_RESIZE -> (if (readDepth) depthManagedResizeMaterial else managedResizeGlassMaterial).value
        ShellPreviewFace.RESIZE -> (if (readDepth) depthResizeMaterial else resizeGlassMaterial).value
        ShellPreviewFace.LANDING -> landingGlassMaterial.value
        null -> if (readDepth) depthLoadingMaterial.value else loadingPreviewMaterial
    }
    /** Separate opacity for the curved candidate, shared immutable landing texture. */
    fun createCanopyGlassMaterial() = ShellPreviewAppearance.material(landingGlassTexture.value)
    val controlCornerMesh=ModelRenderTrace.section("ss.control.mesh_create") {
        MeshResource.createPlane(ModelControlDimensions.CORNER_SIZE_M,ModelControlDimensions.CORNER_SIZE_M).also {it.toGlobal()}
    }
    private val cursorTexture=android.graphics.Bitmap.createBitmap(32,48,android.graphics.Bitmap.Config.ARGB_8888).let {bitmap ->
        val path=android.graphics.Path().apply {moveTo(3f,3f);lineTo(3f,36f);lineTo(11f,29f);lineTo(18f,44f);lineTo(24f,41f);lineTo(17f,27f);lineTo(29f,27f);close()}
        val canvas=android.graphics.Canvas(bitmap)
        val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color=android.graphics.Color.BLACK;paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=3f;canvas.drawPath(path,paint)
        paint.color=android.graphics.Color.WHITE;paint.style=android.graphics.Paint.Style.FILL;canvas.drawPath(path,paint)
        TextureResource.create(bitmap).also {it.toGlobal()}
    }
    val cursorMesh=MeshResource.createPlane(.022f,.033f).also {it.toGlobal()}
    private fun pointerMaterial(depthTest: Boolean)=UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColorTexture(cursorTexture);setCullingMode(MaterialCullingMode.NONE);setDepthTest(depthTest);setDepthWrite(false);toGlobal()
    }
    val cursorMaterial=pointerMaterial(false)
    private val depthCursorMaterial=lazy { pointerMaterial(true) }
    fun cursorMaterial(readDepth: Boolean) = if (readDepth) depthCursorMaterial.value else cursorMaterial
    private val spareControls=ArrayDeque<ModelControlTarget>()
    private val warmControlTypes=arrayOf(ModelControlAppearance.GLOW_CORNER)
    val spareControlCount get()=spareControls.size
    /** Allocate the ordinary resize face before the first hand pinch, on the existing idle frame clock. */
    fun prepareResizePreviewStep(): Boolean {
        if(!resizeGlassTexture.isInitialized()) {resizeGlassTexture.value;return true}
        if(!resizeGlassMaterial.isInitialized()) {resizeGlassMaterial.value;return true}
        return false
    }
    fun prepareControlStep(): Boolean {
        val type=warmControlTypes.firstOrNull {appearance ->spareControls.none {it.appearance==appearance}}?:return false
        spareControls.addLast(ModelControlTarget(type))
        return true
    }
    fun takeControlTarget(appearance: ModelControlAppearance): ModelControlTarget {
        val index=spareControls.indexOfFirst {it.appearance==appearance}
        return if(index<0)ModelControlTarget(appearance)else spareControls.removeAt(index)
    }
    private val squareMeshes=mutableMapOf<Float,MeshResource>()
    fun controlSquareMesh(width: Float): MeshResource = when(width) {
        1f ->surfaceMesh
        ModelControlDimensions.CORNER_SIZE_M ->controlCornerMesh
        else ->squareMeshes.getOrPut(width) {MeshResource.createPlane(width,width).also {it.toGlobal()}}
    }
    override fun close() {
        if (orbResources.isInitialized()) orb.close()
        for (material in listOf(depthLoadingMaterial,depthResizeMaterial,depthManagedResizeMaterial,depthCursorMaterial)) {
            if (material.isInitialized()) material.value.close()
        }
        if (resizeGlassMaterial.isInitialized()) resizeGlassMaterial.value.close()
        if (landingGlassMaterial.isInitialized()) landingGlassMaterial.value.close()
        if (managedResizeGlassMaterial.isInitialized()) managedResizeGlassMaterial.value.close()
        if (resizeGlassTexture.isInitialized()) resizeGlassTexture.value.close()
        if (landingGlassTexture.isInitialized()) landingGlassTexture.value.close()
        if (managedResizeGlassTexture.isInitialized()) managedResizeGlassTexture.value.close()
        spareControls.forEach {it.close()};spareControls.clear();squareMeshes.values.forEach {it.close()};squareMeshes.clear();surfaceMesh.close();previewMesh.close();loadingPreviewMaterial.close();controlCornerMesh.close();cursorMaterial.close();cursorTexture.close();cursorMesh.close();passthroughParticleTextures.close()
    }
}

internal class ModelWindow(
    val id: WindowId,
    val scene: ImmersiveScene,
    var sizing: LinuxWindowSizing,
    val slot: Int,
    val hostContent: (@androidx.compose.runtime.Composable () -> Unit)? = null,
    val persistent: Boolean = false,
    initialWidthM: Float? = null,
    initialDesktopAlpha: Float = 1f,
    prepareHidden: Boolean = false,
    val recallInFullSpace: Boolean = slot >= 0 && !persistent && scene.host.registry.windows.value[id]?.recallInFullSpace != false,
    private val initialStageOffset: Vector3? = null,
    private val bindPlacement: ((ModelWindow) -> AutoCloseable)? = null,
) : AutoCloseable, ModelTitleDepthTarget {
    val root = Entity()
    internal val poseTarget = ShellTargetId.Window(id)
    private var poseBinding: AutoCloseable? = null
    private var poseLease: ShellPoseLease? = null
    internal var desktopAlpha = initialDesktopAlpha; private set
    internal var waitingForDesktopReveal = prepareHidden; private set
    internal var onboardingSuspended=false
        private set
    internal val presentationAvailable get() = placed && !minimized && !onboardingSuspended
    internal fun setOnboardingSuspended(value:Boolean) {
        if(onboardingSuspended==value)return
        onboardingSuspended=value
        syncRootVisibility()
        scene.syncGuestTier(this)
    }
    /** Host-side only: read by the raster effect each frame, never captured by composition. */
    internal var desktopEdgeFade: ModelEdgeFade? = null; private set
    internal val managed get() = id in scene.shellForWindow(id).desktop.state.value.membership
    internal val isNavigationBar get() = id == ShellNavigationBar.Window
    internal val hasWindowFrame get() = !isNavigationBar && bindPlacement == null
    private var attachedPlacement: AutoCloseable? = null
    internal val snapEdge get() = scene.windowSnap.edge(id)
    internal val canAdjustDepth get() = !managed && (hasWindowFrame || isNavigationBar) && snapEdge == null
    internal val prop = PropWindowPlacement(this)
    val plane = Entity()
    private val bodyVisual=Entity()
    val frame=ShellWindowFrame(this)
    var sideHandLocked by androidx.compose.runtime.mutableStateOf(scene.defaultHandLock(id))
    private val sideControlsOwner get() = scene.windowSnap.owner(id)?.let(scene.windows::get) ?: this
    val effectiveSideHandLocked get() = sideControlsOwner.sideHandLocked
    internal val dragHandleEntity get()=if(isNavigationBar)checkNotNull(scene.navigationBar.orb) else frame.dragHandleEntity
    private val sink get() = scene.sink
    private val savedPlacement=scene.host.workspace.presentation(id)?.takeIf {slot>=0 || persistent}
    private val fixedInitialOffset = when (id) {
        ShellNavigationBar.Window -> Vector3(0f, -.56f, -ModelWindowPlacement.ENTRY_DEPTH_M)
        else -> null
    }
    /** User intent is a single source in metadata; Stage retirement never rewrites it. */
    private val savedOptions=if(persistent)null else scene.host.workspace.metadata.get(id,ShellMetadata.windowOptions)
    internal val resizePolicy get() = scene.host.windowResizePolicy(id)
    private val resolvedPlacement=savedPlacement?.takeUnless {fixedInitialOffset != null}?.let {memory ->
        val owner=scene.stageReference()
        memory.resolve(owner.position,owner.rotation,owner.scale)
    }
    private val logicalDensity=scene.host.immersiveLogicalDensity(id)
    internal var pixelsPerMeter=savedPlacement?.pixelsPerMeter?:initialWidthM?.let {sizing.width/it}
        ?: (ModelWindowPlacement.layoutPixelsPerMeter(scene.defaultPixelsPerMeter(),logicalDensity) /
            scene.host.windowZoomFactor(id))
        private set
    internal val freeReferenceDistance get()=distanceScale.referenceDistance
    internal val freeDistanceScaleBase get()=distanceScale.baseScale
    private val distanceScale=ModelDistanceScale(savedPlacement?.referenceDistance,savedPlacement?.distanceScaleBase?:1f)
    private var visualScale=resolvedPlacement?.scale?:1f
    private var initialDistanceChecked=false
    var geometry by androidx.compose.runtime.mutableStateOf(ModelGeometry(sizing.width, sizing.height, 1))
        private set
    /** Buffer geometry remains frozen while the lightweight outer geometry follows the pointer. */
    var contentGeometry by androidx.compose.runtime.mutableStateOf(geometry)
        private set
    /** Logical pixels this presentation really committed; null until its own first real frame. */
    internal val committedPresentationSize: ShellContentSize? get() = committedContent
    private var committedContent: ShellContentSize? = null
    /**
     * Visible body rect inside the committed Surface, in that Surface's physical pixels. The outer
     * frame, hit and occlusion follow this rect; the full texture stays the target's own size.
     */
    internal var committedViewport: androidx.compose.ui.unit.IntRect? = null
        private set
    private var committedViewportValue: androidx.compose.ui.unit.IntRect? = null
    /** Logical geometry of that committed frame; restoring a failed request returns to this boundary. */
    private var committedGeometry: ModelGeometry? = null
    /** Host raster geometry the committed logical size was rendered at; never the uncommitted request. */
    private var committedContentGeometry: ModelGeometry? = null
    // Only this window's producer observes the requested raster. The Stage, hit geometry,
    // screenshots and attachments keep consuming contentGeometry until the GPU commit.
    private var hostRequest by androidx.compose.runtime.mutableStateOf<HostBodyFrame?>(null)
    internal val hostFrame get()=checkNotNull(hostRequest)
    /** Target being prepared; the outer geometry does not follow it until a real frame commits. */
    private var requestedGeometry: ModelGeometry? = null
    /** Temporary managed-size draft; it never writes the committed geometry. */
    private var spanGeometry: ModelGeometry? = null
    internal val presentedGeometry: ModelGeometry get() = spanGeometry ?: geometry
    var contentAlpha by androidx.compose.runtime.mutableFloatStateOf(1f)
        private set
    // Keep UI density with the actual raster generation, including failed resize restoration.
    val hostDensityScale get()=contentGeometry.hostRenderScale
    private val hostBaseDensity=logicalDensity?.let {it/scene.host.immersiveContentScale(id)}
    internal fun hostRenderDensity(baseDensity: Float): Float = (hostBaseDensity ?: baseDensity)*hostDensityScale
    internal fun producerDensity(baseDensity: Float): Float = (hostBaseDensity ?: baseDensity)*hostFrame.raster.hostRenderScale
    val resizeMotion = ModelResizeMotion()
    val resizePhase get() = resizeMotion.phase
    /** A managed size draft owns only the presented geometry and the grey stand-in. */
    private var draftSpan=false
    internal val managedSpanDrafting get()=draftSpan
    internal var firstContentFrame by androidx.compose.runtime.mutableStateOf(false); private set
    var placed by androidx.compose.runtime.mutableStateOf(resolvedPlacement!=null); private set
    /**
     * Host content readiness is a Compose observation, not a plain map probe. The attachment's
     * pointerInput and the central exposure policy must recompose when the real raster becomes
     * visible; otherwise a first-frame race leaves the whole Host body consuming input forever.
     */
    internal var hostBodyVisible by androidx.compose.runtime.mutableStateOf(false); private set
    private val bodyPixelsReady get() = if(hostContent!=null) hostBodyVisible else firstContentFrame
    val contentInteractive get() = placed && !minimized && !resizeMotion.busy && !draftSpan &&
        pendingTarget==null && bodyPixelsReady
    val canResize get() = placed && !sizing.isFullyFixed && resizeMotion.canBegin &&
        (pendingTarget==null || resizeMotion.phase==ModelResizeMotion.Phase.FAILED) && (hostContent!=null || firstContentFrame)
    private class Target(val texture: SurfaceRenderTexture, val surface: Surface, val material: VideoMaterial,
        val geometry: ModelGeometry) : AutoCloseable {
        private var closed=false
        private var captures=0
        fun retainCapture() {captures++}
        fun releaseCapture() {if(--captures==0 && closed)releaseResources()}
        private fun releaseResources() {surface.release();texture.close();material.close()}
        override fun close() {if(closed)return;closed=true;if(captures==0)releaseResources()}
    }
    private var activeTarget: Target? = null
    private var pendingTarget by androidx.compose.runtime.mutableStateOf<Target?>(null)
    /** Actual producer endpoint; the retained committed texture can outlive a detached producer. */
    private var attachedTarget: Target? = null
    private val retired = ArrayDeque<Pair<Target, Long>>()
    fun countSurfaceTargets(result: ModelSurfaceTargets) {
        // attachedTarget is a producer alias of active/pending, never a third allocation.
        activeTarget?.geometry?.let {result.active.add(it.widthPx,it.heightPx)}
        pendingTarget?.geometry?.let {result.candidate.add(it.widthPx,it.heightPx)}
        for((target,_) in retired)result.awaitingRetirement.add(target.geometry.widthPx,target.geometry.heightPx)
    }
    private var frameNumber = 0L
    var targetsCreated = 0; private set
    internal fun captureFrame(complete: (android.graphics.Bitmap?,Int)->Unit) {
        val target=activeTarget
        if(closed || !firstContentFrame || target==null) {complete(null,android.view.PixelCopy.ERROR_SOURCE_NO_DATA);return}
        val bitmap=android.graphics.Bitmap.createBitmap(target.geometry.widthPx,target.geometry.heightPx,android.graphics.Bitmap.Config.ARGB_8888)
        copyFrame(bitmap,null) {code ->complete(bitmap,code)}
    }
    /** User capture shares the retained producer target and crops out its transparent frame. */
    internal fun captureContent(bitmap: android.graphics.Bitmap,complete: (Int)->Unit) {
        val viewport=committedViewport?.let {android.graphics.Rect(it.left,it.top,it.right,it.bottom)}
        copyFrame(bitmap,viewport,complete)
    }
    private fun copyFrame(bitmap: android.graphics.Bitmap,crop: android.graphics.Rect?,complete: (Int)->Unit) {
        val target=activeTarget
        if(closed || !firstContentFrame || target==null) {complete(android.view.PixelCopy.ERROR_SOURCE_NO_DATA);return}
        val hold=scene.holdCapture(id)
        target.retainCapture()
        try {
            android.view.PixelCopy.request(target.surface,crop,bitmap,{code ->
                try {complete(code)}finally {target.releaseCapture();hold.close()}
            },android.os.Handler(android.os.Looper.getMainLooper()))
        } catch(error: IllegalArgumentException) {
            target.releaseCapture();hold.close()
            complete(android.view.PixelCopy.ERROR_SOURCE_INVALID)
        }
    }
    internal var hostDrawWidth=0
    internal var hostDrawHeight=0
    internal var hostBodyInitializations=0
    internal var hostFrames=0
    private var hostConfirmedRevision=-1L
    internal var hostUiView: android.view.View?=null
    internal val resizeControlsVisible get()=frame.resizeControlsVisible
    private var pendingTicket = 0L
    private var pausedAt: Long? = null
    private var frameWhilePaused=false
    private val roundedResizePreview=ShellRoundedPreviewMesh()
    private val preview = Entity()
    private val contentOpacity = OpacityControllerComponent(1f)
    private val familyOpacity = OpacityControllerComponent(initialDesktopAlpha)
    private val previewOpacity = OpacityControllerComponent(0f)
    private var previewGlassFace: ShellPreviewFace? = null
    var minimized by androidx.compose.runtime.mutableStateOf(false)
        private set
    val occlusion=ModelOcclusionVisual()
    private var occlusionLease: AutoCloseable?=null
    private var contentHitLease: AutoCloseable?=null
    private class PointerSurface {
        val entity=Entity()
        var geometry: ModelGeometry?=null
        var lease: AutoCloseable?=null
    }
    private val pointerSurfaces=mutableMapOf<ModelPointerSupport,PointerSurface>()
    private var bodyComponentLease: ShellComponentLease?=null
    private var bodyExposure=ShellComponentExposure.INTERACTIVE
    internal val bodyFocusOnly get()=bodyExposure==ShellComponentExposure.FOCUS_ONLY
    private val bodyInput get()=bodyExposure==ShellComponentExposure.INTERACTIVE || bodyFocusOnly
    private val bodyOccluding get()=bodyExposure!=ShellComponentExposure.NONE
    private val bodyVisible get()=bodyExposure!=ShellComponentExposure.NONE
    val chromeOcclusions=ModelChromePart.entries.associateWith {ModelOcclusionVisual()}
    val chromeKeys=ModelChromePart.entries.map {scene.chromeKey(id,it)}
    var pinned by androidx.compose.runtime.mutableStateOf(savedOptions?.pinned==true)
        private set
    val hasExpandableChrome get()=!persistent && hasWindowFrame
    var chromeProgress by androidx.compose.runtime.mutableFloatStateOf(0f)
        private set
    private val chromeMotion=ModelChromeMotion()
    // Composition needs membership changes, not every intermediate opacity sample.
    private val chromeVisibility=androidx.compose.runtime.derivedStateOf {chromeProgress>0f}
    val chromeVisible get()=chromeVisibility.value
    /** Read only on explicit debug state requests; never records input coordinates or text. */
    internal fun chromeState()=mapOf(
        "progress" to chromeProgress,"near" to chromeNear,"gazeNear" to chromeGazeNear,
        "pressed" to chromePressed,"dragging" to dragging,"collapsedHandleGrab" to draggingCollapsedHandle,
        "hostHover" to scene.uiInput.hoversChrome(id),"hostCapture" to scene.uiInput.capturesChrome(id),
        "persistent" to persistent,"managed" to managed)
    internal val titleDragReady get()=scene.hostRasters[chromeKeys[ModelChromePart.TITLE.ordinal]]?.framePrepared==true
    internal val dragHandlePrepared get()=titleDragReady || frame.dragHandlePrepared
    private var chromeNear=false
    private var chromeGazeNear=false
    private var chromeHeldByGaze=false
    private var chromeLastNear=0L
    var chromePressed=false
        internal set
    private var sentMask: ModelFeatherMask?=null
    private var sentPreviousMask: ModelFeatherMask?=null
    private var sentMaskBlend=-1f
    private var maskSent=false
    private var appliedContentAlpha=-1f
        private var closed = false
    private var gesturePlane: ModelGesturePlane? = null
    private var mouseDragging=false
    private var draggingCollapsedHandle=false
    fun isCollapsedHandle(entity: Entity?)=hasWindowFrame && entity===dragHandleEntity && chromeProgress==0f
    private var mouseDragInput: ModelMouseDragInput?=null
    private var spatialDrag: ModelSpatialDrag?=null
    internal var dragTrace: ModelDragTrace?=null
        private set
    private fun finishTrace(phase: String) {dragTrace?.mark(phase);dragTrace=null}
    private var titleDepthMotion: ModelTitleDepthMotion?=null
    private var titleDepthSubmitted=false
    internal var mouseTitlePivot: Vector3?=null
        private set
    internal val finishingTitleDepth get()=!dragging && titleDepthMotion!=null
    internal val automaticPoseMotion get() = !dragging &&
        (spatialDrag?.settled == false || titleDepthMotion?.settled == false || prop.landingActive) && !minimized
    internal val hasPresentationMotion get()=dragging || spatialDrag!=null || titleDepthMotion!=null || resizeMotion.busy
    private var presentationTime: Long?=null
    private var presentationDelta=0f
    private val cursor=Entity()
    private var resizeStart: Pair<ModelGeometry, Vector3>? = null
    private var resizeDelta = Vector3.ZERO
    private var resizeControl: ModelControl? = null
    private var resizeSnapEdge: ShellWindowSnapEdge? = null
    private var activeControl: ModelControl? = null
    private var proposed: Pair<Int, Int>? = null
    private var finalRequested = false
    private var queuedSizing: LinuxWindowSizing? = null
    /**
     * One real free distance baseline is still owed: the first free presentation, a management
     * exit, or a user gesture that could not reach a real viewer. Every settle gate below is the
     * only place this becomes false.
     */
    private var freeBaselinePending = true
    private var pendingReleasePose: ShellPose? = null
    /**
     * Logical size a user's own resize gesture requested. This instance-local intent is consumed
     * only by that request's real committed frame; management quantization and failures never set it.
     */
    private var userResizeIntent: ShellContentSize? = null
    private var resizeCancelled = false
    /** BODY exposure owns these draw leases together: NONE retires them, the next visible exposure recreates them. */
    private val bodyDrawLeases=mutableListOf<AutoCloseable>()
    var dragging = false
        private set
    /** True while a pointer or hand gesture owns this window's pose or resize transaction. */
    val manipulating get() = dragging
    /** Full texture plane offset that centres the committed visible body on the frame root. */
    internal val viewportOffset: Vector3 get() {
        val viewport=committedViewport
        val target=activeTarget
        if(hostContent!=null || viewport==null || target==null)return Vector3.ZERO
        val tw=target.geometry.widthPx.toFloat();val th=target.geometry.heightPx.toFloat()
        if(tw<=0f || th<=0f || pixelsPerMeter<=0f)return Vector3.ZERO
        return Vector3(
            (tw/2f-(viewport.left+viewport.width/2f))*contentGeometry.widthM/tw,
            ((viewport.top+viewport.height/2f)-th/2f)*contentGeometry.heightM/th,
            0f)
    }
    val contentOffset get() = viewportOffset + if (!resizeMotion.busy) Vector3.ZERO else {
        val control = resizeControl ?: ModelControl.RESIZE_RIGHT
        val offset = ShellFrameLayout.contentOffset(control,
            contentGeometry.widthM, contentGeometry.heightM, geometry.widthM, geometry.heightM)
        resizeSnapEdge?.resizeShift(control, offset) ?: offset
    }

    init {
        scene.owner.addChild(root)
        root.components.set(familyOpacity)
        root.addChild(plane)
        plane.addChild(bodyVisual)
        root.addChild(preview)
        root.addChild(cursor)
        cursor.components.set(ModelComponent(scene.resources.cursorMesh,scene.resources.cursorMaterial))
        cursor.enabled=false
        plane.components.set(contentOpacity)
        preview.components.set(ModelComponent(scene.resources.previewMesh, scene.resources.loadingPreviewMaterial))
        preview.components.set(previewOpacity)
        preview.enabled = false

        poseBinding=scene.scheduler.bindWindow(this)
        resolvedPlacement?.let {presentImmediate(it)}
        layout()
        syncRootVisibility()
    }

    fun start() {
        sizing=normalizedSizing(sizing)
        geometry=ModelGeometry(sizing.width,sizing.height,geometry.revision+1,sizing.width/pixelsPerMeter)
        contentGeometry=if(hostContent==null)geometry else hostGeometry(geometry)
        if (bindPlacement != null) {
            attachedPlacement = bindPlacement.invoke(this)
            placed = true
            syncRootVisibility()
        }
        if(hostContent!=null)hostRequest=HostBodyFrame(this,contentGeometry,ShellContentSize(geometry.widthPx,geometry.heightPx),pendingTicket)
        if(hostContent==null) {
            activeTarget=createTarget(linuxTargetGeometry(geometry))
            bindVisual(checkNotNull(activeTarget))
            attachTarget(checkNotNull(activeTarget))
        }
        scene.targets[root]=ModelHit(this,ModelControl.CONTENT)
        // Central role policy owns both real input and effect leases; NONE retires them, never fakes input.
        bodyComponentLease=scene.components.register(ShellComponentSpec(
            "body-component-${id.raw}",poseTarget,ShellComponentKind.BODY,
            {scene.shellForWindow(id).componentContext(this)},
        ) {applyBodyExposure(it)})
        if(bodyExposure!=ShellComponentExposure.NONE)registerBodyLeases()
        scene.occlusion.setPinned(id,pinned)
        frame.start()
        plane.enabled=bodyVisible && hostContent!=null
        updatePreview()
        layout()
        if(!persistent && savedOptions?.minimized==true)minimize(true)
        prop.restore()
        // Teaching hosts receive their first pose from the shared lesson layout.
        if(slot>=0 && !placed && scene.host.registry.windows.value[id]?.onboardingOwned!=true)placeInitially()
    }

    private fun layout() {
        if(isNavigationBar)return
        frame.layout()
        layoutPointerSurfaces()
    }

    private fun layoutPointerSurfaces() {
        val margin=ShellFrameLayout.POINTER_MARGIN_M
        val halfWidth=geometry.widthM/2f
        val halfHeight=geometry.heightM/2f
        for((kind,surface) in pointerSurfaces) {
            val rect=when(kind) {
                ModelPointerSupport.BODY_MARGIN -> ShellFrameRect(-halfWidth-margin,-halfHeight-margin,
                    halfWidth+margin,halfHeight+margin)
                ModelPointerSupport.TITLE_GAP -> ShellFrameLayout.pointerTitleGap(
                    geometry.widthM,geometry.heightM,chromeVisible)
            }
            val current=surface.geometry
            if(current?.revision!=geometry.revision || current.widthM!=rect.width || current.heightM!=rect.height ||
                current.widthPx!=geometry.widthPx || current.heightPx!=geometry.heightPx)
                surface.geometry=ModelGeometry(geometry.widthPx,geometry.heightPx,geometry.revision,rect.width,rect.height)
            // The thin support is slightly behind the actual pixels so exact hits win over it.
            val transform=surface.entity.components.get<TransformComponent>()!!
            val position=Vector3(rect.centerX,rect.centerY,-.001f)
            if(transform.position!=position)transform.position=position
        }
    }

    private fun applyBodyExposure(value: ShellComponentExposure) {
        if(bodyExposure==value)return
        val wasNone=bodyExposure==ShellComponentExposure.NONE
        bodyExposure=value
        if(value==ShellComponentExposure.NONE) {
            contentHitLease?.close();contentHitLease=null
            closePointerSurfaces()
            occlusionLease?.close();occlusionLease=null
            releaseBodyDrawLeases()
            // Hide the existing presentation without closing its Surface/decoder: parking is a
            // separate lifecycle that really releases resources.
            plane.enabled=false;preview.enabled=false;cursor.enabled=false
        } else {
            if(wasNone)registerBodyLeases()
            // A static Guest may submit no further frame after its existing pixels become visible.
            plane.enabled=contentAlpha>0f && (hostContent!=null || firstContentFrame)
            updatePreview()
        }
        scene.invalidateMasks()
    }
    /** BODY draw leases exist only while the central policy exposes the body; VISUAL_ONLY still draws. */
    private fun registerBodyDrawLeases() {
        if(closed || bodyDrawLeases.isNotEmpty())return
        bodyDrawLeases+=scene.drawLayers.register(bodyVisual,id,{
            if(bodyVisible && hostContent==null && firstContentFrame)ModelGeometry(contentGeometry.widthPx,contentGeometry.heightPx,1,1f,1f)else null
        },ownsVideoMaterial=true){0L}
        // The grey size preview replaces the body, below the window's actual controls and panels.
        bodyDrawLeases+=scene.drawLayers.register(preview,id,
            {geometry.takeIf {bodyVisible && preview.enabledInHierarchy}?.copy(widthM=1f,physicalHeightM=1f)},sceneDepth={read ->
                preview.components.get<ModelComponent>()?.materials?.set(0,scene.resources.previewMaterial(previewGlassFace,read))
            }){1L}
        bodyDrawLeases+=scene.drawLayers.register(cursor,id,{if(bodyVisible && cursor.enabledInHierarchy)ModelGeometry(32,48,1,.022f,.033f)else null},
            sceneDepth={read ->cursor.components.get<ModelComponent>()?.materials?.set(0,scene.resources.cursorMaterial(read))}){3_000_000L}
    }
    private fun releaseBodyDrawLeases() {bodyDrawLeases.forEach {it.close()};bodyDrawLeases.clear()}
    private fun bodyHitVisible()=!closed && placed && !minimized && !resizeMotion.busy && root.enabledInHierarchy &&
        bodyInput && (hostContent==null || scene.bodyRaster(id)?.visible==true)

    internal fun pointerSupportVisible(kind: ModelPointerSupport): Boolean =
        scene.host.workspace.inputSource==WorkspaceInputSource.POINTER && bodyHitVisible() && hitMask(null).full &&
            (kind!=ModelPointerSupport.TITLE_GAP || dragHandlePrepared && scene.onboarding.permitsControl(this,ModelControl.DRAG))

    private fun closePointerSurfaces() {
        pointerSurfaces.values.forEach {surface ->
            surface.lease?.close()
            surface.entity.destroy()
        }
        pointerSurfaces.clear()
    }
    /** Existing hit/occlusion registrations are the only cache; eligibility stays in their predicates. */
    private fun registerBodyLeases() {
        registerBodyDrawLeases()
        if(closed)return
        if(occlusionLease==null)occlusionLease=scene.occlusion.register(id,id,null,root,{geometry},
            {!closed && !minimized && !resizeMotion.busy && root.enabledInHierarchy && !waitingForDesktopReveal && bodyOccluding &&
                (hostContent!=null || firstContentFrame)},
            occlusion,nativeMask=hostContent==null)
        if(contentHitLease==null)contentHitLease=scene.hitPlanes.register(id,id,root,{geometry},
            ::bodyHitVisible,
            hitMask={hitMask(null)},windowBody=true)
        if(pointerSurfaces.isEmpty()) {
            for(kind in ModelPointerSupport.entries) {
                if (kind == ModelPointerSupport.TITLE_GAP && !hasWindowFrame) continue
                val surface=PointerSurface()
                root.addChild(surface.entity)
                surface.entity.components.set(TransformComponent())
                surface.lease=scene.hitPlanes.register(surface.entity,id,surface.entity,{surface.geometry},{
                    pointerSupportVisible(kind)
                },order={-1L},pointerSupport=ModelHitPlanes.PointerSurface(id,kind))
                pointerSurfaces[kind]=surface
            }
            layoutPointerSurfaces()
        }
    }


    fun hoverControl(control: ModelControl?,gaze: Boolean,chrome: Boolean=false) {
        chromeNear=chrome || control==ModelControl.DRAG
        chromeGazeNear=chromeNear && gaze
    }
    // Recomputed by the scene at each draw-order sample, not retained across tracking changes.
    var sortDistance=0f
    var sortDepth=0f

    fun targeted(control: ModelControl?,point: Vector3?) {frame.targeted(control,point)}
    internal fun titlePivot(point: Vector3,viewer: Vector3,collapsedHandle: Boolean): Vector3? {
        // The navigation sphere supplies a real 3D grip instead of a rectangular title plane.
        if(isNavigationBar)return shellPose().relative(ShellPose(point)).position
        val planeZ=if(chromeVisible && !collapsedHandle)ModelWindowChrome.PLANE_Z_M else ModelControlDimensions.VISUAL_PLANE_Z_M
        return ModelTitleDepthMotion.localPivot(shellPose(),viewer,point,planeZ)
    }
    fun setOverlayEnabled(value: Boolean) {frame.setOverlayEnabled(value)}
    private fun animateControls(now: Long) {
        if(hasExpandableChrome) {
            val wasVisible=chromeVisible
            val holdingChrome=chromePressed || dragging && resizeStart==null || titleDepthMotion!=null || scene.uiInput.capturesChrome(id)
            // The drag discovery band covers only the title, whereas the opened bar also has real
            // action rasters. Their retained mouse hover keeps it open, but never freezes its timeline
            // as a press would or turns the buttons into drag targets.
            val pointerOnChrome=scene.host.workspace.inputSource==WorkspaceInputSource.POINTER && scene.uiInput.hoversChrome(id)
            if(chromeNear || pointerOnChrome || holdingChrome) {
                chromeLastNear=now
                chromeHeldByGaze=chromeNear && chromeGazeNear && !pointerOnChrome && !holdingChrome
            }
            val expanded=!minimized && !draggingCollapsedHandle && scene.windowSnap.titleAllowed(id) &&
                (scene.onboarding.forceDetachChrome(id) || scene.onboarding.forceMinimizeChrome(id) || snapEdge == ShellWindowSnapEdge.TOP || chromeNear ||
                    pointerOnChrome || holdingChrome || chromeLastNear!=0L && now-chromeLastNear<ModelChromeMotion.LEAVE_NS)
            chromeProgress=chromeMotion.update(expanded,now,holdingChrome)
            if(wasVisible!=chromeVisible)layout()
        }
        frame.tick(now,dragging,activeControl)
    }
    /** Change presentation units, not logical sizing or the Surface target. */
    internal fun applyDisplayZoom(ratio: Float) {
        pixelsPerMeter /= ratio
        fun ModelGeometry.scaled() = ModelGeometry(widthPx, heightPx, revision,
            widthM * ratio, heightM * ratio, hostRenderScale)
        geometry = geometry.scaled()
        contentGeometry = contentGeometry.scaled()
        hostRequest?.let {hostRequest=it.copy(raster=it.raster.scaled())}
        committedGeometry = committedGeometry?.scaled()
        committedContentGeometry = committedContentGeometry?.scaled()
        // Ordinary pending requests keep target identity; their committed metres are derived
        // from the current density when the real frame arrives.
        if (scene.host.fixedLinuxRenderSize(id) != null) requestedGeometry = requestedGeometry?.scaled()
        spanGeometry = spanGeometry?.scaled()
        updateBodyVisualSize()
        plane.components.get<TransformComponent>()!!.position=contentOffset
        layout()
        scene.invalidateMasks()
    }

    fun resize(value: LinuxWindowSizing): Boolean {
        if (closed) return false
        val normalized=normalizedSizing(value)
        if(resizeMotion.phase==ModelResizeMotion.Phase.FAILED)retireFailedTarget()
        // Accept and coalesce external requests; only the resize transaction may commit while hidden.
        if((resizeMotion.busy && !finalRequested) || pendingTarget!=null) {
            queuedSizing=normalized
            sizing=sizing.copy(minWidth=normalized.minWidth,minHeight=normalized.minHeight,maxWidth=normalized.maxWidth,maxHeight=normalized.maxHeight)
            return true
        }
        if(finalRequested)queuedSizing=null
        sizing=normalized
        val active=activeTarget
        val fixedPixels=if(hostContent==null)scene.host.fixedLinuxRenderSize(id)else null
        val next=if(fixedPixels==null && active!=null && active.geometry.widthPx==normalized.width && active.geometry.heightPx==normalized.height)
            active.geometry
            else ModelGeometry(normalized.width,normalized.height,geometry.revision+1,normalized.width/pixelsPerMeter)
        requestedGeometry=next
        if(hostContent!=null) {
            // Do not resize the front plane or invalidate the whole Stage for a producer request.
            hostRequest=HostBodyFrame(this,hostGeometry(next),ShellContentSize(next.widthPx,next.heightPx),pendingTicket)
        }
        else {
            val raster=linuxTargetGeometry(next)
            if(active==null || active.geometry.widthPx!=raster.widthPx || active.geometry.heightPx!=raster.heightPx) {
                val target=createTarget(raster)
                pendingTarget=target
                attachTarget(target)
            } else if(fixedPixels!=null && firstContentFrame && committedViewport!=null) {
                // This Surface already contains a real frame for the unchanged render target.
                applyCommittedGeometry(active)
                promoteCommitted(active)
                scene.host.rememberLinuxDisplaySize(id,androidx.compose.ui.unit.IntSize(geometry.widthPx,geometry.heightPx))
                draftSpan=false
                spanGeometry=null
                commitFreeLayoutIfResized()
                revealFrame()
                plane.components.get<TransformComponent>()!!.position=contentOffset
                layout();scene.invalidateMasks()
            }
        }
        return true
    }
    internal fun constraintsChanged(value: LinuxWindowSizing) {
        val normalized=normalizedSizing(value)
        sizing=sizing.copy(minWidth=normalized.minWidth,minHeight=normalized.minHeight,maxWidth=normalized.maxWidth,maxHeight=normalized.maxHeight)
        layout()
    }
    internal fun normalizedSizing(value: LinuxWindowSizing): LinuxWindowSizing {
        val normalized=value.normalized()
        if(hostContent==null)return scene.host.linuxDisplaySizing(id,value)
        // The SDK clamps attachments to 2048dp; never wait for a larger impossible content frame.
        val maximum=hostAttachmentMaximumPx()
        val minWidth=minOf(normalized.minWidth,maximum);val minHeight=minOf(normalized.minHeight,maximum)
        val maxWidth=minOf(normalized.maxWidth,maximum);val maxHeight=minOf(normalized.maxHeight,maximum)
        return resizePolicy.constrain(normalized.copy(
            width=normalized.width.coerceIn(minWidth,maxWidth),height=normalized.height.coerceIn(minHeight,maxHeight),
            minWidth=minWidth,minHeight=minHeight,maxWidth=maxWidth,maxHeight=maxHeight))
    }
    private fun hostAttachmentMaximumPx(): Int =
        (MAX_HOST_PANEL_DP * scene.activity.resources.displayMetrics.density).roundToInt().coerceAtLeast(1)

    private fun hostGeometry(value: ModelGeometry): ModelGeometry {
        val viewport=if(sizing.width==value.widthPx && sizing.height==value.heightPx)sizing
            else sizing.copy(width=value.widthPx,height=value.heightPx)
        val bodyZoom=WindowContainerSpecs.fullHostBodyZoom(scene.host.immersiveBodyZoom(id),viewport)
        val uiScale=scene.host.immersiveContentScale(id)*bodyZoom
        val root=scene.activity.window.decorView
        val metrics=scene.activity.resources.displayMetrics
        val maxWidth=(root.width.takeIf {it>0}?:metrics.widthPixels).coerceAtLeast(1)
        val maxHeight=(root.height.takeIf {it>0}?:metrics.heightPixels).coerceAtLeast(1)
        val fixed=resizePolicy.resolution as? WindowRenderResolution.Fixed
        if(fixed!=null) {
            val maximum=hostAttachmentMaximumPx()
            val pixels=fixed.pixels.fitInside(minOf(maxWidth,maximum),minOf(maxHeight,maximum))
            return ModelGeometry(pixels.width,pixels.height,value.revision,value.widthM,value.heightM,
                hostRenderScale=pixels.width.toFloat()/fixed.pixels.width * uiScale)
        }
        return value.hostBodyRaster(maxWidth,maxHeight,uiScale)
    }
    private fun createTarget(value: ModelGeometry): Target {
        targetsCreated++
        val texture=ModelRenderTrace.section("ss.window.texture_create") {SurfaceRenderTexture(value.widthPx,value.heightPx).also {it.toGlobal()}}
        val material=ModelRenderTrace.section("ss.window.material_create") {VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).also {it.toGlobal()}}
        // ModelWindowLayers selects depth testing on the live Surface; window pixels never write depth.
        ModelRenderTrace.section("ss.window.material_bind") {material.bindSurfaceRenderTexture(texture);material.setDepthWrite(false);material.setDepthTest(false)}
        val surface=ModelRenderTrace.section("ss.window.surface_acquire") {checkNotNull(texture.acquireSurface())}
        return Target(texture,surface,material,value)
    }
    private fun linuxTargetGeometry(display: ModelGeometry): ModelGeometry {
        val pixels=scene.host.fixedLinuxRenderSize(id)?:return display
        return ModelGeometry(pixels.width,pixels.height,display.revision,pixels.width/pixelsPerMeter)
    }
    private fun isFixedLinuxTarget(target: Target): Boolean =
        scene.host.fixedLinuxRenderSize(id)?.let {it.width==target.geometry.widthPx && it.height==target.geometry.heightPx}==true

    /** Only the visual child is normalized; input, resize offsets and occlusion stay in meters. */
    private fun bindVisual(target: Target) {
        updateBodyVisualSize()
        bodyVisual.components.set(VideoComponent(scene.resources.surfaceMesh,target.material))
        scene.drawLayers.refresh(bodyVisual)
    }
    private fun updateBodyVisualSize() {
        bodyVisual.components.get<TransformComponent>()!!.scaleVector=Vector3(contentGeometry.widthM,contentGeometry.heightM,1f)
    }
    private fun attachTarget(target: Target) {
        attachedTarget=target
        sink.onSurfaceGone(id)
        scene.host.onLinuxSurfacePreparing(id,scene.host.registry.windows.value[id]?.generation?:0,scene.revision(id))
        sink.onSurfaceReady(id,target.surface,target.geometry.widthPx,target.geometry.heightPx,8)
        scene.host.onLinuxSurfaceReady(id,scene.host.registry.windows.value[id]?.generation?:0,scene.revision(id),target.geometry.widthPx,target.geometry.heightPx)
        sink.onSurfaceSizeChanged(id,target.geometry.widthPx,target.geometry.heightPx)
        pushEdgeFade()
    }
    fun frameReady(contentLeft: Int,contentTop: Int,contentWidth: Int,contentHeight: Int): ShellContentSize? {
        if(closed || scene.windows[id]!==this)return null
        val target=pendingTarget
        if(target==null) {
            // This frame really belongs to the surface already on screen; it is the committed boundary.
            if(hostContent==null) {
                val active=activeTarget
                val viewport=modelContentViewport(contentLeft,contentTop,contentWidth,contentHeight)
                val valid=contentWidth>0 && contentHeight>0 && contentLeft>=0 && contentTop>=0
                if(active!=null && valid && (viewport!=committedViewport || committedContent==null)) {
                    committedViewport=viewport
                    applyCommittedGeometry(active)
                    promoteCommitted(active)
                    firstContentFrame=true
                }
                // A request that resolved to the visible surface still completes only through a real frame.
                commitFreeLayoutIfResized()
            }
            publishLinuxFrame(replaced=false)
            return committedContent
        }
        // The swap belongs to the target Surface, but its drawn body must still fit inside it.
        if(contentWidth<=0 || contentHeight<=0 || contentLeft<0 || contentTop<0 ||
            contentLeft+contentWidth>target.geometry.widthPx+CONTENT_SIZE_TOLERANCE_PX ||
            contentTop+contentHeight>target.geometry.heightPx+CONTENT_SIZE_TOLERANCE_PX)return null
        pendingTarget=null
        activeTarget?.let {retired += it to (frameNumber+2)}
        activeTarget=target
        committedViewport=modelContentViewport(contentLeft,contentTop,contentWidth,contentHeight)
        // A frame that commits after a failed request is the real size; it can never certify the request earlier.
        if(target.geometry.revision>geometry.revision && !isFixedLinuxTarget(target))
            sizing=sizing.copy(width=target.geometry.widthPx,height=target.geometry.heightPx)
        applyCommittedGeometry(target)
        promoteCommitted(target)
        // The real target frame replaces the grey draft; content can reappear.
        draftSpan=false
        spanGeometry=null
        commitFreeLayoutIfResized()
        bindVisual(target)
        firstContentFrame=true
        sentMask=null;maskSent=false
        revealFrame()
        publishLinuxFrame(replaced=true)
        return committedContent
    }

    // A static client may never submit another frame. Publish the plane and retire the
    // loading preview together even when no resize animation is scheduled to tick.
    private fun publishLinuxFrame(replaced: Boolean) {
        plane.components.get<TransformComponent>()!!.position=contentOffset
        plane.enabled=bodyVisible && contentAlpha>0f && firstContentFrame
        updatePreview()
        layout()
        scene.invalidateMasks()
        StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,"immersive_frame_handoff",windowId=id.raw,
            fields=mapOf("replacement" to replaced.toString(),"revision" to geometry.revision.toString(),
                "plane" to plane.selfEnabled.toString(),"preview" to preview.selfEnabled.toString()))
    }
    /** Publishes the visible body and the full texture target as one boundary. */
    private fun applyCommittedGeometry(target: Target) {
        val viewport=committedViewport
        if(isFixedLinuxTarget(target) && viewport!=null && viewport.width>0 && viewport.height>0) {
            geometry=requestedGeometry?:committedGeometry?:geometry
            val raster=target.geometry
            contentGeometry=ModelGeometry(raster.widthPx,raster.heightPx,geometry.revision,
                geometry.widthM*raster.widthPx/viewport.width,geometry.heightM*raster.heightPx/viewport.height)
            updateBodyVisualSize()
            return
        }
        if(hostContent!=null || viewport==null || viewport.width<=0 || viewport.height<=0) {
            geometry=if(hostContent==null)target.geometry.atCurrentDensity() else target.geometry
            contentGeometry=if(hostContent==null)geometry else hostGeometry(target.geometry)
            return
        }
        geometry=ModelGeometry(viewport.width,viewport.height,target.geometry.revision,
            viewport.width/pixelsPerMeter,viewport.height/pixelsPerMeter)
        contentGeometry=target.geometry.atCurrentDensity()
        updateBodyVisualSize()
    }
    private fun ModelGeometry.atCurrentDensity() =
        ModelGeometry(widthPx,heightPx,revision,widthPx/pixelsPerMeter)

    /** Surface pixels for a point in the full texture plane's local space. */
    internal fun surfacePixels(point: Vector3): androidx.compose.ui.geometry.Offset? {
        if(activeTarget==null)return null
        val (x,y)=contentGeometry.pixels(point)
        if(!x.isFinite() || !y.isFinite())return null
        return androidx.compose.ui.geometry.Offset(x,y)
    }
    /** True when a Surface pixel lies inside the committed visible body. */
    internal fun visiblePixels(pixels: androidx.compose.ui.geometry.Offset): Boolean {
        val viewport=committedViewport ?: return true
        return pixels.x>=viewport.left && pixels.y>=viewport.top &&
            pixels.x<=viewport.left+viewport.width && pixels.y<=viewport.top+viewport.height
    }
    /** Superseding a failed request is explicit; no automatic resize back to old dimensions. */
    private fun retireFailedTarget() {
        val target=pendingTarget?:return
        sink.onSurfaceGone(id)
        attachedTarget=null
        pendingTarget=null
        retired+=target to (frameNumber+2)
    }
    /** The original frame gate also governs the actual GPU front-buffer swap. */
    internal fun acceptsHostFrame(frame: HostBodyFrame,width: Int,height: Int): Boolean {
        return !closed && scene.windows[id]===this && scene.host.workspace.presenter===scene &&
            frame.ticket==pendingTicket && frame===hostRequest &&
            width==frame.raster.widthPx && height==frame.raster.heightPx
    }
    internal fun hostFrameReady(frame: HostBodyFrame) {
        val revision=frame.raster.revision
        // A queued size draft does not make a redraw of the previous raster a geometry commit.
        val geometryChanged = hostConfirmedRevision!=revision || committedContentGeometry!=frame.raster ||
            committedContent!=frame.logical
        hostConfirmedRevision=revision
        hostFrames++
        refreshBodyVisible()
        if(geometryChanged) {
            // The committed logical request, never the downscaled raster pixels or the bare accepted request.
            contentGeometry=frame.raster
            committedContent=frame.logical
            committedViewport=null
            committedViewportValue=null
            geometry=ModelGeometry(frame.logical.width,frame.logical.height,revision,contentGeometry.widthM,contentGeometry.heightM)
            committedGeometry=geometry
            committedContentGeometry=contentGeometry
            requestedGeometry=null
            draftSpan=false
            spanGeometry=null
            if (attachedPlacement != null) scene.modelPlacement.syncWidgetMenu(id)
            if (snapEdge != null) scene.shellForWindow(id).geometryChanged(id)
            // Cold restore reopens the attachment at the last really committed logical geometry.
            if(!persistent)scene.host.rememberHostSize(id,geometry.widthPx,geometry.heightPx)
        }
        commitFreeLayoutIfResized()
        scene.host.registry.windows.value[id]?.let {record ->
            if(!record.contentReady)scene.host.registry.setContentReady(id,record.generation,record.presentationRevision,true)
        }
        // Actual frame completion can still finish a pending resize even when its dimensions match.
        revealFrame()
        if(geometryChanged) {
            ModelRenderTrace.section("ss.host.body.geometry_commit") {
                scene.hostGeometryCommitted(this)
                scene.shellForWindow(id).contentCommitted(id)
            }
        }
    }
    /** Linux targets carry logical pixels directly; only a framed target defines the committed boundary. */
    private fun promoteCommitted(target: Target) {
        val fixed=isFixedLinuxTarget(target)
        val size=if(fixed)ShellContentSize(geometry.widthPx,geometry.heightPx)
            else ShellContentSize(target.geometry.widthPx,target.geometry.heightPx)
        if (snapEdge != null && committedContent != size) scene.shellForWindow(id).geometryChanged(id)
        committedContent=size
        committedViewportValue=committedViewport
        committedGeometry=geometry
        committedContentGeometry=contentGeometry
        // A completed client/desktop resize must not become the next manual gesture's target.
        // A newer request can coexist with a frame from the currently visible Surface.
        if(fixed || requestedGeometry===target.geometry)requestedGeometry=null
    }
    /**
     * A failed or partial size transaction must keep the real committed boundary. The repair plan
     * already uses [committedPresentationSize]; without this the window's logical geometry can stay at
     * the rejected target while its content is larger, so every readiness check remains false forever.
     */
    internal fun adoptCommittedGeometry() {
        if(closed)return
        // The repair owns the real boundary now; stop waiting for the rejected target and retire its
        // uncommitted endpoint so readiness does not stay false until the original 8s timeout.
        if(resizeMotion.busy)resizeMotion.abandon()
        if(pendingTarget!=null)retireFailedTarget()
        requestedGeometry=null
        val committed=committedGeometry?:return
        // A failed or rejected draft must not leave the body transparent behind its grey stand-in.
        draftSpan=false
        spanGeometry=null
        committedViewport=committedViewportValue
        geometry=committed
        committedContent?.let {sizing=sizing.copy(width=it.width,height=it.height)}
        restoreContentGeometry()
        layout();scene.invalidateMasks()
    }
    private fun restoreContentGeometry() {
        val raster=committedContentGeometry?:return
        contentGeometry=raster
        if(hostContent!=null)hostRequest=HostBodyFrame(this,raster,checkNotNull(committedContent),pendingTicket)
    }
    /**
     * The saved free preference follows the user's own resize only once that exact gesture really
     * committed. An older frame, an accepted request, a management quantization or a failed request
     * never matches [userResizeIntent]; a free window saves its real committed size and the distance
     * baseline that belongs to this presentation.
     */
    private fun commitFreeLayoutIfResized() {
        val intent=userResizeIntent?:return
        val committed=committedContent?:return
        if(closed || managed)return
        if(committed.width!=intent.width || committed.height!=intent.height)return
        userResizeIntent=null
        prop.sizeCommitted()
        val metadata=scene.host.workspace.metadata
        // Same optimistic transaction as every other metadata write; an identical row publishes nothing.
        metadata.commit(metadata.revision,listOf(WindowMetadataMutation.Put(id,ShellMetadata.freeLayout,
            ShellFreeLayoutMemory(committed.width,committed.height,pixelsPerMeter,
                distanceScale.referenceDistance,distanceScale.baseScale))))
    }
    private fun revealFrame() {
        if(minimized)frameWhilePaused=true
        else if(resizeMotion.frame(pendingTicket,java.lang.System.nanoTime()) && !resizeMotion.busy) {
            // A desktop size commit can complete outside tick(); the next idle tick skips
            // resize work entirely. Retire its preview and pose state at this real completion.
            resizeSnapEdge=null
            contentAlpha=resizeMotion.alpha
            plane.enabled=bodyVisible && contentAlpha>0f && (hostContent!=null || firstContentFrame)
            updatePreview()
            layout();scene.invalidateMasks()
            if(!dragging && spatialDrag==null && titleDepthMotion==null)releasePoseLease()
        }
    }
    internal val previewCornerRadiusM: Float get() {
        val density=scene.activity.resources.displayMetrics.density
        return if(hostContent!=null)
            WORKSPACE_MANAGEMENT_CORNER_DP*hostRenderDensity(density)*contentGeometry.widthM/contentGeometry.widthPx
        else CHILD_WINDOW_CONTENT_CORNER_RADIUS_DP*density/pixelsPerMeter
    }
    private fun updatePreview() {
        val loading=hostContent==null && !firstContentFrame
        // A desktop hold shows the committed body at full opacity. There is no glass to draw.
        if(resizeMotion.holdsCommittedFrame && !loading && !draftSpan) {
            if(preview.selfEnabled)preview.enabled=false
            return
        }
        preview.enabled=bodyVisible && (resizeMotion.busy || loading || draftSpan)
        val previewVisible = preview.enabledInHierarchy
        // Loading remains the original placeholder; only actual manipulation uses the glass appearance.
        val face = if (previewVisible && !loading)
            ShellPreviewAppearance.resizeFace(managed) else null
        if(hasWindowFrame && !roundedResizePreview.ready || previewVisible || previewGlassFace!=face) {
            previewGlassFace=face
            if(roundedResizePreview.update(preview,presentedGeometry.widthM,presentedGeometry.heightM,previewCornerRadiusM,scene.resources.previewMaterial(face)))
                scene.drawLayers.refresh(preview)
        }
        previewOpacity.opacity=if(loading)1f else if(draftSpan)1f else 1f-contentAlpha
        // Keep the replacement above the faded producer, including producers with opaque depth/prepass state.
        preview.components.get<TransformComponent>()!!.apply {
            position=Vector3(0f,0f,.003f);scaleVector=Vector3(presentedGeometry.widthM,presentedGeometry.heightM,1f)
        }
    }
    fun presentOcclusion() {
        if(closed || minimized)return
        val alpha=contentAlpha*occlusion.alpha
        if(appliedContentAlpha!=alpha) {contentOpacity.opacity=alpha;appliedContentAlpha=alpha}

        if(hostContent!=null)return
        val enabled=!resizeMotion.busy && !minimized && firstContentFrame
        val mask=if(enabled)occlusion.mask else null
        val previous=if(enabled)occlusion.previousMask else null
        val blend=if(enabled)occlusion.maskBlend else 1f
        if(!maskSent || sentMask!==mask || sentPreviousMask!==previous) {
            sentMask=mask;sentPreviousMask=previous;sentMaskBlend=blend;maskSent=true
            sink.onFeatherContours(id,contentGeometry.widthPx,contentGeometry.heightPx,mask?.nativeSamples().orEmpty(),previous?.nativeSamples().orEmpty(),blend)
        } else if(sentMaskBlend!=blend) {
            sentMaskBlend=blend
            sink.onFeatherBlend(id,contentGeometry.widthPx,contentGeometry.heightPx,blend)
        }
    }

    fun minimize(value: Boolean) {
        if(persistent)return
        if(minimized==value)return
        minimized=value
        if(value) {
            if(scene.gestures.windowId==id)scene.gestures.pause("minimized")
            scene.releaseInput(this);pauseMotion()
            pausedAt=java.lang.System.nanoTime()
        } else {
            pausedAt?.let {resizeMotion.shiftTime(java.lang.System.nanoTime()-it)};pausedAt=null
            if(frameWhilePaused) {frameWhilePaused=false;revealFrame()}
        }
        syncRootVisibility()
        // A revealed window resumes at its real tier, not always 30 Hz.
        scene.syncGuestTier(this)
        scene.invalidateMasks()
    }
    fun updatePinned(value: Boolean) {
        if(closed || persistent || pinned==value)return
        pinned=value;scene.occlusion.setPinned(id,value);scene.invalidateMasks()
    }
    fun begin(control: ModelControl,pointerStart: Vector3?=null,mouse: Boolean=false,depth: ModelSpatialDepth.Sample?=null,collapsedHandle: Boolean=false,
        inputTimeMillis: Long=android.os.SystemClock.uptimeMillis(),preservePose: Boolean=false,pressedTitlePivot: Vector3?=null,
        traceKind: InteractionKind?=null): Boolean {
        if(control==ModelControl.CONTENT || dragging || (!control.isMove && !canResize))return false
        val viewer=viewerPosition()
        if((mouse || control.isMove) && (pointerStart==null || viewer==null))return false
        poseLease?.close()
        poseLease=scene.scheduler.acquire(poseTarget,if(control.isResize)ShellPoseDriver.RESIZE else ShellPoseDriver.DIRECT)?:return false
        minimizeRestPose=null
        if(control.isResize && resizeMotion.phase==ModelResizeMotion.Phase.FAILED)retireFailedTarget()
        // A gesture takes the curve from here: the displayed value becomes the baseline once and a
        // deferred free handoff can no longer rebase underneath the user.
        if(viewer!=null) {adoptDistanceBaseline();freeBaselinePending=false}
        resizeCancelled=false
        // A new gesture supersedes any intent whose request never committed.
        userResizeIntent=null
        dragging=true;activeControl=control
        draggingCollapsedHandle=control==ModelControl.DRAG && collapsedHandle
        resizeStart=if(control.isMove)null else geometry to root.components.get<TransformComponent>()!!.position
        resizeControl=control.takeIf {it.isResize}
        if(control.isResize) {
            resizeSnapEdge=snapEdge
            requestedGeometry=null
        }
        resizeDelta=Vector3.ZERO;proposed=null;finalRequested=false
        val transform=checkNotNull(root.components.get<TransformComponent>())
        gesturePlane=if(mouse && control.isResize && pointerStart!=null && viewer!=null)
            ModelGesturePlane(transform.position,transform.quaternion.rotateVector(Vector3(0f,0f,1f)),pointerStart,viewer)else null
        mouseDragging=mouse && control.isMove
        mouseTitlePivot=if(mouseDragging && canAdjustDepth && pointerStart!=null && viewer!=null)
            pressedTitlePivot?:titlePivot(pointerStart,viewer,collapsedHandle) else null
        mouseDragInput=null
        spatialDrag=if(control.isMove && pointerStart!=null) {
            if(traceKind!=null && viewer!=null)dragTrace=ModelDragTrace.start(traceKind,if(isNavigationBar)"orb" else "window",
                viewer,pointerStart,shellPose(),depth?.hand)
            ModelSpatialDrag(transform.position,pointerStart,visualScale,depth).also {
                if(mouseDragging)mouseDragInput=ModelMouseDragInput(it,pointerStart,inputTimeMillis)
            }
        } else null
        if (control.isMove) prop.begin() else if (control.isResize) prop.beginResize()
        if(mouseDragging) {
            ModelRenderTrace.counter("ss.drag.mouse.cancel",0L)
            ModelRenderTrace.counter("ss.drag.mouse.follow_settled",0L)
            ModelRenderTrace.counter("ss.drag.inertia.stop",0L)
            ModelRenderTrace.counter("ss.drag.inertia.boundary_contacts",0L)
            ModelRenderTrace.counter("ss.drag.inertia.boundary_side",0L)
        }
        if(!preservePose && control.isMove && viewer!=null)spatialDrag?.let {presentSpatialDrag(it,viewer)}
        updateCursor()
        if(control.isResize) {
            resizeMotion.begin(java.lang.System.nanoTime())
            if(hostContent==null)sink.onFeatherMask(id,contentGeometry.widthPx,contentGeometry.heightPx,null)
        }
        return true
    }
    fun drag(control: ModelControl, delta: Vector3, depth: ModelSpatialDepth.Sample?, contact: Vector3?) {
        if(!dragging)return
        // raw() owns mouse samples; this SDK callback must not repeat conversion or mask invalidation.
        if(control.isMove && mouseDragging)return
        if(control.isMove) {
            spatialDrag?.let {motion ->viewerPosition()?.let {
                if(contact!=null)motion.followPoint(contact,it,visualScale,presentationDelta)
                else motion.move(scene.dragDisplacement(delta),it,visualScale,presentationDelta,depth)
                presentSpatialDrag(motion,it,depth)
            }}
        } else {
            val start=resizeStart?:return
            val corner=resizeControl?:return
            var parentDelta=scene.dragDisplacement(delta)
            gesturePlane?.let {plane -> viewerPosition()?.let { parentDelta=plane.move(parentDelta,it) }}
            resizeDelta+=root.convertPositionFrom(parentDelta,scene.owner)-root.convertPositionFrom(Vector3.ZERO,scene.owner)
            val delta = resizeSnapEdge?.resizeDelta(resizeDelta) ?: resizeDelta
            previewResize((start.first.widthPx+corner.resizeX*delta.x*pixelsPerMeter).toInt(),
                (start.first.heightPx+corner.resizeY*delta.y*pixelsPerMeter).toInt())
        }
        updateCursor()
    }
    fun mousePoint(value: Vector3,timeMillis: Long,released: Boolean=false) {
        if(!dragging || !mouseDragging || titleDepthMotion!=null)return
        dragTrace?.let { trace -> viewerPosition()?.let { trace.mouse(it,value,null,null) } }
        if(mouseDragInput?.record(value,timeMillis,released,visualScale,presentationDelta,::viewerPosition)==true)
            ModelRenderTrace.counter("ss.drag.mouse.follow_settled",0L)
    }
    private fun presentMouseSample(followWeight: Float=.3f) {
        val motion=spatialDrag?:return
        val viewer=viewerPosition()?:return
        val input=mouseDragInput?:return
        input.present(viewer,visualScale,presentationDelta,followWeight)
        if(motion.followSettled)ModelRenderTrace.counter("ss.drag.mouse.follow_settled",1L)
        presentSpatialDrag(motion,viewer)
    }
    /** Null means the depth gesture could not start. False means the distance is already at its limit. */
    override fun adjustDepth(wheelUnits: Float): Boolean? {
        if(!canAdjustDepth || !dragging || !mouseDragging || resizeStart!=null || !wheelUnits.isFinite())return null
        val motion=titleDepthMotion?:run {
            val pivot=mouseTitlePivot?:return null
            scene.beginTitleDepthMotion(shellPose(),pivot)?.also {
                titleDepthMotion=it
                titleDepthSubmitted=false
                spatialDrag=null
                mouseDragInput=null
            }?:return null
        }
        val depthUnits = -wheelUnits
        return motion.queue(depthUnits).also { dragTrace?.wheel(depthUnits,it) }
    }
    override fun moveTitleDepth(relative: Offset, cursorRay: () -> ModelTitleCursorRay?): Boolean =
        titleDepthMotion?.pointerMove(relative,cursorRay)==true
    override fun moveTitleDepthFromWheel(cursor: ModelTitleCursorRay): Boolean =
        titleDepthMotion?.continuedWheelPosition(cursor)==true
    override val titleLimitedCursorCorrections get() = titleDepthMotion?.limitedCursorCorrections?:0
    override fun clearProjectedTitlePointer() {
        titleDepthMotion?.clearProjectedPointer()
    }
    private fun presentTitleDepth(motion: ModelTitleDepthMotion) {
        if(!motion.settled && presentationDelta>0f) {
            val pose=motion.advance(presentationDelta)
            prop.record(pose)
            dragTrace?.let { trace -> viewerPosition()?.let { motion.traceSample(trace,it,pose.position) } }
            if(presentOwned(pose.position,pose.rotation,pose.scale) && !titleDepthSubmitted) {
                titleDepthSubmitted=true
                StructuredLog.event(LogLevel.DEBUG,Component.WINDOW_HOST,"title_wheel_pose_submitted",windowId=id.raw)
            }
        }
        if(!dragging && motion.settled) {
            titleDepthMotion=null
            draggingCollapsedHandle=false
            releasePoseLease()
            scene.shellForWindow(id).adoptPose(id)
        }
    }
    internal fun previewResize(width: Int,height: Int): Boolean {
        if(!dragging || resizeStart==null || width<=0 || height<=0)return false
        val size=resizePolicy.constrain(sizing,width,height,drag=true)
        proposed=size.width to size.height
        return true
    }
    /**
     * Continuous managed-size draft. Only the presented outer geometry and the grey stand-in move:
     * no sizing, resize ticket, content buffer, committed geometry or persisted span changes.
     */
    internal fun draftManagedSpan(widthM: Float,heightM: Float) {
        if(closed || minimized || !widthM.isFinite() || !heightM.isFinite() || widthM<=0f || heightM<=0f)return
        draftSpan=true
        spanGeometry=ModelGeometry(
            (widthM*pixelsPerMeter).roundToInt().coerceAtLeast(1),
            (heightM*pixelsPerMeter).roundToInt().coerceAtLeast(1),
            geometry.revision,widthM,heightM)
        layout();scene.invalidateMasks()
    }
    /** Drops the draft; the committed geometry was never touched. */
    internal fun clearManagedSpan() {
        if(!draftSpan && spanGeometry==null)return
        draftSpan=false
        spanGeometry=null
        layout();scene.invalidateMasks()
    }
    /** Starts the visual draft rhythm without arming a real size request. */
    internal fun beginManagedSpanPreview(): Boolean {
        if(closed || !placed)return false
        return resizeMotion.begin(java.lang.System.nanoTime(),commitOnRelease=false)
    }
    internal fun endManagedSpanPreview() {
        resizeMotion.endPreview(java.lang.System.nanoTime())
    }
    private fun previewLatest() {
        val size=proposed?:return
        proposed=null
        val start=resizeStart?:return
        val control=resizeControl?:return
        geometry=ModelGeometry(size.first,size.second,geometry.revision+1,size.first/pixelsPerMeter)
        val offset=ShellFrameLayout.anchorShift(control,start.first.widthM,start.first.heightM,geometry.widthM,geometry.heightM)
        val local=resizeSnapEdge?.resizeShift(control, offset) ?: offset
        val shift=scene.owner.convertPositionFrom(local,root)-scene.owner.convertPositionFrom(Vector3.ZERO,root)
        presentOwned(start.second+shift,shellPose().rotation,visualScale)
        layout();scene.invalidateMasks()
    }
    /** Runs on each presentation frame, independently of the slower overlap policy. */
    private fun refreshBodyVisible() {
        if(hostContent==null)return
        val visible=scene.bodyRaster(id)?.visible==true
        if(visible!=hostBodyVisible)hostBodyVisible=visible
    }
    fun tick(time: Long) {
        refreshBodyVisible()
        prop.presentLocated()
        if(closed || minimized)return
        pendingReleasePose?.let { target ->
            if(currentContentPrepared) {
                pendingReleasePose=null
                animateReleaseTo(target)
            }
        }
        presentationDelta=presentationTime?.let {((time-it).coerceAtLeast(0)/1_000_000_000f)}?:0f
        presentationTime=time
        if(hasWindowFrame)animateControls(time)
        // Management owns the pose and the distance curve until the free handoff really settles.
        val currentlyManaged=managed
        if(currentlyManaged) {
            freeBaselinePending=true
            userResizeIntent=null
        }
        // A settled window has no distance consumer. Motion and diagnostics still sample the
        // current head, and an unavailable first pose never consumes either initialization gate.
        val needsDistance=!initialDistanceChecked || distanceScale.referenceDistance==null
        val observer=if(needsDistance || freeBaselinePending && !currentlyManaged || spatialDrag!=null || dragTrace!=null)
            viewerPosition() else null
        if(observer!=null) {
            if(needsDistance) {
                val transform=root.components.get<TransformComponent>()!!
                if(!initialDistanceChecked && !prop.bound && spatialDrag==null) {
                    val position=transform.position
                    val d=distance(position,observer)
                    if(d>MAX_DRAG_DISTANCE_M) {
                        val clamped=observer+(position-observer)*(MAX_DRAG_DISTANCE_M/d)
                        presentImmediate(ShellPose(clamped,transform.quaternion,distanceScale.factor(distance(clamped,observer))))
                    }
                }
                initialDistanceChecked=true
                if(distanceScale.referenceDistance==null)distanceScale.capture(distance(transform.position,observer))
            }
            // Baselines change only at explicit boundaries: the first real HMD frame of a free
            // presentation and the settled management exit. Never once per frame.
            if(freeBaselinePending && placed && !currentlyManaged && !dragging && spatialDrag==null &&
                !resizeMotion.busy && !scene.scheduler.moving(poseTarget)) {
                adoptDistanceBaseline()
                freeBaselinePending=false
            }
        }
        // Mouse packet cadence is independent of presentation: consume the latest absolute state once per frame.
        val titleMotion=titleDepthMotion
        if(titleMotion!=null) {
            presentTitleDepth(titleMotion)
        } else if(dragging && mouseDragging && presentationDelta>0f)presentMouseSample()
        spatialDrag?.let {motion ->
            if(!dragging && observer!=null && titleMotion==null) {
                val wasSettled=motion.settled
                val previousContacts=motion.boundaryContacts
                motion.tick(presentationDelta,observer);presentSpatialDrag(motion,observer)
                if(previousContacts!=motion.boundaryContacts) {
                    ModelRenderTrace.counter("ss.drag.inertia.boundary_contacts",motion.boundaryContacts.toLong())
                    ModelRenderTrace.counter("ss.drag.inertia.boundary_side",motion.lastBoundarySide.toLong())
                }
                ModelRenderTrace.counter("ss.drag.inertia.speed_mm_s",(motion.speedMetersPerSecond*1000f).toLong())
                if(!wasSettled && motion.settled)ModelRenderTrace.counter("ss.drag.inertia.stop",motion.stopReason.ordinal.toLong())
            }
            if(!dragging && motion.settled) {spatialDrag=null;releasePoseLease()}
        }
        dragTrace?.let { trace ->
            if(observer!=null)trace.root(observer,shellPose(),visualScale)
            if(!dragging && spatialDrag==null && titleDepthMotion==null)finishTrace("settled")
        }
        if(gesturePlane!=null || mouseDragging)updateCursor()
        prop.settleResize()
        if(!resizeMotion.busy && retired.isEmpty() && proposed==null && queuedSizing==null && !draftSpan)return
        frameNumber++
        while(retired.isNotEmpty() && retired.first().second<=frameNumber) {
            retired.first().first.close();retired.removeFirst()
        }
        previewLatest()
        if(gesturePlane!=null || mouseDragging)updateCursor()
        val previous=resizeMotion.phase
        resizeMotion.advance(time)
        if(previous!=ModelResizeMotion.Phase.FAILED && resizeMotion.phase==ModelResizeMotion.Phase.FAILED) {
            // A failed request never writes the free preference.
            userResizeIntent=null
            // Only a real committed frame defines the boundary a failed request returns to; a bare
            // accepted request or an uncommitted raster size is never promoted into reported facts.
            val committed=committedGeometry
            if(committed!=null) {
                committedViewport=committedViewportValue
                geometry=committed
                committedContent?.let {sizing=sizing.copy(width=it.width,height=it.height)}
                restoreContentGeometry()
                requestedGeometry=null
            }
            scene.invalidateMasks()
        }
        if(resizeMotion.needsCommit) {
            pendingTicket=resizeMotion.commit(time)
            finalRequested=true
            val requested=requestedGeometry?:geometry
            if(hostContent!=null) {
                if(sizing.width==requested.widthPx && sizing.height==requested.heightPx && hostConfirmedRevision==requested.revision) {
                    hostRequest=hostFrame.copy(ticket=pendingTicket)
                    resizeMotion.frame(pendingTicket,time)
                }
                else resize(sizing.copy(width=requested.widthPx,height=requested.heightPx))
            }
            else if(scene.host.fixedLinuxRenderSize(id)!=null)resize(sizing.copy(width=requested.widthPx,height=requested.heightPx))
            else if(attachedTarget===activeTarget && pendingTarget==null &&
                activeTarget?.geometry?.let {it.widthPx==requested.widthPx && it.heightPx==requested.heightPx}==true) {
                // Reusing real committed pixels also reuses their visible body boundary. The
                // pointer draft must never survive as an unrelated frame around this Surface.
                val active=checkNotNull(activeTarget)
                applyCommittedGeometry(active)
                promoteCommitted(active)
                requestedGeometry=null
                commitFreeLayoutIfResized()
                layout();scene.invalidateMasks()
                resizeMotion.frame(pendingTicket,time)
            }
            else scene.host.resizeWindow(id,requested.widthPx,requested.heightPx)
            finalRequested=false
        }
        if(resizeMotion.holdsCommittedFrame && previous==resizeMotion.phase && !draftSpan)return
        contentAlpha=resizeMotion.alpha
        plane.components.get<TransformComponent>()!!.position=contentOffset
        plane.enabled=bodyVisible && contentAlpha>0f && (hostContent!=null || firstContentFrame)
        updatePreview()
        if(previous!=resizeMotion.phase) {
            if (!resizeMotion.busy) resizeSnapEdge = null
            layout();scene.invalidateMasks()
        }
        if(!resizeMotion.busy && pendingTarget==null)queuedSizing?.let {next ->queuedSizing=null;resize(next)}
        if(!dragging && spatialDrag==null && titleDepthMotion==null && !resizeMotion.busy)releasePoseLease()
    }
    fun end() {
        if(!dragging)return
        if(resizeStart==null) {
            if(mouseDragging && titleDepthMotion==null) {
                val input=mouseDragInput
                val releasedAt=input?.releaseMillis?:android.os.SystemClock.uptimeMillis()
                // Commit a deferred real MOVE once. The terminal packet itself never advances onDragging.
                if(input?.pending==true)presentMouseSample()
                val measured=input?.releaseVelocity()?:Vector3.ZERO
                val rawSpeed=sqrt(measured.x*measured.x+measured.y*measured.y+measured.z*measured.z)
                ModelRenderTrace.counter("ss.drag.mouse.release.raw_mm_s",(rawSpeed*1000f).toLong())
                ModelRenderTrace.counter("ss.drag.mouse.release.age_ms",input?.sampleAgeMillis(releasedAt)?:0L)
                spatialDrag?.release(measured)
                ModelRenderTrace.counter("ss.drag.mouse.release.used_mm_s",((spatialDrag?.speedMetersPerSecond?:0f)*1000f).toLong())
                ModelRenderTrace.counter("ss.drag.inertia.stop",spatialDrag?.stopReason?.ordinal?.toLong()?:0L)
            }else spatialDrag?.release()
        } else {
            // Presentation frames already consumed the latest preview; apply the final one here, then
            // compare this gesture's own start geometry with the really presented size. Only a real
            // non-cancelled change becomes the saved free preference; quantization, an accepted
            // request and a cancellation never do.
            previewLatest()
            // The final pointer draft belongs to this resize, regardless of any earlier automatic
            // client resize. Desktop transactions set their own requested geometry separately.
            requestedGeometry=geometry
            val startGeometry=resizeStart?.first
            val userResize=!resizeCancelled && startGeometry!=null &&
                (geometry.widthPx!=startGeometry.widthPx || geometry.heightPx!=startGeometry.heightPx)
            if(userResize)userResizeIntent=ShellContentSize(geometry.widthPx,geometry.heightPx)
            resizeMotion.release()
        }
        dragTrace?.mark(if(resizeCancelled)"cancel" else "release")
        dragging=false
        activeControl=null
        mouseTitlePivot=null
        if(titleDepthMotion==null)draggingCollapsedHandle=false
        gesturePlane=null;mouseDragging=false;mouseDragInput=null;cursor.enabled=false
        // The last pointer target is applied before releasing; rendering is still committed by tick.
    }
    fun cancel() {
        if(!dragging)return
        if(mouseDragging)ModelRenderTrace.counter("ss.drag.mouse.cancel",1L)
        resizeCancelled=true
        mouseDragInput?.discardPending()
        if(titleDepthMotion!=null) {
            titleDepthMotion=null;spatialDrag=null;releasePoseLease()
        } else spatialDrag?.cancel()
        resizeStart?.let {proposed=it.first.widthPx to it.first.heightPx}
        end()
    }
    fun clearGazeProximity() {
        if(chromeGazeNear || chromeHeldByGaze) {
            chromeNear=false;chromeLastNear=0L
            if(!dragging && !scene.uiInput.capturesChrome(id)) {
                val wasVisible=chromeVisible
                chromeMotion.reset();chromeProgress=0f
                if(wasVisible)layout()
            }
        }
        chromeGazeNear=false;chromeHeldByGaze=false
        frame.targeted(null,null)
        scene.invalidateMasks()
    }
    fun pauseMotion() {finishTrace("paused");releasePoseLease();chromeMotion.reset();spatialDrag=null;titleDepthMotion=null;mouseTitlePivot=null;draggingCollapsedHandle=false;mouseDragInput=null;presentationTime=null;presentationDelta=0f;chromeNear=false;chromeGazeNear=false;chromeHeldByGaze=false;chromeLastNear=0L;chromeProgress=0f}
    private fun distance(a: Vector3,b: Vector3): Float {
        val d=a-b
        return sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
    }
    private fun scaleAt(position: Vector3,viewer: Vector3): Float =
        scaleAtDistance(distance(position,viewer))
    private fun scaleAtDistance(distance: Float): Float =
        if(resizeMotion.busy || managed)visualScale else distanceScale.factor(distance)
    /** Entry panels use the scenery axes; ordinary new windows still use the current viewer. */
    fun placeInitially(): Boolean {
        scene.entryPose(id)?.let { return placeInitiallyAt(it) }
        val offset = initialStageOffset ?: fixedInitialOffset ?: return placeInFrontOfViewer()
        val eye=Vector3(0f,scene.environmentEyeHeight?:return false,0f)
        val forward=Vector3(0f,0f,-1f)
        return placeAt(eye+offset,eye,forward,Vector3(0f,1f,0f))
    }
    /** An explicit summon remains relative to the current viewer,. */
    fun placeInFrontOfViewer(): Boolean {
        val pose=scene.placementPose()?:return false
        // Wait for a real sample, not the SDK's initial identity. A Stage origin may be at eye height.
        val eye=pose.position
        if(!eye.x.isFinite() || !eye.y.isFinite() || !eye.z.isFinite() || !pose.rotation.isFinite())return false
        val forward=pose.rotation.rotateVector(Vector3(0f,0f,-1f))
        val up=pose.rotation.rotateVector(Vector3(0f,1f,0f))
        val position=scene.owner.convertPositionFrom(ModelWindowPlacement.position(eye,forward),null)
        val viewer=scene.owner.convertPositionFrom(eye,null)
        val headForward=scene.owner.convertPositionFrom(eye+forward,null)-viewer
        val headUp=scene.owner.convertPositionFrom(eye+up,null)-viewer
        return placeAt(position,viewer,headForward,headUp)
    }
    /** All arguments are in the Stage owner's space, shared with the window's root transform. */
    private fun placeAt(position: Vector3,viewer: Vector3,headForward: Vector3,headUp: Vector3): Boolean {
        val referenceDistance=distance(position,viewer)
        // The standalone navigation presentation has its own fixed physical size. Ordinary
        // windows share the same distance-only scale; raster density belongs to body geometry.
        val scale=if(persistent)1f else ModelWindowPlacement.poseScale(referenceDistance)
        val rotation=ModelSpatialDrag.facing(position,viewer,headForward,headUp)?:facingViewer(position)?:shellPose().rotation
        return commitInitialPose(ShellPose(position,rotation,scale),viewer)
    }

    /** Place an independently arranged window directly, without exposing a default centre pose. */
    internal fun placeInitiallyAt(value: ShellPose): Boolean {
        val viewer=viewerPosition()?:return false
        return commitInitialPose(value,viewer)
    }

    private fun commitInitialPose(value: ShellPose,viewer: Vector3): Boolean {
        if(!presentImmediate(value))return false
        distanceScale.adopt(distance(value.position,viewer),value.scale)
        placed=true;syncRootVisibility();scene.invalidateMasks()
        return true
    }
    /** The ordinary resting pose survives a temporary minimize/restore trajectory. */
    internal var minimizeRestPose: ShellPose? = null
    internal fun restingPose(): ShellPose = minimizeRestPose ?: shellPose()
    /** Current root pose plus the actual distance-driven visual scale. */
    fun shellPose(): ShellPose {
        val transform=root.components.get<TransformComponent>()!!
        return ShellPose(transform.position,transform.quaternion,visualScale)
    }

    /**
     * True only after this very presentation committed a real frame for [size]. Host rasters may be
     * downscaled into [contentGeometry], so the logical target geometry and its committed revision are
     * compared; provider acceptance, elapsed time and the previous instance never certify readiness.
     */
    internal fun contentPrepared(size: ShellContentSize): Boolean {
        if(closed || scene.windows[id]!==this || !placed)return false
        // hostFrameReady checks the actual raster size on commit. Desktop callers ask for logical pixels.
        if(hostContent!=null)return hostFrameMatchesLogicalSize(size,committedContent,geometry.revision,
            hostFrame.raster.revision,hostConfirmedRevision)
        // Native Surface identity is checked before frameReady; preview-only revisions do not replace its pixels.
        return firstContentFrame && pendingTarget==null && attachedTarget===activeTarget && committedContent==size
    }

    /** Per-frame central policy asks for the committed target; this must not allocate a DTO. */
    internal val currentContentPrepared: Boolean
        get() = committedContent?.let {contentPrepared(it)} ?: false
    /** Failure-only metadata: no frame-loop allocation, pixel readback, contents or raw handles. */
    internal fun preparationDiagnostics(): Map<String,String> = mapOf(
        "content_source" to if(hostContent==null)"linux" else "host",
        "logical_width" to geometry.widthPx.toString(),"logical_height" to geometry.heightPx.toString(),
        "content_width" to (hostRequest?.raster?:contentGeometry).widthPx.toString(),"content_height" to (hostRequest?.raster?:contentGeometry).heightPx.toString(),
        "committed_width" to (committedContent?.width ?: 0).toString(),
        "committed_height" to (committedContent?.height ?: 0).toString(),
        "viewport" to (committedViewport?.let {"${it.left},${it.top},${it.width},${it.height}"} ?: "none"),
        "first_content_frame" to firstContentFrame.toString(),"pending_surface" to (pendingTarget!=null).toString(),
        "surface_attached" to (attachedTarget!=null).toString(),
        "active_surface_attached" to (attachedTarget!=null && attachedTarget===activeTarget).toString(),
        "resize_phase" to resizePhase.name,"placed" to placed.toString(),"minimized" to minimized.toString(),
        "host_confirmed_revision" to hostConfirmedRevision.toString(),"geometry_revision" to geometry.revision.toString(),
    )


    /** Starts one real size transaction through the existing ModelResizeMotion ticket protocol. */
    internal fun prepareDesktopSize(size: ShellContentSize): Boolean {
        if(closed || !placed || size.width<=0 || size.height<=0)return false
        // A managed draft's own visual preview may hand over to the real transaction it releases.
        if((resizeMotion.busy && !draftSpan) || pendingTarget!=null && resizeMotion.phase!=ModelResizeMotion.Phase.FAILED)return false
        val target=normalizedSizing(sizing.copy(width=size.width,height=size.height))
        if(target.width!=size.width || target.height!=size.height)return false
        if(resizeMotion.phase==ModelResizeMotion.Phase.FAILED)retireFailedTarget()
        // The grey draft stays visible until the real target frame replaces it.

        sizing=target
        // Only the logical request advances here. The outer geometry and its host raster stay at
        // the really committed frame until the resize transaction commits a new one.
        requestedGeometry=ModelGeometry(target.width,target.height,geometry.revision+1,target.width/pixelsPerMeter)
        if(!resizeMotion.beginDesktop(java.lang.System.nanoTime())) {requestedGeometry=null;return false}
        resizeMotion.release()
        return true
    }

    /** True while a same-target real size request is already in flight. */
    internal fun contentPreparationPending(size: ShellContentSize): Boolean {
        if(closed)return false
        val requested=requestedGeometry?:return false
        if(requested.widthPx!=size.width || requested.heightPx!=size.height)return false
        return resizeMotion.busy || pendingTarget!=null
    }

    /** Place the pin's left edge at the source-right seam using the pin's own rotation. */
    internal fun screenshotPlacement(widthPx: Int, gapPx: Float): ShellPresentationMemory {
        val pixelsPerMeter = contentGeometry.widthPx / contentGeometry.widthM
        val source = shellPose()
        val seamX = geometry.widthM / 2f + gapPx * hostDensityScale / pixelsPerMeter
        val seam = source.position + source.rotation.rotateVector(Vector3(seamX * source.scale, 0f, 0f))
        val halfWidth = minOf(widthPx, hostAttachmentMaximumPx()) * source.scale / (2f * pixelsPerMeter)
        val centerOffset = Vector3(halfWidth, 0f, 0f)
        val viewer = viewerPosition()
        var center = seam + source.rotation.rotateVector(centerOffset)
        var rotation = Quat()
        // Facing depends on the center. Refine both together, keeping the inner edge anchored.
        repeat(4) {
            rotation = viewer?.let { scene.spatialFacing(center, it) } ?: facingViewer(center) ?: Quat()
            center = seam + rotation.rotateVector(centerOffset)
        }
        return ShellPresentationMemory(center, rotation.toEulerAngles(), pixelsPerMeter,
            scene.stageReference(), visualScale = source.scale, distanceScaleBase = source.scale)
    }

    /** Stores a resource-free Stage-local snapshot plus the owner frame that makes it reproducible. */
    internal fun rememberPresentation() {
        if(!hasWindowFrame)return
        val pose=restingPose()
        scene.host.workspace.rememberPresentation(id,ShellPresentationMemory(
            pose.position,pose.rotation.toEulerAngles(),pixelsPerMeter,scene.stageReference(),
            distanceScale.referenceDistance,pose.scale,distanceScale.baseScale))
    }

    /** The scheduler alone calls this final exit; distance baselines change only at explicit handoffs. */
    internal fun applyPresentedPose(position: Vector3,rotation: Quat,scale: Float) {
        if(closed || !scale.isFinite() || scale<=0f || !rotation.isFinite())return
        if(!position.x.isFinite() || !position.y.isFinite() || !position.z.isFinite())return
        val transform=root.components.get<TransformComponent>()!!
        // Compare the actually presented scale: the initial visualScale already carries the resolved
        // scale, but the transform may not, so a position/rotation match alone must not skip it.
        val scaleApplied=abs(transform.scaleVector.x-scale)<=.0001f && abs(transform.scaleVector.y-scale)<=.0001f &&
            abs(transform.scaleVector.z-scale)<=.0001f
        if(transform.position==position && transform.quaternion==rotation && scaleApplied)return
        transform.position=position;transform.quaternion=rotation
        transform.scaleVector=Vector3(scale);visualScale=scale
        initialDistanceChecked=true
        scene.invalidateMasks()
    }
    internal fun applyDesktopAlpha(value: Float) {
        if(desktopAlpha==value)return
        desktopAlpha=value;familyOpacity.opacity=value
        if(waitingForDesktopReveal && value>0f) {
            waitingForDesktopReveal=false
            syncRootVisibility()
            scene.invalidateMasks()
        }
    }
    /** Keep the drawable subtree off while its endpoint prepares real content for an entrance. */
    internal fun prepareDesktopReveal() {
        waitingForDesktopReveal=true
        syncRootVisibility()
    }

    private fun syncRootVisibility() {
        // Host attachments live under this root and must keep producing frames.
        // Their separate drawable stays hidden in ModelHostRaster until the handoff.
        root.enabled=presentationAvailable && (hostContent!=null || !waitingForDesktopReveal)
    }
    internal fun applyDesktopFade(value: ModelEdgeFade?) {
        if(desktopEdgeFade==value)return
        desktopEdgeFade=value
        pushEdgeFade()
    }
    /** The body fades its outer edge; a chrome part only fades when the edge touches its side. */
    internal fun edgeFadeFor(part: ModelChromePart?): ModelEdgeFade? = when(part) {
        null -> desktopEdgeFade
        ModelChromePart.LEFT -> desktopEdgeFade?.takeIf {
            it.horizontal == ModelHorizontalEdge.LEFT || it.vertical != null
        }
        ModelChromePart.RIGHT -> desktopEdgeFade?.takeIf {
            it.horizontal == ModelHorizontalEdge.RIGHT || it.vertical != null
        }
        // The title band is at the top: a top fade hides it, a bottom fade leaves it untouched.
        // Its own raster is not at the window's side edge, so never apply the horizontal ramp here.
        ModelChromePart.TITLE -> desktopEdgeFade?.takeIf { it.vertical == ModelVerticalEdge.TOP }
            ?.copy(horizontal = null)
    }
    /**
     * Presentation fades and edge bands still clip input. Occlusion's whole-window translucency
     * is visual feedback: its exposed area must remain selectable through the normal hit geometry.
     */
    internal fun hitMask(part: ModelChromePart?): ModelHitMask {
        if (desktopAlpha < ModelHitMask.OPAQUE_ALPHA) return ModelHitMask.EMPTY
        return ModelHitMask.from(edgeFadeFor(part))
    }
    internal fun hitMaskFor(control: ModelControl): ModelHitMask = hitMask(when (control) {
        ModelControl.DRAG -> ModelChromePart.TITLE
        ModelControl.RESIZE_TOP_LEFT, ModelControl.RESIZE_LEFT -> ModelChromePart.LEFT
        ModelControl.RESIZE_TOP_RIGHT, ModelControl.RESIZE_RIGHT -> ModelChromePart.RIGHT
        else -> null
    })
    /** Compose bodies read the fade through their raster effect; Linux bodies render natively. */
    private fun pushEdgeFade() {
        if(hostContent!=null)return
        val fade = desktopEdgeFade
        sink.onEdgeFade(id, fade?.horizontal == ModelHorizontalEdge.LEFT,
            fade?.horizontal == ModelHorizontalEdge.RIGHT, fade?.vertical == ModelVerticalEdge.TOP,
            fade?.vertical == ModelVerticalEdge.BOTTOM, fade?.fraction ?: 0f)
    }
    /** Translation seeds its measured attachment before waiting for the independent body's first frame. */
    internal fun releaseWhenPrepared(target: ShellPose) { pendingReleasePose=target }
    internal fun releaseFromContainer() = animateReleaseTo(shellReleasePose(shellPose(), viewerPosition()))
    private fun animateReleaseTo(target: ShellPose) {
        interruptMotion()
        freeBaselinePending=true
        val reduced=(scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
        scene.scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(poseTarget,target)),reduced))
        if(reduced)scene.scheduler.currentLease(poseTarget)?.let {
            scene.scheduler.presentDirect(it,target.position,target.rotation,target.scale,1f)
        }
    }

    internal fun adoptDistanceBaseline() {
        viewerPosition()?.let {distanceScale.adopt(distance(shellPose().position,it),visualScale)}
    }
    internal fun presentPropPose(value: ShellPose) {
        if (presentImmediate(value)) { placed=true; initialDistanceChecked=true; adoptDistanceBaseline() }
        syncRootVisibility()
        scene.invalidateMasks()
    }
    internal fun presentGesturePose(pose: ShellPose) = presentOwned(pose.position,pose.rotation,pose.scale)
    internal fun presentImmediate(value: ShellPose,driver: ShellPoseDriver=ShellPoseDriver.DESKTOP): Boolean {
        val lease=scene.scheduler.acquire(poseTarget,driver)?:return false
        val result=scene.scheduler.presentDirect(lease,value.position,value.rotation,value.scale)
        lease.close()
        return result
    }
    private fun presentOwned(position: Vector3,rotation: Quat,scale: Float): Boolean {
        val lease=poseLease?.takeIf {it.valid}?:return false
        return scene.scheduler.presentDirect(lease,position,rotation,scale)
    }
    private fun releasePoseLease() {poseLease?.close();poseLease=null}

    /**
     * Drops pending drag inertia and mouse samples without presenting a jump. Called before a new
     * manipulation starts, so any gesture still attached to this window is closed here: a resize
     * transaction is released at the last preview and the root keeps its current pose.
     */
    fun interruptMotion() {
        finishTrace("interrupted")
        pendingReleasePose=null
        spatialDrag=null;titleDepthMotion=null;mouseTitlePivot=null;mouseDragInput=null;presentationTime=null;presentationDelta=0f
        draggingCollapsedHandle=false
        if(dragging) {
            if(resizeStart!=null) {previewLatest();resizeMotion.release()}
            dragging=false;gesturePlane=null;mouseDragging=false;cursor.enabled=false;activeControl=null
        }
        releasePoseLease()
    }
    private fun facingViewer(position: Vector3): Quat? {
        val viewer=viewerPosition()?:return null
        val d=viewer-position;val horizontal=sqrt(d.x*d.x+d.z*d.z)
        if(horizontal<.00001f)return null
        return shellFacingViewer(position,viewer)
    }

    private fun viewerPosition()=scene.placementPose()?.position?.let {scene.owner.convertPositionFrom(it,null)}
    private fun presentSpatialDrag(motion: ModelSpatialDrag,viewer: Vector3,depth: ModelSpatialDepth.Sample?=null) {
        val pose=motion.alignedPose(shellPose(),scaleAt(motion.position,viewer)) {scene.spatialFacing(it,viewer)}
        dragTrace?.solve(viewer,motion.inputPoint,motion.targetPoint,pose.position,depth)
        if (prop.raw!=null) prop.record(pose)
        presentOwned(pose.position,pose.rotation,pose.scale)
    }
    private fun updateCursor() {
        if(mouseDragging && titleDepthMotion!=null) {
            updateLocalCursor(mouseTitlePivot)
            return
        }
        val pointer=if(mouseDragging)spatialDrag?.inputPoint else gesturePlane?.pointer
        if(pointer==null) {cursor.enabled=false;return}
        val viewer=viewerPosition()
        if(viewer==null) {cursor.enabled=false;return}
        val h=root.convertPositionFrom(viewer,scene.owner)
        val p=root.convertPositionFrom(pointer,scene.owner)
        updateLocalCursor(ModelGesturePlane.intersect(Vector3.ZERO,Vector3(0f,0f,1f),p,h))
    }
    private fun updateLocalCursor(hit: Vector3?) {
        cursor.enabled=bodyVisible && hit!=null
        hit?.let {cursor.components.get<TransformComponent>()!!.position=it+Vector3(.009f,-.014f,.004f)}
    }
    override fun close() {
        if(closed)return
        finishTrace("closed")
        closed=true;scene.releaseInput(this);if(hostContent==null)sink.onSurfaceGone(id)
        prop.close()
        attachedPlacement?.close()
        // Retirement drops this presentation's unfinished intent; the business record keeps its memory.
        userResizeIntent=null;freeBaselinePending=false
        scene.targets.keys.filter { scene.targets[it]?.window===this }.forEach(scene.targets::remove)
        scene.detachPanels(id)
        scene.panels.removeOwner(id)
        contentHitLease?.close();contentHitLease=null
        closePointerSurfaces()
        bodyComponentLease?.close();bodyComponentLease=null
        // Presentation retirement only: registry records, topology and business sessions stay alive.
        rememberPresentation()
        releasePoseLease();poseBinding?.close();poseBinding=null
        frame.close()
        bodyDrawLeases.forEach {it.close()};bodyDrawLeases.clear()
        root.destroy()
        roundedResizePreview.close()
        hostUiView=null
        occlusionLease?.close();occlusionLease=null
        activeTarget?.close();pendingTarget?.close()
        retired.forEach {it.first.close()};retired.clear()
    }
    companion object {
        const val MAX_DRAG_DISTANCE_M=ModelWindowLimits.MAX_DISTANCE_M
    }
}
