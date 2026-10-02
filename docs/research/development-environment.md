# SpatialDesktop 开发环境与缓存管理

> 当前基线：2026-10-02。WSL2 NAT/Linux Bash 是已验证的命令入口，APK、驱动和
> guest 资产统一由项目内 Linux 工具链生成。

## 1. 当前结论

项目支持 Ubuntu 与 Arch Linux WSL2 x86_64 两套宿主入口；Ubuntu 20.04/26.04
已完成完整 Debug 构建，Arch Linux 的验证记录见文末。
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

本地 AArch64 GUI 入口额外要求宿主提供无特权 user namespace 与 `bwrap`。当前已验证
Bubblewrap 0.11.1；它只为项目内 Arch Weston 建立临时 mount namespace，不修改 guest
镜像。Weston 版本和包/二进制 SHA 固定在 `versions/manifest.json`，通过
`scripts/bootstrap-local-emulator-gui-linux.sh` 安装到 `tools/arch-host/`。
GUI 启动通过根目录 `spatialstudio.local.toml` 的 `[windows.xserver]` 读取显示策略。
`display="inherit"` 复用 WSL 标准 `DISPLAY`；不可达时默认明确失败，只有
`auto_start=true` 才执行配置的 X Server 与参数。`xserver-linux.sh ensure` 的可达性检查
通过后，才视为 X11 前置条件成立。
APK 资产只由 `scripts/local-emulator-linux.sh import-apk [APK]` 显式导入；日常 `gui`
只启动 `tmp/benchmark-emulator/` 中已有的持久 rootfs/home，不读取 APK。再次导入会在
新镜像验证成功后替换 rootfs/home，但不删除仓库的 `test-cases/` 共享目录。
运行中可从另一个 WSL 终端使用 `gui-shell` 或 `gui-exec` 绑定同一 Wayland socket；这两条
命令不启动第二个 Weston，也不经过 X11 窗口内的终端输入。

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
`172.23.64.1`（WSL 子网 `172.23.64.0/20`），地址每次创建 WSL 网络后都可能变化，不能
硬编码。

若 Windows 防火墙默认策略没有放行该连接，请在**管理员 PowerShell** 中创建仅允许当前
WSL NAT 子网访问指定 `adb.exe` 的规则：

```powershell
$ruleName = 'SpatialStudio-ADB-from-WSL-NAT'
$adbProgram = 'C:\Tools\platform-tools\adb.exe'
$linkRoute = wsl.exe -e sh -lc 'ip -o -4 route show dev eth0 scope link' | Select-Object -First 1
$defaultRoute = wsl.exe -e sh -lc 'ip -o -4 route show default' | Select-Object -First 1
$wslSubnet = (($linkRoute.Trim() -split '\s+')[0])
$windowsHost = (($defaultRoute.Trim() -split '\s+')[2])
if ($wslSubnet -notmatch '^\d+(\.\d+){3}/\d+$' -or $windowsHost -notmatch '^\d+(\.\d+){3}$') {
    throw '无法解析 WSL NAT 子网或 Windows host 地址'
}
Remove-NetFirewallRule -Name $ruleName -ErrorAction SilentlyContinue
New-NetFirewallRule -Name $ruleName -DisplayName 'SpatialStudio ADB from WSL NAT' `
    -Direction Inbound -Action Allow -Enabled True -Profile Any `
    -Program $adbProgram -Protocol TCP -LocalAddress $windowsHost -LocalPort 5037 `
    -RemoteAddress $wslSubnet
