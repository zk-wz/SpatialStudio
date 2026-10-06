# SpatialStudio 项目协作约定

本文件规定项目的开发、验证和提交要求。首次参与先读下面的核心规范，再按任务查阅对应章节；日常操作入口见 [README](README.md)。

## 核心规范

1. 在项目根目录使用 WSL2/Linux Bash，工具链和生成文件留在项目内。
2. 本机参数只写入不提交的 `spatialstudio.local.toml`，设备操作统一经过 `scripts/adb-linux.sh`。
3. 改代码前先读当前进展和所属阶段任务；关键技术改动先核对官方资料与已有真机证据。
4. 保持单 PRoot 会话、单 Smithay 合成器和 GPU 主路径，不为每个窗口创建独立 Linux 会话。
5. Agent 跑 Debug 真机验证；Release 使用正式签名，由用户安装和目视验收。各类验证不能互相替代。
6. 不记录凭据、输入正文和文件正文；机器信息、缓存与本地状态不进入 Git。
7. 完成一个模块就测试并本地提交，按主题拆分；没有明确要求不 push。
8. 文档先写公共规则，再写分项操作；每条 Bash 命令和每个正文段落写在一行，依靠阅读器自动折行。

## 1. 项目定位

本项目是在 PICO Swan（Android 16/API 36、PICO OS 6.2.0、arm64-only）上运行的 XR 空间 Linux 应用平台。它不是普通 Linux 桌面项目：Android/PICO 是宿主和最终显示/生命周期系统，Arch Linux ARM 运行在独立 PRoot 中，Smithay/Wayland 把每个 Linux 顶层窗口映射为 PICO Shared Space 的独立 Planar WindowContainer。

默认技术基线：

- PICO Spatial SDK Planar Window；`SpatialStudio/` 是唯一 Android/PICO Gradle 根工程；
- 单 APK、独立 Termux PRoot 分支构建，不依赖 Termux App；
- 用户指定的官方 Arch Linux ARM AArch64 rootfs；
- Smithay/Wayland 为显示主线；X11 仅由后续可选 rootless XWayland 兼容；
- Guest Vulkan 为 Turnip/KGSL，OpenGL 为 Zink→Turnip；Host 使用 Android vendor GPU 输出 PICO Surface；
- 默认 Linux buffer 1920×1080，主窗口毛玻璃开启，Linux 内容窗口关闭；
- PICO Spatial Editor/Emulator 是可选工具，不得成为命令行构建、CI 或真机 Gate 的硬依赖。

本文件中的常用词：

| 术语 | 含义 |
|---|---|
| Host / 宿主 | Android/PICO 一侧，负责最终显示、输入和生命周期 |
| Guest / 客体 | PRoot 中的 Arch Linux ARM 环境及其中运行的应用 |
| Gate | 阶段必须满足的验证条件；通过范围以具体检查和证据为准 |
| Smoke | 用来发现基础故障的快速检查，不等于完整功能验收 |
| Probe / 探针 | 用来回答特定技术问题的诊断工具，不能直接当作产品功能 |

## 2. 协作与执行环境

### 2.1 语言与工具

- 内部思考用英文；与用户交流、提交说明和项目文档用简体中文。
- 协作以本仓库约定为准，不绑定某个 coding agent，也不要求每轮通读全库或使用工具专属的开场流程。

### 2.2 命令行环境

