package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId

internal sealed interface ShellTargetId {
    data class Window(val id: WindowId) : ShellTargetId
    data class Region(val id: ShellRegionId) : ShellTargetId
}
internal enum class ShellPoseDriver { DIRECT, RESIZE, ACCESSORY, DESKTOP }
internal class ShellPoseLease internal constructor(val target: ShellTargetId, val driver: ShellPoseDriver,
    internal val epoch: Long, private val scheduler: ShellFrameScheduler) : AutoCloseable {
    val valid get() = scheduler.valid(this)
    override fun close() = scheduler.release(this)
}
internal data class ShellTransitionTarget(val id: ShellTargetId, val pose: ShellPose, val alpha: Float = 1f)
internal data class ShellTransitionBatch(val targets: List<ShellTransitionTarget>, val reducedMotion: Boolean = false)
/** A planar rectangle occupying the same grid cells throughout horizontal navigation. */
internal data class ShellRowTarget(val id: ShellTargetId, val arc: Double, val y: Double,
    val band: ShellRowTrack, val offset: Vector3, val visibility: Float)
internal data class ShellCanopyOrbitTarget(val id: ShellTargetId, val workspace: ShellCanopyWorkspace,
    val pose: ShellPose, val visibility: Float = 1f)


/** Navigation uses a window-shaped presentation but owns controls, not an application window. */
internal fun isWindowMotionFamily(family: Any) = family is WindowId && family != ShellNavigationBar.Window

/** The Stage's only final pose writer. Existing SpatialView frames remain its only clock. */
internal class ShellFrameScheduler(private val externalWindowMotion: () -> Boolean = { false }) : AutoCloseable {
    private class Entry(target: ShellTargetId, initial: ShellPose, initialAlpha: Float,
        private val publish: (Vector3, Quat, Float, Float) -> Unit) {
        val windowFamily = target is ShellTargetId.Window && isWindowMotionFamily(target.id)
        val motion = ShellMotion(initial)
        val alpha = ShellScalarMotion(initialAlpha)
        var lease: ShellPoseLease? = null
        var pending: ShellTransitionTarget? = null
        var pendingReduced = false
        var dirty = false
        val automaticTrack get() = alpha.running ||
            motion.running && (lease == null || lease?.driver == ShellPoseDriver.DESKTOP)
        // The preference can finish a track after tick. Its endpoint is not on screen until present.
        var finishing = false
        fun present(position: Vector3, rotation: Quat, scale: Float, alpha: Float) {
            publish(position, rotation, scale, alpha)
            finishing = false
        }
    }
    private val entries = LinkedHashMap<ShellTargetId, Entry>()
    private class RowMotion(val row: ShellWorkspaceId, val viewport: ShellCurvedViewport,
        val motion: ShellScalarMotion, val reference: ShellPose, val targets: List<ShellRowTarget>,
        val leases: Map<ShellTargetId, ShellPoseLease>)
    private var rowMotion: RowMotion? = null
    private class TrackMotion(val viewport: ShellCurvedViewport, val reference: ShellPose,
        val heights: List<Double>, val start: ShellTrackState, val target: ShellTrackState,
        val members: List<ShellTrackMember>, val progress: ShellScalarMotion,
        val leases: Map<ShellTargetId, ShellPoseLease>, val rows: List<ShellWorkspaceId>)
    private var trackMotion: TrackMotion? = null
    private class CanopyMember(val target: ShellCanopyOrbitTarget, val local: ShellMotion, val lease: ShellPoseLease)
    private class CanopyMotion(val orbit: ShellCanopyOrbit, val page: ShellScalarMotion,
        val members: LinkedHashMap<ShellTargetId,CanopyMember> = linkedMapOf())
    private var canopyMotion: CanopyMotion? = null
    val canopyMoving get() = canopyMotion != null
    /** Read-only page sample for fixed per-workspace visual attachments, including empty pages. */
    fun canopyPagePresentation(workspace: ShellCanopyWorkspace,base: ShellPose): Pair<ShellPose,Float>? =
        canopyMotion?.let {motion ->
            val offset=motion.page.value-workspace.ordinal
            motion.orbit.pose(base,offset) to motion.orbit.visibility(offset)
        }

