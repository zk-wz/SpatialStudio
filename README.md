# SpatialStudio

SpatialStudio 是面向 PICO Swan（Android 16 / PICO OS 6）的空间 Linux 应用平台。Android/PICO 负责显示、输入和应用生命周期；Arch Linux ARM 在独立 PRoot 会话中运行，Smithay/Wayland 将 Linux 顶层窗口映射为空间中的独立平面窗口。

主窗口是 SpatialStudio 管理页，包含首页、应用中心、窗口管理、下载更新和设置。应用中心负责 Linux 应用的安装管理，下载更新目前是 OTA 占位。

## 开发前必读

1. **从项目根目录执行命令。** 使用 WSL2/Linux Bash，工具链放在项目内；Android Studio 和 PICO 编辑器都是可选工具。
2. **本机差异只写入本机配置。** 设备序列号、工具路径和连接参数放在不提交的 `spatialstudio.local.toml` 中。访问设备统一通过 `scripts/adb-linux.sh`，不要把这些信息写进源码或公共文档。
3. **下载、构建和临时文件留在项目内。** 临时文件放 `tmp/`，大文件缓存放 `downloads/`，宿主工具链放 `tools/`，平台上游源码放 `upstream/`；应用供给的构建文件放在各配方的 `workspace/` 中。
4. **先读当前任务，再修改实现。** 当前工作见 [进展](docs/progress/progress.md)，任务和验收条件见对应阶段 TODO。新模块和关键技术改动先核对官方资料及已有真机证据。
5. **区分构建成功和验证通过。** 主机测试、本地模拟器、Debug 真机、头显目视和 Release 验收各有范围，不能互相替代。GPU 是产品主路径，软件渲染只用于诊断。
6. **当前开发和所有实验统一使用Debug。** 本地应用中心、开发CA和调试入口用于Debug；只有用户当轮明确要求才安排Android Release专项，不自动换装或附Release命令。签名和数据边界见[协作约定](AGENTS.md#4-验证分工)。
7. **按模块验证，按要求整理提交。** 日常工作不自动 commit；用户明确要求整理工作时，使用[会话整理提交 skill](.agents/skills/spatial-commit-organizer/SKILL.md)，默认只纳入当前会话尚未提交的改动，同一目标通常合并为一个提交。只有明确要求整理全部修改时才纳入其他会话；没有明确要求不 push。

完整的开发、架构、安全和提交要求见 [AGENTS.md](AGENTS.md)。

## 首次配置

复制参考配置，然后按 [本机配置指南](CONFIGURATION.md) 修改设备连接和工具路径：

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
```

修改后校验：

```bash
./scripts/config-linux.sh validate
```

## 构建与验证

参考配置包含本地应用中心。首次构建前，按 [应用中心搭建指南](APP-CENTER.md)从 GitCode 下载固定合集、生成本机公开信任与证书，再启动本地目录和 HTTPS 文件服务。默认客户端选择来自下载清单；显式选择其它版本时必须匹配本地发布，未发布或不匹配的来源会被 Debug 构建拒绝。

### Ubuntu 宿主

**用途：** 准备项目内工具链，构建 Debug 并执行主机检查。

```bash
./scripts/bootstrap-ubuntu-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

**入口说明：** 无参数的 `bootstrap-linux.sh` 和 `build-linux.sh` 默认走 Ubuntu；也可直接使用 `./scripts/build-ubuntu-linux.sh`。

### Arch 宿主

**用途：** 准备项目内工具链，构建 Debug 并执行主机检查。

```bash
./scripts/bootstrap-arch-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

**入口说明：** 也可直接使用 `./scripts/build-arch-linux.sh`。

### Debug 真机

**用途：** 安装 Debug，并检查 APK、ABI 及离线 rootfs/overlay。

```bash
./scripts/install-linux.sh --configuration Debug
./scripts/smoke-device-linux.sh
```

**验证范围：** 基础 smoke 不覆盖完整窗口和 GPU 行为。修改 compositor、窗口或 GPU 路径后，按阶段文档增加 `--full --quick` 等专项检查；Release 的签名、换装和验收步骤见 [开发环境说明](docs/research/development-environment.md)。

## 操作指南

| 指南 | 用途 |
|---|---|
| [CONFIGURATION.md](CONFIGURATION.md) | 本机配置、ADB 连接和本地显示环境 |
| [APP-CENTER.md](APP-CENTER.md) | 应用中心规划与开发架构、GitCode 制品恢复和本地服务搭建 |
| [TEST-CASES.md](TEST-CASES.md) | 测试素材维护、生成和上传 |
| [DEVICE-APPS.md](DEVICE-APPS.md) | Debug 真机的主窗口、终端、播放器和 Linux 应用启动 |
| [LOCAL-EMULATOR.md](LOCAL-EMULATOR.md) | 从 Debug APK 建立本地 Linux 图形对照环境并启动应用 |

真机操作顺序：配置 → 构建并安装 Debug → 准备和上传测试集 → 安装需要的应用 → 打开应用或测试文件。本地操作顺序：配置 → 构建 Debug APK → 初始化模拟器 → 准备和上传测试集 → 安装并打开应用。

## 平台能力与边界

| 能力 | 实现与范围 |
|---|---|
| 空间多窗口 | 单 PRoot 会话和单 Smithay 合成器承载多个 Linux 应用；顶层窗口独立显示，弹出窗口和子表面在父窗口内合成 |
| 图形 | Vulkan 使用 Turnip/KGSL，OpenGL 使用 Zink→Turnip；当前真机主线为 L1 GPU copy，L2 dma-buf 导入在目标固件不可用 |
| 窗口与输入 | 提供窗口缩放、透明边框、内容圆角、键鼠输入、声明式返回和异步幂等关闭；完整验收范围见阶段记录 |
| 应用供给 | foot 随 APK 离线提供；其它应用由签名目录和独立 HTTPS 文件服务分发，版本与审核状态逐款维护 |
| 媒体 | 内置播放器的 Debug 后端为 Host libmpv；Release 暂用 MediaPlayer，不打包 libmpv。Linux mpv 独立运行 |
| 输入法、剪贴板与音频 | Android IME 通过 Wayland text-input 连接应用；文本剪贴板双向同步；Linux PulseAudio 输出到 Android AudioTrack |
| 本地对照 | 从 Debug APK 导入 Linux 资产，通过 QEMU user、PRoot 和 Weston 运行，使用宿主 Wayland 或 X Server 显示；不证明 PICO 行为或真机 GPU 性能 |

Linux 应用的返回行为由能力声明决定。声明历史返回的应用收到 Linux 返回键；没有声明时由 Android/PICO 执行窗口级返回。不能因为画面没有变化就推断应用未处理返回并关闭窗口；完整规则见 [应用返回约定](AGENTS.md#53-linux-应用返回约定)。

架构见 [路线图](docs/progress/roadmap.md)，当前工作见 [进展](docs/progress/progress.md)，应用任务见 [Phase 6.3](docs/progress/phases/phase-6.3.md)，验证范围见 [真机验证索引](docs/research/device-validation.md)。应用供给服务见 [AppCenterServer](AppCenterServer/README.md)。
