# SpatialDesktop 当前进展

> 更新：2026-10-31；任务状态以[阶段 TODO](roadmap.md)为准，设备事实以[验证索引](../research/device-validation.md)为准。

## 当前阶段

Phase 1～5 底座已完成，Phase 6、6.1、6.2、6.3 进行中。保持单 PRoot 会话、单 Smithay 与 GPU 主路径；G3-A/G3-B 的 L1 基线保持，G4=L2 在目标固件不可用。完整输入/恢复、ARM 中断矩阵、性能及头显验收仍开放；当前开发使用 Debug 和本地 testing，Android Release 不在本轮范围。

默认构建由[defaults.json](../../AppCenterServer/apps/defaults.json)选择客户端清单 1.0.56 和匹配的冻结底座；公开 GitCode 恢复批次独立维护，不用历史批次代表当前设备或服务版本。应用审核、分发配置、平台 Gate 和 APK 类型分别记录，指定版本的旧证据不自动继承到新版本。

## 当前结果

- 文件管理：APK 内置组件共用于独立文件管理器、播放器选片/字幕和截图保存；Thunar 保留可选下载，默认初始化不再安装。600dp 主窗、路径与隐藏记忆、双击打开、指针菜单、多选及确认删除已有 Debug 证据；最新补齐 581 种常见后缀图标、前景操作浮窗和实际打开方式图标，310 项 JVM、Debug 与 5 秒只读 smoke 通过。头显和应用审核开放；一次验证误删的快捷记录仍待原目录信息恢复，见[组件边界](../research/shared-file-manager.md)及[最新验证](../research/device-validation-phase6.md#文件管理图标与前景操作浮窗)。
- 截图：Linux 与播放器共用选区、标注、文字变换、撤销重做、复制和空间贴图；保存使用原 Activity 内的 SDK 空间面板。快捷键可设置，最新工具栏宽 492dp、按钮 36dp、图标 20dp，尺寸提示上移；167 项窗口 JVM 与真机 18 项专项通过，保留数据并清理自有窗口，头显观感待确认，见[最新尺寸与定位](../research/device-validation-phase6.md#截图工具栏再次缩小与尺寸提示上移)及[空间保存](../research/device-validation-phase6.md#截图导出响应与空间另存为)。
- 翻译：卡片、服务图标与折叠按参考修订，支持选择翻译、本地 OCR、DeepSeek/Bing 和朗读；Key 仅加密保存并脱敏展示。Enter、Ctrl+Enter、OCR 按需展开及部分服务已有局部真机证据。连续缩放终版改用所属 Window.Callback，Debug 与 307 项 JVM 通过；用户要求停止反复开关后未再部署或复验，不能标已修复，见[实现与边界](../research/translation.md)及[当前验证范围](../research/device-validation-phase6.md#翻译面板样式与缩放修订)。
- 输入与侧栏：系统全功能键盘、内置 Fcitx 拼音、候选大小、拖动滚动和防误触已接入共享窗口路径；真实选词、切换和重建已有指定版本证据。侧栏将箭头显隐与真实窗口缩放分离，最终 Debug 18 项专项通过；触控板速度的非默认实际滚动、侧栏悬停和最终空间手感仍待确认，见[输入任务](phases/phase-6.md)与[箭头帧提交](../research/device-validation-phase6.md#侧栏箭头与缩窗帧提交)。
- 初始化与运行时：清单 1.0.56 的离线签名快照由独立 Debug 空白环境走正式准备流程，Firefox、imv、Mousepad、内置文件管理器和播放器身份及 GIO 打开通过；不含 Thunar，既有正常应用和原验证安装保留。普通用户 HOME、共享 D-Bus、Host desktop/MIME 桥和标准 Fontconfig 规则已统一；ARM 故障恢复仍按 Phase 6.2 独立验收，见[初始供给](../../AppCenterServer/docs/initial-apps-validation.md)与[共享文件管理](../research/device-validation-phase6.md#共享文件管理组件与默认文件管理器)。
- 底层修复：PRoot 0009～0012 保留 statx、目录 FD 与 netlink 的真实内核结果，并收敛退出对象回收；窗口共享层补齐 configure 序号关联、提交限流合并重绘、PNG 元数据与有界拒绝缓存。已有主机及对应 Debug 证据不等于完整应用审核，原实体缩放场景与扩展矩阵仍开放，见[Phase 6](phases/phase-6.md)及[应用问题清单](phases/phase-6.3.md)。
- 应用供给：新增 Typora、Tabby、Evince、Okular、Papers、Zotero 及内置文件管理器配置。Zotero 10.0.7-3 辅助窗通过共享 Gecko 创建上下文在首映前归父，独立主窗和归属隔离用例通过；滚动仍为软件路径，完整审核开放。Tabby 修订 5 以一次性安装默认关闭串口扫描，保留其它配置和官方程序，按钮体验待验，见[逐款状态](phases/phase-6.3.md)。
- 管理页：应用中心筛选与固定宽搜索框靠右，支持已安装筛选；主面板尺寸上下界、首页固定宽最近文件卡片及部分设置交互已有 Debug 证据。终端保留首页和开发入口，并列于“全部”末尾；其它本地入口只归“其他应用”，头显交互按[Phase 6.1](phases/phase-6.1.md)继续维护。
- 常规回归：所有 smoke 模式均为只读，不安装或启动应用、不创建或关闭窗口；旧完整参数下的 12 项只读检查通过。先前已中止的 GPU/窗口矩阵不补记通过，动态验证仅针对具体改动，见[回归范围](../research/device-validation-phase6.md#常规回归取消批量图形窗口)。

## 下一步

- `P6-034`：连续缩放终版的设备部署与原故障复验仍开放；遵守已停止反复开关的要求，当前只报告主机通过。翻译服务的完整网络、OCR 和头显体验不从局部证据推导完成。
- `P6.1-029`、`P6-021`：保留文件管理、截图和保存面板的头显体验确认；恢复误删快捷记录须先取得原目录信息。具体交互和验收状态以对应阶段条目为准。
- `P6-011`、`P6-022`：共享 resize/重建、popup 与触控板的未闭合场景保持开放；不以只读 smoke 替代实际渲染或输入证据。
- `P6.1-006/007/024`、Phase 6.2：完成下载取消、中断恢复、跨应用未缓存合集与运行时安全退出/数据恢复的必要矩阵；不恢复历史批量开窗回归。
- `P6.3-012/013/040/041`：完成四款 PDF 应用剩余交互和管理员审核；Zotero 软件滚动路径、Papers 文件选择及 Evince 多文档输入等问题保留在逐款条目。
- `P6.3-010/011/024`：Chromium 启动准备与密钥环、Firefox 原认证入口及 VS Code 扩展/媒体等问题按现有责任层处理；用户已要求停止的 Chromium 优化不继续扩张。原有硬解收益不等于窗口 GPU 呈现或跨应用能力已完成。
- `P6.3-022`：Blender 继续从应用中心下架，普通 rev17 路径保持；GPU_NO_RETIRE 重放只用于诊断，故障未修复，不恢复早停或看门狗方案。Termius 没有匹配的公开 ARM64 Linux 制品，取得厂商制品前不接入。
- 其它应用审核与剩余供给按[Phase 6.3](phases/phase-6.3.md)和[服务 TODO](../../AppCenterServer/docs/TODO.md)维护；本地双服务、开发证书和设备连接按[本地操作](../../AppCenterServer/docs/local-testing.md)维护，正式来源与 Android Release 仍独立安排。
