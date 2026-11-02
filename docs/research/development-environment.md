# SpatialDesktop 开发环境与缓存管理

> 当前约定：2026-11-01。WSL2/Linux Bash 使用全局宿主工具和共享用户缓存；产品源码、项目专用构建域、下载及产物留在仓库内。

## 初始化构建配置与日常升级

初始化来源与版本统一从[versions/manifest.json](../../versions/manifest.json)读取：APK versionCode/versionName、基础rootfs来源/基线ID/归档名/原始镜像摘要、guest-base包列表/镜像源/yay版本与URL，以及bootstrap使用的Rust、Zig、Arch宿主快照和Arch ARM公钥来源。脚本不再各自写一份这些版本；协议schema、已发布客户端选择及上游自己的版本定义仍归各自契约，不与产品版本混用。rootfsVersion是初始基线ID，不是下载发生日期。

默认构建读取[初始补丁选择](../../versions/environment-patches.json)，从GitCode固定附件取得已编译的预装软件，按所选配方组装并严格核对完整产物摘要。foot、Git、base-devel、yay、PulseAudio、字体、AppStream、默认桌面应用及私有组件的精确输入见[配方](../../environment-patches/261102-1/)。普通开发者不再重新解析Arch ARM滚动仓库或重新编译这些软件；原始软件包、签名与许可证信息另外留存。项目自身代码仍从源码编译，目标库通过独立固定归档提供；不将开发机sysroot打包进APK。

原始官方rootfs仍严格匹配配置摘要；不要求本机转码后的归档与原开发机压缩字节相同。a1的补丁摘要门禁是用户明确要求的、由固定公开材料确定性组装的发布身份，不能与已取消的“滚动仓库本地安装后必须匹配原开发机输出”混为一谈。工具链、源码及已发布软件包的签名和完整性校验保留。

