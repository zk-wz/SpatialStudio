package com.zkwz.spatialstudio.windowhost

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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

/**
 * Shared dimensions keep the visual title and the native drag collider aligned.
 * Both window roles share two actions on each side of the 224dp title.
 * Part offsets are the actual part-center positions in the 400dp rectangle.
 */
internal object ModelWindowChrome {
    const val WIDTH_DP=400
    const val HEIGHT_DP=48
    const val TITLE_WIDTH_DP=224
    const val ACTION_SIZE_DP=36
    const val ACTION_PADDING_DP=8
    const val WIDTH_M=.46f
    const val HEIGHT_M=WIDTH_M*HEIGHT_DP/WIDTH_DP
    const val TITLE_WIDTH_M=WIDTH_M*TITLE_WIDTH_DP/WIDTH_DP
    const val GAP_M=ShellFrameLayout.FRAME_OUTSET // Keep the original shared title/handle anchor.
    const val PLANE_Z_M=.008f
    const val TITLE_ORDER=4L
    const val ACTION_ORDER=5L
    const val HANDLE_ALPHA=.62f
    val HANDLE_COLOR=android.graphics.Color.rgb(216,224,236)
}

internal enum class ModelChromePart(val widthDp: Int,val offsetDp: Int) {
    LEFT(88,-156),TITLE(ModelWindowChrome.TITLE_WIDTH_DP,0),RIGHT(88,156)
}

/** Title pixels belong to the permanent drag owner; buttons retain separate, disjoint hit planes. */
@Composable
internal fun ModelWindowToolbar(scene: ImmersiveScene,window: ModelWindow,part: ModelChromePart) {
    val raster=rememberModelHostRaster(scene,scene.chromeKey(window.id,part),window.id)
    val switchingFlow=remember(scene) {scene.host.workspace.state.map {it.switching}.distinctUntilChanged()}
    val switching by switchingFlow.collectAsStateWithLifecycle(initialValue=scene.host.workspace.state.value.switching)
    val modal by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.panels.modal(window.id)}}
    val enabled=!modal && !switching
    val desktop by scene.shell.desktop.state.collectAsStateWithLifecycle()
    val managed=window.id in desktop.membership
    ModelRasterScope(raster) {
        val titlePadding=if(part==ModelChromePart.TITLE) 8.dp else 0.dp
        // Read reveal progress in the draw phase to avoid recomposition on every frame.
        val modifier=Modifier.fillMaxSize().graphicsLayer {alpha=window.chromeProgress}
            .modelMeasureTrace("ss.ui.chrome.measure").modelOcclusionLayer(window.chromeOcclusions.getValue(part),raster,edge={window.edgeFadeFor(part)}) {window.chromeProgress}
        ModelChromePlate(modifier,roundedStart=part==ModelChromePart.LEFT,roundedEnd=part==ModelChromePart.RIGHT,
            contentPadding=PaddingValues(horizontal=titlePadding)) {
            if(part==ModelChromePart.LEFT)Row(Modifier.fillMaxWidth().padding(start=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                ChromeButton(R.drawable.ic_workspace_back,stringResource(R.string.model_back),enabled) {scene.backWindow(window.id)}
                ChromeButton(R.drawable.ic_workspace_minimize,stringResource(R.string.model_minimize),enabled) {scene.minimize(window.id)}
            }
            if(part==ModelChromePart.TITLE)ModelWindowTitle(scene,window)
            if(part==ModelChromePart.RIGHT)Row(Modifier.fillMaxWidth().padding(end=ModelWindowChrome.ACTION_PADDING_DP.dp),horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.End)) {
                if (scene.windowSnap.owner(window.id) != null) {
                    ChromeButton(R.drawable.ic_translation_detach, stringResource(R.string.window_snap_detach), enabled) {
                        scene.windowSnap.detach(window.id)
                    }
                } else if(managed) ChromeButton(R.drawable.ic_translation_detach,stringResource(R.string.desktop_remove_free),enabled) {
                    val outcome=scene.shell.request(ShellDesktopCommand.Remove(listOf(window.id)))
                    if(outcome is ShellCommandResult.Preview)scene.shell.applyPreview()
                } else ChromeButton(R.drawable.ic_workspace_pin,
                    stringResource(if(window.pinned)R.string.model_unpin else R.string.model_pin),
                    enabled,window.pinned) {scene.togglePinned(window.id)}
                ModelChromeClose(enabled) {scene.closeWindow(window.id)}
            }
        }
    }
}

