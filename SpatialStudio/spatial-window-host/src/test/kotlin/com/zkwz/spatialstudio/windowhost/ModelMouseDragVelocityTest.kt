package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Source-time release specifications; compile only until runtime testing is explicitly authorized. */
class ModelMouseDragVelocityTest {
    private val viewer=Vector3.ZERO
    private val center=Vector3(0f,0f,-2f)
    private val point=Vector3(.2f,0f,-2f)

    @Test fun changingOnlyTheSurfaceUnderTheMouseDoesNotPushTheWindowOrStartAThrow() {
        val display=ModelSpatialDrag(center,center,1f)
        val input=ModelMouseDragInput(display,center,0)
        for ((i, depth) in listOf(12f,.3f,8f).withIndex()) {
            assertTrue(input.record(Vector3(0f,0f,-depth),10L*(i+1),false,1f,.01f) {viewer})
            input.present(viewer,1f,.01f)
            assertEquals(center,display.position)
        }
        assertEquals(Vector3.ZERO,input.releaseVelocity())
        // Changing the direction still moves the window; its new hit may be far behind it.
        input.record(Vector3(4f,0f,-8f),40L,false,1f,.01f) {viewer}
        input.present(viewer,1f,.01f)
        assertTrue(display.position.x>0f)
        assertEquals(2f,display.inputPoint.length(),.00001f)
        assertTrue(input.releaseVelocity().x>0f)
    }

    @Test fun leaningTowardsAMouseGripDoesNotMoveItBackToItsOldEyeDistance() {
        val display=ModelSpatialDrag(center,center,1f)
        val input=ModelMouseDragInput(display,center,0)
        val eye=Vector3(0f,0f,-.4f)
        input.record(Vector3(0f,0f,-9f),10,false,1f,.01f) {eye}
        input.present(eye,1f,.01f)
        assertEquals(center.z,display.position.z,.00001f)
        assertEquals(1.6f,(display.inputPoint-eye).length(),.00001f)
    }

    @Test fun extraDisplayCatchupCannotEraseTheMeasuredThrow() {
        val input=ModelMouseDragVelocity(ModelSpatialDrag(center,center,1f),100L)
        input.sample(point,viewer,1f,120L)
        val velocity=input.releaseVelocity()
        assertTrue(velocity.x>2f)
        for(extraFrames in listOf(0,1,4,40)) {
            val display=ModelSpatialDrag(center,center,1f)
            display.point(point,viewer,1f,1f/90f)
            repeat(extraFrames) {display.point(point,viewer,1f,1f/90f)}
            val stoppedAt=display.position.x
            display.release(velocity);display.tick(1f/90f,viewer)
            assertFalse(display.settled)
            assertTrue(display.position.x>stoppedAt)
        }
    }

    @Test fun callbackLatencyDoesNotBrakeTheLastCompleteMove() {
        val display=ModelSpatialDrag(center,center,1f)
        val input=ModelMouseDragVelocity(display,100L)
        input.sample(point,viewer,1f,120L)
        val velocity=input.releaseVelocity()
        assertEquals(300L,input.sampleAgeMillis(420L))
        display.release(input.releaseVelocity())
        assertFalse(display.settled)
        assertEquals(velocity.x,display.speedMetersPerSecond,.1f)
    }

    @Test fun duplicateAndOlderTransportPacketsDoNotChangeTheVelocity() {
        val input=ModelMouseDragVelocity(ModelSpatialDrag(center,center,1f),100L)
        input.sample(point,viewer,1f,120L)
        val velocity=input.releaseVelocity()
        repeat(5) {input.sample(point,viewer,1f,120L)}
        input.sample(Vector3(-1f,0f,-2f),viewer,1f,119L)
        assertEquals(velocity,input.releaseVelocity())
    }

    @Test fun displayFollowProgressDoesNotResampleStoredNativeVelocity() {
        val input=ModelMouseDragVelocity(ModelSpatialDrag(center,center,1f),100L)
        input.sample(point,viewer,1f,120L)
        val velocity=input.releaseVelocity()
        for(weight in listOf(0f,.05f,.15f,.3f)) {
            val display=ModelSpatialDrag(center,center,1f)
            display.point(point,viewer,1f,1f/90f,weight)
            display.release(velocity)
            val previous=display.position.x
            display.tick(1f/90f,viewer)
            assertEquals(velocity.x/90f,display.position.x-previous,.00001f)
        }
    }

    @Test fun actualStationaryPacketsStillSettleTheNativeInputConsumer() {
        val display=ModelSpatialDrag(center,center,1f)
        val input=ModelMouseDragVelocity(display,100L)
        input.sample(point,viewer,1f,120L)
        repeat(40) {
            display.point(point,viewer,1f,.01f)
            input.sample(point,viewer,1f,130L+it*10,.01f)
        }
        display.release(input.releaseVelocity())
        assertTrue(display.settled)
    }

    @Test fun aRealReversalChangesTheThrowDirection() {
        val input=ModelMouseDragVelocity(ModelSpatialDrag(center,center,1f),100L)
        input.sample(point,viewer,1f,120L)
        input.sample(Vector3(-.4f,0f,-2f),viewer,1f,140L)
        assertTrue(input.releaseVelocity().x<0f)
    }

    @Test fun wheelDepthDoesNotReapplyThePreWheelThrow() {
        val input=ModelMouseDragVelocity(ModelSpatialDrag(center,center,1f),100L)
        input.sample(point,viewer,1f,120L)
        input.reset(125L)
        assertEquals(Vector3.ZERO,input.releaseVelocity())
    }

    @Test fun reversingAfterDisplayCatchupUsesTheVisiblePositionRatherThanAnOlderFilter() {
        val display=ModelSpatialDrag(center,center,1f)
        val input=ModelMouseDragVelocity(display,100L)
        val far=Vector3(1f,0f,-2f)
        input.sample(far,viewer,1f,120L,1f/90f)
        repeat(6) {display.point(far,viewer,1f,1f/90f)}
        input.sample(Vector3(.6f,0f,-2f),viewer,1f,190L,1f/90f)
        assertTrue(input.releaseVelocity().x<0f)
    }

    @Test fun differentPositionsInTheSameMillisecondReplaceTheEndpointWithoutReusingAnOldDirection() {
        val display=ModelSpatialDrag(center,center,1f)
        val input=ModelMouseDragVelocity(display,100L)
        input.sample(point,viewer,1f,120L,.02f)
        input.sample(Vector3(-.2f,0f,-2f),viewer,1f,120L,.001f)
        val reversed=input.releaseVelocity()
        assertTrue(reversed.x<0f)
        assertTrue(kotlin.math.abs(reversed.x)<4f)
    }

    @Test fun nativeReleaseLimitsSpeedOnceAndPreservesDirection() {
        val display=ModelSpatialDrag(center,center,1f)
        display.release(Vector3(30f,0f,0f))
        assertEquals(20f,display.speedMetersPerSecond,0f)
        assertEquals(ModelSpatialDrag.StopReason.NONE,display.stopReason)
        display.tick(.01f,viewer)
        assertEquals(.2f,display.position.x,.00001f)
        assertEquals(18f,display.speedMetersPerSecond,.00001f)
    }

    @Test fun numericallyStoppedFollowIsRecognizedAwayFromTheOrigin() {
        val start=Vector3(4f,1f,-2f)
        val display=ModelSpatialDrag(start,start,1f)
        repeat(100) {display.point(Vector3(4.2f,1f,-2f),viewer,1f,1f/90f)}
        assertTrue(display.followSettled)
    }
}
