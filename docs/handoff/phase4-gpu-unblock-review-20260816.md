# Phase 4 GPU 阻断复核与后续交接

> 历史快照：本文保留 2026-08-16 的静态推理。其中主机命令和 Windows 工具
> 路径不再是当前要求；后续真机结论与 Linux 构建入口优先。

> 日期：2026-08-16  
> 性质：静态审查与上游资料复核；本轮未构建、未安装 APK、未运行真机实验。  
> 适用基线：PICO Swan / Android 16 / PICO OS 6.1.0、Mesa 26.1.6、Smithay 0.7.0、协议 v5。  
> 权威事实仍以 `docs/research/device-validation-phase4.md` 为准；本文只提出下一轮可执行方案，不把推断写成已验证事实。

## 1. 结论先行

Phase 4 已经完成了原计划的实现与能力盘点，但 **G3/G4 并没有技术性闭死**。当前结论只能写成：

- guest Turnip/Zink 已经初始化成功；
- PICO vendor EGL 不支持 `EGL_EXT_image_dma_buf_import[_modifiers]`，所以现有 **EGLImage L2** 路径不可达；
- 这并不等于所有 L2、L1 或标准 Wayland GPU present 路径都不可达。

本轮发现三个会改变后续排序的关键点：

1. **PRoot 没有绑定 `/dev/dma_heap/system`。** 目标设备早期 release 探针已经证明该节点可 `allocate + mmap`；锁定的 Mesa 26.1.6 Turnip KGSL 源码又明确依靠它创建可导出的 shareable BO。Phase 4 日志中的
   `VK_KHR_external_memory_fd would be unavailable` 与这个遗漏完全一致。
2. **linux-dmabuf global 被错误地只绑定到“EGL 能直接导入”。** 即使 vendor EGL 不能导入，也可以只广告 CPU 可映射的线性 ARGB/XRGB dma-buf，通过 `mmap + 同步 + damage GLES 上传` 实现真实 L1。此路径有机会让 Turnip Vulkan WSI 和 Zink Wayland EGL 真正创建 swapchain、commit buffer 并出图。
3. **当前 L0 的 119/129 ms 基线不能用于产品决策。** Debug 构建默认在每一帧执行 1920×1080 `glReadPixels`、分配约 8 MiB byte buffer、逐字节计算 FNV-1a；`bench-phase4.ps1` 又只能驱动带 debug receiver 的构建。这个 readback 位于 `frame_presented.duration_ms` 计时区间内，极可能是 8.3 fps 的主要污染源。

因此，不建议现在在“接受 L0 / 直接试 AHardwareBuffer / 暂停项目”之间三选一。建议先增加一个很短的 **Phase 4.1 GPU 桥解阻阶段**，依次验证：

1. 去掉 benchmark 的逐帧 readback 污染；
2. 绑定 system dma-heap，确认 guest shareable BO/export 能力；
3. 用最小 probe 判断 Android vendor Vulkan 是否能直接导入 dma-buf；
4. 若不能，优先打通线性 dma-buf CPU mmap 的 L1；
5. AHardwareBuffer allocation broker 只作为第三顺位，不要直接包装任意 guest dma-buf。

## 2. 静态证据

### 2.1 system dma-heap 是当前最明确的遗漏

当前 `RuntimeSupervisor.spawnSession()` 只绑定：

- `/dev/pts`
- `/dev/ptmx`
- `/dev/kgsl-3d0`

没有绑定 `/dev/dma_heap/system`。对应实现：

- `SpatialStudio/runtime-supervisor/src/main/kotlin/com/zkwz/spatialstudio/supervisor/RuntimeSupervisor.kt`

现有真机事实：

- `device-validation-early.md` 已证明 release `untrusted_app` 可在 `/dev/dma_heap/system` 上成功 allocate 和 mmap；
- `device-validation-phase4.md` §C.4 明确记录 guest Turnip 因看不到 `/dev/dma_heap/system` 或 `/dev/ion` 而关闭 `VK_KHR_external_memory_fd`。

锁定源码 `downloads/mesa/mesa-26.1.6.tar.xz` 中：

- `src/freedreno/vulkan/tu_knl_kgsl.cc` 初始化时先 `open("/dev/dma_heap/system")`；
- shareable BO 的 `bo_init_new_dmaheap()` 使用 `DMA_HEAP_IOCTL_ALLOC`；
- 得到的 dma-buf 交给 `tu_bo_init_dmabuf()` 并保留可导出的 `shared_fd`；
- 节点不可用时才打印当前真机看到的 external-memory 警告。

