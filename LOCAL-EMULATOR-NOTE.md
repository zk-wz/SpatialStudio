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

在项目根目录执行一次：

```bash
./scripts/bootstrap-local-emulator-gui-linux.sh
```

该命令只把 Weston 安装到项目内 gitignored 的 `tools/arch-host/`，通过签名仓库执行
完整 `pacman -Syu`；不会把 Weston 装进 APK 或 AArch64 客体。

## 启动方法（WSL 终端）

先在同一个 WSL 终端中验证 XLaunch 已经可用：

```bash
xclock
```

`xclock` 能在 Windows 桌面显示窗口，即表示当前 shell 的标准 `DISPLAY` 和 XLaunch
连接满足启动条件。关闭 `xclock` 后直接执行；模拟器只读取这个标准 `DISPLAY`，没有
额外的项目专用显示变量：

```bash
./scripts/local-emulator-linux.sh gui
```

默认读取：

```text
SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
```

若要复现另一个 APK，把 APK 放在项目内（例如 `downloads/apk/`），再启动：

```bash
export LOCAL_EMULATOR_APK="$PWD/downloads/apk/app-debug.apk"
./scripts/local-emulator-linux.sh gui
```

启动器会记录 APK SHA、rootfs SHA、guest-base SHA、是否匹配项目 manifest、QEMU 与共享
目录到 `tmp/benchmark-emulator/state.json`。关闭自动打开的 foot 终端即可结束 Weston
和本地模拟器。

Gradle `clean` 删除默认 Debug APK 后，启动器可以继续使用上次从该 APK 提取的缓存；
复用前会按 `state.json` 校验 rootfs、guest-base 和 guest-init 三项 SHA。显式设置
`LOCAL_EMULATOR_APK` 时不会回退到旧缓存：路径缺失或 APK 资产不完整会直接报告具体项。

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
先关闭 GUI，并在 WSL 执行一次：

```bash
./scripts/local-emulator-linux.sh root /usr/bin/pacman \
  -Syu --needed mpv libreoffice-fresh chromium
```

这会修改本地模拟器的持久 rootfs，使其不再是“仅含 APK 初始软件集”的状态；不会修改
APK 或真机。安装完成后，下面所有打开软件的命令仍只在客体终端执行。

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
/usr/bin/mpv --no-config --vo=gpu-next --gpu-api=opengl \
  --gpu-context=wayland --hwdec=no -- \
  "$HOME/SpatialStudioTestCases/videos/open-movie/big-buck-bunny-1080p60-30s.mp4" &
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
