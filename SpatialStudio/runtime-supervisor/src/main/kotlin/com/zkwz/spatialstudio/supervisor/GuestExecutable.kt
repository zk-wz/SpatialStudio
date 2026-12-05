package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Preserve the inode backing an executing ELF. In-place truncation can crash mapped PRoot guests. */
internal fun stageGuestExecutable(target: File, bytes: ByteArray) {
    if (!Files.isSymbolicLink(target.toPath()) && target.isFile && target.length() == bytes.size.toLong() && matchesExecutable(target, bytes)) return
    target.parentFile?.mkdirs()
    val staging=File(target.parentFile,".${target.name}.stage-${UUID.randomUUID()}")
    try {
        FileOutputStream(staging).use { stream -> stream.write(bytes);stream.fd.sync() }
        check(staging.setExecutable(true,false))
        Files.move(staging.toPath(),target.toPath(),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)
    } finally { Files.deleteIfExists(staging.toPath()) }
}

private fun matchesExecutable(file: File, bytes: ByteArray): Boolean = file.inputStream().use { input ->
    val buffer = ByteArray(minOf(bytes.size.coerceAtLeast(1), 64 * 1024))
    var offset = 0
    var matching = true
    while (true) {
        val n = input.read(buffer)
        if (n < 0) break
        if (matching) {
            matching = n <= bytes.size - offset && java.util.Arrays.equals(buffer, 0, n, bytes, offset, offset + n)
            if (matching) offset += n
        }
    }
    matching && offset == bytes.size
}
