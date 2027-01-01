# Linux 首次静默准备实施 Plan

[Linux 会话与 Windows 兼容](README.md)

依据[空间 Shell 架构：首次进入 SpatialStudio 的静默运行时准备](../../design/desktop/shell/lifecycle.md#首次进入-spatialstudio-的静默运行时准备)与[Firefox 启动延迟证据](../../evidence/browsers/firefox.md#firefox-启动延迟分段诊断)。首次会话中公共前置约4.5秒，D-Bus/PulseAudio 三秒等待重叠，密钥服务再约一秒。此轮将准备移出点击应用的关键路径，暂不改变常驻服务现有超时、就绪及失败合同。

1. 在 Application 生命周期等候已完成引导、可见 Activity、现有环境初始化允许使用；复用现有 supervisor 恢复及维护保护，不改变更新确认。
2. 后台启动共享 compositor 和 session，调用既有公共 provision、音频、D-Bus、密钥入口；用现有单飞及互斥保护并行工作。普通应用路径仍检查实际状态；不缓存跳过已有校验，不自动重复预启动已停止的会话。
3. 通过一个 Debug 提示派发器统一展示阶段完成与累计时间，系统短暂提示不创建新的业务窗口或抢焦点，通知展示独立于准备协程。结构化日志记录对应阶段及结果，无正文或凭据。
4. Debug 组装、模块边界、保留数据仅安装。手测：首次进入首页不点击应用也能准备，逐阶段全局提示、准备后 Firefox 启动复用、提前点击不重复会话、用户停止不复活，以及 Shared/Full 提示可见性。当前会话未授权 Agent 启动或动态测试；测量点击至首帧仍由用户操作后读取日志。

## 2026-11-28 实施与交付

`LinuxStartupWarmup` 在 Application 中接管原启动恢复时机，使用一次前台 Activity 与已有初始化准入的合并观测启动静默任务，之后释放观测；依赖全部取自同一 AppGraph。`GuestAppLauncher.prepareSessionAudio` 与实际应用同用音频单飞，D-Bus 与密钥服务复用原握手路径；基础供给并发从旧的正在进行时返回标记改为同一互斥下完成实际准备，保留原检查。合成器、会话、供给、D-Bus、音频、密钥与最终结果通过 `runtime_warmup` 记录从编排创建起的单调累计毫秒。`DebugPopupNotifier` 是统一中英文 Android 系统短暂弹窗入口，排队展示、单一 `SHOW_DEBUG_POPUPS` 开关；编排不等弹窗，Release 不显示。音频仅报告既有启动流程完成，不假称协议就绪。每次应用启动仍按原入口重新核对必要条件；服务退出等待优化另行实施。

已完成 `:app:assembleDebug checkModuleBoundaries`、差异检查及保留数据 `--no-launch` 安装（设备显示 Debug、更新于 19:43:51）；未启动或运行测试。实际静默准备完成时长、头显系统提示显示、原 Firefox 首帧与可用性改善待用户手测，旧故障尚不标已解决。

用户随后手动确认等待静默准备后启动明显加快；只读19:50日志，全部准备5556ms，两次用户Firefox命令至首帧2.829s/1.952s，未重复常驻服务的退出等待。首帧映射后仅13/12ms，剩余主要位于浏览器初始化，精确点击到可用及提前点击、停止和弹窗视觉仍未分别实证。建议按[复验分段](../../evidence/browsers/firefox.md#静默准备后的用户复验与剩余耗时)决定是否继续，不将3秒/1秒固定等待的移出视为实际缩短。

## 公共服务真实就绪优化

公共服务复用控制协议的 Started 登记与 Exit 终态，不变更 IPC 或普通命令结果。D-Bus 按[上游文档](https://dbus.freedesktop.org/doc/dbus-daemon.1.html)先等登记再有界 Ping；音频单飞在同一预算内连接原生 PipeWire 注册表，确认 `spatial` 输出节点；凭据服务在原握手后等待真实登记。保留现有拒绝条件、音频非阻断降级与普通入口。[静默准备合同](../../design/desktop/shell/lifecycle.md#首次进入-spatialstudio-的静默运行时准备)

此前的 `RuntimeSupervisor.launchService` 将登记应答与退出等待分离：D-Bus 在原启动与 Ping 总上限内重试真实应答，凭据保留同 UID 与握手，失败只清理本次助手。`guest_service_start` 与 `guest_service_ready` 分开记录登记和实际就绪。下列交付记录属于当时的音频后端，不是原生 PipeWire 的真机验证。

2026-11-28 最终 `:app:assembleDebug :runtime-supervisor:compileDebugUnitTestKotlin checkModuleBoundaries` 及差异检查通过，保留数据 `--no-launch` 安装成功（设备显示Debug、更新20:09:54）。未运行JVM测试、未启动或执行真机测试。实际节省量、D-Bus应用转交、音频、密钥与首应用体验待用户手测；不将先前5.556秒或2.829/1.952秒当作此版本结果，不新增其它校验或变更普通命令终态合同。

2026-12-06 当前呈现调整：按用户要求关闭统一 SHOW_DEBUG_POPUPS 开关，后台准备、实际就绪检查与阶段日志保持；以后不要求启动弹窗可见。Debug 组装及仅安装通过，待用户手动确认启动不再显示阶段提示。见[本轮整理 Plan](../navigation/SHARED-HOME-SETTINGS-CLEANUP-PLAN.md)。

## 减少公共服务进程

按[静默准备与公共服务](../../design/desktop/shell/lifecycle.md#首次进入-spatialstudio-的静默运行时准备)，按已登记的总线实例合并托盘和媒体观察进程。宿主分配独立的本地通道，保留双向 UID 核对、协议标识、连接代次、断连收尾和按订阅启停。每路用自己的 [GLib 线程上下文](https://docs.gtk.org/glib/method.MainContext.push_thread_default.html)，不在收发封面时占用托盘的事件循环。凭据、图像解码和维护任务不共用这个进程。

在已连接的辅助进程中异步执行新的 D-Bus 认证和 `org.freedesktop.DBus.Peer.Ping`，保留方法超时、总时限和探测前后同一守护进程的要求。冷启动时不等辅助进程，沿用独立探测；明确失败不能用旧连接或另一次成功覆盖。

用独立总线同时接入播放器、托盘和探活，检查同一进程、慢下载及断开、切换播放器、媒体退订重订、旧命令、凭据不符、失去总线及辅助进程回收。再用保留数据的 Debug 版本检查 ARM 真机的服务登记、真实响应和退出。只合入不牺牲正常使用的优化，按常驻和瞬时分别记录，不能推算可多开几个应用。

[Debug 与主机验证](../../evidence/runtime/native-handoff.md#共用总线观察进程)确认重叠订阅只用一个观察进程，热探测不再启动独立命令。保留音频的异常退出监管、凭据和图片解码隔离、安装期间的写入保护。

### 输入助手托管私有总线

按[内置输入法按需启动约定](../../design/input/UNIFIED-INPUT-METHOD.md#2-首次使用与linux会话)，只省去等待助手的包装进程。输入助手启动前台私有总线，读取守护进程给出的地址并交给 Fcitx 和输入客户端。子进程设置[父线程退出联动](https://man7.org/linux/man-pages/man2/PR_SET_PDEATHSIG.2const.html)并确认仍属于启动者后，原位执行总线程序。维持用户身份、首次就绪时限、启动登记和独立的 Qt 连接。

在隔离 HOME 下核对无引擎重置、首次解包、候选与提交、重连后停止和再次启动。助手、引擎、私有总线分别退出时，旧连接都必须失效，另两者不得遗留。停引擎不关 Qt；明确断开 Qt 时须先唤醒本机阻塞的读写，不能仅依赖[关闭文件描述符](https://man7.org/linux/man-pages/man2/close.2.html)。同时启用托盘、媒体、Qt 和拼音，确认重连与故障恢复相互独立。

## 应用启动时的后台归档

按[用户应用的 XZ 默认值](../../design/platform/runtime/execution.md#用户应用的-xz-默认值)在普通启动及会话总线激活时传入系统默认值。用[多块归档对照](../../evidence/development/chatgpt.md#主运行环境重复下载)定位失败，安装自用版后通过应用中心正常启动，核对下载、列包、解压和下次启动是否复用，区分后台流量和实时语音听感。
