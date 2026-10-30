package com.zkwz.spatialstudio.windowhost

import android.content.Context
import com.zkwz.spatialstudio.files.FileRepository
import java.io.File

/** Screenshot-specific PNG destination policy; all navigation and access use the shared repository. */
internal class ScreenshotSaveBrowser(val repository: FileRepository) {
    constructor(context: Context) : this(androidFileRepository(context))
    constructor(home: File, shared: List<File>) : this(FileRepository(home, shared))
    data class Entry(val path: String, val name: String, val directory: Boolean)
    val homePath get() = repository.homePath
    fun normalize(input: String, current: String = homePath) = repository.normalize(input, current)
    fun parent(path: String) = repository.parent(path)
    fun directory(path: String) = repository.directory(path)
    fun list(path: String) = repository.list(path, setOf("png")).entries.map { Entry(it.path, it.name, it.directory) }
    fun target(path: String, name: String): File = repository.target(path, name, "png").also(::validateTarget)
    fun validateTarget(file: File) { repository.validateTarget(file); require(!file.exists() || file.isFile) }
}
