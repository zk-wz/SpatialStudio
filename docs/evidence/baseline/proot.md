# PRoot、rootfs 与会话验证

[早期实机基线](README.md)

> 基线环境：PICO Swan B3110、PICO OS 6.1.0；实际版本锁在 `versions/manifest.json`。

## 已验证与约束

PRoot v5.1.107.90-sd1/commit 894e5789，项目补丁包含 Bionic process_vm shim。
NDK 29 构建 PRoot/loader，真实应用域启用 process_vm/seccomp_filter。
拓扑为单 PRoot tracer → guest-init → 多 guest 应用进程，不为每次 launch 建新会话。

用户指定官方 rootfs 固定 URL/hash，解压到 staging 后原子换入。
首装、重装与安装中断恢复达到 READY；权限受限目录删除由受控 chmod/递归清理处理。
基线安装约 7.5 秒，会话启动 5 次 P50/P95 203/204ms，持久会话 true 30 次
P50/P95 12.6/13.8ms。这些是该版本采样，不是当前性能或长稳 Gate。

控制 socket 必须由 guest bind filesystem `/run/spatialdesktop/control.sock`；
Android supervisor 是客户端。PRoot glue 使用 app 私有 `PROOT_TMP_DIR`。
Guest Bash 使用 Arch glibc，PATH 不含 Termux。当前协议见
[控制协议](../../../protocol/control-schema/v1.md)，供给保护见 [维护与恢复](recovery.md)。

正常停止和强停后的基础重建已验证；Android cached 状态可能终止 guest 子进程。
启动资格不能仅凭持久化 RUNNING，必须核实进程/握手/文件状态。
终端通过 APK 离线 overlay 提供；启动时不下载 foot。

## 未证明

当前 ARM 供给异常树、未知 writer、完整包事务中断与 home 保留恢复矩阵仍开放。
基础强停验证不保证正在写入的事务完整性，最新 APK 的 Release 尚未验收。

## 复验与 Release

Debug 真机入口：

```bash
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
```

Release 未对当前 APK 验收，由用户准备正式 `SpatialStudio/keystore/keystore.properties` 后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签卸载重装会清除应用数据、rootfs 与 Linux home，需要重新安装离线环境。
Release smoke 主要断言 ABI/SDK、无 Debug probe、非 DEBUGGABLE；不覆盖头显画面、
实际输入、编辑保存、音频同步和长稳。机器配置及原始日志只留项目忽略目录。

## 系统清理 PRoot 后的重新打开

2026-11-18 用户报告在 Full Space 打开融合版后，所有应用窗口消失，重新打开显示「无法发送启动请求」。现场读取得到 PICO OS 6.3.0、Android 16/API 36、内核 6.12.58。21:28:11.952 Android ActivityManager 以 `Trimming phantom processes` 终止旧 Linux 会话的 PRoot。21:28:12.032 监督器收到退出码 137，并将会话标为失败。SpatialStudio 宿主持续运行。系统设置快照显示 `max_phantom_processes=32`。相邻日志有系统低内存通知，现有证据确定 Android 的子进程清理路径，尚未定位触发清理的具体进程组合。

旧 guest-init 及 Wine 子进程仍在，且 `TracerPid=0`。21:28:32.136 新 guest-init 握手成功，随后 D-Bus 和凭据服务已就绪。21:28:36 和 21:29:24 的启动在准备环境时返回 `font_defaults_unavailable`。源码用该原因覆盖显示缩放、语言和硬解环境三个步骤，现场中文 locale 已具备所需文件。只读 socket 列表显示原固定名称仍处于 LISTEN，未返回所有者或当时的绑定错误。新监听使用独立地址，准备失败时记录具体步骤。

PICO 透视服务随后另有崩溃记录。以上证据来自用户保留的头显现场，仅核对已有日志、进程及环境状态。PICO 的公开 Stage 和 WindowContainer 说明与本次读到的 Android 进程退出记录见[空间应用概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_了解-pico-spatial-sdk-和空间应用.md)和[AOSP Android 16 进程清理实现](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/services/core/java/com/android/server/am/PhantomProcessList.java)。

Debug 编译打包、模块边界、旧补丁序列追加检查与 244 项 TODO 静态检查通过。已保留数据仅安装，未启动 APK 或复现清理。正常打开、新版客体回收和异常退出后的重开出图待用户复验，当前 Android Release 未验证。见[实施 Plan](../../plans/runtime/LINUX-SESSION-RECOVERY-PLAN.md)。

### 开发者选项的头显入口

PICO OS 6.3.0 实际启动 `android.settings.SETTINGS` 和 `android.settings.DEVICE_INFO_SETTINGS`，窗口管理器确认原生设置首页和原生关于本机页确实拥有可见 Surface。启动 `android.settings.APPLICATION_DEVELOPMENT_SETTINGS` 后，系统设置应用在约 90ms 内自行结束开发者选项 Activity。当时 Android 的 `development_settings_enabled` 未设置。头显前台输入焦点由串流窗口持有，系统设置内容以目标机 Settings APK 的实际偏好定义核对。

目标包确认原生页面的层级为首页「关于本机 → 设备标识符 → Build 号」，以及「系统 → 开发者选项 → 应用 → 停止限制子进程」。PICO 头显设置自己的入口由用户确认，为「设置 → 关于本机 → 软件版本号」连续点击。引导按钮使用已真机启动的 Android 设置首页入口。设备开关保持原值。原生开发者选项启用后的目视及手动切换仍待确认。见[Android 设置 Intent](https://developer.android.com/reference/android/provider/Settings#ACTION_SETTINGS)。

中英文教程已按用户要求移至「高级」，原生设置按钮位于「设置 → 通用」。Debug 构建、模块边界、样式和静态位置核对通过，已保留数据仅安装。实际启动过系统设置入口，应用内页面与按钮交互待用户手测。

### 子进程限制的只读启动提醒

2026-11-18 目标头显的全局设置覆盖值为空，持久属性 `persist.sys.fflag.override.settings_enable_monitor_phantom_procs` 为 `false`，与「停止限制子进程」已开启对应。按应用 UID 读取也返回 `false`。实际属性标记为 `system_prop`，目标固件策略允许目标 SDK 36 对应的普通应用域读取该类型。系统按全局覆盖、持久属性及默认值的顺序读取，客户端通过公共 Settings API 与 NDK 属性 API 依同一顺序读取。见[Android 功能开关源码](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/main/core/java/android/util/FeatureFlagUtils.java)。

样式、JNI 导出、模块边界、Debug 构建和 APK 文案核对通过。已保留数据仅安装。当前系统状态读取已完成，应用内提醒弹出、关闭后只提示一次及跳转高级仍待头显确认。

同日将提醒来源改为应用配方。后台只读状态超过 250ms 时放弃当次建议。各入口在当前 SpatialStudio 进程内独立记录首次请求，关闭当前提示不影响其他入口。当前发布目录核对 28 个上架入口的属性和原有语义，历史 1.0.55 与当前 1.0.57 的默认文件关联顺序核对通过。Debug 已保留数据仅安装。实际的逐应用提醒和等待边界未运行验证。

