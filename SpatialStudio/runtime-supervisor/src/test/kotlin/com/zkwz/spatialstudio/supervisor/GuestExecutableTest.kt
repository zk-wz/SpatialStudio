package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files

class GuestExecutableTest {
    @Test fun runningMappedImageSurvivesReplacementAndUnchangedStagePreservesInode() {
        val parent=File("build/guest-executable-tests").apply { mkdirs() }
        val root=Files.createTempDirectory(parent.toPath(),"mapped-").toFile()
        try {
            val bin=File(root,"program")
            val first=ByteArray(65536) { 42 };val next=ByteArray(65536) { 43 }
            stageGuestExecutable(bin,first)
            val inode=Files.getAttribute(bin.toPath(),"unix:ino")
            stageGuestExecutable(bin,first);assertEquals(inode,Files.getAttribute(bin.toPath(),"unix:ino"))
            RandomAccessFile(bin,"r").use { file ->
                val mapped=file.channel.map(FileChannel.MapMode.READ_ONLY,0,first.size.toLong())
                stageGuestExecutable(bin,next)
                val retained=ByteArray(first.size);mapped.get(retained)
                assertArrayEquals(first,retained);assertArrayEquals(next,bin.readBytes())
                assertNotEquals(inode,Files.getAttribute(bin.toPath(),"unix:ino"))
            }
        } finally { root.deleteRecursively() }
    }
}
