package com.zkwz.spatialstudio.windowhost

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.*
import com.pico.spatial.ui.design.windows.*
import com.pico.spatial.ui.foundation.geometry.*
import com.pico.spatial.ui.foundation.window.AugmentContentAlignment
import com.pico.spatial.ui.platform.ViewPoint

internal data class WorkspaceTab(val selected: Boolean,val click: () -> Unit,val main: @Composable () -> Unit,
    val modifier: Modifier,val badge: (@Composable () -> Unit)?,val support: (@Composable () -> Unit)?,val extra: (@Composable () -> Unit)?)
private class WorkspaceTabs : TabBarScope {
    val items=mutableListOf<WorkspaceTab>()
    override fun item(selected: Boolean,onClick: () -> Unit,mainContent: @Composable () -> Unit,modifier: Modifier,
        badge: (@Composable () -> Unit)?,supportContent: (@Composable () -> Unit)?,extraContent: (@Composable () -> Unit)?) {
        items+=WorkspaceTab(selected,onClick,mainContent,modifier,badge,supportContent,extraContent)
    }
}

/** Keeps the SDK's item DSL and published metrics in both workspace modes. */
@Composable
fun WorkspaceTabBar(followViewpoints: Set<ViewPoint> = setOf(ViewPoint.Front,ViewPoint.Left),
    visible: Boolean = true,motion: WorkspacePanelMotion = WorkspacePanelMotion(),content: TabBarScope.() -> Unit) {
    if(LocalModelPanelContext.current==null) {
        if(visible)TabBar(followViewpoints=followViewpoints,content=content)
        return
    }
    val tabs=WorkspaceTabs().apply(content).items
    require(tabs.size<=TabBarDefaults.ItemsCountLimit)
    WorkspaceAugment(anchor=NormalizedPoint3D.TopFront,alignment=AugmentContentAlignment.TopCenter,
        offset=DpOffset3D(0.dp,TabBarDefaults.TabBarTopOffset,0.dp),enableMaterialBackground=false,visible=visible,motion=motion) {
        ModelTabBarContent(tabs)
    }
}

@Composable
fun WorkspaceToolbar(cornerSize: Dp = 24.dp,followViewpoints: Set<ViewPoint> = setOf(ViewPoint.Front),
    visible: Boolean = true,motion: WorkspacePanelMotion = WorkspacePanelMotion(),content: @Composable RowScope.() -> Unit) {
    if(LocalModelPanelContext.current==null) {
        if(visible)Toolbar(cornerSize=cornerSize,followViewpoints=followViewpoints,content=content)
    } else WorkspaceAugment(anchor=NormalizedPoint3D.Bottom,alignment=AugmentContentAlignment.TopCenter,
        offset=DpOffset3D(0.dp,16.dp,0.dp),cornerRadius=cornerSize,visible=visible,motion=motion) {
        Row(Modifier.padding(8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp),verticalAlignment=Alignment.CenterVertically,content=content)
    }
}

@Composable
fun WorkspaceSubwindow(rotation3D: Rotation3D? = null,placement: SubwindowPlacement = SubwindowPlacement.Default,
    offset: DpOffset3D = DpOffset3D(0.dp,0.dp,0.dp),visible: Boolean = true,
    motion: WorkspacePanelMotion = WorkspacePanelMotion(),content: @Composable BoxScope.() -> Unit) {
    val context=LocalModelPanelContext.current
    if(context==null) {
        if(visible)Subwindow(rotation3D=rotation3D,placement=placement,offset=offset,content=content)
        return
    }
    val left=placement==SubwindowPlacement.Left || (placement==SubwindowPlacement.Default && LocalLayoutDirection.current==LayoutDirection.Ltr)
    val height=with(LocalDensity.current) {(context.geometry?.heightPx?:1).toDp()}
    WorkspaceAugment(anchor=if(left)NormalizedPoint3D.Left else NormalizedPoint3D.Right,
        alignment=if(left)AugmentContentAlignment.CenterRight else AugmentContentAlignment.CenterLeft,
        offset=DpOffset3D(offset.x+if(left)(-24).dp else 24.dp,offset.y,offset.z),rotation3D=rotation3D,
        visible=visible,motion=motion) {Box(Modifier.width(360.dp).height(height),content=content)}
}
