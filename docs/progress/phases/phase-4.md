# Phase 4：Turnip Wayland WSI、Zink 与 BufferBridge

## 目标

打通用户明确要求的 GPU 路线：Arch guest 中 Vulkan 应用通过 Turnip/KGSL 和 Wayland WSI 真实出图，OpenGL 应用通过 Zink→Turnip 真实出图；随后验证 guest buffer 到 Android/PICO Surface 的共享/导入能力，确定 L2/L1/L0 发布主路径。

这是发布性能的首个阻断阶段。`vulkaninfo` 能枚举 Adreno、ICD 能创建设备、Mesa 能编译，都不等同于本阶段通过。

## 前置条件与调研遗留

- release 应用域已成功访问 KGSL；DRM render node 不可用，因此只使用 `freedreno-kmds=kgsl`。
- Termux 原生 Mesa 26.0.6 实测声明 `VK_KHR_wayland_surface`，证明目标代码生态存在；产品不能依赖 Termux 二进制。
- guest 原有 `/usr/local/lib/libvulkan_freedreno.so` 的自建 Mesa 26.1.6 配置为 `platforms=[]`、无 EGL/OpenGL/Zink，只能枚举设备。
- 调研重建 WSI/Zink 时发现 PRoot PATH 尾部可见 Termux prefix，缺失 guest `pkg-config` 会导致 Bionic 头文件污染 glibc 构建。正式构建必须在隔离构建机/容器中完成，真机只跑产物。
- Phase 3 已有可观察 `wl_shm` baseline 和 PICO host renderer。

## 任务

> 执行结果摘要（事实见 device-validation-phase4；4.1 轮为 §H-L）：
> 2026-08-15 初轮：1 ✅、6 部分、7 L0 仅；2/3/4/5 受阻于宿主能力边界（G4 分支 C）。
> 2026-08-16 解阻轮（复核见 docs/handoff/phase4-gpu-unblock-review-20260816.md）：
> **G3-A/G3-B 的 L1 路径与固色逐字节 readback 通过**；G3-B 4.2 轮通过
> （fd-less Zink Kopper 补丁 0002 → Turnip WSI → L1，§8）；G4=L2 闭死
> （宿主 EGL 无导入扩展 + 宿主 Vulkan 无 modifier 契约，不透明导入被
> re-tile）。2026-08-19 发现 L1 cache 未刷新复用 buffer，原 P95 6ms 与
> 连续动画结论撤回，修复后回归中；当前路径等级 = **L1**。

> 收尾轮：smoke-phase4 Debug **30/30 ALL PASS**；修复探针关闭挂死
> （Mesa present 节流死锁，孤儿进程）、JSONL 轮转 delta 失效、探针启动
> 时序抖动（§L）。



### 1. 可复现 Mesa 产物（✅ 完成）

- Mesa 26.1.6 锁定；WSL2 archlinux x86_64 交叉构建（aarch64-linux-gnu-gcc +
  Arch Linux ARM sysroot），当前由 `scripts/build-mesa-linux.sh` 幂等复现，ELF 门全绿，
  artifact sha256 `ea2141abe…539076b`（4.1 轮 KGSL+libdrm 修复后；manifest 已更新）。
- 输出独立前缀 `/opt/spatial-gpu`（APK asset 交付），不覆盖系统 Mesa；ICD JSON
  + EGL vendor JSON 双分派（无 LD_LIBRARY_PATH）；Mesa 26 glvnd 构建无
  libGLESv2_mesa（GLESv2 走 glvnd dispatcher）。
- 4.1 关键修复：纯 KGSL 构建必须保留 libdrm（补丁
  `upstream/patches/mesa/0001-keep-kms-drm-for-kgsl-wayland-wsi.patch` +
  meson-log 门），否则 wsi_common 的 DRM 图像路径被编译掉而 wayland WSI
  仍引用它 → 每个 dmabuf swapchain 创建必崩（device-validation-phase4 §I.2）。

### 2. G3-A：Vulkan Wayland WSI（✅ 通过，L1）

**结果**（4.1 轮）：guest Turnip 26.1.6 经 KGSL+wayland WSI 创建 LINEAR dmabuf
swapchain（modifier=0x0，FIFO），host 经 L1 CPU mapper（fence poll +
DMA_BUF_IOCTL_SYNC + import_memory）上传呈现。solid RGB(16,32,48) 全帧
readback hash `3300064823994729253` 与宿主预计算值**逐字节一致**
（当时无内容圆角）。2026-09-04 起内容圆角使 pixel_00 透明，Gate 改断言
中心像素 RGB(16,32,48)；补丁目录重编后 Debug `--full --quick` 仍为 L1。
初轮受阻原因（无 dmabuf 全局 + 探针未开
swapchain/external-memory 扩展 + 帧节流死锁 + Mesa libdrm 缺失）全部修复。
旧 benchmark 因复用 buffer 未刷新而失真，见 task 7 更正。

### 3. G3-B：OpenGL Zink（⚠️ 受阻，Mesa 平台限制）

