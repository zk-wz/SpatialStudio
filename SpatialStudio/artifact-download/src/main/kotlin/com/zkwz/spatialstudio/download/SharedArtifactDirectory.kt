package com.zkwz.spatialstudio.download

import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.nio.channels.Channels
import java.nio.channels.FileChannel
import java.nio.channels.OverlappingFileLockException
import java.nio.file.NoSuchFileException
import java.security.MessageDigest
import java.util.UUID

data class SharedArtifactFile(val file: File, val name: String, val bytes: Long, val modified: Long,
    val digest: String, val pending: Boolean, val declaredSize: Long = bytes, val writer: String? = null)

/** Content-addressed public files. The platform checks its current grant on every operation. */
class SharedArtifactDirectory(val root: File, private val writer: String = "0000000000000000", private val permitted: () -> Boolean) {
    init { require(writer.matches(Regex("[a-f0-9]{16}"))) }
    private val format = Regex("([a-f0-9]{64})\\.([1-9][0-9]{0,10})\\.(?:([a-f0-9]{16})\\.)?([a-f0-9-]{36})\\.(artifact|pending)")

    fun directory(create: Boolean = false): File? {
        if (!permitted()) throw SecurityException("shared storage grant unavailable")
        checkPath(root)
        if (!root.exists()) {
            if (!create) return null
            if (!root.mkdirs() && !root.isDirectory) throw IOException("cannot create resource cache")
        }
        checkPath(root)
        if (!root.isDirectory) throw IOException("resource cache is not a directory")
        return root
    }

    private fun checkPath(file: File) {
        var current: File? = file.absoluteFile
        while (current != null) {
            if (Files.isSymbolicLink(current.toPath())) throw IOException("resource cache symbolic link")
            current = current.parentFile
        }
    }

    fun files(): List<SharedArtifactFile> {
        val directory = directory() ?: return emptyList()
        return (directory.listFiles() ?: throw IOException("resource cache listing failed")).mapNotNull { file ->
            val match = format.matchEntire(file.name) ?: return@mapNotNull null
            val declared = match.groupValues[2].toLongOrNull() ?: return@mapNotNull null
            if (declared !in 1..Artifact.MAX_BYTES || Files.isSymbolicLink(file.toPath()) || !file.isFile ||
                file.canonicalFile.parentFile != directory.canonicalFile) return@mapNotNull null
            SharedArtifactFile(file, file.name, file.length(), file.lastModified(), match.groupValues[1], match.groupValues[5] == "pending", declared, match.groupValues[3].ifEmpty { null })
        }
    }

    private fun matches(file: SharedArtifactFile, artifact: Artifact) = !file.pending && file.digest == artifact.sha256 &&
        file.name.startsWith("${artifact.sha256}.${artifact.size}.") && file.bytes == artifact.size

    private fun input(file: File): InputStream {
        directory()
        require(file.parentFile == root && !Files.isSymbolicLink(file.toPath()))
        return Files.newInputStream(file.toPath(), LinkOption.NOFOLLOW_LINKS)
    }

    private fun verified(file: File, artifact: Artifact, active: () -> Unit): Boolean = verified(file, artifact.size, artifact.sha256, active)

    private fun verified(file: File, expectedSize: Long, expectedHash: String, active: () -> Unit): Boolean = input(file).use { stream ->
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(256 * 1024)
        var count = 0L
        while (true) {
            active()
            val n = stream.read(buffer)
            if (n < 0) break
            if (n > expectedSize - count) return@use false
            digest.update(buffer, 0, n)
            count += n
        }
        count == expectedSize && digest.digest().joinToString("") { "%02x".format(it) } == expectedHash
    }

    fun open(artifact: Artifact, active: () -> Unit): InputStream? {
        for (candidate in files().filter { matches(it, artifact) }.sortedByDescending { it.modified }) {
            if (verified(candidate.file, artifact, active)) return input(candidate.file)
        }
        return null
    }

    fun publish(artifact: Artifact, source: File, active: () -> Unit, progress: (TransferProgress) -> Unit): Boolean {
        val directory = checkNotNull(directory(create = true))
        if (files().any { matches(it, artifact) && verified(it.file, artifact, active) }) return true
        val nonce = UUID.randomUUID()
        val stem = "${artifact.sha256}.${artifact.size}.$nonce"
        val pending = File(directory, "${artifact.sha256}.${artifact.size}.$writer.$nonce.pending")
        try {
            FileChannel.open(pending.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
                channel.lock().use {
                    val output = Channels.newOutputStream(channel)
                    source.inputStream().use { stream ->
                        val buffer = ByteArray(256 * 1024)
                        var count = 0L
                        while (true) {
                            active()
                            val n = stream.read(buffer)
                            if (n < 0) break
                            if (n > artifact.size - count) throw IOException("resource cache source oversized")
                            output.write(buffer, 0, n)
                            count += n
                            progress(TransferProgress("Caching", count, artifact.size, 1, 1))
                        }
                        if (count != artifact.size) throw IOException("resource cache source truncated")
                        output.flush()
                        channel.force(true)
                    }
                    if (!verified(pending, artifact, active)) throw IOException("resource cache readback failed")
                    active()
                    directory()
                    Files.move(pending.toPath(), File(directory, "$stem.artifact").toPath(), StandardCopyOption.ATOMIC_MOVE)
                }
            }
            return true
        } finally { Files.deleteIfExists(pending.toPath()) }
    }

    /** Startup audit: preserve live writers and remove incomplete or invalid copies, never originals. */
    fun recover(active: () -> Unit): Set<String> {
        val repair = HashSet<String>()
        for (entry in files()) {
            active()
            if (entry.pending) {
                // Files from the locking protocol carry a writer tag. Older untagged writers cannot be proved idle.
                if (entry.writer == null) continue
                try {
                    FileChannel.open(entry.file.toPath(), StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS).use { channel ->
                        channel.tryLock()?.use {
                            active()
                            delete(listOf(entry))
                            if (!entry.file.exists()) repair += entry.digest
                        }
                    }
                } catch (_: OverlappingFileLockException) { /* Same-process writer is still using this file. */
                } catch (_: NoSuchFileException) { /* Another client already completed or removed it. */ }
            } else {
                try {
                    if (entry.bytes != entry.declaredSize || !verified(entry.file, entry.declaredSize, entry.digest, active)) {
                        delete(listOf(entry))
                        if (!entry.file.exists()) repair += entry.digest
                    }
                } catch (_: NoSuchFileException) { /* Concurrent explicit cache release. */ }
            }
        }
        return repair
    }

    /** Publish first. The caller owns the private path and decides whether its consumer has finished. */
    fun move(artifact: Artifact, source: File, active: () -> Unit, mayRelease: () -> Boolean,
        progress: (TransferProgress) -> Unit): Boolean {
        val size = source.length()
        val modified = source.lastModified()
        publish(artifact, source, active, progress)
        active()
        if (!mayRelease() || Files.isSymbolicLink(source.toPath()) || !source.isFile ||
            source.length() != size || source.lastModified() != modified) return false
        directory()
        if (!source.delete()) throw IOException("private resource cache delete failed")
        return true
    }

    /** Exact snapshot only; never recurse and never remove unrecognized or replaced user files. */
    fun delete(selected: List<SharedArtifactFile>): Long {
        val current = files().associateBy { it.file }
        var released = 0L
        for (file in selected) {
            if (current[file.file] != file) continue
            directory()
            if (!file.file.delete()) throw IOException("resource cache delete failed")
            released = Math.addExact(released, file.bytes)
        }
        return released
    }
}
