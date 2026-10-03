# SpatialDesktop 功能路线图

> 规划版本：2026-10-04 直链重构版；目标：PICO Swan / Android 16 API 36 / arm64-only。
> 当前已知目标固件：PICO OS 6.2.0；工程冻结 SDK 版本由项目版本清单管理。
> 唯一 Android 工程：`SpatialStudio/`；独立分发项目：`AppCenterServer/`。

## 1. 本轮决策与任务入口

本路线图重构全部阶段任务和旧应用中心规划，先让功能可靠可用，再逐款提供审核应用。
删除旧 AppStream 全量商店、界面信息架构、图标/搜索/卡片/设置/环绕编辑器规划；已有代码
保留作为实现基础，不因为改计划就删除现有入口。本文不设计应用中心 UI。

- 客户端阶段唯一 TODO：[phases/](phases/)，条目有稳定 ID、状态、依赖、验收、日期附注与证据。
- 服务器独立设计：[AppCenterServer/docs/plan.md](../../AppCenterServer/docs/plan.md)。
- 服务器唯一 TODO：[AppCenterServer/docs/TODO.md](../../AppCenterServer/docs/TODO.md)。
- 当前工作与下一项：[progress.md](progress.md)；维护格式：[todo-format.md](todo-format.md)。
- 旧编号迁移与未完成边界：[plan-migration-20261003.md](plan-migration-20261003.md)。

## 2. 产品与首个功能闭环

在单 APK 内运行独立 Arch Linux ARM/PRoot/Smithay。Android/PICO 负责空间窗口、输入与
最终显示，Linux 应用负责文档与用户空间；每个真实顶层窗口进入统一空间窗口模型。
不启动完整桌面、systemd/Xorg，不为每个应用或窗口启动另一套 Linux 会话。

先在当前仓库持续运行两个独立进程：目录服务只发签名元数据/HTTPS直链，安装包由本地
Python HTTPS文件夹提供；正式计划以GitCode公开附件为文件宿主。客户端直接请求链接，
目录服务器不保存、代理或转发包。当前不部署/测试轻量服务器。

首个新来源闭环：取得可信目录→选择Mousepad固定版本→直接下载完整依赖ZIP→验hash并
有界展开为固定guest file仓库→libalpm求解完整升级/依赖→确认/验签提交→按APK本地策略
启动→编辑保存→正常关闭→卸载。testing用于显式Debug审核，stable才可普通/Release供给。
终端是APK内置离线应用，不进入下载安装目录，foot/terminfo受保护；额外应用逐款审核。

2026-10-04直链切片已实现schema v2签署URL/size/hash，141包完整ZIP约483MiB。
两个USB reverse让真机分别访问目录HTTP与文件HTTPS；本地CA仅Debug回环域受信，
guest只读已校验file缓存。首次包流量506616167字节全部由文件进程提供，目录158088字节。
旧native包服务驻留时换源被保护拒绝，重启Debug后新release完整安装/列举/离线卸载/
缓存重装通过，没有清rootfs/home。预取仍在确认前，下载取消/空间准入/完整中断恢复开放。
真实GitCodeURL未提供，公网/CDN/LAN未验证；本轮未重验输入保存/头显，不提升candidate。
详见[直链重构证据](../research/appcenter-direct-links-validation-20261004.md)。

功能 MVP 包含受控安装/卸载/更新、本地策略启动、多个真实窗口、保存/文件访问、键鼠/IME、
剪贴板/音频与会话恢复。目录只正式提供本项目审核的版本；包库不作为全部 GUI 应用列表。
手动添加与高级终端可保留，但未审程序不提升为普通商店应用；yay/AUR 不进入正式供给。

首批应用：foot、Mousepad、Thunar、GIMP、LibreOffice Writer/Calc/Impress、mpv、imv、
Chromium、Evince、Geany、File Roller。其它常用应用逐款排队，Blender 先证明 ARM 构建和
实际 GPU/backend。首批功能可先交付，完整阶段及发布 Gate 不能因此自动标完成。

## 3. 已完成底座与真实限制

