package com.zkwz.spatialstudio.supervisor

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class CompatibilityBinaryTest {
    @Test fun packageInstallDoesNotConflictWithLegacyShimAndUserFilesSurvive() {
        val folder=File("build/compatibility-tests").apply { mkdirs() }
        val root=Files.createTempDirectory(folder.toPath(),"bwrap-").toFile()
        val bin=File(root,"usr/bin/bwrap").apply { parentFile.mkdirs() }
        val backup=File(root,"usr/local/lib/compat/bwrap.real")
        val shim="#!/bin/bash\necho compatibility\n"
        try {
            bin.writeText(shim)
            assertFalse(stagePackageShim(root,"usr/bin/bwrap","bubblewrap",shim,backup));assertFalse(bin.exists())
            bin.writeText("user owned content")
            assertFalse(stagePackageShim(root,"usr/bin/bwrap","bubblewrap",shim,backup));assertEquals("user owned content",bin.readText())
            val db=File(root,"var/lib/pacman/local/bubblewrap-1").apply { mkdirs() }
            File(db,"desc").writeText("%NAME%\nbubblewrap\n\n%VERSION%\n1\n")
            File(db,"files").writeText("%FILES%\nusr/bin/bwrap\n")
            bin.writeBytes(ByteArray(5000) { 42 })
            assertTrue(stagePackageShim(root,"usr/bin/bwrap","bubblewrap",shim,backup));assertEquals(shim,bin.readText());assertEquals(5000L,backup.length())
            // A later package upgrade restores the ELF; normal post-commit restaging remains valid.
            bin.writeBytes(ByteArray(6000) { 43 })
            assertTrue(stagePackageShim(root,"usr/bin/bwrap","bubblewrap",shim,backup));assertEquals(shim,bin.readText())
        } finally { root.deleteRecursively() }
    }
}
