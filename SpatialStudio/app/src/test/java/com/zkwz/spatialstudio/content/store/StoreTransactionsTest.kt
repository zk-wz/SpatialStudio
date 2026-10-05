package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.pkgman.PkgEvent
import com.zkwz.spatialstudio.pkgman.PkgPlan
import com.zkwz.spatialstudio.pkgman.PkgResult
import com.zkwz.spatialstudio.pkgman.PkgTxSnapshot
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.cancelAndJoin
import org.junit.Assert.*
import org.junit.Test

class StoreTransactionsTest {
    @Test fun awaitingCancelReachesService() = withHarness { h ->
        h.plan()
        h.controller.dismiss()
        assertEquals("AwaitingConfirmation", h.state.phase)
        h.controller.cancelOrDismiss()
        assertEquals(listOf("tx-1"), h.cancelled)
        assertEquals("Cancelled", h.state.phase)
        assertEquals(0, h.commits)
    }

    @Test fun planningCancelWaitsForPlanAndPreventsReplacement() = withHarness { h ->
        val response = CompletableDeferred<PkgResult<PkgPlan>>()
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { response.await() }
        h.controller.cancelOrDismiss()
        var replacementCalled = false
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { replacementCalled = true; PkgResult.Ok(plan("tx-2")) }
        assertFalse(replacementCalled)
        assertEquals("Planning", h.state.phase)
        assertTrue(h.state.cancelRequested)
        response.complete(PkgResult.Ok(plan("tx-1")))
        assertEquals(listOf("tx-1"), h.cancelled)
        assertEquals("Cancelled", h.state.phase)
    }

    @Test fun repeatedConfirmationCommitsOnlyOnce() = withHarness { h ->
        val done = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { done.await() }
        h.plan()
        h.controller.confirm()
        h.controller.confirm()
        assertEquals(1, h.commits)
        done.complete(PkgResult.Ok(Unit))
        assertEquals("Completed", h.state.phase)
    }

    @Test fun cancelAcknowledgementWaitsForCommitTerminal() = withHarness { h ->
        val done = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { done.await() }
        h.plan()
        h.controller.confirm()
        h.event!!(event("Committing"))
        h.controller.cancelOrDismiss()
        assertEquals("Committing", h.state.phase)
        assertTrue(h.state.inFlight)
        done.complete(PkgResult.Err(ErrorCode.PKG_CANCELLED, "cancelled"))
        assertEquals("Cancelled", h.state.phase)
    }

    @Test fun lateCancelReplyCannotOverwriteCompletedTransaction() = withHarness { h ->
        val done = CompletableDeferred<PkgResult<Unit>>()
        val cancelDone = CompletableDeferred<PkgResult<Boolean>>()
        h.commitResult = { done.await() }
        h.cancelResult = { cancelDone.await() }
        h.plan()
        h.controller.confirm()
        h.controller.cancelOrDismiss()
        done.complete(PkgResult.Ok(Unit))
        cancelDone.complete(PkgResult.Ok(true))
        assertEquals("Completed", h.state.phase)
        assertEquals("已完成", h.state.message)
    }

    @Test fun reindexFailureRetriesWithoutRecommitting() = withHarness { h ->
        var refreshes = 0
        h.refresh = { if (++refreshes == 1) error("catalog unavailable") }
        h.plan()
        h.controller.confirm()
        assertEquals("Completed", h.state.phase)
        assertTrue(h.state.reindexFailed)
        assertNull(h.state.plan)
        h.controller.confirm()
        h.controller.retryReindex()
        assertEquals(1, h.commits)
        assertEquals(2, refreshes)
        assertFalse(h.state.reindexFailed)
        assertEquals("Completed", h.state.phase)
    }