Get-NetFirewallRule -Name $ruleName | Format-List Name,Enabled,Direction,Action
Get-NetFirewallRule -Name $ruleName | Get-NetFirewallAddressFilter
```

子网变化后重新执行以上幂等命令即可替换旧规则。回滚使用
`Remove-NetFirewallRule -Name 'SpatialStudio-ADB-from-WSL-NAT'`。规则只解决 Windows
防火墙边界；`adb.exe` 是否正确监听仍由 `./scripts/adb-linux.sh devices -l` 验证。

### PICO OS 6.1 Emulator

PICO 官方把当前 Emulator 描述为 Android AVD，可使用普通 ADB 安装和启动应用；它适合
验证命令链和基础界面，但不能替代头显上的空间交互、光学观感与性能验证。官方入口见
[PICO Emulator Guide](https://developer.picoxr.com/document/pico-cli/emulator-guide/)；本轮核对的
[PICO Spatial 官方语料](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)
版本为 PICO OS 6.1。

2026-10-02 在 Windows 已启动的 PICO OS 6.1 AVD 上，WSL 的 Windows ADB bridge 可发现并
连接模拟器。RootAVD 会让 `adbd` 以 `root` / `u:r:su:s0` 运行，此状态下 PackageManager
Binder 调用在该镜像返回 `EPERM`，表现为 `cmd: Failure calling service package`；先从 WSL
执行 `./scripts/adb-linux.sh unroot`，等待 adbd 以 `shell` / `u:r:shell:s0` 重启后，正式
install/smoke 入口即可正常工作。该结论仅针对本轮 AVD/RootAVD 组合，不外推到 Swan 真机。

最终 Debug APK 已完成安装和默认 smoke，离线 rootfs/AppStream 与应用中心卡片可见；完整
GPU/窗口矩阵未跑，因为 AVD 不能提供项目要求的 Turnip/KGSL 真机证据。详细失败、修复和
产物 hash 见 `device-validation-phase6.1.md` §J。

同日第二个干净 x86_64 AVD 再次完成首次 Debug 安装和默认 smoke，但不能启动项目的 arm64
PRoot 会话：镜像虽声明 Houdini 和 executable native bridge，默认没有为应用子进程注册
arm64 binfmt；恢复镜像自带注册后，简单 PRoot 版本命令可运行，实际 ptrace/rootfs 路径仍
崩溃。该停止线只说明当前 PICO x86_64 AVD 不适合 PackageService/Linux 会话 Gate，不说明
arm64 Swan 回归。不要为模拟器通过而给产品 APK 加 x86 客体或假 PackageService；详细证据见
`device-validation-phase6.1.md` §L。

## 7. Release 与真机边界

`scripts/build-linux.sh` 当前是已验证的 Debug 总 Gate。Release 仍要求正式
keystore；不得用 debug 签名冒充。Release 构建、安装和真机目视按根
`AGENTS.md` 的用户分工执行，本轮 Linux 构建闭环不自动升级为 Release 或真机
证据。

构建说明统一使用 Linux 入口。真机自动化按 `scripts/AGENTS.md` 中登记的设备
脚本执行。

2026-09-06：最新 Debug 的 Host libmpv 需要 autotools/ninja 等额外宿主工具。
Gradle 任务统一通过 `run-arch-linux.sh scripts/build-libmpv-android-linux.sh` 进入
项目内 Arch 构建域，不假设 Ubuntu 系统 PATH 已安装这些工具；首次实测另缺 `git`，
入口在该构建域内按缺失项触发完整签名 `pacman -Syu --needed`。NDK、源码、产物和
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

## 9. 2026-08-21 验证记录

在 Ubuntu 20.04 WSL2 x86_64、Linux JDK 21 上：

- bootstrap 连续重复运行成功，缓存命中时不重复安装 cargo-ndk 或重建 host PRoot；
- `scripts/build-linux.sh --skip-bootstrap` 返回 `BUILD SUCCESSFUL`；
- Gradle 451 tasks 成功；Rust workspace、JVM 测试、模块边界全部通过；
- 27 个 Kotlin JNI 方法均有动态导出；JNI ELF 为 AArch64，LOAD 对齐 0x4000；
- APK 只含 `arm64-v8a`，并包含 rootfs、Mesa、XKB、guest-base、GPU clients 和
  PackageService；
- Debug APK 位于
  `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。

该记录只证明 Linux 主机构建闭环，不新增 PICO 真机运行结论。

## 10. 2026-08-23 `pipefail` ELF Gate 修复