@Composable
private fun ModelChromePlate(modifier: Modifier,roundedStart: Boolean,roundedEnd: Boolean,
    contentPadding: PaddingValues,content: @Composable RowScope.()->Unit) {
    val start=if(roundedStart)24.dp else 0.dp
    val end=if(roundedEnd)24.dp else 0.dp
    val shape=RoundedCornerShape(topStart=start,bottomStart=start,topEnd=end,bottomEnd=end)
    Row(modifier.workspacePanelBackground(shape).padding(contentPadding),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

@Composable
internal fun PassthroughWindowToolbar(scene: ImmersiveScene,key: PassthroughChromeKey) {
    val aperture=key.aperture
    val title=key.part==PassthroughChromePart.TITLE
    val raster=rememberModelHostRaster(scene,key,null,inputEnabled=!title)
    val visual=remember {ModelOcclusionVisual()}
    ModelRasterScope(raster) {
        ModelChromePlate(Modifier.fillMaxSize().modelOcclusionLayer(visual,raster) {aperture.chromeProgress},
            roundedStart=title,roundedEnd=!title,contentPadding=PaddingValues(horizontal=ModelWindowChrome.ACTION_PADDING_DP.dp)) {
            if(title) ModelChromeTitleText(stringResource(R.string.model_environment_passthrough_instance,
                stringResource(aperture.shape.labelResource),aperture.id))
            else ModelChromeClose(enabled=true) {scene.closePassthroughDebug(aperture)}
        }
    }
}

/** Metadata changes only wake this window's text, not every window and both button groups. */
@Composable
private fun ModelWindowTitle(scene: ImmersiveScene,window: ModelWindow) {
    val title=when {
        window.id==ImmersiveScene.MANAGEMENT_ID -> stringResource(R.string.model_management)
        else -> {
            val registry=scene.host.registry
            val titles=remember(registry,window) {
                registry.windows.map {it[window.id].toolbarTitle()}.distinctUntilChanged()
            }
            val text by titles.collectAsStateWithLifecycle(initialValue=registry.windows.value[window.id].toolbarTitle())
            text?:stringResource(R.string.model_application_window)
        }
    }
    ModelChromeTitleText(title)
}

@Composable
private fun ModelChromeTitleText(title: String) {
    Text(title,modifier=Modifier.fillMaxWidth().modelMeasureTrace("ss.ui.chrome.title_measure").semantics {contentDescription=title},
        color=FileManagerColors.Ink,fontSize=14.sp,textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
}

private fun WindowRecord?.toolbarTitle(): String?=
    this?.title?.takeIf {it.isNotBlank()}?:this?.applicationName?.takeIf {it.isNotBlank()}

@Composable
private fun ModelChromeClose(enabled: Boolean,onClick: ()->Unit) {
    ChromeButton(R.drawable.ic_workspace_close,stringResource(R.string.model_close),enabled,onClick=onClick)
}

@Composable
private fun ChromeButton(@DrawableRes icon: Int,description: String,enabled: Boolean,selected: Boolean=false,onClick: ()->Unit) {
    WorkspaceIconButton(onClick=onClick,enabled=enabled,modifier=Modifier.size(ModelWindowChrome.ACTION_SIZE_DP.dp).semantics {this.selected=selected},
        size=IconButtonDefaults.Small,shape=RoundedCornerShape(18.dp),
        colors=IconButtonDefaults.iconButtonColors(containerColor=if(selected)FileManagerColors.Selected else Color.Transparent,
            contentColor=FileManagerColors.Ink)) {
        Icon(painterResource(icon),contentDescription=description,modifier=Modifier.size(20.dp))
    }
}
