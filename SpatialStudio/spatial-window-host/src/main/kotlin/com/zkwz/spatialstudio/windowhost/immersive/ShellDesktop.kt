package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ShellDesktopMode { FREEFORM, TILED, FOCUS }
@JvmInline internal value class ShellWorkspaceId(val raw: Long)
@JvmInline internal value class ShellColumnId(val raw: Long)
@JvmInline internal value class ShellTaskId(val raw: Long)
@JvmInline internal value class ShellRegionId(val raw: Long)
/** [heightLocked] marks an explicit separator edit; layout keeps that integer unless it is illegal. */
internal data class ShellSlot(val id: WindowId, val heightCells: Int, val heightLocked: Boolean = false)
internal data class ShellColumn(val id: ShellColumnId, val widthCells: Int, val members: List<ShellSlot>,
    val widthLocked: Boolean = false)
internal data class ShellDesktopRow(val id: ShellWorkspaceId, val columns: List<ShellColumn>, val focusU: Double = 0.0)
internal data class ShellTaskMember(val id: WindowId, val xM: Double, val yM: Double)
internal data class ShellTask(val id: ShellTaskId, val members: List<ShellTaskMember>)
internal sealed interface ShellMembership {
    data class Tiled(val workspace: ShellWorkspaceId, val column: ShellColumnId) : ShellMembership
    data class Focus(val task: ShellTaskId) : ShellMembership
}
/**
 * Immutable desktop structure. The membership index is built once per published structure and is
 * shared by reference with every state-only snapshot, so selecting or arranging never rescans it.
 */
internal class ShellDesktopTopology private constructor(
    val rows: List<ShellDesktopRow>,
    val tasks: List<ShellTask>,
    inheritedMembership: Map<WindowId,ShellMembership>?,
    inheritedRowPositions: Map<ShellWorkspaceId,Int>?,
    inheritedTaskPositions: Map<ShellTaskId,Int>?,
) {
    constructor(rows: List<ShellDesktopRow> = emptyList(),tasks: List<ShellTask> = emptyList()):this(rows,tasks,null,null,null)
    /** Stable ID -> display position, built with the structure and shared by viewport-only copies. */
    val rowPositions: Map<ShellWorkspaceId, Int> = inheritedRowPositions ?: buildMap {
        rows.forEachIndexed { index, row -> put(row.id, index) }
    }
    val taskPositions: Map<ShellTaskId, Int> = inheritedTaskPositions ?: buildMap {
        tasks.forEachIndexed { index, task -> put(task.id, index) }
    }
    val membership: Map<WindowId, ShellMembership> = inheritedMembership?:buildMap {
        for (row in rows) for (column in row.columns) for (slot in column.members) {
            check(put(slot.id, ShellMembership.Tiled(row.id, column.id)) == null) { "duplicate desktop member" }
        }
        for (task in tasks) for (member in task.members) {
            check(put(member.id, ShellMembership.Focus(task.id)) == null) { "duplicate desktop member" }
        }
    }
    fun withViewports(rows: List<ShellDesktopRow>): ShellDesktopTopology {
        require(rows.size==this.rows.size && rows.indices.all {
            rows[it].id==this.rows[it].id && rows[it].columns===this.rows[it].columns
        })
        return ShellDesktopTopology(rows,tasks,membership,rowPositions,taskPositions)
    }
    /**
     * Real close: the caller already kept every untouched row/task by reference. Only the removed
     * business ids leave the index, so surviving membership entries stay the same objects.
     */
    internal fun without(ids: Set<WindowId>, rows: List<ShellDesktopRow>, tasks: List<ShellTask>): ShellDesktopTopology {
        val keptMembership = if (ids.none { it in membership }) membership
            else LinkedHashMap(membership).apply { ids.forEach { remove(it) } }
        return ShellDesktopTopology(rows,tasks,keptMembership,null,null)
    }
    override fun equals(other: Any?)=this===other || other is ShellDesktopTopology && rows==other.rows && tasks==other.tasks
    override fun hashCode()=31*rows.hashCode()+tasks.hashCode()
}

