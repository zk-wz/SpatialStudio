# SpatialDesktop 项目需求与技术路线图

> 文档状态：调研结论冻结版 / 正式开发输入  
> 更新时间：2026-10-03
> 目标设备：PICO Swan（Android 16 / API 36，PICO OS 6.1.0）  
> 当前基线工程：`SpatialStudio/`（PICO Spatial SDK Planar Window）

## 1. 文档目的

本文把早期 AI 调研、补充资料论证和 PICO 真机穿透实验合并为可执行的产品需求与工程路线图。本文定义“做什么、为何这样做、做到什么程度算完成”；每个阶段的具体任务、验证方法和退出条件见 `docs/progress/phases/`。

证据优先级如下：

1. 当前目标设备上的 release、非 debug 真机结果；
2. PICO、Android、Wayland、Smithay、Mesa、Arch Linux ARM、Termux/PRoot 上游资料；
3. 可在本项目条件下复现的社区实现；
4. 早期 AI 文档中的推断。

如果规划与新的资料或真机现象冲突，以实验为准，先记录证据，再修订本文和阶段文档，禁止为了维持旧计划而绕过事实。

## 2. 产品定义

SpatialDesktop 是一个运行在 PICO Shared Space 中的 Android 空间应用。它在单个 APK 内提供独立的 Arch Linux ARM 用户空间、PRoot 运行时、Wayland 合成器和 GPU 用户态驱动，使 Linux GUI 应用的每个顶层窗口都能成为独立的 PICO 空间平面窗口。

产品不是把一张完整 Linux 桌面截图塞进一个大窗口，也不是远程桌面客户端。Android/PICO 宿主负责空间窗口、生命周期、输入和最终显示；Linux guest 负责应用及其用户空间依赖；Smithay 在两者之间维护窗口协议与缓冲区语义。

### 2.1 核心用户体验

- 默认启动只出现一个使用 PICO 原生风格和毛玻璃材质的主窗口。
- 主窗口是使用 PICO 原生风格的应用中心，提供“已安装、发现、运行中、更新与管理”；首次可启动项至少包含内置终端，并保留专业用户手动添加入口。
- “发现”面向普通用户展示本项目验证过的 Arch Linux ARM GUI 应用；完整 pacman 仓库搜索属于高级功能，库/驱动包不伪装成可启动应用。
- 用户每次打开 Linux 应用，创建一个新的空间窗口；同一应用可有多个实例。
- Linux 应用自己创建的新顶层窗口也映射为新的空间窗口；dialog、popup 与父窗口保持正确关系。
- Linux 应用窗口默认渲染分辨率为 1920×1080，关闭 PICO 毛玻璃；空间尺寸与像素分辨率独立管理。
- 崩溃、窗口关闭、PICO Surface 重建和应用恢复有清晰反馈，不留下孤儿进程或孤儿窗口。
- 用户可导出诊断包，日志默认不记录按键正文、剪贴板正文或文档内容。

### 2.2 首发范围

首个可用版本包含：

- Planar Window 类型的 PICO Shared Space 应用；
- 单 APK 内安装和启动官方 Arch Linux ARM AArch64 rootfs；
- 不依赖 Termux App 的独立 PRoot；
- Smithay Wayland compositor；
- 应用中心、受控 pacman/libalpm 图形前端、内置终端、已安装应用发现和用户手动添加；
- Linux 原生 Wayland 应用窗口、多实例、基础 parent/dialog/popup；
- Vulkan Turnip 和 OpenGL Zink→Turnip 的 GPU 路线；
- `wl_shm` 正确性/回退路径和经真机验证的 GPU 缓冲主路径；
- 键鼠/PICO pointer、基础 Android IME、剪贴板；
- 结构化日志、诊断导出、运行时恢复。

### 2.3 非首发范围

- 完整桌面环境、桌面面板、系统托盘和传统 Linux 登录会话；
- 自动承诺所有 `.desktop` 条目均兼容；未进入精选/验证矩阵的条目必须标记“未验证”；
- root、内核模块、容器 namespace/cgroup、systemd 完整系统；
- 任意发行版或 x86 应用仿真；
- 把纯 Xorg/Xvfb 作为主要显示链；
- 承诺所有 X11 应用、桌面环境组件或专有软件兼容；
- 云端账户、跨设备同步、**商店内 AUR/任意第三方仓库**、付费商店和远程桌面功能（终端可预装 yay，不进商店）；
- Volumetric Window 或 Full Stage 主界面。

## 3. 已验证事实与剩余边界

