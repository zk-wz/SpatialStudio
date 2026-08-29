# SpatialStudio

SpatialStudio 是面向 PICO Swan（Android 16 / PICO OS 6）的空间 Linux 应用平台。
Android/PICO 负责最终显示、输入与生命周期；单个 Arch Linux ARM PRoot 会话运行
Smithay/Wayland，每个 Linux `xdg_toplevel` 映射为 Shared Space 中独立的 PICO Planar
WindowContainer。

当前仓库以 Debug 开发和真机 Gate 为主。Release 构建必须使用正式 keystore，并由用户按
文档执行最终换装和目视验收；编译成功或本地模拟器出窗不能替代 PICO 真机证据。

## 当前主要能力

| 能力 | 当前实现 |
|---|---|
| 空间 Linux 多窗口 | 单 PRoot + 单 Smithay compositor；Linux 顶层窗口映射为独立 PICO 平面窗口，popup/subsurface 与 parent/dialog 按统一窗口模型处理 |
| 图形路径 | guest Vulkan 使用 Turnip/KGSL，OpenGL 使用 Zink→Turnip；当前真机主线为 L1 GPU copy，L2 dma-buf 在当前固件不可用 |
| 窗口与输入同步 | 支持应用自主 resize、Host resize、透明边框/内容圆角、指针/键盘/滚轮输入和异步幂等关闭 |
| Linux 应用 | 基础镜像提供 foot；显式测试软件部署可安装 Thunar、Mousepad、GIMP 3、mpv、imv、LibreOffice 和 Chromium |
| 媒体播放 | SpatialStudio 原生媒体窗口走 Android MediaCodec/MediaPlayer 与 Android 音频；guest mpv 是 Linux 兼容/诊断路径 |
| 测试与诊断 | Bash/Python 主机构建、安装、smoke、媒体 Gate、结构化 JSONL 与 Debug 真机探针 |
| 本地 GUI 对照环境 | 从 Debug APK 导入同一 AArch64 rootfs/overlay，通过 QEMU user、PRoot、Weston 和 WSL X Server 运行；不证明 PICO/GPU 性能 |

更完整的架构、阶段状态和真机证据分别见
[roadmap](docs/progress/roadmap.md)、[progress](docs/progress/progress.md) 和
[device validation index](docs/research/device-validation.md)。

## 首次配置

