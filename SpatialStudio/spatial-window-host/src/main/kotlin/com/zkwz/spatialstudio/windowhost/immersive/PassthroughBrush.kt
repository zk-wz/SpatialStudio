package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3

/** Tip and persistent stroke use the same particle mesh and material. */
internal class PassthroughBrush(scene: ImmersiveScene, family: PassthroughDrawing) : AutoCloseable {
    private val trail = PassthroughParticleTrail(scene, family)
    private val tip = PassthroughTipParticles(scene, family)

    fun moveTip(point: Vector3?, eye: Vector3? = null, pressed: Boolean = false) {
        if (eye != null) trail.setViewer(eye)
        tip.move(point, eye, pressed)
    }

    fun appendTrail(point: Vector3, time: Long) = trail.append(point, time)

    fun tick(time: Long, reducedMotion: Boolean) {
        trail.tick(time, reducedMotion)
        tip.tick(time, reducedMotion)
    }

    fun hideTrail() = trail.hide()

    override fun close() {
        try { trail.close() } finally { tip.close() }
    }
}
