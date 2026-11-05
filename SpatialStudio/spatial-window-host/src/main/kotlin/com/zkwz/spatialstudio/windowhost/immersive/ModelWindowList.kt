package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.windowhost.WorkspaceButton as Button

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Text
import kotlinx.coroutines.launch

/** Stage-owned recovery entry: it cannot be closed or minimized along with application models. */
@Composable
internal fun ModelWindowList(scene: ImmersiveScene, onOpenApplications: () -> Unit) {
    val provider=LocalContext.current.applicationContext as SpatialWindowHostProvider
    val environments=provider.immersiveEnvironments
    val comparisons=provider.renderComparisonControls
    var showEnvironments by remember { mutableStateOf(false) }
    val raster=rememberModelHostRaster(scene,ImmersiveScene.DOCK_KEY,ImmersiveScene.DOCK_ID)
    val visual=scene.windows[ImmersiveScene.DOCK_ID]?.occlusion?:return
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val windows = scene.windows.values.filter { it.id != ImmersiveScene.MANAGEMENT_ID && !it.persistent }.toList()
    ModelRasterScope(raster) {
        val colors=workspaceComponentColors()
        Column(Modifier.fillMaxSize().modelOcclusionLayer(visual,raster){1f}.workspacePanelBackground(RoundedCornerShape(16.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(colors=workspaceButtonColors(),onClick={showEnvironments=false},enabled=showEnvironments,
                    modifier=Modifier.weight(1f),size=ButtonDefaults.Small) { Text(stringResource(R.string.model_window_list)) }
                if(environments!=null) Button(colors=workspaceButtonColors(),onClick={showEnvironments=true},enabled=!showEnvironments,
                    modifier=Modifier.weight(1f),size=ButtonDefaults.Small) { Text(stringResource(R.string.model_environments)) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(colors=workspaceButtonColors(),onClick = { scene.restore(ImmersiveScene.MANAGEMENT_ID) }, modifier = Modifier.weight(1f), size = ButtonDefaults.Small) {
                    Text(stringResource(R.string.model_management))
                }
                Button(colors=workspaceButtonColors(),onClick = { scene.restore(ImmersiveScene.MANAGEMENT_ID); onOpenApplications() }, modifier = Modifier.weight(1f), size = ButtonDefaults.Small) {
                    Text(stringResource(R.string.model_applications))
                }
            }
            comparisons?.let {RenderComparisonPanelButtons(it)}
            if(showEnvironments && environments!=null) ModelEnvironmentPicker(environments)
            else {
              Text(stringResource(R.string.model_window_list_hint), color = colors.labelPrimary)
              val scroll = rememberLazyListState()
              LazyColumn(Modifier.weight(1f).fillMaxWidth().workspaceScrollMotion(scroll), state = scroll, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(windows, key = { it.id.raw }) { window ->
                    val record = records[window.id]
                    val title = record?.applicationName?.takeIf { it.isNotBlank() }
                        ?: record?.title?.takeIf { it.isNotBlank() }
                        ?: stringResource(R.string.model_application_window)
                    Button(colors=workspaceButtonColors(),onClick = { scene.restore(window.id) }, modifier = Modifier.fillMaxWidth(), size = ButtonDefaults.Small) {
                        Text(title, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(if(window.resizePhase==ModelResizeMotion.Phase.FAILED)R.string.model_waiting_frame
                            else if (window.minimized) R.string.model_restore else R.string.model_show))
                    }
                }
              }
            }
        }
    }
}

@Composable
private fun RenderComparisonPanelButtons(controls: RenderComparisonControls) {
    val opening by controls.opening.collectAsStateWithLifecycle()
    val scope=rememberCoroutineScope()
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        RenderComparisonKind.entries.forEach {kind ->
            Button(colors=workspaceButtonColors(),enabled=kind !in opening,
                onClick={scope.launch {controls.open(kind)}},modifier=Modifier.weight(1f),size=ButtonDefaults.Small) {
                Text(if(kind in opening)"正在打开…" else if(kind==RenderComparisonKind.HOST)"Host 对照" else "Linux 对照")
            }
        }
    }
}
