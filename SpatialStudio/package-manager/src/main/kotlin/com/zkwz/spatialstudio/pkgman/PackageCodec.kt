package com.zkwz.spatialstudio.pkgman

import org.json.JSONArray
import org.json.JSONObject

data class PkgInfo(
    val name: String,
    val version: String,
    val description: String,
    val installed: Boolean,
    val arch: String = "",
    val repo: String = "",
    val installSize: Long = 0L,
    val downloadSize: Long = 0L,
    val desktopFiles: List<String> = emptyList(),
)

data class PkgPlan(
    val tx: String,
    val generation: Int,
    val planHash: String,
    val adds: List<PkgInfo>,
    val upgrades: List<PkgInfo>,
    val removes: List<PkgInfo>,
    val downloadBytes: Long,
    val installBytes: Long,
    val unknownSizes: Boolean = false,
)

data class PkgEvent(
    val tx: String,
    val phase: String,
    val percent: Int?,
    val bytes: Long,
    val totalBytes: Long,
    val packageName: String,
    val message: String,
)

data class PkgTxSnapshot(
    val tx: String,
    val phase: String,
    val cancelRequested: Boolean,
    val busy: Boolean,
    val generation: Int,
)

data class PkgRecoveryState(
    val recoveryRequired: Boolean,
    val detail: String,
)

object PackageCodec {
    const val PROTOCOL_V = 5
    const val PAGE_SIZE = 128
    const val MAX_PACKAGES = 100000

    internal data class Page(val packages: List<PkgInfo>, val generation: Int,
        val epoch: String, val offset: Int, val nextOffset: Int?)

    internal fun parsePage(obj: JSONObject): Page {
        val generation = obj.get("generation")
        val offset = obj.get("offset")
        require(generation is Int && generation >= 0 && offset is Int && offset >= 0)
        require(obj.get("epoch") is String)
        val epoch = obj.getString("epoch")
        require(epoch.isNotBlank() && epoch.length <= 63)
        val arr = obj.getJSONArray("packages")
        require(arr.length() <= PAGE_SIZE)
        require(obj.has("nextOffset"))
        val next = if (obj.isNull("nextOffset")) null else obj.get("nextOffset")
        require(next == null || next is Int && next > offset && next <= MAX_PACKAGES)
        return Page(parsePackages(obj), generation, epoch, offset, next as Int?)
    }

    fun protocolVersion(obj: JSONObject): Int =
        if (obj.has("v")) obj.optInt("v", -1) else -1

    fun isProtocolOk(obj: JSONObject): Boolean = protocolVersion(obj) == PROTOCOL_V

    fun parsePackages(obj: JSONObject): List<PkgInfo> {
        val arr = obj.optJSONArray("packages") ?: JSONArray()
        return (0 until arr.length()).map { i -> parsePkg(arr.getJSONObject(i)) }
    }

    fun parsePkg(o: JSONObject): PkgInfo {
        val desks = o.optJSONArray("desktopFiles") ?: JSONArray()
        val desktopFiles = (0 until desks.length()).map { desks.getString(it) }
        return PkgInfo(
            name = o.getString("name"),
            version = o.optString("version"),
            description = o.optString("description"),
            installed = o.optBoolean("installed"),
            arch = o.optString("architecture", o.optString("arch")),
            repo = o.optString("repo"),
            installSize = o.optLong("installSize"),
            downloadSize = o.optLong("downloadSize"),
            desktopFiles = desktopFiles,
        )
    }

    internal data class DetailsPage(val info: PkgInfo, val generation: Int, val epoch: String,
        val offset: Int, val nextOffset: Int?, val totalFiles: Int)

    internal fun parseDetailsPage(obj: JSONObject): DetailsPage {
        val generation = obj.get("generation")
        val offset = obj.get("offset")
        val total = obj.get("totalFiles")
        require(generation is Int && generation >= 0)
        require(total is Int && total in 0..MAX_PACKAGES && offset is Int && offset in 0..total)
        require(obj.get("epoch") is String && obj.getString("epoch").isNotBlank() && obj.getString("epoch").length <= 63)
        require(obj.has("nextOffset"))
        val next = if (obj.isNull("nextOffset")) null else obj.get("nextOffset")
        require(next == null || next is Int && next > offset && next <= total)
        val files = obj.getJSONArray("desktopFiles")
        require(files.length() <= PAGE_SIZE && offset + files.length() <= total)
        for (i in 0 until files.length()) {
            require(files.get(i) is String)
            val path = files.getString(i)
            require(path.startsWith("usr/share/applications/") && path.endsWith(".desktop") &&
                path.none { it.code == 0 } && !path.removePrefix("usr/share/applications/").contains('/') &&
                path.toByteArray(Charsets.UTF_8).size <= "usr/share/applications/".length + 255)
        }
        return DetailsPage(parseDetails(obj), generation, obj.getString("epoch"), offset, next as Int?, total)
    }

