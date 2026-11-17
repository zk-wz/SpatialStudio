package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.Component

internal enum class GestureProfilePhase { LOADING, READY, SAVING, CALIBRATING, FAILED }
internal data class GestureProfileState(val enabled: Boolean = false, val model: HandSwipeModel = HandSwipeModel(),
    val modelRevision: Long = 0, val sampleCounts: Map<GestureDirection, Int> = GestureDirection.entries.associateWith { 0 },
    val matchedCounts: Map<GestureDirection, Int>? = GestureDirection.entries.associateWith { 0 },
    val phase: GestureProfilePhase = GestureProfilePhase.LOADING, val unreadable: Set<GestureDirection> = emptySet())
internal enum class GestureRecordingPhase { PREPARING, PERFORMING, SAVING, COMPLETE, CANCELLED, FAILED }
internal data class GesturePersonalRecording(val id: String, val hand: GestureHand, val direction: GestureDirection,
    val phase: GestureRecordingPhase) {
    val active get() = phase == GestureRecordingPhase.PREPARING || phase == GestureRecordingPhase.PERFORMING
}

/** Application-owned local data. One IO actor serializes writes; CPU jobs can only submit versioned results. */
internal class HandGestureProfiles(context: Context) {
    private val directory = File(context.applicationContext.noBackupFilesDir, "hand-gesture-profiles")
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val mutable = MutableStateFlow(GestureHand.entries.associateWith { GestureProfileState() })
    val state = mutable.asStateFlow()
    private val recordingState = MutableStateFlow<GesturePersonalRecording?>(null)
    val recording = recordingState.asStateFlow()
    private val epochs = GestureHand.entries.associateWith { GestureDirection.entries.associateWith { AtomicLong() } }
    private class HandData {
        var enabled = false
        var model = HandSwipeModel()
        var modelRevision = 0L
        var revision = 0L
        var cases = emptyList<GestureTrainingCase>()
        var score: GestureCalibrationScore? = null
        var evaluationSeed: GestureCalibrationSeed? = null // Immutable memo, never a second source of configuration.
        val unreadable = mutableSetOf<GestureDirection>()
        var phase = GestureProfilePhase.LOADING
        var fit: Job? = null
    }
    private val data = GestureHand.entries.associateWith { HandData() }
    private var reference: GestureReferenceData? = null // Loaded once by the IO actor; never copied into personal files.
    private class Capture(val owner: Any, val state: GesturePersonalRecording, val epoch: Long, val started: Long,
        val model: HandSwipeModel, val parameterRevision: Long) {
        val frames = mutableListOf<GestureMotionFrame>()
        var cue: Long? = null
        var lastSample: Long? = null
        var wasMissing = false
        var timer: Job? = null
    }
    private var capture: Capture? = null // Main-owned; no high-frequency sample reaches Compose.

    init {
        io.launch {
            reference = try { GestureReferenceData.load() } catch (_: Exception) { null }
            for (hand in GestureHand.entries) load(hand)
            for (command in commands) command()
        }
    }

    fun setEnabled(hand: GestureHand, enabled: Boolean) {
        commands.trySend {
            val d = data.getValue(hand); d.enabled = enabled
            try { saveMetadata(hand); publish(hand) }
            catch (_: Exception) { d.phase = GestureProfilePhase.FAILED; publish(hand) }
        }
    }

    fun clear(hand: GestureHand, direction: GestureDirection) {
        if (capture?.state?.let { it.hand == hand && it.direction == direction } == true) cancelRecording(capture!!.owner)
        recordingState.value?.takeIf { it.hand == hand && it.direction == direction && it.phase == GestureRecordingPhase.SAVING }
            ?.let { recordingState.value = it.copy(phase = GestureRecordingPhase.CANCELLED) }
        val epoch = epochs.getValue(hand).getValue(direction).incrementAndGet()
        commands.trySend {
            val d = data.getValue(hand)
            d.fit?.cancel(); d.revision++; d.phase = GestureProfilePhase.SAVING; publish(hand)
            try {
                write(groupFile(hand, direction), JSONObject().put("epoch", epoch).put("cases", JSONArray()))
                d.cases = d.cases.filterNot { it.direction == direction }; d.unreadable.remove(direction)
                d.model = reference?.defaultModel ?: HandSwipeModel(); d.modelRevision++; d.score = null; d.evaluationSeed = null
                d.phase = GestureProfilePhase.CALIBRATING
                try { saveMetadata(hand) } catch (_: Exception) { d.phase = GestureProfilePhase.FAILED }
                publish(hand); calibrate(hand)
            } catch (_: Exception) { d.phase = GestureProfilePhase.FAILED; publish(hand) }
        }
    }

