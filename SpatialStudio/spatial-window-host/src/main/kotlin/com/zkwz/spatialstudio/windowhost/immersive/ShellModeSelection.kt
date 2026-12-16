package com.zkwz.spatialstudio.windowhost

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.zkwz.spatialstudio.runtime.api.WindowId

/** UI selection, independent of input focus and presentation residency. */
internal open class ShellWindowChecks {
    var selected by mutableStateOf<Set<WindowId>>(emptySet())
        protected set
    fun toggle(id: WindowId, checked: Boolean) {
        selected = if (checked) selected + id else selected - id
    }
    fun selectAll(candidates: Collection<WindowId>) { selected = candidates.toSet() }
    fun clear() { selected = emptySet() }
    fun remove(id: WindowId) { if (id in selected) selected = selected - id }
}

internal class ShellModeSelection : ShellWindowChecks() {
    data class Flow(val mode: ShellDesktopMode, val additive: Boolean)
    var flow by mutableStateOf<Flow?>(null)
        private set
    fun begin(mode: ShellDesktopMode, additive: Boolean, initial: Set<WindowId> = emptySet()) {
        selected = initial.toSet()
        flow = Flow(mode, additive)
    }
    /** Snapshot the checked IDs on click, in selection order, before finish clears the page. */
    fun confirmation(flow: Flow, candidates: List<WindowId>, desktop: ShellDesktopSnapshot): ShellDesktopCommand? {
        val ids = selected.filter(candidates.toHashSet()::contains)
        if (!flow.additive) return ShellDesktopCommand.SwitchMode(flow.mode, ids)
        if (ids.isEmpty()) return null
        return when (flow.mode) {
            ShellDesktopMode.TILED -> ShellDesktopCommand.Join(ids, ShellDestination.Workspace(desktop.activeRow))
            ShellDesktopMode.CANOPY -> ShellDesktopCommand.Join(ids, ShellDestination.Canopy())
            ShellDesktopMode.FOCUS -> desktop.activeTask?.let { ShellDesktopCommand.MergeTask(ids, it) }
                ?: ShellDesktopCommand.CreateTask(ids)
            ShellDesktopMode.FREEFORM -> null
        }
    }
    fun finish() { flow = null; clear() }
}
