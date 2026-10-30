package com.zkwz.spatialstudio.media

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class MediaSourceAccessTest {
    @get:Rule val temporary = TemporaryFolder()
    @Test fun `private home and explicit shared storage retain normal filenames and subtitle browsing`() {
        val files=temporary.newFolder("files");val home=File(files,"linux/home").apply { mkdirs() };val shared=temporary.newFolder("shared")
        val sources=MediaSourceAccess(files,listOf(shared))
        for (root in listOf(home,shared)) {
            val movie=File(root,"中文 $; movie.mp4").apply { writeBytes(byteArrayOf(1)) }
            File(root,"中文 $; movie.srt").writeText("fixture")
            assertEquals(movie.canonicalFile,sources.resolve(sources.relative(movie)))
            val browser=sources.browser(movie)
            assertEquals(movie.canonicalFile,browser.resolve(sources.relative(movie)))
            assertEquals("中文 $; movie.srt",browser.matchingSubtitle(movie)?.name)
        }
    }
    @Test fun `path traversal and unrelated private files gain no implicit authorization`() {
        val files=temporary.newFolder("files");val shared=temporary.newFolder("shared")
        File(files,"linux/home").mkdirs();val source=File(files,"credentials.mp4").apply { writeBytes(byteArrayOf(1)) }
        val sources=MediaSourceAccess(files,listOf(shared))
        assertThrows(IllegalArgumentException::class.java) { sources.resolve("credentials.mp4") }
        assertThrows(IllegalArgumentException::class.java) { sources.resolve("linux/home/../../credentials.mp4") }
        assertThrows(IllegalArgumentException::class.java) { sources.relative(source) }
        assertThrows(IllegalArgumentException::class.java) { sources.resolve(source.path) }
    }
    @Test fun `redirected Linux home is not an implicit external authorization`() {
        val files=temporary.newFolder("files");val outside=temporary.newFolder("outside")
        File(files,"linux").mkdirs()
        java.nio.file.Files.createSymbolicLink(File(files,"linux/home").toPath(),outside.toPath())
        assertThrows(IllegalArgumentException::class.java) { MediaSourceAccess(files) }
    }
}
