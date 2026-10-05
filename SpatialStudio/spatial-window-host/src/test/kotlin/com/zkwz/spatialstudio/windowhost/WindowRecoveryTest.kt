package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class WindowRecoveryTest {
    private val id = WindowId("window")
    private fun registry(source: WindowContentSource = WindowContentSource.LINUX) = WindowContainerRegistry().apply {
        onOpenRequested(id, source, "linux", "tag", "main")
        updateAppId(id, "editor")
        updatePeerPid(id, 42)
        updateTitle(id, "Document")
        onContainerOpened(id)
    }

    @Test fun lostEndpointPreservesIdentityAndIgnoresOldCallbacks() {
        val r = registry()
        val next = r.beginRecovery(id, 0)!!
        assertEquals(1, next.generation)
        assertEquals(42, next.peerPid)
        assertEquals("Document", next.title)
        assertEquals("editor", next.appId)
        assertNotEquals("tag", next.tag)
        assertNull(r.beginRecovery(id, 0))
        assertNull(r.beginRecovery(id, 1)) // no retry while this attempt is pending
        r.onContainerOpened(id, 0)
        assertEquals(WindowState.OPENING, r.windows.value.getValue(id).state)
        assertFalse(r.onRecoveredSurface(id, 0))
        assertTrue(r.onRecoveredSurface(id, 1))
        assertFalse(r.onRecoveredSurface(id, 1))
        // A later deliberate user close is a new intent, not an automatic retry.
        assertEquals(2, r.beginRecovery(id, 1)!!.generation)
    }

    @Test fun guestOrForceCloseWinsAgainstPendingRecoveryAndLateSurface() {
        val r = registry()
        r.beginRecovery(id, 0)
        r.onCloseRequested(id)
        assertFalse(r.onRecoveredSurface(id, 1))
        assertNull(r.beginRecovery(id, 1))
        var closes = 0
        r.onClosed = { closes++ }
        r.onContainerClosed(id)
        r.onContainerClosed(id)
        assertEquals(1, closes)
        assertNull(r.beginRecovery(id, 1))
        r.onContainerOpened(id, 1)
        assertTrue(r.windows.value.isEmpty())
    }

    @Test fun hostMediaNeverUsesLinuxRecovery() {
        assertNull(registry(WindowContentSource.HOST_MEDIA).beginRecovery(id, 0))
    }

    @Test fun explicitRetryAdvancesGenerationWithoutDestroyingWaitingDocument() {
        val r = registry()
        r.beginRecovery(id, 0)
        assertNull(r.beginRecovery(id, 1))
        val retry = r.beginRecovery(id, 1, explicitRetry = true)!!
        assertEquals(2, retry.generation)
        assertEquals(42, retry.peerPid)
        assertFalse(r.onRecoveredSurface(id, 1))
        assertTrue(r.onRecoveredSurface(id, 2))
        r.onCloseRequested(id)
        assertNull(r.beginRecovery(id, 2, explicitRetry = true))
    }
}
