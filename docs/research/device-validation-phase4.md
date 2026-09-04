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
