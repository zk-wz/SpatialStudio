# host-renderer

Own Android EGL lifecycle and `EglBackend`: L0 wl_shm, L1 linear copies and L2 EGLImage. `RenderBackend` is the multi-window extension boundary. In `AndroidEgl` bootstrap, call `ffi::make_sure_egl_is_loaded()` before any raw EGL call. Always create a 1x1 pbuffer as the BAD_MATCH fallback and dma-buf import anchor. No PICO or Android Kotlin dependencies. JNI goes only through `native-bridge`.

## Composition and geometry

- Redraw the whole window: BufferQueue does not preserve undamaged regions. Partial L1 uploads require damage history since that allocation's last upload; otherwise refresh everything.
- Clear both FBO and final Surface to transparent. Check real pixels after repeated static frames for alpha buildup at corners and inside the window.
- Use `Transform::Flipped180` for both shm and dma-buf to correct vertical inversion on this stack.
- Keep `TreeRenderRequest.trees` and `assemble_elements` top-first for `draw_render_elements`: transients before root, popups before toplevel, subsurfaces before parent. Reversing order hides popups behind opaque roots.
- Use `TreeSurface.content_origin` from `wayland-core`: subtract the xdg geometry offset from the root, centered small window or draggable child position. Translate toplevel and popups together; input uses the exact inverse.
- Match Smithay `Window::render_elements`: popup surface origin is `toplevel_geometry.loc + popup_offset - popup.geometry.loc` plus content origin. Never use the `PopupManager` offset directly as the wl_surface origin.
- Apply `TreeRenderRequest` scale to all origins and `draw_render_elements`. Target size, `content_rect` and radii stay physical. Wayland core owns inverse input and buffer density. No app-specific fonts or stale screenshot upscaling. Preserve scale 1; verify content and recreation at 1.5 and 2 on hardware.
- SurfaceView margins provide the transparent frame. Round all four corners of actual xdg geometry inside `content_rect`, not the Surface or PICO frame. Preserve external popups and transients.
- In the final blit attenuate premultiplied RGB and alpha together with continuous physical coverage, not scanline clears. Radius 0 is rectangular. Refresh geometry on resize or recreation.

## Synchronization and shutdown

- Track GLES reads and Vulkan transfers by window generation. Keep the prior fence and its buffers across a deferred or failed frame. An unconfirmed submission or failed completion query is not a release signal.
- Detach via idempotent `begin_window_close`. Use nonblocking `poll_window_drain` and deduplicate releases. Timeouts are diagnostic only. Never discard outstanding work or wait on the compositor thread.
- L1 and L2 share `src/dmabuf_sync.rs`. The `DMA_BUF_IOCTL_EXPORT_SYNC_FILE` UAPI is exactly 8 bytes (`u32 flags + i32 fd`), ioctl `0xC0086202`. Never duplicate constants or pass flags=0. For L2 acquire fences use this export with `EGL_ANDROID_native_fence_sync` and eglWaitSyncKHR; on any failure fall back and log only at DEBUG.

## L1 upload

- `src/linear.rs` requires one plane, ARGB/XRGB/ABGR/XBGR with LINEAR, stride at least `width*4`, page alignment and overflow-safe bounds. Test mmap feasibility only at buffer creation. Validate the layout on each import; map only when host bytes are needed.
- Poll the exported fence with `DMA_BUF_SYNC_RW(3)` (the kernel rejects 0). Require actual readiness before CPU access. Check both `DMA_BUF_IOCTL_SYNC` START/END with READ via Smithay `sync_plane`. Retry EINTR/EAGAIN within the fixed budget; do not consume new pixels on other failures. Never block the shared compositor/input thread for 100 ms or read unfinished guest buffers.
- Cap fence polling at 5 ms. On timeout return no stale texture to Smithay. Defer the whole tree before FBO clear so Android retains the last actual presentation. Otherwise Smithay records a stale texture for the current commit and timer retries skip that fence. Never publish unfinished first frames or new sizes either.
- Cache one upload or transfer image per live Wayland `ObjectId`, never the client-local `protocol_id()`. Retire it on buffer destruction. Never cache a previous surface texture.
- GPU copies are L1. Respect fd size; stage only a short synchronized suffix for Vulkan padding. Hold the Smithay source through the copy fence, even on eviction. Order GLES reads with the sync fd or defer the tree. Never overwrite before the GL read fence signals.
- For allocation and refresh use Smithay GLES fourcc conversion with explicit source row length. Preserve Mesa's BGRA-in-XRGB convention; never swizzle manually. Borrow the mapping directly for whole-pixel strides; pack only valid rows when byte stride is not an integer pixel count. Texture width excludes padding. Restore default `UNPACK_ROW_LENGTH` on initial upload. This is CPU mmap plus GL upload, not zero-copy.
- CPU dma-buf rows match wl_shm. Set y-inverted to false on first import; true can clamp sampling to row 0 in the element matrix, producing vertical stripes across real images.
- Format `dmabuf_l1_upload` fields `pixel_first` and `pixel_center` before dropping the mapping. Reading afterward is a dangling access that has caused SIGSEGV. Log stable buffer numbers and actual return values, never raw addresses.

