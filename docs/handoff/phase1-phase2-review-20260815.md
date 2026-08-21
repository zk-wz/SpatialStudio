# Phase 1 / Phase 2 项目现状审查与交接

> 历史快照：本文的 Windows 路径、PowerShell 命令和当时构建缺口只描述
> 2026-08-15 审查现场；当前构建要求以根 `AGENTS.md`、
> `docs/research/development-environment.md` 和 Linux 脚本为准。

审查日期：2026-08-15  
审查范围：Phase 1、Phase 2 的规划、源码、模块约定、构建脚本、自动化测试和已有真机记录。  
审查性质：只读审查；本轮未修改产品代码、构建脚本、roadmap、phase 或 progress。

## 1. 结论先行

项目已经打通 Phase 1 和 Phase 2 的主要原型链路，模块骨架、结构化日志、官方 Arch Linux ARM rootfs 安装、独立 PRoot、常驻 guest-init 和宿主控制协议都有真实实现，已有 debug 真机证据也比普通“能编译”更充分。

但按现有 phase 退出条件衡量，**Phase 1 基本完成，Phase 2 尚不能正式标记为完成**。当前更准确的状态是：

- Phase 1：主体完成，仍有日志单位、构建依赖图、模块约定同步等质量收尾；
- Phase 2：debug 核心链路已通过真机验证，但 release 完整流程、持久用户目录、IPC 握手/故障恢复、rootfs 安全与原子切换等仍有实质缺口；
- 在进入 Phase 3 大规模功能开发前，建议先做一次短的“Phase 2.5 稳定化”，否则终端、应用中心和 Wayland 进程管理会建立在不稳定契约上。

这不是推翻现有路线。独立 PRoot + Arch Linux ARM + guest-init + 版本化控制协议的主方向仍然合理，需要优化的是边界条件和验收闭环。

## 2. 本轮核查证据

### 2.1 已运行的本地验证

| 验证 | 结果 | 说明 |
|---|---:|---|
| Gradle `test testDebugUnitTest checkModuleBoundaries` | 通过 | 226 tasks；现有 XML 汇总为 100 tests、0 failure、0 error、0 skipped |
| Rust `cargo test --workspace` | 通过 | 16 tests 通过、1 ignored；多个占位 crate 仍为 0 tests |
| Rust `cargo fmt --all -- --check` | **失败** | guest-init、rootfs-extract、rootfs-transcode、native-bridge 等存在格式差异 |
| 编译警告 | 有 | guest-init 协议常量未使用、extractor 未使用变量/导入、native-bridge 未使用取消逻辑等 |

Gradle 验证还暴露出一个构建管线问题：运行单元测试会触发 guest-init、PRoot 和 JNI native 构建。测试虽然通过，但快速 JVM 测试不应默认承担昂贵或可能依赖网络/上游目录的 native 构建副作用。

### 2.2 已有真机证据

依据 `docs/research/device-validation.md`：

- debug APK 已在目标 PICO Android 16 真机上完成 rootfs 解包、PRoot 启动、guest-init 控制和命令执行；
- debug smoke 已记录 50/50 成功以及恢复测试 10/10；
- 常驻会话的单次命令延迟显著低于每次重启 PRoot；
- release 目前只验证到启动/banner，完整 rootfs 安装和 session 命令仍待用户在真机手动触发确认。

因此“核心路径大致可行”已经得到支持，但 Phase 2 的 release 退出 Gate 尚无完整证据。本轮设备未连接，没有补充新的真机事实。

## 3. 阶段验收对照

