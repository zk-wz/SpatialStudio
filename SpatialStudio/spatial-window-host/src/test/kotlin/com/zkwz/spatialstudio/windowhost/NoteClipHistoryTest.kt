package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteClipHistoryTest {
    @Test fun recopyMovesToFrontWithoutLosingDistinctFormatting() {
        val plain = NoteClip("word", "word", 100)
        val bold = NoteClip("word", "**word**", 200)
        val recopy = plain.copy(copiedAtMillis = 300)
        val history = listOf(plain, bold, recopy, recopy).fold(emptyList<NoteClip>(), ::updatedNoteHistory)
        assertEquals(listOf(recopy, bold), history)
    }

    @Test fun lateImageDoesNotEvictNewerCopyOrResurrectAnOlderDuplicate() {
        val history = (1..12).map { NoteClip("$it", "$it", it.toLong()) }.fold(emptyList<NoteClip>(), ::updatedNoteHistory)
        val image = NoteClip("", "", 10, "one")
        val recent = updatedNoteHistory(history, image)
        assertEquals(listOf("12", "11", "", "10", "9", "8", "7", "6"), recent.map { it.text })
        assertEquals(recent, updatedNoteHistory(recent, image.copy(copiedAtMillis = 4)))
    }
}
