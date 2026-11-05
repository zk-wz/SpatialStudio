package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Regression specifications; compile-only while agent execution of tests is prohibited. */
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
    @Test fun aLargeDragAndReleaseStayWithinEightMeters() {
        val motion=ModelDragMotion(Vector3(0f,0f,-2f),Quat(),0)
        val viewer=Vector3(2f,1f,3f)
        motion.move(Vector3(10f,0f,-80f),1)
        motion.constrain(viewer,8f)
        fun distance(v: Vector3): Float {
            val d=v-viewer
            return kotlin.math.sqrt(d.x*d.x+d.y*d.y+d.z*d.z)
        }
        assertEquals(8f,distance(motion.targetPosition),.0001f)
        motion.release()
        repeat(180) {
            motion.tick((it+1)*16_666_667L);motion.constrain(viewer,8f)
            assertTrue(distance(motion.position)<=8.0001f)
        }
    }
}
