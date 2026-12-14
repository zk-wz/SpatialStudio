package com.zkwz.spatialstudio.windowhost

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.system.Os
import android.system.OsConstants
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

/** All mutations run on the clipboard's serial IO lane. Bodies never enter a Bundle, log or backup. */
internal class NoteClipStore(private val root: File) {
    private val directory = File(root, "note-clipboard")
    private val index = File(directory, "history.json")
    private val pictures = File(directory, "images")
    private val recent = MutableStateFlow<List<NoteClip>>(emptyList())
    val entries = recent.asStateFlow()
    @Volatile
    var clearedAt = Long.MIN_VALUE
        private set
    @Volatile
    var lastHostCopy = Long.MIN_VALUE
        private set
    private var loaded = false

    fun open() {
        if (loaded) return
        Files.createDirectories(pictures.toPath())
        if (index.exists()) {
            val snapshot = JSONObject(index.readText())
            clearedAt = snapshot.getLong("cleared")
            lastHostCopy = snapshot.getLong("host")
            val list = snapshot.getJSONArray("recent")
            recent.value = List(list.length()) { i -> list.getJSONObject(i).let { item ->
                NoteClip(item.optString("text"), item.optString("markup"), item.getLong("time"),
                    if (item.has("image")) item.getString("image") else null)
            } }
        }
        File(directory, ".writing").delete()
        pruneHistoryImages()
        // Drafts are in-memory. After process death only issued notes can own retained links.
        File(root, "desk-note-images").listFiles()?.forEach { paper ->
            if (!File(root, "desk-notes/${paper.name}.note").isFile) paper.deleteRecursively()
        }
        loaded = true
    }

    fun add(entry: NoteClip, host: Boolean) {
        if (entry.copiedAtMillis <= clearedAt) return
        val next = updatedNoteHistory(recent.value, entry)
        val hostTime = if (host) maxOf(lastHostCopy, entry.copiedAtMillis) else lastHostCopy
        if (next != recent.value || hostTime != lastHostCopy) commit(next, clearedAt, hostTime)
        pruneHistoryImages()
    }

    fun clear(time: Long) { commit(emptyList(), time, lastHostCopy); pruneHistoryImages() }

    private fun commit(next: List<NoteClip>, clear: Long, host: Long) {
        val list = JSONArray()
        next.forEach { entry -> list.put(JSONObject().apply {
            put("time", entry.copiedAtMillis)
            if (entry.image == null) { put("text", entry.text); put("markup", entry.markup) } else put("image", entry.image)
        }) }
        val snapshot = JSONObject().put("cleared", clear).put("host", host).put("recent", list)
        atomicWrite(index) { it.write(snapshot.toString().toByteArray(Charsets.UTF_8)) }
        clearedAt = clear
        lastHostCopy = host
        recent.value = next
    }

    private fun pruneHistoryImages() {
        val used = recent.value.mapNotNull { it.image }.toSet()
        pictures.listFiles()?.forEach { if (it.name !in used) Files.deleteIfExists(it.toPath()) }
    }

    /** Only locally re-encoded pixels are stored. No provider identifiers, EXIF, or external resources. */
    fun captureImage(bytes: ByteArray, time: Long, decode: (ByteArray) -> Bitmap?): NoteClip? {
        val id = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val file = File(pictures, id)
        if (!file.isFile) {
            val bitmap = decode(bytes) ?: return null
            try { atomicWrite(file) { check(bitmap.compress(Bitmap.CompressFormat.WEBP_LOSSLESS, 100, it)) } }
            finally { bitmap.recycle() }
        }
        return NoteClip("", "", time, id)
    }

    fun retain(id: String, noteId: String): Boolean {
        if (recent.value.none { it.image == id }) return false
        val paper = paperImageDirectory(root, noteId) ?: return false
        Files.createDirectories(paper.toPath())
        val target = File(paper, id)
        if (!target.isFile) {
            Files.createLink(target.toPath(), File(pictures, id).toPath())
            syncClipDirectory(paper)
            syncClipDirectory(paper.parentFile!!)
            syncClipDirectory(root)
        }
        return true
    }

    fun image(id: String, noteId: String?, maxEdge: Int): Bitmap? {
        if (!clipImageId.matches(id)) return null
        val directory = if (noteId == null) pictures else paperImageDirectory(root, noteId) ?: return null
        val file = File(directory, id)
        if (!file.isFile) return null
        // On-disk bytes are app-encoded, not a provider's arbitrary file. Sample before allocating display pixels.
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        val longest = maxOf(bounds.outWidth, bounds.outHeight)
        var sample = 1
        val edge = maxEdge.coerceAtLeast(1)
        while (longest / (sample * 2) >= edge) sample *= 2
        val bitmap = BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val largest = maxOf(bitmap.width, bitmap.height)
        if (largest <= edge) return bitmap
        return try { Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width.toLong() * edge / largest).toInt()),
            maxOf(1, (bitmap.height.toLong() * edge / largest).toInt()), true) } finally { bitmap.recycle() }
    }
}

private val clipImageId = Regex("[0-9a-f]{64}")
private fun paperImageDirectory(root: File, id: String): File? =
    if (runCatching { UUID.fromString(id).toString() }.getOrNull() == id) File(root, "desk-note-images/$id") else null

internal fun pruneNoteImages(noBackupDir: File, noteId: String, keep: Set<String>) {
    val paper = paperImageDirectory(noBackupDir, noteId) ?: return
    paper.listFiles()?.forEach { if (it.name !in keep) Files.deleteIfExists(it.toPath()) }
    if (keep.isEmpty()) paper.delete()
}

private fun syncClipDirectory(directory: File) {
    val fd = Os.open(directory.path, OsConstants.O_RDONLY, 0)
    try { Os.fsync(fd) } finally { Os.close(fd) }
}

private inline fun atomicWrite(file: File, write: (FileOutputStream) -> Unit) {
    val directory = file.parentFile!!
    val pending = File(directory, ".writing")
    try {
        FileOutputStream(pending).use { output -> write(output); output.fd.sync() }
        Files.move(pending.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        syncClipDirectory(directory)
    } finally { Files.deleteIfExists(pending.toPath()) }
}
