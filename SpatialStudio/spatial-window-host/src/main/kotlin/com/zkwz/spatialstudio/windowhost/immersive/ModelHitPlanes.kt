package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.ModelHitTriangle.Point
import androidx.compose.ui.geometry.Offset
import kotlin.math.*

internal fun placementAccessoryUsesPhysicalHits(source: Any, receiver: Any, sourcePinned: Boolean, receiverPinned: Boolean,
    sourceWidgetMenu: Boolean = false, receiverWidgetMenu: Boolean = false): Boolean =
    (source is ModelPlacementToolbarKey || receiver is ModelPlacementToolbarKey || sourceWidgetMenu || receiverWidgetMenu) &&
        !sourcePinned && !receiverPinned

/** Radius in the Stage owner frame enclosing the full rectangle and its collision thickness. */
internal fun modelHitRayReach(origin: Vector3,u: Vector3,v: Vector3,depthM: Float): Float {
    fun lengthSquared(p: Vector3) = p.x*p.x+p.y*p.y+p.z*p.z
    val right=origin+u
    return sqrt(max(max(lengthSquared(origin),lengthSquared(right)),max(lengthSquared(origin+v),lengthSquared(right+v))))+depthM
}

/**
 * On either side of the eye, x/z and y/z attain their extrema at quad corners.
 * Crossing the eye plane or extending outside the raster requires exact projection.
 */
internal fun modelHitViewBounds(eye: Vector3,origin: Vector3,u: Vector3,v: Vector3,
    outlines: List<List<Offset>>?=null): androidx.compose.ui.geometry.Rect? {
    if(outlines?.any {outline -> outline.any {it.x !in 0f..1f || it.y !in 0f..1f}}==true)return null
    val z=origin.z-eye.z
    val near=min(min(z,z+u.z),min(z+v.z,z+u.z+v.z))
    val far=max(max(z,z+u.z),max(z+v.z,z+u.z+v.z))
    if(near<=HIT_VIEWER_QUANTUM_M && far>=-HIT_VIEWER_QUANTUM_M)return null
    val x=origin.x-eye.x;val y=origin.y-eye.y
    val ax=x/z;val bx=(x+u.x)/(z+u.z);val cx=(x+v.x)/(z+v.z);val dx=(x+u.x+v.x)/(z+u.z+v.z)
    val ay=y/z;val by=(y+u.y)/(z+u.z);val cy=(y+v.y)/(z+v.z);val dy=(y+u.y+v.y)/(z+u.z+v.z)
    val pad=HIT_VIEWER_QUANTUM_M/min(abs(near),abs(far))
    return androidx.compose.ui.geometry.Rect(min(min(ax,bx),min(cx,dx))-pad,min(min(ay,by),min(cy,dy))-pad,
        max(max(ax,bx),max(cx,dx))+pad,max(max(ay,by),max(cy,dy))+pad)
}

/** Triangle inequality covers every registered corner from the current, possibly moved, eye. */
internal fun modelHitRayDistance(origin: Vector3,reachM: Float): Float =
    sqrt(origin.x*origin.x+origin.y*origin.y+origin.z*origin.z)+reachM+HIT_VIEWER_QUANTUM_M

private const val POINTER_MARGIN_M = .17f

internal enum class ModelPointerSupport { BODY_MARGIN, TITLE_GAP }

/** Only an overlapping ordinary body carries focus priority beyond the physical window layer. */
internal fun pointerCornerAboveBody(above: Boolean, focused: Boolean, ordinary: Boolean,
    bodiesOverlap: () -> Boolean): Boolean = above || focused && ordinary && bodiesOverlap()

/** Identify the corner side of a corner/body pair. Other pairs use the window stack. */
internal fun pointerResizeHitPriority(sourceCorner: Boolean, sourceBody: Boolean,
    receiverCorner: Boolean, receiverBody: Boolean): Boolean? = when {
    sourceCorner && receiverBody -> true
    receiverCorner && sourceBody -> false
    else -> null
}

/**
 * Interactive part of a window in normalized plane coordinates (0..1, y up). Presentation fades
 * and edge bands clip input; whole-window occlusion translucency does not remove the window.
 */
internal data class ModelHitMask(val left: Float = 0f, val bottom: Float = 0f,
    val right: Float = 1f, val top: Float = 1f) {
    val full get() = left <= 0f && bottom <= 0f && right >= 1f && top >= 1f
    val empty get() = right <= left || top <= bottom
    companion object {
        const val OPAQUE_ALPHA=.75f
        val FULL = ModelHitMask()
        val EMPTY = ModelHitMask(1f, 0f, 0f, 1f)
        fun from(fade: ModelEdgeFade?): ModelHitMask {
            if (fade == null) return FULL
            val f = fade.fraction.coerceIn(0f, 1f)
            var left = 0f; var bottom = 0f; var right = 1f; var top = 1f
            when (fade.horizontal) {
                ModelHorizontalEdge.LEFT -> left = f
                ModelHorizontalEdge.RIGHT -> right = 1f - f
                null -> Unit
            }
            when (fade.vertical) {
                ModelVerticalEdge.TOP -> top = 1f - f
                ModelVerticalEdge.BOTTOM -> bottom = f
                null -> Unit
            }
            return ModelHitMask(left, bottom, right, top)
        }
    }
}

