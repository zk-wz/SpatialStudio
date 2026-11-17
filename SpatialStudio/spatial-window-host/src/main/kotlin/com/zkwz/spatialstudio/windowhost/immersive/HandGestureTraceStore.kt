package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.pico.spatial.tracking.hand.HandJoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

internal enum class HandTracePhase { PREPARING, PERFORMING, RECORDING, SAVING, SAVED, FAILED }
internal enum class HandTraceMode { GUIDED, NO_INTENT }
internal data class HandTraceTarget(val hand: GestureHand, val direction: GestureDirection)
internal data class HandTraceRound(val number: Int, val phase: HandTracePhase,
    val target: HandTraceTarget? = null, val detected: List<HandGesture> = emptyList(),
    val endReason: String? = null, val mode: HandTraceMode = HandTraceMode.GUIDED)
internal data class HandTraceState(val batch: String, val active: Int? = null,
    val rounds: List<HandTraceRound> = emptyList())

/** Application-owned, explicitly armed diagnostic capture. No ordinary logger receives these rows. */
internal class HandGestureTraceStore(context: Context) {
    private val app = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val batch = UUID.randomUUID().toString()
    private val mutable = MutableStateFlow(HandTraceState(batch.take(8)))
    val state = mutable.asStateFlow()
    private class Capture(val owner: Any, val number: Int, val started: Long, val target: HandTraceTarget?, val mode: HandTraceMode,
        val rows: Channel<Map<String, Any?>>) {
        var cueAt: Long? = null
        var timer: Job? = null
    }
    private var capture: Capture? = null
    private var nextNumber = 0
    fun start(owner: Any, initial: Map<String, Any?>, target: HandTraceTarget): Boolean =
        startCapture(owner, initial, HandTraceMode.GUIDED, target)
    fun startNoIntent(owner: Any, initial: Map<String, Any?>): Boolean =
        startCapture(owner, initial, HandTraceMode.NO_INTENT, null)

    @Synchronized private fun startCapture(owner: Any, initial: Map<String, Any?>, mode: HandTraceMode,
        target: HandTraceTarget?): Boolean {
        if (capture != null) return false
        val number = ++nextNumber
        val guided = mode == HandTraceMode.GUIDED
        val vertical = target?.direction?.vertical == true
        val value = Capture(owner, number, java.lang.System.nanoTime(), target, mode, Channel(Channel.UNLIMITED))
        capture = value
        mutable.value = mutable.value.copy(active = value.number,
            rounds = mutable.value.rounds + HandTraceRound(value.number,
                if (guided) HandTracePhase.PREPARING else HandTracePhase.RECORDING, target, mode = mode))
        value.rows.trySend(mapOf("kind" to "header", "schema" to 14, "batch" to batch, "view_required" to true,
            "view_policy" to "right_horizontal_central_crossing",
            "round" to value.number, "started_ns" to value.started, "started_utc_ms" to System.currentTimeMillis(),
            "hand" to (target?.hand?.name ?: "BOTH"), "algorithm" to HandSwipeModel.ID, "mode" to mode.name,
            "protocol" to when { vertical -> "vertical-capture-v1"; guided -> "direction-cue-v1"; else -> "no-intent-v1" },
            "purpose" to if (vertical) "vertical_recognition_trial" else "horizontal_recognition",
            "target_model_available" to true, "world_up" to listOf(0f, 1f, 0f),
            "joint_coordinates" to "tracking_global_m", "joint_rotation_order" to "xyzw",
            "expected" to (target?.direction?.name ?: "NONE"), "target_source" to if (guided) "button" else "no_intent",
            "prepare_ns" to if (guided) PREPARE_MS * 1_000_000L else null,
            "action_ns" to if (guided) ACTION_MS * 1_000_000L else null, "recognizer_reset" to (guided && !vertical),
            "parameters" to initial["parameters"], "enabled_hands" to initial["enabled_hands"],
            "hand_parameters" to initial["hand_parameters"], "initial" to initial))
        scope.launch { write(value) }
        if (guided) value.timer = scope.launch {
            delay(PREPARE_MS)
            synchronized(this@HandGestureTraceStore) {
                if (capture === value) {
                    record(owner, "cue_requested", java.lang.System.nanoTime(), mapOf("expected" to target?.direction?.name))
                    change(number) { it.copy(phase = HandTracePhase.PERFORMING) }
                }
            }
        }
        return true
    }

    /** The cue has reached the panel composition; this is not a claim of optical/GPU presentation time. */
    @Synchronized fun cueComposed(owner: Any, number: Int) {
        val value = capture?.takeIf { it.owner === owner && it.number == number && it.cueAt == null } ?: return
        if (mutable.value.rounds.first { it.number == number }.phase != HandTracePhase.PERFORMING) return
        val at = java.lang.System.nanoTime()
        value.cueAt = at
        record(owner, "cue", at, mapOf("expected" to value.target?.direction?.name, "cue_ns" to at,
            "ends_ns" to at + ACTION_MS * 1_000_000L, "timing_source" to "compose_effect"))
        value.timer = scope.launch {
            delay(ACTION_MS)
            synchronized(this@HandGestureTraceStore) {
                if (capture === value) finish(owner, "timed_complete")
            }
        }
    }

    @Synchronized fun record(owner: Any, kind: String, at: Long, fields: Map<String, Any?>) {
        val value = capture?.takeIf { it.owner === owner } ?: return
        val cueAt = value.cueAt
        if (cueAt != null && at > cueAt + ACTION_MS * 1_000_000L) return
        value.rows.trySend(fields + mapOf("kind" to kind, "t_ns" to at - value.started,
            "trial_phase" to when { value.mode == HandTraceMode.NO_INTENT -> "no_intent"
                cueAt != null && at >= cueAt -> "performing"; else -> "preparing" }))
    }

