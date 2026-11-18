package com.zkwz.spatialstudio.download

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class LocalArtifactSourceTest {
    @Test fun applicationVolumesWithMatchingIndividualHashesStillRequireMatchingAggregate() {
        val cache = Files.createTempDirectory("application-volumes").toFile()
        try {
            val parts = listOf("first", "second").mapIndexed { index, value ->
                val bytes = value.toByteArray()
                val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
                cache.resolve(hash + ".volume").writeBytes(bytes)
                ArtifactPart(index + 1, if (index == 0) 0L else 5L, "app.part0${index + 1}", bytes.size.toLong(),
                    hash, listOf("https://invalid.example/part${index + 1}"))
            }
            val artifact = Artifact("application.tar.gz", 11, "0".repeat(64), parts, verifyDigest = true)
            assertThrows(ArtifactHashMismatch::class.java) {
                ArtifactDownloader(cache).obtain(artifact, urlPolicy = { error("Verified volumes need no network") })
            }
            assertFalse(cache.resolve(artifact.sha256 + ".artifact").exists())
        } finally { cache.deleteRecursively() }
    }
    @Test fun explicitDiscardRemovesOnlyTheChosenDownloadAndLeavesOtherArtifacts() {
        val cache = Files.createTempDirectory("artifact-discard").toFile()
        try {
            val artifact = descriptor("broken bytes".toByteArray())
            val other = cache.resolve("other.artifact").apply { writeText("preserved") }
            val names = listOf(".artifact", ".assembling", ".volume", ".partial", ".etag")
            names.forEach { cache.resolve(artifact.sha256 + it).writeText("incomplete") }
            ArtifactDownloader(cache).discard(artifact)
            assertTrue(names.all { !cache.resolve(artifact.sha256 + it).exists() })
            assertEquals("preserved", other.readText())
            ArtifactDownloader(cache).discard(artifact)
            assertTrue(other.exists())
        } finally { cache.deleteRecursively() }
    }
    @Test fun pinnedPatchRejectsMissingAndCorruptSourcesBeforeAnyNetworkOperation() {
        val bytes = "fixed official bytes".toByteArray()
        val artifact = descriptor(bytes).copy(verifyDigest = true)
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

    @Test fun pinnedPatchWithWrongSharedDigestDoesNotPublishAndFallsBackToNormalTransport() {
        val bytes = "fixed official bytes".toByteArray()
        val artifact = descriptor(bytes).copy(verifyDigest = true)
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

    @Test fun ordinaryArtifactUsesSizeOnlyForImportAndPrivateCacheReuse() {
        val artifact = descriptor("fixed official bytes".toByteArray())
        val source = ByteArray(artifact.size.toInt())
        val cache = Files.createTempDirectory("artifact-size-only").toFile()
        try {
            assertFalse(artifact.verifyDigest)
            var opens = 0
            val stages = mutableListOf<String>()
            val downloader = ArtifactDownloader(cache, allowNetwork = false) {
                opens++
                ByteArrayInputStream(source)
            }
            repeat(2) {
                val file = downloader.obtain(artifact,
                    urlPolicy = { error("No network for a size-valid ordinary artifact") },
                    progress = { stages.add(it.stage) })
                assertArrayEquals(source, file.readBytes())
            }
            assertEquals(1, opens)
            assertTrue(stages.contains("Importing"))
            assertFalse(stages.contains("Verifying"))
        } finally { cache.deleteRecursively() }
    }

    @Test fun ordinaryArtifactStillRejectsTruncatedAndOversizedLocalSources() {
        val artifact = descriptor("fixed official bytes".toByteArray())
        for (size in listOf(artifact.size.toInt() - 1, artifact.size.toInt() + 1)) {
            val cache = Files.createTempDirectory("artifact-invalid-size").toFile()
            try {
                val downloader = ArtifactDownloader(cache, allowNetwork = false) {
                    ByteArrayInputStream(ByteArray(size))
                }
                try {
                    downloader.obtain(artifact, urlPolicy = { error("Offline transport must not use network") })
                    fail("Expected local size failure")
                } catch (_: ArtifactLocalUnavailable) { }
                assertFalse(cache.resolve(artifact.sha256 + ".artifact").exists())
                assertFalse(cache.resolve(artifact.sha256 + ".importing").exists())
            } finally { cache.deleteRecursively() }
        }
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
