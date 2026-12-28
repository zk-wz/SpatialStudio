# 主机检查与证据范围

[工程约定](../README.md) · [脚本职责](../../../scripts/AGENTS.md) · [按改动选择检查](../../guides/DEVELOPMENT.md)

日常生成 APK 和检查模块关系按[构建与验证](../../../README.zh-CN.md#构建与验证)执行。本页的脚本会实际运行测试，不是安装前的默认步骤。下列命令均以仓库根为起点，Agent 执行另受[测试授权](../../../AGENTS.md#testing-and-installation)约束。

## Debug 综合检查

[`scripts/build-linux.sh`](../../../scripts/build-linux.sh) 在 Linux 开发环境准备工具和输入，运行配置、安装、补丁、测试素材、媒体及包服务等主机检查。`--skip-bootstrap` 只省略工具引导，不跳过后续准备、编译或测试。

- Rust 部分运行锁定的工作区测试，排除依赖 Android 或目标运行环境的 `wayland-core`、`host-renderer`、`native-bridge`、`guest-shm-client`、`guest-window-probe`。不能将这些排除项算作已测。
- Gradle 执行 `assembleDebug`、`testDebugUnitTest`、`checkModuleBoundaries` 和脚本指定的 JVM 模块测试。组装后继续检查包服务分页和 Mesa 等待逻辑，并核对原生库 LOAD 对齐 `0x4000`、APK 的 `arm64-v8a` 范围与[环境负载](../../../scripts/verify-apk-environment.py)。
- 主机检查不启动 Android 应用，不代表头显上的 SRT、图形或安装事务已经验收。普通 `./sbk debug checkModuleBoundaries` 也不等于运行了这个综合脚本。

## 进程与包服务

| 入口 | 检查对象 | 证据边界 |
| --- | --- | --- |
| [test-guest-init-linux.sh](../../../scripts/test-guest-init-linux.sh) | Rust、Zig 为当前宿主架构构建静态 `guest-init`，通过实际 socket 检查失联、子树排空、普通命令共存、错误帧和 subreaper 拒绝。 | 不执行 Guest 包安装，不代表 Android 进程回收。 |
| [test-package-identity-linux.sh](../../../scripts/test-package-identity-linux.sh) | Zig 编译包事务身份用例，覆盖短读、中断、随机源失败与连续生成。 | 不读写已安装应用。 |
| [test-package-requests-linux.sh](../../../scripts/test-package-requests-linux.sh) | 帧边界、输入预算、字段类型与请求语料，包含 C 和 Python 侧的解析对照。 | 请求解析与事务提交分开验收。 |
| [test-package-pages-linux.sh](../../../scripts/test-package-pages-linux.sh) | 容器内用真实 libalpm、libarchive 和生产 C 路径检查分页、计划、数据库状态、锁、损坏元数据与请求分发。 | 使用隔离的数据库和测试文件，不是实际 ARM 包安装。 |

分页脚本通过 [run-arch-linux.sh](../../../scripts/run-arch-linux.sh) 进入非 root 的 Arch 构建容器。已位于 SBK 的 `$SBK_WORKSPACE` 时直接运行。[容器入口](../../../scripts/guest-base/test-package-pages-in-wsl.sh)在容器临时目录中调用 [prepare 和 verify](../../../scripts/test_package_pages.py)，使用容器的编译器、库与数据库样本。它不修改宿主 pacman 数据库，也不模拟设备的 Linux 会话。

列表、搜索、详情和计划需要核对完整条目、游标、快照、边界字节及失败后的状态。空计划不能制造写入；旧页、已变更的计划或坏输入不能变成可提交结果。外部锁要保留，未读取回复的对端不能永久占锁。以本次生成的报告和完成标志判断结果，不能只看外层进程退出码。字段和恢复语义见 [PackageService v5](../../../protocol/package-schema/v5.md)。

## 图形与文件关联

- [test_mesa_kgsl_poll.py](../../../scripts/test_mesa_kgsl_poll.py) 编译锁定来源及补丁中的等待逻辑，用可控时钟和 ioctl 检查超时、回绕、重试及无限等待。不能据此宣称目标内核支持某个 ioctl，或 Vulkan 帧同步、延迟和功耗已达标。
- [build-file-associations-linux.sh](../../../scripts/build-file-associations-linux.sh) 面向 ARM sysroot 的 GLib/GIO 编译文件关联进程。[test-file-associations.py](../../../scripts/test-file-associations.py) 是独立的宿主检查，覆盖默认关联读回、监视刷新、缓存查询、对端身份和断连退出；不属于上述综合脚本的默认步骤。

设备操作见[设备与安装](DEVICE.md)和[专项探针](PROBES.md)。真机证据按[固件与应用版本](../../evidence/README.md)区分，不用宿主耗时推断设备表现。
