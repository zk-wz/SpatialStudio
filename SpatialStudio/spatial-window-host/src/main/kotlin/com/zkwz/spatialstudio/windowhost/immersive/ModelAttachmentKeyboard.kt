package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.platform.LocalView
import com.zkwz.spatialstudio.runtime.api.WindowId

/** An attachment owns its View subtree, but V2 ViewLink does NOT own its root Window. */
private class ModelAttachmentKeyboardBinding(private val scene: ImmersiveScene,private val view: View,
    private var receivesKeyboardInput: Boolean, private var ownerActive: Boolean): AutoCloseable {
    private val host=generateSequence(view) {it.parent as? View}.firstOrNull {it is AbstractComposeView}?:view
    private var root: View?=null
    private val navigation=View.OnUnhandledKeyEventListener { _,event -> scene.attachmentNavigationKey(event) }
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
    fun update(receivesKeyboardInput: Boolean,ownerActive: Boolean) {
        if(this.receivesKeyboardInput==receivesKeyboardInput && this.ownerActive==ownerActive)return
        this.ownerActive=ownerActive
        this.receivesKeyboardInput=receivesKeyboardInput
        apply()
    }
    private fun bind() {
        unbind()
        root=view.rootView
        apply()
        // Shared-root V2 needs no layout observer: its subtree policy survives size/content changes.
        if(root!==scene.activity.window.decorView.rootView) {
            root?.addOnUnhandledKeyEventListener(navigation)
            observer=root?.viewTreeObserver?.also {it.addOnGlobalLayoutListener(layout)}
        }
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
        val flags=if(receivesKeyboardInput && ownerActive)params.flags and flag.inv()else params.flags or flag
        if(params.flags==flags)return
        params.flags=flags
        target.context.getSystemService(WindowManager::class.java).updateViewLayout(target,params)
    }
    private fun unbind() {
        if(observer!=null)root?.removeOnUnhandledKeyEventListener(navigation)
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
internal fun ModelAttachmentKeyboard(scene: ImmersiveScene,receivesKeyboardInput: Boolean,owner: WindowId?) {
    val view=LocalView.current
    val ownerActive=remember(scene,owner) {
        derivedStateOf(structuralEqualityPolicy()) {
            owner==null || scene.focused==owner || when(scene.shell.desktop.state.value.mode) {
                ShellDesktopMode.CANOPY, ShellDesktopMode.TILED -> false
                else -> true
            }
        }
    }.value
    val binding=remember(scene,view) {ModelAttachmentKeyboardBinding(scene,view,receivesKeyboardInput,ownerActive)}
    SideEffect {binding.update(receivesKeyboardInput,ownerActive)}
    DisposableEffect(binding) {
        binding.attach()
        onDispose {binding.close()}
    }
}
