# 三窗显存、提交与局部更新（1）

[沉浸空间的绘制与层序](README.md)

## 同固件 Shared 与 Full 三窗、艺术馆常驻内存

2026-12-05，Swan B3110、PICO OS 6.3.1、Android 16/API 36，同机保留应用数据，原有艺术馆环境不换景、不降分辨率、不改刷新率或温控。A 为 `d1eacfb634f8`，B 为 `af1184455e9f`。每版从正常 Shared 首页进入，串行开两个独立 foot 和一个原生 Wayland vkcube，正常关闭；再经首页与确认框进入 Full，复用同一负载，改变第一个终端尺寸、最小化、恢复、关闭。以下是 Host 的 `dumpsys meminfo --local -s` 点样，单位 MiB，Graphics 已含在总 PSS，不是独占显存。两版 Shared 各档热状态均为 3，不能外推到冷态。

|同一业务状态|A 总 PSS|B 总 PSS|A Graphics PSS|B Graphics PSS|
|---|---:|---:|---:|---:|
|Shared 启动运行时、未开业务窗|158.2|158.9|2.2|2.2|
|Shared 三窗|234.2|238.1|51.1|51.4|
|Shared 全关后 60 秒，运行时保留|197.6|175.7|20.6|19.5|
|Full 艺术馆就绪，仅自带面板|904.8|709.3|259.0|259.6|
|Full 艺术馆 + 三个 Linux 窗口|936.5|770.4|277.1|276.3|
|Full 改尺寸、最小化再恢复|989.1|778.4|286.6|285.1|
|Full 三窗全关后 60 秒，艺术馆仍显示|902.9|696.8|242.6|237.3|