|路径|调研期结论|工程含义|
|---|---|---|
|Android/PICO 基线|Android 16/API 36、arm64-only、SELinux Enforcing、release-keys|所有关键 Gate 必须在 targetSdk 36、非 debug 包复测|
|PICO 多窗口|SDK 6.0.0 可同时创建主窗口和两个 1920×1080 Planar WindowContainer，各有独立 Activity/Task/Surface；父调用关系可观测|Planar Window 是正确模板；无需 Volumetric/Full Stage|
|材质|主窗口毛玻璃开启、Linux 子窗口关闭已在系统属性层验证|主窗口与 Linux 内容窗口使用不同容器声明/主题|
|Android 执行边界|`nativeLibraryDir` 中 ELF 可执行；写入 app data 的 ELF 即使 chmod 也被拒绝|PRoot 与 loader 必须作为 APK native libraries 提取；guest ELF 由 PRoot 接管|
|独立 Linux|非 debug APK 内的独立 PRoot 已运行最小 Arch glibc `true` 和 Bash，不调用 Termux|单 APK 路线成立；正式 rootfs 安装器仍需实现|
|PRoot 优化前置|同 UID ptrace、`PTRACE_O_TRACESECCOMP` 与 `SECCOMP_RET_TRACE` 可用|采用 Termux PRoot 分支/补丁并锁定 seccomp selective tracing；保留禁用回退|
|GPU 设备|release `untrusted_app` 可 open `/dev/kgsl-3d0` 并成功执行 KGSL property ioctl；DRM render node 被 SELinux 拒绝|只走 Freedreno/Turnip KGSL，不设计 DRM/MSM/KMS 主路径|
|内存分配|标准 `/dev/dma_heap/system` allocate+mmap 成功，QCOM 私有 heap 被拒绝|不能依赖私有 display heap；dma-buf 跨驱动导入仍需独立 Gate|
|Wayland 核心|Android ARM64 Smithay 已完成 xdg_toplevel、1920×1080 configure、`wl_shm` commit 和像素读取；Phase 3 完成产品集成|协议方向成立；Smithay renderer→PICO Surface 正式接线已完成|
|Guest GPU|Phase 4 真机：guest Turnip 26.1.6 经 KGSL+wayland WSI 真实渲染，dma-buf LINEAR 经 host CPU mapper（L1）呈现，1080p 固色逐字节 readback 一致；Zink/EGL 经 fd-less Kopper（项目补丁 0002）走同一 Turnip WSI/L1 链路真实出图。2026-08-19 发现旧 texture cache 未刷新复用 buffer，故原 P95 6ms 失真、连续帧性能待重测；宿主 EGL/Vulkan 均无 dma-buf 导入契约（G4=L2 闭死）|**G3-A/G3-B 路径正确性通过（L1）；连续动画/性能 Gate 待 cache 修复后复测；G4=L2 闭死**（device-validation-phase4 §H-M）|
|镜像源|真机实测可达大陆镜像（200）：南京大学、北外、哈工大 `archlinuxarm` 源；官方台湾镜像可达；清华/科大路径 403|release 镜像列表 = 大陆三源优先 + 官方台湾镜像回退（§8）；不照搬 x86 Arch 清华/科大镜像|

完整实验过程见 `docs/research/device-validation.md`。

## 4. 总体技术决策

### 4.1 PICO 应用类型

选择 **Planar Window**。

- 本产品的主窗口与 Linux 应用都是二维内容平面，Planar 与 Android Surface、1920×1080 buffer 和 Shared Space 多任务直接匹配。
- Volumetric Window 面向有三维边界和场景内容的应用，会引入本项目不需要的空间渲染复杂度。
- Full Stage 会占用沉浸式完整空间，违背与其它窗口共存的目标。
- Spatial Editor 与 PICO Emulator 可作为可选开发工具，但构建、CI 和真机验证不得依赖它们；已有真机时，关键行为以真机为准。

### 4.2 Wayland 与 X11

显示主协议确定为 **Wayland**。X11 不作为主实现；后续用 **rootless XWayland** 提供可选兼容层。

Wayland 的优势不是“协议名称天然更快”，而是它与本项目对象模型一致：`xdg_toplevel` 可直接映射空间窗口，`parent`、popup、damage、frame callback 和 buffer 生命周期可在每个窗口独立管理。纯 X11 主链需要再实现或集成 X server、窗口管理器、Composite/capture 和空间映射，最终仍要解决同样的 GPU 缓冲桥，工作更多且容易形成大画布架构债。

确实仍有老应用只支持 X11，也有 Electron、Java、专有软件在 Wayland 下功能不完整。成熟 Wayland compositor 通常运行 XWayland：XWayland 是完整 X server，同时作为 Wayland client；rootless 模式把每个 X11 window 与一个 `wl_surface` 关联，compositor 还需承担 X11 window manager（XWM）角色。Smithay 提供启动和 XWM 辅助，但窗口策略、进程启动与 Android/PRoot FD 继承仍由本项目完成。

因此发布层级定义为：

- Wayland MVP：只承诺验证清单中的原生 Wayland 应用；XWayland 不阻塞首次可用交付。
- 广泛兼容版：依据真实目标应用矩阵决定是否把 XWayland 设为默认安装组件。
- 不实现自有 X11 server，不承诺传统桌面环境组件和 100% Xorg 兼容。

详见 `docs/research/x11-wayland-compatibility.md`。

### 4.3 Linux 运行时

- rootfs 固定来自用户指定的官方 `ArchLinuxARM-aarch64-latest.tar.gz`，构建时保存 URL、SHA-256、获取日期和文件清单。
- PRoot 基于 Termux 维护分支自行可复现编译，剥离 Termux App 依赖，只打包本项目需要的二进制、loader、许可证和补丁。
- 会话拓扑为“单 PRoot 会话 + 单 Smithay + 多 Linux 应用进程”，避免每个窗口重复一套 rootfs/PRoot/compositor。
- 不运行完整 init/systemd；由 Android 侧 RuntimeSupervisor 管理 compositor、应用进程、退出和恢复。
- 宿主 PATH、`LD_*`、pkg-config 和 Termux 路径不得泄漏进 guest。调研时已经出现 Termux `pkg-config` 污染 Arch/glibc 构建的真实案例。
- 单会话双身份：PRoot 会话固定 `-0`；launch 消息可选 `uid`/`gid`（成对），guest-init 子进程经 fake_id0 setresuid 仿真降权并保留 caps_active（PR_SET_KEEPCAPS）；root 供 provision/PackageService 与 su 提权，spatialdesktop(1000) 供终端/应用；`/usr/local/bin/su`（guest-init argv0 分派）校验 `/etc/shadow` 后 setuid(0)；默认 root 密码 "root"、pam 固定 sha512；安全边界声明：PRoot 假身份共享同一真实 app uid，非内核级隔离，root 密码是 su 交互 UX 门。

### 4.4 GPU 与显示缓冲

Guest GPU 路线：

