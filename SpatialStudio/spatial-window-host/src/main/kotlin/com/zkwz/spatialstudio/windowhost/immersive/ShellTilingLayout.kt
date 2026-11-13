package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

/** Continuous size draft for one tiled member; topology and committed spans stay untouched. */
internal data class ShellSpanPreview(val id: WindowId, val widthM: Float, val heightM: Float)

/** Integer slots obey real per-window pixel constraints; fixed content may leave empty slot space. */
internal class ShellTilingLayout : ShellLayoutStrategy {
    private data class Axis(val minimum: Int, val maximum: Int, val preferred: Int)
    /** Conservative sweep bounds reject distant columns before the exact thick-envelope SAT. */
    private class Projected(val id: WindowId,val rect: ShellRect,val projection: ShellCurvedViewport.Projection,
        val rowIndex: Int) {
        val radius=(rect.width+rect.height)/2+.01
        val left=projection.local.position.x-radius
        val right=projection.local.position.x+radius
    }


    private fun axis(fact: ShellWindowFacts, width: Boolean, allowResize: Boolean = true): Axis? {
        if (!fact.pixelsPerMeter.isFinite() || fact.pixelsPerMeter <= 0f) return null
        val sizing = fact.sizing
        val minimum = if (width) sizing.minWidth else sizing.minHeight
        val maximum = if (width) sizing.maxWidth else sizing.maxHeight
        val natural = if (width) sizing.width else sizing.height
        val fixed = !allowResize || minimum == maximum
        if (natural <= 0 || minimum <= 0 || maximum < minimum || fixed && natural !in minimum..maximum) return null
        val low = if (width) ShellDesktopDefaults.MIN_WIDTH else ShellDesktopDefaults.MIN_HEIGHT
        val high = if (width) ShellDesktopDefaults.MAX_WIDTH else ShellDesktopDefaults.MAX_HEIGHT
        val unit = fact.pixelsPerMeter.toDouble() * ShellDesktopDefaults.CELL_M
        // A fixed axis or a frozen transaction keeps natural pixels; only the integer slot pads.
        val minCells = max(low, ceil((if (fixed) natural else minimum) / unit - 1e-7).toInt())
        val maxCells = if (fixed) high else min(high, floor(maximum / unit + 1e-7).toInt())
        if (minCells > maxCells) return null
        return Axis(minCells, maxCells, floor(natural / unit + .5).toInt().coerceIn(minCells, maxCells))
    }

    internal fun widthRange(facts: List<ShellWindowFacts>): IntRange? {
        if (facts.isEmpty()) return null
        val axes = facts.map { axis(it, true) ?: return null }
        val minimum = axes.maxOf { it.minimum }
        val maximum = axes.minOf { it.maximum }
        return if (minimum <= maximum) minimum..maximum else null
    }

    internal fun heightRange(fact: ShellWindowFacts): IntRange? =
        axis(fact, false)?.let { it.minimum..it.maximum }

    /** Integer body cells a column can share after every real title/accessory band and gap. */
    internal fun heightCapacity(facts: List<ShellWindowFacts>): Int? {
        if (facts.isEmpty()) return null
        val overhead = facts.sumOf { it.topExtentM + if (it.minimized) 0.0 else it.accessoryBottomM } +
            ShellDesktopDefaults.GAP_M * (facts.size - 1)
        val capacity = floor((ShellDesktopDefaults.ROW_HEIGHT * ShellDesktopDefaults.CELL_M - overhead) /
            ShellDesktopDefaults.CELL_M + 1e-7).toInt()
        return capacity.takeIf { it >= 0 }
    }

