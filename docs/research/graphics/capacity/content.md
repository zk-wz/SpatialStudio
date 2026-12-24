# 隐藏、刷新、Windows 与媒体

[SpatialStudio 图形链路与多窗口容量：Shared Space / Full Space](README.md)

## 隐藏与恢复

### Shared：可复现的状态倒退

同一个 640×625 Wayland `vkcube` 工作负载，比较有无其他窗口。检查真正的 `surface_detached`、原生可见档、Activity 生命周期、同一客户端 PID 的 CPU 和恢复后的新内容，而不是只看最小化请求返回成功。

| 条件 | 实际状态 | 观察秒数 | 正文提交数 | 该客户端 CPU，单核 % |
|---|---|---:|---:|---:|
| Shared 单窗，先显示 | 2，Surface 有效 | 4.127 | 258 | 2.18 |
| 单窗最小化 | 0，CREATED，无 Surface | 8.093 | 0 | 0.00 |
| 同窗恢复 | 2，有效 | 4.113 | 257 | 1.95 |
| 另有 4 个静止终端，最小化后仍亮屏 | 1，CREATED，无 Surface | 5.141 | 0 | 1.75 |
| 保持上行状态，息屏 | 1，无 Surface | 5.270 | 0 | 2.65 |
| 再唤醒，仍不恢复它 | 1，无 Surface | 5.140 | 0 | 1.75 |
| 只关掉那 4 个终端 | 1，无 Surface | 5.085 | 0 | 1.96 |
| 最后恢复同一窗口 | 2，有效 | 5.117 | 319 | 2.15 |

另一轮 4+1 最小化也得到 0 次提交、客户端约 2.3%。关键顺序以原生 `surface_detached` 为零点：**−4 ms 收到 0，0 ms 分离，+78 ms 又收到 1**。应用日志同时记录 `pico_container_state`：`CREATED`、`focused=false`、`onstage=false`、`sighted=true`、`tier=1`。直到恢复前没有新的 Surface。发生在本次息屏**之前**；单窗没有这次回跳。不是“所有最小化都失效”，也不能说后台仍在上屏或证明每秒还画了多少张新图。

**机制与修复边界**：[LinuxContainerActivity.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/LinuxContainerActivity.kt) 178–225、648–695 在暂停时可报 0，随后容器回调只凭 `isSighted` 又能报 1。`CompositorHost.kt` 707–711、820–823 将 Surface 和可见性分开转交；`state.rs` 609–635、2336–2369、2480–2487 的回调许可看可见档、映射和待处理导入，不以有效输出面为唯一条件。故无 swap 仍有机会继续唤醒客户端。CPU 现象已测；精确回调次数和 GPU 浪费未测。

**建议第一项实验**：在现有端点统一算实际发送档位，让已确认停用且无输出的旧端点不能被迟到的 sighted 覆盖；恢复时重新采样并发最新有效状态。区分首次等 Surface、短暂重绑、空间切换、内置键盘保焦、调试强制档和真正最小化；不能把所有 `!onstage` 或 `!hasFocus` 都停掉。按端点代次去重实际 JNI 调用而非只去重日志。重复上表，验回调、客户端 CPU 回到底噪，恢复同 PID、首帧与输入正常，再测弹窗、IME、跨空间交接和音频。不要冻结整个 Guest 进程。

### Full：保温、停放和相邻轨道不是一件事