- Vulkan：Mesa Turnip + Freedreno KGSL；
- OpenGL/OpenGL ES：Mesa Zink → Vulkan Turnip；
- Wayland WSI：Mesa Wayland platform；
- 禁止把 llvmpipe/softpipe 当作通过，只保留为诊断安全模式。

Host 输出路线：Android vendor EGL/GLES 或 Vulkan 将每个 Linux surface 合成/提交到对应 PICO WindowContainer 的 `ANativeWindow`/Android Surface。

BufferBridge 必须能力探测并分级：

- L2：guest dma-buf 可由 host GPU 导入，使用明确同步/fence，目标主路径；
- L1：GPU 内容经受控中间拷贝进入 host GPU，允许作为兼容路径；
- L0：`wl_shm` + damage 局部 CPU 上传，正确性与恢复路径，不作为多窗口高性能承诺。

必须记录每个 surface 实际使用的层级、format、modifier、stride、同步模式和回退原因。未完成 G3/G4 前，不宣称“零拷贝”或已达到发布性能。

视频解码单独跨域处理：目标机已枚举到 QTI Codec2
`c2.qti.avc/hevc/vp9/av1.decoder`，所以硬件能力存在；但 Arch/glibc mpv
不能直接链接 Android/Bionic MediaCodec，Linux `/dev/video*` 也不是产品权限面。
固定流真机矩阵已确认 1080p60 guest mpv L0 软解/上传未达标（19.30% VO drop、
45.59 host fps；decode-only 8.48× 实时），因此新增 `media-bridge`：

- Android host 的第一版产品实现使用 framework `MediaPlayer`（内部
  MediaExtractor/Codec2），直接把解码输出交给该 PICO WindowContainer 的
  `Surface`；需要字幕/滤镜时再评估 Android libmpv，不把它作为当前硬依赖；
- guest 侧只发送结构化播放请求/控制/可访问媒体 FD，不传 1080p RGBA 帧，
  不再承担“软解→L1 上传”；
- 字幕/OSC/滤镜需求优先走 libmpv `gpu-context=android` +
  `hwdec=mediacodec`；`mediacodec_embed` 只作为无 OSD 的性能对照；
- QTI AVC decoder→测试 Surface 的最小 Debug 真机 Gate 已于 2026-08-24 连续四轮
  达到 1920×1080@60、1800/1800 帧、零丢帧。正式 `:media-bridge` 第一版随后完成：
  app-private Linux home 只读 FD、版本 1 控制接口、Android 音频与独立 PICO 容器；
  固定 HEVC 1920×1080@60/AAC 的初始两次产品 Gate 均为 3551～3552 帧、零丢帧、
  Surface P05 59.67 fps/中位 60.00 fps、AudioTrack underrun 0。后续 Debug Gate
  通过 PixelCopy 与同时间点 reference 比较证明实际动态画面，强制 Surface
  destroy/create 后继续出图/续播，并在 Linux checker 空间窗口共存时重复取得终态
  3810～4279 帧、零丢帧、P05 59.67 fps、underrun 0。字幕、佩戴条件下长稳、Release 和
  头显最终变换/目视仍未证明；guest mpv 软件路径只保留为兼容/诊断，不伪造硬解。

### 2026-09-05 视频优化范围修正

Host libmpv 是显式调用的媒体能力，不是能自动接管 VLC、GStreamer、浏览器或
Guest mpv 的系统解码兼容层。Debug 引入同一 Host 引擎的 MediaCodec/FFmpeg
双解码路径；Release 在完整矩阵闭合前保留 framework MediaPlayer。Guest 程序
继续走原有 Wayland/Turnip/L1，不能把 Host 的成绩算成 Guest 的提升。
实现边界见 [Host libmpv 复核](../research/host-libmpv-architecture.md)。

用户目标提高到 2560×1440@60，且要求窗口放大后仍流畅。先用同源视频、不同窗口
尺寸对照呈现与上传耗时，再修正通用 frame callback 调度（按连续周期而不是从
新 commit 再等 16 ms、立即 flush、定时器不累计维护耗时）。保持 hidden hold、
surface tree/圆角/方向和 buffer fence 契约；不以降清晰度、取消同步或 app_id 特判
换成绩。短样本用于定位，最终须真机长稳、其它 PICO 窗口/高质量环境共存及目视。

普通已映射窗口按周期合并重绘已做最小实验并撤回：保持首帧/resize 即时恢复、
其它 commit 只记 root dirty，在 pacing tick 上传/合成；2100×1000@60 默认路径
反而降到 50.13 次/秒、drop=116，说明增加排队周期会恶化当前客户端等待组合。
不将其作为产品默认。下一步须围绕客户端等待、BufferQueue 背压和可验证的消费时序
继续论证；禁止用假的 presentation feedback 诱导客户端换快路径。

timer/commit 现共用一次性 callback 额度，避免 tick 见空队列后迟到 commit 白等
下一周期；仍按原可见性频率节流。短测改善不等于 1440p60 达标：后续测试有严重
温控与可见性变化，必须带热状态/共存负载记录，不能只保留最好的一轮。
用户随后确认后半测试正在办公/串流电脑；**该共存场景属于 1440p60 必须覆盖的目标**，
不是应排除的噪声。不能要求空系统、关其它应用或降场景质量才通过性能 Gate；
架构调整允许跨 PRoot、呈现桥与标准解码后端，但仍优先所有客户端共享的收益。

2026-09-06 新线索先拆开验证：PICO 官方声明高负载可限制非焦点容器，但 isSighted
只是视野内可见，不是眼动。当前两个可见 tier 都是 16 ms，不能常驻抢焦点规避系统政策。
实际注视/鼠标分段与自动 OSC 显隐尚未证明单一原因；用户提出冷启动，需要区分 Host
context、Guest 进程、shader cache 和首次 UI 渲染。pre-commit acquire blocker 虽消除
5 ms hold，办公吞吐未改善，已撤回；后续异步方案必须分离 frame permission 与 buffer
就绪，不把串行等待换个线程或事件源就当作吞吐优化。详细数字只保存在 Phase 6 分册。

