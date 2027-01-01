# Feishu for Linux ARM64

Use the stable `Linux_deb_arm` download from the [official feed](https://www.feishu.cn/api/downloads). Check the Deb identity, launcher, main ELF, bundled libraries, icons and desktop associations on each update. The [8.4.23 lock](versions/8.4.23.json) retains the official shell script for its library search path and desktop identity. The vendor's libbyteview-record.so is x86-64 in this release. Recording on ARM64 remains unverified.

Keep the [App Center entry](app.json) and the desktop on the packaged bytedance-feishu-stable command. It replaces the absolute link and passes URI arguments through to the vendor script. The unprivileged Guest lacks the Chromium sandbox prerequisites. Use the approved per-app sandbox switch only here, with Wayland and ANGLE GLES. Reassess these options when the runtime or vendor shell changes. Keep the [desktop icon patch](patches/README.md) independent of the application binaries.

[Revision 3](versions/8.4.23-3.json) pins both sources for the [CPU sampling adapter](patches/README.md#启动时的-cpu-采样). Keep the preload private to the package command. Recheck libframe.so symbol resolution and the failed /proc/stat read on upgrades. Remove the adapter once the vendor handles the failed open. Preserve host permissions and the original failure result.

[Revision 4](versions/8.4.23-4.json) also selects [Wayland for the media viewer](patches/README.md#图片查看器). Recheck the executable, launch API and both process switches on upgrades. Drop the argument adjustment once the vendor propagates the display backend.
