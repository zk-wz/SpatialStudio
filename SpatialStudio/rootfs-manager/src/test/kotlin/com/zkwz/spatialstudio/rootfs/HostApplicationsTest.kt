package com.zkwz.spatialstudio.rootfs

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class HostApplicationsTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun `registration supplies a real launcher and complete standard MIME metadata`() {
        val root = temporary.newFolder()
        HostApplications.ensureInstalled(root)
        val apps = File(root, HostApplications.DATA_DIRECTORY.removePrefix("/") + "/applications")
        val desktop = File(apps, "spatialstudio-player.desktop").readText()
        val names = desktop.lineSequence().filter { it.startsWith("Name=") || it.startsWith("Name[") }.toSet()
        assertEquals(setOf("Name=Spatial Studio Player", "Name[zh]=空间工作台播放器"), names)
        assertTrue(desktop.contains("Exec=/usr/local/bin/spatial-host-open com.zkwz.spatialstudio.player %f\n"))
        assertFalse(desktop.contains("sh -c"))
        assertEquals("/sbin/guest-init", Files.readSymbolicLink(File(root,"usr/local/bin/spatial-host-open").toPath()).toString())
        val cache = File(apps, "mimeinfo.cache").readText()
        for (mime in desktop.lineSequence().first { it.startsWith("MimeType=") }.removePrefix("MimeType=").split(';').filter { it.isNotBlank() }) {
            assertTrue(cache.contains("$mime=spatialstudio-player.desktop;\n"))
        }
        val custom = File(root, "home/user/.config/mimeapps.list").apply { parentFile.mkdirs(); writeText("user defaults") }
        HostApplications.ensureInstalled(root)
        assertEquals("user defaults", custom.readText())
    }
    @Test fun `redirected metadata directory and unknown executable are rejected`() {
        val root = temporary.newFolder(); val other = temporary.newFolder()
        File(root, "usr/local/share/spatialstudio").mkdirs()
        Files.createSymbolicLink(File(root,"usr/local/share/spatialstudio/host-apps").toPath(), other.toPath())
        assertThrows(IllegalArgumentException::class.java) { HostApplications.ensureInstalled(root) }
        assertTrue(other.list()!!.isEmpty())
        val second = temporary.newFolder(); File(second,"usr/local/bin").mkdirs()
        File(second,"usr/local/bin/spatial-host-open").writeText("user executable")
        assertThrows(IllegalArgumentException::class.java) { HostApplications.ensureInstalled(second) }
    }
    @Test fun `normal MIME cache regeneration does not invalidate environment startup`() {
        val root=temporary.newFolder()
        HostApplications.ensureInstalled(root)
        val cache=File(root,HostApplications.DATA_DIRECTORY.removePrefix("/")+"/applications/mimeinfo.cache")
        cache.writeText(cache.readText().removePrefix("# SpatialStudio-managed\n"))
        HostApplications.ensureInstalled(root)
        assertTrue(cache.readText().contains("video/mp4=spatialstudio-player.desktop;"))
    }
}
