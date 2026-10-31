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
    val interceptor = remember(host, full) {
        PlatformTextInputInterceptor { request, next ->
            if (host == null || !full) next.startInputMethod(request)
            else {
                val token = host.begin(next.view)
                try {
                    next.startInputMethod(object : PlatformTextInputMethodRequest {
                        override fun createInputConnection(outAttributes: EditorInfo) =
                            host.wrap(token, request.createInputConnection(outAttributes), outAttributes)
                    })
                } finally { host.releaseEditor(next.view, token) }
            }
        }
    }
    InterceptPlatformTextInput(interceptor, content)
}
