package com.zkwz.spatialstudio.windowhost

/** An editing operation in source coordinates. Only the affected source interval is rewritten. */
internal fun richNoteEdit(source: String, projected: NoteProjection, from: Int, until: Int, input: String,
    literal: Boolean = true): NoteEdit {
    var start = from
    var end = until
    // Compose/IME may delete one UTF-16 code unit of a projected atom (e.g. Backspace after a picture).
    // Escapes, pictures and delimiter pairs cannot be left half-consumed by a rich edit.
    if (start < end) for (part in projected.substitutions) {
        if (part.start >= end) break
        if (part.end > start) {
            start = minOf(start, part.start)
            end = maxOf(end, part.end)
        }
    }
    if (start == end) {
        // A source-mode cursor may sit inside syntax which is not editable as individual characters here.
        for (part in projected.substitutions) {
            if (part.start > start) break
            val headingStart = part.start == start && part.replacement.isEmpty() && source.startsWith("# ", start)
            if (headingStart || (part.start < start && start < part.end)) {
                val closing = projected.emphasis.any { it.close == part.start }
                start = if (closing) part.start else part.end
                end = start
                break
            }
        }
    }
    fun inside(pos: Int) = projected.emphasis.firstOrNull { pos in (it.open + it.width)..it.close }
    val left = inside(start)
    val right = if (start == end) left else inside(end)
    fun marker(span: NoteEmphasis?) = when (span?.width) { 2 -> "**"; 1 -> "*"; else -> "" }
    val leftMarker = marker(left)
    val rightMarker = marker(right)
    val continueList = literal && '\n' in input && source.startsWith("- ", source.lastIndexOf('\n', start - 1) + 1)
    val text = if (left == right && (
            (!literal && left == null) || (literal && input.none { it in "*\\!#-\n" })
        )) input else buildString {
        if (!literal) {
            if (input.isNotEmpty()) { append(leftMarker); append(input); append(rightMarker) }
            else if (left != right) { append(leftMarker); append(rightMarker) }
        } else {
            input.forEachIndexed { i, ch ->
                when (ch) {
                    '\n' -> { append(leftMarker); append('\n'); if (continueList) append("- "); append(leftMarker) }
                    '*', '\\', '!' -> { append('\\'); append(ch) }
                    '#', '-' -> {
                        if ((i == 0 && (start == 0 || source[start - 1] == '\n')) || (i > 0 && input[i - 1] == '\n')) append('\\')
                        append(ch)
                    }
                    else -> append(ch)
                }
            }
            if (left != right) { append(leftMarker); append(rightMarker) }
        }
    }
    val caret = start + text.length - when {
        !literal && input.isNotEmpty() -> rightMarker.length
        literal && left != right -> leftMarker.length + rightMarker.length
        else -> 0
    }
    return NoteEdit(start, end, text, caret, caret)
}
