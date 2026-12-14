package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.pkgman.PkgEvent
import com.zkwz.spatialstudio.pkgman.PkgPlan
import com.zkwz.spatialstudio.pkgman.PkgResult
import com.zkwz.spatialstudio.pkgman.PkgTxSnapshot
import com.zkwz.spatialstudio.pkgman.PkgRecoveryState
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal class StorePreparationException(val feedback: String) : RuntimeException()

/** Application-owned transaction state; no Activity, Surface or guest execution policy. */
internal class StoreTransactions(
    private val scope: CoroutineScope,
    private val ready: suspend () -> Boolean,
    private val commit: suspend (PkgPlan, (PkgEvent) -> Unit) -> PkgResult<Unit>,
    private val cancel: suspend (String) -> PkgResult<Boolean>,
    private val snapshot: suspend () -> PkgResult<PkgTxSnapshot>,
    private val afterCommit: suspend () -> Unit,
    private val beforeCommit: suspend (PkgPlan) -> Unit = {},
    private val repairLock: suspend () -> PkgResult<Unit> = {
        PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "lock repair unavailable")
    },
    private val recovery: suspend () -> PkgResult<PkgRecoveryState> = {
        PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "recovery unavailable")
    },
    private val retryPostprocessing: suspend (String) -> PkgResult<Unit> = {
        PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "postprocessing unavailable")
    },
    private val clearFailedDownload: suspend (StoreItemSnapshot?) -> Unit = {},
) {
    private data class RetryPlan(val request: Long, val kind: StoreTxState.Kind,
        val item: StoreItemSnapshot?, val op: suspend () -> PkgResult<PkgPlan>)
    @Volatile private var retryPlan: RetryPlan? = null
    private val serial = AtomicLong()
    private val state = MutableStateFlow(StoreTxState.EMPTY)
    val tx = state.asStateFlow()
    private val admission = Any()
    private var maintenance = false
    private var workers = 0

    /** Reject busy work immediately; never queue a delayed stop behind a package operation. */
    suspend fun <T : Any> withMaintenance(action: suspend () -> T): T? {
        synchronized(admission) {
            if (maintenance || workers != 0 || state.value.inFlight) return null
            maintenance = true
        }
        return try { action() } finally {
            synchronized(admission) { maintenance = false }
        }
    }

    // Remote terminal events may arrive before commit/cancel calls return. Keep those calls owned.
    private fun launchWork(block: suspend () -> Unit) {
        synchronized(admission) {
            if (maintenance) return
            workers++
        }
        scope.launch { block() }.invokeOnCompletion {
            synchronized(admission) { workers-- }
        }
    }

    private fun admit(expected: StoreTxState, next: StoreTxState): Boolean = synchronized(admission) {
        !maintenance && workers == 0 && state.compareAndSet(expected, next)
    }

    fun reject(kind: StoreTxState.Kind, item: StoreItemSnapshot?, message: String) {
        state.update { old ->
            if (old.inFlight) old else StoreTxState(kind = kind, item = item,
                phase = "Failed", error = message, message = message)
        }
    }

    fun preparationProgress(phase: String, bytes: Long, total: Long) {
        state.update { current ->
            if (current.phase != "Planning" || current.cancelRequested) current
            else current.copy(message = when (phase) {
                "Unpacking" -> "正在解包并校验安装包…"
                "Verifying" -> "正在校验安装包 SHA-256…"
                else -> "正在下载安装包 · ${bytes / (1024 * 1024)} / ${total / (1024 * 1024)} MiB"
            })
        }
    }

    fun plan(kind: StoreTxState.Kind, item: StoreItemSnapshot?, op: suspend () -> PkgResult<PkgPlan>) {
        val old = state.value
        if (old.inFlight) return
        beginPlan(old, RetryPlan(0, kind, item, op))
    }

    private fun beginPlan(old: StoreTxState, intent: RetryPlan, redownload: Boolean = false) {
        val kind = intent.kind
        val item = intent.item
        val op = intent.op
        val initial = StoreTxState(kind = kind, item = item, phase = "Planning",
            message = if (kind.removesPackage) "正在准备卸载…" else "正在解析依赖…", requestToken = serial.incrementAndGet())
        if (!admit(old, initial)) return
        retryPlan = intent.copy(request = initial.requestToken)
        launchWork {
            try {
                if (redownload) clearFailedDownload(item)
                if (!ready()) {
                    change(initial.requestToken) { if (it.cancelRequested) it.copy(phase = "Cancelled", error = null, message = "已取消")
                        else it.copy(phase = "Failed", error = "无法准备包服务", message = "无法准备包服务", retryAction = StoreRetryAction.RECONNECT) }
                    return@launchWork
                }
                if (state.value.cancelRequested) {
                    change(initial.requestToken) { it.copy(phase = "Cancelled", message = "已取消") }
                    return@launchWork
                }
                when (val result = op()) {
                    is PkgResult.Ok -> {
                        change(initial.requestToken) { it.copy(plan = result.value,
                            phase = if (it.cancelRequested) "Cancelling" else "ReadyToCommit",
                            message = StoreController.planSummary(result.value), error = null) }
                        if (state.value.cancelRequested) cancelPlan(initial.requestToken, result.value.tx, awaiting = true)
                        else {
                            val planned = state.value
                            if (planned.requestToken == initial.requestToken) submit(planned)
                        }
                    }
                    is PkgResult.Err -> fail(initial.requestToken, result)
                }
            } catch (e: CancellationException) { throw e
            } catch (error: Exception) {
                com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
                    com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,
                    com.zkwz.spatialstudio.diagnostics.Component.APP_SHELL,
                    com.zkwz.spatialstudio.diagnostics.Events.PACKAGE_TRANSACTION_FAILURE,
                    result = "error", fields = mapOf("stage" to "planning",
                        "exception" to error.javaClass.simpleName,
                        "location" to (error.stackTrace.firstOrNull()?.let { "${it.className}:${it.lineNumber}" } ?: "unknown")))
                change(initial.requestToken) { if (it.cancelRequested) it.copy(phase = "Cancelled", error = null, message = "已取消")
                    else {
                        val feedback = if (redownload && error is com.zkwz.spatialstudio.pkgman.ProjectRepositoryArchiveException &&
                            error !is com.zkwz.spatialstudio.pkgman.ProjectRepositoryHashMismatchException)
                            "重新下载后仍无法解析安装包，请检查应用来源" else preparationFeedback(error) ?: "无法创建计划"
                        it.copy(phase = "Failed", error = feedback, message = feedback, retryAction = preparationRetry(error))
                    } }
            }
        }
    }

    private fun submit(current: StoreTxState) {
        val plan = current.plan ?: return
        if (current.phase != "ReadyToCommit" || current.cancelRequested) return
        if (!state.compareAndSet(current, current.copy(phase = "Downloading", commitSubmitted = false,
                message = if (current.kind.removesPackage) "正在卸载…" else "正在提交…", error = null))) return
        launchWork {
            try {
                beforeCommit(plan)
                if (!markCommitSubmitted(current.requestToken)) {
                    cancelPlan(current.requestToken, plan.tx, awaiting = true)
                    return@launchWork
                }
                when (val result = commit(plan) { event ->
                    if (event.tx == plan.tx) change(current.requestToken) {
                        if (it.phase in StoreTxState.TERMINAL_PHASES || it.phase in setOf("Reindexing", "RecoveryRequired", "PostProcessingFailed", "RetryingPostprocessing")) it
                        else it.copy(event = event, phase = event.phase.ifEmpty { it.phase },
                            message = if (it.cancelRequested) "等待取消终态 · ${StoreController.eventLabel(event, it.kind)}" else StoreController.eventLabel(event, it.kind))
                    }
                }) {
                    is PkgResult.Ok -> reindex(current.requestToken)
                    is PkgResult.Err -> fail(current.requestToken, result)
                }
            } catch (e: CancellationException) { throw e
            } catch (failure: Exception) {
                if (!state.value.commitSubmitted) {
                    val cancelled = state.value.cancelRequested
                    val released = try { cancel(plan.tx)
                    } catch (e: CancellationException) { throw e
                    } catch (_: Exception) { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "无法联系包服务") }
                    change(current.requestToken) { latest ->
                        if (released is PkgResult.Ok && !released.value) latest.copy(
                            phase = if (cancelled) "Cancelled" else "Failed", plan = null,
                            error = if (cancelled) null else if (latest.kind.removesPackage) "卸载准备失败，请关闭应用并核对安装版本" else preparationFeedback(failure) ?: "安装包下载或校验失败",
                            message = if (cancelled) "已取消" else if (latest.kind.removesPackage) "卸载准备失败，请关闭应用并核对安装版本" else preparationFeedback(failure) ?: "安装包下载或校验失败",
                            retryAction = if (cancelled) StoreRetryAction.NONE else preparationRetry(failure))
                        else latest.copy(phase = "ReadyToCommit", cancelRequested = false,
                            error = "无法释放安装计划，请重试取消", message = "安装包下载未完成")
                    }
                } else change(current.requestToken) { it.copy(phase = "RecoveryRequired", error = "提交结果未知，请检查包服务状态", message = "需要恢复") }
            }
        }
    }

    private fun markCommitSubmitted(token: Long): Boolean {
        while (true) {
            val current = state.value
            if (current.requestToken != token || current.cancelRequested || current.phase != "Downloading") return false
            if (state.compareAndSet(current, current.copy(commitSubmitted = true))) return true
        }
    }

    fun cancelOrDismiss() {
        val current = state.value
        if (current.phase in StoreTxState.TERMINAL_PHASES) { dismiss(); return }
        if (!current.canCancel) return
        val requested = current.copy(cancelRequested = true,
            phase = if (current.phase == "ReadyToCommit") "Cancelling" else current.phase,
            message = "正在请求取消")
        if (!state.compareAndSet(current, requested)) return
        // Planning cannot identify the remote plan yet: keep it owned until the reply arrives.
        if (current.phase == "Downloading" && !current.commitSubmitted) return
        val id = current.plan?.tx ?: return
        launchWork { cancelPlan(current.requestToken, id, current.phase == "ReadyToCommit") }
    }

    private suspend fun cancelPlan(token: Long, id: String, awaiting: Boolean) {
        val result = try { cancel(id)
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) { PkgResult.Err(ErrorCode.PKG_PROTOCOL_ERROR, "无法联系包服务") }
        change(token) { latest ->
            if (latest.phase in StoreTxState.TERMINAL_PHASES || latest.phase in setOf("Reindexing", "RecoveryRequired", "PostProcessingFailed", "RetryingPostprocessing")) latest
            else when (result) {
                is PkgResult.Ok -> if (awaiting && !result.value) latest.copy(
                    phase = "Cancelled", plan = null, message = "已取消", error = null)
                else latest.copy(deferredCancel = result.value,
                    message = if (result.value) "将在安全点取消" else "取消请求已送达，等待事务终态")
                is PkgResult.Err -> latest.copy(cancelRequested = false,
                    phase = if (awaiting) "ReadyToCommit" else latest.phase,
                    error = "${result.code.code}: ${result.detail}", message = "无法取消")
            }
        }
    }

    fun dismiss(request: Long? = null) {
        val current = state.value
        if (request != null && request != current.requestToken) return
        if (current.phase !in StoreTxState.TERMINAL_PHASES && current.phase != "PostProcessingFailed") return
        if (state.compareAndSet(current, StoreTxState.EMPTY) && retryPlan?.request == current.requestToken) retryPlan = null
    }

    fun retry(request: Long) {
        val current = state.value
        val intent = retryPlan?.takeIf { it.request == request } ?: return
        if (current.requestToken != request || current.phase != "Failed" || current.retryAction == StoreRetryAction.NONE) return
        if (current.retryAction == StoreRetryAction.REDOWNLOAD) {
            admit(current, current.copy(phase = "DownloadRepairConfirmation"))
        } else beginPlan(current, intent)
    }

    fun dismissRedownload(request: Long) {
        val current = state.value
        if (current.requestToken == request && current.phase == "DownloadRepairConfirmation")
            state.compareAndSet(current, current.copy(phase = "Failed"))
    }

    fun confirmRedownload(request: Long) {
        val current = state.value
        val intent = retryPlan?.takeIf { it.request == request } ?: return
        if (current.requestToken == request && current.phase == "DownloadRepairConfirmation")
            beginPlan(current, intent, redownload = true)
    }

    fun retryPostprocessing(request: Long) {
        val current = state.value
        val plan = current.plan ?: return
        if (current.requestToken != request || current.phase != "PostProcessingFailed") return
        if (!admit(current, current.copy(phase = "RetryingPostprocessing", error = null, failureDetail = null,
                message = "正在补做安装收尾…"))) return
        launchWork {
            try {
                when (val result = retryPostprocessing(plan.tx)) {
                    is PkgResult.Ok -> reindex(request)
                    is PkgResult.Err -> change(request) { it.copy(phase = "PostProcessingFailed",
                        error = "${result.code.code}: ${result.detail}", message = "应用已安装，收尾未完成") }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) { change(request) { it.copy(phase = "PostProcessingFailed",
                error = "无法联系包服务", message = "应用已安装，收尾未完成") } }
        }
    }

    fun retryReindex() {
        val current = state.value
        if (!current.reindexFailed || current.phase != "Completed") return
        if (!admit(current, current.copy(phase = "Reindexing", message = "正在更新列表…", error = null))) return
        launchWork { reindex(current.requestToken) }
    }

    fun dismissLockRepair(request: Long) {
        val current = state.value
        if (current.requestToken == request && current.phase in setOf("LockRepairConfirmation", "LockRepairFailed"))
            state.compareAndSet(current, current.copy(phase = "Failed"))
    }

    /** A new confirmation authorizes only releasing the lock, never resending a commit. */
    fun repairLock(request: Long) {
        val current = state.value
        if (current.requestToken != request || current.phase !in setOf("LockRepairConfirmation", "LockRepairFailed")) return
        if (!admit(current, current.copy(phase = "RepairingLock", message = "正在释放安装锁…", error = null,
                lockRepairFailure = null, failureDetail = null))) return
        launchWork {
            try {
                when (val result = repairLock()) {
                    is PkgResult.Ok -> change(request) { it.copy(phase = "LockRepaired", plan = null,
                        error = null, message = "安装锁已释放，请重新执行原操作") }
                    is PkgResult.Err -> change(request) { it.copy(phase = "LockRepairFailed",
                        error = "${result.code.code}: ${result.detail}", message = "安装锁未释放，请稍后重试",
                        lockRepairFailure = lockRepairFailure(result)) }
                }
            } catch (cancelled: CancellationException) { throw cancelled
            } catch (_: Exception) {
                change(request) { it.copy(phase = "LockRepairFailed", error = "无法联系包服务",
                    message = "安装锁未释放，请稍后重试", lockRepairFailure = LockRepairFailure.SERVICE_UNAVAILABLE) }
            }
        }
    }

    /** Read only: never restarts the service or resubmits an uncertain commit. */
    fun checkTransaction() {
        val current = state.value
        if (current.phase != "RecoveryRequired" || current.checkingRecovery) return
        if (!state.compareAndSet(current, current.copy(checkingRecovery = true, message = "正在检查事务状态…",
                error = null, failureDetail = null))) return
        launchWork {
            try {
                if (current.plan == null && !current.commitSubmitted) {
                    when (val result = recovery()) {
                        is PkgResult.Err -> change(current.requestToken) { it.copy(error = "${result.code.code}: ${result.detail}", message = "无法查询包服务，请稍后重试") }
                        is PkgResult.Ok -> if (result.value.recoveryRequired) change(current.requestToken) {
                            it.copy(error = "7006: ${result.value.detail}", message = "包管理器需要按具体错误恢复，未重置环境")
                        } else when (val remote = snapshot()) {
                            is PkgResult.Ok -> if (!remote.value.busy) change(current.requestToken) {
                                it.copy(phase = "Failed", error = null, retryAction = StoreRetryAction.RECONNECT,
                                    message = "包服务已无待恢复状态，请重新准备安装")
                            } else change(current.requestToken) { it.copy(message = "事务仍在执行，请稍后再检查") }
                            is PkgResult.Err -> change(current.requestToken) { it.copy(error = "${remote.code.code}: ${remote.detail}") }
                        }
                    }
                    return@launchWork
                }
                when (val result = snapshot()) {
                    is PkgResult.Err -> change(current.requestToken) { it.copy(
                        message = "无法查询包服务，请稍后重试", error = "${result.code.code}: ${result.detail}") }
                    is PkgResult.Ok -> {
                        val remote = result.value
                        val originalTx = current.plan?.tx
                        if (originalTx.isNullOrBlank() || remote.tx != originalTx) {
                            change(current.requestToken) { it.copy(message = "无法确认原事务结果，请通过诊断检查包服务") }
                        } else if (remote.busy) {
                            change(current.requestToken) { it.copy(message = "事务仍在执行，请稍后再检查") }
                        } else when (remote.phase) {
                            "Completed" -> if (current.commitSubmitted) reindex(current.requestToken)
                                else change(current.requestToken) { it.copy(message = "服务状态与本次操作不一致，请检查诊断") }
                            "Failed", "Cancelled" -> change(current.requestToken) { it.copy(
                                phase = remote.phase, plan = null, checkingRecovery = false,
                                error = if (remote.phase == "Failed") "包服务报告事务失败" else null,
                                message = if (remote.phase == "Failed") "事务失败" else "已取消") }
                            "PostProcessingFailed" -> change(current.requestToken) { it.copy(phase = "PostProcessingFailed",
                                checkingRecovery = false, error = null, message = "应用已安装，收尾未完成") }
                            "RecoveryRequired" -> when (val detail = recovery()) {
                                is PkgResult.Ok -> change(current.requestToken) { it.copy(
                                    error = "7006: ${detail.value.detail}", message = "包管理器需要按具体错误恢复，未重置环境") }
                                is PkgResult.Err -> change(current.requestToken) { it.copy(message = "无法查询包服务，请稍后重试") }
                            }
                            else -> change(current.requestToken) { it.copy(message = "尚无明确终态，请稍后再检查") }
                        }
                    }
                }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                change(current.requestToken) { it.copy(message = "无法查询包服务，请稍后重试") }
            } finally {
                change(current.requestToken) { it.copy(checkingRecovery = false) }
            }
        }
    }

    private suspend fun reindex(token: Long) {
        change(token) { it.copy(phase = "Reindexing", plan = null, message = "包事务已完成，正在更新列表…",
            error = null, failureDetail = null, retryAction = StoreRetryAction.NONE) }
        try {
            afterCommit()
            retryPlan = null
            change(token) { it.copy(phase = "Completed", message = "已完成", error = null, reindexFailed = false) }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            change(token) { it.copy(phase = "Completed", message = "包事务已完成，列表更新失败",
                error = "请重试更新列表，无需重新安装", reindexFailed = true) }
        }
    }

    private fun fail(token: Long, result: PkgResult.Err) {
        change(token) { current ->
            val postprocessing = result.detail == "packages installed but upgrade exclusions could not be saved"
            val unknownCommit = result.code == ErrorCode.PKG_PROTOCOL_ERROR && current.commitSubmitted
            val needsRecovery = result.code == ErrorCode.PKG_RECOVERY_REQUIRED || unknownCommit
            val phase = when {
                postprocessing -> "PostProcessingFailed"
                result.code == ErrorCode.PKG_LOCK_BUSY -> if (current.cancelRequested) "Cancelled" else "LockRepairConfirmation"
                result.code == ErrorCode.PKG_CANCELLED -> "Cancelled"
                needsRecovery -> "RecoveryRequired"
                else -> "Failed"
            }
            val feedback = when {
                postprocessing -> "应用已安装，收尾未完成"
                unknownCommit -> "提交结果未知，请检查包服务状态"
                needsRecovery -> "包管理器需要按具体错误恢复，未重置环境"
                result.code == ErrorCode.PKG_PROTOCOL_ERROR && !current.commitSubmitted -> "包服务连接或响应失败，请重新连接"
                result.code == ErrorCode.PKG_PLAN_STALE -> "安装计划已变化，请重新生成计划"
                result.code == ErrorCode.PKG_SPACE_INSUFFICIENT -> "存储空间不足，请释放空间后重试"
                result.code == ErrorCode.PKG_DEPENDENCY_CONFLICT -> "依赖或应用更新范围冲突，未自动修改其他应用"
                else -> "${result.code.code}: ${result.detail}"
            }
            current.copy(phase = phase,
                plan = if (needsRecovery || postprocessing) current.plan else null,
                error = feedback, message = feedback, failureDetail = "${result.code.code}: ${result.detail}",
                retryAction = when {
                    phase != "Failed" -> StoreRetryAction.NONE
                    result.code == ErrorCode.PKG_PROTOCOL_ERROR -> StoreRetryAction.RECONNECT
                    result.code == ErrorCode.PKG_PLAN_STALE -> StoreRetryAction.REPLAN
                    result.code == ErrorCode.PKG_SPACE_INSUFFICIENT -> StoreRetryAction.RETRY
                    else -> StoreRetryAction.NONE
                })
        }
    }

    private fun change(token: Long, transform: (StoreTxState) -> StoreTxState) {
        state.update { if (it.requestToken == token) transform(it) else it }
    }


}

