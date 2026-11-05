package com.zkwz.spatialstudio.windowhost

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.pico.spatial.ui.design.Icon
import com.pico.spatial.ui.design.IconButtonDefaults
import com.pico.spatial.ui.design.Text

/** Shared dimensions keep the visual title and the native drag collider aligned. */
internal object ModelWindowChrome {
    const val WIDTH_DP=400
    const val HEIGHT_DP=48
    const val WIDTH_M=.46f
    const val HEIGHT_M=WIDTH_M*HEIGHT_DP/WIDTH_DP
    const val TITLE_WIDTH_M=WIDTH_M*224/WIDTH_DP
    const val GAP_M=.055f
}

internal enum class ModelChromePart(val widthDp: Int,val offsetDp: Int) {
    LEFT(88,-156),TITLE(224,0),RIGHT(88,156)
}

/** Title pixels belong to the permanent drag owner; buttons retain separate, disjoint hit planes. */
@Composable
internal fun ModelWindowToolbar(scene: ImmersiveScene,slot: ModelChromeSlot,part: ModelChromePart) {
    val window=slot.bindings.getValue(part).value
    val raster=rememberModelHostRaster(scene,slot.key(part),window?.id)
    SideEffect {window?.let {raster.assignOwner(it.id)}}
    val switchingFlow=remember(scene) {scene.host.workspace.state.map {it.switching}.distinctUntilChanged()}
    val switching by switchingFlow.collectAsStateWithLifecycle(initialValue=scene.host.workspace.state.value.switching)
    val modal by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {window?.let {scene.panels.modal(it.id)}==true}}
    val enabled=window!=null && !modal && !switching
    ModelRasterScope(raster) {
        val shape=when(part) {
            ModelChromePart.LEFT -> RoundedCornerShape(topStart=24.dp,bottomStart=24.dp)
            ModelChromePart.RIGHT -> RoundedCornerShape(topEnd=24.dp,bottomEnd=24.dp)
            ModelChromePart.TITLE -> RoundedCornerShape(0.dp)
        }
        Row(Modifier.fillMaxSize().modelMeasureTrace("ss.ui.chrome.measure").modelOcclusionLayer(window?.chromeOcclusions?.getValue(part)?:slot.idleVisual,raster) {window?.chromeProgress?:0f}
            .workspacePanelBackground(shape).padding(horizontal=if(part==ModelChromePart.TITLE)8.dp else 0.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if(part==ModelChromePart.LEFT)Row(Modifier.fillMaxWidth().padding(start=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                ChromeButton(R.drawable.ic_workspace_back,stringResource(R.string.model_back),enabled) {window?.let {scene.backWindow(it.id)}}
                ChromeButton(R.drawable.ic_workspace_minimize,stringResource(R.string.model_minimize),enabled) {window?.let {scene.minimize(it.id)}}
            }
            if(part==ModelChromePart.TITLE)ModelWindowTitle(scene,window)
            if(part==ModelChromePart.RIGHT)Row(Modifier.fillMaxWidth().padding(end=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.End)) {
                ChromeButton(R.drawable.ic_workspace_pin,stringResource(if(window?.pinned==true)R.string.model_unpin else R.string.model_pin),
                    enabled,window?.pinned==true) {window?.let {scene.togglePinned(it.id)}}
                ChromeButton(R.drawable.ic_workspace_close,stringResource(R.string.model_close),enabled) {window?.let {scene.closeWindow(it.id)}}
            }
        }
    }
}

/** Metadata changes only wake this window's text, not every window and both button groups. */
@Composable
private fun ModelWindowTitle(scene: ImmersiveScene,window: ModelWindow?) {
    val title=if(window==null) stringResource(R.string.model_application_window) else if(window.id==ImmersiveScene.MANAGEMENT_ID)stringResource(R.string.model_management) else {
        val registry=scene.host.registry
        val titles=remember(registry,window) {
            registry.windows.map {it[window.id].toolbarTitle()}.distinctUntilChanged()
        }
        val text by titles.collectAsStateWithLifecycle(initialValue=registry.windows.value[window.id].toolbarTitle())
        text?:stringResource(R.string.model_application_window)
    }
    Text(title,modifier=Modifier.fillMaxWidth().modelMeasureTrace("ss.ui.chrome.title_measure").semantics {contentDescription=title},
        color=FileManagerColors.Ink,fontSize=14.sp,textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
}

private fun WindowRecord?.toolbarTitle(): String?=
    this?.title?.takeIf {it.isNotBlank()}?:this?.applicationName?.takeIf {it.isNotBlank()}

@Composable
private fun ChromeButton(@DrawableRes icon: Int,description: String,enabled: Boolean,selected: Boolean=false,onClick: ()->Unit) {
    WorkspaceIconButton(onClick=onClick,enabled=enabled,modifier=Modifier.size(36.dp).semantics {this.selected=selected},
        size=IconButtonDefaults.Small,shape=RoundedCornerShape(18.dp),
        colors=IconButtonDefaults.iconButtonColors(containerColor=if(selected)FileManagerColors.Selected else Color.Transparent,
            contentColor=FileManagerColors.Ink)) {
        Icon(painterResource(icon),contentDescription=description,modifier=Modifier.size(20.dp))
    }
}
