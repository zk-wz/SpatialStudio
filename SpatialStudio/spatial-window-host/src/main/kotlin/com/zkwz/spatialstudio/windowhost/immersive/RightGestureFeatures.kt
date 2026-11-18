package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs

internal data class RightGestureCandidate(val started: Long, val at: Long, val direction: GestureDirection,
    val travel: Float, val features: FloatArray)

/** Causal production extractor; runtime never receives the trial label, cue or identity. */
internal class RightGestureFeatures {
    private data class Sample(val frame: GestureMotionFrame, val shape: FloatArray)
    private val history = ArrayDeque<Sample>()
    fun reset() = history.clear()
    fun accept(frame: GestureMotionFrame): List<RightGestureCandidate> {
        if (frame.point == null || frame.right == null || frame.manipulation) {
            reset()
            return emptyList()
        }
        history.lastOrNull()?.let {
            if (frame.sampleNs <= it.frame.sampleNs) return emptyList()
            if (frame.sampleNs - it.frame.sampleNs > ShellHandTracking.SAMPLE_TIMEOUT_NS) reset()
        }
        history.addLast(Sample(frame, fingerShape(frame)))
        while (history.size > 240 || frame.sampleNs - history.first().frame.sampleNs > 2_200_000_000L) history.removeFirst()
        var index = history.lastIndex
        var previous = -1
        var candidates: MutableList<RightGestureCandidate>? = null
        for (duration in WINDOWS) {
            while (index >= 0 && frame.sampleNs - history[index].frame.sampleNs < duration) index--
            if (index < 0) break
            if (index == previous) continue
            previous = index
            candidate(history, index)?.let {
                val result = candidates ?: ArrayList<RightGestureCandidate>().also { candidates = it }
                result.add(it)
            }
        }
        return candidates.orEmpty()
    }
    private fun candidate(all: List<Sample>, firstIndex: Int): RightGestureCandidate? {
        val first = all[firstIndex]; val last = all.last()
        val a = first.frame.point!!; val b = last.frame.point!!; val axis = first.frame.right!!
        val h = (b.x - a.x) * axis.x + (b.z - a.z) * axis.z
        val y = b.y - a.y; val depth = -(b.x - a.x) * axis.z + (b.z - a.z) * axis.x
        val vertical = abs(y) > abs(h); val primary = if (vertical) y else h; val secondary = if (vertical) h else y
        if (abs(primary) < .04f) return null
        val part = all.subList(firstIndex, all.size); val dt = (last.frame.sampleNs - first.frame.sampleNs) / 1e9f
        val sign = if (primary > 0f) 1f else -1f
        var path = 0f; var primaryPath = 0f
        for (i in 1 until part.size) {
            val p = part[i - 1].frame.point!!; val q = part[i].frame.point!!
            path += p.distance(q); primaryPath += abs(if (vertical) q.y - p.y else (q.x - p.x) * axis.x + (q.z - p.z) * axis.z)
        }
        val x = FloatArray(NAMES.size); var cursor = 0
        for (v in floatArrayOf(abs(primary), abs(secondary), abs(depth), dt, abs(primary) / dt,
            abs(secondary) / dt, abs(primary) / maxOf(path, .00001f), abs(primary) / (abs(secondary) + abs(depth) + .02f),
            sign, if (vertical) 1f else 0f, abs(primary) / maxOf(primaryPath, .00001f))) x[cursor++] = v
        fun value(s: Sample, kind: Int): Float = when(kind) {
            0 -> s.frame.tilt?.div(90f) ?: -1f
            1 -> s.frame.pinch?.strength ?: -1f
            2 -> s.frame.pinch?.separationRatio ?: -1f
            3 -> s.frame.pinch?.fingerExtension ?: -1f
            else -> s.shape[kind - 4]
        }
        for (kind in 0..7) {
            var low = Float.POSITIVE_INFINITY; var high = Float.NEGATIVE_INFINITY; var sum = 0.0; var count = 0
            for (s in part) { val v = value(s, kind); if (v < 0f) continue
                low = minOf(low,v); high = maxOf(high,v); sum += v; count++ }
            x[cursor++] = value(first,kind); x[cursor++] = value(last,kind)
            x[cursor++] = if (count == 0) -1f else low; x[cursor++] = if (count == 0) -1f else high
            x[cursor++] = if (count == 0) -1f else (sum/count).toFloat()
        }
        for (kind in 3..7) {
            var low = Float.POSITIVE_INFINITY; var lowAt: Long? = null
            for (s in all) { val v = value(s,kind); if (v >= 0f && v <= low) { low = v; lowAt = s.frame.sampleNs } }
            x[cursor++] = if (lowAt == null) -1f else low
            x[cursor++] = if (lowAt == null) -1f else value(last,kind) - low
            x[cursor++] = lowAt?.let { (last.frame.sampleNs - it)/1e9f } ?: -1f
        }
        val scale = maxOf(abs(primary),.04f)
        for (fraction in floatArrayOf(.25f,.5f,.75f)) {
            val at = first.frame.sampleNs + ((last.frame.sampleNs - first.frame.sampleNs) * fraction).toLong()
            val phase = part.lastOrNull { it.frame.sampleNs <= at } ?: first; val q = phase.frame.point!!
            val ph = (q.x - a.x) * axis.x + (q.z - a.z) * axis.z; val py = q.y - a.y
            x[cursor++] = (if (vertical) py else ph) * sign / scale
            x[cursor++] = (if (vertical) ph else py) / scale
            for (kind in 0..7) x[cursor++] = value(phase,kind)
        }
        var priorYLow = a.y; var priorYHigh = a.y; var priorHLow = 0f; var priorHHigh = 0f
        for (s in all.subList(0,firstIndex + 1)) { val p = s.frame.point!!; val ph = (p.x-a.x)*axis.x+(p.z-a.z)*axis.z
            priorYLow = minOf(priorYLow,p.y); priorYHigh = maxOf(priorYHigh,p.y)
            priorHLow = minOf(priorHLow,ph); priorHHigh = maxOf(priorHHigh,ph) }
        val recent = part.lastOrNull { last.frame.sampleNs - it.frame.sampleNs >= 50_000_000L } ?: first
        val recentP = recent.frame.point!!
        val recentPrimary = if (vertical) b.y-recentP.y else (b.x-recentP.x)*axis.x+(b.z-recentP.z)*axis.z
        x[cursor++] = recentPrimary * sign / ((last.frame.sampleNs-recent.frame.sampleNs)/1e9f)
        x[cursor++] = (priorYHigh-priorYLow)/scale; x[cursor++] = (priorHHigh-priorHLow)/scale
        x[cursor++] = abs(primary)/((if(vertical) priorHHigh-priorHLow else priorYHigh-priorYLow)+.04f)
        for (s in listOf(first,last)) {
            val view = s.frame.viewLocal
            x[cursor++] = view?.x ?: -100f; x[cursor++] = view?.y ?: -100f; x[cursor++] = view?.z ?: -100f
        }
        val origin = all.first().frame.point!!
        val priorH = (a.x-origin.x)*axis.x + (a.z-origin.z)*axis.z
        val priorY = a.y-origin.y
        val fullH = (b.x-origin.x)*axis.x + (b.z-origin.z)*axis.z
        val fullY = b.y-origin.y
        x[cursor++] = (if(vertical) priorY else priorH)*sign/scale
        x[cursor++] = (if(vertical) priorH else priorY)/scale
        x[cursor++] = (if(vertical) fullY else fullH)*sign/scale
        x[cursor++] = (if(vertical) fullH else fullY)/scale
        return RightGestureCandidate(first.frame.sampleNs,last.frame.sampleNs,
            if (vertical) { if (primary>0f) GestureDirection.UP else GestureDirection.DOWN }
            else { if (primary>0f) GestureDirection.RIGHT else GestureDirection.LEFT },abs(primary),x)
    }
    companion object {
        private val WINDOWS = longArrayOf(40, 60, 80, 120, 180, 260, 400, 600, 900, 1200)
            .also { for (i in it.indices) it[i] *= 1_000_000L }
        private val KINDS = listOf("tilt","pinch","separation","extension","index","middle","ring","little")
        val NAMES = listOf("travel","off_axis","depth","duration","speed","off_speed","straightness","dominance","sign","vertical","axis_straightness") +
            KINDS.flatMap { k -> listOf("first","last","min","max","mean").map { "${k}_$it" } } +
            listOf("extension","index","middle","ring","little").flatMap { k -> listOf("prior_min","opening_delta","minimum_age").map { "${k}_$it" } } +
            listOf("quarter","half","three_quarter").flatMap { phase -> listOf("progress","off_axis").map { "${phase}_$it" } + KINDS.map { "${phase}_$it" } } +
            listOf("end_speed","prior_y_range","prior_h_range","context_dominance","view_first_x","view_first_y","view_first_z","view_last_x","view_last_y","view_last_z","prior_signed_primary","prior_signed_secondary","context_signed_primary","context_signed_secondary")
        fun fingerShape(frame: GestureMotionFrame): FloatArray {
            frame.fingers?.let { return it.toArray() }
            val joints = frame.joints?.associateBy { it.index } ?: return FloatArray(4) { -1f }
            return GestureFingerExtensions.fromPoints { joints[it]?.position }.toArray()
        }
    }
}
