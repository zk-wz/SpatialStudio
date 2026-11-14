package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import com.pico.spatial.ui.foundation.gesture.data.InteractionKind
import org.junit.Assert.*
import org.junit.Test

class ShellInteractionTest {
    private val a = WindowId("capture-a")
    private val b = WindowId("capture-b")
    private val timeout = 1_000L

    private fun leased() = ShellInteraction(idleTimeoutNanos = timeout)

    @Test fun singleFingerPokeAndUnknownInputCannotGrabAFrame() {
        assertFalse(isFrameGrabInput(InteractionKind.Poke))
        assertFalse(isFrameGrabInput(InteractionKind.Unknown))
    }

    @Test fun nearAndFarPinchesAndMouseKeepTheirFrameOperations() {
        assertTrue(isFrameGrabInput(InteractionKind.DirectPinch))
        assertTrue(isFrameGrabInput(InteractionKind.GazePinch))
        assertTrue(isFrameGrabInput(InteractionKind.RayBasedPinch))
        assertTrue(isFrameGrabInput(InteractionKind.Pointer))
    }

    @Test fun onlyAnUnmovedPrimaryContactBecomesAConfirmedClick() {
        val tracker = MemberClickTracker()
        tracker.down(ShellInputOwner.CONTENT_LINUX, a, 4, 0f, 0f)
        tracker.move(ShellInputOwner.CONTENT_LINUX, 4, .002f, .001f)
        assertEquals(a, tracker.up(ShellInputOwner.CONTENT_LINUX, 4))
        assertNull("one contact confirms at most one click", tracker.up(ShellInputOwner.CONTENT_LINUX, 4))
        tracker.down(ShellInputOwner.CONTENT_LINUX, a, 5, 0f, 0f)
        tracker.move(ShellInputOwner.CONTENT_LINUX, 5, .05f, 0f)
        assertNull("a drag is not a click", tracker.up(ShellInputOwner.CONTENT_LINUX, 5))
        tracker.down(ShellInputOwner.CONTENT_LINUX, b, 6, 0f, 0f)
        tracker.cancel(ShellInputOwner.CONTENT_LINUX, 6)
        assertNull("a cancel is not a click", tracker.up(ShellInputOwner.CONTENT_LINUX, 6))
        tracker.down(ShellInputOwner.CONTENT_LINUX, b, 7, 0f, 0f)
        assertNull("another pointer cannot complete this contact", tracker.up(ShellInputOwner.CONTENT_LINUX, 8))
    }

    @Test fun anotherTransportCannotCompleteOrCancelThisContact() {
        val tracker = MemberClickTracker()
        tracker.down(ShellInputOwner.CONTENT_HOST, a, 3, 0f, 0f)
        assertNull(tracker.up(ShellInputOwner.WINDOW_FRAME, 3))
        tracker.cancel(ShellInputOwner.WINDOW_FRAME, 3)
        assertEquals("only the owning transport may confirm", a, tracker.up(ShellInputOwner.CONTENT_HOST, 3))
        tracker.down(ShellInputOwner.CONTENT_LINUX, b, 9, 0f, 0f)
        assertNull("a late pointer of the previous contact cannot end this one", tracker.up(ShellInputOwner.CONTENT_LINUX, 4))
        tracker.cancelAll()
        assertNull(tracker.up(ShellInputOwner.CONTENT_LINUX, 9))
    }

    @Test fun theSamePhysicalSlopAppliesAtEveryRasterScale() {
        // 12 mm is the contract; a downsampled raster must not turn a 2 mm wobble into a drag.
        val tracker = MemberClickTracker()
        tracker.down(ShellInputOwner.CONTENT_HOST, a, 1, 0f, 0f)
        tracker.move(ShellInputOwner.CONTENT_HOST, 1, .002f, .001f)
        assertEquals(a, tracker.up(ShellInputOwner.CONTENT_HOST, 1))
        tracker.down(ShellInputOwner.CONTENT_HOST, a, 2, 0f, 0f)
        tracker.move(ShellInputOwner.CONTENT_HOST, 2, .013f, 0f)
        assertNull(tracker.up(ShellInputOwner.CONTENT_HOST, 2))
    }

