package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ShellCanopyOutlineMotionTest {
    private val origin=ShellCanopyOutline(ShellPose(Vector3.ZERO),DesktopPreferences(),ShellCanopyMember(WindowId("outline"),0.0,0.0,14.0,10.0))
    @Test fun referenceFrameEasesBetweenIntegerGoalsAndReversesFromItsPresentedPosition() {
        val motion=ShellCanopyOutlineMotion()
        motion.target(origin,1,false)
        val next=origin.copy(member=origin.member.copy(x=6.0))
        motion.target(next,1,false)
        val first=motion.sample(50_000_001)!!.member.x
        assertTrue(first>0 && first<6)
        motion.target(origin,50_000_001,false)
        assertEquals(first,motion.sample(50_000_001)!!.member.x,0.0)
        assertEquals(0.0,motion.sample(2_000_000_001)!!.member.x,1e-5)
    }
    @Test fun releaseClearsPendingMovementImmediatelyAndReducedMotionStillFinishesMovement() {
        val motion=ShellCanopyOutlineMotion()
        motion.target(origin,1,false)
        motion.target(origin.copy(member=origin.member.copy(x=5.0)),1,false)
        motion.target(null,10_000_001,false)
        assertNull(motion.sample(10_000_001))
        assertNull(motion.sample(50_000_001))
        assertNull(motion.sample(2_000_000_001))
        motion.target(origin,2_000_000_001,false)
        motion.target(origin.copy(member=origin.member.copy(x=5.0)),2_000_000_001,true)
        assertEquals(5.0,motion.sample(2_000_000_001)!!.member.x,0.0)
    }
}
