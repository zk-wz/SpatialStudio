package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.runtime.api.WindowId

/** UI selection, independent of input focus and presentation residency. */
internal class ShellModeSelection {
    data class Flow(val mode: ShellDesktopMode, val additive: Boolean)
    var flow by mutableStateOf<Flow?>(null)
        private set
    var selected by mutableStateOf<Set<WindowId>>(emptySet())
        private set
    fun toggle(id: WindowId, checked: Boolean) {
        selected = if (checked) selected + id else selected - id
    }
    fun selectAll(candidates: Collection<WindowId>) { selected = candidates.toSet() }
    fun clear() { selected = emptySet() }
    fun remove(id: WindowId) { if (id in selected) selected = selected - id }
    fun begin(mode: ShellDesktopMode, additive: Boolean, initial: Set<WindowId> = emptySet()) {
        selected = initial.toSet()
        flow = Flow(mode, additive)
    }
    fun finish() { flow = null; clear() }
}
