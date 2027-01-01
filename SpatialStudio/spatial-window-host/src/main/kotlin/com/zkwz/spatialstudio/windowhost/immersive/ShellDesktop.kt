package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ShellDesktopMode(val usesLocalWindowLayers: Boolean = false) {
    FREEFORM, TILED(usesLocalWindowLayers = true), FOCUS, CANOPY(usesLocalWindowLayers = true);

    val isPublicMode get() = this != FOCUS
    companion object {
        fun restorePublicMode(value: String?): ShellDesktopMode =
            entries.firstOrNull { it.isPublicMode && it.name == value } ?: FREEFORM
    }
}
@JvmInline internal value class ShellWorkspaceId(val raw: Long) {
    companion object {
        val tracks = (1L..3L).map(::ShellWorkspaceId)
        val defaultTrack = tracks[1]
    }
}
@JvmInline internal value class ShellColumnId(val raw: Long)
@JvmInline internal value class ShellTaskId(val raw: Long)
@JvmInline internal value class ShellRegionId(val raw: Long)
/** Each member owns its spans. Locks preserve explicit edits within that window's constraints. */
internal data class ShellSlot(val id: WindowId, val heightCells: Int, val heightLocked: Boolean = false,
    val widthCells: Int = 0, val widthLocked: Boolean = false)
internal data class ShellColumn(val id: ShellColumnId, val slot: ShellSlot)
internal data class ShellDesktopRow(val id: ShellWorkspaceId, val columns: List<ShellColumn>, val focusU: Double = 0.0) {
    companion object {
        val emptyTracks = ShellWorkspaceId.tracks.map { ShellDesktopRow(it, emptyList()) }
    }
}
/** Inactive viewports only. The old arc samples are immutable and carry no window or scene state. */
internal data class ShellTiledReading(val active: ShellWorkspaceId, val tracks: Map<ShellWorkspaceId, Track>) {
    data class Track(val focusU: Double, val columns: List<ShellColumnId?>, val arcs: List<Double>)
}
internal data class ShellTaskMember(val id: WindowId, val xM: Double, val yM: Double)
internal data class ShellTask(val id: ShellTaskId, val members: List<ShellTaskMember>)
/** Three stable, ordered canopy workspaces; empty pages are implicit, never deleted. */
internal enum class ShellCanopyWorkspace { FIRST, SECOND, THIRD;
    fun adjacent(delta: Int): ShellCanopyWorkspace? = entries.getOrNull(ordinal + delta)
}
internal data class ShellCanopyMember(val id: WindowId, val x: Double, val y: Double, val width: Double, val height: Double,
    val workspace: ShellCanopyWorkspace = ShellCanopyWorkspace.FIRST,
    /** Exact pixel target, independent of the grid envelope. New placements start at the live size. */
    val contentSize: ShellContentSize? = null)
internal sealed interface ShellMembership {
    data class Canopy(val workspace: ShellCanopyWorkspace) : ShellMembership
    data class Tiled(val workspace: ShellWorkspaceId, val column: ShellColumnId) : ShellMembership
    data class Focus(val task: ShellTaskId) : ShellMembership
}
/**
 * Immutable desktop structure. The membership index is built once per published structure and is
 * shared by reference with every state-only snapshot, so selection changes never rescan it.
 */
internal class ShellDesktopTopology private constructor(
    val rows: List<ShellDesktopRow>,
    val tasks: List<ShellTask>,
    val canopy: List<ShellCanopyMember>,
    inheritedMembership: Map<WindowId,ShellMembership>?,
    inheritedRowPositions: Map<ShellWorkspaceId,Int>?,
    inheritedTaskPositions: Map<ShellTaskId,Int>?,
) {
    constructor(rows: List<ShellDesktopRow> = emptyList(), tasks: List<ShellTask> = emptyList(),
        canopy: List<ShellCanopyMember> = emptyList()):this(rows,tasks,canopy,null,null,null)
    /** Stable ID -> display position, built with the structure and shared by viewport-only copies. */
    val rowPositions: Map<ShellWorkspaceId, Int> = inheritedRowPositions ?: buildMap {
        rows.forEachIndexed { index, row -> put(row.id, index) }
    }
    val taskPositions: Map<ShellTaskId, Int> = inheritedTaskPositions ?: buildMap {
        tasks.forEachIndexed { index, task -> put(task.id, index) }
    }
    val membership: Map<WindowId, ShellMembership> = inheritedMembership?:buildMap {
        for (row in rows) for (column in row.columns) {
            check(put(column.slot.id, ShellMembership.Tiled(row.id, column.id)) == null) { "duplicate desktop member" }
        }
        for (member in canopy) {
            check(put(member.id, ShellMembership.Canopy(member.workspace)) == null) { "duplicate desktop member" }
        }
        for (task in tasks) for (member in task.members) {
            check(put(member.id, ShellMembership.Focus(task.id)) == null) { "duplicate desktop member" }
        }
    }
    val canopyByWorkspace = canopy.groupBy { it.workspace }
    fun withViewports(rows: List<ShellDesktopRow>): ShellDesktopTopology {
        require(rows.size==this.rows.size && rows.indices.all {
            rows[it].id==this.rows[it].id && rows[it].columns===this.rows[it].columns
        })
        return ShellDesktopTopology(rows,tasks,canopy,membership,rowPositions,taskPositions)
    }
    /**
     * Real close: the caller already kept every untouched row/task by reference. Only the removed
     * business ids leave the index, so surviving membership entries stay the same objects.
     */
    internal fun without(ids: Set<WindowId>, rows: List<ShellDesktopRow>, tasks: List<ShellTask>): ShellDesktopTopology {
        val keptMembership = if (ids.none { it in membership }) membership
            else LinkedHashMap(membership).apply { ids.forEach { remove(it) } }
        return ShellDesktopTopology(rows,tasks,canopy.filterNot {it.id in ids},keptMembership,null,null)
    }
    override fun equals(other: Any?)=this===other || other is ShellDesktopTopology && rows==other.rows && tasks==other.tasks && canopy==other.canopy
    override fun hashCode()=31*(31*rows.hashCode()+tasks.hashCode())+canopy.hashCode()
}

