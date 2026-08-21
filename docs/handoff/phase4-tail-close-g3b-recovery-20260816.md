# Phase 4 收尾遗留复核：关闭收敛、G3-B 与 release UI Gate

> 历史快照：本文保留 2026-08-16 的复核结论。旧 Windows/PowerShell 操作只
> 用于复现当时过程，不得覆盖当前 WSL/Linux 构建约定。

> 日期：2026-08-16  
> 性质：静态代码审查 + 锁定 Mesa 26.1.6 源码复核；本轮未构建、未安装 APK、未跑真机。  
> 当前事实基线：`smoke-phase4` Debug 30/30 ALL PASS；G3-A=L1 已通过；G4=L2 已闭死。  
> 本文给执行 AI 使用；所有“可能/预计”都必须由最小 release/真机实验转化为事实后才能改 Gate。

## 1. 结论先行

三个遗留并非同一性质：

| 遗留 | 判断 | 建议 |
| --- | --- | --- |
| 宿主关窗后客户端不退出、在途 dma-buf 回收 | **可彻底解决，且应在 Phase 5 完成** | 两阶段关闭；停止渲染并统一 drain；grace 后断开 Wayland client，再按 launch TERM/KILL |
| G3-B：Zink/EGL Wayland 窗口无 DRM fd | **有一条很强的新解法，值得优先跑最小 Gate** | 启用 Mesa 已存在的 fd-less Zink Kopper，让 OpenGL 复用已通过的 Vulkan Wayland WSI/L1 路径 |
| release UI 头显点击闭合 | **不是代码阻断，也不应绕过人工操作** | 保持 release 无调试 receiver；做一次约 5 分钟人工验收并导出诊断证据 |

最重要的新结论是：**G3-B 不应再直接写成“必须等待上游 Mesa 支持无 DRM 的 Wayland surface”。**
锁定的 Mesa 26.1.6 已经包含 Zink Kopper 的 Wayland 实现；Kopper 会把原始
`wl_display + wl_surface` 组装成 `VkWaylandSurfaceCreateInfoKHR`，再由 Zink 通过
Vulkan WSI present。项目的 G3-A 已证明 Turnip/KGSL Vulkan Wayland WSI、LINEAR
dma-buf 和宿主 L1 mapper 可用，所以这条路径在架构上正好复用已经打通的链路。

当前真正缺的不是完整新平台，而是让 EGL 在 **Zink + 无 DRM fd** 时进入源码里已经存在的
Kopper 初始化分支。预计是一个很小的 Mesa 项目补丁；先跑本文 §3 的零补丁探测，失败后再补。

## 2. 遗留一：关闭状态机与在途 dma-buf

### 2.1 先修正文档术语：close 没有 ack

`xdg_toplevel.close` 是“用户希望关闭”的通知，不是强制命令，也没有对应的
close ack。客户端可以忽略、延迟，或弹出“保存修改”对话框。`ack_configure` 只确认
`xdg_surface.configure`，不能拿来判断 close 是否完成。

因此，代码和日志中建议统一使用：

- `close_requested`：合成器已发送 `xdg_toplevel.close`；
- `client_converged`：客户端销毁 toplevel/surface 或连接退出；
- `close_escalated`：超过 grace 后进入强制策略；
- 不再写“客户端不回 close ack”。

协议依据：<https://wayland.app/protocols/xdg-shell#xdg_toplevel:event:close>。

### 2.2 当前实现为什么还不够

当前实现已经能让规范探针收敛，但仍有四个产品级空洞：

1. `CoreState::handle_close_window()` 发送 close 后只等 SurfaceGone/容器完成，
   没有 deadline；模型可能被移除，但 client/launch 仍活着。
2. `host-renderer::detach()` 直接移除 `last_sync`，随后释放 `deferred_release`。
   注释认为“Surface 已死即可立即 release”，但宿主 GPU 最后一帧是否完成应由 sync
   证明，不能仅由 Android Surface 生命周期推断。
3. closing 后客户端仍可能继续 attach/commit 新 buffer；当前 commit 仍会进入正常
   current-buffer/render 路径，可能重新制造 lease。
4. Wayland 服务端不能替客户端单独销毁一个 client-owned `wl_surface`。真正的协议级
   强制动作是断开整个 Wayland client；若同一 client 有多个 toplevel，会一起受影响。

