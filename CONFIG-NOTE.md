# SpatialStudio 本机配置

首次使用：

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
./scripts/config-linux.sh validate
```

`spatialstudio.local.example.toml` 是随 Git 分发的参考配置，`spatialstudio.local.toml` 是脚本实际读取且不提交的本机配置。参考文件对应当前开发机；其它机器复制后修改设备序列号和工具路径。

## 配置项

| 配置项 | 用途 |
|---|---|
| `schema_version` | 配置格式版本，当前固定为 `1` |
| `device.serial` | 默认 ADB 设备序列号；只有一台设备时可留空 |
| `adb.mode` | `windows` 使用 Windows USB ADB；`local` 使用 WSL/Linux ADB |
| `adb.linux_executable` | WSL/Linux adb client 路径 |
| `adb.windows_executable` | WSL 可直接执行的 Windows `adb.exe` 路径 |
| `adb.server_host` | Windows 模式填 `auto` 自动使用 WSL 默认网关，也可填固定地址 |
| `adb.server_port` | ADB server 端口，通常为 `5037` |
| `windows.xserver.auto_start` | `DISPLAY` 不可达时是否启动配置的 X Server |
| `windows.xserver.executable` | WSL 可直接执行的 Windows X Server 路径 |
| `windows.xserver.arguments` | 启动 X Server 时使用的参数数组 |
| `windows.xserver.display` | `inherit` 优先使用宿主 Wayland，否则继承 `DISPLAY`；`auto`/固定值显式选择 X11 |
| `windows.xserver.startup_wait_seconds` | 自动启动后等待 X Server 可用的时间 |
| `timeouts.device_wait_seconds` | 等待设备上线时间 |
| `timeouts.guest_launch_seconds` | 等待 Linux 窗口创建时间 |
| `timeouts.media_open_seconds` | 等待媒体进入播放状态的时间 |

相对路径均以项目根目录为基准。

## WSL NAT 使用 Windows ADB

设备 USB 由 Windows 持有时：

```toml
[adb]
mode = "windows"
linux_executable = "tools/android-sdk/platform-tools/adb"
windows_executable = "/mnt/c/Tools/platform-tools/adb.exe"
server_host = "auto"
server_port = 5037
```

脚本会自动启动 Windows adb；现有 server 只监听 Windows localhost 时，会自动重启为 WSL NAT 可访问的监听方式。Windows 防火墙只应放行当前 WSL 子网，命令见 [开发环境说明](docs/research/development-environment.md#6-ide-与真机工具)。验证连接：

```bash
./scripts/adb-linux.sh devices -l
```

## WSL/Linux 直接使用 ADB

设备 USB 已附加到 WSL/Linux 时：

```toml
[adb]
mode = "local"
linux_executable = "tools/android-sdk/platform-tools/adb"
server_port = 5037
```

## 本地 GUI 模拟器

不用本地 GUI 模拟器，或只使用 WSLg Wayland 时，可以删除整个 `[windows.xserver]` table。

默认 `display="inherit"` 优先连接当前 shell 的 `WAYLAND_DISPLAY` socket；相对名称从
`XDG_RUNTIME_DIR` 解析，软链接会解析到实际 socket 后绑定进 Weston。没有有效 Wayland
socket 时才复用 `DISPLAY`。以下配置允许两种路径：

```toml
[windows.xserver]
auto_start = false
executable = "/mnt/c/Program Files/VcXsrv/xlaunch.exe"
arguments = []
display = "inherit"
startup_wait_seconds = 5
```

需要显式使用独立 Windows X Server 时，将 `display` 设为 `"auto"`（WSL 默认网关）或固定 X11 地址；这会选择 X11，即使 WSLg Wayland 可用。需要项目自动启动 X Server 时，将 `auto_start` 改为 `true`，并为 `executable` 和 `arguments` 填写可无交互执行的启动方式。

本地模拟器默认从以下 Debug APK 导入 Linux rootfs、guest-base 和初始化资源：

```text
SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
```

它不会运行 Android APK。使用默认 APK 或显式指定其它 APK：

```bash
./scripts/local-emulator-linux.sh import-apk
./scripts/local-emulator-linux.sh import-apk path/to/app-debug.apk
```
