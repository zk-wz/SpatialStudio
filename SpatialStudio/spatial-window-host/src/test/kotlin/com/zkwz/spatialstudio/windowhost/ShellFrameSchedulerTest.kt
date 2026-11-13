package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ShellFrameSchedulerTest {
    private val target = ShellTargetId.Window(WindowId("scheduler-target"))
    private fun pose(x: Float) = ShellPose(Vector3(x, 0f, 0f))

    private class Sink {
        var pose = ShellPose(Vector3.ZERO)
        var alpha = 1f
        val present: (Vector3, Quat, Float, Float) -> Unit = { p, q, s, a -> pose = ShellPose(p, q, s); alpha = a }
    }

    @Test fun desktopBatchRenewsOwnershipWithoutResettingCurrentVelocity() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        val first = checkNotNull(scheduler.acquire(target, ShellPoseDriver.DESKTOP))
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f)))), first)
        assertTrue(first.valid)
        scheduler.tick(200_000_000)
        val before = sink.pose.position.x
        assertTrue(before > 0f)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(4f)))), first)
        assertTrue(first.valid)
        assertTrue(before > 0f)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(4f)))))
        assertFalse(first.valid)
        assertNotNull(scheduler.currentLease(target))
        scheduler.tick(210_000_000)
        assertTrue(sink.pose.position.x >= before)
        scheduler.close()
    }

    @Test fun directWriterKeepsTheTargetAgainstADesktopBatch() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        val lease = checkNotNull(scheduler.acquire(target, ShellPoseDriver.DIRECT))
        assertTrue(scheduler.presentDirect(lease, Vector3(1f, 0f, 0f), Quat(), 1f))
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(5f)))))
        scheduler.tick(2_000_000_000)
        assertEquals(1f, sink.pose.position.x, .0001f)
        lease.close()
        assertNull(scheduler.currentLease(target))
        scheduler.close()
    }

    @Test fun aSubmitBeforeTheFirstClockStartsFromThatFrameAndStillConverges() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(10f), alpha = 0f))))
        scheduler.tick(5_000_000_000)
        assertEquals(0f, sink.pose.position.x, .0001f)
        assertEquals(1f, sink.alpha, .0001f)
        assertEquals("queued batch owns the target before the first frame", 1, scheduler.leases(ShellPoseDriver.DESKTOP))
        scheduler.tick(5_050_000_000)
        val first = sink.pose.position.x
        assertTrue(first > 0f)
        assertTrue(first < 10f)
        assertTrue(sink.alpha < 1f)
        scheduler.tick(9_000_000_000)
        assertEquals(10f, sink.pose.position.x, .0001f)
        assertEquals(0f, sink.alpha, .0001f)
        assertEquals(0, scheduler.motionCount)
        scheduler.close()
    }

    @Test fun frameObserversRunOncePerTickAndAreReleased() {
        val scheduler = ShellFrameScheduler()
        var ticks = 0
        val registration = scheduler.registerFrameObserver { ticks++ }
        scheduler.tick(1)
        scheduler.tick(2)
        assertEquals(2, ticks)
        registration.close()
        scheduler.tick(3)
        assertEquals(2, ticks)
        scheduler.close()
    }

    @Test fun observerClosingItselfMidTickDoesNotDoubleOrDropTheOtherObservers() {
        val scheduler = ShellFrameScheduler()
        var self = 0
        lateinit var registration: AutoCloseable
        registration = scheduler.registerFrameObserver { self++; registration.close() }
        var other = 0
        scheduler.registerFrameObserver { other++ }
        scheduler.tick(1)
        assertEquals(1, self)
        assertEquals(1, other)
        scheduler.tick(2)
        assertEquals(1, self)
        assertEquals(2, other)
        scheduler.close()
    }

    @Test fun pauseFreezesValueAndAlphaThenResumeDoesNotConsumeThePause() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f), alpha = 0f))))
        scheduler.tick(100_000_000)
        val frozen = sink.pose.position.x
        val frozenAlpha = sink.alpha
        assertTrue(frozenAlpha < 1f)
        scheduler.pause(100_000_000)
        scheduler.tick(3_000_000_000)
        assertEquals(frozen, sink.pose.position.x, .0001f)
        assertEquals(frozenAlpha, sink.alpha, .0001f)
        scheduler.resume(3_000_000_000)
        scheduler.tick(3_050_000_000)
        assertTrue(sink.pose.position.x > frozen)
        assertTrue(sink.alpha < frozenAlpha)
        scheduler.close()
    }

    @Test fun pauseUsesTheLastPresentedStageTimeNotWallClockContinuation() {
        val scheduler = ShellFrameScheduler()
        val control = ShellFrameScheduler()
        val sink = Sink()
        val expected = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        control.bind(target, pose(0f), expected.present)
        scheduler.tick(1)
        control.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f)))))
        control.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(2f)))))
        scheduler.tick(100_000_000)
        control.tick(100_000_000)
        // An arbitrary later wall clock must not advance (and settle) a motion that was never presented.
        scheduler.pause(9_000_000_000)
        scheduler.tick(12_000_000_000)
        scheduler.resume(12_000_000_000)
        scheduler.tick(12_050_000_000)
        control.tick(150_000_000)
        assertEquals(expected.pose.position.x, sink.pose.position.x, .0001f)
        scheduler.close()
        control.close()
    }

    @Test fun opacityHandoffNeverTakesTheDirectWritersPoseOrLease() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        val lease = checkNotNull(scheduler.acquire(target, ShellPoseDriver.DIRECT))
        assertTrue(scheduler.presentDirect(lease, Vector3(1f, .5f, -2f), Quat(), 1.2f, alpha = 0f))
        assertEquals(1f, sink.pose.position.x, .0001f)
        assertEquals(1.2f, sink.pose.scale, .0001f)
        assertEquals(0f, sink.alpha, .0001f)
        // Fading in is an opacity handoff: it re-presents the captured pose, never a desktop goal.
        scheduler.setAlpha(target, 1f)
        assertEquals(1f, sink.alpha, .0001f)
        assertEquals(1f, sink.pose.position.x, .0001f)
        assertEquals(.5f, sink.pose.position.y, .0001f)
        assertEquals(1.2f, sink.pose.scale, .0001f)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(5f), alpha = 0f))))
        scheduler.tick(2_000_000_000)
        assertTrue("the direct writer still owns the target", lease.valid)
        assertSame(lease, scheduler.currentLease(target))
        assertEquals(1f, sink.pose.position.x, .0001f)
        assertEquals(1f, sink.alpha, .0001f)
        lease.close()
        assertNull(scheduler.currentLease(target))
        // Only after the gesture ends may a normal desktop transition move the target.
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(5f)))))
        scheduler.tick(4_000_000_000)
        assertEquals(5f, sink.pose.position.x, .0001f)
        assertEquals(1f, sink.alpha, .0001f)
        scheduler.close()
    }

    @Test fun anAlphaTrackStillSettlesAfterItsDesktopLeaseIsReleased() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(target, pose(0f), sink.present)
        scheduler.tick(1)
        // The pose already sits on its goal, so only the opacity handoff is running.
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(target, pose(0f), alpha = 0f))))
        scheduler.tick(200_000_000)
        val moving = sink.alpha
        assertTrue("opacity is mid-track", moving > 0f && moving < 1f)
        val lease = checkNotNull(scheduler.currentLease(target))
        lease.close()
        assertNull(scheduler.currentLease(target))
        scheduler.tick(300_000_000)
        assertTrue("a released desktop lease must not freeze a running alpha track", sink.alpha < moving)
        assertTrue(sink.alpha > 0f)
        scheduler.tick(3_000_000_000)
        assertEquals(0f, sink.alpha, .0001f)
        assertEquals(0f, sink.pose.position.x, .0001f)
        scheduler.close()
    }

    @Test fun cancelRowMotionReleasesOnlyItsOwnLeasesAndKeepsThePresentedPose() {
        val scheduler = ShellFrameScheduler()
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val first = ShellTargetId.Window(WindowId("cancel-first"))
        val second = ShellTargetId.Window(WindowId("cancel-second"))
        val firstSink = Sink()
        val secondSink = Sink()
        scheduler.bind(first, pose(0f), firstSink.present)
        scheduler.bind(second, pose(0f), secondSink.present)
        scheduler.tick(1)
        val row = ShellWorkspaceId(1)
        val targets = listOf(
            ShellRowTarget(first, viewport.rowTransform(.6).compose(viewport.surface(0.0, 0.0)), 1f),
            ShellRowTarget(second, viewport.rowTransform(.6).compose(viewport.surface(1.2, 0.0)), 1f),
        )
        scheduler.submitRow(row, viewport, 0.0, .6, ShellPose(Vector3.ZERO), targets, reduced = false)
        scheduler.tick(100_000_000)
        val presented = firstSink.pose
        assertTrue(scheduler.rowMoving)
        scheduler.cancelRowMotion(setOf(row))
        assertFalse(scheduler.rowMoving)
        assertEquals(0, scheduler.motionCount)
        assertEquals(presented, firstSink.pose)
        assertNull(scheduler.rowFocus(row))
        // Direct gestures own their targets and are never cleared by a later row attempt.
        val direct = checkNotNull(scheduler.acquire(first, ShellPoseDriver.DIRECT))
        val directSecond = checkNotNull(scheduler.acquire(second, ShellPoseDriver.DIRECT))
        scheduler.submitRow(row, viewport, 0.0, .6, ShellPose(Vector3.ZERO), targets, reduced = false)
        assertTrue(direct.valid)
        assertTrue(directSecond.valid)
        assertFalse(scheduler.rowMoving)
        direct.close()
        directSecond.close()
        scheduler.close()
    }

    @Test fun foldMotionMovesTheWholeBandAndSettlesOnTheTargetFold() {
        val scheduler = ShellFrameScheduler()
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val heights = List(2) { ShellFoldLayout.HEIGHT_M }
        val start = ShellFoldBandState.from(ShellFoldLayout.layout(heights, 0,
            DesktopPreferences().distanceM.toDouble()))!!
        val target = ShellFoldBandState.from(ShellFoldLayout.layout(heights, 1,
            DesktopPreferences().distanceM.toDouble()))!!
        val ids = listOf(ShellTargetId.Window(WindowId("fold-0")),
            ShellTargetId.Window(WindowId("fold-1")))
        val sinks = ids.map { Sink() }
        ids.forEachIndexed { index, id -> scheduler.bind(id, pose(0f), sinks[index].present) }
        scheduler.tick(1)
        val members = ids.mapIndexed { index, id ->
            ShellFoldMember((id as ShellTargetId.Window).id, index, ShellRect(0.0, 0.0, 1.0, .5),
                0.0, 0.0, 0f, 0f, 1f)
        }
        scheduler.submitFold(viewport, ShellPose(Vector3.ZERO), heights, start, target, members, reduced = false)
        scheduler.tick(100_000_000)
        assertTrue(scheduler.motionCount > 0)
        scheduler.tick(3_000_000_000)
        assertEquals(0, scheduler.motionCount)
        val expected = viewport.foldPoint(0.0, 0.0, 0.0, target.folds(heights)[0])
        assertEquals(expected.position.x, sinks[0].pose.position.x, 1e-4f)
        assertEquals(expected.position.y, sinks[0].pose.position.y, 1e-4f)
        assertEquals(expected.position.z, sinks[0].pose.position.z, 1e-4f)
        scheduler.close()
    }

    @Test fun aRigidRowBatchKeepsPairwiseGeometryMidFlight() {
        val scheduler = ShellFrameScheduler()
        val viewport = ShellCurvedViewport(DesktopPreferences())
        val us = listOf(-.8, 0.0, 1.1)
        val ys = listOf(.1, 0.0, -.2)
        val ids = us.indices.map { ShellTargetId.Window(WindowId("rigid-$it")) }
        val sinks = us.indices.map { Sink() }
        val initial = us.mapIndexed { index, u -> viewport.rowTransform(0.0).compose(viewport.surface(u, ys[index])) }
        val target = us.mapIndexed { index, u -> viewport.rowTransform(.7).compose(viewport.surface(u, ys[index])) }
        for (index in ids.indices) scheduler.bind(ids[index], initial[index], sinks[index].present)
        scheduler.tick(1)
        scheduler.submitRow(ShellWorkspaceId(1), viewport, 0.0, .7, ShellPose(Vector3.ZERO),
            ids.indices.map { ShellRowTarget(ids[it], target[it], 1f) }, reduced = false)
        scheduler.tick(100_000_000)
        for (i in ids.indices) for (j in i + 1 until ids.size) {
            val expected = initial[i].relative(initial[j])
            val actual = sinks[i].pose.relative(sinks[j].pose)
            assertEquals(expected.position.x, actual.position.x, 1e-3f)
            assertEquals(expected.position.y, actual.position.y, 1e-3f)
            assertEquals(expected.position.z, actual.position.z, 1e-3f)
            val dot = kotlin.math.abs(expected.rotation.x * actual.rotation.x +
                expected.rotation.y * actual.rotation.y +
                expected.rotation.z * actual.rotation.z +
                expected.rotation.w * actual.rotation.w)
            assertEquals(1f, dot, 1e-3f)
        }
        scheduler.close()
    }
}
