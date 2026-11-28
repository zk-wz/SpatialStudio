package com.zkwz.spatialstudio.windowhost

import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileOutputStream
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
class SavedNote internal constructor(val id: String, val body: String, val updatedAtMillis: Long)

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
                SavedNote(path.fileName.toString().removeSuffix(".note"), path.toFile().readText(), Files.getLastModifiedTime(path).toMillis())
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
                        val writer = out.bufferedWriter(Charsets.UTF_8)
                        writer.write(body)
                        writer.flush()
                        out.fd.sync()
                    }
                    Files.move(pending.toPath(), path.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
                } finally { Files.deleteIfExists(pending.toPath()) }
            }
            syncDirectory()
            // A retry after rename but before acknowledgement reuses the first confirmed body and ID.
            val saved = SavedNote(id, if (alreadyCommitted) path.readText() else body, Files.getLastModifiedTime(path.toPath()).toMillis())
            entries.value = listOf(saved) + current.filterNot { it.id == id }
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
        }
    }
}
