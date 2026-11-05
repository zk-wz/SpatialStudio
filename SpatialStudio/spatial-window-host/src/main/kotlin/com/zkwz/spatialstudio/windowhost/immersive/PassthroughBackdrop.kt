package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.portal.PortalBackgroundMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PortalMaterial
import com.pico.spatial.core.math.Color3

/** One scene-owned portal world. Windows remain outside it and keep their existing input/ordering. */
@OptIn(ExperimentalSpatialApi::class)
internal class PassthroughBackdrop private constructor(
    private val root: Entity,
    val world: Entity,
    private val surface: Entity,
    private val mesh: MeshResource,
    private val material: PortalMaterial,
) : AutoCloseable {
    private var order: EnvironmentDrawOrder? = null
    private var closed = false

    fun attach(scene: ImmersiveScene) {
        check(!closed && order == null)
        scene.owner.addChild(root)
        order = EnvironmentDrawOrder(scene, root, listOf(surface))
    }

    override fun close() {
        if (closed) return
        closed = true
        order?.close(); order = null
        try { if (root.valid) root.destroy() }
        finally { try { material.close() } finally { mesh.close() } }
    }

    companion object {
        /** Prepare before entering Full, so unsupported experimental APIs fail before closing Shared. */
        fun create(): PassthroughBackdrop {
            var root: Entity? = null
            var mesh: MeshResource? = null
            var material: PortalMaterial? = null
            try {
                val owner = Entity().also { root = it }
                val world = Entity().also { owner.addChild(it); it.components.set(PortalWorldComponent()) }
                val surface = Entity().also { owner.addChild(it) }
                // Both siblings keep identity transforms in Stage coordinates. A fixed two-sided
                // sphere surrounds the existing 15m workspace without moving the target world.
                val sphere = MeshResource.createSphere(32f).also { mesh = it; it.toGlobal() }
                val portal = PortalMaterial().also { material = it; it.toGlobal() }
                check(sphere.valid && portal.valid)
                surface.components.set(ModelComponent(sphere, portal))
                surface.components.set(PortalComponent(targetEntity = world, doubleSide = true,
                    allowClipping = false, allowEntityCrossing = false, panelColor = Color3(0f, 0f, 0f),
                    backgroundMode = PortalBackgroundMode.PASSTHROUGH))
                return PassthroughBackdrop(owner, world, surface, sphere, portal)
            } catch (failure: Exception) {
                try { root?.takeIf { it.valid }?.destroy() }
                finally { try { material?.close() } finally { mesh?.close() } }
                throw failure
            }
        }
    }
}
