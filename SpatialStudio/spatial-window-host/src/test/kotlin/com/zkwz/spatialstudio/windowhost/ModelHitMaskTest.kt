package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelHitMaskTest {
    @Test fun noFadeKeepsTheWholeWindowOpaque() {
        assertEquals(ModelHitMask.FULL, ModelHitMask.from(null))
        assertTrue(ModelHitMask.FULL.full)
        assertFalse(ModelHitMask.FULL.empty)
    }

    @Test fun verticalAndHorizontalFadesExposeOnlyTheOpaqueBand() {
        assertEquals(ModelHitMask(0f, 0f, 1f, .5f),
            ModelHitMask.from(ModelEdgeFade(vertical = ModelVerticalEdge.TOP, fraction = .5f)))
        assertEquals(ModelHitMask(0f, .5f, 1f, 1f),
            ModelHitMask.from(ModelEdgeFade(vertical = ModelVerticalEdge.BOTTOM, fraction = .5f)))
        assertEquals(ModelHitMask(.5f, 0f, 1f, 1f),
            ModelHitMask.from(ModelEdgeFade(horizontal = ModelHorizontalEdge.LEFT, fraction = .5f)))
        assertEquals(ModelHitMask(0f, 0f, .5f, 1f),
            ModelHitMask.from(ModelEdgeFade(horizontal = ModelHorizontalEdge.RIGHT, fraction = .5f)))
    }

    @Test fun aFullyFadedWindowHasNoOpaqueArea() {
        val empty = ModelHitMask.from(ModelEdgeFade(vertical = ModelVerticalEdge.TOP, fraction = 1f))
        assertTrue(empty.empty)
    }
}