/** Two local sizes of a registered window surface. Centre and thickness belong to that registration. */
internal class ModelHitBoxes<T : Any>(private val retire: (T)->Unit) : AutoCloseable {
    private class Box<T>(val width: Float,val height: Float,val shape: T) {
        fun matches(w: Float,h: Float)=w==width && h==height
    }
    private var recent: Box<T>?=null
    private var previous: Box<T>?=null

    fun get(width: Float,height: Float,create: ()->T): T {
        val first=recent
        if(first!=null && first.matches(width,height))return first.shape
        val other=previous
        val next=if(other!=null && other.matches(width,height))other else {
            val box=Box(width,height,create())
            if(other!=null)retire(other.shape)
            box
        }
        previous=first
        recent=next
        return next.shape
    }
    fun owns(shape: T)=recent?.shape===shape || previous?.shape===shape
    override fun close() {
        recent?.let {retire(it.shape)}
        previous?.let {retire(it.shape)}
        recent=null
        previous=null
    }
}

/** Local inputs belong to one immutable layout. Always sample all three in Stage space, including
 * on a late layout tick: a parent's motion need not change the member's local transform. */
internal class ModelHitPlaneSample(center: Vector3,geometry: ModelGeometry) {
    val lowerLeft=center+Vector3(-geometry.widthM/2,-geometry.heightM/2,0f)
    val lowerRight=center+Vector3(geometry.widthM/2,-geometry.heightM/2,0f)
    val upperLeft=center+Vector3(-geometry.widthM/2,geometry.heightM/2,0f)
    private var right=Vector3.ZERO
    private var top=Vector3.ZERO
    var origin=Vector3.ZERO;private set
    var u=Vector3.ZERO;private set
    var v=Vector3.ZERO;private set
    private var uu=0f
    private var uv=0f
    private var vv=0f
    private var denominator=0f
    private var inverseU=Vector3.ZERO
    private var inverseV=Vector3.ZERO
    private var normal=Vector3.ZERO
    private var valid=false
    private var prepared=false

    // SDK Vector3.equals uses an epsilon. Even sub-quantum motion must be available to a
    // projection triggered by a different member, a priority change or the next eye bucket.
    private fun Vector3.sameBits(other: Vector3)=x.toRawBits()==other.x.toRawBits() &&
        y.toRawBits()==other.y.toRawBits() && z.toRawBits()==other.z.toRawBits()

    fun update(a: Vector3,b: Vector3,c: Vector3): Boolean {
        if(valid && origin.sameBits(a) && right.sameBits(b) && top.sameBits(c))return true
        origin=a;right=b;top=c
        u=b-a;v=c-a
        uu=dot(u,u);uv=dot(u,v);vv=dot(v,v)
        denominator=uu*vv-uv*uv
        prepared=false
        valid=denominator.isFinite() && denominator>1e-12f && origin.x.isFinite() && origin.y.isFinite() && origin.z.isFinite()
        return valid
    }

    private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
    fun prepareProjection() {
        if(prepared)return
        val cross=Vector3(u.y*v.z-u.z*v.y,u.z*v.x-u.x*v.z,u.x*v.y-u.y*v.x)
        inverseU=(u*vv-v*uv)*(1f/denominator)
        inverseV=(v*uu-u*uv)*(1f/denominator)
        normal=cross*(1f/sqrt(dot(cross,cross)))
        prepared=true
    }
    fun local(p: Vector3): Vector3 {val q=p-origin;return Vector3(dot(q,inverseU)-.5f,dot(q,inverseV)-.5f,dot(q,normal))}
}

