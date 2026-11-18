package com.zkwz.spatialstudio.windowhost

import android.content.Context
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class GestureProfilePhase { LOADING, READY, SAVING, FAILED }
internal data class GestureProfileState(val enabled: Boolean = true,
    val sampleCounts: Map<GestureDirection, Int> = GestureDirection.entries.associateWith { 0 },
    val phase: GestureProfilePhase = GestureProfilePhase.LOADING, val unreadable: Set<GestureDirection> = emptySet(),
    val matchedCounts: Map<GestureDirection, Int> = emptyMap(), val matchUnavailable: Set<GestureDirection> = emptySet(),
    val parameters: RightGestureParameters = RightGestureParameters())
internal enum class GestureRecordingPhase { PREPARING, PERFORMING, SAVING, COMPLETE, CANCELLED, FAILED }
internal data class GesturePersonalRecording(val id: String, val direction: GestureDirection, val phase: GestureRecordingPhase) {
    val active get() = phase == GestureRecordingPhase.PREPARING || phase == GestureRecordingPhase.PERFORMING
}

/** Right-hand collection only. Keeps the new recording generation; diagnostics never become personal samples implicitly. */
internal class HandGestureProfiles(context: Context) {
    private val app = context.applicationContext
    private val directory = File(app.noBackupFilesDir, "${HandGestureCapture.DIRECTORY}/profiles")
    private val archive = HandGestureArchive(directory)
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val scoring = Dispatchers.IO.limitedParallelism(1)
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val commands = Channel<suspend () -> Unit>(Channel.UNLIMITED)
    private val mutable = MutableStateFlow(GestureProfileState())
    val state = mutable.asStateFlow()
    private val recordingState = MutableStateFlow<GesturePersonalRecording?>(null)
    val recording = recordingState.asStateFlow()
    private val epochs = GestureDirection.entries.associateWith { AtomicLong() }
    private var enabled = mutable.value.enabled
    private val storedEpochs = GestureDirection.entries.associateWith { 0L }.toMutableMap()
    private val counts = GestureDirection.entries.associateWith { 0 }.toMutableMap()
    // Archive commands own the published counts and worker identities.
    private val matchScores = mutableMapOf<GestureDirection, IntArray>()
    private val matchUnavailable = mutableSetOf<GestureDirection>()
    private val matchJobs = mutableMapOf<GestureDirection, Job>()
    private val matchObservers = mutableSetOf<Any>()
    private var classifier: RightGestureWeights? = null
    private var calibration = RightGestureCalibration.uncalibrated
    private var candidate = 0
    private var activeModelId: String? = null
    private val prepared = CompletableDeferred<RightGestureWeights?>()
    private val unreadable = mutableSetOf<GestureDirection>()
    private var phase = GestureProfilePhase.LOADING
    private class Capture(val owner: Any, val state: GesturePersonalRecording, val epoch: Long, val started: Long) {
        val frames = mutableListOf<GestureMotionFrame>()
        var cue: Long? = null; var lastSample: Long? = null; var wasMissing = false; var timer: Job? = null
    }
    private var capture: Capture? = null
    private val archiveJob = io.launch(start = CoroutineStart.LAZY) {
        // Previously authorized retirement of the older left/right storage generation.
        for (name in listOf("hand-gesture-profiles", "hand-gesture-traces")) {
            val legacy = File(app.noBackupFilesDir, name)
            if (legacy.exists() && !legacy.deleteRecursively()) phase = GestureProfilePhase.FAILED
        }
        val weights = ModelRenderTrace.section("ss.gesture.weights") {
            try { RightGestureWeights.trained } catch (_: IOException) { null }
        }
        classifier = weights
        if (weights != null) calibration = try { RightGestureCalibration.bundled(weights) }
        catch (_: IOException) { RightGestureCalibration.uncalibrated }
        catch (_: org.json.JSONException) { RightGestureCalibration.uncalibrated }
        ModelRenderTrace.section("ss.gesture.profile_index") { load() }
        prepared.complete(weights)
        for (command in commands) command()
    }

    suspend fun prepareForEntry(): RightGestureWeights? {
        archiveJob.start()
        return prepared.await().also { activeModelId = it?.id }
    }

