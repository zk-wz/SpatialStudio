package com.zkwz.spatialstudio.content.store

import com.zkwz.spatialstudio.catalog.StoreItemSnapshot
import com.zkwz.spatialstudio.runtime.api.WindowId
import com.zkwz.spatialstudio.windowhost.WindowContentSource
import com.zkwz.spatialstudio.windowhost.WindowRecord
import com.zkwz.spatialstudio.windowhost.WindowState
import com.zkwz.spatialstudio.windowhost.displayLabel

/** Presentation of existing containers only; does not assert Surface readiness or placement support. */
internal data class RunningWindowItem(
    val windowId: WindowId,
    val name: String,
    val description: String,
    val canClose: Boolean,
    val contentSource: WindowContentSource,
)

internal fun runningWindowItems(
    windows: Collection<WindowRecord>,
    installed: List<StoreItemSnapshot>,
): List<RunningWindowItem> = windows.asSequence()
    .filter { it.state != WindowState.CLOSED && it.contentSource.independentlyManaged }
    .sortedBy { it.windowId.raw }
    .map { record ->
        val source = when (record.contentSource) {
            WindowContentSource.LINUX -> "Linux 应用"
            WindowContentSource.HOST_GESTURE_DEBUG -> "手势调试"
            WindowContentSource.HOST_DESKTOP_DEBUG -> "桌面调试窗口"
            WindowContentSource.HOST_ONBOARDING_DEMO -> "演示应用"
            WindowContentSource.HOST_SETTINGS -> "设置"
            WindowContentSource.HOST_MODEL_PLACEMENT -> "环境"
            WindowContentSource.HOST_APP_CENTER -> "应用中心"
            WindowContentSource.HOST_WIDGETS -> "已保存的便签"
            WindowContentSource.HOST_NOTE_EDITOR -> "填写便签"
            WindowContentSource.HOST_NOTE_PAPER -> "便签"
            WindowContentSource.HOST_FILES -> "文件管理器"
            WindowContentSource.HOST_MEDIA -> "内置媒体"
            WindowContentSource.HOST_IMAGE -> "截图贴图"
            WindowContentSource.HOST_TRANSLATION -> "翻译"
        }
        val state = when (record.state) {
            WindowState.OPENING -> "正在打开"
            WindowState.OPEN -> "已打开"
            WindowState.CLOSING -> "正在关闭"
            WindowState.CLOSED -> "已关闭"
        }
        val appName = if (record.contentSource == WindowContentSource.LINUX && !record.appId.isNullOrBlank()) {
            installed.singleOrNull { it.appId == record.appId }?.name?.takeIf { it.isNotBlank() }
        } else null
        val title = record.title?.takeIf { it.isNotBlank() }
        val name = if (!record.applicationName.isNullOrBlank()) record.displayLabel() else appName ?: record.displayLabel()
        RunningWindowItem(
            windowId = record.windowId,
            name = name,
            description = listOfNotNull(source, state, title?.takeIf { record.applicationName.isNullOrBlank() && it != name }).joinToString(" · "),
            canClose = record.state == WindowState.OPEN,
            contentSource = record.contentSource,
        )
    }.toList()