/** Real Stage colliders, with higher-priority apertures removed before the platform raycast. */
internal class ModelHitPlanes(private val scene: ImmersiveScene) : AutoCloseable {
    /** Full ordered signature, not a hash. Swap the filled buffer into place only after a successful apply. */
    private class Signature {
        private var words=IntArray(32)
        private var size=0
        val empty get()=size==0
        fun clear() {size=0}
        fun add(value: Int) {
            if(size==words.size)words=words.copyOf(size*2)
            words[size++]=value
        }
        fun addPosition(v: Vector3) {
            add((v.x*100000f).roundToInt());add((v.y*100000f).roundToInt());add((v.z*100000f).roundToInt())
        }
        fun matches(other: Signature?): Boolean {
            if(other==null || size!=other.size)return false
            for(i in 0 until size)if(words[i]!=other.words[i])return false
            return true
        }
    }
    private class Resource(val shapes: List<ShapeResource>,val mesh: MeshResource?=null,val base: ShapeResource?=null): AutoCloseable {
        constructor(shape: ShapeResource,mesh: MeshResource?=null,base: ShapeResource?=null): this(listOf(shape),mesh,base)
        override fun close() {shapes.forEach {it.close()};mesh?.close();base?.takeUnless {value ->shapes.any {it===value}}?.close()}
    }
    // Only the collision children inherit this switch. Never disable a window's visual or capture owner.
    private inner class Carved(private val member: Member) : ModelHitTriangle.Pool<Entity>(
        if (member.key == scene.region.barKey) ShellRegionBarLayout.SURROUND_TRIANGLES else 32
    ) {
        private val group=Entity().also {
            it.enabled=false
            member.entity.addChild(it)
        }
        override fun create(): Entity {
            val leaf=if(reserve.isEmpty())newLeaf()else reserve.removeFirst().also {it.removeFromParent()}
            group.addChild(leaf)
            leafOwners[leaf.getUUID()]=member.entity
            return leaf
        }
        override fun transform(target: Entity,value: ModelHitTriangle.Instance) {
            val half=value.angle/2f
            target.components.set(TransformComponent(member.center+Vector3(value.x,value.y,0f),
                Quat(0f,0f,sin(half),cos(half)),Vector3(value.width,value.height,member.depthM/.001f)))
        }
        override fun enable(target: Entity,enabled: Boolean) {target.enabled=enabled}
        override fun showGroup(enabled: Boolean) {group.enabled=enabled}
        override fun destroy(target: Entity) {
            leafOwners.remove(target.getUUID())
            target.destroy()
        }
        override fun close() {
            super.close()
            group.destroy()
        }
    }
    private class Member(val key: Any,val family: Any,val entity: Entity,val geometry: ()->ModelGeometry?,
        val visible: ()->Boolean,val order: ()->Long,val center: Vector3,val fullShape: ((ModelGeometry)->List<ShapeResource>)?,
        val depthM: Float,val hitMask: (() -> ModelHitMask?)?,val pointerSupport: PointerSupport?,
        val hitPolygons: (() -> List<List<Offset>>)?,val windowBody: Boolean,val foregroundResize: ()->Boolean,
        val cornerCoverage: ((Boolean,Boolean)->Unit)?) {
        val windowFamily=isWindowMotionFamily(family)
        val uuid=entity.getUUID()
        val depthTip=center+Vector3(0f,0f,depthM)
        var signature=Signature()
        var resource: Resource?=null
        var boxes: ModelHitBoxes<Resource>?=null
        var carved: Carved?=null
        var outlines: List<List<Offset>>?=null
        var polygons: List<List<Point>>?=null
        var plane: Plane?=null
    }
    private class Plane(val member: Member,val geometry: ModelGeometry) {
        private val sample=ModelHitPlaneSample(member.center,geometry)
        val origin get()=sample.origin
        val u get()=sample.u
        val v get()=sample.v
        var mask=ModelHitMask.FULL
        var outlines: List<List<Offset>>?=null
        var foregroundResize=false
        var order=0L
        val windowBody=member.windowBody || (member.pointerSupport as? PointerSurface)?.kind==ModelPointerSupport.BODY_MARGIN
        var viewBounds: androidx.compose.ui.geometry.Rect?=null
        var pinned=false
        var eye=Vector3.ZERO
        // Preserve origin + (corner - origin) rounding for the ray extent and every projection.
        var endU=Vector3.ZERO
        var endV=Vector3.ZERO
        fun refresh(): Boolean {
            outlines=member.hitPolygons?.invoke()
            val entity=member.entity
            val a=entity.convertPositionTo(sample.lowerLeft,null)
            val b=entity.convertPositionTo(sample.lowerRight,null)
            val c=entity.convertPositionTo(sample.upperLeft,null)
            mask=member.hitMask?.invoke() ?: ModelHitMask.FULL
            foregroundResize=member.foregroundResize() && !mask.empty
            order=member.order()
            return sample.update(a,b,c)
        }
        fun prepareProjection(viewer: Vector3) {
            sample.prepareProjection()
            eye=sample.local(viewer)
        }

        fun projectedOverlap(receiver: Plane,outline: List<Offset>? = null,
            acrossDepth: Boolean = false): ModelOverlapRegion {
            val a=sample.local(receiver.origin)
            val u=sample.local(receiver.endU)-a
            val v=sample.local(receiver.endV)-a
            val receiverInFront = if (acrossDepth) null else true
            if(mask.full)return ModelOcclusionProjection(eye,a,u,v,.5f,.5f,outline).region(receiverInFront)
            val center=Vector3((mask.left+mask.right-1f)/2f,(mask.bottom+mask.top-1f)/2f,0f)
            return ModelOcclusionProjection(eye-center,a-center,u,v,
                (mask.right-mask.left)/2f,(mask.top-mask.bottom)/2f).region(receiverInFront)
        }
    }
    private val unitRectangle = listOf(listOf(Point(0f,0f),Point(1f,0f),Point(1f,1f),Point(0f,1f)))
    private val members=linkedMapOf<Any,Member>()
    sealed interface PointerSupport
    data class PointerSurface(val window: WindowId,val kind: ModelPointerSupport) : PointerSupport
    private data object ControlMargin : PointerSupport