## 5. 目标架构

```mermaid
flowchart LR
    U["PICO 用户输入 / Android IME"] --> H["Android/PICO Host"]
    H --> WC["Window Registry + Container Host"]
    H --> RS["Runtime Supervisor"]
    H --> C["App Catalog + Package Manager Client"]
    RS --> P["独立 PRoot + Arch Linux ARM"]
    C --> PS["guest PackageService / libalpm"]
    PS --> P
    P --> A["Wayland 应用 / 可选 X11 应用"]
    A --> W["Smithay Wayland Compositor"]
    X["可选 rootless XWayland + XWM"] --> W
    A -. X11 .-> X
    W --> BM["BufferBridge: dmabuf / GPU copy / wl_shm"]
    BM --> WC
    WC --> S["每个 Planar WindowContainer 的 Android Surface"]
    H --> M["Media Bridge: 压缩媒体 FD / 控制 / Android Codec2"]
    M --> S
    H --> L["统一日志与诊断"]
    RS --> L
    W --> L
    BM --> L
```

### 5.1 建议模块边界

|模块|责任|不得承担|
|---|---|---|
|`app-shell`|PICO Application、主窗口、Compose UI、权限、用户操作|Wayland 协议和 Mesa 细节|
|`spatial-window-host`|WindowContainer 生命周期、Surface、应用自然尺寸/约束、材质、父子关系|启动任意 guest shell 命令|
|`runtime-supervisor`|rootfs 状态、PRoot 会话、进程、控制 IPC、恢复|渲染和空间 UI|
|`rootfs-manager`|校验、原子安装、迁移、恢复、镜像配置|长期运行进程|
|`app-catalog`|精选目录、已安装发现、内置终端、用户添加、`.desktop` 安全解析、兼容元数据与持久化|执行包事务或未经解析的命令字符串|
|`package-manager`|guest libalpm 事务服务、host IPC client、搜索/计划/安装/卸载/更新进度与互斥|把普通包等同 GUI 应用，或解析本地化 pacman 输出|
|`wayland-core`|Smithay globals、surface/toplevel/popup、seat、clipboard、协议限制|PICO SDK API|
|`window-model`|稳定 ID、guest surface 与空间容器映射、状态机|具体渲染后端|
|`buffer-bridge`|缓冲导入、缓存、fence、damage、L0/L1/L2 回退|窗口业务策略|
|`host-renderer`|EGL/Vulkan 生命周期、ANativeWindow、提交|guest 应用管理|
|`input-bridge`|PICO/Android 输入坐标、seat、xkb、IME 协议|应用目录和 rootfs 更新|
|`media-bridge`|Android framework MediaPlayer/Codec2、私有媒体 FD、版本化控制与指标；后续可扩展 libmpv|通用 Wayland 合成、任意 guest shell、把未压缩帧经 IPC 搬运|
|`xwayland-bridge`|可选 XWayland 进程、XWM、surface 关联|替代 Wayland 主线|
|`diagnostics`|统一 schema、Logcat、JSONL、Perfetto、导出|记录用户敏感正文|

模块间只通过明确接口传递稳定 ID、不可变事件和具名资源句柄。Kotlin/Native、Rust 与 guest 进程边界均要有版本化协议，不以全局单例或解析日志代替正式 IPC。

## 6. 功能需求

### 6.1 启动与主窗口

- **FR-001** 应用冷启动默认只创建一个 Planar 主窗口。
- **FR-002** 主窗口使用 PICO Spatial 默认视觉风格并开启毛玻璃。
- **FR-003** 主窗口是应用中心，至少提供已安装、发现、运行中、更新与管理视图；初始可启动项包含内置终端，未知应用不得伪装为已验证。
- **FR-004** rootfs 未安装时显示安装进度、所需空间、错误和重试；不得阻塞 UI 线程。
- **FR-005** 主窗口被恢复时重建 UI 状态，不重复安装 rootfs 或重复启动 supervisor。

### 6.2 应用目录与启动

- **FR-010** 终端作为受版本控制的内置条目存在。
- **FR-011** 应用中心合并随 APK 版本化的精选目录、已安装包的 XDG Desktop Entry、用户偏好与手动添加项；展示包来源、验证状态和 Wayland/XWayland 兼容标识。
- **FR-012** `.desktop Exec` 必须结构化解析 field codes 和参数，不允许把整行交给 `sh -c`。
- **FR-013** 每次点击应用默认创建新 launch instance；是否复用由具体应用策略显式决定。
- **FR-014** 删除目录条目只删除本项目配置，不卸载 Arch 包或用户数据。
- **FR-015** `Terminal=true` 应用通过受控终端 argv 包装启动；shell 本身不被视为 Wayland client。首版默认终端为独立进程模式的 foot，server/client 只经性能与故障域 A/B 后决定。
- **FR-016** 普通用户的“发现”只展示经验证的 GUI 包；高级包搜索可查看完整仓库，但必须区分库/工具/GUI 应用和未验证状态。
- **FR-017** 主窗口按 `launchId` 展示运行实例及其窗口，可聚焦、新开、正常关闭和在超时后强制停止；关闭实例、移除卡片和卸载包是三个不同操作。

### 6.3 包管理与更新

