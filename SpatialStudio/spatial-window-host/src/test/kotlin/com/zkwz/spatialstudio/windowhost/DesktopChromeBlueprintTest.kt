package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The Stage mounts chrome parts from this single rectangle blueprint. The Organize leaf must live
 * on the widened LEFT part while the drag TITLE keeps its readable width and physical dp ratio.
 */
class DesktopChromeBlueprintTest {
    private val eps = 1e-4f

    @Test fun partsTileTheWholeRectangleWithoutOverlap() {
        val parts = ModelChromePart.entries
        assertEquals(ModelWindowChrome.WIDTH_DP, parts.sumOf { it.widthDp })
        val ordered = parts.sortedBy { it.offsetDp }
        var left = -ModelWindowChrome.WIDTH_DP / 2
        for (part in ordered) {
            val partLeft = part.offsetDp - part.widthDp / 2f
            assertEquals("parts must be adjacent", left.toFloat(), partLeft, eps)
            assertEquals("part center must match its offset",
                partLeft + part.widthDp / 2f, part.offsetDp.toFloat(), eps)
            left += part.widthDp
        }
        assertEquals(ModelWindowChrome.WIDTH_DP / 2, left)
    }

    @Test fun titleKeepsItsPhysicalReadableWidth() {
        val title = ModelChromePart.TITLE
        assertEquals(224, title.widthDp)
        val oldPhysicalTitle = .46f * 224 / 400
        assertEquals(oldPhysicalTitle, ModelWindowChrome.TITLE_WIDTH_M, eps)
        assertEquals(oldPhysicalTitle.toDouble(),
            (ModelWindowChrome.WIDTH_M * title.widthDp / ModelWindowChrome.WIDTH_DP).toDouble(), 1e-5)
    }

    @Test fun leftExpandsForAVisibleOrganizeLeafWithoutShrinkingExistingButtons() {
        assertEquals(164, ModelChromePart.LEFT.widthDp)
        assertEquals(88, ModelChromePart.RIGHT.widthDp)
        // 8dp start padding + back 36 + 4 + minimize 36 + 4 + organize 70 = 158, leaving slack.
        assertTrue(ModelChromePart.LEFT.widthDp >= 158)
    }

    @Test fun physicalDpRatioAndHeightStayUnchanged() {
        val oldRatio = .46f / 400
        val newRatio = ModelWindowChrome.WIDTH_M / ModelWindowChrome.WIDTH_DP
        assertEquals(oldRatio.toDouble(), newRatio.toDouble(), 1e-7)
        val oldHeight = .46f * 48 / 400
        assertEquals(oldHeight.toDouble(), ModelWindowChrome.HEIGHT_M.toDouble(), 1e-6)
        assertEquals((ModelWindowChrome.WIDTH_DP.toFloat() / ModelWindowChrome.HEIGHT_DP).toDouble(),
            (ModelWindowChrome.WIDTH_M / ModelWindowChrome.HEIGHT_M).toDouble(), 1e-4)
    }

    @Test fun everyPartCenterStaysInsideTheRectangle() {
        val half = ModelWindowChrome.WIDTH_DP / 2
        for (part in ModelChromePart.entries) {
            assertTrue("${part} center left", part.offsetDp - part.widthDp / 2 >= -half)
            assertTrue("${part} center right", part.offsetDp + part.widthDp / 2 <= half)
        }
    }
}
