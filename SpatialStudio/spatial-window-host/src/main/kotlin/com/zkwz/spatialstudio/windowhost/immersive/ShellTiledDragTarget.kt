package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs
import kotlin.math.min

/** A drag receiver is either a real row or a not-yet-committed neighbour of an edge row. */
internal sealed interface ShellTiledRowTarget {
    data class Existing(val workspace: ShellWorkspaceId) : ShellTiledRowTarget
    data class NewRow(val edge: ShellWorkspaceId, val above: Boolean) : ShellTiledRowTarget
}

internal fun shellTiledDragTracks(plan: ShellDesktopPlan): Map<ShellTiledRowTarget,ShellRowTrack> {
    val rows=plan.topology.rows
    val active=plan.topology.activeRow?.let(plan.topology.topology.rowPositions::get) ?: return emptyMap()
    val geometry=plan.tiledGeometry ?: return emptyMap()
    val extended=ShellTrackLayout.layout(rows.size+2,active+1,plan.preferences.layoutDistanceM.toDouble(),
        bendDegrees=plan.preferences.verticalBendDegrees)
    return buildMap {
        rows.forEach {row ->geometry.tracks[row.id]?.let {put(ShellTiledRowTarget.Existing(row.id),it)}}
        extended.firstOrNull()?.let {put(ShellTiledRowTarget.NewRow(rows.first().id,true),it)}
        extended.lastOrNull()?.let {put(ShellTiledRowTarget.NewRow(rows.last().id,false),it)}
    }
}

/**
 * A drag target either reorders inside one column, splits a stacked member into a new column,
 * combines two columns vertically, or exchanges their positions. The zones are independent: the
 * far side exchanges, the narrow centre combines, and the near side steps at most one column towards the dragged member.
 * The vertical offset inside the combine zone decides the insertion seam.
 */
internal sealed interface ShellTiledDrop {
    /** Insert the dragged member into [column] at [index]; zero is the top seam. */
    data class Stack(val column: ShellColumnId, val index: Int) : ShellTiledDrop
    data class Swap(val column: ShellColumnId) : ShellTiledDrop
    /** Keep column order and step towards the dragged column by at most one reading column. */
    data class Step(val column: ShellColumnId) : ShellTiledDrop
    /** Reorder inside the source column; [index] is the seam after removing the dragged slot. */
    data class Reorder(val index: Int) : ShellTiledDrop
    /** Pull the dragged member out into its own column before [before]; null is the row end. */
    data class Split(val before: ShellColumnId?) : ShellTiledDrop
    /** Insert a separate column in another workspace; viewport movement is not a drop side effect. */
    data class Transfer(val workspace: ShellWorkspaceId, val index: Int) : ShellTiledDrop
    data class NewRow(val edge: ShellWorkspaceId, val above: Boolean) : ShellTiledDrop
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
    val group = LinkedHashSet<WindowId>()
    group += when (drop) {
        is ShellTiledDrop.Stack -> columnOf(candidate, drop.column)?.members?.map { it.id }
        is ShellTiledDrop.Split -> (source.topology.membership[dragged] as? ShellMembership.Tiled)
            ?.let { columnOf(source, it.column) }?.members?.map { it.id }
        is ShellTiledDrop.Swap, is ShellTiledDrop.Reorder, is ShellTiledDrop.Transfer, is ShellTiledDrop.NewRow, is ShellTiledDrop.Step -> null
    }.orEmpty()
    // Leaving a stack can grow its survivors even when the drop is a cross-row Move. Their old
    // short bodies need the same full-height preview that an in-row split already provides.
    if(drop is ShellTiledDrop.Stack || drop is ShellTiledDrop.Transfer || drop is ShellTiledDrop.NewRow) {
        val owner=source.topology.membership[dragged] as? ShellMembership.Tiled
        val original=owner?.let {columnOf(source,it.column)}
        if(original!=null && original.members.size>1)group += original.members.map {it.id}
    }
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
    /** Only the narrow central strip combines vertically; the two sides stay horizontal. */
    const val STACK_HALF_WIDTH_FRACTION = .10
    const val STACK_HALF_WIDTH_MAX_M = .10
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

