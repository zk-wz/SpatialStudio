package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaFrameAnalysisTest {
    @Test
    fun blackFrameFailsContentGate() {
        val pixels = IntArray(96 * 54) { 0xff000000.toInt() }
        val stats = MediaFrameAnalyzer.statistics(pixels, 96, 54)

        assertFalse(stats.contentPass)
        assertEquals(1, stats.quantizedColors)
        assertEquals(1, stats.uniqueRows)
        assertEquals(1, stats.uniqueColumns)
    }

    @Test
    fun twoDimensionalGradientPassesAndMatchesItself() {
        val pixels = gradient(96, 54, phase = 0)
        val stats = MediaFrameAnalyzer.statistics(pixels, 96, 54)
        val similarity = MediaFrameAnalyzer.similarity(pixels, pixels.copyOf())

        assertTrue(stats.contentPass)
        assertTrue(similarity.referencePass)
        assertEquals(1.0, similarity.lumaCorrelation, 0.000_001)
        assertEquals(0.0, similarity.rgbMeanAbsoluteError, 0.0)
    }

    @Test
    fun verticalStripesFailRowVariationAndDynamicHashChanges() {
        val stripes = IntArray(96 * 54) { index ->
            val x = index % 96
            0xff000000.toInt() or ((x * 255 / 95) shl 16) or ((255 - x * 255 / 95) shl 8)
        }
        val stripeStats = MediaFrameAnalyzer.statistics(stripes, 96, 54)
        val first = MediaFrameAnalyzer.statistics(gradient(96, 54, phase = 0), 96, 54)
        val second = MediaFrameAnalyzer.statistics(gradient(96, 54, phase = 17), 96, 54)

        assertFalse(stripeStats.contentPass)
        assertEquals(1, stripeStats.uniqueRows)
        assertEquals(0.0, stripeStats.verticalDelta, 0.0)
        assertNotEquals(first.hash, second.hash)
    }

    private fun gradient(width: Int, height: Int, phase: Int): IntArray =
        IntArray(width * height) { index ->
            val x = index % width
            val y = index / width
            val red = (x * 3 + y * 5 + phase) and 0xff
            val green = (x * 7 + y * 11 + phase * 2) and 0xff
            val blue = (x * 13 + y * 17 + phase * 3) and 0xff
            0xff000000.toInt() or (red shl 16) or (green shl 8) or blue
        }
}
