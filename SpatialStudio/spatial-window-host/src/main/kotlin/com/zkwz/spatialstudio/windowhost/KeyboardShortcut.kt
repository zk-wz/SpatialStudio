package com.zkwz.spatialstudio.windowhost

import android.view.KeyEvent

/** Android key codes with only the four semantic modifiers; left/right variants share a binding. */
data class KeyboardShortcut(val keyCode: Int, val modifiers: Int = 0) {
    val wireValue get() = "$keyCode:$modifiers"
    fun matches(code: Int, mods: Int) = keyCode == code && modifiers == mods
    companion object {
        const val SHIFT = 1
        const val CTRL = 2
        const val ALT = 4
        const val META = 8
        fun parse(value: String): KeyboardShortcut? {
            val parts = value.split(':')
            if (parts.size != 2) return null
            val key = parts[0].toIntOrNull() ?: return null
            val mods = parts[1].toIntOrNull() ?: return null
            return of(key,mods)
        }
        val modifierKeys = setOf(57, 58, 59, 60, 113, 114, 117, 118, 119)
        internal fun of(key: Int,mods: Int): KeyboardShortcut? =
            if(key in 1..304 && key !in modifierKeys && mods in 0..15 && key!=3 && key!=4 && key!=26 && key!=27 && key!=187)
                KeyboardShortcut(key,mods) else null
    }
}

internal val KeyEvent.shortcutModifiers: Int
    get() = (if(isShiftPressed)KeyboardShortcut.SHIFT else 0) or
        (if(isCtrlPressed)KeyboardShortcut.CTRL else 0) or
        (if(isAltPressed)KeyboardShortcut.ALT else 0) or
        (if(isMetaPressed)KeyboardShortcut.META else 0)

fun keyboardShortcutFromEvent(event: KeyEvent): KeyboardShortcut? = KeyboardShortcut.of(event.keyCode,event.shortcutModifiers)

fun keyboardShortcutLabel(shortcut: KeyboardShortcut?): String {
    if (shortcut == null) return "—"
    return buildList {
        if (shortcut.modifiers and KeyboardShortcut.CTRL != 0) add("Ctrl")
        if (shortcut.modifiers and KeyboardShortcut.ALT != 0) add("Alt")
        if (shortcut.modifiers and KeyboardShortcut.SHIFT != 0) add("Shift")
        if (shortcut.modifiers and KeyboardShortcut.META != 0) add("Meta")
        add(KeyEvent.keyCodeToString(shortcut.keyCode).removePrefix("KEYCODE_"))
    }.joinToString(" + ")
}

/** Shared by content windows: the up edge may arrive in a newly opened pin. */
internal class KeyboardShortcutPresses {
    private val downs = mutableMapOf<Int, Long>()
    fun consumeExisting(key: Int, downTime: Long, up: Boolean, repeat: Boolean): Boolean {
        val previous = downs[key] ?: return false
        if (up) { downs.remove(key); return true }
        if (repeat || previous == downTime) return true
        downs.remove(key) // A fresh press recovers a release lost outside this process.
        return false
    }
    fun claim(key: Int, downTime: Long) { downs[key] = downTime }
}
