# SpatialStudio 真机应用

本指南用于在已安装的 Debug APK 上启动主窗口和应用。所有命令从项目根目录的 WSL2/Linux Bash 执行；后面的应用章节共用以下环境和测试文件。

## 公共前提

- 按 [本机配置指南](CONFIGURATION.md) 准备 `spatialstudio.local.toml`，连接头显并开启 USB 调试。
- 按 [README](README.md#构建与验证) 构建、安装 Debug，并完成 rootfs 安装。
- 使用显式 `-s` 的 ADB 命令前，在本机配置中填写 `device.serial`；这些启动入口不适用于 Release。
- foot 和宿主播放器由 APK 提供；其它应用必须先实际安装。本文命令不表示应用的全部功能已经验收，版本与审核状态见客户端版本清单和 [Phase 6.3](docs/progress/phases/phase-6.3.md)。
- Agent执行安装尝试、功能验证或故障处理时使用[应用安装与验证skill](.agents/skills/spatial-app-deployment/SKILL.md)；先汇总证据并确定实机支持范围，按[统一问题格式](docs/progress/todo-format.md#应用问题记录)更新进展。能力范围内的缺陷在实际责任层修复，缺少宿主能力时记录受限；解决记录原位保留供审核，普通打开不触发额外测试。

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

没有设备条目时，先运行 `./scripts/config-linux.sh validate`，再检查本机配置中的 ADB 模式、路径、地址、端口和设备序列号；不要修改 `scripts/adb-linux.sh`。

### 准备测试文件

首次使用时生成测试集，并统一上传到设备：

```bash
./scripts/init-test-cases.sh
./scripts/push-test-case-linux.sh device diff
```

初始化会删除旧的本地生成目录。新增文件使用 `device diff`；更新同名文件使用指定路径替换；整体重建目标使用 `device all`。命令和删除范围见 [测试集指南](TEST-CASES.md)。

### 安装需要的应用

应用中心使用当前签名目录和每应用或套件一个完整依赖 `tar.gz`。分发频道、客户端审核状态与 APK 构建类型分别维护；安装方式和版本规则见 [应用供给说明](AppCenterServer/apps/README.md)。

先配置并启动本地服务，再为设备建立连接：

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

`provision-test-apps-linux.sh device` 默认安装 Mousepad。Writer、Calc、Impress 共用 `libreoffice-fresh`，安装一次出现三个入口，卸载任一项移除整个套件。下载大小以当前制品为准，已校验的下载缓存可供重装复用。

应用图标随 APK 提供。共享入口包隐藏 Foot Client/Server 和 Avahi 浏览器，保留依赖文件；用户自装应用仍通过标准 desktop entry 被发现，用户 home 中同 ID 的入口可覆盖规则。

## 主窗口与运行时

启动 SpatialStudio 管理页：

```bash
export ACTIVITY="$PKG/.platform.LaunchActivity"
"$ADB" -s "$SERIAL" shell am start -n "$ACTIVITY"
```

可选：提前启动 Linux 图形运行时。后面的应用启动脚本也会确保运行时已启动，重复请求不会创建额外会话。

```bash
export ACTION="$PKG.action.service.START_RUNTIME"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

## 应用启动

下列文件路径均指向已上传的测试集。宿主播放器使用 app-private 相对路径，Linux 应用使用 `/home/spatialdesktop/` 下的绝对路径；不要互换这两种路径。

### foot（终端）

**用途：** 打开新的 Linux 终端窗口。

**启动命令：**

```bash
export ACTION="$PKG.action.service.LAUNCH_TERMINAL"
"$ADB" -s "$SERIAL" shell am startservice -n "$RUNTIME_SERVICE" -a "$ACTION"
```

### SpatialStudio 媒体播放器

**用途：** 用宿主播放器打开测试视频。

**打开测试文件：**

```bash
export FILE_PATH='linux/home/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/open-media-player-linux.sh "$FILE_PATH" 'BigBuckBunny-1080p60'
```

**注意事项：** 入口使用 Debug 的 RuntimeProbeService，并等待对应视频的真实 PLAYING 事件；只收到请求而未创建播放器时，脚本返回非零。Debug 后端使用 Host libmpv，优先 MediaCodec，否则使用 FFmpeg 软件解码，经 Android OpenGL/TextureView 显示。Release 暂用 MediaPlayer，不打包 libmpv。

### mpv（视频播放器）

**用途：** 用独立 Linux 播放器打开测试视频。

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4'
./scripts/launch-guest-app-linux.sh /usr/bin/mpv --player-operation-mode=pseudo-gui -- "$FILE_PATH"
```

**注意事项：** Linux mpv 使用 gpu-next 和 Turnip/Vulkan，经 L1 路径显示，不由宿主播放器接管。

### imv（图片查看器）

**用途：** 用原生 Wayland 查看器打开测试图片。

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/images/real/landscape-gosaikunda-snow.jpg'
./scripts/launch-guest-app-linux.sh /usr/bin/imv "$FILE_PATH"
```

**注意事项：** 需要文件参数；没有文件时正常结束不能证明窗口可用。应用中心的“打开”按钮禁用，文件关联启动保留。

### GIMP（图像编辑器）

**用途：** 打开空白编辑器，或编辑测试图片。

**启动命令：**

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/images/real/portrait-mountain-road.jpg'
./scripts/launch-guest-app-linux.sh /usr/local/bin/gimp --no-splash "$FILE_PATH"
```

**注意事项：** 未安装 Ghostscript、CFITSIO、GJS、Gutenprint、GVfs 等可选依赖，PostScript/FITS、JavaScript 脚本、增强打印和远程 URI 不在当前承诺范围。

### Thunar（文件管理器）

**用途：** 浏览 Linux home 或测试集目录。

**启动命令：**

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/thunar /home/spatialdesktop
```

**打开测试目录：**

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/thunar /home/spatialdesktop/SpatialStudioTestCases
```

### Mousepad（文本编辑器）

**用途：** 打开空白编辑器，或编辑 UTF-8 测试文本。

**启动命令：**

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/text/utf8-sample.txt'
./scripts/launch-guest-app-linux.sh /usr/local/bin/mousepad "$FILE_PATH"
```

**注意事项：** 未安装可选 gspell 插件，不承诺拼写检查。

### LibreOffice Calc

**用途：** 新建表格，或打开测试表格。

**启动命令：**

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/spreadsheets/calc-sample.ods'
./scripts/launch-guest-app-linux.sh /usr/local/bin/localc "$FILE_PATH"
```

### LibreOffice Impress

**用途：** 新建演示文稿，或打开测试演示文稿。

**启动命令：**

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/presentations/impress-sample.odp'
./scripts/launch-guest-app-linux.sh /usr/local/bin/loimpress "$FILE_PATH"
```

### LibreOffice Writer

**用途：** 新建文本文档，或打开测试文本文档。

**启动命令：**

```bash
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter
```

**打开测试文件：**

```bash
export FILE_PATH='/home/spatialdesktop/SpatialStudioTestCases/documents/writer-sample.odt'
./scripts/launch-guest-app-linux.sh /usr/local/bin/lowriter "$FILE_PATH"
```

### Chromium（浏览器）

**用途：** 打开指定网页。

**启动命令：**

```bash
export URL='https://www.baidu.com/'
./scripts/launch-guest-app-linux.sh /usr/bin/chromium "$URL"
```

## 验证范围

启动命令被接收、窗口出现和代表性文件可用是不同结果。完整功能、GPU、性能和 Release 结果以 [应用中心验证](docs/research/appcenter-direct-links-validation-20261004.md) 及对应阶段记录为准；新版本不能继承旧版本的验证结论。应用中心准备启动期间会禁用同一入口的按钮，完成或失败后恢复。
