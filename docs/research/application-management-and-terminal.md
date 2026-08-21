# 应用中心、pacman 图形前端与终端方案调研

> 更新时间：2026-08-14  
> 适用范围：PICO Swan / Android 16 宿主 + 独立 PRoot Arch Linux ARM + Smithay/Wayland

## 1. 结论

1. 主窗口应定义为 **SpatialDesktop 应用中心**，同时承担应用发现、安装/卸载、启动、运行实例管理、更新与恢复入口；普通用户不需要先学会终端或手写命令。
2. 普通用户看到的“应用商店”应是 **经过本项目验证的 GUI 应用目录**，不是把 Arch 仓库中所有库、驱动、字体和开发包平铺出来。完整 pacman 包搜索放在明确标记的“高级包管理”中。
3. 已安装 GUI 应用可以基于 XDG Desktop Entry 发现，但发现不等于兼容。`app-catalog` 需要把 `.desktop` 元数据、pacman 包归属和项目维护的 Wayland/XWayland/GPU 兼容清单合并后再展示状态。
4. 包管理执行层放在 Arch guest 内，以固定版本的 **libalpm** 实现单实例事务服务；Android Compose 只负责 UI，通过版本化 Unix socket IPC 接收计划、进度和结果。不要解析本地化 pacman 终端文本，也不必引入完整 PackageKit、D-Bus 与 polkit 栈。
5. shell 本身不能输出 Wayland 画面。Bash、Zsh 等 shell 只通过 PTY 读写字符，必须运行在终端模拟器中。默认终端采用 **foot**：它是原生 Wayland、轻量、可主题化。**Phase 6 起 foot/字体随 APK overlay 离线预装**，开终端不跑设备 `pacman -Syu`。
6. foot 首版每次启动独立进程，保证一个终端崩溃不带走其它终端，并让 `launchId`/进程/窗口生命周期一一对应。foot server/client 模式只作为 Phase 9 的可测优化候选。
7. **yay 只进终端**（官方 aarch64 发布包 + `git`/`base-devel`）。应用商店/发现视图不收录 AUR。

本轮只做上游资料和架构论证，不需要真机或 SSH。具体 UI、依赖尺寸、libalpm/PRoot 并发和安装恢复仍需开发阶段验证。

## 2. 普通用户如何确定并打开应用

### 2.1 主窗口信息架构

主窗口建议提供四个一级视图：

- **已安装**：可启动且未隐藏的 GUI 应用、内置终端、用户手动添加项；显示 Wayland/XWayland、验证状态和运行实例数。
- **发现**：项目维护的精选应用卡片，可按办公、开发、图像、媒体等分类；包版本、大小和依赖事务来自当前 pacman 数据库。
- **运行中**：按 `launchId` 分组展示应用实例及其一个或多个空间窗口，可打开新实例、聚焦、正常关闭或在超时后强制停止。
- **更新与管理**：系统更新、安装/卸载事务、下载进度、磁盘空间、失败恢复；完整仓库搜索放在“高级”入口。

启动应用不需要用户先选择窗口。用户点击应用卡片后，`RuntimeSupervisor` 创建 `launchId` 并启动进程；应用创建的每个 `xdg_toplevel` 再由现有窗口模型映射为独立 PICO 窗口。同一应用可以有多个 launch，每个 launch 也可能有多个窗口。

### 2.2 三类应用来源

|来源|普通用户展示|兼容性处理|
|---|---|---|
|内置条目|默认终端、诊断/恢复入口|版本随 APK/rootfs 固定，必须通过发布矩阵|
|精选目录|本项目维护的 Arch Linux ARM 包名、desktop ID、图标/说明与兼容元数据|只推荐实际验证过的版本/功能；不把“仓库中存在”写成“可用”|
|系统发现/手动添加|扫描安装包提供的 `.desktop`，或专业用户手动选择/配置|标为“未验证”直到静态检查或真实应用矩阵通过；X11-only 在 Phase 7 前不可启动或明确提示|

