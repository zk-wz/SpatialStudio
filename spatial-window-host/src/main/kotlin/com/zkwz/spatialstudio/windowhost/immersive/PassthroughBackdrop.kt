package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.annotation.ExperimentalSpatialApi
import com.pico.spatial.core.ecs.DrawOrderGroupComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.PortalComponent
import com.pico.spatial.core.ecs.PortalWorldComponent
import com.pico.spatial.core.ecs.portal.PortalBackgroundMode
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.AssetBundle
import com.pico.spatial.core.ecs.resource.Material
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PortalMaterial
import com.pico.spatial.core.math.Color3
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
    private lateinit var scene: ImmersiveScene
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private class FeatherAsset(val bundle: AssetBundle, val material: Material) : AutoCloseable {
        override fun close() {
            try { bundle.releaseResource(FEATHER_KEY) } finally {
                try { material.close() } finally { bundle.close() }
            }
        }
    }
    private var featherAsset: Result<FeatherAsset>? = null
    private var environmentVisible = false
    private var photoSurface: Entity? = null
    private val cutoutOwners by lazy(LazyThreadSafetyMode.NONE) { listOf(realWorld(), world) }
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
            // Both portal worlds draw foreground models; neither may reintroduce surfaces behind an opening.
            cutoutOwners
        } else emptyList()
    private val backgroundPortal = checkNotNull(surface.components.get<PortalComponent>())
    private var renderedOpenings = emptyList<EnvironmentCutoutOpening>()
    private var closed = false

    fun attach(scene: ImmersiveScene) {
        check(!closed && order == null)
        this.scene = scene
        scene.owner.addChild(root)
        order = EnvironmentDrawOrder(scene, root, listOf(surface))
        scope.launch {
            var acquired: FeatherAsset? = null
            try {
                withContext(Dispatchers.IO) {
                    val bundle = AssetBundle.load("asset://materials/PassthroughFeather.bundle")
                    try {
                        // The backdrop outlives every individual aperture/coverage entity.
                        // Keep its shared material across removal of the last opening and scene switches.
                        val feather = bundle.loadMaterial(FEATHER_KEY)
                        feather.toGlobal()
                        acquired = FeatherAsset(bundle, feather)
                    } catch (failure: Exception) { bundle.close(); throw failure }
                }
                featherAsset = Result.success(checkNotNull(acquired))
                acquired = null
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (failure: Exception) { featherAsset = Result.failure(failure) }
            finally { acquired?.close() }
        }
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
        activeCutout?.present(environmentVisible && !environmentHiddenForDrawing, drawingOpacity)
    }

    val modelOpenings get() = if (passthroughModelOwners.isEmpty()) emptyList() else renderedOpenings

    fun updateOpenings(openings: List<EnvironmentCutoutOpening>): Boolean {
        // Only the immutable regions or their entrance/removal animation change geometry.
        if (openings == renderedOpenings) return true
        if (openings.isEmpty()) {
            activeCutout?.close()
        } else {
            val feather = featherAsset?.getOrThrow()?.material ?: return false
            val cutout = activeCutout
            if (cutout == null) openEnvironmentCutout(openings, feather) else cutout.update(openings)
        }
        syncEnvironmentSurface()
        renderedOpenings = openings
        return true
    }

    private fun openEnvironmentCutout(openings: List<EnvironmentCutoutOpening>, feather: Material) {
        val cutout = EnvironmentCutout(photoSurface, feather)
        try {
            cutout.attach(openings)
            activeCutout = cutout
        } catch (failure: Exception) {
            cutout.close()
            throw failure
        }
    }

    /** The eraser is in the virtual target world, never a foreground quad on the main Stage. */
    private inner class EnvironmentCutout(private val photo: Entity?, private val feather: Material) : AutoCloseable {
        private val corePortal = Entity()
        private val bandOwner = Entity()
        private val coverage = Entity()
        private val photoBandPortal = photo?.let { Entity() }
        private val photoAlpha = photo?.let { OpacityControllerComponent(1f) }
        private val core = EnvironmentApertureMesh(if (photo == null) "environment-shell" else "photo-real-opening")
        private val band = EnvironmentApertureMesh("environment-feather-band")
        private var bandOrder: EnvironmentDrawOrder? = null

        fun attach(openings: List<EnvironmentCutoutOpening>) {
            root.addChild(corePortal)
            world.addChild(bandOwner)
            bandOwner.addChild(coverage)
            corePortal.enabled = false
            bandOwner.enabled = false
            photoBandPortal?.let { it.enabled = false; root.addChild(it) }
            update(openings)
            val background = checkNotNull((photo ?: surface).components.get<DrawOrderGroupComponent>())
            fun portal(leaf: Entity, target: Entity, slot: Int) {
                leaf.components.set(PortalComponent(target, doubleSide = true, allowClipping = false,
                    allowEntityCrossing = false, backgroundMode = PortalBackgroundMode.PASSTHROUGH))
                leaf.components.set(DrawOrderGroupComponent(background.drawOrderGroup, background.order + slot))
            }
            // The real core wins over any intersecting photo band. The virtual target also needs
            // VST backing at full immersion; SOLID_COLOR would mix the feather with black.
            portal(corePortal, if (photo == null) world else realWorld(), if (photo == null) 1 else 2)
            bandOrder = EnvironmentDrawOrder(scene, bandOwner, listOf(coverage), featherBand = true)
            if (photo != null) {
                // Keep the direct-Stage photo. Only the narrow local portal sees this second draw
                // of the original depth mesh, UVs and GPU texture.
                val source = checkNotNull(photo.components.get<ModelComponent>())
                val copy = Entity()
                bandOwner.addChild(copy)
                copy.components.set(ModelComponent(source.mesh, source.materials.toList().toTypedArray()))
                copy.components.set(checkNotNull(photoAlpha))
                val pose = checkNotNull(copy.components.get<TransformComponent>())
                pose.position = photo.convertPositionTo(Vector3.ZERO, root)
                pose.quaternion = photo.convertRotationTo(Quat(), root)
                val ordering = checkNotNull(coverage.components.get<DrawOrderGroupComponent>())
                copy.components.set(DrawOrderGroupComponent(ordering.drawOrderGroup, ordering.order))
                coverage.components.set(DrawOrderGroupComponent(ordering.drawOrderGroup, ordering.order + 1))
                portal(checkNotNull(photoBandPortal), world, 1)
            }
        }

        fun present(visible: Boolean, opacity: Float) {
            if (corePortal.enabled != visible) corePortal.enabled = visible
            if (bandOwner.enabled != visible) bandOwner.enabled = visible
            photoBandPortal?.let { if (it.enabled != visible) it.enabled = visible }
            photoAlpha?.let { if (it.opacity != opacity) it.opacity = opacity }
        }

        fun update(openings: List<EnvironmentCutoutOpening>) {
            core.update(if (photo != null) EnvironmentCutoutUnion.openingMesh(openings) else EnvironmentCutoutUnion.mesh(openings)) {
                corePortal.bindApertureMesh(it, material)
            }
            band.update(environmentFeatherBand(openings)) {
                coverage.bindApertureMesh(it, feather)
                photoBandPortal?.bindApertureMesh(it, material)
            }
        }

        override fun close() {
            if (activeCutout === this) activeCutout = null
            bandOrder?.close()
            corePortal.destroy()
            photoBandPortal?.destroy()
            bandOwner.destroy()
            band.close()
            core.close()
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        scope.cancel()
        activeCutout?.close()
        order?.close(); order = null
        try { if (root.valid) root.destroy() }
        finally {
            featherAsset?.getOrNull()?.close()
            try { material.close() } finally { mesh.close() }
        }
    }

    companion object {
        const val RADIUS_M = 32f
        private const val FEATHER_KEY = "Scenes/Feather/Root/Coverage"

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
