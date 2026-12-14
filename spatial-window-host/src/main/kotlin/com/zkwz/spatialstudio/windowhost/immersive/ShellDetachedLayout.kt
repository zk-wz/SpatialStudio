package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

/** Local exit from a retained container; full-desktop free expansion has a separate policy. */
internal object ShellDetachedLayout {
    private data class Bounds(val left: Double, val right: Double, val bottom: Float, val top: Float)

    fun plan(visible: List<WindowId>, minimized: Set<WindowId>, facts: Map<WindowId, ShellWindowFacts>,
        memories: Map<WindowId, ShellFreeLayoutMemory?>, remaining: ShellDesktopPlan, viewer: Vector3, releaseInPlace: Boolean = false): ShellFreePlanResult {
        val windows = LinkedHashMap<WindowId, ShellPlannedWindow>()
        val rejected = ArrayList<WindowId>()
        if (!remaining.preferences.valid()) return ShellFreePlanResult(windows, emptyMap(), (visible + minimized).distinct())
        val reference = remaining.reference
        val centerYaw = atan2((reference.position.x - viewer.x).toDouble(),
            (viewer.z - reference.position.z).toDouble())
        fun angle(position: Vector3): Double {
            val yaw = atan2((position.x - viewer.x).toDouble(), (viewer.z - position.z).toDouble()) - centerYaw
            return atan2(sin(yaw), cos(yaw))
        }
        fun bounds(pose: ShellPose, rect: ShellRect): Bounds {
            val points = listOf(rect.left to rect.bottom, rect.right to rect.bottom,
                rect.right to rect.top, rect.left to rect.top).map { (x, y) ->
                pose.compose(ShellPose(Vector3(x.toFloat(), y.toFloat(), 0f))).position
            }
            val center = angle(pose.position)
            val angles = points.map { point ->
                val offset = angle(point) - center
                center + atan2(sin(offset), cos(offset))
            }
            return Bounds(angles.min(), angles.max(), points.minOf { it.y }, points.maxOf { it.y })
        }
        val managed = remaining.windows.values.mapNotNull { window ->
            val pose = window.pose ?: return@mapNotNull null
            if (!window.interactive || window.id !in remaining.topology.membership) return@mapNotNull null
            val fact = facts.getValue(window.id)
            bounds(pose, ShellFreeLayout.envelope(fact, window.size))
        }
        val occupied = managed.ifEmpty { listOf(bounds(reference,
            ShellRect(0.0, 0.0, EMPTY_REGION_WIDTH_M.toDouble(), EMPTY_REGION_HEIGHT_M.toDouble()))) }
        val left = occupied.minOf { it.left }
        val right = occupied.maxOf { it.right }
        val middle = (left + right) / 2
        val moving = (visible + minimized).toSet()
        val obstacles = facts.values.filter { it.id !in moving && it.id !in remaining.topology.membership && !it.minimized }
            .mapTo(ArrayList()) { fact -> bounds(fact.pose, ShellFreeLayout.envelope(fact,
                ShellContentSize(fact.sizing.width, fact.sizing.height))) }
        val gapM = ShellDesktopDefaults.GAP_M * reference.scale
        for (id in visible) {
            val fact = facts[id]
            if (fact == null || !fact.usable) { rejected += id; continue }
            val size = ShellFreeLayout.restoredSize(fact, memories[id])
            val footprint = ShellFreeLayout.envelope(fact, size)
            val target = if (releaseInPlace) shellReleasePose(fact.pose, viewer) else {
                val delta = fact.pose.position - viewer
                val radius = hypot(delta.x.toDouble(), delta.z.toDouble())
                val distance = sqrt(radius * radius + delta.y * delta.y).toFloat()
                val memory = memories[id]
                val scale = ModelDistanceScale(memory?.referenceDistance ?: ModelWindowPlacement.DISTANCE_M,
                    memory?.baseScale ?: 1f).factor(distance)
                fun pose(theta: Double): ShellPose {
                    val yaw = centerYaw + theta
                    val position = Vector3(viewer.x + (radius * sin(yaw)).toFloat(), fact.pose.position.y,
                        viewer.z - (radius * cos(yaw)).toFloat())
                    return ShellPose(position, shellFacingViewer(position, viewer), scale)
                }
                val centered = bounds(pose(0.0), footprint)
                val gap = atan2(gapM, radius)
                val onLeft = angle(fact.pose.position) <= middle
                var theta = if (onLeft) left - gap - centered.right else right + gap - centered.left
                // Scan the chosen lane outward; unrelated windows keep their actual poses.
                for (obstacle in if (onLeft) obstacles.sortedByDescending { it.right } else obstacles.sortedBy { it.left }) {
                    if (centered.top <= obstacle.bottom || centered.bottom >= obstacle.top) continue
                    if (theta + centered.right <= obstacle.left - gap || theta + centered.left >= obstacle.right + gap) continue
                    theta = if (onLeft) obstacle.left - gap - centered.right else obstacle.right + gap - centered.left
                }
                pose(theta)
            }
            obstacles += bounds(target, footprint)
            val local = reference.relative(target)
            windows[id] = ShellPlannedWindow(id, ShellRect(local.position.x + footprint.x * local.scale,
                local.position.y + footprint.y * local.scale, footprint.width * local.scale, footprint.height * local.scale),
                size, target, true)
        }
        for (id in minimized) {
            val fact = facts[id]
            if (fact == null || !fact.usable) { rejected += id; continue }
            val size = ShellFreeLayout.restoredSize(fact, memories[id])
            windows[id] = ShellPlannedWindow(id, ShellRect(0.0, 0.0, size.width.toDouble() / fact.pixelsPerMeter,
                size.height.toDouble() / fact.pixelsPerMeter), size, null, false)
        }
        return ShellFreePlanResult(windows, emptyMap(), rejected)
    }
}

/** A common explicit release along the current window's sightline, not a new placement search. */
internal fun shellReleasePose(start: ShellPose, viewer: Vector3?): ShellPose {
    val eye = viewer ?: start.position + start.rotation.rotateVector(
        Vector3(0f, 0f, ModelWindowPlacement.DISTANCE_M * start.scale))
    val delta = start.position - eye
    val distance = sqrt(delta.x * delta.x + delta.y * delta.y + delta.z * delta.z)
    if (distance == 0f) return start
    val next = maxOf(distance * .8f, minOf(distance, ModelWindowLimits.MIN_DISTANCE_M))
    val position = eye + delta * (next / distance)
    return ShellPose(position, shellFacingViewer(position, eye),
        ModelDistanceScale(distance, start.scale).factor(next))
}

/** A one-time owner-space orientation at placement, never continuous head following. */
internal fun shellFacingViewer(position: Vector3, viewer: Vector3): com.pico.spatial.core.math.Quat {
    val direction = viewer - position
    val horizontal = hypot(direction.x.toDouble(), direction.z.toDouble()).toFloat()
    return EulerAngles(-atan2(direction.y, horizontal) * 180f / PI.toFloat(),
        atan2(direction.x, direction.z) * 180f / PI.toFloat(), 0f).toQuat()
}
