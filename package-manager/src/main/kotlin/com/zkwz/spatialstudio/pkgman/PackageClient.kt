package com.zkwz.spatialstudio.pkgman

import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import android.net.LocalSocket
import android.net.LocalSocketAddress
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONException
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
class PackageClient internal constructor(
    private val socketPath: () -> File,
    private val connectionFactory: PackageConnectionFactory,
    private val commitRecoveryPollMs: Long,
    private val commitRecoveryTimeoutMs: Long,
    private val maxCommitEvents: Int = MAX_COMMIT_EVENTS,
    private val maxCommitStreamBytes: Long = MAX_COMMIT_STREAM_BYTES,
    private val responseNanoTime: () -> Long = System::nanoTime,
) {
    constructor(socketPath: () -> File) : this(
        socketPath = socketPath,
        connectionFactory = AndroidPackageConnectionFactory,
        commitRecoveryPollMs = COMMIT_RECOVERY_POLL_MS,
        commitRecoveryTimeoutMs = COMMIT_TIMEOUT_MS.toLong(),
    )

    init {
        require(maxCommitEvents >= 0 && maxCommitStreamBytes > 0)
        require(commitRecoveryTimeoutMs in 1..Int.MAX_VALUE.toLong())
    }

    private val mutex = Mutex()

    suspend fun listInstalled(): PkgResult<List<PkgInfo>> =
        listPaged("list_installed")

    suspend fun search(query: String): PkgResult<List<PkgInfo>> =
        listPaged("search", JSONObject().put("query", query))

    private suspend fun listPaged(op: String, extra: JSONObject = JSONObject()): PkgResult<List<PkgInfo>> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val operationDeadline = PackageReadDeadline(DEFAULT_TIMEOUT_MS, responseNanoTime)
                val packages = mutableListOf<PkgInfo>()
                var generation: Int? = null
                var epoch: String? = null
                var offset = 0
                while (true) {
                    extra.put("offset", offset)
                    if (generation != null) extra.put("generation", generation).put("epoch", epoch)
                    val result = rpcUnlocked(op, extra, operationDeadline = operationDeadline) { PackageCodec.parsePage(it) }
                    if (result is PkgResult.Err) return@withLock result
                    val page = (result as PkgResult.Ok).value
                    if (page.offset != offset || (generation != null &&
                            (page.generation != generation || page.epoch != epoch))) {
                        return@withLock PkgResult.Err(ErrorCode.PKG_PLAN_STALE, "package snapshot changed")
                    }
                    generation = page.generation
                    epoch = page.epoch
                    if (packages.size + page.packages.size > PackageCodec.MAX_PACKAGES ||
                        (page.nextOffset != null && (page.packages.isEmpty() ||
                            page.nextOffset != offset + page.packages.size))) {
                        return@withLock PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "invalid package page progression")
                    }
                    packages += page.packages
                    if (page.nextOffset == null) return@withLock PkgResult.Ok(packages.toList())
                    offset = page.nextOffset
                }
                error("unreachable")
            }
        }

    suspend fun getDetails(name: String): PkgResult<PkgInfo> = withContext(Dispatchers.IO) {
        mutex.withLock {
            val operationDeadline = PackageReadDeadline(DEFAULT_TIMEOUT_MS, responseNanoTime)
            var offset = 0
            var first: PackageCodec.DetailsPage? = null
            val files = mutableListOf<String>()
            while (true) {
                val request = JSONObject().put("name", name).put("offset", offset)
                first?.let { request.put("generation", it.generation).put("epoch", it.epoch) }
                val result = rpcUnlocked("get_details", request, operationDeadline = operationDeadline) { PackageCodec.parseDetailsPage(it) }
                if (result is PkgResult.Err) return@withLock result
                val page = (result as PkgResult.Ok).value
                val initial = first ?: page.also { first = it }
                if (page.offset != offset || page.generation != initial.generation || page.epoch != initial.epoch ||
                    page.totalFiles != initial.totalFiles || page.info.name != name ||
                    page.info.copy(desktopFiles = emptyList()) != initial.info.copy(desktopFiles = emptyList())) {
                    return@withLock PkgResult.Err(ErrorCode.PKG_PLAN_STALE, "package details changed")
                }
                val end = offset + page.info.desktopFiles.size
                if ((page.nextOffset == null && end != initial.totalFiles) ||
                    (page.nextOffset != null && (end == offset || page.nextOffset != end || end >= initial.totalFiles))) {
                    return@withLock PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "invalid details page progression")
                }
                files += page.info.desktopFiles
                if (page.nextOffset == null) return@withLock PkgResult.Ok(initial.info.copy(desktopFiles = files.toList()))
                offset = page.nextOffset
            }
            error("unreachable")
        }
    }

    suspend fun planInstall(packages: List<String>): PkgResult<PkgPlan> =
        planPaged("plan_install", JSONObject().put("packages", JSONArray(packages)))

    suspend fun planRemove(packages: List<String>): PkgResult<PkgPlan> =
        planPaged("plan_remove", JSONObject().put("packages", JSONArray(packages)))

    suspend fun planSysupgrade(): PkgResult<PkgPlan> = planPaged("plan_sysupgrade")

    private suspend fun planPaged(op: String, extra: JSONObject = JSONObject()): PkgResult<PkgPlan> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val operationDeadline = PackageReadDeadline(PLAN_TIMEOUT_MS, responseNanoTime)
                var result = rpcUnlocked(op, extra, timeoutMs = PLAN_TIMEOUT_MS, operationDeadline = operationDeadline) { PackageCodec.parsePlanPage(it) }
                if (result is PkgResult.Err) return@withLock result
                val first = (result as PkgResult.Ok).value
                val identity = first.plan
                val adds = mutableListOf<PkgInfo>()
                val upgrades = mutableListOf<PkgInfo>()
                val removes = mutableListOf<PkgInfo>()
                var offset = 0
                while (true) {
                    if (result is PkgResult.Err) return@withLock result
                    val page = (result as PkgResult.Ok).value
                    val plan = page.plan
                    if (page.offset != offset || page.totalItems != first.totalItems ||
                        plan.tx != identity.tx || plan.generation != identity.generation ||
                        plan.planHash != identity.planHash || plan.downloadBytes != identity.downloadBytes ||
                        plan.installBytes != identity.installBytes || plan.unknownSizes != identity.unknownSizes) {
                        return@withLock PkgResult.Err(ErrorCode.PKG_PLAN_STALE, "plan snapshot changed")
                    }
                    val count = plan.adds.size + plan.upgrades.size + plan.removes.size
                    val end = offset + count
                    if ((page.nextOffset == null && end != first.totalItems) ||
                        (page.nextOffset != null && (count == 0 || page.nextOffset != end || end >= first.totalItems))) {
                        return@withLock PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "invalid plan page progression")
                    }
                    adds += plan.adds
                    upgrades += plan.upgrades
                    removes += plan.removes
                    if (page.nextOffset == null) {
                        return@withLock PkgResult.Ok(identity.copy(adds = adds.toList(),
                            upgrades = upgrades.toList(), removes = removes.toList()))
                    }
                    offset = page.nextOffset
                    result = rpcUnlocked("get_plan_page", JSONObject().put("tx", identity.tx)
                        .put("generation", identity.generation).put("planHash", identity.planHash)
                        .put("offset", offset), operationDeadline = operationDeadline) { PackageCodec.parsePlanPage(it) }
                }
                error("unreachable")
            }
        }

    suspend fun commit(plan: PkgPlan, onEvent: (PkgEvent) -> Unit = {}): PkgResult<Unit> =
        submitPlan("commit", plan, onEvent)

    suspend fun commitRepair(plan: PkgPlan, onEvent: (PkgEvent) -> Unit): PkgResult<Unit> =
        submitPlan("commit_repair", plan, onEvent)

    private suspend fun submitPlan(op: String, plan: PkgPlan, onEvent: (PkgEvent) -> Unit): PkgResult<Unit> =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val result = rpcUnlocked(
                    op,
                    JSONObject()
                        .put("tx", plan.tx)
                        .put("generation", plan.generation)
                        .put("planHash", plan.planHash),
                    timeoutMs = COMMIT_TIMEOUT_MS,
                    onEvent = onEvent,
                ) { }
                if (result !is PkgResult.Err || result.code != ErrorCode.PKG_PROTOCOL_ERROR) {
                    return@withLock result
                }
                recoverCommit(plan.tx, result)
            }
        }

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

    /** Explicit user-confirmed release; ordinary package calls never remove locks. */
    suspend fun repairLock(): PkgResult<Unit> = lockedRpc("repair_lock") { }
    suspend fun repairInstall(): PkgResult<Unit> = lockedRpc("repair_install") { }

    suspend fun retryPostprocessing(tx: String): PkgResult<Unit> =
        lockedRpc("retry_postprocessing", JSONObject().put("tx", tx)) { }

    private suspend fun <T> lockedRpc(
        op: String,
        extra: JSONObject = JSONObject(),
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        onEvent: ((PkgEvent) -> Unit)? = null,
        parse: (JSONObject) -> T,
    ): PkgResult<T> = mutex.withLock {
        withContext(Dispatchers.IO) {
            rpcUnlocked(op, extra, timeoutMs, onEvent, parse = parse)
        }
    }

    private fun <T> rpcUnlocked(
        op: String,
        extra: JSONObject = JSONObject(),
        timeoutMs: Int = DEFAULT_TIMEOUT_MS,
        onEvent: ((PkgEvent) -> Unit)? = null,
        operationDeadline: PackageReadDeadline? = null,
        parse: (JSONObject) -> T,
    ): PkgResult<T> {
        val id = "pkg-" + UUID.randomUUID().toString()
        val req = JSONObject()
            .put("v", PackageCodec.PROTOCOL_V)
            .put("id", id)
            .put("op", op)
        extra.keys().forEach { req.put(it, extra.get(it)) }
        val path = socketPath()
        val operationBudget = operationDeadline ?: PackageReadDeadline(timeoutMs, responseNanoTime)
        val connection = try {
            connectionFactory.connect(path, minOf(CONNECT_TIMEOUT_MS, operationBudget.remainingTimeoutMs()))
        } catch (e: Exception) {
            val detail = e.javaClass.simpleName + ": " + (e.message ?: "socket")
            StructuredLog.event(
                LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                result = "error", errorCode = ErrorCode.PKG_PROTOCOL_ERROR,
                fields = mapOf("op" to op, "detail" to detail, "path" to path.absolutePath),
            )
            return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, detail)
        }
        try {
            val deadline = operationBudget.forConnection(timeoutMs, connection::setReadTimeout)
            deadline.beforeBlockingRead()
            connection.output.write((req.toString() + "\n").toByteArray(StandardCharsets.UTF_8))
            connection.output.flush()
            deadline.check()
            val isCommit = op == "commit" || op == "commit_repair"
            val reader = PackageResponseReader(connection.input,
                if (isCommit) maxCommitStreamBytes else PackageResponseReader.MAX_PAYLOAD_BYTES.toLong() + 1, deadline)
            var eventCount = 0
            while (true) {
                val line = reader.readLine()
                    ?: return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "empty")
                PackageJsonBounds.check(line)
                val obj = JSONObject(line)
                deadline.check()
                if (!PackageCodec.isProtocolOk(obj)) {
                    return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "bad v")
                }
                if (obj.optString("id") != id) {
                    return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "request id mismatch")
                }
                if (obj.optString("type") == "event") {
                    if (!isCommit || obj.optString("tx") != extra.optString("tx")) {
                        return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "unexpected transaction event")
                    }
                    if (eventCount == maxCommitEvents) {
                        return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "package event budget exceeded")
                    }
                    eventCount++
                    onEvent?.invoke(PackageCodec.parseEvent(obj))
                    continue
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
                val parsed = parse(obj)
                deadline.check()
                return PkgResult.Ok(parsed)
            }
            error("unreachable")
        } catch (e: Exception) {
            // Android JSONException may embed the entire response in its message.
            val detail = if (e is JSONException) "invalid package JSON"
                else e.javaClass.simpleName + ": " + (e.message ?: "socket")
            StructuredLog.event(
                LogLevel.WARN, Component.RUNTIME_SUPERVISOR, Events.GUEST_CMD_LAUNCH,
                result = "error", errorCode = ErrorCode.PKG_PROTOCOL_ERROR,
                fields = mapOf(
                    "op" to op,
                    "detail" to detail,
                    "path" to path.absolutePath,
                ),
            )
            return PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, detail)
        } finally {
            try {
                connection.close()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun recoverCommit(
        tx: String,
        original: PkgResult.Err,
    ): PkgResult<Unit> {
        val operationDeadline = PackageReadDeadline(commitRecoveryTimeoutMs.toInt(), responseNanoTime)
        while (!operationDeadline.isExpired()) {
            val snapshot = withContext(Dispatchers.IO) {
                rpcUnlocked(
                    "get_tx",
                    timeoutMs = SHORT_TIMEOUT_MS,
                    operationDeadline = operationDeadline,
                ) { PackageCodec.parseTx(it) }
            }
            if (snapshot is PkgResult.Ok) {
                val state = snapshot.value
                if (state.tx != tx) return original
                if (!state.busy) when (state.phase) {
                    "Completed" -> return PkgResult.Ok(Unit)
                    "Cancelled" -> return PkgResult.Err(ErrorCode.PKG_CANCELLED, "cancelled")
                    "RecoveryRequired" -> {
                        return PkgResult.Err(ErrorCode.PKG_RECOVERY_REQUIRED, "recovery required")
                    }
                    "Failed" -> return PkgResult.Err(ErrorCode.PKG_COMMIT_FAILED, "commit failed")
                    "PostProcessingFailed" -> return PkgResult.Err(ErrorCode.PKG_COMMIT_FAILED,
                        "packages installed but upgrade exclusions could not be saved")
                    "Downloading", "Verifying", "LoadingPackages", "PreparingInstall", "Committing", "PostProcessing" -> Unit
                    else -> return original
                }
            }
            if (commitRecoveryPollMs > 0 && !operationDeadline.isExpired()) {
                val remaining = runCatching { operationDeadline.remainingTimeoutMs().toLong() }.getOrDefault(0)
                if (remaining > 0) delay(minOf(commitRecoveryPollMs, remaining))
            }
        }
        return PkgResult.Err(
            ErrorCode.PKG_PROTOCOL_ERROR,
            "${original.detail}; commit recovery timed out for $tx",
        )
    }

    companion object {
        private const val MAX_COMMIT_EVENTS = 100_000
        private const val MAX_COMMIT_STREAM_BYTES = 64L * 1024 * 1024
        private const val CONNECT_TIMEOUT_MS = 8_000
        private const val SHORT_TIMEOUT_MS = 5_000
        private const val DEFAULT_TIMEOUT_MS = 120_000
        private const val PLAN_TIMEOUT_MS = 180_000
        private const val COMMIT_TIMEOUT_MS = 15 * 60 * 1000
        private const val COMMIT_RECOVERY_POLL_MS = 250L
    }
}

internal interface PackageConnection : Closeable {
    val input: InputStream
    val output: OutputStream
    fun setReadTimeout(timeoutMs: Int)
}

internal fun interface PackageConnectionFactory {
    fun connect(path: File, timeoutMs: Int): PackageConnection
}

internal object AndroidPackageConnectionFactory : PackageConnectionFactory {
    override fun connect(path: File, timeoutMs: Int): PackageConnection {
        val address = LocalSocketAddress(
            path.absolutePath,
            LocalSocketAddress.Namespace.FILESYSTEM,
        )
        // LocalSocket.connect(address, timeout) is unsupported. SO_TIMEOUT sets
        // both kernel receive/send timeouts, including a full AF_UNIX accept queue.
        val budget = PackageReadDeadline(timeoutMs)
        var last: Exception? = null
        while (!budget.isExpired()) {
            val candidate = LocalSocket()
            try {
                // The stream getter creates the FD before setSoTimeout; the setter
                // alone does not create it. No input is consumed here.
                candidate.inputStream
                candidate.soTimeout = budget.remainingTimeoutMs()
                candidate.connect(address)
                budget.check()
                return AndroidPackageConnection(candidate)
            } catch (e: Exception) {
                last = e
                runCatching { candidate.close() }
                if (!budget.isExpired()) {
                    Thread.sleep(minOf(150, budget.remainingTimeoutMs()).toLong())
                }
            }
        }
        throw last ?: IllegalStateException("connect")
    }
}

private class AndroidPackageConnection(
    private val socket: LocalSocket,
) : PackageConnection {
    override val input: InputStream get() = socket.inputStream
    override val output: OutputStream get() = socket.outputStream
    override fun setReadTimeout(timeoutMs: Int) {
        socket.soTimeout = timeoutMs
    }
    override fun close() = socket.close()
}
