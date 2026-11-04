package com.zkwz.spatialstudio.environmentdemo

import com.pico.spatial.ui.platform.containers.OpenStageResult
import com.pico.spatial.ui.platform.containers.SpatialNavigator
import com.pico.spatial.ui.platform.containers.StageStyle
import com.zkwz.spatialstudio.diagnostics.Component
import com.zkwz.spatialstudio.diagnostics.Events
import com.zkwz.spatialstudio.diagnostics.LogLevel
import com.zkwz.spatialstudio.diagnostics.StructuredLog
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

internal const val ENVIRONMENT_STAGE_ID = "environment-demo"

internal data class EnvironmentDemoState(
    val stageAttached: Boolean = false,
    val immersion: Int? = null,
    val busy: Boolean = false,
    val clicks: Int = 0,
    val secondaryClicks: Int = 0,
    val environment: String = "待开启",
    val error: String? = null,
)

/** Application-owned UI actions survive transitions between the two independent containers. */
internal class EnvironmentDemoController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val mutable = MutableStateFlow(EnvironmentDemoState())
    val state = mutable.asStateFlow()

    fun stageAttached(attached: Boolean) {
        mutable.update { it.copy(stageAttached = attached, immersion = if (attached) it.immersion else null,
            environment = if (attached) "正在加载" else "待开启") }
        report(if (attached) "stage_attached" else "stage_detached")
    }

    fun immersionChanged(value: Int) { mutable.update { it.copy(immersion = value) } }
    fun environmentChanged(value: String) { mutable.update { it.copy(environment = value) } }
    fun increment(index: Int) {
        mutable.update { if (index == 0) it.copy(clicks = it.clicks + 1) else it.copy(secondaryClicks = it.secondaryClicks + 1) }
    }

    fun setEnvironment(navigator: SpatialNavigator, open: Boolean) {
        if (mutable.value.busy) return
        mutable.update { it.copy(busy = true, error = null) }
        scope.launch {
            try {
                withTimeout(15_000) {
                    if (open) {
                        when (navigator.openStage(ENVIRONMENT_STAGE_ID, StageStyle.Progressive)) {
                            is OpenStageResult.Allowed -> {
                                report("open_allowed")
                                state.first { it.stageAttached }
                            }
                            is OpenStageResult.NotAllowed -> mutable.update { it.copy(error = "系统未允许打开 Stage") }
                            is OpenStageResult.Error -> mutable.update { it.copy(error = "Stage 打开失败") }
                        }
                    } else {
                        navigator.closeStage()
                        state.first { !it.stageAttached }
                        report("close_returned")
                    }
                }
            } catch (timeout: TimeoutCancellationException) {
                mutable.update { it.copy(error = "等待容器回调超时") }
                report("container_timeout")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                mutable.update { it.copy(error = "容器操作失败：${failure.javaClass.simpleName}") }
                report("container_failed", failure.javaClass.simpleName)
            } finally { mutable.update { it.copy(busy = false) } }
        }
    }

    private fun report(result: String, reason: String = "") {
        StructuredLog.event(LogLevel.INFO, Component.WINDOW_HOST, Events.SPATIAL_APP_READY,
            fields = mapOf("demo" to "stage-window-immersion", "revision" to "custom-model-textures-2",
                "state" to result, "reason" to reason))
    }
}
