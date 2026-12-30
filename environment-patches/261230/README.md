# Mesa 26.3.3 驱动增量

只从通用环境 `261222` 更新受管的 `/opt/spatial-gpu` 与 `gpu-provision-v1`，不替换系统驱动、修改 Wine、安装软件或访问用户主目录。沿用原有 Vulkan、EGL、libdrm 与 Wayland 运行库。在同一文件系统上准备新目录，核对 ARM64 动态库与加载器路径后交换目录，再提交供给标记。已完成的步骤重入只验证。安装预算 128 MiB，覆盖压缩包、解包与交换前的暂存。

驱动与新版宿主都支持[共享图像协议](../../native/crates/wayland-core/spatial-image-allocator-v1.xml)时，由宿主分配，Mesa 将实际行距用于交换链和别名图像，直接在同一块内存上绘制。流转的是单平面线性像素句柄，提交和归还仍用原来的 Wayland 接口。旧宿主、旧驱动和不兼容的分配保留原有路径。制包时须保留该协议文件作为源码输入。

在项目固定的 SBK 环境中，按[原版与补丁锁](../../versions/manifest.json)执行以下命令：

```bash
bash scripts/prepare-arm-sysroot-linux.sh
bash scripts/build-mesa-linux.sh
bash environment-patches/261230/build.sh
```

构建输入为固定的完整 ARM 编译环境、[官方 Mesa 26.3.3](https://docs.mesa3d.org/relnotes/26.3.3.html) 和[本项目补丁](../../upstream/patches/mesa/)。载荷保留 Mesa 许可说明。`workspace/final` 仅保存本地成品，发布、匿名回读和登记见[补丁指南](../../docs/guides/PATCH-AND-APK-BUILD.md)。

2026-12-30，[GitCode 成品](https://gitcode.com/CookedMelon/SpatialStudioApp/releases/download/patches-261230/environment-patch-261230.tar)已匿名完整回读，8,878,080 字节，SHA-256 与本地成品一致。已登记[制品清单](artifact.json)并纳入[通用环境选择](../../versions/environment-patches.json)。旧 APK 仍按自身清单运行，发布附件不会自动升级设备。