- 4 终端 + 1 立方体，显示时 389 / 6.221 秒，主进程 102.25%、立方体 1.9%；最小化后 5.213 秒正文 0、立方体 0%、主进程 78.69%，仍持有 5 个 Linux 目标。`rootEnabled=false` 后可恢复。**可停止生产但保留恢复成本**。[ShellResidency.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ShellResidency.kt) 47–81 将普通隐藏暖窗限制为两个，受保护项另算。
- 三窗加入托管轨道后，从每窗 1588×976 变化到 1566×1231，总正文 4,649,664→5,783,238 像素（+24.4%）。切到相邻空轨，三个仍是可见、可交互；场景 89.9→89.8 次/秒，主线程 57.2%→56.9%。移出托管可回原尺寸。
- 再用终端 + 立方体，立方体源 1253×985、输出 1566×1231，刷新一次 4,936,820 B。当前轨 323 / 5.174 秒，邻轨 324 / 5.173 秒，合成 P95 4.94 / 4.97 ms，逻辑上传均约 **294 MiB/s**。实景图也看得到邻轨立方体。这与 [ShellTilingLayout.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ShellTilingLayout.kt) 591–605 的投影规则一致，**不是后台泄漏**。
- 候选：优先回收真正不可见且无保护的大目标。先看像素总量和恢复延迟，再决定是否用面积/内存压力补充数量限制。`ModelWindow.kt` 775、1210、1269–1272 的旧目标按本窗帧号退役，若换目标后立即最小化可能等不到后两帧。构造“改尺寸即最小化”观察 `awaitingRetirement.pixels`，非零滞留才考虑借 Stage 帧清退，并保护截图引用。本次稳态没有积压。焦点冻结帧另有 96 MiB 预算、缩略缓存 32 MiB，不是每窗预分配，见 `ShellFrozenFrames.kt` 186–205、343。

## 内容刷新

### L0：局部文字与整面变化

3 个静止终端 + 1 个同尺寸活动终端，单调时钟约 30 Hz。局部只在左上改三位字符；整面交替改背景色并清屏、写字符。均为 `L0`。下表合成是成功内容提交 `duration_us`，P95 用最近秩，单位 ms；CPU 为各自采样区间单核百分比。

| 模式 | 次数 / 秒数 | 合成 P50 / P95 | swap P95 | 主进程 / 活动终端 CPU % |
|---|---|---:|---:|---:|
| Shared 局部 | 154 / 5.136 | 1.73 / 2.15 | 0.31 | 14.6 / 1.6 |
| Shared 整面 | 154 / 5.135 | 4.90 / 5.63 | 0.25 | 26.3 / 10.3 |
| Full 局部 | 156 / 5.208 | 2.30 / 2.73 | 0.35 | 86.7 / 2.1 |
| Full 整面 | 157 / 5.247 | 5.79 / 7.08 | 0.87 | 99.4 / 10.5 |

两端都接近 30，成本却差很多。单看 FPS 会漏掉剩余容量的损失。Guest 端清屏本身也变贵；不能将差值全算给纹理上传或 SDK。优先让内容生产者保留有效 damage，随后才试窗口树和输出面的局部绘制。

### L1：分辨率与两段缩放

同样保留 3 个静止终端，运行 `vkcube --wsi wayland`。小：源 640×625，输出 800×781；大：源 1280×800，输出 1600×1000。分别先小后大，再大后小。每档约 5.1–5.3 秒，约 62.5 次/秒。合成、纹理调用、成功帧内的等 fence 时间均为 ms，纹理调用耗时不是 GPU 定时器。

| 顺序 | 正文提交 | 合成 P50 / P95 | L1 纹理 P50 / P95 | L1 fence P95 |
|---|---:|---:|---:|---:|
| Shared 小 | 323 | 2.13 / 3.14 | 0.70 / 1.16 | 0.14 |
| Shared 大 | 321 | 2.85 / 4.35 | 1.40 / 2.02 | 0.89 |
| Shared 反向大 | 321 | 2.73 / 4.12 | 1.30 / 2.15 | 0.10 |
| Shared 反向小 | 321 | 1.78 / 2.53 | 0.55 / 1.04 | 0.25 |
| Full 小 | 326 | 2.51 / 3.33 | 0.57 / 0.98 | 0.11 |
| Full 大 | 326 | 3.35 / 4.53 | 1.34 / 2.04 | 0.09 |
| Full 反向大 | 326 | 3.42 / 4.31 | 1.35 / 1.91 | 0.10 |
| Full 反向小 | 328 | 2.63 / 3.98 | 0.60 / 1.37 | 0.13 |

`cpu_mmap`、`full_buffer`，原因 `buffer_damage_history_unavailable`。稳定帧 `l1_allocations=0` 仍有刷新。小/大每次 1,600,000 / 4,096,000 B，按 `宽 × 高 × 4 × 62.5 / 2²⁰` 为 **95.4 / 244.1 MiB/s**。这是纹理逻辑载荷，不是测得的总线带宽；不包含另一次读、FBO、合成、压缩或回写。Full 正向大窗按时间截到 325 条刷新、326 条成功提交，边界事件不硬配对。Shared 正向大窗热级 1→2，且有一次超时；反序仍有面积效应。

