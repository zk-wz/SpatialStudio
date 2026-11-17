package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.tan
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.core.math.Quat
import com.pico.spatial.tracking.hmd.HMDPose

class HandGestureViewTest {
    @Test fun asymmetricRightHorizontalLimitsDoNotChangeTheOtherHandOrVerticalRegion() {
        val rightStart = HandMotionPoint(.9f, 0f, -1f)
        val leftEnd = HandMotionPoint(-1.8f, 0f, -1f)
        assertTrue(HandGestureView.containsHorizontal(rightStart, GestureHand.RIGHT))
        assertFalse(HandGestureView.containsHorizontal(rightStart, GestureHand.LEFT))
        assertFalse(HandGestureView.contains(rightStart))
        assertTrue(HandGestureView.allowsHorizontalStroke(leftEnd, GestureHand.RIGHT))
        assertFalse(HandGestureView.allowsHorizontalStroke(leftEnd, GestureHand.LEFT))
        assertFalse(HandGestureView.allowsStroke(leftEnd))
    }

    @Test fun lateOpeningCanConfirmACentralStrokeButCannotAuthorizeAPeripheralOne() {
        for (central in listOf(true, false)) {
            val model = recognizer()
            val edge = HandMotionPoint(1f, 0f, -.8f)
            for (i in 0..5) assertNull(model.accept(HandMotionPoint(i * .04f, 0f, -.8f), i * 20_000_000L, right,
                palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f),
                viewLocal = if (central) HandMotionPoint(0f, 0f, -.8f) else edge))
            val result = model.accept(HandMotionPoint(.24f, 0f, -.8f), 120_000_000L, right,
                palmTiltDegrees = 90f, pinch = open, viewLocal = edge)
            assertEquals(if (central) GestureDirection.RIGHT else null, result)
        }
    }

    @Test fun theLowerExtensionBelongsOnlyToRightHandHorizontalStrokes() {
        val lower = HandMotionPoint(0f, -.38f, -.45f)
        assertFalse(HandGestureView.contains(lower))
        assertTrue(HandGestureView.containsHorizontal(lower, GestureHand.RIGHT))
        assertFalse(HandGestureView.containsHorizontal(lower, GestureHand.LEFT))
        for (hand in GestureHand.entries) for (direction in GestureDirection.entries) {
            val model = HandSwipeRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS, hand = hand)
            val sign = if (direction == GestureDirection.LEFT || direction == GestureDirection.DOWN) -1f else 1f
            val events = (0..8).mapNotNull { step -> model.accept(
                HandMotionPoint(if (direction.vertical) 0f else sign * step * .03f,
                    if (direction.vertical) sign * step * .03f else 0f, -.45f), step * 20_000_000L, right,
                palmTiltDegrees = if (direction.vertical) 25f else 90f, pinch = open, viewLocal = lower) }
            assertEquals(if (hand == GestureHand.RIGHT && !direction.vertical) listOf(direction) else emptyList<GestureDirection>(), events)
        }
    }

    @Test fun aVerticalStrokeCannotBridgeItsOuterBoundaryThroughTheHorizontalExtension() {
        val model = recognizer()
        assertNull(model.accept(HandMotionPoint(0f, 0f, -.45f), 0L, right,
            palmTiltDegrees = 25f, pinch = open, viewLocal = HandMotionPoint(0f, -.2f, -.45f)))
        assertNull(model.accept(HandMotionPoint(0f, .04f, -.45f), 40_000_000L, right,
            palmTiltDegrees = 25f, pinch = open, viewLocal = HandMotionPoint(0f, -.7f, -.45f)))
        for (i in 0..6) assertNull(model.accept(HandMotionPoint(0f, .24f, -.45f), 100_000_000L + i * 20_000_000L, right,
            palmTiltDegrees = 25f, pinch = open, viewLocal = HandMotionPoint(0f, -.2f, -.45f)))
    }

    private val right = HandMotionPoint(1f, 0f, 0f)
    private val open = HandPinchEvidence(.2f, .9f, .99f)
    private fun recognizer() = HandSwipeRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)

    @Test fun globalPalmAndHeadUseTheSameSpaceUnderTranslationYawAndPitch() {
        val position = Vector3(1f, 2f, 3f)
        val cases = listOf(
            Quat() to HandMotionPoint(1f, 2f, 2f),
            Quat(Vector3(0f, 1f, 0f), Math.PI.toFloat() / 2f) to HandMotionPoint(0f, 2f, 3f),
            Quat(Vector3(1f, 0f, 0f), Math.PI.toFloat() / 6f) to HandMotionPoint(1f, 2.5f, 3f - kotlin.math.sqrt(3f) / 2f))
        for ((rotation, palm) in cases) {
            val local = HandGestureView.relative(palm, HMDPose(position, rotation))!!
            assertEquals(0f, local.x, .0001f); assertEquals(0f, local.y, .0001f)
            assertEquals(-1f, local.z, .0001f); assertTrue(HandGestureView.contains(local))
        }
        assertNull(HandGestureView.relative(cases[0].second, null))
    }

    @Test fun centralRectangleHasIndependentHorizontalAndVerticalLimits() {
        val x = tan(Math.toRadians(35.0)).toFloat()
        val y = tan(Math.toRadians(35.0)).toFloat()
        assertTrue(HandGestureView.contains(HandMotionPoint(x, y, -1f)))
        assertTrue(HandGestureView.contains(HandMotionPoint(-x, -y, -1f)))
        assertFalse(HandGestureView.contains(HandMotionPoint(x + .001f, 0f, -1f)))
        assertFalse(HandGestureView.contains(HandMotionPoint(0f, -y - .001f, -1f)))
        assertFalse(HandGestureView.contains(HandMotionPoint(0f, 0f, 1f)))
        assertFalse(HandGestureView.contains(HandMotionPoint(Float.NaN, 0f, -1f)))
        assertFalse(HandGestureView.contains(null))
        val outer = tan(Math.toRadians(50.0)).toFloat()
        assertTrue(HandGestureView.allowsStroke(HandMotionPoint(outer, -outer, -1f)))
        assertFalse(HandGestureView.allowsStroke(HandMotionPoint(outer + .001f, 0f, -1f)))
    }

    @Test fun allFourDirectionsStillRecognizeInsideTheCentralView() {
        for (direction in GestureDirection.entries) {
            val model = recognizer()
            val sign = if (direction == GestureDirection.LEFT || direction == GestureDirection.DOWN) -1f else 1f
            val events = (0..8).mapNotNull { step ->
                val point = HandMotionPoint(if (direction.vertical) 0f else sign * step * .03f,
                    if (direction.vertical) sign * step * .03f else 0f, -.8f)
                model.accept(point, step * 20_000_000L, right, palmTiltDegrees = if (direction.vertical) 25f else 90f,
                    pinch = open, viewLocal = point)
            }
            assertEquals(listOf(direction), events)
        }
    }

    @Test fun loweringHandsAndHorizontalMovementOutsideOrWithoutTheViewCannotTrigger() {
        for (view in listOf(null, HandMotionPoint(0f, -.5f, -.4f), HandMotionPoint(.5f, 0f, -.4f))) {
            for (vertical in listOf(false, true)) {
                val model = recognizer()
                for (step in 0..8) assertNull(model.accept(HandMotionPoint(if (vertical) 0f else step * .04f,
                    if (vertical) -step * .04f else 0f, -.8f), step * 20_000_000L, right,
                    palmTiltDegrees = if (vertical) 25f else 90f, pinch = open, viewLocal = view))
            }
        }
    }

    @Test fun aRightHorizontalStrokeMayEnterTheCentralRegionUsingItsActualPrecedingMotion() {
        val model = recognizer()
        val events = (0..2).mapNotNull { step -> model.accept(HandMotionPoint(step * .09f, 0f, -.8f),
            step * 40_000_000L, right, palmTiltDegrees = 90f, pinch = open,
            viewLocal = HandMotionPoint(if (step < 2) 1f else 0f, 0f, -.8f)) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
        val stationary = recognizer()
        for (i in 0..8) assertNull(stationary.accept(HandMotionPoint(.2f, 0f, -.8f), i * 20_000_000L, right,
            palmTiltDegrees = 90f, pinch = open, viewLocal = HandMotionPoint(if (i < 4) 1f else 0f, 0f, -.8f)))
    }

    @Test fun leavingTheViewDoesNotForgetACommittedStrokeAndEmitItsReturn() {
        val model = recognizer()
        val events = mutableListOf<GestureDirection>()
        for (step in 0..8) {
            val point = HandMotionPoint(0f, step * .03f, -.8f)
            model.accept(point, step * 20_000_000L, right, palmTiltDegrees = 25f, pinch = open, viewLocal = point)?.let(events::add)
        }
        model.accept(HandMotionPoint(0f, .24f, -.8f), 180_000_000L, right, palmTiltDegrees = 25f,
            pinch = open, viewLocal = HandMotionPoint(1f, .24f, -.8f))?.let(events::add)
        for (step in 0..8) {
            val point = HandMotionPoint(0f, .24f - step * .03f, -.8f)
            model.accept(point, 200_000_000L + step * 20_000_000L, right, palmTiltDegrees = 25f,
                pinch = open, viewLocal = point)?.let(events::add)
        }
        assertEquals(listOf(GestureDirection.UP), events)
    }

    @Test fun crossingTheViewBoundaryDoesNotFabricateAPinchRelease() {
        val model = recognizer()
        model.accept(HandMotionPoint(0f, 0f, -.8f), 0L, right, palmTiltDegrees = 90f,
            pinch = HandPinchEvidence(.9f, .2f), viewLocal = HandMotionPoint(1f, 0f, -.8f))
        for (step in 1..8) {
            val point = HandMotionPoint(step * .03f, 0f, -.8f)
            assertNull(model.accept(point, step * 20_000_000L, right, palmTiltDegrees = 90f,
                pinch = HandPinchEvidence(null, null), viewLocal = point))
        }
        assertEquals(true, model.traceState()["pinching"])
    }

    @Test fun aFistOpeningCannotRecoverAPeripheralStrokeAfterEntering() {
        val model = recognizer()
        for (step in 0..8) assertNull(model.accept(HandMotionPoint(0f, step * .03f, -.8f), step * 20_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f, .5f),
            viewLocal = HandMotionPoint(0f, -.5f, -.4f)))
        for (step in 0..8) assertNull(model.accept(HandMotionPoint(0f, .24f, -.8f), 180_000_000L + step * 20_000_000L,
            right, palmTiltDegrees = 25f, pinch = open, viewLocal = HandMotionPoint(0f, 0f, -.8f)))
    }

    @Test fun aPendingHorizontalConfirmationCannotSurviveLeavingTheOuterView() {
        val model = recognizer()
        for (step in 0..6) {
            val point = HandMotionPoint(0f, step * .03f, -.8f)
            assertNull(model.accept(point, step * 40_000_000L, right, palmTiltDegrees = 70f, pinch = open, viewLocal = point))
        }
        for (step in 1..4) {
            val point = HandMotionPoint(-step * .03f, .18f, -.8f)
            assertNull(model.accept(point, 240_000_000L + step * 20_000_000L, right, palmTiltDegrees = 70f, pinch = open, viewLocal = point))
        }
        assertEquals("axis_confirmation", model.traceState()["phase"])
        assertNull(model.accept(HandMotionPoint(-.12f, .18f, -.8f), 340_000_000L, right, palmTiltDegrees = 70f,
            pinch = open, viewLocal = HandMotionPoint(1f, .18f, -.8f)))
        for (step in 0..8) {
            val point = HandMotionPoint(-.12f, .18f, -.8f)
            assertNull(model.accept(point, 360_000_000L + step * 20_000_000L, right, palmTiltDegrees = 70f, pinch = open, viewLocal = point))
        }
    }

    @Test fun allFourStrokesCanStartCentrallyAndFinishOutsideTheStartBox() {
        for (direction in GestureDirection.entries) {
            val model = recognizer()
            val sign = if (direction == GestureDirection.LEFT || direction == GestureDirection.DOWN) -1f else 1f
            val events = (0..8).mapNotNull { step ->
                val progress = sign * (.2f + step * .03f)
                val point = HandMotionPoint(if (direction.vertical) 0f else progress,
                    if (direction.vertical) progress else 0f, -.4f)
                model.accept(point, step * 20_000_000L, right, palmTiltDegrees = if (direction.vertical) 25f else 90f,
                    pinch = open, viewLocal = point)
            }
            assertEquals(listOf(direction), events)
        }
    }

    @Test fun motionOnlyInTheOuterBoxCannotColdStartAShortcut() {
        for (view in listOf(HandMotionPoint(.4f, 0f, -.4f), HandMotionPoint(0f, -.4f, -.4f))) {
            assertFalse(HandGestureView.contains(view)); assertTrue(HandGestureView.allowsStroke(view))
            val model = recognizer()
            for (step in 0..8) assertNull(model.accept(HandMotionPoint(0f, -step * .04f, -.8f),
                step * 20_000_000L, right, palmTiltDegrees = 25f, pinch = open, viewLocal = view))
        }
    }

    @Test fun fistOpeningOutsideTheStartBoxRetainsTheSameCentralStroke() {
        for (sign in listOf(-1f, 1f)) {
            val model = recognizer()
            for (step in 0..8) {
                val point = HandMotionPoint(0f, sign * (.2f + step * .03f), -.4f)
                assertNull(model.accept(point, step * 20_000_000L, right, palmTiltDegrees = 25f,
                    pinch = HandPinchEvidence(.9f, .2f, .5f), viewLocal = point))
            }
            val point = HandMotionPoint(0f, sign * .45f, -.4f)
            assertFalse(HandGestureView.contains(point)); assertTrue(HandGestureView.allowsStroke(point))
            assertEquals(if (sign < 0) GestureDirection.DOWN else GestureDirection.UP,
                model.accept(point, 180_000_000L, right, palmTiltDegrees = 80f, pinch = open, viewLocal = point))
        }
    }

    @Test fun turningThePalmJustAfterLeavingTheStartBoxKeepsTheCentralOrigin() {
        for (sign in listOf(-1f, 1f)) {
            val model = recognizer()
            val events = (0..8).mapNotNull { step ->
                val point = HandMotionPoint(0f, sign * (.2f + step * .03f), -.4f)
                model.accept(point, step * 20_000_000L, right, palmTiltDegrees = if (step < 3) 70f else 25f,
                    pinch = open, viewLocal = point)
            }
            assertEquals(listOf(if (sign < 0) GestureDirection.DOWN else GestureDirection.UP), events)
        }
    }

    @Test fun anAlreadyValidHorizontalCandidateCanConfirmInTheOuterBox() {
        val model = recognizer()
        val events = mutableListOf<GestureDirection>()
        for (step in 0..6) {
            val point = HandMotionPoint(0f, step * .03f, -.8f)
            assertNull(model.accept(point, step * 40_000_000L, right, palmTiltDegrees = 70f, pinch = open, viewLocal = point))
        }
        for (step in 1..4) {
            val point = HandMotionPoint(-step * .03f, .18f, -.8f)
            assertNull(model.accept(point, 240_000_000L + step * 20_000_000L, right, palmTiltDegrees = 70f, pinch = open, viewLocal = point))
        }
        val view = HandMotionPoint(.8f, .18f, -.8f)
        assertFalse(HandGestureView.contains(view)); assertTrue(HandGestureView.allowsStroke(view))
        for (step in 0..8) model.accept(HandMotionPoint(-.12f, .18f, -.8f), 340_000_000L + step * 20_000_000L,
            right, palmTiltDegrees = 70f, pinch = open, viewLocal = view)?.let(events::add)
        assertEquals(listOf(GestureDirection.LEFT), events)
    }
}
