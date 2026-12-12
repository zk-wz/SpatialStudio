package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellTrackTransitionTest {
    private val member = WindowId("track-switch-member")
    private val occupied = desktopRow(1, desktopColumn(1, desktopSlot(member)))
    private val empty = desktopRow(2)
    private fun plan(rows: List<ShellDesktopRow>, active: ShellWorkspaceId): ShellDesktopPlan {
        val state = tiledTopology(*rows.toTypedArray(), active = active, selected = member)
        val prefs = DesktopPreferences()
        val tracks = ShellTrackLayout.layout(rows.size, rows.indexOfFirst { it.id == active },
            prefs.layoutDistanceM.toDouble())
        return desktopPlan(0, topology = state, windows = emptyMap()).copy(
            tiledGeometry = ShellTiledGeometry(emptyMap(), emptyMap(), prefs,
                rows.mapIndexed { index, row -> row.id to tracks[index] }.toMap()))
    }

    @Test fun retargetingUsesThePresentedProfileForEachFixedTrack() {
        val lower = desktopRow(3)
        val rows = listOf(occupied, empty, lower)
        val before = plan(rows, occupied.id)
        val after = plan(rows, empty.id)
        val moving = plan(rows, lower.id).tiledGeometry!!.tracks
        assertTrue(shellTiledRowSwitch(before, after))
        val start = shellTrackStartState(before, after, moving)!!
            .tracks(List(3) { ShellTrackLayout.HEIGHT_M })
        for ((index, row) in rows.withIndex()) {
            val profile = moving.getValue(row.id)
            assertEquals(profile.lowerY, start[index].lowerY, 1e-9)
            assertEquals(profile.lowerZ, start[index].lowerZ, 1e-9)
            assertEquals(profile.pitch, start[index].pitch, 1e-9)
        }
    }

    @Test fun onlyARowViewportSwitchUsesTheConcurrentHandoff() {
        val before = plan(listOf(occupied, empty, desktopRow(3)), occupied.id)
        val after = plan(listOf(occupied, empty, desktopRow(3)), empty.id)
        assertTrue(shellTiledRowSwitch(before, after))
        assertFalse(shellTiledRowSwitch(before, before))
        assertFalse(shellTiledRowSwitch(null, after))
        assertFalse(shellTiledRowSwitch(before.copy(topology = ShellDesktopSnapshot()), after))
        val changed = occupied.copy(columns = occupied.columns + desktopColumn(3, desktopSlot(WindowId("new"))))
        assertFalse(shellTiledRowSwitch(before, plan(listOf(changed, empty, desktopRow(3)), empty.id)))
    }
}
