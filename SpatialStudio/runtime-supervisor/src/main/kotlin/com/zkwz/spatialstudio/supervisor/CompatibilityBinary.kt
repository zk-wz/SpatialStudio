package com.zkwz.spatialstudio.supervisor

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest
import java.util.zip.GZIPInputStream

internal enum class ShimRetirement { Unchanged, Restored, Removed, PackageRepairRequired }

/** Retire only our exact shim; restore only bytes belonging to the installed package version. */
internal fun retirePackageShim(root: File, relative: String, packageName: String, body: String, backup: File, requireElf: Boolean = true): ShimRetirement {
    val target = File(root, relative)
    if (!isExactShim(target, body)) return ShimRetirement.Unchanged
    val installed = installedPackageDigest(root, relative, packageName)
    val expected = installed.second
    if (expected != null && backup.isFile && !Files.isSymbolicLink(backup.toPath()) && backup.length() in 4..2*1024*1024L) {
        val bytes = backup.readBytes()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if ((!requireElf || bytes.take(4) == listOf(0x7f.toByte(), 'E'.code.toByte(), 'L'.code.toByte(), 'F'.code.toByte())) && digest == expected) {
            stageGuestExecutable(target, bytes)
            return ShimRetirement.Restored
        }
    }
    // An absent/stale backup cannot justify retaining a program that silently removes isolation.
    check(target.delete())
    return if (!installed.first) ShimRetirement.Removed else ShimRetirement.PackageRepairRequired
}

internal fun removeExactShim(file: File, body: String) {
    if (isExactShim(file, body)) check(file.delete())
}

private fun isExactShim(file: File, body: String): Boolean {
    val bytes = body.toByteArray(Charsets.UTF_8)
    return file.isFile && !Files.isSymbolicLink(file.toPath()) && file.length() == bytes.size.toLong() && file.readBytes().contentEquals(bytes)
}

private fun installedPackageDigest(root: File, relative: String, packageName: String): Pair<Boolean, String?> {
    var owned = false
    val database = File(root, "var/lib/pacman/local")
    for (directory in database.listFiles().orEmpty()) {
        if (!directory.isDirectory || !directory.name.startsWith("$packageName-")) continue
        val description = File(directory, "desc")
        val mtree = File(directory, "mtree")
        val files = File(directory, "files")
        if (!description.isFile || description.length() > 1024*1024 || !files.isFile || files.length() > 16*1024*1024) continue
        val lines = description.readLines()
        val nameIndex = lines.indexOf("%NAME%")
        if (nameIndex < 0 || lines.getOrNull(nameIndex + 1) != packageName || !files.useLines { it.any { path -> path == relative } }) continue
        owned = true
        if (!mtree.isFile || mtree.length() > 1024*1024) continue
        val text = runCatching {
            GZIPInputStream(mtree.inputStream()).use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    check(output.size() + count <= 2*1024*1024)
                    output.write(buffer, 0, count)
                }
                output.toString("UTF-8")
            }
        }.getOrNull() ?: continue
        val row = text.lineSequence().firstOrNull { it.startsWith("./$relative ") } ?: continue
        return true to Regex("(?:^| )sha256digest=([0-9a-f]{64})(?: |$)").find(row)?.groupValues?.get(1)
    }
    return owned to null
}
