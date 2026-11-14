package com.zkwz.spatialstudio.download

import java.io.ByteArrayInputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class WritableArtifactCacheTest {
    private val bytes = "fixed rootfs patch or scene bytes".toByteArray()
    private val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val artifact = Artifact("resource.bundle", bytes.size.toLong(), hash,
        listOf(ArtifactPart(1, 0, "resource.bundle", bytes.size.toLong(), hash, listOf("https://invalid.example/archive"))))
    private class Shared(var bytes: ByteArray? = null, var failWrite: Boolean = false) : WritableArtifactCache {
        var users = 0
        var writes = 0
        override fun beginUse() { users++ }
        override fun endUse() { users-- }
        override fun open(artifact: Artifact, active: () -> Unit): InputStream? { active(); return bytes?.let(::ByteArrayInputStream) }
        override fun publish(artifact: Artifact, file: File, active: () -> Unit, progress: (TransferProgress) -> Unit) {
            active()
            writes++
            if (failWrite) throw IOException("full or revoked")
            bytes = file.readBytes()
        }
    }
    private fun privateDirectory(block: (File) -> Unit) {
        val cache = Files.createTempDirectory("writable-cache").toFile()
        try { block(cache) } finally { cache.deleteRecursively() }
    }

    @Test fun twoAppCachesReuseTheSameBytesWithoutNetwork() {
        val shared = Shared()
        privateDirectory { first ->
            ArtifactDownloader(first, sharedCache = shared) { ByteArrayInputStream(bytes) }.obtain(artifact,
                urlPolicy = { error("unexpected network") })
        }
        privateDirectory { second ->
            assertArrayEquals(bytes, ArtifactDownloader(second, sharedCache = shared).obtain(artifact,
                urlPolicy = { error("unexpected network") }).readBytes())
        }
        assertEquals(0, shared.users)
    }

    @Test fun existingPrivateDownloadIsPublishedAfterSharingIsEnabled() = privateDirectory { cache ->
        cache.resolve("$hash.artifact").writeBytes(bytes)
        val shared = Shared()
        ArtifactDownloader(cache, sharedCache = shared).obtain(artifact, urlPolicy = { error("unexpected network") })
        assertArrayEquals(bytes, shared.bytes)
        assertEquals(0, shared.users)
    }

    @Test fun pinnedPatchWithCorruptSharedCopyFallsBackToLegacySourceAndReplacesIt() = privateDirectory { cache ->
        val shared = Shared(ByteArray(bytes.size))
        val result = ArtifactDownloader(cache, allowNetwork = false, sharedCache = shared) { ByteArrayInputStream(bytes) }
            .obtain(artifact.copy(verifyDigest = true))
        assertArrayEquals(bytes, result.readBytes())
        assertArrayEquals(bytes, shared.bytes)
        assertFalse(cache.resolve("$hash.importing").exists())
    }

    @Test fun publicationFailureKeepsTheUsableDownloadAndReleasesAdmission() = privateDirectory { cache ->
        val shared = Shared(failWrite = true)
        val result = ArtifactDownloader(cache, sharedCache = shared) { ByteArrayInputStream(bytes) }.obtain(artifact)
        assertArrayEquals(bytes, result.readBytes())
        assertEquals(0, shared.users)
    }

    @Test fun cancellationDoesNotPublishIncompleteBytesAndReleasesAdmission() = privateDirectory { cache ->
        val shared = Shared()
        try {
            ArtifactDownloader(cache, sharedCache = shared) { ByteArrayInputStream(bytes) }.obtain(artifact, cancelled = { true })
            fail("cancellation expected")
        } catch (_: CancellationException) { }
        assertEquals(0, shared.writes)
        assertEquals(0, shared.users)
    }

    @Test fun removingSharedBytesDoesNotRemoveEitherPrivateCopy() {
        val shared = Shared(bytes)
        privateDirectory { first -> privateDirectory { second ->
            val a = ArtifactDownloader(first, sharedCache = shared).obtain(artifact)
            val b = ArtifactDownloader(second, sharedCache = shared).obtain(artifact)
            shared.bytes = null
            assertArrayEquals(bytes, a.readBytes())
            assertArrayEquals(bytes, b.readBytes())
        } }
    }
}
