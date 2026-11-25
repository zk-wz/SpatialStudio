package com.zkwz.spatialstudio.media

import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.MessageDigest
import kotlin.io.path.isRegularFile

data class MediaItem(
    val mediaId: String,
    val displayName: String,
    /** Path relative to the application's filesDir; never a guest shell string. */
    val appFilesRelativePath: String,
    val sizeBytes: Long,
)

class MediaLibrary(
    appFilesRoot: File,
    private val homeDirectory: () -> File,
) {
    private val appFilesRoot = appFilesRoot.canonicalFile
    constructor(appFilesRoot: File, mediaRoot: File) : this(appFilesRoot, { mediaRoot })
    init { require(isWithin(this.appFilesRoot, homeDirectory().canonicalFile)) { "media root must be inside app files" } }

    fun scan(maxDepth: Int = 6, maxEntries: Int = 200): List<MediaItem> {
        val mediaRoot = homeDirectory().canonicalFile
        require(isWithin(appFilesRoot, mediaRoot)) { "media root must be inside app files" }
        if (!mediaRoot.isDirectory || maxDepth < 1 || maxEntries < 1) return emptyList()
        val result = ArrayList<MediaItem>()
        Files.walk(mediaRoot.toPath(), maxDepth).use { paths ->
            paths
                .filter { it.isRegularFile(LinkOption.NOFOLLOW_LINKS) }
                .filter { it.fileName.toString().substringAfterLast('.', "").lowercase() in EXTENSIONS }
                .limit(maxEntries.toLong())
                .forEach { path ->
                    val file = path.toFile().canonicalFile
                    if (!isWithin(mediaRoot, file)) return@forEach
                    val relative = file.relativeTo(appFilesRoot).invariantSeparatorsPath
                    result += MediaItem(
                        mediaId = stableId(relative),
                        displayName = file.name,
                        appFilesRelativePath = relative,
                        sizeBytes = file.length(),
                    )
                }
        }
        return result.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.displayName })
    }

    companion object {
        val EXTENSIONS = setOf("mp4", "m4v", "mkv", "webm", "mov")

        fun isSupportedFile(file: File): Boolean =
            file.isFile && file.extension.lowercase() in EXTENSIONS

        fun stableId(relativePath: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(relativePath.toByteArray(Charsets.UTF_8))
            return digest.take(12).joinToString("") { "%02x".format(it) }
        }

        private fun isWithin(root: File, candidate: File): Boolean =
            candidate.toPath().startsWith(root.toPath())
    }
}
