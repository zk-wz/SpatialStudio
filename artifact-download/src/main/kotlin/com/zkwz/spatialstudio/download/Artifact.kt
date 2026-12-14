package com.zkwz.spatialstudio.download

import org.json.JSONObject
import java.net.URI

/** Download layout. Application archives use service-provided hashes; environment patches use APK-pinned hashes. */
data class ArtifactPart(val index: Int, val offset: Long, val fileName: String, val size: Long,
                        val sha256: String, val urls: List<String>)
data class Artifact(val fileName: String, val size: Long, val sha256: String, val parts: List<ArtifactPart>, val verifyDigest: Boolean = false) {
    init {
        safeName(fileName); if (verifyDigest) digest(sha256)
        require(size in 1..MAX_BYTES && parts.size in 1..128)
        var offset = 0L
        parts.forEachIndexed { i, part ->
            safeName(part.fileName); if (verifyDigest) digest(part.sha256)
            require(part.index == i + 1 && part.offset == offset && part.size in 1..size - offset)
            require(part.urls.size in 1..16 && part.urls.distinct().size == part.urls.size)
            part.urls.forEach(::secureUrl)
            offset = Math.addExact(offset, part.size)
        }
        require(offset == size)
        if (verifyDigest && parts.size == 1) require(parts.single().sha256 == sha256)
    }
    companion object {
        const val MAX_BYTES = 64L * 1024 * 1024 * 1024
        fun safeName(value: String) {
            require(value.matches(Regex("[A-Za-z0-9][A-Za-z0-9._+:-]{0,239}")) && !value.contains(".."))
        }
        private fun digest(value: String) { require(value.matches(Regex("[a-f0-9]{64}"))) }
        fun secureUrl(value: String): URI = URI(value).also {
            require(value.length in 1..4096 && it.scheme == "https" && !it.host.isNullOrEmpty() &&
                it.userInfo == null && it.fragment == null)
        }
        fun integer(value: JSONObject, key: String): Long {
            val n = value.get(key); require(n is Int || n is Long)
            return (n as Number).toLong()
        }
        fun parse(value: JSONObject, verifyDigest: Boolean = false, allowExtraFields: Boolean = false): Artifact {
            val name = value.getString(if (value.has("fileName")) "fileName" else "filename")
            val size = integer(value, "size"); val hash = value.optString("sha256", "")
            val rows = value.getJSONArray("parts")
            require(rows.length() in 1..128)
            val parts = (0 until rows.length()).map { i ->
                val row = rows.getJSONObject(i)
                if (!allowExtraFields) require(row.keys().asSequence().toSet() - "sha256" == setOf("index", "offset", "fileName", "size", "urls"))
                val urls = row.getJSONArray("urls"); require(urls.length() in 1..16)
                val index = integer(row, "index"); require(index in 1..128)
                ArtifactPart(index.toInt(), integer(row, "offset"), row.getString("fileName"), integer(row, "size"),
                    row.optString("sha256", ""), (0 until urls.length()).map(urls::getString))
            }
            if (verifyDigest) require(hash.isNotEmpty() && parts.all { it.sha256.isNotEmpty() })
            return Artifact(name, size, hash.ifEmpty { java.util.UUID.nameUUIDFromBytes(name.toByteArray()).toString().replace("-", "").padEnd(64, '0') }, parts.map { it.copy(sha256 = it.sha256.ifEmpty { java.util.UUID.nameUUIDFromBytes(it.fileName.toByteArray()).toString().replace("-", "").padEnd(64, '0') }) }, verifyDigest)
        }
    }
}
