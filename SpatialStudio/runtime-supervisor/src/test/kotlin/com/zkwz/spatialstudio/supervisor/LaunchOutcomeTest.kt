package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.SessionCtlMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LaunchOutcomeTest {
    @Test fun keepsIdentityAndTerminalState() = runBlocking {
        val outcomes = listOf(
            LaunchOutcome.TimedOut(LaunchId("launch-pending")),
            LaunchOutcome.SessionClosed(LaunchId("launch-closed")),
            LaunchOutcome.Completed(SessionCtlMessage.Exit(6, "launch-done", 12, 0, null)),
            LaunchOutcome.Completed(SessionCtlMessage.Exit(6, "launch-failed", 13, 127, null)),
            LaunchOutcome.NotRunning,
        )
        for (outcome in outcomes) assertSame(outcome, preserveLaunchOutcome { outcome })
    }
    @Test fun unexpectedFailureDoesNotExposeExceptionBody() = runBlocking {
        val result = preserveLaunchOutcome { error("private contents") }
        assertTrue(result is LaunchOutcome.Failed)
        assertFalse((result as LaunchOutcome.Failed).detail.contains("private"))
    }
    @Test fun cancellationIsNotLaunchFailure() = runBlocking {
        val cancellation = CancellationException("caller cancelled")
        try {
            preserveLaunchOutcome { throw cancellation }
            fail("cancellation swallowed")
        } catch (actual: CancellationException) { assertSame(cancellation, actual) }
    }
}
