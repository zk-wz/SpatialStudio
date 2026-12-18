package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Vector3
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** The same small set of slots continuously births, orbits, and expires particles. */
internal class PassthroughTipMotion {
    private companion object {
        const val PRIMARY_COUNT = 24
        const val SPARK_COUNT = 8
        const val GOLDEN_ANGLE = 2.39996323f
        const val TAU = 6.283185307f
    }

    val particles = List(PRIMARY_COUNT + SPARK_COUNT) { index ->
        val seed = index * .61803398875f + .17f
        val colorSeed = seed - floor(seed)
        val spark = index >= PRIMARY_COUNT
        PassthroughTrailParticle(Vector3.ZERO, Vector3.ZERO,
            if (spark) .00105f + colorSeed * .00045f else .00125f + colorSeed * .00050f,
            colorSeed, 0L, if (spark) Vector3.ZERO else null)
    }

    private data class Orbit(
        val axis: Vector3, val u: Vector3, val v: Vector3,
        val latitude: Float, val speed: Float, val lifetime: Float, val release: Float,
        val spread: Float, val drift: Float, val drag: Float, val start: Float,
    )

    // A coherent tilted vortex: all axes point to the same hemisphere, with
    // modest individual tilts and different orbital latitudes and speeds.
    private val mainAxis = Vector3(0f, .62f, sqrt(1f - .62f * .62f))
    private val mainU = Vector3(1f, 0f, 0f)
    private val mainV = cross(mainAxis, mainU)

    private val orbits = Random(0x53A7).let { random ->
        List(particles.size) {
            val azimuth = random.nextFloat() * TAU
            val cosTilt = 1f - random.nextFloat() * (1f - cos(.38397244f))
            val sinTilt = sqrt(1f - cosTilt * cosTilt)
            val axis = mainAxis * cosTilt + (mainU * cos(azimuth) + mainV * sin(azimuth)) * sinTilt
            val perpendicular = mainU - axis * dot(mainU, axis)
            val u = perpendicular / sqrt(dot(perpendicular, perpendicular))
            val v = cross(axis, u)
            Orbit(axis, u, v, random.nextFloat() * 1.64f - .82f,
                (.65f + 2.45f * random.nextFloat()) * .80f,
                .70f + .46f * random.nextFloat(),
                .60f + .18f * random.nextFloat(),
                .87f + .19f * random.nextFloat(),
                .006f + .007f * random.nextFloat(),
                3f + 3f * random.nextFloat(), random.nextFloat() * TAU)
        }
    }

    fun rotationAxis(index: Int) = orbits[index].axis

    private fun dot(a: Vector3, b: Vector3) = a.x * b.x + a.y * b.y + a.z * b.z
    private fun cross(a: Vector3, b: Vector3) = Vector3(
        a.y * b.z - a.z * b.y, a.z * b.x - a.x * b.z, a.x * b.y - a.y * b.x)

    fun lifetime(index: Int) = orbits[index].lifetime
    fun rotationRate(index: Int) = orbits[index].speed
    fun releaseProgress(index: Int) = orbits[index].release

    fun lifeProgress(index: Int, phase: Float): Float {
        val cycle = phase / lifetime(index) + (index + .5f) / particles.size
        return cycle - floor(cycle)
    }

