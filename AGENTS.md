# SpatialDesktop 项目协作约定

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

## 1.1 思考语言与协作界面

- 内部思考用英文；与用户交流、提交说明、项目文档用简体中文。
- 不要套用其它 coding agent 的起手口令、session 路径或“每轮必须通读全库”仪式。本仓库由当前 Cursor agent 维护，约定以本文件为准。

## 1.2 Shell 环境约定

- 脚本与命令行从 **WSL2/Linux Bash** 发起。Ubuntu 宿主入口是
  `scripts/bootstrap-ubuntu-linux.sh` 与 `scripts/build-linux.sh`（`scripts/bootstrap-linux.sh`
  为 Ubuntu 兼容名）；Arch 宿主入口是 `scripts/bootstrap-arch-linux.sh` 与
  `scripts/build-arch-linux.sh`。Android SDK/NDK、JDK、Gradle、Rust、Zig、Mesa/Arch
  构建域统一使用项目内 Linux 工具链。
- Android Studio 只作可选 IDE/PICO 插件宿主。Android licenses 由项目内 Linux
  command-line tools 管理。
- Gradle 的资产生产任务只调用 Bash/Linux 脚本，APK 只打包本轮 Linux 构建产物。
  真机 smoke/install/bench 全部使用 WSL 内的 Bash/Python 与 Linux adb 客户端；禁止
  正式入口调用 Windows PowerShell/`cmd.exe`。本机差异统一读取根目录、被 Git 忽略的
  `spatialstudio.local.toml`，Git 只分发参考配置；禁止在正式脚本中硬编码 Windows 工具
  路径、设备序列号、ADB host/port 或用散落环境变量覆盖。默认 WSL2 NAT 下设备 USB 归
  Windows，可按配置从 WSL 启动 Windows adb 作为无界面 USB daemon；所有设备入口统一
  经过 `scripts/adb-linux.sh`。Windows 防火墙只允许 WSL NAT 子网访问配置的程序与端口。
  本地模拟器可按配置直接启动 Windows X Server；新增其它 Windows 工具前必须先扩展并
  校验 config schema，不得绕过配置调用。
- 后台任务环境与前台 shell 不同（PATH 可能缺失）：脚本内用绝对/自探测路径，
  不要依赖交互 shell 的 PATH。

## 1.3 本地 Git 提交

仓库提交先保存在本地；未接到明确要求不要 push。

- **模块完成即提交**：一个模块（或一条可独立回顾的改动）在开发 + 测试通过后立刻 commit。主机单测必须绿；触及设备的改动还要相关 smoke 绿（或在提交说明里写明未跑及原因）。不要把整个 phase 攒成一次巨型提交。
- **按主题拆分**：产品代码按 phase/模块；文档与 research 尽量单独提交；根 `AGENTS.md` 约定变更单独提交。一次提交只做一类事。
- 提交说明写 why，前缀沿用 `feat`/`fix`/`docs`/`test`/`build`/`chore`。
- 不要提交凭据、keystore、gitignored 缓存、其它 agent 的 session / skills-lock 产物。
- `.agents/skills/` 是团队共享、随 Git 分发的项目 skill，属于应提交内容；
  `.agents/` 下其它本地状态和 `skills-lock.json` 仍不得提交。

## 1.4 真机测试分工（Debug agent / Release 用户）

- **Agent 跑 Debug**：日常/Gate 变更的设备 smoke、bench、探针矩阵都走 Debug APK
  （`RuntimeProbeReceiver` / `DevProbeReceiver` 只在 debug 源集）。Debug 全绿才算
  本轮设备验证做完。
- **Release 交给用户测**：agent **不要**自己装 Release、不要自己跑
  `smoke-device-linux.sh --configuration Release`（除非用户当轮明确要求）。Debug 测完后必须
  在回复里给出：构建/安装/smoke 命令、签名冲突处理、Release 分支实际断言什么
  （通常只有 dumpsys 静态项：无 probe receiver、非 DEBUGGABLE）、以及脚本
  **不会**覆盖的头显目视项。
