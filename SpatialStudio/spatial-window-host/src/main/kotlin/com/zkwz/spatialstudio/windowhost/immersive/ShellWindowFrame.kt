package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/**
 * Window controls: the bottom title/handle moves the window through [ModelSpatialDrag], and the
 * four corner glyphs resize it. The empty perimeter owns no input entities or discovery band.
 */
internal enum class ModelControl(val resizeX: Int = 0, val resizeY: Int = 0) {
    CONTENT,
    DRAG,
    RESIZE_TOP_LEFT(-1, 1),
    RESIZE_TOP_RIGHT(1, 1),
    RESIZE_LEFT(-1, -1),
    RESIZE_RIGHT(1, -1);

    val isMove get() = this==DRAG
    val isResize get() = resizeX!=0 || resizeY!=0
}

/** Visual affordance states. Only the frame presents them; hit colliders never depend on them. */
internal enum class ShellOverlayState { HIDDEN, AVAILABLE, TARGETED, GRABBED, RELEASING }

/** Axis-aligned window-local rectangle in metres. */
internal data class ShellFrameRect(val left: Float,val bottom: Float,val right: Float,val top: Float) {
    init { require(right>left && top>bottom) }
    val width get()=right-left
    val height get()=top-bottom
    val centerX get()=(left+right)/2f
    val centerY get()=(bottom+top)/2f
    fun contains(x: Float,y: Float)=x>=left && x<=right && y>=bottom && y<=top
    fun overlaps(other: ShellFrameRect)=left<other.right && other.left<right && bottom<other.top && other.bottom<top
    fun distanceSquared(x: Float,y: Float,z: Float=0f): Float {
        val dx=max(0f,max(left-x,x-right))
        val dy=max(0f,max(bottom-y,y-top))
        return dx*dx+dy*dy+z*z
    }
    /** True when no part of this rectangle covers the content body. */
    fun outsideBody(widthM: Float,heightM: Float)=right<=-widthM/2f || left>=widthM/2f || top<=-heightM/2f || bottom>=heightM/2f
}

/** Placement of one corner glyph; the contour is rotated 180 degrees for the top corners. */
internal data class ShellCornerVisual(val centerX: Float,val centerY: Float,val contourSide: Int,val rotationDeg: Float)

internal data class ShellFrameMetrics(
    val widthM: Float,
    val heightM: Float,
    val handle: ShellFrameRect,
    val handleVisual: ShellFrameRect,
    val corners: Map<ModelControl,ShellFrameRect>,
    val cornerVisuals: Map<ModelControl,ShellCornerVisual>,
)

/**
 * Pure frame math. Content, rounded corner quads and the lower toolbar have disjoint
 * footprints. Visual outsets and real discovery hits share the same window-local reference.
 */
internal object ShellFrameLayout {
    /** Slim visible pill; the grab rect below is deliberately larger than the drawn capsule. */
    const val HANDLE_VISUAL_WIDTH=.084f
    const val HANDLE_VISUAL_HEIGHT=.004f
    const val HANDLE_HIT_WIDTH=.104f
    const val HANDLE_HIT_HEIGHT=.044f

    /** Project the pointer once in the fixed frame, independently of any animated control. */
    inline fun projectControls(origin: Vector3, point: Vector3, chromeDepth: Float,
        sample: (Vector3, Float, Vector3) -> ModelControlHover.Sample?): ModelControlHover.Sample? {
        val ray=point-origin
        if(!ray.x.isFinite() || !ray.y.isFinite() || !ray.z.isFinite() || abs(ray.z)<.00001f)return null
        val t=-origin.z/ray.z
        if(!t.isFinite() || t<=0f)return null
        val local=origin+ray*t
        val distance=(local-origin).let {sqrt(it.x*it.x+it.y*it.y+it.z*it.z)}
        if(!distance.isFinite() || distance<.00001f)return null
        val chromePoint=if(chromeDepth!=0f)origin+ray*((chromeDepth-origin.z)/ray.z)else local
        return sample(local,distance,chromePoint)
    }

    fun openChrome(owner: Any, point: Vector3, bounds: ShellFrameRect, drag: ShellFrameRect?): ModelControlHover.Sample? {
        if (!bounds.contains(point.x,point.y)) return null
        val control=if(drag?.contains(point.x,point.y)==true)ModelControl.DRAG else null
        return ModelControlHover.Sample(owner,0f,true,listOf(ModelControlHover.Candidate(owner,control,0f)),nearClickedBody=true)
    }

