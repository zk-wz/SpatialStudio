package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import org.junit.Assert.*
import org.junit.Test

/** Compile-only specifications; device and host execution require separate session authorization. */
class ModelPinnedFocusMotionTest {
    @Test fun lateralDragCannotReversePinnedReferenceDepths() {
        val forward=Vector3(0f,0f,-1f)
        for(point in listOf(Vector3(0f,0f,-2f),Vector3(6f,3f,-2f),Vector3(-8f,-5f,-4f))) {
            val bias=ModelPinnedSort.bias(point,forward,.25f,.015f)
            val projected=-point.z-bias
            assertEquals(.235f,projected,.00001f)
            assertTrue(projected>0f && projected<.5f)
        }
    }
    @Test fun sortingUsesTheCurrentHeadAxisAndKeepsChildrenOnTheVisibleSide() {
        val bias=ModelPinnedSort.bias(Vector3(3f,2f,8f),Vector3(1f,0f,0f),.02f,1f)
        assertEquals(.015f,3f-bias,.00001f)
    }
    @Test fun repeatedFocusDoesNotRestartOrDropAnOngoingCrossfade() {
        val motion=ModelPinnedFocusMotion()
        motion.begin("A",0);motion.tick(110_000_000,setOf("A","B"))
        val middle=motion.alpha("A")
        assertEquals(.575f,middle,.00001f)
        motion.begin("A",110_000_000)
        assertEquals(middle,motion.alpha("A"),0f)
        assertEquals(1f,motion.alpha("B"),0f)
        motion.tick(220_000_000,setOf("A","B"))
        assertEquals(1f,motion.alpha("A"),0f)
    }
    @Test fun hiddenOrUnpinnedWindowsDiscardTheirCrossfade() {
        val motion=ModelPinnedFocusMotion()
        motion.begin("A",0);motion.tick(30_000_000,emptySet())
        assertEquals(1f,motion.alpha("A"),0f)
        motion.begin("B",40_000_000);motion.tick(40_000_000,setOf("B"))
        assertTrue(motion.alpha("B")>0f && motion.alpha("B")<1f)
    }
}
