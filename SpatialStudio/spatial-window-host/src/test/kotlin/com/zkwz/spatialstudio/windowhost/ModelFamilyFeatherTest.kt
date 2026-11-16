package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

class ModelFamilyFeatherTest {
    @Test fun aTransientContainerForegroundMatchesMaskPriorityAndRestoresPinProtection() {
        val order=ModelFamilyPriority()
        order.promote("member-a");order.promote("free");order.promote("member-b")
        order.setPinned("free",true)
        order.setForeground(setOf("member-a","member-b"))
        assertEquals(setOf("member-a","member-b"),order.snapshot().takeLast(2).toSet())
        order.promote("free")
        assertEquals("free",order.snapshot().first())
        assertTrue(order.isPinned("free"))
        order.setForeground(emptySet())
        assertEquals("free",order.snapshot().last())
        assertFalse(order.isPinned("member-a"))
    }

    @Test fun focusingAFreeWindowReleasesTheContainerTierBeforePromotingTheTarget() {
        val order=ModelFamilyPriority()
        order.promote("free");order.promote("member");order.promote("region")
        order.setForeground(setOf("member","region"))
        // Same sequence as activation: clear the old temporary group, then promote the new target.
        order.setForeground(emptySet());order.promote("free")
        assertEquals(listOf("member","region","free"),order.snapshot())
        assertFalse(order.isPinned("region"))
        order.setForeground(setOf("member","region"));order.promote("region")
        assertEquals(listOf("free","member","region"),order.snapshot())
        order.setForeground(emptySet());order.promote("free")
        assertEquals("free",order.snapshot().last())
    }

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
    @Test fun featherEvaluationFollowsRealChangesAtMostOncePerInterval() {
        val schedule=ModelFeatherSchedule()
        assertTrue(schedule.due(1_000_000_000L))
        assertFalse(schedule.due(1_010_000_000L))
        assertFalse(schedule.due(1_065_000_000L))
        assertTrue(schedule.due(1_066_000_000L))
        assertFalse(schedule.due(1_100_000_000L))
    }

    @Test fun viewerDriftIgnoresSubCentimetreHeadMotion() {
        val origin=Vector3(0f,1.6f,0f)
        assertFalse(viewerDrifted(origin,Vector3(.005f,1.6f,0f)))
        assertFalse(viewerDrifted(origin,Vector3(0f,1.6f,.005f)))
        assertTrue(viewerDrifted(origin,Vector3(.007f,1.6f,0f)))
        assertTrue(viewerDrifted(null,origin))
        assertTrue(viewerDrifted(origin,null))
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
    @Test fun capturedPrioritySnapshotSurvivesLaterChanges() {
        val order=ModelFamilyPriority()
        order.promote("A");order.promote("B")
        val captured=order.snapshot()
        order.promote("A");order.remove("B")
        // A background evaluation holding the old list must not observe the new ranking.
        assertEquals(listOf("A","B"),captured)
        assertEquals(listOf("A"),order.snapshot())
        assertNotSame(captured,order.snapshot())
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
    @Test fun runtimeTrajectoryRemainsInsideConfiguredRadialBoundsAtEveryStep() {
        val eye=Vector3(0f,1.6f,0f)
        val grab=Vector3(0f,1.6f,-2.2f)
        val model=ModelSpatialDrag(grab,grab,1f)
        repeat(20) {
            model.move(Vector3(0f,0f,-1f),eye,1f,1f/90f)
            val offset=model.position-eye
            val distance=kotlin.math.sqrt(offset.x*offset.x+offset.y*offset.y+offset.z*offset.z)
            assertTrue(distance<=ModelWindowLimits.MAX_DISTANCE_M+.0001f)
            assertTrue(distance>=ModelWindowLimits.MIN_DISTANCE_M-.0001f)
        }
    }
}
