package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ShellPlanarGridTest {
    @Test fun resizeGridIsFlatAndKeepsItsFixedCornerPhase() {
        val mesh=ShellPlanarGrid.planeLines(-.5,.5,-.48,.48,ShellDesktopDefaults.SNAP_STEP_M,.0015)!!
        assertTrue(mesh.positions.all {it.z==0f})
        assertTrue(mesh.positions.chunked(4).any { q -> q.all { abs(it.x)<.0015 } && q.minOf {it.y}<0f && q.maxOf {it.y}>0f })
        assertTrue(mesh.indices.all {it in mesh.positions.indices})
        val again=ShellPlanarGrid.planeLines(-.5,.5,-.48,.48,ShellDesktopDefaults.SNAP_STEP_M,.0015)!!
        assertEquals(mesh.positions,again.positions)
        assertEquals(mesh.indices,again.indices)
    }

    @Test fun previousFormatAndMeshBudgetChecksRemain() {
        assertNull(ShellPlanarGrid.planeLines(-.5,.5,-.48,.48,.08,.0015,maxQuads=8))
        assertNull(ShellPlanarGrid.planeLines(-.5,.5,-.48,.48,0.0,.0015))
        assertNull(ShellPlanarGrid.planeLines(-.5,.5,-.48,.48,.08,0.0))
        assertNull(ShellPlanarGrid.planeLines(.5,-.5,-.48,.48,.08,.0015))
    }
}
