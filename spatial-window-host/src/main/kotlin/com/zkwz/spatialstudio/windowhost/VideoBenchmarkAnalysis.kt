package com.zkwz.spatialstudio.windowhost

import kotlin.math.ceil

/** Pure timing reduction shared by the Debug background-video benchmark and JVM tests. */
internal data class VideoTimingSummary(
    val frames: Int,
    val actualFps: Double,
    val intervalP50Ms: Double,
    val intervalP95Ms: Double,
    val intervalP99Ms: Double,
    val deadlineMisses: Int,
    val deadlineMissRate: Double,
)

internal object VideoBenchmarkAnalyzer {
    fun summarize(
        deliveryTimesNs: List<Long>,
        activeDurationNs: Long,
        declaredFps: Double,
    ): VideoTimingSummary {
        val ordered = deliveryTimesNs.sorted()
        val intervalsMs = ordered.zipWithNext { first, second ->
            (second - first).coerceAtLeast(0L) / 1_000_000.0
        }.sorted()
        val actualFps = if (activeDurationNs > 0L) {
            ordered.size * 1_000_000_000.0 / activeDurationNs
        } else {
            0.0
        }
        val deadlineMs = if (declaredFps > 0.0) 1_000.0 / declaredFps else Double.POSITIVE_INFINITY
        val misses = intervalsMs.count { it > deadlineMs * 1.5 }
        return VideoTimingSummary(
            frames = ordered.size,
            actualFps = actualFps,
            intervalP50Ms = percentile(intervalsMs, 0.50),
            intervalP95Ms = percentile(intervalsMs, 0.95),
            intervalP99Ms = percentile(intervalsMs, 0.99),
            deadlineMisses = misses,
            deadlineMissRate = if (intervalsMs.isEmpty()) 0.0 else misses.toDouble() / intervalsMs.size,
        )
    }

    private fun percentile(values: List<Double>, percentile: Double): Double {
        if (values.isEmpty()) return 0.0
        val index = (ceil(values.size * percentile).toInt() - 1).coerceIn(values.indices)
        return values[index]
    }
}
