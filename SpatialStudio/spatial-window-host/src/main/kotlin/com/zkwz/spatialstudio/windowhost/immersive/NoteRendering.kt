package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlin.math.roundToInt

private val bold = SpanStyle(fontWeight = FontWeight.Bold)
private val italic = SpanStyle(fontStyle = FontStyle.Italic)
private val list = ParagraphStyle(textIndent = TextIndent(restLine = 1.em))
private val imageSize = 72.sp
private val imageSpan = SpanStyle(fontSize = imageSize, color = Color.Transparent, shadow = androidx.compose.ui.graphics.Shadow.None)

private inline fun NoteDocument.applyStyles(heading: SpanStyle, span: (SpanStyle, Int, Int) -> Unit,
    paragraph: (ParagraphStyle, Int, Int) -> Unit) {
    for (run in runs) when (run.style) {
        NoteStyle.Heading -> span(heading, run.start, run.end)
        NoteStyle.Bold -> span(bold, run.start, run.end)
        NoteStyle.Italic -> span(italic, run.start, run.end)
        NoteStyle.ListItem -> paragraph(list, run.start, run.end)
    }
}

@Composable
internal fun noteRichOutput(editing: NoteEditingState): OutputTransformation {
    val heading = PicoTheme.typography.titleLarge.toSpanStyle().copy(fontWeight = FontWeight.Bold)
    return remember(editing, heading) { OutputTransformation {
        val projection = editing.projection(toString())
        // Preserve each identity segment so Compose maps selection, taps and IME geometry itself.
        for (i in projection.substitutions.lastIndex downTo 0) {
            val part = projection.substitutions[i]
            replace(part.start, part.end, part.replacement)
        }
        projection.document.applyStyles(heading, { s, a, b -> addStyle(s, a, b) }, { s, a, b -> addStyle(s, a, b) })
        for (image in projection.document.images) addStyle(imageSpan, image.offset, image.offset + 1)
    } }
}

@Composable
private fun loadedBitmap(clipboard: NoteClipboard, id: String, noteId: String?): ImageBitmap? = key(clipboard, id, noteId) {
    val image by produceState<ImageBitmap?>(null) { value = clipboard.readImage(id, noteId)?.asImageBitmap() }
    ModelPresentationFrame(image)
    image
}

@Composable
internal fun NoteImageView(clipboard: NoteClipboard, id: String, noteId: String?, modifier: Modifier = Modifier) {
    val bitmap = loadedBitmap(clipboard, id, noteId)
    Box(modifier, contentAlignment = Alignment.Center) {
        if (bitmap != null) Image(bitmap, stringResource(R.string.note_image), Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        else Text(stringResource(R.string.note_image), style = PicoTheme.typography.labelSmall, color = WidgetGlass.caption)
    }
}

/** The image occupies a glyph in the real editable line. Neighbours, caret, scrolling and hit tests use that same line. */
@Composable
internal fun Modifier.noteImages(images: List<NoteImage>, clipboard: NoteClipboard, noteId: String,
    ink: Color, scroll: ScrollState, field: Boolean, layout: () -> TextLayoutResult?): Modifier {
    if (images.isEmpty()) return this
    val currentLayout by rememberUpdatedState(layout)
    val visible by remember(images, scroll) { derivedStateOf {
        val result = currentLayout()
        if (result == null) emptyList() else {
            val first = result.getLineStart(result.getLineForVerticalPosition(scroll.value.toFloat()))
            val last = result.getLineEnd(result.getLineForVerticalPosition((scroll.value + scroll.viewportSize).toFloat()))
            images.filter { it.offset in first until last }
        }
    } }
    val ids = remember(visible) { visible.map { it.id }.distinct() }
    val bitmaps = ids.associateWith { loadedBitmap(clipboard, it, noteId) }
    val description = stringResource(R.string.note_image_count, images.size)
    return semantics { stateDescription = description }.drawBehind {
        val result = layout() ?: return@drawBehind
        for ((offset, id) in visible) {
            if (offset >= result.layoutInput.text.length || result.layoutInput.text[offset] != NOTE_IMAGE_GLYPH[0]) continue
            val box = result.getBoundingBox(offset).let { if (field) it.translate(Offset(0f, -scroll.value.toFloat())) else it }
            if (box.bottom <= 0f || box.top >= size.height) continue
            val bitmap = bitmaps[id]
            if (bitmap == null) {
                // Keep an explicit attachment mark while a thumbnail is decoding or no longer available.
                drawRect(ink.copy(alpha = .16f), box.topLeft, box.size)
            } else {
                val scale = minOf(box.width / bitmap.width, box.height / bitmap.height)
                val w = (bitmap.width * scale).roundToInt(); val h = (bitmap.height * scale).roundToInt()
                if (w > 0 && h > 0) drawImage(bitmap, dstOffset = IntOffset((box.center.x - w / 2f).roundToInt(),
                    (box.center.y - h / 2f).roundToInt()), dstSize = IntSize(w, h))
            }
        }
    }
}

@Composable
internal fun NoteRichText(document: NoteDocument, ink: Color, clipboard: NoteClipboard, noteId: String?,
    maxLines: Int = Int.MAX_VALUE, scroll: ScrollState? = null) {
    val heading = PicoTheme.typography.titleLarge.toSpanStyle().copy(fontWeight = FontWeight.Bold)
    val styled = remember(document, heading) { buildAnnotatedString {
        append(document.text)
        document.applyStyles(heading, { s, a, b -> addStyle(s, a, b) }, { s, a, b -> addStyle(s, a, b) })
        for (image in document.images) addStyle(imageSpan, image.offset, image.offset + 1)
    } }
    if (document.images.isEmpty() || noteId == null || scroll == null)
        Text(styled, style = PicoTheme.typography.bodyMedium.onWidgetGlass(), color = ink, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    else {
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        // Same styled line, glyph box and bitmap placement as the live editor. Here the parent owns scrolling.
        BasicText(styled, Modifier.noteImages(document.images, clipboard, noteId, ink, scroll, false) { layout },
            style = PicoTheme.typography.bodyMedium.onWidgetGlass().copy(color = ink, lineHeight = TextUnit.Unspecified),
            onTextLayout = { layout = it }, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
    }
}