| 目标 | 当前事实 | 判定 |
|---|---|---|
| Phase 1 多模块骨架与依赖方向 | 已建立 Android/Rust 模块，基础边界检查可运行 | 基本通过 |
| 统一结构化日志 | Logcat + JSONL、字段、错误码、脱敏和滚动均有实现 | 基本通过，但 `durationMs` 单位错误、跨重启容量计数有误 |
| 命令行构建和最小测试 | Gradle/Rust 构建测试可运行 | 通过，但构建任务依赖图和可复现性需收紧 |
| 官方 Arch Linux ARM rootfs 打包/安装 | 已有转码、asset、JNI extractor、安装管理器及 debug 真机证据 | debug 主线通过 |
| 独立 PRoot，不依赖 Termux App | 已构建并打包独立 PRoot，已有真机运行证据 | 通过 |
| 单 PRoot + guest-init + 版本化控制协议 | 主链路已实现，常驻命令有真机数据 | 部分通过；握手和版本并未真正强制验证 |
| 持久普通用户 HOME | bind 了 `/home/spatialdesktop`，实际工作目录和 HOME 却仍为 `/root` | **未通过** |
| rootfs 中断恢复和原子安装 | 有 staging、取消和启动恢复 | 部分通过；并发、替换窗口和链接逃逸未闭环 |
| release 完整安装并独立执行终端命令 | 只有 release 启动证据 | **未通过** |
| 大陆无 VPN pacman 镜像与签名验证 | 规划中要求，现有记录未形成最终真机证据 | **未通过/待确认** |
| O2/O3、LTO、seccomp A/B | 明确留待后续 | 未完成；可作为性能收尾，不必阻塞所有 Phase 3 设计工作 |

## 4. 建议在 Phase 3 前处理的问题

以下按优先级排列。P1 建议在终端和应用中心接入真实 guest 进程前处理；P2 可与 Phase 3 前半段并行，但应设清晰 Gate。

### P1-1：持久用户目录实际上没有生效

证据：

- `RuntimeSupervisor.kt:221` 用 `-w /root` 启动 PRoot；
- `RuntimeSupervisor.kt:229` 设置 `HOME=/root`；
- `native/crates/guest-init/src/exec_helpers.rs:65-70` 的默认环境同样是 `HOME=/root`、`USER=root`；
- 宿主虽把目录 bind 到 `/home/spatialdesktop`，但当前启动链没有使用它。

影响：用户安装的 shell 配置、终端配置和应用配置会写入版本化 rootfs 的 `/root`，重装或切换 base 时可能丢失；后续 pacman 权限模型也会被“永远 root”绑死。

建议：明确 guest 运行身份模型。最低限度应将默认 `HOME`/cwd 指向持久 bind 目录，初始化 passwd/group 和目录权限，并加“重装 rootfs 后用户配置仍存在”的自动化/真机用例。是否完全降权可单独论证，但数据层必须先与只读/可替换 base 分离。

### P1-2：IPC 把“socket 已连接”误当成“协议已就绪”

证据：

- `RuntimeSupervisor.kt:323` 一连接就写入 `guestSocket`；
- `RuntimeSupervisor.kt:416-422` 的 `awaitGuestInit()` 仅检查 socket 非空；
- Android `SessionCtlCodec.decode` 和 Rust `guest-init/protocol.rs:62` 都能反序列化消息，但未拒绝不支持的协议版本；
- `PROTOCOL_VERSION` 在 guest-init 测试构建中甚至被报告为未使用。

影响：旧版/错误 guest-init、半连接或尚未发送 Hello 的进程都可能让 session 进入 RUNNING。Phase 3 一旦并发启动应用，故障会表现为随机超时而非明确的版本错误。

建议：建立严格状态序列 `socket connected -> Hello(v) validated -> Ack -> READY`；在 codec 两端拒绝未知版本；只有握手完成才发布 RUNNING。为版本不匹配、Hello 超时、乱序消息和重复 Hello 增加双端契约测试。

### P1-3：Supervisor 的失败、断线和并发状态未闭环

证据：

- `startSession()` 在 PRoot 已启动但等待 guest-init 失败时只进入 FAILED，没有保证杀进程和清理资源；
- control loop 异常被吞掉，RUNNING 不一定转为 FAILED，也不会统一完成/取消 pending command；
- `writeLine()` 吞掉写异常，`launchCommand()` 超时后仍返回 LaunchId；
- 多个公开 suspend 方法运行在普通 `Dispatchers.IO` 上，状态机、socket 输出和 start/stop/launch 没有单线程 actor 或 Mutex 串行化保证。

影响：可能出现孤儿 PRoot、假 RUNNING、60 秒后仍被视作成功提交、并发写帧以及 start/stop 竞态。后续窗口生命周期会放大这些问题。

