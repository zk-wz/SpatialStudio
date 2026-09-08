# 真机验证 Phase 4：GPU/WSI/BufferBridge 能力矩阵与 Gate 结果

> 真机：PICO Swan B3110（PICO OS 6.1.0，Android 16），serial `PB331XPGL6150029G`。
> 日期：2026-08-15（Phase 4 初轮）+ 2026-08-16（Phase 4.1 解阻轮，本文 §H 起）。
> 本文件只记录事实与复现；产品结论同步在 roadmap/phase-4/progress。
> 版本基线：Mesa 26.1.6（WSL 交叉构建）、vulkan-icd-loader 1.4.357.0、
> libglvnd 1.7.0、Smithay 0.7.0（vendored + libEGL 补丁）。

## §A 构建链（主机侧，已验证）

1. Mesa 26.1.6 在 WSL2 archlinux（x86_64）交叉构建成功：`aarch64-linux-gnu-gcc` 16.1.0
   + Arch Linux ARM aarch64 包 sysroot（`/opt/sd-arm-sysroot`）。meson 方向：
   `platforms=wayland vulkan-drivers=freedreno freedreno-kmds=kgsl
   gallium-drivers=zink egl glvnd gles2`，`glx/gbm/llvm/libunwind/spirv-tools` 关。
   产物：`libvulkan_freedreno.so`、`libEGL_mesa.so`、`libgallium-26.1.6.so`；
   ELF 门（AArch64 DYN + NEEDED 白名单 + 无绝对 RPATH）全绿。
   **Mesa 26 glvnd 构建不产出 `libGLESv2_mesa.so`**（GLESv2 经 guest glvnd
   `libGLESv2.so.2` dispatcher 路由到 EGL vendor；ARM 仓库 mesa 26.1.7 包同布局）。
2. 关键踩坑（已固化进 `scripts/mesa/build-in-wsl.sh`）：
   - ARM 仓库签名引导：先下载官方 `archlinuxarm.gpg`（PKGBUILDs 仓库）并
     `pacman-key --lsign-key`（仅 `--add` 不够，pacman 要求 local trust）；
     SigLevel 全程 Required。
   - ARM 包 post-install 脚本在 x86_64 宿主 execv aarch64 二进制 → 报
     Exec format error 但文件已解包；以文件存在性验证代替退出码。
   - WSL 宿主必须完整 `pacman -Syu`：只升 python 不升 glibc 会破坏 meson
     （`GLIBC_2.44 not found`）。
   - 交叉链接禁用 `-L $SYSROOT/usr/lib`（sysroot 的 libc.so 链接脚本内是
     绝对 `/usr/lib` GROUP 路径，会把宿主 x86 libc 拉进搜索路径）；目标库
     按显式路径传参，libffi 依赖用 `-Wl,-rpath-link` 解析。
   - `-Dspirv-tools=disabled` 必须显式关：sysroot 有 spirv-tools 时 Turnip
     会链接 `libSPIRV-Tools.so`，给 guest 引入无谓运行时依赖。
3. Vulkan ICD JSON：meson 产物名是 `freedreno_icd.armv8-a.json`（按 cpu 命名）；
   且 **loader 1.4.357 优先读嵌套 `ICD.library_path`**（顶层
   `library_path` 存在时仍被忽略）——嵌套项必须与顶层一起改写为相对路径，
   否则报 `loader_icd_scan: Failed loading library … /usr/local/lib/…`。
4. GPU 探针客户端（C、动态 glibc）交叉构建通过；`VK_USE_PLATFORM_WAYLAND_KHR`
   必须在包含 vulkan.h 前定义；c11 严格模式需 `_POSIX_C_SOURCE 200809L`。

## §B 主机 GPU 能力矩阵（G4 决策点 → 分支 C）

compositor 启动期 `gpu_capability` 事件 + `files/linux/runtime/gpu-capability.json`：

| 项 | 实测值 | 判定 |
| --- | --- | --- |
| `/dev/kgsl-3d0` open | true | 与早期 B2 一致 |
| KGSL chip_id | `1141180977` = `0x44050A31`（Adreno A8xx） | 与早期 B2 一致 |
| `EGL_EXT_image_dma_buf_import` | **缺失** | **G4 阻断** |
| `EGL_EXT_image_dma_buf_import_modifiers` | **缺失** | **G4 阻断** |
| `EGL_ANDROID_native_fence_sync` / `EGL_KHR_fence_sync` | 存在 | acquire-fence 等待可用 |
| `EGL_ANDROID_image_native_buffer` | 存在 | AHardwareBuffer 导入存在（≠ dma-buf 导入） |
| `stat(/dev/kgsl-3d0).st_rdev` | `120064` | feedback main_device 可用 |

结论：**PICO OS 6.1.0 的 Qualcomm vendor EGL 不导出 dma-buf 导入扩展**。
§H 进一步证明 host Vulkan 也无法消费 guest 线性 dma-buf → **L2 在此固件上闭死**，
发布等级 = L1（§I 实测打通）。

## §C Guest GPU 栈（已验证，输出链被 §B 阻断 → §I 解阻）

1. **Turnip Vulkan 加载成功**（guest 内 `vulkaninfo --summary`，env
   `VK_DRIVER_FILES=/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json`）：
   deviceName=`Adreno (TM) 840`、driverID=`DRIVER_ID_MESA_TURNIP`、
   driverName=`turnip Mesa driver`、driverInfo=`Mesa 26.1.6`、apiVersion=1.4.354、
   `VK_KHR_wayland_surface` revision 6 已声明。
2. **Zink/EGL 初始化成功**（guest-egl-probe）：`EGL_VENDOR=Mesa Project`、
   `EGL_VERSION=1.5`，glvnd `50_spatial.json` 分派正确；Turnip 作为 Zink 后端
   被加载（TU 警告行证明）。随后 `eglCreateWindowSurface` 失败
   `0x3003`（EGL_BAD_ALLOC）。§J 定位：Mesa EGL Wayland 平台的窗口 surface
   需要 DRM 设备（dri3/gbm），KGSL-only 栈没有 → **G3-B 的 EGL 窗口路径
   在此固件上不可达**（Mesa 平台限制，非 compositor 缺陷）。
3. guest Turnip 警告：`Unable to open neither /dev/dma_heap/system nor
   /dev/ion, VK_KHR_external_memory_fd would be unavailable`——PRoot 未绑定
   dma-heap 时出现；§I.1 绑定后消失。

## §D Gate 判定（G3/G4，2026-08-15 初轮）

| Gate | 状态 | 证据 |
| --- | --- | --- |
| G3-A Turnip WSI 真实出图 | **受阻**（guest GPU 栈就绪；present 被 §B 阻断） | §C.1 + §C.3 |
| G3-B Zink 真实出图 | **受阻**（同上） | §C.2 |
| G4 host dma-buf 导入 | **受阻（contingency C）** | §B 扩展名缺失 |
| L0（wl_shm） | 通过（Phase 3 基线，v5 栈回归 ✓） | foot 出图 + readback hash + bench |

## §E 本阶段发现并修复的产品缺陷

1. **guest-init 版本滞留（真实产品缺陷）**：rootfs 安装时才 stage
   `libspatial_guestinit.so`；App 更新后旧 rootfs 里仍是 v4 guest-init，
   与新 APK（v5）握手失败（errorCode 4011）。修复：session 启动前
   host 侧幂等重 stage（RuntimeSupervisor.prepareStartLocked）。
2. **原生资产生产任务缓存陈旧**：仅按产物存在性判断是否重建，源码变更后仍复制
   旧二进制。修复：Linux 构建任务将源码、清单和构建脚本全部登记为输入，并在复制
   APK 资产前执行 ELF/符号校验。
3. **gpu-provision marker 无版本**：新 Mesa artifact 上线时 marker 命中跳过
   重供给，guest 滞留旧驱动。修复：marker 写入 `GPU_PROVISION_REV` 修订号，
   不匹配自动重供给。
4. **native-bridge Cargo.toml `[lib]` 段被误删**（一次编辑事故）：
   name/crate-type 丢失 → 只产 rlib 不产 cdylib → APK 带旧 .so。修复并
   全量重建；教训：Cargo.toml 结构性编辑后必须核对 `[lib]` 完整。
5. **vk_host_probe 链接污染**：cc crate 的多个 build 目录残留旧
   `libvk_host_probe.a`，链接时新旧对象并存（二进制同时含新旧错误串）。
   修复：清理全部 native-bridge build-script 输出目录后重建。
6. **frame_presented 被 JSONL 层 1Hz 限流** → bench 采样失真（1 帧/秒快照
   代替逐帧）。修复：frame_presented 不再限流（1MiB 轮转兜底），
   frame_upload/input_event 保持限流。

## §F 复现方法

1. `./scripts/build-mesa-linux.sh`（Linux 交叉构建 + ELF 门 + asset 落盘）。
2. `./scripts/build-gpuclients-linux.sh`（探针交叉构建 + ELF 门）。
3. `./scripts/build-linux.sh --skip-bootstrap`，再用 `scripts/install.ps1` 安装 Debug APK。
4. 广播 `COMPOSITOR_START` → 读 `files/linux/runtime/gpu-capability.json`。
5. 广播 `START_SESSION` → `GPU_PROVISION`（pacman 包 + `/opt/spatial-gpu` 解包）。
6. 广播 `GPU_PROBE probe=vk mode=solid`（G3-A）→ 广播 `READBACK window_id=<wid>`
   → native JSONL `frame_readback_hash`（期望 §I.3）。
7. 广播 `HOST_VK_PROBE` → `files/linux/runtime/host-vk-probe.json`（§H 矩阵）。
8. guest 内（RUN_CMD）`vulkaninfo --summary` 验证 Turnip 枚举。

## §G 清理状态

- 主机：tmp/ 探针产物、debug Mesa、APK 拆解、gdb 回放文件已删；WSL
  `/opt/sd-dbg-build` 调试构建树已删。
- 设备端：guest 内调试工具 gdb/strace 已卸载；无残留下载/凭据。

---

# Phase 4.1 解阻轮（2026-08-16）

## §H 宿主 Vulkan 导入探针（G4/L2 最终判定：闭死）

host Vulkan（Android vendor 驱动，`HOST_VK_PROBE` 广播 → JNI →
`libspatial_native.so` 内 C 探针，dlopen `libvulkan.so` 全程动态加载）：

| 项 | 实测值 |
| --- | --- |
| physical device | Adreno (TM) 840, integrated, Vulkan 1.4.x |
| `VK_KHR_external_memory_fd` / `VK_EXT_external_memory_dma_buf` | **存在** |
| `VK_EXT_image_drm_format_modifier` | **缺失** |
| `VK_KHR_external_semaphore_fd` | 存在（export 实测 `VK_ERROR_OUT_OF_HOST_MEMORY`） |
| modifier 导入 query（RGBA8/BGRA8, LINEAR） | `VK_ERROR_EXTENSION_NOT_PRESENT` |
| 无 modifier 的不透明 fd 导入（dma_heap 分配 + OPTIMAL 导入） | 导入本身成功，**内容双向不匹配**：CPU 写入模式经 image→staging 拷贝 hash 不一致；GPU clear 后 dma-buf mmap 字节不是线性 clear 色 → 驱动对导入 buffer 做了隐藏 re-tiling |

结论：宿主 EGL 无导入扩展 + 宿主 Vulkan 无 modifier 契约（不透明导入会被
re-tile）→ **G4 L2 在此固件上技术性闭死**。判定矩阵分支："Host Vulkan 失败，
LINEAR dma-buf 可 mmap → 实现 L1"。

## §I L1 打通与 G3-A 通过

### I.1 前置修复（guest 导出能力）

1. PRoot 增绑 `-b /dev/dma_heap/system`（B4 事实：release 域可 open/alloc/mmap；
   QCOM 私有 heap 保持拒绝）。
2. guest 探针 vkCreateDevice 增开 `VK_KHR_swapchain` +
   `VK_KHR_external_memory_fd` + `VK_EXT_external_memory_dma_buf` +
   `VK_EXT_image_drm_format_modifier`（缺 swapchain 扩展时 loader 报
   "Driver's function pointer was NULL"；缺 external-memory 时 WSI 调用
   NULL dispatch → SIGBUS）。

### I.2 Mesa 构建修复（关键根因）

**症状**：guest vkCreateSwapchainKHR 内 SIGBUS（release 构建）/
debug 构建 assert `wsi_common.c:438 get_blit_type: Invalid image type`。
定位链路：WSL 交叉构建 debug 版 Mesa → guest gdb/strace 复现 →
符号化断言。

**根因**：Mesa 26.1.6 `meson.build:331`——纯 KGSL Turnip 构建
（`freedreno-kmds=kgsl` 且无 MSM/DRM gallium）**故意置
`system_has_kms_drm = false`**（"Android 上链接 libdrm 是兼容性风险"），
把 wsi_common 的 DRM 图像路径整个编译掉；但 `wsi_common_wayland.c` 仍
无条件赋值 `WSI_IMAGE_TYPE_DRM` → `get_blit_type` UNREACHABLE。上游假设
"Android 没有 wayland WSI"，本工程同时有 KGSL + wayland → 组合破裂。

**修复**（当时固化于 `scripts/mesa/build-in-wsl.sh` 幂等 sed + meson-log 门；
2026-09-04 收口为 `upstream/patches/mesa/0001-keep-kms-drm-for-kgsl-wayland-wsi.patch`，
与 0002 一并由 `scripts/lib/apply-patch.sh` 对锁定 tarball 应用）：
把该行改为 `system_has_kms_drm = true`，libdrm 重新链入（guest 侧由
GPU provision 的 libdrm + systemd-libs 包提供 libudev）。产物 ELF 门
白名单增 `libudev.so.1`；artifact sha256 `ea2141abe0…`（manifest 已更新）。

### I.3 G3-A 实测通过（逐字节证据）

