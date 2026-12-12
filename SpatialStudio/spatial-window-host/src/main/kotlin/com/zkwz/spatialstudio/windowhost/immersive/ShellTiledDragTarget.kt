package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs

/** The reading window's body edges divide the receiving track into three horizontal regions. */
internal data class ShellTiledDropCenter(val index: Int, val u: Double, val left: Double, val right: Double) {
    fun destination(row: ShellDesktopRow, relativeU: Double, previous: ShellDestination.Workspace?,
        sourceIndex: Int? = null): ShellDestination.Workspace {
        val readingIndex = if (sourceIndex != null && sourceIndex < index) index - 1 else index
        val offset = relativeU - u
        val retained = previous?.takeIf { it.id == row.id && it.centerOnDrop }
        val insertion = when {
            sourceIndex == index -> index
            retained != null && abs(offset) <= ShellTiledDragTarget.LATERAL_HYSTERESIS_M -> retained.index
            offset > 0.0 -> readingIndex + 1
            offset < 0.0 -> readingIndex
            sourceIndex != null && sourceIndex > index -> readingIndex + 1
            else -> readingIndex
        }
        return ShellDestination.Workspace(row.id, insertion, centerOnDrop = true)
    }
}

internal fun ShellTiledRowGeometry.dropCenter(row: ShellDesktopRow, viewport: ShellCurvedViewport,
    track: ShellRowTrack): ShellTiledDropCenter? {
    val index = arcs.indices.minByOrNull { abs(arcs[it] - row.focusU) } ?: return null
    return bodyBounds(index, row, viewport, track)
}

private fun ShellTiledRowGeometry.bodyBounds(index: Int, row: ShellDesktopRow, viewport: ShellCurvedViewport,
    track: ShellRowTrack): ShellTiledDropCenter {
    val center = arcs[index] - row.focusU
    val offset = bodyOffsets[index]
    val bodyY = rects[index].y - offset.y
    val bodyX = -offset.x.toDouble()
    val halfWidth = bodyWidthsM[index] / 2
    return ShellTiledDropCenter(index, viewport.bodyArc(center, bodyY, bodyX, track),
        viewport.bodyArc(center, bodyY, bodyX - halfWidth, track),
        viewport.bodyArc(center, bodyY, bodyX + halfWidth, track))
}

internal fun shellPrefersTiledCenter(center: Double, left: Double, right: Double, retained: Boolean): Boolean {
    val strongestSide = maxOf(left, right)
    val hysteresis = .02 * (center + left + right)
    return center > strongestSide || retained && center + hysteresis >= strongestSide
}

internal object ShellTiledDragTarget {
    const val EDGE_MARGIN_M = .10
    const val LATERAL_HYSTERESIS_M = .02

    fun resolve(plan: ShellDesktopPlan, dragged: WindowId, hit: ShellTrackHit<ShellWorkspaceId>,
        previous: ShellDestination?): ShellDestination? =
        resolve(plan, dragged, hit.workspace, hit.relativeU, hit.localY, previous)

    fun resolve(plan: ShellDesktopPlan, dragged: WindowId, workspace: ShellWorkspaceId,
        relativeU: Double, localY: Double, previous: ShellDestination?): ShellDestination? {
        if (!relativeU.isFinite() || !localY.isFinite()) return null
        val source = plan.topology.membership[dragged] as? ShellMembership.Tiled ?: return null
        val row = plan.topology.rows.firstOrNull { it.id == workspace } ?: return null
        val geometry = plan.tiledGeometry ?: return null
        val track = geometry.tracks[workspace] ?: return null
        if (!track.comfortable || abs(localY) > track.height / 2 + EDGE_MARGIN_M) return null
        val data = geometry.rows[workspace]
        val previousDrop = (previous as? ShellDestination.Workspace)?.takeIf { it.id == workspace }
        val sourceIndex = if (workspace == source.workspace) data?.positions?.get(dragged) ?: return null else null
        val viewport = ShellCurvedViewport(plan.preferences)
        val center = data?.dropCenter(row, viewport, track)
        val sourceGeometry = geometry.rows[source.workspace]
        val halfWidth = sourceGeometry?.positions?.get(dragged)?.let { sourceGeometry.bodyWidthsM[it] / 2 }
        if (center != null && halfWidth != null) {
            // The held body follows the receiving track. Compare horizontal projected widths
            // because all three regions extend through the same vertical band.
            val bodyLeft = viewport.bodyArc(relativeU, localY, -halfWidth, track)
            val bodyRight = viewport.bodyArc(relativeU, localY, halfWidth, track)
            val width = bodyRight - bodyLeft
            val left = (center.left - bodyLeft).coerceIn(0.0, width)
            val right = (bodyRight - center.right).coerceIn(0.0, width)
            if (shellPrefersTiledCenter(width - left - right, left, right, previousDrop?.centerOnDrop == true)) {
                return center.destination(row, relativeU, previousDrop, sourceIndex)
            }
        }
        if (sourceIndex == null) {
            val index = data?.arcs?.indexOfFirst { relativeU + row.focusU < it }?.takeIf { it >= 0 } ?: row.columns.size
            return ShellDestination.Workspace(workspace, index)
        }
        data ?: return null

        val previousIndex = previousDrop?.index ?: sourceIndex
        var leftNeighbour: ShellTiledDropCenter? = null
        var rightNeighbour: ShellTiledDropCenter? = null
        var firstSlot = 0
        var lastSlot = row.columns.lastIndex
        for ((columnIndex, column) in row.columns.withIndex()) {
            if (column.id == source.column || plan.windows[column.slot.id]?.interactive != true) continue
            val position = data.positions[column.slot.id] ?: continue
            val bounds = data.bodyBounds(position, row, viewport, track)
            if (position < sourceIndex) leftNeighbour = bounds
            if (position > sourceIndex && rightNeighbour == null) rightNeighbour = bounds
            // These slots are numbered after removing the dragged column from the row.
            val index = if (columnIndex < sourceIndex) columnIndex else columnIndex - 1
            val boundary = bounds.u + if (previousIndex <= index) LATERAL_HYSTERESIS_M else -LATERAL_HYSTERESIS_M
            if (relativeU >= boundary) firstSlot = index + 1
            else lastSlot = minOf(lastSlot, index)
        }
        // Hidden columns stay in their relative order. Keep the source slot if it still falls
        // between the visible neighbours, so a drag cannot reorder it across a hidden window alone.
        val index = sourceIndex.coerceIn(firstSlot, lastSlot)
        if (center == null || center.index != sourceIndex || leftNeighbour == null || rightNeighbour == null) {
            return ShellDestination.Workspace(workspace, index)
        }

        // Measure outwards from the original centre so both directions share the same crossings.
        val direction = if (relativeU < center.u) -1 else 1
        val neighbour = if (direction < 0) leftNeighbour else rightNeighbour
        val opposite = if (direction < 0) rightNeighbour else leftNeighbour
        val outerEdge = if (direction < 0) neighbour.left else neighbour.right
        val trailingEdge = viewport.bodyArc(relativeU, localY, -direction * data.bodyWidthsM[sourceIndex] / 2, track)
        val crossedMiddle = (index - sourceIndex) * direction > 0
        val stillOverlapping = (trailingEdge - outerEdge) * direction < 0
        val replacement = if (crossedMiddle && stillOverlapping) neighbour else opposite
        return ShellDestination.Workspace(workspace, index, replacementCenter = data.ids[replacement.index])
    }
}