    fun begin(owner: Any, hand: GestureHand, direction: GestureDirection): Boolean {
        if (capture != null) return false
        val profile = state.value.getValue(hand)
        val value = Capture(owner, GesturePersonalRecording(UUID.randomUUID().toString(), hand, direction,
            GestureRecordingPhase.PREPARING), epochs.getValue(hand).getValue(direction).get(), System.nanoTime(),
            profile.model, profile.modelRevision)
        capture = value; recordingState.value = value.state
        value.timer = main.launch {
            delay(2_000)
            if (capture === value) recordingState.value = value.state.copy(phase = GestureRecordingPhase.PERFORMING)
        }
        return true
    }

    fun cueComposed(id: String) {
        val value = capture?.takeIf { it.state.id == id && it.cue == null } ?: return
        if (recordingState.value?.phase != GestureRecordingPhase.PERFORMING) return
        value.cue = System.nanoTime() - value.started
        value.timer = main.launch {
            delay(3_000)
            if (capture === value) complete(value)
        }
    }

    fun recordFrame(owner: Any, observed: Long, sampleAt: Long?, point: HandMotionPoint?, axis: HandMotionPoint?,
        tilt: Float?, pinch: HandPinchEvidence?, viewLocal: HandMotionPoint?) {
        val value = capture?.takeIf { it.owner === owner } ?: return
        val at = observed - value.started
        if (value.cue?.let { at > it + 3_000_000_000L } == true) return
        val missing = point == null || axis == null || sampleAt == null
        if (missing && value.wasMissing || !missing && sampleAt == value.lastSample) return
        value.frames.add(GestureMotionFrame(at, (sampleAt ?: observed) - value.started,
            point, axis, tilt, pinch, viewLocal))
        value.lastSample = sampleAt; value.wasMissing = missing
    }

    fun cancelRecording(owner: Any) {
        val value = capture?.takeIf { it.owner === owner } ?: return
        capture = null; value.timer?.cancel()
        recordingState.value = value.state.copy(phase = GestureRecordingPhase.CANCELLED)
    }
    fun recordingModel(owner: Any, hand: GestureHand): Pair<HandSwipeModel, Long>? =
        capture?.takeIf { it.owner === owner && it.state.hand == hand }?.let { it.model to it.parameterRevision }

    private fun complete(value: Capture) {
        capture = null
        recordingState.value = value.state.copy(phase = GestureRecordingPhase.SAVING)
        val sample = GestureTrainingCase(value.state.id, value.state.direction, value.cue!!,
            value.cue!! + 3_000_000_000L, value.frames.toList(), value.model, value.parameterRevision, hand = value.state.hand)
        commands.trySend {
            val hand = value.state.hand; val direction = value.state.direction; val d = data.getValue(hand)
            if (epochs.getValue(hand).getValue(direction).get() != value.epoch) {
                recordingFinished(value, GestureRecordingPhase.CANCELLED); return@trySend
            }
            d.phase = GestureProfilePhase.SAVING; publish(hand)
            try {
                // A failed read cannot be silently overwritten by a new sample. Explicit clear owns that scope.
                if (direction in d.unreadable) throw IOException("unreadable gesture group")
                val next = d.cases + sample
                writeGroup(hand, direction, value.epoch, next.filter { it.direction == direction })
                d.fit?.cancel(); d.cases = next; d.revision++; d.score = null
                d.phase = GestureProfilePhase.CALIBRATING
                try { saveMetadata(hand) } catch (_: Exception) { d.phase = GestureProfilePhase.FAILED }
                publish(hand)
                recordingFinished(value, GestureRecordingPhase.COMPLETE); calibrate(hand)
            } catch (_: Exception) {
                d.phase = GestureProfilePhase.FAILED; publish(hand)
                recordingFinished(value, GestureRecordingPhase.FAILED)
            }
        }
    }