Arch ARM公钥是发行版公开的签名验证材料，pacman用它确认软件包由官方构建系统签发；它不是用户凭据，也不要求其它开发者持有原开发机私钥。这份约3KB的公钥随Git放在versions/trust/archlinuxarm.gpg，配置记录官方来源commit和摘要；bootstrap直接导入，不再联网下载公钥，保留包签名验证。上游说明见[包签名](https://archlinuxarm.org/about/package-signing)。

基础镜像恢复为[官方来源](https://archlinuxarm.org/about/downloads)，不使用项目GitCode镜像作为当前构建输入。原始归档829367415字节，SHA-256为42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319，以versions/manifest.json为准。官方当前公开的是latest文件名，尚未找到可核实的官方日期归档；内容由固定SHA锁定，但不能保证官方替换文件后仍可取得旧字节。不得虚构官方历史URL，也不能将这一来源宣称为永久可重建；需取得官方稳定历史入口才能消除此限制。软件附件本身均使用具名固定GitCode地址，无latest。

Codex桌面应用的维护目标是当前版本的按需安装脚本，不把应用payload加入基础APK，也不以旧Deb摘要固定当前版本。已核对[厂商官方Arch安装器](https://learn.chatgpt.com/docs/linux/linux-app)会执行全系统Syu，与固定底座要求冲突，因此不采用。现有中心仍使用已发布chatgpt合集；符合固定底座的按需安装脚本、新chatgpt-bin身份及中心接入尚未实现，不能把历史供给称为新策略已经完成。

底座维护按[补丁构造与APK构建](../guides/PATCH-AND-APK-BUILD.md)与[Phase 8](../progress/phases/phase-8.md)执行。每个补丁在environment-patches/独立构造，versions/environment-patches.json选择APK包含的补丁；只构建选择项，每次核对补丁完整产物的Git预期SHA，失败中断APK构建。补丁构建锁定下载和工具链，设备所需命令、组件与依赖预先打包，运行全离线。该补丁制品门禁独立于初始化rootfs/overlay不比较历史输出的规则。

环境版本文件为/etc/spatialdesktop/.environment-version，内容为固定中英文声明和YYMMDD或YYMMDD-N日期版本；比较按日期及同日附号处理。构造、配置和版本记录约定见[补丁构造与APK构建](../guides/PATCH-AND-APK-BUILD.md)，设备更新职责及实施范围见[Phase 8](../progress/phases/phase-8.md)。


## 当前修改整理的主机验证

2026-10-31，按默认清单1.0.56、冻结底座和PICO SDK6.1.9检查当前修改，仅执行主机构建与测试，未安装APK、启动设备服务或新增窗口。Debug APK与Debug设备测试APK构建、726项JVM、模块边界、38个JNI导出、AArch64/16KiB ELF、APK单ABI与关键资产检查通过；设备测试APK只编译打包，未运行。

统一构建入口的原生段通过Rust格式检查、148项Rust测试（另1项忽略）、PRoot保护回归、guest-init生命周期、窗口关闭、剪贴板/PRIMARY及渲染同步检查。首次Gradle生成Debug资源因本机开发CA文件缺失停止；从既有Debug生成资源恢复同一公开CA后，单独完成Gradle和后置检查，没有重建信任、变更本机配置或换装设备。TLS私钥仍缺失，文件服务重新启动前须按[本地供给准备](../../AppCenterServer/docs/local-testing.md)恢复匹配私钥；本次未启动或重配服务。

应用供给200项测试无失败（7项跳过），默认软件资产4项、脚本54项、公共脚本辅助30项和GPU重放控制3项通过；实际libalpm分页、事务及元数据检查通过。26个已登记上游补丁的SHA-256一致，libandroid-shmem工作区精确等于已有0001补丁，不创建子模块提交。191项TODO、改动文档本地链接和Python/JSON/Bash语法检查通过。

GPU trace/replay原构建脚本仍引用迁移前的`/opt/sd-arm-sysroot`，按正式入口无法链接；现从`REPO_DIR`或CMake工具链所在目录定位`tools/arch-arm-sysroot`。replay使用`cmake --fresh`重新解析依赖位置，清除旧位置的查找缓存并复用编译产物；GPU trace的ARM64与主机编译、返回值透传、私有输出及轮转检查通过。GPU replay显式层及replay/info/convert四项ARM64产物完整构建通过；未做设备捕获、GPU重放或应用故障复验，不改变既有GPU_NO_RETIRE结论。

主机检查分段完成，不把首次中断的整条构建命令标为一次成功，也不补写真机、头显、应用审核或Android Release通过。翻译连续缩放终版的部署与原故障复验仍按[对应记录](device-validation-phase6.md#翻译面板样式与缩放修订)保持开放。

## Ubuntu合并版构建兼容验证

2026-10-26，按本次用户要求继续使用既有项目内工具，以本机TOML的toolchain覆盖项选择SDK/NDK29、JDK21与Gradle缓存；Rust/Cargo、Zig及Python构建工具沿用项目内既有安装。此结果只证明合并版可在该配置构建，不证明全局环境、PICO CLI/知识库/插件已完成验证。

新版脚本要求的宿主PRoot/talloc已重建；已有tools/arch-host/opt/sd-arm-sysroot与sd-arm-db迁至tools/arch-arm-sysroot和tools/arch-arm-db，未重新构建或替换Mesa产品制品。autoconf2.72、automake1.18.1、libtool2.5.4及相关开发文件仅从Ubuntu包解压到项目tools/host-prereqs，未安装系统包；Fontconfig固定源码要求Meson至少1.11.0，项目Python环境实际使用1.11.2，下载和摘要留在本地忽略目录。SDK选择测试使用独立JDK夹具，不依赖宿主默认javac路径。

合并版验证使用被忽略的既有工具环境及显式清单/底座；当时默认构建由`AppCenterServer/apps/defaults.json`共同选择1.0.46和匹配冻结overlay；当前默认值以该文件为准。以下为当时的显式验证命令，只覆盖Android编译/JVM/模块边界，完整原生与后置检查仍按统一构建入口执行。

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.46.json assembleDebug testDebugUnitTest :app-catalog:test :runtime-supervisor-api:test :benchmark-kit:test checkModuleBoundaries --console=plain
```

Debug编译、529项JVM、模块边界及原生/资产后置检查通过，真机覆盖安装和实际验证范围见[合并版验证](device-validation-phase6.md#合并版debug构建与真机覆盖安装)。

## 1. 工具与缓存边界

Arch 与 Ubuntu 共用 `scripts/bootstrap-linux.sh` 和 `scripts/build-linux.sh`，不再分发行版维护包装入口。宿主必须提供 Linux JDK、Android SDK/NDK、Rustup、Meson/Ninja 以及基础 C/C++ 构建工具；PICO Spatial SDK 仍按项目 BOM 从 Maven 解析，缓存使用全局 Gradle 用户目录，不复制其它项目的 SDK 或修改全局 skill。

| 内容 | 使用位置 |
|---|---|
| Android CLI、SDK/NDK、platform-tools | 全局安装；通过可选 `[toolchain]`、标准环境变量或 Android CLI 发现 |
| Java | 全局 `JAVA_HOME` 或 PATH 中 `javac` 所属 JDK |
| Gradle Wrapper、Android/PICO Maven 制品 | `GRADLE_USER_HOME`，默认 `~/.gradle` |
| Rustup/Cargo 与 crate 缓存 | 标准全局用户目录；已有环境变量保持有效 |
| Meson/Ninja、Zig | 优先 PATH；Zig 缺失时将锁定版本安装到 `${XDG_DATA_HOME:-~/.local/share}/zig/`，通过 `~/.local/bin/zig` 共享 |
| host PRoot/talloc、目标包 keyring | `tools/host-proot/`、`tools/arch-host/etc/pacman.d/gnupg/`；Ubuntu 另需固定 Arch 构建域，不得用缺少项目补丁的普通 PRoot 代替 |
| 目标交叉库、上游源码与下载 | `tools/`、`upstream/`、`downloads/` |
| 构建产物与临时文件 | 模块 `build/`、`native/target/`、项目 `tmp/` |

Java、Android、XDG 与全局 skill 保持其标准用户配置，不重定向 `user.home` 或初始化项目私有状态目录。Windows SDK/NDK 不能用于 WSL Linux 编译；Windows adb 只按本机配置作为可选 USB transport bridge。Arch 直接使用全局交叉编译器、pacman 与构建工具，目标事务通过项目 PRoot 模拟所有者，使用独立 keyring/数据库/sysroot，不能修改宿主包状态。Ubuntu 使用固定 Arch 构建域，并由 launcher 显式绑定全局 Android SDK/NDK；不注册另一套 WSL 发行版。

## 2. 宿主准备

预先提供 `bash`、`curl`、`unzip`、`tar`、`zstd`、`sha256sum`、`md5sum`、`gcc`、`make`、`git`、`gpg`、`bison`、`m4`、`pkg-config`、`python3`、`rustup`、`java`、`javac`、`meson`、`ninja`、`autoconf`、`automake`、`libtoolize` 与 `flock`。两发行版均从锁定源码构建项目 PRoot/talloc，不再使用 Ubuntu 的 apt/dpkg 特殊流程，也不请求 sudo。

Arch 还需全局 `aarch64-linux-gnu-gcc/g++`、`glslangValidator`、`flex`、`patchelf`、`wayland-scanner`、Wayland 协议 XML 与 Python `mako`、`yaml`、`packaging`。有全局 pacman 时不再下载或升级第二套宿主工具链；ARM 目标依赖保持包签名验证，安装在项目 sysroot。Ubuntu 的宿主包安装仍限定在固定隔离域中。

Android SDK 需安装 Platform 36、可用 Build Tools 和 NDK；缺包由 bootstrap 报出全局 `android sdk install` 命令，不下载安装第二份 SDK。JDK 以项目 AGP 兼容范围为准，当前使用 JDK 21。项目固定 Rust 1.88.0 toolchain/targets 在全局 rustup 中按需补齐，缺少的 cargo-ndk/cargo-zigbuild 安装到全局 Cargo home，已有工具不强制替换。

SDK/NDK/JDK/Gradle 路径解析与本机覆盖方法统一见[本机配置指南](../guides/CONFIGURATION.md#全局编译工具链)。初始化会生成被忽略的 `SpatialStudio/local.properties`，不把机器路径提交到 Git。

## 3. 构建入口

两发行版使用同一条命令：

```bash
./scripts/build-linux.sh
```

仅校验和准备工具及必要的目标包签名环境：

```bash
./scripts/bootstrap-linux.sh
```

工具已就绪时：

```bash
./scripts/build-linux.sh --skip-bootstrap
```

构建保留 submodule 补丁、Rust fmt/test、Debug assemble、JVM 测试、模块边界、JNI 导出、AArch64/16 KiB ELF、APK arm64-only 与关键 Linux 资产 Gate，默认不 `clean`，让 Gradle/Cargo 复用增量结果。

单独运行 Gradle 前加载同一全局环境：

```bash
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio assembleDebug testDebugUnitTest checkModuleBoundaries
```

PICO SDK 依赖来源与 BOM 声明遵循[官方依赖配置](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_项目结构与依赖配置.md)；全局缓存遵循 [Gradle 用户目录](https://docs.gradle.org/8.13/userguide/directory_layout.html)。当前按用户明确要求使用 BOM 6.1.9，知识库为 6.1；缓存位置与项目版本选择分别管理，不以“已缓存其它版本”自动替代声明版本。

## 4. 项目内目录与本地 GUI

项目专用下载和生成项由 `.gitignore` 排除；`versions/manifest.json`、源码与补丁仍提交。共享宿主缓存不在项目清理范围内，尤其不能因清理本项目删除全局 Android SDK、`~/.gradle`、`~/.cargo` 或 `~/.rustup`。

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
|NDK / ABI|所选全局 side-by-side NDK / arm64-v8a|
|PICO Spatial SDK BOM|6.1.9|
|Rust / cargo-ndk / cargo-zigbuild|1.88.0 / 4.1.2 / 0.23.0|
|Zig 缺省安装 / Meson / Ninja|0.16.0 / 宿主安装 / 宿主安装|
|Arch host bootstrap / 仓库快照|2026.08.01 / 2026-08-20|

固定源码、补丁与工具来源及hash以`versions/manifest.json`和bootstrap入口为准；只取消rootfs、guest-base和系统初始化资源的原开发机字节约束，工具链、驱动、播放器、应用配方和补丁校验保持。Android NDK 使用所选全局 side-by-side 安装，Gradle `ndkPath` 与脚本共享同一路径，不自动拉取旧 NDK。官方参考：
[sdkmanager](https://developer.android.com/tools/sdkmanager)、
[安装 NDK](https://developer.android.com/studio/projects/install-ndk)、
[Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)。

初始桌面软件从本机已有合集或公开下载自动准备，包含Firefox、imv及Mousepad，文件管理器与播放器由APK内置。构建不要求历史rootfs、guest-base或默认应用快照；Guest内真实包事务及GPU供给完成后才报告准备成功。已有环境保留个人资料和后续主动卸载选择，见[默认软件供给](../../AppCenterServer/docs/initial-apps-validation.md)。

## 6. IDE 与真机工具

当前工具分工：

1. Android Studio 2025.1.x + PICO Spatial Plugin 的代码提示和可视化调试，作为可选 Windows IDE/PICO 插件宿主；
2. Android licenses 由宿主全局 Android CLI 管理，项目 bootstrap 只校验所需组件；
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
配置说明见 [本机配置指南](../guides/CONFIGURATION.md)，不在文档登记机器路径或网络枚举结果。

## 7. Release 与真机边界

`scripts/build-linux.sh` 当前是已验证的 Debug 总 Gate。Release 仍要求正式
keystore；不得用 debug 签名冒充。Release 构建、安装和真机目视按根
`AGENTS.md` 的用户分工执行，本轮 Linux 构建闭环不自动升级为 Release 或真机
证据。

构建说明统一使用 Linux 入口。真机自动化按 `scripts/AGENTS.md` 中登记的设备
脚本执行。

Debug 的 Host libmpv 由 Gradle 直接调用 `scripts/build-libmpv-android-linux.sh`，复用全局 Meson、autotools/Ninja 与 Android NDK；全局 gperf 存在时直接复用，仅缺失时构建锁定来源的配方工具。目标源码和产物仍留在项目内。Mesa、GPU probes、guest-base 与 PackageService 通过同一 launcher 优先使用全局 Arch 宿主工具；共享的 ARM sysroot/包数据库/缓存独立放在项目内，不污染宿主 pacman。Ubuntu 仍使用固定 Arch 域。Mesa 26.2.2 使用独立版本构建目录，避免旧 Meson 源码路径缓存。

## 8. 缓存与清理

可重建且 gitignored 的主要目录：

- `SpatialStudio/**/build/`、`native/target/`；
- `tools/arch-host/`、`tools/host-proot/`；
- `downloads/` 中的大文件和包缓存；
- `SpatialStudio/app/*-asset/` 的生成资产。

删除这些目录会触发大规模重下载或重编译。清理前必须确认没有 Gradle、Cargo、
pacman 或 Arch PRoot 构建仍在运行；不要使用面向仓库根目录的递归删除命令。

Arch 不再下载第二套宿主 bootstrap；Ubuntu 已初始化的固定构建域不重复获取 bootstrap 归档。已验证的 rootfs 资产与转码统计命中时，不再下载原始 rootfs 源包；资产缺失或损坏时才重新获取并验证源包。全局 Zig 安装完成后可删除项目内归档与暂存目录。目标包安装完成且离线资产通过后，可清理目标包下载缓存和临时编译树；后续重建相应资产时需要重新解包或获取依赖，不删除全局工具和共享缓存。

## 9. 全局工具链主机验证

2026-10-17，Linux x86_64 宿主复用全局 Platform 36、Build Tools 36.1.0、NDK 30.0.16248370、JDK 21、Meson 1.12.1、Ninja 1.13.2，以及用户级 Zig 0.16.0；Rust 1.88.0 和 Cargo 工具进入共享用户目录。该次宿主迁移的验证使用 PICO BOM 6.0.0；后续 6.1.9 升级与旧缓存清理见下节，不混同两轮证据。

- 配置行为回归 21 项通过，覆盖本机配置优先级、NDK 数字版本选择、不完整安装拒绝与字段错误；原有只固定脚本源码/实现布局的 bootstrap 测试已移除。
- 目录、包管理、运行接口与空间窗口模块的 Gradle 编译/测试及模块边界通过；Codec Debug AAR 和使用全局 NDK 的符号剥离实际执行成功。
- Rust 主机 workspace 110 项通过、1 项原有检查保持忽略；包请求、Guest Init 生命周期、PRoot seccomp/namespace/memfd、pidfd 与 renderer sync 主机回归通过。
- Android native-bridge、Guest Init 与 Guest 客户端实际交叉编译通过；native-bridge 为 AArch64，LOAD 对齐均为 0x4000，36 个 Kotlin JNI 方法导出检查通过。隔离 Arch 域显式挂载全局 NDK 后也实际生成 AArch64 Codec 库，临时脚本与输出已清理。
- Mesa 26.2.2 已用全局 GCC 16.2.0、Meson 1.12.1 完整交叉编译并通过 ELF/依赖 Gate，生成资产 SHA-256 为 `afa48def10d086efe736fb4dc3409e45c508a011b43701d896f4a8b193120ec5`。这是本机编译证据，不替换既有真机记录中的资产版本；ARM sysroot 安装日志中的目标 hook 不能在 x86_64 执行，不作为运行时安装验证。
- Host libmpv 已用全局 Meson 1.12.1 与 NDK 复编通过，移除私有 Meson 来源和下载。完整 `bash scripts/build-linux.sh --skip-bootstrap` 返回 `BUILD OK`；最后一轮 Gradle 405 个任务中 19 个执行、386 个命中增量，Debug assemble、各模块测试、模块边界及后置 PRoot/包管理/JNI/资产 Gate 通过。APK 位于 `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。
- 清理原始 rootfs 下载归档后，实际重跑 producer 直接复用固定 SHA-256 校验通过的资产，没有再次下载；已初始化的 Arch 域同样不因清除 bootstrap 归档重复获取。
- 已清理至少 2.5 GiB 的重复宿主环境、源归档、已安装目标包下载缓存与临时验证/编译树；保留项目 keyring/sysroot、有效目标源码归档、APK/交叉产物，以及全局 SDK、Gradle、Rust 和 skill 缓存。Ubuntu 路径保留但本轮无 Ubuntu 运行环境，不宣称已在 Ubuntu 实测。

首次完整构建仍需获取项目专用的 GPU/媒体源码与 ARM 目标依赖；Ubuntu 另需隔离构建域软件包，这些不是第二份 Android/PICO SDK。Maven/Rust 与既有目标资产命中可复用，但不保证首次构建离线；下载中断或慢速源不等于工具链不兼容。本轮已观察到旧路径重复执行宿主升级并在 Arch 历史源超时，已切换为复用现有全局宿主工具，不通过更换 Mesa 版本、关闭签名或隐藏失败规避。本轮未操作设备，不增加真机、头显或 Android Release 验收结论。

## 10. PICO Spatial SDK 6.1.9 升级

2026-10-17，用户明确要求从 6.0.0 升级到 6.1.9。已读取 [PICO OS 6.1 官方索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[官方升级说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_升级-sdk.md)、[6.1.9 更新说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_更新说明.md)及[当前 Maven BOM 元数据](https://artifact.bytedance.com/repository/Volcengine/com/pico/spatial/bom/maven-metadata.xml)；仓库发布列表为 0.12.2、0.13.3、6.0.0、6.1.9，目标版本已确认存在。

- 版本目录 `spatialBom` 与 `versions/manifest.json` 改为 6.1.9；诊断 `PICO_BOM_VERSION` 直接读取版本目录，不再独立硬编码。保留 Kotlin 2.0.0、AGP 8.13.2、全局 NDK/JDK 和 API 36 基线，不修改产品 UI 布局、不新增实验 API。
- 官方指出的变化包括 `SpatialPopup.disableMaterialBackground`、SpatialML 与 Tracking 构造参数。项目现有 Popup 使用命名参数，升级后实际编译通过，无需改动其调用；不使用文档所列被移除的 SpatialML/Tracking 构造函数，也没有 editor-asset 模块，不安装额外 Spatial Tools。
- 先尝试离线构建，明确缺少 sense/tracking 6.1.9 缓存；随后由 Gradle 正常解析补齐缺失依赖，继续复用原有全局制品，Debug assemble、相关模块单元测试及模块边界通过。没有使用 `--refresh-dependencies`、清空共享缓存或复制项目级 SDK。
- 精确删除 8 个 6.0.0 制品版本目录、8 个对应描述符目录和 42 个专属派生转换目录，文件逻辑大小合计 33,806,347 字节（约 32.24 MiB）。删除前后对 6.1.9 的 15 个制品文件计算 SHA-256，内容保持不变；不删除通用 AndroidX/Kotlin 缓存或其它版本。
- 删除旧缓存后，再次使用 `--offline` 执行 Debug assemble、各模块测试、模块边界和 `:app:dependencies --configuration debugRuntimeClasspath`，返回 `BUILD SUCCESSFUL`（406 个任务，5 个执行、401 个命中增量）；依赖报告中 BOM 及其约束的已用组件均解析为 6.1.9，没有回退 6.0.0，底层 Spatial UI 基础依赖保留 SDK POM 选择的独立版本。生成的诊断常量为 6.1.9，最终 Debug APK 的 v2 签名验证通过，36 个 JNI 导出检查通过。APK 仍位于 `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。
- 全局知识库记录仍为 6.1，workspace 为 `6.1/agent-vault/spatial`，不创建项目级 skill 或知识库副本。CLI 0.6.0 的 doctor 已识别项目 SDK 6.1.9 与知识库 6.1，但仍报告 PICO_HOME 未配置、Android SDK 未安装；加载已存在的全局路径后该诊断仍未通过，未执行 setup/自动安装第二份 SDK，未执行依赖该预检的 knowledge pull、MCP 切换或 graph_stats，不把 CLI 状态登记当作 Gradle 工具链失败。
- Editor/Emulator 未被 CLI 检测到，按项目可选工具约定不自动下载安装。`scripts/adb-linux.sh devices -l` 无在线设备；本轮未安装或运行 APK，未验证容器生命周期、Popup 实际画面或 SDK 默认色域变化，未新增真机、头显、应用审核或 Release 验收结论。

2026-10-27，按用户授权通过Ubuntu包管理器补齐bison、m4、autoconf、automake、libtool、flex及python3-venv；Meson升级为用户级1.11.0，满足锁定Fontconfig2.18.2的最低版本，Ninja沿用用户级1.13.0。工具复用全局用户目录，项目源码及交叉产物仍在仓库内；凭据未写入文件。此前缺少bison的构建阻塞已解除，Debug完整原生产物和APK构建通过，342项相关JVM与模块边界通过。默认构建无需额外指定清单或底座参数，固定输入见`AppCenterServer/apps/defaults.json`；这不代表MIGRATION.md全部迁移项目完成。真机空白初始化和实际文件入口见[默认环境验证](device-validation-phase6.md#全新初始化的默认程序验证)。

Windows ADB恢复由`scripts/adb-linux.sh`统一处理：首次冷启动允许8秒，启动、停止与轮询共用12秒截止时间，保持在设备发现15秒预算内。2026-10-29发现旧2秒启动限制造成服务尚未启动完成即被截断；延长启动等待后目标设备恢复枚举，同签Debug部署成功，未改防火墙或本机连接配置。配置回归22项通过，包含真实3秒延迟启动及Linux客户端路由。

## 11. PICO CLI 与插件补充安装

2026-10-30，按用户要求补齐现有 PICO CLI 环境。公开版 CLI 0.6.1、Node.js 24.20.0 和 npm 11.19.0 已存在；`pico-cli update --check --format json` 实时确认最新公开版同为0.6.1，未重装 CLI。安装入口与日常维护统一见[本机配置指南](../guides/CONFIGURATION.md#pico-cli-与-agent-插件)，官方依据为[安装初始化指南](https://developer.picoxr.com/document/pico-cli/quickstart-common/)与[配置说明](https://developer.picoxr.com/document/pico-cli/config/)。官方中文 Spatial llms.txt 已联网读取；中文 CLI 页面未能经网页工具读取，安装语法以本机0.6.1帮助和官方英文资料交叉核对。

执行 `pico-cli plugin install --scope global --agent-tool codex --platform spatial --project . --yes --format json`，安装登记 pico-spatial-agentic-tools 0.6.1 和 pico-general-agentic-tools 0.1.1；返回 SUCCESS、restartRequired=true。安装器生成项目 context 和 AGENTS 引用，本机生成文件加入本地 Git exclude，不提交插件副本。原项目 `.pico-env.json` 只有知识库版本、平台和 workspace 三个字段，且与全局完全一致；备份后移除该旧指针，避免遮蔽全局 Codex 登记，不改变知识库版本或创建项目插件副本。

后置 `pico-cli plugin doctor --scope global --agent-tool codex --platform spatial --format json` 返回 SUCCESS、PLUGIN_HEALTHY，两款插件均与远端版本一致；`pico-cli project context doctor --agent-tool codex --format json` 返回 SUCCESS。根 doctor 在远端目录尚未刷新时一度返回 PLUGIN_UPDATE_UNKNOWN，随后独立插件检查已完成远端比对；这是本地资源与安装登记通过，不代表当前 Codex 会话已重新加载，须完全退出并重开后确认 skills/MCP。

加载 `scripts/lib/linux-common.sh` 后，性能检查实际找到已有 SDK 的 adb，仅缺 Trace Processor。执行 `pico-cli perf doctor install --tool tps` 安装工具默认的 Perfetto v49.0 Trace Processor，随后 `pico-cli perf doctor check` 全部必需依赖通过；未安装第二份 SDK 或 adb，未改设备属性，设备相关可选检查显示未连接。本轮不改变已有专项记录中独立使用的 Perfetto v53.0，也不推导性能或设备 Gate 通过。

知识库6.1图数据和 graphify-vault 0.6.1 已存在，但原环境缺 `mcp`，服务启动实际报 `No module named 'mcp'`。按已安装包的 MCP extra 定义执行 `uv tool install 'graphify-vault[mcp]==0.6.1'`，保留 graphify 版本，补齐 MCP 1.30.0 等依赖。通过 `pico-cli knowledge server` 和直接 graphify 分别完成 MCP initialize、tools/list，均列出 query_graph、graph_stats、switch_workspace；再以已安装插件的 `npx --no-install @picoxr/pico-cli knowledge:server` 入口完成 initialize 和 graph_stats，返回7549节点、128201边、414社区，无协议错误或 isError。探测进程已清理，未调用知识内容查询。实际知识库6.1与项目BOM6.1.9的版本线一致，未更新业务SDK。

根 doctor 仍返回 FAILED：PICO_HOME、Android SDK 为 error，JAVA_HOME 为 warn，knowledge doctor 因前置检查跳过数据验证。已核对全局 PICO 配置和现有 SDK 的 Platform36、Build Tools、NDK clang、JDK 均存在；即使显式加载有效的 PICO_HOME、SDK与JDK，错误不变。直接调用该发行包内置 Primer 0.0.2-alpha.6 的 `env doctor --format json`，实际返回 `messages: ["Unsupported operating system: linux"]`，工具状态字段均为否或空；这是0.6.1内置检查器的Linux支持限制，不能据此把现有SDK认定为未安装，也不能把根doctor写成通过。未执行 doctor --fix、伪造状态或修改上游检查器。

根 doctor 六项概览为 CLI `0.6.1 (public)`、Plugin `pico-spatial-agentic-tools@0.6.1`、SDK `no-project`、PICO development knowledge `6.1`、Emulator/Editor 均未安装；额外 Profiling Tool 为0.2.1。`no-project` 只针对当前仓库根目录，唯一Gradle工程位于 `SpatialStudio/`，其声明仍为6.1.9。Emulator、Editor和Android Studio保持项目可选工具范围；本轮未构建、安装或运行Android APK，无新增真机、头显或Release结论。剩余事项为重启后的Host加载确认，以及上游Linux检查器修复后的根doctor复验。

## 本轮统一配置的主机验证

2026-11-01，统一配置经Gradle任务配置检查通过，实际rootfs producer匹配原镜像摘要并复用本机转码产物；guest-base重新执行完整包事务并成功打包。8项初始化资源回归与6项默认应用回归通过，包含原镜像不匹配拒绝、本机输出与历史不同仍接受、配置版本传入、无冻结底座、仅APK版本变化不重装基础包，以及模拟器接受其它构建的APK、拒绝损坏和错配资源。213项应用供给检查通过（7项跳过）。公开公钥与官方固定commit摘要一致，GPG可解析；曾核对Codex厂商安装器会执行全系统Syu，按固定底座要求不采用，未执行其联网安装。198项TODO及diff空白检查通过。

本地模拟器校验所选APK与本轮生成清单的内部一致性，QEMU工具使用自身固定输入校验。原始官方rootfs严格核对来源摘要，本机转码结果记录实际摘要；预装软件按所选补丁的固定输入和完整归档摘要验证。

## 系统初始化资源与干净目录验证

本节记录此前按本机安装准备资源的验证；当前软件输入已切换为a1固定公开材料，见[新验证](initial-software-freeze-20261102.md)。系统初始化取消本机rootfs压缩产物、guest-base冻结目录、默认初始化快照及共享字体的原开发机固定字节门槛；按用户补充要求，原始rootfs镜像严格匹配统一配置中的来源和摘要。工具链、Gradle、驱动/播放器源码、应用配方与补丁的校验保持；公开应用合集与成员仍核对发布清单的大小/SHA及原签名，设备端复制完整性与包事务校验保持。实际生成的初始化资源摘要仅作记录，不与历史产物比较。

新目录只包含Git源码与本轮修改，不复制既有downloads、tools、rootfs/overlay或默认应用快照；复用全局SDK/NDK/JDK及标准工具缓存，Rust项目产物放在新目录。按bootstrap、正式入口的子模块与usvg准备、rootfs转码、guest-base实际包事务、共享字体及默认应用资源准备的顺序执行。首次实验发现rootfs下载缓存目录未创建，已修正并增加回归；从正式入口运行必须先同步子模块及准备usvg，不把工作区Cargo缺少这些源码误归为镜像校验失败。

4项系统初始化输入回归覆盖首次下载目录创建、转码产物、无冻结底座和共享字体；6项默认应用回归覆盖无快照、变化载荷、自动下载、缺失/非法成员、发布包完整性及Release拒绝testing。213项服务检查通过（7跳过）。干净资源准备已完整通过；使用该批资源的独立Debug从ABSENT/IDLE完整初始化到SUCCEEDED/READY/RUNNING，14项只读文件及包状态检查通过，验证安装已清理。期间修复了0555文件覆盖和旧仓库强制降级依赖两个实际故障，见[真机记录](device-validation-phase6.md#干净目录系统初始化与只读文件覆盖)。最终普通Debug总构建、3项新增依赖JVM与11项提取器Rust检查通过，其它模块与源码安全校验保持。

## 项目产物清空后的构建验证

2026-11-02从空项目工具/目标库、下载与构建目录重新获取rootfs/a1材料，使用空Gradle/Cargo缓存及关闭Gradle构建缓存完成完整Debug重试；首次缺失工具、挂载点和Mesa回归源码入口已修复，项目Zig缓存放在tools/zig-cache-global。最终仅安装，运行交用户测试；范围、结果与四条操作命令见[验证记录](clean-build-install-20261102.md)。