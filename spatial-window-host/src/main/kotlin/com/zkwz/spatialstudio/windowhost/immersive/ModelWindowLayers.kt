package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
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
    private class Family(val key: Any?, val spatialAnchor: Entity? = null) {
        val members=ArrayList<Leaf>() // Registration order is the tie-breaker for equal child orders.
        var rank=0f
        var physicalDepth=0f
        var objectBounds: (() -> ModelObjectBounds)? = null
        var inFrontOf=emptySet<Any>()
    }
    private class Leaf(val entity: Entity,val family: Family,val geometry: ()->ModelGeometry?,
        val foregroundResize: ()->Boolean,val alwaysOnTop: Boolean,val order: ()->Long,val frontBlend: Boolean,
        val sceneDepth: ((Boolean)->Unit)?) {
        val sorting=SortAsUIElementComponent(0f).also {entity.components.set(it)}
        var lastBias=0f
        var point: Vector3?=null
        var sortOrder=0L
        var offset=0f
        var overlay: Entity?=null
        var overlaySorting: SortAsUIElementComponent?=null
        var lastOverlayBias=0f
        var opacity: OpacityControllerComponent?=null
        var readsSceneDepth=false
        fun updateSceneDepth(read: Boolean): Boolean {
            if (readsSceneDepth==read || sceneDepth==null) return false
            sceneDepth.invoke(read)
            readsSceneDepth=read
            return true
        }
    }
    val stack=ModelWindowStack()
    private val leaves=linkedMapOf<Entity,Leaf>()
    private val families=mutableMapOf<Any?,Family>()
    private val ordered=ArrayList<Leaf>()
    private val byOrder=Comparator<Leaf> {a,b ->a.sortOrder.compareTo(b.sortOrder)}
    private var extent=1f
    private var childSpan=0f
    private var mixedCount=0
    private var windowOrderFacts=emptyMap<Any,ModelWindowStack.Window>()
    private var feedbackFamilies=emptySet<Any>()
    private var inputRanks=emptyMap<Any,Float>()
    private val reservedTopSlot get()=if(leaves.values.any {it.alwaysOnTop && it.entity.enabledInHierarchy})1 else 0
    val maximumSortDistance get()=depth(mixedCount+reservedTopSlot,0f,extent,childSpan)
    fun register(entity: Entity,family: Any?,geometry: ()->ModelGeometry? = {null},
        foregroundResize: ()->Boolean = {false},alwaysOnTop: Boolean = false,spatialAnchor: Entity? = null,
        ownsVideoMaterial: Boolean = false,sceneDepth: ((Boolean)->Unit)? = null,order: ()->Long): AutoCloseable {
        val group=families.getOrPut(family) {Family(family,spatialAnchor)}
        val depth = if (ownsVideoMaterial) ({ read: Boolean ->
            entity.components.get<VideoComponent>()?.getVideoMaterial()?.setDepthTest(read)
            Unit
        }) else sceneDepth
        return registerLeaf(entity,group,geometry,foregroundResize,alwaysOnTop,order,sceneDepth=depth)
    }
    private fun registerLeaf(entity: Entity, group: Family, geometry: ()->ModelGeometry?, foregroundResize: ()->Boolean,
        alwaysOnTop: Boolean, order: ()->Long, frontBlend: Boolean = false, sceneDepth: ((Boolean)->Unit)? = null): AutoCloseable {
        val leaf=Leaf(entity,group,geometry,foregroundResize,alwaysOnTop,order,frontBlend,sceneDepth)
        check(leaves.put(entity,leaf)==null)
        group.members.add(leaf)
        return AutoCloseable {
            if(leaves.remove(entity)===leaf) {
                leaf.updateSceneDepth(false)
                group.members.remove(leaf)
                if(group.members.isEmpty())families.remove(group.key)
                leaf.overlay?.let {it.removeFromParent();it.destroy()}
                leaf.overlay=null
            }
        }
    }
    /** Placement owns the renderable tree and releases these leases before destroying its Stage root.
     * Do not register the background or the copies inside its Portal worlds. */
    fun registerSpatial(anchor: Entity, visual: Entity, frontBlend: Entity? = null,
        bounds: (() -> ModelObjectBounds)? = null): AutoCloseable {
        val family=families.getOrPut(anchor) { Family(anchor, anchor) }
        val registrations=ArrayList<AutoCloseable>()
        val frontBlendId=frontBlend?.getUUID()
        fun attach(entity: Entity, inheritedFront: Boolean = false) {
            val front = inheritedFront || entity.getUUID() == frontBlendId
            if (entity.components.get<ModelComponent>() != null) {
                // The public UI-sort and authored draw-group components are mutually exclusive.
                // Built-in visuals retain material depth and blend behavior inside the object layer.
                entity.components.remove(DrawOrderGroupComponent::class.java)
                registrations+=registerLeaf(entity,family,{null},{false},false,{0L},front)
            }
            entity.getChildren().forEach { attach(it,front) }
        }
        try { attach(visual) } catch (failure: Throwable) {
            registrations.asReversed().forEach { it.close() }
            if (family.members.isEmpty()) families.remove(anchor)
            throw failure
        }
        if (bounds != null) family.objectBounds=bounds
        return AutoCloseable {
            registrations.asReversed().forEach { it.close() }
            if (bounds != null && family.objectBounds===bounds) {
                family.objectBounds=null
                family.inFrontOf=emptySet()
            }
            if (family.members.isEmpty()) families.remove(anchor)
        }
    }
    fun windowOrderFacts(windows: List<ModelWindowStack.Window>, feedback: Set<Any>) {
        // Only scene objects and their toolbars look up individual panels in the UI stack.
        windowOrderFacts=if(families.values.any {it.spatialAnchor!=null})windows.associateBy {it.id} else emptyMap()
        feedbackFamilies=feedback
    }
    fun panelInFrontOfObject(panel: Any, objectRoot: Entity): Boolean =
        (inputRanks[panel] ?: Float.POSITIVE_INFINITY) > (inputRanks[objectRoot] ?: -1f)

    private fun projectedPanels(owner: Entity, viewer: Vector3, eyes: List<Vector3>): Map<Any, List<ModelObjectPanel>> = buildMap {
        for ((key,family) in families) {
            if (key==null || key !is ModelPlacementToolbarKey &&
                (key !in windowOrderFacts || key in feedbackFamilies)) continue
            val planes=buildList {
                for (leaf in family.members) {
                    if (!leaf.entity.enabledInHierarchy || leaf.alwaysOnTop || leaf.foregroundResize()) continue
                    val geometry=leaf.geometry() ?: continue
                    val center=(leaf.point ?: continue)+viewer
                    val right=leaf.entity.convertPositionTo(Vector3(geometry.widthM/2f,0f,0f),owner)-center
                    val up=leaf.entity.convertPositionTo(Vector3(0f,geometry.heightM/2f,0f),owner)-center
                    eyes.forEach {eye ->add(ModelObjectPanel(center,right,up,eye))}
                }
            }
            if(planes.isNotEmpty()) put(key,planes)
        }
    }

    private fun objectLayer(family: Family, panels: Map<Any, List<ModelObjectPanel>>): ModelObjectLayer {
        val bounds=family.objectBounds?.invoke()
        if (bounds==null) return ModelObjectLayer(family.physicalDepth,emptySet(),emptySet())
        val front=mutableSetOf<Any>()
        val behind=mutableSetOf<Any>()
        val reachesInFront=mutableSetOf<Any>()
        for ((key,planes) in panels) {
            val wasInFront=key in family.inFrontOf
            val pinned=windowOrderFacts[key]?.pinned==true
            var overlaps=false
            var blocked=false
            for (plane in planes) {
                val span=plane.overlap(bounds) ?: continue
                overlaps=true
                if (span.nearest>0f) reachesInFront.add(key)
                if (pinned || !modelObjectClearsPanel(span.farthest,wasInFront)) blocked=true
            }
            if (blocked) behind.add(key) else if (overlaps) front.add(key)
        }
        family.inFrontOf=front
        return ModelObjectLayer(family.physicalDepth,front,behind,reachesInFront)
    }
    /** The old target remains alive until existing frame retirement; no Surface or producer is copied.
     * Apply the current receiver policy to the replacement before it becomes the source of an overlay. */
    fun refresh(entity: Entity) {leaves[entity]?.let {leaf ->
        if (leaf.readsSceneDepth) leaf.sceneDepth?.invoke(true)
        leaf.overlay?.let {copyRenderable(entity,it)}
    }}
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
        val a=families[first]?.members?.mapNotNull {leaf ->if(leaf.entity.enabledInHierarchy)leaf.geometry()?.let {leaf to it} else null}?:return false
        val b=families[second]?.members?.mapNotNull {leaf ->if(leaf.entity.enabledInHierarchy)leaf.geometry()?.let {leaf to it} else null}?:return false
        for((receiver,rg) in a)for((source,sg) in b) {
            fun point(x: Float,y: Float)=receiver.entity.convertPositionFrom(source.entity.convertPositionTo(Vector3(x,y,0f),owner),owner)
            val origin=point(-sg.widthM/2,-sg.heightM/2)
            val projection=ModelOcclusionProjection(receiver.entity.convertPositionFrom(viewer,owner),origin,
                point(sg.widthM/2,-sg.heightM/2)-origin,point(-sg.widthM/2,sg.heightM/2)-origin,rg.widthM/2,rg.heightM/2)
            if(projection.region(true).area+projection.region(false).area>.0001f)return true
        }
        return false
    }
    fun sync(owner: Entity,viewer: Vector3,forward: Vector3,eyeBaseline: ()->Vector3?) {
        var maxRadiusSquared=1f
        var topSlot=0
        for(leaf in leaves.values) {
            // Disabled renderables (notably resting resize corners and previews) do not
            // participate in depth or order. The first enabled frame resolves them anew.
            if(!leaf.entity.enabledInHierarchy) {
                leaf.point=null
                leaf.overlay?.let {if(it.selfEnabled)it.enabled=false}
                continue
            }
            if(leaf.alwaysOnTop)topSlot=1
            val point=leaf.entity.convertPositionTo(Vector3.ZERO,owner)-viewer
            if(point.x.isFinite() && point.y.isFinite() && point.z.isFinite()) {
                leaf.point=point
                maxRadiusSquared=maxOf(maxRadiusSquared,point.x*point.x+point.y*point.y+point.z*point.z)
            } else {leaf.point=null;leaf.overlay?.enabled=false}
        }
        extent=kotlin.math.sqrt(maxRadiusSquared)
        val objects=LinkedHashMap<Any,ModelObjectLayer>()
        val accessories=LinkedHashMap<Any,Float>()
        val panels=if (families.values.any {it.objectBounds!=null && it.spatialAnchor?.enabledInHierarchy==true}) {
            val halfBaseline=eyeBaseline()?.times(.5f)
            val eyes=if (halfBaseline!=null) listOf(viewer-halfBaseline,viewer,viewer+halfBaseline) else listOf(viewer)
            projectedPanels(owner,viewer,eyes)
        } else emptyMap()
        for (family in families.values) {
            val anchor=family.spatialAnchor ?: continue
            family.physicalDepth=Vector3.dot(anchor.convertPositionTo(Vector3.ZERO,owner)-viewer,forward)
            if (anchor.enabledInHierarchy) {
                val key=family.key ?: anchor
                if(key is ModelPlacementToolbarKey)accessories[key]=family.physicalDepth
                else objects[key]=objectLayer(family,panels)
            } else family.inFrontOf=emptySet()
        }
        val mixedBase=layeredSpatialOrder(stack.base,windowOrderFacts,objects,accessories,feedbackFamilies)
        val mixedNext=if (stack.incoming!=null) layeredSpatialOrder(stack.next,windowOrderFacts,objects,accessories,feedbackFamilies) else mixedBase
        val readDepth = if (mixedBase===mixedNext) mixedBase.depthReaders else mixedBase.depthReaders.intersect(mixedNext.depthReaders)
        mixedCount=mixedBase.groups.size
        val baseCount=mixedCount
        val count=baseCount+topSlot
        val incoming=stack.incomingFamilies
        val incomingRanks=if(incoming.isEmpty()) emptyMap() else
            mixedNext.groups.withIndex().filter {it.value in incoming}.associate {it.value to it.index+.5f}
        inputRanks=if (objects.isEmpty()) emptyMap() else buildMap {
            mixedBase.groups.forEachIndexed {index,key ->put(key,index.toFloat())}
            // The original object stays in its base slot during the window's existing blend.
            if (stack.blend>=.5f) putAll(incomingRanks)
        }
        for(family in families.values)family.rank=baseCount.toFloat()
        mixedBase.groups.forEachIndexed {index,key ->families[key]?.rank=index.toFloat()}
        childSpan=0f
        for(family in families.values) {
            if (family.spatialAnchor != null) continue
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
            val point=leaf.point?:continue
            val foregroundResize=leaf.foregroundResize()
            if (leaf.updateSceneDepth(!foregroundResize && !leaf.alwaysOnTop && leaf.family.key in readDepth)) {
                leaf.overlay?.let {copyRenderable(leaf.entity,it)}
            }
            val rank=leaf.family.rank
            val offset=leaf.offset
            // Only the selected corner draws above the family stack, including during a stack blend.
            val target=when {
                leaf.alwaysOnTop -> depth(count,count.toFloat(),extent,childSpan)
                foregroundResize -> depth(count,baseCount.toFloat(),extent,childSpan)
                leaf.family.spatialAnchor!=null -> spatialLeafDepth(depth(count,rank,extent,childSpan),
                    Vector3.dot(point,forward)-leaf.family.physicalDepth,extent,leaf.frontBlend)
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
                    val overlayRank=incomingRanks[leaf.family.key] ?: -.5f
                    val overlayBias=bias(point,forward,depth(count,overlayRank,extent,childSpan)-offset)
                    if(overlayBias!=leaf.lastOverlayBias) {
                        leaf.overlaySorting!!.distanceBias=overlayBias
                        leaf.lastOverlayBias=overlayBias
                    }
                    leaf.opacity!!.opacity=stack.blend
                }
                if(overlay.selfEnabled!=active)overlay.enabled=active
            }
        }
    }
    fun pause() {leaves.values.forEach {it.overlay?.enabled=false;it.updateSceneDepth(false)};stack.reset()}
    companion object {
        data class SpatialOrder(val groups: List<Any>, val depthReaders: Set<Any> = emptySet())

        /** Insert whole objects into the existing UI stack without changing the windows' relative order. */
        fun layeredSpatialOrder(order: List<Any>, windows: Map<Any,ModelWindowStack.Window>,
            objects: Map<Any,ModelObjectLayer>, accessories: Map<Any,Float>, feedback: Set<Any>): SpatialOrder {
            if (objects.isEmpty() && accessories.isEmpty()) return SpatialOrder(order)
            val mixed=order.toMutableList()
            for ((key,depth) in accessories.entries.sortedByDescending { it.value }) {
                val index=mixed.indexOfFirst { id ->
                    id in feedback || windows[id]?.let { it.pinned || it.sortDepth <= depth } == true
                }
                mixed.add(if (index<0) mixed.size else index,key)
            }
            if (objects.isEmpty()) return SpatialOrder(mixed)
            val firstUi=mixed.indexOfFirst { it in windows || it in accessories || it in feedback }
                .takeIf {it>=0} ?: mixed.size
            val slots=objects.keys.associateWithTo(mutableMapOf()) {firstUi}
            val blocked=mutableSetOf<Any>()
            val depthReaders=mutableSetOf<Any>()
            for (index in firstUi until mixed.size) {
                val panel=mixed[index]
                if (panel in feedback) break
                // The shared depth buffer cannot distinguish a legitimate foreground object from
                // another object physically in front that must let this panel draw intact.
                val keepPanelWhole=objects.any { (key,layer) ->
                    panel in layer.reachesInFrontOf && (key in blocked || panel !in layer.inFrontOf)
                }
                for ((key,layer) in objects) {
                    if (panel in layer.behind || keepPanelWhole && panel in layer.inFrontOf) blocked.add(key)
                    if (key !in blocked && panel in layer.inFrontOf) {
                        slots[key]=index+1
                        depthReaders.add(panel)
                    }
                }
            }
            val insertions=mutableMapOf<Int,MutableList<Any>>()
            for ((key,objectLayer) in objects.entries.sortedByDescending {it.value.depth}) {
                insertions.getOrPut(slots.getValue(key)) {mutableListOf()}.add(key)
            }
            return SpatialOrder(buildList {
                for ((index,key) in mixed.withIndex()) {
                    insertions[index]?.let(::addAll)
                    add(key)
                }
                insertions[mixed.size]?.let(::addAll)
            },depthReaders)
        }
        // Skinned transparent layers can have exactly the same entity origin. Reserve a
        // within-family front offset for an authored outer layer; actual depth testing still applies.
        fun spatialLeafDepth(slot: Float, relativeDepth: Float, extent: Float, frontBlend: Boolean): Float =
            slot + relativeDepth - if (frontBlend) 2f*extent+1f else 0f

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
