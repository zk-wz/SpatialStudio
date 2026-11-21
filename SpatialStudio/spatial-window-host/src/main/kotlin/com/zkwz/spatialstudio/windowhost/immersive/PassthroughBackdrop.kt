package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.portal.PortalBackgroundMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PortalMaterial
import com.pico.spatial.core.math.Color3
import com.pico.spatial.core.math.Vector3

/** One scene-owned portal world. Windows remain outside it and keep their existing input/ordering. */
@OptIn(ExperimentalSpatialApi::class)
internal class PassthroughBackdrop private constructor(
    private val root: Entity,
    private val world: Entity,
    private val surface: Entity,
    private val mesh: MeshResource,
    private val material: PortalMaterial,
) : AutoCloseable {
    private var order: EnvironmentDrawOrder? = null
    private var environmentVisible = false
    private val sceneryOpacity = OpacityControllerComponent(1f)
    val scenery = Entity().also { world.addChild(it); it.components.set(sceneryOpacity) }
    private var drawingOpacity = 1f
    private var drawingFade: EnvironmentFade? = null
    val environmentHiddenForDrawing get() = drawingOpacity == 0f
    private var emptyWorld: Entity? = null
    private var activeCutout: EnvironmentCutout? = null
    private val backgroundPortal = checkNotNull(surface.components.get<PortalComponent>())
    private var renderedOpenings = emptyList<EnvironmentCutoutOpening>()
    private var renderedEye: Vector3? = null
    private var closed = false

    fun attach(scene: ImmersiveScene) {
        check(!closed && order == null)
        scene.owner.addChild(root)
        order = EnvironmentDrawOrder(scene, root, listOf(surface))
    }

    fun updateEnvironmentVisibility(visible: Boolean) {
        if (environmentVisible == visible) return
        environmentVisible = visible
        syncCutoutVisibility()
    }

    fun updateDrawingFade(drawing: Boolean, time: Long) {
        val target = if (drawing) 0f else 1f
        if (!environmentVisible || drawingOpacity == target) {
            drawingFade = null
        } else if (drawingFade?.target != target) {
            drawingFade = EnvironmentFade(drawingOpacity, target)
        }
        val alpha = drawingFade?.advance(time) ?: target
        if (alpha == drawingOpacity) return
        drawingOpacity = alpha
        sceneryOpacity.opacity = alpha
        syncEnvironmentSurface()
    }

    private fun syncEnvironmentSurface() {
        val target = if (environmentHiddenForDrawing || activeCutout != null) {
            emptyWorld ?: Entity().also { empty ->
                root.addChild(empty)
                empty.components.set(PortalWorldComponent())
                emptyWorld = empty
            }
        } else world
        if (backgroundPortal.targetEntity != target) backgroundPortal.targetEntity = target
        syncCutoutVisibility()
    }

    private fun syncCutoutVisibility() {
        activeCutout?.present(environmentVisible && !environmentHiddenForDrawing, drawingOpacity < 1f)
    }

    fun updateOpenings(openings: List<EnvironmentCutoutOpening>, eye: Vector3) {
        val previous = renderedEye
        val shift = previous?.let { eye - it }
        val eyeMoved = shift == null || shift.x * shift.x + shift.y * shift.y + shift.z * shift.z >= .0004f
        if (openings == renderedOpenings && (openings.size <= 1 || !eyeMoved)) return
        if (openings.isEmpty()) {
            activeCutout?.close()
        } else {
            val model = EnvironmentCutoutUnion.mesh(openings, eye)
            val cutout = activeCutout
            if (cutout == null) openEnvironmentCutout(model) else cutout.update(model)
        }
        syncEnvironmentSurface()
        renderedOpenings = openings
        renderedEye = eye
    }

    private fun openEnvironmentCutout(model: MeshModel) {
        val cutout = EnvironmentCutout()
        try {
            cutout.attach(model)
            activeCutout = cutout
        } catch (failure: Exception) {
            cutout.close()
            throw failure
        }
    }

    /** Keep the original full-sphere VST pass; only the virtual environment changes its mesh. */
    private inner class EnvironmentCutout : AutoCloseable {
        private val virtualSurface = Entity()
        private var environmentMesh: MeshResource? = null

        fun attach(model: MeshModel) {
            root.addChild(virtualSurface)
            virtualSurface.enabled = false
            update(model)
            virtualSurface.components.set(PortalComponent(world, doubleSide = true, allowClipping = false,
                allowEntityCrossing = false, backgroundMode = PortalBackgroundMode.SOLID_COLOR))
            val background = checkNotNull(surface.components.get<DrawOrderGroupComponent>())
            virtualSurface.components.set(DrawOrderGroupComponent(background.drawOrderGroup, background.order + 1))
        }

        fun present(visible: Boolean, fading: Boolean) {
            if (!visible) {
                if (virtualSurface.enabled) virtualSurface.enabled = false
                return
            }
            val portal = checkNotNull(virtualSurface.components.get<PortalComponent>())
            // The scenery fades inside this portal. Its backing pixels need real video during the fade.
            val mode = if (fading) PortalBackgroundMode.PASSTHROUGH else PortalBackgroundMode.SOLID_COLOR
            if (portal.backgroundMode != mode) portal.backgroundMode = mode
            if (!virtualSurface.enabled) virtualSurface.enabled = true
        }

        fun update(model: MeshModel) {
            val current = environmentMesh
            val component = virtualSurface.components.get<ModelComponent>()
            if (current != null && current.replaceWithMeshModel(model)) {
                checkNotNull(component).mesh = current
                return
            }
            val replacement = MeshResource.createWithMeshModel(model, name = "environment-shell")
            try {
                replacement.toGlobal()
                if (component == null) virtualSurface.components.set(ModelComponent(replacement, material))
                else component.mesh = replacement
            } catch (failure: Exception) {
                replacement.close()
                throw failure
            }
            environmentMesh = replacement
            current?.close()
        }

        override fun close() {
            if (activeCutout === this) activeCutout = null
            try { virtualSurface.destroy() }
            finally { environmentMesh?.close(); environmentMesh = null }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        activeCutout?.close()
        order?.close(); order = null
        try { if (root.valid) root.destroy() }
        finally { try { material.close() } finally { mesh.close() } }
    }

    companion object {
        const val RADIUS_M = 32f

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
                val sphere = MeshResource.createSphere(RADIUS_M).also { mesh = it; it.toGlobal() }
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
