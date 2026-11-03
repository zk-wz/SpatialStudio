package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ModelDragMotionTest {
    private val frame=16_666_667L
    private fun moving(): Pair<ModelDragMotion,Long> {
        val motion=ModelDragMotion(Vector3.ZERO,Quat(),0L)
        var time=0L
        repeat(30) {time+=frame;motion.move(Vector3(.03f,0f,0f),time);motion.tick(time)}
        return motion to time
    }
    @Test fun movingKeepsTheExistingFollowResponse() {
        val (motion,_)=moving()
        assertTrue(motion.position.x<motion.targetPosition.x)
        assertTrue(motion.targetPosition.x-motion.position.x<.15f)
        assertEquals(0f,motion.position.y,0f)
    }
    @Test fun suddenStopContinuesWithoutCrossingOrReturning() {
        val (motion,start)=moving()
        val target=motion.targetPosition.x
        val initial=motion.position.x
        var previous=initial
        repeat(120) {
            motion.tick(start+(it+1)*frame)
            assertTrue("A stopped window must never reverse",motion.position.x>=previous)
            assertTrue("No spring overshoot",motion.position.x<=target+.000001f)
            previous=motion.position.x
        }
        assertTrue(previous>initial)
        assertEquals(target,motion.position.x,.0001f)
        assertTrue(motion.settled)
    }
    @Test fun releaseDoesNotDiscardDisplayVelocity() {
        val (motion,start)=moving()
        val before=motion.position.x
        motion.release();motion.tick(start+frame)
        assertTrue(motion.position.x>before)
        repeat(120) {motion.tick(start+(it+2)*frame)}
        assertEquals(motion.targetPosition.x,motion.position.x,.0001f)
        assertTrue(motion.settled)
    }
    @Test fun aNewMovementAfterSettlingResumesTracking() {
        val (motion,start)=moving()
        repeat(120) {motion.tick(start+(it+1)*frame)}
        val before=motion.position.x
        val next=start+121*frame
        motion.move(Vector3(.03f,0f,0f),next);motion.tick(next)
        assertFalse(motion.settled)
        assertTrue(motion.position.x>before)
    }
}
