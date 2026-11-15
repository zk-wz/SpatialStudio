package com.zkwz.spatialstudio.windowhost

import android.graphics.Color
import androidx.compose.runtime.mutableFloatStateOf
import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*

/**
 * Window frame controls. The four bottom/top corners are the resize grips; every edge and the
 * bottom handle move the whole window through the one [ModelSpatialDrag] path.
 */
internal enum class ModelControl(val resizeX: Int = 0, val resizeY: Int = 0) {
    CONTENT,
    DRAG,
    MOVE_TOP,
    MOVE_BOTTOM,
    MOVE_LEFT,
    MOVE_RIGHT,
    RESIZE_TOP_LEFT(-1, 1),
    RESIZE_TOP_RIGHT(1, 1),
    RESIZE_LEFT(-1, -1),
    RESIZE_RIGHT(1, -1);

    val isMove get() = this==DRAG || this==MOVE_TOP || this==MOVE_BOTTOM || this==MOVE_LEFT || this==MOVE_RIGHT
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
    val edges: Map<ModelControl,ShellFrameRect>,
    val corners: Map<ModelControl,ShellFrameRect>,
    val cornerVisuals: Map<ModelControl,ShellCornerVisual>,
)

/**
 * Pure frame math. Content, edge bands, rounded corner quads and the lower toolbar have disjoint
 * footprints. Visual outsets and real discovery hits share the same window-local reference.
 */
internal object ShellFrameLayout {
    /** Slim visible pill; the grab rect below is deliberately larger than the drawn capsule. */
    const val HANDLE_VISUAL_WIDTH=.084f
    const val HANDLE_VISUAL_HEIGHT=.004f
    const val HANDLE_HIT_WIDTH=.104f
    const val HANDLE_HIT_HEIGHT=.044f
    /** The lower toolbar must also clear the outer corner hits on very narrow windows. */
    const val HANDLE_GAP=ModelWindowChrome.GAP_M
    const val CORNER_HIT_SIZE=.080f
    const val EDGE_DEPTH=.060f
    const val FRAME_OUTSET=.050f
    const val EDGE_SEGMENT_LENGTH=.18f
    const val EDGE_DOT_COLUMNS=6
    const val EDGE_GLOW_COLUMNS=10
    const val EDGE_GLOW_LENGTH=EDGE_SEGMENT_LENGTH*(EDGE_GLOW_COLUMNS+1)/(EDGE_DOT_COLUMNS+1)
    const val CORNER_VERTEX_OFFSET=.010f
    const val CORNER_RESERVE=.006f
    /** Extra clearance so a soft glow never touches the nominal gap. */
    const val VISIBLE_GLOW_MARGIN=.002f
    const val CONTROL_REVEAL_RADIUS_M=.095f
    const val CORNER_EDGE_HANDOFF_M=.060f
    const val CORNER_ORDER=3L // Open chrome owns overlaps; exposed corners remain above the grid.

    val cornerControls=listOf(ModelControl.RESIZE_TOP_LEFT,ModelControl.RESIZE_TOP_RIGHT,
        ModelControl.RESIZE_LEFT,ModelControl.RESIZE_RIGHT)

    /** Outermost drawn point of a vertical edge contour, in its own normalised band coordinates. */
    private val edgeOuterNormalised: Float by lazy {
        var result = 0f
        for (shape in ModelContours.edgeVertical) for (point in shape) result = max(result, point.first)
        result
    }
    /** Outermost drawn point of a corner contour, in metres from the corner glyph centre. */
    private val cornerOuterM: Float by lazy {
        var result = 0f
        for (shape in ModelContours.corner(1)) for (point in shape)
            result = max(result, (point.first - .5f) * ModelControlDimensions.CORNER_SIZE_M)
        result
    }

    /**
     * Horizontal extent of the drawn frame decoration in window-local metres. The corner and edge
     * hit rects are deliberately larger than what is painted; only the visible outline defines the
     * layout envelope, so a narrow body does not buy an invisible margin between neighbours. The
     * extent depends only on the body width, so a resize moves it with the body half width.
     */
    fun visibleHorizontalBounds(widthM: Float, fixed: Boolean): ClosedFloatingPointRange<Float> {
        require(widthM > 0f)
        val hw = widthM / 2f
        var outer = hw + EDGE_DEPTH / 2f + (edgeOuterNormalised - .5f) * EDGE_DEPTH
        if (!fixed) outer = max(outer, hw + FRAME_OUTSET - CORNER_VERTEX_OFFSET + cornerOuterM)
        val bound = outer + VISIBLE_GLOW_MARGIN
        return -bound..bound
    }

    fun metrics(widthM: Float,heightM: Float,fixed: Boolean): ShellFrameMetrics {
        require(widthM>0f && heightM>0f)
        val hw=widthM/2f;val hh=heightM/2f;val d=EDGE_DEPTH
        val horizontal=if(widthM>2f*CORNER_RESERVE) widthM-2f*CORNER_RESERVE else widthM
        val vertical=if(heightM>2f*CORNER_RESERVE) heightM-2f*CORNER_RESERVE else heightM
        val edges=mapOf(
            ModelControl.MOVE_TOP to ShellFrameRect(-horizontal/2f,hh,horizontal/2f,hh+d),
            ModelControl.MOVE_BOTTOM to ShellFrameRect(-horizontal/2f,-hh-d,horizontal/2f,-hh),
            ModelControl.MOVE_LEFT to ShellFrameRect(-hw-d,-vertical/2f,-hw,vertical/2f),
            ModelControl.MOVE_RIGHT to ShellFrameRect(hw,-vertical/2f,hw+d,vertical/2f),
        )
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
        return ShellFrameMetrics(widthM,heightM,handle,handleVisual,edges,corners,visuals)
    }
    /**
     * A bounded visible patch of a window-fixed lattice. Switching patches reveals other cells;
     * it must not translate the dots with the pointer, including when clamped near either corner.
     */
    fun edgeSegmentCenter(lengthM: Float,alongM: Float): Float {
        val segment=min(lengthM,EDGE_SEGMENT_LENGTH)
        val pitch=EDGE_SEGMENT_LENGTH/(EDGE_DOT_COLUMNS+1)
        val reach=floor((lengthM-segment)/(2f*pitch))
        return round(alongM/pitch).coerceIn(-reach,reach)*pitch
    }

