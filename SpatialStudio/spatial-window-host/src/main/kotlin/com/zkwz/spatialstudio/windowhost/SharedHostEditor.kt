package com.zkwz.spatialstudio.windowhost

import android.view.View
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.WindowInfo
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.zkwz.spatialstudio.runtime.api.WindowId

/** A source editor lease; displaying/clicking the independent keyboard never replaces it. */
private class SharedHostKeyboardBinding(private val view: View,private val owner: WindowId?,
    engine: ChineseInputController?,private val keyboard: SharedKeyboardController): AutoCloseable {
    val input: HostTextInput=HostTextInput(engine, (view.context.applicationContext as SpatialWindowHostProvider).windowHost,
        onEditorInteraction={interact()},onPhysicalInput={keyboard.physical(target)}) {
        if(view.hasWindowFocus() || keyboard.serves(target))owner else null
    }
    val target: SharedKeyboardTarget?=owner?.let {id ->SharedKeyboardTarget(id,
        available={view.isAttachedToWindow && input.session?.window==id && input.session?.context?.let {it.appManaged && !it.systemKeyboard}==true},
        key={input.key(it)},literal={input.session?.commit(it)},
        acquire={input.windowFocus(true)},release={input.windowFocus(false)})}
    fun interact() {target?.takeIf {it.available()}?.let(keyboard::select)}
    fun focus(value: Boolean) {
        if(value && owner!=null) {keyboard.focusWindow(owner);interact()}
        input.windowFocus(value || keyboard.serves(target))
    }
    override fun close() {target?.let(keyboard::forget);input.close()}
}

/** Bind the real editor in its own native window, including file dialogs and translation Augments. */
@Composable
internal fun SharedHostEditorContent(content: @Composable () -> Unit) {
    if(LocalHostEditor.current!=null) {content();return}
    val view=LocalView.current
    val provider=view.context.applicationContext as SpatialWindowHostProvider
    val owner=LocalHostEditorWindow.current
    val method by provider.linuxInputMethod.collectAsStateWithLifecycle(LinuxInputMethod.SYSTEM)
    val mode by provider.linuxKeyboardMode.collectAsStateWithLifecycle(LinuxKeyboardMode.HIDDEN)
    val override by provider.windowHost.sharedKeyboardInputOverride.collectAsStateWithLifecycle()
    val transport=override.transport(mode)
    val managed=owner!=null && method!=LinuxInputMethod.SYSTEM
    val engine=provider.chineseInput
    val shared=provider.windowHost.sharedKeyboard
    val inheritedKeyboard=LocalHostKeyboardController.current
    val ownKeyboard=remember(view) {HostPcKeyboardController(restoreWindow={},nonEditingKey={})}
    val keyboard=inheritedKeyboard?:ownKeyboard
    SideEffect {if(inheritedKeyboard==null) {ownKeyboard.setMode(transport==LinuxKeyboardMode.FULL);ownKeyboard.configureBuiltin(mode==LinuxKeyboardMode.BUILTIN,shared)}}
    DisposableEffect(ownKeyboard) {onDispose {ownKeyboard.dispose()}}
    val binding=remember(view,owner,engine,method,transport) {SharedHostKeyboardBinding(view,owner,engine,shared)}
    val input=binding.input
    // Standard mode keeps its platform connection and automatic keyboard, but physical
    // shortcuts still need the same focused editor and caret as the other transports.
    val editor=remember(binding) { owner?.let {
        HostEditorContext(input,it,{view.invalidate()},systemKeyboard=!managed || transport==LinuxKeyboardMode.FULL,
            appManaged=managed,autoShowKeyboard=transport==LinuxKeyboardMode.STANDARD,
            keyboardFocusRetained={shared.serves(binding.target)})
    } }
    val nativeFocused=remember(view) {mutableStateOf(view.hasWindowFocus())}
    val nativeWindow=LocalWindowInfo.current
    val editorWindow=remember(nativeWindow,binding) {object: WindowInfo by nativeWindow {
        override val isWindowFocused get()=nativeWindow.isWindowFocused || shared.serves(binding.target)
    }}
    DisposableEffect(binding,view) {
        val observer=view.viewTreeObserver
        val listener=android.view.ViewTreeObserver.OnWindowFocusChangeListener {value ->nativeFocused.value=value;binding.focus(value)}
        observer.addOnWindowFocusChangeListener(listener)
        if(view.hasWindowFocus())binding.focus(true)
        onDispose {if(observer.isAlive)observer.removeOnWindowFocusChangeListener(listener);binding.close()}
    }
    val originalSoftware=androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val software=remember(originalSoftware,mode,override.active) {
        if(mode==LinuxKeyboardMode.HIDDEN || override.active)object: androidx.compose.ui.platform.SoftwareKeyboardController {
            override fun show() = Unit
            override fun hide() {originalSoftware?.hide()}
        }else originalSoftware
    }
    CompositionLocalProvider(LocalWindowInfo provides editorWindow,androidx.compose.ui.platform.LocalSoftwareKeyboardController provides software,LocalHostEditor provides editor, LocalHostKeyboardController provides keyboard,
        LocalHostFullKeyboard provides (transport==LinuxKeyboardMode.FULL)) {
        content()
        SharedHostCandidates(engine,binding,editor,owner,nativeFocused,mode,shared)
    }
}

@Composable
private fun SharedHostCandidates(engine: ChineseInputController?,binding: SharedHostKeyboardBinding,
    editor: HostEditorContext?,owner: WindowId?,nativeFocused: State<Boolean>,mode: LinuxKeyboardMode,shared: SharedKeyboardController) {
    if(editor==null || !(nativeFocused.value || shared.serves(binding.target)))return
    val session=binding.input.session?.takeIf {it.context===editor} ?: return
    val cursor=editor.cursor ?: return
    val panel=engine?.panel?.collectAsStateWithLifecycle()?.value?:ChineseCandidatePanel()
    val scale=engine?.scalePercent?.collectAsStateWithLifecycle()?.value?:InputMethodSettings.DEFAULT_SCALE
    val owned=panel.takeIf {editor.appManaged && it.windowId==owner?.raw}
    val shortcut=mode==LinuxKeyboardMode.BUILTIN && !session.physicalTyping && !shared.expanded
    val control=if(shortcut)CursorKeyboardControl({binding.interact();shared.open()}, {}, {},session.epoch)else null
    val preview = binding.input.quickInputPreview
    if(rememberCandidateSurface(owned,control,preview)) {
        ChineseCandidatePopup(owned ?: ChineseCandidatePanel(),cursor,engine,scale,{}, {}, {},keyboard=control,preview=preview)
    }
}