    /**
     * Constrained proportional allocation. Locked heights are explicit user edits and stay exact
     * whenever every minimum still fits; residual cells go in original member order.
     */
    internal fun allocateHeights(minimum: IntArray, maximum: IntArray, preferred: IntArray, capacity: Int,
        locked: BooleanArray = BooleanArray(minimum.size)): IntArray? {
        val n = minimum.size
        if (maximum.size != n || preferred.size != n || locked.size != n || capacity < 0) return null
        if (minimum.indices.any { minimum[it] > maximum[it] }) return null
        if (minimum.sum() > capacity) return null
        if (locked.indices.any { locked[it] && preferred[it] !in minimum[it]..maximum[it] }) return null
        val desired = IntArray(n) { preferred[it].coerceIn(minimum[it], maximum[it]) }
        if (desired.sum() <= capacity) return desired
        var lockedSum = 0
        for (i in 0 until n) if (locked[i]) lockedSum += desired[i]
        if (lockedSum + minimum.indices.filter { !locked[it] }.sumOf { minimum[it] } > capacity) return null
        val values = DoubleArray(n) { if (locked[it]) desired[it].toDouble() else minimum[it].toDouble() }
        val fixed = locked.copyOf()
        var remaining = capacity.toDouble() - lockedSum
        while (true) {
            var weights = 0.0
            for (i in 0 until n) if (!fixed[i]) weights += desired[i]
            if (weights == 0.0) break
            var changed = false
            for (i in 0 until n) if (!fixed[i]) {
                val share = remaining * desired[i] / weights
                if (share < minimum[i] || share > maximum[i]) {
                    values[i] = share.coerceIn(minimum[i].toDouble(), maximum[i].toDouble())
                    fixed[i] = true; changed = true
                }
            }
            if (!changed) {
                for (i in 0 until n) if (!fixed[i]) values[i] = remaining * desired[i] / weights
                break
            }
            remaining = capacity.toDouble()
            for (i in 0 until n) if (fixed[i]) remaining -= values[i]
        }
        val result = IntArray(n) { floor(values[it] + 1e-7).toInt().coerceIn(minimum[it], maximum[it]) }
        var extra = capacity - result.sum()
        for (i in 0 until n) if (extra > 0 && !locked[i] && result[i] < maximum[i]) { result[i]++; extra-- }
        return result.takeIf { extra >= 0 }
    }

    /** Each axis independently: fixed pixels stay natural, the flexible axis follows the slot. */
    private fun contentSize(fact: ShellWindowFacts, slotWidthM: Double, heightM: Double,
        allowResize: Boolean): ShellContentSize {
        // A frozen transaction returns the real current pixels; the slot only pads, never resizes.
        if (fact.minimized || !allowResize) return ShellContentSize(fact.sizing.width, fact.sizing.height)
        val sizing = fact.sizing
        val ppm = fact.pixelsPerMeter.toDouble()
        val width = if (sizing.minWidth == sizing.maxWidth) sizing.width
            else (slotWidthM * ppm).roundToInt().coerceIn(sizing.minWidth, sizing.maxWidth)
        val height = if (sizing.minHeight == sizing.maxHeight) sizing.height
            else (heightM * ppm).roundToInt().coerceIn(sizing.minHeight, sizing.maxHeight)
        return ShellContentSize(width, height)
    }

    /** Unwrapped arc centers for every slot, derived from the real 3D edge gap. */
    private fun arcs(row: ShellDesktopRow, rects: List<ShellRect>, preferences: DesktopPreferences,
        fold: ShellRowFold? = null): List<Double> {
        val result = ArrayList<Double>(rects.size)
        var index = 0
        var u = 0.0
        var previous = emptyList<ShellRect>()
        for (column in row.columns) {
            val current = rects.subList(index, index + column.members.size)
            if (previous.isNotEmpty()) u += arcStep(previous, current, u, preferences, fold)
            repeat(current.size) { result += u }
            previous = current
            index += current.size
        }
        return result
    }

