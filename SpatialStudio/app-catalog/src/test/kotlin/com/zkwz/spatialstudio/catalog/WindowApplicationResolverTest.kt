package com.zkwz.spatialstudio.catalog

import org.junit.Assert.*
import org.junit.Test

class WindowApplicationResolverTest {
    private fun entry(id: String, name: String, exec: String, extra: String = "") =
        DesktopEntryParser.parse("$id.desktop", "[Desktop Entry]\nType=Application\nName=$name\nExec=$exec\n$extra")!!

    @Test fun selfInstalledAndNoDisplayWindowsUseDesktopNames() {
        val entries = listOf(entry("org.example.Editor", "我的编辑器", "/usr/local/bin/editor", "NoDisplay=true"))
        assertEquals("我的编辑器", WindowApplicationResolver.resolve("org.example.Editor", null, entries, null).name)
        assertEquals("我的编辑器", WindowApplicationResolver.resolve("org.example.Editor.desktop", null, entries, null).name)
        assertEquals("我的编辑器", WindowApplicationResolver.resolve("unknown", "editor", entries, null).name)
    }

    @Test fun terminalChildGuiDoesNotInheritTerminalIdentity() {
        val entries = listOf(entry("org.example.Editor", "Editor", "editor"))
        val terminal = WindowLaunchName("terminal", "终端", true)
        assertEquals("Editor", WindowApplicationResolver.resolve("org.example.Editor", "editor", entries, terminal).name)
        assertNull(WindowApplicationResolver.resolve("unknown", "custom-gui", entries, terminal).name)
        assertEquals("Vim", WindowApplicationResolver.resolve("foot", "foot", entries, WindowLaunchName("vim", "Vim", true)).name)
    }

    @Test fun ambiguousExecutablesNeverPickAnArbitraryApplication() {
        val entries = listOf(entry("writer", "Writer", "soffice"), entry("calc", "Calc", "soffice"))
        assertNull(WindowApplicationResolver.resolve("unknown", "soffice", entries, null).name)
        assertNull(WindowApplicationResolver.resolve("writer", "soffice", entries.map { it.copy(hidden = true) }, null).name)
    }
}
