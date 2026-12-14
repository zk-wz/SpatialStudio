package com.zkwz.spatialstudio.windowhost

import android.content.Context
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import androidx.compose.runtime.*

/** One keyboard layout, modifier and event generator shared by Stage and Shared attachments. */
internal class SpatialKeyboardInput(context: Context,private val enabled: ()->Boolean,
    private val chineseState: ()->Boolean,private val deliverKey: (KeyEvent)->Unit,
    private val deliverLiteral: (String)->Unit,private val changeLanguage: ()->Unit,
    private val dismiss: ()->Unit,
    private val canSelectModifiers: ()->Boolean=enabled,
    private val deliverKeys: (List<KeyEvent>)->Unit={events ->events.forEach(deliverKey)}): AutoCloseable {
    private val preferences=context.getSharedPreferences("immersive-keyboard",android.content.Context.MODE_PRIVATE)
    var full by mutableStateOf(preferences.getBoolean("full-layout",false));private set
    private var modifiers by mutableStateOf(ModelKeyboardModifiers())
    val shift get()=modifiers.shift
    var capsLock by mutableStateOf(false);private set
    var scrollLock by mutableStateOf(false);private set
    val sounds=ModelKeyboardSounds(context)
    private val layoutListener=android.content.SharedPreferences.OnSharedPreferenceChangeListener {_,key ->
        if(key=="full-layout") {
            val next=preferences.getBoolean("full-layout",false)
            if(full!=next) {full=next;reset()}
        }
    }
    init {preferences.registerOnSharedPreferenceChangeListener(layoutListener)}

    fun armed(code: Int)=modifiers.contains(code)
    fun toggleLayout() {
        full=!full;preferences.edit().putBoolean("full-layout",full).apply()
        modifiers=ModelKeyboardModifiers();letters()
    }
    var symbols by mutableStateOf(false);private set
    var emoji by mutableStateOf(false);private set
    val chinese get()=chineseState()
    fun dismiss()=dismiss.invoke()
    fun clearModifiers() {modifiers=ModelKeyboardModifiers()}
    fun reset() {clearModifiers();letters()}
    fun toggleShift() {modifier(KeyEvent.KEYCODE_SHIFT_LEFT)}
    fun modifier(code: Int) {
        if(!canSelectModifiers())return
        val (next,strokes)=modifiers.click(code,canSend=enabled())
        modifiers=next
        send(strokes)
    }
    fun toggleSymbols() {symbols=!symbols;modifiers=ModelKeyboardModifiers()}
    fun toggleEmoji() {emoji=!emoji}
    fun letters() {emoji=false;symbols=false}
    fun switchLanguage() {if(enabled())changeLanguage()}
    fun commitLiteral(text: String) {if(enabled())deliverLiteral(text)}
    fun type(code: Int,shifted: Boolean=false) {
        if(!enabled())return
        if(code==KeyEvent.KEYCODE_CAPS_LOCK)capsLock=!capsLock
        if(code==KeyEvent.KEYCODE_SCROLL_LOCK)scrollLock=!scrollLock
        val strokes=modifiers.key(code,shifted,capsLock)
        modifiers=ModelKeyboardModifiers()
        send(strokes)
    }
    private fun send(strokes: List<ModelKeyboardStroke>) {
        val now=SystemClock.uptimeMillis()
        val events=strokes.map {stroke ->
            KeyEvent(now,now,if(stroke.pressed)KeyEvent.ACTION_DOWN else KeyEvent.ACTION_UP,stroke.code,0,stroke.meta,
                KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_SOFT_KEYBOARD,InputDevice.SOURCE_KEYBOARD)
        }
        if(events.isNotEmpty())deliverKeys(events)
    }
    override fun close() {preferences.unregisterOnSharedPreferenceChangeListener(layoutListener);sounds.close()}
}
