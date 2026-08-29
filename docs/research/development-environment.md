# SpatialDesktop 开发环境与缓存管理

> 当前基线：2026-08-29。WSL2 NAT/Linux Bash 是已验证的命令入口，APK、驱动和
> guest 资产统一由项目内 Linux 工具链生成。

## 1. 当前结论

项目已经在 Ubuntu 20.04 与 Ubuntu 26.04 WSL2 x86_64 中完成完整 Debug 构建。
以下组件均使用 Linux 工具链：

- Android command-line tools、SDK Platform 36、Build Tools 35/36、NDK 29；
- Gradle Wrapper、JDK、Rust 1.88、cargo-ndk、cargo-zigbuild、Zig；
- Android PRoot/loader、guest-init/clients、libxkbcommon；
- 项目本地 Arch 构建域中的 Mesa Turnip/KGSL + Zink、GPU clients、
  guest-base 和 PackageService；
- Arch Linux ARM rootfs 与 XKB 数据资产。

命令行构建只依赖本节列出的 Linux 宿主工具和项目内缓存。Android Studio、PICO
Spatial Editor 与 Emulator 是可选的交互式开发工具。

## 2. WSL 宿主前提

已验证环境：WSL2、Ubuntu 20.04/26.04、x86_64、Linux JDK 21。支持范围按
当前 Gradle/AGP 基线取 JDK 17～21。

WSL 需要预先提供：

- `bash`、`curl`、`unzip`、`tar`、`zstd`、`sha256sum`、`md5sum`；
- `gcc`、`make`、`git`、`gpg`、`bison`、`m4`；
- `python3`，并能导入 `venv` 与 `ensurepip`；
- `rustup`；
- Debian/Ubuntu 的 `apt-get` 与 `dpkg-deb`；
- Linux `java`；
- 可访问 Android、Gradle/Maven、Rust、Zig、Arch、Mesa 等上游的网络，或已经
  完整命中的项目缓存。

bootstrap 会在开始下载前检查这些命令；缺失时直接报告具体名称。宿主软件包
由用户/基础镜像管理，项目脚本不会请求 sudo 或向系统目录安装工具。

首次构建建议至少预留 20 GiB 项目内可用空间。2026-08-21 实测工具、下载缓存
与一次完整构建约占 15 GiB。

## 3. 唯一默认构建入口

在仓库根目录执行：

```bash
./scripts/bootstrap-linux.sh
./scripts/build-linux.sh --skip-bootstrap
```

全新环境也可只执行：

```bash
./scripts/build-linux.sh
```

不带 `--skip-bootstrap` 时会先完成工具初始化。工具已准备好后的日常构建使用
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

1. Android Studio 2025.1.x + PICO Spatial Plugin 的代码提示和可视化调试；
2. Android licenses 由 `bootstrap-linux.sh` 调用项目内 `sdkmanager` 管理；
3. 真机 install/smoke/bench 从 WSL 发起，使用仓库内 Bash/Python 入口和 Linux
   adb 客户端。ADB 模式、路径、host/port 与设备序列号统一读取根目录
   `spatialstudio.local.toml`；`windows` 模式可自动解析 WSL 默认路由并按配置启动 USB
   daemon，`local` 模式则直接连接 WSL/Linux server。所有 Python 设备入口也统一经过
   该包装器。

WSL NAT 访问 Windows 服务不能使用 `127.0.0.1`。ADB server 默认只监听 Windows
loopback，因此在配置允许时，包装器会把不可达的旧 server 重启为 NAT 可达监听，然后由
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

## 7. Release 与真机边界

`scripts/build-linux.sh` 当前是已验证的 Debug 总 Gate。Release 仍要求正式
keystore；不得用 debug 签名冒充。Release 构建、安装和真机目视按根
`AGENTS.md` 的用户分工执行，本轮 Linux 构建闭环不自动升级为 Release 或真机
证据。

构建说明统一使用 Linux 入口。真机自动化按 `scripts/AGENTS.md` 中登记的设备
脚本执行。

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
