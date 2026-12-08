package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource

/** One input-free dynamic mesh on the Stage draw stack. Owns the supplied material. */
internal class StageEffectMesh(private val scene: ImmersiveScene, family: Any,
    private val name: String, order: Long, private val material: Material) : AutoCloseable {
    val entity = Entity().also { it.enabled = false; scene.owner.addChild(it) }
    private val layer = scene.drawLayers.register(entity, family) { order }
    private var mesh: MeshResource? = null

    fun replace(model: MeshModel) {
        val previous = mesh
        val component = entity.components.get<ModelComponent>()
        if (previous != null && previous.replaceWithMeshModel(model)) {
            checkNotNull(component).mesh = previous
        } else {
            val next = MeshResource.createWithMeshModel(model, name = name).also { it.toGlobal() }
            try {
                if (component == null) entity.components.set(ModelComponent(next, material)) else component.mesh = next
            } catch (failure: Exception) {
                next.close()
                throw failure
            }
            mesh = next
            previous?.close()
        }
        scene.drawLayers.refresh(entity)
    }

    override fun close() {
        layer.close()
        entity.destroy()
        mesh?.close()
        material.close()
    }
}
