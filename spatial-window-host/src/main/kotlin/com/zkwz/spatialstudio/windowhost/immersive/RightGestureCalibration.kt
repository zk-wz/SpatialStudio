package com.zkwz.spatialstudio.windowhost

import org.json.JSONObject

/** Selects temporal parameters from the production model's scores. */
internal class RightGestureCalibration private constructor(
    val cacheVersion: String,
    private val eligible: List<Int>,
) {
    fun select(personal: Collection<IntArray>): Int {
        var best = 0
        var matched = personal.sumOf { it[best] }
        for (candidate in eligible) {
            val count = personal.sumOf { it[candidate] }
            if (count > matched) {
                best = candidate
                matched = count
            }
        }
        return best
    }

    companion object {
        private val defaults = RightGestureParameters()
        val candidates = listOf(defaults,
            defaults.copy(confidence = .95f), defaults.copy(confidence = .93f),
            defaults.copy(confirmationMs = 70), defaults.copy(confirmationMs = 50),
            defaults.copy(confidence = .96f), defaults.copy(confidence = .92f),
            defaults.copy(confidence = .95f, confirmationMs = 70),
            defaults.copy(confidence = .93f, confirmationMs = 50),
            defaults.copy(confidence = .95f, confirmationMs = 50),
            defaults.copy(confidence = .93f, confirmationMs = 70),
            defaults.copy(confirmationMs = 80), defaults.copy(confirmationMs = 40))
        const val MANIFEST = "/hand-gesture/right-fist-open-v2-reference.json"
        const val REFERENCE = "/hand-gesture/right-fist-open-v2-reference.json.gz"
        val uncalibrated = RightGestureCalibration("replay-v2", emptyList())

        fun bundled(weights: RightGestureWeights): RightGestureCalibration {
            val metadata = RightGestureCalibration::class.java.getResourceAsStream(MANIFEST)?.bufferedReader()
                ?.use { JSONObject(it.readText()) } ?: return uncalibrated
            if (metadata.getString("model") != weights.id) return uncalibrated
            val scores = metadata.getJSONArray("candidate_matches")
            val negatives = metadata.getJSONArray("negative_events")
            val referenceCount = metadata.getInt("sample_count")
            val eligible = candidates.indices.filter { scores.getInt(it) == referenceCount && negatives.getInt(it) == 0 }
            return RightGestureCalibration("replay-v2:${metadata.getString("id")}", eligible)
        }

        fun evaluate(case: GestureRecordedCase, weights: RightGestureWeights): IntArray {
            val scored = RightHandGestureRecognizer.prepare(case.frames, weights)
            return IntArray(candidates.size) { index ->
                val sequence = RightGestureSequence(candidates[index])
                if (case.matches { sequence.accept(scored[it]) }) 1 else 0
            }
        }
    }
}
