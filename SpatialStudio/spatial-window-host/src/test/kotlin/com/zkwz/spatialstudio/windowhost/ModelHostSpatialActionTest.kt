package com.zkwz.spatialstudio.windowhost

import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test

class ModelHostSpatialActionTest {
    @Test fun alreadyPressedFirstSampleStartsExactlyOneContact() {
        assertEquals(MotionEvent.ACTION_DOWN,modelHostSpatialAction(true,false,false))
        assertEquals(MotionEvent.ACTION_MOVE,modelHostSpatialAction(true,false,true))
        assertEquals(MotionEvent.ACTION_UP,modelHostSpatialAction(false,false,true))
        assertNull(modelHostSpatialAction(false,false,false))
    }
    @Test fun explicitUpWinsOverStalePressedState() {
        assertEquals(MotionEvent.ACTION_UP,modelHostSpatialAction(true,true,true))
        assertNull(modelHostSpatialAction(true,true,false))
    }
    @Test fun unpressedHoverNeverStartsContact() {
        assertNull(modelHostSpatialAction(false,false,false))
        assertNull(modelHostSpatialAction(false,true,false))
    }
}