- 所有脚本和命令从 WSL2/Linux Bash 发起。Ubuntu 使用 `scripts/bootstrap-ubuntu-linux.sh` 和 `scripts/build-linux.sh`，`scripts/bootstrap-linux.sh` 是 Ubuntu 兼容入口；Arch 使用 `scripts/bootstrap-arch-linux.sh` 和 `scripts/build-arch-linux.sh`。
- Android SDK/NDK、JDK、Gradle、Rust、Zig、Mesa/Arch 构建域统一使用项目内 Linux 工具链。Android Studio 只作可选 IDE/PICO 插件宿主，Android licenses 由项目内 command-line tools 管理。
- Gradle 的资产生产任务只调用 Bash/Linux 脚本，APK 只打包本轮 Linux 构建产物。
- 真机 smoke、安装和 benchmark 使用 WSL 内的 Bash/Python 与 Linux adb 客户端；正式入口禁止调用 Windows PowerShell 或 `cmd.exe`。
- 本机差异统一读取根目录中被 Git 忽略的 `spatialstudio.local.toml`，Git 只分发参考配置。正式脚本不得硬编码 Windows 工具路径、设备序列号、ADB 地址或端口，也不得通过散落的环境变量绕过配置。
- WSL2 NAT 下设备 USB 默认归 Windows，可按配置从 WSL 启动 Windows adb 作为无界面 USB 服务；所有设备入口统一经过 `scripts/adb-linux.sh`。Windows 防火墙只允许 WSL NAT 子网访问配置的程序和端口。
- 本地模拟器可按配置启动 Windows X Server。新增其它 Windows 工具前，先扩展并校验配置 schema，不得绕过配置直接调用。
- 后台任务的 PATH 可能与前台终端不同，脚本使用绝对路径或自行探测工具位置，不依赖交互终端的 PATH。

### 2.3 文件、依赖与缓存

| 内容 | 项目内位置与要求 |
|---|---|
| 临时验证文件 | `tmp/`；不再使用的日志、探针和脚本及时清理 |
| 大文件下载 | `downloads/`；目录约定由 AGENTS.md 和 gitignore 管理，不提交下载内容 |
| 宿主工具链 | `tools/`；如 Zig，目录约定由 AGENTS.md 和 gitignore 管理，不提交工具产物 |
| 平台上游源码 | `upstream/`；Smithay、PRoot、libandroid-shmem 使用 submodule，补丁提交到 `upstream/patches/`，tarball 缓存不提交 |
| 应用构建文件 | `AppCenterServer/apps/<应用或套件>/workspace/`；下载、源码、sysroot、编译与产物均留在该目录，不提交 |
| Android/PICO 工程 | `SpatialStudio/`；唯一 Gradle 根工程 |
| 项目文档 | `docs/` 全量提交，不设置内容排除；根目录保留项目入口、核心规范和操作指南 |

- 除非用户明确要求，下载和生成文件不得放到项目外。脚本中的项目路径使用相对路径。
- Git 跟踪文件不得包含项目外文件或目录的内容、副本、本机绝对路径、设备序列号、IDE/SDK 安装位置和机器枚举结果。本机差异只能保存在项目内且被 Git 忽略的 `spatialstudio.local.toml`、`tmp/`、`downloads/` 或 `tools/` 中。
- 需要入库的上游内容必须经过固定 URL/hash、submodule 或补丁流程。调研可以记录公开链接和独立结论，不能复制本机项目外文件作为仓库输入或证据。
- 构建使用 Linux Android command-line tools/SDK Manager、Gradle wrapper/Maven 和 rustup/cargo；Android Studio、Spatial Editor/Emulator 只是可选工具。
- rootfs 使用用户指定的官方 Arch Linux ARM URL，并固定 hash/date。pacman 镜像必须是 Arch Linux ARM 源；不能套用 x86 Arch 镜像，不能关闭签名。正式冻结前要在大陆无 VPN 真机网络下验证。
- PRoot、Mesa、Smithay、rootfs 和第三方依赖锁定版本、commit/hash，记录许可证并保持可复现构建。
- PRoot guest 保持干净的 PATH、pkg-config 和 LD 配置，避免 Termux Bionic 头文件或库污染 Arch glibc；产品运行不依赖 Termux App。

## 3. 开发流程

### 3.1 按任务阅读

按任务读，不要为开场仪式通读全库：

