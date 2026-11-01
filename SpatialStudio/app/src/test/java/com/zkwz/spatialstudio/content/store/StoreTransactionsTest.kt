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
    @Test fun connectionFailureIsVisibleAndDoesNotCreateOrCommitAPlan() = withHarness { h ->
        h.ready = { throw com.zkwz.spatialstudio.pkgman.ProjectRepositoryConnectionException() }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { error("must not plan after connection failure") }
        assertEquals("Failed", h.state.phase)
        assertEquals("尝试访问应用服务失败", h.state.error)
        assertEquals(h.state.error, h.state.message)
        assertEquals(0, h.commits)
        h.controller.dismiss()
        h.ready = { true }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { PkgResult.Ok(plan("retry")) }
        assertEquals("Completed", h.state.phase)
    }

    @Test fun missingApplicationDoesNotCreateOrCommitAPlan() = withHarness { h ->
        h.ready = { throw com.zkwz.spatialstudio.pkgman.ProjectRepositoryApplicationMissingException() }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { error("missing package cannot plan") }
        assertEquals("Failed", h.state.phase)
        assertEquals("应用缺失", h.state.error)
        assertEquals(0, h.commits)
    }

    @Test fun metadataFailureRetainsItsOwnFeedback() = withHarness { h ->
        h.ready = { throw StorePreparationException("应用中心下载信息校验失败") }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { error("invalid metadata cannot plan") }
        assertEquals("应用中心下载信息校验失败", h.state.error)
        assertEquals(0, h.commits)
    }

    @Test fun dataRemovalClearsOnlyAfterConfirmedCommitAndNeverOnIndexRetry() = withHarness { h ->
        val reply = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { reply.await() }
        h.refresh = { error("index unavailable") }
        h.controller.plan(StoreTxState.Kind.REMOVE_DATA, dataTestItem()) { PkgResult.Ok(plan("tx-1")) }
        assertEquals(0, h.cleanups)
        reply.complete(PkgResult.Ok(Unit))
        assertEquals(1, h.cleanups); assertTrue(h.state.reindexFailed)
        h.refresh = {}; h.controller.retryReindex()
        assertEquals(1, h.cleanups); assertEquals(1, h.commits)
    }
    @Test fun failedAndUnknownUninstallsDoNotClearData() = withHarness { h ->
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_COMMIT_FAILED, "failed") }
        h.controller.plan(StoreTxState.Kind.REMOVE_DATA, dataTestItem()) { PkgResult.Ok(plan("tx-1")) }
        assertEquals(0, h.cleanups)
        h.controller.dismiss()
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "unknown") }
        h.controller.plan(StoreTxState.Kind.REMOVE_DATA, dataTestItem()) { PkgResult.Ok(plan("tx-2")) }
        assertEquals(0, h.cleanups); assertEquals("RecoveryRequired", h.state.phase)
    }
    @Test fun cleanupFailureIsNotReportedAsCleanUninstall() = withHarness { h ->
        h.cleanup = { error("denied") }
        h.controller.plan(StoreTxState.Kind.REMOVE_DATA, dataTestItem()) { PkgResult.Ok(plan("tx-1")) }
        assertEquals("Completed", h.state.phase); assertTrue(h.state.dataCleanupFailed)
        assertEquals("卸载已完成，应用数据清理失败", h.state.message)
        assertNotNull(h.state.error)
    }
    @Test fun resetUsesNoPackageCommitAndBlocksOtherTransactions() = withHarness { h ->
        val done = CompletableDeferred<Unit>()
        h.controller.reset(dataTestItem()) { done.await() }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { error("must not plan during reset") }
        runBlocking { assertNull(h.controller.withMaintenance { true }) }
        done.complete(Unit)
        assertEquals(0, h.commits); assertEquals("Completed", h.state.phase)
    }
    @Test fun cancelPendingPlanReachesService() = withHarness { h ->
        val response = CompletableDeferred<PkgResult<PkgPlan>>()
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { response.await() }
        h.controller.dismiss()
        assertEquals("Planning", h.state.phase)
        h.controller.cancelOrDismiss()
        response.complete(PkgResult.Ok(plan("tx-1")))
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

    @Test fun repeatedInstallRequestCommitsOnlyOnce() = withHarness { h ->
        val done = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { done.await() }
        h.plan()
        h.plan("tx-2")
        assertEquals(1, h.commits)
        assertEquals(1, h.plans)
        done.complete(PkgResult.Ok(Unit))
        assertEquals("Completed", h.state.phase)
    }

    @Test fun cancelAcknowledgementWaitsForCommitTerminal() = withHarness { h ->
        val done = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { done.await() }
        h.plan()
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
        assertEquals("Completed", h.state.phase)
        assertTrue(h.state.reindexFailed)
        assertNull(h.state.plan)
        h.controller.retryReindex()
        assertEquals(1, h.commits)
        assertEquals(2, refreshes)
        assertFalse(h.state.reindexFailed)
        assertEquals("Completed", h.state.phase)
    }

    @Test fun unknownCommitResultBlocksNextPlan() = withHarness { h ->
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "disconnected") }
        h.plan()
        h.controller.dismiss()
        h.plan("tx-2")
        assertEquals("RecoveryRequired", h.state.phase)
        assertEquals(1, h.plans)
    }

    @Test fun cancelErrorKeepsPendingPlanAvailable() = withHarness { h ->
        val response = CompletableDeferred<PkgResult<PkgPlan>>()
        h.cancelResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "socket") }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { response.await() }
        h.controller.cancelOrDismiss()
        response.complete(PkgResult.Ok(plan("tx-1")))
        assertEquals("ReadyToCommit", h.state.phase)
        assertFalse(h.state.cancelRequested)
        assertTrue(h.state.canCancel)
    }

    @Test fun lateEventCannotOverwriteNewPlanOrTerminal() = withHarness { h ->
        h.plan()
        val oldEvent = h.event!!
        oldEvent(event("Downloading"))
        assertEquals("Completed", h.state.phase)
        h.commitResult = { CompletableDeferred<PkgResult<Unit>>().await() }
        h.plan("tx-2")
        oldEvent(event("Committing"))
        assertEquals("Downloading", h.state.phase)
        assertEquals("tx-2", h.state.plan?.tx)
        h.controller.reject(StoreTxState.Kind.REMOVE, null, "protected")
        assertEquals("Downloading", h.state.phase)
    }

    @Test fun reindexingKeepsOwnershipUntilListRefreshEnds() = withHarness { h ->
        val refreshed = CompletableDeferred<Unit>()
        h.refresh = { refreshed.await() }
        h.plan()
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

    @Test fun maintenanceRejectsPlanningAndUnknownResult() = withHarness { h ->
        runBlocking {
            val reply = CompletableDeferred<PkgResult<PkgPlan>>()
            h.controller.plan(StoreTxState.Kind.INSTALL, null) { reply.await() }
            assertNull(h.controller.withMaintenance { error("must not stop while planning") })
            h.commitResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "lost") }
            reply.complete(PkgResult.Ok(plan("tx-1")))
                assertNull(h.controller.withMaintenance { error("must not stop uncertain transaction") })
        }
    }

    @Test fun maintenanceBlocksPlanAndRefreshUntilReleased() = withHarness { h ->
        h.refresh = { error("unavailable") }
        h.plan()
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
        h.plan()
        h.event!!(event("Completed"))
        runBlocking { assertNull(h.controller.withMaintenance { error("commit still pending") }) }
        reply.complete(PkgResult.Ok(Unit))
        runBlocking { assertEquals(true, h.controller.withMaintenance { true }) }
    }

    @Test fun terminalTransactionDoesNotReleaseOutstandingCancelCall() = withHarness { h ->
        val reply = CompletableDeferred<PkgResult<Unit>>()
        val cancelled = CompletableDeferred<PkgResult<Boolean>>()
        h.commitResult = { reply.await() }; h.cancelResult = { cancelled.await() }
        h.plan(); h.controller.cancelOrDismiss()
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
                h.commitResult = { CompletableDeferred<PkgResult<Unit>>().await() }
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

    @Test fun cancellationDuringBundlePreparationFailureDoesNotCreatePlan() = withHarness { h ->
        val resumed = CompletableDeferred<Unit>()
        h.ready = { resumed.await(); error("bundle cancelled") }
        h.plan(); h.controller.preparationProgress("Downloading", 1024 * 1024, 4 * 1024 * 1024)
        assertTrue(h.state.message.contains("1 / 4 MiB"))
        h.controller.cancelOrDismiss(); resumed.complete(Unit)
        assertEquals("Cancelled", h.state.phase); assertEquals(0, h.plans); assertEquals(0, h.commits)
    }

    @Test fun installDownloadsAutomaticallyBeforeCommit() = withHarness { h ->
        var downloads = 0
        h.download = { assertEquals(0, h.commits); downloads++ }
        h.plan()
        assertEquals(1, downloads); assertEquals(1, h.commits)
        assertEquals("Completed", h.state.phase)
    }

    @Test fun failedDownloadReleasesPlanWithoutSubmittingCommit() = withHarness { h ->
        h.download = { error("hash mismatch") }
        h.plan()
        assertEquals("Failed", h.state.phase); assertNull(h.state.plan)
        assertEquals(listOf("tx-1"), h.cancelled); assertEquals(0, h.commits)
    }

    @Test fun failedPlanCleanupRetainsOwnershipAndAllowsCancelRetry() = withHarness { h ->
        h.download = { error("network") }; h.cancelResult = { error("socket") }
        h.plan()
        assertEquals("ReadyToCommit", h.state.phase)
        assertEquals("tx-1", h.state.plan?.tx); assertEquals(0, h.commits)
        h.cancelResult = { PkgResult.Ok(false) }; h.controller.cancelOrDismiss()
        assertEquals("Cancelled", h.state.phase)
    }

    @Test fun cancelDuringDownloadWaitsForDownloaderBeforeReleasingPlan() = withHarness { h ->
        val done = CompletableDeferred<Unit>()
        h.download = { done.await(); error("cancelled") }
        h.plan(); h.controller.cancelOrDismiss()
        assertTrue(h.state.cancelRequested); assertTrue(h.cancelled.isEmpty())
        assertEquals(0, h.commits)
        done.complete(Unit)
        assertEquals("Cancelled", h.state.phase)
        assertEquals(listOf("tx-1"), h.cancelled); assertEquals(0, h.commits)
    }

    @Test fun removeCommitsOnceWithoutConfirmationAndRefreshesList() = withHarness { h ->
        val finished = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { finished.await() }
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { PkgResult.Ok(plan("tx-1")) }
        assertEquals(1, h.commits)
        assertFalse(h.state.phase == "ReadyToCommit")
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { error("duplicate request admitted") }
        assertEquals(1, h.commits)
        finished.complete(PkgResult.Ok(Unit))
        assertEquals("Completed", h.state.phase)
        assertEquals(1, h.refreshes)
    }

    @Test fun cancellingRemoveDuringPlanningReleasesPlanWithoutCommit() = withHarness { h ->
        val planned = CompletableDeferred<PkgResult<PkgPlan>>()
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { planned.await() }
        h.controller.cancelOrDismiss()
        planned.complete(PkgResult.Ok(plan("tx-1")))
        assertEquals("Cancelled", h.state.phase)
        assertEquals(0, h.commits)
        assertEquals(listOf("tx-1"), h.cancelled)
    }

    @Test fun failedRemovePlanningDoesNotSubmitAnything() = withHarness { h ->
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { PkgResult.Err(ErrorCode.PKG_COMMIT_FAILED, "busy") }
        assertEquals("Failed", h.state.phase)
        assertEquals(0, h.commits)
        assertFalse(h.state.phase == "ReadyToCommit")
    }

    @Test fun failedRemoveCancellationRetainsPlanForRetryWithoutConfirmation() = withHarness { h ->
        val planned = CompletableDeferred<PkgResult<PkgPlan>>()
        h.cancelResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "socket") }
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { planned.await() }
        h.controller.cancelOrDismiss()
        planned.complete(PkgResult.Ok(plan("tx-1")))
        assertEquals("ReadyToCommit", h.state.phase)
        assertTrue(h.state.canCancel)
        assertEquals(0, h.commits)
        h.cancelResult = { PkgResult.Ok(false) }
        h.controller.cancelOrDismiss()
        assertEquals("Cancelled", h.state.phase)
        assertEquals(0, h.commits)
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
        var cleanups = 0
        var cleanup: suspend () -> Unit = {}
        var readSnapshot: suspend () -> PkgResult<PkgTxSnapshot> = { PkgResult.Ok(snapshot("tx-1", "Completed")) }
        val controller = StoreTransactions(scope, ready = { ready() }, commit = { _, callback ->
            commits++; event = callback; commitResult()
        }, cancel = { id -> cancelled += id; cancelResult() }, snapshot = { reads++; readSnapshot() },
            afterCommit = { refreshes++; refresh() }, beforeCommit = { download() }, afterDataCommit = { cleanups++; cleanup() })
        val state get() = controller.tx.value
        fun plan(id: String = "tx-1") {
            controller.plan(StoreTxState.Kind.INSTALL, null) { plans++; PkgResult.Ok(StoreTransactionsTest.plan(id)) }
        }
        fun uncertainCommit() {
            commitResult = { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "disconnected") }
            plan()
        }
    }

    companion object {
        private fun plan(id: String) = PkgPlan(id, 1, "hash", emptyList(), emptyList(), emptyList(), 0, 0)
        private fun event(phase: String) = PkgEvent("tx-1", phase, null, 0, 0, "", "")
        private fun snapshot(tx: String, phase: String, busy: Boolean = false) = PkgTxSnapshot(tx, phase, false, busy, 1)
    }
}
