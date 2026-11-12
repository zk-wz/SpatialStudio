package com.zkwz.spatialstudio.download

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.concurrent.CancellationException

class ArtifactUnavailable : IOException("artifact unavailable")
class ArtifactMissing : IOException("artifact missing")
class ArtifactIntegrityFailure : IOException("artifact integrity failure")
class ArtifactLocalUnavailable : IOException("local artifact unavailable or invalid; network disabled")
data class TransferProgress(val stage: String, val bytes: Long, val total: Long, val part: Int, val parts: Int)

/** One instance serializes its queue. Callers run blocking work on their IO dispatcher. */
class ArtifactDownloader(private val cache: File, private val allowNetwork: Boolean = true,
    private val sharedCache: WritableArtifactCache? = null,
    private val localSource: (Artifact) -> InputStream? = { null }) {
    @Synchronized fun obtain(artifact: Artifact, deadline: Long = Long.MAX_VALUE,
        cancelled: () -> Boolean = { false }, urlPolicy: (String) -> Unit = {}, progress: (TransferProgress) -> Unit = {}): File {
        sharedCache?.beginUse()
        try {
            val result = obtainVerified(artifact, deadline, cancelled, urlPolicy, progress)
            val active = {
                if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("download cancelled")
                if (System.nanoTime() >= deadline) throw IOException("download deadline")
            }
            try { sharedCache?.publish(artifact, result, active, progress)
            } catch (cancel: CancellationException) { throw cancel
            } catch (_: IOException) { /* A verified local result survives optional cache publication failure. */
            } catch (_: SecurityException) { /* A revoked shared grant does not discard the download. */ }
            active()
            return result
        } finally { sharedCache?.endUse() }
    }

    private fun obtainVerified(artifact: Artifact, deadline: Long, cancelled: () -> Boolean,
        urlPolicy: (String) -> Unit, progress: (TransferProgress) -> Unit): File {
        check(!Files.isSymbolicLink(cache.toPath()))
        check(cache.isDirectory || cache.mkdirs())
        val target = safe(artifact.sha256 + ".artifact")
        fun active() {
            if (cancelled() || Thread.currentThread().isInterrupted) throw CancellationException("download cancelled")
            if (System.nanoTime() >= deadline) throw IOException("download deadline")
        }
        fun valid(file: File, size: Long, digest: String): Boolean {
            active()
            return file.isFile && file.length() == size && (!artifact.verifyDigest || sha(file, ::active) == digest)
        }
        if (valid(target, artifact.size, artifact.sha256)) return target
        if (sharedCache != null && importLocal(artifact, target, { sharedCache.open(artifact, ::active) }, ::active, progress)) return target
        if (importLocal(artifact, target, { localSource(artifact) }, ::active, progress)) return target
        if (!allowNetwork) throw ArtifactLocalUnavailable()
        val need = Math.multiplyExact(artifact.size, 2L) + 64L * 1024 * 1024
        check(cache.usableSpace >= need) { "insufficient download space" }
        val files = artifact.parts.map { part ->
            active()
            val file = safe(part.sha256 + ".volume")
            if (!valid(file, part.size, part.sha256)) {
                var complete = false
                var missingMirrors = 0
                var integrityFailure = false
                for (url in part.urls) {
                    active()
                    val temporary = safe(part.sha256 + ".partial")
                    try {
                        transfer(url, temporary, part, ::active, urlPolicy) { bytes ->
                            progress(TransferProgress("Downloading", part.offset + bytes, artifact.size, part.index, artifact.parts.size))
                        }
                        if (artifact.verifyDigest) progress(TransferProgress("Verifying", part.offset + part.size, artifact.size, part.index, artifact.parts.size))
                        if (!valid(temporary, part.size, part.sha256)) {
                            Files.deleteIfExists(temporary.toPath())
                            Files.deleteIfExists(safe(part.sha256 + ".etag").toPath())
                            throw ArtifactIntegrityFailure()
                        }
                        Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                        complete = true; break
                    } catch (cancel: CancellationException) { throw cancel
                    } catch (_: ArtifactMissing) { missingMirrors++
                    } catch (_: ArtifactIntegrityFailure) { integrityFailure = true
                    } catch (_: IOException) { /* Try the next mirror with the same content identity. */ }
                }
                if (!complete) {
                    if (integrityFailure) throw ArtifactIntegrityFailure()
                    if (missingMirrors == part.urls.size) throw ArtifactMissing()
                    throw ArtifactUnavailable()
                }
            }
            progress(TransferProgress("Downloaded", part.offset + part.size, artifact.size, part.index, artifact.parts.size))
            file
        }
        if (files.size == 1) {
            active()
            Files.move(files.single().toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return target
        }
        val assembled = safe(artifact.sha256 + ".assembling")
        val digest = if (artifact.verifyDigest) MessageDigest.getInstance("SHA-256") else null
        var count = 0L
        FileOutputStream(assembled).use { output ->
            files.forEach { file -> file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    active(); val n = input.read(buffer); if (n < 0) break
                    count = Math.addExact(count, n.toLong()); require(count <= artifact.size)
                    output.write(buffer, 0, n); digest?.update(buffer, 0, n)
                    progress(TransferProgress("Assembling", count, artifact.size, artifact.parts.size, artifact.parts.size))
                }
            } }
            output.fd.sync()
        }
        require(count == artifact.size && (!artifact.verifyDigest || hex(checkNotNull(digest).digest()) == artifact.sha256)) { "assembled artifact mismatch" }
        active()
        Files.move(assembled.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        return target
    }

    /** Copy untrusted shared bytes into our private cache; only a full digest match publishes them. */
    private fun importLocal(artifact: Artifact, target: File, source: () -> InputStream?, active: () -> Unit, progress: (TransferProgress) -> Unit): Boolean {
        active()
        val temporary = safe(artifact.sha256 + ".importing")
        try {
            val stream = source() ?: return false
            stream.use { input ->
                if (cache.usableSpace < artifact.size + 64L * 1024 * 1024) throw IOException("insufficient import space")
                val digest = if (artifact.verifyDigest) MessageDigest.getInstance("SHA-256") else null
                var count = 0L
                FileOutputStream(temporary).use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        active()
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n > artifact.size - count) throw IOException("shared artifact oversized")
                        output.write(buffer, 0, n)
                        digest?.update(buffer, 0, n)
                        count += n
                        progress(TransferProgress("Importing", count, artifact.size, 1, artifact.parts.size))
                    }
                    output.fd.sync()
                }
                if (count != artifact.size || (artifact.verifyDigest && hex(checkNotNull(digest).digest()) != artifact.sha256)) return false
            }
            active()
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            return true
        } catch (cancel: CancellationException) { throw cancel
        } catch (_: IOException) { return false
        } catch (_: SecurityException) { return false
        } finally { Files.deleteIfExists(temporary.toPath()) }
    }

    private fun safe(name: String): File = File(cache, name).also {
        Artifact.safeName(name)
        require(!Files.isSymbolicLink(it.toPath()) && it.canonicalFile.parentFile == cache.canonicalFile)
    }
    private fun transfer(url: String, temporary: File, part: ArtifactPart, active: () -> Unit, urlPolicy: (String) -> Unit, progress: (Long) -> Unit) {
        val etagFile = safe(part.sha256 + ".etag")
        if (temporary.length() >= part.size) { Files.deleteIfExists(temporary.toPath()); Files.deleteIfExists(etagFile.toPath()) }
        var offset = temporary.length()
        val tag = if (etagFile.isFile && etagFile.length() <= 2048) etagFile.readText() else ""
        // Cross-mirror resumption is safe only with the same strong entity tag.
        if (offset > 0 && (tag.isEmpty() || tag.startsWith("W/"))) offset = 0
        urlPolicy(url)
        var uri = Artifact.secureUrl(url)
        var connection: HttpURLConnection? = null
        try {
            for (redirect in 0..5) {
                active()
                val c = uri.toURL().openConnection() as HttpURLConnection
                connection = c
                c.instanceFollowRedirects = false; c.connectTimeout = 15000; c.readTimeout = 30000; c.useCaches = false
                c.setRequestProperty("Accept-Encoding", "identity")
                if (offset > 0) { c.setRequestProperty("Range", "bytes=$offset-"); c.setRequestProperty("If-Range", tag) }
                val code = c.responseCode
                if (code !in setOf(301, 302, 303, 307, 308)) break
                val location = c.getHeaderField("Location") ?: throw IOException("redirect without location")
                c.disconnect()
                if (redirect >= 5) throw IOException("artifact redirect limit")
                uri = try {
                    val next = uri.resolve(location).toString()
                    urlPolicy(next)
                    Artifact.secureUrl(next)
                } catch (_: Exception) { throw ArtifactIntegrityFailure() }
            }
            val c = checkNotNull(connection)
            if (c.responseCode in setOf(404, 410)) throw ArtifactMissing()
            if (c.responseCode !in setOf(200, 206)) throw IOException("download HTTP failure")
            val append = c.responseCode == 206 && offset > 0
            if (c.responseCode == 206) {
                if (c.getHeaderField("Content-Range") != "bytes $offset-${part.size - 1}/${part.size}") throw ArtifactIntegrityFailure()
                if (offset > 0 && c.getHeaderField("ETag") != tag) throw ArtifactIntegrityFailure()
            }
            var count = if (append) offset else 0L
            val length = c.getHeaderFieldLong("Content-Length", -1)
            if (length >= 0 && length != part.size - count) throw ArtifactIntegrityFailure()
            val etag = c.getHeaderField("ETag").orEmpty()
            if (etag.length <= 2048 && !etag.contains('\n') && !etag.contains('\r')) etagFile.writeText(etag)
            c.inputStream.use { input -> FileOutputStream(temporary, append).use { output ->
                val buffer = ByteArray(256 * 1024)
                while (true) {
                    active(); val n = input.read(buffer); if (n < 0) break
                    if (n > part.size - count) throw ArtifactIntegrityFailure()
                    output.write(buffer, 0, n); count += n; progress(count)
                }
                output.fd.sync()
            } }
            if (count != part.size) throw IOException("truncated download")
        } finally { connection?.disconnect() }
    }
    companion object {
        fun sha(file: File, active: () -> Unit = {}): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(256 * 1024)
                while (true) { active(); val n = input.read(buffer); if (n < 0) break; digest.update(buffer, 0, n) }
            }
            return hex(digest.digest())
        }
        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
    }
}
