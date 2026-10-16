package com.zkwz.spatialstudio.media

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class MediaBrowserTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun hiddenFilesAndFoldersRequireExplicitOptIn() {
        val files = temporary.newFolder("files")
        val home = File(files, "linux/home").apply { mkdirs() }
        File(home, ".private").mkdir()
        File(home, ".movie.mp4").writeBytes(byteArrayOf(0))
        File(home, ".movie.srt").writeText("subtitle")
        File(home, "visible.mp4").writeBytes(byteArrayOf(0))
        val browser = MediaBrowser(files, home)
        assertEquals(listOf("visible.mp4"), browser.list(browser.rootPath).map { it.name })
        assertEquals(listOf(".private", ".movie.mp4", "visible.mp4"), browser.list(browser.rootPath, showHidden = true).map { it.name })
        assertEquals(listOf(".private", ".movie.srt"), browser.list(browser.rootPath, subtitles = true, showHidden = true).map { it.name })
    }

    @Test fun foldersAndVideoFilesAreSeparatedFromSubtitlesAndMatchingIsDeterministic() {
        val files = temporary.newFolder("files")
        val home = File(files, "linux/home").apply { mkdirs() }
        val movie = File(home, "Movie.MP4").apply { writeBytes(byteArrayOf(0)) }
        File(home, "nested").mkdir()
        File(home, "Movie.srt").writeText("subtitle")
        File(home, "Movie.ass").writeText("subtitle")
        File(home, "alternative with a long name.srt").writeText("subtitle")
        File(home, "private.txt").writeText("not listed")
        val browser = MediaBrowser(files, home)
        assertEquals(listOf("nested", "Movie.MP4"), browser.list(browser.rootPath).map { it.name })
        assertEquals(listOf("alternative with a long name.srt", "Movie.ass", "Movie.srt"), browser.siblingSubtitles(movie).map { it.name })
        assertEquals("Movie.srt", browser.matchingSubtitle(movie)?.name)
        assertEquals(1, browser.list(browser.rootPath, limit = 1).size)
    }

    @Test fun symlinkFilesAndFoldersCannotEscapeOrExposeUnlistedSources() {
        val files = temporary.newFolder("files")
        val home = File(files, "linux/home").apply { mkdirs() }
        val outside = temporary.newFolder("outside")
        val secret = File(outside, "secret.mp4").apply { writeBytes(byteArrayOf(0)) }
        Files.createSymbolicLink(File(home, "escaped.mp4").toPath(), secret.toPath())
        Files.createSymbolicLink(File(home, "linked").toPath(), outside.toPath())
        val browser = MediaBrowser(files, home)
        assertTrue(browser.list(browser.rootPath).isEmpty())
        for (path in listOf("linux/home/linked/secret.mp4", "linux/home/escaped.mp4", "linux/home/../secret.mp4", secret.path)) {
            assertThrows(IllegalArgumentException::class.java) { browser.resolve(path) }
        }
    }

    @Test fun settingsRemainTypedAndSurviveDeferredSurfaceRestoration() {
        val value = MediaPlaybackSnapshot(MediaPlaybackState.PAUSED, positionMs = 5123)
            .withDeferred(MediaCommand.SetDecoderMode(MediaDecoderMode.SOFTWARE))
            .withDeferred(MediaCommand.SetAudioDelay(600))
            .withDeferred(MediaCommand.SetSubtitlesEnabled(false))
            .withDeferred(MediaCommand.SetQualityPreset(MediaQualityPreset.QUALITY))
        assertEquals(5123, value.positionMs)
        assertEquals(MediaPlaybackState.PAUSED, value.state)
        assertEquals(MediaDecoderMode.SOFTWARE, value.decoderMode)
        assertEquals(600, value.audioDelayMs)
        assertFalse(value.subtitlesEnabled)
        assertEquals(MediaQualityPreset.QUALITY, value.qualityPreset)
        assertEquals(10000, value.withDeferred(MediaCommand.SetAudioDelay(Long.MAX_VALUE)).audioDelayMs)
    }
}
