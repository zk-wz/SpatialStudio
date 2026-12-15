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
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

/** A fixed environment opening. It owns no window chrome, input target or drag lease. */
internal class PassthroughAperture(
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
    private val placement = PassthroughPlacement(id, initialPlacement, restored, scope,
        scene.roomSensing::canMeasure, ::estimateDistance) { scene.passthroughView()?.stereo }
    private val motion = PassthroughOpeningMotion()
    var retired = false
        private set
    val savedPlacement get() = placement.opening?.takeUnless { preparing || retiring }
    val openingAnimationRunning get() = motion.running
    private val highlight = lazy { PassthroughRegionHighlight(scene, this) }

    private suspend fun estimateDistance(current: EnvironmentCutoutOpening): Float? {
        val origin = scene.owner.convertPositionTo(current.origin, null)
        val forward = scene.owner.convertPositionTo(current.origin + current.forward, null) - origin
        val eye = scene.placementPose()?.position ?: origin
        val samples = current.depthSamples().map { scene.owner.convertPositionTo(it, null) }
        val nearest = scene.roomSensing.measure(PassthroughDepthQuery(eye, origin, forward, samples)) ?: return null
        return (nearest - SURFACE_GAP_M).coerceIn(ModelWindowLimits.MIN_DISTANCE_M, AUTO_DISTANCE_CAP_M)
    }

    fun pauseMeasurement() {
        placement.pause()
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
        motion.setVisible(false)
        clearHighlight()
    }

    fun present(time: Long, reducedMotion: Boolean, concealed: Boolean): EnvironmentCutoutOpening? {
        val current = placement.present() ?: return null
        motion.setVisible(!retiring && !concealed)
        val scale = motion.advance(time, reducedMotion)
        if (scale <= .001f) {
            if (retiring) retired = true
            clearHighlight()
            return null
        }
        preparing = false
        if (highlight.isInitialized()) highlight.value.tick(time)
        return if (scale == 1f) current else current.copy(presentationScale = scale)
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

/** A visible frame resolves an accepted stroke even when optional room sensing is unavailable. */
internal class PassthroughPlacement(
    private val id: Long,
    initial: EnvironmentCutoutOpening,
    restored: Boolean,
    private val scope: CoroutineScope,
    private val canMeasure: () -> Boolean,
    private val estimate: suspend (EnvironmentCutoutOpening) -> Float?,
    private val stereo: () -> PassthroughStereoView?,
) {
    private var draft = initial.takeUnless { restored }
    var opening = initial.takeIf { restored }
        private set
    private var measurement: Job? = null

    fun present(): EnvironmentCutoutOpening? {
        val current = draft ?: return opening
        if (measurement == null) measurement = scope.launch {
            val canScan = canMeasure()
            val fields = mapOf("region_id" to id.toString(), "scan_available" to canScan.toString())
            val distance = if (canScan) {
                StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "passthrough_measurement",
                    result = "started", fields = fields)
                try { estimate(current) }
                catch (cancelled: CancellationException) { throw cancelled }
                catch (_: Exception) { null }
            } else null
            // A paused/cancelled scan must not publish a late SDK result.
            ensureActive()
            opening = current.copy(distance = distance ?: current.distance, stereoView = stereo() ?: current.creationStereoView)
            draft = null
            StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, "passthrough_measurement",
                result = if (distance == null) "fallback" else "measured", fields = fields)
        }
        return opening
    }

    fun pause() {
        measurement?.cancel()
        measurement = null
    }
}

/** Both directions use the same fixed-plane outline scale, never changing its saved geometry. */
internal class PassthroughOpeningMotion {
    private var start: Long? = null
    private var from = 0f
    private var target = 1f
    private var scale = 0f
    val running get() = scale != target

    fun setVisible(visible: Boolean) {
        val next = if (visible) 1f else 0f
        if (target == next) return
        from = scale
        target = next
        start = null
    }

    fun advance(time: Long, reducedMotion: Boolean): Float {
        if (scale == target) return target
        val elapsed = time - (start ?: time.also { start = it })
        // Let growth remain visible as the existing 650ms scenery fade completes.
        val duration = if (reducedMotion) 90_000_000L else if (target == 0f) 360_000_000L else 900_000_000L
        scale = target + (from - target) * passthroughRemovalScale(elapsed, duration)
        return scale
    }
}

internal fun passthroughRemovalScale(elapsed: Long, duration: Long): Float =
    1f - FastOutSlowInEasing.transform((elapsed.toFloat() / duration).coerceIn(0f, 1f))

/** Selection feedback only: a small, input-free outline fades away after identification. */
private class PassthroughRegionHighlight(scene: ImmersiveScene, family: PassthroughAperture) : AutoCloseable {
    private val material = UnlitMaterial.create(BlendingMode.TRANSPARENT).apply {
        setBaseColor(Color4(.16f, .85f, 1f, 1f))
        setApplyToneMapping(false)
        setCullingMode(MaterialCullingMode.NONE)
        setDepthTest(false)
        setDepthWrite(false)
        toGlobal()
    }
    private val surface = StageEffectMesh(scene, family, "passthrough-region-identification", 0L, material)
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
        if (!surface.entity.enabledInHierarchy) return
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
