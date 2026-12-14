package com.zkwz.spatialstudio.download

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.Files
import java.security.MessageDigest
import org.junit.Assert.*
import org.junit.Test

class ArtifactTransferFailureTest {
    private fun artifact(): Artifact {
        val bytes = "fixed artifact".toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        return Artifact("rootfs.tar", bytes.size.toLong(), hash,
            listOf(ArtifactPart(1, 0, "rootfs.tar", bytes.size.toLong(), hash, listOf(
                "https://first.invalid/rootfs.tar?signature=signed-secret",
                "https://second.invalid/rootfs.tar?signature=signed-secret",
            ))))
    }

    @Test fun interruptedConnectionRetriesSameMirrorBeforeOrdinaryFailover() {
        val cache = Files.createTempDirectory("artifact-resume").toFile()
        val hosts = mutableListOf<String>()
        val network = object : ArtifactNetwork {
            override fun open(url: java.net.URL): java.net.HttpURLConnection {
                hosts += url.host
                throw UnknownHostException()
            }
            override fun beforeRead() = Unit
            override fun retryInterrupted() = hosts.size == 1
        }
        try {
            ArtifactDownloader(cache).obtain(artifact(), network = network)
            fail("Unavailable mirrors cannot complete")
        } catch (_: ArtifactUnavailable) {
            assertEquals(listOf("first.invalid", "first.invalid", "second.invalid"), hosts)
        } finally { cache.deleteRecursively() }
    }

    @Test fun exhaustedMirrorsPreserveOriginalFailuresWithoutLeakingSignedInputsIntoDiagnostics() {
        val artifact = artifact()
        val cache = Files.createTempDirectory("artifact-failure").toFile()
        val first = UnknownHostException("private/path signed-secret")
        val second = SocketTimeoutException("private/path signed-secret")
        val errors = mutableListOf<ArtifactTransferDiagnostic>()
        try {
            val downloader = ArtifactDownloader(cache, diagnostics = { if (it.result == "error") errors.add(it) })
            val failure = try {
                downloader.obtain(artifact, urlPolicy = { url ->
                    throw if (url.contains("first.invalid")) first else second
                })
                throw AssertionError("Failed sources must not publish an artifact")
            } catch (failure: ArtifactUnavailable) { failure }
            val representative = failure.cause as ArtifactTransferFailure
            assertSame(second, representative.cause)
            assertEquals(2, representative.diagnostic.source)
            assertSame(first, failure.suppressed.single().cause)
            assertEquals(listOf(1, 2), errors.map { it.source })
            assertEquals(errors.first().downloadId, errors.last().downloadId)
            assertEquals(listOf("first.invalid", "second.invalid"), errors.map { it.host })
            val serialized = errors.joinToString { it.fields().toString() }
            assertFalse(serialized.contains("signed-secret"))
            assertFalse(serialized.contains("private/path"))
            assertFalse(serialized.contains("signature="))
            assertEquals(UnknownHostException::class.java.name, errors.first().fields()["root_cause"])
            assertEquals(SocketTimeoutException::class.java.name, errors.last().fields()["root_cause"])
            assertFalse(cache.resolve(artifact.sha256 + ".artifact").exists())
        } finally { cache.deleteRecursively() }
    }

    @Test fun aggregateFailureRetainsIntegrityPrecedenceAndUsesAMatchingRepresentativeCause() {
        val cases = listOf(
            Triple(listOf(ArtifactHashMismatch(), UnknownHostException()), ArtifactHashMismatch::class.java, 1),
            Triple(listOf(ArtifactIntegrityFailure(), UnknownHostException()), ArtifactIntegrityFailure::class.java, 1),
            Triple(listOf(ArtifactMissing(), UnknownHostException()), ArtifactUnavailable::class.java, 2),
            Triple(listOf(ArtifactMissing(), ArtifactMissing()), ArtifactMissing::class.java, 2),
        )
        for ((causes, expectedClass, expectedSource) in cases) {
            val artifact = artifact()
            val cache = Files.createTempDirectory("artifact-precedence").toFile()
            var source = 0
            try {
                val failure = try {
                    ArtifactDownloader(cache).obtain(artifact, urlPolicy = { throw causes[source++] })
                    throw AssertionError("Failed sources must not publish an artifact")
                } catch (failure: IOException) { failure }
                assertEquals(expectedClass, failure.javaClass)
                val representative = failure.cause as ArtifactTransferFailure
                assertEquals(expectedSource, representative.diagnostic.source)
                assertSame(causes[expectedSource - 1], representative.cause)
                val other = if (expectedSource == 1) 2 else 1
                assertSame(causes[other - 1], failure.suppressed.single().cause)
                assertFalse(cache.resolve(artifact.sha256 + ".artifact").exists())
            } finally { cache.deleteRecursively() }
        }
    }
}
