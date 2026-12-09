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

    @Test fun nativeAndStagePacketsMatchTheOrdinaryTitleDriverInEitherOrder() {
        val start = Vector3(0f,0f,-1.111f)
        val previous = start + Vector3(.043f,-.003f,.015f)
        val hit = start + Vector3(.238f,.029f,.043f)
        val burst = Offset(896f,160f)
        for (windowFirst in listOf(true,false)) {
            val grip = cursor(start)
            val title = checkNotNull(ModelTitleDepthMotion.begin(ShellPose(start), eye, Vector3.ZERO, head, plane))
            title.continuedWheelPosition(ModelTitleCursorRay(eye, start))
            title.continuedWheelPosition(ModelTitleCursorRay(eye, previous))
            title.pointerMove(burst) { ModelTitleCursorRay(eye, hit) }
            grip.offer(1, eye, head, null, previous); grip.flush()
            if (windowFirst) grip.offer(2, eye, head, burst, null)
            grip.offer(2, eye, head, burst, hit)
            if (!windowFirst) grip.offer(2, eye, head, burst, null)
            grip.flush()
            assertPoint(title.targetGrabPoint, grip.point)
        }
    }

    @Test fun staleSdkRayCannotFreezeRelativeMouseAfterWheel() {
        val start = Vector3(0f,0f,-2f)
        val grip = cursor(start)
        grip.offer(1, eye, head, null, start, 2f); grip.flush()
        val far = grip.advance(1f/90f, finish = true)
        assertTrue(far.scale > 1f)
        grip.clearProjectedPointer()
        grip.offer(2, eye, head, Offset(400f,0f), start); grip.flush()
        val moved = grip.advance(1f/90f, finish = true)
        assertTrue(moved.position.x > far.position.x)
        grip.offer(3, eye, head, Offset(-400f,0f), start); grip.flush()
        assertTrue(grip.advance(1f/90f, finish = true).position.x < moved.position.x)
    }

    @Test fun groundedMouseIgnoresAnAbsoluteOnlyRehitButStillConsumesPhysicalMotion() {
        val start=ShellPose(Vector3(0f,-.3f,-2f))
        val driver=checkNotNull(ModelTitleDepthMotion.begin(start,eye,Vector3.ZERO,head,plane))
        driver.pointerMove(Offset(20f,0f)) { null }
        val actual=driver.advance(1f/90f,finish=true)
        driver.constrainTo(actual)
        val point=driver.targetGrabPoint
        driver.clearProjectedPointer()
        driver.continuedWheelPosition(ModelTitleCursorRay(eye,Vector3(0f,-1f,-4f)))
        driver.continuedWheelPosition(ModelTitleCursorRay(eye,Vector3(1f,-1f,-6f)))
        assertPoint(point,driver.targetGrabPoint)
        driver.pointerMove(Offset(40f,0f)) { ModelTitleCursorRay(eye,Vector3(-8f,-1f,-4f)) }
        assertTrue(driver.targetGrabPoint.x>point.x)
    }

    @Test fun combinedWheelReportUsesOneTickAndOneRelativeStep() {
        val start = Vector3(0f,0f,-2f)
        val grip = cursor(start)
        val aim = Vector3(.4f,.2f,-2f)
        val step = Offset(300f,80f)
        val units = ModelTitleDepthMotion.wheelUnits(-1f)
        val title = checkNotNull(ModelTitleDepthMotion.begin(ShellPose(start), eye, Vector3.ZERO, head, plane))
        title.pointerMove(step) { ModelTitleCursorRay(eye, aim) }; title.queue(units)
        grip.offer(1, eye, head, null, start, units)
        grip.offer(1, eye, head, step, aim)
        grip.offer(1, eye, head, null, start, units); grip.flush()
        grip.offer(1, eye, head, step, aim, units); grip.flush()
        assertPoint(title.targetGrabPoint, grip.point)
    }

    @Test fun wheelAxisArrivingAfterTheDisplayPassDoesNotRepeatItsMovement() {
        val start = Vector3(0f,0f,-2f)
        val grip = cursor(start)
        val aim = Vector3(.5f,0f,-2f)
        val step = Offset(50f,0f)
        grip.offer(1, eye, head, step, aim); grip.flush()
        val before = grip.point
        grip.offer(1, eye, head, step, start, -1f); grip.flush()
        grip.offer(1, eye, head, step, start, -1f); grip.flush()
        assertPoint(before * .94f, grip.point)
    }

    @Test fun resumingAWheelGripDoesNotJumpToTheReplacementContactsFirstHit() {
        val gripPoint = Vector3(.4f,.1f,-2f)
        val resumed = ModelGripCursor(gripPoint, gripPoint, 12, plane, rebaseOptical = true) { _,_,_,_ -> }
        resumed.offer(12_000_000, eye, head, null, Vector3(-1f,0f,-1f), -1f)
        resumed.flush()
        assertPoint(gripPoint * .94f, resumed.point)
    }

    @Test fun wheelLimitsApplyToTheScaledBodyCenterAndReverseWithoutDeadTravel() {
        val center = Vector3(0f,0f,-1f)
        val grab = center + Vector3(.08f,.04f,.10f)
        val grip = cursor(grab, center)
        var time = 0L
        fun wheel(units: Float): ShellPose {
            grip.offer(++time, eye, head, null, null, units); grip.flush()
            return grip.advance(1f/90f, finish = true)
        }
        repeat(60) { wheel(4f) }
        val far = grip.advance(1f/90f, finish = true)
        assertEquals(ModelWindowLimits.MAX_DISTANCE_M, far.position.length(), .001f)
        assertTrue(far.scale > 1f)
        assertTrue(wheel(-1f).position.length() < far.position.length())
        repeat(60) { wheel(-4f) }
        val near = grip.advance(1f/90f, finish = true)
        assertEquals(ModelWindowLimits.MIN_DISTANCE_M, near.position.length(), .001f)
        assertTrue(wheel(1f).position.length() > near.position.length())
    }
}
