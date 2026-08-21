# PICO 空间 Linux 应用真机验证记录

> 设备：PICO Swan / B3110  
> 连接方式：USB ADB；部分 guest 诊断经 ADB forward 到 Termux SSH  
> 首次记录：2026-08-13  
> 本文只记录可复现的设备事实；推导和最终选型见 `docs/research/technical-route-analysis.md`。

## 1. 验证状态

|编号|项目|状态|当前结论|
|---|---|---|---|
|B0|设备/系统基线|通过|Android 16/API 36、PICO OS 6.1.0、user/release-keys、SELinux Enforcing、4 KB page、arm64-only|
|B1|真实 release 应用域|通过|targetSdk 36、`debuggable=false` 的进程运行于 `untrusted_app`，不是 `runas_app`|
|B2|KGSL 权限|通过|release `untrusted_app` 可 open `/dev/kgsl-3d0`，有效 `DEVICE_GETPROPERTY` ioctl 返回成功|
|B3|DRM render node|不允许，结论已确定|节点虽为 0666，release 应用 open `/dev/dri/renderD128` 返回 EACCES；主 GPU 路线必须走 KGSL|
|B4|dma-heap|部分通过|标准 `/dev/dma_heap/system` 可 allocate+mmap；QCOM 私有 system/display heap 被拒绝|
|B5|PRoot ptrace 前置|通过|同 UID 子进程 `PTRACE_TRACEME/CONT` 成功|
|B6|PRoot seccomp selective-trace 前置|通过|`PTRACE_O_TRACESECCOMP` + `SECCOMP_RET_TRACE` 成功收到事件|
|B7|Android W^X/打包执行边界|通过|APK `nativeLibraryDir` 中 ELF 可执行；复制到可写 app data 后即使 chmod 也 EACCES|
|G0|独立 PRoot + guest glibc ELF|通过|独立 PRoot/loader 与最小 Arch 动态程序已打入 release APK；`true` 与 Bash 均退出 0，不依赖 Termux|
|G1|多 Spatial WindowContainer + 独立 Surface|通过|一个 SDK 6.0.0 应用创建主窗口及两个同类型子窗口；三者均为 1920×1080，两个子窗口拥有不同 Activity、Task 与 Surface/BufferQueue|
|G2|Smithay + wl_shm 协议核心|通过|Android ARM64 Smithay 服务端接收 `xdg_toplevel`、发送 1920×1080 configure，并读取客户端提交的 ARGB8888 像素；与 G1 Surface 的最终 renderer 拼接留到正式实现|
|G3|Turnip Wayland WSI + Zink|部分穿透，未通过出图 Gate|Mesa 26.1.6 已在 Arch guest 构建出 KGSL Turnip + Wayland WSI + EGL/Zink；新 ICD 可声明 `VK_KHR_wayland_surface` 并选择 Adreno 840，`vkcube` 已连接 Smithay/创建 toplevel，但在首个可观察 buffer commit 前崩溃；最小 compositor 尚无 linux-dmabuf/同步/host importer，真实出图移入 Phase 4 首要 Gate|
|G4|dma-buf→Android/PICO|移入开发阶段|标准 system heap 可用是正面信号，但不能替代跨驱动导入测试；本轮不把性能上限验证扩展成产品实现|

## 2. 设备基线（2026-08-13）

```text
ADB serial: PB331XPGL6150029G
manufacturer/model/device: Pico / B3110 / swan
Android: 16 (API 36)
security patch: 2026-05-01
build: Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/78:user/release-keys
verified boot: green
ro.debuggable: 0
SELinux: Enforcing
kernel: 6.12.58-android16-6-maybe-dirty-4k, PREEMPT, aarch64
page size: 4096
ABI: arm64-v8a only
RAM: 15,770,392 KiB
/data: 925 GiB total, 825 GiB available at measurement time
PICO ROM/PUI observed in system telemetry: 6.1.0
```

设备节点：

