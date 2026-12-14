package com.zkwz.spatialstudio.storage

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

data class FileAccessState(val granted: Boolean = false, val message: String? = null)

/** No persisted grant: reopening settings is not proof that the user enabled access. */
class FileAccessController(
    private val checkAccess: () -> Boolean,
    private val openSettings: () -> Boolean,
    private val report: (FileAccessState) -> Unit = {},
) {
    private val state = MutableStateFlow(FileAccessState())
    val snapshot = state.asStateFlow()

    fun refresh() {
        val updated = try {
            FileAccessState(granted = checkAccess())
        } catch (_: Exception) {
            FileAccessState(message = "无法确认文件访问权限，请重试检查")
        }
        if (updated != state.value) report(updated)
        state.value = updated
    }

    fun requestAccess() {
        val opened = try { openSettings() } catch (_: Exception) { false }
        refresh()
        if (!opened) state.value = state.value.copy(message = "无法打开系统文件授权页面，请在系统设置中检查本应用的所有文件访问权限")
    }
}
