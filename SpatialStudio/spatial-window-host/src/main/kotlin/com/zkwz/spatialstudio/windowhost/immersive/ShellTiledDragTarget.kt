package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs
import kotlin.math.min

/**
 * A drag target either reorders inside one column, splits a stacked member into a new column,
 * combines two columns vertically, or exchanges their positions. The zones are independent: the
 * outer share away from the source exchanges, the centre and near side combine, and the vertical
 * offset inside the combine zone decides the insertion seam.
 */
internal sealed interface ShellTiledDrop {
    /** Insert the dragged member into [column] at [index]; zero is the top seam. */
    data class Stack(val column: ShellColumnId, val index: Int) : ShellTiledDrop
    data class Swap(val column: ShellColumnId) : ShellTiledDrop
    /** Reorder inside the source column; [index] is the seam after removing the dragged slot. */
    data class Reorder(val index: Int) : ShellTiledDrop
    /** Pull the dragged member out into its own column before [before]; null is the row end. */
    data class Split(val before: ShellColumnId?) : ShellTiledDrop
}

/**
 * Ghost and temporary-hiding sets implied by one candidate. The UI never decides this itself: an
 * exchange keeps both bodies readable and only ghosts the dragged landing slot, while a combination
 * or a split replaces the target column bodies with ghosts because their old picture cannot show
 * the new size.
 */
internal data class ShellDropFeedback(val ghosts: Set<WindowId>, val hidden: Set<WindowId>)

internal fun shellDropFeedback(source: ShellDesktopPlan, candidate: ShellDesktopPlan,
    dragged: WindowId, drop: ShellTiledDrop): ShellDropFeedback {
    val ghosts = LinkedHashSet<WindowId>()
    val hidden = LinkedHashSet<WindowId>()
    ghosts += dragged
    val group = when (drop) {
        is ShellTiledDrop.Stack -> columnOf(candidate, drop.column)?.members?.map { it.id }
        is ShellTiledDrop.Split -> (source.topology.membership[dragged] as? ShellMembership.Tiled)
            ?.let { columnOf(source, it.column) }?.members?.map { it.id }
        is ShellTiledDrop.Swap, is ShellTiledDrop.Reorder -> null
    }.orEmpty()
    for (id in group) {
        ghosts += id
        // The dragged body follows the hand: it is never hidden, only its landing slot is grey.
        if (id == dragged) continue
        val before = source.windows[id]?.size ?: continue
        val after = candidate.windows[id]?.size ?: continue
        if (before != after) hidden += id
    }
    return ShellDropFeedback(ghosts, hidden)
}

/** Column lookup by stable id; ids are unique across the desktop, so the row is not assumed. */
private fun columnOf(plan: ShellDesktopPlan, id: ShellColumnId): ShellColumn? {
    for (row in plan.topology.rows) row.columns.firstOrNull { it.id == id }?.let { return it }
    return null
}

/**
 * Pure drop resolver in row-surface arc coordinates. Targets are chosen by the nearest column
 * centre over the whole row, so a distant column can be reached in one gesture instead of being
 * locked out by a wide neighbour the hand merely passes over.
 */
internal object ShellTiledDragTarget {
    const val EDGE_MARGIN_M = .10
    /** Share of the target's visible width past its centre that exchanges instead of combining. */
    const val SWAP_FRACTION = .10
    /** Exchange never needs more than this much travel past the target centre. */
    const val SWAP_MAX_M = .10
    /** Vertical distance from a member's body centre before above/below is decided. */
    const val VERTICAL_DEAD_ZONE_M = .02
    /** Lateral hysteresis between the combine and exchange zones. */
    const val LATERAL_HYSTERESIS_M = .02
    /** Half-width of the seam band that splits a stacked member into its own column. */
    const val SPLIT_BAND_M = .08
    /** Wider band that keeps an already chosen split seam from flickering. */
    const val SPLIT_HOLD_M = .10

    private class TargetColumn(
        val column: ShellColumn,
        val center: Double,
        val halfWidth: Double,
        /** Body centres top to bottom, used only for the insertion seam. */
        val bodyCenters: List<Double>,
    ) {
        val left get() = center - halfWidth
        val right get() = center + halfWidth
        fun near(arc: Double) = arc >= left - EDGE_MARGIN_M && arc <= right + EDGE_MARGIN_M
    }

    private class Gap(val center: Double, val before: ShellColumnId?)