链路：guest Turnip 渲染 solid RGB(16,32,48) → B8G8R8A8 surface →
`zwp_linux_buffer_params_v1`（v3 全局，XRGB8888 + LINEAR）→ host L1
mmap（fence poll + DMA_BUF_IOCTL_SYNC）→ `ImportMem::import_memory`
（fourcc 转换处理 Mesa 的 BGRA-in-XRGB 约定）→ 全窗绘制 →
READBACK（预 swap，one-shot 控制）：

```text
dmabuf_buffer_created fourcc=0x34325258 modifier=0 path=L1 planes=1 (x4)
toplevel_mapped 1920x1080
dmabuf_l1_upload bytes=8294400 pixel_first=[48,32,16,255] pixel_center=[48,32,16,255]
frame_presented path=L1 duration_ms=14 upload_ms=10 draw_ms=1 swap_ms=2
frame_readback_hash hash=3300064823994729253 pixel_00=[16,32,48,255] pixel_center=[16,32,48,255]
```

`3300064823994729253` = 宿主预计算 RGB(16,32,48)+α255 全帧 FNV-1a-64，
**逐字节一致** → **G3-A 通过**（guest GPU 真实渲染经 L1 呈现在 PICO 窗口）。
2026-09-04 起 host 内容圆角会把 framebuffer 四角打成透明，全帧 hash 不再等于
该值；当前 Gate 断言 `pixel_center=[16,32,48,255]` 且 `path=L1`。

### I.4 关键实现细节（均已落入代码）

1. **dmabuf 全局**：v3 全局（legacy format/modifier 事件）替代
   default-feedback 构建。feedback 表的 shm 接收路径曾在 guest 侧触发
   同类 SIGBUS（strace 定位在 feedback 表读取后）；v3 是 Mesa 26 完全
   支持的 pre-feedback 协议。格式集 = import ∪ L1 集
   （ARGB/XRGB/ABGR/XBGR8888 + LINEAR）。
2. **L1 格式约定**（Mesa `wsi_common_wayland.c` 映射表）：
   XRGB8888/ARGB8888 fourcc 携带 **BGRA 字节序**（B8G8R8A8 surface），
   XBGR/ABGR 携带 RGBA 字节序——`import_memory` 的 fourcc 转换负责纠正，
   compositor 不做手工 swizzle。
3. **READBACK 时机修复**：one-shot READBACK 必须发生在 render() 内
   finish 之后、swap 之前（Android BufferQueue 的排队缓冲在两次 commit
   之间可能是从未绘制的零帧——此前读到全零帧的假阴性）。实现：
   `RenderBackend::request_readback` 一次性标志 + 下一次 render 预 swap
   读回 + `frame_readback_hash` INFO 事件。
4. **探针帧节流死锁修复**：vk 探针在 present 之后 arm frame callback
   再等待——该 callback 只在下一次 commit 才送达 → 死锁在 1fps。Mesa
   FIFO WSI 自带 callback 节流，探针侧等待删除；egl 探针改为
   swap 之前 arm（eglSwapBuffers 的 commit 会携带它）。
5. **fence 导出 flags**：`DMA_BUF_IOCTL_EXPORT_SYNC_FILE` 需
   `flags=DMA_BUF_SYNC_RW(3)`（0 被内核拒绝）；导出不可用时降级
   （debug 事件 `dmabuf_l1_fence export_unavailable`，不中断渲染）。

### I.5 L1 性能基线（无 readback 污染，逐帧事件）

> **2026-08-19 更正**：以下 P50/P95 不能继续作为发布性能依据。
> `L1TextureCache` 把 `wl_buffer` 错当不可变帧：swapchain 重用同一 buffer 时
> 直接返回首次上传的纹理，跳过 acquire fence 与像素刷新。因而逐帧事件仍在，
> 但只有最初 3～4 个 allocation 真正上传，低估了视频/Chromium 的持续成本，
> 也会在首轮后冻结旧帧。现已改为 cache 只复用 GLES texture allocation，
> 每次 present 按 damage `update_memory`；修复后须重跑本节 bench。固色
> readback 仍证明格式/路径正确，但不证明动画连续性和持续吞吐。

`scripts/bench-phase4.ps1`（frame_presented 不限流后逐帧采样）：

```text
L1 vk anim: samples=641 P50=3ms P95=6ms   (guest Turnip 60fps anim)
L0 shm anim: samples=315 P50=2ms P95=4ms
L1 P95 <= 16.7ms: PASS
```

（初轮 119/129ms 基线 = 逐帧 glReadPixels 污染的 debug 帧时间，已废弃为
性能依据，保留为历史记录。）

## §J G3-B（Zink/EGL 窗口）判定：受阻于 Mesa 平台限制

`eglCreateWindowSurface failed (0x3003)` + `libEGL warning: failed to get
driver name for fd -1`。Mesa 26.1.6 的 EGL Wayland 平台窗口 surface 需要
dri3/gbm（DRM 设备 fd）；KGSL-only 栈没有 DRM 节点（/dev/dri 被 SELinux
拒绝）。Zink/GLES 栈本身加载与枚举正常（EGL_VENDOR/EGL_VERSION 输出），
但 GL 应用的窗口呈现路径需要上游 Mesa 支持无 DRM 的 wayland 窗口表面
（当前不存在）或 DRM 节点（当前被拒绝）。

G3-B 状态 = **受阻（平台限制）**；G3-A 已证明同一条 L1 链路对 Vulkan
客户端可用。smoke-phase4 断言受阻签名（EGL_VENDOR=Mesa Project + 0x3003；
GL_RENDERER/zink 在窗口表面创建失败前不可能打印，不作断言），不伪造通过。

## §K 判定矩阵落点

| 复查项 | 落点 |
| --- | --- |
| Host Vulkan 真正导入并显示 dma-buf | 否（§H 双向内容不匹配） |
| Host Vulkan 失败，LINEAR dma-buf 可 mmap | **是 → L1 已实现并闭合 G3-A** |
| AHB import 可用 | 未验证（EGL_ANDROID_image_native_buffer 存在；L1 已满足功能需要，AHB broker 不再必要） |
| L1/AHB/Vulkan 全失败 | 否（L1 通过） |

产品机械路径 = **L1**（guest GPU 渲染 + host CPU mmap 上传）；持续帧性能以
I.5 的 2026-08-19 更正为准，修复后 P95 尚未重测。

## §L Phase 4.1 收尾：smoke-phase4 稳定化（2026-08-16）

`scripts/smoke-phase4.ps1`（Debug）真机 **30/30 ALL PASS**，三处真实缺陷修复：

### L.1 探针关闭挂死（孤儿进程，根因 = Mesa present 节流）

**症状**：CLOSE_WINDOW 后 vk 探针进程不退出（`guest_cmd_exit` 缺失，ps 可见
`guest-vk-probe` 孤儿，约 20fps 持续烧 GPU），单飞 launcher 拒绝后续 egl/anim
探针 → smoke 级联失败；`/proc/<pid>/syscall` = futex（futex_wait）。

**根因**：Mesa `wsi_common_queue_present` 对 swapchain image 的 release fence
做 `WaitForFences(~0ull)` 节流（wsi_common.c:2119）；该 fence 由 wl_buffer.release
事件驱动，而 release 事件只在 Mesa 私有事件队列的 dispatch（acquire 内部）时
处理。探针在 present 节流 futex 中阻塞时不再 dispatch → release 永远不送达 →
永久死锁。关窗后合成器停止渲染/释放，必现。

**修复**（guest-vk-probe，全部真机验证）：
1. acquire 改 500ms 有界超时；`VK_TIMEOUT` → dispatch → 检查 close/term；
2. frame callback 在 present 的 commit **之前** arm（同 egl 探针结论），
   present 后 `probe_wait_frame` 带 dispatch 等待——dispatch 同时消化
   xdg close（默认队列）与 Mesa release（WSI 队列），节流永不触发死锁；
3. 循环内零 `vkQueueWaitIdle`（submit 会等 dmabuf 隐式 fence、present 会等
   节流 fence，关窗后均不前进）；内容序由 L1 mapper 的 host 侧 fence poll 保证；
4. 退出路径只 `vkDestroySwapchainKHR` 后 return（`vkDeviceWaitIdle`/device
   destroy 会等卡死的 present——run 3/4 实测孤儿即此）。内核随进程回收 KGSL
   上下文；合成器随连接断开释放 dmabuf 引用。

验证：CLOSE → 探针一帧内退出（run 6 实测 exit frames 正常打印、无孤儿进程）；
egl 受阻探针 100ms 内自退；dual 段两个客户端均退出。

### L.2 smoke 读档与断言修正

1. **JSONL 轮转打废 delta（两轮）**：native/Kotlin 均为 4MiB×N 滚动文件；
   60fps 逐帧 frame_presented 使 native 段在 smoke 中途轮转。第一轮修复 =
   NativeLog/KotlinLog 按最旧→最新拼接全部段（设备 shell 不展开 run-as
   glob，显式文件名）；但轮转**丢弃最旧段**时整个拼接串位移，substring
   mark 仍会读出假空 delta（dual 段 count=0 实测，探针实际渲染正常）。
   最终修复 = **哨兵行 delta**：段起始时记录当前最后一行，delta = 哨兵
   最后一次出现之后的内容；哨兵被轮转掉则整段兜底（宁多勿空）。
2. **探针启动时序**：改为每段广播后轮询 Kotlin JSONL 的 `guest_cmd_launch`
   （≤30s）再进断言窗口。单飞拒发无事件（超时即失败）；快速退出探针发射
   error 变体（无 mode 字段），egl 轮询 pattern 只匹配 `"probe":"egl"`。
3. **退出事件 mark 位置**：必须取在 CLOSE_WINDOW 广播**之前**（探针在 close
   后一帧内退出，落在 CloseWindowById 的 sleep 内；mark 取其后必然漏）。
4. **L1 断言**：`"path":"L1"`（frame_presented）——buffer_path 事件不含等级字段。
5. **session-output 跨会话累积**：探针 stdout 断言改段内增量（SessDelta）。
6. **dual 段收敛**：窗口 id 取自段内增量；关闭后数 ≥2 条 guest_cmd_exit。

### L.3 遗留

- 合成器对“宿主关窗但客户端不回 ack”的强制升级（grace 后销毁 surface/连接）
  与“释放全部在途 dmabuf 使客户端 present 完成”曾属 Phase 5 关闭状态机范围；
  已在 4.2 收尾轮提前实现（§N），真实应用按“先销毁 swapchain 再退出”的
  标准顺序不受影响。

---

# Phase 4.2 收尾轮（2026-08-16）：G3-B fd-less Kopper + 关闭状态机

## §M G3-B：Zink Kopper→Turnip WSI→L1（通过）

### M.1 Gate 0（零补丁探测，结果为负并暴露两个真实分发缺陷）

只把 launcher env 从 `GALLIUM_DRIVER=zink` 换成 `MESA_LOADER_DRIVER_OVERRIDE=zink`
（无 `LIBGL_ALWAYS_SOFTWARE`）后真机探测：

- `GL_RENDERER=llvmpipe (LLVM 22.1.8) Mesa 26.1.7-arch1.1` —— **系统 Mesa**
  （Arch 仓库 26.1.7）在渲染，不是 `/opt/spatial-gpu` 的 26.1.6 项目构建。
  根因（libglvnd 1.7.0 `libeglvendor.c` 逐行核对）：glvnd EGL 只读
  `ICD.library_path`（嵌套键）；项目 vendor JSON 只改写了顶层键（Vulkan ICD
  风格约定），嵌套键仍是 meson 默认的裸名 `libEGL_mesa.so.0` → dlopen 解析到
  `/usr/lib` 的系统 Mesa。旧文档 §C.2 “50_spatial.json 分派正确”结论错误，
  已废弃。
- 把嵌套键修为前缀相对路径后（设备端热修验证），`eglGetDisplay` 返回
  EGL_NO_DISPLAY：glvnd 不像 Vulkan loader 那样给 vendor 库目录加搜索路径，
  `/opt/spatial-gpu/lib/libEGL_mesa.so` 的 NEEDED `libgallium-26.1.6.so`
  无法解析 → vendor 加载失败。
- 两个缺陷都固化进 `scripts/mesa/build-in-wsl.sh`：vendor JSON 顶层+嵌套
  双键改写 + 内容门；`patchelf --set-rpath '$ORIGIN'` 后处理 + readelf 门
  （meson 的 `c_link_args=-Wl,-rpath,$ORIGIN` 被 install 期 rpath 清洗，
  已实测无效）。
- 零补丁下系统 Mesa 的 Zink 在 fd-less 时同样在 `dri2_setup_device` 失败并
  回退软件渲染 —— 源级确认 fd-less Kopper 的 EGLDevice 记账是唯一剩余障碍，
  因此不再单独产出一版零补丁 0x3001 产物（Gate 0 的判断价值已由上述两个
  分发缺陷的发现覆盖）。

### M.2 Gate 1：Mesa 26.1.6 补丁 0002 + 真机通过

补丁 `upstream/patches/mesa/0002-wayland-fdless-zink-kopper.patch`（两个 hunk，
`platform_wayland.c`）：

1. `dri2_initialize_wayland`：`disp->Options.Zink || ForceSoftware` 进
   swrast/Kopper 初始化（原逻辑只在 ForceSoftware 时进入）；
2. `dri2_initialize_wayland_swrast`：`fdless_kopper = kopper && fd_render_gpu < 0`
   时 `dri2_setup_device(..., software=true)`（fd 恒为 -1：`dri2_display_create`
   已显式置 -1；EGLDevice 走 software 记账，Zink 的真实 Vulkan 设备仍由
   Turnip ICD 选择）。

构建/登记：`scripts/lib/apply-patch.sh` 对锁定 tarball 按序应用 0001+0002。
2026-09-04 按该路径重编，artifactSha256
`9bbc6e40e50e78960c2fbfb79dbda0fcc1d9f334dd47f2f7b8c0e27869df45c5`，
`GPU_PROVISION_REV = gpu-rev-4-patch-files`。此前磁盘包 `c92ca1eb…` 与
manifest 旧值 `e0e1b088…` 已不一致，以本次重编为准。

真机证据（2026-09-04，`PB331XPGL6150029G`，`smoke-device-linux.sh --full --quick` 全绿）：

