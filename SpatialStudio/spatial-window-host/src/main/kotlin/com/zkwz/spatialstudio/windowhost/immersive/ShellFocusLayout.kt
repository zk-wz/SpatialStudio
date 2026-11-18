package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.max

/** Continuous-size task solver. An explicit task is never silently split or scaled down. */
internal class ShellFocusLayout : ShellLayoutStrategy {
    internal data class Conversion(val tasks: List<ShellTask>, val unmigratable: List<WindowId>)

    private fun overlaps(a: ShellRect, b: ShellRect): Boolean =
        a.left < b.right && a.right > b.left && a.bottom < b.top && a.top > b.bottom

    private fun envelopeHeight(fact: ShellWindowFacts) =
        (if (fact.minimized) 0.0 else fact.heightM) + fact.bottomExtentM + fact.topExtentM

    /** Member coordinates are body centres; the envelope centre carries the real panel/title offset. */
    private fun envelope(fact: ShellWindowFacts, bodyX: Double, bodyY: Double) =
        ShellRect(bodyX + fact.envelopeOffsetX, bodyY + fact.envelopeOffsetY,
            fact.envelopeWidthM, envelopeHeight(fact))

    /** Valid memory is kept; an impossible relative layout is repacked in reading order, never scaled. */
    internal fun arrange(task: ShellTask, facts: Map<WindowId, ShellWindowFacts>,
        pinned: WindowId? = null): ShellTask? =
        if (pinned == null) repack(task, facts) else pinnedLayout(task, facts, pinned)

    private fun repack(task: ShellTask, facts: Map<WindowId, ShellWindowFacts>): ShellTask? {
        val width = ShellDesktopDefaults.FOCUS_WIDTH_M
        val height = ShellDesktopDefaults.FOCUS_HEIGHT_M
        val current = task.members.map { member ->
            val fact = facts[member.id] ?: return null
            if (!fact.usable) return null
            envelope(fact, member.xM, member.yM)
        }
        val valid = current.all { it.left >= -width / 2 - 1e-7 && it.right <= width / 2 + 1e-7 &&
            it.bottom >= -height / 2 - 1e-7 && it.top <= height / 2 + 1e-7 } &&
            current.indices.all { i -> (i + 1 until current.size).none { j -> overlaps(current[i], current[j]) } }
        if (valid) return task
        var left = -width / 2
        var top = height / 2
        var rowHeight = 0.0
        val placed = ArrayList<ShellTaskMember>(task.members.size)
        for (member in task.members) {
            val fact = facts[member.id] ?: return null
            val w = fact.envelopeWidthM
            val h = envelopeHeight(fact)
            if (w > width + 1e-7 || h > height + 1e-7) return null
            if (left > -width / 2 && left + w > width / 2 + 1e-7) {
                left = -width / 2; top -= rowHeight + ShellDesktopDefaults.GAP_M; rowHeight = 0.0
            }
            if (top - h < -height / 2 - 1e-7) return null
            // Pack the complete envelope, then convert its centre back to the body centre.
            placed += member.copy(xM = left + w / 2 - fact.envelopeOffsetX,
                yM = top - h / 2 - fact.envelopeOffsetY)
            left += w + ShellDesktopDefaults.GAP_M
            rowHeight = max(rowHeight, h)
        }
        return task.copy(members = placed)
    }

    /**
     * Offer the largest common content-size factor this shelf solver can place, within each
     * application's real min/fixed axes. Only the resulting real pixel sizes enter the preview;
     * the body texture is never visually squeezed and an impossible minimum still rejects.
     */
    internal fun fit(task: ShellTask, facts: Map<WindowId, ShellWindowFacts>): Pair<ShellTask, Map<WindowId, ShellWindowFacts>>? {
        arrange(task,facts)?.let {return it to emptyMap()}
        fun sizes(factor: Double): Map<WindowId, ShellWindowFacts> = task.members.associate {member ->
            val fact=facts.getValue(member.id)
            val sizing=fact.sizing
            val readableWidth=minOf(sizing.width,kotlin.math.ceil(
                ShellDesktopDefaults.MIN_WIDTH*ShellDesktopDefaults.CELL_M*fact.pixelsPerMeter).toInt())
            val readableHeight=minOf(sizing.height,kotlin.math.ceil(
                ShellDesktopDefaults.MIN_HEIGHT*ShellDesktopDefaults.CELL_M*fact.pixelsPerMeter).toInt())
            val width=max(max(sizing.minWidth,readableWidth),(sizing.width*factor).toInt()).coerceAtMost(sizing.width)
            val height=max(max(sizing.minHeight,readableHeight),(sizing.height*factor).toInt()).coerceAtMost(sizing.height)
            member.id to fact.copy(sizing=fact.resizePolicy.constrain(sizing.copy(width=width,height=height)))
        }
        var best=sizes(0.0)
        var layout=arrange(task,best)?:return null
        var low=0.0;var high=1.0
        repeat(12) {
            val mid=(low+high)/2
            val candidate=sizes(mid)
            val packed=arrange(task,candidate)
            if(packed==null)high=mid else {low=mid;best=candidate;layout=packed}
        }
        return layout to best
    }

