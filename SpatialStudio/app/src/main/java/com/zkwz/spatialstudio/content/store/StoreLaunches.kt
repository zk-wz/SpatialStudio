package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.supervisor.LaunchOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicLong

/** A command result is not a window association or proof of single-instance reuse. */
sealed interface StoreLaunchResult {
    data class Rejected(val reason: Reason) : StoreLaunchResult
    data class HostWindow(val windowId: com.zkwz.spatialstudio.runtime.api.WindowId) : StoreLaunchResult
    data class Command(val outcome: LaunchOutcome) : StoreLaunchResult
    enum class Reason { ENTRY, SESSION, PROVISION, GPU, MAINTENANCE, BUSY, UNAVAILABLE, CAPABILITY }
}

data class StoreLaunchFeedback(val request: Long, val message: String, val running: Boolean = false,
                               val dismissAfterMillis: Long? = 3500)

private const val LAUNCH_NOTICE_MILLIS = 5_000L

/** Per-call results survive concurrent clicks; only the latest click owns the UI feedback. */
internal class StoreLaunches(private val scope: CoroutineScope) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow<StoreLaunchFeedback?>(null)
    val feedback = state.asStateFlow()
    private val gate = Any()
    private val busy = MutableStateFlow<Set<String>>(emptySet())
    val starting = busy.asStateFlow()

    fun submit(key: String? = null, lease: AutoCloseable? = null, launchNotice: String = "",
               operation: suspend ((String) -> Unit) -> StoreLaunchResult): Deferred<StoreLaunchResult> {
        synchronized(gate) {
            if (key != null) {
                if (key in busy.value) {
                    lease?.close()
                    return CompletableDeferred(StoreLaunchResult.Rejected(StoreLaunchResult.Reason.BUSY))
                }
                busy.value = busy.value + key
            }
        }
        val token = serial.incrementAndGet()
        var noticeExpiry: kotlinx.coroutines.Job? = null
        fun showNotice(message: String) {
            val notice = message.trim()
            if (notice.isEmpty() || serial.get() != token) return
            state.update {
                if (serial.get() == token) StoreLaunchFeedback(token, notice, running = true, dismissAfterMillis = null) else it
            }
            noticeExpiry?.cancel()
            noticeExpiry = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                delay(LAUNCH_NOTICE_MILLIS)
                state.update { if (it?.request == token && it.dismissAfterMillis == null) null else it }
            }
        }
        if (launchNotice.isBlank()) {
            state.update { if (serial.get() == token) StoreLaunchFeedback(token, "正在准备启动…", running = true) else it }
        } else showNotice(launchNotice)
        return scope.async {
            val result = try { operation(::showNotice) }
            catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { StoreLaunchResult.Rejected(StoreLaunchResult.Reason.UNAVAILABLE) }
            val hasNotice = noticeExpiry != null
            val message = result.message(showAcknowledgement = !hasNotice)
            if (message == null) {
                state.update { if (it?.request == token) it.copy(running = false) else it }
            } else {
                noticeExpiry?.cancel()
                state.update {
                    if (it?.request == token || (hasNotice && it == null && serial.get() == token)) {
                        StoreLaunchFeedback(token, message)
                    } else it
                }
            }
            result
        }.also { task ->
            // Also runs when a caller cancels before the async body is dispatched.
            task.invokeOnCompletion { cause ->
                try { lease?.close() } finally {
                    synchronized(gate) { if (key != null) busy.value = busy.value - key }
                }
                if (cause is CancellationException) {
                    noticeExpiry?.cancel()
                    dismiss(token)
                }
            }
        }
    }

    fun notify(message: String) {
        val token = serial.incrementAndGet()
        state.update { if (serial.get() == token) StoreLaunchFeedback(token, message) else it }
    }

    fun dismiss(request: Long) { state.update { if (it?.request == request) null else it } }
}

internal suspend fun prepareStoreLaunch(
    builtin: Boolean,
    session: suspend () -> Boolean,
    provision: suspend () -> Boolean,
    gpu: suspend () -> Boolean,
    launch: suspend () -> LaunchOutcome,
): StoreLaunchResult {
    if (!session()) return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.SESSION)
    if (!provision()) return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.PROVISION)
    if (!builtin && !gpu()) return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.GPU)
    return StoreLaunchResult.Command(launch())
}

private fun StoreLaunchResult.message(showAcknowledgement: Boolean): String? = when (this) {
    is StoreLaunchResult.Rejected -> when (reason) {
        StoreLaunchResult.Reason.MAINTENANCE -> "运行时正在维护，请稍后重试启动"
        StoreLaunchResult.Reason.BUSY -> "该应用正在启动，请稍候"
        StoreLaunchResult.Reason.ENTRY -> "应用入口已变更或不可用，请刷新后重试"
        StoreLaunchResult.Reason.CAPABILITY -> "请先安装所需的额外能力"
        StoreLaunchResult.Reason.SESSION -> "无法启动 Linux 会话，请重试"
        StoreLaunchResult.Reason.PROVISION -> "无法准备应用运行环境，请重试"
        StoreLaunchResult.Reason.GPU -> "无法准备图形环境，请重试"
        StoreLaunchResult.Reason.UNAVAILABLE -> "无法完成启动请求，请检查运行时状态后重试"
    }
    is StoreLaunchResult.HostWindow -> "应用窗口已打开".takeIf { showAcknowledgement }
    is StoreLaunchResult.Command -> when (val result = outcome) {
        is LaunchOutcome.TimedOut -> "启动请求已发送，请在运行中查看窗口".takeIf { showAcknowledgement }
        is LaunchOutcome.Completed -> if (result.exit.exitCode == 0 && result.exit.signal == null)
            "启动命令已结束，请在运行中确认窗口".takeIf { showAcknowledgement } else "启动命令异常退出，请检查运行时状态"
        is LaunchOutcome.SessionClosed -> "启动期间 Linux 会话已关闭"
        LaunchOutcome.NotRunning -> "Linux 会话未运行，请重试"
        is LaunchOutcome.Failed -> if (result.environmentPart != null)
            "无法准备应用运行环境，请重试" else "无法发送启动请求，请检查运行时状态"
    }
}
