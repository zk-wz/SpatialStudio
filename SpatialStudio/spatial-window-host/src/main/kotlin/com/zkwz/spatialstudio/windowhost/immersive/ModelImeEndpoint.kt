package com.zkwz.spatialstudio.windowhost

import android.graphics.RectF
import android.view.KeyEvent
import androidx.compose.runtime.*
import com.zkwz.spatialstudio.runtime.api.WindowId

/** Guest editing metadata; the Stage keyboard no longer owns an Android system-IME endpoint. */
internal class ModelImeEndpoint(private val scene: ImmersiveScene) : LinuxImeTarget, AutoCloseable {
    private var id: WindowId?=null
    private var active by mutableStateOf(false)
    private var geometry by mutableStateOf<ImeCursorGeometry?>(null)
    private var mode by mutableStateOf(LinuxKeyboardMode.HIDDEN)
    private var epoch by mutableLongStateOf(0L)
    private var physicalEpoch by mutableStateOf<Long?>(null)
    fun configure(mode: LinuxKeyboardMode) {if(this.mode!=mode)physicalEpoch=null;this.mode=mode}
    fun focus(target: WindowId?) {
        if(id==target)return
        id?.let {scene.sink.detachIme(it,this)}
        id=target;active=false;geometry=null;physicalEpoch=null;epoch++
        target?.let {scene.sink.attachIme(it,this)}
    }
    override fun onImeEnable(purpose: Int,hint: Int) {if(!active){active=true;epoch++;physicalEpoch=null;id?.let(scene.keyboard::editorActivated)}}
    override fun onImeDisable() {active=false;geometry=null;epoch++;physicalEpoch=null}
    override fun onImeCursor(x: Int,y: Int,width: Int,height: Int,bufferWidth: Int,bufferHeight: Int) {
        if(active)geometry=ImeCursorGeometry(x,y,width,height,bufferWidth,bufferHeight)
    }
    fun offer() {physicalEpoch=null;epoch++;if(active)id?.let(scene.keyboard::editorActivated)}
    fun observePhysicalKey(event: KeyEvent) {
        if(mode.showsShortcut && active && event.action==KeyEvent.ACTION_DOWN &&
            event.keyCode!=KeyEvent.KEYCODE_BACK && !LinuxKeycodes.isSystemKey(event.keyCode) &&
            event.isFromSource(android.view.InputDevice.SOURCE_KEYBOARD) && event.device?.isVirtual==false &&
            event.flags and KeyEvent.FLAG_SOFT_KEYBOARD==0)physicalEpoch=epoch
    }
    fun keyboardControl(window: WindowId): CursorKeyboardControl? {
        val generation=epoch
        if(id!=window || scene.focused!=window || !scene.presentationReady || !mode.showsShortcut || !active ||
            scene.keyboard.visible || physicalEpoch==epoch)return null
        return CursorKeyboardControl(open={if(id==window && epoch==generation)scene.keyboard.open()},
            attach={},detach={},editorEpoch=generation)
    }
    fun active(window: WindowId)=id==window && active
    fun cursor(window: WindowId,size: ModelGeometry): RectF? = if(id==window && active)
        geometry?.inView(size.widthPx,size.heightPx)?.let {RectF(it[0],it[1],it[2],it[3])}else null
    override fun close() {id?.let {scene.sink.detachIme(it,this)};id=null;active=false;geometry=null;epoch++;physicalEpoch=null}
}
