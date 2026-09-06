package com.zkwz.spatialstudio.media

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLibraryTest {
    @Test
    fun scanOnlyReturnsSupportedRegularFilesInsideHome() {
        val files = Files.createTempDirectory("media-library").toFile()
        val home = File(files, "linux/home").apply { mkdirs() }
        File(home, "clip.mp4").writeBytes(byteArrayOf(1, 2, 3))
        File(home, "ignore.txt").writeText("no")
        File(home, "nested").mkdirs()
        File(home, "nested/movie.MKV").writeBytes(byteArrayOf(4))

        val items = MediaLibrary(files, home).scan()

        assertEquals(listOf("clip.mp4", "movie.MKV"), items.map { it.displayName })
        assertTrue(items.all { it.appFilesRelativePath.startsWith("linux/home/") })
        assertFalse(items.any { it.appFilesRelativePath.contains("ignore.txt") })
    }

    @Test
    fun stableIdIsDeterministicAndPathSensitive() {
        val first = MediaLibrary.stableId("linux/home/a.mp4")
        assertEquals(first, MediaLibrary.stableId("linux/home/a.mp4"))
        assertFalse(first == MediaLibrary.stableId("linux/home/b.mp4"))
        assertEquals(24, first.length)
    }

    @Test(expected = IllegalArgumentException::class)
    fun mediaRootOutsideAppFilesIsRejected() {
        val files = Files.createTempDirectory("media-files").toFile()
        val outside = Files.createTempDirectory("media-outside").toFile()
        MediaLibrary(files, outside)
    }

    @Test
    fun protocolVersionAndControlBoundsRemainExplicit() {
        assertEquals(2, MediaBridgeProtocol.VERSION)
        assertEquals(42L, (MediaCommand.SeekTo(42L)).positionMs)
        assertEquals(0.5f, (MediaCommand.SetVolume(0.5f)).volume)
        assertEquals(1.5f, (MediaCommand.SetSpeed(1.5f)).speed)
    }
}
