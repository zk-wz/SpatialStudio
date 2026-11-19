package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.abs
import kotlin.math.roundToInt

private const val SNAP_FRONT_REACH_M = 1.0
private const val BODY_SAMPLES_PER_AXIS = 20
private const val HALF_BODY_SAMPLES = BODY_SAMPLES_PER_AXIS * BODY_SAMPLES_PER_AXIS / 2

private class SnapCoverage(private val center: ShellTiledDropCenter? = null) {
    var count = 0
        private set
    private var uTotal = 0.0
    private var vTotal = 0.0
    private var left = 0
    private var right = 0
    val u get() = uTotal / count
    val v get() = vTotal / count

    fun add(point: ShellSnapProjection) {
        count++
        uTotal += point.u
        vTotal += point.v
        if (center != null) {
            if (point.u < center.left) left++
            else if (point.u > center.right) right++
        }
    }

    fun prefersCenter(retained: Boolean): Boolean =
        shellPrefersTiledCenter((count - left - right).toDouble(), left.toDouble(), right.toDouble(), retained)
}

private class SnapTrack(val intersect: (ShellSnapRay) -> ShellSnapProjection?,
    center: ShellTiledDropCenter? = null, val destination: (Double, SnapCoverage) -> ShellDestination) {
    val coverage = SnapCoverage(center)
}

private fun tiledSnapTracks(plan: ShellDesktopPlan, viewport: ShellCurvedViewport,
    previous: ShellDestination.Workspace?): List<SnapTrack> {
    val geometry = plan.tiledGeometry ?: return emptyList()
    val state = plan.topology
    val active = state.activeRow?.let(state.topology.rowPositions::get) ?: return emptyList()
    val newColumnWidth = ShellDesktopDefaults.MAX_WIDTH * ShellDesktopDefaults.CELL_M
    val neighbours = ShellDesktopDefaults.TILED_VISIBLE_NEIGHBOURS
    return buildList {
        for (lane in ShellRowLanes.visibleRows(state.rows.size, active).asReversed()) {
            val row = state.rows[lane.index]
            val track = geometry.tracks[row.id]?.takeIf { it.comfortable } ?: continue
            val data = geometry.rows[row.id]
            val columns = data?.let { rowGeometry ->
                rowGeometry.arcs.mapIndexed { index, arc -> arc - row.focusU to rowGeometry.rects[index].width }
            }.orEmpty()
            val focus = columns.indices.minByOrNull { abs(columns[it].first) } ?: 0
            val firstVisible = (focus - neighbours).coerceAtLeast(0)
            val lastVisible = (focus + neighbours).coerceAtMost(columns.lastIndex)
            val receivingArc = if (columns.isEmpty()) 0.0 else {
                // Include the body of a new column beyond the currently displayed outer edges.
                val left = columns[firstVisible].let { (arc, width) -> arc - width / 2 }
                val right = columns[lastVisible].let { (arc, width) -> arc + width / 2 }
                maxOf(abs(left), abs(right)) + ShellDesktopDefaults.TILED_GAP_M + newColumnWidth
            }
            val center = data?.dropCenter(row, viewport, track)
            add(SnapTrack(viewport.snapTrack(track, receivingArc), center) { u, coverage ->
                if (center != null && coverage.prefersCenter(previous?.id == row.id && previous.centerOnDrop)) {
                    return@SnapTrack center.destination(row, u, previous)
                }
                val insertion = columns.indexOfFirst { u < it.first }.takeIf { it >= 0 } ?: columns.size
                // A drop at the edge occupies the outer visible slot and lets the old edge give way.
                val firstSlot = (focus - neighbours + 1).coerceAtLeast(0)
                val lastSlot = (focus + neighbours).coerceAtMost(columns.size)
                ShellDestination.Workspace(row.id, insertion.coerceIn(firstSlot, lastSlot))
            })
            if (active == 0 && lane.index == active && columns.isNotEmpty()) {
                val above = ShellTrackLayout.layout(2, 1, viewport.radiusM,
                    bendDegrees = plan.preferences.verticalBendDegrees).first()
                if (above.comfortable)
                    add(SnapTrack(viewport.snapTrack(above, receivingArc)) { _, _ ->
                        ShellDestination.WorkspaceEdge(row.id, above = true)
                    })
            }
        }
    }
}

