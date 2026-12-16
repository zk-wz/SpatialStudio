package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.pkgman.PkgEvent
import com.zkwz.spatialstudio.pkgman.PkgPlan
import com.zkwz.spatialstudio.pkgman.PkgResult
import com.zkwz.spatialstudio.pkgman.PkgTxSnapshot
import com.zkwz.spatialstudio.pkgman.ProjectRepository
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
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class StoreTransactionsTest {
    @Test fun precommitConnectionFailureReconnectsWithoutInventingAnUnknownCommit() = withHarness { h ->
        var connected = false
        h.controller.plan(StoreTxState.Kind.INSTALL, null) {
            if (!connected) PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "offline") else PkgResult.Ok(plan("retry"))
        }
        assertEquals("InstallRepairConfirmation", h.state.phase)
        assertEquals(StoreRetryAction.RECONNECT, h.state.retryAction)
        h.controller.checkTransaction()
        assertEquals(0, h.reads)
        connected = true
        val request = h.state.requestToken
        h.controller.confirmInstallRepair(request)
        h.controller.confirmInstallRepair(request)
        assertEquals("Completed", h.state.phase)
        assertEquals(1, h.commits)
    }

    @Test fun stalePlanIsRebuiltAndConflictNeverMasqueradesAsLowStorage() = withHarness { h ->
        var stale = true
        h.controller.plan(StoreTxState.Kind.INSTALL, null) {
            if (stale) PkgResult.Err(ErrorCode.PKG_PLAN_STALE, "changed") else PkgResult.Ok(plan("new-plan"))
        }
        assertEquals(StoreRetryAction.REPLAN, h.state.retryAction)
        stale = false
        h.controller.confirmInstallRepair(h.state.requestToken)
        assertEquals(1, h.commits)
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { PkgResult.Err(ErrorCode.PKG_DEPENDENCY_CONFLICT, "ignored application") }
        assertEquals("InstallRepairConfirmation", h.state.phase)
        assertEquals(StoreRetryAction.NONE, h.state.retryAction)
        assertFalse(h.state.error.orEmpty().contains("空间"))
    }

    @Test fun archiveCleanupRequiresConfirmationAndRunsOnceBeforeRetry() = withHarness { h ->
        h.ready = { throw com.zkwz.spatialstudio.pkgman.ProjectRepositoryArchiveException(IllegalArgumentException()) }
        h.plan()
        val request = h.state.requestToken
        assertEquals(StoreRetryAction.REDOWNLOAD, h.state.retryAction)
        assertEquals("DownloadRepairConfirmation", h.state.phase)
        assertEquals(0, h.cleanups)
        h.controller.dismissRedownload(request)
        assertEquals(0, h.cleanups)
        h.controller.retry(request)
        val released = CompletableDeferred<Unit>()
        h.cleanup = { released.await() }
        h.ready = { true }
        h.controller.confirmRedownload(request)
        h.controller.confirmRedownload(request)
        assertEquals(1, h.cleanups)
        assertEquals(0, h.commits)
        released.complete(Unit)
        assertEquals("Completed", h.state.phase)
        assertEquals(1, h.commits)
    }

    @Test fun installedPackagesRetryOnlyTheirFinishingSteps() = withHarness { h ->
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_COMMIT_FAILED,
            "packages installed but upgrade exclusions could not be saved") }
        h.plan()
        assertEquals("PostProcessingFailed", h.state.phase)
        assertEquals("tx-1", h.state.plan?.tx)
        val request = h.state.requestToken
        val result = CompletableDeferred<PkgResult<Unit>>()
        h.postprocess = { result.await() }
        h.controller.retryPostprocessing(request)
        h.controller.retryPostprocessing(request)
        assertEquals(1, h.postprocesses)
        result.complete(PkgResult.Ok(Unit))
        assertEquals("Completed", h.state.phase)
        assertEquals(1, h.commits)
        assertEquals(1, h.refreshes)
        assertNull(h.state.failureDetail)
    }

    @Test fun serviceRecoveryWithoutALocalPlanReadsRecoveryInsteadOfAdoptingAnotherTransaction() = withHarness { h ->
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { PkgResult.Err(ErrorCode.PKG_RECOVERY_REQUIRED, "interrupted") }
        h.recoveryResult = { PkgResult.Ok(com.zkwz.spatialstudio.pkgman.PkgRecoveryState(true, "specific database error")) }
        h.controller.checkTransaction()
        assertEquals("RecoveryRequired", h.state.phase)
        assertEquals(0, h.reads)
        assertTrue(h.state.error.orEmpty().contains("specific database error"))
        assertEquals(0, h.commits)
    }
    @Test fun confirmedLockRepairKeepsTheSelectedRelease() = repairAfterDirectoryUpdate(ErrorCode.PKG_LOCK_BUSY)

    @Test fun confirmedCommitRepairKeepsTheSelectedRelease() = repairAfterDirectoryUpdate(ErrorCode.PKG_COMMIT_FAILED)

    private fun repairAfterDirectoryUpdate(failure: ErrorCode) = withHarness { h ->
        val root = Files.createTempDirectory("store-repair").toFile()
        try {
            File(root, "bundle.json").writeText("""{"files":[{"filename":"spatial.db","size":1},{"filename":"editor.pkg.tar.xz","size":1}],"packages":[{"name":"editor","version":"1","filename":"editor.pkg.tar.xz"}]}""")
            File(root, "spatial.db").writeText("1")
            File(root, "editor.pkg.tar.xz").writeText("1")
            val archive = File(root, "usr/local/share/spatialdesktop/appcenter/bundles/v1/editor.tar.gz")
            archive.parentFile!!.mkdirs()
            check(ProcessBuilder("tar", "--format=ustar", "-czf", archive.path, "bundle.json", "spatial.db", "editor.pkg.tar.xz")
                .directory(root).start().waitFor() == 0)
            val digest = MessageDigest.getInstance("SHA-256").digest(archive.readBytes()).joinToString("") { "%02x".format(it) }
            var published = """{"releaseId":"v1","apps":[{"appId":"editor","desktopId":"editor.desktop","packageName":"editor","version":"1"}],"files":[{"packageName":"editor","filename":"editor.tar.gz","size":${archive.length()},"sha256":"$digest","url":"https://example.invalid/editor.tar.gz"}]}""".toByteArray()
            val repo = ProjectRepository(null, { published })
            val source = object : StoreDirectorySource {
                override fun restore() = null
                override fun check(currentHash: String?) = StoreDirectorySnapshot("next",
                    """{"releaseId":"v2","apps":[],"files":[]}""".toByteArray(), emptyList(), "2")
                override fun save(snapshot: StoreDirectorySnapshot) { published = snapshot.body }
            }
            val update = StoreDirectoryUpdate(0, {}, h.scope, source, { _, _ -> })
            h.ready = { directory -> repo.prepare(root, "editor", directory) }
            h.download = { repo.validatePreparedPlan(root, plan("editor")) }
            val pending = CompletableDeferred<Unit>()
            var first = true
            h.commitResult = {
                if (failure == ErrorCode.PKG_COMMIT_FAILED && first) {
                    first = false
                    pending.await()
                    PkgResult.Err(failure, "database unavailable")
                } else PkgResult.Ok(Unit)
            }
            h.controller.plan(StoreTxState.Kind.INSTALL, null, repo.currentCatalog) {
                if (failure == ErrorCode.PKG_LOCK_BUSY && first) {
                    first = false
                    pending.await()
                    PkgResult.Err(failure, "locked")
                } else PkgResult.Ok(plan("editor"))
            }
            assertTrue(h.state.inFlight)
            update.request()
            update.confirm(update.state.value)
            assertEquals(StoreDirectoryUpdateStage.UPDATED, update.state.value.stage)
            pending.complete(Unit)
            assertEquals("InstallRepairConfirmation", h.state.phase)
            h.controller.confirmInstallRepair(h.state.requestToken)
            assertEquals("v1", repo.releaseId)
            assertEquals("Completed", h.state.phase)
            h.controller.plan(StoreTxState.Kind.INSTALL, null, repo.currentCatalog) { error("removed application") }
            assertEquals("v2", repo.releaseId)
            assertEquals("应用缺失", h.state.error)
        } finally {
            root.deleteRecursively()
        }
    }

    @Test fun confirmedInstallRepairsLockAndDatabaseThenReplansOnce() = withHarness { h ->
        var attempts = 0
        h.controller.plan(StoreTxState.Kind.INSTALL, null) {
            if (++attempts == 1) PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "locked") else PkgResult.Ok(plan("fresh"))
        }
        assertEquals("InstallRepairConfirmation", h.state.phase)
        assertEquals(0, h.repairs)
        val request = h.state.requestToken
        h.controller.confirmInstallRepair(request)
        h.controller.confirmInstallRepair(request)
        assertEquals(1, h.repairs)
        assertEquals(1, h.databaseRepairs)
        assertEquals(2, attempts)
        assertEquals(1, h.commits)
        assertEquals("Completed", h.state.phase)
    }

    @Test fun existingQuarantineOnlyUsedOnConfirmedFreshCommit() = withHarness { h ->
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_DEPENDENCY_CONFLICT, "file_conflicts") }
        h.plan()
        assertEquals("InstallRepairConfirmation", h.state.phase)
        assertEquals(0, h.fileRepairs)
        val request = h.state.requestToken
        h.commitResult = { PkgResult.Ok(Unit) }
        h.controller.confirmInstallRepair(request)
        h.controller.confirmInstallRepair(request)
        assertEquals(0, h.databaseRepairs)
        assertEquals(1, h.fileRepairs)
        assertEquals(2, h.plans)
        assertEquals(2, h.commits)
        assertEquals("Completed", h.state.phase)
    }

    @Test fun repeatedInstallFailureStopsAfterOneRepair() = withHarness { h ->
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_COMMIT_FAILED, "database unavailable") }
        h.plan()
        h.controller.confirmInstallRepair(h.state.requestToken)
        h.controller.confirmInstallRepair(h.state.requestToken)
        assertEquals("Failed", h.state.phase)
        assertEquals("修复失败", h.state.error)
        assertEquals(0, h.repairs)
        assertEquals(1, h.databaseRepairs)
        assertEquals(2, h.commits)
    }

    @Test fun cancelledRepairCannotModifyTheDatabase() = withHarness { h ->
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { PkgResult.Err(ErrorCode.PKG_COMMIT_FAILED, "database unavailable") }
        val request = h.state.requestToken
        h.controller.dismissInstallRepair(request)
        h.controller.confirmInstallRepair(request)
        assertEquals("Failed", h.state.phase)
        assertEquals(0, h.databaseRepairs)
        assertEquals(0, h.commits)
    }

    @Test fun lockErrorWaitsForConfirmationAndReleasesOnlyOnce() = withHarness { h ->
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "locked") }
        assertEquals("LockRepairConfirmation", h.state.phase)
        assertEquals(0, h.repairs)
        val request = h.state.requestToken
        h.controller.repairLock(request - 1)
        assertEquals(0, h.repairs)
        h.controller.repairLock(request)
        h.controller.repairLock(request)
        assertEquals(1, h.repairs)
        assertEquals("LockRepaired", h.state.phase)
        assertFalse(h.state.inFlight)
        assertEquals(0, h.commits)
        assertEquals(0, h.refreshes)
    }

    @Test fun cancellingLockRepairNeverReleasesAndCannotBeConfirmedLater() = withHarness { h ->
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "locked") }
        val request = h.state.requestToken
        h.controller.dismissLockRepair(request)
        h.controller.repairLock(request)
        assertEquals("Failed", h.state.phase)
        assertEquals(0, h.repairs)
    }

    @Test fun lockRepairRetainsFailureForExplicitRetryAndBlocksReplacement() = withHarness { h ->
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "locked") }
        val request = h.state.requestToken
        val release = CompletableDeferred<PkgResult<Unit>>()
        h.repair = { release.await() }
        h.controller.repairLock(request)
        h.controller.repairLock(request)
        h.plan("other")
        h.controller.dismissLockRepair(request)
        assertEquals("RepairingLock", h.state.phase)
        assertEquals(0, h.plans)
        assertEquals(1, h.repairs)
        release.complete(PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "in use"))
        assertEquals("LockRepairFailed", h.state.phase)
        h.repair = { PkgResult.Ok(Unit) }
        h.controller.repairLock(request)
        assertEquals("LockRepaired", h.state.phase)
        assertEquals(2, h.repairs)
        assertEquals(0, h.commits)
        h.plan("after-repair")
        assertEquals("Completed", h.state.phase)
        assertEquals(1, h.commits)
    }

    @Test fun lockRepairDoesNotResubmitAnAlreadyAttemptedCommit() = withHarness { h ->
        h.commitResult = { PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "locked") }
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { PkgResult.Ok(plan("remove")) }
        assertEquals("LockRepairConfirmation", h.state.phase)
        h.controller.repairLock(h.state.requestToken)
        assertEquals("LockRepaired", h.state.phase)
        assertEquals(1, h.commits)
    }

    @Test fun lockRepairShowsTheActualFailureAndClearsItOnRetry() = withHarness { h ->
        val failures = listOf(
            Triple(ErrorCode.PKG_LOCK_BUSY, "lock_in_use", LockRepairFailure.IN_USE),
            Triple(ErrorCode.PKG_COMMIT_FAILED, "lock_inspection_unavailable", LockRepairFailure.INSPECTION_UNAVAILABLE),
            Triple(ErrorCode.PKG_LOCK_BUSY, "lock_changed", LockRepairFailure.LOCK_CHANGED),
            Triple(ErrorCode.PKG_COMMIT_FAILED, "lock_release_permission_denied", LockRepairFailure.PERMISSION_DENIED),
            Triple(ErrorCode.PKG_PROTOCOL_ERROR, "socket unavailable", LockRepairFailure.SERVICE_UNAVAILABLE),
            Triple(ErrorCode.PKG_RECOVERY_REQUIRED, "recovery required", LockRepairFailure.RECOVERY_REQUIRED),
            Triple(ErrorCode.PKG_COMMIT_FAILED, "lock_release_failed", LockRepairFailure.IO_ERROR),
        )
        h.controller.plan(StoreTxState.Kind.REMOVE, null) { PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "locked") }
        val request = h.state.requestToken
        for ((code, detail, expected) in failures) {
            h.repair = { PkgResult.Err(code, detail) }
            h.controller.repairLock(request)
            assertEquals("LockRepairFailed", h.state.phase)
            assertEquals(expected, h.state.lockRepairFailure)
        }
        val release = CompletableDeferred<PkgResult<Unit>>()
        h.repair = { release.await() }
        h.controller.repairLock(request)
        assertEquals("RepairingLock", h.state.phase)
        assertNull(h.state.lockRepairFailure)
        release.complete(PkgResult.Ok(Unit))
        assertEquals("LockRepaired", h.state.phase)
        assertEquals(0, h.commits)
    }

    @Test fun connectionFailureIsVisibleAndDoesNotCreateOrCommitAPlan() = withHarness { h ->
        h.ready = { throw com.zkwz.spatialstudio.pkgman.ProjectRepositoryConnectionException() }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { error("must not plan after connection failure") }
        assertEquals("InstallRepairConfirmation", h.state.phase)
        assertEquals("尝试访问应用服务失败", h.state.error)
        assertEquals(h.state.error, h.state.message)
        assertEquals(0, h.commits)
        h.controller.dismissInstallRepair(h.state.requestToken)
        h.controller.dismiss()
        h.ready = { true }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { PkgResult.Ok(plan("retry")) }
        assertEquals("Completed", h.state.phase)
    }

    @Test fun missingApplicationDoesNotCreateOrCommitAPlan() = withHarness { h ->
        h.ready = { throw com.zkwz.spatialstudio.pkgman.ProjectRepositoryApplicationMissingException() }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { error("missing package cannot plan") }
        assertEquals("InstallRepairConfirmation", h.state.phase)
        assertEquals("应用缺失", h.state.error)
        assertEquals(0, h.commits)
    }

    @Test fun metadataFailureRetainsItsOwnFeedback() = withHarness { h ->
        h.ready = { throw StorePreparationException("应用中心下载信息解析失败") }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { error("invalid metadata cannot plan") }
        assertEquals("应用中心下载信息解析失败", h.state.error)
        assertEquals(0, h.commits)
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

    @Test fun incompleteRestoreAfterUnlockStopsBeforeReplanning() = withHarness { h ->
        h.repair = { PkgResult.Err(ErrorCode.PKG_RECOVERY_REQUIRED, "interrupted_files_not_restored") }
        h.controller.plan(StoreTxState.Kind.INSTALL, null) { PkgResult.Err(ErrorCode.PKG_LOCK_BUSY, "locked") }
        h.controller.confirmInstallRepair(h.state.requestToken)
        assertEquals("RecoveryRequired", h.state.phase)
        assertEquals(0, h.databaseRepairs)
        assertEquals(0, h.commits)
        assertNull(h.state.plan)
    }

    @Test fun deferredCancelCannotHideAnIncompleteRestore() = withHarness { h ->
        val done = CompletableDeferred<PkgResult<Unit>>()
        h.commitResult = { done.await() }
        h.cancelResult = { PkgResult.Ok(true) }
        h.plan()
        h.event!!(event("Committing"))
        h.controller.cancelOrDismiss()
        assertTrue(h.state.deferredCancel)
        done.complete(PkgResult.Err(ErrorCode.PKG_RECOVERY_REQUIRED, "interrupted_files_not_restored"))
        assertEquals("RecoveryRequired", h.state.phase)
        assertEquals("7006: interrupted_files_not_restored", h.state.failureDetail)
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
        assertEquals("InstallRepairConfirmation", h.state.phase)
        assertEquals(StoreRetryAction.RECONNECT, h.state.retryAction)
        assertEquals(0, h.reads)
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

    @Test fun downloadButtonStopsAtLastByteAndIgnoresLateClicks() = withHarness { h ->
        val prepared = CompletableDeferred<Boolean>()
        val committed = CompletableDeferred<PkgResult<Unit>>()
        h.ready = { prepared.await() }
        h.commitResult = { committed.await() }
        h.plan()
        val request = h.state.requestToken
        assertFalse(h.state.canCancelDownload)
        h.controller.preparationProgress("Downloading", 1, 10)
        assertTrue(h.state.canCancelDownload)
        h.controller.cancelDownload(request - 1)
        assertFalse(h.state.cancelRequested)
        for (stage in listOf("Downloading", "Downloaded", "Verifying", "Assembling", "Unpacking")) {
            h.controller.preparationProgress(stage, 10, 10)
            assertFalse(h.state.canCancelDownload)
            h.controller.cancelDownload(request)
            assertFalse(h.state.cancelRequested)
        }
        prepared.complete(true)
        for (stage in listOf("Downloading", "LoadingPackages", "Committing")) {
            h.event!!(event(stage))
            assertFalse(h.state.canCancelDownload)
            h.controller.cancelDownload(request)
        }
        assertTrue(h.cancelled.isEmpty())
        committed.complete(PkgResult.Ok(Unit))
        assertEquals("Completed", h.state.phase)
    }

    @Test fun cancellingVolumeTransferEndsPlanningAndAllowsNextInstall() = withHarness { h ->
        val blocked = CompletableDeferred<Unit>()
        h.ready = { blocked.await(); throw java.util.concurrent.CancellationException("download cancelled") }
        h.interruptDownload = { blocked.complete(Unit) }
        h.plan()
        h.controller.preparationProgress("Downloading", 1, 100)
        h.controller.cancelDownload(h.state.requestToken)
        assertEquals("Cancelled", h.state.phase)
        assertFalse(h.state.inFlight)
        assertEquals(0, h.plans)
        assertEquals(0, h.commits)
        assertEquals(0, h.databaseRepairs)
        h.ready = { true }
        h.plan()
        assertEquals("Completed", h.state.phase)
    }

    @Test fun cancellationExceptionBeforeCommitReleasesPreparedPlanOnce() = withHarness { h ->
        val blocked = CompletableDeferred<Unit>()
        h.download = { blocked.await(); throw java.util.concurrent.CancellationException("download cancelled") }
        var interrupts = 0
        h.interruptDownload = { interrupts++ }
        h.plan()
        h.controller.cancelOrDismiss()
        h.controller.cancelOrDismiss()
        assertEquals(1, interrupts)
        blocked.complete(Unit)
        assertEquals("Cancelled", h.state.phase)
        assertEquals(listOf("tx-1"), h.cancelled)
        assertEquals(0, h.commits)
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
        assertEquals("InstallRepairConfirmation", h.state.phase); assertNull(h.state.plan)
        assertEquals(listOf("tx-1"), h.cancelled); assertEquals(0, h.commits)
    }

    @Test fun failedPlanCleanupRetainsOwnershipAndAllowsCancelRetry() = withHarness { h ->
        h.download = { error("network") }; h.cancelResult = { error("socket") }
        h.plan()
        assertEquals("ReadyToCommit", h.state.phase)
        assertEquals("tx-1", h.state.plan?.tx); assertEquals(0, h.commits)
        h.cancelResult = { PkgResult.Ok(false) }; h.controller.retryPlanRelease(h.state.requestToken)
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
        var cleanups = 0
        var cleanup: suspend () -> Unit = {}
        var postprocesses = 0
        var postprocess: suspend () -> PkgResult<Unit> = { PkgResult.Ok(Unit) }
        var recoveryResult: suspend () -> PkgResult<com.zkwz.spatialstudio.pkgman.PkgRecoveryState> = {
            PkgResult.Ok(com.zkwz.spatialstudio.pkgman.PkgRecoveryState(true, "recovery required"))
        }
        var fileRepairs = 0
        var databaseRepairs = 0
        var databaseRepair: suspend () -> PkgResult<Unit> = { PkgResult.Ok(Unit) }
        var repairs = 0
        var repair: suspend () -> PkgResult<Unit> = { PkgResult.Ok(Unit) }
        var plans = 0
        val cancelled = mutableListOf<String>()
        var event: ((PkgEvent) -> Unit)? = null
        var commitResult: suspend () -> PkgResult<Unit> = { PkgResult.Ok(Unit) }
        var cancelResult: suspend () -> PkgResult<Boolean> = { PkgResult.Ok(false) }
        var interruptDownload: () -> Unit = {}
        var download: suspend () -> Unit = {}
        var refresh: suspend () -> Unit = {}
        var ready: suspend (ByteArray?) -> Boolean = { true }
        var reads = 0
        var refreshes = 0
        var readSnapshot: suspend () -> PkgResult<PkgTxSnapshot> = { PkgResult.Ok(snapshot("tx-1", "Completed")) }
        val controller = StoreTransactions(scope, ready = { ready(it) }, commit = { _, callback ->
            commits++; event = callback; commitResult()
        }, cancel = { id -> cancelled += id; cancelResult() }, snapshot = { reads++; readSnapshot() },
            afterCommit = { refreshes++; refresh() }, beforeCommit = { download() },
            interruptDownload = { interruptDownload() },
            commitRepair = { _, callback -> fileRepairs++; commits++; event = callback; commitResult() },
            repairLock = { repairs++; repair() }, repairInstall = { databaseRepairs++; databaseRepair() }, recovery = { recoveryResult() },
            retryPostprocessing = { postprocesses++; postprocess() }, clearFailedDownload = { cleanups++; cleanup() })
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