- **FR-018** guest `PackageService` 使用与 rootfs 锁定版本匹配的 libalpm，通过版本化 Unix socket 向 Android UI 输出结构化 search/plan/progress/question/result；不解析 pacman stdout 作为正式协议。list/search 使用 v5 分页（每页最多 128 项），绑定 generation 与服务实例 epoch，整批成功才发布，避免固定缓冲造成不完整包目录。plan 也按 v5 分页，基于 libalpm 准备后复制的不可变快照；tx/generation/planHash 和总项数一致、全部页完成才允许确认，不把不完整操作清单交给用户提交。详情 desktopFiles 同样按项数与转义后的字节分页，元数据一致并达到总项数才发布；本地必需元数据不可读返回错误，不伪装空列表。
- **FR-019** 安装、卸载和升级先展示不可变事务计划、下载/空间变化、依赖/冲突和运行时影响，经用户确认后提交；包签名不得关闭。
- **FR-020** 遵守 Arch 不支持 partial upgrade 的约束：刷新仓库后必须完成完整升级链；失败进入可见恢复状态并阻止继续叠加事务。**AUR/任意 PKGBUILD 不属于商店**；终端可提供 yay，发现视图不得出现 AUR 卡片。

供给维护恢复前置（2026-10-03，Phase 6.2 §R）：审计时控制连接失联会触发 Host 强杀，
guest-init EOF 也会杀直接子进程，Host 维护计数不能保护写入。后续 §S 已同步实现 v7
供给保护意图、Host 失联保留与 guest 排空；未知结果不自动重发或标成功，
使用私有 subreaper 的明确子树回执解除单命令保护，ARM 会话退出边界仍未证；
keyring/GPU rev-8 以结构化 GPG 命令模式管理 agent，监管者同时保留原命令状态；
宿主 PRoot 与最终模拟器 APK 回归已证，不能以子树正常退出代替供给成功，也不能
继承旧 ARM GPU 证据。§T 已在异常监管者的全会话后代明确排空后自然结束会话，
不补成功或杀普通应用；仍有常驻进程时保留保护。Host 取消/实际 socket 写失败
集成证据优先于扩张恢复 UI。独立
模拟器进程实验不替代 ARM PRoot/实际包事务 Gate，也不承诺抵抗 Android 强停。

### 6.4 Linux 与 Wayland 窗口

- **FR-021** 每个 `xdg_toplevel` 有稳定 `windowId`、`appId`、`launchId`、可选 `parentId`。
- **FR-022** 新 toplevel 以首个 `xdg_surface.window_geometry` 的自然尺寸创建独立 Linux
  内容 Planar WindowContainer，毛玻璃关闭；geometry 外的透明 CSD 阴影不属于容器内容，
  低于 PICO 最小尺寸的补区保持透明。
- **FR-023** 只有客户端通过 `xdg_toplevel.set_parent` 明确声明的 transient/dialog
  才作为父 PICO 容器内的附属 toplevel 合成；不以 PID、进程树、appId、标题、尺寸或
  创建时序猜父子关系。附属窗口居中、可通过合法 `xdg_toplevel.move` 在父内容内拖动，
  `xdg-dialog` modal 阻断父输入；关闭/聚焦传播遵循状态机，不靠 Activity task 偶然行为。
- **FR-024** popup 默认留在父容器内，由 compositor 裁剪和定位，避免为短命菜单创建漂浮空间窗口。
- **FR-025** Linux client、PICO 容器和 Android Activity 任一侧关闭，另两侧最终收敛且幂等；
  Guest 关闭完成后的迟到 container callback 不得重开会断开共享 client 的关闭票据。
- **FR-026** resize 期间发送节流 configure，输入坐标始终按当前 viewport/buffer transform 反算。
- **FR-027** 客户端违规尺寸、过多 surface/FD、无提交响应等不会拖死宿主。

### 6.4 输入与桌面集成

- **FR-030** 支持 PICO pointer、物理鼠标、滚轮、主键盘按键、修饰键和常见快捷键。
- **FR-031** 焦点由空间可见/交互窗口决定，并同步到 Wayland keyboard/pointer focus。
- **FR-032** Android IME 与 Wayland text-input 独立桥接；字符输入不能替代物理按键语义。
- **FR-033** 支持文本剪贴板双向同步，设置大小、类型和超时限制；文件拖放不属于首发硬要求。
- **FR-034** 音频方案独立于显示链，首发至少支持单会话播放和随应用生命周期停止。

### 6.5 GPU、回退与恢复

- **FR-040** Vulkan 与 OpenGL 应用都能报告实际 renderer，软件回退必须对诊断页可见。
- **FR-041** 每个 surface 可独立选择 L2/L1/L0，单个不兼容应用不迫使全部窗口降级。
- **FR-042** host Surface 销毁/重建时暂停提交、释放旧 import，并在新 Surface 上恢复。
- **FR-043** GPU device lost/hang 有次数限制的恢复；连续失败进入安全模式并给出诊断提示，不无限重启。
- **FR-044** 静止、遮挡或后台窗口基于 frame callback 和 PICO 生命周期降帧/停帧。

### 6.6 X11 兼容

- **FR-050** XWayland 是可选组件和 feature flag，Wayland-only 构建仍可工作。
- **FR-051** 采用 rootless 模式，一个共享实例服务常规应用；安全敏感场景可研究每应用实例但不作为默认。
- **FR-052** 通过 PRoot adapter 启动 guest `/usr/bin/Xwayland`，原样继承 Smithay 创建的 Wayland/X11 socket FD。
- **FR-053** XWM 将 X11 window、`wl_surface` 与统一 `ToplevelModel` 关联；不另建第二套空间窗口策略。
- **FR-054** X11 应用间不具备 Wayland 同等级隔离，诊断与用户文档必须说明。

### 6.7 日志与诊断

