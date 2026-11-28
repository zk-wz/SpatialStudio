package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.ModelFormat
import java.io.File
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Only self-contained files supported by the fixed runtime loader are offered in the picker. */
enum class PlacementFileFormat(val extension: String, internal val sdkFormat: ModelFormat) {
    GLB("glb", ModelFormat.GLTF), USDZ("usdz", ModelFormat.USD), STL("stl", ModelFormat.STL);
    companion object {
        val extensions = entries.mapTo(linkedSetOf()) { it.extension }
        fun fromName(name: String): PlacementFileFormat? = entries.firstOrNull {
            it.extension == name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        }
    }
}

sealed interface PlacementModel {
    data object CUBOID : PlacementModel
    data class DeskNote(val widgetId: String) : PlacementModel
    data class Imported(val id: String, val title: String, val format: PlacementFileFormat) : PlacementModel
}

/** Stable model identities outlive catalog deletion so saved worlds never depend on the source file. */
internal class PlacementModelLibrary(private val root: File) {
    suspend fun read(): List<PlacementModel.Imported> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty().sortedBy { it.lastModified() }.mapNotNull { directory ->
            val manifest = File(directory, "model.json")
            if (!manifest.isFile || File(directory, "deleted").exists()) null else {
                val row = JSONObject(manifest.readText())
                PlacementModel.Imported(directory.name, row.getString("title"), PlacementFileFormat.valueOf(row.getString("format")))
            }
        }
    }

    suspend fun import(input: File, format: PlacementFileFormat): PlacementModel.Imported = withContext(Dispatchers.IO) {
        val model = PlacementModel.Imported(UUID.randomUUID().toString(), input.nameWithoutExtension, format)
        val directory = File(root, model.id).apply { mkdirs() }
        try {
            input.copyTo(file(model))
            File(directory, "model.json").writeText(JSONObject().put("title", model.title).put("format", model.format.name).toString())
            model
        } catch (failure: Throwable) { directory.deleteRecursively(); throw failure }
    }

    fun file(model: PlacementModel.Imported): File = File(File(root, model.id), "model.${model.format.extension}")

    suspend fun delete(model: PlacementModel.Imported) = withContext(Dispatchers.IO) {
        File(File(root, model.id), "deleted").writeText("")
    }
}
