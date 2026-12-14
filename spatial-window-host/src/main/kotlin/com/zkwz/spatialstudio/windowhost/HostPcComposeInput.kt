package com.zkwz.spatialstudio.windowhost

import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest
import androidx.compose.ui.platform.SoftwareKeyboardController
import kotlinx.coroutines.flow.first

/** Preserve Compose's editor, selection and painting while adapting the full-PC IME protocol. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun HostPcComposeInput(content: @Composable () -> Unit) {
    val host = LocalHostKeyboardController.current
    val full = LocalHostFullKeyboard.current
    val editor=LocalHostEditor.current
    if(editor?.platformSessionOwnedByParent==true) {content();return}
    HostPlatformTextInput(host,full,editor,content)
}

/** Shared fields and the Stage source attachment own exactly one platform interceptor. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun HostPlatformTextInput(host: HostPcKeyboardController?, full: Boolean, editor: HostEditorContext?, content: @Composable () -> Unit) {
    val focusManager=androidx.compose.ui.platform.LocalFocusManager.current
    val interceptor = remember(host, full, editor, focusManager) {
        PlatformTextInputInterceptor { request, next ->
            if(editor!=null && !editor.systemKeyboard) {
                // The offscreen Compose request may precede Stage activation. Wait inside that
                // same cancellable request rather than closing its connection and idling forever.
                if (editor.platformSessionOwnedByParent && !editor.preserveWindowFocus) {
                    snapshotFlow { editor.preserveWindowFocus }.first { it }
                }
                val info=EditorInfo()
                val connection=request.createInputConnection(info)
                val session=editor.input.begin(editor,connection,info,{focusManager.clearFocus(force=true)}) {next.view.dispatchKeyEvent(it)}
                try {kotlinx.coroutines.awaitCancellation()} finally {session?.let(editor.input::end)}
            } else if (editor==null && (host==null || !full)) next.startInputMethod(request)
            else {
                val pc=host?.takeIf {full}
                val token = pc?.begin(next.view)
                var editing: HostTextInput.Session?=null
                try {
                    next.startInputMethod(object : PlatformTextInputMethodRequest {
                        override fun createInputConnection(outAttributes: EditorInfo): android.view.inputmethod.InputConnection {
                            val original=request.createInputConnection(outAttributes)
                            if(editor!=null)editing=editor.input.begin(editor,original,outAttributes,{focusManager.clearFocus(force=true)}) {next.view.dispatchKeyEvent(it)}
                            return if(pc!=null && token!=null)pc.wrap(token, original, outAttributes)else original
                        }
                    })
                } finally {
                    if(editor?.platformSessionOwnedByParent==true && editing!=null && editor.input.session===editing)pc?.close()
                    editing?.let {editor?.input?.end(it)}
                    if(token!=null)pc?.releaseEditor(next.view, token)
                }
            }
        }
    }
    if (editor != null && !editor.systemKeyboard) {
        val previous = LocalSoftwareKeyboardController.current
        val software = remember(previous) {
            object : SoftwareKeyboardController {
                override fun show() = Unit
                override fun hide() { previous?.hide() }
            }
        }
        androidx.compose.runtime.CompositionLocalProvider(LocalSoftwareKeyboardController provides software) {
            InterceptPlatformTextInput(interceptor, content)
        }
    } else InterceptPlatformTextInput(interceptor, content)
}
