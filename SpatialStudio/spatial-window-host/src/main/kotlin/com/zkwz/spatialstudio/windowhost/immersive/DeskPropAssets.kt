package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.resource.AssetBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Full Space instantiates the Editor scene at its authored metre scale. */
enum class DeskPropKind(internal val asset: String, val titleRes: Int) {
    TABLE("Table", R.string.desk_prop_table),
    BLACKBOARD("Blackboard", R.string.desk_prop_blackboard),
}

data class PlacedDeskProp(val id: String, val kind: DeskPropKind)

internal class DeskPropAssets private constructor(private val bundle: AssetBundle, private val scene: String) : AutoCloseable {
    fun create(): Entity = bundle.loadModel(scene)
    override fun close() { try { bundle.releaseModel(scene) } finally { bundle.close() } }

    companion object {
        suspend fun load(kind: DeskPropKind, context: Context): DeskPropAssets {
            var pending: AssetBundle? = null
            var prepared: DeskPropAssets? = null
            return try {
                withContext(Dispatchers.IO) {
                    val path = "models/${kind.asset}/${kind.asset}"
                    val manifest = context.assets.open("$path.scenes.json").bufferedReader().use { JSONObject(it.readText()) }
                    val active = manifest.getString("activeScenePath")
                    val scenes = manifest.getJSONArray("scenes")
                    val scene = (0 until scenes.length()).map(scenes::getJSONObject).single { it.getString("sourcePath") == active }
                        .getString("runtimeSceneKey")
                    val bundle = AssetBundle.load("asset://$path.bundle").also { pending = it }
                    bundle.preloadModel(scene)
                    DeskPropAssets(bundle, scene).also { prepared = it; pending = null }
                }.also { prepared = null }
            } finally { prepared?.close(); pending?.close() }
        }
    }
}
