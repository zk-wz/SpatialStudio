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

    @Test fun addingAndRemovingAnEdgeEmptyRowPreservesTheExistingRowsStartingProfile() {
        val before = plan(listOf(occupied), occupied.id)
        val after = plan(listOf(empty, occupied), empty.id)
        assertTrue(shellTiledRowSwitch(before, after))
        val start = shellTrackStartState(before, after, emptyMap())!!
            .tracks(List(2) { ShellTrackLayout.HEIGHT_M })
        val old = before.tiledGeometry!!.tracks.getValue(occupied.id)
        assertEquals(old.lowerY, start[1].lowerY, 1e-9)
        assertEquals(old.lowerZ, start[1].lowerZ, 1e-9)
        assertEquals(old.pitch, start[1].pitch, 1e-9)
        assertEquals(start[0].lowerY, start[1].upperY, 1e-9)
        val returning = shellTrackStartState(after, before, emptyMap())!!
            .tracks(listOf(ShellTrackLayout.HEIGHT_M)).single()
        val prior = after.tiledGeometry!!.tracks.getValue(occupied.id)
        assertEquals(prior.lowerY, returning.lowerY, 1e-9)
        assertEquals(prior.pitch, returning.pitch, 1e-9)
    }

    @Test fun onlyARowViewportSwitchUsesTheConcurrentHandoff() {
        val before = plan(listOf(empty, occupied), occupied.id)
        val after = plan(listOf(empty, occupied), empty.id)
        assertTrue(shellTiledRowSwitch(before, after))
        assertFalse(shellTiledRowSwitch(before, before))
        assertFalse(shellTiledRowSwitch(null, after))
        assertFalse(shellTiledRowSwitch(before.copy(topology = ShellDesktopSnapshot()), after))
        val changed = occupied.copy(columns = occupied.columns + desktopColumn(3, desktopSlot(WindowId("new"))))
        assertFalse(shellTiledRowSwitch(before, plan(listOf(empty, changed), empty.id)))
    }
}