- 实现或修 bug：先读 `docs/progress/progress.md` 和当前 `phase-x.md`。
- 改架构、Gate、跨阶段范围：再读 `roadmap.md` 和受影响的调研文档。
- 真机事实以 `docs/research/device-validation.md` 为索引，只打开当前阶段分册。
- `docs/research/` 保存当前技术结论与验证范围。按问题阅读相关文档；核实版本和证据后更新，不凭标题修改验证状态。

文档职责如下；验证事实不能因计划调整而改写。

| 文档 | 职责 |
|---|---|
| `docs/research/device-validation.md` | 真机验证索引，按任务查阅 early 或对应 phaseN 分册 |
| `docs/progress/roadmap.md` | 产品需求、架构、跨阶段决策和 Gate |
| `docs/progress/progress.md` | 当前阶段、下一步和近期决策，保持精简 |
| `docs/progress/phases/phase-x.md` | Phase 1～9（含 6.1/6.2/6.3）的唯一 TODO、验证和退出条件 |
| `docs/research/technical-route-analysis.md` | 综合技术论证 |
| `docs/research/x11-wayland-compatibility.md` | Wayland、X11 和 XWayland 兼容结论 |
| `docs/research/development-environment.md` | Android、PICO、JDK 和缓存环境 |
| `docs/research/application-management-and-terminal.md` | 应用中心与终端决策 |

权威优先级：目标设备 release 真机证据 > PICO/Android/相关上游官方资料 > 可复现社区实现。文档冲突时按此判断并同步修正。

### 3.2 开始编码前的调研

任何新模块、依赖、GPU/窗口协议、Android/PICO 生命周期行为、rootfs/镜像/PRoot 机制或性能优化，在写产品代码前必须：

1. 定义要回答的具体问题、成功证据和停止线；
2. 查阅当前版本的官方/上游资料，记录版本和链接；技术问题优先一手资料；
3. 对照目标设备 Android 16/PICO XR 约束，不能套用普通 Linux DRM/KMS/systemd/桌面思路；
4. 检查现有 `docs/research` 是否已有真机结论，避免重复 probe；
5. 结论影响 roadmap/phase 时先更新计划或在同一变更中更新。

“深入调研”不是无限分析。只验证会改变路线或阻塞下一阶段的关键路径，达到证据阈值就停止，不把调研做成完整产品。

### 3.3 规划与实验不一致时

如果资料、代码行为和规划不一致：

1. 不为维护旧规划而绕过/隐藏问题；
2. 优先做只回答一个问题的最小 Debug 真机实验，使用 targetSdk 36、arm64 环境；正式 Release 验证交给用户；
3. GPU、PICO WindowContainer/Surface、Android SELinux/执行边界、PRoot、生命周期、性能/热等设备相关结论必须上真机，模拟器不能代替；
4. 将设备 build、应用/依赖版本、步骤、命令类别、日志关键证据、结果、未证明内容和清理方法记录到对应 `docs/research/device-validation-phaseN.md`，并更新验证索引；
5. 按实验结果修改 `roadmap.md`、对应 `phase-x.md` 和 `progress.md`。规划允许修改，事实不允许包装；
6. 临时 probe 达到停止线后删除源码、APK、下载、构建物、测试应用和凭据，不把探针演化成未评审产品代码。

不得将“成功编译”“能枚举 GPU”“创建了窗口”“社区有人跑过”写成真实出图/产品 Gate 已通过。G3-A/G3-B 已在 L1 通过；G4 对应的 L2 dma-buf 导入在目标固件链路不可用。详见 `docs/research/device-validation-phase4.md`。

### 3.4 阶段推进

