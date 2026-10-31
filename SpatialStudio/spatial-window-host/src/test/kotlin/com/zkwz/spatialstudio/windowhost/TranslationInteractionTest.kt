package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class TranslationInteractionTest {
    @Test fun fixedLeftOriginDoesNotFeedWidthChangesBackIntoStationaryPointerEvents() {
        val initial = TranslationPanelSize(400f, 560f)
        for (movement in listOf(-50f, -2f, 2f, 100f, 400f)) {
            val session = TranslationResizeSession(initial, 390f, 550f)
            repeat(32) {
                // Fixed-left native and spatial origins: no width-dependent X offset.
                val requested = session.move(390f + movement, 550f)
                assertEquals((initial.width + movement).coerceIn(300f, 450f), requested.width)
                assertEquals(initial.height, requested.height)
            }
        }
    }

    @Test fun sideControlsFollowTheFoldedRightEdgeAndRestoreWhenClosed() {
        assertEquals(TranslationSidePlacement(-12f, 0f, false), translationSidePlacement(false, 900f))
        val initial = translationSidePlacement(true, 400f)
        assertTrue(initial.folded)
        assertEquals(383.3946f, initial.xDp, .001f)
        assertEquals(139.5442f, initial.zDp, .001f)
        val wider = translationSidePlacement(true, 900f)
        assertTrue(wider.xDp > initial.xDp)
        assertTrue(wider.zDp > initial.zDp)
        assertEquals(908f, kotlin.math.hypot(wider.xDp, wider.zDp), .001f)
        assertEquals(TranslationSidePlacement(-12f, 0f, false), translationSidePlacement(false, 400f))
        assertEquals(0f, initial.yDp)
        assertEquals(0f, wider.yDp)
    }
    @Test fun enterSubmitsAndControlEnterInsertsANewline() {
        assertEquals(TranslationEnterAction.SUBMIT, translationEnterAction(66, false))
        assertEquals(TranslationEnterAction.NEWLINE, translationEnterAction(66, true))
        assertEquals(TranslationEnterAction.SUBMIT, translationEnterAction(160, false))
        assertEquals(TranslationEnterAction.NONE, translationEnterAction(66, false, alt = true))
        assertEquals(TranslationEnterAction.NONE, translationEnterAction(29, false))
    }
    @Test fun resizeKeepsTheGrabInsetAndUsesOnlyTheEventsLocalSample() {
        val session = TranslationResizeSession(TranslationPanelSize(400f, 560f), 390f, 550f)
        assertEquals(TranslationPanelSize(440f, 610f), session.move(430f, 600f))
        repeat(20) { assertEquals(TranslationPanelSize(440f, 610f), session.move(430f, 600f)) }
        assertEquals(TranslationPanelSize(400f, 560f), session.move(390f, 550f))
        assertEquals(TranslationPanelSize(300f, 240f), session.move(-2000f, -2000f))
        assertEquals(TranslationPanelSize(450f, 1200f), session.move(2000f, 2000f))
        assertEquals(TranslationPanelSize(440f, 610f), session.move(430f, 600f))
    }
    @Test fun delayedOlderMoveCannotUndoTheNewerHorizontalTarget() {
        val session = TranslationResizeSession(TranslationPanelSize(400f, 560f), 390f, 550f, startedAtNanos = 100)
        assertEquals(TranslationPanelSize(440f, 560f), session.move(430f, 550f, 300))
        assertEquals(TranslationPanelSize(440f, 560f), session.move(410f, 550f, 200))
        assertEquals("equal timestamps may still contain a valid newer delivered sample", TranslationPanelSize(445f, 560f),
            session.move(435f, 550f, 300))
        assertEquals(TranslationPanelSize(430f, 560f), session.move(420f, 550f, 400))
    }
    @Test fun stoppedPhysicalPointerConvergesWhenCenteredResizeMovesTheLocalOrigin() {
        for (movement in listOf(-100f, -2f, 2f, 50f, 200f)) {
            val initial = TranslationPanelSize(400f, 560f)
            val session = TranslationResizeSession(initial, 390f, 550f)
            var actual = initial
            val heights = mutableListOf<Float>()
            // Only the first displacement is physical. All later coordinate changes
            // come from the centered window's top edge moving under the fixed pointer.
            repeat(32) {
                val eventY = 550f + movement + (actual.height - initial.height) / 2f
                val requested = session.move(390f, eventY)
                actual = requested.copy(height = requested.height.roundToInt().toFloat())
                heights += actual.height
            }
            val expected = (initial.height + 2 * movement).coerceIn(240f, 1200f)
            assertEquals("centered geometry tracks the fixed physical grab point", expected, actual.height, 1f)
            assertEquals("repeated stationary events must reach a fixed size", 1, heights.takeLast(12).distinct().size)
            assertEquals(initial.width, actual.width)
        }
    }
    @Test fun doubledLocalDeltaReproducesGrowthWithAStationaryPhysicalPointer() {
        val initial = 560f
        var actual = initial
        repeat(20) {
            val eventY = 550f + 2f + (actual - initial) / 2f
            actual = (initial + 2 * (eventY - 550f)).coerceIn(240f, 1200f)
        }
        assertEquals("the old rule adds another four pixels per synthetic event", 640f, actual)
    }
    @Test fun speechPreservesAllTextAndNeverSplitsSurrogatePairs() {
        val source = "a".repeat(799) + "\uD83D\uDE00" + "中".repeat(1500)
        val chunks = translationSpeechChunks(source)
        assertEquals(source, chunks.joinToString(""))
        assertTrue(chunks.all { it.length <= 800 && !it.first().isLowSurrogate() && !it.last().isHighSurrogate() })
        assertTrue(translationSpeechChunks("   ").isEmpty())
    }
}
