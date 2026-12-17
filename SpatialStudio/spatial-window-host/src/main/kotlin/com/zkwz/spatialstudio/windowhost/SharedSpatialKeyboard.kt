package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.view.KeyEvent
import android.widget.Toast
import androidx.compose.runtime.*
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.diagnostics.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/** A live application key endpoint or Host editor; never the keyboard's own native focus token. */
internal class SharedKeyboardTarget(val owner: WindowId,val available: ()->Boolean,
    val key: (KeyEvent)->Unit,val literal: (String)->Unit,
    val acquire: ()->Unit,val release: (WindowId?)->Unit,
    val literalAvailable: ()->Boolean = {true})

/** One current editor; old disposal cannot clear the replacement lease. */
internal class SharedKeyboardTargets {
    var current by mutableStateOf<SharedKeyboardTarget?>(null);private set
    fun select(next: SharedKeyboardTarget?) {
        if(current===next)return
        val old=current;current=next
        old?.release?.invoke(next?.owner);next?.acquire?.invoke()
    }
    fun focusWindow(owner: WindowId) {if(current?.owner!=owner)select(null)}
    fun forget(value: SharedKeyboardTarget) {if(current===value)select(null)}
    fun withKeyTarget(deliver: (SharedKeyboardTarget)->Unit) {
        val receiver=current?.takeIf {it.available()}?:return
        deliver(receiver)
    }
    fun key(event: KeyEvent) = withKeyTarget {it.key(event)}
    fun keys(events: List<KeyEvent>) = withKeyTarget {receiver ->events.forEach(receiver.key)}
    fun literal(text: String) {current?.takeIf {it.available() && it.literalAvailable()}?.literal?.invoke(text)}
}

/** Real detach is the only point that can admit a replacement keyboard window. */
internal class SharedKeyboardWindowState(private val route: MutableStateFlow<SharedKeyboardInputOverride> = MutableStateFlow(SharedKeyboardInputOverride())) {
    enum class Phase { CLOSED, OPENING, OPEN, CLOSING }
    enum class Effect { NONE, OPEN, CLOSE, REVEAL }
    var phase by mutableStateOf(Phase.CLOSED);private set
    val inputOverride=route.asStateFlow()
    var requested: Boolean
        get()=route.value.active
        private set(value) {route.value=route.value.copy(active=value)}
    fun selectLanguage(method: LinuxInputMethod) {route.value=route.value.copy(method=method)}
    var generation=0L;private set
    private var onscreen by mutableStateOf(false)
    private var revealing=false
    val expanded get()=phase==Phase.OPEN && requested && onscreen
    val retainsEditor get()=phase!=Phase.CLOSED
    fun show(): Effect {
        requested=true
        if(phase==Phase.OPEN && !onscreen && !revealing) {revealing=true;return Effect.REVEAL}
        if(phase!=Phase.CLOSED)return Effect.NONE
        generation++;phase=Phase.OPENING;return Effect.OPEN
    }
    fun hide(): Effect {
        requested=false
        if(phase!=Phase.OPEN)return Effect.NONE
        phase=Phase.CLOSING;return Effect.CLOSE
    }
    fun attached(value: Long): Effect {
        if(value!=generation || phase!=Phase.OPENING && phase!=Phase.OPEN)return Effect.NONE
        phase=Phase.OPEN;onscreen=true;revealing=false
        return if(requested)Effect.NONE else hide()
    }
    fun stopped(value: Long) {if(value==generation)onscreen=false}
    fun detached(value: Long,recreating: Boolean=false): Effect {
        if(value!=generation)return Effect.NONE
        onscreen=false;revealing=false
        if(recreating) {phase=Phase.OPENING;return Effect.NONE}
        val reopen=phase==Phase.CLOSING && requested
        phase=Phase.CLOSED;route.value=SharedKeyboardInputOverride()
        return if(reopen)show()else Effect.NONE
    }
    fun failed(effect: Effect) {
        if(effect==Effect.REVEAL)revealing=false
        if(effect==Effect.OPEN) {phase=Phase.CLOSED;requested=false}
        else if(effect==Effect.CLOSE) {phase=Phase.OPEN;requested=true}
    }
}