    fun titleCandidate(owner: Any, point: Vector3, distance: Float, rect: ShellFrameRect, pointer: Boolean,
        control: ModelControl?): ModelControlHover.Candidate? {
        val margin=if(pointer) POINTER_MARGIN_M else SPATIAL_TITLE_DISCOVERY_M
        if(point.x<rect.left-margin || point.x>rect.right+margin || point.y<rect.bottom-margin || point.y>rect.top+margin)return null
        val dx=point.x-rect.centerX;val dy=point.y-rect.centerY
        return ModelControlHover.Candidate(owner,control,(dx*dx+dy*dy)/(distance*distance))
    }
    /** The lower toolbar must also clear the outer corner hits on very narrow windows. */
    const val HANDLE_GAP=ModelWindowChrome.GAP_M
    const val POINTER_MARGIN_M=.004f
    const val CORNER_HIT_SIZE=.080f
    const val FRAME_OUTSET=.050f
    const val CORNER_VERTEX_OFFSET=.010f
    const val CONTROL_REVEAL_RADIUS_M=.095f
    const val SPATIAL_TITLE_DISCOVERY_M=.025f
    private const val POINTER_CORNER_APPROACH_RADIUS_M=.24f
    const val CLICKED_CORNER_ALPHA=.35f
    const val CORNER_FULL_REVEAL_M=.060f
    const val CORNER_ORDER=3L // Open chrome owns overlaps with exposed corners.

    val cornerControls=listOf(ModelControl.RESIZE_TOP_LEFT,ModelControl.RESIZE_TOP_RIGHT,
        ModelControl.RESIZE_LEFT,ModelControl.RESIZE_RIGHT)

    /** The same proximity range drives mouse and gaze discovery, outside the unchanged hit rect. */
    fun isCornerDiscovered(distanceSquared: Float): Boolean =
        distanceSquared < CONTROL_REVEAL_RADIUS_M * CONTROL_REVEAL_RADIUS_M

    /** Keep approach ownership outside the discovery and physical hit ranges. */
    fun isNearPointerCorner(distanceSquared: Float): Boolean =
        distanceSquared<=POINTER_CORNER_APPROACH_RADIUS_M*POINTER_CORNER_APPROACH_RADIUS_M

