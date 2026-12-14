package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs

/** Legal Wayland configure rounding that must not turn a committed frame into a failed transition. */
internal const val CONTENT_SIZE_TOLERANCE_PX = 2
internal const val CONTENT_TIMEOUT_NANOS = 8_000_000_000L
private const val MAX_IN_FLIGHT_CONTENT = 2

internal enum class ShellTransitionPhase { IDLE, PRECHECK, PREPARING_CONTENT, COMMITTING, MOVING, FAILED }
internal interface ShellTransitionPort {
    fun facts(id: WindowId): ShellWindowFacts?
    /** Logical pixels the current presentation really committed; null before its first real frame. */
    fun committedPresentationSize(id: WindowId): ShellContentSize?
    /** True while a real size transaction for exactly this target is already in flight. */
    fun contentPreparationPending(id: WindowId, size: ShellContentSize): Boolean
    /** Host content shares Main for layout. Guest producers can overlap that work. */
    fun usesHostLayout(id: WindowId): Boolean
    fun ensurePresentation(id: WindowId): Boolean
    /** Starts exactly one real size transaction. Accepted is not content readiness. */
    fun requestSize(id: WindowId, size: ShellContentSize): Boolean
    fun contentPrepared(id: WindowId, size: ShellContentSize): Boolean
    fun presentationFailed(id: WindowId): Boolean
    fun publish(plan: ShellDesktopPlan)
    fun moving(): Boolean
    /**
     * Evaluated after real content/bounds/revision checks, before the joint commit.
     * True certifies the visual handoff; null keeps the old topology usable while GPU
     * production/exit is pending; false fails without publishing the new topology.
     */
    fun prepareHandoff(plan: ShellDesktopPlan): Boolean?
    /**
     * Reconcile only members whose real committed size actually moved; accepted requests and
     * uncommitted raster requests are never reported, and no fake rollback is issued.
     */
    fun repair(source: ShellDesktopPlan, resized: Set<WindowId>, reason: ShellPlanRejection)
}

/**
 * Main frame-driven transaction. External command and async handoff boundaries are validated once;
 * internal per-frame work only visits the bounded preparing set.
 */