    /** Smallest arc step whose closest member pair still keeps the real edge gap. */
    private fun arcStep(previous: List<ShellRect>, current: List<ShellRect>, startU: Double,
        preferences: DesktopPreferences, fold: ShellRowFold?): Double {
        val viewport = ShellCurvedViewport(preferences)
        val high = if (preferences.horizontalCurvature == 0f)
            previous.maxOf { it.width } + current.maxOf { it.width } + ShellDesktopDefaults.GAP_M
        else PI * (preferences.distanceM / preferences.horizontalCurvature).toDouble()
        var low = 0.0
        var upper = high
        repeat(40) {
            val middle = (low + upper) / 2
            if (minEdgeDistance(previous, current, startU, middle, viewport, fold) >= ShellDesktopDefaults.GAP_M) upper = middle
            else low = middle
        }
        return upper
    }

    /** Closest 3D distance between two columns' slot rectangles at one arc step. */
    private fun minEdgeDistance(previous: List<ShellRect>, current: List<ShellRect>, startU: Double, step: Double,
        viewport: ShellCurvedViewport, fold: ShellRowFold?): Double {
        var minimum = Double.POSITIVE_INFINITY
        for (a in previous) for (b in current) {
            val pa = if (fold == null) viewport.surface(startU, a.y)
                else viewport.foldPoint(startU, a.y, 0.0, fold)
            val pb = if (fold == null) viewport.surface(startU + step, b.y)
                else viewport.foldPoint(startU + step, b.y, 0.0, fold)
            val ah = (a.width / 2).toFloat()
            val bh = (b.width / 2).toFloat()
            // Upright panels overlap when their x intervals overlap, even if the shared cylinder
            // puts them at different z. Use the x edge gap, not a 3D segment distance that would
            // treat a small depth difference as separation.
            val gx = if (fold != null) max(0.0, abs(pa.position.x - pb.position.x) -
                (a.width + b.width) / 2) else {
                val ta = pa.rotation.rotateVector(Vector3(1f, 0f, 0f))
                val tb = pb.rotation.rotateVector(Vector3(1f, 0f, 0f))
                segmentDistance(
                    pa.position.x - ah * ta.x, pa.position.z - ah * ta.z,
                    pa.position.x + ah * ta.x, pa.position.z + ah * ta.z,
                    pb.position.x - bh * tb.x, pb.position.z - bh * tb.z,
                    pb.position.x + bh * tb.x, pb.position.z + bh * tb.z).toDouble()
            }
            val gy = max(0.0, max(a.y - a.height / 2, b.y - b.height / 2) -
                min(a.y + a.height / 2, b.y + b.height / 2))
            minimum = min(minimum, hypot(gx, gy))
        }
        return minimum
    }

    /** Exact 2D segment distance (Ericson), used on the XZ projection of two upright windows. */
    private fun segmentDistance(ax0: Float, az0: Float, ax1: Float, az1: Float,
        bx0: Float, bz0: Float, bx1: Float, bz1: Float): Float {
        val d1x = ax1 - ax0; val d1z = az1 - az0
        val d2x = bx1 - bx0; val d2z = bz1 - bz0
        val rx = ax0 - bx0; val rz = az0 - bz0
        val a = d1x * d1x + d1z * d1z
        val e = d2x * d2x + d2z * d2z
        val f = d2x * rx + d2z * rz
        var s: Float
        var t: Float
        if (a <= 1e-9f && e <= 1e-9f) return hypot(rx, rz)
        if (a <= 1e-9f) {
            s = 0f; t = (f / e).coerceIn(0f, 1f)
        } else {
            val c = d1x * rx + d1z * rz
            if (e <= 1e-9f) {
                t = 0f; s = (-c / a).coerceIn(0f, 1f)
            } else {
                val b = d1x * d2x + d1z * d2z
                val denom = a * e - b * b
                s = if (denom != 0f) ((b * f - c * e) / denom).coerceIn(0f, 1f) else 0f
                t = (b * s + f) / e
                if (t < 0f) { t = 0f; s = (-c / a).coerceIn(0f, 1f) }
                else if (t > 1f) { t = 1f; s = ((b - c) / a).coerceIn(0f, 1f) }
            }
        }
        return hypot(ax0 + d1x * s - (bx0 + d2x * t), az0 + d1z * s - (bz0 + d2z * t))
    }

