package com.zkwz.spatialstudio.resourcecache

import android.content.ContextWrapper
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class ResourceCacheDeviceTest {
    @Test fun privateDirectoryAliasDoesNotHideCacheOrInvalidateReplacementProtection() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = Files.createTempDirectory(app.cacheDir.toPath(), "resource-cache-").toFile()
        try {
            val context = object : ContextWrapper(app) {
                override fun getFilesDir() = File(dir, "files")
            }
            val files = File(dir, "data").apply { mkdir() }
            Files.createSymbolicLink(context.filesDir.toPath(), files.toPath())
            val root = File(files, "spatial-environments").apply { mkdir() }
            val partial = File(root, "a".repeat(64) + ".partial").apply { writeText("old") }
            val other = File(root, "b".repeat(64) + ".artifact").apply { writeText("unused") }
            val cache = ResourceCacheController(context, this)
            suspend fun idle() = withTimeout(5_000) { cache.state.first { !it.working } }
            cache.requestRelease()
            val request = checkNotNull(idle().confirmation)
            assertEquals(9L, request.bytes)
            val replacement = File(root, "new").apply { writeText("new"); setLastModified(partial.lastModified()) }
            assertTrue(replacement.renameTo(partial))
            cache.confirmRelease(request)
            assertEquals(3L, idle().bytes)
            assertEquals("new", partial.readText())
            assertFalse(other.exists())
        } finally {
            Files.deleteIfExists(dir.resolve("files").toPath())
            dir.deleteRecursively()
        }
    }
}
