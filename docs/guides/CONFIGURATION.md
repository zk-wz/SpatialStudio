# SpatialStudio 本机配置

从仓库根目录运行，路径以仓库根为基准。Windows 用 PowerShell 调用 `python sbk`，Linux 用 Bash 调用 `./sbk`。下文 `./sbk` 示例在 Windows 替换前缀即可，单独的 `.sh` 脚本是 Linux 入口。应用中心的地址、端口和证书配置见 [APP-CENTER.md](APP-CENTER.md)。

## 首次配置

按[构建与验证](../../README.zh-CN.md#构建与验证)选择一条命令。普通 Docker 构建不需要 `spatialstudio.local.toml`。仅在 Linux 自部署、非标准服务端口或本地应用中心等场景复制参考配置；已有文件时直接编辑，避免覆盖本机设置。

```bash
cp spatialstudio.local.example.toml spatialstudio.local.toml
```

按下方场景修改后校验：

```bash
./scripts/config-linux.sh validate
```

Linux 脚本读取不提交的 `spatialstudio.local.toml`。本机差异不要写进公共脚本。

## Docker 构建

Windows 和 Linux 都使用 Docker 的 Linux 容器。确认当前 Docker 引擎可用，首次按提示只共享构建所需目录，不必共享仓库的父目录。SBK 临时挂载源码进行增量同步，编译使用 Volume 中的工作区，宿主只接收导出产物。

| 情况 | 操作 |
| --- | --- |
| 已有同版 Builder，运行中或已停止 | 直接执行日常构建，SBK 会复用或启动它。切换项目不需要 `init`。 |
| 从未初始化 | 确认 Docker context 正确，再按首页运行一次 `init`。宿主不另装 SDK。 |
| 版本冲突 | 用 `./sbk status` 对照 [kit](../../spatial-build.toml)。先确认其它项目使用的版本，不自行改锁或删除容器。 |
| 需要确认空间占用 | 用 `./sbk usage` 看大小，`./sbk workspaces` 对应检出，`./sbk volumes` 看本项目路径。 |
| 清理本次检出的编译缓存 | 先备份只存在于容器工作副本中的自制包和其他材料，确认没有构建在运行，再执行 `./sbk clean`。它删除本检出的容器工作副本和编译产物，保留项目状态、锁定输入、共享卷和宿主文件。 |

同一引擎的可信项目共享 SDK、NDK、Gradle、Cargo 和 Debug 密钥；工作区和编译产物按检出隔离。`./sbk stop` 会移除共享容器，不是暂停。只有明确要切换版本时才按 [SBK 容器管理](https://github.com/zk-wz/SpatialBuildKit#容器与缓存)操作。不要清空共享卷或重新生成签名。

## 配置项

完整字段与默认值见[参考配置](../../spatialstudio.local.example.toml)，常用选项如下。

| 配置项 | 如何选择 |
|---|---|
| `device.serial` | 默认设备序列号；使用真机指南中的显式 `-s` 命令时必须填写 |
| `adb.server_port` | `scripts/adb-linux.sh` 使用的宿主 ADB 端口，默认 `5037`；旧配置 `[adb]` 下仅保留此项 |
| `timeouts.*` | 设备连接、应用开窗和媒体播放的等待时间，通常保留默认值 |
| `gitcode.owner` / `gitcode.repo` / `gitcode.token_file` | GitCode 目标仓库与项目内令牌文件路径；凭据、发布及清理统一见[GitCode 制品管理](GITCODE.md) |

## 全局编译工具链

原生 Linux 可按 [SBK 的 Linux 宿主依赖清单](https://github.com/zk-wz/SpatialBuildKit#linux-原生工具链)准备系统工具和 JDK 17，再用 `./sbk --local init` 安装用户级工具链。已有匹配工具链时可直接配置下列路径。`--local` 放在子命令前，不启动 Docker。

以下仅用于非容器自部署。`./sbk --local debug checkModuleBoundaries` 需要 JDK 17、SDK 36、Build Tools 36.1.0、NDK 30.0.16248370、Rust 1.100.1 和 `versions/manifest.json` 中的工具；安装 GNU AArch64 交叉编译器、wayland-scanner 和 wayland-protocols 后不需要 pacman。SBK 使用 `SBK_LOCAL_HOME`（默认 `~/.local/share/spatialbuildkit`），优先使用已配置的 `ANDROID_HOME`、`ANDROID_NDK_HOME`、`CARGO_HOME` 和 `RUSTUP_HOME`。

不经 SBK 直接使用 Linux 脚本时，Android SDK 按可选 `toolchain.android_sdk`、`ANDROID_HOME`、`ANDROID_SDK_ROOT`、`android info sdk` 的顺序解析；没有 Android CLI 时尝试 `~/Android/Sdk`。NDK 优先使用可选 `toolchain.android_ndk` 或标准 NDK 环境变量，否则优先定位锁定版本。JDK 使用可选 `toolchain.java_home`、`JAVA_HOME` 或 PATH 中 `javac` 所属安装。复用 `GRADLE_USER_HOME`（默认 `~/.gradle`）中的 Wrapper 和 Android/PICO Maven 制品。

`./sbk exec bash scripts/test-package-pages-linux.sh` 使用非 root 构建容器与锁定的 Rust 工作区，在隔离目录离线验证 libalpm。`./scripts/fetch-guest-base-linux.sh` 仅供[初始补丁维护](PATCH-AND-APK-BUILD.md#固定基础rootfs)，不属于日常构建。已有本机配置请移除旧的 `[windows.xserver]` 表，保留独立的 `[windows.network]`。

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

## 原生脚本构建

不用 SBK 时，先配齐上述工具链。按 [spatial-build.toml](../../spatial-build.toml) 的 `[[asset]]` 从本项目 GitHub Release 下载对应标签的 `arm-sysroot.tar.zst` 到 `tmp/sbk/inputs/`，或用 `SPATIAL_INPUTS` 指向已备好的输入目录。脚本按锁定摘要解包。已准备匹配的完整 sysroot 时可直接复用，但它不证明精简归档包含新增依赖。普通构建无需制作 rootfs 或环境补丁。

```bash
scripts/spatial-build.sh debug checkModuleBoundaries
```

直接构建不会刷新 SBK 导出路径。安装时显式指定本次 APK，避免误用上次的导出：

```bash
./scripts/install-linux.sh --configuration Debug --no-launch --apk SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
```

## PICO CLI 与 Agent 插件

在宿主安装 PICO CLI 和 ADB，见 [SpatialBuildKit 设备说明](https://github.com/zk-wz/SpatialBuildKit#设备)。`./sbk pico` 后直接跟官方 CLI 参数。仅使用 omp 的现有插件；无需为绕过 CLI 的 Host 检测而初始化其他 Agent。Linux 的 Primer 不支持完整环境探测，使用实际入口核验：

```bash
./sbk pico --version
./sbk pico knowledge pull 6.3
./sbk pico knowledge use 6.3 --user
./sbk pico project detect --project ./SpatialStudio --workspace-root . --format json
./sbk pico device list --format json
```

## ADB 连接

Windows 用 `python sbk adb`，Linux 用 `./sbk adb` 或 `scripts/adb-linux.sh`，均由宿主提供 Platform Tools，默认从 PATH 查找 `adb`，也可设置 `ADB_PATH`。构建容器不接管 USB。仅从 WSL 访问 Windows 持有的 USB 时，才在 WSL PATH 中将 SpatialBuildKit 的 `wsl-adb` 安装为 `adb` 并提供 `adb.exe`。不需要添加 USB 设备节点、改防火墙或重启 ADB。应用中心专用的 `windows.network.loopback_relay_executable` 仅在确实需要跨宿主回环转发时配置。

### 检查连接

使用[对应宿主的命令](../../README.zh-CN.md#debug-真机)查看设备。显示 `unauthorized` 时在头显上允许调试。列表为空时，Windows 用 `python sbk adb server-status`，Linux 用 `./scripts/adb-linux.sh server-status` 查看服务端的 `os`。只有 WSL 借用 Windows USB 时才需要检查 `wsl-adb` 路由及 ADB 端口是否被转发给 Linux 服务。加载 `scripts/lib/linux-common.sh` 后仍优先使用宿主 PATH 中的客户端，SDK 的 Platform Tools 作为后备。
