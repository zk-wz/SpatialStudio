package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalView

/** An attachment owns its View subtree, but V2 ViewLink does NOT own its root Window. */
private class ModelAttachmentKeyboardBinding(private val scene: ImmersiveScene,private val view: View,
    private var receivesKeyboardInput: Boolean): AutoCloseable {
    private val host=generateSequence(view) {it.parent as? View}.firstOrNull {it is AbstractComposeView}?:view
    private var root: View?=null
    private var observer: ViewTreeObserver?=null
    private val layout=ViewTreeObserver.OnGlobalLayoutListener {apply()}
    private val attachment=object: View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {bind()}
        override fun onViewDetachedFromWindow(v: View) {unbind()}
    }
    fun attach() {
        view.addOnAttachStateChangeListener(attachment)
        if(view.isAttachedToWindow)bind()
    }
    fun update(receivesKeyboardInput: Boolean) {
        if(this.receivesKeyboardInput==receivesKeyboardInput)return
        this.receivesKeyboardInput=receivesKeyboardInput
        apply()
    }
    private fun bind() {
        unbind()
        root=view.rootView
        apply()
        // Shared-root V2 needs no layout observer: its subtree policy survives size/content changes.
        if(root!==scene.activity.window.decorView.rootView)
            observer=root?.viewTreeObserver?.also {it.addOnGlobalLayoutListener(layout)}
    }
    private fun apply() {
        val target=root?:return
        val hadFocus=host.hasFocus()
        // Block the whole SDK ComposeView, including AndroidView editors and Compose's focus owner.
        // Changing button focus properties alone cannot prevent native focus entering this subtree.
        (host as? ViewGroup)?.descendantFocusability=if(receivesKeyboardInput)ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
        host.isFocusableInTouchMode=receivesKeyboardInput
        host.isFocusable=receivesKeyboardInput
        if(!receivesKeyboardInput && hadFocus) {host.clearFocus();scene.focusHardwareKeyboard()}
        // V2 panels all reach the Stage DecorView here. Never change that shared Window's flags.
        if(target===scene.activity.window.decorView.rootView)return
        // Legacy panels have their own Window; only that independent root gets a Window policy.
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

/** Applied by the sole AttachmentPanel declaration adapter, independently of raster rendering. */
@Composable
internal fun ModelAttachmentKeyboard(scene: ImmersiveScene,receivesKeyboardInput: Boolean) {
    val view=LocalView.current
    val binding=remember(scene,view) {ModelAttachmentKeyboardBinding(scene,view,receivesKeyboardInput)}
    SideEffect {binding.update(receivesKeyboardInput)}
    DisposableEffect(binding) {
        binding.attach()
        onDispose {binding.close()}
    }
}
