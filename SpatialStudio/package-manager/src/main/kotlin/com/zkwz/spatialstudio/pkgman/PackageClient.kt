package com.zkwz.spatialstudio.pkgman

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class PkgInfo(
    val name: String,
    val version: String,
    val description: String,
    val installed: Boolean,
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
)

sealed class PkgResult<out T> {
    data class Ok<T>(val value: T) : PkgResult<T>()
    data class Err(val code: ErrorCode, val detail: String) : PkgResult<Nothing>()
}

/**
 * Host client for `/run/spatialdesktop/package.sock`. One in-flight request.
 * Opening a terminal never calls this.
 */
class PackageClient(private val socketPath: () -> File) {
    private val mutex = Mutex()

    suspend fun listInstalled(): PkgResult<List<PkgInfo>> = rpc("list_installed") { parsePackages(it) }

    suspend fun search(query: String): PkgResult<List<PkgInfo>> =
        rpc("search", JSONObject().put("query", query)) { parsePackages(it) }

    suspend fun planInstall(packages: List<String>): PkgResult<PkgPlan> =
        rpc("plan_install", JSONObject().put("packages", JSONArray(packages))) { parsePlan(it) }

    suspend fun planRemove(packages: List<String>): PkgResult<PkgPlan> =
        rpc("plan_remove", JSONObject().put("packages", JSONArray(packages))) { parsePlan(it) }

    suspend fun planSysupgrade(): PkgResult<PkgPlan> = rpc("plan_sysupgrade") { parsePlan(it) }

    suspend fun commit(plan: PkgPlan): PkgResult<Unit> =
        rpc(
            "commit",
            JSONObject()
                .put("tx", plan.tx)
                .put("generation", plan.generation)
                .put("planHash", plan.planHash),
        ) { Unit }

    suspend fun recoveryState(): PkgResult<Boolean> = rpc("get_recovery_state") {
        it.optBoolean("recoveryRequired")
    }

    private suspend fun <T> rpc(
        op: String,
        extra: JSONObject = JSONObject(),
        parse: (JSONObject) -> T,
    ): PkgResult<T> = mutex.withLock {
        withContext(Dispatchers.IO) {
            val id = "pkg-" + UUID.randomUUID().toString()
            val req = JSONObject()
                .put("v", 1)
                .put("id", id)
                .put("op", op)
            extra.keys().forEach { req.put(it, extra.get(it)) }
            try {
                val sock = LocalSocket()
                sock.connect(
                    LocalSocketAddress(socketPath().absolutePath, LocalSocketAddress.Namespace.FILESYSTEM),
                    3_000,
                )
                sock.soTimeout = 120_000
                sock.outputStream.write((req.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
                sock.outputStream.flush()
                val reader = BufferedReader(InputStreamReader(sock.inputStream, StandardCharsets.UTF_8))
                val line = reader.readLine() ?: return@withContext PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "empty")
                sock.close()
                val obj = JSONObject(line)
                if (obj.optInt("v", -1) != 1) {
                    return@withContext PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "bad v")
                }
                if (!obj.optBoolean("ok", false)) {
                    val code = ErrorCode(obj.optInt("errorCode", 7001))
                    StructuredLog.event(
                        LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                        result = "error", errorCode = code,
                        fields = mapOf("op" to op, "detail" to obj.optString("detail")),
                    )
                    return@withContext PkgResult.Err(code, obj.optString("detail"))
                }
                PkgResult.Ok(parse(obj))
            } catch (e: Exception) {
                PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, e.message ?: "socket")
            }
        }
    }

    private fun parsePackages(obj: JSONObject): List<PkgInfo> {
        val arr = obj.optJSONArray("packages") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            PkgInfo(o.getString("name"), o.optString("version"), o.optString("description"), o.optBoolean("installed"))
        }
    }

    private fun parsePlan(obj: JSONObject): PkgPlan {
        fun arr(key: String) = obj.optJSONArray(key) ?: JSONArray()
        fun list(key: String) = (0 until arr(key).length()).map { i ->
            val o = arr(key).getJSONObject(i)
            PkgInfo(o.getString("name"), o.optString("version"), "", true)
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
        )
    }
}
