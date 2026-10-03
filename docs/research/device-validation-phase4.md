# Phase 4：GPU 输出与 BufferBridge 验证

> 基线：PICO Swan B3110，PICO OS 6.1.0；Mesa 26.2.2 路径另有 OS 6.2.0 Debug 基线回归。
> 最新应用中心 APK 的基础 smoke 不等于重新执行完整 GPU 矩阵。

## Gate 结果

|Gate|结果|范围|
|---|---|---|
|G3-A|通过 L1|Turnip/KGSL Vulkan → Wayland dma-buf LINEAR → mmap/上传 → Host GPU → PICO Surface|
|G3-B|通过 L1|Zink → fd-less Kopper → Turnip WSI → 同一 L1|
|G4/L2|阻断|Host EGL 缺 dma-buf import 扩展；无正确的跨驱动内容导入链|
|L0|诊断可用|wl_shm，不作为 GPU 发布 Gate|

Host Vulkan 具备 external-memory-fd/dma-buf，不具备 DRM modifier；不透明 fd 导入即使
API 返回成功，CPU/GPU 双向内容也不匹配，不能据成功句柄声明零拷贝。
标准 dma_heap 可用、AHardwareBuffer 可导入都不能单独推翻 G4。

## 实现与已验证边界

版本/hash/补丁以 `versions/manifest.json` 和 `upstream/AGENTS.md` 为准。
Mesa 0001 保持 KGSL + Wayland WSI 的 KMS/DRM 图像代码，0002 允许 fd-less Kopper，
0003 修正 KGSL 时间戳等待截止行为。源码只经补丁通道，资产变更提升 GPU_PROVISION_REV。

linux-dmabuf v3 广告 ARGB/XRGB/ABGR/XBGR8888 + LINEAR，格式转换尊重 BGRA/RGBA 字节序。
L1 必须等待 fence、正确 DMA_BUF_SYNC；buffer 复用后内容刷新，不能因缓存命中忽略 damage。
READBACK 在绘制完成与 swap 之间进行。Turnip solid RGB(16,32,48) 中心像素和 path=L1
通过；Zink EGL 同链通过。当前四角透明裁切不使用无圆角全帧 hash 当唯一断言。

GPU_PROVISION_REV 为 rev-8，受控 GPG 生命周期与固定来源准备见
[应用中心验证](appcenter-direct-links-validation-20261004.md)。完整 Debug 复验：

```bash
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 3
```

## 性能与未证明

正确性通过不等于 60fps。OS 6.1 的无插桩 matched6 共存采样中，修复版
1080p30/1440p30/1080p60/1440p60 output 丢帧分别为 0.53%/0%/23.33%/39.65%，
每规格仅一个配对样本，decoder 增量为 0，输出仍为 1920×1080。
温控状态 3；不能从可见 Surface 数量推导负载完全一致，也不能继承到 OS 6.2。
完整热稳、高质量环境共存、五样本预算、Release 和头显尚未通过。
继续按 guest submit/fence-ready/Host 等待、上传、draw/swap 分段定位。

## 复验与 Release

Debug 真机入口：

```bash
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
```

Release 未对当前 APK 验收，由用户准备正式 `SpatialStudio/keystore/keystore.properties` 后执行：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

换签卸载重装会清除应用数据、rootfs 与 Linux home，需要重新安装离线环境。
Release smoke 主要断言 ABI/SDK、无 Debug probe、非 DEBUGGABLE；不覆盖头显画面、
实际输入、编辑保存、音频同步和长稳。机器配置及原始日志只留项目忽略目录。