internal class ShellTransitionCoordinator(
    private val desktop: ShellDesktop,
    private val metadata: WindowMetadataStore,
    private val port: ShellTransitionPort,
) : AutoCloseable {
    private val mutablePhase = MutableStateFlow(ShellTransitionPhase.IDLE)
    /** UI collects this directly on the shared frame/lifecycle clock; no polling coroutine. */
    val phases: StateFlow<ShellTransitionPhase> = mutablePhase.asStateFlow()
    /** Debug/read compatibility. Every write goes through one deduplicating setter. */
    val phase get() = mutablePhase.value
    private fun setPhase(value: ShellTransitionPhase) { if (mutablePhase.value != value) mutablePhase.value = value }
    var transitionId = 0L; private set
    var failure: ShellPlanRejection? = null; private set
    var failureDetail: String? = null; private set
    var failureWindow: WindowId? = null; private set
    val preparing get() = phase == ShellTransitionPhase.PRECHECK || phase == ShellTransitionPhase.PREPARING_CONTENT || phase == ShellTransitionPhase.COMMITTING
    /** Bounded body-content set of the current transaction; residency consults this, never a global phase. */
    fun preparing(id: WindowId): Boolean = id in preparingWindows
    /** Last committed plan; commands compare against it to keep affected strictly presentation-sized. */
    var applied: ShellDesktopPlan? = null; private set
    /** Plan being prepared or committed; a drag preview keeps its ghosts until this publishes. */
    internal val pendingPlan: ShellDesktopPlan? get() = pending
    private var pending: ShellDesktopPlan? = null
    /** Affected windows that really own body content: readonly previews never prepare or keep a body. */
    private val preparingWindows = sortedMapOf<WindowId, ShellPlannedWindow>(compareBy { it.raw })
    private val hostQueue = ArrayDeque<ShellPlannedWindow>()
    private val guestQueue = ArrayDeque<ShellPlannedWindow>()
    private val queued get() = hostQueue.isNotEmpty() || guestQueue.isNotEmpty()
    private class Preparation(
        val window: ShellPlannedWindow,
        val host: Boolean,
        val baseline: ShellContentSize,
        var deadline: Long,
    )
    private val inFlight = ArrayList<Preparation>(MAX_IN_FLIGHT_CONTENT)
    /** Keep each original boundary through handoff, even after its preparation slot is reused. */
    private val baselines = LinkedHashMap<WindowId, ShellContentSize>()
    private var lateSource: ShellDesktopPlan? = null
    fun affects(id: WindowId)=pending?.affected?.contains(id)==true
    /**
     * A viewport/pose-only move keeps the already certified body interactive: the same real size and
     * a committed frame need no new content transaction. Real resize, cold recovery, a failed
     * presentation and a not-yet-ready body still prepare and wait for their own first frame.
     */
    private fun needsContentPreparation(window: ShellPlannedWindow): Boolean {
        if (port.presentationFailed(window.id)) return true
        port.facts(window.id) ?: return true
        // A draft or an accepted request can move the logical geometry ahead of the real frame; only
        // the committed content size proves that this target is already on screen.
        val committed = port.committedPresentationSize(window.id) ?: return true
        if (committed.width != window.size.width || committed.height != window.size.height) return true
        return !port.contentPrepared(window.id, window.size)
    }
    fun interrupt(id: WindowId, reason: ShellPlanRejection) {
        if (affects(id)) fail(reason, window = id)
    }
    /** A failed size request may still frame later; repair its real fact, never revive its topology. */
    fun contentCommitted(id: WindowId) {
        val source = lateSource ?: return
        val baseline = baselines[id] ?: return
        val current = port.committedPresentationSize(id) ?: return
        // An old Surface frame must not consume this member's marker or any of its peers'.
        if (current == baseline) return
        baselines.remove(id)
        if (baselines.isEmpty()) lateSource = null
        port.repair(source, setOf(id), failure ?: ShellPlanRejection.CONTENT_NOT_READY)
    }
    private var closed = false
    private var paused = false
    private var pausedAt = 0L

    private fun snapGroupEntrants(plan: ShellDesktopPlan): List<WindowId> {
        val source = desktop.state.value.membership
        val destination = plan.topology.membership
        if (source === destination) return emptyList()
        return destination.keys.filter { it !in source && port.facts(it)?.canJoinEnvironment == false }
    }

    fun submit(id: Long, plan: ShellDesktopPlan): ShellCommandResult {
        if (closed) return ShellCommandResult.Rejected(ShellPlanRejection.PRESENTATION_UNAVAILABLE)
        if (preparing) return ShellCommandResult.Rejected(ShellPlanRejection.BUSY)
        if (desktop.state.value.revision != plan.sourceRevision || metadata.revision != plan.metadataRevision)
            return ShellCommandResult.Rejected(ShellPlanRejection.STALE_REVISION)
        val snapMembers = snapGroupEntrants(plan)
        if (snapMembers.isNotEmpty()) return ShellCommandResult.Rejected(ShellPlanRejection.SNAP_GROUP, snapMembers)
        if (plan.affected.any { it !in plan.windows })
            return ShellCommandResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, plan.affected.filter { it !in plan.windows })
        for (window in plan.affected) {
            val fact = port.facts(window) ?: return ShellCommandResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(window))
            if (plan.blocksModal(window, fact.modal, fact.dependentWindow))
                return ShellCommandResult.Rejected(ShellPlanRejection.MODAL_ACTIVE, listOf(window))
            if (fact.captured || fact.guestDrag || fact.resizing)
                return ShellCommandResult.Rejected(ShellPlanRejection.BUSY, listOf(window))
        }
        if (!desktop.canCommit(plan.sourceRevision, plan.topology)) {
            val closedWindow = plan.topology.membership.keys.firstOrNull { port.facts(it) == null }
            return ShellCommandResult.Rejected(
                if (closedWindow != null) ShellPlanRejection.UNKNOWN_WINDOW else ShellPlanRejection.STALE_REVISION,
                listOfNotNull(closedWindow))
        }
        transitionId = id; pending = plan; failure = null; baselines.clear()
        failureDetail=null;failureWindow=null
        lateSource = null
        for (member in plan.affected) {
            val window = plan.windows.getValue(member)
            if (window.pose != null && window.interactive && needsContentPreparation(window)) {
                preparingWindows[window.id] = window
            }
        }
        for (window in preparingWindows.values) {
            if (port.usesHostLayout(window.id)) hostQueue.addLast(window) else guestQueue.addLast(window)
        }
        setPhase(ShellTransitionPhase.PRECHECK)
        return ShellCommandResult.Accepted(id, plan)
    }

    fun tick(nowNanos: Long) {
        if (closed || paused) return
        if (phase == ShellTransitionPhase.MOVING) { if (!port.moving()) setPhase(ShellTransitionPhase.IDLE); return }
        val plan = pending ?: return
        if (desktop.state.value.revision != plan.sourceRevision || metadata.revision != plan.metadataRevision) {
            fail(ShellPlanRejection.STALE_REVISION); return
        }
        if (inFlight.isNotEmpty() || queued) {
            setPhase(ShellTransitionPhase.PREPARING_CONTENT)
            // Poll every occupied slot before starting more work. A slow window must neither block
            // its neighbour's first frame nor hide a failure that should stop the whole batch.
            for (slot in inFlight.lastIndex downTo 0) {
                pollContent(slot, nowNanos)
                if (pending !== plan) return
            }
            // Start asynchronous Guest work first. Never put two Host layout transactions
            // on Main together; the first real frame, not a timer, releases that lane.
            if (inFlight.size < MAX_IN_FLIGHT_CONTENT && queued) {
                val host = hostQueue.isNotEmpty() && inFlight.none { it.host } &&
                    (guestQueue.isEmpty() || inFlight.isNotEmpty())
                if (!host && guestQueue.isEmpty()) return
                val window = if (host) hostQueue.removeFirst() else guestQueue.removeFirst()
                val available = port.ensurePresentation(window.id)
                if (pending !== plan) return
                if (!available) return fail(ShellPlanRejection.PRESENTATION_UNAVAILABLE, window = window.id)
                val fact = port.facts(window.id) ?: return fail(ShellPlanRejection.UNKNOWN_WINDOW, window = window.id)
                val baseline = port.committedPresentationSize(window.id)
                    ?: ShellContentSize(fact.sizing.width, fact.sizing.height)
                baselines[window.id] = baseline
                // An accepted request is not a commit. Only reuse a pending request for this target.
                val accepted = port.contentPreparationPending(window.id, window.size) ||
                    port.requestSize(window.id, window.size)
                if (pending !== plan) return
                if (!accepted) {
                    baselines.remove(window.id)
                    return fail(ShellPlanRejection.INVALID_CONSTRAINTS, "size_request_rejected", window.id)
                }
                inFlight.add(Preparation(window, host, baseline, nowNanos + CONTENT_TIMEOUT_NANOS))
                pollContent(inFlight.lastIndex, nowNanos)
                if (pending !== plan) return
            }
            if (inFlight.isNotEmpty() || queued) return
        }
        setPhase(ShellTransitionPhase.COMMITTING)
        // Earlier members may have been changed or resized again while later content prepared.
        for (window in preparingWindows.values) {
            val fact = port.facts(window.id) ?: return fail(ShellPlanRejection.UNKNOWN_WINDOW, window = window.id)
            if (window.size.width !in fact.sizing.minWidth..fact.sizing.maxWidth ||
                window.size.height !in fact.sizing.minHeight..fact.sizing.maxHeight) {
                return fail(ShellPlanRejection.INVALID_CONSTRAINTS, window = window.id)
            }
            if (!port.contentPrepared(window.id, window.size)) { fail(ShellPlanRejection.CONTENT_NOT_READY,"committed_frame_changed",window.id); return }
        }
        // Async close, modal or capture can appear while content prepares; validate once at the handoff.
        for (window in plan.affected) {
            val fact = port.facts(window) ?: return fail(ShellPlanRejection.UNKNOWN_WINDOW, window = window)
            if (plan.blocksModal(window, fact.modal, fact.dependentWindow)) return fail(ShellPlanRejection.MODAL_ACTIVE, window = window)
            if (fact.captured || fact.guestDrag) return fail(ShellPlanRejection.BUSY, window = window)
        }
        if (desktop.state.value.revision != plan.sourceRevision || metadata.revision != plan.metadataRevision) {
            fail(ShellPlanRejection.STALE_REVISION); return
        }
        if (!desktop.canCommit(plan.sourceRevision, plan.topology)) { fail(ShellPlanRejection.STALE_REVISION); return }
        snapGroupEntrants(plan).firstOrNull()?.let {
            fail(ShellPlanRejection.SNAP_GROUP, window = it)
            return
        }
        // Waiting is not success. A failed frozen-frame allocation/copy must preserve the source.
        when(port.prepareHandoff(plan)) {
            null -> return
            false -> { fail(ShellPlanRejection.PRESENTATION_UNAVAILABLE,"handoff_failed"); return }
            true -> Unit
        }
        if (!metadata.commit(plan.metadataRevision, plan.metadata)) { fail(ShellPlanRejection.STALE_REVISION); return }
        check(desktop.commit(plan.sourceRevision, plan.topology)) { "validated desktop transaction became invalid on Main" }
        applied = plan
        clearPending()
        baselines.clear()
        port.publish(plan)
        setPhase(if (port.moving()) ShellTransitionPhase.MOVING else ShellTransitionPhase.IDLE)
    }

    private fun pollContent(slot: Int, nowNanos: Long) {
        val request = inFlight[slot]
        val window = request.window
        if (port.presentationFailed(window.id)) return fail(ShellPlanRejection.CONTENT_NOT_READY, "producer_failed", window.id)
        if (nowNanos > request.deadline) return fail(ShellPlanRejection.CONTENT_NOT_READY, "frame_timeout", window.id)
        // A producer can choose a different minimum. Reconcile its real boundary immediately;
        // unchanged source frames and legal configure rounding do not certify a new target.
        val committed = port.committedPresentationSize(window.id)
        if (committed != null && committed != request.baseline &&
            (abs(committed.width - window.size.width) > CONTENT_SIZE_TOLERANCE_PX ||
                abs(committed.height - window.size.height) > CONTENT_SIZE_TOLERANCE_PX)) {
            return fail(ShellPlanRejection.INVALID_CONSTRAINTS, "content_size_mismatch", window.id)
        }
        if (port.contentPrepared(window.id, window.size)) inFlight.removeAt(slot)
    }

    private fun clearPending() {
        pending = null
        preparingWindows.clear()
        hostQueue.clear()
        guestQueue.clear()
        inFlight.clear()
    }

    /** A repair that publishes its own validated plan keeps future affected sets accurate. */
    fun adopt(plan: ShellDesktopPlan?) { applied = plan }

    /** Stage clock pause freezes the content deadline instead of charging the pause as preparation time. */
    fun pause(nowNanos: Long) {
        if (paused) return
        paused = true; pausedAt = nowNanos
    }

    fun resume(nowNanos: Long) {
        if (!paused) return
        paused = false
        val elapsed = (nowNanos - pausedAt).coerceAtLeast(0)
        for (request in inFlight) request.deadline += elapsed
        pausedAt = 0
    }

    private fun fail(reason: ShellPlanRejection, detail: String = reason.name, window: WindowId? = null) {
        val source = pending ?: return
        failureDetail = detail
        failureWindow = window
        val changed = committedChanges()
        // Keep the pre-transaction free size of still-live windows before the target metadata dies.
        retainSourceFreeLayout(source)
        lateSource = source.takeIf { baselines.isNotEmpty() }
        clearPending()
        failure = reason
        setPhase(ShellTransitionPhase.FAILED)
        port.repair(source, changed, reason)
    }

    /**
     * A failed or retired transaction drops its target metadata, but the free size captured when a
     * window first joined is a source observation, not a target value. Commit only those untouched
     * `freeLayout` puts for windows that are still live and have no memory yet; target options,
     * tiled/focus memory and the target topology are never published, and nothing retries.
     */
    private fun retainSourceFreeLayout(plan: ShellDesktopPlan) {
        val keeps = LinkedHashMap<WindowId, WindowMetadataMutation.Put<ShellFreeLayoutMemory>>()
        for (mutation in plan.metadata) {
            if (mutation !is WindowMetadataMutation.Put<*>) continue
            if (mutation.key != ShellMetadata.freeLayout) continue
            val value = mutation.value as? ShellFreeLayoutMemory ?: continue
            if (metadata.get(mutation.id, ShellMetadata.freeLayout) != null) continue
            if (port.facts(mutation.id) == null) continue
            keeps[mutation.id] = WindowMetadataMutation.Put(mutation.id, ShellMetadata.freeLayout, value)
        }
        if (keeps.isEmpty()) return
        metadata.commit(metadata.revision, keeps.values.toList())
    }

    /** Consume only real changes; the remaining boundaries are the late-frame repair markers. */
    private fun committedChanges(): Set<WindowId> {
        if (baselines.isEmpty()) return emptySet()
        val changed = LinkedHashSet<WindowId>()
        val entries = baselines.iterator()
        while (entries.hasNext()) {
            val (id, baseline) = entries.next()
            val committed = port.committedPresentationSize(id) ?: continue
            if (committed != baseline) {
                changed += id
                entries.remove()
            }
        }
        return changed
    }

    override fun close() {
        pending?.let(::retainSourceFreeLayout)
        closed = true
        clearPending()
        baselines.clear()
        lateSource = null
        setPhase(ShellTransitionPhase.IDLE)
    }
}