    @Test fun heldFrameCannotAlsoDeliverDownToHostOrGuest() {
        val input = ShellInteraction()
        assertTrue(input.begin(ShellInputOwner.WINDOW_FRAME,a,7))
        assertFalse(input.begin(ShellInputOwner.CONTENT_HOST,a,7))
        assertFalse(input.begin(ShellInputOwner.CONTENT_LINUX,b,7))
        assertFalse(input.begin(ShellInputOwner.WINDOW_FRAME,b,7))
        assertFalse(input.begin(ShellInputOwner.WINDOW_FRAME,a,8))
        assertTrue(input.begin(ShellInputOwner.WINDOW_FRAME,a,7))
        input.finish(ShellInputOwner.CONTENT_HOST)
        assertTrue(input.owns(ShellInputOwner.WINDOW_FRAME))
        input.finish(ShellInputOwner.WINDOW_FRAME)
        assertTrue(input.begin(ShellInputOwner.CONTENT_LINUX,b,8))
    }

    @Test fun cancellationAllowsNextDeviceWithoutAnOldOwnerReleasingIt() {
        val input = ShellInteraction()
        input.begin(ShellInputOwner.CONTENT_HOST,a,1)
        input.cancel()
        assertTrue(input.begin(ShellInputOwner.REGION_FRAME,b,2))
        input.finish(ShellInputOwner.CONTENT_HOST)
        assertTrue(input.owns(ShellInputOwner.REGION_FRAME))
        input.cancel()
        assertNull(input.capture)
    }

    @Test fun expiryBoundaryIsTheTimeoutItself() {
        val input = leased()
        input.begin(ShellInputOwner.CONTENT_HOST,a,3,nowNanos = 100L)
        assertFalse(input.expired(100L))
        assertFalse(input.expired(100L + timeout - 1L))
        assertTrue(input.expired(100L + timeout))
        assertTrue(input.expired(100L + timeout + 1L))
    }

    @Test fun noHeldCaptureNeverExpires() {
        val input = leased()
        assertFalse(input.expired(0L))
        assertFalse(input.expired(Long.MAX_VALUE))
    }

    @Test fun finishAndCancelClearTheLease() {
        val input = leased()
        input.begin(ShellInputOwner.CONTENT_LINUX,a,1,nowNanos = 0L)
        input.finish(ShellInputOwner.CONTENT_LINUX)
        assertFalse(input.expired(timeout * 10))
        input.begin(ShellInputOwner.REGION_FRAME,b,2,nowNanos = 0L)
        input.cancel()
        assertFalse(input.expired(timeout * 10))
        assertTrue(input.begin(ShellInputOwner.CONTENT_SCROLL,a,4,nowNanos = 0L))
        assertFalse(input.expired(timeout - 1L))
    }

    @Test fun matchingCaptureRefreshesFromTimeRatherThanPointerIdentity() {
        val input = leased()
        input.begin(ShellInputOwner.CONTENT_HOST,a,1,nowNanos = 0L)
        assertTrue(input.refresh(ShellInputOwner.CONTENT_HOST,a,1,nowNanos = 900L))
        assertFalse(input.expired(1_899L))
        assertTrue(input.expired(1_900L))
    }

    @Test fun unrelatedHoverOrPointerDoesNotExtendTheLease() {
        val input = leased()
        input.begin(ShellInputOwner.CONTENT_HOST,a,1,nowNanos = 0L)
        // A hover on another window, another pointer, or another owner is not this operation.
        assertFalse(input.refresh(ShellInputOwner.CONTENT_HOST,b,1,nowNanos = 700L))
        assertFalse(input.refresh(ShellInputOwner.CONTENT_HOST,null,1,nowNanos = 700L))
        assertFalse(input.refresh(ShellInputOwner.CONTENT_LINUX,a,1,nowNanos = 700L))
        assertFalse(input.refresh(ShellInputOwner.CONTENT_HOST,a,2,nowNanos = 700L))
        assertTrue(input.expired(1_000L))
    }

    @Test fun onlyMatchingRefreshExtendsACompetingOperation() {
        val input = leased()
        input.begin(ShellInputOwner.CONTENT_HOST,a,1,nowNanos = 0L)
        // A competing begin is rejected and must not refresh the held operation.
        assertFalse(input.begin(ShellInputOwner.WINDOW_FRAME,b,9,nowNanos = 900L))
        assertTrue(input.expired(1_000L))
    }