- Release 强制正式 keystore（`install-linux.sh` 拒绝 debug 签名冒充）；debug↔release
  换装会 `INSTALL_FAILED_*`，需卸载重装（会清 app 数据，rootfs 要再装）。
- **Debug 签名换装数据重置授权**：为执行上述 Debug 真机验证，
  遇到 debug↔release 签名冲突时，agent 可直接卸载 `com.zkwz.spatialstudio`
  并重装 Debug，无需逐次询问；该操作获准清除 app 数据、rootfs 与 Linux home。
  换装后必须重跑 rootfs/overlay 安装验证，并在回复中明确报告已清除的数据与
  恢复结果。此授权不改变“Release 交给用户测”的分工。
- 未跑 Release 必须写进对应 `device-validation-phaseN.md` 的未证明项，并附上
  给用户的命令，禁止只写「未跑」而不写怎么跑。

## 2. 必读文档与权威顺序

按任务读，不要为开场仪式通读全库：

- 实现或修 bug：先读 `docs/progress/progress.md` 和当前 `phase-x.md`。
- 改架构、Gate、跨阶段范围：再读 `roadmap.md` 和会被动到的 research。
- 真机事实以 `docs/research/device-validation.md` 为索引，只打开当前阶段分册。
- `docs/research/` 保存当前技术结论与验证范围。按问题阅读相关文档；核实版本和证据后更新，不凭标题修改验证状态。

文档目录：

- `docs/research/device-validation.md`：真机验证索引；分册 `device-validation-early.md`、`-phase1.md` … `-phaseN.md`。事实不因计划愿望改写。
- `docs/progress/roadmap.md`：产品需求、架构、跨阶段决策、Gate。
- `docs/progress/progress.md`：当前阶段、下一步、近期决策（保持精简）。
- `docs/progress/phases/phase-x.md`：Phase 1～9（含 6.1/6.2/6.3）唯一 TODO、验证、退出条件。
- `docs/research/technical-route-analysis.md`：综合技术论证。
- `docs/research/x11-wayland-compatibility.md`：Wayland/X11/XWayland。
- `docs/research/development-environment.md`：Android/PICO/JDK/缓存。
- `docs/research/application-management-and-terminal.md`：应用中心与终端决策。

权威优先级：目标设备 release 真机证据 > PICO/Android/相关上游官方资料 > 可复现社区实现。文档冲突时按此判断并同步修正。

## 2.1 PICO 官方资料 skill

- 仓库级 skill 位于 `.agents/skills/pico-spatial-sdk/SKILL.md`。涉及 PICO OS 6、
  Spatial SDK、WindowContainer/Stage、Shared/Full Space、Spatial UI、PICO 生命周期、
  空间焦点、Plugin/Editor/Emulator 或 SDK 升级兼容时必须使用；与 PICO 行为无关的
  普通 Android、Linux/Wayland 工作不要误触发。
- 支持项目 skill 的 agent 通过 `$pico-spatial-sdk` 或描述匹配调用；不能自动发现
  `.agents/skills` 的 agent 必须在上述任务开始时完整读取该 `SKILL.md`，并遵守其
  按需引用规则。
- 需要当前官方事实时按 skill 联网读取 PICO 官方中文 `llms.txt`，确认语料版本后只读
  与问题直接相关的 Markdown/API 页面。PICO 产品结论必须核对官方资料与实际设备证据。
- 官方文档保持网络按需读取，不把整套动态语料复制进 Git。网络不可用时按 skill 的
  有界回退和未证明规则处理，不用旧文档静默填补关键接口或安全边界。
- 新建或实质修改项目 skill 时使用 `$skill-creator` 的结构与校验流程；skill、必要引用、
  UI 元数据和触发规范按主题提交，禁止提交初始化占位内容。

## 2.2 应用接入与部署 skill