internal data class ShellDesktopSnapshot(
    val revision: Long = 0,
    val mode: ShellDesktopMode = ShellDesktopMode.FREEFORM,
    val topology: ShellDesktopTopology = ShellDesktopTopology(),
    val activeRow: ShellWorkspaceId? = null,
    val activeTask: ShellTaskId? = null,
    val selected: WindowId? = null,
    val activeCanopy: ShellCanopyWorkspace = ShellCanopyWorkspace.FIRST,
    val tiledReading: ShellTiledReading? = null,
) {
    val rows get() = topology.rows
    val tasks get() = topology.tasks
    val canopy get() = topology.canopy
    val activeCanopyMembers get() = topology.canopyByWorkspace[activeCanopy].orEmpty()
    val membership get() = topology.membership

    val activeTrack get() = adjacentTrack(0)

    fun adjacentTrack(delta: Int): ShellDesktopRow? =
        topology.rowPositions[activeRow]?.let { rows.getOrNull(it + delta) }

    /** Structural change builds the index once; passing the current lists back keeps this snapshot. */
    fun withTopology(rows: List<ShellDesktopRow> = this.rows,
        tasks: List<ShellTask> = this.tasks, canopy: List<ShellCanopyMember> = this.canopy): ShellDesktopSnapshot =
        if (rows === topology.rows && tasks === topology.tasks && canopy === topology.canopy) this
        else copy(topology = ShellDesktopTopology(rows, tasks, canopy))
    fun withViewports(rows: List<ShellDesktopRow>)=copy(topology=topology.withViewports(rows))

    fun orderedMembers(): List<WindowId> = when (mode) {
        ShellDesktopMode.FREEFORM -> emptyList()
        ShellDesktopMode.CANOPY -> canopy.map {it.id}
        ShellDesktopMode.TILED -> rows.flatMap { row -> row.columns.map { it.slot.id } }
        ShellDesktopMode.FOCUS -> tasks.flatMap { task -> task.members.map(ShellTaskMember::id) }
    }
    fun activeMembers(): List<WindowId> = when (mode) {
        ShellDesktopMode.FREEFORM -> emptyList()
        ShellDesktopMode.CANOPY -> activeCanopyMembers.map {it.id}
        ShellDesktopMode.TILED -> activeRow?.let { topology.rowPositions[it] }?.let { rows[it].columns }
            ?.map { it.slot.id }.orEmpty()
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
            is ShellMembership.Canopy -> Unit
            is ShellMembership.Tiled -> { workspaces += owner.workspace; columns += owner.column }
            is ShellMembership.Focus -> closedTasks += owner.task
        }
        val keptRows = if (workspaces.isEmpty()) rows else rows.map { row ->
            if (row.id !in workspaces) return@map row
            val kept = row.columns.filterNot { it.id in columns && it.slot.id in ids }
            row.copy(columns = kept, focusU = if (kept.isEmpty()) 0.0 else row.focusU)
        }
        val keptTasks = if (closedTasks.isEmpty()) tasks else tasks.mapNotNull { task ->
            if (task.id !in closedTasks) task else
                task.copy(members = task.members.filterNot { it.id in ids }).takeIf { it.members.isNotEmpty() }
        }
        val keptTopology = if (keptRows === rows && keptTasks === tasks && issued.none {membership[it] is ShellMembership.Canopy}) topology
            else topology.without(ids, keptRows, keptTasks)
        return copy(topology = keptTopology,
            activeTask = activeTask?.takeIf { it in keptTopology.taskPositions } ?: keptTasks.firstOrNull()?.id,
            selected = selected?.takeUnless { it in ids })
    }
}