    @Test fun repeatingTheSameBeginRefreshesTheLease() {
        val input = leased()
        assertTrue(input.begin(ShellInputOwner.CONTENT_LINUX,a,5,nowNanos = 0L))
        assertTrue(input.begin(ShellInputOwner.CONTENT_LINUX,a,5,nowNanos = 900L))
        assertFalse(input.expired(1_899L))
        assertTrue(input.expired(1_900L))
    }

    @Test fun pressedTerminalReleasesAndAllowsRecapture() {
        val input = leased()
        input.begin(ShellInputOwner.CONTENT_HOST,a,1,nowNanos = 0L)
        assertFalse(input.begin(ShellInputOwner.WINDOW_FRAME,a,2,nowNanos = 10L))
        input.finish(ShellInputOwner.CONTENT_HOST)
        assertNull(input.capture)
        assertTrue(input.begin(ShellInputOwner.WINDOW_FRAME,a,2,nowNanos = 20L))
        assertTrue(input.owns(ShellInputOwner.WINDOW_FRAME))
        // The new operation has its own fresh lease.
        assertFalse(input.expired(1_019L))
        assertTrue(input.expired(1_020L))
    }

    @Test fun touchpadScrollIsItsOwnContentOwnerAndExcludesFrames() {
        val input = leased()
        assertTrue(input.begin(ShellInputOwner.CONTENT_SCROLL,a,3,nowNanos = 0L))
        assertTrue(input.owns(ShellInputOwner.CONTENT_SCROLL))
        assertFalse(input.owns(ShellInputOwner.CONTENT_HOST))
        assertFalse(input.begin(ShellInputOwner.WINDOW_FRAME,a,3,nowNanos = 10L))
        assertFalse(input.begin(ShellInputOwner.CONTENT_HOST,a,3,nowNanos = 10L))
        assertFalse(input.begin(ShellInputOwner.CONTENT_LINUX,a,3,nowNanos = 10L))
        input.finish(ShellInputOwner.CONTENT_SCROLL)
        assertTrue(input.begin(ShellInputOwner.WINDOW_FRAME,a,3,nowNanos = 20L))
    }

    @Test fun preciseFinishOnlyReleasesItsOwnTarget() {
        val input = leased()
        input.begin(ShellInputOwner.CONTENT_SCROLL,a,3,nowNanos = 0L)
        assertFalse(input.finish(ShellInputOwner.CONTENT_SCROLL,b))
        assertFalse(input.finish(ShellInputOwner.CONTENT_HOST,a))
        assertTrue(input.owns(ShellInputOwner.CONTENT_SCROLL))
        assertTrue(input.finish(ShellInputOwner.CONTENT_SCROLL,a))
        assertNull(input.capture)
    }
    @Test fun modelContactExcludesCrossedContentAndLateModelReleaseCannotEndTheNextWindow() {
        val capture = leased()
        assertTrue(capture.begin(ShellInputOwner.MODEL_APPLICATION, a, 7, 0L))
        for (owner in listOf(ShellInputOwner.CONTENT_HOST, ShellInputOwner.CONTENT_LINUX,
                ShellInputOwner.WINDOW_FRAME, ShellInputOwner.REGION_FRAME)) {
            assertFalse("crossing a window cannot transfer a held model contact",
                capture.begin(owner, b, 7, 100L))
        }
        assertFalse(capture.finish(ShellInputOwner.MODEL_APPLICATION, a, 8))
        assertTrue(capture.refresh(ShellInputOwner.MODEL_APPLICATION, a, 7, 900L))
        assertFalse(capture.expired(1_000L))
        assertTrue(capture.finish(ShellInputOwner.MODEL_APPLICATION, a, 7))
        assertTrue(capture.begin(ShellInputOwner.WINDOW_FRAME, b, 8, 1_001L))
        assertFalse("a late model terminal cannot release the new window gesture",
            capture.finish(ShellInputOwner.MODEL_APPLICATION, a, 7))
        assertEquals(ShellInputOwner.WINDOW_FRAME, capture.capture?.owner)
    }
}