    fun resolve(plan: ShellDesktopPlan, dragged: WindowId, hit: ShellTrackHit<ShellTiledRowTarget>,
        previous: ShellTiledDrop?, canStack: (ShellColumn) -> Boolean): ShellTiledDrop? = when(val row=hit.workspace) {
        is ShellTiledRowTarget.Existing -> resolve(plan,dragged,row.workspace,hit.relativeU,hit.localY,previous,canStack)
        is ShellTiledRowTarget.NewRow -> {
            // Apply the same finite-track receive band as existing workspaces.
            if (!hit.relativeU.isFinite() || !hit.localY.isFinite() || !hit.track.comfortable ||
                abs(hit.localY)>hit.track.height/2+EDGE_MARGIN_M) null
            else ShellTiledDrop.NewRow(row.edge,row.above)
        }
    }

    /** The actual track hit supplies the receiving row and its local coordinates. */
    fun resolve(plan: ShellDesktopPlan, dragged: WindowId, workspace: ShellWorkspaceId,
        relativeU: Double, localY: Double, previous: ShellTiledDrop?,
        canStack: (ShellColumn) -> Boolean): ShellTiledDrop? {
        if (!relativeU.isFinite() || !localY.isFinite()) return null
        val source = plan.topology.membership[dragged] as? ShellMembership.Tiled ?: return null
        val receiving = plan.topology.rows.firstOrNull { it.id==workspace } ?: return null
        val track = plan.tiledGeometry?.tracks?.get(workspace) ?: return null
        if(!track.comfortable || abs(localY)>track.height/2+EDGE_MARGIN_M)return null
        val arc = relativeU+receiving.focusU
        if(receiving.id==source.workspace)
            return destination(receiving,plan,dragged,arc,localY,previous,canStack)
        val geometry = plan.tiledGeometry.rows[receiving.id]
        val index = receiving.columns.indexOfFirst { column ->
            val columnArc = geometry?.let { row ->
                column.members.firstOrNull()?.id?.let(row.positions::get)?.let(row.arcs::get)
            }
            columnArc != null && arc < columnArc
        }.let { if (it < 0) receiving.columns.size else it }
        return ShellTiledDrop.Transfer(receiving.id,index)
    }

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
        val foldHeight = plan.tiledGeometry?.tracks?.get(row.id)?.height ?: ShellTrackLayout.HEIGHT_M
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
        val halfBand = min(STACK_HALF_WIDTH_MAX_M, target.halfWidth * 2 * STACK_HALF_WIDTH_FRACTION)
        val previousSwap = (previous as? ShellTiledDrop.Swap)?.column == target.column.id
        val previousStep = (previous as? ShellTiledDrop.Step)?.column == target.column.id
        val previousStack = (previous as? ShellTiledDrop.Stack)?.takeIf { it.column == target.column.id }
        val farBoundary=halfBand+(if(previousSwap)-LATERAL_HYSTERESIS_M else if(previousStack!=null)LATERAL_HYSTERESIS_M else 0.0)
        val nearBoundary=-halfBand+(if(previousStep)LATERAL_HYSTERESIS_M else if(previousStack!=null)-LATERAL_HYSTERESIS_M else 0.0)
        if (offset >= farBoundary) {
            val sourceSingle = sourceColumn.members.size == 1
            if (sourceSingle && target.column.members.size == 1) return ShellTiledDrop.Swap(target.column.id)
            return null
        }
        if (offset <= nearBoundary) {
            return if (sourceColumn.members.size == 1) ShellTiledDrop.Step(target.column.id) else null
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
            ?: (previous as? ShellTiledDrop.Step)?.column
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
     * Interior seams stay narrow. The row's outer sides keep receiving a split however far the
     * hand moves out, including a packet that jumps over the old narrow edge band.
     */
    private fun splitGap(columns: List<TargetColumn>, arc: Double, previous: ShellTiledDrop?): Gap? {
        if (columns.isEmpty()) return null
        val previousBefore = (previous as? ShellTiledDrop.Split)?.before
        val wasSplit = previous is ShellTiledDrop.Split
        val edgeHold = SPLIT_HOLD_M - SPLIT_BAND_M
        val first = columns.first()
        val last = columns.last()
        val leftHold = if (wasSplit && previousBefore == first.column.id) edgeHold else 0.0
        val rightHold = if (wasSplit && previousBefore == null) edgeHold else 0.0
        if (arc <= first.left + leftHold) return Gap(first.left, first.column.id)
        if (arc >= last.right - rightHold) return Gap(last.right, null)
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
        for (index in 0 until columns.size - 1)
            consider(Gap((columns[index].right + columns[index + 1].left) / 2, columns[index + 1].column.id))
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
