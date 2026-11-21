package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShellLandingMotionTest {
    private val origin = ShellLandingTarget(ShellPose(Vector3.ZERO), 1f, .8f)

    @Test fun retargetingInterpolatesPoseAndSizeFromThePresentedPlane() {
        val motion = ShellLandingMotion(origin)
        val next = origin.copy(pose = ShellPose(Vector3(6f, 0f, 0f)), widthM = 2f)
        motion.target(next, 1L, reduced = false)
        val first = motion.sample(50_000_001L)
        assertTrue(first.pose.position.x in 0f..6f)
        assertTrue(first.widthM in 1f..2f)
        motion.target(origin, 50_000_001L, reduced = false)
        assertEquals(first, motion.sample(50_000_001L))
        val settled = motion.sample(2_000_000_001L)
        assertEquals(0f, settled.pose.position.x, .00001f)
        assertEquals(1f, settled.widthM, .00001f)
    }

    @Test fun reducedMotionPresentsTheExactLandingImmediately() {
        val motion = ShellLandingMotion(origin)
        val next = origin.copy(pose = ShellPose(Vector3(5f, 0f, 0f)), heightM = 1.2f)
        motion.target(next, 1L, reduced = true)
        assertEquals(next, motion.sample(1L))
    }
}
