package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

internal const val TRAIL_PARTICLE_LIMIT = 480
internal const val TRAIL_PARTICLE_LIFE_NS = 1_100_000_000L
internal const val TRAIL_PARTICLE_SPACING = 1f / 135f
private const val PARTICLE_RADIUS = .0035f
private const val POSITION_JITTER = .007f

internal enum class PassthroughParticleShape { CRYSTAL, SHARD, STAR, SLIVER }

private fun fraction(value: Float) = value - floor(value)

internal data class PassthroughTrailParticle(val anchor: Vector3, val offset: Vector3,
    val radius: Float, val seed: Float, val bornAt: Long, val outward: Vector3? = null) {
    val decorative get() = outward != null
    // Stable per-particle shape and orientation; aging never resamples the visual identity.
    private val form = fraction(seed * 13.417f + .37f)
    val shape = if (decorative) {
        if (form < .72f) PassthroughParticleShape.STAR else PassthroughParticleShape.SLIVER
    } else {
        if (form < .72f) PassthroughParticleShape.CRYSTAL else PassthroughParticleShape.SHARD
    }
    val orientation = EulerAngles(
        fraction(seed * 37.271f + .19f) * 360f,
        fraction(seed * 53.713f + .61f) * 360f,
        fraction(seed * 79.137f + .43f) * 360f,
    ).toQuat()
    val starRoll = fraction(seed * 29.143f) * 2f * PI.toFloat()
    fun age(time: Long) = ((time - bornAt) / TRAIL_PARTICLE_LIFE_NS.toFloat()).coerceIn(0f, 1f)
    fun position(time: Long, reducedMotion: Boolean): Vector3 {
        val center = anchor + offset
        if (reducedMotion) return center
        val t = age(time)
        outward?.let { return center + it * (t * (2f - t)) }
        if (t == 1f) return center
        // A small local flutter, never a ballistic spark that leaves the drawn contour.
        val wave = sin(PI.toFloat() * t) * .0025f
        val phase = seed * 2f * PI.toFloat()
        return center + Vector3(sin(phase + 5f * t), sin(phase * 1.7f + 4f * t),
            sin(phase * 2.3f - 3f * t)) * wave
    }

    fun shimmer(time: Long, reducedMotion: Boolean): Float {
        if (reducedMotion) return .5f
        val t = age(time)
        val seconds = (time - bornAt).coerceAtLeast(0L) / 1_000_000_000f
        val flash = .5f + .5f * sin(seconds * 9f + seed * 60f)
        // Converge to the resting value as the bright portion settles.
        return .5f + (flash - .5f) * (1f - t)
    }
}

/** Distance-based emission independent of sample rate; the entire contour survives long strokes. */
internal class PassthroughTrailSampler(private val random: Random = Random.Default) {
    private val particles = ArrayList<PassthroughTrailParticle>()
    val values: List<PassthroughTrailParticle> get() = particles
    private val decorations = ArrayList<PassthroughTrailParticle>()
    fun activeDecorations(time: Long): List<PassthroughTrailParticle> {
        decorations.removeAll { it.age(time) >= 1f }
        return decorations
    }
    private var previous: Vector3? = null
    private var spacing = TRAIL_PARTICLE_SPACING
    private var untilNext = spacing

    fun append(point: Vector3, time: Long) {
        val start = previous
        previous = point
        if (start == null) {
            emit(point, time)
            return
        }
        val delta = point - start
        val distance = sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z)
        var traveled = untilNext
        while (traveled <= distance) {
            emit(start + delta * (traveled / distance), time)
            traveled += spacing
        }
        untilNext = traveled - distance
    }

    private fun emit(anchor: Vector3, time: Long) {
        if (particles.size == TRAIL_PARTICLE_LIMIT) {
            // Unlike the reference's transient ring buffer, retain the beginning of a drawn frame.
            val retained = particles.filterIndexed { index, _ -> index % 2 == 0 }
            particles.clear()
            particles.addAll(retained)
            spacing *= 2f
        }
        fun jitter() = (random.nextFloat() * 2f - 1f) * POSITION_JITTER
        particles += PassthroughTrailParticle(anchor, Vector3(jitter(), jitter(), jitter()),
            PARTICLE_RADIUS * (.7f + random.nextFloat() * .6f), random.nextFloat(), time)
        // An occasional loose group originates independently of the persistent trace.
        if (random.nextFloat() < .09f) repeat(if (random.nextFloat() < .4f) 2 else 1) {
            val angle = random.nextFloat() * 2f * PI.toFloat()
            val y = random.nextFloat() * 2f - 1f
            val horizontal = sqrt(1f - y * y)
            val direction = Vector3(cos(angle) * horizontal, y, sin(angle) * horizontal)
            decorations += PassthroughTrailParticle(anchor, direction * (.012f + .009f * random.nextFloat()),
                PARTICLE_RADIUS * (.45f + .35f * random.nextFloat()), random.nextFloat(), time,
                outward = direction * (.018f + .012f * random.nextFloat()))
        }
    }

    fun clear() {
        particles.clear()
        decorations.clear()
        previous = null
        spacing = TRAIL_PARTICLE_SPACING
        untilNext = spacing
    }
}

