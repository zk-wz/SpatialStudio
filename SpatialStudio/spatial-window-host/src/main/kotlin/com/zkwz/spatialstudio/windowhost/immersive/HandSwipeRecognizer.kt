package com.zkwz.spatialstudio.windowhost

import kotlin.math.abs
import kotlin.math.sqrt

internal enum class GestureHand { RIGHT, LEFT }
internal enum class GestureDirection {
    LEFT, RIGHT, UP, DOWN;
    val vertical get() = this == UP || this == DOWN
}
internal enum class HandGesture(val hand: GestureHand, val direction: GestureDirection) {
    RIGHT_LEFT(GestureHand.RIGHT, GestureDirection.LEFT),
    RIGHT_RIGHT(GestureHand.RIGHT, GestureDirection.RIGHT),
    RIGHT_UP(GestureHand.RIGHT, GestureDirection.UP),
    RIGHT_DOWN(GestureHand.RIGHT, GestureDirection.DOWN),
    LEFT_LEFT(GestureHand.LEFT, GestureDirection.LEFT),
    LEFT_RIGHT(GestureHand.LEFT, GestureDirection.RIGHT),
    LEFT_UP(GestureHand.LEFT, GestureDirection.UP),
    LEFT_DOWN(GestureHand.LEFT, GestureDirection.DOWN),
}

