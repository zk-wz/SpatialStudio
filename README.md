# SpatialStudio

SpatialStudio 是面向 PICO Swan（Android 16 / PICO OS 6）的空间 Linux 应用平台。Android/PICO 负责最终显示、输入与生命周期；单个 Arch Linux ARM PRoot 会话运行 Smithay/Wayland，每个 Linux `xdg_toplevel` 映射为 Shared Space 中独立的 PICO Planar WindowContainer。

当前仓库以 Debug 开发和真机 Gate 为主。Release 构建必须使用正式 keystore，并由用户按文档执行最终换装和目视验收；编译成功或本地模拟器出窗不能替代 PICO 真机证据。

主窗口是SpatialStudio管理页，包含首页、应用中心、窗口管理、下载更新和设置。
应用中心客户端只是其中的应用安装管理模块；设置保留文字大小、设备文件授权和版本信息。

## 当前主要能力

| 能力 | 当前实现 |
|---|---|
| 空间 Linux 多窗口 | 单 PRoot + 单 Smithay compositor；Linux 顶层窗口映射为独立 PICO 平面窗口，popup/subsurface 与 parent/dialog 按统一窗口模型处理 |
| 图形路径 | guest Vulkan 使用 Mesa 26.2.2 Turnip/KGSL，OpenGL 使用 Zink→Turnip；当前真机主线为 L1 GPU copy，L2 dma-buf 导入在当前固件不可用 |
| 窗口与输入同步 | 支持应用自主 resize、Host resize、透明边框/内容圆角、指针/键盘/滚轮输入、声明式 guest 返回与异步幂等关闭 |
| Linux 应用 | 基础镜像离线提供 foot；签名项目目录提供 Mousepad testing 候选，其它应用逐款审核 |
| 媒体播放 | 内置媒体后端：Debug 走 Host libmpv（优先 MediaCodec，否则 FFmpeg 软解，经 Android OpenGL/TextureView 出图）；Release 暂留 framework MediaPlayer，不打包 libmpv。guest `/usr/bin/mpv` 仍是独立 Linux 应用（gpu-next + Turnip/Vulkan → L1），不会被 Host 播放器接管 |
| 输入法、剪贴板与音频 | Android IME 经 compositor text-input；文本剪贴板双向；guest PulseAudio 输出到 Android AudioTrack |
| 测试与诊断 | Bash/Python 主机构建、安装、smoke、媒体 Gate、结构化 JSONL 与 Debug 真机探针 |
| 本地 GUI 对照环境 | 从 Debug APK 导入同一 AArch64 rootfs/overlay，通过 QEMU user、PRoot、Weston 和 WSL X Server 运行；不证明 PICO/GPU 性能 |

更完整的架构、阶段状态和真机证据分别见 [roadmap](docs/progress/roadmap.md)、[progress](docs/progress/progress.md) 和 [device validation index](docs/research/device-validation.md)。

独立 [AppCenterServer](AppCenterServer/README.md) 已提供本地签名目录和 HTTPS 直链，
客户端安装、列举、离线卸载与缓存重装通过 Debug 真机验证。终端随 APK 离线提供；
Mousepad 为 testing 候选，完整功能审核、GitCode 与 stable 供给待完成。
应用逐款任务见 [Phase 6.3](docs/progress/phases/phase-6.3.md)，维护规则见
[TODO 格式](docs/progress/todo-format.md)。

## 首次配置

所有命令从项目根目录的 WSL2/Linux Bash 执行。首次使用先复制并校验参考配置：

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
./scripts/config-linux.sh validate
```

字段说明、ADB 模式、本地 GUI 模拟器和主要配置案例见 [CONFIG-NOTE.md](CONFIG-NOTE.md)。

## 构建与真机入口

准备项目内工具链并执行 Debug 总 Gate。

Ubuntu：

```bash
./scripts/bootstrap-ubuntu-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

无参数的 `bootstrap-linux.sh` / `build-linux.sh` 仍走 Ubuntu；也可直接
`./scripts/build-ubuntu-linux.sh`。

Arch：

```bash
./scripts/bootstrap-arch-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

或直接 `./scripts/build-arch-linux.sh`。

安装和基础 smoke：

```bash
./scripts/install-linux.sh --configuration Debug
./scripts/smoke-device-linux.sh
```

`smoke-device-linux.sh` 默认验证 APK、ABI 与 rootfs/overlay；只有修改 compositor、窗口或 GPU 路径时才按阶段文档增加 `--full --quick`。Debug 与正式签名 Release 互换可能需要卸载重装，这会清除 app data、rootfs 和 Linux home。Release 的签名、换装与验收边界见 [development environment](docs/research/development-environment.md)。

为 Debug 真机安装当前应用中心候选（需先配置本地服务）：

```bash
./scripts/provision-test-apps-linux.sh device
```

## NOTE 使用说明

- [NOTE.md](NOTE.md)：Debug 真机上的主窗口、终端、媒体播放器和各 Linux GUI 应用启动命令。执行前必须完成本机 config 和测试集初始化；额外应用须先有签名发布并实际安装。
- [LOCAL-EMULATOR-NOTE.md](LOCAL-EMULATOR-NOTE.md)：从当前 Debug APK 建立本地 AArch64 GUI 对照环境，并从其它 WSL 终端启动 guest 应用。它不包含 Android/PICO 主窗口，也不能替代真机 Gate。
- [TEST-CASES-NOTE.md](TEST-CASES-NOTE.md)：初始化、扩展和持久化 `test-cases/` 数据集，包括大文件 `.remote-files` 清单格式。向设备复制测试文件时会读取本机 config。

建议顺序是：复制并校验 config → 初始化测试集 → 构建/安装 Debug → 安装项目候选 → 按对应 NOTE 执行应用或数据测试。

## Linux 应用返回契约

Wayland 输入事件没有“客户端已处理/未处理”的回执，因此 Host 不根据超时、窗口标题或画面变化猜测应用是否处理了返回。共享兼容能力放在 `SpatialStudio/app-catalog/src/main/resources/input-capabilities.json`；精选 catalog 可用 `backBehavior`，用户/系统 desktop entry 可用 `X-SpatialDesktop-BackBehavior` 显式覆盖。能力注册与应用是否进入精选目录无关，desktop/用户声明优先，全部缺失才使用默认策略：

- `history-alt-left`：手柄 B/Android Back 转为一次 guest `Alt+Left`；Swan 会把同一实体输入先作为 `KEYCODE_BACK`、再作为 Android 平台 Back 投递，Host 会关联并消费后一段回调，不再关闭 PICO 窗口；
- `history-browser-back`：转为标准 Linux Browser Back 键；用于 Chromium 等明确接收该语义的客户端；
- 未声明或值无效：使用 `pico-system`，由 Android/PICO 执行窗口级返回；
- 鼠标 Back 在应用声明返回能力时作为 Linux `BTN_SIDE` 交给应用，未声明时走同一 PICO 回退；Forward 始终作为 `BTN_EXTRA` 交给应用。未知按钮不再伪装成左键。

该机制按能力值实现，Host 中没有 Thunar、Chromium 或工具包名称特判。一次 Swan 返回在整个进程范围内作为同一输入事务去重；即使默认策略关闭了当前 Activity，迟到的重复投递也不能继续穿透到后面的空间窗口。应用没有历史记录时，guest 历史策略可以无可见变化，但仍不能据此自动关闭窗口。