- 默认按 `phase-1.md` 到 `phase-9.md` 顺序推进。可以依据实验拆分、合并或重排，但先同步 roadmap 和 progress。
- 开始某 phase 时，把 `progress.md` 当前阶段/下一步更新；完成前逐项检查该 phase 退出条件。
- 一个 phase 只有在必需任务、验证和文档同步都完成后才能标为完成。预算不足、接近完成或 demo 可运行不等于完成。
- 发现会推翻后续路线的高风险问题，暂停扩张功能，先跑最小真机 Gate。
- XWayland 是 Phase 7 可选兼容层，不得在 Wayland 主线未稳定前以纯 X11/Xvfb 快速方案污染架构。

## 4. 验证分工

### 4.1 Debug 由 Agent 验证

- 日常修改和 Gate 的设备 smoke、benchmark、探针矩阵使用 Debug APK；RuntimeProbeReceiver 和 DevProbeReceiver 只在 debug 源集。完成本轮相关 Debug 检查并通过后，才算本轮设备验证完成。
- 设备相关结论必须在目标设备验证，不能用模拟器代替。编译成功、枚举 GPU、创建窗口和社区案例不能当作实际出图或产品 Gate 通过。
- 为执行 Debug 真机验证，遇到 Debug 与 Release 签名冲突时，Agent 可直接卸载 `com.zkwz.spatialstudio` 并重装 Debug，无需逐次询问。该授权允许清除应用数据、rootfs 和 Linux home。
- 换签重装后，必须重跑 rootfs/overlay 安装验证，并明确报告清除了哪些数据以及恢复结果；此授权不包含 Release 安装。

### 4.2 Release 由用户验收

- 除非用户当轮明确要求，Agent 不安装 Release，也不运行 `smoke-device-linux.sh --configuration Release`。
- Release 强制使用正式 keystore；`install-linux.sh` 拒绝 debug 签名冒充 Release。Debug 与 Release 互换可能出现 `INSTALL_FAILED_*`，需卸载重装，会清除应用数据并需要重新安装 rootfs。
- Debug 验证完成后，回复必须给出 Release 构建、安装和 smoke 命令，说明签名冲突处理方式、脚本实际断言，以及仍需用户佩戴头显观察的项目。
- Release smoke 通常只有 dumpsys 静态断言，例如无 probe receiver、非 DEBUGGABLE；它不能替代头显目视验收。
- 未跑 Release 时，在对应 `device-validation-phaseN.md` 的未证明项中附上用户执行命令，不能只写“未跑”。

## 5. 架构与产品约定

### 5.1 模块与窗口模型

- 保持 `app-shell`、`spatial-window-host`、`runtime-supervisor/rootfs-manager`、`app-catalog/package-manager`、`wayland-core/window-model`、`buffer-bridge/host-renderer`、`input-bridge`、`xwayland-bridge`、`diagnostics` 的责任分离。
- 模块间使用明确、版本化接口和稳定 ID；禁止用全局单例、裸对象地址、PICO 临时数字 container ID 或解析日志代替正式状态/IPC。
- 单 PRoot session + 单 Smithay + 多 guest process/toplevel；不为每个空间窗口重复完整 Linux 会话。
- `xdg_toplevel` 映射空间窗口；popup/subsurface 默认留在父容器合成；parent/dialog 使用统一 `ToplevelModel`。
- 所有跨 Android Activity、PICO container、Surface generation、Wayland object 和 GPU buffer 的操作必须处理异步、乱序、重复回调和幂等关闭。
- 先保证正确性、清晰度、输入和稳定体验，再优化性能；不得通过破坏 UX 隐藏性能问题。
- 不默认引入完整 desktop/systemd/Xorg；每个依赖都要说明真实用户价值、体积、常驻开销、许可证和回退。

### 5.2 GPU 与性能