    private val observers = ArrayList<(Long) -> Unit>(0)
    /** Stable for the whole tick; rebuilt only when registration changes, so a tick never copies it. */
    private var observerSnapshot: Array<(Long) -> Unit> = emptyArray()
    private var nextEpoch = 1L
    private var now = 0L
    /** Once the Stage configures motion, its preference is the only authority over batches. */
    private var reducedOverride: Boolean? = null
    private var clockStarted = false
    private var pausedAt: Long? = null
    private var closed = false
    val targetCount get() = entries.size
    val leaseCount get() = entries.values.count { it.lease != null }
    val motionCount get() = entries.values.count { it.motion.running || it.alpha.running } +
        (if (rowMotion != null) 1 else 0) + (if (trackMotion != null) 1 else 0) + (if (canopyMotion != null) 1 else 0)
    /**
     * Read after all pose writers, including afterFrame's reveal handoff. A new submit can follow
     * the final sample in the same frame. Only live group leases count, not an empty page clock,
     * a preempted epoch, or a captured drag's own grid easing.
     */
    val windowMotionActive: Boolean get() {
        if (closed) return false
        for ((target, entry) in entries) {
            if (!entry.windowFamily) continue
            if (entry.automaticTrack || entry.finishing) return true
            val pending = entry.pending
            if (pending != null && !entry.pendingReduced &&
                (pending.pose != entry.motion.presented || pending.alpha != entry.alpha.value)) return true
            val lease = entry.lease ?: continue
            if (rowMotion?.leases?.get(target) === lease || trackMotion?.leases?.get(target) === lease ||
                canopyMotion?.members?.get(target)?.lease === lease) return true
        }
        return externalWindowMotion()
    }
    val rowMoving get() = rowMotion != null
    val observerCount get() = observerSnapshot.size
    fun leases(driver: ShellPoseDriver) = entries.values.count { it.lease?.driver == driver }
    fun currentLease(target: ShellTargetId): ShellPoseLease? = entries[target]?.lease

    fun bindWindow(window: ModelWindow): AutoCloseable = bindWithAlpha(window.poseTarget, window.shellPose(), window.desktopAlpha) { p, q, s, a ->
        window.applyPresentedPose(p, q, s)
        window.applyDesktopAlpha(a)
    }

    fun bind(target: ShellTargetId, initial: ShellPose, present: (Vector3, Quat, Float, Float) -> Unit): AutoCloseable {
        return bindWithAlpha(target, initial, 1f, present)
    }

    private fun bindWithAlpha(target: ShellTargetId, initial: ShellPose, alpha: Float,
        present: (Vector3, Quat, Float, Float) -> Unit): AutoCloseable {
        check(!closed)
        val entry = Entry(target, initial, alpha, present)
        // A target bound while the Stage is paused joins the same frozen clock, so resume translates it too.
        pausedAt?.let { entry.motion.pause(it); entry.alpha.pause(it) }
        entries.put(target, entry)?.lease = null
        return AutoCloseable { if (entries[target] === entry) remove(target) }
    }

    /**
     * One driver owns a target. A desktop-level request may preempt a running desktop lease (new
     * epoch) but never an active direct/resize/accessory gesture.
     */
    fun acquire(target: ShellTargetId, driver: ShellPoseDriver): ShellPoseLease? {
        val entry = entries[target] ?: return null
        val old = entry.lease
        if (old != null && old.driver != driver && driver != ShellPoseDriver.DIRECT && driver != ShellPoseDriver.RESIZE &&
            old.driver != ShellPoseDriver.DESKTOP) return null
        entry.motion.interrupt()
        entry.pending = null
        entry.dirty = true
        return ShellPoseLease(target, driver, nextEpoch++, this).also { entry.lease = it }
    }

    fun valid(lease: ShellPoseLease): Boolean = entries[lease.target]?.lease === lease && !closed
    internal fun release(lease: ShellPoseLease) { entries[lease.target]?.takeIf { it.lease === lease }?.lease = null }

