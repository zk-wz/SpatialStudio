package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.MeshResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Full Space instantiates the Editor scene at its authored metre scale. */
enum class DeskPropKind(internal val asset: String, val titleRes: Int) {
    TABLE("Table", R.string.desk_prop_table),
    BLACKBOARD("Blackboard", R.string.desk_prop_blackboard),
}

/** The original authored model stays intact unless an aperture needs separate blend passes. */
internal class TableApertureBody(val source: Entity, private val group: Entity, val stageGlass: Entity) {
    fun present(active: Boolean) {
        source.components.get<ModelComponent>()!!.isVisible = !active
        group.enabled = active
    }
}

internal class DeskPropAssets private constructor(private val bundle: AssetBundle, private val scene: String,
    private val bodyParts: TableBodyParts?) : AutoCloseable {
    fun create(): Entity = bundle.loadModel(scene)
    fun bindApertureBody(root: Entity): TableApertureBody? = bodyParts?.bind(root)

    override fun close() {
        try { bundle.releaseModel(scene) } finally {
            try { bundle.close() } finally { bodyParts?.close() }
        }
    }

    private class TableBodyParts(private val bundle: AssetBundle, private val metalMesh: MeshResource,
        private val glassMesh: MeshResource) : AutoCloseable {
        fun bind(root: Entity): TableApertureBody {
            fun leaves(entity: Entity): Sequence<Entity> = sequence {
                yield(entity)
                entity.getChildren().forEach { yieldAll(leaves(it)) }
            }
            val source = leaves(root).single { it.getName() == "PedestalTableMesh" }
            val original = source.components.get<ModelComponent>()!!
            val group = Entity().also { source.addChild(it); it.enabled = false }
            Entity().also {
                group.addChild(it)
                it.components.set(ModelComponent(metalMesh, original.materials[1]))
            }
            val glass = Entity().also {
                group.addChild(it)
                it.components.set(ModelComponent(glassMesh, original.materials[2]))
            }
            return TableApertureBody(source, group, glass)
        }
        override fun close() {
            try {
                bundle.releaseResource(METAL)
                bundle.releaseResource(GLASS)
            } finally {
                // The asset cache, not an individual table ModelComponent, owns both parts.
                try { metalMesh.close() } finally {
                    try { glassMesh.close() } finally { bundle.close() }
                }
            }
        }
        companion object {
            const val METAL = "Meshes/TableBody/Metal"
            const val GLASS = "Meshes/TableBody/Glass"
        }
    }

    companion object {
        suspend fun load(kind: DeskPropKind, context: Context): DeskPropAssets {
            var pending: AssetBundle? = null
            var pendingParts: AssetBundle? = null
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
                    val bodyParts = if (kind == DeskPropKind.TABLE) {
                        val parts = AssetBundle.load("asset://models/Table/TableBodyParts.bundle").also { pendingParts = it }
                        val metal = parts.loadMeshResource(TableBodyParts.METAL).also { it.toGlobal() }
                        try {
                            val glass = parts.loadMeshResource(TableBodyParts.GLASS).also { it.toGlobal() }
                            TableBodyParts(parts, metal, glass)
                        } catch (failure: Throwable) { metal.close(); throw failure }
                    } else null
                    DeskPropAssets(bundle, scene, bodyParts).also { prepared = it; pending = null; pendingParts = null }
                }.also { prepared = null }
            } finally { prepared?.close(); pending?.close(); pendingParts?.close() }
        }
    }
}
