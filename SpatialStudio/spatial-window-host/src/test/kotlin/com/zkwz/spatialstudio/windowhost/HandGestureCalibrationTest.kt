package com.zkwz.spatialstudio.windowhost

import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import org.junit.Assert.*
import org.junit.Test

class HandGestureCalibrationTest {
    @Test fun learningObliqueHorizontalEntryAlsoSeparatesSlowPreparationFromFastSwipes() = runBlocking {
        fun oblique(id: String, travel: Float, interval: Long): GestureTrainingCase {
            val sample = case(id, GestureDirection.RIGHT, travel = travel)
            val frames = sample.frames.mapIndexed { i, f -> f.copy(observedNs = i * interval, sampleNs = i * interval, tilt = 56f) }
            return sample.copy(frames = frames + (1..12).map { i -> frames.last().copy(
                observedNs = frames.last().observedNs + i * 20_000_000L, sampleNs = frames.last().sampleNs + i * 20_000_000L) })
        }
        val preparation = oblique("prep", .105f, 18_000_000L)
        val main = case("old", GestureDirection.RIGHT, cue = 1_000_000_000L)
        val old = main.copy(endNs = 2_000_000_000L, frames = preparation.frames +
            GestureMotionFrame(800_000_000L, 800_000_000L, null, null, null, null) +
            main.frames.map { it.copy(observedNs = it.observedNs + main.cueNs, sampleNs = it.sampleNs + main.cueNs) })
        val samples = listOf(old, oblique("new", .115f, 16_000_000L))
        assertTrue(HandGestureCalibrator.evaluate(HandSwipeModel(uprightEnterDegrees = 55f), samples).errors > 0)
        val fit = HandGestureCalibrator.fit(samples, HandSwipeModel())
        assertEquals(setOf("old", "new"), fit.score.matchedIds)
        assertEquals(0, fit.score.errors)
        assertTrue(fit.model.shortSpeedMps >= 1f)
    }

