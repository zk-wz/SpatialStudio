# SpatialDesktop 当前进展

> 更新：2026-11-02；任务状态以[阶段 TODO](roadmap.md)为准，设备事实以[验证索引](../research/device-validation.md)为准。

## 当前阶段

Phase 1～5 底座已完成，Phase 6、6.1、6.2、6.3 进行中，Phase 8 开展离线补丁机制设计。保持单 PRoot 会话、单 Smithay 与 GPU 主路径；G3-A/G3-B 的 L1 基线保持，G4=L2 在目标固件不可用。完整输入/恢复、ARM 中断矩阵、性能及头显验收仍开放；当前开发使用 Debug 和本地 testing，Android Release 不在本轮范围。

默认构建由[defaults.json](../../AppCenterServer/apps/defaults.json)选择客户端清单1.0.56；初始软件按a1配置从GitCode固定编译后输入构造并打包，不再从滚动包库求解；rootfs独立采用官方来源及固定摘要。公开 GitCode 恢复批次独立维护，不用历史批次代表当前设备或服务版本。应用审核、分发配置、平台 Gate 和 APK 类型分别记录，指定版本的旧证据不自动继承到新版本。

## 当前结果

- 应用中心USB链路：服务启动已统一主机健康、头显HTTP/HTTPS、签名目录/版本直链及1字节Range检查；缺失映射或转发由单实例守护恢复，模拟断链自动恢复通过。37项相关主机检查及供给路由通过，未执行应用安装，Thunar原操作交用户确认，见[网络证据](../research/device-validation-phase6.md#应用中心usb访问链路恢复与启动检查)与[服务任务](../../AppCenterServer/docs/TODO.md)。

- 冷构建与仅安装：清空旧APK/设备数据及项目中间产物后，完整Debug构建重试、768项JVM和最终APK资产/签名检查通过；24合集新testing来源与a1匹配且头显HTTP/HTTPS连通。最终Debug仅安装，安装时未启动，后续进程出现未干预；初始化和使用由用户测试，见[P6.1-034](phases/phase-6.1.md)。

- 环境构建：当前配置选择261102-1，以固定GitCode编译后输入和官方rootfs构造初始环境；补丁与环境版本统一为日期及附号字符串，定义15项实际操作分段。进度已移除Debug明细，面板默认收起且统一挂载，保留中断后果提示、折叠动画及2/2旋转加载指示；失败清理须经双重确认与文字核验；独立Debug已清数据、卸载后重装且未启动，首次初始化与观感交用户确认。当前构造、运行验证范围见[P6.1-035](phases/phase-6.1.md)，通用已有环境更新见[P8-001/002](phases/phase-8.md)。

- 初始化配置与环境修订：固定镜像与统一构建配置已完成；已制定[离线补丁规范](../guides/PATCH-AND-APK-BUILD.md)，a1已固定GitCode软件输入并接入构建摘要门禁，[空缓存重建及完整Debug Gate通过](../research/initial-software-freeze-20261102.md)，另明确可替换操作、回退边界、双语声明与日期版本/修改即退出更新、顺序执行及正式版本起点覆盖验证。已有环境执行器和商店Syu边界未实现，见[P8-001/002](phases/phase-8.md)及[P6.1-011](phases/phase-6.1.md)。

- 系统初始化：只取消原开发机rootfs/guest-base和默认快照字节门槛，其它校验保持；干净目录自行取得资源并通过独立Debug完整初始化，修复0555覆盖与旧仓库强制降级，最终普通Debug总构建和14项设备状态检查通过，验证安装已清理，见[P6.1-032](phases/phase-6.1.md)。

- 应用服务：空仓启动、逐行警告、按目标下载及运行中补包保持；默认GitCode恢复已更新为1.0.56的24合集，独立Typora另发，25条公开Range通过。数据清理/重置已从UI、事务、配方和Debug入口移除，最终Debug保留数据安装且真实详情只剩卸载；373项JVM、213项供给检查（7跳过）及23项配置通过，凭据迁到.secrets，公共平台拆分仍是后续协议方向，见[发布核对](../../AppCenterServer/docs/gitcode-release-audit-20261101.md)及[卸载证据](../research/device-validation-phase6.md#应用中心仅保留普通卸载)。

- 凭据密钥环：初始化和共享会话已接入本机独立加密保险箱及Keystore自动解锁；105项JVM、真实密钥封存与16项设备存取/迁移/重启检查通过，用户旧凭据已迁移并保留原保险箱。最终Debug已保留数据安装，原Zotero复开被同包并行仪器测试中断，按用户要求交手动确认，见[凭据证据](../research/device-validation-phase6.md#凭据密钥环初始化与自动解锁)。

- 首选终端：已确认内置foot与Thunar的Xfce关联缺失，公共环境准备自动补齐并保留已有选择；87项Debug单测、构建及真机原菜单/中文空格目录pwd通过，自有窗口与目录已清理，见[复验记录](../research/device-validation-phase6.md#thunar首选终端关联)。


- 原生最小化：共享Wayland请求已转接对应PICO任务后台，最终Debug的GTK及普通Tabby恢复输入实图通过；Tabby首帧失败定位为gles的GBM空显示，已修正共享与APK后端为ANGLE Vulkan，CLI新修订签名仍待密钥，见[专项证据](../research/device-validation-phase6.md#原生最小化转接系统窗口)。

- 文件管理：多选入口与行标记已换为列表勾选和圆角方形矢量状态，退出按钮改为“取消”，静态编译后交手测；Delete已接入与按钮相同的删除确认，保留文字编辑行为，静态编译后交手测；目录切换条目重叠已加入按快照目录隔离动画及列表裁剪，Debug编译通过，原故障交手测；本轮补齐短暂气泡提示、软链接自身删除及逻辑导航路径；保留普通文件菜单过滤、粘贴高亮与按需定位、软链接显示与授权内打开，仅静态检查和Debug编译安装后交用户手测；精确入口合并、GIO元数据缓存、居中持久对话框及默认复选框、Ctrl剪贴与剪切半透明、多选退出、列表动画和禁用菜单已实现并保留数据安装Debug。已有局部真机证据；用户明确停止追加动态验证，剩余打开方式交互、禁用菜单视觉及头显动效由用户手动确认，见[本轮边界](../research/device-validation-phase6.md#文件管理对话框剪贴交互与gio缓存)与[应用问题](phases/phase-6.3.md#todo)。
- 截图：Linux 与播放器共用选区、标注、文字变换、撤销重做、复制和空间贴图；保存使用原 Activity 内的 SDK 空间面板。快捷键可设置，最新工具栏宽 492dp、按钮 36dp、图标 20dp，尺寸提示上移；167 项窗口 JVM 与真机 18 项专项通过，保留数据并清理自有窗口，头显观感待确认，见[最新尺寸与定位](../research/device-validation-phase6.md#截图工具栏再次缩小与尺寸提示上移)及[空间保存](../research/device-validation-phase6.md#截图导出响应与空间另存为)。
- 翻译：最大宽度从900dp减为450dp，手势、会话与独立窗口约束共用同一上限；保留20°折角、官方Adaptive及缩放期真实卸载UI/纯色叶节点，最终尺寸帧后重建渐显。用户已确认0°也跳，对照结束，原左缘故障仍开放；626项相关JVM及Debug构建等检查通过，主Debug已保留数据安装且摘要一致；未动态测试或开窗，见[宽度与整理记录](../research/device-validation-phase6.md#翻译最大宽度减半与全项目待上传改动整理)。
- 输入与侧栏：系统全功能键盘、内置 Fcitx 拼音、候选大小、拖动滚动和防误触已接入共享窗口路径；真实选词、切换和重建已有指定版本证据。侧栏将箭头显隐与真实窗口缩放分离，最终 Debug 18 项专项通过；触控板速度的非默认实际滚动、侧栏悬停和最终空间手感仍待确认，见[输入任务](phases/phase-6.md)与[箭头帧提交](../research/device-validation-phase6.md#侧栏箭头与缩窗帧提交)。
- 初始化与运行时：清单 1.0.56 的离线签名快照由独立 Debug 空白环境走正式准备流程，Firefox、imv、Mousepad、内置文件管理器和播放器身份及 GIO 打开通过；不含 Thunar，既有正常应用和原验证安装保留。普通用户 HOME、共享 D-Bus、Host desktop/MIME 桥和标准 Fontconfig 规则已统一；ARM 故障恢复仍按 Phase 6.2 独立验收，见[初始供给](../../AppCenterServer/docs/initial-apps-validation.md)与[共享文件管理](../research/device-validation-phase6.md#共享文件管理组件与默认文件管理器)。
- 底层修复：PRoot 0009～0012 保留 statx、目录 FD 与 netlink 的真实内核结果，并收敛退出对象回收；窗口共享层补齐 configure 序号关联、提交限流合并重绘、PNG 元数据与有界拒绝缓存。已有主机及对应 Debug 证据不等于完整应用审核，原实体缩放场景与扩展矩阵仍开放，见[Phase 6](phases/phase-6.md)及[应用问题清单](phases/phase-6.3.md)。
- 应用供给：新增 Typora、Tabby、Evince、Okular、Papers、Zotero 及内置文件管理器配置。Zotero 10.0.7-3 辅助窗通过共享 Gecko 创建上下文在首映前归父，独立主窗和归属隔离用例通过；滚动仍为软件路径；共享密钥环自动创建/解锁及旧凭据迁移已部署，原复开交用户手动确认，完整审核开放。Tabby 修订 5 以一次性安装默认关闭串口扫描，保留其它配置和官方程序，按钮体验待验，见[逐款状态](phases/phase-6.3.md)。
- 管理页：应用中心筛选与固定宽搜索框靠右，支持已安装筛选；主面板尺寸上下界、首页固定宽最近文件卡片及部分设置交互已有 Debug 证据。终端保留首页和开发入口，并列于“全部”末尾；其它本地入口只归“其他应用”，头显交互按[Phase 6.1](phases/phase-6.1.md)继续维护。
- 常规回归：所有 smoke 模式均为只读，不安装或启动应用、不创建或关闭窗口；旧完整参数下的 12 项只读检查通过。先前已中止的 GPU/窗口矩阵不补记通过，动态验证仅针对具体改动，见[回归范围](../research/device-validation-phase6.md#常规回归取消批量图形窗口)。

## 下一步

- `P6.1-019`：实际权限查询确认普通应用START_TASKS_FROM_RECENTS未授予（-1，INTERNET正对照0），不能直接采用Dock系统调用；按“可用才实施”未接入。普通UID公开视野召回仍受限，需PICO提供受支持入口，见[调用链与权限](../research/device-validation-phase6.md#系统dock召回窗口的实际路径与权限)。


- `P6-034`：保留20°及纯色真实卸载/最终尺寸恢复，左缘原故障仍开放，不再安排对照实验；用户已明确停止本轮动态验证，不运行仪器测试或主动开窗。
- `P6.1-029`、`P6-021`：保留文件管理、截图和保存面板的头显体验确认；恢复误删快捷记录须先取得原目录信息。具体交互和验收状态以对应阶段条目为准。
- `P6-011`、`P6-022`：共享 resize/重建、popup 与触控板的未闭合场景保持开放；不以只读 smoke 替代实际渲染或输入证据。
- `P6.1-006/007/024`、Phase 6.2：完成下载取消、中断恢复、跨应用未缓存合集与运行时安全退出/数据恢复的必要矩阵；不恢复历史批量开窗回归。
- `P6.3-012/013/040/041`：完成四款 PDF 应用剩余交互和管理员审核；Zotero 软件滚动路径、Papers 文件选择及 Evince 多文档输入等问题保留在逐款条目。
- `P6.3-010/011/024`：Chromium 启动准备与密钥环、Firefox 原认证入口及 VS Code 扩展/媒体等问题按现有责任层处理；用户已要求停止的 Chromium 优化不继续扩张。原有硬解收益不等于窗口 GPU 呈现或跨应用能力已完成。
- `P6.3-022`：Blender 继续从应用中心下架，普通 rev17 路径保持；GPU_NO_RETIRE 重放只用于诊断，故障未修复，不恢复早停或看门狗方案。Termius 没有匹配的公开 ARM64 Linux 制品，取得厂商制品前不接入。
- 其它应用审核与剩余供给按[Phase 6.3](phases/phase-6.3.md)和[服务 TODO](../../AppCenterServer/docs/TODO.md)维护；本地双服务、开发证书和设备连接按[本地操作](../../AppCenterServer/docs/local-testing.md)维护，正式来源与 Android Release 仍独立安排。