    private suspend fun recordingFinished(value: Capture, phase: GestureRecordingPhase) = withContext(Dispatchers.Main.immediate) {
        if (recordingState.value?.let { it.id == value.state.id && it.phase == GestureRecordingPhase.SAVING } == true)
            recordingState.value = value.state.copy(phase = phase)
    }

    private fun calibrate(hand: GestureHand) {
        val d = data.getValue(hand)
        val bank = reference
        if (bank == null) { d.phase = GestureProfilePhase.FAILED; publish(hand); return }
        d.fit?.cancel()
        val revision = d.revision; val personal = d.cases; val cases = bank.trainingCases(personal)
        val prior = d.model; val seed = d.evaluationSeed
        d.phase = GestureProfilePhase.CALIBRATING; publish(hand)
        d.fit = io.launch(Dispatchers.Default) {
            val worker = currentCoroutineContext()[Job]
            val started = System.nanoTime()
            var submitted = false
            var failure = "incomplete"
            try {
                StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "hand_gesture_calibration", result = "started",
                    fields = mapOf("hand" to hand.name, "revision" to revision, "cases" to cases.size).mapValues { it.value.toString() })
                val result = HandGestureCalibrator.fit(cases, prior, seed, baseline = bank.defaultModel)
                commands.send {
                    if (d.revision == revision && d.fit === worker) {
                        d.model = result.model; d.modelRevision++; d.score = result.score.forCases(personal)
                        d.evaluationSeed = GestureCalibrationSeed(result.model, result.score.evaluations)
                        d.phase = if (d.unreadable.isEmpty()) GestureProfilePhase.READY else GestureProfilePhase.FAILED
                        try { saveMetadata(hand) } catch (_: Exception) { d.phase = GestureProfilePhase.FAILED }
                        publish(hand)
                        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "hand_gesture_calibration", result = "completed",
                            fields = mapOf("hand" to hand.name, "revision" to revision, "cases" to cases.size,
                                "matched" to d.score!!.matchedIds.size, "reference_revision" to bank.revision,
                                "view_false_triggers" to result.score.viewFalseTriggers,
                                "legacy_false_triggers" to result.score.legacyFalseTriggers, "elapsed_ms" to (System.nanoTime() - started) / 1_000_000,
                                "budget_reached" to result.budgetReached, "comparisons" to result.comparisons,
                                "reused_cases" to result.reusedCases).mapValues { it.value.toString() })
                    }
                }
                submitted = true
            } catch (_: CancellationException) { failure = "cancelled" }
            catch (e: Exception) { failure = e.javaClass.simpleName }
            finally {
                if (!submitted) commands.trySend {
                    if (d.revision == revision && d.fit === worker && d.phase == GestureProfilePhase.CALIBRATING) {
                        d.phase = GestureProfilePhase.FAILED; publish(hand)
                        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "hand_gesture_calibration", result = "failed",
                            fields = mapOf("hand" to hand.name, "revision" to revision, "failure" to failure,
                                "elapsed_ms" to (System.nanoTime() - started) / 1_000_000).mapValues { it.value.toString() })
                    }
                }
            }
        }
    }

    private fun publish(hand: GestureHand) {
        val d = data.getValue(hand)
        mutable.value = mutable.value + (hand to GestureProfileState(d.enabled, d.model, d.modelRevision,
            GestureDirection.entries.associateWith { direction -> d.cases.count { it.direction == direction } },
            d.score?.matchedCounts, d.phase, d.unreadable.toSet()))
    }

    private fun groupFile(hand: GestureHand, direction: GestureDirection) = File(directory, "${hand.name}-${direction.name}.json")
    private fun metadataFile(hand: GestureHand) = File(directory, "${hand.name}-settings.json")
    private fun write(file: File, json: JSONObject) {
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("gesture directory unavailable")
        val atomic = AtomicFile(file); val stream = atomic.startWrite()
        try { stream.write(json.toString().toByteArray(Charsets.UTF_8)); atomic.finishWrite(stream) }
        catch (e: Exception) { atomic.failWrite(stream); throw e }
    }
    private fun read(file: File): JSONObject? = if (!file.exists() && !File(file.path + ".bak").exists()) null
        else JSONObject(AtomicFile(file).openRead().bufferedReader().use { it.readText() })
    private fun writeGroup(hand: GestureHand, direction: GestureDirection, epoch: Long, cases: List<GestureTrainingCase>) =
        write(groupFile(hand, direction), JSONObject().put("epoch", epoch).put("cases", JSONArray().apply {
            cases.forEach { put(GestureProfileCodec.caseJson(it)) }
        }))
    private fun saveMetadata(hand: GestureHand) {
        val d = data.getValue(hand)
        write(metadataFile(hand), JSONObject().put("schema", 1).put("model_id", HandSwipeModel.ID)
            .put("enabled", d.enabled).put("model_revision", d.modelRevision).put("model", GestureProfileCodec.modelJson(d.model))
            .put("reference_revision", reference?.revision ?: -1)
            .put("calibration_version", HandGestureCalibrator.VERSION).put("calibrated", d.score != null)
            .put("case_ids", JSONArray(d.cases.map { it.id })).put("matched_ids", JSONArray(d.score?.matchedIds?.toList() ?: emptyList<String>())))
    }
    private fun load(hand: GestureHand) {
        val d = data.getValue(hand)
        d.model = reference?.defaultModel ?: HandSwipeModel()
        for (direction in GestureDirection.entries) {
            try {
                val json = read(groupFile(hand, direction)) ?: continue
                epochs.getValue(hand).getValue(direction).set(json.getLong("epoch"))
                val cases = json.getJSONArray("cases")
                d.cases = d.cases + (0 until cases.length()).map { GestureProfileCodec.readCase(cases.getJSONObject(it)).copy(hand = hand) }
            } catch (_: Exception) { d.unreadable.add(direction) }
        }
        try {
            val json = read(metadataFile(hand))
            if (json != null) {
                d.enabled = json.getBoolean("enabled"); d.modelRevision = json.getLong("model_revision")
                if (json.getString("model_id") in listOf(HandSwipeModel.ID, "four-direction-trajectory-v13", "four-direction-trajectory-v12", "four-direction-trajectory-v11", "four-direction-trajectory-v10", "four-direction-trajectory-v9", "four-direction-trajectory-v8", "four-direction-trajectory-v7", "four-direction-trajectory-v6", "upright-pinch-trajectory-v5"))
                    d.model = GestureProfileCodec.readModel(json.getJSONArray("model"))
                if (json.getString("model_id") == HandSwipeModel.ID && d.unreadable.isEmpty() && json.optBoolean("calibrated") &&
                    json.optInt("calibration_version") == HandGestureCalibrator.VERSION &&
                    reference?.revision == json.optInt("reference_revision", -1)) {
                    val saved = json.getJSONArray("case_ids")
                    val ids = (0 until saved.length()).map { saved.getString(it) }.toSet()
                    if (ids == d.cases.map { it.id }.toSet()) {
                        val matches = json.getJSONArray("matched_ids")
                        val matchedIds = (0 until matches.length()).map { matches.getString(it) }.toSet().intersect(ids)
                        d.score = GestureCalibrationScore(matchedIds, 0, GestureDirection.entries.associateWith { direction ->
                            d.cases.count { it.direction == direction && it.id in matchedIds } })
                    }
                }
            }
        } catch (_: Exception) { d.phase = GestureProfilePhase.FAILED }
        // Recompute from actual files after a crash or APK change; never trust stale saved counters.
        if (d.score != null && reference != null) { d.phase = GestureProfilePhase.READY; publish(hand) }
        else calibrate(hand)
    }
}

