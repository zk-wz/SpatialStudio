# SpatialStudio 本地 GUI 模拟器 Note

本文件对应 `NOTE.md`：`NOTE.md` 面向 PICO 真机和 ADB，本文件只面向本地
WSL2 + XLaunch。启动之后，下文“客体终端命令”都直接在模拟器自动打开的 foot
终端中执行，不是 WSL 命令。

## 环境边界

本地环境是 AArch64 QEMU user-mode + PRoot（V1），使用所选 APK 内的
`rootfs-20260815.tar.zst`、`guest-base.tar.zst` 和 arm64 `guest-init`，并执行与
Android `RootfsManager` 相同的初始用户、配置和持久 home 供给。它适合验证软件安装、
命令、AArch64 构建、文件布局和 GUI 客户端行为；CPU、I/O、GPU、帧率、温度及 PICO
窗口成绩都不可与真机比较。

“与安卓端一致”具体指与传给启动器的 APK 初始资产一致。真机后来由用户安装的包、
修改过的 `/home/spatialdesktop` 和私有文件不在 APK 中，本地启动器不会连接设备读取或
自动复制它们。当前 Debug APK 初始包集包括 foot、foot-terminfo、字体、git、
base-devel、PulseAudio 和 yay；不预装 mpv、LibreOffice 或 Chromium。

## 一次性准备（WSL 终端）

在 Windows 启动并配置 XLaunch。本项目不替你设置 XLaunch 或 WSL 的 `DISPLAY`；
本模拟器使用 Weston 的 Pixman 软件渲染，不依赖 XLaunch OpenGL。

在项目根目录准备一次 GUI host：

```bash
./scripts/bootstrap-local-emulator-gui-linux.sh
```

该命令只把 Weston 安装到项目内 gitignored 的 `tools/arch-host/`，通过签名仓库执行
完整 `pacman -Syu`；不会把 Weston 装进 APK 或 AArch64 客体。

首次使用时，再显式从默认 Debug APK 导入客体文件系统：

```bash
./scripts/local-emulator-linux.sh import-apk
```

只有这条命令会读取并解压 APK。导入后的 rootfs 和持久 home 位于
`tmp/benchmark-emulator/`。

## 启动方法（WSL 终端）

先在同一个 WSL 终端中验证 XLaunch 已经可用：

```bash
xclock
```

启动模拟器

```bash
./scripts/local-emulator-linux.sh gui
```

`gui` 只启动上次导入的现有 rootfs/home，不检查、哈希或解压 APK。关闭终端和 Weston
不会重置客体；在终端、`root`、`exec` 或软件安装中产生的修改会留到下次启动。

## 从另一个 WSL 终端控制已运行的 GUI

保持第一个 WSL 终端中的 `gui` 命令运行，再新建一个 WSL 终端。若希望进入同一个客体
的交互 shell，执行：

```bash
./scripts/local-emulator-linux.sh gui-shell
```

这个 shell 仍显示在 WSL 终端中，支持正常复制粘贴，但已经带有运行中 Weston 的
`WAYLAND_DISPLAY`。此后可直接输入本文件“客体终端命令”一节的应用命令，应用窗口会
显示到 XLaunch。

不进入交互 shell 时，也可以从 WSL 直接传入一个客体程序及其参数：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/bin/lowriter \
  /home/spatialdesktop/SpatialStudioTestCases/documents/writer-sample.odt
```

`gui-exec` 使用直接 argv，不通过 `sh -c` 重新解释参数；命令默认等到应用退出。需要同时
控制多个长驻应用时可再开 WSL 终端。`gui-shell`/`gui-exec` 都要求第一个 `gui` 会话仍在
运行；GUI 已关闭时会明确拒绝，不会另起隐藏的 compositor。

默认读取：

```text
SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
```

若要复现另一个 APK，把 APK 放在项目内（例如 `downloads/apk/`），再显式重新导入：

```bash
./scripts/local-emulator-linux.sh import-apk \
  "$PWD/downloads/apk/app-debug.apk"
