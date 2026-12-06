package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.round
import org.junit.Assert.*
import org.junit.Test

class OnboardingCanopyTargetsTest {
    private val a=ShellCanopyMember(WindowId("a"),-7.0,-5.0,14.0,10.0)
    private val b=ShellCanopyMember(WindowId("b"),8.0,-5.0,13.0,9.0)
    private val free=ShellCanopyMember(WindowId("free"),-6.0,-4.0,13.0,9.0)

    @Test fun joiningUsesTheSameIntegerCentreAndFrameAsTheRealCanopy() {
        for(right in listOf(true,false)) {
            val target=onboardingCanopyJoinTarget(free,listOf(a,b),right)!!
            val centre=target.centre!!
            val committed=ShellCanopyBounds.confine(free.copy(x=round(centre.first-free.width/2),
                y=round(centre.second-free.height/2)))
            assertTrue(target.matches(committed))
            assertFalse(listOf(a,b).any {ShellCanopyPacking.overlaps(it,target.member)})
            assertTrue(target.nearCentre(centre))
            assertFalse(target.nearCentre(centre.first+15 to centre.second))
        }
    }

    @Test fun emptyCanopyHasOneSpecifiedCentralTarget() {
        val target=onboardingCanopyJoinTarget(free,emptyList(),right=true)!!
        val centre=target.centre!!
        assertTrue(kotlin.math.abs(centre.first)<=1 && kotlin.math.abs(centre.second)<=1)
        assertTrue(target.matches(ShellCanopyBounds.confine(free.copy(x=round(centre.first-free.width/2),
            y=round(centre.second-free.height/2)))))
        assertFalse(target.nearCentre(centre.first+15 to centre.second))
    }

    @Test fun moveTargetIsFeasibleAndActuallyPushesAnotherMember() {
        val members=listOf(a,b,free.copy(x=-21.0,y=-5.0))
        val moving=members.last()
        val target=onboardingCanopyMoveTarget(moving,members)!!
        val packed=ShellCanopyPacking.edit(members,members.map {if(it.id==moving.id)target.member else it},moving.id)!!
        assertTrue(target.matches(packed.first {it.id==moving.id}))
        assertTrue(packed.any {it.id!=moving.id && it!=members.first {old ->old.id==it.id}})
    }

    @Test fun canopySwitchAndOptionalGesturePagesRemainOneLesson() {
        val pages=FullOnboardingPage.entries
        assertEquals(FullOnboardingPage.CANOPY_SWITCH_PANEL,pages[FullOnboardingPage.CANOPY_REMOVE.ordinal+1])
        assertEquals(FullOnboardingPage.CANOPY_GESTURE_CHOICE,pages[FullOnboardingPage.CANOPY_SWITCH_SECOND.ordinal+1])
        assertTrue(FullOnboardingPage.CANOPY_SWITCH_EXPLAIN.hasCueNext)
        assertTrue(FullOnboardingPage.CANOPY_GESTURE_RECORD.hasCueNext)
        for(page in pages.subList(FullOnboardingPage.CANOPY_GESTURE_CHOICE.ordinal,FullOnboardingPage.CANOPY_GESTURE_LEFT.ordinal+1)) {
            // The two image examples belong to the main guide, not the little arrow attachment.
            assertTrue(page.canopyLesson)
            assertFalse(page.hasCue)
        }
        assertEquals(DesktopAction.PREVIOUS_CONTEXT,GestureDirection.RIGHT.navigationAction(ShellDesktopMode.CANOPY))
        assertEquals(DesktopAction.NEXT_CONTEXT,GestureDirection.LEFT.navigationAction(ShellDesktopMode.CANOPY))
    }

    @Test fun trackLessonUsesThreeFixedJoinsAndFourRealGestures() {
        val pages=FullOnboardingPage.entries
        assertEquals(FullOnboardingPage.TRACK_NAV_OPEN,FullOnboardingTask.TRACKS.start)
        assertTrue(FullOnboardingPage.TRACK_NAV_OPEN.managedNavigation)
        for(page in listOf(FullOnboardingPage.TRACK_ADD_FIRST,FullOnboardingPage.TRACK_ADD_SECOND,FullOnboardingPage.TRACK_ADD_THIRD))
            assertTrue(page.movesToTarget && page.trackAddition)
        assertEquals(FullOnboardingPage.TRACK_REMOVE,pages[FullOnboardingPage.TRACK_ADD_THIRD.ordinal+1])
        assertEquals(FullOnboardingPage.TRACK_FILL,pages[FullOnboardingPage.TRACK_REMOVE.ordinal+1])
        assertFalse(FullOnboardingPage.TRACK_FILL.hasCue)
        val gesturePages=pages.subList(FullOnboardingPage.TRACK_GESTURE_LEFT.ordinal,FullOnboardingPage.TRACK_GESTURE_RECORD.ordinal)
        assertEquals(listOf(GestureDirection.LEFT,GestureDirection.RIGHT,GestureDirection.UP,GestureDirection.DOWN),gesturePages.map {it.gestureDirection})
        assertEquals(listOf(DesktopAction.NEXT_WINDOW,DesktopAction.PREVIOUS_WINDOW,DesktopAction.NEXT_CONTEXT,DesktopAction.PREVIOUS_CONTEXT),
            gesturePages.map {it.gestureDirection?.navigationAction(ShellDesktopMode.TILED)})
        assertTrue(FullOnboardingPage.TRACK_GESTURE_RECORD.hasCueNext)
    }

    @Test fun canopyLessonDoesNotBecomeASmallContainerLesson() {
        assertEquals(FullOnboardingPage.CANOPY_NAV_OPEN,FullOnboardingTask.CANOPY.start)
        assertTrue(FullOnboardingPage.CANOPY_ADD_FIRST.movesToTarget)
        assertTrue(FullOnboardingPage.CANOPY_ADD_SECOND.movesToTarget)
        assertTrue(FullOnboardingPage.CANOPY_MOVE.movesToTarget)
        assertFalse(FullOnboardingPage.CANOPY_MOVE.smallContainerLesson)
        assertTrue(FullOnboardingPage.CANOPY_EXPLAIN.hasCueNext)
        assertEquals(FullOnboardingPage.TRACK_NAV_OPEN,FullOnboardingTask.TRACKS.start)
    }
}
