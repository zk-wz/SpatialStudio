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
    private var photoSurface: Entity? = null
    private val sceneryOpacity = OpacityControllerComponent(1f)
    val scenery = Entity().also { world.addChild(it); it.components.set(sceneryOpacity) }
    private val photoSceneryOpacity = OpacityControllerComponent(1f)
    val photoScenery = Entity().also { root.addChild(it); it.components.set(photoSceneryOpacity) }
    private var drawingOpacity = 1f
    private var drawingFade: EnvironmentFade? = null
    val environmentHiddenForDrawing get() = drawingOpacity == 0f
    private var emptyWorld: Entity? = null
    private var activeCutout: EnvironmentCutout? = null
    /** Include models in both sides of the portal seam, independent of the scenery fade. */
    val passthroughModelOwners: List<Entity>
        get() = if (activeCutout != null && environmentVisible && !environmentHiddenForDrawing) {
            // Direct photographs already share the main Stage with the original
            // models; only the real-world local Portal needs a visual copy.
            listOfNotNull(emptyWorld, world.takeIf { photoSurface == null })
        } else emptyList()
    private val backgroundPortal = checkNotNull(surface.components.get<PortalComponent>())
    private var renderedOpenings = emptyList<EnvironmentCutoutOpening>()
    private var closed = false

    fun attach(scene: ImmersiveScene) {
        check(!closed && order == null)
        scene.owner.addChild(root)
        order = EnvironmentDrawOrder(scene, root, listOf(surface))
    }

    fun updateEnvironmentVisibility(visible: Boolean, photo: Entity? = null) {
        if (environmentVisible == visible && photoSurface === photo) return
        if (photoSurface !== photo) {
            activeCutout?.close()
            photoSurface = photo
            renderedOpenings = emptyList()
        }
        environmentVisible = visible
        syncEnvironmentSurface()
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
        photoSceneryOpacity.opacity = alpha
        syncEnvironmentSurface()
    }

    private fun realWorld(): Entity = emptyWorld ?: Entity().also { empty ->
        root.addChild(empty)
        empty.components.set(PortalWorldComponent())
        emptyWorld = empty
    }

    private fun syncEnvironmentSurface() {
        val target = if (environmentHiddenForDrawing || activeCutout != null) realWorld() else world
        if (backgroundPortal.targetEntity != target) backgroundPortal.targetEntity = target
        // Keep the normal photo on the main Stage. A full VST sphere is used only
        // when it is hidden; local apertures provide their own real-world Portal.
        surface.enabled = !(environmentVisible && photoSurface != null && !environmentHiddenForDrawing)
        syncCutoutVisibility()
    }

    private fun syncCutoutVisibility() {
        activeCutout?.present(environmentVisible && !environmentHiddenForDrawing, drawingOpacity < 1f)
    }

    fun updateOpenings(openings: List<EnvironmentCutoutOpening>): Boolean {
        // Only the immutable regions or their entrance/removal animation change geometry.
        if (openings == renderedOpenings) return true
        if (openings.isEmpty()) {
            activeCutout?.close()
        } else {
            val photo = photoSurface
            val model = if (photo != null) EnvironmentCutoutUnion.openingMesh(openings)
                else EnvironmentCutoutUnion.mesh(openings)
            val cutout = activeCutout
            if (cutout == null) openEnvironmentCutout(model, photo) else cutout.update(model)
        }
        syncEnvironmentSurface()
        renderedOpenings = openings
        return true
    }

    private fun openEnvironmentCutout(model: MeshModel, photo: Entity?) {
        val cutout = EnvironmentCutout(photo)
        try {
            cutout.attach(model)
            activeCutout = cutout
        } catch (failure: Exception) {
            cutout.close()
            throw failure
        }
    }

    /** Built-in scenes cut the outer shell; direct photos receive only local VST. */
    private inner class EnvironmentCutout(private val photo: Entity?) : AutoCloseable {
        private val virtualSurface = Entity()
        private var environmentMesh: MeshResource? = null

        fun attach(model: MeshModel) {
            root.addChild(virtualSurface)
            virtualSurface.enabled = false
            update(model)
            virtualSurface.components.set(PortalComponent(if (photo != null) realWorld() else world,
                doubleSide = true, allowClipping = false, allowEntityCrossing = false,
                backgroundMode = if (photo != null) PortalBackgroundMode.PASSTHROUGH else PortalBackgroundMode.SOLID_COLOR))
            // A local VST aperture sorts just after the ordinary photo Model, and
            // the entire background group remains behind the workspace windows.
            val background = checkNotNull((photo ?: surface).components.get<DrawOrderGroupComponent>())
            virtualSurface.components.set(DrawOrderGroupComponent(background.drawOrderGroup, background.order + 1))
        }

        fun present(visible: Boolean, fading: Boolean) {
            if (!visible) {
                if (virtualSurface.enabled) virtualSurface.enabled = false
                return
            }
            val portal = checkNotNull(virtualSurface.components.get<PortalComponent>())
            // The scenery fades inside this portal. Its backing pixels need real video during the fade.
            val mode = if (photo != null || fading) PortalBackgroundMode.PASSTHROUGH else PortalBackgroundMode.SOLID_COLOR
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
            val replacement = MeshResource.createWithMeshModel(model, name = if (photo != null) "photo-real-opening" else "environment-shell")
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
