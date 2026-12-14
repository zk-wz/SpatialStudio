package com.zkwz.spatialstudio.windowhost

/**
 * Vertical visibility policy for the unbounded tiled desktop. Rows stay in topology order from
 * top to bottom; only relative rows 0 and +1 (above) have application bodies. The policy is pure
 * so the layout, presentation and tests share one definition without a second visibility state.
 * Relative rows -1 and +2 have independent, input-free boundary hints, never faded bodies.
 */
internal data class ShellRowLane(
    val index: Int,
)

/** A fresh row-only focus change; an already presented drag keeps its per-window motion. */
internal data class ShellRowFocusChange(val row: ShellWorkspaceId, val from: Double, val to: Double)

internal fun shellRowFocusChange(previous: ShellDesktopPlan?, next: ShellDesktopPlan,
    continuingPreview: Boolean = false): ShellRowFocusChange? {
    // A drag has already presented this focus change as per-window motion. Applying its plan
    // keeps those trajectories; only a fresh navigation starts the rigid row scalar.
    if (previous == null || continuingPreview) return null
    if (previous.topology.mode != ShellDesktopMode.TILED || next.topology.mode != ShellDesktopMode.TILED) return null
    if (previous.topology.activeRow != next.topology.activeRow) return null
    if (previous.topology.membership !== next.topology.membership) return null
    if (previous.preferences != next.preferences || previous.reference != next.reference) return null
    if (previous.topology.rows.size != next.topology.rows.size) return null
    var changed: ShellRowFocusChange? = null
    for (index in previous.topology.rows.indices) {
        val before = previous.topology.rows[index]
        val after = next.topology.rows[index]
        if (before.id != after.id || before.columns !== after.columns) return null
        if (before.focusU == after.focusU) continue
        if (changed != null) return null
        changed = ShellRowFocusChange(before.id, before.focusU, after.focusU)
    }
    return changed
}

internal object ShellRowLanes {
    fun lane(index: Int, activeIndex: Int): ShellRowLane? {
        if (index < 0 || activeIndex < 0) return null
        return when (activeIndex - index) {
            0, 1 -> ShellRowLane(index)
            else -> null
        }
    }

    fun visible(index: Int, activeIndex: Int): Boolean = lane(index, activeIndex) != null

    /** Active row and its immediate upper row; all other business windows stay hidden. */
    fun visibleRows(rowCount: Int, activeIndex: Int): List<ShellRowLane> {
        if (rowCount <= 0 || activeIndex !in 0 until rowCount) return emptyList()
        val first = maxOf(0, activeIndex - 1)
        val last = activeIndex
        return (first..last).mapNotNull { lane(it, activeIndex) }
    }
}