/** Meter coordinates in the tracking space; no Entity, UI state, input dispatch or pose logging. */
internal data class HandMotionPoint(val x: Float, val y: Float, val z: Float) {
    fun distance(other: HandMotionPoint): Float {
        val dx = x - other.x; val dy = y - other.y; val dz = z - other.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}

/** Versioned per-hand rule parameters; the recognizer never receives the trial's intended direction. */
internal data class HandSwipeModel(val travelM: Float = .16f, val directionRatio: Float = 1.75f,
    val uprightEnterDegrees: Float = 60f, val uprightExitDegrees: Float = 45f, val straightness: Float = .75f,
    val shortTravelM: Float = .10f, val shortSpeedMps: Float = .9f, val shortDirectionRatio: Float = 2.5f,
    val pinchEnterStrength: Float = .7f, val pinchExitStrength: Float = .35f,
    val pinchCloseRatio: Float = .30f, val pinchOpenRatio: Float = .55f,
    val verticalTravelM: Float = .12f, val verticalSpeedMps: Float = 1.3f,
    val verticalTiltDegrees: Float = 45f, val verticalDirectionRatio: Float = 1.5f,
    val verticalReleaseStrength: Float = .6f,
    val downTravelM: Float = .08f, val downSpeedMps: Float = .75f, val downTiltDegrees: Float = 55f,
    val shortUpTravelM: Float = .10f, val shortUpSpeedMps: Float = 1.1f) {
    companion object { const val ID = "four-direction-trajectory-v14" }
}

/** Missing evidence stays unknown; no synthetic open/closed hand observation is produced. */
internal data class HandPinchEvidence(val strength: Float?, val separationRatio: Float?, val fingerExtension: Float? = null)

/** A stroke consumes its outbound and return across all four directions. */
internal class HandSwipeRecognizer(private val profile: Profile = Profile.FULL_PATH,
    private val model: HandSwipeModel = HandSwipeModel(), private val requireView: Boolean = true,
    private val hand: GestureHand = GestureHand.RIGHT) {
    enum class Profile { FULL_PATH, MOTION_SEGMENTS }
    private data class Sample(val point: HandMotionPoint, val time: Long, val right: HandMotionPoint, val tilt: Float?,
        val extension: Float? = null, val released: Boolean = false, val centralStart: Boolean = true, val horizontalStart: Boolean = true, val horizontalReady: Boolean = true, val withinHorizontal: Boolean = true)
    private val history = ArrayDeque<Sample>()
    private var previousAt: Long? = null
    private var settling = false
    private var stillPoint: HandMotionPoint? = null
    private var stillSince = 0L
    private var uprightSince: Long? = null
    private var verticalSince: Long? = null
    private var downSince: Long? = null
    private var verticalViewBoundary = Long.MIN_VALUE
    private var horizontalViewBoundary = Long.MIN_VALUE
    private var pending: Pending? = null
    private var verticalContextAt: Long? = null
    private var strongVerticalContextAt: Long? = null
    private var verticalContextSign = 1f
    private var liftAt: Long? = null
    private var recovery: Recovery? = null
    private var pinching = false
    private var pinchSource = "unavailable"

    fun canChangeParameters(): Boolean {
        if (recovery != null || settling || pending != null) return false
        val last = history.lastOrNull() ?: return true
        return history.asReversed().takeWhile { last.time - it.time <= MIN_STROKE_NS }
            .all { it.point.distance(last.point) <= STILL_RADIUS_M }
    }
    fun parameters(): Map<String, Any?> = traceParameters(model) + ("hand" to hand.name)

    private data class HorizontalStroke(val start: Sample, val end: Sample, val direction: GestureDirection, val path: Float, val horizontalPath: Float)
    private class Pending(val start: Sample, val at: Sample, val direction: GestureDirection, val setupSign: Float,
        val path: Float, val confirmationNs: Long)
    private class Recovery(val start: Sample, val direction: GestureDirection, var peak: Sample) {
        val axis = if (direction.vertical) HandMotionPoint(0f, 1f, 0f) else start.right
        val sign = if (direction == GestureDirection.LEFT || direction == GestureDirection.DOWN) -1f else 1f
        var returning = false
        var turn = peak
        var stillPoint = peak.point
        var stillSince = peak.time
        fun progress(point: HandMotionPoint): Float = sign *
            ((point.x - start.point.x) * axis.x + (point.y - start.point.y) * axis.y + (point.z - start.point.z) * axis.z)
    }

    fun traceState(): Map<String, Any?> = mapOf("profile" to profile.name,
        "view_required" to requireView, "hand" to hand.name,
        "vertical_view_boundary_ns" to verticalViewBoundary.takeIf { it != Long.MIN_VALUE },
        "phase" to when { recovery?.returning == true -> "returning"; recovery != null -> "outbound_committed"
            settling -> "waiting_rearm"; pending != null -> "axis_confirmation"; else -> "observing" }, "history_samples" to history.size,
        "previous_sample_ns" to previousAt, "still_since_ns" to (recovery?.stillSince ?: stillSince),
        "upright" to (uprightSince != null), "upright_since_ns" to uprightSince,
        "vertical_since_ns" to verticalSince, "pending_direction" to pending?.direction?.name,
        "down_since_ns" to downSince,
        "vertical_context_ns" to verticalContextAt,
        "upward_preparation_ns" to liftAt,
        "pending_confirmation_ns" to pending?.confirmationNs,
        "pinching" to pinching, "pinch_source" to pinchSource)

    /** Allocated only for a deliberately armed trace; does not participate in recognition. */
    private class DecisionTrace(private val observer: (Map<String, Any?>) -> Unit) {
        private val counts = linkedMapOf<String, Int>()
        private var selected = false
        private var elapsed = 0L
        private var horizontal = 0f
        private var vertical = 0f
        private var depth = 0f
        private var path = 0f
        private var selectedReason = "insufficient_samples"
        private var matchKind: String? = null
        var horizontalPathM: Float? = null
        var gapNs: Long? = null
        var rearmRemainingNs: Long? = null
        var returnDistanceM: Float? = null
        var returnProgressM: Float? = null
        var rearmReason: String? = null
        fun candidate(reason: String, duration: Long, h: Float, y: Float, z: Float, length: Float, kind: String? = null) {
            counts[reason] = (counts[reason] ?: 0) + 1
            if (!selected || reason == "matched" ||
                (duration >= MIN_STROKE_NS && (elapsed < MIN_STROKE_NS ||
                    maxOf(abs(h), abs(y)) > maxOf(abs(horizontal), abs(vertical))))) {
                selected = true; elapsed = duration; horizontal = h; vertical = y; depth = z
                path = length; selectedReason = reason; matchKind = kind
            }
        }
        fun finish(reason: String = selectedReason) = observer(mapOf("reason" to reason,
            "candidate_rejections" to counts, "candidate_duration_ns" to elapsed,
            "horizontal_m" to horizontal, "vertical_m" to vertical, "depth_m" to depth,
            "candidate_vertical_speed_mps" to if (elapsed > 0) vertical * 1e9f / elapsed else null,
            "path_m" to path, "horizontal_path_m" to horizontalPathM, "gap_ns" to gapNs, "rearm_remaining_ns" to rearmRemainingNs,
            "return_distance_m" to returnDistanceM, "return_progress_m" to returnProgressM,
            "rearm_reason" to rearmReason, "match_kind" to matchKind))
    }

    fun reset() {
        clearCandidate(); previousAt = null; settling = false; stillPoint = null; stillSince = 0L
        recovery = null
        pinching = false; pinchSource = "unavailable"
    }

    private fun clearCandidate() {
        history.clear(); uprightSince = null; verticalSince = null; pending = null
        downSince = null
        verticalContextAt = null; verticalContextSign = 1f
        strongVerticalContextAt = null
        liftAt = null; verticalViewBoundary = Long.MIN_VALUE; horizontalViewBoundary = Long.MIN_VALUE
    }

    private fun updateHorizontalPose(sample: Sample, pinch: HandPinchEvidence?, observedOpen: Boolean,
        horizontalAllowed: Boolean, viewLocal: HandMotionPoint?): Boolean {
        val time = sample.time
        val threshold = if (uprightSince != null) model.uprightExitDegrees else model.uprightEnterDegrees
        val horizontalOpen = !pinching || observedOpen &&
            pinch?.fingerExtension?.let { it >= OPEN_EXTENSION } == true &&
            pinch.separationRatio?.let { it >= .7f } == true
        val upright = (horizontalAllowed || hand == GestureHand.RIGHT && HandGestureView.hasReference(viewLocal)) && horizontalOpen && sample.tilt != null && sample.tilt.isFinite() && sample.tilt >= threshold
        if (upright) {
            if (uprightSince == null) {
                uprightSince = time
                // A hand may turn upright while opening. Keep only the short, continuously
                // released/non-curled/non-flat prefix of this same real horizontal stroke.
                val opened = sample.extension?.let { it >= OPEN_EXTENSION } == true &&
                    pinch?.separationRatio?.let { it >= .7f } == true && (pinching || history.any { old ->
                        time - old.time <= HORIZONTAL_OPENING_PREFIX_NS && old.extension?.let { it < OPEN_EXTENSION } == true })
                for (old in if (opened) history.asReversed() else emptyList()) {
                    if (time - old.time > HORIZONTAL_OPENING_PREFIX_NS || !old.released ||
                        old.extension?.let { it > CURLED_EXTENSION } != true ||
                        old.tilt?.let { it.isFinite() && it >= model.uprightExitDegrees } != true) break
                    uprightSince = old.time
                }
            }
        } else uprightSince = null
        if (uprightSince == time) history.lastOrNull { old ->
            time - old.time <= STROKE_WINDOW_NS && old.tilt?.let { it.isFinite() && it <= model.verticalTiltDegrees } == true
        }?.let { old ->
            verticalContextAt = time
            verticalContextSign = if (sample.point.y >= old.point.y) 1f else -1f
        }
        if (!horizontalOpen || !horizontalAllowed || sample.tilt == null || !sample.tilt.isFinite()) pending = null
        return upright
    }

    fun accept(point: HandMotionPoint?, time: Long, right: HandMotionPoint,
        onDecision: ((Map<String, Any?>) -> Unit)? = null, palmTiltDegrees: Float? = null,
        pinch: HandPinchEvidence? = null, viewLocal: HandMotionPoint? = null): GestureDirection? {
        val trace = onDecision?.let { DecisionTrace(it) }
        if (point == null) { reset(); trace?.finish("missing_hand"); return null }
        val previous = previousAt
        if (previous != null && time <= previous) { trace?.finish("out_of_order"); return null }
        if (previous != null && time - previous > ShellHandTracking.SAMPLE_TIMEOUT_NS) {
            trace?.gapNs = time - previous; reset()
        }
        previousAt = time
        if (profile == Profile.MOTION_SEGMENTS) observePinch(pinch)
        val observedOpen = pinch?.strength?.let { it.isFinite() && it < model.verticalReleaseStrength } == true &&
            pinch.separationRatio?.let { it.isFinite() && it >= model.pinchOpenRatio } == true
        val central = !requireView || HandGestureView.contains(viewLocal)
        val horizontalCentral = !requireView || HandGestureView.containsHorizontal(viewLocal, hand)
        val withinStroke = !requireView || HandGestureView.allowsStroke(viewLocal)
        val withinHorizontal = !requireView || HandGestureView.allowsHorizontalStroke(viewLocal, hand)
        val sample = Sample(point, time, right, palmTiltDegrees, pinch?.fingerExtension, !pinching || observedOpen, central, horizontalCentral, withinHorizontal)
        val verticalAllowed = withinStroke && (central || history.any { it.time > verticalViewBoundary && it.centralStart && time - it.time <= STROKE_WINDOW_NS })
        if (!withinHorizontal && history.any { it.horizontalStart }) {
            // Once a central stroke has left its outer frame, its cancelled pending span
            // must not reappear when the hand comes back. Pre-entry context has no such span.
            horizontalViewBoundary = time; uprightSince = null; pending = null
        }
        val horizontalAllowed = withinHorizontal && (horizontalCentral || pending != null || history.any { it.horizontalStart && time - it.time <= STROKE_WINDOW_NS })
        if (!withinStroke) {
            verticalViewBoundary = time; verticalSince = null; downSince = null
            verticalContextAt = null; strongVerticalContextAt = null; liftAt = null
        }
        val upright = if (profile == Profile.MOTION_SEGMENTS)
            updateHorizontalPose(sample, pinch, observedOpen, horizontalAllowed, viewLocal) else false
        val canConfirmHorizontal = hand == GestureHand.RIGHT && HandGestureView.hasReference(viewLocal) &&
            history.any { it.horizontalStart && time - it.time <= STROKE_WINDOW_NS }
        if (!horizontalAllowed && !verticalAllowed && !canConfirmHorizontal) {
            // An already committed stroke still consumes its return outside the view.
            // Clearing only its uncommitted history must not release a held pinch or replay a return.
            advanceRecovery(sample, trace)
            if (profile == Profile.MOTION_SEGMENTS && hand == GestureHand.RIGHT && HandGestureView.hasReference(viewLocal)) {
                // Keep bounded, uncommitted real motion. It cannot produce an event until this
                // same stroke crosses the central region; vertical origins are invalidated.
                remember(sample.copy(horizontalReady = upright))
                pending = null; verticalSince = null; downSince = null; verticalContextAt = null
                strongVerticalContextAt = null; liftAt = null; verticalViewBoundary = time
            } else clearCandidate()
            trace?.finish(when { viewLocal == null -> "view_unavailable"
                !withinStroke && !withinHorizontal -> "outside_gesture_view"; else -> "awaiting_central_start" })
            return null
        }
        var openingHorizontal: HorizontalStroke? = null
        if (profile == Profile.MOTION_SEGMENTS) {
            // A vertical stroke has a flatter palm. Real open fingertips can end the weak
            // SDK pinch tail of the record-button click, without releasing horizontal pinch state.
            val notCurled = sample.extension?.let { it > CURLED_EXTENSION } != false
            val upPosture = verticalAllowed && notCurled && (!pinching || observedOpen) && palmTiltDegrees != null && palmTiltDegrees.isFinite() &&
                palmTiltDegrees <= model.verticalTiltDegrees
            val downOpen = (!pinching || observedOpen) &&
                pinch?.strength?.takeIf { it.isFinite() }?.let { it < model.verticalReleaseStrength } != false &&
                pinch?.separationRatio?.takeIf { it.isFinite() }?.let { it >= model.pinchOpenRatio } != false
            val downPosture = verticalAllowed && notCurled && downOpen && palmTiltDegrees != null && palmTiltDegrees.isFinite() &&
                palmTiltDegrees <= model.downTiltDegrees
            if (upPosture) { if (verticalSince == null) verticalSince = time } else verticalSince = null
            if (downPosture) { if (downSince == null) downSince = time } else downSince = null
            val vertical = upPosture || downPosture
            // One history also retains setup motion; each axis has its own continuous posture boundary.
            remember(sample.copy(horizontalReady = upright))
            if (verticalAllowed && history.any { old ->
                val dt = time - old.time
                val dy = abs(point.y - old.point.y)
                val dx = point.x - old.point.x; val dz = point.z - old.point.z
                val h = abs(dx * old.right.x + dz * old.right.z)
                val depth = abs(-dx * old.right.z + dz * old.right.x)
                old.time > verticalViewBoundary && dt in MIN_STROKE_NS..VERTICAL_WINDOW_NS && dy >= .04f && dy * 1e9f / dt >= .5f &&
                    dy >= .65f * maxOf(h, depth)
            }) strongVerticalContextAt = time
            // Remember that a vertical/mixed leg happened, even when its net Y displacement
            // shrinks again at the turning point. This is context, not a gesture trigger.
            history.asReversed().firstOrNull { old ->
                val dt = time - old.time
                val dy = abs(point.y - old.point.y)
                val dx = point.x - old.point.x; val dz = point.z - old.point.z
                val h = abs(dx * old.right.x + dz * old.right.z)
                val depth = abs(-dx * old.right.z + dz * old.right.x)
                verticalAllowed && old.time > verticalViewBoundary && dt in MIN_STROKE_NS..CONTEXT_NS && dy >= .04f && dy * 1e9f / dt >= .2f &&
                    dy >= .35f * maxOf(h, depth)
            }?.let { old ->
                verticalContextAt = time; verticalContextSign = if (point.y >= old.point.y) 1f else -1f
                if (point.y > old.point.y) liftAt = time
            }
            val preparedDown = liftAt?.let { time - it <= STROKE_WINDOW_NS } == true
            val downTravel = if (preparedDown) model.downTravelM else model.verticalTravelM
            val downSpeed = if (preparedDown) model.downSpeedMps else model.verticalSpeedMps
            // Track the recovery even while flat; changing posture must not erase a committed stroke.
            val ready = advanceRecovery(sample, trace)
            if (verticalAllowed && ready && sample.tilt?.isFinite() == true && sample.released && sample.extension?.let { it >= OPEN_EXTENSION } == true &&
                pinch?.separationRatio?.let { it >= model.pinchOpenRatio } == true &&
                pinch.strength?.let { it < model.verticalReleaseStrength } != false) {
                openingStroke(sample, downTravel, downSpeed, trace)?.let { (first, end, direction) ->
                    recovery = Recovery(first, direction, end); pending = null
                    advanceRecovery(sample, trace); history.clear()
                    trace?.finish(); return direction
                }
            }
            openingHorizontal = if (ready && (horizontalAllowed || canConfirmHorizontal) && upright && sample.released &&
                sample.extension?.let { it >= OPEN_EXTENSION } == true &&
                pinch?.separationRatio?.let { it >= model.pinchOpenRatio } == true &&
                pinch.strength?.let { it < model.verticalReleaseStrength } != false)
                openingHorizontalStroke(sample, trace) else null
            if (openingHorizontal != null && pending?.direction != openingHorizontal.direction) pending = null
            if ((!upright && !vertical && pending == null) || !ready) {
                trace?.finish(when { !ready -> "waiting_return"; pinching -> "pinch_manipulation"
                    !notCurled -> "waiting_hand_open"
                    palmTiltDegrees == null || !palmTiltDegrees.isFinite() -> "orientation_unknown"
                    !upright && !vertical -> "palm_not_upright"; else -> "waiting_return" })
                return null
            }
            if (vertical) {
                var path = 0f
                var newer: HandMotionPoint = point
                for (index in history.lastIndex - 1 downTo 0) {
                    val first = history[index]
                    path += first.point.distance(newer); newer = first.point
                    if (time - first.time > DOWN_WINDOW_NS) break
                    if (!centralStart(first)) continue
                    val dy = point.y - first.point.y
                    val since = if (dy < 0f) downSince else verticalSince
                    val entryUp = dy > 0f && upPosture && palmTiltDegrees!! <= model.verticalTiltDegrees - SHORT_UP_POSE_MARGIN_DEGREES &&
                        since != null && first.time < since && since - first.time <= MIN_STROKE_NS &&
                        history.all { it.time < first.time || it.released && it.extension?.let { value -> value > CURLED_EXTENSION } != false &&
                            it.tilt?.let { tilt -> tilt <= model.verticalTiltDegrees + UP_ENTRY_POSE_MARGIN_DEGREES } == true }
                    if (since == null || first.time < since && !entryUp) continue
                    val dx = point.x - first.point.x; val dz = point.z - first.point.z
                    val h = dx * first.right.x + dz * first.right.z
                    val depth = -dx * first.right.z + dz * first.right.x
                    val dt = time - first.time
                    // A shorter upward impulse needs a clearly flatter palm than the fast path.
                    // Keep the original DOWN thresholds and the shared return boundary unchanged.
                    val shortUp = !entryUp && dy > 0f && palmTiltDegrees!! <= model.verticalTiltDegrees - SHORT_UP_POSE_MARGIN_DEGREES
                    val travel = if (dy < 0f) downTravel else if (shortUp) model.shortUpTravelM else model.verticalTravelM
                    val speed = if (dy < 0f) downSpeed else if (shortUp) model.shortUpSpeedMps else model.verticalSpeedMps
                    val rejection = when {
                        dt < MIN_STROKE_NS -> "vertical_too_short"
                        dy >= 0f && dt > VERTICAL_WINDOW_NS -> "vertical_too_long"
                        dy > 0f && palmTiltDegrees!! > model.verticalTiltDegrees - UPWARD_POSE_MARGIN_DEGREES ->
                            "upward_posture_unconfirmed"
                        abs(dy) < travel -> "vertical_too_small"
                        abs(dy) * 1e9f / dt < speed -> "vertical_too_slow"
                        abs(dy) < model.verticalDirectionRatio * maxOf(abs(h), abs(depth)) -> "vertical_off_axis"
                        abs(dy) < path * model.straightness -> "vertical_not_straight"
                        else -> null
                    }
                    if (rejection != null) { trace?.candidate(rejection, dt, h, dy, depth, path); continue }
                    val direction = if (dy > 0f) GestureDirection.UP else GestureDirection.DOWN
                    recovery = Recovery(first, direction, sample); pending = null; history.clear()
                    trace?.candidate("matched", dt, h, dy, depth, path,
                        if (dy < 0f && preparedDown) "prepared_down_impulse" else if (entryUp) "upward_posture_entry"
                        else if (shortUp) "short_up_impulse" else "vertical_impulse")
                    trace?.finish(); return direction
                }
            }
            pending?.let { candidate ->
                val fromPeakX = point.x - candidate.at.point.x; val fromPeakZ = point.z - candidate.at.point.z
                val horizontalSign = if (candidate.direction == GestureDirection.LEFT) -1f else 1f
                val returningHorizontal = horizontalSign * (fromPeakX * candidate.start.right.x +
                    fromPeakZ * candidate.start.right.z) <= -.01f
                val verticalWon = !returningHorizontal && vertical && history.any { old ->
                    val dt = time - old.time
                    val signedY = point.y - old.point.y
                    val dy = abs(signedY)
                    val dx = point.x - old.point.x; val dz = point.z - old.point.z
                    val h = abs(dx * old.right.x + dz * old.right.z)
                    val depth = abs(-dx * old.right.z + dz * old.right.x)
                    val shortUp = signedY > 0f && palmTiltDegrees!! <= model.verticalTiltDegrees - SHORT_UP_POSE_MARGIN_DEGREES
                    centralStart(old) && (if (signedY < 0f) downPosture else upPosture) &&
                        dt in MIN_STROKE_NS..(if (signedY < 0f) DOWN_WINDOW_NS else VERTICAL_WINDOW_NS) &&
                        dy >= (if (signedY < 0f) downTravel else if (shortUp) model.shortUpTravelM else model.verticalTravelM) &&
                        dy * 1e9f / dt >= (if (signedY < 0f) downSpeed else if (shortUp) model.shortUpSpeedMps else model.verticalSpeedMps) &&
                        dy >= model.verticalDirectionRatio * maxOf(h, depth)
                }
                if (verticalWon) {
                    // The main vertical leg is already clear even if its continuous flat-palm
                    // span has not yet reached the event's minimum duration.
                    pending = null; uprightSince = null
                    trace?.finish("vertical_axis_won"); return null
                }
                var path = 0f
                var previous = candidate.start.point
                for (entry in history) if (entry.time >= candidate.start.time) {
                    path += entry.point.distance(previous); previous = entry.point
                }
                val h = (point.x - candidate.start.point.x) * candidate.start.right.x +
                    (point.z - candidate.start.point.z) * candidate.start.right.z
                if (palmTiltDegrees!! >= model.uprightEnterDegrees + 10f &&
                    abs(h) >= maxOf(.19f, model.travelM * 1.2f) && abs(h) >= path * .9f &&
                    direction(candidate.start, point, time, path, trace) == candidate.direction) {
                    pending = null; recovery = Recovery(candidate.start, candidate.direction, sample); history.clear()
                    trace?.finish(); return candidate.direction
                }
                val turnY = point.y - candidate.at.point.y
                val turnX = point.x - candidate.at.point.x; val turnZ = point.z - candidate.at.point.z
                if (!returningHorizontal && turnY * candidate.setupSign <= -PENDING_OFF_AXIS_M &&
                    abs(turnY) >= .8f * sqrt(turnX * turnX + turnZ * turnZ)) {
                    // The turn invalidates the old horizontal segment too; do not let it
                    // re-enter as a fresh suffix on the following frame.
                    pending = null; uprightSince = if (upright) time else null
                    trace?.finish("vertical_turn_cancelled_horizontal"); return null
                }
                val developingDown = preparedDown && downPosture && !returningHorizontal &&
                    time - downSince!! < MIN_STROKE_NS && history.firstOrNull { it.time >= downSince!! }?.let { first ->
                        first.point.y - point.y >= model.downTravelM * .25f
                    } == true
                if (time - candidate.at.time < candidate.confirmationNs ||
                    developingDown && time - candidate.at.time < GENTLE_AXIS_CONFIRM_NS) {
                    trace?.finish("axis_confirmation"); return null
                }
                // Confirm the already valid stroke, including a short stroke whose return
                // has begun. Its current endpoint need not still be at the outbound peak.
                pending = null; recovery = Recovery(candidate.start, candidate.direction, candidate.at)
                advanceRecovery(sample, trace); history.clear()
                val dx = candidate.at.point.x - candidate.start.point.x
                val dz = candidate.at.point.z - candidate.start.point.z
                trace?.candidate("matched", candidate.at.time - candidate.start.time,
                    dx * candidate.start.right.x + dz * candidate.start.right.z,
                    candidate.at.point.y - candidate.start.point.y,
                    -dx * candidate.start.right.z + dz * candidate.start.right.x, candidate.path, "confirmed_horizontal")
                trace?.finish(); return candidate.direction
            }
            if (!upright || !horizontalAllowed && openingHorizontal == null) {
                trace?.finish(if (!horizontalAllowed) "outside_gesture_view" else "vertical_insufficient_motion"); return null
            }
        }
        if (settling) {
            val anchor = stillPoint
            if (anchor == null || point.distance(anchor) > STILL_RADIUS_M) {
                stillPoint = point; stillSince = time
            }
            if (time - stillSince < REARM_NS) {
                trace?.rearmRemainingNs = REARM_NS - (time - stillSince)
                trace?.finish("waiting_rearm"); return null
            }
            settling = false; stillPoint = null
        }
        if (profile == Profile.FULL_PATH) remember(sample)
        var matchedStart: Sample? = openingHorizontal?.start
        var matchedPath = openingHorizontal?.path ?: 0f
        val direction = openingHorizontal?.direction ?: if (profile == Profile.MOTION_SEGMENTS) {
            // Search only continuous suffixes ending at this sample. A preceding vertical lift
            // must not pollute the horizontal stroke, nor must an earlier result be replayed.
            var path = 0f
            var newer: HandMotionPoint = point
            var result: GestureDirection? = null
            for (index in history.lastIndex - 1 downTo 0) {
                val first = history[index]
                path += first.point.distance(newer)
                newer = first.point
                if (first.time < uprightSince!!) break
                result = direction(first, point, time, path, trace)
                if (result != null) { matchedStart = first; matchedPath = path; break }
            }
            result
        } else {
            var path = 0f
            var last = history.first().point
            for (sample in history) { path += sample.point.distance(last); last = sample.point }
            direction(history.first(), point, time, path, trace)
        }
        if (direction == null) { trace?.finish(); return null }
        if (profile == Profile.MOTION_SEGMENTS) {
            // A tiny level segment at the top of a lift must not steal an impending DOWN.
            // A true horizontal stroke can still confirm after this bounded observation window.
            val verticalContext = verticalContextAt?.let { time - it <= CONTEXT_NS } == true
            if (verticalContext) {
                val confirmation = if (strongVerticalContextAt?.let { time - it <= CONTEXT_NS } == true)
                    AXIS_CONFIRM_NS else GENTLE_AXIS_CONFIRM_NS
                // A recovered opening may already include the full observation interval.
                // Do not restart that wait on every outside-frame confirmation sample.
                if (openingHorizontal == null || time - openingHorizontal.end.time < confirmation) {
                    pending = Pending(matchedStart!!, openingHorizontal?.end ?: sample, direction, verticalContextSign, matchedPath, confirmation)
                    trace?.finish("axis_confirmation"); return null
                }
            }
            recovery = Recovery(matchedStart!!, direction, openingHorizontal?.end ?: sample)
            if (openingHorizontal != null) advanceRecovery(sample, trace)
        } else { settling = true; stillPoint = point; stillSince = time }
        history.clear()
        trace?.finish()
        return direction
    }

    /** Retain real motion through a fist opening, but publish only after observed release/extension. */
    private fun openingStroke(now: Sample, downTravel: Float, downSpeed: Float, trace: DecisionTrace?): Triple<Sample, Sample, GestureDirection>? {
        if (history.none { it.extension?.let { value -> value <= CURLED_EXTENSION } == true }) return null
        for (endIndex in history.lastIndex downTo 1) {
            val end = history[endIndex]
            if (now.time - end.time > OPENING_CONFIRM_NS) break
            var length = 0f
            var newer = end.point
            for (startIndex in endIndex - 1 downTo 0) {
                val first = history[startIndex]
                val dt = end.time - first.time
                length += first.point.distance(newer); newer = first.point
                if (dt > DOWN_WINDOW_NS) break
                if (dt < MIN_STROKE_NS) continue
                if (!centralStart(first)) continue
                val dy = end.point.y - first.point.y
                val up = dy > 0f
                if (up && dt > VERTICAL_WINDOW_NS) continue
                val tilt = end.tilt?.takeIf { it.isFinite() } ?: continue
                if (tilt > (if (up) model.verticalTiltDegrees - UPWARD_POSE_MARGIN_DEGREES else model.downTiltDegrees)) continue
                if (abs(dy) < (if (up) model.verticalTravelM else downTravel) ||
                    abs(dy) * 1e9f / dt < (if (up) model.verticalSpeedMps else downSpeed)) continue
                val dx = end.point.x - first.point.x; val dz = end.point.z - first.point.z
                val h = dx * first.right.x + dz * first.right.z
                val depth = -dx * first.right.z + dz * first.right.x
                if (abs(dy) < model.verticalDirectionRatio * maxOf(abs(h), abs(depth)) || abs(dy) < length * model.straightness) continue
                if ((now.point.y - end.point.y) * (if (up) 1f else -1f) < -TURN_TRAVEL_M) continue
                val curled = history.any { old -> old.time <= first.time && first.time - old.time <= CONTEXT_NS &&
                    old.extension?.let { it <= CURLED_EXTENSION && now.extension!! - it >= .15f } == true }
                if (!curled) continue
                trace?.candidate("matched", dt, h, dy, depth, length, if (up) "opening_up_impulse" else "opening_down_impulse")
                return Triple(first, end, if (up) GestureDirection.UP else GestureDirection.DOWN)
            }
        }
        return null
    }

    /** Closed motion remains only a candidate. Confirm after a real opening, using the
     * largest horizontal excursion, and let ordinary arbitration/recovery consume the return. */
    private fun openingHorizontalStroke(now: Sample, trace: DecisionTrace?): HorizontalStroke? {
        val curled = LongArray(history.size)
        val unknown = IntArray(history.size + 1)
        var curledAt = Long.MIN_VALUE
        for ((i, old) in history.withIndex()) {
            if (old.extension?.let { it <= CURLED_EXTENSION } == true) curledAt = old.time
            curled[i] = curledAt
            unknown[i + 1] = unknown[i] + if (old.extension == null || old.tilt?.isFinite() != true) 1 else 0
        }
        if (curledAt == Long.MIN_VALUE) return null
        var best: HorizontalStroke? = null
        var bestTravel = 0f
        for (endIndex in history.lastIndex downTo 1) {
            val end = history[endIndex]
            if (now.time - end.time > OPENING_CONFIRM_NS) break
            if (!end.withinHorizontal || end.tilt?.let { it.isFinite() && it >= model.uprightExitDegrees } != true) continue
            var path = 0f
            var newer = end.point
            for (startIndex in endIndex - 1 downTo 0) {
                val first = history[startIndex]
                path += first.point.distance(newer); newer = first.point
                val dt = end.time - first.time
                if (dt > OPENING_CONFIRM_NS) break
                if (dt < MIN_STROKE_NS || curled[endIndex] < first.time - CONTEXT_NS ||
                    unknown[endIndex + 1] != unknown[startIndex]) continue
                val dx = end.point.x - first.point.x; val dz = end.point.z - first.point.z
                val h = dx * first.right.x + dz * first.right.z
                val y = end.point.y - first.point.y
                val depth = -dx * first.right.z + dz * first.right.x
                if (abs(h) <= bestTravel || abs(h) < model.travelM ||
                    abs(h) * 1e9f / dt < maxOf(model.shortSpeedMps, OPENING_HORIZONTAL_SPEED_MPS) ||
                    abs(h) < maxOf(model.shortDirectionRatio, OPENING_HORIZONTAL_DIRECTION_RATIO) * maxOf(abs(y), abs(depth))) continue
                // Opening/occlusion can add forward-back jitter without reversing the swipe.
                // Score horizontal monotonicity on the same frozen axis; keep real 3D path for traces.
                var horizontalPath = 0f
                for (i in startIndex + 1..endIndex) {
                    val a = history[i - 1].point; val b = history[i].point
                    horizontalPath += abs((b.x - a.x) * first.right.x + (b.z - a.z) * first.right.z)
                }
                val direction = direction(first, end.point, end.time, horizontalPath, null, opening = true) ?: continue
                best = HorizontalStroke(first, end, direction, path, horizontalPath); bestTravel = abs(h)
            }
        }
        best?.let { match ->
            trace?.horizontalPathM = match.horizontalPath
            val dx = match.end.point.x - match.start.point.x; val dz = match.end.point.z - match.start.point.z
            trace?.candidate("matched", match.end.time - match.start.time,
                dx * match.start.right.x + dz * match.start.right.z,
                match.end.point.y - match.start.point.y, -dx * match.start.right.z + dz * match.start.right.x,
                match.path, "opening_horizontal_impulse")
        }
        return best
    }

    private fun centralStart(first: Sample, horizontal: Boolean = false, endTime: Long = previousAt ?: first.time): Boolean {
        if (requireView && horizontal && hand == GestureHand.RIGHT)
            return history.any { it.horizontalStart && it.time in first.time..endTime }
        if (!requireView) return true
        if (!horizontal && first.time <= verticalViewBoundary) return false
        return (if (horizontal) first.horizontalStart else first.centralStart) || history.any {
            (horizontal || it.time > verticalViewBoundary) &&
                (if (horizontal) it.horizontalStart else it.centralStart) && first.time - it.time in 0L..MIN_STROKE_NS
        }
    }

    private fun observePinch(evidence: HandPinchEvidence?) {
        val strength = evidence?.strength?.takeIf { it.isFinite() }
        val ratio = evidence?.separationRatio?.takeIf { it.isFinite() }
        when {
            strength != null -> {
                pinchSource = "sdk_strength"
                pinching = if (pinching) strength > model.pinchExitStrength else strength >= model.pinchEnterStrength
            }
            ratio != null -> {
                pinchSource = "tip_separation"
                pinching = if (pinching) ratio < model.pinchOpenRatio else ratio <= model.pinchCloseRatio
            }
            else -> pinchSource = "unavailable" // A previously observed pinch is held until an observed release.
        }
    }

    private fun remember(sample: Sample) {
        while (history.isNotEmpty() && sample.time - history.first().time > STROKE_WINDOW_NS) history.removeFirst()
        if (history.size == MAX_SAMPLES) history.removeFirst()
        history.addLast(sample)
    }

    /** Consume the return leg; only a further turn or a settled return to the start ends this stroke. */
    private fun advanceRecovery(sample: Sample, trace: DecisionTrace?): Boolean {
        val stroke = recovery ?: return true
        val progress = stroke.progress(sample.point)
        if (!stroke.returning && progress > stroke.progress(stroke.peak.point)) stroke.peak = sample
        val returnDistance = stroke.progress(stroke.peak.point) - progress
        trace?.returnDistanceM = returnDistance
        trace?.returnProgressM = progress
        if (!stroke.returning) {
            val d = sample.point.distance(stroke.peak.point)
            val primary = progress - stroke.progress(stroke.peak.point)
            val offAxis = sqrt((d * d - primary * primary).coerceAtLeast(0f))
            if (returnDistance >= TURN_TRAVEL_M || offAxis >= RETURN_OFF_AXIS_M) {
                stroke.returning = true; stroke.turn = sample
                stroke.stillPoint = sample.point; stroke.stillSince = sample.time
                trace?.rearmReason = "return_started"
            }
            return false
        }
        if (progress <= stroke.progress(stroke.turn.point)) stroke.turn = sample
        val rearmTravel = if (stroke.direction.vertical) maxOf(model.verticalTravelM, model.downTravelM) else maxOf(TURN_TRAVEL_M, model.shortTravelM)
        val newOutbound = progress - stroke.progress(stroke.turn.point) >= rearmTravel
        if (sample.point.distance(stroke.stillPoint) > STILL_RADIUS_M) {
            stroke.stillPoint = sample.point; stroke.stillSince = sample.time
        }
        // A clear return followed by a settled hand ends the stroke even if it rests
        // slightly away from the exact starting coordinate; stopping at the outbound end does not.
        val returned = progress <= maxOf(STILL_RADIUS_M, stroke.progress(stroke.peak.point) * .5f)
        val settled = returned && sample.time - stroke.stillSince >= REARM_NS
        trace?.rearmRemainingNs = if (returned) (REARM_NS - (sample.time - stroke.stillSince)).coerceAtLeast(0L) else null
        if (!newOutbound && !settled) return false
        val seed = if (newOutbound) stroke.turn else sample
        recovery = null
        trace?.rearmReason = if (newOutbound) "new_outbound_after_return" else "returned_and_settled"
        // Keep actual samples after the turn, including their path length. Each axis's
        // posture boundary independently prevents crossing an ineligible interval.
        while (history.isNotEmpty() && history.first().time < seed.time) history.removeFirst()
        return true
    }

    private fun direction(first: Sample, point: HandMotionPoint, time: Long, path: Float,
        trace: DecisionTrace?, opening: Boolean = false): GestureDirection? {
        val dx = point.x - first.point.x
        val dy = point.y - first.point.y
        val dz = point.z - first.point.z
        // Freeze the user's horizontal right axis at this stroke's starting sample.
        val horizontal = dx * first.right.x + dz * first.right.z
        val depth = -dx * first.right.z + dz * first.right.x
        val duration = time - first.time
        val shortFast = profile == Profile.MOTION_SEGMENTS && duration >= MIN_STROKE_NS &&
            abs(horizontal) < model.travelM && abs(horizontal) >= model.shortTravelM &&
            abs(horizontal) * 1_000_000_000f / duration >= model.shortSpeedMps &&
            abs(horizontal) >= model.shortDirectionRatio * maxOf(abs(dy), abs(depth)) &&
            abs(horizontal) >= path * model.straightness
        val reason = when {
            !opening && first.time <= horizontalViewBoundary -> "outside_stroke_start"
            !centralStart(first, horizontal = true, endTime = time) -> "outside_stroke_start"
            time - first.time < MIN_STROKE_NS -> "too_short"
            !first.horizontalReady && abs(horizontal) < model.shortDirectionRatio * maxOf(abs(dy), abs(depth)) -> "opening_horizontal_off_axis"
            shortFast -> "matched"
            abs(horizontal) < (if (profile == Profile.MOTION_SEGMENTS) model.travelM else TRAVEL_M) -> "too_small"
            abs(horizontal) < (if (profile == Profile.MOTION_SEGMENTS) model.directionRatio else DIRECTION_RATIO) *
                maxOf(abs(dy), abs(depth)) -> "off_axis"
            abs(horizontal) < path * (if (profile == Profile.MOTION_SEGMENTS) model.straightness else STRAIGHTNESS) -> "not_straight"
            else -> "matched"
        }
        trace?.candidate(reason, duration, horizontal, dy, depth, path,
            if (reason == "matched") { if (shortFast) "fast_short" else "normal" } else null)
        if (reason != "matched") return null
        return if (horizontal < 0f) GestureDirection.LEFT else GestureDirection.RIGHT
    }

    companion object {
        fun traceParameters(model: HandSwipeModel = HandSwipeModel()): Map<String, Any?> = mapOf("window_ns" to STROKE_WINDOW_NS,
            "model" to HandSwipeModel.ID, "minimum_duration_ns" to MIN_STROKE_NS, "rearm_ns" to REARM_NS,
            "view_horizontal_degrees" to HandGestureView.HORIZONTAL_DEGREES,
            "view_vertical_degrees" to HandGestureView.VERTICAL_DEGREES,
            "view_stroke_horizontal_degrees" to HandGestureView.STROKE_HORIZONTAL_DEGREES,
            "view_stroke_vertical_degrees" to HandGestureView.STROKE_VERTICAL_DEGREES,
            "horizontal_opening_prefix_ns" to HORIZONTAL_OPENING_PREFIX_NS,
            "opening_horizontal_direction_ratio" to OPENING_HORIZONTAL_DIRECTION_RATIO,
            "opening_horizontal_speed_mps" to OPENING_HORIZONTAL_SPEED_MPS,
            "right_horizontal_start_right_degrees" to HandGestureView.RIGHT_HORIZONTAL_START_RIGHT_DEGREES,
            "right_horizontal_stroke_left_degrees" to HandGestureView.RIGHT_HORIZONTAL_STROKE_LEFT_DEGREES,
            "right_horizontal_lower_degrees" to HandGestureView.RIGHT_HORIZONTAL_LOWER_DEGREES,
            "right_horizontal_stroke_lower_degrees" to HandGestureView.RIGHT_HORIZONTAL_STROKE_LOWER_DEGREES,
            "view_start_prefix_ns" to MIN_STROKE_NS,
            "travel_m" to model.travelM, "direction_ratio" to model.directionRatio,
            "still_radius_m" to STILL_RADIUS_M, "turn_travel_m" to TURN_TRAVEL_M,
            "return_off_axis_m" to RETURN_OFF_AXIS_M, "upright_enter_degrees" to model.uprightEnterDegrees,
            "upright_exit_degrees" to model.uprightExitDegrees,
            "legacy_direction_ratio" to DIRECTION_RATIO, "straightness" to model.straightness,
            "short_travel_m" to model.shortTravelM, "short_speed_mps" to model.shortSpeedMps,
            "short_direction_ratio" to model.shortDirectionRatio,
            "pinch_enter_strength" to model.pinchEnterStrength, "pinch_exit_strength" to model.pinchExitStrength,
            "pinch_close_ratio" to model.pinchCloseRatio, "pinch_open_ratio" to model.pinchOpenRatio,
            "vertical_travel_m" to model.verticalTravelM, "vertical_speed_mps" to model.verticalSpeedMps,
            "vertical_tilt_degrees" to model.verticalTiltDegrees, "vertical_direction_ratio" to model.verticalDirectionRatio,
            "vertical_release_strength" to model.verticalReleaseStrength, "vertical_window_ns" to VERTICAL_WINDOW_NS,
            "down_travel_m" to model.downTravelM, "down_speed_mps" to model.downSpeedMps, "down_window_ns" to DOWN_WINDOW_NS,
            "down_tilt_degrees" to model.downTiltDegrees,
            "down_preparation_window_ns" to STROKE_WINDOW_NS,
            "upward_commit_tilt_degrees" to model.verticalTiltDegrees - UPWARD_POSE_MARGIN_DEGREES,
            "upward_entry_tilt_degrees" to model.verticalTiltDegrees + UP_ENTRY_POSE_MARGIN_DEGREES,
            "short_up_travel_m" to model.shortUpTravelM, "short_up_speed_mps" to model.shortUpSpeedMps,
            "short_up_commit_tilt_degrees" to model.verticalTiltDegrees - SHORT_UP_POSE_MARGIN_DEGREES,
            "opening_confirm_ns" to OPENING_CONFIRM_NS, "curled_extension" to CURLED_EXTENSION, "open_extension" to OPEN_EXTENSION,
            "axis_confirmation_ns" to AXIS_CONFIRM_NS, "context_ns" to CONTEXT_NS,
            "gentle_axis_confirmation_ns" to GENTLE_AXIS_CONFIRM_NS,
            "sample_timeout_ns" to ShellHandTracking.SAMPLE_TIMEOUT_NS, "max_samples" to MAX_SAMPLES)
        // Initial tuning values, to be assessed with real hands on the final Debug APK.
        private const val MAX_SAMPLES = 96
        private const val STROKE_WINDOW_NS = 650_000_000L
        private const val MIN_STROKE_NS = 80_000_000L
        private const val HORIZONTAL_OPENING_PREFIX_NS = 120_000_000L
        private const val OPENING_HORIZONTAL_DIRECTION_RATIO = 3f
        private const val OPENING_HORIZONTAL_SPEED_MPS = 1.25f
        private const val VERTICAL_WINDOW_NS = 180_000_000L
        private const val DOWN_WINDOW_NS = 260_000_000L
        private const val UPWARD_POSE_MARGIN_DEGREES = 5f
        private const val SHORT_UP_POSE_MARGIN_DEGREES = 15f
        private const val UP_ENTRY_POSE_MARGIN_DEGREES = 10f
        private const val OPENING_CONFIRM_NS = 400_000_000L
        private const val CURLED_EXTENSION = .75f
        private const val OPEN_EXTENSION = .9f
        private const val CONTEXT_NS = 350_000_000L
        private const val AXIS_CONFIRM_NS = 100_000_000L
        private const val GENTLE_AXIS_CONFIRM_NS = 140_000_000L
        private const val PENDING_OFF_AXIS_M = .05f
        private const val REARM_NS = 250_000_000L
        private const val TRAVEL_M = .16f
        private const val STILL_RADIUS_M = .025f
        private const val TURN_TRAVEL_M = .04f
        private const val RETURN_OFF_AXIS_M = .08f
        private const val DIRECTION_RATIO = 2f
        private const val STRAIGHTNESS = .75f
    }
}
