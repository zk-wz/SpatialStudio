package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelHitMaskTest {
    @Test fun returningToTheSameLocalSizeReusesOnlyThisOwnersUncutBox() {
        val retired=mutableListOf<Any>()
        val boxes=ModelHitBoxes<Any> {retired.add(it)}
        val other=ModelHitBoxes<Any> {retired.add(it)}
        val first=boxes.get(1f,2f) {Any()}
        val second=boxes.get(2f,1f) {Any()}
        val independent=other.get(1f,2f) {Any()}
        assertFalse(independent===first)
        assertTrue(boxes.get(1f,2f) {Any()}===first)
        assertTrue(retired.isEmpty())
        val resized=boxes.get(1f,2.001f) {Any()}
        assertEquals(listOf(second),retired)
        assertFalse(boxes.owns(second))
        boxes.close()
        assertEquals(3,retired.size)
        assertEquals(setOf(first,second,resized),retired.toSet())
        assertTrue(other.owns(independent))
        other.close()
        assertEquals(independent,retired.last())
    }

    @Test fun motionPausesWindowFamiliesButNotTheNavigationWindowOrAreaControls() {
        assertTrue(isWindowMotionFamily(WindowId("application")))
        assertFalse(isWindowMotionFamily(ShellNavigationBar.Window))
        assertFalse(isWindowMotionFamily(ShellRegionId(1)))
    }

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