    /** Continuous envelope over a tile whose dot phase stays fixed in window coordinates. */
    fun edgeGlowCenter(lengthM: Float,alongM: Float,tileCenterM: Float): Float {
        val reach=(lengthM-min(lengthM,EDGE_SEGMENT_LENGTH))/2f
        return .5f+(alongM.coerceIn(-reach,reach)-tileCenterM)/EDGE_GLOW_LENGTH
    }

    /** Spatial handoff starts gently at discovery and finishes closer to the corner hit. */
    fun cornerHandoff(distanceM: Float): Float {
        val t=((CONTROL_REVEAL_RADIUS_M-distanceM)/(CONTROL_REVEAL_RADIUS_M-CORNER_EDGE_HANDOFF_M)).coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    /** One discovered edge; retain the last side within 8mm of the nearest-distance boundary. */
    fun edgeAt(metrics: ShellFrameMetrics,x: Float,y: Float,z: Float,previous: ModelControl?,actual: ModelControl?): ModelControl? {
        val limit=CONTROL_REVEAL_RADIUS_M*CONTROL_REVEAL_RADIUS_M
        actual?.let {control ->if(metrics.edges[control]?.distanceSquared(x,y,z)?.let {it<limit}==true)return control}
        var next: ModelControl?=null
        var nearest=limit
        for((control,rect)in metrics.edges) {
            val d=rect.distanceSquared(x,y,z)
            if(d<nearest) {nearest=d;next=control}
        }
        if(next==null)return null
        previous?.let {control ->metrics.edges[control]?.let {rect ->
            val d=rect.distanceSquared(x,y,z)
            if(d<limit && sqrt(d)<=sqrt(nearest)+.008f)return control
        }}
        return next
    }

    /** Canvas Y points down; the bottom and left visuals are rotated by 180 degrees. */
    fun edgeTextureCoordinate(control: ModelControl,value: Float): Float =
        if(control==ModelControl.MOVE_BOTTOM || control==ModelControl.MOVE_RIGHT)1f-value else value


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
        val horizontal=if(widthM>2f*CORNER_RESERVE)hw-CORNER_RESERVE else hw
        val vertical=if(heightM>2f*CORNER_RESERVE)hh-CORNER_RESERVE else hh
        val ax=abs(x);val ay=abs(y)
        fun outside(value: Float,low: Float,high: Float)=max(0f,max(low-value,value-high))
        val hx=max(0f,ax-horizontal);val hy=outside(ay,hh,hh+EDGE_DEPTH)
        val vx=outside(ax,hw,hw+EDGE_DEPTH);val vy=max(0f,ay-vertical)
        val half=CORNER_HIT_SIZE/2f
        val cx=outside(ax,hw+FRAME_OUTSET-half,hw+FRAME_OUTSET+half)
        val cy=outside(ay,hh+FRAME_OUTSET-half,hh+FRAME_OUTSET+half)
        val tx=max(0f,ax-ModelWindowChrome.WIDTH_M/2f)
        val ty=outside(y,-hh-HANDLE_GAP-ModelWindowChrome.HEIGHT_M/2f,
            -hh-HANDLE_GAP+ModelWindowChrome.HEIGHT_M/2f)
        return min(min(hx*hx+hy*hy,vx*vx+vy*vy),min(cx*cx+cy*cy,tx*tx+ty*ty))+z*z
    }

    private fun handleRect(bottom: Float,gap: Float)=ShellFrameRect(
        -HANDLE_HIT_WIDTH/2f,bottom-gap-HANDLE_HIT_HEIGHT/2f,
        HANDLE_HIT_WIDTH/2f,bottom-gap+HANDLE_HIT_HEIGHT/2f)

    /**
     * Native drag plane of the real TITLE leaf; the outer action buttons never feed the drag owner.
     * Managed members sit compactly above the body at the body's centre line. A free expanded
     * window uses the rendered TITLE leaf centre, while a collapsed free window keeps [metrics].
     */
    fun titleRect(heightM: Float,managed: Boolean,persistent: Boolean = false): ShellFrameRect {
        if(managed) {
            val width=ModelWindowChrome.metrics(managed=true,persistent=false).widthM
            return ShellFrameRect(-width/2f,heightM/2f,width/2f,heightM/2f+ModelWindowChrome.HEIGHT_M)
        }
        val width=if(persistent) ModelWindowChrome.metrics(managed=false,persistent=true).widthM
            else ModelWindowChrome.TITLE_WIDTH_M
        val centerX=if(persistent) 0f else ModelWindowChrome.WIDTH_M*ModelChromePart.TITLE.offsetDp/ModelWindowChrome.WIDTH_DP
        val centerY=-heightM/2f-ModelWindowChrome.GAP_M
        return ShellFrameRect(centerX-width/2f,centerY-ModelWindowChrome.HEIGHT_M/2f,
            centerX+width/2f,centerY+ModelWindowChrome.HEIGHT_M/2f)
    }

