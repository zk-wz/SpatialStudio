package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShellTiledProjectionTest {
    private val a = WindowId("tiled-proj-a")
    private val b = WindowId("tiled-proj-b")
    private val c = WindowId("tiled-proj-c")
    private val d = WindowId("tiled-proj-d")
    private val layout = ShellTilingLayout()
    private val reference = ShellPose(Vector3.ZERO)
    /** The shipped non-zero curvature; a viewport-only command must keep using it. */
    private val preferences = DesktopPreferences()

    private fun facts(): Map<WindowId, ShellWindowFacts> =
        listOf(a, b, c, d).associateWith { desktopFact(it) }

    /** Four real 1.2 m columns; only the first one is inside the initial forward neighborhood. */
    private fun snapshot(): ShellDesktopSnapshot {
        val workspace = ShellWorkspaceId(1)
        return ShellDesktopSnapshot(mode = ShellDesktopMode.TILED, activeRow = workspace)
            .withTopology(rows = listOf(desktopRow(1,
                desktopColumn(1, desktopSlot(a)),
                desktopColumn(2, desktopSlot(b)),
                desktopColumn(3, desktopSlot(c)),
                desktopColumn(4, desktopSlot(d)))))
    }

    private fun firstPlan(): ShellDesktopPlan {
        val source = snapshot()
        val result = layout.plan(ShellLayoutInput(source, source, 0, facts(), reference, preferences))
        assertTrue(result is ShellPlanResult.Success)
        val plan = (result as ShellPlanResult.Success).plan
        assertNotNull(plan.tiledGeometry)
        return plan
    }

    private fun ShellDesktopPlan.projected(navigation: ShellNavigation): ShellDesktopPlan {
        val geometry = checkNotNull(tiledGeometry)
        val input = ShellLayoutInput(topology, topology, metadataRevision, facts(), reference, preferences,
            navigation = navigation)
        val result = layout.reproject(input, geometry)
        assertTrue("rejected projection for $navigation: $result", result is ShellPlanResult.Success)
        return (result as ShellPlanResult.Success).plan
    }

    @Test fun revealingTheLastMemberDropsTheOldNeighborhoodAndKeepsRealBodies() {
        val first = firstPlan()
        val geometry = checkNotNull(first.tiledGeometry)
        // Every managed member is listed even when it has no projected body yet.
        assertEquals(setOf(a, b, c, d), first.windows.keys.toSet())
        val oldFirstBody = first.windows.getValue(a)
        assertNotNull("the first column starts inside the visible neighborhood", oldFirstBody.pose)
        assertNull("the far target starts without a body", first.windows.getValue(d).pose)
        assertEquals(0.0, first.topology.rows.single().viewportX, 0.0)

        val revealed = first.projected(ShellNavigation(reveal = d))
        assertTrue("the revealed target must be inside the comfortable domain",
            revealed.windows.getValue(d).interactive)
        assertFalse(revealed.windows.getValue(d).preview)
        assertNull("the old neighborhood really leaves the projection", revealed.windows.getValue(a).pose)
        assertFalse(revealed.windows.getValue(a).interactive)
        assertTrue("the viewport moved towards the target", revealed.topology.rows.single().viewportX > 0.0)

        // Viewport-only movement keeps every real content size, slot and membership.
        for (id in listOf(a, b, c, d)) assertEquals(geometry.windows.getValue(id).size, revealed.windows.getValue(id).size)
        for (id in listOf(a, b, c, d)) assertEquals(geometry.windows.getValue(id).rect, revealed.windows.getValue(id).rect)
        assertEquals(first.topology.membership, revealed.topology.membership)
        assertEquals(first.topology.rows.single().columns, revealed.topology.rows.single().columns)

        // The earlier plan and the cold base keep their own presentation; only the new plan moves.
        assertEquals(oldFirstBody.pose, first.windows.getValue(a).pose)
        assertNull(first.windows.getValue(d).pose)
        assertEquals(0.0, first.topology.rows.single().viewportX, 0.0)
        assertNull(geometry.windows.getValue(a).pose)
        assertNull(geometry.windows.getValue(d).pose)
    }

    @Test fun centeringTheLastMemberPlacesItInFrontOfTheReference() {
        val first = firstPlan()
        val geometry = checkNotNull(first.tiledGeometry)
        val targetRect = geometry.windows.getValue(d).rect
        val centered = first.projected(ShellNavigation(center = d))
        assertEquals(targetRect.x, centered.topology.rows.single().viewportX, 1e-9)
        assertTrue(centered.windows.getValue(d).interactive)
        val local = reference.relative(centered.windows.getValue(d).pose!!)
        // Centering puts the body on the viewport's forward axis.
        assertEquals(0f, local.position.x, 1e-4f)
        assertEquals(geometry.windows.getValue(d).size, centered.windows.getValue(d).size)
        assertEquals(geometry.windows.getValue(d).rect, centered.windows.getValue(d).rect)
        assertEquals(first.topology.membership, centered.topology.membership)
    }
}