这不自动证明 Wayland WSI 出图，但它说明当前 G3 实验在“shareable WSI image 分配前置”上尚未满足 Mesa 自己的要求。

### 2.2 Mesa 已具备按 dmabuf feedback 选择 modifier 的路径

同一 Mesa 源码中：

- `src/freedreno/vulkan/tu_wsi.cc` 设置 `wsi_device.supports_modifiers = true`；
- `src/vulkan/wsi/wsi_common_wayland.c` 会从 surface/default dmabuf feedback 选择格式与 modifier；
- 硬件 WSI 使用 `zwp_linux_dmabuf_v1_create_params` 创建 `wl_buffer`；
- compositor 不提供 linux-dmabuf 时，硬件 WSI 没有可用 native buffer 路径，这与当前“无 FIFO present mode”现象一致。

因此，server 只广告 `DRM_FORMAT_MOD_LINEAR` 的 ARGB/XRGB，并不需要先拥有 EGLImage importer；它可以由一个 CPU mapper importer 提供真实消费能力。

### 2.3 当前能力模型把“dmabuf”错误等同于“EGL L2”

当前链路：

1. `EglBackend::import_formats()` 只返回 Smithay EGL display 的 `dmabuf_texture_formats()`；
2. 为空时 `setup_dmabuf()` 完全不创建 linux-dmabuf global；
3. `DmabufHandler::dmabuf_imported()` 只调用 `test_import_dmabuf()`，该方法只尝试 EGLImage import；
4. `RenderBackend::render()` 看到任意 `BufferType::Dma` 就直接标成 L2。

这套模型对“EGL 能导入”场景正确，但没有表达：

- L1 CPU 可映射格式集合；
- 某个 dma-buf 实际走 L1 还是 L2；
- EGL import 失败后是否真的存在 L1，而不是仅凭枚举值推断。

`buffer-bridge::choose_path(false, DmabufImportFailed)` 当前直接返回 L1，即使机械 L1 根本没有实现。这种策略在下一轮必须改成“能力 + 实际导入结果”驱动，不能让诊断误报。

### 2.4 L0 benchmark 被逐帧 readback 污染

调用链：

- `SpatialApplication.kt`：`readbackEnabled = BuildConfig.DEBUG`；
- `host-renderer/backend_impl.rs`：每次 `render()` 都在 swap 前调用 `readback_hash(1920,1080)`；
- `host-renderer/readback.rs`：每帧新建约 8 MiB `Vec<u8>`，执行同步 `glReadPixels`，再逐字节 FNV；
- `render_ms` 从进入 `render()` 一直计到 readback 和 swap 完成之后；
- `bench-phase4.ps1` 使用 debug-only 广播，因此实际测量环境必然启用上述逐帧 readback。

这会同时引入：

- GPU pipeline 强制回读/同步；
- 每帧大块内存分配；
- 约 830 万字节的 CPU 哈希循环；
- 额外的多个单像素 readback。

所以文档中的 119/129 ms 是“带完整正确性探针的 debug 帧时间”，不是 L0 发布路径的真实性能。它仍可作为回归证据保存，但不能据此决定暂停、降分辨率或限制窗口数。

## 3. 推荐执行顺序

### Step 0：先修测量，不改产品路线

目标：得到可信的 L0 对照数据，再讨论是否能暂时接受 L0。

建议：

1. 把 full-frame readback 改成显式一次性请求；默认 debug 帧也不自动回读。
2. smoke 在目标帧呈现后发送 `READBACK`，只读一次并核对 hash。
3. benchmark 使用“保留 debug receiver、关闭 readback”的配置，或单独 benchmark flag；不要为了可驱动性继续让 `BuildConfig.DEBUG` 等价于逐帧探针。
4. 分开记录：
   - damage 纹理上传耗时；
   - host draw/finish；
   - `eglSwapBuffers`；
   - frame callback 周期；
   - readback（若显式开启）。
5. 先重新测单窗口 `solid / damage / anim`，再决定是否值得立即做 2～4 窗口 L0。

停止线：得到不含 readback 的 P50/P95/P99 和有效帧数即可，不要顺手做完整 Phase 9 性能工程。

### Step 1：补 system dma-heap bind，验证 guest 导出前置

最小变更只是在 PRoot 参数加入：

```text
-b /dev/dma_heap/system
```

不要绑定整个 `/dev/dma_heap`，也不要绑定已被 SELinux 拒绝的 QCOM 私有 heap。

最小真机证据：

1. guest `stat/open` 能看到 `/dev/dma_heap/system`；
2. `vulkaninfo` 不再打印 “external_memory_fd would be unavailable”；
3. Turnip device extension 中出现预期的 fd/dma-buf external-memory 能力；
4. 一个 64×64 shareable image 能 allocation、export fd、mmap；
5. session stop/restart 后 fd、进程收敛。

