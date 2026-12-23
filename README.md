# SpatialStudio

SpatialStudio 是面向 PICO Swan（Android 16 / PICO OS 6）的空间 Linux 应用平台。Arch Linux ARM 在 [Spatial Runtime（SRT）](docs/design/LINUX-RUNTIME.md) 中运行，Smithay/Wayland 将 Linux 应用窗口映射为空间中的独立平面窗口，Android/PICO 负责显示、输入和生命周期。

主窗口提供首页、应用中心、窗口管理和设置；小组件仅在 Full Space 导航球中提供。应用中心通过内置 HTTPS 分发地址提供「检查更新」。高级说明由「设置 → 关于 → 高级」进入。图形主路径为 Vulkan Turnip/KGSL 与 OpenGL Zink→Turnip，支持多窗口、键鼠、输入法、剪贴板和音频。

小组件和空间物体只在 Full Space 提供：从首页进入沉浸，展开导航球右侧的「空间组件」，即可摆放物品或找回已保存的便签。见[操作指南](docs/guides/SPATIAL-SHELL.md#便签本和纸窗)。

环境初始化为本机创建独立的加密凭据密钥环，后续会话自动解锁，无需另设Linux登录密码；已有带密码保险箱的保留与迁移见[凭据密钥环](docs/research/credential-keyring.md)。

## 开发前必读

- 从项目根目录的 WSL2/Linux Bash 执行命令，可选 Docker 或原生 Linux 构建。
- 本机参数写入不提交的 `spatialstudio.local.toml`，设备操作统一使用 `scripts/adb-linux.sh`。
- 开工先读[当前进展](docs/progress/progress.md)和相关任务。新能力与重构先完善[正式设计](docs/design/SPATIAL-DESKTOP.md)和实施计划。日常使用 Debug，安装、启动和测试按协作约定执行。
- Git 提交由用户明确要求整理工作时触发；完整协作要求见 [AGENTS.md](AGENTS.md)。

## 首次配置

[SpatialBuildKit（SBK）](https://github.com/zk-wz/SpatialBuildKit) 是公开的构建工具集。本仓根目录自带 [引导器](sbk)，直接运行 `./sbk`，不用全局安装或另行克隆。它优先复用相邻且提交匹配的 `SpatialBuildKit` 检出，否则从 GitHub 获取 [spatial-build.toml](spatial-build.toml) 的 `kit` 指定提交，缓存在 `tmp/sbk/kit/`。

准备 x86-64 Linux / WSL2、Git 和 Python 3.11.4+。通过 SBK 首次下载 ARM 编译输入需要 `gh` 已登录且有本项目的 Release 读取权限；能获取公开的 SBK 不代表能下载私有项目附件。在仓库根目录而非内层 `SpatialStudio/` 选择一种方式：

| 方式 | 首次准备 | 编译 Debug 并检查模块边界 |
|---|---|---|
| Docker | 启动支持 `volume-subpath` 的 Docker，运行 `./sbk init`，宿主无需 Android SDK | `./sbk debug checkModuleBoundaries` |
| 原生 Linux，不用 Docker | 按[工具链说明](docs/guides/CONFIGURATION.md#全局编译工具链)准备宿主依赖，已有完整工具链可跳过 `./sbk --local init` | `./sbk --local debug checkModuleBoundaries` |
| 原生 Linux，不用 SBK | 自行准备工具链和[锁定的编译输入](docs/guides/CONFIGURATION.md#原生脚本构建) | `scripts/spatial-build.sh debug checkModuleBoundaries` |

## 当前版本与兼容性

- **工作台 1.2.0。** [查看更新日志](docs/guides/CHANGELOG.md)。[工作台版本](versions/manifest.json)与应用中心目录版本、环境版本各自独立。当前 Spatial SDK 6.3.4，目标设备需 PICO OS 6.3+。新目录按客户端版本分流，默认及 1.0 仍需可用；见[应用中心 OTA](docs/design/APP-CENTER-OTA.md)。
- **运行环境与 APK 分离。** Arch Linux ARM 客体改由 SRT 承载，不再经 PRoot 启动。构建客体时才需要容器内的 pacman 和 fakeroot；使用锁定组件构建 APK 不会重建客体。Windows 应用仍需 QEMU 用户态翻译，不能把移除 PRoot 理解为移除 QEMU。显示链使用 Smithay `96e0fa26` 的 Android EGL 适配及 xkbcommon 1.13.3。
- **环境更新。** 当前 1.2.0 Debug 的通用环境目标为 `261222`，已安装 `261215` 的用户只需下载 20 KiB 的 sudo 授权补丁。可选 Wine 保持 `261215`。旧 APK 仍按各自内置清单更新。启动提示更新时可选「稍后」，不用退出，从「设置 → 关于 → 运行环境更新」即可继续。Wine 按应用需求单独安装，不随通用环境强制更新。1.0 仍使用原来的固定附件。详见 [GitCode 与旧版兼容规则](docs/guides/GITCODE.md)和 [Windows 运行链](docs/research/wine-windows-compatibility.md)。

## 构建与验证

按[首次配置](#首次配置)选择一条构建命令。两种 SBK 模式都导出 `tmp/sbk/app-debug.apk`；直接运行原生脚本只生成 Gradle 产物，按[原生脚本构建](docs/guides/CONFIGURATION.md#原生脚本构建)指定安装路径。头显由宿主连接，构建不需要设备。

**提交前看改动类型，推送后看 [Android 工作流](docs/guides/VIBELAB.md#github-actions)。** 普通界面改动通常复用已有组件；改原生代码、应用配方、环境清单等生产输入，Actions 找不到匹配组件时会自动重建。无需每次改锁、手动发 Release 或上传 GitCode。Debug 编译成功不等于独立 Release 已验包。

新增 Guest 头文件或链接库时检查[锁定的 ARM 编译输入](docs/guides/PATCH-AND-APK-BUILD.md#arm-编译输入)。CI 不能自动补齐 sysroot。日常构建不解包整个 rootfs；设备首次安装仍按清单下载运行环境。

只构建正式 Android 版本时，`./sbk --local release --tag <组件标签>` 不需要交叉工具链。生成独立源码、验包及手动选择 SHA 见 [VibeLab](docs/guides/VIBELAB.md)。

**按改动选择验证，不把打包当成跑过测试。** Agent 仅在当前会话明确获准测试时运行测试。

- 日常打包用上面的 `debug`，不会执行单元测试。改窗口逻辑用 `./sbk debug :spatial-window-host:testDebugUnitTest`，只看一类可追加 `--tests '*ShellDesktopControllerTest'`。纯 JVM 模块用 `:模块名:test`。
- 合成器的剪贴板、选区、关窗、停机和渲染同步策略用 `./sbk exec bash -c 'cd native && cargo test --locked -p compositor-tests'`。在已初始化并完成首次构建的环境运行，不需要头显。
- 跨模块验收用 `./sbk exec bash scripts/build-linux.sh --skip-bootstrap`（完整 Debug Gate）。Rust 排版独立运行 `./sbk exec bash -c 'cd native && cargo fmt --all --check'`，避免不相关的排版差异挡住功能测试。
- `python3 scripts/smoke_device.py --full` 只读核对设备上的 APK、环境和 GPU 供给，不开窗。`--loop-count` 不再静默忽略，会提示改用开关窗检查。
- 真机已装 Debug 并备好环境后，在 Shared 单独运行 `python3 scripts/window_lifecycle_gate.py --probe dual --cycles 3`。`shm` 测棋盘，`vk` / `egl` 测单窗，`dual` 测同一客户端的两个 Vulkan 窗口。替代 `loop100.sh` 和 `loop-gpu.sh`，要求本轮窗口首帧就绪、正常关闭且进程退出；FD 仅供比较。Full、弹窗、输入和帧耗时另测。
- 视频用 `scripts/test-media-player-linux.sh`（实际播放器）或 `scripts/test-background-video-linux.sh`（离屏解码）。默认仅用 `sbk debug` 构建并覆盖安装，签名冲突即停止。`--skip-build` 复用本地 APK，`--skip-install` 直接测已安装包，`--validate-only` 只准备和校验样本，不碰设备。

单独验证 SRT 可用 `./sbk debug :runtime-lab:assembleDebug`。实验包及包含该包的完整 Debug Gate 需要从锁定的 ARM 底包提取测试程序或发行版私有库，首次会下载并缓存该归档。日常 `./sbk debug`、组件生产和 VibeLab 构建均不走实验包路径。

### Debug 真机

日常 `Spatial Studio Debug`（`com.zkwz.spatialstudio.debug`）可与 VibeLab 正式版（`com.zkwz.spatialstudio`）并存。两边独立初始化，Linux 用户同名也不共享 HOME、软件或设置。旧 Debug 若使用正式包名，升级前先保留或导出所需数据；安装新 Debug 不会迁移或删除旧数据。

连接头显后默认仅安装 APK，启动、初始化和测试由用户手动进行：

```bash
./scripts/install-linux.sh --configuration Debug --no-launch
```

安装脚本省略 `--no-launch` 会启动应用，Agent 默认必须保留该参数。应用启动及[截图、编辑与空间贴图](docs/guides/DEVICE-APPS.md#截图编辑与空间贴图)见真机应用指南；窗口、GPU 等专项及只读 smoke 均由用户手动执行，或在当前会话明确授权 Agent 测试后执行。

## 操作指南

中文操作指南集中存放在 `docs/guides/`，设计目标规格存放在 `docs/design/`，根目录说明文档仅保留本文件与 [AGENTS.md](AGENTS.md)。

| 指南 | 用途 |
|---|---|
| [CONFIGURATION.md](docs/guides/CONFIGURATION.md) | 本机配置、构建环境和 ADB 连接 |
| [APP-CENTER.md](docs/guides/APP-CENTER.md) | 搭建应用供给、维护发布版本与配置入口 |
| [应用属性](AppCenterServer/apps/APP-ATTRIBUTES.md) | 填写各入口的名称、图标、行为与 Guest 适配 |
| [GITCODE.md](docs/guides/GITCODE.md) | 最终制品发布、分卷校验、凭据、直链与清理 |
| [SPATIAL-ENVIRONMENTS.md](docs/guides/SPATIAL-ENVIRONMENTS.md) | Full 模式场景选择、私有缓存与场景供给 |
| [SPATIAL-SHELL.md](docs/guides/SPATIAL-SHELL.md) | Full窗口边框、任务组、布局、收纳与翻译工具 |
| [PATCH-AND-APK-BUILD.md](docs/guides/PATCH-AND-APK-BUILD.md) | 固定rootfs网络安装、补丁制作发布、APK清单与顺序更新 |
| [VIBELAB.md](docs/guides/VIBELAB.md) | GitHub Actions、组件复用与重建、独立验包和手动提交 |
| [TEST-CASES.md](docs/guides/TEST-CASES.md) | 测试素材维护、生成和上传 |
| [DEVICE-APPS.md](docs/guides/DEVICE-APPS.md) | 启动真机管理页、终端、播放器和 Linux 应用 |

空间桌面设计从[产品与交互](docs/design/SPATIAL-DESKTOP.md)进入：描述最终体验、实际使用和状态转换；[Spatial Shell架构](docs/design/SPATIAL-SHELL.md)定义系统责任、运动、挂件、元数据与驻留合同；[实施映射](docs/design/SPATIAL-SHELL-IMPLEMENTATION.md)区分现有代码和目标差距。设计目标不冒充已实现功能；开发进展与事实见[路线图](docs/progress/roadmap.md)、[当前进展](docs/progress/progress.md)、[应用任务](docs/progress/phases/phase-6.3.md)、[真机验证](docs/research/device-validation.md)及[应用供给服务](AppCenterServer/README.md)。

Full Stage渲染策略后续优化见[专项TODO与分析入口](docs/progress/phases/phase-6-rendering.md)，两类Debug动画应用的操作见[渲染对照窗口](docs/guides/FULL-STAGE-RENDER-COMPARISON.md)。