- GPU 是必需主路径。Vulkan 使用 Turnip KGSL，OpenGL 使用 Zink→Turnip；DRM/MSM render node 已被真机 SELinux 拒绝，不设计为主路线。
- BufferBridge 必须报告实际 L2 dma-buf、L1 GPU copy 或 L0 `wl_shm`，记录 format/modifier/fence/fallback reason；禁止把 GPU readback/CPU 上传标为零拷贝。
- 软件 renderer 只作诊断/安全模式，不得静默通过 GPU Gate。
- Guest Mesa 源码改动只经 `upstream/patches/mesa/`，流程以 `upstream/AGENTS.md` 为准。禁止在构建脚本里 sed Mesa 源码。安装后 ICD/EGL JSON 与 `$ORIGIN` RUNPATH 是 reshape，不是补丁。产物变化必须上调 `GPU_PROVISION_REV` 并真机回归。
- 性能测试必须包括其它 PICO 窗口/高质量虚拟环境共存，不只测空系统单窗口。
- 默认 1920×1080 的清晰体验优先；动态降分辨率/帧率必须可观测、平滑且有真机体验依据。
- 静止/遮挡/后台窗口基于 damage、frame callback 和 PICO 生命周期节流。

### 5.3 Linux 应用返回约定

Wayland 输入事件没有“客户端已处理或未处理”的回执。Host 不根据超时、窗口标题或画面变化猜测应用是否处理返回，也不按 Thunar、Chromium 或工具包名称特判。

共享能力声明位于 `SpatialStudio/app-catalog/src/main/resources/input-capabilities.json`。精选 catalog 可用 `backBehavior`，用户或系统 desktop entry 可用 `X-SpatialDesktop-BackBehavior` 显式覆盖；desktop/用户声明优先。能力注册与应用是否进入精选目录无关。

| 能力值 | 手柄 B / Android Back 行为 |
|---|---|
| `history-alt-left` | 向 Linux 应用发送一次 `Alt+Left` |
| `history-browser-back` | 向 Linux 应用发送标准 Browser Back 键 |
| 未声明或值无效 | 使用 `pico-system`，由 Android/PICO 执行窗口级返回 |

- Swan 可能把同一实体输入先投递为 KEYCODE_BACK，再投递为 Android 平台 Back。Host 在整个进程范围内关联并去重为同一输入事务，消费重复回调；即使当前 Activity 已关闭，迟到回调也不能关闭后面的空间窗口。
- 应用没有历史记录时，历史返回可以没有可见变化，不能据此自动关闭窗口。
- 鼠标 Back 在应用声明返回能力时作为 Linux BTN_SIDE 交给应用，未声明时走同一 PICO 回退。Forward 始终作为 BTN_EXTRA；未知按钮不能伪装为左键。

## 6. 日志、安全与隐私

- 日志从第一阶段实现并贯穿 Kotlin、Rust、PRoot supervisor、guest launcher、Mesa/GPU。使用 roadmap 定义的统一 schema、session/window/launch/process ID 和错误码。
- release 提供 Logcat 摘要、私有 rolling JSONL 和脱敏诊断导出；设置容量/速率上限。
- 日志详细级别跟随构建类型：debug 构建放行 DEBUG 级、release 只放行 INFO 及以上（`StructuredLog` minLevel 门控）；业务代码不散落 `BuildConfig.DEBUG` 日志守卫。
- 真机 PICO OS 把 logcat 过滤为 INFO 及以上（`persist.log.tag=I`）：DEBUG 级事件只在 JSONL 可见；smoke 与排查的 logcat 断言只用 INFO+ 内容。
- 禁止记录密码、私钥/token、按键正文、IME 正文、剪贴板正文、文件正文和不必要的完整私有路径。
- 不在仓库、脚本、文档保存 SSH 密码。调研需要 SSH 时优先临时 key；结束后停止 sshd、移除 ADB forward 和本地 known-host/askpass 临时文件。
- `.desktop Exec` 结构化解析为 argv，不把未知字符串直接交给 `sh -c`。
- release 不默认暴露 SSH/VNC/X11 TCP/调试 Activity；IPC 校验 peer UID、长度、FD 和协议版本。

## 7. 专项工作与项目 skill