- 仓库级 skill 位于 `.agents/skills/spatial-app-deployment/SKILL.md`。向测试软件配方、
  应用目录、APK/rootfs 资产新增应用，为应用增加 wrapper/启动特判或 Host 专用 Activity，
  以及把应用提升为“已验证/精选/可发布”时必须使用；只启动、使用或排查已经接入的应用时
  不要误触发。
- 应用审核状态、Guest/Host实现类型、服务分发配置和APK Debug/Release类型分别记录。
  当前应用收录使用本地目录服务与独立HTTPS文件服务；管理员确认指定版本和有效适配、
  完成客户端及服务供给后勾选应用TODO并标记verified。自动矩阵、GPU/安全/性能及APK发布
  在所属任务独立维护。所有非launcher窗口消费中央透明frame与内容小圆角，尊重自然尺寸、
  固定窗口、自由resize和媒体比例。
- 普通应用核对实际安装、入口与代表性内容；修改共享窗口、GPU、输入、生命周期或Host路径
  才执行对应模块回归。用户要求停止应用补测时，结束实验并完成已授权部署、状态更新和提交。
  必要产品适配保留并记录影响，临时探针/profile精确清理；应用收录不构成Android Release安装授权。
- Vim、GCC、SSH、Make等终端shell工具作为应用中心开发栏目中的仅包管理条目，
  提供安装/卸载，显示禁用的“打开”按钮，也不从卡片启动终端；已安装状态读取实际pacman包。
  预装不等于APK内置不可卸载；沿用依赖/底座保护，不伪造desktop或启动profile。
- imv等需要文件参数的GUI应用也显示禁用的“打开”，保留文件关联启动；中心直接打开
  与文件/窗口身份独立配置。全部列表优先文件管理器/主浏览器，低频社交及远程工具靠后。
  文件选择对话框不是独立文件管理器，不另建预装应用卡片。
- 新增共享窗口字段或独立 Surface 路径时，审核必须覆盖“定义者→传输→每个消费者→
  resize/recreate 恢复→实际像素/头显证据”；只看到 Bundle/JNI 参数已传递不算完成。

## 2.3 阶段 TODO 维护 skill

- 实施、验证、回归、阻塞、总结进展或规划重排时使用
  `.agents/skills/spatial-todo-maintenance/SKILL.md`，格式权威为
  `docs/progress/todo-format.md`。
- 客户端唯一清单为 `docs/progress/phases/phase-*.md`；独立分发服务器唯一清单为
  `AppCenterServer/docs/TODO.md`，设计在同目录 `plan.md`。应用逐款供给只在 Phase 6.3
  定义。客户端可通过稳定 ID 引用服务任务；服务项目仅维护内部任务和引用，不指定客户端阶段。
- 任务进展字段只保存最近日期、当前结果与剩余工作；验收全过才勾选完成。取消任务直接
  删除并修正依赖。更新精简 progress，并运行 skill 的 TODO 校验脚本。
- 主窗口是 SpatialStudio 管理页，包含首页、应用中心、窗口管理、下载更新和设置；
  应用中心客户端仅为其中的应用安装管理子模块。下载更新为 OTA 占位，环绕编辑器不在当前范围。

## 2.4 应用构建 skill

- 新增应用供给配方、维护应用版本或源码补丁、生成包与匹配客户端列表时，使用
  `.agents/skills/spatial-app-builder/SKILL.md`；应用接入审核仍使用部署 skill。
- 应用配方在 `AppCenterServer/apps/<应用或套件>/`；
  `AppCenterServer/apps/client-versions/<客户端版本>.json` 明确每个应用的安装包版本，
  同一清单作为客户端注册表与分发工具输入。应用下载、源码、sysroot、编译和产物统一位于该应用被 Git
  忽略的 `workspace/`，作为 §9 的应用构建专用目录；平台底座上游仍按 §9 管理。
- 对外每应用或套件只提供一个带应用名、版本和内容修订的tar.gz，包含相对固定APK基线的完整依赖、基线升级/GPU/入口包、签名数据库与原始包签名。客户端下载一个合集并安全解包，再由固定PackageService本地安装；内部标准pkg不提供独立直链。
- 源码补丁附自然语言理由和适用检查，版本锁固定来源/hash与补丁/hash；构建与制品核验
  证明包生成及相应来源/完整性检查，应用可用性由管理员确认；自动功能/平台Gate及APK发布分别记证。

