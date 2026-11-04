package com.zkwz.spatialstudio.download

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class LocalArtifactSourceTest {
    @Test fun localOnlyRejectsMissingAndCorruptSourcesBeforeAnyNetworkOperation() {
        val bytes = "fixed official bytes".toByteArray()
        val artifact = descriptor(bytes)
        for (source in listOf<ByteArray?>(null, ByteArray(bytes.size))) {
            val cache = Files.createTempDirectory("artifact-offline").toFile()
            try {
                val downloader = ArtifactDownloader(cache, allowNetwork = false) { source?.let(::ByteArrayInputStream) }
                try {
                    downloader.obtain(artifact, urlPolicy = { error("Offline initialization must never use network") })
                    fail("Expected local cache failure")
                } catch (_: ArtifactLocalUnavailable) { }
                assertFalse(cache.resolve(artifact.sha256 + ".artifact").exists())
            } finally { cache.deleteRecursively() }
        }
    }
    private fun descriptor(bytes: ByteArray): Artifact {
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return Artifact("rootfs.tar.gz", bytes.size.toLong(), hash,
            listOf(ArtifactPart(1, 0, "rootfs.tar.gz", bytes.size.toLong(), hash, listOf("https://invalid.example/archive"))))
    }

    @Test fun matchingSharedBytesBypassEveryNetworkOperationAndThenReusePrivateCache() {
        val bytes = "fixed official bytes".toByteArray()
        val artifact = descriptor(bytes)
        val cache = Files.createTempDirectory("artifact-local").toFile()
        try {
            var opens = 0
            val downloader = ArtifactDownloader(cache) { opens++; ByteArrayInputStream(bytes) }
            repeat(2) {
                val file = downloader.obtain(artifact, urlPolicy = { error("Network must not be used") })
                assertArrayEquals(bytes, file.readBytes())
            }
            assertEquals(1, opens)
        } finally { cache.deleteRecursively() }
    }

    @Test fun wrongSharedDigestDoesNotPublishAnArtifactAndFallsBackToNormalTransport() {
        val bytes = "fixed official bytes".toByteArray()
        val artifact = descriptor(bytes)
        val cache = Files.createTempDirectory("artifact-invalid").toFile()
        try {
            var networkAttempted = false
            try {
                ArtifactDownloader(cache) { ByteArrayInputStream(ByteArray(bytes.size)) }.obtain(artifact,
                    urlPolicy = { networkAttempted = true; throw CancellationException("stop before network") })
                fail("Expected transport fallback")
            } catch (_: CancellationException) { }
            assertTrue(networkAttempted)
            assertFalse(cache.resolve(artifact.sha256 + ".artifact").exists())
            assertFalse(cache.resolve(artifact.sha256 + ".importing").exists())
        } finally { cache.deleteRecursively() }
    }

    @Test fun cancellationDuringImportClosesItsSourceAndRemovesUnverifiedBytes() {
        val bytes = "fixed official bytes".toByteArray()
        val artifact = descriptor(bytes)
        val cache = Files.createTempDirectory("artifact-cancel").toFile()
        var cancelled = false
        var closed = false
        try {
            val downloader = ArtifactDownloader(cache) {
                object : ByteArrayInputStream(bytes) {
                    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                        cancelled = true
                        return super.read(buffer, offset, length)
                    }
                    override fun close() { closed = true; super.close() }
                }
            }
            try {
                downloader.obtain(artifact, cancelled = { cancelled }, urlPolicy = { error("No network on cancellation") })
                fail("Expected cancellation")
            } catch (_: CancellationException) { }
            assertTrue(closed)
            assertFalse(cache.resolve(artifact.sha256 + ".artifact").exists())
            assertFalse(cache.resolve(artifact.sha256 + ".importing").exists())
        } finally { cache.deleteRecursively() }
    }
}
