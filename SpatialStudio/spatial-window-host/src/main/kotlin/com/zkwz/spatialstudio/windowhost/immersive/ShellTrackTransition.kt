package com.zkwz.spatialstudio.windowhost

/** A viewport switch keeps membership and the three track identities. */
internal fun shellTiledRowSwitch(before: ShellDesktopPlan?, after: ShellDesktopPlan): Boolean =
    before != null && before.topology.mode == ShellDesktopMode.TILED &&
        after.topology.mode == ShellDesktopMode.TILED && before.reference == after.reference &&
        before.topology.activeRow != after.topology.activeRow &&
        before.topology.membership == after.topology.membership

/** Retarget from the currently presented profiles when a second switch interrupts the first. */
internal fun shellTrackStartState(before: ShellDesktopPlan, after: ShellDesktopPlan,
    presented: Map<ShellWorkspaceId, ShellRowTrack>): ShellTrackState? {
    val prior = before.tiledGeometry?.tracks ?: return null
    val actual = prior + presented
    return ShellTrackState.from(after.topology.rows.map { actual[it.id] ?: return null })
}