### 2.3 推荐状态机：请求、排空、升级三层分离

不要把 Android 容器关闭、Wayland client 退出、guest process 退出压成一个枚举状态。
在 `ToplevelModel` 的主生命周期外至少维护：

```text
CloseTicket
  window_id
  initiator                 Host | Guest | System
  requested_at
  client_deadline
  process_deadline
  client_id / client_pid    session 内临时关联，不持久化
  launch_id
  container_gone
  surface_gone
  renderer_drained
  client_converged
  escalation_stage          None | ClientDisconnected | TermSent | KillSent
```

推荐时序：

1. **T0 请求关闭**
   - 幂等进入 Closing；
   - 发送一次 `xdg_toplevel.close` 并立即 flush；
   - 停止给该窗口安排新 render/frame budget；
   - PICO 容器可能已经先消失，这是正常事实，不作为 client 已退出的证据。
2. **T0～grace 正常收敛**
   - Wayland 事件循环继续 dispatch；
   - client 可弹保存对话框、销毁原 toplevel或主动退出；
   - 新 commit 不再渲染，见 §2.4；
   - renderer drain 完成后释放所有 compositor-owned buffer lease。
3. **client grace 到期**
   - 若该 Wayland client 仍有活对象，记录 `close_escalated(stage=client_disconnect)`；
   - 通过 Wayland backend 断开整个 client connection；Smithay 自身的 XWayland 实现
     也使用 `backend_handle().kill_client(client.id(), DisconnectReason::ConnectionClosed)`；
   - 断开连接后等一个短 process grace，不立刻 SIGKILL。
4. **process grace 到期**
   - 由 Kotlin/RuntimeSupervisor 对关联 `launchId` 调用 `stopLaunch`；
   - supervisor 继续沿用 TERM→有界等待→KILL 的受监管 process-group 策略；
   - 不杀整个 PRoot session，也不影响其它 launch。

建议初始参数只作为可配置默认值，不直接写死产品承诺：

- 用户点 PICO 关闭：client grace 3～5 秒；
- “强制关闭”用户动作：client grace 0；
- Wayland client 断开后 process grace 1～2 秒；
- 有未保存对话框时，允许新 dialog 根据 parent/launch policy 继续显示，而不是盲目计时杀死。

### 2.4 closing 窗口的 commit 处理

在 `CompositorHandler::commit()` 取出 pending state 后，若窗口已 Closing：

1. 对新 attach 的 `wl_buffer` 立即发送一次 release，因为 compositor 根本不会读取它；
2. 不进入 `current_buffers`，不调用 host renderer；
3. frame callback 可以立即 `done` 一次或按关闭专用队列尽快 drain，避免客户端事件循环
   因等 callback 而不处理 close；
4. 立即 flush；
5. 限制 closing client 的 commit 数，避免其用持续 commit 拖延 grace 或刷日志。

这里“立即 release 新 buffer”是安全的：服务端从未消费该 buffer，因此不需要等待 guest
acquire fence。与之不同，最后一个**已经被宿主渲染使用**的 buffer 必须走 §2.5 drain。

### 2.5 统一 renderer drain，禁止分散 release

当前 buffer 所有权分散在：

- `wayland-core.current_buffers`；
- `host-renderer.deferred_release`；
- `host-renderer.last_sync`；
- Smithay GLES texture/import cache。

建议新增明确接口，而不是继续在 `finish_closed`、`destroyed`、`detach` 三处互相去重：

```text
RenderBackend::begin_window_close(window_id, surface_handle)
RenderBackend::poll_window_drain(window_id) -> Pending | Drained{buffers} | Failed
RenderBackend::forget_window(window_id)
```

实现要点：

1. `begin_window_close` 先移除 target，阻止任何新 swap；但保留最后一个 `SyncPoint` 与
   deferred buffer 到 closing-resource 表。
2. pacing timer 用 `SyncPoint::is_reached()` 非阻塞轮询。Smithay 0.7 的 `SyncPoint`
   已提供此 API；不要在 compositor thread 上无限 `wait()`。
3. sync 到达后，返回该窗口所有仍由 backend 持有的 `WlBuffer`；wayland-core 与
   current buffer 按对象 identity 去重后各 release **一次**。
