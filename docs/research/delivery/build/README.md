# 开发环境与缓存管理

[构建、安装与分发](../README.md) · [构建工具链与初始化配置](toolchain.md)

以下为 SpatialDesktop 历史验证记录，保留当时的工具名称和验证范围。当前开发入口见[构建与验证](../../../../README.zh-CN.md#构建与验证)，缓存与设备操作遵循[工作区规范](../../../maintenance/WORKSPACE.md)。

- [初始化构建配置与日常升级](toolchain.md#初始化构建配置与日常升级)
- [Ubuntu 合并版构建兼容验证](toolchain.md#ubuntu合并版构建兼容验证)
- [IDE 与真机工具](toolchain.md#6-ide-与真机工具)
- [缓存与清理](toolchain.md#8-缓存与清理)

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

2026-10-27，按用户授权通过Ubuntu包管理器补齐bison、m4、autoconf、automake、libtool、flex及python3-venv；Meson升级为用户级1.11.0，满足锁定Fontconfig2.18.2的最低版本，Ninja沿用用户级1.13.0。工具复用全局用户目录，项目源码及交叉产物仍在仓库内；凭据未写入文件。此前缺少bison的构建阻塞已解除，Debug完整原生产物和APK构建通过，342项相关JVM与模块边界通过。默认构建无需额外指定清单或底座参数，固定输入见`AppCenterServer/apps/defaults.json`；这不代表MIGRATION.md全部迁移项目完成。真机空白初始化和实际文件入口见[默认环境验证](../../../evidence/distribution/startup.md#全新初始化的默认程序验证)。

Windows ADB恢复由`scripts/adb-linux.sh`统一处理：首次冷启动允许8秒，启动、停止与轮询共用12秒截止时间，保持在设备发现15秒预算内。2026-10-29发现旧2秒启动限制造成服务尚未启动完成即被截断；延长启动等待后目标设备恢复枚举，同签Debug部署成功，未改防火墙或本机连接配置。配置回归22项通过，包含真实3秒延迟启动及Linux客户端路由。

## 11. PICO CLI 与插件补充安装

2026-10-30，按用户要求补齐现有 PICO CLI 环境。公开版 CLI 0.6.1、Node.js 24.20.0 和 npm 11.19.0 已存在；`pico-cli update --check --format json` 实时确认最新公开版同为0.6.1，未重装 CLI。安装入口与日常维护统一见[本机配置指南](../../../guides/CONFIGURATION.md#pico-cli-与-agent-插件)，官方依据为[安装初始化指南](https://developer.picoxr.com/document/pico-cli/quickstart-common/)与[配置说明](https://developer.picoxr.com/document/pico-cli/config/)。官方中文 Spatial llms.txt 已联网读取；中文 CLI 页面未能经网页工具读取，安装语法以本机0.6.1帮助和官方英文资料交叉核对。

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

本节记录此前按本机安装准备资源的验证；当前软件输入已切换为a1固定公开材料，见[新验证](../initial-software-inputs.md)。系统初始化取消本机rootfs压缩产物、guest-base冻结目录、默认初始化快照及共享字体的原开发机固定字节门槛；按用户补充要求，原始rootfs镜像严格匹配统一配置中的来源和摘要。工具链、Gradle、驱动/播放器源码、应用配方与补丁的校验保持；公开应用合集与成员仍核对发布清单的大小/SHA及原签名，设备端复制完整性与包事务校验保持。实际生成的初始化资源摘要仅作记录，不与历史产物比较。

新目录只包含Git源码与本轮修改，不复制既有downloads、tools、rootfs/overlay或默认应用快照；复用全局SDK/NDK/JDK及标准工具缓存，Rust项目产物放在新目录。按bootstrap、正式入口的子模块与usvg准备、rootfs转码、guest-base实际包事务、共享字体及默认应用资源准备的顺序执行。首次实验发现rootfs下载缓存目录未创建，已修正并增加回归；从正式入口运行必须先同步子模块及准备usvg，不把工作区Cargo缺少这些源码误归为镜像校验失败。

4项系统初始化输入回归覆盖首次下载目录创建、转码产物、无冻结底座和共享字体；6项默认应用回归覆盖无快照、变化载荷、自动下载、缺失/非法成员、发布包完整性及Release拒绝testing。213项服务检查通过（7跳过）。干净资源准备已完整通过；使用该批资源的独立Debug从ABSENT/IDLE完整初始化到SUCCEEDED/READY/RUNNING，14项只读文件及包状态检查通过，验证安装已清理。期间修复了0555文件覆盖和旧仓库强制降级依赖两个实际故障，见[真机记录](../../../evidence/distribution/startup.md#干净目录系统初始化与只读文件覆盖)。最终普通Debug总构建、3项新增依赖JVM与11项提取器Rust检查通过，其它模块与源码安全校验保持。

## 项目产物清空后的构建验证

2026-11-02从空项目工具/目标库、下载与构建目录重新获取rootfs/a1材料，使用空Gradle/Cargo缓存及关闭Gradle构建缓存完成完整Debug重试；首次缺失工具、挂载点和Mesa回归源码入口已修复，项目Zig缓存放在tools/zig-cache-global。最终仅安装，运行交用户测试；范围、结果与四条操作命令见[验证记录](../clean-build-install-20261102.md)。