- **FR-060** Kotlin、Rust、PRoot supervisor、guest launcher、Mesa/GPU 使用统一事件字段：时间、session、component、level、event、window/launch/process ID、duration、result/error code。
- **FR-061** 开发初期即实现日志，不允许等功能完成后补打散乱字符串。
- **FR-062** release 默认输出 Logcat 摘要和私有目录 rolling JSONL；文件数与总大小有硬上限。
- **FR-063** 用户可导出脱敏诊断包，至少包含应用/SDK/rootfs/Mesa/PRoot 版本、capability report、窗口拓扑、最近错误和性能摘要。
- **FR-064** 禁止记录密码、SSH 凭据、按键正文、剪贴板正文、文件正文、完整私有路径和访问令牌。
- **FR-065** Linux 运行时页可把版本化性能基线部署到 guest home；依赖安装仍由
  用户在终端显式确认，Android UI 不执行 pacman 或任意 shell。

## 7. 非功能需求

### 7.1 体验优先的性能原则

优先级依次为：交互正确与可读性、输入响应和稳定帧、系统共存、资源效率、峰值跑分。优化不得通过模糊字体、错误缩放、丢按键、破坏 dialog/popup 或静默杀进程换取数字。

发布前建立并根据真机数据冻结预算：

- 默认前台活动窗口目标 60 Hz；无法维持时平滑降帧而不是抖动。
- 静止窗口无内容变化时接近零重绘；不可见窗口不持续满帧渲染。
- 2～4 个代表性 1080p Linux 窗口与其它 PICO 窗口共存时，Shared Space 不出现明显系统级卡顿。
- 输入事件、Wayland commit、buffer bridge、Android Surface 提交分别打点，报告 P50/P95/P99，不只给平均值。
- PRoot 启动、应用冷启动、RSS/PSS、GPU/CPU frame time、copy bytes、温度和功耗均有可重复基线。
- 提供可移植 Arch 基线：固定单/多核计算与编译、STREAM、fio、glmark2/vkmark
  和持续负载，保留原始结果并汇总 CSV/Markdown；QEMU 只验证脚本，不参与性能比较。

### 7.2 编译与运行优化

- Kotlin/R8 使用 release shrink/optimize，但 JNI/反射/PICO SDK keep rules 由测试保护。
- Rust 使用 release、LTO/`codegen-units`/panic 策略需以包体、启动和符号化权衡后固定；保留可匹配构建 ID 的独立符号。
- C/C++/Mesa/PRoot 使用 `-O2` 或实测更优配置，不盲目 `-Ofast`；明确 ARMv8-A 基线与目标设备可选调优，避免生成不兼容指令。
- 协议线程不做阻塞解压、网络、包管理或 shader cache 大量 I/O。
- 缓冲池、import cache、surface 数、每进程 FD、日志速率均有上限和指标。

### 7.3 稳定性

- rootfs 安装使用 staging + manifest 校验 + 原子切换，中断可重试。
- 用户 home/config 与可重建基础 rootfs 分离。
- guest 应用崩溃不带走 compositor；compositor 重启有窗口和用户提示策略。
- 通过冷启动、30 分钟多窗口、睡眠/唤醒、频繁 resize、Surface 重建、低存储和异常断电测试。

### 7.4 安全与供应链

- APK release 非 debug，最小 Android 权限，私有 runtime socket 校验 peer UID。
- rootfs、PRoot、Mesa、Rust/Gradle 依赖均锁版本、hash、来源并生成 SBOM。
- pacman 签名校验不得关闭；HTTP 镜像即使在包签名保护下也要评估元数据/可用性风险，并优先寻找可验证 HTTPS 路线。
- PRoot GPL-2.0、Mesa、Arch 包和其它第三方许可证随发布汇总；对应源码、补丁和构建说明可获得。
- 不复制许可证不兼容的参考项目代码；“参考架构”与“复用源码”分开审查。

## 8. rootfs 与中国大陆网络策略

1. 构建机从用户指定官方 URL 获取 rootfs，保存 SHA-256 和日期；禁止每次构建无记录地跟随 `latest`。
2. 在 staging rootfs 中写入项目维护的 mirrorlist。**真机实测最终配方（release 代码已固化，
   见 device-validation-phase3 §14.6）**：`mirrors.nju.edu.cn` → `mirrors.bfsu.edu.cn` →
   `mirrors.hit.edu.cn`（大陆三源，设备实测 200）→ `tw.mirror.archlinuxarm.org` →
   `tw2.mirror.archlinuxarm.org`（官方台湾回退）。安装期由 rootfs-manager post-extract 写入，
   provision 期由 `GuestProvisioner.ensureMirrorlist()` 幂等重写（老镜像列表换源/滚动慢）。
3. 清华 TUNA、USTC 的 x86 Arch 镜像不能因为名字相似就用于 Arch Linux ARM；2026-08-14/15
   实测相应 `archlinuxarm` 路径为 403。镜像同步前必须执行三件套修复（重写镜像列表 + 删本地
   pacman db 防 mtime 陷阱 + 缺 gnupg 时 `pacman-key --init --populate archlinuxarm`），
   缺一不可（§14.6）。
4. 大陆无 VPN 复测**已完成**：设备网络实测三大陆源 200 可达、数据库同步成功（§14.6）；
   后续若镜像滚动期出现 500/404，按 §14.6 的 `-Syu` 重试配方（3 次、30s 间隔、
   `--disable-download-timeout`）处理，不关闭签名。
5. 镜像失败可切换但不关闭签名；UI 不应把滚动发行版升级包装成无风险操作。
6. 项目自建 Mesa/PRoot 包与 Arch rolling 包分层管理，必要时锁包并提供“恢复运行时”，避免一次 `pacman -Syu` 破坏 GPU 链。

## 9. 构建与开发管线

命令行管线从 WSL2/Linux Bash 发起：