精选目录不是另建软件仓库。包和签名仍来自配置的 Arch Linux ARM 仓库；目录只提供产品层的可发现性、分类、兼容性和安全启动策略。未来若增加远程目录，必须签名、版本化并可回退；首版可把目录 manifest 随 APK 发布。

## 3. 应用发现与 `.desktop` 处理

freedesktop Desktop Entry 1.5 定义了应用菜单所需的 `Name`、`Icon`、`Exec`、`TryExec`、`Terminal`、`NoDisplay`、`Hidden`、`OnlyShowIn`、`NotShowIn`、`Categories` 等字段。产品应按 XDG data directories 合并系统级和用户级条目，并遵守覆盖/隐藏语义。

发现管线：

1. 由 package service 读取已安装包及文件清单，建立 `.desktop` 文件到包的归属；另扫描用户级 XDG application 目录。
2. 解析 `Type=Application`，应用 `Hidden`、`NoDisplay`、`TryExec` 和 desktop environment 过滤；未知类型不展示。
3. 按 Desktop Entry 规则解析本地化名称、图标和 `Exec` field codes，形成 argv template；不把 `Exec` 交给 `sh -c`。
4. `Terminal=true` 的条目不是直接执行，而是按 foot 的命令参数接口用受控 argv 包装：`foot [options] <command> <args...>`，仍不引入 shell 解释。
5. 合并精选目录中的 backend policy、启动参数、已知问题、GPU 要求与多实例策略。
6. 生成稳定 `appId`。优先使用规范化 desktop file ID；包名只是来源属性，不能替代应用 ID，因为一个包可能提供多个应用。

需要显式处理的边界：

- `DBusActivatable=true` 的应用在没有完整 desktop session bus/activation 支持时先使用其兼容 `Exec`，或标记不支持；不能假装 D-Bus activation 已实现。
- `OnlyShowIn`/`NotShowIn` 需要定义本项目 desktop name，例如 `SpatialDesktop`；缺乏明确兼容性时不套用 GNOME/KDE 假身份。
- 删除一个启动器卡片与卸载 pacman 包是两件事。前者只改用户目录偏好，后者必须经过依赖事务确认。
- 包升级、卸载或用户修改 `.desktop` 后，目录按文件/包数据库 generation 增量重建，不在每帧或每次主窗口重组时扫描 rootfs。

