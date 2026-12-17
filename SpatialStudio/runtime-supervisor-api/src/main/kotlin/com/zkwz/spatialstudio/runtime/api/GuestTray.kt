package com.zkwz.spatialstudio.runtime.api

import kotlinx.coroutines.flow.StateFlow

/** Only the observer's opaque id is actionable. The bus-reported PID correlates windows, never signals a process. */
data class GuestTrayItem(
    val id: String, val pid: Int, val name: String, val identifier: String,
    val canShow: Boolean, val canQuit: Boolean,
)

interface GuestTray {
    val items: StateFlow<List<GuestTrayItem>>
    fun show(item: GuestTrayItem)
    fun quit(item: GuestTrayItem): Boolean
}
