package com.zkwz.spatialstudio.windowhost

import androidx.compose.ui.geometry.Offset
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelTitleDepthMotionTest {
    private val eye = Vector3(.2f, 1.5f, 0f)
    private val start = ShellPose(Vector3(.7f, 1.8f, -2f), Quat(0f, .17364818f, 0f, .98480775f), .85f)
    private val pivot = Vector3(.27f, -.42f, .008f)
    private val grabbed = start.compose(ShellPose(pivot)).position

    @Test fun objectDistanceCompensationIsGentlerButUsesTheSameStableReference() {
        val objectScale = ModelDistanceScale(1f, 1f, ModelDistanceProfile.OBJECT)
        val windowScale = ModelDistanceScale(1f, 1f)
        val start = ShellPose(Vector3(0f,0f,-1f))
        val motion = checkNotNull(ModelTitleDepthMotion.begin(start, Vector3.ZERO, Vector3.ZERO,
            distanceScale = objectScale, scaleRange = .5f..2f))
        assertEquals(1.1888889f, windowScale.factor(1.2125f), .0001f) // ordinary ADSR
        assertEquals(1.249f, objectScale.factor(2f), .001f)
        assertEquals(objectScale.factor(2f), motion.floorSight().scaleAt(2f), .0001f)
        repeat(12) { motion.queue(1f) }
        val far = motion.advance(1f/90f, finish = true)
        assertEquals(objectScale.factor(far.position.length()), far.scale, .0001f)
        assertEquals(1f, objectScale.factor(1f), 0f)
    }

    @Test fun cappedSizeDoesNotBecomeTheNextGrabsReference() {
        val reference = ModelDistanceScale(2f, 1f)
        val origin = Vector3.ZERO
        val first = ShellPose(Vector3(0f, 0f, -2f), scale = 1f)
        val range = .5f..2f
        fun grab(pose: ShellPose) = checkNotNull(ModelTitleDepthMotion.begin(pose, origin, Vector3.ZERO,
            scaleRange = range, distanceScale = reference))
        val outward = grab(first)
        repeat(60) { outward.queue(4f) }
        val far = outward.advance(1f / 90f, finish = true)
        assertEquals(2f, far.scale, .0001f)
        val inward = grab(far)
        repeat(60) { inward.queue(-4f) }
        val near = inward.advance(1f / 90f, finish = true)
        assertEquals(.5f, near.scale, .0001f)
        assertEquals(1f, grab(near).scaleAt(2f), .0001f)
        assertEquals(1f, grab(far).scaleAt(2f), .0001f)
        assertEquals(2f, reference.referenceDistance!!, 0f)
        assertEquals(1f, reference.baseScale, 0f)
    }

    @Test fun openedPanelDoesNotChangeBodyDistanceCompensation() {
        val origin = Vector3.ZERO
        val body = ShellPose(Vector3(0f, 0f, -2f), scale = 1f)
        val frame = WidgetGripFrame.from(ContactBounds(Vector3(0f,-.2f,-.1f),Vector3(.8f,.2f,.1f)))
        val group = frame.groupPose(body)
        val pivot = group.relative(ShellPose(body.position)).position
        val reference = ModelDistanceScale(2f,1f)
        val range = .5f..2f
        val motion = checkNotNull(ModelTitleDepthMotion.begin(group, origin, pivot,
            scaleRange = range, distanceScale = reference, bodyOffset = frame.bodyOffset))
        repeat(5) { motion.queue(1f) }
        val result = frame.bodyFrom(motion.advance(1f / 90f, finish = true))
        assertEquals(reference.factor(result.position.length()).coerceIn(range), result.scale, .0001f)
        val hand = frame.scaledBody(group.copy(position = Vector3(.7f,0f,-3f)),origin,reference,range)
        assertEquals(reference.factor(hand.position.length()).coerceIn(range),hand.scale,.0001f)
    }

    @Test fun pressProjectsToTheRotatedTitlePlaneEvenIfHitDepthDiffers() {
        val reportedHit = eye + (grabbed - eye) * .25f
        val captured = checkNotNull(ModelTitleDepthMotion.localPivot(start, eye, reportedHit, pivot.z))
        assertEquals(0f, length(captured - pivot), .00001f)
    }

    @Test fun navigationSphereGripKeepsItsActualDepthAndUsesWindowWheelScaling() {
        val localGrip = Vector3(.01f,-.25f,.055f)
        val sphereHit = start.compose(ShellPose(localGrip)).position
        val captured = start.relative(ShellPose(sphereHit)).position
        val motion = checkNotNull(ModelTitleDepthMotion.begin(start, eye, captured))
        assertEquals(0f, length(captured-localGrip), .00001f)
        assertTrue(motion.queue(1f))
        val moved = motion.advance(1f/90f, finish = true)
        assertTrue(length(moved.position-eye)>length(start.position-eye))
        assertTrue(moved.scale>start.scale)
        val oldDirection=(sphereHit-eye)/length(sphereHit-eye)
        val newGrip=moved.compose(ShellPose(localGrip)).position-eye
        assertEquals(0f,length(newGrip/length(newGrip)-oldDirection),.0001f)
    }

    @Test fun nativeWheelStepFeedsTheSameThirtyPercentFollowAtNearAndFarDistances() {
        listOf(1f, 2f, 10f).forEach { distance ->
            val start = ShellPose(Vector3(0f, 0f, -distance))
            val motion = checkNotNull(ModelTitleDepthMotion.begin(start, Vector3.ZERO, Vector3.ZERO))
            assertTrue(motion.queue(1f))
            assertEquals(start, motion.advance(0f))
            assertEquals(distance * 1.018f, length(motion.advance(1f / 90f).position), .00002f)
            assertEquals(distance * 1.06f, length(settle(motion).position), .00003f)
        }
    }

    @Test fun keyboardUsesTheSameQueuedFollowAndKeepsItsOwnDistanceBounds() {
        val initial = ShellPose(Vector3(0f, -.2f, -.8f), scale=.56f)
        val localHandle = Vector3(0f, -.18f, 0f)
        val ray = initial.compose(ShellPose(localHandle)).position
        val motion = checkNotNull(ModelTitleDepthMotion.begin(initial, Vector3.ZERO, localHandle,
            minimumDistance=ModelKeyboard.MIN_DISTANCE, maximumDistance=ModelKeyboard.MAX_DISTANCE))
        repeat(20) { motion.queue(4f) }
        assertEquals(initial, motion.advance(0f))
        val first = motion.advance(1f / 90f)
        assertTrue(length(first.position) > length(initial.position))
        assertTrue(length(first.position) < ModelKeyboard.MAX_DISTANCE)
        val far = settle(motion)
        assertEquals(ModelKeyboard.MAX_DISTANCE, length(far.position), .0001f)
        assertEquals(ModelDistanceScale(length(initial.position), initial.scale).factor(length(far.position)), far.scale, .0001f)
        val grab = far.compose(ShellPose(localHandle)).position
        assertEquals(ray.y / ray.z, grab.y / grab.z, .0001f)
        assertTrue(motion.queue(-1f))
        repeat(40) { motion.queue(-4f) }
        assertEquals(ModelKeyboard.MIN_DISTANCE, length(settle(motion).position), .0001f)
        assertTrue(motion.queue(1f))
    }

    @Test fun wheelKeepsTheTitlePivotOnItsRayAtEveryDisplayedFrame() {
        val motion = checkNotNull(ModelTitleDepthMotion.begin(start, eye, pivot))
        val initialRay = grabbed - eye
        assertTrue(motion.queue(4f))
        repeat(8) { assertOnRay(motion.advance(1f / 90f), initialRay) }
        assertTrue(motion.queue(-3f))
        repeat(90) {
            val current = motion.advance(1f / 90f)
            assertOnRay(current, initialRay)
            assertEquals(start.rotation, current.rotation)
        }
        assertTrue(motion.settled)
    }

    @Test fun directionalAndWheelInputBothChangeTheSamePendingGrab() {
        val motion = calibratedMotion()
        val pixels = Offset(4f, 2f)
        val aim = aimAfter(pixels) + Vector3(.005f, 0f, 0f)
        assertTrue(motion.queue(2f))
        assertTrue(motion.pointerMove(pixels) { ModelTitleCursorRay(eye, eye + aim) })
        val early = motion.advance(1f / 90f)
        assertTrue(distanceFromEye(early) > distanceFromEye(start))
        val finalPose = settle(motion)
        assertOnRay(finalPose, aim)
        assertEquals(0, motion.limitedCursorCorrections)
        assertTrue(distanceFromEye(finalPose) > distanceFromEye(start))
    }

    @Test fun changingOnlyReportedHitDepthDoesNotMoveTheGrabDuringScrolling() {
        val motion = checkNotNull(ModelTitleDepthMotion.begin(start, eye, pivot))
        assertTrue(motion.queue(1f))
        repeat(9) { index ->
            assertFalse(motion.pointerMove(Offset.Zero) {
                ModelTitleCursorRay(eye, eye + (grabbed - eye) * (.55f + index * .15f))
            })
            assertOnRay(motion.advance(1f / 90f), grabbed - eye)
        }
    }

    @Test fun absoluteOnlyMotionContinuesDuringDepthFollowAfterAContactCancellation() {
        val motion = calibratedMotion()
        assertTrue(motion.pointerMove(Offset(1f, 0f)) { null })
        val original = settle(motion).compose(ShellPose(pivot)).position - eye
        motion.clearProjectedPointer()
        assertTrue(motion.queue(3f))
        assertFalse(motion.pointerMove(Offset.Zero) { ModelTitleCursorRay(eye, eye + original * .8f) })
        assertTrue(motion.pointerMove(Offset.Zero) { ModelTitleCursorRay(eye, eye + original + Vector3(.3f, .15f, 0f)) })
        val first = motion.advance(1f / 90f)
        assertTrue(first.position.x > start.position.x)
        assertOnRay(settle(motion), original + Vector3(.3f, .15f, 0f))
    }

    @Test fun relativeMouseTakesNoAngularInputFromZeroAxisRehitsDuringWheelMotion() {
        val motion = calibratedMotion()
        val pixels = Offset(3f, 2f)
        val aim = aimAfter(pixels)
        assertTrue(motion.pointerMove(pixels) { ModelTitleCursorRay(eye, eye + aim) })
        assertOnRay(settle(motion), aim)
        repeat(6) {
            assertTrue(motion.queue(.5f))
            assertFalse(motion.pointerMove(Offset.Zero) { error("A zero-axis rehit cannot steer a relative mouse") })
            assertOnRay(motion.advance(1f / 90f), aim)
        }
    }

    @Test fun cancelledContactCanDragWhileOnlyWheelPacketsArrive() {
        val motion = calibratedMotion()
        val pixels = Offset(3f, 2f)
        val original = aimAfter(pixels)
        assertTrue(motion.pointerMove(pixels) { null })
        assertOnRay(settle(motion), original)
        assertTrue(motion.queue(1f))
        assertFalse(motion.continuedWheelPosition(ModelTitleCursorRay(eye, eye + original)))
        assertTrue(motion.queue(1f))
        assertFalse(motion.continuedWheelPosition(ModelTitleCursorRay(eye, eye + original * 1.5f)))
        assertOnRay(motion.advance(1f / 90f), original)
        val newAim = original + Vector3(.15f, .07f, 0f)
        assertTrue(motion.queue(1f))
        assertTrue(motion.continuedWheelPosition(ModelTitleCursorRay(eye, eye + newAim)))
        val combined = settle(motion)
        assertOnRay(combined, newAim)
        assertTrue(distanceFromEye(combined) > distanceFromEye(start))
    }

    @Test fun movingTheEyeDuringWheelFollowDoesNotTurnAnUnchangedOpticalDirectionIntoMouseMotion() {
        val motion = checkNotNull(ModelTitleDepthMotion.begin(start, eye, pivot))
        val aim = grabbed - eye
        val liveEye = eye + Vector3(.32f, .11f, .05f)
        assertFalse(motion.pointerMove(Offset.Zero) { ModelTitleCursorRay(liveEye, liveEye + aim) })
        assertTrue(motion.queue(5f))
        repeat(20) { index ->
            val viewer = liveEye + Vector3(index * .002f, 0f, 0f)
            assertFalse(motion.pointerMove(Offset.Zero) { ModelTitleCursorRay(viewer, viewer + aim * .7f) })
            assertOnRay(motion.advance(1f / 90f), aim)
        }
    }

    @Test fun aSingleSmallRelativeStepCannotSnapToADistantRehit() {
        val motion = calibratedMotion()
        motion.queue(4f)
        val before = horizontalAngle(settle(motion))
        val pixels = Offset(1f, 0f)
        val expected = aimAfter(pixels).let { it.x / -it.z } - before
        val unrelatedHit = eye + Vector3(-1f, 1f, -2f)
        assertTrue(motion.pointerMove(pixels) { ModelTitleCursorRay(eye, unrelatedHit) })
        val movement = horizontalAngle(settle(motion)) - before
        assertTrue(movement in expected * .49f..expected * 1.51f)
        assertEquals(1, motion.limitedCursorCorrections)
    }

    @Test fun planarWindowDistanceLimitsReverseImmediately() {
        val motion = checkNotNull(ModelTitleDepthMotion.begin(start, eye, pivot))
        repeat(40) { motion.queue(-1f) }
        assertEquals(.45f, distanceFromEye(settle(motion)), .00003f)
        assertFalse(motion.queue(-1f))
        assertTrue(motion.queue(1f))
        assertTrue(distanceFromEye(motion.advance(1f / 90f)) > .45f)
        repeat(100) { motion.queue(1f) }
        assertEquals(15f, distanceFromEye(settle(motion)), .00003f)
        assertFalse(motion.queue(1f))
        assertTrue(motion.queue(-1f))
        assertTrue(distanceFromEye(motion.advance(1f / 90f)) < 15f)
    }

    private fun settle(motion: ModelTitleDepthMotion): ShellPose {
        repeat(90) { motion.advance(1f / 90f) }
        assertTrue(motion.settled)
        return motion.advance(1f / 90f)
    }

    private fun assertOnRay(pose: ShellPose, ray: Vector3) {
        val grab = pose.compose(ShellPose(pivot)).position - eye
        assertEquals(ray.x / ray.z, grab.x / grab.z, .00002f)
        assertEquals(ray.y / ray.z, grab.y / grab.z, .00002f)
    }

    private fun distanceFromEye(pose: ShellPose) = length(pose.position - eye)

    private fun calibratedMotion() = checkNotNull(ModelTitleDepthMotion.begin(start, eye, pivot,
        mousePlane = ModelMousePlane(Vector3(.01f, 0f, 0f), Vector3(0f, .01f, 0f))))

    private fun aimAfter(pixels: Offset): Vector3 {
        val ray = grabbed - eye
        return ray * (-ray.z / length(ray)) + Vector3(pixels.x * .01f, pixels.y * .01f, 0f)
    }

    private fun horizontalAngle(pose: ShellPose): Float {
        val ray = pose.compose(ShellPose(pivot)).position - eye
        return ray.x / -ray.z
    }

    private fun length(v: Vector3) = sqrt(v.x * v.x + v.y * v.y + v.z * v.z)
}