这里不要直接把扩展名出现写成 G3 通过；它只回答“guest 能否产出可共享 buffer”。

### Step 2：用很小的 host Vulkan probe 排除遗漏的 L2

当前只查询过 **vendor EGL**，没有证据说明 Android vendor Vulkan 也不能导入 raw dma-buf。EGL 缺扩展不能推出 Vulkan 缺扩展。

在 Android app native 域查询：

- `VK_KHR_external_memory_fd`
- `VK_EXT_external_memory_dma_buf`
- `VK_EXT_image_drm_format_modifier`
- `VK_KHR_external_semaphore_fd` / sync-fd 相关能力
- `VK_KHR_android_surface`

扩展名只能当第一层筛选。必须继续：

1. 用 `vkGetPhysicalDeviceFormatProperties2` 枚举 RGBA8/BGRA8 的 DRM modifier；
2. 用 `vkGetPhysicalDeviceImageFormatProperties2` +
   `VkPhysicalDeviceExternalImageFormatInfo(DMA_BUF)` 查询 importable；
3. 真正导入一个 64×64、单 plane、LINEAR dma-buf；
4. sample/blit 到 PICO WindowContainer 的 ANativeWindow swapchain；
5. readback/hash 与 fence 后释放闭环。

分支：

- 真导入成功：增加独立 `VulkanHostBackend`，这是新的 L2 候选；不要把它塞进现有 EGL backend 内部。
- 只有扩展、format query 或真导入失败：记录具体 `VkResult/format/modifier`，停止投入该路径，转 Step 3。
- 只支持 `VK_ANDROID_external_memory_android_hardware_buffer`：不等于 raw dma-buf 可导入，转 Step 4。

### Step 3：优先实现线性 dma-buf CPU mapper（L1）

这是当前证据最充分、最少依赖私有 Android 接口的解阻路径。

#### 3.1 能力与协议

把能力拆成至少两组：

- `direct_import_formats`：vendor EGL/Vulkan 能直接 GPU import 的 L2 集合；
- `cpu_mappable_formats`：host 能安全 mmap 并上传的 L1 集合。

初版 L1 只允许：

- `DRM_FORMAT_ARGB8888`
- `DRM_FORMAT_XRGB8888`
- `DRM_FORMAT_MOD_LINEAR`
- 单 plane
- 1920×1080 及明确上限内尺寸

只要 L1 集合非空，就可以创建 linux-dmabuf global 和 feedback。不要再以 EGL extension 是否存在作为 global 的唯一开关。

#### 3.2 buffer 创建验证

`DmabufHandler::dmabuf_imported()` 按能力选择 importer：

1. 先尝试 L2 direct importer；
2. 若格式属于 L1 集合，做 CPU mapper 的结构验证；
3. 两者都失败才 `notifier.failed()`。

L1 至少验证：

- plane 数、fd、fourcc、modifier；
- width/height/stride/offset 的有界与整数溢出；
- `offset + stride * height` 不超过产品上限；
- 能成功 `mmap(MAP_SHARED)`；
- 映射失败只拒绝该 buffer/client，不带走 compositor。

不要一开始支持 UBWC、多 plane、YUV 或任意 vendor modifier。

#### 3.3 CPU/GPU 同步

Linux dma-buf 文档要求 CPU mmap 访问前后使用 `DMA_BUF_IOCTL_SYNC`，但它只负责 cache coherency，并不单独保证 GPU work 已完成。

建议初版正确性顺序：

1. 对 dma-buf fd `poll()` 等待隐式写 fence，或导出 sync_file 后 poll；设置有界超时；
2. `DMA_BUF_IOCTL_SYNC(START | READ)`；
3. 按 damage 读取映射内容并上传；
4. `DMA_BUF_IOCTL_SYNC(END | READ)`；
5. 上传已完成后 release Wayland buffer。

`EGL_ANDROID_native_fence_sync` 只适合把 fence 插入 host GPU command stream；L1 的 CPU 读取不能复用当前“导出 fence 后 eglWaitSync”作为唯一同步。

#### 3.4 上传实现

- 每个 `wl_buffer`/buffer identity 缓存 host GLES texture；
- 只按 damage 做 `glTexSubImage2D`，正确设置 stride/row length；
- 不在每帧构造完整 RGBA `Vec` 或 Java Bitmap；
- XRGB alpha 在 shader/texture swizzle 中固定为 1；
- Android BufferQueue 仍按 Phase 3 结论全窗 draw，damage 只限制 texture upload；
- 初版同步上传可以偏保守，稳定后再引入 PBO/ring/fence 异步化。

