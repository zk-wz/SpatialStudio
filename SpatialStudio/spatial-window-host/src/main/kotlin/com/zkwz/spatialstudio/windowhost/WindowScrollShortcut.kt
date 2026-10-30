package com.zkwz.spatialstudio.windowhost

import android.content.Context

internal class WindowScrollShortcut(context: Context) : SideControlShortcut(context, "window-drag-scroll") {
    init { setScrollEnabled(false) }
    fun setScrollEnabled(enabled: Boolean) = setControlState(enabled, R.drawable.ic_window_drag_scroll, R.string.side_control_scroll_hint)
}
