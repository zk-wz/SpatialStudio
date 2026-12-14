package com.zkwz.spatialstudio.windowhost

internal enum class NoteTool { Heading, Bold, List }

/** One host edit/undo step. Offsets refer to the source, not the shorter rendered preview. */
internal data class NoteEdit(val from: Int, val until: Int, val text: String, val anchor: Int, val caret: Int)

private fun CharSequence.prefixSize(at: Int) = if (startsWith("# ", at) || startsWith("- ", at)) 2 else 0

internal fun formatNote(source: CharSequence, anchor: Int, caret: Int, tool: NoteTool): NoteEdit {
    val low = minOf(anchor, caret)
    val high = maxOf(anchor, caret)
    val first = source.lastIndexOf('\n', low - 1) + 1
    // An exclusive selection ending at the next line's start does not format that next line.
    val last = source.indexOf('\n', if (high == low) high else high - 1).let { if (it < 0) source.length else it }
    if (tool == NoteTool.Bold && low == high) return boldAtCaret(source, first, last, low)
    fun result(text: String, left: Int, right: Int) = if (anchor <= caret) NoteEdit(first, last, text, left, right)
        else NoteEdit(first, last, text, right, left)
    if (tool == NoteTool.Bold) return boldSelection(source, first, last, low, high, ::result)

    val prefix = if (tool == NoteTool.Heading) "# " else "- "
    var line = first
    var remove = true
    while (true) {
        if (!source.startsWith(prefix, line)) { remove = false; break }
        val next = source.indexOf('\n', line)
        if (next < 0 || next >= last) break
        line = next + 1
    }
    val newPrefix = if (remove) "" else prefix
    val text = StringBuilder(last - first + newPrefix.length)
    var left = low
    var right = high
    line = first
    while (true) {
        val end = source.indexOf('\n', line).let { if (it < 0) source.length else it }
        val body = line + source.prefixSize(line)
        fun adjust(position: Int) = first + text.length + newPrefix.length + (position - body).coerceAtLeast(0)
        if (low in line..end) left = adjust(low)
        if (high in line..end) right = adjust(high)
        text.append(newPrefix).append(source, body, end)
        if (end == last) break
        text.append('\n'); line = end + 1
    }
    if (high > last) right += text.length - (last - first)
    return result(text.toString(), left, right)
}

private fun boldAtCaret(source: CharSequence, line: Int, end: Int, caret: Int): NoteEdit {
    val body = line + source.prefixSize(line)
    val pos = maxOf(caret, body)
    visitNoteEmphasis(source, body, end) { open, close, width ->
        if (pos in open + width..close) {
            if (width == 2) {
                // Within bold (including a fresh empty pair), unwrap the run without moving the caret in its text.
                return NoteEdit(open, close + 2, source.subSequence(open + 2, close).toString(), pos - 2, pos - 2)
            }
            // Split italics around the new typing position so the two supported inline styles never nest.
            val text = StringBuilder()
            if (pos > open + 1) text.append('*').append(source, open + 1, pos).append('*')
            val cursor = open + text.length + 2
            text.append("****")
            if (pos < close) text.append('*').append(source, pos, close).append('*')
            return NoteEdit(open, close + 1, text.toString(), cursor, cursor)
        }
    }
    return NoteEdit(pos, pos, "****", pos + 2, pos + 2)
}

private data class Piece(val from: Int, val until: Int, val width: Int, val selected: Boolean)

/** Split only touched lines, preserving paragraph prefixes and the styles on both sides of the selection. */
private fun boldSelection(source: CharSequence, first: Int, last: Int, low: Int, high: Int,
    result: (String, Int, Int) -> NoteEdit): NoteEdit {
    // Treat an escaped literal as one character even if the source selection splits its two code units.
    fun splitsEscape(offset: Int): Boolean {
        if (offset == source.length || !source[offset].isNoteEscapable()) return false
        var slash = offset
        while (slash > first && source[slash - 1] == '\\') slash--
        return (offset - slash) % 2 == 1
    }
    val selectionStart = if (splitsEscape(low)) low - 1 else low
    val selectionEnd = if (splitsEscape(high)) high + 1 else high
    val pieces = mutableListOf<Piece>()
    fun add(from: Int, until: Int, width: Int, selected: Boolean = false) {
        if (until > from) pieces += Piece(from, until, width, selected)
    }
    fun inline(from: Int, until: Int, width: Int) {
        val a = selectionStart.coerceIn(from, until); val b = selectionEnd.coerceIn(from, until)
        add(from, a, width); add(a, b, width, true); add(b, until, width)
    }
    var line = first
    while (true) {
        val end = source.indexOf('\n', line).let { if (it < 0) source.length else it }
        var from = line + source.prefixSize(line)
        add(line, from, 0)
        visitNoteEmphasis(source, from, end) { open, close, width ->
            inline(from, open, 0); inline(open + width, close, width); from = close + width
        }
        inline(from, end, 0)
        if (end == last) break
        add(end, end + 1, 0); line = end + 1
    }
    if (pieces.none { it.selected }) return result(source.subSequence(first, last).toString(), low, high)
    val target = if (pieces.any { it.selected && it.width != 2 }) 2 else 0
    val text = StringBuilder(last - first)
    var width = 0
    var left: Int? = null
    var right: Int? = null
    var lastPayload = first
    fun marker(n: Int) { repeat(n) { text.append('*') } }
    for (p in pieces) {
        val next = if (p.selected) target else p.width
        if (next != width) { marker(width); marker(next); width = next }
        val start = first + text.length
        // Endpoints in removed delimiters snap inward, so clicking Bold again targets the same text.
        if (left == null && selectionStart < p.until) left = start + (selectionStart - p.from).coerceAtLeast(0)
        var pos = p.from
        while (pos < p.until) {
            val ch = source[pos++]
            if (ch == '\\' && pos < p.until && source[pos].isNoteEscapable()) text.append(ch).append(source[pos++])
            else {
                // A literal star or backslash must not consume or be consumed by a newly adjacent marker.
                if (ch == '*' || ch == '\\') text.append('\\')
                text.append(ch)
            }
        }
        if (right == null && selectionEnd <= p.until) right = when {
            selectionEnd == p.until -> first + text.length
            selectionEnd < p.from -> lastPayload
            else -> start + selectionEnd - p.from
        }
        lastPayload = first + text.length
    }
    marker(width)
    return result(text.toString(), left ?: lastPayload, right ?: if (high > last) high + text.length - (last - first) else lastPayload)
}
