package com.zkwz.spatialstudio.windowhost

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.geometry.Offset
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
import com.pico.spatial.ui.design.PicoTheme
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
}

internal enum class ModelChromePart(val widthDp: Int,val offsetDp: Int) {
    LEFT(88,-156),TITLE(ModelWindowChrome.TITLE_WIDTH_DP,0),RIGHT(88,156);
    /** Contiguous crop of the complete 400dp plate. Native leaf centers remain unchanged. */
    val startDp get() = (ModelWindowChrome.WIDTH_DP + 2 * offsetDp - widthDp) / 2
}

/** Title pixels belong to the permanent drag owner; buttons retain separate, disjoint hit planes. */
@Composable
internal fun ModelWindowToolbar(scene: ImmersiveScene,window: ModelWindow,part: ModelChromePart) {
    val raster=rememberModelHostRaster(scene,scene.chromeKey(window.id,part),window.id)
    ModelRasterScope(raster) {
        val titlePadding=if(part==ModelChromePart.TITLE) 8.dp else 0.dp
        // Read reveal progress in the draw phase to avoid recomposition on every frame.
        val modifier=Modifier.fillMaxSize().graphicsLayer {alpha=window.chromeProgress}
            .modelMeasureTrace("ss.ui.chrome.measure").modelOcclusionLayer(window.chromeOcclusions.getValue(part),raster,edge={window.edgeFadeFor(part)}) {window.chromeProgress*scene.onboarding.frameControlAlpha(window.id,ModelControl.DRAG)}
        ModelChromePlate(modifier,part,
            contentPadding=PaddingValues(horizontal=titlePadding)) {
            if(part==ModelChromePart.TITLE)ModelWindowTitle(scene,window)
            else ModelChromeActions(scene,window,part)
        }
    }
}

/** Controls depend on membership, not the active mode, selection, or placement revision. */
@Composable
internal fun windowControlsManaged(scene: ImmersiveScene,window: ModelWindow): Boolean {
    val desktop=scene.shellForWindow(window.id).desktop.state
    val membership=remember(desktop,window) {desktop.map {window.id in it.membership}.distinctUntilChanged()}
    return membership.collectAsStateWithLifecycle(initialValue=window.id in desktop.value.membership).value
}

@Composable
internal fun windowControlsReducedMotion(scene: ImmersiveScene): Boolean {
    val provider=scene.activity.applicationContext as SpatialWindowHostProvider
    val motion=remember(provider) {provider.desktopSettings.map {it.reducedMotion}.distinctUntilChanged()}
    return motion.collectAsStateWithLifecycle(initialValue=provider.desktopPreferences.reducedMotion).value
}

@Composable
private fun ModelChromeActions(scene: ImmersiveScene,window: ModelWindow,part: ModelChromePart) {
    val switchingFlow=remember(scene) {scene.host.workspace.state.map {it.switching}.distinctUntilChanged()}
    val switching by switchingFlow.collectAsStateWithLifecycle(initialValue=scene.host.workspace.state.value.switching)
    val modal by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.panels.modal(window.id)}}
    val available=!modal && !switching
    val enabled=available && !scene.onboarding.active
    val reducedMotion=windowControlsReducedMotion(scene)
    if(part==ModelChromePart.LEFT) {
        val minimizeEnabled=enabled || available && scene.onboarding.canMinimizeDemo(window.id)
        ModelPresentationFrame(enabled,minimizeEnabled,reducedMotion)
        Row(Modifier.fillMaxWidth().padding(start=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            ChromeButton(R.drawable.ic_workspace_back,stringResource(R.string.model_back),enabled,windowChrome=true,reducedMotion=reducedMotion) {scene.backWindow(window.id)}
            ChromeButton(R.drawable.ic_workspace_minimize,stringResource(R.string.model_minimize),minimizeEnabled,windowChrome=true,reducedMotion=reducedMotion) {scene.minimize(window.id)}
        }
        return
    }
    val snapped by remember(scene,window) {derivedStateOf(structuralEqualityPolicy()) {scene.windowSnap.owner(window.id)!=null}}
    Row(Modifier.fillMaxWidth().padding(end=ModelWindowChrome.ACTION_PADDING_DP.dp),horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.End)) {
        if(snapped) {
            val detachEnabled=enabled || available && scene.onboarding.canDetachSnap(window.id)
            ModelPresentationFrame(enabled,detachEnabled,reducedMotion)
            ChromeButton(R.drawable.ic_translation_detach, stringResource(R.string.window_snap_detach), detachEnabled,
                modifier=Modifier.graphicsLayer {alpha=scene.onboarding.detachControlAlpha(window.id)},windowChrome=true,reducedMotion=reducedMotion) {
                if(scene.onboarding.active)scene.onboarding.detachPractice(window.id) else scene.windowSnap.detach(window.id)
            }
        } else if(windowControlsManaged(scene,window)) {
            val removeEnabled=enabled || available && scene.onboarding.canRemoveManaged(window.id)
            ModelPresentationFrame(enabled,removeEnabled,reducedMotion)
            ChromeButton(R.drawable.ic_translation_detach,stringResource(R.string.desktop_remove_free),removeEnabled,windowChrome=true,reducedMotion=reducedMotion) {
                val outcome=scene.shell.request(ShellDesktopCommand.Remove(listOf(window.id)))
                if(outcome is ShellCommandResult.Preview)scene.shell.applyPreview()
            }
        } else {
            ModelPresentationFrame(enabled,window.pinned,reducedMotion)
            ChromeButton(R.drawable.ic_workspace_pin,stringResource(if(window.pinned)R.string.model_unpin else R.string.model_pin),
                enabled,window.pinned,windowChrome=true,reducedMotion=reducedMotion) {scene.togglePinned(window.id)}
        }
        ModelChromeClose(enabled,reducedMotion) {scene.closeWindow(window.id)}
    }
}

