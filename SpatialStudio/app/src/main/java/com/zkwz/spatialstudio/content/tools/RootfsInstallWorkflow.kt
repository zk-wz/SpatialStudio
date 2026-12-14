package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.rootfs.EnvironmentVersion
import com.zkwz.spatialstudio.rootfs.InstallOutcome
import com.zkwz.spatialstudio.rootfs.InitializationProgress
import com.zkwz.spatialstudio.rootfs.InitializationReporter
import com.zkwz.spatialstudio.rootfs.InitializationSnapshot
import com.zkwz.spatialstudio.rootfs.InitializationSegment
import com.zkwz.spatialstudio.rootfs.SegmentStatus
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update

enum class RootfsInstallPhase { IDLE, CONFIRMATION, CHECKING_UPDATE, UPDATE_CONFIRMATION, CONTINUING_EXISTING, UPDATE_DEFERRED, INSTALLING, PREPARING, PREPARE_FAILED, REFRESHING, SUCCEEDED, REFRESH_FAILED, FAILED, CANCELLED, RESETTING }

data class PendingEnvironmentUpdate(val source: String, val target: String, val canUseCurrent: Boolean = false)

enum class EnvironmentIssue { DOWNLOAD, INVALID_DOWNLOAD, SPACE, STOPPED, CACHE, CATALOG }

data class RootfsInstallState(
    val phase: RootfsInstallPhase = RootfsInstallPhase.IDLE,
    val request: Long = 0,
    val message: String = "",
    val progress: InitializationSnapshot = InitializationSnapshot(),
    val update: PendingEnvironmentUpdate? = null,
    val issue: EnvironmentIssue? = null,
    val awaitingAccount: Boolean = false,
) {
    val cacheUnavailable: Boolean get() = issue == EnvironmentIssue.CACHE
    internal val availableUpdate: PendingEnvironmentUpdate?
        get() = if (phase == RootfsInstallPhase.UPDATE_DEFERRED) update else null
    val running: Boolean get() = phase in setOf(RootfsInstallPhase.CHECKING_UPDATE, RootfsInstallPhase.CONTINUING_EXISTING, RootfsInstallPhase.INSTALLING, RootfsInstallPhase.PREPARING, RootfsInstallPhase.REFRESHING, RootfsInstallPhase.RESETTING)
    val canContinue: Boolean get() = phase == RootfsInstallPhase.SUCCEEDED ||
        (phase == RootfsInstallPhase.UPDATE_DEFERRED && update?.canUseCurrent == true)
}

