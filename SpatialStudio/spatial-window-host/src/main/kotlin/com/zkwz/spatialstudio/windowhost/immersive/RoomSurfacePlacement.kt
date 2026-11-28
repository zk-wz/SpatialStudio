package com.zkwz.spatialstudio.windowhost

import android.content.SharedPreferences
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.sense.base.AnchorUpdate
import com.pico.spatial.sense.base.TrackingState
import com.pico.spatial.sense.plane.PlaneAnchor
import com.pico.spatial.sense.plane.PlaneTrackingManager
import com.pico.spatial.sense.world.WorldAnchor
import com.pico.spatial.sense.world.WorldTrackingManager
import com.pico.spatial.sense.world.WorldTrackingResult
import kotlinx.coroutines.*
import java.util.UUID

/** One Full Stage owns the mesh measurement lease, detected contact surfaces and local-anchor subscriptions.
 * No geometry or invented room depth is used after the tracking session ends. All Entity operations run on Main. */
internal class RoomSurfacePlacement(private val scene: ImmersiveScene) : AutoCloseable {
    private val context = scene.activity.applicationContext
    private val scope = CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val mesh = PassthroughRoomDepth()
    private var visible = true
    private var closed = false
    private var epoch = 0L
    private val planes = mutableMapOf<UUID,RoomSurfaceGeometry>()
    private var planeJob: Job? = null
    private var planeSubscription: Cancellable? = null
    private var planeUsers = 0
    private var planeGeneration = 0L
    private var grabPlanes: AutoCloseable? = null
    private var selected: UUID? = null
    private var grabbing = false
    private var previewBounds: RoomContactBounds?=null
    internal val contacting get() = grabbing && selected != null && selected in planes && PlaneTrackingManager.state==TrackingState.RUNNING
    private suspend fun permission() = (scene.activity as? ImmersiveWorkspaceActivity)?.requestRoomData()==true
    private fun authorized() = ContextCompat.checkSelfPermission(context,"com.picovr.permission.SPATIAL_DATA")==PackageManager.PERMISSION_GRANTED
    suspend fun measure(query: PassthroughDepthQuery): Float? = if (permission() && visible && !closed) mesh.measure(query) else null
    fun stopMeasurement() { runCatching(mesh::stop) }

