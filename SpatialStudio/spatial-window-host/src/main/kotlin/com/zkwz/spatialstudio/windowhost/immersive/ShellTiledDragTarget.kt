package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs

/** A horizontal drop either offers a height-feasible stack preview or exchanges two columns. */
internal sealed interface ShellTiledDrop {
    data class Move(val destination: ShellDestination.Workspace) : ShellTiledDrop
    data class Swap(val column: ShellColumnId) : ShellTiledDrop
}

/**
 * Pure drop resolver in row-surface arc coordinates. It never uses a flat screen X or a vertical
 * axis shortcut: a close approach first offers a stack (when the real heights fit), and crossing
 * the target column's centre turns that approach into a column exchange.
 */
internal object ShellTiledDragTarget {
    const val EDGE_MARGIN_M = .10
    const val CENTER_HYSTERESIS_M = .02

    private class TargetColumn(val column: ShellColumn, val center: Double, val halfWidth: Double,
        val members: List<Pair<WindowId, ShellRect>>) {
        val left get() = center - halfWidth
        val right get() = center + halfWidth
        fun near(arc: Double) = arc >= left - EDGE_MARGIN_M && arc <= right + EDGE_MARGIN_M
    }

    fun destination(
        row: ShellDesktopRow,
        plan: ShellDesktopPlan,
        dragged: WindowId,
        arc: Double,
        previous: ShellTiledDrop?,
        canStack: (ShellColumn) -> Boolean,
    ): ShellTiledDrop? {
        if (!arc.isFinite()) return null
        val original = plan.topology.membership[dragged] as? ShellMembership.Tiled ?: return null
        val sourceColumn = row.columns.firstOrNull { it.id == original.column } ?: return null
        val geometry = plan.tiledGeometry?.rows?.get(row.id) ?: return null
        val sourcePosition = geometry.positions[dragged] ?: return null
        val sourceArc = geometry.arcs[sourcePosition]
        val columns = ArrayList<TargetColumn>(row.columns.size)
        for (column in row.columns) {
            if (column.id == sourceColumn.id) continue
            val first = column.members.firstOrNull { plan.windows[it.id]?.interactive == true } ?: continue
            val position = geometry.positions[first.id] ?: continue
            val rect = geometry.rects[position]
            val members = column.members.mapNotNull { slot ->
                plan.windows[slot.id]?.rect?.let { slot.id to it }
            }
            if (members.isEmpty()) continue
            columns += TargetColumn(column, geometry.arcs[position], rect.width / 2, members)
        }
        if (columns.isEmpty()) return null

        val previousColumn = (previous as? ShellTiledDrop.Move)?.destination?.column
            ?: (previous as? ShellTiledDrop.Swap)?.column
        var target = previousColumn?.let { id -> columns.firstOrNull { it.column.id == id } }
        if (target == null || !target.near(arc)) {
            target = columns.filter { it.near(arc) }.minByOrNull { abs(arc - it.center) }
        }
        if (target == null) return null

        val sourceSingle = sourceColumn.members.size == 1
        val targetSingle = target.column.members.size == 1
        // The source's body centre must pass the target's centre before an exchange wins over the
        // stack preview. A small hysteresis keeps a hand near the boundary from flickering.
        var passed = if (sourceArc < target.center) arc >= target.center else arc <= target.center
        if (previous is ShellTiledDrop.Move && abs(arc - target.center) <= CENTER_HYSTERESIS_M) passed = false
        if (previous is ShellTiledDrop.Swap && abs(arc - target.center) <= CENTER_HYSTERESIS_M) passed = true

        if (!passed) {
            if (!canStack(target.column)) return null
            // Append below the target's current members; the visible ghost is the dragged member's
            // landing slot, so a height-feasible pair gets a grey combined preview before a swap.
            return ShellTiledDrop.Move(ShellDestination.Workspace(row.id, target.column.id, target.members.size))
        }
        if (targetSingle && sourceSingle) return ShellTiledDrop.Swap(target.column.id)
        // A multi-member source/target is not silently split by a horizontal sweep.
        return null
    }
}