#### 3.5 Gate

按顺序跑：

1. guest-vk-probe：出现 FIFO、swapchain 创建、dmabuf `wl_buffer` commit；
2. host mapper hash 与 guest 固体/棋盘预期一致；
3. PICO Surface 真实可见；
4. guest-egl-probe：Zink/EGL window surface 创建并真实出图；
5. resize、Surface recreate、双 client、100 次开闭；
6. 无 readback 污染的 L1 vs L0 性能。

如果以上通过，可准确写成：

- G3-A/G3-B 通过；
- BufferBridge 实际等级 L1；
- G4 是否接受 L1 由真实性能决定。

它不能写成零拷贝或 L2，但已经满足“应用实际由 Turnip/Zink 渲染”的功能证明。

### Step 4：AHardwareBuffer 只做 allocation broker，不做任意 fd 包装

现有文档把 `AHardwareBuffer_createFromHandle` 描述成“把 guest dma-buf 包装为 AHB”的候选，这个方向过于乐观：

- Android 公共 NDK AHardwareBuffer API 列表并不包含 `AHardwareBuffer_createFromHandle`；
- 该符号声明位于 AOSP `include/vndk/hardware_buffer.h`，属于 VNDK/internal 接口，不是稳定 NDK API；
- 它会把 `native_handle_t` 交给 gralloc mapper 注册/导入；任意单 dma-buf fd 不等于一个合法的 vendor gralloc handle；
- Qualcomm buffer 可能需要 handle 中的附加 metadata、usage、stride 和 modifier 信息。

若 Step 2/3 都失败，AHB 的更可信方向是：

1. host 用公共 `AHardwareBuffer_allocate()` 分配 RGBA8 buffer，host 始终持有原 AHB；
2. 先证明该 AHB 能通过 `EGL_ANDROID_image_native_buffer` 被 vendor EGL 采样；
3. 设计很小的 allocation broker，把同一 backing memory 和必要布局传给 guest；
4. guest Turnip 以 external memory 导入并作为 WSI image 渲染；
5. compositor 通过稳定 allocation ID 找回原 host AHB，而不是收到 fd 后临时“猜”一个 AHB；
6. 完成 acquire/release fence 与三缓冲生命周期。

这通常需要自定义 Wayland allocation protocol 或 Mesa WSI 小补丁，复杂度显著高于 L1。只有在 L1 性能不能接受、host Vulkan raw-dmabuf 又失败时才值得投入。

### Step 5：最后兜底才考虑 Mesa GPU→wl_shm copy

Mesa Wayland WSI 对硬件设备默认走 native dma-buf；当前源码中的 shm 路径主要服务软件 WSI。强行让 Turnip 渲染后复制到 wl_shm 需要维护 Mesa WSI 私有补丁，还会形成 GPU→CPU copy + host upload。

该方案可以证明“GPU 应用能运行”，但性能和维护成本通常都差于标准线性 dma-buf L1，因此只作最后兜底，不应先做。

## 4. 建议的代码边界调整

若 Step 1～3 证实可行，建议保持现有模块但调整接口：

```text
buffer-bridge
  ImportCapability { DirectGpu, CpuLinear }
  BufferPath { L0, L1, L2 }
  只有机械路径成功后才能确定实际等级

host-renderer
  EglDirectImporter       EGLImage L2（当前路径）
  VulkanDirectImporter    可选 L2（仅 probe 通过后）
  LinearDmabufMapper      mmap/sync/texture upload L1
  AndroidSurfacePresenter 现有 ANativeWindow target

wayland-core
  广告所有“至少有一个真实 consumer”的格式
  dmabuf_imported 选择 importer，并把实际 importer 绑定到 buffer identity
```

不要让 `BufferType::Dma` 自动等于 L2；dma-buf 只是传输对象，L1/L2 取决于宿主如何消费。

能力报告建议新增：

- `guest_dma_heap_visible`
- `guest_external_memory_fd`
- `host_vulkan_dmabuf_import`
- `direct_import_formats`
- `cpu_mappable_formats`
- `actual_path`
- `sync_mode`
- `probe_error/result`

## 5. 止损与判定矩阵