**结果**：Zink/EGL 栈加载与枚举正常；`eglCreateWindowSurface` 失败 0x3003
（`failed to get driver name for fd -1`）。Mesa 26.1.6 EGL Wayland 平台窗口
surface 需要 dri3/gbm（DRM 设备 fd），KGSL-only 栈无 DRM 节点（/dev/dri
SELinux 拒绝）。smoke 断言受阻签名，不伪造通过。

### 4. linux-dmabuf 与格式协商（✅ 完成，v3 + L1 集）

**结果**：dmabuf 全局按"真实消费者能力"广告：import_formats（L2，宿主空）∪
cpu_mappable_formats（L1：ARGB/XRGB/ABGR/XBGR8888 + LINEAR）。4.1 轮改 v3
全局（legacy format/modifier 事件；default-feedback 表的 shm 接收在 Mesa 26.1.6
guest 侧触发同族 SIGBUS）。`dmabuf_buffer_created` 记录每个 buffer 的
fourcc/modifier/实际路径（L1）。

### 5. 同步与呈现（✅ 完成，L1 同步链）

**结果**：L1 同步链实机运行：`DMA_BUF_IOCTL_EXPORT_SYNC_FILE`（flags=RW）+ poll
有界等待 + `DMA_BUF_IOCTL_SYNC` START/END|READ（smithay sync_plane）+ 延后一帧
释放。导出不可用时降级不中断（`dmabuf_l1_fence` debug 事件）。L2 的
EGL_ANDROID_native_fence_sync acquire 路径保留（宿主扩展存在）。

### 6. BufferBridge 分级与回退（✅ 完成）

**结果**：能力模型拆为 `import_formats`（L2）与 `cpu_mappable_formats`（L1）；
`dmabuf_imported` 按 L2→L1 选择 importer，失败才拒绝；`frame_presented` 携带
实际 path/acquire_mode/upload/draw/swap 分项计时；`buffer_path` 事件记录
真实等级 L1。

### 7. 性能基线（⚠️ L1 修复后待重测）

**更正（2026-08-19）**：frame_presented 逐帧计数正确，但 L1 texture cache
只上传每个 swapchain allocation 的首帧，此后复用旧 texture；因此旧 L1
P50=3ms/P95=6ms 没有测到持续上传，撤回 PASS。已改为每次 present 等 fence
并按 damage `update_memory`，smoke 新增两次 anim readback hash 必须不同；
修复后的单窗/多窗 baseline 待重跑。L0 P50=2ms/P95=4ms 不受此 L1 缺陷影响。

### 2. G3-A 原始任务定义

- Smithay 宣告 Vulkan WSI 所需 Wayland globals；至少 xdg-shell，硬件 buffer 路径通常还需 linux-dmabuf 与同步能力。
- 在同一产品 Wayland socket 运行 `vkcube --wsi wayland` 或受控最小 Vulkan 客户端。
- 分阶段记录：instance extensions、physical device/driver、`vkCreateWaylandSurfaceKHR`、surface formats/present modes、swapchain create、image acquire/present、Wayland buffer commit。
- renderer/driver 必须为 Turnip/Adreno 840，不得是 lavapipe/llvmpipe；ICD 选择由显式配置和诊断报告确认。
- 真实内容最终显示到 PICO Surface；只创建 swapchain 未呈现不算通过。

### 3. G3-B 原始任务定义

- 使用 EGL Wayland 最小程序和至少一个真实 GTK/Qt/终端 OpenGL 场景，显式 `GALLIUM_DRIVER=zink`（仅在需要时）并记录 EGL/GL vendor、renderer、version。
- renderer 必须明确为 Zink on Turnip/Adreno，不能是 softpipe/llvmpipe；验证 buffer commit 与 PICO 显示。
- 运行 shader compile/cache、resize、窗口隐藏/恢复和 context destroy/recreate 基础循环。
- 确认 Vulkan 与 Zink 可同 session/多进程共存，不要求每应用独立 compositor。

### 4. linux-dmabuf 原始任务定义

- 在 Smithay 实现/启用 linux-dmabuf global，能力来自真实 host importer，不广告无法导入的 format/modifier。
- 枚举 guest Turnip 导出的 DRM fourcc、modifier、plane、stride/offset，与 Android vendor EGL/Vulkan import 能力求交集。
- 不依赖 `/dev/dri/renderD128`；验证 KGSL/Android dma-buf FD 的实际来源和生命周期。
- 以标准 `/dev/dma_heap/system` 已可用作为候选，但每次 allocation/export/import 都以 ioctl/EGL/Vulkan 返回为准；不得假定 QCOM 私有 heap。
- 实现 buffer cache key、FD ownership/dup/close、plane 上限、尺寸/overflow 验证和客户端配额。

### 5. 同步与呈现 原始任务定义

- 先确定 implicit sync 是否在 guest Turnip 与 vendor importer 间可靠，再验证 explicit sync/fence；日志记录 acquire/release fence 类型与等待时间。
- 防止 compositor 在 client 渲染完成前采样，或在 host 使用结束前 release buffer。
- 与 PICO/Android Surface 的 frame pacing 对齐；不能让 guest 无限制提前渲染积压 swapchain。
- 处理 ANativeWindow 重建、context/device lost、buffer format change；import cache 与 Surface 生命周期分离但正确失效。

