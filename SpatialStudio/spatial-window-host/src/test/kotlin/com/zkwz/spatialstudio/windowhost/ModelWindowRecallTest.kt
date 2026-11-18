package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.*
import org.junit.Assert.*
import org.junit.Test

class ModelWindowRecallTest {
    private fun tangent(degrees: Float)=tan(degrees*PI.toFloat()/180f)
    private fun length(v: Vector3)=sqrt(v.x*v.x+v.y*v.y+v.z*v.z)

    @Test fun horizontalAndVerticalLimitsUseHalfOfTheConfirmedTotalFov() {
        for(sign in listOf(-1f,1f))for(distance in listOf(.3f,.9f,7f)) {
            assertFalse(ModelWindowRecall.outsideView(Vector3(sign*tangent(39.9f)*distance,0f,-distance)))
            assertTrue(ModelWindowRecall.outsideView(Vector3(sign*tangent(40f)*distance,0f,-distance)))
            assertFalse(ModelWindowRecall.outsideView(Vector3(0f,sign*tangent(34.9f)*distance,-distance)))
            assertTrue(ModelWindowRecall.outsideView(Vector3(0f,sign*tangent(35f)*distance,-distance)))
        }
    }

    @Test fun diagonalAndRearPositionsCannotPassTheRectangularComfortView() {
        assertTrue(ModelWindowRecall.outsideView(Vector3(tangent(39f),tangent(36f),-1f)))
        assertTrue(ModelWindowRecall.outsideView(Vector3(0f,0f,2f)))
        assertTrue(ModelWindowRecall.outsideView(Vector3(1f,0f,0f)))
        assertFalse(ModelWindowRecall.outsideView(ModelWindowRecall.BELOW.frontOffset(3f)))
    }

    @Test fun recallPreservesTheCurrentRadiusAfterTurningAndMovingTheViewer() {
        val eye=Vector3(3f,1.6f,-2f)
        val turn=Quat(Vector3(0f,1f,0f),1.7f).times(Quat(Vector3(1f,0f,0f),-.6f))
        // A converted owner-space direction need not have unit length.
        for (recall in ModelWindowRecall.entries) {
            val front=turn.rotateVector(recall.frontOffset(1f))*2.5f
            for(radius in listOf(.3f,.9f,3f,7f)) {
                val before=eye+Vector3(radius,0f,0f)
                val after=ModelWindowRecall.recentered(before,eye,front)
                assertEquals(radius,length(after-eye),.00001f)
                val recalledLocal = turn.conjugate().rotateVector(after-eye)
                assertFalse(ModelWindowRecall.outsideView(recalledLocal))
                assertEquals(recall.frontOffset(radius).y,recalledLocal.y,.00001f)
            }
        }
    }
}
