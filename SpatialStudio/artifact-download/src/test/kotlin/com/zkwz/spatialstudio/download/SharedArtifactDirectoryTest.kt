package com.zkwz.spatialstudio.download

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class SharedArtifactDirectoryTest {
    private val bytes = "verified public resource bytes".toByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val artifact = Artifact("resource.bundle", bytes.size.toLong(), digest,
        listOf(ArtifactPart(1, 0, "resource.bundle", bytes.size.toLong(), digest, listOf("https://invalid.example/resource"))))
    private fun workspace(block: (File) -> Unit) {
        val root = Files.createTempDirectory("shared-directory").toFile()
        try { block(root) } finally { root.deleteRecursively() }
    }
    @Test fun startupRemovesInterruptedCopyThenRebuildsFromRetainedOriginal() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        cache.directory(create = true)
        val pending = File(cache.root, "$digest.${bytes.size}.0000000000000000.12345678-1234-1234-1234-123456789abc.pending")
        pending.writeBytes(bytes.copyOf(3))
        assertTrue(cache.recover({}).contains(digest))
        assertFalse(pending.exists())
        assertArrayEquals(bytes, source.readBytes())
        cache.move(artifact, source, {}, { true }, {})
        assertArrayEquals(bytes, cache.open(artifact, {})!!.use { it.readBytes() })
    }
    @Test fun startupDoesNotDeleteAnotherAppsLiveWriter() = workspace { root ->
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        cache.directory(create = true)
        val pending = File(cache.root, "$digest.${bytes.size}.1111111111111111.12345678-1234-1234-1234-123456789abc.pending")
        pending.writeBytes(bytes.copyOf(3))
        java.nio.channels.FileChannel.open(pending.toPath(), java.nio.file.StandardOpenOption.WRITE).use { channel ->
            channel.lock().use {
                assertTrue(cache.recover({}).isEmpty())
                assertTrue(pending.exists())
            }
        }
        assertTrue(cache.recover({}).contains(digest))
        assertFalse(pending.exists())
    }
    @Test fun startupChecksCompletedSizeAndRemovesTruncatedCopy() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        cache.publish(artifact, source, {}, {})
        val committed = cache.files().single().file
        committed.writeBytes(bytes.copyOf(bytes.size - 1))
        assertTrue(cache.recover({}).contains(digest))
        assertFalse(committed.exists())
        assertArrayEquals(bytes, source.readBytes())
    }
    @Test fun startupPreservesValidCacheAndUnrelatedFiles() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        cache.publish(artifact, source, {}, {})
        val personal = File(cache.root, "keep.txt").apply { writeText("keep") }
        assertTrue(cache.recover({}).isEmpty())
        assertTrue(personal.exists())
        assertArrayEquals(bytes, cache.open(artifact, {})!!.use { it.readBytes() })
    }
    @Test fun moveChecksSharedSizeBeforeRemovingPrivateCopy() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        assertTrue(cache.move(artifact, source, {}, { true }, {}))
        assertFalse(source.exists())
        assertArrayEquals(bytes, cache.open(artifact, {})!!.use { it.readBytes() })
        assertEquals(1, cache.files().size)
    }
    @Test fun truncatedSourceKeepsTheOnlyLocalCopyAndDoesNotPublish() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes.copyOf(bytes.size - 1)) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        try { cache.move(artifact, source, {}, { true }, {}); fail("size validation must fail")
        } catch (_: IOException) { }
        assertTrue(source.exists())
        assertTrue(cache.files().isEmpty())
    }
    @Test fun activeConsumerRetainsLocalCopyWhilePublishingForOtherApps() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        assertFalse(cache.move(artifact, source, {}, { false }, {}))
        assertTrue(source.exists())
        assertArrayEquals(bytes, cache.open(artifact, {})!!.use { it.readBytes() })
    }
    @Test fun switchingOffAfterWriteRetainsLocalCopy() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        var enabled = true
        try {
            cache.move(artifact, source, { if (!enabled) throw IOException("sharing stopped") }, { true }) { enabled = false }
            fail("sharing must stop")
        } catch (_: IOException) { }
        assertTrue(source.exists())
        assertTrue(cache.files().isEmpty())
    }
    @Test fun revokedAccessKeepsPrivateBytes() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { false }
        try { cache.move(artifact, source, {}, { true }, {}); fail("grant expected")
        } catch (_: SecurityException) { }
        assertArrayEquals(bytes, source.readBytes())
    }
    @Test fun cleanupSkipsUnrelatedAndReplacedFiles() = workspace { root ->
        val source = File(root, "private.bundle").apply { writeBytes(bytes) }
        val cache = SharedArtifactDirectory(File(root, "shared")) { true }
        cache.publish(artifact, source, {}, {})
        val snapshot = cache.files()
        snapshot.single().file.writeBytes(byteArrayOf(1))
        val personal = File(cache.root, "personal.txt").apply { writeText("keep") }
        assertEquals(0L, cache.delete(snapshot))
        assertTrue(personal.exists())
        assertTrue(snapshot.single().file.exists())
    }
    @Test fun publicCacheRejectsSymbolicLinks() = workspace { root ->
        val outside = File(root, "outside").apply { mkdir() }
        val link = File(root, "shared")
        Files.createSymbolicLink(link.toPath(), outside.toPath())
        val cache = SharedArtifactDirectory(link) { true }
        try { cache.directory(create = true); fail("symbolic link must not be followed")
        } catch (_: IOException) { }
        assertTrue(outside.listFiles()!!.isEmpty())
    }
}