    fun metrics(widthM: Float,heightM: Float,fixed: Boolean): ShellFrameMetrics {
        require(widthM>0f && heightM>0f)
        val hw=widthM/2f;val hh=heightM/2f
        val corners=mutableMapOf<ModelControl,ShellFrameRect>()
        val visuals=mutableMapOf<ModelControl,ShellCornerVisual>()
        if(!fixed) for(control in cornerControls) {
            val sx=control.resizeX;val sy=control.resizeY;val half=CORNER_HIT_SIZE/2f
            val cx=sx*(hw+FRAME_OUTSET);val cy=sy*(hh+FRAME_OUTSET)
            corners[control]=ShellFrameRect(cx-half,cy-half,cx+half,cy+half)
            val contourSide=if(sy>0) -sx else sx
            visuals[control]=ShellCornerVisual(
                sx*(hw+FRAME_OUTSET-CORNER_VERTEX_OFFSET),
                sy*(hh+FRAME_OUTSET-CORNER_VERTEX_OFFSET),
                contourSide,if(sy>0) 180f else 0f)
        }
        val handle=handleRect(-hh,HANDLE_GAP)
        val handleVisual=ShellFrameRect(
            handle.centerX-HANDLE_VISUAL_WIDTH/2f,handle.centerY-HANDLE_VISUAL_HEIGHT/2f,
            handle.centerX+HANDLE_VISUAL_WIDTH/2f,handle.centerY+HANDLE_VISUAL_HEIGHT/2f)
        return ShellFrameMetrics(widthM,heightM,handle,handleVisual,corners,visuals)
    }
    /** Corner discovery starts gently and reaches full strength closer to its hit. */
    fun cornerHandoff(distanceM: Float): Float {
        val t=((CONTROL_REVEAL_RADIUS_M-distanceM)/(CONTROL_REVEAL_RADIUS_M-CORNER_FULL_REVEAL_M)).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    /** Nearest corner in the same discovery volume used to light its glyph, not just its hit rect. */
    fun cornerAt(metrics: ShellFrameMetrics,x: Float,y: Float,z: Float=0f,radiusM: Float=0f): ModelControl? {
        var selected: ModelControl?=null
        var nearest=radiusM*radiusM
        for(i in cornerControls.indices) {
            val control=cornerControls[i]
            val distance=metrics.corners[control]?.distanceSquared(x,y,z)?:continue
            if(distance<=nearest && (selected==null || distance<nearest)) {
                selected=control;nearest=distance
            }
        }
        return selected
    }

    /** Broad-phase hand distance to the actual outboard controls, without allocating metrics per sample. */
    fun proximityDistanceSquared(widthM: Float,heightM: Float,x: Float,y: Float,z: Float): Float {
        val hw=widthM/2f;val hh=heightM/2f
        val ax=abs(x);val ay=abs(y)
        fun outside(value: Float,low: Float,high: Float)=max(0f,max(low-value,value-high))
        val half=CORNER_HIT_SIZE/2f
        val cx=outside(ax,hw+FRAME_OUTSET-half,hw+FRAME_OUTSET+half)
        val cy=outside(ay,hh+FRAME_OUTSET-half,hh+FRAME_OUTSET+half)
        val tx=max(0f,ax-ModelWindowChrome.WIDTH_M/2f)
        val ty=outside(y,-hh-HANDLE_GAP-ModelWindowChrome.HEIGHT_M/2f,
            -hh-HANDLE_GAP+ModelWindowChrome.HEIGHT_M/2f)
        return min(cx*cx+cy*cy,tx*tx+ty*ty)+z*z
    }

    private fun handleRect(bottom: Float,gap: Float)=ShellFrameRect(
        -HANDLE_HIT_WIDTH/2f,bottom-gap-HANDLE_HIT_HEIGHT/2f,
        HANDLE_HIT_WIDTH/2f,bottom-gap+HANDLE_HIT_HEIGHT/2f)

    /**
     * Native drag plane of the real TITLE leaf; the outer action buttons never feed the drag owner.
     * All business windows share the same bottom title span and collapsed handle.
     */
    fun titleRect(heightM: Float): ShellFrameRect {
        val halfWidth=ModelWindowChrome.TITLE_WIDTH_M/2f
        val centerY=-heightM/2f-ModelWindowChrome.GAP_M
        return ShellFrameRect(-halfWidth,centerY-ModelWindowChrome.HEIGHT_M/2f,
            halfWidth,centerY+ModelWindowChrome.HEIGHT_M/2f)
    }

    /** Full opened toolbar footprint; action zones keep hover but never become drag targets. */
    fun chromeRect(heightM: Float): ShellFrameRect {
        val title=titleRect(heightM)
        val half=ModelWindowChrome.WIDTH_M/2f
        return ShellFrameRect(-half,title.bottom,half,title.top)
    }

    /** Mouse travel from the body's small margin to the visible bar or the collapsed handle. */
    fun pointerTitleGap(widthM: Float,heightM: Float,expanded: Boolean): ShellFrameRect {
        val bodyBottom=-heightM/2f
        val target=if(expanded) chromeRect(heightM) else handleRect(bodyBottom,HANDLE_GAP)
        val half=min(widthM,target.width)/2f
        // Overlap both ends so the thin planes still join when viewed at an angle.
        return ShellFrameRect(-half,target.centerY,half,bodyBottom+POINTER_MARGIN_M)
    }

    /** Root-local shift that keeps the corner opposite to [control] fixed during a resize. */
    fun anchorShift(control: ModelControl,startWidthM: Float,startHeightM: Float,widthM: Float,heightM: Float): Vector3 {
        if(!control.isResize)return Vector3.ZERO
        return Vector3(control.resizeX*(widthM-startWidthM)/2f,control.resizeY*(heightM-startHeightM)/2f,0f)
    }

    /** Frozen content keeps the opposite edge anchored while the outer geometry previews. */
    fun contentOffset(control: ModelControl,contentWidthM: Float,contentHeightM: Float,widthM: Float,heightM: Float): Vector3 {
        if(!control.isResize)return Vector3.ZERO
        return Vector3(control.resizeX*(contentWidthM-widthM)/2f,control.resizeY*(contentHeightM-heightM)/2f,0f)
    }
}

/**
 * Owns every frame affordance of one window: hit entities, GPU glyphs, occlusion participants,
 * hover targeting, sorters and the transparent Surface-free presentation. Content surfaces and
 * resize tickets stay in [ModelWindow].
 */
internal class ShellWindowFrame(private val window: ModelWindow,private val panel: ModelPanelResize? = null) : AutoCloseable {
    private val scene get()=window.scene
    private val executor get()=scene.occlusion.controlExecutor
    private val root get()=panel?.root?:window.root
    private val geometry get()=panel?.geometry?:window.presentedGeometry
    private val fixed get()=panel==null && window.sizing.isFullyFixed
    private val chromeVisible get()=panel==null && window.chromeVisible
    private val canResize get()=panel?.canResize?:window.canResize
    private val identity get()=panel?.entry?.key?:window.id.raw
    private fun hit(control: ModelControl)=ModelHit(window,control,panel)


    private class Part(val control: ModelControl,val hit: Entity,val visual: Entity,
        val occlusion: ModelOcclusionVisual,val contours: List<List<Pair<Float,Float>>>,val order: Long,
        val baseAlpha: Float,val corner: Boolean,val visualWidth: Float,val visualHeight: Float,val focusGain: Float,
        val appearance: ModelControlAppearance) {
        var gpu: ModelControlVisual?=null
        val visualGeometry=ModelGeometry(64,64,1,visualWidth,visualHeight)
        var cornerVisible=false
        var cornerFull=false
        var hitGeometry=ModelGeometry(64,64,1,visualWidth,visualHeight)
        var alpha=baseAlpha
        var focus=1f
        var state=if(baseAlpha>0f) ShellOverlayState.AVAILABLE else ShellOverlayState.HIDDEN
        var baseScaleX=1f
        var baseScaleY=1f
        var appliedOpacity=-1f
        var appliedFocusX=-1f
        var appliedFocusY=-1f
        var occlusionOn=baseAlpha>0f
        var exposure=ShellComponentExposure.NONE
        val acceptsHit get()=exposure==ShellComponentExposure.INTERACTIVE || exposure==ShellComponentExposure.DISCOVERY
        var hitLease: AutoCloseable?=null
        var occlusionLease: AutoCloseable?=null
        var drawLease: AutoCloseable?=null
    }