建议：把 Supervisor 改成单一命令 actor 或明确的 Mutex/单线程 dispatcher；所有失败路径集中 cleanup；断线完成所有 pending deferred 并改变 session 状态；提交失败和等待退出超时使用不同结果类型，不能只返回 LaunchId。

### P1-4：rootfs extractor 的路径防护不完整

证据：

- `native/crates/rootfs-extract/src/lib.rs:123-139` 只校验 archive entry path；
- symlink target 在 `:208-228` 未做约束；后续普通文件可能沿已创建的 symlink 父目录写出 staging；
- hardlink target 在 `:230-250` 直接通过 `dest.join(...)` 生成，绝对路径或 `..` 未受到等价校验；
- 当前测试只有普通 `../` entry traversal，没有覆盖 symlink-ancestor escape 和 hardlink target escape。

影响：当前 APK 内官方 asset 属于受信输入，近期利用面有限；但实现宣称具备 traversal guard，且未来 rootfs 更新/下载一旦出现，问题会上升为宿主私有目录写越界。

建议：不要依赖 canonicalize 一个尚未存在的目标。逐段用 `symlink_metadata` 拒绝 symlink ancestor；单独验证 link target 的绝对路径和 `..` 语义；加入恶意 tar 回归测试。对无法安全还原的链接应明确失败，而不是模糊记录 warning。

### P1-5：安装器可接受不完整 rootfs，原子替换也存在丢失旧版本窗口

证据：

- extractor 会把 symlink/hardlink 创建失败写入 `stats.problems` 后返回成功；
- `RootfsManager` 只核对总字节/entry 数、少量 ELF 和顶层链接，没有对所有 `problems` 分类并失败；
- `RootfsManager.kt:293-300` 先删除已存在 target，再移动 staging；移动失败时已知可用版本已丢失；
- `install()` 无 single-flight/Mutex，多次安装可共享 staging 和 cancel flag。

影响：链接缺失或并发安装可能产生“READY 但不完整”的 rootfs；重装失败无法可靠回滚。

建议：安装必须 single-flight；将 extractor 问题分为 fatal/warning，并让 manifest 校验能证明关键文件树完整；采用 `staging -> candidate -> target` 的可恢复交换，旧 target 在新版本 READY 标记落盘后再清理。补充并发点击、进程死亡点、磁盘不足、move 失败和问题列表非空的测试。

### P1-6：标准构建不保证 APK 包含 rootfs，native 任务可能打包旧产物

证据：

- `SpatialStudio/app/build.gradle.kts:113-114` 只在被 gitignore 的 `rootfs-asset` 目录已存在时加入 asset；普通 `scripts/build.ps1` 不拉取 rootfs，也不会对缺失 asset 失败；
- `syncNativeJni` 没有显式依赖 `cargoBuildNative`，二者都挂到 preBuild，在干净并行构建时存在先复制后产出的风险；
- guest-init/PRoot 脚本看到输出文件存在就可能跳过，不能证明当前源码、patch、commit 与产物一致；
- `scripts/build.ps1:29` 硬编码 `D:\SDK\Android\ndk\29.0.13599879\...\llvm-readelf.exe`；
- guest-init 依赖全局 cargo-zigbuild，PRoot 脚本依赖全局 uv，与“工具链落在项目目录并可复现”的约定尚有差距。

影响：同一源码可能构建出“有 rootfs”或“无 rootfs”的 APK；修改 native 源码后可能误复用旧二进制；换开发机容易失败。

建议：区分轻量 shell APK 与正式 full APK 的明确 Gradle variant/task；正式 release/Phase 2 Gate 缺 asset 时直接失败。让 copy task 明确 dependsOn producer；按输入文件、upstream commit、patch hash 和 tool version 声明 Gradle inputs/outputs，或至少写入并校验 artifact manifest。NDK 路径从 Android SDK/Gradle 配置推导。

### P1-7：日志 `durationMs` 实际写入纳秒

证据：

- `StructuredLog.kt:137-150` 将两次 `System.nanoTime()` 的差直接写进 `durationMs`；
- Phase 2 benchmark 再除以 1,000,000 才得到毫秒，证明字段和值单位不一致。

