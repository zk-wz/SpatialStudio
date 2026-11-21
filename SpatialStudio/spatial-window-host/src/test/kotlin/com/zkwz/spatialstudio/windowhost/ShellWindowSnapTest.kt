package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlin.math.sqrt
import org.junit.Test

class ShellWindowSnapTest {
    @Test fun theSameViewingRayFindsTheSlotAtDifferentDepthsAndHeights() {
        val eye = Vector3(.3f, 1.7f, .2f)
        val target = ShellPose(Vector3(.5f, 4f, -8f), EulerAngles(20f, -13f, 0f).toQuat())
        val ray = target.position - eye
        for (distance in listOf(.15f, .5f, 1f, 1.5f)) {
            val result = shellWindowSnapScore(eye, eye + ray * distance, target, 1f, .6f)
            assertNotNull(result)
            assertEquals(0f, requireNotNull(result), .00001f)
        }
        assertNull(shellWindowSnapScore(eye, eye + ray * -.5f, target, 1f, .6f))
        assertNull(shellWindowSnapScore(eye, target.position + Vector3(0f, 1f, 0f), target, 1f, .6f))
    }

    @Test fun topAndSideUseTheSameBodyGapWithoutReservingATitleBar() {
        val main = ModelGeometry(800, 600, 1, .8f, .6f)
        val child = ModelGeometry(1000, 600, 1, 1f, .6f)
        val top = ShellWindowSnapEdge.TOP.pose(main, child, .8f)
            .compose(ShellPose(Vector3(0f, -child.heightM / 2f, 0f))).position
        val right = ShellWindowSnapEdge.RIGHT.pose(main, child, .8f)
            .compose(ShellPose(Vector3(-child.widthM / 2f, 0f, 0f))).position
        assertEquals(right.x - main.widthM / 2f, top.y - main.heightM / 2f, .00001f)
        assertEquals(0f, top.z, .00001f)
        assertEquals(0f, right.z, .00001f)
    }
    @Test fun theMovingWindowCanPreviewItsOwnReservedSlot() {
        val window = com.zkwz.spatialstudio.runtime.api.WindowId("moving")
        val neighbour = com.zkwz.spatialstudio.runtime.api.WindowId("neighbour")
        org.junit.Assert.assertTrue(shellSnapSlotAvailable(window, window))
        org.junit.Assert.assertTrue(shellSnapSlotAvailable(window, null))
        org.junit.Assert.assertFalse(shellSnapSlotAvailable(window, neighbour))
    }
    @Test fun foldedSlotsShareTheOrdinaryDistanceCurveAndKeepTheirSeam() {
        val main = ShellPose(Vector3(0f, 1.4f, -5f), scale = 2f)
        val source = ShellPose(Vector3(0f, 1.4f, -1.4f), scale = .8f)
        val eye = Vector3(0f, 1.4f, 0f)
        val mainGeometry = ModelGeometry(800, 600, 1, .8f, .6f)
        val child = ModelGeometry(1000, 600, 1, 1f, .6f)
        for (edge in ShellWindowSnapEdge.entries) {
            val landing = edge.compensatedPose(main, mainGeometry, child, source, eye)
            val offset = landing.position - eye
            val distance = sqrt(offset.x * offset.x + offset.y * offset.y + offset.z * offset.z)
            assertTrue(landing.scale > source.scale)
            assertEquals(source.scale * ModelDistanceScale.normalizedFactor(distance, 1.4f), landing.scale, .0001f)

            val committed = main.compose(edge.pose(mainGeometry, child, landing.scale / main.scale))
            assertEquals(landing.position.x, committed.position.x, .00001f)
            assertEquals(landing.position.y, committed.position.y, .00001f)
            assertEquals(landing.position.z, committed.position.z, .00001f)
            assertEquals(landing.scale, committed.scale, .00001f)
        }
    }
}
