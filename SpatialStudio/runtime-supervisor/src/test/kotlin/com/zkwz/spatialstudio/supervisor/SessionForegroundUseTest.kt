package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.assertEquals
import org.junit.Test

class SessionForegroundUseTest {
    @Test fun confirmedExitReleasesOnceAndAllowsNewSession() {
        var starts = 0; var stops = 0
        val use = SessionForegroundUse({ starts++ }, { stops++ })
        use.acquire(); use.acquire()
        use.releaseIfExited(SessionProcessObservation.RUNNING)
        use.releaseIfExited(SessionProcessObservation.UNKNOWN)
        assertEquals(1, starts); assertEquals(0, stops)
        use.releaseIfExited(SessionProcessObservation.EXITED)
        use.releaseIfExited(SessionProcessObservation.NO_PROCESS)
        assertEquals(1, stops)
        use.acquire()
        assertEquals(2, starts)
    }

    @Test fun rejectedStartDoesNotOwnServiceAndCanRetry() {
        var allowed = false; var stops = 0; var starts = 0
        val use = SessionForegroundUse({ starts++; check(allowed) }, { stops++ })
        try { use.acquire() } catch (_: IllegalStateException) { }
        use.releaseIfExited(SessionProcessObservation.NO_PROCESS)
        assertEquals(0, stops)
        allowed = true; use.acquire()
        assertEquals(2, starts)
        use.releaseIfExited(SessionProcessObservation.NO_PROCESS)
        assertEquals(1, stops)
    }
}