    fun presentDirect(lease: ShellPoseLease, position: Vector3, rotation: Quat, scale: Float, alpha: Float? = null): Boolean {
        if (!valid(lease)) return false
        val entry = entries.getValue(lease.target)
        entry.motion.snap(ShellPose(position, rotation, scale))
        if(alpha!=null)entry.alpha.target(alpha,now,reduced=true)
        entry.pending = null
        entry.dirty = false
        entry.present(position, rotation, scale, entry.alpha.value)
        return true
    }
    /** A captured managed drag may ease toward a grid target without yielding its pose lease. */
    fun animateOwned(lease: ShellPoseLease,pose: ShellPose,reduced: Boolean=false): Boolean {
        if(!valid(lease))return false
        val entry=entries.getValue(lease.target)
        entry.motion.target(pose,now,reducedOverride ?: reduced)
        entry.pending=null;entry.dirty=true
        return true
    }
    /** Opacity handoff does not take a captured pose lease from its owner. */
    fun setAlpha(target: ShellTargetId,alpha: Float) {
        val entry=entries[target]?:return
        entry.alpha.target(alpha,now,reduced=true)
        val pose=entry.motion.presented
        entry.present(pose.position,pose.rotation,pose.scale,entry.alpha.value)
    }
    /** A desktop handoff retires prior replay ownership but keeps the current pose trajectory. */
    fun fade(target: ShellTargetId,alpha: Float): Boolean {
        val entry=entries[target]?:return false
        if(entry.lease?.driver?.let {it!=ShellPoseDriver.DESKTOP}==true)return false
        entry.lease=ShellPoseLease(target,ShellPoseDriver.DESKTOP,nextEpoch++,this)
        entry.pending?.let {entry.pending=it.copy(alpha=alpha)}
        entry.alpha.target(alpha,now,reducedOverride==true)
        entry.dirty=true
        return true
    }

    /**
     * The Stage's motion preference, set from its frame loop so batches queued by older plans
     * cannot override a newer setting. Enabling reduced motion completes desktop tracks that are
     * already running instead of leaving them to finish at their own pace; captured direct and
     * resize poses keep their lease. Owned grid motion completes; raw direct values stay unchanged.
     * The opacity handoff channel finishes for any driver. Nothing is written here: [tick] presents the next real frame.
     */
    fun configureMotion(reduced: Boolean) {
        if (reducedOverride == reduced) return
        reducedOverride = reduced
        if (reduced) {
            rowMotion?.motion?.finish()
            trackMotion?.progress?.finish()
            canopyMotion?.let { motion -> motion.page.finish();motion.members.values.forEach {it.local.finish()} }
        }
        for (entry in entries.values) {
            if (entry.pending != null) entry.pendingReduced = reduced
            if (!reduced) continue
            if (entry.automaticTrack) entry.finishing = true
            if (entry.lease?.driver == ShellPoseDriver.DESKTOP || entry.motion.running) entry.motion.finish()
            entry.alpha.finish()
            entry.dirty = true
        }
    }

    /**
     * Retargets desktop motion. A normal batch renews the desktop epoch without resetting the
     * current value or velocity; [owner] lets a bounded replayer keep its own lease while it
     * submits. Any other desktop submit therefore invalidates that replayer. A Stage-wide
     * [configureMotion] preference wins over the batch flag.
     */
    fun submit(batch: ShellTransitionBatch, owner: ShellPoseLease? = null) {
        if (closed) return
        val reduced = reducedOverride ?: batch.reducedMotion
        for (target in batch.targets) {
            val entry = entries[target.id] ?: continue
            val lease = entry.lease
            if (lease != null && lease.driver != ShellPoseDriver.DESKTOP) continue
            // Ownership is renewed now; a not-yet-started clock only defers the target's epoch.
            if (lease == null || lease !== owner) entry.lease = ShellPoseLease(target.id, ShellPoseDriver.DESKTOP, nextEpoch++, this)
            if (!clockStarted) { entry.pending = target; entry.pendingReduced = reduced; entry.dirty = true; continue }
            if (reduced && entry.automaticTrack) entry.finishing = true
            entry.motion.target(target.pose, now, reduced)
            entry.alpha.target(target.alpha, now, reduced)
            entry.dirty = true
        }
    }

    /**
     * One shared grid focus drives every member of a row. The row motion owns the entries' leases
     * while it runs, so a mid-flight press still freezes the pose actually on screen. Reduced motion
     * leaves the caller's ordinary batch in charge.
     */
    fun submitRow(row: ShellWorkspaceId, viewport: ShellCurvedViewport, fromFocus: Double, toFocus: Double,
        reference: ShellPose, targets: List<ShellRowTarget>, reduced: Boolean) {
        if (closed) return
        rowMotion?.let(::releaseRowLeases)
        rowMotion = null
        if ((reducedOverride ?: reduced) || fromFocus == toFocus || targets.isEmpty()) return
        val accepted = ArrayList<ShellRowTarget>(targets.size)
        val leases = LinkedHashMap<ShellTargetId, ShellPoseLease>(targets.size)
        for (target in targets) {
            val entry = entries[target.id] ?: continue
            val current = entry.lease
            // A direct/resize/accessory gesture owns its target; a row animation must not steal it.
            if (current != null && current.driver != ShellPoseDriver.DESKTOP) continue
            val lease = ShellPoseLease(target.id, ShellPoseDriver.DESKTOP, nextEpoch++, this)
            entry.lease = lease
            entry.pending = null
            entry.dirty = true
            leases[target.id] = lease
            accepted += target
        }
        if (accepted.isEmpty()) return
        val motion = ShellScalarMotion(fromFocus.toFloat())
        motion.target(toFocus.toFloat(), now)
        rowMotion = RowMotion(row, viewport, motion, reference, accepted, leases)
    }

