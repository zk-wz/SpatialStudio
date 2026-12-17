package com.zkwz.spatialstudio.windowhost

import com.zkwz.spatialstudio.runtime.api.GuestTray
import com.zkwz.spatialstudio.runtime.api.GuestTrayItem
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class BackgroundAppsTest {
    private val editor = GuestTrayItem("session:1", 24, "Editor", "editor", true, true)
    private val other = editor.copy(id = "session:2", pid = 25)
    private val requests = mutableListOf<String>()
    private val tray = object : GuestTray {
        override val items = MutableStateFlow(listOf(editor, other))
        override fun show(item: GuestTrayItem) { requests.add("show:${item.id}") }
        override fun quit(item: GuestTrayItem) = requests.add("quit:${item.id}")
    }
    private val registry = WindowContainerRegistry()
    private val apps = BackgroundApps(tray, registry)

    private fun open(name: String): WindowId = WindowId(name).also { id ->
        registry.onOpenRequested(id, WindowContentSource.LINUX, name, name, "")
        registry.updatePeerPid(id, editor.pid)
        registry.onContainerOpened(id)
    }

    @Test fun `only the last minimized window can exit its own tray process`() = runTest {
        val first = open("one")
        val second = open("two")
        assertEquals(listOf(other), apps.items.first())
        assertFalse(apps.quitLastWindow(first))
        registry.onCloseRequested(second)
        assertFalse(apps.quitLastWindow(first))
        registry.onContainerClosed(second)
        assertFalse(apps.quitLastWindow(second))
        assertTrue(apps.quitLastWindow(first))
        assertEquals(listOf("quit:session:1"), requests)
    }

    @Test fun `an old background card cannot close a reopened window or another process with the same title`() = runTest {
        val id = open("first")
        registry.onContainerClosed(id)
        assertEquals(listOf(editor, other), apps.items.first())
        apps.show(editor)
        val restored = open("restored")
        apps.quit(editor)
        apps.show(editor)
        tray.items.value = listOf(editor.copy(canQuit = false), other)
        assertFalse(apps.quitLastWindow(restored))
        tray.items.value = listOf(other)
        assertFalse(apps.quitLastWindow(restored))
        assertEquals(listOf("show:session:1"), requests)
    }
}
