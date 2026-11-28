package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.ExperimentalComposeUiApi
import com.zkwz.spatialstudio.runtime.api.WindowId
import androidx.lifecycle.compose.collectAsStateWithLifecycle

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun ModelEditorContent(scene: ImmersiveScene, owner: WindowId, source: ModelPanelSourceSpace,
    requestFrame: () -> Unit, content: @Composable () -> Unit) {
    val view=androidx.compose.ui.platform.LocalView.current
    val provider=view.context.applicationContext as SpatialWindowHostProvider
    val mode=scene.keyboardMode
    val method=scene.inputMethod
    val context=remember(scene,owner,source,mode,method) {
        HostEditorContext(scene.textInput,owner,requestFrame,
            systemKeyboard=false,platformSessionOwnedByParent=true,
            appManaged=true,autoShowKeyboard=false,
            keyboardFocusRetained={scene.acceptsContentInput && scene.focused==owner}) {source.coordinates}
    }
    DisposableEffect(context) {onDispose {scene.textInput.session?.takeIf {it.context===context}?.let {
        scene.textInput.end(it)
    }}}
    // The Stage owns focus, not the offscreen attachment's native Window. Compose uses
    // WindowInfo as well as field focus for the caret and text editing session.
    val nativeWindow = androidx.compose.ui.platform.LocalWindowInfo.current
    val editorWindow = remember(context, nativeWindow) { object : androidx.compose.ui.platform.WindowInfo by nativeWindow {
        override val isWindowFocused get() = context.preserveWindowFocus
    } }
    CompositionLocalProvider(LocalHostEditor provides context,LocalHostKeyboardController provides null,
        LocalHostFullKeyboard provides false,LocalHostEditorWindow provides owner,
        androidx.compose.ui.platform.LocalWindowInfo provides editorWindow) {
        HostPlatformTextInput(null,false,context,content)
        val input=provider.chineseInput
        val panel=if(input!=null)input.panel.collectAsStateWithLifecycle().value else ChineseCandidatePanel()
        val scale=if(input!=null)input.scalePercent.collectAsStateWithLifecycle().value else 100
        val session=scene.textInput.session?.takeIf {it.context===context}
        val cursor=context.cursor
        val candidates=session!=null && context.appManaged && panel.windowId==owner.raw &&
            (panel.preedit.isNotEmpty() || panel.candidates.isNotEmpty())
        val control=if(mode.showsShortcut && session!=null && !session.physicalTyping && !scene.keyboard.visible)CursorKeyboardControl(
            open={if(scene.textInput.session===session)scene.keyboard.open()},
            attach={},detach={},editorEpoch=session.epoch)else null
        if(cursor!=null && (candidates || control!=null)) {
            ChineseCandidatePopup(if(candidates)panel else ChineseCandidatePanel(),cursor,
                if(candidates)input else null,scale,{}, {}, {},keyboard=control)
        }
    }
}

@Composable
internal fun ModelGuestCandidates(scene: ImmersiveScene,window: ModelWindow) {
    val provider=androidx.compose.ui.platform.LocalContext.current.applicationContext as SpatialWindowHostProvider
    val input=provider.chineseInput
    val panel=if(input!=null)input.panel.collectAsStateWithLifecycle().value else ChineseCandidatePanel()
    val scale=if(input!=null)input.scalePercent.collectAsStateWithLifecycle().value else InputMethodSettings.DEFAULT_SCALE
    val cursor=scene.imeCursor(window)?:return
    val keyboard=scene.guestKeyboardControl(window.id)
    val candidates=panel.windowId==window.id.raw && (panel.preedit.isNotEmpty() || panel.candidates.isNotEmpty())
    if(!candidates && keyboard==null)return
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
        ChineseCandidateRow(if(candidates)panel else ChineseCandidatePanel(),cursor,if(candidates)input else null,scale,keyboard)
    }
}