- `scripts/bootstrap-ubuntu-linux.sh` 为 Ubuntu WSL 宿主入口，
  `scripts/bootstrap-arch-linux.sh` 为 Arch WSL 宿主入口；`scripts/build-linux.sh`
  完成确定性 Debug 构建与 Gate（无参数仍先跑 Ubuntu bootstrap），Arch 用
  `scripts/build-arch-linux.sh`。
- Android Studio 2025.1.x + PICO Spatial Plugin 仍是可选 Windows IDE/PICO 插件宿主。
- 真机自动化统一使用 WSL Bash/Python 与 Linux adb 客户端；Gradle 资产任务固定调用
  Bash/Linux 脚本。USB 仍归 Windows 时，Windows adb server 仅作传输 daemon。
- PICO Spatial Editor/Emulator 是可选工具，不进入必需依赖图；本项目有真机，空间窗口、Surface、性能和 GPU Gate 以真机为准。
- CI 可在无 PICO Editor/Emulator 环境完成编译、单元测试、协议测试、许可证和文档检查；真机 Gate 由连接设备的本地/专用 runner 执行。
- 仓库布局：`SpatialStudio/` 为唯一 Android/PICO Gradle 根工程（模块 `:app`(app-shell)、`:spatial-window-host`、`:media-bridge`、`:diagnostics`、`:runtime-supervisor-api`、`:rootfs-manager`、`:runtime-supervisor`、`:compositor-host`、`:app-catalog`、`:package-manager`、`:benchmark-kit`）；`benchmarks/` 为可移植 Arch 基线资产；`native/` 为 Rust workspace；`native/package-service/` 为 guest libalpm 守护进程；`scripts/` 为命令行管线；`protocol/control-schema/v1.md` 为会话契约（IpcVersion **6**）；`protocol/package-schema/v5.md` 为包事务契约（独立版本，不升会话 IPC）；`versions/manifest.json` 为版本冻结清单。早期 `SwanTest/` 模板已移除，不再作为基线工程。
- 冻结版本（Phase 1 实测可构建，详见 `versions/manifest.json`）：Gradle 8.13、AGP 8.13.2、Kotlin 2.0.0、JBR 21.0.8、compileSdk/targetSdk 36、minSdk 35、NDK 29.0.13599879、PICO BOM 6.0.0、rustc 1.88.0、cargo-ndk 4.1.2（平台参数为大写 `-P`）。

详细环境与缓存约定见 `docs/research/development-environment.md`。

## 10. 阶段与依赖关系

|阶段|主题|关键退出条件|
|---:|---|---|
|1|工程基线、架构骨架、日志先行|Planar 主窗口真机启动；模块和日志协议可用；无 Editor/Emulator 硬依赖|
|2|独立 PRoot、完整 rootfs 与会话监管|正式 Arch rootfs 原子安装与可回滚切换；release APK 独立运行终端命令；可恢复（已完成，release UI Gate 待头显点击闭合）|
|3|Wayland CPU 正确性与 PICO Surface 集成|Smithay `wl_shm` 内容真实显示到 PICO Linux 窗口；基础输入/关闭链成立|
|4|GPU WSI、Zink 与 BufferBridge|G3-A/G3-B 的 L1 路径与固色逐字节 readback 通过；旧 cache 未刷新复用 buffer，原 P95 6ms 与连续动画结论撤回，修复后回归中；G4=L2 闭死（宿主 EGL/Vulkan 无导入契约）→ 当前可用等级 L1（见 device-validation-phase4 §H-N 与 I.5 更正）|
|5|空间多窗口、父子关系和生命周期|G5 Debug smoke 九段通过（2026-08-17）；popup 同父容器合成且 top-first；关闭/可见性/上限已测。Release 与干净多窗 bench 未作为退出条件|
|6|应用中心、离线终端/yay 与桌面集成|精选/已安装/运行中目录、libalpm 事务、**APK 含 foot/yay（设备零下载开终端）**、IME、剪贴板、音频达到 MVP 验收；商店不做 AUR|
|7|可选 XWayland 兼容层|目标 X11 应用矩阵通过；Wayland-only 不回归|
|8|打包、更新、恢复、安全与许可证|单 APK/首启/升级/恢复/SBOM/诊断完整|
|9|性能、稳定性、XR 共存与发布|真机性能预算、长稳和发布验收矩阵通过|

阶段可以因实验结果拆分或合并，但依赖顺序不能绕过：先正确性，再 GPU 真窗口，再少拷贝，再扩大兼容与性能承诺。详细计划见 `docs/progress/phases/phase-1.md` 至 `phase-9.md`。

## 11. 发布 Gate

### 11.1 可行性 Gate

- G0：release 独立 PRoot + Arch glibc ELF——已通过。
- G1：多个 PICO Planar WindowContainer + 独立 Surface——已通过。
- G2：Smithay xdg_toplevel + `wl_shm` 协议核心——已通过；**Phase 3 已完成产品集成**（同一 APK 内：wl_shm → PICO Surface 真实出图，readback hash 逐字节一致、foot 终端出图、输入/三侧关闭/100x 收敛；事实见 device-validation §14）。
- G3：同一 guest/Wayland 链的 Turnip Vulkan 与 Zink OpenGL 真实窗口——**路径正确性通过（L1），连续帧/性能回归中**：G3-A/G3-B 的 renderer、格式和固色 readback 已证明；2026-08-19 发现 L1 cache 未刷新复用 swapchain buffer，原 P50/P95 不含持续上传而撤回。修复后须以两次 anim readback 不同 + 新 bench 恢复完整 Gate。事实见 device-validation-phase4 §H-N/I.5 更正。
- G4：dma-buf→Android/PICO——**L2 闭死**：宿主 vendor EGL 无 `EGL_EXT_image_dma_buf_import[_modifiers]`、宿主 Vulkan 无 `VK_EXT_image_drm_format_modifier`（不透明导入被 re-tile）；发布等级 = **L1**。事实见 device-validation-phase4 §I。
- G5：空间多窗口/父子/生命周期——**通过（Debug，2026-08-17）**：历史 Phase 5
  九段 smoke 全绿，现行回归已整合到 `smoke-device-linux.sh`；popup 合成必须
  top-first。Release smoke 与干净 4 窗 bench 未跑。事实见
  `docs/research/device-validation-phase5.md`。