**可操作的分解**：Full 正序小→大，成功 `render_tree` 墙钟合计从约 162→219 ms/秒，其中纹理调用约 39→88 ms/秒；反序大→小为 218→179、88→44。上传随分辨率变化的量级值得优先处理；不能把这些时间全当可省 CPU。源面积和目标面积本次一起变化，下个实验应固定其一，分别改 Guest 像素预算与 Surface 尺寸。

### 两个同时活动的窗口

共 5 窗，一个活动窗时 4 个静止终端，两个时 3 个静止终端。活动窗均用小立方体。累计墙钟 = 同一时间窗内成功内容帧 `duration_us` 之和 / 采样时长，包含等待，不含失败和其他事件。

| 场景 | 每个活动窗提交数 / 同一秒数 | 主进程 CPU % | 合成累计 ms/秒 | 各窗提交间隔 P95 | 超时记录 |
|---|---|---:|---:|---:|---:|
| Shared 1 动 | 385 / 6.158 | 22.1 | 136 | 17 ms | 6 |
| Shared 2 动 | 386、386 / 6.186 | 33.0 | 225 | 19 ms | 2 |
| Full 1 动 | 389 / 6.221 | 102.3 | 156 | 17 ms | 0 |
| Full 2 动 | 390、390 / 6.234 | 115.3 | 286 | 19 ms | 0 |

一个有焦点、另一个可见未聚焦，两者并未自动分到一半刷新。两个窗口会同时消耗预算。Shared 单动样本还出现 7 个超过 25 ms 的提交间隔。超时记录是 `dmabuf_l1_frame_dropped` 的 `timeout / target_previous_frame`，不是最终显示丢帧数；对应 deferred 不再累加。短样本也不支持“两窗比一窗更少超时”的结论。

### 公共合成器：值得动哪里

