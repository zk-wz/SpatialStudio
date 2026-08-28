# SpatialStudio 测试应用启动 Note

以下命令全部在 **WSL2/Linux Bash** 中执行，适用于已安装的 **Debug APK**。
先连接头显、开启 USB 调试，并执行一次公共环境配置：

```bash
export ADB="$PWD/scripts/adb-linux.sh"
export SERIAL='PB331XPGL6150039G'
export PKG='com.zkwz.spatialstudio'
export RUNTIME_SERVICE="$PKG/.supervisor.RuntimeProbeService"
export WINDOW_RCV="$PKG/.windowhost.DevProbeReceiver"

"$ADB" devices -l
```

每个操作对应一个完整代码块。修改代码块开头的路径、URL 等参数后，可以直接复制整个代码块执行。

Linux 图形应用统一由 `launch-guest-app-linux.sh` 调用 Debug APK 的显式 Service。
Service 会自动补齐 Wayland、PulseAudio 与 Zink/Turnip 环境，并以 uid 1000 传递结构化
argv。不要再使用 `RuntimeProbeReceiver` 的 `RUN_CMD` 广播：PICO OS 会延迟 manifest
broadcast，而 `Broadcast completed: result=0` 只表示广播已被接收，不表示 guest 进程或
窗口已经创建。下面的脚本只有观察到新的 `container_opened` 才返回成功；超时会返回非零
并保留项目内 `tmp/guest-app-launch.*.log`。

从 GitHub 新 clone 项目后，初始化一次本地测试用例。小文件从 Git 内压缩包解出，
Big Buck Bunny 真实视频从固定 Git commit 下载，并校验文件大小和 SHA-256。后续各应用
操作直接使用初始化结果，不需要在每个代码块中重复执行：

```bash
./scripts/init-test-cases.sh
```

## 首次安装测试软件

APK 的初始 Linux 软件集只包含 foot、开发工具与基础运行时，**不包含**真实
`/usr/bin/mpv`、LibreOffice 或 Chromium。mpv 配置和 Chromium flags 文件不等于软件已
安装。首次创建本地模拟器，或真机 app data/rootfs 被重置后，必须明确执行一次测试软件
部署；普通 `gui` 和应用启动命令不会联网安装，也不会每次从 APK 重新提取文件系统。

安装到本地持久模拟器：

```bash
./scripts/provision-test-apps-linux.sh local
```

安装到已连接设备的 Debug APK 持久 Linux rootfs：

```bash
export SERIAL='PB331XPGL6150039G'
./scripts/provision-test-apps-linux.sh device
```

首次运行会执行保持仓库签名策略不变的完整 `pacman -Syu --needed`，当前软件集下载约
数百 MiB、安装后约增加 1.2 GiB；不要在事务中断开模拟器或设备。脚本安装并核验 mpv、
imv、Chromium、LibreOffice/中文包、GTK/Glycin 与办公字体，同时部署 LibreOffice 的
PRoot 测试兼容启动器。结果标记只在包数据库、真实二进制和包装器全部通过后写入；再次执行会
快速返回 `already-ready`。只有重新运行 `local-emulator-linux.sh import-apk`、清除应用
数据或重装 rootfs 后才需要重新安装。

`device` 模式只向 Debug `RuntimeProbeService` 传递固定 root argv，不启动 Activity、
不发送 broadcast，也不会打开资源库或任何 Linux 窗口。本地模式可额外执行无前台窗口的
GUI 功能 smoke，四项都必须实际请求 Wayland `xdg_toplevel`：

```bash
./scripts/local-emulator-linux.sh test-apps-smoke
```

## 本地 GUI 模拟器

首次导入或主动重置本地文件系统时执行；这是唯一会用 APK 替换已有 rootfs/home 的命令：

```bash
./scripts/local-emulator-linux.sh import-apk
./scripts/provision-test-apps-linux.sh local
```

确认 XLaunch 已由用户在 Windows 侧配置，并在当前 WSL shell 中用 `xclock` 验证 X11
显示可用，然后启动持久模拟器 GUI：

```bash
xclock
./scripts/local-emulator-linux.sh gui
```

保持上述终端运行。在第二个 WSL 终端中直接控制已运行的模拟器；本地 `test-cases/` 已
共享为 guest 的 `/home/spatialdesktop/SpatialStudioTestCases`，不需要 ADB 上传：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/localc \
  /home/spatialdesktop/SpatialStudioTestCases/spreadsheets/calc-sample.ods

