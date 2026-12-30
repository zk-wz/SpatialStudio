# 管理模式往返、资源归属与采集

[Shared / Full Space 帧时间、图形内存与回收对照](README.md)

## Full 管理模式往返

第四轮按[有限呈现与资源驻留](../../../design/desktop/shell/lifecycle.md#residency)处理旧保护位、实际隐藏与退役的先后关系，复用仍有租约的外壳和穹幕空页。正文按[性能与隐私](../../../design/desktop/shell/lifecycle.md#14-性能与隐私)收敛真实换尺寸的测量与绘制，去掉文件列表因视口变动产生的嵌套组合。对照[第四轮数据](../../../evidence/desktop/handoff.md#full-管理模式往返与手势授权)，按方向同时统计确认后 750ms 及其后至恢复命中的长帧、窗口注册调用及端点冷启动；核对保护解除、用户最小化、快速返回、隐藏命中和关闭释放。

依据[切换和记忆](../../../design/desktop/shell/transitions.md#transitions)、[渲染边界](../../../design/desktop/shell/lifecycle.md#14-性能与隐私)和[切换基线](../../../evidence/desktop/handoff.md#full-管理模式往返与手势授权)，先拆分窗口、布局、网格、区域和命中耗时，按几何复用穹幕并后台预备，再减少无效裁切与附件挂载。同一提交链保留目标模式的已提交记忆；真实改尺寸限制在两窗同时准备，逐窗核对首帧，整组提交或恢复。手势按[授权计划](../../models/RIGHT-HAND-GESTURE-MODEL-PLAN.md#管理模式授权)处理。

按[二次采集](../../../evidence/desktop/handoff.md#full-管理模式往返与手势授权)分别处理确认、Host 真改尺寸、运动和收尾。优先隔离几何广播、业务状态与附件的重组，收窄菜单、工具条和侧栏更新。由[转换协调与提交语义](../../../design/desktop/shell/transitions.md#transitions)中的统一运动事实驱动碰撞与遮挡，保留重定向及输入终态。复测按 90Hz 预算核查全程逐帧分布和落地首击，不用降画质或延长动画换取数字。

[第三轮四窗复测](../../../evidence/desktop/handoff.md#full-管理模式往返与手势授权)已观察到命中暂停，仍有两扇 Host 逐帧改尺寸的连续长帧与落地恢复尖峰。先按窗区分内容重组、测量与绘制，隔离未改尺寸的内容，核查已提交画面的复用边界；再单独减少终态命中实例重建。保留真实目标帧确认、整组提交与首击准确性。

按[转换协调与提交语义](../../../design/desktop/shell/transitions.md#transitions)分开已提交画面、业务内容和空间位姿的更新责任，再把宿主尺寸和业务依赖限制在单窗，最后复用命中实例。按同一时间轴核对主线程双峰、运动过程是否触发正文重排、暂停结束后的实例开销及首击，另查迟到帧、切换中断和关闭的资源归属。

待相同场景对照：四窗中两扇 Host 实际换尺寸、三 Linux 加一 Host 分组记录，分别检查同尺寸与真改尺寸往返、分布于不同工作区及轨道的窗口、零选和部分选择、中途关窗及失败恢复、首次拖动和距离或弯折变化后网格、缩放角与遮挡边缘命中。按方向比较确认后 750ms 主线程长帧、内容准备至激活用时、命中恢复帧和峰值内存，首拖另看，不能由系统帧率或静态代码推定提速。

## 对照范围

依据[空间 Shell 的帧时间与图形内存合同](../../../design/desktop/shell/ownership.md#full-窗口的帧时间与图形内存)、[既有渲染专项与退出条件](../../../work/rendering.md)、[窗口预算](../../../../scripts/AGENTS.md#真机验证次数与窗口预算)。分支 `perf/full-space-memory`，起点 `c408854b9a75`；不改变画质、视距、驻留上限、渲染路径或既有验收状态。

**当前交付。** 同一台 Swan 6.3.1 保留数据对照 Debug `d1eacfb634f8` 和 `af1184455e9f`，最终设备安装后者。SD1、S1/S2 和 SD2/S5 取得 Windows 双通道原始记录，覆盖两种空间静置、局部与整窗更新；S3/S4 的实际改尺寸、最小化、恢复、正常关窗和 60 秒回落已实测。S6 已跑 13 项隔离图像检查，并用 `PhotoEnvironmentDeviceTest` 在独立临时目录完成真实 DA3 深度和 6144×4096 全景生成、像素断言及内存采样。Full 空场宿主 PSS 降低 195.5 MiB，未观察到相近幅度的 Graphics 或 GPU 帧时间下降。实际像素、各阶段数据、退役边界和未测项目见[同机对照](../../../evidence/scene/cost.md#同固件-shared-与-full-三窗艺术馆常驻内存)；表中场景是测试设计，不代表已全数通过。

此前主机验证分别覆盖 80 个定向 JVM 用例、36 个 `image-decoder`/`guest-init` 测试和 JNI 导出；另一批 94 项 JVM 有 15 项 `ChineseInputControllerTest` 因主机 Android Main Looper 不可用而失败，不记作输入法通过。当前 Debug 已通过模块边界、窗口排序和渲染同步的定向检查；主机断言、同机 A/B、运行时所有者和头戴体验不相互代替。

## 1. 先把资源归给所有者

|路径与源码入口|已核实的成本或边界|可以区分因果的证据|
|---|---|---|
|Full Stage、输入和交互：`ModelWindowLayers`、`ModelHitPlanes`、`ModelWindowStack`|排序和射线几何跟随视角，即使 Guest 不提交也可能工作。保留坐标变换和稳定排序，按注册维护家族，复用排序和精确整数签名缓冲；未变化时不重建优先级表和逆投影。|S1/S2、H1 比稳定帧和真实操作帧的 Stage/hit 切片、线程 running/runnable/sleeping、GC 与误命中；不是只看 FPS。|
|Host UI、控件与羽化：`ModelHostRaster`、`ModelControlVisual`、`ModelContourMask`、`ShellWindowFrame`|普通轮廓控件无遮罩时不建隔离层，有旧/新遮罩任一有效仍隔离 `DST_OUT`；去掉样本矩阵临时容器。Host 正文原有无效果根复用，叠窗仍有完整着色；隐藏控件解除视频组件绑定后再退役。碰撞几何不是正文纹理。|S2/S3、H1：相同窗口不重叠/部分重叠，比较 `ss.host.*`、mask 生产/栅栏、RenderThread 与帧尾，检查露底、过渡与点击归属。|
|Linux 内容、窗口协议、BufferBridge、Smithay、EGL|Guest buffer → L1 映射及上传或 L0 `wl_shm` → 持久合成目标 → Android Surface/Stage；同一 buffer 的 FD、GL 视图不是天然独立分配。PICO Space Pro 的现有证据表明 L2 导入受限；无可靠 Damage 历史/同步不能跳上传或只重绘一个矩形。|S2/S3/S5 记实际导入等级、stride、更新尺寸、吞吐、fence 和 EGL swap；静止、局部更新与全窗运动分别测，不强开 L2、不用软件路径冒充。|
|原生合成与导入：`host-renderer/{backend_impl,tree,linear,feather}`、`wayland-core`、`compositor-host`|FBO 直接分配 GPU 存储，首次真实绘制仍透明清空；未带遮罩时不再往返六个空纹理槽，纯效果帧不遍历 Guest 树。L1 fence 未就绪时在清屏/提交前延后整帧，不让 Smithay 把上一纹理缓存成新提交成功；不再额外强持有至多 32 个旧纹理。退役回收 GL 删除队列、terminal bookkeeping 及无关闭票据的 fence，不能据此推算少 32 张独立纹理。|S3/S4/S5、F1：最后一窗关掉后看尾部回落，0→1→6→0 个遮罩核对透明四角。正常内容呈现成功后才认证用于冻结，不因非阻塞延期上报新内容。|
|窗口生命周期、冻结与空间切换：`ModelWindow`、`ModelHostRaster`、`ShellFrozenFrames`|复用目标几何、按帧号顺序退役；保留两帧及 PixelCopy 租约。活动/候选/待退役目标分别数，冻结长边最多 384，缓存预算 32 MiB、总预约 96 MiB；预算不是已经占用。|S3/S4：改尺寸后立即最小化尤其重要，暖窗或受保护窗不等于已关闭。记录 `ownerTrackedSurfaceTargets`、`desktop.frozenFrames`、业务进程与图形内存的退场斜率。|
|环境、玻璃、透明几何：`PhotoEnvironmentMesh`、`DeskNoteGlass`、导航球、`VideoMaterial`|自产全景 PNG 的可变 ARGB 位图可直接原位应用遮罩，去除一张 6144×4096×4＝96 MiB 的完整副本。便签按 Stage 共享一对 384² RGBA8 颜色图，解析颜色约 1.125 MiB，另有 2× MSAA、深度及 SDK 内部成本未知，不能乘以便签数。透明弧、粒子和窗口覆盖的像素面积会变。|S6、H2/H3：区分加载峰值与头动时的 GPU 帧时间、无接收者与首次/追加接收者；保留双目与现有抗锯齿。|
|图库、截图/剪贴板、模型推理：`SpatialApplication`、`image_jni`、`PhotoEnvironmentGenerator`|密封 FD 的 RGBA 直接读入最终软件 Bitmap，不再经完整 Java ByteArray；隔离解码、长度/stride、seal 与失败边界保持。ORT 输入按行填充原生序 direct float buffer，去除整张 ARGB 整数阵列和整张 RGB 浮点堆阵列。缩放、RGB 平面顺序、归一化、模型及输出格式不变。|S6：校验像素、alpha、深度和实际生成尺寸再比临时峰值。该改动不是每个窗口都减 96 MiB，也不会去掉 GPU/ORT 最终输入存储。|
|文件关联、目录、下载、图标：`managedFileApplications`、`StoreIconDecoder`、`ResourceCacheController`、应用中心服务|“打开方式”同批缺图入口共用一张通用 96² Bitmap，只在未命中时索引安装项。图标解码已有 32 MiB LRU；结果列表若仍持有图标，LRU 预算不是进程总上限。资源包磁盘缓存和 AppCenterServer 主机 HTTP 分块供给不算头显纹理。|S6 区分选择器首开/复用和空闲；安装、下载、编目只在活动时记入，不把 APK/场景压缩包大小当作常驻 RAM。|
|媒体与 Guest 应用：内置播放器、`native/crates/v4l2-codec/src/device.rs`、SRT/Guest、共享服务|Surface/解码队列独立于窗口合成。V4L2 桥按队列分配捕获映射，可能取得 dma-heap 导出槽，另有 I420→NV12 重排缓冲；`REQBUFS(0)`/关闭回收，映射地址空间不等于已提交物理页。单 SRT、单 Smithay，多应用私有堆、Browser 子进程和文件缓存仍分别存在。|S2/S5 按 PID/UPID 区分 Guest 工作集、媒体、Host 与系统；不能把全设备内存下降都算作纹理，也不能用关窗口代替业务进程退出。|
|包事务、文件关联服务、凭据、Guest 初始化、输入桥与诊断|包服务/凭据服务等待请求；部署、包数据库、文件目录、结构化日志与就绪检查有各自生命周期，不是每眼每帧的分配。环境静默初始化与 Full 首次进入可能重叠。|S0/S1 区分启动活动、GPU/SRT 就绪与规则性的稳态调用；不打开私有文件、导出按键正文或把打包工具列为设备帧热点。|
|公共服务已实施的减负|原生 PNG 解码与 RGBA 展开共用一份存储；Exif 2–4 原位翻转，转置仍有目标帧。无 XInclude 的 SVG 不重复解析。Host codec 按连接复用 stride 数组，紧密平面整块复制；媒体关闭释放持有的 Surface 引用而不替所有者销毁。Mesa 归档按 64 KiB 流式暂存后替换；合卷/解包/组件 ZIP 每事务复用缓冲。会话日志、guest-init 的 poll、文件排序/目录扫描、翻译文本与 JSONL 编码减少重复分配，未改变校验、并发、取消或发布条件。|S5/S6；原生像素、Exif/CRC、图标和归档错误分别对照。日志轮转多字节、目录稳定顺序、同 inode 复用与降级错误返回先在主机核对；不为性能测试安装补丁、清缓存或重置 Guest。|

以单张 1920×1080 RGBA8 为例，有效载荷为 7.91 MiB；如果每帧确实完整复制，72 次/秒就是约 570 MiB/s 的有效像素载荷，尚不含行对齐、读写两端和驱动内部流量。这不是当前设备实测。控件的 256×64 拖柄和四个 128² 角合计单份约 320 KiB；256×224 RGBA_FP16 遮罩单张 448 KiB，三张工作图合计 1.3125 MiB，均须与实际创建数量、生命周期、队列和存储类型对应。

Shared/Full 的 Linux 内容重绘与指针命中按引用遍历同一嵌入树，普通根窗不再为计算相对原点重复解析两次布局；呈现完成只取一次子窗快照。对照 S2/SD2 的合成线程及 UI 输入，需保留弹窗优先、模态窗外不穿透、子窗到根窗的提交顺序，不据此宣称 Graphics PSS 下降。

L1 首次导入与后续刷新都按源像素行长上传；紧密和整像素填充行不再为首帧另建完整 CPU 图像，非整像素步幅仍逐行压紧。首帧和新尺寸用 F1 比对颜色、方向、行尾与下一张紧密纹理；S3/S5 只在实际观察到填充步幅的窗口上评估准备时间。上传仍发生，不减少合成目标，不作为全关后驻留的解释。

S6 的照片路径分两项：生成 2D 照片环境时各采样源只保留相邻两条 RGBA 行；以 4096² 原图为例，锐图采样数组由 64 MiB 变为 32 KiB，输出仍为 6144×4096。直接导入 180° 时，请求可变软件解码，只有实际为 ARGB_8888 才原位合成，否则保留格式转换；1024×768 遮罩的临时整数数组由 3 MiB 变为 4 KiB。对同一源分别核对旧新 PNG 的解码像素、导入全景透明过渡、非标准解码格式的回退及取消换景后的回落；把生成峰值、载入峰值和空闲常驻单列，不累加这些不同时刻的节省。

**单面渲染不是内存修复。** 对同一平面，`MaterialCullingMode.NONE` 不意味着从正面看会着色两遍，也不为背面复制纹理；背向剔除只在背向观察时有机会少光栅化，通常不停止 Compose、Guest 提交或 Surface 队列。默认保留背面、双目与透明排序。只有 H3 显示明显可区分的背向片段成本且产品允许背面不可见，才做单独诊断包；纹理重用、存活时间与局部更新应先取证。

## 2. Windows 采集入口与恢复

设备休眠期间只在主机读取源码、CLI 版本和帮助，不执行 `adb devices`、安装、唤醒、启动、连接设备或采集。用户回来并表示可以开始后，先确认唯一目标头显 PICO Space Pro、固件、刷新率、调试包身份和自有窗口清单。设备 ADB 只走 `scripts/adb-linux.sh`；Windows `pico-cli/0.7.0` 的 `perf spatial-trace` 使用同一 Windows adb 和明确的同一序列号。`--port` 是 perf daemon 端口，不是 ADB 端口。先核对 `doctor`、可用存储、Windows 可写 WSL 输出目录和数据源，不能连接时停，不改用户设备设置、不自动升级工具。

本机的 `tmp/full-space-perf/windows-tools.json` 由 WSL/Windows 工具发现器生成；`tmp/full-space-perf/win-perf.sh` 通过官方 WSL runner 调用 Windows CLI。`prepare` 仅转换路径、准备参数和独立目录，不接触设备；`start` 必须等该项就绪，`stop`/`status` 使用该次 CLI 返回的真实 `captureId`。目录准备、daemon 就绪、命令解析和设备选择都应在人工项提问**之前**完成。下面是对一项场景的命令，`SERIAL` 已于预检锁定：

```bash
session=$(bash tmp/full-space-perf/win-perf.sh prepare S2 "$SERIAL" memory)
bash tmp/full-space-perf/win-perf.sh start "$session"
python3 scripts/full_space_memory_snapshot.py "$session/steady.json" --serial "$SERIAL" --stage
bash tmp/full-space-perf/win-perf.sh stop "$session" "$capture_id"
bash tmp/full-space-perf/win-perf.sh status "$session" "$capture_id"
```

等价 Windows 动作为 `pico-cli perf --envelope spatial-trace start --package com.zkwz.spatialstudio --device <serial> --adb <Windows-adb> --channel perfetto,fast-perf --pbtx <default或Windows绝对pbtx路径> --output-dir <Windows可写的本项目录>`。若本机临时入口被清理，用 WSL 工作流的 `discover_windows_tools.py` 重建别名，再用 `windows_interop.py --config <配置> run pico-cli` 执行上述参数；离线 `--help` 不等于设备通道实采成功。

每项一个 `tmp/full-space-perf/session-output-时间-项号-唯一后缀/`：保留原始 start/stop/status JSON、`performance-data/` 下 CLI 实际返回的 Trace/fast-perf、窗口数值快照、场景/时钟与 A/B 元数据、分析结果。只在终态核对文件非空、可载入、覆盖动作时间，检查 trace stats 丢包/回卷和各通道有效样本；保存文件名不算成功。失败保留原因和已有数据，不把缺失通道的值补零。对已开始的 ID 即使后续动作失败也停止并确认终态；不停止不属于本项的会话。

默认帧项用 `default` 以保留 PICO Stage/Runtime 轨道；内存阶梯用 [`full-space-memory.pbtx`](../../../../scripts/full-space-memory.pbtx)，1 Hz 进程 RSS/系统内存及设备若开放的 GPU、回收、OOM 事件，不能用该自定义预设替代默认帧剖析。性能场景不同时录屏、不常驻采截图、不高频调 `dumpsys`。内存快照用 [`full_space_memory_snapshot.py`](../../../../scripts/full_space_memory_snapshot.py) 的 `--local -s`：Android 16 的非 local 进程详情可能主动 `Runtime.gc()`；Stage 查询也有 Main 成本，仅在动作边界或稳定段外进行。无权限、字段缺失或宿主 PID 已退出分别标未知/不可用/已退出，不按零占用处理。

---

[下一节：场景预算、静态分析与实测边界](analysis.md)
