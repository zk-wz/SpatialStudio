# 空间工作台 · SpatialStudio

[English](README.md) · **简体中文**

**让 Linux 桌面应用直接跑在 PICO 头显上。** 正前方写代码，转头查资料，手边留一个终端。程序在头显里运行，文件也在本机，不必再开一台电脑串流桌面。

[官方网站](https://spatialstudio.v50to.cc) · [视频演示](https://www.bilibili.com/video/BV1g2UfzdEeZ) · [系统架构](#系统架构) · [上手指南](#上手指南) · [设计哲学（英文）](PHILOSOPHY.md)

![空间工作台：在 PICO 头显中并排使用多个 Linux 桌面应用](docs/images/studio.jpg)

## 把打开的窗口一起带走

第一次打开工作台，按引导创建 Linux 用户，同时下载运行环境。准备好后，可以从首页打开文件管理器和终端，用 Firefox 查资料、用 Mousepad 编辑文件，也可以到「应用中心」安装更多软件。首次下载需要联网，个人目录留在头显里。

在**共享空间**里，Linux 窗口可以和其他 PICO 应用并排摆放。想换个环境，点首页右侧的插画，带着打开的窗口进入**沉浸空间**。退出时再选要带回的窗口。编辑器里的工程还开着，不必重新找刚才读到的那一行。

![弧形穹幕将编辑器、终端、文件和浏览器排在视野前方](docs/images/canopy.jpg)

### 按手头的工作排窗口

从导航球打开「空间管理」，可以在三种布局之间切换，不用重启应用。

- **自由多窗**：抓住标题移动窗口，拖动边角调整大小。把参考图拉近一点，编辑器留在原处。
- **弧形穹幕**：让一组窗口沿弧面展开。写代码和查资料各用一张桌面，按 `Ctrl + Alt + ← / →` 切换。
- **无限多轨**：窗口排成上、中、下三条轨道。按住同样的组合键，左右切换同一轨道的窗口，上下切换轨道。

Mac 键盘用 `Control + Option` 代替 `Ctrl + Alt`。如果程序收进了系统托盘，可以从「窗口 → 后台应用」找回。

### 换个房间，也能看见自己的键盘

| 布置工作环境 | 让现实中的桌面露出来 |
| --- | --- |
| ![应用窗口和虚拟书桌一起放在沉浸场景里](docs/images/environment.jpg) | ![透视开口露出真实的桌面和键盘，上方保留应用窗口](docs/images/passthrough.jpg) |
| 从「环境」里选一个场景，放张桌子，摆上时钟，或在手边留一张便签。 | 打开「透视窗口」，沿现实中的键盘或桌沿画一个开口。只露出需要的区域，不用退出当前场景。 |

继续阅读[使用指南](docs/guides/desktop/README.md)：[键盘与中文输入](docs/guides/desktop/SHARED-SPACE-KEYBOARD.md)、[截图与空间贴图](docs/guides/desktop/DEVICE-APPS.md#截图编辑与空间贴图)、[翻译](docs/guides/desktop/SPATIAL-SHELL.md#翻译工具)、[环境存档](docs/guides/desktop/SPATIAL-ENVIRONMENTS.md)。

## 当前版本与兼容性

项目面向 **PICO Space Pro**（PICO OS 6.3 及以上，Android 16，ARM64）。当前[源码版本](versions/manifest.json)为 **2.0.0**。Spatial SDK 版本是构建依赖，不是头显固件版本。各版本的使用变化见[更新日志](docs/guides/CHANGELOG.md)。

- 应用中心里还可以点刷新按钮旁的「＋」，从 Android 文件管理器或 Linux 主目录导入可信的 **ARM64 Type 2 AppImage**。应用需要提供有效的桌面入口。
- 部分 Windows 软件可以通过可选的 Wine 扩展运行。架构、权限、图形和输入都会影响兼容性，请按[具体软件和版本](docs/work/apps/README.md)查看已测范围和已知问题。
- 工作台、应用中心目录和 Linux 环境各自更新。运行环境更新时选了「稍后」，可以从「设置 → 关于 → 运行环境更新」继续。升级不需要清空个人目录或重装 Linux。

## 系统架构

为什么换个空间，编辑器还能接着用？工作台在头显上维护**一个 Linux 会话和一个 Smithay Wayland 合成器**。切换的是窗口出现的位置和输入送达的目标，打开文件的进程仍在运行。

![SpatialStudio 四层架构：两种底座支撑三个公共系统，两种空间形态服务同一应用生态](docs/images/architecture.svg)

1. **应用生态（Application Ecosystem）**提供办公、浏览、开发、图形和游戏等应用入口。原生 Linux 程序、AppImage 和经 Wine 运行的软件各有自己的启动条件。
2. **共享空间（Spatial Window）**让每个顶层窗口独立出现在系统空间中；**沉浸空间（Spatial Shell）**把同一批窗口组织成空间桌面，与三维场景和小组件一起呈现。
3. **空间图形系统（Spatial Graphics）**把 Wayland 应用提交的画面送到显示表面；**空间交互系统（Spatial Interaction）**把射线、手势、键鼠和输入法事件送回正确的目标；**基础服务（Spatial Services）**负责应用、文件、音频和环境管理。
4. **Linux 运行底座（Spatial Runtime）**在 Android 应用权限内装载和运行 ARM64 Linux 程序；**空间能力底座（PICO Spatial SDK）**提供空间窗口、三维渲染和空间输入。

[跟一次编辑器会话读源码](docs/design/ARCHITECTURE.md#跟一次编辑器会话读源码) · [窗口与布局设计](docs/design/desktop/README.md) · [Linux 如何运行](docs/design/platform/runtime/README.md)

## 上手指南

没有头显也能从源码构建 Debug APK。第一次读代码，可以选一个看得见的行为，对照设计追到负责它的模块。

| 想做什么 | 先读 | 源码入口 |
| --- | --- | --- |
| 改窗口布局、点击或缩放 | [一次窗口交接](docs/design/ARCHITECTURE.md) | [空间窗口宿主](SpatialStudio/spatial-window-host) |
| 适配一款 Linux 软件 | [应用属性](AppCenterServer/apps/APP-ATTRIBUTES.md) | [现有配方](AppCenterServer/apps) |
| 排查一帧画面或一次输入 | [跨模块路径](docs/engineering/README.md) | [合成器与渲染器](native/crates) |
| 改运行环境或会话 | [运行时设计](docs/design/platform/runtime/README.md) | [Rust 运行时](native/crates/spatial-runtime) · [会话监督器](SpatialStudio/runtime-supervisor) |

## 首次配置

准备 Windows 或 x86-64 Linux、Git、Python 3.11.4 及以上版本和 [GitHub CLI](https://cli.github.com/)。尚未登录时先执行 `gh auth login`。首次构建要从本仓库的 GitHub Releases 下载锁定的 ARM 编译输入，能克隆源码不一定有权读取全部附件。

```bash
git clone --recurse-submodules https://github.com/zk-wz/SpatialStudio.git
cd SpatialStudio
gh auth status
```

后续命令都在**仓库根目录**执行，不要再进入同名的 `SpatialStudio/` Android 工程。仓库自带的 `sbk` 会获取锁定版本的 [SpatialBuildKit](https://github.com/zk-wz/SpatialBuildKit)，不用另行克隆。

## 构建与验证

选一行，**已有环境直接执行日常命令**。推荐 Docker：先启动支持 `linux/amd64` 容器和 `volume-subpath` 的引擎，宿主机不用另装 JDK、Android SDK 或 NDK。

| 构建方式 | 日常构建并检查模块边界 | 首次准备 |
| --- | --- | --- |
| Windows + Docker（PowerShell） | `python sbk debug checkModuleBoundaries` | `python sbk init` |
| Linux + Docker（Bash） | `./sbk debug checkModuleBoundaries` | `./sbk init` |
| Linux 原生（x86-64 Bash） | `./sbk --local debug checkModuleBoundaries` | 按[工具链说明](docs/guides/CONFIGURATION.md#全局编译工具链)准备系统依赖，再执行 `./sbk --local init` |

Windows 直接用 PowerShell，不需要进入 WSL。若由 uv 管理 Python 3.12，可用 `& (uv python find 3.12) sbk debug checkModuleBoundaries`，其他命令同样替换 `python`。`--local` 只用于 Linux。

Docker 构建共享 `sbk-builder` 和缓存。已停止的容器由 `debug` 自动启动，当前引擎尚无 Builder 时才执行 `init`。版本冲突先对照 `sbk status` 和[项目锁](spatial-build.toml)，不要自行[切换版本](docs/guides/CONFIGURATION.md#docker-构建)。

三种方式都将标准调试版保存到 **`dist/apk/debug/SpatialStudio-debug-<versionName>.apk`**。安装脚本使用同一次构建的 `tmp/sbk/app-debug.apk`。版本号只加在文件名里。上述命令不运行单元测试，也不把整个 Linux 系统打进 APK。需要自定义路径或遇到下载问题，见[本机配置](docs/guides/CONFIGURATION.md)和 [ARM 编译输入](docs/guides/PATCH-AND-APK-BUILD.md#arm-编译输入)。

### Debug 真机

在宿主机准备 ADB，连接已打开开发者调试的头显。本次构建成功后确认目标再安装，将 `SERIAL` 换为设备序列号。WSL2 使用 Windows USB 时见 [ADB 连接](docs/guides/CONFIGURATION.md#adb-连接)。

| 宿主 | 查看设备 | 安装但不启动 |
| --- | --- | --- |
| Windows | `python sbk adb devices -l` | `python sbk adb -s SERIAL install -r tmp/sbk/app-debug.apk` |
| Linux | `./scripts/adb-linux.sh devices -l` | `./scripts/install-linux.sh --configuration Debug --no-launch` |

在头显里手动打开 **空间工作台调试版**（`com.zkwz.spatialstudio.debug`）。初始化完成后，试着在终端输入文字，再带着终端切换空间。Debug 与正式版使用独立的应用数据和 Linux 主目录。如果提示签名冲突，**不要直接卸载**，卸载会删除该应用的数据。

[按改动选择检查](docs/guides/DEVELOPMENT.md) · [当前进展](docs/progress/progress.md) · [已知问题](docs/work/README.md) · [第三方材料与分发边界](docs/guides/SOURCE-DISTRIBUTION.md) · [文档地图](docs/README.md)
