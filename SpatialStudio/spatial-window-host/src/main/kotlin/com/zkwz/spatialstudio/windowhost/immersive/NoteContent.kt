package com.zkwz.spatialstudio.windowhost

import android.graphics.Rect
import android.graphics.drawable.NinePatchDrawable
import android.util.DisplayMetrics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlin.math.roundToInt

private val PaperInk = Color(0xFF17283B) // Dark ink on the artist's fixed light-blue stock.

@Composable
internal fun HostedNoteEditor(host: SpatialWindowHost, window: WindowId) {
    val draft = host.noteWindows.draft(window) ?: return
    NoteSurface {
        Text(stringResource(R.string.note_editor_title), color = workspaceComponentColors().labelPrimary)
        val focus = remember(window) { FocusRequester() }
        NoteInput(draft.text, !draft.saving, Modifier.fillMaxWidth().weight(1f).focusRequester(focus), showHint = true)
        val editor = LocalHostEditor.current
        // Stage activation and attachment composition can occur in either order. A real reacquisition
        // of this window's focus is an editing intent; typing and pose changes do not rerun the effect.
        val readyForFocus = editor?.preserveWindowFocus == true && !draft.saving
        LaunchedEffect(window, readyForFocus) {
            if (readyForFocus) focus.requestFocus()
        }
        if (draft.failed) NoteError(R.string.note_save_failed)
        NoteButton(R.string.note_confirm, !draft.saving, primary = true) { host.noteWindows.confirm(window) }
        ModelPresentationFrame(draft.saving, draft.failed)
    }
}

/** Shared Library detail and the independent Full window read and edit the same entry, not snapshots in a Bundle. */
@Composable
fun SavedNoteContent(host: SpatialWindowHost, entryId: String, onClose: () -> Unit) {
    key(entryId) { NoteDetail(host, entryId, null, onClose) }
}