|结果|下一步|产品含义|
|---|---|---|
|Host Vulkan 真正导入并显示 dma-buf|实现独立 Vulkan L2 backend|最优候选，继续长稳/性能 Gate|
|Host Vulkan 失败，LINEAR dma-buf 可 mmap|实现 L1，先闭合 G3-A/G3-B|GPU 应用可用；发布窗口数由性能决定|
|LINEAR mmap 仅小图成功、1080p 不稳定|检查 modifier、同步、stride；达到明确失败后停止|不要扩成完整 renderer 再判断|
|只有 AHB import 可用|评估 host-allocation broker|需要自定义协议/Mesa 补丁，单独立项|
|L1/AHB/Vulkan 全失败|无 readback 污染地重测 L0；必要时暂停 GPU 产品承诺|不能宣称 G3/G4 通过|

建议在前三个最小 Gate 完成前暂停 Phase 5 的大规模多窗口扩张，但不必停止与 GPU 无关的设计工作。

## 6. 本轮不建议做的事

- 不继续穷举 vendor EGL format/modifier；缺扩展已经是明确边界。
- 不因 `EGL_ANDROID_image_native_buffer` 存在就直接把任意 fd 塞进私有 `AHardwareBuffer_createFromHandle`。
- 不先做完整 AHB broker、Vulkan renderer 或 Mesa 私叉，再补最小 capability probe。
- 不用当前 119/129 ms debug readback 数据决定 L0 不可接受。
- 不把“system dma-heap bind 后扩展出现”写成真实出图。
- 不把 GPU→CPU readback→GPU upload 标成 L2。

## 7. 建议交给执行 AI 的第一批任务

1. 修改 benchmark/readback 门控并重测干净 L0；同步 device-validation，保留旧数据并标注测量污染，不能覆盖历史事实。
2. 在 PRoot 最小化绑定 `/dev/dma_heap/system`，跑 external-memory + 64×64 export/mmap probe。
3. 新建一次性 host Vulkan import probe，只回答 raw dma-buf L2 是否存在；达到成功/明确失败即删除 probe。
4. 若 Vulkan L2 失败，实现最小 LINEAR dmabuf mapper，仅支持单 plane ARGB/XRGB；先 64×64 hash，再 1920×1080，再接 Vulkan/Zink WSI。
5. 只有 L1 性能不达标时，另写 AHB allocation-broker 设计评审，不直接进入产品代码。

每一步都要按“问题—证据—停止线”执行，结果再同步：

- `docs/research/device-validation-phase4.md`
- `docs/progress/phases/phase-4.md`（或新增经用户确认的 Phase 4.1）
- `docs/progress/roadmap.md`
- `docs/progress/progress.md`
- 受影响模块的 `AGENTS.md`

## 8. 上游依据

- Linux kernel dma-buf 文档：mmap 本身可用于导入 buffer，但 CPU 访问必须用
  `DMA_BUF_IOCTL_SYNC START/END` 包围；GPU/设备完成还要通过 poll/sync_file 等独立同步：
  <https://docs.kernel.org/driver-api/dma-buf.html>
- Android 公共 AHardwareBuffer NDK：支持 allocate、lock、Unix socket 传递，并可绑定 EGL/Vulkan；公共函数表不包含任意 handle 包装：
  <https://developer.android.com/ndk/reference/group/a-hardware-buffer>
- AOSP VNDK 私有头中的 `AHardwareBuffer_createFromHandle`：
  <https://android.googlesource.com/platform/frameworks/native/+/refs/heads/main/libs/nativewindow/include/vndk/hardware_buffer.h>
- Vulkan DRM modifier/import 规范：dma-buf、plane offset/rowPitch、modifier 必须通过能力查询和真实导入验证：
  <https://registry.khronos.org/VulkanSC/specs/1.0-extensions/man/html/VK_EXT_image_drm_format_modifier.html>
- Vulkan dma-buf handle 定义与 import 查询约束：
  <https://registry.khronos.org/VulkanSC/specs/1.0-extensions/man/html/VkExternalMemoryHandleTypeFlagBits.html>
- 本项目固定 Mesa 源码：`downloads/mesa/mesa-26.1.6.tar.xz`，重点文件
  `tu_knl_kgsl.cc`、`tu_wsi.cc`、`wsi_common_wayland.c`。

## 9. 最终判断

当前大方向没有走歪，真正的问题是 Phase 4 的能力模型过早把“vendor EGL 不能直接导入”扩大成了“linux-dmabuf/L1/L2 全部不可用”。

最值得先做的不是 AHardwareBuffer 大工程，而是：

1. 修正性能测量；
2. 补 system dma-heap bind；
3. 查 host Vulkan raw-dmabuf import；
4. 打通标准 LINEAR dma-buf L1。

这四步都比重写架构小，而且每一步都有明确停止线。只要 L1 成功，就能先闭合用户明确要求的 Turnip/Zink 真实窗口功能链；若 host Vulkan 也支持 raw dma-buf，则仍有机会恢复高性能 L2。
