package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.GuestTray
import com.zkwz.spatialstudio.runtime.api.GuestTrayItem
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** A minimized or parked window still has its own restore path. Only windowless tray owners belong here. */
class BackgroundApps(private val tray: GuestTray, private val registry: WindowContainerRegistry) {
    val items = combine(tray.items, registry.windows) { items, windows ->
        if (items.isEmpty()) emptyList() else items.filter { it.windowless(windows.values) }.distinctBy { it.pid }
    }.distinctUntilChanged()

    private fun GuestTrayItem.windowless(windows: Collection<WindowRecord>) = windows.none {
        it.contentSource == WindowContentSource.LINUX && it.state != WindowState.CLOSED && it.peerPid == pid
    }

    fun show(item: GuestTrayItem) {
        if (item.canShow && item.windowless(registry.windows.value.values)) tray.show(item)
    }

    fun quit(item: GuestTrayItem) {
        if (item.canQuit && item.windowless(registry.windows.value.values)) tray.quit(item)
    }

    /** Closing the last minimized window is an explicit app exit, not another close-to-tray request. */
    internal fun quitLastWindow(id: WindowId): Boolean {
        val windows = registry.windows.value
        val target = windows[id] ?: return false
        if (target.contentSource != WindowContentSource.LINUX || target.peerPid <= 0 || target.state != WindowState.OPEN) return false
        if (windows.values.any { it.windowId != id && it.contentSource == WindowContentSource.LINUX &&
                it.state != WindowState.CLOSED && it.peerPid == target.peerPid }) return false
        val item = tray.items.value.firstOrNull { it.pid == target.peerPid && it.canQuit } ?: return false
        return tray.quit(item)
    }
}
