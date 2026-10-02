package com.zkwz.spatialstudio.content.tools

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ApplicationToolTaskTest {
    @Test fun duplicateClicksAreSingleFlight() = runTest {
        var calls = 0
        val completion = CompletableDeferred<String>()
        val task = ApplicationToolTask(this, StandardTestDispatcher(testScheduler)) { calls++; completion.await() }
        assertTrue(task.start())
        repeat(20) { assertFalse(task.start()) }
        runCurrent()
        assertEquals(1, calls)
        completion.complete("complete"); runCurrent()
        assertFalse(task.snapshot.value.running)
        assertEquals("complete", task.snapshot.value.value)
    }
    @Test fun disposingAViewDoesNotCancelWorkAndNewViewSeesResult() = runTest {
        val result = CompletableDeferred<String>()
        val task = ApplicationToolTask(this, StandardTestDispatcher(testScheduler)) { result.await() }
        val view = backgroundScope.launch { task.snapshot.collect() }
        task.start(); runCurrent(); view.cancel(); runCurrent()
        assertTrue(task.snapshot.value.running)
        result.complete("persisted result"); runCurrent()
        assertEquals("persisted result", task.snapshot.value.value)
        assertFalse(task.snapshot.value.failed)
    }
    @Test fun failureIsObservableKeepsPreviousResultAndCanRetry() = runTest {
        var attempt = 0
        val task = ApplicationToolTask(this, StandardTestDispatcher(testScheduler)) {
            attempt++
            if (attempt == 2) error("private exception body")
            "result-$attempt"
        }
        task.start(); runCurrent(); task.start(); runCurrent()
        assertTrue(task.snapshot.value.failed)
        assertEquals("result-1", task.snapshot.value.value)
        task.start(); runCurrent()
        assertFalse(task.snapshot.value.failed)
        assertEquals("result-3", task.snapshot.value.value)
    }
    @Test fun cancellationBeforeDispatchCannotLeaveRunningFlagStuck() = runTest {
        val owner = CoroutineScope(SupervisorJob() + StandardTestDispatcher(testScheduler))
        var ran = false
        val task = ApplicationToolTask(owner, StandardTestDispatcher(testScheduler)) { ran = true }
        task.start(); owner.cancel(); runCurrent()
        assertFalse(ran)
        assertFalse(task.snapshot.value.running)
        assertTrue(task.snapshot.value.failed)
    }
    @Test fun oneToolFailureDoesNotAffectAnotherTool() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val result = CompletableDeferred<String>()
        val scan = ApplicationToolTask(this, dispatcher) { result.await() }
        val export = ApplicationToolTask(this, dispatcher) { error("unavailable") }
        scan.start(); export.start(); runCurrent()
        assertTrue(scan.snapshot.value.running)
        assertTrue(export.snapshot.value.failed)
        result.complete("videos"); runCurrent()
        assertEquals("videos", scan.snapshot.value.value)
    }
}
