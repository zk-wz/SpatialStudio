package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs

/** Immutable per-target geometry. Mesh, collision, pixels and input consume the same revision. */
internal data class ModelGeometry(val widthPx: Int, val heightPx: Int, val revision: Long, val widthM: Float = 1.2f,
    private val physicalHeightM: Float? = null,
    /** The Host raster's effective UI density relative to the ordinary Spatial density. */
    val hostRenderScale: Float = 1f) {
    init { require(widthPx > 0 && heightPx > 0 && widthM > 0f) }
    val heightM get() = physicalHeightM ?: (widthM * heightPx / widthPx)
    fun pixels(p: Vector3) = Pair((p.x / widthM + .5f) * widthPx, (.5f - p.y / heightM) * heightPx)
    fun contains(p: Vector3) = abs(p.x) <= widthM / 2 && abs(p.y) <= heightM / 2
    fun corners() = listOf(Vector3(-widthM/2, heightM/2, 0f), Vector3(widthM/2, heightM/2, 0f),
        Vector3(widthM/2, -heightM/2, 0f), Vector3(-widthM/2, -heightM/2, 0f))
}

/** On-demand census of owner-tracked Surface targets; pixels are dimensions, not allocated bytes or queue slots. */
internal class ModelSurfaceTargets {
    class Bucket {
        var count=0; private set
        var pixels=0L; private set
        fun add(width: Int,height: Int) {count++;pixels+=width.toLong()*height}
    }
    val active=Bucket()
    val candidate=Bucket()
    val awaitingRetirement=Bucket()
}
