# buffer-bridge

- Own `BufferPath` (L0/L1/L2), `FormatInfo` (fourcc `u32` and modifier `u64`), `GpuCapabilityReport` and the pure transfer plans. Do not predict import success or downgrade a missing fence.
- `host-renderer` owns EGL/GL contexts and buffer import. `wayland-core` owns protocol globals and format feedback.
- Depend only on serde. Never depend on smithay or drm-fourcc: ordinary host unit tests must not need Wayland or GPU system libraries.
- `host-renderer` selects a path from per-buffer evidence and owns L1 uploads and GPU copies. Verify the resulting pixels on hardware.
- For field or enum changes, update the gpu event group in control-schema v1.md, `FrameStats` in host-renderer, the `gpu-capability.json` export and diagnostics packaging together.
