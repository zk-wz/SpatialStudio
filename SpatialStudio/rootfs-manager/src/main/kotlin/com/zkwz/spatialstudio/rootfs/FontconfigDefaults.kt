package com.zkwz.spatialstudio.rootfs

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE

/** Completes the package hook omitted by legacy offline overlays, once per rootfs. */
internal object FontconfigDefaults {
    private const val DEFAULTS = "usr/share/fontconfig/conf.default"
    private const val AVAILABLE = "usr/share/fontconfig/conf.avail"
    internal const val MARKER = "etc/fonts/.spatialstudio-defaults-v1"
    private val NAME = Regex("[0-9][0-9][A-Za-z0-9._-]*\\.conf")

    @Synchronized
    fun ensureInstalled(root: File) {
        val base = root.toPath()
        val fonts = directory(base, "etc/fonts")
        val marker = base.resolve(MARKER)
        if (Files.exists(marker, NOFOLLOW_LINKS)) {
            require(Files.isRegularFile(marker, NOFOLLOW_LINKS) && Files.size(marker) == 2L && marker.toFile().readText() == "1\n") {
                "invalid fontconfig migration marker"
            }
            return
        }
        val defaults = directory(base, DEFAULTS)
        val available = directory(base, AVAILABLE)
        val destination = directory(base, "etc/fonts/conf.d")
        // Validate the entire package list before writing. Guest-absolute links must
        // be resolved inside this root, never through the Android host filesystem.
        val names = Files.newDirectoryStream(defaults).use { entries ->
            entries.filter { it.fileName.toString().endsWith(".conf") }.map { source ->
                val name = source.fileName.toString()
                require(NAME.matches(name)) { "invalid fontconfig default name" }
                val target = if (Files.isSymbolicLink(source)) {
                    val link = Files.readSymbolicLink(source)
                    val resolved = if (link.isAbsolute) base.resolve(link.toString().removePrefix("/"))
                    else source.parent.resolve(link)
                    require(resolved.normalize() == available.resolve(name)) { "redirected fontconfig default" }
                    available.resolve(name)
                } else source
                require(Files.isRegularFile(target, NOFOLLOW_LINKS)) { "missing fontconfig default" }
                name
            }.sorted()
        }
        require(names.isNotEmpty()) { "fontconfig defaults unavailable" }
        for (name in names) {
            val target = destination.resolve(name)
            // Preserve custom files and links, including intentional /dev/null overrides.
            if (!Files.exists(target, NOFOLLOW_LINKS)) {
                Files.createSymbolicLink(target, File("/$DEFAULTS/$name").toPath())
            }
        }
        val temporary = Files.createTempFile(fonts, ".fontconfig-", ".tmp")
        try {
            FileOutputStream(temporary.toFile()).use { output ->
                output.write("1\n".toByteArray())
                output.fd.sync()
            }
            Files.move(temporary, marker, ATOMIC_MOVE)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    private fun directory(root: Path, relative: String): Path {
        require(Files.isDirectory(root, NOFOLLOW_LINKS)) { "invalid fontconfig root" }
        var path = root
        for (segment in relative.split('/')) {
            path = path.resolve(segment)
            require(Files.isDirectory(path, NOFOLLOW_LINKS)) { "missing or redirected fontconfig directory" }
        }
        return path
    }
}
