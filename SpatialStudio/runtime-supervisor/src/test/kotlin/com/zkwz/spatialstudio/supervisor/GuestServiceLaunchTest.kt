package com.zkwz.spatialstudio.supervisor

import com.zkwz.spatialstudio.runtime.api.LaunchId
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GuestServiceLaunchTest {
    @Test fun `registration completes without waiting for service exit`() = runBlocking {
        val started = CompletableDeferred<Boolean>()
        val exit = CompletableDeferred<LaunchOutcome>()
        val id = LaunchId("service")
        val launch = GuestServiceLaunch(id, started, exit)
        started.complete(true)
        assertTrue(launch.awaitStarted(1000))
        assertFalse(launch.ended)
        exit.complete(LaunchOutcome.SessionClosed(id))
        assertTrue(launch.ended)
    }

    @Test fun `timeout leaves request owned and late acknowledgement usable`() = runBlocking {
        val started = CompletableDeferred<Boolean>()
        val exit = CompletableDeferred<LaunchOutcome>()
        val id = LaunchId("pending-service")
        val launch = GuestServiceLaunch(id, started, exit)
        assertFalse(launch.awaitStarted(1))
        assertFalse(launch.ended)
        started.complete(true)
        assertTrue(launch.awaitStarted(1000))
    }

    @Test fun `terminal before registration is not a successful service start`() = runBlocking {
        val started = CompletableDeferred(false)
        val exit = CompletableDeferred<LaunchOutcome>(LaunchOutcome.SessionClosed(LaunchId("closed-service")))
        val launch = GuestServiceLaunch(LaunchId("closed-service"), started, exit)
        assertFalse(launch.awaitStarted(1000))
        assertTrue(launch.ended)
    }
}
