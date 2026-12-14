package com.zkwz.spatialstudio.media

import java.io.File

/** Explicit media roots. A relative transport path alone never authorizes access outside them. */
class MediaSourceAccess(appFilesRoot: File, sharedStorageRoots: List<File> = emptyList(), home: File = File(appFilesRoot, "linux/home"), val guestHomePath: String = "/home") {
    val filesRoot = appFilesRoot.canonicalFile
    val homeRoot = home.canonicalFile
    val sharedRoots = sharedStorageRoots.map { it.canonicalFile }.distinct()
    private val roots = (listOf(homeRoot) + sharedRoots).distinct()
    init { require(homeRoot.toPath().startsWith(filesRoot.toPath())) { "redirected Linux home" } }

    fun rootFor(file: File): File {
        val canonical = file.canonicalFile.toPath()
        return roots.filter { canonical.startsWith(it.toPath()) }.maxByOrNull { it.path.length }
            ?: throw IllegalArgumentException("media source outside authorized roots")
    }

    fun validate(file: File, subtitle: Boolean = false): File {
        val canonical = file.canonicalFile
        rootFor(canonical)
        require(canonical.canRead() && (if (subtitle) MediaBrowser.isSubtitle(canonical) else MediaLibrary.isSupportedFile(canonical))) {
            "media source unavailable"
        }
        return canonical
    }

    fun resolve(relative: String, subtitle: Boolean = false): File {
        require(relative.isNotBlank() && !File(relative).isAbsolute && '\u0000' !in relative)
        return validate(File(filesRoot, relative), subtitle)
    }

    fun relative(file: File): String = validate(file).relativeTo(filesRoot).invariantSeparatorsPath

    fun browser(source: File?): MediaBrowser = MediaBrowser(filesRoot,
        source?.let(::rootFor) ?: homeRoot, allowedRoots = roots)
}
