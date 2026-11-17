package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView

/** Keyboard focus belongs to an editor's native window; pointer interaction stays independent. */
private class ModelAttachmentKeyboardBinding(private val view: View,private val receivesKeyboardInput: Boolean): AutoCloseable {
    private var root: View?=null
    private var observer: ViewTreeObserver?=null
    private val layout=ViewTreeObserver.OnGlobalLayoutListener {apply()}
    private val attachment=object: View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {bind()}
        override fun onViewDetachedFromWindow(v: View) {unbind()}
    }
    init {
        view.addOnAttachStateChangeListener(attachment)
        if(view.isAttachedToWindow)bind()
    }
    private fun bind() {
        unbind()
        root=view.rootView
        observer=root?.viewTreeObserver?.also {it.addOnGlobalLayoutListener(layout)}
        apply()
    }
    private fun apply() {
        val target=root?:return
        // Attachment content may compose before the SDK has installed its native layout params.
        val params=target.layoutParams as? WindowManager.LayoutParams?:return
        val flag=WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
        val flags=if(receivesKeyboardInput)params.flags and flag.inv()else params.flags or flag
        if(params.flags==flags)return
        params.flags=flags
        target.context.getSystemService(WindowManager::class.java).updateViewLayout(target,params)
    }
    private fun unbind() {
        observer?.takeIf {it.isAlive}?.removeOnGlobalLayoutListener(layout)
        observer=null;root=null
    }
    override fun close() {
        view.removeOnAttachStateChangeListener(attachment);unbind()
        // The attachment owns this policy until retirement; disposal must not re-enable a closing
        // popup. A reused SDK host receives the next model's policy on its own attachment.
    }
}

/** Called only inside SDK AttachmentPanel content, never against the Stage Activity root. */
@Composable
internal fun ModelAttachmentKeyboard(receivesKeyboardInput: Boolean) {
    val view=LocalView.current
    DisposableEffect(view,receivesKeyboardInput) {
        val binding=ModelAttachmentKeyboardBinding(view,receivesKeyboardInput)
        onDispose {binding.close()}
    }
}
