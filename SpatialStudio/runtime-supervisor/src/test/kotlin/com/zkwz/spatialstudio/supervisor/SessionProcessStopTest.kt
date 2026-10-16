package com.zkwz.spatialstudio.supervisor

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionProcessStopTest {
    private class FakeProcess(val alive: () -> Boolean, val force: () -> Unit = {}) : Process() {
        var kills = 0
        override fun isAlive() = alive()
        override fun destroyForcibly(): Process { kills++; force(); return this }
        override fun destroy() { error("unexpected graceful signal") }
        override fun waitFor(): Int = error("blocking waitFor must never be used")
        override fun exitValue(): Int = if (isAlive) throw IllegalThreadStateException() else 0
        override fun getInputStream() = ByteArrayInputStream(byteArrayOf())
        override fun getErrorStream() = ByteArrayInputStream(byteArrayOf())
        override fun getOutputStream() = ByteArrayOutputStream()
    }

    @Test fun gracefulExitDoesNotKillAndActorCanKeepRunning() = runTest {
        var actorRan = false
        val process = FakeProcess({ testScheduler.currentTime < 50 })
        launch { delay(10); actorRan = true }
        assertEquals(ProcessStopResult.EXITED, stopSessionProcess(process, 100, 40))
        assertTrue(actorRan)
        assertEquals(0, process.kills)
        assertEquals(50, testScheduler.currentTime)
    }

    @Test fun forceIsFollowedByAnExitObservation() = runTest {
        var alive = true
        val process = FakeProcess({ alive }, { launch { delay(10); alive = false } })
        assertEquals(ProcessStopResult.FORCED, stopSessionProcess(process, 100, 40))
        assertEquals(1, process.kills)
        assertFalse(process.isAlive)
        assertEquals(125, testScheduler.currentTime)
    }

    @Test fun ignoredKillReturnsAtSecondDeadlineWithoutClaimingExit() = runTest {
        val process = FakeProcess({ true })
        assertEquals(ProcessStopResult.STILL_ALIVE, stopSessionProcess(process, 100, 40))
        assertEquals(140, testScheduler.currentTime)
        assertEquals(1, process.kills)
        assertTrue(process.isAlive)
    }

    @Test fun cancellationPropagatesWithoutPretendingProcessStopped() = runTest {
        val process = FakeProcess({ true })
        val stopping = async { stopSessionProcess(process, 100, 40) }
        runCurrent(); stopping.cancelAndJoin()
        assertTrue(stopping.isCancelled)
        assertEquals(0, process.kills)
        assertTrue(process.isAlive)
    }

    @Test fun retryCanObserveLateExitAfterAnEarlierTimeout() = runTest {
        var alive = true
        val process = FakeProcess({ alive })
        assertEquals(ProcessStopResult.STILL_ALIVE, stopSessionProcess(process, 100, 40))
        alive = false
        assertEquals(ProcessStopResult.EXITED, stopSessionProcess(process, 100, 40))
        assertEquals(1, process.kills)
    }

    @Test fun failedKillOrObservationDoesNotBecomeSuccess() = runTest {
        assertEquals(ProcessStopResult.UNCONFIRMED,
            stopSessionProcess(FakeProcess({ true }, { throw SecurityException("private detail") }), 100, 40))
        assertEquals(ProcessStopResult.UNCONFIRMED,
            stopSessionProcess(FakeProcess({ throw IllegalStateException("unknown process") }), 100, 40))
    }

    @Test(timeout = 5000) fun realHostProcessIsReapedAfterForcedStop(): Unit = runBlocking {
        val process = ProcessBuilder("/bin/sleep", "30").start()
        try {
            assertEquals(ProcessStopResult.FORCED, stopSessionProcess(process, 25, 2000))
            assertFalse(process.isAlive)
            process.exitValue()
        } finally {
            process.destroyForcibly()
        }
    }

    @Test fun exitWatcherRunsWithoutWaitingForControlSocketEof() = runTest {
        val process = FakeProcess({ testScheduler.currentTime < 500 })
        var exit: Int? = null
        val watcher = launch { watchSessionProcess(process) { exit = it } }
        advanceTimeBy(499)
        assertNull(exit)
        advanceUntilIdle()
        assertEquals(0, exit)
        assertEquals(0, process.kills)
        assertTrue(watcher.isCompleted)
    }

    @Test fun exitWatcherKeepsUnknownObservationAndCanBeCancelled() = runTest {
        val process = FakeProcess({ throw IllegalStateException("unknown") })
        var notified = false
        val watcher = launch { watchSessionProcess(process) { notified = true } }
        advanceTimeBy(1000)
        watcher.cancelAndJoin()
        assertFalse(notified)
        assertEquals(0, process.kills)
    }

    @Test(timeout = 5000) fun watchesRealProcessWhileDescendantHoldsOutputOpen(): Unit = runBlocking {
        val process = ProcessBuilder("/bin/sh", "-c", "sleep 1 & exit 7").start()
        try {
            var exit: Int? = null
            withTimeout(2000) { watchSessionProcess(process) { exit = it } }
            assertEquals(7, exit)
        } finally {
            process.destroyForcibly()
            process.inputStream.close()
        }
    }
}
