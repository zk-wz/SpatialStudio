package com.zkwz.spatialstudio.windowhost

import android.util.AtomicFile
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class SavedModelWorld(val id: String, val name: String, val modelCount: Int, val environmentId: String?)

enum class ModelWorldOperation { READING, SAVING, IMPORTING, DELETING }
enum class ModelWorldResult { SAVED, IMPORTED, DELETED, FAILED }

fun nextModelWorldName(prefix: String, names: Collection<String>): String {
    val used = names.toHashSet()
    return generateSequence(1) { it + 1 }.map { "$prefix-$it" }.first { it !in used }
}

internal data class ModelWorldObject(val model: PlacementModel, val position: Vector3,
    val rotation: Quat, val scale: Float, val propId: String? = null, val locked: Boolean = false, val widgetYaw: Float = 0f,
    val scaleReferenceDistance: Float? = null, val scaleReferenceSize: Float = scale,
    val gentleDistanceScale: Boolean = false, val menuExpanded: Boolean = false) {
    /** Old curves cannot be reused at the saved distance without changing the displayed size. */
    fun restoredDistanceScale(): ModelDistanceScale {
        val profile = model.distanceProfile
        val migrated = profile == ModelDistanceProfile.OBJECT && !gentleDistanceScale
        return if (migrated) ModelDistanceScale(base = scale, profile = profile)
            else ModelDistanceScale(scaleReferenceDistance, scaleReferenceSize, profile)
    }
}

internal data class ModelWorldRecord(val id: String, val name: String, val environmentId: String?,
    val objects: List<ModelWorldObject>,
    val passthroughRegions: List<EnvironmentCutoutOpening> = emptyList(),
    val propBindings: Map<String,PropBinding> = emptyMap()) {
    val summary get() = SavedModelWorld(id, name, objects.size, environmentId)
}

/** Local archive; records contain stable asset identities and meter-space transforms, never ECS IDs. */
internal class ModelWorldArchive(private val file: File) {
    private val atomic = AtomicFile(file)
    private val lock = Mutex()

    suspend fun read(): List<ModelWorldRecord> = withContext(Dispatchers.IO) {
        lock.withLock { readUnlocked() }
    }

    private fun readUnlocked(): List<ModelWorldRecord> {
        val json = try { atomic.openRead().bufferedReader().use { it.readText() } }
            catch (missing: FileNotFoundException) {
                if (file.exists() || File(file.path + ".bak").exists()) throw missing
                return emptyList()
            }
        return ModelWorldCodec.decode(json)
    }

    suspend fun append(record: ModelWorldRecord): List<ModelWorldRecord> =
        update { it + record }

    suspend fun delete(id: String): List<ModelWorldRecord> =
        update { it.filterNot { world -> world.id == id } }

    private suspend fun update(transform: (List<ModelWorldRecord>) -> List<ModelWorldRecord>): List<ModelWorldRecord> =
        withContext(Dispatchers.IO) {
        lock.withLock {
            val records = transform(readUnlocked())
            val bytes = ModelWorldCodec.encode(records).toByteArray(Charsets.UTF_8)
            val output = atomic.startWrite()
            try {
                output.write(bytes)
                atomic.finishWrite(output)
            } catch (failure: Exception) {
                atomic.failWrite(output)
                throw failure
            }
            records
        }
    }
}

internal object ModelWorldCodec {
    fun decode(encoded: String): List<ModelWorldRecord> {
        val worlds = JSONObject(encoded).getJSONArray("worlds")
        return List(worlds.length()) { i ->
            val world = worlds.getJSONObject(i)
            val models = world.getJSONArray("models")
            val objects = List(models.length()) { j -> decodeObject(models.getJSONObject(j)) }
            ModelWorldRecord(world.getString("id"), world.getString("name"),
                if (world.isNull("environmentId")) null else world.getString("environmentId"),
                objects,
                world.optJSONArray("passthroughRegions")?.let { regions ->
                    List(regions.length()) { index -> decodeRegion(regions.getJSONObject(index)) }
                }.orEmpty(), world.optJSONObject("propBindings")?.let { entries ->
                    val reader = BindingReader(objects)
                    buildMap {
                        for (key in entries.keys()) put(key, reader.decode(key,entries.getJSONObject(key)))
                    }
                }.orEmpty())
        }
    }

    fun encode(records: List<ModelWorldRecord>): String {
        val worlds = JSONArray()
        for (world in records) {
            val models = JSONArray()
            world.objects.forEach { models.put(encodeObject(it)) }
            val regions = JSONArray()
            world.passthroughRegions.forEach { regions.put(encodeRegion(it)) }
            val bindings = JSONObject()
            for ((key,binding) in world.propBindings) bindings.put(key,encodeBinding(binding))
            worlds.put(JSONObject().put("id", world.id).put("name", world.name)
                .put("environmentId", world.environmentId ?: JSONObject.NULL).put("models", models)
                .put("passthroughRegions", regions).put("propBindings",bindings))
        }
        return JSONObject().put("schemaVersion", 11).put("worlds", worlds).toString()
    }

