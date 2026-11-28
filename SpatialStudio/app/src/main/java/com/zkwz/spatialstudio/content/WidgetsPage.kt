package com.zkwz.spatialstudio.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.SavedNoteContent
import com.zkwz.spatialstudio.windowhost.WorkspaceEntry
import com.zkwz.spatialstudio.windowhost.relocateSavedNote
import com.zkwz.spatialstudio.windowhost.workspaceControlFeedback
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion

@Composable
internal fun ImmersiveWidgetsWindow(graph: AppGraph, windowId: WindowId) {
    ImmersiveManagementWindow(graph, windowId, R.string.widgets_saved) { WidgetsPage(graph, fullSpace = true) }
}

/** Both spaces use the same saved records. Full places the pad directly from navigation. */
@Composable
internal fun WidgetsPage(graph: AppGraph, fullSpace: Boolean = false) {
    val host = graph.windowHost
    val notes by host.savedNotes.collectAsStateWithLifecycle()
    val readFailed by host.savedNotesLoadFailed.collectAsStateWithLifecycle()
    var reading by rememberSaveable { mutableStateOf<String?>(null) }
    ModelPresentationFrame(notes, readFailed, reading)
    reading?.let { id ->
        SavedNoteContent(host, id) { reading = null }
        return
    }
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().workspaceScrollMotion(list).managementScrollbar(list).padding(end = 12.dp),
        state = list, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!fullSpace) item {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementSectionHeading(stringResource(R.string.widgets_notebook))
                ManagementBody(stringResource(R.string.widgets_notebook_hint))
                WorkspaceModeButton(graph, WorkspaceEntry.DESK_NOTE, stringResource(R.string.widgets_place))
            }
        }
        if (!fullSpace) item { ManagementSectionHeading(stringResource(R.string.widgets_saved)) }
        if (readFailed) item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ManagementBody(stringResource(R.string.widgets_load_error))
                ManagementButton(onClick = { host.reloadSavedNotes() }) { ManagementControlText(stringResource(R.string.widgets_retry)) }
            }
        } else if (notes.isEmpty()) item { ManagementBody(stringResource(R.string.widgets_empty)) }
        items(notes, key = { it.id }) { note ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.weight(1f).heightIn(min = 48.dp).workspaceControlFeedback().clickable(role = Role.Button) {
                    if (fullSpace) host.openSavedNote(note.id) else reading = note.id
                }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(painterResource(R.drawable.store_category_office), null, Modifier.size(24.dp))
                    ManagementBody(note.body.ifBlank { stringResource(R.string.widgets_untitled) }, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (fullSpace) ManagementButton(onClick = { host.relocateSavedNote(note.id) }) {
                    ManagementControlText(stringResource(R.string.widgets_relocate))
                }
            }
        }
    }
}
