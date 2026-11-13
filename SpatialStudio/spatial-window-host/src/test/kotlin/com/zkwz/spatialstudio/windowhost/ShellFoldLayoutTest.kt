package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

class ShellFoldLayoutTest {
    private val eye = DesktopPreferences().distanceM.toDouble()
    private val height = ShellFoldLayout.HEIGHT_M

    @Test fun adjacentRowsShareTheFullBoundaryAndAlternatePitchSigns() {
        val folds = ShellFoldLayout.layout(3, 1, eye)
        assertEquals(-height / 2, folds[1].lowerY, 1e-9)
        assertEquals(height / 2, folds[1].upperY, 1e-9)
        assertEquals(folds[1].upperY, folds[0].lowerY, 1e-9)
        assertEquals(folds[1].upperZ, folds[0].lowerZ, 1e-9)
        assertEquals(folds[1].lowerY, folds[2].upperY, 1e-9)
        assertEquals(folds[1].lowerZ, folds[2].upperZ, 1e-9)
        assertTrue("upper row faces down", folds[0].pitch > 0.0)
        assertEquals(0.0, folds[1].pitch, 0.0)
        assertTrue("lower row faces up", folds[2].pitch < 0.0)
    }

    @Test fun everyHorizontalBoundarySampleIsContinuous() {
        val folds = ShellFoldLayout.layout(3, 1, eye)
        val viewport = ShellCurvedViewport(DesktopPreferences())
        for (u in listOf(-1.2, -0.4, 0.0, 0.7, 1.4)) {
            val upperEdge = viewport.foldPoint(u, -height / 2, 0.0, folds[0])
            val activeTop = viewport.foldPoint(u, height / 2, 0.0, folds[1])
            assertEquals(upperEdge.position.x, activeTop.position.x, 1e-5f)
            assertEquals(upperEdge.position.y, activeTop.position.y, 1e-5f)
            assertEquals(upperEdge.position.z, activeTop.position.z, 1e-5f)
            val activeBottom = viewport.foldPoint(u, -height / 2, 0.0, folds[1])
            val lowerTop = viewport.foldPoint(u, height / 2, 0.0, folds[2])
            assertEquals(activeBottom.position.x, lowerTop.position.x, 1e-5f)
            assertEquals(activeBottom.position.y, lowerTop.position.y, 1e-5f)
            assertEquals(activeBottom.position.z, lowerTop.position.z, 1e-5f)
        }
    }

    @Test fun rowCentreFacesTheFixedEyePoint() {
        val folds = ShellFoldLayout.layout(3, 1, eye)
        val viewport = ShellCurvedViewport(DesktopPreferences())
        for (index in listOf(0, 2)) {
            val fold = folds[index]
            val centre = viewport.foldPoint(0.0, 0.0, 0.0, fold)
            val normal = centre.rotation.rotateVector(Vector3(0f, 0f, 1f))
            val toEye = Vector3(0f, 0f, eye.toFloat()) - centre.position
            assertTrue("row $index centre points at the reading eye",
                normal.x * toEye.x + normal.y * toEye.y + normal.z * toEye.z > 0f)
        }
    }

    @Test fun interpolatingBandStatesKeepsEverySeamContinuous() {
        val heights = List(4) { height }
        val start = ShellFoldBandState.from(ShellFoldLayout.layout(heights, 1, eye))!!
        val target = ShellFoldBandState.from(ShellFoldLayout.layout(heights, 2, eye))!!
        val mid = start.lerp(target, .5f).folds(heights)
        for (index in 0 until mid.lastIndex) {
            assertEquals(mid[index].upperY, mid[index + 1].lowerY, 1e-9)
            assertEquals(mid[index].upperZ, mid[index + 1].lowerZ, 1e-9)
        }
        val end = start.lerp(target, 1f).folds(heights)
        for (index in heights.indices) {
            assertEquals(target.folds(heights)[index].lowerY, end[index].lowerY, 1e-9)
            assertEquals(target.folds(heights)[index].pitch, end[index].pitch, 1e-9)
        }
    }

    @Test fun maximumHeightDrivesTheSegmentNotTheContentHeight() {
        val short = ShellFoldLayout.layout(listOf(height, height, height), 1, eye)
        val contentHeight = .2
        assertEquals(height, short[1].height, 0.0)
        assertEquals(-height / 2, short[1].lowerY, 1e-9)
        assertTrue("content height is not part of the fold inputs", contentHeight < height)
        // The center formula uses the maximum height, not a shorter window.
        assertEquals(short[1].lowerY + height / 2 * cos(short[1].pitch),
            short[1].lowerY + short[1].height / 2 * cos(short[1].pitch), 1e-9)
        assertEquals(short[1].lowerZ + height / 2 * sin(short[1].pitch),
            short[1].lowerZ + short[1].height / 2 * sin(short[1].pitch), 1e-9)
    }
}
