package com.zkwz.spatialstudio.windowhost

import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.awaitCancellation
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ModelEditorContent(scene: ImmersiveScene, owner: WindowId, source: ModelPanelSourceSpace,
    requestFrame: () -> Unit, content: @Composable () -> Unit) {
    val context=remember(scene,owner,source) {HostEditorContext(scene.textInput,owner,requestFrame,platformSessionOwnedByParent=true) {source.coordinates}}
    val view=androidx.compose.ui.platform.LocalView.current
    val focusManager=androidx.compose.ui.platform.LocalFocusManager.current
    val interceptor=remember(context,view,focusManager) {PlatformTextInputInterceptor {request, _ ->
        val info=EditorInfo()
        val connection=request.createInputConnection(info)
        val session=scene.textInput.begin(context,connection,info,{focusManager.clearFocus(force=true)}) {view.dispatchKeyEvent(it)}
        try {awaitCancellation()} finally {scene.textInput.end(session)}
    }}
    DisposableEffect(context) {onDispose {scene.textInput.session?.takeIf {it.context===context}?.let(scene.textInput::end)}}
    CompositionLocalProvider(LocalHostEditor provides context) {
        InterceptPlatformTextInput(interceptor=interceptor) {content()}
        val input=(view.context.applicationContext as SpatialWindowHostProvider).chineseInput
        if(input!=null) {
            val panel by input.panel.collectAsStateWithLifecycle()
            val scale by input.scalePercent.collectAsStateWithLifecycle()
            val cursor=context.cursor
            if(scene.textInput.session?.context===context && panel.windowId==owner.raw && cursor!=null &&
                (panel.preedit.isNotEmpty() || panel.candidates.isNotEmpty())) {
                ChineseCandidatePopup(panel,cursor,input,scale,{}, {}, {})
            }
        }
    }
}

@Composable
internal fun ModelGuestCandidates(scene: ImmersiveScene,window: ModelWindow) {
    val provider=androidx.compose.ui.platform.LocalContext.current.applicationContext as SpatialWindowHostProvider
    val input=provider.chineseInput ?: return
    val panel by input.panel.collectAsStateWithLifecycle()
    val scale by input.scalePercent.collectAsStateWithLifecycle()
    val cursor=scene.imeCursor(window)
    if(panel.windowId!=window.id.raw || cursor==null || panel.preedit.isEmpty() && panel.candidates.isEmpty())return
    val density=androidx.compose.ui.platform.LocalDensity.current
    val gap=with(density) {8.dp.roundToPx()}
    val position=remember(cursor.left,cursor.top,cursor.bottom,gap) {
        ChineseCandidatePosition(cursor.left.toInt(),cursor.top.toInt(),cursor.bottom.toInt(),gap)
    }
    val direction=androidx.compose.ui.platform.LocalLayoutDirection.current
    val popup=remember(position,direction,window) {ModelPopupPlacement(position,direction,scene.contentKey(window.id),false)}
    val geometry=window.contentGeometry
    SideEffect {
        popup.viewport=androidx.compose.ui.unit.IntSize(geometry.widthPx,geometry.heightPx)
        popup.anchor=androidx.compose.ui.unit.IntRect(0,0,geometry.widthPx,geometry.heightPx)
    }
    ModelPanel(ModelPanelAnchor.CENTER,widthM=null,popup=popup,dismissOnBack=false,
        motion=WorkspacePanelMotion(0,0,1f,0f),semanticKey="ime-candidates") {
        ChineseCandidateContent(panel,cursor,input,scale)
    }
}
