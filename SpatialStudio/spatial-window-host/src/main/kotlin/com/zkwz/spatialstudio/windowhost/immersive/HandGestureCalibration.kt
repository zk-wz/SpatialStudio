package com.zkwz.spatialstudio.windowhost

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

/** Explicit recordings only. Times are relative; a null direction denotes no intent. */
internal data class GestureMotionFrame(val observedNs: Long, val sampleNs: Long,
    val point: HandMotionPoint?, val right: HandMotionPoint?, val tilt: Float?, val pinch: HandPinchEvidence?,
    val viewLocal: HandMotionPoint? = null)
internal data class GestureTrainingCase(val id: String, val direction: GestureDirection?,
    val cueNs: Long, val endNs: Long, val frames: List<GestureMotionFrame>,
    val recordedModel: HandSwipeModel = HandSwipeModel(), val parameterRevision: Long = 0,
    val recordedModelId: String = HandSwipeModel.ID, val viewRequired: Boolean = true, val hand: GestureHand = GestureHand.RIGHT)
internal data class GestureCaseEvaluation(val source: GestureTrainingCase, val matched: Boolean, val errors: Int,
    val falseTriggers: Int = 0)
internal data class GestureCalibrationSeed(val model: HandSwipeModel, val evaluations: Map<String, GestureCaseEvaluation>)
internal data class GestureCalibrationScore(val matchedIds: Set<String>, val errors: Int,
    val matchedCounts: Map<GestureDirection, Int> = GestureDirection.entries.associateWith { 0 },
    val evaluations: Map<String, GestureCaseEvaluation> = emptyMap(),
    val viewFalseTriggers: Int = 0, val legacyFalseTriggers: Int = 0) {
    /** Only personal examples contribute to the public counters and persisted matches. */
    fun forCases(cases: List<GestureTrainingCase>): GestureCalibrationScore {
        val selected = cases.mapNotNull { evaluations[it.id] }
        return GestureCalibrationScore(selected.filter { it.matched }.map { it.source.id }.toSet(),
            selected.sumOf { it.errors }, GestureDirection.entries.associateWith { direction ->
                selected.count { it.matched && it.source.direction == direction } }, selected.associateBy { it.source.id })
    }
}
internal data class GestureCalibrationResult(val model: HandSwipeModel, val score: GestureCalibrationScore,
    val budgetReached: Boolean = false, val comparisons: Int = 0, val reusedCases: Int = 0)

/** Both calibration and live recognition call the same production state machine. */
internal object HandGestureCalibrator {
    const val VERSION = 11
    private const val SEARCH_BUDGET_NS = 1_500_000_000L

    suspend fun evaluate(model: HandSwipeModel, cases: List<GestureTrainingCase>): GestureCalibrationScore =
        evaluateBounded(model, cases, null)!!

    private suspend fun evaluateBounded(model: HandSwipeModel, cases: List<GestureTrainingCase>,
        incumbent: GestureCalibrationScore?, seed: GestureCalibrationSeed? = null,
        expired: () -> Boolean = { false }): GestureCalibrationScore? {
        val matched = mutableSetOf<String>()
        val counts = GestureDirection.entries.associateWith { 0 }.toMutableMap()
        val evaluations = linkedMapOf<String, GestureCaseEvaluation>()
        val prior = seed?.takeIf { it.model == model }?.evaluations
        var errors = 0; var viewFalseTriggers = 0; var legacyFalseTriggers = 0
        var remainingPositive = cases.count { it.direction != null }
        for (case in cases) {
            currentCoroutineContext().ensureActive()
            if (expired()) return null
            val cached = prior?.get(case.id)?.takeIf { it.source === case }
            val value = cached ?: evaluateCase(model, case, expired) ?: return null
            evaluations[case.id] = value
            errors += value.errors
            val direction = case.direction
            if (direction != null) {
                remainingPositive--
                if (value.matched) { matched.add(case.id); counts[direction] = counts.getValue(direction) + 1 }
            } else if (case.viewRequired) viewFalseTriggers += value.falseTriggers
            else legacyFalseTriggers += value.falseTriggers
            if (incumbent != null) {
                if (errors > incumbent.errors || errors == incumbent.errors &&
                    matched.size + remainingPositive < incumbent.matchedIds.size) return null
                // Positive quality (including per-direction coverage) is already fixed here.
                if (remainingPositive == 0 && errors == incumbent.errors && matched.size == incumbent.matchedIds.size &&
                    counts == incumbent.matchedCounts && (viewFalseTriggers > incumbent.viewFalseTriggers ||
                        viewFalseTriggers == incumbent.viewFalseTriggers && legacyFalseTriggers > incumbent.legacyFalseTriggers)) return null
            }
        }
        return GestureCalibrationScore(matched, errors, counts.toMap(), evaluations.toMap(), viewFalseTriggers, legacyFalseTriggers)
    }

