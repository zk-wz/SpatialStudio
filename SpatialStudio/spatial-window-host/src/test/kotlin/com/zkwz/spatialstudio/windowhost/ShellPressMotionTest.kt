package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

/** Compile-only interaction/scheduler specifications; no runtime test execution is authorized. */
class ShellPressMotionTest {
    private val a=ShellTargetId.Window(WindowId("press-a"))
    private val b=ShellTargetId.Window(WindowId("press-b"))
    private fun pose(x: Float)=ShellPose(Vector3(x,0f,0f))
    private fun contact()=ShellInteraction.Capture(ShellInputOwner.WINDOW_FRAME,(b as ShellTargetId.Window).id,7L)
    private class Sink {
        var pose=ShellPose(Vector3.ZERO)
        var alpha=1f
        val present: (Vector3,Quat,Float,Float)->Unit={p,q,s,alpha ->pose=ShellPose(p,q,s);this.alpha=alpha}
    }

    @Test fun startingStillConsumesThePressBeforeItsFirstPreviewAndHeldPacketsNeverFreezeThatPreview() {
        val scheduler=ShellFrameScheduler()
        val sink=Sink()
        scheduler.bind(a,pose(0f),sink.present)
        scheduler.configureMotion(false)
        scheduler.tick(1)
        val press=ShellPressMotion(scheduler)
        val capture=contact()
        var snapshots=0
        press.begin(capture,false) {snapshots++;emptyList()}
        // The candidate is submitted once, just like an unchanged Center candidate during a drag.
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(a,pose(-2f)))))
        var previous=0f
        for(frame in 1..20) {
            press.begin(capture,false) {
                snapshots++
                listOf(ShellTransitionTarget(a,scheduler.presented(a)!!))
            }
            scheduler.tick(frame*20_000_000L)
            assertTrue("A must keep giving way while B is still held",sink.pose.position.x<previous)
            previous=sink.pose.position.x
        }
        assertEquals(1,snapshots)
        scheduler.tick(3_000_000_000L)
        assertEquals(-2f,sink.pose.position.x,0f)
        scheduler.close()
    }

    @Test fun anExistingNavigationStopsExactlyDespiteNormalMotionPreferenceAndKeepsTheAlphaChannel() {
        val scheduler=ShellFrameScheduler()
        val sink=Sink();val grabbed=Sink()
        scheduler.bind(a,pose(0f),sink.present);scheduler.bind(b,pose(0f),grabbed.present)
        scheduler.configureMotion(false);scheduler.tick(1)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(a,pose(2f)))))
        scheduler.tick(100_000_000)
        val held=sink.pose
        val direct=scheduler.acquire(b,ShellPoseDriver.DIRECT)!!
        scheduler.presentDirect(direct,Vector3(4f,0f,0f),Quat(),1f)
        val press=ShellPressMotion(scheduler)
        val capture=contact()
        press.begin(capture,false) {listOf(ShellTransitionTarget(a,held,0f),ShellTransitionTarget(b,pose(9f)))}
        assertEquals(held,sink.pose)
        assertEquals(1f,sink.alpha,0f)
        scheduler.tick(200_000_000)
        assertEquals(held,sink.pose)
        assertTrue(sink.alpha>0f && sink.alpha<1f)
        assertTrue(direct.valid)
        assertEquals(4f,grabbed.pose.position.x,0f)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(a,pose(-2f)))))
        repeat(12) {frame ->
            press.begin(capture,false) {error("a held packet must not stop the newly started preview")}
            scheduler.tick(220_000_000L+frame*20_000_000L)
        }
        assertTrue(sink.pose.position.x<held.position.x)
        direct.close();scheduler.close()
    }

    @Test fun releaseAndImmediateRepressWithTheSamePointerStillFreezesTheNewContactOnce() {
        val scheduler=ShellFrameScheduler()
        val sink=Sink()
        scheduler.bind(a,pose(0f),sink.present);scheduler.configureMotion(false);scheduler.tick(1)
        val press=ShellPressMotion(scheduler)
        val first=contact()
        press.begin(first,false) {emptyList()}
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(a,pose(-2f)))))
        scheduler.tick(100_000_000)
        val held=sink.pose
        val next=first.copy()
        assertEquals(first,next)
        assertNotSame(first,next)
        // No idle frame/reset is needed between two actual captures of the same pointer.
        press.begin(next,false) {listOf(ShellTransitionTarget(a,held))}
        scheduler.tick(200_000_000)
        assertEquals(held,sink.pose)
        scheduler.submit(ShellTransitionBatch(listOf(ShellTransitionTarget(a,pose(2f)))))
        press.begin(next,false) {error("the new capture is already consumed")}
        scheduler.tick(400_000_000)
        assertTrue(sink.pose.position.x>held.position.x)
        scheduler.close()
    }
}
