package com.zkwz.spatialstudio.windowhost

/** Android key codes with only the four semantic modifiers; left/right variants share a binding. */
data class ScreenshotShortcut(val keyCode: Int, val modifiers: Int = 0) {
    val wireValue get() = "$keyCode:$modifiers"
    fun matches(code: Int, mods: Int) = keyCode == code && modifiers == mods
    companion object {
        const val SHIFT = 1
        const val CTRL = 2
        const val ALT = 4
        const val META = 8
        fun parse(value: String): ScreenshotShortcut? {
            val parts = value.split(':')
            if (parts.size != 2) return null
            val key = parts[0].toIntOrNull() ?: return null
            val mods = parts[1].toIntOrNull() ?: return null
            return if (key in 1..304 && key !in modifierKeys && mods in 0..15 && key !in listOf(3, 4, 26, 27, 187)) ScreenshotShortcut(key, mods) else null
        }
        val modifierKeys = setOf(57, 58, 59, 60, 113, 114, 117, 118, 119)
    }
}

enum class ScreenshotShortcutAction { CAPTURE, PIN, CLOSE_ALL }

data class ScreenshotPreferences(
    val enabled: Boolean = true,
    val capture: ScreenshotShortcut? = ScreenshotShortcut(131),
    val pin: ScreenshotShortcut? = ScreenshotShortcut(133),
    val closeAll: ScreenshotShortcut? = ScreenshotShortcut(133, ScreenshotShortcut.SHIFT),
) {
    fun shortcut(action: ScreenshotShortcutAction) = when (action) {
        ScreenshotShortcutAction.CAPTURE -> capture
        ScreenshotShortcutAction.PIN -> pin
        ScreenshotShortcutAction.CLOSE_ALL -> closeAll
    }
    fun withShortcut(action: ScreenshotShortcutAction, value: ScreenshotShortcut?) = when (action) {
        ScreenshotShortcutAction.CAPTURE -> copy(capture = value)
        ScreenshotShortcutAction.PIN -> copy(pin = value)
        ScreenshotShortcutAction.CLOSE_ALL -> copy(closeAll = value)
    }
    fun action(keyCode: Int, modifiers: Int, allowCapture: Boolean = true): ScreenshotShortcutAction? = if (!enabled) null else
        ScreenshotShortcutAction.entries.firstOrNull { (allowCapture || it != ScreenshotShortcutAction.CAPTURE) && shortcut(it)?.matches(keyCode, modifiers) == true }
    fun hasConflicts(): Boolean = listOfNotNull(capture, pin, closeAll).let { it.distinct().size != it.size }
}

/** Shared by content windows: the up edge may arrive in a newly opened pin. */
internal class ScreenshotShortcutPresses {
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
