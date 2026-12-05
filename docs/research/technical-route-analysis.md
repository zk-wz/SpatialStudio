# 空间 Linux 应用技术路线

> 当前目标：PICO Swan / Android 16 API 36 / arm64-only。
> 执行范围见 [路线图](../progress/roadmap.md)，设备结论见 [验证索引](device-validation.md)。

## 架构

单 APK 内独立 Arch Linux ARM PRoot + guest-init + Smithay/Wayland。
Android/PICO 负责显示、容器、输入和生命周期，Linux 应用运行于单个持久 guest 会话。
真实 xdg_toplevel 映射稳定 WindowId，popup/subsurface 和明确 parent 按父树合成。
不依赖 Termux App、完整 Linux desktop/systemd 或 DRM/KMS。

模块责任、依赖方向和稳定协议分别由模块 AGENTS、Gradle checkModuleBoundaries 和
`protocol/` 定义。会话控制 v7 与 PackageService v5 分别维护，未知 wire 版本拒绝。
结构化 argv、UUID 身份、generation 和幂等关闭处理跨层异步/乱序，日志不替代状态接口。

## GPU 与窗口

Guest Vulkan 走 Turnip/KGSL，桌面 OpenGL 走 Zink → Turnip；通用环境已有 Mesa 26.3.0 真机像素证据，Wine 扩展的私有驱动是[独立版本](wine-capability-delivery.md)。Host 的 Smithay 合成器用 Android EGL/GLES 和系统 GPU 驱动输出 PICO Surface。G3-A/B 通过的是 L1：Host 等待 fence、mmap 线性缓冲、上传纹理、GPU 合成；不是软件光栅，也不是零拷贝。G4/L2 的阻断和固件边界见[真机原文](device-validation-phase4.md#gate-结果)。

默认 buffer 1920×1080。自然尺寸、固定窗口、自由 resize 与媒体比例分别保留，
透明 frame 和内容小圆角在所有实际消费者落实。窗口/Surface generation 失效后不得使用
陈旧资源，正常关闭允许保存/拒绝，不把容器销毁当作应用已处理 close。

### Android 厂商 Vulkan 能否用于 Guest

**同机可以，现有 Arch 程序不能靠换库直接用。** `bs4pico` 的 Space Pro 真机记录证明了 Windows ARM64 游戏经 Bionic Wine、DXVK、Android 原生 Adreno 840 与 PICO OpenXR 实际游玩；其 Steam Frame 基准不是 PICO 性能对照。这里的可移植经验是把调用系统 Vulkan 的代码放在 Android ABI 一侧。我们的调用方是 Arch glibc，PRoot 转译系统调用和路径，不转换用户态动态链接器、TLS、线程生命周期、回调或图形窗口系统。即使架构同为 arm64、能看到 `/system`，Android 的[系统 Vulkan loader 与 Android WSI](https://source.android.com/docs/core/graphics/implement-vulkan)也不是可直接写进桌面 ICD JSON 的厂商库；`wl_surface` 不是 `ANativeWindow`，更不是 OpenXR swapchain。普通 Linux 窗仍须由同一 Smithay 合成 parent/popup/subsurface，不能让每个应用独占一套 Stage。

在 `bs4pico` 的 `docs/device-validation/20261128-game-graphics/RESULT.md`（revision 62）中，实玩进程的模块映射明确列出 `d3d11.dll`、`dxgi.dll`、系统 `libvulkan.so` 和 `vulkan.adreno.so`，Unity 同场报告 Qualcomm Adreno 840；没有匹配场景的 Turnip 对照。`patches/wine/android/0002-public-android-window-vulkan.patch` 用真实 `ANativeWindow` 创建 Android Vulkan surface；VR 则由 `bs4pico_xr` 将 DXVK 设备接入 PICO 的双眼交换链。这两条路径都不需要替一个已有的 glibc Wayland 客户端跨 ABI 交付像素，不能把该游戏的链路当成通用 PRoot 后端。

|候选|支持它的实际证据|对本项目的判断|
|---|---|---|
|将一个可控生产者移到 Bionic|宿主已有 Android EGL 窗口输出；`bs4pico` 的游戏实玩是更强的原生 Vulkan 证据。|适合特定 Android 原生组件或有源码可移植的应用；不加速未修改的 Arch ELF，也不能替换本项目 QEMU/Wine、通用应用分发及窗口所有权。|
|glibc 同进程 ABI 桥，如 sysvk/libhybris|[Pixel 6a 上的无 root 实验](https://github.com/RandomCoderOrg/mesa-gfxstream/tree/tensor-g1/tensor-g1/hybris-vulkan)实际从 glibc PRoot 完成计算、绘制和 X11 显示；注明 Mali-G78、X11/DRI3、TLS/卸载修补，默认路径有服务端 GPU blit。|证明 **PRoot 并非原则上不能用厂商驱动**；未证明 Adreno 840、普通应用 UID、Android 16、Wayland/EGL 呈现及多进程稳定。不能引入跳过线程清理的规避或把 `/vendor` 私有 ABI 变成产品依赖。|
|glibc Vulkan 前端 + Bionic 渲染进程|[Vortek](https://github.com/brunodev85/vortek)公开的是 Winlator 客户端，服务端另承担格式/着色器等功能；[Venus](https://docs.mesa3d.org/drivers/venus.html)示范了 Vulkan 命令序列化，其 Android renderer 还要求 DRM format modifier，而既有 Swan 资料未暴露此项。|若瓶颈值得做，优先研究这条隔离路线：Guest 前端把命令批量转发给 APK 内同 UID 的 Bionic 后端，由公开 loader 调厂商驱动；Wayland WSI 仍由前端负责。不能把 vtest 当作绕开 Host 扩展要求的开关，也不能把现成 Winlator 客户端当完整后端。需要解决扩展覆盖、映射内存、命令/回调和设备丢失。|

**先决定要省哪一次工作。** 厂商 Vulkan 若最终仍交给现有 L1，mmap、上传、合成目标和 Android 队列仍在。反之，即使不替换 Turnip，只要有证据证明双方能正确共享图像和 fence，也有机会单独消掉 L1 的 CPU 搬运。既有目标固件缺 EGL dma-buf import，Vulkan opaque FD 虽导入成功但双向内容错误，不能重试同一组合后按“创建成功”宣布打通。若走 Bionic 后端，可由该端分配适用 format/usage 的 [AHardwareBuffer](https://developer.android.com/ndk/reference/group/a-hardware-buffer)，用 [Vulkan AHB 互操作](https://docs.vulkan.org/refpages/latest/refpages/source/VK_ANDROID_external_memory_android_hardware_buffer.html)写入、以受管 `wl_buffer` 身份给 Smithay/Android EGL 采样，显式传 acquire/release fence；句柄共享不是端到端零拷贝证明。普通桌面 OpenGL 仍需 [Zink](https://docs.mesa3d.org/drivers/zink.html)等桌面 GL 实现；Android GLES 不是 GLX/桌面 GL 的替身。`wl_shm` 应用及纯 Android UI 不因换 Guest Vulkan 驱动直接受益。

**实验停止线。** 先用[共享/独占同窗采样](../progress/FULL-SPACE-PERFORMANCE-AND-MEMORY-PLAN.md#31-shared-space-独立对照)区分 Guest 绘制、L1 上传与宿主呈现。出现可归属的 GPU 或上传瓶颈后才做隔离原型，不覆盖产品 ICD、不改 rootfs、不要求 root。第一步从真实 glibc 端提交一幅有帧序和非对称图案的图像，观察 Android 端实际驱动、执行和像素；不再单独验证已知的“Android 能枚举 Adreno”。第二步复用同一测试窗，验证真正的跨端图像、延迟 fence、槽位轮转、正确 alpha/方向、resize 和生产者退出；诊断读回只取证，不进入正常呈现。第三步在同固件、同分辨率及更新率下与 Turnip/L1 比 P95/掉帧、上传字节、IPC 和同步等待、Host+Guest PSS、可归属的图形内存与退场。只有单窗通过才追加子面/多窗、Zink 及实际 DXVK 应用；图像错误、保护边界不满足、只把拷贝搬到另一进程或收益不可分辨即停止推广。当前未实现或运行替代后端。

## 供给与包管理

固定官方 rootfs + APK 离线 overlay 提供终端和基础运行时。
`AppCenterServer/` 保存已签目录和预编译版本的 HTTPS 直链，客户端按应用ID+版本请求直链并直接下载实际计划所需标准软件包，
核对签名/兼容/size/hash/成员后展开为固定 guest file 仓库。libalpm 准备完整升级加目标
安装事务，继续验证官方包及项目 DB 签名。来源缺失不回退外源，启动 profile 固定于 APK。
本地测试文件由独立 Python HTTPS 进程提供；生产文件宿主计划为 GitCode。

Rootfs 使用权、包锁、供给保护与停止许可各自有明确所有者。未知 writer 或提交结果
阻止新写入，不以等待超时推断成功，不提供未经验证的原子回滚。

## 当前关键验证

Mousepad 候选正常安装管理与基础 Debug smoke 通过，完整功能审核待用户反馈。
下载取消/低空间/ARM 异常恢复、多应用 stable 供给、输入/长稳、60fps 共存预算和
Release/头显验收仍开放。Host libmpv 是显式媒体能力，不是通用 L1 优化的替代。
XWayland 为可选后续兼容层，逐款应用先证明用户价值及实际 backend。
