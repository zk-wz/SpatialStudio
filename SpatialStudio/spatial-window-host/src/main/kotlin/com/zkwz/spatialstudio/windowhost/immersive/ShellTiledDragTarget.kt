package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs

/** A drag has one intent for its whole lifetime; the first clear movement locks the axis. */
internal enum class ShellTiledDragAxis { HORIZONTAL, VERTICAL }

/** A horizontal drop exchanges columns; a vertical drop only reorders inside a column. */
internal sealed interface ShellTiledDrop {
    data class Move(val destination: ShellDestination.Workspace) : ShellTiledDrop
    data class Swap(val column: ShellColumnId) : ShellTiledDrop
}

/**
 * Pure insertion resolver for a TILED member drag. A horizontal sweep is a column exchange,
 * never a hidden vertical insert; a vertical sweep is the only way to stack. Out-of-row drops
 * have no destination, so release restores the committed body instead of silently adding a
 * column or leaving a direct pose behind.
 */
internal object ShellTiledDragTarget {
    const val HYSTERESIS_M = .025
    const val AXIS_LOCK_M = .04f

    private class TargetColumn(
        val column: ShellColumn,
        val left: Double,
        val right: Double,
        val members: List<Pair<WindowId, ShellRect>>,
    ) {
        val center get() = (left + right) / 2
        fun contains(x: Double) = x in left..right
    }

    fun destination(
        row: ShellDesktopRow,
        plan: ShellDesktopPlan,
        dragged: WindowId,
        centerX: Double,
        centerY: Double,
        previous: ShellTiledDrop?,
        axis: ShellTiledDragAxis,
    ): ShellTiledDrop? {
        if (!centerX.isFinite() || !centerY.isFinite()) return null
        val original = plan.topology.membership[dragged] as? ShellMembership.Tiled ?: return null
        val columns = ArrayList<TargetColumn>(row.columns.size)
        for (column in row.columns) {
            val members = column.members.mapNotNull { slot ->
                if (slot.id == dragged) null else plan.windows[slot.id]?.rect?.let { slot.id to it }
            }
            // A source column that contained only the dragged member has no target when empty.
            if (members.isEmpty()) continue
            val rect = members.first().second
            columns += TargetColumn(column, rect.left, rect.right, members)
        }
        if (columns.isEmpty()) return null

        if (axis == ShellTiledDragAxis.HORIZONTAL) {
            val sourceColumn = row.columns.firstOrNull { it.id == original.column } ?: return null
            if (sourceColumn.members.size != 1) return null
            val previousColumn = (previous as? ShellTiledDrop.Swap)?.column
            var target = previousColumn?.let { id -> columns.firstOrNull { it.column.id == id } }
            if (target == null || !target.contains(centerX)) {
                target = columns.firstOrNull { it.contains(centerX) }
            }
            if (target == null || target.column.id == original.column || target.column.members.size != 1) return null
            return ShellTiledDrop.Swap(target.column.id)
        }

        // Vertical: only an explicit vertical sweep may stack/reorder. Do not create a new column
        // beyond either edge; release there is a cancellation back to the committed slot.
        var target = (previous as? ShellTiledDrop.Move)?.destination?.column?.let { id ->
            columns.firstOrNull { it.column.id == id }
        }
        if (target == null || !target.contains(centerX)) {
            target = columns.filter { it.contains(centerX) }.minByOrNull { abs(centerX - it.center) }
        }
        if (target == null) return null

        var index = target.members.indexOfFirst { it.second.y < centerY }
        if (index < 0) index = target.members.size
        val previousIndex = (previous as? ShellTiledDrop.Move)?.destination?.takeIf { it.column == target.column.id }?.index
        if (previousIndex != null && previousIndex in 0..target.members.size && abs(index - previousIndex) <= 1) {
            val boundary = if (previousIndex < target.members.size) target.members[previousIndex].second.y
                else target.members.last().second.bottom
            if (abs(centerY - boundary) <= HYSTERESIS_M) index = previousIndex
        }
        if (original.column == target.column.id) {
            val full = row.columns.firstOrNull { it.id == target.column.id }?.members?.map { it.id } ?: return null
            val reordered = target.members.mapTo(ArrayList(target.members.size + 1)) { it.first }
            reordered.add(index.coerceIn(0, reordered.size), dragged)
            if (reordered == full) return null
        }
        return ShellTiledDrop.Move(ShellDestination.Workspace(row.id, target.column.id, index))
    }
}
