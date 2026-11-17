package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HandSwipeRecognizerTest {
    @Test fun slowlyPositioningAnOpeningHandIsNotAFastHorizontalSwipe() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (i in 0..8) assertNull(model.accept(point(i * .02f, y = i * .00625f, z = i * .0025f),
            i * 20_000_000L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
        assertNull(model.accept(point(.16f, y = .05f, z = .02f), 180_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun openingDuringDiagonalSetupDoesNotBecomeAHorizontalCommand() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (i in 0..5) assertNull(model.accept(point(i * .032f, y = i * .012f, z = i * .012f),
            i * 20_000_000L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
        assertNull(model.accept(point(.16f, y = .06f, z = .06f), 120_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun aRealOpeningCanBridgeAnEightyNineMillisecondSampleGapButNotATrackingBreak() {
        for (gap in listOf(89_000_000L, 180_000_000L)) {
            val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            model.accept(point(), 0L, right, palmTiltDegrees = 50f, pinch = HandPinchEvidence(.5f, .65f, .85f))
            model.accept(point(.04f), 20_000_000L, right, palmTiltDegrees = 50f, pinch = HandPinchEvidence(.5f, .65f, .85f))
            val result = model.accept(point(.24f), 20_000_000L + gap, right,
                palmTiltDegrees = 65f, pinch = HandPinchEvidence(.2f, .9f, .99f))
            assertEquals(if (gap < ShellHandTracking.SAMPLE_TIMEOUT_NS) GestureDirection.RIGHT else null, result)
        }
    }

    @Test fun anOpeningHorizontalStrokeUsesItsHorizontalPathWithoutInventingTheDepthTrajectory() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (i in 0..5) assertNull(model.accept(point(i * .04f, z = if (i % 2 == 0) 0f else .1f), i * 20_000_000L,
            right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
        assertEquals(GestureDirection.RIGHT, model.accept(point(.24f), 120_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun anOpeningDoesNotTurnRepeatedHorizontalReversalsIntoAStraightSwipe() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for ((i, x) in listOf(0f, .2f, 0f, .2f, .2f).withIndex())
            assertNull(model.accept(point(x), i * 20_000_000L, right,
                palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
        assertNull(model.accept(point(.2f), 100_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun releasingAPinchWithAlreadyOpenOtherFingersDoesNotReplayTheDrag() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (i in 0..5) assertNull(model.accept(point(i * .04f), i * 20_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .99f)))
        assertNull(model.accept(point(.24f), 120_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun aMissingHandCannotBeReconstructedAsAnOpeningStroke() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (i in 0..5) model.accept(point(i * .04f), i * 20_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f))
        model.accept(null, 110_000_000L, right)
        assertNull(model.accept(point(.28f), 140_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun geometricOpenFingersCanEndAWeakHorizontalPinchTailWithoutClearingTheSdkLatch() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        model.accept(point(), 0L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f))
        val events = (1..10).mapNotNull { i -> model.accept(point(i * .03f), i * 20_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.5f, .9f, .99f)) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
        assertEquals(true, model.traceState()["pinching"])
        for (evidence in listOf(HandPinchEvidence(.8f, .9f, .99f), HandPinchEvidence(.5f, .4f, .99f),
            HandPinchEvidence(.5f, .9f, .5f), HandPinchEvidence(.5f, .9f, null))) {
            val held = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            held.accept(point(), 0L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, .2f, .5f))
            for (i in 1..10) assertNull(held.accept(point(i * .03f), i * 20_000_000L, right,
                palmTiltDegrees = 90f, pinch = evidence))
        }
    }

    @Test fun anOpeningHandKeepsItsShortReleasedPrefixWhileTurningUpright() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        model.accept(point(), 0L, right, palmTiltDegrees = 50f, pinch = HandPinchEvidence(.9f, .2f, .5f))
        for (i in 1..4) assertNull(model.accept(point(i * .04f), i * 20_000_000L, right,
            palmTiltDegrees = 50f, pinch = HandPinchEvidence(.55f, .65f, .85f)))
        assertEquals(GestureDirection.RIGHT, model.accept(point(.20f), 100_000_000L, right,
            palmTiltDegrees = 65f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun unknownFingerShapeCannotBeBorrowedAsAnOpenHorizontalPrefix() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        model.accept(point(), 0L, right, palmTiltDegrees = 50f, pinch = HandPinchEvidence(.9f, .2f, .5f))
        for (i in 1..4) assertNull(model.accept(point(i * .04f), i * 20_000_000L, right,
            palmTiltDegrees = 50f, pinch = HandPinchEvidence(.55f, .65f, null)))
        assertNull(model.accept(point(.20f), 100_000_000L, right,
            palmTiltDegrees = 65f, pinch = HandPinchEvidence(.5f, .9f, .99f)))
    }

    @Test fun aSmallOutboundWobbleDuringRecoveryDoesNotArmTheReverseReturn() {
        val model = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        fun accept(x: Float, time: Long, z: Float = 0f) {
            model.accept(point(x, z = z), time, right, palmTiltDegrees = 90f,
                pinch = HandPinchEvidence(.2f, .9f, .99f))?.let(events::add)
        }
        for (i in 0..8) accept(-i * .04f, i * 20_000_000L)
        accept(-.35f, 180_000_000L)
        accept(-.31f, 200_000_000L, .12f)
        accept(-.35f, 220_000_000L, .12f)
        for (i in 1..10) accept(-.35f + i * .035f, 220_000_000L + i * 20_000_000L, .12f)
        assertEquals(listOf(GestureDirection.LEFT), events)
    }

    // Historical fixtures intentionally cover motion alone; strict view behavior has separate tests.
    private fun legacyRecognizer(profile: HandSwipeRecognizer.Profile = HandSwipeRecognizer.Profile.FULL_PATH,
        model: HandSwipeModel = HandSwipeModel()) = HandSwipeRecognizer(profile, model, requireView = false)

    // Existing motion-only fixtures explicitly supply an upright palm in the right-hand profile.
    private fun HandSwipeRecognizer.acceptUpright(p: HandMotionPoint?, time: Long, axis: HandMotionPoint,
        observer: ((Map<String, Any?>) -> Unit)? = null): GestureDirection? =
        accept(p, time, axis, observer, palmTiltDegrees = 90f)

    private val right = HandMotionPoint(1f, 0f, 0f)
    private fun point(x: Float = 0f, y: Float = 0f, z: Float = 0f) = HandMotionPoint(x, y, z)
    private fun stroke(recognizer: HandSwipeRecognizer, sign: Float, start: Long = 0L,
        axis: HandMotionPoint = right): List<GestureDirection> = (0..6).mapNotNull { step ->
        recognizer.acceptUpright(point(sign * step * .04f), start + step * 50_000_000L, axis)
    }

    @Test fun horizontalStrokesEmitTheirDirectionOnce() {
        for (profile in HandSwipeRecognizer.Profile.entries) {
            assertEquals(listOf(GestureDirection.LEFT), stroke(legacyRecognizer(profile), -1f))
            assertEquals(listOf(GestureDirection.RIGHT), stroke(legacyRecognizer(profile), 1f))
        }
    }

    @Test fun eightDefinitionsPreserveHandAndDirectionIdentity() {
        assertEquals(List(4) { GestureHand.RIGHT } + List(4) { GestureHand.LEFT },
            HandGesture.entries.map { it.hand })
        assertEquals(GestureDirection.entries + GestureDirection.entries,
            HandGesture.entries.map { it.direction })
        val rightHand = legacyRecognizer()
        val leftHand = legacyRecognizer()
        assertEquals(listOf(GestureDirection.LEFT), stroke(rightHand, -1f))
        assertEquals(listOf(GestureDirection.RIGHT), stroke(leftHand, 1f))
    }

    @Test fun immediateReturnIsPartOfTheSameGesture() {
        val recognizer = legacyRecognizer()
        stroke(recognizer, 1f)
        for (step in 1..6) assertNull(recognizer.acceptUpright(point(.24f - step * .04f),
            300_000_000L + step * 50_000_000L, right))
    }

    @Test fun stillnessRearmsForAnotherIntentionalStroke() {
        val recognizer = legacyRecognizer()
        stroke(recognizer, 1f)
        for (step in 1..6) recognizer.acceptUpright(point(.24f), 300_000_000L + step * 50_000_000L, right)
        val events = (1..6).mapNotNull { step -> recognizer.acceptUpright(point(.24f + step * .04f),
            600_000_000L + step * 50_000_000L, right) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
    }

    @Test fun missingHandAndLongGapsDoNotJoinSeparateStrokes() {
        val recognizer = legacyRecognizer()
        recognizer.acceptUpright(point(), 0L, right)
        recognizer.acceptUpright(point(.08f), 50_000_000L, right)
        recognizer.acceptUpright(null, 100_000_000L, right)
        assertNull(recognizer.acceptUpright(point(.3f), 150_000_000L, right))
        assertNull(recognizer.acceptUpright(point(.6f), 500_000_000L, right))
    }

    @Test fun jitterAndVerticalOrDepthMotionDoNotCountAsHorizontalSwipe() {
        for (axis in 0..2) {
            val recognizer = legacyRecognizer()
            for (step in 0..20) {
                val p = when (axis) {
                    0 -> point(if (step % 2 == 0) .01f else -.01f)
                    1 -> point(y = step * .04f)
                    else -> point(z = step * .04f)
                }
                assertNull(recognizer.acceptUpright(p, step * 50_000_000L, right))
            }
        }
    }

    @Test fun horizontalReferenceComesFromStartOfStroke() {
        val recognizer = legacyRecognizer()
        val startRight = point(z = -1f)
        recognizer.acceptUpright(point(), 0L, startRight)
        val events = (1..6).mapNotNull { step ->
            // The user's head rotates during this motion; the original right axis stays in force.
            recognizer.acceptUpright(point(z = -step * .04f), step * 50_000_000L, right)
        }
        assertEquals(listOf(GestureDirection.RIGHT), events)
    }

    @Test fun duplicateOrOlderSamplesAndResetNeverReplayAnEvent() {
        val recognizer = legacyRecognizer()
        recognizer.acceptUpright(point(), 50_000_000L, right)
        assertNull(recognizer.acceptUpright(point(.4f), 50_000_000L, right))
        assertNull(recognizer.acceptUpright(point(.5f), 0L, right))
        recognizer.reset()
        assertNull(recognizer.acceptUpright(point(.4f), 100_000_000L, right))
    }

    @Test fun rightHandLiftFlowsStraightIntoBothGestureDirections() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            val events = mutableListOf<GestureDirection>()
            // No stationary sample: a 24cm lift immediately becomes horizontal movement.
            for (step in 0..6) recognizer.acceptUpright(point(y = step * .04f), step * 50_000_000L, right)
                ?.let(events::add)
            for (step in 1..6) recognizer.acceptUpright(point(x = sign * step * .04f, y = .24f),
                300_000_000L + step * 50_000_000L, right)?.let(events::add)
            assertEquals(listOf(if (sign < 0f) GestureDirection.LEFT else GestureDirection.RIGHT), events)
        }
    }

    @Test fun leftHandFullPathKeepsTheOriginalLiftBehaviorForComparison() {
        val recognizer = legacyRecognizer()
        for (step in 0..6) assertNull(recognizer.acceptUpright(point(y = step * .04f), step * 50_000_000L, right))
        for (step in 1..6) assertNull(recognizer.acceptUpright(point(x = step * .04f, y = .24f),
            300_000_000L + step * 50_000_000L, right))
    }

    @Test fun rightHandRecoveryRearmsWithoutStationaryPreparation() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        assertEquals(listOf(GestureDirection.RIGHT), stroke(recognizer, 1f))
        for (step in 1..3) assertNull(recognizer.acceptUpright(point(x = .24f, y = -step * .04f),
            300_000_000L + step * 50_000_000L, right))
        val events = (1..6).mapNotNull { step -> recognizer.acceptUpright(point(x = .24f + step * .04f, y = -.12f),
            450_000_000L + step * 50_000_000L, right) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
    }

    @Test fun rightHandLongStrokeAndImmediateReturnDoNotEmitRepeatedEvents() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = (0..20).mapNotNull { step -> recognizer.acceptUpright(point(step * .04f),
            step * 50_000_000L, right) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
        for (step in 1..20) assertNull(recognizer.acceptUpright(point(.8f - step * .04f),
            1_000_000_000L + step * 50_000_000L, right))
    }

    @Test fun traceObservationPreservesRecognitionForBothProfiles() {
        for (profile in HandSwipeRecognizer.Profile.entries) {
            val plain = legacyRecognizer(profile)
            val observed = legacyRecognizer(profile)
            val decisions = mutableListOf<Map<String, Any?>>()
            for (step in 0..24) {
                val p = if (step < 6) point(y = step * .04f) else point(x = (step - 6) * .04f, y = .24f)
                assertEquals(plain.acceptUpright(p, step * 50_000_000L, right),
                    observed.acceptUpright(p, step * 50_000_000L, right, decisions::add))
            }
            assertEquals(25, decisions.size)
        }
    }

    @Test fun traceSeparatesRearmAndMissingHandFromMatchedStroke() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val decisions = mutableListOf<Map<String, Any?>>()
        for (step in 0..6) recognizer.acceptUpright(point(step * .04f), step * 50_000_000L, right, decisions::add)
        recognizer.acceptUpright(point(.24f), 350_000_000L, right, decisions::add)
        assertEquals("waiting_return", decisions.last()["reason"])
        recognizer.acceptUpright(null, 400_000_000L, right, decisions::add)
        assertEquals("missing_hand", decisions.last()["reason"])
        assertEquals(1, decisions.count { it["reason"] == "matched" })
    }

    @Test fun flatOrUnknownPalmCannotProduceARightHandSwipe() {
        for (tilt in listOf(null, 0f, 45f, Float.NaN)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            for (step in 0..12) assertNull(recognizer.accept(point(step * .04f), step * 50_000_000L,
                right, palmTiltDegrees = tilt))
        }
    }

    @Test fun becomingUprightDoesNotCountThePrecedingFlatMouseMovement() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) assertNull(recognizer.accept(point(step * .04f), step * 50_000_000L,
            right, palmTiltDegrees = 0f))
        assertNull(recognizer.accept(point(.36f), 450_000_000L, right, palmTiltDegrees = 90f))
        val events = (1..6).mapNotNull { step -> recognizer.accept(point(.36f + step * .04f),
            450_000_000L + step * 50_000_000L, right, palmTiltDegrees = 90f) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
    }

    @Test fun losingUprightPostureClearsAnUnfinishedCandidate() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        recognizer.accept(point(), 0L, right, palmTiltDegrees = 90f)
        recognizer.accept(point(.1f), 50_000_000L, right, palmTiltDegrees = 90f)
        recognizer.accept(point(.15f), 100_000_000L, right, palmTiltDegrees = 0f)
        assertNull(recognizer.accept(point(.2f), 150_000_000L, right, palmTiltDegrees = 90f))
        assertNull(recognizer.accept(point(.25f), 200_000_000L, right, palmTiltDegrees = 90f))
    }

    @Test fun uprightBoundaryUsesHysteresisWithoutAStationaryWait() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        recognizer.accept(point(), 0L, right, palmTiltDegrees = 55f)
        assertEquals(false, recognizer.traceState()["upright"])
        recognizer.accept(point(), 50_000_000L, right, palmTiltDegrees = 65f)
        recognizer.accept(point(.04f), 100_000_000L, right, palmTiltDegrees = 55f)
        assertEquals(true, recognizer.traceState()["upright"])
        recognizer.accept(point(.08f), 150_000_000L, right, palmTiltDegrees = 40f)
        assertEquals(false, recognizer.traceState()["upright"])
    }

    @Test fun downwardRetractionAndAStopAtTheOutboundEndDoNotEnableTheReverseLeg() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            stroke(recognizer, sign)
            // Waiting at the end must not turn the subsequent return into an opposite command.
            for (step in 1..8) assertNull(recognizer.acceptUpright(point(sign * .24f),
                300_000_000L + step * 50_000_000L, right))
            for (step in 1..3) assertNull(recognizer.acceptUpright(point(sign * .24f, -step * .04f),
                700_000_000L + step * 50_000_000L, right))
            for (step in 1..8) assertNull(recognizer.acceptUpright(point(sign * (.24f - step * .04f), -.12f),
                850_000_000L + step * 50_000_000L, right))
        }
    }

    @Test fun returnThenAnotherOutboundStrokeRearmsWhileContinuouslyMoving() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            stroke(recognizer, sign)
            for (step in 1..6) assertNull(recognizer.acceptUpright(point(sign * (.24f - step * .04f)),
                300_000_000L + step * 50_000_000L, right))
            val events = (1..7).mapNotNull { step -> recognizer.acceptUpright(point(sign * step * .04f),
                600_000_000L + step * 50_000_000L, right) }
            assertEquals(listOf(if (sign < 0) GestureDirection.LEFT else GestureDirection.RIGHT), events)
        }
    }

    @Test fun aSettledReturnAllowsANewOppositeStroke() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        stroke(recognizer, 1f)
        for (step in 1..6) assertNull(recognizer.acceptUpright(point(.24f - step * .04f),
            300_000_000L + step * 50_000_000L, right))
        for (step in 1..6) assertNull(recognizer.acceptUpright(point(),
            600_000_000L + step * 50_000_000L, right))
        val events = (1..6).mapNotNull { step -> recognizer.acceptUpright(point(-step * .04f),
            900_000_000L + step * 50_000_000L, right) }
        assertEquals(listOf(GestureDirection.LEFT), events)
    }

    @Test fun turningFlatDoesNotEraseTheCommittedStrokeReturnGuard() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        stroke(recognizer, 1f)
        recognizer.accept(point(.24f, -.04f), 350_000_000L, right, palmTiltDegrees = 0f)
        for (step in 1..8) assertNull(recognizer.acceptUpright(point(.24f - step * .04f, -.12f),
            350_000_000L + step * 50_000_000L, right))
    }

    @Test fun steepPreparationDoesNotPreemptTheFollowingHorizontalStroke() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) assertNull(recognizer.acceptUpright(point(-step * .03f, step * .025f),
            step * 50_000_000L, right))
        val events = (1..7).mapNotNull { step -> recognizer.acceptUpright(point(-.24f + step * .04f, .2f),
            400_000_000L + step * 50_000_000L, right) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
    }

    @Test fun naturalDiagonalUprightSwipesRecognizeBothDirections() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            val events = (0..7).mapNotNull { step -> recognizer.acceptUpright(
                point(sign * step * .04f, step * .018f, step * .018f), step * 50_000_000L, right) }
            assertEquals(listOf(if (sign < 0) GestureDirection.LEFT else GestureDirection.RIGHT), events)
        }
    }

    @Test fun aSmallWristRollDuringTheStrokeDoesNotDiscardItsBeginning() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val angles = listOf(70f, 60f, 52f, 48f, 46f)
        val events = angles.mapIndexedNotNull { step, angle -> recognizer.accept(point(step * .04f),
            step * 50_000_000L, right, palmTiltDegrees = angle) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
    }

    @Test fun aShortUprightPreparationCannotPreemptALongerOppositeStroke() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..7) assertNull(recognizer.acceptUpright(point(step * .02f), step * 50_000_000L, right))
        val events = (1..7).mapNotNull { step -> recognizer.acceptUpright(point(.14f - step * .04f),
            350_000_000L + step * 50_000_000L, right) }
        assertEquals(listOf(GestureDirection.LEFT), events)
    }

    @Test fun pinchingMovementIsSuppressedAndCannotAccumulateIntoAReleasedSwipe() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) assertNull(recognizer.accept(point(step * .04f), step * 50_000_000L,
            right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, null)))
        assertNull(recognizer.accept(point(.36f), 450_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.5f, null)))
        assertNull(recognizer.accept(point(.4f), 500_000_000L, right,
            palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, null)))
        val events = (1..5).mapNotNull { step -> recognizer.accept(point(.4f + step * .04f),
            500_000_000L + step * 50_000_000L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.2f, null)) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
    }

    @Test fun fingertipSeparationIsAHystereticFallbackWhenSdkPinchIsUnavailable() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) assertNull(recognizer.accept(point(step * .04f), step * 50_000_000L,
            right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(null, .2f)))
        recognizer.accept(point(.36f), 450_000_000L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(null, .45f))
        assertEquals(true, recognizer.traceState()["pinching"])
        recognizer.accept(point(.4f), 500_000_000L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(null, .65f))
        assertEquals(false, recognizer.traceState()["pinching"])
        assertEquals("tip_separation", recognizer.traceState()["pinch_source"])
    }

    @Test fun missingPinchEvidenceDoesNotInventARelease() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        recognizer.accept(point(), 0L, right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(.9f, null))
        for (step in 1..8) assertNull(recognizer.accept(point(step * .04f), step * 50_000_000L,
            right, palmTiltDegrees = 90f))
        assertEquals(true, recognizer.traceState()["pinching"])
        assertEquals("unavailable", recognizer.traceState()["pinch_source"])
    }

    @Test fun validSdkPinchOwnsClassificationBeforeGeometryFallback() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = (0..6).mapNotNull { step -> recognizer.accept(point(step * .04f), step * 50_000_000L,
            right, palmTiltDegrees = 90f, pinch = HandPinchEvidence(0f, .1f)) }
        assertEquals(listOf(GestureDirection.RIGHT), events)
        assertEquals("sdk_strength", recognizer.traceState()["pinch_source"])
    }

    @Test fun shortFastStronglyHorizontalMotionCanRecognizeBelowTheNormalDistance() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            val events = (0..5).mapNotNull { step -> recognizer.acceptUpright(point(sign * step * .022f),
                step * 22_000_000L, right) }
            assertEquals(listOf(if (sign < 0) GestureDirection.LEFT else GestureDirection.RIGHT), events)
        }
    }

    @Test fun fastFlatPalmStrokesRecognizeBothVerticalDirections() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            val events = (0..8).mapNotNull { step -> recognizer.accept(point(y = sign * step * .04f),
                step * 22_000_000L, right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.2f, .9f)) }
            assertEquals(listOf(if (sign > 0) GestureDirection.UP else GestureDirection.DOWN), events)
        }
    }

    @Test fun aShorterUpwardImpulseAndItsReturnProduceOnlyOneUpEvent() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        for (step in 0..9) recognizer.accept(point(y = step * .012f), step * 10_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.5f, .8f))?.let(events::add)
        for (step in 1..9) recognizer.accept(point(y = .108f - step * .012f), 90_000_000L + step * 10_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.5f, .8f))?.let(events::add)
        assertEquals(listOf(GestureDirection.UP), events)
    }

    @Test fun slowerUpwardMotionNeedsTheStricterPalmButTheFastPathKeepsItsPostureRange() {
        for ((speed, tilt, expected) in listOf(Triple(.95f, 25f, false), Triple(1.2f, 35f, false), Triple(1.5f, 35f, true))) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            val events = (0..18).mapNotNull { step -> recognizer.accept(point(y = step * speed * .01f),
                step * 10_000_000L, right, palmTiltDegrees = tilt, pinch = HandPinchEvidence(.3f, .8f)) }
            assertEquals(if (expected) listOf(GestureDirection.UP) else emptyList<GestureDirection>(), events)
        }
    }

    @Test fun shortUpwardMotionStillRequiresVerticalDominance() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..10) assertNull(recognizer.accept(point(x = step * .011f, y = step * .012f),
            step * 10_000_000L, right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.3f, .8f)))
    }

    @Test fun aFistCanOpenDuringTheStrokeWithoutLosingItsClosedMotion() {
        for (up in listOf(false, true)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            if (!up) for (step in 0..8) assertNull(recognizer.accept(point(y = step * .035f), step * 22_000_000L,
                right, palmTiltDegrees = 75f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
            val start = if (up) 0L else 176_000_000L
            for (step in 0..8) assertNull(recognizer.accept(point(y = if (up) step * .035f else .28f - step * .035f),
                start + step * 22_000_000L, right, palmTiltDegrees = 35f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
            assertEquals(if (up) GestureDirection.UP else GestureDirection.DOWN,
                recognizer.accept(point(y = if (up) .30f else -.02f), start + 198_000_000L,
                    right, palmTiltDegrees = 80f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
            for (step in 1..8) assertNull(recognizer.accept(point(y = if (up) .30f - step * .035f else -.02f + step * .035f),
                start + 198_000_000L + step * 22_000_000L, right, palmTiltDegrees = 25f,
                pinch = HandPinchEvidence(.2f, .9f, .99f)))
        }
    }

    @Test fun releasingAPinchWithOtherFingersAlreadyExtendedDoesNotReplayTheDrag() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) assertNull(recognizer.accept(point(y = step * .035f), step * 22_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f, .99f)))
        assertNull(recognizer.accept(point(y = .30f), 198_000_000L, right, palmTiltDegrees = 80f,
            pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun aColdFistWithWeakSdkPinchStillWaitsForActualFingerOpening() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) assertNull(recognizer.accept(point(y = step * .035f), step * 22_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.6f, .5f, .5f)))
        assertEquals(GestureDirection.UP, recognizer.accept(point(y = .30f), 198_000_000L,
            right, palmTiltDegrees = 80f, pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun aPartlyOpenedFistOrHeldThumbIndexPinchCannotConfirmTheClosedStroke() {
        for (evidence in listOf(HandPinchEvidence(.2f, .9f, .8f), HandPinchEvidence(.9f, .2f, .99f))) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            for (step in 0..8) assertNull(recognizer.accept(point(y = step * .035f), step * 22_000_000L,
                right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
            assertNull(recognizer.accept(point(y = .30f), 198_000_000L, right, palmTiltDegrees = 80f, pinch = evidence))
        }
    }

    @Test fun anExpiredClosedStrokeIsNotTriggeredByOpeningLater() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) assertNull(recognizer.accept(point(y = step * .035f), step * 22_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
        for (step in 1..5) assertNull(recognizer.accept(point(y = .28f), 176_000_000L + step * 100_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f, .5f)))
        assertNull(recognizer.accept(point(y = .28f), 700_000_000L, right, palmTiltDegrees = 80f,
            pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun missingHandDiscardsTheClosedStrokeBeforeOpening() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..8) recognizer.accept(point(y = step * .035f), step * 22_000_000L,
            right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f, .5f))
        recognizer.accept(null, 190_000_000L, right)
        assertNull(recognizer.accept(point(y = .30f), 210_000_000L, right, palmTiltDegrees = 80f,
            pinch = HandPinchEvidence(.2f, .9f, .99f)))
    }

    @Test fun aReleasedHandEnteringVerticalPostureCanUseTheSameFastMotion() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = (0..9).mapNotNull { step -> recognizer.accept(point(y = step * .016f), step * 10_000_000L,
            right, palmTiltDegrees = if (step < 6) 50f else 25f, pinch = HandPinchEvidence(.2f, .9f, .99f)) }
        assertEquals(listOf(GestureDirection.UP), events)
    }

    @Test fun openingCannotReplaceMissingOrInvalidPalmOrientation() {
        for ((closedTilt, openTilt) in listOf(null to 80f, Float.NaN to 80f, 25f to null, 25f to Float.NaN)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            for (step in 0..8) assertNull(recognizer.accept(point(y = step * .035f), step * 22_000_000L,
                right, palmTiltDegrees = closedTilt, pinch = HandPinchEvidence(.9f, .2f, .5f)))
            assertNull(recognizer.accept(point(y = .30f), 198_000_000L, right, palmTiltDegrees = openTilt,
                pinch = HandPinchEvidence(.2f, .9f, .99f)))
        }
    }

    @Test fun learningDownwardPostureDoesNotChangeTheUpwardEntryBoundary() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS, HandSwipeModel(downTiltDegrees = 45f))
        val events = (0..9).mapNotNull { step -> recognizer.accept(point(y = step * .016f), step * 10_000_000L,
            right, palmTiltDegrees = if (step < 6) 50f else 25f, pinch = HandPinchEvidence(.2f, .9f, .99f)) }
        assertEquals(listOf(GestureDirection.UP), events)
    }

    @Test fun aSmallerSlowerDownStrokeDoesNotRelaxUpwardActivation() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            for (step in 0..10) recognizer.accept(point(y = step * .012f), step * 40_000_000L,
                right, palmTiltDegrees = 70f, pinch = HandPinchEvidence(.2f, .9f))
            val events = (0..20).mapNotNull { step -> recognizer.accept(point(y = .12f + sign * step * .009f),
                400_000_000L + step * 10_000_000L, right, palmTiltDegrees = 30f, pinch = HandPinchEvidence(.2f, .9f)) }
            assertEquals(if (sign < 0) listOf(GestureDirection.DOWN) else emptyList<GestureDirection>(), events)
        }
    }

    @Test fun slowLoweringAfterAClickIsNotAShortcutWithoutAnUpwardPreparation() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..20) assertNull(recognizer.accept(point(y = -step * .009f), step * 10_000_000L,
            right, palmTiltDegrees = 30f, pinch = HandPinchEvidence(.3f, .9f)))
    }

    @Test fun observedPartlyClosedFingersDoNotBecomeADownShortcutDuringButtonRelease() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        for (step in 0..10) recognizer.accept(point(y = step * .012f), step * 40_000_000L,
            right, palmTiltDegrees = 70f, pinch = HandPinchEvidence(.65f, .47f))
        for (step in 0..20) assertNull(recognizer.accept(point(y = .12f - step * .009f),
            400_000_000L + step * 10_000_000L, right, palmTiltDegrees = 30f, pinch = HandPinchEvidence(.65f, .47f)))
    }

    @Test fun returningAndRestingAwayFromTheExactOriginAllowsTheNextStroke() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        for (step in 0..6) recognizer.acceptUpright(point(x = -step * .04f), step * 50_000_000L, right)?.let(events::add)
        for (step in 1..5) recognizer.acceptUpright(point(x = -.24f + step * .034f),
            300_000_000L + step * 50_000_000L, right)?.let(events::add)
        for (step in 1..6) recognizer.acceptUpright(point(x = -.07f), 550_000_000L + step * 50_000_000L, right)?.let(events::add)
        for (step in 1..6) recognizer.acceptUpright(point(x = -.07f + step * .04f),
            850_000_000L + step * 50_000_000L, right)?.let(events::add)
        assertEquals(listOf(GestureDirection.LEFT, GestureDirection.RIGHT), events)
    }

    @Test fun aSmallVerticalReboundCannotBecomeASecondDownCommand() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        for (step in 0..8) recognizer.accept(point(y = -step * .04f), step * 22_000_000L,
            right, palmTiltDegrees = 30f)?.let(events::add)
        for (step in 1..5) recognizer.accept(point(y = -.32f + step * .024f), 176_000_000L + step * 22_000_000L,
            right, palmTiltDegrees = 30f)?.let(events::add)
        for (step in 1..10) recognizer.accept(point(y = -.20f - step * .009f), 286_000_000L + step * 10_000_000L,
            right, palmTiltDegrees = 30f)?.let(events::add)
        assertEquals(listOf(GestureDirection.DOWN), events)
    }

    @Test fun aSlowLiftDoesNotBecomeUpBeforeAnIntentionalDownStroke() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        for (step in 0..20) recognizer.accept(point(y = step * .02f), step * 50_000_000L,
            right, palmTiltDegrees = 25f)?.let(events::add)
        for (step in 1..8) recognizer.accept(point(y = .4f - step * .04f), 1_000_000_000L + step * 22_000_000L,
            right, palmTiltDegrees = 25f)?.let(events::add)
        assertEquals(listOf(GestureDirection.DOWN), events)
    }

    @Test fun verticalReturnCannotEmitTheOppositeDirection() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        for (step in 0..8) recognizer.accept(point(y = step * .04f), step * 22_000_000L,
            right, palmTiltDegrees = 25f)?.let(events::add)
        for (step in 1..8) recognizer.accept(point(y = .32f - step * .04f), 176_000_000L + step * 22_000_000L,
            right, palmTiltDegrees = 25f)?.let(events::add)
        assertEquals(listOf(GestureDirection.UP), events)
    }

    @Test fun aFastSetupLiftTurningThePalmUprightDoesNotPreemptDown() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        for (step in 0..8) recognizer.accept(point(y = step * .035f), step * 22_000_000L,
            right, palmTiltDegrees = 20f + step * 6f)?.let(events::add)
        for (step in 1..8) recognizer.accept(point(y = .28f - step * .04f), 176_000_000L + step * 22_000_000L,
            right, palmTiltDegrees = 25f)?.let(events::add)
        assertEquals(listOf(GestureDirection.DOWN), events)
    }

    @Test fun aVerticalTurnInvalidatesThePendingHorizontalSuffix() {
        val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
        val events = mutableListOf<GestureDirection>()
        fun sample(x: Float, y: Float, time: Long, tilt: Float) {
            recognizer.accept(point(x, y), time, right, palmTiltDegrees = tilt)?.let(events::add)
        }
        for (step in 0..6) sample(0f, step * .05f, step * 40_000_000L, 70f)
        for (step in 1..5) sample(-step * .0225f, .3f, 240_000_000L + step * 20_000_000L, 70f)
        sample(-.14f, .23f, 360_000_000L, 70f)
        sample(-.20f, .16f, 380_000_000L, 60f)
        for (step in 1..6) sample(-.20f, .16f - step * .04f, 380_000_000L + step * 22_000_000L, 25f)
        assertEquals(listOf(GestureDirection.DOWN), events)
    }

    @Test fun heldPinchingCannotBecomeAVerticalGesture() {
        for (sign in listOf(-1f, 1f)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            for (step in 0..8) assertNull(recognizer.accept(point(y = sign * step * .04f), step * 22_000_000L,
                right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f)))
        }
    }

    @Test fun observedOpenFingersAllowVerticalMotionWithoutReleasingHorizontalPinchState() {
        for (vertical in listOf(false, true)) {
            val recognizer = legacyRecognizer(HandSwipeRecognizer.Profile.MOTION_SEGMENTS)
            recognizer.accept(point(), 0L, right, palmTiltDegrees = 25f, pinch = HandPinchEvidence(.9f, .2f))
            val events = (1..9).mapNotNull { step -> recognizer.accept(
                if (vertical) point(y = step * .04f) else point(x = step * .04f), step * 22_000_000L,
                right, palmTiltDegrees = if (vertical) 25f else 90f, pinch = HandPinchEvidence(.55f, .8f)) }
            assertEquals(if (vertical) listOf(GestureDirection.UP) else emptyList<GestureDirection>(), events)
            assertEquals(true, recognizer.traceState()["pinching"])
        }
    }
}
