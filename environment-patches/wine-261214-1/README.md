# Wine 完整能力包 261214-1

[选择清单](../../versions/wine-patches.json)只从未安装基线 260815 执行，用户确认后才下载，安装空间预算 2 GiB。先执行 wine-runtime，将离线运行库展开到受管暂存目录，检查成员路径、链接、大小、权限和运行库标记后就位。再执行 wine-launcher，保留用户自建入口，原子安装受管脚本并核对可执行状态。两步各有 apply 与 verify，Host 记版后刷新目录。安装不迁移旧版本，不修改用户前缀、存档或其他应用。

[来源清单](inputs/runtime-sources.json)和[许可说明](inputs/NOTICE.txt)记录 QEMU 10.0.13、Wine 11.21、Mesa 26.2.2、DXVK 3.1.1 及运行库来源。制作机在本目录 workspace/runtime 保留 Wine 分发文件、x86 依赖、GPU、DXVK 和许可证。workspace/build-inputs 提供 QEMU 源码包、arm64 sysroot、Wine 头文件及音频依赖。按组件变化执行对应制作命令，已有组件产物可直接用于最后一条命令。

```bash
python3 environment-patches/wine-261214-1/build-qemu.py
python3 environment-patches/wine-261214-1/build-winepulse.py
bash environment-patches/wine-261214-1/build-unix.sh
bash environment-patches/wine-261214-1/build.sh
```

打包入口从本目录装入 QEMU、winepulse、虚拟 Z 盘模块和两个加载脚本，生成本版 ICD 路径，复制 APK 同源启动器并打包来源及许可。打包不要求其他补丁目录。普通 APK 只读取[发布清单](artifact.json)及配方元数据。
