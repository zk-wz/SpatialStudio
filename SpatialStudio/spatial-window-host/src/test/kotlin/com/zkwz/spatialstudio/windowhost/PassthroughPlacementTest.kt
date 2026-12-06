package com.zkwz.spatialstudio.windowhost

import com.pico.spatial.core.math.Vector3
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PassthroughPlacementTest {
    private val view = PassthroughView(Vector3.ZERO, EnvironmentCutoutDirection(0f, 0f))

    private fun closedStroke(offset: Float): EnvironmentCutoutOpening {
        val points = listOf(-.06f to -.05f, .06f to -.05f, .06f to .05f, -.06f to .05f, -.06f to -.05f)
            .map { (x, y) -> Vector3(offset + x, y, -.4f) }
        return checkNotNull(fitPassthroughStroke(view, points))
    }

    @Test fun releasingTwoClosedStrokesWithoutRoomAccessKeepsBothPlacements() = runTest {
        val contours = listOf(closedStroke(-.12f), closedStroke(.12f))
        val placements = contours.mapIndexed { index, contour ->
            val placement = PassthroughPlacement(index.toLong(), contour, false, this,
                { false }, { throw AssertionError("Room access unavailable") }, { null })
            placement.present()
            runCurrent()
            placement
        }
        for ((contour, placement) in contours.zip(placements)) {
            val opening = checkNotNull(placement.present())
            assertEquals(.5f, opening.distance, 0f)
            assertEquals(contour.worldOutline(), opening.worldOutline())
        }
    }

    @Test fun stillVisibleAfterPauseFallsBackWithoutWaitingForTheInterruptedScan() = runTest {
        val reply = CompletableDeferred<Float>()
        var resumed = true
        val placement = PassthroughPlacement(1, closedStroke(0f), false, this,
            { resumed }, { reply.await() }, { null })
        placement.present()
        runCurrent()
        assertNull(placement.opening)
        resumed = false
        placement.pause()
        placement.present()
        runCurrent()
        reply.complete(.7f)
        runCurrent()
        assertEquals(.5f, checkNotNull(placement.opening).distance, 0f)
    }

    @Test fun hiddenThenResumedRemeasuresOnlyOnTheNextFrame() = runTest {
        val first = CompletableDeferred<Float>()
        val resumed = CompletableDeferred<Float>()
        var attempts = 0
        val placement = PassthroughPlacement(2, closedStroke(0f), false, this,
            { true }, { if (++attempts == 1) first.await() else resumed.await() }, { null })
        placement.present()
        runCurrent()
        placement.pause()
        first.complete(.45f)
        runCurrent()
        assertNull(placement.opening)
        placement.present()
        runCurrent()
        resumed.complete(.71f)
        runCurrent()
        assertEquals(.71f, checkNotNull(placement.present()).distance, 0f)
    }

    @Test fun cancellingDraftCannotReplaceAnAlreadyPlacedWindow() = runTest {
        val saved = closedStroke(-.12f).copy(distance = .64f)
        val existing = PassthroughPlacement(1, saved, true, this,
            { error("A restored window does not need room access") }, { error("Unexpected measurement") }, { null })
        val job = Job(coroutineContext[Job])
        val reply = CompletableDeferred<Float>()
        val draft = PassthroughPlacement(2, closedStroke(.12f), false, CoroutineScope(coroutineContext + job),
            { true }, { reply.await() }, { null })
        draft.present()
        runCurrent()
        job.cancel()
        reply.complete(.7f)
        runCurrent()
        assertNull(draft.opening)
        assertEquals(saved, existing.present())
    }
}
