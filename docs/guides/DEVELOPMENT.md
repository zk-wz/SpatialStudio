# 从第一次构建到验证改动

[构建 Debug APK](../../README.zh-CN.md#首次配置) · [本机配置](CONFIGURATION.md) · [代码地图](../design/ARCHITECTURE.md) · [设备操作](desktop/DEVICE-APPS.md)

## 先分清要改的产物

工作台界面、服务和运行时随 Android 应用构建。应用中心目录、单款软件合集和 Linux 环境补丁是另外几条分发路径。改变窗口按钮不需要制作环境补丁；修改应用配方也不会使头显自动收到新的安装内容。

| 变更 | 去哪里看 | 不必做什么 |
| --- | --- | --- |
| Kotlin、Rust、C 或着色器 | [模块依赖](../../SpatialStudio/gradle/modules.properties)、[工程约定](../engineering/README.md) | 不必制作完整 Linux 系统 |
| 应用入口、图标、版本或启动适配 | [配方与客户端版本](../../AppCenterServer/apps/README.md)、[本地联调](APP-CENTER.md) | 不用改公共运行时来识别某个应用名 |
| 新增 Guest 头文件或库 | [锁定的 ARM 编译输入](PATCH-AND-APK-BUILD.md#arm-编译输入) | 本机能编译不表示 CI 的 sysroot 有这些文件 |
| 环境首次安装与升级 | [补丁制作和安装](PATCH-AND-APK-BUILD.md)、[旧客户端](GITCODE.md#保护旧客户端) | 不替换已发布的基础镜像或原附件 |
| 文档与已有任务 | [文档地图](../README.md)、[清单格式](../progress/todo-format.md) | 纯文档改动不需要 APK 或头显 |

## 选一条最短验证路径

从仓库根按[构建与验证](../../README.zh-CN.md#构建与验证)选定宿主。下文用 Linux + Docker 举例；Windows + Docker 把 `./sbk` 换成 `python sbk`，Linux 原生在子命令前加 `--local`。`exec` 中的 Bash 命令在所选构建环境执行。完全不用 SBK 时按[原生脚本构建](CONFIGURATION.md#原生脚本构建)自行准备输入，并用 `--apk` 指向本次 Gradle 产物。

### 窗口与桌面

```bash
./sbk debug :spatial-window-host:testDebugUnitTest --tests '*ShellDesktopControllerTest'
```

去掉 `--tests` 和模式可运行该模块的 Debug 单测。纯 JVM 模块改用 `:模块名:test`。界面命中和佩戴体验还要在目标设备上观察。

### 合成器、事件与停止顺序

```bash
./sbk exec bash -c 'cd native && cargo test --locked -p compositor-tests'
./sbk exec bash -c 'cd native && cargo fmt --all --check'
```

前者覆盖剪贴板、选区、关窗、停机和渲染同步等策略；后者单独检查排版。两者不需要头显。

### 会话与跨模块检查

```bash
./sbk debug :runtime-lab:assembleDebug
./sbk exec bash scripts/build-linux.sh --skip-bootstrap
```

第一条只组装独立运行时实验包。第二条是包含主机测试的完整 Debug 检查。两者首次需要从锁定的 ARM 底包提取测试程序或发行版私有库。日常 `debug` 和独立源码交付不走实验包路径。`exec` 在构建环境内运行，不表示已导出新的宿主 APK。

### 设备上的画面与生命周期

先按 [Debug 真机](../../README.zh-CN.md#debug-真机)安装并完成环境准备。只读检查 APK、环境和 GPU 供给，不打开测试窗口：

```bash
python3 scripts/smoke_device.py --full
```

在共享空间检查同一客户端的两个 Vulkan 窗口，会实际创建和关闭窗口：

```bash
python3 scripts/window_lifecycle_gate.py --probe dual --cycles 3
```

看本轮首帧就绪、正常关闭和进程退出。`shm` 使用棋盘画面，`vk`、`egl` 各测一扇窗。文件描述符数量只用于对照，不能替代画面检查。沉浸空间、弹窗、输入和帧耗时需分别验证。设备上的具体约束见[检查范围](../engineering/scripts/DEVICE.md)。

视频可按目的选择 `scripts/test-media-player-linux.sh`（实际播放器）或 `scripts/test-background-video-linux.sh`（离屏解码）。默认构建并覆盖安装 Debug，签名冲突会停止。只准备样本用 `--validate-only`，复用本地 APK 用 `--skip-build`，直接检查已安装版本用 `--skip-install`。

## 提交前后

更新已有任务后在仓库根运行 `python3 scripts/check_todos.py`。提交说明区分编译通过、安装完成、实际操作结果和仍未覆盖的情况。图形问题请说明设备固件、应用版本、空间形态、操作和预期，去掉日志中的个人内容。

推送后的 [Android 工作流](VIBELAB.md#github-actions)按提交选用或重建组件。新增生成输入要同步 [SBK 生产输入](../../spatial-build.toml)、快照映射和验包清单。CI 可重建组件，但不会重制 ARM sysroot。只构建正式 Android 版本可使用 `./sbk --local release --tag <组件标签>`；独立源码、签名和验包另见 [VibeLab](VIBELAB.md)。构建成功不等于已发布应用、目录或附件。