```text
/dev/kgsl-3d0       0666  u:object_r:gpu_device:s0
/dev/dri/renderD128 0666  u:object_r:graphics_device:s0
/dev/dma_heap/system              0444 u:object_r:dmabuf_system_heap_device:s0
/dev/dma_heap/qcom,system         0444 u:object_r:vendor_dmabuf_system_heap_device:s0
/dev/dma_heap/qcom,display        0444 u:object_r:vendor_dmabuf_display_heap_device:s0
```

注意：Unix mode 不是最终权限结论，B2～B4 以实际 release 应用 open/ioctl 为准。

## 3. 实验连接与复现方法

### 3.1 主机与设备连接

本轮主机为 Windows，设备通过 USB 有线连接。打开 PICO 开发者选项和 USB 调试后，先确认只操作目标 serial：

```powershell
adb devices -l
adb -s PB331XPGL6150029G shell getprop ro.build.version.release
adb -s PB331XPGL6150029G shell getprop ro.build.version.sdk
adb -s PB331XPGL6150029G shell getenforce
```

若同时连接模拟器/其它 Android 设备，后续所有命令必须带 `-s <serial>`。本轮没有使用 PICO Emulator 或 Spatial Editor；窗口、权限、GPU 和性能事实均来自真机。

### 3.2 APK 构建、安装与证据采集

每个关键 Android Gate 都使用 release、非 debug、targetSdk 36、arm64-v8a APK。通用步骤是：

```powershell
# 在对应临时工程中用 Gradle Wrapper 构建 release
.\gradlew.bat assembleRelease

# 安装并清空旧日志
adb -s PB331XPGL6150029G install -r <release-apk>
adb -s PB331XPGL6150029G logcat -c

# 启动后采集应用日志、包属性和窗口/Surface 状态
adb -s PB331XPGL6150029G logcat -d
adb -s PB331XPGL6150029G shell dumpsys package <package>
adb -s PB331XPGL6150029G shell dumpsys activity activities
adb -s PB331XPGL6150029G shell dumpsys SurfaceFlinger
```

判定时同时保存应用事件与系统事实。例如 G1 不只相信应用打印的 `Surface` 地址，还核对 PICO container、Android task/Activity、Surface/BufferQueue 和材质属性。临时 probe 源码、APK 和构建目录在结论写入本文后已删除；正式开发应按各 phase 重新建立最小、可审查的自动测试，不能依赖已删除探针。

### 3.3 Termux SSH 辅助诊断

Termux 只用于调研期检查用户已有的 Arch/Turnip 环境，**不属于产品依赖，也未用于证明 G0 的独立 PRoot**。设备上启动 `sshd` 后，主机把本地 8022 转发到设备 8022：

```powershell
adb -s PB331XPGL6150029G forward tcp:8022 tcp:8022
ssh -p 8022 <android-app-user>@127.0.0.1
```

用户名可在 Termux 中运行 `whoami` 获取。本文不保存实验密码；推荐后续使用临时 SSH key，并在结束后删除 key、停止 sshd 和移除 forward。若只需通过 ADB 启动 Termux UI，可打开 Termux Activity 后手动执行 `sshd`，无需修改 `allow-external-apps`。

guest 命令经用户已有 `proot-distro login archlinuxarm -- ...` 执行。必须注意 PRoot-Distro 可能把 Termux prefix 追加到 guest PATH：本轮 Mesa 首次重建正因 Arch 缺少 `/usr/bin/pkg-config`，误调用 Termux/Bionic `pkg-config`，把 `/data/data/com.termux/files/usr/include` 混入 glibc 编译而失败。重试时安装 guest 自己的 `pkgconf`，并显式设置：

```text
PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin
PKG_CONFIG=/usr/bin/pkg-config
PKG_CONFIG_LIBDIR=/usr/lib/pkgconfig:/usr/share/pkgconfig
PKG_CONFIG_PATH unset
```

