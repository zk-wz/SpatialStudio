package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.assertEquals
import org.junit.Test

class NoteFormattingTest {
    private data class Field(val text: String, val anchor: Int, val caret: Int = anchor) {
        fun toggle(tool: NoteTool): Field {
            val edit = formatNote(text, anchor, caret, tool)
            return Field(text.replaceRange(edit.from, edit.until, edit.text), edit.anchor, edit.caret)
        }
    }

    @Test fun headingAndListReplaceEachOtherOnCurrentLineAndToggleOffAtCaret() {
        val start = Field("first\nsecond", 8)
        val heading = start.toggle(NoteTool.Heading)
        assertEquals(Field("first\n# second", 10), heading)
        val list = heading.toggle(NoteTool.List)
        assertEquals(Field("first\n- second", 10), list)
        assertEquals(start, list.toggle(NoteTool.List))
    }

    @Test fun reversedLineSelectionSkipsNextLineAtExclusiveEndAndSurvivesUnformatting() {
        val start = Field("one\ntwo\nthree", 8, 1)
        val formatted = start.toggle(NoteTool.List)
        assertEquals(Field("- one\n- two\nthree", 12, 3), formatted)
        assertEquals(start, formatted.toggle(NoteTool.List))
    }

    @Test fun emptyTrailingLineCanBecomeAHeadingWithoutChangingThePreviousLine() {
        val field = Field("done\n", 5)
        assertEquals(Field("done\n# ", 7), field.toggle(NoteTool.Heading))
        assertEquals(field, field.toggle(NoteTool.Heading).toggle(NoteTool.Heading))
    }

    @Test fun boldAtCaretCreatesATypingPositionThatCanBeCancelledOrFilled() {
        val original = Field("前后", 1)
        val ready = original.toggle(NoteTool.Bold)
        assertEquals(Field("前****后", 3), ready)
        assertEquals(original, ready.toggle(NoteTool.Bold))
        assertEquals("前后", parseNoteMarkup(ready.text).text)
        val typed = ready.text.replaceRange(ready.caret, ready.caret, "字")
        assertEquals(NoteDocument("前字后", listOf(NoteRun(1, 2, NoteStyle.Bold))), parseNoteMarkup(typed))
        assertEquals(Field("前字后", 2), Field(typed, 4).toggle(NoteTool.Bold))
    }

    @Test fun boldSpansOnlySelectedContentAcrossParagraphsAndPreservesReverseDirection() {
        val start = Field("# Top\n- 😀 row\nnext", 10, 3)
        val bold = start.toggle(NoteTool.Bold)
        assertEquals("# T**op**\n- **😀** row\nnext", bold.text)
        assertEquals(bold.text.indexOf("** row"), bold.anchor)
        assertEquals(bold.text.indexOf("op"), bold.caret)
        val doc = parseNoteMarkup(bold.text)
        assertEquals(listOf("op", "😀"), doc.runs.filter { it.style == NoteStyle.Bold }.map { doc.text.substring(it.start, it.end) })
        assertEquals(start, bold.toggle(NoteTool.Bold))
    }

    @Test fun boldingLiteralClipboardPunctuationDoesNotTurnItIntoDelimiters() {
        val start = Field("\\*value\\*", 1, 8)
        val bold = start.toggle(NoteTool.Bold)
        assertEquals(NoteDocument("*value*", listOf(NoteRun(0, 7, NoteStyle.Bold))), parseNoteMarkup(bold.text))
        assertEquals(NoteDocument("*value*"), parseNoteMarkup(bold.toggle(NoteTool.Bold).text))
        val unfinished = Field("**unfinished", 0, 12).toggle(NoteTool.Bold)
        assertEquals(NoteDocument("**unfinished", listOf(NoteRun(0, 12, NoteStyle.Bold))), parseNoteMarkup(unfinished.text))
    }

    @Test fun togglingPartialBoldKeepsSurroundingRunAndMixedSelectionCanBeUnified() {
        val partial = Field("**abcd**!", 3, 5).toggle(NoteTool.Bold)
        assertEquals(Field("**a**bc**d**!", 5, 7), partial)
        assertEquals(Field("**abcd**!", 3, 5), partial.toggle(NoteTool.Bold))
        assertEquals(Field("**abc**", 2, 5), Field("**a**bc", 2, 7).toggle(NoteTool.Bold))
    }
}