/** Confirmation owns no backend resource. Only an explicit matching confirmation can install. */
class RootfsInstallWorkflow(
    private val scope: CoroutineScope,
    private val install: suspend (InitializationReporter) -> InstallOutcome,
    private val refresh: suspend () -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val prepare: suspend (InitializationReporter) -> Unit = {},
    private val progressPlan: () -> List<InitializationSegment> = { emptyList() },
    private val prepareOwnsOverlay: Boolean = false,
    private val validateCompletion: suspend () -> Unit = {},
    private val checkForUpdate: suspend () -> PendingEnvironmentUpdate? = { null },
    private val validateExisting: suspend (String) -> Unit = {},
    private val downloadImage: ((InitializationReporter) -> Unit)? = null,
) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow(RootfsInstallState())
    val snapshot = state.asStateFlow()
    private var progress: InitializationProgress? = null

    internal fun reserveDataReset(failureRequest: Long): RootfsInstallState? {
        val old = state.value
        if (!old.canRecover(failureRequest)) return null
        return if (state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.RESETTING))) old else null
    }

    internal fun rejectDataReset(failure: RootfsInstallState) {
        val old = state.value
        if (old.request == failure.request && old.phase == RootfsInstallPhase.RESETTING)
            state.compareAndSet(old, failure)
    }

    fun request() {
        val old = state.value
        if (old.running || old.phase in setOf(RootfsInstallPhase.CONFIRMATION, RootfsInstallPhase.UPDATE_CONFIRMATION,
                RootfsInstallPhase.UPDATE_DEFERRED, RootfsInstallPhase.REFRESH_FAILED, RootfsInstallPhase.PREPARE_FAILED)) return
        state.compareAndSet(old, RootfsInstallState(RootfsInstallPhase.CONFIRMATION, serial.incrementAndGet()))
    }

    fun cancelConfirmation(request: Long) {
        state.update {
            if (it.request == request && it.phase == RootfsInstallPhase.CONFIRMATION)
                it.copy(phase = RootfsInstallPhase.CANCELLED, message = "已取消，未执行安装") else it
        }
    }

    fun confirm(request: Long, awaitingAccount: Boolean = false) {
        val old = state.value
        if (old.request != request || old.phase != RootfsInstallPhase.CONFIRMATION) return
        if (!state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.INSTALLING,
                awaitingAccount = awaitingAccount, message = "正在处理安装请求…"))) return
        run(request, refreshOnly = false)
    }

    internal fun accountPrepared(request: Long) = change(request) { it.copy(awaitingAccount = false) }

    fun retryRefresh() {
        val old = state.value
        if (old.phase != RootfsInstallPhase.REFRESH_FAILED) return
        if (!state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.REFRESHING, issue = null, message = "正在刷新应用目录…"))) return
        run(old.request, refreshOnly = true)
    }

    /** Existing rootfs completion never authorizes extraction or replacement of user data. */
    fun prepareExisting(promptForUpdate: Boolean = true) {
        val old = state.value
        if (old.phase !in setOf(RootfsInstallPhase.IDLE, RootfsInstallPhase.PREPARE_FAILED,
                RootfsInstallPhase.UPDATE_DEFERRED, RootfsInstallPhase.FAILED, RootfsInstallPhase.CANCELLED)) return
        val request = serial.incrementAndGet()
        if (!state.compareAndSet(old, RootfsInstallState(RootfsInstallPhase.CHECKING_UPDATE, request,
                "正在检查环境更新…"))) return
        scope.launch(dispatcher) {
            try {
                val update = checkForUpdate()
                val current = state.value
                if (current.request != request || current.phase != RootfsInstallPhase.CHECKING_UPDATE) return@launch
                if (update != null) {
                    if (promptForUpdate) {
                        state.compareAndSet(current, current.copy(phase = RootfsInstallPhase.UPDATE_CONFIRMATION, update = update))
                    } else continueExisting(current, update)
                } else if (state.compareAndSet(current, current.copy(phase = RootfsInstallPhase.PREPARING,
                        message = "正在准备默认应用…"))) {
                    run(request, refreshOnly = true, prepareFirst = true)
                }
            } catch (cancelled: CancellationException) { markInterrupted(request); throw cancelled
            } catch (failure: Exception) { markInterrupted(request, failure) }
        }
    }

    fun confirmUpdate(request: Long) {
        val old = state.value
        if (old.request != request || old.phase != RootfsInstallPhase.UPDATE_CONFIRMATION || old.update == null) return
        if (state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.PREPARING, message = "正在更新环境…")))
            run(request, refreshOnly = true, prepareFirst = true)
    }

    fun deferUpdate(request: Long) {
        val old = state.value
        val update = old.update ?: return
        if (old.request != request || old.phase != RootfsInstallPhase.UPDATE_CONFIRMATION) return
        continueExisting(old, update)
    }

    private fun continueExisting(old: RootfsInstallState, update: PendingEnvironmentUpdate) {
        val request = old.request
        if (!update.canUseCurrent) {
            state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.UPDATE_DEFERRED, update = update,
                message = "已暂缓安装，首次环境准备尚未完成"))
            return
        }
        if (!state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.CONTINUING_EXISTING, update = update,
                message = "正在打开现有环境…"))) return
        scope.launch(dispatcher) {
            try {
                validateExisting(update.source)
                refresh()
                validateExisting(update.source)
                change(request) { it.copy(phase = RootfsInstallPhase.UPDATE_DEFERRED,
                    message = "已暂缓更新，继续使用现有环境") }
            } catch (cancelled: CancellationException) { markInterrupted(request); throw cancelled
            } catch (failure: Exception) { markInterrupted(request, failure) }
        }
    }

    /** A system prerequisite can commit the same target while Settings is open. */
    internal fun onSystemUpgrade(version: String) {
        state.update { old ->
            val update = old.update ?: return@update old
            if (old.phase != RootfsInstallPhase.UPDATE_DEFERRED && old.phase != RootfsInstallPhase.UPDATE_CONFIRMATION)
                return@update old
            if (EnvironmentVersion.parse(version) >= EnvironmentVersion.parse(update.target)) {
                old.copy(phase = RootfsInstallPhase.SUCCEEDED, update = null, message = "Linux 环境安装完成，应用目录已刷新")
            } else {
                old.copy(phase = RootfsInstallPhase.UPDATE_DEFERRED,
                    update = update.copy(source = version, canUseCurrent = true), message = "已有环境可用")
            }
        }
    }

    private fun run(request: Long, refreshOnly: Boolean, prepareFirst: Boolean = false) {
        scope.launch(dispatcher) {
            var tracker: InitializationProgress? = null
            try {
                progress?.close()
                val plan = if (refreshOnly && !prepareFirst) state.value.progress.segments.map {
                    if (it.status == SegmentStatus.FAILED) it.copy(status = SegmentStatus.PENDING) else it
                } else progressPlan()
                tracker = InitializationProgress(plan) { snapshot ->
                    val old = state.value.progress
                    change(request) { it.copy(progress = snapshot) }
                    if (old.stage != snapshot.stage || old.segments != snapshot.segments || old.failed != snapshot.failed ||
                        old.transfer?.stage != snapshot.transfer?.stage) {
                        val segment = snapshot.current ?: snapshot.segments.lastOrNull {
                            it.status == SegmentStatus.DONE || it.status == SegmentStatus.SKIPPED }
                        StructuredLog.event(LogLevel.INFO, Component.ROOTFS_MANAGER, Events.INITIALIZATION_PROGRESS,
                            result = if (snapshot.failed) "error" else "ok",
                            fields = mapOf("schema_version" to "1", "run_id" to request.toString(),
                                "stage" to snapshot.stage.name, "segment" to (segment?.id ?: "base-image"),
                                "patch_id" to (segment?.id?.substringBefore('/') ?: ""),
                                "step_id" to (segment?.id?.substringAfter('/') ?: "base-image"),
                                "state" to (segment?.status?.name ?: if (snapshot.failed) "FAILED" else if (snapshot.imageFraction == 1f) "DONE" else "RUNNING"),
                                "completed_steps" to snapshot.completed.toString(), "total_steps" to snapshot.segments.size.toString(),
                                "elapsed_ms" to snapshot.elapsedMs.toString(),
                                "duration_ms" to (segment?.durationMs ?: snapshot.imageDurationMs).toString(),
                                "transfer_stage" to (snapshot.transfer?.stage ?: "none"),
                                "transfer_bytes" to (snapshot.transfer?.bytes ?: 0).toString(),
                                "transfer_total" to (snapshot.transfer?.total ?: 0).toString()))
                    }
                }
                progress = tracker
                val reporter = if (plan.isEmpty()) InitializationReporter.None else tracker.reporter(plan.first().id.substringBefore('/'))
                if (refreshOnly) {
                    reporter.image(1, 1, complete = true)
                    if (prepareFirst && !prepareOwnsOverlay) {
                        for (segment in plan.takeWhile { it.id.substringAfter('/') in setOf("overlay", "configuration") })
                            reporter.skip(segment.id.substringAfter('/'))
                    }
                }
                if (!refreshOnly) {
                    downloadImage?.invoke(reporter)
                    // The download and the form share one request. Neither can start extraction alone.
                    state.first { !it.awaitingAccount }
                    val result = install(reporter)
                    if (!result.ok) {
                        tracker.failCurrent()
                        change(request) { it.copy(
                            phase = if (result.canceled) RootfsInstallPhase.CANCELLED else RootfsInstallPhase.FAILED,
                            issue = when {
                                result.canceled -> EnvironmentIssue.STOPPED
                                result.errorCode == ErrorCode.ROOTFS_SPACE_INSUFFICIENT -> EnvironmentIssue.SPACE
                                else -> null
                            },
                            message = when {
                                result.canceled -> "已取消安装"
                                result.errorCode == ErrorCode.ROOTFS_INSTALL_IN_PROGRESS ->
                                    "Linux 环境正在使用或维护中；请停止会话并等待后台任务结束后重试。"
                                else -> "安装失败，请查看诊断并重试（${result.errorCode?.code ?: 4002}）"
                            },
                        ) }
                        return@launch
                    }
                }
                if (!refreshOnly || prepareFirst) {
                    change(request) { it.copy(phase = RootfsInstallPhase.PREPARING, message = "正在安装文件管理器、浏览器、图片及文本查看器…") }
                    prepare(reporter)
                    change(request) { it.copy(phase = RootfsInstallPhase.REFRESHING, message = "默认应用已准备，正在刷新应用目录…") }
                }
                val catalogReporter = if (plan.isEmpty()) reporter else tracker.reporter(plan.last().id.substringBefore('/'))
                catalogReporter.begin("catalog")
                refresh()
                validateCompletion()
                catalogReporter.done("catalog")
                check(plan.isEmpty() || tracker.snapshot().completed == plan.size) { "Incomplete initialization progress plan" }
                change(request) { it.copy(phase = RootfsInstallPhase.SUCCEEDED, update = null, message = "Linux 环境安装完成，应用目录已刷新") }
            } catch (e: CancellationException) { tracker?.failCurrent(); throw e
            } catch (failure: Exception) { tracker?.failCurrent(); markInterrupted(request, failure)
            } finally { tracker?.close() }
        }.invokeOnCompletion { cause -> if (cause != null) markInterrupted(request) }
    }

    private fun markInterrupted(request: Long, failure: Exception? = null) = change(request) {
        if (failure != null) {
            val transfer = failure.cause as? com.zkwz.spatialstudio.download.ArtifactTransferFailure
            val fields = mutableMapOf("run_id" to request.toString(), "step" to it.phase.name,
                "reason" to failure.javaClass.simpleName,
                "cause_chain" to com.zkwz.spatialstudio.download.artifactFailureClasses(failure))
            transfer?.let { context -> fields["download_id"] = context.diagnostic.downloadId.toString() }
            StructuredLog.event(LogLevel.ERROR, Component.ROOTFS_MANAGER,
                Events.ENVIRONMENT_VERSION_CHECK, result = "error", fields = fields)
        }
        val issue = when (failure) {
            is com.zkwz.spatialstudio.download.ArtifactLocalUnavailable -> EnvironmentIssue.CACHE
            is com.zkwz.spatialstudio.download.ArtifactUnavailable,
            is com.zkwz.spatialstudio.download.ArtifactMissing -> EnvironmentIssue.DOWNLOAD
            is com.zkwz.spatialstudio.download.ArtifactIntegrityFailure -> EnvironmentIssue.INVALID_DOWNLOAD
            is com.zkwz.spatialstudio.download.ArtifactSpaceInsufficient -> EnvironmentIssue.SPACE
            is com.zkwz.spatialstudio.platform.EnvironmentDownloadStopped -> EnvironmentIssue.STOPPED
            else -> null
        }
        if (issue != null) {
            val phase = if (it.phase == RootfsInstallPhase.PREPARING) RootfsInstallPhase.PREPARE_FAILED else RootfsInstallPhase.FAILED
            return@change it.copy(phase = phase, issue = issue, message = when (issue) {
                EnvironmentIssue.CACHE -> "调试共享缓存无法读取或校验失败，已停止，未联网下载。请重新准备调试缓存。"
                EnvironmentIssue.DOWNLOAD -> "下载失败，请检查网络后重试。"
                EnvironmentIssue.INVALID_DOWNLOAD -> "下载文件异常，请重新下载。"
                EnvironmentIssue.SPACE -> "存储空间不足，请释放空间后重试。"
                EnvironmentIssue.STOPPED -> "下载已停止。"
                EnvironmentIssue.CATALOG -> "应用列表刷新失败。"
            })
        }
        if (failure is com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejected) {
            return@change it.copy(phase = RootfsInstallPhase.PREPARE_FAILED, message = when (failure.reason) {
                com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejection.TARGET_NOT_REACHED ->
                    "环境补丁尚未完成，不能确认环境已准备好。已有数据已保留，请重试准备。"
                com.zkwz.spatialstudio.rootfs.EnvironmentVersionRejection.INTERRUPTED ->
                    "环境补丁安装曾被中断，已停止自动更新并保留现有数据。请查看诊断。"
                else -> "环境版本记录未通过校验，已停止更新并保留现有数据。请查看诊断；不会自动补写版本。"
            })
        }
        when (it.phase) {
            RootfsInstallPhase.CHECKING_UPDATE, RootfsInstallPhase.CONTINUING_EXISTING,
            RootfsInstallPhase.PREPARING -> it.copy(phase = RootfsInstallPhase.PREPARE_FAILED,
                message = "环境准备未完成，已停止并保留现有数据。请查看诊断确认失败步骤。")
            RootfsInstallPhase.REFRESHING -> it.copy(phase = RootfsInstallPhase.REFRESH_FAILED, issue = EnvironmentIssue.CATALOG,
                message = "安装已完成，但应用目录刷新失败。重试只刷新目录，不会重新安装。")
            RootfsInstallPhase.INSTALLING -> it.copy(phase = RootfsInstallPhase.FAILED,
                message = "无法确认安装结果，请查看诊断。再次安装需要重新确认。")
            else -> it
        }
    }

    private fun change(request: Long, update: (RootfsInstallState) -> RootfsInstallState) {
        state.update { if (it.request == request) update(it) else it }
    }
}
