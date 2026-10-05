package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.*
import org.junit.Test

class GuestFontConfigurationTest {
    @Test fun interfaceScaleIsInheritedWithoutApplyingFontOrToolkitScaleTwice() {
        val config = GuestFontConfiguration()
        val large = config.environment(GuestFontSize.LARGE)
        val medium = config.environment(GuestFontSize.MEDIUM)
        assertEquals(mapOf("SPATIAL_UI_SCALE_PERCENT" to "150"), large)
        assertEquals(mapOf("SPATIAL_UI_SCALE_PERCENT" to "125"), medium)
        assertEquals(mapOf("SPATIAL_UI_SCALE_PERCENT" to "100"), config.environment(GuestFontSize.SMALL))
        assertFalse(large.containsKey("GDK_DPI_SCALE"))
        assertFalse(large.containsKey("XDG_CONFIG_DIRS"))
    }
}