/** Closed, low-poly fragments with outward-wound triangles; all share the existing particle material. */
private data class ParticleGeometry(val vertices: List<Vector3>, val indices: IntArray)

private fun crystalGeometry(length: Float, width: Float, depth: Float) = ParticleGeometry(
    listOf(Vector3(0f, length, 0f), Vector3(0f, -length, 0f),
        Vector3(width, 0f, 0f), Vector3(0f, 0f, depth),
        Vector3(-width, 0f, 0f), Vector3(0f, 0f, -depth)),
    intArrayOf(0,3,2, 0,4,3, 0,5,4, 0,2,5, 1,2,3, 1,3,4, 1,4,5, 1,5,2),
)

private val crystal = crystalGeometry(1.34f, .68f, .62f)
private val sliver = crystalGeometry(1.65f, .35f, .28f)
private val shard = ParticleGeometry(
    listOf(Vector3(0f, 1.30f, 0f), Vector3(-.70f, -.65f, -.50f),
        Vector3(.72f, -.53f, -.30f), Vector3(.06f, -.82f, .68f)),
    intArrayOf(0,2,1, 0,3,2, 0,1,3, 1,2,3),
)

private val star = run {
    val perimeter = List(8) { index ->
        val angle = index * PI.toFloat() / 4f
        val radius = if (index % 2 == 0) 1.45f else .31f
        Vector3(radius * cos(angle), radius * sin(angle), 0f)
    }
    val vertices = listOf(Vector3(0f, 0f, .16f), Vector3(0f, 0f, -.16f)) + perimeter
    val indices = buildList {
        repeat(8) { i ->
            val a = i + 2
            val b = (i + 1) % 8 + 2
            add(0); add(a); add(b)
            add(1); add(b); add(a)
        }
    }.toIntArray()
    ParticleGeometry(vertices, indices)
}

private fun PassthroughParticleShape.geometry() = when (this) {
    PassthroughParticleShape.CRYSTAL -> crystal
    PassthroughParticleShape.SHARD -> shard
    PassthroughParticleShape.STAR -> star
    PassthroughParticleShape.SLIVER -> sliver
}

internal const val TRAIL_COLOR_STEPS = 64
internal const val TRAIL_SHIMMER_STEPS = 16
internal const val TRAIL_AGE_STEPS = 128
internal const val TRAIL_TEXTURE_VARIANT_WIDTH = TRAIL_COLOR_STEPS * TRAIL_SHIMMER_STEPS
internal const val TRAIL_CORE_TEXTURE_WIDTH = TRAIL_TEXTURE_VARIANT_WIDTH * 2
internal const val TRAIL_HALO_TILE = 64
internal const val TRAIL_HALO_STEPS = 16
internal const val TRAIL_TEXTURE_WIDTH = TRAIL_CORE_TEXTURE_WIDTH + TRAIL_HALO_TILE * TRAIL_HALO_STEPS

/** A sharp birth flash plus irregular smaller glints during the existing lifetime. */
internal fun passthroughParticleSparkle(age: Float, shimmer: Float): Float {
    val birth = (1f - age / .22f).coerceIn(0f, 1f)
    val peak = shimmer * shimmer * shimmer * shimmer
    return (birth * birth + (1f - age) * .58f * peak).coerceIn(0f, 1f)
}

internal fun passthroughParticleColor(seed: Float, shimmer: Float, age: Float, decorative: Boolean): Int {
    // Palette values are display RGB: vivid blue, clear sky blue and pale ice cyan.
    val blend = if (seed <= .5f) seed * 2f else seed * 2f - 1f
    fun mix(low: Float, mid: Float, high: Float) =
        if (seed <= .5f) low + (mid - low) * blend else mid + (high - mid) * blend
    val glint = passthroughParticleSparkle(age, shimmer)
    val shade = .84f + .16f * shimmer
    fun channel(base: Float, flash: Float) =
        ((base * shade + (flash - base * shade) * glint) * 255f).roundToInt()
    val red = channel(mix(.10f, .15f, .48f), .95f)
    val green = channel(mix(.43f, .72f, .93f), .985f)
    val blue = channel(1f, 1f)
    val alpha = (passthroughParticleOpacity(age, decorative) * 255f).roundToInt()
    return (alpha shl 24) or (red shl 16) or (green shl 8) or blue
}

