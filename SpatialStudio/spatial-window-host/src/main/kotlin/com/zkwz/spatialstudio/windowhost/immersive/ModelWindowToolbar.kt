package com.zkwz.spatialstudio.windowhost

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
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
 * LEFT carries the window's Organize action; TITLE stays the readable 224dp drag span and
 * RIGHT keeps the original 88dp. Physical dp ratio is unchanged: .46m/400dp == .5474m/476dp.
 * Part offsets are the actual part-center positions in the 476dp rectangle.
 */
internal object ModelWindowChrome {
    const val WIDTH_DP=476
    const val HEIGHT_DP=48
    const val WIDTH_M=.5474f
    const val HEIGHT_M=WIDTH_M*HEIGHT_DP/WIDTH_DP
    const val TITLE_WIDTH_M=WIDTH_M*224/WIDTH_DP
    const val GAP_M=.125f // Clears the 6cm band and outer resize grips, including on narrow windows.
    const val HANDLE_ALPHA=.62f
    val HANDLE_COLOR=android.graphics.Color.rgb(216,224,236)
    private val freeMetrics=ModelChromeMetrics(WIDTH_DP,ModelChromePart.entries.associateWith {
        ModelChromePartMetrics(it.widthDp,it.offsetDp)
    })
    // The persistent workbench has no window actions: one full-width title/drag bar.
    private val persistentMetrics=ModelChromeMetrics(WIDTH_DP,mapOf(
        ModelChromePart.LEFT to ModelChromePartMetrics(0,0),
        ModelChromePart.TITLE to ModelChromePartMetrics(WIDTH_DP,0),
        ModelChromePart.RIGHT to ModelChromePartMetrics(0,0)))
    // Managed members reuse the free part widths. The SDK attachment size is created once; changing
    // 224dp to 360dp left the title raster at the old size and stretched it, producing the uneven
    // side strips. The managed role now only changes background/actions, never the part geometry.
    fun metrics(managed: Boolean,persistent: Boolean): ModelChromeMetrics = when {
        persistent -> persistentMetrics
        else -> freeMetrics
    }
}

internal data class ModelChromePartMetrics(val widthDp: Int,val offsetDp: Int)

internal data class ModelChromeMetrics(val widthDp: Int,val parts: Map<ModelChromePart,ModelChromePartMetrics>) {
    fun part(part: ModelChromePart)=parts.getValue(part)
    val widthM get()=ModelWindowChrome.WIDTH_M*widthDp/ModelWindowChrome.WIDTH_DP
}

