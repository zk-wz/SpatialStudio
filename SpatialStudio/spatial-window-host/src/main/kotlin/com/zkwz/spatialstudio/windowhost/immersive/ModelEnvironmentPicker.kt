package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

/** Shares the persistent recovery panel; no new container or close/minimize controls. */
@Composable
internal fun ColumnScope.ModelEnvironmentPicker(source: WorkspaceEnvironmentSource) {
    val state by source.state.collectAsStateWithLifecycle()
    val colors = workspaceComponentColors()
    val chinese = LocalConfiguration.current.locales[0].language == "zh"
    if (!state.ready) Text(stringResource(R.string.model_environment_preparing), color=colors.labelPrimary)
    else if (state.pendingId != null) {
        val stage = when (state.stage) {
            "Downloading" -> R.string.model_environment_downloading
            "Importing" -> R.string.model_environment_importing
            "Loading" -> R.string.model_environment_loading
            else -> R.string.model_environment_verifying
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Text(stringResource(stage, state.bytes / 1048576, state.total / 1048576),
                modifier=Modifier.weight(1f), color=colors.labelPrimary)
            Button(colors=workspaceButtonColors(),onClick=source::cancel,size=ButtonDefaults.Small) {
                Text(stringResource(R.string.model_environment_cancel))
            }
        }
    } else Text(stringResource(if(state.activeId==null) R.string.model_environment_hint else R.string.model_environment_saved_hint), color=colors.labelPrimary)
    state.error?.let { error ->
        Text(stringResource(when(error) {
            "cache" -> R.string.model_environment_cache_error
            "catalog" -> R.string.model_environment_catalog_error
            "save" -> R.string.model_environment_save_error
            "load" -> R.string.model_environment_load_error
            else -> R.string.model_environment_prepare_error
        }), color=colors.labelPrimary)
    }
    val scroll = rememberLazyListState()
              LazyColumn(Modifier.weight(1f).fillMaxWidth().workspaceScrollMotion(scroll), state = scroll, verticalArrangement=Arrangement.spacedBy(6.dp)) {
        items(state.choices, key={it.id}) { choice ->
            Button(colors=workspaceButtonColors(),onClick={source.select(choice.id)},
                enabled=choice.id!=state.activeId && choice.id!=state.pendingId,
                modifier=Modifier.fillMaxWidth(),size=ButtonDefaults.Small) {
                Text(if(chinese) choice.nameZh else choice.nameEn, modifier=Modifier.weight(1f), maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Text(if(choice.id==state.activeId) stringResource(R.string.model_environment_current)
                    else stringResource(R.string.model_environment_size, (choice.bytes+1048575)/1048576))
            }
        }
    }
}