@Composable
internal fun HostedNotePaper(host: SpatialWindowHost, window: WindowId, entryId: String) {
    NoteDetail(host, entryId, window) { host.closeWindow(window) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun NoteDetail(host: SpatialWindowHost, entryId: String, window: WindowId?, onClose: () -> Unit) {
    val entries by host.savedNotes.collectAsStateWithLifecycle()
    val entry = entries.firstOrNull { it.id == entryId }
    var edit by remember(entryId) { mutableStateOf<TextFieldState?>(null) }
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
    if (window != null) DisposableEffect(host, window) {
        val lease = host.bindHostBackHandler(window) { back() }
        onDispose { lease.close() }
    }
    val close by rememberUpdatedState(onClose)
    var mounted by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { mounted = true; onDispose { mounted = false } }
    NoteSurface(paper = true) {
        ModelPresentationFrame(entry, edit, deleting, saving, failed)
        if (entry == null) {
            Text(stringResource(R.string.note_not_found), color = PaperInk)
            if (window == null) NoteButton(R.string.note_back) { close() }
            return@NoteSurface
        }
        val input = edit
        when {
            deleting -> Text(stringResource(R.string.note_delete_prompt), modifier = Modifier.weight(1f), color = PaperInk)
            input != null -> NoteInput(input, !saving, Modifier.fillMaxWidth().weight(1f), PaperInk)
            else -> {
                val scroll = rememberScrollState()
                Box(Modifier.fillMaxWidth().weight(1f).workspaceScrollMotion(scroll).verticalScroll(scroll)) {
                    Text(entry.body, softWrap = true, style = PicoTheme.typography.bodyMedium, color = PaperInk)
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
                        host.noteWindows.change(entryId, if (removing) null else input!!.text.toString()) { ok ->
                            if (mounted) {
                                saving = false; failed = !ok
                                if (ok) {
                                    cancel()
                                    if (removing && window == null) close()
                                }
                            }
                        }
                    }
                }
            } else {
                if (window == null) NoteButton(R.string.note_back) { close() }
                NoteButton(R.string.note_edit, primary = true) { edit = TextFieldState(entry.body, TextRange(entry.body.length)) }
                NoteButton(R.string.note_delete) { deleting = true }
            }
        }
    }
}

@Composable
private fun NoteSurface(paper: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    PicoTheme {
        val surface = if (paper) issuedPaperSurface() else Modifier.workspaceManagementPanelBackground().padding(16.dp)
        Column(Modifier.fillMaxSize().then(surface), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

@Composable
private fun issuedPaperSurface(): Modifier {
    val context = LocalContext.current
    val density = LocalDensity.current
    val dpi = (density.density * DisplayMetrics.DENSITY_DEFAULT).roundToInt()
    val sheet = remember(context, dpi) {
        (context.getDrawable(R.drawable.desk_note_paper)!!.mutate() as NinePatchDrawable).apply { setTargetDensity(dpi) }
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
private fun NoteButton(label: Int, enabled: Boolean = true, primary: Boolean = false, click: () -> Unit) {
    WorkspaceButton(onClick = click, enabled = enabled, size = ButtonDefaults.Small, colors = shellControlSelectedColors(primary),
        contentPadding = PaddingValues(horizontal = 9.dp)) { Text(stringResource(label)) }
}

@Composable
private fun NoteError(message: Int, ink: Color = workspaceComponentColors().labelPrimary) =
    Text(stringResource(message), style = PicoTheme.typography.bodySmall, color = ink)

/** The Shared launcher uses its real platform IME, not a made-up registered WindowId. */
@Composable
private fun NoteInputOwner(content: @Composable () -> Unit) {
    if (LocalHostEditorWindow.current == null && LocalHostEditor.current == null) content()
    else SharedHostEditorContent(content)
}

/** Same real Host InputConnection, PC keyboard, caret and candidate path as other Host text editors. */
@Composable
private fun NoteInput(value: TextFieldState, enabled: Boolean, modifier: Modifier,
    ink: Color = workspaceComponentColors().labelPrimary, showHint: Boolean = false) {
    NoteInputOwner {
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
                val caret = layout?.let { it.getCursorRect(value.selection.end.coerceIn(0, it.layoutInput.text.length)).translate(Offset(0f, -scroll.value.toFloat())) }
                SideEffect { editor.cursor(field, caret) }
            }
            ModelPresentationFrame(value.text, value.selection, scroll.value, focused)
            // Foundational editor exposes the actual caret/scroll geometry needed by the Shell IME.
            BasicTextField(state = value, enabled = enabled, scrollState = scroll,
                modifier = modifier.semantics { contentDescription = label }.onFocusChanged {
                    focused = it.isFocused
                    if (editor != null) editor.input.fieldFocus(editor, it.isFocused)
                }
                    .onInterceptKeyBeforeSoftKeyboard { event -> editor?.let { it.input.physicalKey(it, event.nativeKeyEvent) }; false }
                    .onPreviewKeyEvent { editor?.input?.previewKey(it.nativeKeyEvent) == true }
                    .pointerInput(editor) { awaitPointerEventScope { while (true) {
                        if (awaitPointerEvent(PointerEventPass.Initial).changes.any { it.pressed && !it.previousPressed }) editor?.let { it.input.placeCursor(it) }
                    } } }.onGloballyPositioned { coordinates = it },
                textStyle = PicoTheme.typography.bodyMedium.copy(color = ink), cursorBrush = SolidColor(ink),
                keyboardOptions = KeyboardOptions(showKeyboardOnFocus = editor?.let { !it.systemKeyboard || it.autoShowKeyboard } ?: true),
                onTextLayout = { result -> layout = result() },
                decorator = { inner ->
                    Box {
                        if (showHint && value.text.isEmpty()) Text(label, style = PicoTheme.typography.bodyMedium,
                            color = workspaceComponentColors().labelSecondary)
                        inner()
                    }
                })
        }
    }
}
