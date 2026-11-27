package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.pico.spatial.core.math.Vector3
import kotlin.math.round

/** Cards stay transparent to scenery, but all later drawn faces cut a hard aperture in earlier faces. */
internal data class NavigationOcclusionFace(val key: Any, val pose: NavigationCardPose)

private fun pointsBounds(points: List<Offset>) = Rect(
    points.minOf { it.x }, points.minOf { it.y }, points.maxOf { it.x }, points.maxOf { it.y },
)

private fun convexHull(points: List<Offset>): List<Offset> {
    val sorted = points.distinct().sortedWith(compareBy<Offset> { it.x }.thenBy { it.y })
    if (sorted.size < 3) return sorted
    fun cross(a: Offset, b: Offset, c: Offset): Float =
        (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)
    fun half(values: List<Offset>) = buildList {
        for (point in values) {
            while (size >= 2 && cross(this[size - 2], last(), point) <= 0f) removeAt(lastIndex)
            add(point)
        }
    }
    return half(sorted).dropLast(1) + half(sorted.asReversed()).dropLast(1)
}

/**
 * Project the front rounded outline onto each receiver's actual plane. The union hull of the
 * nominal eye range covers both views of the mono raster, rather than leaving the opposite eye's
 * lower-card rim visible. The final GPU pass adds a narrow pixel margin for antialiasing.
 */
internal fun navigationCardOcclusions(
    faces: List<NavigationOcclusionFace>,
    eyes: List<Vector3>,
): Map<Any, List<List<Offset>>> {
    if (faces.size < 2 || eyes.isEmpty()) return emptyMap()
    val outlines = faces.map { face -> NavigationCardGeometry.collisionOutline.map(face.pose::world) }
    val projectedBounds = outlines.map { outline ->
        pointsBounds(eyes.flatMap { eye -> outline.map { NavigationCardGeometry.project(it, eye) } })
    }
    val halfWidth = NavigationCardGeometry.CardWidth / 2f
    val halfHeight = NavigationCardGeometry.CardHeight / 2f
    val receiverBounds = Rect(-halfWidth, -halfHeight, halfWidth, halfHeight).inflate(1.5f)
    return buildMap {
        faces.forEachIndexed { index, receiver ->
            val apertures = buildList {
                for (front in index + 1 until faces.size) {
                    if (!projectedBounds[index].inflate(2f).overlaps(projectedBounds[front])) continue
                    val points = eyes.flatMap { eye -> outlines[front].mapNotNull { receiver.pose.pointOnRay(eye, it) } }
                    if (points.size < 3 || !pointsBounds(points).overlaps(receiverBounds)) continue
                    val hull = convexHull(points)
                    if (hull.size < 3) continue
                    // Sub-dp stable coordinates avoid repainting when only tracking noise changed.
                    add(hull.map { point ->
                        Offset(round((point.x / NavigationCardGeometry.CardWidth + .5f) * 512f) / 512f,
                            round((point.y / NavigationCardGeometry.CardHeight + .5f) * 512f) / 512f)
                    })
                }
            }
            if (apertures.isNotEmpty()) put(receiver.key, apertures)
        }
    }
}
