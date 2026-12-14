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
    private fun epochFile(direction: GestureDirection) = File(directory, "${direction.name}.json")
    private fun matches(direction: GestureDirection) = File(directory, "${direction.name}.matches.json")
    private fun compact(directory: File, epoch: Long) =
        directory.listFiles { file -> file.name.startsWith("$epoch-") && file.name.endsWith(".json.gz") }.orEmpty()
    private fun recordings(direction: GestureDirection) = File(directory, direction.name)

    fun readGroup(direction: GestureDirection): Group {
        val file = epochFile(direction)
        val epoch = if (!file.exists() && !File(file.path + ".bak").exists()) 0L
            else JsonReader(AtomicFile(file).openRead().bufferedReader()).use { reader ->
                reader.beginObject()
                while (reader.hasNext()) {
                    if (reader.nextName() == "epoch") return@use reader.nextLong()
                    reader.skipValue()
                }
                error("missing gesture recording epoch")
            }
        return Group(epoch, compact(recordings(direction), epoch).size)
    }

    fun append(direction: GestureDirection, epoch: Long, recording: GestureRecordedCase) {
        val file = File(recordings(direction), "$epoch-${recording.id}.json.gz")
        writeBytes(file, GestureProfileCodec.compress(recording))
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
        for (file in compact(recordings(direction), epoch)) visit(GestureProfileCodec.readCompressed(file))
    }

    fun clear(direction: GestureDirection, epoch: Long) {
        // One atomic epoch change hides the old compact entries even if deletion is interrupted.
        write(epochFile(direction), JSONObject().put("protocol", HandGestureCapture.PROTOCOL).put("epoch", epoch))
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
