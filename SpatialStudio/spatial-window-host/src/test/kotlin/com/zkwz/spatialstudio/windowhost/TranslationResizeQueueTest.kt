package com.zkwz.spatialstudio.windowhost

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TranslationResizeQueueTest {
    @Test fun fastInputKeepsOneCommitInFlightAndPreservesTheLatestReleasePoint() = runTest {
        val queue = TranslationResizeQueue()
        val firstFrame = CompletableDeferred<Boolean>()
        val submitted = mutableListOf<TranslationResizeUpdate>()
        var inFlight = 0
        var maximum = 0
        val consumer = launch {
            queue.consume { update ->
                inFlight++; maximum = maxOf(maximum, inFlight)
                submitted += update
                try { if (submitted.size == 1) firstFrame.await() else true } finally { inFlight-- }
            }
        }
        queue.begin()
        queue.publish(TranslationPanelSize(420f, 560f))
        runCurrent()
        queue.publish(TranslationPanelSize(500f, 560f))
        queue.publish(TranslationPanelSize(650f, 560f))
        queue.publish(TranslationPanelSize(700f, 570f), finished = true)
        queue.publish(TranslationPanelSize(600f, 560f)) // A late preview cannot overwrite UP.
        runCurrent()
        assertEquals(1, submitted.size)
        firstFrame.complete(true)
        runCurrent()
        assertEquals(listOf(420f, 700f), submitted.map { it.size.width })
        assertEquals(TranslationResizeUpdate(TranslationPanelSize(700f, 570f), true), submitted.last())
        assertEquals(1, maximum)
        consumer.cancelAndJoin(); queue.close()
    }

    @Test fun failedFrameDropsTheOldGestureWithoutPoisoningTheNextOne() = runTest {
        val queue = TranslationResizeQueue()
        val firstFrame = CompletableDeferred<Boolean>()
        val submitted = mutableListOf<TranslationResizeUpdate>()
        val consumer = launch {
            queue.consume { update ->
                submitted += update
                if (submitted.size == 1) firstFrame.await() else true
            }
        }
        queue.begin(); queue.publish(TranslationPanelSize(450f, 560f))
        runCurrent()
        queue.publish(TranslationPanelSize(700f, 560f), finished = true)
        firstFrame.complete(false)
        runCurrent()
        assertEquals(1, submitted.size)
        queue.publish(TranslationPanelSize(800f, 560f))
        runCurrent()
        assertEquals(1, submitted.size)
        queue.begin(); queue.publish(TranslationPanelSize(350f, 560f), finished = true)
        runCurrent()
        assertEquals(listOf(450f, 350f), submitted.map { it.size.width })
        consumer.cancelAndJoin(); queue.close()
    }
}