    private val parts=mutableListOf<Part>()
    private val componentLeases=mutableListOf<ShellComponentLease>()
    private val chromeMounted=androidx.compose.runtime.mutableStateOf(false)
    val chromeParts get()=if(chromeMounted.value)ModelChromePart.entries else emptyList()
    private var chromeExpanded=false
    private var chromeBounds: ShellFrameRect?=null
    private var dragRect: ShellFrameRect?=null
    private var metrics: ShellFrameMetrics?=null
    private var hoveredControl: ModelControl?=null
    private var inputSource: WorkspaceInputSource?=null
    private var cornerOwner: ModelControl?=null
    private var cornerMix=0f
    private var proximity: Vector3?=null
    private var heldPoint: Vector3?=null
    private var heldControl: ModelControl?=null
    private var controlTime=0L
    private var started=false
    private var closed=false
    var overlayEnabled=true
        private set
    val resizeControlsVisible get()=if(fixed)0 else parts.count {it.corner && it.exposure!=ShellComponentExposure.NONE}
    val dragHandlePrepared get()=part(ModelControl.DRAG)?.gpu?.prepared==true
    val activeHitLeases get()=parts.count {it.acceptsHit && it.hitLease!=null}
    val activeOcclusionLeases get()=parts.count {it.occlusionLease!=null}
    val activeDrawLeases get()=parts.count {it.drawLease!=null}
    val activeGpuLeaves get()=parts.count {it.gpu!=null}
    val dragHandleEntity get()=checkNotNull(part(ModelControl.DRAG)).hit
    val dragHandleCenter get()=dragRect?.let {Vector3(it.centerX,it.centerY,0f)}?:Vector3.ZERO
    fun dragHandleSpan(pose: ShellPose): Pair<Vector3, Vector3>? = dragRect?.let { rect ->
        val z = if (chromeExpanded) ModelWindowChrome.PLANE_Z_M else ModelControlDimensions.VISUAL_PLANE_Z_M
        fun edge(x: Float) = pose.compose(ShellPose(Vector3(x, rect.centerY, z))).position
        edge(rect.left) to edge(rect.right)
    }
    fun exposure(control: ModelControl)=part(control)?.exposure?:ShellComponentExposure.NONE

    init {
        if(panel==null && window.hasWindowFrame)add(ModelControl.DRAG,ShellFrameLayout.HANDLE_VISUAL_WIDTH,ShellFrameLayout.HANDLE_VISUAL_WIDTH,
            ModelWindowChrome.HANDLE_ALPHA,false,1,
            WindowDragHandleVisual.contours,1.08f)
        for(control in ShellFrameLayout.cornerControls.filter {window.hasWindowFrame && (panel==null || it.resizeX>0)}) {
            val side=if(control.resizeX<0) -1 else 1
            val top=control.resizeY>0
            add(control,ModelControlDimensions.CORNER_SIZE_M,ModelControlDimensions.CORNER_SIZE_M,0f,true,ShellFrameLayout.CORNER_ORDER,
                ModelContours.corner(if(top) -side else side),1f)
        }
    }

    private fun add(control: ModelControl,visualWidth: Float,visualHeight: Float,baseAlpha: Float,corner: Boolean,
        order: Long,contours: List<List<Pair<Float,Float>>>,focusGain: Float) {
        val hit=Entity();root.addChild(hit)
        val visual=Entity().also {root.addChild(it)}
        hit.components.set(InteractableComponent())
        scene.targets[hit]=hit(control)
        val initialAlpha=baseAlpha*if(panel==null)scene.onboarding.frameControlAlpha(window.id,control) else 1f
        visual.components.set(OpacityControllerComponent(initialAlpha))
        val appearance=when(control) {
            ModelControl.DRAG ->ModelControlAppearance.HANDLE
            else ->ModelControlAppearance.GLOW_CORNER
        }
        // A hidden affordance keeps its real hit leaf but must not submit an invisible GPU leaf.
        visual.enabled=initialAlpha>0f
        parts+=Part(control,hit,visual,ModelOcclusionVisual(),contours,order,baseAlpha,corner,
            visualWidth,visualHeight,focusGain,appearance).also {it.alpha=initialAlpha;it.occlusionOn=initialAlpha>0f}
    }

