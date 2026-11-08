package com.zkwz.spatialstudio.windowhost

import android.app.Activity
import android.view.KeyEvent

/** One binding owns both edges, even if the preference changes before key-up. */
internal class ScreenshotShortcutKeys(private val activity: Activity, private val capture: (() -> Unit)? = null, private val pin: () -> Boolean = { false }) {
    fun key(event: KeyEvent): Boolean {
        val provider = activity.applicationContext as? SpatialWindowHostProvider ?: return false
        val pressed = provider.windowHost.screenshotShortcutPresses
        if (pressed.consumeExisting(event.keyCode, event.downTime, event.action == KeyEvent.ACTION_UP, event.repeatCount > 0)) return true
        if (provider.windowHost.recordingShortcut || event.action != KeyEvent.ACTION_DOWN) return false
        val chord = keyboardShortcutFromEvent(event) ?: return false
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
