package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** Initial poses only. The real Stage scheduler owns all subsequent free and attached motion. */
internal object WindowArcPlacement {
    const val GapMeters = .20f

    fun facingPose(position: Vector3, eye: Vector3): ShellPose {
        val offset=position-eye
        val distance=sqrt(offset.x*offset.x+offset.y*offset.y+offset.z*offset.z)
        return ShellPose(position,shellFacingViewer(position,eye),ModelWindowPlacement.poseScale(distance))
    }

    /** Each new window occupies its actual horizontal viewing interval, including the toolbar. */
    private class Arc(private val eye: Vector3, reference: Vector3) {
        private val radius=hypot((reference.x-eye.x).toDouble(),(reference.z-eye.z).toDouble())
        private val bearing=atan2((reference.x-eye.x).toDouble(),(eye.z-reference.z).toDouble())
        fun gap(meters: Float)=atan2(meters.toDouble(),radius)

        fun pose(angle: Double,y: Float): ShellPose {
            val yaw=bearing+angle
            val position=Vector3(eye.x+(radius*sin(yaw)).toFloat(),y,eye.z-(radius*cos(yaw)).toFloat())
            return facingPose(position,eye)
        }

        private fun angle(point: Vector3): Double {
            val offset=atan2((point.x-eye.x).toDouble(),(eye.z-point.z).toDouble())-bearing
            return atan2(sin(offset),cos(offset))
        }

        fun span(pose: ShellPose,geometry: ModelGeometry): ClosedFloatingPointRange<Double> {
            val chrome=ShellFrameLayout.chromeRect(geometry.heightM)
            val corners=geometry.corners()+listOf(
                Vector3(chrome.left,chrome.bottom,ModelWindowChrome.PLANE_Z_M),
                Vector3(chrome.right,chrome.bottom,ModelWindowChrome.PLANE_Z_M),
                Vector3(chrome.left,chrome.top,ModelWindowChrome.PLANE_Z_M),
                Vector3(chrome.right,chrome.top,ModelWindowChrome.PLANE_Z_M))
            val center=angle(pose.position)
            val angles=corners.map {corner ->
                val offset=angle(pose.compose(ShellPose(corner)).position)-center
                center+atan2(sin(offset),cos(offset))
            }
            return angles.min()..angles.max()
        }

        /** Keep the real lower body edge above the navigation heading and cue clearance,
         * accounting for the ordinary distance scale and the viewer-facing pitch. */
        fun above(bottom: Float,geometry: ModelGeometry,fit: Float=1f): ShellPose {
            var y=bottom+geometry.heightM*fit/2f
            repeat(6) {
                val pose=pose(0.0,y)
                val lower=pose.rotation.rotateVector(Vector3(0f,-geometry.heightM*pose.scale*fit/2f,0f)).y
                y=bottom-lower
            }
            return pose(0.0,y)
        }
    }

