package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** The existing window motion driver supplies the unconstrained pose. Room contact is the last-priority
 * receiver; it never supplies samples back into the mouse depth/follow filter or acquires another grab. */
internal class RoomWindowPlacement(private val window: ModelWindow) : AutoCloseable {
    private val scene get()=window.scene
    private val room get()=scene.roomPlacement
    private val record=scene.host.registry.windows.value[window.id]
    private val key=record?.noteEntryId?.let { "paper:$it" } ?: "window:${window.id.raw}"
    private val available get()=!window.persistent && !window.managed && record!=null &&
        record.contentSource!=WindowContentSource.HOST_NOTE_EDITOR && scene.canJoinEnvironment(window.id) &&
        scene.host.workspace.accessories.binding(window.id)?.policy?.driven!=true
    private var watch: AutoCloseable?=null
    private var closed=false
    private var pending=false
    var unresolved=false; private set
    val bound get()=watch!=null
    private var start: ShellPose?=null
    private var bounds: RoomContactBounds?=null
    private var overriding=false
    private var resizing=false
    private var sizeCommitted=false
    private var resizePlanes: AutoCloseable? = null
    private var deferredAnchor: ShellPose?=null
    var raw: ShellPose?=null; private set

    fun restore() {
        watch?.close(); watch=null
        if (!available || closed) return
        watch=room.restore(key,null) { pose ->
            if (!closed && available) {
                unresolved=pose==null
                deferredAnchor=pose
                if (pose==null) window.presentRoomAnchor(null) else presentLocated()
            }
        }
    }
    fun presentLocated() {
        val pose=deferredAnchor ?: return
        if (window.minimized || window.dragging || window.resizeMotion.busy || scene.windowExit.running(window.id) ||
            scene.scheduler.moving(window.poseTarget)) return
        deferredAnchor=null
        if (available) window.presentRoomAnchor(pose)
    }
    fun begin() {
        if (!available) return
        watch?.close(); watch=null; pending=false
        deferredAnchor=null
        bounds=bodyBounds()
        start=window.shellPose(); raw=start
        room.begin(key)
    }
    private fun bodyBounds(): RoomContactBounds {
        val center=window.contentOffset; val geometry=window.contentGeometry
        val half=Vector3(geometry.widthM*.5f,geometry.heightM*.5f,0f)
        return RoomContactBounds(center-half,center+half)
    }
    fun beginResize() {
        if (!bound) return
        watch?.close(); watch=null; resizing=true; sizeCommitted=false
        resizePlanes = room.usePlanes()
    }
    fun sizeCommitted() { if (resizing) sizeCommitted=true }
    private fun endResizePlanes() { resizePlanes?.close(); resizePlanes=null }
    fun settleResize() {
        if (!resizing || window.dragging || window.resizeMotion.busy) return
        resizing=false
        val pose=window.shellPose()
        if (sizeCommitted && available && room.supports(pose,bodyBounds())) room.adjust(key,pose)
        else if (sizeCommitted) detach()
        endResizePlanes()
        restore()
    }
    fun record(pose: ShellPose) { if (start!=null) { raw=pose; overriding=false } }
    fun preview(allowed: Boolean) {
        val free=raw ?: return
        val display=if (allowed) room.preview(free,checkNotNull(bounds)) else { room.clearPreview(); free }
        if (display!==free || overriding) window.presentGesturePose(display)
        overriding=display!==free
    }
    fun finish(cancelled: Boolean,otherReceiver: Boolean) {
        val source=start ?: return
        val free=checkNotNull(raw)
        val hadPreview=room.contacting
        when {
            cancelled -> {
                room.cancel()
                if (hadPreview || RoomAnchorStore.read(scene.activity,key)!=null) {
                    window.interruptMotion(); window.presentImmediate(source); restore()
                }
            }
            otherReceiver -> { room.cancel(); detach() }
            else -> {
                val display=room.preview(free,checkNotNull(bounds))
                if (room.contacting) {
                    window.interruptMotion(); window.presentImmediate(display)
                } else if (hadPreview) window.presentGesturePose(free)
                pending=room.contacting
                room.finish(key,display) { fixed ->
                    pending=false
                    if (fixed && !closed) { if (available) restore() else detach() }
                }
            }
        }
        start=null; raw=null; bounds=null; overriding=false
    }
    fun relinquish() {
        if (watch!=null || pending || resizing) detach()
    }
    fun detach() {
        endResizePlanes()
        watch?.close(); watch=null; pending=false; unresolved=false; resizing=false
        deferredAnchor=null
        room.remove(key)
    }
    override fun close() {
        endResizePlanes()
        closed=true; watch?.close(); watch=null
        if (start!=null) room.cancel()
    }
}

/** Moving here is distinct from opening a saved paper at its original anchor. Do not discard an old
 * room binding until the real presentation and viewer-relative replacement are available. */
fun SpatialWindowHost.relocateSavedNote(entryId: String): WindowId? {
    val scene=workspace.presenter as? ImmersiveScene ?: return null
    if (!scene.acceptsInput || scene.placementPose()==null) return null
    val existing=registry.windows.value.values.firstOrNull { it.noteEntryId==entryId && it.state==WindowState.OPEN }
    val id=existing?.windowId ?: openSavedNote(entryId) ?: return null
    val shell=scene.shell
    suspend fun apply(command: ShellDesktopCommand): Boolean {
        val outcome=shell.request(command)
        val result=if (outcome is ShellCommandResult.Preview) shell.applyPreview() else outcome
        if (result is ShellCommandResult.Unchanged) return true
        if (result !is ShellCommandResult.Accepted) return false
        if (result.plan==null) return true
        val transitions=shell.transitions
        transitions.phases.first { transitions.transitionId!=result.id || it==ShellTransitionPhase.IDLE || it==ShellTransitionPhase.FAILED }
        return workspace.presenter===scene && scene.acceptsInput && transitions.transitionId==result.id && transitions.phase==ShellTransitionPhase.IDLE
    }
    suspend fun reposition(): Boolean {
        if (id in shell.desktop.state.value.membership && !apply(ShellDesktopCommand.Remove(listOf(id),retainPlacement=true))) return false
        if (scene.windows[id]==null && !recreateImmersiveEndpoint(id)) return false
        val window=scene.windows[id] ?: return false
        if (scene.windowSnap.enabled(id)) scene.windowSnap.toggle(id) else scene.windowSnap.detach(id)
        if (!scene.windowFocus.detachForPlacement(window)) return false
        if (window.minimized && !apply(ShellDesktopCommand.Restore(id,recall=false))) return false
        if (scene.windows[id]!==window || !scene.acceptsInput) return false
        window.interruptMotion()
        if (!window.placeInFrontOfViewer()) return false
        window.room.detach(); shell.adoptPose(id); scene.activate(id)
        return true
    }
    scene.activity.lifecycleScope.launch {
        if (!reposition() && workspace.presenter===scene && scene.acceptsInput)
            scene.showSystemNotification(scene.activity.getString(R.string.room_relocate_failed),null,3000L)
    }
    return id
}
