package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Test

class TranslationInteractionTest {
    @Test fun enterSubmitsAndControlEnterInsertsANewline() {
        assertEquals(TranslationEnterAction.SUBMIT, translationEnterAction(66, false))
        assertEquals(TranslationEnterAction.NEWLINE, translationEnterAction(66, true))
        assertEquals(TranslationEnterAction.SUBMIT, translationEnterAction(160, false))
        assertEquals(TranslationEnterAction.NONE, translationEnterAction(66, false, alt = true))
        assertEquals(TranslationEnterAction.NONE, translationEnterAction(29, false))
    }
    @Test fun centeredResizeChangesBothEdgesAndStationaryPointerCannotFeedBack() {
        val session = TranslationResizeSession(TranslationPanelSize(400f, 560f), 390f, 270f)
        val resized = session.move(490f, 320f)
        assertEquals(TranslationPanelSize(500f, 660f), resized)
        // After relayout, the same physical pointer is still 320dp from the parent's center.
        assertEquals(resized, session.move(490f, 320f))
        assertEquals(TranslationPanelSize(300f, 240f), session.move(-2000f, -2000f))
        assertEquals(TranslationPanelSize(900f, 1200f), session.move(2000f, 2000f))
    }
    @Test fun speechPreservesAllTextAndNeverSplitsSurrogatePairs() {
        val source = "a".repeat(799) + "\uD83D\uDE00" + "中".repeat(1500)
        val chunks = translationSpeechChunks(source)
        assertEquals(source, chunks.joinToString(""))
        assertTrue(chunks.all { it.length <= 800 && !it.first().isLowSurrogate() && !it.last().isHighSurrogate() })
        assertTrue(translationSpeechChunks("   ").isEmpty())
    }
}
