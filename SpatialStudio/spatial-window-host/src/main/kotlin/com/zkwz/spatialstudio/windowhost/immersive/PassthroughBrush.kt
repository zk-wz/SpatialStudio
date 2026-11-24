package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The animated tip is centered on the tracked drawing point. */
internal class PassthroughBrush(private val scene: ImmersiveScene, family: PassthroughDrawing) : AutoCloseable {
    private val tip = Entity().also { it.enabled = false; scene.owner.addChild(it) }
    private val trail = PassthroughRiftSurface(scene, family, "passthrough-brush-stroke", 0L)
    private val orb = PassthroughTipOrb(scene, tip, family)
    private val tipTransform = checkNotNull(tip.components.get<TransformComponent>())
    private var tipPressed = false
    private var tipViewer: Vector3? = null

    fun moveTip(point: Vector3?, eye: Vector3? = null, pressed: Boolean = false) {
        if (point != null && tipTransform.position != point) tipTransform.position = point
        if (eye != null) tipViewer = scene.owner.convertPositionTo(eye, null)
        tipPressed = pressed
        if (tip.enabled != (point != null)) tip.enabled = point != null
    }

    fun updateTrail(points: List<Vector3>, eye: Vector3) {
        if (points.size < 2) return
        trail.replace(passthroughRiftTrailMesh(points, eye))
        trail.entity.enabled = true
    }

    fun tick(time: Long, reducedMotion: Boolean) {
        val wave = if (reducedMotion) 0f else sin((time % 900_000_000L) * (2f * PI.toFloat() / 900_000_000f))
        if (trail.entity.enabled) trail.opacity(.92f + .07f * wave)
        if (tip.enabled) orb.tick(time, tipPressed, reducedMotion, tipViewer)
    }

    fun hideTrail() { trail.entity.enabled = false }

    override fun close() {
        trail.close()
        orb.close()
        tip.destroy()
    }
}

private class PassthroughTipOrb(scene: ImmersiveScene, private val root: Entity, family: PassthroughDrawing) : AutoCloseable {
    private val assets = scene.resources.orb
    private val shell = ShellOrbSurface(scene, root, assets.mesh(TIP_RADIUS_M), assets.drawingTipShell, family, 1L)
    private val core = ShellOrbSurface(scene, root, scene.resources.surfaceMesh, assets.drawingTipLight, family, 2L)
    private val particles = List(6) { index ->
        ShellOrbSurface(scene, root, scene.resources.surfaceMesh, assets.drawingTipLight, family, 3L + index)
    }
    private val pinch = ShellScalarMotion(0f)
    private var phase = 0.0
    private var lastFrame: Long? = null

    init { present(0f, reducedMotion = false, viewer = null) }

    fun tick(time: Long, pressed: Boolean, reducedMotion: Boolean, viewer: Vector3?) {
        val elapsed = (time - (lastFrame ?: time)).coerceIn(0L, 33_000_000L)
        lastFrame = time
        pinch.target(if (pressed) 1f else 0f, time, reducedMotion)
        pinch.tick(time)
        val amount = pinch.value.coerceIn(0f, 1f)
        if (!reducedMotion) {
            phase = (phase + elapsed * (2 * PI / 4_600_000_000.0)) % (2 * PI)
        }
        present(amount, reducedMotion, viewer)
    }

    private fun present(amount: Float, reducedMotion: Boolean, viewer: Vector3?) {
        val angle = if (reducedMotion) 0.0 else phase
        val facing = viewer?.let { shellFacingViewer(Vector3.ZERO, root.convertPositionFrom(it, null)) }
        shell.opacity.opacity = .78f - .30f * amount
        core.opacity.opacity = .49f + .51f * amount
        core.transform.scaleVector = Vector3(.0085f + .004f * amount)
        if (facing != null) core.transform.quaternion = facing

        val spread = .007f - .0046f * amount
        for ((index, particle) in particles.withIndex()) {
            val seed = index * 1.71
            // Independent paths let the points drift through the volume without forming a ring.
            particle.transform.position = Vector3(
                .77f * sin(2 * angle + seed).toFloat(),
                .66f * cos(angle + 1.34 * seed).toFloat(),
                .54f * sin(3 * angle + .86 * seed).toFloat(),
            ) * spread
            val flicker = if (reducedMotion) 0f else sin(5 * angle + 2.4 * seed).toFloat()
            particle.transform.scaleVector = Vector3(.0033f + .00045f * flicker)
            particle.opacity.opacity = .69f + .18f * amount + .13f * flicker
            if (facing != null) particle.transform.quaternion = facing
        }
    }

    override fun close() {
        particles.forEach { it.close() }
        core.close()
        shell.close()
    }

    private companion object {
        const val TIP_RADIUS_M = .010f
    }
}
