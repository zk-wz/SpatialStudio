# SpatialDesktop 开发环境与缓存管理

> 当前基线：2026-10-05。WSL2 NAT/Linux Bash 是已验证的命令入口，APK、驱动和
> guest 资产统一由项目内 Linux 工具链生成。

## 1. 当前结论

项目支持 Ubuntu 与 Arch Linux WSL2 x86_64 两套宿主入口；Ubuntu 20.04/26.04 和 Arch Linux 的 Debug 构建入口已验证。
以下组件均使用 Linux 工具链：

- Android command-line tools、SDK Platform 36、Build Tools 35/36、NDK 29；
- Gradle Wrapper、JDK、Rust 1.88、cargo-ndk、cargo-zigbuild、Zig；
- Android PRoot/loader、guest-init/clients、libxkbcommon；
- 项目本地 Arch 构建域中的 Mesa Turnip/KGSL + Zink、GPU clients、
  guest-base 和 PackageService；
- Arch Linux ARM rootfs 与 XKB 数据资产。

命令行构建只依赖本节列出的 Linux 宿主工具和项目内缓存。Windows Android Studio、
Windows Android SDK/NDK 与 PICO Spatial Editor/Emulator 是可选的 Windows 侧交互
工具，不能作为 WSL Gradle、NDK 或 JDK 的 Linux 可执行工具链。Android Studio 留在
Windows 宿主机；命令行构建继续只用 `tools/android-sdk/`。Windows SDK 中的
`adb.exe` 可按 gitignored 的 `spatialstudio.local.toml` 作为 USB transport bridge。

## 2. WSL 宿主前提

已验证环境：WSL2、Ubuntu 20.04/26.04 或 Arch Linux、x86_64、Linux JDK 21。支持范围按
当前 Gradle/AGP 基线取 JDK 17～21。

两边都需要预先提供：

- `bash`、`curl`、`unzip`、`tar`、`zstd`、`sha256sum`、`md5sum`；
- `gcc`、`make`、`git`、`gpg`、`bison`、`m4`；
- `python3`，并能导入 `venv` 与 `ensurepip`；
- `rustup`；
- Linux `java`；
- 可访问 Android、Gradle/Maven、Rust、Zig、Arch、Mesa 等上游的网络，或已经
  完整命中的项目缓存。

Ubuntu 额外需要 `apt-get` 与 `dpkg-deb`，仅在 Ubuntu host PRoot 重建时使用。
Arch 额外需要 `pkg-config`，不需要 apt/dpkg。Python venv 失败时 Ubuntu 提示安装
`python3-venv`，Arch 提示 `python`。

bootstrap 会在开始下载前检查这些命令；缺失时直接报告具体名称。宿主软件包
由用户/基础镜像管理，项目脚本不会请求 sudo 或向系统目录安装工具。Android CLI 以
`--no-metrics` 运行，Java preferences、XDG/Kotlin/Zig 状态及 `TMPDIR` 分别固定到
`tools/host-state/` 与项目 `tmp/`。Gradle 与独立 Android CLI 都只继承当前
`ANDROID_USER_HOME`，CLI 进程会显式清除 legacy `ANDROID_SDK_HOME`。

首次构建建议至少预留 20 GiB 项目内可用空间。2026-08-21 实测工具、下载缓存
与一次完整构建约占 15 GiB。

## 3. 宿主构建入口

Ubuntu：

```bash
./scripts/bootstrap-ubuntu-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

无参数的 `bootstrap-linux.sh` / `build-linux.sh` 仍调用 Ubuntu bootstrap，也可直接
`./scripts/build-ubuntu-linux.sh`。Arch 不得使用该路径。

Arch：

```bash
./scripts/bootstrap-arch-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

或直接 `./scripts/build-arch-linux.sh`。

不带 `--skip-bootstrap` 时会先完成对应宿主的工具初始化。工具已准备好后的日常构建使用
`--skip-bootstrap`，仍会执行 submodule 补丁、Rust fmt/test、Gradle clean、
Debug assemble、全部 JVM 测试、模块边界、JNI 导出、AArch64/16 KiB ELF、
APK arm64-only 和关键 Linux 资产 Gate。

单独运行 Gradle 任务时，先完成一次 bootstrap，再使用 Linux Wrapper：

```bash
cd SpatialStudio
GRADLE_USER_HOME=../tools/gradle-home ./gradlew <task>
```

Gradle 的资产生产任务固定调用仓库内 Bash 脚本；SDK、NDK、JDK、Cargo 和 Zig
均从本节列出的 Linux 路径解析。

## 4. 项目内目录

所有本轮下载和生成项都留在仓库内：