    fun rowFocus(row: ShellWorkspaceId): Double? =
        rowMotion?.takeIf { it.row == row }?.motion?.value?.toDouble()

    // A click must keep the committed destination and the leases of the moving row.
    fun pauseRowForPress() { rowMotion?.motion?.pause(now) }
    fun resumeRowAfterPress() { if (pausedAt == null) rowMotion?.motion?.resume(now) }
    fun ownsRowPose(target: ShellTargetId): Boolean {
        val lease = rowMotion?.leases?.get(target) ?: return false
        return valid(lease)
    }

    /** Stops the rigid focus motion when its row is named; presented values stay intact. */
    fun cancelRowMotion(rows: Set<ShellWorkspaceId> = rowMotion?.let { setOf(it.row) } ?: emptySet()) {
        val motion = rowMotion ?: return
        if (closed || motion.row !in rows) return
        releaseRowLeases(motion)
        rowMotion = null
    }

    private fun releaseRowLeases(motion: RowMotion) {
        for ((id, lease) in motion.leases) {
            val entry = entries[id] ?: continue
            if (entry.lease === lease) entry.lease = null
        }
    }

    /** Current interpolated band state, used to retarget a rapid second focus switch. */
    fun trackState(): ShellTrackState? = trackMotion?.let {
        it.start.lerp(it.target, it.progress.value)
    }

    fun trackProfiles(): Map<ShellWorkspaceId, ShellRowTrack> = trackMotion?.let { motion ->
        val tracks = motion.start.lerp(motion.target, motion.progress.value).tracks(motion.heights)
        motion.rows.mapIndexed { index, id -> id to tracks[index] }.toMap()
    }.orEmpty()

    /**
     * Animates the old per-track boundaries and pitches. Every intermediate pose uses its own
     * track profile; shared connection boundaries remain continuous.
     */
    fun submitTracks(viewport: ShellCurvedViewport, reference: ShellPose, heights: List<Double>,
        start: ShellTrackState, target: ShellTrackState, members: List<ShellTrackMember>,
        reduced: Boolean, rows: List<ShellWorkspaceId> = emptyList()) {
        if (closed) return
        cancelTrackMotion()
        if ((reducedOverride ?: reduced) || start == target || members.isEmpty()) return
        val accepted = ArrayList<ShellTrackMember>(members.size)
        val leases = LinkedHashMap<ShellTargetId, ShellPoseLease>(members.size)
        for (member in members) {
            val id = ShellTargetId.Window(member.id)
            val entry = entries[id] ?: continue
            val current = entry.lease
            if (current != null && current.driver != ShellPoseDriver.DESKTOP) continue
            val lease = ShellPoseLease(id, ShellPoseDriver.DESKTOP, nextEpoch++, this)
            entry.lease = lease
            entry.pending = null
            entry.dirty = true
            leases[id] = lease
            accepted += member
        }
        if (accepted.isEmpty()) return
        val progress = ShellScalarMotion(0f)
        progress.target(1f, now)
        trackMotion = TrackMotion(viewport, reference, heights, start, target, accepted, progress, leases, rows)
    }

    /** Stops the track motion without changing the presented poses; a press can then freeze them. */
    fun cancelTrackMotion() {
        val motion = trackMotion ?: return
        trackMotion = null
        for ((id, lease) in motion.leases) {
            val entry = entries[id] ?: continue
            if (entry.lease === lease) entry.lease = null
        }
    }

    /** A single scroll coordinate drives all live pages, including a quick reversal/second switch. */
    fun canopyPagePosition(orbit: ShellCanopyOrbit, fallback: ShellCanopyWorkspace): Float =
        canopyMotion?.takeIf { it.orbit == orbit }?.page?.value ?: fallback.ordinal.toFloat()

