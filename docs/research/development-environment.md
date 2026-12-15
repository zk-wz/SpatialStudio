# SpatialDesktop 开发环境与缓存管理

> 当前入口见[构建与验证](../../README.md#构建与验证)。本文保留历次开发环境验证记录，旧版实测不代表当前构建要求。

## 初始化构建配置与日常升级

基础rootfs身份统一从[versions/manifest.json](../../versions/manifest.json)读取，固定为20260815及原始归档摘要，APK或补丁升级不改变该初始镜像。APK构建读取国内固定镜像清单和所选补丁成品的发布清单；项目工具链、协议schema、APK版本与环境版本分别管理。rootfsVersion是基础身份，不是下载日期。

APK构建规范读取[补丁选择](../../versions/environment-patches.json)及配方内artifact.json，校验成品直链、日期版本、支持路径、有序分卷与各卷/整体大小和SHA-256，仅生成下载元数据；不下载rootfs或补丁，不执行制作或打包其运行负载。补丁制作方法入Git，成品在GitCode发布，其他开发者可直接复用，不要求制作机中间材料或字节复现。项目自身代码照常编译，构建依赖由工具链独立管理。

基础原始归档大小为829367415字节，SHA-256为42a4eeaa038994ffd31fa173256ef2f0ef511358eeb41b9ea1f8626391b9b319。国内固定镜像必须返回相同字节；终端高级用户自主升级不会改变普通用户首次安装基线。下载成品大小及摘要是传输完整性约束，环境兼容按基础版本、日期环境版本、runtime及真实依赖判断。

Arch ARM公钥是发行版公开的签名验证材料，pacman用它确认软件包由官方构建系统签发；它不是用户凭据，也不要求其它开发者持有原开发机私钥。公钥随Git放在versions/trust/archlinuxarm.gpg，配置记录官方来源commit和摘要；仅在制作初始覆盖包时导入容器内的临时密钥环。上游说明见[包签名](https://archlinuxarm.org/about/package-signing)。

基础镜像出处见[官方页面](https://archlinuxarm.org/about/downloads)。南大、北外、哈工大公开归档均在主机完整核对固定大小和SHA-256；公共latest内容不匹配时继续换源，GitCode中的固定原始归档作为最后保底，下载清单见[versions/rootfs-download.json](../../versions/rootfs-download.json)。大陆无VPN的目标设备网络和运行仍待用户验收，见[交付记录](network-initialization-20261103.md)。

Codex桌面应用的维护目标是当前版本的按需安装脚本，不把应用payload加入基础APK，也不以旧Deb摘要固定当前版本。已核对[厂商官方Arch安装器](https://learn.chatgpt.com/docs/linux/linux-app)会执行全系统Syu，与固定底座要求冲突，因此不采用。现有中心仍使用已发布chatgpt合集；符合固定底座的按需安装脚本、新chatgpt-bin身份及中心接入尚未实现，不能把历史供给称为新策略已经完成。

环境维护按[补丁制作与APK构建](../guides/PATCH-AND-APK-BUILD.md)及[Phase 8](../progress/phases/phase-8.md)推进。最终补丁包含全部执行依赖，由Host下载并校验后本地顺序安装；rootfs下载期间不预取补丁，本地解包及前包安装时可下载后续包。成品发布与APK元数据装配独立，相关代码、清单和运行验收保持各自实际状态。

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

默认由 SpatialBuildKit 在 x86-64 Docker 中管理 Android SDK、JDK、交叉编译器和缓存；PICO Spatial SDK 按项目 BOM 从 Maven 解析。普通 APK 构建使用已发布的 ARM sysroot，不触碰宿主包数据库或密钥环。根文件系统、应用中心供给与 APK 是不同的生产流程。

## 2. 宿主准备

按[本机配置指南](../guides/CONFIGURATION.md)准备 Docker 或自部署工具链。只构建 APK 无需宿主 pacman、PICO 设备或本机配置。设备工具单独初始化。

## 3. 构建入口

```bash
./sbk init
./sbk debug
```

已经准备好 ARM 编译输入时，完整 Debug 检查用 `./sbk exec bash scripts/build-linux.sh --skip-bootstrap`，分页回归可单独运行 `./scripts/test-package-pages-linux.sh`。后者在容器临时目录内生成 libalpm 夹具，以真实非 root 用户验证套接字凭据。

## 4. 项目内目录

`versions/manifest.json`、源码和补丁随 Git 提交。独立应用配方使用非 root Docker 入口，固定容器内仓库路径为 `/work`，生成物写入相应配方的工作区。初始覆盖包制作及使用边界见[补丁指南](../guides/PATCH-AND-APK-BUILD.md#固定基础rootfs)。

## 5. 冻结版本

工具和下载版本以[构建清单](../../versions/manifest.json)、[容器工具链及制品选择](../../spatial-build.toml)为准。Android NDK 使用选定的 side-by-side 安装，Gradle `ndkPath` 与脚本共享同一路径。官方参考：[sdkmanager](https://developer.android.com/tools/sdkmanager)、[安装 NDK](https://developer.android.com/studio/projects/install-ndk)、[Gradle Wrapper](https://docs.gradle.org/current/userguide/gradle_wrapper.html)。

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

Debug 的 Host libmpv 由 Gradle 调用 `scripts/build-libmpv-android-linux.sh`。GPU probes、PackageService 直接使用交叉编译器和独立 ARM sysroot，不触发仓库同步或目标包安装。

## 8. 缓存与清理

可重建且 gitignored 的主要目录：

- `SpatialStudio/**/build/`、`native/target/`；
- `tools/arch-arm-sysroot/`；
- `downloads/` 中的大文件和包缓存；
- `SpatialStudio/app/*-asset/` 的生成资产。

删除这些目录会触发大规模重下载或重编译。清理前必须确认没有构建仍在运行；不要使用面向仓库根目录的递归删除命令，也不要删除共享工具或用户缓存。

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

原始官方rootfs严格核对来源摘要，本机转码结果记录实际摘要；预装软件按所选补丁的固定输入和完整归档摘要验证。

## 系统初始化资源与干净目录验证

本节记录此前按本机安装准备资源的验证；当前软件输入已切换为a1固定公开材料，见[新验证](initial-software-inputs.md)。系统初始化取消本机rootfs压缩产物、guest-base冻结目录、默认初始化快照及共享字体的原开发机固定字节门槛；按用户补充要求，原始rootfs镜像严格匹配统一配置中的来源和摘要。工具链、Gradle、驱动/播放器源码、应用配方与补丁的校验保持；公开应用合集与成员仍核对发布清单的大小/SHA及原签名，设备端复制完整性与包事务校验保持。实际生成的初始化资源摘要仅作记录，不与历史产物比较。

新目录只包含Git源码与本轮修改，不复制既有downloads、tools、rootfs/overlay或默认应用快照；复用全局SDK/NDK/JDK及标准工具缓存，Rust项目产物放在新目录。按bootstrap、正式入口的子模块与usvg准备、rootfs转码、guest-base实际包事务、共享字体及默认应用资源准备的顺序执行。首次实验发现rootfs下载缓存目录未创建，已修正并增加回归；从正式入口运行必须先同步子模块及准备usvg，不把工作区Cargo缺少这些源码误归为镜像校验失败。

4项系统初始化输入回归覆盖首次下载目录创建、转码产物、无冻结底座和共享字体；6项默认应用回归覆盖无快照、变化载荷、自动下载、缺失/非法成员、发布包完整性及Release拒绝testing。213项服务检查通过（7跳过）。干净资源准备已完整通过；使用该批资源的独立Debug从ABSENT/IDLE完整初始化到SUCCEEDED/READY/RUNNING，14项只读文件及包状态检查通过，验证安装已清理。期间修复了0555文件覆盖和旧仓库强制降级依赖两个实际故障，见[真机记录](device-validation-phase6.md#干净目录系统初始化与只读文件覆盖)。最终普通Debug总构建、3项新增依赖JVM与11项提取器Rust检查通过，其它模块与源码安全校验保持。

## 项目产物清空后的构建验证

2026-11-02从空项目工具/目标库、下载与构建目录重新获取rootfs/a1材料，使用空Gradle/Cargo缓存及关闭Gradle构建缓存完成完整Debug重试；首次缺失工具、挂载点和Mesa回归源码入口已修复，项目Zig缓存放在tools/zig-cache-global。最终仅安装，运行交用户测试；范围、结果与四条操作命令见[验证记录](clean-build-install-20261102.md)。
