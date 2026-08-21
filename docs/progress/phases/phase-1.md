# Phase 1：工程基线、架构骨架与日志先行

## 目标

把 `SwanTest/` 这个已创建但未正式验证的 Planar Window 模板整理为可持续开发的工程基线。完成模块边界、命令行构建、真机安装和统一日志最小闭环，但不开始实现 Linux 功能。

## 前置结论

- 目标设备为 Android 16/API 36、arm64-only PICO Swan。
- Planar Window 与 Shared Space 是正确产品形态。
- PICO Spatial Editor/Emulator 已安装但不是构建依赖，关键行为用真机验证。
- G1 probe 已证明 SDK 6.0.0 可创建多个独立 1920×1080 WindowContainer/Surface；本阶段只把正确配置迁入产品骨架，不重做完整 G1。

## 任务

### 1. 基线审计与版本冻结

- 读取 `SwanTest/` 的 Gradle wrapper、AGP、Kotlin、PICO BOM、compileSdk/targetSdk、JDK 选择和仓库配置。
- 用模板实际配置作为第一候选，不因历史指南机械强制 JDK 17 或 21；先运行 wrapper 的环境报告和 release assemble，再冻结兼容组合。
- 记录 Android SDK/NDK、CMake/Ninja、Rust toolchain/rustup target 和主机路径。`local.properties` 保持本机私有，不写死到共享配置。
- 确认 release manifest 为 arm64、非 debug、`extractNativeLibs` 满足后续 PRoot 要求。
- 建立版本目录/manifest，记录 PICO SDK、PRoot、Mesa、Smithay、rootfs 及第三方 hash；未使用的项先占 schema，不下载实现。

### 2. 工程布局

- 决定将 `SwanTest/` 提升为仓库根 Gradle 工程，或保留为 `android/` 子工程；迁移前确保文档和命令一致。
- 建立 Android 模块：`app-shell`、`spatial-window-host`、`runtime-supervisor-api`、`diagnostics`。早期允许为降低 Gradle 开销合并物理 module，但 package/interface 边界必须存在。
- 建立 Rust workspace 占位：`wayland-core`、`window-model`、`buffer-bridge`、`host-renderer`、`runtime-ipc`；本阶段只编译 JNI/原生 hello 与版本查询。
- 定义 Kotlin↔Rust/guest IPC 的稳定 ID 类型和错误码，禁止用日志文本解析控制流程。
- 设置代码格式、静态检查、单元测试目录和 release symbol 归档。

### 3. PICO 主窗口骨架

- 保持默认只创建主 Planar Window；使用 PICO 默认风格、毛玻璃开启。
- 主界面建立应用中心导航骨架（已安装、发现、运行中、更新与管理），只显示“终端（尚未安装/不可启动）”这一真实条目；扫描、安装、手动添加和运行管理均以明确未开放状态呈现，避免假实现。
- 把 PICO WindowContainer 规格集中到 registry：主窗口与 Linux 内容窗口分别定义材质、默认 dp 和最小/最大尺寸。
- 根据运行时 Spatial density 计算/校验 1920×1080，而非读取全局 `wm density`。真机已见 density 2.0 时 960×540dp 对应 1920×1080px。
- Linux 内容窗口只建立一个不启动 guest 的占位容器，用于验证 Surface 生命周期和关闭回调；完成后可留作测试入口但 release UI 不暴露。

### 4. 日志与诊断最小闭环

- 定义 JSON event schema：`timestampMono`、`timestampWall`、`sessionId`、`component`、`level`、`event`、`windowId`、`launchId`、`pid`、`durationMs`、`result`、`errorCode`、`fields`。
- Kotlin 与 Rust 使用同一事件名表和错误码；未知字段向前兼容。
- 实现 Logcat 人类可读摘要 + app 私有 rolling JSONL。先设保守上限，例如单文件 4 MiB、5 个文件，后续真机数据调整。
- 实现最小诊断页/导出：设备 API、PICO/SDK、应用 build ID、ABI、窗口列表和最近错误。敏感字段在写入前脱敏，不靠导出时补救。
- 为冷启动、PICO Application ready、容器 create/surface create/destroy、Activity lifecycle、native load 打 span。

### 5. 命令行开发管线

- 提供文档化命令完成 clean/release assemble、单元测试、ADB 安装、启动、过滤日志、采集 dumpsys 和卸载。
- 命令行不得依赖 Spatial Editor/Emulator 进程或 Android Studio UI；Android Studio 仅是可选 IDE/插件宿主。
- Android SDK command-line tools、Gradle wrapper/Maven、rustup/cargo 等标准渠道的
  下载全部落入项目内 `tools/` 或 `downloads/`；Android Studio 仅作可选 IDE。
- 建立真机 smoke 脚本时不硬编码 serial、密码或个人路径；脚本只保留正式可维护部分，临时 probe 依旧用完删除。

## 验证

