package com.zkwz.spatialstudio.rootfs

import org.json.JSONArray
import org.json.JSONObject

/** Thrown when the rootfs manifest is missing required fields or malformed (error code 4005). */
class ManifestException(message: String) : Exception(message)

data class RootfsSymlink(val name: String, val target: String)

/**
 * Immutable install manifest. Single source: `versions/manifest.json`
 * (upstream.rootfs) on the build machine; the APK asset carries this file as
 * `rootfs/rootfs-manifest.json`.
 */
data class RootfsManifest(
    val schemaVersion: Int,
    val sourceUrl: String,
    val sourceSha256: String,
    val assetSha256: String,
    val fetchedAt: String,
    val rootfsVersion: String,
    val entryCount: Long,
    val totalBytes: Long,
    val requiredElfs: List<String>,
    val requiredSymlinks: List<RootfsSymlink>,
) {
    companion object {
        fun parse(json: String): RootfsManifest {
            val o = try {
                JSONObject(json)
            } catch (e: Exception) {
                throw ManifestException("invalid manifest JSON: ${e.message}")
            }
            fun req(key: String): String =
                o.optString(key).takeIf { it.isNotEmpty() }
                    ?: throw ManifestException("manifest missing required field: $key")
            val elfs = o.optJSONArray("requiredElfs")
                ?: throw ManifestException("manifest missing requiredElfs")
            val links = o.optJSONArray("requiredSymlinks")
                ?: throw ManifestException("manifest missing requiredSymlinks")
            val entryCount = o.optLong("entryCount", -1)
            val totalBytes = o.optLong("totalBytes", -1)
            if (entryCount < 0) throw ManifestException("manifest missing entryCount")
            if (totalBytes < 0) throw ManifestException("manifest missing totalBytes")
            return RootfsManifest(
                schemaVersion = o.optInt("schemaVersion", 0),
                sourceUrl = req("sourceUrl"),
                sourceSha256 = o.optString("sourceSha256", ""),
                assetSha256 = o.optString("assetSha256", ""),
                fetchedAt = req("fetchedAt"),
                rootfsVersion = req("rootfsVersion"),
                entryCount = entryCount,
                totalBytes = totalBytes,
                requiredElfs = (0 until elfs.length()).map { elfs.getString(it) },
                requiredSymlinks = (0 until links.length()).map { i ->
                    val j = links.getJSONObject(i)
                    RootfsSymlink(j.getString("name"), j.getString("target"))
                },
            )
        }
    }
}
