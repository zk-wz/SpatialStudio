package com.zkwz.spatialstudio.content.tools

import com.zkwz.spatialstudio.rootfs.InstallOutcome
import com.zkwz.spatialstudio.runtime.api.ErrorCode
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class RootfsInstallPhase { IDLE, CONFIRMATION, INSTALLING, PREPARING, PREPARE_FAILED, REFRESHING, SUCCEEDED, REFRESH_FAILED, FAILED, CANCELLED }

data class RootfsInstallState(
    val phase: RootfsInstallPhase = RootfsInstallPhase.IDLE,
    val request: Long = 0,
    val message: String = "",
) {
    val running: Boolean get() = phase in setOf(RootfsInstallPhase.INSTALLING, RootfsInstallPhase.PREPARING, RootfsInstallPhase.REFRESHING)
}

/** Confirmation owns no backend resource. Only an explicit matching confirmation can install. */
class RootfsInstallWorkflow(
    private val scope: CoroutineScope,
    private val install: suspend () -> InstallOutcome,
    private val refresh: suspend () -> Unit,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val prepare: suspend () -> Unit = {},
) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow(RootfsInstallState())
    val snapshot = state.asStateFlow()

    fun request() {
        val old = state.value
        if (old.running || old.phase in setOf(RootfsInstallPhase.CONFIRMATION, RootfsInstallPhase.REFRESH_FAILED, RootfsInstallPhase.PREPARE_FAILED)) return
        state.compareAndSet(old, RootfsInstallState(RootfsInstallPhase.CONFIRMATION, serial.incrementAndGet()))
    }

    fun cancelConfirmation(request: Long) {
        state.update {
            if (it.request == request && it.phase == RootfsInstallPhase.CONFIRMATION)
                it.copy(phase = RootfsInstallPhase.CANCELLED, message = "已取消，未执行安装") else it
        }
    }

    fun confirm(request: Long) {
        val old = state.value
        if (old.request != request || old.phase != RootfsInstallPhase.CONFIRMATION) return
        if (!state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.INSTALLING, message = "正在处理安装请求…"))) return
        run(request, refreshOnly = false)
    }

    fun retryRefresh() {
        val old = state.value
        if (old.phase != RootfsInstallPhase.REFRESH_FAILED) return
        if (!state.compareAndSet(old, old.copy(phase = RootfsInstallPhase.REFRESHING, message = "正在刷新应用目录…"))) return
        run(old.request, refreshOnly = true)
    }

    /** Existing rootfs completion never authorizes extraction or replacement of user data. */
    fun prepareExisting() {
        val old = state.value
        if (old.phase !in setOf(RootfsInstallPhase.IDLE, RootfsInstallPhase.PREPARE_FAILED)) return
        val request = serial.incrementAndGet()
        if (!state.compareAndSet(old, RootfsInstallState(RootfsInstallPhase.PREPARING, request,
                "正在准备默认应用…"))) return
        run(request, refreshOnly = true, prepareFirst = true)
    }

    private fun run(request: Long, refreshOnly: Boolean, prepareFirst: Boolean = false) {
        scope.launch(dispatcher) {
            try {
                if (!refreshOnly) {
                    val result = install()
                    if (!result.ok) {
                        change(request) { it.copy(
                            phase = if (result.canceled) RootfsInstallPhase.CANCELLED else RootfsInstallPhase.FAILED,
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
                    prepare()
                    change(request) { it.copy(phase = RootfsInstallPhase.REFRESHING, message = "默认应用已准备，正在刷新应用目录…") }
                }
                refresh()
                change(request) { it.copy(phase = RootfsInstallPhase.SUCCEEDED, message = "Linux 环境安装完成，应用目录已刷新") }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) { markInterrupted(request) }
        }.invokeOnCompletion { cause -> if (cause != null) markInterrupted(request) }
    }

    private fun markInterrupted(request: Long) = change(request) {
        when (it.phase) {
            RootfsInstallPhase.PREPARING -> it.copy(phase = RootfsInstallPhase.PREPARE_FAILED,
                message = "基础环境已安装，但默认应用尚未准备完成。关闭正在进行的包管理任务后重试，已有文件和配置会保留。")
            RootfsInstallPhase.REFRESHING -> it.copy(phase = RootfsInstallPhase.REFRESH_FAILED,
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
