package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Compile-only specifications while execution of tests is not authorized. */
class ModelFamilyFeatherTest {
    @Test fun pinnedWindowsStayAboveOrdinaryWindowsAndFollowTheirOwnFocusOrder() {
        val order=ModelFamilyPriority()
        order.promote("A");order.promote("B");order.promote("C")
        order.setPinned("A",true);order.setPinned("B",true)
        assertEquals(listOf("C","A","B"),order.snapshot())
        order.promote("D");order.promote("C")
        assertEquals(listOf("D","C","A","B"),order.snapshot())
        order.promote("A")
        assertEquals(listOf("D","C","B","A"),order.snapshot())
        order.setPinned("A",false)
        assertEquals(listOf("D","C","A","B"),order.snapshot())
        order.remove("B")
        assertFalse(order.isPinned("B"))
        assertEquals(listOf("D","C","A"),order.snapshot())
    }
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
    @Test fun runtimeTrajectoryDoesNotChangeMouseRadius() {
        val eye=Vector3(0f,1.6f,0f)
        val grab=Vector3(0f,1.6f,-2.2f)
        val model=ModelSpatialDrag(grab,grab,1f)
        repeat(20) {model.move(Vector3(0f,0f,-1f),eye,1f,1f/90f)}
        assertTrue(kotlin.math.abs(model.position.z)<=8f)
        val mouse=ModelMouseOrbit(grab,grab,eye)
        mouse.point(Vector3(.8f,1.6f,-.5f));mouse.move(Vector3.ZERO,eye)
        assertEquals(2.2f,mouse.radius,.0001f)
    }
}
