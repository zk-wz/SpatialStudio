package com.zkwz.spatialstudio.platform

import com.zkwz.spatialstudio.media.MediaSourceAccess
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class GuestHostMediaTest {
    @get:Rule val temporary=TemporaryFolder()
    @Test fun `known home and Android bindings preserve actual files`() {
        val files=temporary.newFolder("files");val home=File(files,"linux/home/Tester42").apply { mkdirs() };val shared=temporary.newFolder("shared")
        val sources=MediaSourceAccess(files,listOf(shared),home,"/home/Tester42")
        val video=File(home,"中文 $; video.mp4").apply { writeBytes(byteArrayOf(1)) }
        assertEquals(video.canonicalFile,guestMediaSource("/home/Tester42/"+video.name,sources))
        val external=File(shared,"shared movie.mp4").apply { writeBytes(byteArrayOf(1)) }
        assertEquals(external.canonicalFile,guestMediaSource("/mnt/android"+external.path,sources))
        assertThrows(IllegalArgumentException::class.java) { guestMediaSource("/home/Tester42/../../credentials.mp4",sources) }
        assertThrows(IllegalArgumentException::class.java) { guestMediaSource("/etc/passwd",sources) }
    }
}