    fun parseDetails(obj: JSONObject): PkgInfo = parsePkg(obj)

    internal data class PlanPage(val plan: PkgPlan, val offset: Int, val nextOffset: Int?, val totalItems: Int)

    internal fun parsePlanPage(obj: JSONObject): PlanPage {
        for (field in listOf("tx", "planHash")) {
            require(obj.get(field) is String && obj.getString(field).isNotBlank())
        }
        require(obj.getString("tx").length <= 63 && obj.getString("planHash").length <= 95)
        val generation = obj.get("generation")
        val offset = obj.get("offset")
        val total = obj.get("totalItems")
        require(generation is Int && generation >= 0)
        require(total is Int && total in 0..MAX_PACKAGES && offset is Int && offset in 0..total)
        require(obj.has("nextOffset"))
        val next = if (obj.isNull("nextOffset")) null else obj.get("nextOffset")
        require(next == null || next is Int && next > offset && next <= total)
        for (field in listOf("downloadBytes", "installBytes")) {
            val value = obj.get(field)
            require((value is Int || value is Long) && (value as Number).toLong() >= 0)
        }
        require(obj.get("unknownSizes") is Boolean)
        val count = listOf("adds", "upgrades", "removes").sumOf { obj.getJSONArray(it).length() }
        require(count <= PAGE_SIZE && offset + count <= total)
        return PlanPage(parsePlan(obj), offset, next as Int?, total)
    }

    fun parsePlan(obj: JSONObject): PkgPlan {
        fun list(key: String): List<PkgInfo> {
            val arr = obj.optJSONArray(key) ?: JSONArray()
            return (0 until arr.length()).map { i -> parsePkg(arr.getJSONObject(i)) }
        }
        return PkgPlan(
            tx = obj.getString("tx"),
            generation = obj.getInt("generation"),
            planHash = obj.getString("planHash"),
            adds = list("adds"),
            upgrades = list("upgrades"),
            removes = list("removes"),
            downloadBytes = obj.optLong("downloadBytes"),
            installBytes = obj.optLong("installBytes"),
            unknownSizes = obj.optBoolean("unknownSizes"),
        )
    }

    fun parseEvent(obj: JSONObject): PkgEvent {
        val percent = if (!obj.has("percent") || obj.isNull("percent")) {
            null
        } else {
            obj.getInt("percent")
        }
        return PkgEvent(
            tx = obj.optString("tx"),
            phase = obj.optString("phase"),
            percent = percent,
            bytes = obj.optLong("bytes"),
            totalBytes = obj.optLong("totalBytes"),
            packageName = obj.optString("package"),
            message = obj.optString("message"),
        )
    }

    fun parseTx(obj: JSONObject): PkgTxSnapshot {
        require(obj.get("tx") is String && obj.get("phase") is String) { "invalid transaction identity" }
        require(obj.get("cancelRequested") is Boolean && obj.get("busy") is Boolean) { "invalid transaction flags" }
        val generation = obj.get("generation")
        require(generation is Int && generation >= 0) { "invalid transaction generation" }
        val phase = obj.getString("phase")
        require(phase in setOf("Idle", "Resolving", "AwaitingConfirmation", "Downloading", "Verifying",
            "LoadingPackages", "PreparingInstall", "Committing", "PostProcessing", "PostProcessingFailed",
            "Completed", "Failed", "RecoveryRequired", "Cancelled")) { "unknown transaction phase" }
        val tx = obj.getString("tx")
        require(tx.length <= 63 && (phase in setOf("Idle", "Resolving") || tx.isNotBlank())) { "invalid transaction identity" }
        return PkgTxSnapshot(tx, phase, obj.getBoolean("cancelRequested"), obj.getBoolean("busy"), generation)
    }

    fun parseRecovery(obj: JSONObject): PkgRecoveryState = PkgRecoveryState(
        recoveryRequired = obj.optBoolean("recoveryRequired"),
        detail = obj.optString("detail"),
    )

    fun parseCancelDeferred(obj: JSONObject): Boolean = obj.optBoolean("deferred")
}
