package com.zkwz.spatialstudio.content.environments

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.json.JSONObject

/** SHA-256 is a reuse identity, not a verification gate on user-supplied files. */
internal data class PhotoConversionKey(val sourceSha256: String, val longEdge: Int) {
    fun matches(row: JSONObject): Boolean = row.optString("sourceSha256") == sourceSha256 &&
        row.optInt("depthLongEdge") == longEdge && row.optString("depthModel") == MODEL &&
        row.optInt("preprocessVersion") == PREPROCESS && row.optInt("sourceLongEdge") == 4096

    fun record(row: JSONObject): JSONObject = row.put("sourceSha256", sourceSha256)
        .put("depthLongEdge", longEdge).put("depthModel", MODEL).put("preprocessVersion", PREPROCESS)
        .put("sourceLongEdge", 4096)

    companion object {
        private const val MODEL = "0b6a7f3bf5595f9950b91389e0da3a0de130324c"
        private const val PREPROCESS = 1
    }
}

internal suspend fun photoSourceSha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val bytes = ByteArray(128 * 1024)
    file.inputStream().use { source ->
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = source.read(bytes)
            if (count < 0) break
            digest.update(bytes, 0, count)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
}

internal fun writePhotoManifest(directory: File, row: JSONObject) {
    val partial = File(directory, "scene.json.part")
    try {
        partial.writeText(row.toString())
        Files.move(partial.toPath(), File(directory, "scene.json").toPath(), StandardCopyOption.REPLACE_EXISTING)
    } finally { partial.delete() }
}
