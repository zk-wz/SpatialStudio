package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Last-priority receiver for a free window; its unconstrained drag samples stay in the existing motion driver. */
internal class PropWindowPlacement(private val window: ModelWindow) : AutoCloseable {
    private val scene get() = window.scene
    private val props get() = scene.propSurfaces
    private val record = scene.host.registry.windows.value[window.id]
    private val key = record?.noteEntryId?.let { "paper:$it" } ?: "window:${window.id.raw}"
    private val available get() = !window.persistent && !window.managed && record != null &&
        record.contentSource != WindowContentSource.HOST_WIDGET_MENU && scene.canJoinEnvironment(window.id) &&
        scene.host.workspace.accessories.binding(window.id)?.policy?.driven != true
    private var watch: AutoCloseable? = null
    val bound get() = props.bound(key)
    private var start: ShellPose? = null
    private var lastPresented: ShellPose? = null
    private var bounds: MountBody? = null
    private var overriding = false
    private var resizing = false
    private var sizeCommitted = false
    private var deferred: ShellPose? = null
    var raw: ShellPose? = null; private set

    fun restore() {
        watch?.close(); watch = null
        if (!available) { detach(); return }
        watch = props.restore(key) { pose -> deferred = pose; presentLocated() }
    }
    fun presentLocated() {
        val pose = deferred ?: return
        if (window.minimized || window.dragging || window.resizeMotion.busy || scene.windowExit.running(window.id) ||
            scene.scheduler.moving(window.poseTarget)) return
        deferred = null
        if (available) window.presentPropPose(pose)
    }
    fun begin() {
        if (!available) return
        watch?.close(); watch = null; deferred = null
        bounds = bodyBounds(); start = window.shellPose(); raw = start
        lastPresented = start
        props.begin(key)
    }
    private fun bodyBounds(): MountBody {
        val center = window.contentOffset; val geometry = window.contentGeometry
        val half = Vector3(geometry.widthM*.5f,geometry.heightM*.5f,0f)
        return MountBody.panel(ContactBounds(center-half,center+half), paper = record?.noteEntryId != null)
    }
    fun beginResize() {
        if (!bound) return
        watch?.close(); watch = null; deferred = null; resizing = true; sizeCommitted = false
    }
    fun sizeCommitted() { if (resizing) sizeCommitted = true }
    fun settleResize() {
        if (!resizing || window.dragging || window.resizeMotion.busy) return
        resizing = false
        if (sizeCommitted) props.adjust(key,window.shellPose(),bodyBounds())
        restore()
    }
    fun record(pose: ShellPose) { if (start != null) { raw = pose; overriding = false } }
    fun preview(allowed: Boolean) {
        val free = raw ?: return
        val display = if (allowed) props.preview(key,free,checkNotNull(bounds),lastPresented) else { props.clearPreview(); free }
        if (display !== free || overriding) window.presentGesturePose(display)
        lastPresented = window.shellPose()
        overriding = display !== free
    }
    fun finish(cancelled: Boolean, otherReceiver: Boolean) {
        val source = start ?: return
        val free = checkNotNull(raw)
        val hadPreview = props.contacting
        when {
            cancelled -> {
                props.clearPreview()
                if (hadPreview || bound) { window.interruptMotion(); window.presentImmediate(source); restore() }
            }
            otherReceiver -> { props.clearPreview(); detach() }
            else -> {
                val body = checkNotNull(bounds)
                val display = props.preview(key,free,body,lastPresented)
                if (props.contacting) { window.interruptMotion(); window.presentImmediate(display) }
                else if (hadPreview) window.presentGesturePose(free)
                props.finish(key,display,body)
                restore()
            }
        }
        start = null; raw = null; lastPresented = null; bounds = null; overriding = false
    }
    fun relinquish() { if (watch != null || bound || resizing) detach() }
    fun detach() {
        watch?.close(); watch = null; deferred = null; resizing = false
        props.remove(key)
    }
    override fun close() {
        watch?.close(); watch = null
        if (start != null) props.clearPreview()
    }
}

/** Explicit relocation detaches from the prop only after a viewer-relative pose is available. */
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
        if (scene.windowSnap.enabled(id)) scene.windowSnap.toggle(id, release=false) else scene.windowSnap.detach(id, release=false)
        if (!scene.windowFocus.detachForPlacement(window)) return false
        if (window.minimized && !apply(ShellDesktopCommand.Restore(id,recall=false))) return false
        if (scene.windows[id]!==window || !scene.acceptsInput) return false
        window.interruptMotion()
        if (!window.placeInFrontOfViewer()) return false
        window.prop.detach(); shell.adoptPose(id); scene.activate(id)
        return true
    }
    scene.activity.lifecycleScope.launch {
        if (!reposition() && workspace.presenter===scene && scene.acceptsInput)
            scene.showSystemNotification(scene.activity.getString(R.string.note_relocate_failed),null,3000L)
    }
    return id
}
