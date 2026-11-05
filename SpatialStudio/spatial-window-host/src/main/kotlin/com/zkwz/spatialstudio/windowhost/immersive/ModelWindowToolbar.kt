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
internal fun ModelWindowToolbar(scene: ImmersiveScene,window: ModelWindow,part: ModelChromePart) {
    val raster=rememberModelHostRaster(scene,ImmersiveScene.chromeKey(window.id,part),window.id)
    val records by scene.host.registry.windows.collectAsStateWithLifecycle()
    val record=records[window.id]
    val title=if(window.id==ImmersiveScene.MANAGEMENT_ID)stringResource(R.string.model_management)
        else record?.title?.takeIf {it.isNotBlank()}?:record?.applicationName?.takeIf {it.isNotBlank()}?:stringResource(R.string.model_application_window)
    val enabled=!scene.panels.modal(window.id) && !scene.host.workspace.state.value.switching
    ModelRasterScope(raster) {
        val shape=when(part) {
            ModelChromePart.LEFT -> RoundedCornerShape(topStart=24.dp,bottomStart=24.dp)
            ModelChromePart.RIGHT -> RoundedCornerShape(topEnd=24.dp,bottomEnd=24.dp)
            ModelChromePart.TITLE -> RoundedCornerShape(0.dp)
        }
        Row(Modifier.fillMaxSize().modelOcclusionLayer(window.chromeOcclusions.getValue(part),raster) {window.chromeProgress}
            .workspacePanelBackground(shape).padding(horizontal=if(part==ModelChromePart.TITLE)8.dp else 0.dp),
            verticalAlignment=Alignment.CenterVertically) {
            if(part==ModelChromePart.LEFT)Row(Modifier.fillMaxWidth().padding(start=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                ChromeButton(R.drawable.ic_workspace_back,stringResource(R.string.model_back),enabled) {scene.backWindow(window.id)}
                ChromeButton(R.drawable.ic_workspace_minimize,stringResource(R.string.model_minimize),enabled) {scene.minimize(window.id)}
            }
            if(part==ModelChromePart.TITLE)Text(title,modifier=Modifier.fillMaxWidth().semantics {contentDescription=title},
                color=FileManagerColors.Ink,fontSize=14.sp,textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
            if(part==ModelChromePart.RIGHT)Row(Modifier.fillMaxWidth().padding(end=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.End)) {
                ChromeButton(R.drawable.ic_workspace_pin,stringResource(if(window.pinned)R.string.model_unpin else R.string.model_pin),
                    enabled,window.pinned) {scene.togglePinned(window.id)}
                ChromeButton(R.drawable.ic_workspace_close,stringResource(R.string.model_close),enabled) {scene.closeWindow(window.id)}
            }
        }
    }
}

@Composable
private fun ChromeButton(@DrawableRes icon: Int,description: String,enabled: Boolean,selected: Boolean=false,onClick: ()->Unit) {
    WorkspaceIconButton(onClick=onClick,enabled=enabled,modifier=Modifier.size(36.dp).semantics {this.selected=selected},
        size=IconButtonDefaults.Small,shape=RoundedCornerShape(18.dp),
        colors=IconButtonDefaults.iconButtonColors(containerColor=if(selected)FileManagerColors.Selected else Color.Transparent,
            contentColor=FileManagerColors.Ink)) {
        Icon(painterResource(icon),contentDescription=description,modifier=Modifier.size(20.dp))
    }
}
