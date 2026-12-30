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
| [test-package-pages-linux.sh](../../../scripts/test-package-pages-linux.sh) | Rust 包服务的事务身份、请求帧及预算、分页、锁、排除策略、真实 libalpm 安装、故障恢复与取消。 | 私有数据库、临时根目录和离线小包；不操作头显软件包。 |

包服务脚本通过 SBK 进入非 root 的 Arch 容器，在构建环境内可直接运行。使用[请求语料](../../../scripts/test_package_requests.py)、[数据生成与独立核对](../../../scripts/test_package_pages.py)、容器的 libalpm、libarchive 和只读数据库副本。串行运行涉及进程级锁和工作目录的场景；不修改系统 pacman 数据库，不模拟头显会话。

列表、搜索、详情和计划需要核对完整条目、游标、快照、边界字节及失败后的状态。空计划不能制造写入；旧页、已变更的计划或坏输入不能变成可提交结果。外部锁要保留，未读取回复的对端不能永久占锁。以本次生成的报告和完成标志判断结果，不能只看外层进程退出码。字段和恢复语义见 [PackageService v5](../../../protocol/package-schema/v5.md)。

## 图形与文件关联

- [test_mesa_kgsl_poll.py](../../../scripts/test_mesa_kgsl_poll.py) 编译锁定来源及补丁中的等待逻辑，用可控时钟和 ioctl 检查超时、回绕、重试及无限等待。不能据此宣称目标内核支持某个 ioctl，或 Vulkan 帧同步、延迟和功耗已达标。
- [build-file-associations-linux.sh](../../../scripts/build-file-associations-linux.sh) 面向 ARM sysroot 的 GLib/GIO 编译文件关联进程。[test-file-associations.py](../../../scripts/test-file-associations.py) 是独立的宿主检查，覆盖默认关联读回、监视刷新、缓存查询、对端身份和断连退出；不属于上述综合脚本的默认步骤。

设备操作见[设备与安装](DEVICE.md)和[专项探针](PROBES.md)。真机证据按[固件与应用版本](../../evidence/README.md)区分，不用宿主耗时推断设备表现。
