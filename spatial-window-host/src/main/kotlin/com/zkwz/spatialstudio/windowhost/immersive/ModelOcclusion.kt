package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Vector3
import kotlin.math.*
import kotlinx.coroutines.*

internal enum class ModelOcclusionKind { DIM_OCCLUDED, FEATHER_OCCLUDER }
/** Coverage is relative to affected, so front-window feather coverage is not misreported as back-window visibility. */
internal data class ModelOcclusionRelation(val occluder: Any,val occluded: Any,val affected: Any,val coverage: Float,val kind: ModelOcclusionKind)

/** Firmware whole-group fade parameters and shared GPU contour masks. */
internal class ModelOcclusionVisual {
    var alpha by mutableFloatStateOf(1f); private set
    var mask by mutableStateOf<ModelFeatherMask?>(null,androidx.compose.runtime.referentialEqualityPolicy());private set
    var previousMask by mutableStateOf<ModelFeatherMask?>(null,androidx.compose.runtime.referentialEqualityPolicy());private set
    var maskBlend by mutableFloatStateOf(1f);private set
    var maskRevision=0L;private set
    private var maskStarted=0L
    private var maskFrom=0f
    private var maskAnimating=false
    val animating get()=maskAnimating || alpha!=target
    /** Takes ownership of value and of an optional flattened interrupted transition. */
    fun assignMask(value: ModelFeatherMask?,origin: ModelFeatherMask?=null,now: Long=java.lang.System.nanoTime()) {
        tick(now)
        // Equal descriptors need no state/IPC update, but the new descriptor still owns source leases.
        if(value==mask) {if(value!==mask)value?.close();origin?.close();return}
        if(value?.topology==mask?.topology) {
            if(mask!==value)mask?.close()
            mask=value;origin?.close();return
        }
        if(maskBlend<1f && value?.topology==previousMask?.topology) {
            val outgoing=mask
            previousMask?.close();previousMask=outgoing;mask=value
            maskBlend=1f-maskBlend;origin?.close()
        } else {
            val prepared=origin?.takeIf {maskBlend<1f}
            if(prepared==null)origin?.close()
            val outgoing=prepared?:mask
            if(prepared!=null)mask?.close()
            previousMask?.close();previousMask=outgoing;mask=value;maskBlend=0f
        }
        maskFrom=maskBlend;maskStarted=now;maskAnimating=true;maskRevision++
    }
    fun dispose() {mask?.close();previousMask?.close();mask=null;previousMask=null;maskBlend=1f;maskAnimating=false;maskRevision++}
    private var translucent=false
    private var from=1f
    private var target=1f
    private var started=0L
    fun coverage(value: Float,focused: Boolean,now: Long) {
        val next=!focused && if(translucent)value>.30f else value>=.35f
        if(next==translucent)return
        tick(now);translucent=next;from=alpha;target=if(next).5f else 1f;started=now
    }
    fun tick(now: Long) {
        if(maskAnimating) {
            val t=((now-maskStarted)/720_000_000f).coerceIn(0f,1f)
            maskBlend=if(t>=1f)1f else maskFrom+(1f-maskFrom)*ease(t)
            if(t>=1f){previousMask?.close();previousMask=null;maskAnimating=false;maskRevision++}
        }
        if(alpha!=target) {
            val t=((now-started)/720_000_000f).coerceIn(0f,1f)
            alpha=if(t>=1f)target else from+(target-from)*ease(t)
        }
    }
    private fun ease(t: Float): Float {
        // Whole-group firmware curve; reused as a local transition tuning parameter.
        var low=0f;var high=1f
        repeat(16) {val u=(low+high)*.5f;val v=1-u;val x=3*v*v*u*.3f+u*u*u;if(x<t)low=u else high=u}
        val u=(low+high)*.5f;val v=1-u
        return 3*v*v*u*.2f+3*v*u*u+u*u*u
    }
    fun reset(now: Long) {dispose();coverage(0f,true,now)}
    /** Leaving the effect group must discard both old masks and an in-flight whole-window fade. */
    fun clearOcclusion() {dispose();translucent=false;alpha=1f;from=1f;target=1f;started=0L}
}

