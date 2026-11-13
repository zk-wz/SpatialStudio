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

    /** Four real columns stay in the logical row; only the visible arc is presented. */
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

    @Test fun revealingTheLastMemberBringsItIntoTheVisibleArc() {
        val first = firstPlan()
        val geometry = checkNotNull(first.tiledGeometry)
        // Membership and logical slots stay complete even when a column is outside the visible arc.
        assertEquals(setOf(a, b, c, d), first.windows.keys.toSet())
        assertNotNull(first.windows.getValue(a).pose)
        assertNull(first.windows.getValue(d).pose)
        assertFalse(first.windows.getValue(d).interactive)
        assertEquals(0.0, first.topology.rows.single().focusU, 0.0)

        val revealed = first.projected(ShellNavigation(reveal = d))
        assertTrue(revealed.windows.getValue(d).interactive)
        assertNotNull(revealed.windows.getValue(d).pose)
        assertFalse(revealed.windows.getValue(d).preview)
        // The upright shared cylinder reaches the target with a smaller focus shift, so the
        // opposite edge column can remain in the visible neighbour band instead of disappearing.
        assertNotNull(revealed.windows.getValue(a).pose)
        assertTrue(revealed.windows.getValue(a).interactive)
        assertTrue("the row focus moved towards the target", revealed.topology.rows.single().focusU > 0.0)

        // Viewport-only movement keeps every real content size, slot and membership.
        for (id in listOf(a, b, c, d)) assertEquals(geometry.windows.getValue(id).size, revealed.windows.getValue(id).size)
        for (id in listOf(a, b, c, d)) assertEquals(geometry.windows.getValue(id).rect, revealed.windows.getValue(id).rect)
        assertEquals(first.topology.membership, revealed.topology.membership)
        assertEquals(first.topology.rows.single().columns, revealed.topology.rows.single().columns)
    }

    @Test fun switchingActiveRowReusesGeometryWithoutResizing() {
        val upper = desktopRow(1, desktopColumn(1, desktopSlot(a)))
        val lower = desktopRow(2, desktopColumn(2, desktopSlot(b)))
        val source = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED,
            activeRow = upper.id, selected = a).withTopology(rows = listOf(upper, lower))
        val first = (layout.plan(ShellLayoutInput(source, source, 0, facts(), reference, preferences))
            as ShellPlanResult.Success).plan
        val target = first.topology.withTopology(rows = first.topology.rows)
            .copy(activeRow = lower.id, selected = b)
        val switched = (layout.reproject(ShellLayoutInput(first.topology, target,
            first.metadataRevision, facts(), reference, preferences),
            checkNotNull(first.tiledGeometry)) as ShellPlanResult.Success).plan
        assertEquals(lower.id, switched.topology.activeRow)
        assertEquals(first.windows.getValue(a).size, switched.windows.getValue(a).size)
        assertEquals(first.windows.getValue(b).size, switched.windows.getValue(b).size)
        assertTrue(first.tiledGeometry!!.folds != switched.tiledGeometry!!.folds)
        assertNotNull(switched.windows.getValue(a).pose)
        assertNotNull(switched.windows.getValue(b).pose)
    }

    @Test fun centeringAVisibleUpperRowOnlyRotatesThatRow() {
        val upper = desktopRow(1, desktopColumn(1, desktopSlot(a)), desktopColumn(2, desktopSlot(b)))
        val active = desktopRow(2, desktopColumn(3, desktopSlot(c)))
        val source = ShellDesktopSnapshot(mode = ShellDesktopMode.TILED,
            activeRow = active.id, selected = c).withTopology(rows = listOf(upper, active))
        val first = (layout.plan(ShellLayoutInput(source, source, 0, facts(), reference, preferences))
            as ShellPlanResult.Success).plan
        val centered = (layout.reproject(ShellLayoutInput(first.topology, first.topology,
            first.metadataRevision, facts(), reference, preferences,
            navigation = ShellNavigation(center = b)), checkNotNull(first.tiledGeometry))
            as ShellPlanResult.Success).plan
        assertEquals("the active row does not change", active.id, centered.topology.activeRow)
        assertTrue("the clicked upper row rotates",
            centered.topology.rows.first { it.id == upper.id }.focusU > 0.0)
        assertEquals("the active row keeps its own focus", 0.0,
            centered.topology.rows.first { it.id == active.id }.focusU, 0.0)
        assertNotNull(centered.windows.getValue(b).pose)
        assertNotNull(centered.windows.getValue(c).pose)
    }

    @Test fun centeringTheLastMemberPlacesItInFrontOfTheReference() {
        val first = firstPlan()
        val geometry = checkNotNull(first.tiledGeometry)
        val row = first.topology.rows.single()
        val rowGeometry = geometry.rows.getValue(row.id)
        val targetU = rowGeometry.arcs[rowGeometry.positions.getValue(d)]
        val centered = first.projected(ShellNavigation(center = d))
        assertEquals(targetU, centered.topology.rows.single().focusU, 1e-9)
        assertTrue(centered.windows.getValue(d).interactive)
        val local = reference.relative(centered.windows.getValue(d).pose!!)
        // Centering puts the body on the viewport's forward axis.
        assertEquals(0f, local.position.x, 1e-4f)
        assertEquals(geometry.windows.getValue(d).size, centered.windows.getValue(d).size)
        assertEquals(geometry.windows.getValue(d).rect, centered.windows.getValue(d).rect)
        assertEquals(first.topology.membership, centered.topology.membership)
    }
}
