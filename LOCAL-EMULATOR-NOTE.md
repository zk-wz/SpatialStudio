# SpatialStudio 本地 GUI 模拟器 Note

SpatialStudio 本地 GUI 模拟器从 Debug APK 导入与真机初始安装相同的 Linux 文件系统，
用于对比测试软件在普通 Linux 图形环境与 SpatialStudio 中的界面和行为。

以下命令全部在项目根目录的 WSL2/Linux Bash 中执行。

## 首次初始化

初始化测试文件，生成 test-cases 文件夹，如果在 `NOTE.md` 中已经执行过则无需再次运行：

```bash
./scripts/init-test-cases.sh
```

准备本地 GUI 环境、导入 Debug APK，并安装测试软件：

```bash
./scripts/bootstrap-local-emulator-gui-linux.sh
./scripts/local-emulator-linux.sh import-apk
./scripts/provision-test-apps-linux.sh local
```

重新执行 `import-apk` 会重置本地模拟器的 rootfs 和 Linux home，之后需要重新安装测试软件。

## 启动本地模拟器

确认 XLaunch 可用并启动模拟器，如果 xclock 命令可在 Windows 桌面中生成时钟窗口则说明 XLaunch 可用：

> Windows 安装 XLaunch 的地址 `https://sourceforge.net/projects/vcxsrv/`

```bash
xclock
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
  /home/spatialdesktop/SpatialStudioTestCases/images/checker-gradient.png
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
