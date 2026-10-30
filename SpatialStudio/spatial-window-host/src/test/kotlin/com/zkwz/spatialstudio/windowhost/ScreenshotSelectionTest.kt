package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ScreenshotSelectionTest {
    @Test fun thinEdgesCanBeResizedBetweenHandlesWithoutClaimingNearbyBlankPixels() {
        val crop = ScreenshotCrop(100,100,300,200)
        assertEquals(ScreenshotHandle.TOP,screenshotHandleAt(crop,170f,100f,8f,2f))
        assertEquals(ScreenshotHandle.LEFT,screenshotHandleAt(crop,100f,150f,8f,2f))
        assertEquals(ScreenshotHandle.RIGHT,screenshotHandleAt(crop,400f,150f,8f,2f))
        assertEquals(ScreenshotHandle.BOTTOM,screenshotHandleAt(crop,170f,300f,8f,2f))
        assertNull(screenshotHandleAt(crop,170f,92f,8f,2f))
        assertNull(screenshotHandleAt(crop,170f,108f,8f,2f))
        assertNull(screenshotHandleAt(crop,120f,120f,8f,2f))
    }
    @Test fun handleHitAreaTracksTheVisibleSquareRatherThanAnEnlargedCircle() {
        val crop = ScreenshotCrop(100,100,300,200)
        assertEquals(ScreenshotHandle.TOP_LEFT,screenshotHandleAt(crop,107f,107f,8f,2f))
        assertNull(screenshotHandleAt(crop,110f,110f,8f,2f))
        assertNull(screenshotHandleAt(crop,80f,80f,8f,2f))
        assertNull(screenshotHandleAt(crop,Float.NaN,100f,8f,2f))
    }
    @Test fun overlappingTouchAreasStillSelectEachOfEightNearestHandles() {
        val crop = ScreenshotCrop(100,100,24,24)
        for(handle in ScreenshotHandle.entries.filter { it != ScreenshotHandle.MOVE }) {
            val x = when(handle.horizontal) {-1 -> 100f; 1 -> 124f; else -> 112f}
            val y = when(handle.vertical) {-1 -> 100f; 1 -> 124f; else -> 112f}
            assertEquals(handle,screenshotHandleAt(crop,x,y,36f))
        }
        assertNull(screenshotHandleAt(crop,500f,500f,36f))
    }

    @Test fun everyHandleMovesOnlyItsOwnEdgesAndKeepsOppositeEdgesFixed() {
        val original = ScreenshotCrop(100,100,300,200)
        for (handle in ScreenshotHandle.entries.filter { it != ScreenshotHandle.MOVE }) {
            val result = screenshotResize(original,handle,20,-30,800,600)
            assertEquals(if (handle.horizontal < 0) 120 else 100, result.left)
            assertEquals(if (handle.horizontal > 0) 420 else 400, result.right)
            assertEquals(if (handle.vertical < 0) 70 else 100, result.top)
            assertEquals(if (handle.vertical > 0) 270 else 300, result.bottom)
        }
    }
    @Test fun resizeClampsAtImageAndMinimumWithoutFlippingOrLosingPixels() {
        val original = ScreenshotCrop(100,100,300,200)
        assertEquals(ScreenshotCrop(0,0,400,300),screenshotResize(original,ScreenshotHandle.TOP_LEFT,-500,-500,800,600))
        assertEquals(ScreenshotCrop(100,100,700,500),screenshotResize(original,ScreenshotHandle.BOTTOM_RIGHT,999,999,800,600))
        assertEquals(ScreenshotCrop(384,284,16,16),screenshotResize(original,ScreenshotHandle.TOP_LEFT,999,999,800,600))
        assertEquals(ScreenshotCrop(100,100,16,16),screenshotResize(original,ScreenshotHandle.BOTTOM_RIGHT,-999,-999,800,600))
    }
    @Test fun movingPreservesSizeAndIncrementalResizeUsesGestureOrigin() {
        val original = ScreenshotCrop(100,100,300,200)
        assertEquals(ScreenshotCrop(500,0,300,200),screenshotResize(original,ScreenshotHandle.MOVE,999,-999,800,600))
        val shrunk = screenshotResize(original,ScreenshotHandle.RIGHT,-100,0,800,600)
        assertEquals(original,screenshotResize(shrunk,ScreenshotHandle.RIGHT,100,0,800,600))
    }

    @Test fun genericMouseAndTouchDuplicatesProduceOneCompleteDrag() {
        val pointer = ScreenshotPointer()
        assertEquals(0, pointer.normalize(11, 1))
        assertNull(pointer.normalize(0, 0))
        assertEquals(2, pointer.normalize(7, 0))
        assertEquals(1, pointer.normalize(12, 1))
        assertNull(pointer.normalize(1, 0))
        assertEquals(7, pointer.normalize(7, 0))
    }
    @Test fun unknownAndSideButtonsCannotBecomePrimaryClicks() {
        val pointer = ScreenshotPointer()
        assertNull(pointer.normalize(11, 0))
        assertNull(pointer.normalize(11, 8))
        assertNull(pointer.normalize(12, 0))
        assertFalse(pointer.isDown)
    }
    @Test fun cancellationAndFocusRetirementAllowTheNextGesture() {
        val pointer = ScreenshotPointer()
        assertEquals(0, pointer.normalize(0, 0))
        assertNull(pointer.normalize(11, 1))
        assertEquals(3, pointer.normalize(3, 0))
        assertFalse(pointer.isDown)
        assertEquals(0, pointer.normalize(11, 1))
        pointer.reset()
        assertNull(pointer.normalize(12, 1))
        assertEquals(0, pointer.normalize(0, 0))
    }
    @Test fun nestedTargetsPreferSmallestAndAllowParentSelectionWithoutDuplicates() {
        val full = ScreenshotCrop(0, 0, 1000, 800)
        val panel = ScreenshotCrop(50, 50, 400, 300)
        val button = ScreenshotCrop(100, 100, 80, 30)
        val targets = listOf(full, panel, button, button)
        assertEquals(button, screenshotTarget(targets, 110f, 110f))
        assertEquals(panel, screenshotTarget(targets, 110f, 110f, 1))
        assertEquals(full, screenshotTarget(targets, 110f, 110f, 99))
        assertEquals(full, screenshotTarget(targets, 900f, 700f))
        assertNull(screenshotTarget(targets, Float.NaN, 110f))
        assertNull(screenshotTarget(targets, 1000f, 800f))
    }
    @Test fun reverseDragAndFractionalEdgesKeepAllSelectedPixels() {
        assertEquals(ScreenshotCrop(10, 20, 31, 41), screenshotCrop(40.2f, 60.7f, 10.8f, 20.1f, 100, 100))
    }
    @Test fun selectionClampsToSourceAndRejectsEmptyOrInvalidInput() {
        assertEquals(ScreenshotCrop(0, 0, 100, 80), screenshotCrop(-20f, -10f, 150f, 90f, 100, 80))
        assertNull(screenshotCrop(10f, 10f, 10f, 10f, 100, 80))
        assertNull(screenshotCrop(Float.NaN, 10f, 30f, 40f, 100, 80))
        assertNull(screenshotCrop(110f, 90f, 120f, 100f, 100, 80))
    }
}
