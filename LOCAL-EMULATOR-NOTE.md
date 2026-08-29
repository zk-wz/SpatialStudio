# SpatialStudio 本地 GUI 模拟器 Note

SpatialStudio 本地 GUI 模拟器从 Debug APK 导入与真机初始安装相同的 Linux 文件系统，用于对比测试软件在普通 Linux 图形环境与 SpatialStudio 中的界面和行为。

以下命令全部在项目根目录的 WSL2/Linux Bash 中执行。

首次使用先按 [CONFIG-NOTE.md](CONFIG-NOTE.md) 准备 `spatialstudio.local.toml`；使用 GUI 时确认 `[windows.xserver]`，然后运行：

```bash
./scripts/config-linux.sh validate
```

## 首次初始化

拉取项目后，需要先按照 [TEST-CASES-NOTE.md](TEST-CASES-NOTE.md) 完成测试集构建。

准备本地 GUI 环境、导入 Debug APK，并安装测试软件：

```bash
./scripts/bootstrap-local-emulator-gui-linux.sh
./scripts/local-emulator-linux.sh import-apk
./scripts/provision-test-apps-linux.sh local
```

`import-apk` 默认使用 `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`；指定其它 APK 的命令见 [CONFIG-NOTE.md](CONFIG-NOTE.md)。

重新执行 `import-apk` 会重置本地模拟器的 rootfs 和 Linux home，之后需要重新安装测试软件。

## 启动本地模拟器

启动模拟器前会自动检查配置中的 `DISPLAY` 是否可达。默认 `windows.xserver.auto_start=false`，需要先手动启动 X Server；如需项目自动启动，应在 config 中填写无交互的 executable/arguments，具体格式见 [CONFIG-NOTE.md](CONFIG-NOTE.md)。

> Windows 可从 [VcXsrv 项目页](https://sourceforge.net/projects/vcxsrv/)安装 XLaunch。

```bash
./scripts/xserver-linux.sh ensure
./scripts/local-emulator-linux.sh gui
```

保持这个终端运行。下面的软件命令在另一个 WSL 终端中执行。

本地模拟器不运行 Android/PICO host，因此没有 SpatialStudio 主窗口和 SpatialStudio 媒体播放器；视频使用 mpv 打开。

## foot

打开一个新的终端窗口：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/foot
```

## mpv

打开测试视频：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/mpv \
  --player-operation-mode=pseudo-gui -- \
  /home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4
```

## 图片查看器

打开测试图片：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/imv \
  /home/spatialdesktop/SpatialStudioTestCases/images/real/landscape-gosaikunda-snow.jpg
```

## LibreOffice

使用 Calc 新建空白表格：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc
```

使用 Calc 打开指定表格：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc \
  /home/spatialdesktop/SpatialStudioTestCases/spreadsheets/calc-sample.ods
```

使用 Impress 新建空白演示文稿：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress
```

使用 Impress 打开指定演示文稿：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress \
  /home/spatialdesktop/SpatialStudioTestCases/presentations/impress-sample.odp
```

使用 Writer 新建空白文本文档：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter
```

使用 Writer 打开指定文本文档：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter \
  /home/spatialdesktop/SpatialStudioTestCases/documents/writer-sample.odt
```

## Chromium

打开指定网页：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/chromium https://www.baidu.com/
```