4. drain 完成后再失效该窗口的 texture/import cache；记录 buffer 数、耗时、是否超时。
5. 若 host sync 自己长期不达，不能为了让 guest 解锁而谎称 buffer 已安全释放。
   先记录 `renderer_drain_timeout`，断开 guest client/终止 launch，随后走 EGL context
   reset/Surface generation recovery。不能在 compositor 主循环里无限等 GPU。

L1 当前是 CPU mmap→GLES texture 上传，释放 guest dma-buf 理论上可以早于最终 PICO swap，
但不要在 Phase 5 同时改变这个已验证的同步边界。先把现有“一帧延后”抽象成统一 lease，
再用单独真机证据证明可以提前 release。

### 2.6 client 与 launch 的升级边界

一个 Wayland connection 可以创建多个 toplevel。协议层无法只强杀其中一个 surface，故必须
明确策略：

- 同 client 只有一个窗口：grace 到期可断连接；
- 同 client 多窗口：默认把它们视为同一故障域，断连接会关闭该 client 的全部窗口；
- 同 launch 多 client：断开问题 client，不先杀整个 launch；
- client 断开后进程仍存活：才由 supervisor 对 `launchId` TERM/KILL；
- `launchId` 未关联：记录错误并只断 Wayland client，禁止猜 pid 后直接 shell kill。

为此 Phase 5 需保留 `windowId → ClientId/pid → launchId` 关联。`ClientId` 只在当前
compositor session 内有效，不写入持久状态；跨 Kotlin/Rust 仍以稳定 window/launch ID 为准。

### 2.7 关闭 Gate

至少新增以下自动化场景：

1. 正常 client：close 后销毁 swapchain/surface并退出；不得触发升级。
2. ignore-close client：继续 dispatch/commit但不退出；到期断 client，随后 launch 收敛。
3. event-loop-stuck client：不 dispatch；deadline 仍能由 compositor timer 推进。
4. 同 client 两个 toplevel：关闭一个后故意不收敛，验证“整 client 故障域”日志和 UI 行为。
5. 两个 client 各一窗口：强制问题 client 不影响另一个。
6. 关闭发生在 SurfaceGone 前后、最后帧 host sync 未到、dmabuf=current=deferred 同对象。
7. 100 次开闭后：无 guest 孤儿、无 Wayland client、无 pending CloseTicket、FD/KGSL
   内存不单调增长。

这部分**有救且必须做**；它不是 Phase 4 探针特例，而是普通应用不响应窗口关闭时的标准
产品策略。

## 3. 遗留二：G3-B 的 fd-less Zink Kopper 路线

### 3.1 为什么这条路很可能成立

锁定资产 `downloads/mesa/mesa-26.1.6.tar.xz` 中已有完整代码：

- `src/egl/drivers/dri2/platform_wayland.c`
  - `dri2_wl_kopper_display_vtbl`；
  - `kopperSetSurfaceCreateInfo()` 把现有 `wl_display/wl_surface` 填入
    `VkWaylandSurfaceCreateInfoKHR`；
  - `dri2_wl_kopper_swap_buffers*()` 调用 `kopperSwapBuffers*()`；
  - `dri2_initialize_wayland_swrast()` 在 driver=`zink` 时选择 Kopper loader/vtable。
- `src/egl/drivers/dri2/egl_dri2.c`
  - `dri2_detect_swrast_kopper()` 会在 driver=`zink` 且未禁用 Kopper时设
    `dri2_dpy->kopper=true`。
- `src/gallium/frontends/dri/kopper.c`
  - 当 screen fd 为 `-1` 时，`kopper_init_screen()` 调用
    `pipe_loader_vk_probe_dri()`，并不要求 DRM fd；
  - window buffer/present 由 Zink swapchain 处理。
- `src/gallium/drivers/zink/zink_kopper.c`
  - Zink 的 swapchain acquire/present 实现。

项目构建已经满足必要编译项：

- `platforms=wayland`；
- `gallium-drivers=zink`；
- `vulkan-drivers=freedreno` + `freedreno-kmds=kgsl`；
- 非 Android Mesa guest build，因此 Kopper 没被 Android platform guard 禁用；
- G3-A 已验证相同 Turnip Vulkan WSI 能产出 LINEAR dma-buf 并经 host L1 出图。