internal data class ShellDesktopSnapshot(
    val revision: Long = 0,
    val mode: ShellDesktopMode = ShellDesktopMode.FREEFORM,
    val topology: ShellDesktopTopology = ShellDesktopTopology(),
    val activeRow: ShellWorkspaceId? = null,
    val activeTask: ShellTaskId? = null,
    val selected: WindowId? = null,
    val arranging: Boolean = false,
    val overview: Boolean = false,
) {
    val rows get() = topology.rows
    val tasks get() = topology.tasks
    val membership get() = topology.membership

    /** Structural change builds the index once; passing the current lists back keeps this snapshot. */
    fun withTopology(rows: List<ShellDesktopRow> = this.rows,
        tasks: List<ShellTask> = this.tasks): ShellDesktopSnapshot =
        if (rows === topology.rows && tasks === topology.tasks) this else copy(topology = ShellDesktopTopology(rows, tasks))
    fun withViewports(rows: List<ShellDesktopRow>)=copy(topology=topology.withViewports(rows))

    fun orderedMembers(): List<WindowId> = when (mode) {
        ShellDesktopMode.FREEFORM -> emptyList()
        ShellDesktopMode.TILED -> rows.flatMap { row -> row.columns.flatMap { it.members.map(ShellSlot::id) } }
        ShellDesktopMode.FOCUS -> tasks.flatMap { task -> task.members.map(ShellTaskMember::id) }
    }
    fun activeMembers(): List<WindowId> = when (mode) {
        ShellDesktopMode.FREEFORM -> emptyList()
        ShellDesktopMode.TILED -> activeRow?.let { topology.rowPositions[it] }?.let { rows[it].columns }
            ?.flatMap { column -> column.members.map(ShellSlot::id) }.orEmpty()
        ShellDesktopMode.FOCUS -> activeTask?.let { topology.taskPositions[it] }?.let { tasks[it].members }
            ?.map(ShellTaskMember::id).orEmpty()
    }
    fun without(ids: Set<WindowId>): ShellDesktopSnapshot {
        // One membership pass over the closed ids names the only rows/columns/tasks that can change.
        val issued = if (ids.isEmpty()) emptySet<WindowId>() else ids.filterTo(HashSet()) { it in membership }
        val workspaces = HashSet<ShellWorkspaceId>()
        val columns = HashSet<ShellColumnId>()
        val closedTasks = HashSet<ShellTaskId>()
        for (id in issued) when (val owner = membership.getValue(id)) {
            is ShellMembership.Tiled -> { workspaces += owner.workspace; columns += owner.column }
            is ShellMembership.Focus -> closedTasks += owner.task
        }
        val keptRows = if (workspaces.isEmpty()) rows else rows.mapNotNull { row ->
            if (row.id !in workspaces) return@mapNotNull row
            val kept = row.columns.mapNotNull { column ->
                if (column.id !in columns) column else
                    column.copy(members = column.members.filterNot { it.id in ids }).takeIf { it.members.isNotEmpty() }
            }
            row.copy(columns = kept).takeIf { kept.isNotEmpty() }
        }
        val keptTasks = if (closedTasks.isEmpty()) tasks else tasks.mapNotNull { task ->
            if (task.id !in closedTasks) task else
                task.copy(members = task.members.filterNot { it.id in ids }).takeIf { it.members.isNotEmpty() }
        }
        val keptTopology = if (keptRows === rows && keptTasks === tasks) topology
            else topology.without(ids, keptRows, keptTasks)
        val empty = keptRows.isEmpty() && keptTasks.isEmpty()
        return copy(mode = if (empty) ShellDesktopMode.FREEFORM else mode,
            topology = keptTopology,
            activeRow = activeRow?.takeIf { it in keptTopology.rowPositions } ?: keptRows.firstOrNull()?.id,
            activeTask = activeTask?.takeIf { it in keptTopology.taskPositions } ?: keptTasks.firstOrNull()?.id,
            selected = selected?.takeUnless { it in ids }, arranging = !empty && arranging, overview = !empty && overview)
    }
}

