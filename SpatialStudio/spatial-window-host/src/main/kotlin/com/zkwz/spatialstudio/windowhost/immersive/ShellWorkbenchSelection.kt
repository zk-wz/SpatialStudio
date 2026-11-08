package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.runtime.api.WindowId

/** UI selection, independent of input focus and presentation residency. */
internal class ShellWorkbenchSelection {
    var selected by mutableStateOf<Set<WindowId>>(emptySet())
        private set
    fun toggle(id: WindowId, checked: Boolean) {
        selected = if (checked) selected + id else selected - id
    }
    fun clear() { selected = emptySet() }
    fun remove(id: WindowId) { if (id in selected) selected = selected - id }
}
