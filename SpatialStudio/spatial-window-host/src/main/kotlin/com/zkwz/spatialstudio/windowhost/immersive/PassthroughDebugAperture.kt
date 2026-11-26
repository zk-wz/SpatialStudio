package com.zkwz.spatialstudio.windowhost

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.ecs.OpacityControllerComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MaterialCullingMode
import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

internal enum class PassthroughDebugShape { RECTANGLE, POLYGON }

/** A fixed environment opening. It owns no window chrome, input target or drag lease. */
internal class PassthroughDebugAperture(
    private val scene: ImmersiveScene,
    val id: Long,
    initialPlacement: EnvironmentCutoutOpening,
    restored: Boolean = false,
) : AutoCloseable {
    var preparing by mutableStateOf(true)
        private set
    var retiring by mutableStateOf(false)
        private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var measurement: Job? = null
    private var measurementPending = !restored
    private var draft = if (restored) null else initialPlacement
    private var opening: EnvironmentCutoutOpening? = if (restored) initialPlacement else null
    private var removalStart: Long? = null
    var retired = false
        private set
    val savedPlacement get() = opening?.takeUnless { preparing || retiring }
    private val highlight = lazy { PassthroughRegionHighlight(scene, this) }

    private fun measureDistance(current: EnvironmentCutoutOpening) {
        measurementPending = false
        measurement = scope.launch {
            val distance = try {
                estimateDistance(current)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            // Freeze both the measured plane and the creation-time viewpoint; no live correction.
            opening = current.copy(distance = distance ?: current.distance,
                stereoView = scene.passthroughView()?.stereo ?: current.creationStereoView)
            draft = null
        }
    }

    private suspend fun estimateDistance(current: EnvironmentCutoutOpening): Float? {
        val activity = scene.activity as? ImmersiveWorkspaceActivity
        if (activity?.requestApertureMesh() != true) return null
        val origin = scene.owner.convertPositionTo(current.origin, null)
        val forward = scene.owner.convertPositionTo(current.origin + current.forward, null) - origin
        val eye = scene.placementPose()?.position ?: origin
        val samples = current.depthSamples().map { scene.owner.convertPositionTo(it, null) }
        val nearest = scene.passthroughRoomDepth.measure(PassthroughDepthQuery(eye, origin, forward, samples)) ?: return null
        return (nearest - SURFACE_GAP_M).coerceIn(ModelWindowLimits.MIN_DISTANCE_M, AUTO_DISTANCE_CAP_M)
    }

    fun pauseMeasurement() {
        if (measurement?.isActive == true) {
            measurement?.cancel()
            measurement = null
            measurementPending = true
        }
        clearHighlight()
    }

    fun identify() {
        savedPlacement?.let { highlight.value.show(it) }
    }

    fun clearHighlight() {
        if (highlight.isInitialized()) highlight.value.hide()
    }

    fun beginRemoval() {
        if (retiring) return
        retiring = true
        clearHighlight()
    }

    fun present(time: Long, reducedMotion: Boolean): EnvironmentCutoutOpening? {
        val current = opening
        if (current == null) {
            val pending = draft ?: return null
            if (measurementPending) measureDistance(pending)
            return null
        }
        preparing = false
        if (highlight.isInitialized()) highlight.value.tick(time)
        if (!retiring) return current
        val start = removalStart ?: time.also { removalStart = it }
        val duration = if (reducedMotion) 90_000_000L else 360_000_000L
        val scale = passthroughRemovalScale(time - start, duration)
        if (scale <= .001f) {
            retired = true
            return null
        }
        return current.copy(presentationScale = scale)
    }

    override fun close() {
        scope.cancel()
        if (highlight.isInitialized()) highlight.value.close()
    }

    companion object {
        const val INITIAL_DISTANCE_M = .5f
        const val MIN_ANGLE_DEGREES = 4f
        private const val AUTO_DISTANCE_CAP_M = .75f
        private const val SURFACE_GAP_M = .10f
    }
}

internal fun passthroughRemovalScale(elapsed: Long, duration: Long): Float =
    1f - FastOutSlowInEasing.transform((elapsed.toFloat() / duration).coerceIn(0f, 1f))

/** Selection feedback only: a small, input-free outline fades away after identification. */
private class PassthroughRegionHighlight(scene: ImmersiveScene, family: PassthroughDebugAperture) : AutoCloseable {
    private val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(.16f, .85f, 1f, 1f))
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthTest(false)
        setDepthWrite(false)
        toGlobal()
    }
    private val surface = PassthroughMeshSurface(scene, family, "passthrough-region-identification", 0L, material)
    private val opacity = OpacityControllerComponent(0f).also { surface.entity.components.set(it) }
    private var start: Long? = null
    private var previous: EnvironmentCutoutOpening? = null

    fun show(opening: EnvironmentCutoutOpening) {
        if (previous != opening) {
            surface.replace(passthroughIdentificationMesh(opening))
            previous = opening
        }
        start = null
        opacity.opacity = 0f
        surface.entity.enabled = true
    }

    fun tick(time: Long) {
        if (!surface.entity.enabled) return
        val elapsed = time - (start ?: time.also { start = it })
        val fadeIn = (elapsed / 120_000_000f).coerceIn(0f, 1f)
        val fadeOut = ((elapsed - 800_000_000L) / 420_000_000f).coerceIn(0f, 1f)
        opacity.opacity = FastOutSlowInEasing.transform(fadeIn) * (1f - FastOutSlowInEasing.transform(fadeOut))
        if (fadeOut == 1f) hide()
    }

    fun hide() { surface.entity.enabled = false; start = null }
    override fun close() = surface.close()
}

internal fun passthroughIdentificationMesh(opening: EnvironmentCutoutOpening): MeshModel {
    val inner = opening.worldOutline()
    val outer = opening.worldRim(.006f)
    val indices = buildList {
        for (i in inner.indices) {
            val j = (i + 1) % inner.size
            add(i); add(j); add(i + inner.size)
            add(j); add(j + inner.size); add(i + inner.size)
        }
    }
    return MeshModel(inner + outer, indices)
}
