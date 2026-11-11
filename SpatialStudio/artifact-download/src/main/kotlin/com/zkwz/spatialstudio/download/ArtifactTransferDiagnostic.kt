package com.zkwz.spatialstudio.download

import java.io.IOException
import java.net.URI
import java.security.cert.CertPathValidatorException

/** Transport metadata only: never serializes a URL, exception message, header or response body. */
data class ArtifactTransferDiagnostic(
    val downloadId: Long,
    val artifactSha256: String,
    val part: Int,
    val source: Int,
    val sourceHost: String,
    val host: String,
    val phase: String,
    val httpStatus: Int?,
    val contentLength: Long?,
    val expectedBytes: Long,
    val requestedOffset: Long,
    val receivedBytes: Long,
    val durationMs: Long,
    val result: String,
    val failure: Throwable? = null,
) {
    fun fields(): MutableMap<String, String> {
        val fields = mutableMapOf(
            "schema_version" to "1", "download_id" to downloadId.toString(),
            "artifact_sha256" to artifactSha256, "part_index" to part.toString(),
            "source_index" to source.toString(), "source_host" to sourceHost, "host" to host,
            "phase" to phase, "expected_bytes" to expectedBytes.toString(),
            "request_offset" to requestedOffset.toString(), "received_bytes" to receivedBytes.toString(),
        )
        httpStatus?.let { fields["http_status"] = it.toString() }
        contentLength?.let { fields["content_length"] = it.toString() }
        failure?.let { error ->
            fields["cause_chain"] = artifactFailureClasses(error)
            val frames = error.stackTrace
            val site = StringBuilder()
            for (i in 0 until minOf(4, frames.size)) {
                if (i > 0) site.append(" > ")
                val frame = frames[i]
                site.append(frame.className).append('.').append(frame.methodName).append(':').append(frame.lineNumber)
            }
            fields["failure_site"] = site.toString()
            var cause: Throwable? = error
            var root: Throwable = error
            var depth = 0
            while (cause != null && depth++ < 8) {
                root = cause
                if (cause is CertPathValidatorException) fields["certificate_reason"] = cause.reason.toString()
                cause = cause.cause
            }
            fields["root_cause"] = root.javaClass.name
        }
        return fields
    }
}

fun artifactFailureClasses(failure: Throwable): String {
    val result = StringBuilder()
    var cause: Throwable? = failure
    var depth = 0
    while (cause != null && depth++ < 8) {
        if (result.isNotEmpty()) result.append(" > ")
        result.append(cause.javaClass.name)
        cause = cause.cause
    }
    return result.toString()
}

/** Keeps the original exception and immutable, safe context even after trying another mirror. */
class ArtifactTransferFailure(val diagnostic: ArtifactTransferDiagnostic, cause: IOException) :
    IOException("artifact source failed", cause)

internal class ArtifactTransferTrace(
    private val downloadId: Long,
    private val artifact: Artifact,
    private val part: ArtifactPart,
    private val source: Int,
    val initialUri: URI,
    private val observer: ((ArtifactTransferDiagnostic) -> Unit)?,
) {
    private val started = System.nanoTime()
    var host: String = initialUri.host
    var phase: String = "url_policy"
    var httpStatus: Int? = null
    var contentLength: Long? = null
    var requestedOffset: Long = 0
    var receivedBytes: Long = 0

    fun report(result: String) {
        observer?.invoke(snapshot(result))
    }

    fun failed(error: IOException): ArtifactTransferFailure {
        val diagnostic = snapshot("error", error)
        observer?.invoke(diagnostic)
        return ArtifactTransferFailure(diagnostic, error)
    }

    fun ended(result: String, error: Throwable) {
        observer?.invoke(snapshot(result, error))
    }

    private fun snapshot(result: String, failure: Throwable? = null) = ArtifactTransferDiagnostic(
        downloadId, artifact.sha256, part.index, source, initialUri.host, host, phase,
        httpStatus, contentLength, part.size, requestedOffset, receivedBytes,
        (System.nanoTime() - started) / 1_000_000, result, failure,
    )
}