    /** A passive plane behind an expanded control group. Real targets take precedence at any depth. */
    inner class PointerMargin(parent: Entity, family: Any, visible: () -> Boolean) : AutoCloseable {
        private val plane = Entity()
        private val transform = TransformComponent()
        private var bounds: ModelGeometry? = null
        private val lease: AutoCloseable

        init {
            parent.addChild(plane)
            plane.components.set(transform)
            lease = register(plane, family, plane, { bounds }, {
                scene.host.workspace.inputSource == WorkspaceInputSource.POINTER &&
                    scene.acceptsContentInput && !scene.onboarding.active && visible()
            }, pointerSupport = ControlMargin)
        }

        fun place(center: Vector3, widthM: Float, heightM: Float) {
            val position = Vector3(center.x, center.y, -.001f)
            if (transform.position != position) transform.position = position
            val width = widthM + 2f * POINTER_MARGIN_M
            val height = heightM + 2f * POINTER_MARGIN_M
            if (bounds?.widthM == width && bounds?.heightM == height) return
            // Clipping uses pixel units even on a surface without a raster.
            bounds = ModelGeometry((width * 1000).roundToInt(), (height * 1000).roundToInt(), 1L, width, height)
        }

        override fun close() {
            lease.close()
            plane.destroy()
        }
    }
    private val pointerSupports=mutableMapOf<Entity,PointerSurface>()
    fun pointerSupport(entity: Entity?)=pointerSupports[entity]
    private val retired=ArrayDeque<Pair<Resource,Long>>()
    private val material=PhysicsMaterialResource().also {it.toGlobal()}
    private var previous: Signature?=null
    private var sceneScratch=Signature()
    private var memberScratch=Signature()
    private val instanceScratch=ArrayList<ModelHitTriangle.Instance>()
    private var rayReachM=0f
    fun rayDistance(origin: Vector3)=modelHitRayDistance(origin,rayReachM)
    // Upload/cook only once. Moving apertures instance this convex prism, never upload new meshes.
    private val triangleMesh=ModelRenderTrace.section("ss.hit.prototype_upload") {
        val positions=listOf(.0005f,-.0005f).flatMap {z ->listOf(Vector3(0f,0f,z),Vector3(1f,0f,z),Vector3(0f,1f,z))}
        val indices=listOf(0,1,2,3,5,4,0,3,4,0,4,1,1,4,5,1,5,2,2,5,3,2,3,0)
        MeshResource.createWithMeshModel(MeshModel(positions,indices),name="window-hit-prototype").also {it.toGlobal()}
    }
    private val triangleShape=ShapeResource.createConvexMesh(triangleMesh).also {it.toGlobal()}
    private val leafOwners=mutableMapOf<Long,Entity>()
    // Scene-wide surplus, not a separate reserve for every window and attachment.
    private val reserve=ArrayDeque<Entity>()
    private var closing=false
    fun prepareStep(): Boolean {
        if(closing || reserve.size>=16)return false
        reserve.addLast(newLeaf().also {scene.owner.addChild(it)})
        return true
    }
    private fun newLeaf(): Entity {
        val leaf=Entity()
        try {
            leaf.enabled=false
            leaf.components.set(InteractableComponent())
            leaf.components.set(CollisionComponent(collisionShape=listOf(triangleShape),physicsMaterial=material))
            return leaf
        } catch(error: Exception){leaf.destroy();throw error}
    }
    fun canonical(entity: Entity)=leafOwners[entity.getUUID()]?:entity
    fun canonical(uuid: Long)=leafOwners[uuid]?.getUUID()?:uuid
    fun familyOf(entity: Entity): Any? {
        val owner=canonical(entity)
        return members.values.firstOrNull {it.entity==owner}?.family
    }
    // Native packets already queued at the boundary can still name a disabled leaf or its root.
    // Preserve ownership for held contacts; reject only a fresh lookup against the paused family.
    private var windowsSuspended=false
    fun suspended(entity: Entity): Boolean = windowsSuspended && suspended(canonical(entity.getUUID()))
    fun suspended(canonicalUuid: Long): Boolean = windowsSuspended &&
        members.values.any {it.windowFamily && it.uuid==canonicalUuid}
    private var retryAfter=0L
    var replacements=0L;private set