所有命令从项目根目录的 WSL2/Linux Bash 执行。首次使用先复制参考配置：

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
${EDITOR:-nano} spatialstudio.local.toml
./scripts/config-linux.sh validate
```

`spatialstudio.local.toml` 是当前机器的唯一运行配置，已被 `.gitignore` 精确排除；不要用
`git add -f` 上传它。Git 只提交
[spatialstudio.local.example.toml](spatialstudio.local.example.toml)。新增机器应重新复制并编辑，
不要依赖另一台机器的路径、序列号或网络地址。

配置是 TOML，不是 Shell：字符串需要双引号，布尔值写 `true`/`false`，参数数组写成
`["参数一", "参数二"]`。脚本会校验字段类型和范围，不会执行配置中的 Shell 代码。

### 关键配置项

| 字段 | 说明 |
|---|---|
| `device.serial` | 默认 ADB 序列号；只有一台设备时脚本可留空自动选择，`NOTE.md` 中的直接 adb 命令建议填写 |
| `adb.mode` | `local` 表示 USB/ADB server 由 WSL/Linux 持有；`windows` 表示 USB 由 Windows adb 持有 |
| `adb.linux_executable` | Linux adb client；相对路径以仓库根目录解析 |
| `adb.server_host` / `server_port` | ADB server 地址与端口；Windows NAT 通常使用 `auto` 和 `5037` |
| `adb.windows_executable` | Windows adb 在 WSL 中可执行的路径，例如 `/mnt/c/.../adb.exe` |
| `adb.windows_auto_start` | server 不可达时是否允许直接启动配置的 Windows adb |
| `adb.windows_restart_if_unreachable` | 普通启动仍不可达时，是否允许重启为 NAT 可达的 `adb -a` server |
| `windows.xserver.*` | 本地 GUI 模拟器的 X Server 路径、参数、DISPLAY 与自动启动策略 |
| `local_emulator.apk` | 本地模拟器默认导入的 Debug APK |
| `timeouts.*` | 设备发现、Linux 应用出窗和媒体进入 PLAYING 的等待时间 |

读取配置时可使用只读命令：

```bash
./scripts/config-linux.sh show
./scripts/config-linux.sh get device.serial
./scripts/config-linux.sh path local_emulator.apk
```

### ADB 模式

USB 已附加到 WSL 时使用：

```toml
[adb]
mode = "local"
linux_executable = "tools/android-sdk/platform-tools/adb"
server_port = 5037
```

USB 仍由 Windows 持有时使用 `mode = "windows"`，填写 WSL 能执行的
`windows_executable`。`server_host = "auto"` 会从 WSL 默认路由解析 Windows host；项目
不会调用 PowerShell、`cmd.exe` 或路径转换工具。Windows 防火墙仍应仅允许当前 WSL NAT
子网访问配置的 adb 程序与端口。

两种模式都通过同一个入口验证：

```bash
./scripts/adb-linux.sh devices -l
```

### Windows X Server

本地模拟器的 GUI 入口会先调用 `scripts/xserver-linux.sh ensure`。默认
`auto_start = false`，只复用已经可达的 `DISPLAY`；项目不会擅自启动桌面程序。若希望自动
启动，应给 X Server 准备无交互配置，并显式填写，例如：

```toml
[windows.xserver]
auto_start = true
executable = "/mnt/c/Program Files/VcXsrv/xlaunch.exe"
arguments = ["-run", "/mnt/c/Users/<user>/SpatialStudio.xlaunch"]
display = "inherit"
startup_wait_seconds = 5
```

目前正式入口借用的 Windows 可执行工具仅限配置中的 adb daemon 和可选 X Server。以后若
增加其它 Windows 工具，必须先加入配置 schema、校验、参考配置和本文档，不能在脚本中
硬编码路径。

## 构建与真机入口

准备项目内工具链并执行 Debug 总 Gate：

```bash
./scripts/bootstrap-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

安装和基础 smoke：

```bash
./scripts/install-linux.sh --configuration Debug
./scripts/smoke-device-linux.sh
```

`smoke-device-linux.sh` 默认验证 APK、ABI 与 rootfs/overlay；只有修改 compositor、窗口或
GPU 路径时才按阶段文档增加 `--full`。Debug 与正式签名 Release 互换可能需要卸载重装，
这会清除 app data、rootfs 和 Linux home。Release 的签名、换装与验收边界见
[development environment](docs/research/development-environment.md)。

首次为 Debug 真机安装可选测试软件：

```bash
./scripts/provision-test-apps-linux.sh device
```

## NOTE 使用说明

- [NOTE.md](NOTE.md)：Debug 真机上的主窗口、终端、媒体播放器和各 Linux GUI 应用启动
  命令。执行前必须完成本机 config 和测试集初始化；真机 data/rootfs 被重置后要重新部署
  测试软件。
- [LOCAL-EMULATOR-NOTE.md](LOCAL-EMULATOR-NOTE.md)：从当前 Debug APK 建立本地 AArch64
  GUI 对照环境，并从其它 WSL 终端启动 guest 应用。它不包含 Android/PICO 主窗口，也不
  能替代真机 Gate。
- [TEST-CASES-NOTE.md](TEST-CASES-NOTE.md)：初始化、扩展和持久化 `test-cases/` 数据集，
  包括大文件 `.remote-files` 清单格式。向设备复制测试文件时会读取本机 config。

建议顺序是：复制并校验 config → 初始化测试集 → 构建/安装 Debug → 部署可选测试软件 →
按对应 NOTE 执行应用或数据测试。
