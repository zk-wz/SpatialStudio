package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DesktopEntryParserTest {
    @Test fun `desktop environment exclusions preserve override identity`() {
        val base = "[Desktop Entry]\nType=Application\nName=Settings\nExec=viewer\n"
        assertTrue(DesktopEntryParser.parse("settings.desktop",base + "OnlyShowIn=XFCE;\n")!!.noDisplay)
        assertTrue(DesktopEntryParser.parse("settings.desktop",base + "NotShowIn=PICO;\n")!!.noDisplay)
        assertEquals(false,DesktopEntryParser.parse("settings.desktop",base + "OnlyShowIn=SpatialDesktop;\n")!!.noDisplay)
        assertEquals(false,DesktopEntryParser.parse("settings.desktop",base)!!.noDisplay)
    }

    @Test
    fun `parses localized name and argv`() {
        val text = """
            [Desktop Entry]
            Type=Application
            Name=Foot
            Name[zh_CN]=终端
            Exec=/usr/bin/foot --app-id=com.zkwz.spatialstudio.terminal
            Terminal=false
            Categories=System;TerminalEmulator;
        """.trimIndent()
        val e = DesktopEntryParser.parse("foot.desktop", text)!!
        assertEquals("终端", e.name)
        assertEquals(listOf("/usr/bin/foot", "--app-id=com.zkwz.spatialstudio.terminal"), e.argv)
        assertEquals(BackendPolicy.NATIVE_WAYLAND, e.backend)
    }

    @Test
    fun `terminal true wraps foot argv`() {
        val text = """
            [Desktop Entry]
            Type=Application
            Name=Top
            Exec=htop
            Terminal=true
        """.trimIndent()
        val e = DesktopEntryParser.parse("htop.desktop", text)!!
        assertEquals(listOf("/usr/bin/foot", "--", "htop"), e.argv)
        assertTrue(e.terminal)
    }

    @Test
    fun `rejects sh -c`() {
        val text = """
            [Desktop Entry]
            Type=Application
            Name=Evil
            Exec=/bin/sh -c "rm -rf /"
        """.trimIndent()
        assertNull(DesktopEntryParser.parse("evil.desktop", text))
        assertTrue(ExecParser.parse("/bin/sh -c rm").isFailure)
    }

    @Test
    fun `rejects pipes and redirects`() {
        assertTrue(ExecParser.parse("foot | cat").isFailure)
        assertTrue(ExecParser.parse("foot > /tmp/x").isFailure)
        assertTrue(ExecParser.parse("foot; reboot").isFailure)
        assertTrue(ExecParser.parse("foot `id`").isFailure)
    }

    @Test
    fun `rejects path traversal in Path and Exec`() {
        val text = """
            [Desktop Entry]
            Type=Application
            Name=X
            Exec=/usr/bin/../../../data/evil
        """.trimIndent()
        assertNull(DesktopEntryParser.parse("x.desktop", text))
        assertTrue(ExecParser.parse("/usr/bin/../../../data/evil").isFailure)
    }

    @Test
    fun `rejects overlong exec`() {
        val long = "foot " + "a".repeat(ExecParser.MAX_EXEC_CHARS)
        assertTrue(ExecParser.parse(long).isFailure)
    }

    @Test
    fun `quoted spaces survive`() {
        val r = ExecParser.parse("""/usr/bin/foot --title="My Term" """).getOrThrow()
        assertEquals(listOf("/usr/bin/foot", "--title=My Term"), r)
    }

    @Test
    fun `field codes are dropped not executed`() {
        val r = ExecParser.parse("/usr/bin/imv %f").getOrThrow()
        assertEquals(listOf("/usr/bin/imv"), r)
    }

    @Test
    fun `hidden entries parse as hidden`() {
        val text = """
            [Desktop Entry]
            Type=Application
            Name=Hidden
            Exec=/usr/bin/true
            Hidden=true
        """.trimIndent()
        val e = DesktopEntryParser.parse("h.desktop", text)!!
        assertTrue(e.hidden)
    }

    @Test
    fun `back behavior preserves whether the desktop declared a contract`() {
        val history = DesktopEntryParser.parse(
            "files.desktop",
            """
            [Desktop Entry]
            Type=Application
            Name=Files
            Exec=/usr/bin/files
            X-SpatialDesktop-BackBehavior=history-alt-left
            """.trimIndent(),
        )!!
        val plain = DesktopEntryParser.parse(
            "plain.desktop",
            """
            [Desktop Entry]
            Type=Application
            Name=Plain
            Exec=/usr/bin/plain
            """.trimIndent(),
        )!!

        assertEquals(BackBehavior.HISTORY_ALT_LEFT, history.backBehavior)
        assertEquals(null, plain.backBehavior)
    }
}
