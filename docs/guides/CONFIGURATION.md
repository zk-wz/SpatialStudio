# SpatialStudio 本机配置

所有命令从项目根目录的 WSL2/Linux Bash 执行，相对路径以项目根目录为基准。应用中心的地址、端口和证书配置见 [APP-CENTER.md](APP-CENTER.md)。

## 首次配置

Docker 的 `./sbk init device`、`./sbk debug` 和 `./sbk pico device list` 不需要手工配置。仅在自部署、指定特殊设备连接或使用本地应用中心等功能时复制参考配置；已有 `spatialstudio.local.toml` 时直接编辑，避免覆盖本机设置。

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
```

按下方场景修改后校验：

```bash
./scripts/config-linux.sh validate
```

脚本读取不提交的 `spatialstudio.local.toml`。设备操作统一通过 `scripts/adb-linux.sh`，本机差异不要写进公共脚本。

## 配置项

完整字段与默认值见[参考配置](../../spatialstudio.local.example.toml)，常用选项如下。

| 配置项 | 如何选择 |
|---|---|
| `device.serial` | 默认设备序列号；使用真机指南中的显式 `-s` 命令时必须填写 |
| `adb.mode` | USB 由 Windows 持有时用 `windows`，已附加到 WSL/Linux 时用 `local` |
| `adb.linux_executable` / `adb.windows_executable` | 对应平台的 adb 路径，示例路径按本机修改 |
| `adb.server_host` / `adb.server_port` | Windows 模式通常用 `auto` 取得 WSL 默认网关，端口通常为 `5037` |
| `windows.xserver.display` | `inherit` 优先用宿主 Wayland，否则复用 `DISPLAY`；`auto` 或固定地址选择 X11 |
| `windows.xserver.auto_start` | 是否自动启动配置的 X Server；默认 `false` |
| `timeouts.*` | 设备连接、应用开窗和媒体播放的等待时间，通常保留默认值 |
| `gitcode.owner` / `gitcode.repo` / `gitcode.token_file` | GitCode 目标仓库与项目内令牌文件路径；凭据、发布及清理统一见[GitCode 制品管理](GITCODE.md) |

## 全局编译工具链

以下仅用于非容器自部署。`./sbk --local debug` 需要 JDK 17、SDK 36、Build Tools 36.1.0、NDK 30.0.16248370、Rust 1.100.1 和 `versions/manifest.json` 中的工具；安装 GNU AArch64 交叉编译器、wayland-scanner 和 wayland-protocols 后不需要 pacman。Android SDK 按可选 `toolchain.android_sdk`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`android info sdk` 的顺序解析；没有 Android CLI 时尝试 `~/Android/Sdk`。NDK 优先使用可选 `toolchain.android_ndk` 或标准 NDK 环境变量，否则优先定位锁定版本。JDK 使用可选 `toolchain.java_home`、`JAVA_HOME` 或 PATH 中 `javac` 所属安装。

默认复用 `~/.gradle` 中的 Wrapper、Android/PICO Maven 制品，以及全局 Rust/Cargo、Meson/Ninja 和 Zig；已有 `GRADLE_USER_HOME`、`CARGO_HOME`、`RUSTUP_HOME` 保持有效。项目 bootstrap 不安装 Android/PICO CLI 或局部 skill，不改全局 skill 配置；PICO CLI 及插件按下节单独准备。缺失 Zig 时将锁定版本安装到用户数据目录，并通过 `~/.local/bin/zig` 共享。Arch 复用全局交叉编译器和 pacman；Ubuntu 使用项目内固定 Arch 构建域。Linux 宿主工具 host-proot、签名目标包的独立 keyring/sysroot 与构建产物仍留在项目内。

需要覆盖自动发现时，在不提交的 `spatialstudio.local.toml` 添加所需字段；未覆盖的字段保持自动发现：

```toml
[toolchain]
android_sdk = "~/Android/Sdk"
gradle_user_home = "~/.gradle"
```

SDK 必须已安装 Platform 36、可用 Build Tools 和 NDK；缺包提示使用全局 `android sdk install` 补齐，不创建项目 SDK。初始化生成被忽略的 `SpatialStudio/local.properties`，记录所选 SDK/NDK。单独运行 Gradle 前，先加载环境：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio assembleDebug
```

## PICO CLI 与 Agent 插件

`./sbk init device` 单独配置设备工具卷，凭据不挂进构建容器。`./sbk pico` 后直接跟官方 CLI 参数。仅使用 omp 的现有插件；无需为绕过 CLI 的 Host 检测而初始化其他 Agent。Linux 的 Primer 不支持完整环境探测，使用实际入口核验：

```bash
./sbk pico --version
./sbk pico knowledge pull 6.3
./sbk pico knowledge use 6.3 --user
./sbk pico project detect --project ./SpatialStudio --workspace-root . --format json
./sbk pico device list --format json
```

## ADB 连接

容器调试使用 `./sbk pico device connect IP:端口`，或通过 `SBK_USB` 指向 Linux 中已附加的 USB 设备节点。`./sbk adb` 共享同一个隔离的设备服务。以下为原生自部署时的可选配置。

按 USB 所在环境选择一份配置片段，路径替换为本机工具路径。

### Windows USB ADB

适用于 WSL2 NAT 网络、设备 USB 由 Windows 持有的环境。

```toml
[adb]
mode = "windows"
linux_executable = "~/Android/Sdk/platform-tools/adb"
windows_executable = "/mnt/c/Tools/platform-tools/adb.exe"
server_host = "auto"
server_port = 5037
```

脚本自动启动 Windows adb，必要时重启服务以允许 WSL 连接。Windows 防火墙只放行当前 WSL NAT 子网，配置方法见[开发环境说明](../research/development-environment.md#6-ide-与真机工具)。

### WSL/Linux USB ADB

适用于设备 USB 已附加到 WSL/Linux 的环境。

```toml
[adb]
mode = "local"
linux_executable = "~/Android/Sdk/platform-tools/adb"
server_port = 5037
```

### 检查连接

配置完成后检查设备：

```bash
./scripts/adb-linux.sh devices -l
```

列表为空时检查 USB 归属和连接配置；显示 `unauthorized` 时在设备上允许调试。

## 本地显示环境

仅使用[本地模拟器](LOCAL-EMULATOR.md)时需要。模拟器通过宿主 Wayland 或 X Server 显示桌面。

### 继承宿主显示

默认 `display="inherit"` 优先使用 WSLg Wayland，没有有效 Wayland 时复用 `DISPLAY`。不需要独立 Windows X Server 时，可删除整个 `[windows.xserver]` 配置表。

### 独立 Windows X Server

需要 X11 时可安装 [VcXsrv](https://sourceforge.net/projects/vcxsrv/)，并配置：

```toml
[windows.xserver]
auto_start = false
executable = "/mnt/c/Program Files/VcXsrv/xlaunch.exe"
arguments = []
display = "auto"
startup_wait_seconds = 5
```

`auto` 通过 WSL 默认网关连接，也可改为固定 X11 地址。默认需要手动启动 X Server；自动启动时将 `auto_start` 改为 `true`，并填写可无交互执行的 `executable` 和 `arguments`。配置完成后按模拟器指南启动桌面。