按任务使用 skill，不因普通安装、启动或无关工作触发专项流程。不能自动发现项目 skill 的 Agent，在开始对应任务时完整读取其 SKILL.md，并按需读取引用资料。新建或实质修改项目 skill 时，使用 `$skill-creator` 的结构与校验流程；必要引用、UI 元数据和触发规范按主题提交，不提交初始化占位内容。

### 7.1 PICO 官方资料

**使用场景：** 涉及 PICO OS 6、Spatial SDK、WindowContainer/Stage、Shared/Full Space、Spatial UI、PICO 生命周期、空间焦点、Plugin/Editor/Emulator 或 SDK 升级兼容。与 PICO 行为无关的普通 Android、Linux/Wayland 工作不触发。

**入口：** [pico-spatial-sdk](.agents/skills/pico-spatial-sdk/SKILL.md)，支持 `$pico-spatial-sdk` 或描述匹配。

**要求：**

- 需要当前官方事实时，按 skill 联网读取 PICO 官方中文 llms.txt，确认语料版本，只读直接相关的 Markdown/API 页面。
- PICO 产品结论同时核对官方资料与设备证据；官方动态语料不整套复制进 Git。
- 网络不可用时使用 skill 规定的有界回退，并记录未证明项，不能用旧资料静默填补关键接口或安全边界。

### 7.2 应用接入与部署

**使用场景：** 向测试软件配方、应用目录或 APK/rootfs 资产新增应用，增加 wrapper、启动特判或 Host 专用 Activity，或将应用提升为已验证、精选、可发布。只启动、使用或排查已接入应用不触发。

**入口：** [spatial-app-deployment](.agents/skills/spatial-app-deployment/SKILL.md)。

**要求：**

- 应用审核状态、Guest/Host 实现类型、服务分发配置和 APK Debug/Release 类型分别记录。管理员确认指定版本及有效适配、完成客户端与服务供给后，才勾选应用 TODO 并标记 verified；自动矩阵、GPU/安全/性能及 APK 发布在所属任务独立维护。
- 当前应用收录使用本地目录服务和独立 HTTPS 文件服务。所有非 launcher 窗口使用中央透明 frame 和内容小圆角，尊重自然尺寸、固定窗口、自由 resize 和媒体比例。
- 普通应用核对实际安装、入口和代表性内容；修改共享窗口、GPU、输入、生命周期或 Host 路径时，执行对应模块回归。用户要求停止应用补测时，结束实验，完成已授权部署、状态更新和提交；保留必要产品适配并记录影响，精确清理临时探针/profile。
- 应用收录不构成 Android Release 安装授权。
- Vim、GCC、SSH、Make等终端命令由rootfs/guest-base提供，用户在终端自行管理，不作为应用中心的下载或仅包管理条目；不为其编写专门展示、分类、图标或禁用打开规则。未被官方供给收录的有效本地desktop入口统一归“其他应用”，由实际desktop解析启动，不借用同包其它入口的分类或审核。 “全部”只汇总应用中心官方可下载入口；具体分类依据精确desktopId和真实包身份。平台内置终端归开发，在首页可打开，不计入“全部”。未被供给收录的本地应用只出现在“其他应用”，不参与全部或官方分类；来源不由名称、安装方式或是否预装推断，目录离线时保持APK收录身份。
- imv 等需要文件参数的 GUI 应用禁用中心“打开”，保留文件关联启动；中心直接打开与文件/窗口身份独立配置。全部列表优先文件管理器和主浏览器，低频社交及远程工具靠后。文件选择对话框不单独建立文件管理器卡片。
- 新增共享窗口字段或独立 Surface 路径时，审核覆盖“定义者 → 传输 → 每个消费者 → resize/recreate 恢复 → 实际像素/头显证据”；只证明 Bundle/JNI 参数已传递不算完成。

### 7.3 阶段 TODO 维护

**使用场景：** 实施、验证、回归、阻塞、总结进展或规划重排。

