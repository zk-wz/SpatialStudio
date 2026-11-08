package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class ModelOcclusionVisualTest {
    @Test fun leavingEffectGroupDropsMasksAndCancelsWholeWindowFade() {
        val visual=ModelOcclusionVisual()
        visual.coverage(.8f,false,0)
        visual.assignMask(ModelFeatherMask(emptyList(),topology="first"),now=0)
        visual.tick(800_000_000)
        assertEquals(.5f,visual.alpha,0f)
        visual.assignMask(ModelFeatherMask(emptyList(),topology="second"),now=800_000_000)
        assertNotNull(visual.previousMask)
        visual.clearOcclusion()
        assertEquals(1f,visual.alpha,0f)
        assertNull(visual.mask);assertNull(visual.previousMask)
        assertEquals(1f,visual.maskBlend,0f)
        visual.tick(2_000_000_000)
        assertEquals(1f,visual.alpha,0f)
        assertNull(visual.mask);assertNull(visual.previousMask)
    }
    @Test fun wholeWindowUsesSeparateEnterAndExitThresholds() {
        val visual=ModelOcclusionVisual()
        visual.coverage(.34f,false,0);visual.tick(1_000_000_000)
        assertEquals(1f,visual.alpha,0f)
        visual.coverage(.36f,false,1_000_000_000);visual.tick(2_000_000_000)
        assertEquals(.5f,visual.alpha,0f)
        visual.coverage(.32f,false,2_000_000_000);visual.tick(3_000_000_000)
        assertEquals(.5f,visual.alpha,0f)
        visual.coverage(.29f,false,3_000_000_000);visual.tick(4_000_000_000)
        assertEquals(1f,visual.alpha,0f)
    }
    @Test fun wholeWindowFadesAndCanReverseContinuouslyWhenFocused() {
        val visual=ModelOcclusionVisual()
        visual.coverage(.7f,false,0);visual.tick(180_000_000)
        val middle=visual.alpha
        assertTrue(middle>.5f && middle<1f)
        visual.coverage(.7f,true,180_000_000)
        assertEquals(middle,visual.alpha,.0001f)
        visual.tick(900_000_000)
        assertEquals(1f,visual.alpha,0f)
    }
}
