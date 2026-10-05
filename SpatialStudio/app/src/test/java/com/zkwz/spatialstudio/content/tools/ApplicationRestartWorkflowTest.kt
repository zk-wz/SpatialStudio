package com.zkwz.spatialstudio.content.tools

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ApplicationRestartWorkflowTest {
    @Test fun cancelAndStaleConfirmationNeverRestart() = runTest {
        var calls = 0
        val flow = ApplicationRestartWorkflow(this) { calls++; ApplicationRestartResult.RESTARTED }
        flow.request()
        val cancelled = flow.snapshot.value.request
        flow.cancel(cancelled)
        flow.confirmSaved(cancelled)
        flow.request()
        flow.confirmSaved(cancelled)
        runCurrent()
        assertEquals(0, calls)
        assertEquals(ApplicationRestartPhase.CONFIRMATION, flow.snapshot.value.phase)
    }

    @Test fun duplicateConfirmationRunsOnceAndWaitsForActualCompletion() = runTest {
        val completion = CompletableDeferred<ApplicationRestartResult>()
        var calls = 0
        val flow = ApplicationRestartWorkflow(this) { calls++; completion.await() }
        flow.request()
        val request = flow.snapshot.value.request
        flow.confirmSaved(request)
        flow.confirmSaved(request)
        flow.request()
        flow.cancel(request)
        runCurrent()
        assertEquals(1, calls)
        assertTrue(flow.snapshot.value.running)
        completion.complete(ApplicationRestartResult.RESTARTED)
        runCurrent()
        assertEquals(ApplicationRestartPhase.FINISHED, flow.snapshot.value.phase)
    }

    @Test fun busyAndUnconfirmedExitRequireAnotherExplicitConfirmation() = runTest {
        var result = ApplicationRestartResult.BUSY
        val flow = ApplicationRestartWorkflow(this) { result }
        for (next in listOf(ApplicationRestartResult.BUSY, ApplicationRestartResult.STOP_UNCONFIRMED)) {
            result = next
            flow.request()
            flow.confirmSaved(flow.snapshot.value.request)
            runCurrent()
            assertEquals(ApplicationRestartPhase.FAILED, flow.snapshot.value.phase)
            assertEquals(next, flow.snapshot.value.result)
        }
        assertEquals(ApplicationRestartPhase.IDLE, ApplicationRestartWorkflow(this) { result }.snapshot.value.phase)
    }
}