正式项目不得在设备内构建 Mesa；这里的过程只用于验证构建选项，产物应由隔离、可复现的构建环境生成。

### 3.4 清理方法

结论记录后应：卸载所有 `dev.spatialdesktop.*probe`/bridge 临时包；删除主机 `device-probes/`、截图、源码、APK、下载和 Gradle/Cargo 构建物；删除 Termux home 的测试脚本/二进制/日志；删除 guest 临时 Mesa build/prefix 与仅为实验安装的包；恢复实验前 mirrorlist；移除 ADB forward 并停止 sshd。当时 `SwanTest/` 被当作正式模板保留；产品基线已迁到 `SpatialStudio/`，该模板目录现已删除。

## 4. Release Boundary Probe

探针曾位于临时 `device-probes/release-boundary-probe/`，结论固化后按清理要求删除。

APK 属性经设备 `dumpsys package` 确认：

```text
package: dev.spatialdesktop.probe
versionCode: 1
minSdk: 24
targetSdk: 36
extractNativeLibs: true
primaryCpuAbi: arm64-v8a
flags: [HAS_CODE ALLOW_CLEAR_USER_DATA]
```

`flags` 中没有 `DEBUGGABLE`。探针进程实测：

```text
uid=10181
SELinux context=u:r:untrusted_app:s0:c181,c256,c512,c768
Seccomp=2
Seccomp_filters=1
NoNewPrivs=0
page_size=4096
```

### 4.1 GPU 和内存节点

```text
kgsl_open=ok
kgsl_getproperty=rc:0 errno=0
device_id=1
chip_id=0x44050a31
mmu=1

drm_open=error errno=13:Permission denied

dma_heap /dev/dma_heap/system:
  open=ok alloc=ok mmap=ok
dma_heap /dev/dma_heap/qcom,system:
  open=error errno=13
dma_heap /dev/dma_heap/qcom,display:
  open=error errno=13
```

结论：原调研中“KGSL 可达”的结论现已在真正 release `untrusted_app` 域复现，不再依赖 `run-as`。DRM/MSM 后端不可用；Mesa 必须构建 Turnip KGSL。标准 system dma-heap 可用于后续通用 dma-buf probe，但不能假定 QCOM 私有显示 heap 可用。

### 4.2 Ptrace 与 seccomp 加速前置

```text
ptrace_basic:
  child PTRACE_TRACEME -> SIGSTOP
  parent PTRACE_CONT -> success
  child exit=41

seccomp_trace:
  parent PTRACE_SETOPTIONS(PTRACE_O_TRACESECCOMP) -> success
  child installs BPF filter returning SECCOMP_RET_TRACE for getppid
  parent observed PTRACE_EVENT_SECCOMP=1
  child exit=43
```

结论：Termux PRoot 分支的 selective syscall tracing 在该内核和普通应用域具备所需的 ptrace/seccomp 机制。是否能完整运行 PRoot 仍由 G0 的真实二进制和 loader 决定，不能仅凭本探针标记 G0 完成。

### 4.3 Android 可执行文件边界

同一个 NDK PIE ELF 被放在两处执行：

```text
nativeLibraryDir/libexecprobe.so:
  started, exit=42
  child SELinux context remains u:r:untrusted_app

/data/user/0/dev.spatialdesktop.probe/files/execprobe-copy:
  copy=ok
  chmod executable=true
  ProcessBuilder start -> EACCES
```

结论：独立 PRoot 主程序和 loader 必须打包为 APK native libraries 并设置 `extractNativeLibs=true`；不能首次启动时把 PRoot executable 解压到 filesDir 再直接 exec。Guest ELF 则必须由 PRoot loader 映射/接管，而不是让内核直接执行 app data 中的文件。

## 5. 同时观察到的 PICO 窗口事实

普通 Android Activity 启动后，PICO OS 仍将它放入 Shared Space 的平面容器，系统日志显示：

```text
container id=24
type=window_group
life=foreground
size=(1080,1920,1280)
density=400
visible/focus/sighted/staged 状态可观测
PICO WorldSpace version=10.7.8
PUI version=6.1.0
```

