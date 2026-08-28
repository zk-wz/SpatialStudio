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

首先通过上面的代码判断能否成功adb访问到设备，如果没有输出设备条目则需要根据自己的环境配置修改"$PWD/scripts/adb-linux.sh"脚本。



初次从 GitHub 新 clone 项目后，需要先运行下面命令初始化一次本地测试用例。将会在本地生成 `test-cases` 文件夹。

```bash
./scripts/init-test-cases.sh
```

此时小文件会从压缩包内直接解出，Big Buck Bunny 真实视频从固定 Git commit 下载，并校验文件大小和 SHA-256。


## 首次安装测试软件

APK 的初始 Linux 软件集只包含 foot、开发工具与基础运行时。

当真机 app 首次部署或 data/rootfs 被重置后，必须明确执行一次测试软件部署。

安装到已连接设备的 Debug APK 持久 Linux rootfs（仅需首次部署时执行）：

```bash
export SERIAL='PB331XPGL6150039G'
./scripts/provision-test-apps-linux.sh device
```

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

打开一个新的终端窗口

```bash
export ACTION="$PKG.action.service.LAUNCH_TERMINAL"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

## SpatialStudio 媒体播放器

复制本地视频到设备并使用 SpatialStudio 媒体播放器打开：

```bash
export LOCAL_PATH='test-cases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="linux/home/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
export ACTION="$PKG.action.OPEN_MEDIA_PLAYER"
"$ADB" -s "$SERIAL" shell "run-as $PKG test -f files/$FILE_PATH" &&
  "$ADB" -s "$SERIAL" shell am broadcast -n "$WINDOW_RCV" -a "$ACTION" --es media_path "$FILE_PATH" --es title 'BigBuckBunny-1080p60'
```

## mpv

复制本地视频到设备并使用 mpv 打开：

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

## GIMP 图像编辑器

打开 GIMP 3 空白主窗口：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash
```

复制并编辑 PNG 测试图片：

```bash
export LOCAL_PATH='test-cases/images/checker-gradient.png'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash "$FILE_PATH"
```

PNG 导入、画笔修改、XCF 保存及关闭后重开已在 Debug 真机验证。未安装 Ghostscript、
CFITSIO、GJS、Gutenprint、GVfs 等可选依赖，因此 PostScript/FITS、JavaScript 脚本、增强
打印和远程 URI 不在当前承诺范围。

## Thunar 文件管理器

打开持久 Linux home：

```bash
./scripts/launch-guest-app-linux.sh \
  /usr/local/bin/thunar /home/spatialdesktop
```

直接打开测试用例目录：

```bash
./scripts/launch-guest-app-linux.sh \
  /usr/local/bin/thunar /home/spatialdesktop/SpatialStudioTestCases
```

Thunar 当前保证 Linux home/rootfs 内的基础文件操作；未安装 `gvfs`/`tumbler`，因此不承诺
回收站、远程文件系统、可移动设备挂载或缩略图服务。

## Mousepad 文本编辑器

打开空白轻量级窗口编辑器：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad
```

复制并打开 UTF-8 测试文本：

```bash
export LOCAL_PATH='test-cases/text/utf8-sample.txt'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad "$FILE_PATH"
```

未安装可选 `gspell` 插件，因此不承诺拼写检查；UTF-8 中英文打开、编辑和保存已在 Debug
真机验证。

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
export URL='https://www.baidu.com/'
./scripts/launch-guest-app-linux.sh /usr/bin/chromium "$URL"
```
