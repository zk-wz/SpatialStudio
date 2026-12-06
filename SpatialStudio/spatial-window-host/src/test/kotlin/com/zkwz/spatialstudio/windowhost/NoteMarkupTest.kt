package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.text.TextRange
import java.io.ByteArrayOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NoteMarkupTest {
    private fun reopen(source: String): NoteSource {
        val file = ByteArrayOutputStream()
        writeNoteSource(file, source)
        return readNoteSource(file.toByteArray().inputStream())
    }

    @Test fun reopenedRichNoteKeepsEditableSourceAndFormattedParagraphs() {
        val markup = "# 今日计划\n\n- Call **Zoë**\n- 😀 *散步*\n"
        val saved = reopen(markup)
        assertEquals(markup, saved.forEditing())
        val doc = saved.document
        assertEquals("今日计划\n\n• Call Zoë\n• 😀 散步\n", doc.text)
        fun fragments(style: NoteStyle) = doc.runs.filter { it.style == style }.map { doc.text.substring(it.start, it.end) }
        assertEquals(listOf("今日计划"), fragments(NoteStyle.Heading))
        assertEquals(listOf("Zoë"), fragments(NoteStyle.Bold))
        assertEquals(listOf("散步"), fragments(NoteStyle.Italic))
        assertEquals(listOf("• Call Zoë\n", "• 😀 散步\n"), fragments(NoteStyle.ListItem))
    }

    @Test fun legacyNotesKeepExactLiteralAppearanceEvenAfterEditingAndSaving() {
        for (literal in listOf("", "# Old title\n- **not bold**\n*literal* and \\*\n", "\uFEFF\u0000ÿ # raw\\n`_`\r\n")) {
            val old = readNoteSource(literal.byteInputStream())
            assertFalse(old.rich)
            assertEquals(NoteDocument(literal), old.document)
            val migrated = reopen(old.forEditing())
            assertTrue(migrated.rich)
            assertEquals(NoteDocument(literal), migrated.document)
        }
    }

    @Test fun inlineRichClipboardCanSwitchEmphasisWithoutWhitespace() {
        val doc = parseNoteMarkup("**A***B***C**")
        assertEquals("ABC", doc.text)
        assertEquals(listOf(NoteRun(0, 1, NoteStyle.Bold), NoteRun(1, 2, NoteStyle.Italic), NoteRun(2, 3, NoteStyle.Bold)), doc.runs)
    }

    @Test fun escapedMarkersIncompleteMarkupAndHtmlStayLiteral() {
        val doc = parseNoteMarkup("\\# title\n\\- x\\* \\_\\`\\\\\n**open\n<img src='remote'>")
        assertEquals(NoteDocument("# title\n- x* _`\\\n**open\n<img src='remote'>"), doc)
    }

    @Test fun historyInsertionReplacesBackwardSelectionAndPutsCaretAfterMarkup() {
        val source = "A 😀 old Z"
        val state = NoteEditingState(TextFieldState(source, TextRange(source.indexOf(" Z"), source.indexOf("old"))))
        state.show(NoteMode.Preview)
        state.insert("**新**")
        assertEquals(NoteMode.Rich, state.mode)
        assertEquals("A 😀 **新** Z", state.text.text.toString())
        assertEquals(TextRange("A 😀 **新**".length), state.bookmark)
        assertEquals("A 😀 新 Z", parseNoteMarkup(state.text.text.toString()).text)
    }

    @Test fun historyInsertionAtCaretKeepsBothNeighbors() {
        val state = NoteEditingState(TextFieldState("前后", TextRange(1)))
        state.insert("😀")
        state.show(NoteMode.Markdown)
        assertEquals("前😀后", state.text.text.toString())
        assertEquals(TextRange(3), state.text.selection)
    }

    @Test fun localPictureSurvivesReopenWithItsPositionAndIsDeletedAsOneAtom() {
        val id = "ed".repeat(32)
        val token = noteImageMarkup(id)
        val source = "# 前${token}后"
        val projection = projectNote(source)
        assertEquals(listOf(NoteImage(1, id)), reopen(source).document.images)
        val after = source.indexOf('后')
        assertEquals(2, projection.displayOffset(after))
        val deletion = richNoteEdit(source, projection, after - 1, after, "")
        assertEquals("# 前后", source.replaceRange(deletion.from, deletion.until, deletion.text))
        assertEquals(3, deletion.caret)
    }

    @Test fun unsupportedPictureUrlsAndLiteralPictureSyntaxNeverLoadAnAttachment() {
        val local = noteImageMarkup("0".repeat(64))
        val literal = "![](file:///private) ![](https://example.invalid/x) ![](content://sample/x) $local"
        assertEquals(NoteDocument(literal), reopen(NoteSource(literal, rich = false).forEditing()).document)
        assertEquals(NoteDocument(literal.substringBeforeLast(' ')), parseNoteMarkup(literal.substringBeforeLast(' ')))
    }

    @Test fun richTypingAcrossEmphasisKeepsTheUntouchedStylesAndTreatsMarkdownCharactersLiterally() {
        val source = "**ab**c*de*"
        val edit = richNoteEdit(source, projectNote(source), source.indexOf('b'), source.indexOf('e'), "*新*")
        val rendered = parseNoteMarkup(source.replaceRange(edit.from, edit.until, edit.text))
        assertEquals(NoteDocument("a*新*e", listOf(NoteRun(0, 4, NoteStyle.Bold), NoteRun(4, 5, NoteStyle.Italic))), rendered)
    }

    @Test fun modeSwitchesKeepSourceFormattingAndTheOriginalBackwardSelection() {
        val source = "# 甲**粗体**\n- *乙*"
        val selection = TextRange(source.indexOf("**\n"), source.indexOf('粗'))
        val state = NoteEditingState(TextFieldState(source, selection))
        state.show(NoteMode.Markdown)
        state.show(NoteMode.Preview)
        state.show(NoteMode.Rich)
        assertEquals(source, state.text.text.toString())
        assertEquals(selection, state.text.selection)
        state.format(NoteTool.Bold)
        assertEquals("# 甲粗体\n- *乙*", state.text.text.toString())
    }

    @Test fun richReturnContinuesAListAndReopensInlineEmphasisOnTheNextLine() {
        val source = "- **茶水**"
        val at = source.indexOf('水')
        val edit = richNoteEdit(source, projectNote(source), at, at, "\n")
        val result = source.replaceRange(edit.from, edit.until, edit.text)
        assertEquals("- **茶**\n- **水**", result)
        assertEquals(result.indexOf('水'), edit.caret)
    }
}