    // Active desktop preferences are updated one item at a time, so the pivot revision travels with each row.
    private const val BOARD_PIVOT = "hangingBoardPivot"
    private const val HORIZONTAL_AUDIO = "horizontalAudio"
    private val legacyAudioTilt = EulerAngles(16f, 0f, 0f).toQuat()

    fun encodeBinding(binding: PropBinding) = JSONObject().put("propId",binding.propId)
        .put(BOARD_PIVOT,true).put(HORIZONTAL_AUDIO,true)
        .put("face",binding.face.name).put("anchor", JSONArray(listOf(binding.anchor.x,binding.anchor.y,binding.anchor.z)))
        .putPose(binding.relative)

    class BindingReader(objects: List<ModelWorldObject>) {
        private val boards = objects.mapNotNullTo(mutableSetOf()) { obj ->
            obj.propId.takeIf { (obj.model as? PlacementModel.Prop)?.kind == DeskPropKind.BLACKBOARD }
        }

        private val audioKeys = objects.mapNotNullTo(mutableSetOf()) { obj ->
            (obj.model as? PlacementModel.Widget)?.takeIf { it.kind == DeskWidgetKind.AUDIO_VISUALIZER }?.let { "widget:${it.widgetId}" }
        }

        fun decode(key: String, json: JSONObject): PropBinding {
            val id = json.getString("propId")
            val face = CuboidFace.valueOf(json.getString("face"))
            var anchor = json.optJSONArray("anchor")?.let { Vector3(it.getDouble(0).toFloat(),it.getDouble(1).toFloat(),it.getDouble(2).toFloat()) }
                ?: Vector3(0f,0f,json.getDouble("backZ").toFloat())
            var relative = decodePose(json)
            if (!json.optBoolean(BOARD_PIVOT)) {
                val shift = BlackboardGeometry.centerShift
                // Keep a child's contact at exactly the same point on the writing surface.
                if (id in boards) relative = relative.copy(position = relative.position - shift)
                if (key.startsWith("prop:") && key.removePrefix("prop:") in boards) {
                    // A mounted board now rests on its frame edge, or hangs flush at the rear pin.
                    // Keep its original in-plane contact coordinates rather than centering it on the host.
                    val p = anchor - shift
                    anchor = if (face == CuboidFace.TOP)
                        Vector3(p.x,BlackboardGeometry.bottom.min.y-BlackboardGeometry.center.y,p.z)
                    else Vector3(p.x,p.y,BlackboardGeometry.BACK_Z-BlackboardGeometry.center.z)
                }
            }
            if (key in audioKeys && !json.optBoolean(HORIZONTAL_AUDIO)) {
                // The old body frame was pitched to counter the asset tilt when resting on
                // a table. Preserve the real platter orientation and its contact point.
                relative = relative.copy(rotation = relative.rotation.times(legacyAudioTilt).normalize())
                anchor = legacyAudioTilt.conjugate().rotateVector(anchor)
            }
            return PropBinding(id,face,relative,anchor)
        }
    }

    fun encodeObject(obj: ModelWorldObject): JSONObject {
        return when (val model = obj.model) {
            PlacementModel.CUBOID -> JSONObject().put("model", "CUBOID").put("propId",obj.propId)
            is PlacementModel.Prop -> JSONObject().put("model", "PROP").put("kind",model.kind.name).put("propId",obj.propId)
                .also { if (model.kind == DeskPropKind.BLACKBOARD) it.put(BOARD_PIVOT,true) }
            is PlacementModel.Widget -> JSONObject().put("model", "WIDGET").put("kind", model.kind.name).put("widgetId", model.widgetId)
            is PlacementModel.Imported -> JSONObject().put("model", "IMPORTED").put("modelId", model.id)
                .put("modelTitle", model.title).put("format", model.format.name)
        }.putPose(ShellPose(obj.position,obj.rotation,obj.scale)).apply {
            obj.scaleReferenceDistance?.let {
                put("scaleReferenceDistance", it.toDouble())
                put("scaleReferenceSize", obj.scaleReferenceSize.toDouble())
            }
            if ((obj.model as? PlacementModel.Widget)?.kind == DeskWidgetKind.AUDIO_VISUALIZER) put(HORIZONTAL_AUDIO,true)
            if (obj.gentleDistanceScale) put("gentleDistanceScale", true)
            if (obj.locked) put("locked", true)
            if (obj.model is PlacementModel.Widget && obj.widgetYaw != 0f) put("widgetYaw", obj.widgetYaw.toDouble())
            if (obj.model is PlacementModel.Widget && obj.menuExpanded) put("menuExpanded", true)
        }
    }