    @Synchronized fun raw(owner: Any, sample: ShellHandTracking.Sample) {
        val value = capture?.takeIf { it.owner === owner } ?: return
        if (sample.receivedAt < value.started) return
        for (hand in GestureHand.entries) {
            if (value.mode == HandTraceMode.GUIDED && hand != value.target?.hand) continue
            val pose = if (hand == GestureHand.RIGHT) sample.data.right else sample.data.left
            val p = pose?.handJoints?.firstOrNull { it.index == HandJoint.Index.PALM }?.position
            record(owner, if (hand == GestureHand.RIGHT) "raw" else "hand_raw", sample.receivedAt, mapOf(
                "hand" to hand.name, "sample_ns" to sample.receivedAt,
                "hand_present" to (pose != null), "palm_valid" to
                    (p != null && p.x.isFinite() && p.y.isFinite() && p.z.isFinite()),
                "palm" to p?.let { listOf(it.x, it.y, it.z) }) + HandPalmOrientation.from(pose).traceFields() +
                HandPinchObservation.from(sample.data, hand).traceFields() +
                if (value.target?.direction?.vertical == true) mapOf("joints" to pose?.handJoints?.map { joint ->
                    mapOf("index" to joint.index.name,
                        "position" to listOf(joint.position.x, joint.position.y, joint.position.z),
                        "rotation" to listOf(joint.rotation.x, joint.rotation.y, joint.rotation.z, joint.rotation.w))
                }) else emptyMap())
        }
    }

    @Synchronized fun gesture(owner: Any, direction: GestureDirection, at: Long, sampleAt: Long, hand: GestureHand = GestureHand.RIGHT) {
        val value = capture?.takeIf { it.owner === owner } ?: return
        if (value.cueAt?.let { at > it + ACTION_MS * 1_000_000L } == true) return
        record(owner, "gesture", at, mapOf("hand" to hand.name, "direction" to direction.name, "sample_ns" to sampleAt))
        val gesture = HandGesture.entries.first { it.hand == hand && it.direction == direction }
        change(value.number) { it.copy(detected = it.detected + gesture) }
    }

    @Synchronized fun finish(owner: Any, reason: String = "interrupted") {
        val value = capture?.takeIf { it.owner === owner } ?: return
        val closedAt = java.lang.System.nanoTime()
        val endAt = value.cueAt?.let { minOf(closedAt, it + ACTION_MS * 1_000_000L) } ?: closedAt
        value.rows.trySend(mapOf("kind" to "end", "t_ns" to endAt - value.started,
            "closed_ns" to closedAt, "expected" to (value.target?.direction?.name ?: "NONE"),
            "complete" to (reason == "timed_complete" || reason == "no_intent_complete"),
            "cue_ns" to value.cueAt, "reason" to reason))
        capture = null
        value.timer?.cancel()
        mutable.value = mutable.value.copy(active = null)
        change(value.number) { it.copy(phase = HandTracePhase.SAVING, endReason = reason) }
        value.rows.close()
    }

    @Synchronized private fun change(number: Int, update: (HandTraceRound) -> HandTraceRound) {
        mutable.value = mutable.value.copy(rounds = mutable.value.rounds.map { if (it.number == number) update(it) else it })
    }

    private suspend fun write(value: Capture) {
        try {
            val directory = File(app.noBackupFilesDir, "hand-gesture-traces")
            if (!directory.isDirectory && !directory.mkdirs()) throw IOException("trace directory unavailable")
            val target = File(directory, "$batch-${value.number.toString().padStart(4, '0')}.jsonl")
            val partial = File(directory, target.name + ".partial")
            FileOutputStream(partial).use { stream ->
                val writer = stream.bufferedWriter(Charsets.UTF_8)
                val info = app.packageManager.getPackageInfo(app.packageName, 0)
                writer.write(json(mapOf("kind" to "application", "package" to app.packageName,
                    "version" to info.versionName, "version_code" to info.longVersionCode,
                    "updated_utc_ms" to info.lastUpdateTime)).toString())
                writer.newLine()
                var pending = 0
                for (row in value.rows) {
                    writer.write(json(row).toString()); writer.newLine()
                    if (++pending == 16) { writer.flush(); pending = 0 }
                }
                writer.flush(); stream.fd.sync()
            }
            if (!partial.renameTo(target)) throw IOException("trace finalize failed")
            change(value.number) { it.copy(phase = HandTracePhase.SAVED) }
        } catch (_: Exception) {
            synchronized(this) {
                if (capture === value) { capture = null; mutable.value = mutable.value.copy(active = null) }
                value.timer?.cancel()
                change(value.number) { it.copy(phase = HandTracePhase.FAILED, endReason = "write_failed") }
                value.rows.cancel()
            }
        }
    }

    private fun json(value: Any?): Any = when (value) {
        null -> JSONObject.NULL
        is Map<*, *> -> JSONObject().apply { value.forEach { (key, item) -> put(key.toString(), json(item)) } }
        is Iterable<*> -> JSONArray().apply { value.forEach { put(json(it)) } }
        is Float -> if (value.isFinite()) value else value.toString()
        is Double -> if (value.isFinite()) value else value.toString()
        else -> value
    }

    companion object {
        private const val PREPARE_MS = 2_000L
        private const val ACTION_MS = 3_000L
    }
}
