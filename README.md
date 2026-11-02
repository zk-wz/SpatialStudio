# SpatialStudio

SpatialStudio 是面向 PICO Swan（Android 16 / PICO OS 6）的空间 Linux 应用平台。Arch Linux ARM 在 PRoot 中运行，Smithay/Wayland 将 Linux 应用窗口映射为空间中的独立平面窗口，Android/PICO 负责显示、输入和生命周期。

主窗口提供首页、应用中心、窗口管理、下载更新、高级和设置；下载更新目前是 OTA 占位。图形主路径为 Vulkan Turnip/KGSL 与 OpenGL Zink→Turnip，支持多窗口、键鼠、输入法、剪贴板和音频。

环境初始化为本机创建独立的加密凭据密钥环，后续会话自动解锁，无需另设Linux登录密码；已有带密码保险箱的保留与迁移见[凭据密钥环](docs/research/credential-keyring.md)。

## 开发前必读

- 从项目根目录的 WSL2/Linux Bash 执行命令，复用全局 Linux 工具链和用户缓存；项目源码、下载与产物留在项目内。
- 本机参数写入不提交的 `spatialstudio.local.toml`，设备操作统一使用 `scripts/adb-linux.sh`。
- 当前开发与实验使用 Debug。改代码前先读[当前进展](docs/progress/progress.md)和所属阶段任务；默认静态检查、构建并仅安装，测试由用户手动进行，只有当前会话明确授权才由 Agent 测试。
- Git 提交由用户明确要求整理工作时触发；完整协作要求见 [AGENTS.md](AGENTS.md)。

## 首次配置

按[本机配置指南](docs/guides/CONFIGURATION.md)创建 `spatialstudio.local.toml`，配置设备连接；PICO CLI 和 Agent 插件按[专项安装步骤](docs/guides/CONFIGURATION.md#pico-cli-与-agent-插件)单独准备。

## 构建与验证

Arch 与 Ubuntu 使用同一个初始化入口，复用全局 Android SDK/NDK、Java、Gradle/PICO 依赖缓存、Rust 与可用的宿主工具；路径选择见[本机配置](docs/guides/CONFIGURATION.md)。

```bash
./scripts/bootstrap-linux.sh
```

### 构建 Debug APK

构建从官方来源取得固定摘要的rootfs，并按[初始软件补丁配置](versions/environment-patches.json)下载GitCode固定的编译后预装软件，组装并核验a1后打包，无需本机重新从滚动包库安装预装软件或预先启动应用服务；需要从应用中心下载其它软件时，再按[应用中心搭建指南](docs/guides/APP-CENTER.md)准备服务。完成上述首次配置后，默认只编译打包并检查模块边界：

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

中文操作指南集中存放在 `docs/guides/`，根目录说明文档仅保留本文件与 [AGENTS.md](AGENTS.md)。

| 指南 | 用途 |
|---|---|
| [CONFIGURATION.md](docs/guides/CONFIGURATION.md) | 本机配置、ADB 连接和本地显示环境 |
| [APP-CENTER.md](docs/guides/APP-CENTER.md) | 恢复应用供给、搭建本地目录和 HTTPS 文件服务 |
| [GITCODE.md](docs/guides/GITCODE.md) | 两类制品的发布命名、凭据、上传、引用及过期清理 |
| [PATCH-AND-APK-BUILD.md](docs/guides/PATCH-AND-APK-BUILD.md) | APK 离线环境补丁、版本文件、构建校验与支持起点覆盖验证 |
| [TEST-CASES.md](docs/guides/TEST-CASES.md) | 测试素材维护、生成和上传 |
| [DEVICE-APPS.md](docs/guides/DEVICE-APPS.md) | 启动真机管理页、终端、播放器和 Linux 应用 |
| [LOCAL-EMULATOR.md](docs/guides/LOCAL-EMULATOR.md) | 可选的本地 Linux 图形对照环境 |

开发资料：[路线图](docs/progress/roadmap.md)、[当前进展](docs/progress/progress.md)、[应用任务](docs/progress/phases/phase-6.3.md)、[真机验证](docs/research/device-validation.md)、[应用供给服务](AppCenterServer/README.md)。
