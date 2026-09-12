package com.zkwz.spatialstudio.catalog

import java.nio.file.Files
import java.nio.file.Path

/**
 * Resolves AppStream cached-icon paths under a metadata root.
 * After normalization the result must stay inside `metadataRoot/icons/<origin>/`.
 */
object IconPath {
    fun resolve(metadataRoot: Path, origin: String, width: Int, height: Int, fileName: String): Path? {
        if (width <= 0 || height <= 0) return null
        if (!isSafeSegment(origin) || !isSafeSegment(fileName)) return null
        val root = metadataRoot.toAbsolutePath().normalize()
        val iconsRoot = root.resolve("icons").normalize()
        val allowed = iconsRoot.resolve(origin).normalize()
        if (!isInside(allowed, iconsRoot)) return null
        followIfSafe(allowed, iconsRoot) ?: return null
        val sizeDir = allowed.resolve("${width}x${height}").normalize()
        if (!isInside(sizeDir, allowed)) return null
        followIfSafe(sizeDir, allowed) ?: return null
        val candidate = sizeDir.resolve(fileName).normalize()
        if (!isInside(candidate, allowed)) return null
        return followIfSafe(candidate, allowed)
    }

    /**
     * 64dp cards at density 2 prefer a 128px source, then 64, then 48.
     */
    fun resolvePreferred(
        metadataRoot: Path,
        origin: String,
        fileName: String,
        cardDp: Int = 64,
        density: Float = 2f,
    ): Path? {
        val preferred = (cardDp * density).toInt().coerceAtLeast(1)
        val sizes = linkedSetOf(preferred, 128, 64, 48)
        for (size in sizes) {
            val path = resolve(metadataRoot, origin, size, size, fileName) ?: continue
            if (Files.isRegularFile(path)) return path
        }
        return resolve(metadataRoot, origin, preferred, preferred, fileName)
    }

    private fun isSafeSegment(value: String): Boolean {
        if (value.isEmpty() || value == "." || value == "..") return false
        if (value.contains('/') || value.contains('\\') || value.indexOf('\u0000') >= 0) return false
        return !value.contains("..")
    }

    private fun followIfSafe(path: Path, allowed: Path): Path? {
        if (!Files.exists(path, java.nio.file.LinkOption.NOFOLLOW_LINKS) && !Files.isSymbolicLink(path)) {
            return path
        }
        if (!Files.isSymbolicLink(path)) return path
        val parent = path.parent ?: return null
        val target = parent.resolve(Files.readSymbolicLink(path)).normalize()
        if (!isInside(target, allowed)) return null
        return target
    }

    private fun isInside(path: Path, root: Path): Boolean {
        val relative = try {
            root.relativize(path)
        } catch (_: IllegalArgumentException) {
            return false
        }
        return path.startsWith(root) && relative.none { it.toString() == ".." }
    }
}