这证明普通 Android Surface 能被 PICO 空间系统承载，但它本身不等价于 G1；正式 Spatial SDK 多窗口验证见下一节。

## 6. G1：PICO Spatial SDK 多窗口与独立 Surface

验证工程曾位于临时 `device-probes/pico-multiwindow-probe/`，结论固化后删除。以下给出足以重建实验的配置与操作逻辑。

构建矩阵严格采用 PICO 6.0 官方建议基线：

```text
PICO Spatial SDK BOM: 6.0.0
Gradle: 8.10.2
Android Gradle Plugin: 8.8.0
Kotlin / Compose Compiler plugin: 2.0.21
JDK: Temurin 17.0.20
compileSdk / targetSdk: 36 / 36
ABI: arm64-v8a
```

PICO 6.0.0 BOM、AAR 和源码包均可从官方文档给出的 Volcengine Maven 仓库公开解析，不要求 Android Studio PICO Plugin 或登录态。验证工程只引入 Core、UI Platform 和 UI Foundation，没有引入 Spatial Editor/3D 资源模块。

### 6.1 多实例行为

主窗口自动连续调用两次 `openWindowContainer`，使用同一个容器 ID `spatialdesktop-linux-app`，但分别传入 `tag=linux-1` 与 `tag=linux-2`。实测生成：

|角色|PICO container ID|Android task|Activity 实例|tag|
|---|---:|---:|---|---|
|主窗口|44|61|`LaunchActivity@741e537`|无|
|Linux 子窗口 1|45|63|`ProbeWindowActivity@9dd334b`|`linux-1`|
|Linux 子窗口 2|46|65|`ProbeWindowActivity@17a46c0`|`linux-2`|

三个容器由同一个 Android 进程承载，但 Activity、Task、焦点状态相互独立。PICO 系统记录两个子窗口的 `callerContainerId=44`、`callerPkg=dev.spatialdesktop.g1probe`，即 SDK/系统自身已经保留“从哪个容器打开”的关系；应用传入的 `parent_id=main` 仍应作为稳定业务 ID 保存，避免依赖会跨重启变化的系统数字 container ID。

### 6.2 1920×1080 与 Spatial density

真机向 Spatial 应用提供的 density 是 2.0 / 320 dpi，不是普通 Android 窗口通过 `wm density` 观察到的 2.5 / 400 dpi。`WindowContainerSize` 会把 dp 乘以 Spatial density，因此正确配置是：

```text
960×540 dp × 2.0 = 1920×1080 px
```

修正后，主窗口与两个 Linux 子窗口的 Activity `viewPx`、PICO `SpatialContainerInfo.size` 均为 1920×1080；PICO 性能日志也报告 `window_size_start/end=1920x1080`。这说明最终实现不能从全局 `wm density` 静态推导容器尺寸，必须在 Spatial Application 初始化后读取实际 density，或对本设备/SDK 版本采用经验证的 960×540 dp 配置并在启动日志中校验结果。

### 6.3 独立 Surface / BufferQueue

每个 Linux 子窗口包含一个 `SurfaceView`，固定 buffer size 为 1920×1080。日志显示：

```text
linux-1:
  Surface native object = -5476376651778340480
  view/frame/buffer = 1920×1080 / 1920×1080 / 1920×1080

linux-2:
  Surface native object = -5476376651778282800
  view/frame/buffer = 1920×1080 / 1920×1080 / 1920×1080
```

两者 native Surface 对象不同，且各自完成 `surfaceCreated` / `surfaceChanged` 与绘制提交。由此 G1 可以判定：一个 PICO Spatial 应用能够同时为多个 Linux 顶层窗口提供独立 Android Surface；后续 Smithay/renderer 可以按 Linux toplevel 到 Surface 的一对一映射设计。

### 6.4 毛玻璃策略

