package com.zkwz.spatialstudio.windowhost

import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import com.zkwz.spatialstudio.runtime.api.WindowId

/** A one-pixel Android editor is focus-only: no Stage attachment or ray-hit surface is created. */
internal class ModelImeEndpoint(private val activity: ComponentActivity, private val scene: ImmersiveScene) : AutoCloseable {
    private var id: WindowId?=null
    private var editor: LinuxImeView?=null
    private var mode=LinuxKeyboardMode.HIDDEN
    private var method=LinuxInputMethod.SYSTEM
    private var softOnClick=false
    fun configure(mode: LinuxKeyboardMode,method: LinuxInputMethod,softOnClick: Boolean) {
        this.mode=mode;this.method=method;this.softOnClick=softOnClick
        editor?.let {it.setSoftKeyboardOnClick(softOnClick);it.setInputMethodMode(method);it.setKeyboardMode(mode)}
    }
    fun focus(target: WindowId?) {
        if(id==target)return
        close();id=target
        if(target==null)return
        fun live()=id==target && scene.focused==target
        val view=LinuxImeView(activity,object: LinuxImeSink {
            override fun imePreedit(text: String,cursorBegin: Int,cursorEnd: Int) {if(live())scene.sink.imePreedit(text,cursorBegin,cursorEnd)}
            override fun imeCommit(text: String) {if(live())scene.sink.imeCommit(text)}
            override fun imeCommitFinal(text: String) {if(live())scene.sink.imeCommitDirect(text)}
            override fun imeDelete(before: Int,after: Int) {if(live())scene.sink.imeDelete(before,after)}
            override fun imeKey(scanCode: Int,pressed: Boolean): Boolean {
                if(!live())return false
                scene.sink.onKey(target,scanCode,pressed,android.os.SystemClock.uptimeMillis());return true
            }
        },target.raw)
        editor=view
        view.appManaged=true
        activity.findViewById<FrameLayout>(android.R.id.content).addView(view,ViewGroup.LayoutParams(1,1))
        configure(mode,method,softOnClick)
        scene.sink.attachIme(target,view)
    }
    fun offer() {editor?.offerImeIfActive()}
    fun openKeyboard() {editor?.openFullKeyboard()}
    fun owns(view: View?)=view!=null && view===editor
    fun active(window: WindowId)=id==window && editor?.inputActive==true
    fun cursor(window: WindowId,geometry: ModelGeometry)=if(id==window)editor?.candidateCursorIn(geometry.widthPx,geometry.heightPx)else null
    override fun close() {
        val current=editor
        if(current!=null) {id?.let {scene.sink.detachIme(it,current)};current.disposeEditor();(current.parent as? ViewGroup)?.removeView(current)}
        editor=null;id=null
    }
}
