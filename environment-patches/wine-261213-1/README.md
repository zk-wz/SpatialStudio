# Wine 261213-1

[完整补丁](artifact.json)覆盖未安装基线和截至 261213 的已知版本，安装预算 2 GiB。继承 [261213](../wine-261213/README.md) 的 Wine 11.21、虚拟 Z 盘、QEMU、GPU 和 DXVK、许可证及来源。安装沿用原有运行库清单、启动器和前缀处理。构建使用项目根目录的 `bash environment-patches/wine-261213-1/build.sh`，复用 261213 制作目录。

Wine 会通过 x86_64-unix/wine 和 wine-preloader 重新执行加载器，两个脚本都会重设 QEMU 的 LD_LIBRARY_PATH。原路径缺失 APK 共享音频组件的 amd64 库，导致 Wine 无法加载依赖 libasound.so.2 的 winealsa.so。现在从受管入口已传入的 PIPEWIRE_CONFIG_DIR 定位同一组件的 wine/lib，在两条加载路径均传给 QEMU。原库目录、Wine 前缀里的用户驱动选择和 ARM 端的搜索路径保持。没有另启音频服务或打包另一套音频依赖。

验证见[融合版音频](../../docs/research/device-validation-phase6.md#融合版-wine-重新加载后无声)。