- `AppCenterServer/` 文档独立描述应用供给、客户端生成与直链分发，不引用仓库外部阶段、
  项目 skill 或验证文档。README 只作宏观功能和结构介绍，具体应用版本的测试结果/进展
  写入 TODO 或相应验证记录；不得放入 README、AGENTS 或设计概述。

## 2.5 测试集维护与使用 skill

- 维护测试素材、重建测试集或向 Debug 应用/本地模拟器上传时，使用
  `.agents/skills/spatial-test-cases/SKILL.md`；只启动已准备好的应用不必调用。
- 支持 `$spatial-test-cases` 或描述匹配；不能自动发现项目 skill 的 agent 在上述任务
  开始时读取该文件。操作说明见 `TEST-CASES-NOTE.md`，不新增归档维护流程。

## 3. 开始编码前必须调研

任何新模块、依赖、GPU/窗口协议、Android/PICO 生命周期行为、rootfs/镜像/PRoot 机制或性能优化，在写产品代码前必须：

1. 定义要回答的具体问题、成功证据和停止线；
2. 查阅当前版本的官方/上游资料，记录版本和链接；技术问题优先一手资料；
3. 对照目标设备 Android 16/PICO XR 约束，不能套用普通 Linux DRM/KMS/systemd/桌面思路；
4. 检查现有 `docs/research` 是否已有真机结论，避免重复 probe；
5. 结论影响 roadmap/phase 时先更新计划或在同一变更中更新。

“深入调研”不是无限分析。只验证会改变路线或阻塞下一阶段的关键路径，达到证据阈值就停止，不把调研做成完整产品。

## 4. 规划与实验冲突时的处理

如果资料、代码行为和规划不一致：

1. 不为维护旧规划而绕过/隐藏问题；
2. 优先做只回答一个问题的最小 Debug 真机实验，使用 targetSdk 36、arm64 环境；正式 Release 验证交给用户；
3. GPU、PICO WindowContainer/Surface、Android SELinux/执行边界、PRoot、生命周期、性能/热等设备相关结论必须上真机，模拟器不能代替；
4. 记录设备 build、应用/依赖版本、步骤、命令类别、日志关键证据、结果、未证明内容和清理方法到 `docs/research/device-validation.md`；
5. 按实验结果修改 `roadmap.md`、对应 `phase-x.md` 和 `progress.md`。规划允许修改，事实不允许包装；
6. 临时 probe 达到停止线后删除源码、APK、下载、构建物、测试应用和凭据，不把探针演化成未评审产品代码。

不得将“成功编译”“能枚举 GPU”“创建了窗口”“社区有人跑过”写成真实出图/产品 Gate 已通过。G3-A/G3-B 已在 L1 通过；G4=L2 在此固件闭死。详见 `docs/research/device-validation-phase4.md`。

## 5. 阶段执行规则

- 默认按 `phase-1.md` 到 `phase-9.md` 顺序推进。可以依据实验拆分、合并或重排，但先同步 roadmap 和 progress。
- 开始某 phase 时，把 `progress.md` 当前阶段/下一步更新；完成前逐项检查该 phase 退出条件。
- 一个 phase 只有在必需任务、验证和文档同步都完成后才能标为完成。预算不足、接近完成或 demo 可运行不等于完成。
- 发现会推翻后续路线的高风险问题，暂停扩张功能，先跑最小真机 Gate。
- XWayland 是 Phase 7 可选兼容层，不得在 Wayland 主线未稳定前以纯 X11/Xvfb 快速方案污染架构。

## 6. 架构与代码质量

