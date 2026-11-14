package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot

class ShellSnapGridTest {
    private val flat = ShellCurvedViewport(DesktopPreferences(horizontalCurvature = 0f, verticalCurvature = 0f))
    private val flatFold = ShellRowFold(-.48, 0.0, 0.0, .96)
    private val step = ShellDesktopDefaults.SNAP_STEP_M
    private val width = .0015

    @Test fun theLatticeIsAnchoredOnTheSnapStep() {
        val mesh = ShellSnapGrid.lines(flat, flatFold, 0.0, -.5, .5, -.48, .48, step, width)!!
        // Both lattices cross the work-reference origin, so neither slides with the hand or target.
        assertTrue("the lattice keeps a fixed phase",
            mesh.positions.any { abs(it.x) <= width && abs(it.y) <= width })
        // The same request is deterministic: no per-frame jitter in the background.
        val again = ShellSnapGrid.lines(flat, flatFold, 0.0, -.5, .5, -.48, .48, step, width)!!
        assertEquals(mesh.positions, again.positions)
        assertEquals(mesh.indices, again.indices)
    }

    @Test fun everyVertexLiesOnTheCurvedSurface() {
        val preferences = DesktopPreferences()
        val viewport = ShellCurvedViewport(preferences)
        val radius = preferences.distanceM / preferences.horizontalCurvature
        val mesh = ShellSnapGrid.lines(viewport, flatFold, 0.0, -.5, .5, -.48, .48, step, width)!!
        for (p in mesh.positions) {
            // The horizontal section is a circle of `radius` around the reading eye.
            assertEquals("a lattice vertex sits on the revolution surface",
                radius.toDouble(), hypot(p.x.toDouble(), radius - p.z.toDouble()), 1e-3)
        }
    }

    @Test fun aFoldedRowStaysInsideItsBand() {
        val fold = ShellFoldLayout.layout(2, 0, DesktopPreferences().distanceM.toDouble())[1]
        assertTrue(fold.comfortable)
        val mesh = ShellSnapGrid.lines(ShellCurvedViewport(DesktopPreferences()), fold, 0.0,
            -.2, .2, -.2, .2, step, width)!!
        for (p in mesh.positions) {
            assertTrue(p.x.isFinite() && p.y.isFinite() && p.z.isFinite())
            assertTrue(p.y >= (fold.lowerY - .01).toFloat())
            assertTrue(p.y <= (fold.upperY + .01).toFloat())
        }
        val ys = mesh.positions.map { it.y.toDouble() }
        // The lattice is anchored on the step, so it may start up to one step below the request.
        assertTrue((ys.max() - ys.min()) <= .4 * cos(fold.pitch) + step + 2 * width + 1e-3)
    }

    @Test fun theBudgetRejectsAnOversizedLattice() {
        assertNull(ShellSnapGrid.lines(flat, flatFold, 0.0, -.5, .5, -.48, .48, step, width, maxQuads = 8))
        val mesh = ShellSnapGrid.lines(flat, flatFold, 0.0, -.5, .5, -.48, .48, step, width)!!
        assertTrue(mesh.indices.size / 6 <= ShellSnapGrid.MAX_QUADS)
        assertEquals(0, mesh.indices.filter { it < 0 || it >= mesh.positions.size }.size)
    }

    @Test fun theOutlineMatchesTheTargetSpan() {
        val mesh = ShellSnapGrid.outline(flat, flatFold, 0.0, -.2, .2, -.1, .1, width)!!
        val xs = mesh.positions.map { it.x.toDouble() }
        val ys = mesh.positions.map { it.y.toDouble() }
        assertEquals(-.2 - width / 2, xs.min(), 1e-4)
        assertEquals(.2 + width / 2, xs.max(), 1e-4)
        assertEquals(-.1 - width / 2, ys.min(), 1e-4)
        assertEquals(.1 + width / 2, ys.max(), 1e-4)
    }
}
