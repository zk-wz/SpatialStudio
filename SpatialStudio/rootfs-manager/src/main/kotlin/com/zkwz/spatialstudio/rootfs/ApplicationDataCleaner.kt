package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes

/** Relative, descriptor-based removal. Never follows links or reads application file contents. */
class ApplicationDataCleaner(private val home: File) {
    private data class Target(val directory: SecureDirectoryStream<Path>, val name: Path)

    private fun attributes(parent: SecureDirectoryStream<Path>, name: Path): BasicFileAttributes? =
        try { checkNotNull(parent.getFileAttributeView(name, BasicFileAttributeView::class.java, NOFOLLOW_LINKS)).readAttributes() }
        catch (_: NoSuchFileException) { null }

    fun clear(relativePaths: List<String>) {
        require(relativePaths.isNotEmpty() && relativePaths.size <= 16)
        relativePaths.forEach { path ->
            require(path.length in 1..256 && path.split('/').all { it.isNotEmpty() && it !in setOf(".", "..") } &&
                path.none { it.isISOControl() || it in "*?[]\\" })
            require(path.startsWith(".config/") || path.startsWith(".cache/") || path.startsWith(".local/share/") || path.startsWith(".local/state/") ||
                path.startsWith(".mozilla/") || path in setOf(".vscode", ".mpv", ".imv", ".imv_config", ".gimp-3.2", ".gimp-3.0", ".gimp-2.10", ".gimp-2.8", ".gimp-2.6", ".gimp-2.4", ".gimp-2.2", ".gimp-2.0"))
            require(setOf(".config/dconf", ".local/share/keyrings", ".cache/thumbnails", ".local/share/recently-used.xbel", ".config/xfce4").none { path == it || path.startsWith("$it/") })
        }
        check(!Files.isSymbolicLink(home.toPath()))
        val opened = mutableListOf<SecureDirectoryStream<Path>>()
        val homePath = home.absoluteFile.toPath()
        Files.newDirectoryStream(checkNotNull(homePath.parent)).use { stream ->
            val anchor = stream as? SecureDirectoryStream<Path> ?: error("Secure directory operations unavailable")
            // Open HOME itself atomically without following a concurrently replaced link.
            anchor.newDirectoryStream(homePath.fileName, NOFOLLOW_LINKS).use { root ->
                try {
                    val targets = relativePaths.mapNotNull { path ->
                        val parts = path.split('/').map { home.toPath().fileSystem.getPath(it) }
                        var parent = root
                        for (part in parts.dropLast(1)) {
                            val attrs = attributes(parent, part) ?: return@mapNotNull null
                            check(attrs.isDirectory && !attrs.isSymbolicLink)
                            parent = parent.newDirectoryStream(part, NOFOLLOW_LINKS).also(opened::add)
                        }
                        val name = parts.last()
                        val attrs = attributes(parent, name) ?: return@mapNotNull null
                        // A redirected profile needs its own audit; do not silently claim it was cleared.
                        check(!attrs.isSymbolicLink && (attrs.isDirectory || attrs.isRegularFile))
                        Target(parent, name)
                    }
                    val deadline = System.nanoTime() + 60_000_000_000L
                    var entries = 0
                    fun remove(parent: SecureDirectoryStream<Path>, name: Path, depth: Int) {
                        check(depth <= 64 && ++entries <= 200_000 && System.nanoTime() <= deadline)
                        val attrs = attributes(parent, name) ?: return
                        if (attrs.isDirectory && !attrs.isSymbolicLink) {
                            parent.newDirectoryStream(name, NOFOLLOW_LINKS).use { child ->
                                for (entry in child) remove(child, entry.fileName, depth + 1)
                            }
                            parent.deleteDirectory(name)
                        } else parent.deleteFile(name) // links are unlinked, never traversed
                    }
                    // All policy roots and ancestors are checked before the first deletion.
                    targets.forEach { remove(it.directory, it.name, 0) }
                } finally { opened.asReversed().forEach { it.close() } }
            }
        }
    }
}
