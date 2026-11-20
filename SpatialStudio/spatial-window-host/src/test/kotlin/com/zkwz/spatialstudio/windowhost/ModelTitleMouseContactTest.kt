package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTitleMouseContactTest {
    @Test fun cancelledContactKeepsThePhysicalPressThroughHoverStaleUpAndScroll() {
        val contact = ModelTitleMouseContact(downTime = 100)
        contact.cancel(110)
        assertNull(contact.release(MotionEvent.ACTION_HOVER_MOVE, 0, originalPointer = true, buttonState = 0, time = 120))
        assertNull(contact.release(MotionEvent.ACTION_UP, 0, originalPointer = true, buttonState = 0, time = 121))
        assertNull(contact.release(MotionEvent.ACTION_SCROLL, 0, originalPointer = false, buttonState = 0, time = 122))
        assertNull(contact.release(MotionEvent.ACTION_BUTTON_RELEASE, MotionEvent.BUTTON_SECONDARY, originalPointer = false, buttonState = 0, time = 123))
        assertEquals(ModelTitleMouseContact.Release.BUTTON, primaryRelease(contact, 124))
    }

    @Test fun normalContactAcceptsOnlyTheOwningPointerUpOrThePrimaryButtonRelease() {
        val contact = ModelTitleMouseContact(downTime = 100)
        assertNull(contact.release(MotionEvent.ACTION_UP, 0, originalPointer = false, buttonState = 0, time = 120))
        assertNull(contact.release(MotionEvent.ACTION_UP, 0, originalPointer = true, buttonState = MotionEvent.BUTTON_PRIMARY, time = 121))
        assertEquals(ModelTitleMouseContact.Release.CONTACT,
            contact.release(MotionEvent.ACTION_UP, 0, originalPointer = true, buttonState = 0, time = 122))
        contact.wheelAccepted(130, primaryHeld = true)
        assertEquals(ModelTitleMouseContact.Release.BUTTON, primaryRelease(contact, 132))
    }

    @Test fun aReplacementTouchDownCannotReplaceTheLogicalMousePress() {
        val contact = ModelTitleMouseContact(downTime = 100)
        contact.cancel(110)
        assertFalse(contact.startsNewPress(MotionEvent.ACTION_DOWN, 200))
        assertFalse(contact.startsNewPress(MotionEvent.ACTION_BUTTON_PRESS, 100))
        assertTrue(contact.startsNewPress(MotionEvent.ACTION_BUTTON_PRESS, 200))
    }

    @Test fun aCancelledWheelContactDoesNotEndWhenItsReleaseTrailsTheFirstTick() {
        val contact = ModelTitleMouseContact(downTime = 100)
        contact.wheelAccepted(200, primaryHeld = true)
        contact.cancel(205)
        assertNull(primaryRelease(contact, 211))
        assertNull(primaryRelease(contact, 211))
        assertEquals(1, contact.deferredReleaseCount)
        assertFalse(contact.releaseExpired(400))
        contact.wheelAccepted(410, primaryHeld = false)
        assertFalse(contact.releaseExpired(600))
        assertTrue(contact.releaseExpired(700))
    }

    @Test fun aHeldButtonConfirmsContinuationAndALaterReleaseFinishesImmediately() {
        val contact = ModelTitleMouseContact(downTime = 100)
        contact.wheelAccepted(200, primaryHeld = true)
        contact.cancel(202)
        assertNull(primaryRelease(contact, 203))
        contact.wheelAccepted(225, primaryHeld = true)
        assertFalse(contact.releaseExpired(800))
        assertEquals(ModelTitleMouseContact.Release.BUTTON, primaryRelease(contact, 830))
    }

    @Test fun aPrimaryReleasePairedWithContactCancelCanFollowASlowFrame() {
        val contact = ModelTitleMouseContact(downTime = 100)
        contact.wheelAccepted(200, primaryHeld = true)
        contact.cancel(275)
        assertNull(primaryRelease(contact, 280))
        assertFalse(contact.releaseExpired(400))
        assertTrue(contact.releaseExpired(530))
    }

    @Test fun relativeMoveAndScrollFromTheSameReportAreAppliedOnce() {
        val contact = ModelTitleMouseContact(downTime = 100)
        contact.wheelAccepted(200, primaryHeld = true)
        contact.cancel(205)
        assertTrue(contact.takeMotion(MotionEvent.ACTION_MOVE, false, 220, 220_000_314))
        assertFalse(contact.takeMotion(MotionEvent.ACTION_SCROLL, false, 220, 220_000_314))
        assertTrue(contact.takeMotion(MotionEvent.ACTION_SCROLL, false, 221, 221_000_314))
        assertFalse(contact.takeMotion(MotionEvent.ACTION_MOVE, false, 220, 220_000_314))
        assertEquals(221_000_314L, contact.motionTimeNanos)
    }

    @Test fun aCancelledScrollContactCanCarryButtonlessHoverMotionOnlyDuringTheWheelSequence() {
        val contact = ModelTitleMouseContact(downTime = 100)
        contact.wheelAccepted(200, primaryHeld = true)
        assertFalse(contact.takeMotion(MotionEvent.ACTION_HOVER_MOVE, false, 207, 207_000_000))
        contact.cancel(208)
        assertNull(primaryRelease(contact, 222))
        assertTrue(contact.takeMotion(MotionEvent.ACTION_HOVER_MOVE, false, 273, 273_000_000))
        assertFalse(contact.takeMotion(MotionEvent.ACTION_HOVER_MOVE, false, 460, 460_000_000))
        assertTrue(contact.releaseExpired(462))
    }

    @Test fun cancelledWheelPositionsYieldToIndependentMotionOfTheSameReport() {
        val contact = ModelTitleMouseContact(downTime = 100)
        assertFalse(contact.takeWheelPosition(200_000_000) { error("The ordinary wheel has no position authority") })
        contact.cancel(205)
        contact.wheelAccepted(220, primaryHeld = true)
        assertFalse(contact.takeWheelPosition(220_000_000) { false })
        assertTrue(contact.takeMotion(MotionEvent.ACTION_MOVE, true, 220, 220_000_000))
        assertFalse(contact.takeWheelPosition(220_000_000) { error("Independent mouse movement already took this report") })
        assertTrue(contact.takeWheelPosition(230_000_000) { true })
        assertFalse(contact.takeMotion(MotionEvent.ACTION_MOVE, true, 230, 230_000_000))
    }

    private fun primaryRelease(contact: ModelTitleMouseContact, time: Long) =
        contact.release(MotionEvent.ACTION_BUTTON_RELEASE, MotionEvent.BUTTON_PRIMARY,
            originalPointer = false, buttonState = 0, time = time)
}