影响：后续性能面板、阈值、导出诊断和 A/B 结果会相差六个数量级。这应在形成更多数据前修正。

建议：在日志入口统一转换为毫秒，或把 schema 字段正式改名为 `durationNs`；不要由每个消费者猜单位。增加确定性时钟单测。

## 5. 可以随后优化的问题

### P2-1：普通用户 UI 不会响应 rootfs 状态变化

`AppCenter.kt:134-135` 用 `remember { mutableStateOf(rootfs.currentState()) }` 和版本快照，只读取一次。安装完成后主界面可能继续显示 ABSENT/FAILED 或旧按钮状态。现有 receiver smoke 绕过 UI，因此没有覆盖真实用户路径。

建议让 `RootfsManager` 暴露统一 `StateFlow<RootfsSnapshot>`，Compose 用 `collectAsStateWithLifecycle()`；安装状态、进度、版本和错误应来自同一个快照，避免竞态。

### P2-2：guest-init 的消息写入和子进程上报模型需要收口

子进程 fork 后和父进程可能同时写同一 Unix stream；exec 失败时子进程上报 Exit，父进程 reap 后还可能再次上报 Exit。多应用并发启动后存在消息交错或重复终态风险。

建议只有父进程拥有协议 writer；子进程通过内部 pipe 上报 exec 成功/失败，父进程序列化 Started/Exit。协议层明确同一 launch ID 的终态幂等规则。

### P2-3：日志滚动在进程重启后会低估文件大小

`diagnostics/Sinks.kt:41-52` 追加打开现有文件时把 `currentBytes` 归零，且用字符数而非 UTF-8 字节数计量。多次启动后可能超过配置容量。

建议以现有文件长度初始化，用实际编码后的 byte array 长度计数，并加入跨重启和中文字段测试。

### P2-4：自动化测试覆盖存在结构性空白

Rust workspace 虽通过，但 buffer-bridge、host-renderer、native-bridge、wayland-core、window-model 等当前均为 0 unit tests；AppCenter 仍只有模板级单测。Phase 1 的 `checkModuleBoundaries` 主要阻止模块依赖 app，并未完全验证约定中的依赖 DAG、PICO SDK 隔离和禁止方向。

建议：

- 将 IPC JSON fixture 做成 Android/Rust 双端共享 golden tests；
- 为 rootfs 增加链接逃逸、并发、恢复点和回滚测试；
- 为 AppCenter 增加状态流 UI/Presenter 测试；
- 边界检查读取 Gradle project dependency graph，并声明 allow-list；
- 将 `cargo fmt --check`、`cargo test --workspace` 和 warning policy 纳入标准校验脚本。

### P2-5：全局单例与声明架构不一致

当前 `RootfsManager.current`、`RuntimeSupervisor.current`、`SpatialWindowHost.instance` 等通过全局入口取用，而根约定禁止以全局单例代替正式模块接口。Phase 2 规模较小时尚可工作，Phase 3 引入应用中心、终端、多窗口和生命周期恢复后会增加测试和状态所有权难度。

建议在 app composition root 显式构造并注入接口；日志总线可保留进程级服务语义，但管理器、host 和 session 生命周期应有清楚 owner。

### P2-6：调试组件最好在 release manifest 中物理移除

当前 smoke/probe receiver 即使在 release 运行时有 guard，组件仍来自主 manifest。按后续安全约定，更稳妥的是移入 debug source set，让 release APK 根本不声明这些导出组件。

### P2-7：代码和文档存在漂移

发现的典型漂移包括：

- `runtime-supervisor-api/AGENTS.md` 与 `native/crates/runtime-ipc/AGENTS.md` 仍写协议 v1，源码已经是 v2；
- `runtime-supervisor/AGENTS.md` 和 `protocol/control-schema/v1.md` 仍描述 Android `LocalServerSocket` 持有控制 socket，实际是 guest-init bind 文件系统 Unix socket、Android 作为 client；
- `versions/manifest.json` 中 PRoot 仍是 `device-validation-pending`、rootfs 仍是 `staged-host`，落后于已有真机记录；
- `phase-2.md` 前部任务状态与后部执行记录不完全一致；
- `progress.md` 一方面称 Phase 2 核心链路已全通，另一方面“下一步”仍列出已经完成的打包/安装动作；
- 新增的 `native/crates/guest-init`、`rootfs-extract`、`rootfs-transcode` 缺各自 `AGENTS.md`；多个既有模块 `AGENTS.md` 超过根约定的 20 行上限；
- device validation 仍链接旧的 `docs/PRoot编译交接.md`，当前工作树显示它被移动到 `docs/handoff/PRoot编译交接.md`，但该移动尚未提交。