    @Test fun unknownCommitResultBlocksNextPlan() = withHarness { h ->
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "disconnected") }
        h.plan()
        h.controller.confirm()
        h.controller.dismiss()
        h.plan("tx-2")
        assertEquals("RecoveryRequired", h.state.phase)
        assertEquals(1, h.plans)
    }

    @Test fun cancelErrorKeepsAwaitingPlanAvailable() = withHarness { h ->
        h.cancelResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "socket") }
        h.plan()
        h.controller.cancelOrDismiss()
        assertEquals("AwaitingConfirmation", h.state.phase)
        assertFalse(h.state.cancelRequested)
        assertTrue(h.state.awaitingConfirm)
    }

    @Test fun lateEventCannotOverwriteNewPlanOrTerminal() = withHarness { h ->
        h.plan()
        h.controller.confirm()
        val oldEvent = h.event!!
        oldEvent(event("Downloading"))
        assertEquals("Completed", h.state.phase)
        h.plan("tx-2")
        oldEvent(event("Committing"))
        assertEquals("AwaitingConfirmation", h.state.phase)
        assertEquals("tx-2", h.state.plan?.tx)
        h.controller.reject(StoreTxState.Kind.REMOVE, null, "protected")
        assertEquals("AwaitingConfirmation", h.state.phase)
    }

    @Test fun reindexingKeepsOwnershipUntilListRefreshEnds() = withHarness { h ->
        val refreshed = CompletableDeferred<Unit>()
        h.refresh = { refreshed.await() }
        h.plan()
        h.controller.confirm()
        assertEquals("Reindexing", h.state.phase)
        h.plan("tx-2")
        assertEquals(1, h.plans)
        refreshed.complete(Unit)
        assertEquals("Completed", h.state.phase)
        h.plan("tx-2")
        assertEquals(2, h.plans)
    }

    @Test fun preparationCancelNeverSendsPlanRequest() = withHarness { h ->
        val prepared = CompletableDeferred<Boolean>()
        h.ready = { prepared.await() }
        h.plan()
        h.controller.cancelOrDismiss()
        prepared.complete(true)
        assertEquals("Cancelled", h.state.phase)
        assertEquals(0, h.plans)
        assertTrue(h.cancelled.isEmpty())
    }

    @Test fun matchingCompletedSnapshotFinishesWithoutRecommit() = withHarness { h ->
        h.uncertainCommit()
        assertEquals("tx-1", h.state.plan?.tx)
        h.controller.checkTransaction()
        assertEquals("Completed", h.state.phase)
        assertEquals(1, h.commits)
        assertEquals(1, h.refreshes)
        assertNull(h.state.plan)
    }

    @Test fun otherTransactionAndBusyTerminalNeverUnlockRecovery() = withHarness { h ->
        h.uncertainCommit()
        for (remote in listOf(snapshot("tx-2", "Completed"), snapshot("tx-1", "Completed", true), snapshot("tx-1", "RecoveryRequired"))) {
            h.readSnapshot = { PkgResult.Ok(remote) }
            h.controller.checkTransaction()
            assertEquals("RecoveryRequired", h.state.phase)
            assertEquals("tx-1", h.state.plan?.tx)
            assertEquals(0, h.refreshes)
        }
    }

    @Test fun knownFailedOrCancelledSnapshotReleasesOwnership() {
        for (phase in listOf("Failed", "Cancelled")) withHarness { h ->
            h.uncertainCommit()
            h.readSnapshot = { PkgResult.Ok(snapshot("tx-1", phase)) }
            h.controller.checkTransaction()
            assertEquals(phase, h.state.phase)
            assertFalse(h.state.inFlight)
            assertEquals(1, h.commits)
        }
    }

    @Test fun lostPlanReplyDoesNotAdoptUnrelatedCompletedSnapshot() = withHarness { h ->
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "lost plan reply") }
        h.controller.checkTransaction()
        assertEquals("RecoveryRequired", h.state.phase)
        assertEquals(0, h.refreshes)
        assertEquals(0, h.commits)
    }

    @Test fun concurrentRecoveryChecksSendOneReadAndRetainStateOnError() = withHarness { h ->
        val reply = CompletableDeferred<PkgResult<PkgTxSnapshot>>()
        h.uncertainCommit()
        h.readSnapshot = { reply.await() }
        h.controller.checkTransaction()
        h.controller.checkTransaction()
        assertEquals(1, h.reads)
        assertTrue(h.state.checkingRecovery)
        reply.complete(PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "offline"))
        assertEquals("RecoveryRequired", h.state.phase)
        assertFalse(h.state.checkingRecovery)
        assertEquals("tx-1", h.state.plan?.tx)
    }

    @Test fun maintenanceRejectsPlanningConfirmationAndUnknownResult() = withHarness { h ->
        runBlocking {
            val reply = CompletableDeferred<PkgResult<PkgPlan>>()
            h.controller.plan(StoreTxState.Kind.INSTALL, null) { reply.await() }
            assertNull(h.controller.withMaintenance { error("must not stop while planning") })
            reply.complete(PkgResult.Ok(plan("tx-1")))
            assertNull(h.controller.withMaintenance { error("must not stop pending plan") })
            h.commitResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "lost") }
            h.controller.confirm()
            assertNull(h.controller.withMaintenance { error("must not stop uncertain transaction") })
        }
    }

    @Test fun maintenanceBlocksPlanAndRefreshUntilReleased() = withHarness { h ->
        h.refresh = { error("unavailable") }
        h.plan(); h.controller.confirm()
        runBlocking {
            assertEquals(true, h.controller.withMaintenance {
                h.plan("tx-2")
                h.controller.retryReindex()
                assertEquals(1, h.plans)
                assertEquals(1, h.refreshes)
                assertNull(h.controller.withMaintenance { error("duplicate stop") })
                true
            })
        }
        h.refresh = {}
        h.controller.retryReindex()
        assertEquals(2, h.refreshes)
        h.plan("tx-2")
        assertEquals(2, h.plans)
    }

    @Test fun terminalEventDoesNotReleaseOutstandingCommitCall() = withHarness { h ->
        val reply = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { reply.await() }
        h.plan(); h.controller.confirm()
        h.event!!(event("Completed"))
        runBlocking { assertNull(h.controller.withMaintenance { error("commit still pending") }) }
        reply.complete(PkgResult.Ok(Unit))
        runBlocking { assertEquals(true, h.controller.withMaintenance { true }) }
    }

    @Test fun terminalTransactionDoesNotReleaseOutstandingCancelCall() = withHarness { h ->
        val reply = CompletableDeferred<PkgResult<Unit>>()
        val cancelled = CompletableDeferred<PkgResult<Boolean>>()
        h.commitResult = { reply.await() }; h.cancelResult = { cancelled.await() }
        h.plan(); h.controller.confirm(); h.controller.cancelOrDismiss()
        reply.complete(PkgResult.Ok(Unit))
        runBlocking { assertNull(h.controller.withMaintenance { error("cancel still pending") }) }
        cancelled.complete(PkgResult.Ok(true))
        runBlocking { assertEquals(true, h.controller.withMaintenance { true }) }
    }

    @Test fun maintenanceReleasesAfterFailureAndCancellation() = withHarness { h ->
        runBlocking {
            try { h.controller.withMaintenance<Boolean> { error("stop failed") }; fail() }
            catch (_: IllegalStateException) { }
            assertEquals(false, h.controller.withMaintenance { false })
            val entered = CompletableDeferred<Unit>()
            val job = launch {
                h.controller.withMaintenance { entered.complete(Unit); CompletableDeferred<Boolean>().await() }
            }
            entered.await()
            h.plan()
            assertEquals(0, h.plans)
            job.cancelAndJoin()
            h.plan()
            assertEquals(1, h.plans)
        }
    }

    @Test fun concurrentPlanAndMaintenanceHaveOneWinner() {
        repeat(100) {
            withHarness { h ->
                val start = java.util.concurrent.CountDownLatch(1)
                val planned = java.util.concurrent.CountDownLatch(1)
                var maintained = false
                val a = Thread {
                    start.await()
                    runBlocking {
                        maintained = h.controller.withMaintenance {
                            check(planned.await(5, java.util.concurrent.TimeUnit.SECONDS))
                            true
                        } == true
                    }
                }
                val b = Thread {
                    start.await()
                    try { h.plan() } finally { planned.countDown() }
                }
                a.start(); b.start(); start.countDown()
                a.join(6000); b.join(6000)
                assertFalse(a.isAlive || b.isAlive)
                assertEquals(1, (if (maintained) 1 else 0) + h.plans)
            }
        }
    }

    @Test fun downloadsStartOnlyAfterConfirmationBeforeCommit() = withHarness { h ->
        var downloads = 0
        h.download = { assertEquals(0, h.commits); downloads++ }
        h.plan(); assertEquals(0, downloads)
        h.controller.confirm()
        assertEquals(1, downloads); assertEquals(1, h.commits)
    }

    @Test fun failedDownloadReleasesPlanWithoutSubmittingCommit() = withHarness { h ->
        h.download = { error("hash mismatch") }
        h.plan(); h.controller.confirm()
        assertEquals("Failed", h.state.phase); assertNull(h.state.plan)
        assertEquals(listOf("tx-1"), h.cancelled); assertEquals(0, h.commits)
    }

    @Test fun failedPlanCleanupRetainsOwnershipAndAllowsCancelRetry() = withHarness { h ->
        h.download = { error("network") }; h.cancelResult = { error("socket") }
        h.plan(); h.controller.confirm()
        assertEquals("AwaitingConfirmation", h.state.phase)
        assertEquals("tx-1", h.state.plan?.tx); assertEquals(0, h.commits)
        h.cancelResult = { PkgResult.Ok(false) }; h.controller.cancelOrDismiss()
        assertEquals("Cancelled", h.state.phase)
    }

    @Test fun cancelDuringDownloadWaitsForDownloaderBeforeReleasingPlan() = withHarness { h ->
        val done = CompletableDeferred<Unit>()
        h.download = { done.await(); error("cancelled") }
        h.plan(); h.controller.confirm(); h.controller.cancelOrDismiss()
        assertTrue(h.state.cancelRequested); assertTrue(h.cancelled.isEmpty())
        assertEquals(0, h.commits)
        done.complete(Unit)
        assertEquals("Cancelled", h.state.phase)
        assertEquals(listOf("tx-1"), h.cancelled); assertEquals(0, h.commits)
    }

    private fun withHarness(block: (Harness) -> Unit) {
        val h = Harness()
        try { block(h) } finally { h.scope.cancel() }
    }

    private class Harness {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        var commits = 0
        var plans = 0
        val cancelled = mutableListOf<String>()
        var event: ((PkgEvent) -> Unit)? = null
        var commitResult: suspend () -> PkgResult<Unit> = { PkgResult.Ok(Unit) }
        var cancelResult: suspend () -> PkgResult<Boolean> = { PkgResult.Ok(false) }
        var download: suspend () -> Unit = {}
        var refresh: suspend () -> Unit = {}
        var ready: suspend () -> Boolean = { true }
        var reads = 0
        var refreshes = 0
        var readSnapshot: suspend () -> PkgResult<PkgTxSnapshot> = { PkgResult.Ok(snapshot("tx-1", "Completed")) }
        val controller = StoreTransactions(scope, ready = { ready() }, commit = { _, callback ->
            commits++; event = callback; commitResult()
        }, cancel = { id -> cancelled += id; cancelResult() }, snapshot = { reads++; readSnapshot() },
            afterCommit = { refreshes++; refresh() }, beforeCommit = { download() })
        val state get() = controller.tx.value
        fun plan(id: String = "tx-1") {
            controller.plan(StoreTxState.Kind.INSTALL, null) { plans++; PkgResult.Ok(StoreTransactionsTest.plan(id)) }
        }
        fun uncertainCommit() {
            commitResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "disconnected") }
            plan()
            controller.confirm()
        }
    }

    companion object {
        private fun plan(id: String) = PkgPlan(id, 1, "hash", emptyList(), emptyList(), emptyList(), 0, 0)
        private fun event(phase: String) = PkgEvent("tx-1", phase, null, 0, 0, "", "")
        private fun snapshot(tx: String, phase: String, busy: Boolean = false) = PkgTxSnapshot(tx, phase, false, busy, 1)
    }
}