    fun destination(
        row: ShellDesktopRow,
        plan: ShellDesktopPlan,
        dragged: WindowId,
        arc: Double,
        y: Double,
        previous: ShellTiledDrop?,
        canStack: (ShellColumn) -> Boolean,
    ): ShellTiledDrop? {
        if (!arc.isFinite() || !y.isFinite()) return null
        val original = plan.topology.membership[dragged] as? ShellMembership.Tiled ?: return null
        val sourceColumn = row.columns.firstOrNull { it.id == original.column } ?: return null
        val geometry = plan.tiledGeometry?.rows?.get(row.id) ?: return null
        val sourcePosition = geometry.positions[dragged] ?: return null
        val sourceArc = geometry.arcs[sourcePosition]
        val sourceHalfWidth = geometry.rects[sourcePosition].width / 2
        // The whole row band is reachable; a stacked member is short, so its own half height must
        // not shrink the gesture into a narrow strip.
        val foldHeight = plan.tiledGeometry?.folds?.get(row.id)?.height ?: ShellFoldLayout.HEIGHT_M
        if (abs(y) > foldHeight / 2 + EDGE_MARGIN_M) return null
        val stacked = sourceColumn.members.size > 1
        val columns = ArrayList<TargetColumn>(row.columns.size)
        for (column in row.columns) {
            // A single-member source is not its own target; a stacked one is, for vertical reorder.
            if (column.id == sourceColumn.id && !stacked) continue
            val first = column.members.firstOrNull { plan.windows[it.id]?.interactive == true } ?: continue
            val position = geometry.positions[first.id] ?: continue
            val rect = geometry.rects[position]
            val bodyCenters = column.members.mapNotNull { slot ->
                if (slot.id == dragged) return@mapNotNull null
                val index = geometry.positions[slot.id] ?: return@mapNotNull null
                geometry.rects[index].y - (geometry.bodyOffsets.getOrNull(index)?.y ?: 0f)
            }
            if (bodyCenters.isEmpty()) continue
            columns += TargetColumn(column, geometry.arcs[position], rect.width / 2, bodyCenters)
        }
        if (columns.isEmpty()) return null

        if (stacked) {
            // The seam's receive band includes the outer edge of the source envelope. Test it
            // before reorder, or a narrow gap leaves that part of the visible split band inert.
            if (abs(arc - sourceArc) >= maxOf(0.0, sourceHalfWidth - SPLIT_BAND_M))
                splitGap(columns, arc, previous)?.let { return ShellTiledDrop.Split(it.before) }
            if (abs(arc - sourceArc) <= sourceHalfWidth &&
                nearest(columns, arc, previous)?.column?.id == sourceColumn.id) {
                val centers = columns.firstOrNull { it.column.id == sourceColumn.id }?.bodyCenters
                    ?: return null
                val seam = insertionIndex(centers, y, (previous as? ShellTiledDrop.Reorder)?.index)
                    ?: return null
                val from = sourceColumn.members.indexOfFirst { it.id == dragged }
                return if (seam == from) null else ShellTiledDrop.Reorder(seam)
            }
        }

        val target = nearest(columns, arc, previous) ?: return null
        if (target.column.id == sourceColumn.id) return null
        val direction = if (target.center >= sourceArc) 1.0 else -1.0
        val offset = direction * (arc - target.center)
        val swapAt = min(SWAP_MAX_M, target.halfWidth * 2 * SWAP_FRACTION)
        val previousSwap = (previous as? ShellTiledDrop.Swap)?.column == target.column.id
        val previousStack = (previous as? ShellTiledDrop.Stack)?.takeIf { it.column == target.column.id }
        val swap = when {
            previousSwap -> offset >= swapAt - LATERAL_HYSTERESIS_M
            previousStack != null -> offset >= swapAt + LATERAL_HYSTERESIS_M
            else -> offset >= swapAt
        }
        if (swap) {
            val sourceSingle = sourceColumn.members.size == 1
            if (sourceSingle && target.column.members.size == 1) return ShellTiledDrop.Swap(target.column.id)
            return null
        }
        if (!canStack(target.column)) return null
        val index = insertionIndex(target.bodyCenters, y, previousStack?.index)
            ?: return null
        return ShellTiledDrop.Stack(target.column.id, index)
    }

    /**
     * Nearest column whose receive band contains the hand. Overlapping bands go to the closer
     * centre; an exact tie keeps a still-valid previous target, then falls back to column order.
     */
    private fun nearest(columns: List<TargetColumn>, arc: Double, previous: ShellTiledDrop?): TargetColumn? {
        val previousColumn = (previous as? ShellTiledDrop.Stack)?.column
            ?: (previous as? ShellTiledDrop.Swap)?.column
        var best: TargetColumn? = null
        var bestDistance = Double.POSITIVE_INFINITY
        for (column in columns) {
            if (!column.near(arc)) continue
            val distance = abs(arc - column.center)
            if (distance < bestDistance - 1e-9) {
                best = column
                bestDistance = distance
                continue
            }
            if (abs(distance - bestDistance) > 1e-9) continue
            if (column.column.id == previousColumn) best = column
        }
        return best
    }

    /**
     * Seams between visible columns plus the two outer edges of the row. A stacked member can be
     * pulled out there even when no neighbour exists yet.
     */
    private fun splitGap(columns: List<TargetColumn>, arc: Double, previous: ShellTiledDrop?): Gap? {
        if (columns.isEmpty()) return null
        val outer = ShellDesktopDefaults.SNAP_STEP_M
        val previousBefore = (previous as? ShellTiledDrop.Split)?.before
        var best: Gap? = null
        var bestDistance = Double.POSITIVE_INFINITY
        fun consider(gap: Gap) {
            val band = if (previous is ShellTiledDrop.Split && gap.before == previousBefore) SPLIT_HOLD_M else SPLIT_BAND_M
            val distance = abs(arc - gap.center)
            if (distance > band) return
            if (distance < bestDistance - 1e-9) {
                best = gap
                bestDistance = distance
                return
            }
            if (abs(distance - bestDistance) > 1e-9) return
            if (gap.before == previousBefore) best = gap
        }
        consider(Gap(columns.first().left - outer, columns.first().column.id))
        for (index in 0 until columns.size - 1)
            consider(Gap((columns[index].right + columns[index + 1].left) / 2, columns[index + 1].column.id))
        consider(Gap(columns.last().right + outer, null))
        return best
    }

    /**
     * Seam for the dragged body between the target's body centres. A hand inside the dead zone
     * around a centre has not chosen above/below yet; an existing seam is held instead of flipping.
     */
    private fun insertionIndex(centers: List<Double>, y: Double, previous: Int?): Int? {
        var natural = 0
        for (center in centers) if (center > y) natural++
        val nearBoundary =
            (natural > 0 && abs(y - centers[natural - 1]) <= VERTICAL_DEAD_ZONE_M) ||
                (natural < centers.size && abs(y - centers[natural]) <= VERTICAL_DEAD_ZONE_M)
        if (!nearBoundary) return natural
        if (previous != null && previous in 0..centers.size) return previous
        return null
    }
}
