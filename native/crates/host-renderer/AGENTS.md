# host-renderer crate 约定

- 责任：Android EGL 生命周期（`AndroidEgl` bootstrap：`ffi::make_sure_egl_is_loaded()`
  必须先于任何 raw egl 调用；1×1 pbuffer 无条件创建 = BAD_MATCH 兜底 + dmabuf
  导入锚点）与 `EglBackend`（L0 wl_shm + L1 CPU mapper + L2 EGLImage 三路径，
  `RenderBackend` trait 是 Phase 5+ 的缝）。
- 渲染规则（真机踩坑结论，勿回退）：
  - **每帧全窗绘制**：damage 只限制纹理上传，绘制区永远是全窗（BufferQueue
    不保留未损伤区域）。
  - **shm 与 dmabuf 统一 `Transform::Flipped180`**（本机栈上下翻转修正）。
  - **`TreeRenderRequest.trees` 与 `assemble_elements` 都必须 top-first**：显式 transient
    child 树在 root 树前；每棵树内部 popup 在前、toplevel 树在后（`draw_render_elements`
    top-first；全屏不透明 toplevel 后画会盖住 popup，hash 会停在裸 orient）。
    单树内部 subsurface 已在 parent 前，禁止 reverse。
  - 每个 `TreeSurface.content_origin` 由 wayland-core 统一给出：root 通常是
    `xdg window_geometry` 的负偏移；固定小窗还包含 PICO 最小平面内的居中偏移。
    transient child 则是父画布内可拖动位置减 geometry 偏移；每棵树的 toplevel 与 popup
    必须统一平移，输入侧使用完全相同的逆变换。
  - 透明 frame 仍由 Android SurfaceView 四边 margin 提供；renderer 只按
    `content_rect` 对实际 xdg geometry 做四向对称的小圆角 alpha cutout，不得改成
    整个 Surface/PICO 外框的大圆角，也不得只处理上角。
  - popup 的 surface origin 必须使用 Smithay `Window::render_elements` 同一公式：
    `toplevel_geometry.loc + popup_offset - popup.geometry.loc`，再叠加 content origin；
    禁止直接把 `PopupManager` offset 当作 wl_surface origin。
- 每窗口 sync（`last_sync`）；dmabuf buffer **延后一帧释放**
  （`deferred_release`，帧首等完 fence 后 release）。
- **关闭窗口 drain（4.2 轮，勿回退）**：`detach` 不再直接丢 `last_sync` /
  立即 release deferred；改为把两者移入 `closing` 表
  （`begin_window_close`，幂等合并）；`poll_window_drain` 用
  `SyncPoint::is_reached()` 非阻塞返回 `Drained{buffers}`（compositor 侧
  去重 release），`Pending` 留给 pacing 轮询；`forget_window` 只在超时
  路径丢弃（先记 `renderer_drain_timeout`）。**禁止在合成器线程 wait()**。

  - L2 acquire fence：`DMA_BUF_IOCTL_EXPORT_SYNC_FILE` +
    `EGL_ANDROID_native_fence_sync` eglWaitSyncKHR；任何失败降级只记 DEBUG。
    UAPI 结构固定为 8 字节（`u32 flags + i32 fd`），ioctl 编码必须是
    `0xC0086202`，L1/L2 共用 `src/dmabuf_sync.rs`，禁止各自手抄常量或传 flags=0。
