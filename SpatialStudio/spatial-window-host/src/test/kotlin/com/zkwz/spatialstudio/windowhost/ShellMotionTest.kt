package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs

class ShellMotionTest {
    private fun pose(x: Float) = ShellPose(Vector3(x, 0f, 0f))
    @Test fun redirectionPreservesValueAndVelocityInsteadOfJumpingOrReversingInstantly() {
        val motion = ShellMotion(pose(0f))
        motion.target(pose(2f), 0)
        motion.tick(100_000_000)
        val before = motion.presented
        val velocity = motion.linearVelocity
        motion.target(pose(-2f), 100_000_000)
        assertEquals(before, motion.presented)
        assertEquals(velocity.x, motion.linearVelocity.x, .0001f)
        motion.tick(100_010_000)
        assertTrue(motion.presented.position.x > before.position.x)
        motion.tick(3_000_000_000)
        assertEquals(-2f, motion.presented.position.x, .0001f)
        assertFalse(motion.running)
    }
    @Test fun frameStepChangesDoNotChangeTheTrajectory() {
        val sparse = ShellMotion(pose(0f)); val dense = ShellMotion(pose(0f))
        val target = ShellPose(Vector3(2f, 1f, -1f), Quat(Vector3(0f, 1f, 0f), 1.1f), .7f)
        sparse.target(target, 0); dense.target(target, 0)
        for (i in 1..37) dense.tick(i * 10_000_000L)
        sparse.tick(370_000_000)
        assertEquals(sparse.presented, dense.presented)
        val q = dense.presented.rotation
        assertEquals(1f, q.x*q.x + q.y*q.y + q.z*q.z + q.w*q.w, .00001f)
    }
    @Test fun pauseFreezesClockAndResumeDoesNotSwallowPauseDuration() {
        val motion = ShellMotion(pose(0f)); val control = ShellMotion(pose(0f))
        motion.target(pose(1f), 0); control.target(pose(1f), 0)
        motion.pause(100_000_000)
        val frozen = motion.presented
        assertFalse(motion.tick(9_000_000_000))
        assertEquals(frozen, motion.presented)
        motion.resume(9_000_000_000)
        motion.tick(9_050_000_000); control.tick(150_000_000)
        assertEquals(control.presented, motion.presented)
    }
    @Test fun sameTargetDoesNotRestartAndInterruptionCannotRestoreOldGoal() {
        val motion = ShellMotion(pose(0f))
        motion.target(pose(1f), 0)
        motion.tick(100_000_000)
        motion.target(pose(1f), 100_000_000)
        motion.tick(3_000_000_000)
        assertEquals(1f, motion.presented.position.x, .00001f)
        motion.target(pose(2f), 3_000_000_000)
        motion.tick(3_100_000_000)
        val actual = motion.interrupt()
        assertFalse(motion.tick(9_000_000_000))
        assertEquals(actual, motion.presented)
    }
    @Test fun reducedMotionChangesPresentationButDoesNotRetainAnOldTrack() {
        val motion = ShellMotion(pose(0f))
        motion.target(pose(1f), 0)
        motion.tick(100_000_000)
        motion.target(pose(2f), 100_000_000, reduced = true)
        assertEquals(pose(2f), motion.presented)
        assertFalse(motion.tick(9_000_000_000))
    }

    @Test fun reducedScalarReachesTheSameGoalImmediatelyInsteadOfFinishingTheOldTrack() {
        val alpha = ShellScalarMotion(1f)
        alpha.target(0f, 0)
        alpha.tick(40_000_000)
        assertTrue(alpha.running)
        assertTrue(alpha.value > 0f && alpha.value < 1f)
        alpha.target(0f, 40_000_000, reduced = true)
        assertEquals(0f, alpha.value, 0f)
        assertFalse(alpha.running)
        alpha.tick(9_000_000_000)
        assertEquals(0f, alpha.value, 0f)
    }
}