    fun begin(key: String? = null) {
        key?.let(RoomAnchorStore::invalidate)
        grabbing=true; selected=null
        if (grabPlanes == null) grabPlanes = usePlanes()
    }
    internal fun usePlanes(): AutoCloseable {
        planeUsers++
        preparePlanes()
        return AutoCloseable {
            if (--planeUsers == 0) {
                planeJob?.cancel(); planeJob = null
                stopPlanes()
            }
        }
    }
    private fun preparePlanes() {
        if (!visible || closed || planeSubscription!=null || planeJob?.isActive==true) return
        val session=epoch
        val generation = planeGeneration
        planeJob=scope.launch {
            try {
                if (!permission() || session!=epoch || generation!=planeGeneration || !visible) return@launch
                refreshWorld()
                // Subscribe before start; don't resurrect a removed/updated plane from an older initial snapshot.
                var duringSnapshot: MutableSet<UUID>? = mutableSetOf()
                planeSubscription=PlaneTrackingManager.subscribeAnchorUpdate { update ->
                    scope.launch delta@{
                        if (session!=epoch || generation!=planeGeneration) return@delta
                        val id=update.anchor.anchorUUID
                        duringSnapshot?.add(id)
                        when(update.event) {
                            AnchorUpdate.Event.REMOVED -> planes.remove(id)
                            AnchorUpdate.Event.ADDED,AnchorUpdate.Event.UPDATED,AnchorUpdate.Event.LOADED -> cache(update.anchor)
                            else -> Unit
                        }
                    }
                }
                PlaneTrackingManager.start()
                if (PlaneTrackingManager.state==TrackingState.RUNNING) {
                    for (anchor in PlaneTrackingManager.loadAllAnchors()) {
                        if (session!=epoch || generation!=planeGeneration) return@launch
                        if (duringSnapshot?.contains(anchor.anchorUUID)!=true) cache(anchor)
                    }
                }
                duringSnapshot=null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { if (epoch==session && generation==planeGeneration) stopPlanes() }
        }
    }
    private fun cache(anchor: PlaneAnchor) {
        val geometry=RoomSurfaceGeometry.from(anchor,scene.owner)
        if (geometry==null) planes.remove(anchor.anchorUUID) else planes[anchor.anchorUUID]=geometry
    }
    private fun stopPlanes() {
        planeGeneration++
        val sub=planeSubscription; planeSubscription=null
        if (sub!=null) try { sub.cancel() } finally { runCatching { PlaneTrackingManager.stop() } }
        planes.clear(); selected=null
    }
    fun preview(free: ShellPose,bounds: RoomContactBounds): ShellPose {
        previewBounds=bounds
        if (!grabbing || planes.isEmpty() || PlaneTrackingManager.state!=TrackingState.RUNNING) { selected=null; return free }
        val eye=scene.placementPose()?.let { scene.owner.convertPositionFrom(it.position,null) } ?: run { selected=null; return free }
        val held=selected?.let(planes::get)?.contact(free,bounds,eye,.13f)
        if (held!=null) return held.pose
        selected=null
        var best: RoomSurfaceGeometry.Contact?=null
        for ((id,plane) in planes) {
            val hit=plane.contact(free,bounds,eye,best?.distance ?: .075f) ?: continue
            best=hit; selected=id
        }
        return best?.pose ?: free
    }
    internal fun supports(pose: ShellPose,bounds: RoomContactBounds) =
        planes.isNotEmpty() && PlaneTrackingManager.state==TrackingState.RUNNING && planes.values.any { it.supports(pose,bounds) }
    fun clearPreview() { selected=null }
    fun cancel() {
        selected=null; previewBounds=null; grabbing=false
        grabPlanes?.close(); grabPlanes=null
    }
    fun finish(key: String?,pose: ShellPose,onFixed: (Boolean)->Unit) {
        val hadSurface=selected!=null
        val fix=contacting && previewBounds?.let { planes[selected]?.supports(pose,it) }==true
        cancel()
        if (key==null || !fix) {
            if (key!=null) {
                if (!hadSurface) remove(key) else if (!closed && visible) reportUnfixed()
            }
            onFixed(false)
            return
        }
        val token=RoomAnchorStore.begin(key)
        val world=ShellPose(scene.owner.convertPositionTo(pose.position,null),scene.owner.convertRotationTo(pose.rotation,null),pose.scale)
        // An in-flight native create may already have committed when Stage closes. Drain its receipt without touching
        // retired Entities. A superseded receipt is deleted, never installed over the newer placement.
        CoroutineScope(Dispatchers.Main.immediate).launch {
            val anchor=try {
                (WorldTrackingManager.createAnchor(world.position,world.rotation.toEulerAngles()) as? WorldTrackingResult.Success)?.data
            } catch (_: Exception) { null }
            if (!RoomAnchorStore.consume(key,token)) {
                anchor?.let { RoomAnchorStore.retire(context,it.anchorUUID) }; return@launch
            }
            if (anchor!=null) {
                val offset=worldPose(anchor).relative(world)
                RoomAnchorStore.install(context,key,anchor.anchorUUID,offset)
                if (!closed && visible) located[anchor.anchorUUID]=worldPose(anchor)
            } else if (!closed && visible) reportUnfixed()
            if (!closed) onFixed(anchor!=null)
        }
    }
    private fun reportUnfixed() {
        scene.showSystemNotification(context.getString(R.string.room_anchor_unfixed),context.getString(R.string.room_anchor_session_only),3000L)
    }
    fun adjust(key: String,pose: ShellPose) {
        val record=RoomAnchorStore.read(context,key) ?: return
        val anchor=located[record.uuid] ?: return
        val world=ShellPose(scene.owner.convertPositionTo(pose.position,null),scene.owner.convertRotationTo(pose.rotation,null),pose.scale)
        RoomAnchorStore.install(context,key,record.uuid,anchor.relative(world))
    }
    fun remove(key: String) {
        RoomAnchorStore.forget(context,key)
    }

    private class Watch(val record: RoomAnchorStore.Binding,val scale: Float?,val show: (ShellPose?)->Unit)
    private val watches=mutableMapOf<String,Watch>()
    private val located=mutableMapOf<UUID,ShellPose>()
    private var worldSubscription: Cancellable?=null
    private var loading: Job?=null
    private val changedDuringLoad=mutableSetOf<UUID>()
    private var retiring: Job?=null
    private val prefs=RoomAnchorStore.preferences(context)
    private val prefListener=SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key?.startsWith(RoomAnchorStore.RETIRED)==true && prefs.contains(key)) retirePending()
    }
    init {
        // Ordinary windows have session identities. A process death cannot leave their native anchors on disk forever.
        val live=scene.host.registry.windows.value.keys.mapTo(mutableSetOf()) { "window:${it.raw}" }
        prefs.all.keys.filter { it.startsWith("window:") && it !in live }.forEach { RoomAnchorStore.forget(context,it) }
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
    }
    fun restore(key: String,scale: Float?,update: (ShellPose?)->Unit): AutoCloseable? {
        val record=RoomAnchorStore.read(context,key) ?: return null
        val watch=Watch(record,scale,update)
        watches[key]=watch
        display(watch)
        if (visible && !closed) refreshWorld()
        return AutoCloseable {
            if (watches[key]===watch) watches.remove(key)
        }
    }
    private fun worldPose(anchor: WorldAnchor)=ShellPose(anchor.transform.position,anchor.transform.rotation.toQuat())
    private fun display(watch: Watch) {
        val world=located[watch.record.uuid]?.compose(watch.record.offset)
        watch.show(world?.let { ShellPose(scene.owner.convertPositionFrom(it.position,null),scene.owner.convertRotationFrom(it.rotation,null),watch.scale ?: it.scale) })
    }
    private fun receive(uuid: UUID,pose: ShellPose?) {
        if (pose==null) located.remove(uuid) else located[uuid]=pose
        watches.values.filter { it.record.uuid==uuid }.forEach(::display)
        if (pose==null && watches.isNotEmpty()) refreshWorld()
    }
    private fun refreshWorld() {
        if (closed || !visible || !authorized()) return
        retirePending()
        if (watches.isEmpty()) return
        val session=epoch
        if (worldSubscription==null) {
            try {
                worldSubscription=WorldTrackingManager.subscribeAnchorUpdate { update -> scope.launch {
                    if (epoch!=session || update.anchor.anchorUUID !in located && watches.values.none { it.record.uuid==update.anchor.anchorUUID }) return@launch
                    if (loading?.isActive==true) changedDuringLoad.add(update.anchor.anchorUUID)
                    when(update.event) {
                        AnchorUpdate.Event.REMOVED -> receive(update.anchor.anchorUUID,null)
                        AnchorUpdate.Event.ADDED,AnchorUpdate.Event.UPDATED,AnchorUpdate.Event.LOADED -> receive(update.anchor.anchorUUID,worldPose(update.anchor))
                        else -> Unit
                    }
                } }
            } catch (_: Exception) { return }
        }
        if (loading?.isActive==true) return
        loading=scope.launch {
            yield() // Coalesce all instances restored together by the Stage.
            while (visible && session==epoch) {
                val missing=watches.values.map { it.record.uuid }.filterNot(located::containsKey).distinct()
                if (missing.isEmpty()) break
                changedDuringLoad.clear()
                try {
                    val result=WorldTrackingManager.loadAnchor(missing.toTypedArray())
                    if (epoch!=session) break
                    (result as? WorldTrackingResult.Success)?.data?.forEach {
                        if (it.anchorUUID !in changedDuringLoad) receive(it.anchorUUID,worldPose(it))
                    }
                } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* Remains unresolved. */ }
                if (watches.values.any { it.record.uuid !in located }) delay(10_000L) else break
            }
        }
    }
    private fun retirePending() {
        if (!visible || closed || retiring?.isActive==true || !authorized()) return
        retiring=scope.launch {
            yield()
            // An old UUID may be queued while a previous remove suspends. Consume new work in the same batch.
            val attempted=mutableSetOf<String>()
            while (true) {
                val key=prefs.all.keys.firstOrNull { it.startsWith(RoomAnchorStore.RETIRED) && it !in attempted } ?: break
                located.remove(UUID.fromString(key.removePrefix(RoomAnchorStore.RETIRED)))
                attempted+=key
                try {
                    val result=WorldTrackingManager.removeAnchor(UUID.fromString(key.removePrefix(RoomAnchorStore.RETIRED)))
                    if (result is WorldTrackingResult.Success || result is WorldTrackingResult.Error && result.errorCode == -7) prefs.edit().remove(key).apply()
                } catch (cancelled: CancellationException) { throw cancelled } catch (_: Exception) { /* Retain the deletion receipt for another Stage. */ }
            }
        }
    }
    private fun stopWorld() {
        worldSubscription?.cancel(); worldSubscription=null
        loading?.cancel(); loading=null; located.clear()
    }
    fun pause() {
        if (!visible) return
        visible=false; epoch++; cancel()
        planeJob?.cancel(); planeJob=null; stopPlanes(); stopMeasurement()
        stopWorld(); retiring?.cancel(); retiring=null
        watches.values.toList().forEach { it.show(null) }
    }
    internal val sensingVisible get()=visible && !closed
    fun resume() { visible=true; if (planeUsers>0) preparePlanes(); refreshWorld() }
    override fun close() {
        if (closed) return
        closed=true; watches.clear(); pause(); scope.cancel()
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
    }
}
