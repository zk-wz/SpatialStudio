package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Specifications compiled for handoff; execution requires current-session authorization. */
class ModelSpatialDragTest {
    private val viewer=Vector3.ZERO
    private val center=Vector3(0f,0f,-2f)
    @Test fun grabbingBelowTheCenterPreservesThePlanarAnchor() {
        val grab=Vector3(0f,-.5f,-2f)
        val model=ModelSpatialDrag(center,grab,1f)
        model.move(Vector3.ZERO,viewer,1f,1f/90f)
        assertEquals(center,model.position)
        model.move(Vector3.ZERO,viewer,2f,1f/90f)
        assertEquals(.5f,model.position.y,.00001f)
    }
    @Test fun slowReleaseStopsAtTheDisplayedPositionWithoutCatchingAnOldTarget() {
        val model=ModelSpatialDrag(center,center,1f)
        model.move(Vector3(.01f,0f,0f),viewer,1f,1f/90f)
        val releasedAt=model.position
        model.release()
        repeat(120) {model.tick(1f/90f,viewer)}
        assertTrue(model.settled)
        assertEquals(releasedAt,model.position)
    }
    @Test fun fastReleaseMovesBeyondTheLastInputAndNeverReturns() {
        val model=ModelSpatialDrag(center,center,1f)
        model.move(Vector3(.2f,0f,0f),viewer,1f,1f/90f)
        val releasedAt=model.position.x
        model.release()
        var previous=releasedAt
        repeat(120) {
            model.tick(1f/90f,viewer)
            assertTrue(model.position.x>=previous)
            previous=model.position.x
        }
        assertTrue(previous>releasedAt)
        assertTrue(model.settled)
    }
    @Test fun cancellationDoesNotTurnIntoAThrow() {
        val model=ModelSpatialDrag(center,center,1f)
        model.move(Vector3(.2f,0f,0f),viewer,1f,1f/90f)
        val stoppedAt=model.position
        model.cancel();model.release();model.tick(1f,viewer)
        assertTrue(model.settled)
        assertEquals(stoppedAt,model.position)
    }
    @Test fun stageDepthIsReplacedRatherThanMultipliedAgain() {
        val pivot=Vector3.ZERO
        val sample=ModelSpatialDepth.Sample(Vector3(0f,0f,-.5f),pivot)
        val depth=ModelSpatialDepth(center,sample)
        assertEquals(center,depth.map(Vector3(0f,0f,-7f),sample,1f/90f))
    }
    @Test fun sphericalDepthRespondsToPhysicalPushWithoutSdkDepth() {
        val sample=ModelSpatialDepth.Sample(Vector3(0f,0f,-.5f),Vector3.ZERO)
        val depth=ModelSpatialDepth(center,sample)
        val pushed=depth.map(center,sample.copy(hand=Vector3(0f,0f,-.7f)),1f/90f)
        assertTrue(pushed.z<center.z)
        assertEquals(9f,ModelSpatialDepth.distanceGain(2f),.00001f)
        assertTrue(ModelSpatialDepth.speedGain(0f)>1.88f)
        assertTrue(ModelSpatialDepth.speedGain(10f)<=2f)
    }
    @Test fun reacquiringHandDoesNotIntegrateTheTrackingGap() {
        val sample=ModelSpatialDepth.Sample(Vector3(0f,0f,-.5f),Vector3.ZERO)
        val depth=ModelSpatialDepth(center,sample)
        val held=depth.map(center,null,1f/90f)
        val resumed=depth.map(center,sample.copy(hand=Vector3(0f,0f,-1f)),1f/90f)
        assertEquals(held,resumed)
    }
    @Test fun absoluteMouseSamplesDoNotAccumulateTheFirstPacketTwice() {
        val model=ModelSpatialDrag(center,center,1f)
        model.point(center,viewer,1f,1f/90f)
        assertEquals(center,model.position)
        val point=Vector3(.2f,0f,-2f)
        model.point(point,viewer,1f,1f/90f)
        assertEquals(point,model.inputPoint)
        model.point(point,viewer,1f,1f/90f)
        assertEquals(point,model.inputPoint)
    }
    @Test fun stationaryMousePacketsSlowTheReleaseWithoutInventingNewPointerMotion() {
        val model=ModelSpatialDrag(center,center,1f)
        val point=Vector3(.2f,0f,-2f)
        model.point(point,viewer,1f,1f/90f)
        repeat(40) {model.point(point,viewer,1f,1f/90f)}
        val stopped=model.position
        model.release();model.tick(1f/90f,viewer)
        assertTrue(model.settled)
        assertEquals(stopped,model.position)
    }
    @Test fun ordinaryHeightIsUprightAndYawFacesTheViewer() {
        val forward=Vector3(0f,0f,-1f);val up=Vector3(0f,1f,0f)
        val flat=ModelSpatialDrag.facing(Vector3(0f,.1f,-2f),viewer,forward,up)!!
        assertEquals(1f,flat.rotateVector(up).y,.00001f)
        val side=ModelSpatialDrag.facing(Vector3(2f,0f,0f),viewer,forward,up)!!
        assertEquals(-1f,side.rotateVector(Vector3(0f,0f,1f)).x,.00001f)
    }
}
