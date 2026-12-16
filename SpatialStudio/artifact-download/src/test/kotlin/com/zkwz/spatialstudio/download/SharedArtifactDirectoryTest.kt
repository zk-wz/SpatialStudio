package com.zkwz.spatialstudio.download

import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class SharedArtifactDirectoryTest {
    private val bytes = "verified public resource bytes".toByteArray()
    private val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private val artifact = Artifact("resource.bundle", bytes.size.toLong(), digest,
        listOf(ArtifactPart(1, 0, "resource.bundle", bytes.size.toLong(), digest, listOf("https://invalid.example/resource"))))
    private val name = "$digest.${bytes.size}.44b9004f-106e-4063-b31c-bc89238ecf04.artifact"

    private fun workspace(block: (File, File) -> Unit) {
        val root = Files.createTempDirectory("shared-directory").toFile()
        try { block(root.resolve("shared"), root.resolve("private")) } finally { root.deleteRecursively() }
    }

    @Test fun newDownloadNeverCreatesPublicStorageEvenWithAccess() = workspace { shared, cache ->
        val reader = SharedArtifactDirectory(shared) { true }
        val result = ArtifactDownloader(cache, allowNetwork = false, legacy = reader) { bytes.inputStream() }.obtain(artifact)
        assertEquals(cache, result.parentFile)
        assertArrayEquals(bytes, result.readBytes())
        assertFalse(shared.exists())
    }

    @Test fun upgradeImportsOnceAndSurvivesRevocationWithoutTouchingTheOriginal() = workspace { shared, cache ->
        val old = shared.apply { mkdir() }.resolve(name).apply { writeBytes(bytes) }
        var access = false
        val downloader = ArtifactDownloader(cache, allowNetwork = false, legacy = SharedArtifactDirectory(shared) { access })
        assertThrows(ArtifactLocalUnavailable::class.java) { downloader.obtain(artifact) }
        access = true
        val imported = downloader.obtain(artifact)
        assertEquals(cache, imported.parentFile)
        assertArrayEquals(bytes, old.readBytes())
        assertArrayEquals(arrayOf(name), shared.list())
        access = false
        assertArrayEquals(bytes, downloader.obtain(artifact).readBytes())
        downloader.discard(artifact)
        assertArrayEquals(bytes, old.readBytes())
    }

    @Test fun pendingTruncatedAndLinkedFilesAreNotImportedOrCleaned() = workspace { shared, cache ->
        val reader = SharedArtifactDirectory(shared) { true }
        val old = shared.apply { mkdir() }.resolve(name).apply { writeBytes(bytes.copyOf(2)) }
        val pending = shared.resolve(name.removeSuffix("artifact") + "pending").apply { writeBytes(bytes) }
        val link = shared.resolve(name.replace("44b9004f", "44b9004e"))
        Files.createSymbolicLink(link.toPath(), pending.toPath())
        val downloader = ArtifactDownloader(cache, allowNetwork = false, legacy = reader)
        assertThrows(ArtifactLocalUnavailable::class.java) { downloader.obtain(artifact) }
        assertTrue(Files.isSymbolicLink(link.toPath()))
        assertEquals(2L, old.length())
        assertArrayEquals(bytes, pending.readBytes())
        old.writeBytes(bytes)
        val alias = shared.parentFile.resolve("alias")
        Files.createSymbolicLink(alias.toPath(), shared.toPath())
        assertNull(SharedArtifactDirectory(alias) { true }.open(artifact))
    }

    @Test fun corruptPatchFallsBackToPreloadAndCancellationLeavesNoPrivateCopy() = workspace { shared, cache ->
        val wrong = ByteArray(bytes.size)
        val old = shared.apply { mkdir() }.resolve(name).apply { writeBytes(wrong) }
        val downloader = ArtifactDownloader(cache, allowNetwork = false, legacy = SharedArtifactDirectory(shared) { true }) {
            bytes.inputStream()
        }
        var stop = false
        assertThrows(CancellationException::class.java) {
            downloader.obtain(artifact, cancelled = { stop }) { stop = true }
        }
        assertTrue(cache.list()!!.isEmpty())
        assertArrayEquals(bytes, downloader.obtain(artifact.copy(verifyDigest = true)).readBytes())
        assertArrayEquals(wrong, old.readBytes())
    }
}
