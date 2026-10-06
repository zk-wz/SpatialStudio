# SpatialStudio 本地 GUI 模拟器 Note

SpatialStudio 本地 GUI 模拟器从 Debug APK 导入与真机初始安装相同的 Linux 文件系统，用于对比测试软件在普通 Linux 图形环境与 SpatialStudio 中的界面和行为。

以下命令全部在项目根目录的 WSL2/Linux Bash 中执行。

首次使用先按 [CONFIG-NOTE.md](CONFIG-NOTE.md) 准备 `spatialstudio.local.toml`；WSLg 可直接提供 GUI，使用独立 Windows X Server 时再配置 `[windows.xserver]`，然后运行：

```bash
./scripts/config-linux.sh validate
```

## 首次初始化

拉取项目后，先运行 `./scripts/init-test-cases.sh` 构建本地 `SpatialStudioTestCases/`。

准备本地 GUI 环境、导入 Debug APK，并安装测试软件：

```bash
./scripts/bootstrap-local-emulator-gui-linux.sh
./scripts/local-emulator-linux.sh import-apk
./scripts/push-test-case-linux.sh local diff
./scripts/provision-test-apps-linux.sh local
```

`import-apk` 默认使用 `SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`；指定其它 APK 的命令见 [CONFIG-NOTE.md](CONFIG-NOTE.md)。

重新执行 `import-apk` 会重置本地模拟器的 rootfs 和 Linux home，之后需要重新上传测试集并安装测试软件。

测试文件在模拟器 home 中保存独立副本。新增文件后执行 `./scripts/push-test-case-linux.sh local diff`；
同名文件修改后按路径替换，整体替换用 `local all`，见 [测试集说明](TEST-CASES-NOTE.md)。
下方各应用直接使用已上传的文件，无需逐款复制。

## 启动本地模拟器

默认 `display="inherit"` 且宿主 Wayland socket 可用时，直接在 WSLg 中启动 Wayland 桌面，无需先启动 XLaunch。本地对照中，这条路径的点击、跨窗切换和拖拽正常；旧 X11 路径曾出现坐标冻结与鼠标路由异常，证据范围见[开发环境说明](docs/research/development-environment.md#本地-gui-输入验证)。

```bash
./scripts/local-emulator-linux.sh gui
```

保持这个终端运行。下面的软件命令在另一个 WSL 终端中执行。

没有可用 Wayland socket，或配置 `display="auto"`/固定 X11 地址时，入口改走 X11，并检查 X Server 可达性。默认 `auto_start=false`，需先手动启动；自动启动配置见 [CONFIG-NOTE.md](CONFIG-NOTE.md)。Windows 可从 [VcXsrv 项目页](https://sourceforge.net/projects/vcxsrv/)安装 XLaunch。

本地模拟器不运行 Android/PICO host，因此没有 SpatialStudio 主窗口和 SpatialStudio 媒体播放器；视频使用 mpv 打开。

## foot

打开一个新的终端窗口：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/foot
```

## mpv

打开测试视频：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/mpv --player-operation-mode=pseudo-gui -- /home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4
```

## 图片查看器

打开测试图片：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/imv /home/spatialdesktop/SpatialStudioTestCases/images/real/landscape-gosaikunda-snow.jpg
```

## LibreOffice

使用 Calc 新建空白表格：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc
```

使用 Calc 打开指定表格：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc /home/spatialdesktop/SpatialStudioTestCases/spreadsheets/calc-sample.ods
```

使用 Impress 新建空白演示文稿：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress
```

使用 Impress 打开指定演示文稿：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/loimpress /home/spatialdesktop/SpatialStudioTestCases/presentations/impress-sample.odp
```

使用 Writer 新建空白文本文档：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter
```

使用 Writer 打开指定文本文档：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/lowriter /home/spatialdesktop/SpatialStudioTestCases/documents/writer-sample.odt
```

## Chromium

打开指定网页：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/chromium https://www.baidu.com/
```