目标链路会变成：

```text
普通 OpenGL/GLES 应用
  → EGL Wayland
  → Zink Kopper
  → Turnip Vulkan Wayland WSI
  → linux-dmabuf LINEAR
  → SpatialDesktop L1 mapper
  → PICO Surface
```

它没有引入新显示协议，也不依赖 `/dev/dri`，只是让 OpenGL frontend 复用已通过的 Vulkan
present 路径。

### 3.2 当前为什么没有自动走到 Kopper

当前 launcher 对 egl probe 设置的是：

```text
GALLIUM_DRIVER=zink
```

但 Mesa EGL 在 `eglapi.c` 中用
`MESA_LOADER_DRIVER_OVERRIDE=zink` 设置 `disp->Options.Zink`；仅设置
`GALLIUM_DRIVER` 不会使 Wayland EGL 初始化器提前选择 Kopper。

更关键的是，`platform_wayland.c::dri2_initialize_wayland()` 只在
`ForceSoftware` 为真时进入 `dri2_initialize_wayland_swrast()`。默认硬件分支先尝试从
dmabuf feedback/wl_drm 获得 DRM fd，正是在这里得到 `fd=-1` 与
`failed to get driver name`。

### 3.3 不要用 `LIBGL_ALWAYS_SOFTWARE=true` 伪装进入该分支

表面上它能让 EGL 进入 `dri2_initialize_wayland_swrast()`，但锁定源码
`src/gallium/drivers/zink/zink_screen.c::choose_pdev()` 同时读取这个变量，并**强制寻找
`VK_PHYSICAL_DEVICE_TYPE_CPU`**。本项目 ICD 只有 Turnip/Adreno，结果可能是
`ZINK: CPU device requested but none found`，即便成功也不能作为 G3-B 硬件 Gate。

所以：

- 不用 `LIBGL_ALWAYS_SOFTWARE`；
- 不接受 lavapipe/llvmpipe；
- 必须以 `GL_RENDERER`、Vulkan device 与 L1 buffer/hash 同时证明 Zink→Turnip。

Mesa 官方环境变量说明也明确把 `LIBGL_ALWAYS_SOFTWARE` 定义为软件渲染，并说明
Kopper 是 Zink 的 Vulkan swapchain 路径：<https://docs.mesa3d.org/envvars.html>。

### 3.4 Gate 0：先做一次零补丁探测

只改 egl probe launch env，运行一次，不重编 Mesa：

```text
MESA_LOADER_DRIVER_OVERRIDE=zink
VK_DRIVER_FILES=/opt/spatial-gpu/share/vulkan/icd.d/spatial_freedreno.json
__EGL_VENDOR_LIBRARY_FILENAMES=/opt/spatial-gpu/share/glvnd/egl_vendor.d/50_spatial.json
```

同时移除 `GALLIUM_DRIVER=zink`，保持无 `LIBGL_ALWAYS_SOFTWARE`。

目的只是确认当前 Mesa 的自动 fallback 是否已经能在目标构建组合下进入 Kopper。根据源码
控制流，**预计仍会因 fd=-1 失败**，但这是一个极便宜且能避免多余 patch 的停止点。

成功标准必须同时包含：

- `eglCreateWindowSurface` 成功；
- `GL_RENDERER` 明确包含 zink，底层设备为 Adreno 840/Turnip；
- compositor 收到 dmabuf、实际 path=L1；
- 固定色逐字节 readback 一致；
- 关闭后进程、Wayland client、dmabuf 全收敛。

若成功，直接进入 §3.7，不做 Mesa patch。

### 3.5 Gate 1：最小 Mesa patch（推荐主方案）

若 Gate 0 仍在 DRM fd 初始化失败，做一个项目专用、可审查的小补丁，目标只有两个：

1. `disp->Options.Zink` 时让 Wayland EGL 进入已有的
   `dri2_initialize_wayland_swrast()`/Kopper 初始化路径，而不是先索取 DRM fd；
2. fd-less Kopper 的 EGLDevice bookkeeping 按无 DRM device 处理，避免
   `dri2_setup_device(..., software=false)` 对 `fd_render_gpu >= 0` 的断言；**这只影响
   EGLDevice 元数据，Zink 的实际 Vulkan pdev 仍由 Turnip ICD 选择**。

