# SpatialStudio 测试应用启动 Note

以下命令全部在 **WSL2/Linux Bash** 中执行，适用于已安装的 **Debug APK**。首次使用先按 [CONFIG-NOTE.md](CONFIG-NOTE.md) 从参考文件复制并编辑 `spatialstudio.local.toml`。连接头显、开启 USB 调试，然后执行公共变量初始化：

```bash
export ADB="$PWD/scripts/adb-linux.sh"
export SERIAL="$(./scripts/config-linux.sh get device.serial)"
export PKG='com.zkwz.spatialstudio'
export RUNTIME_SERVICE="$PKG/.supervisor.RuntimeProbeService"

"$ADB" devices -l
```

如果没有设备条目，运行 `./scripts/config-linux.sh validate`，再检查 `spatialstudio.local.toml` 中的 `adb.mode`、ADB 路径、host/port 和 `device.serial`；不要修改 `scripts/adb-linux.sh`。下文直接使用 `-s "$SERIAL"`，因此执行这些直接 adb 命令前应在 config 中填写设备序列号。

拉取项目后，需要先按照 [TEST-CASES-NOTE.md](TEST-CASES-NOTE.md) 完成测试集构建。

## 安装项目候选

终端由 APK 离线提供。当前目录发布 Mousepad 0.7.0-1 testing 候选：

```bash
./scripts/provision-test-apps-linux.sh device
```

该入口经本地签名目录和 HTTPS 直链安装，不批量安装其它应用。
下方其它软件命令只适用于已经安装对应软件的开发环境；逐款发布/审核进度见
[Phase 6.3 TODO](docs/progress/phases/phase-6.3.md)，不能据启动命令存在推断可下载安装。

## SpatialStudio

启动项目主窗口：

```bash
export ACTIVITY="$PKG/.platform.LaunchActivity"
"$ADB" -s "$SERIAL" shell am start -n "$ACTIVITY"

# （可选）提前启动 Linux 图形运行时；后续应用启动脚本也会幂等确保它运行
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
./scripts/open-media-player-linux.sh "$FILE_PATH" 'BigBuckBunny-1080p60'
```

该入口只使用 Debug APK 的显式 `RuntimeProbeService`，并等待匹配视频的真实 `PLAYING` 事件；Service 命令被系统接收但播放器未创建时会返回非零，而不会把请求入队结果误报为成功。

## mpv

复制本地视频到设备并使用 mpv 打开：

```bash
export LOCAL_PATH='test-cases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh \
  /usr/bin/mpv --player-operation-mode=pseudo-gui -- "$FILE_PATH"
```

## 图片查看器

复制并使用原生 Wayland `imv` 打开测试图片：

```bash
export LOCAL_PATH='test-cases/images/real/landscape-gosaikunda-snow.jpg'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/bin/imv "$FILE_PATH"
```

## GIMP 图像编辑器

打开 GIMP 3 空白主窗口：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash
```

复制并编辑测试图片：

```bash
export LOCAL_PATH='test-cases/images/real/portrait-mountain-road.jpg'
./scripts/push-test-case-linux.sh "$LOCAL_PATH"
export FILE_PATH="/home/spatialdesktop/SpatialStudioTestCases/${LOCAL_PATH#test-cases/}"
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash "$FILE_PATH"
```

GIMP 3.2.4 的 PNG/画笔/XCF 在明确版本的 Debug 样本验证通过；当前发布版本完整审核待完成。未安装 Ghostscript、CFITSIO、GJS、Gutenprint、GVfs 等可选依赖，因此 PostScript/FITS、JavaScript 脚本、增强打印和远程 URI 不在当前承诺范围。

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

未安装可选 `gspell` 插件，因此不承诺拼写检查；当前候选的 UTF-8 编辑保存需用户验收。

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
