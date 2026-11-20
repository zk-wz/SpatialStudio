package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelWindowChromeTest {
    @Test fun businessWindowsShareSymmetricPartGeometry() {
        assertEquals(ModelWindowChrome.WIDTH_DP, ModelChromePart.entries.sumOf { it.widthDp })
        assertEquals(88, ModelChromePart.LEFT.widthDp)
        assertEquals(224, ModelChromePart.TITLE.widthDp)
        assertEquals(88, ModelChromePart.RIGHT.widthDp)
        assertEquals(-156, ModelChromePart.LEFT.offsetDp)
        assertEquals(0, ModelChromePart.TITLE.offsetDp)
        assertEquals(156, ModelChromePart.RIGHT.offsetDp)
    }
}
