package com.zkwz.spatialstudio.media

import com.zkwz.spatialstudio.files.FileRepository
import java.io.File

/** Media selection adapter over the system-wide file repository. */
data class MediaFileBrowserEntry(val path: String, val name: String, val selection: MediaBrowserEntry? = null) {
    val directory: Boolean get() = selection == null
}

class MediaFileBrowser(private val sources: MediaSourceAccess) {
    val repository = FileRepository(sources.homeRoot, sources.sharedRoots, sources.guestHomePath)
    val homePath get() = repository.homePath
    fun normalizePath(input: String, current: String = homePath) = repository.normalize(input, current)
    fun parent(path: String) = repository.parent(path)
    fun pathFor(file: File) = repository.pathFor(file)
    fun list(path: String, subtitles: Boolean = false, showHidden: Boolean = false): List<MediaFileBrowserEntry> =
        repository.list(path, if (subtitles) MediaBrowser.SUBTITLE_EXTENSIONS.toSet() else MediaLibrary.EXTENSIONS, showHidden).entries.map { entry ->
            MediaFileBrowserEntry(entry.path, entry.name, if (entry.directory) null else
                MediaBrowserEntry(repository.relativeTransport(entry.path, sources.filesRoot), entry.name, false))
        }
    fun selection(path: String, subtitle: Boolean): MediaBrowserEntry {
        return MediaBrowserEntry(repository.relativeTransport(path, sources.filesRoot), path.substringAfterLast('/'), false)
    }
}
