package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.pkgman.PkgEvent
import com.zkwz.spatialstudio.pkgman.PkgPlan
import com.zkwz.spatialstudio.pkgman.PkgResult
import com.zkwz.spatialstudio.pkgman.PkgTxSnapshot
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
    private val afterDataCommit: suspend (StoreTxState) -> Unit = {},
) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow(StoreTxState.EMPTY)
    val tx = state.asStateFlow()
    private val admission = Any()
    private var maintenance = false
    private var workers = 0

    fun reset(item: StoreItemSnapshot, action: suspend () -> Unit) {
        val old = state.value
        if (old.inFlight) return
        val initial = StoreTxState(kind = StoreTxState.Kind.RESET, item = item, phase = "PostProcessing",
            message = "正在重置应用…", requestToken = serial.incrementAndGet())
        if (!admit(old, initial)) return
        launchWork {
            try {
                action()
                change(initial.requestToken) { it.copy(phase = "Completed", message = "应用已重置，下次打开使用初始配置") }
            } catch (e: CancellationException) { throw e
            } catch (error: Exception) {
                dataFailure("reset-data", error)
                change(initial.requestToken) { it.copy(phase = "Failed", error = "无法重置：请关闭应用及后台进程；检查数据路径与权限，部分数据可能已清除", message = "应用重置未完成") }
            }
        }
    }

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
            else current.copy(message = if (phase == "Unpacking") "正在解包并校验安装包…"
                else "正在下载安装包 · ${bytes / (1024 * 1024)} / ${total / (1024 * 1024)} MiB")
        }
    }

    fun plan(kind: StoreTxState.Kind, item: StoreItemSnapshot?, op: suspend () -> PkgResult<PkgPlan>) {
        val old = state.value
        if (old.inFlight) return
        val initial = StoreTxState(kind = kind, item = item, phase = "Planning",
            message = if (kind.removesPackage) "正在准备卸载…" else "正在解析依赖…", requestToken = serial.incrementAndGet())
        if (!admit(old, initial)) return
        launchWork {
            try {
                if (!ready()) {
                    change(initial.requestToken) { if (it.cancelRequested) it.copy(phase = "Cancelled", error = null, message = "已取消")
                        else it.copy(phase = "Failed", error = "无法准备包服务", message = "无法准备包服务") }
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
                        val feedback = preparationFeedback(error) ?: "无法创建计划"
                        it.copy(phase = "Failed", error = feedback, message = feedback)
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
                        if (it.phase in StoreTxState.TERMINAL_PHASES || it.phase in setOf("Reindexing", "RecoveryRequired")) it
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
                            message = if (cancelled) "已取消" else if (latest.kind.removesPackage) "卸载准备失败，请关闭应用并核对安装版本" else preparationFeedback(failure) ?: "安装包下载或校验失败")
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
            if (latest.phase in StoreTxState.TERMINAL_PHASES || latest.phase in setOf("Reindexing", "RecoveryRequired")) latest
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

    fun dismiss() {
        state.update { if (it.phase in StoreTxState.TERMINAL_PHASES) StoreTxState.EMPTY else it }
    }

    fun retryReindex() {
        val current = state.value
        if (!current.reindexFailed || current.phase != "Completed") return
        if (!admit(current, current.copy(phase = "Reindexing", message = "正在更新列表…", error = null))) return
        launchWork { reindex(current.requestToken) }
    }

    /** Read only: never restarts the service or resubmits an uncertain commit. */
    fun checkTransaction() {
        val current = state.value
        if (current.phase != "RecoveryRequired" || current.checkingRecovery) return
        if (!state.compareAndSet(current, current.copy(checkingRecovery = true, message = "正在检查事务状态…"))) return
        launchWork {
            try {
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
                            "RecoveryRequired" -> change(current.requestToken) { it.copy(message = "包服务需要修复，请通过诊断检查") }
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
        change(token) { it.copy(phase = "Reindexing", plan = null, message = "包事务已完成，正在更新列表…") }
        val current = state.value
        if (current.kind == StoreTxState.Kind.REMOVE_DATA && !current.dataCleanupAttempted) {
            change(token) { it.copy(dataCleanupAttempted = true, message = "卸载已完成，正在清除应用数据…") }
            try { afterDataCommit(current) }
            catch (e: CancellationException) { throw e }
            catch (error: Exception) {
                dataFailure("remove-data", error)
                change(token) { it.copy(dataCleanupFailed = true) }
            }
        }
        try {
            afterCommit()
            change(token) { it.copy(phase = "Completed", message = if (it.dataCleanupFailed) "卸载已完成，应用数据清理失败" else "已完成",
                error = if (it.dataCleanupFailed) "请检查数据路径、后台进程和权限；部分数据可能已清除" else null, reindexFailed = false) }
        } catch (e: CancellationException) { throw e
        } catch (_: Exception) {
            change(token) { it.copy(phase = "Completed", message = if (it.dataCleanupFailed) "卸载已完成，数据清理和列表更新失败" else "包事务已完成，列表更新失败",
                error = if (it.dataCleanupFailed) "请检查数据路径、后台进程和权限；重试列表不会重新清理数据" else "请重试更新列表，无需重新安装", reindexFailed = true) }
        }
    }

    private fun fail(token: Long, result: PkgResult.Err) {
        change(token) { it.copy(
            phase = when (result.code) {
                ErrorCode.PKG_CANCELLED -> "Cancelled"
                ErrorCode.PKG_RECOVERY_REQUIRED, ErrorCode.PKG_PROTOCOL_ERROR -> "RecoveryRequired"
                else -> "Failed"
            },
            plan = if (result.code == ErrorCode.PKG_PROTOCOL_ERROR || result.code == ErrorCode.PKG_RECOVERY_REQUIRED) it.plan else null,
            error = "${result.code.code}: ${result.detail}", message = "${result.code.code}: ${result.detail}") }
    }

    private fun change(token: Long, transform: (StoreTxState) -> StoreTxState) {
        state.update { if (it.requestToken == token) transform(it) else it }
    }

    private fun dataFailure(stage: String, error: Exception) {
        com.zkwz.spatialstudio.diagnostics.StructuredLog.event(
            com.zkwz.spatialstudio.diagnostics.LogLevel.ERROR,
            com.zkwz.spatialstudio.diagnostics.Component.APP_SHELL,
            com.zkwz.spatialstudio.diagnostics.Events.PACKAGE_TRANSACTION_FAILURE,
            result = "error", fields = mapOf("stage" to stage, "exception" to error.javaClass.simpleName,
                "location" to (error.stackTrace.firstOrNull()?.let { "${it.className}:${it.lineNumber}" } ?: "unknown")))
    }
}

private fun preparationFeedback(error: Exception): String? = when (error) {
    is StorePreparationException -> error.feedback
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryApplicationMissingException -> "应用缺失"
    is com.zkwz.spatialstudio.pkgman.ProjectRepositoryConnectionException -> "尝试访问应用服务失败"
    else -> null
}
