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
        record.contentSource != WindowContentSource.HOST_WIDGET_MENU && scene.canJoinEnvironment(window.id)
    private var watch: AutoCloseable? = null
    val bound get() = props.bound(key)
    private var start: ShellPose? = null
    private var lastResolved: ShellPose? = null
    private var lastDisplayed: ShellPose? = null
    private var contact: Pair<String, CuboidFace?>? = null
    private val snapMotion = ShellSnapMotion()
    private val reduced get() = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion
    private var bounds: MountBody? = null
    private var overriding = false
    private var resizing = false
    private var sizeCommitted = false
    private var deferred: ShellPose? = null
    val landingActive get() = deferred != null && snapMotion.running && !window.resizeMotion.busy
    var raw: ShellPose? = null; private set

    fun restoreLoadedBinding(attachmentKey: String) {
        if (key == attachmentKey) restore()
    }
    fun restore() {
        watch?.close(); watch = null
        if (!available) { detach(); return }
        watch = props.restore(key) { pose -> deferred = pose; presentLocated() }
    }
    fun presentLocated() {
        val pose = deferred ?: return
        if (window.minimized || window.dragging || window.resizeMotion.busy || scene.windowExit.running(window.id) ||
            scene.scheduler.moving(window.poseTarget)) return
        val wasAnimating = snapMotion.running
        val display = snapMotion.sample(pose, scene.frameTimeNanos, reduced)
        if (!snapMotion.running) deferred = null
        if (available) {
            window.presentPropPose(display)
            if (wasAnimating && !snapMotion.running) window.rememberPresentation()
        }
    }
    fun begin() {
        if (!available) return
        watch?.close(); watch = null; deferred = null
        bounds = bodyBounds(); start = window.shellPose(); raw = start
        snapMotion.clear()
        lastResolved = start
        lastDisplayed = start
        props.begin(key)
        contact = props.previewContact
    }
    private fun bodyBounds(): MountBody {
        val center = window.contentOffset; val geometry = window.contentGeometry
        val half = Vector3(geometry.widthM*.5f,geometry.heightM*.5f,0f)
        return MountBody.panel(ContactBounds(center-half,center+half), paper = record?.noteEntryId != null)
    }
    fun beginResize() {
        if (!bound) return
        snapMotion.clear()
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
    private fun resolve(free: ShellPose, allowed: Boolean): ShellPose {
        val target = if (allowed) props.preview(key, free, checkNotNull(bounds), lastResolved)
            else { props.clearPreview(); free }
        val nextContact = props.previewContact
        if (nextContact != contact) {
            snapMotion.begin(lastDisplayed ?: window.shellPose(), target, scene.frameTimeNanos)
            contact = nextContact
        }
        lastResolved = target
        return target
    }
    fun preview(allowed: Boolean) {
        val free = raw ?: return
        val target = resolve(free, allowed)
        val display = snapMotion.sample(target, scene.frameTimeNanos, reduced)
        if (display != free || overriding) window.presentGesturePose(display)
        lastDisplayed = window.shellPose()
        overriding = target != free || snapMotion.running
    }
    fun finish(cancelled: Boolean, otherReceiver: Boolean) {
        val source = start ?: return
        val free = checkNotNull(raw)
        val hadPreview = props.contacting
        when {
            cancelled -> {
                props.clearPreview()
                snapMotion.clear()
                if (hadPreview || bound) { window.interruptMotion(); window.presentImmediate(source); restore() }
            }
            otherReceiver -> { props.clearPreview(); detach() }
            else -> {
                val body = checkNotNull(bounds)
                val target = resolve(free, true)
                val landing = props.contacting || snapMotion.running
                if (landing) {
                    // Finish the real capture at its visible pose; then complete the same
                    // contact transition independently of the released title driver.
                    window.interruptMotion()
                    window.presentImmediate(snapMotion.sample(target, scene.frameTimeNanos, reduced))
                } else if (hadPreview) window.presentGesturePose(free)
                props.finish(key,target,body)
                restore()
                if (landing && !bound) { deferred = target; presentLocated() }
            }
        }
        start = null; raw = null; lastResolved = null; lastDisplayed = null
        bounds = null; contact = null; overriding = false
    }
    fun relinquish() { if (watch != null || bound || resizing) detach() }
    fun detach() {
        snapMotion.clear()
        watch?.close(); watch = null; deferred = null; resizing = false
        props.remove(key)
    }
    override fun close() {
        snapMotion.clear()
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