    private fun inside(rect: ShellRect, width: Double, height: Double): Boolean =
        rect.left >= -width / 2 - EPS && rect.right <= width / 2 + EPS &&
            rect.bottom >= -height / 2 - EPS && rect.top <= height / 2 + EPS

    /**
     * Explicit edit: [pinned] keeps exactly the user body target and real size. Members already legal
     * and clear of it stay; the rest take the first envelope slot built from the region and occupied
     * edges. An infeasible target is rejected, never silently rearranged back or scaled down.
     */
    private fun pinnedLayout(task: ShellTask, facts: Map<WindowId, ShellWindowFacts>,
        pinned: WindowId): ShellTask? {
        val width = ShellDesktopDefaults.FOCUS_WIDTH_M
        val height = ShellDesktopDefaults.FOCUS_HEIGHT_M
        val index = task.members.indexOfFirst { it.id == pinned }
        if (index < 0) return null
        val pinnedFact = facts[pinned] ?: return null
        if (!pinnedFact.usable) return null
        val occupied = ArrayList<ShellRect>(task.members.size)
        val pinnedRect = envelope(pinnedFact, task.members[index].xM, task.members[index].yM)
        if (!inside(pinnedRect, width, height)) return null
        occupied += pinnedRect
        val placed = arrayOfNulls<ShellTaskMember>(task.members.size)
        placed[index] = task.members[index]
        val displaced = ArrayList<Int>()
        for ((order, member) in task.members.withIndex()) {
            if (order == index) continue
            val fact = facts[member.id] ?: return null
            if (!fact.usable) return null
            val rect = envelope(fact, member.xM, member.yM)
            if (inside(rect, width, height) && occupied.none { overlaps(rect, it) }) {
                occupied += rect
                placed[order] = member
            } else displaced += order
        }
        for (order in displaced) {
            val member = task.members[order]
            val fact = facts.getValue(member.id)
            val w = fact.envelopeWidthM
            val h = envelopeHeight(fact)
            if (w > width + EPS || h > height + EPS) return null
            val rect = slot(occupied, w, h, width, height) ?: return null
            occupied += rect
            // The slot is an envelope position; the presented pose stays the body centre.
            placed[order] = member.copy(xM = rect.x - fact.envelopeOffsetX,
                yM = rect.y - fact.envelopeOffsetY)
        }
        return task.copy(members = placed.filterNotNull())
    }

    /**
     * First free envelope position by top-to-bottom then left-to-right order. Candidates are the
     * region edges and each occupied envelope's right/bottom plus the real gap; no optimal search.
     */
    private fun slot(occupied: List<ShellRect>, w: Double, h: Double, width: Double, height: Double): ShellRect? {
        val xs = (listOf(-width / 2) + occupied.map { it.right + ShellDesktopDefaults.GAP_M }).distinct().sorted()
        val ys = (listOf(height / 2) + occupied.map { it.bottom - ShellDesktopDefaults.GAP_M })
            .distinct().sortedDescending()
        for (top in ys) for (left in xs) {
            val candidate = ShellRect(left + w / 2, top - h / 2, w, h)
            if (!inside(candidate, width, height)) continue
            if (occupied.any { overlaps(candidate, it) }) continue
            return candidate
        }
        return null
    }

    private companion object { const val EPS = 1e-7 }

