package com.zkwz.spatialstudio.windowhost

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class ScreenshotSaveBrowserTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun selectedHomeAndSharedFoldersResolveToTheirActualDirectories() {
        val home = temporary.newFolder("home"); val shared = temporary.newFolder("shared")
        File(home,"Pictures").mkdir(); File(shared,"Download").mkdir()
        val browser = ScreenshotSaveBrowser(home,listOf(shared))
        assertEquals(File(home,"Pictures/自定义名称.png"),browser.target("~/Pictures","自定义名称"))
        assertEquals(File(shared,"Download/image.PNG"),browser.target("/mnt/shared/Download","image.PNG"))
    }
    @Test fun traversalAndSymlinkOutsideTheAuthorizedRootsCannotBecomeSaveTargets() {
        val home = temporary.newFolder("home"); val shared = temporary.newFolder("shared"); val outside = temporary.newFolder("outside")
        Files.createSymbolicLink(File(home,"link").toPath(),outside.toPath())
        val browser = ScreenshotSaveBrowser(home,listOf(shared))
        assertThrows(IllegalArgumentException::class.java) { browser.target("~/link","image") }
        assertThrows(IllegalArgumentException::class.java) { browser.target("~/../outside","image") }
        assertFalse(browser.list("~").any { it.name == "link" })
    }
    @Test fun aFilenameCannotChooseAnotherDirectoryOrReplaceASymlink() {
        val home = temporary.newFolder("home"); val shared = temporary.newFolder("shared")
        val file = File(home,"original.png").apply { writeText("original") }
        Files.createSymbolicLink(File(home,"link.png").toPath(),file.toPath())
        val browser = ScreenshotSaveBrowser(home,listOf(shared))
        for (name in listOf("../other.png","/other.png","a/b","a\\b","..","")) {
            assertThrows(IllegalArgumentException::class.java) { browser.target("~",name) }
        }
        assertThrows(IllegalArgumentException::class.java) { browser.target("~","link.png") }
        assertEquals("original",file.readText())
    }
    @Test fun clipboardCopySurvivesPinClosureAndGuestBufferReuse() {
        val pin = temporary.newFile("pin.png")
        val clipboard = File(temporary.root, "copy.png")
        val pixels = java.util.Base64.getDecoder().decode(
            "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=")
        pin.writeBytes(pixels)
        val guest = copyScreenshotPin(pin, clipboard)
        assertArrayEquals(pixels, guest)
        assertFalse(Files.isSameFile(pin.toPath(), clipboard.toPath()))
        assertTrue(pin.delete())
        guest.fill(0)
        assertArrayEquals(pixels, clipboard.readBytes())
    }
    @Test fun emptyOrOversizedPinCannotPublishAClipboardFile() {
        val pin = temporary.newFile("pin.png")
        val clipboard = File(temporary.root, "copy.png")
        for (size in listOf(0L, WindowScreenshot.MAX_PNG_BYTES + 1L)) {
            java.io.RandomAccessFile(pin, "rw").use { it.setLength(size) }
            assertThrows(IllegalStateException::class.java) { copyScreenshotPin(pin, clipboard) }
            assertFalse(clipboard.exists())
        }
    }
    @Test fun selectingAnExistingRegularPngDoesNotModifyIt() {
        val home = temporary.newFolder("home"); val shared = temporary.newFolder("shared")
        val file = File(home,"existing.png").apply { writeBytes(byteArrayOf(1,2,3)) }
        val browser = ScreenshotSaveBrowser(home,listOf(shared))
        assertEquals(file,browser.target("~","existing.png"))
        assertArrayEquals(byteArrayOf(1,2,3),file.readBytes())
    }
}
