package com.zkwz.spatialstudio.media

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaFileBrowserTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun `home is a starting location and only the namespace root has no parent`() {
        val files = temporary.newFolder("files")
        File(files, "linux/home").mkdirs()
        val browser = MediaFileBrowser(MediaSourceAccess(files, guestHomePath = "/home/Tester42"))
        assertEquals("/home", browser.parent(browser.homePath))
        assertEquals("/", browser.parent("/home"))
        assertNull(browser.parent("/"))
        assertEquals(listOf("home"), browser.list("/").map { it.name })
        assertEquals(listOf("Tester42"), browser.list("/home").map { it.name })
        assertEquals("/", browser.normalizePath("../../../.."))
        assertEquals("/home/Tester42/Videos", browser.normalizePath("~/Videos"))
    }

    @Test fun `shared paths and aliases select the same source without the previous browsing root`() {
        val files = temporary.newFolder("files")
        val home = File(files, "linux/home").apply { mkdirs() }
        val shared = temporary.newFolder("shared")
        val movie = File(shared, "中文 $; %f.mp4").apply { writeBytes(byteArrayOf(1)) }
        val sources = MediaSourceAccess(files, listOf(shared), guestHomePath = "/home/Tester42")
        val browser = MediaFileBrowser(sources)
        assertEquals(browser.homePath, browser.pathFor(home))
        assertEquals("/mnt/shared/${movie.name}", browser.pathFor(movie))
        for (path in listOf("/mnt/shared", "/sdcard", "/storage/self/primary", shared.path)) {
            val entry = browser.list(path).single()
            assertEquals(movie.name, entry.name)
            assertFalse(entry.directory)
            assertEquals(movie.canonicalFile, sources.resolve(checkNotNull(entry.selection).relativePath))
        }
        assertEquals("/mnt/shared", browser.normalizePath("../../mnt/shared", browser.homePath))
        assertTrue(browser.list("/").all { it.directory })
    }

    @Test fun `typed navigation retains hidden-file filtering and refuses symlinks and unavailable locations`() {
        val files = temporary.newFolder("files")
        val home = File(files, "linux/home").apply { mkdirs() }
        val shared = temporary.newFolder("shared")
        val outside = temporary.newFolder("outside")
        File(shared, "sub.srt").writeText("fixture")
        File(shared, ".hidden.mp4").writeBytes(byteArrayOf(1))
        val movie = File(outside, "secret.mp4").apply { writeBytes(byteArrayOf(1)) }
        Files.createSymbolicLink(File(home, "redirect").toPath(), outside.toPath())
        Files.createSymbolicLink(File(home, "redirect.mp4").toPath(), movie.toPath())
        val browser = MediaFileBrowser(MediaSourceAccess(files, listOf(shared), guestHomePath = "/home/Tester42"))
        assertTrue(browser.list(browser.homePath).isEmpty())
        assertTrue(browser.list("/sdcard").isEmpty())
        assertEquals(".hidden.mp4", browser.list("/sdcard", showHidden = true).single().name)
        assertEquals("sub.srt", browser.list("/sdcard", subtitles = true).single().name)
        for (path in listOf("/home/Tester42/redirect", "/mnt/shared/../outside", "/unavailable", "/data")) {
            assertThrows(IllegalArgumentException::class.java) { browser.list(path) }
        }
        assertThrows(IllegalArgumentException::class.java) { browser.normalizePath("\u0000") }
        assertThrows(IllegalArgumentException::class.java) { browser.normalizePath(" ") }
    }
}
