package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionStopWorkflowTest {
    @Test fun cancellationAndStaleConfirmationHaveNoSideEffects() = runTest {
        var stops = 0; var closes = 0
        val f = SessionStopWorkflow(this, { emptyList() }, { closes++ }, { stops++; SessionStopResult.STOPPED }, StandardTestDispatcher(testScheduler))
        f.request(); val first = f.snapshot.value.request
        runCurrent(); assertEquals(0, stops)
        f.cancel(first); f.confirm(first); f.closeWindows(first); runCurrent()
        f.request(); val second = f.snapshot.value.request
        f.confirm(first); f.cancel(first); runCurrent()
        assertEquals(SessionStopPhase.CONFIRMATION, f.snapshot.value.phase)
        assertEquals(0, stops); assertEquals(0, closes)
        f.confirm(second); f.confirm(second); runCurrent()
        assertEquals(1, stops); assertEquals(SessionStopResult.STOPPED, f.snapshot.value.result)
    }

    @Test fun closingNeverAutomaticallyStopsAndNewWindowsRemainProtected() = runTest {
        val a = WindowId("w-1"); val b = WindowId("w-2")
        var windows = listOf(a); val closed = mutableListOf<WindowId>(); var stops = 0
        val f = SessionStopWorkflow(this, { windows }, { closed += it; windows = listOf(b) }, { stops++; SessionStopResult.STOPPED }, StandardTestDispatcher(testScheduler))
        f.request(); val token = f.snapshot.value.request
        f.confirm(token); runCurrent()
        assertEquals(SessionStopResult.WINDOWS_OPEN, f.snapshot.value.result); assertEquals(0, stops)
        f.closeWindows(token); runCurrent()
        assertEquals(listOf(a), closed)
        assertEquals(SessionStopPhase.CONFIRMATION, f.snapshot.value.phase)
        f.confirm(token); runCurrent(); assertEquals(0, stops)
        windows = emptyList(); runCurrent(); assertEquals(0, stops)
        f.cancel(token); f.confirm(token); runCurrent(); assertEquals(0, stops)
    }

    @Test fun exclusiveAdmissionRechecksLateWindowAndBusyRequiresNewConfirmation() = runTest {
        var windows = emptyList<WindowId>(); var attempts = 0
        val f = SessionStopWorkflow(this, { windows }, {}, { check ->
            attempts++
            windows = listOf(WindowId("w-late"))
            if (check()) SessionStopResult.STOPPED else SessionStopResult.WINDOWS_OPEN
        }, StandardTestDispatcher(testScheduler))
        f.request(); f.confirm(f.snapshot.value.request); runCurrent()
        assertEquals(1, attempts); assertEquals(SessionStopResult.WINDOWS_OPEN, f.snapshot.value.result)
        assertEquals(SessionStopPhase.CONFIRMATION, f.snapshot.value.phase)
        for (result in listOf(SessionStopResult.PACKAGE_BUSY, SessionStopResult.UNCONFIRMED, SessionStopResult.WINDOW_STATE_UNKNOWN)) {
            var calls = 0
            val busy = SessionStopWorkflow(this, { emptyList() }, {}, { calls++; result }, StandardTestDispatcher(testScheduler))
            busy.request(); val token = busy.snapshot.value.request
            busy.confirm(token); runCurrent(); busy.confirm(token); runCurrent()
            assertEquals(1, calls); assertEquals(result, busy.snapshot.value.result)
        }
    }

    @Test fun suspendedCloseIsSingleFlightAndFailureNeverStops() = runTest {
        val ready = CompletableDeferred<Unit>(); var closes = 0; var stops = 0
        val f = SessionStopWorkflow(this, { listOf(WindowId("w-1")) }, { closes++; ready.await(); error("fixture") }, { stops++; SessionStopResult.STOPPED }, StandardTestDispatcher(testScheduler))
        f.request(); val token = f.snapshot.value.request
        f.closeWindows(token); runCurrent()
        f.closeWindows(token); f.confirm(token); f.cancel(token); f.request(); runCurrent()
        assertEquals(1, closes); assertEquals(SessionStopPhase.REQUESTING_CLOSE, f.snapshot.value.phase)
        ready.complete(Unit); runCurrent()
        assertEquals(SessionStopPhase.FAILED, f.snapshot.value.phase); assertEquals(0, stops)
    }

    @Test fun cancelledApplicationScopeDoesNotLeaveAnActiveTask() = runTest {
        val owner = CoroutineScope(Job() + StandardTestDispatcher(testScheduler))
        val f = SessionStopWorkflow(owner, { emptyList() }, {}, { awaitCancellation() }, StandardTestDispatcher(testScheduler))
        f.request(); f.confirm(f.snapshot.value.request); runCurrent()
        owner.cancel(); runCurrent()
        assertEquals(SessionStopPhase.FAILED, f.snapshot.value.phase)
    }
}