- 保持 `app-shell`、`spatial-window-host`、`runtime-supervisor/rootfs-manager`、`app-catalog/package-manager`、`wayland-core/window-model`、`buffer-bridge/host-renderer`、`input-bridge`、`xwayland-bridge`、`diagnostics` 的责任分离。
- 模块间使用明确、版本化接口和稳定 ID；禁止用全局单例、裸对象地址、PICO 临时数字 container ID 或解析日志代替正式状态/IPC。
- 单 PRoot session + 单 Smithay + 多 guest process/toplevel；不为每个空间窗口重复完整 Linux 会话。
- `xdg_toplevel` 映射空间窗口；popup/subsurface 默认留在父容器合成；parent/dialog 使用统一 `ToplevelModel`。
- 所有跨 Android Activity、PICO container、Surface generation、Wayland object 和 GPU buffer 的操作必须处理异步、乱序、重复回调和幂等关闭。
- 先保证正确性、清晰度、输入和稳定体验，再优化性能；不得通过破坏 UX 隐藏性能问题。
- 不默认引入完整 desktop/systemd/Xorg；每个依赖都要说明真实用户价值、体积、常驻开销、许可证和回退。

## 7. GPU 与性能硬约定

- GPU 是必需主路径。Vulkan 使用 Turnip KGSL，OpenGL 使用 Zink→Turnip；DRM/MSM render node 已被真机 SELinux 拒绝，不设计为主路线。
- BufferBridge 必须报告实际 L2 dma-buf、L1 GPU copy 或 L0 `wl_shm`，记录 format/modifier/fence/fallback reason；禁止把 GPU readback/CPU 上传标为零拷贝。
- 软件 renderer 只作诊断/安全模式，不得静默通过 GPU Gate。
- Guest Mesa 源码改动只经 `upstream/patches/mesa/`，流程以 `upstream/AGENTS.md` 为准。禁止在构建脚本里 sed Mesa 源码。安装后 ICD/EGL JSON 与 `$ORIGIN` RUNPATH 是 reshape，不是补丁。产物变化必须上调 `GPU_PROVISION_REV` 并真机回归。
- 性能测试必须包括其它 PICO 窗口/高质量虚拟环境共存，不只测空系统单窗口。
- 默认 1920×1080 的清晰体验优先；动态降分辨率/帧率必须可观测、平滑且有真机体验依据。
- 静止/遮挡/后台窗口基于 damage、frame callback 和 PICO 生命周期节流。

## 8. 日志、安全与隐私

- 日志从第一阶段实现并贯穿 Kotlin、Rust、PRoot supervisor、guest launcher、Mesa/GPU。使用 roadmap 定义的统一 schema、session/window/launch/process ID 和错误码。
- release 提供 Logcat 摘要、私有 rolling JSONL 和脱敏诊断导出；设置容量/速率上限。
- 日志详细级别跟随构建类型：debug 构建放行 DEBUG 级、release 只放行 INFO 及以上（`StructuredLog` minLevel 门控）；业务代码不散落 `BuildConfig.DEBUG` 日志守卫。
- 真机 PICO OS 把 logcat 过滤为 INFO 及以上（`persist.log.tag=I`）：DEBUG 级事件只在 JSONL 可见；smoke 与排查的 logcat 断言只用 INFO+ 内容。
- 禁止记录密码、私钥/token、按键正文、IME 正文、剪贴板正文、文件正文和不必要的完整私有路径。
- 不在仓库、脚本、文档保存 SSH 密码。调研需要 SSH 时优先临时 key；结束后停止 sshd、移除 ADB forward 和本地 known-host/askpass 临时文件。
- `.desktop Exec` 结构化解析为 argv，不把未知字符串直接交给 `sh -c`。
- release 不默认暴露 SSH/VNC/X11 TCP/调试 Activity；IPC 校验 peer UID、长度、FD 和协议版本。

## 9. 文件、依赖与环境卫生

- 临时验证放在项目内 `tmp/`，不再使用的日志、探针和脚本及时清理。大下载放 `downloads/`，产品工程只走 `SpatialStudio/`。
- 构建渠道为 Linux Android command-line tools/SDK Manager、Gradle wrapper/Maven、
  rustup/cargo；Android Studio、Spatial Editor/Emulator 是可选开发工具。
