package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

/** Continuous managed-size draft: incremental travel, one absolute size, no packetization drift. */
class ShellSpanDraftTest {
    private val ppm = 400f

    private fun draft(control: ModelControl = ModelControl.RESIZE_RIGHT) =
        ShellSpanDraft(control, 1.12f, .88f, ppm)

    @Test fun oneFrameAndManyFramesProduceTheSameSize() {
        val one = draft()
        one.addLocalDelta(.2f, 0f)
        val many = draft()
        repeat(100) { many.addLocalDelta(.002f, 0f) }
        assertEquals(1.32f, one.widthM, 1e-4f)
        assertEquals(one.widthM, many.widthM, 1e-4f)
    }

    @Test fun reversingDirectionRespondsImmediately() {
        val d = draft()
        d.addLocalDelta(.1f, 0f)
        d.addLocalDelta(-.05f, 0f)
        assertEquals(1.17f, d.widthM, 1e-4f)
        d.addLocalDelta(-1.2f, 0f)
        assertEquals(1f / ppm, d.widthM, 1e-6f)
        d.addLocalDelta(.01f, 0f)
        assertEquals(1f / ppm + .01f, d.widthM, 1e-5f)
    }

    @Test fun theGrabbedCornerKeepsTheOppositeCornerFixed() {
        val right = draft(ModelControl.RESIZE_RIGHT)
        right.addLocalDelta(.2f, 0f)
        assertEquals(.1f, right.anchorShift.x, 1e-4f)
        val left = draft(ModelControl.RESIZE_LEFT)
        left.addLocalDelta(-.2f, 0f)
        assertEquals(1.32f, left.widthM, 1e-4f)
        assertEquals(-.1f, left.anchorShift.x, 1e-4f)
        val top = draft(ModelControl.RESIZE_TOP_RIGHT)
        top.addLocalDelta(0f, .12f)
        assertEquals(1f, top.heightM, 1e-4f)
        assertEquals(.06f, top.anchorShift.y, 1e-4f)
    }

    @Test fun aFixedAxisNeverMoves() {
        val widthOnly = draft(ModelControl.RESIZE_RIGHT)
        widthOnly.addLocalDelta(.5f, 0f)
        assertEquals(.88f, widthOnly.heightM, 0f)
        val heightOnly = draft(ModelControl.RESIZE_TOP_RIGHT)
        heightOnly.addLocalDelta(0f, .5f)
        assertEquals(1.12f, heightOnly.widthM, 1e-4f)
    }

    @Test fun aLongTravelPastTheMinimumDoesNotCreateADeadZone() {
        val d = draft()
        repeat(20) { d.addLocalDelta(-.2f, 0f) }
        assertEquals(1f / ppm, d.widthM, 1e-6f)
        d.addLocalDelta(.02f, 0f)
        assertEquals(1f / ppm + .02f, d.widthM, 1e-5f)
    }
}
