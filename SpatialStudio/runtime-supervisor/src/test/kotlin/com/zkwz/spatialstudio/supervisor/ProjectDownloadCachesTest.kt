package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ProjectDownloadCachesTest {
    @Test fun retiredCachesDoNotDeleteInstalledPackagesHomeOrLinkTargets() {
        val root=Files.createTempDirectory("managed-caches").toFile()
        try {
            val home=File(root,"home/document").apply { parentFile.mkdirs();writeText("preserve") }
            val installed=File(root,"usr/bin/imv").apply { parentFile.mkdirs();writeText("installed") }
            for(kind in listOf("repos","bundles")) {
                val dir=File(root,"usr/local/share/spatialdesktop/appcenter/$kind")
                File(dir,"old/subdir").mkdirs();File(dir,"old/package").writeText("old")
                Files.createSymbolicLink(File(dir,"old/subdir/user-files").toPath(),home.parentFile.toPath())
                File(dir,"current").mkdirs();File(dir,"current/package").writeText("current")
            }
            ProjectDownloadCaches.retire(root,"current")
            assertEquals("preserve",home.readText());assertEquals("installed",installed.readText())
            for(kind in listOf("repos","bundles")) {
                val dir=File(root,"usr/local/share/spatialdesktop/appcenter/$kind")
                assertFalse(File(dir,"old").exists());assertEquals("current",File(dir,"current/package").readText())
            }
        } finally { root.deleteRecursively() }
    }

    @Test fun linkedManagedRootsAreRejected() {
        val root=Files.createTempDirectory("managed-cache-links").toFile()
        try {
            val parent=File(root,"usr/local/share/spatialdesktop/appcenter").apply { mkdirs() }
            val target=File(root,"preserve").apply { mkdirs() }
            Files.createSymbolicLink(File(parent,"repos").toPath(),target.toPath())
            assertThrows(IllegalArgumentException::class.java){ProjectDownloadCaches.retire(root,"current")}
            assertTrue(target.isDirectory)
            Files.delete(File(parent,"repos").toPath())
        } finally { root.deleteRecursively() }
    }
}
