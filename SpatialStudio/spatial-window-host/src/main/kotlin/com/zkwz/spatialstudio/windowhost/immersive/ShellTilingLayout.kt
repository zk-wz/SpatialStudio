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

    /**
     * Unwrapped arc centres for every slot. Null means no forward step satisfies the separation
     * rules, so the caller rejects instead of publishing an overlapping row.
     */
    private fun arcs(rects: List<ShellRect>, preferences: DesktopPreferences,
        band: ShellRowTrack? = null): List<Double>? {
        val result = ArrayList<Double>(rects.size)
        var u = 0.0
        val spacingBand = band?.takeIf { it.comfortable }
            ?: ShellRowTrack(-ShellTrackLayout.HEIGHT_M / 2, 0.0, 0.0, ShellTrackLayout.HEIGHT_M)
        for (index in rects.indices) {
            if (index > 0) u += arcStep(rects[index - 1], rects[index], preferences, spacingBand) ?: return null
            result += u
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

    private fun ShellTiledRowGeometry.bodyCenter(position: Int, viewport: ShellCurvedViewport,
        track: ShellRowTrack): Double {
        val offset = bodyOffsets[position]
        return viewport.bodyArc(arcs[position], rects[position].y - offset.y, -offset.x.toDouble(), track)
    }

    private fun ShellTiledRowGeometry.adjacentBody(focusU: Double, step: Int, viewport: ShellCurvedViewport,
        track: ShellRowTrack, facts: Map<WindowId, ShellWindowFacts>): WindowId? {
        fun readable(index: Int) = facts[ids[index]]?.minimized != true
        val current = ids.indices.asSequence().filter(::readable).minByOrNull {
            abs(bodyCenter(it, viewport, track) - focusU)
        } ?: return null
        val candidates = if (step > 0) current + 1..ids.lastIndex else current - 1 downTo 0
        return candidates.firstOrNull(::readable)?.let(ids::get)
    }

    /** A missing reading column is replaced from the left first, then the right. */
    private inline fun retainedIndex(middle: Int, count: Int, available: (Int) -> Boolean): Int? =
        (middle downTo 0).firstOrNull(available) ?: (middle + 1 until count).firstOrNull(available)

    /** Resolve saved column identities against this solve, not against another mode's geometry. */
    private fun restoreFocus(saved: ShellTiledReading.Track, row: ShellDesktopRow, data: ShellTiledRowGeometry,
        input: ShellLayoutInput, track: ShellRowTrack): Double {
        val columns = row.columns
        val unchanged = columns.size == saved.columns.size && columns.indices.all { columns[it].id == saved.columns[it] }
        if (unchanged) return remapFocus(saved.arcs, data.arcs, saved.focusU)
        fun readable(index: Int) = !input.facts.getValue(data.ids[index]).minimized
        val middle = saved.arcs.indices.minByOrNull { abs(saved.arcs[it] - saved.focusU) }
        if (middle != null) {
            val positions = buildMap { columns.forEachIndexed { index, column -> put(column.id, index) } }
            val index = retainedIndex(middle, saved.columns.size) { old ->
                positions[saved.columns[old]]?.let(::readable) == true
            }
            if (index != null) {
                val position = positions.getValue(checkNotNull(saved.columns[index]))
                if (index == middle) return data.arcs[position] + (saved.focusU - saved.arcs[index])
                return data.bodyCenter(position, ShellCurvedViewport(input.preferences), track)
            }
        }
        // A completely new set of columns is a first placement, not the old viewport in metres.
        val visible = data.ids.indices.filter(::readable)
        val position = visible.getOrNull(visible.size / 2) ?: return 0.0
        return data.bodyCenter(position, ShellCurvedViewport(input.preferences), track)
    }

    /** Structural changes retain the reading window even when its column index changes. */
    private fun remapFocus(before: ShellTiledRowGeometry, after: ShellTiledRowGeometry, focus: Double,
        moved: Set<WindowId>, viewport: ShellCurvedViewport, track: ShellRowTrack,
        readable: (WindowId) -> Boolean): Double {
        if (before.ids == after.ids) return remapFocus(before.arcs, after.arcs, focus)
        if (before.ids.any { it !in after.positions }) {
            // Resolve the old centre before compacting columns. A wider left neighbour still
            // takes precedence over a closer right neighbour when the central window leaves.
            val middle = before.arcs.indices.minBy { abs(before.arcs[it] - focus) }
            fun available(index: Int): Boolean {
                val id = before.ids[index]
                return id in after.positions && readable(id)
            }
            val index = retainedIndex(middle, before.ids.size, ::available) ?: return focus
            return after.bodyCenter(after.positions.getValue(before.ids[index]), viewport, track)
        }
        val sourceOrder = compareBy<WindowId>(
            { abs(before.arcs[before.positions.getValue(it)] - focus) },
            { -before.arcs[before.positions.getValue(it)] },
        )
        val reading = before.ids.filter(readable).minWithOrNull(sourceOrder)
        val anchor = before.ids.filter { it in after.positions && it !in moved && readable(it) }
            .minWithOrNull(sourceOrder) ?: after.ids.firstOrNull(readable) ?: return focus
        val center = after.arcs[after.positions.getValue(anchor)]
        val offset = if (anchor == reading) focus - before.arcs[before.positions.getValue(anchor)]
            else 0.0
        return center + offset
    }

    /** The previous track solver: scan the first feasible interval, then refine its real edge gap. */
    private fun arcStep(previous: ShellRect, current: ShellRect,
        preferences: DesktopPreferences, band: ShellRowTrack?): Double? {
        val viewport = ShellCurvedViewport(preferences)
        val widthSum = previous.width + current.width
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
    private fun orderedGap(previous: ShellRect, current: ShellRect, step: Double,
        viewport: ShellCurvedViewport, band: ShellRowTrack?, corners: FloatArray): Boolean {
        val mid = step / 2
        val pose = if (band == null) viewport.surface(mid, 0.0) else viewport.trackPoint(mid, 0.0, 0.0, band)
        val axis = pose.rotation.rotateVector(Vector3(1f, 0f, 0f))
        val length = sqrt((axis.x * axis.x + axis.y * axis.y + axis.z * axis.z).toDouble())
        if (!length.isFinite() || length < 1e-6) return false
        val tx = axis.x / length
        val ty = axis.y / length
        val tz = axis.z / length
        cornersOf(previous, 0.0, 0.0, band, viewport, corners, 0)
        cornersOf(current, step, 0.0, band, viewport, corners, 12)
        var rightmostLeft = Double.NEGATIVE_INFINITY
        var leftmostRight = Double.POSITIVE_INFINITY
        for (index in 0 until 4) {
            rightmostLeft = max(rightmostLeft, corners[index * 3] * tx + corners[index * 3 + 1] * ty + corners[index * 3 + 2] * tz)
            leftmostRight = min(leftmostRight, corners[12 + index * 3] * tx + corners[12 + index * 3 + 1] * ty + corners[12 + index * 3 + 2] * tz)
        }
        if (leftmostRight - rightmostLeft < ShellDesktopDefaults.TILED_GAP_M * pose.scale) return false
        return true
    }

    /**
     * Non-interleaving from the fixed reading eye for vertically overlapping pairs, checked with
     * the left column, the right column and the midpoint in front. Corners already behind the eye
     * are skipped: they are not visible from this reference at all.
     */
    private fun observationGap(previous: ShellRect, current: ShellRect, step: Double,
        viewport: ShellCurvedViewport, band: ShellRowTrack?, corners: FloatArray): Boolean {
        if (band == null || !band.comfortable) return true
        for (viewIndex in 0..2) {
            val focus = when (viewIndex) {
                0 -> 0.0
                1 -> step
                else -> step / 2
            }
            if (!overlapsVertically(previous, current)) continue
            val left = angularSpan(previous, 0.0, focus, band, viewport, corners, 0) ?: continue
            val right = angularSpan(current, step, focus, band, viewport, corners, 12) ?: continue
            if (right.first < left.second) return false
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

    override fun plan(input: ShellLayoutInput): ShellPlanResult {
        val target = input.target
        val rows = target.topology.rows
        if (!input.preferences.valid() || target.mode != ShellDesktopMode.TILED || rows.isEmpty())
            return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val activeIndex = target.activeRow?.let { target.topology.rowPositions[it] }
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val bandRows = ShellTrackLayout.layout(rows.size, activeIndex, input.preferences.trackLayoutDistanceM,
            bendDegrees = input.preferences.verticalBendDegrees)
        if (bandRows.size != rows.size) return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        // A frozen repair transacts real pixels, so it never reuses integer slots from the seed.
        val seed = input.geometrySource?.tiledGeometry?.takeIf { input.allowResize && input.reuseGeometry }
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
                val current = if (geometry.preferences == input.preferences && geometry.tracks[row.id] == bandRows[rowIndex]) rowGeometry
                    else {
                        val recomputed = arcs(rowGeometry.rects, input.preferences, bandRows[rowIndex])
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
            val bodyWidths = ArrayList<Double>(row.columns.size)
            var left = 0.0
            for ((columnOrder, column) in row.columns.withIndex()) {
                val slot = column.slot
                val id = slot.id
                val fact = input.facts[id] ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(id))
                if (!fact.constraintsValid) return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(id))
                val widths = axis(fact, true, input.allowResize)
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(id))
                val width = when {
                    slot.widthCells <= 0 && input.allowResize ->
                        ShellDesktopDefaults.DEFAULT_COLUMN_CELLS.coerceIn(widths.minimum, widths.maximum)
                    slot.widthCells in widths.minimum..widths.maximum -> slot.widthCells
                    slot.widthLocked -> return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(id))
                    else -> widths.preferred
                }
                if (fact.sizing.minWidth == fact.sizing.maxWidth &&
                    fact.widthM > width * ShellDesktopDefaults.CELL_M + 1e-6)
                    return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(id))
                val height = if (fact.minimized) {
                    slot.heightCells.takeIf { it > 0 } ?: axis(fact, false)?.preferred ?: ShellDesktopDefaults.MIN_HEIGHT
                } else {
                    val heights = axis(fact, false, input.allowResize)
                        ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(id))
                    val preferred = slot.heightCells.takeIf { it > 0 }
                        ?: if (input.allowResize) heights.maximum else heights.preferred
                    if (slot.heightLocked && preferred !in heights.minimum..heights.maximum)
                        return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(id))
                    preferred.coerceIn(heights.minimum, heights.maximum)
                }
                val size = contentSize(fact, width * ShellDesktopDefaults.CELL_M, height * ShellDesktopDefaults.CELL_M,
                    input.allowResize)
                val bodyWidth = size.width / fact.pixelsPerMeter.toDouble()
                val envelope = if (fact.minimized) {
                    val half = width * ShellDesktopDefaults.CELL_M / 2
                    VisibleEnvelope(half, half)
                } else visibleEnvelope(fact, bodyWidth)
                val columnWidth = envelope.left + envelope.right
                val bodyHeight = if (fact.minimized) 0.0 else size.height / fact.pixelsPerMeter.toDouble()
                val rect = ShellRect(left + columnWidth / 2, 0.0, columnWidth,
                    fact.topExtentM + bodyHeight + fact.bottomExtentM)
                rowIds += id
                rowRects += rect
                bodyWidths += bodyWidth
                rowOffsets += Vector3(envelope.offsetX.toFloat(),
                    ((fact.topExtentM - fact.bottomExtentM) / 2).toFloat(), 0f)
                plans[id] = ShellPlannedWindow(id, rect, size, null, false, visibility = 0f)
                memories += WindowMetadataMutation.Put(id, ShellMetadata.tiledLayout,
                    ShellTiledLayoutMemory(row.id.raw, rowIndex, column.id.raw, columnOrder, width, height,
                        slot.widthLocked, slot.heightLocked))
                solvedColumns += column.copy(slot = slot.copy(widthCells = width, heightCells = height))
                left += columnWidth + ShellDesktopDefaults.TILED_GAP_M
            }
            val rowArcs = arcs(rowRects, input.preferences,bandRows[rowIndex])
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, rowIds)
            val current = ShellTiledRowGeometry(rowIds,rowRects,rowArcs,rowOffsets,bodyWidths)
            geometryRows[row.id]=current
            val before = input.geometrySource?.tiledGeometry?.rows?.get(row.id)
            val saved = input.source.tiledReading?.tracks?.get(row.id)
            val focus = when {
                saved != null -> restoreFocus(saved, row, current, input, bandRows[rowIndex])
                before != null -> remapFocus(before,current,row.focusU,input.tiledMoved,
                    ShellCurvedViewport(input.preferences), bandRows[rowIndex],
                    readable = { input.facts[it]?.minimized != true })
                else -> row.focusU
            }
            solvedRows += row.copy(columns = solvedColumns, focusU = focus)
        }
        var solved = target.withTopology(rows = solvedRows)
        val active = solvedRows[activeIndex]
        if (input.source.tiledReading?.tracks?.containsKey(active.id) == true && active.columns.isNotEmpty()) {
            val data = geometryRows.getValue(active.id)
            val selected = data.ids.indices.minByOrNull { index ->
                if (input.facts.getValue(data.ids[index]).minimized) Double.POSITIVE_INFINITY
                else abs(data.arcs[index] - active.focusU)
            }?.let { data.ids[it] }?.takeUnless { input.facts.getValue(it).minimized }
            solved = solved.copy(selected = selected)
        }
        return reproject(input.copy(target = solved), ShellTiledGeometry(plans, geometryRows, input.preferences,
            rows.mapIndexed { index, row -> row.id to bandRows[index] }.toMap()), memories)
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
        if (row.columns.none { it.id == owner.column }) return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW)
        val rowGeometry = geometry.rows[row.id]
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT)
        val targetFact = input.facts[draft.id]
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(draft.id))
        val widths = widthRange(targetFact)
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val heights = heightRange(targetFact)
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val widthM = draft.widthM.toDouble().coerceIn(
            widths.first * ShellDesktopDefaults.CELL_M, widths.last * ShellDesktopDefaults.CELL_M)
        val heightM = draft.heightM.toDouble().coerceIn(
            heights.first * ShellDesktopDefaults.CELL_M,
            heights.last * ShellDesktopDefaults.CELL_M)
        val targetSize = contentSize(targetFact, widthM, heightM, true)
        val ids = ArrayList<WindowId>(rowGeometry.ids.size)
        val rects = ArrayList<ShellRect>(rowGeometry.ids.size)
        val offsets = ArrayList<Vector3>(rowGeometry.ids.size)
        val bodyWidths = ArrayList<Double>(rowGeometry.ids.size)
        val sizes = HashMap<WindowId, ShellContentSize>(rowGeometry.ids.size)
        var cursor = 0.0
        for (column in row.columns) {
            val id = column.slot.id
            val fact = input.facts[id] ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(id))
            val position = rowGeometry.positions[id]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(id))
            val isTarget = id == draft.id
            val size = if (isTarget) targetSize else geometry.windows[id]?.size
                ?: ShellContentSize(fact.sizing.width, fact.sizing.height)
            val bodyWidth = size.width / fact.pixelsPerMeter.toDouble()
            val envelope = if (fact.minimized) {
                val half = rowGeometry.rects[position].width / 2
                VisibleEnvelope(half, half)
            } else visibleEnvelope(fact, bodyWidth)
            val columnWidth = envelope.left + envelope.right
            val height = if (isTarget) fact.topExtentM + targetSize.height / fact.pixelsPerMeter.toDouble() + fact.bottomExtentM
                else rowGeometry.rects[position].height
            ids += id
            bodyWidths += bodyWidth
            rects += ShellRect(cursor + columnWidth / 2, 0.0, columnWidth, height)
            offsets += Vector3(envelope.offsetX.toFloat(),
                ((fact.topExtentM - fact.bottomExtentM) / 2).toFloat(), 0f)
            sizes[id] = size
            cursor += columnWidth + ShellDesktopDefaults.TILED_GAP_M
        }
        val newArcs = arcs(rects, input.preferences,geometry.tracks[row.id])
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
        val newRow = ShellTiledRowGeometry(ids, rects, newArcs, offsets, bodyWidths)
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
        val bandRows = ShellTrackLayout.layout(heights, activeIndex, input.preferences.trackLayoutDistanceM,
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
                val recomputed = arcs(cached.rects, input.preferences,bands[id])
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, cached.ids)
                effectiveRows[id] = cached.copy(arcs = recomputed)
            }
        }
        val navigation = input.navigation
        var rows = target.rows.map { row ->
            val before = geometry.rows[row.id]
            val after = effectiveRows[row.id]
            if (before == null || after == null) row
            else row.copy(focusU = remapFocus(before.arcs, after.arcs, row.focusU))
        }
        // Resolve the step after spacing changes, using the same body centres as explicit centring.
        val step = navigation?.step ?: 0
        val center = if (step == 0) navigation?.center else {
            val row = rows[activeIndex]
            val data = effectiveRows[row.id] ?: geometry.rows[row.id]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT)
            data.adjacentBody(row.focusU, step, viewport, bandRows[activeIndex], input.facts)
        }
        val wanted = center ?: navigation?.reveal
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
            val focus = if (center != null) {
                data.bodyCenter(position, viewport, band)
            } else viewport.navigate(rect, u, row.focusU, input.reference, band)
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(wanted))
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
            val focusColumn = data.arcs.indices.minByOrNull { abs(data.arcs[it] - row.focusU) } ?: 0
            for (position in data.ids.indices) {
                val id = data.ids[position]
                val fact = input.facts[id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(id))
                if (fact.minimized) continue
                val column = position
                val distance = abs(column - focusColumn)
                if (distance > ShellDesktopDefaults.TILED_VISIBLE_NEIGHBOURS) {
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
                val horizontal = if (distance == ShellDesktopDefaults.TILED_VISIBLE_NEIGHBOURS) ModelEdgeFade(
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
