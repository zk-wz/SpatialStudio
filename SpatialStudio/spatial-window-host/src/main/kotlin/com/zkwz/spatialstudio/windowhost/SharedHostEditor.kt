package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/** Bind the real editor in its own native window, including file dialogs and translation Augments. */
@Composable
internal fun SharedHostEditorContent(content: @Composable () -> Unit) {
    if(LocalHostEditor.current!=null) {content();return}
    val view=LocalView.current
    val provider=view.context.applicationContext as SpatialWindowHostProvider
    val owner=LocalHostEditorWindow.current
    val method by provider.linuxInputMethod.collectAsStateWithLifecycle(LinuxInputMethod.SYSTEM)
    val mode by provider.linuxKeyboardMode.collectAsStateWithLifecycle(LinuxKeyboardMode.HIDDEN)
    val managed=owner!=null && method!=LinuxInputMethod.SYSTEM && mode!=LinuxKeyboardMode.STANDARD
    val engine=provider.chineseInput
    val inheritedKeyboard=LocalHostKeyboardController.current
    val ownKeyboard=remember(view) {HostPcKeyboardController(restoreWindow={},nonEditingKey={})}
    val keyboard=inheritedKeyboard?:ownKeyboard
    SideEffect {if(inheritedKeyboard==null)ownKeyboard.setMode(mode==LinuxKeyboardMode.FULL)}
    DisposableEffect(ownKeyboard) {onDispose {ownKeyboard.dispose()}}
    val input=remember(view,owner,engine,method,mode) {HostTextInput(engine) {if(view.hasWindowFocus())owner else null}}
    val editor=remember(input) {if(managed && owner!=null)HostEditorContext(input,owner,{view.invalidate()},systemKeyboard=mode==LinuxKeyboardMode.FULL)else null}
    var focused by remember(view) {mutableStateOf(view.hasWindowFocus())}
    DisposableEffect(input,view) {
        val observer=view.viewTreeObserver
        val listener=android.view.ViewTreeObserver.OnWindowFocusChangeListener {value ->focused=value;input.windowFocus(value)}
        observer.addOnWindowFocusChangeListener(listener)
        onDispose {if(observer.isAlive)observer.removeOnWindowFocusChangeListener(listener);input.close()}
    }
    CompositionLocalProvider(LocalHostEditor provides editor, LocalHostKeyboardController provides keyboard,
        LocalHostFullKeyboard provides (mode==LinuxKeyboardMode.FULL)) {
        content()
        val panel=engine?.panel?.collectAsStateWithLifecycle()?.value
        val scale=engine?.scalePercent?.collectAsStateWithLifecycle()?.value?:InputMethodSettings.DEFAULT_SCALE
        val cursor=editor?.cursor
        if(focused && editor!=null && input.session?.context===editor && panel!=null && panel.windowId==owner?.raw && cursor!=null &&
            (panel.preedit.isNotEmpty() || panel.candidates.isNotEmpty())) {
            ChineseCandidatePopup(panel,cursor,engine,scale,{}, {}, {})
        }
    }
}
