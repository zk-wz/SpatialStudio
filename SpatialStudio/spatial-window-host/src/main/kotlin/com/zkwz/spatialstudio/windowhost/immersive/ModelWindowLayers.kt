package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.SortAsUIElementComponent
import com.pico.spatial.core.ecs.VideoComponent
import com.pico.spatial.core.math.Vector3

/** Every actual renderable uses the same positive depth slots, including ordinary windows.
 * A transition reuses live GPU resources in an input-free visual child. The opaque base stays put
 * until the incoming foreground is fully drawn; ordinary windows cannot leak through a pin fade.
 */
internal class ModelWindowLayers {
    private class Family(val key: Any?) {
        val members=ArrayList<Leaf>() // Registration order is the tie-breaker for equal child orders.
        var rank=0f
    }
    private class Leaf(val entity: Entity,val family: Family,val geometry: ()->ModelGeometry?,
        val foregroundResize: ()->Boolean,val alwaysOnTop: Boolean,val order: ()->Long) {
        val sorting=SortAsUIElementComponent(0f).also {entity.components.set(it)}
        var lastBias=0f
        var point: Vector3?=null
        var sortOrder=0L
        var offset=0f
        var overlay: Entity?=null
        var overlaySorting: SortAsUIElementComponent?=null
        var lastOverlayBias=0f
        var opacity: OpacityControllerComponent?=null
    }
    val stack=ModelWindowStack()
    private val leaves=linkedMapOf<Entity,Leaf>()
    private val families=mutableMapOf<Any?,Family>()
    private val ordered=ArrayList<Leaf>()
    private val byOrder=Comparator<Leaf> {a,b ->a.sortOrder.compareTo(b.sortOrder)}
    private var extent=1f
    private var childSpan=0f
    private val reservedTopSlot get()=if(leaves.values.any {it.alwaysOnTop && it.entity.enabled})1 else 0
    val maximumSortDistance get()=depth(stack.base.size+reservedTopSlot,0f,extent,childSpan)
    fun register(entity: Entity,family: Any?,geometry: ()->ModelGeometry? = {null},
        foregroundResize: ()->Boolean = {false},alwaysOnTop: Boolean = false,order: ()->Long): AutoCloseable {
        val group=families.getOrPut(family) {Family(family)}
        val leaf=Leaf(entity,group,geometry,foregroundResize,alwaysOnTop,order)
        check(leaves.put(entity,leaf)==null)
        group.members.add(leaf)
        return AutoCloseable {
            if(leaves.remove(entity)===leaf) {
                group.members.remove(leaf)
                if(group.members.isEmpty())families.remove(family)
                leaf.overlay?.let {it.removeFromParent();it.destroy()}
                leaf.overlay=null
            }
        }
    }
    /** The old target remains alive until existing frame retirement; no Surface or producer is copied. */
    fun refresh(entity: Entity) {leaves[entity]?.let {leaf ->leaf.overlay?.let {copyRenderable(entity,it)}}}
    private fun copyRenderable(source: Entity,target: Entity): Boolean {
        source.components.get<VideoComponent>()?.let {
            target.components.remove(ModelComponent::class.java)
            target.components.set(VideoComponent(it.getMesh(),it.getVideoMaterial()));return true
        }
        source.components.get<ModelComponent>()?.let {
            target.components.remove(VideoComponent::class.java)
            target.components.set(ModelComponent(it.mesh,it.materials.toList().toTypedArray()).apply {isVisible=it.isVisible});return true
        }
        return false
    }
    /** Include attachments, so a menu/control crossing also gets the same family transition. */
    fun overlaps(first: Any,second: Any,owner: Entity,viewer: Vector3): Boolean {
        val a=families[first]?.members?.mapNotNull {leaf ->if(leaf.entity.enabled)leaf.geometry()?.let {leaf to it} else null}?:return false
        val b=families[second]?.members?.mapNotNull {leaf ->if(leaf.entity.enabled)leaf.geometry()?.let {leaf to it} else null}?:return false
        for((receiver,rg) in a)for((source,sg) in b) {
            fun point(x: Float,y: Float)=receiver.entity.convertPositionFrom(source.entity.convertPositionTo(Vector3(x,y,0f),owner),owner)
            val origin=point(-sg.widthM/2,-sg.heightM/2)
            val projection=ModelOcclusionProjection(receiver.entity.convertPositionFrom(viewer,owner),origin,
                point(sg.widthM/2,-sg.heightM/2)-origin,point(-sg.widthM/2,sg.heightM/2)-origin,rg.widthM/2,rg.heightM/2)
            if(projection.region(true).area+projection.region(false).area>.0001f)return true
        }
        return false
    }
    fun sync(owner: Entity,viewer: Vector3,forward: Vector3) {
        var maxRadiusSquared=1f
        for(leaf in leaves.values) {
            val point=leaf.entity.convertPositionTo(Vector3.ZERO,owner)-viewer
            if(point.x.isFinite() && point.y.isFinite() && point.z.isFinite()) {
                leaf.point=point
                maxRadiusSquared=maxOf(maxRadiusSquared,point.x*point.x+point.y*point.y+point.z*point.z)
            } else {leaf.point=null;leaf.overlay?.enabled=false}
        }
        extent=kotlin.math.sqrt(maxRadiusSquared)
        val baseCount=stack.base.size
        val count=baseCount+reservedTopSlot
        val incoming=stack.incomingFamilies
        for(family in families.values)family.rank=baseCount.toFloat()
        stack.base.forEachIndexed {index,key ->families[key]?.rank=index.toFloat()}
        childSpan=0f
        for(family in families.values) {
            var sorted=true
            for(i in family.members.indices) {
                val leaf=family.members[i]
                if(leaf.point==null)continue
                leaf.sortOrder=leaf.order()
                if(ordered.isNotEmpty() && ordered.last().sortOrder>leaf.sortOrder)sorted=false
                ordered.add(leaf)
            }
            if(!sorted)ordered.sortWith(byOrder)
            val minimum=.4f/(ordered.size+1)
            var previous: Vector3?=null
            var offset=0f
            for(i in ordered.indices) {
                val leaf=ordered[i]
                val point=leaf.point!!
                previous?.let {offset+=childGap(it,point,minimum)}
                leaf.offset=offset
                previous=point
            }
            ordered.clear()
            childSpan=maxOf(childSpan,offset)
        }
        for(leaf in leaves.values) {
            val foregroundResize=leaf.foregroundResize()
            val rank=leaf.family.rank
            val point=leaf.point?:continue
            val offset=leaf.offset
            // Only the selected corner draws above the family stack, including during a stack blend.
            val target=when {
                leaf.alwaysOnTop -> depth(count,count.toFloat(),extent,childSpan)
                foregroundResize -> depth(count,baseCount.toFloat(),extent,childSpan)
                else -> depth(count,rank,extent,childSpan)-offset
            }
            val distanceBias=bias(point,forward,target)
            if(distanceBias!=leaf.lastBias) {
                leaf.sorting.distanceBias=distanceBias
                leaf.lastBias=distanceBias
            }
            val active=!leaf.alwaysOnTop && !foregroundResize && leaf.family.key in incoming && stack.blend>0f
            if(active && leaf.overlay==null && (leaf.entity.components.get<VideoComponent>()!=null || leaf.entity.components.get<ModelComponent>()!=null)) {
                val overlay=Entity().also {it.enabled=false}
                leaf.entity.addChild(overlay)
                copyRenderable(leaf.entity,overlay)
                leaf.overlaySorting=SortAsUIElementComponent(0f).also {overlay.components.set(it)}
                leaf.opacity=OpacityControllerComponent(0f).also {overlay.components.set(it)}
                leaf.overlay=overlay
            }
            leaf.overlay?.let {overlay ->
                // Inherits the source's true transform, masks, material and opacity, never its input.
                if(active) {
                    val overlayRank=stack.next.indexOf(leaf.family.key).toFloat()+.5f
                    val overlayBias=bias(point,forward,depth(count,overlayRank,extent,childSpan)-offset)
                    if(overlayBias!=leaf.lastOverlayBias) {
                        leaf.overlaySorting!!.distanceBias=overlayBias
                        leaf.lastOverlayBias=overlayBias
                    }
                    leaf.opacity!!.opacity=stack.blend
                }
                overlay.enabled=active
            }
        }
    }
    fun pause() {leaves.values.forEach {it.overlay?.enabled=false};stack.reset()}
    companion object {
        // A new runtime head axis changes the relative depth by at most twice the separation
        // of the two leaf centres. Reserve that difference before adding the minimum sort gap.
        fun childGap(back: Vector3,front: Vector3,minimum: Float): Float {
            val dx=front.x-back.x
            val dy=front.y-back.y
            val dz=front.z-back.z
            return 2f*kotlin.math.sqrt(dx*dx+dy*dy+dz*dz)+minimum
        }
        // A half-slot must cover both the maximum pair error (4R) and the widest family.
        fun depth(count: Int,rank: Float,extent: Float,childSpan: Float)=
            2f*extent+2f+childSpan+(count-rank)*(8f*extent+4f+2f*childSpan)
        fun bias(delta: Vector3,forward: Vector3,target: Float)=delta.x*forward.x+delta.y*forward.y+delta.z*forward.z-target
    }
}
