package com.zkwz.spatialstudio.windowhost

import android.graphics.Rect
import android.graphics.LightingColorFilter
import android.graphics.drawable.NinePatchDrawable
import android.util.DisplayMetrics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.TextUnit
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.roundToInt

private val PaperInk = Color(0xFF17283B) // design-style: fixed-figma-color — ink paired with the artist's desk_note_paper image, not the window theme.

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun HostedNotebookMenu(host: SpatialWindowHost, editorWindow: WindowId) {
    val draft = host.noteWindows.draft(editorWindow) ?: return
    DeskWidgetMenuFrame({
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.note_content_editing), Modifier.align(Alignment.CenterVertically),
                style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
            NoteModes(draft.editing, Modifier.align(Alignment.CenterVertically))
        }
    }) {
        Column(Modifier.fillMaxSize().padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val editor = LocalHostEditor.current
            val enabled = !draft.saving && !draft.editing.attaching
            if (draft.failed) NoteError(R.string.note_save_failed)
            NoteComposer(host, draft.id, draft.editing, enabled, acquireFocus = editor?.preserveWindowFocus == true) {
                NoteButton(R.string.note_confirm, enabled, primary = true) { host.noteWindows.confirm(editorWindow) }
            }
            ModelPresentationFrame(draft.id, draft.saving, draft.editing.attaching, draft.failed)
        }
    }
}

