# 构建脚本与编译输入

[工程约定](../README.md) · [模块职责](../../../scripts/AGENTS.md)

## 宿主与入口

从仓库根按[宿主环境](../../../README.zh-CN.md#构建与验证)选择入口。Windows 用 PowerShell，Linux 用 Bash。Docker 模式下 `sbk exec` 在工作区副本执行命令，不回写宿主源码或自动导出 APK；`--local exec` 直接在 Linux 宿主执行，见[全局编译工具链](../../guides/CONFIGURATION.md#全局编译工具链)。

本机差异只写入 Git 忽略的 `spatialstudio.local.toml`，通过 `lib/project_config.py` 读取，不 `source` 配置。不得硬编码机器路径、设备序列号和服务端口。临时验证产物放 `tmp/`。

`bootstrap-linux.sh` 检查已有开发工具链并准备 Rust、Zig。SBK 的 APK 入口是 `scripts/spatial-build.sh`，通过 `scripts/prepare-native.sh` 准备原生编译依赖，日常不运行客体制作流程。

项目 Zig 编译缓存默认放 tools/zig-cache-global，标准 ZIG_GLOBAL_CACHE_DIR 可显式覆盖；清空项目工具目录即可排除旧 Zig 对象，已安装的全局编译器保留。

`config-linux.sh validate|get|path|show` 提供本机 TOML 校验与读取接口，相对路径以仓库根为基准。[配置用例](../../../scripts/test_project_config.py)覆盖示例配置、非法配置、缺项报告和设备连接配置，属于[Debug 综合检查](HOST-TESTS.md#debug-综合检查)。

## 构建域

`run-arch-linux.sh` 供应用配方、客体维护和专项测试使用，默认在非 root 容器中执行。ARM 目标依赖经 `lib/arch-build-common.sh` 处理，不写宿主包状态。

[run-arch-linux.sh](../../../scripts/run-arch-linux.sh) 在 SBK 容器的 `$SBK_WORKSPACE` 内直接执行，不把 `/work` 当作项目根。没有可用的 Docker 配置、已有 `tools/arch-host` 且具备 `bwrap` 时，只有脚本明确列出的 ALPM 或 Linux 宿主编译任务能走隔离的本地工具链。依赖真实容器的包分页检查仍需非 root 容器。设备上的 Linux 会话由 SRT 提供，与上述宿主构建域无关。

Host libmpv 由 Gradle 直接调用 `build-libmpv-android-linux.sh`，复用宿主全局 autotools/Ninja 和 Android NDK，不为这条 Android 交叉编译路径初始化另一份宿主软件包。

项目的 Guest 代码从源码编译。ARM 头文件和链接库使用 [spatial-build.toml](../../../spatial-build.toml) 锁定的[编译输入](../../guides/PATCH-AND-APK-BUILD.md#arm-编译输入)。增加依赖时核对锁定 sysroot，不能仅依据本机安装状态。编译输入与设备安装用的基础镜像、应用合集和环境补丁分别管理。

所有 Cargo 构建固定 `CARGO_TARGET_DIR=<repo>/native/target`。

Android 模块单测走 `testDebugUnitTest`，纯 JVM 模块走 `test`。

`set -o pipefail` 下不要以 `producer | grep -q` 做 ELF Gate，避免 SIGPIPE 假失败。

cargo-ndk 4.x 平台参数是大写 `-P`。

## 源码与上游补丁

`prepare-usvg-linux.sh`：校验 manifest 固定的公开 crate 和补丁 hash，生成共享 SVG 库构建源；Gradle 的原生/Guest Rust 任务和完整构建先执行，直接 Cargo 操作也需先准备。源码修改只放上游补丁，不改注册表缓存。

补丁系列幂等检查由 lib/check-patch-series.py 在项目 tmp 的独立副本逆序验证，处理后续补丁覆盖早期补丁的情况；不在实际工作区反向应用补丁。

`fetch-mesa-source-linux.sh`：从统一版本配置取得固定 Mesa 源码并核对原始摘要，用于源码维护或已授权的源码检查；Guest 驱动和依赖由已发布最终补丁成品提供，普通 APK 构建不重新制作其负载。

Mesa GPU 源码补丁只在 `upstream/patches/mesa/`，新增流程见 `upstream/AGENTS.md`。 `build-mesa-linux.sh` 对锁定 tarball 做 apply 门（含幂等再打）； `scripts/mesa/build-in-wsl.sh` 每次从 tarball 解开后用同一 `lib/apply-patch.sh` 按文件名排序应用。禁止在构建脚本里 sed Mesa 源码，禁止用 grep 补丁正文当“已应用”门。

ICD/EGL JSON 与 `$ORIGIN` RUNPATH 属于安装后 `reshape_mesa_prefix`，不是补丁。

[build-mesa-linux.sh](../../../scripts/build-mesa-linux.sh) 每次显式执行都会进入 Mesa 构建，不以已有 `gpu-mesa.tar.zst` 为跳过条件。更改源码或配方后，按[上游约定](../../../upstream/AGENTS.md)同步来源、补丁系列、成品清单及[驱动版本与供给标记](../runtime/PROVISION.md#gpu-供给)。重编不等于已在目标硬件验证。

build-gpuclients-linux.sh 仅编译并核对原 Vulkan/EGL 两个 GPU 探针，复用 Linux 构建域及 AArch64/动态依赖检查；已退役的渲染对照不再生成或打包。编译不启动 Guest 或执行 GPU 验证。

## 下载清单与负载

下载摘要与适用范围见[制品检查规则](../../guides/ARTIFACT-VALIDATION.md)。应用归档及分卷按服务返回的预期值比较，通用和 Wine 补丁的预期值固定在 APK；不要混用信任来源。

Gradle 资产任务使用固定 rootfs 镜像清单、[通用链](../../../versions/environment-patches.json)和 [Wine 链](../../../versions/wine-patches.json)选中配方的 `artifact.json`，编入链接、版本、大小、摘要及有序分卷元数据。普通 APK 构建不下载 rootfs 或补丁，不执行配方制作，不打包这些运行负载。缺少有效成品清单时停止；制作和上传是独立操作。

`fetch-shared-fonts-linux.sh`：字体制作归显式补丁维护入口，结果随最终补丁成品提供；普通 APK 构建不通过该入口下载补丁制作材料或重复打包字体负载。

空间场景发布后由 `versions/spatial-environments.json` 指定正式附件。APK 只收录目录；设备端与 rootfs、补丁一样使用[私有缓存](../../guides/PATCH-AND-APK-BUILD.md#私有资源缓存)。主机只在显式预置时封装无代码 asset splits；操作见[沉浸场景](../../guides/desktop/SPATIAL-ENVIRONMENTS.md)。

环境补丁制作与 APK 清单装配遵循[补丁制作与APK构建](../../guides/PATCH-AND-APK-BUILD.md)。普通 APK 构建仅做元数据和支持路径静态校验，不下载成品、不运行配方；最终补丁和应用合集的发布、分卷、缓存续传及各卷/整体 SHA-256 按[制品管理](../../guides/GITCODE.md)执行。不得用未实现的工具或清单字段宣称能力完成，实施状态按对应主题记录。

rootfs 及补丁下载由 Host 下载器负责，首次 rootfs 下载独占初始化传输队列，本地解包复制时开始预取补丁，前一包安装与后续下载可并行；Guest 安装保持单 SRT 及串行写入。下载完整并对补丁完成分卷组装和摘要校验后才使用本地 file 仓库，不执行-Sy/-Su/-Syu、远程镜像回退或自动取钥。缺少包、依赖、清单必需文件或后置检查失败即停，不自动回滚或恢复旧环境。

默认应用仓库由 `AppCenterServer/scripts/initial-apps.py`自动从本机已有或公开下载合集生成；不要求历史快照、发布者私钥、既有应用服务或相同底座哈希。旧包原签名仅保留、不验签；按本轮文件生成安装清单，本地 testing 不进入 Android Release。流程见[默认软件供给](../../../AppCenterServer/docs/validation/initial-apps-validation.md)。

## 导出与发布

中国区云构建使用[独立导出](../../guides/VIBELAB.md)。生产输入来自开发提交的干净检出，发布侧不运行开发脚本；工具应用、调试缓存、签名和本机配置不导出。变更模块依赖或生产物时同步 `vibelab/` 的模板、映射和包核对。只有本轮明确要求发布工程构建时执行，不自动送审。

GitCode 固定输入的发布命名、上传、引用和清理统一按[GitCode 制品管理](../../guides/GITCODE.md)执行。