### 6. BufferBridge 原始任务定义

- L2：dma-buf 直接/少拷贝导入 host renderer。证明格式、modifier、同步、damage、buffer reuse 和 30 分钟基础稳定性。
- L1：若不能直接采样，以 GPU copy/中间 Android-compatible image 转换，测量额外 GPU time 和带宽。
- L0：复用 Phase 3 `wl_shm` 局部上传。单 surface 回退，保留清晰提示和原因码。
- capability report 在启动与变化时输出：KGSL、ICD/Mesa、Vulkan WSI、Zink、dmabuf intersection、sync、实际 level。
- 不允许“GPU client 内部渲染后 readback 到 CPU”被标成 L2。

### 7. 性能基线 原始任务定义

- 同一 1920×1080 场景比较 L0/L1/L2 的 CPU/GPU ms、copy bytes、内存、输入到提交、掉帧和温度。
- 使用静止、文本滚动、局部动画、全屏动画、resize 五类 workload。
- 记录编译参数和 shader cache warm/cold；不以单次 vkcube FPS 代表办公应用。
- 给 Phase 5/9 提供窗口数和帧率初始预算，但最终预算仍由多窗口 XR 共存测试冻结。

### 8. 关闭状态机与 G3-B 恢复（4.2 收尾轮，2026-08-16）

**G3-B = 通过（Zink Kopper→Turnip WSI→L1）**：launcher env 改
`MESA_LOADER_DRIVER_OVERRIDE=zink`（Gate 0 负结果暴露两个真实分发缺陷：
glvnd 只读嵌套 `ICD.library_path`、vendor 库缺 `$ORIGIN` RUNPATH，均已固化
进 build-in-wsl.sh）；Mesa 补丁 0001 keep-kms-drm 与
`upstream/patches/mesa/0002-wayland-fdless-zink-kopper.patch`
（0002 两个 hunk：`dri2_initialize_wayland` 的 Options.Zink 分支 +
`dri2_setup_device` software 记账）；真机 `GL_RENDERER=zink(Adreno 840
MESA_TURNIP)`、L1 逐字节 readback `12439611807826952997`、anim avg 4.3-5.4ms、
CLOSE 一帧收敛、与 vk 并发共存；smoke-phase4 G3-B 段改成功断言全绿。
剩余：真实 GL 工具包应用（gtk4，设备网络受限延期）；vkcube 的
`VK_KHR_display` 实例拒绝（Turnip KGSL 上游限制，候选补丁 0003，见
device-validation-phase4 §M.3）。

**关闭状态机（phase-5 任务 5 提前，见 phase-5.md 任务 5 指引）**：
`CloseTicket`（client grace 4000ms → kill_client → process grace 1500ms →
`on_close_escalated` upcall → supervisor stopLaunch）+ renderer 统一 drain
（`begin_window_close`/`poll_window_drain` 非阻塞）+ closing commit 快速
release。真机修复两个真实缺陷：`launchCommand` 超时删 pending 致 stopLaunch
永远空转（升级链断裂）；nativeStart 丢失 `#[no_mangle]` 被 LTO 整体 DCE。
`scripts/smoke-phase5-close.ps1` 六段矩阵（正常/ignore-close/SIGSTOP/dual
故障域/双 client 隔离/200 轮开闭+fd 平稳）全绿。
事实见 device-validation-phase4 §M-N。

## 验证与退出条件

- G3-A：同一 Arch/PRoot/Smithay/PICO 链中 Turnip Vulkan 窗口真实显示，日志证明 WSI/swapchain/present 和非软件 renderer。
- G3-B：Zink OpenGL/EGL Wayland 窗口真实显示，renderer 非软件。
- G4：至少一条可持续显示的 L2 或经性能接受的 L1；若只有 L0，必须给出 2～4 窗口实测并由产品决策是否降级/暂停。
- 频繁 resize、Surface 重建、两个 GPU client、30 分钟循环无未恢复 device lost/hang/FD 泄漏。
- capability report、fallback reason 和符号化 GPU 错误可由诊断包导出。
- Mesa 构建完全可复现，不依赖 Termux App 或设备内临时编译环境。

## 暂不做

- 不在本阶段扩张应用目录、XWayland 或完整 GTK/Qt 兼容矩阵。
- 不对所有 format/modifier 做穷举；先打通并锁定目标设备有效交集，再扩展。
- 不用隐藏软件回退通过 Gate。

## 风险与止损

- 若 Turnip KGSL WSI 本身失败：最小化到官方/Termux 可工作配置差异，锁 commit；需要私有 PICO 接口时明确升级合作风险。
- 若 linux-dmabuf 跨驱动失败：实现 L1 并测真机；L0 多窗口超预算则不进入发布，不在文档中宣称 GPU 已“打通”。
- 若 Zink 不稳定但 Vulkan 稳定：仍不满足办公 OpenGL 兼容目标；限定应用不是默认解决方案，需记录独立阻断。
