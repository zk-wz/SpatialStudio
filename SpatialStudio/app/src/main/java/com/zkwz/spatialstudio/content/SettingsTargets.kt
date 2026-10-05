package com.zkwz.spatialstudio.content

import java.util.Locale

/** Only destinations backed by a real consumer are indexed. No log or user content is searched. */
enum class SettingsTarget(val category: String, val label: String, val description: String) {
    START_PAGE("常规", "启动页", "应用中心默认进入已安装或发现"),
    STORE_CATEGORY("应用", "发现默认分类", "默认分类与已验证筛选"),
    UPDATES("应用", "应用与更新", "检查更新、安装及卸载事务"),
    ROOTFS("Linux 环境", "环境安装", "rootfs 版本与安装进度"),
    SESSION("Linux 环境", "会话管理", "PRoot 会话启动、停止及进程状态"),
    LINUX_FONT("Linux 环境", "界面大小", "Linux 应用整体界面：大、中、小；重启应用后生效"),
    FILES("Linux 环境", "本机文件访问", "授权管理头显共享存储、文件夹与外接存储"),
    RECOVERY("Linux 环境", "高级恢复", "重装 Linux 环境与备份影响确认"),
    TERMINAL("应用工具", "终端", "打开新的 Linux 终端"),
    MEDIA("应用工具", "视频播放器", "扫描本地视频并在独立窗口播放"),
    DIAGNOSTICS("诊断与关于", "诊断与版本", "应用版本与诊断包导出"),
    BENCHMARK("高级工具", "性能基线", "部署测试工具，不自动运行基准"),
    ADVANCED("高级工具", "窗口调试", "窗口明细与 Debug 测试入口"),
}

fun searchSettings(query: String): List<SettingsTarget> {
    val terms = query.trim().lowercase(Locale.ROOT).split(Regex("\\s+")).filter { it.isNotEmpty() }
    return SettingsTarget.entries.filter { item ->
        val text = "${item.category} ${item.label} ${item.description}".lowercase(Locale.ROOT)
        terms.all { it in text }
    }
}
