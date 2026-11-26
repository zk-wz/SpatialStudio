package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

/** Two ordinary mesh batches: settled particles do not need animated mesh updates. */
internal class PassthroughParticleTrail(private val scene: ImmersiveScene, private val family: PassthroughDrawing) : AutoCloseable {
    private val sampler = PassthroughTrailSampler()
    private val texture = scene.resources.passthroughParticleTextures.particle
    private val settled = lazy { surface("passthrough-particles-settled", 0L) }
    private val recent = lazy { surface("passthrough-particles-recent", 1L) }
    private var settledParticles = emptyList<PassthroughTrailParticle>()
    private var dirty = false
    private var live = false
    private var lastTick = 0L
    private var lastReducedMotion = false
    private var viewer: Vector3? = null

    fun setViewer(eye: Vector3) { viewer = eye }

    private fun surface(name: String, order: Long) = PassthroughMeshSurface(scene, family, name, order,
        passthroughParticleMaterial(texture))

    fun append(point: Vector3, time: Long) {
        val size = sampler.values.size
        val last = sampler.values.lastOrNull()
        sampler.append(point, time)
        if (size != sampler.values.size || last != sampler.values.lastOrNull()) dirty = true
    }

    fun tick(time: Long, reducedMotion: Boolean) {
        val modeChanged = reducedMotion != lastReducedMotion
        if ((!dirty && !live && !modeChanged) || (!modeChanged && time - lastTick < 33_000_000L)) return
        lastTick = time
        lastReducedMotion = reducedMotion
        dirty = false
        val (stable, active) = sampler.values.partition { reducedMotion || it.age(time) >= 1f }
        val decorations = sampler.activeDecorations(time)
        val moving = if (reducedMotion) active else active + decorations
        if (stable != settledParticles || modeChanged) {
            settledParticles = stable
            if (stable.isNotEmpty()) {
                settled.value.replace(passthroughParticleMesh(stable, time, true))
                settled.value.entity.enabled = true
            } else if (settled.isInitialized()) settled.value.entity.enabled = false
        }
        live = moving.isNotEmpty()
        if (live) {
            recent.value.replace(passthroughParticleMesh(moving, time, false, viewer))
            recent.value.entity.enabled = true
        } else if (recent.isInitialized()) recent.value.entity.enabled = false
    }

    fun hide() {
        sampler.clear()
        settledParticles = emptyList()
        dirty = false
        live = false
        if (settled.isInitialized()) settled.value.entity.enabled = false
        if (recent.isInitialized()) recent.value.entity.enabled = false
    }

    override fun close() {
        hide()
        if (settled.isInitialized()) settled.value.close()
        if (recent.isInitialized()) recent.value.close()
    }
}
