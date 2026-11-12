package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellFrameHighlightTest {
    private val raw=Vector3(.12f,.08f,0f)
    private val damped=Vector3(-.03f,.01f,0f)

    @Test fun elementHighlightsUseTheRealHitEvenWhileTheBorderLags() {
        assertEquals(raw,frameHighlightPoint(ModelControl.RESIZE_TOP_LEFT,true,raw,damped))
        assertEquals(raw,frameHighlightPoint(ModelControl.DRAG,false,raw,damped))
    }

    @Test fun edgeBorderFollowsTheDampedPointAndFallsBackToTheHit() {
        assertEquals(damped,frameHighlightPoint(ModelControl.MOVE_LEFT,false,raw,damped))
        assertEquals(raw,frameHighlightPoint(ModelControl.MOVE_LEFT,false,raw,null))
    }

    @Test fun noHighlightWithoutAnyPoint() {
        assertNull(frameHighlightPoint(ModelControl.MOVE_TOP,false,null,null))
        assertNull(frameHighlightPoint(ModelControl.RESIZE_TOP_RIGHT,true,null,damped))
    }
}
