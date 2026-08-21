# PICO 空间 Linux 应用技术路线论证

> 文档性质：调研论证与实施基线，不是最终详细设计或接口冻结稿  
> 调研日期：2026-08-12  
> 目标平台：基于 Android / PICO OS 6 的 ARM64 XR 设备  
> 输入依据：`docs/research/early-ai-research.md`、`docs/research/device-validation.md`，以及本轮对官方资料和现有实现的复核

> 2026-08-13 真机增量：targetSdk 36、`debuggable=false` 的 release 探针已在真正 `untrusted_app` 域验证 KGSL 有效 ioctl、标准 dma-heap 分配、ptrace/seccomp selective-trace 和 APK nativeLibraryDir 执行边界；PICO Spatial SDK 6.0.0 多 WindowContainer/独立 Surface 也已通过。详情见 `docs/research/device-validation.md`。

> 2026-08-13 范围调整：本轮只判断技术路线是否大致可行，不提前完成产品。验证停止线缩为四个关键路径：G1 PICO 多窗口（已通过）、G0 release PRoot + 最小 guest ELF、G2 Smithay + `wl_shm` 单窗口、G3 Turnip/Zink 真实 Wayland GPU 出图。dma-buf 零/少拷贝、完整生命周期、长稳/热性能、XWayland、输入法和应用发现移入正式开发阶段。

> 2026-08-14 应用体验补充：主窗口从简单启动器扩展为应用中心；采用精选 GUI 目录 + XDG 已安装发现 + guest libalpm PackageService，默认终端确定为 foot 候选。详见 `docs/research/application-management-and-terminal.md`。

> 2026-08-14 真机增量：G0 已以独立 release APK 运行 Arch Linux ARM64 动态链接 `true` 与 Bash；G2 已以 Android ARM64 原生 Smithay 接收 `xdg_toplevel`、发送 1920×1080 configure 并读取 `wl_shm` 像素。两者均不依赖 Spatial Editor/Emulator 或 Termux。G3 已把 Mesa 26.1.6 构建到 KGSL Turnip + Wayland WSI + EGL/Zink，并让 `vkcube-wayland` 连接 Smithay、创建 toplevel、选择 Adreno 840；但在首个可观察 buffer commit 前崩溃，尚未真实出图。详见 `docs/research/device-validation.md`。

## 0. 执行摘要

项目技术上可行，但原调研中的“GPU 已打通”应精确改写为：**KGSL 设备访问、Turnip 枚举和 Vulkan 设备创建已被真机实验打通；release APK 中的独立 PRoot/Arch 执行与 Smithay Wayland 协议核心也已打通；普通 Wayland GUI 应用的 GPU 交换链和缓冲区跨到 Android/PICO 空间窗口的少拷贝路径仍需验证。**

推荐的最终主架构是：

1. Kotlin + Jetpack Compose + PICO Spatial SDK 6.0.0 构建空间外壳；默认启动器使用 PICO 原生空间风格并保留毛玻璃。
2. APK 内置独立编译的 Termux PRoot 分支、Arch Linux ARM AArch64 rootfs、Mesa Turnip/Zink、Smithay 合成器和必要运行库，不依赖 Termux 应用或其运行时。
3. 整个 Linux 会话只启动一套 PRoot 和一套 Smithay；Linux 应用作为同一会话下的多个子进程运行。
4. 每个 `xdg_toplevel` 映射为一个可寻址的 PICO Planar `WindowContainer`；`xdg_popup`、菜单和 subsurface 留在父窗口内部合成；`xdg_toplevel.set_parent` 映射到本应用自己的空间父子关系模型。
5. Linux 窗口默认渲染缓冲为 1920×1080；空间容器保持 16:9，但其 dp/米制尺寸与像素缓冲分开管理。Linux 窗口关闭材质毛玻璃，启动器开启。
6. 显示协议以原生 Wayland 为主；X11 只通过后续的 rootless XWayland 提供兼容，不把纯 X11/Xvfb 作为产品主链路。
7. GPU 客户端主路线为 OpenGL→Zink→Turnip(KGSL) 和 Vulkan→Turnip(KGSL)，合成器优先导入 `linux-dmabuf`；若导入不兼容则按损失从小到大降级到局部拷贝和 `wl_shm`。**不能在实际扩展、格式、modifier 和 fence 测试前宣称零拷贝。**
8. 日志、帧遥测、崩溃恢复和诊断包从第一个 PoC 就进入架构，不在功能完成后补做。

结论评级：**有条件推荐实施。** 本轮 G0、G1 和 G2 协议核心已通过；G3 已部分穿透到正确 Mesa WSI、真实 GPU 选择和 Wayland toplevel，但未完成 buffer commit/出图，连同 G4 linux-dmabuf/同步/host importer 作为正式 Phase 4 的首要高风险 Gate。G2 尚未把 Smithay renderer 与 G1 Android Surface 拼成产品闭环，但两个边界均已有真机证据，且存在公开同类实现，因此归入 Phase 3 集成而不继续扩大调研。

---

## 1. 证据分级与对原调研的修正

### 1.1 本文如何使用已有实验

|等级|含义|本项目中的例子|
|---|---|---|
|A：真机已验证|在目标 Swan 设备/相近固件上得到可复现实验结果|`/dev/kgsl-3d0` 可打开和 ioctl；Turnip 能枚举 A840 并创建设备|
|B：同类实现已验证|其它 Android 应用已证明机制成立，但不是本 APK/本设备最终组合|Local Desktop 在 Android 上以 PRoot + Smithay 运行 Linux GUI|
|C：官方接口保证|由 Android、PICO、Wayland、Mesa、Smithay 官方资料定义|WindowContainer、多 Surface 协议、AHardwareBuffer、XWayland 结构|
|D：待验证设计|根据 A～C 推导的工程路线，必须用 Gate 验证|Turnip dma-buf 能否被 PICO 设备的 vendor EGL 直接导入|

已有实验非常有价值，它排除了“普通应用完全碰不到 GPU”这一最大的不确定性；但不能把枚举设备等价为显示 GUI，也不能把 `run-as` 下的执行结果等价为量产应用域。

### 1.2 必须修正的五点