- G6：XWayland——Phase 7，可选，不阻塞 Wayland MVP。

### 11.2 MVP 验收

- 应用中心能发现/安装/卸载/启动应用和管理运行实例；终端、手动添加、每次新空间窗口行为符合需求；
- 默认 1920×1080 清晰可读，输入坐标与 resize 正确；
- 至少一组 Wayland 原生终端、GTK、Qt、Vulkan、OpenGL 应用通过；
- GPU renderer 非软件实现，实际 BufferBridge 等级可查；
- 其它 PICO 窗口共存、睡眠恢复、崩溃恢复和诊断导出通过；
- release、正式签名、无 Termux、无 Editor/Emulator 条件下重复通过。

### 11.3 广泛兼容版验收

- 在 MVP 基础上，目标 X11 应用矩阵通过 rootless XWayland；
- X11 与 Wayland 窗口统一父子/焦点/关闭策略；
- XWayland 增量资源和性能在预算内；
- 明确列出不支持的桌面环境组件、扩展和已知差异。

## 12. 风险与止损条件

|风险|处理与止损|
|---|---|
|Turnip A840 Wayland WSI/Zink 不稳定|锁定可复现 Mesa commit；先最小 vkcube/EGL，再工具包；若只能软件渲染则不进入性能发布|
|dma-buf 无法跨 guest/host 驱动导入|尝试共同 format/modifier、显式同步和 L1；若仅 L0，则以多窗口热/延迟实测决定缩减窗口数或暂停发布|
|PRoot I/O/系统调用开销过高|使用已验证 seccomp selective tracing、干净 bind/PATH、预生成缓存；不在设备上编译大型软件作为产品常态|
|Android 16 进程/后台限制|保持单会话、减少守护进程、绑定可见生命周期；需要系统特权才可稳定时，升级为 PICO 合作依赖而非隐藏设置|
|PICO SDK 行为或版本变化|固定 SDK/BOM；升级必须真机跑窗口/Surface/生命周期回归|
|Arch rolling 更新破坏运行时|版本 manifest、锁定自建 GPU 包、运行时恢复；用户 home 独立|
|XWayland 工作量扩大|只服务按价值排序的应用矩阵；不实现完整桌面、不自写 X server|
|日志泄露或体积失控|schema 审查、脱敏、速率/容量限制、导出前预览|

出现关键路线不确定时，优先制作最小、可删除、release 真机 probe。probe 只回答一个决策问题；达到证据阈值后停止，结论写入 `docs/research/device-validation.md`，临时代码不得长期留在主仓库。

## 13. 文档同步规则

- `docs/research/` 保存证据、资料论证和实验方法，不随计划愿望改写事实。
- 本文保存当前有效需求、架构与跨阶段决策。
- `docs/progress/phases/phase-x.md` 保存各阶段任务、测试和退出条件。
- `docs/progress/progress.md` 只保存当前阶段、下一步和近期决策，不复制长篇路线图。
- 根目录 `AGENTS.md` 规定每轮工作前后的更新义务。
- 任何影响范围、主路径、Gate 或阶段顺序的决策，至少同步本文、对应 phase 和 progress；新增真机事实还要同步 device-validation。

## 14. 主要依据

- [PICO Spatial SDK/空间应用入口](https://developer-cn.picoxr.com/)
- [Wayland 架构](https://wayland.freedesktop.org/docs/book/Architecture.html)
- [Wayland 嵌入式 compositor 模式](https://wayland.freedesktop.org/docs/book/Compositors.html)
- [Wayland 官方 XWayland 架构](https://wayland.freedesktop.org/docs/book/Xwayland.html)
- [Smithay 0.7 文档](https://smithay.github.io/smithay/smithay/)
- [Smithay XWayland helper](https://smithay.github.io/smithay/smithay/xwayland/struct.XWayland.html)
- [GTK Wayland backend](https://docs.gtk.org/gtk4/wayland)
- [Qt Platform Abstraction](https://doc.qt.io/qt-6/qpa.html)
- [Qt Wayland 与嵌入式系统说明](https://doc.qt.io/qt-6.8/wayland-and-qt.html)
- [Termux PRoot-Distro 上游与限制](https://github.com/termux/proot-distro)
- [Arch Linux ARM 官方镜像说明](https://archlinuxarm.org/about/mirrors)
- [Arch Linux ARM 官方 mirrorlist](https://github.com/archlinuxarm/PKGBUILDs/blob/master/core/pacman-mirrorlist/mirrorlist)
- [pacman/libalpm 前端接口](https://man.archlinux.org/man/pacman.8.en)
- [Desktop Entry Specification 1.5](https://specifications.freedesktop.org/desktop-entry/latest/)
- [Arch Linux ARM aarch64 foot 包](https://archlinuxarm.org/packages/aarch64/foot)


### 实施顺序补充（2026-10-03）

在 Phase 6.1 剩余 ARM Gate 与 Phase 6.2 W0 尚未闭合时，按 phase-6.2 §1.1 并行
实施不依赖空间端点的设置存储/应用中心偏好。当前切片限启动页与发现默认分类及其
真实消费者；不改变 S6、W0、窗口迁移和性能退出条件，不把偏好页视作环绕工作区。