internal enum class ModelChromePart(val widthDp: Int,val offsetDp: Int) {
    LEFT(164,-156),TITLE(224,38),RIGHT(88,194)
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
    // The Stage-owned workbench has no business window actions: its title stays the drag area.
    val persistent=window.persistent
    val metrics=ModelWindowChrome.metrics(managed,persistent)
    var menuOpen by remember(window.id) {mutableStateOf(false)}
    CompositionLocalProvider(LocalModelPanelContext provides ModelPanelContext(scene.panels,window.id)) {
        // The action menu hangs below the bottom bar, never beside the body where neighbours cover it.
        if(menuOpen&&!persistent) ModelPanel(ModelPanelAnchor.BOTTOM,widthM=null,onDismiss={menuOpen=false},
            dismissOnOutside=false,semanticKey="desktop-window-menu",
            bottomGapM=ModelWindowChrome.GAP_M+ModelWindowChrome.HEIGHT_M+.06f) {
            ShellDesktopWindowMenu(scene,window){menuOpen=false}
        }
    }
    ModelRasterScope(raster) {
        val colors=workspaceComponentColors()
        val shape=when(part) {
            ModelChromePart.LEFT -> if(managed) null else RoundedCornerShape(topStart=24.dp,bottomStart=24.dp)
            ModelChromePart.RIGHT -> if(managed) null else RoundedCornerShape(topEnd=24.dp,bottomEnd=24.dp)
            ModelChromePart.TITLE -> when {
                persistent -> RoundedCornerShape(24.dp)
                managed -> RoundedCornerShape(24.dp)
                else -> RoundedCornerShape(0.dp)
            }
        }
        val titlePadding=if(part==ModelChromePart.TITLE) 8.dp else 0.dp
        // One bar owns both the resting fill and the hover/grab highlight: only its brightness
        // moves, so no second stretched pill, rim or scale can appear over the title.
        val highlightedTitle=part==ModelChromePart.TITLE && (persistent||managed)
        val handleHighlight=if(highlightedTitle) window.frame.persistentHandleHighlight else 0f
        if(highlightedTitle)ModelPresentationFrame(handleHighlight)
        val background=when {
            shape==null -> Modifier
            part==ModelChromePart.TITLE && persistent ->
                Modifier.background(Color(ModelWindowChrome.HANDLE_COLOR).copy(
                    alpha=ModelWindowChrome.HANDLE_ALPHA+(1f-ModelWindowChrome.HANDLE_ALPHA)*handleHighlight),shape)
            // A single full-width title pane cannot show app content through three separate glass
            // rasters. The solid base keeps the managed bar one uniform surface over any app.
            part==ModelChromePart.TITLE && managed -> Modifier.background(colors.fillLight,shape)
                .workspacePanelBackground(shape)
                .then(if(handleHighlight>0f)Modifier.background(Color.White.copy(alpha=.18f*handleHighlight),shape)else Modifier)
            else -> Modifier.workspacePanelBackground(shape)
        }
        // Free windows reveal this bar on approach; managed and persistent roles stay fully opaque.
        // The lambda reads the animated progress in the draw phase, so no recomposition per frame.
        Row(Modifier.fillMaxSize().graphicsLayer {
                alpha=if(persistent||managed) 1f else window.chromeProgress
            }.modelMeasureTrace("ss.ui.chrome.measure").modelOcclusionLayer(window.chromeOcclusions.getValue(part),raster) {window.chromeProgress}
            .then(background).padding(horizontal=titlePadding),
            verticalAlignment=Alignment.CenterVertically) {
            if(part==ModelChromePart.LEFT)Row(Modifier.fillMaxWidth().padding(start=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                if(!persistent) {
                    if(!managed) {
                        ChromeButton(R.drawable.ic_workspace_back,stringResource(R.string.model_back),enabled) {scene.backWindow(window.id)}
                        ChromeButton(R.drawable.ic_workspace_minimize,stringResource(R.string.model_minimize),enabled) {scene.minimize(window.id)}
                    }
                    ChromeButton(R.drawable.ic_workspace_menu,stringResource(R.string.desktop_menu),enabled) {menuOpen=!menuOpen}
                    if(managed) ChromeButton(R.drawable.ic_workspace_arrange,stringResource(R.string.desktop_organize),
                        enabled,selected=desktop.arranging) {
                        scene.shell.request(ShellDesktopCommand.Select(window.id))
                        // Arranging is a sustained region edit; a member click only selects its target.
                        if(!desktop.arranging)scene.shell.request(ShellDesktopCommand.Arrange(true))
                    }
                }
            }
            if(part==ModelChromePart.TITLE)ModelWindowTitle(scene,window)
            if(part==ModelChromePart.RIGHT)Row(Modifier.fillMaxWidth().padding(end=8.dp),horizontalArrangement=Arrangement.spacedBy(4.dp,Alignment.End)) {
                if(!persistent) {
                    if(!managed) ChromeButton(R.drawable.ic_workspace_pin,stringResource(if(window.pinned)R.string.model_unpin else R.string.model_pin),
                        enabled,window.pinned) {scene.togglePinned(window.id)}
                    ChromeButton(R.drawable.ic_workspace_close,stringResource(R.string.model_close),enabled) {scene.closeWindow(window.id)}
                }
            }
        }
    }
}

/** Metadata changes only wake this window's text, not every window and both button groups. */
@Composable
private fun ModelWindowTitle(scene: ImmersiveScene,window: ModelWindow) {
    val title=when {
        window.id==ImmersiveScene.MANAGEMENT_ID -> stringResource(R.string.model_management)
        window.persistent -> stringResource(R.string.desktop_workbench_title)
        else -> {
            val registry=scene.host.registry
            val titles=remember(registry,window) {
                registry.windows.map {it[window.id].toolbarTitle()}.distinctUntilChanged()
            }
            val text by titles.collectAsStateWithLifecycle(initialValue=registry.windows.value[window.id].toolbarTitle())
            text?:stringResource(R.string.model_application_window)
        }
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
