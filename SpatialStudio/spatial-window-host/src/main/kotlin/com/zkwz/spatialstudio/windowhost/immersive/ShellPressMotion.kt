package com.zkwz.spatialstudio.windowhost

/** Freezes only navigation that existed at the beginning of one physical capture. */
internal class ShellPressMotion(private val scheduler: ShellFrameScheduler) {
    private var handled: ShellInteraction.Capture? = null

    fun begin(capture: ShellInteraction.Capture, reduced: Boolean,
        targets: () -> List<ShellTransitionTarget>) {
        if (handled === capture) return
        // Consume the press even if it starts on a still scene. Later preview motion belongs to
        // this drag and must never be mistaken for the navigation that preceded its Down.
        handled = capture
        scheduler.pauseRowForPress()
        val held = targets()
        if (held.isEmpty()) return
        scheduler.cancelTrackMotion()
        val accepted = ArrayList<ShellTransitionTarget>(held.size)
        for (target in held) {
            if (scheduler.ownsRowPose(target.id)) continue
            val lease = scheduler.acquire(target.id, ShellPoseDriver.DESKTOP) ?: continue
            val pose = target.pose
            // An exact pose stop is independent of the user's animation preference. Keep alpha
            // on its own channel, and respect every existing direct/resize/accessory lease.
            if (scheduler.presentDirect(lease, pose.position, pose.rotation, pose.scale)) accepted += target
            lease.close()
        }
        if (accepted.isNotEmpty()) scheduler.submit(ShellTransitionBatch(accepted, reduced))
    }

    fun reset() {
        if (handled == null) return
        handled = null
        scheduler.resumeRowAfterPress()
    }
}
