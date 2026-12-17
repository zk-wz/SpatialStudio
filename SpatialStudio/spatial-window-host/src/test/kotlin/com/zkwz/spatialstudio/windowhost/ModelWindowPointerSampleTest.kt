package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class ModelWindowPointerSampleTest {
    @Test fun openingOverTheGridAndCrossingTitlePartsDoesNotMeanLeavingTheWindow() {
        val id=WindowId("hover-cycle")
        val grid=ModelPointerHoverTarget(10,id,chrome=false,control=true)
        val title=ModelPointerHoverTarget(20,id,chrome=true,control=true)
        val button=ModelPointerHoverTarget(30,id,chrome=true,control=false)
        assertTrue("opening can replace the hovered grid",title.continues(grid))
        assertTrue("moving to a button keeps the same chrome",button.continues(title))
        assertTrue("moving back keeps the same chrome",title.continues(button))
        assertTrue("same native control survives proxy Exit",grid.continues(grid))
        assertFalse("leaving chrome for the grid must end hover",grid.continues(title))
        assertFalse("another window is a departure",button.copy(window=WindowId("other")).continues(title))
        assertFalse("an Exit cannot create an initial approach",title.continues(null))
    }

    @Test fun localPathExitsCannotCloseChromeAfterTheWindowAlreadyObservedTheSamePacket() {
        val motion=ModelChromeMotion()
        var expanded=true
        motion.update(expanded,0,false)
        // Every physical Window move can be followed by a local path Exit with the same
        // device, pointer, source and timestamp. Exercise longer than leave + close.
        for(time in 16L..960L step 16L) {
            expanded=true
            val window=ModelWindowPointerSample(7,2,8194,time)
            if(!window.supersedes(7,2,8194,time))expanded=false
            val progress=motion.update(expanded,time*1_000_000,false)
            if(time>=320L)assertEquals("a path Exit must not reverse reveal",1f,progress,0f)
        }
        // A genuinely newer packet is still processed, so departure can close the bar.
        val window=ModelWindowPointerSample(7,2,8194,960)
        assertFalse(window.supersedes(7,2,8194,976))
        motion.update(false,976_000_000,false)
        assertEquals(0f,motion.update(false,976_000_000+ModelChromeMotion.CLOSE_NS,false),0f)
    }

    @Test fun crossingTheBodyMarginAndTitleGapKeepsThePointerOnTheSameWindow() {
        val window=WindowId("body-to-handle")
        val body=ModelPointerHoverTarget(1,window,chrome=false,control=false)
        val margin=body.copy(entity=2,support=ModelPointerSupport.BODY_MARGIN)
        val gap=body.copy(entity=3,support=ModelPointerSupport.TITLE_GAP)
        val handle=body.copy(entity=4,chrome=true,control=true)
        assertTrue(margin.continues(body))
        assertTrue(gap.continues(margin))
        assertTrue(handle.continues(gap))
        assertTrue(gap.continues(handle))
        assertTrue(margin.continues(gap))
        assertFalse(gap.copy(window=WindowId("other")).continues(handle))
    }

    @Test fun crossingFromTheBodyToAnActualResizeCornerKeepsTheWindowApproach() {
        val body=ModelPointerHoverTarget(1,WindowId("body-to-corner"),chrome=false,control=false)
        val margin=body.copy(entity=2,support=ModelPointerSupport.BODY_MARGIN)
        val corner=body.copy(entity=3,control=true,resize=true)
        assertTrue(corner.continues(body))
        assertTrue(corner.continues(margin))
        assertTrue(corner.copy(entity=4).continues(corner))
        val other = ModelPointerHoverTarget(5, WindowId("other"), chrome=false, control=true, resize=true)
        assertFalse(other.continues(body))
        assertFalse(corner.continues(null))

        // The translation panel shares the content window, but owns its own resize frame.
        val panel = body.copy(entity=6, resizeOwner="translation")
        val panelCorner = panel.copy(entity=7, control=true, resize=true)
        assertTrue(panelCorner.continues(panel))
        assertFalse(panelCorner.continues(body))
        assertFalse(corner.continues(panel))
    }

    @Test fun orderingDoesNotDiscardAnotherDevicePointerOrSourceAndRejectsOlderDuplicates() {
        val window=ModelWindowPointerSample(7,2,8194,500)
        assertTrue(window.supersedes(7,2,8194,499))
        assertFalse(window.supersedes(8,2,8194,500))
        assertFalse(window.supersedes(7,3,8194,500))
        assertFalse(window.supersedes(7,2,4098,500))
    }
}