事实权威：[真机验证索引](../research/device-validation.md) 和对应分册。规划重构不补造
通过记录，也不抹除历史失败；旧软件版本的证据不继承给新的滚动版本或服务器来源。

|范围|已验证|尚未证明或限制|
|---|---|---|
|Phase 1～3|独立工程/日志、PRoot/rootfs、Wayland 到 Host 真实出图基线完成|新版本功能仍须回归，L0 只作诊断|
|Phase 4|G3-A Vulkan 与 G3-B Zink 正确性在 L1 通过；Mesa 26.2.2 已有 Debug 回归|G4=L2 在该设备固件链路闭死，不能包装零拷贝；60fps 性能未闭合|
|Phase 5|G5 Debug 多窗口/父子/popup/关闭基线完成|Release、干净多窗性能与最终头显仍有待验项|
|现有包管理|libalpm helper/IPC v5 分页、事务保护与大量主机回归已实现|新固定来源正常事务及ARM7002/7003已证；写入中断、重启持久化与完整恢复未闭合|
|现有应用|若干历史版本编辑/保存/窗口测试已证|本轮来源和版本未审，22 款新 TODO 不自动标绿|
|运行时维护|lease、v7 供给保护、子树回执、rev-8 配方有主机/宿主/历史模拟器证据|真实ARM正常rev8供给已证；原始keyring再升级、异常监管者/保存退出尚未证|
|最新设备安装|最新Debug直链版已装，基础smoke通过，本轮未清数据；此前换签重置事实保留|此前原home/额外软件未恢复；完整矩阵和手动反馈待验|
|新分发服务器|只发签名直链的本地目录与独立HTTPS文件服务、141包ZIP及Debug真机安装管理|真实GitCode、stable、完整审核/切版/元数据恢复和生产部署未完成|

## 4. 架构与不可退回的约定

|模块|责任|
|---|---|
|app-shell|调用已有操作入口、持有用户任务/确认，不执行 shell/包事务|
|app-catalog|应用身份、已安装 desktop/包关系、签名目录投影；正式可安装范围以项目发布为准|
|package-manager / guest PackageService|libalpm 求解/下载/验签/提交/卸载，tx/锁/恢复，版本化 IPC|
|runtime-supervisor / rootfs-manager|单会话、结构化启动、供给使用权、原子基线安装/恢复|
|spatial-window-host|PICO 容器与 Surface/input 生命周期；稳定 WindowId 与 generation|
|wayland-core / window-model|真实 toplevel/parent/popup 模型、合成与窗口语义|
|buffer-bridge / host-renderer|L1 实际路径、格式/fence/damage/节流/错误可观测|
|input-bridge|键鼠、焦点、IME、剪贴板及坐标变换|
|xwayland-bridge|可选具体 X11 应用兼容，不污染 Wayland 主线|
|diagnostics|限量脱敏日志、能力/版本/错误码与诊断|
|AppCenterServer|离线签名直链发布、只读目录、元数据保留/撤回；独立HTTPS文件进程仅用于本地测试|

Linux Vulkan 使用 Turnip KGSL，OpenGL 使用 Zink→Turnip；Host 使用 vendor GPU 输出 PICO
Surface。实际 L1 GPU copy 不能写零拷贝，软件 renderer 不能静默通过 GPU Gate。Mesa 补丁
只经 upstream 补丁通道，变更资产 revision 并回归。默认 Linux buffer 为 1920×1080，
窗口尊重应用自然尺寸、固定窗和自由 resize；所有内容消费者落实中央透明 frame/小圆角。
不使用统一拉伸掩盖内容问题，popup/明确 parent 留在对应父容器。

稳定 appId/desktopId/launchId/processId/windowId 分开；不以日志、裸指针、PID 猜父子关系。
生命周期与操作处理异步、重复、乱序、generation 失效；正常关闭允许保存/取消，强制停止
和卸载是不同事务。不把 Android 强停描述为可保证不损坏正在写入的 guest。

## 5. 包管理与启动方案

### 5.1 固定版本而非设备滚动拼装

继续使用现有 guest libalpm，而不是自行实现包解压/依赖管理。发布对象是匹配同一 runtime
的包/仓库 DB/签名集合，覆盖 APK base/overlay 的已安装受管包和受支持应用；共享依赖只存
一份。普通 ARM 二进制可直接审入，改过的软件在独立构建机编译，不在服务器或头显编译。

