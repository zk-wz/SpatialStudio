package com.zkwz.spatialstudio.storage

import org.junit.Assert.*
import org.junit.Test

class FileAccessControllerTest {
    @Test fun openingSettingsDoesNotGrantAccessAndRefreshObservesGrantAndRevocation() {
        var granted = false
        var requests = 0
        val controller = FileAccessController({ granted }, { requests++; true })
        controller.requestAccess()
        assertEquals(1, requests)
        assertFalse(controller.snapshot.value.granted)
        granted = true
        controller.refresh()
        assertTrue(controller.snapshot.value.granted)
        granted = false
        controller.refresh()
        assertFalse(controller.snapshot.value.granted)
    }

    @Test fun missingSettingsAndUnknownPermissionAreVisibleAndRecoverable() {
        var broken = true
        val controller = FileAccessController({ if (broken) error("unavailable") else true }, { false })
        controller.refresh()
        assertFalse(controller.snapshot.value.granted)
        assertNotNull(controller.snapshot.value.message)
        controller.requestAccess()
        assertNotNull(controller.snapshot.value.message)
        broken = false
        controller.refresh()
        assertTrue(controller.snapshot.value.granted)
        assertNull(controller.snapshot.value.message)
    }
}
