package com.zkwz.spatialstudio.windowhost

import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.InterceptPlatformTextInput
import androidx.compose.ui.platform.PlatformTextInputInterceptor
import androidx.compose.ui.platform.PlatformTextInputMethodRequest

/** Preserve Compose's editor, selection and painting while adapting the full-PC IME protocol. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun HostPcComposeInput(content: @Composable () -> Unit) {
    val host = LocalHostKeyboardController.current
    val full = LocalHostFullKeyboard.current
    val editor=LocalHostEditor.current
    if(editor?.platformSessionOwnedByParent==true) {content();return}
    val focusManager=androidx.compose.ui.platform.LocalFocusManager.current
    val interceptor = remember(host, full, editor, focusManager) {
        PlatformTextInputInterceptor { request, next ->
            if(editor!=null && !editor.systemKeyboard) {
                val info=EditorInfo()
                val connection=request.createInputConnection(info)
                val session=editor.input.begin(editor,connection,info,{focusManager.clearFocus(force=true)}) {next.view.dispatchKeyEvent(it)}
                try {kotlinx.coroutines.awaitCancellation()} finally {editor.input.end(session)}
            } else if (host == null || !full) next.startInputMethod(request)
            else {
                val token = host.begin(next.view)
                var editing: HostTextInput.Session?=null
                try {
                    next.startInputMethod(object : PlatformTextInputMethodRequest {
                        override fun createInputConnection(outAttributes: EditorInfo): android.view.inputmethod.InputConnection {
                            val original=request.createInputConnection(outAttributes)
                            if(editor!=null)editing=editor.input.begin(editor,original,outAttributes,{focusManager.clearFocus(force=true)}) {next.view.dispatchKeyEvent(it)}
                            return host.wrap(token, original, outAttributes)
                        }
                    })
                } finally {editing?.let {editor?.input?.end(it)};host.releaseEditor(next.view, token)}
            }
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}