全量 Linux Gate 曾把实际为 AArch64 的 Mesa `libvulkan_freedreno.so` 误报为
`not AArch64`。`llvm-readelf -h` 明确显示 `Machine: AArch64`；原因是脚本启用
`set -o pipefail` 后仍使用 `llvm-readelf ... | grep -q`，`grep -q` 匹配后提前退出，
生产者收到 SIGPIPE，整个 pipeline 状态非零。Mesa、PRoot、GPU clients、
PackageService、xkbcommon 和最终 JNI ELF 门现统一先捕获完整 readelf 输出，再对
字符串执行 grep，不降低架构、PIE/SONAME/NEEDED 校验。

修复后 `./scripts/build-linux.sh --skip-bootstrap` 在同一 WSL/Linux 环境完成 451 个
Gradle tasks，Rust/JVM、模块边界、27/27 JNI、AArch64/16 KiB、APK arm64-only 与
关键资产全部通过。该记录证明 Linux 主机构建门恢复，不等同于 Release 或真机功能
验证。

## 11. 2026-08-28 Ubuntu 26.04 验证记录

在 Ubuntu 26.04 WSL2 x86_64、Linux JDK 21.0.12 上，以项目内解包的宿主
JDK 21、Bison 3.8.2 与 m4 1.4.21 补齐无 sudo 环境：

- host PRoot 可在 glibc 2.43 下构建，并能完成 Arch 包解压；
- pacman 的下载 sandbox 选项位于 `[options]`，可读取 PRoot 绑定的 WSL CA；
- xkbcommon 显式使用项目内 `m4`，干净 Gradle 图先构建 xkbcommon 再链接 JNI；
- rootfs 转码先写 `.partial`，固定 SHA-256 校验通过后再原子替换缓存；
- Linux adb 客户端可从 WSL 连接 Windows ADB USB 传输桥；设备自动化现已统一为
  Bash/Python，不再依赖 PowerShell；
- `./scripts/build-linux.sh --skip-bootstrap` 返回 `BUILD SUCCESSFUL`，完成 508 个
  Gradle tasks，并通过 Rust/JVM、模块边界、27/27 JNI、AArch64/16 KiB、
  APK arm64-only 与关键资产 Gate。

Debug APK 位于 `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。该记录只
证明 Linux 主机构建闭环；Release 签名安装与 PICO 真机功能仍须独立验证。

## 12. 2026-09-01 Arch Linux 验证记录

在 Arch Linux WSL2 x86_64、Linux JDK 21 上：

- `bootstrap-arch-linux.sh` 从锁定源码构建 host PRoot 与 talloc，未调用
  `apt`、`dpkg` 或 `pacman`；PRoot 运行时从 `tools/host-proot/` 加载项目内 talloc；
- host loader 显式固定相邻的 `.text`/`.rodata` 地址，解决现代 Arch linker 的 relocation
  overflow，同时保留旧版 Ubuntu linker 可接受的布局；
- 已安装完整 Rust toolchain 时，bootstrap 根据 toolchain、target、component 的本地状态
  直接幂等完成，不再仅为更新探测强制访问网络；
- Android CLI、AGP、Java preferences、Kotlin daemon、Zig cache、JVM PerfData 与通用
  临时状态均被约束到项目内；bootstrap 和完整构建后复核，用户 home 与系统 `/tmp` 未
  留下本轮构建状态；
- `./scripts/build-linux.sh --skip-bootstrap` 返回 `BUILD SUCCESSFUL`，完成 505 个
  Gradle tasks，并通过 Rust/JVM、模块边界、27/27 JNI、AArch64/16 KiB、APK
  arm64-only 与关键资产 Gate；
- Debug APK 的 SHA-256 为
  `c203f23d5d53e532c43c2e07cdbbf8ea6ddd1993c1d87b60fd58e290112231d6`。

本轮未连接头显，因此未安装 APK、未运行 Debug device smoke，也未新增 PICO 运行事实；
按项目分工未构建或安装 Release。
