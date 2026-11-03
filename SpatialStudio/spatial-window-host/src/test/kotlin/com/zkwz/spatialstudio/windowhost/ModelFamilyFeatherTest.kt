package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Compile-only specifications while execution of tests is not authorized. */
class ModelFamilyFeatherTest {
    @Test fun featherRequestsFollowFramesAndRetainThirtyFrameTail() {
        val cadence=ModelFeatherCadence()
        repeat(30) {assertTrue(cadence.frame(1))}
        assertFalse(cadence.frame(1))
        assertTrue(cadence.frame(2))
        repeat(29) {assertTrue(cadence.frame(2))}
        assertFalse(cadence.frame(2))
    }
    @Test fun mouseDistanceLimitsClampOldPlacementsAndExplicitScroll() {
        val mouse=ModelMouseOrbit(Vector3(0f,0f,-11f),Vector3(0f,0f,-1f),Vector3.ZERO)
        assertEquals(8f,mouse.radius,0f)
        mouse.depth(100f);assertEquals(8f,mouse.radius,0f)
        mouse.depth(-100f);assertEquals(.45f,mouse.radius,0f)
    }
    @Test fun priorityRemainsUntilAnotherExplicitPromotion() {
        val order=ModelFamilyPriority()
        order.promote("A");order.promote("B")
        assertEquals(listOf("A","B"),order.snapshot())
        val revision=order.revision
        assertFalse(order.promote("B"));assertEquals(revision,order.revision)
        order.promote("A")
        assertEquals(listOf("B","A"),order.snapshot())
        order.remove("B");assertEquals(listOf("A"),order.snapshot())
    }
    @Test fun coplanarMembersUseTheSamePerspectiveSample() {
        val eye=Vector3(0f,1.6f,0f)
        val frame=ModelContourFrame(eye,Vector3(0f,1.6f,-2f))
        val body=frame.matrix(Vector3(-1f,2.1f,-2f),Vector3(2f,0f,0f),Vector3(0f,-1f,0f))
        val attached=frame.matrix(Vector3(0f,1.6f,-2f),Vector3(1f,0f,0f),Vector3(0f,-.5f,0f))
        fun sample(m: List<Float>,u: Float,v: Float): Pair<Float,Float> {
            val d=m[6]*u+m[7]*v+m[8]
            return (m[0]*u+m[1]*v+m[2])/d to (m[3]*u+m[4]*v+m[5])/d
        }
        val a=sample(body,.75f,.75f);val b=sample(attached,.5f,.5f)
        assertEquals(a.first,b.first,.00001f);assertEquals(a.second,b.second,.00001f)
    }
    @Test fun perspectiveSamplesStayAlignedAcrossDifferentDepthPlanes() {
        val eye=Vector3.ZERO;val frame=ModelContourFrame(eye,Vector3(0f,0f,-2f))
        val near=frame.project(Vector3(.2f,.1f,-1f))!!
        val far=frame.project(Vector3(.8f,.4f,-4f))!!
        assertEquals(near.first,far.first,.0001f);assertEquals(near.second,far.second,.0001f)
    }
    @Test fun handleAndCornersHaveTheirActualContoursInsteadOfSquareHoles() {
        assertTrue(ModelContours.handle.single().size>=16)
        val handle=ModelContours.handle.single()
        assertTrue(handle.none {it.first==0f && it.second==0f})
        assertTrue(ModelContours.corner(-1).size>1)
        assertEquals(ModelContours.corner(-1).size,ModelContours.corner(1).size)
    }
    @Test fun oneHandPushCanReachEightMetersWithoutAffectingMouseRadius() {
        val eye=Vector3(0f,1.6f,0f)
        val hand=Vector3(0f,1.6f,-.5f)
        val model=ModelHandOrbit(Vector3(0f,1.6f,-2.2f),hand,eye,0)
        val target=model.move(Vector3(0f,1.6f,-1f),eye,200_000_000)
        assertEquals(8f,model.radius,.0001f)
        assertEquals(-8f,target.z,.0001f)
        val mouse=ModelMouseOrbit(Vector3(0f,1.6f,-2.2f),hand,eye)
        mouse.point(Vector3(.8f,1.6f,-.5f));mouse.move(Vector3.ZERO,eye)
        assertEquals(2.2f,mouse.radius,.0001f)
    }
    @Test fun reverseHandMotionPullsBackAndCannotCrossTheHand() {
        val eye=Vector3(0f,1.6f,0f)
        val model=ModelHandOrbit(Vector3(0f,1.6f,-8f),Vector3(0f,1.6f,-1f),eye,0)
        model.move(Vector3(0f,1.6f,-.5f),eye,200_000_000)
        assertEquals(.5f,model.radius,.0001f)
        assertTrue(ModelHandOrbit.distanceGain(10f)>ModelHandOrbit.distanceGain(2f))
        assertTrue(ModelHandOrbit.speedGain(0f)>1.88f)
        assertTrue(ModelHandOrbit.speedGain(10f)<=2f)
    }
}