PICO 系统层 `SpaceWindowAttributes` 实测：

```text
container 44 spatialdesktop-main:      materialBgType=1
container 45 spatialdesktop-linux-app: materialBgType=0
container 46 spatialdesktop-linux-app: materialBgType=0
```

因此“默认主窗口使用 PICO 毛玻璃、Linux 应用窗口关闭毛玻璃”的要求已在系统属性层验证，不只是 DSL 配置层推断。

## 7. G0：独立 PRoot + 最小 Arch Linux ARM64

验证工程曾位于临时 `device-probes/g0-proot/`，结论固化后删除。

APK 为 `targetSdk 36`、`debuggable=false`，没有安装或调用 Termux。PRoot 主程序和 loader 作为 APK 原生库解压到 `nativeLibraryDir`；guest 文件位于应用私有目录，由 PRoot 接管执行。为避免调研阶段打包完整约数百 MB rootfs，探针仅从 Arch Linux ARM 官方包抽取 glibc、coreutils、Bash、readline、ncurses 的必要文件。

真机结果：

```text
rootfs_extract=ok files=6
proot_main exists=true executable=true
proot_loader exists=true executable=true
proot accelerator: process_vm = no, seccomp_filter = yes
arch_true exit=0 elapsed≈101ms
arch_bash exit=0 elapsed≈100ms
G0_BASH_OK machine=aarch64-unknown-linux-gnu home=/root
```

关闭 seccomp selective-trace 的对照运行也成功。由此可判定 Android release 应用域、APK 执行边界、独立 PRoot loader 与 Arch glibc 动态链接链路成立。正式产品仍应使用用户指定的官方 `ArchLinuxARM-aarch64-latest.tar.gz`，此探针不替代完整 rootfs 安装与升级测试。

## 8. G2：Android 原生 Smithay + Wayland 协议核心

验证工程曾位于临时 `device-probes/g2-smithay/`，结论固化后删除。

探针将 Smithay 0.5 的最小 Wayland frontend 交叉编译为 Android ARM64 原生程序，不启用 DRM、GBM、libinput、X11 或桌面环境。测试客户端直接使用 `wayland-client` 核心协议，以应用私有普通文件建立 `wl_shm_pool`，不依赖 Linux 桌面光标/主题层。APK 同样为 `targetSdk 36`、`debuggable=false`。

真机结果：

```text
native_exec=true length=1160680
exit=0 elapsed_ms=31
G2_SERVER_READY
G2_SERVER_CLIENT initialized
G2_SERVER_TOPLEVEL configured=1920x1080
G2_CLIENT_SHM_COMMIT size=64x64 argb8888=true
G2_SERVER_SHM width=64 height=64 stride=256 format=Argb8888 len=16384
G2_SMITHAY_OK toplevel=true wl_shm=true commits=2
first_pixel=Some([51, 102, 153, 255])
```

这证明 Smithay 服务端、Wayland socket、`xdg_shell` 状态机、configure/commit 与 `wl_shm` 像素传递均可在 PICO 的普通 Android 应用域中运行。需要精确区分：本探针读取了 buffer，但没有把 Smithay renderer 与 G1 的 Android `Surface` 在同一个程序中拼接；G1 已独立证明 PICO 多窗口 Surface，Local Desktop 上游提供 Android EGL/Smithay 的公开参考。对本轮“大致可行”判断已足够，但最终 `ANativeWindow`/EGL renderer 接线仍属于 Phase 3 的首个集成任务，不能把本结果表述成完整 Linux 窗口已经显示在 PICO Surface。

## 9. G3：Mesa Wayland WSI/Zink 部分穿透

### 9.1 原有 guest 驱动边界

用户已有 Arch guest 中：

```text
mesa / vulkan-tools: 26.1.6 / 1.4.350.1
custom ICD: /usr/local/share/vulkan/icd.d/kgsl_freedreno.json
custom driver: /usr/local/lib/libvulkan_freedreno.so
GPU: Adreno (TM) 840, chip/device 0x44050a31
```

