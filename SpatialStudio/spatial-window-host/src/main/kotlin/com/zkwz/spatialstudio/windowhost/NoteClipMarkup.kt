package com.zkwz.spatialstudio.windowhost

import android.content.ClipData
import android.graphics.Typeface
import android.text.Html
import android.text.Spanned
import android.text.style.StyleSpan

/** Only the first item's inline text is authoritative. Never coerce an item, open a URI, or retain platform spans. */
internal fun noteClipFromInline(clip: ClipData, time: Long): NoteClip? {
    if (clip.description.noteSensitive() || clip.itemCount == 0) return null
    val item = clip.getItemAt(0)
    val inline = item.text ?: return null
    val text = ClipboardBridge.boundedText(inline) ?: return null
    val markup = (inline as? Spanned)?.emphasisMarkup(text) ?: ClipboardBridge.boundedText(item.htmlText)?.let {
        // No ImageGetter, WebView, URL navigation, or content resolver. Only style spans are used,
        // and only if the parsed characters agree with the text the source exposed for pasting.
        val parsed = Html.fromHtml(it, Html.FROM_HTML_MODE_COMPACT, null, null)
        if (parsed.length >= text.length && text.regionMatches(0, parsed, 0, text.length) &&
            (text.length until parsed.length).all { index -> parsed[index] == '\n' }) parsed.emphasisMarkup(text) else null
    }
    return NoteClip(text, markup ?: NoteSource(text, rich = false).forEditing(), time)
}

private fun Spanned.emphasisMarkup(text: String): String? {
    val spans = getSpans(0, text.length, StyleSpan::class.java)
    if (spans.isEmpty()) return null
    // Accumulate interval boundaries once. Adjacent/overlapping styles cost O(text + spans),
    // including for highly fragmented clips; nested bold/italic renders as bold.
    val bold = IntArray(text.length + 1)
    val italic = IntArray(text.length + 1)
    for (span in spans) {
        val start = getSpanStart(span)
        val end = getSpanEnd(span).coerceAtMost(text.length)
        if (start >= end) continue
        if (span.style and Typeface.BOLD != 0) { bold[start]++; bold[end]-- }
        if (span.style and Typeface.ITALIC != 0) { italic[start]++; italic[end]-- }
    }
    val markup = buildString(text.length) {
        var boldDepth = 0
        var italicDepth = 0
        var marker = ""
        for ((index, char) in text.withIndex()) {
            boldDepth += bold[index]
            italicDepth += italic[index]
            val next = when {
                char == '\n' || char == '\r' -> ""
                boldDepth > 0 -> "**"
                italicDepth > 0 -> "*"
                else -> ""
            }
            if (next != marker) { append(marker); append(next); marker = next }
            if (char.isNoteEscapable()) append('\\')
            append(char)
        }
        append(marker)
    }
    // Added markup is subject to the same per-entry byte budget. Keep the literal fallback if necessary.
    return ClipboardBridge.boundedText(markup)
}