@Composable
private fun ModelChromePlate(modifier: Modifier,part: ModelChromePart,
    contentPadding: PaddingValues,content: @Composable RowScope.()->Unit) {
    Row(modifier.workspaceWindowControlGlass(part).padding(contentPadding),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

/** Metadata changes only wake this window's text, not every window and both button groups. */
@Composable
private fun ModelWindowTitle(scene: ImmersiveScene,window: ModelWindow) {
    val registry=scene.host.registry
    val titles=remember(registry,window) { registry.windows.map {it[window.id].toolbarTitle()}.distinctUntilChanged() }
    val text by titles.collectAsStateWithLifecycle(initialValue=registry.windows.value[window.id].toolbarTitle())
    val title=text?:stringResource(R.string.model_application_window)
    ModelChromeTitleText(title)
}

@Composable
private fun ModelChromeTitleText(title: String) {
    ModelPresentationFrame(title)
    val modifier=Modifier.fillMaxWidth().modelMeasureTrace("ss.ui.chrome.title_measure").semantics {contentDescription=title}
    Text(title,modifier=modifier,color=ShellWindowControlAppearance.contentColor,
            style=PicoTheme.typography.bodyMedium.copy(shadow=Shadow(Color.Black.copy(alpha=.65f),Offset(0f,1f),2f)),
            fontSize=14.sp,textAlign=TextAlign.Center,maxLines=1,overflow=TextOverflow.Ellipsis)
}

private fun WindowRecord?.toolbarTitle(): String?=
    this?.title?.takeIf {it.isNotBlank()}?:this?.applicationName?.takeIf {it.isNotBlank()}

@Composable
private fun ModelChromeClose(enabled: Boolean,reducedMotion: Boolean,onClick: ()->Unit) {
    ChromeButton(R.drawable.ic_workspace_close,stringResource(R.string.model_close),enabled,windowChrome=true,reducedMotion=reducedMotion,onClick=onClick)
}

@Composable
internal fun ChromeButton(@DrawableRes icon: Int,description: String,enabled: Boolean,selected: Boolean=false,
    modifier: Modifier=Modifier,windowChrome: Boolean=false,reducedMotion: Boolean=false,onClick: ()->Unit) {
    if (windowChrome) {
        NavigationRailButton(description,icon,modifier.size(ModelWindowChrome.ACTION_SIZE_DP.dp),
            enabled,selected,if(enabled)1f else .45f,reducedMotion,20.dp,onClick)
        return
    }
    WorkspaceIconButton(onClick=onClick,enabled=enabled,modifier=modifier.size(ModelWindowChrome.ACTION_SIZE_DP.dp).semantics {this.selected=selected},
        size=IconButtonDefaults.Small,shape=RoundedCornerShape(18.dp),
        colors=IconButtonDefaults.iconButtonColors(containerColor=if(selected)FileManagerColors.Selected else Color.Transparent,
            contentColor=FileManagerColors.Ink)) {
        Icon(painterResource(icon),contentDescription=description,modifier=Modifier.size(20.dp))
    }
}
