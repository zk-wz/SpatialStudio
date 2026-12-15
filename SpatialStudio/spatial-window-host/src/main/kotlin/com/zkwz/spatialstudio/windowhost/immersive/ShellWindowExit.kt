package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId

/** One Stage-clock exit owns only presentation; completion performs the original hide/remove operation. */
internal class ShellWindowExit(private val scene: ImmersiveScene) {
    private class Exit(val window: ModelWindow, val pose: ShellPose, val alpha: Float,
        val minimizing: Boolean, val lease: ShellPoseLease, val wasFocused: Boolean, val complete: (Boolean) -> Unit) {
        val motion = ShellPreviewFade(360_000_000L)
    }
    private val exits = linkedMapOf<WindowId, Exit>()
    private val reduced get() = (scene.activity.applicationContext as SpatialWindowHostProvider).desktopPreferences.reducedMotion

    val active get() = exits.isNotEmpty()
    fun running(id: WindowId) = id in exits
    fun closing(id: WindowId) = exits[id]?.minimizing == false

    fun start(window: ModelWindow, minimizing: Boolean, complete: (Boolean) -> Unit) {
        if (reduced || !(scene.acceptsInput || minimizing && scene.onboarding.canMinimizeDemo(window.id)) || !window.placed || window.minimized ||
            !window.root.enabledInHierarchy || window.desktopAlpha <= .001f) {
            complete(false)
            return
        }
        scene.releaseInput(window)
        window.interruptMotion()
        scene.windowSnap.retired(window.id)
        val lease = scene.scheduler.acquire(window.poseTarget, ShellPoseDriver.DESKTOP)
        if (lease == null) { complete(false); return }
        val exit = Exit(window, window.shellPose(), window.desktopAlpha, minimizing, lease, scene.focused == window.id, complete)
        exits[window.id] = exit
        if (exit.wasFocused) scene.activate(null)
        exit.motion.target(true, scene.frameTimeNanos, reduced)
        scene.invalidateMasks()
    }

    fun tick() {
        exits.keys.toList().forEach { id ->
            val exit = exits[id] ?: return@forEach
            exit.motion.target(true, scene.frameTimeNanos, reduced)
            val progress = exit.motion.value
            val pose = smallContainerExitPose(exit.pose, exit.window.geometry.heightM, exit.minimizing, progress)
            scene.scheduler.presentDirect(exit.lease, pose.position, pose.rotation, pose.scale, exit.alpha * (1f - progress))
            if (progress == 1f || !exit.lease.valid) finish(id)
        }
    }

    fun finish(id: WindowId) {
        val exit = exits.remove(id) ?: return
        // Restore the layout reference invisibly before group promotion or presentation memory.
        val pose = exit.pose
        scene.scheduler.presentDirect(exit.lease, pose.position, pose.rotation, pose.scale, 0f)
        exit.lease.close()
        exit.complete(exit.wasFocused && scene.focused == null && scene.acceptsInput)
    }

    fun finishAll() = exits.keys.toList().forEach(::finish)
}

internal fun smallContainerExitPose(pose: ShellPose, height: Float, minimizing: Boolean, progress: Float): ShellPose =
    if (!minimizing) pose.copy(scale = pose.scale * (1f - .14f * progress))
    else pose.minimizedBackward(height, progress).let { tilted ->
        val scale = pose.scale * (1f - .14f * progress)
        tilted.copy(position = tilted.position + tilted.rotation.rotateVector(
            Vector3(0f, height * (scale - pose.scale) / 2f, 0f)), scale = scale)
    }
