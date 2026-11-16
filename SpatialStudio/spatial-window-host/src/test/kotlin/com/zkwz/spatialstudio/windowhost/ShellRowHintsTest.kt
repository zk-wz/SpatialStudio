package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShellRowHintsTest {
    @Test fun onlyExistingBoundaryTracksHaveHintsEvenWhenAllTracksAreEmpty() {
        val rows = (1L..6L).map { desktopRow(it) }
        val state = tiledTopology(*rows.toTypedArray(), active = rows[2].id, selected = null)
        val prefs = DesktopPreferences(verticalBendDegrees = 3f)
        val tracks = ShellTrackLayout.layout(rows.size, 2, prefs.layoutDistanceM.toDouble(),
            bendDegrees = prefs.verticalBendDegrees)
        val reference = prefs.centralReference(1.6f)
        val geometry = ShellTiledGeometry(emptyMap(), emptyMap(), prefs,
            rows.mapIndexed { index, row -> row.id to tracks[index] }.toMap())
        val plan = desktopPlan(0, topology = state, windows = emptyMap()).copy(
            reference = reference, preferences = prefs, tiledGeometry = geometry)
        val hints = shellRowHints(plan)
        assertEquals(listOf(rows[0].id, rows[3].id), hints.map { it.workspace })
        assertEquals(listOf(2, -1), hints.map { it.relativeRow })
        for (hint in hints) {
            val track = geometry.tracks.getValue(hint.workspace)
            val boundary = if (hint.relativeRow > 0) track.lowerY else track.upperY
            assertEquals(boundary.toFloat(), reference.relative(hint.pose).position.y, 1e-5f)
            assertEquals(reference.scale, hint.pose.scale, 0f)
        }
        assertTrue("the hint is only a small fraction of one row", ShellRowHintPresentation.HEIGHT_M < tracks[2].height / 20)
        assertTrue(shellRowHints(plan.copy(topology = ShellDesktopSnapshot())).isEmpty())
        assertTrue(shellRowHints(null).isEmpty())
        val single = tiledTopology(rows[2], active = rows[2].id, selected = null)
        assertTrue(shellRowHints(plan.copy(topology = single)).isEmpty())
    }
}