**能定位到所有者的节省是场景归档，不是窗口背面。** A 中一个 Bundle 的一个文件映射为 269,700 KiB PSS，全部为 `Private_Clean`；它是可以由内核回收的文件页。产品代码在场景整个显示期都持有用于预载的 `AssetBundle`。B 在 `Entity.loadSuspend` 返回真实实例后即关闭归档，不提前销毁实例。重进同一艺术馆后 `.bundle` 文件映射数为零，实际附着回执为 ArtGallery、15 个模型、1 个环境光、导航首帧已就绪；同样 11 个 Host 目标、4,949,408 个活动像素。宿主空场总 PSS 减少 195.5 MiB；不能把映射大小和总 PSS 差相加，也不能把它们列为 VRAM 收益。[6.2.8 `AssetBundle.close` 的在用资源合同](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs.resource/-asset-bundle/close.html)与[已有独立场景验证](../../research/environment/system-scenes/sources.md#demo接入与复用)。

窗口复验：两个终端初始外框 1588×976，Vulkan 窗 640×625。Full Linux 活动目标依次 0→1→2→3，三窗 3,499,776 像素；缩放后 3,858,048 像素，最小化降到 2 个，恢复回到 3 个。Shared 全关回到零端点，三个 Guest PID 均已退出。另测最后一次窗口退役强制 `glFlush`，全关后 60 秒仍为 21.2 MiB，随后仅停止本轮运行时降至 1.6 MiB；无收益的强制刷新未进入 B。未把仍在运行的驱动/会话开销写成已证实的泄漏。终态修复是按正在退役的 Surface 代际释放 EGL 窗口目标，保留已提交 GPU 工作的 fence；临时 Surface 重建仍校验句柄。

Windows `pico-cli perf` 同时记录 Perfetto 和 FastPerf。内存预设修复 `--detach` 要求的 `write_into_file`，最终 Shared 的宿主 `GPU Memory` 有 2,664 个事件，瞬时峰值 108.06 MiB，不等同于三窗点样。最终 Shared vkcube 匹配到 808 个 L1 提交，总调用 P95 2.489 ms，纹理操作 P95 0.924 ms，不能当作 GPU 执行时间。Full 按首份进场快照结束后同长 5 秒比较，各 450 个 XR 帧样本：CPU P95 为 6.738/6.998 ms，GPU P95 为 11.336/11.142 ms；各有 449 个应用 begin/end 样本。两段均无数据丢失计数或 Late/Miss，不能据此承诺普遍 FPS 提升、背面剔除收益或真实拖动尾延迟。B 避免相同排序偏置重复进入 SDK 的批量 setter，不合并近似值。

最终版 Full 的内存预设给出宿主 `GPU Memory` 计数 28,751 笔、全时间窗峰值 663.16 MiB，未报告 trace data loss。这是包括过渡在内的瞬时驱动计数，不是稳定的 Graphics PSS，更不是艺术馆归档释放量。关窗后四次采样（0/5/30/60 秒）的 Linux 活动、候选和待退役目标全部为零；Host 仅剩 11 个活动目标，无候选或待退役。计时窗外取得 1920×1080 的设备空间 FOV，艺术馆顶壁、植被、灯光和管理面板可见，不是只验证加载回调。通过正常「Shared 模式」按钮和确认框回切，取得 `SHARED`、Stage 已卸载、零 Linux 窗口，再停止本轮运行时。

用 `process_counter_track` 按本轮宿主 PID、`GPU Memory` 和点样时钟对齐：A 的最高点为 644.58 MiB（改尺寸后、最小化点样前），B 为 663.16 MiB（第二窗与第三窗点样之间）。三窗全关 60 秒时，最后记录的值为 557.94/552.66 MiB，仍在两段 Trace 覆盖范围内。GPU 计数只在变化时发事件，空档沿用最后值，不按零计算；这条数据不能拆出 SDK 内部纹理或队列各自字节数。当前限制首先是仍有约半 GiB 的宿主图形分配，而不是三个已关闭的 Linux 端点还各持有一份正文。

SD2/S5 使用相同的 1588×976 foot、同一份合成内容和写入节奏，各模式独立开窗：先静置约 4 秒，再向左上角三字符位置写 60 次，随后交替清屏填色 60 次，最后再次静置。两段 Windows Trace 均覆盖所有阶段、无丢失；第一段静置两边均为零个正文呈现事件，而不是以 90 Hz 重绘静止终端。局部更新两边均记录到 68 次呈现，宿主原生 `render_tree` 调用时长 P95 分别为 Shared 3.264 / Full 5.594 ms；整窗更新均 60 次，分别为 7.259 / 9.336 ms。对应整窗的 EGL swap P95 仅 0.601 / 0.611 ms。这里的调用时长包括等待和调度，不是 GPU 时间或完整运动到显示延迟；L0 的上传日志只是整帧上界，不从它推算局部提交的实际传输字节。Shared 两个自有窗经正常显示入口分别获得真实焦点；当前设备未启用内置中文输入，PC 键盘返回 `target_unavailable`，未把焦点通过扩展为候选输入通过。

S6 在实机隔离的图像解码进程执行 13 项，全部通过，含密封输出 PNG、原始 RGBA、真实 EXIF 八方向、SVG 缩放和拒绝后的正常解码。独立无窗口的 `PhotoEnvironmentDeviceTest` 用 1024×768 四色象限和 APK 自带 DA3 模型完成一次真实推理与投影：核对 518×392 深度的范围、非恒值和完整长度，以及 6144×4096 全景的非对称象限像素，用时 10.699 秒。Windows 记录到该仪器进程 RSS 采样最高 619.12 MiB、RSS 高水位 622.77 MiB，低频 `--local` 点样最高 PSS 374.8 MiB；是包含模型、像素和测试运行时的单版进程峰值，不是优化收益或 GPU 占用。未使用私人照片，场景选择未改变，合成文件和本轮安装的测试包已清理。另有 3 项照片元数据和像素格式 JVM 断言通过。

本轮不从自由桌面的最小化推出受管桌面冻结内容正确，也没有可控 producer fence 迟到后不再提交的端到端样本。系统边框手柄、两眼重叠拾取、玻璃头动、背面可见性仍需头戴操作；本轮没有要求用户代测。[完整场景、触发条件与采集方法](../../plans/performance/performance/analysis.md#3-场景预算和判断)。

原始证据在 `tmp/full-space-perf/session-output-20261205-005015-SD1controlled-jZpVYT/` 和 `tmp/full-space-perf/session-final-r6AAeipo/`；`trace-path`、`full-trace-path`、`full-load-trace-path` 分别指向各版 Shared 三窗、Full 首入和 Full 三窗的 Windows 原始记录。每版 `idle-trace-summary.json` 给出实际采样边界、分位数和丢包查询。最终版目录中 `paired-trace-path`、`full-paired-trace-path`、`photo-trace-path` 分别为定尺寸更新和独立照片生成的原始记录。Debug 及测试 APK、模块边界、19 项窗口排序和 7 项真实 FD 同步回归通过；未做 Android Release 验收。

## Shared 三窗与空会话的图形内存

2026-12-01 至 12-02，PICO Swan B3110，PICO OS 6.3.0、Android 16/API 36。按[Shared/Full 性能计划](../../plans/performance/performance/analysis.md#31-shared-space-独立对照)在改前留存 Debug `760b80cd89f7` 的 Shared Space 做一轮自动观测。起点没有应用进程或 Linux 窗口，从正常入口冷启动；随后串行打开两个独立 foot 客户端及一个原生 Wayland vkcube，每窗有实际 Surface 和内容，至少静置 8 秒后采样。只操作自建窗口；未截图、录屏、收取输入正文或清除应用数据。

|状态|宿主 PSS（MiB）|其中 Graphics PSS（MiB）|
|---|---:|---:|
|管理窗已开，Guest 会话尚未启动|141.7|2.2|
|一个 1588×976 终端|177.7|27.4|
|两个 1588×976 终端|207.8|46.6|
|再加一个 640×625 Vulkan 窗口|243.0|76.8|
|全部关闭后 60 秒，运行时仍在|225.3|66.3|
|再停止本轮的 Guest 和 Smithay，宿主未退出，约 8 秒后|160.9|1.6|

数值取 `dumpsys meminfo --local -s <pid>`；Graphics 已在总 PSS 内，不另加，不等于独占显存。三窗时对应 Guest 客户端 PSS 分别为 13.3、13.3、19.4 MiB，未混入宿主。三次正常切焦均确认目标获得焦点且 window、peer、generation 不变。全关后 0、5、30、60 秒宿主 Graphics 都是 67,916 KiB；三个业务 PID 随后确认均不存在。停止测试运行时后是 1,688 KiB，宿主 PID 不变。这个 64.7 MiB 的下降把调查范围缩小到会话/合成器及关联资源，不能区分已预热的 EGL/驱动固定成本、空闲池与旧窗口引用。未开窗的已预热会话、按所有者的分配计数、B 版本对照均缺失；不记为泄漏或改版节省。shell 未取得本进程的 DMA-BUF 明细和 KGSL 数值。

按三个自建窗口 ID 筛现有原生 `frame_presented` 元数据。两个终端为 L0，分别 107/112 次，宿主合成调用耗时 P95 为 10.27/9.62 ms，其中 `eglSwapBuffers` 调用 P95 为 7.43/6.68 ms；vkcube 的 782 次为 L1，宿主合成调用 P95 为 2.64 ms，L1 纹理操作 P95 为 0.91 ms。各列独立取分位，不相加；窗口尺寸和内容不同，不能用来排名 L0/L1。这不是 GPU 执行时间、应用 FPS 或双眼最终帧时间。物理显示报告 90 Hz；不可据此断言每个 Guest 在 90 Hz 更新。

预检热状态为 0，但重新对齐样本发现**第一份空窗基线就已是 2**，整个开关窗区间均为 2，不能归因于第三个窗。这轮驱动记录了热状态、未在首个非零样本及时中止；内存快照和功能回执保留为热态定位数据，不作帧性能验收。停止扩展，未进 Full、未跑修订版负载。Windows `pico-cli perf doctor install --tool tps` 后独立复检通过，`perf target inspect` 成功识别同一台真机和 Debug 包；未启动 `spatial-trace`，无本轮 Perfetto、FastPerf 或 GPU 分段证据。修订 Debug `502b7afe9a89` 保留数据仅安装，设备唯一 `base.apk` 的完整摘要与本地一致，未启动。原始 JSON、Windows 结果及数表位于项目 `tmp/full-space-perf/session-output-20261201-235431-auto-LZsCDz/`。下一轮先在热状态恢复后对照「只启动运行时而从未开窗」与「开窗后全关但不停止运行时」，再决定是否改纹理寿命。

### 6.3.1 热态预检与 L1 首次上传对照

2026-12-05 同一 Swan B3110 已是 PICO OS 6.3.1、Android 16/API 36。起点 Debug `d2f766769bc4` 未运行，头显已醒；Android Thermal Status 为 3（Severe），不启动应用自然等待约六分钟，每 45 秒一次，共九次均为 3。Windows `pico-cli perf doctor` 成功；按停止线没有启动采集、创建窗口或修改电源/温控，故无可用于对比 6.3.0 的暖会话、帧时间或关窗后 PSS。安装 L1 修订 Debug `d1eacfb634f8` 后 `base.apk` 与本地产物完整摘要相同，应用未启动，热等级仍为 3。

独立主机实验只定位到**首次导入**整像素补齐行时的 CPU 暂存：1590×976、stride 6400 原分配 6,207,360 字节；1919×1080、stride 7680 原分配 8,290,080 字节；修订均为 0。640×625 紧密行前后均为 0；64×8、stride 259 无法用整数像素表示，前后均保留 2,048 字节压紧副本。独立运行生产行准备函数，并在 WSL 的 ANGLE/SwiftShader GLES 3 中使用实际补丁版 Smithay，按四种 L1 fourcc × 四种布局比较首次上传和刷新与紧密参照的像素：16 组全部一致，末行无多余填充、行长复位、短缓冲和错误行长符合预期。这不涉及 Swan 驱动、GPU 帧率、窗口关闭或长期纹理占用，不解释历史 66.3 MiB。构建、像素及热采样证据存于项目 `tmp/full-space-perf/session-output-20261205-000050-SD1warm-kTsYbA/`。

## Full原生界面提交与无遮罩根复用静态交付

2026-11-15，用户报告Full主窗口/控制窗口响应明显慢于Linux界面，要求按Host刷新与提交方向优化，并允许必要日志采集、交互由用户手动执行。移除FRAME_DROPPED额外Compose刷新，无遮罩/旧遮罩/边缘渐隐且目标、源图层、密度与方向保持时复用最终根；每次仍真实同步子树，羽化与代际恢复继续完整重录。增加输入、源录制、队列、根复用、同步标志和提交回调Trace，指标不包含正文或位姿，机制及官方合同见[渲染分析](../../research/graphics/frames/windows.md#2026-11-15-原生界面提交与无遮罩根复用)。

`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过，定向样式检查零错误零警告，TODO校验244项及差异检查通过；94310556字节Debug经项目安装器保留数据`--no-launch`安装成功。Agent未启动应用、Guest或窗口，未运行测试、注入或截图；本版尚无交互、Trace或量测收益证据。用户手动检查滚动/悬停/切页的更新与响应，并复核缩放及羽化恢复；必要时协调约30秒日志，仅复用现有界面，Release/G0～G6不提升。

用户随后手动反馈相比之前流畅很多，记录为该版本的主观改善确认；只读当前Debug进程gfxinfo累计10918帧、Janky为0、P95/P99为5ms直方图档位，高输入延迟计数3，结构化日志973条中无host_ui_raster失败。该统计为进程累计View绘制，含其它界面阶段，不能代替Full自建Surface/Stage的端到端时延或优化前后同场景比较；零帧窗口的4950ms占位值不参与结论。新增ss.host细分计数只在系统Trace启用时记录，本次没有对应Trace，不能追溯根复用率、提交排队或提升百分比。Agent只读取日志与现存统计，没有启动、重放交互、重置统计或执行测试。

## Full新窗瞬时轻顿真机定位与有界准备

2026-11-05，P6-049。用户明确授权继续真机实测，原操作是Full新建Firefox时拖动其它窗口仍能看到瞬间轻顿。目标为Swan B3110、Android16/API36、PICO OS6.2.0（20261030112520）、Spatial BOM6.1.9，使用Debug及本地testing；Release、Shared对照和长稳不在本轮范围，G0～G6状态不变。

首轮固定Debug SHA-256为79fb0a7ef565132955e1ed31ef5da3712db4a3bb0b0bf7d12ace4b25955dbd99，94211282字节。通过项目ADB与pico-cli采集30秒，仅从正常应用中心打开一个Firefox；入口命令等待超时，但后续真实窗口已出现并完成两代Surface目标及内容帧，不能把TimedOut当未启动。全程2052个外层Main帧，均值10.637ms、峰74.047ms、93帧超13.89ms；以ss.window.open锚点前50ms至后600ms统计14帧、均值31.785ms、10帧超预算。构造21.224ms、整个open32.954ms；出现附近67.549/74.047/67.380ms帧以Compose重组、Android附件首次测量/布局/绘制为主，单次Host Mesh创建最高10.553ms且主要Sleeping。窗口创建与Stage tick共用Main，因而可拖迟其它窗口；没有完整SPR/GPU执行轨迹，不能断言唯一最终显示责任。

修订加入Scene内最多一套未分配的三分区标题宿主及三套64×64控制纹理/材质。预备分区接入正常场景层级才启动SDK实际UI绘制；SDK代理与独立显示叶保持不可见、不可命中，不产生业务首帧。分区逐个加入，等待前一分区真实GPU提交；已分配slot及输入身份不回收给其它窗口，关闭随窗口退役。控制资源仅未分配时可借出，借出后独占至窗口关闭；Entity、纹理/材质及Host共享Compose节点仍在Main，私有控制绘制器仍在原串行队列。复用绑定递增代际、丢弃旧Source/完成回调并撤销就绪，等待当前窗口真实内容帧后显示。缺少备用资源仍走正常创建，不伪造成功或降低画质。

第一次备用组预检查发现无首帧，尚未开Firefox便停止；确认SDK附件必须挂入Scene层级后补齐隐藏挂载，再构建安装。有效复验Debug SHA-256为a2f1456a40715f41a8ca3a48bc0faee90f49783160067b3f384df8525bad14c4，94226342字节；开窗前只读确认3/3分区真实提交及3套控制资源。仍仅开一个Firefox，构造降到7.257ms、open17.822ms，出现带38帧均值9.884ms、2帧超预算；全程2124帧均值7.196ms、14帧超预算。但用户仍反馈瞬间轻顿，同窗73.499ms帧有25.413ms重组、37.750ms遍历，仍不能标解决。各轮交互与进程预热状态不同，这些是分段观察，不能写成严格A/B收益百分比。

后续依据同一Trace补两项：Linux窗口无Host正文附件时不进入正文声明成员派生列表，避免实际附件未变仍驱动SpatialView更新；标题、左按钮、右按钮等待各自真实提交后按显示帧逐个绑定，不在同帧集中使三个UI失效。备用补充继续受原无拖动/无捕获/无过渡的空闲条件约束，并避开分配后前2秒；这是准备策略，不保证所有冷路径或后台补充帧都无成本。最终修订Debug SHA-256为b48e44a04825171ed5f43e8f19545e0b7b5322af21e943e68ba88d349c2a6b4f，94228054字节，已保留数据--no-launch安装，最后同范围复验待完成。

assembleDebug、checkModuleBoundaries及既有规格源码compileDebugUnitTestKotlin通过；本轮没有运行整套测试或应用矩阵。新增固定系统Trace标记覆盖window/control/host资源创建、首帧和标题绑定，不记录标题、输入或文件正文。自动Spatial诊断仍缺OpenXRClientSpatialDetailFrameTime，复用其CLI会话执行SQL；没有Spatial分类track_event及GPU执行，PerformanceKB后端未暴露，按缺证据保留。每轮输入、Trace摘要、SQL、四个专题、路由台账、分类及HTML报告保留在项目tmp/fullstage-first-frame/session-output-*，远端只清理本轮Trace和自建窗口；原窗口状态在用户退出Full后不再能逐项证明，不能据此声称整个会话窗口保持验收。


用户再次就绪时设备已整合为Debug 2c203c51eb9b04918adecbcd3509310349ceb6c86da82f3ca7a1a7a1e2b798e4；固定拉取快照与当时项目Debug输出摘要一致，ModelChromeAttachments及ImmersiveWorkspaceKt字节码与b48e44a0参考逐字相同，继续当前Full会话而未换装。该轮仍只新建一个Firefox，用户确认“仍有轻微卡顿，显示正常”。2107个外层Main帧均值7.310ms、峰70.623ms；出现带36帧均值11.230ms、5帧超预算，仍有70.615ms帧，不能认定逐帧绑定已生效：Trace中ss.chrome.bind_part为零，旧slot的就绪检查可能阻塞后续slot，随后做独立修订并补只读分组状态。

进一步沿同一Trace裁剪文字测量：8.433/14.710ms两段中D分别5.482/10.396ms，实际Running分别2.773/3.947ms，不能将约23ms墙钟全部描述为排版计算。blocked_function及io_wait为空；目标App单点RSS421.875MiB、swap9.910MiB，系统MemAvailable3791.941MiB，不能由此认定OOM、直接回收或存储故障。新pbtx补sched_blocked_reason、block、filemap及直接回收事件，回答内核等待来源，不记录路径或文件正文。原轮新窗正文Mesh创建10.450ms，仍是明确存在的同步Main等待。

本批将正文和Host显示平面改为Scene持有一张1×1m MeshResource；各显示叶仅在独立无输入子节点施加实际宽高，输入/resize偏移和遮挡仍在原米制父坐标，排序投影在缩放后的显示叶使用单位几何，避免重复乘尺寸。两代Surface、材质、真实首帧及两帧退役保持，Target不关闭借用Mesh，Scene在窗口退役后统一释放。没有新增Surface、CPU上传或删除fence。标题绑定只等待当前尚未完成组的前序分区，已完成/最小化的其它窗口不阻塞新组；窗口列表根只观察成员，各行独立订阅标题和派生状态，补dock/chrome固定测量标记，不记录文字。

Debug SHA-256为beacbe59e6e49f02531ef31bad310d66909adbbf99187e823a2cf13355786c07，94246582字节。assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin及包含实际PicoTheme入口的定向样式检查通过，保留数据--no-launch安装完成；本批还未取得运行结果，实际像素、绑定队列、共享网格和瞬时轻顿保持待验证，不标性能Gate完成。


用户最后一次就绪时设备整合为Debug a020ea2025eb43da042b75dfd1802a499f891171cbd76336b4134d93c165e98b，94250558字节；冻结快照核对ModelResources、ModelWindow和标题队列与beacbe59参考相同，HostRaster执行代码排除metadata后相同，Compose生成标志有差异；保持当前Full而未换装。开窗前备用3/3及控制3套就绪，已有标题组有未完成提交。正常应用中心仅开一个Firefox，入口Command:Completed，真实内容帧存在；主体与Host平面创建marker为0，三个标题绑定分别0.388/0.448/0.249ms，表明共享网格及新组绑定已经运行，不把旧组等待当作全部队列停顿。

按可解析数据统计1553个外层Main帧，均值6.924ms、峰73.010ms；原出现带33帧均值11.019ms、峰39.146ms、6帧超13.89ms。39.146ms帧内Main Running28.155ms、Sleeping9.253ms、D1.074ms；Dock测量7.923ms、新行3.249ms、RenderThread postAndWait7.813ms，仍有共享Main的真实UI/同步成本。本轮D标记io_wait=1、没有Main直接回收事件，具体符号未解码；不能把此前约16ms等待直接解释为本轮存储或内存瓶颈。新窗open14.167ms、construct4.807ms、start3.782ms，但各轮交互、预热及整合版本不同，不作严格A/B收益。

采集配置30秒，文件上限使实际Trace为22.455秒，并有339条systrace解析失败；原开窗锚点及后600ms位于已采范围内，但不作为完整30秒性能Gate。用户要求停止继续实测，不再提供本轮头显流畅度/标题按钮验收，故保持未解决、不追加开窗、采集、截图或复验请求；没有基于未闭合的剩余原因继续修改代码。报告、SQL、五专题、分类与路由已保存，清理仅针对本轮自建窗口和远端Trace/分析会话；未推送，Release和其它Gate不变。

---

[后篇：三窗显存、提交与局部更新（2）](cost-2.md)