## Compositor-allocated images
- Use the [allocator protocol](../wayland-core/spatial-image-allocator-v1.xml), never a vendor handle ABI. Match the locked plane before publication; export only its fd and actual byte stride. No per-frame CPU mapping.
- Key by server-created `ObjectId`. Wait for writes. Keep Smithay leases through the last GPU read, including snapshot or failed finish recovery. No duplicate raw release.

## FBO and GPU effects

- Publish only after swap; revoke before writing. `direct_content` needs one upright layer at unit opacity. Pin a fresh full-source L1 copy only with exact target coverage. For shared images keep the crop, destination and lease. Mirror placement with output. Compose other trees in order in a lazy CLAMP_TO_EDGE FBO.
- Full Stage v5 shares GPU casters, generations and projection matrices. Blend old and new states to attenuate premultiplied color in the final blit. Keep v4 for clearing and compatibility. Validate 256x224 FP16 and target Surface size. Cache imported sources weakly by generation, with strong window/frame references. Matrix or progress changes must not reimport.
- Use six mask samplers plus one content sampler. Allow at most three samples each for current and old states; the producer must fully aggregate over-budget inputs on GPU. Match AGSL math for z/UV bounds and union. Fully restore GL units 1-6 and the active unit. Consume only immutable HardwareBuffers (HBs) with completed fences. No CPU readback; this is not guest L2.
- Effects-only draws and freezing require published content matching the Surface, size and layout. Materialize a pinned layer with its original geometry into the cleared physical FBO once, without guest imports or refresh. Invalidate on attach, resize or retirement; drain fences nonblockingly. Effects-only swaps never count as new content or GPU gate evidence.
- Feather HB import requires only that the same EGLContext be current on this compositor thread. When `is_current` is true retain the existing window/pbuffer Surface; otherwise use the original pbuffer anchor. Never create a second warmup context, import unfinished HBs or treat preparation samples as real feather state. Preserve generation caching and GL binding restoration.

## Measurement and acceptance

- Read back only with a one-shot `request_readback` flag inside `render()`, after finish and before swap, to capture the frame just drawn. Between commits Android may queue a never-drawn zero frame; even control-side redraw then read can miss.
- `frame_presented.l1_*_us` measures CPU wall time for fence wait, CPU sync, mmap, preparation/packing, texture API submission and munmap. Sum within a tree and count allocation and refresh separately. Keep legacy millisecond fields. `uploaded_bytes` counts host submissions; `gpu_copy_bytes` counts the whole GPU image copy, including any short suffix. Neither `duration_us`, `previous_sync_us` nor `swap_us` measures GPU execution or headset presentation. Never sum component P95s as end-to-end P95.
- See [hardware evidence](../../../docs/evidence/baseline/gpu.md). Android EGL does not import arbitrary dma-buf images here. Gate normal L2 on capabilities, otherwise use L1. Sampling a compositor-owned image is a separate negotiation.
- Solid-color G3 proves only that workload. Complex images require real pixels, orientation/stride, buffer reuse and resize checks. Real landscape, portrait and panorama L1 versus wl_shm comparisons passed, as did padded resize output. The 60 fps coexistence budget and clean multi-window performance have not passed. Benchmark real damage, fences and content refresh.
- Keep pure logic tests in this crate under `#[cfg(test)]` for compatible hosts (`wayland-sys` is Unix-only). The host workspace gate excludes this crate. The historical device smoke case used `--full --quick`; today's `scripts/smoke-device-linux.sh` is read-only and cannot establish rendering correctness. Require separate live device evidence.
