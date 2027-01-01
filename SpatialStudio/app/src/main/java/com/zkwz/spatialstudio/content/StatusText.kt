package com.zkwz.spatialstudio.content

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.zkwz.spatialstudio.R

/** Localize existing fixed controller messages at presentation time, preserving external details. */
private val statusResources = mapOf(
    "正在校验安装包 SHA-256…" to R.string.status_store_verifying_hash,
    "安装包 SHA-256 不匹配，已停止安装" to R.string.status_store_hash_mismatch,
    "下载信息缺少有效 SHA-256，已停止安装" to R.string.status_store_hash_missing,
    "重新下载后仍无法解析安装包，请检查应用来源" to R.string.status_store_redownload_failed,
    "包服务连接或响应失败，请重新连接" to R.string.status_store_reconnect,
    "安装计划已变化，请重新生成计划" to R.string.status_store_replan,
    "存储空间不足，请释放空间后重试" to R.string.status_store_space,
    "依赖或应用更新范围冲突，未自动修改其他应用" to R.string.status_store_conflict,
    "安装包下载或解包失败，可重新下载" to R.string.status_store_archive,
    "应用已安装，收尾未完成" to R.string.management_postprocessing_failed,
    "正在补做安装收尾…" to R.string.status_postprocessing_running,
    "包管理器需要按具体错误恢复，未重置环境" to R.string.status_recovery_detail,
    "包服务已无待恢复状态，请重新准备安装" to R.string.status_recovery_cleared,
    "packages installed but upgrade exclusions could not be saved" to R.string.management_postprocessing_failed,
    "postprocessing record unavailable; packages may already be installed" to R.string.status_postprocessing_unavailable,
    "protected" to R.string.status_protected,
    "transaction would change another ignored application" to R.string.status_store_conflict,

    "lock_in_use" to R.string.management_lock_repair_busy,
    "lock_inspection_unavailable" to R.string.management_lock_repair_inspection,
    "lock_changed" to R.string.management_lock_repair_changed,
    "lock_release_permission_denied" to R.string.management_lock_repair_permission,
    "lock_release_failed" to R.string.management_lock_repair_failed,
    "正在释放安装锁…" to R.string.management_lock_repair_running,
    "安装锁已释放，请重新执行原操作" to R.string.status_lock_repaired,
    "interrupted_files_not_restored" to R.string.status_install_restore_incomplete,
    "file_conflicts" to R.string.status_install_file_conflict,
    "安装文件冲突" to R.string.status_install_file_conflict,
    "修复失败" to R.string.management_install_repair_failed,
    "正在尝试修复…" to R.string.management_install_repair_running,
    "安装锁未释放，请稍后重试" to R.string.status_lock_repair_failed,
    "应用缺失" to R.string.status_store_application_missing,
    "尝试访问应用服务失败" to R.string.status_store_connection_failed,
    "应用中心下载信息解析失败" to R.string.status_store_metadata_failed,
    "卸载准备失败，请关闭应用并核对安装版本" to R.string.status_remove_prepare_failed,

    "正在下载安装包" to R.string.status_downloading_package,
    "等待取消终态" to R.string.status_waiting_cancel,
    "设置格式不受支持" to R.string.status_unsupported_schema,
    "已使用默认界面大小" to R.string.status_font_fallback,
    "无法读取设置，请重试" to R.string.status_read_failed,
    "保存失败，偏好未更改，请重试" to R.string.status_save_failed,
    "无法确认文件访问权限，请重试检查" to R.string.status_access_unknown,
    "无法打开系统文件授权页面，请在系统设置中检查本应用的所有文件访问权限" to R.string.status_access_page_failed,
    "正在准备启动…" to R.string.status_preparing_launch,
    "运行时正在维护，请稍后重试启动" to R.string.status_maintenance,
    "该应用正在启动，请稍候" to R.string.status_already_starting,
    "应用入口已变更或不可用，请刷新后重试" to R.string.status_entry_changed,
    "无法启动 Linux 会话，请重试" to R.string.status_session_failed,
    "无法准备应用运行环境，请重试" to R.string.status_provision_failed,
    "无法准备图形环境，请重试" to R.string.status_gpu_failed,
    "无法完成启动请求，请检查运行时状态后重试" to R.string.status_launch_failed,
    "启动请求已发送，请在运行中查看窗口" to R.string.status_launch_sent,
    "启动命令已结束，请在运行中确认窗口" to R.string.status_launch_finished,
    "启动命令异常退出，请检查运行时状态" to R.string.status_launch_abnormal,
    "Wine 初始化失败（4013）" to R.string.status_wine_initialization_failed,
    "正在重新初始化 Wine…" to R.string.management_wine_recovery_running,
    "启动期间 Linux 会话已关闭" to R.string.status_session_closed,
    "Linux 会话未运行，请重试" to R.string.status_not_running,
    "无法发送启动请求，请检查运行时状态" to R.string.status_launch_send_failed,
    "正在解包并校验安装包…" to R.string.status_unpacking,
    "正在准备卸载…" to R.string.status_prepare_remove,
    "正在解析依赖…" to R.string.status_resolving,
    "已取消" to R.string.status_cancelled,
    "无法准备包服务" to R.string.status_package_prepare_failed,
    "无法创建计划" to R.string.status_plan_failed,
    "正在卸载…" to R.string.status_removing,
    "正在提交…" to R.string.status_committing,
    "无法联系包服务" to R.string.status_package_unreachable,
    "安装包下载或校验失败" to R.string.status_download_failed,
    "无法释放安装计划，请重试取消" to R.string.status_release_plan_failed,
    "安装包下载未完成" to R.string.status_download_incomplete,
    "提交结果未知，请检查包服务状态" to R.string.status_commit_unknown,
    "需要恢复" to R.string.status_recovery_required,
    "正在请求取消" to R.string.status_requesting_cancel,
    "将在安全点取消" to R.string.status_cancel_safe,
    "取消请求已送达，等待事务终态" to R.string.status_cancel_pending,
    "无法取消" to R.string.status_cancel_failed,
    "正在更新列表…" to R.string.status_reindexing,
    "正在检查事务状态…" to R.string.status_checking_transaction,
    "无法查询包服务，请稍后重试" to R.string.status_query_failed,
    "无法确认原事务结果，请通过诊断检查包服务" to R.string.status_result_unknown,
    "事务仍在执行，请稍后再检查" to R.string.status_transaction_running,
    "服务状态与本次操作不一致，请检查诊断" to R.string.status_service_mismatch,
    "包服务报告事务失败" to R.string.status_service_failed,
    "事务失败" to R.string.status_transaction_failed,
    "包服务需要修复，请通过诊断检查" to R.string.status_service_repair,
    "尚无明确终态，请稍后再检查" to R.string.status_no_terminal_state,
    "包事务已完成，正在更新列表…" to R.string.status_finished_reindexing,
    "已完成" to R.string.status_completed,
    "包事务已完成，列表更新失败" to R.string.status_reindex_failed,
    "请重试更新列表，无需重新安装" to R.string.status_retry_reindex,
    "无法显示窗口，请稍后重试" to R.string.status_show_failed,
    "应用不在当前项目分发目录中" to R.string.status_not_listed,
    "没有关联包名" to R.string.status_no_package,
    "请先关闭该应用的所有窗口" to R.string.status_close_first,
    "系统组件不能卸载" to R.string.status_protected,
    "下载量未知" to R.string.status_size_unknown,
    "安装体积未知" to R.string.status_installed_size_unknown,
    "正在下载" to R.string.status_downloading,
    "正在校验" to R.string.status_verifying,
    "正在读取安装包" to R.string.status_loading_package,
    "正在准备安装" to R.string.status_preparing_install,
    "正在卸载" to R.string.status_uninstalling,
    "正在安装" to R.string.status_installing,
    "正在重建目录" to R.string.status_rebuilding,
    "处理中" to R.string.status_processing,
    "Linux 应用" to R.string.status_linux_app,
    "内置媒体" to R.string.status_host_media,
    "截图贴图" to R.string.status_screenshot_pin,
    "正在打开" to R.string.status_opening,
    "已打开" to R.string.status_opened,
    "沉浸后台" to R.string.status_parked_in_full,
    "正在关闭" to R.string.status_closing,
    "已关闭" to R.string.status_closed,
    "终端" to R.string.status_terminal,
)

@Composable
internal fun statusText(message: String): String {
    val context = LocalContext.current
    fun resolve(part: String): String {
        statusResources[part]?.let { return context.getString(it) }
        val packageStep = listOf("正在下载", "正在校验", "正在读取安装包", "正在准备安装", "正在卸载", "正在安装", "正在重建目录", "处理中")
            .firstOrNull { part.startsWith("$it ") }
        if (packageStep != null) return context.getString(checkNotNull(statusResources[packageStep])) + part.removePrefix(packageStep)
        val code = part.substringBefore(": ")
        if (code.all { it.isDigit() } && code.isNotEmpty() && part.contains(": ")) {
            return "$code: " + (statusResources[part.substringAfter(": ")]?.let(context::getString)
                ?: part.substringAfter(": "))
        }
        return part
    }
    return message.split(" · ").joinToString(" · ", transform = ::resolve)
}
