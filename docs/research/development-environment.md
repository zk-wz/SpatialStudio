# SpatialDesktop 开发环境与缓存管理

> 当前约定：2026-10-17。WSL2/Linux Bash 使用全局宿主工具和共享用户缓存；产品源码、项目专用构建域、下载及产物留在仓库内。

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

SDK/NDK/JDK/Gradle 路径解析与本机覆盖方法统一见[本机配置指南](../../CONFIGURATION.md#全局编译工具链)。初始化会生成被忽略的 `SpatialStudio/local.properties`，不把机器路径提交到 Git。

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

固定源码、补丁与缺省安装工具的 URL/SHA-256 以 `versions/manifest.json` 和 bootstrap 常量为准。Android NDK 使用所选全局 side-by-side 安装，Gradle `ndkPath` 与脚本共享同一路径，不自动拉取旧 NDK。官方参考：
[sdkmanager](https://developer.android.com/tools/sdkmanager)、
[安装 NDK](https://developer.android.com/studio/projects/install-ndk)、
[Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)。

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
配置说明见 [本机配置指南](../../CONFIGURATION.md)，不在文档登记机器路径或网络枚举结果。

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
