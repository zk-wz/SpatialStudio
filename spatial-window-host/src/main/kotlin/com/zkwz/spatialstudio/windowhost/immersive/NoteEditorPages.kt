package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.clickable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Text

@Composable
internal fun NoteModes(editing: NoteEditingState, modifier: Modifier = Modifier, ink: Color = WidgetGlass.ink) {
    val palette = workspaceComponentColors()
    val scroll = rememberScrollState()
    // SDK 6.2.8 paints the selected background as a rectangle inside a clipped layer.
    // Draw the capsule itself so the model raster need not reproduce that layer clip for its fill.
    val glass = LocalWidgetGlass.current
    val selectedFill = if (glass) WidgetGlass.accent else palette.fillPrimary
    val colors = SegmentControlDefaults.colors(Color.Transparent, ink, Color.Transparent,
        if (glass) palette.labelPrimary else palette.labelPrimaryLight)
    ModelButtonIndication(enabled = true) {
        SegmentControl(modifier.workspaceScrollMotion(scroll, horizontal = true).horizontalScroll(scroll).width(IntrinsicSize.Max),
            backgroundColor = if (glass) Color.Transparent else palette.fillSecondary, itemSpace = 2.dp, contentPadding = 3.dp) {
            NoteMode.entries.forEach { mode ->
                val selected = editing.mode == mode
                SegmentItem(selected = selected, onClick = { editing.show(mode) },
                    modifier = if (selected) Modifier.background(selectedFill, CircleShape) else Modifier,
                    colors = colors, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    title = { Text(stringResource(mode.title), maxLines = 1) })
            }
        }
    }
}

@Composable
internal fun ColumnScope.NoteComposer(host: SpatialWindowHost, noteId: String, editing: NoteEditingState, enabled: Boolean,
    ink: Color = WidgetGlass.ink, acquireFocus: Boolean = false, footer: @Composable () -> Unit = {}) {
    if (editing.mode == NoteMode.Preview) {
        val source = editing.text.text.toString()
        val scroll = rememberScrollState()
        Box(Modifier.fillMaxWidth().weight(1f).workspaceScrollMotion(scroll).verticalScroll(scroll)) {
            if (source.isEmpty()) Text(stringResource(R.string.note_preview_empty), color = ink, style = PicoTheme.typography.bodySmall)
            else NoteRichText(editing.projection(source).document, ink, host.noteClipboard, noteId, scroll = scroll)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { footer() }
    } else {
        val focus = remember { FocusRequester() }
        NoteInput(editing, host.noteClipboard, noteId, enabled, Modifier.fillMaxWidth().weight(1f).focusRequester(focus), ink)
        LaunchedEffect(editing, editing.focusRequest, enabled, acquireFocus) {
            if (enabled && (acquireFocus || editing.focusRequest != 0)) focus.requestFocus()
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                NoteTool.entries.forEach { tool ->
                    NoteButton(when (tool) {
                        NoteTool.Heading -> R.string.note_format_heading
                        NoteTool.Bold -> R.string.note_format_bold
                        NoteTool.List -> R.string.note_format_list
                    }, enabled) { editing.format(tool) }
                }
            }
            footer()
        }
    }
    ModelPresentationFrame(editing.mode)
}


@Composable
internal fun HostedNoteLibrary(host: SpatialWindowHost) {
    val notes by host.savedNotes.collectAsStateWithLifecycle()
    val readFailed by host.savedNotesLoadFailed.collectAsStateWithLifecycle()
    DeskWidgetMenuFrame({
        Text(stringResource(R.string.note_library_title), Modifier.weight(1f),
            style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
    }) {
        val list = rememberLazyListState()
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp).workspaceScrollMotion(list),
            state = list, contentPadding = PaddingValues(vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (readFailed) item {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(stringResource(R.string.note_library_load_error), color = WidgetGlass.caption,
                        style = PicoTheme.typography.bodySmall.onWidgetGlass())
                    NoteButton(R.string.note_library_retry) { host.reloadSavedNotes() }
                }
            } else if (notes.isEmpty()) item {
                Text(stringResource(R.string.note_library_empty), color = WidgetGlass.caption,
                    style = PicoTheme.typography.bodySmall.onWidgetGlass())
            }
            items(notes, key = { it.id }) { note ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f).heightIn(min = 48.dp).workspaceNavigationHover(true)
                        .clickable(role = Role.Button) { host.openSavedNote(note.id) }.padding(horizontal = 8.dp),
                        contentAlignment = Alignment.CenterStart) {
                        Text(note.body.ifBlank { stringResource(R.string.note_library_untitled) },
                            color = WidgetGlass.ink, style = PicoTheme.typography.bodyMedium.onWidgetGlass(),
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    NoteButton(R.string.note_library_relocate) { host.relocateSavedNote(note.id) }
                }
            }
        }
        ModelPresentationFrame(notes, readFailed)
    }
}
