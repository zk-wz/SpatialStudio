package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.SessionCtlMessage
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MesaArchiveInstallerTest {
    private fun completed(code: Int? = 0, signal: Int? = null) =
        LaunchOutcome.Completed(SessionCtlMessage.Exit(6, "fixture", 1, code, signal))

    @Test fun historicalPayloadKeepsItsOwnIdentityUntilIncrementActivation() {
        val old = "v1\nmesa-26.2.2\ngpu-rev-18-mesa-26.2.2-offline-install\n"
        val initialRevision = "gpu-rev-19-mesa-26.3.0-incremental"
        val initial = "v1\nmesa-26.3.0\n$initialRevision\n"
        val previousRevision = "gpu-rev-20-mesa-26.3.2-incremental"
        val previous = "v1\nmesa-26.3.2\n$previousRevision\n"
        val current = "v1\nmesa-26.3.3\ngpu-rev-21-mesa-26.3.3-incremental\n"
        assertTrue(GuestProvisioner.MESA_BASELINE.matches(old))
        assertFalse(GuestProvisioner.MESA_CURRENT.matches(old))
        assertTrue(GuestProvisioner.mesaForPayload("26.3.0", initialRevision).matches(initial))
        assertFalse(GuestProvisioner.MESA_CURRENT.matches(initial))
        assertTrue(GuestProvisioner.mesaForPayload("26.3.2", previousRevision).matches(previous))
        assertFalse(GuestProvisioner.MESA_CURRENT.matches(previous))
        assertTrue(GuestProvisioner.MESA_CURRENT.matches(current))
        assertFalse(GuestProvisioner.MESA_BASELINE.matches(current))
        assertFalse(GuestProvisioner.MESA_CURRENT.matches(current.replace("26.3.3", "26.3.30")))
        assertThrows(IllegalStateException::class.java) { GuestProvisioner.mesaForPayload("26.3.3", previousRevision) }
        assertThrows(IllegalStateException::class.java) { GuestProvisioner.mesaForPayload("26.3.2", initialRevision) }
    }

    @Test fun successDeletesArchiveThenPublishesMarkerOnce() = runBlocking {
        val calls = mutableListOf<String>()
        val budgets = mutableListOf<Long>()
        val result = installMesaArchive({ argv, timeout ->
            calls += argv.first(); budgets += timeout; completed()
        }, { calls += "marker" })
        assertNull(result)
        assertEquals(listOf("/usr/bin/mkdir", "/usr/bin/tar", "/usr/bin/rm", "marker"), calls)
        assertEquals(listOf(30_000L, 600_000L, 30_000L), budgets)
    }

    @Test fun everyFailureOrUnknownOutcomeStopsAtItsStepAndDoesNotPublishMarker() = runBlocking {
        val failures = listOf(completed(1), completed(null, 9), completed(0, 9),
            LaunchOutcome.NotRunning, LaunchOutcome.TimedOut(LaunchId("timeout")),
            LaunchOutcome.SessionClosed(LaunchId("closed")),
            LaunchOutcome.Failed(ErrorCode.GUEST_CMD_LAUNCH_FAILED, "write failed"))
        for (step in MesaArchiveStep.entries) for (failure in failures) {
            var calls = 0; var markers = 0
            val result = installMesaArchive({ _, _ ->
                if (calls++ == step.ordinal) failure else completed()
            }, { markers++ })
            assertEquals(step, result)
            assertEquals(step.ordinal + 1, calls)
            assertEquals(0, markers)
        }
    }

    @Test fun commandExceptionOrCancellationDoesNotRunCleanupOrMarker() = runBlocking {
        for (cancel in listOf(false, true)) {
            var calls = 0; var markers = 0
            try {
                installMesaArchive({ _, _ ->
                    if (++calls == 2) {
                        if (cancel) throw CancellationException("cancelled")
                        else error("socket failed")
                    }
                    completed()
                }, { markers++ })
                fail("must propagate")
            } catch (e: IllegalStateException) {
                assertEquals(cancel, e is CancellationException)
            }
            assertEquals(2, calls); assertEquals(0, markers)
        }
    }

    @Test fun markerFailurePropagatesWithoutRepeatingCommands() = runBlocking {
        var calls = 0
        try {
            installMesaArchive({ _, _ -> calls++; completed() }, markReady = { error("marker unavailable") })
            fail("must propagate")
        } catch (_: IllegalStateException) { }
        assertEquals(3, calls)
    }
}