- **L1 路径（Phase 4.1，发布主路径）**：`src/linear.rs` 校验（单 plane、
  ARGB/XRGB/ABGR/XBGR + LINEAR、stride 至少 `width*4`、页对齐、溢出界）→ fence poll
  （EXPORT_SYNC_FILE flags=**DMA_BUF_SYNC_RW(3)**，0 会被内核拒绝）→
  `DMA_BUF_IOCTL_SYNC` START/END|READ（smithay `sync_plane`）→
  首次 `ImportMem::import_memory`、复用 buffer 每帧 `update_memory`（**其 fourcc 转换处理 Mesa 的
  BGRA-in-XRGB 约定，不要手工 swizzle**）。format 证据：
  `dmabuf_l1_upload` 事件的 pixel_first/pixel_center 必须在 mapping drop
  **之前**格式化（drop 后读 = 悬垂，曾致 SIGSEGV）。
  `wl_buffer` 是可变 swapchain allocation，不是不可变 frame；texture cache
  只复用 GLES allocation，每次 present 仍必须等 fence + 刷新像素。cache key
  用 Wayland `ObjectId`（含 client），不得用 client-local `protocol_id()`。
  mmap 可行性只在 buffer 创建 gate 验一次；每帧热路径用 `validate_layout`
  后直接做实际上传 mapping，禁止先 probe mmap 再重复 mmap。
  首次分配仍经 `ImportMem`：tight row 借用，padded row 压紧。复用纹理通过 Smithay
  0004 的显式 pixel stride 直接上传，避免每帧分配/压紧；非 4 字节整数倍 stride
  保留压紧回退。它仍是 CPU mmap + GL 上传，不是零拷贝。CPU dma-buf 与 wl_shm row order 相同，`import_memory` 的
  y-inverted 标记必须为 false；true 会在 element matrix 中把采样夹到第 0 行，真实
  图片表现为整窗竖条。
  fence poll 上限 5ms；超时必须 hold 该 surface 上一张成功上传，禁止复用这个
  `wl_buffer` slot 的旧像素（WSI 3–4 缓冲循环，slot cache 会看起来像退帧）。
  禁止在 compositor/input 共用线程阻塞 100ms 或读取 guest 尚未完成的 buffer。
- **READBACK 唯一正确时机**：`request_readback` 一次性标志 + render() 内
  finish 之后、swap 之前读回（Android 排队缓冲在两次 commit 间可能是从未
  绘制的零帧——控制路径的"重绘后读"仍会踩空）。读回读的是当前绘制帧。
- `frame_presented` 的 `l1_*_us` 分段记录 CPU 侧墙钟耗时：fence wait、CPU sync、
  mmap、准备/压紧、纹理 API 提交、munmap；树内求和，首次 allocation 与 refresh 分开计数。
  `duration_us`/`previous_sync_us`/`swap_us` 也不是 GPU 执行或头显呈现时长；旧毫秒字段保留。
  不把 L0/L2 的零个 L1 操作解释为“零成本”，不把各字段 P95 相加冒充端到端 P95。
- 真机事实（device-validation-phase4 §B/§H）：宿主 EGL 无 dma-buf 导入扩展；
  宿主 Vulkan 无 modifier 契约（不透明导入被 re-tile）→ L2 闭死；L1 是
  通用客户的发布路径。但 Phase 4 固色 G3 不能证明复杂 2D 内容正确：
  旧 MPV 1920×1080 真实帧在 LINEAR dma-buf 中的行/列哈希均不同，
  surface element 也是全帧，但 host 目视仍为动态竖线；2026-08-28 已修正 L1
  y-inverted 标记并用真实横/竖/全景图片证明默认 L1 与 wl_shm 像素一致，且 padded
  resize buffer 可继续出图。2026-09-03 B3110 上 mpv 默认 Turnip dma-buf 已是
  L1 且 `unique_rows/cols=5×5`，managed sw-WSI 包装器已删；2100×1000@60 仍约
  22% drop，本地文件继续走 host `:media-bridge`。
  旧 P95 6ms@1080p 因 cache 未刷新复用 buffer 而失真，修复后必须重跑 bench
  才能恢复性能结论。代码保留 L2 分支，能力矩阵驱动。
- 禁止 PICO/Android Kotlin 依赖；JNI 只经 native-bridge。
- 测试：host 不可编译（wayland-sys unix-only）；纯逻辑单测放本 crate
  `#[cfg(test)]`（host 运行），真机经 smoke-phase4。