客户端一次事务绑定 releaseId、runtimeId、目录 hash、tx、generation 与 planHash；所有
页完整后才确认。HTTPS包链接由签名目录授权；来源身份为固定release/runtime/hash，而非
要求文件域名与目录相同。不向文件宿主传开发者密钥或账户token。刷新后的完整系统升级加目标包在同一已审集合内求解，避免 partial upgrade。
目录/包/数据库分层验签，不关闭签名，不自动混入官网、其它镜像或未知来源的“缺包”。

失败进入可观察恢复态，未知结果只查询原事务；先核实锁/已装 DB/部分写入，再继续修复。
保留旧发布帮助重新安装/基础恢复，不承诺 libalpm 原子回滚。home 保留与基线恢复必须用
实际数据布局验证；换装签名卸载会清数据，不能把该操作写成保留 home 的升级。

统一来源覆盖 PackageService、keyring/GPU 供给、准备启动时的依赖，不能只改一个 URL。
用户指定官方 rootfs 的固定 URL/hash 基线不变；服务可以提供匹配升级集合，不能悄悄把
APK 变成每次启动下载 rootfs。终端混入外源/未审包须识别并阻止商店继续混合更新。

### 5.2 客户端固定启动策略

采用用户选择：启动命令、参数、环境、wrapper 随 APK 的本地版本化策略表发布，通过统一
launcher 执行。服务器仅声明已审 app/package/version 与 `launchProfileId`；本地检查
appId/desktopId/包身份/版本范围、runtime/backend 后选择策略。未知策略拒绝，需要用户
更新 APK；不能接收服务器下发的 Exec、env 或 shell。新增启动方法需 APK 更新；同一已知
策略允许范围内的已审应用版本可只更新服务器目录。

已有 curated overrides/GuestProvisioner/GuestAppLauncher 是承载基础；首轮已经固定Mousepad
身份/版本/profile握手，完整多应用注册迁移仍开放。不是把 app 名 if/else 散落在界面/compositor，也不删除既有结构化 `.desktop` 解析。
发现用户手动程序可以沿现有未审路径，但不能借其入口绕过正式供给身份验证。

### 5.3 安全与来源依据