/** Scene-owned family priority. Hover and keyboard blur never remove a family's rank. */
internal class ModelFamilyPriority {
    private val order=mutableListOf<Any>()
    private val pinned=mutableSetOf<Any>()
    private var foreground=emptySet<Any>()
    private var container: ModelContainerPolicy?=null
    private var snapshot: List<Any>?=null
    fun setContainer(value: ModelContainerPolicy?): Boolean {
        if(container==value)return false
        container=value;order.sortBy(::tier);revision++;return true
    }
    var revision=0L
        private set(value) {field=value;snapshot=null}
    fun promote(family: Any): Boolean {
        val previous=order.toList()
        order.remove(family)
        val index=order.indexOfFirst {tier(it)>tier(family)}.takeIf {it>=0}?:order.size
        order.add(index,family)
        if(previous==order)return false
        revision++;return true
    }
    fun setPinned(family: Any,value: Boolean): Boolean {
        val changed=if(value)pinned.add(family)else pinned.remove(family)
        if(!changed)return false
        if(!promote(family))revision++
        return true
    }
    fun isPinned(family: Any)=container?.group(family)?.pinned ?: (family in pinned && container?.suppressesPin(family)!=true)
    private fun tier(family: Any)=if(family in foreground)2 else if(isPinned(family))1 else 0
    fun setForeground(families: Set<Any>): Boolean {
        if(foreground==families)return false
        foreground=families
        order.sortBy(::tier)
        revision++
        return true
    }
    fun remove(family: Any) {pinned.remove(family);foreground=foreground-family;if(order.remove(family))revision++}
    // Share an immutable-in-use snapshot across readers, including an in-flight feather job.
    fun snapshot(): List<Any> = snapshot ?: order.toList().let {container?.arrange(it) ?: it}.also {snapshot=it}
}

