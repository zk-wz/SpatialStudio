package com.zkwz.spatialstudio.supervisor

import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque

/** Host-side package checks must interpret absolute links in the guest namespace. */
internal fun guestProgramFile(rootfs: File, guestPath: String): File? {
    val root = rootfs.toPath().toAbsolutePath().normalize()
    var current = root
    val pending = ArrayDeque(guestPath.removePrefix("/").split('/'))
    var links = 0
    while (pending.isNotEmpty()) {
        when (val part = pending.removeFirst()) {
            "", "." -> Unit
            ".." -> {
                if (current == root) return null
                current = current.parent
            }
            else -> {
                val next = current.resolve(part)
                if (Files.isSymbolicLink(next)) {
                    if (++links > 40) return null
                    val target = runCatching { Files.readSymbolicLink(next) }.getOrNull() ?: return null
                    // SRT hard-link emulation also creates host-absolute links into this rootfs.
                    val relative = if (target.isAbsolute) {
                        current = root
                        if (target.startsWith(root)) root.relativize(target).toString()
                        else target.toString().removePrefix("/")
                    } else target.toString()
                    relative.split('/').asReversed().forEach(pending::addFirst)
                } else {
                    current = next
                }
            }
        }
    }
    return current.takeIf { it.startsWith(root) }?.toFile()
        ?.takeIf { it.isFile && it.length() > 0L && it.canExecute() }
}
