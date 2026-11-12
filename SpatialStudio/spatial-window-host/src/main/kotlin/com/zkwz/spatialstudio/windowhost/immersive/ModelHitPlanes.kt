package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.*
import com.pico.spatial.core.ecs.resource.*
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import kotlin.math.*

/** Real Stage colliders, with higher-priority apertures removed before the platform raycast. */
internal class ModelHitPlanes(private val scene: ImmersiveScene) : AutoCloseable {
    private data class Point(val x: Float,val y: Float)
    private class Resource(val shapes: List<ShapeResource>,val mesh: MeshResource?=null,val base: ShapeResource?=null): AutoCloseable {
        constructor(shape: ShapeResource,mesh: MeshResource?=null,base: ShapeResource?=null): this(listOf(shape),mesh,base)
        override fun close() {shapes.forEach {it.close()};mesh?.close();base?.takeUnless {value ->shapes.any {it===value}}?.close()}
    }
    private class Member(val key: Any,val family: Any,val entity: Entity,val geometry: ()->ModelGeometry?,
        val visible: ()->Boolean,val order: ()->Long,val center: Vector3,val fullShape: ((ModelGeometry)->List<ShapeResource>)?,
        val depthM: Float) {
        var signature: List<Int>?=null
        var resource: Resource?=null
        val leaves=mutableListOf<Entity>()
    }
    private class Plane(val member: Member,val geometry: ModelGeometry,val origin: Vector3,val u: Vector3,val v: Vector3) {
        private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
        private val cross=Vector3(u.y*v.z-u.z*v.y,u.z*v.x-u.x*v.z,u.x*v.y-u.y*v.x)
        private val denominator=dot(u,u)*dot(v,v)-dot(u,v)*dot(u,v)
        val valid=denominator.isFinite() && denominator>1e-12f && listOf(origin.x,origin.y,origin.z).all {it.isFinite()}
        private val inverseU=if(valid)(u*dot(v,v)-v*dot(u,v))*(1f/denominator)else Vector3.ZERO
        private val inverseV=if(valid)(v*dot(u,u)-u*dot(u,v))*(1f/denominator)else Vector3.ZERO
        private val normal=if(valid)cross*(1f/sqrt(dot(cross,cross)))else Vector3.ZERO
        fun local(p: Vector3): Vector3 {val q=p-origin;return Vector3(dot(q,inverseU)-.5f,dot(q,inverseV)-.5f,dot(q,normal))}
    }
    private val members=linkedMapOf<Any,Member>()
    private val retired=mutableListOf<Pair<Resource,Long>>()
    private val material=PhysicsMaterialResource().also {it.toGlobal()}
    private var previous: List<Int>?=null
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
    private var retryAfter=0L
    var replacements=0L;private set

