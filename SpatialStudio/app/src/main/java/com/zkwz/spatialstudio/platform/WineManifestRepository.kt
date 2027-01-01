package com.zkwz.spatialstudio.platform

import android.content.Context
import android.util.AtomicFile
import com.zkwz.spatialstudio.BuildConfig
import com.zkwz.spatialstudio.download.Artifact
import com.zkwz.spatialstudio.resourcecache.ResourceCacheController
import com.zkwz.spatialstudio.rootfs.EnvironmentVersion
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.concurrent.ExecutorService
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

/** A successful check replaces only this workbench version's offer, never the installed runtime. */
internal class WineManifestRepository(
    private val context: Context,
    origin: String,
    private val cache: ResourceCacheController,
    private val queue: ExecutorService,
) : WineUpdateSource {
    private val version = URLEncoder.encode(BuildConfig.VERSION_NAME, "UTF-8")
    private val endpoint = URI("$origin/v1/wine/manifest.json?workbenchVersion=$version")
    private val file = AtomicFile(File(context.filesDir, "wine-ota-$version.json"))
    val bundled = RemoteEnvironment(context, cache, "wine-patches/downloads.json", "wine", queue)
    private val local = BuildConfig.DEBUG && bundled.selection.optBoolean("localWine")

    private var active: RemoteEnvironment? = null
    val current: RemoteEnvironment
        @Synchronized get() = active ?: (if (local) bundled else restore()).also { active = it }

    override val targetVersion: String get() = current.selection.getString("targetVersion")

    private fun restore(): RemoteEnvironment = try {
        parse(file.readFully())
    } catch (_: FileNotFoundException) {
        bundled
    } catch (_: Exception) {
        bundled
    }

    override fun refresh(): Boolean {
        if (local) return true
        val connection = endpoint.toURL().openConnection() as HttpsURLConnection
        val body = try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return false
            if (status != HttpURLConnection.HTTP_OK) throw IOException("Wine manifest HTTP $status")
            connection.inputStream.use { it.readNBytes(1024 * 1024 + 1) }
        } finally {
            connection.disconnect()
        }
        save(body, parse(body))
        return true
    }

    @Synchronized private fun save(body: ByteArray, candidate: RemoteEnvironment) {
        val output = file.startWrite()
        try {
            output.write(body)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
        active = candidate
    }

    private fun parse(body: ByteArray): RemoteEnvironment {
        require(body.size <= 1024 * 1024)
        val document = JSONObject(body.toString(Charsets.UTF_8))
        val selection = document.getJSONObject("selection")
        val baseline = bundled.selection.getString("baselineVersion")
        require(selection.getString("capability") == "wine" && selection.getString("baselineVersion") == baseline)
        val target = selection.getString("targetVersion")
        val source = RemoteEnvironment(context, cache, storageKey = "wine", transferQueue = queue, manifest = document)
        for (row in source.patches) {
            val metadata = row.getJSONObject("metadata")
            val artifact = row.getJSONObject("artifact")
            val version = EnvironmentVersion.parse(metadata.getString("version"))
            val id = metadata.getString("id")
            require(id == "wine-$version" && artifact.getString("id") == id && artifact.getString("version") == version.value)
            Artifact.parse(artifact, verifyDigest = true)
            row.getJSONObject("installPlan")
            row.getJSONObject("progress").getJSONArray("steps")
        }
        val path = source.upgradePath(baseline, target)
        require(path?.lastOrNull()?.getJSONObject("metadata")?.getString("version") == target)
        return source
    }
}