    // Planar controls share the body's thin hit surface. Hand discovery tolerances belong to
    // proximity sampling; thickening a collider also lifts the native mouse/ray hit off the plane.
    fun register(key: Any,family: Any,entity: Entity,geometry: ()->ModelGeometry?,visible: ()->Boolean,order: ()->Long = {0},
        center: Vector3=Vector3.ZERO,fullShape: ((ModelGeometry)->List<ShapeResource>)?=null,depthM: Float=.001f,
        hitMask: (() -> ModelHitMask?)? = null,pointerSupport: PointerSupport? = null,
        hitPolygons: (() -> List<List<Offset>>)? = null,windowBody: Boolean=false,
        foregroundResize: ()->Boolean = {false},cornerCoverage: ((Boolean,Boolean)->Unit)? = null): AutoCloseable {
        val value=Member(key,family,entity,geometry,visible,order,center,fullShape,depthM,hitMask,pointerSupport,hitPolygons,
            windowBody,foregroundResize,cornerCoverage)
        val replaced=members.put(key,value)
        replaced?.let {pointerSupports.remove(it.entity);remove(it)}
        if(pointerSupport is PointerSurface)pointerSupports[entity]=pointerSupport
        if(!windowsSuspended || !value.windowFamily || replaced?.windowFamily==false)previous?.clear()
        entity.components.set(InteractableComponent())
        return AutoCloseable {
            if(members[key]===value) {
                members.remove(key);pointerSupports.remove(entity);remove(value)
                if(!windowsSuspended || !value.windowFamily)previous?.clear()
            }
        }
    }
    private fun retire(resource: Resource) {retired+=resource to (scene.presentationFrame+2)}
    private fun deactivate(member: Member) {
        member.plane=null
        setShape(member,null)
        member.carved?.hide()
        // Invalidate even a matching quantized aperture. Restoration must project and apply anew.
        member.signature.clear()
    }
    private fun remove(member: Member) {
        deactivate(member)
        member.boxes?.close()
        // Never transfer an assigned leaf to a different owner: queued events still carry its UUID.
        member.carved?.close()
        member.carved=null
    }
    private fun suspendWindows() = ModelRenderTrace.section("ss.hit.suspend_windows") {
        windowsSuspended=true
        ModelRenderTrace.counter("ss.hit.windows_suspended",1L)
        previous?.clear()
        for(member in members.values)if(member.windowFamily)deactivate(member)
    }
    fun tick(viewer: Vector3?) = ModelRenderTrace.section("ss.hit.tick") {update(viewer)}
    private fun update(viewer: Vector3?) {
        ModelRenderTrace.section("ss.hit.retire") {
            while(retired.isNotEmpty() && retired.first().second<=scene.presentationFrame) {
                retired.first().first.close();retired.removeFirst()
            }
        }
        val controlsOnly=scene.scheduler.windowMotionActive
        // Drop old window colliders even during a tracking gap. Reopen only after the first
        // successful full projection; a late attachment runs through the same gate and signature.
        if(controlsOnly && !windowsSuspended)suspendWindows()
        if(viewer==null || !viewer.x.isFinite() || !viewer.y.isFinite() || !viewer.z.isFinite() || java.lang.System.nanoTime()<retryAfter) {
            // A retained registration can lose input while projection is unavailable. Withdrawal
            // needs no eye; invalidate the scene even if it becomes visible again before tracking returns.
            for(member in members.values)if(!member.signature.empty && !member.visible()) {
                deactivate(member)
                previous?.clear()
            }
            return
        }
        var active=0
        for(member in members.values) {
            if(controlsOnly && member.windowFamily)continue // suspendWindows withdrew their planes.
            val g=member.geometry()?.takeIf {member.visible()}
            val plane=if(g==null)null else member.plane?.takeIf {it.geometry===g} ?: Plane(member,g)
            member.plane=plane?.takeIf {it.refresh()}
            if(member.plane!=null)active++ else if(!member.signature.empty)deactivate(member)
        }
        ModelRenderTrace.counter("ss.hit.active_planes",active.toLong())
        val order=scene.inputOrderSnapshot()
        val state=sceneScratch.apply {
            clear()
            add(scene.focused?.let {order.indexOf(it)} ?: -1)
            add(order.hashCode());add(scene.occlusion.priority.revision.hashCode())
            // Ignore sub-pixel tracking noise; no rebuild when geometry, membership and eye are unchanged.
            add((viewer.x/HIT_VIEWER_QUANTUM_M).roundToInt())
            add((viewer.y/HIT_VIEWER_QUANTUM_M).roundToInt())
            add((viewer.z/HIT_VIEWER_QUANTUM_M).roundToInt())
            for(member in members.values) {
                val p=member.plane ?: continue
                add(java.lang.System.identityHashCode(p.member));add(p.order.hashCode())
                add(p.geometry.widthM.toBits());add(p.geometry.heightM.toBits())
                add(p.mask.left.toBits());add(p.mask.bottom.toBits());add(p.mask.right.toBits());add(p.mask.top.toBits())
                add(if(p.foregroundResize)1 else 0)
                add(p.outlines?.size?:-1)
                p.outlines?.forEach {outline ->
                    add(outline.size)
                    outline.forEach {point ->add(point.x.toBits());add(point.y.toBits())}
                }
                addPosition(p.origin);addPosition(p.u);addPosition(p.v)
            }
        }
        if(controlsOnly==windowsSuspended && state.matches(previous))return
        val planes=members.values.mapNotNullTo(ArrayList<Plane>(active)) {it.plane}
        for(plane in planes) {
            plane.endU=plane.origin+plane.u
            plane.endV=plane.origin+plane.v
            plane.pinned=scene.occlusion.priority.isPinned(plane.member.family)
            plane.viewBounds=modelHitViewBounds(viewer,plane.origin,plane.u,plane.v,plane.outlines)
        }
        val priorities=HashMap<Any,Int>()
        val bands=HashMap<Any,Int>()
        var band=0
        order.forEachIndexed {index,family ->
            priorities[family]=index
            if(scene.occlusion.priority.isPinned(family))band++
            bands[family]=band
        }
        val ordinaryPriorities=HashMap<Any,Int>()
        scene.occlusion.priority.snapshot().forEachIndexed {index,family ->ordinaryPriorities[family]=index}
        val containerPolicy = scene.occlusion.containerPolicy
        val widgetMenuFamilies: Set<WindowId> = if(controlsOnly) emptySet() else
            scene.host.registry.windows.value.values.mapNotNullTo(hashSetOf()) { if(it.widgetMenu!=null)it.windowId else null }
        // Pointer support receives clipping without taking hits from other surfaces.
        val occluders=planes.filter {it.member.pointerSupport==null && (it.mask.full || it.foregroundResize || it.windowBody && !it.mask.empty)}
        val focusedOverlaps=mutableMapOf<WindowId,Boolean>()
        val projectionSources = if (planes.any { it.member.pointerSupport == ControlMargin })
            planes.filter { it.member.pointerSupport != ControlMargin } else occluders
        projectionSources.forEach {it.prepareProjection(viewer)}
        // The three Stage points don't determine the owner's frame or the member's Z scale.
        // Keep sampling both on a changed signature, never per pointer packet.
        rayReachM=planes.maxOfOrNull {plane ->
            val a=scene.owner.convertPositionFrom(plane.origin,null)
            val u=scene.owner.convertPositionFrom(plane.endU,null)-a
            val v=scene.owner.convertPositionFrom(plane.endV,null)-a
            val member=plane.member
            val centre=member.entity.convertPositionTo(member.center,scene.owner)
            val depth=member.entity.convertPositionTo(member.depthTip,scene.owner)-centre
            modelHitRayReach(a,u,v,sqrt(depth.x*depth.x+depth.y*depth.y+depth.z*depth.z))
        }?:0f
        try {
        for(receiver in planes) {
            val member=receiver.member
            if(member.outlines!==receiver.outlines) {
                member.outlines=receiver.outlines
                member.polygons=receiver.outlines?.map {outline ->outline.map {Point(it.x,it.y)}}
            }
            val original=member.polygons ?: unitRectangle
            var pieces=original
            val margin = member.pointerSupport == ControlMargin
            for(source in if (margin) projectionSources else occluders) {
                if(source===receiver)continue
                val sourceBounds=source.viewBounds
                val receiverBounds=receiver.viewBounds
                if(sourceBounds!=null && receiverBounds!=null && !sourceBounds.overlaps(receiverBounds))continue
                if (margin) {
                    // The rail and operation raster reserve space for their largest layout.
                    // Only their active faces should cut holes in the surrounding blank area.
                    val faces = when (source.member.key) {
                        ShellNavigationBar.UTILITY_RAIL_KEY, ShellNavigationBar.OPERATION_KEY -> source.outlines
                        else -> null
                    }
                    pieces = subtractSource(pieces, source, receiver, faces, acrossDepth = true)
                    if (pieces.isEmpty()) break
                    continue
                }
                // Card overlap uses the visible deck order. Carving siblings here changes the
                // native hover identity as the preview rises and exposes another card's corner.
                if(receiver.member.key is NavigationCardKey && source.member.key is NavigationCardKey)continue
                val cornerPriority=pointerResizeHitPriority(source.foregroundResize,source.windowBody,
                    receiver.foregroundResize,receiver.windowBody)
                if(!source.mask.full && cornerPriority==null)continue
                val sourceFamily=source.member.family;val receiverFamily=receiver.member.family
                if(containerPolicy?.freeWindowPrecedesMember(receiverFamily, sourceFamily)==true)continue
                val freeWindowPriority=containerPolicy?.freeWindowPrecedesMember(sourceFamily, receiverFamily)==true
                val navigationOverlap=sourceFamily!=receiverFamily &&
                    (sourceFamily==ShellNavigationBar.Window || receiverFamily==ShellNavigationBar.Window) &&
                    sourceFamily in priorities && receiverFamily in priorities
                if(source.outlines!=null && !navigationOverlap && !freeWindowPriority)continue
                // Placement tools and widget business leaves are physical spatial accessories.
                // Focus promotion must not carve a hole in a physically nearer navigation/body surface.
                if (placementAccessoryUsesPhysicalHits(source.member.key, receiver.member.key,
                        source.pinned, receiver.pinned,
                        sourceFamily in widgetMenuFamilies, receiverFamily in widgetMenuFamilies)) continue
                val pinCrossing=source.pinned || receiver.pinned || bands[sourceFamily]!=bands[receiverFamily]
                if(cornerPriority!=null && !freeWindowPriority) {
                    val corner=if(cornerPriority)sourceFamily else receiverFamily
                    val body=if(cornerPriority)receiverFamily else sourceFamily
                    val above=corner==body || (priorities[corner] ?: -1) >= (priorities[body] ?: -1)
                    val localMembers=containerPolicy?.usesLocalWindowLayers==true &&
                        corner in containerPolicy.members && body in containerPolicy.members
                    val wins=pointerCornerAboveBody(above,corner==scene.focused,
                        !pinCrossing && !localMembers && containerPolicy?.sameGroup(corner,body)!=true) {
                        corner is WindowId && body is WindowId && focusedOverlaps.getOrPut(body) {scene.overlaps(corner,body)}
                    }
                    if(wins!=cornerPriority)continue
                }
                val acrossDepth=freeWindowPriority || cornerPriority!=null
                val high = acrossDepth || (if(navigationOverlap) {
                    priorities.getValue(sourceFamily) > priorities.getValue(receiverFamily)
                } else {
                    containerPolicy?.controlHitPriority(sourceFamily, receiverFamily) ?: when {
                        sourceFamily == receiverFamily -> source.order > receiver.order
                        pinCrossing || containerPolicy?.sameGroup(sourceFamily, receiverFamily) == true -> (priorities[sourceFamily] ?: -1) > (priorities[receiverFamily] ?: -1)
                        else -> (ordinaryPriorities[sourceFamily] ?: -1) > (ordinaryPriorities[receiverFamily] ?: -1)
                    }
                })
                if(!high)continue
                val outlines=if(navigationOverlap && source.member.key is NavigationCardKey)
                    NavigationCardGeometry.hitOutlines else source.outlines
                pieces = subtractSource(pieces, source, receiver, outlines, acrossDepth)
                if(pieces.isEmpty())break
            }
            val clipped = if(receiver.mask.full)pieces else pieces.mapNotNull {clipRect(it,receiver.mask)}
            apply(receiver,clipped,clipped===original)
        }
        sceneScratch=previous?:Signature()
        previous=state
        if(windowsSuspended && !controlsOnly) {
            windowsSuspended=false
            ModelRenderTrace.counter("ss.hit.windows_suspended",0L)
        }
        } catch(error: Exception) {
            if(windowsSuspended && !controlsOnly)suspendWindows()
            previous=null;retryAfter=java.lang.System.nanoTime()+1_000_000_000L
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "model_hit_geometry",result="failed",fields=mapOf("reason" to error.javaClass.simpleName))
        } finally {
            for(source in projectionSources)source.eye=Vector3.ZERO
        }
    }
    private fun subtractSource(pieces: List<List<Point>>, source: Plane, receiver: Plane,
        outlines: List<List<Offset>>?, acrossDepth: Boolean): List<List<Point>> {
        if (outlines == null) {
            val region = source.projectedOverlap(receiver, acrossDepth = acrossDepth)
            if (region === ModelOverlapRegion.FULL && receiver.outlines == null) return emptyList()
            return subtractProjected(pieces, region)
        }
        var remaining = pieces
        for (outline in outlines) {
            remaining = subtractProjected(remaining, source.projectedOverlap(receiver, outline, acrossDepth))
            if (remaining.isEmpty()) break
        }
        return remaining
    }

    private fun subtractProjected(pieces: List<List<Point>>,region: ModelOverlapRegion): List<List<Point>> {
        if(region.area<=.000001f)return pieces
        val vertices=region.vertices
        val cut=List(vertices.size/2) {i ->Point(vertices[i*2],vertices[i*2+1])}
        // A cut through empty space between controls must not split their hit surfaces
        // along the infinite extensions of its edges.
        var result: ArrayList<List<Point>>?=null
        for(i in pieces.indices) {
            val polygon=pieces[i]
            if(separated(polygon,cut)) {
                result?.add(polygon)
                continue
            }
            if(result==null) {
                result=ArrayList(pieces.size)
                for(j in 0 until i)result.add(pieces[j])
            }
            subtract(polygon,cut,result)
        }
        return result ?: pieces
    }
    private fun separated(polygon: List<Point>,cut: List<Point>): Boolean {
        // Projected cut vertices are CCW. A polygon entirely outside one half-plane
        // is disjoint regardless of the polygon's own winding.
        for(i in cut.indices) {
            val a=cut[i];val b=cut[(i+1)%cut.size]
            val dx=b.x-a.x;val dy=b.y-a.y
            if(polygon.all {dx*(it.y-a.y)-dy*(it.x-a.x)<0f})return true
        }
        return false
    }
    /** A convex subtraction partitions only the remaining inside part; outside pieces never overlap. */
    private fun subtract(polygon: List<Point>,cut: List<Point>,result: MutableList<List<Point>>) {
        var inside=polygon
        for(i in cut.indices) {
            val a=cut[i];val b=cut[(i+1)%cut.size]
            val outside=clip(inside,a,b,false)
            if(area(outside)>.0000001f)result+=outside
            inside=clip(inside,a,b,true)
            if(inside.size<3)break
        }
    }
    private fun clip(input: List<Point>,a: Point,b: Point,inside: Boolean): List<Point> {
        if(input.size<3)return emptyList()
        fun side(p: Point)=((b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x))*(if(inside)1f else -1f)
        val output=mutableListOf<Point>()
        var p=input.last();var d=side(p)
        for(q in input) {
            val e=side(q)
            if((d>=0)!=(e>=0)) {val t=d/(d-e);output+=Point(p.x+(q.x-p.x)*t,p.y+(q.y-p.y)*t)}
            if(e>=0)output+=q
            p=q;d=e
        }
        return output
    }
    private fun area(p: List<Point>): Float=abs(p.indices.sumOf {i ->
        val a=p[i];val b=p[(i+1)%p.size];(a.x*b.y-a.y*b.x).toDouble()
    }.toFloat())/2
    /** Fast axis-aligned clip of one normalized polygon; no per-pixel mask or collision query. */
    private fun clipRect(polygon: List<Point>,mask: ModelHitMask): List<Point>? {
        if(mask.empty || polygon.size<3)return null
        var p=polygon
        p=clipAxis(p,mask.left,true,true)
        p=clipAxis(p,mask.right,true,false)
        p=clipAxis(p,mask.bottom,false,true)
        p=clipAxis(p,mask.top,false,false)
        return p.takeIf {it.size>=3 && area(it)>.0000001f}
    }
    private fun clipAxis(input: List<Point>,value: Float,xAxis: Boolean,keepGreater: Boolean): List<Point> {
        if(input.isEmpty())return emptyList()
        fun inside(p: Point)=if(xAxis) if(keepGreater)p.x>=value else p.x<=value
            else if(keepGreater)p.y>=value else p.y<=value
        fun cross(a: Point,b: Point): Point {
            val da=if(xAxis)a.x-value else a.y-value
            val db=if(xAxis)b.x-value else b.y-value
            val t=if(da==db)0f else da/(da-db)
            return Point(a.x+(b.x-a.x)*t,a.y+(b.y-a.y)*t)
        }
        val output=mutableListOf<Point>()
        var previous=input.last();var previousInside=inside(previous)
        for(current in input) {
            val currentInside=inside(current)
            if(previousInside!=currentInside)output+=cross(previous,current)
            if(currentInside)output+=current
            previous=current;previousInside=currentInside
        }
        return output
    }
    private fun apply(plane: Plane,pieces: List<List<Point>>,uncut: Boolean) {
        val member=plane.member;val g=plane.geometry
        val signature=memberScratch.apply {
            clear()
            add(g.widthM.toBits());add(g.heightM.toBits())
            add(plane.mask.left.toBits());add(plane.mask.bottom.toBits())
            add(plane.mask.right.toBits());add(plane.mask.top.toBits())
            pieces.forEach {polygon ->add(polygon.size);polygon.forEach {add((it.x*g.widthPx*4).roundToInt());add((it.y*g.heightPx*4).roundToInt())}}
        }
        if(signature.matches(member.signature))return
        val full=plane.outlines==null && pieces.size==1 && pieces[0].size==4 && area(pieces[0])>.999999f
        member.cornerCoverage?.invoke(pieces.isNotEmpty(),full)
        // The fixed rounded faces are convex just like navigation cards. Only the
        // intact silhouette uses a single hull; animated or carved faces stay instanced.
        val next=when {
            pieces.isEmpty() -> null
            full -> box(member,g)
            uncut && pieces.size==1 && (member.key==ShellNavigationBar.SHORTCUTS_KEY || scene.region.ownsKey(member.key)) -> {
                val outline=pieces.single().distinct().asReversed()
                convexFace(outline.size,member.depthM) {i,z ->
                    val p=outline[i]
                    Vector3((p.x-.5f)*g.widthM,(p.y-.5f)*g.heightM,z)
                }
            }
            else -> null
        }
        if(next==null && pieces.isNotEmpty())instances(member,g,pieces)
        else member.carved?.hide()
        setShape(member,next)
        memberScratch=member.signature
        member.signature=signature;replacements++
        ModelRenderTrace.counter("ss.hit.replacements",replacements)
    }
    private fun setShape(member: Member,next: Resource?) {
        val old=member.resource
        if(old===next)return
        if(next==null)member.entity.components.remove(CollisionComponent::class.java)
        else {
            val collision=member.entity.components.get<CollisionComponent>()
            if(collision==null)member.entity.components.set(CollisionComponent(collisionShape=next.shapes,physicsMaterial=material))
            else ModelRenderTrace.section("ss.hit.replace") {collision.collisionShape=next.shapes}
        }
        member.resource=next
        if(old!=null && member.boxes?.owns(old)!=true)retire(old)
    }
    private fun box(member: Member,g: ModelGeometry): Resource {
        member.fullShape?.let {return Resource(it(g).onEach {shape ->shape.toGlobal()})}
        if(member.key is NavigationCardKey)return navigationCardShape(g,member.depthM)
        if(!member.windowFamily)return createBox(member,g)
        val boxes=member.boxes?:ModelHitBoxes<Resource>(::retire).also {member.boxes=it}
        return boxes.get(g.widthM,g.heightM) {createBox(member,g)}
    }
    private fun createBox(member: Member,g: ModelGeometry): Resource {
        val base=ModelRenderTrace.section("ss.hit.box_create") {ShapeResource.createBox(Vector3(g.widthM,g.heightM,member.depthM)).also {it.toGlobal()}}
        if(member.center==Vector3.ZERO)return Resource(base)
        return try {Resource(base.offsetByTranslation(member.center).also {it.toGlobal()},base=base)}
            catch(error: Exception){base.close();throw error}
    }
    private fun navigationCardShape(geometry: ModelGeometry,depth: Float): Resource {
        val outline=NavigationCardGeometry.collisionOutline
        val widthScale=geometry.widthM/NavigationCardGeometry.CardWidth
        val heightScale=geometry.heightM/NavigationCardGeometry.CardHeight
        return convexFace(outline.size,depth) {i,z ->Vector3(outline[i].x*widthScale,outline[i].y*heightScale,z)}
    }
    private inline fun convexFace(count: Int,depth: Float,point: (Int, Float)->Vector3): Resource {
        val positions=List(count*2) {i ->point(i%count,if(i<count)depth/2f else -depth/2f)}
        val indices=buildList {
            for(i in 1 until count-1) {
                addAll(listOf(0,i,i+1,count,count+i+1,count+i))
            }
            for(i in 0 until count) {
                val next=(i+1)%count
                addAll(listOf(i,count+i,count+next,i,count+next,next))
            }
        }
        val mesh=MeshResource.createWithMeshModel(MeshModel(positions,indices),name="rounded-face-hit").also {it.toGlobal()}
        return try {Resource(ShapeResource.createConvexMesh(mesh).also {it.toGlobal()},mesh)}
        catch(error: Exception) {mesh.close();throw error}
    }
    private fun instances(member: Member,g: ModelGeometry,pieces: List<List<Point>>) = ModelRenderTrace.section("ss.hit.instances") {
        try {
            for(polygon in pieces)ModelHitTriangle.appendFan(polygon,g.widthM,g.heightM,instanceScratch)
            if(instanceScratch.isEmpty())member.carved?.hide()
            else {
                val carved=member.carved?:Carved(member).also {member.carved=it}
                carved.apply(instanceScratch)
            }
            ModelRenderTrace.counter("ss.hit.instances",instanceScratch.size.toLong())
        } finally {instanceScratch.clear()}
    }
    override fun close() {
        closing=true
        rayReachM=0f
        members.values.forEach(::remove)
        reserve.forEach {it.destroy()};reserve.clear()
        members.clear();pointerSupports.clear();retired.forEach {it.first.close()};retired.clear();triangleShape.close();triangleMesh.close();leafOwners.clear();material.close();previous=null
    }
}