/** Host-owned topology. No Entity, content session, focus policy, GPU resource or frame state. */
internal class ShellDesktop(private val isLive: (WindowId) -> Boolean) {
    private val mutable = MutableStateFlow(ShellDesktopSnapshot())
    val state: StateFlow<ShellDesktopSnapshot> = mutable.asStateFlow()
    private var nextId = 1L
    fun workspaceId() = ShellWorkspaceId(nextId++)
    fun columnId() = ShellColumnId(nextId++)
    fun taskId() = ShellTaskId(nextId++)

    /** Pure prevalidation used before the joint Main-thread commit. */
    fun canCommit(expectedRevision: Long, target: ShellDesktopSnapshot): Boolean {
        val current = mutable.value
        if (current.revision != expectedRevision) return false
        // A state-only edit shares the immutable topology that already passed full validation:
        // verify the shape and the newly selected live window, never rescan every managed member.
        if (target.membership === current.membership && target.mode == current.mode) {
            val selected = target.selected
            if (selected != null && !isLive(selected)) return false
            return stateShapeValid(target)
        }
        if (target.membership.keys.any { !isLive(it) }) return false
        if (!stateShapeValid(target)) return false
        if (target.rows.map { it.id }.distinct().size != target.rows.size) return false
        if (target.tasks.map { it.id }.distinct().size != target.tasks.size) return false
        val emptyRows = target.rows.count { it.columns.isEmpty() }
        if (emptyRows > 1 || emptyRows == 1 && target.rows.first { it.columns.isEmpty() }.id != target.activeRow)
            return false
        for (row in target.rows) {
            if (row.columns.isEmpty()) {
                if (row.id != target.activeRow) return false
                continue
            }
            if (row.columns.map { it.id }.distinct().size != row.columns.size) return false
            for (column in row.columns) {
                if (column.widthCells <= 0 || column.members.isEmpty()) return false
                if (column.members.any { it.heightCells <= 0 }) return false
            }
        }
        for (task in target.tasks) {
            if (task.members.isEmpty()) return false
            if (task.members.any { !it.xM.isFinite() || !it.yM.isFinite() }) return false
        }
        return true
    }

    /** Mode/context shape only; per-member structure is validated when the topology itself changes. */
    private fun stateShapeValid(target: ShellDesktopSnapshot): Boolean = when (target.mode) {
        ShellDesktopMode.FREEFORM -> target.rows.isEmpty() && target.tasks.isEmpty()
        ShellDesktopMode.TILED -> target.rows.isNotEmpty() && target.tasks.isEmpty() &&
            target.activeRow?.let { it in target.topology.rowPositions } == true &&
            target.rows.count { it.columns.isEmpty() } <= 1 &&
            target.rows.none { it.columns.isEmpty() && it.id != target.activeRow }
        ShellDesktopMode.FOCUS -> target.tasks.isNotEmpty() && target.rows.isEmpty() &&
            target.activeTask?.let { it in target.topology.taskPositions } == true
    }

    fun commit(expectedRevision: Long, target: ShellDesktopSnapshot): Boolean {
        if (!canCommit(expectedRevision, target)) return false
        val current = mutable.value
        // One normalized comparison: revision is the only field the caller cannot know.
        val normalized = target.copy(revision = current.revision)
        if (normalized == current) return true
        mutable.value = normalized.copy(revision = current.revision + 1)
        return true
    }

    fun remove(id: WindowId) {
        val current = mutable.value
        if (id !in current.membership && id != current.selected) return
        commit(current.revision, current.without(setOf(id)))
    }
}

