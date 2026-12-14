package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTransitionCoordinatorTest {
    private val a = WindowId("win-a")
    private val b = WindowId("win-b")
    private val c = WindowId("win-c")
    private val d = WindowId("win-d")
    private val resized = ShellContentSize(400, 140)

    @Test fun hostReadinessMatchesTheCommittedLogicalSizeAndBothRevisions() {
        val logical = ShellContentSize(1600, 1120)
        val fittedRaster = ShellContentSize(1280, 896)
        assertTrue(hostFrameMatchesLogicalSize(logical, logical, 7L, 7L, 7L))
        assertFalse(hostFrameMatchesLogicalSize(fittedRaster, logical, 7L, 7L, 7L))
        assertFalse(hostFrameMatchesLogicalSize(logical, null, 7L, 7L, 7L))
        assertFalse(hostFrameMatchesLogicalSize(logical, logical, 7L, 7L, 6L))
        assertFalse(hostFrameMatchesLogicalSize(logical, logical, 7L, 8L, 7L))
    }

    /**
     * Real commit state is separate from request acceptance: only [commit] moves the committed
     * boundary, exactly like a presentation that framed at its target geometry.
     */
    private class FakePort(
        var factsById: Map<WindowId, ShellWindowFacts>,
        var prepared: (WindowId) -> Boolean = { true },
        var onRequest: (WindowId) -> Unit = {},
    ) : ShellTransitionPort {
        var published: ShellDesktopPlan? = null
        var repaired: Pair<Set<WindowId>, ShellPlanRejection>? = null
        val requests = ArrayList<Pair<WindowId, ShellContentSize>>()
        val committed = LinkedHashMap<WindowId, ShellContentSize>()
        /** Requests accepted but not yet committed, exactly like a live target awaiting its frame. */
        val pendingTargets = LinkedHashMap<WindowId, ShellContentSize>()
        var failed: Set<WindowId> = emptySet()
        var rejected: WindowId? = null
        /** Real exit-state of the pure model: true until a test simulates a still-fading source. */
        var handoffReady = true
        var handoffFailed=false
        override fun facts(id: WindowId) = factsById[id]
        override fun committedPresentationSize(id: WindowId) = committed[id]
        override fun contentPreparationPending(id: WindowId, size: ShellContentSize) = pendingTargets[id] == size
        var hosts: Set<WindowId> = emptySet()
        override fun usesHostLayout(id: WindowId) = id in hosts
        override fun ensurePresentation(id: WindowId) = true
        override fun requestSize(id: WindowId, size: ShellContentSize): Boolean {
            requests += id to size
            if (id == rejected) return false
            pendingTargets[id] = size
            onRequest(id)
            return true
        }
        /** Simulates the presentation really committing a frame at [size]. */
        fun commit(id: WindowId, size: ShellContentSize) {
            committed[id] = size
            pendingTargets.remove(id)
            factsById[id]?.let { factsById = factsById + (id to it.copy(sizing = it.sizing.copy(width = size.width, height = size.height))) }
        }
        override fun contentPrepared(id: WindowId, size: ShellContentSize) = prepared(id)
        override fun presentationFailed(id: WindowId) = id in failed
        override fun publish(plan: ShellDesktopPlan) { published = plan }
        override fun moving() = false
        /** Pure-model default: no visible exit process, so the gate is free. */
        override fun prepareHandoff(plan: ShellDesktopPlan): Boolean? = if(handoffFailed)false else if(handoffReady)true else null
        override fun repair(source: ShellDesktopPlan, resized: Set<WindowId>, reason: ShellPlanRejection) {
            repaired = resized to reason
        }
    }

    private fun topology(first: WindowId, second: WindowId? = null) = topology(listOfNotNull(first, second))

    private fun topology(ids: List<WindowId>): ShellDesktopSnapshot {
        val row = desktopRow(1, *ids.mapIndexed { i, id -> desktopColumn(i + 1L, desktopSlot(id), width = 30) }.toTypedArray())
        return tiledTopology(row, desktopRow(2), desktopRow(3), active = row.id, selected = ids.first())
    }

    private fun plan(target: ShellDesktopSnapshot, window: ShellPlannedWindow, affected: Set<WindowId> = setOf(window.id)) =
        desktopPlan(0, topology = target, windows = mapOf(window.id to window), affected = affected)

    private fun coordinator(port: FakePort) =
        ShellTransitionCoordinator(ShellDesktop { true }, WindowMetadataStore { true }, port)

    private fun resizePlan(ids: List<WindowId>) = desktopPlan(0, topology = topology(ids),
        windows = ids.associateWith { plannedWindow(it, ShellPose(Vector3.ZERO), size = resized) })

    private fun waitingPort(ids: List<WindowId>) = FakePort(ids.associateWith { desktopFact(it) }).apply {
        prepared = { committed[it] == resized }
    }

    @Test fun hostLayoutWaitsForItsOwnFrameWhileLinuxCanProgress() {
        val ids = listOf(a, b, c)
        val port = waitingPort(ids).apply { hosts = setOf(a, b) }
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(1)
        assertEquals(listOf(c to resized, a to resized), port.requests)
        port.commit(c, resized)
        coordinator.tick(2)
        assertEquals(setOf(a), port.pendingTargets.keys)
        assertNull(port.published)
        port.commit(a, resized)
        coordinator.tick(3)
        assertEquals(setOf(b), port.pendingTargets.keys)
        assertNull(port.published)
        port.commit(b, resized)
        coordinator.tick(4)
        assertNotNull(port.published)
    }

    @Test fun failureDoesNotStartQueuedHostOrLeaveItInTheNextTransaction() {
        val port = waitingPort(listOf(a, b)).apply { hosts = setOf(a, b) }
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(listOf(a, b)))
        coordinator.tick(0)
        port.failed = setOf(a)
        coordinator.tick(1)
        assertEquals(ShellTransitionPhase.FAILED, coordinator.phase)
        assertEquals(listOf(a to resized), port.requests)
        port.failed = emptySet()
        port.commit(a, resized)
        coordinator.submit(2, resizePlan(listOf(a)))
        coordinator.tick(2)
        assertEquals(listOf(a to resized), port.requests)
        assertNotNull(port.published)
    }

    @Test fun fourWindowsOverlapInPairsAndOnlyPublishAfterAllRealFramesAndHandoff() {
        val ids = listOf(d, c, b, a)
        val port = waitingPort(ids).apply { handoffReady = false }
        val desktop = ShellDesktop { true }
        val metadata = WindowMetadataStore { true }.also(ShellMetadata::register)
        val coordinator = ShellTransitionCoordinator(desktop, metadata, port)
        val options = ShellWindowOptions(pinned = true)
        val plan = resizePlan(ids).copy(metadata = listOf(WindowMetadataMutation.Put(a, ShellMetadata.windowOptions, options)))
        assertTrue(coordinator.submit(1, plan) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        assertEquals(listOf(a to resized), port.requests)
        coordinator.tick(1)
        coordinator.tick(2)
        assertEquals(listOf(a, b), port.requests.map { it.first })
        // The second member finishes first. Its slot is reusable without waiting for a.
        port.commit(b, resized)
        coordinator.tick(3)
        assertEquals(setOf(a, c), port.pendingTargets.keys)
        assertTrue(ids.all { coordinator.preparing(it) })
        port.commit(c, resized)
        coordinator.tick(4)
        assertEquals(setOf(a, d), port.pendingTargets.keys)
        port.commit(d, resized)
        coordinator.tick(5)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT, coordinator.phase)
        assertNull(port.published)
        port.commit(a, resized)
        coordinator.tick(6)
        assertEquals(ShellTransitionPhase.COMMITTING, coordinator.phase)
        assertEquals(0L, desktop.state.value.revision)
        assertNull(metadata.get(a, ShellMetadata.windowOptions))
        port.handoffReady = true
        coordinator.tick(7)
        assertEquals(listOf(a, b, c, d), port.requests.map { it.first })
        assertEquals(plan, port.published)
        assertEquals(1L, desktop.state.value.revision)
        assertEquals(options, metadata.get(a, ShellMetadata.windowOptions))
        assertFalse(ids.any { coordinator.preparing(it) })
    }

    @Test fun simultaneousFramesOnlyStartOneMoreEndpointPerTickAndReuseAnExactPendingTarget() {
        val ids = listOf(a, b, c, d)
        val port = waitingPort(ids)
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(1)
        port.commit(a, resized)
        port.commit(b, resized)
        coordinator.tick(2)
        assertEquals(listOf(a, b, c), port.requests.map { it.first })
        port.pendingTargets[d] = resized
        coordinator.tick(3)
        port.commit(c, resized)
        coordinator.tick(4)
        assertNull(port.published)
        port.commit(d, resized)
        coordinator.tick(5)
        assertNotNull(port.published)
        assertEquals(listOf(a, b, c), port.requests.map { it.first })
    }

    @Test fun pauseShiftsBothDeadlinesWithoutGivingTheSecondWindowTheFirstDeadline() {
        val ids = listOf(a, b)
        val port = waitingPort(ids)
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(2_000_000_000)
        coordinator.pause(3_000_000_000)
        coordinator.tick(23_000_000_000)
        coordinator.resume(23_000_000_000)
        port.commit(a, resized)
        coordinator.tick(28_000_000_000)
        coordinator.tick(29_000_000_000)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT, coordinator.phase)
        coordinator.tick(30_000_000_001)
        assertEquals("frame_timeout", coordinator.failureDetail)
        assertEquals(b, coordinator.failureWindow)
        assertEquals(setOf(a) to ShellPlanRejection.CONTENT_NOT_READY, port.repaired)
        assertNull(port.published)
    }

    @Test fun youngerFrameCannotRefillBeforeAnOlderTimeoutIsHandled() {
        val ids = listOf(a, b, c)
        val port = waitingPort(ids)
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(1_000_000_000)
        port.commit(b, resized)
        coordinator.tick(CONTENT_TIMEOUT_NANOS + 1)
        assertEquals(a, coordinator.failureWindow)
        assertEquals("frame_timeout", coordinator.failureDetail)
        assertEquals(listOf(a, b), port.requests.map { it.first })
        assertEquals(setOf(b) to ShellPlanRejection.CONTENT_NOT_READY, port.repaired)
    }

    @Test fun secondProducerMismatchRepairsEveryMovedBoundaryIncludingReusedSlots() {
        val ids = listOf(a, b, c, d)
        val port = waitingPort(ids)
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(1)
        port.commit(a, resized)
        coordinator.tick(2)
        port.commit(b, resized)
        port.commit(c, ShellContentSize(600, 200))
        coordinator.tick(3)
        assertEquals("content_size_mismatch", coordinator.failureDetail)
        assertEquals(c, coordinator.failureWindow)
        assertEquals(setOf(a, b, c) to ShellPlanRejection.INVALID_CONSTRAINTS, port.repaired)
        assertEquals(listOf(a, b, c), port.requests.map { it.first })
        assertNull(port.published)
    }

    @Test fun rejectionInTheSecondSlotPreservesOnlyTheAcceptedPeersLateFrame() {
        val ids = listOf(a, b, c)
        val port = waitingPort(ids).apply { rejected = b }
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(1)
        assertEquals(b, coordinator.failureWindow)
        assertEquals("size_request_rejected", coordinator.failureDetail)
        assertTrue(port.repaired!!.first.isEmpty())
        port.commit(b, resized)
        coordinator.contentCommitted(b)
        assertTrue(port.repaired!!.first.isEmpty())
        port.commit(a, resized)
        coordinator.contentCommitted(a)
        assertEquals(setOf(a) to ShellPlanRejection.INVALID_CONSTRAINTS, port.repaired)
        assertNull(port.published)
    }

    @Test fun interruptDuringSecondRequestKeepsIndependentLateFrameMarkersAndStopsRefill() {
        val ids = listOf(a, b, c)
        val port = waitingPort(ids)
        val coordinator = coordinator(port)
        val originalB = ShellContentSize(560, 180)
        port.committed[b] = originalB
        port.onRequest = { if (it == b) coordinator.interrupt(b, ShellPlanRejection.MODAL_ACTIVE) }
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(1)
        coordinator.tick(2)
        assertEquals(ShellTransitionPhase.FAILED, coordinator.phase)
        assertEquals(b, coordinator.failureWindow)
        assertFalse(ids.any { coordinator.preparing(it) })
        assertEquals(listOf(a, b), port.requests.map { it.first })
        port.commit(b, originalB)
        coordinator.contentCommitted(b)
        assertTrue(port.repaired!!.first.isEmpty())
        port.commit(b, resized)
        coordinator.contentCommitted(b)
        assertEquals(setOf(b) to ShellPlanRejection.MODAL_ACTIVE, port.repaired)
        port.commit(a, resized)
        coordinator.contentCommitted(a)
        coordinator.contentCommitted(b)
        assertEquals(setOf(a) to ShellPlanRejection.MODAL_ACTIVE, port.repaired)
        assertNull(coordinator.applied)
        assertNull(port.published)
    }

    @Test fun closingWithTwoPendingFramesRetiresBothAndNeverStartsTheQueueTail() {
        val ids = listOf(a, b, c)
        val port = waitingPort(ids)
        val coordinator = coordinator(port)
        coordinator.submit(1, resizePlan(ids))
        coordinator.tick(0)
        coordinator.tick(1)
        coordinator.close()
        for (id in listOf(a, b)) {
            port.commit(id, resized)
            coordinator.contentCommitted(id)
        }
        coordinator.tick(2)
        assertEquals(listOf(a, b), port.requests.map { it.first })
        assertFalse(ids.any { coordinator.preparing(it) })
        assertEquals(ShellTransitionPhase.IDLE, coordinator.phase)
        assertNull(port.repaired)
        assertNull(port.published)
    }

    @Test fun contentHandoffAndJointCommitHappenOnlyAfterRealReadiness() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact), prepared = { false })
        val coordinator = coordinator(port)
        val target = topology(a)
        val window = plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(fact.sizing.width, fact.sizing.height))
        assertTrue(coordinator.submit(1, plan(target, window)) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        assertTrue(coordinator.preparing(a))
        assertNull(coordinator.applied)
        assertNull(port.published)
        port.prepared = { true }
        coordinator.tick(1)
        assertNotNull(coordinator.applied)
        assertEquals(coordinator.applied, port.published)
        assertEquals(ShellTransitionPhase.IDLE, coordinator.phase)
        // The bounded content set is closed once the transaction publishes.
        assertFalse(coordinator.preparing(a))
        // Nothing really resized, so no member may be reported as already changed.
        assertNull(port.repaired)
    }

    @Test fun aMatchingFactStillRequestsTheRealTargetWhenNoFrameIsCommitted() {
        val fact=desktopFact(a)
        val port=FakePort(mapOf(a to fact),prepared={false})
        val coordinator=coordinator(port)
        val size=ShellContentSize(fact.sizing.width,fact.sizing.height)
        assertTrue(coordinator.submit(1,plan(topology(a),plannedWindow(a,ShellPose(Vector3.ZERO),size=size))) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        // The fact already carries the target; only a real committed frame may skip preparation.
        assertEquals(1,port.requests.size)
        assertEquals(a to size,port.requests.single())
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT,coordinator.phase)
    }

    @Test fun aCommittedSizeDifferentFromTheTargetFailsEarlyAndRepairsWithTheRealBoundary() {
        val fact=desktopFact(a)
        val port=FakePort(mapOf(a to fact),prepared={false})
        val coordinator=coordinator(port)
        val targetSize=ShellContentSize(fact.sizing.width+40,fact.sizing.height+40)
        assertTrue(coordinator.submit(1,plan(topology(a),
            plannedWindow(a,ShellPose(Vector3.ZERO),size=targetSize))) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT,coordinator.phase)
        // The app commits its own larger minimum instead of the requested target.
        port.commit(a,ShellContentSize(targetSize.width+40,targetSize.height+40))
        coordinator.tick(1)
        assertEquals(ShellTransitionPhase.FAILED,coordinator.phase)
        assertEquals(setOf(a) to ShellPlanRejection.INVALID_CONSTRAINTS,port.repaired)
        assertNull(port.published)
    }

    @Test fun explicitlyPreparingAFailedSameSizeEndpointStillWaitsForItsNewRealFrame() {
        val fact=desktopFact(a)
        val port=FakePort(mapOf(a to fact),prepared={false}).apply {failed=setOf(a)}
        port.onRequest={port.failed=emptySet()}
        val coordinator=coordinator(port)
        val window=plannedWindow(a,ShellPose(Vector3.ZERO),size=ShellContentSize(fact.sizing.width,fact.sizing.height))
        assertTrue(coordinator.submit(1,plan(topology(a),window)) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT,coordinator.phase)
        assertNull(port.published)
        port.prepared={true}
        coordinator.tick(1)
        assertEquals(ShellTransitionPhase.IDLE,coordinator.phase)
        assertNotNull(port.published)
    }

    @Test fun aFailedFrozenHandoffPreservesTopologyAndMetadata() {
        val fact=desktopFact(a)
        val port=FakePort(mapOf(a to fact)).apply {handoffFailed=true}
        val desktop=ShellDesktop {true}
        val metadata=WindowMetadataStore {true}
        val coordinator=ShellTransitionCoordinator(desktop,metadata,port)
        coordinator.submit(1,plan(topology(a),plannedWindow(a,ShellPose(Vector3.ZERO),
            size=ShellContentSize(fact.sizing.width,fact.sizing.height))))
        coordinator.tick(0)
        assertEquals(ShellTransitionPhase.FAILED,coordinator.phase)
        assertEquals(ShellPlanRejection.PRESENTATION_UNAVAILABLE,port.repaired?.second)
        assertEquals(0L,desktop.state.value.revision)
        assertEquals(0L,metadata.revision)
        assertNull(port.published)
        assertNull(coordinator.applied)
    }

    @Test fun pausedClockDoesNotChargePreparationTime() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact), prepared = { false })
        val coordinator = coordinator(port)
        val target = topology(a)
        coordinator.submit(1, plan(target, plannedWindow(a, ShellPose(Vector3.ZERO),
            size = ShellContentSize(fact.sizing.width, fact.sizing.height))))
        coordinator.tick(0)
        coordinator.pause(1_000_000_000)
        coordinator.tick(20_000_000_000)
        assertEquals(ShellTransitionPhase.PREPARING_CONTENT, coordinator.phase)
        coordinator.resume(20_000_000_000)
        coordinator.tick(26_000_000_000)
        assertNull(coordinator.applied)
        port.prepared = { true }
        coordinator.tick(26_000_000_000)
        assertNotNull(coordinator.applied)
    }

    @Test fun staleSourceInvalidatesThePlanAndRepairsAffectedMembers() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact))
        val desktop = ShellDesktop { true }
        val coordinator = ShellTransitionCoordinator(desktop, WindowMetadataStore { true }, port)
        val target = topology(a)
        coordinator.submit(1, plan(target, plannedWindow(a, ShellPose(Vector3.ZERO))))
        desktop.commit(target.revision, target.copy(selected = null))
        coordinator.tick(0)
        assertEquals(ShellPlanRejection.STALE_REVISION, coordinator.failure)
        assertNull(coordinator.applied)
        assertEquals(ShellTransitionPhase.FAILED, coordinator.phase)
        assertNotNull(port.repaired)
        assertTrue(port.repaired!!.first.isEmpty())
        assertFalse(coordinator.preparing(a))
    }

    @Test fun unrelatedModalWindowDoesNotBlockTheAffectedSet() {
        val port = FakePort(mapOf(a to desktopFact(a), b to desktopFact(b, modal = true)))
        val coordinator = coordinator(port)
        val target = topology(a, b)
        val window = plannedWindow(a, ShellPose(Vector3.ZERO))
        assertTrue(coordinator.submit(1, plan(target, window, affected = setOf(a))) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        assertNotNull(coordinator.applied)
    }

    @Test fun modalInAffectedSetIsRejectedBeforeCommit() {
        val port = FakePort(mapOf(a to desktopFact(a, modal = true)))
        val coordinator = coordinator(port)
        val result = coordinator.submit(1, plan(topology(a), plannedWindow(a, ShellPose(Vector3.ZERO))))
        assertEquals(ShellPlanRejection.MODAL_ACTIVE, (result as ShellCommandResult.Rejected).reason)
        assertEquals(listOf(a), result.windows)
        assertNull(coordinator.applied)
    }

    @Test fun aFrameGestureCanCommitWithItsAttachedModalButStillProtectsOtherWindows() {
        val owner = desktopFact(a, modal = true)
        val window = plannedWindow(a, ShellPose(Vector3.ZERO))
        val neighbor = plannedWindow(b, ShellPose(Vector3.ZERO))
        val gesture = desktopPlan(0, topology = topology(a, b), windows = mapOf(a to window, b to neighbor),
            affected = setOf(a, b)).copy(frameGestureOwner = a)
        val port = FakePort(mapOf(a to owner, b to desktopFact(b, modal = true)))
        val coordinator = coordinator(port)
        val blocked = coordinator.submit(1, gesture) as ShellCommandResult.Rejected
        assertEquals(ShellPlanRejection.MODAL_ACTIVE, blocked.reason)
        assertEquals(listOf(b), blocked.windows)

        port.factsById = mapOf(a to owner.copy(dependentWindow = true), b to desktopFact(b))
        val dependent = coordinator.submit(2, gesture) as ShellCommandResult.Rejected
        assertEquals(listOf(a), dependent.windows)

        port.factsById = mapOf(a to owner, b to desktopFact(b))
        assertTrue(coordinator.submit(3, gesture) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        coordinator.tick(1)
        assertEquals(gesture, port.published)
    }

    @Test fun acceptedRequestIsNotACommittedResize() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact), prepared = { false })
        val coordinator = coordinator(port)
        coordinator.submit(1, plan(topology(a), plannedWindow(a, ShellPose(Vector3.ZERO),
            size = ShellContentSize(400, 140))))
        coordinator.tick(0)
        assertEquals(listOf(a to ShellContentSize(400, 140)), port.requests)
        coordinator.tick(8_000_000_001)
        assertEquals(ShellPlanRejection.CONTENT_NOT_READY, coordinator.failure)
        // The request was accepted but never really framed, so nothing may be reported as resized.
        assertTrue(port.repaired!!.first.isEmpty())
        assertNull(coordinator.applied)
    }

    @Test fun onlyReallyCommittedMembersAreRepaired() {
        val port = FakePort(mapOf(a to desktopFact(a), b to desktopFact(b)), prepared = { it != b })
        val coordinator = coordinator(port)
        val target = topology(a, b)
        val windows = mapOf(
            a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140)),
            b to plannedWindow(b, ShellPose(Vector3.ZERO), size = ShellContentSize(420, 160)))
        assertTrue(coordinator.submit(1, desktopPlan(0, topology = target, windows = windows, affected = setOf(a, b)))
            is ShellCommandResult.Accepted)
        coordinator.tick(0)
        assertEquals(listOf(a to ShellContentSize(400, 140)), port.requests)
        assertFalse(port.committed.containsKey(a))
        port.commit(a, ShellContentSize(400, 140))
        coordinator.tick(1)
        port.failed = setOf(b)
        coordinator.tick(2)
        // b's request was issued before its presentation reported failure; only a has a moved boundary.
        assertEquals(listOf(a to ShellContentSize(400, 140), b to ShellContentSize(420, 160)), port.requests)
        assertEquals(ShellPlanRejection.CONTENT_NOT_READY, coordinator.failure)
        assertEquals(setOf(a), port.repaired!!.first)
        assertNull(port.published)
    }

    @Test fun memberThatStoppedBeingReadyBeforeHandoffFailsWithoutPublishing() {
        val port = FakePort(mapOf(a to desktopFact(a), b to desktopFact(b)))
        // Requesting b invalidates a, which was already prepared earlier in the transaction.
        port.onRequest = { id -> if (id == b) port.prepared = { it != a } }
        val coordinator = coordinator(port)
        val target = topology(a, b)
        val windows = mapOf(
            a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140)),
            b to plannedWindow(b, ShellPose(Vector3.ZERO), size = ShellContentSize(420, 160)))
        coordinator.submit(1, desktopPlan(0, topology = target, windows = windows, affected = setOf(a, b)))
        coordinator.tick(0)
        port.commit(a, ShellContentSize(400, 140))
        coordinator.tick(1)
        coordinator.tick(2)
        assertEquals(ShellPlanRejection.CONTENT_NOT_READY, coordinator.failure)
        assertNull(coordinator.applied)
        assertNull(port.published)
        assertEquals(setOf(a), port.repaired!!.first)
    }

    @Test fun targetOutsideCurrentBoundsAtHandoffFailsWithoutCompensation() {
        val port = FakePort(mapOf(a to desktopFact(a), b to desktopFact(b)))
        // a's real constraints shrink while b prepares, so a's planned 400px can no longer commit.
        port.onRequest = { id ->
            if (id == b) port.factsById[a]?.let { fact ->
                port.factsById = port.factsById + (a to fact.copy(sizing = fact.sizing.copy(maxWidth = 300, maxHeight = 300)))
            }
        }
        val coordinator = coordinator(port)
        val target = topology(a, b)
        val windows = mapOf(
            a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140)),
            b to plannedWindow(b, ShellPose(Vector3.ZERO), size = ShellContentSize(420, 160)))
        coordinator.submit(1, desktopPlan(0, topology = target, windows = windows, affected = setOf(a, b)))
        coordinator.tick(0)
        coordinator.tick(1)
        coordinator.tick(2)
        assertEquals(ShellPlanRejection.INVALID_CONSTRAINTS, coordinator.failure)
        assertNull(port.published)
        // No compensating resize is issued and no member committed, so repair receives no changes.
        assertEquals(2, port.requests.size)
        assertTrue(port.repaired!!.first.isEmpty())
    }

    @Test fun readonlyPreviewNeverPreparesOrKeepsABody() {
        val port = FakePort(mapOf(a to desktopFact(a), b to desktopFact(b)))
        val coordinator = coordinator(port)
        val target = topology(a, b)
        val content = plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140))
        val preview = plannedWindow(b, ShellPose(Vector3.ZERO), size = ShellContentSize(320, 140), interactive = false, preview = true)
        coordinator.submit(1, desktopPlan(0, topology = target, windows = mapOf(a to content, b to preview), affected = setOf(a, b)))
        assertTrue(coordinator.preparing(a))
        assertFalse(coordinator.preparing(b))
        coordinator.tick(0)
        assertEquals(listOf(a), port.requests.map { it.first })
        coordinator.tick(1)
        assertNotNull(port.published)
        assertFalse(coordinator.preparing(a))
        assertFalse(coordinator.preparing(b))
    }

    @Test fun handoffGateBlocksBothCommitsUntilTheExitIsReallyReady() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact))
        port.handoffReady = false
        val desktop = ShellDesktop { true }
        val metadata = WindowMetadataStore { true }.also(ShellMetadata::register)
        val coordinator = ShellTransitionCoordinator(desktop, metadata, port)
        val target = topology(a)
        val window = plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(fact.sizing.width, fact.sizing.height))
        val plan = desktopPlan(0, topology = target, windows = mapOf(a to window), affected = setOf(a))
            .copy(metadata = listOf(WindowMetadataMutation.Put(a, ShellMetadata.windowOptions, ShellWindowOptions(pinned = true))))
        assertTrue(coordinator.submit(1, plan) is ShellCommandResult.Accepted)
        coordinator.tick(0)
        assertEquals(ShellTransitionPhase.COMMITTING, coordinator.phase)
        assertNull(coordinator.applied)
        assertNull(port.published)
        assertEquals(0L, desktop.state.value.revision)
        assertNull(metadata.get(a, ShellMetadata.windowOptions))
        // Waiting for the real exit keeps COMMITTING instead of restarting content preparation.
        coordinator.tick(1)
        assertEquals(ShellTransitionPhase.COMMITTING, coordinator.phase)
        assertNull(port.published)
        port.handoffReady = true
        coordinator.tick(2)
        assertEquals(plan, coordinator.applied)
        assertEquals(plan, port.published)
        assertEquals(plan.topology.topology, desktop.state.value.topology)
        assertEquals(ShellWindowOptions(pinned = true), metadata.get(a, ShellMetadata.windowOptions))
        assertEquals(ShellTransitionPhase.IDLE, coordinator.phase)
    }

    @Test fun invalidationWhileWaitingForHandoffRejectsWithoutPublishingTargetMemory() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact))
        port.handoffReady = false
        val desktop = ShellDesktop { true }
        val metadata = WindowMetadataStore { true }.also(ShellMetadata::register)
        val coordinator = ShellTransitionCoordinator(desktop, metadata, port)
        val target = topology(a)
        val plan = desktopPlan(0, topology = target, windows = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO))), affected = setOf(a))
            .copy(metadata = listOf(WindowMetadataMutation.Put(a, ShellMetadata.windowOptions, ShellWindowOptions(pinned = true))))
        coordinator.submit(1, plan)
        coordinator.tick(0)
        assertEquals(ShellTransitionPhase.COMMITTING, coordinator.phase)
        // A source edit while the exit is not ready invalidates the plan exactly like any other frame.
        assertTrue(desktop.commit(0, target))
        coordinator.tick(1)
        assertEquals(ShellPlanRejection.STALE_REVISION, coordinator.failure)
        assertNull(coordinator.applied)
        assertNull(port.published)
        assertNull(metadata.get(a, ShellMetadata.windowOptions))
        assertEquals(ShellTransitionPhase.FAILED, coordinator.phase)
    }

    @Test fun modalAppearingWhileWaitingForHandoffStopsTheTransaction() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact))
        port.handoffReady = false
        val coordinator = coordinator(port)
        coordinator.submit(1, plan(topology(a), plannedWindow(a, ShellPose(Vector3.ZERO))))
        coordinator.tick(0)
        assertEquals(ShellTransitionPhase.COMMITTING, coordinator.phase)
        port.factsById = mapOf(a to fact.copy(modal = true))
        coordinator.tick(1)
        assertEquals(ShellPlanRejection.MODAL_ACTIVE, coordinator.failure)
        assertNull(coordinator.applied)
        assertNull(port.published)
    }

    @Test fun oldSizeFrameAfterFailureDoesNotConsumeTheLateRepairMarker() {
        val factA = desktopFact(a)
        val factB = desktopFact(b)
        val port = FakePort(mapOf(a to factA, b to factB), prepared = { it == a })
        val desktop = ShellDesktop { true }
        val coordinator = ShellTransitionCoordinator(desktop, WindowMetadataStore { true }, port)
        val target = topology(a, b)
        val windows = mapOf(
            a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140)),
            b to plannedWindow(b, ShellPose(Vector3.ZERO), size = ShellContentSize(420, 160)))
        coordinator.submit(1, desktopPlan(0, topology = target, windows = windows, affected = setOf(a, b)))
        coordinator.tick(0)
        coordinator.tick(1)
        coordinator.tick(8_000_000_002)
        assertEquals(ShellPlanRejection.CONTENT_NOT_READY, coordinator.failure)
        assertTrue(port.repaired!!.first.isEmpty())
        // The old Surface can still frame once at its untouched size; that is not the target frame.
        port.commit(a, ShellContentSize(480, 160))
        coordinator.contentCommitted(a)
        assertTrue(port.repaired!!.first.isEmpty())
        // Only the real new size repairs the fact; the failed topology never becomes current.
        port.commit(a, ShellContentSize(400, 140))
        coordinator.contentCommitted(a)
        assertEquals(setOf(a), port.repaired!!.first)
        assertEquals(ShellContentSize(400, 140), port.committed.getValue(a))
        assertNull(coordinator.applied)
        assertNull(port.published)
        assertEquals(ShellDesktopMode.FREEFORM, desktop.state.value.mode)
        assertEquals(0L, desktop.state.value.revision)
    }

    @Test fun failedTransactionKeepsTheCapturedSourceFreeSizeWithoutRollingBackTheResize() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact), prepared = { false })
        val metadata = WindowMetadataStore { true }.also(ShellMetadata::register)
        val desktop = ShellDesktop { true }
        val coordinator = ShellTransitionCoordinator(desktop, metadata, port)
        val sourceMemory = ShellFreeLayoutMemory(480, 160, 400f, referenceDistance = null, baseScale = 1f)
        val plan = desktopPlan(0, topology = topology(a),
            windows = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140))), affected = setOf(a))
            .copy(metadata = listOf(WindowMetadataMutation.Put(a, ShellMetadata.freeLayout, sourceMemory)))
        coordinator.submit(1, plan)
        coordinator.tick(0)
        port.commit(a, ShellContentSize(400, 140))
        coordinator.tick(1)
        coordinator.tick(8_000_000_001)
        assertEquals(ShellPlanRejection.CONTENT_NOT_READY, coordinator.failure)
        // The target topology never published; only the pre-transaction free size was retained.
        assertEquals(ShellDesktopMode.FREEFORM, desktop.state.value.mode)
        assertNull(coordinator.applied)
        assertNull(port.published)
        assertEquals(sourceMemory, metadata.get(a, ShellMetadata.freeLayout))
        // The quantized size is a real fact: repair sees it and nothing rolls it back.
        assertEquals(ShellContentSize(400, 140), port.committed.getValue(a))
        assertEquals(setOf(a), port.repaired!!.first)
        assertEquals(1, port.requests.size)
    }

    @Test fun stageCloseKeepsTheCapturedSourceFreeSizeWithoutPublishingTheTarget() {
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact), prepared = { false })
        val metadata = WindowMetadataStore { true }.also(ShellMetadata::register)
        val desktop = ShellDesktop { true }
        val coordinator = ShellTransitionCoordinator(desktop, metadata, port)
        val sourceMemory = ShellFreeLayoutMemory(480, 160, 400f, referenceDistance = null, baseScale = 1f)
        val plan = desktopPlan(0, topology = topology(a),
            windows = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140))), affected = setOf(a))
            .copy(metadata = listOf(WindowMetadataMutation.Put(a, ShellMetadata.freeLayout, sourceMemory)))
        coordinator.submit(1, plan)
        coordinator.tick(0)
        port.commit(a, ShellContentSize(400, 140))
        coordinator.close()
        assertEquals(ShellTransitionPhase.IDLE, coordinator.phase)
        assertNull(coordinator.failure)
        assertNull(coordinator.applied)
        assertNull(port.published)
        assertEquals(ShellDesktopMode.FREEFORM, desktop.state.value.mode)
        assertEquals(sourceMemory, metadata.get(a, ShellMetadata.freeLayout))
        assertEquals(ShellContentSize(400, 140), port.committed.getValue(a))
    }

    @Test fun failedTransactionNeverOverwritesAnExistingFreeMemory() {
        val existing = ShellFreeLayoutMemory(600, 300, 400f, referenceDistance = 1.2f, baseScale = 1f)
        val metadata = WindowMetadataStore { true }.also(ShellMetadata::register)
        assertTrue(metadata.commit(0, listOf(WindowMetadataMutation.Put(a, ShellMetadata.freeLayout, existing))))
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact), prepared = { false })
        val coordinator = ShellTransitionCoordinator(ShellDesktop { true }, metadata, port)
        val captured = ShellFreeLayoutMemory(480, 160, 400f, referenceDistance = null, baseScale = 1f)
        val plan = desktopPlan(0, metadata.revision, topology = topology(a),
            windows = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO), size = ShellContentSize(400, 140))), affected = setOf(a))
            .copy(metadata = listOf(WindowMetadataMutation.Put(a, ShellMetadata.freeLayout, captured)))
        coordinator.submit(1, plan)
        coordinator.tick(0)
        coordinator.tick(8_000_000_001)
        assertEquals(ShellPlanRejection.CONTENT_NOT_READY, coordinator.failure)
        assertEquals(existing, metadata.get(a, ShellMetadata.freeLayout))
        assertNull(coordinator.applied)
    }

    @Test fun sourceFreeSizeIsNotRestoredForAWindowThatReallyClosed() {
        val metadata = WindowMetadataStore { true }.also(ShellMetadata::register)
        val fact = desktopFact(a)
        val port = FakePort(mapOf(a to fact))
        val coordinator = ShellTransitionCoordinator(ShellDesktop { true }, metadata, port)
        val memory = ShellFreeLayoutMemory(480, 160, 400f, referenceDistance = null, baseScale = 1f)
        val plan = desktopPlan(0, topology = topology(a),
            windows = mapOf(a to plannedWindow(a, ShellPose(Vector3.ZERO))), affected = setOf(a))
            .copy(metadata = listOf(WindowMetadataMutation.Put(a, ShellMetadata.freeLayout, memory)))
        coordinator.submit(1, plan)
        port.factsById = emptyMap()
        coordinator.interrupt(a, ShellPlanRejection.UNKNOWN_WINDOW)
        assertEquals(ShellTransitionPhase.FAILED, coordinator.phase)
        assertNull(metadata.get(a, ShellMetadata.freeLayout))
    }
}
