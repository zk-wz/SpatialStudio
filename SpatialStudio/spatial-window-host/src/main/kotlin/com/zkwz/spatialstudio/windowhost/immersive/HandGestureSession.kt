package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.pico.spatial.tracking.DataProvider
import com.pico.spatial.tracking.hand.HandJoint
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.sqrt

internal enum class HandGestureStatus { WAITING, TRACKING, PAUSED, PERMISSION, UNSUPPORTED }
internal data class HandGestureDebugState(
    val status: HandGestureStatus = HandGestureStatus.PAUSED,
    val navigationEnabled: Boolean = false,
    val litDirections: Set<GestureDirection> = emptySet(),
    val modelAvailable: Boolean = false,
    val recognitionActive: Boolean = false,
)

/** The Stage owns one causal right-hand recognizer and the existing recording subscription. */
internal class HandGestureSession(private val tracking: ShellHandTracking, val traces: HandGestureTraceStore?, val profiles: HandGestureProfiles, private val onRecognized: (GestureDirection) -> Unit) {
    private val owner = Any()
    var windowId: WindowId? = null; private set
    private var recordingMode: HandTraceMode? = null
    private val noIntentRecording get() = recordingMode == HandTraceMode.NO_INTENT && traces?.state?.value?.active != null
    private val mutable = MutableStateFlow(HandGestureDebugState())
    val state = mutable.asStateFlow()
    private var parameters = RightGestureParameters()
    private var classifier: RightGestureWeights? = null
    private var recognizer: RightHandGestureRecognizer? = null
    private var modelId: String? = null
    private val indicatorDeadlines = mutableMapOf<GestureDirection, Long>()
    private var activation = HandGestureActivation.INACTIVE
    private var lastSample: ShellHandTracking.Sample? = null
    private var lastPersonalId: String? = null
    fun prepare(weights: RightGestureWeights?) {
        classifier = weights
        parameters = profiles.state.value.parameters
        recognizer = weights?.let { RightHandGestureRecognizer(parameters, it) }
        modelId = weights?.id
        mutable.value = mutable.value.copy(modelAvailable = weights != null)
    }
    fun recordingAvailable() = profiles.recording.value?.active != true && traces?.state?.value?.active == null
    fun startPersonal(direction: GestureDirection) {
        if (!recordingAvailable() || profiles.state.value.phase == GestureProfilePhase.LOADING) return
        recognizer?.reset()
        indicatorDeadlines.clear()
        profiles.begin(owner, direction)
    }
    fun cancelPersonal() { profiles.cancelRecording(owner) }
    fun clearPersonal(direction: GestureDirection) { profiles.clear(direction) }
    fun personalCueComposed(id: String) { profiles.cueComposed(id) }
    fun startTrace(direction: GestureDirection) {
        val store = traces ?: return
        if (!recordingAvailable()) return
        recognizer?.reset()
        indicatorDeadlines.clear()
        if (store.start(owner, diagnosticInitial(), HandTraceTarget(direction))) connectTrace(HandTraceMode.GUIDED)
    }
    fun toggleNoIntentTrace() {
        val store = traces ?: return
        val active = store.state.value.let { s -> s.rounds.firstOrNull { it.number == s.active } }
        if (active?.mode == HandTraceMode.NO_INTENT) stopDiagnostic("no_intent_complete")
        else if (recordingAvailable() && store.startNoIntent(owner, diagnosticInitial())) {
            if (activation != HandGestureActivation.NAVIGATION) recognizer?.reset()
            connectTrace(HandTraceMode.NO_INTENT)
        }
    }
    private fun diagnosticInitial(): Map<String, Any?> = mapOf("model_available" to (modelId != null), "model_id" to modelId, "parameters" to parameters.traceFields(),
        "enabled" to (activation == HandGestureActivation.NAVIGATION), "tracking" to tracking.status())
    private fun connectTrace(mode: HandTraceMode) { recordingMode = mode; tracking.traceSink = { traces?.raw(owner, it) } }
    private fun stopDiagnostic(reason: String) { tracking.traceSink = null; recordingMode = null; traces?.finish(owner, reason) }
    fun cueComposed(number: Int) { traces?.cueComposed(owner, number) }
    fun attach(id: WindowId) { if (!noIntentRecording) stopDiagnostic("replaced"); windowId = id }
    fun detach(id: WindowId) { if (windowId == id) { if (!noIntentRecording) stopDiagnostic("closed"); windowId = null } }
    fun pause(reason: String = "paused") {
        if (reason in setOf("closed", "minimized", "parked", "replaced")) { if (!noIntentRecording) stopDiagnostic(reason); return }
        stopDiagnostic(reason)
        profiles.cancelRecording(owner)
        recognizer?.reset()
        indicatorDeadlines.clear()
        activation = HandGestureActivation.INACTIVE
        lastSample = null
        lastPersonalId = null
        mutable.value = HandGestureDebugState(modelAvailable = modelId != null)
    }
    fun tick(now: Long, debugVisible: Boolean, mode: ShellDesktopMode, head: com.pico.spatial.tracking.hmd.HMDPose?,
        spatialManipulation: Boolean = false, tutorialNavigation:Boolean=false) {
        if (!debugVisible && recordingMode == HandTraceMode.GUIDED) stopDiagnostic("hidden")
        if (recordingMode != null && traces?.state?.value?.active == null) { tracking.traceSink = null; recordingMode = null }
        val profile = profiles.state.value
        val requested = HandGestureActivation.resolve(mode, profile.enabled || tutorialNavigation, debugVisible)
        val personal = profiles.recording.value?.takeIf { it.active }
        val trace = traces?.takeIf { it.state.value.active != null }
        val missingPermission = (requested != HandGestureActivation.INACTIVE || personal != null || trace != null) &&
            tracking.needsPermission()
        val desired = if (missingPermission) HandGestureActivation.INACTIVE else requested
        val recalibrated = parameters != profile.parameters
        if (recalibrated) {
            parameters = profile.parameters
            recognizer = classifier?.let { RightHandGestureRecognizer(parameters, it) }
        }
        if (desired != activation || recalibrated) {
            recognizer?.reset()
            indicatorDeadlines.clear()
            lastSample = null
            activation = desired
        }
        val navigation = activation == HandGestureActivation.NAVIGATION
        val model = recognizer
        val running = model != null && activation != HandGestureActivation.INACTIVE
        // Report activation edges, not hand positions or every tracking sample.
        val permissionNeeded = missingPermission && requested != HandGestureActivation.INACTIVE
        if (navigation != mutable.value.navigationEnabled || running != mutable.value.recognitionActive ||
            permissionNeeded && mutable.value.status != HandGestureStatus.PERMISSION)
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "hand_gesture_activation",
                result = if (permissionNeeded) "permission_required" else activation.name.lowercase(),
                fields = tracking.status() + mapOf("mode" to mode.name, "enabled" to profile.enabled.toString(),
                    "model_available" to (model != null).toString(), "recognition_active" to running.toString()))
        if (!running && (!debugVisible || permissionNeeded) && personal == null && trace == null) {
            lastPersonalId = null
            publish(if (permissionNeeded) HandGestureStatus.PERMISSION else HandGestureStatus.PAUSED, navigation, running)
            return
        }
        val sample = tracking.latest(now)
        val viewerRight = head?.rotation?.rotateVector(Vector3(1f, 0f, 0f))
        val length = viewerRight?.let { sqrt(it.x * it.x + it.z * it.z) } ?: 0f
        val axis = if (length > .001f) HandMotionPoint(viewerRight!!.x / length, 0f, viewerRight.z / length) else null
        val status = when {
            missingPermission -> HandGestureStatus.PERMISSION
            tracking.support == DataProvider.SupportState.DEVICE_NOT_SUPPORTED -> HandGestureStatus.UNSUPPORTED
            sample?.data?.right == null || axis == null -> HandGestureStatus.WAITING
            else -> HandGestureStatus.TRACKING
        }
        val newSample = sample != null && sample !== lastSample
        val recognize = running && (newSample || sample == null && lastSample != null)
        val record = personal != null && (newSample || personal.id != lastPersonalId || sample?.data?.right == null || axis == null)
        if (recognize || record || trace != null) {
            val pose = sample?.data?.right
            val point = handJointPoint(pose, HandJoint.Index.PALM)
            val orientation = sample?.let { HandPalmOrientation.from(pose) }
            val fingers = if (record || recognize) GestureFingerExtensions.from(pose) else null
            val pinch = sample?.let { HandPinchObservation.from(it.data, fingers) }
            val viewLocal = HandGestureView.relative(point, head)
            if (record) profiles.recordFrame(owner, now, sample?.receivedAt, point, axis,
                orientation?.tiltDegrees, pinch?.evidence, viewLocal, fingers, spatialManipulation)
            trace?.record(owner, "frame", now, mapOf("hand" to "RIGHT", "enabled" to navigation,
                "status" to status.name, "tracking" to tracking.status(), "sample_ns" to sample?.receivedAt,
                "palm" to point?.let { listOf(it.x, it.y, it.z) }, "viewer_right" to axis?.let { listOf(it.x, it.y, it.z) },
                "hand_view_local" to viewLocal?.let { listOf(it.x, it.y, it.z) }, "new_sample" to newSample,
                "model_available" to (model != null), "recognition_enabled" to running, "spatial_manipulation_active" to spatialManipulation) +
                (orientation?.traceFields() ?: emptyMap()) + (pinch?.traceFields() ?: emptyMap()))
            if (recognize) {
                val frame = GestureMotionFrame(now, sample?.receivedAt ?: now, point, axis, orientation?.tiltDegrees,
                    pinch?.evidence, viewLocal, joints = null, manipulation = spatialManipulation, fingers = fingers)
                val observer: ((Map<String,Any?>)->Unit)? = trace?.let { store -> { fields ->
                    store.record(owner,"decision",now,fields + mapOf("sample_ns" to sample?.receivedAt)) } }
                model.accept(frame,observer)?.let { direction ->
                    trace?.gesture(owner,direction,now,frame.sampleNs)
                    indicatorDeadlines[direction] = now + INDICATOR_DURATION_NS
                    if (navigation) onRecognized(direction)
                }
            }
        }
        lastSample = sample
        lastPersonalId = personal?.id
        indicatorDeadlines.entries.removeAll { now >= it.value }
        publish(status, navigation, running)
    }

    private fun publish(status: HandGestureStatus, navigation: Boolean, running: Boolean) {
        val previous = mutable.value
        if (status != previous.status || navigation != previous.navigationEnabled || running != previous.recognitionActive ||
            indicatorDeadlines.keys != previous.litDirections)
            mutable.value = HandGestureDebugState(status, navigation, indicatorDeadlines.keys.toSet(), modelId != null, running)
    }

    private companion object {
        const val INDICATOR_DURATION_NS = 500_000_000L
    }
}
