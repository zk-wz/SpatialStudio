# Wine 261112-3 能力补丁

修复64位QEMU对i386 INT80 TLS/LDT调用的ABI分派及16字节user_desc布局，供Wine WoW64首次配置和32位组件使用；123/243/244操作真实仿真CPU的LDT/GDT，其他兼容调用明确ENOSYS，原生64位调用保持。无namespace、宿主TLS或权限修改，不改Wine、Proton或游戏，不关闭配置/异常检查。

QEMU10.0.13使用0001 GPU与0009 ABI补丁，-O2、保留断言、无LTO和诊断插桩。Wine11.21及原音频修订、DXVK3.1.1、Mesa26.2.2保持。安装目标/opt/spatial-wine/versions/261112-3，沿用261112-2的无硬链接归档。支持260815、261111及261112系列旧来源；只有补丁下载比较APK固定摘要。

制作材料集中于本配方：build-qemu.py构建已采用的0001 GPU与0009 TLS修订，build-winepulse.py只构建实际使用的音频模块；inputs/runtime-sources.json保存当前组件、构建依赖、上游来源及许可证。工具仅操作workspace，不连接设备、不运行Wine、不编译采样器，不提供Box64/Crunch/LTO或其他候选入口。

维护者已有输入保存在workspace/build-inputs：qemu-10.0.13.tar.xz、arm64交叉sysroot、Wine11.21分发及audio-libraries；先按所需组件运行两个构建工具，将实际产物及来源更新到workspace/runtime和input-receipt.json，再由build.sh生成新修订。现有261112-3成品保持原字节，源码目录整理不重打包、不覆盖远端；以后负载改变必须另升版本。APK构建只读取artifact.json，不要求制作缓存、源码或复建。

x86 Mesa保持26.2.2、KGSL后端、仅freedreno Vulkan驱动，不引入软件渲染或完整桌面；DXVK3.1.1及私有x86依赖沿用已验证负载，原组件版权保留。固定下载、分卷和发布按[补丁指南](../../docs/guides/PATCH-AND-APK-BUILD.md)维护。

最小真机探针已证明原版有效TLS请求EFAULT，新版GDT/LDT FS读值正确，set/get与EFAULT/EINVAL/ENOSYS、原生64位调用通过；最终Debug在同一独立测试实例完成261112-2→3升级与全新prefix复验：Wine配置窗与进程自然结束，真实游戏画面进入关卡；无强关/隐藏或游戏输入注入。干净数据直装3、完整升级中断矩阵及性能仍未外推，范围见[实机记录](../../docs/research/wine-capability-delivery.md)。
