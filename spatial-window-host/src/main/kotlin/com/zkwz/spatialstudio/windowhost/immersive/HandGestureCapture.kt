package com.zkwz.spatialstudio.windowhost

import android.util.JsonReader
import android.util.JsonToken
import com.pico.spatial.tracking.hand.HandJoint.Index
import com.pico.spatial.tracking.hand.HandPose
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream
import kotlin.math.sqrt
import org.json.JSONArray
import org.json.JSONObject

/** Stable right-hand recording protocol; model identity is attached to each actual capture. */
internal object HandGestureCapture {
    const val PROTOCOL = "right-fist-open-continuous-v1"
    const val DIRECTORY = "hand-gesture-right-capture-v1"
    const val SCHEMA = 18
}
internal enum class GestureDirection { LEFT, RIGHT, UP, DOWN }
internal data class HandMotionPoint(val x: Float, val y: Float, val z: Float) {
    fun distance(other: HandMotionPoint): Float {
        val dx = x - other.x; val dy = y - other.y; val dz = z - other.z
        return sqrt(dx * dx + dy * dy + dz * dz)
    }
}
internal data class HandPinchEvidence(val strength: Float?, val separationRatio: Float?, val fingerExtension: Float? = null)
internal data class GestureMotionFrame(val observedNs: Long, val sampleNs: Long,
    val point: HandMotionPoint?, val right: HandMotionPoint?, val tilt: Float?, val pinch: HandPinchEvidence?,
    val viewLocal: HandMotionPoint?, val joints: List<HandJointRecording>?, val manipulation: Boolean = false,
    val fingers: GestureFingerExtensions? = null)
internal data class HandJointRecording(val index: String, val position: HandMotionPoint, val rotation: List<Float>)
internal data class GestureFingerExtensions(val index: Float, val middle: Float, val ring: Float, val little: Float) {
    fun toArray() = floatArrayOf(index, middle, ring, little)

    companion object {
        fun from(pose: HandPose?): GestureFingerExtensions? =
            pose?.let { fromPoints { index -> handJointPoint(it, Index.valueOf(index)) } }

        fun fromPoints(point: (String) -> HandMotionPoint?) = GestureFingerExtensions(
            span(point("INDEX_PROXIMAL"), point("INDEX_INTERMEDIATE"), point("INDEX_DISTAL"), point("INDEX_TIP")),
            span(point("MIDDLE_PROXIMAL"), point("MIDDLE_INTERMEDIATE"), point("MIDDLE_DISTAL"), point("MIDDLE_TIP")),
            span(point("RING_PROXIMAL"), point("RING_INTERMEDIATE"), point("RING_DISTAL"), point("RING_TIP")),
            span(point("LITTLE_PROXIMAL"), point("LITTLE_INTERMEDIATE"), point("LITTLE_DISTAL"), point("LITTLE_TIP")))

        private fun span(a: HandMotionPoint?, b: HandMotionPoint?, c: HandMotionPoint?, d: HandMotionPoint?): Float {
            if (a == null || b == null || c == null || d == null) return -1f
            val length = a.distance(b) + b.distance(c) + c.distance(d)
            return if (length == 0f) -1f else a.distance(d) / length
        }
    }
}
internal data class GestureRecordedCase(val id: String, val direction: GestureDirection,
    val cueNs: Long, val endNs: Long, val frames: List<GestureMotionFrame>, val modelId: String? = null) {
    fun matches(recognize: (Int) -> GestureDirection?): Boolean {
        var matched = false
        for (index in frames.indices) {
            val detected = recognize(index) ?: continue
            if (matched || detected != direction || frames[index].observedNs !in cueNs..endNs) return false
            matched = true
        }
        return matched
    }
}

internal object GestureProfileCodec {
    private fun point(p: HandMotionPoint?): Any = p?.let { JSONArray(listOf(it.x, it.y, it.z)) } ?: JSONObject.NULL
    private fun readPoint(a: JSONArray, i: Int): HandMotionPoint? = if (a.isNull(i)) null else a.getJSONArray(i).let {
        HandMotionPoint(it.getDouble(0).toFloat(), it.getDouble(1).toFloat(), it.getDouble(2).toFloat()) }
    private fun float(a: JSONArray, i: Int): Float? = if (a.isNull(i)) null else a.getDouble(i).toFloat()
    private fun jointsJson(joints: List<HandJointRecording>?): Any = joints?.let { values -> JSONArray().apply {
        values.forEach { joint -> put(JSONObject().put("index", joint.index).put("position", point(joint.position))
            .put("rotation", JSONArray(joint.rotation))) }
    } } ?: JSONObject.NULL
    private fun readJoints(a: JSONArray): List<HandJointRecording>? = if (a.isNull(9)) null else a.getJSONArray(9).let { joints ->
        (0 until joints.length()).map { index -> joints.getJSONObject(index).let { joint ->
            val position = joint.getJSONArray("position"); val rotation = joint.getJSONArray("rotation")
            HandJointRecording(joint.getString("index"), HandMotionPoint(position.getDouble(0).toFloat(),
                position.getDouble(1).toFloat(), position.getDouble(2).toFloat()),
                (0 until rotation.length()).map { rotation.getDouble(it).toFloat() })
        } }
    }
    fun caseJson(c: GestureRecordedCase) = JSONObject().put("id", c.id).put("direction", c.direction.name)
        .put("schema", HandGestureCapture.SCHEMA).put("protocol", HandGestureCapture.PROTOCOL).put("hand", "RIGHT")
        .put("target_model_available", c.modelId != null).put("model_id", c.modelId ?: JSONObject.NULL)
        .put("cue_ns", c.cueNs).put("end_ns", c.endNs).put("frames", JSONArray().apply {
            c.frames.forEach { f ->
                val frame = JSONArray().put(f.observedNs).put(f.sampleNs).put(point(f.point)).put(point(f.right))
                    .put(f.tilt ?: JSONObject.NULL).put(f.pinch?.strength ?: JSONObject.NULL).put(f.pinch?.separationRatio ?: JSONObject.NULL)
                    .put(f.pinch?.fingerExtension ?: JSONObject.NULL).put(point(f.viewLocal)).put(jointsJson(f.joints)).put(f.manipulation)
                f.fingers?.let { frame.put(JSONArray(it.toArray())) }
                put(frame)
            }
        })

