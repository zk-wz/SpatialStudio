# SpatialStudio 本地模拟器

本地模拟器从 Debug APK 导入 Linux 文件系统，用于对比应用在普通 Linux 图形环境与 SpatialStudio 中的界面和行为。它不运行 Android/PICO 宿主，不包含 SpatialStudio 管理页和宿主播放器，也不证明真机 GPU 性能。

所有命令从项目根目录的 WSL2/Linux Bash 执行；应用章节共用以下环境和测试文件。

## 公共前提

- 按 [本机配置指南](CONFIGURATION.md) 准备 `spatialstudio.local.toml`，并运行 `./scripts/config-linux.sh validate`。
- 按 [README](README.md#构建与验证) 构建 Debug APK。默认输入是 `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`，导入只读取其中的 Linux rootfs、guest-base 和初始化资源。
- 显示环境选择规则见 [本机配置指南](CONFIGURATION.md#本地显示环境)：默认继承宿主 Wayland，没有有效 Wayland 时复用 X11；独立 Windows X Server 需单独配置。

## 公共准备

### 初始化环境

准备宿主 GUI 工具，并导入默认 Debug APK：

```bash
./scripts/bootstrap-local-emulator-gui-linux.sh
./scripts/local-emulator-linux.sh import-apk
```

需要其它 Debug APK 时，用实际路径替换下面的占位路径，代替默认导入命令：

```bash
./scripts/local-emulator-linux.sh import-apk path/to/app-debug.apk
```

**重新执行 `import-apk` 会重置模拟器 rootfs 和 Linux home。** 之后需要重新上传测试集并安装应用。

### 准备测试文件

首次使用时生成测试集，并统一上传到模拟器：

```bash
./scripts/init-test-cases.sh
./scripts/push-test-case-linux.sh local diff
```

初始化会删除旧的本地生成目录。模拟器 home 保存独立副本，客体编辑不会回写仓库。新增文件使用 `local diff`；更新同名文件使用指定路径替换；整体重建目标使用 `local all`。命令和删除范围见 [测试集指南](TEST-CASES.md)。

### 安装需要的应用

导入 APK 后安装测试软件：

```bash
./scripts/provision-test-apps-linux.sh local
```

下方示例只适用于模拟器中实际安装的应用，不表示已经通过真机或完整功能验收。

## 启动图形环境

启动 Weston 桌面，并保持当前终端运行：

```bash
./scripts/local-emulator-linux.sh gui
```

应用命令在另一个 WSL 终端中执行，该终端也需位于项目根目录。

默认 `display="inherit"` 且宿主 Wayland socket 有效时，直接在 WSLg 中显示，无需先启动 XLaunch。没有有效 Wayland，或显式选择 `display="auto"`/固定 X11 地址时，使用 X Server；默认 `auto_start=false`，需先手动启动。Windows 可从 [VcXsrv 项目页](https://sourceforge.net/projects/vcxsrv/)获取 XLaunch。

## 应用启动

所有文件路径都指向已上传的 `/home/spatialdesktop/SpatialStudioTestCases/`，无需逐款复制。

### foot（终端）

**用途：** 打开新的 Linux 终端窗口。

**启动命令：**

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/foot
```

### mpv（视频播放器）

**用途：** 打开测试视频。

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/mpv --player-operation-mode=pseudo-gui -- "$FILE_PATH"
```

### imv（图片查看器）

**用途：** 打开测试图片。

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/images/real/landscape-gosaikunda-snow.jpg'
./scripts/local-emulator-linux.sh gui-exec /usr/bin/imv "$FILE_PATH"
```

**注意事项：** 需要文件参数。

### LibreOffice Calc

**用途：** 新建表格，或打开测试表格。

**启动命令：**

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/spreadsheets/calc-sample.ods'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc "$FILE_PATH"
```

### LibreOffice Impress

**用途：** 新建演示文稿，或打开测试演示文稿。

**启动命令：**

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/presentations/impress-sample.odp'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress "$FILE_PATH"
```

### LibreOffice Writer

**用途：** 新建文本文档，或打开测试文本文档。

**启动命令：**

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/documents/writer-sample.odt'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter "$FILE_PATH"
```

### Chromium（浏览器）

**用途：** 打开指定网页。

**启动命令：**

```bash
export URL='https://www.baidu.com/'
./scripts/local-emulator-linux.sh gui-exec /usr/bin/chromium "$URL"
```

## 验证范围

WSLg Wayland 路径的点击、跨窗切换和拖拽已有本地对照证据；X11 路径存在坐标冻结与鼠标路由异常的记录。本地环境使用软件渲染，完整图形和冻结资产验收仍开放，具体范围见 [开发环境说明](docs/research/development-environment.md#本地-gui-输入验证)。PICO 窗口、GPU、生命周期和头显体验需在目标真机验证。
