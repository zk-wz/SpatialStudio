package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.*

/** Continuous size draft for one tiled member; topology and committed spans stay untouched. */
internal data class ShellSpanPreview(val id: WindowId, val widthM: Float, val heightM: Float)

/** Integer slots obey real per-window pixel constraints; fixed content may leave empty slot space. */
internal class ShellTilingLayout : ShellLayoutStrategy {
    companion object {
    /** Each axis independently: fixed pixels stay natural, the flexible axis follows the slot. */
    fun contentSize(fact: ShellWindowFacts, slotWidthM: Double, heightM: Double,
        allowResize: Boolean): ShellContentSize {
        // A frozen transaction returns the real current pixels; the slot only pads, never resizes.
        if (fact.minimized || !allowResize) return ShellContentSize(fact.sizing.width, fact.sizing.height)
        val sizing = fact.sizing
        val ppm = fact.pixelsPerMeter.toDouble()
        val width = if (sizing.minWidth == sizing.maxWidth) sizing.width
            else (slotWidthM * ppm).roundToInt().coerceIn(sizing.minWidth, sizing.maxWidth)
        val height = if (sizing.minHeight == sizing.maxHeight) sizing.height
            else (heightM * ppm).roundToInt().coerceIn(sizing.minHeight, sizing.maxHeight)
        val size = fact.resizePolicy.constrain(sizing, width, height)
        return ShellContentSize(size.width, size.height)
    }

    }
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

    internal fun widthRange(fact: ShellWindowFacts): IntRange? =
        axis(fact, true)?.let { it.minimum..it.maximum }

    internal fun heightRange(fact: ShellWindowFacts): IntRange? =
        axis(fact, false)?.let { it.minimum..it.maximum }

    /** Convert a strict one-square body gap to envelope spacing; outboard UI never widens the gap. */
    private fun verticalGaps(facts: List<ShellWindowFacts>): List<Double> = facts.zipWithNext { upper, lower ->
        ShellDesktopDefaults.TILED_GAP_M-upper.bottomExtentM-lower.topExtentM
    }

    /** A dissolved stack refills its surviving column and any member now in an independent column. */
    private fun separatedColumn(workspace: ShellWorkspaceId, column: ShellColumn, history: ShellDesktopSnapshot): Boolean {
        fun previous(row: ShellWorkspaceId, id: ShellColumnId): ShellColumn? =
            history.topology.rowPositions[row]?.let {index ->history.rows[index].columns.firstOrNull {it.id==id}}
        val original=previous(workspace,column.id)
        if(original!=null && original.members.size>1 && original.members.any {old ->column.members.none {it.id==old.id}})
            return true
        val single=column.members.singleOrNull() ?: return false
        val owner=history.membership[single.id] as? ShellMembership.Tiled ?: return false
        return (owner.workspace!=workspace || owner.column!=column.id) &&
            previous(owner.workspace,owner.column)?.members?.size?.let {it>1}==true
    }

