package com.zkwz.spatialstudio.windowhost

import android.util.AtomicFile
import android.util.JsonReader
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/** The IO actor owns this archive. Entering Full only needs each direction's count and epoch. */
internal class HandGestureArchive(private val directory: File) {
    data class Group(val epoch: Long, val count: Int)
    private fun legacy(direction: GestureDirection) = File(directory, "${direction.name}.json")
    private fun index(direction: GestureDirection) = File(directory, "${direction.name}.index.json")
    private fun matches(direction: GestureDirection) = File(directory, "${direction.name}.matches.json")
    private fun compact(directory: File, epoch: Long) =
        directory.listFiles { file -> file.name.startsWith("$epoch-") && file.name.endsWith(".json.gz") }.orEmpty()
    private fun recordings(direction: GestureDirection) = File(directory, direction.name)

    fun readGroup(direction: GestureDirection): Group {
        val source = legacy(direction)
        val hasBackup = File(source.path + ".bak").exists()
        val original = if (!source.exists() && !hasBackup) Group(0, 0)
            else cachedGroup(direction, source, hasBackup) ?: scanGroup(direction, source)
        return original.copy(count = original.count + compact(recordings(direction), original.epoch).size)
    }

    private fun cachedGroup(direction: GestureDirection, source: File, hasBackup: Boolean): Group? {
        if (hasBackup) return null
        return try {
            val cache = read(index(direction)) ?: return null
            if (cache.getLong("bytes") != source.length() || cache.getLong("modified") != source.lastModified()) return null
            Group(cache.getLong("epoch"), cache.getInt("count"))
        } catch (_: IOException) {
            null
        } catch (_: JSONException) {
            null
        }
    }

    private fun scanGroup(direction: GestureDirection, source: File): Group {
        // JsonReader skips the frame arrays without materializing individual joints or even one recording.
        val group = JsonReader(AtomicFile(source).openRead().bufferedReader()).use { reader ->
            var epoch: Long? = null
            var count: Int? = null
            reader.beginObject()
            while (reader.hasNext()) when (reader.nextName()) {
                "epoch" -> epoch = reader.nextLong()
                "cases" -> {
                    reader.beginArray()
                    var entries = 0
                    while (reader.hasNext()) {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            reader.nextName()
                            reader.skipValue()
                        }
                        reader.endObject()
                        entries++
                    }
                    reader.endArray()
                    count = entries
                }
                else -> reader.skipValue()
            }
            reader.endObject()
            Group(checkNotNull(epoch), checkNotNull(count))
        }
        // A cache write failure doesn't make the original group unreadable.
        try {
            write(index(direction), JSONObject().put("bytes", source.length())
                .put("modified", source.lastModified()).put("epoch", group.epoch).put("count", group.count))
        } catch (_: IOException) { }
        return group
    }

    fun append(direction: GestureDirection, epoch: Long, recording: GestureRecordedCase) {
        val file = File(recordings(direction), "$epoch-${recording.id}.json.gz")
        writeBytes(file, GestureProfileCodec.compress(recording))
    }

    fun matchKey(direction: GestureDirection, group: Group, modelKey: String): String {
        val source = legacy(direction)
        return "$modelKey:${group.epoch}:${group.count}:${source.length()}:${source.lastModified()}"
    }

    fun readMatches(direction: GestureDirection, key: String): IntArray? = try {
        read(matches(direction))?.takeIf { it.getString("key") == key }?.getJSONArray("scores")?.let { saved ->
            if (saved.length() == RightGestureCalibration.candidates.size) IntArray(saved.length()) { saved.getInt(it) } else null
        }
    } catch (_: IOException) {
        null
    } catch (_: JSONException) {
        null
    }

    fun saveMatches(direction: GestureDirection, key: String, scores: IntArray) =
        write(matches(direction), JSONObject().put("key", key).put("scores", JSONArray(scores)))

    /** Background read-only traversal. Each callback receives exactly one recording. */
    suspend fun visitCases(direction: GestureDirection, epoch: Long, visit: suspend (GestureRecordedCase) -> Unit) {
        val source = legacy(direction)
        if (source.exists()) JsonReader(source.bufferedReader()).use { reader ->
            reader.beginObject()
            while (reader.hasNext()) {
                if (reader.nextName() != "cases") {
                    reader.skipValue()
                    continue
                }
                reader.beginArray()
                while (reader.hasNext()) visit(GestureProfileCodec.readForMatch(reader))
                reader.endArray()
            }
            reader.endObject()
        }
        for (file in compact(recordings(direction), epoch)) visit(GestureProfileCodec.readCompressed(file))
    }

    fun clear(direction: GestureDirection, epoch: Long) {
        val source = legacy(direction)
        // One atomic epoch change hides the old compact entries even if interrupted before deletion.
        write(source, JSONObject().put("protocol", HandGestureCapture.PROTOCOL).put("epoch", epoch)
            .put("cases", JSONArray()))
        AtomicFile(index(direction)).delete()
        AtomicFile(matches(direction)).delete()
    }

    fun removeOldRecordings(direction: GestureDirection, epoch: Long) {
        for (file in recordings(direction).listFiles().orEmpty()) {
            val name = file.name.removeSuffix(".new")
            if (!name.startsWith("$epoch-") && name.endsWith(".json.gz")) {
                if (!file.delete()) throw IOException("obsolete gesture recording could not be removed")
            }
        }
    }

    fun readSettings() = read(File(directory, "settings.json"))
    fun saveSettings(enabled: Boolean) = write(File(directory, "settings.json"),
        JSONObject().put("protocol", HandGestureCapture.PROTOCOL).put("enabled", enabled))

    private fun write(file: File, json: JSONObject) = writeBytes(file, json.toString().toByteArray(Charsets.UTF_8))
    private fun writeBytes(file: File, bytes: ByteArray) {
        Files.createDirectories(file.parentFile!!.toPath())
        val pending = File(file.path + ".new")
        try {
            FileOutputStream(pending).use { stream ->
                stream.write(bytes)
                stream.fd.sync()
            }
            Files.move(pending.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            pending.delete()
        }
    }
    private fun read(file: File): JSONObject? =
        if (!file.exists() && !File(file.path + ".bak").exists()) null
        else JSONObject(AtomicFile(file).openRead().bufferedReader().use { it.readText() })
}