伪代码意图：

```c
EGLBoolean dri2_initialize_wayland(_EGLDisplay *disp)
{
   if (disp->Options.Zink)
      return dri2_initialize_wayland_swrast(disp); /* existing Kopper path */
   if (disp->Options.ForceSoftware)
      return dri2_initialize_wayland_swrast(disp);
   return dri2_initialize_wayland_drm(disp);
}

/* inside dri2_initialize_wayland_swrast after detect_swrast_kopper */
bool fdless_kopper = dri2_dpy->kopper && dri2_dpy->fd_render_gpu < 0;
if (!dri2_setup_device(disp,
      disp->Options.ForceSoftware || fdless_kopper))
   goto cleanup;
```

这是补丁意图，不要求机械照抄；执行 AI 需对照实际局部变量与 cleanup 顺序实现。

工程要求：

- 不继续用 `sed` 堆匿名源码改写；新增类似
  `upstream/patches/mesa/0002-wayland-fdless-zink-kopper.patch` 的正式 patch；
- `scripts/mesa/build-in-wsl.sh` 幂等应用并设置内容门；
- `versions/manifest.json` 登记 patch 路径/hash、重算 Mesa artifact hash，并 bump
  GPU provision marker；
- product env 使用 `MESA_LOADER_DRIVER_OVERRIDE=zink`，不使用
  `LIBGL_ALWAYS_SOFTWARE`；
- 保留当前 Vulkan/Wayland/libdrm patch，不能回退 G3-A。

如果 `dri2_setup_device(...software=true)` 最终使 EGL 报告 software device，不要只看
EGLDevice 标签下结论；真正 Gate 是 `GL_RENDERER`、Zink 选择的 Vulkan physical device、
Turnip/KGSL 日志以及 dmabuf 内容。若 Zink 实际也选成 CPU，则立即判该实现失败。

### 3.6 为什么不应先做自定义 EGL platform

另一种方案是自己写 EGL external platform、让应用渲染离屏 FBO，再自定义导出/commit。
它需要维护 EGL ABI、context/surface、resize、swap interval、buffer age、damage、同步和工具包
兼容，工作量远大于两行分支修正，而且最终仍要回到 Vulkan WSI/dma-buf。

在 Kopper Gate 明确失败前，不要启动这条 dirty-work 路线，也不要为 G3-B 引入 X11/XWayland。

### 3.7 G3-B 验证与停止线

按由小到大执行：

1. `guest-egl-probe solid`：EGL surface/context/current + GL renderer；
2. 固定色 hash 与宿主预计算逐字节一致；
3. `anim` 15 秒：P50/P95、60fps、无 L0/软件回退；
4. close：正常退出、ignore-close 升级、无孤儿/FD 增长；
5. 同 session 同时运行 Vulkan probe + EGL probe；
6. 一个真实 Wayland GL 应用（例如 GTK 强制 GL renderer 或 Qt Wayland+OpenGL），验证
   resize/context recreate；
7. 100 次开闭或 30 分钟短稳后再把 G3-B 改为通过。

成功日志至少记录：

```text
EGL_VENDOR=Mesa Project
GL_RENDERER=zink (... Adreno 840 ...)
Vulkan driver=Turnip 26.1.6
buffer_path=L1
readback hash=<expected>
software_renderer=false
```

失败停止线：

- Kopper 已创建 Turnip device，但 `vkCreateWaylandSurface/swapchain` 失败：对照 G3-A
  的 env/extension/format，只修一个差异；
- Kopper 仍强制 DRM fd：核对 patch 是否实际进入 vtable，不继续乱加环境变量；
- Zink 选 CPU/lavapipe：立即失败，禁止通过；
- 真正进入已通过的 Turnip WSI 后仍出现与 G3-A 相同之外的新协议阻断：记录准确调用与
  VkResult，再决定是否向 Mesa 上游提交；不要扩成自定义 EGL 平台。

若该 Gate 通过，G3-B 可以诚实改为“Zink Kopper→Turnip WSI→L1 通过”；它依然不是 L2，
G4 判定不变。

## 4. 遗留三：release UI 头显点击 Gate

这项“有解”，但解法就是**完成一次人工产品验收**，不是继续写 probe。