    private fun part(control: ModelControl)=parts.firstOrNull {it.control==control}
    private fun order(p: Part)=if(p.control==ModelControl.DRAG && chromeVisible)ModelWindowChrome.TITLE_ORDER else p.order
    private fun pointerCorner(p: Part)=p.corner && !window.hitMaskFor(p.control).empty &&
        scene.foregroundPointerResize(panel?.entry?.key?:window.id,p.control,scene.confirmedControl(window.id,panel))

    private fun foregroundResize(p: Part)=pointerCorner(p) &&
        (p.cornerFull || scene.confirmedControl(window.id,panel)==p.control)

    fun start() {
        if(started || closed)return
        started=true
        refreshEnabled()
        for(p in parts) {
            val kind=if(p.control==ModelControl.DRAG)ShellComponentKind.WINDOW_HANDLE else ShellComponentKind.MEMBER_RESIZE
            componentLeases+=scene.components.register(ShellComponentSpec(
                "frame-component-${p.control.name}-${identity}",window.poseTarget,
                kind,
                {panel?.componentContext(p.control)?:scene.shell.componentContext(window,p.control)}) {exposure ->setExposure(p,exposure)})
        }
        layout()
        parts.forEach {if(it.occlusionOn) present(it)}
    }
    private fun setExposure(p: Part,exposure: ShellComponentExposure) {
        if(p.exposure==exposure && p.hitLease!=null)return
        val hadInput=p.acceptsHit && p.hitLease!=null
        p.exposure=exposure
        if(p.control==ModelControl.DRAG && exposure==ShellComponentExposure.NONE)chromeMounted.value=false
        if(!p.acceptsHit) {
            // Retire input immediately, not the member's geometry pool. NONE ends ownership.
            if(hadInput)scene.releaseFramePart(window,p.control,panel)
            if(exposure==ShellComponentExposure.NONE) {p.hitLease?.close();p.hitLease=null}
            if(hoveredControl==p.control){hoveredControl=null;proximity=null}
        } else if(p.hitLease==null) {
            scene.targets[p.hit]=hit(p.control)
            p.hitLease=scene.hitPlanes.register("frame-hit-${p.control.name}-${identity}",window.id,p.hit,
                {p.hitGeometry},{
                    p.acceptsHit && movable(p.hit) &&
                        scene.onboarding.permitsControl(window,p.control) &&
                        (!p.corner || scene.allowsWindowResize(window.id,p.control,panel))
                },{order(p)},
                hitMask={window.hitMaskFor(p.control)},foregroundResize={pointerCorner(p)},
                cornerCoverage=if(p.corner) {visible,full -> p.cornerVisible=visible;p.cornerFull=full} else null)
        }
        if(exposure==ShellComponentExposure.NONE) {
            scene.targets.remove(p.hit)
            p.visual.enabled=false;p.occlusionOn=false;p.alpha=0f
            p.appliedOpacity=-1f;p.appliedFocusX=-1f;p.appliedFocusY=-1f
            p.occlusionLease?.close();p.occlusionLease=null
            p.drawLease?.close();p.drawLease=null
            // Remove the ECS consumer before its private Surface/material retires on the control queue.
            p.gpu?.let {visual ->
                p.visual.components.remove(VideoComponent::class.java)
                visual.close();p.gpu=null
            }
        } else {
            val visual=p.visual
            if(p.occlusionLease==null)p.occlusionLease=scene.occlusion.register("frame-occ-${p.control.name}-${identity}",window.id,window.id,
                visual,{p.visualGeometry},{!closed && p.occlusionOn && movable()},p.occlusion,caster=false,receiver=true,contours=p.contours)
            if(p.drawLease==null)p.drawLease=scene.drawLayers.register(visual,window.id,
                {if(visual.enabledInHierarchy)p.visualGeometry else null},foregroundResize={foregroundResize(p)},ownsVideoMaterial=true) {order(p)}
        }
        // Exposure is dispatched per part. It does not change the geometry of its siblings.
        refreshEnabled(p,fixed)
    }

    // A hit leaf is a child of root; its hierarchy check already includes the frame.
    private fun movable(entity: Entity=root)=!closed && window.placed && !window.minimized &&
        entity.enabledInHierarchy && (panel?.visible?:true)

    private fun refreshEnabled() {
        val fixed=this.fixed
        for(part in parts)refreshEnabled(part,fixed)
    }

    private fun refreshEnabled(part: Part,fixed: Boolean) {
        // The drag entity also parents the visible title. Its lease alone controls input.
        val enabled=if(part.control==ModelControl.DRAG)part.exposure!=ShellComponentExposure.NONE
            else !fixed && part.acceptsHit
        if(part.hit.selfEnabled!=enabled)part.hit.enabled=enabled
    }

