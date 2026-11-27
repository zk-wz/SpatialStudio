package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShellWindowExitTest {
    private val initial = ShellPose(Vector3(.2f, .4f, -1.5f), Quat(Vector3(0f, 1f, 0f), .4f), 1.2f)

    @Test fun closeShrinksFromTheCurrentPoseWithoutMovingTheCenter() {
        val start = smallContainerExitPose(initial, .8f, false, 0f)
        val middle = smallContainerExitPose(initial, .8f, false, .5f)
        val end = smallContainerExitPose(initial, .8f, false, 1f)
        assertEquals(initial, start)
        assertEquals(initial.position, end.position)
        assertEquals(initial.rotation, end.rotation)
        assertTrue(start.scale > middle.scale && middle.scale > end.scale)
        assertEquals(initial.scale * .86f, end.scale, .0001f)
    }

    @Test fun minimizeFoldsAndShrinksWithoutMovingTheBottomHinge() {
        val height = .8f
        fun hinge(pose: ShellPose) = pose.compose(ShellPose(Vector3(0f, -height / 2f, 0f))).position
        val expected = hinge(initial)
        for (progress in listOf(0f, .25f, .5f, .75f, 1f)) {
            val current = smallContainerExitPose(initial, height, true, progress)
            val actual = hinge(current)
            assertEquals(expected.x, actual.x, .0001f)
            assertEquals(expected.y, actual.y, .0001f)
            assertEquals(expected.z, actual.z, .0001f)
        }
        val end = smallContainerExitPose(initial, height, true, 1f)
        assertNotEquals(initial.rotation, end.rotation)
        assertEquals(initial.scale * .86f, end.scale, .0001f)
    }
}
