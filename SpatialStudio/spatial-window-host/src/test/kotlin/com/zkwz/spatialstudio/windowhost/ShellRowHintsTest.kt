package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellRowHintsTest {
    @Test fun onlyOccupiedHiddenTracksHaveHints() {
        val rows = (1L..3L).map { desktopRow(it) }
        val state = tiledTopology(*rows.toTypedArray(), active = rows[1].id, selected = null)
        val prefs = DesktopPreferences()
        val tracks = ShellTrackLayout.layout(rows.size, 1, prefs.trackLayoutDistanceM,
            bendDegrees = prefs.verticalBendDegrees)
        val reference = prefs.centralReference(1.6f)
        val geometry = ShellTiledGeometry(emptyMap(), emptyMap(), prefs,
            rows.mapIndexed { index, row -> row.id to tracks[index] }.toMap())
        val plan = desktopPlan(0, topology = state, windows = emptyMap()).copy(
            reference = reference, preferences = prefs, tiledGeometry = geometry)
        assertTrue(shellRowHints(plan).isEmpty())
        val id = WindowId("hidden")
        val column = desktopColumn(1, desktopSlot(id))
        for ((index, relative) in listOf(2 to -1, 0 to 2)) {
            val active = if (index == 2) 1 else 2
            val occupied = rows.toMutableList()
            occupied[index] = rows[index].copy(columns = listOf(column))
            val topology = tiledTopology(*occupied.toTypedArray(), active = rows[active].id, selected = null)
            val layout = ShellTrackLayout.layout(rows.size, active, prefs.trackLayoutDistanceM)
            val track = layout[index]
            val target = plan.copy(topology = topology, windows = mapOf(id to plannedWindow(id)),
                tiledGeometry = ShellTiledGeometry(emptyMap(), emptyMap(), prefs, mapOf(rows[index].id to track)))
            val hint = shellRowHints(target).single()
            assertEquals(rows[index].id, hint.workspace)
            assertEquals(relative, hint.relativeRow)
            val boundary = if (relative > 0) track.lowerY else track.upperY
            assertEquals(boundary.toFloat() * prefs.trackSize.scale, reference.relative(hint.pose).position.y, 1e-5f)
            assertEquals(reference.scale * prefs.trackSize.scale, hint.pose.scale, 0f)
        }
        assertTrue("the hint is only a small fraction of one row", ShellRowHintPresentation.HEIGHT_M < tracks[2].height / 20)
        assertTrue(shellRowHints(plan.copy(topology = ShellDesktopSnapshot())).isEmpty())
        assertTrue(shellRowHints(null).isEmpty())
        val single = tiledTopology(rows[2], active = rows[2].id, selected = null)
        assertTrue(shellRowHints(plan.copy(topology = single)).isEmpty())
    }
}