```

`import-apk` 会先在 staging 中构建并验证新 rootfs；成功后删除并替换现有 rootfs 和
持久 home，因此客体内安装的软件、配置、home 文件和旧 benchmark 结果都会被清除。
项目根的 `test-cases/` 是外部共享目录，不会被删除。导入器会把 APK SHA、rootfs SHA、
guest-base SHA、guest-init SHA 和 manifest 匹配状态写入
`tmp/benchmark-emulator/state.json`。APK 路径缺失或资产不完整时，旧文件系统不会被
替换。

无需窗口的 GUI 链路自检：

```bash
./scripts/local-emulator-linux.sh gui-smoke
```

XLaunch 已启动时，可以用短时可见窗口验证 DISPLAY，而不进入交互终端：

```bash
./scripts/local-emulator-linux.sh gui-x11-smoke
```

## 共享测试用例

项目的 `test-cases/` 每次启动都会直接映射为客体中的：

```text
/home/spatialdesktop/SpatialStudioTestCases
```

不需要 push、ADB 或复制。WSL 与客体看到的是同一批文件；客体对该目录的修改也会直接
修改项目 `test-cases/`，删除或覆盖前应确认目标。

## 可选软件安装（WSL 终端）

默认 APK 不包含 mpv、LibreOffice 或 Chromium。host PRoot 的 `-i 1000:1000` 可以
复现普通用户身份，但不能复现 Android 定制 PRoot + guest-init 降权时保留的 capability，
因此本地 user shell 中的 `su` 会在认证后报 `setuid failed`。如需测试这些可选软件，
在 WSL 执行一次：

```bash
./scripts/local-emulator-linux.sh install-packages \
  mpv libreoffice-fresh chromium
```

该命令验证 Arch Linux ARM 受信公钥，保持数据库/软件包签名策略，并执行完整
`pacman -Syu --needed`。这会修改本地模拟器的持久 rootfs，使其不再是“仅含 APK 初始
软件集”的状态；关闭并重新运行 `gui` 后仍会保留，直到再次运行 `import-apk`。它不会
修改 APK 或真机。安装完成后，下面所有打开软件的命令仍只在客体终端执行。

## 客体终端命令

以下命令全部在自动打开的 foot 中执行。

确认架构、镜像身份和共享目录：

```bash
uname -m
cat /etc/spatialstudio-benchmark-emulator.json
ls -la "$HOME/SpatialStudioTestCases"
```

再打开一个客体终端：

```bash
/usr/bin/foot --title='SpatialStudio guest terminal' &
```

列出初始 APK 软件集：

```bash
pacman -Q foot foot-terminfo git base-devel pulseaudio
/usr/local/bin/yay --version
```

运行便携基线：

```bash
cd "$HOME/spatial-benchmarks"
./run.sh list
BENCH_PROFILE=smoke ./run.sh target system/system-info
```

通过共享目录打开测试文件前，可以先确认相应软件是否存在：

```bash
for app in /usr/bin/mpv /usr/bin/localc /usr/bin/loimpress \
  /usr/bin/lowriter /usr/bin/chromium; do
  test -x "$app" && echo "$app: installed" || echo "$app: not installed"
done
```

安装后播放共享的 1080p 视频：

```bash
/usr/local/bin/mpv -- \
  "$HOME/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4" &
```

本地 `/usr/local/bin/mpv` 包装器只为模拟器选择 llvmpipe；其托管配置使用
OpenGL/Wayland、`gpu-sw=yes`、`hwdec=no`。从另一个 WSL 终端做有限 smoke 时可让它
呈现 3 帧后自行退出：

```bash
./scripts/local-emulator-linux.sh gui-exec /usr/local/bin/mpv --frames=3 -- \
  /home/spatialdesktop/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4
```

打开 Calc、Impress 和 Writer 测试用例：

```bash
SAL_USE_VCLPLUGIN=gtk3 /usr/bin/localc \
  "$HOME/SpatialStudioTestCases/spreadsheets/calc-sample.ods" &
SAL_USE_VCLPLUGIN=gtk3 /usr/bin/loimpress \
  "$HOME/SpatialStudioTestCases/presentations/impress-sample.odp" &
SAL_USE_VCLPLUGIN=gtk3 /usr/bin/lowriter \
  "$HOME/SpatialStudioTestCases/documents/writer-sample.odt" &
```

打开 Chromium：

```bash
/usr/bin/chromium --disable-gpu 'https://www.baidu.com/' &
```

这些图形应用通过本地 Weston/XLaunch 显示，只证明 GUI 命令和客户端路径有效；本地
软件渲染结果不能证明 PICO KGSL/Turnip/Zink、WindowContainer 或视频硬件解码性能。
