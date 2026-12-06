# Linux 首次静默准备实施 Plan

依据[空间 Shell 架构：首次进入 SpatialStudio 的静默运行时准备](../design/SPATIAL-SHELL.md#首次进入-spatialstudio-的静默运行时准备)与[Firefox 启动延迟证据](../research/device-validation-phase6.md#firefox-启动延迟分段诊断)。首次会话中公共前置约4.5秒，D-Bus/PulseAudio 三秒等待重叠，密钥服务再约一秒。此轮将准备移出点击应用的关键路径，暂不改变常驻服务现有超时、就绪及失败合同。

1. 在 Application 生命周期等候已完成引导、可见 Activity、现有环境初始化允许使用；复用现有 supervisor 恢复及维护保护，不改变更新确认。
2. 后台启动共享 compositor 和 session，调用既有公共 provision、音频、D-Bus、密钥入口；用现有单飞及互斥保护并行工作。普通应用路径仍检查实际状态；不缓存跳过已有校验，不自动重复预启动已停止的会话。
3. 通过一个 Debug 提示派发器统一展示阶段完成与累计时间，系统短暂提示不创建新的业务窗口或抢焦点，通知展示独立于准备协程。结构化日志记录对应阶段及结果，无正文或凭据。
4. Debug 组装、模块边界、保留数据仅安装。手测：首次进入首页不点击应用也能准备，逐阶段全局提示、准备后 Firefox 启动复用、提前点击不重复会话、用户停止不复活，以及 Shared/Full 提示可见性。当前会话未授权 Agent 启动或动态测试；测量点击至首帧仍由用户操作后读取日志。

## 2026-11-28 实施与交付

`LinuxStartupWarmup` 在 Application 中接管原启动恢复时机，使用一次前台 Activity 与已有初始化准入的合并观测启动静默任务，之后释放观测；依赖全部取自同一 AppGraph。`GuestAppLauncher.prepareSessionAudio` 与实际应用同用音频单飞，D-Bus 与密钥服务复用原握手路径；基础供给并发从旧的正在进行时返回标记改为同一互斥下完成实际准备，保留原检查。合成器、会话、供给、D-Bus、音频、密钥与最终结果通过 `runtime_warmup` 记录从编排创建起的单调累计毫秒。`DebugPopupNotifier` 是统一中英文 Android 系统短暂弹窗入口，排队展示、单一 `SHOW_DEBUG_POPUPS` 开关；编排不等弹窗，Release 不显示。音频仅报告既有启动流程完成，不假称协议就绪。每次应用启动仍按原入口重新核对必要条件；服务退出等待优化另行实施。

已完成 `:app:assembleDebug checkModuleBoundaries`、差异检查及保留数据 `--no-launch` 安装（设备显示 Debug、更新于 19:43:51）；未启动或运行测试。实际静默准备完成时长、头显系统提示显示、原 Firefox 首帧与可用性改善待用户手测，旧故障尚不标已解决。

用户随后手动确认等待静默准备后启动明显加快；只读19:50日志，全部准备5556ms，两次用户Firefox命令至首帧2.829s/1.952s，未重复常驻服务的退出等待。首帧映射后仅13/12ms，剩余主要位于浏览器初始化，精确点击到可用及提前点击、停止和弹窗视觉仍未分别实证。建议按[复验分段](../research/device-validation-phase6.md#静默准备后的用户复验与剩余耗时)决定是否继续，不将3秒/1秒固定等待的移出视为实际缩短。

## 公共服务真实就绪优化

用户要求按诊断继续优化，范围为公共服务等待，不重写浏览器、PRoot或窗口渲染。依据上述[架构合同](../design/SPATIAL-SHELL.md#首次进入-spatialstudio-的静默运行时准备)及19:50的实际5.556秒准备记录。复用控制协议现有Started登记与Exit终态，不变更IPC版本或普通命令结果。D-Bus 按[上游文档](https://dbus.freedesktop.org/doc/dbus-daemon.1.html)的常驻会话机制，先等待受管进程登记再有界Ping；PulseAudio按[上游客户端查询](https://www.freedesktop.org/software/pulseaudio/doxygen/introspect.html)确认默认输出端点（只取查询成功、不记录服务统计/密钥），目标设备已只读核实pactl存在；凭据服务在原安全握手后等待真实登记而非一秒Exit超时。保持音频降级及D-Bus/凭据现有拒绝条件，未知启动归属保留，普通应用仍按实际入口启动。补齐规格测试源码，编译与模块边界、Debug仅安装，真实准备阶段时长、声音、登录服务及首应用由用户手动复验。

已实现 `RuntimeSupervisor.launchService`：复用原注册/写入路径，按合法Started独立完成登记应答，退出、会话关闭仍完成同一终态，不把登记当exec成功；D-Bus首启在原3秒启动加5秒Ping总上限内重试认证应答，后续保留每次Ping；音频单飞持有未终态请求并经显式 `pactl --server=unix:/run/spatialdesktop/pulse.sock get-default-sink` 查询真实服务，成功身份复用、失败非阻断降级，显式服务地址禁用[libpulse自动spawn](https://raw.githubusercontent.com/pulseaudio/pulseaudio/master/src/pulse/context.c)。凭据保留全部原安全检查，去掉常驻助手退出等待，失败只清理本次提交。新增 `guest_service_start`/`guest_service_ready` 与原阶段耗时互相印证；音频Debug文案改为真实就绪。已补齐登记早于终态、迟到登记、先终态及D-Bus延迟响应/死亡规格源码。

2026-11-28 最终 `:app:assembleDebug :runtime-supervisor:compileDebugUnitTestKotlin checkModuleBoundaries` 及差异检查通过，保留数据 `--no-launch` 安装成功（设备显示Debug、更新20:09:54）。未运行JVM测试、未启动或执行真机测试。实际节省量、D-Bus应用转交、音频、密钥与首应用体验待用户手测；不将先前5.556秒或2.829/1.952秒当作此版本结果，不新增其它校验或变更普通命令终态合同。

2026-12-06 当前呈现调整：按用户要求关闭统一 SHOW_DEBUG_POPUPS 开关，后台准备、实际就绪检查与阶段日志保持；以后不要求启动弹窗可见。Debug 组装及仅安装通过，待用户手动确认启动不再显示阶段提示。见[本轮整理 Plan](SHARED-HOME-SETTINGS-CLEANUP-PLAN.md)。