    fun compress(c: GestureRecordedCase): ByteArray = ByteArrayOutputStream().apply {
        GZIPOutputStream(this).bufferedWriter(Charsets.UTF_8).use { it.write(caseJson(c).toString()) }
    }.toByteArray()

    fun readCompressed(file: java.io.File): GestureRecordedCase =
        file.inputStream().use { input -> JsonReader(GZIPInputStream(input).bufferedReader()).use(::readForMatch) }

    /** Streams one recording and retains only the inputs used by the recognizer. */
    fun readForMatch(reader: JsonReader): GestureRecordedCase = with(reader) {
        var id: String? = null
        var direction: GestureDirection? = null
        var cue: Long? = null
        var end: Long? = null
        var frames: List<GestureMotionFrame>? = null
        var modelId: String? = null
        beginObject()
        while (hasNext()) when (nextName()) {
            "id" -> id = nextString()
            "direction" -> direction = GestureDirection.valueOf(nextString())
            "cue_ns" -> cue = nextLong()
            "end_ns" -> end = nextLong()
            "model_id" -> modelId = nullable { nextString() }
            "frames" -> frames = buildList {
                beginArray()
                while (hasNext()) add(readMatchFrame(reader))
                endArray()
            }
            else -> skipValue()
        }
        endObject()
        GestureRecordedCase(checkNotNull(id), checkNotNull(direction), checkNotNull(cue), checkNotNull(end),
            checkNotNull(frames), modelId)
    }

    private inline fun <T> JsonReader.nullable(read: () -> T): T? {
        if (peek() != JsonToken.NULL) return read()
        nextNull()
        return null
    }

    private fun JsonReader.readPoint(): HandMotionPoint = HandMotionPoint(
        nextDouble().toFloat(), nextDouble().toFloat(), nextDouble().toFloat())

    private fun readMatchFrame(reader: JsonReader): GestureMotionFrame = with(reader) {
        fun pointArray() = nullable { beginArray(); readPoint().also { endArray() } }
        beginArray()
        val observed = nextLong()
        val sample = nextLong()
        val palm = pointArray()
        val right = pointArray()
        val tilt = nullable { nextDouble().toFloat() }
        val pinch = HandPinchEvidence(nullable { nextDouble().toFloat() }, nullable { nextDouble().toFloat() },
            nullable { nextDouble().toFloat() })
        val view = pointArray()
        val jointFingers = nullable {
            val positions = HashMap<String, HandMotionPoint>()
            beginArray()
            while (hasNext()) {
                var index: String? = null
                var position: HandMotionPoint? = null
                beginObject()
                while (hasNext()) when (nextName()) {
                    "index" -> index = nextString()
                    "position" -> position = pointArray()
                    else -> skipValue()
                }
                endObject()
                positions[checkNotNull(index)] = checkNotNull(position)
            }
            endArray()
            GestureFingerExtensions.fromPoints(positions::get)
        }
        val manipulation = hasNext() && nextBoolean()
        val fingers = if (hasNext()) nullable {
            beginArray()
            GestureFingerExtensions(nextDouble().toFloat(), nextDouble().toFloat(),
                nextDouble().toFloat(), nextDouble().toFloat()).also { endArray() }
        } else null
        endArray()
        GestureMotionFrame(observed, sample, palm, right, tilt, pinch, view, null, manipulation, fingers ?: jointFingers)
    }

    fun readCase(j: JSONObject): GestureRecordedCase {
        val frames = j.getJSONArray("frames")
        return GestureRecordedCase(j.getString("id"), GestureDirection.valueOf(j.getString("direction")), j.getLong("cue_ns"),
            j.getLong("end_ns"), (0 until frames.length()).map { frames.getJSONArray(it).let { a ->
                GestureMotionFrame(a.getLong(0), a.getLong(1), readPoint(a, 2), readPoint(a, 3), float(a, 4),
                    HandPinchEvidence(float(a, 5), float(a, 6), float(a, 7)), readPoint(a, 8), readJoints(a),
                    a.optBoolean(10, false), a.optJSONArray(11)?.let { shape ->
                        GestureFingerExtensions(shape.getDouble(0).toFloat(), shape.getDouble(1).toFloat(),
                            shape.getDouble(2).toFloat(), shape.getDouble(3).toFloat())
                    })
            } }, if (j.isNull("model_id")) null else j.getString("model_id"))
    }
}