|目录|内容|提交 Git|
|---|---|---|
|`tools/android-sdk/`|Linux Android SDK/NDK/platform-tools|否|
|`tools/host-prereqs/`|无 sudo 环境中按需解包的宿主 JDK/Bison/m4 等工具|否|
|`tools/cargo-home/`、`tools/rustup-home/`|项目 Rust 工具与 toolchain|否|
|`tools/zig-linux/`、`tools/meson-venv-linux/`|Linux Zig/Meson/Ninja|否|
|`tools/host-proot/`、`tools/arch-host/`|host PRoot、固定 Arch 构建域及本地 GUI 的 Weston|否|
|`tools/gradle-home/`|Gradle Wrapper 与依赖缓存|否|
|`tools/host-state/`|Android CLI、Java preferences、XDG 与 Zig 宿主状态|否|
|`downloads/`|上游 tarball、rootfs、包缓存、中间产物|否|
|`SpatialStudio/local.properties`|Linux `sdk.dir`|否|
|`versions/manifest.json`|版本、URL、hash 与许可证锁|是|

工具链统一放在项目内 `tools/` 与 `downloads/`。项目内 Arch 只作构建域，
无需注册或维护额外的 WSL 发行版。

独立源码应用可显式选择`arch-native`构建：`scripts/run-arch-native-linux.sh`通过开发机临时用户与挂载命名空间，把同一项目Arch构建域和仓库映射到固定`/work`，保持真实UID，清除全部能力后运行构建脚本；挂载随进程树退出回收。入口要求`unshare`支持`--map-current-user`和`--keep-caps`，不满足时明确失败，其语义见[util-linux手册](https://man7.org/linux/man-pages/man1/unshare.1.html)。真实UID、空能力、路径、参数、失败码与退出清理已由主机集成检查覆盖；目标Android应用仍使用原有单PRoot会话。

本地 AArch64 GUI 入口额外要求宿主提供无特权 user namespace 与 `bwrap`。当前已验证
Bubblewrap 0.11.1；它只为项目内 Arch Weston 建立临时 mount namespace，不修改 guest
镜像。Weston 版本和包/二进制 SHA 固定在 `versions/manifest.json`，通过
`scripts/bootstrap-local-emulator-gui-linux.sh` 安装到 `tools/arch-host/`。
GUI 启动通过根目录 `spatialstudio.local.toml` 的可选 `[windows.xserver]` 读取显示策略。
`display="inherit"` 或未配置该 table 时，优先使用有效的标准 `WAYLAND_DISPLAY`
socket；相对名称从 `XDG_RUNTIME_DIR` 解析，软链接解析后将实际父目录绑定进 Weston
namespace。无有效 Wayland socket 时继承 `DISPLAY`。显式 `display="auto"` 或固定地址
选择 X11；只有 `auto_start=true` 才执行配置的 X Server 与参数。X11 路径需通过
`xserver-linux.sh ensure` 的可达性检查。
APK 资产只由 `scripts/local-emulator-linux.sh import-apk [APK]` 显式导入；日常 `gui`
只启动 `tmp/benchmark-emulator/` 中已有的持久 rootfs/home，不读取 APK。再次导入会在
新镜像验证成功后替换 rootfs/home，但不删除仓库的 `SpatialStudioTestCases/`。
测试集通过 `scripts/push-test-case-linux.sh local all|diff` 复制到模拟器的持久 home，
不再直接绑定仓库目录；重新导入 APK 后需要重新上传。
运行中可从另一个 WSL 终端使用 `gui-shell` 或 `gui-exec` 绑定同一 Wayland socket；这两条
命令不启动第二个 Weston，也不经过桌面窗口内的终端输入。

### 本地 GUI 输入验证

2026-10-05 的宿主对照使用 Weston 15.0.1-3、Bubblewrap 0.11.1、WSLg 1.0.73.2，
Weston 两个后端均保持 Pixman、1920×1080；同一原生 Wayland 小窗口测试按钮计数、
指针坐标、跨窗与拖拽，以避免 AArch64 QEMU 和应用加载影响输入判断。
采样未见 CPU、内存、交换或 I/O 压力，不能将本次鼠标失效归因于 WSL 资源配额。

|路径|当前证据|
|---|---|
|A：直接连接 WSLg|用户确认点击正常|
|B：WSLg XWayland → Weston X11|一次点击后 Weston SIGABRT；重启后曾正常单击，但交替切窗出现外部点击仍计入 B、坐标冻结，日志仍收到成对 press/release|
|C：WSLg Wayland → Weston Wayland|用户确认各项操作正常、无鼠标劫持；日志记录跨窗 enter/leave、成对点击及拖拽 motion|

此证据支持默认绕过 WSLg 的 Weston X11 输入路径；尚未定位 SIGABRT 的具体断言或
上游根因，也未证明长期稳定性。正式入口的 headless、Wayland、X11 smoke 均验证
AArch64 foot 连上 compositor 并正常退出；X11 smoke 不证明其鼠标问题已修复。
复现入口为 `./scripts/local-emulator-linux.sh gui`，自动检查可用 Wayland 后端。
独立后端检查使用 `gui-smoke`、`gui-wayland-smoke`、`gui-x11-smoke`。

本轮只调整宿主输入路径，仍保留软件合成。客体 EGL 实测为 llvmpipe，mpv 本地包装器
也使用软件渲染；高分辨率图片/视频的性能限制另行判断，不能从此次点击正常推导 GPU
加速或性能 Gate 通过。[Weston 官方说明](https://wayland.pages.freedesktop.org/weston/toc/running-weston.html)
区分嵌套 Wayland/X11 后端与 Pixman 软件合成；
[Mesa llvmpipe 文档](https://docs.mesa3d.org/drivers/llvmpipe.html)说明其软件光栅化路径。
以上均为宿主证据，不替代 Android/PICO 真机输入、GPU 或 Release 验收。

## 5. 冻结版本

|项|版本|
|---|---|
|Gradle / AGP|8.13 / 8.13.2|
|Kotlin|2.0.0|
|compileSdk / targetSdk / minSdk|36 / 36 / 35|
|NDK / ABI|29.0.13599879 / arm64-v8a|
|PICO Spatial SDK BOM|6.0.0|
|Rust / cargo-ndk / cargo-zigbuild|1.88.0 / 4.1.2 / 0.23.0|
|Zig / Meson / Ninja|0.16.0 / 1.8.3 / 1.13.0|
|Arch host bootstrap / 仓库快照|2026.08.01 / 2026-08-20|

完整 URL 与 SHA-256 以 `versions/manifest.json` 和 bootstrap 常量为准。Android
NDK 使用 side-by-side 目录，Gradle 中显式固定 `ndkVersion`。官方参考：
[sdkmanager](https://developer.android.com/tools/sdkmanager)、
[安装 NDK](https://developer.android.com/studio/projects/install-ndk)、
[Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)。

## 6. IDE 与真机工具

当前工具分工：

1. Android Studio 2025.1.x + PICO Spatial Plugin 的代码提示和可视化调试，作为可选 Windows IDE/PICO 插件宿主；
2. Android licenses 由 `bootstrap-ubuntu-linux.sh` 或 `bootstrap-arch-linux.sh` 调用项目内 Linux CLI 管理；
3. 真机 install/smoke/bench 从 WSL 发起，使用仓库内 Bash/Python 入口和 Linux
   adb 客户端。ADB 模式、路径、host/port 与设备序列号统一读取根目录
   `spatialstudio.local.toml`；`windows` 模式可自动解析 WSL 默认路由并启动 USB
   daemon，`local` 模式则直接连接 WSL/Linux server。所有 Python 设备入口也统一经过
   该包装器。

WSL NAT 访问 Windows 服务不能使用 `127.0.0.1`。ADB server 默认只监听 Windows
loopback，因此包装器会把不可达的旧 server 重启为 NAT 可达监听，然后由
Linux adb 以配置的 host/port 访问。`adb.server_host="auto"` 时，当前环境实际解析为
默认路由对应的 Windows 地址；该地址随 WSL 网络变化，不能硬编码。

Windows 防火墙仅放行本机配置中的 adb 程序/端口，来源限定当前 WSL NAT 子网。
配置说明见 [本机配置指南](../../CONFIGURATION.md)，不在文档登记机器路径或网络枚举结果。

## 7. Release 与真机边界

`scripts/build-linux.sh` 当前是已验证的 Debug 总 Gate。Release 仍要求正式
keystore；不得用 debug 签名冒充。Release 构建、安装和真机目视按根
`AGENTS.md` 的用户分工执行，本轮 Linux 构建闭环不自动升级为 Release 或真机
证据。

构建说明统一使用 Linux 入口。真机自动化按 `scripts/AGENTS.md` 中登记的设备
脚本执行。

Debug 的 Host libmpv 需要 autotools/ninja 等额外宿主工具。
Gradle 任务统一通过 `run-arch-linux.sh scripts/build-libmpv-android-linux.sh` 进入
项目内 Arch 构建域，不假设 Ubuntu 系统 PATH 已安装这些工具；入口在该构建域内按缺失项触发完整签名 `pacman -Syu --needed`。NDK、源码、产物和
缓存仍全部在项目内。Mesa 26.2.2 使用独立版本构建目录，避免旧 Meson 源码路径缓存。

## 8. 缓存与清理

可重建且 gitignored 的主要目录：

- `SpatialStudio/**/build/`、`native/target/`；
- `tools/gradle-home/`；
- `tools/android-sdk/`、`tools/arch-host/`、`tools/rustup-home/`；
- `downloads/` 中的大文件和包缓存；
- `SpatialStudio/app/*-asset/` 的生成资产。

删除这些目录会触发大规模重下载或重编译。清理前必须确认没有 Gradle、Cargo、
pacman 或 Arch PRoot 构建仍在运行；不要使用面向仓库根目录的递归删除命令。
