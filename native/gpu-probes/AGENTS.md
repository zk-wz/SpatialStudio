# GPU diagnostic probes

## Scope and evidence

- Keep only the two C gate clients: `guest-vk-probe` (Vulkan WSI, G3-A; close matrix added in round 4.2) and `guest-egl-probe` (EGL/GLES, G3-B passed with fd-less Zink Kopper and launcher environment `MESA_LOADER_DRIVER_OVERRIDE=zink`).
- Solid-color frames and stdout lines with frame number and mean provide deterministic evidence for readback hash assertions. Keep matching assertion needles in sync with stdout format changes. The current `scripts/smoke_device.py` is read-only; it does not run the historical rendering smoke cases.
- These are not product renderers. Use straightforward correct code so failures implicate the GPU/WSI stack, not probe tricks. The user requested removal of the host/Linux rendering comparison. Do not retain its dedicated C sources or build/packaging chain, or add dynamic checks to normal installation or startup.

## Build

- No Termux or Android binaries. Link dynamically against glibc. Depend only on wayland-client, xdg-shell protocol headers and the guest-provided Vulkan loader or glvnd EGL. Generate xdg-shell protocol code at build time with wayland-scanner; never commit it.
- `scripts/build-gpuclients-linux.sh` uses the project's Arch build environment and `scripts/mesa/build-gpuclients-in-wsl.sh`, then runs the ELF gate. Outputs: `tools/gpu-probes/` (Git-ignored), `app/build/nativeBinaries/arm64-v8a/` and `app/guest-bin-asset/guest-bin/`.
- Prepare isolated build dependencies only when a compiler, scanner or protocol file is missing. Reuse complete tools without forcing remote host database synchronization for routine source rebuilds. Check AArch64 and NEEDED on every build. This does not waive official source or signature checks.

## Device invariants

- `vkCreateDevice` must enable `VK_KHR_swapchain` and, when available, external_memory_fd and image_drm_format_modifier extensions. Missing extensions can cause NULL dispatch and SIGBUS.
- Never wait indefinitely in the loop. Mesa FIFO present throttles on a dma-buf release fence with UINT64_MAX. Release events arrive only through Mesa dispatch. A fence wait after window close can hang permanently in `futex_wait`, as observed in orphan probes.
- Bound acquire to 500 ms. On VK_TIMEOUT dispatch events and check close.
- Arm the frame callback before the present commit. After present wait via `probe_wait_frame`, which dispatches both close and Mesa release events to avoid throttling deadlocks.
- On exit call only `vkDestroySwapchainKHR` and return. deviceWaitIdle and device destruction can wait forever on stuck present, leaving an orphan in `futex_wait`.
- For EGL, likewise arm the callback before `eglSwapBuffers`. Use a native window from `wl_egl_window_create`; passing a bare wl_surface makes `dri2_wl_create_window_surface` misread the layout.
- Preserve the full-smoke close matrix via Vulkan probe `argv[1]`: `stubborn` ignores xdg close and keeps committing until TERM/KILL; `dual` and `"dual stubborn"` create two toplevels on one connection. Escalated disconnect affects both because the client is the fault domain. Continued rendering after close and connection termination is expected. Escalation owns process termination; the probe need not detect connection death.
