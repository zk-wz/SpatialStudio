# GPU 输出与 BufferBridge 验证

[早期实机基线](README.md)

> 基线：PICO Swan B3110，PICO OS 6.1.0；Mesa 26.2.2 路径另有 OS 6.2.0 Debug 基线回归。
> 最新应用中心 APK 的基础 smoke 不等于重新执行完整 GPU 矩阵。

## 同一图像的跨驱动交接

2026-12-30，B3110，PICO OS 6.4.0（20261221031107），Android 16，Adreno 840，Debug 1.3.0（6），Rust 基线 `7da5a65a`。在同一应用身份内把 Android 和 Linux 生产者分成两个进程，后者经现有 SRT 使用普通 Guest 用户和 Mesa 26.3.2 Turnip。沿用头显的 Qualcomm 驱动，未替换 Mesa、改系统图形设置或引入新 APK。目标和选择依据见[图像交接计划](../../plans/performance/PRODUCTIVITY-PERFORMANCE-PLAN.md#linux-图像交接)。

**先区分内存和图像。** 宿主 EGL 不提供 dma-buf 图像导入。Android Vulkan 对 RGBA8、BGRA8 的 dma-buf 线性及最优平铺图像均返回 `VK_ERROR_FORMAT_NOT_SUPPORTED`，但同类内存能作为传输源和存储缓冲。AHB 图像与普通 dma-buf 缓冲各自的兼容和再导出集合没有交集。1920×1080 的 8294400 字节紧凑分配小于本机两种缓冲用法的 8299700 字节要求。改成着色器不会自然消除末行问题。

**反向分配确实能画。** Android 分配可采样、可作颜色目标且允许 CPU 偶尔读写的 AHardwareBuffer（AHB）。只在探针初始化时锁平面，按映射的设备、inode 和偏移识别套接字传递的像素 fd，不假设描述符顺序。Turnip 按实际行距以显式线性布局导入，逐帧改变内容并交还外部所有权，用 `SYNC_FD` 把写完成交给 Android，Android 直接从原 AHB 的 EGLImage 采样，再将读完成交给下一次写。没有经 CPU 搬运图像；整图读回仅用于校验，不进计时区间。

原尺寸逐像素取样的 32 次直接与复制对照完全相同。缩放下差异上限为每通道 2 级；不能把补高后的可见区域当成完整纹理。2560×1440 实际行距是 11264 而不是 10240 字节；1331×781 和 1921×1083 的 BGRA 原分配分别只有 4206592 和 8601600 字节，小于 Turnip 需要的 4214784 和 8602624 字节。实验按需多分配行并只绘制有效区域。按专用缓冲导入也曾在绑定时失败；对照使用当前产品的非专用内存绑定。

**限制在分配与协议。** 公开 NDK 接口不保证上述像素 fd 识别法，普通 Wayland 客户端又是自己创建并提交 `linux-dmabuf`，不是从合成器领取图像。探针能控制双方，现有窗口不能。不能将映射识别、描述符下标或驱动私有元数据变成生产合同。要普遍采用反向分配，仍需双方支持可协商的分配与归还接口，并覆盖当前 Mesa 的窗口系统、格式与布局。此结果既不是宣告硬件不行，也不是普通窗口已通过 G4。

### 离屏合成对照

同一图案带帧序、四边标识、透明与不透明内容。对 1920×1080、1331×781、1921×1083、2560×1440 各测两种通道顺序和原大、缩小、放大三种目标，24 组各 2 帧、5 路共 240 张最终输出。着色器从存储缓冲逐像素解包，缩放时读取邻近四点插值；它直接画进内容目标，不另做原图转纹理。与基线比较，复制后省掉一遍内容绘制的输出逐字节相同，反向和着色器路径各通道最大偏差均为 2。实验使用可容纳全部读取的分配，不代表所有原生交换链都能导入。

下表是同一台设备交替执行五路的**串行完成中位数**，单位微秒，含发请求、Turnip 画源、跨进程同步、内容处理和最终离屏绘制完成。每组每路预热 10 次、计时 50 次，共 3000 次生产者交接，6 个分配序列各自的最后一张不再复写。基线是 GPU 复制、GLES 内容合成、最后绘制；“合并”是单层图像直接参加最后绘制。不是 GPU 单条命令时间、应用帧率或光学呈现时延。

| 源宽×高 → 目标，通道 | 基线 | 反向分配 | 着色器读缓冲 | 复制后合并 | 反向后合并 |
|---|---:|---:|---:|---:|---:|
| 1920×1080 → 原大，RGBA | 1682 | 1216 | 1656 | 1400 | 1023 |
| 1920×1080 → 原大，BGRA | 1435 | 1006 | 1538 | 1370 | 913 |
| 1920×1080 → 1280×720，RGBA | 1319 | 877 | 1278 | 1247 | 971 |
| 1920×1080 → 1280×720，BGRA | 1287 | 905 | 1185 | 1347 | 892 |
| 1920×1080 → 2150×1243，RGBA | 1609 | 1218 | 4649 | 1365 | 962 |
| 1920×1080 → 2150×1243，BGRA | 1698 | 1323 | 6718 | 1647 | 1088 |
| 1331×781 → 原大，RGBA | 871 | 674 | 1008 | 812 | 604 |
| 1331×781 → 原大，BGRA | 929 | 721 | 996 | 865 | 658 |
| 2560×1440 → 原大，RGBA | 2491 | 1856 | 2612 | 2375 | 1465 |
| 2560×1440 → 原大，BGRA | 2365 | 1621 | 2577 | 2471 | 1489 |

各路都有调度长尾。例如 1080p 原大 RGBA 五路 P95 依次为 8827、7513、8285、7776、7521 微秒。单独用 Vulkan 时间戳看，1080p RGBA 复制和着色器分别为 273 和 515 微秒，放大时分别为 273 和 775 微秒；BGRA 放大为 277 和 841 微秒。不能把串行完成差全归给 GPU。较早一轮不含最终绘制的成对试验也支持反向分配：1080p RGBA 由 1518 降到 980 微秒，BGRA 由 1409 降到 996 微秒。

**选型。** 可共同决定分配的生产者优先共享图像；现有普通应用不为此更换驱动或套用私有 ABI。手工采样在缩小的部分场景略好于基线，但不足以支持改写通用合成器。沿用 L1 时，复制后合并在部分负载也不占优，需以真实窗口确认可省的绘制与代价。此处没有验证全场景遮挡、多窗口共存、功耗或长期帧率。

## 线性缓冲复制与局部更新

2026-12-29，B3110，PICO OS 6.4.0，Android 16，Adreno 840，普通 Debug。宿主 EGL 没有 dma-buf 图像导入扩展；直接创建相应外部 Vulkan 图像得到 `VK_ERROR_FORMAT_NOT_SUPPORTED`。同一批线性分配作为 Vulkan 缓冲读取、写入 Android 硬件图像再由 GLES 采样则能读出正确内容。这是 L1 的 GPU 复制，不是 G4 通过，也没有替换 Linux 的 Turnip 或 Zink。

独立 Wayland 客户端以三个真实缓冲轮转，改尺寸后换一组缓冲，回读的是最终窗口而非上传前的数据。第一次仅核对提交和释放时，宿主误选外部纹理采样器，队列成功但画面全黑；改用与二维纹理一致的格式后，紧凑 XRGB、带行尾填充的 XBGR、有额外分配余量的 XRGB 均通过。每种由 1600×900 变为 1536×974，63 次提交、退出前 62 次归还，最后一帧仍用于显示。两种紧凑空间不足的布局分别只需 CPU 提交 6400 或 6144 字节的末行；有余量时 57 次 GPU 刷新均为 0 字节 CPU 提交。

另以 720×468 和 839×541、非紧凑行距、逐条变化的色带验证历史合并，23 次提交、退出前 22 次归还。旧尺寸连续更新的单次上传为 204168 字节，整帧为 1347840 字节。四种情况在换尺寸前后各核对 18 点，包含边缘、末行、色序和全部 12 条色带，共 144 点没有超出 2 级通道误差，四个客户端均正常退出。此处未验证长时间运行、显存不足或其他设备。

同一融合版 4.1 菜单、同一 1920×1080 源及 2150×1243 窗口，分别在几何修复后和启用复制后观察 16 秒。日志轮转后留存 968 和 514 个窗口内容帧，不能当成两个完整等长样本。每帧 CPU 提交由 8294400 降为 7680 字节，余下图像由 GPU 从原缓冲读取；宿主单帧调用耗时中位数 / P95 由 4.123 / 6.119 毫秒变为 1.817 / 2.827 毫秒，帧间隔 P95 从 18 变为 17 毫秒，均约 62.5 帧/秒。计时含提交、不代表 GPU 执行完毕，不是头显帧率或关卡战斗帧率。右下角更新公告、设置及底部文字仍完整。应用中心启动请求先返回超时，实际窗口随后出现，不能据超时重复启动。

## Mesa 26.3.0 通用增量升级

2026-11-15，用户授权在现有261105累积环境测试通用驱动升级。B3110/Android16/API36、系统显示6.3.0/incremental20261113034845；26.3.0七项本地补丁完成干净重放、交叉编译与ELF检查。操作体在旧26.2.2/rev18环境apply/verify通过，随后独立Vulkan查询确认实际Adreno840/Turnip26.3.0；APK正式更新入口完成261105→261115，Guest/Host一致、Wine261112-3保持、无pending。最终Debug串行一个Vulkan和一个Zink窗口，1920×1080中心RGBA(16,32,48,255)及透明角正确；Zink同窗缩放至1600×900后再读回正确，两个窗口正常关闭。仅证明本次实际覆盖，不继承下表旧版完整Gate、原应用故障或性能结论；详见[逐项证据与清空交付](../../research/graphics/mesa-261115-upgrade.md)。

2026-11-15，用户完成清空后的新rootfs初始化后，Agent再次仅检查和测试：rootfs20260815/READY、初始化SUCCEEDED、Guest/Host261115一致、261105/261115负载均激活、Mesa26.3.0/rev19，未安装Wine。沉浸模式下一个Vulkan和一个Zink窗口串行通过实际设备/驱动、1920×1080像素及Zink同窗1600×900缩放检查；两窗口及其进程均已退出，环境保持RUNNING。首次探针早于异步Wayland socket就绪退出，确认socket后补一次；旧平面枚举不含Full窗口的问题以读取沉浸内容状态解决，复用原窗口。详见[新装后复验](../../research/graphics/mesa-261115-upgrade.md#用户重新初始化后的驱动复验)，不外推性能、长稳和原应用场景。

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

此前Mesa26.2.2/GPU rev16保留0005呈现信号量和0006附件同步修复；0007限定已识别A840使用既有GMEM/sysmem GPU blit清屏。generic clear对照32/94异常，GPU blit对照及产品默认均94/94正常，实际验证层错误0。构建缓存按源码包、补丁、脚本及编译模式摘要失效，完整重建后真实堆分配恢复。最终Debug1.0.15一次完整quick GPU/窗口回归178.5秒全部断言通过，dataReset=false，原弹窗管理员确认不再频闪。

2026-10-16修订17新增0008，在A8xx静态初始化与分块上下文恢复时显式关闭未使用的整帧GMEM存回模式，诊断因果证据及微信对应关系见[存回模式遗漏定位](../communication/pixels.md#a8xx-gmem存回模式默认值遗漏的因果对照)。完整Mesa制品及ELF检查通过，最终Debug完成一次完整quick公共GPU/窗口回归，62项断言全部通过、192.4秒、dataReset=false；随后独立花屏用例72帧全图正确、GL错误0。上述结论来自修订17实际设备驱动；用户随后确认原公众号花屏已解决，原场景通过来源与Agent独立取证分别记录，详见[产品修复与复验](../communication/fix.md#公共驱动修复与修订17复验)。

### 呈现信号量复用

2026-10-08在OS6.2.0的Qt Material独立用例中，已实际加载官方签名Vulkan验证层1.4.363.0-1，捕获10条VUID-vkQueueSubmit-pSignalSemaphores-00067。Kopper按screen->last_finished将呈现信号量归还共享池，但绘制timeline不保证呈现等待已结束。0005改为每张交换链图像持有独立呈现信号量，复用依赖同图像重新获取后的等待，异步呈现回调结束后才退休资源；退休使用已有未扩展WSI的QueueWaitIdle惯例，其理论限制不能等同呈现fence保证。依据[Khronos复用规则](https://docs.vulkan.org/guide/latest/swapchain_semaphore_reuse.html)。

补丁及制品摘要以manifest为准，干净树两次应用、完整交叉编译与ELF检查通过。最终rev16回归覆盖Vulkan/Turnip与OpenGL/Zink实际版本及L1中心像素、方向、两轮全屏、自然缩放、双顶层/parent/popup/subsurface、正常及强制关闭和单轮开闭。独立材质缩放前后源读回正常，实际映射验证层并安装回调，无呈现信号量或附件清屏同步错误；GPU内部generic clear失效机制与性能差异尚未唯一证明。原应用及硬解边界见[Moonlight弹窗根因及验证](../communication/streaming.md#moonlight-手动添加计算机弹窗闪屏)。完整Debug复验：

```bash
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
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

