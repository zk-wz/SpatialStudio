package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class ScreenshotTextTransformTest {
    @Test fun rotationFollowsPointerContinuouslyWithoutStepQuantization() {
        val angle = Math.toRadians(37.5)
        val result = screenshotTextTransform(ScreenshotTextTransform(1.3f, 12f),ScreenshotTextHandle.ROTATE,
            100f,100f,200f,100f,100f+100f*cos(angle).toFloat(),100f+100f*sin(angle).toFloat())
        assertEquals(49.5f,result.rotation,0.001f)
        assertEquals(1.3f,result.scale,0f)
    }
    @Test fun rotatedTextScalesRadiallyAroundItsOwnCenterAndKeepsAngle() {
        val initial = ScreenshotTextTransform(2f,-42.3f)
        val result = screenshotTextTransform(initial,ScreenshotTextHandle.SCALE,100f,100f,130f,140f,160f,180f)
        assertEquals(4f,result.scale,0.001f);assertEquals(initial.rotation,result.rotation,0f)
        assertEquals(8f,screenshotTextTransform(initial,ScreenshotTextHandle.SCALE,100f,100f,130f,140f,9999f,9999f).scale,0f)
    }
    @Test fun crossingAngleBoundaryIsSmallAndInvalidGeometryCannotJumpText() {
        val initial = ScreenshotTextTransform(1f,20f)
        val result = screenshotTextTransform(initial,ScreenshotTextHandle.ROTATE,0f,0f,-100f,1f,-100f,-1f)
        assertTrue(abs(result.rotation-20f)<2)
        assertEquals(initial,screenshotTextTransform(initial,ScreenshotTextHandle.SCALE,0f,0f,0f,0f,100f,100f))
        assertEquals(initial,screenshotTextTransform(initial,ScreenshotTextHandle.ROTATE,0f,0f,100f,0f,Float.NaN,0f))
    }
}
