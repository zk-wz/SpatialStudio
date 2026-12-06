package com.zkwz.spatialstudio.windowhost

import android.app.ActivityManager
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.zkwz.spatialstudio.runtime.api.WindowId
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull
import kotlinx.coroutines.launch

/** Bounded, single-line presentation metadata; never a process/close identity. */
fun cleanWindowLabel(value: String?): String = value.orEmpty().take(512)
    .filter { !it.isISOControl() && it !in '\u202a'..'\u202e' && it !in '\u2066'..'\u2069' }
    .trim().take(120)

fun WindowRecord.displayLabel(): String {
    val name = cleanWindowLabel(applicationName)
    val detail = cleanWindowLabel(title)
    if (name.isEmpty()) return detail.ifEmpty {
        when (contentSource) {
            WindowContentSource.HOST_FILES -> "文件管理器"
            WindowContentSource.HOST_MEDIA -> "内置媒体"
            WindowContentSource.HOST_IMAGE -> "截图贴图"
            WindowContentSource.HOST_TRANSLATION -> "翻译"
            WindowContentSource.HOST_GESTURE_DEBUG -> "手势调试"
            WindowContentSource.HOST_ONBOARDING_DEMO -> "演示应用"
            WindowContentSource.HOST_SETTINGS -> "设置"
            WindowContentSource.HOST_MODEL_PLACEMENT -> "环境"
            WindowContentSource.HOST_APP_CENTER -> "应用中心"
            WindowContentSource.HOST_WIDGETS -> "已保存的便签"
            WindowContentSource.HOST_PLACED_PROPS -> "已放置的空间物体"
            WindowContentSource.HOST_WIDGET_MENU -> "小组件"
            WindowContentSource.HOST_NOTE_PAPER -> "便签"
            WindowContentSource.LINUX -> "Linux 应用"
        }
    }
    return if (detail.isEmpty() || detail.equals(name, ignoreCase = true)) name
    else "${name.take(48)} · $detail".take(120)
}

/** Each PICO Planar container has its own Task on Swan. Observe even while paused. */
internal fun ComponentActivity.bindWindowLabel(registry: WindowContainerRegistry, id: WindowId) {
    lifecycleScope.launch {
        registry.windows.mapNotNull { it[id] }
            .distinctUntilChanged { old, new ->
                old.contentSource == new.contentSource && old.applicationName == new.applicationName && old.title == new.title
            }
            .map { it.displayLabel() }.distinctUntilChanged().collect { label ->
                title = label
                setTaskDescription(ActivityManager.TaskDescription.Builder().setLabel(label).build())
            }
    }
}
