package com.zkwz.spatialstudio.content.onboarding

/** Each tick replaces the oldest baseline; until the window fills, use the start of this transfer. */
internal class DownloadRate(initialBytes: Long, startMs: Long) {
    private val counts = LongArray(INTERVALS) { initialBytes }
    private val times = LongArray(INTERVALS) { startMs }
    private var previous = initialBytes
    private var next = 0

    fun sample(bytes: Long, nowMs: Long): Long {
        // A source that cannot resume may restart from zero within the same volume.
        if (bytes < previous) {
            counts.fill(bytes)
            times.fill(nowMs)
            previous = bytes
            return PENDING
        }
        previous = bytes
        val received = bytes - counts[next]
        val elapsed = nowMs - times[next]
        counts[next] = bytes
        times[next] = nowMs
        next = (next + 1) % INTERVALS
        return when {
            received > 0 -> (received * 1000 / elapsed).coerceAtLeast(1L)
            elapsed >= INTERVALS * INTERVAL_MS -> 0L
            else -> PENDING
        }
    }

    companion object {
        const val PENDING = -1L
        const val INTERVAL_MS = 1000L
        private const val INTERVALS = 5
    }
}