private fun preparationFeedback(error: Exception): String? = when (error) {
    is StorePreparationException -> error.feedback
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryApplicationMissingException -> "应用缺失"
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryConnectionException -> "尝试访问应用服务失败"
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryHashMismatchException -> "安装包 SHA-256 不匹配，已停止安装"
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryDownloadInfoException -> "下载信息缺少有效 SHA-256，已停止安装"
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryArchiveException -> "安装包下载或解包失败，可重新下载"
    is com.zkwz.spatialstudio.pkgman.ProjectRepositorySpaceException -> "存储空间不足，请释放空间后重试"
    else -> null
}

private fun preparationRetry(error: Exception): StoreRetryAction = when (error) {
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryArchiveException -> StoreRetryAction.REDOWNLOAD
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryApplicationMissingException -> StoreRetryAction.NONE
    is StorePreparationException -> if (error.feedback == "应用缺失") StoreRetryAction.NONE else StoreRetryAction.RETRY
    else -> StoreRetryAction.RETRY
}

private fun lockRepairFailure(result: PkgResult.Err): LockRepairFailure = when (result.detail) {
    "lock_in_use", "transaction busy" -> LockRepairFailure.IN_USE
    "lock_inspection_unavailable" -> LockRepairFailure.INSPECTION_UNAVAILABLE
    "lock_changed" -> LockRepairFailure.LOCK_CHANGED
    "lock_release_permission_denied" -> LockRepairFailure.PERMISSION_DENIED
    else -> when (result.code) {
        ErrorCode.PKG_LOCK_BUSY -> LockRepairFailure.IN_USE
        ErrorCode.PKG_RECOVERY_REQUIRED -> LockRepairFailure.RECOVERY_REQUIRED
        ErrorCode.PKG_PROTOCOL_ERROR -> LockRepairFailure.SERVICE_UNAVAILABLE
        else -> LockRepairFailure.IO_ERROR
    }
}
