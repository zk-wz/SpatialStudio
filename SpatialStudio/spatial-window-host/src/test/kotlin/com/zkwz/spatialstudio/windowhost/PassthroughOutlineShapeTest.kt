package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Test

class PassthroughOutlineShapeTest {
    @Test fun tiltedRectangleWithSoftCornersStillHasFourCorners() {
        // Start partway down a side and release before quite reaching the start.
        val outline = listOf(0f to -.6f, .84f to -.61f, .99f to -.47f, 1f to .44f,
            .85f to .58f, -.84f to .6f, -1f to .46f, -.98f to -.44f, -.83f to -.59f, -.15f to -.6f)
            .map { (x, y) -> tilted(x + y * .15f, y) }

        assertEquals(PassthroughDebugShape.RECTANGLE, classifyPassthroughOutline(outline))
    }

    @Test fun narrowTiltedEllipseRemainsAnEllipse() {
        val outline = List(96) { index ->
            val angle = 2 * PI * index / 96
            tilted(cos(angle).toFloat(), sin(angle).toFloat() * .27f)
        }

        assertEquals(PassthroughDebugShape.ELLIPSE, classifyPassthroughOutline(outline))
    }

    private fun tilted(x: Float, y: Float): Vector3 = Vector3((x - y) * .7071f, (x + y) * .7071f, -1f)
}