- 新环境在不启动 Editor/Emulator 时可执行 release assemble。
- `adb install` 后主窗口真机可见，默认只有一个容器，毛玻璃开启。
- 创建/关闭一次占位 Linux 容器，确认 1920×1080、毛玻璃关闭、Surface create/destroy 日志完整。
- release `dumpsys package` 无 `DEBUGGABLE`，ABI/targetSdk 正确。
- 日志轮转、脱敏和诊断导出单元测试通过；导出包可关联一次窗口生命周期。
- 模块依赖检查无 `app-shell` 被底层 Rust/guest 模块反向依赖。

## 退出条件

- 命令行构建、安装、启动、日志采集形成可重复闭环。
- 主窗口和占位 Linux 窗口符合 Planar/材质/分辨率基线。
- 统一日志在任何 PRoot、Wayland、GPU 正式代码之前可用。
- roadmap、phase-1 和 progress 已按实际版本更新。

## 暂不做

- 不安装 rootfs、不启动 PRoot、不接 Wayland client。
- 不为了使用已下载工具而引入 Spatial Editor/Emulator 依赖。
- 不实现完整应用中心、应用扫描或包事务，只建立不会阻碍 Phase 6 的 UI/状态边界。

## 主要风险

- 模板实际版本与早期 probe 不同：以模板成功构建和 PICO 官方兼容要求为准，升级/降级都记录原因。
- 过早拆太多 Gradle module 增加构建时间：保持逻辑边界，物理拆分依据编译和团队规模调整。
- 日志字段无约束快速发散：事件表和 schema 评审作为每个模块合入条件。

## 执行记录（2026-08-14）

任务 1 基线审计与版本冻结 —— 完成。模板实际版本高于早期 probe 基线，按"模板成功构建优先"采用：Gradle 8.13 / AGP 8.13.2 / Kotlin 2.0.0 / JBR 21.0.8 / compileSdk&targetSdk 36 / minSdk 35 / NDK 29.0.13599879 / PICO BOM 6.0.0。wrapper 增加 distributionSha256Sum；`versions/manifest.json` 冻结全部版本（未使用项占 schema 不下载）。release 签名用本机 gitignored keystore（`scripts/gen-keystore.ps1`）。

任务 2 工程布局 —— 完成。`SpatialStudio/` 为唯一根 Gradle 工程；物理模块 :app(app-shell)/:spatial-window-host/:diagnostics/:runtime-supervisor-api（`:editor-asset` 模板资产已移除——planar 应用不需要 3D 预览，且消除构建对 `spatial.tools.dir` 的依赖）；根任务 `checkModuleBoundaries` 编译期禁止底层模块反向依赖 :app。Rust workspace `native/`（native-bridge/runtime-ipc 有实现，wayland-core/window-model/buffer-bridge/host-renderer 为占位空壳）。稳定 ID/错误码/IpcVersion 契约单一来源 = `protocol/control-schema/v1.md`。每个模块目录有模块级 AGENTS.md。

任务 3 PICO 主窗口骨架 —— 完成。默认容器 id 改 `launcher`（manifest），materialbackground=1 保持；`linux-window` 非默认容器 DSL 注册（Form.Planar、960×540dp、ContentMinSize、enableMaterialBackground=false、targetActivity=LinuxContainerActivity）；`validateSpecs` 用运行时 Spatial density（scope.density，真机 2.0）计算 expectedPx 并打日志，不用 `wm density`。LinuxContainerActivity = ComponentActivity + SurfaceView(1920×1080 fixed)（G1 已验证模式），占位容器不启动 guest。

任务 4 日志与诊断最小闭环 —— 完成。13 键 JSON schema（timestampMono/timestampWall/sessionId/component/level/event/windowId/launchId/pid/durationMs/result/errorCode/fields）；`Events` 事件表 + Component 枚举；Logcat 人读摘要 + JSONL 轮转 4 MiB × 5（`events-N.jsonl`）；写前脱敏（FR-064 键 + 256 截断 + filesDir→`~/`）；span begin/end 共享 spanId；`event()` 只 trySend 4096 通道、单后台协程消费、WARN/ERROR 立即 flush、500ms 定时 flush、满通道丢弃计数补发 log_overflow；minLevel 门控按构建类型（debug=DEBUG、release=INFO）。诊断导出 =「导出诊断包至下载目录」单按钮 + debug 广播，MediaStore.Downloads 直写（无选择器/无权限），zip = manifest.json（设备/版本/ABI/窗口列表）+ logs/；SAF 路径经真机实测后按简洁原则移除。

任务 5 命令行开发管线 —— 完成。2026-08-21 起主机构建由
`scripts/bootstrap-linux.sh` + `scripts/build-linux.sh` 取代早期 Windows
`build.ps1` 作为默认入口；clean/assemble/test/module/readelf/JNI/APK 资产门已在
WSL2/Linux 全绿。真机 install/smoke 暂保留 `.ps1`，但从 WSL 调用；serial 不
硬编码，不依赖 Android Studio、Spatial Editor/Emulator 进程。

真机验证与文档回填见 `docs/research/device-validation.md` 的「Phase 1 真机 smoke」小节。
