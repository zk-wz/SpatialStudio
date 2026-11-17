package com.zkwz.spatialstudio.windowhost

/** Transient manual keyboard route; persisted keyboard/input-method choices remain untouched. */
data class SharedKeyboardInputOverride(val active: Boolean=false,val method: LinuxInputMethod?=null) {
    fun inputMethod(selected: LinuxInputMethod): LinuxInputMethod = if(!active)selected
        else method?:if(selected==LinuxInputMethod.SYSTEM)LinuxInputMethod.BUILTIN else selected
    fun transport(selected: LinuxKeyboardMode): LinuxKeyboardMode =
        if(active && (selected==LinuxKeyboardMode.STANDARD || selected==LinuxKeyboardMode.FULL))LinuxKeyboardMode.HIDDEN else selected
}
