package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import com.zkwz.spatialstudio.runtime.api.WindowId
import androidx.compose.ui.geometry.Offset
import kotlin.math.*

/** Radius in the Stage owner frame enclosing the full rectangle and its collision thickness. */
internal fun placementAccessoryUsesPhysicalHits(source: Any, receiver: Any, sourcePinned: Boolean, receiverPinned: Boolean,
    sourceWidgetMenu: Boolean = false, receiverWidgetMenu: Boolean = false): Boolean =
    (source is ModelPlacementToolbarKey || receiver is ModelPlacementToolbarKey || sourceWidgetMenu || receiverWidgetMenu) &&
        !sourcePinned && !receiverPinned

internal fun modelHitRayReach(origin: Vector3,u: Vector3,v: Vector3,depthM: Float): Float =
    listOf(origin,origin+u,origin+v,origin+u+v).maxOf {sqrt(it.x*it.x+it.y*it.y+it.z*it.z)}+depthM

/** Triangle inequality covers every registered corner from the current, possibly moved, eye. */
internal fun modelHitRayDistance(origin: Vector3,reachM: Float): Float =
    sqrt(origin.x*origin.x+origin.y*origin.y+origin.z*origin.z)+reachM+HIT_VIEWER_QUANTUM_M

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

/** Real Stage colliders, with higher-priority apertures removed before the platform raycast. */
internal class ModelHitPlanes(private val scene: ImmersiveScene) : AutoCloseable {
    private data class Point(val x: Float,val y: Float)
    /** Full ordered signature, not a hash. Swap the filled buffer into place only after a successful apply. */
    private class Signature {
        private var words=IntArray(32)
        private var size=0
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
    private class Member(val key: Any,val family: Any,val entity: Entity,val geometry: ()->ModelGeometry?,
        val visible: ()->Boolean,val order: ()->Long,val center: Vector3,val fullShape: ((ModelGeometry)->List<ShapeResource>)?,
        val depthM: Float,val hitMask: (() -> ModelHitMask?)?,val pointerSupport: ModelPointerSupport?,
        val hitPolygons: (() -> List<List<Offset>>)?,val windowBody: Boolean,val foregroundResize: ()->Boolean,
        val cornerCoverage: ((Boolean,Boolean)->Unit)?) {
        var signature: Signature?=null
        var resource: Resource?=null
        val leaves=mutableListOf<Entity>()
    }
    private class Plane(val member: Member,val geometry: ModelGeometry,val origin: Vector3,val u: Vector3,val v: Vector3,
        val mask: ModelHitMask,val outlines: List<List<Offset>>?) {
        val foregroundResize=member.foregroundResize() && !mask.empty
        val windowBody=member.windowBody || member.pointerSupport==ModelPointerSupport.BODY_MARGIN
        private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
        private val denominator=dot(u,u)*dot(v,v)-dot(u,v)*dot(u,v)
        val valid=denominator.isFinite() && denominator>1e-12f && origin.x.isFinite() && origin.y.isFinite() && origin.z.isFinite()
        private var inverseU=Vector3.ZERO
        private var inverseV=Vector3.ZERO
        private var normal=Vector3.ZERO
        // Only valid occluders on a changed frame need the aperture's inverse and normal.
        fun prepareProjection() {
            val cross=Vector3(u.y*v.z-u.z*v.y,u.z*v.x-u.x*v.z,u.x*v.y-u.y*v.x)
            inverseU=(u*dot(v,v)-v*dot(u,v))*(1f/denominator)
            inverseV=(v*dot(u,u)-u*dot(u,v))*(1f/denominator)
            normal=cross*(1f/sqrt(dot(cross,cross)))
        }
        fun local(p: Vector3): Vector3 {val q=p-origin;return Vector3(dot(q,inverseU)-.5f,dot(q,inverseV)-.5f,dot(q,normal))}

        fun projectedOverlap(receiver: Plane,viewer: Vector3,outline: List<Offset>? = null,
            acrossDepth: Boolean = false): ModelOverlapRegion {
            val a=local(receiver.origin)
            val u=local(receiver.origin+receiver.u)-a
            val v=local(receiver.origin+receiver.v)-a
            val eye=local(viewer)
            val receiverInFront = if (acrossDepth) null else true
            if(mask.full)return ModelOcclusionProjection(eye,a,u,v,.5f,.5f,outline).region(receiverInFront)
            val center=Vector3((mask.left+mask.right-1f)/2f,(mask.bottom+mask.top-1f)/2f,0f)
            return ModelOcclusionProjection(eye-center,a-center,u,v,
                (mask.right-mask.left)/2f,(mask.top-mask.bottom)/2f).region(receiverInFront)
        }
    }
    private val members=linkedMapOf<Any,Member>()
    data class PointerSurface(val window: WindowId,val kind: ModelPointerSupport)
    private val pointerSupports=mutableMapOf<Entity,PointerSurface>()
    fun pointerSupport(entity: Entity?)=pointerSupports[entity]
    private val retired=ArrayDeque<Pair<Resource,Long>>()
    private val material=PhysicsMaterialResource().also {it.toGlobal()}
    private var previous: Signature?=null
    private var sceneScratch=Signature()
    private var memberScratch=Signature()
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
            leaf.components.set(TransformComponent())
            leaf.components.set(InteractableComponent())
            leaf.components.set(CollisionComponent(collisionShape=listOf(triangleShape),physicsMaterial=material))
            return leaf
        } catch(error: Exception){leaf.destroy();throw error}
    }
    fun canonical(entity: Entity)=leafOwners[entity.getUUID()]?:entity
    fun canonical(uuid: Long)=leafOwners[uuid]?.getUUID()?:uuid
    fun familyOf(entity: Entity): Any? = members.values.firstOrNull { it.entity == canonical(entity) }?.family
    private var retryAfter=0L
    var replacements=0L;private set

    // Planar controls share the body's thin hit surface. Hand discovery tolerances belong to
    // proximity sampling; thickening a collider also lifts the native mouse/ray hit off the plane.
    fun register(key: Any,family: Any,entity: Entity,geometry: ()->ModelGeometry?,visible: ()->Boolean,order: ()->Long = {0},
        center: Vector3=Vector3.ZERO,fullShape: ((ModelGeometry)->List<ShapeResource>)?=null,depthM: Float=.001f,
        hitMask: (() -> ModelHitMask?)? = null,pointerSupport: PointerSurface? = null,
        hitPolygons: (() -> List<List<Offset>>)? = null,windowBody: Boolean=false,
        foregroundResize: ()->Boolean = {false},cornerCoverage: ((Boolean,Boolean)->Unit)? = null): AutoCloseable {
        val value=Member(key,family,entity,geometry,visible,order,center,fullShape,depthM,hitMask,pointerSupport?.kind,hitPolygons,
            windowBody,foregroundResize,cornerCoverage)
        members.put(key,value)?.let {pointerSupports.remove(it.entity);remove(it)}
        if(pointerSupport!=null)pointerSupports[entity]=pointerSupport
        previous=null
        entity.components.set(InteractableComponent())
        return AutoCloseable {
            if(members[key]===value) {
                members.remove(key);pointerSupports.remove(entity);remove(value);previous=null
            }
        }
    }
    private fun remove(member: Member) {
        member.entity.components.remove(CollisionComponent::class.java)
        // Once assigned, a leaf's input identity stays with this member until destruction.
        // Reassigning a retired leaf to another family could misroute delayed platform events.
        member.leaves.forEach {leaf ->leafOwners.remove(leaf.getUUID());leaf.enabled=false;leaf.destroy()}
        member.leaves.clear()
        member.resource?.let {retired+=it to (scene.presentationFrame+2)}
        member.resource=null;member.signature=null
    }
    fun tick(viewer: Vector3?) = ModelRenderTrace.section("ss.hit.tick") {update(viewer)}
    private fun update(viewer: Vector3?) {
        ModelRenderTrace.section("ss.hit.retire") {
            while(retired.isNotEmpty() && retired.first().second<=scene.presentationFrame) {
                retired.first().first.close();retired.removeFirst()
            }
        }
        if(viewer==null || !viewer.x.isFinite() || !viewer.y.isFinite() || !viewer.z.isFinite() || java.lang.System.nanoTime()<retryAfter)return
        val planes=members.values.mapNotNull {member ->
            val g=member.geometry()?.takeIf {member.visible()}
            val outlines=if(g!=null)member.hitPolygons?.invoke()else null
            if(g==null) {if(member.signature!=null)remove(member);null}
            else {
                val a=member.entity.convertPositionTo(member.center+Vector3(-g.widthM/2,-g.heightM/2,0f),null)
                val b=member.entity.convertPositionTo(member.center+Vector3(g.widthM/2,-g.heightM/2,0f),null)
                val c=member.entity.convertPositionTo(member.center+Vector3(-g.widthM/2,g.heightM/2,0f),null)
                val mask=member.hitMask?.invoke() ?: ModelHitMask.FULL
                Plane(member,g,a,b-a,c-a,mask,outlines).takeIf {it.valid}.also {if(it==null && member.signature!=null)remove(member)}
            }
        }
        ModelRenderTrace.counter("ss.hit.active_planes",planes.size.toLong())
        val order=scene.inputOrderSnapshot()
        val state=sceneScratch.apply {
            clear()
            add(scene.focused?.let {order.indexOf(it)} ?: -1)
            add(order.hashCode());add(scene.occlusion.priority.revision.hashCode())
            // Ignore sub-pixel tracking noise; no rebuild when geometry, membership and eye are unchanged.
            add((viewer.x/HIT_VIEWER_QUANTUM_M).roundToInt())
            add((viewer.y/HIT_VIEWER_QUANTUM_M).roundToInt())
            add((viewer.z/HIT_VIEWER_QUANTUM_M).roundToInt())
            planes.forEach {p ->
                add(java.lang.System.identityHashCode(p.member));add(p.member.order().hashCode())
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
        if(state.matches(previous))return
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
        val widgetMenuFamilies = scene.host.registry.windows.value.values.filter { it.widgetMenu != null }
            .mapTo(hashSetOf()) { it.windowId }
        // Pointer support receives clipping without taking hits from other surfaces.
        val occluders=planes.filter {it.member.pointerSupport==null && (it.mask.full || it.foregroundResize || it.windowBody && !it.mask.empty)}
        val focusedOverlaps=mutableMapOf<WindowId,Boolean>()
        occluders.forEach {it.prepareProjection()}
        // Geometry is already being sampled for the real collision leaves. Cache only its reach;
        // pointer packets do not enumerate windows or rebuild the clipping/collision resources.
        rayReachM=planes.maxOfOrNull {plane ->
            val a=scene.owner.convertPositionFrom(plane.origin,null)
            val u=scene.owner.convertPositionFrom(plane.origin+plane.u,null)-a
            val v=scene.owner.convertPositionFrom(plane.origin+plane.v,null)-a
            val member=plane.member
            val centre=member.entity.convertPositionTo(member.center,scene.owner)
            val depth=member.entity.convertPositionTo(member.center+Vector3(0f,0f,member.depthM),scene.owner)-centre
            modelHitRayReach(a,u,v,sqrt(depth.x*depth.x+depth.y*depth.y+depth.z*depth.z))
        }?:0f
        try {
        for(receiver in planes) {
            var pieces=receiver.outlines?.map {outline ->outline.map {Point(it.x,it.y)}}
                ?:listOf(listOf(Point(0f,0f),Point(1f,0f),Point(1f,1f),Point(0f,1f)))
            for(source in occluders) {
                if(source===receiver)continue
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
                        scene.occlusion.priority.isPinned(sourceFamily), scene.occlusion.priority.isPinned(receiverFamily),
                        sourceFamily in widgetMenuFamilies, receiverFamily in widgetMenuFamilies)) continue
                val pinCrossing=scene.occlusion.priority.isPinned(sourceFamily) || scene.occlusion.priority.isPinned(receiverFamily) || bands[sourceFamily]!=bands[receiverFamily]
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
                        sourceFamily == receiverFamily -> source.member.order() > receiver.member.order()
                        pinCrossing || containerPolicy?.sameGroup(sourceFamily, receiverFamily) == true -> (priorities[sourceFamily] ?: -1) > (priorities[receiverFamily] ?: -1)
                        else -> (ordinaryPriorities[sourceFamily] ?: -1) > (ordinaryPriorities[receiverFamily] ?: -1)
                    }
                })
                if(!high)continue
                val outlines=if(navigationOverlap && source.member.key is NavigationCardKey)
                    NavigationCardGeometry.hitOutlines else source.outlines
                if(outlines==null) {
                    pieces=subtractProjected(pieces,source.projectedOverlap(receiver,viewer,acrossDepth=acrossDepth))
                } else for(outline in outlines) {
                    pieces=subtractProjected(pieces,source.projectedOverlap(receiver,viewer,outline,acrossDepth=acrossDepth))
                    if(pieces.isEmpty())break
                }
                if(pieces.isEmpty())break
            }
            val clipped = if(receiver.mask.full)pieces else pieces.mapNotNull {clipRect(it,receiver.mask)}
            apply(receiver,clipped)
        }
        sceneScratch=previous?:Signature()
        previous=state
        } catch(error: Exception) {
            previous=null;retryAfter=java.lang.System.nanoTime()+1_000_000_000L
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "model_hit_geometry",result="failed",fields=mapOf("reason" to error.javaClass.simpleName))
        }
    }
    private fun subtractProjected(pieces: List<List<Point>>,region: ModelOverlapRegion): List<List<Point>> {
        if(region.area<=.000001f)return pieces
        val vertices=region.vertices
        val cut=List(vertices.size/2) {i ->Point(vertices[i*2],vertices[i*2+1])}
        return pieces.flatMap {subtract(it,cut)}
    }
    /** A convex subtraction partitions only the remaining inside part; outside pieces never overlap. */
    private fun subtract(polygon: List<Point>,cut: List<Point>): List<List<Point>> {
        var inside=polygon
        val result=mutableListOf<List<Point>>()
        for(i in cut.indices) {
            val a=cut[i];val b=cut[(i+1)%cut.size]
            val outside=clip(inside,a,b,false)
            if(area(outside)>.0000001f)result+=outside
            inside=clip(inside,a,b,true)
            if(inside.size<3)break
        }
        return result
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
    private fun apply(plane: Plane,pieces: List<List<Point>>) {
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
        val next=if(pieces.isEmpty())null else if(full)box(member,g)
            else null
        if(!full && pieces.isNotEmpty())instances(member,g,pieces)
        else member.leaves.forEach {it.enabled=false}
        if(next==null)member.entity.components.remove(CollisionComponent::class.java)
        else {
            val collision=member.entity.components.get<CollisionComponent>()
            if(collision==null)member.entity.components.set(CollisionComponent(collisionShape=next.shapes,physicsMaterial=material))
            else ModelRenderTrace.section("ss.hit.replace") {collision.collisionShape=next.shapes}
        }
        member.resource?.let {retired+=it to (scene.presentationFrame+2)}
        memberScratch=member.signature?:Signature()
        member.resource=next;member.signature=signature;replacements++
        ModelRenderTrace.counter("ss.hit.replacements",replacements)
    }
    private fun box(member: Member,g: ModelGeometry): Resource {
        member.fullShape?.let {return Resource(it(g).onEach {shape ->shape.toGlobal()})}
        if(member.key is NavigationCardKey)return navigationCardShape(g,member.depthM)
        val base=ModelRenderTrace.section("ss.hit.box_create") {ShapeResource.createBox(Vector3(g.widthM,g.heightM,member.depthM)).also {it.toGlobal()}}
        if(member.center==Vector3.ZERO)return Resource(base)
        return try {Resource(base.offsetByTranslation(member.center).also {it.toGlobal()},base=base)}
            catch(error: Exception){base.close();throw error}
    }
    private fun navigationCardShape(geometry: ModelGeometry,depth: Float): Resource {
        val outline=NavigationCardGeometry.collisionOutline
        val widthScale=geometry.widthM/NavigationCardGeometry.CardWidth
        val heightScale=geometry.heightM/NavigationCardGeometry.CardHeight
        val positions=listOf(depth/2f,-depth/2f).flatMap {z ->
            outline.map {Vector3(it.x*widthScale,it.y*heightScale,z)}
        }
        val count=outline.size
        val indices=buildList {
            for(i in 1 until count-1) {
                addAll(listOf(0,i,i+1,count,count+i+1,count+i))
            }
            for(i in outline.indices) {
                val next=(i+1)%count
                addAll(listOf(i,count+i,count+next,i,count+next,next))
            }
        }
        val mesh=MeshResource.createWithMeshModel(MeshModel(positions,indices),name="navigation-card-hit").also {it.toGlobal()}
        return try {Resource(ShapeResource.createConvexMesh(mesh).also {it.toGlobal()},mesh)}
        catch(error: Exception) {mesh.close();throw error}
    }
    private fun instances(member: Member,g: ModelGeometry,pieces: List<List<Point>>) = ModelRenderTrace.section("ss.hit.instances") {
        val instances=pieces.flatMap {polygon ->
            val p=polygon.map {ModelHitTriangle.Point((it.x-.5f)*g.widthM,(it.y-.5f)*g.heightM)}
            (1 until p.size-1).flatMap {i ->ModelHitTriangle.partition(p[0],p[i],p[i+1])}
        }
        while(member.leaves.size<instances.size) {
            val leaf=if(reserve.isEmpty())newLeaf()else reserve.removeFirst().also {it.removeFromParent()}
            member.entity.addChild(leaf)
            member.leaves+=leaf;leafOwners[leaf.getUUID()]=member.entity
        }
        member.leaves.forEachIndexed {index,leaf ->
            val value=instances.getOrNull(index)
            if(value==null)leaf.enabled=false
            else {
                val half=value.angle/2f
                // One atomic transform update per reused collider; no shape/resource replacement.
                leaf.components.set(TransformComponent(member.center+Vector3(value.x,value.y,0f),
                    Quat(0f,0f,sin(half),cos(half)),Vector3(value.width,value.height,member.depthM/.001f)))
                leaf.enabled=true
            }
        }
        ModelRenderTrace.counter("ss.hit.instances",instances.size.toLong())
    }
    override fun close() {
        closing=true
        rayReachM=0f
        members.values.forEach(::remove)
        reserve.forEach {it.destroy()};reserve.clear()
        members.clear();pointerSupports.clear();retired.forEach {it.first.close()};retired.clear();triangleShape.close();triangleMesh.close();leafOwners.clear();material.close();previous=null
    }
}
