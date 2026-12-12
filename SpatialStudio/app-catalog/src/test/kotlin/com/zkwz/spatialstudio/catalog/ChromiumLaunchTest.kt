package com.zkwz.spatialstudio.catalog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ChromiumLaunchTest {

    @get:Rule
    val tmp = TemporaryFolder()

    @Test
    fun `electron discovers the virtual capture PCM and respects explicit input devices`() {
        val dir = tmp.newFolder("app")
        File(dir, "chrome_100_percent.pak").createNewFile()
        val argv = listOf("/app/Desktop", "--use-angle=gles")
        val selected = "--alsa-input-device=custom"
        assertTrue(ChromiumLaunch.adjust(argv, tmp.root).contains("--alsa-input-device=default"))
        assertEquals(listOf(selected), ChromiumLaunch.adjust(argv + selected, tmp.root)
            .filter { it.startsWith("--alsa-input-device=") })
    }

    @Test
    fun `known chromium binary gets display configuration without sandbox bypass`() {
        val out = ChromiumLaunch.adjust(listOf("/usr/bin/chromium", "https://example.com"))
        assertTrue(out.contains("--ozone-platform=wayland"))
        assertFalse(out.contains("--no-sandbox"))
        assertTrue(out.contains("--use-gl=angle"))
        assertTrue(out.contains("--use-angle=vulkan"))
        assertTrue(out.contains("--disable-features=Vulkan"))
        assertFalse(out.contains("--disable-gpu-sandbox"))
        assertFalse(out.contains("--ignore-gpu-blocklist"))
        assertFalse(out.contains("--in-process-gpu"))
        assertFalse(out.contains("--disable-dev-shm-usage"))
        assertEquals("/usr/bin/chromium", out[0])
        assertEquals("https://example.com", out[1])
    }

    @Test
    fun `does not duplicate flags already present`() {
        val inArgv = listOf("/usr/bin/chromium", "--no-sandbox", "--ozone-platform=wayland")
        val out = ChromiumLaunch.adjust(inArgv)
        assertEquals(1, out.count { it == "--no-sandbox" })
        assertEquals(1, out.count { it == "--ozone-platform=wayland" })
        assertFalse(out.contains("--disable-gpu-sandbox"))
    }

    @Test
    fun `managed distro launcher config is the single flag source`() {
        val config = File(tmp.root, "etc/chromium-flags.conf").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("# SpatialStudio-managed Chromium flags.\n--use-gl=angle\n")
        }
        assertTrue(config.isFile)
        val argv = listOf("/usr/bin/chromium", "https://example.com")

        assertEquals(argv, ChromiumLaunch.adjust(argv, tmp.root))
    }

    @Test
    fun `direct chromium elf still receives argv flags`() {
        File(tmp.root, "etc/chromium-flags.conf").apply {
            requireNotNull(parentFile).mkdirs()
            writeText("# SpatialStudio-managed Chromium flags.\n--use-gl=angle\n")
        }
        val out = ChromiumLaunch.adjust(
            listOf("/usr/lib/chromium/chromium", "https://example.com"),
            tmp.root,
        )

        assertTrue(out.contains("--use-gl=angle"))
        assertFalse(out.contains("--no-sandbox"))
    }

    @Test
    fun `respects explicit ozone-platform x11`() {
        val out = ChromiumLaunch.adjust(
            listOf("/usr/bin/chromium", "--ozone-platform=x11"),
        )
        assertFalse(out.contains("--ozone-platform=wayland"))
        assertFalse(out.contains("--no-sandbox"))
    }

    @Test
    fun `preserves an explicit angle backend without appending another`() {
        val argv = listOf("electron", "--use-angle=gles")
        val out = ChromiumLaunch.adjust(argv)

        assertEquals(listOf("--use-angle=gles"), out.filter { it.startsWith("--use-angle=") })
    }

    @Test
    fun `foot wrap still injects into the inner command`() {
        val out = ChromiumLaunch.adjust(listOf("/usr/bin/foot", "--", "chromium"))
        assertEquals("/usr/bin/foot", out[0])
        assertEquals("--", out[1])
        assertEquals("chromium", out[2])
        assertFalse(out.contains("--no-sandbox"))
    }

    @Test
    fun `plain foot is left alone`() {
        val argv = listOf("/usr/bin/foot", "--app-id=x")
        assertEquals(argv, ChromiumLaunch.adjust(argv))
        assertFalse(ChromiumLaunch.looksLike(argv))
    }

    @Test
    fun `electron sibling chrome-sandbox is detected`() {
        val root = tmp.root
        val appDir = File(root, "opt/discord")
        appDir.mkdirs()
        File(appDir, "chrome-sandbox").writeText("")
        val argv = listOf("/opt/discord/Discord")
        assertTrue(ChromiumLaunch.looksLike(argv, root))
        assertFalse(ChromiumLaunch.adjust(argv, root).contains("--no-sandbox"))
    }

    @Test
    fun `unknown binary without markers is unchanged`() {
        val argv = listOf("/usr/bin/gimp")
        assertEquals(argv, ChromiumLaunch.adjust(argv, tmp.root))
    }
}