/** Application-injected singleton: one native window and one current editor lease. */
internal class SharedKeyboardController(private val context: Context,private val host: SpatialWindowHost,route: MutableStateFlow<SharedKeyboardInputOverride>) {
    val window=SharedKeyboardWindowState(route)
    private val provider=context.applicationContext as SpatialWindowHostProvider
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main.immediate)
    private val targets=SharedKeyboardTargets()
    private val target get()=targets.current
    private var activity: SharedKeyboardActivity?=null
    private var allowed=false
    private var configuredMode: LinuxKeyboardMode?=null
    private var chinese by mutableStateOf(true)
    private var deliveringHardware=false
    private var closeAfterHardware=false
    private val keys=lazy {SpatialKeyboardInput(context.applicationContext,
        enabled={window.expanded && target?.available?.invoke()==true},chineseState={chinese},
        deliverKey=targets::key,
        deliverLiteral=targets::literal,
        changeLanguage={
            val method=if(chinese)LinuxInputMethod.ENGLISH else LinuxInputMethod.BUILTIN
            if(configuredMode==LinuxKeyboardMode.BUILTIN)provider.selectSharedInputMethod(method)else window.selectLanguage(method)
        },
        dismiss=::close,canSelectModifiers={window.expanded},deliverKeys=targets::keys)}
    val input get()=keys.value
    val expanded get()=window.expanded
    init {
        scope.launch {combine(provider.selectedLinuxInputMethod,window.inputOverride) {selected,override ->override.inputMethod(selected)}.collect {chinese=it==LinuxInputMethod.BUILTIN}}
        scope.launch {
            provider.linuxKeyboardMode.collect {mode ->
                if(configuredMode!=null && configuredMode!=mode)close()
                configuredMode=mode
            }
        }
        scope.launch {
            host.workspace.state.collect {space ->
                allowed=space.mode==WorkspaceMode.SHARED && !space.switching
                if(!allowed) {close();select(null)}
            }
        }
    }
    /** True only when this call acquired a new keyboard target. */
    fun select(next: SharedKeyboardTarget?): Boolean {
        if(target===next)return false
        if(target!=null && keys.isInitialized())keys.value.clearModifiers()
        targets.select(next)
        return next!=null
    }
    fun focusWindow(owner: WindowId) {if(target?.owner!=owner)select(null)}
    fun forget(value: SharedKeyboardTarget) {if(target===value)select(null)}
    fun serves(value: SharedKeyboardTarget?)=value!=null && target===value && window.retainsEditor
    fun hasInputWindowFocus(value: SharedKeyboardTarget?)=serves(value) && activity?.hasWindowFocus()==true
    fun physical(value: SharedKeyboardTarget?) {
        if(value!=null && target===value) {
            if(deliveringHardware)closeAfterHardware=true else close()
        }
    }
    fun hardware(event: KeyEvent): Boolean {
        if(!physicalKeyboardPress(KeyEvent.ACTION_DOWN,event.keyCode,event.source,event.device?.isVirtual,event.flags))return false
        deliveringHardware=true
        try {targets.key(event)} finally {
            deliveringHardware=false
            if(closeAfterHardware) {closeAfterHardware=false;close()}
        }
        return true
    }
    fun open() {
        val space=host.workspace.state.value
        if(allowed && space.mode==WorkspaceMode.SHARED && !space.switching)perform(window.show())
    }
    fun close() {
        val restore=focusReturnTarget()
        if(keys.isInitialized())keys.value.reset()
        perform(window.hide(),restore)
    }
    fun bind(value: SharedKeyboardActivity,generation: Long): Boolean {
        if(generation!=window.generation || window.phase==SharedKeyboardWindowState.Phase.CLOSED)return false
        if(activity!=null && activity!==value && activity?.isDestroyed!=true)return false
        activity?.takeIf {it!==value}?.releaseRetirementObserver()
        activity=value;return true
    }
    fun started(value: SharedKeyboardActivity,generation: Long) {
        if(activity!==value)return
        val effect=window.attached(generation)
        if(window.expanded)StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,Events.CONTAINER_OPENED,result="attached",
            fields=mapOf("container" to WindowContainerSpecs.SHARED_KEYBOARD.containerName,"generation" to generation.toString()))
        perform(effect)
    }
    fun stopped(value: SharedKeyboardActivity,generation: Long) {if(activity===value)window.stopped(generation)}
    fun retired(value: SharedKeyboardActivity,generation: Long,recreating: Boolean) {
        if(activity!==value)return
        activity=null
        if(!recreating && keys.isInitialized())keys.value.reset()
        StructuredLog.event(LogLevel.INFO,Component.WINDOW_HOST,Events.CONTAINER_CLOSED,result="detached",
            fields=mapOf("container" to WindowContainerSpecs.SHARED_KEYBOARD.containerName,"generation" to generation.toString(),"recreating" to recreating.toString()))
        perform(window.detached(generation,recreating))
    }
    private fun focusReturnTarget(): WindowId? {
        val space=host.workspace.state.value
        return target?.takeIf {activity?.hasWindowFocus()==true && it.available() &&
            space.mode==WorkspaceMode.SHARED && !space.switching}?.owner
    }
    private fun perform(effect: SharedKeyboardWindowState.Effect,returnFocus: WindowId?=null) {
        if(effect==SharedKeyboardWindowState.Effect.NONE)return
        try {
            if(effect==SharedKeyboardWindowState.Effect.OPEN || effect==SharedKeyboardWindowState.Effect.REVEAL)host.openSharedKeyboardWindow(window.generation)
            else {
                val restore=returnFocus?:focusReturnTarget()
                host.closeSharedKeyboardWindow()
                restore?.let(host::restoreWindow)
            }
        } catch(error: Exception) {
            window.failed(effect)
            StructuredLog.event(LogLevel.ERROR,Component.WINDOW_HOST,if(effect==SharedKeyboardWindowState.Effect.CLOSE)Events.CONTAINER_CLOSE_REQUEST else Events.CONTAINER_OPEN_REQUEST,result="failed",
                fields=mapOf("operation" to "shared-keyboard-${effect.name.lowercase()}","exception" to error.javaClass.simpleName))
            Toast.makeText(context,R.string.shared_keyboard_window_failed,Toast.LENGTH_SHORT).show()
        }
    }
}
