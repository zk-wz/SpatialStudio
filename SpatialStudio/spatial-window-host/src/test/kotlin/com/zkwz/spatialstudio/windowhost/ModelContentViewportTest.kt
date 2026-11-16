package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class ModelContentViewportTest {
    @Test fun nonzeroContentOriginDoesNotShrinkTheCommittedBody() {
        val viewport=modelContentViewport(26,23,1253,940)
        assertEquals(26,viewport.left)
        assertEquals(23,viewport.top)
        assertEquals(1279,viewport.right)
        assertEquals(963,viewport.bottom)
        assertEquals(1253,viewport.width)
        assertEquals(940,viewport.height)
    }

    @Test fun bodySizeStaysIndependentOfItsPositionInTheSurface() {
        for(left in listOf(0,5,26))for(top in listOf(0,23,32)) {
            val viewport=modelContentViewport(left,top,1588,976)
            assertEquals(1588,viewport.width)
            assertEquals(976,viewport.height)
        }
    }
}