internal object GestureProfileCodec {
    private fun point(p: HandMotionPoint?): Any = p?.let { JSONArray(listOf(it.x, it.y, it.z)) } ?: JSONObject.NULL
    private fun readPoint(a: JSONArray, i: Int): HandMotionPoint? = if (a.isNull(i)) null else a.getJSONArray(i).let {
        HandMotionPoint(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat()) }
    private fun float(a: JSONArray, i: Int): Float? = if (a.isNull(i)) null else a.getDouble(i).toFloat()
    fun caseJson(c: GestureTrainingCase) = JSONObject().put("id", c.id).put("direction", c.direction?.name ?: JSONObject.NULL)
        .put("view_required", c.viewRequired).put("hand", c.hand.name)
        .put("model_id", c.recordedModelId).put("recorded_model", modelJson(c.recordedModel)).put("parameter_revision", c.parameterRevision)
        .put("cue_ns", c.cueNs).put("end_ns", c.endNs).put("frames", JSONArray().apply {
            c.frames.forEach { f -> put(JSONArray().put(f.observedNs).put(f.sampleNs).put(point(f.point)).put(point(f.right))
                .put(f.tilt ?: JSONObject.NULL).put(f.pinch?.strength ?: JSONObject.NULL).put(f.pinch?.separationRatio ?: JSONObject.NULL)
                .put(f.pinch?.fingerExtension ?: JSONObject.NULL).put(point(f.viewLocal))) }
        })
    fun readCase(j: JSONObject): GestureTrainingCase = decodeCase(j, GestureDirection.valueOf(j.getString("direction")))
    fun readReferenceCase(j: JSONObject): GestureTrainingCase = decodeCase(j,
        if (j.isNull("direction")) null else GestureDirection.valueOf(j.getString("direction")), reference = true)
    private fun decodeCase(j: JSONObject, direction: GestureDirection?, reference: Boolean = false): GestureTrainingCase {
        val frames = j.getJSONArray("frames")
        return GestureTrainingCase(j.getString("id"), direction, j.getLong("cue_ns"),
            j.getLong("end_ns"), (0 until frames.length()).map { frames.getJSONArray(it).let { a ->
                GestureMotionFrame(a.getLong(0), a.getLong(1), readPoint(a, 2), readPoint(a, 3), float(a, 4),
                    HandPinchEvidence(float(a, 5), float(a, 6), float(a, 7)), readPoint(a, 8)) } }, if (reference && j.getJSONArray("recorded_model").length() == 0) HandSwipeModel()
                else readModel(j.getJSONArray("recorded_model")), j.getLong("parameter_revision"),
            j.optString("model_id", "unknown"), j.optBoolean("view_required", false), GestureHand.valueOf(j.optString("hand", "RIGHT")))
    }
    fun modelJson(m: HandSwipeModel) = JSONArray(listOf(m.travelM, m.directionRatio, m.uprightEnterDegrees,
        m.uprightExitDegrees, m.straightness, m.shortTravelM, m.shortSpeedMps, m.shortDirectionRatio,
        m.pinchEnterStrength, m.pinchExitStrength, m.pinchCloseRatio, m.pinchOpenRatio,
        m.verticalTravelM, m.verticalSpeedMps, m.verticalTiltDegrees, m.verticalDirectionRatio, m.verticalReleaseStrength,
        m.downTravelM, m.downSpeedMps, m.downTiltDegrees, m.shortUpTravelM, m.shortUpSpeedMps))
    fun readModel(a: JSONArray) = HandSwipeModel(a.getDouble(0).toFloat(), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(),
        a.getDouble(3).toFloat(), a.getDouble(4).toFloat(), a.getDouble(5).toFloat(), a.getDouble(6).toFloat(),
        a.getDouble(7).toFloat(), a.getDouble(8).toFloat(), a.getDouble(9).toFloat(), a.getDouble(10).toFloat(), a.getDouble(11).toFloat(),
        a.optDouble(12, HandSwipeModel().verticalTravelM.toDouble()).toFloat(),
        a.optDouble(13, HandSwipeModel().verticalSpeedMps.toDouble()).toFloat(),
        a.optDouble(14, HandSwipeModel().verticalTiltDegrees.toDouble()).toFloat(),
        a.optDouble(15, HandSwipeModel().verticalDirectionRatio.toDouble()).toFloat(),
        a.optDouble(16, HandSwipeModel().verticalReleaseStrength.toDouble()).toFloat(),
        a.optDouble(17, HandSwipeModel().downTravelM.toDouble()).toFloat(),
        a.optDouble(18, HandSwipeModel().downSpeedMps.toDouble()).toFloat(),
        a.optDouble(19, HandSwipeModel().downTiltDegrees.toDouble()).toFloat(),
        a.optDouble(20, HandSwipeModel().shortUpTravelM.toDouble()).toFloat(),
        a.optDouble(21, HandSwipeModel().shortUpSpeedMps.toDouble()).toFloat())
}
