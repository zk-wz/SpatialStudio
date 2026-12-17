package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.runtime.api.LaunchId
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.supervisor.GuestApplicationName
import com.zkwz.spatialstudio.supervisor.GuestProcess
import com.zkwz.spatialstudio.windowhost.WindowContainerRegistry
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import org.junit.Assert.*
import org.junit.Test

class WindowNameControllerTest {
    private val registry = WindowContainerRegistry()
    private val reads = mutableListOf<Int>()
    private var birth = "100"
    private val updates = WindowNameController.Updates(registry) { pid ->
        reads.add(pid)
        WindowNameController.ProcessName(birth, "peer-$pid")
    }

    private fun open(id: WindowId, pid: Int) {
        registry.onOpenRequested(id, WindowContentSource.LINUX, "linux", "tag", "main")
        registry.updatePeerPid(id, pid)
    }

    private fun refresh() = updates.apply(registry.windows.value, emptyList(), emptyMap(), emptyList())
    private fun name(id: WindowId) = registry.windows.value.getValue(id).applicationName

    @Test fun titleChangesOnlyReadTheAffectedPeerAndVisibilityDoesNotClearNames() {
        val ids = (1..4).map { WindowId("window-$it") }
        ids.forEachIndexed { i, id -> open(id, 10 + i) }
        refresh()
        assertEquals(listOf(10, 11, 12, 13), reads)
        reads.clear()
        for (id in ids) {
            registry.updateVisibility(id, 2)
            refresh()
            registry.updateVisibility(id, 1)
            refresh()
        }
        assertTrue(reads.isEmpty())
        registry.updateTitle(ids[1], "Document")
        refresh()
        registry.onContainerClosed(ids[2])
        refresh()
        assertEquals(listOf(11), reads)
        assertNull(name(ids[1]))
        assertEquals("peer-13", name(ids[3]))
    }

    @Test fun launchUpdatesRefreshNamesButReusedPidCannotRenameTheOldWindow() {
        val old = WindowId("old")
        open(old, 10)
        refresh()
        val launch = LaunchId("launch")
        val guests = listOf(GuestProcess(launch, 10, emptyList()))
        val names = mapOf(launch to GuestApplicationName("editor", "Editor"))
        updates.apply(registry.windows.value, emptyList(), names, guests)
        assertEquals("Editor", name(old))
        birth = "101"
        val renamed = mapOf(launch to GuestApplicationName("other", "Other"))
        updates.apply(registry.windows.value, emptyList(), renamed, guests)
        assertNull(name(old))
        val fresh = WindowId("fresh")
        open(fresh, 10)
        updates.apply(registry.windows.value, emptyList(), renamed, guests)
        assertEquals("Other", name(fresh))
        assertNull(name(old))
        updates.apply(registry.windows.value, emptyList(), renamed, emptyList())
        assertEquals("peer-10", name(fresh))
    }

    @Test fun stalePeerResultCannotReplaceAChangedTitleOrReopenAClosedWindow() {
        val id = WindowId("late")
        open(id, 12)
        val original = registry.windows.value
        registry.updateTitle(id, "Document")
        updates.apply(original, emptyList(), emptyMap(), emptyList())
        assertNull(name(id))
        refresh()
        registry.onContainerClosed(id)
        updates.apply(original, emptyList(), emptyMap(), emptyList())
        assertFalse(registry.windows.value.containsKey(id))
    }
}
