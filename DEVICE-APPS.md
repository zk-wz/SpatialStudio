# SpatialStudio 真机应用

本指南用于在真机上启动管理页和应用。所有命令从项目根目录的 WSL2/Linux Bash 执行。

## 公共前提

- 按[本机配置指南](CONFIGURATION.md)配置连接并填写 `device.serial`，在头显上允许 USB 调试。
- 按 [README](README.md#构建与验证)构建、安装 Debug，并完成 rootfs 安装；下方启动入口仅用于 Debug。
- foot 和宿主播放器随 APK 提供，其它应用先按下方步骤安装。

## 公共准备

### 初始化设备变量

在执行下方 ADB 命令的终端中初始化变量，并检查设备连接：

```bash
export ADB="$PWD/scripts/adb-linux.sh"
export SERIAL="$(./scripts/config-linux.sh get device.serial)"
export PKG='com.zkwz.spatialstudio'
export RUNTIME_SERVICE="$PKG/.supervisor.RuntimeProbeService"
"$ADB" devices -l
```

没有设备条目时，按[ADB 连接说明](CONFIGURATION.md#adb-连接)检查。

### 准备测试文件

按[测试集指南](TEST-CASES.md)生成素材并上传到 `device`。

### 安装需要的应用

先按[应用中心指南](APP-CENTER.md)搭建本地供给，再启动服务并连接设备：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
```

按需要执行下列安装命令，也可在应用中心直接安装：

```bash
./scripts/provision-test-apps-linux.sh device
python3 scripts/appcenter_device_gate.py --app thunar --mode install
python3 scripts/appcenter_device_gate.py --app gimp --mode install
python3 scripts/appcenter_device_gate.py --app mpv --mode install
python3 scripts/appcenter_device_gate.py --app imv --mode install
python3 scripts/appcenter_device_gate.py --app libreoffice-writer --mode install
python3 scripts/appcenter_device_gate.py --app chromium --mode install
```

`provision-test-apps-linux.sh device` 默认安装 Mousepad。Writer、Calc、Impress 共用一个套件，安装一次出现三个入口，卸载任一项会移除整个套件。

## 主窗口与运行时

启动 SpatialStudio 管理页：

```bash
export ACTIVITY="$PKG/.platform.LaunchActivity"
"$ADB" -s "$SERIAL" shell am start -n "$ACTIVITY"
```

可选：提前启动 Linux 图形运行时。应用启动脚本也会自动启动运行时。

```bash
export ACTION="$PKG.action.service.START_RUNTIME"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

## 应用启动

下列文件路径均指向已上传的测试集。宿主播放器使用应用私有目录内的相对路径，Linux 应用使用 `/home/spatialdesktop/` 下的绝对路径。

### foot（终端）

```bash
export ACTION="$PKG.action.service.LAUNCH_TERMINAL"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

### SpatialStudio 媒体播放器

```bash
export FILE_PATH='linux/home/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/open-media-player-linux.sh "$FILE_PATH" 'BigBuckBunny-1080p60'
```

### mpv（视频播放器）

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/launch-guest-app-linux.sh /usr/bin/mpv --player-operation-mode=pseudo-gui -- "$FILE_PATH"
```

### imv（图片查看器）

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/images/real/landscape-gosaikunda-snow.jpg'
./scripts/launch-guest-app-linux.sh /usr/bin/imv "$FILE_PATH"
```

### GIMP（图像编辑器）

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/images/real/portrait-mountain-road.jpg'
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash "$FILE_PATH"
```

当前未包含 PostScript/FITS、JavaScript 脚本、增强打印和远程 URI 所需的可选依赖。

### Thunar（文件管理器）

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/thunar /home/spatialdesktop
```

打开测试目录：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/thunar /home/spatialdesktop/SpatialStudioTestCases
```

### Mousepad（文本编辑器）

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/text/utf8-sample.txt'
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad "$FILE_PATH"
```

当前未安装拼写检查插件。

### LibreOffice Calc

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/spreadsheets/calc-sample.ods'
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc "$FILE_PATH"
```

### LibreOffice Impress

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/presentations/impress-sample.odp'
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress "$FILE_PATH"
```

### LibreOffice Writer

启动：

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter
```

打开测试文件：

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/documents/writer-sample.odt'
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter "$FILE_PATH"
```

### Chromium（浏览器）

```bash
export URL='https://www.baidu.com/'
./scripts/launch-guest-app-linux.sh /usr/bin/chromium "$URL"
```
