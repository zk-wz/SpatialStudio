package com.zkwz.spatialstudio.content

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pico.spatial.ui.design.Icon
import com.zkwz.spatialstudio.R
import com.zkwz.spatialstudio.platform.AppGraph
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.DeskPropKind
import com.zkwz.spatialstudio.windowhost.DeskWidgetKind
import com.zkwz.spatialstudio.windowhost.R as HostR
import com.zkwz.spatialstudio.windowhost.ModelPresentationFrame
import com.zkwz.spatialstudio.windowhost.PlacedDeskProp
import com.zkwz.spatialstudio.windowhost.SpatialWindowHost
import com.zkwz.spatialstudio.windowhost.relocateSavedNote
import com.zkwz.spatialstudio.windowhost.workspaceControlFeedback
import com.zkwz.spatialstudio.windowhost.workspaceScrollMotion

internal class DeskShortcut<K>(val kind: K, val title: Int, val icon: Int)

internal val widgetShortcuts = DeskWidgetKind.entries.map { kind ->
    when (kind) {
        DeskWidgetKind.NOTEBOOK -> DeskShortcut(kind, R.string.widgets_notebook, R.drawable.ic_widget_notepad)
        DeskWidgetKind.CALENDAR -> DeskShortcut(kind, HostR.string.desk_widget_calendar, R.drawable.ic_widget_calendar)
        DeskWidgetKind.CLOCK -> DeskShortcut(kind, HostR.string.desk_widget_clock, R.drawable.ic_widget_clock)
        DeskWidgetKind.AUDIO_VISUALIZER -> DeskShortcut(kind, HostR.string.desk_widget_audio, R.drawable.ic_widget_audio)
    }
}

internal val propShortcuts = DeskPropKind.entries.associateWith { kind ->
    when (kind) {
        DeskPropKind.TABLE -> DeskShortcut(kind, kind.titleRes, R.drawable.ic_prop_table)
        DeskPropKind.BLACKBOARD -> DeskShortcut(kind, kind.titleRes, R.drawable.ic_prop_blackboard)
    }
}

@Composable
internal fun ImmersiveWidgetsWindow(graph: AppGraph, windowId: WindowId) {
    ImmersiveManagementWindow(graph, windowId, HostR.string.full_navigation_saved_notes) {
        val host = graph.windowHost
        val notes by host.savedNotes.collectAsStateWithLifecycle()
        val readFailed by host.savedNotesLoadFailed.collectAsStateWithLifecycle()
        ModelPresentationFrame(notes, readFailed)
        ComponentListBody {
            if (readFailed) item { SavedNotesReadError(host) }
            else if (notes.isEmpty()) item { ManagementBody(stringResource(R.string.widgets_empty)) }
            items(notes, key = { it.id }) { note ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ComponentLink(note.body.ifBlank { stringResource(R.string.widgets_untitled) },
                        R.drawable.store_category_office, Modifier.weight(1f)) { host.openSavedNote(note.id) }
                    ManagementButton(onClick = { host.relocateSavedNote(note.id) }) {
                        ManagementControlText(stringResource(R.string.widgets_relocate))
                    }
                }
            }
        }
    }
}

@Composable
internal fun ImmersivePlacedPropsWindow(graph: AppGraph, windowId: WindowId, props: List<PlacedDeskProp>) {
    ImmersiveManagementWindow(graph, windowId, HostR.string.full_navigation_placed_props) {
        var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
        ModelPresentationFrame(props, selectedId)
        ComponentListBody {
            if (props.isEmpty()) item { ManagementBody(stringResource(R.string.desk_props_empty)) }
            itemsIndexed(props, key = { _, prop -> prop.id }) { index, prop ->
                val shortcut = propShortcuts.getValue(prop.kind)
                val label = stringResource(R.string.desk_prop_instance, stringResource(shortcut.title), index + 1)
                val active = prop.id == selectedId
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    ComponentLink(label, shortcut.icon, Modifier.weight(1f).semantics { selected = active }) {
                        selectedId = if (active) null else prop.id
                    }
                    if (active) ManagementButton(onClick = {
                        graph.windowHost.workspace.removeProp(prop.id)
                        selectedId = null
                    }, tone = ManagementButtonTone.DANGER) {
                        ManagementControlText(stringResource(R.string.desk_prop_remove, label))
                    }
                }
            }
        }
    }
}

@Composable
private fun ComponentListBody(content: LazyListScope.() -> Unit) {
    val list = rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize().workspaceScrollMotion(list).managementScrollbar(list).padding(end = 12.dp),
        state = list, verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
}

@Composable
private fun ComponentLink(label: String, icon: Int, modifier: Modifier, open: () -> Unit) {
    Row(modifier.heightIn(min = 48.dp).workspaceControlFeedback().clickable(role = Role.Button, onClick = open)
        .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(painterResource(icon), null, Modifier.size(24.dp))
        ManagementBody(label, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SavedNotesReadError(host: SpatialWindowHost) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        ManagementBody(stringResource(R.string.widgets_load_error))
        ManagementButton(onClick = { host.reloadSavedNotes() }) { ManagementControlText(stringResource(R.string.widgets_retry)) }
    }
}
