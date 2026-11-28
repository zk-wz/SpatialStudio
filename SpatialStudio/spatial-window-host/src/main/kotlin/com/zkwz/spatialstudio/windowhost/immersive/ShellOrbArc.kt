package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.ecs.resource.MeshModel
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.math.Vector2
import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Unit sphere. The ink and luminous volume share one centerline; neither follows the camera. */
internal class ShellOrbArc(front: Boolean) : AutoCloseable {
    val ink: MeshResource
    val glow: MeshResource

    init {
        val surface = Strips(1)
        val volume = Strips(Planes)
        val atlasStart = if (front) .04f else .54f
        val tilt = if (front) .47f else .39f
        val offset = if (front) .08f else -.19f
        val curve = if (front) .13f else -.14f
        val extent = if (front) 2.18f else 2.02f
        for (i in 0..Segments) {
            val t = i * (2f / Segments) - 1f
            val q = extent * t
            val a = q + (if (front) PI * .5 else PI * 1.5)
            val lat = offset + tilt * sin(q) + curve * cos(2f * q)
            val slope = tilt * cos(q) - 2f * curve * sin(2f * q)
            val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
            val cl = cos(lat); val sl = sin(lat)
            val normal = Vector3(cl * ca, sl, cl * sa)
            val side = Vector3(cl * sl * ca - slope * sa, -cl * cl, cl * sl * sa + slope * ca) / sqrt(cl * cl + slope * slope)
            val end = ((1f - t * t) * 1.8f).coerceIn(0f, 1f)
            val taper = end * end * (3f - 2f * end)
            val u = atlasStart + .42f * taper
            val halfWidth = .085f * (.55f + .45f * taper)
            val inverseRadius = 1f / sqrt(1f + halfWidth * halfWidth)
            surface.pair(0, i, normal * inverseRadius, side * (halfWidth * inverseRadius), u)
            for (j in 0 until Planes) {
                val direction = side * planeCos[j] + normal * planeSin[j]
                volume.pair(j, i, normal, direction * (GlowReach * (.55f + .45f * taper)), u)
            }
        }
        val side = if (front) "front" else "rear"
        ink = surface.mesh("navigation-$side-ink")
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

    override fun close() { glow.close(); ink.close() }

    companion object {
        const val GlowReach = .27f
        private const val Segments = 64
        private const val Planes = 4
        private val planeSin = FloatArray(Planes) { sin(it * PI / Planes).toFloat() }
        private val zeroUV = Vector2(0f, 0f)
        private val planeCos = FloatArray(Planes) { cos(it * PI / Planes).toFloat() }
    }
}
