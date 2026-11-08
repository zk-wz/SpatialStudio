package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ShellGazeMotionTest {
    private val ms=1_000_000L
    private fun fixate(m: ShellGazeMotion,x: Float,start: Int,end: Int) {
        for(t in start..end step 10) {m.sample(x,0f,2f,t*ms);m.advance(t*ms)}
    }
    @Test fun repeatedDisplayFramesCannotTurnOneEyeSampleIntoFixation() {
        val m=ShellGazeMotion();m.sample(.2f,0f,2f,10*ms)
        for(t in 10..200) {m.sample(.2f,0f,2f,10*ms);m.advance(t*ms)}
        assertFalse(m.visible)
    }
    @Test fun fixationJitterIsAcceptedWithoutChasingEachReversal() {
        val m=ShellGazeMotion()
        for(t in 10..240 step 10) {m.sample(.2f+if(t%20==0).004f else -.004f,0f,2f,t*ms);m.advance(t*ms)}
        assertTrue(m.visible);assertTrue(m.stable);assertEquals(.2f,m.x,.005f)
    }
    @Test fun saccadeDoesNotImmediatelyPullCursorAndSettledTargetMovesSmoothly() {
        val m=ShellGazeMotion();fixate(m,0f,10,200)
        fixate(m,.4f,210,270)
        assertFalse(m.stable);assertEquals(0f,m.x,.0001f)
        fixate(m,.4f,280,500)
        assertTrue(m.stable);assertTrue(m.x>0f && m.x<.4f)
        var peak=m.x
        for(t in 510..1500 step 10) {m.sample(.4f,0f,2f,t*ms);m.advance(t*ms);peak=maxOf(peak,m.x)}
        assertEquals(.4f,m.x,.002f)
        assertTrue(peak<=.4f+.0001f)
    }
    @Test fun staleSamplesHideAndRequireNewDwell() {
        val m=ShellGazeMotion();fixate(m,.2f,10,200);assertTrue(m.visible)
        m.advance(451*ms);assertFalse(m.visible)
        m.sample(.4f,0f,2f,460*ms);m.advance(460*ms);assertFalse(m.visible)
        fixate(m,.4f,470,650);assertTrue(m.visible);assertEquals(.4f,m.x,.0001f)
    }
    @Test fun invalidGeometryClearsPriorVisiblePoint() {
        val m=ShellGazeMotion();fixate(m,.2f,10,200)
        m.sample(Float.NaN,0f,2f,210*ms);assertFalse(m.visible)
        fixate(m,.2f,220,420);assertTrue(m.visible)
        m.sample(.2f,0f,0f,430*ms);assertFalse(m.visible)
    }
}
