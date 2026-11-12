package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs

/**
 * Pure insertion resolver for a TILED member drag. It reads the committed slot rects only; the
 * actual width/height solve stays in [ShellDesktopController.Move], so this never duplicates size
 * policy. A small boundary hysteresis keeps a fast sweep from flickering between neighbours.
 */
internal object ShellTiledDragTarget {
    const val HYSTERESIS_M = .025

    private class TargetColumn(
        val column: ShellColumn,
        val left: Double,
        val right: Double,
        val members: List<Pair<WindowId, ShellRect>>,
    ) {
        val center get() = (left + right) / 2
    }

    fun destination(
        row: ShellDesktopRow,
        plan: ShellDesktopPlan,
        dragged: WindowId,
        centerX: Double,
        centerY: Double,
        previous: ShellDestination.Workspace?,
    ): ShellDestination.Workspace? {
        if (!centerX.isFinite() || !centerY.isFinite()) return null
        val original = plan.topology.membership[dragged] as? ShellMembership.Tiled
        val originalRect = plan.windows[dragged]?.rect
        if (original != null && originalRect != null &&
            centerX in (originalRect.left - HYSTERESIS_M)..(originalRect.right + HYSTERESIS_M)) {
            val originalColumn = row.columns.firstOrNull { it.id == original.column }
            if (originalColumn != null && originalColumn.members.size == 1) return null
        }
        val columns = ArrayList<TargetColumn>(row.columns.size)
        for (column in row.columns) {
            val members = column.members.mapNotNull { slot ->
                if (slot.id == dragged) null else plan.windows[slot.id]?.rect?.let { slot.id to it }
            }
            if (members.isEmpty()) continue
            val rect = members.first().second
            columns += TargetColumn(column, rect.left, rect.right, members)
        }
        if (columns.isEmpty()) return null

        var target = previous?.column?.let { id -> columns.firstOrNull { it.column.id == id } }
        if (target == null || centerX !in (target.left - HYSTERESIS_M)..(target.right + HYSTERESIS_M)) {
            target = columns.filter { centerX in it.left..it.right }.minByOrNull { abs(centerX - it.center) }
        }
        if (target == null) {
            val previousColumn = previous?.column?.let { id -> columns.firstOrNull { it.column.id == id } }
            if (previousColumn != null &&
                (abs(centerX - previousColumn.left) <= HYSTERESIS_M || abs(centerX - previousColumn.right) <= HYSTERESIS_M)) {
                target = previousColumn
            }
        }
        if (target == null) {
            val index = columns.count { it.center < centerX }
            return ShellDestination.Workspace(row.id, null, index)
        }

        var index = target.members.indexOfFirst { it.second.y < centerY }
        if (index < 0) index = target.members.size
        val previousIndex = previous?.takeIf { it.column == target.column.id }?.index
        if (previousIndex != null && previousIndex in 0..target.members.size && abs(index - previousIndex) <= 1) {
            val boundary = if (previousIndex < target.members.size) target.members[previousIndex].second.y
                else target.members.last().second.bottom
            if (abs(centerY - boundary) <= HYSTERESIS_M) index = previousIndex
        }
        if (original?.column == target.column.id) {
            val full = row.columns.firstOrNull { it.id == target.column.id }?.members?.map { it.id } ?: return null
            val reordered = target.members.mapTo(ArrayList(target.members.size + 1)) { it.first }
            reordered.add(index.coerceIn(0, reordered.size), dragged)
            if (reordered == full) return null
        }
        return ShellDestination.Workspace(row.id, target.column.id, index)
    }
}
