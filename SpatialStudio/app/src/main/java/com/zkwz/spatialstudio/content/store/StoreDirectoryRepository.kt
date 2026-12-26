package com.zkwz.spatialstudio.content.store

import android.util.AtomicFile
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.catalog.ExecParser
import com.zkwz.spatialstudio.catalog.StoreCategory
import com.zkwz.spatialstudio.catalog.StoreDirectoryEntry
import org.json.JSONObject
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64

internal data class StoreDirectorySnapshot(
    val hash: String,
    val body: ByteArray,
    val entries: List<StoreDirectoryEntry>,
    val catalogVersion: String?,
)

internal interface StoreDirectorySource {
    fun restore(): StoreDirectorySnapshot?
    fun check(currentHash: String?): StoreDirectorySnapshot?
    fun save(snapshot: StoreDirectorySnapshot)
}

internal class StoreDirectoryRepository(origin: String, file: File, initialBody: ByteArray) : StoreDirectorySource {
    @Volatile var currentBody: ByteArray = initialBody
        private set
    private val workbenchVersion = URLEncoder.encode(BuildConfig.VERSION_NAME, "UTF-8")
    private val endpoint = URI("$origin/v1/store/catalog.json?workbenchVersion=$workbenchVersion")
    private val cache = AtomicFile(file)

    override fun restore(): StoreDirectorySnapshot? {
        val input = try { cache.openRead() } catch (_: FileNotFoundException) { return null }
        return input.use {
            val expected = it.readNBytes(HASH_LENGTH).toString(Charsets.US_ASCII)
            if (it.read() != '\n'.code) throw IOException("invalid stored catalog digest")
            val body = it.readNBytes(MAX_CATALOG_BYTES + 1)
            val digest = sha256(body)
            if (expected != digest.toHex()) throw IOException("stored catalog digest mismatch")
            parse(body, digest).also { currentBody = it.body }
        }
    }

    override fun check(currentHash: String?): StoreDirectorySnapshot? {
        val connection = (endpoint.toURL().openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = false
            connectTimeout = 15_000
            readTimeout = 30_000
            useCaches = false
            setRequestProperty("Accept-Encoding", "identity")
            if (currentHash != null) setRequestProperty("If-None-Match", "\"$currentHash\"")
        }
        try {
            when (val status = connection.responseCode) {
                HttpURLConnection.HTTP_NOT_MODIFIED -> return null
                HttpURLConnection.HTTP_OK -> Unit
                else -> throw IOException("catalog HTTP $status")
            }
            val body = connection.inputStream.use { it.readNBytes(MAX_CATALOG_BYTES + 1) }
            val digest = sha256(body)
            val expected = "sha-256=:${Base64.getEncoder().encodeToString(digest)}:"
            if (connection.getHeaderField("Content-Digest") != expected) throw IOException("catalog content digest mismatch")
            if (body.contentEquals(currentBody)) return null
            return parse(body, digest)
        } finally {
            connection.disconnect()
        }
    }

    override fun save(snapshot: StoreDirectorySnapshot) {
        val output = cache.startWrite()
        try {
            output.write("${snapshot.hash}\n".toByteArray(Charsets.US_ASCII))
            output.write(snapshot.body)
            output.fd.sync()
            cache.finishWrite(output)
        } catch (failure: Exception) {
            cache.failWrite(output)
            throw failure
        }
        if (restore()?.hash != snapshot.hash) throw IOException("catalog publication failed")
    }

    private fun parse(body: ByteArray, digest: ByteArray): StoreDirectorySnapshot {
        if (body.size > MAX_CATALOG_BYTES) throw IOException("catalog too large")
        val document = JSONObject(Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(body)).toString())
        return StoreDirectorySnapshot(digest.toHex(), body, entries(document), document.optString("catalogVersion", null))
    }

    internal fun entries(document: JSONObject): List<StoreDirectoryEntry> {
        val apps = document.getJSONArray("apps")
        return (0 until apps.length()).map { index ->
            val row = apps.getJSONObject(index)
            fun readLaunch(launch: JSONObject) {
                val argv = launch.getJSONArray("execOverride")
                val tokens = (0 until argv.length()).map(argv::getString)
                val command = ExecParser.arguments(tokens).getOrThrow()
                launch.put("execOverride", org.json.JSONArray(command))
            }
            row.optJSONObject("launch")?.let(::readLaunch)
            row.optJSONObject("priorLaunches")?.let { previous ->
                for (version in previous.keys()) readLaunch(previous.getJSONObject(version))
            }
            val categories = row.optJSONArray("categories")
            StoreDirectoryEntry(
                appId = row.getString("appId"), desktopId = row.getString("desktopId"),
                packageNames = setOf(row.getString("packageName")), name = row.optString("name", row.getString("appId")),
                summary = row.optString("summary"), description = row.optString("description"),
                category = StoreCategory.map(categories?.let { values -> (0 until values.length()).map(values::getString) }.orEmpty()),
                version = row.getString("version"), metadata = row,
            )
        }
    }

    private fun sha256(body: ByteArray) = MessageDigest.getInstance("SHA-256").digest(body)

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }

    private companion object {
        const val HASH_LENGTH = 64
        const val MAX_CATALOG_BYTES = 1024 * 1024
    }
}
