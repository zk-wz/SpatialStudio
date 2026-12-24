# 窗口与场景的帧成本

[SpatialStudio 图形链路与多窗口容量：Shared Space / Full Space](README.md)

2026-12-17 · 工作台 1.1 · 源码基线 `0feed348` · PICO OS 6.4.0 工程机。目标是在前台清晰、交互及时、后台可恢复的条件下，多容纳一个有用的窗口。

**先读[本轮复验](results.md#本轮复验)**，再看[首轮优化对照](optimization.md#优化对照)。原始调查的设备状态、行号和候选清单均为优化前记录。首轮基线已撤掉 Portal 悬停实验；本轮单独对比缓冲调度。不同批次的收益不能相加。

## 原始调查结论

| 场景 | 本次最有用的证据 | 第一件值得做的事 |
|---|---|---|
| 大量静止窗口 | 1→8 个同尺寸终端，每多一窗，应用进程组 PSS 平均增加 Shared **41.4 MiB**、Full **43.5 MiB**。静止期间没有新的 Linux 正文提交。 | 分开算常驻像素和每帧工作。不要先改终端刷新率。见[窗口成本](#窗口成本)。 |
| Full 多窗 | 静止 5 窗主线程已运行约七成时间，7 窗约八成半。8 窗时系统仍报 90 FPS，场景循环多次低于 90 次/秒；最小化 3 个可恢复到约 90。 | 先查静止窗口每帧重复计算的命中面、排序、射线与状态发布，不把原因先归给 GPU。见[场景循环](#场景循环)。 |
| Shared 最小化 | 有同伴窗时复现：Surface 已脱离，窗口却被重新报为可见，客户端继续占 CPU；单窗对照正常。 | **优先收敛隐藏判定**。这是有正反例、可以独立修的浪费。见[隐藏与恢复](content.md#隐藏与恢复)。 |
| 动态 Linux / Windows | 两个可见立方体各自仍约 62.5 次提交/秒。实测 Vulkan、D3D11、D3D9 都走 CPU 映射后整面上传；1280×800 一窗约 **244 MiB/s** 逻辑载荷。 | 先减少不必要的活跃像素和更新次数，再研究部分上传或跨端共享。见[内容刷新](content.md#内容刷新)、[Windows](content.md#windows)。 |
| 视频、移动、进入空间 | Full 720p 视频正文输出 2560×1440，暂停后正文不再提交；场景仍在走。空桌面进入 Full 三次耗时 3.72–5.74 秒，慢段并不固定。 | 视频、遮挡、布局、空间切换分开测。见[媒体与特殊窗口](content.md#媒体与特殊窗口)、[切换与回收](optimization.md#切换与回收)。 |

**没有测出一个通用的“最多能开几窗”。** 现有 Wayland 顶层窗口默认上限为 8；这是接纳策略，不是设备跑分，也不是 8 个应用或所有 Host 窗口的总上限。静止终端不等价于浏览器、编辑器或游戏。不要先提高上限，也不要按用户估计的工程机约慢 20% 把结果换算成量产机帧率或可开窗口数。

## 一帧从哪来

先分生产者，再分呈现端。**Shared 与 Full 共享 Linux 合成器，Full 不是把整个 Shared 桌面截图后投进场景。**

```text
Linux 程序 ── 软件绘制 / GL（可经 Zink）/ Vulkan（Turnip → KGSL） ─┐
Windows PE ── QEMU → Wine → DXVK（适用的 D3D）→ Vulkan ──────────┤
                                                                ↓
           Wayland 提交：主面、子面、弹窗、damage、buffer、回调
                   ↓  APK 内 Rust / Smithay
       L0 共享内存 │ L1 线性 dma-buf → CPU 映射 → GLES 上传 │ L2 直接导入¹
                   ↓
       窗口内容 FBO → 翻转、圆角、边缘及遮挡 → EGL → Android Surface
                   ├─ Shared：独立 Planar 容器的 SurfaceView → 系统空间合成
                   └─ Full：SurfaceRenderTexture → VideoMaterial → Stage

Android 自有 UI / 播放器 / 文件 / 贴图（不经过上面的 Wayland 导入）
                   ├─ Shared：Activity 内的 Compose / View / TextureView
                   └─ Full：录制业务层 → RenderNode / HardwareRenderer
                              → SurfaceRenderTexture → Stage
两端最终均由 PICO 空间运行时呈现。¹ 本机未提供可用的 L2 格式。
```

- **生产端**：Arch ARM 由 SRT 承载，应用入口设置 Wayland、Vulkan ICD 和 Zink；实际后端取决于工具包、应用与具体窗口。进程使用 GPU 不代表交给合成器的一定是 dma-buf，硬解也不代表随后不搬像素。[GuestAppLauncher.kt](../../../../SpatialStudio/runtime-supervisor/src/main/kotlin/com/zkwz/spatialstudio/supervisor/GuestAppLauncher.kt) 96–116、[版本清单](../../../../versions/manifest.json)。
- **L0**：`wl_shm` 的 damage 交给 Smithay 导入。局部内容更新已有可能减少上传，**不代表**后面两次绘制也只碰脏区。**L1**：支持的单平面 LINEAR 32 位格式，先等可读写同步，再做 CPU 访问同步、映射、按行距上传和解除映射。常见行距已有直传路径；按 `wl_buffer` 缓存最多 32 个纹理分配，不缓存“这次内容没变”。[tree.rs](../../../../native/crates/host-renderer/src/tree.rs) 44–113、259–405，[linear.rs](../../../../native/crates/host-renderer/src/linear.rs) 204–270、308–403。
- **L2**：本机启动记录显示 KGSL、native fence 可用，但 EGL dma-buf import / modifiers 不可用；`dmabuf_global_ready` 是 v3、L1 4 种、L2 0 种。支持 Vulkan、支持 fence、发布 dma-buf 协议，都不等于能直接采样客体的缓冲。[run.rs](../../../../native/crates/wayland-core/src/run.rs) 79–153。历史上 Vulkan opaque FD 接口调用成功也出现双向像素不对，见[阶段四记录](../../../evidence/baseline/gpu.md) 18–23。不能靠打开开关宣称零拷贝。
- **公共输出**：正常内容帧先完整清空并绘制窗口树到离屏 FBO，再清目标、翻转 blit；有圆角、边缘或遮挡才走对应 shader。换面、弹窗、透明与效果重播都依赖这条路径。纯效果帧可复用已确认的同尺寸、同布局内容，不等价于一次新 Guest 帧。[backend_impl.rs](../../../../native/crates/host-renderer/src/backend_impl.rs) 627–752、777–964，[rounded_blit.frag](../../../../native/crates/host-renderer/src/rounded_blit.frag) 60–119。
- **Shared**：实际注册的 Linux 容器是 `Planar`、`ContentSize`、无材质背景。Compose 管理独立 Activity、透明 SurfaceView、输入与加载层；Surface 通过 JNI 直接给合成器。不是每帧 PixelCopy。首页另有 SpatialView 入口；文件、翻译和贴图也不是等价 Linux 窗。[ContainerRegistrar.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/ContainerRegistrar.kt) 62–76、[CompositorHost.kt](../../../../SpatialStudio/compositor-host/src/main/kotlin/com/zkwz/spatialstudio/compositor/CompositorHost.kt) 596–617。
- **Full**：Linux 生产者直接写模型目标的 Surface；Host 界面才走附件录制与再提交。窗口材质为透明单目内容，位姿、整体透明度通常可单独更新。窗口不写深度，交叠、前景实体、边缘羽化、控件与环境仍可能引入额外片元和合成。**单目纹理不等于只渲染一只眼**。[ModelWindow.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelWindow.kt) 713–746、1547，[ModelHostRaster.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHostRaster.kt) 369–410、465–550。

### 读数不能混用

| 看什么 | 本文指标 | 不能由它推导什么 |
|---|---|---|
| 应用产出 | PE `Present` 成功计数、视频更新回调、Guest 进程 CPU | API 返回不说明画面已到眼前；静态应用不产帧是对的 |
| 内容经过合成器 | `frame_presented` 排除 `effect_only`；L1 另核对 `dmabuf_l1_texture_refresh`。`duration_us` 为进入 `render_tree` 到成功 swap 后的墙钟 | 不包含 Guest 自己之前的绘制，不是 GPU 执行时间；相同像素也可能再次提交 |
| Full 工作台 | `head.frames` 差分是场景循环；`hostFrames` 是该 Host 正文接受的更新；目标数是持有的资源 | 都不是最终显示帧数、双眼 draw call 或 GPU 忙碌率 |
| 系统显示 | `com.pico.spatial.runtime` 的 PxrMetric，包括 FPS、`FrmCpu`、`FrmGpu`、`FrmLate` 和频率 | 这不是工作台专属的 GPU 计时，90 FPS 可伴随内容慢、更旧或场景更新不足 |

90 Hz 每个显示周期约 11.11 ms。生产、合成、运行时可以重叠，不能简单相加各层耗时或 P95。Wayland `wl_output` 报 60 Hz；Focused、Visible 的默认回调间隔都是 16 ms，理想约 62.5 次/秒，Hidden 持有回调。回调是给愿意等它的客户端的许可，并非所有提交的硬限速；超过 600 commits/s 的合并是过载保护，不是正常多窗调度。[config.rs](../../../../native/crates/wayland-core/src/config.rs) 40–62、[handlers.rs](../../../../native/crates/wayland-core/src/handlers.rs) 86–163、862、[state.rs](../../../../native/crates/wayland-core/src/state.rs) 609–635、2480–2564、[窗口模型](../../../../native/crates/window-model/src/lib.rs) 1164。

## 窗口成本

**实测**：每窗独立 `foot` 运行 `/usr/bin/sleep 1300`，正文 1588×976。按 0、1、3、5、8 窗增加；Full 在「无限多轨」内先用自由窗，窗口有重叠，可见是工作台状态，不表示每个像素都在视野内。稳定后采 5.1–6.3 秒，各档没有记录到新 Linux 正文提交。MiB 为二进制单位，静态阶梯是首轮快照，不是多轮均值。

| 空间 / 窗数 | 主进程 PSS | 其中 Graphics | 同 UID 其余进程 | 应用合计 | 空间运行时 PSS，另列 | 主进程 CPU，单核 % | 热级起→止 |
|---|---:|---:|---:|---:|---:|---:|---|
| Shared 0 | 177.3 | 2.9 | 25.3 | 202.6 | 2096.7 | 10.9 | 0→0 |
| Shared 1 | 198.9 | 30.9 | 44.2 | 243.1 | 2219.9 | 10.5 | 0→0 |
| Shared 3 | 267.8 | 66.9 | 65.6 | 333.3 | 2320.9 | 9.1 | 0→0 |
| Shared 5 | 310.8 | 108.3 | 89.1 | 399.9 | 2500.5 | 9.4 | 1→1 |
| Shared 8 | 411.2 | 154.2 | 121.6 | 532.8 | 2533.0 | 8.1 | 0→1 |
| Full 0，已进入 | 284.9 | 69.4 | 25.6 | 310.5 | 1838.7 | 63.5 | 0→0 |
| Full 1 | 313.9 | 70.2 | 127.0 | 440.9 | 1848.6 | 72.5 | 0→0 |
| Full 3 | 378.2 | 117.5 | 153.4 | 531.6 | 1920.9 | 85.6 | 0→0 |
| Full 5 | 441.4 | 169.1 | 179.7 | 621.1 | 1995.5 | 99.0 | 1→1 |
| Full 8 | 526.4 | 247.8 | 219.0 | 745.4 | 2116.3 | 77.0 | 2→2 |

- 主进程加同 UID 其余进程（Guest、运行时助手等），**不再加 Graphics，也不加全局空间运行时**。后者服务整个系统，且 Shared 还有其他系统内容；它的增量值得追踪但不能全记到本应用名下。Shared 0→8 系统 `MemAvailable` 4723→3759 MiB，清窗后 4674；Full 0→8 为 4975→4388。都不是本应用可独占的预算。
- Shared 0→5 增约 197 MiB，0→8 约 330 MiB。Full 0→8 约 435 MiB，其中第一窗后多了一组 `dbus-run-session`、D-Bus、Python、Fcitx5，约 **86 MiB**。关掉 Linux 窗后这组仍在 Full，回 Shared 后消失；这不是每窗成本，也不能断言所有用户都有。用 `(8 窗合计 − 1 窗合计) / 7` 比较后续窗口，减少首次启动干扰。输入法试验应按实际编辑器、输入设置和空闲期处理，保留密码框、组合输入、首次按键及焦点切换语义。[ChineseInputController.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/ChineseInputController.kt) 159–236、[GuestImeSession.kt](../../../../SpatialStudio/runtime-supervisor/src/main/kotlin/com/zkwz/spatialstudio/supervisor/GuestImeSession.kt) 20–40。
- Full 首轮从 0 到 8，Linux 活跃正文 0→8 个、0→12,399,104 像素；Host 目标 8→40 个、2,515,410→3,719,634 像素。此布局每窗另有约 15 万 Host 像素。**一份** 1588×976 RGBA8 为 5.91 MiB，八窗全部已计目标按一份 RGBA8 折算约 61.5 MiB。实际还有 Guest buffer、L1 纹理、FBO、Surface 队列、旧目标和驱动分配；格式、深度、共享与测量归属不同，不可用固定倍数反推显存。
- 首轮 Full 8 窗 CPU 比 5 窗低并非更轻：热级、循环推进速度、JIT 都在变。另取 4 秒线程样本，3/5/8 窗主线程约占单核 60.6% / 75.7% / 58.7%，JIT 线程约 7%–9%。**比较静止 CPU 应看下一组热身后的正反序列**，不是用首轮总 CPU 猜原因。

## 场景循环

**实测**：同一进程热身后再加窗，降温后反向减窗。主线程运行和可运行却没排到 CPU 的时间取自 `schedstat`，百分比是各自在采样时间中的占比；主线程不只做场景。计数端点来自 Debug 状态快照的时间，约 9 秒一档，只看区间速率，不作单帧延迟判断。

| Full 静止可见窗 | 增窗：场景次/秒 | 主线程运行 % | 运行队列等待 % | 主进程 CPU % | 减窗：场景次/秒 | 主线程运行 % |
|---:|---:|---:|---:|---:|---:|---:|
| 0 | 90.0 | 36.2 | 0.7 | 48.3 | — | — |
| 1 | 90.0 | 45.5 | 0.7 | 58.6 | — | — |
| 3 | 89.9 | 56.1 | 4.0 | 70.5 | 89.8 | 56.6 |
| 5 | 89.9 | 70.0 | 2.1 | 85.6 | 89.7 | 71.3 |
| 6 | 89.6 | 78.2 | 1.4 | 94.4 | 89.4 | 78.5 |
| 7 | 89.1 | 86.1 | 1.5 | 103.2 | 89.8 | 84.5 |
| 8 | 82.4 | 81.2 | 1.3 | 98.6 | 86.0 | 90.1 |

增窗 8 的计数为 727 / 8.824 秒（热级 1），反向 773 / 8.988 秒（热级 0）。较早三次 8 窗为 **62.1、52.5、77.1**，热级读数均为 0，恢复后的调度租约数也不完全相同。不能只挑最好或最差一次，也没有证明 8 是固定性能断崖。七窗的 86.1% / 89.1 次约等于每次推进期间主线程累计运行 **9.7 ms**，这是运行时间均摊，不是 `tick` 函数自耗时。可运行队列等待不高也不能排除阻塞、频率变化、帧信号或 GC。

**干预**：仍开着 8 窗，最小化 3 个，两次得到 89.7、89.6 次/秒，主线程 71.9%、71.2%；另一次只开 5 窗为 89.8、69.5%。这时可见 5、保温 2、停放 1，Linux 活跃正文仍有 7 个（10,849,216 像素），命中对象从 49 降为 33。恢复后原窗口可交互。**减轻活跃场景工作先于完全回收内存**：其中一次主进程 Graphics 仍为 235.5 MiB，不能把最小化当关闭。

### 为什么先看 Full 主线程

[ImmersiveWorkspace.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ImmersiveWorkspace.kt) 285–296 通过 `withFrameNanos` 驱动；[ImmersiveScene.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ImmersiveScene.kt) 3287–3410 在满足挂接和当前 presenter 条件后更新调度、桌面、输入、各窗、层序、命中、绘制叶、反馈与遮挡。无 Guest 新图不等于没有这些工作。首轮 0 / 1 / 3 / 5 / 8 窗，`hitOwners` 为 1 / 7 / 19 / 31 / 49；8 窗的 hit、occlusion、draw 租约各 40，`frameGpuLeaves=8`。这些是管理对象，不是每帧新建数。

按优先级验证以下**源码候选**。先用现有 `ss.stage.tick`、`ss.hit.tick`、主线程切片和分配量拆分，没占比就降级，不先写一套新调度器。

1. **命中面缓存放到采样之前。** [ModelHitPlanes.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelHitPlanes.kt) 322–405 在签名命中前仍对可见面做三次世界坐标转换、构造平面、写轮廓和签名；眼位已有 4 mm 分桶、边界排除与三角池。分开几何版本与视点版本，复用不变面和射线范围。父变换、层序、遮挡、形状、焦点、显隐、恢复必须失效；布局晚更新时的补算不能直接删。固定视点与连续转头各测，比较命中正确性和 P95。
2. **稳定层序不重复构造。** `ImmersiveScene.kt` 212–257、1660–1678 和 [ModelWindowStack.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ModelWindowStack.kt) 22–73：已缓存部分优先级，但仍有桌面成员复制、查投射资格、排序和托管列表重组。同次激活可复用前景计算，按拓扑和常驻资格变化更新。锁定可见窗数只增加停放窗，若耗时不变，不为冷窗加缓存。保留置顶迟滞、切层中点输入切换与运动时顺序。
3. **同一射线不要算两遍。** `ImmersiveScene.kt` 3389–3390、4147–4199 与 `ModelUiInput.kt` 908–913：普通眼手悬停条件下同一射线有重复查询；鼠标路径有最终不用的手部近距结果。可共享同帧同几何版本的初次命中，保留导航卡片精判、左右手柄独立射线和事件时序。不要合并按下/抬起，不能用固定 FOV 的这次数字代表实际拖动延迟。
4. **空场有固定开销。** 两次再进空 Full 仍约 90 次/秒，主线程运行 33.5%、35.5%。分别测无动作、只有头动、悬停、拖动、桌面动画；让未变化的子系统跳过工作，而非停掉整个头跟踪、输入和呈现循环。自动运动已有脏位、暂停普通碰撞及遮挡的逻辑，直接拖动不一定暂停。见 [ShellFrameScheduler.kt](../../../../SpatialStudio/spatial-window-host/src/main/kotlin/com/zkwz/spatialstudio/windowhost/immersive/ShellFrameScheduler.kt) 90–104、398–464。

---

[下一节：隐藏、刷新、Windows 与媒体](content.md)
