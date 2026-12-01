package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Pre-pull UV ribbon centerline, expressed as spherical coordinates for the current mesh. */
internal data class ShellOrbPathSample(val azimuth: Float, val latitude: Float, val slope: Float)

internal fun shellOrbPath(front: Boolean, t: Float): ShellOrbPathSample {
    val centerU = if (front) .25f else .76f
    val extent = if (front) .40f else .34f
    val centerV = if (front) .49f else .55f
    val rise = if (front) .25f else -.22f
    val q = (2 * PI * extent * t).toFloat()
    val latitude = (PI * (.5f - centerV - rise * sin(q) + .064f * cos(2f * q))).toFloat()
    val slope = (PI * (-rise * cos(q) - .128f * sin(2f * q))).toFloat()
    return ShellOrbPathSample((2 * PI * centerU + q).toFloat(), latitude, slope)
}

/** Additive luminous volume following the same centerline as the spherical UV ink. */
internal class ShellOrbArc(front: Boolean) : AutoCloseable {
    val glow: MeshResource

    init {
        val volume = Strips(Planes)
        val atlasStart = if (front) .04f else .54f
        for (i in 0..Segments) {
            val t = i * (2f / Segments) - 1f
            val (a, lat, slope) = shellOrbPath(front, t)
            val ca = cos(a); val sa = sin(a)
            val cl = cos(lat); val sl = sin(lat)
            val normal = Vector3(cl * ca, sl, cl * sa)
            val side = Vector3(cl * sl * ca - slope * sa, -cl * cl, cl * sl * sa + slope * ca) / sqrt(cl * cl + slope * slope)
            val end = ((1f - t * t) * 1.8f).coerceIn(0f, 1f)
            val taper = end * end * (3f - 2f * end)
            val u = atlasStart + .42f * taper
            for (j in 0 until Planes) {
                val direction = side * planeCos[j] + normal * planeSin[j]
                volume.pair(j, i, normal, direction * (GlowReach * (.55f + .45f * taper)), u)
            }
        }
        val side = if (front) "front" else "rear"
        glow = volume.mesh("navigation-$side-glow")
    }

    private class Strips(count: Int) {
        private val vertices = Array(count * (Segments + 1) * 2) { Vector3.ZERO }
        private val uv = Array(vertices.size) { zeroUV }
        private val indices = ArrayList<Int>(count * Segments * 6)

        fun pair(strip: Int, i: Int, center: Vector3, halfWidth: Vector3, u: Float) {
            val k = 2 * (strip * (Segments + 1) + i)
            vertices[k] = center - halfWidth; vertices[k + 1] = center + halfWidth
            uv[k] = Vector2(u, 0f); uv[k + 1] = Vector2(u, 1f)
            if (i != 0) {
                indices.add(k - 2); indices.add(k); indices.add(k - 1)
                indices.add(k - 1); indices.add(k); indices.add(k + 1)
            }
        }

        fun mesh(name: String) = MeshResource.createWithMeshModel(MeshModel(vertices.asList(), indices, uv0 = uv.asList()), name = name).also { it.toGlobal() }
    }

    override fun close() { glow.close() }

    companion object {
        const val GlowReach = .27f
        private const val Segments = 64
        private const val Planes = 4
        private val planeSin = FloatArray(Planes) { sin(it * PI / Planes).toFloat() }
        private val zeroUV = Vector2(0f, 0f)
        private val planeCos = FloatArray(Planes) { cos(it * PI / Planes).toFloat() }
    }
}