    private suspend fun evaluateCase(model: HandSwipeModel, case: GestureTrainingCase,
        expired: () -> Boolean): GestureCaseEvaluation? {
        val recognizer = HandSwipeRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS, model, case.viewRequired, case.hand)
        var correct = 0; var count = 0; var outside = 0; var errors = 0
        for ((index, frame) in case.frames.withIndex()) {
            if (index % 16 == 0) {
                currentCoroutineContext().ensureActive()
                if (expired()) return null
            }
            val axis = frame.right
            if (axis == null || frame.point == null) { recognizer.reset(); continue }
            val direction = recognizer.accept(frame.point, frame.sampleNs, axis,
                palmTiltDegrees = frame.tilt, pinch = frame.pinch, viewLocal = frame.viewLocal) ?: continue
            if (case.direction == null) { count++; continue }
            if (frame.observedNs < case.cueNs || frame.observedNs > case.endNs) outside++ else {
                count++
                if (direction == case.direction) correct++ else errors++
            }
        }
        if (case.direction == null) return GestureCaseEvaluation(case, false, 0, count)
        errors += outside + (count - 1).coerceAtLeast(0)
        return GestureCaseEvaluation(case, count == 1 && correct == 1 && outside == 0, errors)
    }

    suspend fun fit(cases: List<GestureTrainingCase>, current: HandSwipeModel,
        seed: GestureCalibrationSeed? = null, nanoTime: () -> Long = System::nanoTime,
        baseline: HandSwipeModel = HandSwipeModel()): GestureCalibrationResult {
        currentCoroutineContext().ensureActive()
        val initial = evaluateBounded(current, cases, null, seed)!!
        val cache = mutableMapOf(current to initial)
        val rejected = mutableSetOf<HandSwipeModel>()
        var comparisons = 1
        val reused = cases.count { seed?.model == current && seed.evaluations[it.id]?.source === it }
        val started = nanoTime()
        fun expired() = nanoTime() - started >= SEARCH_BUDGET_NS
        fun drift(m: HandSwipeModel) = abs(m.travelM - baseline.travelM) * 20f +
            abs(m.directionRatio - baseline.directionRatio) + abs(m.straightness - baseline.straightness) * 4f +
            abs(m.uprightEnterDegrees - baseline.uprightEnterDegrees) / 20f +
            abs(m.uprightExitDegrees - baseline.uprightExitDegrees) / 20f +
            abs(m.shortSpeedMps - baseline.shortSpeedMps) + abs(m.shortTravelM - baseline.shortTravelM) * 20f +
            abs(m.pinchExitStrength - baseline.pinchExitStrength) * 2f +
            abs(m.verticalTravelM - baseline.verticalTravelM) * 20f + abs(m.verticalSpeedMps - baseline.verticalSpeedMps) +
            abs(m.shortUpTravelM - baseline.shortUpTravelM) * 20f + abs(m.shortUpSpeedMps - baseline.shortUpSpeedMps) +
            abs(m.downTravelM - baseline.downTravelM) * 20f + abs(m.downSpeedMps - baseline.downSpeedMps) +
            abs(m.verticalTiltDegrees - baseline.verticalTiltDegrees) / 20f +
            abs(m.downTiltDegrees - baseline.downTiltDegrees) / 20f + abs(m.verticalDirectionRatio - baseline.verticalDirectionRatio)
        val totals = GestureDirection.entries.associateWith { direction -> cases.count { it.direction == direction } }.filterValues { it > 0 }
        val hasHorizontal = totals.keys.any { !it.vertical }
        val hasVertical = totals.keys.any { it.vertical }
        fun recordedStartingPoint(m: HandSwipeModel) = current.copy(
            travelM = if (hasHorizontal) m.travelM else current.travelM,
            directionRatio = if (hasHorizontal) m.directionRatio else current.directionRatio,
            uprightEnterDegrees = if (hasHorizontal) m.uprightEnterDegrees else current.uprightEnterDegrees,
            uprightExitDegrees = if (hasHorizontal) m.uprightExitDegrees else current.uprightExitDegrees,
            straightness = m.straightness,
            shortTravelM = if (hasHorizontal) m.shortTravelM else current.shortTravelM,
            shortSpeedMps = if (hasHorizontal) m.shortSpeedMps else current.shortSpeedMps,
            pinchExitStrength = if (hasHorizontal) m.pinchExitStrength else current.pinchExitStrength,
            verticalTravelM = if (hasVertical) m.verticalTravelM else current.verticalTravelM,
            verticalSpeedMps = if (hasVertical) m.verticalSpeedMps else current.verticalSpeedMps,
            verticalTiltDegrees = if (hasVertical) m.verticalTiltDegrees else current.verticalTiltDegrees,
            verticalDirectionRatio = if (hasVertical) m.verticalDirectionRatio else current.verticalDirectionRatio,
            shortUpTravelM = if (GestureDirection.UP in totals) m.shortUpTravelM else current.shortUpTravelM,
            shortUpSpeedMps = if (GestureDirection.UP in totals) m.shortUpSpeedMps else current.shortUpSpeedMps,
            downTravelM = if (GestureDirection.DOWN in totals) m.downTravelM else current.downTravelM,
            downSpeedMps = if (GestureDirection.DOWN in totals) m.downSpeedMps else current.downSpeedMps,
            downTiltDegrees = if (GestureDirection.DOWN in totals) m.downTiltDegrees else current.downTiltDegrees)
        fun worst(s: GestureCalibrationScore): Float = totals.minOfOrNull { (direction, count) ->
            s.matchedCounts.getValue(direction).toFloat() / count } ?: 1f
        fun better(m: HandSwipeModel, s: GestureCalibrationScore, best: GestureCalibrationResult): Boolean = when {
            s.errors != best.score.errors -> s.errors < best.score.errors
            s.matchedIds.size != best.score.matchedIds.size -> s.matchedIds.size > best.score.matchedIds.size
            worst(s) != worst(best.score) -> worst(s) > worst(best.score)
            s.viewFalseTriggers != best.score.viewFalseTriggers -> s.viewFalseTriggers < best.score.viewFalseTriggers
            s.legacyFalseTriggers != best.score.legacyFalseTriggers -> s.legacyFalseTriggers < best.score.legacyFalseTriggers
            else -> drift(m) < drift(best.model)
        }
        var best = GestureCalibrationResult(current, initial)
        val limit = if (hasVertical) 256 else 192
        fun complete(score: GestureCalibrationScore) = score.matchedIds.size == totals.values.sum() &&
            score.errors == 0 && score.viewFalseTriggers == 0 && score.legacyFalseTriggers == 0
        fun finish() = best.copy(budgetReached = expired(), comparisons = comparisons, reusedCases = reused)
        val ordered = cases.asReversed().sortedWith(compareBy<GestureTrainingCase> { it.direction == null }
            .thenBy { it.id in best.score.matchedIds })
        if (baseline != current && !expired()) {
            comparisons++
            val value = evaluateBounded(baseline, ordered, best.score, expired = ::expired)
            if (value != null) {
                cache[baseline] = value
                if (better(baseline, value, best)) best = GestureCalibrationResult(baseline, value)
            } else if (!expired()) rejected.add(baseline)
        }
        // Recordings retain their actual parameter set. A few recent distinct sets are useful
        // starting points after a reset. Retain the existing learnable-field ownership and
        // leave fixed guards and absent-direction parameters alone, then fully verify.
        for (candidate in cases.asReversed().filter { it.direction != null }.map { recordedStartingPoint(it.recordedModel) }.distinct().take(4)) {
            if (complete(best.score) || expired() || comparisons >= limit) break
            if (candidate == baseline || candidate in cache || candidate in rejected) continue
            comparisons++
            val value = evaluateBounded(candidate, ordered, best.score, expired = ::expired)
            if (value != null) {
                cache[candidate] = value
                if (better(candidate, value, best)) best = GestureCalibrationResult(candidate, value)
            } else if (!expired()) rejected.add(candidate)
        }
        if (complete(best.score) || expired()) return finish()

        // Propose changes using only cases that currently fail, then verify the entire dataset.
        // These scores never reach the UI or replace a complete score.
        val focus = cases.filter { it.direction != null && it.id !in best.score.matchedIds }
        val focusCache = mutableMapOf<HandSwipeModel, GestureCalibrationScore>()
        var proposal = best.model
        var proposalScore = evaluateBounded(proposal, focus, null,
            GestureCalibrationSeed(proposal, best.score.evaluations))!!
        val missingDirections = focus.mapNotNull { it.direction }.toSet()
        val focusCoordinates = buildList<(HandSwipeModel) -> List<HandSwipeModel>> {
            if (missingDirections.any { it.vertical }) add { m -> listOf(1.25f, 1.5f, 1.75f, 2f).map { m.copy(verticalDirectionRatio = it) } }
            if (missingDirections.any { !it.vertical }) {
                // More oblique entry can overlap vertical setup. Try the faster short-stroke
                // threshold with it before broadening posture alone.
                add { m -> listOf(50f, 55f, 60f, 65f, 70f).filter { it >= m.uprightExitDegrees }.map {
                    m.copy(uprightEnterDegrees = it, shortSpeedMps = maxOf(1f, m.shortSpeedMps)) } }
                add { m -> listOf(50f, 55f, 60f, 65f, 70f).filter { it >= m.uprightExitDegrees }.map { m.copy(uprightEnterDegrees = it) } }
                // Try a shorter but faster stroke before lowering distance alone. This avoids
                // admitting slow lateral fragments of a vertical movement as quick swipes.
                add { m -> listOf(.08f, .10f, .12f, .14f).map {
                    m.copy(shortTravelM = it, shortSpeedMps = maxOf(1f, m.shortSpeedMps)) } }
                add { m -> listOf(.08f, .10f, .12f, .14f).map { m.copy(shortTravelM = it) } }
            }
            if (GestureDirection.DOWN in missingDirections) {
                add { m -> listOf(.06f, .08f, .10f, .12f).map { m.copy(downTravelM = it) } }
                add { m -> listOf(.6f, .75f, .9f, 1.1f).map { m.copy(downSpeedMps = it) } }
                add { m -> listOf(45f, 50f, 55f, 60f).map { m.copy(downTiltDegrees = it) } }
            }
            if (GestureDirection.UP in missingDirections) {
                add { m -> listOf(.08f, .10f, .12f).flatMap { travel -> listOf(.9f, 1.1f, 1.3f).map { m.copy(shortUpTravelM = travel, shortUpSpeedMps = it) } } }
            }
            if (missingDirections.any { !it.vertical }) {
                add { m -> listOf(.35f, .40f, .45f, .50f, .55f, .60f).flatMap { release ->
                    listOf(40f, 45f, m.uprightExitDegrees).distinct().map { m.copy(pinchExitStrength = release, uprightExitDegrees = it) } } }
                add { m -> listOf(40f, 45f, 50f).filter { it <= m.uprightEnterDegrees }.flatMap { exit ->
                    listOf(.65f, .7f, .75f, .8f).map { m.copy(uprightExitDegrees = exit, straightness = it) } } }
                add { m -> listOf(.10f, .12f, .14f, .16f, .18f, .20f, .24f).map { m.copy(travelM = it) } }
                add { m -> listOf(1.25f, 1.5f, 1.75f, 2f, 2.5f).map { m.copy(directionRatio = it) } }
            }
            add { m -> listOf(.65f, .7f, .75f, .8f, .85f).map { m.copy(straightness = it) } }
        }
        focusSearch@ for (coordinate in focusCoordinates) {
            for (candidate in coordinate(proposal).distinct().sortedBy(::drift)) {
                if (expired() || comparisons >= limit - 1) break@focusSearch
                val value = focusCache[candidate] ?: run {
                    comparisons++
                    evaluateBounded(candidate, focus, null, expired = ::expired)?.also { focusCache[candidate] = it }
                } ?: break@focusSearch
                if (value.errors < proposalScore.errors || value.errors == proposalScore.errors &&
                    value.matchedIds.size > proposalScore.matchedIds.size) {
                    proposal = candidate; proposalScore = value
                }
                if (proposalScore.errors == 0 && proposalScore.matchedIds.size == focus.size) break@focusSearch
            }
        }
        if (proposal != best.model) {
            // One complete verification is required even if the proposal phase used its time slice.
            comparisons++
            val value = evaluateBounded(proposal, ordered, best.score)
            if (value != null) {
                cache[proposal] = value
                if (better(proposal, value, best)) best = GestureCalibrationResult(proposal, value)
            } else rejected.add(proposal)
        }
        if (complete(best.score) || expired()) return finish()

        suspend fun consider(candidate: HandSwipeModel): Boolean {
            currentCoroutineContext().ensureActive()
            if (expired() || comparisons >= limit) return false
            if (candidate in rejected) return true
            val result = cache[candidate] ?: run {
                comparisons++
                evaluateBounded(candidate, ordered, best.score, expired = ::expired)?.also { cache[candidate] = it }
            }
            if (result == null) {
                if (expired()) return false
                rejected.add(candidate)
            } else if (better(candidate, result, best)) best = GestureCalibrationResult(candidate, result)
            return !complete(best.score)
        }
        // Negative evidence breaks ties after positive quality. Try stricter motion thresholds first,
        // fully replaying positives before the longer no-intent sessions; never optimize an all-off model.
        if (cases.any { it.direction == null }) {
            val conservative = listOf<(HandSwipeModel) -> List<HandSwipeModel>>(
                { m -> listOf(.9f, 1.1f).map { m.copy(downSpeedMps = it) } },
                { m -> listOf(.10f, .12f).map { m.copy(downTravelM = it) } },
                { m -> listOf(.8f, .85f).map { m.copy(straightness = it) } },
                { m -> listOf(1.75f, 2f).map { m.copy(verticalDirectionRatio = it) } },
                { m -> listOf(.18f, .20f).map { m.copy(travelM = it) } },
                { m -> listOf(.35f, .40f).map { m.copy(pinchExitStrength = it) } })
            for (coordinate in conservative) for (candidate in coordinate(best.model))
                if (!consider(candidate)) return finish()
        }
        // A shorter, slower vertical stroke can need both changes before either is useful.
        if (GestureDirection.UP in totals) {
            val seed = best.model
            for (travel in listOf(.08f, .10f, .12f)) for (speed in listOf(.9f, 1.1f, 1.3f))
                if (!consider(seed.copy(shortUpTravelM = travel, shortUpSpeedMps = speed))) return finish()
        }
        if (GestureDirection.DOWN in totals) {
            val seed = best.model
            for (travel in listOf(.06f, .08f, .10f)) for (speed in listOf(.6f, .75f, .9f))
                if (!consider(seed.copy(downTravelM = travel, downSpeedMps = speed))) return finish()
        }
        if (hasVertical) {
            val seed = best.model
            for (travel in listOf(.10f, .12f, .14f)) for (speed in listOf(1.1f, 1.3f, 1.5f))
                if (!consider(seed.copy(verticalTravelM = travel, verticalSpeedMps = speed))) return finish()
        }
        if (hasHorizontal) {
            // Either gate can hide the benefit of changing the other. Compare these coupled
            // tolerances together so a first recording needing both does not get stuck at zero.
            val seed = best.model
            for (release in listOf(.35f, .40f, .45f, .50f, .55f, .60f)) {
                for (exit in listOf(40f, 45f, seed.uprightExitDegrees).distinct()) {
                    if (!consider(seed.copy(pinchExitStrength = release, uprightExitDegrees = exit))) return finish()
                }
            }
            // Wrist-roll tolerance and path straightness can each look neutral on their own.
            // Compare the pair before coordinate descent so a cached per-hand fit can escape that plateau.
            val poseSeed = best.model
            for (exit in listOf(40f, 45f, 50f).filter { it <= poseSeed.uprightEnterDegrees }) {
                for (straightness in listOf(.65f, .7f, .75f, .8f)) {
                    if (!consider(poseSeed.copy(uprightExitDegrees = exit, straightness = straightness))) return finish()
                }
            }
        }
        val coordinates = buildList<(HandSwipeModel) -> List<HandSwipeModel>> {
            add { m -> listOf(.65f, .7f, .75f, .8f, .85f).map { m.copy(straightness = it) } }
            if (hasVertical) {
                add { m -> listOf(1.25f, 1.5f, 1.75f, 2f).map { m.copy(verticalDirectionRatio = it) } }
                add { m -> listOf(40f, 45f, 50f, 55f).map { m.copy(verticalTiltDegrees = it) } }
                add { m -> listOf(.10f, .12f, .14f, .16f).map { m.copy(verticalTravelM = it) } }
                add { m -> listOf(1.1f, 1.3f, 1.5f, 1.7f).map { m.copy(verticalSpeedMps = it) } }
            }
            if (GestureDirection.UP in totals) {
                add { m -> listOf(.08f, .10f, .12f, .14f).map { m.copy(shortUpTravelM = it) } }
                add { m -> listOf(.9f, 1.1f, 1.3f, 1.5f).map { m.copy(shortUpSpeedMps = it) } }
            }
            if (GestureDirection.DOWN in totals) {
                add { m -> listOf(.06f, .08f, .10f, .12f).map { m.copy(downTravelM = it) } }
                add { m -> listOf(.6f, .75f, .9f, 1.1f).map { m.copy(downSpeedMps = it) } }
                add { m -> listOf(45f, 50f, 55f, 60f).map { m.copy(downTiltDegrees = it) } }
            }
            if (hasHorizontal) addAll(listOf(
                // Recording starts with a pinch click. Its release tolerance must be learnable too.
                { m -> listOf(.35f, .40f, .45f, .50f, .55f, .60f).map { m.copy(pinchExitStrength = it) } },
                { m -> listOf(50f, 55f, 60f, 65f, 70f).filter { it >= m.uprightExitDegrees }.map { m.copy(uprightEnterDegrees = it) } },
                { m -> listOf(40f, 45f, 50f, 55f).filter { it <= m.uprightEnterDegrees }.map { m.copy(uprightExitDegrees = it) } },
                { m -> listOf(1.25f, 1.5f, 1.75f, 2f, 2.5f).map { m.copy(directionRatio = it) } },
                { m -> listOf(.10f, .12f, .14f, .16f, .18f, .20f, .24f).map { m.copy(travelM = it) } },
                { m -> listOf(.7f, .8f, .9f, 1f, 1.1f).map { m.copy(shortSpeedMps = it) } },
                { m -> listOf(.08f, .10f, .12f, .14f).map { m.copy(shortTravelM = it) } },
            ))
        }
        for (sweep in 0 until 2) {
            val start = best.model
            for (coordinate in coordinates) {
                // Each coordinate starts from the preceding coordinate's best result, so one
                // sweep can combine a released pinch, posture tolerance and motion tolerance.
                for (candidate in coordinate(best.model).distinct()) {
                    if (!consider(candidate)) return finish()
                }
            }
            if (start == best.model) break
        }
        if (!hasHorizontal || complete(best.score)) return finish()
        // Direction dominance, wrist roll and path curvature can require a joint change.
        // Explore a small ordered neighbourhood only when coordinate descent remains incomplete.
        val jointSeed = best.model
        val joint = buildList {
            for (enter in listOf(55f, 60f, 65f)) for (exit in listOf(40f, 45f))
                for (straight in listOf(.65f, .7f, .75f)) for (ratio in listOf(1.25f, 1.5f, 1.75f))
                    add(jointSeed.copy(uprightEnterDegrees = enter, uprightExitDegrees = exit,
                        straightness = straight, directionRatio = ratio))
        }.sortedBy(::drift)
        for (candidate in joint) {
            if (!consider(candidate)) return finish()
            if (complete(best.score)) return finish()
        }
        return finish()
    }
}
