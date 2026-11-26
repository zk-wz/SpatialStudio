package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateObserver
import org.junit.Assert.*
import org.junit.Test

class ModelResizeMotionTest {
    @Test fun releaseBeforeFadeOutStillRequiresAnActualFrame() {
        val m=ModelResizeMotion()
        assertTrue(m.begin(0));m.release();m.advance(120_000_000)
        assertTrue(m.needsCommit)
        val ticket=m.commit(120_000_000)
        m.advance(7_000_000_000)
        assertEquals(ModelResizeMotion.Phase.WAITING_FRAME,m.phase)
        assertEquals(0f,m.alpha,0f)
        assertTrue(m.frame(ticket,7_000_000_000));m.advance(7_180_000_000)
        assertEquals(ModelResizeMotion.Phase.IDLE,m.phase)
        assertEquals(1f,m.alpha,0f)
    }
    @Test fun draggingForALongTimeDoesNotCommitUntilRelease() {
        val m=ModelResizeMotion();m.begin(0);m.advance(20_000_000_000)
        assertEquals(ModelResizeMotion.Phase.PREVIEW,m.phase)
        assertFalse(m.needsCommit)
        m.release();assertTrue(m.needsCommit)
    }
    @Test fun staleFrameCannotRevealANewerGesture() {
        val m=ModelResizeMotion();m.begin(0);val old=m.ticket
        m.release();m.advance(120_000_000);m.commit(120_000_000)
        assertTrue(m.frame(old,130_000_000));m.advance(200_000_000)
        assertTrue(m.begin(200_000_000));m.release();m.advance(320_000_000);m.commit(320_000_000)
        assertFalse(m.frame(old,330_000_000));assertEquals(0f,m.alpha,0f)
    }
    @Test fun timeoutReportsFailureWithoutPretendingContentWasSubmitted() {
        val m=ModelResizeMotion();m.begin(0);m.release();m.advance(120_000_000)
        val ticket=m.commit(120_000_000);m.advance(8_120_000_000)
        assertEquals(ModelResizeMotion.Phase.FAILED,m.phase)
        assertFalse(m.busy)
        assertTrue(m.canBegin)
        assertTrue(m.frame(ticket,9_000_000_000))
    }
    @Test fun aNewResizeSupersedesTheFailedTicketWithoutCertifyingItsMissingFrame() {
        val m=ModelResizeMotion();m.begin(0);m.release();m.advance(120_000_000)
        val failed=m.commit(120_000_000);m.advance(8_120_000_000)
        m.advance(20_000_000_000)
        assertEquals(ModelResizeMotion.Phase.FAILED,m.phase)
        assertTrue(m.begin(20_000_000_000))
        assertFalse(m.frame(failed,20_010_000_000))
        m.release();m.advance(20_120_000_000)
        val next=m.commit(20_120_000_000)
        assertEquals(ModelResizeMotion.Phase.WAITING_FRAME,m.phase)
        assertTrue(m.frame(next,20_130_000_000))
    }
    @Test fun pausedWindowDoesNotTimeOutBecauseItWasMinimized() {
        val m=ModelResizeMotion();m.begin(0);m.release();m.advance(120_000_000);m.commit(120_000_000)
        m.shiftTime(60_000_000_000);m.advance(61_000_000_000)
        assertEquals(ModelResizeMotion.Phase.WAITING_FRAME,m.phase)
    }
    @Test fun newGestureDuringRevealStartsAtTheCurrentOpacity() {
        val m=ModelResizeMotion();m.begin(0);m.release();m.advance(120_000_000)
        val ticket=m.commit(120_000_000);m.frame(ticket,120_000_000);m.advance(210_000_000)
        val alpha=m.alpha;assertTrue(alpha>0f && alpha<1f)
        m.begin(210_000_000);assertEquals(alpha,m.alpha,0f)
        m.advance(270_000_000);assertTrue("alpha=$alpha now=${m.alpha} phase=${m.phase}",m.alpha<alpha)
    }
    @Test fun desktopSizeKeepsCommittedContentVisibleUntilTheRealFrame() {
        val m=ModelResizeMotion();assertTrue(m.beginDesktop(0))
        assertEquals(1f,m.alpha,0f)
        m.release();m.advance(120_000_000)
        assertTrue(m.needsCommit)
        val ticket=m.commit(120_000_000)
        m.advance(7_000_000_000)
        assertEquals(ModelResizeMotion.Phase.WAITING_FRAME,m.phase)
        assertEquals(1f,m.alpha,0f)
        assertTrue(m.frame(ticket,7_100_000_000))
        assertEquals(ModelResizeMotion.Phase.IDLE,m.phase)
        assertEquals(1f,m.alpha,0f)
    }
    @Test fun restoredDesktopFramePublishesIdleToUiWithoutAnotherTick() {
        val m=ModelResizeMotion()
        assertTrue(m.beginDesktop(0));m.release()
        val ticket=m.commit(0)
        val observer=SnapshotStateObserver { it() }
        val scope=Any()
        var invalidated=false
        observer.start()
        try {
            Snapshot.sendApplyNotifications()
            observer.observeReads(scope, { invalidated=true }) {
                assertEquals(ModelResizeMotion.Phase.WAITING_FRAME,m.phase)
                assertTrue(m.busy)
            }
            // A minimized window may suspend its motion clock; the accepted frame on restore
            // must itself publish IDLE even if the next idle display tick does no resize work.
            Snapshot.withMutableSnapshot { assertTrue(m.frame(ticket,100_000_000)) }
            Snapshot.sendApplyNotifications()
            assertTrue(invalidated)
            assertEquals(ModelResizeMotion.Phase.IDLE,m.phase)
            assertFalse(m.busy)
        } finally {
            observer.stop()
            observer.clear()
        }
    }

