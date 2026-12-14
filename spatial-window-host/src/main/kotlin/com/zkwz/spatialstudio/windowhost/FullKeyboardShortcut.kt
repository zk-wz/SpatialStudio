package com.zkwz.spatialstudio.windowhost

import android.content.Context

/** Keyboard state comes from the actual IME connection/visibility, never a show request. */
internal class FullKeyboardShortcut(context: Context) : SideControlShortcut(context, "full-keyboard-shortcut") {
    var touchBounds: android.graphics.Rect? = null
    var presentation: String = "sidebar"
    var expanded: Boolean = false
        private set
    init { setExpanded(false) }
    fun setExpanded(value: Boolean) {
        expanded = value
        isEnabled = true
        isClickable = true
        setControlState(value, R.drawable.ic_full_keyboard,
            if (value) R.string.side_control_keyboard_close_hint else R.string.side_control_keyboard_hint)
    }
}
