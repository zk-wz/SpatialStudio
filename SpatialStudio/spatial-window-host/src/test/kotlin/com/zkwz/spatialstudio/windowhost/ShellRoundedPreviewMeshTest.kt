package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test
import com.pico.spatial.core.math.Vector3

class ShellRoundedPreviewMeshTest {
    @Test fun everyRimSegmentStaysOnOneTextureEdge() {
        for((width,height) in listOf(1f to .6f,.6f to 1f,2f to .25f,.25f to 2f,1f to 1f)) {
            val mesh=roundedPreviewModel(width,height,.02f)
            val rim=requireNotNull(mesh.uv0).drop(1)
            assertEquals(4,rim.count {it.x in listOf(0f,1f) && it.y in listOf(0f,1f)})
            for((a,b) in rim.zipWithNext()+listOf(rim.last() to rim.first())) {
                assertTrue(a.x==b.x && a.x in listOf(0f,1f) || a.y==b.y && a.y in listOf(0f,1f))
            }
            val points=mesh.positions.drop(1)
            assertTrue(points.all {it.x in -.5f.. .5f && it.y in -.5f.. .5f})
            points.forEach {p ->
                assertTrue(points.any {it==Vector3(-p.x,p.y,0f)})
                assertTrue(points.any {it==Vector3(p.x,-p.y,0f)})
            }
        }
    }

}