**入口：** [spatial-todo-maintenance](.agents/skills/spatial-todo-maintenance/SKILL.md)，格式权威为 [TODO 格式](docs/progress/todo-format.md)。

**要求：**

- 客户端唯一清单是 `docs/progress/phases/phase-*.md`。分发服务器唯一清单是 `AppCenterServer/docs/TODO.md`，设计在同目录 `plan.md`；应用逐款供给只在 Phase 6.3 定义。
- 客户端可通过稳定 ID 引用服务任务；服务项目只维护内部任务和引用，不指定客户端阶段。
- 进展只保存最近日期、当前结果和剩余工作；验收全部通过才勾选完成。取消任务直接删除并修正依赖；更新精简 progress，运行 skill 的 TODO 校验脚本。
- 主窗口是 SpatialStudio 管理页，包含首页、应用中心、窗口管理、下载更新和设置。应用中心仅是安装管理子模块；下载更新是 OTA 占位，环绕编辑器不在当前范围。

### 7.4 应用构建

**使用场景：** 新增供给配方、维护版本或源码补丁、生成安装包与匹配客户端清单；应用接入审核仍使用部署 skill。

**入口：** [spatial-app-builder](.agents/skills/spatial-app-builder/SKILL.md)。

**要求：**

- 配方位于 `AppCenterServer/apps/<应用或套件>/`；`client-versions/<客户端版本>.json` 明确各应用安装包版本，同一清单同时作为客户端注册表与分发工具输入。应用构建文件使用各配方的 `workspace/`；平台底座上游仍按第 2.3 节管理。
- 对外每应用或套件只提供一个包含应用名、版本和内容修订的 tar.gz，包含相对固定 APK 基线的完整依赖、基线升级/GPU/入口包、签名数据库和原始包签名。客户端下载合集，安全解包后由固定 PackageService 本地安装；内部标准 pkg 不提供独立直链。
- 源码补丁附自然语言理由和适用检查，版本锁固定来源/hash 与补丁/hash。构建及制品核验只证明生成、来源和完整性；应用可用性由管理员确认，自动功能、平台 Gate 和 APK 发布分别记录证据。
- AppCenterServer 文档独立描述应用供给、客户端生成与直链分发，不引用仓库外部阶段、项目 skill 或验证文档。README 只介绍宏观功能和结构；具体版本测试结果与进展写入 TODO 或验证记录，不写入 README、AGENTS 或设计概述。

### 7.5 测试集维护与使用

**使用场景：** 维护素材、重建测试集或上传到 Debug 应用及本地模拟器；只启动已准备好的应用不触发。

**入口：** [spatial-test-cases](.agents/skills/spatial-test-cases/SKILL.md)，支持 `$spatial-test-cases` 或描述匹配。

**要求：** 操作说明统一见 [测试集指南](TEST-CASES.md)，不新增归档维护流程。

### 7.6 根目录文档维护

**使用场景：** 编写、审阅或重构根目录开发规范与操作指南，统一命名、格式、结构或改名引用；仅更新阶段 TODO、研究证据或其它目录文档时不触发。

**入口：** [spatial-root-docs](.agents/skills/spatial-root-docs/SKILL.md)，支持 `$spatial-root-docs` 或描述匹配。

**要求：** 使用该 skill 维护根目录文档，遵守第 9 节格式规则；只要求列问题时不改文件，已授权重构时完成正文、引用和检查。纯文档维护不触发设备操作或改变验收状态。

## 8. 提交与文档同步

### 8.1 本地 Git 提交

仓库提交先保存在本地；未接到明确要求不要 push。

