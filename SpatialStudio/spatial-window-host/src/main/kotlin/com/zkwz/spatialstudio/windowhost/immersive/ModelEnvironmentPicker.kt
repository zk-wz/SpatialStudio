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
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

@Composable
fun PassthroughRegionStatus(state: PassthroughRegionControlState) {
    if (state.drawing && !state.placing) Text(stringResource(R.string.model_environment_passthrough_draw_hint),
        style = PicoTheme.typography.bodySmall, color = workspaceComponentColors().labelPrimary)
}

/** Shares the persistent recovery panel; no new container or close/minimize controls. */
@Composable
internal fun ColumnScope.ModelEnvironmentPicker(source: WorkspaceEnvironmentSource, transitioning: Boolean = false) {
    val state by source.state.collectAsStateWithLifecycle()
    val chinese = LocalConfiguration.current.locales[0].language == "zh"
    if (state.pendingId != null) {
        Button(colors=workspaceButtonColors(),onClick=source::cancel,enabled=!transitioning,
            modifier=Modifier.fillMaxWidth(),size=ButtonDefaults.Small) {
            Text(stringResource(R.string.model_environment_cancel_loading))
        }
    }
    val scroll = rememberLazyListState()
    LazyColumn(Modifier.weight(1f).fillMaxWidth().workspaceScrollMotion(scroll), state = scroll, verticalArrangement=Arrangement.spacedBy(6.dp)) {
        item(key="builtin:passthrough") {
            Button(colors=workspaceButtonColors(),onClick=source::clearSelection,
                enabled=!transitioning && state.canSelect(null),
                modifier=Modifier.fillMaxWidth(),size=ButtonDefaults.Small) {
                Text(stringResource(R.string.model_environment_passthrough),modifier=Modifier.weight(1f),
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                if(state.passthroughCurrent) {
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.model_environment_current))
                }
            }
        }
        items(state.choices, key={it.id}) { choice ->
            Button(colors=workspaceButtonColors(),onClick={source.select(choice.id)},
                enabled=!transitioning && state.canSelect(choice.id),
                modifier=Modifier.fillMaxWidth(),size=ButtonDefaults.Small) {
                Text(if(chinese) choice.nameZh else choice.nameEn, modifier=Modifier.weight(1f), maxLines=1,overflow=TextOverflow.Ellipsis)
                Spacer(Modifier.width(4.dp))
                Text(if(choice.id==state.activeId) stringResource(R.string.model_environment_current)
                    else stringResource(R.string.model_environment_size, (choice.bytes+1048575)/1048576))
            }
        }
    }
}