这些不影响已跑通的代码，却会直接误导下一轮实现者。建议稳定化改动完成后统一同步 roadmap、phase、progress、device validation、version manifest 和模块 AGENTS，而不是只改一份台账。

## 6. Phase 2 尚需明确的范围决策

以下事项不一定都要阻塞 Phase 3 开始，但必须在文档中明确“完成、延期还是改 Gate”，不能同时声称 Phase 2 已完成：

1. release APK 的官方 rootfs 安装、guest-init 握手和独立终端命令真机 Gate；
2. 中国大陆无 VPN 环境下，Arch Linux ARM 镜像可达性、数据库刷新、签名校验和最小包安装；
3. Bash、foot、libalpm 等预装内容究竟属于 Phase 2 rootfs 冻结，还是正式移入 Phase 3；
4. PRoot `-O2/-O3`、LTO 与 seccomp on/off A/B 的停止线；
5. release APK 是否必须始终携带完整 rootfs，还是允许另一个明确命名的轻量开发 variant。

推荐决策：release 完整真机 Gate、持久 HOME、IPC/安装器正确性应阻塞 Phase 2 完成；编译优化 A/B 可以在不影响协议的情况下移到后续性能 Gate；foot 和应用目录属于 Phase 3，但需在 Phase 2 提供稳定的 launcher/session API。

## 7. 推荐交接执行顺序

1. **修正文档状态**：将 Phase 2 标记为“核心 debug 路径通过，正式退出条件未完成”，清理 v1/v2、socket ownership、manifest status 等漂移。
2. **先修数据和安装边界**：持久 HOME、extractor 链接安全、fatal problem 策略、single-flight 和可回滚切换。
3. **再修会话契约**：严格 Hello/Ack、版本拒绝、actor 化状态机、断线 cleanup、命令结果语义、父进程单 writer。
4. **收紧构建质量门禁**：full APK 明确 task/variant、输入输出 hash、任务依赖、项目内工具、fmt/test/boundary checks。
5. **补 UI 最小闭环**：RootfsSnapshot StateFlow 和用户点击安装后的状态更新测试。
6. **重新跑 release 真机 Gate**：安装、重启恢复、常驻命令、失败注入、大陆无 VPN pacman；把新事实写回 device validation。
7. **按结果关闭 Phase 2**：同步 roadmap、phase、progress、versions manifest 和所有模块 AGENTS，再开始 Phase 3 的 terminal/app catalog 扩张。

建议把以上 1～5 控制为一次短稳定化迭代，不在其中提前实现 Wayland、完整应用商店或 XWayland。

## 8. 审查边界与未证明内容

- 本轮未连接设备，因此没有重新验证 PICO 生命周期、release 安装、温度或性能；真机判断完全引用现有实验记录。
- 本轮未执行 clean full APK + rootfs 下载构建，也没有修改/删除现有下载和构建缓存。
- 测试通过不能证明上述并发、安全和故障恢复问题不存在；多数关键负向路径目前没有用例。
- 工作树审查前已存在 `docs/PRoot编译交接.md` 删除、`docs/handoff/` 未跟踪的移动状态。本轮保留该状态，只新增本审查文档。

## 9. 最终判定

**技术路线继续成立，Phase 1 可视为“基本完成待质量收尾”；Phase 2 应视为“核心原型完成、正式 Gate 未关闭”。**

最值得优先投入的不是更多功能，而是让 rootfs 的持久数据/原子安装和 guest-init 的握手/生命周期真正成为稳定契约。完成这些后，Phase 3 的终端、pacman 图形前端和多空间窗口才能在可维护的基础上展开。