    override fun plan(input: ShellLayoutInput): ShellPlanResult {
        val target = input.target
        val taskList = target.topology.tasks
        if (target.mode != ShellDesktopMode.FOCUS || !input.preferences.valid())
            return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val windows = LinkedHashMap<WindowId, ShellPlannedWindow>()
        val tasks = ArrayList<ShellTask>(taskList.size)
        val memories = ArrayList<WindowMetadataMutation>()
        for (task in taskList) {
            for (member in task.members) {
                val fact = input.facts[member.id]
                    ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
                if (!fact.usable) return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(member.id))
            }
            val pinned = input.focusEdit?.takeIf { edit -> task.members.any { it.id == edit } }
            val arranged = arrange(task, input.facts, pinned)
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, task.members.map { it.id })
            tasks += arranged
            for ((order, member) in arranged.members.withIndex()) {
                val fact = input.facts.getValue(member.id)
                windows[member.id] = ShellPlannedWindow(member.id, envelope(fact, member.xM, member.yM),
                    ShellContentSize(fact.sizing.width, fact.sizing.height), null, false)
                memories += WindowMetadataMutation.Put(member.id, ShellMetadata.focusLayout,
                    ShellFocusLayoutMemory(task.id.raw, order, member.xM, member.yM, fact.sizing.width, fact.sizing.height))
            }
        }
        return reproject(input.copy(target = target.withTopology(tasks = tasks)),
            ShellFocusGeometry(windows), memories)
    }

    /**
     * A task switch is not a layout change. Only the target active task's bodies get a pose; every
     * other member stays the cold solved entry, and no background fact is read.
     */
    fun reproject(input: ShellLayoutInput, geometry: ShellFocusGeometry,
        memories: List<WindowMetadataMutation> = emptyList()): ShellPlanResult {
        if (!input.preferences.valid()) return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val target = input.target
        if (target.tasks.isEmpty() && target.activeTask == null && target.membership.isEmpty())
            return ShellPlanResult.Success(ShellDesktopPlan(input.source.revision, input.metadataRevision, target,
                emptyMap(), input.affected, memories, input.reference, input.preferences, focusGeometry = geometry))
        val task=target.activeTask?.let {target.topology.taskPositions[it]}?.let {target.tasks[it]}
            ?: return ShellPlanResult.Rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
        val projected = LinkedHashMap<WindowId, ShellPlannedWindow>()
        for (member in task.members) {
            val fact = input.facts[member.id]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
            if (fact.minimized) continue
            val cold = geometry.windows[member.id]
                ?: return ShellPlanResult.Rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(member.id))
            projected[member.id] = cold.copy(
                pose = input.reference.compose(ShellPose(Vector3(member.xM.toFloat(), member.yM.toFloat(), 0f))),
                interactive = true)
        }
        return ShellPlanResult.Success(ShellDesktopPlan(input.source.revision, input.metadataRevision, target,
            ShellProjectedWindows(geometry.windows, projected), input.affected, memories, input.reference,
            input.preferences, focusGeometry = geometry))
    }

    /** Whole columns are the indivisible conversion unit; an unplaceable column is reported, never shrunk. */
    internal fun convert(units: List<List<WindowId>>, facts: Map<WindowId, ShellWindowFacts>,
        nextId: () -> ShellTaskId): Conversion {
        val width = ShellDesktopDefaults.FOCUS_WIDTH_M
        val height = ShellDesktopDefaults.FOCUS_HEIGHT_M
        val tasks = ArrayList<ShellTask>()
        val unmigratable = ArrayList<WindowId>()
        var members = ArrayList<ShellTaskMember>()
        var left = -width / 2
        fun flush() {
            if (members.isNotEmpty()) { tasks += ShellTask(nextId(), members); members = ArrayList(); left = -width / 2 }
        }
        for (unit in units) {
            if (unit.isEmpty()) continue
            val unitFacts = unit.map { facts[it] ?: return Conversion(emptyList(), unit) }
            if (unitFacts.any { !it.usable }) return Conversion(emptyList(), unit)
            val unitWidth = unitFacts.maxOf { it.envelopeWidthM }
            val unitHeight = unitFacts.sumOf { envelopeHeight(it) } + ShellDesktopDefaults.GAP_M * (unitFacts.size - 1)
            if (unitWidth > width + 1e-7 || unitHeight > height + 1e-7) { unmigratable += unit; continue }
            if (members.isNotEmpty() && left + unitWidth > width / 2 + 1e-7) flush()
            var top = unitHeight / 2
            for (fact in unitFacts) {
                val h = envelopeHeight(fact)
                members += ShellTaskMember(fact.id, left + unitWidth / 2 - fact.envelopeOffsetX,
                    top - h / 2 - fact.envelopeOffsetY)
                top -= h + ShellDesktopDefaults.GAP_M
            }
            left += unitWidth + ShellDesktopDefaults.GAP_M
        }
        flush()
        return Conversion(tasks, unmigratable)
    }

    internal fun unitsFromTiled(rows: List<ShellDesktopRow>, include: Set<WindowId>): List<List<WindowId>> {
        val units = ArrayList<List<WindowId>>()
        for (row in rows) for (column in row.columns) {
            val ids = column.members.map { it.id }.filter { it in include }
            if (ids.isNotEmpty()) units += ids
        }
        return units
    }
}