    /** Centre the complete projected row, including narrow windows whose title is wider
     * than their body. Only the spatial scale changes when fitting a large batch. */
    fun entryRow(eye: Vector3, reference: Vector3, bottom: Float, sizes: List<ModelGeometry>,
        occupied: List<Pair<ShellPose, ModelGeometry>> = emptyList()): List<ShellPose> {
        if (sizes.isEmpty()) return emptyList()
        val arc = Arc(eye, reference)
        val limit = Math.toRadians(144.0)
        var fit = minOf(1f, 1.45f / sizes.maxOf { it.heightM })
        val reserved = occupied.map { (pose, size) -> arc.span(pose, size) }
        // First fit the batch to the forward arc. Then move individual new windows into
        // nearby gaps, without moving a window whose pose the user already chose.
        repeat(5) { attempt ->
            val bases = sizes.map { arc.above(bottom, it, fit) }
            val spans = sizes.mapIndexed { i, size ->
                val base = bases[i]
                arc.span(base.copy(scale = base.scale * fit), size)
            }
            val gap = arc.gap(.10f * fit)
            val width = spans.sumOf { it.endInclusive - it.start } + gap * (sizes.size - 1)
            if (width > limit && attempt < 4) {
                fit *= minOf(.95f, (limit / width).toFloat())
                return@repeat
            }
            var edge = -width / 2
            val blocked = reserved.toMutableList()
            return spans.mapIndexed { i, span ->
                val target = edge - span.start
                edge += span.endInclusive - span.start + gap
                val angle = if (reserved.isEmpty()) target else {
                    val candidates = mutableListOf(target)
                    for (other in blocked) {
                        candidates += other.start - gap - span.endInclusive
                        candidates += other.endInclusive + gap - span.start
                    }
                    val nearest = candidates.filter { center ->
                        blocked.none { other ->
                            center + span.endInclusive > other.start - gap + 1e-6 &&
                                center + span.start < other.endInclusive + gap - 1e-6
                        }
                    }.minByOrNull { kotlin.math.abs(it - target) } ?: target
                    blocked += (nearest + span.start)..(nearest + span.endInclusive)
                    nearest
                }
                val pose = arc.pose(angle, bases[i].position.y)
                pose.copy(scale = pose.scale * fit)
            }
        }
        return emptyList()
    }

    /** Unequal widths are packed outwards around the middle window, not along a flat tangent. */
    fun row(eye: Vector3,reference: Vector3,bodyBottom: Float,geometries: List<ModelGeometry>,
        gapMeters: Float=GapMeters): List<ShellPose> {
        val arc=Arc(eye,reference)
        val bases=geometries.map {arc.above(bodyBottom,it)}
        val spans=bases.zip(geometries).map { (pose,geometry) -> arc.span(pose,geometry) }
        val angles=DoubleArray(geometries.size)
        val middle=geometries.size/2
        val gap=arc.gap(gapMeters)
        for(index in middle-1 downTo 0) {
            angles[index]=angles[index+1]+spans[index+1].start-gap-spans[index].endInclusive
        }
        for(index in middle+1 until geometries.size) {
            angles[index]=angles[index-1]+spans[index-1].endInclusive+gap-spans[index].start
        }
        return bases.mapIndexed {index,base ->arc.pose(angles[index],base.position.y)}
    }

    /** A later independent practice window starts beside the actual existing lesson objects.
     * Previously placed windows keep their user-controlled positions and rotations. */
    fun beside(eye: Vector3,main: ShellPose,geometry: ModelGeometry,
        occupied: List<Pair<ShellPose,ModelGeometry>>,left: Boolean,
        gapMeters: Float=GapMeters): ShellPose {
        val arc=Arc(eye,main.position)
        val y=main.position.y-.12f*main.scale
        val base=arc.pose(0.0,y)
        val span=arc.span(base,geometry)
        val bounds=occupied.map { (pose,size) ->arc.span(pose,size) }
        val gap=arc.gap(gapMeters)
        val angle=if(left)bounds.minOf {it.start}-gap-span.endInclusive
            else bounds.maxOf {it.endInclusive}+gap-span.start
        return arc.pose(angle,y)
    }
}

/** Root scale changes never shift the orb's actual centre or the title/ball midpoint. */
internal fun onboardingNavigationRoot(title:ShellPose,orbLocal:Vector3,titleOffset:Float,scale:Float):ShellPose {
    val orb=title.position-title.rotation.rotateVector(Vector3(0f,titleOffset*scale,0f))
    return ShellPose(orb-title.rotation.rotateVector(orbLocal*scale),title.rotation,scale)
}

internal fun onboardingNavigationRescale(root:ShellPose,orbLocal:Vector3,scale:Float):ShellPose {
    val orb=root.compose(ShellPose(orbLocal)).position
    return root.copy(position=orb-root.rotation.rotateVector(orbLocal*scale),scale=scale)
}