```text
vk-probe device=Adreno (TM) 840 driver=turnip Mesa driver driverinfo=Mesa 26.1.6 api=1.4.354
egl-probe EGL_VENDOR=Mesa Project EGL_VERSION=1.5
egl-probe GL_VENDOR=Mesa GL_RENDERER=zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)) GL_VERSION=OpenGL ES 3.2 Mesa 26.1.6
frame_presented path=L1
pixel_center=[16,32,48,255] pixel_00=[0,0,0,0]  # 内容圆角切四角
orient hash=13130542287972177165 pixel_center=[0,0,255,255]
```

历史真机证据（`PB331XPGL6150029G`，当时 smoke-phase4 全量回归、尚无内容圆角）：

```text
egl-probe EGL_VENDOR=Mesa Project EGL_VERSION=1.5
egl-probe GL_VENDOR=Mesa GL_RENDERER=zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP)) GL_VERSION=OpenGL ES 3.2 Mesa 26.1.6
frame_presented path=L1 acquire_mode=cpu_mmap
frame_readback_hash hash=12439611807826952997 pixel_00=[64,80,96,255]  (宿主预计算 RGB(64,80,96) FNV-1a 全帧)
egl-probe exit frames=1660  (CLOSE 后一帧内退出，exitCode=0)
```

- egl anim 15s：avg_ms 4.3-5.4（≤16.7 PASS）、L1 样本 614；
- 同 session 并发 vk anim + egl solid：两窗口各自 `path=L1`；
- smoke-phase4 G3-B 段改为成功断言（color 16,32,48 复用 `$VK_HASH`）并全绿；
- 与 vk 探针相同的关闭纪律（arm cb 先于 present、有界 acquire、零无限等待）。

### M.3 边界与遗留

- `vkEnumeratePhysicalDevices reported zero accessible devices`（vkcube /
  vulkaninfo）：Turnip KGSL 在 instance 启用 `VK_KHR_display` 时整体拒绝
  （`tu_knl_kgsl.cc:1784` `I can't KHR_display`）。G3-A 探针不启用该扩展故
  不受影响；Zink 同样不启用，GL 应用不受影响。真实 Vulkan 应用兼容性 =
  容忍性补丁或上游修复（候选 0003），本轮不做。
- 真实 GL 工具包应用（gtk4-demo）未跑：guest 未装 gtk4，设备 WiFi
  ~10-20KB/s 下载约 32MB 不现实；列入 Phase 5/9 应用矩阵。
- G3-B 稳定性按 handoff §3.7 第 7 条 = smoke-phase5-close 的 100x 开闭
  （vk+egl 各 100 轮）已通过（§N）。

## §N 关闭状态机（4.2 提前实现；smoke-phase5-close 全矩阵）

### N.1 设计落点

- `wayland-core::close::CloseTicket` + `window_model::EscalationTimer`
  （纯计时阶梯，host 单测 7 条）；ticket 存活期独立于 ToplevelModel；
  escalation 阶梯 = client grace(4000ms, 可配 `closeClientGraceMs`) 断
  Wayland client（`backend_handle().kill_client`，整 client 故障域）→
  process grace(1500ms, `closeProcessGraceMs`) 经新 upcall
  `on_close_escalated(term_sent)` → supervisor `stopLaunch`（guest-init
  TERM→2s→SIGKILL 进程组）；`rendererDrainTimeoutMs`(5000ms) 内用
  `SyncPoint::is_reached()` 非阻塞轮询 drain，超时强制走阶梯并 forget。
- host-renderer：`begin_window_close`/`poll_window_drain`/`forget_window`
  统一 drain（`detach` 不再直接丢弃 last_sync/立即 release deferred）；
  closing commit 快速 release（新 buffer 未消费立即还、frame cb 立即 done、
  不进 current_buffers/不渲染）。
- 升级末端只信 launchId：`launch_id == null` 时只断 client 不猜 pid。

### N.2 真机矩阵（smoke-phase5-close.ps1，438+ 断言全绿）

| 场景 | 证据 |
| --- | --- |
| 正常收敛 | close_requested → xdg_close_sent → close_ticket_closed（elapsed ~20ms）→ guest_cmd_exit，无 escalation，无孤儿 |
| ignore-close（stubborn 探针） | client_disconnect @+4.0s → term_sent @+5.5s → 探针退出；Kotlin CLOSE_ESCALATED 事件带 launchId |
| event-loop-stuck（SIGSTOP） | 同一阶梯由合成器 timer 推进；guest-init KILL 回收 |
| dual stubborn（单 client 双 toplevel） | escalation 恰一次（2 事件）→ 整 client 故障域 |
| 双 client 隔离 | vk escalation 不影响 foot 窗口（无 toplevel_closed），foot 按需关闭 |
| 100x 开闭（vk+egl 各 100） | 每轮 close_ticket_closed、零 escalation、零孤儿；fd 预热 +63 后平台期（30 轮 233→234 平稳） |

### N.3 本阶段发现并修复的真实缺陷

1. **`RuntimeSupervisor.launchCommand` 超时即删 pending 条目**：探针/终端
   都是 3s 超时的长驻 launch，`stopLaunch` 永远命中 `pending==null` → TERM
   从未发出（升级链在 Kotlin 侧断裂）。修复：超时只表示“停止等待结果”，
   pending 保留到 Exit 消息（`stopLaunch` 幂等，真实升级首测即暴露）。
2. **native-bridge `nativeStart` 丢失 `#[no_mangle]`**（编辑事故）：符号被
   改名 + LTO 把整个 compositor 调用图 DCE —— lib 只剩 JNI 壳、真机无
   合成器事件，且 ELF 门不覆盖导出符号（2.8MB→990KB 体积骤降是特征）。
   教训：Cargo.toml/`#[no_mangle]` 结构性编辑后必须核对 JNI 导出表。
3. 关闭先于 close 的容器路径（容器先灭、模型先移除）不再漏发 xdg close：
   ticket 在 `handle_close_window` 无条件建票（window_to_client 关联），
   模型移除不影响阶梯与 drain。

### N.4 退出条件对照

smoke-phase5-close 六段覆盖 handoff §2.7 的 7 场景（close 先后、dmabuf
current=deferred 同对象、100x 无孤儿无 pending 票、fd 平稳）。释放面 =
`release_window_buffers` 按对象 identity 去重各 release 一次。

## §O Mesa 26.2.2 升级（2026-09-06）

### 问题、来源与停止线

按用户要求，将项目私有 Guest Turnip/KGSL + Zink 从 26.1.6 升至 26.2.2；不替换
Android vendor GPU 驱动，不修改 L1 同步/合成策略，不把版本更新等同于办公共存
1440p60 性能通过。成功证据为源码/资产身份、Linux Debug 总 Gate，以及本轮
Vulkan/Zink 精确版本、L1 像素和 G5 窗口回归。性能 A/B、长稳和 Release 独立验收。