    fun appearance(index: Int, phase: Float, pressed: Float, reducedMotion: Boolean): PassthroughParticleAppearance {
        val particle = particles[index]
        val orbit = orbits[index]
        val t = if (reducedMotion) 0f else phase
        val life = if (reducedMotion) .45f else lifeProgress(index, t)
        val cycle = floor(t / orbit.lifetime + (index + .5f) / particles.size)
        val orbitLife = minOf(life, orbit.release)
        val angularSpeed = TAU * orbit.speed
        val angle = orbit.start + cycle * GOLDEN_ANGLE + angularSpeed * orbitLife * orbit.lifetime
        val horizontal = sqrt(1f - orbit.latitude * orbit.latitude)
        val direction = orbit.axis * orbit.latitude +
            (orbit.u * cos(angle) + orbit.v * sin(angle)) * horizontal
        val tangent = orbit.u * -sin(angle) + orbit.v * cos(angle)
        val bloom = (life / .28f).coerceIn(0f, 1f)
        val outward = bloom * bloom * (3f - 2f * bloom)
        val spread = (.0085f - .0038f * pressed) * orbit.spread +
            if (particle.decorative) .0012f else 0f
        val radius = outward * spread
        val leaving = ((life - orbit.release) / (1f - orbit.release)).coerceIn(0f, 1f)
        val flight = (life - orbit.release).coerceAtLeast(0f) * orbit.lifetime
        // Match the orbital tangent at release, then slow the escaping particle
        // with drag whilst it drifts further out. There is no jump at departure.
        val coast = (1f - exp(-orbit.drag * flight)) / orbit.drag
        val radialDrift = orbit.drift * leaving * leaving
        val center = direction * (radius + radialDrift) +
            tangent * (spread * horizontal * angularSpeed * coast)
        // A brief birth spark, independent from the longer lifetime fade.
        val flashPhase = (1f - life * orbit.lifetime / .14f).coerceIn(0f, 1f)
        val flash = if (reducedMotion) 0f else flashPhase * flashPhase * (3f - 2f * flashPhase)
        val shimmer = if (reducedMotion) .5f else maxOf(flash,
            .5f + .5f * sin(life * (12f + orbit.speed * 5f) + particle.seed * 37f))
        // Keep the particles visible while orbiting. The fading atlas reaches
        // zero only after the escaping portion of the trajectory.
        val age = if (reducedMotion) .68f - .38f * pressed
            else if (life < orbit.release) .32f * life / orbit.release
            else .32f + .68f * leaving
        return PassthroughParticleAppearance(center, age * (1f - flash), shimmer,
            transient = !reducedMotion, birthFlash = flash)
    }
}

/** One ordinary mesh, translated with every hand sample and refreshed at the trail's cadence. */
internal class PassthroughTipParticles(scene: ImmersiveScene, family: PassthroughDrawing) : AutoCloseable {
    private val surface = StageEffectMesh(scene, family, "passthrough-particle-tip", 2L,
        passthroughParticleMaterial(scene.resources.passthroughParticleTextures.particle))
    private val transform = checkNotNull(surface.entity.components.get<TransformComponent>())
    private val motion = PassthroughTipMotion()
    private val pinch = ShellScalarMotion(0f)
    private var eye: Vector3? = null
    private var pressed = false
    private var phase = 0f
    private var lastFrame: Long? = null
    private var lastMeshAt: Long? = null
    private var lastMode: Boolean? = null
    private var lastPressed = false

    fun move(point: Vector3?, viewer: Vector3?, pressed: Boolean) {
        if (viewer != null) eye = viewer
        this.pressed = pressed
        if (point == null) {
            surface.entity.enabled = false
            lastFrame = null
            lastMeshAt = null
        } else {
            if (transform.position != point) transform.position = point
            surface.entity.enabled = true
        }
    }

    fun tick(time: Long, reducedMotion: Boolean) {
        if (!surface.entity.enabledInHierarchy) return
        val elapsed = (time - (lastFrame ?: time)).coerceIn(0L, 33_000_000L)
        lastFrame = time
        pinch.target(if (pressed) 1f else 0f, time, reducedMotion)
        pinch.tick(time)
        val amount = pinch.value.coerceIn(0f, 1f)
        if (!reducedMotion) phase += elapsed / 1_000_000_000f * (1f + .65f * amount)
        val changed = lastMode != reducedMotion || lastPressed != pressed
        val previous = lastMeshAt
        if (!changed && previous != null && (reducedMotion || time - previous < 33_000_000L)) return
        lastMode = reducedMotion
        lastPressed = pressed
        lastMeshAt = time
        val viewer = eye?.let { it - transform.position }
        surface.replace(passthroughParticleMesh(motion.particles, time, reducedMotion, viewer) { index ->
            motion.appearance(index, phase, amount, reducedMotion)
        })
    }

    override fun close() = surface.close()
}