    fun decodeObject(obj: JSONObject): ModelWorldObject {
        val model = when (val type = obj.getString("model")) {
            "CUBOID" -> PlacementModel.CUBOID
            "PROP" -> PlacementModel.Prop(DeskPropKind.valueOf(obj.getString("kind")))
            "DESK_NOTE" -> PlacementModel.Widget(DeskWidgetKind.NOTEBOOK, obj.getString("widgetId"))
            "WIDGET" -> PlacementModel.Widget(DeskWidgetKind.valueOf(obj.getString("kind")), obj.getString("widgetId"))
            "IMPORTED" -> PlacementModel.Imported(obj.getString("modelId"), obj.getString("modelTitle"),
                PlacementFileFormat.valueOf(obj.getString("format")))
            else -> throw IllegalArgumentException("Unknown placement model: $type")
        }
        val pose = decodePose(obj)
        val position = if (model is PlacementModel.Prop && model.kind == DeskPropKind.BLACKBOARD && !obj.optBoolean(BOARD_PIVOT))
            pose.position + pose.rotation.rotateVector(BlackboardGeometry.centerShift * pose.scale) else pose.position
        val rotation = if ((model as? PlacementModel.Widget)?.kind == DeskWidgetKind.AUDIO_VISUALIZER && !obj.optBoolean(HORIZONTAL_AUDIO))
            EulerAngles(yaw = pose.rotation.toEulerAngles().yaw).toQuat() else pose.rotation
        return ModelWorldObject(model, position, rotation, pose.scale,
            if (obj.isNull("propId")) null else obj.getString("propId"),
            locked = obj.optBoolean("locked"),
            widgetYaw = if (model is PlacementModel.Widget) obj.optDouble("widgetYaw", 0.0).toFloat() else 0f,
            scaleReferenceDistance = if (obj.has("scaleReferenceDistance")) obj.getDouble("scaleReferenceDistance").toFloat() else null,
            scaleReferenceSize = obj.optDouble("scaleReferenceSize", pose.scale.toDouble()).toFloat(),
            gentleDistanceScale = obj.optBoolean("gentleDistanceScale"),
            menuExpanded = model is PlacementModel.Widget && obj.optBoolean("menuExpanded"))
    }

    private fun JSONObject.putPose(pose: ShellPose): JSONObject {
        val p = pose.position; val q = pose.rotation
        return put("position",JSONArray(listOf(p.x,p.y,p.z)))
            .put("rotation",JSONArray(listOf(q.x,q.y,q.z,q.w))).put("scale",pose.scale.toDouble())
    }

    private fun decodePose(obj: JSONObject): ShellPose {
        val p = obj.getJSONArray("position")
        val q = obj.getJSONArray("rotation")
        return ShellPose(Vector3(p.getDouble(0).toFloat(), p.getDouble(1).toFloat(), p.getDouble(2).toFloat()),
            Quat(q.getDouble(0).toFloat(), q.getDouble(1).toFloat(), q.getDouble(2).toFloat(), q.getDouble(3).toFloat()),
            obj.getDouble("scale").toFloat())
    }

    private fun encodeRegion(region: EnvironmentCutoutOpening): JSONObject {
        val origin = region.origin
        val outline = region.polygon?.let { polygon ->
            JSONArray().apply {
                polygon.outline.forEach { point -> put(JSONArray(listOf(point.x, point.y))) }
            }
        }
        val stereo = region.creationStereoView
        val center = stereo.center
        val baseline = stereo.baseline
        return JSONObject().put("origin", JSONArray(listOf(origin.x, origin.y, origin.z)))
            .put("stereoCenter", JSONArray(listOf(center.x, center.y, center.z)))
            .put("stereoBaseline", JSONArray(listOf(baseline.x, baseline.y, baseline.z)))
            .put("yaw", region.direction.yaw.toDouble()).put("elevation", region.direction.elevation.toDouble())
            .put("distance", region.distance.toDouble()).put("widthDegrees", region.widthDegrees.toDouble())
            .put("heightDegrees", region.heightDegrees.toDouble()).put("polygon", outline ?: JSONObject.NULL)
    }

    private fun decodeRegion(json: JSONObject): EnvironmentCutoutOpening {
        val origin = json.getJSONArray("origin")
        val polygon = json.optJSONArray("polygon")?.let { points ->
            checkNotNull(PassthroughPolygon.fromOutline(List(points.length()) { index ->
                val point = points.getJSONArray(index)
                Vector3(point.getDouble(0).toFloat(), point.getDouble(1).toFloat(), 0f)
            }))
        }
        fun vector(values: JSONArray) = Vector3(values.getDouble(0).toFloat(), values.getDouble(1).toFloat(), values.getDouble(2).toFloat())
        val stereo = json.optJSONArray("stereoCenter")?.let { center ->
            json.optJSONArray("stereoBaseline")?.let { baseline -> PassthroughStereoView(vector(center), vector(baseline)) }
        }
        return EnvironmentCutoutOpening(
            Vector3(origin.getDouble(0).toFloat(), origin.getDouble(1).toFloat(), origin.getDouble(2).toFloat()),
            EnvironmentCutoutDirection(json.getDouble("yaw").toFloat(), json.getDouble("elevation").toFloat()),
            json.getDouble("distance").toFloat(), json.getDouble("widthDegrees").toFloat(),
            json.getDouble("heightDegrees").toFloat(), polygon, stereoView = stereo)
    }

}