    @Test fun desktopSizeTimeoutStillRestoresTheCommittedContent() {
        val m=ModelResizeMotion();m.beginDesktop(0);m.release();m.advance(120_000_000)
        m.commit(120_000_000);m.advance(8_120_000_000)
        assertEquals(ModelResizeMotion.Phase.FAILED,m.phase)
        assertEquals(1f,m.alpha,0f)
        assertFalse(m.busy)
    }
    @Test fun aVisualDraftReleaseNeverArmsARealRequest() {
        val m=ModelResizeMotion();assertTrue(m.begin(0,commitOnRelease=false))
        m.release()
        assertFalse("a draft preview is not a commit",m.needsCommit)
        m.advance(200_000_000)
        assertEquals(ModelResizeMotion.Phase.PREVIEW,m.phase)
        m.endPreview(200_000_000)
        m.advance(400_000_000)
        assertEquals(ModelResizeMotion.Phase.IDLE,m.phase)
        assertEquals(1f,m.alpha,0f)
        assertFalse(m.needsCommit)
    }

    @Test fun theRealTransactionAfterADraftCommitsExactlyOnce() {
        val m=ModelResizeMotion();m.begin(0,commitOnRelease=false);m.release();m.endPreview(200_000_000)
        assertTrue(m.beginDesktop(10_000_000))
        m.release();m.advance(130_000_000)
        assertTrue(m.needsCommit)
        val ticket=m.commit(130_000_000)
        assertTrue(m.frame(ticket,140_000_000))
        assertEquals(ModelResizeMotion.Phase.IDLE,m.phase)
        assertFalse(m.needsCommit)
    }

    @Test fun cancellingADraftReportsNoFailureAndNoFrame() {
        val m=ModelResizeMotion();m.begin(0,commitOnRelease=false)
        m.endPreview(200_000_000)
        assertEquals(ModelResizeMotion.Phase.IDLE,m.phase)
        assertFalse(m.busy)
        assertTrue(m.canBegin)
    }
}
