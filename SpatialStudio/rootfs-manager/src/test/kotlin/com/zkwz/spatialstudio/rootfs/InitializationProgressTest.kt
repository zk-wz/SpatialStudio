package com.zkwz.spatialstudio.rootfs

import org.junit.Assert.*
import org.junit.Test

class InitializationProgressTest {
    private var now = 1_000_000L
    private fun tracker(vararg ids: String) = InitializationProgress(ids.map { InitializationSegment(it, it) }, { now }) {}

    @Test fun extractionDoesNotCompleteBeforeVerificationAndOverlayBytesDoNotResetImage() {
        val tracker = tracker("261102/overlay")
        val progress = tracker.reporter("261102")
        progress.image(50, 100)
        progress.image(40, 100)
        assertEquals(0.5f, tracker.snapshot().fraction)
        progress.image(100, 100)
        assertEquals(InitializationStage.IMAGE, tracker.snapshot().stage)
        assertTrue(tracker.snapshot().fraction < 1f)
        now += 2_000_000_000
        progress.image(100, 100, complete = true)
        progress.begin("overlay")
        progress.bytes(1, 200)
        assertEquals(1f, tracker.snapshot().imageFraction)
        assertEquals(0f, tracker.snapshot().fraction)
        assertEquals(2000, tracker.snapshot().imageDurationMs)
        progress.done("overlay")
        assertEquals(1f, tracker.snapshot().fraction)
    }

    @Test fun selectedPatchSegmentsSumAndDuplicatesNeverDoubleCountOrRestartClock() {
        val tracker = tracker("261102/install", "261102-1/remove", "261102-1/install")
        val a = tracker.reporter("261102")
        val b = tracker.reporter("261102-1")
        a.begin("install")
        now += 2_000_000_000
        a.begin("install")
        a.done("install")
        a.done("install")
        assertEquals(1, tracker.snapshot().completed)
        assertEquals(2000, tracker.snapshot().segments.first().durationMs)
        b.skip("remove")
        assertEquals(2f / 3, tracker.snapshot().fraction)
        b.begin("install")
        b.done("install")
        assertEquals(3, tracker.snapshot().completed)
        assertEquals(1f, tracker.snapshot().fraction)
    }

    @Test fun failurePreservesCompletedWorkAndClosedAttemptIgnoresLateCallbacks() {
        val tracker = tracker("261102/first", "261102/second")
        val reporter = tracker.reporter("261102")
        reporter.skip("first")
        reporter.begin("second")
        now += 3_000_000_000
        reporter.fail()
        val failure = tracker.snapshot()
        assertEquals(0.5f, failure.fraction)
        assertTrue(failure.failed)
        assertEquals(SegmentStatus.FAILED, failure.current?.status)
        assertEquals(3000L, failure.current?.durationMs)
        tracker.close()
        reporter.done("second")
        reporter.bytes(100, 100)
        assertEquals(failure, tracker.snapshot())
    }

    @Test fun undeclaredAndOutOfOrderSegmentsAreRejectedWithoutChangingProgress() {
        val tracker = tracker("261102/first", "261102/second")
        val reporter = tracker.reporter("261102")
        for (name in listOf("unknown", "second")) {
            try { reporter.begin(name); fail("must reject $name") } catch (_: IllegalArgumentException) { }
        }
        assertEquals(0, tracker.snapshot().completed)
        try { reporter.done("first"); fail("cannot finish before start") } catch (_: IllegalArgumentException) { }
    }

    @Test fun plansRejectDuplicateIdsAndUnknownSchema() {
        val plan = """{"schemaVersion":1,"patches":[{"id":"261102","steps":[{"id":"install","zh":"安装","en":"Install"}]}]}"""
        assertEquals("Install", InitializationProgress.parsePlan(plan, true).single().title)
        assertEquals("安装", InitializationProgress.parsePlan(plan, false).single().title)
        for (invalid in listOf(plan.replace("Version\":1", "Version\":2"), plan.replace("261102", "../bad"))) {
            try { InitializationProgress.parsePlan(invalid, true); fail("must reject malformed plan") } catch (_: IllegalArgumentException) { }
        }
    }
}