1. **像素预算先于换后端。** 按实际可见角宽、文本可读性、焦点、交互和内容类型调整，优先减真正闲置的源或无收益的二次放大。先测固定物理尺寸、相同字体与同一输入点的 A/B；有迟滞、最低清晰度和快速恢复。不能用统一降清晰度挤出容量。过往 [Zotero PDF 样本](../../../evidence/office/readers.md#zotero-pdf滚动性能诊断) 中，2059×1350→1159×730，Renderer CPU 中位 76.29→22.52 ms，说明有些工作主要发生在 Guest；这不是本轮所有窗口的缩放预测。
2. **按真实可见性调度，不仅按焦点。** 后台首先保证真正 Hidden。持续可见但非交互的低动态内容，才试降低许可频度或同一显示周期只提交最新完成态。视频、游戏、滚动、拖动、输入回显、弹窗与屏幕共享分别验证；音频和任务继续。对不等回调的客户端另计 commit 和实际 render，不能粗暴丢 `wl_buffer.release`、configure、frame callback 或跨代首帧。检查嵌入子面的档位与根面是否一致。
3. **把同步长尾从同一事件循环隔离。** 普通提交可立即绘制，输入、Wayland 和维护定时器也在该循环。`sync_file` 导出失败时还有直接 poll，[sync_wait.rs](../../../../native/crates/host-renderer/src/sync_wait.rs) 7 的 5 ms 是一次等待预算，不是整帧保证；`previous_sync_us` 从函数入口算到前帧 Host 等待返回，也不是纯 GPU 时间。先用慢窗 + 正常窗测另窗 P99、输入排队和同一 tick 重试。超时集中才试就绪事件驱动重试、按根窗合并和公平轮转，保留旧图、失败恢复与缓冲所有权，不能直接删 fence。见 `state.rs` 1329–1346、2516–2542 及 [过去重复旧图的反例](../../../evidence/games/osu.md#osu-低帧率测量与l1延期候选)。
4. **L1 局部上传有前提。** 只在 damage 可靠、局部更新占比高时做；按每个轮转 buffer/纹理槽记录上次有效内容版本并合并漏掉的脏区。首次、未知历史、尺寸或格式改变、大脏区回退整面。不能把上次用的另一块 buffer 当成本槽底图。全屏动画收益很小；这次数据先支持减少像素，不支持盲做脏矩形。另按命中、销毁和驻留字节判断 32 槽缓存是否要按面积约束；缓存映射也须证明 mmap 占比并保留 DMA 同步。
5. **FBO 与 EGL 分开试。** 只有在保留内容有效时才局部更新窗口树；弹窗移走、子面移动、新旧边界、透明孔洞、缩放翻转和效果扩张区都要补脏。最终输出还需确认 buffer age、swap damage 支持及失效回退。对单个不透明、无子面、无效果的窗口，可单独衡量少一次离屏的收益，但要保住截图、重绑、圆角与首次遮挡所需底图；避免引入长期双路径维护成本。
6. **长期才看跨端共享。** 先用极小样本验证客体与 Android 都能导入、采样并在双向同步下复用同一分配，再评估 AHardwareBuffer 或共同支持的外部内存。验证实际像素、通道、行距、方向、预乘 alpha、裁切、resize、提前关闭与多帧复用；任何一端不成立就继续用 L1。成功也只是少一次输入搬运，不消灭桌面合成、空间材质与显示成本。

## Windows

**实测而非从 Linux 类推**：同一 Full、无其他业务窗，使用已有 `spatial-wine`，测试专用私有 HOME 和前缀，排除前缀初始化。两个程序各为 640×625 无边框窗口、两个 backbuffer，循环变色清屏和 `Present(1)`，正常退出。D3D9 32 位显式选择 `--dxvk-d3d9-32`，不能推广成所有 D3D9 程序的默认配置。没有测真实游戏、着色器编译压力、资源加载或复杂绘制。

| 探针 | 程序成功 Present / 秒数 | L1 成功提交 / 秒数 | 合成 P50 / P95，ms | 纹理 P50 / P95，ms | QEMU 组 CPU / PSS |
|---|---|---|---:|---:|---:|
| x64 D3D11 | 511 / 8.176 | 515 / 8.233 | 2.45 / 3.35 | 0.42 / 0.64 | 25.6% / 290.5 MiB |
| x86 D3D9 | 480 / 7.681 | 515 / 8.240 | 2.70 / 3.65 | 0.61 / 0.97 | 26.9% / 300.2 MiB |

程序约半秒一次计数，只取落在观察区间内的两个端点，分母不同不能把次数之差当掉帧。两组各 10 个 `qemu-x86_64` 进程，含 Wine 服务，不是每个新增窗口都要再付整个进程组。两路均有 515 次整面刷新，共 **824,000,000 B/路**，稳定段无新纹理分配或延迟提交，输出 800×781。D3D9 暴露的 AMD 名称是适配器报告，不能据此认定物理 GPU 变了。

**对 FEX / Proton 的含义**：本机是 QEMU 11.1.4、Wine 11.23 WoW64、DXVK 3.2.1、Wine 私有 Turnip 26.3.2。历史被挡住的是特定 Proton/umu 容器的 namespace 前提，不是 FEX 已实测失败。更换 CPU 翻译、尝试 ARM64EC 或原生图形桥，可能减少指令翻译、驱动调用和调度开销，间接让 GPU 吃满；不会自动移除上表的 L1 上传、FBO、Full 主循环或系统合成。**不能从轻负载已经跑到回调节奏推断 FEX 无用，也不能保证换完会更快。** 见 [Windows 运行链与历史](../../runtime/wine-windows-compatibility.md) 3–20 和 [启动入口](../../../../SpatialStudio/app/src/main/assets/guest-bin/spatial-wine) 196–230。

后续同一前缀快照、同 DLL 与驱动、同呈现模式和像素，分 CPU 密集、GPU 密集、启动冷缓存、稳定场景四段，记录游戏内帧时间、Present 间隔、QEMU/替代组 CPU 与 PSS、实际提交和热状态。若生产端已慢，先分翻译、游戏逻辑、管线编译与驱动；若生产端快但新内容慢，先看 fence、上传与合成。再测多程序并发的服务复用与退出，不能为了少起进程强行合并用户前缀。

## 媒体与特殊窗口

### 内置播放器

私有目录同一段 55 秒无声 H.264 测试图，1280×720、30 fps。Debug 记录 `LIBMPV_ANDROID`，同时看到本进程的 `c2.qti.avc.decoder`，Shared 指标为 MediaCodec；关闭后不再占该解码器。**这不是 Release 的播放基线。** [media-bridge 构建配置](../../../../SpatialStudio/media-bridge/build.gradle.kts) 12–19、[HostMediaControllerFactory.kt](../../../../SpatialStudio/media-bridge/src/main/kotlin/com/zkwz/spatialstudio/media/HostMediaControllerFactory.kt) 65–80：当前 Release 走框架 MediaPlayer，真实解码器由系统选择；Debug 优先 libmpv，允许回退。

| 操作 | Shared 主进程 CPU % | Full 主进程 CPU % | Full 正文更新 / 区间 | 同期 Full 场景次/秒 |
|---|---:|---:|---:|---:|
| 播放 | 24.1 | 75.9 | 449 / 14.948 秒 | 89.7 |
| 暂停 | 9.6 | 60.9 | 0 / 13.732 秒 | 89.9 |
| 恢复 | 27.5 | 77.1 | 423 / 14.112 秒 | 89.9 |

CPU 是各状态中的短子区间，Shared 热级 2，Full 热级 0，不能横减得出模式固有差价。Shared 初段 264 次 TextureView 更新 / 8.767 秒，恢复后的连续 10 秒增加 300 次，释放时 `droppedFrames`、`decoderDrops` 为 0。播放器统计不是最终显示丢帧统计。Full 正文约 30→0→30，暂停没有按 90 Hz 无意义重画正文。其逻辑尺寸 2880×1620，实际正文目标 2560×1440，像素数为源的 **4 倍**；这是输出目标，不是每帧必经 CPU 拷贝 14 MiB 的证据。

- 两端都经 `MediaPlayerContent.kt` 的 TextureView。Shared 在尺寸变化时调整缓冲；Full 视频更新请求所属 Host raster，已有请求合流与无遮罩根复用。先看 `ss.host.source` 在视频变化时的占比，按视频和 View 尺寸去重 Matrix；再试仅视频更新时复用已录制层，或使视频采样尺寸与高清控件分开。验证新像素、字幕/控件、裁切、遮挡、截图和 resize 首帧。若录制成本很低，不拆层。[HostedModelContent.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/HostedModelContent.kt) 40、112。
- **Guest 视频是另一条路径。** [HostCodecBroker.kt](../../../../SpatialStudio/codec-bridge/src/main/kotlin/com/zkwz/spatialstudio/codec/HostCodecBroker.kt) 105–167 可无 Surface 硬解，JNI 根据裁切和行距打包三平面 I420，再经 socket 返回。1080p60 单向纯像素理论为 `1920×1080×1.5×60`，约 187 MB/s（178 MiB/s），之后可能还要转换、合成和 Wayland 上传。已有数组复用和连续/NEON 复制；先测解码槽等待、发送背压、A/V 同步，试在打包完成后、阻塞发送前归还输出槽，复用输入包。不要把“已硬解”当作零拷贝。
- [Chromium 适配](../../../../AppCenterServer/apps/chromium/patches/payload/media/renderers/spatial_video_decoder.cc) 157–214 已池化 I420，但有 5 ms 轮询；[Moonlight 补丁](../../../../AppCenterServer/apps/moonlight/patches/0001-ffmpeg-spatial-mediacodec.patch) 216–224 另有图像复制。V4L2 的 I420→NV12 只算在使用该适配器的程序上。按应用查真实协商、解码、后续合成与窗口路径；历史上 [Tabby](../../../evidence/development/tabby.md#tabby普通启动失败的分层诊断) 和 [Chromium](../../../evidence/browsers/frames.md#chromium-r9剩余帧率与延迟分析) 已说明 ANGLE、硬解与最终 L0 可以并存。不应全局强开同一组 Chromium/Electron 参数。
- **截图、翻译与贴图按事件算。** [WindowScreenshot.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/WindowScreenshot.kt) 169–190、324–376、428–495 的 PixelCopy、Shared 视频补图不是常驻每帧工作。Full 贴图可复用 Shared 的异步加载；复制/保存同一 PNG 先判断是否允许直接复用原文件，保留大小限制、取消和独立文件生命周期。不要为罕见操作长期缓存大 Bitmap。

---

[上一节：窗口与场景的帧成本](cost.md) · [下一节：空间切换与优化对照](optimization.md)