检查 `/tmp/mesa-26.1.6/build` 的 Meson 配置发现原自建驱动为 `platforms=[]`、`egl=disabled`、`opengl=false`、`gallium-drivers=[]`、`vulkan-drivers=freedreno`、`freedreno-kmds=kgsl`。所以它能枚举/创建 Vulkan device，但没有 Wayland surface、EGL 或 Zink；原 ICD 运行 `vkcube --wsi wayland` 报缺少 `VK_KHR_surface` 是配置边界，不是 PICO GPU 权限回归。

Termux 原生 Mesa 26.0.6 另行验证得到 Vulkan 1.4.358、Turnip/Adreno 840，并声明 `VK_KHR_wayland_surface` rev6。它只能作为 Android/Termux 生态参考，不能成为产品依赖。

### 9.2 临时 Mesa 重建

在不覆盖 `/usr/local` 的独立 `/opt/g3-mesa` 前缀，以如下方向成功完成 Mesa 26.1.6 release 构建（1287/1287 targets）：

```text
platforms=wayland
vulkan-drivers=freedreno
freedreno-kmds=kgsl
gallium-drivers=zink
egl=enabled, opengl=true, gles2=enabled
glx=disabled, llvm=disabled, gbm=disabled
```

产物包含 `libvulkan_freedreno.so`、`libgallium-26.1.6.so`、`libEGL_mesa.so`、Vulkan ICD JSON 和 EGL vendor JSON。新 ICD 的 `vulkaninfo --summary` 实测：

```text
VK_KHR_surface revision 25
VK_KHR_wayland_surface revision 6
deviceName = Adreno (TM) 840
driverName = turnip Mesa driver
driverInfo = Mesa 26.1.6
deviceID = 0x44050a31
```

### 9.3 最小 Wayland 运行结果与停止线

将 G2 Smithay 以外部 client 模式运行在 Termux 应用域，Arch guest 通过绑定可见的同一 Unix socket 启动新 ICD 的 `vkcube --wsi wayland`。结果：

```text
Smithay: client initialized
Smithay: xdg_toplevel configured=1920x1080
vkcube: Selected GPU 0: Adreno (TM) 840, type: IntegratedGpu
vkcube: Segmentation fault before first observable buffer commit
```

这次实验已穿过“guest Mesa 无 WSI”“无法连接 Android 侧 Wayland socket”“选到软件 renderer”三道不确定性，但**没有真实出图，因此 G3 不能标为通过**。当前 G2 server 只实现 `wl_shm`/xdg-shell，没有产品级 `zwp_linux_dmabuf_v1`、format/modifier feedback、fence/sync、host importer 或 PICO Surface renderer；继续补这些内容就进入 Phase 4 正式实现，而不再是轻量调研。

本轮停止在此处。崩溃可能来自缺少完整 GPU buffer/sync 协议、临时在设备内构建/混用系统 loader 的组合问题，需在 Phase 4 用可复现 Mesa 产物、产品 Smithay linux-dmabuf backend、符号化崩溃和分阶段 WSI 日志定位，不能现在凭单一现象归因。

## 10. 调研期最终结论与下一步

1. G0 独立 PRoot/Arch、G1 PICO 多 Surface、G2 Wayland 协议核心均已在 release 真机域通过，主架构大致可行。
2. G3 已证明正确 Mesa 组合可构建、Wayland surface extension 可用、Turnip 可在连接 Smithay 后选择 Adreno 840，但尚未证明 swapchain→buffer commit→PICO 出图。
3. 正式开发按 `docs/progress/phases/phase-1.md` 开始；G3/G4 是 Phase 4 首要阻断 Gate，不能在进度中写成完成。
4. dma-buf/同步/host importer、长稳/热、多窗口完整语义、XWayland 和应用发现均不在本轮继续实现。
5. PICO Spatial Editor/Emulator 未用于本轮验证，也不作为命令行构建依赖。

