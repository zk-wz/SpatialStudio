package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent

/** Selected modifiers are intentions, never held keys in the destination. */
internal data class ModelKeyboardModifiers(val armed: List<Int> = emptyList()) {
    fun contains(code: Int)=code in armed
    val shift get()=contains(KeyEvent.KEYCODE_SHIFT_LEFT) || contains(KeyEvent.KEYCODE_SHIFT_RIGHT)
    fun click(code: Int,canSend: Boolean=true): Pair<ModelKeyboardModifiers,List<ModelKeyboardStroke>> =
        if(contains(code)) {
            ModelKeyboardModifiers(armed-code) to if(canSend)chord(code,emptyList()) else emptyList()
        }
        else ModelKeyboardModifiers(armed+code) to emptyList()

    fun key(code: Int,shifted: Boolean=false,caps: Boolean=false): List<ModelKeyboardStroke> =
        chord(code,if(shifted && !shift)armed+KeyEvent.KEYCODE_SHIFT_LEFT else armed,caps)

    companion object {
        fun modifier(code: Int)=mask(code)!=0
        private fun mask(code: Int): Int=when(code) {
            KeyEvent.KEYCODE_SHIFT_LEFT -> KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
            KeyEvent.KEYCODE_SHIFT_RIGHT -> KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_RIGHT_ON
            KeyEvent.KEYCODE_CTRL_LEFT -> KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
            KeyEvent.KEYCODE_CTRL_RIGHT -> KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_RIGHT_ON
            KeyEvent.KEYCODE_ALT_LEFT -> KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
            KeyEvent.KEYCODE_ALT_RIGHT -> KeyEvent.META_ALT_ON or KeyEvent.META_ALT_RIGHT_ON
            KeyEvent.KEYCODE_META_LEFT -> KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
            KeyEvent.KEYCODE_META_RIGHT -> KeyEvent.META_META_ON or KeyEvent.META_META_RIGHT_ON
            else -> 0
        }
        private fun chord(code: Int,modifiers: List<Int>,caps: Boolean=false): List<ModelKeyboardStroke> = buildList {
            val down=mutableListOf<Int>()
            fun stroke(key: Int,pressed: Boolean) {
                if(pressed && modifier(key))down.add(key)
                if(!pressed)down.remove(key)
                val meta=down.fold(if(caps)KeyEvent.META_CAPS_LOCK_ON else 0) {bits,k -> bits or mask(k)}
                add(ModelKeyboardStroke(key,pressed,meta))
            }
            modifiers.forEach {stroke(it,true)}
            stroke(code,true);stroke(code,false)
            modifiers.asReversed().forEach {stroke(it,false)}
        }
    }
}
internal data class ModelKeyboardStroke(val code: Int,val pressed: Boolean,val meta: Int)