./scripts/local-emulator-linux.sh gui-exec /usr/bin/chromium https://www.baidu.com/

./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/mpv \
  --player-operation-mode=pseudo-gui -- \
  /home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4

./scripts/local-emulator-linux.sh gui-exec /usr/bin/imv \
  /home/spatialdesktop/SpatialStudioTestCases/images/checker-gradient.png
```

本地 mpv/Chromium 使用 llvmpipe/软件显示适配，只证明应用和 Wayland 功能链；其帧率、
GPU、硬解和 PICO WindowContainer 结果不可作为真机性能证据。

## SpatialStudio

启动项目主窗口：

```bash
export ACTIVITY="$PKG/.platform.LaunchActivity"
"$ADB" -s "$SERIAL" shell am start -n "$ACTIVITY"
```

可选地预热 Linux 图形运行时。该入口会依次启动 Wayland compositor 和 PRoot session；
后面的 `launch-guest-app-linux.sh` 本身也会幂等启动二者，因此直接运行应用命令时不要求
先执行这个代码块：

```bash
export ACTION="$PKG.action.service.START_RUNTIME"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

## foot

打开一个新的终端窗口。该入口自身会幂等启动 Wayland compositor、PRoot session，
并确认 foot 已部署，不需要先执行上面的运行时启动代码块：

```bash
export ACTION="$PKG.action.service.LAUNCH_TERMINAL"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

## SpatialStudio 媒体播放器

把单个本地视频复制到设备的 Linux home。目标路径由 `test-cases/` 下的相对路径自动推算，
脚本结束时会同时打印 guest 绝对路径和播放器 `media_path`：

```bash
export LOCAL_PATH='test-cases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
```

也可以一次复制整个视频子目录；目录层级会原样保留：

```bash
export LOCAL_PATH='test-cases/videos/open-movie'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
```

使用 Android 硬件解码播放已经复制的视频。先提供 guest 内绝对路径，再据此推算播放器要求的
app-private 相对路径；只有设备文件确实存在时才发送打开广播：

```bash
export GUEST_FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
export FILE_PATH="linux/home/${GUEST_FILE_PATH#/home/spatialdesktop/}"
export ACTION="$PKG.action.OPEN_MEDIA_PLAYER"
"$ADB" -s "$SERIAL" shell "run-as $PKG test -f files/$FILE_PATH" &&
  "$ADB" -s "$SERIAL" shell am broadcast -n "$WINDOW_RCV" -a "$ACTION" --es media_path "$FILE_PATH" --es title 'BigBuckBunny-1080p60'
```

## mpv

复制并使用 guest mpv 打开同一个真实视频。`FILE_PATH` 是 PRoot 内的绝对路径：
这里以及后面的 LibreOffice/Chromium 命令只负责启动，不负责安装软件。先执行上面的
`provision-test-apps-linux.sh device`；重装或清除 app data/rootfs 后需要重新执行。
启动脚本会以真实新建的 Linux WindowContainer 作为成功条件，缺包或启动失败时非零退出
并保留诊断日志，不会再静默显示“命令已完成”。

```bash
export LOCAL_PATH='test-cases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh \
  /usr/local/bin/mpv --player-operation-mode=pseudo-gui -- "$FILE_PATH"
```

## 图片查看器

复制并使用原生 Wayland `imv` 打开测试图片：

```bash
export LOCAL_PATH='test-cases/images/checker-gradient.png'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/bin/imv "$FILE_PATH"
```

## LibreOffice

使用 Calc 新建空白表格：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc
```

使用 Calc 打开指定表格：

```bash
export LOCAL_PATH='test-cases/spreadsheets/calc-sample.ods'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc "$FILE_PATH"
```

使用 Impress 新建空白演示文稿：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress
```

使用 Impress 打开指定演示文稿：

```bash
export LOCAL_PATH='test-cases/presentations/impress-sample.odp'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress "$FILE_PATH"
```

使用 Writer 新建空白文本文档：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter
```

使用 Writer 打开指定文本文档：

```bash
export LOCAL_PATH='test-cases/documents/writer-sample.odt'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter "$FILE_PATH"
```

## Chromium

打开指定网页：

```bash
export URL='https://example.com/'
./scripts/launch-guest-app-linux.sh /usr/bin/chromium "$URL"
```
