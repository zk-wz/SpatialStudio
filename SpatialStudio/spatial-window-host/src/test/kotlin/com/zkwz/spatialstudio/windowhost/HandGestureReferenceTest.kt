package com.zkwz.spatialstudio.windowhost

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class HandGestureReferenceTest {
    private fun motion(id: String, travel: Float, direction: GestureDirection? = GestureDirection.LEFT,
        strict: Boolean = false): GestureTrainingCase = GestureTrainingCase(id, direction, 0, 1_000_000_000L,
        (0..6).map { step -> GestureMotionFrame(step * 70_000_000L, step * 70_000_000L,
            HandMotionPoint(-travel * step / 6, 0f, 0f), HandMotionPoint(1f, 0f, 0f), 90f,
            HandPinchEvidence(0f, .9f, .99f), if (strict) HandMotionPoint(0f, 0f, -1f) else null) }, viewRequired = strict)

    @Test fun apkReferenceRetainsSixteenRealRightHandExamplesAndExplicitLegacyNegatives() = runBlocking {
        val bank = GestureReferenceData.load()
        val positives = bank.cases.filter { it.direction != null }
        assertEquals(16, positives.size)
        for (direction in GestureDirection.entries) assertEquals(4, positives.count { it.direction == direction })
        assertTrue(positives.all { it.hand == GestureHand.RIGHT && it.viewRequired })
        assertTrue(bank.cases.all { it.id.startsWith("reference:") })
        val negatives = bank.cases.filter { it.direction == null }
        assertEquals(2, negatives.size)
        assertTrue(negatives.all { !it.viewRequired && it.frames.all { f -> f.viewLocal == null } })
        val score = HandGestureCalibrator.evaluate(bank.defaultModel, bank.cases)
        assertEquals(positives.map { it.id }.toSet(), score.matchedIds)
        assertEquals(0, score.errors)
        assertTrue(score.evaluations.keys.containsAll(negatives.map { it.id }))
    }

    @Test fun addingAndClearingPersonalDataKeepsReferencesAndOnlyPersonalScoresArePublished() = runBlocking {
        val reference = motion("reference", .24f)
        val negative = motion("negative", .02f, null)
        val bank = GestureReferenceData(2, HandSwipeModel(), listOf(reference, negative))
        val personal = motion("personal", .24f).copy(hand = GestureHand.LEFT)
        val all = bank.trainingCases(listOf(personal))
        assertSame(reference, all.first())
        assertEquals(GestureHand.LEFT, all.last().hand)
        val full = HandGestureCalibrator.evaluate(bank.defaultModel, all)
        val visible = full.forCases(listOf(personal))
        assertEquals(setOf("personal"), visible.matchedIds)
        assertEquals(1, visible.matchedCounts.values.sum())
        assertEquals(listOf(reference, negative), bank.trainingCases(emptyList()))
        val cleared = HandGestureCalibrator.fit(bank.trainingCases(emptyList()), bank.defaultModel)
        assertEquals(setOf("reference"), cleared.score.matchedIds)
        assertTrue(cleared.score.forCases(emptyList()).matchedIds.isEmpty())
        assertEquals(0, cleared.score.forCases(emptyList()).matchedCounts.values.sum())
    }

    @Test fun referencesSupportNoIntentWithoutWeakeningPersonalFileDirectionValidation() {
        val source = motion("negative", .2f, null)
        val json = GestureProfileCodec.caseJson(source)
        assertEquals(source, GestureProfileCodec.readReferenceCase(json))
        assertThrows(Exception::class.java) { GestureProfileCodec.readCase(json) }
    }

    @Test fun fewerFalseEventsBreakPositiveQualityTiesWithoutDisablingThePositive() = runBlocking {
        val positive = motion("positive", .24f)
        val negative = motion("negative", .17f, null)
        val cases = listOf(negative, positive) // Input order cannot grant negatives a positive denominator.
        val initial = HandGestureCalibrator.evaluate(HandSwipeModel(), cases)
        assertEquals(1, initial.legacyFalseTriggers)
        val result = HandGestureCalibrator.fit(cases, HandSwipeModel(), nanoTime = { 0L })
        assertEquals(setOf("positive"), result.score.matchedIds)
        assertEquals(0, result.score.errors)
        assertEquals(0, result.score.legacyFalseTriggers)
        assertTrue(result.comparisons <= 192)
    }

    @Test fun aMotionLabelConflictDoesNotOptimizeIntoAllOffOrInventAMatchedNegative() = runBlocking {
        val positive = motion("positive", .24f)
        val negative = positive.copy(id = "negative", direction = null)
        val result = HandGestureCalibrator.fit(listOf(positive, negative), HandSwipeModel(), nanoTime = { 0L })
        assertEquals(setOf("positive"), result.score.matchedIds)
        assertEquals(1, result.score.legacyFalseTriggers)
        assertEquals(0, result.score.errors)
        assertFalse(result.score.evaluations.getValue("negative").matched)
    }

    @Test fun viewAndLegacyFalseTriggersRemainSeparateAndCachedEvaluationsKeepBoth() = runBlocking {
        val strict = motion("strict", .24f, null, strict = true)
        val legacy = motion("legacy", .24f, null)
        val cases = listOf(strict, legacy)
        val first = HandGestureCalibrator.evaluate(HandSwipeModel(), cases)
        assertEquals(1, first.viewFalseTriggers)
        assertEquals(1, first.legacyFalseTriggers)
        assertTrue(first.matchedIds.isEmpty())
        val fit = HandGestureCalibrator.fit(cases, HandSwipeModel(), GestureCalibrationSeed(HandSwipeModel(), first.evaluations),
            nanoTime = { Long.MAX_VALUE })
        assertEquals(2, fit.reusedCases)
        assertEquals(HandGestureCalibrator.evaluate(fit.model, cases), fit.score)
    }
}
