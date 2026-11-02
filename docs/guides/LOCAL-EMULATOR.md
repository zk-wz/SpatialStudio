# SpatialStudio 本地模拟器

本地模拟器从 Debug APK 导入 Linux 文件系统，用于对比 Linux 应用的界面和行为，按需安装。它不运行 Android/PICO 宿主，不能用于验证真机 GPU、空间窗口和生命周期。

所有命令从项目根目录的 WSL2/Linux Bash 执行。

## 公共前提

- 按[本机配置指南](CONFIGURATION.md)准备配置，按 [README](../../README.md#构建与验证)构建 Debug APK。
- 默认使用宿主显示环境；需要独立 X Server 时，按[本地显示配置](CONFIGURATION.md#本地显示环境)准备。

## 公共准备

### 初始化环境

准备宿主 GUI 工具，并导入默认 APK `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`：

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

按[测试集指南](TEST-CASES.md)生成素材并上传到 `local`。

### 安装需要的应用

导入 APK 后安装测试软件：

```bash
./scripts/provision-test-apps-linux.sh local
```

## 启动图形环境

使用 X Server 且未配置自动启动时，需先手动启动 X Server。然后启动 Weston 桌面，并保持当前终端运行：

```bash
./scripts/local-emulator-linux.sh gui
```

应用命令在另一个 WSL 终端中执行，该终端也需位于项目根目录。

## 已提供的各应用启动方式

所有文件路径都指向已上传的 `/home/spatialdesktop/SpatialStudioTestCases/`，无需逐款复制。

### foot（终端）

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/foot
```

### mpv（视频播放器）

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/mpv --player-operation-mode=pseudo-gui -- "$FILE_PATH"
```

### imv（图片查看器）

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/images/real/landscape-gosaikunda-snow.jpg'
./scripts/local-emulator-linux.sh gui-exec /usr/bin/imv "$FILE_PATH"
```

### LibreOffice Calc

启动：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/spreadsheets/calc-sample.ods'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc "$FILE_PATH"
```

### LibreOffice Impress

启动：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/presentations/impress-sample.odp'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress "$FILE_PATH"
```

### LibreOffice Writer

启动：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/documents/writer-sample.odt'
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter "$FILE_PATH"
```

### Chromium（浏览器）

```bash
export URL='https://www.baidu.com/'
./scripts/local-emulator-linux.sh gui-exec /usr/bin/chromium "$URL"
```
