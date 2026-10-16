package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class WindowContentReadyTest {
    private val id = WindowId("loading")
    private fun registry() = WindowContainerRegistry().apply {
        onOpenRequested(id, WindowContentSource.LINUX, "linux", "tag", "main", presentationRevision = 2)
        onContainerOpened(id)
    }

    @Test fun openingAndSurfaceRecoveryDoNotProveContent() {
        val r = registry()
        assertFalse(r.windows.value.getValue(id).contentReady)
        r.setContentReady(id, 0, 2, true)
        assertTrue(r.windows.value.getValue(id).contentReady)
        val recovered = r.beginRecovery(id, 0)!!
        assertFalse(recovered.contentReady)
        r.onRecoveredSurface(id, recovered.generation)
        r.setContentReady(id, 0, 2, true) // retired Surface submission
        assertFalse(r.windows.value.getValue(id).contentReady)
        r.setContentReady(id, 1, 2, true)
        assertTrue(r.windows.value.getValue(id).contentReady)
    }

    @Test fun wrongRevisionClosingAndRetiredWindowIgnoreLateFrames() {
        val r = registry()
        r.setContentReady(id, 0, 1, true)
        assertFalse(r.windows.value.getValue(id).contentReady)
        r.onCloseRequested(id)
        r.setContentReady(id, 0, 2, true)
        assertFalse(r.windows.value.getValue(id).contentReady)
        r.onContainerClosed(id)
        r.setContentReady(id, 0, 2, true)
        assertTrue(r.windows.value.isEmpty())
    }

    @Test fun lostSurfaceWaitsForAnotherSubmissionWithSameWindowIdentity() {
        val r = registry()
        r.setContentReady(id, 0, 2, true)
        r.setContentReady(id, 0, 2, false)
        assertFalse(r.windows.value.getValue(id).contentReady)
        r.setContentReady(id, 0, 2, true)
        assertEquals(id, r.windows.value.getValue(id).windowId)
        assertTrue(r.windows.value.getValue(id).contentReady)
    }
}
