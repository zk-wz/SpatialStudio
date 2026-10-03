package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CoordinatedSessionStopTest {
    @Test fun refusalStillCleansUpAndNeverCallsStop() = runTest {
        var stops = 0; val finishes = mutableListOf<Boolean>()
        assertFalse(coordinatedSessionStop({ false }, { stops++; true }, { finishes += it }))
        assertEquals(0, stops); assertEquals(listOf(false), finishes)
    }
    @Test fun finishReceivesOnlyConfirmedExitAndRunsBeforeReturn() = runTest {
        for (outcome in listOf(false, true)) {
            val calls = mutableListOf<String>()
            assertEquals(outcome, coordinatedSessionStop({ calls += "prepare"; true },
                { calls += "stop"; outcome }, { calls += "finish:$it" }))
            assertEquals(listOf("prepare", "stop", "finish:$outcome"), calls)
        }
    }
    @Test fun preparationAndStopExceptionsBothRollBack() = runTest {
        for (failPrepare in listOf(false, true)) {
            var finished: Boolean? = null
            try {
                coordinatedSessionStop({ if (failPrepare) error("prepare"); true }, { error("stop") }, { finished = it })
                fail("expected failure")
            } catch (_: IllegalStateException) { }
            assertEquals(false, finished)
        }
    }
    @Test fun cancellationAfterPermitAcquisitionWaitsForCleanup() = runTest {
        val cleanup = CompletableDeferred<Unit>(); val startedCleanup = CompletableDeferred<Unit>()
        var finished = false
        val job = launch {
            coordinatedSessionStop({ awaitCancellation() }, { fail("must not stop"); true }, {
                assertFalse(it); startedCleanup.complete(Unit); cleanup.await(); finished = true
            })
        }
        runCurrent(); job.cancel(); runCurrent()
        assertTrue(startedCleanup.isCompleted); assertFalse(job.isCompleted)
        cleanup.complete(Unit); job.join(); assertTrue(finished)
    }
    @Test fun cancellationDuringCleanupDoesNotReclassifyConfirmedExit() = runTest {
        val cleanup = CompletableDeferred<Unit>(); var confirmed = false
        val job = launch {
            coordinatedSessionStop({ true }, { true }, { confirmed = it; cleanup.await() })
        }
        runCurrent(); job.cancel(); runCurrent()
        assertTrue(confirmed); assertFalse(job.isCompleted)
        cleanup.complete(Unit); job.join()
    }
    @Test fun cleanupFailureCannotBeReportedAsSuccessfulStop() = runTest {
        try { coordinatedSessionStop({ true }, { true }, { error("cleanup unconfirmed") }); fail("expected error") }
        catch (_: IllegalStateException) { }
    }
}
