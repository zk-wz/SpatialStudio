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
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged

/** Stage-owned recovery entry: it cannot be closed or minimized along with application models. */
@Composable
internal fun ModelWindowList(scene: ImmersiveScene, onOpenApplications: () -> Unit) {
    val provider=LocalContext.current.applicationContext as SpatialWindowHostProvider
    val environments=provider.immersiveEnvironments
    val workspace by scene.host.workspace.state.collectAsStateWithLifecycle()
    val comparisons=provider.renderComparisonControls
    var page by remember { mutableStateOf(WorkspaceDockPage.WINDOWS) }
    val raster=rememberModelHostRaster(scene,ImmersiveScene.DOCK_KEY,ImmersiveScene.DOCK_ID)
    val visual=scene.windows[ImmersiveScene.DOCK_ID]?.occlusion?:return
    val windows by remember(scene) {derivedStateOf(structuralEqualityPolicy()) {scene.windows.values.filter {
        it.id!=ImmersiveScene.MANAGEMENT_ID && !it.persistent && !scene.modelApplications.contains(it.id)
    }}}
    ModelRasterScope(raster) {
        val colors=workspaceComponentColors()
        Column(Modifier.fillMaxSize().modelMeasureTrace("ss.ui.dock.measure").modelOcclusionLayer(visual,raster){1f}.workspacePanelBackground(RoundedCornerShape(16.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(colors=workspaceButtonColors(),onClick={page=WorkspaceDockPage.WINDOWS},enabled=page!=WorkspaceDockPage.WINDOWS,
                    modifier=Modifier.weight(1f),size=ButtonDefaults.Small) { Text(stringResource(R.string.model_window_list)) }
                if(environments!=null) Button(colors=workspaceButtonColors(),onClick={page=WorkspaceDockPage.ENVIRONMENTS},enabled=page!=WorkspaceDockPage.ENVIRONMENTS,
                    modifier=Modifier.weight(1f),size=ButtonDefaults.Small) { Text(stringResource(R.string.model_environments)) }
                if(BuildConfig.DEBUG)Button(colors=workspaceButtonColors(),onClick={page=WorkspaceDockPage.MODELS},
                    enabled=page!=WorkspaceDockPage.MODELS,modifier=Modifier.weight(1f),size=ButtonDefaults.Small) { Text("模型测试") }
            }
            if(page!=WorkspaceDockPage.MODELS)Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(colors=workspaceButtonColors(),onClick = { scene.restore(ImmersiveScene.MANAGEMENT_ID) }, modifier = Modifier.weight(1f), size = ButtonDefaults.Small) {
                    Text(stringResource(R.string.model_management))
                }
                Button(colors=workspaceButtonColors(),onClick = { scene.restore(ImmersiveScene.MANAGEMENT_ID); onOpenApplications() }, modifier = Modifier.weight(1f), size = ButtonDefaults.Small) {
                    Text(stringResource(R.string.model_applications))
                }
            }
            if(page==WorkspaceDockPage.WINDOWS)comparisons?.let {RenderComparisonPanelButtons(it)}
            if(page==WorkspaceDockPage.MODELS && BuildConfig.DEBUG)ModelApplicationTestPanel(scene)
            else if(page==WorkspaceDockPage.ENVIRONMENTS && environments!=null) ModelEnvironmentPicker(environments,transitioning=workspace.switching)
            else {
              Text(stringResource(R.string.model_window_list_hint), color = colors.labelPrimary)
              val scroll = rememberLazyListState()
              LazyColumn(Modifier.weight(1f).fillMaxWidth().workspaceScrollMotion(scroll), state = scroll, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(windows, key = { it.id.raw }) { window ->
                    ModelWindowListRow(scene,window)
                }
              }
            }
        }
    }
}

/** Registry and status changes belong to one row, not the recovery panel's root. */
@Composable
private fun ModelWindowListRow(scene: ImmersiveScene,window: ModelWindow) {
    val registry=scene.host.registry
    val titles=remember(registry,window) {registry.windows.map {it[window.id].listTitle()}.distinctUntilChanged()}
    val title by titles.collectAsStateWithLifecycle(initialValue=registry.windows.value[window.id].listTitle())
    val status by remember(window) {derivedStateOf(structuralEqualityPolicy()) {
        if(window.resizePhase==ModelResizeMotion.Phase.FAILED)R.string.model_waiting_frame
        else if(window.minimized)R.string.model_restore else R.string.model_show
    }}
    Button(colors=workspaceButtonColors(),onClick={scene.restore(window.id)},
        modifier=Modifier.fillMaxWidth().modelMeasureTrace("ss.ui.dock.row_measure"),size=ButtonDefaults.Small) {
        Text(title?:stringResource(R.string.model_application_window),
            modifier=Modifier.weight(1f).modelMeasureTrace("ss.ui.dock.title_measure"),maxLines=1,overflow=TextOverflow.Ellipsis)
        Spacer(Modifier.width(6.dp))
        Text(stringResource(status),modifier=Modifier.modelMeasureTrace("ss.ui.dock.status_measure"))
    }
}
private enum class WorkspaceDockPage { WINDOWS, ENVIRONMENTS, MODELS }
private fun WindowRecord?.listTitle(): String?=
    this?.applicationName?.takeIf {it.isNotBlank()}?:this?.title?.takeIf {it.isNotBlank()}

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
