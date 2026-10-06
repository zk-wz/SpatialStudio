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
        val json = config.toJson(1712, 1152, 24)
        assertTrue(json.contains("\"initialWindowMaxWidth\":1712"))
        assertTrue(json.contains("\"initialWindowMaxHeight\":1152"))
        assertTrue(json.contains("\"initialWindowTransparentEdgePx\":24"))
    }
}
