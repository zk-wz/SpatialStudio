package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelWidgetPointerTest {
    private val eye = Vector3.ZERO
    private val head = Quat()
    private val plane = ModelMousePlane(Vector3(.0004f,0f,0f), Vector3(0f,.0004f,0f))
    private fun cursor(start: Vector3, center: Vector3 = start) = ModelGripCursor(start, center, 0, plane) { _,_,_,_ -> }
    private fun assertPoint(expected: Vector3, actual: Vector3) = assertEquals(0f, (expected - actual).length(), .00001f)

    @Test fun notebookBurstUsesTheSdkRayInEitherForwardingOrderAndIgnoresBackgroundDepth() {
        val start = Vector3(0f,0f,-1.111f)
        val previous = start + Vector3(.043f,-.003f,.015f)
        val hit = start + Vector3(.238f,.029f,.043f)
        val burst = Offset(896f,160f)
        for (windowFirst in listOf(true,false)) {
            val grip = cursor(start)
            grip.offer(1, eye, head, null, previous)
            grip.flush()
            val before = grip.point
            if (windowFirst) grip.offer(2, eye, head, burst, null)
            grip.offer(2, eye, head, burst, hit)
            if (!windowFirst) grip.offer(2, eye, head, burst, null)
            grip.flush()
            val expected = hit.normalize() * start.length()
            assertPoint(expected, grip.point)
            assertEquals(.20f, (grip.point - before).length(), .01f)
            grip.offer(3, eye, head, null, hit * 8f)
            grip.flush()
            assertPoint(expected, grip.point)
        }
    }

    @Test fun returningSdkRayRebasesWithoutUndoingOrRepeatingTheRelativeSegment() {
        val start = Vector3(0f,0f,-2f)
        val grip = cursor(start)
        grip.offer(1, eye, head, Offset(400f,0f), null)
        grip.flush()
        val virtual = grip.point
        assertTrue(virtual.x > 0f)
        val recovered = Vector3(-1f,0f,-1f)
        grip.offer(2, eye, head, null, recovered)
        grip.flush()
        assertPoint(virtual, grip.point)
        val next = Vector3(1f,0f,-1f)
        grip.offer(3, eye, head, Offset(-900f,600f), next)
        grip.flush()
        assertTrue(grip.point.x > virtual.x)
        assertEquals(Vector3.dot(recovered.normalize(), next.normalize()),
            Vector3.dot(virtual.normalize(), grip.point.normalize()), .00001f)
        assertEquals(start.length(), grip.point.length(), .00001f)
    }

    @Test fun combinedWheelReportUsesOneTickAndOneRayThenContinuesAtTheNewDepth() {
        val start = Vector3(0f,0f,-2f)
        val grip = cursor(start)
        val aim = Vector3(.4f,.2f,-2f)
        val units = ModelTitleDepthMotion.wheelUnits(-1f)
        grip.offer(1, eye, head, null, start, units)
        grip.offer(1, eye, head, Offset(300f,80f), aim)
        grip.offer(1, eye, head, null, start, units)
        grip.flush()
        assertPoint(aim.normalize() * 2.12f, grip.point)
        grip.offer(1, eye, head, Offset(300f,80f), aim, units)
        grip.offer(2, eye, head, null, start * 4f)
        grip.flush() // Also the final pending packet when release precedes the display frame.
        assertPoint(Vector3(0f,0f,-2.12f), grip.point)
    }

    @Test fun wheelAxisArrivingAfterTheDisplayPassDoesNotRepeatItsMovement() {
        val start = Vector3(0f,0f,-2f)
        val grip = cursor(start)
        val aim = Vector3(.5f,0f,-2f)
        grip.offer(1, eye, head, Offset(50f,0f), aim)
        grip.flush()
        grip.offer(1, eye, head, Offset(50f,0f), start, -1f)
        grip.flush()
        grip.offer(1, eye, head, Offset(50f,0f), start, -1f)
        grip.flush()
        assertPoint(aim.normalize() * 1.88f, grip.point)
    }

    @Test fun resumingAWheelGripDoesNotJumpToTheReplacementContactsFirstHit() {
        val gripPoint = Vector3(.4f,.1f,-2f)
        val resumed = ModelGripCursor(gripPoint, gripPoint, 12, plane, rebaseOptical = true) { _,_,_,_ -> }
        resumed.offer(12_000_000, eye, head, null, Vector3(-1f,0f,-1f), -1f)
        resumed.flush()
        assertPoint(gripPoint * .94f, resumed.point)
    }

    @Test fun wheelLimitsApplyToTheBodyCenterAndReverseWithoutDeadTravel() {
        val center = Vector3(0f,0f,-1f)
        val grab = center + Vector3(.08f,.04f,.10f)
        val offset = grab - center
        val grip = cursor(grab, center)
        fun wheel(t: Long, units: Float) {
            grip.offer(t, eye, head, null, null, units)
            grip.flush()
        }
        repeat(60) { wheel((it+1).toLong(), 4f) }
        assertEquals(ModelWindowLimits.MAX_DISTANCE_M, (grip.point-offset).length(), .0001f)
        wheel(61, -1f)
        assertTrue((grip.point-offset).length() < ModelWindowLimits.MAX_DISTANCE_M)
        repeat(60) { wheel((it+62).toLong(), -4f) }
        assertEquals(ModelWindowLimits.MIN_DISTANCE_M, (grip.point-offset).length(), .00001f)
        wheel(122, 1f)
        assertTrue((grip.point-offset).length() > ModelWindowLimits.MIN_DISTANCE_M)
        assertPoint(grab.normalize(), grip.point.normalize())
    }
}
