package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.sqrt
import org.junit.Assert.*
import org.junit.Test

class ModelSpatialDragBoundaryTest {
    private val eye=Vector3.ZERO
    private fun radius(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)
    private fun inside(v: Vector3) {
        assertTrue(radius(v)<=ModelWindowLimits.MAX_DISTANCE_M+.00001f)
        assertTrue(radius(v)>=ModelWindowLimits.MIN_DISTANCE_M-.00001f)
    }

    @Test fun tangentialThrowAtTheOuterBoundarySlidesUntilNaturalDecay() {
        val start=Vector3(0f,0f,-ModelWindowLimits.MAX_DISTANCE_M)
        val motion=ModelSpatialDrag(start,start,1f)
        motion.release(Vector3(6f,0f,0f));motion.tick(1f/72f,eye)
        assertTrue(motion.position.x>0f)
        assertFalse(motion.settled)
        assertEquals(1,motion.lastBoundarySide)
        repeat(90) {motion.tick(1f/72f,eye);inside(motion.position)}
        assertTrue(motion.settled)
        assertEquals(ModelSpatialDrag.StopReason.DECAYED,motion.stopReason)
    }

    @Test fun obliqueOuterCollisionKeepsItsLateralMotion() {
        val start=Vector3(0f,0f,-ModelWindowLimits.MAX_DISTANCE_M+.01f)
        val motion=ModelSpatialDrag(start,start,1f)
        motion.release(Vector3(6f,0f,-4f));motion.tick(.016f,eye)
        inside(motion.position)
        assertTrue(motion.position.x>0f)
        assertTrue(motion.speedMetersPerSecond>0f)
        assertFalse(motion.settled)
        assertEquals(1,motion.lastBoundarySide)
    }

    @Test fun purelyRadialOutwardMotionStopsAtTheHardLimit() {
        val start=Vector3(0f,0f,-ModelWindowLimits.MAX_DISTANCE_M)
        val motion=ModelSpatialDrag(start,start,1f)
        motion.release(Vector3(0f,0f,-6f));motion.tick(.016f,eye)
        assertEquals(start,motion.position)
        assertTrue(motion.settled)
        assertEquals(ModelSpatialDrag.StopReason.BOUNDARY,motion.stopReason)
    }

    @Test fun innerCollisionKeepsTheLateralComponent() {
        val start=Vector3(0f,0f,-.46f)
        val motion=ModelSpatialDrag(start,start,1f)
        motion.release(Vector3(3f,0f,6f));motion.tick(.015f,eye)
        inside(motion.position)
        assertTrue(motion.position.x>0f)
        assertFalse(motion.settled)
        assertEquals(-1,motion.lastBoundarySide)
    }

    @Test fun boundaryContactDoesNotReapplyTheReleaseSpeedThreshold() {
        val start=Vector3(0f,0f,-ModelWindowLimits.MAX_DISTANCE_M)
        val motion=ModelSpatialDrag(start,start,1f)
        motion.release(Vector3(1f,0f,-8f));motion.tick(.015f,eye)
        assertTrue(motion.speedMetersPerSecond<2f)
        assertTrue(motion.speedMetersPerSecond>.01f)
        assertFalse(motion.settled)
    }

    @Test fun repeatedGrabsOnTheBoundaryDoNotTurnLateralThrowsIntoStops() {
        var start=Vector3(0f,0f,-ModelWindowLimits.MAX_DISTANCE_M)
        repeat(6) {
            val motion=ModelSpatialDrag(start,start,1f)
            motion.release(Vector3(4f,0f,0f));motion.tick(.014f,eye)
            inside(motion.position)
            assertFalse(motion.settled)
            assertTrue(motion.position.x>start.x)
            start=motion.position
        }
    }

    @Test fun unconstrainedMotionRetainsNativeIntegrationAndFrameDecay() {
        val start=Vector3(0f,0f,-2f)
        val motion=ModelSpatialDrag(start,start,1f)
        motion.release(Vector3(3f,0f,0f));motion.tick(.02f,eye)
        assertEquals(.06f,motion.position.x,.00001f)
        assertEquals(2.7f,motion.speedMetersPerSecond,.00001f)
        assertEquals(0,motion.boundaryContacts)
    }
}
