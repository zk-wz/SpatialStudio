package com.zkwz.spatialstudio.rootfs

import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Test

class ApplicationDataCleanerTest {
    private fun fixture(block: (java.io.File) -> Unit) {
        val home = Files.createTempDirectory(java.io.File("build/tmp/application-data-tests").apply { mkdirs() }.toPath(), "app-data-cleaner-").toAbsolutePath().toFile()
        try { block(home) } finally { home.deleteRecursively() }
    }
    @Test fun removesOnlyDeclaredDataAndDoesNotFollowNestedLinks() = fixture { home ->
        val own = java.io.File(home, ".config/fixture").apply { mkdirs() }
        java.io.File(own, "settings").writeText("fixture")
        val document = java.io.File(home, "Documents/document").apply { parentFile.mkdirs(); writeText("keep") }
        Files.createSymbolicLink(java.io.File(own, "linked-document").toPath(), document.toPath())
        val other = java.io.File(home, ".config/other/settings").apply { parentFile.mkdirs(); writeText("keep") }
        val legacy = java.io.File(home, ".imv_config").apply { writeText("fixture") }
        val state = java.io.File(home, ".local/state/fixture/watch_later").apply { parentFile.mkdirs(); writeText("fixture") }
        ApplicationDataCleaner(home).clear(listOf(".config/fixture", ".imv_config", ".local/state/fixture"))
        assertFalse(own.exists()); assertFalse(legacy.exists()); assertFalse(state.exists())
        assertEquals("keep", document.readText()); assertEquals("keep", other.readText())
    }
    @Test fun redirectedRootRejectsAllTargetsBeforeDeletion() = fixture { home ->
        val own = java.io.File(home, ".config/fixture").apply { mkdirs() }
        val outside = java.io.File(home, "Documents").apply { mkdirs() }
        Files.createSymbolicLink(java.io.File(home, ".config/redirected").toPath(), outside.toPath())
        try { ApplicationDataCleaner(home).clear(listOf(".config/fixture", ".config/redirected")); fail() }
        catch (_: IllegalStateException) { }
        assertTrue(own.exists()); assertTrue(outside.exists())
    }
    @Test fun redirectedAncestorNeverTraversesOutsideHome() = fixture { home ->
        val outside = java.io.File(home, "Documents").apply { mkdirs() }
        Files.createSymbolicLink(java.io.File(home, ".config").toPath(), outside.toPath())
        try { ApplicationDataCleaner(home).clear(listOf(".config/fixture")); fail() }
        catch (_: IllegalStateException) { }
        assertTrue(outside.exists())
    }
    @Test fun absentDataIsAlreadyCleanAndSharedPathsAreRejected() = fixture { home ->
        ApplicationDataCleaner(home).clear(listOf(".config/fixture", ".cache/fixture"))
        for (path in listOf("/tmp/private", "../Documents", ".config", ".config/dconf/user", ".local/share/keyrings", ".local/share/keyrings/fixture", ".cache/thumbnails/normal", ".config/xfce4/xfconf", ".cache/thumbnails", ".config/../other", ".config/*")) {
            try { ApplicationDataCleaner(home).clear(listOf(path)); fail(path) }
            catch (_: IllegalArgumentException) { }
        }
    }
}
