package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class VideoBenchmarkAnalysisTest {
    @Test
    fun emptyDeliveryHasZeroTiming() {
        val summary = VideoBenchmarkAnalyzer.summarize(emptyList(), 10_000_000_000L, 60.0)

        assertEquals(0, summary.frames)
        assertEquals(0.0, summary.actualFps, 0.0)
        assertEquals(0.0, summary.intervalP50Ms, 0.0)
        assertEquals(0.0, summary.intervalP95Ms, 0.0)
        assertEquals(0.0, summary.intervalP99Ms, 0.0)
        assertEquals(0, summary.deadlineMisses)
        assertEquals(0.0, summary.deadlineMissRate, 0.0)
    }

    @Test
    fun steadySixtyFpsHasNoDeadlineMisses() {
        val intervalNs = 16_666_667L
        val times = List(600) { it * intervalNs }

        val summary = VideoBenchmarkAnalyzer.summarize(times, 10_000_000_000L, 60.0)

        assertEquals(600, summary.frames)
        assertEquals(60.0, summary.actualFps, 0.001)
        assertEquals(16.666_667, summary.intervalP95Ms, 0.001)
        assertEquals(0, summary.deadlineMisses)
        assertEquals(0.0, summary.deadlineMissRate, 0.0)
    }

    @Test
    fun longGapIsCountedAsDeadlineMiss() {
        val times = listOf(0L, 16_666_667L, 33_333_334L, 80_000_000L, 96_666_667L)

        val summary = VideoBenchmarkAnalyzer.summarize(times, 100_000_000L, 60.0)

        assertEquals(5, summary.frames)
        assertEquals(1, summary.deadlineMisses)
        assertEquals(0.25, summary.deadlineMissRate, 0.000_001)
        assertEquals(46.666_666, summary.intervalP99Ms, 0.001)
    }
}
