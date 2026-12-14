package com.zkwz.spatialstudio.windowhost

import android.util.AtomicFile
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

enum class ModelWorldOperation { READING, CLEARING, SAVING, IMPORTING, DELETING }
enum class ModelWorldResult { CLEARED, SAVED, IMPORTED, DELETED, FAILED }

fun nextModelWorldName(prefix: String, names: Collection<String>): String {
    val used = names.toHashSet()
    return generateSequence(1) { it + 1 }.map { "$prefix-$it" }.first { it !in used }
}

internal data class ModelWorldObject(val model: PlacementModel, val position: Vector3,
    val rotation: Quat, val scale: Float, val propId: String? = null, val locked: Boolean = false, val widgetYaw: Float = 0f,
    val scaleReferenceDistance: Float? = null, val scaleReferenceSize: Float = scale, val menuExpanded: Boolean = false) {
    fun restoredDistanceScale() = ModelDistanceScale(scaleReferenceDistance, scaleReferenceSize, model.distanceProfile)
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
                world.getJSONArray("passthroughRegions").let { regions ->
                    List(regions.length()) { index -> decodeRegion(regions.getJSONObject(index)) }
                }, world.getJSONObject("propBindings").let { entries ->
                    buildMap {
                        for (key in entries.keys()) put(key, decodeBinding(entries.getJSONObject(key)))
                    }
                })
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

    fun encodeBinding(binding: PropBinding) = JSONObject().put("propId",binding.propId)
        .put("face",binding.face.name).put("anchor", JSONArray(listOf(binding.anchor.x,binding.anchor.y,binding.anchor.z)))
        .putPose(binding.relative)

    fun decodeBinding(json: JSONObject): PropBinding {
        val anchor = json.getJSONArray("anchor")
        return PropBinding(json.getString("propId"), CuboidFace.valueOf(json.getString("face")), decodePose(json),
            Vector3(anchor.getDouble(0).toFloat(), anchor.getDouble(1).toFloat(), anchor.getDouble(2).toFloat()))
    }

    fun encodeObject(obj: ModelWorldObject): JSONObject {
        return when (val model = obj.model) {
            PlacementModel.CUBOID -> JSONObject().put("model", "CUBOID").put("propId",obj.propId)
            is PlacementModel.Prop -> JSONObject().put("model", "PROP").put("kind",model.kind.name).put("propId",obj.propId)
            is PlacementModel.Widget -> JSONObject().put("model", "WIDGET").put("kind", model.kind.name).put("widgetId", model.widgetId)
            is PlacementModel.Imported -> JSONObject().put("model", "IMPORTED").put("modelId", model.id)
                .put("modelTitle", model.title).put("format", model.format.name)
        }.putPose(ShellPose(obj.position,obj.rotation,obj.scale)).apply {
            obj.scaleReferenceDistance?.let {
                put("scaleReferenceDistance", it.toDouble())
                put("scaleReferenceSize", obj.scaleReferenceSize.toDouble())
            }
            if (obj.locked) put("locked", true)
            if (obj.model is PlacementModel.Widget && obj.widgetYaw != 0f) put("widgetYaw", obj.widgetYaw.toDouble())
            if (obj.model is PlacementModel.Widget && obj.menuExpanded) put("menuExpanded", true)
        }
    }

    fun decodeObject(obj: JSONObject): ModelWorldObject {
        val model = when (val type = obj.getString("model")) {
            "CUBOID" -> PlacementModel.CUBOID
            "PROP" -> PlacementModel.Prop(DeskPropKind.valueOf(obj.getString("kind")))
            "WIDGET" -> PlacementModel.Widget(DeskWidgetKind.valueOf(obj.getString("kind")), obj.getString("widgetId"))
            "IMPORTED" -> PlacementModel.Imported(obj.getString("modelId"), obj.getString("modelTitle"),
                PlacementFileFormat.valueOf(obj.getString("format")))
            else -> throw IllegalArgumentException("Unknown placement model: $type")
        }
        val pose = decodePose(obj)
        return ModelWorldObject(model, pose.position, pose.rotation, pose.scale,
            if (obj.isNull("propId")) null else obj.getString("propId"),
            locked = obj.optBoolean("locked"),
            widgetYaw = if (model is PlacementModel.Widget) obj.optDouble("widgetYaw", 0.0).toFloat() else 0f,
            scaleReferenceDistance = if (obj.has("scaleReferenceDistance")) obj.getDouble("scaleReferenceDistance").toFloat() else null,
            scaleReferenceSize = obj.optDouble("scaleReferenceSize", pose.scale.toDouble()).toFloat(),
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
