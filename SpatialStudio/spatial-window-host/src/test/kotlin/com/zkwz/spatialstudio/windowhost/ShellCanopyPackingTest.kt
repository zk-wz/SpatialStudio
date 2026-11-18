package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

/** Compile-only reference-rectangle specifications; no product or device execution. */
class ShellCanopyPackingTest {
    private fun member(id: String,x: Double,y: Double=0.0)=ShellCanopyMember(WindowId(id),x,y,4.0,4.0)
    private val source=listOf(member("a",-12.0),member("b",-6.0),member("c",0.0))
    private fun move(x: Double,y: Double=0.0,from: List<ShellCanopyMember> = source): List<ShellCanopyMember>? =
        ShellCanopyPacking.edit(from,from.map {if(it.id.raw=="c")it.copy(x=x,y=y) else it},WindowId("c"))
    private fun assertLegal(members: List<ShellCanopyMember>) {
        for(i in members.indices) {
            assertTrue(ShellCanopyBounds.contains(members[i]))
            for(j in i+1 until members.size)assertFalse(ShellCanopyPacking.overlaps(members[i],members[j]))
            assertEquals(4.0,members[i].width,0.0);assertEquals(4.0,members[i].height,0.0)
        }
    }
    @Test fun leftwardDragPushesTheNearestNeighbourAndItsChainWithoutSwapping() {
        val result=move(-5.0)!!
        assertEquals(listOf(-13.0,-9.0,-5.0),result.map {it.x});assertLegal(result)
        assertEquals(listOf(-12.0,-6.0,0.0),source.map {it.x})
    }
    @Test fun completelyPassingTheOriginalNeighboursLetsThemReturnHome() {
        val result=move(-20.0)!!
        assertEquals(listOf(-12.0,-6.0,-20.0),result.map {it.x});assertLegal(result)
    }
    @Test fun rightwardMovementIsTheMirrorOfLeftwardMovement() {
        val mirrored=listOf(member("a",12.0),member("b",6.0),member("c",0.0))
        val result=move(5.0,from=mirrored)!!
        assertEquals(listOf(13.0,9.0,5.0),result.map {it.x});assertLegal(result)
    }
    @Test fun aBoundaryBlockedChainRejectsTheWholeCandidateAndDoesNotMutateTheSource() {
        val packed=listOf(member("a",-38.0),member("b",-34.0),member("c",-30.0))
        assertNull(move(-31.0,from=packed))
        assertEquals(listOf(-38.0,-34.0,-30.0),packed.map {it.x})
    }
    @Test fun returningOrLeavingTheNeighboursRowRemovesPreviousPreviewDisplacement() {
        assertNotEquals(source,move(-8.0))
        assertEquals(source,move(0.0))
        val upper=move(-8.0,10.0)!!
        assertEquals(source.take(2),upper.take(2));assertLegal(upper)
    }
    @Test fun verticalMovementPushesTheColumnAndLeavesOtherColumnsAlone() {
        val column=listOf(member("a",0.0,-6.0),member("b",0.0,0.0),member("c",0.0,6.0),member("side",10.0,0.0))
        val result=ShellCanopyPacking.edit(column,column.map {if(it.id.raw=="c")it.copy(y=1.0)else it},WindowId("c"))!!
        assertEquals(listOf(-7.0,-3.0,1.0,0.0),result.map {it.y});assertLegal(result)
        assertEquals(column.last(),result.last())
    }
    @Test fun movingPastALeftNeighboursWholeHomeRestoresItInsteadOfPushingForever() {
        val a=member("a",0.0);val b=member("b",6.0)
        val from=listOf(a,b)
        val first=ShellCanopyPacking.edit(from,listOf(a,b.copy(x=2.0)),b.id)!!
        assertEquals(-2.0,first[0].x,0.0)
        val sample=ShellCanopyDragSample(first.associateBy {it.id},mapOf(a.id to a.copy(x=-1.0)))
        val crossed=ShellCanopyPacking.edit(from,listOf(a,b.copy(x=-4.0)),b.id,sample)!!
        assertEquals(a,crossed[0]);assertEquals(-4.0,crossed[1].x,0.0)
        assertLegal(crossed)
    }
    @Test fun verticallyRelatedReferenceFramesIgnoreAnEarlierLargeHorizontalMove() {
        val a=member("a",0.0);val b=member("b",12.0,6.0)
        val before=b.copy(x=0.0)
        val sample=ShellCanopyDragSample(mapOf(a.id to a,b.id to before),mapOf(a.id to a))
        val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(x=0.0,y=2.0)),b.id,sample)!!
        assertEquals(0.0,result[0].x,0.0);assertEquals(-2.0,result[0].y,0.0)
        assertEquals(0.0,result[1].x,0.0);assertEquals(2.0,result[1].y,0.0)
        assertLegal(result)
    }
    @Test fun renderedAnimationLagCannotFlipTheReferenceContactSide() {
        val a=member("a",0.0);val b=member("b",6.0)
        val sample=ShellCanopyDragSample(mapOf(a.id to a,b.id to b),mapOf(a.id to a.copy(x=10.0)))
        val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(x=2.0)),b.id,sample)!!
        assertEquals(-2.0,result[0].x,0.0);assertLegal(result)
    }
    @Test fun reversingLetsTheNeighbourApproachItsHomeWithoutJumpingAcrossTheDraggedWindow() {
        val a=member("a",0.0);val b=member("b",6.0)
        val sample=ShellCanopyDragSample(mapOf(a.id to a.copy(x=-2.0),b.id to b.copy(x=2.0)),mapOf(a.id to a.copy(x=-1.5)))
        val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(x=3.0)),b.id,sample)!!
        assertEquals(-1.0,result[0].x,0.0);assertLegal(result)
    }
    @Test fun downwardContactPushesDownAndPassingBelowRestoresTheUpperNeighbourHome() {
        val a=member("a",0.0);val b=member("b",0.0,6.0)
        val first=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(y=2.0)),b.id)!!
        assertEquals(-2.0,first[0].y,0.0);assertEquals(0.0,first[0].x,0.0)
        val sample=ShellCanopyDragSample(first.associateBy {it.id},mapOf(a.id to a.copy(y=-1.0)))
        val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(y=-4.0)),b.id,sample)!!
        assertEquals(a,result[0]);assertLegal(result)
    }
    @Test fun sideBySideContactStaysHorizontalDespitePurelyVerticalPointerPreviewJitter() {
        val a=member("a",0.0);val b=member("b",6.0)
        val sample=ShellCanopyDragSample(mapOf(a.id to a.copy(x=-2.0),b.id to b.copy(x=2.0)),
            mapOf(a.id to a.copy(x=-1.5,y=.25)))
        for(y in listOf(-1.0,1.0)) {
            val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(x=2.0,y=y)),b.id,sample)!!
            assertEquals(-2.0,result[0].x,0.0);assertEquals(0.0,result[0].y,0.0);assertLegal(result)
        }
    }
    @Test fun stackedContactStaysVerticalDespitePurelyHorizontalPointerPreviewJitter() {
        val a=member("a",0.0);val b=member("b",0.0,6.0)
        val sample=ShellCanopyDragSample(mapOf(a.id to a.copy(y=-2.0),b.id to b.copy(y=2.0)))
        for(x in listOf(-1.0,1.0)) {
            val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(x=x,y=2.0)),b.id,sample)!!
            assertEquals(0.0,result[0].x,0.0);assertEquals(-2.0,result[0].y,0.0);assertLegal(result)
        }
    }
    @Test fun differingAspectRatiosUseRelativeReferenceExtentsInsteadOfPointerMotion() {
        val a=ShellCanopyMember(WindowId("wide"),0.0,0.0,16.0,4.0)
        val b=ShellCanopyMember(WindowId("tall"),18.0,-8.0,4.0,20.0)
        val sample=ShellCanopyDragSample(mapOf(a.id to a.copy(x=-2.0),b.id to b.copy(x=14.0)))
        val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a,b.copy(x=14.0,y=-7.0)),b.id,sample)!!
        assertEquals(-2.0,result[0].x,0.0);assertEquals(0.0,result[0].y,0.0)
        assertFalse(ShellCanopyPacking.overlaps(result[0],result[1]))
    }
    @Test fun coincidingCentresKeepThePreviousGeometricSide() {
        val a=member("a",0.0);val right=member("b",6.0)
        val horizontal=ShellCanopyDragSample(mapOf(a.id to a,right.id to right.copy(x=2.0)))
        val left=ShellCanopyPacking.edit(listOf(a,right),listOf(a,right.copy(x=0.0)),right.id,horizontal)!!
        assertEquals(-4.0,left[0].x,0.0);assertEquals(0.0,left[0].y,0.0)
        val upper=right.copy(x=0.0,y=6.0)
        val vertical=ShellCanopyDragSample(mapOf(a.id to a,upper.id to upper.copy(y=2.0)))
        val below=ShellCanopyPacking.edit(listOf(a,upper),listOf(a,upper.copy(y=0.0)),upper.id,vertical)!!
        assertEquals(0.0,below[0].x,0.0);assertEquals(-4.0,below[0].y,0.0)
    }
    @Test fun boundaryContactIsAllowedAndExplicitGrowthPushesWithoutChangingTheOtherSpan() {
        val a=member("a",0.0);val b=member("b",5.0)
        assertFalse(ShellCanopyPacking.overlaps(a,b.copy(x=4.0)))
        val result=ShellCanopyPacking.edit(listOf(a,b),listOf(a.copy(width=8.0),b),a.id)!!
        assertEquals(8.0,result[1].x,0.0);assertEquals(4.0,result[1].width,0.0)
        assertFalse(ShellCanopyPacking.overlaps(result[0],result[1]))
    }
    @Test fun oldOverlappingMemoriesGetFiniteNonOverlappingReferenceSlots() {
        val result=ShellCanopyPacking.restore(listOf(member("a",0.0),member("b",2.0)))!!
        assertLegal(result);assertEquals(member("a",0.0),result.first())
    }
}
