package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.sqrt

internal enum class HandGestureStatus { WAITING, TRACKING, PAUSED, PERMISSION, UNSUPPORTED }
internal data class HandGestureDebugState(val status: HandGestureStatus = HandGestureStatus.PAUSED,
    val lit: Set<HandGesture> = emptySet(), val enabled: Set<GestureHand> = emptySet())

/** The Stage's sole live recognition owner for both the control page and diagnostic window. */
internal class HandGestureSession(private val tracking: ShellHandTracking, val traces: HandGestureTraceStore?,
    val profiles: HandGestureProfiles, private val onRecognized: (HandGesture) -> Unit) {
    private val owner = Any()
    var windowId: WindowId? = null; private set
    private val recognizers = GestureHand.entries.associateWith { HandSwipeRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS, hand = it) }.toMutableMap()
    private val applied = GestureHand.entries.associateWith { -1L }.toMutableMap()
    private val accepting = GestureHand.entries.associateWith { System.nanoTime() }.toMutableMap()
    private var enabledBefore = emptySet<GestureHand>()
    private var recordingMode: HandTraceMode? = null
    val noIntentRecording get() = recordingMode == HandTraceMode.NO_INTENT && traces?.state?.value?.active != null
    private val deadlines = mutableMapOf<HandGesture, Long>()
    private val mutable = MutableStateFlow(HandGestureDebugState())
    val state = mutable.asStateFlow()
    private var lastSample: ShellHandTracking.Sample? = null

    fun recordingAvailable(): Boolean = profiles.recording.value?.active != true && traces?.state?.value?.active == null
    fun startPersonal(hand: GestureHand, direction: GestureDirection) {
        if (!recordingAvailable() || profiles.state.value.getValue(hand).phase == GestureProfilePhase.LOADING) return
        resetHand(hand)
        profiles.begin(owner, hand, direction)
    }
    fun clearPersonal(hand: GestureHand, direction: GestureDirection) { profiles.clear(hand, direction) }
    fun setEnabled(hand: GestureHand, enabled: Boolean) { profiles.setEnabled(hand, enabled) }
    fun personalCueComposed(id: String) { profiles.cueComposed(id) }

    fun startTrace(direction: GestureDirection) {
        val store = traces ?: return
        if (!recordingAvailable()) return
        resetHand(GestureHand.RIGHT)
        if (store.start(owner, diagnosticInitial(), HandTraceTarget(GestureHand.RIGHT, direction))) connectTrace(HandTraceMode.GUIDED)
    }
    fun toggleNoIntentTrace() {
        val store = traces ?: return
        val active = store.state.value.let { s -> s.rounds.firstOrNull { it.number == s.active } }
        if (active?.mode == HandTraceMode.NO_INTENT) stopDiagnostic("no_intent_complete")
        else if (recordingAvailable() && store.startNoIntent(owner, diagnosticInitial())) connectTrace(HandTraceMode.NO_INTENT)
    }
    private fun diagnosticInitial(hand: GestureHand = GestureHand.RIGHT): Map<String, Any?> = recognizers.getValue(hand).traceState() + mapOf(
        "parameters" to recognizers.getValue(hand).parameters(),
        "enabled_hands" to profiles.state.value.filterValues { it.enabled }.keys.map { it.name },
        "hand_parameters" to GestureHand.entries.associate { it.name to recognizers.getValue(it).parameters() })
    private fun connectTrace(mode: HandTraceMode) {
        recordingMode = mode
        tracking.traceSink = { traces?.raw(owner, it) }
    }
    private fun stopDiagnostic(reason: String) {
        tracking.traceSink = null; recordingMode = null; traces?.finish(owner, reason)
    }
    fun cueComposed(number: Int) { traces?.cueComposed(owner, number) }
    fun attach(id: WindowId) { if (!noIntentRecording) stopDiagnostic("replaced"); windowId = id }
    fun detach(id: WindowId) { if (windowId == id) { if (!noIntentRecording) stopDiagnostic("closed"); windowId = null } }
    fun pause(reason: String = "paused") {
        if (reason in setOf("closed", "minimized", "parked", "replaced")) {
            if (!noIntentRecording) stopDiagnostic(reason)
            return
        }
        stopDiagnostic(reason); profiles.cancelRecording(owner)
        GestureHand.entries.forEach { resetHand(it) }
        deadlines.clear(); lastSample = null; enabledBefore = emptySet()
        mutable.value = HandGestureDebugState()
    }
    private fun resetHand(hand: GestureHand) {
        val profile = profiles.state.value.getValue(hand)
        val pinned = profiles.recordingModel(owner, hand)
        recognizers[hand] = HandSwipeRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS, pinned?.first ?: profile.model, hand = hand)
        applied[hand] = pinned?.second ?: profile.modelRevision; accepting[hand] = System.nanoTime()
        deadlines.keys.removeAll { it.hand == hand }
    }

    fun tick(now: Long, visible: Boolean, head: com.pico.spatial.tracking.hmd.HMDPose?, spatialManipulation: Boolean = false) {
        if (!visible && recordingMode == HandTraceMode.GUIDED) stopDiagnostic("hidden")
        if (recordingMode != null && traces?.state?.value?.active == null) { tracking.traceSink = null; recordingMode = null }
        val personal = profiles.recording.value?.takeIf { it.active }
        val diagnostic = traces?.state?.value?.let { s -> s.rounds.firstOrNull { it.number == s.active } }
        val settings = profiles.state.value
        val enabled = settings.filterValues { it.enabled }.keys
        for (hand in GestureHand.entries) {
            if ((hand in enabled) != (hand in enabledBefore)) resetHand(hand)
            val p = settings.getValue(hand)
            val pinned = personal?.hand == hand || diagnostic?.target?.hand == hand
            if (!pinned && applied[hand] != p.modelRevision && recognizers.getValue(hand).canChangeParameters()) {
                resetHand(hand)
                traces?.takeIf { it.state.value.active != null }?.record(owner, "parameter_change", now,
                    mapOf("hand" to hand.name, "revision" to p.modelRevision, "parameters" to recognizers.getValue(hand).parameters()))
            }
        }
        enabledBefore = enabled
        val sample = tracking.latest(now)
        val viewerRight = head?.rotation?.rotateVector(Vector3(1f, 0f, 0f))
        val length = viewerRight?.let { sqrt(it.x * it.x + it.z * it.z) } ?: 0f
        val axis = if (length > .001f) HandMotionPoint(viewerRight!!.x / length, 0f, viewerRight.z / length) else null
        val status = when {
            tracking.needsPermission() -> HandGestureStatus.PERMISSION
            tracking.support == DataProvider.SupportState.DEVICE_NOT_SUPPORTED -> HandGestureStatus.UNSUPPORTED
            sample == null || axis == null -> HandGestureStatus.WAITING
            sample.data.left == null && sample.data.right == null -> HandGestureStatus.WAITING
            else -> HandGestureStatus.TRACKING
        }
        val trace = traces?.takeIf { it.state.value.active != null }
        for (hand in GestureHand.entries) {
            val handTrace = trace?.takeIf { diagnostic?.target?.hand == hand || recordingMode == HandTraceMode.NO_INTENT }
            if (hand !in enabled && personal?.hand != hand && handTrace == null) continue
            val usable = sample?.takeIf { it.receivedAt > accepting.getValue(hand) }
            val pose = if (hand == GestureHand.RIGHT) usable?.data?.right else usable?.data?.left
            val point = handJointPoint(pose, HandJoint.Index.PALM)
            val orientation = usable?.let { HandPalmOrientation.from(pose) }
            val pinch = usable?.let { HandPinchObservation.from(it.data, hand) }
            val viewLocal = HandGestureView.relative(point, head)
            if (personal?.hand == hand) profiles.recordFrame(owner, now, usable?.receivedAt, point, axis,
                orientation?.tiltDegrees, pinch?.evidence, viewLocal)
            handTrace?.record(owner, if (hand == GestureHand.RIGHT) "frame" else "hand_frame", now, mapOf(
                "hand" to hand.name, "enabled" to (hand in enabled), "status" to status.name,
                "tracking" to tracking.status(), "sample_ns" to usable?.receivedAt,
                "palm" to point?.let { listOf(it.x, it.y, it.z) }, "viewer_right" to axis?.let { listOf(it.x, it.y, it.z) },
                "hand_view_local" to viewLocal?.let { listOf(it.x, it.y, it.z) },
                "inside_gesture_view" to if (viewLocal == null) null else HandGestureView.contains(viewLocal),
                "inside_horizontal_gesture_view" to if (viewLocal == null) null else HandGestureView.containsHorizontal(viewLocal, hand),
                "inside_horizontal_gesture_stroke_view" to if (viewLocal == null) null else HandGestureView.allowsHorizontalStroke(viewLocal, hand),
                "inside_gesture_stroke_view" to if (viewLocal == null) null else HandGestureView.allowsStroke(viewLocal),
                "new_sample" to (usable != null && usable !== lastSample), "spatial_manipulation_active" to spatialManipulation) +
                (orientation?.traceFields() ?: emptyMap()) + (pinch?.traceFields() ?: emptyMap()))
            if (usable == null || axis == null) {
                recognizers.getValue(hand).reset()
                handTrace?.record(owner, if (hand == GestureHand.RIGHT) "decision" else "hand_decision", now,
                    mapOf("hand" to hand.name, "reason" to if (usable == null) "no_fresh_sample" else "no_viewer_reference"))
                continue
            }
            if (usable === lastSample || hand !in enabled) continue
            val recognizer = recognizers.getValue(hand)
            val observer: ((Map<String, Any?>) -> Unit)? = handTrace?.let { store -> { decision ->
                store.record(owner, if (hand == GestureHand.RIGHT) "decision" else "hand_decision", now, decision + mapOf(
                    "hand" to hand.name, "sample_ns" to usable.receivedAt, "state" to recognizer.traceState(),
                    "palm_tilt_degrees" to orientation?.tiltDegrees)) } }
            recognizer.accept(point, usable.receivedAt, axis, observer, orientation?.tiltDegrees, pinch?.evidence, viewLocal)?.let { direction ->
                handTrace?.gesture(owner, direction, now, usable.receivedAt, hand)
                val gesture = HandGesture.entries.first { it.hand == hand && it.direction == direction }
                deadlines[gesture] = now + 500_000_000L
                onRecognized(gesture)
            }
        }
        lastSample = sample
        deadlines.entries.removeAll { now >= it.value || it.key.hand !in enabled }
        mutable.value = HandGestureDebugState(status, deadlines.keys.toSet(), enabled)
    }
}