internal fun passthroughParticleOpacity(age: Float, decorative: Boolean = false): Float {
    val fade = 1f - age.coerceIn(0f, 1f)
    // Keep the frame legible until it is committed, unlike a purely transient music effect.
    return if (decorative) .9f * fade * fade else .72f + .28f * fade * fade
}

/** The tip can supply orbital samples; the trail keeps its original age and drift. */
internal data class PassthroughParticleAppearance(val center: Vector3, val age: Float, val shimmer: Float,
    val transient: Boolean = false, val birthFlash: Float = 0f)

internal fun passthroughParticleMesh(particles: List<PassthroughTrailParticle>, time: Long,
    reducedMotion: Boolean, viewer: Vector3? = null,
    appearance: ((Int) -> PassthroughParticleAppearance)? = null): MeshModel {
    val positions = ArrayList<Vector3>(particles.size * 10)
    val indices = ArrayList<Int>(particles.size * 48)
    val uv = ArrayList<Vector2>(particles.size * 10)
    for ((index, particle) in particles.withIndex()) {
        val sample = appearance?.invoke(index)
        val center = sample?.center ?: particle.position(time, reducedMotion)
        val age = sample?.age ?: if (reducedMotion) 1f else particle.age(time)
        val shimmerValue = sample?.shimmer ?: particle.shimmer(time, reducedMotion)
        val flash = sample?.birthFlash ?: 0f
        val energy = maxOf(passthroughParticleSparkle(age, shimmerValue), flash)
        val halo = (energy * (TRAIL_HALO_STEPS - 1)).roundToInt()
        // The small blue halo is a quad in the same dynamic mesh, never a separate entity.
        if (viewer != null && !reducedMotion && halo > 0) {
            val facing = shellFacingViewer(center, viewer)
            val extent = particle.radius * (1.70f + .85f * energy + 1.65f * flash)
            val offset = positions.size
            positions += center + facing.rotateVector(Vector3(-extent, -extent, 0f))
            positions += center + facing.rotateVector(Vector3(extent, -extent, 0f))
            positions += center + facing.rotateVector(Vector3(extent, extent, 0f))
            positions += center + facing.rotateVector(Vector3(-extent, extent, 0f))
            val left = (TRAIL_CORE_TEXTURE_WIDTH + halo * TRAIL_HALO_TILE + .5f) / TRAIL_TEXTURE_WIDTH
            val right = left + (TRAIL_HALO_TILE - 1f) / TRAIL_TEXTURE_WIDTH
            val bottom = .5f + .5f / TRAIL_AGE_STEPS
            val top = 1f - .5f / TRAIL_AGE_STEPS
            uv += Vector2(left, bottom); uv += Vector2(right, bottom)
            uv += Vector2(right, top); uv += Vector2(left, top)
            indices += listOf(offset, offset + 1, offset + 2, offset, offset + 2, offset + 3)
        }
        val first = positions.size
        val color = (particle.seed * (TRAIL_COLOR_STEPS - 1)).roundToInt()
        val shimmer = (shimmerValue * (TRAIL_SHIMMER_STEPS - 1)).roundToInt()
        val transient = sample?.transient ?: particle.decorative
        val texel = color + shimmer * TRAIL_COLOR_STEPS + if (transient) TRAIL_TEXTURE_VARIANT_WIDTH else 0
        // Mirror the age rows so bitmap Y orientation does not reverse particle aging.
        val coord = Vector2((texel + .5f) / TRAIL_TEXTURE_WIDTH,
            .5f + .5f * age * (1f - 1f / TRAIL_AGE_STEPS))
        val geometry = particle.shape.geometry()
        val rotation = if (particle.shape == PassthroughParticleShape.STAR && viewer != null) {
            shellFacingViewer(center, viewer).times(Quat(Vector3(0f, 0f, 1f), particle.starRoll))
        } else particle.orientation
        geometry.vertices.forEach { vertex ->
            positions += center + rotation.rotateVector(vertex) * (particle.radius * (1f + .45f * flash))
            uv += coord
        }
        geometry.indices.forEach { indices += first + it }
    }
    return MeshModel(positions, indices, uv0 = uv)
}