    /** Positions are recomputed when the body geometry, the fixed policy, managed role or chrome changes. */
    fun layout() {
        if(closed || parts.isEmpty())return
        val widthM=geometry.widthM
        val heightM=geometry.heightM
        val fixed=this.fixed
        val expanded=chromeVisible
        // Cheap identity check first: an unchanged frame must not allocate maps just to compare them.
        val old=metrics
        if(old!=null && old.widthM==widthM && old.heightM==heightM && old.corners.isEmpty()==fixed &&
            chromeExpanded==expanded)return
        val full=ShellFrameLayout.metrics(widthM,heightM,fixed)
        val next=if(panel==null)full else full.copy(
            corners=full.corners.filterKeys {it.resizeX>0},cornerVisuals=full.cornerVisuals.filterKeys {it.resizeX>0})
        metrics=next;chromeExpanded=expanded
        chromeBounds=if(expanded)ShellFrameLayout.chromeRect(heightM)else null
        refreshEnabled()
        val handle=if(chromeExpanded) ShellFrameLayout.titleRect(heightM) else next.handle
        dragRect=handle
        place(handle,part(ModelControl.DRAG),visualRect=next.handleVisual)
        for((control,rect) in next.corners) place(rect,part(control),next.cornerVisuals[control])
    }

    private fun place(rect: ShellFrameRect,part: Part?,corner: ShellCornerVisual?=null,visualRect: ShellFrameRect?=null) {
        val target=part?:return
        val drawn=visualRect?:rect
        target.hitGeometry=ModelGeometry(64,64,1,rect.width,rect.height)
        target.baseScaleX=drawn.width/target.visualWidth
        target.baseScaleY=drawn.height/target.visualHeight
        val depth=if(target.control==ModelControl.DRAG && chromeExpanded)ModelWindowChrome.PLANE_Z_M else 0f
        target.hit.components.get<TransformComponent>()!!.position=Vector3(rect.centerX,rect.centerY,depth)
        val visual=target.visual.components.get<TransformComponent>()?:return
        visual.position=Vector3(corner?.centerX?:drawn.centerX,corner?.centerY?:drawn.centerY,ModelControlDimensions.VISUAL_PLANE_Z_M)
        visual.eulerAngles=EulerAngles(0f,0f,corner?.rotationDeg?:0f)
        visual.scaleVector=Vector3(target.baseScaleX,target.baseScaleY,1f)
        target.appliedFocusX=target.baseScaleX
        target.appliedFocusY=target.baseScaleY
    }
    /** Project the same Stage ray onto the window or the attachment's own frame plane. */
    fun controlSample(point: Vector3,source: Vector3): ModelControlHover.Sample? {
        if(parts.isEmpty() || !movable())return null
        return ShellFrameLayout.projectControls(root.convertPositionFrom(source,null), root.convertPositionFrom(point,scene.owner),
            if(chromeVisible) ModelWindowChrome.PLANE_Z_M else 0f, ::sample)
    }

    private fun sample(local: Vector3,distance: Float,chromePoint: Vector3): ModelControlHover.Sample? {
        val m=metrics?:return null
        val owner=panel?.entry?.key?:window.id
        if(chromeVisible && scene.onboarding.permitsControl(window,ModelControl.DRAG) && scene.windowSnap.titleAllowed(window.id)) {
            chromeBounds?.let {ShellFrameLayout.openChrome(owner,chromePoint,it,dragRect)}?.let {return it}
        }
        val candidates=ArrayList<ModelControlHover.Candidate>()
        var nearResize=false
        val pointer=scene.host.workspace.inputSource==WorkspaceInputSource.POINTER
        fun add(control: ModelControl,rect: ShellFrameRect,point: Vector3=local) {
            if(exposure(control)==ShellComponentExposure.NONE || !scene.onboarding.permitsControl(window,control))return
            if(!control.isResize) {
                ShellFrameLayout.titleCandidate(owner,point,distance,rect,pointer,control)?.let(candidates::add)
                return
            }
            if(!canResize)return
            val distanceSquared=rect.distanceSquared(point.x,point.y)
            if(pointer && ShellFrameLayout.isNearPointerCorner(distanceSquared))nearResize=true
            if(ShellFrameLayout.isCornerDiscovered(distanceSquared)) {
                val dx=point.x-rect.centerX;val dy=point.y-rect.centerY
                candidates+=ModelControlHover.Candidate(owner,control,(dx*dx+dy*dy)/(distance*distance))
            }
        }
        // Only the real drag plane reacts; the whole bar is not a drag target just because chrome is up.
        val handle=dragRect?:m.handle
        add(ModelControl.DRAG,handle,chromePoint)
        for((control,rect)in m.corners)add(control,rect)
        val dx=(abs(local.x)-m.widthM/2f).coerceAtLeast(0f);val dy=(abs(local.y)-m.heightM/2f).coerceAtLeast(0f)
        val bodyDistanceSquared=dx*dx+dy*dy
        return ModelControlHover.Sample(owner,bodyDistanceSquared/(distance*distance),max(dx,dy)<=.18f,candidates,nearResize,
            nearClickedBody=pointer && ShellFrameLayout.isNearPointerCorner(bodyDistanceSquared))
    }