    fun register(key: Any,family: Any,entity: Entity,geometry: ()->ModelGeometry?,visible: ()->Boolean,order: ()->Long = {0},
        center: Vector3=Vector3.ZERO,fullShape: ((ModelGeometry)->List<ShapeResource>)?=null,depthM: Float=.001f): AutoCloseable {
        val value=Member(key,family,entity,geometry,visible,order,center,fullShape,depthM)
        members.put(key,value)?.let(::remove)
        previous=null
        entity.components.set(InteractableComponent())
        return AutoCloseable {if(members[key]===value){members.remove(key);remove(value);previous=null}}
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
        ModelRenderTrace.section("ss.hit.retire") {retired.filter {it.second<=scene.presentationFrame}.toList().forEach {it.first.close();retired.remove(it)}}
        if(viewer==null || !viewer.x.isFinite() || !viewer.y.isFinite() || !viewer.z.isFinite() || java.lang.System.nanoTime()<retryAfter)return
        val planes=members.values.mapNotNull {member ->
            val g=member.geometry()?.takeIf {member.visible()}
            if(g==null) {if(member.signature!=null)remove(member);null}
            else {
                val a=member.entity.convertPositionTo(member.center+Vector3(-g.widthM/2,-g.heightM/2,0f),null)
                val b=member.entity.convertPositionTo(member.center+Vector3(g.widthM/2,-g.heightM/2,0f),null)
                val c=member.entity.convertPositionTo(member.center+Vector3(-g.widthM/2,g.heightM/2,0f),null)
                Plane(member,g,a,b-a,c-a).takeIf {it.valid}.also {if(it==null && member.signature!=null)remove(member)}
            }
        }
        ModelRenderTrace.counter("ss.hit.active_planes",planes.size.toLong())
        val order=scene.inputOrderSnapshot()
        val priorities=order.withIndex().associate {it.value to it.index}
        val ordinaryPriorities=scene.occlusion.priority.snapshot().withIndex().associate {it.value to it.index}
        var band=0
        val bands=order.associateWith {family ->if(scene.occlusion.priority.isPinned(family))++band else band}
        val state=buildList {
            add(order.hashCode());add(scene.occlusion.priority.revision.hashCode())
            // Ignore sub-pixel tracking noise; no rebuild when geometry, membership and eye are unchanged.
            listOf(viewer.x,viewer.y,viewer.z).forEach {add((it/HIT_VIEWER_QUANTUM_M).roundToInt())}
            planes.forEach {p ->
                add(java.lang.System.identityHashCode(p.member));add(p.member.order().hashCode())
                add(p.geometry.widthM.toBits());add(p.geometry.heightM.toBits())
                listOf(p.origin,p.u,p.v).forEach {v ->listOf(v.x,v.y,v.z).forEach {add((it*100000f).roundToInt())}}
            }
        }
        if(previous==state)return
        try {
        for(receiver in planes) {
            var pieces=listOf(listOf(Point(0f,0f),Point(1f,0f),Point(1f,1f),Point(0f,1f)))
            for(source in planes) {
                if(source===receiver)continue
                val sourceFamily=source.member.family;val receiverFamily=receiver.member.family
                val pinCrossing=scene.occlusion.priority.isPinned(sourceFamily) || scene.occlusion.priority.isPinned(receiverFamily) || bands[sourceFamily]!=bands[receiverFamily]
                val high=if(sourceFamily==receiverFamily)source.member.order()>receiver.member.order()
                    else if(pinCrossing)(priorities[sourceFamily]?:-1)>(priorities[receiverFamily]?:-1)
                    else (ordinaryPriorities[sourceFamily]?:-1)>(ordinaryPriorities[receiverFamily]?:-1)
                if(!high)continue
                val a=source.local(receiver.origin)
                val u=source.local(receiver.origin+receiver.u)-a
                val v=source.local(receiver.origin+receiver.v)-a
                val eye=source.local(viewer)
                val region=ModelOcclusionProjection(eye,a,u,v,.5f,.5f).region(true)
                if(region.area<=.000001f)continue
                val cut=region.vertices.toList().chunked(2).map {Point(it[0],it[1])}
                pieces=pieces.flatMap {subtract(it,cut)}
                if(pieces.isEmpty())break
            }
            apply(receiver,pieces)
        }
        previous=state
        } catch(error: Exception) {
            previous=null;retryAfter=java.lang.System.nanoTime()+1_000_000_000L
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "model_hit_geometry",result="failed",fields=mapOf("reason" to error.javaClass.simpleName))
        }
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
    private fun apply(plane: Plane,pieces: List<List<Point>>) {
        val member=plane.member;val g=plane.geometry
        val signature=buildList {
            add(g.widthM.toBits());add(g.heightM.toBits())
            pieces.forEach {polygon ->add(polygon.size);polygon.forEach {add((it.x*g.widthPx*4).roundToInt());add((it.y*g.heightPx*4).roundToInt())}}
        }
        if(member.signature==signature)return
        val full=pieces.size==1 && pieces[0].size==4 && area(pieces[0])>.999999f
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
        member.resource=next;member.signature=signature;replacements++
        ModelRenderTrace.counter("ss.hit.replacements",replacements)
    }
    private fun box(member: Member,g: ModelGeometry): Resource {
        member.fullShape?.let {return Resource(it(g).onEach {shape ->shape.toGlobal()})}
        val base=ModelRenderTrace.section("ss.hit.box_create") {ShapeResource.createBox(Vector3(g.widthM,g.heightM,member.depthM)).also {it.toGlobal()}}
        if(member.center==Vector3.ZERO)return Resource(base)
        return try {Resource(base.offsetByTranslation(member.center).also {it.toGlobal()},base=base)}
            catch(error: Exception){base.close();throw error}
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
        members.values.forEach(::remove)
        reserve.forEach {it.destroy()};reserve.clear()
        members.clear();retired.forEach {it.first.close()};retired.clear();triangleShape.close();triangleMesh.close();leafOwners.clear();material.close();previous=null
    }
}
