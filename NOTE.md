# SpatialStudio 测试应用启动 Note

以下命令全部在 **WSL2/Linux Bash** 中执行，适用于已安装的 **Debug APK**。
先连接头显、开启 USB 调试，并执行一次公共环境配置：

```bash
export ADB="$PWD/scripts/adb-linux.sh"
export SERIAL='PB331XPGL6150039G'
export PKG='com.zkwz.spatialstudio'
export RUNTIME_RCV="$PKG/.supervisor.RuntimeProbeReceiver"
export RUNTIME_SERVICE="$PKG/.supervisor.RuntimeProbeService"
export WINDOW_RCV="$PKG/.windowhost.DevProbeReceiver"
export GUI_ENV='HOME=/home/spatialdesktop LANG=zh_CN.UTF-8 WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop XDG_SESSION_TYPE=wayland PULSE_SERVER=unix:/run/spatialdesktop/pulse.sock GDK_BACKEND=wayland VK_DRIVER_FILES=/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json __EGL_VENDOR_LIBRARY_FILENAMES=/opt/spatial-gpu/share/glvnd/egl_vendor.d/50_spatial.json MESA_LOADER_DRIVER_OVERRIDE=zink'

"$ADB" devices -l
```

每个操作对应一个完整代码块。修改代码块开头的路径、URL 等参数后，可以直接复制整个代码块执行。

从 GitHub 新 clone 项目后，初始化一次本地测试用例。小文件从 Git 内压缩包解出，
Big Buck Bunny 真实视频从固定 Git commit 下载，并校验文件大小和 SHA-256。后续各应用
操作直接使用初始化结果，不需要在每个代码块中重复执行：

```bash
./scripts/init-test-cases.sh
```

## SpatialStudio

启动项目主窗口：

```bash
export ACTIVITY="$PKG/.platform.LaunchActivity"
"$ADB" -s "$SERIAL" shell am start -n "$ACTIVITY"
```

启动 Linux 图形运行时。该入口会依次启动 Wayland compositor 和 PRoot session；
打开 mpv、LibreOffice、Chromium 等 Linux 图形应用前执行一次：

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

```bash
export LOCAL_PATH='test-cases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
export APP_CMD="$GUI_ENV /usr/local/bin/mpv --player-operation-mode=pseudo-gui -- \"$FILE_PATH\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

## LibreOffice

使用 Calc 新建空白表格：

```bash
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/localc"
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

使用 Calc 打开指定表格：

```bash
export LOCAL_PATH='test-cases/spreadsheets/calc-sample.ods'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/localc \"$FILE_PATH\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

使用 Impress 新建空白演示文稿：

```bash
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/loimpress"
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

使用 Impress 打开指定演示文稿：

```bash
export LOCAL_PATH='test-cases/presentations/impress-sample.odp'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/loimpress \"$FILE_PATH\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

使用 Writer 新建空白文本文档：

```bash
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/lowriter"
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

使用 Writer 打开指定文本文档：

```bash
export LOCAL_PATH='test-cases/documents/writer-sample.odt'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/lowriter \"$FILE_PATH\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

## Chromium

打开指定网页：

```bash
export URL='https://example.com/'
export APP_CMD="$GUI_ENV /usr/bin/chromium \"$URL\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```
