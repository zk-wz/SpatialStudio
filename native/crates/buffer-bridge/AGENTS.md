# buffer-bridge

- Own only types and policy for the guest GPU to host renderer bridge: `BufferPath` (L0/L1/L2), `FormatInfo` (fourcc `u32` and modifier `u64`, lossless round-trip with `drm_fourcc`), `FallbackReason`, startup `GpuCapabilityReport` and the pure `choose_path` function.
- `host-renderer` owns EGL/GL contexts and buffer import. `wayland-core` owns protocol globals and format feedback.
- Depend only on serde. Never depend on smithay or drm-fourcc: ordinary host unit tests must not need Wayland or GPU system libraries.
- `host-renderer` implements L1 (LINEAR dma-buf mmap and GL upload), with correctness verified on hardware. This crate supplies only formats and path selection.
- For field or enum changes, update the gpu event group in control-schema v1.md, `FrameStats` in host-renderer, the `gpu-capability.json` export and diagnostics packaging together.
