package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

/** Consumer-visible reduced motion on the single Stage scheduler, never a direct pose bypass. */
class ShellReducedMotionTest {
    private val window = ShellTargetId.Window(WindowId("reduced-window"))
    private val region = ShellTargetId.Region(ShellRegionId(7))
    private fun pose(x: Float) = ShellPose(Vector3(x, 0f, 0f))

    private class Sink {
        var pose = ShellPose(Vector3.ZERO)
        var alpha = 1f
        val present: (Vector3, Quat, Float, Float) -> Unit = { p, q, s, a -> pose = ShellPose(p, q, s); alpha = a }
    }

    @Test fun revealOnTheSchedulerSurvivesDirectDraggingAndRelease() {
        val scheduler=ShellFrameScheduler()
        val sink=Sink()
        scheduler.bind(window,pose(0f),sink.present)
        scheduler.setAlpha(window,0f)
        scheduler.setAlpha(window,1f)
        val lease=requireNotNull(scheduler.acquire(window,ShellPoseDriver.DIRECT))
        assertTrue(scheduler.presentDirect(lease,Vector3(1f,0f,0f),Quat(),1f))
        assertEquals(1f,sink.alpha,0f)
        scheduler.tick(10_000_000L)
        assertEquals(1f,sink.alpha,0f)
        lease.close()
        assertEquals(1f,sink.alpha,0f)
        scheduler.setAlpha(window,0f)
        val recall=requireNotNull(scheduler.acquire(window,ShellPoseDriver.DESKTOP))
        assertTrue(scheduler.presentDirect(recall,Vector3(2f,0f,0f),Quat(),1f))
        assertEquals(0f,sink.alpha,0f)
        recall.close()
        scheduler.setAlpha(window,1f)
        assertEquals(1f,sink.alpha,0f)
        scheduler.close()
    }

    @Test fun reducingMotionCompletesRunningDesktopTracksForWindowsAndRegions() {
        val scheduler = ShellFrameScheduler()
        val windowSink = Sink()
        val regionSink = Sink()
        scheduler.bind(window, pose(0f), windowSink.present)
        scheduler.bind(region, pose(0f), regionSink.present)
        scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(
            ShellTransitionTarget(window, pose(4f), alpha = .5f),
            ShellTransitionTarget(region, pose(-3f), alpha = .5f))))
        scheduler.tick(100_000_000)
        assertTrue(windowSink.pose.position.x > 0f && windowSink.pose.position.x < 4f)
        assertTrue(regionSink.pose.position.x < 0f && regionSink.pose.position.x > -3f)
        assertTrue(windowSink.alpha > .5f && windowSink.alpha < 1f)
        assertEquals(2, scheduler.motionCount)
        val middleWindow = windowSink.pose.position.x
        val middleRegion = regionSink.pose.position.x
        val middleAlpha = windowSink.alpha

        scheduler.configureMotion(true)
        assertEquals("the preference is applied by the frame, not in place", middleWindow, windowSink.pose.position.x, 0f)
        assertEquals(middleRegion, regionSink.pose.position.x, 0f)
        assertEquals(middleAlpha, windowSink.alpha, 0f)

        scheduler.tick(110_000_000)
        assertEquals(4f, windowSink.pose.position.x, .0001f)
        assertEquals(-3f, regionSink.pose.position.x, .0001f)
        assertEquals(.5f, windowSink.alpha, .0001f)
        assertEquals(.5f, regionSink.alpha, .0001f)
        assertEquals(0, scheduler.motionCount)
        scheduler.close()
    }

    @Test fun directCaptureKeepsItsPoseAndLeaseWhileOpacityCompletes() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(window, pose(0f), sink.present)
        scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(window, pose(0f), alpha = 0f))))
        scheduler.tick(150_000_000)
        assertTrue(sink.alpha > 0f && sink.alpha < 1f)

        val direct = checkNotNull(scheduler.acquire(window, ShellPoseDriver.DIRECT))
        assertTrue(scheduler.presentDirect(direct, Vector3(1f, .5f, -2f), Quat(), 1.2f))
        val capturedAlpha = sink.alpha
        scheduler.configureMotion(true)
        assertSame("reduced motion never takes the captured writer's lease", direct, scheduler.currentLease(window))
        assertTrue(direct.valid)
        assertEquals(1f, sink.pose.position.x, 0f)
        assertEquals(capturedAlpha, sink.alpha, 0f)

        scheduler.tick(200_000_000)
        assertEquals("no desktop goal may replace the captured pose", 1f, sink.pose.position.x, .0001f)
        assertEquals(.5f, sink.pose.position.y, .0001f)
        assertEquals(-2f, sink.pose.position.z, .0001f)
        assertEquals(1.2f, sink.pose.scale, .0001f)
        assertEquals("the desktop opacity handoff completes", 0f, sink.alpha, .0001f)
        assertTrue(direct.valid)
        assertSame(direct, scheduler.currentLease(window))
        scheduler.close()
    }

    @Test fun restoredMotionDoesNotReplayCompletedTracksAndFutureTargetsAnimate() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(window, pose(0f), sink.present)
        scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(window, pose(2f)))))
        scheduler.configureMotion(true)
        scheduler.tick(50_000_000)
        assertEquals(2f, sink.pose.position.x, .0001f)

        scheduler.configureMotion(false)
        scheduler.tick(500_000_000)
        assertEquals("a completed track stays at rest", 2f, sink.pose.position.x, .0001f)
        assertEquals(0, scheduler.motionCount)

        // The Stage preference wins over a batch flag carried by an older plan.
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(window, pose(5f))), reducedMotion = true))
        scheduler.tick(600_000_000)
        val moving = sink.pose.position.x
        assertTrue("a new target animates again", moving > 2f && moving < 5f)
        assertTrue(scheduler.moving(window))
        scheduler.tick(4_000_000_000)
        assertEquals(5f, sink.pose.position.x, .0001f)
        assertEquals(0, scheduler.motionCount)
        scheduler.close()
    }

    @Test fun reducedMotionStillWaitsForTheFirstRealFrame() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(window, pose(0f), sink.present)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(window, pose(2f), alpha = 0f))))
        scheduler.configureMotion(true)
        assertEquals("a queued batch presents nothing before a real Stage frame", 0f, sink.pose.position.x, 0f)
        assertEquals(1f, sink.alpha, 0f)

        scheduler.tick(1_000_000_000)
        assertEquals(2f, sink.pose.position.x, .0001f)
        assertEquals(0f, sink.alpha, .0001f)
        assertEquals(0, scheduler.motionCount)
        scheduler.close()
    }

    @Test fun configuringWhilePausedFinishesOnTheResumedFrame() {
        val scheduler = ShellFrameScheduler()
        val sink = Sink()
        scheduler.bind(window, pose(0f), sink.present)
        scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(window, pose(3f)))))
        scheduler.tick(100_000_000)
        val middle = sink.pose.position.x
        assertTrue(middle > 0f && middle < 3f)

        scheduler.pause(100_000_000)
        scheduler.configureMotion(true)
        assertEquals(middle, sink.pose.position.x, 0f)
        scheduler.tick(5_000_000_000)
        assertEquals(middle, sink.pose.position.x, 0f)

        scheduler.resume(5_000_000_000)
        scheduler.tick(5_050_000_000)
        assertEquals(3f, sink.pose.position.x, .0001f)
        assertEquals(0, scheduler.motionCount)
        scheduler.close()
    }
}
