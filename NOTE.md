# SpatialStudio 测试应用启动 Note

以下命令全部在 **WSL2/Linux Bash** 中执行，适用于已安装的 **Debug APK**。
先连接头显、开启 USB 调试，并执行一次公共环境配置：

```bash
export ADB='/mnt/c/Tools/platform-tools/adb.exe'
export SERIAL='PB331XPGL6150039G'
export PKG='com.zkwz.spatialstudio'
export RUNTIME_RCV="$PKG/.supervisor.RuntimeProbeReceiver"
export WINDOW_RCV="$PKG/.windowhost.DevProbeReceiver"
export GUI_ENV='HOME=/home/spatialdesktop LANG=zh_CN.UTF-8 WAYLAND_DISPLAY=wayland-0 XDG_RUNTIME_DIR=/run/spatialdesktop XDG_SESSION_TYPE=wayland PULSE_SERVER=unix:/run/spatialdesktop/pulse.sock GDK_BACKEND=wayland VK_DRIVER_FILES=/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json __EGL_VENDOR_LIBRARY_FILENAMES=/opt/spatial-gpu/share/glvnd/egl_vendor.d/50_spatial.json MESA_LOADER_DRIVER_OVERRIDE=zink'

"$ADB" devices -l
```

每个操作对应一个完整代码块。修改代码块开头的路径、URL 等参数后，可以直接复制整个代码块执行。

## SpatialStudio

启动项目主窗口：

```bash
export ACTIVITY="$PKG/.platform.LaunchActivity"
"$ADB" -s "$SERIAL" shell am start -n "$ACTIVITY"
```

启动 Linux 会话。打开 Linux 应用前执行一次：

```bash
export ACTION="$PKG.action.START_SESSION"
"$ADB" -s "$SERIAL" shell am broadcast -n "$RUNTIME_RCV" -a "$ACTION"
```

## foot

打开一个新的终端窗口：

```bash
export ACTION="$PKG.action.LAUNCH_TERMINAL"
"$ADB" -s "$SERIAL" shell am broadcast -n "$RUNTIME_RCV" -a "$ACTION"
```

## SpatialStudio 媒体播放器

使用 Android 硬件解码，在独立空间窗口播放 Linux 文件。`FILE_PATH` 是相对于应用数据目录的路径：

```bash
export FILE_PATH='linux/home/wizdomiot.mp4'
export ACTION="$PKG.action.OPEN_MEDIA_PLAYER"
"$ADB" -s "$SERIAL" shell am broadcast -n "$WINDOW_RCV" -a "$ACTION" --es media_path "$FILE_PATH" --es title '本地视频'
```

## mpv

使用 guest mpv 打开指定文件。`FILE_PATH` 是 PRoot 内的绝对路径：

```bash
export FILE_PATH='/home/spatialdesktop/Videos/test.mp4'
export APP_CMD="$GUI_ENV /usr/local/bin/mpv --player-operation-mode=pseudo-gui -- \"$FILE_PATH\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

## LibreOffice

使用 Calc 打开指定表格：

```bash
export FILE_PATH='/home/spatialdesktop/Documents/example.ods'
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/localc \"$FILE_PATH\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

使用 Impress 打开指定演示文稿：

```bash
export FILE_PATH='/home/spatialdesktop/Documents/example.odp'
export APP_CMD="$GUI_ENV SAL_USE_VCLPLUGIN=gtk3 /usr/local/bin/loimpress \"$FILE_PATH\""
"$ADB" -s "$SERIAL" shell "am broadcast -n $RUNTIME_RCV -a $PKG.action.RUN_CMD --es user spatialdesktop --es cmd '$APP_CMD'"
```

使用 Writer 打开指定文本文档：

```bash
export FILE_PATH='/home/spatialdesktop/Documents/example.odt'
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
