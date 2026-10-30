package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionStateMachineTest {

    @Test fun `stale startup converges before the first new session starts`() {
        for (stale in listOf(SessionState.RUNNING, SessionState.STARTING, SessionState.STOPPING)) {
            val m = SessionStateMachine(stale)
            assertEquals(stale, m.recoverStartup(hasOwnedProcess = false))
            assertEquals(SessionState.STOPPED, m.state)
            assertTrue(m.onStartRequest())
            m.onSessionStarted()
            assertEquals(null, m.recoverStartup(hasOwnedProcess = false))
            assertEquals(SessionState.RUNNING, m.state)
        }
    }

    @Test fun `late recovery preserves a newly owned handshake and running session`() {
        for (running in listOf(false, true)) {
            val m = SessionStateMachine()
            assertTrue(m.onStartRequest())
            if (running) m.onSessionStarted()
            val expected = m.state
            assertEquals(null, m.recoverStartup(hasOwnedProcess = true))
            assertEquals(expected, m.state)
            assertEquals(null, m.recoverStartup(hasOwnedProcess = false))
            assertEquals(expected, m.state)
        }
    }

    @Test fun `inactive startup does not consume a later session as stale`() {
        for (initial in listOf(SessionState.STOPPED, SessionState.FAILED)) {
            val m = SessionStateMachine(initial)
            assertEquals(null, m.recoverStartup(hasOwnedProcess = false))
            assertEquals(initial, m.state)
            assertTrue(m.onStartRequest())
            m.onSessionStarted()
            assertEquals(null, m.recoverStartup(hasOwnedProcess = false))
            assertEquals(SessionState.RUNNING, m.state)
        }
    }

    @Test fun `failed session must not replace a process whose exit is unconfirmed`() {
        val m = SessionStateMachine(SessionState.FAILED)
        assertFalse(m.onStartRequest(previousProcessAlive = true))
        assertEquals(SessionState.FAILED, m.state)
        assertTrue(m.onStopRequest())
        assertEquals(SessionState.STOPPING, m.state)
        assertFalse(m.onStartRequest())
        m.onStopped()
        assertTrue(m.onStartRequest())
    }

    @Test
    fun `start from stopped reaches running`() {
        val m = SessionStateMachine()
        assertTrue(m.onStartRequest())
        assertEquals(SessionState.STARTING, m.state)
        m.onSessionStarted()
        assertEquals(SessionState.RUNNING, m.state)
    }

    @Test
    fun `start from failed recovers`() {
        val m = SessionStateMachine()
        m.onStartRequest()
        m.onFailure()
        assertEquals(SessionState.FAILED, m.state)
        assertTrue(m.onStartRequest())
        assertEquals(SessionState.STARTING, m.state)
    }

    @Test
    fun `duplicate start rejected while starting`() {
        val m = SessionStateMachine()
        m.onStartRequest()
        assertFalse(m.onStartRequest())
        assertEquals(SessionState.STARTING, m.state)
    }

    @Test
    fun `stop from running converges to stopped`() {
        val m = SessionStateMachine()
        m.onStartRequest()
        m.onSessionStarted()
        assertTrue(m.onStopRequest())
        assertEquals(SessionState.STOPPING, m.state)
        m.onStopped()
        assertEquals(SessionState.STOPPED, m.state)
    }

    @Test
    fun `stop while stopping rejected`() {
        val m = SessionStateMachine()
        m.onStartRequest()
        m.onSessionStarted()
        m.onStopRequest()
        assertFalse(m.onStopRequest())
    }

    @Test
    fun `stop when stopped is a no-op reject`() {
        val m = SessionStateMachine()
        assertFalse(m.onStopRequest())
        assertEquals(SessionState.STOPPED, m.state)
    }

    @Test
    fun `failure during starting then start again`() {
        val m = SessionStateMachine()
        m.onStartRequest()
        m.onFailure()
        assertEquals(SessionState.FAILED, m.state)
        assertTrue(m.onStartRequest())
    }
}
