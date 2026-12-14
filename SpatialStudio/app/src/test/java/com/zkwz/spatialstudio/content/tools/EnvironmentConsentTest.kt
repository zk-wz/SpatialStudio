package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.rootfs.InstallOutcome
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class EnvironmentConsentTest {
    @Test fun failedPatchDownloadAllowsRetryWithoutDataDeletion() = runTest {
        var attempts = 0
        val flow = RootfsInstallWorkflow(this, { error("Existing rootfs must not be extracted") }, {},
            StandardTestDispatcher(testScheduler), prepare = {
                if (++attempts == 1) throw com.zkwz.spatialstudio.download.ArtifactUnavailable()
            }, checkForUpdate = { PendingEnvironmentUpdate("261102-1", "261103", canUseCurrent = true) })
        flow.prepareExisting()
        runCurrent()
        flow.confirmUpdate(flow.snapshot.value.request)
        runCurrent()
        val failure = flow.snapshot.value
        assertEquals(RootfsInstallPhase.PREPARE_FAILED, failure.phase)
        assertEquals(EnvironmentIssue.DOWNLOAD, failure.issue)
        assertFalse(failure.canRecover(failure.request))
        flow.prepareExisting()
        runCurrent()
        flow.confirmUpdate(flow.snapshot.value.request)
        runCurrent()
        assertEquals(2, attempts)
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
    }

    @Test fun missingDebugArchiveStopsWithoutOfferingDataDeletion() = runTest {
        val flow = RootfsInstallWorkflow(this, { throw com.zkwz.spatialstudio.download.ArtifactLocalUnavailable() }, {},
            StandardTestDispatcher(testScheduler))
        flow.request()
        flow.confirm(flow.snapshot.value.request)
        runCurrent()
        assertEquals(RootfsInstallPhase.FAILED, flow.snapshot.value.phase)
        assertTrue(flow.snapshot.value.cacheUnavailable)
        assertFalse(flow.snapshot.value.canRecover(flow.snapshot.value.request))
    }
    @Test fun existingUpdateDoesNotPrepareUntilItsMatchingConfirmation() = runTest {
        var preparations = 0
        val flow = RootfsInstallWorkflow(this, { error("Existing rootfs must not be extracted") }, {},
            StandardTestDispatcher(testScheduler), prepare = { preparations++ },
            checkForUpdate = { PendingEnvironmentUpdate("261102-1", "261103", canUseCurrent = true) })
        repeat(3) { flow.prepareExisting() }
        runCurrent()
        val first = flow.snapshot.value.request
        assertEquals(RootfsInstallPhase.UPDATE_CONFIRMATION, flow.snapshot.value.phase)
        assertEquals(0, preparations)
        flow.confirm(first)
        flow.confirmUpdate(first + 1)
        runCurrent()
        assertEquals(0, preparations)
        flow.deferUpdate(first)
        flow.confirmUpdate(first)
        runCurrent()
        assertEquals(RootfsInstallPhase.UPDATE_DEFERRED, flow.snapshot.value.phase)
        assertTrue(flow.snapshot.value.canContinue)
        assertEquals(0, preparations)
        flow.prepareExisting()
        runCurrent()
        val second = flow.snapshot.value.request
        flow.confirmUpdate(first)
        runCurrent()
        assertEquals(0, preparations)
        repeat(3) { flow.confirmUpdate(second) }
        runCurrent()
        assertEquals(1, preparations)
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
    }

    @Test fun laterOpensCurrentEnvironmentWithoutInstallingOrValidatingTheNewTarget() = runTest {
        val calls = mutableListOf<String>()
        val flow = RootfsInstallWorkflow(this, { error("must not install") }, { calls += "refresh" },
            StandardTestDispatcher(testScheduler), prepare = { error("must not update") },
            validateCompletion = { error("new target must not be required for existing environment") },
            checkForUpdate = { PendingEnvironmentUpdate("261102-1", "261103", canUseCurrent = true) },
            validateExisting = { version -> assertEquals("261102-1", version); calls += "validate" })
        flow.prepareExisting(); runCurrent()
        val request = flow.snapshot.value.request
        flow.deferUpdate(request + 1)
        assertEquals(RootfsInstallPhase.UPDATE_CONFIRMATION, flow.snapshot.value.phase)
        flow.deferUpdate(request)
        flow.deferUpdate(request)
        flow.confirmUpdate(request)
        runCurrent()
        assertEquals(listOf("validate", "refresh", "validate"), calls)
        assertEquals(RootfsInstallPhase.UPDATE_DEFERRED, flow.snapshot.value.phase)
        assertTrue(flow.snapshot.value.canContinue)
        assertFalse(flow.snapshot.value.running)
        assertEquals("261102-1", flow.snapshot.value.update?.source)
    }

    @Test fun laterCannotDeclareAnUninitializedBaselineUsable() = runTest {
        val flow = RootfsInstallWorkflow(this, { error("must not install") }, { error("must not refresh") },
            StandardTestDispatcher(testScheduler),
            checkForUpdate = { PendingEnvironmentUpdate("260815", "261103") })
        flow.prepareExisting(); runCurrent()
        flow.deferUpdate(flow.snapshot.value.request); runCurrent()
        assertEquals(RootfsInstallPhase.UPDATE_DEFERRED, flow.snapshot.value.phase)
        assertFalse(flow.snapshot.value.canContinue)
    }

    @Test fun modifiedCurrentVersionCannotBeUsedAfterDeferring() = runTest {
        val flow = RootfsInstallWorkflow(this, { error("must not install") }, { error("must not refresh") },
            StandardTestDispatcher(testScheduler),
            checkForUpdate = { PendingEnvironmentUpdate("261102-1", "261103", canUseCurrent = true) },
            validateExisting = { throw com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected(
                com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejection.RECORD_MISMATCH) })
        flow.prepareExisting(); runCurrent()
        flow.deferUpdate(flow.snapshot.value.request); runCurrent()
        assertEquals(RootfsInstallPhase.PREPARE_FAILED, flow.snapshot.value.phase)
        assertFalse(flow.snapshot.value.canContinue)
    }

    @Test fun deletionCannotStartEarlyAndCancelledCountdownDoesNotAuthorizeAnotherRequest() = runTest {
        var deletions = 0
        val flow = RootfsInstallWorkflow(this, { InstallOutcome(false, null, false, null) }, {},
            StandardTestDispatcher(testScheduler))
        flow.request()
        flow.confirm(flow.snapshot.value.request)
        runCurrent()
        val recovery = EnvironmentRecoveryWorkflow(this, flow, { deletions++; true },
            nowNanos = { testScheduler.currentTime * 1_000_000L })
        recovery.request(flow.snapshot.value.request)
        val first = recovery.snapshot.value.request
        recovery.acknowledgeDeletion(first)
        runCurrent()
        advanceTimeBy(9_999)
        runCurrent()
        recovery.confirmDeletion(first)
        assertEquals(0, deletions)
        assertEquals(EnvironmentRecoveryPhase.VERIFICATION, recovery.snapshot.value.phase)
        recovery.cancel(first)
        recovery.request(flow.snapshot.value.request)
        val second = recovery.snapshot.value.request
        recovery.acknowledgeDeletion(second)
        runCurrent()
        assertEquals(10, recovery.snapshot.value.remainingSeconds)
        advanceTimeBy(1)
        runCurrent()
        recovery.confirmDeletion(first)
        recovery.confirmDeletion(second)
        assertEquals(0, deletions)
        assertEquals(EnvironmentRecoveryPhase.VERIFICATION, recovery.snapshot.value.phase)
        advanceTimeBy(9_999)
        runCurrent()
        assertEquals(0, recovery.snapshot.value.remainingSeconds)
        recovery.cancel(second)
        recovery.confirmDeletion(second)
        assertEquals(0, deletions)
        assertEquals(EnvironmentRecoveryPhase.IDLE, recovery.snapshot.value.phase)
    }
}
