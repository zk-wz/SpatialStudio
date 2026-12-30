# 空间 Linux 应用技术路线

[运行时与平台兼容](README.md)

> 当前目标：PICO Space Pro / Android 16 API 36 / arm64-only。
> 执行范围见 [路线图](../../progress/roadmap.md)，设备结论见 [验证索引](../../evidence/README.md)。

## 架构

[四层架构与实现映射](../../design/ARCHITECTURE.md)是当前架构入口。应用生态（Application Ecosystem）通过共享空间（Spatial Window）与沉浸空间（Spatial Shell）两种形态使用同一会话。空间图形系统（Spatial Graphics）合成并呈现窗口，空间交互系统（Spatial Interaction）处理输入与焦点，基础服务（Spatial Services）提供软件、文件、音频和环境管理。

Linux 运行底座（Spatial Runtime）在应用权限内承载 Arch Linux ARM；空间能力底座（PICO Spatial SDK）提供系统窗口和沉浸场景。PRoot 是早期验证路径。产品不依赖外部终端应用、完整 Linux 桌面、systemd 或 DRM/KMS。真实 `xdg_toplevel` 取得稳定窗口身份，菜单与子表面按父树合成。会话控制与包服务各自维护版本化协议，结构化参数、稳定身份、代际和幂等关闭处理异步与乱序，日志不替代状态接口。

## GPU 与窗口

