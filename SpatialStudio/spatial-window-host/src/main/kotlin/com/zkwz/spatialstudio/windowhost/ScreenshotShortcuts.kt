package com.zkwz.spatialstudio.windowhost

enum class ScreenshotShortcutAction { CAPTURE, PIN, CLOSE_ALL }

data class ScreenshotPreferences(
    val enabled: Boolean = true,
    val capture: KeyboardShortcut? = KeyboardShortcut(131),
    val pin: KeyboardShortcut? = KeyboardShortcut(133),
    val closeAll: KeyboardShortcut? = KeyboardShortcut(133, KeyboardShortcut.SHIFT),
) {
    fun shortcut(action: ScreenshotShortcutAction) = when (action) {
        ScreenshotShortcutAction.CAPTURE -> capture
        ScreenshotShortcutAction.PIN -> pin
        ScreenshotShortcutAction.CLOSE_ALL -> closeAll
    }
    fun withShortcut(action: ScreenshotShortcutAction, value: KeyboardShortcut?) = when (action) {
        ScreenshotShortcutAction.CAPTURE -> copy(capture = value)
        ScreenshotShortcutAction.PIN -> copy(pin = value)
        ScreenshotShortcutAction.CLOSE_ALL -> copy(closeAll = value)
    }
    fun action(keyCode: Int, modifiers: Int, allowCapture: Boolean = true): ScreenshotShortcutAction? = if (!enabled) null else
        ScreenshotShortcutAction.entries.firstOrNull { (allowCapture || it != ScreenshotShortcutAction.CAPTURE) && shortcut(it)?.matches(keyCode, modifiers) == true }
    fun hasConflicts(): Boolean = listOfNotNull(capture, pin, closeAll).let { it.distinct().size != it.size }
}
