package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.rootfs.InstallOutcome
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RootfsInstallWorkflowTest {
    private val ok = InstallOutcome(true, null, false, null)

    @Test fun downloadedImageWaitsForTheMatchingAccountWithoutRestarting() = runTest {
        val operations = mutableListOf<String>()
        val flow = RootfsInstallWorkflow(this, { operations += "extract"; ok }, { operations += "refresh" },
            StandardTestDispatcher(testScheduler), downloadImage = { operations += "download" })
        flow.request()
        val request = flow.snapshot.value.request
        flow.confirm(request, awaitingAccount = true)
        runCurrent()
        flow.accountPrepared(request - 1)
        flow.confirm(request)
        runCurrent()
        assertEquals(listOf("download"), operations)
        flow.accountPrepared(request)
        runCurrent()
        assertEquals(listOf("download", "extract", "refresh"), operations)
        assertTrue(flow.snapshot.value.canContinue)
    }

    @Test fun accountSubmittedBeforeImageDoesNotSkipOrRepeatDownload() = runTest {
        val operations = mutableListOf<String>()
        val flow = RootfsInstallWorkflow(this, { operations += "extract"; ok }, {},
            StandardTestDispatcher(testScheduler), downloadImage = { operations += "download" })
        flow.request()
        val request = flow.snapshot.value.request
        flow.confirm(request, awaitingAccount = true)
        flow.accountPrepared(request)
        runCurrent()
        assertEquals(listOf("download", "extract"), operations)
        assertTrue(flow.snapshot.value.canContinue)
    }

    @Test fun skippedPatchStepsCannotDeclareAnUnmetTargetReady() = runTest {
        val plan = listOf("overlay", "configuration", "catalog").map {
            com.zkwz.spatialstudio.rootfs.InitializationSegment("261102-1/$it", it)
        }
        var installs = 0
        var targetReached = false
        val flow = RootfsInstallWorkflow(this, { progress ->
            installs++
            progress.image(1, 1, complete = true)
            ok
        }, {}, StandardTestDispatcher(testScheduler), prepare = { progress ->
            progress.skip("overlay"); progress.skip("configuration")
        }, progressPlan = { plan }, prepareOwnsOverlay = true, validateCompletion = {
            if (!targetReached) throw com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected(
                com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejection.TARGET_NOT_REACHED)
        })
        flow.request(); flow.confirm(flow.snapshot.value.request); runCurrent()
        assertEquals(RootfsInstallPhase.PREPARE_FAILED, flow.snapshot.value.phase)
        assertTrue(flow.snapshot.value.progress.failed)
        assertEquals(2, flow.snapshot.value.progress.completed)
        targetReached = true
        flow.prepareExisting(); runCurrent()
        assertEquals(1, installs)
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
    }

    @Test fun progressFailureAndPreparationRetryNeverRepeatExtractionOrCountFailedSegment() = runTest {
        val prefix = "261102"
        val plan = listOf("overlay", "configuration", "session", "applications", "catalog").map {
            com.zkwz.spatialstudio.rootfs.InitializationSegment("$prefix/$it", it)
        }
        var installs = 0
        var attempts = 0
        var oldReporter: com.zkwz.spatialstudio.rootfs.InitializationReporter? = null
        val flow = RootfsInstallWorkflow(this, { progress ->
            installs++
            progress.image(100, 100, complete = true)
            for (step in listOf("overlay", "configuration")) { progress.begin(step); progress.done(step) }
            ok
        }, {}, StandardTestDispatcher(testScheduler), prepare = { progress ->
            progress.begin("session"); progress.done("session")
            progress.begin("applications")
            if (++attempts == 1) { oldReporter = progress; error("installation failed") }
            progress.done("applications")
        }, progressPlan = { plan })
        flow.request(); flow.confirm(flow.snapshot.value.request); runCurrent()
        assertEquals(RootfsInstallPhase.PREPARE_FAILED, flow.snapshot.value.phase)
        assertEquals(0.6f, flow.snapshot.value.progress.fraction)
        flow.prepareExisting(); runCurrent()
        assertEquals(1, installs)
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
        assertEquals(1f, flow.snapshot.value.progress.fraction)
        val complete = flow.snapshot.value
        oldReporter!!.fail()
        assertEquals(complete, flow.snapshot.value)
    }

    @Test fun refreshFailureRetainsCompletedPatchSegmentsAndRetryOnlyRefreshes() = runTest {
        val prefix = "261102"
        val plan = listOf("overlay", "configuration", "catalog").map {
            com.zkwz.spatialstudio.rootfs.InitializationSegment("$prefix/$it", it)
        }
        var refreshes = 0
        var installs = 0
        val flow = RootfsInstallWorkflow(this, { progress ->
            installs++
            progress.image(1, 1, complete = true)
            for (step in listOf("overlay", "configuration")) { progress.begin(step); progress.done(step) }
            ok
        }, { if (++refreshes == 1) error("catalog unavailable") }, StandardTestDispatcher(testScheduler), progressPlan = { plan })
        flow.request(); flow.confirm(flow.snapshot.value.request); runCurrent()
        assertEquals(RootfsInstallPhase.REFRESH_FAILED, flow.snapshot.value.phase)
        assertEquals(2, flow.snapshot.value.progress.completed)
        flow.retryRefresh(); runCurrent()
        assertEquals(1, installs)
        assertEquals(1f, flow.snapshot.value.progress.fraction)
    }

    @Test fun preparationFailureRetriesWithoutReextractingRootfs() = runTest {
        var installs = 0; var prepares = 0; var refreshes = 0
        val flow = RootfsInstallWorkflow(this, { installs++; ok }, { refreshes++ },
            StandardTestDispatcher(testScheduler), prepare = { prepares++; if (prepares == 1) error("not ready") })
        flow.request(); flow.confirm(flow.snapshot.value.request); runCurrent()
        assertEquals(RootfsInstallPhase.PREPARE_FAILED, flow.snapshot.value.phase)
        assertEquals(0, refreshes)
        flow.request(); flow.retryRefresh(); runCurrent()
        assertEquals(1, prepares)
        repeat(5) { flow.prepareExisting() }; runCurrent()
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
        assertEquals(1, installs); assertEquals(2, prepares); assertEquals(1, refreshes)
    }

    @Test fun existingRootfsCompletesDefaultsWithoutInstallAuthorization() = runTest {
        val calls = mutableListOf<String>()
        val flow = RootfsInstallWorkflow(this, { error("must preserve rootfs") }, { calls += "refresh" },
            StandardTestDispatcher(testScheduler), prepare = { calls += "prepare" })
        repeat(5) { flow.prepareExisting() }; runCurrent()
        assertEquals(listOf("prepare", "refresh"), calls)
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
    }

    @Test fun confirmationCancellationAndStaleEventsNeverInstall() = runTest {
        var installs = 0
        val flow = RootfsInstallWorkflow(this, { installs++; ok }, {}, StandardTestDispatcher(testScheduler))
        flow.request(); val first = flow.snapshot.value.request
        runCurrent(); assertEquals(0, installs)
        flow.cancelConfirmation(first); flow.confirm(first); runCurrent()
        assertEquals(0, installs)
        flow.request(); val second = flow.snapshot.value.request
        assertNotEquals(first, second)
        flow.confirm(first); flow.cancelConfirmation(first)
        assertEquals(RootfsInstallPhase.CONFIRMATION, flow.snapshot.value.phase)
        flow.confirm(second); runCurrent()
        assertEquals(1, installs)
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
    }

    @Test fun duplicateConfirmationIsSingleFlightAndRefreshFollowsSuccess() = runTest {
        val installed = CompletableDeferred<InstallOutcome>()
        val calls = mutableListOf<String>()
        val flow = RootfsInstallWorkflow(this, { calls += "install"; installed.await() },
            { calls += "refresh" }, StandardTestDispatcher(testScheduler))
        flow.request(); val request = flow.snapshot.value.request
        repeat(10) { flow.confirm(request) }; runCurrent()
        flow.request(); flow.retryRefresh(); flow.cancelConfirmation(request)
        assertEquals(listOf("install"), calls)
        assertEquals(RootfsInstallPhase.INSTALLING, flow.snapshot.value.phase)
        installed.complete(ok); runCurrent()
        assertEquals(listOf("install", "refresh"), calls)
    }

    @Test fun refreshRetryNeverRepeatsSuccessfulInstallation() = runTest {
        var installs = 0; var refreshes = 0
        val flow = RootfsInstallWorkflow(this, { installs++; ok },
            { refreshes++; if (refreshes == 1) error("read failed") }, StandardTestDispatcher(testScheduler))
        flow.request(); flow.confirm(flow.snapshot.value.request); runCurrent()
        assertEquals(RootfsInstallPhase.REFRESH_FAILED, flow.snapshot.value.phase)
        flow.request(); assertEquals(RootfsInstallPhase.REFRESH_FAILED, flow.snapshot.value.phase)
        repeat(10) { flow.retryRefresh() }; runCurrent()
        assertEquals(1, installs); assertEquals(2, refreshes)
        assertEquals(RootfsInstallPhase.SUCCEEDED, flow.snapshot.value.phase)
    }

    @Test fun rejectedAndCancelledInstallDoNotRefresh() = runTest {
        for (result in listOf(InstallOutcome(false, ErrorCode.ROOTFS_INSTALL_IN_PROGRESS, false, "busy"),
            InstallOutcome(false, null, true, null))) {
            var refreshes = 0
            val flow = RootfsInstallWorkflow(this, { result }, { refreshes++ }, StandardTestDispatcher(testScheduler))
            flow.request(); flow.confirm(flow.snapshot.value.request); runCurrent()
            assertEquals(0, refreshes)
            assertEquals(if (result.canceled) RootfsInstallPhase.CANCELLED else RootfsInstallPhase.FAILED, flow.snapshot.value.phase)
        }
    }

    @Test fun cancellationBeforeDispatchCannotLeaveInstallingStuck() = runTest {
        val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        var installs = 0
        val flow = RootfsInstallWorkflow(owner, { installs++; ok }, {}, StandardTestDispatcher(testScheduler))
        flow.request(); flow.confirm(flow.snapshot.value.request); owner.cancel(); runCurrent()
        assertEquals(0, installs)
        assertEquals(RootfsInstallPhase.FAILED, flow.snapshot.value.phase)
    }

    @Test fun cancelledRefreshRetainsKnownInstallationSuccess() = runTest {
        val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        val flow = RootfsInstallWorkflow(owner, { ok }, { awaitCancellation() }, StandardTestDispatcher(testScheduler))
        flow.request(); flow.confirm(flow.snapshot.value.request); runCurrent()
        owner.cancel(); runCurrent()
        assertEquals(RootfsInstallPhase.REFRESH_FAILED, flow.snapshot.value.phase)
    }

    @Test fun exceptionDoesNotAuthorizeAnUnconfirmedRetry() = runTest {
        var calls = 0
        val flow = RootfsInstallWorkflow(this, { calls++; error("uncertain result") }, {}, StandardTestDispatcher(testScheduler))
        flow.request(); val old = flow.snapshot.value.request; flow.confirm(old); runCurrent()
        assertEquals(RootfsInstallPhase.FAILED, flow.snapshot.value.phase)
        flow.retryRefresh(); flow.confirm(old); runCurrent()
        assertEquals(1, calls)
    }
}
