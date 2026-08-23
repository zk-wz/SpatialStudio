# SpatialDesktop 开发环境与缓存管理

> 当前基线：2026-08-23。WSL2/Linux Bash 是默认且已验证的命令入口；
> Windows 不再是 APK、驱动或 guest 资产的必需编译环境。

## 1. 当前结论

项目已经在 Ubuntu 20.04 WSL2 x86_64 中完成完整 Debug 构建。以下组件均使用
Linux 工具链：

- Android command-line tools、SDK Platform 36、Build Tools 35/36、NDK 29；
- Gradle Wrapper、JDK、Rust 1.88、cargo-ndk、cargo-zigbuild、Zig；
- Android PRoot/loader、guest-init/clients、libxkbcommon；
- 项目本地 Arch 构建域中的 Mesa Turnip/KGSL + Zink、GPU clients、
  guest-base 和 PackageService；
- Arch Linux ARM rootfs 与 XKB 数据资产。

不需要 Docker Desktop、另一套 Arch WSL 发行版、Termux App、Android Studio、
PICO Spatial Editor 或 Emulator 才能完成命令行构建。Android Studio 仍可作为
可选 IDE/PICO 插件宿主，不进入构建依赖图。

## 2. WSL 宿主前提

已验证环境：WSL2、Ubuntu 20.04、x86_64、Linux JDK 21。支持范围按当前
Gradle/AGP 基线取 JDK 17～21。

WSL 需要预先提供：

- `bash`、`curl`、`unzip`、`tar`、`zstd`、`sha256sum`、`md5sum`；
- `gcc`、`make`、`git`、`gpg`、`bison`；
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

不要在 WSL 构建中调用 `gradlew.bat`、Windows NDK、Windows JBR 或 Windows
Cargo/Zig。Gradle 根据宿主自动选择 `.sh` 或旧 `.ps1` 生产者；Linux 分支不得
隐式调用 Windows 编译器。

## 4. 项目内目录

所有本轮下载和生成项都留在仓库内：

|目录|内容|提交 Git|
|---|---|---|
|`tools/android-sdk/`|Linux Android SDK/NDK/platform-tools|否|
|`tools/cargo-home/`、`tools/rustup-home/`|项目 Rust 工具与 toolchain|否|
|`tools/zig-linux/`、`tools/meson-venv-linux/`|Linux Zig/Meson/Ninja|否|
|`tools/host-proot/`、`tools/arch-host/`|host PRoot 与固定 Arch 构建域|否|
|`tools/gradle-home/`|Gradle Wrapper 与依赖缓存|否|
|`downloads/`|上游 tarball、rootfs、包缓存、中间产物|否|
|`SpatialStudio/local.properties`|Linux `sdk.dir`|否|
|`versions/manifest.json`|版本、URL、hash 与许可证锁|是|

不得把工具链散落到用户 home、`/usr/local`、Windows Android SDK 或其它 WSL
发行版。项目内 Arch 只作构建域，不是另一套需要用户注册和维护的 WSL distro。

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

## 6. Windows 的保留边界

Windows 只保留以下可选用途：

1. Android Studio 2025.1.x + PICO Spatial Plugin 的代码提示和可视化调试；
2. bootstrap 在 Linux licenses 不存在时，可复制 Windows Android Studio 已接受的
   Android licenses；没有 Windows licenses 时由 Linux SDK 工具提示接受；
3. 尚未迁移的真机 install/smoke/bench `.ps1` 可由 WSL 显式调用 `pwsh.exe`，
   但它们是过渡兼容路径，不是 Linux 编译的一部分。

Windows Android SDK、NDK、JBR、Git Bash、`adb.exe` 和 `gradlew.bat` 均不是
当前 Debug 构建前提。不得再要求开发者进入 Windows shell 才能编译。

## 7. Release 与真机边界

`scripts/build-linux.sh` 当前是已验证的 Debug 总 Gate。Release 仍要求正式
keystore；不得用 debug 签名冒充。Release 构建、安装和真机目视按根
`AGENTS.md` 的用户分工执行，本轮 Linux 构建闭环不自动升级为 Release 或真机
证据。

真机脚本迁移完成前，文档中的历史 `.ps1` 命令只用于复现当时设备证据。新增
构建说明必须使用 Linux 入口；新增真机入口也应优先补 Bash 版本。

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
- Gradle 440 tasks 成功；Rust workspace、JVM 测试、模块边界全部通过；
- 27 个 Kotlin JNI 方法均有动态导出；JNI ELF 为 AArch64，LOAD 对齐 0x4000；
- APK 只含 `arm64-v8a`，并包含 rootfs、Mesa、XKB、guest-base、GPU clients 和
  PackageService；
- Debug APK 位于
  `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。

该记录只证明 Linux 主机构建闭环，不新增 PICO 真机运行结论。

## 10. 历史资料解释

2026-08-21 之前的 device-validation 与 handoff 可能记录当时实际使用的 Windows
主机、PowerShell 命令或 Android Studio 路径。这些内容是历史证据，不再是当前
环境要求。发生冲突时，以根 `AGENTS.md`、本文件、`scripts/AGENTS.md` 和当前
Linux 脚本为准。

## 11. 2026-08-23 `pipefail` ELF Gate 修复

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
