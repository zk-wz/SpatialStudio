package com.zkwz.spatialstudio.compositor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CompositorStartConfigTest {
    @Test
    fun visiblePaceMsDefaultsToFocusedInterval() {
        val config = CompositorStartConfig(
            socketDir = "/x",
            xkbConfigRoot = null,
            readbackEnabled = false,
        )
        assertEquals(16L, config.visiblePaceMs)
        assertTrue(config.toJson().contains("\"visiblePaceMs\":16"))
    }
}
