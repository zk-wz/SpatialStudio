# SpatialStudio 生产力性能优化路线图

[性能与资源](README.md)

> 2026-12-19 · 以工作台 1.1.1 为规划起点。本文定义优化顺序和建议验收标准，不代表量产机已达标。任务状态由 [性能与共存](../../work/performance.md) 和[逐款应用审核](../../work/apps/README.md)维护。

**目标是戴着头显完成一次创作，而不只是打开五个窗口。** 对标 [Surface Pro 6](https://support.microsoft.com/en-us/surface/models/surface-pro-6-specs-and-features)（i5-8250U、8 GB、UHD 620）上的实际体验：一边查文档、写代码、听音乐、收消息，一边运行 Blender 插件生成树木，反复修改、预览、保存。简单操作必须流畅；复杂工程可以慢，最终渲染可以等，但不能丢进度或拖垮整个桌面。

**优先做原生 ARM64 应用。** 现有 [SRT](../../design/platform/runtime/identity.md#产品路线) 不需要为它们做 CPU 指令转译。先用 FilmCraft 复现已知卡顿，用 EffectCraft 验证动效和多开；Blender 单独解决 GPU 稳定性，不阻塞前两项。没有同工程、同操作的跨设备数据前，Surface 是体验参照，不是已证明的性能下限。

## 先把验收任务固定下来

以下是两种空间分别要达到的目标。一次只运行一款主创作应用，另外四款保持可用，不要求三款创作软件同时满载。

| 场景 | 固定操作 | 通过标准与进阶目标 |
|---|---|---|
| 五应用共存 | 主创作应用 + VS Code 工程和终端 + Firefox 文档 + 音乐播放 + 聊天。轮换焦点、输入中文、滚动、缩放、最小化再恢复 | 切回不重启、不丢输入或未保存内容；音乐连续、消息可达，正在编译或导出的任务继续推进。不能靠冻结后台换前台帧率 |
| FilmCraft 基础剪辑 | 1080p、30 fps；先用静态图片加位移动画和转场，再加入视频、字幕、音频 | 简单时间线至少半分辨率实时播放，争取全分辨率；不能依赖 1/8。预览音画同步，导出结果正确 |
| EffectCraft 动效 | 1080p、30 fps、5～10 层；文字与图形做位置、缩放、旋转、透明度关键帧，再叠加遮罩和基础模糊 | 拖动与改参数及时反馈；简单动画争取全分辨率实时，中等动画半分辨率实时。首播、缓存后循环、改一帧后重播分别计数 |
| Blender 树木插件开发 | 在 VS Code 改参数和代码，运行插件生成树木；旋转视图、选择枝条、编辑、撤销、保存重开，输出一张简单渲染图 | 先验实体建模。按 10 万、50 万、100 万三角形逐级加压，基础档目标 60 fps、中档稳定 30 fps 以上，最高档记录可用边界。相同面数分别测单网格和大量独立对象，生成耗时与视口帧率分开报 |
| 持续工作 | 在 Shared Space 和 Full Space 各持续使用至少 1 小时，覆盖窗口交叠、切换空间、休眠唤醒和关窗回收 | 比较开始与热稳态的交互、音频和导出；同一静置点的内存、文件描述符和图形目标不持续增长，窗口可恢复，无意外退出或系统级 GPU 恢复 |

实时播放看时间线上**按时显示的新帧**和丢帧，不把重复显示旧画面算作达标。原始预览与预渲染、首次打开与缓存命中分开报告。记录实际预览像素、预览倍率和外窗尺寸；不能通过模糊正文、降字号或跳过特效取得更好的数字。

## 从哪里开始

### 1. 先判断一帧慢在哪里

量产机上先固定同一工程、同一段时间线和外窗大小，分别测单应用和五应用。每次只改一个变量：

| 对照 | 观察结果 | 下一步 |
|---|---|---|
| FilmCraft 预览从 1/8、1/4 到 1/2、全分辨率，外窗不动 | 应用内部掉帧或渲染耗时随预览像素上升 | 查合成器、特效、CPU 回退和纹理上传；再用简单叠化替换原转场做对照 |
| 固定实际预览像素和效果，只改变 Linux 窗口渲染尺寸 | 应用内部按时出帧，但工作台新内容帧距、上传或等待变差 | 查 Wayland 缓冲导入、合成与呈现。只改变[空间放大镜倍率](../../design/desktop/APP-WINDOW-RESIZE.md#应用窗口显示缩放档位)不等于改变源像素 |
| 同一前台操作，依次加入静止、播放中、完全隐藏的窗口 | 仅多开时变差 | 对齐后台提交、CPU 调度、内存回收和换页，区分活跃计算与驻留成本 |
| 同一窗口负载分别进入 Shared 和 Full | 客户端出帧接近，只有 Full 交互变慢 | 沿[现有帧时间与回收计划](performance/README.md)查场景、命中、遮罩和主线程；不直接归因于 Linux |

**FilmCraft 的起点是用户实测**：几张图片加动画、转场，1/4 掉帧，1/8 才稳定。若两档实际生效，后者的目标像素只有前者的四分之一，不代表整个窗口开销也降了四倍。上游 v0.21.1 的[监看器](https://github.com/storytold/filmcraft/blob/v0.21.1/crates/ui-egui/src/panels/monitor.rs#L59-L81)在部分显示模式下不用 GPU 合成，[复杂转场](https://github.com/storytold/filmcraft/blob/v0.21.1/crates/render/src/plan.rs#L307-L389)还可能让整帧回到 CPU。先核对安装版本和实际后端，再看 [`perf.stats`](https://github.com/storytold/filmcraft/blob/v0.21.1/crates/ui-egui/src/perf.rs) 的显示、丢帧、渲染耗时与上传量。尚无掉帧时刻的同步采样，不能认定是内存不足或某个转场造成。

### 2. 给创作应用和桌面留出共同的内存余量

量产机退出工作台后，系统物理内存约 15.04 GiB，`MemAvailable` 约 4.03 GiB；该时点工作台 UID 的匿名驻留、共享内存和交换占用均为零。另一次 FilmCraft 在前台时，系统可用约 2.15 GiB，该 UID 交换占用为零。**4.03 GiB 是整机当时无需进一步换页即可分配的估算，不是 Guest 配额，也不能和 Android 的可释放内存相加。** 单次退出读数不能证明长期无泄漏。

Guest 与 Android 共用内核，系统 ZRAM 已用约 1.27 GiB 物理内存承载约 4.61 GiB 交换数据。不开第二层 ZRAM，不改写整机内存读数。关注换入换出和直接回收是否与卡顿同时发生，不能用交换区容量代替活跃工作集。

**先用 EffectCraft 已有设置做对照。** [v0.26.0](https://github.com/storytold/effectcraft/releases/tag/v0.26.0) 提供 Linux ARM64 包。[静态图层可复用](https://github.com/storytold/effectcraft/blob/v0.26.0/docs/architecture.md#L232-L248)，但窗口使用 GPU 不代表合成也使用 GPU。先在[系统兼容性报告](https://github.com/storytold/effectcraft/blob/v0.26.0/docs/user/troubleshooting/gpu-not-used.md)分别核对 `Window graphics` 和 `GPU`。

若读到 15.04 GiB 总内存，按[默认预留 6 GiB](https://github.com/storytold/effectcraft/blob/v0.26.0/crates/engine/src/settings/prefs/sections.rs#L212-L219)和[剩余量的 80%](https://github.com/storytold/effectcraft/blob/v0.26.0/crates/engine/src/settings/prefs/queries.rs#L43-L65)，共享缓存预算约 7.23 GiB。默认低内存策略在[可用量低于约 1.50 GiB](https://github.com/storytold/effectcraft/blob/v0.26.0/crates/engine/src/system/sysinfo.rs#L24-L40)时减半，桌面端[约每 30 秒检查一次](https://github.com/storytold/effectcraft/blob/v0.26.0/crates/ui-egui/src/prefs_live.rs#L180-L199)。这不是预分配量，也不是进程总内存上限。

在 `Memory & CPU → RAM Reserved for Other Applications` 比较默认值与预留 12、13 GiB（正常预算约 2.43、1.63 GiB）。同时看缓存命中、重算、首播、切回和其他应用存活。若减小预算反而造成反复重算，保留原配置。**这些是实验档位，不是全局默认值。**

### 3. 优先改所有应用都能受益的路径

- **窗口驻留**：沿用[现有可见性和保护规则](../../design/desktop/shell/lifecycle.md#residency)。最小化已停止宿主绘制；只在有压力证据时，按实际字节与恢复成本回收真正不可见、无引用的旧目标和可重建缓存。邻轨可见窗、输入法、弹窗、拖放、音频及后台任务不能误停。
- **图形传输**：先量源像素、有效变化区、上传字节和同步等待。当前 L1 仍可能映射并上传缓冲；[既有跨端导入探测](../../research/graphics/capacity/optimization.md#为什么保留部分路径)没有找到可用的直接共享组合。先消除重复工作；跨端共享须在目标驱动证明格式、同步、释放和重绑都正确，再与 PICO 推进。不能为追求零拷贝删掉同步保护。
- **应用与平台分工**：应用自身合成慢，先用公开设置或向上游提交可复现工程；工作台上传、调度或资源回收慢，修公共路径。保留 SRT，不为单个程序加特判。FEX 与 Windows 兼容性另行规划，不是这批 ARM64 负载的前置条件。

按[空间图形系统](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)分开验证 Guest 到宿主的交接和后续合成。先用非对称、含行尾填充的图案检验同一块线性内存能否通过 GLES 读取，再比较窗口轮转、重用和关闭。分别报告直接采样、GPU 复制和 CPU 上传；像素或释放时序不同的候选不进入产品。即使不能消除上传，也要核查未改变的面、等待、每帧映射和合成中的重复工作。用同固件、同分辨率的连续绘制、静态伴随窗与真实游戏比较帧距、调用耗时和 CPU，不以场景刷新率代替应用帧率。

按[窗口传输边界](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)复用每个表面的近期伤区，只记录成功完成同步的上传；以三个循环缓冲、跳帧、空伤区、跨表面复用及带行尾填充的宽度核对像素与上传面积。整帧变化的游戏另测映射、驱动提交与端到端帧距，不能把小区域的收益外推到游戏。

对[整帧线性缓冲](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)先测 dma-buf 图像导入，再测 Vulkan 缓冲导入、GPU 复制和原生同步文件。用 RGBA 与 BGRA、奇数宽高、实际 1920×1080 无额外尾部空间的分配逐像素对照。整合时复用现有缓冲槽和 EGL 上下文，核对复制与采样两个方向的同步、合成延期、窗口关闭与切换。分别记录 CPU 触及的像素字节、GPU 复制量、帧距和窗口渲染耗时；不可将 GPU 复制标成零拷贝。

#### Linux 图像交接

依照[空间图形系统](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)和[跨层交接与回收](../../design/ARCHITECTURE.md#跨层交接与回收)，以当前 Rust 的线性缓冲复制、GLES 合成和窗口退役为基线。沿用同一套 Turnip、Android 驱动和 Smithay，不切换驱动。先在同机离屏区分接口支持、真实像素可见与同步完成，再将有收益的路径放回实际窗口验证。

1. 优先验证 [Android 硬件缓冲](https://developer.android.com/ndk/reference/group/a-hardware-buffer)反向分配：核对 [Vulkan 外部句柄兼容与再导出](https://docs.vulkan.org/refpages/latest/refpages/source/VkExternalMemoryProperties.html)、Turnip 可写布局、实际行距和消费者归还。共享句柄本身不算成功；私有描述符顺序不能作为交付依据。
2. 对照[线性 dma-buf](https://docs.vulkan.org/refpages/latest/refpages/source/VK_EXT_external_memory_dma_buf.html)在合成着色器直接取样。实测存储缓冲兼容、有效末行、缩放过滤与透明通道。写回独立的中间图像再按原路径绘制仍算一次复制。
3. 在相同尺寸、内容和输出下交替测量。区分 GPU 完成、CPU 提交、实际窗口回执与帧间隔，单列额外分配、同步和失败。只交付像素、复用和关闭正确且总成本有收益的实现；无法满足的路线记录限制，不保留实验开关、试验包或临时文件。

根据[五路实测](../../evidence/baseline/gpu.md#离屏合成对照)，普通窗口先沿用已有复制，将[全覆盖单层的两次绘制合并](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)。单窗对照紧凑与非紧凑布局、整图缩放、透明边缘、超出窗口的内容和子面增减；以同一工作负载核对实际 Surface、帧回执和归还。首次冻结或纯效果读取要从已认证的内容生成物理尺寸图像，确认不会重读 Guest、增加持久缓冲或提前复写。

按[图像分配与交接约定](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)，先用 [Mesa 26.3.3](https://docs.mesa3d.org/relnotes/26.3.3.html) 原版逐项核对已有补丁，对比实际条件、回收语义和调用方，移除上游已完整覆盖的改动。区分仍支持的旧环境、构建工具、生产代码和历史材料，不改已发布制品。单独验证升级后的 Vulkan 与 Zink 基线，再接入独立的 Wayland 分配补丁和宿主的硬件图像持有逻辑。

用同版本、相同尺寸与帧内容对照普通交换链和宿主分配，核实图像身份、可见颜色、逐帧上传和复制量、绘制时间及释放。覆盖单层、裁切、子面、弹窗、缩放重建与销毁，区分交接省下的搬运和多层仍需的合成。缺少稳定共享接口或没有收益时保留原实现，不能以离屏结果代替真实窗口证据。

以硬件缓冲公开的实际像素行距创建显式线性图像；交换链、别名及后续槽位共用同一布局。逐个核对可导入的内存类型、真实占用和写完成信号。单层额外对照采样矩形及超出目标的边界，比较合并前后相同窗口的像素、提交耗时与回收。保留不兼容场景的原分配和合成，不在每帧探测。

按[通用环境升级约定](../../design/platform/runtime/lifetime.md#通用环境升级与可选-wine)交付 [261230](../../../environment-patches/261230/README.md)：匿名回读完整成品后追加到通用链。核对各起点的剩余路径和 APK 的下载、进度清单。从 261222 验收时，区分更新提示、用户确认后的下载与记版、正常窗口是否使用共享图像；不把[临时驱动实测](../../evidence/baseline/gpu.md#mesa-2633-共享窗口实测)视为正式更新已生效。

#### 非整行高度和透明底板

按[图像存储与内容边界](../../design/ARCHITECTURE.md#空间图形系统spatial-graphics)对照 FilmCraft 官方 Demo。固定源、半分辨率、时间段、播放速度与显示倍率，按小窗、大窗、还原小窗记录客户丢帧、解码、GPU 上传、CPU 占用、图像交接路径、宿主复制量与呈现间隔。用实际分配和图像内存需求确认差额。只改变宿主分配时的行对齐，核对原有高度、非整行高度、底部像素与重建，不改客户逻辑尺寸或仓库中的 Mesa。

同一契约下复核共享空间的透明父面与唯一图像子面。先辨认根树及真实透明性，保留同窗其他层的独立合成。对照游戏实窗、普通窗口、弹窗、冻结和仅更新效果时的内容边界，检查边角与中心，不迁移窗口身份、大小或点击区域。

### 4. Blender 先解决稳定性，再谈性能

[历史候选 5.2.2-1](../../../AppCenterServer/docs/validation/blender-validation.md) 已原生运行，视口走 OpenGL → Zink → Turnip → Adreno 840。旧系统上，只有 682 个三角形的牛油果工程在三维视口交互时就曾触发 GPU 无响应，连带空间运行时退出；[无窗口重放](../../evidence/office/replay.md#无窗口重放定位到同一gpu抢占故障)也出现相同故障。另一次故障前仍有约 2.69 GiB 可用，不能按面数或内存不足解释。[Mesa 26.3.0 的基础验证](../../research/graphics/mesa-261115-upgrade.md)未覆盖该工程。

**维持下架，不纳入日常回归。** 等驱动或平台有可核实的修复、隔离依据后，另获风险授权，在无用户工作负载的专用设备上复核。出现系统级恢复立即停止，交由平台与驱动方处理。不要以用户态提前结束进程代替故障隔离。

解除限制后，先验 [Solid / Workbench 实体建模](https://docs.blender.org/manual/en/latest/editors/3dview/display/shading.html)和插件调试，再验 EEVEE 材质预览、CPU Cycles 简单出图。现有[构建配方](../../../AppCenterServer/apps/blender/compile.sh)关闭了原生 Vulkan；可另建候选与 Zink 对照，不能假定它能修复卡死或[加速 Cycles](https://developer.blender.org/docs/features/gpu/vulkan/)。上架仍以 `P6.3-022` 独立审核为准。

## 如何判定一次优化值得保留

1. **同条件比较。** 按 `P9-001` 固定设备、固件、APK、运行环境、应用版本、工程、输入步骤、窗口像素、缓存和热状态。正式对照每组至少五个样本；工程机 Debug 与量产机 Release 分列，不按固定百分比换算。旧版[七静窗加一个 Vulkan 窗口](../../research/graphics/capacity/optimization.md#优化对照)测得空间场景约 89.47 次/秒、应用内容约 62.5 次/秒，只证明两种读数不同，不代表 Blender 帧率。
2. **一次只改一个因素。** 报告输入至首个响应帧、内容帧距 P50/P95/P99、丢帧与异常长停顿，同时记录整组 PSS、系统可用内存、换页、图形目标、热状态和采样开销。共享缓冲不重复计费，取不到的指标标明缺失。相同等待时间比较关窗后的多轮低水位，不靠强制 GC 制造回落。
3. **保留用户能得到的收益。** 同画质、同工程下，前台响应稳定改善，或维持体验时能多开一个真实应用，且无音频、输入、恢复、保存或热稳态回退，才保留改动。差异落在样本波动内，不引入新机制。实测归入[真机验证](../../evidence/README.md)，不替代 性能与共存 既有的 1440p60 共存、下载并发和发布验收。