    fun submitCanopyOrbit(orbit: ShellCanopyOrbit, previous: ShellCanopyWorkspace, next: ShellCanopyWorkspace,
        targets: List<ShellCanopyOrbitTarget>) {
        if (closed) return
        if (canopyMotion?.orbit != orbit) cancelCanopyOrbit()
        val group = canopyMotion ?: CanopyMotion(orbit,ShellScalarMotion(previous.ordinal.toFloat()))
        for (target in targets) {
            val entry = entries[target.id] ?: continue
            if (entry.lease?.driver?.let { it != ShellPoseDriver.DESKTOP } == true) continue
            val old = group.members[target.id]
            val offset = group.page.value - target.workspace.ordinal
            // Undo the sampled rigid rotation first, so a member still settling its layout or
            // returning from an interrupted switch starts at exactly its currently displayed pose.
            val local = if (old != null && old.lease === entry.lease && old.target.workspace == target.workspace) old.local
                else ShellMotion(orbit.pose(entry.motion.presented,-offset))
            local.target(target.pose,now,reducedOverride == true)
            val lease = ShellPoseLease(target.id,ShellPoseDriver.DESKTOP,nextEpoch++,this)
            entry.lease = lease
            entry.pending = null
            entry.motion.interrupt()
            entry.alpha.target(entry.alpha.value,now,reduced = true)
            group.members[target.id] = CanopyMember(target,local,lease)
        }
        // The page trajectory belongs to the workspace even when both pages have no application windows.
        group.page.target(next.ordinal.toFloat(),now,reducedOverride == true)
        canopyMotion = group
    }

    /** Finish one already-committed page before an immediate mode or reduced-motion handoff. */
    fun finishCanopyOrbit() {
        val group = canopyMotion ?: return
        group.page.finish()
        group.members.values.forEach { it.local.finish() }
        tickCanopyOrbit(now)
    }

    fun cancelCanopyOrbit() {
        val group = canopyMotion ?: return
        for ((id,member) in group.members) {
            if (entries[id]?.lease === member.lease) entries[id]?.lease = null
        }
        canopyMotion = null
    }

    private fun tickCanopyOrbit(nowNanos: Long) {
        val group = canopyMotion ?: return
        group.page.tick(nowNanos)
        val iterator = group.members.iterator()
        while (iterator.hasNext()) {
            val (id,member) = iterator.next()
            val entry = entries[id]
            if (entry == null || entry.lease !== member.lease) {iterator.remove();continue}
            member.local.tick(nowNanos)
            val offset = group.page.value - member.target.workspace.ordinal
            val pose = group.orbit.pose(member.local.presented,offset)
            entry.motion.snap(pose)
            entry.alpha.target(member.target.visibility * group.orbit.visibility(offset),nowNanos,reduced = true)
            entry.present(pose.position,pose.rotation,pose.scale,entry.alpha.value)
            entry.dirty = false
        }
        if (!group.page.running && group.members.values.none {it.local.running})
            cancelCanopyOrbit()
    }

    fun moving(target: ShellTargetId): Boolean =
        entries[target]?.let { it.motion.running || it.alpha.running } == true ||
            ownsRowPose(target) || trackMotion?.leases?.containsKey(target) == true ||
            canopyMotion?.members?.get(target)?.lease?.let { entries[target]?.lease === it } == true
    /** The pose this target actually presents now; a new press freezes exactly this value. */
    fun presented(target: ShellTargetId): ShellPose? = entries[target]?.motion?.presented

