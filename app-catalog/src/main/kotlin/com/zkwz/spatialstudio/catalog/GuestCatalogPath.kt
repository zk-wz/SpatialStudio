package com.zkwz.spatialstudio.catalog

import java.io.File
import java.nio.file.Files
import java.util.ArrayDeque

/** Resolve guest symlinks against the guest root, never against Android's /. */
internal fun guestCatalogFile(root: File, relative: String): File? {
    val base = root.toPath().toAbsolutePath().normalize()
    var current = base
    val pending = ArrayDeque(relative.removePrefix("/").split('/'))
    var links = 0
    while (pending.isNotEmpty()) {
        when (val part = pending.removeFirst()) {
            "", "." -> Unit
            ".." -> {
                if (current == base) return null
                current = current.parent
            }
            else -> {
                val next = current.resolve(part)
                if (Files.isSymbolicLink(next)) {
                    if (++links > 16) return null
                    val target = runCatching { Files.readSymbolicLink(next) }.getOrNull() ?: return null
                    if (target.isAbsolute) current = base
                    target.toString().removePrefix("/").split('/').asReversed().forEach(pending::addFirst)
                } else current = next
            }
        }
    }
    return current.takeIf { it.startsWith(base) }?.toFile()
}
