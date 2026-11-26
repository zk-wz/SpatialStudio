package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs

class ShellPoseTest {
    @Test fun composeAppliesParentRotationAndUniformScale() {
        val parent = ShellPose(Vector3(1f, 2f, 3f), Quat(Vector3(0f, 1f, 0f), PI.toFloat() / 2f), 2f)
        val local = ShellPose(Vector3(1f, 0f, 0f), Quat(Vector3(0f, 0f, 1f), PI.toFloat() / 2f), 3f)
        val world = ShellPose.compose(parent, local)
        assertVector(Vector3(1f, 2f, 1f), world.position)
        assertEquals(6f, world.scale, .00001f)
        // parent(yaw 90) after local(roll 90): local X becomes Y, then parent keeps Y.
        assertVector(Vector3(0f, 1f, 0f), world.rotation.rotateVector(Vector3(1f, 0f, 0f)))
    }

    @Test fun relativeInvertsComposeForFullRotationAndScale() {
        val parent = ShellPose(
            Vector3(.7f, -.4f, 1.3f),
            Quat(Vector3(.3f, 1f, -.2f).normalize(), .83f),
            1.6f,
        )
        val local = ShellPose(
            Vector3(.25f, -.15f, .4f),
            Quat(Vector3(-.2f, .5f, .7f).normalize(), -.61f),
            .75f,
        )
        val world = parent.compose(local)
        val back = ShellPose.relative(parent, world)
        assertVector(local.position, back.position, .0001f)
        assertEquals(local.scale, back.scale, .00001f)
        assertQuat(local.rotation, back.rotation)
    }

    @Test fun instanceAndCompanionFormsAgree() {
        val parent = ShellPose(Vector3(1f, 0f, 0f), Quat(Vector3(0f, 1f, 0f), .4f), 1.25f)
        val local = ShellPose(Vector3(.2f, .3f, -.1f), Quat(Vector3(1f, 0f, 0f), .2f), .8f)
        assertEquals(parent.compose(local), ShellPose.compose(parent, local))
        assertEquals(parent.relative(parent.compose(local)), ShellPose.relative(parent, parent.compose(local)))
    }

    @Test fun minimizedBackwardKeepsBothBottomCornersAndTiltsTopAwayForAnyWindowPose() {
        val original = ShellPose(Vector3(.4f, 1.2f, -3f),
            Quat(Vector3(.2f, 1f, -.1f).normalize(), .8f), 1.4f)
        val h = .7f
        val w = .9f
        val tilted = original.minimizedBackward(h)
        fun point(pose: ShellPose, x: Float, y: Float) =
            pose.compose(ShellPose(Vector3(x, y, 0f))).position
        for (x in listOf(-w / 2, w / 2)) {
            assertVector(point(original, x, -h / 2), point(tilted, x, -h / 2))
            val top = original.relative(ShellPose(point(tilted, x, h / 2))).position
            assertEquals(x, top.x, .0001f)
            assertTrue(top.z < 0f)
        }
        assertEquals(original.scale, tilted.scale, .0001f)
        assertEquals(0f, original.relative(tilted).position.x, .0001f)
    }

    private fun assertVector(expected: Vector3, actual: Vector3, epsilon: Float = .0001f) {
        assertEquals("x", expected.x, actual.x, epsilon)
        assertEquals("y", expected.y, actual.y, epsilon)
        assertEquals("z", expected.z, actual.z, epsilon)
    }

    private fun assertQuat(expected: Quat, actual: Quat) {
        assertTrue("quaternion must match", abs(Quat.dot(expected, actual)) > .99999f)
    }
}
