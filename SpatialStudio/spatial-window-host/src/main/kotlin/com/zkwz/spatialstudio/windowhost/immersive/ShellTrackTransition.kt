package com.zkwz.spatialstudio.windowhost

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A viewport switch keeps membership; boundary empty rows may enter or leave the topology. */
internal fun shellTiledRowSwitch(before: ShellDesktopPlan?, after: ShellDesktopPlan): Boolean =
    before != null && before.topology.mode == ShellDesktopMode.TILED &&
        after.topology.mode == ShellDesktopMode.TILED && before.reference == after.reference &&
        before.topology.activeRow != after.topology.activeRow &&
        before.topology.membership == after.topology.membership

/** Align the actual in-flight stack to stable target row identities, including new edge empties. */
internal fun shellTrackStartState(before: ShellDesktopPlan, after: ShellDesktopPlan,
    presented: Map<ShellWorkspaceId, ShellRowTrack>): ShellTrackState? {
    val prior = before.tiledGeometry?.tracks ?: return null
    val target = after.tiledGeometry?.tracks ?: return null
    val actual = prior + presented
    val rows = after.topology.rows
    val tracks = rows.map { actual[it.id] }.toMutableList()
    val anchor = tracks.indexOfFirst { it != null }
    if (anchor < 0) return null
    val increment = before.preferences.verticalBendDegrees * PI / 180.0
    for (index in anchor - 1 downTo 0) if (tracks[index] == null) {
        val below = tracks[index + 1]!!
        val height = target.getValue(rows[index].id).height
        tracks[index] = ShellRowTrack(below.upperY, below.upperZ, below.pitch + increment, height)
    }
    for (index in anchor + 1 until tracks.size) if (tracks[index] == null) {
        val above = tracks[index - 1]!!
        val height = target.getValue(rows[index].id).height
        val pitch = above.pitch - increment
        tracks[index] = ShellRowTrack(above.lowerY - height * cos(pitch),
            above.lowerZ - height * sin(pitch), pitch, height)
    }
    return ShellTrackState.from(tracks.map { it!! })
}