release 构建有意移除了 debug receiver；重新加入 exported broadcast、隐藏 Activity 或 adb
后门，只会破坏已经建立的 release 安全边界，而且自动点击也不能证明用户在 XR 中真的看见、
能理解、能完成流程。

建议验收清单：

1. 构建并安装正式 release APK，确认无 `DEBUGGABLE`、无 debug receiver；
2. 头显内打开主窗口 →“Linux 运行时”；
3. 首次安装 rootfs：进度可见、UI 不冻结、最终 READY；
4. 启动 PRoot 会话：最终 RUNNING；
5. 首次启动终端：允许 provision 下载，最终打开独立 Linux 空间窗口；
6. 终端内执行一个用户可见命令，确认输入与输出；
7. 用 PICO 窗口关闭按钮关闭终端，确认无 orphan；
8. 停止会话、重启应用，确认 rootfs 不重装且仍可再次启动；
9. UI 点击“导出诊断包”，保存 release JSONL/状态/版本证据。

通过后在 `device-validation-phase2.md` 补：APK version/hash、设备 build、用户看到的状态序列、
耗时、终端命令结果、关闭收敛、诊断包时间戳。无需把凭据或完整私有路径写入文档。

可以由执行 AI 预先构建/安装/打开应用并准备日志采集，但**最终 2～8 的头显交互必须由用户
亲自完成**。这不是 AI 水平问题，而是该 Gate 的验收对象本来就是 release XR 用户体验。

## 5. 发现的文档一致性问题

`docs/progress/roadmap.md` 顶部真机事实表已经写成 G3-A=L1、G4=L2 闭死，但 §11.1
仍残留 Phase 4 初轮旧结论：

- G3 写成“出图受阻”；
- G4 写成发布等级 L0；
- 仍引用已废弃的 119/129ms readback 污染数据。

这与 `progress.md`、`phase-4.md`、`device-validation-phase4.md §I-K` 冲突。无论
G3-B Kopper 是否成功，执行 AI 都应先把 roadmap §11.1 修成：

- G3-A 通过（L1）；
- G3-B 当前受阻，若本文 Gate 通过则单独改为通过；
- G4=L2 闭死，发布等级 L1；
- L1 1080p 当时记录 P50=3ms/P95=6ms；**2026-08-19 更正**：texture cache
  未刷新复用 swapchain buffer，该数字未包含持续帧上传，已撤回并待重测。

不要因为“Gate 编号没变”而保留已经过期的 Gate 内容。

## 6. 建议执行顺序

### 第一批：一天内可回答路线问题

1. 修 roadmap §11.1 的已知旧事实。
2. G3-B Gate 0：只换 env，跑一次 egl probe。
3. Gate 0 失败则落正式 fd-less Kopper patch，重建 Mesa/重供给并跑 probe solid/hash/close。
4. 结果无论成功失败，都同步 `device-validation-phase4.md`，不要覆盖原受阻证据。

### 第二批：Phase 5 生命周期

1. 扩充模型与测试：CloseTicket、deadline、client/launch 故障域。
2. closing commit 快速 release。
3. host-renderer 统一非阻塞 drain；去掉分散的 close release/去重逻辑。
4. client disconnect upcall + supervisor launch TERM/KILL。
5. ignore-close、双 toplevel、双 client、100x 与 dmabuf/sync 真机矩阵。

### 第三批：人工 Gate

release APK 与日志采集准备好后，让用户在头显完成一次 UI 全链路，不增加 release 调试入口。

## 7. 最终判断

- **关闭遗留：确定有救。** 这是正常的 Phase 5 shell policy/lifecycle 工作；关键是不要再等待
  一个协议中不存在的 ack，也不要把“容器已消失”误当作“guest 已退出”。
- **G3-B：很可能有救。** 锁定 Mesa 已含所需 Kopper/Wayland/Vulkan WSI 代码，且下游
  Turnip WSI/L1 已通过。当前阻断更像 EGL 初始化分支对“硬件必有 DRM fd”的错误假设，
  值得用一次零补丁 probe + 一个极小 Mesa patch 验证。
- **release UI：无需救。** 它是刻意保留的人工验收，做完并记录即可。

本轮没有修改产品代码，也没有运行会改变真机状态的实验。