    /** Eleven body squares; each internal seam consumes exactly one visible square. */
    internal fun heightCapacity(facts: List<ShellWindowFacts>): Int? {
        if (facts.isEmpty()) return null
        val capacity = ShellDesktopDefaults.ROW_HEIGHT - (facts.size - 1) * ShellDesktopDefaults.SNAP_CELLS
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

    /** Centre the actual occupied block, leaving equal free space above and below the column. */
    private fun centeredColumnTop(heights: List<Double>, gaps: List<Double>): Double =
        (heights.sum() + gaps.sum()) / 2


    /**
     * Unwrapped arc centres for every slot. Null means no forward step satisfies the separation
     * rules, so the caller rejects instead of publishing an overlapping row.
     */
    private fun arcs(row: ShellDesktopRow, rects: List<ShellRect>, preferences: DesktopPreferences,
        band: ShellRowTrack? = null): List<Double>? {
        val result = ArrayList<Double>(rects.size)
        var index = 0
        var u = 0.0
        var previous = emptyList<ShellRect>()
        // A visible row uses its own trajectory. Cold rows are validated at their future active
        // profile and re-solved before presentation, without creating hidden endpoints.
        val spacingBand = band?.takeIf { it.comfortable }
            ?: ShellRowTrack(-ShellTrackLayout.HEIGHT_M/2,0.0,0.0,ShellTrackLayout.HEIGHT_M)
        for (column in row.columns) {
            val current = rects.subList(index, index + column.members.size)
            if (previous.isNotEmpty()) {
                val step = arcStep(previous, current, preferences, spacingBand) ?: return null
                u += step
            }
            repeat(current.size) { result += u }
            previous = current
            index += column.members.size
        }
        return result
    }

    /** Keep the same logical reading position when track geometry changes the physical column spacing. */
    private fun remapFocus(before: List<Double>, after: List<Double>, focus: Double): Double {
        if (before.isEmpty() || before == after) return focus
        val right = before.indexOfFirst { it > focus }
        if (right < 0) return after.last() + focus - before.last()
        if (right == 0) return after.first() + focus - before.first()
        val left = right - 1
        val fraction = (focus - before[left]) / (before[right] - before[left])
        return after[left] + fraction * (after[right] - after[left])
    }

    /** Insertions/removals keep surviving columns as reading anchors, rather than old arc numbers. */
    private fun remapFocus(before: ShellTiledRowGeometry, after: ShellTiledRowGeometry, focus: Double,
        readable: (WindowId) -> Boolean, source: ShellDesktopSnapshot, target: ShellDesktopSnapshot): Double {
        val survivors = before.ids.filter { it in after.positions }
        if (before.ids.any { it !in after.positions }) {
            // A removed column leaves no reading anchor. Snap to a surviving body instead of
            // extrapolating the vacant old position, including the last remaining column.
            val anchor=survivors.filter(readable).minWithOrNull(compareBy<WindowId>(
                { abs(before.arcs[before.positions.getValue(it)]-focus) },
                { -before.arcs[before.positions.getValue(it)] }))
                ?: after.ids.firstOrNull(readable)
            return anchor?.let { after.arcs[after.positions.getValue(it)] } ?: focus
        }
        // A split sends one of the old coincident anchors to a new column. The members that
        // retain their column own the reading position, independently of top/bottom or list order.
        val retained = survivors.filter { readable(it) && source.membership[it] == target.membership[it] }
        val retainedOwners = retained.mapTo(HashSet()) { source.membership[it] }
        val separated = survivors.any {
            source.membership[it] != target.membership[it] && source.membership[it] in retainedOwners
        }
        if (separated) {
            val anchors = retained.map { id ->
                before.arcs[before.positions.getValue(id)] to after.arcs[after.positions.getValue(id)]
            }.distinctBy { it.first }
            return remapFocus(anchors.map { it.first }, anchors.map { it.second }, focus)
        }
        if (before.ids == after.ids) return remapFocus(before.arcs, after.arcs, focus)
        if (survivors.isEmpty() || survivors != after.ids.filter { it in before.positions }) return focus
        val anchors = survivors.map { id ->
            before.arcs[before.positions.getValue(id)] to after.arcs[after.positions.getValue(id)]
        }.distinctBy { it.first }
        return remapFocus(anchors.map { it.first }, anchors.map { it.second }, focus)
    }

    /** The previous track solver: scan the first feasible interval, then refine its real edge gap. */
    private fun arcStep(previous: List<ShellRect>, current: List<ShellRect>,
        preferences: DesktopPreferences, band: ShellRowTrack?): Double? {
        val viewport = ShellCurvedViewport(preferences)
        val widthSum = previous.maxOf { it.width } + current.maxOf { it.width }
        val high = min(2 * (widthSum + ShellDesktopDefaults.TILED_GAP_M), PI * viewport.radiusM)
        if (!high.isFinite() || high <= 0.0) return null
        val corners = FloatArray(24)
        fun feasible(step: Double) = orderedGap(previous,current,step,viewport,band,corners) &&
            observationGap(previous,current,step,viewport,band,corners)
        var outside = 0.0
        var cursor = 0.0
        var found = -1.0
        while (cursor < high) {
            cursor = min(high,cursor+.02)
            if (feasible(cursor)) { found=cursor; break }
            outside=cursor
        }
        if (found < 0.0) return null
        var inside=found
        repeat(24) {
            val middle=(outside+inside)/2
            if(feasible(middle))inside=middle else outside=middle
        }
        return inside
    }

    /**
     * The right column must stay right of the left one along the mid tangent. A plain distance test
     * accepts two planes that are apart in depth while already interleaving in view.
     */
    private fun orderedGap(previous: List<ShellRect>, current: List<ShellRect>, step: Double,
        viewport: ShellCurvedViewport, band: ShellRowTrack?, corners: FloatArray): Boolean {
        val mid = step / 2
        val pose = if (band == null) viewport.surface(mid, 0.0) else viewport.trackPoint(mid, 0.0, 0.0, band)
        val axis = pose.rotation.rotateVector(Vector3(1f, 0f, 0f))
        val length = sqrt((axis.x * axis.x + axis.y * axis.y + axis.z * axis.z).toDouble())
        if (!length.isFinite() || length < 1e-6) return false
        val tx = axis.x / length
        val ty = axis.y / length
        val tz = axis.z / length
        for (a in previous) for (b in current) {
            cornersOf(a, 0.0, 0.0, band, viewport, corners, 0)
            cornersOf(b, step, 0.0, band, viewport, corners, 12)
            var rightmostLeft = Double.NEGATIVE_INFINITY
            var leftmostRight = Double.POSITIVE_INFINITY
            for (index in 0 until 4) {
                rightmostLeft = max(rightmostLeft, corners[index * 3] * tx + corners[index * 3 + 1] * ty + corners[index * 3 + 2] * tz)
                leftmostRight = min(leftmostRight, corners[12 + index * 3] * tx + corners[12 + index * 3 + 1] * ty + corners[12 + index * 3 + 2] * tz)
            }
            // One visible grid square belongs to the pair's middle tangent. Observation checks
            // below prevent interleaving without reserving this margin three more times.
            if (leftmostRight - rightmostLeft < ShellDesktopDefaults.TILED_GAP_M * pose.scale) return false
        }
        return true
    }

    /**
     * Non-interleaving from the fixed reading eye for vertically overlapping pairs, checked with
     * the left column, the right column and the midpoint in front. Corners already behind the eye
     * are skipped: they are not visible from this reference at all.
     */
    private fun observationGap(previous: List<ShellRect>, current: List<ShellRect>, step: Double,
        viewport: ShellCurvedViewport, band: ShellRowTrack?, corners: FloatArray): Boolean {
        if (band == null || !band.comfortable) return true
        for (viewIndex in 0..2) {
            val focus = when (viewIndex) {
                0 -> 0.0
                1 -> step
                else -> step / 2
            }
            for (a in previous) for (b in current) {
                if (!overlapsVertically(a, b)) continue
                val left = angularSpan(a, 0.0, focus, band, viewport, corners, 0) ?: continue
                val right = angularSpan(b, step, focus, band, viewport, corners, 12) ?: continue
                if (right.first < left.second)
                    return false
            }
        }
        return true
    }

    private fun overlapsVertically(a: ShellRect, b: ShellRect): Boolean =
        max(a.y - a.height / 2, b.y - b.height / 2) < min(a.y + a.height / 2, b.y + b.height / 2)

    /** Writes the four visible corners of [rect] as xyz triples at [offset]. */
    private fun cornersOf(rect: ShellRect, u: Double, focusU: Double, band: ShellRowTrack?,
        viewport: ShellCurvedViewport, out: FloatArray, offset: Int) {
        val pose = if (band == null) viewport.surface(u, rect.y) else viewport.trackPoint(u, rect.y, focusU, band)
        val hw = (rect.width * pose.scale / 2).toFloat()
        val hh = (rect.height * pose.scale / 2).toFloat()
        var index = offset
        for (sy in 0..1) for (sx in 0..1) {
            val p = pose.position + pose.rotation.rotateVector(
                Vector3(if (sx == 0) -hw else hw, if (sy == 0) -hh else hh, 0f))
            out[index++] = p.x
            out[index++] = p.y
            out[index++] = p.z
        }
    }

    /** Horizontal viewing interval of one rect: (left yaw, right yaw, nearest depth). */
    private fun angularSpan(rect: ShellRect, u: Double, focusU: Double, band: ShellRowTrack,
        viewport: ShellCurvedViewport, out: FloatArray, offset: Int): Triple<Double, Double, Double>? {
        cornersOf(rect, u, focusU, band, viewport, out, offset)
        var left = Double.POSITIVE_INFINITY
        var right = Double.NEGATIVE_INFINITY
        var near = Double.POSITIVE_INFINITY
        for (index in 0 until 4) {
            val x = out[offset + index * 3].toDouble()
            val depth = viewport.eyeDistanceM - out[offset + index * 3 + 2].toDouble()
            if (depth <= .1) return null
            val yaw = atan2(x, depth)
            left = min(left, yaw)
            right = max(right, yaw)
            near = min(near, depth)
        }
        return Triple(left, right, near)
    }

    /** One member's visible horizontal envelope relative to its own body centre. */
    private class VisibleEnvelope(val left: Double, val right: Double) {
        val offsetX get() = (right - left) / 2
    }

    /**
     * Actual application footprint: body, complete bottom toolbar and real side panels. Hidden
     * frame/corner discovery geometry and padded integer slots do not reserve visible whitespace.
     */
    private fun visibleEnvelope(fact: ShellWindowFacts, bodyWidthM: Double): VisibleEnvelope {
        val bodyHalf = bodyWidthM / 2
        val title = ModelWindowChrome.WIDTH_M.toDouble() / 2
        return VisibleEnvelope(
            left = max(title, bodyHalf + fact.accessoryLeftM),
            right = max(title, bodyHalf + fact.accessoryRightM),
        )
    }

    /**
     * Uniform heights for an explicit combination or split. The column keeps its width; heights
     * share the available capacity as evenly as the real minimum/maximum allow in base cells,
     * and the remainder goes to the upper members in final order. Manual resize snapping is separate. [capacityLimit] lets a
     * caller keep the full column capacity while allocating only its expanded members.
     */
    internal fun stackHeights(facts: List<ShellWindowFacts>, capacityLimit: Int? = null): IntArray? {
        if (facts.isEmpty()) return null
        val capacity = heightCapacity(facts) ?: return null
        val limit = capacityLimit?.let { min(capacity, it) } ?: capacity
        if (limit <= 0) return null
        val lists = Array(facts.size) { index ->
            val range = heightRange(facts[index]) ?: return null
            if(facts[index].sizing.minHeight==facts[index].sizing.maxHeight) intArrayOf(range.first)
            else range.toList().toIntArray()
        }
        val pick = IntArray(facts.size)
        var used = 0
        for (index in lists.indices) {
            if (lists[index].isEmpty()) return null
            used += lists[index][0]
        }
        if (used > limit) return null
        while (true) {
            var chosen = -1
            for (index in lists.indices) {
                val next = pick[index] + 1
                if (next >= lists[index].size) continue
                if (used - lists[index][pick[index]] + lists[index][next] > limit) continue
                if (chosen < 0 || lists[index][pick[index]] < lists[chosen][pick[chosen]]) chosen = index
            }
            if (chosen < 0) break
            used += lists[chosen][pick[chosen] + 1] - lists[chosen][pick[chosen]]
            pick[chosen]++
        }
        return IntArray(facts.size) { lists[it][pick[it]] }
    }

    override fun plan(input: ShellLayoutInput): ShellPlanResult {
        val target = input.target
        val rows = target.topology.rows
        if (!input.preferences.valid() || target.mode != ShellDesktopMode.TILED || rows.isEmpty())
            return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val activeIndex = target.activeRow?.let { target.topology.rowPositions[it] }
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val bandRows = ShellTrackLayout.layout(rows.size, activeIndex, input.preferences.layoutDistanceM.toDouble(),
            bendDegrees = input.preferences.verticalBendDegrees)
        if (bandRows.size != rows.size) return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        // A frozen repair transacts real pixels, so it never reuses integer slots from the seed.
        val seed = input.geometrySource?.tiledGeometry?.takeIf { input.allowResize && input.reuseGeometry }
        val priorRows = input.geometrySource?.topology?.topology
        val history = input.geometrySource?.topology ?: input.source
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
                val current = if (geometry.preferences == input.preferences && geometry.tracks[row.id] == bandRows[rowIndex]) rowGeometry
                    else {
                        val recomputed = arcs(row, rowGeometry.rects, input.preferences, bandRows[rowIndex])
                            ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, rowGeometry.ids)
                        rowGeometry.copy(arcs = recomputed)
                    }
                for (id in current.ids) plans[id] = geometry.windows.getValue(id)
                geometryRows[row.id] = current
                solvedRows += row.copy(focusU = remapFocus(rowGeometry.arcs, current.arcs, row.focusU))
                continue
            }
            val solvedColumns = ArrayList<ShellColumn>(row.columns.size)
            val rowIds = ArrayList<WindowId>()
            val rowRects = ArrayList<ShellRect>()
            val rowOffsets = ArrayList<Vector3>()
            var left = 0.0
            for ((columnOrder, column) in row.columns.withIndex()) {
                if (column.members.isEmpty()) return ShellPlanResult.Rejected(ShellPlanRejection.EMPTY_SELECTION)
                val ids = column.members.map { it.id }
                val facts = ids.map { input.facts[it] ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(it)) }
                facts.firstOrNull { !it.constraintsValid }?.let { return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(it.id)) }
                val widths = facts.map { axis(it, true, input.allowResize) ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(it.id)) }
                val memberWidths = IntArray(facts.size) { index ->
                    val axis = widths[index]
                    val slot = column.members[index]
                    when {
                        slot.widthCells <= 0 -> if (input.allowResize) {
                            ShellDesktopDefaults.DEFAULT_COLUMN_CELLS.coerceIn(axis.minimum, axis.maximum)
                        } else axis.preferred
                        slot.widthCells in axis.minimum..axis.maximum -> slot.widthCells
                        slot.widthLocked -> return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(slot.id))
                        else -> axis.preferred
                    }
                }
                for ((index, fact) in facts.withIndex()) {
                    if (fact.sizing.minWidth == fact.sizing.maxWidth &&
                        fact.widthM > memberWidths[index] * ShellDesktopDefaults.CELL_M + 1e-6)
                        return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(fact.id))
                }
                val capacity = heightCapacity(facts)
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                val refill = input.allowResize && separatedColumn(row.id,column,history)
                val allocation = IntArray(facts.size)
                val active = facts.indices.filter { !facts[it].minimized }
                if (active.isNotEmpty()) {
                    val heightAxes = facts.map { axis(it, false, input.allowResize) ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(it.id)) }
                    val solved = if(refill) stackHeights(active.map {facts[it]},capacity) else {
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
                        allocateHeights(minimum, maximum, preferred, capacity, locked)
                    } ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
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
                    contentSize(fact, memberWidths[index] * ShellDesktopDefaults.CELL_M, heights[index] * ShellDesktopDefaults.CELL_M, input.allowResize)
                }
                // Spacing follows real application pixels/accessories; invisible controls do not
                // inflate the gap between members.
                var columnLeft = 0.0
                var columnRight = 0.0
                for ((index, fact) in facts.withIndex()) {
                    if (fact.minimized) continue
                    val body = sizes[index].width / fact.pixelsPerMeter.toDouble()
                    val envelope = visibleEnvelope(fact, body)
                    columnLeft = max(columnLeft, envelope.left)
                    columnRight = max(columnRight, envelope.right)
                }
                if (columnLeft <= 0.0 || columnRight <= 0.0) {
                    // Every member is minimized: keep the plain slot so the column still has geometry.
                    columnLeft = memberWidths.max() * ShellDesktopDefaults.CELL_M / 2
                    columnRight = columnLeft
                }
                // Integer spans still own capacity and size memory, not extra visible whitespace.
                val columnWidth = columnLeft + columnRight
                val columnOffsetX = (columnRight - columnLeft) / 2
                val columnCenterX = left + columnWidth / 2
                val bands = facts.mapIndexed { index, fact ->
                    if (fact.minimized) 0.0 else sizes[index].height / fact.pixelsPerMeter.toDouble()
                }
                val occupiedHeights = facts.mapIndexed { index, fact -> fact.topExtentM + bands[index] + fact.bottomExtentM }
                val gaps=verticalGaps(facts)
                var top = centeredColumnTop(occupiedHeights,gaps)
                for ((index, fact) in facts.withIndex()) {
                    val size = sizes[index]
                    val slotHeight = occupiedHeights[index]
                    val rect = ShellRect(columnCenterX, top - slotHeight / 2, columnWidth, slotHeight)
                    rowIds += fact.id
                    rowRects += rect
                    rowOffsets += Vector3(columnOffsetX.toFloat(),
                        ((fact.topExtentM - fact.bottomExtentM) / 2).toFloat(), 0f)
                    plans[fact.id] = ShellPlannedWindow(fact.id, rect, size, null, false, visibility = 0f)
                    memories += WindowMetadataMutation.Put(fact.id, ShellMetadata.tiledLayout,
                        ShellTiledLayoutMemory(row.id.raw, rowIndex, column.id.raw, columnOrder, index,
                            memberWidths[index], heights[index]))
                    top -= slotHeight + gaps.getOrElse(index) {0.0}
                }
                solvedColumns += column.copy(
                    members = column.members.mapIndexed { index, slot -> slot.copy(widthCells = memberWidths[index], heightCells = heights[index],
                        heightLocked = if(refill && !facts[index].minimized)true else slot.heightLocked) })
                left += columnWidth + ShellDesktopDefaults.TILED_GAP_M
            }
            val rowArcs = arcs(row, rowRects, input.preferences,bandRows[rowIndex])
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, rowIds)
            val current = ShellTiledRowGeometry(rowIds,rowRects,rowArcs,rowOffsets)
            geometryRows[row.id]=current
            val before = input.geometrySource?.tiledGeometry?.rows?.get(row.id)
            val focus = if (before != null) remapFocus(before,current,row.focusU,
                readable = { input.facts[it]?.minimized != true },
                source = history, target = target) else row.focusU
            solvedRows += row.copy(columns = solvedColumns, focusU = focus)
        }
        return reproject(input.copy(target=target.withTopology(rows=solvedRows)),ShellTiledGeometry(plans,geometryRows,input.preferences,rows.mapIndexed { index,row -> row.id to bandRows[index] }.toMap()),memories)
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
        val widths = widthRange(targetFact)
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
        val offsets = ArrayList<Vector3>(rowGeometry.ids.size)
        val sizes = HashMap<WindowId, ShellContentSize>(rowGeometry.ids.size)
        var cursor = 0.0
        for (col in row.columns) {
            var columnLeft = 0.0
            var columnRight = 0.0
            for (member in col.members) {
                val fact = input.facts[member.id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
                if (fact.minimized) continue
                val body = if (member.id == draft.id) targetSize.width.toDouble() / fact.pixelsPerMeter
                    else (geometry.windows[member.id]?.size?.width ?: fact.sizing.width).toDouble() / fact.pixelsPerMeter
                val envelope = visibleEnvelope(fact, body)
                columnLeft = max(columnLeft, envelope.left)
                columnRight = max(columnRight, envelope.right)
            }
            if (columnLeft <= 0.0 || columnRight <= 0.0) {
                val first = col.members.firstOrNull()?.let { rowGeometry.positions[it.id] }
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                columnLeft = rowGeometry.rects[first].width / 2
                columnRight = columnLeft
            }
            val colWidth = columnLeft + columnRight
            val columnOffsetX = (columnRight - columnLeft) / 2
            val occupiedHeights = col.members.map { member ->
                val position = rowGeometry.positions[member.id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
                if (member.id == draft.id) targetFact.topExtentM + targetSize.height / targetFact.pixelsPerMeter.toDouble() + targetFact.bottomExtentM
                else rowGeometry.rects[position].height
            }
            val gaps=verticalGaps(col.members.map {input.facts.getValue(it.id)})
            var top = centeredColumnTop(occupiedHeights,gaps)
            for ((index, member) in col.members.withIndex()) {
                val fact = input.facts[member.id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
                val isTargetMember = member.id == draft.id
                val height = occupiedHeights[index]
                val size = if (isTargetMember) targetSize
                    else (geometry.windows[member.id]?.size
                        ?: ShellContentSize(targetFact.sizing.width, targetFact.sizing.height))
                ids += member.id
                rects += ShellRect(cursor + colWidth / 2, top - height / 2, colWidth, height)
                offsets += Vector3(columnOffsetX.toFloat(),
                    ((fact.topExtentM - fact.bottomExtentM) / 2).toFloat(), 0f)
                sizes[member.id] = size
                top -= height + gaps.getOrElse(index) {0.0}
            }
            cursor += colWidth + ShellDesktopDefaults.TILED_GAP_M
        }
        val newArcs = arcs(row, rects, input.preferences,geometry.tracks[row.id])
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
        val newRow = ShellTiledRowGeometry(ids, rects, newArcs, offsets)
        val windows = LinkedHashMap(geometry.windows)
        for (index in ids.indices) {
            val id = ids[index]
            val old = windows[id] ?: continue
            windows[id] = old.copy(rect = rects[index], size = sizes[id] ?: old.size)
        }
        val focus = remapFocus(rowGeometry.arcs, newArcs, row.focusU)
        val state = if (focus == row.focusU) target else target.withViewports(
            target.rows.map { if (it.id == row.id) it.copy(focusU = focus) else it })
        return reproject(input.copy(target = state),
            ShellTiledGeometry(windows, geometry.rows + (row.id to newRow),
            input.preferences, geometry.tracks))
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
        val heights = List(target.rows.size) { ShellTrackLayout.HEIGHT_M }
        val bandRows = ShellTrackLayout.layout(heights, activeIndex, input.preferences.layoutDistanceM.toDouble(),
            bendDegrees = input.preferences.verticalBendDegrees)
        if (bandRows.size != target.rows.size)
            return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val bands = target.rows.mapIndexed { index, row -> row.id to bandRows[index] }.toMap()
        val preferenceChanged = geometry.preferences != input.preferences
        val trackChanged = geometry.tracks != bands
        val effectiveRows = HashMap<ShellWorkspaceId, ShellTiledRowGeometry>(
            if (preferenceChanged || trackChanged) geometry.rows.size else 0)
        // Every row's own depth/pitch participates in spacing, including a row becoming visible.
        if (preferenceChanged || trackChanged) {
            val rowsById = target.rows.associateBy { it.id }
            for ((id, cached) in geometry.rows) {
                val row = rowsById[id] ?: continue
                val recomputed = arcs(row, cached.rects, input.preferences,bands[id])
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, cached.ids)
                effectiveRows[id] = cached.copy(arcs = recomputed)
            }
        }
        val navigation = input.navigation
        val wanted = navigation?.center ?: navigation?.stepToward ?: navigation?.reveal
        var rows = target.rows.map { row ->
            val before = geometry.rows[row.id]
            val after = effectiveRows[row.id]
            if (before == null || after == null) row
            else row.copy(focusU = remapFocus(before.arcs, after.arcs, row.focusU))
        }
        if (wanted != null) {
            val owner = target.membership[wanted] as? ShellMembership.Tiled
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(wanted))
            val rowIndex = target.topology.rowPositions[owner.workspace]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
            val band = bands[owner.workspace]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            if (!band.comfortable)
                return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            val row = rows[rowIndex]
            val data = effectiveRows[row.id] ?: geometry.rows[row.id]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            val position = data.positions[wanted]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(wanted))
            val rect = data.rects[position]
            val u = data.arcs[position]
            val focus = when {
                navigation?.stepToward != null -> {
                    // The committed reading position owns the step, not the selected/dragged id.
                    // Repeated candidates start here again, so a preview cannot accumulate turns.
                    val columnArcs = row.columns.map { column ->
                        data.arcs[data.positions.getValue(column.members.first().id)]
                    }
                    val current = columnArcs.indices.minBy { abs(columnArcs[it] - row.focusU) }
                    val destination = row.columns.indexOfFirst { it.id == owner.column }
                    columnArcs[current + (destination - current).coerceIn(-1, 1)]
                }
                navigation?.center != null -> u
                else -> viewport.navigate(rect, u, row.focusU, input.reference, band)
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
            }
            // Explicit horizontal navigation rotates only the named row; ordinary selection never
            // enters this navigation path.
            rows = rows.map { if (it.id == owner.workspace) it.copy(focusU = focus) else it }
        }
        val state = if (rows == target.rows) target else target.withViewports(rows)
        val visible = ShellRowLanes.visibleRows(rows.size, activeIndex)
        val projected = ArrayList<Projected>()
        val windows = LinkedHashMap<WindowId, ShellPlannedWindow>(geometry.windows)
        for (lane in visible) {
            val row = rows[lane.index]
            if (row.columns.isEmpty()) continue
            val band = bands[row.id] ?: continue
            if (!band.comfortable) continue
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
                    input.reference, band)
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(id))
                val offset = data.bodyOffsets.getOrNull(position) ?: Vector3.ZERO
                val body = projection.pose.compose(ShellPose(Vector3(-offset.x, -offset.y, 0f)))
                val horizontal = if (distance == 2) ModelEdgeFade(
                    horizontal = if (column < focusColumn) ModelHorizontalEdge.LEFT else ModelHorizontalEdge.RIGHT,
                    fraction = .5f) else null
                windows[id] = geometry.windows.getValue(id).copy(pose = body, interactive = true,
                    preview = false, visibility = 1f, edgeFade = horizontal)
                projected += Projected(id, rect, projection, lane.index)
            }
        }
        projected.sortBy { it.left }
        for (first in projected.indices) for (second in first + 1 until projected.size) {
            val a = projected[first]
            val b = projected[second]
            if (b.left > a.right) break
            // Same-row spacing is already solved by arcs(); adjacent rows intentionally share a
            // boundary, so only non-adjacent tracks need the thick-envelope check.
            if (abs(a.rowIndex - b.rowIndex) <= 1) continue
            if (abs(a.projection.local.position.y - b.projection.local.position.y) > a.radius + b.radius) continue
            if (viewport.intersects(a.projection, a.rect, b.projection, b.rect))
                return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(a.id, b.id))
        }
        val effectiveGeometry = if (effectiveRows.isEmpty()) {
            if (geometry.preferences == input.preferences && geometry.tracks == bands) geometry
            else geometry.copy(preferences = input.preferences, tracks = bands)
        } else ShellTiledGeometry(geometry.windows, geometry.rows + effectiveRows,
            input.preferences, bands)
        return ShellPlanResult.Success(ShellDesktopPlan(input.source.revision, input.metadataRevision, state,
            ShellProjectedWindows(effectiveGeometry.windows, windows), input.affected, memories,
            input.reference, input.preferences, tiledGeometry = effectiveGeometry))
    }
}