internal enum class ShellPlanRejection {
    EMPTY_SELECTION, UNKNOWN_WINDOW, BUSY, MODAL_ACTIVE, INVALID_CONSTRAINTS, NO_FEASIBLE_LAYOUT,
    STALE_REVISION, CONTENT_NOT_READY, PRESENTATION_UNAVAILABLE,
}
internal sealed interface ShellDestination {
    data class Workspace(val id: ShellWorkspaceId?, val column: ShellColumnId? = null, val index: Int = Int.MAX_VALUE) : ShellDestination
    data class Task(val id: ShellTaskId?, val index: Int = Int.MAX_VALUE) : ShellDestination
}
internal sealed interface ShellDesktopCommand {
    data class SwitchMode(val mode: ShellDesktopMode, val selection: List<WindowId> = emptyList()) : ShellDesktopCommand
    data class Join(val ids: List<WindowId>, val destination: ShellDestination) : ShellDesktopCommand
    data class Remove(val ids: List<WindowId>) : ShellDesktopCommand
    data class CreateTask(val ids: List<WindowId>) : ShellDesktopCommand
    data class MergeTask(val ids: List<WindowId>, val task: ShellTaskId) : ShellDesktopCommand
    data class DissolveTask(val id: ShellTaskId) : ShellDesktopCommand
    data class Move(val ids: List<WindowId>, val destination: ShellDestination) : ShellDesktopCommand
    /** Horizontal TILED exchange of two single-member columns; no vertical insertion is implied. */
    data class SwapTiledMember(val id: WindowId, val column: ShellColumnId) : ShellDesktopCommand
    /**
     * Vertical combination into an existing column. Unlike [Move] this re-shares the column heights
     * instead of preserving the dragged span, because a full-height pair has to shrink to fit.
     */
    data class StackTiledMember(val id: WindowId, val column: ShellColumnId, val index: Int) : ShellDesktopCommand
    /**
     * Vertical reorder inside one column. [index] is the seam in the member list after the dragged
     * slot is removed, so every slot keeps its own height and lock.
     */
    data class ReorderTiledMember(val id: WindowId, val index: Int) : ShellDesktopCommand
    /**
     * Pulls one member out of a stacked column into its own column before [before] (null is the row
     * end) and re-shares both columns' heights so the row fills again.
     */
    data class SplitTiledMember(val id: WindowId, val before: ShellColumnId?) : ShellDesktopCommand
    data class ReorderColumn(val workspace: ShellWorkspaceId, val column: ShellColumnId, val index: Int) : ShellDesktopCommand
    data class ResizeColumn(val workspace: ShellWorkspaceId, val column: ShellColumnId, val cells: Int) : ShellDesktopCommand
    data class ResizeMember(val id: WindowId, val heightCells: Int) : ShellDesktopCommand
    /**
     * One joint width/height edit for a tiled member. Width belongs to its whole column and height to
     * its own slot, so both axes commit in a single transaction instead of two racing previews.
     */
    data class ResizeMemberSpan(val id: WindowId, val widthCells: Int? = null, val heightCells: Int? = null) : ShellDesktopCommand
    /** Active focus member body centre inside the fixed reference; other members give way. */
    data class MoveFocusMember(val id: WindowId, val xM: Double, val yM: Double) : ShellDesktopCommand
    /** Continuous real content pixels; native min/max and a fixed axis still decide the target. */
    data class ResizeFocusMember(val id: WindowId, val widthPx: Int, val heightPx: Int) : ShellDesktopCommand
    /** [keepActiveRow] selects a visible member without changing the vertical workspace. */
    data class Select(val id: WindowId, val keepActiveRow: Boolean = false) : ShellDesktopCommand
    data class Navigate(val action: DesktopAction) : ShellDesktopCommand
    /** Explicit camera move; the target window is a field, never a NaN snapshot sentinel. */
    data class Center(val id: WindowId? = null) : ShellDesktopCommand
    /** Re-layout at new distance/curvature; always a preview so Apply/Cancel stays with the user. */
    data class Configure(val reference: ShellPose? = null) : ShellDesktopCommand
    data class Relocate(val reference: ShellPose) : ShellDesktopCommand
    data class Arrange(val enabled: Boolean, val selected: WindowId? = null) : ShellDesktopCommand
    data class Overview(val enabled: Boolean) : ShellDesktopCommand
    data class Minimize(val id: WindowId) : ShellDesktopCommand
    data class Restore(val id: WindowId) : ShellDesktopCommand
    data class Apply(val previewId: Long) : ShellDesktopCommand
    data object Cancel : ShellDesktopCommand
}
internal sealed interface ShellCommandResult {
    data class Preview(val id: Long, val plan: ShellDesktopPlan) : ShellCommandResult
    /** [plan] is null for state-only commands that published no presentation change. */
    data class Accepted(val id: Long, val plan: ShellDesktopPlan? = null) : ShellCommandResult
    data class Rejected(val reason: ShellPlanRejection, val windows: List<WindowId> = emptyList()) : ShellCommandResult
    data object Unchanged : ShellCommandResult
}
