package com.zkwz.spatialstudio.media

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption

/** One bounded directory at a time; no guest shell, recursive search or symlink traversal. */
data class MediaBrowserEntry(val relativePath: String, val name: String, val directory: Boolean)

class MediaBrowser(appFilesRoot: File, mediaRoot: File, allowedRoots: List<File> = listOf(appFilesRoot)) {
    private val files = appFilesRoot.canonicalFile
    private val root = mediaRoot.canonicalFile
    val rootPath: String = root.relativeTo(files).invariantSeparatorsPath
    init { require(allowedRoots.any { root.toPath().startsWith(it.canonicalFile.toPath()) }) }

    fun resolve(relative: String): File {
        require(!File(relative).isAbsolute)
        val nominal = File(files, relative).absoluteFile.toPath().normalize()
        require(nominal.startsWith(root.toPath()))
        var current = root.toPath()
        for (part in root.toPath().relativize(nominal)) {
            current = current.resolve(part)
            require(!Files.isSymbolicLink(current))
        }
        return nominal.toFile().canonicalFile.also { require(it.toPath().startsWith(root.toPath())) }
    }

    fun list(directory: String, subtitles: Boolean = false, limit: Int = 500, showHidden: Boolean = false): List<MediaBrowserEntry> {
        require(limit in 1..1000)
        val folder = resolve(directory)
        require(folder.isDirectory)
        val entries = ArrayList<MediaBrowserEntry>()
        Files.newDirectoryStream(folder.toPath()).use { paths ->
            for (path in paths) {
                if (entries.size >= limit) break
                if (Files.isSymbolicLink(path) || (!showHidden && path.fileName.toString().startsWith("."))) continue
                val isDirectory = Files.isDirectory(path, LinkOption.NOFOLLOW_LINKS)
                val file = path.toFile()
                if (!isDirectory && !(if (subtitles) isSubtitle(file) else MediaLibrary.isSupportedFile(file))) continue
                entries += MediaBrowserEntry(file.relativeTo(files).invariantSeparatorsPath, file.name, isDirectory)
            }
        }
        return entries.sortedWith(compareBy<MediaBrowserEntry> { !it.directory }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }

    fun siblingSubtitles(source: File): List<MediaBrowserEntry> = list(
        checkNotNull(source.parentFile).relativeTo(files).invariantSeparatorsPath, subtitles = true,
    ).filterNot { it.directory }

    fun matchingSubtitle(source: File): MediaBrowserEntry? = siblingSubtitles(source)
        .filter { File(it.name).nameWithoutExtension.equals(source.nameWithoutExtension, ignoreCase = true) }
        .minByOrNull { SUBTITLE_EXTENSIONS.indexOf(File(it.name).extension.lowercase()) }

    companion object {
        val SUBTITLE_EXTENSIONS = listOf("srt", "ass", "ssa", "vtt")
        fun isSubtitle(file: File): Boolean = file.isFile && file.extension.lowercase() in SUBTITLE_EXTENSIONS
    }
}
