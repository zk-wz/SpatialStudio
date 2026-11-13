package com.zkwz.spatialstudio.windowhost

/**
 * Vertical visibility policy for the unbounded tiled desktop. Rows stay in topology order from
 * top to bottom; only the active row and its nearest neighbours are projected. The policy is pure
 * so the layout, presentation and tests share one definition without a second visibility state.
 * Neighbouring rows stay at full opacity; their half-window shadow is an edge fade, not row alpha.
 */
internal data class ShellRowLane(
    val index: Int,
    val faded: Boolean,
)

/** One row-only focus change; null when the transaction is not a pure single-row rotation. */
internal data class ShellRowFocusChange(val row: ShellWorkspaceId, val from: Double, val to: Double)

internal fun shellRowFocusChange(previous: ShellDesktopPlan?, next: ShellDesktopPlan): ShellRowFocusChange? {
    if (previous == null) return null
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
            0 -> ShellRowLane(index, faded = false)
            1 -> ShellRowLane(index, faded = false)
            2 -> ShellRowLane(index, faded = true)
            -1 -> ShellRowLane(index, faded = true)
            else -> null
        }
    }

    fun visible(index: Int, activeIndex: Int): Boolean = lane(index, activeIndex) != null

    /** Valid lanes from two rows above the active row through one row below it. */
    fun visibleRows(rowCount: Int, activeIndex: Int): List<ShellRowLane> {
        if (rowCount <= 0 || activeIndex !in 0 until rowCount) return emptyList()
        val first = maxOf(0, activeIndex - 2)
        val last = minOf(rowCount - 1, activeIndex + 1)
        return (first..last).mapNotNull { lane(it, activeIndex) }
    }
}
