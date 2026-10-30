package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.view.KeyEvent

fun screenshotShortcutFromEvent(event: KeyEvent): ScreenshotShortcut? {
    val modifiers = (if (event.isShiftPressed) ScreenshotShortcut.SHIFT else 0) or
        (if (event.isCtrlPressed) ScreenshotShortcut.CTRL else 0) or
        (if (event.isAltPressed) ScreenshotShortcut.ALT else 0) or
        (if (event.isMetaPressed) ScreenshotShortcut.META else 0)
    return ScreenshotShortcut.parse("${event.keyCode}:$modifiers")
}

fun screenshotShortcutLabel(shortcut: ScreenshotShortcut?): String {
    if (shortcut == null) return "—"
    return buildList {
        if (shortcut.modifiers and ScreenshotShortcut.CTRL != 0) add("Ctrl")
        if (shortcut.modifiers and ScreenshotShortcut.ALT != 0) add("Alt")
        if (shortcut.modifiers and ScreenshotShortcut.SHIFT != 0) add("Shift")
        if (shortcut.modifiers and ScreenshotShortcut.META != 0) add("Meta")
        add(KeyEvent.keyCodeToString(shortcut.keyCode).removePrefix("KEYCODE_"))
    }.joinToString(" + ")
}

/** One binding owns both edges, even if the preference changes before key-up. */
internal class ScreenshotShortcutKeys(private val activity: Activity, private val capture: (() -> Unit)? = null, private val pin: () -> Boolean = { false }) {
    fun key(event: KeyEvent): Boolean {
        val provider = activity.applicationContext as? SpatialWindowHostProvider ?: return false
        val pressed = provider.windowHost.screenshotShortcutPresses
        if (pressed.consumeExisting(event.keyCode, event.downTime, event.action == KeyEvent.ACTION_UP, event.repeatCount > 0)) return true
        if (provider.windowHost.recordingScreenshotShortcut || event.action != KeyEvent.ACTION_DOWN) return false
        val chord = screenshotShortcutFromEvent(event) ?: return false
        val action = provider.screenshotPreferences.action(chord.keyCode, chord.modifiers, allowCapture = capture != null) ?: return false
        pressed.claim(event.keyCode, event.downTime)
        if (event.repeatCount == 0) when (action) {
            ScreenshotShortcutAction.CAPTURE -> capture?.invoke()
            ScreenshotShortcutAction.PIN -> if (!pin()) provider.windowHost.pinClipboard(activity)
            ScreenshotShortcutAction.CLOSE_ALL -> provider.windowHost.closeAllScreenshotPins()
        }
        return true
    }
}
