package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelWindowChromeTest {
    @Test fun managedChromeReusesStablePartGeometry() {
        val metrics = ModelWindowChrome.metrics(managed = true, persistent = false)
        assertEquals(ModelWindowChrome.WIDTH_DP, metrics.widthDp)
        assertEquals(164, metrics.part(ModelChromePart.LEFT).widthDp)
        assertEquals(224, metrics.part(ModelChromePart.TITLE).widthDp)
        assertEquals(88, metrics.part(ModelChromePart.RIGHT).widthDp)
        assertEquals(-156, metrics.part(ModelChromePart.LEFT).offsetDp)
        assertEquals(38, metrics.part(ModelChromePart.TITLE).offsetDp)
        assertEquals(194, metrics.part(ModelChromePart.RIGHT).offsetDp)
    }

    @Test fun persistentWorkbenchUsesOneFullWidthTitleBar() {
        val metrics = ModelWindowChrome.metrics(managed = false, persistent = true)
        assertEquals(ModelWindowChrome.WIDTH_DP, metrics.widthDp)
        assertEquals(0, metrics.part(ModelChromePart.LEFT).widthDp)
        assertEquals(ModelWindowChrome.WIDTH_DP, metrics.part(ModelChromePart.TITLE).widthDp)
        assertEquals(0, metrics.part(ModelChromePart.RIGHT).widthDp)
    }

    @Test fun freeWindowKeepsTheOriginalThreePartBar() {
        val metrics = ModelWindowChrome.metrics(managed = false, persistent = false)
        assertEquals(ModelWindowChrome.WIDTH_DP, metrics.widthDp)
        assertEquals(164, metrics.part(ModelChromePart.LEFT).widthDp)
        assertEquals(224, metrics.part(ModelChromePart.TITLE).widthDp)
        assertEquals(88, metrics.part(ModelChromePart.RIGHT).widthDp)
    }
}
