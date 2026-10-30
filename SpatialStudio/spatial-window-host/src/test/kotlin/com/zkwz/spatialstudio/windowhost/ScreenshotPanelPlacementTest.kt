package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ScreenshotPanelPlacementTest {
    @Test fun tooltipStaysWithAnOffWindowButtonRatherThanClampingToTheParent() {
        val left = screenshotTooltipPlacement(ScreenshotPanelPlacement(-76,500,88,88),2f,160,50)
        val right = screenshotTooltipPlacement(ScreenshotPanelPlacement(2300,500,88,88),2f,160,50)
        assertEquals(-112,left.left)
        assertEquals(2264,right.left)
        assertEquals(442,left.top)
        assertEquals(left.top,right.top)
    }
    @Test fun tooltipTracksButtonTranslationAndKeepsItsGapWhenTextChangesSize() {
        val button = ScreenshotPanelPlacement(100,300,88,88)
        val a = screenshotTooltipPlacement(button,2f,100,50)
        val b = screenshotTooltipPlacement(button.copy(left=300,top=500),2f,180,60)
        assertEquals(button.left+button.width/2,a.left+a.width/2)
        assertEquals(200,b.left+b.width/2-(a.left+a.width/2))
        assertEquals(200,b.top+b.height-(a.top+a.height))
    }
    @Test fun sizeBadgeStaysAboveTheSelectionsTopLeftEvenOutsideTheParent() {
        val p = screenshotSizeBadgePlacement(ScreenshotCrop(0,0,1920,1080),24,24,2f,180,48)
        assertEquals(24,p.left)
        assertEquals(-56,p.top)
        assertEquals(180,p.width)
        assertEquals(48,p.height)
    }
    @Test fun sizeBadgeFollowsAnyCropAndGrowsUpwardWithoutMovingItsLeftAnchor() {
        val crop = ScreenshotCrop(37,59,123,87)
        val p = screenshotSizeBadgePlacement(crop,24,24,2f,132,48)
        assertEquals(61,p.left)
        assertEquals(3,p.top)
        val larger = screenshotSizeBadgePlacement(crop.copy(width=900),24,24,2f,200,60)
        assertEquals(p.left,larger.left)
        assertEquals(p.top+p.height,larger.top+larger.height)
        assertEquals(32,24+crop.top-(larger.top+larger.height))
    }
    @Test fun fullWindowSelectionPlacesControlsOutsideItsBottomRatherThanOverTheImage() {
        val p = screenshotPanelPlacement(ScreenshotCrop(0,0,1920,1080),24,24,2f,false)
        assertEquals(1120,p.top)
        assertTrue(p.top > 24+1080)
        assertEquals(96,p.height)
        assertEquals(984,p.width)
        assertEquals(24-96,p.left)
    }
    @Test fun draggingOrExpandingSelectionMovesPanelWithItsLowerEdgeOnly() {
        val crop = ScreenshotCrop(100,200,600,400)
        val first = screenshotPanelPlacement(crop,24,24,2f,true)
        val larger = screenshotPanelPlacement(crop.copy(height=800),24,24,2f,true)
        assertEquals(400,larger.top-first.top)
        assertEquals(first.left,larger.left)
        assertEquals(176,first.height)
    }
    @Test fun narrowWindowsDoNotShrinkTheToolbar() {
        val crop = ScreenshotCrop(30,100,100,200)
        val base = screenshotPanelPlacement(crop,24,24,2f,false)
        assertEquals(96,base.height)
    }
    @Test fun leftAnchorOverhangsByOneButtonPlusAndDoesNotMoveWhenSelectionWidthChanges() {
        val left = screenshotPanelPlacement(ScreenshotCrop(0,100,100,200),24,24,2f,false)
        val right = screenshotPanelPlacement(ScreenshotCrop(1800,100,100,200),24,24,2f,false)
        assertTrue(left.left < 0)
        assertTrue(right.left+right.width > 24+1920)
        assertEquals(24-96,left.left)
        assertEquals(24+1800-96,right.left)
        val wider = screenshotPanelPlacement(ScreenshotCrop(0,100,1000,200),24,24,2f,false)
        assertEquals(left.left,wider.left)
    }
}