/** Integrate equal areas on the real body plane, even when the body is tilted in the scene. */
private inline fun sampleSnapBody(local: ShellPose, widthM: Float, heightM: Float,
    visit: (x: Double, y: Double, z: Double) -> Unit) {
    val right = local.rotation.rotateVector(Vector3(widthM * local.scale, 0f, 0f))
    val up = local.rotation.rotateVector(Vector3(0f, heightM * local.scale, 0f))
    for (row in 0 until BODY_SAMPLES_PER_AXIS) {
        val v = (row + .5) / BODY_SAMPLES_PER_AXIS - .5
        val x = local.position.x + up.x * v
        val y = local.position.y + up.y * v
        val z = local.position.z + up.z * v
        for (column in 0 until BODY_SAMPLES_PER_AXIS) {
            val u = (column + .5) / BODY_SAMPLES_PER_AXIS - .5
            visit(x + right.x * u, y + right.y * u, z + right.z * u)
        }
    }
}

internal fun shellFreeWindowSnapDestination(
    plan: ShellDesktopPlan, viewer: Vector3?, body: ShellPose, widthM: Float, heightM: Float,
    previous: ShellDestination? = null,
): ShellDestination? {
    val local = plan.reference.relative(body)
    val radius = plan.preferences.layoutDistanceM.toDouble()
    val eye = viewer?.let { plan.reference.relative(ShellPose(it)).position }
        ?: Vector3(0f, 0f, radius.toFloat())
    val frontReach = SNAP_FRONT_REACH_M / plan.reference.scale
    fun ray(x: Double, y: Double, z: Double) = ShellSnapRay(eye, x, y, z, radius, frontReach)
    fun centreRay() = local.position.let { ray(it.x.toDouble(), it.y.toDouble(), it.z.toDouble()) }
    return when (plan.topology.mode) {
        ShellDesktopMode.CANOPY -> {
            val surface = plan.preferences.canopySurface
            val coverage = SnapCoverage()
            sampleSnapBody(local, widthM, heightM) { x, y, z ->
                surface.snapProjection(ray(x, y, z))?.let(coverage::add)
            }
            if (coverage.count <= HALF_BODY_SAMPLES) return null
            val centre = surface.snapProjection(centreRay())
            ShellDestination.Canopy(((centre?.u ?: coverage.u) / surface.step).roundToInt() to
                ((centre?.v ?: coverage.v) / surface.step).roundToInt())
        }
        ShellDesktopMode.TILED -> {
            val receivers = tiledSnapTracks(plan, ShellCurvedViewport(plan.preferences), previous as? ShellDestination.Workspace)
            if (receivers.isEmpty()) return null
            sampleSnapBody(local, widthM, heightM) { x, y, z ->
                val sample = ray(x, y, z)
                var nearest: ShellSnapProjection? = null
                var owner: SnapTrack? = null
                for (receiver in receivers) {
                    val point = receiver.intersect(sample) ?: continue
                    if (nearest == null || point.t < nearest.t) {
                        nearest = point
                        owner = receiver
                    }
                }
                if (nearest != null) owner?.coverage?.add(nearest)
            }
            if (receivers.sumOf { it.coverage.count } <= HALF_BODY_SAMPLES) return null
            val receiver = receivers.maxBy { it.coverage.count }
            receiver.destination(receiver.intersect(centreRay())?.u ?: receiver.coverage.u, receiver.coverage)
        }
        ShellDesktopMode.FREEFORM, ShellDesktopMode.FOCUS -> null
    }
}