    /** Full opened toolbar footprint; action zones keep hover but never become drag targets. */
    fun chromeRect(heightM: Float,managed: Boolean,persistent: Boolean=false): ShellFrameRect {
        val title=titleRect(heightM,managed,persistent)
        val half=ModelWindowChrome.metrics(managed,persistent).widthM/2f
        return ShellFrameRect(-half,title.bottom,half,title.top)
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
 * Only the edge dot border follows the damped point; every element highlight (corner, drag handle)
 * uses the real hit, so the previously highlighted element never stays lit behind the gaze.
 */
internal fun frameHighlightPoint(control: ModelControl,corner: Boolean,raw: Vector3?,damped: Vector3?): Vector3? =
    if(corner || control==ModelControl.DRAG) raw else damped ?: raw

/**
 * Owns every frame affordance of one window: hit entities, GPU glyphs, occlusion participants,
 * hover targeting, sorters and the transparent Surface-free presentation. Content surfaces and
 * resize tickets stay in [ModelWindow].
 */
internal class ShellWindowFrame(private val window: ModelWindow) : AutoCloseable {
    private val scene get()=window.scene
    private val executor get()=scene.occlusion.controlExecutor

    private class Part(val control: ModelControl,val hit: Entity,val visual: Entity,
        val occlusion: ModelOcclusionVisual,val contours: List<List<Pair<Float,Float>>>,val order: Long,
        val baseAlpha: Float,val corner: Boolean,val visualWidth: Float,val visualHeight: Float,val focusGain: Float,
        val color: Int,val appearance: ModelControlAppearance) {
        var gpu: ModelControlVisual?=null
        val visualGeometry=ModelGeometry(64,64,1,visualWidth,visualHeight)
        var hitGeometry=ModelGeometry(64,64,1,visualWidth,visualHeight)
        var alpha=baseAlpha
        var edgeAlpha=baseAlpha
        var focus=1f
        var state=if(baseAlpha>0f) ShellOverlayState.AVAILABLE else ShellOverlayState.HIDDEN
        var baseScaleX=1f
        var baseScaleY=1f
        var appliedOpacity=-1f
        var appliedFocusX=-1f
        var appliedFocusY=-1f
        var occlusionOn=baseAlpha>0f
        var exposure=ShellComponentExposure.NONE
        var clipStart=0f
        var clipEnd=1f
        var glowCenter=.5f
        var hitLease: AutoCloseable?=null
        var occlusionLease: AutoCloseable?=null
        var drawLease: AutoCloseable?=null
    }

    private val parts=mutableListOf<Part>()
    private val componentLeases=mutableListOf<ShellComponentLease>()
    private var chromeExpanded=false
    private var chromeBounds: ShellFrameRect?=null
    private var managedState=false
    private var dragRect: ShellFrameRect?=null
    private var metrics: ShellFrameMetrics?=null
    private var hoveredControl: ModelControl?=null
    private var edgeOwner: ModelControl?=null
    private var cornerOwner: ModelControl?=null
    private var cornerMix=0f
    private var proximity: Vector3?=null
    private var visualPoint: Vector3?=null
    private var visualGoal: Vector3?=null
    private var visualVelocity=Vector3.ZERO
    private var candidatePoint: Vector3?=null
    private var candidateSince=0L
    private var visualTime=0L
    private var visualSource: WorkspaceInputSource?=null
    private var heldPoint: Vector3?=null
    private var heldControl: ModelControl?=null
    private var visualMoved=false
    private var controlTime=0L
    private var started=false
    private var closed=false
    var overlayEnabled=true
        private set
    val resizeControlsVisible get()=if(window.sizing.isFullyFixed)0 else parts.count {it.corner && it.exposure!=ShellComponentExposure.NONE}
    val dragHandlePrepared get()=part(ModelControl.DRAG)?.gpu?.prepared==true
    val activeHitLeases get()=parts.count {it.hitLease!=null}
    val activeOcclusionLeases get()=parts.count {it.occlusionLease!=null}
    val activeDrawLeases get()=parts.count {it.drawLease!=null}
    val activeGpuLeaves get()=parts.count {it.gpu!=null}
    val dragHandleEntity get()=checkNotNull(part(ModelControl.DRAG)).hit
    val dragHandleCenter get()=dragRect?.let {Vector3(it.centerX,it.centerY,0f)}?:Vector3.ZERO
    fun exposure(control: ModelControl)=part(control)?.exposure?:ShellComponentExposure.NONE

    /**
     * The persistent workbench capsule is drawn once by its title raster. This projection of the
     * real DRAG hover/grab strength only brightens that same capsule; it owns no extra visual.
     */
    private val highlightState=mutableFloatStateOf(0f)
    val persistentHandleHighlight: Float get()=highlightState.floatValue
    /** Every role but the persistent workbench and managed members still submits its own GPU leaf. */
    private fun ownVisual(p: Part)=!(p.control==ModelControl.DRAG && (window.persistent || window.managed))

    init {
        // The persistent capsule is already painted by the title raster; only its brightness moves.
        add(ModelControl.DRAG,ShellFrameLayout.HANDLE_VISUAL_WIDTH,ShellFrameLayout.HANDLE_VISUAL_WIDTH,
            if(window.persistent) 0f else .62f,false,1,
            ModelContours.pill(ShellFrameLayout.HANDLE_VISUAL_HEIGHT/(2f*ShellFrameLayout.HANDLE_VISUAL_WIDTH)),
            ModelWindowChrome.HANDLE_COLOR,1.08f)
        add(ModelControl.MOVE_TOP,1f,1f,0f,false,-1,ModelContours.edgeHorizontal,EDGE_COLOR,1f)
        add(ModelControl.MOVE_BOTTOM,1f,1f,0f,false,-1,ModelContours.edgeHorizontal,EDGE_COLOR,1f)
        add(ModelControl.MOVE_LEFT,1f,1f,0f,false,-1,ModelContours.edgeVertical,EDGE_COLOR,1f)
        add(ModelControl.MOVE_RIGHT,1f,1f,0f,false,-1,ModelContours.edgeVertical,EDGE_COLOR,1f)
        for(control in ShellFrameLayout.cornerControls) {
            val side=if(control.resizeX<0) -1 else 1
            val top=control.resizeY>0
            add(control,ModelControlDimensions.CORNER_SIZE_M,ModelControlDimensions.CORNER_SIZE_M,0f,true,ShellFrameLayout.CORNER_ORDER,
                ModelContours.corner(if(top) -side else side),CORNER_COLOR,1f)
        }
    }

    private fun add(control: ModelControl,visualWidth: Float,visualHeight: Float,baseAlpha: Float,corner: Boolean,
        order: Long,contours: List<List<Pair<Float,Float>>>,color: Int,focusGain: Float) {
        val hit=Entity();window.root.addChild(hit)
        val visual=Entity();window.root.addChild(visual)
        hit.components.set(InteractableComponent())
        scene.targets[hit]=ModelHit(window,control)
        visual.components.set(OpacityControllerComponent(baseAlpha))
        val appearance=when(control) {
            ModelControl.DRAG ->ModelControlAppearance.HANDLE
            ModelControl.MOVE_TOP,ModelControl.MOVE_BOTTOM ->ModelControlAppearance.GLOW_HORIZONTAL
            ModelControl.MOVE_LEFT,ModelControl.MOVE_RIGHT ->ModelControlAppearance.GLOW_VERTICAL
            else ->ModelControlAppearance.GLOW_CORNER
        }
        // A hidden affordance keeps its real hit leaf but must not submit an invisible GPU leaf.
        visual.enabled=baseAlpha>0f
        parts+=Part(control,hit,visual,ModelOcclusionVisual(),contours,order,baseAlpha,corner,
            visualWidth,visualHeight,focusGain,color,appearance)
    }

    /** Static baseline of a corner while the region is arranging; tunable visual default. */
    private val ARRANGE_CORNER_ALPHA=.62f
    /** Sustained dot-border baseline for the one focused managed member. */
    private val ARRANGE_EDGE_ALPHA=.42f
    private var arrangeFocus=false

    private fun part(control: ModelControl)=parts.firstOrNull {it.control==control}
    private fun order(p: Part)=if(p.control==ModelControl.DRAG && window.chromeVisible)ModelWindowChrome.TITLE_ORDER else p.order

    fun start() {
        if(started || closed)return
        started=true
        refreshEnabled()
        for(p in parts) {
            val kind=when {
                p.control==ModelControl.DRAG -> ShellComponentKind.WINDOW_HANDLE
                p.corner -> ShellComponentKind.MEMBER_RESIZE
                else -> ShellComponentKind.FREE_FRAME
            }
            componentLeases+=scene.components.register(ShellComponentSpec(
                "frame-component-${p.control.name}-${window.id.raw}",window.poseTarget,
                kind,
                {scene.shell.componentContext(window,p.control)}) {exposure ->setExposure(p,exposure)})
        }
        layout()
        parts.forEach {if(it.occlusionOn) present(it)}
    }
    private fun setExposure(p: Part,exposure: ShellComponentExposure) {
        if(p.exposure==exposure && p.hitLease!=null)return
        val oldExposure=p.exposure
        p.exposure=exposure
        if(exposure!=ShellComponentExposure.INTERACTIVE && exposure!=ShellComponentExposure.DISCOVERY) {
            // Retire only this part's own operation. A window-level cancel here used to end a
            // corner grab merely because another part became visual-only.
            val hadInput=(oldExposure==ShellComponentExposure.INTERACTIVE || oldExposure==ShellComponentExposure.DISCOVERY) && p.hitLease!=null
            if(hadInput)scene.releaseFramePart(window,p.control)
            p.hitLease?.close();p.hitLease=null;p.hit.enabled=false
            if(hoveredControl==p.control){hoveredControl=null;proximity=null}
        } else if(p.hitLease==null) {
            scene.targets[p.hit]=ModelHit(window,p.control)
            p.hitLease=scene.hitPlanes.register("frame-hit-${p.control.name}-${window.id.raw}",window.id,p.hit,
                {p.hitGeometry},{!closed && p.hit.enabled && movable()},{order(p)},
                hitMask={window.hitMaskFor(p.control)})
        }
        if(exposure==ShellComponentExposure.NONE) {
            scene.targets.remove(p.hit)
            p.visual.enabled=false;p.occlusionOn=false;p.alpha=0f;p.edgeAlpha=0f
            p.appliedOpacity=-1f;p.appliedFocusX=-1f;p.appliedFocusY=-1f
            p.occlusionLease?.close();p.occlusionLease=null
            p.drawLease?.close();p.drawLease=null
            // The GPU leaf is retired here; close() later only sees the released null reference.
            p.gpu?.close();p.gpu=null
            if(!ownVisual(p))highlightState.floatValue=0f
        } else if(ownVisual(p)) {
            if(p.occlusionLease==null)p.occlusionLease=scene.occlusion.register("frame-occ-${p.control.name}-${window.id.raw}",window.id,window.id,
                p.visual,{p.visualGeometry},{!closed && p.occlusionOn && movable()},p.occlusion,caster=false,receiver=true,contours=p.contours)
            if(p.drawLease==null)p.drawLease=scene.drawLayers.register(p.visual,window.id,{if(p.visual.enabled)p.visualGeometry else null}) {order(p)}
        }
        layout()
    }

    private fun movable()=!closed && window.placed && !window.minimized && window.root.enabled

    private fun refreshEnabled() {
        val fixed=window.sizing.isFullyFixed
        parts.forEach {
            // The title is a visual child of the permanent drag owner. Its collision lease, not
            // the parent Entity's enabled bit, gates input while those pixels are still visible.
            it.hit.enabled=(if(it.control==ModelControl.DRAG)it.exposure!=ShellComponentExposure.NONE
                else it.exposure==ShellComponentExposure.INTERACTIVE || it.exposure==ShellComponentExposure.DISCOVERY) &&
                !(it.corner && fixed)
        }
    }

    /** Positions are recomputed when the body geometry, the fixed policy, managed role or chrome changes. */
    fun layout() {
        if(closed)return
        val widthM=window.presentedGeometry.widthM
        val heightM=window.presentedGeometry.heightM
        val fixed=window.sizing.isFullyFixed
        val managedNow=window.managed
        val expanded=window.chromeVisible
        // Cheap identity check first: an unchanged frame must not allocate maps just to compare them.
        val old=metrics
        if(old!=null && old.widthM==widthM && old.heightM==heightM && old.corners.isEmpty()==fixed &&
            chromeExpanded==expanded && managedState==managedNow) {refreshEnabled();return}
        val next=ShellFrameLayout.metrics(widthM,heightM,fixed)
        metrics=next;chromeExpanded=expanded;managedState=managedNow
        chromeBounds=if(expanded)ShellFrameLayout.chromeRect(heightM,managedNow,window.persistent)else null
        refreshEnabled()
        val handle=when {
            managedNow -> ShellFrameLayout.titleRect(heightM,managed=true)
            chromeExpanded -> ShellFrameLayout.titleRect(heightM,managed=false,persistent=window.persistent)
            else -> next.handle
        }
        dragRect=handle
        val dragVisual=when {
            managedNow -> ShellFrameRect(-handle.width*.43f,handle.centerY-handle.height*.26f,
                handle.width*.43f,handle.centerY+handle.height*.26f)
            window.persistent -> handle
            else -> next.handleVisual
        }
        place(handle,part(ModelControl.DRAG),visualRect=dragVisual)
        for((control,rect) in next.edges) place(rect,part(control))
        for((control,rect) in next.corners) place(rect,part(control),next.cornerVisuals[control])
    }

    private fun place(rect: ShellFrameRect,part: Part?,corner: ShellCornerVisual?=null,visualRect: ShellFrameRect?=null) {
        val target=part?:return
        val drawn=visualRect?:rect
        target.hitGeometry=ModelGeometry(64,64,1,rect.width,rect.height)
        val horizontal=target.control==ModelControl.MOVE_TOP || target.control==ModelControl.MOVE_BOTTOM
        val vertical=target.control==ModelControl.MOVE_LEFT || target.control==ModelControl.MOVE_RIGHT
        target.baseScaleX=(if(horizontal)ShellFrameLayout.EDGE_GLOW_LENGTH else drawn.width)/target.visualWidth
        target.baseScaleY=(if(vertical)ShellFrameLayout.EDGE_GLOW_LENGTH else drawn.height)/target.visualHeight
        val depth=if(target.control==ModelControl.DRAG && chromeExpanded)ModelWindowChrome.PLANE_Z_M else 0f
        target.hit.components.get<TransformComponent>()!!.position=Vector3(rect.centerX,rect.centerY,depth)
        val visual=target.visual.components.get<TransformComponent>()!!
        visual.position=Vector3(corner?.centerX?:drawn.centerX,corner?.centerY?:drawn.centerY,.004f)
        visual.eulerAngles=EulerAngles(0f,0f,corner?.rotationDeg?:
            if(target.control==ModelControl.MOVE_BOTTOM || target.control==ModelControl.MOVE_LEFT)180f else 0f)
        visual.scaleVector=Vector3(target.baseScaleX,target.baseScaleY,1f)
        target.appliedFocusX=target.baseScaleX
        target.appliedFocusY=target.baseScaleY
    }
    fun sample(local: Vector3,distance: Float,chromePoint: Vector3=local): ModelControlHover.Sample? {
        val m=metrics?:return null
        if(window.chromeVisible && chromeBounds?.contains(chromePoint.x,chromePoint.y)==true) {
            val control=if(dragRect?.contains(chromePoint.x,chromePoint.y)==true)ModelControl.DRAG else null
            return ModelControlHover.Sample(window.id,0f,true,listOf(ModelControlHover.Candidate(window.id,control,0f)))
        }
        val candidates=ArrayList<ModelControlHover.Candidate>()
        fun add(control: ModelControl,rect: ShellFrameRect,point: Vector3=local) {
            if(part(control)?.exposure==ShellComponentExposure.NONE)return
            if(control.isResize && !window.canResize)return
            // The mouse needs only a small discovery margin; the real handle hit stays large.
            // Use the same margin before/after reveal so opening cannot revoke its own approach.
            val margin=if(control==ModelControl.DRAG && scene.host.workspace.inputSource==WorkspaceInputSource.POINTER).004f else .025f
            if(point.x>=rect.left-margin && point.x<=rect.right+margin && point.y>=rect.bottom-margin && point.y<=rect.top+margin) {
                val dx=point.x-rect.centerX;val dy=point.y-rect.centerY
                candidates+=ModelControlHover.Candidate(window.id,control,(dx*dx+dy*dy)/(distance*distance))
            }
        }
        // Only the real drag plane reacts; the whole bar is not a drag target just because chrome is up.
        val handle=dragRect?:m.handle
        add(ModelControl.DRAG,handle,chromePoint)
        for((control,rect)in m.edges)add(control,rect)
        for((control,rect)in m.corners)add(control,rect)
        val dx=(abs(local.x)-m.widthM/2f).coerceAtLeast(0f);val dy=(abs(local.y)-m.heightM/2f).coerceAtLeast(0f)
        return ModelControlHover.Sample(window.id,(dx*dx+dy*dy)/(distance*distance),max(dx,dy)<=.18f,candidates)
    }

    /** Actual unobstructed gaze hit or fresh public hand pose, in this window's local plane. */
    fun targeted(control: ModelControl?,point: Vector3?) {
        hoveredControl=control?.takeIf {it!=ModelControl.CONTENT && part(it)!=null}
        proximity=point
    }

    /**
     * Mouse border feedback follows quickly; spatial samples retain their saccade rejection and
     * damped follow. Raw proximity still owns input, hit testing and discrete element highlights.
     */
    private fun sampleVisualPoint(now: Long) {
        val raw=proximity
        val source=scene.host.workspace.inputSource
        if(visualSource!=null && visualSource!=source) {edgeOwner=null;cornerOwner=null;cornerMix=0f}
        if(raw==null) {
            visualPoint=null;visualGoal=null;candidatePoint=null;visualVelocity=Vector3.ZERO;visualTime=0L
            visualSource=source
            return
        }
        if(visualSource!=source || visualTime==0L) {
            visualSource=source;visualPoint=raw;visualGoal=null;candidatePoint=raw;candidateSince=now
            visualVelocity=Vector3.ZERO;visualTime=now
            return
        }
        if(source==WorkspaceInputSource.POINTER) {
            // Mouse packets have no saccades to reject. Consume only the latest real point on
            // the existing display frame and settle quickly without extrapolating input.
            val dt=((now-visualTime).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
            visualTime=now
            val current=visualPoint?:raw
            val decay=exp(-dt/POINTER_FOLLOW_SECONDS)
            val dx=(current.x-raw.x)*decay;val dy=(current.y-raw.y)*decay;val dz=(current.z-raw.z)*decay
            visualPoint=if(abs(dx)+abs(dy)+abs(dz)<.00025f)raw else Vector3(raw.x+dx,raw.y+dy,raw.z+dz)
            return
        }
        val candidate=candidatePoint
        if(candidate==null || distance(raw,candidate)>.04f) {
            candidatePoint=raw;candidateSince=now
        } else if(now-candidateSince>=VISUAL_DWELL_NS) {
            visualGoal=raw
        }
        val goal=visualGoal
        if(goal==null) {
            // First sighting: show the point where it is, then smooth later corrections.
            visualPoint=raw;visualTime=now
            return
        }
        val dt=if(visualTime==0L)0f else ((now-visualTime).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
        visualTime=now
        val current=visualPoint
        if(current==null || dt==0f) {
            visualPoint=goal;visualVelocity=Vector3.ZERO
            return
        }
        val dx=current.x-goal.x;val dy=current.y-goal.y;val dz=current.z-goal.z
        val decay=exp(-VISUAL_OMEGA*dt)
        val stepX=(visualVelocity.x+VISUAL_OMEGA*dx)*dt
        val stepY=(visualVelocity.y+VISUAL_OMEGA*dy)*dt
        val stepZ=(visualVelocity.z+VISUAL_OMEGA*dz)*dt
        val nx=goal.x+(dx+stepX)*decay
        val ny=goal.y+(dy+stepY)*decay
        val nz=goal.z+(dz+stepZ)*decay
        visualVelocity=Vector3(
            (visualVelocity.x-VISUAL_OMEGA*stepX)*decay,
            (visualVelocity.y-VISUAL_OMEGA*stepY)*decay,
            (visualVelocity.z-VISUAL_OMEGA*stepZ)*decay)
        visualPoint=if(abs(nx-goal.x)+abs(ny-goal.y)+abs(nz-goal.z)<.0005f) goal else Vector3(nx,ny,nz)
    }

    private fun distance(a: Vector3,b: Vector3): Float {
        val dx=a.x-b.x;val dy=a.y-b.y;val dz=a.z-b.z
        return sqrt(dx*dx+dy*dy+dz*dz)
    }

    private fun reveal(p: Part,grabbed: Boolean): Float {
        val point=(if(grabbed) heldPoint else frameHighlightPoint(p.control,p.corner,proximity,visualPoint)) ?: return if(grabbed)1f else 0f
        val m=metrics?:return 0f
        val rect=if(p.control==ModelControl.DRAG)dragRect?:m.handle else m.edges[p.control]?:m.corners[p.control]?:return 0f
        val distance=sqrt(rect.distanceSquared(point.x,point.y,point.z))
        val amount=(1f-distance/ShellFrameLayout.CONTROL_REVEAL_RADIUS_M).coerceIn(0f,1f)
        if(amount>0f && p.control in m.edges) {
            val transform=checkNotNull(p.visual.components.get<TransformComponent>())
            val horizontal=p.control==ModelControl.MOVE_TOP || p.control==ModelControl.MOVE_BOTTOM
            val length=if(horizontal)rect.width else rect.height
            val x=if(horizontal)ShellFrameLayout.edgeSegmentCenter(length,point.x)else rect.centerX
            val y=if(horizontal)rect.centerY else ShellFrameLayout.edgeSegmentCenter(length,point.y)
            val old=transform.position
            val centre=if(horizontal)x else y
            val along=if(horizontal)point.x else point.y
            val focus=ShellFrameLayout.edgeGlowCenter(length,along,centre)
            // One texel is enough to represent the glow's position; identical requests reuse
            // the committed texture once the pointer settles.
            val samples=ModelControlDimensions.EDGE_SAMPLES.toFloat()
            p.glowCenter=round(ShellFrameLayout.edgeTextureCoordinate(p.control,focus)*samples)/samples
            val middle=if(horizontal)rect.centerX else rect.centerY
            val low=middle-length/2f
            val high=middle+length/2f
            val start=((low-centre)/ShellFrameLayout.EDGE_GLOW_LENGTH+.5f).coerceIn(0f,1f)
            val end=((high-centre)/ShellFrameLayout.EDGE_GLOW_LENGTH+.5f).coerceIn(0f,1f)
            val first=ShellFrameLayout.edgeTextureCoordinate(p.control,start)
            val last=ShellFrameLayout.edgeTextureCoordinate(p.control,end)
            p.clipStart=min(first,last);p.clipEnd=max(first,last)
            if(abs(old.x-x)>.0005f || abs(old.y-y)>.0005f) {
                transform.position=Vector3(x,y,old.z);visualMoved=true
            }
        }
        return if(grabbed)1f else amount*amount*(3f-2f*amount)
    }

    fun setOverlayEnabled(value: Boolean) {overlayEnabled=value}

    /** Runs on the presentation frame, before any content or ticket early-out in the caller. */
    fun tick(now: Long,dragging: Boolean,active: ModelControl?) {
        if(closed)return
        sampleVisualPoint(now)
        val confirmed=scene.confirmedControl(window.id)?:active?.takeIf {dragging}
        val chromeOwnsPoint=window.chromeVisible && (hoveredControl==ModelControl.DRAG || scene.uiInput.hoversChrome(window.id) ||
            proximity?.let {point ->chromeBounds?.contains(point.x,point.y)}==true)
        if(heldControl!=confirmed) {heldControl=confirmed;heldPoint=proximity.takeIf {confirmed!=null}}
        val dt=if(controlTime==0L)0f else ((now-controlTime).coerceAtLeast(0)/1_000_000_000f).coerceAtMost(.05f)
        controlTime=now
        val movable=movable()
        val resizable=movable && (window.canResize || dragging && active?.isResize==true)
        val arranging=window.managed && scene.shell.desktop.state.value.arranging
        arrangeFocus=arranging && scene.shell.desktop.state.value.selected==window.id
        // Raw proximity owns the corner immediately; the visual edge yields through a short fade.
        val onlyCorner=if(!resizable || chromeOwnsPoint && confirmed==null)null else hoveredControl?.takeIf {it.isResize}?:proximity?.let {point ->
            metrics?.let {ShellFrameLayout.cornerAt(it,point.x,point.y,point.z,ShellFrameLayout.CONTROL_REVEAL_RADIUS_M)}
        }
        val cornerGoal=if(onlyCorner==null)0f else if(hoveredControl==onlyCorner)1f else {
            val point=proximity
            val corner=metrics?.corners?.get(onlyCorner)
            if(point!=null && corner!=null)ShellFrameLayout.cornerHandoff(sqrt(corner.distanceSquared(point.x,point.y,point.z)))else 1f
        }
        if(onlyCorner!=null && cornerOwner!=onlyCorner) {cornerOwner=onlyCorner;cornerMix=0f}
        cornerMix=approach(cornerMix,cornerGoal,dt,.055f,.001f)
        if(onlyCorner==null && cornerMix==0f)cornerOwner=null
        val point=proximity
        if(point!=null && !chromeOwnsPoint)metrics?.let {ShellFrameLayout.edgeAt(it,point.x,point.y,point.z,edgeOwner,hoveredControl)}?.let {edgeOwner=it}
        var masksDirty=false
        visualMoved=false
        for(p in parts) {
            val grabbed=(dragging && active==p.control) || confirmed==p.control
            val edge=!p.corner && p.control!=ModelControl.DRAG
            val inactiveEdge=edge && p.control!=edgeOwner && !grabbed
            val discoverySuppressed=confirmed==null && p.control!=ModelControl.DRAG &&
                cornerOwner!=null && p.control!=cornerOwner && !grabbed
            // A corner owns the border highlight, not the resting bottom handle's visibility.
            val suppressed=if(confirmed!=null)p.control!=confirmed else
                chromeOwnsPoint && p.control!=ModelControl.DRAG || !arranging && (discoverySuppressed && !edge || inactiveEdge)
            val enabled=p.exposure!=ShellComponentExposure.NONE && overlayEnabled && !suppressed && if(p.corner) resizable else movable
            val edgeGain=if(edge && discoverySuppressed)1f-cornerMix else 1f
            // A fully yielded edge keeps its last texture/position while only opacity retires.
            val strength=if(suppressed || inactiveEdge || discoverySuppressed && !edge || edgeGain<=0f)0f
                else if(p.corner && p.control==cornerOwner && !grabbed)cornerMix else reveal(p,grabbed)
            val hovered=hoveredControl==p.control || strength>0f
            val state=when {
                !enabled -> ShellOverlayState.HIDDEN
                grabbed -> ShellOverlayState.GRABBED
                inactiveEdge || discoverySuppressed && !edge -> baseline(p)
                hovered -> ShellOverlayState.TARGETED
                p.state==ShellOverlayState.GRABBED || p.state==ShellOverlayState.TARGETED -> ShellOverlayState.RELEASING
                p.state==ShellOverlayState.RELEASING ->
                    if(p.alpha>baseAlpha(p)+.004f) ShellOverlayState.RELEASING else baseline(p)
                else -> baseline(p)
            }
            p.state=state
            val targetAlpha=(when(state) {
                ShellOverlayState.HIDDEN -> 0f
                ShellOverlayState.AVAILABLE -> baseAlpha(p)
                // Grid proximity can be weaker than the pill's resting fill. It may brighten the
                // handle, but must not dim it towards zero whenever the border becomes the target.
                ShellOverlayState.TARGETED ->max(baseAlpha(p),strength)
                ShellOverlayState.GRABBED ->1f
                ShellOverlayState.RELEASING -> baseAlpha(p)
            })*when {
                p.control!=ModelControl.DRAG -> 1f
                // The Host title already draws the full bar; the GPU handle is only the hover/grab
                // highlight, so it must not sit as a second pill at rest.
                window.persistent || window.managed ->
                    if(state==ShellOverlayState.TARGETED || state==ShellOverlayState.GRABBED) 1f else 0f
                window.titleDragReady -> 1f-window.chromeProgress
                else -> 1f
            }
            val focused=state==ShellOverlayState.TARGETED || state==ShellOverlayState.GRABBED
            val pointerEdge=edge && scene.host.workspace.inputSource==WorkspaceInputSource.POINTER
            val tau=if(pointerEdge) {if(focused)POINTER_FOLLOW_SECONDS else .07f}
                else if(focused).055f else if(state==ShellOverlayState.RELEASING).11f else .09f
            // Corner/edge handoff uses one shared mix; only the chosen edge owns a follow envelope.
            // The real hit and press capture remain independent of these visual values.
            if(edge) {
                val base=baseAlpha(p)
                p.edgeAlpha=if(!enabled)0f else if(inactiveEdge)base else approach(p.edgeAlpha,targetAlpha,dt,tau,.002f)
                p.alpha=if(!enabled)0f else base+max(0f,p.edgeAlpha-base)*edgeGain
            } else p.alpha=if(suppressed)0f else targetAlpha
            p.focus=approach(p.focus,if(focused) p.focusGain else 1f,dt,tau,.002f)
            val on=p.alpha>.0001f
            val own=ownVisual(p)
            // A window can become managed after its free GPU leaf already committed (or the other
            // way round). Retire that leaf, otherwise the old stretched pill stays as a second
            // capsule over the Host title bar.
            if(!own && retireOwnVisual(p))masksDirty=true
            if(on!=p.occlusionOn) {
                p.occlusionOn=on
                // Only the pure visual leaf stops; the hit leaf stays registered for discovery.
                if(own)p.visual.enabled=on
                masksDirty=masksDirty||own
            }
            if(on && own)present(p)
            if(!own) {
                val highlight=p.alpha.coerceIn(0f,1f)
                if(abs(highlight-highlightState.floatValue)>.002f)highlightState.floatValue=highlight
            }
        }
        if(masksDirty || visualMoved)scene.occlusion.invalidate()
    }

    /** The managed member title handle is a persistent compact affordance; free frames stay discovery-only. */
    private fun baseAlpha(p: Part): Float = when {
        p.control==ModelControl.DRAG && (window.persistent || window.managed) -> 0f
        // Only the focused managed member owns the sustained dot border and four corners.
        arrangeFocus && p.control!=ModelControl.DRAG && p.control.isMove -> ARRANGE_EDGE_ALPHA
        arrangeFocus && p.corner -> ARRANGE_CORNER_ALPHA
        else -> p.baseAlpha
    }

    /** Drops a GPU leaf this role no longer owns; true when it was still contributing pixels. */
    private fun retireOwnVisual(p: Part): Boolean {
        val wasOn=p.visual.enabled || p.gpu!=null || p.drawLease!=null || p.occlusionLease!=null
        p.occlusionLease?.close();p.occlusionLease=null
        p.drawLease?.close();p.drawLease=null
        p.gpu?.close();p.gpu=null
        p.visual.enabled=false
        p.occlusionOn=false
        p.appliedOpacity=-1f;p.appliedFocusX=-1f;p.appliedFocusY=-1f
        return wasOn
    }
    private fun baseline(p: Part)=if(baseAlpha(p)>0f) ShellOverlayState.AVAILABLE else ShellOverlayState.HIDDEN
    private fun approach(value: Float,target: Float,dt: Float,tau: Float,snap: Float): Float {
        val next=value+(target-value)*(1f-exp(-dt/tau))
        return if(abs(target-next)<snap) target else next
    }

    private fun present(p: Part) {
        val gpu=p.gpu?:ModelControlVisual(executor,p.visual,scene.resources.controlSquareMesh(p.visualWidth),
            scene.resources.takeControlTarget(p.appearance),p.contours,p.color,p.appearance).also {
            p.gpu=it;scene.drawLayers.refresh(p.visual)
        }
        gpu.draw(p.occlusion.mask,p.occlusion.previousMask,p.occlusion.maskBlend,
            p.state==ShellOverlayState.GRABBED,p.clipStart,p.clipEnd,p.glowCenter)
        val opacity=p.occlusion.alpha*p.alpha
        if(abs(opacity-p.appliedOpacity)>.0005f) {
            p.appliedOpacity=opacity
            p.visual.components.get<OpacityControllerComponent>()?.let {it.opacity=opacity}
        }
        val x=p.baseScaleX*p.focus;val y=p.baseScaleY*p.focus
        if(abs(x-p.appliedFocusX)>.0005f || abs(y-p.appliedFocusY)>.0005f) {
            p.appliedFocusX=x;p.appliedFocusY=y
            p.visual.components.get<TransformComponent>()!!.scaleVector=Vector3(x,y,1f)
        }
    }

    fun stateOf(control: ModelControl): ShellOverlayState?=part(control)?.state
    fun hovered(): ModelControl?=hoveredControl


    override fun close() {
        if(closed)return
        closed=true
        highlightState.floatValue=0f
        componentLeases.forEach {it.close()};componentLeases.clear()
        parts.forEach {it.hitLease?.close();it.occlusionLease?.close();it.drawLease?.close()}
        parts.forEach {p ->
            p.gpu?.close()
            p.occlusion.dispose()
            p.visual.components.remove(OpacityControllerComponent::class.java)
            p.hit.components.remove(InteractableComponent::class.java)
        }
    }

    private companion object {
        // Quiet neutral affordances; intensity comes from the real hover/grab state, not the base.
        val EDGE_COLOR=Color.rgb(188,199,216)
        val CORNER_COLOR=Color.rgb(206,216,230)
        /** A new visual target needs this long inside 4cm before the glow starts moving. */
        const val VISUAL_DWELL_NS=90_000_000L
        /** Critically damped follow; the same model as the gaze cursor, never a frame-count gain. */
        const val VISUAL_OMEGA=9f
        const val POINTER_FOLLOW_SECONDS=.020f
    }
}