    fun setEnabled(value: Boolean) { commands.trySend {
        enabled = value
        try { archive.saveSettings(enabled); publish() } catch (_: Exception) { phase = GestureProfilePhase.FAILED; publish() }
    } }

    fun observeMatches(observer: Any, visible: Boolean) { commands.trySend {
        if (visible) {
            matchObservers.add(observer)
            for (direction in GestureDirection.entries) {
                if (direction !in matchScores && direction !in matchJobs) updateMatches(direction)
            }
        } else {
            matchObservers.remove(observer)
            if (matchObservers.isEmpty()) {
                matchJobs.values.forEach { it.cancel() }
                matchJobs.clear()
            }
        }
        publish()
    } }

    private fun matchKey(direction: GestureDirection, weights: RightGestureWeights): String =
        archive.matchKey(direction, HandGestureArchive.Group(storedEpochs.getValue(direction), counts.getValue(direction)),
            "${calibration.cacheVersion}:${weights.id}:${RightGestureCalibration.candidates}")

    private fun updateMatches(direction: GestureDirection, added: GestureRecordedCase? = null, previous: IntArray? = null) {
        matchJobs.remove(direction)?.cancel()
        matchUnavailable.remove(direction)
        val count = counts.getValue(direction)
        if (count == 0 || direction in unreadable || matchObservers.isEmpty()) return
        val weights = classifier
        if (weights == null) {
            matchUnavailable.add(direction)
            return
        }
        val epoch = storedEpochs.getValue(direction)
        val key = matchKey(direction, weights)
        archive.readMatches(direction, key)?.let { matchScores[direction] = it; return }
        matchJobs[direction] = io.launch(scoring) {
            val job = coroutineContext.job
            val result = try {
                val scores = previous?.copyOf() ?: IntArray(RightGestureCalibration.candidates.size)
                fun assess(sample: GestureRecordedCase) {
                    val matched = RightGestureCalibration.evaluate(sample, weights)
                    for (i in scores.indices) scores[i] += matched[i]
                }
                if (added != null && previous != null) assess(added)
                else archive.visitCases(direction, epoch) { sample ->
                    ensureActive()
                    assess(sample)
                    yield()
                }
                scores
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { null }
            commands.trySend {
                if (matchJobs[direction] !== job) return@trySend
                matchJobs.remove(direction)
                if (result == null) matchUnavailable.add(direction)
                else {
                    matchScores[direction] = result
                    try { archive.saveMatches(direction, key, result) } catch (_: IOException) { }
                }
                publish()
            }
        }
    }

    fun clear(direction: GestureDirection) {
        capture?.takeIf { it.state.direction == direction }?.let { cancelRecording(it.owner) }
        recordingState.value?.takeIf { it.direction == direction && it.phase == GestureRecordingPhase.SAVING }
            ?.let { recordingState.value = it.copy(phase = GestureRecordingPhase.CANCELLED) }
        val epoch = epochs.getValue(direction).incrementAndGet()
        commands.trySend {
            phase = GestureProfilePhase.SAVING; publish()
            try {
                archive.clear(direction, epoch)
                storedEpochs[direction] = epoch
                counts[direction] = 0
                matchScores.remove(direction)
                matchUnavailable.remove(direction)
                matchJobs.remove(direction)?.cancel()
                unreadable.remove(direction)
                archive.removeOldRecordings(direction, epoch)
                phase = if (unreadable.isEmpty()) GestureProfilePhase.READY else GestureProfilePhase.FAILED
                publish()
            } catch (_: Exception) { phase = GestureProfilePhase.FAILED; publish() }
        }
    }
    fun begin(owner: Any, direction: GestureDirection): Boolean {
        if (capture != null) return false
        val value = Capture(owner, GesturePersonalRecording(UUID.randomUUID().toString(), direction, GestureRecordingPhase.PREPARING),
            epochs.getValue(direction).get(), System.nanoTime())
        capture = value; recordingState.value = value.state
        value.timer = main.launch { delay(2_000)
            if (capture === value) recordingState.value = value.state.copy(phase = GestureRecordingPhase.PERFORMING) }
        return true
    }
    fun cueComposed(id: String) {
        val value = capture?.takeIf { it.state.id == id && it.cue == null } ?: return
        if (recordingState.value?.phase != GestureRecordingPhase.PERFORMING) return
        value.cue = System.nanoTime() - value.started
        value.timer = main.launch { delay(3_000); if (capture === value) complete(value) }
    }
    fun recordFrame(owner: Any, observed: Long, sampleAt: Long?, point: HandMotionPoint?, axis: HandMotionPoint?,
        tilt: Float?, pinch: HandPinchEvidence?, viewLocal: HandMotionPoint?, fingers: GestureFingerExtensions?, manipulation: Boolean) {
        val value = capture?.takeIf { it.owner === owner } ?: return
        val at = observed - value.started
        if (value.cue?.let { at > it + 3_000_000_000L } == true) return
        val missing = point == null || axis == null || sampleAt == null
        if (missing && value.wasMissing || !missing && sampleAt == value.lastSample) return
        value.frames.add(GestureMotionFrame(at, (sampleAt ?: observed) - value.started, point, axis, tilt, pinch, viewLocal, null, manipulation, fingers))
        value.lastSample = sampleAt; value.wasMissing = missing
    }
    fun cancelRecording(owner: Any) {
        val value = capture?.takeIf { it.owner === owner } ?: return
        capture = null; value.timer?.cancel(); recordingState.value = value.state.copy(phase = GestureRecordingPhase.CANCELLED)
    }
    private fun complete(value: Capture) {
        capture = null; recordingState.value = value.state.copy(phase = GestureRecordingPhase.SAVING)
        val sample = GestureRecordedCase(value.state.id, value.state.direction, value.cue!!,
            value.cue!! + 3_000_000_000L, value.frames.toList(), activeModelId)
        commands.trySend {
            val direction = value.state.direction
            if (epochs.getValue(direction).get() != value.epoch) {
                recordingFinished(value, GestureRecordingPhase.CANCELLED); return@trySend }
            phase = GestureProfilePhase.SAVING; publish()
            try {
                // Preserve the existing failed-read rule: only explicit clear can replace an unreadable group.
                if (direction in unreadable) throw IOException("unreadable gesture group")
                archive.append(direction, storedEpochs.getValue(direction), sample)
                counts[direction] = counts.getValue(direction) + 1
                val previous = matchScores.remove(direction) ?: if (counts.getValue(direction) == 1)
                    IntArray(RightGestureCalibration.candidates.size) else null
                updateMatches(direction, sample, previous)
                phase = if (unreadable.isEmpty()) GestureProfilePhase.READY else GestureProfilePhase.FAILED
                publish(); recordingFinished(value, GestureRecordingPhase.COMPLETE)
            } catch (_: Exception) { phase = GestureProfilePhase.FAILED; publish(); recordingFinished(value, GestureRecordingPhase.FAILED) }
        }
    }
    private suspend fun recordingFinished(value: Capture, phase: GestureRecordingPhase) = withContext(Dispatchers.Main.immediate) {
        if (recordingState.value?.let { it.id == value.state.id && it.phase == GestureRecordingPhase.SAVING } == true)
            recordingState.value = value.state.copy(phase = phase)
    }
    private fun publish() {
        if (unreadable.isEmpty() && counts.all { (direction, count) -> count == 0 || direction in matchScores })
            candidate = calibration.select(matchScores.values)
        mutable.value = GestureProfileState(enabled, counts.toMap(), phase, unreadable.toSet(),
            matchScores.mapValues { it.value[candidate] }, matchUnavailable.toSet(), RightGestureCalibration.candidates[candidate])
    }
    private fun load() {
        for (direction in GestureDirection.entries) {
            try {
                val group = archive.readGroup(direction)
                epochs.getValue(direction).set(group.epoch)
                storedEpochs[direction] = group.epoch
                counts[direction] = group.count
                if (group.count > 0) classifier?.let { weights ->
                    archive.readMatches(direction, matchKey(direction, weights))?.let { matchScores[direction] = it }
                }
            } catch (_: Exception) { unreadable.add(direction) }
        }
        try { archive.readSettings()?.let { enabled = it.getBoolean("enabled") } }
        catch (_: Exception) { enabled = false; phase = GestureProfilePhase.FAILED }
        if (phase != GestureProfilePhase.FAILED) phase = if (unreadable.isEmpty()) GestureProfilePhase.READY else GestureProfilePhase.FAILED
        publish()
    }
}
