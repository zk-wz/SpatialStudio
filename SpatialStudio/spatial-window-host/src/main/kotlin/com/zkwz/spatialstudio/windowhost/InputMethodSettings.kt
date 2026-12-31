package com.zkwz.spatialstudio.windowhost

enum class LinuxInputMethod(val wireValue: String) { SYSTEM("system"), BUILTIN("builtin"), ENGLISH("english") }

data class BuiltinInputMethod(val id: String, val name: String, val engine: String)

object InputMethodSettings {
    val DEFAULT_SHARED_KEYBOARD = LinuxKeyboardMode.BUILTIN
    val DEFAULT_SHARED_METHOD = LinuxInputMethod.BUILTIN
    const val DEFAULT_IMMERSIVE_KEYBOARD_ENTRY_VISIBLE = true
    const val DEFAULT_BUILTIN = "fcitx5:pinyin"
    const val DEFAULT_SCALE = 100
    val pinyin = BuiltinInputMethod(DEFAULT_BUILTIN, "Fcitx5 拼音", "pinyin")
    fun effectiveMethod(keyboard: LinuxKeyboardMode, requested: LinuxInputMethod, fullSpace: Boolean = false): LinuxInputMethod = when {
        fullSpace -> if(requested==LinuxInputMethod.SYSTEM)LinuxInputMethod.BUILTIN else requested
        keyboard == LinuxKeyboardMode.STANDARD -> LinuxInputMethod.SYSTEM
        keyboard.ownsShortcut && requested == LinuxInputMethod.SYSTEM -> LinuxInputMethod.BUILTIN
        else -> requested
    }
    fun isAllowed(keyboard: LinuxKeyboardMode, method: LinuxInputMethod, fullSpace: Boolean = false) = effectiveMethod(keyboard, method, fullSpace) == method
    fun validId(id: String) = id.matches(Regex("fcitx5:[A-Za-z0-9_-]{1,80}"))
    fun validScale(value: Int) = value in 50..200 && value % 10 == 0
}