- rootfs 使用指定官方 Arch Linux ARM URL并固定 hash/date。pacman 镜像必须是 Arch Linux ARM 源，不能照搬 x86 Arch 国内镜像；正式冻结前做大陆无 VPN 真机网络验证且不关闭签名。
- PRoot/Mesa/Smithay/rootfs 与第三方依赖锁版本/commit/hash、记录许可证并可复现构建。
- PRoot guest 环境必须清洁 PATH/pkg-config/LD 配置，防止 Termux Bionic 头库污染 Arch glibc；产品运行不依赖 Termux App。
- **一切操作都在项目内进行，不得往项目外去下载或生成文件（除非用户明确要求）**：临时脚本/文件 → 项目内 `tmp/`；大文件下载缓存 → `downloads/`（含 AGENTS.md/gitignore，不提交内容）；宿主工具链 → `tools/`（如 zig，同上约定）；开源上游源码 → `upstream/`（smithay/proot/libandroid-shmem 为 submodule；补丁提交在 `upstream/patches/`；tarball 缓存 gitignored）；`docs/` 全量提交，不做排除；脚本引用一律相对仓库路径。
- **Git 跟踪文件不得写入项目外内容**：禁止把项目目录外文件/目录的内容或副本、
  本机绝对路径、设备序列号、IDE/SDK 安装位置及其它机器枚举结果写入任何被 Git 跟踪的
  文件。机器差异只能进入项目内且被 Git 忽略的 `spatialstudio.local.toml`、`tmp/`、
  `downloads/` 或 `tools/`；需要入库的上游内容必须经过已有的固定 URL/hash、submodule
  或补丁流程。调研文档仍可按权威资料规则记录公开链接和独立结论，但不得复制本机项目外
  文件来充当仓库输入或证据。
## 10. 改动同步与提交

文档只描述当前有效要求、实现、任务和验证范围。取消的模块、任务、规范和测试直接删除；
进展覆盖为最新结果。修改正文直接写有效要求、配置、事实与必要限制，删除失效内容和过程叙述。
版本追溯使用Git，文档按设计、执行规则、任务状态和验证证据分别维护。
代码与文档对齐后按 §1.3 提交。

- 新真机/实验事实 → 对应 `docs/research/device-validation-phaseN.md`，并更新索引 `device-validation.md`。
  分册只保存当前版本、已验证范围、仍存在的失败/限制和复现命令；覆盖失效结论，不累积开发过程。
  `progress.md` 保持精简，细节放分册。
- 架构、范围、主路径、Gate、跨阶段决策 → `docs/progress/roadmap.md`；
- 任务、实现顺序、验证或退出条件 → 对应 `docs/progress/phases/phase-x.md`；
- 当前阶段、下一步、近期决策 → `docs/progress/progress.md`，保持精简；
- 环境/JDK/Android Studio/缓存规则 → `docs/research/development-environment.md`；
- 命令行管线/smoke 断言约定 → `scripts/AGENTS.md`；
- X11/Wayland 结论变化 → `docs/research/x11-wayland-compatibility.md`；
- 每个产品模块目录必须有 `AGENTS.md`（责任、不得承担、依赖方向、不可回退的真机约定）。
  应用供给配方目录按 `AppCenterServer/AGENTS.md` 处理：只在存在应用专属例外时创建，
  无专属情况不建立通用模板；共享文件系统和流程规则放在上级约定。保持短，不复制根文件。
- 上游补丁（Smithay/PRoot/Mesa）→ `upstream/AGENTS.md`；Mesa 新增 GPU 补丁的编号、生成、reshape 边界、重编与 `GPU_PROVISION_REV` 以该文件为准。
- 新的长期协作规则 → 本 `AGENTS.md`。

结束前检查文档之间的版本、状态、路径、G0～G6 和阶段编号一致；用相对链接/路径，不引用已删除 probe 为现存源码。向用户汇报时区分“已验证”“推断”“计划”“未证明”。Debug 测完后按 §1.4 交代 Release 怎么测。