资料：[Desktop Entry Specification 1.5](https://specifications.freedesktop.org/desktop-entry/latest/)。

## 4. pacman 图形前端技术路线

### 4.1 为什么使用 libalpm

pacman 官方手册说明 pacman 自 3.0 起就是 libalpm 的前端，并明确 libalpm 可用于编写其它前端（包括 GUI）。libalpm 提供依赖求解、事务 prepare/commit、下载、签名/完整性、脚本和事件/进度/问题回调，适合向 UI 输出结构化状态。

不选择以下主路线：

- **解析 pacman stdout/提示符**：输出会随版本、locale、问题类型变化，交互问题难以可靠映射，且违反正式 IPC 不依赖日志文本的架构原则。
- **PackageKit**：虽有 ALPM backend，但会引入 packagekitd、D-Bus、权限模型和额外常驻开销；本项目只有一个受控 Android UI 和一个 guest，无需通用桌面抽象层。
- **Android 直接链接 guest libalpm**：Android native 使用 Bionic，rootfs libalpm 使用 glibc，直接跨 ABI 会污染边界。服务应作为 PRoot 内 guest 进程运行。

资料：[pacman(8)](https://man.archlinux.org/man/pacman.8.en)、[libalpm callbacks](https://man.archlinux.org/man/libalpm_cb.3.en)。

### 4.2 模块与 IPC

新增 `package-manager` 边界：

- guest `PackageService`：与 rootfs 固定的 libalpm ABI 一起构建/测试，独占 ALPM transaction，执行 search/plan/install/remove/sysupgrade；输出结构化事件。
- host `PackageManagerClient`：连接 app 私有、PRoot bind 可见的 Unix socket；校验 peer UID、协议版本、消息长度和事务 ID；把事件转为 UI state。
- `app-catalog`：不执行事务，只合并精选 manifest、已安装包、desktop entries、用户偏好和兼容性结果。
- `runtime-supervisor`：管理 PackageService 生命周期、互斥与故障恢复，但不理解包的 UI 分类。

建议事务状态：

`Idle → Refreshing/Resolving → AwaitingConfirmation → Downloading → Verifying → Committing → PostProcessing → Completed/Failed/RecoveryRequired`

每次 plan 至少包含：安装/升级/降级/删除包、依赖原因、下载量、安装后空间变化、冲突/替换、签名状态、项目关键运行时影响、是否需重启 Linux 会话。UI 显示 plan hash；确认后若数据库 generation 或 plan hash 已变则必须重新求解，不能提交旧计划。

### 4.3 Arch rolling release 约束

Arch 官方明确不支持 partial upgrade。尤其不能刷新数据库后只安装一个包而跳过完整升级。因此：

- 不在后台静默刷新并升级；用户触发安装/更新后先求解和展示完整事务。
- 一旦刷新 sync database，安装 GUI 应用必须与完整 sysupgrade 在同一受控流程完成，或先完成完整升级再安装。
- 更新失败且数据库已刷新时，PackageService 进入 `RecoveryRequired`，阻止新的安装/删除事务，直到完成升级或恢复已验证 base。
- 项目关键 Mesa/PRoot/Smithay 运行时不要靠长期 `IgnorePkg` 制造部分升级。能与系统包隔离的项目版本应放入版本化私有 runtime 前缀，并由启动环境选择；任何 ALPM 管理的关键包都纳入兼容预检。
- 安装、卸载和升级都要检查存储峰值。普通用户默认不删除 home 配置；清理配置是单独、清楚列出影响的操作。
- AUR、任意 PKGBUILD 和第三方仓库不属于普通用户商店。**终端预装 yay** 供高级用户；UI 检测 pacman lock/generation 变化并刷新未验证状态。

资料：[ArchWiki pacman：仅支持完整系统升级](https://wiki.archlinux.org/title/pacman)、[ArchWiki 系统维护（简体中文）](https://wiki.archlinux.org/title/Arch_Linux_System_Maintenance_%28%E7%AE%80%E4%BD%93%E4%B8%AD%E6%96%87%29)。

## 5. 启动、窗口与关闭语义

“应用”“启动实例”“空间窗口”“进程”不是同一个对象：

```mermaid
flowchart LR
    A["AppEntry / desktop ID"] --> L1["LaunchInstance A"]
    A --> L2["LaunchInstance B"]
    L1 --> P["process group"]
    P --> W1["xdg_toplevel / PICO window 1"]
    P --> W2["xdg_toplevel / PICO window 2"]
```

- 应用卡片的“打开”默认创建新 `launchId`；应用策略可声明 single-instance，但不能靠猜 pid 实现。
- “关闭窗口”只对一个 toplevel 发正常 close。PICO 窗口下方关闭按钮进入同一幂等状态机，给应用机会处理未保存内容/dialog；容器、surface 和 client 事件乱序时仍最终收敛。
- 主窗口“停止实例”先向该 `launchId` 的全部窗口发送正常关闭，等待有界 grace period；仍存活且不允许后台运行时再对受监管 process group 发送 TERM，最后才 KILL。
- 一个窗口关闭但同 launch 仍有其它窗口时不杀进程。最后一个窗口关闭后，默认 GUI policy 是在短暂 grace 后结束无窗口进程；明确声明 `backgroundAllowed` 的应用例外，并在“运行中”可见。
- “关闭应用全部实例”是强影响操作，要显示实例/未保存风险并确认；它不能等同于卸载。
- 卸载运行中的包默认阻止，先让用户正常关闭相关实例；不能边执行其二进制边无提示替换/删除。

PICO 关闭按钮到底提供“可取消的 close request”还是“容器已关闭通知”，仍要在 Phase 5 对目标 SDK 做一次最小生命周期核对；这不影响上述统一状态模型。

## 6. shell 与终端模拟器

### 6.1 shell 为什么不能直接显示

shell 是命令解释器。交互式 shell 的输入/输出连接到 pseudo-terminal，从终端驱动获得字符、行编辑和信号语义；它既不会创建 `wl_surface`，也不会渲染字体、光标和选择。终端模拟器才是 Wayland client：它管理 PTY、运行 shell、绘制文本并提交 buffer。

已有真机 G0 证明 Arch rootfs 中 Bash 可运行，但这只证明命令行程序能执行，不代表存在图形终端。rootfs 必须额外安装终端模拟器。

### 6.2 默认选择 foot

foot 的适配理由：

- 原生 Wayland，不需要 XWayland；
- 上游定位为 fast/lightweight/minimalistic，依赖集中在 fontconfig/fcft、pixman、Wayland、xkbcommon、ncurses 等基础组件；
- Arch Linux ARM aarch64 当前已有 `extra/foot`，页面显示安装体积约 930 KiB（不含依赖）；
- 支持主题、字体、padding、DPI、app-id、初始像素/字符尺寸，适合为 1920×1080 XR 窗口提供项目默认主题；
- 支持 `foot <command> <args...>` 和 server/client 模式，能够安全承载 `Terminal=true` 的 desktop entry。

首版策略：

- 固定 foot 与 `foot-terminfo` 版本，提供项目默认等宽字体、深浅主题、字号/padding 和稳定 app-id；允许用户在设置中选择主题/字号。
- 终端默认启动用户 shell；初始使用 Bash。Zsh/fish 等由用户安装后可在设置中选择，不把“极客感”绑定到重型默认配置。
- 每个终端 launch 独立 foot 进程。server/client 的共享字体/字形缓存可能降低内存和冷启动，但其单故障域和高负载主线程复用必须在 Phase 9 A/B 后决定。
- 不用 Kitty/Ghostty 等更重 GPU 终端作为最早正确性 Gate，避免把终端自身 GPU/扩展复杂度和主 BufferBridge 混在一起；后续可作为精选应用或兼容矩阵候选。

资料：[Arch Linux ARM foot aarch64 包](https://archlinuxarm.org/packages/aarch64/foot)、[foot(1) 手册](https://manpages.debian.org/testing/foot/foot.1.en.html)、[foot.ini(5)](https://manpages.debian.org/testing/foot/foot.ini.5.en.html)。

## 7. 分阶段落点

- **Phase 2**：rootfs 固定 Bash、foot/terminfo 和 libalpm 基础；建立 PackageService 的运行边界与 pacman 互斥，但不做完整商店 UI。
- **Phase 3**：用独立 foot 进程通过 `wl_shm` 完成首个真实终端窗口；确定字体、PTY、退出和 Wayland-only 启动基线。
- **Phase 5**：冻结 window/launch/process 的关闭状态机，PICO 关闭按钮与应用中心动作共用接口。
- **Phase 6**：实现应用中心、精选目录、已安装发现、libalpm GUI 事务、运行实例管理、手动添加，以及 IME/剪贴板/音频。
- **Phase 7**：目录中的 `xwayland-required` 应用在 XWayland 未安装时保持可解释的不可用状态；完成后进入兼容矩阵。
- **Phase 8**：升级/卸载/中断恢复、运行时隔离、目录 manifest 签名、SBOM 和供应链 Gate。
- **Phase 9**：应用中心交互、安装事务与多窗口共存性能；foot 独立进程和 server/client A/B。

## 8. 未证明与停止线

本轮已通过上游资料证明接口和包可用性，足以更新规划；没有必要现在连接设备。以下内容留在对应 phase：

- foot 及字体依赖在最终裁剪 rootfs 中的真实安装体积、启动时间和 BufferBridge 等级；
- libalpm helper 在 Termux PRoot selective tracing 下的下载、hook、文件锁、取消和崩溃恢复；
- Arch Linux ARM 实际镜像数据库中的精选 GUI 应用覆盖与大陆无 VPN 下载；
- PICO 系统关闭按钮的可取消/通知时序；
- 升级过程对项目私有 Mesa 与已运行 guest process 的影响。

达到 Phase 6 设计输入后停止，不在调研期实现 PackageService 或 UI。
