package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class TerminalDefaultsTest {
    @get:Rule val temporary = TemporaryFolder()
    private val root get() = temporary.root.resolve("root").apply { mkdirs() }
    private val home get() = temporary.root.resolve("home").apply { mkdirs() }
    private fun write(base: File, path: String, content: String) = base.resolve(path).apply {
        requireNotNull(parentFile).mkdirs()
        writeText(content)
    }

    @Test fun `fresh and existing environments register foot without rewriting on repeated preparation`() {
        TerminalDefaults.ensureInstalled(root, home)
        val system = root.resolve("etc/xdg/xfce4/helpers.rc")
        val user = home.resolve(".config/xfce4/helpers.rc")
        val helper = root.resolve("usr/local/share/xfce4/helpers/foot.desktop")
        assertTrue(system.readText().contains("TerminalEmulator=foot\n"))
        assertEquals(system.readText(), user.readText())
        assertTrue(helper.readText().contains("X-XFCE-Category=TerminalEmulator\n"))
        assertTrue(helper.readText().contains("X-XFCE-Binaries=foot;\n"))
        assertTrue(helper.readText().contains("X-XFCE-Commands=%B;\n"))
        val stamp = Files.getLastModifiedTime(user.toPath())
        TerminalDefaults.ensureInstalled(root, home)
        assertEquals(stamp, Files.getLastModifiedTime(user.toPath()))
    }

    @Test fun `system and user terminal choices including later edits remain authoritative`() {
        val system = write(root, "etc/xdg/xfce4/helpers.rc", "WebBrowser=firefox\nTerminalEmulator=xfce4-terminal\n")
        val user = write(home, ".config/xfce4/helpers.rc", "# preferred\nTerminalEmulator = kitty\n")
        val beforeSystem = system.readText()
        val beforeUser = user.readText()
        TerminalDefaults.ensureInstalled(root, home)
        assertEquals(beforeSystem, system.readText())
        assertEquals(beforeUser, user.readText())
        user.writeText("TerminalEmulator=tabby\n")
        TerminalDefaults.ensureInstalled(root, home)
        assertEquals("TerminalEmulator=tabby\n", user.readText())
    }

    @Test fun `unrelated preferences and named groups survive adding an ungrouped default`() {
        val user = write(home, ".config/xfce4/helpers.rc", "# TerminalEmulator=old\nWebBrowser=firefox\n[Other]\nValue=1\n")
        TerminalDefaults.ensureInstalled(root, home)
        assertEquals("# TerminalEmulator=old\nWebBrowser=firefox\nTerminalEmulator=foot\n[Other]\nValue=1\n", user.readText())
        val system = write(root, "etc/xdg/xfce4/helpers.rc", "WebBrowser=custom")
        TerminalDefaults.ensureInstalled(root, home)
        assertEquals("WebBrowser=custom\nTerminalEmulator=foot\n", system.readText())
    }

    @Test fun `an existing system terminal choice does not acquire an overriding home default`() {
        write(root, "etc/xdg/xfce4/helpers.rc", "TerminalEmulator=kitty\n")
        TerminalDefaults.ensureInstalled(root, home)
        assertFalse(home.resolve(".config/xfce4/helpers.rc").exists())
    }

    @Test fun `custom helper and explicit empty terminal preference are preserved`() {
        val helper = write(root, "usr/local/share/xfce4/helpers/foot.desktop", "# custom helper\n")
        val user = write(home, ".config/xfce4/helpers.rc", "TerminalEmulator=\n")
        TerminalDefaults.ensureInstalled(root, home)
        assertEquals("# custom helper\n", helper.readText())
        assertEquals("TerminalEmulator=\n", user.readText())
    }

    @Test fun `redirected configuration or helper directories cannot modify another tree`() {
        val outside = temporary.newFolder("outside").toPath()
        val config = home.resolve(".config").apply { mkdirs() }
        Files.createSymbolicLink(config.resolve("xfce4").toPath(), outside)
        assertTrue(runCatching { TerminalDefaults.ensureInstalled(root, home) }.isFailure)
        assertFalse(Files.exists(outside.resolve("helpers.rc")))
        Files.delete(config.resolve("xfce4").toPath())
        val helperDir = root.resolve("usr/local/share/xfce4/helpers")
        helperDir.deleteRecursively()
        Files.createSymbolicLink(helperDir.toPath(), outside)
        assertTrue(runCatching { TerminalDefaults.ensureInstalled(root, home) }.isFailure)
        assertFalse(Files.exists(outside.resolve("foot.desktop")))
    }

    @Test fun `linked and oversized preferences are rejected without overwriting their targets`() {
        val outside = temporary.newFile("outside.rc").apply { writeText("WebBrowser=custom\n") }
        val config = home.resolve(".config/xfce4").apply { mkdirs() }
        val user = config.resolve("helpers.rc")
        Files.createSymbolicLink(user.toPath(), outside.toPath())
        assertTrue(runCatching { TerminalDefaults.ensureInstalled(root, home) }.isFailure)
        assertEquals("WebBrowser=custom\n", outside.readText())
        Files.delete(user.toPath())
        user.writeText("#".repeat(65537))
        assertTrue(runCatching { TerminalDefaults.ensureInstalled(root, home) }.isFailure)
        assertEquals(65537L, user.length())
    }
}
