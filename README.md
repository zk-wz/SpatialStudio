# SpatialStudio

SpatialStudio 是面向 PICO Swan（Android 16 / PICO OS 6）的空间 Linux 应用平台。Arch Linux ARM 在 [Spatial Runtime（SRT）](docs/design/LINUX-RUNTIME.md) 中运行，Smithay/Wayland 将 Linux 应用窗口映射为空间中的独立平面窗口，Android/PICO 负责显示、输入和生命周期。

主窗口提供首页、应用中心、窗口管理和设置；小组件仅在 Full Space 导航球中提供。应用中心通过内置 HTTPS 分发地址提供「检查更新」。高级说明由「设置 → 关于 → 高级」进入。图形主路径为 Vulkan Turnip/KGSL 与 OpenGL Zink→Turnip，支持多窗口、键鼠、输入法、剪贴板和音频。

小组件和空间物体只在 Full Space 提供：从首页进入沉浸，展开导航球右侧的「空间组件」，即可摆放物品或找回已保存的便签。见[操作指南](docs/guides/SPATIAL-SHELL.md#便签本和纸窗)。

环境初始化为本机创建独立的加密凭据密钥环，后续会话自动解锁，无需另设Linux登录密码；已有带密码保险箱的保留与迁移见[凭据密钥环](docs/research/credential-keyring.md)。

## 开发前必读

- 从项目根目录的 WSL2/Linux Bash 执行命令，复用全局 Linux 工具链和用户缓存；项目源码、下载与产物留在项目内。
- 本机参数写入不提交的 `spatialstudio.local.toml`，设备操作统一使用 `scripts/adb-linux.sh`。
- 当前开发与实验使用Debug。新能力与重构先完善[正式设计](docs/design/SPATIAL-DESKTOP.md)，再制定引用设计的Plan并由新会话实施；开工先读[当前进展](docs/progress/progress.md)及相关已有任务，不默认继续追加Phase。构建/仅安装及测试授权按协作约定执行。
- Git 提交由用户明确要求整理工作时触发；完整协作要求见 [AGENTS.md](AGENTS.md)。

## 首次配置

按[本机配置指南](docs/guides/CONFIGURATION.md)创建 `spatialstudio.local.toml`，配置设备连接；PICO CLI 和 Agent 插件按[专项安装步骤](docs/guides/CONFIGURATION.md#pico-cli-与-agent-插件)单独准备。

## 构建与验证

Arch 与 Ubuntu 使用同一个初始化入口，复用全局 Android SDK/NDK、Java、Gradle/PICO 依赖缓存、Rust 与可用的宿主工具；路径选择见[本机配置](docs/guides/CONFIGURATION.md)。

```bash
./scripts/bootstrap-linux.sh
```

### 构建 Debug APK

APK仅编入固定rootfs的国内镜像及所选最终环境补丁清单。rootfs依次尝试南大、北外、哈工大及GitCode保底，使用固定来源记录；只有补丁下载后比较APK固定摘要，其他资源不验签或比较哈希；补丁直接下载已发布成品。制作与发布见[补丁指南](docs/guides/PATCH-AND-APK-BUILD.md)，分卷见[GitCode规范](docs/guides/GITCODE.md)，运行验收见[Phase 8](docs/progress/phases/phase-8.md)。首次缺少ARM编译依赖时显式执行`bash scripts/prepare-arm-sysroot-linux.sh`；已有成品清单及工具链直接复用，不制作补丁。Debug编译打包与模块边界检查使用：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain
```

`./scripts/build-linux.sh --skip-bootstrap` 包含主机测试，是完整 Debug Gate；Agent 仅在当前会话明确获准测试时运行。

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
| [CONFIGURATION.md](docs/guides/CONFIGURATION.md) | 本机配置、ADB 连接和本地显示环境 |
| [APP-CENTER.md](docs/guides/APP-CENTER.md) | 搭建应用供给、维护发布版本与配置入口 |
| [应用属性](AppCenterServer/apps/APP-ATTRIBUTES.md) | 填写各入口的名称、图标、行为与 Guest 适配 |
| [GITCODE.md](docs/guides/GITCODE.md) | 最终制品发布、分卷校验、凭据、直链与清理 |
| [SPATIAL-ENVIRONMENTS.md](docs/guides/SPATIAL-ENVIRONMENTS.md) | Full模式场景选择、共享缓存与场景供给 |
| [SPATIAL-SHELL.md](docs/guides/SPATIAL-SHELL.md) | Full窗口边框、任务组、布局、收纳与翻译工具 |
| [PATCH-AND-APK-BUILD.md](docs/guides/PATCH-AND-APK-BUILD.md) | 固定rootfs网络安装、补丁制作发布、APK清单与顺序更新 |
| [VIBELAB.md](docs/guides/VIBELAB.md) | 导出中国区云构建源码、独立验包与手动提交 |
| [TEST-CASES.md](docs/guides/TEST-CASES.md) | 测试素材维护、生成和上传 |
| [DEVICE-APPS.md](docs/guides/DEVICE-APPS.md) | 启动真机管理页、终端、播放器和 Linux 应用 |
| [LOCAL-EMULATOR.md](docs/guides/LOCAL-EMULATOR.md) | 可选的本地 Linux 图形对照环境 |

空间桌面设计从[产品与交互](docs/design/SPATIAL-DESKTOP.md)进入：描述最终体验、实际使用和状态转换；[Spatial Shell架构](docs/design/SPATIAL-SHELL.md)定义系统责任、运动、挂件、元数据与驻留合同；[实施映射](docs/design/SPATIAL-SHELL-IMPLEMENTATION.md)区分现有代码和目标差距。设计目标不冒充已实现功能；开发进展与事实见[路线图](docs/progress/roadmap.md)、[当前进展](docs/progress/progress.md)、[应用任务](docs/progress/phases/phase-6.3.md)、[真机验证](docs/research/device-validation.md)及[应用供给服务](AppCenterServer/README.md)。

Full Stage渲染策略后续优化见[专项TODO与分析入口](docs/progress/phases/phase-6-rendering.md)，两类Debug动画应用的操作见[渲染对照窗口](docs/guides/FULL-STAGE-RENDER-COMPARISON.md)。
