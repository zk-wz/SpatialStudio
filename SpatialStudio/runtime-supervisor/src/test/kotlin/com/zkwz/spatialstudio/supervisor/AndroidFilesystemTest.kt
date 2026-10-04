package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Paths
import org.junit.Assert.*
import org.junit.Test

class AndroidFilesystemTest {
    private fun fixture(action: (File) -> Unit) {
        val base = File("build/test-filesystem").apply { mkdirs() }
        val root = Files.createTempDirectory(base.toPath(), "rootfs-").toFile()
        try { action(root) } finally { root.deleteRecursively() }
    }

    @Test fun sharedEntrySurvivesRepeatedSessionPreparationWithoutCopyingFiles() = fixture { root ->
        AndroidFilesystem.prepare(root)
        val link = File(root, "mnt/shared").toPath()
        assertTrue(Files.exists(link, LinkOption.NOFOLLOW_LINKS))
        assertEquals(Paths.get("/mnt/android/sdcard"), Files.readSymbolicLink(link))
        AndroidFilesystem.prepare(root)
        assertEquals(Paths.get("/mnt/android/sdcard"), Files.readSymbolicLink(link))
    }

    @Test fun existingUserFileIsPreservedAndPreparationFails() = fixture { root ->
        val entry = File(root, "mnt/shared").apply { parentFile.mkdirs(); writeText("user-owned") }
        assertThrows(IOException::class.java) { AndroidFilesystem.prepare(root) }
        assertEquals("user-owned", entry.readText())
    }

    @Test fun existingDanglingUserLinkIsNotReplaced() = fixture { root ->
        val entry = File(root, "mnt/shared").toPath()
        Files.createDirectories(entry.parent)
        Files.createSymbolicLink(entry, Paths.get("/user-chosen-target"))
        assertThrows(IOException::class.java) { AndroidFilesystem.prepare(root) }
        assertEquals(Paths.get("/user-chosen-target"), Files.readSymbolicLink(entry))
    }
}