1. **Spatial SDK 基线已变化。** 原文记录 0.13.3；PICO 官方更新说明显示 6.0.0 于 2026-08-04 发布，因此新项目应以 6.0.0 模板、BOM 和迁移说明为基线，并将版本锁定在仓库中，而不是继续按 0.13.3 设计。[PICO Spatial SDK 更新说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_更新说明.md)
2. **`run-as` 不是 release 应用域的证明。** Android 16 的 `runas_app.te` 专门允许调试工具执行应用数据目录文件，而常规不可信应用存在相反的 neverallow；Android 10 起 target 29+ 应用也不能直接 `execve` 可写 home 下的文件。因此 PRoot 主程序必须作为 APK 原生库被系统提取到 `nativeLibraryDir`，并用定制 loader 载入客机 ELF；仍需在 non-debug、正式签名 APK 上实测。[Android 行为变更](https://developer.android.com/about/versions/10/behavior-changes-10)、[Android 16 runas_app 策略](https://android.googlesource.com/platform/system/sepolicy/+/android16-release/private/runas_app.te)、[Android 16 app neverallow](https://android.googlesource.com/platform/system/sepolicy/+/android16-release/private/app_neverallows.te)
3. **Vulkan 枚举不等于 Wayland GPU 窗口。** Mesa 必须包含 Wayland WSI；OpenGL 桌面应用还需要 EGL Wayland + Zink→Turnip。原实验若使用 `-Dplatforms=` 空值，只能证明设备层，不能证明 `VK_KHR_wayland_surface`、swapchain 或 EGL 平台可用。[Mesa EGL 构建说明](https://docs.mesa3d.org/egl.html)、[Zink 文档](https://docs.mesa3d.org/drivers/zink.html)
4. **rootfs 不应放到外部 files 目录。** 主 rootfs 应放在内部应用私有存储，避免外部存储语义、挂载选项、符号链接和可用性差异；只有用户主动授权的文档目录通过 SAF 绑定进去。
5. **不应每个应用启动一套 PRoot。** 一套 Linux 会话、一套 Wayland socket、多应用进程更符合桌面语义，也减少 PRoot tracer、根文件系统、XDG/DBus 会话和进程监管的重复成本。

### 1.3 不纳入首发主线的假设

- “去掉 PRoot、直接让任意 glibc 程序运行”不是自然的下一阶段。Android W^X、ELF loader、系统调用与路径语义仍存在，除非限定应用集合并构造完整兼容层，否则复杂度和兼容风险远大于收益。
- VirGL 不作为默认后备。目标设备已有本地 KGSL；VirGL 会引入另一套服务端、协议和拷贝链。软件渲染可用于诊断和启动器保底，但 GPU 是发布硬要求。
- VNC、RDP、视频编码或 WebView 画面转发不进入主方案，因为它们增加编码延迟、内存带宽和输入映射层级。

---

## 2. 需求落地为工程约束

|需求|工程化约束/验收口径|
|---|---|
|Android XR，而非普通 Linux 桌面|生命周期、窗口可见性、输入焦点、内存压力、热约束都由 PICO/Android 驱动；不启动传统完整桌面环境|
|体验优先、性能次之|默认 1920×1080、前台目标 60 Hz；先保证文本锐度、输入正确和稳定，再以 damage、限帧、少拷贝降成本|
|GPU 必须打通|发布前必须通过真实 Wayland Vulkan 与 OpenGL 应用、连续运行和跨 Surface 桥接，不接受仅 `vulkaninfo`|
|独立 PRoot|最终 APK 不要求安装 Termux，不访问 Termux 路径，不下载 Termux bootstrap；只复用开源代码和必要补丁|
|每个应用新空间窗口|严格说应是“每个 Linux 顶层窗口一个空间窗口”；一个应用可拥有多个顶层窗口及父子关系|
|普通用户选择应用|主窗口是应用中心：精选 GUI 目录、已安装 XDG 发现、运行实例和更新管理；首次真实条目至少含终端，未知条目明确“未验证”|
|Wayland + Smithay|Smithay 负责协议、surface 状态、输入和合成策略；PICO 适配层负责空间容器与 Android Surface 生命周期|
|1920×1080|这是 Linux buffer/逻辑输出的默认像素规格，不等于 PICO `WindowContainerSize` 的 dp 或米|
|毛玻璃|启动器开启 PICO background material；Linux 内容窗口设置 `enableMaterialBackground=false`，自身背景保持不透明|
|单 APK|只发布 `arm64-v8a`，rootfs 作为版本化压缩资源；首次启动原子解包到内部存储|
|日志优先|所有跨层对象有共同 correlation ID；日志可轮转、脱敏、导出，支持 Perfetto 关联|
|模块解耦|PICO SDK、PRoot、Smithay、GPU 缓冲桥、rootfs 和应用目录都由接口隔离，可独立替换和测试|

非功能性验收建议：前台终端打字无可感知粘滞；静止窗口不持续满帧重绘；切换焦点不丢键；Linux 应用崩溃不带崩启动器；空间窗口关闭、应用退出和 Android 生命周期三者状态最终一致。

---

## 3. 推荐总体架构

```mermaid
flowchart TB
    PICO["PICO Spatial SDK 6.0\nPlanar WindowContainer"]
    SHELL["Android 空间外壳\nKotlin + Compose"]
    SURFACE["每容器 Android Surface\n1920×1080 默认"]
    JNI["薄 JNI / IPC 桥\n命令、事件、FD、统计"]
    SMITHAY["Smithay 合成器核心\nXDG shell / seat / damage"]
    BUFFER["BufferBridge\nwl_shm / dma-buf / fence"]
    PROOT["单 PRoot 会话\nAndroid 优化分支 + loader"]
    ARCH["Arch Linux ARM rootfs\n单 Wayland/DBus 会话"]
    APPS["foot / GTK / Qt / 其它应用"]
    GPU["Mesa\nZink → Turnip(KGSL)"]
    LOG["统一日志与诊断\ntracing + Logcat + JSONL + Perfetto"]

    PICO --> SHELL
    SHELL --> SURFACE
    SHELL <--> JNI
    JNI <--> SMITHAY
    SMITHAY <--> BUFFER
    BUFFER --> SURFACE
    PROOT --> ARCH
    ARCH --> APPS
    APPS <--> SMITHAY
    APPS --> GPU
    GPU --> BUFFER
    SHELL -.-> LOG
    JNI -.-> LOG
    SMITHAY -.-> LOG
    PROOT -.-> LOG
```

核心原则是把“Linux 进程”“Wayland 顶层窗口”“PICO 空间容器”分成三层实体，不用进程 PID 直接代表窗口：

```text
WorkspaceSession
 ├─ GuestProcess A
 │   ├─ Toplevel A1 → SpatialContainer tag A1
 │   │   ├─ popup/menu/subsurface（在 A1 内合成）
 │   │   └─ child toplevel A2 → SpatialContainer tag A2
 │   └─ Toplevel A3 → SpatialContainer tag A3
 └─ GuestProcess B
     └─ Toplevel B1 → SpatialContainer tag B1
```

这种模型可以支持未来的应用分组、父子关闭、会话恢复、窗口停靠和工作区，而无需推翻初版。

---

## 4. PICO 空间应用与窗口模型

### 4.1 SDK 与启动结构

采用 PICO Spatial SDK 6.0.0 当前官方项目结构：Android `Application.onCreate` 中启动 `SpatialAppScope::mainApp`，所有容器在 `mainApp` 声明，启动 Activity 继承官方 `SpatialLaunchActivity`。SDK 使用 BOM 锁定，升级必须先跑兼容回归。[项目结构与依赖配置](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_项目结构与依赖配置.md)

应用默认进入 Shared Space，只创建一个启动器 Planar WindowContainer。PICO 文档说明 Shared Space 中可有多个 WindowContainer，系统也会针对该形态优化；本项目不需要 Stage，避免占用完整沉浸空间。[了解空间容器与空间状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)

### 4.2 容器声明策略

- `launcher`：唯一默认容器；PICO Spatial UI；开启 `.backgroundMaterial(enable=true, style=Regular)` 或产品设计选定样式。
- `linux-window`：非默认容器模板；每次以唯一 `tag` 打开；`enableMaterialBackground=false`；内容主体不透明。
- `linux-dialog`：初版可复用 `linux-window` 模板但在数据模型中标记 parent；若后续需要不同尺寸或行为，再拆模板。
- 用 `SpatialNavigator.openWindowContainer(id="linux-window", tag=<stableTag>, bundle=<surfaceId>)` 创建和寻址。官方语义允许同一 id 创建多个实例；使用唯一 tag 能可靠关闭、复用和恢复。[声明 WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)、[打开或关闭 WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)

`tag` 建议为 `wl-<sessionId>-<toplevelId>`，不要用 PID；PID 会复用，一个进程也可能创建多个窗口。

### 4.3 1920×1080 的正确解释

PICO 的空间窗口尺寸使用 dp/米和约束，Linux 图形栈使用像素/逻辑坐标，两者不能混为一谈：

- Wayland 初始 configure：1920×1080 逻辑像素，默认 scale=1。
- Android 外部 Surface：优先固定 `surfaceSize=IntSize(1920,1080)`，由系统按空间容器实际布局缩放。
- WindowContainer：保持 16:9 的世界尺寸和合理可读距离，具体 dp/米在真机可读性测试后确定。
- 用户调整空间窗口时，不应在连续拖动的每一帧都重建 1920×1080 buffer；使用 viewporter/缩放预览，手势结束后再决定是否发送新 configure。

Android Compose 已提供 `AndroidExternalSurface`，可把 OpenGL/Vulkan 等外部内容写入独立 `Surface`，并支持独立 `surfaceSize`；官方还说明独立层有机会由系统合成器直接处理、功耗优于嵌入式 Surface。本项目应优先验证它在 PICO WindowContainer 中的兼容性，若 BOM 版本或 PICO 层不支持，则退回 `AndroidView(SurfaceView)`。[AndroidExternalSurface](https://developer.android.com/reference/kotlin/androidx/compose/foundation/AndroidExternalSurface.composable)、[Compose/View 互操作](https://developer.android.com/develop/ui/compose/migrate/interoperability-apis)

这里仍是 D 级待验证项：Android API 保证普通 Compose 窗口能承载 Surface，但 PICO 的空间合成路径可能有额外限制，所以列为 G1 硬门槛。

### 4.4 父子、菜单和关闭语义

Wayland `xdg_toplevel.set_parent` 明确用于对话框、工具箱等辅助窗口，并要求子窗口位于祖先之上；`app_id` 可用于应用窗口分组。[XDG shell](https://wayland.app/protocols/xdg-shell)

映射规则：

|Wayland 对象|PICO 映射|原因|
|---|---|---|
|`xdg_toplevel` 无 parent|独立空间 WindowContainer|用户认为是独立工作窗口|
|`xdg_toplevel` 有 parent|独立空间 WindowContainer + parentTag；默认放在父窗口前上方|保留对话框的空间关系和可寻址性|
|`xdg_popup`|在父 WindowContainer 的 Surface 内合成|菜单、tooltip 不应漂成独立空间面板|
|`wl_subsurface`|在父 surface tree 内合成|协议上就是父内容的一部分|
|XWayland override-redirect|按菜单/tooltip 规则附着对应父窗口|兼容 X11 临时窗口|

关闭状态机：

1. 用户关闭 PICO 容器 → 向对应 `xdg_toplevel` 发送 `close`。
2. 给应用短暂正常退出窗口的机会；超时只关闭/终止相应应用进程组，不直接杀整个 Linux 会话。
3. Linux 自己销毁 toplevel → 关闭对应 PICO 容器。
4. 父窗口关闭时，按协议和产品策略关闭/提升子窗口，避免孤儿空间面板。
5. 用 `ClosingByHost` / `ClosingByGuest` / `Closed` 状态防止双向回调循环。

### 4.5 生命周期就是性能信号

订阅 WindowContainer 的 `ON_CREATE/START/RESUME/PAUSE/STOP/DESTROY` 以及 `isFocused/isOnstage/isSighted`。这些信号直接驱动帧率、输入焦点和资源释放，而不是让 Linux 窗口永远按桌面显示器方式运行。[管理 WindowContainer 生命周期和状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)

建议策略：聚焦且可见时最高 60 Hz；可见但未聚焦时 damage 驱动并上限 30 Hz；不可见/STOP 时不再发 frame callback，保留最后一帧，音频应用另行处理。恢复时先呈现缓存帧，再唤醒客户端，减少黑屏。

---

## 5. 独立 PRoot 技术路线

### 5.1 选择结论

主选：**固定版本的 `termux/proot` Android 分支 + 本项目补丁集 + NDK AArch64 构建。**

Termux 官方说明该仓库是为 Termux 改进过的 PRoot 分支；当前 Termux 配方为 5.1.107.89、GPL-2.0，依赖 `libandroid-shmem` 和 `libtalloc`，并采用 unbundled loader。[Termux PRoot](https://github.com/termux/proot)、[当前构建配方](https://github.com/termux/termux-packages/blob/master/packages/proot/build.sh)

这正是用户记忆中的“优化版”来源：它仍以 `ptrace` 为基础，但可安装 seccomp BPF 过滤器，只把 PRoot 真正需要改写的系统调用返回给 tracer，从而减少无关 syscall 的 stop/resume。是否显示 `ptrace acceleration (seccomp mode 2)` 必须在目标固件日志中确认；若内核/seccomp 策略不允许，则回退完整 ptrace，但性能 Gate 可能不通过。

不选 `proot-rs` 作为首发主线：其设计同样基于 ptrace，当前公开 README 仍显示 0.1.0，功能面和 Android 生产案例少于 Termux 分支。可作为未来替代研究，不能为了“Rust 统一”牺牲已验证兼容性。[proot-rs](https://github.com/proot-me/proot-rs)

### 5.2 不依赖 Termux 的打包方式

构建产物：

- `libspatial_proot.so`：实际为可执行 PIE，命名为 `.so` 以进入 APK 原生库目录。
- `libspatial_proot_loader.so`：PRoot 的 guest ELF loader。
- 将 `libtalloc`、`libandroid-shmem` 静态链接或一并放入 `jniLibs/arm64-v8a`，避免依赖 Termux 前缀。
- Manifest 设置 `android:extractNativeLibs="true"`，启动时从 `applicationInfo.nativeLibraryDir` 执行 PRoot。
- 所有路径由 Android API 获取，不硬编码 `/data/data/<package>`。

Local Desktop 已公开验证过相同模式：PRoot 放在 native libs 目录执行，Smithay 在 Android EGL 上运行，并记录了 `libEGL.so` 与 dummy pbuffer 补丁。这是重要参考实现，但应只移植最小必要补丁到当前 Smithay，不能直接冻结在其旧依赖上。[Local Desktop 补丁说明](https://localdesktop.github.io/docs/developer/patches/)、[Smithay 项目列出的 Android 实例](https://github.com/Smithay/smithay/)

Android 禁止直接执行可写 data 目录 ELF，因此 guest `/usr/bin/*` 不能依赖内核直接 exec；定制 PRoot loader 需要解析并映射客机 ELF，再转入入口点。G0 必须使用与发布一致的 targetSdk、正式签名、`debuggable=false` 测试 `/bin/true`、shell、fork/exec、动态链接和信号。

### 5.3 编译与加固

- Android NDK r28 或更新版；只编 `arm64-v8a`；PIE。
- release 先以 `-O2` 为稳定基线，另做 `-O3` A/B；不要未经测量假定 `-O3` 一定更快。
- LTO 可开，但必须对启动时间、二进制大小、异常回溯和 PRoot 热路径分别测量。
- RELRO、NOW、noexecstack、栈保护、FORTIFY；保留单独的符号文件用于 tombstone 解析。
- 全部本地 ELF、rootfs 中关键 loader 检查 16 KB 对齐；NDK r28 默认支持，代码不得假定 `PAGE_SIZE=4096`。[Android 16 KB page 指南](https://developer.android.com/guide/practices/page-sizes)
- 固定 PRoot commit、补丁哈希、编译器版本，CI 生成 SBOM 和许可证包。

### 5.4 会话启动参数与边界

建议只启动一个长期 PRoot supervisor：

- root 为内部 `filesDir/linux/<rootfsVersion>/rootfs`。
- Wayland socket 建在 Android 私有 runtime 目录，PRoot 只把该目录绑定为 guest 的 `XDG_RUNTIME_DIR`；guest 不需要访问 Android 全局 socket 路径。
- 使用 `--link2symlink`、`--sysvipc`、`--kill-on-exit` 等 Android 适配能力，具体参数以固定版本的帮助和回归测试为准。
- 绑定最小化的 `/proc`、必要 `/dev`、只读系统信息、独立 `/dev/shm`；GPU 只暴露 `/dev/kgsl-3d0` 和确有必要的 dma-heap 节点。
- 不把整个 Android `/sdcard`、`/data`、`/system` 暴露给 guest。
- 用户文件经 SAF 授权，映射到例如 `/mnt/shared/<name>`。
- PRoot 不是安全沙箱：guest 与 Android 宿主仍是同一 UID，不能把运行不可信 Linux 二进制描述为隔离执行。

Android 12 起系统会跟踪应用派生的 phantom processes 并在达到阈值或资源异常时裁剪。产品不能依赖用户通过 adb 修改系统设置；需在 PICO 真机上测实际阈值，减少不必要守护进程，并向 PICO 申请正式的长进程策略或豁免渠道（若平台提供）。[AOSP PhantomProcessList](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/am/PhantomProcessList.java)

---

## 6. Arch Linux ARM rootfs、镜像与更新

### 6.1 来源与校验

上游指定文件保持不变：`ArchLinuxARM-aarch64-latest.tar.gz`，origin 记录为用户指定的 `http://os.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz`。Arch Linux ARM 官方 Generic AArch64 页面明确提供该 rootfs；下载页公布统一签名 key ID `68B3537F39A313B3E574D06777193F152BDBE6A6`。[Generic AArch64](https://archlinuxarm.org/platforms/armv8/generic)、[官方 Downloads/签名信息](https://archlinuxarm.org/about/downloads)

构建时仍以用户指定的官方 URL 为来源标识，并在获取后保存 SHA-256、日期和上游 key。2026-08-14 真机复核发现，常见清华/科大镜像的 `archlinuxarm` 路径返回 403，不能把 x86 Arch 镜像能力类推为 Arch Linux ARM。CI 必须验证签名（若上游提供可用签名）并记录实际 hash；不可只依赖 `latest` 文件名或未经验证的第三方同名文件。

### 6.2 中国大陆 pacman 源

在预处理 rootfs 时写入项目维护的 mirrorlist。**最终配方以真机复测为准
（2026-08-15，device-validation-phase3 §14.6；release 代码已固化于
rootfs-manager post-extract 与 `GuestProvisioner.ensureMirrorlist()`）**：

```ini
Server = http://mirrors.nju.edu.cn/archlinuxarm/aarch64/$repo
Server = http://mirrors.bfsu.edu.cn/archlinuxarm/aarch64/$repo
Server = http://mirrors.hit.edu.cn/archlinuxarm/aarch64/$repo
Server = http://tw.mirror.archlinuxarm.org/aarch64/$repo
Server = http://tw2.mirror.archlinuxarm.org/aarch64/$repo
```

真机事实：大陆三源（南京大学/北外/哈工大）设备实测 200 可达、数据库同步成功；
官方台湾镜像约 0.4～0.5 秒返回数据库；GeoIP 入口在实验网络下超时；清华/科大
`archlinuxarm` 路径 403（不得把 x86 Arch 镜像能力类推到 Arch Linux ARM）。
镜像使用 HTTP，pacman 包签名必须保持；镜像滚动期 500/404 按 §14.6 重试配方
处理。设置页允许高级用户自定义镜像，健康检查只报告状态，不在后台悄悄改源。
[Arch Linux ARM 镜像说明](https://archlinuxarm.org/about/mirrors)、[官方 mirrorlist](https://github.com/archlinuxarm/PKGBUILDs/blob/master/core/pacman-mirrorlist/mirrorlist)

### 6.3 rootfs 预处理

在 CI 而不是用户设备上完成：

1. 验签并展开官方 tarball。
2. 写入经大陆无 VPN 实测的 Arch Linux ARM mirrorlist、locale、时区默认值和 pacman 签名策略。
3. 安装/固定首发必需包：Wayland 客户端库、`foot`、字体（含 CJK）、Mesa 自建包、必要 DBus 组件、诊断工具。
4. 禁用/移除对 PRoot 无意义的启动项；不尝试把 systemd 当 PID 1。由 Android/Rust RuntimeSupervisor 管理会话和服务。
5. 清理包缓存、日志、machine-id、SSH host keys 等构建机状态；默认 root/alarm 密码不得保留为可远程登录凭据，首发默认不启动 sshd。
6. 生成 rootfs manifest、包版本清单、许可证清单，再压缩为版本化 `.tar.zst` 资源。

### 6.4 首次启动与升级

- 安装前检查“压缩包 + 展开体积 + 更新余量”，避免 APK 安装成功后首启磁盘耗尽。
- 解压到 sibling staging 目录，校验关键文件和 manifest 后原子 rename；中断可安全重试。
- UI 显示进度、预计空间和明确错误，不在主线程解压。
- rootfs 版本与用户 home 分离：基础系统可重建，`/home` 和应用目录配置可迁移。
- `pacman -Syu` 允许用户主动执行，但滚动发行版可能破坏固定 Mesa/Wayland 组合；Mesa KGSL、自建 PRoot 相关包进入本项目的优先仓库或 `IgnorePkg` 管理，并提供“恢复运行时”操作。

---

## 7. Wayland 对比 X11：在本架构下的独立论证

### 7.1 先给结论

**原生 Wayland 在这套“一个 Linux 顶层窗口对应一个 PICO 空间窗口”的架构下有明显结构优势，也更有机会获得更低的 CPU/拷贝成本，因此应作为主协议；但 Wayland 本身不自动保证性能。如果最终只能走 `wl_shm` 全帧上传，它与本地 X11 MIT-SHM 的差距可能不大，真正决定性能的是 surface 语义、damage、frame callback 和 dma-buf/同步链。**

兼容策略是 Wayland-first + 按需 rootless XWayland；纯 Xorg/Xvfb 不进入发布主链路。

### 7.2 为什么 Wayland 更贴合空间窗口

1. **对象模型直接匹配。** `xdg_toplevel`、`xdg_popup`、subsurface、parent、app_id 已表达本项目需要的窗口树；无需从 X11 的 root window、reparenting、ICCCM/EWMH 属性和 override-redirect 反推空间语义。
2. **嵌入式合成器是官方定义的用法。** Wayland 文档专门描述 host application 嵌入 compositor、传递 socket 和转发输入的模式，与“Android/PICO 宿主就是显示服务器”完全一致。[Wayland compositor 类型](https://wayland.freedesktop.org/docs/book/Compositors.html)
3. **客户端提交 buffer，而不是要求完整桌面。** surface commit、damage、buffer release 和 frame callback 允许每个空间窗口独立节流；客户端不知道其它窗口全局位置，也不需要虚拟大屏。
4. **GPU 缓冲路径更直接。** 标准 `linux-dmabuf` 能把 GPU buffer FD 变成 `wl_buffer`，合成器可用 EGL/Vulkan 导入；WSI 为普通应用隐藏交换细节。[Wayland 渲染架构](https://wayland.freedesktop.org/docs/book/Architecture.html)、[linux-dmabuf 协议](https://wayland.app/protocols/linux-dmabuf-v1)
5. **减少中间角色。** Wayland compositor 同时承担显示服务器和窗口管理；纯 X11 产品链通常还需要 X server + WM/compositor + Android 捕获/桥接。Wayland 官方也指出其现代合成模型可减少额外上下文切换。[Wayland Introduction](https://wayland.freedesktop.org/docs/book/Introduction.html)
6. **隔离语义更合理。** Wayland client 不能读取其它 client 的 surface；X11 client 传统上共享同一 X server，兼容性强但客户端间隔离较弱。

### 7.3 X11 的真实优势，不应被忽略

- 存量应用兼容性仍最好，尤其是只支持 X11 的老软件、插件和工具包。
- X11/ICCCM/EWMH 生态成熟，排查工具多；在本地 AArch64、MIT-SHM、无网络编码的情况下，2D 性能未必差。
- 若首个目标只是“一块完整 Linux 桌面塞进一个 PICO 窗口”，Xvfb/Xorg 实现 PoC 较快。但本项目明确要每个应用/顶层窗口成为独立空间窗口，因此这个快速路径会形成需要重写的架构债务。
- 一些应用的 Wayland 支持仍不完整；Electron/Chromium、Java AWT、专有软件可能需要 XWayland 参数或兼容层。

### 7.4 三种方案对比

|维度|原生 Wayland + Smithay|Wayland + rootless XWayland|纯 X11/Xvfb 主链路|
|---|---|---|---|
|空间顶层窗口映射|最佳，直接使用 xdg_toplevel|好，XWayland 将 X11 window 关联到 wl_surface|较差，需自行追踪 X window、WM 和 capture|
|popup/parent 语义|协议原生|需 XWM→Wayland 转换|需完整 ICCCM/EWMH 策略|
|GPU 少拷贝潜力|最高，linux-dmabuf 直达合成器|中高，多一个 XWayland/GLAMOR 环节|取决于 DRI3/Composite/capture，桥接最复杂|
|CPU/进程开销|最低候选|多 XWayland 与 XWM|X server、WM、可能的 compositor/capture|
|应用兼容性|现代 GTK/Qt/Electron 较好，老应用有限|最好，原生 Wayland 与 X11 共存|X11 最好，但 Wayland 应用反而要嵌套|
|安全/隔离|较好|X11 客户间仍共享 X server|较弱|
|实现复杂度|需要自己写 compositor policy|在左项上增加 XWayland 和 XWM|早期 PoC 简单，产品级多窗口复杂|
|本项目定位|**主线**|**第二阶段兼容层**|只保留诊断/对照基准|

Wayland 官方的 XWayland 文档说明：rootless 模式可让每个 X11 窗口成为一等窗口，但 compositor 必须同时扮演 X11 WM；XWayland 是完整 X server，并作为一个特殊 Wayland client 存在。[XWayland 架构](https://wayland.freedesktop.org/docs/book/Xwayland.html) Smithay 0.7 已提供 `XWayland`、`X11Wm` 和 surface 关联辅助，但仍要实现窗口策略。[Smithay XWayland](https://smithay.github.io/smithay/smithay/xwayland/index.html)、[Smithay XWM](https://smithay.github.io/smithay/smithay/xwayland/xwm/index.html)

### 7.5 性能论证不能只靠架构图

必须在同一固件、同一 1920×1080、同一应用场景下测三条路径：

- A：原生 Wayland + `wl_shm`。
- B：原生 Wayland + Turnip/Zink + `linux-dmabuf`。
- C：rootless XWayland + GLAMOR/相同 GPU 驱动。
- 纯 X11/Xvfb + MIT-SHM 作为诊断对照，不作为候选发布路径。

测试应用至少包含：foot 文本滚动、GTK 列表/编辑器、Qt 动画、Vulkan demo、OpenGL/Zink demo、一个 Electron/Chromium 页面。指标包括：输入事件→首个 damage→提交 Android Surface 的延迟，CPU ms/frame、GPU ms/frame、PSS/RSS、唤醒次数、全帧/局部上传字节、掉帧率、静止功耗、启动/resize 时间和 30 分钟热稳定性。

只有 B 的真实数字能证明 Wayland 的性能优势；若 B 失败而 A 全帧复制，Wayland 仍因窗口语义胜出，但不应在宣传中声称“零拷贝/显著更快”。

---

## 8. Smithay 合成器设计

### 8.1 选型

使用 Smithay 当前稳定 0.7.x 的固定 commit。Smithay 是模块化 compositor building blocks，不提供完整窗口管理和绘制策略，正适合本项目只实现需要的协议与空间策略。[Smithay 0.7 文档](https://smithay.github.io/smithay/smithay/index.html)

不要直接复制完整 Anvil，也不要开启 Linux 桌面机器才需要的 DRM/KMS、udev、libseat、libinput 后端。Android 自己持有显示和输入：

- Wayland frontend：Smithay。
- 渲染目标：PICO 容器内 Android `Surface` 对应的 EGLSurface。
- 输入来源：PICO/Android 事件转为 Smithay seat。
- 事件循环：calloop + Android 控制队列，事件驱动，不轮询画面。

### 8.2 首发协议最小集

|优先级|协议/能力|用途|
|---|---|---|
|P0|`wl_compositor`、`wl_subcompositor`、`wl_shm`|基本 surface、subsurface、CPU 缓冲|
|P0|`xdg_wm_base` / xdg-shell|toplevel、popup、parent、configure|
|P0|`wl_seat`、pointer、keyboard、touch|输入|
|P0|`wl_output`|向客户端描述 1920×1080 虚拟显示能力与 scale；它不是 PICO 世界坐标或一块“大桌面”|
|P0|`wl_data_device`|剪贴板基础|
|P0|xdg-decoration|服务端/客户端装饰协商；初版优先客户端装饰|
|P1|viewporter、presentation-time|resize 预览、帧遥测|
|P1|linux-dmabuf-v1 + fence/显式同步能力|GPU 少拷贝|
|P1|text-input-v3 / input-method 桥|中文与 Android IME|
|P2|relative-pointer、pointer-constraints|游戏/CAD 类相对鼠标|
|P2|XWayland/XWM|旧 X11 应用|

不实现 layer-shell、桌面壁纸、全局 panel、虚拟桌面等传统 DE 组件；启动器与窗口管理都属于 PICO 外壳。

### 8.3 每个 toplevel 的渲染 sink

`new_toplevel` 后不能马上假定有可绘制 Surface：

1. Smithay 创建 `ToplevelModel`，分配稳定 ID。
2. 通过 JNI 控制消息请求 Kotlin 在主线程打开 WindowContainer。
3. Kotlin 创建 `AndroidExternalSurface/SurfaceView`，回传 `Surface` 生命周期和 sink ID。
4. Rust 取得 `ANativeWindow`，建立 vendor EGL context/EGLSurface；只有此时向 client 发送 1920×1080 configure。
5. 客户端首个 buffer 到达后按 surface tree + popup 合成，swap 到该容器 Surface。
6. Surface 暂时销毁时保留 window model，停止 frame callback，等待重建；WindowContainer 真正关闭时才执行关闭状态机。

若多个 WindowContainer 不能各自稳定承载独立 Surface，必须在 G1 停止并向 PICO 确认外部纹理/Surface 接口，不能用一个隐藏大桌面裁剪成多个 Compose bitmap 作为长期替代。

### 8.4 Android EGL 补丁策略

Local Desktop 的经验表明 Android 可能需要加载 `libEGL.so` 而非 Linux 常见的 `libEGL.so.1`，并在无窗口 current 时创建 1×1 pbuffer 避免 `EGL_BAD_MATCH`。做法应是：

- 把 Android EGL 平台封装在 `android_egl_backend` 小模块。
- 先用当前 Smithay 0.7 原版验证；只移植能被最小测试证明必要的补丁。
- 补丁上游化或在仓库保留独立 patch、来源、回归测试，避免长期私叉发散。

---

## 9. GPU 路线与缓冲桥

### 9.1 已知事实与剩余问题

目标机实验已证明应用上下文能访问 `/dev/kgsl-3d0`，Turnip KGSL 能枚举 A840 并创建设备。Mesa 2026 年初源代码已出现 A840/X2-85 支持和 A8xx 后续修复，说明版本选择必须足够新且锁定补丁，而不是使用 Arch ARM 官方默认无 KGSL 构建。[Mesa A840 相关提交镜像](https://chromium.googlesource.com/external/gitlab.freedesktop.org/mesa/mesa/+/53b879ac58ce3d9664f375bda17592bef5af2d06)、[Mesa 26.1 release notes](https://docs.mesa3d.org/relnotes/26.1.0.html)

仍需回答：

1. Turnip 是否能创建 `VK_KHR_wayland_surface` 和 swapchain。
2. EGL Wayland 下的 Zink 是否能让 OpenGL 应用稳定渲染。
3. Turnip/KGSL 导出的 dma-buf 格式和 modifier 能否被 Android vendor EGL 导入。
4. 隐式/显式 fence 是否正确，是否会撕裂、读到未完成帧或产生 CPU wait。
5. A840 在多窗口、持续 resize、休眠恢复下是否稳定。

### 9.2 Guest Mesa 构建方向

首个可复现基线固定为 **Mesa 26.1.6**，而不是跟随 Arch 滚动到任意最新版本：它是 2026-07-29 的 bug-fix release，官方变更中包含多项 Turnip 修复以及 `turnip/kgsl` 自有分配 dma-buf FD 泄漏修复。原实验已在同版本完成 KGSL 枚举与设备创建，因此 G3 应先复用它；只有出现已知 A840/Wayland WSI 缺陷时，才把单个修复 commit 后移并记录补丁来源、哈希和回归结果。[Mesa 26.1.6 release notes](https://docs.mesa3d.org/relnotes/26.1.6.html)

Meson 方向如下，最终参数以固定源码的 `meson configure` 为准：

```text
-Dplatforms=wayland
-Dvulkan-drivers=freedreno
-Dfreedreno-kmds=kgsl
-Dgallium-drivers=zink[,软件回退]
-Degl=enabled
-Dgles2=enabled
-Dglx=disabled              # XWayland 阶段再单独评估
-Dllvm=disabled             # 若未选择 llvmpipe，减小体积
-Dbuildtype=release
```

关键不是照抄参数，而是产物能力：

- Vulkan ICD 能加载 KGSL Turnip。
- `vulkaninfo` 显示 A840。
- `vkcube-wayland`/自建 WSI probe 能创建 surface、swapchain、连续 present。
- `eglinfo --display wayland` 成功。
- `glmark2-wayland` 或自建 EGL demo 明确显示 renderer 为 Zink/Turnip，而非 llvmpipe/softpipe。
- GTK/Qt 应用分别在 Vulkan/OpenGL/软件 2D 情况下都能显示。

Mesa 文档说明 Zink 是把 OpenGL 转成 Vulkan 的 Gallium 驱动，适合只有 Vulkan 可用的设备；EGL 的 `platforms` 决定支持的 window system。[Zink](https://docs.mesa3d.org/drivers/zink.html)、[Mesa EGL](https://docs.mesa3d.org/egl.html)

### 9.3 缓冲路径分级

|级别|路径|体验/性能|地位|
|---|---|---|---|
|L0|`wl_shm` → 按 damage 上传 GLES texture → Android Surface|通用可靠；CPU copy/upload 较高|必须可用的基础路径|
|L1|Turnip dma-buf（线性/可映射）→ 局部 CPU 映射/上传|客户端 GPU 生效，但仍有 copy 和 fence wait|导入失败时的临时降级|
|L2|Turnip `linux-dmabuf` → host `EGL_EXT_image_dma_buf_import(_modifiers)` → texture → Android Surface|无像素 CPU copy；仍有一次 host 合成 draw|目标主路径|
|L3|共享 AHardwareBuffer/Android 原生缓冲 → PICO/系统直接合成|理论最优，但普通 Wayland 客户端不会天然分配 AHB|仅在 PICO/Mesa 支持明确后研究|

1920×1080 RGBA8888 单帧约 7.91 MiB；60 Hz 全帧搬运约 475 MiB/s/窗口，四窗口接近 1.9 GiB/s，尚未计算纹理上传、读写双向和系统合成。因此即使 L0 能跑，也必须正确使用 damage、缓存 texture 和 frame callback，不能每次创建 Java Bitmap 或全帧 JNI 拷贝。

Wayland 标准路径用 dma-buf FD 在 client/compositor 间共享 GPU buffer，compositor 可经 EGL/Vulkan 导入；Android `AHardwareBuffer` 也支持零拷贝跨进程句柄并绑定 EGL/Vulkan。但二者不是同一份“自动兼容保证”，格式、modifier、usage 和 vendor 实现必须实测。[Wayland GPU buffer](https://wayland.freedesktop.org/docs/book/Architecture.html)、[Android AHardwareBuffer](https://developer.android.com/ndk/reference/group/a-hardware-buffer)

### 9.4 BufferBridge 探测与回退

启动时生成 `GpuCapabilityReport`：

- KGSL open/ioctl 结果、chip ID、Mesa/ICD 版本。
- guest Vulkan 扩展、Wayland WSI、external memory/dma-buf、semaphore/fence 能力。
- host vendor EGL extensions、可导入 DRM format/modifier。
- Android AHardwareBuffer 支持的 format/usage。
- PICO Surface 的实际 format、色彩空间、buffer age 和 presentation 行为。

合成器只向 client 广告自己确实能导入的 dmabuf feedback；导入单个 buffer 失败时记录 format/modifier/fence，不崩整个 compositor，并把该 surface 切回可用路径。L2 是发布性能目标，但因用户明确要求 GPU 必须打通，至少还要保证 Linux 应用确实由 Turnip/Zink 渲染；若长期只能 GPU→CPU readback→GPU upload，需重新评估多窗口数量和热稳定性，不能悄悄标记为完成。

### 9.5 host 渲染器

宿主合成只需要 GLES 3.x/EGL，避免再嵌一套 guest Mesa 到 Android 主进程：

- vendor EGL/GLES 负责把 Smithay 合成结果写入每个 Android Surface。
- guest Mesa/Turnip 只服务 PRoot 中的 Linux 应用。
- 两套驱动通过 dma-buf/FD 边界交互，避免把 Android vendor 私有库链接进 guest。Android target 31+ 对 vendor native libraries 有 namespace/声明限制，也不应依赖未公开 vendor ABI。[`uses-native-library`](https://developer.android.com/guide/topics/manifest/uses-native-library-element)

---

## 10. 输入、焦点、剪贴板与音频

### 10.1 输入桥

- PICO 手柄射线、手势点击、空间窗口触点先由 PICO/Android 命中对应 WindowContainer，再转为该 Wayland seat 的 pointer/touch 坐标。
- 蓝牙鼠标和键盘走 Android InputEvent；按键用物理 scan code/key code→xkbcommon keymap，不能只发送字符，否则快捷键、组合键和游戏输入会错误。
- pointer focus 与 keyboard focus 分开；PICO 容器失焦立即向 Wayland 发送 leave/焦点变更，避免键盘输入进入后台窗口。
- resize、拖动由空间外壳控制；客户端请求 `xdg_toplevel.move/resize` 时映射为受控空间操作或明确忽略，不允许 Linux 自己决定世界坐标。

### 10.2 中文输入

只支持物理键盘不足以形成完整 XR 体验。建议分两阶段：

1. G2 首屏终端：xkbcommon + 物理键盘 + 基本软键盘字符注入。
2. 产品阶段：隐藏/透明 Android 编辑控件取得 IME 会话，把 composing text、selection、commit 映射到 text-input-v3/input-method 桥；候选 UI 仍由 Android/PICO 显示。

不得把按键内容写入日志。

### 10.3 剪贴板

`wl_data_device` 与 Android ClipboardManager 双向桥接，但仅当前聚焦窗口可读取/写入；限制单次大小和 MIME 类型，文件拖放后续再做。诊断包不得采集剪贴板正文。

### 10.4 音频

音频不应阻塞首个图形 Gate，但架构需预留 `AudioBridge`：guest PipeWire/Pulse UNIX socket → Android AAudio/AudioTrack；音频活动窗口不可因“不可见”就冻结整个进程。麦克风必须走 Android 权限和 PICO 隐私提示，不能直接 bind 宿主设备节点。

---

## 11. 应用中心、包管理与终端

主窗口是 PICO 原生应用中心，提供“已安装、发现、运行中、更新与管理”。普通用户从精选 GUI 目录安装应用，由 XDG Desktop Entry 发现并启动；扫描到但尚未经过真实矩阵的条目标记“未验证”，不能因为仓库/desktop 文件存在就承诺兼容。完整仓库搜索属于高级包管理，必须区分 GUI 应用与 CLI、库、字体和驱动。

包事务由 PRoot 内与 pacman 版本匹配的 guest `PackageService` 使用 libalpm 执行，Android UI 只通过版本化 IPC 展示结构化 plan/progress/question/result。刷新仓库后必须遵守 Arch 完整升级约束；不解析 pacman 控制台输出，不引入任意 `sh -c`，不把 AUR/第三方仓库纳入普通用户首发范围。

应用目录按 Desktop Entry 1.5 解析 `Name/Icon/Exec/TryExec/Terminal/Hidden/NoDisplay` 等字段，Exec 形成 argv。应用、launch、process group 和 toplevel/window 是分层对象；单窗口关闭、停止 launch、删除卡片和卸载包分别处理。

Bash 等 shell 只连接 PTY，不能直接创建 Wayland surface；必须由终端模拟器显示。默认候选确定为 Arch Linux ARM aarch64 仓库的 foot。首版每个终端使用独立 foot 进程保证故障隔离，server/client 仅在 Phase 9 真机 A/B 后决定。

完整论证、UX、事务状态机和阶段落点见 `docs/research/application-management-and-terminal.md`。

---

## 12. 日志、遥测与诊断设计

### 12.1 统一事件模型

Kotlin 使用结构化日志 facade，Rust 使用 `tracing`；经 JNI/本地 socket 汇聚为同一 JSONL schema，同时输出必要 Logcat。每条事件至少包含：

```json
{
  "ts_monotonic_ns": 0,
  "level": "INFO",
  "component": "buffer_bridge",
  "event": "dmabuf_import_failed",
  "session_id": "...",
  "app_id": "...",
  "guest_pid": 0,
  "toplevel_id": "...",
  "container_tag": "...",
  "frame_id": 0,
  "error_code": "EGL_BAD_MATCH"
}
```

correlation ID 从 `launchRequest` 一直传到 guest process、xdg_toplevel、PICO container 和 frame，解决跨 Kotlin/JNI/Rust/PRoot/Mesa 日志无法拼接的问题。

### 12.2 日志来源

- Android/PICO：容器声明、打开/关闭、生命周期、焦点、Surface 创建销毁、权限和内存压力。
- RuntimeSupervisor：PRoot 启停、子进程、退出码、信号、重启和 phantom-process 迹象。
- Smithay：client connect、协议错误、configure/ack、surface commit、damage、frame callback、输入焦点。
- GPU：KGSL probe、Mesa/Vulkan/EGL 扩展、renderer、buffer format/modifier、import 和 fence 时间；`MESA_DEBUG/TU_DEBUG` 只在诊断模式开启。
- 性能：每秒聚合的提交帧数、damage 像素比例、copy 字节、CPU/GPU 时间、队列深度、丢帧、JNI 调用次数。
- guest stdout/stderr：按应用分流、限速和截断，防止失控进程写爆磁盘。

### 12.3 存储和隐私

- 内部存储滚动文件，例如 5×10 MiB，大小须通过真机问题复现调整。
- crash marker 与上次会话末尾 ring buffer 单独保存；native 符号在开发机保留。
- 默认不记录按键、IME、剪贴板、文件正文、token、完整命令历史；路径做 home 替换和哈希。
- “导出诊断包”由用户主动触发，经 SAF 输出 zip，预览将包含哪些信息。
- 诊断包含版本 manifest、设备/系统/SDK/PRoot/Mesa 哈希、GPU capability report、最近日志、崩溃摘要；Perfetto trace 只在显式性能录制时加入。

### 12.4 Perfetto

在 Rust `tracing` span 与 Android trace section 间使用共同 frame ID，标出：InputReceived→WaylandDispatch→ClientCommit→BufferImport/Upload→EGLSwap→Presentation。PICO 官方性能文档也建议使用 Android Profiler/Perfetto，并强调异步、懒加载和避免主线程阻塞。[PICO 性能概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_概览.md)、[性能优化](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_性能优化.md)

---

## 13. 性能与资源策略

### 13.1 优先级

1. 输入与文本清晰度。
2. 稳定帧 pacing、无撕裂/黑帧。
3. 前台流畅。
4. 多窗口资源公平。
5. 启动时间、APK 大小和后台能耗。

不通过降低默认清晰度掩盖低效实现；默认仍是 1920×1080。动态分辨率只可作为热/内存压力下有提示的临时策略。

### 13.2 关键措施

- 单 PRoot、单 Smithay event loop，多个渲染 sink；避免每窗口重复服务进程。
- 严格 damage tracking；静止窗口不 swap。
- texture/EGLImage/FD 缓存按 buffer identity 复用；帧路径不分配 Java Bitmap、大 byte array 或频繁跨 JNI 复制。
- 控制在途 buffer 数，先以双/三缓冲试验，记录 fence wait 和 latency，不盲目堆队列。
- shader cache 放内部 cacheDir，设上限、版本化失效；首次启动可对终端常用 pipeline 轻量预热，但不阻塞启动器。
- rootfs 解压、图标解析、应用启动、Mesa probe 均在后台线程；PICO 主线程只做 SDK/Compose 必须操作。
- 对 fork/exec 密集型应用建立真实基准；PRoot 的主要成本来自被拦截 syscall，不应只用纯计算测试代表桌面体验。
- Shared Space 中还会与系统环境及其它应用竞争；性能测试必须同时打开代表性的其它 PICO 窗口，而不是只测空场景。

PICO 的“高清 UI”是系统服务统一渲染 Android 2D UI 的能力，不能假定它会重新矢量化 Linux 的 1920×1080 raster surface；启动器可受益，Linux 窗口仍要靠自身分辨率和正确采样保证清晰度。[PICO 高清 UI](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_开启高清-ui-渲染.md)

### 13.3 release 编译参数

Rust release 建议基线：`opt-level=3`、`lto="thin"` 起测、`codegen-units=1`、`panic="abort"`、strip release binary，同时保留外部 debug symbols。最终用 benchmark 比较 thin/fat LTO 和 `opt-level=2/3`；不要照搬 Local Desktop 偏体积的 `opt-level="z"`。

Kotlin：R8/资源压缩，baseline profile 覆盖启动器与窗口创建；避免反射型大框架。Native 库只出 arm64-v8a。Mesa/Wayland guest 包剔除开发头文件、静态库和无用驱动，但保留许可证和必要诊断工具。

---

## 14. 模块边界与建议仓库结构

```text
android-app/
  app-center-ui/           PICO 风格已安装/发现/运行/更新、设置、诊断
  app-catalog/             精选 manifest、XDG 发现、Desktop Entry、安全启动模型
  package-manager-client/  Android↔guest libalpm PackageService 版本化 IPC
  spatial-adapter/         唯一依赖 PICO Spatial SDK 的模块
  surface-host/            AndroidExternalSurface/SurfaceView 生命周期
  runtime-client/          Kotlin 侧命令与状态 facade
native/
  compositor-core/         Smithay 协议和窗口策略，不知道 PICO API
  android-egl-backend/      ANativeWindow、EGLSurface、host GLES
  buffer-bridge/           shm/dmabuf/fence/import/copy 回退
  input-bridge/            Android/PICO event → Smithay seat
  runtime-supervisor/      PRoot、guest process、会话恢复
  package-service/         guest libalpm 搜索/计划/事务与恢复状态
  diagnostics/             tracing schema、metrics、crash marker
proot/
  upstream.lock
  patches/
  build-android/
rootfs/
  manifest/
  packages/                自建 Mesa 等 PKGBUILD
  overlays/                mirrorlist、默认配置
  build-rootfs/
protocol/
  control-schema/          JNI/IPC 消息定义、版本号
tests/
  device-gates/
  protocol/
  performance/
licenses/
```

依赖规则：

- `spatial-adapter` 不能进入 Smithay core；以后换 XR 宿主时 compositor 不重写。
- PRoot 只由 RuntimeSupervisor 控制，UI 不拼启动命令。
- BufferBridge 只接收通用 `BufferDescriptor` 和 `RenderTarget`，不直接操作 Compose 状态。
- 业务状态单向流：Guest/Wayland event→domain reducer→Spatial command；PICO callback→domain reducer→Wayland command。
- JNI 只传控制消息、FD 和句柄，不承载窗口业务规则。

---

## 15. APK、构建流水线与供应链

### 15.1 单 APK 内容

- Kotlin/Compose/PICO 空间应用。
- Rust/Smithay 宿主 `.so`。
- 可执行 PRoot/loader 原生库。
- `libxkbcommon` 等必要 Android native 依赖。
- 版本化 Arch ARM rootfs `.tar.zst`。
- rootfs manifest、SBOM、第三方许可证和源代码获取说明。

使用 Gradle 组织最终 APK；Rust 通过 `cargo-ndk`/受控 NDK 工具链构建，PRoot 和依赖通过固定容器化构建器构建，rootfs 在 Linux CI 生成。PICO SDK 版本随官方 BOM；AGP/NDK 版本由 version catalog 锁定。

### 15.2 构建可复现性

- 每个上游依赖固定 tag/commit + SHA-256。
- Arch 是滚动发行版，rootfs 构建必须保存 package filename/version/hash；不能声称仅凭 PKGBUILD 就能永久复现 `latest`。
- 产物执行 `readelf`/`llvm-readobj`、16 KB alignment、ABI、RPATH/RUNPATH、NEEDED 检查。
- APK 安装后自动化运行 G0 smoke test；正式签名包与 debug 包分别测。
- Mesa、PRoot、Smithay 的补丁都有来源、目的、最小测试和升级冲突检查。

### 15.3 体积与安装体验

单 APK 可能很大，且首次解包需要额外空间。发布前必须给出实测：APK 大小、下载后占用、rootfs 展开后占用、首次启动时间、更新峰值空间。不要用 `largeHeap` 掩盖解压/画面管线设计问题。若 PICO 商店对单 APK 大小有限制，需要在不改变“一次安装”的产品要求下与平台确认 expansion/asset delivery；在确认前仍按 sideload 单 APK 实现。

---

## 16. 安全、稳定性与许可证

- PRoot 不是容器安全边界；UI 明示运行 Linux 应用的权限范围。
- guest 默认无 Android 全盘存储访问；网络与 Android 应用 UID 相同，可在设置中提供总开关/提示。
- `.desktop Exec` 结构化解析，绝不直接 `sh -c`；参数、URI、field code 做 allowlist 和长度限制。
- 不默认启动 SSH、VNC、调试端口；Wayland socket 和控制 socket 位于私有 runtime 目录并校验 peer UID。
- compositor 对 surface 尺寸、shm pool、dmabuf plane、FD 数、clipboard 大小和日志速率设上限，恶意/损坏客户端不能拖死宿主。
- GPU hang/device lost 进入隔离恢复：停止相关客户端、销毁 import cache、重建 EGL/Vulkan 能力；频繁失败进入安全模式并生成诊断，不无限重启。
- PRoot GPL-2.0 分发必须提供许可证、对应源代码、补丁和构建脚本/书面获取方式；Smithay 为宽松许可证，Mesa 及 rootfs 包各自汇总。Local Desktop 是参考实现，若复制其 GPL 代码会影响整个项目许可证决策，因此只基于上游和独立实现，任何代码复用先做法务审查。

---

## 17. 必须先过的技术 Gate 与实施路线

### 17.0 本轮可行性验证的停止线

本轮不追求覆盖所有功能，也不以产品验收指标要求 probe。只回答四个问题：

|关键路径|本轮最小证据|达到后停止，不继续做|
|---|---|---|
|G1 PICO 空间承载|同一 Spatial 应用创建多个 1920×1080 WindowContainer，各有独立 Surface，主/子窗口毛玻璃策略不同|已通过；不再做完整焦点、遮挡、恢复和压力矩阵|
|G0 Linux 执行|release、非 debug APK 从合规位置启动独立 PRoot/loader，并成功运行 Arch ARM64 动态链接程序|已通过；不继续实现完整 rootfs 安装器、更新、会话监管和全部系统调用回归|
|G2 Wayland 协议核心|最小 Smithay 接受一个 `wl_shm` 客户端，完成 1920×1080 configure、commit 和像素读取|已通过；PICO Surface renderer 接线归入 Phase 3，不继续在调研期完善 IME、剪贴板、popup 和多窗口策略|
|G3 GPU GUI|同一 guest/Wayland 链中至少一个 Vulkan/Turnip 与一个 OpenGL/Zink 最小窗口真实出图，renderer 不是软件实现|本轮只部分穿透；真实出图与 G4 一并进入 Phase 4，不继续在调研期实现 linux-dmabuf/同步/host importer|

G0～G2 的真机结果加上 G3 的构建/WSI/GPU 选择部分穿透，足以给出“主技术链大致可行、GPU 出图仍为高风险 Gate”的结论并进入正式工程计划。G3/G4 必须在正式开发早期完成：即使 Phase 3 可通过 `wl_shm`/局部拷贝显示，仍不代表满足用户要求的 GPU 和发布性能目标。

### G0：release PRoot 执行链

**目的：** 排除 `run-as` 假阳性。  
**本轮结果：已通过。** `targetSdk 36`、`debuggable=false` 的 APK 从 `nativeLibraryDir` 启动独立 PRoot/loader；最小 Arch Linux ARM64 glibc rootfs 中 `/usr/bin/true` 与 Bash 子命令均退出 0，Bash 报告 `aarch64-unknown-linux-gnu`，seccomp 开/关对照均成功，未安装或调用 Termux。fork/exec、signal、线程、Unix FD passing 的完整矩阵留到 Phase 2。  
**不通过：** 优先修 PRoot loader/打包；若 vendor 策略禁止且无公开解决途径，项目需 PICO 合作权限，不能进入后续大规模开发。

### G1：一个 WindowContainer 一个 Android Surface

**目的：** 证明空间显示承载。  
**本轮结果：已通过。** SDK 6.0.0 应用已同时打开主窗口和两个 Linux 子窗口，三者均为 1920×1080；两个子窗口的 Activity、Task、Surface/BufferQueue 独立，画面不串；主窗口毛玻璃开启、Linux 窗口关闭。完整 resize、焦点、遮挡、恢复和压力测试留到 Phase 5。  
**不通过：** 向 PICO 确认支持接口；不以大画布截图切片作为长期主方案。

### G2：Smithay + `wl_shm` 单窗口

**目的：** 建立与 GPU 无关的正确性基线。  
**本轮结果：协议核心已通过。** Android ARM64 原生 Smithay 服务端在 release APK 内接受独立客户端，创建 `xdg_toplevel`、发送 1920×1080 configure，并读取 64×64 ARGB8888 `wl_shm` 的 16384 字节与首像素 `[51,102,153,255]`；总进程耗时 31ms、退出 0。G1 已另行证明 PICO 1920×1080 独立 Android Surface。  
**边界说明：** 本轮没有为了“调研完整”继续把 Smithay renderer 与 G1 Surface 拼进同一 APK；这项接线连同像素方向、Android EGL 生命周期、基础键鼠和精细 damage 归入 Phase 3，完整 IME/剪贴板归入 Phase 6。公开的 Local Desktop Android backend 已提供同类 Smithay→Android EGL 参考证据，但不能冒充本项目的集成实测。

### G3：真实 Wayland GPU 应用

**目的：** 把“枚举 GPU”推进到“GUI GPU 渲染”。  
**本轮结果：部分穿透，未通过出图 Gate。** Arch guest 已成功构建 Mesa 26.1.6 的 `platforms=wayland`、Turnip KGSL、EGL/OpenGL 和 Zink；新 ICD 的 `vulkaninfo` 声明 `VK_KHR_wayland_surface` 并识别 Turnip/Adreno 840。`vkcube-wayland` 已连接最小 Smithay、创建 1920×1080 toplevel 并选择该 GPU，但在首个可观察 buffer commit 前崩溃。当前 probe 没有 linux-dmabuf/format feedback/fence/host importer，真实 Vulkan/Zink 出图连同 G4 移入 Phase 4。不能把编译、枚举或 toplevel 创建表述为 G3 通过。

### G4：dma-buf→Android/PICO 桥

> 本项从本轮可行性前置移到正式开发早期。它决定性能等级与可同时承载的窗口数，不再要求在调研阶段把所有 format/modifier/fence 跑完。

**目的：** 确定发布性能上限。  
**测试：** 枚举并导入 format/modifier，验证 fence、damage、buffer reuse；与 wl_shm 对比延迟、带宽、功耗。  
**通过：** 至少一条稳定 L2 少拷贝路径，失败时能逐 surface 安全回退。若只有 L1，需用多窗口热/帧指标决定是否还能满足产品要求。

### G5：空间多窗口与父子关系

**测试：** 一个进程多 toplevel、两个进程、dialog parent、popup、窗口和应用双向关闭、PICO 生命周期、崩溃恢复。  
**通过：** 每个 toplevel 独立容器，popup 不漂移，parent/focus/close 无孤儿状态。

### G6：XWayland 兼容层

G0～G5 完成后再加入。运行单个 rootless XWayland 实例，由 Smithay `X11Wm` 将 `X11Surface` 关联到现有 `wl_surface/ToplevelModel`；先验证最有价值的目标应用，不承诺完整传统桌面环境。

这里有一个 Android 特有实现点：Smithay 默认的 `XWayland::spawn` 要求 `Xwayland` 是宿主 `PATH` 中可直接执行的程序，而本项目的 glibc Xwayland 位于 rootfs，不能绕过 Android W^X 直接 exec。需要给 Smithay 的进程启动层加一个很薄的 adapter，由它调用 nativeLibraryDir 中的 PRoot 可执行文件、在 guest 中启动 `/usr/bin/Xwayland`，同时原样继承 Smithay 创建的 Wayland/X11 socket FD。这个 adapter 和 FD 继承必须有独立集成测试，也是 XWayland 不进入首发主链路的原因之一。

### 分阶段交付

本节最初的 M0～M6 粗分已被真机结果后的 Phase 1～9 正式计划取代，权威任务与退出条件见 `docs/progress/phases/phase-1.md` 至 `phase-9.md`。当前摘要为：工程/日志、PRoot/rootfs、Wayland CPU/PICO Surface、GPU/G3/G4、空间多窗口、应用中心/包管理/桌面集成、可选 XWayland、发布加固、性能长稳。

这个顺序与原调研不同：Wayland 不是最后替换 X11 的优化项，而是从最早可视 PoC 就进入主架构；GPU 真实出图在 Phase 4 作为明确阻断 Gate；XWayland 是 Phase 7 可选兼容层，避免先写 X11 capture 后整体重构。

---

## 18. 风险清单与处理顺序

|风险|概率/影响|检测|处理|
|---|---|---|---|
|release 应用不能执行 PRoot/loader|中/致命|G0 正式包|nativeLibraryDir + loader；仍失败则需 PICO 平台合作|
|PICO WindowContainer 不兼容独立 Surface|中/致命|G1|AndroidExternalSurface→SurfaceView；必要时请求 PICO 官方外部纹理能力|
|Turnip A840 GUI/WSI 不稳定|中/高|G3 长稳与 device lost|锁定修复 commit；隔离 GPU 恢复；软件只作诊断，未通过不发布|
|guest dma-buf 无法被 vendor EGL 导入|中高/高|G4 format/modifier/fence matrix|反馈协商、线性 buffer、L1/L0；评估带宽与窗口上限|
|PRoot fork/exec 开销|中/中|应用启动基准|seccomp selective trace、单会话、减少守护进程、预热常用服务|
|Android phantom process/后台回收|中/高|并发进程与生命周期长测|减少子进程、前台可见状态、恢复机制、向 PICO 确认产品策略|
|Arch rolling/partial upgrade 破坏运行时|高/高|libalpm plan、升级故障注入、恢复回归|完整升级事务；项目 runtime 版本化隔离；RecoveryRequired；恢复 base|
|应用目录误报兼容|中/高|精选/发现矩阵、backend 实测|精选与未验证分层；`.desktop` 只证明可发现，不证明可用|
|多 1080p 窗口内存/热压力|高/高|真实 XR 并发、Perfetto、热测试|damage、可见性限帧、缓存上限、少拷贝、资源公平|
|输入/IME 体验不完整|中/高|中英文、快捷键、BT 键鼠|seat/xkb 与 text-input 独立模块，不能只做字符注入|
|GPL/第三方许可证遗漏|中/高|CI license/SBOM gate|随 APK 提供 notices、对应源与补丁，法务复核|

风险处理顺序必须是“致命可行性→显示正确性→GPU 真实窗口→少拷贝性能→多窗口体验→兼容层”，不应先投入完整应用扫描、桌面美化或 X11 兼容。

---

## 19. 建议的发布验收矩阵

### 功能

- 首启成功完成 rootfs 原子安装，中断可恢复。
- 应用中心毛玻璃/默认风格正确；普通用户可完成精选应用发现、安装、启动、运行管理、正常关闭和卸载。
- 未验证、需 XWayland、CLI/库包不会被误报为原生 Wayland GUI 应用。
- 终端每次启动产生新的空间窗口；同应用第二个 toplevel 也产生独立窗口。
- popup 留在父窗口，dialog 保留 parent，窗口关闭双向一致。
- 1920×1080 默认画面清晰，窗口缩放没有输入坐标偏移。
- 物理键鼠、PICO pointer、Android IME、剪贴板达到目标版本范围。
- pacman 默认走经大陆无 VPN 实测的 Arch Linux ARM 镜像候选；签名校验不被关闭。

### GPU

- capability report 证明 KGSL、Turnip、Wayland WSI、Zink renderer。
- Vulkan/OpenGL/GTK/Qt 真实窗口渲染，无软件回退。
- dma-buf 导入路径和实际回退级别在诊断页可见。
- 多窗口 30 分钟、睡眠恢复、频繁 resize 无 GPU hang/device lost。

### 性能

- 前台窗口 60 Hz 目标下帧时间分布、输入到提交延迟有基线。
- 静止窗口接近零重绘；后台/不可见窗口按策略节流。
- 2～4 个代表窗口加其它 PICO 系统窗口同时存在时，系统环境不明显抖动。
- PRoot 启动/应用启动、内存、温度、功耗和 copy 字节有可重复报告。

### 稳定性与诊断

- guest 应用崩溃、compositor client 协议错误、PRoot 意外退出、Surface 重建均可恢复。
- 日志轮转不打爆存储，无按键/剪贴板/文档正文泄露。
- 用户可一键导出包含版本、GPU report 和最近错误的诊断包。
- release APK、正式签名、非 debug 条件下重复通过 G0～G5。

---

## 20. 最终决策记录

|决策|选择|理由|
|---|---|---|
|XR 外壳|Kotlin/Compose/PICO Spatial SDK 6.0.0|官方空间窗口与生命周期能力，launcher 保持原生体验|
|Linux 运行环境|独立 Termux PRoot 分支构建|Android 兼容补丁与 selective syscall tracing 最成熟，不依赖 Termux App|
|rootfs|官方 Arch Linux ARM AArch64；pacman 镜像 = 大陆三源（nju/bfsu/hit，实测 200）优先 + 官方台湾回退（§14.6 冻结）|满足指定系统；不把 x86 Arch 的清华/科大镜像误当 Arch Linux ARM|
|显示主协议|Wayland|最贴合 per-toplevel→per-spatial-window，damage/frame/dmabuf 路径更直接|
|X11|后续 rootless XWayland|兼容存量应用，不污染主架构|
|合成器|Smithay 0.7.x 固定版本 + 最小 Android EGL backend|Rust、模块化、已有 Android 参考实现；窗口 policy 自主可控|
|Guest GPU|Vulkan: Turnip KGSL；OpenGL: Zink→Turnip|目标机已证明 KGSL 设备层，需补齐 Wayland WSI 和真实应用 Gate|
|Host GPU|Android vendor EGL/GLES|直接输出到每个 WindowContainer 的 Android Surface|
|Buffer 主路径|linux-dmabuf import，wl_shm 基线|少拷贝性能目标，同时保留通用正确性路径|
|会话拓扑|单 PRoot + 单 Smithay + 多 guest process/toplevel|低重复开销、共享桌面语义、易监管|
|默认分辨率|Linux buffer 1920×1080，空间尺寸独立|满足清晰度要求，避免把像素误当 dp/米|
|日志|统一结构化 schema + rolling JSONL + Logcat + Perfetto|跨 Kotlin/Rust/PRoot/Mesa 定位问题|

**本轮调研在 G3 部分穿透后停止。** G0～G2 已通过，G3 已证明可构建正确 Mesa 组合、Wayland WSI extension、真实 Adreno 选择和 Wayland toplevel，但没有真实出图。若继续补 linux-dmabuf/同步/host importer 就已经进入正式 Phase 4。结论冻结为“技术路线大致可行，GPU 出图和少拷贝仍是开发早期阻断 Gate”；不在调研期预先完成产品。

---

## 21. 主要资料索引

### PICO

- [PICO Spatial SDK LLM 友好索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)
- [Spatial SDK 更新说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_更新说明.md)
- [项目结构与依赖配置](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_项目结构与依赖配置.md)
- [空间容器与空间状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)
- [声明 WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)
- [打开或关闭 WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
- [管理 WindowContainer 生命周期和状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)
- [毛玻璃](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_毛玻璃.md)
- [性能优化](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_性能优化.md)

### Android

- [Android 10：应用 home 目录执行限制](https://developer.android.com/about/versions/10/behavior-changes-10)
- [Android 16 SELinux runas_app](https://android.googlesource.com/platform/system/sepolicy/+/android16-release/private/runas_app.te)
- [Android 16 SELinux app neverallow](https://android.googlesource.com/platform/system/sepolicy/+/android16-release/private/app_neverallows.te)
- [Android 16 KB page size](https://developer.android.com/guide/practices/page-sizes)
- [AndroidExternalSurface](https://developer.android.com/reference/kotlin/androidx/compose/foundation/AndroidExternalSurface.composable)
- [AHardwareBuffer](https://developer.android.com/ndk/reference/group/a-hardware-buffer)
- [AOSP PhantomProcessList](https://android.googlesource.com/platform/frameworks/base/+/master/services/core/java/com/android/server/am/PhantomProcessList.java)

### PRoot、Arch Linux ARM

- [Termux PRoot Android 分支](https://github.com/termux/proot)
- [Termux 当前 PRoot 构建配方](https://github.com/termux/termux-packages/blob/master/packages/proot/build.sh)
- [proot-rs](https://github.com/proot-me/proot-rs)
- [Arch Linux ARM Generic AArch64](https://archlinuxarm.org/platforms/armv8/generic)
- [Arch Linux ARM Downloads/签名 key](https://archlinuxarm.org/about/downloads)
- [Arch Linux ARM 镜像机制](https://archlinuxarm.org/about/mirrors)
- [Arch Linux ARM 官方 mirrorlist](https://github.com/archlinuxarm/PKGBUILDs/blob/master/core/pacman-mirrorlist/mirrorlist)

### Wayland、Smithay、Mesa

- [Wayland 架构与 buffer 交换](https://wayland.freedesktop.org/docs/book/Architecture.html)
- [Wayland 嵌入式 compositor](https://wayland.freedesktop.org/docs/book/Compositors.html)
- [Wayland XWayland 架构](https://wayland.freedesktop.org/docs/book/Xwayland.html)
- [XDG shell 协议](https://wayland.app/protocols/xdg-shell)
- [linux-dmabuf 协议](https://wayland.app/protocols/linux-dmabuf-v1)
- [X.Org X11R7.7 文档](https://www.x.org/releases/X11R7.7/doc/)
- [Smithay 项目](https://github.com/Smithay/smithay/)
- [Smithay 0.7 API](https://smithay.github.io/smithay/smithay/index.html)
- [Local Desktop Android/Smithay/PRoot 补丁说明](https://localdesktop.github.io/docs/developer/patches/)
- [Mesa EGL](https://docs.mesa3d.org/egl.html)
- [Mesa Zink](https://docs.mesa3d.org/drivers/zink.html)
- [Mesa Freedreno/Turnip](https://docs.mesa3d.org/drivers/freedreno.html)