    fun tick(nowNanos: Long) {
        // A paused Stage never advances its presented clock; resume translates the frozen epoch.
        if (closed || pausedAt != null) return
        now = nowNanos
        if (!clockStarted) {
            clockStarted = true
            for (entry in entries.values) entry.pending?.let { target ->
                entry.pending = null
                entry.motion.target(target.pose, nowNanos, entry.pendingReduced)
                entry.alpha.target(target.alpha, nowNanos, entry.pendingReduced)
            }
        }
        trackMotion?.let { motion ->
            motion.progress.tick(nowNanos)
            val bands = motion.start.lerp(motion.target, motion.progress.value).tracks(motion.heights)
            for (member in motion.members) {
                val id = ShellTargetId.Window(member.id)
                val lease = motion.leases[id] ?: continue
                val entry = entries[id] ?: continue
                if (entry.lease !== lease) continue
                val band = bands.getOrNull(member.rowIndex) ?: continue
                val pose = member.presentedPose(motion.viewport, motion.reference, band, motion.progress.value)
                entry.motion.snap(pose)
                entry.alpha.target(member.presentedAlpha(motion.progress.value), nowNanos, reduced = true)
                entry.present(pose.position, pose.rotation, pose.scale, entry.alpha.value)
                entry.dirty = false
            }
            if (!motion.progress.running) {
                for ((id, lease) in motion.leases) {
                    val entry = entries[id] ?: continue
                    if (entry.lease === lease) entry.lease = null
                }
                trackMotion = null
            }
        }
        rowMotion?.let { row ->
            row.motion.tick(nowNanos)
            val focus = row.motion.value.toDouble()
            for (target in row.targets) {
                val lease = row.leases[target.id] ?: continue
                val entry = entries[target.id] ?: continue
                if (entry.lease !== lease) continue
                val local = row.viewport.trackPoint(target.arc, target.y, focus, target.band)
                    .compose(ShellPose(target.offset * -1f))
                val pose = row.reference.compose(local)
                entry.motion.snap(pose)
                entry.alpha.target(target.visibility, nowNanos, reduced = true)
                entry.present(pose.position, pose.rotation, pose.scale, entry.alpha.value)
                entry.dirty = false
            }
            if (!row.motion.running) {
                releaseRowLeases(row)
                rowMotion = null
            }
        }
        tickCanopyOrbit(nowNanos)
        for (entry in entries.values) {
            if (entry.lease?.driver != ShellPoseDriver.DESKTOP && !entry.dirty && !entry.alpha.running && !entry.motion.running) continue
            val changed = entry.motion.tick(nowNanos)
            val oldAlpha = entry.alpha.value
            entry.alpha.tick(nowNanos)
            if (changed || oldAlpha != entry.alpha.value || entry.dirty) {
                val pose = entry.motion.presented
                entry.present(pose.position, pose.rotation, pose.scale, entry.alpha.value)
                entry.dirty = false
            }
        }
        // A snapshot listener may close itself mid-tick; every observer still sees this frame once.
        val snapshot = observerSnapshot
        if (snapshot.isNotEmpty()) for (observer in snapshot) observer(nowNanos)
    }

    fun registerFrameObserver(listener: (Long) -> Unit): AutoCloseable {
        check(!closed)
        observers += listener
        observerSnapshot = observers.toTypedArray()
        return ObserverRegistration(this, listener)
    }

    private fun unregisterFrameObserver(listener: (Long) -> Unit) {
        observers.remove(listener)
        observerSnapshot = observers.toTypedArray()
    }

    /** Holds no strong reference to the Stage, so a debug observer cannot retain an Activity. */
    private class ObserverRegistration(scheduler: ShellFrameScheduler, private val listener: (Long) -> Unit) : AutoCloseable {
        private val scheduler = java.lang.ref.WeakReference(scheduler)
        override fun close() { scheduler.get()?.unregisterFrameObserver(listener) }
    }

    fun pause(nowNanos: Long) {
        if (pausedAt != null) return
        // Freeze at the last frame this Stage actually presented; never at an arbitrary wall clock.
        val at = if (clockStarted) now else nowNanos
        pausedAt = at; now = at
        for (entry in entries.values) { entry.motion.pause(at); entry.alpha.pause(at) }
        rowMotion?.motion?.pause(at)
        trackMotion?.progress?.pause(at)
        canopyMotion?.let { motion -> motion.page.pause(at);motion.members.values.forEach {it.local.pause(at)} }
    }

    fun resume(nowNanos: Long) {
        if (pausedAt == null) return
        for (entry in entries.values) { entry.motion.resume(nowNanos); entry.alpha.resume(nowNanos) }
        rowMotion?.motion?.resume(nowNanos)
        trackMotion?.progress?.resume(nowNanos)
        canopyMotion?.let { motion -> motion.page.resume(nowNanos);motion.members.values.forEach {it.local.resume(nowNanos)} }
        now = nowNanos; pausedAt = null
    }

    fun remove(target: ShellTargetId) { entries.remove(target)?.lease = null }

    override fun close() {
        closed = true
        observers.clear()
        observerSnapshot = emptyArray()
        entries.clear()
        rowMotion = null
        trackMotion = null
        canopyMotion = null
    }
}
