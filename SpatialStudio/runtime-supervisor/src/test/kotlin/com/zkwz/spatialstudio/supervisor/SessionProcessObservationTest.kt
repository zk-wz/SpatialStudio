package com.zkwz.spatialstudio.supervisor

import kotlinx.coroutines.CancellationException
import org.junit.Assert.*
import org.junit.Test

class SessionProcessObservationTest {
    private class Probe(private val alive: () -> Boolean) : Process() {
        override fun isAlive() = alive()
        override fun destroy(): Unit = error("must not kill")
        override fun waitFor(): Int = error("must not wait")
        override fun exitValue(): Int = error("must not infer exit status")
        override fun getOutputStream(): java.io.OutputStream = error("must not write")
        override fun getInputStream(): java.io.InputStream = error("must not read")
        override fun getErrorStream(): java.io.InputStream = error("must not read")
    }

    @Test fun noProcessAndObservedExitRemainDistinct() {
        assertEquals(SessionProcessObservation.NO_PROCESS, observeSessionProcess(null))
        assertEquals(SessionProcessObservation.EXITED, observeSessionProcess(Probe { false }))
    }

    @Test fun liveProcessIsOnlyObserved() {
        assertEquals(SessionProcessObservation.RUNNING, observeSessionProcess(Probe { true }))
    }

    @Test fun failedObservationDoesNotBecomeExit() {
        assertEquals(SessionProcessObservation.UNKNOWN,
            observeSessionProcess(Probe { throw SecurityException("private detail") }))
    }

    @Test fun cancellationPropagates() {
        try { observeSessionProcess(Probe { throw CancellationException("cancel") }); fail() }
        catch (_: CancellationException) { }
    }
}
