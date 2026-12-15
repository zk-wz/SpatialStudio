# SpatialStudio

SpatialStudio 是面向 PICO Swan（Android 16 / PICO OS 6）的空间 Linux 应用平台。Arch Linux ARM 在 [Spatial Runtime（SRT）](docs/design/LINUX-RUNTIME.md) 中运行，Smithay/Wayland 将 Linux 应用窗口映射为空间中的独立平面窗口，Android/PICO 负责显示、输入和生命周期。

主窗口提供首页、应用中心、窗口管理和设置；小组件仅在 Full Space 导航球中提供。应用中心通过内置 HTTPS 分发地址提供「检查更新」。高级说明由「设置 → 关于 → 高级」进入。图形主路径为 Vulkan Turnip/KGSL 与 OpenGL Zink→Turnip，支持多窗口、键鼠、输入法、剪贴板和音频。

小组件和空间物体只在 Full Space 提供：从首页进入沉浸，展开导航球右侧的「空间组件」，即可摆放物品或找回已保存的便签。见[操作指南](docs/guides/SPATIAL-SHELL.md#便签本和纸窗)。

环境初始化为本机创建独立的加密凭据密钥环，后续会话自动解锁，无需另设Linux登录密码；已有带密码保险箱的保留与迁移见[凭据密钥环](docs/research/credential-keyring.md)。

## 开发前必读

- 从项目根目录的 WSL2/Linux Bash 执行命令，默认由 SpatialBuildKit 提供 Docker 工具链和缓存。
- 本机参数写入不提交的 `spatialstudio.local.toml`，设备操作统一使用 `scripts/adb-linux.sh`。
- 当前开发与实验使用Debug。新能力与重构先完善[正式设计](docs/design/SPATIAL-DESKTOP.md)，再制定引用设计的Plan并由新会话实施；开工先读[当前进展](docs/progress/progress.md)及相关已有任务，不默认继续追加Phase。构建/仅安装及测试授权按协作约定执行。
- Git 提交由用户明确要求整理工作时触发；完整协作要求见 [AGENTS.md](AGENTS.md)。

## 首次配置

默认使用 [SpatialBuildKit](https://github.com/zk-wz/SpatialBuildKit)：宿主只需 x86-64 Linux、Git、Python 3.11+、Docker 与可读取本仓 Release 的 `gh`。无需宿主 SDK、IDE 或 `spatialstudio.local.toml`。设备需要 PICO OS 6.3+。非默认配置见[本机配置指南](docs/guides/CONFIGURATION.md)。

## 2026-12-15 迁移记录

- **构建与设备分离。** Spatial SDK 升至 6.3.4，目标设备需 PICO OS 6.3+。在 x86-64 Docker 环境使用 `./sbk init`、`./sbk debug`，产物为 `tmp/sbk/app-debug.apk`。`./sbk pico device list` 使用宿主机的 PICO CLI 和 ADB，不要求构建容器直连 USB。
- **运行环境与 APK 分离。** Arch Linux ARM 客体改由 SRT 承载，不再经 PRoot 启动。构建客体时才需要容器内的 pacman 和 fakeroot；使用锁定组件构建 APK 不会重建客体。Windows 应用仍需 QEMU 用户态翻译，不能把移除 PRoot 理解为移除 QEMU。显示链使用 Smithay `96e0fa26` 的 Android EGL 适配及 xkbcommon 1.13.3。
- **发布边界。** [独立快照构建](https://github.com/zk-wz/SpatialStudio/actions/runs/49571080996)与运行环境发布是两件事。`261215` 环境及 Wine 候选仅在隔离包验证；默认仍为环境 `261214`、Wine `261214-1`。更新前先看 [GitCode 与旧版兼容规则](docs/guides/GITCODE.md)和 [Windows 运行链](docs/research/wine-windows-compatibility.md)。

在 B3110 上覆盖安装 Debug 包后，验证了 12 次页面切换和 4 个终端。隔离包另测了新旧 Wine 前缀的 64 位 D3D11 和 32 位 D3D9；不代表线上包已切换，也没有可报告的应用帧率样本。

## 构建与验证

```bash
./sbk init                        # 首次：共享 SDK/NDK，设备工具走宿主 PATH
./sbk debug                       # tmp/sbk/app-debug.apk
./sbk pico device list
```

默认从本仓 Release 获取按 SHA-256 锁定的 ARM 头文件和链接库，不在日常构建或 Actions 里解包整个 rootfs。设备首次安装仍按清单下载运行环境。需重制编译输入时，在生产机依次执行 `scripts/prepare-arm-sysroot-linux.sh` 和 `scripts/package-arm-sysroot.py tmp/arm-sysroot.tar.zst`，更新锁及私有 Release；见[补丁指南](docs/guides/PATCH-AND-APK-BUILD.md)。

已部署交叉工具链的 Linux 主机用 `./sbk --local debug`。只构建正式 Android 版本时，`./sbk --local release --tag <组件标签>` 不需要交叉工具链。生成独立源码、验包及手动选择 SHA 见 [VibeLab](docs/guides/VIBELAB.md)。

`./sbk exec bash scripts/build-linux.sh --skip-bootstrap` 包含主机测试，是完整 Debug Gate；Agent 仅在当前会话明确获准测试时运行。

单独验证 SRT 可用 `./sbk debug :runtime-lab:assembleDebug`。实验包及包含该包的完整 Debug Gate 需要从锁定的 ARM 底包提取测试程序或发行版私有库，首次会下载并缓存该归档。日常 `./sbk debug`、组件生产和 VibeLab 构建均不走实验包路径。

### Debug 真机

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
| [SPATIAL-ENVIRONMENTS.md](docs/guides/SPATIAL-ENVIRONMENTS.md) | Full模式场景选择、共享缓存与场景供给 |
| [SPATIAL-SHELL.md](docs/guides/SPATIAL-SHELL.md) | Full窗口边框、任务组、布局、收纳与翻译工具 |
| [PATCH-AND-APK-BUILD.md](docs/guides/PATCH-AND-APK-BUILD.md) | 固定rootfs网络安装、补丁制作发布、APK清单与顺序更新 |
| [VIBELAB.md](docs/guides/VIBELAB.md) | 导出中国区云构建源码、独立验包与手动提交 |
| [TEST-CASES.md](docs/guides/TEST-CASES.md) | 测试素材维护、生成和上传 |
| [DEVICE-APPS.md](docs/guides/DEVICE-APPS.md) | 启动真机管理页、终端、播放器和 Linux 应用 |

空间桌面设计从[产品与交互](docs/design/SPATIAL-DESKTOP.md)进入：描述最终体验、实际使用和状态转换；[Spatial Shell架构](docs/design/SPATIAL-SHELL.md)定义系统责任、运动、挂件、元数据与驻留合同；[实施映射](docs/design/SPATIAL-SHELL-IMPLEMENTATION.md)区分现有代码和目标差距。设计目标不冒充已实现功能；开发进展与事实见[路线图](docs/progress/roadmap.md)、[当前进展](docs/progress/progress.md)、[应用任务](docs/progress/phases/phase-6.3.md)、[真机验证](docs/research/device-validation.md)及[应用供给服务](AppCenterServer/README.md)。

Full Stage渲染策略后续优化见[专项TODO与分析入口](docs/progress/phases/phase-6-rendering.md)，两类Debug动画应用的操作见[渲染对照窗口](docs/guides/FULL-STAGE-RENDER-COMPARISON.md)。