    /** Actual unobstructed gaze hit or fresh public hand pose, in this window's local plane. */
    fun targeted(control: ModelControl?,point: Vector3?) {
        hoveredControl=control?.takeIf {it!=ModelControl.CONTENT && part(it)!=null}
        proximity=point
    }

    private fun reveal(p: Part,grabbed: Boolean): Float {
        val point=(if(grabbed) heldPoint else proximity) ?: return if(grabbed)1f else 0f
        val m=metrics?:return 0f
        val rect=if(p.control==ModelControl.DRAG)dragRect?:m.handle else m.corners[p.control]?:return 0f
        val distance=sqrt(rect.distanceSquared(point.x,point.y,point.z))
        val amount=(1f-distance/ShellFrameLayout.CONTROL_REVEAL_RADIUS_M).coerceIn(0f,1f)
        return if(grabbed)1f else amount*amount*(3f-2f*amount)
    }

    fun setOverlayEnabled(value: Boolean) {overlayEnabled=value}

    /** Runs on the presentation frame, before any content or ticket early-out in the caller. */
    fun tick(now: Long,dragging: Boolean,active: ModelControl?) {
        if(closed)return
        val source=scene.host.workspace.inputSource
        if(inputSource!=source) {inputSource=source;cornerOwner=null;cornerMix=0f}
        val confirmed=scene.confirmedControl(window.id,panel)?:active?.takeIf {dragging}
        val chromeOwnsPoint=chromeVisible && (hoveredControl==ModelControl.DRAG || scene.uiInput.hoversChrome(window.id) ||
            proximity?.let {point ->chromeBounds?.contains(point.x,point.y)}==true)
        if(heldControl!=confirmed) {heldControl=confirmed;heldPoint=proximity.takeIf {confirmed!=null}}
        val dt=if(controlTime==0L)0f else ((now-controlTime).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
        controlTime=now
        val movable=movable()
        // A restored member can already have an interactive handle lease while its
        // root is disabled for desktop preparation. Start the producer in a live
        // hierarchy, then keep it through fades until the handle actually retires.
        if(panel==null && !chromeMounted.value && window.hasExpandableChrome && movable && !window.waitingForDesktopReveal &&
            exposure(ModelControl.DRAG)!=ShellComponentExposure.NONE)chromeMounted.value=true
        val resizable=movable && (canResize || dragging && active?.isResize==true)
        val mouseDiscovery=source==WorkspaceInputSource.POINTER && scene.pointerResizeDiscovery
        val frameOwner=panel?.entry?.key?:window.id
        val mouseCorner=if(mouseDiscovery)scene.pointerResizeControl(frameOwner)else null
        // The same chosen corner supplies mouse visuals and the actual hit surface.
        val onlyCorner=when {
            !resizable || chromeOwnsPoint && confirmed==null -> null
            mouseDiscovery -> mouseCorner
            else -> hoveredControl?.takeIf {it.isResize}?:proximity?.let {point ->
                metrics?.let {ShellFrameLayout.cornerAt(it,point.x,point.y,point.z,ShellFrameLayout.CONTROL_REVEAL_RADIUS_M)}
            }
        }
        val cornerGoal=if(onlyCorner==null)0f else if(hoveredControl==onlyCorner || mouseCorner==onlyCorner)1f else {
            val point=proximity
            val corner=metrics?.corners?.get(onlyCorner)
            if(point!=null && corner!=null)ShellFrameLayout.cornerHandoff(sqrt(corner.distanceSquared(point.x,point.y,point.z)))else 1f
        }
        if(onlyCorner!=null && cornerOwner!=onlyCorner) {cornerOwner=onlyCorner;cornerMix=0f}
        cornerMix=approach(cornerMix,cornerGoal,dt,.055f,.001f)
        if(onlyCorner==null && cornerMix==0f)cornerOwner=null
        var masksDirty=false
        for(p in parts) {
            val grabbed=(dragging && active==p.control) || confirmed==p.control
            val discoverySuppressed=confirmed==null && p.control!=ModelControl.DRAG &&
                cornerOwner!=null && p.control!=cornerOwner && !grabbed
            // A discovered corner does not suppress the resting bottom handle.
            val suppressed=if(confirmed!=null)p.control!=confirmed else
                (chromeOwnsPoint && p.control!=ModelControl.DRAG || discoverySuppressed ||
                    mouseDiscovery && p.corner && p.control!=mouseCorner)
            // Free and managed members have the same zero-rest-alpha corner affordance.
            val covered=mouseDiscovery && p.corner && !grabbed && !p.cornerVisible
            val enabled=!covered && p.exposure!=ShellComponentExposure.NONE && overlayEnabled && !suppressed && if(p.corner) resizable else movable
            val strength=if(suppressed)0f
                else if(p.corner && p.control==cornerOwner && !grabbed)cornerMix else reveal(p,grabbed)
            val hovered=hoveredControl==p.control || strength>0f
            val state=when {
                !enabled -> ShellOverlayState.HIDDEN
                grabbed -> ShellOverlayState.GRABBED
                hovered -> ShellOverlayState.TARGETED
                p.state==ShellOverlayState.GRABBED || p.state==ShellOverlayState.TARGETED -> ShellOverlayState.RELEASING
                p.state==ShellOverlayState.RELEASING ->
                    if(p.alpha>p.baseAlpha+.004f) ShellOverlayState.RELEASING else baseline(p)
                else -> baseline(p)
            }
            p.state=state
            val targetAlpha=(when(state) {
                ShellOverlayState.HIDDEN -> 0f
                ShellOverlayState.AVAILABLE -> p.baseAlpha
                // Proximity may brighten the handle without dimming its resting fill.
                ShellOverlayState.TARGETED ->max(p.baseAlpha,strength)
                ShellOverlayState.GRABBED ->1f
                ShellOverlayState.RELEASING -> p.baseAlpha
            })*when {
                p.control!=ModelControl.DRAG -> 1f
                window.titleDragReady -> 1f-window.chromeProgress
                else -> 1f
            }
            val focused=state==ShellOverlayState.TARGETED || state==ShellOverlayState.GRABBED
            val tau=if(focused).055f else if(state==ShellOverlayState.RELEASING).11f else .09f
            val lessonAlpha=if(panel==null)scene.onboarding.frameControlAlpha(window.id,p.control) else 1f
            val lessonHighlight=if(panel==null && p.corner && p.exposure!=ShellComponentExposure.NONE && overlayEnabled && resizable && confirmed==null)
                scene.onboarding.cornerLessonStrength(window.id,p.control) else 0f
            p.alpha=max(if(suppressed)0f else targetAlpha,lessonHighlight)*lessonAlpha
            p.focus=approach(p.focus,if(focused) p.focusGain else 1f,dt,tau,.002f)
            val on=p.alpha>.0001f
            if(on!=p.occlusionOn) {
                p.occlusionOn=on
                // Only the pure visual leaf stops; the hit leaf stays registered for discovery.
                p.visual.enabled=on
                masksDirty=true
            }
            if(on)present(p)
        }
        if(masksDirty)scene.occlusion.invalidate()
    }

    private fun baseline(p: Part)=if(p.baseAlpha>0f) ShellOverlayState.AVAILABLE else ShellOverlayState.HIDDEN
    private fun approach(value: Float,target: Float,dt: Float,tau: Float,snap: Float): Float {
        if(value==target)return target
        val next=value+(target-value)*(1f-exp(-dt/tau))
        return if(abs(target-next)<snap) target else next
    }

    private fun present(p: Part) {
        val visual=p.visual
        val gpu=p.gpu?:makeVisual(p).also {
            p.gpu=it;scene.drawLayers.refresh(visual)
        }
        val foreground=foregroundResize(p)
        val grabbed=p.state==ShellOverlayState.GRABBED
        if(foreground)gpu.draw(null,grabbed=grabbed)
        else gpu.draw(p.occlusion.mask,p.occlusion.previousMask,p.occlusion.maskBlend,grabbed)
        val opacity=if(foreground)p.alpha else p.occlusion.alpha*p.alpha
        if(abs(opacity-p.appliedOpacity)>.0005f) {
            p.appliedOpacity=opacity
            visual.components.get<OpacityControllerComponent>()?.let {it.opacity=opacity}
        }
        val x=p.baseScaleX*p.focus;val y=p.baseScaleY*p.focus
        if(abs(x-p.appliedFocusX)>.0005f || abs(y-p.appliedFocusY)>.0005f) {
            p.appliedFocusX=x;p.appliedFocusY=y
            visual.components.get<TransformComponent>()!!.scaleVector=Vector3(x,y,1f)
        }
    }

    private fun makeVisual(part: Part): ModelControlVisual =
        if (part.appearance == ModelControlAppearance.HANDLE) WindowDragHandleVisual.create(scene, part.visual)
        else ModelControlVisual(executor, part.visual, scene.resources.controlSquareMesh(part.visualWidth),
            scene.resources.takeControlTarget(part.appearance), part.contours, part.appearance)



    override fun close() {
        if(closed)return
        closed=true
        componentLeases.forEach {it.close()};componentLeases.clear()
        parts.forEach {it.hitLease?.close();it.occlusionLease?.close();it.drawLease?.close()}
        parts.forEach {p ->
            p.gpu?.close()
            p.occlusion.dispose()
            p.visual.components.remove(OpacityControllerComponent::class.java)
            p.hit.components.remove(InteractableComponent::class.java)
        }
    }

}