/** Host-owned topology. No Entity, content session, focus policy, GPU resource or frame state. */
internal class ShellDesktop(
    initialMode: ShellDesktopMode = ShellDesktopMode.FREEFORM,
    private val onModeCommitted: (ShellDesktopMode) -> Unit = {},
    private val isLive: (WindowId) -> Boolean,
) {
    private var nextId = 1L
    private val mutable = MutableStateFlow(
        if (initialMode == ShellDesktopMode.TILED) {
            ShellDesktopSnapshot(mode = initialMode, activeRow = ShellWorkspaceId.defaultTrack)
                .withTopology(rows = ShellDesktopRow.emptyTracks)
        } else ShellDesktopSnapshot(mode = initialMode)
    )
    val state: StateFlow<ShellDesktopSnapshot> = mutable.asStateFlow()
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
        for (row in target.rows) {
            if (row.columns.map { it.id }.distinct().size != row.columns.size) return false
            for (column in row.columns) {
                if (column.slot.widthCells <= 0 || column.slot.heightCells <= 0) return false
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
        ShellDesktopMode.CANOPY -> target.rows.isEmpty() && target.tasks.isEmpty() &&
            target.activeRow == null && target.activeTask == null
        ShellDesktopMode.TILED -> target.rows.map { it.id } == ShellWorkspaceId.tracks && target.tasks.isEmpty() &&
            target.activeRow in target.topology.rowPositions
        ShellDesktopMode.FOCUS -> target.rows.isEmpty() &&
            (if (target.tasks.isEmpty()) target.activeTask == null
            else target.activeTask?.let { it in target.topology.taskPositions } == true)
    }

    fun commit(expectedRevision: Long, target: ShellDesktopSnapshot): Boolean {
        if (!canCommit(expectedRevision, target)) return false
        val current = mutable.value
        // One normalized comparison: revision is the only field the caller cannot know.
        val normalized = target.copy(revision = current.revision)
        if (normalized == current) return true
        mutable.value = normalized.copy(revision = current.revision + 1)
        if (normalized.mode != current.mode) onModeCommitted(normalized.mode)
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
    STALE_REVISION, CONTENT_NOT_READY, PRESENTATION_UNAVAILABLE, SNAP_GROUP,
}
internal sealed interface ShellDestination {
    data class Canopy(val center: Pair<Int, Int>? = null, val drag: ShellCanopyDragSample? = null,
        val workspace: ShellCanopyWorkspace? = null) : ShellDestination
    data class Workspace(val id: ShellWorkspaceId?, val index: Int = Int.MAX_VALUE,
        val centerOnDrop: Boolean = false, val replacementCenter: WindowId? = null) : ShellDestination
    data class Task(val id: ShellTaskId?, val index: Int = Int.MAX_VALUE) : ShellDestination
}

internal fun DesktopAction.rotatesTrack(mode: ShellDesktopMode) =
    mode == ShellDesktopMode.TILED && (this == DesktopAction.PREVIOUS_WINDOW || this == DesktopAction.NEXT_WINDOW)

internal sealed interface ShellDesktopCommand {
    data class EditCanopyMember(val id: WindowId, val x: Double, val y: Double,
        val size: ShellContentSize? = null, val drag: ShellCanopyDragSample? = null) : ShellDesktopCommand
    data class SwitchMode(val mode: ShellDesktopMode, val selection: List<WindowId> = emptyList()) : ShellDesktopCommand
    data class Join(val ids: List<WindowId>, val destination: ShellDestination,
        val keepViewport: Boolean = false) : ShellDesktopCommand
    data class Remove(val ids: List<WindowId>, val retainPlacement: Boolean = false) : ShellDesktopCommand
    data class CreateTask(val ids: List<WindowId>) : ShellDesktopCommand
    data class MergeTask(val ids: List<WindowId>, val task: ShellTaskId) : ShellDesktopCommand
    data class Move(val ids: List<WindowId>, val destination: ShellDestination, val keepViewport: Boolean = false,
        val fromOverview: Boolean = false) : ShellDesktopCommand {
        val overviewMove get() = fromOverview || (destination as? ShellDestination.Canopy)?.workspace != null
    }
    /** Horizontal TILED exchange of two columns. */
    /** A drag candidate that moves the reading centre at most one column towards this member. */
    /** Joint width and height edit for one tiled window. */
    data class ResizeMemberSpan(val id: WindowId, val widthCells: Int? = null, val heightCells: Int? = null) : ShellDesktopCommand
    /** Active focus member body centre inside the fixed reference; other members give way. */
    data class MoveFocusMember(val id: WindowId, val xM: Double, val yM: Double) : ShellDesktopCommand
    /** Selects a tiled member without rotating its row or changing the active workspace. */
    data class Select(val id: WindowId) : ShellDesktopCommand
    data class Navigate(val action: DesktopAction) : ShellDesktopCommand
    /** Re-layout at new distance/curvature; always a preview so Apply/Cancel stays with the user. */
    data class Configure(val reference: ShellPose? = null, val preferences: DesktopPreferences? = null) : ShellDesktopCommand
    data class Minimize(val id: WindowId) : ShellDesktopCommand
    data class Restore(val id: WindowId, val recall: Boolean = true) : ShellDesktopCommand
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