/** One scene-owned service; frame-driven, with one in-flight evaluation and cached GPU work. */
internal class ModelOcclusionRegistry(private val canPrepare: ()->Boolean = {false}) {
    internal class Participant internal constructor(val key: Any,val family: Any,val parent: Any?,
        val entity: Entity,val geometry: ()->ModelGeometry,val visible: ()->Boolean,
        val caster: Boolean,val receiver: Boolean,val visual: ModelOcclusionVisual,val nativeMask: Boolean,val contours: List<List<Pair<Float,Float>>>)
    private val members=linkedMapOf<Any,Participant>()
    val animating get()=members.values.any {it.visual.animating}
    val priority=ModelFamilyPriority()
    var containerPolicy: ModelContainerPolicy?=null;private set
    fun setContainerPolicy(value: ModelContainerPolicy?) {
        val previous = containerPolicy
        if(previous==value)return
        containerPolicy=value
        priority.setContainer(value)
        // A closed menu leaves the active caster set like a closed window. Keep the current
        // composite mask so evaluation can blend directly to the remaining casters.
        fun allowed(source: Any, receiver: Any)=!priority.isPinned(source) && !priority.isPinned(receiver) &&
            value?.canCast(source,receiver)!=false &&
            previous?.excludedCasterSurface(source, receiver) == value?.excludedCasterSurface(source, receiver)
        fun allowed(relation: ModelOcclusionRelation): Boolean {
            val source=if(relation.kind==ModelOcclusionKind.FEATHER_OCCLUDER)relation.occluded else relation.occluder
            return allowed(source,relation.affected)
        }
        val affected=relations.filterNot(::allowed).mapTo(hashSetOf()) {it.affected}
        members.values.filter {part ->priority.isPinned(part.family) || part.family in affected ||
            part.visual.mask?.sourceFamilies?.any { !allowed(it,part.family) }==true ||
            part.visual.previousMask?.sourceFamilies?.any { !allowed(it,part.family) }==true
        }.forEach {it.visual.clearOcclusion()}
        relations=relations.filter(::allowed)
        invalidate()
    }
    private val renderer=ModelContourRenderer()
    val controlExecutor get()=renderer.executor
    var relations: List<ModelOcclusionRelation> = emptyList(); private set
    private val schedule=ModelFeatherSchedule()
    private var lastViewer: Vector3?=null
    private var version=0L
    private var evaluatedVersion=-1L
    private var evaluatedPriority=-1L
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private var evaluation: Job?=null
    val busy get()=evaluation?.isActive==true
    private var retryAfter=0L
    private var preparationRequested=false
    private var preparationComplete=false
    var preparationMask: ModelFeatherMask?=null;private set
    /** Shares evaluation's job: serial coroutines must not interleave scratch while awaiting GPU. */
    fun prepareStep(): Boolean {
        if(preparationComplete || !canPrepare())return false
        preparationRequested=true
        if(evaluation?.isActive!=true)evaluation=scope.launch {prepareIfIdle()}
        return true
    }
    private suspend fun prepareIfIdle() {
        if(!preparationRequested || preparationComplete || !canPrepare())return
        preparationRequested=false
        try {
            preparationMask=withContext(renderer.dispatcher){renderer.prepareStep()}
            preparationComplete=preparationMask!=null
        } catch(cancelled: CancellationException){throw cancelled}
        catch(error: Exception) {
            // Optional preparation must never gate visibility, input readiness or actual mask evaluation.
            preparationComplete=true
            com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                com.zkwz.spatialstudio.diagnostics.LogLevel.WARN,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                "contour_preparation",result="disabled",fields=mapOf("reason" to error.javaClass.simpleName))
        }
    }
    fun register(key: Any,family: Any,parent: Any?,entity: Entity,geometry: ()->ModelGeometry,visible: ()->Boolean,
        visual: ModelOcclusionVisual,caster: Boolean=true,receiver: Boolean=true,nativeMask: Boolean=false,
        contours: List<List<Pair<Float,Float>>> = ModelContours.rectangle): AutoCloseable {
        val value=Participant(key,family,parent,entity,geometry,visible,caster,receiver,visual,nativeMask,contours)
        members.put(key,value)?.visual?.takeUnless {it===visual}?.reset(java.lang.System.nanoTime())
        if(key==family)priority.promote(family)
        if(priority.isPinned(family))visual.clearOcclusion()
        invalidate()
        return AutoCloseable {if(members[key]===value) {
            members.remove(key);value.visual.dispose();if(key==family)priority.remove(family);invalidate()
        }}
    }
    fun promote(family: Any) {if(priority.promote(family)) {
        // Preserve old pixels until the next mask result can fade them out.
        val now=java.lang.System.nanoTime();members.values.filter {it.family==family}.forEach {it.visual.coverage(0f,true,now)}
        invalidate()
    }}
    fun setForeground(families: Set<Any>) {
        if(!priority.setForeground(families))return
        val now=java.lang.System.nanoTime()
        members.values.filter {it.family in families}.forEach {it.visual.coverage(0f,true,now)}
        invalidate()
    }
    fun setPinned(family: Any,value: Boolean) {
        if(!priority.setPinned(family,value))return
        // Retain membership for rendering/input order, but remove the whole family from effect evaluation.
        // Any pre-toggle GPU result is rejected by the priority revision below.
        val affected=relations.filter {it.occluder==family || it.occluded==family}.mapTo(hashSetOf()) {it.affected}
        members.values.filter {it.family==family || it.family in affected ||
            it.visual.mask?.sourceFamilies?.contains(family)==true || it.visual.previousMask?.sourceFamilies?.contains(family)==true}
            .forEach {it.visual.clearOcclusion()}
        relations=relations.filterNot {it.occluder==family || it.occluded==family || it.affected==family}
        invalidate()
    }
    fun invalidate() {version++}
    // Only the Stage starts an epoch. Let already-submitted GPU work drain before reusing
    // scratch; neither a resumed worker nor its main-thread callback may publish old poses.
    @Volatile private var stationaryEpoch: Any? = Any()

    fun tick(now: Long,viewer: Vector3?,windowMotionActive: Boolean) {
        if(windowMotionActive) {
            if(stationaryEpoch!=null) {
                stationaryEpoch=null
                relations=emptyList()
                for(part in members.values)part.visual.clearOcclusion()
                invalidate()
            }
            return
        }
        val epoch=stationaryEpoch ?: Any().also {stationaryEpoch=it}
        for(part in members.values)if(part.visual.animating && !priority.isPinned(part.family))part.visual.tick(now)
        if(viewer==null)return
        val previousViewer=lastViewer
        if(viewerDrifted(previousViewer,viewer)) {
            lastViewer=viewer;invalidate()
        }
        val dirty=version!=evaluatedVersion || priority.revision!=evaluatedPriority
        if(now<retryAfter || evaluation?.isActive==true || !dirty || !schedule.due(now))return
        val active=ModelRenderTrace.section("ss.occlusion.snapshot") {members.values.filter {!priority.isPinned(it.family) && it.visible()}.map {Snapshot.capture(it)}}
        val order=priority.snapshot();val priorityVersion=priority.revision;val capturedVersion=version
        val policy=containerPolicy
        val traceCookie=ModelRenderTrace.beginAsync("ss.occlusion.evaluate")
        evaluation=scope.launch {
          val owned=mutableListOf<Result>()
          try {
            val result=try {withContext(renderer.dispatcher) {evaluate(active,viewer,order,owned,policy,epoch)}}
                catch(cancelled: CancellationException){throw cancelled}
                catch(error: Exception) {
                    com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                        com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,com.zkwz.spatialstudio.diagnostics.Component.WINDOW_HOST,
                        "contour_mask",result="failed",fields=mapOf("reason" to error.javaClass.simpleName))
                    evaluatedVersion=capturedVersion;evaluatedPriority=priorityVersion
                    retryAfter=java.lang.System.nanoTime()+2_000_000_000L
                    return@launch
                }
            retryAfter=0L
            if(result==null || stationaryEpoch!==epoch || priority.revision!=priorityVersion || active.any {members[it.part.key]!==it.part}) {
                return@launch
            }
            var stale=false
            for(value in result.first) {
                val participant=value.target.part
                if(!participant.visible() || participant.geometry().revision!=value.target.geometry.revision || participant.visual.maskRevision!=value.target.maskRevision) {stale=true;continue}
                participant.visual.assignMask(value.mask,value.origin)
                value.claimed=true
                participant.visual.coverage(value.coverage,false,java.lang.System.nanoTime())
            }
            relations=result.second
            evaluatedVersion=capturedVersion;evaluatedPriority=priorityVersion
            if(stale)invalidate()
            val live=active.mapTo(hashSetOf()) {it.part.key}
            members.values.filter {!priority.isPinned(it.family) && it.key !in live}.forEach {it.visual.reset(java.lang.System.nanoTime())}
          } finally {
            ModelRenderTrace.endAsync("ss.occlusion.evaluate",traceCookie)
            active.forEach {it.releaseMasks()}
            owned.filter {!it.claimed}.forEach {it.mask?.close();it.origin?.close()}
          }
          // Real results are published first. One optional pass follows, only if still idle.
          if(isActive)prepareIfIdle()
        }
    }
    private data class Result(val target: Snapshot,val mask: ModelFeatherMask?,val coverage: Float,val origin: ModelFeatherMask?,var claimed: Boolean=false)
    private suspend fun evaluate(active: List<Snapshot>,viewer: Vector3,order: List<Any>,results: MutableList<Result>,
        policy: ModelContainerPolicy?,epoch: Any): Pair<List<Result>,List<ModelOcclusionRelation>>? {
        val nextRelations=mutableListOf<ModelOcclusionRelation>()
        val families=active.groupBy {it.part.family};val ranks=order.withIndex().associate {it.value to it.index}
        val casters=mutableMapOf<Any,Pair<ModelContourFrame,ModelMaskImage>>()
        val used=mutableSetOf<Any>()
        try {
            for((family,targets) in families) {
                val reference=targets.firstOrNull {it.part.key==family}?:targets.first()
                val dim=targets.associateWith {mutableListOf<ModelOverlapRegion>()}
                val sourcesForFamily=mutableListOf<Triple<Any,ModelContourFrame,ModelMaskImage>>()
                for((sourceFamily,sources) in families) {
                    if(stationaryEpoch!==epoch)return null
                    if (sourceFamily == family || policy?.canCast(sourceFamily, family) == false) continue
                    val above = (ranks[sourceFamily] ?: -1) > (ranks[family] ?: -1)
                    if (!above && policy?.controlsPrecedeMember(sourceFamily, family) != true &&
                        policy?.freeWindowPrecedesMember(sourceFamily, family) != true) continue
                    val excludedSurface = policy?.excludedCasterSurface(sourceFamily, family)
                    val castingSurfaces = if (excludedSurface == null) sources else sources.filterNot { it.part.key == excludedSurface }
                    val casterKey = excludedSurface ?: sourceFamily
                    var featherCoverage=0f;var dimCoverage=0f
                    for(target in targets) {
                        if(!target.part.receiver)continue
                        for(source in castingSurfaces) {
                            if (!source.part.caster) continue
                            val projection=Mapping(viewer,source,target).projection
                            val obstruction=projection.region(receiverInFront=true)
                            featherCoverage=maxOf(featherCoverage,obstruction.area)
                            val shadow=projection.region(receiverInFront=false)
                            if(shadow.area>0f){dim.getValue(target)+=shadow;dimCoverage=maxOf(dimCoverage,shadow.area)}
                        }
                    }
                    if(featherCoverage>0f) {
                        used+=casterKey
                        val cached=casters[casterKey]?:run {
                            val anchor=sources.firstOrNull {it.part.key==sourceFamily}?:sources.first()
                            val frame=ModelContourFrame(viewer,anchor.center)
                            val polygons=castingSurfaces.filter { it.part.caster }.flatMap { it.contours(frame) }
                            (frame to renderer.caster(casterKey,polygons)).also {casters[casterKey]=it}
                        }
                        sourcesForFamily+=Triple(sourceFamily,cached.first,cached.second)
                        nextRelations+=ModelOcclusionRelation(family,sourceFamily,family,featherCoverage,ModelOcclusionKind.FEATHER_OCCLUDER)
                    }
                    if(dimCoverage>0f)nextRelations+=ModelOcclusionRelation(sourceFamily,family,family,dimCoverage,ModelOcclusionKind.DIM_OCCLUDED)
                }
                val coverage=ModelOverlapRegion.unionCoverage(dim.getValue(reference))
                for(target in targets) {
                    if(stationaryEpoch!==epoch)return null
                    val samples=sourcesForFamily.map {(sourceFamily,frame,image) ->ModelContourSample(image,
                        frame.matrix(target.point(0f,0f),target.x*target.width,target.y*(-target.height)),sourceFamily)}
                    var mask=if(samples.isEmpty())null else ModelFeatherMask(samples)
                    // Three sources per side fit six mask samplers plus content within GLES2's minimum eight.
                    // Larger groups keep the original complete GPU aggregation; never drop a caster.
                    if(mask!=null && target.part.nativeMask && samples.size>LinuxFeatherSample.MAX_DIRECT_SOURCES) {
                        val direct=mask
                        try {mask=direct.copy(raster=renderer.receiver(target.part.key,direct))}
                        finally {direct.close()}
                    }
                    val interrupted=target.blend<1f && mask?.topology!=target.currentMask?.topology && mask?.topology!=target.previousMask?.topology
                    val origin=if(interrupted)try {renderer.snapshot(target.currentMask,target.previousMask,target.blend)}
                        catch(error: Throwable){mask?.close();throw error} else null
                    results+=Result(target,mask,coverage,origin)
                }
            }
            renderer.prune(used,results.filter {it.target.part.nativeMask && it.mask?.samples.orEmpty().size>LinuxFeatherSample.MAX_DIRECT_SOURCES}.mapTo(hashSetOf()){it.target.part.key})
            return results to nextRelations
        } catch(error: Throwable) {throw error}
    }
    fun clear() {scope.cancel();preparationRequested=false;preparationComplete=true;preparationMask=null;members.values.forEach {it.visual.reset(java.lang.System.nanoTime())};members.clear();relations=emptyList();renderer.close();lastViewer=null}
    private class Snapshot(val part: Participant,val geometry: ModelGeometry,val center: Vector3,
        val x: Vector3,val y: Vector3,val normal: Vector3,val width: Float,val height: Float) {
        val currentMask=part.visual.mask.also {it?.retain()}
        val previousMask=part.visual.previousMask.also {it?.retain()}
        val blend=part.visual.maskBlend
        val maskRevision=part.visual.maskRevision
        fun releaseMasks() {currentMask?.close();previousMask?.close()}
        fun local(point: Vector3): Vector3 {val p=point-center;return Vector3(dot(p,x),dot(p,y),dot(p,normal))}
        fun point(u: Float,v: Float)=center+x*((u-.5f)*width)+y*((.5f-v)*height)
        fun contours(frame: ModelContourFrame): List<ModelContourPolygon> = part.contours.mapNotNull {contour ->
            val world=contour.map {(u,v) ->point(u,v)}
            val projected=world.map {frame.project(it)}
            if(projected.any {it==null})return@mapNotNull null
            // Plane inverse depth is affine in the common caster projection.
            val n=normal;val offset=dot(center-frame.eye,n)
            if(abs(offset)<.00001f)return@mapNotNull null
            val a=dot(frame.x,n)*2f/256/offset
            val b=dot(frame.y,n)*(-2f*ModelContourFrame.ASPECT)/224/offset
            val c=(dot(frame.normal,n)-dot(frame.x,n)+dot(frame.y,n)*ModelContourFrame.ASPECT)/offset
            ModelContourPolygon(projected.flatMap {listOf(it!!.first,it.second)},listOf(a,b,c))
        }
        companion object {
            fun capture(part: Participant): Snapshot {
                val g=part.geometry();val entity=part.entity
                val center=entity.convertPositionTo(Vector3.ZERO,null)
                val dx=entity.convertPositionTo(Vector3(g.widthM,0f,0f),null)-center
                val dy=entity.convertPositionTo(Vector3(0f,g.heightM,0f),null)-center
                val width=sqrt(dot(dx,dx)).coerceAtLeast(.00001f);val height=sqrt(dot(dy,dy)).coerceAtLeast(.00001f)
                val x=dx/width;val y=dy/height
                return Snapshot(part,g,center,x,y,cross(x,y),width,height)
            }
        }
    }
    private class Mapping(viewer: Vector3,source: Snapshot,target: Snapshot) {
        private val h=source.local(viewer)
        private val o=source.local(target.center-target.x*(target.width/2)+target.y*(target.height/2))
        private val u=Vector3(dot(target.x,source.x),dot(target.x,source.y),dot(target.x,source.normal))*target.width
        private val v=Vector3(dot(target.y,source.x),dot(target.y,source.y),dot(target.y,source.normal))*(-target.height)
        val projection=ModelOcclusionProjection(h,o,u,v,source.width/2,source.height/2)
    }
    companion object {
        private fun dot(a: Vector3,b: Vector3)=a.x*b.x+a.y*b.y+a.z*b.z
        private fun cross(a: Vector3,b: Vector3)=Vector3(a.y*b.z-a.z*b.y,a.z*b.x-a.x*b.z,a.x*b.y-a.y*b.x)
    }
}