- **模块完成即提交**：一个模块（或一条可独立回顾的改动）在开发 + 测试通过后立刻 commit。主机单测必须绿；触及设备的改动还要相关 smoke 绿（或在提交说明里写明未跑及原因）。不要把整个 phase 攒成一次巨型提交。
- **按主题拆分**：产品代码按阶段或模块拆分；文档与调研尽量单独提交；根 `AGENTS.md` 约定变更单独提交。一次提交只做一类事。
- 提交说明解释改动原因，前缀沿用 `feat`/`fix`/`docs`/`test`/`build`/`chore`。
- 不要提交凭据、keystore、gitignored 缓存、其它 agent 的 session / skills-lock 产物。
- `.agents/skills/` 是团队共享、随 Git 分发的项目 skill，应当提交；`.agents/` 下其它本地状态和 `skills-lock.json` 不得提交。

### 8.2 同步有效要求与证据

文档只描述当前有效要求、实现、任务和验证范围。取消的模块、任务、规范和测试直接删除，进展覆盖为最新结果；删除失效内容和过程叙述，版本追溯交给 Git。代码与文档对齐后按第 8.1 节提交。

| 变化类型 | 同步位置 |
|---|---|
| 新真机或实验事实 | 对应 `docs/research/device-validation-phaseN.md`，同时更新 `device-validation.md` 索引 |
| 架构、范围、主路径、Gate、跨阶段决策 | `docs/progress/roadmap.md` |
| 任务、顺序、验证和退出条件 | 对应 `docs/progress/phases/phase-x.md` |
| 当前阶段、下一步、近期决策 | `docs/progress/progress.md`，保持精简 |
| 环境、JDK、Android Studio 和缓存规则 | `docs/research/development-environment.md` |
| 命令行管线与 smoke 断言 | `scripts/AGENTS.md` |
| X11、Wayland 或 XWayland 结论 | `docs/research/x11-wayland-compatibility.md` |
| Smithay、PRoot、Mesa 上游补丁 | `upstream/AGENTS.md` 及其规定的补丁流程 |
| 长期协作规则 | 根 `AGENTS.md` |

- 真机分册只保存当前版本、已验证范围、现存失败/限制和复现命令，覆盖失效结论，不累积开发过程；细节不堆入 progress。
- 每个产品模块目录必须有简短 AGENTS.md，说明责任、不得承担的工作、依赖方向和不可回退的真机约定，不复制根文件。
- 应用供给配方按 `AppCenterServer/AGENTS.md` 管理，只有应用专属例外才建立配方 AGENTS.md；共享文件系统和流程规则放在上级，不创建通用模板。
- Mesa GPU 补丁编号、生成、reshape 边界、重编及 GPU_PROVISION_REV 按 `upstream/AGENTS.md` 执行。
- 结束前核对文档版本、状态、路径、G0～G6 和阶段编号一致。使用相对链接，不把已删除 probe 写成现存源码；汇报区分已验证、推断、计划和未证明。Debug 验证后按第 4 节交接 Release。

## 9. 文档写法

- 根目录保留 README.md 和 AGENTS.md；其它指南使用大写英文主题名，多词用连字符连接，如 CONFIGURATION.md、DEVICE-APPS.md、LOCAL-EMULATOR.md、TEST-CASES.md。标题使用简明中文说明用途，不用含义不明的 NOTE。
- 先说明用途、适用环境和公共前提，再写分项操作。相同类型的章节采用相同的信息顺序；不适用的项目可以省略。
- 每条 Bash 命令必须完整写在一行，禁止使用行尾反斜杠续行。独立命令仍各占一行，不把多条命令拼成一条。
- 每个正文段落或列表项写在一行，不因句子长而手工折行。不同主题拆成独立段落或列表项；标题、表格行和代码块保留各自语法需要的换行。
- 标题层级反映父子关系；标题与正文、正文与列表之间保留空行。比较、映射和目录职责优先用表格。
- 用直接、易懂的语言说明要做什么、为什么和如何判断完成。保留技术标识及有效约束，减少缩写堆叠；版本、审核状态和详细验证结果引用权威清单或记录，避免在多个操作指南中重复维护。
