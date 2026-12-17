package com.zkwz.spatialstudio.windowhost

import android.graphics.HardwareRenderer
import android.graphics.RenderNode
import android.graphics.Paint
import android.graphics.Path
import android.graphics.BlendMode
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.*
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.ecs.video.VideoDimensionMode
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId

internal data class ModelHostEffect(val mask: ModelFeatherMask?,val previous: ModelFeatherMask?,val blend: Float,val alpha: Float,
    val edge: ModelEdgeFade? = null,
    val hardOcclusion: List<List<androidx.compose.ui.geometry.Offset>> = emptyList())

/** GPU-only presentation of the actual recorded UI. AttachmentPanel retains all layout/input ownership. */
internal class ModelHostRaster(val scene: ImmersiveScene,val key: Any,private val initialOwner: WindowId?,
    private val inputEnabled: Boolean = true) : AutoCloseable {
    val owner: WindowId? get()=(key as? ModelPanelOwnerKey)?.windowOwner?:initialOwner
    private val initialTarget=scene.componentOwner(key,initialOwner)
    internal val semanticOwner get()=(key as? ModelPanelOwnerKey)?.let {ShellTargetId.Window(it.windowOwner)}?:initialTarget
    internal val inputOwner get()=owner?.takeUnless {semanticOwner is ShellTargetId.Region}
    private val family get()=when(key) {
        is ModelPlacementToolbarKey, is PassthroughDrawing, is ShellNotificationKey, FullSpaceOnboardingKey, FullOnboardingCueKey, FullOnboardingSuccessKey, FullSideControlHintKey -> key
        else -> when(val target=semanticOwner) {
            is ShellTargetId.Window ->target.id
            is ShellTargetId.Region -> if (target == scene.region.target) scene.region.surfaceFamily(key) else target.id
        }
    }
    private var registeredOwner=owner
    private var componentExposure=ShellComponentExposure.NONE
    private var componentLease: ShellComponentLease?=null
    private val drawable=Entity()
    private val visual=Entity()
    private val handler=Handler(Looper.getMainLooper())
    private var parent: Entity?=null
    /** The target the visual/input/presentation really display: it has committed at least one GPU frame. */
    @Volatile private var active: Target?=null
    /** Off-screen replacement candidate; it becomes [active] only on its own real GPU frame commit. */
    @Volatile private var candidate: Target?=null
    @Volatile private var closed=false
    var inputView: android.view.View?=null
    var inputOrigin=androidx.compose.ui.geometry.Offset.Zero
    var hoverPosition by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    var gazePosition by mutableStateOf<androidx.compose.ui.geometry.Offset?>(null)
    private val maskShader=ModelMaskShader()
    // The three program variants belong to the raster; target dimensions are uniforms.
    private var preparationStage=0
    var effects: ()->ModelHostEffect = {ModelHostEffect(null,null,1f,1f)}
    private val opacity=OpacityControllerComponent(1f).also {drawable.components.set(it)}
    private var appliedAlpha=1f
    private data class Source(val layer: GraphicsLayer,val target: Target,val density: Density,
        val direction: LayoutDirection,val onCommit: ()->Unit,val bodyFrame: HostBodyFrame?)
    private var source: Source?=null
    private var appliedEffect: ModelHostEffect?=null
    private val redraw=mutableLongStateOf(0L)
    private var consumedRedraw=0L
    fun requestFrame() {
        // A group of animated children can all request the same draw. Only the first
        // outstanding request writes snapshot state; the requester is not an observer.
        if(!closed)Snapshot.withoutReadObservation {
            if(redraw.longValue==consumedRedraw)redraw.longValue=consumedRedraw+1
        }
    }
    private fun registerDraw()=scene.drawLayers.register(visual,family,
        {if(visible)active?.drawGeometry else null},
        alwaysOnTop = key is ShellNotificationKey || key==FullSpaceOnboardingKey || key==FullOnboardingCueKey || key==FullOnboardingSuccessKey || key==FullSideControlHintKey,
        spatialAnchor = drawable.takeIf { key is ModelPlacementToolbarKey },ownsVideoMaterial=true) {scene.inputChildOrder(key)}
    private var drawLease: AutoCloseable?=null
    private val retired=ArrayDeque<Pair<Target,Long>>()
    fun countSurfaceTargets(result: ModelSurfaceTargets) {
        active?.let {result.active.add(it.width,it.height)}
        candidate?.let {result.candidate.add(it.width,it.height)}
        for((target,_) in retired)result.awaitingRetirement.add(target.width,target.height)
    }
    val hitEntity get()=drawable
    val visible get()=drawable.enabledInHierarchy && active?.framed==true && scene.panels.entries[key]?.presented!=false
    // A title drawable is below its hit owner; that owner's input gate must not certify its own pixels.
    val contentFrameCommitted get()=active?.framed==true
    val framePrepared get()=contentFrameCommitted && parent!=null && scene.panelVisible(key)
    val inputSize get()=active?.let {androidx.compose.ui.unit.IntSize(it.width,it.height)}
    val presentationPlane get()=parent
    val presentationGeometry get()=active?.geometry
    /** Flatten the actual Main-owned recording once; only immutable hardware pixels reach the two outputs. */
    suspend fun freezeFrame(full: ShellFrozenImage, thumbnail: ShellFrozenImage) {
        val captured=checkNotNull(source) { "Host frozen source unavailable" }
        check(!closed && captured.target===active && active?.framed==true && !captured.layer.isReleased)
        val buffer=android.hardware.HardwareBuffer.create(full.width,full.height,
            android.hardware.HardwareBuffer.RGBA_8888,1,
            android.hardware.HardwareBuffer.USAGE_GPU_COLOR_OUTPUT or android.hardware.HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE)
        val renderer=android.graphics.HardwareBufferRenderer(buffer)
        val node=recordFrame(captured,ModelHostEffect(null,null,1f,1f))
        try {
            renderer.setContentRoot(node)
            kotlinx.coroutines.withTimeout(1_000) {
                kotlinx.coroutines.suspendCancellableCoroutine<Unit> { continuation ->
                    renderer.obtainRenderRequest().draw(scene.occlusion.controlExecutor) { result ->
                        try {
                            check(result.status==android.graphics.HardwareBufferRenderer.RenderResult.SUCCESS)
                            result.fence.use {check(it.await(java.time.Duration.ofMillis(500))) { "Frozen Host GPU fence timed out" }}
                            if(continuation.isActive)continuation.resumeWith(Result.success(Unit))
                        } catch(error: Throwable) {if(continuation.isActive)continuation.resumeWith(Result.failure(error))}
                    }
                }
            }
            check(!closed && source?.target===captured.target)
            val image=checkNotNull(android.graphics.Bitmap.wrapHardwareBuffer(buffer,
                android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)))
            full.draw(image);thumbnail.draw(image)
        } finally {
            // These nodes share a Compose subtree: retirement stays on Main, never on the fence executor.
            renderer.close();node.discardDisplayList();buffer.close()
        }
    }
    fun captureFrame(complete: (android.graphics.Bitmap?,Int)->Unit) {
        val output=active
        if(closed || output?.framed!=true) {complete(null,android.view.PixelCopy.ERROR_SOURCE_NO_DATA);return}
        val bitmap=android.graphics.Bitmap.createBitmap(output.width,output.height,android.graphics.Bitmap.Config.ARGB_8888)
        captureFrame(bitmap) {code ->complete(bitmap,code)}
    }
    /** Explicit user screenshots can copy straight into their owned document bitmap. */
    fun captureFrame(bitmap: android.graphics.Bitmap,complete: (Int)->Unit) {
        val output=active
        if(closed || output?.framed!=true) {complete(android.view.PixelCopy.ERROR_SOURCE_NO_DATA);return}
        val hold=owner?.let(scene::holdCapture)
        output.retainCapture()
        try {
            android.view.PixelCopy.request(output.surface,bitmap,{code ->
                try {complete(code)}finally {output.releaseCapture();hold?.close()}
            },handler)
        } catch(error: IllegalArgumentException) {
            output.releaseCapture();hold?.close()
            complete(android.view.PixelCopy.ERROR_SOURCE_INVALID)
        }
    }
    private val body=key=="content-${owner?.raw}"
    private val usesBodyHit=body || scene.panels.entries[key]?.replacesBodyInput==true
    val nativeDrag=initialOwner!=null && key==scene.chromeKey(initialOwner,ModelChromePart.TITLE)
    private var hitLease: AutoCloseable?=null
    private class Target(private val handler: Handler,val width: Int,val height: Int,val widthM: Float,val heightM: Float,val requestDraw: ()->Unit) {
        val geometry=ModelGeometry(width,height,1,widthM,heightM)
        // The video leaf already carries physical size in its scale. Sorting uses its unit mesh.
        val drawGeometry=ModelGeometry(width,height,1,1f,1f)
        private val commitExecutor=java.util.concurrent.Executor {handler.post(it)}
        val texture=ModelRenderTrace.section("ss.host.texture_create") {SurfaceRenderTexture(width,height).also {it.toGlobal()}}
        val surface=ModelRenderTrace.section("ss.host.surface_acquire") {checkNotNull(texture.acquireSurface())}
        val material=ModelRenderTrace.section("ss.host.material_create") {VideoMaterial(BlendingMode.TRANSPARENT,VideoDimensionMode.MONO,MaterialCullingMode.NONE,Color4(0f,0f,0f,0f)).apply {
            bindSurfaceRenderTexture(texture);setDepthWrite(false);setDepthTest(false);toGlobal()
        }}
        private var renderer: HardwareRenderer?=null
        private var currentRoot: RenderNode?=null
        private var unmaskedSource: Source?=null
        @Volatile var closed=false
        var framed=false
        var preparationPending=false
        private var captures=0
        fun retainCapture() {captures++}
        fun releaseCapture() {if(--captures==0 && closed)releaseResources()}
        fun reusableRoot(source: Source): RenderNode? {
            val recorded=unmaskedSource?:return null
            return currentRoot?.takeIf {recorded.layer===source.layer && recorded.density==source.density &&
                recorded.direction==source.direction}
        }
        fun render(node: RenderNode,source: Source?,commit: ()->Unit) {
            if(closed){node.discardDisplayList();return}
            val renderer=renderer?:HardwareRenderer().apply {setOpaque(false);setSurface(surface)}.also {renderer=it}
            val previous=currentRoot?.takeUnless {it===node}
            if(currentRoot!==node)renderer.setContentRoot(node)
            currentRoot=node
            unmaskedSource=source
            val submittedAt=if(android.os.Trace.isEnabled())java.lang.System.nanoTime()else 0L
            val flags=ModelRenderTrace.section("ss.host.sync") {renderer.createRenderRequest().setVsyncTime(java.lang.System.nanoTime()).setFrameCommitCallback(commitExecutor) {
                // The current root remains the renderer's source for autonomous redraws (e.g. video).
                // Release only the root superseded by this committed frame.
                previous?.discardDisplayList()
                if(!closed) {
                    if(submittedAt!=0L)ModelRenderTrace.counter("ss.host.commit_callback_us",(java.lang.System.nanoTime()-submittedAt)/1_000)
                    commit()
                }
            }.syncAndDraw()}
            ModelRenderTrace.counter("ss.host.sync_flags",flags.toLong())
            check(flags and (HardwareRenderer.SYNC_CONTEXT_IS_STOPPED or HardwareRenderer.SYNC_LOST_SURFACE_REWARD_IF_FOUND)==0) {"Host GPU surface unavailable"}
            // FRAME_DROPPED already schedules an internal retry. Only an explicit redraw request
            // needs another source frame; feeding dropped frames back into Compose adds work.
            if(flags and HardwareRenderer.SYNC_REDRAW_REQUESTED!=0)
                handler.post {if(!closed)requestDraw()}
        }
        fun discardIfUnused(node: RenderNode) {if(currentRoot!==node)node.discardDisplayList()}
        fun close() {
            if(closed)return
            closed=true
            if(captures==0)releaseResources()
        }
        private fun releaseResources() {
            handler.post {
                renderer?.destroy();renderer=null;currentRoot?.discardDisplayList();currentRoot=null;unmaskedSource=null;surface.release()
                texture.close();material.close()
            }
        }
    }
    private data class Frame(val source: Source,val effect: ModelHostEffect,val queuedAt: Long)
    private val lock=Any()
    @Volatile private var latest: Frame?=null
    private var queued=false
    private var lastFailure=0L
    init {
        scene.owner.addChild(drawable);drawable.addChild(visual);drawable.enabled=false
        // The title is a visible child of the permanent drag owner, never a replacement input target.
        componentLease=scene.components.register(ShellComponentSpec(key,semanticOwner,scene.componentKind(key,owner),
            {scene.componentContext(key,owner)}) {exposure ->setExposure(exposure)})
    }
    private fun setExposure(exposure: ShellComponentExposure) {
        val previous=componentExposure
        componentExposure=exposure
        val input=inputEnabled && (exposure==ShellComponentExposure.INTERACTIVE ||
            exposure==ShellComponentExposure.DISCOVERY || exposure==ShellComponentExposure.FOCUS_ONLY)
        // Opening a modal still cancels any business press already sent to this View.
        if(exposure==ShellComponentExposure.FOCUS_ONLY && previous!=exposure)scene.uiInput.retire(this)
        if(!input) {
            scene.uiInput.retire(this)
            // The live exposure predicate withdraws the collision, without discarding a
            // window's private clipping leaves during an automatic handoff.
            if(exposure==ShellComponentExposure.NONE || !isWindowMotionFamily(family)) {
                hitLease?.close();hitLease=null
            }
        }
        if(exposure==ShellComponentExposure.NONE) {
            drawable.enabled=false;hoverPosition=null;gazePosition=null
            drawLease?.close();drawLease=null
            source=null;appliedEffect=null;maskShader.clear();preparationStage=0
            synchronized(lock){latest=null}
            visual.components.remove(VideoComponent::class.java)
            releaseTargets()
        } else {
            if(drawLease==null)drawLease=registerDraw()
            if(input && hitLease==null && !usesBodyHit && !nativeDrag)
                hitLease=scene.hitPlanes.register(key,family,drawable,
                    {active?.geometry},
                    {visible && (componentExposure==ShellComponentExposure.INTERACTIVE || componentExposure==ShellComponentExposure.DISCOVERY) &&
                        scene.navigationBar.navigationInputEnabled(key) && scene.onboardingRasterInputEnabled(key,owner)},{scene.inputChildOrder(key)},
                    hitMask={
                        if(key==FullOnboardingCueKey)scene.onboarding.cueInputMask(inputSize,inputOrigin)
                        else if(scene.keyboard.owns(key) && (scene.panels.entries[key]?.occlusion?.alpha?:1f)<ModelHitMask.OPAQUE_ALPHA)
                            ModelHitMask.EMPTY
                        else if(scene.isSideControls(key))scene.panels.entries[key]?.sideControlsHitMask
                        else owner?.let {scene.windows[it]?.hitMask(null)} ?: ModelHitMask.FULL
                    }, hitPolygons=when(key) {
                        ShellNavigationBar.SHORTCUTS_KEY -> ({ShellNavigationBar.ShortcutHitPolygons})
                        ShellNavigationBar.OPERATION_KEY -> ({scene.navigationBar.operationHitPolygons})
                        ShellNavigationBar.UTILITY_RAIL_KEY -> ({scene.navigationBar.utilityRailHitPolygons})
                        else -> if(key==scene.region.barKey || scene.region.isMenuKey(key) || scene.region.isOperationsKey(key))
                            ({scene.region.hitPolygons(key)}) else null
                    },
                    windowBody=scene.panels.entries[key]?.resizeSpec!=null)
            // Input-only exposure changes reuse the committed pixels. Keep requesting a real draw
            // for cold starts, reacquisition after NONE and in-flight target replacements.
            if(previous==ShellComponentExposure.NONE || source==null || !contentFrameCommitted || candidate!=null)requestFrame()
        }
    }
    fun bind(entity: Entity?) {if(!closed && parent!==entity){
        parent=entity
        if(nativeDrag) {
            // Detach before ModelWindow destroys its root; raster disposal can follow composition later.
            val ownerEntity=if(entity!=null)owner?.let {scene.windows[it]?.dragHandleEntity}?:scene.owner else scene.owner
            if(drawable.getParent()?.getUUID()!=ownerEntity.getUUID())ownerEntity.addChild(drawable)
        }
        syncPose()
    }}
    fun syncPose() {
        if(closed)return
        val liveOwner=owner
        if(registeredOwner!=liveOwner) {
            registeredOwner=liveOwner
            hitLease?.close();hitLease=null
            drawLease?.close();drawLease=null
            // Change only the real hit/draw family. The existing raster retains its committed frame.
            scene.components.reassignOwner(key,semanticOwner)
        }
        while(retired.isNotEmpty() && retired.first().second<=scene.presentationFrame) {
            retired.first().first.close();retired.removeFirst()
        }
        val source=parent
        if(source==null || componentExposure==ShellComponentExposure.NONE || !scene.panelVisible(key) ||
            (liveOwner!=null && semanticOwner !is ShellTargetId.Region &&
                scene.windows[liveOwner]?.let { !it.minimized && it.root.enabledInHierarchy && !it.waitingForDesktopReveal }!=true)) {
            if(drawable.selfEnabled)drawable.enabled=false
            hoverPosition=null;gazePosition=null;return
        }
        // Keep the visible drawable in the Stage model hierarchy, outside the SDK attachment RenderGroup.
        // Only the title follows a different parent. Convert all three scale components
        // together, including the non-uniform fit used by a resized Host body.
        val coordinateParent=if(nativeDrag)drawable.getParent()?:scene.owner else scene.owner
        val origin=source.convertPositionTo(Vector3.ZERO,coordinateParent)
        val rotation=source.convertRotationTo(com.pico.spatial.core.math.Quat(),coordinateParent)
        val size=source.convertScaleTo(Vector3.ONE,coordinateParent)
        drawable.components.get<TransformComponent>()!!.let {
            if(it.position!=origin)it.position=origin
            if(it.quaternion!=rotation)it.quaternion=rotation
            if(it.scaleVector!=size)it.scaleVector=size
        }
        if(!drawable.selfEnabled) {
            applyOpacity(effects().alpha)
            drawable.enabled=true
        }
    }
    fun hit(origin: Vector3,point: Vector3,inside: Boolean=true): androidx.compose.ui.geometry.Offset? {
        val source=parent?:return null
        val output=active?:return null
        // Selection follows the visible geometry. Temporary input readiness must not expose a lower family.
        if(closed || !drawable.enabledInHierarchy || scene.panels.entries[key]?.presented==false)return null
        val h=source.convertPositionFrom(origin,scene.owner)
        val q=source.convertPositionFrom(point,scene.owner)
        val dz=q.z-h.z
        if(kotlin.math.abs(dz)<.00001f)return null
        val t=-h.z/dz
        if(t<=0f)return null
        val p=h+(q-h)*t
        val x=(p.x/output.widthM+.5f)*output.width
        val y=(.5f-p.y/output.heightM)*output.height
        if(!x.isFinite() || !y.isFinite() || inside && (x<0 || y<0 || x>output.width || y>output.height))return null
        return androidx.compose.ui.geometry.Offset(x,y)+inputOrigin
    }
    /** Native target has already resolved this surface; transport its local pixel position only. */
    fun pixelsAt(point: Vector3,inside: Boolean=true): androidx.compose.ui.geometry.Offset? {
        val source=parent?:return null
        val output=active?:return null
        if(closed || !drawable.enabledInHierarchy || scene.panels.entries[key]?.presented==false)return null
        val p=source.convertPositionFrom(point,scene.owner)
        val x=(p.x/output.widthM+.5f)*output.width;val y=(.5f-p.y/output.heightM)*output.height
        if(!x.isFinite() || !y.isFinite() || inside && (x<0f || y<0f || x>output.width || y>output.height))return null
        return androidx.compose.ui.geometry.Offset(x,y)+inputOrigin
    }
    /**
     * Window-local metres for a point already resolved to this raster. The click slop is physical,
     * so a downsampled raster must not shrink the movement that still counts as a press.
     */
    fun inputPointMeters(point: androidx.compose.ui.geometry.Offset): androidx.compose.ui.geometry.Offset? {
        val output=active?:return null
        if(closed || output.width<=0 || output.height<=0 || output.widthM<=0f || output.heightM<=0f)return null
        val local=point-inputOrigin
        val x=(local.x/output.width-.5f)*output.widthM
        val y=(.5f-local.y/output.height)*output.heightM
        if(!x.isFinite() || !y.isFinite())return null
        return androidx.compose.ui.geometry.Offset(x,y)
    }
    /** Inverse of pixelsAt in the Stage owner space; used by the keyboard's captured grab handle. */
    fun stagePoint(point: androidx.compose.ui.geometry.Offset): Vector3? {
        val source=parent?:return null
        val local=inputPointMeters(point)?:return null
        return scene.owner.convertPositionFrom(Vector3(local.x,local.y,0f),source)
    }
    fun drawBody(layer: GraphicsLayer,scope: ContentDrawScope,frame: HostBodyFrame) {
        consumedRedraw=redraw.longValue
        val width=scope.size.width.toInt();val height=scope.size.height.toInt()
        frame.window.hostDrawWidth=width;frame.window.hostDrawHeight=height
        // Never overwrite the live display-list with an intermediate constrained layout.
        // A zero-opacity producer still records its real first frame before reveal.
        if(closed || componentExposure==ShellComponentExposure.NONE ||
            width!=frame.raster.widthPx || height!=frame.raster.heightPx)return
        ModelRenderTrace.section("ss.host.body.draw") {
            ModelRenderTrace.section("ss.host.source") {
                with(scope) {layer.record {scope.drawContent()}}
            }
            submit(layer,width,height,scope,scope.layoutDirection,bodyFrame=frame)
        }
    }
    fun draw(layer: GraphicsLayer,width: Int,height: Int,density: Density,direction: LayoutDirection,
        onCommit: ()->Unit) {
        if(closed || width<=0 || height<=0)return
        consumedRedraw=redraw.longValue
        if(componentExposure==ShellComponentExposure.NONE)return
        submit(layer,width,height,density,direction,onCommit)
    }
    private fun submit(layer: GraphicsLayer,width: Int,height: Int,density: Density,direction: LayoutDirection,
        onCommit: ()->Unit = {},bodyFrame: HostBodyFrame?=null) {
        val content=scene.content?:return
        val meters=content.convertSize(Vector3(width.toFloat(),height.toFloat(),0f),ViewCoordinateSpace.Local,scene.owner)
        val w=kotlin.math.abs(meters.x);val h=kotlin.math.abs(meters.y)
        if(w<=0 || h<=0)return
        val output=targetFor(width,height,w,h)
        // Re-recorded pixels live in the layer. Reuse only the immutable routing facts,
        // never a DrawScope or the previous producer's ticket or completion callback.
        val current=source
        val captured=if(current!=null && current.layer===layer && current.target===output &&
            current.bodyFrame===bodyFrame && current.onCommit===onCommit && current.direction==direction &&
            current.density.density==density.density && current.density.fontScale==density.fontScale)current
        else Source(layer,output,Density(density.density,density.fontScale),direction,onCommit,bodyFrame).also {source=it}
        // Stage handles pose, opacity and mask changes independently of the business display-list.
        Snapshot.withoutReadObservation {
            val effect=effects()
            applyOpacity(effect.alpha)
            present(captured,effect)
        }
    }
    private fun matches(target: Target,width: Int,height: Int,w: Float,h: Float) =
        target.width==width && target.height==height && target.widthM==w && target.heightM==h
    /**
     * The displayed target keeps ownership of the real frame. A different geometry only gets an
     * off-screen candidate, and an uncommitted candidate never replaces or blocks the active one.
     */
    private fun targetFor(width: Int,height: Int,w: Float,h: Float): Target {
        val current=active
        if(current!=null && matches(current,width,height,w,h)) {
            // The source returned to the displayed geometry: drop the uncommitted replacement.
            discardCandidate()
            return current
        }
        val pending=candidate
        if(pending!=null && matches(pending,width,height,w,h))return pending
        discardCandidate()
        val created=Target(handler,width,height,w,h,::requestFrame)
        if(current==null) {
            // Cold start has no real frame to preserve; the first target is the displayed one.
            active=created;bindTarget(created)
        } else candidate=created
        return created
    }
    private fun bindTarget(target: Target) {
        visual.components.get<TransformComponent>()!!.scaleVector=Vector3(target.widthM,target.heightM,1f)
        visual.components.set(VideoComponent(scene.resources.surfaceMesh,target.material));scene.drawLayers.refresh(visual)
    }
    private fun discardCandidate() {
        val pending=candidate?:return
        candidate=null
        synchronized(lock){if(latest?.source?.target===pending)latest=null}
        pending.close()
    }
    private fun promote(target: Target) {
        val firstFrame = !target.framed
        target.framed=true
        // Region occlusion consumes only committed face geometry, including the first frame.
        if (firstFrame && scene.region.ownsKey(key) && key != scene.region.tooltipKey && key != scene.region.desktopBadgeKey) scene.invalidateMasks()
        if(active===target)return
        val previous=active
        active=target
        if(candidate===target)candidate=null
        bindTarget(target)
        // Retire the old real target only after the replacement really exists.
        previous?.takeIf {!it.closed}?.let {retired+=it to (scene.presentationFrame+2)}
    }
    private fun isLive(target: Target) = !target.closed && (target===active || target===candidate)
    private fun releaseTargets() {
        candidate?.close();candidate=null
        active?.close();active=null
        retired.forEach {it.first.close()};retired.clear()
    }
    /** Stage effects invalidate the output only. The live Compose content is captured by drawWithContent. */
    fun presentEffects() {
        if(closed || componentExposure==ShellComponentExposure.NONE)return
        // A hidden, already committed attachment needs no mask-only submissions. Its own draw()
        // still handles content, visibility revisions, and size changes. On reveal syncPose enables
        // the leaf before this pass, which compares the current effect with the last real submission.
        if(!body && !drawable.enabledInHierarchy && appliedEffect!=null && candidate==null && active?.framed==true)return
        val effect=effects()
        applyOpacity(effect.alpha)
        val captured=source?:return
        val previous=latest?.effect?:appliedEffect
        if(previous!=null && previous.mask===effect.mask && previous.previous===effect.previous && previous.blend==effect.blend && previous.edge==effect.edge && previous.hardOcclusion==effect.hardOcclusion)return
        present(captured,effect)
    }
    /** Uses the real live source and existing visible target, entirely on Main. No content-ready event. */
    fun prepareStep(mask: ModelFeatherMask): Boolean {
        if(closed || preparationStage>=3 || !visible)return false
        val captured=source?:return false
        val output=captured.target
        if(active!==output || output.closed || captured.layer.isReleased || output.preparationPending)return false
        if(synchronized(lock){queued || latest!=null})return false
        val effect=effects()
        if(effect.mask!=null || effect.previous!=null)return false
        if(maskShader.prepareStep())return true
        val stage=preparationStage
        val neutral=when(stage) {
            0 -> effect.copy(mask=mask,previous=null,blend=1f)
            1 -> effect.copy(mask=null,previous=mask,blend=0f)
            else -> effect.copy(mask=mask,previous=mask,blend=.5f)
        }
        output.preparationPending=true
        try {render(captured,neutral) {
            output.preparationPending=false
            // A replacement may start the same step while the old target's callback is in flight.
            if(preparationStage==stage)preparationStage++
        }}
        catch(error: Exception){output.preparationPending=false;throw error}
        return true
    }
    private fun applyOpacity(alpha: Float) {
        val inherited=if(nativeDrag || key is ShellWindowFocus.Group || semanticOwner is ShellTargetId.Region)1f
            else owner?.let {scene.windows[it]?.desktopAlpha}?:1f
        val value=(alpha*inherited).coerceIn(0f,1f)
        if(value!=appliedAlpha){opacity.opacity=value;appliedAlpha=value}
    }
    fun releaseSource(layer: GraphicsLayer) {
        if(source?.layer===layer) {
            source=null;appliedEffect=null
            synchronized(lock){latest=null}
        }
    }
    private fun present(source: Source,effect: ModelHostEffect) {
        if(closed || !isLive(source.target) || source.layer.isReleased)return
        // Merge before recording the final node; a content draw and an effect tick may share one frame.
        synchronized(lock) {
            val queuedAt=latest?.queuedAt?:if(android.os.Trace.isEnabled())java.lang.System.nanoTime()else 0L
            latest=Frame(source,effect,queuedAt)
            if(queued)return
            queued=true
        }
        handler.post(::drain)
    }
    private fun record(source: Source,effect: ModelHostEffect): RenderNode = ModelRenderTrace.section("ss.host.record") {recordFrame(source,effect)}
    private fun render(source: Source,effect: ModelHostEffect,commit: ()->Unit) {
        val output=source.target
        // The wrapper only references the persistent GraphicsLayer. Its child display-list is
        // synchronized by HardwareRenderer on every draw; content changes need no new wrapper.
        // Masked roots still record/rebind all uniforms, including after candidate-size changes
        // and neutral preparation, because the mask shader is shared by this raster's targets.
        val unmasked=effect.mask==null && effect.previous==null && effect.edge==null && effect.hardOcclusion.isEmpty()
        val reused=if(unmasked)output.reusableRoot(source)else null
        ModelRenderTrace.counter("ss.host.root_reused",if(reused!=null)1L else 0L)
        val node=reused?:record(source,effect)
        try {output.render(node,source.takeIf {unmasked},commit)}
        catch(error: Exception) {output.discardIfUnused(node);throw error}
    }
    private fun recordFrame(source: Source,effect: ModelHostEffect): RenderNode {
        val output=source.target
        val width=output.width;val height=output.height
        val mask=effect.mask;val previousMask=effect.previous;val maskBlend=effect.blend;val edge=effect.edge
        val node=RenderNode("host-ui-recording").apply {setPosition(0,0,width,height)}
        val canvas=node.beginRecording(width,height)
        canvas.drawColor(Color.TRANSPARENT,BlendMode.CLEAR)
        val feathered=mask!=null || previousMask!=null || edge!=null
        val masked=feathered || effect.hardOcclusion.isNotEmpty()
        val checkpoint=if(masked)canvas.saveLayer(0f,0f,width.toFloat(),height.toFloat(),null)else canvas.save()
        // Recording a hardware layer into another hardware canvas does not read pixels back.
        CanvasDrawScope().draw(source.density,source.direction,Canvas(canvas),Size(width.toFloat(),height.toFloat())) {drawLayer(source.layer)}
        if(feathered)canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),Paint().apply {
            shader=maskShader.shader(mask,width.toFloat(),height.toFloat(),previous=previousMask,blend=maskBlend,edge=edge);blendMode=BlendMode.DST_OUT
        })
        if(effect.hardOcclusion.isNotEmpty()) {
            val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color=Color.BLACK
                blendMode=BlendMode.DST_OUT
                style=Paint.Style.FILL_AND_STROKE
                strokeWidth=minOf(width,height)*.022f
                strokeJoin=Paint.Join.ROUND
            }
            for(polygon in effect.hardOcclusion) {
                val path=Path()
                polygon.forEachIndexed {index,point ->
                    if(index==0)path.moveTo(point.x*width,point.y*height)
                    else path.lineTo(point.x*width,point.y*height)
                }
                path.close()
                canvas.drawPath(path,paint)
            }
        }
        canvas.restoreToCount(checkpoint)
        node.endRecording()
        return node
    }
    private fun drain() {
        val frame=synchronized(lock){val next=latest;latest=null;next}
        if(frame!=null && !closed && isLive(frame.source.target) && !frame.source.layer.isReleased) {
            if(frame.queuedAt!=0L)ModelRenderTrace.counter("ss.host.queue_us",(java.lang.System.nanoTime()-frame.queuedAt)/1_000)
            // A skipped frame must not count as applied, or the effect is lost until it changes again.
            try {
                val output=frame.source.target
                render(frame.source,frame.effect) {
                    if(closed || output.closed)return@render
                    // A superseded or retired target's late callback can never promote or release a newer one.
                    if(!isLive(output))return@render
                    val bodyFrame=frame.source.bodyFrame
                    if(bodyFrame!=null && !bodyFrame.window.acceptsHostFrame(bodyFrame,output.width,output.height))return@render
                    promote(output)
                    if(bodyFrame!=null)bodyFrame.window.hostFrameReady(bodyFrame) else frame.source.onCommit()
                }
                appliedEffect=frame.effect
            }
            catch(error: Exception) {
                // Failed output must remain dirty for the next actual effect/content request.
                appliedEffect=null
                val now=java.lang.System.nanoTime()
                if(now-lastFailure>2_000_000_000L) {
                    lastFailure=now
                    com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                        com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                        "host_ui_raster",result="failed",fields=mapOf("reason" to error.javaClass.simpleName))
                }
            }
        }
        synchronized(lock) {
            if(latest==null){queued=false;return}
        }
        handler.post(::drain)
    }
    override fun close() {
        if(closed)return
        closed=true
        scene.uiInput.retire(this)
        hitLease?.close();hitLease=null
        componentLease?.close();componentLease=null
        hoverPosition=null;gazePosition=null;source=null;appliedEffect=null;effects={ModelHostEffect(null,null,1f,1f)}
        synchronized(lock){latest=null}
        drawLease?.close();drawLease=null
        drawable.removeFromParent();drawable.destroy();parent=null;inputView=null;maskShader.clear()
        releaseTargets()
    }
}

@Composable
internal fun rememberModelHostRaster(scene: ImmersiveScene,key: Any,owner: WindowId?,inputEnabled: Boolean=true): ModelHostRaster {
    val raster=remember(scene,key,inputEnabled) {
        // ShellComponents and syncPose sample live exposure and ownership every frame. Their
        // initial registration must not subscribe this composition to the entire scene and panel map.
        Snapshot.withoutReadObservation {ModelHostRaster(scene,key,owner,inputEnabled)}
    }
    val view=androidx.compose.ui.platform.LocalView.current
    DisposableEffect(raster,view) {raster.inputView=view;onDispose {
        if(raster.inputView===view){scene.uiInput.retire(raster);raster.inputView=null}
    }}
    DisposableEffect(scene,raster) {val lease=scene.registerHostRaster(raster);onDispose {lease.close();raster.close()}}
    return raster
}
