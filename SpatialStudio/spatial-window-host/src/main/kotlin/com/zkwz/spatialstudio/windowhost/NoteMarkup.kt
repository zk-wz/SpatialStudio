package com.zkwz.spatialstudio.windowhost

import java.io.InputStream
import java.io.OutputStream

/** Rendering is entirely local: these are text styles, not HTML, links, or executable content. */
internal enum class NoteStyle { Heading, Bold, Italic, ListItem }
internal data class NoteRun(val start: Int, val end: Int, val style: NoteStyle)
internal data class NoteImage(val offset: Int, val id: String)
internal data class NoteDocument(val text: String, val runs: List<NoteRun> = emptyList(), val images: List<NoteImage> = emptyList())

private const val NOTE_IMAGE_PREFIX = "![](note-image:"
internal fun noteImageMarkup(id: String) = "$NOTE_IMAGE_PREFIX$id)"
// A printable square won't collapse like trailing whitespace at a wrap. In the field its ink is replaced by the bitmap.
internal const val NOTE_IMAGE_GLYPH = "\u25A7"

internal fun Char.isNoteEscapable() = this in "\\*_`#-!"

/** Sorted, disjoint changes from serialized UTF-16 to the editable projection. */
internal data class NoteSubstitution(val start: Int, val end: Int, val replacement: String)
internal data class NoteEmphasis(val open: Int, val close: Int, val width: Int)
internal class NoteProjection(val document: NoteDocument, val substitutions: List<NoteSubstitution>, val emphasis: List<NoteEmphasis>) {
    fun displayOffset(sourceOffset: Int): Int {
        var delta = 0
        for ((start, end, replacement) in substitutions) {
            if (sourceOffset <= start) break
            if (sourceOffset < end) return start + delta
            delta += replacement.length - (end - start)
        }
        return sourceOffset + delta
    }
}

/** The renderer and toolbar share delimiter boundaries, including escaped stars and adjacent bold/italic. */
internal inline fun visitNoteEmphasis(source: CharSequence, start: Int, end: Int, span: (Int, Int, Int) -> Unit) {
    var pos = start
    var width = 0
    var open = 0
    while (pos < end) {
        when {
            source[pos] == '\\' && pos + 1 < end && source[pos + 1].isNoteEscapable() -> pos += 2
            source[pos] != '*' -> pos++
            width != 0 && (width == 1 || (pos + 1 < end && source[pos + 1] == '*')) -> {
                span(open, pos, width)
                pos += width
                width = 0
            }
            width == 0 -> {
                open = pos
                width = if (pos + 1 < end && source[pos + 1] == '*') 2 else 1
                pos += width
            }
            else -> pos++
        }
    }
}

internal fun parseNoteMarkup(source: String) = projectNote(source).document

internal fun projectNote(source: String): NoteProjection {
    val output = StringBuilder(source.length)
    val runs = mutableListOf<NoteRun>()
    val edits = mutableListOf<NoteSubstitution>()
    val spans = mutableListOf<NoteEmphasis>()
    val images = mutableListOf<NoteImage>()
    fun substitute(from: Int, until: Int, text: String = "") {
        edits += NoteSubstitution(from, until, text)
        output.append(text)
    }
    fun payload(start: Int, end: Int) {
        var at = start
        while (at < end) {
            if (source[at] == '\\' && at + 1 < end && source[at + 1].isNoteEscapable()) {
                substitute(at, at + 2, source.substring(at + 1, at + 2)); at += 2
            } else if (source[at] == '!' && source.startsWith(NOTE_IMAGE_PREFIX, at)) {
                val idStart = at + NOTE_IMAGE_PREFIX.length
                val close = idStart + 64
                if (close < end && source[close] == ')' && (idStart until close).all { source[it] in '0'..'9' || source[it] in 'a'..'f' }) {
                    images += NoteImage(output.length, source.substring(idStart, close))
                    substitute(at, close + 1, NOTE_IMAGE_GLYPH); at = close + 1
                } else output.append(source[at++])
            } else output.append(source[at++])
        }
    }
    var line = 0
    while (line < source.length) {
        val newline = source.indexOf('\n', line).let { if (it < 0) source.length else it }
        val start = output.length
        val heading = source.startsWith("# ", line)
        val bullet = source.startsWith("- ", line)
        if (heading) substitute(line, line + 2)
        if (bullet) { substitute(line, line + 1, "•"); output.append(' ') }
        var from = if (heading || bullet) line + 2 else line
        visitNoteEmphasis(source, from, newline) { open, close, width ->
            payload(from, open)
            spans += NoteEmphasis(open, close, width)
            substitute(open, open + width)
            val styledStart = output.length
            payload(open + width, close)
            substitute(close, close + width)
            if (styledStart < output.length) runs += NoteRun(styledStart, output.length, if (width == 2) NoteStyle.Bold else NoteStyle.Italic)
            from = close + width
        }
        // Unmatched markup stays literal; a new empty bold pair is a typing position, not printable stars.
        payload(from, newline)
        if (bullet) runs += NoteRun(start, output.length + if (newline < source.length) 1 else 0, NoteStyle.ListItem)
        if (heading && output.length > start) runs += NoteRun(start, output.length, NoteStyle.Heading)
        if (newline < source.length) output.append('\n')
        line = newline + 1
    }
    return NoteProjection(NoteDocument(output.toString(), runs, images), edits, spans)
}

/** A legacy file can contain arbitrary Markdown punctuation. Escape it when explicitly opened for editing. */
private fun quoteLegacyNote(source: String): String = buildString(source.length) {
    source.forEachIndexed { i, ch ->
        if (ch == '*' || ch == '\\' || (ch == '!' && source.startsWith(NOTE_IMAGE_PREFIX, i)) ||
            ((ch == '#' || ch == '-') && (i == 0 || source[i - 1] == '\n') && source.getOrNull(i + 1) == ' ')) append('\\')
        append(ch)
    }
}

internal class NoteSource(val value: String, val rich: Boolean) {
    val document by lazy { if (rich) parseNoteMarkup(value) else NoteDocument(value) }
    fun forEditing() = if (rich) value else quoteLegacyNote(value)
}

// V1 is identified outside the UTF-8 text alphabet. No body written by the legacy UTF-8 writer can collide.
private const val RICH_NOTE_V1 = 0xff
internal fun readNoteSource(input: InputStream): NoteSource {
    val bytes = input.buffered()
    bytes.mark(1)
    val rich = bytes.read() == RICH_NOTE_V1
    if (!rich) bytes.reset()
    return NoteSource(bytes.reader(Charsets.UTF_8).readText(), rich)
}

internal fun writeNoteSource(output: OutputStream, source: String) {
    output.write(RICH_NOTE_V1)
    val writer = output.bufferedWriter(Charsets.UTF_8)
    writer.write(source)
    writer.flush()
}