@Composable
internal fun HostedNotePaper(host: SpatialWindowHost, window: WindowId, entryId: String) {
    key(entryId) { NoteDetail(host, entryId, window) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteDetail(host: SpatialWindowHost, entryId: String, window: WindowId) {
    val entries by host.savedNotes.collectAsStateWithLifecycle()
    val entry = entries.firstOrNull { it.id == entryId }
    var edit by remember(entryId) { mutableStateOf<NoteEditingState?>(null) }
    var deleting by remember(entryId) { mutableStateOf(false) }
    var saving by remember(entryId) { mutableStateOf(false) }
    var failed by remember(entryId) { mutableStateOf(false) }
    fun cancel() { edit = null; deleting = false; failed = false }
    val back by rememberUpdatedState<() -> Boolean> {
        when {
            saving -> true
            edit != null || deleting -> { cancel(); true }
            else -> false
        }
    }
    DisposableEffect(host, window) {
        val lease = host.bindHostBackHandler(window) { back() }
        onDispose { lease.close() }
    }
    var mounted by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { mounted = true; onDispose { mounted = false } }
    NotePaperSurface {
        ModelPresentationFrame(entry, edit, deleting, saving, failed)
        if (entry == null) {
            Text(stringResource(R.string.note_not_found), color = PaperInk)
            return@NotePaperSurface
        }
        val input = edit
        when {
            deleting -> Text(stringResource(R.string.note_delete_prompt), modifier = Modifier.weight(1f), color = PaperInk)
            input != null -> {
                NoteModes(input, ink = PaperInk)
                NoteComposer(host, entryId, input, !saving, PaperInk)
            }
            else -> {
                val scroll = rememberScrollState()
                Box(Modifier.fillMaxWidth().weight(1f).workspaceScrollMotion(scroll).verticalScroll(scroll)) {
                    NoteRichText(entry.source.document, PaperInk, host.noteClipboard, entryId, scroll = scroll)
                }
            }
        }
        if (failed) NoteError(if (deleting) R.string.note_delete_failed else R.string.note_save_failed, PaperInk)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (deleting || input != null) {
                NoteButton(R.string.note_cancel, !saving) { cancel() }
                NoteButton(if (deleting) R.string.note_delete else R.string.note_save, !saving, primary = true) {
                    if (!saving) {
                        saving = true; failed = false
                        val removing = deleting
                        host.noteWindows.change(entryId, if (removing) null else input!!.text.text.toString()) { ok ->
                            if (mounted) {
                                saving = false; failed = !ok
                                if (ok) cancel()
                            }
                        }
                    }
                }
            } else {
                NoteButton(R.string.note_edit, primary = true) {
                    val source = entry.source.forEditing()
                    edit = NoteEditingState(TextFieldState(source, TextRange(source.length)))
                }
                NoteButton(R.string.note_delete) { deleting = true }
            }
        }
    }
}

@Composable
private fun NotePaperSurface(content: @Composable ColumnScope.() -> Unit) {
    PicoTheme {
        Column(Modifier.fillMaxSize().then(issuedPaperSurface()), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun issuedPaperSurface(): Modifier {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dpi = (density.density * DisplayMetrics.DENSITY_DEFAULT).roundToInt()
    val sheet = remember(context, dpi) {
        (context.getDrawable(R.drawable.desk_note_paper)!!.mutate() as NinePatchDrawable).apply {
            setTargetDensity(dpi)
            colorFilter = LightingColorFilter(0xFFD6D6D6.toInt(), 0)
        }
    }
    // The compiled bottom/right guides are absolute insets in this drawable's target pixels.
    val safe = remember(sheet) { Rect().also { sheet.getPadding(it) } }
    return Modifier.drawWithCache {
        sheet.setBounds(0, 0, size.width.roundToInt(), size.height.roundToInt())
        onDrawBehind {
            drawIntoCanvas {
                val canvas = it.nativeCanvas
                // Android draws nine-patch fixed bands at the canvas DPI when nonzero, even if
                // getPadding() uses a different target. A Full raster can override Compose density.
                val previous = canvas.density
                if (previous == 0 || previous == dpi) sheet.draw(canvas)
                else try {
                    canvas.density = dpi
                    sheet.draw(canvas)
                } finally { canvas.density = previous }
            }
        }
    }.then(with(density) {
        Modifier.absolutePadding(safe.left.toDp(), safe.top.toDp(), safe.right.toDp(), safe.bottom.toDp())
    }).clipToBounds()
}

@Composable
internal fun NoteButton(label: Int, enabled: Boolean = true, primary: Boolean = false, click: () -> Unit) {
    WorkspaceButton(onClick = click, enabled = enabled, size = ButtonDefaults.Small,
        colors = if (LocalWidgetGlass.current) widgetGlassButtonColors(primary) else shellControlSelectedColors(primary),
        contentPadding = PaddingValues(horizontal = 9.dp)) { Text(stringResource(label)) }
}

@Composable
private fun NoteError(message: Int, ink: Color = WidgetGlass.ink) =
    Text(stringResource(message), style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = ink)


/** Same real Host InputConnection, PC keyboard, caret and candidate path as other Host text editors. */
@Composable
internal fun NoteInput(editing: NoteEditingState, clipboard: NoteClipboard, noteId: String, enabled: Boolean, modifier: Modifier, ink: Color) {
    val value = editing.text
    val rich = editing.mode == NoteMode.Rich
    val projection = if (rich) editing.projection(value.text.toString()) else null
    val output = if (rich) noteRichOutput(editing) else null
    HostPcComposeInput {
        val editor = LocalHostEditor.current
        val label = stringResource(R.string.note_body)
        val scroll = rememberScrollState()
        var focused by remember { mutableStateOf(false) }
        DisposableEffect(editor) {
            if (editor != null && focused) editor.input.fieldFocus(editor, true)
            onDispose { if (editor != null) editor.input.fieldFocus(editor, false) }
        }
        var coordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        if (focused && editor != null) {
            val field = coordinates
            val displayCaret = projection?.displayOffset(value.selection.end) ?: value.selection.end
            val caret = layout?.let { it.getCursorRect(displayCaret.coerceIn(0, it.layoutInput.text.length)).translate(Offset(0f, -scroll.value.toFloat())) }
            SideEffect { editor.cursor(field, caret) }
        }
        // Remember the last editing selection; Compose may collapse it when a page control takes focus.
        if (focused && enabled) {
            val selection = value.selection
            SideEffect { editing.bookmark = selection }
        }
        ModelPresentationFrame(value.text, value.selection, scroll.value, focused)
        // Foundational editor exposes the actual caret/scroll geometry needed by the Shell IME.
        BasicTextField(state = value, enabled = enabled, scrollState = scroll,
            inputTransformation = if (rich) editing.richInput else null, outputTransformation = output,
            modifier = modifier.clipToBounds().noteImages(projection?.document?.images.orEmpty(), clipboard, noteId, ink, scroll,
                field = true) { layout }.semantics { contentDescription = label }.onFocusChanged {
                focused = it.isFocused
                if (editor != null) editor.input.fieldFocus(editor, it.isFocused)
            }
                .onInterceptKeyBeforeSoftKeyboard { event -> editor?.let { it.input.physicalKey(it, event.nativeKeyEvent) }; false }
                .onPreviewKeyEvent { editor?.input?.previewKey(it.nativeKeyEvent) == true }
                .pointerInput(editor) { awaitPointerEventScope { while (true) {
                    if (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed && !it.previousPressed }) editor?.let { it.input.placeCursor(it) }
                } } }.onGloballyPositioned { coordinates = it },
            textStyle = PicoTheme.typography.bodyMedium.onWidgetGlass().copy(color = ink, lineHeight = if (projection?.document?.images.isNullOrEmpty())
                PicoTheme.typography.bodyMedium.lineHeight else TextUnit.Unspecified), cursorBrush = SolidColor(ink),
            keyboardOptions = KeyboardOptions(showKeyboardOnFocus = editor?.let { !it.systemKeyboard || it.autoShowKeyboard } ?: true),
            onTextLayout = { result -> layout = result() },
            decorator = { inner ->
                Box {
                    if (value.text.isEmpty()) Text(label, style = PicoTheme.typography.bodyMedium.onWidgetGlass(),
                        color = if (LocalWidgetGlass.current) WidgetGlass.caption else workspaceComponentColors().labelSecondary)
                    inner()
                }
            })
    }
}
