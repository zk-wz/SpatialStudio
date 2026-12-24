# Blender ARM64 build

Build the native Wayland app from pinned official source and prebuilt ARM64 dependencies. Upstream does not yet officially support this platform for the dependency libraries. Do not infer runtime compatibility. The [cross-compilation patches](patches/README.md) only select the host protocol generator and run target code generators through pinned QEMU.

Use the native Arch build entry on development hosts. Keep the real UID and fixed `/work` path in temporary user and mount namespaces. Drop capabilities before running the same toolchain. Fail explicitly on unsupported hosts. Keep the single SRT session on device.

Keep Blender's Python, third-party libraries and relative runtime library paths in its standalone portable directory. Do not overwrite shared Python or graphics libraries. The current candidate uses an OpenGL viewport and CPU Cycles, without CUDA, OptiX, HIP, oneAPI, OSL or OIDN. The normal entry and packaged desktop entry must select the same graphics backend. See the [recipe](app.json).