    @Test fun savedHandIdentitySelectsTheActualAxisSpecificRegionAndCannotReuseAnotherHandsScore() = runBlocking {
        val base = case("lower", GestureDirection.LEFT).copy(viewRequired = true)
        val rightCase = base.copy(frames = base.frames.map { it.copy(viewLocal = HandMotionPoint(0f, -.38f, -.45f)) })
        val score = HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(rightCase))
        assertEquals(setOf("lower"), score.matchedIds)
        val leftCase = rightCase.copy(hand = GestureHand.LEFT)
        val stored = GestureProfileCodec.readCase(GestureProfileCodec.caseJson(leftCase))
        assertEquals(leftCase, stored)
        val fit = HandGestureCalibrator.fit(listOf(stored), HandSwipeModel(), GestureCalibrationSeed(HandSwipeModel(), score.evaluations))
        assertEquals(0, fit.reusedCases)
        assertTrue(fit.score.matchedIds.isEmpty())
    }

    @Test fun anImpossibleFitTerminatesByItsFiniteSearchWithoutAnyTimeout() = runBlocking {
        val samples = (1..8).map { case("wrong-$it", GestureDirection.RIGHT).copy(direction = GestureDirection.DOWN) }
        val fit = HandGestureCalibrator.fit(samples, HandSwipeModel(), nanoTime = { 0L })
        assertFalse(fit.budgetReached)
        assertTrue(fit.comparisons in 2..256)
        assertTrue(fit.score.matchedIds.isEmpty())
        assertEquals(samples.map { it.id }.toSet(), fit.score.evaluations.keys)
        assertEquals(HandGestureCalibrator.evaluate(fit.model, samples), fit.score)
    }

    @Test fun recordedParametersAreFullyVerifiedStartingPointsAfterReset() = runBlocking {
        val recorded = HandSwipeModel(travelM = .12f, pinchEnterStrength = .95f, shortUpTravelM = .08f, downSpeedMps = .6f)
        val sample = case("short", GestureDirection.LEFT, travel = .13f).copy(recordedModel = recorded)
        val fit = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
        assertEquals(setOf("short"), fit.score.matchedIds)
        assertEquals(HandSwipeModel(travelM = .12f), fit.model)
        assertEquals(2, fit.comparisons)
        val mislabeled = sample.copy(direction = GestureDirection.RIGHT)
        val rejected = HandGestureCalibrator.fit(listOf(mislabeled), HandSwipeModel())
        assertTrue(rejected.score.matchedIds.isEmpty())
        assertEquals(0, rejected.score.errors)
    }

    @Test fun shorterFastSwipesCanBeLearnedWithoutAcceptingSlowShortPreparation() = runBlocking {
        fun short(id: String, direction: GestureDirection, travel: Float, interval: Long): GestureTrainingCase {
            val sample = case(id, direction, travel = travel)
            val moving = sample.frames.mapIndexed { i, f -> f.copy(observedNs = i * interval, sampleNs = i * interval) }
            return sample.copy(frames = moving + (1..12).map { i ->
                moving.last().copy(observedNs = moving.last().observedNs + i * 20_000_000L,
                    sampleNs = moving.last().sampleNs + i * 20_000_000L) })
        }
        val preparation = short("prep", GestureDirection.RIGHT, .09f, 16_000_000L)
        val main = case("old", GestureDirection.RIGHT, cue = 1_000_000_000L)
        val old = main.copy(endNs = 2_000_000_000L, frames = preparation.frames +
            GestureMotionFrame(800_000_000L, 800_000_000L, null, null, null, null) +
            main.frames.map { it.copy(observedNs = it.observedNs + main.cueNs, sampleNs = it.sampleNs + main.cueNs) })
        val samples = listOf(old, short("new", GestureDirection.LEFT, .095f, 14_000_000L))
        val distanceOnly = HandGestureCalibrator.evaluate(HandSwipeModel(shortTravelM = .08f), samples)
        assertTrue(distanceOnly.errors > 0)
        val fit = HandGestureCalibrator.fit(samples, HandSwipeModel())
        assertEquals(setOf("old", "new"), fit.score.matchedIds)
        assertEquals(0, fit.score.errors)
        assertTrue(fit.model.shortSpeedMps >= 1f)
    }

    @Test fun anExpiredSearchReturnsTheCompleteCurrentScore() = runBlocking {
        val samples = listOf(case("short", GestureDirection.LEFT, travel = .13f), case("right", GestureDirection.RIGHT))
        var ticks = 0
        val fit = HandGestureCalibrator.fit(samples, HandSwipeModel(), nanoTime = { if (ticks++ == 0) 0L else 2_000_000_000L })
        assertTrue(fit.budgetReached)
        assertEquals(HandSwipeModel(), fit.model)
        assertEquals(setOf("right"), fit.score.matchedIds)
        assertEquals(samples.map { it.id }.toSet(), fit.score.evaluations.keys)
        assertEquals(0, fit.score.errors)
    }

    @Test fun expiryDuringCandidateReplayCannotPublishPartialCounters() = runBlocking {
        val short = case("short", GestureDirection.LEFT, travel = .13f)
        val padded = short.copy(frames = short.frames + (1..300).map { step ->
            GestureMotionFrame(1_000_000_000L + step, 1_000_000_000L + step, null, null, null, null) })
        val samples = listOf(padded, case("right", GestureDirection.RIGHT))
        var clock = 0L
        val fit = HandGestureCalibrator.fit(samples, HandSwipeModel(), nanoTime = { clock.also { clock += 200_000_000L } })
        assertTrue(fit.budgetReached)
        assertEquals(setOf("right"), fit.score.matchedIds)
        assertEquals(setOf("short", "right"), fit.score.evaluations.keys)
        assertTrue(fit.comparisons < 10)
    }

    @Test fun addingDataReusesOnlyUnchangedCasesWithTheSameModel() = runBlocking {
        val previous = case("right", GestureDirection.RIGHT)
        val first = HandGestureCalibrator.fit(listOf(previous), HandSwipeModel())
        val seed = GestureCalibrationSeed(first.model, first.score.evaluations)
        val second = HandGestureCalibrator.fit(listOf(previous, case("left", GestureDirection.LEFT)), first.model, seed)
        assertEquals(1, second.reusedCases)
        assertEquals(setOf("left", "right"), second.score.matchedIds)
        val relabeled = HandGestureCalibrator.fit(listOf(previous.copy(direction = GestureDirection.LEFT)), first.model, seed)
        assertEquals(0, relabeled.reusedCases)
        assertTrue(relabeled.score.matchedIds.isEmpty())
        assertTrue(relabeled.score.errors > 0)
    }

    @Test fun aSeedFromADifferentModelCannotRetainItsSuccessfulScore() = runBlocking {
        val sample = case("short", GestureDirection.LEFT, travel = .13f)
        val learned = HandSwipeModel(travelM = .12f)
        val score = HandGestureCalibrator.evaluate(learned, listOf(sample))
        assertEquals(setOf("short"), score.matchedIds)
        var ticks = 0
        val fit = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel(), GestureCalibrationSeed(learned, score.evaluations),
            nanoTime = { if (ticks++ == 0) 0L else 2_000_000_000L })
        assertEquals(0, fit.reusedCases)
        assertTrue(fit.score.matchedIds.isEmpty())
    }

    @Test fun aCancelledSearchCannotReturnASuccessfulResult() = runBlocking {
        var returned = false
        val worker = launch {
            val job = currentCoroutineContext()[Job]!!
            var ticks = 0
            HandGestureCalibrator.fit(listOf(case("short", GestureDirection.LEFT, travel = .13f)), HandSwipeModel(),
                nanoTime = { if (++ticks == 3) job.cancel(); 0L })
            returned = true
        }
        worker.join()
        assertTrue(worker.isCancelled)
        assertFalse(returned)
    }

    @Test fun anImprovementOnMissingCasesMustAlsoPassEveryOldCase() = runBlocking {
        val preparation = case("prep", GestureDirection.RIGHT, travel = .14f)
        val main = case("old", GestureDirection.RIGHT, cue = 1_000_000_000L)
        val old = main.copy(endNs = 2_000_000_000L, frames = preparation.frames +
            GestureMotionFrame(800_000_000L, 800_000_000L, null, null, null, null) +
            main.frames.map { it.copy(observedNs = it.observedNs + main.cueNs, sampleNs = it.sampleNs + main.cueNs) })
        val samples = listOf(old, case("new", GestureDirection.LEFT, travel = .13f))
        val fit = HandGestureCalibrator.fit(samples, HandSwipeModel())
        assertEquals(setOf("old"), fit.score.matchedIds)
        assertEquals(0, fit.score.errors)
        assertEquals(samples.map { it.id }.toSet(), fit.score.evaluations.keys)
    }

    private fun case(id: String, direction: GestureDirection, sign: Float = if (direction == GestureDirection.LEFT) -1f else 1f,
        travel: Float = .24f, cue: Long = 0L): GestureTrainingCase = GestureTrainingCase(id, direction, cue,
        1_000_000_000L, (0..6).map { step -> GestureMotionFrame(step * 70_000_000L, step * 70_000_000L,
            HandMotionPoint(sign * travel * step / 6, 0f, 0f), HandMotionPoint(1f, 0f, 0f), 90f, HandPinchEvidence(0f, null)) }, viewRequired = false)

    private fun verticalCase(id: String, direction: GestureDirection, travel: Float = .32f,
        steps: Int = 8, interval: Long = 22_000_000L): GestureTrainingCase {
        val down = direction == GestureDirection.DOWN
        val frames = mutableListOf<GestureMotionFrame>()
        fun frame(time: Long, y: Float, tilt: Float) = GestureMotionFrame(time, time,
            HandMotionPoint(0f, y, 0f), HandMotionPoint(1f, 0f, 0f), tilt, HandPinchEvidence(.2f, .9f, .99f))
        if (down) for (step in 0..5) frames.add(frame(step * 50_000_000L, step * .024f, 75f))
        val cue = if (down) 251_000_000L else 0L
        for (step in 0..steps) frames.add(frame(cue + step * interval,
            if (down) .12f - travel * step / steps else travel * step / steps, 25f))
        return GestureTrainingCase(id, direction, cue, cue + 1_000_000_000L, frames, viewRequired = false)
    }

    @Test fun scoringKeepsFourIndependentDirectionsAndTheWholeRecordContract() = runBlocking {
        val samples = listOf(case("left", GestureDirection.LEFT), case("right", GestureDirection.RIGHT),
            verticalCase("up", GestureDirection.UP), verticalCase("down", GestureDirection.DOWN))
        val score = HandGestureCalibrator.evaluate(HandSwipeModel(), samples)
        assertEquals(samples.map { it.id }.toSet(), score.matchedIds)
        assertEquals(GestureDirection.entries.associateWith { 1 }, score.matchedCounts)
        assertEquals(0, score.errors)
        val early = HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(samples[2].copy(cueNs = 800_000_000L)))
        assertTrue(early.matchedIds.isEmpty()); assertTrue(early.errors > 0)
    }

    @Test fun mixedFourDirectionCalibrationLearnsSmallVerticalStrokesWithoutLosingHorizontalCases() = runBlocking {
        val samples = listOf(case("left", GestureDirection.LEFT), case("right", GestureDirection.RIGHT),
            verticalCase("small-up", GestureDirection.UP, .095f, 5, 20_000_000L),
            verticalCase("small-down", GestureDirection.DOWN, .07f, 5, 22_000_000L))
        val initial = HandGestureCalibrator.evaluate(HandSwipeModel(), samples)
        assertEquals(setOf("left", "right"), initial.matchedIds)
        val fit = HandGestureCalibrator.fit(samples, HandSwipeModel())
        assertEquals(samples.map { it.id }.toSet(), fit.score.matchedIds)
        assertEquals(GestureDirection.entries.associateWith { 1 }, fit.score.matchedCounts)
        assertEquals(0, fit.score.errors)
        assertEquals(HandSwipeModel().pinchEnterStrength, fit.model.pinchEnterStrength)
        assertEquals(HandSwipeModel().verticalReleaseStrength, fit.model.verticalReleaseStrength)
    }

    @Test fun removingAnUpGroupRefitsRemainingDirectionsWithoutItsLearnedThresholds() = runBlocking {
        val down = verticalCase("down", GestureDirection.DOWN, .07f, 5, 22_000_000L)
        val fit = HandGestureCalibrator.fit(listOf(case("left", GestureDirection.LEFT), down), HandSwipeModel())
        assertEquals(setOf("left", "down"), fit.score.matchedIds)
        assertEquals(0, fit.score.matchedCounts.getValue(GestureDirection.UP))
        assertEquals(0, fit.score.matchedCounts.getValue(GestureDirection.RIGHT))
        assertEquals(HandSwipeModel().shortUpTravelM, fit.model.shortUpTravelM)
        assertEquals(HandSwipeModel().shortUpSpeedMps, fit.model.shortUpSpeedMps)
    }

    @Test fun verticalLabelsCannotTurnHorizontalMotionIntoUpOrDown() = runBlocking {
        for (direction in listOf(GestureDirection.UP, GestureDirection.DOWN)) {
            val sample = case("wrong", GestureDirection.RIGHT).copy(direction = direction)
            val result = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
            assertTrue(result.score.matchedIds.isEmpty())
        }
    }

    @Test fun storedUpDownCasesPreserveDirectionAndOriginalRecordingModelIdentity() {
        for (direction in GestureDirection.entries) {
            val original = (if (direction.vertical) verticalCase(direction.name, direction) else case(direction.name, direction))
                .copy(recordedModelId = "four-direction-trajectory-v9")
            assertEquals(original, GestureProfileCodec.readCase(GestureProfileCodec.caseJson(original)))
        }
    }

    @Test fun matchingCountsBothDirectionsThroughTheProductionRecognizer() = runBlocking {
        val score = HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(case("left", GestureDirection.LEFT), case("right", GestureDirection.RIGHT)))
        assertEquals(setOf("left", "right"), score.matchedIds)
        assertEquals(1, score.matchedCounts.getValue(GestureDirection.LEFT)); assertEquals(1, score.matchedCounts.getValue(GestureDirection.RIGHT)); assertEquals(0, score.errors)
    }

    @Test fun strictNewRecordingsUseTheViewAndCannotLearnAroundIt() = runBlocking {
        val base = case("center", GestureDirection.RIGHT).copy(viewRequired = true)
        val center = base.copy(frames = base.frames.map { f -> f.copy(viewLocal = HandMotionPoint(f.point!!.x, 0f, -.8f)) })
        assertEquals(setOf("center"), HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(center)).matchedIds)
        for (view in listOf(null, HandMotionPoint(0f, -.5f, -.4f))) {
            val outside = base.copy(frames = base.frames.map { it.copy(viewLocal = view) })
            assertTrue(HandGestureCalibrator.fit(listOf(outside), HandSwipeModel()).score.matchedIds.isEmpty())
        }
    }

    @Test fun aStrictRecordedStrokeMayFinishOutsideTheCentralStartBox() = runBlocking {
        val base = case("outbound-view", GestureDirection.RIGHT).copy(viewRequired = true)
        val sample = base.copy(frames = base.frames.map { f -> f.copy(viewLocal = HandMotionPoint(.2f + f.point!!.x, 0f, -.4f)) })
        assertFalse(HandGestureView.contains(sample.frames.last().viewLocal))
        assertTrue(HandGestureView.allowsStroke(sample.frames.last().viewLocal))
        val stored = GestureProfileCodec.readCase(GestureProfileCodec.caseJson(sample))
        assertEquals(setOf(sample.id), HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(stored)).matchedIds)
    }

    @Test fun missingViewInNewSavedRecordingsNeverBecomesALegacyBypass() {
        val original = case("missing-view", GestureDirection.LEFT).copy(viewRequired = true)
        val decoded = GestureProfileCodec.readCase(GestureProfileCodec.caseJson(original))
        assertTrue(decoded.viewRequired); assertTrue(decoded.frames.all { it.viewLocal == null })
        val withView = original.copy(frames = original.frames.map { it.copy(viewLocal = HandMotionPoint(.1f, -.1f, -.8f)) })
        assertEquals(withView, GestureProfileCodec.readCase(GestureProfileCodec.caseJson(withView)))
    }

    @Test fun oldRecordingsKeepTheirExplicitMotionOnlyMeaningWithoutInventingViewPositions() {
        val old = GestureProfileCodec.caseJson(case("old-view", GestureDirection.LEFT))
        old.remove("view_required")
        val frames = old.getJSONArray("frames")
        for (i in 0 until frames.length()) {
            val f = frames.getJSONArray(i)
            while (f.length() > 8) f.remove(f.length() - 1)
        }
        val decoded = GestureProfileCodec.readCase(old)
        assertFalse(decoded.viewRequired); assertTrue(decoded.frames.all { it.viewLocal == null })
    }

    @Test fun preparationEventsAndWrongDirectionAreNotSuccessfulCases() = runBlocking {
        val score = HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(
            case("early", GestureDirection.RIGHT, cue = 800_000_000L), case("wrong", GestureDirection.LEFT, sign = 1f)))
        assertTrue(score.matchedIds.isEmpty()); assertEquals(2, score.errors)
    }

    @Test fun aSingleShortSlowSampleCanCalibrateWithoutAQuota() = runBlocking {
        val sample = case("short", GestureDirection.LEFT, travel = .13f)
        assertTrue(HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(sample)).matchedIds.isEmpty())
        val result = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
        assertEquals(setOf("short"), result.score.matchedIds)
        assertEquals(HandSwipeModel().pinchEnterStrength, result.model.pinchEnterStrength)
        assertEquals(HandSwipeModel().pinchCloseRatio, result.model.pinchCloseRatio)
    }

    @Test fun theIntentLabelCannotChangeRecognizedDirection() = runBlocking {
        val result = HandGestureCalibrator.fit(listOf(case("wrong", GestureDirection.LEFT, sign = 1f)), HandSwipeModel())
        assertTrue(result.score.matchedIds.isEmpty())
    }

    @Test fun missingMotionRemainsAnUnmatchedSavedCase() = runBlocking {
        val sample = GestureTrainingCase("missing", GestureDirection.LEFT, 0, 1_000_000_000L,
            listOf(GestureMotionFrame(0, 0, null, null, null, null)))
        val result = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
        assertTrue(result.score.matchedIds.isEmpty())
    }

    @Test fun alreadyMatchingDataDoesNotDriftAwayFromTheDefault() = runBlocking {
        val result = HandGestureCalibrator.fit(listOf(case("right", GestureDirection.RIGHT)), HandSwipeModel(travelM = .12f))
        assertEquals(HandSwipeModel(), result.model)
    }

    @Test fun savedCasesRetainUnknownFramesPinchAndRecordingParameters() {
        val original = case("local", GestureDirection.LEFT).copy(recordedModel = HandSwipeModel(travelM = .14f),
            parameterRevision = 9, recordedModelId = "upright-pinch-trajectory-v5", frames = listOf(
                GestureMotionFrame(7, 3, HandMotionPoint(1f, 2f, 3f), HandMotionPoint(1f, 0f, 0f), 80f, HandPinchEvidence(null, .8f, .95f)),
                GestureMotionFrame(9, 9, null, null, null, null)))
        val decoded = GestureProfileCodec.readCase(GestureProfileCodec.caseJson(original))
        assertEquals(original.copy(frames = original.frames.map { it.copy(pinch = it.pinch ?: HandPinchEvidence(null, null)) }), decoded)
    }

    @Test fun oldFramesWithoutFingerShapeKeepThatEvidenceUnknown() {
        val old = GestureProfileCodec.caseJson(case("old", GestureDirection.LEFT))
        val frames = old.getJSONArray("frames")
        for (i in 0 until frames.length()) {
            val frame = frames.getJSONArray(i)
            while (frame.length() > 7) frame.remove(frame.length() - 1)
        }
        assertTrue(GestureProfileCodec.readCase(old).frames.all { it.pinch?.fingerExtension == null })
    }

    @Test fun parameterStoragePreservesTheEntireModel() {
        val model = HandSwipeModel(.14f, 2f, 65f, 50f, .8f, .12f, 1f, 3f, .8f, .4f, .25f, .6f,
            .14f, 1.5f, 42f, 1.7f, .55f, .09f, .85f, 52f, .11f, 1.2f)
        assertEquals(model, GestureProfileCodec.readModel(GestureProfileCodec.modelJson(model)))
    }

    @Test fun oldTwelveParameterModelsKeepTheirValuesAndGainVerticalDefaults() {
        val old = org.json.JSONArray(listOf(.14, 2.0, 65.0, 50.0, .8, .12, 1.0, 3.0, .8, .4, .25, .6))
        val model = GestureProfileCodec.readModel(old)
        assertEquals(.14f, model.travelM); assertEquals(.4f, model.pinchExitStrength)
        assertEquals(HandSwipeModel().verticalSpeedMps, model.verticalSpeedMps)
        assertEquals(HandSwipeModel().verticalTiltDegrees, model.verticalTiltDegrees)
    }

    @Test fun oldSeventeenParameterModelsGainIndependentDownDefaults() {
        val old = GestureProfileCodec.modelJson(HandSwipeModel(verticalSpeedMps = 1.5f))
        while (old.length() > 17) old.remove(old.length() - 1)
        val model = GestureProfileCodec.readModel(old)
        assertEquals(1.5f, model.verticalSpeedMps)
        assertEquals(.08f, model.downTravelM); assertEquals(.75f, model.downSpeedMps)
        assertEquals(55f, model.downTiltDegrees)
    }

    @Test fun oldTwentyParameterModelsKeepDownSettingsAndGainShortUpDefaults() {
        val old = GestureProfileCodec.modelJson(HandSwipeModel(downSpeedMps = .85f, downTiltDegrees = 52f))
        while (old.length() > 20) old.remove(old.length() - 1)
        val model = GestureProfileCodec.readModel(old)
        assertEquals(.85f, model.downSpeedMps); assertEquals(52f, model.downTiltDegrees)
        assertEquals(.10f, model.shortUpTravelM); assertEquals(1.1f, model.shortUpSpeedMps)
    }

    @Test fun aVerticalEventInAHorizontalTrainingCaseCountsAsWrongDirection() = runBlocking {
        val sample = case("vertical-wrong", GestureDirection.RIGHT).copy(frames = (0..8).map { step ->
            GestureMotionFrame(step * 22_000_000L, step * 22_000_000L, HandMotionPoint(0f, step * .04f, 0f),
                HandMotionPoint(1f, 0f, 0f), 25f, HandPinchEvidence(.2f, .8f)) })
        val result = HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(sample))
        assertTrue(result.matchedIds.isEmpty()); assertEquals(1, result.errors)
        assertEquals(0, result.matchedCounts.getValue(GestureDirection.RIGHT))
    }
    @Test fun calibrationLearnsReleaseAfterTheRecordingButtonPinch() = runBlocking {
        val sample = case("release", GestureDirection.LEFT, cue = 100_000_000L).let { c -> c.copy(frames =
            listOf(GestureMotionFrame(0, 0, HandMotionPoint(0f, 0f, 0f), HandMotionPoint(1f, 0f, 0f),
                90f, HandPinchEvidence(.7f, .25f))) + c.frames.map { f -> f.copy(
                    observedNs = f.observedNs + 100_000_000L, sampleNs = f.sampleNs + 100_000_000L,
                    pinch = HandPinchEvidence(.5f, .8f)) }) }
        assertTrue(HandGestureCalibrator.evaluate(HandSwipeModel(), listOf(sample)).matchedIds.isEmpty())
        val result = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
        assertEquals(setOf("release"), result.score.matchedIds)
        assertEquals(.7f, result.model.pinchEnterStrength)
        assertTrue(result.model.pinchExitStrength >= .5f)
    }

    @Test fun releaseCalibrationDoesNotTurnHeldPinchingIntoASwipe() = runBlocking {
        val sample = case("held", GestureDirection.LEFT).let { c -> c.copy(frames = c.frames.map {
            it.copy(pinch = HandPinchEvidence(.7f, .25f)) }) }
        val result = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
        assertTrue(result.score.matchedIds.isEmpty())
        assertEquals(HandSwipeModel(), result.model)
    }

    @Test fun oneRecordingCanLearnCoupledPinchReleaseAndWristRollTolerance() = runBlocking {
        val angles = listOf(70f, 65f, 44f, 44f, 48f, 47f, 60f)
        val sample = case("release-roll", GestureDirection.LEFT, cue = 100_000_000L).let { c -> c.copy(frames =
            listOf(GestureMotionFrame(0, 0, HandMotionPoint(0f, 0f, 0f), HandMotionPoint(1f, 0f, 0f),
                90f, HandPinchEvidence(.7f, .25f))) + c.frames.mapIndexed { index, f -> f.copy(
                    observedNs = f.observedNs + 100_000_000L, sampleNs = f.sampleNs + 100_000_000L,
                    tilt = angles[index], pinch = HandPinchEvidence(.5f, .8f)) }) }
        assertTrue(HandGestureCalibrator.evaluate(HandSwipeModel(pinchExitStrength = .5f), listOf(sample)).matchedIds.isEmpty())
        assertTrue(HandGestureCalibrator.evaluate(HandSwipeModel(uprightExitDegrees = 40f), listOf(sample)).matchedIds.isEmpty())
        val result = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
        assertEquals(setOf("release-roll"), result.score.matchedIds)
        assertEquals(0, result.score.errors)
        assertTrue(result.model.uprightEnterDegrees >= 50f)
        assertEquals(40f, result.model.uprightExitDegrees)
        assertTrue(result.model.pinchExitStrength >= .5f)
    }

    @Test fun wristRollAndCurvedPathCanBeLearnedTogetherFromOneRecording() = runBlocking {
        val angles = listOf(70f, 65f, 44f, 44f, 48f, 47f, 60f)
        val depth = listOf(0f, .022f, -.022f, .022f, -.022f, .022f, 0f)
        val sample = case("roll-path", GestureDirection.RIGHT).let { c -> c.copy(frames = c.frames.mapIndexed { index, f ->
            f.copy(point = HandMotionPoint(index * .04f, 0f, depth[index]), tilt = angles[index]) }) }
        assertTrue(HandGestureCalibrator.evaluate(HandSwipeModel(uprightExitDegrees = 40f), listOf(sample)).matchedIds.isEmpty())
        assertTrue(HandGestureCalibrator.evaluate(HandSwipeModel(straightness = .7f), listOf(sample)).matchedIds.isEmpty())
        val fit = HandGestureCalibrator.fit(listOf(sample), HandSwipeModel())
        assertEquals(setOf("roll-path"), fit.score.matchedIds); assertEquals(0, fit.score.errors)
        assertEquals(40f, fit.model.uprightExitDegrees); assertTrue(fit.model.straightness <= .7f)
    }

}