2026-10-03 核对 [pacman.conf(5)](https://man.archlinux.org/man/pacman.conf.5.en) 的仓库、架构、
签名及 [repo-add(8)](https://man.archlinux.org/man/repo-add.8.en) 的包数据库/签名能力。
完整版本集合、信任策略、profile 映射为项目设计，仍需真实 libalpm 和设备实验证明。
AppImage/Flatpak 不作为首版主线；具体高价值应用需要时另做兼容与开销实验。

## 6. 重新评估的阶段规划

|阶段|主题|状态/退出重点|唯一 TODO|
|---|---|---|---|
|1|工程/日志|历史基线完成，保留而不返工|[Phase 1](phases/phase-1.md)|
|2|PRoot/rootfs|历史基线完成，新恢复另列|[Phase 2](phases/phase-2.md)|
|3|Wayland/Surface|历史正确性完成|[Phase 3](phases/phase-3.md)|
|4|GPU/L1|G3 正确性完成，L2 阻断保留|[Phase 4](phases/phase-4.md)|
|5|统一多窗口|G5 Debug 基线完成|[Phase 5](phases/phase-5.md)|
|6|应用可用底座|输入/音频/窗口/当前 Debug 回归与通用性能仍开放|[Phase 6](phases/phase-6.md)|
|6.1|固定来源包管理/启动|签名目录、完整计划、恢复、profile、首款服务闭环|[Phase 6.1](phases/phase-6.1.md)|
|6.2|维护/退出/恢复|ARM 供给保护、正常保存关闭、安全停止、home 迁移|[Phase 6.2](phases/phase-6.2.md)|
|6.3|逐款应用供给|22 款独立 TODO，先 P0/P1，再 P2；历史版本只附注|[Phase 6.3](phases/phase-6.3.md)|
|7|可选 XWayland|高价值具体应用驱动，G6 才能称通过|[Phase 7](phases/phase-7.md)|
|8|发布/升级/供应链|正式签名、版本、许可证/源码、恢复、用户 Release 反馈|[Phase 8](phases/phase-8.md)|
|9|性能/长稳/持续应用|真实共存/热/输入/下载与发布验收，延期布局能力保留未证|[Phase 9](phases/phase-9.md)|

执行默认顺序依然是 1→9，明确的并行切片如下：服务器 A0～A2 与客户端 P6.1-001～008
主机工作可以先行；A2 必须包含 SRV-A2-004 的当前 WSL 持续部署和 SRV-A2-005 的真机
目录/候选包访问，不能把开发机 localhost 或测试服务器当作设备可达证明。客户端
P6.1-012 接入显式本地 endpoint，未来远端只替换受控环境配置。P6.2 对 ARM 故障的验证是包供给安全前置，先做相关子项再服务联调。
Phase 6.3 首款应用用于 P6.1 首款 Gate，故先完成对应底层 P6.1-008，再测试应用，最后
关闭 P6.1-009；不能把 Phase 6.1 整体完成作为首款应用的前置制造循环。余下应用按共享
底座依赖逐款加入，兼容失败先修共享功能，不继续堆应用专用特判。

## 7. Gate 与发布范围

|Gate|当前事实/责任|
|---|---|
|G0|独立 PRoot+glibc 基线通过，最新版本再回归|
|G1|多 PICO 容器/独立 Surface 基线通过|
|G2|Wayland/shm 产品出图正确性基线通过|
|G3-A/G3-B|Vulkan 与 Zink 路径正确性在 L1 通过；连续性能 Gate 单独开放|
|G4|目标链路 L2 闭死，维持 L1，不能标 L2 通过|
|G5|历史 Debug 多窗口基线通过；最终版本回归/Release 按实际证据|
|G6|可选 XWayland，尚未通过，不阻塞 Wayland-only MVP|
|新来源 Gate|P6.1-009 + SRV-A3，真实固定来源安装/使用/卸载与故障矩阵|
|应用审核 Gate|Phase 6.3 每个具体版本的功能+共同契约；不以安装成功顶替|
|发布 Gate|Phase 8 正式签名/来源/恢复/安全/许可 + Phase 9 当前冻结范围性能/用户验收|

功能 MVP 不等于完整 Phase 6 已完成；首批供给不等于22款全完成；主机服务通过不等于
真机兼容。Agent 日常使用 Debug，用户测试正式 Release。只做静态 dumpsys 的 Release
smoke 不能证明空间光学画面、真实输入、音画同步或文档保存，交接需提供命令和人工项。

当前用户在真机手动测试，禁止操作模拟器；没有新的测试要求时不自主恢复设备任务。
本轮用户已授权Debug真机安装联调，交付后等待手动反馈；Release继续按用户分工执行。

## 8. 官方资料与需进一步实证的边界

2026-10-03 通过官方中文 [llms.txt](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)
确认语料覆盖 PICO OS 6.1，按需读取
[WindowContainer 生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)。
该资料约束生命周期与可见/焦点概念，不能证明当前 OS 6.2.0 真机回调或环绕承载能力；本轮
不升级 SDK、不新增 PICO 接口。空间布局若恢复优先级，另行做同版本资料核对与最小真机
实验，不沿旧 W0 愿望推进。

用户因按量带宽费用取消轻量服务器存包/开发者密钥暂存分支。ArtifactStore历史验证保留，
本地凭据/配置/证书已删除、入口禁用；SSH被远端关闭，停服/撤销尚未确认，见
[停用记录](../../ArtifactStore/docs/retirement.md)。本地分发和初始化不再依赖ART-S2；
后续A4只规划元数据保留/失效链接/撤回恢复，远端目录部署延期到用户另行要求。
目录进程无需包目录即可部署；本机URL/端口/TLS材料统一validated配置，例子随Git。
本地直链切片与真机正常安装管理通过，不关闭A0～A5；实际GitCode匿名下载/重定向/
失效链接、完整生产审核和客户端磁盘峰值仍需实证。