    override fun plan(input: ShellLayoutInput): ShellPlanResult {
        val target = input.target
        val rows = target.topology.rows
        if (!input.preferences.valid() || target.mode != ShellDesktopMode.TILED || rows.isEmpty())
            return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val activeIndex = target.activeRow?.let { target.topology.rowPositions[it] }
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val foldRows = ShellFoldLayout.layout(rows.size, activeIndex, input.preferences.distanceM.toDouble())
        if (foldRows.size != rows.size) return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        // A frozen repair transacts real pixels, so it never reuses integer slots from the seed.
        val seed = input.geometrySource?.tiledGeometry?.takeIf { input.allowResize }
        val priorRows = input.geometrySource?.topology?.topology
        // Min/restore and every structural edit name their row directly; no per-member change scan.
        val invalidated = if (input.invalidated.isEmpty()) emptySet<ShellWorkspaceId>() else
            HashSet<ShellWorkspaceId>(input.invalidated.size).also { workspaces ->
                for (id in input.invalidated) (target.membership[id] as? ShellMembership.Tiled)?.let { workspaces += it.workspace }
            }
        val plans = LinkedHashMap<WindowId, ShellPlannedWindow>()
        val memories = ArrayList<WindowMetadataMutation>()
        val solvedRows = ArrayList<ShellDesktopRow>(rows.size)
        val geometryRows=LinkedHashMap<ShellWorkspaceId,ShellTiledRowGeometry>()
        for ((rowIndex, row) in rows.withIndex()) {
            if (row.columns.isEmpty()) {
                solvedRows += row
                continue
            }
            // The prior plan already solved this exact column list: reuse its slots and cold entries.
            val reused = seed?.let { geometry ->
                val priorRow = priorRows?.let { prior -> prior.rowPositions[row.id]?.let { prior.rows[it] } }
                val rowGeometry = geometry.rows[row.id]
                if (rowGeometry != null && row.id !in invalidated && priorRow != null && row.columns === priorRow.columns)
                    rowGeometry to geometry else null
            }
            if (reused != null) {
                val (rowGeometry, geometry) = reused
                val fold = foldRows[rowIndex]
                val current = if (geometry.preferences == input.preferences &&
                    geometry.folds[row.id] == fold) rowGeometry
                    else rowGeometry.copy(arcs = arcs(row, rowGeometry.rects, input.preferences, fold))
                for (id in current.ids) plans[id] = geometry.windows.getValue(id)
                geometryRows[row.id] = current
                solvedRows += row
                continue
            }
            val solvedColumns = ArrayList<ShellColumn>(row.columns.size)
            val rowIds = ArrayList<WindowId>()
            val rowRects = ArrayList<ShellRect>()
            var left = 0.0
            for ((columnOrder, column) in row.columns.withIndex()) {
                if (column.members.isEmpty()) return ShellPlanResult.Rejected(ShellPlanRejection.EMPTY_SELECTION)
                val ids = column.members.map { it.id }
                val facts = ids.map { input.facts[it] ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(it)) }
                facts.firstOrNull { !it.constraintsValid }?.let { return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(it.id)) }
                val widths = facts.map { axis(it, true, input.allowResize) ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(it.id)) }
                val minimumWidth = widths.maxOf { it.minimum }
                val maximumWidth = widths.minOf { it.maximum }
                if (minimumWidth > maximumWidth) return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                val preferredWidth = floor(widths.map { it.preferred }.average() + .5).toInt().coerceIn(minimumWidth, maximumWidth)
                val width = when {
                    // A fresh column takes one shared product width; only an existing/remembered span wins.
                    column.widthCells <= 0 -> if (input.allowResize)
                        ShellDesktopDefaults.DEFAULT_COLUMN_CELLS.coerceIn(minimumWidth, maximumWidth)
                    else preferredWidth
                    column.widthCells in minimumWidth..maximumWidth -> column.widthCells
                    column.widthLocked -> return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                    // A remembered width that current constraints no longer allow is re-derived, not guessed.
                    else -> preferredWidth
                }
                val slotWidthM = width * ShellDesktopDefaults.CELL_M
                for (fact in facts) {
                    if (fact.sizing.minWidth == fact.sizing.maxWidth && fact.widthM > slotWidthM + 1e-6)
                        return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(fact.id))
                }
                val capacity = heightCapacity(facts)
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                val allocation = IntArray(facts.size)
                val active = facts.indices.filter { !facts[it].minimized }
                if (active.isNotEmpty()) {
                    val heightAxes = facts.map { axis(it, false, input.allowResize) ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(it.id)) }
                    val minimum = IntArray(active.size) { heightAxes[active[it]].minimum }
                    val maximum = IntArray(active.size) { heightAxes[active[it]].maximum }
                    val preferred = IntArray(active.size) { slotIndex ->
                        val member = column.members[active[slotIndex]]
                        val axis = heightAxes[active[slotIndex]]
                        // A fresh slot asks for the whole remaining row body; the allocator shares it.
                        member.heightCells.takeIf { it > 0 }
                            ?: if (input.allowResize) minOf(axis.maximum, capacity) else axis.preferred
                    }
                    val locked = BooleanArray(active.size) { column.members[active[it]].heightLocked }
                    val solved = allocateHeights(minimum, maximum, preferred, capacity, locked)
                        ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                    for (index in active.indices) allocation[active[index]] = solved[index]
                }
                val heights = IntArray(facts.size) { index ->
                    val slot = column.members[index]
                    when {
                        !facts[index].minimized -> allocation[index]
                        slot.heightCells > 0 -> slot.heightCells
                        else -> axis(facts[index], false)?.preferred ?: ShellDesktopDefaults.MIN_HEIGHT
                    }
                }
                val sizes = facts.mapIndexed { index, fact ->
                    contentSize(fact, slotWidthM, heights[index] * ShellDesktopDefaults.CELL_M, input.allowResize)
                }
                // A shared column must also cover the fixed outboard frame/corner reserve and
                // panels. This reserve is width-independent, so a narrow body never lets two
                // adjacent focus frames eat the nominal gap.
                var columnWidth = slotWidthM
                for ((index, fact) in facts.withIndex()) {
                    if (fact.minimized) continue
                    val body = sizes[index].width / fact.pixelsPerMeter.toDouble()
                    columnWidth = max(columnWidth, body + 2 * maxOf(fact.accessoryLeftM, fact.accessoryRightM, fact.envelopeSideM))
                }
                val columnCenterX = left + columnWidth / 2
                var top = ShellDesktopDefaults.ROW_HEIGHT * ShellDesktopDefaults.CELL_M / 2
                for ((index, fact) in facts.withIndex()) {
                    val size = sizes[index]
                    val band = if (fact.minimized) 0.0 else allocation[index] * ShellDesktopDefaults.CELL_M
                    // One complete slot rect covers padding, title band, panels and corner/frame bounds.
                    val slotHeight = fact.topExtentM + band + (if (fact.minimized) 0.0 else fact.bottomExtentM)
                    val rect = ShellRect(columnCenterX, top - slotHeight / 2, columnWidth, slotHeight)
                    rowIds += fact.id
                    rowRects += rect
                    plans[fact.id] = ShellPlannedWindow(fact.id, rect, size, null, false, visibility = 0f)
                    memories += WindowMetadataMutation.Put(fact.id, ShellMetadata.tiledLayout,
                        ShellTiledLayoutMemory(row.id.raw, rowIndex, column.id.raw, columnOrder, index,
                            width, heights[index]))
                    top -= fact.topExtentM + band +
                        (if (fact.minimized) 0.0 else fact.bottomExtentM) + ShellDesktopDefaults.GAP_M
                }
                solvedColumns += column.copy(widthCells = width,
                    members = column.members.mapIndexed { index, slot -> slot.copy(heightCells = heights[index]) })
                left += columnWidth + ShellDesktopDefaults.GAP_M
            }
            val rowArcs = arcs(row,rowRects,input.preferences,foldRows[rowIndex])
            geometryRows[row.id]=ShellTiledRowGeometry(rowIds,rowRects,rowArcs)
            solvedRows += row.copy(columns=solvedColumns)
        }
        return reproject(input.copy(target=target.withTopology(rows=solvedRows)),ShellTiledGeometry(plans,geometryRows,input.preferences),memories)
    }

    /**
     * Continuous preview of one member's width/height draft. It reuses the committed row geometry,
     * clamps to the same legal ranges as release, rebuilds only the active row's rects and lets
     * [reproject] own the curved poses. No topology, metadata or real content size is written.
     */
    internal fun previewSpan(input: ShellLayoutInput, geometry: ShellTiledGeometry,
        draft: ShellSpanPreview): ShellPlanResult {
        val target = input.target
        if (target.mode != ShellDesktopMode.TILED || !input.preferences.valid())
            return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val owner = target.membership[draft.id] as? ShellMembership.Tiled
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(draft.id))
        val rowIndex = target.topology.rowPositions[owner.workspace]
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
        val row = target.rows.getOrNull(rowIndex)
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
        val column = row.columns.firstOrNull { it.id == owner.column }
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
        val rowGeometry = geometry.rows[row.id]
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT)
        val targetFact = input.facts[draft.id]
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(draft.id))
        val columnFacts = column.members.map {
            input.facts[it.id] ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(it.id))
        }
        val widths = widthRange(columnFacts)
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val heights = heightRange(targetFact)
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val capacity = heightCapacity(columnFacts)
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT)
        val others = column.members.filter { it.id != draft.id }.sumOf { it.heightCells.coerceAtLeast(0) }
        val maxHeightCells = capacity - others
        if (maxHeightCells < heights.first)
            return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(draft.id))
        val widthM = draft.widthM.toDouble().coerceIn(
            widths.first * ShellDesktopDefaults.CELL_M, widths.last * ShellDesktopDefaults.CELL_M)
        val heightM = draft.heightM.toDouble().coerceIn(
            heights.first * ShellDesktopDefaults.CELL_M,
            min(heights.last, maxHeightCells) * ShellDesktopDefaults.CELL_M)
        val targetSize = contentSize(targetFact, widthM, heightM, true)
        val ids = ArrayList<WindowId>(rowGeometry.ids.size)
        val rects = ArrayList<ShellRect>(rowGeometry.ids.size)
        val sizes = HashMap<WindowId, ShellContentSize>(rowGeometry.ids.size)
        var cursor = 0.0
        for (col in row.columns) {
            val isTargetColumn = col.id == column.id
            var colWidth = if (isTargetColumn) widthM else {
                val first = col.members.firstOrNull()?.let { rowGeometry.positions[it.id] }
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                rowGeometry.rects[first].width
            }
            if (isTargetColumn) for (member in col.members) {
                val fact = input.facts[member.id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
                val body = if (member.id == draft.id) targetSize.width.toDouble() / fact.pixelsPerMeter
                    else (geometry.windows[member.id]?.size?.width ?: fact.sizing.width).toDouble() / fact.pixelsPerMeter
                colWidth = max(colWidth, body + 2 * maxOf(fact.accessoryLeftM, fact.accessoryRightM, fact.envelopeSideM))
            }
            var top = ShellDesktopDefaults.ROW_HEIGHT * ShellDesktopDefaults.CELL_M / 2
            for (member in col.members) {
                val position = rowGeometry.positions[member.id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
                val old = rowGeometry.rects[position]
                val isTargetMember = member.id == draft.id
                val height = if (isTargetMember)
                    targetFact.topExtentM + heightM + targetFact.bottomExtentM else old.height
                val size = if (isTargetMember) targetSize
                    else (geometry.windows[member.id]?.size
                        ?: ShellContentSize(targetFact.sizing.width, targetFact.sizing.height))
                ids += member.id
                rects += ShellRect(cursor + colWidth / 2, top - height / 2, colWidth, height)
                sizes[member.id] = size
                top -= height + ShellDesktopDefaults.GAP_M
            }
            cursor += colWidth + ShellDesktopDefaults.GAP_M
        }
        val newRow = ShellTiledRowGeometry(ids, rects,
            arcs(row, rects, input.preferences, geometry.folds[row.id]))
        val windows = LinkedHashMap(geometry.windows)
        for (index in ids.indices) {
            val id = ids[index]
            val old = windows[id] ?: continue
            windows[id] = old.copy(rect = rects[index], size = sizes[id] ?: old.size)
        }
        return reproject(input, ShellTiledGeometry(windows, geometry.rows + (row.id to newRow),
            input.preferences, geometry.folds))
    }

    /**
     * Reuses validated integer slots and projects every visible row. Rows outside the lane band
     * stay cold; only the active row and its nearest neighbours own presentation resources.
     */
    fun reproject(input: ShellLayoutInput, geometry: ShellTiledGeometry,
        memories: List<WindowMetadataMutation> = emptyList()): ShellPlanResult {
        if (!input.preferences.valid()) return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val target = input.target
        val activeIndex = target.activeRow?.let { target.topology.rowPositions[it] }
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val viewport = ShellCurvedViewport(input.preferences)
        val heights = List(target.rows.size) { ShellFoldLayout.HEIGHT_M }
        val foldRows = ShellFoldLayout.layout(heights, activeIndex, input.preferences.distanceM.toDouble())
        if (foldRows.size != target.rows.size)
            return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val folds = target.rows.mapIndexed { index, row -> row.id to foldRows[index] }.toMap()
        val navigation = input.navigation
        val wanted = navigation?.center ?: navigation?.reveal
        var rows = target.rows
        if (wanted != null) {
            val owner = target.membership[wanted] as? ShellMembership.Tiled
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(wanted))
            val rowIndex = target.topology.rowPositions[owner.workspace]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
            val fold = folds[owner.workspace]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            if (!fold.comfortable)
                return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            val row = target.rows[rowIndex]
            val data = geometry.rows[row.id]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            val position = data.positions[wanted]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(wanted))
            val rect = data.rects[position]
            val u = data.arcs[position]
            val focus = if (navigation?.center != null) u else viewport.navigate(
                rect, u, row.focusU, input.reference, fold)
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            // Only the clicked row rotates. Other rows keep their own focus, so a window click
            // never changes two workspaces at once.
            rows = target.rows.map { if (it.id == owner.workspace) it.copy(focusU = focus) else it }
        }
        val state = if (rows == target.rows) target else target.withViewports(rows)
        val visible = ShellRowLanes.visibleRows(rows.size, activeIndex)
        val preferenceChanged = geometry.preferences != input.preferences
        val foldChanged = geometry.folds != folds
        val effectiveRows = HashMap<ShellWorkspaceId, ShellTiledRowGeometry>(
            if (preferenceChanged || foldChanged) geometry.rows.size else visible.size)
        // A preference or fold change invalidates every row's arcs, including cold rows that become
        // visible later. Recompute all cached rows once instead of leaving stale spacing.
        if (preferenceChanged || foldChanged) {
            val rowsById = rows.associateBy { it.id }
            for ((id, cached) in geometry.rows) {
                val row = rowsById[id] ?: continue
                effectiveRows[id] = cached.copy(arcs = arcs(row, cached.rects, input.preferences, folds[id]))
            }
        }
        val projected = ArrayList<Projected>()
        val windows = LinkedHashMap<WindowId, ShellPlannedWindow>(geometry.windows)
        for (lane in visible) {
            val row = rows[lane.index]
            if (row.columns.isEmpty()) continue
            val fold = folds[row.id] ?: continue
            if (!fold.comfortable) continue
            val cached = geometry.rows[row.id]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT)
            val data = effectiveRows[row.id] ?: cached
            val columns = IntArray(data.ids.size)
            var cursor = 0
            for ((columnIndex, column) in row.columns.withIndex())
                repeat(column.members.size) { columns[cursor++] = columnIndex }
            val columnU = DoubleArray(row.columns.size)
            cursor = 0
            for ((columnIndex, column) in row.columns.withIndex()) {
                columnU[columnIndex] = data.arcs[cursor]
                cursor += column.members.size
            }
            val focusColumn = row.columns.indices.minByOrNull { abs(columnU[it] - row.focusU) } ?: 0
            for (position in data.ids.indices) {
                val id = data.ids[position]
                val fact = input.facts[id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(id))
                if (fact.minimized) continue
                val column = columns[position]
                val distance = abs(column - focusColumn)
                if (distance > 2) {
                    windows[id] = geometry.windows.getValue(id)
                        .copy(pose = null, interactive = false, visibility = 0f, edgeFade = null)
                    continue
                }
                val rect = data.rects[position]
                val projection = viewport.project(rect, data.arcs[position], row.focusU,
                    input.reference, fold)
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(id))
                val body = projection.pose.compose(ShellPose(
                    Vector3(-fact.envelopeOffsetX.toFloat(), -fact.envelopeOffsetY.toFloat(), 0f)))
                val horizontal = if (distance == 2) ModelEdgeFade(
                    horizontal = if (column < focusColumn) ModelHorizontalEdge.LEFT else ModelHorizontalEdge.RIGHT,
                    fraction = .5f) else null
                val vertical = when {
                    !lane.faded -> null
                    fold.pitch > 0 -> ModelVerticalEdge.TOP
                    else -> ModelVerticalEdge.BOTTOM
                }
                val edge = when {
                    horizontal != null && vertical != null ->
                        ModelEdgeFade(horizontal = horizontal.horizontal, vertical = vertical, fraction = .5f)
                    horizontal != null -> horizontal
                    vertical != null -> ModelEdgeFade(vertical = vertical, fraction = .5f)
                    else -> null
                }
                windows[id] = geometry.windows.getValue(id).copy(pose = body, interactive = true,
                    preview = false, visibility = 1f, edgeFade = edge)
                projected += Projected(id, rect, projection, lane.index)
            }
        }
        projected.sortBy { it.left }
        for (first in projected.indices) for (second in first + 1 until projected.size) {
            val a = projected[first]
            val b = projected[second]
            if (b.left > a.right) break
            // Same-row spacing is already solved by arcs(); adjacent rows intentionally share a
            // boundary, so only non-adjacent folded rows need the thick-envelope check.
            if (abs(a.rowIndex - b.rowIndex) <= 1) continue
            if (abs(a.projection.local.position.y - b.projection.local.position.y) > a.radius + b.radius) continue
            if (viewport.intersects(a.projection, a.rect, b.projection, b.rect))
                return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(a.id, b.id))
        }
        val effectiveGeometry = if (effectiveRows.isEmpty()) {
            if (geometry.preferences == input.preferences && geometry.folds == folds) geometry
            else geometry.copy(preferences = input.preferences, folds = folds)
        } else ShellTiledGeometry(geometry.windows, geometry.rows + effectiveRows,
            input.preferences, folds)
        return ShellPlanResult.Success(ShellDesktopPlan(input.source.revision, input.metadataRevision, state,
            ShellProjectedWindows(effectiveGeometry.windows, windows), input.affected, memories,
            input.reference, input.preferences, tiledGeometry = effectiveGeometry))
    }
}
