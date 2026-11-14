package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.abs
import kotlin.math.max

/**
 * Every UI/input/debug action builds the same pure plan; only the coordinator publishes. External
 * commands validate once here; internal solvers trust live facts and never keep a second state map.
 */
internal class ShellDesktopController(
    val desktop: ShellDesktop,
    private val metadata: WindowMetadataStore,
    private val facts: () -> Map<WindowId, ShellWindowFacts>,
    private val reference: () -> ShellPose?,
    private val preferences: () -> DesktopPreferences,
    private val transitions: ShellTransitionCoordinator,
    private val reuseGeometry: ()->Boolean = {false},
) {
    private val tiled = ShellTilingLayout()
    private val focus = ShellFocusLayout()
    private val strategies: Map<ShellDesktopMode, ShellLayoutStrategy> =
        mapOf(ShellDesktopMode.TILED to tiled, ShellDesktopMode.FOCUS to focus)
    private var preview: Pair<Long, ShellDesktopPlan>? = null
    private var nextPreview = 1L
    val pendingPreview get() = preview

    fun request(command: ShellDesktopCommand): ShellCommandResult {
        if (command == ShellDesktopCommand.Cancel) { if (preview != null) preview = null; return ShellCommandResult.Unchanged }
        if (command is ShellDesktopCommand.Apply) {
            val candidate = preview?.takeIf { it.first == command.previewId }
                ?: return rejected(ShellPlanRejection.STALE_REVISION)
            if (transitions.preparing) return rejected(ShellPlanRejection.BUSY)
            preview = null
            return transitions.submit(candidate.first, candidate.second)
        }
        // A running size transaction owns the revision; publishing state now would fail its commit.
        if (transitions.preparing) return rejected(ShellPlanRejection.BUSY)
        val source = desktop.state.value
        // State/keys below never read the full fact map, plan a layout or rebuild the topology index.
        when (command) {
            is ShellDesktopCommand.Arrange -> {
                if (source.mode == ShellDesktopMode.FREEFORM) return ShellCommandResult.Unchanged
                val active = source.activeMembers()
                val requested = command.selected?.takeIf { it in active }
                val selected = if (command.enabled) requested ?: source.selected?.takeIf { it in active } ?: active.firstOrNull()
                    else source.selected
                if (source.arranging == command.enabled && source.selected == selected) return ShellCommandResult.Unchanged
                return stateOnly(source.copy(arranging = command.enabled, selected = selected))
            }
            is ShellDesktopCommand.Overview -> {
                if (source.mode == ShellDesktopMode.FREEFORM || source.overview == command.enabled) return ShellCommandResult.Unchanged
                return stateOnly(source.copy(overview = command.enabled))
            }
            is ShellDesktopCommand.Navigate -> navigateState(command.action, source)?.let { return it }
            is ShellDesktopCommand.Select -> {
                if (command.id in source.membership) {
                    val owner = source.membership.getValue(command.id)
                    val contextChanged = (owner is ShellMembership.Tiled && owner.workspace != source.activeRow) ||
                        (owner is ShellMembership.Focus && owner.task != source.activeTask)
                    // A tiled selection is the row-focus rotation, even inside the active row: it must
                    // submit a navigation plan so the two columns actually trade the reading position.
                    // Focus-task selection stays a state-only input handoff unless it crosses tasks.
                    if (owner !is ShellMembership.Tiled && !contextChanged)
                        return stateOnly(source.copy(selected = command.id))
                } else {
                    // A free window has no topology entry; only its own fact decides existence/eligibility.
                    val fact = facts()[command.id] ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                    if (!fact.manageable) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                    return stateOnly(source.copy(selected = command.id))
                }
            }
            else -> Unit
        }
        val actual = facts()
        val anchor = when (command) {
            is ShellDesktopCommand.Relocate -> command.reference
            is ShellDesktopCommand.Configure -> command.reference ?: reference()
            else -> reference()
        } ?: return rejected(ShellPlanRejection.PRESENTATION_UNAVAILABLE)
        var target = source
        var workingFacts = actual
        var needsPreview = true
        var navigation: ShellNavigation? = null
        var freeVisible: List<WindowId> = emptyList()
        var freeMinimized: Set<WindowId> = LinkedHashSet()
        var freeReflow = true
        var forced: Set<WindowId> = emptySet()
        var focusEdit: WindowId? = null
        val extra = ArrayList<WindowMetadataMutation>()

        fun manageable(ids: List<WindowId>): ShellCommandResult.Rejected? = when {
            ids.isEmpty() -> rejected(ShellPlanRejection.EMPTY_SELECTION)
            else -> ids.firstOrNull { actual[it]?.manageable != true }?.let {
                rejected(ShellPlanRejection.UNKNOWN_WINDOW, ids.filter { id -> actual[id]?.manageable != true })
            }
        }

        when (command) {
            is ShellDesktopCommand.SwitchMode -> {
                if (command.mode == source.mode) return ShellCommandResult.Unchanged
                val ids = if (source.mode == ShellDesktopMode.FREEFORM)
                    command.selection.distinct().ifEmpty { listOfNotNull(source.selected) }
                else source.orderedMembers()
                manageable(ids)?.let { return it }
                val selected = source.selected?.takeIf { it in ids } ?: ids.firstOrNull()
                when (command.mode) {
                    ShellDesktopMode.FREEFORM -> {
                        val active = source.activeMembers()
                        freeVisible = active.filter { actual[it]?.minimized != true }
                        freeMinimized = LinkedHashSet(ids.filter { it !in freeVisible })
                        freeReflow = true
                        target = source.withTopology(emptyList(), emptyList()).copy(mode = ShellDesktopMode.FREEFORM,
                            activeRow = null, activeTask = null, selected = selected, arranging = false, overview = false)
                    }
                    ShellDesktopMode.TILED -> {
                        target = tiledTarget(ids, source, actual, selected, anchor)
                            ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                        navigation = if(source.mode==ShellDesktopMode.FREEFORM)ShellNavigation(center=target.selected)
                            else ShellNavigation(reveal=target.selected)
                    }
                    ShellDesktopMode.FOCUS -> {
                        // Only a tiled band keeps its remembered focus geometry/size; leaving freeform
                        // uses the current readable size and one explicit task.
                        val factsForFocus = if (source.mode == ShellDesktopMode.TILED) restoreFocusSizes(ids, actual) else actual
                        val converted = focusTarget(ids, source, factsForFocus, selected, anchor)
                        if (converted.unmigratable.isNotEmpty())
                            return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, converted.unmigratable)
                        target = converted.target ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                        workingFacts = factsForFocus
                    }
                }
            }
            is ShellDesktopCommand.Join -> {
                val ids = command.ids.distinct()
                manageable(ids)?.let { return it }
                if (ids.any { it in source.membership }) return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, ids)
                target = insert(source, ids, command.destination, actual, anchor, sourceSlot = null)
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, ids)
                navigation = ShellNavigation(reveal = ids.first())
            }
            is ShellDesktopCommand.Move -> {
                val ids = command.ids.distinct()
                manageable(ids)?.let { return it }
                if (ids.any { it !in source.membership }) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, ids)
                val slots = HashMap<WindowId, ShellSlot>()
                val columns = HashMap<WindowId, ShellColumn>()
                for (row in source.rows) for (column in row.columns) for (slot in column.members) {
                    slots[slot.id] = slot
                    columns[slot.id] = column
                }
                target = insert(moveBase(source, ids, command.destination), ids, command.destination, actual, anchor, slots, columns)
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, ids)
                // A structural move must not rotate or recenter the row. The user is moving a body;
                // only an explicit Center/Navigate command owns viewport focus. Keeping the current
                // focusU also makes the drag preview stable while the target slot changes.
                navigation = null
            }
            is ShellDesktopCommand.SwapTiledMember -> {
                if (command.id !in source.membership) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val owner = source.membership[command.id] as? ShellMembership.Tiled
                    ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val rowIndex = source.topology.rowPositions[owner.workspace]
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val row = source.rows.getOrNull(rowIndex)
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val sourceIndex = row.columns.indexOfFirst { it.id == owner.column }
                val targetIndex = row.columns.indexOfFirst { it.id == command.column }
                if (sourceIndex < 0 || targetIndex < 0 || sourceIndex == targetIndex)
                    return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val sourceColumn = row.columns[sourceIndex]
                val targetColumn = row.columns[targetIndex]
                // A horizontal exchange only owns two single-member columns. Multi-member stacks
                // require an explicit vertical insertion and must not be silently split by a sweep.
                if (sourceColumn.members.size != 1 || targetColumn.members.size != 1)
                    return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                target = source.withTopology(rows = source.rows.map { candidate ->
                    if (candidate.id != row.id) candidate else {
                        val columns = candidate.columns.toMutableList()
                        columns[sourceIndex] = targetColumn
                        columns[targetIndex] = sourceColumn
                        candidate.copy(columns = columns)
                    }
                })
                // Exchange is a pure position operation; the row reference stays fixed.
                navigation = null
            }
            is ShellDesktopCommand.StackTiledMember -> {
                manageable(listOf(command.id))?.let { return it }
                val owner = source.membership[command.id] as? ShellMembership.Tiled
                    ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val rowIndex = source.topology.rowPositions[owner.workspace]
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val row = source.rows.getOrNull(rowIndex)
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val sourceIndex = row.columns.indexOfFirst { it.id == owner.column }
                val targetIndex = row.columns.indexOfFirst { it.id == command.column }
                if (sourceIndex < 0 || targetIndex < 0 || sourceIndex == targetIndex)
                    return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val sourceColumn = row.columns[sourceIndex]
                val targetColumn = row.columns[targetIndex]
                if (targetColumn.members.isEmpty()) return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val members = targetColumn.members.map { it.id }.toMutableList()
                members.add(command.index.coerceIn(0, members.size), command.id)
                val orderedFacts = members.map {
                    actual[it] ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(it))
                }
                val widths = tiled.widthRange(orderedFacts)
                    ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, members)
                if (targetColumn.widthCells !in widths)
                    return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, members)
                // One height source: the same solver gates the drag candidate and this plan.
                val heights = tiled.stackHeights(orderedFacts)
                    ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, members)
                val stacked = targetColumn.copy(members = members.mapIndexed { index, id ->
                    ShellSlot(id, heights[index], true)
                })
                val columns = row.columns.toMutableList()
                columns[targetIndex] = stacked
                if (sourceColumn.members.size == 1) columns.removeAt(sourceIndex)
                else columns[sourceIndex] = sourceColumn.copy(
                    members = sourceColumn.members.filterNot { it.id == command.id })
                target = source.withTopology(rows = source.rows.map {
                    if (it.id == row.id) it.copy(columns = columns) else it
                })
                // A combination is a structural edit; it never rotates or recenters the row.
                navigation = null
            }
            is ShellDesktopCommand.ReorderTiledMember -> {
                manageable(listOf(command.id))?.let { return it }
                val owner = source.membership[command.id] as? ShellMembership.Tiled
                    ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val row = source.rows.firstOrNull { it.id == owner.workspace }
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val column = row.columns.firstOrNull { it.id == owner.column }
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val from = column.members.indexOfFirst { it.id == command.id }
                if (from < 0) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val remaining = column.members.filterNot { it.id == command.id }
                if (command.index !in 0..remaining.size)
                    return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                if (command.index == from) return ShellCommandResult.Unchanged
                val members = remaining.toMutableList()
                members.add(command.index, column.members[from])
                target = source.withTopology(rows = source.rows.map { candidate ->
                    if (candidate.id != row.id) candidate else candidate.copy(columns = candidate.columns.map { existing ->
                        if (existing.id != column.id) existing else existing.copy(members = members)
                    })
                })
                // A vertical reorder keeps every slot's height and never rotates or recenters the row.
                navigation = null
            }
            is ShellDesktopCommand.SplitTiledMember -> {
                manageable(listOf(command.id))?.let { return it }
                val owner = source.membership[command.id] as? ShellMembership.Tiled
                    ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val row = source.rows.firstOrNull { it.id == owner.workspace }
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val columnIndex = row.columns.indexOfFirst { it.id == owner.column }
                if (columnIndex < 0) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val column = row.columns[columnIndex]
                if (column.members.size < 2)
                    return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val splitFact = actual[command.id]
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val beforeIndex = if (command.before == null) row.columns.size else {
                    val found = row.columns.indexOfFirst { it.id == command.before }
                    if (found < 0) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                    found
                }
                val remaining = column.members.filterNot { it.id == command.id }
                val remainingFacts = remaining.map {
                    actual[it.id] ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(it.id))
                }
                // Both columns fill the row again: the split member becomes its own column, and the
                // remaining members share the capacity their own titles and gaps still occupy.
                val splitHeight = tiled.stackHeights(listOf(splitFact))?.single()
                    ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(command.id))
                val fullCapacity = tiled.heightCapacity(remainingFacts)
                    ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(command.id))
                val expanded = remaining.filter { actual[it.id]?.minimized != true }
                val expandedHeights = if (expanded.isEmpty()) null else
                    tiled.stackHeights(expanded.map { actual.getValue(it.id) }, fullCapacity)
                        ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, remainingFacts.map { it.id })
                var cursor = 0
                val members = remaining.map { member ->
                    if (actual[member.id]?.minimized == true) member
                    else member.copy(heightCells = expandedHeights!![cursor++], heightLocked = true)
                }
                val split = ShellColumn(desktop.columnId(), column.widthCells,
                    listOf(ShellSlot(command.id, splitHeight, true)), column.widthLocked)
                val columns = row.columns.toMutableList()
                columns[columnIndex] = column.copy(members = members)
                columns.add(beforeIndex.coerceIn(0, columns.size), split)
                target = source.withTopology(rows = source.rows.map {
                    if (it.id != row.id) it else it.copy(columns = columns)
                })
                // A split is a structural edit; it never rotates or recenters the row.
                navigation = null
            }
            is ShellDesktopCommand.Remove -> {
                val ids = command.ids.distinct()
                manageable(ids)?.let { return it }
                if (ids.any { it !in source.membership }) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, ids)
                target = source.without(ids.toSet())
                freeVisible = ids.filter { actual[it]?.minimized != true }
                freeMinimized = LinkedHashSet(ids - freeVisible.toSet())
                freeReflow = true
                forced = ids.toSet()
                if (source.selected?.let { it in ids } == true) navigation = ShellNavigation(reveal = target.selected)
            }
            is ShellDesktopCommand.CreateTask -> {
                val ids = command.ids.distinct()
                manageable(ids)?.let { return it }
                if (source.mode == ShellDesktopMode.TILED) return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, ids)
                val ordered = readingOrder(ids, actual, anchor)
                val task = ShellTask(desktop.taskId(), ordered.map { ShellTaskMember(it, 0.0, 0.0) })
                val base = source.without(ids.toSet())
                target = base.withTopology(emptyList(), base.tasks + task).copy(mode = ShellDesktopMode.FOCUS,
                    activeRow = null, activeTask = task.id, selected = ordered.first(), arranging = false, overview = false)
            }
            is ShellDesktopCommand.MergeTask -> {
                val ids = command.ids.distinct()
                manageable(ids)?.let { return it }
                if (source.mode != ShellDesktopMode.FOCUS ||
                    source.tasks.none { it.id == command.task })
                    return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, ids)
                val destination = ShellDestination.Task(command.task)
                target = insert(moveBase(source, ids, destination), ids, destination, actual, anchor, null)
                    ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, ids)
                navigation = ShellNavigation(reveal = ids.first())
            }
            is ShellDesktopCommand.DissolveTask -> {
                val task = source.tasks.firstOrNull { it.id == command.id }
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val ids = task.members.map { it.id }
                target = source.without(ids.toSet())
                freeVisible = ids.filter { actual[it]?.minimized != true }
                freeMinimized = LinkedHashSet(ids - freeVisible.toSet())
                freeReflow = true
                forced = ids.toSet()
                if (source.selected?.let { it in ids } == true) navigation = ShellNavigation(reveal = target.selected)
            }
            is ShellDesktopCommand.ReorderColumn -> {
                val row = source.rows.firstOrNull { it.id == command.workspace } ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val column = row.columns.firstOrNull { it.id == command.column } ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val columns = row.columns.filterNot { it.id == column.id }.toMutableList()
                columns.add(command.index.coerceIn(0, columns.size), column)
                target = source.withTopology(rows = source.rows.map { if (it.id == row.id) it.copy(columns = columns) else it })
            }
            is ShellDesktopCommand.ResizeColumn -> {
                if (command.cells <= 0) return rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
                val row = source.rows.firstOrNull { it.id == command.workspace } ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                if (row.columns.none { it.id == command.column }) return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                target = source.withTopology(rows = source.rows.map { if (it.id != row.id) it else it.copy(columns = it.columns.map { column ->
                    if (column.id == command.column) column.copy(widthCells = command.cells, widthLocked = true) else column })
                })
            }
            is ShellDesktopCommand.ResizeMember -> {
                val slot = slotOf(source, command.id) ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
                if (command.heightCells <= 0) return rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
                if (slot.heightCells == command.heightCells && slot.heightLocked) return ShellCommandResult.Unchanged
                val owner=source.membership.getValue(command.id) as ShellMembership.Tiled
                target=source.withTopology(rows=source.rows.map {row ->
                    if(row.id!=owner.workspace)row else row.copy(columns=row.columns.map {column ->
                        if(column.id!=owner.column)column else column.copy(members=column.members.map {
                            if(it.id==command.id)it.copy(heightCells=command.heightCells,heightLocked=true)else it
                        })
                    })
                })
            }
            is ShellDesktopCommand.MoveFocusMember -> {
                val (member, _) = focusEditTarget(source, actual, command.id)
                    ?: return rejected(focusEditRejection(source, actual, command.id), listOf(command.id))
                if (!command.xM.isFinite() || !command.yM.isFinite())
                    return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                if (member.xM == command.xM && member.yM == command.yM) return ShellCommandResult.Unchanged
                val owner = source.membership.getValue(command.id) as ShellMembership.Focus
                target = source.withTopology(tasks = source.tasks.map { task ->
                    if (task.id != owner.task) task else task.copy(members = task.members.map {
                        if (it.id == command.id) it.copy(xM = command.xM, yM = command.yM) else it
                    })
                })
                focusEdit = command.id
                forced = setOf(command.id)
            }
            is ShellDesktopCommand.ResizeMemberSpan -> {
                val owner = source.membership[command.id] as? ShellMembership.Tiled
                    ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                val row = source.rows.firstOrNull { it.id == owner.workspace }
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val column = row.columns.firstOrNull { it.id == owner.column }
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW)
                val columnFacts = column.members.map { actual[it.id] ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(it.id)) }
                val widths = tiled.widthRange(columnFacts) ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS)
                val slot = column.members.firstOrNull { it.id == command.id }
                    ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                val widthCells = command.widthCells ?: column.widthCells
                val heightCells = command.heightCells ?: slot.heightCells
                if (widthCells <= 0 || heightCells <= 0) return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                if (widthCells !in widths) return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(command.id))
                val heights = tiled.heightRange(actual.getValue(command.id))
                    ?: return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                if (heightCells !in heights) return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(command.id))
                val capacity = tiled.heightCapacity(columnFacts)
                    ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(command.id))
                val others = column.members.filter { it.id != command.id }.sumOf { it.heightCells.coerceAtLeast(0) }
                if (heightCells + others > capacity) return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, listOf(command.id))
                target = source.withTopology(rows = source.rows.map { candidate ->
                    if (candidate.id != row.id) candidate else candidate.copy(columns = candidate.columns.map { existing ->
                        if (existing.id != column.id) existing else existing.copy(widthCells = widthCells, widthLocked = true,
                            members = existing.members.map { member ->
                                if (member.id == command.id) member.copy(heightCells = heightCells, heightLocked = true) else member
                            })
                    })
                })
            }
            is ShellDesktopCommand.ResizeFocusMember -> {
                val (_, fact) = focusEditTarget(source, actual, command.id)
                    ?: return rejected(focusEditRejection(source, actual, command.id), listOf(command.id))
                val sizing = fact.sizing
                // Continuous real pixels: never coerce a size the native limits or a fixed axis refuse.
                val valid = command.widthPx > 0 && command.heightPx > 0 &&
                    command.widthPx in sizing.minWidth..sizing.maxWidth &&
                    command.heightPx in sizing.minHeight..sizing.maxHeight &&
                    (sizing.minWidth != sizing.maxWidth || command.widthPx == sizing.width) &&
                    (sizing.minHeight != sizing.maxHeight || command.heightPx == sizing.height)
                if (!valid) return rejected(ShellPlanRejection.INVALID_CONSTRAINTS, listOf(command.id))
                if (sizing.width == command.widthPx && sizing.height == command.heightPx)
                    return ShellCommandResult.Unchanged
                // Only this window's working fact moves; the real resize still runs through the coordinator.
                workingFacts=FactOverrides(actual,mapOf(command.id to fact.copy(
                    sizing=sizing.copy(width=command.widthPx,height=command.heightPx))))
                focusEdit = command.id
                forced = setOf(command.id)
            }
            is ShellDesktopCommand.Select -> {
                // A same-row selection still rotates the row; only a cross-context click also
                // changes the active workspace/task. Arrange mode keeps the active row so a
                // neighbouring member never causes vertical movement.
                target = select(source, command.id, changeContext = !command.keepActiveRow)
                navigation = ShellNavigation(center = command.id)
                needsPreview = false
            }
            is ShellDesktopCommand.Navigate -> {
                when (command.action) {
                    DesktopAction.CENTER -> {
                        if (source.mode != ShellDesktopMode.TILED) return ShellCommandResult.Unchanged
                        val id = centerTarget(source, null) ?: return rejected(ShellPlanRejection.EMPTY_SELECTION)
                        target = source
                        navigation = ShellNavigation(center = id)
                        needsPreview = false
                    }
                    DesktopAction.PREVIOUS_WINDOW, DesktopAction.NEXT_WINDOW -> {
                        // FOCUS selection already published as state; this path is the tiled viewport reveal.
                        val applied=transitions.applied
                        val rowData=if(source.topology===applied?.topology?.topology)
                            applied.tiledGeometry?.rows?.get(source.activeRow) else null
                        val members=rowData?.ids?:source.activeMembers()
                        if (members.isEmpty()) return rejected(ShellPlanRejection.EMPTY_SELECTION)
                        val delta = if (command.action == DesktopAction.PREVIOUS_WINDOW) -1 else 1
                        val current=rowData?.positions?.get(source.selected)?:members.indexOf(source.selected)
                        val index = if (current < 0) (if (delta > 0) 0 else members.lastIndex)
                            else (current + delta).coerceIn(0, members.lastIndex)
                        if (members[index] == source.selected) return ShellCommandResult.Unchanged
                        target = select(source, members[index], changeContext = false)
                        navigation = ShellNavigation(center = members[index])
                        needsPreview = false
                    }
                    DesktopAction.PREVIOUS_CONTEXT, DesktopAction.NEXT_CONTEXT -> {
                        if (source.mode == ShellDesktopMode.FREEFORM) return ShellCommandResult.Unchanged
                        val delta = if (command.action == DesktopAction.PREVIOUS_CONTEXT) -1 else 1
                        if (source.mode == ShellDesktopMode.TILED) {
                            if (source.rows.isEmpty()) return rejected(ShellPlanRejection.EMPTY_SELECTION)
                            target = rowSwitch(source, delta) ?: return ShellCommandResult.Unchanged
                            navigation = null
                        } else {
                            // The active task decides what the focus field presents, so this needs a plan.
                            val tasks = source.tasks
                            if (tasks.isEmpty()) return rejected(ShellPlanRejection.EMPTY_SELECTION)
                            val index=((source.activeTask?.let {source.topology.taskPositions[it]}?:-1)+delta).coerceIn(0,tasks.lastIndex)
                            val task = tasks[index]
                            if (task.members.isEmpty()) return rejected(ShellPlanRejection.EMPTY_SELECTION)
                            target = source.copy(activeTask = task.id, selected = task.members.first().id)
                        }
                        if (target == source) return ShellCommandResult.Unchanged
                        needsPreview = false
                    }
                    DesktopAction.RELOCATE -> {
                        if (source.mode == ShellDesktopMode.FREEFORM) return ShellCommandResult.Unchanged
                        target = source
                        navigation = ShellNavigation(reveal = source.selected ?: source.activeMembers().firstOrNull())
                        needsPreview = false
                    }
                    DesktopAction.OVERVIEW -> error("handled as state above")
                }
            }
            is ShellDesktopCommand.Center -> {
                if (source.mode != ShellDesktopMode.TILED) return ShellCommandResult.Unchanged
                val id = centerTarget(source, command.id) ?: return rejected(ShellPlanRejection.EMPTY_SELECTION)
                target = source
                navigation = ShellNavigation(center = id)
                needsPreview = false
            }
            is ShellDesktopCommand.Configure -> {
                if (source.mode == ShellDesktopMode.FREEFORM) return ShellCommandResult.Unchanged
                target = source
                navigation = ShellNavigation(reveal = source.selected ?: source.activeMembers().firstOrNull())
            }
            is ShellDesktopCommand.Relocate -> {
                if (source.mode == ShellDesktopMode.FREEFORM) return ShellCommandResult.Unchanged
                target = source
                needsPreview = false
            }
            is ShellDesktopCommand.Minimize -> {
                val fact = actual[command.id] ?: return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                if (!fact.manageable) return rejected(ShellPlanRejection.UNKNOWN_WINDOW, listOf(command.id))
                if (fact.minimized) return ShellCommandResult.Unchanged
                workingFacts=FactOverrides(actual,mapOf(command.id to fact.copy(minimized=true)))
                forced = setOf(command.id)
                if (command.id in source.membership) {
                    extra += WindowMetadataMutation.Put(command.id, ShellMetadata.windowOptions,
                        (metadata.get(command.id, ShellMetadata.windowOptions) ?: ShellWindowOptions()).copy(minimized = true))
                    target = source
                } else {
                    freeMinimized = linkedSetOf(command.id)
                    freeReflow = false
                }
                needsPreview = false
            }
            is ShellDesktopCommand.Restore -> {
                val requested=actual[command.id]?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW,listOf(command.id))
                if(!requested.manageable)return rejected(ShellPlanRejection.UNKNOWN_WINDOW,listOf(command.id))
                var id=command.id
                var fact=requested
                val followed=requested.followOwner
                if(followed!=null && followed in source.membership) {
                    val ownerFact=actual[followed]?:return rejected(ShellPlanRejection.UNKNOWN_WINDOW,listOf(followed))
                    if(transitions.applied?.windows?.get(followed)?.interactive!=true || !ownerFact.contentReady) {
                        val options=metadata.get(id,ShellMetadata.windowOptions)
                        if(options?.minimized==true)extra+=WindowMetadataMutation.Put(id,ShellMetadata.windowOptions,options.copy(minimized=false))
                        id=followed;fact=ownerFact
                    }
                }
                val owner=source.membership[id]
                forced=setOf(id)
                if(owner==null) {
                    if(!fact.minimized && fact.contentReady)return ShellCommandResult.Unchanged
                    freeVisible=listOf(id);freeReflow=false
                } else {
                    if(fact.minimized)workingFacts=FactOverrides(actual,mapOf(id to fact.copy(minimized=false)))
                    val options=metadata.get(id,ShellMetadata.windowOptions)
                    if(options?.minimized==true)
                        extra+=WindowMetadataMutation.Put(id,ShellMetadata.windowOptions,options.copy(minimized=false))
                    val contextChanged=(owner is ShellMembership.Tiled && owner.workspace!=source.activeRow) ||
                        (owner is ShellMembership.Focus && owner.task!=source.activeTask)
                    if(!fact.minimized && fact.contentReady && options?.minimized!=true && !contextChanged && extra.isEmpty())
                        return stateOnly(source.copy(selected=id))
                    target=select(source,id,changeContext=true)
                    navigation=ShellNavigation(reveal=id)
                }
                needsPreview = false
            }
            is ShellDesktopCommand.Apply, ShellDesktopCommand.Cancel, is ShellDesktopCommand.Arrange,
            is ShellDesktopCommand.Overview -> error("handled above")
        }
        if(command is ShellDesktopCommand.CreateTask || command is ShellDesktopCommand.MergeTask) {
            val task=target.tasks.first {it.id==target.activeTask}
            val fitted=focus.fit(task,workingFacts)
                ?: return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT,task.members.map {it.id})
            target=target.withTopology(tasks=target.tasks.map {if(it.id==task.id)fitted.first else it})
            if(fitted.second.isNotEmpty())workingFacts=FactOverrides(workingFacts,fitted.second)
        }
        return layout(command, source, target, anchor, workingFacts, needsPreview, navigation, freeVisible, freeMinimized,
            freeReflow, extra, forced, focusEdit, actual)
    }

    private fun layout(
        command: ShellDesktopCommand, source: ShellDesktopSnapshot, target: ShellDesktopSnapshot, anchor: ShellPose,
        workingFacts: Map<WindowId, ShellWindowFacts>, previewRequested: Boolean,
        navigation: ShellNavigation? = null, freeVisible: List<WindowId> = emptyList(),
        freeMinimized: Set<WindowId> = LinkedHashSet(), freeReflow: Boolean = true,
        extra: List<WindowMetadataMutation> = emptyList(), forced: Set<WindowId> = emptySet(),
        focusEdit: WindowId? = null,
        sourceFacts: Map<WindowId,ShellWindowFacts> = workingFacts,
    ): ShellCommandResult {
        val prefs = preferences()
        val base: ShellDesktopPlan? = if (target.mode == ShellDesktopMode.FREEFORM) null else {
            val applied=transitions.applied
            val reuse=reuseGeometry()
            val invalidated=if(command is ShellDesktopCommand.Restore)
                forced.filterTo(LinkedHashSet()) {metadata.get(it,ShellMetadata.windowOptions)?.minimized==true}
                else forced
            val input=ShellLayoutInput(source,target,metadata.revision,workingFacts,anchor,prefs,
                target.membership.keys,navigation,focusEdit=focusEdit,
                geometrySource=applied.takeIf {reuse},invalidated=invalidated)
            val viewportOnly=command is ShellDesktopCommand.Navigate || command is ShellDesktopCommand.Center ||
                command is ShellDesktopCommand.Select ||
                command is ShellDesktopCommand.Relocate || command is ShellDesktopCommand.Configure ||
                command is ShellDesktopCommand.Restore && invalidated.isEmpty()
            val geometry=applied?.tiledGeometry
            // A row switch changes only activeRow. Reusing the committed row geometry keeps it a
            // pose-only transaction instead of re-solving sizes and waiting on content preparation.
            val rowSwitchOnly = target.mode == ShellDesktopMode.TILED && source.mode == ShellDesktopMode.TILED &&
                target.activeRow != source.activeRow && target.membership === source.membership &&
                target.rows.map { it.id } == source.rows.map { it.id } &&
                target.rows.indices.all { target.rows[it].columns === source.rows[it].columns }
            val canReuse=viewportOnly && reuse && (target.topology===source.topology || rowSwitchOnly) &&
                applied?.topology?.topology===source.topology
            val planned=when {
                canReuse && target.mode==ShellDesktopMode.TILED && geometry!=null ->tiled.reproject(input,geometry)
                canReuse && target.mode==ShellDesktopMode.FOCUS && applied?.focusGeometry!=null ->focus.reproject(input,applied.focusGeometry)
                else ->strategies.getValue(target.mode).plan(input)
            }
            when (val result = planned) {
                is ShellPlanResult.Rejected -> return ShellCommandResult.Rejected(result.reason, result.windows)
                is ShellPlanResult.Success -> result.plan
            }
        }
        val freeResult = if (freeVisible.isNotEmpty() || freeMinimized.isNotEmpty()) {
            val all = freeVisible + freeMinimized
            val memories = all.associateWith { id -> workingFacts[id]?.let(::freeMemory) }
            ShellFreeLayout.plan(freeVisible, freeMinimized, workingFacts, memories, anchor, prefs, freeReflow,
                if (target.mode == ShellDesktopMode.FREEFORM) 0.0 else ShellDesktopDefaults.FREE_DEPTH_M)
        } else null
        if (freeResult != null && freeResult.rejected.isNotEmpty())
            return rejected(ShellPlanRejection.NO_FEASIBLE_LAYOUT, freeResult.rejected)
        val windows=if(freeResult==null)base?.windows.orEmpty() else LinkedHashMap<WindowId,ShellPlannedWindow>(base?.windows.orEmpty())
            .also {it.putAll(freeResult.windows)}
        val mutations = ArrayList<WindowMetadataMutation>(base?.metadata ?: emptyList())
        mutations += extra
        // Row insertion/removal changes display order without re-solving every surviving row. Only
        // reused rows get a new rowOrder; solved rows already wrote their own memory in the layout.
        if (source.rows.map { it.id } != target.rows.map { it.id } && base != null) {
            val sourceRows = source.rows.associateBy { it.id }
            for ((index, row) in base.topology.rows.withIndex()) {
                val sourceRow = sourceRows[row.id] ?: continue
                if (sourceRow.columns !== row.columns) continue
                for (member in row.columns.flatMap { it.members }) {
                    val memory = metadata.get(member.id, ShellMetadata.tiledLayout) ?: continue
                    if (memory.rowOrder != index) mutations += WindowMetadataMutation.Put(
                        member.id, ShellMetadata.tiledLayout, memory.copy(rowOrder = index))
                }
            }
        }
        // Entering management stores the untouched free size once; quantization never overwrites it later.
        if(target.membership !== source.membership)for (id in target.membership.keys) {
            if(id in source.membership)continue
            val fact = sourceFacts[id] ?: continue
            if (freeMemory(fact) != null) continue
            val presentation = metadata.get(id, ShellMetadata.presentation)
            mutations += WindowMetadataMutation.Put(id, ShellMetadata.freeLayout,
                ShellFreeLayoutMemory(fact.sizing.width, fact.sizing.height, fact.pixelsPerMeter,
                    presentation?.referenceDistance, presentation?.distanceScaleBase ?: 1f))
        }
        if (freeResult != null) {
            for (id in freeVisible) {
                val fact = workingFacts[id] ?: continue
                val size = windows[id]?.size ?: continue
                if (freeMemory(fact) == null) {
                    val presentation = metadata.get(id, ShellMetadata.presentation)
                    mutations += WindowMetadataMutation.Put(id, ShellMetadata.freeLayout,
                        ShellFreeLayoutMemory(size.width, size.height, fact.pixelsPerMeter,
                            presentation?.referenceDistance, presentation?.distanceScaleBase ?: 1f))
                }
                val options = metadata.get(id, ShellMetadata.windowOptions) ?: ShellWindowOptions()
                if (options.minimized) mutations += WindowMetadataMutation.Put(id, ShellMetadata.windowOptions, options.copy(minimized = false))
            }
            for (id in freeMinimized) {
                val options = metadata.get(id, ShellMetadata.windowOptions) ?: ShellWindowOptions()
                if (!options.minimized) mutations += WindowMetadataMutation.Put(id, ShellMetadata.windowOptions, options.copy(minimized = true))
            }
        }
        val limited = LinkedHashMap<WindowId, ShellPlanRejection>(base?.limited ?: emptyMap())
        freeResult?.limited?.let(limited::putAll)
        val plan = (base?.copy(windows = windows, metadata = mutations, limited = limited)
            ?: ShellDesktopPlan(source.revision, metadata.revision, target, windows, emptySet(), mutations, anchor, prefs, limited))
        val affected = LinkedHashSet(affectedPlanWindows(transitions.applied, windows))
        affected += forced.filter { it in windows }
        val complete = plan.copy(affected = affected)
        val id = nextPreview++
        if (previewRequested) {
            preview = id to complete
            return ShellCommandResult.Preview(id, complete)
        }
        preview = null
        return transitions.submit(id, complete)
    }

    private fun stateOnly(target: ShellDesktopSnapshot): ShellCommandResult {
        preview = null
        if (target == desktop.state.value) return ShellCommandResult.Unchanged
        if (!desktop.commit(desktop.state.value.revision, target)) return rejected(ShellPlanRejection.STALE_REVISION)
        return ShellCommandResult.Accepted(nextPreview++)
    }

    /**
     * Navigation that only moves selection/context state, published without facts or a layout plan.
     * Null means the action still needs a planned viewport/presentation transaction.
     */
    private fun navigateState(action: DesktopAction, source: ShellDesktopSnapshot): ShellCommandResult? = when (action) {
        DesktopAction.OVERVIEW -> if (source.mode == ShellDesktopMode.FREEFORM) ShellCommandResult.Unchanged
            else stateOnly(source.copy(overview = !source.overview))
        DesktopAction.PREVIOUS_WINDOW, DesktopAction.NEXT_WINDOW ->
            if (source.mode == ShellDesktopMode.FOCUS) focusStep(source, action == DesktopAction.NEXT_WINDOW) else null
        DesktopAction.PREVIOUS_CONTEXT, DesktopAction.NEXT_CONTEXT -> when (source.mode) {
            ShellDesktopMode.FREEFORM -> ShellCommandResult.Unchanged
            ShellDesktopMode.TILED, ShellDesktopMode.FOCUS -> null
        }
        DesktopAction.CENTER, DesktopAction.RELOCATE -> null
    }

    /** Only the active bounded task is visited; no cold member/fact scan. */
    private fun focusStep(source: ShellDesktopSnapshot, forward: Boolean): ShellCommandResult {
        val members = source.activeMembers()
        if (members.isEmpty()) return rejected(ShellPlanRejection.EMPTY_SELECTION)
        val current = members.indexOf(source.selected)
        val index = if (current < 0) (if (forward) 0 else members.lastIndex)
            else (current + (if (forward) 1 else -1)).coerceIn(0, members.lastIndex)
        return stateOnly(source.copy(selected = members[index]))
    }
    /** Local changes do not enumerate unrelated cold records. Explicit full iteration stays lazy. */
    private class FactOverrides(
        private val base: Map<WindowId,ShellWindowFacts>,
        private val changes: Map<WindowId,ShellWindowFacts>,
    ): AbstractMap<WindowId,ShellWindowFacts>() {
        override fun get(key: WindowId)=changes[key]?:base[key]
        override fun containsKey(key: WindowId)=key in changes || key in base
        override val entries: Set<Map.Entry<WindowId,ShellWindowFacts>> = object: AbstractSet<Map.Entry<WindowId,ShellWindowFacts>>() {
            override val size get()=base.size
            override fun iterator(): Iterator<Map.Entry<WindowId,ShellWindowFacts>> {
                val source=base.entries.iterator()
                return object: Iterator<Map.Entry<WindowId,ShellWindowFacts>> {
                    override fun hasNext()=source.hasNext()
                    override fun next(): Map.Entry<WindowId,ShellWindowFacts> {
                        val entry=source.next()
                        return changes[entry.key]?.let {java.util.AbstractMap.SimpleImmutableEntry(entry.key,it)}?:entry
                    }
                }
            }
        }
    }

    /**
     * A valid focus memory restores the real content target; the coordinator still performs the
     * resize. Illegal memory is ignored so the strategy derives a fresh layout instead.
     */
    private fun restoreFocusSizes(ids: List<WindowId>,
        facts: Map<WindowId, ShellWindowFacts>): Map<WindowId, ShellWindowFacts> {
        val restored=LinkedHashMap<WindowId,ShellWindowFacts>()
        for (id in ids) {
            val fact = facts[id] ?: continue
            val memory = metadata.get(id, ShellMetadata.focusLayout)?.takeIf(::validFocusMemory) ?: continue
            if (memory.widthPx !in fact.sizing.minWidth..fact.sizing.maxWidth ||
                memory.heightPx !in fact.sizing.minHeight..fact.sizing.maxHeight) continue
            if (memory.widthPx == fact.sizing.width && memory.heightPx == fact.sizing.height) continue
            restored[id]=fact.copy(sizing=fact.sizing.copy(width=memory.widthPx,height=memory.heightPx))
        }
        return if(restored.isEmpty())facts else FactOverrides(facts,restored)
    }

    /** Stable IDs are allocated by the desktop; skip any id already present in a hand-built test/seed. */
    private fun freshWorkspaceId(source: ShellDesktopSnapshot): ShellWorkspaceId {
        var id = desktop.workspaceId()
        while (source.rows.any { it.id == id }) id = desktop.workspaceId()
        return id
    }

    /**
     * Moves one row up/down. An edge creates at most one empty workspace, and only while the
     * current row has real columns; leaving it removes the buffer so the band never accumulates
     * empty rows. Each row keeps its own horizontal focus; switching only changes activeRow.
     */
    private fun rowSwitch(source: ShellDesktopSnapshot, delta: Int): ShellDesktopSnapshot? {
        val activeIndex = source.activeRow?.let { source.topology.rowPositions[it] } ?: return null
        val targetIndex = activeIndex + delta
        val existing = source.rows.getOrNull(targetIndex)
        val rows: List<ShellDesktopRow>
        val targetRow: ShellDesktopRow
        if (existing != null) {
            rows = source.rows
            targetRow = existing
        } else {
            if (source.rows[activeIndex].columns.isEmpty()) return null
            val empty = ShellDesktopRow(freshWorkspaceId(source), emptyList())
            rows = if (delta < 0) listOf(empty) + source.rows else source.rows + empty
            targetRow = empty
        }
        val kept = rows.filter { it.id == targetRow.id || it.columns.isNotEmpty() }
        val topologyRows = if (kept.size == source.rows.size &&
            kept.indices.all { kept[it] === source.rows[it] }) source.rows else kept
        val selected = selectedForRow(source, targetRow)
        return source.withTopology(rows = topologyRows).copy(activeRow = targetRow.id, selected = selected)
    }

    /** Preserve a selection already in the target row; otherwise take the column nearest its focus. */
    private fun selectedForRow(source: ShellDesktopSnapshot, row: ShellDesktopRow): WindowId? {
        val current = source.selected
        if (current != null && source.membership[current]?.let {
                it is ShellMembership.Tiled && it.workspace == row.id
            } == true) return current
        if (row.columns.isEmpty()) return null
        val applied = transitions.applied
        val geometry = applied?.tiledGeometry?.rows?.get(row.id)
        val column = if (geometry == null) row.columns.first() else {
            row.columns.indices.minByOrNull { index ->
                val first = row.columns[index].members.firstOrNull()?.id?.let { geometry.positions[it] }
                if (first == null) Double.POSITIVE_INFINITY else abs(geometry.arcs[first] - row.focusU)
            }?.let(row.columns::get) ?: row.columns.first()
        }
        return column.members.firstOrNull { applied?.windows?.get(it.id)?.interactive == true }?.id
            ?: column.members.first().id
    }

    /** Center acts inside any visible row and rotates only that row; hidden/free falls back. */
    private fun centerTarget(source: ShellDesktopSnapshot, requested: WindowId?): WindowId? {
        val candidate = requested ?: source.selected
        val owner = candidate?.let(source.membership::get)
        val activeIndex = source.activeRow?.let { source.topology.rowPositions[it] } ?: return null
        return when {
            owner is ShellMembership.Tiled && source.topology.rowPositions[owner.workspace]
                ?.let { ShellRowLanes.visible(it, activeIndex) } == true -> candidate
            else -> source.activeMembers().firstOrNull()
        }
    }

    private fun select(source: ShellDesktopSnapshot, id: WindowId, changeContext: Boolean): ShellDesktopSnapshot {
        val owner = source.membership[id]
        return when {
            owner is ShellMembership.Tiled && changeContext -> source.copy(selected = id, activeRow = owner.workspace)
            owner is ShellMembership.Focus && changeContext -> source.copy(selected = id, activeTask = owner.task)
            else -> source.copy(selected = id)
        }
    }

    private data class Conversion(val target: ShellDesktopSnapshot?, val unmigratable: List<WindowId> = emptyList())

    private fun tiledTarget(ids: List<WindowId>, source: ShellDesktopSnapshot,
        facts: Map<WindowId, ShellWindowFacts>, selected: WindowId?, anchor: ShellPose): ShellDesktopSnapshot? {
        val rows = ArrayList<ShellDesktopRow>()
        val covered = HashSet<WindowId>()
        val byWorkspace = LinkedHashMap<Long, ArrayList<Pair<Long, MutableList<Pair<ShellTiledLayoutMemory, WindowId>>>>>()
        for (id in ids) {
            val memory = metadata.get(id, ShellMetadata.tiledLayout)?.takeIf(::validTiledMemory) ?: continue
            covered += id
            val columns = byWorkspace.getOrPut(memory.workspace) { ArrayList() }
            val column = columns.firstOrNull { it.first == memory.column }
                ?: Pair(memory.column, ArrayList<Pair<ShellTiledLayoutMemory, WindowId>>()).also { columns += it }
            column.second += memory to id
        }
        val orderedWorkspaces = byWorkspace.entries.sortedWith(compareBy(
            { entry -> entry.value.minOf { column -> column.second.minOf { it.first.rowOrder } } },
            { it.key }))
        for ((workspace, columns) in orderedWorkspaces) {
            val solved = columns.sortedBy { column -> column.second.minOf { it.first.columnOrder } }.map { (raw, entries) ->
                val ordered = entries.sortedWith(compareBy({ it.first.memberOrder }, { it.second.raw }))
                val columnFacts = ordered.map { facts.getValue(it.second) }
                val range = tiled.widthRange(columnFacts)
                val width = ordered.first().first.widthCells.takeIf { range != null && it in range } ?: 0
                ShellColumn(ShellColumnId(raw), width, ordered.map { (memory, id) ->
                    ShellSlot(id, memory.heightCells.takeIf { it in 1..ShellDesktopDefaults.MAX_HEIGHT } ?: 0, false)
                })
            }
            rows += ShellDesktopRow(ShellWorkspaceId(workspace), solved)
        }
        val fresh = ids.filter { it !in covered }
        if (fresh.isNotEmpty()) {
            when (source.mode) {
                ShellDesktopMode.FOCUS -> for (task in source.tasks) {
                    val members = task.members.filter { it.id in fresh }
                    if (members.isEmpty()) continue
                    rows += rowFrom(freshColumns(members.map { Triple(it.id, it.xM, it.yM) }))
                }
                else -> rows += rowFrom(freshColumns(entries(fresh, facts, anchor)))
            }
        }
        if (rows.isEmpty()) return null
        val active = rows.firstOrNull { row -> row.columns.any { column -> column.members.any { it.id == selected } } }?.id ?: rows.first().id
        return source.withTopology(rows, emptyList()).copy(mode = ShellDesktopMode.TILED, activeRow = active,
            activeTask = null, selected = selected?.takeIf { it in ids } ?: ids.firstOrNull(),
            arranging = false, overview = false)
    }

    private fun focusTarget(ids: List<WindowId>, source: ShellDesktopSnapshot,
        facts: Map<WindowId, ShellWindowFacts>, selected: WindowId?, anchor: ShellPose): Conversion {
        // Freeform has no task structure: entering focus is one explicit task, never a silent split.
        if (source.mode == ShellDesktopMode.FREEFORM) {
            val ordered = readingOrder(ids, facts, anchor)
            val single = focus.arrange(ShellTask(desktop.taskId(), ordered.map { ShellTaskMember(it, 0.0, 0.0) }), facts)
                ?: return Conversion(null, ordered)
            return Conversion(focusTargetOf(source, listOf(single), ids, selected))
        }
        val tasks = ArrayList<ShellTask>()
        val fallback = LinkedHashSet<WindowId>()
        val byTask = LinkedHashMap<Long, MutableList<Pair<ShellFocusLayoutMemory, WindowId>>>()
        for (id in ids) {
            val memory = metadata.get(id, ShellMetadata.focusLayout)?.takeIf(::validFocusMemory)
            if(memory==null) {fallback+=id;continue}
            byTask.getOrPut(memory.task) { ArrayList() } += memory to id
        }
        for ((raw, entries) in byTask.entries.sortedBy { it.key }) {
            val ordered = entries.sortedWith(compareBy({ it.first.order }, { it.second.raw }))
            val task = ShellTask(ShellTaskId(raw), ordered.map { (memory, id) -> ShellTaskMember(id, memory.xM, memory.yM) })
            val arranged = focus.arrange(task, facts)
            if (arranged == null) ordered.forEach { fallback += it.second } else tasks += arranged
        }
        if (fallback.isNotEmpty()) {
            // Whole tiled columns stay the unit; a wide band legitimately fills one task across columns.
            val units = if (source.mode == ShellDesktopMode.TILED) focus.unitsFromTiled(source.rows, fallback) else emptyList()
            val converted = focus.convert(units, facts, desktop::taskId)
            if (converted.unmigratable.isNotEmpty()) return Conversion(null, converted.unmigratable)
            tasks += converted.tasks
        }
        if (tasks.isEmpty()) return Conversion(null)
        return Conversion(focusTargetOf(source, tasks, ids, selected))
    }

    private fun focusTargetOf(source: ShellDesktopSnapshot, tasks: List<ShellTask>, ids: List<WindowId>,
        selected: WindowId?): ShellDesktopSnapshot {
        val active = tasks.firstOrNull { task -> task.members.any { it.id == selected } }?.id ?: tasks.first().id
        return source.withTopology(emptyList(), tasks).copy(mode = ShellDesktopMode.FOCUS, activeRow = null,
            activeTask = active, selected = selected?.takeIf { it in ids } ?: ids.firstOrNull(),
            arranging = false, overview = false)
    }

    /**
     * Removing the moved ids may drop their own row/task or target column. That destination is a
     * meaningful stable ID, so rebuild only its empty shell; it never invents membership.
     */
    private fun moveBase(source: ShellDesktopSnapshot, ids: List<WindowId>, destination: ShellDestination): ShellDesktopSnapshot {
        val base = source.without(ids.toSet())
        return when (destination) {
            is ShellDestination.Workspace -> {
                val rowId = destination.id ?: return base
                val original = source.rows.firstOrNull { it.id == rowId } ?: return base
                val existing = base.rows.firstOrNull { it.id == rowId }
                val columns = ArrayList(existing?.columns ?: emptyList())
                if (destination.column != null && columns.none { it.id == destination.column }) {
                    val originalColumn = original.columns.firstOrNull { it.id == destination.column } ?: return base
                    val originalIndex = original.columns.indexOf(originalColumn)
                    val at = original.columns.take(originalIndex).count { before -> columns.any { it.id == before.id } }
                    columns.add(at.coerceIn(0, columns.size), originalColumn.copy(members = emptyList()))
                }
                val rebuilt = ShellDesktopRow(rowId, columns)
                if (existing == null) base.withTopology(rows = base.rows + rebuilt).copy(activeRow = rowId)
                else if (columns != existing.columns) base.withTopology(rows = base.rows.map { if (it.id == rowId) rebuilt else it })
                else base
            }
            is ShellDestination.Task -> {
                val taskId = destination.id ?: return base
                val original = source.tasks.firstOrNull { it.id == taskId } ?: return base
                if (base.tasks.any { it.id == taskId }) return base
                base.withTopology(tasks = base.tasks + original.copy(members = emptyList())).copy(activeTask = taskId)
            }
        }
    }

    private fun insert(source: ShellDesktopSnapshot, ids: List<WindowId>, destination: ShellDestination,
        facts: Map<WindowId, ShellWindowFacts>, anchor: ShellPose,
        sourceSlot: Map<WindowId, ShellSlot>?, sourceColumns: Map<WindowId, ShellColumn>? = null): ShellDesktopSnapshot? {
        fun slot(id: WindowId) = sourceSlot?.get(id) ?: ShellSlot(id, 0)
        fun columnWidth(group: List<WindowId>) =
            group.mapNotNull { sourceColumns?.get(it)?.widthCells }.maxOrNull() ?: 0
        return when (destination) {
            is ShellDestination.Workspace -> {
                if (source.mode == ShellDesktopMode.FOCUS) return null
                if (destination.id == null) {
                    val columns = freshColumns(entries(ids, facts, anchor)).map { group ->
                        ShellColumn(desktop.columnId(), columnWidth(group), group.map { id -> slot(id).copy(heightLocked = false) })
                    }
                    val row = ShellDesktopRow(freshWorkspaceId(source), columns)
                    val activeIndex = source.activeRow?.let { source.topology.rowPositions[it] }
                    val at = ((activeIndex ?: (source.rows.size - 1)) + 1).coerceIn(0, source.rows.size)
                    val rows = source.rows.toMutableList().apply { add(at, row) }
                        .filter { it.id == row.id || it.columns.isNotEmpty() }
                    source.withTopology(rows, emptyList()).copy(mode = ShellDesktopMode.TILED,
                        activeRow = row.id, activeTask = null, selected = ids.first())
                } else {
                    val row = source.rows.firstOrNull { it.id == destination.id } ?: return null
                    val columns = row.columns.toMutableList()
                    if (destination.column == null) {
                        val additions = freshColumns(entries(ids, facts, anchor)).map { group ->
                            ShellColumn(desktop.columnId(), columnWidth(group), group.map { id -> slot(id).copy(heightLocked = false) })
                        }
                        columns.addAll(destination.index.coerceIn(0, columns.size), additions)
                    } else {
                        val index = columns.indexOfFirst { it.id == destination.column }
                        if (index < 0) return null
                        val column = columns[index]
                        val ordered = readingOrder(ids, facts, anchor)
                        val at = if (destination.index != Int.MAX_VALUE) destination.index.coerceIn(0, column.members.size)
                            else insertionIndex(column, ordered, facts, anchor)
                        val members = column.members.toMutableList()
                        members.addAll(at, ordered.map { id -> slot(id).copy(heightLocked = false) })
                        columns[index] = column.copy(members = members)
                    }
                    source.withTopology(source.rows.map { if (it.id == row.id) it.copy(columns = columns) else it })
                        .copy(mode = ShellDesktopMode.TILED, activeRow = row.id, selected = ids.first())
                }
            }
            is ShellDestination.Task -> {
                if (source.mode == ShellDesktopMode.TILED) return null
                val ordered = readingOrder(ids, facts, anchor)
                if (destination.id == null) {
                    val task = ShellTask(desktop.taskId(), ordered.map { ShellTaskMember(it, 0.0, 0.0) })
                    source.withTopology(emptyList(), source.tasks + task).copy(mode = ShellDesktopMode.FOCUS,
                        activeRow = null, activeTask = task.id, selected = ordered.first())
                } else {
                    val task = source.tasks.firstOrNull { it.id == destination.id } ?: return null
                    val members = task.members.toMutableList()
                    val at = if (destination.index != Int.MAX_VALUE) destination.index.coerceIn(0, members.size) else members.size
                    members.addAll(at, ordered.map { ShellTaskMember(it, 0.0, 0.0) })
                    source.withTopology(tasks = source.tasks.map {
                        if (it.id == task.id) it.copy(members = members) else it
                    }).copy(mode = ShellDesktopMode.FOCUS, activeTask = task.id, selected = ordered.first())
                }
            }
        }
    }

    private fun insertionIndex(column: ShellColumn, added: List<WindowId>, facts: Map<WindowId, ShellWindowFacts>,
        anchor: ShellPose): Int {
        val target = added.mapNotNull { local(it, facts, anchor)?.second }.average().takeIf { it.isFinite() }
            ?: return column.members.size
        val index = column.members.indexOfFirst { member ->
            val y = local(member.id, facts, anchor)?.second ?: return@indexOfFirst false
            y < target
        }
        return if (index < 0) column.members.size else index
    }

    private fun rowFrom(groups: List<List<WindowId>>): ShellDesktopRow =
        ShellDesktopRow(desktop.workspaceId(), groups.map { group ->
            ShellColumn(desktop.columnId(), 0, group.map { ShellSlot(it, 0) })
        })

    private fun entries(ids: List<WindowId>, facts: Map<WindowId, ShellWindowFacts>,
        anchor: ShellPose): List<Triple<WindowId, Double, Double>> =
        ids.map { id -> local(id, facts, anchor)?.let { Triple(id, it.first, it.second) } ?: Triple(id, 0.0, 0.0) }

    private fun local(id: WindowId, facts: Map<WindowId, ShellWindowFacts>, anchor: ShellPose): Pair<Double, Double>? {
        val fact = facts[id] ?: return null
        val local = anchor.relative(fact.pose).position
        if (!local.x.isFinite() || !local.y.isFinite()) return null
        return local.x.toDouble() to local.y.toDouble()
    }

    private fun readingOrder(ids: List<WindowId>, facts: Map<WindowId, ShellWindowFacts>, anchor: ShellPose): List<WindowId> {
        val entries = ids.map { id -> local(id, facts, anchor)?.let { Triple(id, it.first, it.second) } ?: Triple(id, 0.0, 0.0) }
        return entries.sortedWith(compareByDescending<Triple<WindowId, Double, Double>> { it.third }
            .thenBy { it.second }.thenBy { it.first.raw }).map { it.first }
    }

    /**
     * A fresh join takes one shared-width column per member, left to right. Only an explicit target
     * column stacks members, so the unified default size is never halved by an accidental stack.
     */
    private fun freshColumns(entries: List<Triple<WindowId, Double, Double>>): List<List<WindowId>> =
        entries.sortedWith(compareBy({ it.second }, { it.first.raw })).map { listOf(it.first) }

    /**
     * In-place editing is limited to the visible member of the active focus task; a background or
     * non-focus target is an explicit rejection instead of a preview the layout would not honour.
     */
    private fun focusEditTarget(source: ShellDesktopSnapshot, facts: Map<WindowId, ShellWindowFacts>,
        id: WindowId): Pair<ShellTaskMember, ShellWindowFacts>? {
        if (source.mode != ShellDesktopMode.FOCUS) return null
        val fact = facts[id] ?: return null
        if (!fact.manageable || fact.minimized) return null
        val owner = source.membership[id] as? ShellMembership.Focus ?: return null
        if (owner.task != source.activeTask) return null
        val member = source.tasks.firstOrNull { it.id == owner.task }?.members?.firstOrNull { it.id == id }
            ?: return null
        return member to fact
    }

    private fun focusEditRejection(source: ShellDesktopSnapshot, facts: Map<WindowId, ShellWindowFacts>,
        id: WindowId): ShellPlanRejection = when {
        source.mode != ShellDesktopMode.FOCUS -> ShellPlanRejection.INVALID_CONSTRAINTS
        facts[id]?.manageable != true -> ShellPlanRejection.UNKNOWN_WINDOW
        else -> ShellPlanRejection.INVALID_CONSTRAINTS
    }

    private fun slotOf(snapshot: ShellDesktopSnapshot, id: WindowId): ShellSlot? {
        val owner=snapshot.membership[id] as? ShellMembership.Tiled?:return null
        val row=snapshot.rows[snapshot.topology.rowPositions.getValue(owner.workspace)]
        return row.columns.first {it.id==owner.column}.members.first {it.id==id}
    }

    private fun validTiledMemory(memory: ShellTiledLayoutMemory): Boolean =
        memory.workspace >= 0 && memory.rowOrder >= 0 && memory.column >= 0 &&
            memory.columnOrder >= 0 && memory.memberOrder >= 0 &&
            memory.widthCells in 1..ShellDesktopDefaults.MAX_WIDTH &&
            memory.heightCells in 1..ShellDesktopDefaults.MAX_HEIGHT

    private fun validFocusMemory(memory: ShellFocusLayoutMemory): Boolean =
        memory.task >= 0 && memory.order >= 0 && memory.xM.isFinite() && memory.yM.isFinite() &&
            memory.widthPx > 0 && memory.heightPx > 0

    private fun freeMemory(fact: ShellWindowFacts): ShellFreeLayoutMemory? =
        metadata.get(fact.id, ShellMetadata.freeLayout)?.takeIf {
            it.widthPx in fact.sizing.minWidth..fact.sizing.maxWidth &&
                it.heightPx in fact.sizing.minHeight..fact.sizing.maxHeight
        }

    private fun rejected(reason: ShellPlanRejection, windows: List<WindowId> = emptyList()) =
        ShellCommandResult.Rejected(reason, windows)
}
