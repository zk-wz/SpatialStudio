# SpatialStudio 本机配置

本指南说明设备连接和本地显示环境的配置。所有命令从项目根目录的 WSL2/Linux Bash 执行；相对路径均以项目根目录为基准。应用中心的本机目录/HTTPS服务、签名密钥和开发证书配置及搭建步骤见 [APP-CENTER.md](APP-CENTER.md)。

## 首次配置

`spatialstudio.local.example.toml` 是随 Git 分发的参考配置；`spatialstudio.local.toml` 是脚本实际读取且不提交的本机配置。先复制，再按本机情况修改设备序列号、工具路径和连接方式：

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
```

修改后校验：

```bash
./scripts/config-linux.sh validate
```

设备访问统一使用 `scripts/adb-linux.sh`。不要为适配本机而修改公共脚本，也不要把机器信息提交到 Git。

## 配置项

| 配置项 | 用途 |
|---|---|
| `schema_version` | 配置格式版本，当前固定为 `1` |
| `device.serial` | 默认设备序列号；只有一台设备时可留空，但真机指南中的显式 `-s` 命令要求填写 |
| `adb.mode` | `windows` 使用 Windows USB ADB；`local` 使用 WSL/Linux ADB |
| `adb.linux_executable` | WSL/Linux adb 客户端路径 |
| `adb.windows_executable` | WSL 可直接执行的 Windows `adb.exe` 路径 |
| `adb.server_host` | Windows 模式填 `auto` 使用 WSL 默认网关，也可填固定地址 |
| `adb.server_port` | ADB 服务端口，通常为 `5037` |
| `windows.xserver.auto_start` | 使用 X11 且显示服务不可达时，是否启动配置的 X Server |
| `windows.xserver.executable` | WSL 可直接执行的 Windows X Server 路径 |
| `windows.xserver.arguments` | X Server 的启动参数数组 |
| `windows.xserver.display` | `inherit` 优先使用宿主 Wayland，否则继承 `DISPLAY`；`auto` 或固定地址显式选择 X11 |
| `windows.xserver.startup_wait_seconds` | 自动启动后等待 X Server 可用的时间 |
| `timeouts.device_wait_seconds` | 等待设备上线的时间 |
| `timeouts.guest_launch_seconds` | 等待 Linux 窗口创建的时间 |
| `timeouts.media_open_seconds` | 等待媒体进入播放状态的时间 |

## ADB 连接

以下是配置片段，示例路径需替换为本机工具路径。

### Windows USB ADB

**适用情况：** WSL2 使用 NAT 网络，设备 USB 由 Windows 持有。

**配置示例：**

```toml
[adb]
mode = "windows"
linux_executable = "tools/android-sdk/platform-tools/adb"
windows_executable = "/mnt/c/Tools/platform-tools/adb.exe"
server_host = "auto"
server_port = 5037
```

**验证命令：**

```bash
./scripts/config-linux.sh validate
./scripts/adb-linux.sh devices -l
```

**注意事项：** 脚本自动启动 Windows adb；已有服务只监听 Windows localhost 时，会重启为 WSL NAT 可访问的监听方式。Windows 防火墙只应放行当前 WSL 子网，配置方法见 [开发环境说明](docs/research/development-environment.md#6-ide-与真机工具)。

### WSL/Linux USB ADB

**适用情况：** 设备 USB 已附加到 WSL/Linux。

**配置示例：**

```toml
[adb]
mode = "local"
linux_executable = "tools/android-sdk/platform-tools/adb"
server_port = 5037
```

**验证命令：**

```bash
./scripts/config-linux.sh validate
./scripts/adb-linux.sh devices -l
```

**注意事项：** 使用 Linux adb 客户端连接设备。设备未出现在列表中时，先检查 USB 是否已附加到 WSL/Linux，再检查配置和设备调试授权。

## 本地显示环境

本地模拟器使用 Weston 提供 Linux 图形环境，连接宿主 Wayland 或 X Server。APK 导入和应用启动见 [本地模拟器指南](LOCAL-EMULATOR.md)。

### 继承宿主显示

**适用情况：** 使用 WSLg Wayland，或复用当前终端的显示环境。不需要独立 Windows X Server 时，可以删除整个 `[windows.xserver]` 配置表。

**配置示例：** 如需保留显示选项，可使用以下片段；这里的 X Server 路径只是占位，未开启自动启动。

```toml
[windows.xserver]
auto_start = false
executable = "/mnt/c/Program Files/VcXsrv/xlaunch.exe"
arguments = []
display = "inherit"
startup_wait_seconds = 5
```

**验证命令：** 配置校验通过后，按模拟器指南启动 GUI，确认能够看到桌面。

```bash
./scripts/config-linux.sh validate
```

**注意事项：** `display="inherit"` 优先连接当前终端的 `WAYLAND_DISPLAY` socket；相对名称从 `XDG_RUNTIME_DIR` 解析，软链接解析到实际 socket 后绑定进 Weston。没有有效 Wayland socket 时才复用 `DISPLAY`。

### 独立 Windows X Server

**适用情况：** 显式选择 X11 显示，即使宿主 Wayland 可用也使用 X Server。

**配置示例：** 在上面的配置片段中，将 `display` 改为 `"auto"`，通过 WSL 默认网关连接；也可填写固定 X11 地址。需要自动启动时，将 `auto_start` 改为 `true`，并填写可无交互执行的 `executable` 和 `arguments`。

**验证命令：** 配置校验通过后，启动 X Server，再按模拟器指南启动 GUI。

```bash
./scripts/config-linux.sh validate
```

**注意事项：** 默认 `auto_start=false`，需要手动启动 X Server。显示模式和输入验证范围见 [开发环境说明](docs/research/development-environment.md#本地-gui-输入验证)。