- 上游：[Mesa 26.2.2 发布说明](https://docs.mesa3d.org/relnotes/26.2.2.html)，
  访问日期 2026-09-06；包含 gen8 TEX_LINE_OFFSET、pipeline cache feedback 等修复，
  不能仅凭 release notes 推导本机收益。
- 官方 tarball SHA-256：
  `eeb29ca7e56cfaa8e8a79538dcf834e3b18e501c31bef5145e959ea437cc4216`。
- 原有 Mesa 0001/0002 在新 vanilla 源码上可重复应用，内容/hash 不变；未加入
  `VK_KHR_display` 候选 0003。构建目录按 Mesa 版本隔离，避免重用旧 Meson 配置。
- 新资产 SHA-256：
  `03b5479332de4e71a588abe70a73c5829754224a53f1ab947ddae3e64e91fd3e`；
  `GPU_PROVISION_REV=gpu-rev-5-mesa-26.2.2`。
- 按 pico-spatial-sdk skill 核对 PICO 官方 6.1 语料及
  [容器生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)。
  这只约束可见性/焦点语义，不证明驱动性能或最终头显呈现。

### 排查路径与修复

- 最新 Debug 包新增 Host libmpv，而本机 Ubuntu 原环境缺少其 autotools 等构建工具。
  将 Gradle 的 libmpv 任务接入既有 `run-arch-linux.sh`，使用项目内 Arch 构建域；
  不向主机系统安装工具，不依赖模拟器。新增主机测试锁定该入口。
  首轮完整构建在 libxml2 配置阶段因该构建域缺少 `git` 失败；构建入口补齐缺失
  工具检测，仅在项目 Arch 域执行完整签名 `pacman -Syu --needed`，不改第三方源码。
- 原 smoke 只在累积 session output 搜索 Mesa/Turnip，无法证明升级实际生效。
  改为每个探针的本轮输出同时匹配精确版本和驱动身份，并重读供给 marker；主机
  测试拒绝旧版本、版本前缀碰撞、llvmpipe 与无结构文本。Mesa 补丁 hash 同时纳入测试。
- 保留本机旧 26.1.6 驱动缓存供后续核验（下节确认其不等于历史补丁闭环资产）；新打包额外检查对应版本 libgallium，
  防止旧缓存仅凭“存在”通过。交叉 sysroot 的 ARM post-install hook 仍有已知执行
  警告；以头库检查、实际链接和 ELF Gate 判定构建，不将 hook 警告包装成设备事实。

### 验证状态

- 已验证：Mesa 编译、AArch64 ELF/依赖/RUNPATH、资产 SHA、补丁双次应用及新增主机测试。
- Linux Debug 总 Gate 通过：511 个 Gradle task，Rust/JVM 单测、模块边界、arm64-only、
  16K LOAD、27 个 JNI 导出及资产检查通过。构建记录
  `tmp/mesa-upgrade-26.2.2/build-debug-retry.log`；首轮缺 git 的失败日志保留。
- Debug 真机完整 `--full --quick` smoke 全绿，耗时 140.3 秒；报告
  `tmp/smoke-device-20260906-171236/report.md`。Vulkan/Turnip 与 OpenGL/Zink 本轮均
  报告 Mesa 26.2.2、`path=L1`，中心像素 `[16,32,48,255]`；方向、客户端自主 geometry
  resize、双顶层/显式 parent、popup/subsurface、关闭升级及三轮开闭全部通过。
- 设备实际 `libvulkan_freedreno.so` 与 `libgallium-26.2.2.so` 的 SHA-256 分别为
  `e8cda75514caec35242bf177006fae3e080bbeb074d582c9d8d07743a7159b40`、
  `30262460e60c580ea7bf423e35547426f9b04f49c93e1daba974cd8200ada1a7`，与本轮资产逐一相同。
- APK SHA-256：`8ace9202776882a45512f333f7deaab855502c4fec8e7246fd65152724fb5921`；
  实现提交 `14b52cc`。同签名覆盖安装，未卸载、未清除 rootfs/Linux home；smoke
  验证 rootfs READY，并完成本轮 GPU 供给与匹配修订 marker。
- 本轮设备预检没有项目 GPU marker，`/opt/spatial-gpu` 尚未部署；不能把后续新部署
  写成已完成旧设备驱动的原位迁移测试。

### 未证明与复现

未证明：同条件 Mesa A/B 性能、1440p60 零丢帧、长时热稳、全部 GL/Vulkan 功能、
完整实际应用矩阵、旧 GPU 前缀原位迁移、Release、头显最终清晰度/流畅度。
G4 Guest-owned dma-buf 图像导入的既有失败结论不变；本轮未做 Host-owned AHB PoC。

Debug 复现：

```bash
bash scripts/build-mesa-linux.sh
bash scripts/build-linux.sh --skip-bootstrap
bash scripts/install-linux.sh --configuration Debug
bash scripts/smoke-device-linux.sh --full --quick
```

Release 由用户执行，先准备正式 `SpatialStudio/keystore/keystore.properties`：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
bash scripts/install-linux.sh --configuration Release --allow-data-reset
bash scripts/smoke-device-linux.sh --configuration Release
```

Debug↔Release 签名冲突会卸载并清除 app 数据、rootfs 与 Linux home，换装前备份，
重装后恢复 rootfs/overlay。Release smoke 仅断言无 Debug probe receiver/benchmark
service、非 DEBUGGABLE 等静态项，不覆盖真实像素、驱动性能、空间窗口交互或头显目视。
本地主机日志与旧驱动缓存位于 gitignored `tmp/mesa-upgrade-26.2.2/`，不提交。

### 用户 A/B 包归档（2026-09-06，本地主机验证）

用户要求保留升级前后 APK 自行体验。本轮未安装/切换设备，未新增真机或性能结论。
本机旧缓存 hash 为 `8f3eb15d…afc01`，不等于 §N 的 `9bbc6e40…45c5`，因此没有将
它作为历史已验证驱动发给用户。改从锁定 26.1.6 tarball + 相同 0001/0002 重建旧版，
以相同应用提交 `a41af1e` 生成对照包；它不是历史 APK 原件，也不继承历史二进制 Gate。

归档目录 `downloads/gpu-driver-ab-20260906/` 按用户要求保留，不作普通缓存清理：

- A：`before-mesa-26.1.6-debug.apk`，SHA-256
  `1461a990d1846facf03a8db26c9f20e5ec5e8337b6dd4b82188d3fe6ec98694b`；
  重建 Mesa 资产 `8c76b130098270710f9a3fb438313faf7b0d18f63f89d6677296514698105a14`，
  专用 marker `gpu-ab-20260906-mesa-26.1.6`。
- B：`after-mesa-26.2.2-debug.apk`，是上文已过真机 smoke 的原包，SHA-256
  `8ace9202776882a45512f333f7deaab855502c4fec8e7246fd65152724fb5921`。
- 已验证：旧 Mesa 1297 步编译、补丁双次应用、ELF 门；对照包 Gradle 单测/模块边界
  通过（488 task）。为保持单变量，打包复用已过总 Gate 的非 GPU 二进制/资产，
  显式跳过对应生产任务；不是再次运行完整 Rust/资产生产 Gate。
- 首轮本地打包未等待旧资产校验/复制完成，`mergeDebugAssets` 仍用新资产；包内 SHA
  检查拒绝该包。确认旧资产落盘后重打通过；错误包从未安装，已由正确包替换，失败日志保留。
- 最终两包均通过 v2 签名校验、同证书。解压逐项哈希仅 `assets/gpu-mesa.tar.zst`
  和含供给版本/修订的 `classes5.dex` 不同；Android Manifest、其它 DEX、Host JNI、
  rootfs/guest-base、播放器等相同。工作区代码、标准 Mesa 资产与标准 APK 恢复新版。
- 本地 `README.md` 给出 A→核对 marker/库 hash→实时 Vulkan/Zink 探针→真实应用→B
  的具体操作；`SHA256SUMS`、`apk-comparison.json`、签名校验与构建/smoke 日志保留。
  截图/日志命令复用 `spatial-device-debug` 技能，Surface 像素不等同于头显最终呈现。

从仓库根目录安装所选包（先保存工作；每次换包后打开 Linux 终端等待 GPU 供给）：

```bash
(cd downloads/gpu-driver-ab-20260906 && sha256sum -c SHA256SUMS)
bash scripts/adb-linux.sh install -r downloads/gpu-driver-ab-20260906/before-mesa-26.1.6-debug.apk
bash scripts/adb-linux.sh shell am start -n com.zkwz.spatialstudio/.platform.LaunchActivity
# A 验证并保存工作后再换 B：
bash scripts/adb-linux.sh install -r downloads/gpu-driver-ab-20260906/after-mesa-26.2.2-debug.apk
bash scripts/adb-linux.sh shell am start -n com.zkwz.spatialstudio/.platform.LaunchActivity
```

**不要在 A 体验期间跑常规 smoke**：它会重新安装标准输出路径新版 APK，并按当前
manifest 校验 26.2.2，不是旧版 A/B 入口。供给 marker 之外还必须检查新进程实际驱动
版本；遗留旧 gallium 文件存在不证明被加载。归档当时尚未执行双向切换和性能 A/B；
随后 agent 自主设备验证见 §P，不再将这些自动化项目交给用户。GPU 供给可能重装 loader 依赖，若依赖版本改变则须记录，
不能当成纯驱动性能差异。两包均为 Debug；Release 仍未跑，用户命令及签名冲突清数据
说明见本节上文，本轮没有清除任何设备数据。

## P. Mesa 新旧版自主 ADB 对照（2026-09-06）

### 问题、修改范围与停止线

用户要求 agent 自行判定升级是否有意义。本轮不改产品代码，通过归档 Debug 包交替
安装，对同一设备、同一应用二进制、同一 1920×1080 工作负载进行实测；不安装模拟器。
目标是区分维护收益、真实性能变化及两版共有的问题，不将“新版本加载成功”当成优化。
每版每项三次，预热 5 秒后采样 20 秒，保留失败项；达到这个短测证据范围即停止，
不扩张成整个图形一致性或长稳认证。

实际实现提交 `14b52cc` 的改动只有：

- Mesa 26.1.6→26.2.2 的源码/资产锁定与重编，Turnip KGSL 和 Zink 路线不变。
  0001 KGSL Wayland WSI、0002 fd-less Kopper 两个补丁未变，旧版已经识别 Adreno 840。
  没有新增本项目的 Adreno 寄存器、IR3、调度器优化，也没有修改 Android vendor/内核驱动。
- Mesa 构建目录按版本隔离，ELF 校验要求对应版本的 gallium，防止复用陈旧资产。
- GPU provision 修订升级；smoke 校验精确 marker、当前新进程的 Turnip/Zink 版本，
  不再以历史日志里的泛化字符串通过；新增相关主机回归。
- Host libmpv 构建域和构建依赖修正，属于可复现构建，不是 Guest GPU 性能优化。

[Mesa 26.2.2 官方变更](https://docs.mesa3d.org/relnotes/26.2.2.html)
（2026-09-06 查阅，发布于 2026-09-02）包含 gen8 TEX_LINE_OFFSET、IR3
cs_lock_unlock_quirk 传递、pipeline layout/cache feedback 等上游修复。
这些是继承的正确性/兼容性修复，不是本项目新写的适配；本次工作负载未证明触发对应 bug，
不能将变更列表直接换算成 Adreno 840 性能收益。

### 环境与方法

- 设备 build：`Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/18:user/release-keys`；
  kernel `6.12.58-android16-6-maybe-dirty-4k`，page size 4096。真实 Debug 设备，不是虚拟机。
- 使用 §O 两个同签名归档包；A 是同应用代码下重建的 26.1.6 对照包，不是历史原始 APK。
  除 Mesa 资产及供给常量所在 DEX 外包内内容一致；每次安装再校验实际三个 Mesa 库的
  SHA-256、marker 与新进程输出，防止只换包但没换驱动。
- 顺序 B1→A1→B2→A2→B3→A3；每轮依次 Vulkan `anim`、EGL/Zink `anim`、MPV。
  所有设备操作复用项目 ADB 配置和既有 Debug Service/探针，未运行常规 smoke 覆盖 A。
  原先没有 Linux 窗口、session STOPPED；只关闭本轮测试窗口，不卸载、不清数据。
- MPV 固定同一个 30 秒 H.264 1920×1080@60 片段，SHA-256
  `badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`；
  既有 `scripts/assets/video-benchmark.lua` SHA-256
  `2fa8ad2bcc07b3e2e30adae7b1f542efec80649105bd7efa92ef55d359f9d639`。
  参数明确 `--no-config --no-audio --vo=gpu-next --gpu-api=vulkan
  --gpu-context=waylandvk --vulkan-swap-mode=fifo --hwdec=no --geometry=1920x1080
  --loop-file=inf`，没有 `MESA_VK_WSI_DEBUG=sw`。CPU 解码有开销，故不是纯 GPU 算力测试。
  FIFO/API/context 语义核对 [MPV 官方手册](https://mpv.io/manual/stable/)。
- 每次只查询、不升级依赖。共同版本为 mpv `1:0.41.0-6`、libplacebo `7.360.1-6`、
  ffmpeg `2:9.0.1-4`、vulkan-icd-loader `1.4.357.0-1`、libglvnd `1.7.0-3`、
  libdrm `2.4.134-1`、libxml2 `2.15.4-1`、zstd `1.5.7-3`、systemd-libs `261.2-1`。
- 同步保存 thermal、power、Activity、实际窗口 JSON、Kotlin/native JSONL、Guest output；
  按实际 window ID 抓取 Android Surface 像素，并人工查看图片，而不是只检查文件存在。
  本次 PICO 英文官方索引确认 OS 6.1 语料，相关生命周期正文联网失败；不据此推导新的
  PICO API 结论，仅报告设备原始窗口状态，不修改 SDK 行为。

### 指标口径与已发现问题

`frame_presented` 计数只表示 Host 提交，不是头显实际显示帧率。另统计
`l1_refreshes>0` 的 Host 提交次数/秒，作为本次单窗口纹理更新代理；它也不保证每次
是不同视频帧或获得最终显示。`l1_refreshes=0` 的占比与本轮
`dmabuf_l1_frame_dropped reason=fence_timeout hold=last_good` 对照，不能把继续提交
旧纹理计为内容更新。既有 `host-renderer/src/tree.rs` 明确在 fence 超时时保持上一帧。
MPV 丢帧率由独立的播放时间 5～25 秒计数差 /（60 × time_pos 差）计算，排除初次启动
和循环清零；它不是 Host 采样的完全相同时间窗，不能逐帧对齐归因。

所有样本均处于系统 thermal status 3；重复 skin 读数 46.19316，可能是缓存值，
不足以证明热条件完全一致。保留系统温控、没有强制频率或关闭限流；后续轮次设置
status≥4 停止线。未清 shader cache，5 秒预热不保证所有 pipeline 完全暖态。
测试期未主动关闭其它应用，但 Activity 快照只证明主应用、测试窗口和 PICO dock/launcher
共存，不能当成办公串流/高质量环境共存 Gate。18 个样本开始/结束的原始窗口
visibility 均为 2，thermal 均为 3；窗口未在这些快照中消失。

### 实测结果与判断

共 6 轮、18 个样本，实际库 hash、marker、Turnip/Zink 输出均匹配对应版本，依赖
版本和夹具 hash 未变化；往返原位供给成功。以下每格为三次样本的中位数
（最小～最大），不是把所有帧合并后假装得到多个独立样本。

|工作负载/指标|旧版 26.1.6|新版 26.2.2|
|---|---:|---:|
|Vulkan anim：Host 纹理更新次数/秒|47.59（44.69～49.73）|46.58（46.35～48.60）|
|Vulkan anim：未更新纹理占比|23.92%（20.49～28.57）|25.54%（22.29～25.91）|
|Vulkan anim：单次 Host render 平均耗时的中位数|5.641 ms|5.689 ms|
|EGL/Zink anim：Host 纹理更新次数/秒|62.55（62.53～62.55）|62.54（62.50～62.55）|
|EGL/Zink anim：未更新纹理占比|0%|0%|
|EGL/Zink anim：单次 Host render 平均耗时的中位数|3.956 ms|3.865 ms|
|MPV 1080p60：Host 纹理更新次数/秒|49.65（47.50～58.36）|54.00（50.38～56.06）|
|MPV 1080p60：未更新纹理占比|13.75%（2.57～17.12）|9.96%（6.35～12.14）|
|MPV 1080p60：单次 Host render 平均耗时的中位数|3.659 ms|3.446 ms|
|MPV 自报丢帧率，独立 5～25 秒窗口|0%（0～2.98）|1.75%（0～3.94）|
|MPV 正常关闭无需升级|0/3|0/3|

Vulkan/EGL Host 提交率两版均约 62.5 次/秒；MPV 提交率中位数为旧 59.85、新 59.81，
都不能冒充头显 60 fps。视频六次 decoder drop 增量均为 0，仍不能据此忽略 VO drop。
两版视频双截图都有可见场景变化，1920×1080 图像完整且无明显黑帧/花屏；只证明
捕获时 Android Surface 有动态内容，不证明全部帧正确或头显最终流畅。

判断：Vulkan 更新率中位数约 -2.1%，但三组配对方向不一致、范围重叠；EGL 更新率
没有实质变化，耗时差很小。MPV 更新率中位数约 +8.8%，但旧版自身 47.50～58.36
的波动大于此差，第三组旧版优于新版，自报丢帧也没有同步改善。故不能宣布稳定提升，
也不能仅凭三次高温短测断言驱动性能退化。无需为维护升级编造性能收益或立即回滚。

这次升级有可复现构建、部署身份与继承上游修复的维护价值；**不是已完成的 Adreno 840
高性能适配**。本轮未实施新的性能补丁。优先后续工作为：

1. 关联 Guest 提交/fence-ready、Host 取帧/纹理上传、frame permission 时间线，确认旧帧
   保留的发生条件；不能简单延长阻塞时间或关闭 FIFO 掩盖问题。之前 pre-commit blocker
   无吞吐收益已撤回，不重复当作已证方案。
2. 在 MPV close→TERM 的有界窗口抓线程栈和退出协议，区分应用、Wayland WSI 与
   Host 关闭状态机责任，再选择最小修复；当前日志只证明升级退出，不证明死锁位置。
3. 修复后以同条件 A/B 重跑，补办公/高质量环境共存、1440p60 与热稳；成功条件应同时
   包含真实更新、丢帧、延迟及正常退出，不以枚举成功或提交次数单项验收。

MPV 正常关闭断言失败不是可以忽略的测试噪声：B2 的实际日志为 close_requested
→约 4 秒后 client_disconnect→TERM→KILL，Guest 最终 signal 9；窗口随后确实收敛。
该问题两版均出现，Vulkan/EGL 探针能正常关闭。尚无关闭时线程栈证据，不能直接认定
是 Mesa 死锁或某个 fence 的根因；升级没有消除它，不能宣称本轮应用矩阵全绿。

另修正本地包 README：`vulkaninfo --summary` 的 `I can't KHR_display` 已知失败不能
用设置 DISPLAY 就保证修复，也不等于 Wayland Vulkan 不能出图；不能继续将此命令
列为当前包的必过项。候选 KHR_display 补丁未实现，不将分析建议写成已修改。

### 原始证据与复算

本地主机保留 `tmp/mesa-ab-device-20260906/`，每轮有 `gate.md`、三个 workload 的
`*-summary.json`、`*-native.jsonl`、`*-output.log`、状态快照和截图报告路径；
`comparison.csv/json` 可重算。截图本体在 `tmp/spatial-device-debug/`。
临时编排是本轮设备诊断工具，不是新增便携 benchmark target，也不宣称通过 V2 验证。

```bash
# 已执行；index 必须用新的名字，避免覆盖原始证据。
python3 tmp/mesa-ab-device.py after 01
python3 tmp/mesa-ab-device.py before 02
python3 tmp/mesa-ab-device.py after 03
python3 tmp/mesa-ab-device.py before 04
python3 tmp/mesa-ab-device.py after 05
python3 tmp/mesa-ab-device.py before 06
python3 tmp/analyze-mesa-ab.py
python3 tmp/mesa-ab-device.py after restore
```

两份 APK、资产、校验文件仍在 `downloads/gpu-driver-ab-20260906/`，不提交大文件。
Release 不由 agent 安装，构建/安装/静态 smoke 命令及签名冲突清数据风险见 §O；
本轮自动化结果不能替代头显最终合成、实体交互、清晰度和声画同步的目视/实听。

### 恢复、最终回归与清理

- 已恢复归档新版 B，最终 marker 为 `gpu-rev-5-mesa-26.2.2`，实际 Turnip 库 SHA-256
  `e8cda75514caec35242bf177006fae3e080bbeb074d582c9d8d07743a7159b40`，与归档相同。
- 恢复后执行 `bash scripts/smoke-device-linux.sh --full --quick`，152.3 秒通过，
  精确 Mesa 26.2.2、rootfs READY、L1 像素及 G5 矩阵通过；报告
  `tmp/smoke-device-20260906-220602/report.md`，入口日志
  `tmp/mesa-ab-device-final-smoke.log`。既有 smoke 不包含上述 MPV 正常退出断言，
  所以这个 PASS 不取消六次 MPV 关闭失败。
- 本轮 `python3 scripts/test_mesa_upgrade.py` 三项、
  `python3 scripts/test_linux_host_bootstrap.py` 八项均通过；`git diff --check` 通过。
  未修改产品代码，未重复完整构建；使用的两包构建证据见 §O。
- 确认测试窗口为空后停止本轮 runtime。仅删除设备 rootfs 内
  `/tmp/mesa-ab-device-20260906/fixture.mp4`、`metrics.lua` 并移除该空目录，
  ADB `/data/local/tmp/mesa-ab-*` 两个精确暂存文件已在各次复制后删除。
  临时夹具可由本地原件恢复；没有卸载、清除 app 数据、rootfs 或 Linux home。
  本地 APK、夹具原件、编排脚本、原始数据和截图继续保留。

## Q. 用户真实 2K60 视频素材补充（2026-09-06）

按 `TEST-CASES-NOTE.md` 补充 `videos/bbb-resolution-fps/`：Wikimedia 直接下载的
Big Buck Bunny VP9/Opus 2560×1440@60 全片（629402840 bytes，SHA-256
`fce4043dcec48ebb44db2b02ce93de107d3107715386899d950a358791189fe4`），以及 MIT/Kodi
镜像 H.264 4K60 原片 00:30～01:30 生成的 H.264/AAC 1440p60/30、1080p60/30 四份。
网络原文件和本地降采样明确分组；不是 testsrc，也不把 VP9/H.264 混作单变量对比。
影片/下载来源及许可见测试集内 README，网络原文件已登记固定 HTTPS/大小/SHA 的
`.remote-files`；派生片段只保存生成器、SHA256SUMS 和元数据，不把大视频打入归档。

已验证：两份网络文件本轮实际下载、四份派生片段完整解码计数（60 秒、3600/1800 帧），
六文件经正式 `push-test-case-linux.sh` 传入设备后 SHA 全部通过；源目录生成拒绝、
Bash 静态、重复生成校验与确定性打包通过。视频及说明保留在
`/home/spatialdesktop/SpatialStudioTestCases/videos/bbb-resolution-fps/`，未改 APK/驱动。

失败/排查：第一轮 VP9 `--length=25` 能创建容器、自然 exit 0，但无实际 Linux Surface；
第二轮显式 wake 后仍相同。现场 `mWakefulness=Awake`，topResumedActivity 为
`com.picovr.picostreamassistant/...StreamingGameActivity`，只有状态关联，未证明因果。
未强停用户串流或扩张到 PICO 生命周期修复。两次失败及 Kotlin/native/output/power/
Activity 原始证据在 `tmp/bbb-device-validation*`；不能把它们写成已真实出图。

收尾：仅停止本轮从 STOPPED 启动的 runtime，临时 MPV 已自然退出，不清 app 数据，
六个素材继续供用户播放。Guest H.264 设备矩阵、Host 播放器、持续帧率、声画同步、
Release 和头显最终画面未证明；Guest/Host 打开命令见根 NOTE，Release 构建/安装/
静态 smoke 与签名冲突说明仍见 §O。本轮是素材供给，不是新播放器或图形性能 Gate。

## R. 终端启动视频后双窗退出：客户端提交限流（2026-09-06）

用户报告按 NOTE 从 foot 播放网络 1440p60 后，视频与终端一起消失。agent 只读采集
现场，未重启、换包、清数据或重复播放；证据在
`tmp/spatial-device-debug/20260906-232255-773221-collect/`。

直接原因已证：23:21:35.813 MPV 窗口创建，23:21:39.629 终端窗口触发
`client_protocol_error error_code=5004 detail="commit rate exceeded"`。
被断开的 Wayland client PID 9669 对应 foot；23:21:39.640 该受管进程 exitCode 230，
23:21:39.654 MPV client PID 10075 `ConnectionClosed`，两个窗口随后收敛。
session output 同时有 foot 的 `wl_surface#24: error 0: commit rate exceeded` 和
Wayland Protocol error、slave Hangup。现场 Android PID 25169 仍存活，supervisor
state 为 RUNNING；没有本次 Android 崩溃记录，不能将窗口消失写成 Mesa/宿主崩溃。

代码核对：`wayland-core/src/handlers.rs` 在每个归属窗口的 surface commit 中调用
ClientState 共享 limiter；`window-model::CommitRateLimiter` 将同一 client 一秒内
超过 600 次提交判为 Violation，再 `surface.post_error` 断开连接。这不是 600 个视频帧。
视频出现到错误前日志含 MPV L1 提交 122 次、foot L0 提交 200 次；这些是 Host 提交，
不能当作 client surface commit 总数或最终显示帧率。

推断/未证明：MPV 终端状态行驱动 foot 更新，结合多 surface 提交可能触发共享额度；
尚未采集逐 surface commit/PTY 对照，不能认定所有额度都由状态行消耗，也未直接证明
MPV 最终收到哪个信号。上一轮 Service 直接启动绕过了可见 foot/PTY 输出路径，故不能
代替“终端→MPV”回归。命令截图换行不是本次已证的协议错误原因。

下一步：最小对照保留/关闭 MPV terminal status，记录 surface 角色与 client 提交计数，
再评审普通多 surface 更新与恶意请求洪泛的限流边界；不得直接取消保护、全局抬高阈值，
或只隐藏状态行就宣布修复。关闭终端输出的命令仅是待验证诊断手段。
本轮只完成诊断，没有修改驱动或限流代码；未执行新的 Debug/Release Gate。

## S. MPV 统计面板与 Host 丢帧实读（2026-09-06）

初始实时 Surface 列表为空；agent 经 `launch-guest-app-linux.sh` 直接启动 §Q 的
`bbb-online-1440p60.webm`，不经过 foot。参数为 `--no-config --terminal=no
--vo=gpu-next --gpu-api=vulkan --gpu-context=waylandvk --vulkan-swap-mode=fifo
--hwdec=no --geometry=1920x1080 --load-stats-overlay=yes
--input-commands='script-binding stats/display-stats-toggle' --length=180`。
沿用设备现有 Debug/Mesa 26.2.2 环境，没有安装、清数据或修改驱动。

使用 spatial-device-debug 实时列窗、PixelCopy 并实际查看三张 PNG；Android PID 25169，
目标 `win-e5323d76-82c9-4158-85e8-4cb3aefdb0c2`，Surface 1920×1080。
本地证据目录 `tmp/spatial-device-debug/20260906-235011-643273-capture/`、
`20260906-235034-188181-capture/`、`20260906-235140-627778-capture/`，日志在
同父目录 `20260906-235045-360591-collect/`。

|面板项|第一张|第二张|第三张|
|---|---:|---:|---:|
|Video Frame Rate|60 fps|60 fps|60 fps|
|Refresh Rate specified|60 Hz|60 Hz|60 Hz|
|Dropped decoder / output|0 / 945|0 / 1851|0 / 4192|
|A-V 秒|+0.0473|-0.0004|+0.0207|
|Fresh last/average/peak，μs|2396/9412/85997|9459/6329/44780|11719/14057/357542|

前两次截图请求间隔 22.473 秒，output 增加 906，确认持续输出丢帧，不是仅启动尖峰。
相同请求时间边界内原始日志有 414 次 Host `frame_presented`（首末跨度 22.449 秒，
约 18.40 次/秒），377 次有 L1 refresh、37 次无 refresh；另有 37 次
`dmabuf_l1_frame_dropped reason=fence_timeout hold=last_good`。本时段只有该窗口产生
Host frame 日志。源码 `host-renderer/src/tree.rs` 明确超时返回上一张有效纹理，
所以提交不等于新视频帧，更不等于头显最终显示。期间 visibility 原始值有 1→2→1
变化，此样本不是固定可见性或温度控制的驱动 benchmark，不与 §P 直接比较。

指标依据：[mpv 0.41 stats.lua](https://raw.githubusercontent.com/mpv-player/mpv/v0.41.0/player/lua/stats.lua)
及 [官方属性文档](https://mpv.io/manual/stable/#properties)。Video FPS 是源/滤镜时序，
specified Hz 不是实测最终刷新；decoder 为零不证明 CPU 解码有余量，VO 仍可丢弃迟到帧。
Fresh 三项由各渲染 pass 的 last/avg/peak 分别求和，peak 不是端到端某一帧实测峰值；
不能把 357542 μs 宣称为一次确定的 358 ms 整帧卡顿。60 fps 帧预算为 16667 μs，
面板计时不包含整个解码、同步和宿主呈现链路。

已验证：视频像素与统计真实可见、输出持续丢帧、Host 存在超时重复旧纹理。
未解决：CPU VP9 解码、Turnip 提交完成、窗口调度/限流、Host 同步分别承担多少影响；
不能仅凭 fence timeout 认定 Mesa bug，也不能据面板 60 fps 宣告驱动无问题。
下一步应固定可见状态及负载，同源 H.264/VP9 对照并对齐解码/提交/fence/Host 时间线。
本轮不做产品修复、不重复完整 smoke 或 Release Gate；截图不证明头显最终合成流畅。
测试进程设置 180 秒有界播放，不清除用户素材或更换 APK。

## T. 同源 MPV 面板：本机 WSLg 与设备 Debug 对照（2026-09-06～07）

本轮按用户要求只判断 MPV 面板的输出丢帧，不扩张到头显最终合成或驱动修改。
`dumpsys package` 的 `flags/pkgFlags` 均含 `DEBUGGABLE`，Debug receiver/provider
存在；设备 APK 未替换，仍为 Mesa 26.2.2 环境。不是用 Release 代替 Debug。

### 软件、素材与采样口径

- 本机在项目 `tools/arch-host` 经现有 PRoot 安装入口执行完整签名
  `pacman -Syu --needed --noconfirm mpv vulkan-swrast mesa-utils`，仍使用该工具域已有
  2026-08-20 Arch 官方归档源。安装 98 包，下载约 70 MiB，新增约 281 MiB；没有把
  应用安装到宿主 `/usr`，也没有新增模拟器。实际播放走 bwrap 原生 x86_64，不走 QEMU。
- 两端上游 MPV 都是 **0.41.0**，libplacebo 都是 **7.360.1**，FFmpeg 都是 **9.0.1**；
  不是逐字节相同构建：本机 mpv `1:0.41.0-4`、ffmpeg `2:9.0.1-1`，设备分别为
  `1:0.41.0-6`、`2:9.0.1-4`。本机 mpv 包 SHA-256
  `477ab6ea7621f7a944dfe5ce3f2a0f8fe9566dba489b84e2edc377cf5c72b320`。
- 两端均播放 §Q 下载的 `bbb-online-1440p60.webm`，实际 SHA-256 完全一致：
  `fce4043dcec48ebb44db2b02ce93de107d3107715386899d950a358791189fe4`。
  VP9 2560×1440@60、窗口 1920×1080、软件解码、PulseAudio、统计面板开启。
- 固定 `--start=30 --length=40 --no-config --terminal=no --hwdec=no --vo=gpu-next
  --geometry=1920x1080 --ao=pulse`。设备保持 `vulkan/waylandvk/FIFO`；本机没有可用的
  硬件 Vulkan ICD，明确改用 `opengl/wayland`，实际为 Mesa 26.1.7 D3D12→WSLg。
  因 GPU、图形 API、合成器与架构不同，这是一项播放症状对照，不是 Mesa 性能倍数测试。
- 复用 `scripts/assets/video-benchmark.lua`，每秒读取与面板相同的
  `frame-drop-count/decoder-frame-drop-count`。从媒体时间 35～65 秒内首末有效 sample
  求增量，实际跨度约 29 秒；比例为增量除以 `60×媒体时间差`，不是用累计计数除以
  固定测试时长。仅收视频输出确为 `gpu-next` 的样本，EOF 属性清零不作零丢帧成绩。
- 设备默认三轮及 no-wait 三轮有效区间的视频时间均持续推进，没有使用 Debug 可见性
  pin 或修改 throttling。初始中断轮单独排除；各轮温控原始状态均为 3，不作冷机结论。

### 已完成结果

|环境/参数|三轮新增 output 丢帧（各约 29 秒）|三轮比例|比例中位数|
|---|---|---|---|
|设备 Debug，默认等待|622 / 667 / 782|35.75% / 38.31% / 44.92%|38.31%|
|设备 Debug，internal-vsync=no|436 / 502 / 454|25.07% / 28.82% / 26.09%|26.09%|
|本机 AMD 核显，默认等待|1105 / 1084 / 1143|63.51% / 62.30% / 65.69%|63.51%|
|本机 AMD 核显，internal-vsync=no|844 / 788 / 842|48.59% / 45.23% / 48.34%|48.34%|
|本机 RTX 5090 D v2，默认等待|516 / 579 / 542|29.66% / 33.30% / 31.17%|31.17%|
|本机 RTX 5090 D v2，internal-vsync=no|270 / 120 / 291|15.50% / 6.90% / 16.72%|15.50%|

这些有效区间 decoder 丢帧增量均为零，但 output 持续增加，不能据 decoder=0 判定正常。
设备初始失败轮的截图另见 `20260906-235919-131476-capture`：A-V +1.9115 秒，
output 438；窗口原始 tier 进入 0 后采样不完整，测试没有按预期自然退出，agent 只关闭
该自建窗口。重新 wake/start_app 后三轮默认样本均到达 EOF。设备默认有效截图见
`20260907-000332-840437-capture`（output 680），no-wait 见
`20260907-000637-109576-capture`（output 456）；均经 PixelCopy 后实际打开核对。

本机首试 Vulkan 枚举仅 llvmpipe，默认拒绝软件 GPU，退成仅音频，**该轮零丢帧无效**。
随后通过 `GALLIUM_DRIVER=d3d12` 取得实际 AMD GPU；再按 Mesa 官方选择器
`MESA_D3D12_DEFAULT_ADAPTER_NAME=NVIDIA` 显式启用 RTX。图形日志分别核实 renderer，
不是仅凭环境变量猜测。初次缺字体的探索轮独立保留；正式对照映射宿主字体，面板可读。
本机播放到 EOF 后出现 exit 139，已保留完整日志；播放阶段计数仍可分析，但**本机环境
退出稳定性失败，不是健康发布基线**，不能隐去此项宣称本机全部正常。

额外解码诊断：设备同一视频段使用 `--vo=null --audio=no --untimed --hwdec=no`，
file_loaded→EOF 为 12.364 秒，处理 40 秒约 3.24× 实时速度；没有解码丢帧。
这说明独立软件解码有平均余量，不证明与渲染/上传并发时每帧都及时，也不是显示测试。

### 分析、后续与保留物

已证：Debug 设备的面板输出丢帧可重复，不能判为零丢帧播放；本机默认 WSLg 路径也
会丢帧，且 GPU 选择/内部 Wayland 等待会改变结果。因此“面板丢帧”不是高通驱动 bug
的独有指纹。no-wait 降低设备丢帧，但没有解决。RTX 默认面板 Fresh 平均仅约 113 μs
时仍有 output drop，说明不能用 shader/pass 平均耗时解释全部输出时限问题。

下一步优先针对 MPV 的内部等待、Wayland callback、swapchain acquire/present 阻塞
对齐时间线；固定 Debug 包和相同片段验证改动前后 output 增量。其次检查软件解码与
上传并发、热态调度竞争。本轮没有关闭 framedrop、降低帧数/分辨率或清空计数来制造
零丢帧，没有提交产品参数或驱动修复。

原始数据、argv、版本、热状态和本机截图在 `tmp/mpv-panel-comparison/`，汇总
`comparison.json`；临时编排 `tmp/mpv-panel-{device,host,analyze,decode}.py`，本机入口
`tmp/mpv-panel-host.sh`。本机 MPV 与包缓存继续保留，用户可从仓库根目录运行：

```bash
GALLIUM_DRIVER=d3d12 MESA_D3D12_DEFAULT_ADAPTER_NAME=NVIDIA \
  bash tmp/mpv-panel-host.sh --no-config --vo=gpu-next --gpu-api=opengl \
  --gpu-context=wayland --hwdec=no --ao=pulse --geometry=1920x1080 \
  --load-stats-overlay=yes '--input-commands=script-binding stats/display-stats-toggle' \
  /work/test-cases/videos/bbb-resolution-fps/bbb-online-1440p60.webm
```

设备临时 Lua 与 ADB 暂存文件已删除，可从仓库原件恢复，用户六份视频不动。
本轮没有重建/换装 APK，不改变现有 Debug 优化或 rootfs；没有进行 Release 验证，
Release 正式签名构建、换装数据重置风险及静态 smoke 命令仍见 §O。
脚本 Bash/Python 语法检查通过；这是只读指标诊断，不冒充新的完整 Debug smoke/Gate。
指标与等待开关依据 [mpv 官方手册](https://mpv.io/manual/stable/)，选卡依据
[Mesa D3D12 文档](https://docs.mesa3d.org/drivers/d3d12.html)（2026-09-07 访问）。

## U. 同源分辨率/帧率矩阵及核心优化判断（2026-09-07）

用户要求不因两端共同丢帧就归责设备驱动，以设备是否明显高于本地 WSL 对照作为
优先判断依据。本轮未修改/安装 APK；重新核验设备为 Debug，Turnip 库与 §T 同一产物。
原始环境身份、库校验与机器差异只保存在项目内忽略目录，不复制到本分册。

### 方法与边界

复用 §Q 的四份同源 H.264/AAC 片段：1080p30、1440p30、1080p60、1440p60。
每份文件均重新核对本机/设备 SHA 一致；两端播放器与图形后端沿用 §T，均软件解码、
输出窗口 1920×1080、PulseAudio、统计面板开启，不加 no-wait 优化参数。
四种组合每端各三轮，播放片段前 30 秒，统计媒体时间 5～25 秒范围内首末有效样本，
实际约 19 秒。比例仍为新增 output drop 除以源帧率×媒体时间差，非最终显示帧率。

首次未固定调度的设备样本反复进入隐藏档，30 秒墙钟仅推进约 8 秒，不能与本机直接
比较。保留失败轮后停止该轮自建进程/窗口，改用既有 Debug `SET_VISIBILITY level=2`
固定每个新建测试窗口的 compositor 调度；日志逐窗确认 `window_visibility_pin`。
测试结束逐窗 `UNPIN_VISIBILITY`，不改产品、不关闭用户其它窗口。**固定调度不等于
强制 PICO 实际焦点/可见状态，也不代表头显端到端体验。** 温控原始状态各轮均为 3，
因此这是热态播放链路对照，不能独立归因 Mesa，也不能作为冷机峰值 benchmark。

### 结果（新增 output 丢帧比例）

|输入规格|WSL 三轮|设备 Debug 三轮|比较|
|---|---|---|---|
|1080p30|0 / 0 / 0%|1.58 / 0.35 / 8.42%|中位数差距小，但设备有一轮抖动|
|1440p30|4.39 / 0.53 / 0%|31.05 / 35.14 / 0%|两轮明显更差、一轮为零，稳定性不足|
|1080p60|30.06 / 28.81 / 29.89%|48.86 / 48.03 / 55.82%|三轮均明显更差|
|1440p60|29.74 / 32.34 / 28.17%|80.52 / 76.83 / 非同规格异常|两个同规格样本明显更差，另补测|

各有效区间 decoder drop 增量为零。图像检查使用 spatial-device-debug：四种规格的
首轮面板均实际 PixelCopy 并打开核对，输入编码、尺寸、帧率和 output 累计计数匹配。
截图与逐秒原始计数不同采样时刻，不把面板累计值直接填入增量表。

1440p60 第三轮 `estimated-vf-fps` 中途由 60 变为约 120，output 增量超过按 60 fps
计算的名义帧数，故不将其作为同规格百分比参与比较，也不截断为 100%。没有足够日志
确定触发原因，不能归咎用户输入或驱动。随后两端均显式 `--deinterlace=no`（原默认值），
禁用默认快捷键及 VO 键盘输入补测；设备滤镜输出保持 60。补测设备保留的有效区间
只有 13.017 秒（原始 session output 缺前部样本），新增 601、约 **76.95%**；本机
19.067 秒新增 356、约 **31.12%**。补测确认差距仍在，但不冒充完整三轮同长度样本。

其它失败保留：本机各次播放结束后 exit 139，仍不是健康发布基线。设备 1080p60
首轮先 EOF，随后又出现 `loading failed` 事件；不把这一后续事件解释成已证 GPU 崩溃。
这些异常不取消已有播放区间的计数，但禁止声称“全部稳定性测试通过”。

### 判断与下一步

按用户的相对标准，**1080p60、1440p60 已存在重复、显著高于 WSL 的设备端额外性能
瓶颈**；1440p30 也有明显波动，不能以“双方都丢帧”一笔带过。基础 GPU 适配通路已
建立，但**核心性能优化不能标为完成**。本轮仍未将额外开销定位到 Mesa 驱动内部，
因此“驱动存在严重实现缺陷”未证明，也不能反向宣称驱动所有功能无问题。

下一步针对同源 60 fps 分离解码并发、调度等待和交换链阻塞，保留本轮高规格差距为
回归依据；不以本机也有约 30% 丢帧为通过线。未改阶段/Gate，既有性能 Gate 未完成
的状态不变。未新增产品代码、未重建/换装包，未运行新的完整 Debug 或 Release smoke；
Release 正式签名构建/安装/静态 smoke 命令与签名冲突清数据风险仍见 §O。

原始失败轮：`tmp/mpv-resolution-matrix/`；固定调度矩阵：
`tmp/mpv-resolution-matrix-focused/`；补测：`tmp/mpv-resolution-matrix-recheck/`。
各组 `comparison.json` 保留原始计数、有效区间与排除标志，逐次 argv 亦在相应目录。
设备临时指标 Lua、补测日志和 ADB 暂存文件已清除（均可从本地证据/仓库原件恢复）；
测试窗口已收敛，原有四份片段及其它用户素材不动。本机软件和原始证据继续保留。

## V. 丢帧归因：纯解码隔离与既有 Host 时序复算（2026-09-07）

针对 §U 高规格 output 丢帧，判断是否应通过 Mesa 优化解决。本轮仅诊断，不修改
驱动、播放器默认参数或产品代码；停止线为区分独立解码能力、已证等待影响及尚缺的
逐帧归因证据，不将推测升级为修复结论。

### 失败、排查与已验证

重新查询设备包确认 Debug，并核对 §Q 同源 `bbb-1440p60-60s.mp4` 与本地 SHA 一致。
首次通过既有 Debug Service 发起纯解码，被 Android 以 `app is in background` 拒绝；
临时 Lua 已清理，该次没有播放成绩。经既有 wake/start_app 入口恢复前台后重试三轮，
没有重装 APK、清数据或关闭用户窗口。环境身份只保存于忽略目录。

复用 `scripts/assets/video-benchmark.lua`：`--no-config --terminal=no --vo=null
--audio=no --hwdec=no --untimed --start=0 --length=30`。每轮 `file_loaded` 到
`end_file reason=eof` 分别 **17.170 / 17.958 / 18.280 秒**，按指定 30 秒媒体段折算
**1.75 / 1.67 / 1.64 倍实时速度**。`current_vo=null`、H.264 2560×1440、软件解码
已核对；本项没有显示/音频，不作为零丢帧播放成绩。EOF 的 time-pos 是指标脚本继承
的最后采样值，不拿它当精确媒体终点或完整解码帧计数。独立解码平均能跟上，但不能
排除解码与 Guest 渲染、CPU 上传并发后的资源竞争，亦不能继承 §T VP9 的 3.24 倍数字。

对 §U 两个有效 1440p60 原始 native 日志按整段播放复算（不是面板 5～25 秒窗口）：

|指标|第一轮|第二轮|
|---|---:|---:|
|Host 提交事件数 / 首末跨度|368 / 30.073 秒|416 / 30.177 秒|
|平均提交间隔|81.94 ms|72.72 ms|
|Host render 调用平均墙钟耗时|5.865 ms|4.939 ms|
|其中 L1 texture 平均耗时|2.236 ms|1.818 ms|
|fence timeout 保留旧纹理事件数|79|94|

计时字段定义见 `native/crates/host-renderer/src/backend_impl.rs`；这是 Host 函数
墙钟耗时，不是 GPU timestamp 测得的执行时长。多数提交间隔落在该调用计时之外，
因此不能把整个低吞吐解释成这次 Host 上传/绘制耗时；Guest GPU 执行、WSI 等待和
调度仍可能在计时之外。输出窗口均为 1920×1080，1440p 源增加的是解码/Guest 处理
负载，不能直接按更大的 Host framebuffer 解释差异。

`linear.rs` 的 fence poll 上限为 5 ms；`tree.rs` 在超时且存在 last-good 时复用
旧纹理。这证明有帧未及时就绪，但未证明是 Mesa 同步缺陷、GPU 执行慢还是取帧过早。
这些 hold 数与 MPV output drop 属于不同阶段、不同时间口径，不能相加或直接推导
“驱动贡献了多少百分比”。

### 能否通过驱动优化解决

- 已证的优化方向是等待链：§T 只改 `wayland-internal-vsync=no` 就使设备 VP9
  丢帧中位数从 38.31% 降至 26.09%，说明驱动不变也能改善，但仍未解决，且不能将
  该改善幅度直接套到本次 H.264。上游 [MPV 手册](https://mpv.io/manual/stable/#options-wayland-internal-vsync)
  （本轮访问）说明 auto 在缺少所需 FIFO/presentation 协议组合时仍启用内部等待。
- Mesa WSI 的 acquire/present、同步与线性图像复制可能值得优化；须先把
  MPV 产帧→acquire→GPU submit→fence-ready→Host 消费→buffer release/callback
  对齐，确认等待位置及耗时。若主耗时是实际 GPU 执行，再定位转换/缩放/复制 pass，
  决定是否修改 Turnip；不能现在就认定需要 Adreno 寄存器或 IR3 编译器补丁。
- L1 的 CPU 映射/上传与合成器调度不全属于 Guest Mesa；只升级 Mesa 不能自动
  消除这条路径，§P 新旧版 A/B 也未证明稳定收益。不得移除 fence、延长阻塞到
  多帧预算或关闭 framedrop 来制造通过；现有 Guest-owned L2 受阻结论不变。

结论：**有跨层优化空间，驱动优化可能贡献一部分，但目前没有证据保证驱动单改即可
解决。额外性能问题已证，唯一根因和各层贡献仍未定位，核心性能优化仍未完成。**
下一步按上述时间线定位后选择单变量修复，重跑四规格/多轮同条件对照，另补共存与
热稳；不以 WSL 也丢帧为通过线。本轮没有运行新的完整 Debug/Release smoke，既有
Gate 状态不变；Release 用户构建/安装/静态断言命令及签名冲突清数据风险见 §O。

原始失败预检在 `tmp/mpv-h264-decode-diagnostic/`，有效三轮与复算
`analysis.json` 在 `tmp/mpv-h264-decode-diagnostic-retry/`；临时编排和分析分别为
`tmp/mpv-h264-decode-diagnostic.py`、`tmp/analyze-h264-drop-cause.py`。
三轮均 EOF，设备临时指标 Lua 与 ADB 暂存已删除，可从仓库原件恢复；用户视频保留。

## W. 实施两种优化候选并撤回：未改善面板丢帧（2026-09-07）

### 范围与方法

按用户要求实际修改、构建、安装 Debug 并对比，不只提出方案。先归档当前 APK，
重跑 §Q 四份同源 H.264；每个版本按 1080p30、1440p30、1080p60、1440p60 顺序
循环三轮。每次播放前 30 秒，统计 `time_pos` 5～25 秒内有效样本首末差：
`Δframe_drop_count / (源 fps × Δtime_pos)`，不拿 EOF 重置后的计数作成绩。
固定 `gpu-next/waylandvk`、Turnip、FIFO、软件解码、PulseAudio、1920×1080 输出、
统计面板开启及既有 Debug 可见调度 pin。素材 SHA、Debug 标志、Mesa 库 SHA 均核对；
两个候选 APK 的 ZIP 内容与原版相比都仅 `libspatial_native.so` 改变，Mesa 26.2.2
不变。热状态记录为 3，不代表频率、系统负载完全相等；本轮不是长期热稳/办公共存 Gate。
晚间新基线与 §U 下午结果差异明显，因此不跨时段拼接成修复收益，也未重跑 WSL。

### 候选一：删除中间 FBO 与整窗 blit

直接向目标 Surface 绘制同一树，保留完整 damage、L1 同步、层级、输出翻转及圆角。
方向探针首次因旧冻结 hash 失败；独立 CPU 四象限/16 像素圆角参考与新 PixelCopy
全帧逐像素一致，旧新只有 7 个圆角边界像素受第二次采样/alpha 舍入影响。
参考 hash 为 `9400620255710810269`，据参考更新候选断言后完整 Debug smoke
137.5 秒通过，包含 Vulkan/Zink 实际像素、方向、resize、父子、popup/subsurface、关闭。
该候选及其 hash/参考测试改动随后一并撤回，当前产品断言仍使用原 hash。

|素材|原版丢帧率中位数（三轮）|单遍候选（三轮）|原版→候选 Host 调用均值的轮间中位数|
|---|---:|---:|---:|
|1080p30|0.00%|0.00%|3.063→2.823 ms|
|1440p30|1.75%|1.05%|3.724→3.210 ms|
|1080p60|17.89%|22.37%|3.548→3.163 ms|
|1440p60|48.90%|50.39%|3.716→3.160 ms|

24 段均有效且 EOF，稳定区 decoder drop 增量均为 0。Host 数字是整段调用墙钟
均值，不是 GPU 执行时间，也不是面板统计区间的逐帧配对。调用开销减少约 8～15%，
但目标高帧率 output drop 未改善，所以不保留为掉帧修复。没有交错反向复测，
也不把中位数略变差断言成统计上确定的性能回归。

### 候选二：同次协议分发结束再绘制

恢复原两遍绘制，仅把 commit 内的昂贵绘制移至同次 calloop 分发尾部，先 flush
协议回复；不是延迟到下一个 16 ms tick。依据 [Wayland sync 语义](https://wayland.freedesktop.org/docs/html/apa.html)，
sync 确认请求已处理而不是 GPU 已呈现，故值得隔离 MPV fallback roundtrip 是否被
Host 绘制串行阻塞。实现保留 L1 fence、回调节流与首次嵌入窗口焦点，并记录批次合并数。

完整 Debug smoke 136.1 秒仅方向 hash 失败：实际 `1701418549612244941`，
三处采样像素正常。随后独立重测 hash 恢复原值 `13130542287972177165` 且
PixelCopy 四象限/方向/圆角正常；这不足以关闭首次不确定性，未修改断言隐藏失败。
首个视频 1080p30 稳态零丢帧；随后 1440p30 编排进程 exit 143，未落完整指标，排除。
该退出原因未定位，不等同设备 MPV/GPU 崩溃；精确测试窗口收敛后解除残留 pin，
重新运行有界高帧率各一次：1080p60 **232 帧 / 20.33%**，1440p60 **564 帧 /
49.47%**，均 EOF、decoder 增量 0，仍无收益。

三个有效片段的分发批次分别 892、1370、897，各仅合并 2 次额外 commit，平均排队
约 47～58 µs；不能用大量合并解释成绩，也没有证据说明此次队列调整消除了主要瓶颈。
这不是完整四规格三轮成绩。由于未见目标收益且正确性失败未闭合，候选二亦撤回。

### 交付边界、原始证据与下一步

本轮完成了候选实现和实际对比，但**没有完成掉帧修复**，不更新 Mesa 补丁或
`GPU_PROVISION_REV`，不把无效修改留作“优化完成”。下一步应先对齐 Guest submit、
fence-ready、WSI acquire/roundtrip 与 Host 消费的同一帧时间线，确认是否存在重复
等待/错过调度期限；减少 Host pass 已不足以解决当前目标。输出仍有明显丢帧，不能
宣布驱动所有功能健康或核心性能 Gate 完成。首次方向 hash 不稳定另列未解决项。

构建记录：两候选均通过 Android Debug 构建、Gradle 单测与模块边界、JNI 27 项；
宿主可测 Rust workspace 91 passed、1 ignored，Android 依赖 crates 不在宿主单测
覆盖范围，依赖上述真机 smoke。未运行 Release；正式签名构建/安装/静态 smoke 命令
见 §O，Debug↔Release 签名冲突需卸载并清数据，脚本不覆盖头显最终画面/主观流畅度。
本轮未清 app 数据、rootfs 或视频。

归档目录 `downloads/single-pass-ab-20260907/`：`before-debug.apk` 为原版，
`single-pass-rejected-debug.apk`、`dispatch-batch-debug.apk` 均为撤回候选，不推荐安装。
原始四规格对比与分析在 `tmp/single-pass-ab/`：`before-retry`、`after` 为各三轮；
`dispatch-batch`、`dispatch-check` 为第二候选。首次基线无 Surface 的 `before` 与
第二候选中断轮保留但不计成绩。逐次 argv、热状态、面板指标和 native 日志均保留。
截图使用 spatial-device-debug 流程重新定位真实 Surface 并实际打开检查，未见视频
倒置、竖条或黑帧；单张图不证明最终呈现帧率。临时 Lua/ADB 暂存已清理，窗口已关闭，
源补丁归档于 `tmp/single-pass-candidate.patch`、`tmp/dispatch-batch-candidate.patch`。

恢复原版 APK 后，`bash scripts/smoke-device-linux.sh --configuration Debug --full
--quick --loop-count 1` **137.7 秒全部通过**，原方向 hash 亦通过；报告在
`tmp/smoke-device-20260907-200420/report.md`，日志 `tmp/drop-fix-restored-smoke.log`。
当前标准 Debug APK 与设备均恢复到归档 `before-debug.apk`，未清数据；最后新鲜窗口
快照为空，临时指标 Lua 已不存在。恢复通过不倒推第二候选首次 hash 失败已修复。

## X. 进一步归因：Guest draw 路径主要为非 CPU 驻留时间（2026-09-07）

### 问题与对照

在 §W 恢复的原版 Debug 上继续诊断，不改产品代码、Mesa 或 MPV 默认配置，不安装
新 APK。本轮停止线为把主要耗时缩小到 Guest draw、flip 或 Host 调用，并区分 VO
线程 CPU 工作与非 CPU 驻留时间；不冒充已经对齐 GPU fence 的完整逐帧时间线。
核对设备 MPV 包 `1:0.41.0-6`、Mesa 库及同源 H.264 1440p60 素材 SHA；APK 最终
SHA 与 §W 原版一致。所有窗口为 1920×1080，软件解码、Vulkan FIFO、PulseAudio、
统计面板和 Debug visibility pin 保持不变。每段 30 秒，沿用 5～25 秒稳态计数口径。

先按 default/no-wait/no-wait/default/default/no-wait 交错运行。首个 default 的
输出采集只保留尾部，缺少完整有效区间，排除；后续改采完整 session output、按唯一
run_id 过滤，再补一段 default。原始失败记录保留，不用截图累计值替代丢失的区间。
唯一播放参数差异为 `--wayland-internal-vsync=no`，没有关闭 Vulkan FIFO 或 fence。

|模式|三次 output 丢帧率|中位数|
|---|---|---:|
|默认|48.90%、53.77%、50.31%|50.31%|
|取消 MPV 额外 Wayland 等待|42.59%、48.68%、48.25%|48.25%|

六段均有效、EOF，decoder drop 增量均为 0。中位数差约 **2.06 个百分点**，范围
重叠，不能判为稳定解决，也不能把 §T 的 VP9 改善幅度套用。所有热状态快照为 3，
不等于频率/外部负载完全控制；本轮无新 WSL 对照、共存或热稳 Gate。

### 逐帧 trace：不是 flip 单点造成主要超时

另做默认/no-wait 各一段，加 MPV 自带 `--dump-stats`，未重编播放器。按指标中的
`monotonic_seconds` 对齐同一进程 trace，匹配完整 start/end，取稳态区间；实际 trace
时间戳为纳秒（不能照搬旧 stats-conv.py 注释的微秒）。两段 drop-vo 事件分别
**586 / 554**，与对应面板增量完全一致；trace 段丢帧率 51.36% / 48.55%，不混入
上表无 trace 的三轮中位数。

|Guest 分段|默认均值 / P95|no-wait 均值 / P95|
|---|---:|---:|
|video-draw|25.82 / 40.48 ms|27.83 / 45.28 ms|
|video-flip|6.59 / 13.40 ms|2.25 / 8.81 ms|

默认 draw 有 489/554 次超过 16.667 ms，no-wait 为 551/586 次。额外等待减少后
flip 明显缩短，但 draw 仍超预算且变长；这与部分背压转移相容，尚不是同一帧的
等待迁移证明。不同线程的 sleep/audio-wait 区间可能重叠，不能将它们相加作视频瓶颈。

### CPU 时间复核

再独立运行默认/no-wait 各一段，临时 Lua 每秒查询 `perf-info`，并保留 trace。
按连续 19 个采样间隔汇总：

|模式|draw 墙钟累计|draw 所在线程 CPU 累计|CPU / 墙钟|
|---|---:|---:|---:|
|默认|14.353 s|1.022 s|7.12%|
|no-wait|16.518 s|1.091 s|6.61%|

两段均 EOF，面板丢帧 50.22% / 49.21%。这些是额外诊断样本，不是无开销的基准；
`perf-info` 查询会启用内部计时并重置累计值，因此不用它作永久产品指标。CPU 时间
只属于该 VO 线程，不包括所有解码/驱动工作线程；剩余时间可能是阻塞、GPU 等待、
PRoot/线程调度或其它线程工作，不能把约 93% 非 CPU 时间直接当成 GPU 执行时间。

### 代码对应、判断与下一步

核对 [MPV 0.41.0 VO 调度](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/vo.c)：
正常非 display-sync 路径可因超过该帧播放期限，在 draw 之前增加 drop_count。
因此当前面板丢帧不是已证“GPU 画完后丢失”。[Vulkan Wayland 提交路径](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/vulkan/context_wayland.c)
及本地相同版本源码显示，flip 包含交换链提交与可选 Wayland 等待；draw 包含
`pl_swapchain_start_frame`、`pl_queue_update`、`pl_render_image_mix`、`pl_gpu_flush`，
不是纯 GPU timestamp。Mesa 26.2.2 锁定源码的 Wayland WSI 在没有 FIFO 协议时
通过 frame callback 节流，acquire 也可能等待 busy image 的 release。存在两层
等待机制不等于已证明每帧重复等待完整刷新周期。

**定位进展**：主要超预算区间已缩小到 Guest draw，且该线程多数时间不在 CPU 上
执行；继续优化 Host 中间 blit 或只关闭 MPV 额外等待不足以解决当前 1440p60。
尚未定位到具体 Mesa 调用，不能宣称高通 GPU 算力不足、驱动实现无问题或已完成修复。
下一步仅针对 draw 内四个边界加诊断计时，并记录 wall/thread-CPU 与帧标识：

1. start_frame 长：细分 Vulkan acquire、空闲 image 数、wl_buffer release/回调；
2. queue_update/纹理上传长：细分 staging buffer 复用与 command/fence 等待；
3. render/flush 长：区分 CPU 命令构建、提交节流与实际 GPU timestamp；
4. 将确认的等待和 Host 同一 buffer 消费/释放对齐，再选择单变量补丁。禁止删除
   fence、伪造 presentation 或直接扩大队列深度来隐藏延迟。

十段有效播放均 EOF，截图按 spatial-device-debug 新鲜窗口定位并实际查看，未见
倒置、黑帧或竖条；截图不证明最终头显流畅。未清数据，结束时窗口为空，临时 Lua、
trace 与 ADB 暂存已移除，可从本地证据恢复；用户视频与安装包不动。没有新构建或
完整 Debug/Release smoke，沿用 §W 恢复状态，不扩张 Gate。Release 构建/安装/静态
smoke 命令及签名冲突清数据风险见 §O，脚本不覆盖头显目视。

原始数据为 `tmp/single-pass-ab/wait-1-default` 至 `wait-7-default`（按实际 mode
命名）、`trace-default/trace-nowait`、`perf-default/perf-nowait`；汇总
`wait-comparison.json`、`wait-trace-analysis.json`、`wait-perf-analysis.json`。
临时诊断入口为 `tmp/mpv-wait-diagnostic.py`、`tmp/mpv-wait-trace.py`、
`tmp/mpv-perf-diagnostic.py`；其方法只用于本轮定位，不新增正式 benchmark。

## Y. 2026-09-07：GPU timer 查询等待定位与 KGSL 候选修复（未上机）

### 失败现象与排查路径

延续 §X 的 Debug、Mesa 26.2.2、MPV 0.41.0 与 H.264 1440p60；未改变播放器
默认 FIFO/软件解码参数。通过仅作用于该 MPV 进程的临时 LD_PRELOAD 转发库记录
libplacebo 公共调用的墙钟/线程 CPU 时间，实际调用与返回值保持不变。
两段 30 秒播放均 EOF，取首次拦截调用后 5～25 秒，不与此前媒体时间区间混用。
这是有插桩开销的定位样本，不是修复 A/B。

第一段 `pl-default`：`start_frame` 平均 0.588 ms、`queue_update` 0.114 ms、
`render_image_mix` **23.344 ms**、flush 0.007 ms、submit 1.979 ms。
第二段 `pl-inner` 细分渲染内部：

|调用|次数|墙钟均值|线程 CPU 均值|
|---|---:|---:|---:|
|render_image_mix|649|21.730 ms|1.287 ms|
|timer_query|7,788|1.642 ms|0.026 ms|
|queue_update|649|0.122 ms|0.087 ms|
|start_frame|649|0.535 ms|0.083 ms|

timer 查询平均每帧约 12 次，累计约 19.7 ms/帧，P95 8.753 ms/次。
父子调用存在嵌套，不能把本表全部相加；也不能将墙钟时间直接称作 GPU 执行时间。
实际查看两段新鲜窗口截图，第二段面板显示 decoder=0、output=454，画面无明显
倒置或花屏；截图不证明头显流畅。当前热点已缩小到 timer 查询，而不是 acquire
或上传队列。

核对本地 libplacebo 源码：`dispatch.c::run_pass` 在 pass 后轮询 timer；
`vulkan/gpu.c::vk_timer_query` 经 `vk_poll_commands(vk, 0)` 查询命令完成，
其下层可调用零超时 `vkWaitSemaphores`。Mesa 锁定源码
`tu_knl_kgsl.cc::wait_timestamp_safe` 将过期/零超时直接传入 KGSL WAITTIMESTAMP。
[Vulkan 规范](https://docs.vulkan.org/refpages/latest/refpages/source/vkWaitSemaphores.html)
要求零超时不等待；[Qualcomm 公开 KGSL 源码](https://raw.githubusercontent.com/qualcomm-linux/kgsl/gfx-kernel.le.0.0/adreno_drawctxt.c)
的 `adreno_drawctxt_wait` 则将 0 转为无限等待。
由此提出具体假设：本应非阻塞的查询串行等待 GPU，破坏 CPU/GPU 并行。
公开源码不是当前固件二进制的直接证据，仍需设备 ioctl 计时和补丁 A/B。
该公开分支的 [ioctl 分发表](https://raw.githubusercontent.com/qualcomm-linux/kgsl/gfx-kernel.le.0.0/kgsl_ioctl.c)
仍支持带 context ID 的 READTIMESTAMP；[处理函数](https://raw.githubusercontent.com/qualcomm-linux/kgsl/gfx-kernel.le.0.0/kgsl.c)
校验 context 所属者后读取 timestamp，不使用 WAITTIMESTAMP。目标固件是否同样可用未证明。

### 候选修复及已验证边界

新增 `0003-kgsl-nonblocking-timestamp-poll.patch`：

1. 零超时改读真实 `KGSL_TIMESTAMP_RETIRED`，按原有回绕比较判断完成；未完成返回
   `VK_TIMEOUT`，读取失败返回 device lost，不跳过 fence 或伪造成功。
2. 正数不足一毫秒向上取整，有限毫秒值限制在 `INT_MAX`，避免再次转成 0。
3. queue 相对超时改用 Mesa 饱和绝对时间转换，避免 `UINT64_MAX` 相加溢出成过期查询。

已从锁定 tarball 应用全部三块补丁两次并比对候选源码。新增宿主
`python3 scripts/test_mesa_kgsl_poll.py`：编译补丁后的实际等待函数，以模拟
ioctl/时钟覆盖 19 项边界，UBSan 检查通过。它不模拟完整 Vulkan 同步状态机。
标准 `scripts/build-mesa-linux.sh` 重编及 ELF/依赖/RUNPATH 门通过，候选资产
`214915bc…16b0a55`，供给修订 `gpu-rev-6-mesa-26.2.2-kgsl-poll`。
这不是已经安装或证明有效的 GPU 优化。
随后 `bash scripts/build-linux.sh --skip-bootstrap` 完整通过：Gradle 511 task，
单测、模块边界、JNI/资产门与 19 项等待检查均通过。候选 Debug APK
`82f483c6…bd8e68f` 已归档为 `downloads/kgsl-poll-ab-20260907/candidate-debug.apk`。
原版为同目录 `before-debug.apk`（`8ace9202…fb5921`）。比较 APK 条目，仅 GPU
资产、包含供给修订的 classes5.dex 与 Host libmpv 版本清单不同；原生库内容不变，
版本清单差异也仅为其随附的 Mesa artifact hash/补丁登记；候选 APK 内 GPU
资产 hash 与归档候选驱动完全一致。

### 未证明、阻塞与下一步

第三段 `pl-kgsl-wait` 原计划记录实际 KGSL wait 的 timeout 与耗时，但在连接预检
失败：30 秒内未发现设备；随后统一 ADB 入口仍为空。该段未 staging、未运行，
不能写成 ioctl 证实。前两段临时库、Lua/trace 与窗口已按 runner finally 清理；
没有卸载、清数据或安装新驱动，最后成功验证的设备 APK 仍为 §W 原版 Debug。

恢复连接后顺序固定：先原版 ioctl 诊断，确认零超时确实阻塞；再装候选 Debug，
校验新 marker/库 hash，运行完整 `smoke-device-linux.sh --full --quick`；随后以
相同视频、输出尺寸、参数、预热与共存状态，交替原版/候选四规格各至少三轮，
比较稳态 output/decoder 增量和渲染等待。插桩只用于归因，性能结论用无插桩数据。
若丢帧无稳定改善或出现同步/出图回归，撤回候选，不能降低 Gate。

原始数据与诊断入口保留于忽略目录 `tmp/single-pass-ab/pl-default`、`pl-inner`、
`tmp/pl-call-trace.c`、`tmp/mpv-pl-call-trace.py`；失败的第三段不计入结果。
`tmp/mesa-kgsl-poll/` 保存构建日志；原版驱动/APK 归档在
`downloads/kgsl-poll-ab-20260907/`。候选 Debug 已构建，但设备 smoke/A/B、共存
热稳及 Release 尚未闭合；Release 命令与签名冲突/目视范围沿用 §O，不要求用户
代跑 Debug 对比。

## Z. 2026-09-07：KGSL 非阻塞修复有效，但高帧率性能 Gate 未完成

### 已验证：零超时阻塞与修复后的调用变化

恢复连接后先核验设备仍为 §Y 原版 Debug APK（`8ace9202…fb5921`），没有直接
安装候选跳过原版诊断。设备报告 Android 16、系统版本 6.1.0、incremental 18。
保持 H.264 1440p60、软件解码、1920×1080 输出与 FIFO；本段只加转发计时，
不改真实 ioctl 参数/返回值。分析窗口取首次拦截调用后 5～25 秒。

原版 `pl-kgsl-wait-retry` 的零超时 WAITTIMESTAMP 共 2,338 次，均成功返回，
平均 **4.784 ms**、P95 **12.100 ms**，线程 CPU 平均仅 0.032 ms；不符合
“只查询当前状态、不等待”的预期。timer 查询内嵌套了大量这些调用，与 §Y
公开内核代码的语义疑点吻合，不再仅是查源码推测。

候选安装后精确核验 APK `82f483c6…bd8e68f`、rev 6 marker 和实际 Turnip
库 SHA-256 `1df446d099978fb225d49740661f1251615aa93caf72bf972d97033013213152`。
目标内核支持 READTIMESTAMP_CTXTID：分析窗口内 50,079 次 retired timestamp
读取均成功，平均 0.096 ms、P95 0.267 ms，没有零超时 WAITTIMESTAMP。

|插桩调用|原版均值|候选均值|
|---|---:|---:|
|pl_timer_query|3.061 ms|0.313 ms|
|pl_render_image_mix|41.385 ms|10.883 ms|
|pl_swapchain_start_frame|1.378 ms|0.712 ms|

候选 trace 在约 28.046 秒达到 100,000 条保护上限；5～25 秒分析窗口完整，
不使用截断后的时段或把它当作整段 30 秒计时。候选新增大量非阻塞查询也增加
插桩开销，因此上表仅用于解释同步路径，不作无插桩性能结论。
两段播放均正常 EOF，实际查看截图，无倒置、黑帧或明显花屏；解码丢帧为 0，
输出仍有丢帧，不能据内部耗时下降宣称整体播放目标通过。

### 已验证：候选完整 Debug 回归

`bash scripts/smoke-device-linux.sh --full --quick` **152.3 秒全部 PASS**，覆盖
rootfs/overlay READY、实际 Mesa 身份、Vulkan/Turnip 与 EGL/Zink L1 中心像素、
方向 hash、自主 geometry resize、双顶层/parent/popup/subsurface、正常关闭与
关闭升级、三轮多窗口开闭。原始报告 `tmp/smoke-device-20260907-224214/report.md`。
未清数据，未运行设备 pacman -Syu，未安装 Release。该 smoke 不代替性能矩阵。
全部 A/B 完成后，再对最终保留的修复版执行同一完整 Debug smoke，**149.6 秒全部
PASS**，报告 `tmp/smoke-device-20260907-232959/report.md`。本轮再次运行 19 项
实际源码等待边界检查与 `test_mesa_upgrade.py` 3 项检查均通过；未再次改动二进制。

### 无插桩交替矩阵的方法与边界

原版与候选交替，各跑 1080p30、1440p30、1080p60、1440p60；同一媒体 hash、
同一 MPV 参数和指标脚本，保留面板，移除 LD_PRELOAD/perf-info/dump-stats。
每段播放 30 秒；指标以精确 `run_id=版本轮次-规格-播放轮次` 过滤，不能只按
版本前缀筛选，因为 session output 会包含前面其它规格的记录。
稳态样本限制媒体时间 5～25 秒，要求覆盖至少 18 秒并确认源帧率，output 增量
除以该段源帧数；decoder 增量单列。不足时长的样本保留并补测，不降低阈值。

各段记录温控，当前状态为 3，禁止关闭温控；不与此前低温历史数字直接比较。
现场 Android 窗口状态另见串流应用的多个可见 Surface；从第二轮候选起逐段
保存开播前窗口状态，并保留第二轮原版中途快照。不把这些标志当作头显画面或
串流负载恒定的证明，也不冒称空载测试。高质量环境等级与长期热稳仍未证明。
三轮交替与补测已完成。25 次播放均正常 EOF、decoder 增量均为 0；其中候选
第一轮 1440p30 仅覆盖 17.966667 秒，按预先阈值排除并补测，最终 24 个有效样本。

|源视频规格|原版 output 丢帧率中位数|修复版中位数|
|---|---:|---:|
|1080p30|2.98%|3.88%|
|1440p30|22.81%|0.00%|
|1080p60|44.05%|13.40%|
|1440p60|70.59%|41.93%|

**上表是混合负载描述，不能当作纯驱动收益。** 后期串流应用可见 Surface 数量
从 6 变为 2：原版第三轮前三规格为 6、1440p60 为 2，候选第三轮和补测均为 2。
候选第二轮为 6；更早没有逐段完整快照，不补写恒定负载。1080p30 也未显示稳定收益。

### 补测：保持可观测共存数量一致

尝试按 2 个可见 Surface 补测时，开播前发现实际已恢复为 6，预检拒绝，未启动
MPV。保留失败记录 `kgsl-before-matched`，随后明确改为 `matched6`：原版四规格
再候选四规格，每段播放前后均断言串流应用有 6 个可见 Surface，8 次全部通过。
媒体、参数、Debug 与统计口径不变；均正常 EOF、decoder 增量为 0。

|源视频规格|原版 output 丢帧率|修复版 output 丢帧率|
|---|---:|---:|
|1080p30|10.53%|0.53%|
|1440p30|53.32%|0.00%|
|1080p60|37.83%|23.33%|
|1440p60|48.60%|39.65%|

这组成对补测每规格只有一次；前后 Surface 数量一致不等于串流码率、GPU 频率、
温度和帧内负载完全一致，不能宣称严格隔离全部变量或给出稳定提升倍数。它与实际
ioctl 行为、交替矩阵共同支持：**保留 0003，修复有意义；不把全部丢帧归咎于它。**
这里 1440p 是输入尺寸，输出固定 1920×1080，尚未证明原生 2560×1440 输出 Gate。

### 剩余瓶颈与下一步分析

修复消除了 timer 查询中的错误串行等待，没有改内核、播放器参数或 Host 合成代码。
补测修复版的 1080p60/1440p60 仍分别有 23.33%/39.65% output 丢帧；面板截图也
直接显示 decoder 为 0、output 持续累积。因此不能说驱动或核心优化全部完成。

同组全段 Host 日志显示，修复版 1080p60 平均 fence wait/swap 为 3.15/3.07 ms，
原版为 0.82/0.21 ms；1440p60 fence wait 为 3.33 ms，原版为 0.60 ms。
修复后提交数量也增加，故这些不是相同帧的时间差，不能直接归因为新回归。
它们提示解除 Guest 串行等待后，剩余压力可能转到 buffer 就绪/Host 消费链。
下一步按提交关联 ID 对齐 Guest submit→fence-ready→Host L1 wait/upload→swap，
分别统计就绪前等待和已就绪后的排队，先找 16.67 ms 预算在哪里耗尽，再选优化点。
不得跳过未完成 fence、伪造完成、关闭丢帧统计，或直接扩大同步等待上限。
同时记录热状态与串流负载；长时间共存与原生 1440p 输出单列，不靠 WSL 也掉帧豁免。

已实际查看最后四张候选 PixelCopy：视频/面板完整、比例正确、无明显黑帧或花屏，
30 fps 截图当时 output 为 0，60 fps 已有累积。截图是瞬时累计量，上表是稳态增量，
两者不应逐值相等。按 `spatial-device-debug` 边界，仍不证明头显最终显示或目视流畅。
所有播放窗口及设备临时 Lua 由 finally 清理；补测后实时窗口快照为 0。
设备保留修复版 Debug，未清 app/rootfs/home；两份 APK 和对应驱动继续保留给用户。

原始证据：`tmp/single-pass-ab/pl-kgsl-wait-retry`、`pl-kgsl-candidate`、
`kgsl-before-1..3`、`kgsl-candidate-1..3`、`kgsl-candidate-extra`、
`kgsl-before-matched6`、`kgsl-candidate-matched6`；汇总为
`tmp/single-pass-ab/kgsl-comparison.json`。临时入口为 `tmp/kgsl-install.py`、
`tmp/run-kgsl-ab.py` 与 `tmp/analyze-kgsl-comparison.py`。每次换装通过共同 Adb
接口并核验实际 APK/marker/库 hash，原版与候选归档不变。Release 用户命令与
签名冲突、静态断言及目视边界仍见 §O；agent 不代跑 Release。
