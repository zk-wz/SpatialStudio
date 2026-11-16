package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelWindowChromeTest {
    @Test fun businessWindowsShareSymmetricPartGeometry() {
        val metrics = ModelWindowChrome.metrics(persistent = false)
        assertEquals(ModelWindowChrome.WIDTH_DP, metrics.widthDp)
        assertEquals(88, metrics.part(ModelChromePart.LEFT).widthDp)
        assertEquals(224, metrics.part(ModelChromePart.TITLE).widthDp)
        assertEquals(88, metrics.part(ModelChromePart.RIGHT).widthDp)
        assertEquals(-156, metrics.part(ModelChromePart.LEFT).offsetDp)
        assertEquals(0, metrics.part(ModelChromePart.TITLE).offsetDp)
        assertEquals(156, metrics.part(ModelChromePart.RIGHT).offsetDp)
    }

    @Test fun persistentWorkbenchUsesOneFullWidthTitleBar() {
        val metrics = ModelWindowChrome.metrics(persistent = true)
        assertEquals(476, metrics.widthDp)
        assertEquals(0, metrics.part(ModelChromePart.LEFT).widthDp)
        assertEquals(476, metrics.part(ModelChromePart.TITLE).widthDp)
        assertEquals(0, metrics.part(ModelChromePart.RIGHT).widthDp)
    }

    @Test fun businessTitleAndActionsHaveDisjointFootprints() {
        val metrics = ModelWindowChrome.metrics(persistent = false)
        assertEquals(ModelWindowChrome.WIDTH_DP, metrics.widthDp)
        assertEquals(88, metrics.part(ModelChromePart.LEFT).widthDp)
        assertEquals(224, metrics.part(ModelChromePart.TITLE).widthDp)
        assertEquals(88, metrics.part(ModelChromePart.RIGHT).widthDp)
    }
}
