package com.zkwz.spatialstudio.windowhost

import android.system.Os
import android.system.OsConstants
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Only this application reads these entries. Body never becomes a window label, Bundle, or log field. */
class SavedNote internal constructor(val id: String, internal val source: NoteSource, val updatedAtMillis: Long) {
    /** The library summary is readable text, never serialized Markdown. */
    val body: String get() = source.document.text
}

/** One private file per entry. Creation and later edits publish a fully synced replacement, never a partial body. */
internal class NoteStore(private val directory: File, private val scope: CoroutineScope) {
    private val lock = Mutex()
    private var loaded = false
    private val entries = MutableStateFlow<List<SavedNote>>(emptyList())
    val notes = entries.asStateFlow()
    private val failed = MutableStateFlow(false)
    val loadFailed = failed.asStateFlow()

    init { reload() }

    fun reload() {
        scope.launch(Dispatchers.IO) {
            lock.withLock { try { load() } catch (_: Exception) { failed.value = true } }
        }
    }

    private fun load() {
        Files.createDirectories(directory.toPath())
        entries.value = Files.newDirectoryStream(directory.toPath(), "*.note").use { files ->
            files.map { path ->
                SavedNote(path.fileName.toString().removeSuffix(".note"), path.toFile().inputStream().use(::readNoteSource),
                    Files.getLastModifiedTime(path).toMillis())
            }.sortedByDescending { it.updatedAtMillis }
        }
        failed.value = false
        loaded = true
    }

    private fun syncDirectory() {
        val fd = Os.open(directory.path, OsConstants.O_RDONLY, 0)
        try { Os.fsync(fd) } finally { Os.close(fd) }
    }

    suspend fun save(id: String, body: String, create: Boolean) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!loaded) load()
            // New IDs are allocated once per draft. Edits resolve only an existing business entry.
            val current = entries.value
            val path = File(directory, "${if (create) id else current.first { it.id == id }.id}.note")
            val alreadyCommitted = create && path.exists()
            if (!alreadyCommitted) {
                // Serialized writers reuse one sibling; an interrupted write never appears in the archive.
                val pending = File(directory, ".writing")
                try {
                    FileOutputStream(pending).use { out ->
                        writeNoteSource(out, body)
                        out.fd.sync()
                    }
                    Files.move(pending.toPath(), path.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } finally { Files.deleteIfExists(pending.toPath()) }
            }
            syncDirectory()
            // A retry after rename but before acknowledgement reuses the first confirmed body and ID.
            val source = if (alreadyCommitted) path.inputStream().use(::readNoteSource) else NoteSource(body, rich = true)
            val saved = SavedNote(id, source, Files.getLastModifiedTime(path.toPath()).toMillis())
            entries.value = listOf(saved) + current.filterNot { it.id == id }
            cleanImages(id, source.document.images.mapTo(mutableSetOf()) { it.id })
        }
    }

    suspend fun delete(id: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (!loaded) load()
            val current = entries.value
            val entry = current.firstOrNull { it.id == id } ?: return@withLock
            Files.deleteIfExists(File(directory, "${entry.id}.note").toPath())
            syncDirectory()
            entries.value = current.filterNot { it.id == id }
            cleanImages(id, emptySet())
        }
    }

    fun discardDraft(id: String) {
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                if (!File(directory, "$id.note").exists()) cleanImages(id, emptySet())
            }
        }
    }

    // Attachment collection is after commit: failing to unlink unused bytes must not turn a saved note into a failed write.
    private fun cleanImages(id: String, keep: Set<String>) {
        try { pruneNoteImages(directory.parentFile!!, id, keep) }
        catch (_: IOException) {
            StructuredLog.event(LogLevel.WARN, Component.WINDOW_HOST, "note_attachment_cleanup", result = "io_error")
        }
    }
}
