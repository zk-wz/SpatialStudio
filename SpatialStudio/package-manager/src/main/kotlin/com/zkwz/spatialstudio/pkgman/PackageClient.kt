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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

sealed class PkgResult<out T> {
    data class Ok<T>(val value: T) : PkgResult<T>()
    data class Err(val code: ErrorCode, val detail: String) : PkgResult<Nothing>()
}

/**
 * Host client for `/run/spatialdesktop/package.sock`. One in-flight mutating
 * request. `getTx` uses a short independent connection so it can land while
 * commit is in flight. Opening a terminal never calls this.
 */
class PackageClient(private val socketPath: () -> File) {
    private val mutex = Mutex()

    suspend fun listInstalled(): PkgResult<List<PkgInfo>> =
        lockedRpc("list_installed") { PackageCodec.parsePackages(it) }

    suspend fun search(query: String): PkgResult<List<PkgInfo>> =
        lockedRpc("search", JSONObject().put("query", query)) { PackageCodec.parsePackages(it) }

    suspend fun getDetails(name: String): PkgResult<PkgInfo> =
        lockedRpc("get_details", JSONObject().put("name", name)) { PackageCodec.parseDetails(it) }

    suspend fun planInstall(packages: List<String>): PkgResult<PkgPlan> =
        lockedRpc(
            "plan_install",
            JSONObject().put("packages", JSONArray(packages)),
            timeoutMs = PLAN_TIMEOUT_MS,
        ) { PackageCodec.parsePlan(it) }

    suspend fun planRemove(packages: List<String>): PkgResult<PkgPlan> =
        lockedRpc(
            "plan_remove",
            JSONObject().put("packages", JSONArray(packages)),
            timeoutMs = PLAN_TIMEOUT_MS,
        ) { PackageCodec.parsePlan(it) }

    suspend fun planSysupgrade(): PkgResult<PkgPlan> =
        lockedRpc("plan_sysupgrade", timeoutMs = PLAN_TIMEOUT_MS) { PackageCodec.parsePlan(it) }

    suspend fun commit(plan: PkgPlan, onEvent: (PkgEvent) -> Unit = {}): PkgResult<Unit> =
        lockedRpc(
            "commit",
            JSONObject()
                .put("tx", plan.tx)
                .put("generation", plan.generation)
                .put("planHash", plan.planHash),
            timeoutMs = COMMIT_TIMEOUT_MS,
            onEvent = onEvent,
        ) { }

    suspend fun cancel(tx: String): PkgResult<Boolean> = withContext(Dispatchers.IO) {
        rpcUnlocked(
            "cancel",
            JSONObject().put("tx", tx),
            timeoutMs = SHORT_TIMEOUT_MS,
        ) { PackageCodec.parseCancelDeferred(it) }
    }

    suspend fun getTx(): PkgResult<PkgTxSnapshot> = withContext(Dispatchers.IO) {
        rpcUnlocked("get_tx", timeoutMs = SHORT_TIMEOUT_MS) { PackageCodec.parseTx(it) }
    }

    suspend fun recoveryState(): PkgResult<PkgRecoveryState> =
        lockedRpc("get_recovery_state") { PackageCodec.parseRecovery(it) }

    private suspend fun <T> lockedRpc(
        op: String,
        extra: JSONObject = JSONObject(),
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        onEvent: ((PkgEvent) -> Unit)? = null,
        parse: (JSONObject) -> T,
    ): PkgResult<T> = mutex.withLock {
        withContext(Dispatchers.IO) {
            rpcUnlocked(op, extra, timeoutMs, onEvent, parse)
        }
    }

    private fun <T> rpcUnlocked(
        op: String,
        extra: JSONObject = JSONObject(),
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        onEvent: ((PkgEvent) -> Unit)? = null,
        parse: (JSONObject) -> T,
    ): PkgResult<T> {
        val id = "pkg-" + UUID.randomUUID().toString()
        val req = JSONObject()
            .put("v", PackageCodec.PROTOCOL_V)
            .put("id", id)
            .put("op", op)
        extra.keys().forEach { req.put(it, extra.get(it)) }
        val address = LocalSocketAddress(
            socketPath().absolutePath,
            LocalSocketAddress.Namespace.FILESYSTEM,
        )
        // PICO LocalSocket.connect(address, timeout) throws
        // UnsupportedOperationException("socket"). Match RuntimeSupervisor:
        // untimed connect + retry. A connected LocalSocket cannot be reused.
        var sock: LocalSocket? = null
        val deadline = System.currentTimeMillis() + CONNECT_TIMEOUT_MS
        var last: Exception? = null
        while (sock == null && System.currentTimeMillis() < deadline) {
            val candidate = LocalSocket()
            try {
                candidate.connect(address)
                sock = candidate
            } catch (e: Exception) {
                last = e
                try {
                    candidate.close()
                } catch (_: Exception) {
                }
                Thread.sleep(150)
            }
        }
        if (sock == null) {
            val detail = last?.let { it.javaClass.simpleName + ": " + (it.message ?: "socket") } ?: "connect"
            StructuredLog.event(
                LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                result = "error", errorCode = ErrorCode.PKG_PROTOCOL_ERROR,
                fields = mapOf("op" to op, "detail" to detail, "path" to socketPath().absolutePath),
            )
            return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, detail)
        }
        try {
            sock.soTimeout = timeoutMs
            sock.outputStream.write((req.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            sock.outputStream.flush()
            val reader = BufferedReader(InputStreamReader(sock.inputStream, StandardCharsets.UTF_8))
            while (true) {
                val line = reader.readLine()
                    ?: return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "empty")
                val obj = JSONObject(line)
                if (obj.optString("type") == "event") {
                    onEvent?.invoke(PackageCodec.parseEvent(obj))
                    continue
                }
                if (!PackageCodec.isProtocolOk(obj)) {
                    return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "bad v")
                }
                if (!obj.optBoolean("ok", false)) {
                    val code = ErrorCode(obj.optInt("errorCode", 7001))
                    StructuredLog.event(
                        LogLevel.INFO, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                        result = "error", errorCode = code,
                        fields = mapOf("op" to op, "detail" to obj.optString("detail")),
                    )
                    return PkgResult.Err(code, obj.optString("detail"))
                }
                return PkgResult.Ok(parse(obj))
            }
            error("unreachable")
        } catch (e: Exception) {
            val detail = e.javaClass.simpleName + ": " + (e.message ?: "socket")
            StructuredLog.event(
                LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                result = "error", errorCode = ErrorCode.PKG_PROTOCOL_ERROR,
                fields = mapOf(
                    "op" to op,
                    "detail" to detail,
                    "path" to socketPath().absolutePath,
                ),
            )
            return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, detail)
        } finally {
            try {
                sock.close()
            } catch (_: Exception) {
            }
        }
    }

    companion object {
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val SHORT_TIMEOUT_MS = 5_000
        private const val DEFAULT_TIMEOUT_MS = 120_000
        private const val PLAN_TIMEOUT_MS = 180_000
        private const val COMMIT_TIMEOUT_MS = 15 * 60 * 1000
    }
}
