package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

/** Compile-only timing/capture specifications; no host or device execution is authorized. */
class ModelChromeMotionTest {
    @Test fun revealHasVisibleIntermediateFramesAndFinishesAtTheChosenDuration() {
        val motion=ModelChromeMotion()
        motion.update(true,0,false)
        val early=motion.update(true,40_000_000,false)
        val middle=motion.update(true,160_000_000,false)
        assertTrue(early>0f && early<middle)
        assertTrue(middle<1f)
        assertEquals(1f,motion.update(true,ModelChromeMotion.OPEN_NS,false),0f)
    }
    @Test fun grabbingDuringRevealSettlesToOneCompleteFormUntilRelease() {
        val motion=ModelChromeMotion()
        motion.update(true,0,false)
        val opening=motion.update(true,80_000_000,false)
        assertTrue(opening>0f && opening<1f)
        repeat(12) {assertEquals(1f,motion.update(true,100_000_000L+it*20_000_000L,true),0f)}
        assertEquals(1f,motion.update(true,340_000_000,false),0f)
        assertEquals(1f,motion.update(true,800_000_000,false),0f)
    }
    @Test fun grabbingTheCollapsedHandleDoesNotReplaceItWithAnExpandedTarget() {
        val motion=ModelChromeMotion()
        repeat(10) {assertEquals(0f,motion.update(true,it*16_000_000L,true),0f)}
        assertTrue(motion.update(true,160_000_000,false)>0f)
        assertEquals(1f,motion.update(true,600_000_000,false),0f)
    }
    @Test fun reversalIsContinuousAndResetCannotResumeAStaleReveal() {
        val motion=ModelChromeMotion()
        motion.update(true,0,false)
        val before=motion.update(true,80_000_000,false)
        assertEquals(before,motion.update(false,80_000_000,false),0f)
        assertTrue(motion.update(false,100_000_000,false)<before)
        motion.reset()
        assertEquals(0f,motion.update(false,400_000_000,false),0f)
    }

    @Test fun closingFinishesWithinTheShortLeaveAndCloseBudget() {
        val motion=ModelChromeMotion()
        motion.update(true,0,false)
        assertEquals(1f,motion.update(true,ModelChromeMotion.OPEN_NS,false),0f)
        val leaving=ModelChromeMotion.OPEN_NS+ModelChromeMotion.LEAVE_NS
        assertEquals(1f,motion.update(false,leaving,false),0f)
        assertEquals(0f,motion.update(false,leaving+ModelChromeMotion.CLOSE_NS,false),0f)
        assertTrue(ModelChromeMotion.LEAVE_NS+ModelChromeMotion.CLOSE_NS<=250_000_000L)
    }
}