Guest Vulkan 走 Turnip/KGSL，桌面 OpenGL 走 Zink → Turnip；通用环境已有 Mesa 26.3.0 真机像素证据，Wine 扩展的私有驱动是[独立版本](wine/README.md)。Host 的 Smithay 合成器用 Android EGL/GLES 和系统 GPU 驱动输出 PICO Surface。G3-A/B 通过的是 L1：Host 等待 fence、mmap 线性缓冲、上传纹理、GPU 合成；不是软件光栅，也不是零拷贝。G4/L2 的阻断和固件边界见[真机原文](../../evidence/baseline/gpu.md#gate-结果)。

默认 buffer 1920×1080。自然尺寸、固定窗口、自由 resize 与媒体比例分别保留，
透明 frame 和内容小圆角在所有实际消费者落实。窗口/Surface generation 失效后不得使用
陈旧资源，正常关闭允许保存/拒绝，不把容器销毁当作应用已处理 close。

### Android 厂商 Vulkan 能否用于 Guest

**同机可以，现有 Arch 程序不能靠换库直接用。** `bs4pico` 的 Space Pro 真机记录证明了 Windows ARM64 游戏经 Bionic Wine、DXVK、Android 原生 Adreno 840 与 PICO OpenXR 实际游玩；其 Steam Frame 基准不是 PICO 性能对照。这里的可移植经验是把调用系统 Vulkan 的代码放在 Android ABI 一侧。工作台的调用方是 Arch glibc，SRT 处理系统调用和路径，不转换用户态动态链接器、TLS、线程生命周期、回调或图形窗口系统。即使架构同为 arm64、能看到 `/system`，Android 的[系统 Vulkan loader 与 Android WSI](https://source.android.com/docs/core/graphics/implement-vulkan)也不是可直接写进桌面 ICD JSON 的厂商库；`wl_surface` 不是 `ANativeWindow`，更不是 OpenXR swapchain。普通 Linux 窗仍须由同一 Smithay 合成 parent/popup/subsurface，不能让每个应用独占一套 Stage。

在 `bs4pico` 的 `docs/device-validation/20261128-game-graphics/RESULT.md`（revision 62）中，实玩进程的模块映射明确列出 `d3d11.dll`、`dxgi.dll`、系统 `libvulkan.so` 和 `vulkan.adreno.so`，Unity 同场报告 Qualcomm Adreno 840；没有匹配场景的 Turnip 对照。`patches/wine/android/0002-public-android-window-vulkan.patch` 用真实 `ANativeWindow` 创建 Android Vulkan surface；VR 则由 `bs4pico_xr` 将 DXVK 设备接入 PICO 的双眼交换链。这两条路径都不需要替一个已有的 glibc Wayland 客户端跨 ABI 交付像素，不能把该游戏的链路当成通用 Linux 图形后端。

|候选|支持它的实际证据|对本项目的判断|
|---|---|---|
|将一个可控生产者移到 Bionic|宿主已有 Android EGL 窗口输出；`bs4pico` 的游戏实玩是更强的原生 Vulkan 证据。|适合特定 Android 原生组件或有源码可移植的应用；不加速未修改的 Arch ELF，也不能替换本项目 QEMU/Wine、通用应用分发及窗口所有权。|
|glibc 同进程 ABI 桥，如 sysvk/libhybris|[Pixel 6a 上的无 root 实验](https://github.com/RandomCoderOrg/mesa-gfxstream/tree/tensor-g1/tensor-g1/hybris-vulkan)实际从 glibc PRoot 完成计算、绘制和 X11 显示；注明 Mali-G78、X11/DRI3、TLS/卸载修补，默认路径有服务端 GPU blit。|证明 **PRoot 并非原则上不能用厂商驱动**；未证明 Adreno 840、普通应用 UID、Android 16、Wayland/EGL 呈现及多进程稳定。不能引入跳过线程清理的规避或把 `/vendor` 私有 ABI 变成产品依赖。|
|glibc Vulkan 前端 + Bionic 渲染进程|[Vortek](https://github.com/brunodev85/vortek)公开的是 Winlator 客户端，服务端另承担格式/着色器等功能；[Venus](https://docs.mesa3d.org/drivers/venus.html)示范了 Vulkan 命令序列化，其 Android renderer 还要求 DRM format modifier，而既有 PICO Space Pro 资料未暴露此项。|若瓶颈值得做，优先研究这条隔离路线：Guest 前端把命令批量转发给 APK 内同 UID 的 Bionic 后端，由公开 loader 调厂商驱动；Wayland WSI 仍由前端负责。不能把 vtest 当作绕开 Host 扩展要求的开关，也不能把现成 Winlator 客户端当完整后端。需要解决扩展覆盖、映射内存、命令/回调和设备丢失。|

**先决定要省哪一次工作。** 厂商 Vulkan 若最终仍交给现有 L1，mmap、上传、合成目标和 Android 队列仍在。反之，即使不替换 Turnip，只要有证据证明双方能正确共享图像和 fence，也有机会单独消掉 L1 的 CPU 搬运。既有目标固件缺 EGL dma-buf import，Vulkan opaque FD 虽导入成功但双向内容错误，不能重试同一组合后按“创建成功”宣布打通。若走 Bionic 后端，可由该端分配适用 format/usage 的 [AHardwareBuffer](https://developer.android.com/ndk/reference/group/a-hardware-buffer)，用 [Vulkan AHB 互操作](https://docs.vulkan.org/refpages/latest/refpages/source/VK_ANDROID_external_memory_android_hardware_buffer.html)写入、以受管 `wl_buffer` 身份给 Smithay/Android EGL 采样，显式传 acquire/release fence；句柄共享不是端到端零拷贝证明。普通桌面 OpenGL 仍需 [Zink](https://docs.mesa3d.org/drivers/zink.html)等桌面 GL 实现；Android GLES 不是 GLX/桌面 GL 的替身。`wl_shm` 应用及纯 Android UI 不因换 Guest Vulkan 驱动直接受益。

**实验停止线。** 先用[共享/独占同窗采样](../../plans/performance/performance/analysis.md#31-shared-space-独立对照)区分 Guest 绘制、L1 上传与宿主呈现。出现可归属的 GPU 或上传瓶颈后才做隔离原型，不覆盖产品 ICD、不改 rootfs、不要求 root。第一步从真实 glibc 端提交一幅有帧序和非对称图案的图像，观察 Android 端实际驱动、执行和像素；不再单独验证已知的“Android 能枚举 Adreno”。第二步复用同一测试窗，验证真正的跨端图像、延迟 fence、槽位轮转、正确 alpha/方向、resize 和生产者退出；诊断读回只取证，不进入正常呈现。第三步在同固件、同分辨率及更新率下与 Turnip/L1 比 P95/掉帧、上传字节、IPC 和同步等待、Host+Guest PSS、可归属的图形内存与退场。只有单窗通过才追加子面/多窗、Zink 及实际 DXVK 应用；图像错误、保护边界不满足、只把拷贝搬到另一进程或收益不可分辨即停止推广。当前未实现或运行替代后端。

## 供给与包管理

固定基础镜像加[运行环境补丁](../../guides/PATCH-AND-APK-BUILD.md)提供 Linux 环境，首装不带可选 Wine。应用中心使用 APK 目录或已确认的 OTA 目录提供的 GitCode 直链。下载的是包含依赖的完整应用合集；客户端按[制品规则](../../guides/ARTIFACT-VALIDATION.md)核对完整归档与分卷的 SHA-256。解包后由固定包服务通过本地仓库和 libalpm 安装。受管启动策略由 APK 提供，下载服务不下发任意命令。

下载和 Guest 写入可独立推进，写入保持单事务。未知写入者或未确认的提交结果会阻止新写入，不以等待超时推断成功，不承诺原子回滚。

## 当前关键验证

应用的具体版本、权限和图形限制见[应用审核](../../work/apps/README.md)。Xwayland 按需接入，不能用单款应用成功启动证明通用兼容。Host libmpv 是独立媒体能力，不替代常规窗口的缓冲导入。持续性能、升级恢复和正式签名验收分别见[范围与验收](../../progress/roadmap.md)。

