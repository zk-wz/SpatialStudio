package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** Stage-owned shortcut receiver stays available without a selected business window or editor. */
internal class ModelHardwareKeyboardView(context: Context,private val scene: ImmersiveScene): View(context) {
    init {
        isFocusable=false;isFocusableInTouchMode=false;isClickable=false;alpha=0f
        importantForAccessibility=IMPORTANT_FOR_ACCESSIBILITY_NO
        setWillNotDraw(true)
    }
    fun claimInputFocus() {
        isFocusable=true;isFocusableInTouchMode=true;requestFocus()
    }
    fun releaseInputFocus() {
        clearFocus();isFocusable=false;isFocusableInTouchMode=false
    }
    override fun onCheckIsTextEditor()=false
    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection?=null
    override fun onAttachedToWindow() {
        super.onAttachedToWindow();scene.hardwareKeyboardView=this;scene.focusHardwareKeyboard()
    }
    override fun onDetachedFromWindow() {
        if(scene.hardwareKeyboardView===this)scene.hardwareKeyboardView=null
        super.onDetachedFromWindow()
    }
    override fun onFocusChanged(gainFocus: Boolean,direction: Int,previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus,direction,previouslyFocusedRect)
        scene.hardwareFocusObserved(gainFocus)
    }
    private fun route(event: KeyEvent): Boolean {
        if(event.keyCode==KeyEvent.KEYCODE_BACK || LinuxKeycodes.isSystemKey(event.keyCode))return false
        scene.hardwareKeyObserved(event.action)
        return scene.dispatchKeyboardEvent(event)
    }
    override fun onKeyPreIme(keyCode: Int,event: KeyEvent)=route(event) || super.onKeyPreIme(keyCode,event)
    override fun dispatchKeyEvent(event: KeyEvent)=route(event) || super.dispatchKeyEvent(event)
}

@Composable
internal fun ModelHardwareKeyboard(scene: ImmersiveScene) {
    AndroidView(factory={ModelHardwareKeyboardView(it,scene)},modifier=Modifier.size(1.dp))
}
