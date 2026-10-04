package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.WindowId
import org.junit.Assert.*
import org.junit.Test

class WindowLabelTest {
    private fun record(name: String?, title: String?) = WindowRecord(WindowId("window"),
        WindowContentSource.LINUX, "linux", "tag", "main", WindowState.OPEN, null,
        title = title, applicationName = name)

    @Test fun labelsDistinguishDocumentsAndRemoveControlCharacters() {
        assertEquals("Editor · Document A", record("Editor", "Document A").displayLabel())
        assertEquals("Editor · Document B", record("Editor", "Document B").displayLabel())
        assertEquals("Editor", record("Editor", "editor").displayLabel())
        assertEquals("自编译应用", record(null, "自编译\n应用\u202e").displayLabel())
        assertEquals("Linux 应用", record(null, " ").displayLabel())
        assertEquals(120, record("Editor", "a".repeat(200)).displayLabel().length)
    }

    @Test fun staleResolutionAndCloseNeverResurrectOrRenameAWindow() {
        val id = WindowId("window")
        val registry = WindowContainerRegistry()
        registry.onOpenRequested(id, WindowContentSource.LINUX, "linux", "tag", "main")
        registry.updateAppId(id, "editor")
        registry.updateTitle(id, "A")
        registry.updatePeerPid(id, 12)
        registry.updateApplicationName(id, "editor", "A", 12, "Editor", "desktop-app-id")
        registry.updateTitle(id, "B")
        registry.updateApplicationName(id, "editor", "A", 12, "Wrong", "process")
        assertEquals("Editor · B", registry.windows.value.getValue(id).displayLabel())
        registry.onContainerClosed(id)
        registry.updateApplicationName(id, "editor", "B", 12, "Wrong", "process")
        assertTrue(registry.windows.value.isEmpty())
    }
}
