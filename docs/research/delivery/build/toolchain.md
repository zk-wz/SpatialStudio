# 构建工具链与初始化配置

[开发环境与缓存管理](README.md)

> 当前入口见[构建与验证](../../../../README.zh-CN.md#构建与验证)。本文保留历次开发环境验证记录，旧版实测不代表当前构建要求。

## 初始化构建配置与日常升级

基础rootfs身份统一从[versions/manifest.json](../../../../versions/manifest.json)读取，固定为20260815及原始归档摘要，APK或补丁升级不改变该初始镜像。APK构建读取国内固定镜像清单和所选补丁成品的发布清单；项目工具链、协议schema、APK版本与环境版本分别管理。rootfsVersion是基础身份，不是下载日期。

APK构建规范读取[补丁选择](../../../../versions/environment-patches.json)及配方内artifact.json，校验成品直链、日期版本、支持路径、有序分卷与各卷/整体大小和SHA-256，仅生成下载元数据；不下载rootfs或补丁，不执行制作或打包其运行负载。补丁制作方法入Git，成品在GitCode发布，其他开发者可直接复用，不要求制作机中间材料或字节复现。项目自身代码照常编译，构建依赖由工具链独立管理。

基础原始归档大小为829367415字节，SHA-256为42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319。国内固定镜像必须返回相同字节；终端高级用户自主升级不会改变普通用户首次安装基线。下载成品大小及摘要是传输完整性约束，环境兼容按基础版本、日期环境版本、runtime及真实依赖判断。

Arch ARM公钥是发行版公开的签名验证材料，pacman用它确认软件包由官方构建系统签发；它不是用户凭据，也不要求其它开发者持有原开发机私钥。公钥随Git放在versions/trust/archlinuxarm.gpg，配置记录官方来源commit和摘要；仅在制作初始覆盖包时导入容器内的临时密钥环。上游说明见[包签名](https://archlinuxarm.org/about/package-signing)。

基础镜像出处见[官方页面](https://archlinuxarm.org/about/downloads)。南大、北外、哈工大公开归档均在主机完整核对固定大小和SHA-256；公共latest内容不匹配时继续换源，GitCode中的固定原始归档作为最后保底，下载清单见[versions/rootfs-download.json](../../../../versions/rootfs-download.json)。大陆无VPN的目标设备网络和运行仍待用户验收，见[交付记录](../network-initialization-20261103.md)。

Codex桌面应用的维护目标是当前版本的按需安装脚本，不把应用payload加入基础APK，也不以旧Deb摘要固定当前版本。已核对[厂商官方Arch安装器](https://learn.chatgpt.com/docs/linux/linux-app)会执行全系统Syu，与固定底座要求冲突，因此不采用。现有中心仍使用已发布chatgpt合集；符合固定底座的按需安装脚本、新chatgpt-bin身份及中心接入尚未实现，不能把历史供给称为新策略已经完成。

环境维护按[补丁制作与APK构建](../../../guides/PATCH-AND-APK-BUILD.md)及[环境升级记录](../../../work/release.md#覆盖安装wine-与制品检查)推进。最终补丁包含全部执行依赖，由Host下载并校验后本地顺序安装；rootfs下载期间不预取补丁，本地解包及前包安装时可下载后续包。成品发布与APK元数据装配独立，相关代码、清单和运行验收保持各自实际状态。

环境版本文件为/etc/spatialdesktop/.environment-version，内容为固定中英文声明和YYMMDD或YYMMDD-N日期版本；比较按日期及同日附号处理。构造、配置和版本记录约定见[补丁构造与APK构建](../../../guides/PATCH-AND-APK-BUILD.md)，设备更新职责及实施范围见[环境升级记录](../../../work/release.md#覆盖安装wine-与制品检查)。


## 当前修改整理的主机验证

2026-10-31，按默认清单1.0.56、冻结底座和PICO SDK6.1.9检查当前修改，仅执行主机构建与测试，未安装APK、启动设备服务或新增窗口。Debug APK与Debug设备测试APK构建、726项JVM、模块边界、38个JNI导出、AArch64/16KiB ELF、APK单ABI与关键资产检查通过；设备测试APK只编译打包，未运行。

统一构建入口的原生段通过Rust格式检查、148项Rust测试（另1项忽略）、PRoot保护回归、guest-init生命周期、窗口关闭、剪贴板/PRIMARY及渲染同步检查。首次Gradle生成Debug资源因本机开发CA文件缺失停止；从既有Debug生成资源恢复同一公开CA后，单独完成Gradle和后置检查，没有重建信任、变更本机配置或换装设备。TLS私钥仍缺失，文件服务重新启动前须按[本地供给准备](../../../../AppCenterServer/docs/local-testing.md)恢复匹配私钥；本次未启动或重配服务。

应用供给200项测试无失败（7项跳过），默认软件资产4项、脚本54项、公共脚本辅助30项和GPU重放控制3项通过；实际libalpm分页、事务及元数据检查通过。26个已登记上游补丁的SHA-256一致，libandroid-shmem工作区精确等于已有0001补丁，不创建子模块提交。191项TODO、改动文档本地链接和Python/JSON/Bash语法检查通过。

GPU trace/replay原构建脚本仍引用迁移前的`/opt/sd-arm-sysroot`，按正式入口无法链接；现从`REPO_DIR`或CMake工具链所在目录定位`tools/arch-arm-sysroot`。replay使用`cmake --fresh`重新解析依赖位置，清除旧位置的查找缓存并复用编译产物；GPU trace的ARM64与主机编译、返回值透传、私有输出及轮转检查通过。GPU replay显式层及replay/info/convert四项ARM64产物完整构建通过；未做设备捕获、GPU重放或应用故障复验，不改变既有GPU_NO_RETIRE结论。

主机检查分段完成，不把首次中断的整条构建命令标为一次成功，也不补写真机、头显、应用审核或Android Release通过。翻译连续缩放终版的部署与原故障复验仍按[对应记录](../../../evidence/translation/buttons.md#翻译面板样式与缩放修订)保持开放。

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

Debug编译、529项JVM、模块边界及原生/资产后置检查通过，真机覆盖安装和实际验证范围见[合并版验证](../../../evidence/distribution/build.md#合并版debug构建与真机覆盖安装)。

## 1. 工具与缓存边界

默认由 SpatialBuildKit 在 x86-64 Docker 中管理 Android SDK、JDK、交叉编译器和缓存；PICO Spatial SDK 按项目 BOM 从 Maven 解析。普通 APK 构建使用已发布的 ARM sysroot，不触碰宿主包数据库或密钥环。根文件系统、应用中心供给与 APK 是不同的生产流程。

## 2. 宿主准备

按[本机配置指南](../../../guides/CONFIGURATION.md)准备 Docker 或自部署工具链。只构建 APK 无需宿主 pacman、PICO 设备或本机配置。设备工具单独初始化。

## 3. 构建入口

```bash
./sbk init
./sbk debug
```

已经准备好 ARM 编译输入时，完整 Debug 检查用 `./sbk exec bash scripts/build-linux.sh --skip-bootstrap`，包服务回归可单独运行 `./sbk exec bash scripts/test-package-pages-linux.sh`。后者在容器临时目录内生成 libalpm 夹具，以真实非 root 用户验证套接字凭据。

## 4. 项目内目录

`versions/manifest.json`、源码和补丁随 Git 提交。独立应用配方使用非 root Docker 入口，固定容器内仓库路径为 `/work`，生成物写入相应配方的工作区。初始覆盖包制作及使用边界见[补丁指南](../../../guides/PATCH-AND-APK-BUILD.md#固定基础rootfs)。

## 5. 冻结版本

工具和下载版本以[构建清单](../../../../versions/manifest.json)、[容器工具链及制品选择](../../../../spatial-build.toml)为准。Android NDK 使用选定的 side-by-side 安装，Gradle `ndkPath` 与脚本共享同一路径。官方参考：[sdkmanager](https://developer.android.com/tools/sdkmanager)、[安装 NDK](https://developer.android.com/studio/projects/install-ndk)、[Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)。

初始桌面软件从本机已有合集或公开下载自动准备，包含Firefox、imv及Mousepad，文件管理器与播放器由APK内置。构建不要求历史rootfs、guest-base或默认应用快照；Guest内真实包事务及GPU供给完成后才报告准备成功。已有环境保留个人资料和后续主动卸载选择，见[默认软件供给](../../../../AppCenterServer/docs/validation/initial-apps-validation.md)。

## 6. IDE 与真机工具

历史工具分工如下。当前设备接入方式见 [ADB 连接](../../../guides/CONFIGURATION.md#adb-连接)。

1. Android Studio 2025.1.x + PICO Spatial Plugin 的代码提示和可视化调试，作为可选 Windows IDE/PICO 插件宿主；
2. Android licenses 由宿主全局 Android CLI 管理，项目 bootstrap 只校验所需组件；
3. 真机 install/smoke/bench 从 WSL 发起，使用仓库内 Bash/Python 入口和 Linux adb 客户端。ADB 模式、路径、host/port 与设备序列号统一读取根目录 `spatialstudio.local.toml`；`windows` 模式可自动解析 WSL 默认路由并启动 USB daemon，`local` 模式则直接连接 WSL/Linux server。所有 Python 设备入口也统一经过 该包装器。

WSL NAT 访问 Windows 服务不能使用 `127.0.0.1`。ADB server 默认只监听 Windows loopback，因此包装器会把不可达的旧 server 重启为 NAT 可达监听，然后由 Linux adb 以配置的 host/port 访问。`adb.server_host="auto"` 时，当前环境实际解析为 默认路由对应的 Windows 地址；该地址随 WSL 网络变化，不能硬编码。

Windows 防火墙仅放行本机配置中的 adb 程序/端口，来源限定当前 WSL NAT 子网。 配置说明见 [本机配置指南](../../../guides/CONFIGURATION.md)，不在文档登记机器路径或网络枚举结果。

## 7. Release 与真机边界

`scripts/build-linux.sh` 当前是已验证的 Debug 总 Gate。Release 仍要求正式 keystore；不得用 debug 签名冒充。Release 构建、安装和真机目视按根 `AGENTS.md` 的用户分工执行，本轮 Linux 构建闭环不自动升级为 Release 或真机 证据。

构建说明统一使用 Linux 入口。真机自动化按 `scripts/AGENTS.md` 中登记的设备 脚本执行。

Debug 的 Host libmpv 由 Gradle 调用 `scripts/build-libmpv-android-linux.sh`。GPU probes、PackageService 直接使用交叉编译器和独立 ARM sysroot，不触发仓库同步或目标包安装。

## 8. 缓存与清理

可重建且 gitignored 的主要目录：

- `SpatialStudio/**/build/`、`native/target/`；
- `tools/arch-arm-sysroot/`；
- `downloads/` 中的大文件和包缓存；
- `SpatialStudio/app/*-asset/` 的生成资产。

删除这些目录会触发大规模重下载或重编译。清理前必须确认没有构建仍在运行；不要使用面向仓库根目录的递归删除命令，也不要删除共享工具或用户缓存。
