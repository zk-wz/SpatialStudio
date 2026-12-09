package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.ListItem
import com.pico.spatial.ui.design.ListItemDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.SegmentControl
import com.pico.spatial.ui.design.SegmentControlDefaults
import com.pico.spatial.ui.design.SegmentItem
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.runtime.api.WindowId
import java.text.DateFormat
import java.util.Date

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
internal fun HostedNoteClipboard(host: SpatialWindowHost, editorWindow: WindowId) {
    val draft = host.noteWindows.draft(editorWindow) ?: return
    val editing = draft.editing
    WidgetMenuSurface { surface ->
        Column(surface.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val history = host.noteClipboard
            val entries by history.entries.collectAsStateWithLifecycle()
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.note_page_clipboard), Modifier.weight(1f),
                    style = PicoTheme.typography.titleMedium.onWidgetGlass(), color = WidgetGlass.ink)
                NoteButton(R.string.note_history_clear, entries.isNotEmpty()) { history.clear() }
            }
            if (editing.imageFailed) Text(stringResource(R.string.note_image_insert_failed),
                style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption)
            NoteHistory(history, entries, !draft.saving && !editing.attaching, Modifier.fillMaxWidth().weight(1f)) { clip ->
                if (host.noteWindows.draft(editorWindow) !== draft || draft.saving || editing.attaching) return@NoteHistory
                fun returnToEditor() {
                    if (host.noteWindows.draft(editorWindow) === draft) (host.workspace.presenter as? ImmersiveScene)?.activate(editorWindow)
                }
                val image = clip.image
                if (image == null) { editing.insert(clip.markup); returnToEditor() }
                else editing.attach(history, image, draft.id, ::returnToEditor)
            }
            ModelPresentationFrame(entries, draft.id, draft.saving, editing.imageFailed, editing.attaching)
        }
    }
}

@Composable
private fun NoteHistory(history: NoteClipboard, entries: List<NoteClip>, enabled: Boolean, modifier: Modifier, insert: (NoteClip) -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val date = remember(locale) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT, locale) }
    val colors = ListItemDefaults.listItemColors(backgroundColor = Color.Transparent, headlineColor = WidgetGlass.ink,
        supportingColor = WidgetGlass.caption)
    val insertLabel = stringResource(R.string.note_history_insert)
    val list = rememberLazyListState()
    LazyColumn(modifier.workspaceScrollMotion(list), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (entries.isEmpty()) item {
            Text(stringResource(R.string.note_history_empty), style = PicoTheme.typography.bodySmall.onWidgetGlass(), color = WidgetGlass.caption)
        }
        items(entries) { clip ->
            ListItem(modifier = Modifier.fillMaxWidth().workspaceNavigationHover(enabled)
                .clickable(enabled = enabled, role = Role.Button, onClickLabel = insertLabel) { insert(clip) },
                padding = PaddingValues(horizontal = 8.dp, vertical = 4.dp), colors = colors,
                headlineContent = {
                    val image = clip.image
                    if (image != null) NoteImageView(history, image, null, Modifier.fillMaxWidth().height(72.dp))
                    else NoteRichText(remember(clip.markup) { parseNoteMarkup(clip.markup) }, WidgetGlass.ink, history, null, maxLines = 2)
                },
                supportingContent = { Text(remember(clip.copiedAtMillis, date) { date.format(Date(clip.copiedAtMillis)) },
                    style = PicoTheme.typography.labelSmall.onWidgetGlass()) })
        }
    }
}
