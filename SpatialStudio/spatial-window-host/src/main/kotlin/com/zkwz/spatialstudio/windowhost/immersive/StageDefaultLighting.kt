package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ImageBasedLightSource
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.StageEnvironmentLightingComponent
import com.pico.spatial.core.ecs.resource.TextureResource

/** Shared Stage environment IBL for scenes without their own lighting, independent of model placement. */
internal class StageDefaultLighting : AutoCloseable {
    private var texture: TextureResource? = null
    private var source: Entity? = null
    private var active = false

    fun attach(owner: Entity) {
        val resource = TextureResource.load("models/default-environment-ibl.ktx", LoadType.FROM_ASSETS).also { it.toGlobal() }
        val entity = Entity()
        try {
            entity.components.set(StageEnvironmentLightingComponent(ImageBasedLightSource.Single(resource), 8f))
            owner.addChild(entity)
            texture = resource
            source = entity
            active = true
        } catch (failure: Throwable) {
            entity.destroy()
            resource.close()
            throw failure
        }
    }

    fun setEnabled(enabled: Boolean) {
        val entity = source ?: return
        if (active == enabled) return
        if (enabled) {
            entity.components.set(StageEnvironmentLightingComponent(ImageBasedLightSource.Single(checkNotNull(texture)), 8f))
        } else {
            entity.components.remove(StageEnvironmentLightingComponent::class.java)
        }
        active = enabled
    }

    override fun close() {
        try { source?.takeIf { it.valid }?.destroy() }
        finally { source = null; texture?.close(); texture = null; active = false }
    }
}
