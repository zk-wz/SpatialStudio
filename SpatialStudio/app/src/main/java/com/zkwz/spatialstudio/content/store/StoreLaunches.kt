package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.supervisor.LaunchOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.concurrent.atomic.AtomicLong

/** A command result is not a window association or proof of single-instance reuse. */
sealed interface StoreLaunchResult {
    data class Rejected(val reason: Reason) : StoreLaunchResult
    data class HostWindow(val windowId: com.zkwz.spatialstudio.runtime.api.WindowId) : StoreLaunchResult
    data class Command(val outcome: LaunchOutcome) : StoreLaunchResult
    enum class Reason { ENTRY, SESSION, PROVISION, KEYRING, GPU, MAINTENANCE, BUSY, UNAVAILABLE }
}

data class StoreLaunchFeedback(val request: Long, val message: String, val running: Boolean = false)

/** Per-call results survive concurrent clicks; only the latest click owns the UI feedback. */
internal class StoreLaunches(private val scope: CoroutineScope) {
    private val serial = AtomicLong()
    private val state = MutableStateFlow<StoreLaunchFeedback?>(null)
    val feedback = state.asStateFlow()
    private val gate = Any()
    private val busy = MutableStateFlow<Set<String>>(emptySet())
    val starting = busy.asStateFlow()

    fun submit(key: String? = null, lease: AutoCloseable? = null, operation: suspend () -> StoreLaunchResult): Deferred<StoreLaunchResult> {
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
        state.update { if (serial.get() == token) StoreLaunchFeedback(token, "正在准备启动…", running = true) else it }
        return scope.async {
            val result = try { operation() }
            catch (e: CancellationException) {
                throw e
            } catch (_: Exception) { StoreLaunchResult.Rejected(StoreLaunchResult.Reason.UNAVAILABLE) }
            state.update { if (it?.request == token) StoreLaunchFeedback(token, result.message()) else it }
            result
        }.also { task ->
            // Also runs when a caller cancels before the async body is dispatched.
            task.invokeOnCompletion { cause ->
                try { lease?.close() } finally {
                    synchronized(gate) { if (key != null) busy.value = busy.value - key }
                }
                if (cause is CancellationException) state.update { if (it?.request == token) null else it }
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
    keyring: suspend () -> Boolean,
    gpu: suspend () -> Boolean,
    launch: suspend () -> LaunchOutcome,
): StoreLaunchResult {
    if (!session()) return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.SESSION)
    if (!provision()) return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.PROVISION)
    // A failed keyring must not prevent an offline L0 terminal.
    val keysReady = keyring()
    if (!builtin && !keysReady) return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.KEYRING)
    if (!builtin && !gpu()) return StoreLaunchResult.Rejected(StoreLaunchResult.Reason.GPU)
    return StoreLaunchResult.Command(launch())
}

internal fun StoreLaunchResult.message(): String = when (this) {
    is StoreLaunchResult.Rejected -> when (reason) {
        StoreLaunchResult.Reason.MAINTENANCE -> "运行时正在维护，请稍后重试启动"
        StoreLaunchResult.Reason.BUSY -> "该应用正在启动，请稍候"
        StoreLaunchResult.Reason.ENTRY -> "应用入口已变更或不可用，请刷新后重试"
        StoreLaunchResult.Reason.SESSION -> "无法启动 Linux 会话，请重试"
        StoreLaunchResult.Reason.PROVISION -> "无法准备应用运行环境，请重试"
        StoreLaunchResult.Reason.KEYRING -> "无法准备软件签名密钥，请重试"
        StoreLaunchResult.Reason.GPU -> "无法准备图形环境，请重试"
        StoreLaunchResult.Reason.UNAVAILABLE -> "无法完成启动请求，请检查运行时状态后重试"
    }
    is StoreLaunchResult.HostWindow -> "播放器窗口已打开"
    is StoreLaunchResult.Command -> when (val result = outcome) {
        is LaunchOutcome.TimedOut -> "启动请求已发送，请在运行中查看窗口"
        is LaunchOutcome.Completed -> if (result.exit.exitCode == 0 && result.exit.signal == null)
            "启动命令已结束，请在运行中确认窗口" else "启动命令异常退出，请检查运行时状态"
        is LaunchOutcome.SessionClosed -> "启动期间 Linux 会话已关闭"
        LaunchOutcome.NotRunning -> "Linux 会话未运行，请重试"
        is LaunchOutcome.Failed -> "无法发送启动请求，请检查运行时状态"
    }
}
