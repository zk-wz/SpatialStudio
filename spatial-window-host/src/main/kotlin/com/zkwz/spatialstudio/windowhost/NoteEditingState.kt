package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.TextRange
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

internal enum class NoteMode(val title: Int) {
    Markdown(R.string.note_page_markdown), Rich(R.string.note_page_rich), Preview(R.string.note_page_preview)
}

/** A book's two surfaces share a single source, including the real Host field selection and undo history. */
internal class NoteEditingState(val text: TextFieldState) {
    var mode by mutableStateOf(NoteMode.Rich)
        private set
    var bookmark by mutableStateOf(text.selection)
    var focusRequest by mutableIntStateOf(0)
        private set
    var attaching by mutableStateOf(false)
        private set
    var imageFailed by mutableStateOf(false)
        private set
    private var afterAttachment: (() -> Unit)? = null
    private var lastSource: String? = null
    private lateinit var projected: NoteProjection

    fun projection(source: String): NoteProjection {
        if (lastSource != source) { projected = projectNote(source); lastSource = source }
        return projected
    }

    fun show(next: NoteMode) {
        if (next == mode) return
        mode = next
        if (next != NoteMode.Preview) restoreFocus()
    }

    private fun restoreFocus() {
        if (text.selection != bookmark) text.edit { selection = bookmark }
        focusRequest++
    }

    private fun apply(edit: NoteEdit) {
        text.edit { replace(edit.from, edit.until, edit.text); selection = TextRange(edit.anchor, edit.caret) }
        bookmark = text.selection
    }

    fun format(tool: NoteTool) {
        apply(formatNote(text.text, bookmark.start, bookmark.end, tool))
        restoreFocus()
    }

    fun insert(markup: String) {
        imageFailed = false
        val source = text.text.toString()
        val start = bookmark.min; val end = bookmark.max
        if (mode == NoteMode.Markdown) apply(NoteEdit(start, end, markup, start + markup.length, start + markup.length))
        else apply(richNoteEdit(source, projection(source), start, end, markup, literal = false))
        if (mode == NoteMode.Preview) mode = NoteMode.Rich
        restoreFocus()
    }

    fun attach(clipboard: NoteClipboard, image: String, noteId: String, inserted: () -> Unit) {
        attaching = true; imageFailed = false
        // The user may park the panel or remove the book mid-copy. Finish ownership transfer before cleanup.
        CoroutineScope(Dispatchers.Main.immediate).launch {
            try {
                val retained = clipboard.retainImage(image, noteId)
                if (afterAttachment == null) {
                    imageFailed = !retained
                    if (retained) { insert(noteImageMarkup(image)); inserted() }
                }
            } finally {
                attaching = false
                afterAttachment?.invoke(); afterAttachment = null
            }
        }
    }

    fun discard(cleanup: () -> Unit) { if (attaching) afterAttachment = cleanup else cleanup() }

    private data class Change(val before: TextRange, val after: TextRange, val inserted: String)
    @OptIn(ExperimentalFoundationApi::class)
    val richInput = InputTransformation {
        if (changes.changeCount == 0) return@InputTransformation
        val original = originalText.toString()
        val projection = projection(original)
        // IMEs can submit several replacements in a batch. Use the original positions and rewrite back to front.
        val pending = List(changes.changeCount) { i ->
            val range = changes.getRange(i)
            Change(changes.getOriginalRange(i), range, asCharSequence().subSequence(range.min, range.max).toString())
        }
        for ((before, after, inserted) in pending.asReversed()) {
            var start = before.min; var end = before.max
            if (originalSelection.collapsed && inserted.isEmpty() && start < end &&
                projection.displayOffset(start) == projection.displayOffset(end) &&
                projection.substitutions.none { it.replacement.isNotEmpty() && it.start < end && it.end > start }) {
                val offset = projection.displayOffset(start)
                if (originalSelection.end == end) {
                    while (start > 0 && projection.displayOffset(start) == offset) start = original.offsetByCodePoints(start, -1)
                } else {
                    while (end < original.length && projection.displayOffset(end) == offset) end = original.offsetByCodePoints(end, 1)
                }
            }
            val edit = richNoteEdit(original, projection, start, end, inserted)
            if (edit.from != before.min || edit.until != before.max || edit.text != inserted) {
                val shift = after.min - before.min
                val moveCaret = selection.collapsed && selection.end == after.max
                val lo = minOf(edit.from, before.min); val hi = maxOf(edit.until, before.max)
                val replacement = if (lo == edit.from && hi == edit.until) edit.text else buildString {
                    append(original, lo, edit.from); append(edit.text); append(original, edit.until, hi)
                }
                replace(lo + shift, after.max + (hi - before.max), replacement)
                if (moveCaret) selection = TextRange(edit.caret + shift)
            }
        }
    }
}
