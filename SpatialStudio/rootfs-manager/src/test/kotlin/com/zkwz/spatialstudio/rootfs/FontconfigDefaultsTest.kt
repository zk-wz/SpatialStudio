package com.zkwz.spatialstudio.rootfs

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FontconfigDefaultsTest {
    private lateinit var root: File
    private fun path(name: String) = File(root, name).toPath()

    @Before fun setUp() {
        root = Files.createTempDirectory("fontconfig-test").toFile()
        for (directory in listOf("etc/fonts/conf.d", "usr/share/fontconfig/conf.default", "usr/share/fontconfig/conf.avail")) {
            File(root, directory).mkdirs()
        }
        for (name in listOf("48-spacing.conf", "60-latin.conf")) {
            File(root, "usr/share/fontconfig/conf.avail/$name").writeText("<fontconfig/>")
            Files.createSymbolicLink(path("usr/share/fontconfig/conf.default/$name"), File("../conf.avail/$name").toPath())
        }
    }

    @After fun tearDown() { root.deleteRecursively() }

    @Test fun `legacy overlay gains standard guest links and completes once`() {
        FontconfigDefaults.ensureInstalled(root)
        assertEquals("/usr/share/fontconfig/conf.default/48-spacing.conf", Files.readSymbolicLink(path("etc/fonts/conf.d/48-spacing.conf")).toString())
        assertEquals("1\n", File(root, FontconfigDefaults.MARKER).readText())
        // Once adopted, later intentional disabling must survive session restarts.
        Files.delete(path("etc/fonts/conf.d/48-spacing.conf"))
        FontconfigDefaults.ensureInstalled(root)
        assertFalse(Files.exists(path("etc/fonts/conf.d/48-spacing.conf"), java.nio.file.LinkOption.NOFOLLOW_LINKS))
    }

    @Test fun `custom rules and intentional disabled links are preserved`() {
        File(root, "etc/fonts/conf.d/48-spacing.conf").writeText("custom")
        Files.createSymbolicLink(path("etc/fonts/conf.d/60-latin.conf"), File("/dev/null").toPath())
        FontconfigDefaults.ensureInstalled(root)
        assertEquals("custom", File(root, "etc/fonts/conf.d/48-spacing.conf").readText())
        assertEquals("/dev/null", Files.readSymbolicLink(path("etc/fonts/conf.d/60-latin.conf")).toString())
    }

    @Test fun `interrupted adoption resumes without replacing existing guest links`() {
        val link = path("etc/fonts/conf.d/48-spacing.conf")
        Files.createSymbolicLink(link, File("/usr/share/fontconfig/conf.default/48-spacing.conf").toPath())
        FontconfigDefaults.ensureInstalled(root)
        assertTrue(Files.isSymbolicLink(path("etc/fonts/conf.d/60-latin.conf")))
        assertEquals("/usr/share/fontconfig/conf.default/48-spacing.conf", Files.readSymbolicLink(link).toString())
    }

    @Test fun `missing source fails before any rule or marker is written`() {
        Files.delete(path("usr/share/fontconfig/conf.avail/60-latin.conf"))
        assertThrows(IllegalArgumentException::class.java) { FontconfigDefaults.ensureInstalled(root) }
        assertFalse(File(root, FontconfigDefaults.MARKER).exists())
        assertEquals(0, File(root, "etc/fonts/conf.d").list()!!.size)
    }

    @Test fun `source links cannot escape into the host filesystem`() {
        Files.delete(path("usr/share/fontconfig/conf.default/60-latin.conf"))
        Files.createSymbolicLink(path("usr/share/fontconfig/conf.default/60-latin.conf"), File("/etc/passwd").toPath())
        assertThrows(IllegalArgumentException::class.java) { FontconfigDefaults.ensureInstalled(root) }
        assertFalse(File(root, FontconfigDefaults.MARKER).exists())
        assertEquals(0, File(root, "etc/fonts/conf.d").list()!!.size)
    }

    @Test fun `redirected configuration directory is rejected`() {
        Files.delete(path("etc/fonts/conf.d"))
        Files.createSymbolicLink(path("etc/fonts/conf.d"), File("/tmp").toPath())
        assertThrows(IllegalArgumentException::class.java) { FontconfigDefaults.ensureInstalled(root) }
        assertFalse(File(root, FontconfigDefaults.MARKER).exists())
    }

    @Test fun `marker cannot redirect a read or bypass provisioning`() {
        Files.createSymbolicLink(path(FontconfigDefaults.MARKER), File("/dev/null").toPath())
        assertThrows(IllegalArgumentException::class.java) { FontconfigDefaults.ensureInstalled(root) }
    }

    @Test fun `guest absolute default source is interpreted inside rootfs`() {
        Files.delete(path("usr/share/fontconfig/conf.default/60-latin.conf"))
        Files.createSymbolicLink(path("usr/share/fontconfig/conf.default/60-latin.conf"), File("/usr/share/fontconfig/conf.avail/60-latin.conf").toPath())
        FontconfigDefaults.ensureInstalled(root)
        assertTrue(File(root, FontconfigDefaults.MARKER).isFile)
    }
}
