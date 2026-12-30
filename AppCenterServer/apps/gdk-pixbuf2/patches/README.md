# GdkPixbuf 2.44.6 的 Glycin 小图复用

本目录只制作本地 Guest 候选库，未注册应用或发布包。上游为 [GNOME 2.44.6](https://download.gnome.org/sources/gdk-pixbuf/2.44/gdk-pixbuf-2.44.6.tar.xz)，沿用源文件 LGPL-2.0-or-later。对应 Arch Linux ARM gdk-pixbuf2 2.44.6-2、项目 Glycin 2.1.5-8。更新上游时重新核对像素写时复制、Glycin 首帧复用和尺寸回调。

仓库包 `gdk-pixbuf2` 现须与项目 `glycin` [配套维护](../../glycin/patches/README.md#配套维护-gdk-pixbuf2)。正式版本的更新和安全修复不能等同于启用本地小图复用候选。

原加载器对每次加载都执行完整的 Glycin 会话，原尺寸也设置缩放，导致代理再次解码。补丁在 PNG、SVG 增量入口持有最多 64 KiB 输入，按完整字节和目标尺寸匹配。仅保存成功且无动画延迟的静态结果，每项输入和像素合计最多 256 KiB，每进程最多 256 项、合计 4 MiB，超限淘汰最久未用项。尺寸回调在锁外执行。共享只读像素，重新创建带选项的 Pixbuf，保留原准备与更新回调。请求自然尺寸时沿用代理初始化的首帧。保留 Glycin 隔离与临时文件写入，未在 Guest 增加图像解析器。

## 制作本地候选

从仓库根目录运行。复用项目 ARM sysroot、Glycin 配方已构建的包、已安装的 Zig 0.16、Meson、Ninja、GLib 生成工具及 patchelf。以下命令将目标环境已有的公开依赖开发元数据与两个链接库放入忽略的工作目录。设备须为匹配的 Debug 环境，未读取用户文件。

```bash
work=AppCenterServer/apps/gdk-pixbuf2/workspace/2.44.6-2
mkdir -p "$work/pc" "$work/sysroot/usr/lib" "$work/sysroot/usr/share/pkgconfig"
lib=files/linux/20260815/rootfs/usr/lib
./scripts/adb-linux.sh exec-out run-as com.zkwz.spatialstudio tar -C "$lib/pkgconfig" -cf - fontconfig.pc freetype2.pc libpng16.pc libpng.pc lcms2.pc | tar xf - -C "$work/pc"
for name in libfontconfig liblcms2; do ./scripts/adb-linux.sh exec-out run-as com.zkwz.spatialstudio cat "$lib/$name.so" > "$work/sysroot/usr/lib/$name.so"; done
./scripts/adb-linux.sh exec-out run-as com.zkwz.spatialstudio cat files/linux/20260815/rootfs/usr/share/pkgconfig/shared-mime-info.pc > "$work/sysroot/usr/share/pkgconfig/shared-mime-info.pc"
AppCenterServer/apps/gdk-pixbuf2/compile-candidate.sh
```

产物为工作目录的 `candidate.so`，SONAME 为 `libgdk_pixbuf-2.0.so.0`。脚本不修改设备、包数据库或供给目录。真机操作和未覆盖范围见[验证记录](../../../../docs/evidence/office/libreoffice-2.md#guest-小图复用与-impress-对照)。
