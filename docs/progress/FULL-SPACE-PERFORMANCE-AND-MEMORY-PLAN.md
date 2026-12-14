# Shared / Full Space 帧时间、图形内存与回收对照计划

## Full 管理模式往返

第四轮按[有限呈现与资源驻留](../design/SPATIAL-SHELL.md#residency)处理旧保护位、实际隐藏与退役的先后关系，复用仍有租约的外壳和穹幕空页。正文按[性能与隐私](../design/SPATIAL-SHELL.md#14-性能与隐私)收敛真实换尺寸的测量与绘制，去掉文件列表因视口变动产生的嵌套组合。对照[第四轮数据](../research/device-validation-phase6.md#full-管理模式往返与手势授权)，按方向同时统计确认后 750ms 及其后至恢复命中的长帧、窗口注册调用及端点冷启动；核对保护解除、用户最小化、快速返回、隐藏命中和关闭释放。

依据[切换和记忆](../design/SPATIAL-SHELL.md#transitions)、[渲染边界](../design/SPATIAL-SHELL.md#14-性能与隐私)和[切换基线](../research/device-validation-phase6.md#full-管理模式往返与手势授权)，先拆分窗口、布局、网格、区域和命中耗时，按几何复用穹幕并后台预备，再减少无效裁切与附件挂载。同一提交链保留目标模式的已提交记忆；真实改尺寸限制在两窗同时准备，逐窗核对首帧，整组提交或恢复。手势按[授权计划](RIGHT-HAND-GESTURE-MODEL-PLAN.md#管理模式授权)处理。

按[二次采集](../research/device-validation-phase6.md#full-管理模式往返与手势授权)分别处理确认、Host 真改尺寸、运动和收尾。优先隔离几何广播、业务状态与附件的重组，收窄菜单、工具条和侧栏更新。由[转换协调与提交语义](../design/SPATIAL-SHELL.md#transitions)中的统一运动事实驱动碰撞与遮挡，保留重定向及输入终态。复测按 90Hz 预算核查全程逐帧分布和落地首击，不用降画质或延长动画换取数字。

[第三轮四窗复测](../research/device-validation-phase6.md#full-管理模式往返与手势授权)已观察到命中暂停，仍有两扇 Host 逐帧改尺寸的连续长帧与落地恢复尖峰。先按窗区分内容重组、测量与绘制，隔离未改尺寸的内容，核查已提交画面的复用边界；再单独减少终态命中实例重建。保留真实目标帧确认、整组提交与首击准确性。

按[转换协调与提交语义](../design/SPATIAL-SHELL.md#transitions)分开已提交画面、业务内容和空间位姿的更新责任，再把宿主尺寸和业务依赖限制在单窗，最后复用命中实例。按同一时间轴核对主线程双峰、运动过程是否触发正文重排、暂停结束后的实例开销及首击，另查迟到帧、切换中断和关闭的资源归属。

待相同场景对照：四窗中两扇 Host 实际换尺寸、三 Linux 加一 Host 分组记录，分别检查同尺寸与真改尺寸往返、分布于不同工作区及轨道的窗口、零选和部分选择、中途关窗及失败恢复、首次拖动和距离或弯折变化后网格、缩放角与遮挡边缘命中。按方向比较确认后 750ms 主线程长帧、内容准备至激活用时、命中恢复帧和峰值内存，首拖另看，不能由系统帧率或静态代码推定提速。

## 对照范围

依据[空间 Shell 的帧时间与图形内存合同](../design/SPATIAL-SHELL.md#full-窗口的帧时间与图形内存)、[既有渲染专项与退出条件](phases/phase-6-rendering.md)、[窗口预算](../../scripts/AGENTS.md#真机验证次数与窗口预算)。分支 `perf/full-space-memory`，起点 `c408854b9a75`；不改变画质、视距、驻留上限、渲染路径或既有验收状态。

**当前交付。** 同一台 Swan 6.3.1 保留数据对照 Debug `d1eacfb634f8` 和 `af1184455e9f`，最终设备安装后者。SD1、S1/S2 和 SD2/S5 取得 Windows 双通道原始记录，覆盖两种空间静置、局部与整窗更新；S3/S4 的实际改尺寸、最小化、恢复、正常关窗和 60 秒回落已实测。S6 已跑 13 项隔离图像检查，并用 `PhotoEnvironmentDeviceTest` 在独立临时目录完成真实 DA3 深度和 6144×4096 全景生成、像素断言及内存采样。Full 空场宿主 PSS 降低 195.5 MiB，未观察到相近幅度的 Graphics 或 GPU 帧时间下降。实际像素、各阶段数据、退役边界和未测项目见[同机对照](../research/device-validation-phase6.md#同固件-shared-与-full-三窗艺术馆常驻内存)；表中场景是测试设计，不代表已全数通过。

此前主机验证分别覆盖 80 个定向 JVM 用例、36 个 `image-decoder`/`guest-init` 测试和 JNI 导出；另一批 94 项 JVM 有 15 项 `ChineseInputControllerTest` 因主机 Android Main Looper 不可用而失败，不记作输入法通过。当前 Debug 已通过模块边界、窗口排序和渲染同步的定向检查；主机断言、同机 A/B、运行时所有者和头戴体验不相互代替。

## 1. 先把资源归给所有者

|路径与源码入口|已核实的成本或边界|可以区分因果的证据|
|---|---|---|
|Full Stage、输入和交互：`ModelWindowLayers`、`ModelHitPlanes`、`ModelWindowStack`|排序和射线几何跟随视角，即使 Guest 不提交也可能工作。保留坐标变换和稳定排序，按注册维护家族，复用排序和精确整数签名缓冲；未变化时不重建优先级表和逆投影。|S1/S2、H1 比稳定帧和真实操作帧的 Stage/hit 切片、线程 running/runnable/sleeping、GC 与误命中；不是只看 FPS。|
|Host UI、控件与羽化：`ModelHostRaster`、`ModelControlVisual`、`ModelContourMask`、`ShellWindowFrame`|普通轮廓控件无遮罩时不建隔离层，有旧/新遮罩任一有效仍隔离 `DST_OUT`；去掉样本矩阵临时容器。Host 正文原有无效果根复用，叠窗仍有完整着色；隐藏控件解除视频组件绑定后再退役。碰撞几何不是正文纹理。|S2/S3、H1：相同窗口不重叠/部分重叠，比较 `ss.host.*`、mask 生产/栅栏、RenderThread 与帧尾，检查露底、过渡与点击归属。|
|Linux 内容、窗口协议、BufferBridge、Smithay、EGL|Guest buffer → L1 映射及上传或 L0 `wl_shm` → 持久合成目标 → Android Surface/Stage；同一 buffer 的 FD、GL 视图不是天然独立分配。既有 Swan L2 受限；无可靠 Damage 历史/同步不能跳上传或只重绘一个矩形。|S2/S3/S5 记实际导入等级、stride、更新尺寸、吞吐、fence 和 EGL swap；静止、局部更新与全窗运动分别测，不强开 L2、不用软件路径冒充。|
|原生合成与导入：`host-renderer/{backend_impl,tree,linear,feather}`、`wayland-core`、`compositor-host`|FBO 直接分配 GPU 存储，首次真实绘制仍透明清空；未带遮罩时不再往返六个空纹理槽，纯效果帧不遍历 Guest 树。L1 fence 未就绪时在清屏/提交前延后整帧，不让 Smithay 把上一纹理缓存成新提交成功；不再额外强持有至多 32 个旧纹理。退役回收 GL 删除队列、terminal bookkeeping 及无关闭票据的 fence，不能据此推算少 32 张独立纹理。|S3/S4/S5、F1：最后一窗关掉后看尾部回落，0→1→6→0 个遮罩核对透明四角。正常内容呈现成功后才认证用于冻结，不因非阻塞延期上报新内容。|
|窗口生命周期、冻结与空间切换：`ModelWindow`、`ModelHostRaster`、`ShellFrozenFrames`|复用目标几何、按帧号顺序退役；保留两帧及 PixelCopy 租约。活动/候选/待退役目标分别数，冻结长边最多 384，缓存预算 32 MiB、总预约 96 MiB；预算不是已经占用。|S3/S4：改尺寸后立即最小化尤其重要，暖窗或受保护窗不等于已关闭。记录 `ownerTrackedSurfaceTargets`、`desktop.frozenFrames`、业务进程与图形内存的退场斜率。|
|环境、玻璃、透明几何：`PhotoEnvironmentMesh`、`DeskNoteGlass`、导航球、`VideoMaterial`|自产全景 PNG 的可变 ARGB 位图可直接原位应用遮罩，去除一张 6144×4096×4＝96 MiB 的完整副本。便签按 Stage 共享一对 384² RGBA8 颜色图，解析颜色约 1.125 MiB，另有 2× MSAA、深度及 SDK 内部成本未知，不能乘以便签数。透明弧、粒子和窗口覆盖的像素面积会变。|S6、H2/H3：区分加载峰值与头动时的 GPU 帧时间、无接收者与首次/追加接收者；保留双目与现有抗锯齿。|
|图库、截图/剪贴板、模型推理：`SpatialApplication`、`image_jni`、`PhotoEnvironmentGenerator`|密封 FD 的 RGBA 直接读入最终软件 Bitmap，不再经完整 Java ByteArray；隔离解码、长度/stride、seal 与失败边界保持。ORT 输入按行填充原生序 direct float buffer，去除整张 ARGB 整数阵列和整张 RGB 浮点堆阵列。缩放、RGB 平面顺序、归一化、模型及输出格式不变。|S6：校验像素、alpha、深度和实际生成尺寸再比临时峰值。该改动不是每个窗口都减 96 MiB，也不会去掉 GPU/ORT 最终输入存储。|
|文件关联、目录、下载、图标：`managedFileApplications`、`StoreIconDecoder`、`ResourceCacheController`、应用中心服务|“打开方式”同批缺图入口共用一张通用 96² Bitmap，只在未命中时索引安装项。图标解码已有 32 MiB LRU；结果列表若仍持有图标，LRU 预算不是进程总上限。资源包磁盘缓存和 AppCenterServer 主机 HTTP 分块供给不算头显纹理。|S6 区分选择器首开/复用和空闲；安装、下载、编目只在活动时记入，不把 APK/场景压缩包大小当作常驻 RAM。|
|媒体与 Guest 应用：内置播放器、`native/v4l2-codec/codec_device.c`、SRT/Guest、共享服务|Surface/解码队列独立于窗口合成。V4L2 桥按队列分配捕获映射，可能取得 dma-heap 导出槽，另有 I420→NV12 重排缓冲；`REQBUFS(0)`/关闭回收，映射地址空间不等于已提交物理页。单 SRT、单 Smithay，多应用私有堆、Browser 子进程和文件缓存仍分别存在。|S2/S5 按 PID/UPID 区分 Guest 工作集、媒体、Host 与系统；不能把全设备内存下降都算作纹理，也不能用关窗口代替业务进程退出。|
|包事务、文件关联服务、凭据、Guest 初始化、输入桥与诊断|包服务/凭据服务等待请求；部署、包数据库、文件目录、结构化日志与就绪检查有各自生命周期，不是每眼每帧的分配。环境静默初始化与 Full 首次进入可能重叠。|S0/S1 区分启动活动、GPU/SRT 就绪与规则性的稳态调用；不打开私有文件、导出按键正文或把打包工具列为设备帧热点。|
|公共服务已实施的减负|原生 PNG 解码与 RGBA 展开共用一份存储；Exif 2–4 原位翻转，转置仍有目标帧。无 XInclude 的 SVG 不重复解析。Host codec 按连接复用 stride 数组，紧密平面整块复制；媒体关闭释放持有的 Surface 引用而不替所有者销毁。Mesa 归档按 64 KiB 流式暂存后替换；合卷/解包/组件 ZIP 每事务复用缓冲。会话日志、guest-init 的 poll、文件排序/目录扫描、翻译文本与 JSONL 编码减少重复分配，未改变校验、并发、取消或发布条件。|S5/S6；原生像素、Exif/CRC、图标和归档错误分别对照。日志轮转多字节、目录稳定顺序、同 inode 复用与降级错误返回先在主机核对；不为性能测试安装补丁、清缓存或重置 Guest。|

以单张 1920×1080 RGBA8 为例，有效载荷为 7.91 MiB；如果每帧确实完整复制，72 次/秒就是约 570 MiB/s 的有效像素载荷，尚不含行对齐、读写两端和驱动内部流量。这不是当前设备实测。控件的 256×64 拖柄和四个 128² 角合计单份约 320 KiB；256×224 RGBA_FP16 遮罩单张 448 KiB，三张工作图合计 1.3125 MiB，均须与实际创建数量、生命周期、队列和存储类型对应。

Shared/Full 的 Linux 内容重绘与指针命中按引用遍历同一嵌入树，普通根窗不再为计算相对原点重复解析两次布局；呈现完成只取一次子窗快照。对照 S2/SD2 的合成线程及 UI 输入，需保留弹窗优先、模态窗外不穿透、子窗到根窗的提交顺序，不据此宣称 Graphics PSS 下降。

L1 首次导入与后续刷新都按源像素行长上传；紧密和整像素填充行不再为首帧另建完整 CPU 图像，非整像素步幅仍逐行压紧。首帧和新尺寸用 F1 比对颜色、方向、行尾与下一张紧密纹理；S3/S5 只在实际观察到填充步幅的窗口上评估准备时间。上传仍发生，不减少合成目标，不作为全关后驻留的解释。

S6 的照片路径分两项：生成 2D 照片环境时各采样源只保留相邻两条 RGBA 行；以 4096² 原图为例，锐图采样数组由 64 MiB 变为 32 KiB，输出仍为 6144×4096。直接导入 180° 时，请求可变软件解码，只有实际为 ARGB_8888 才原位合成，否则保留格式转换；1024×768 遮罩的临时整数数组由 3 MiB 变为 4 KiB。对同一源分别核对旧新 PNG 的解码像素、导入全景透明过渡、非标准解码格式的回退及取消换景后的回落；把生成峰值、载入峰值和空闲常驻单列，不累加这些不同时刻的节省。

**单面渲染不是内存修复。** 对同一平面，`MaterialCullingMode.NONE` 不意味着从正面看会着色两遍，也不为背面复制纹理；背向剔除只在背向观察时有机会少光栅化，通常不停止 Compose、Guest 提交或 Surface 队列。默认保留背面、双目与透明排序。只有 H3 显示明显可区分的背向片段成本且产品允许背面不可见，才做单独诊断包；纹理重用、存活时间与局部更新应先取证。

## 2. Windows 采集入口与恢复

设备休眠期间只在主机读取源码、CLI 版本和帮助，不执行 `adb devices`、安装、唤醒、启动、连接设备或采集。用户回来并表示可以开始后，先确定唯一 Swan、固件、刷新率、调试包身份和自有窗口清单。设备 ADB 只走 `scripts/adb-linux.sh`；Windows `pico-cli/0.7.0` 的 `perf spatial-trace` 使用同一 Windows adb 和明确的同一序列号。`--port` 是 perf daemon 端口，不是 ADB 端口。先核对 `doctor`、可用存储、Windows 可写 WSL 输出目录和数据源，不能连接时停，不改用户设备设置、不自动升级工具。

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

默认帧项用 `default` 以保留 PICO Stage/Runtime 轨道；内存阶梯用 [`full-space-memory.pbtx`](../../scripts/full-space-memory.pbtx)，1 Hz 进程 RSS/系统内存及设备若开放的 GPU、回收、OOM 事件，不能用该自定义预设替代默认帧剖析。性能场景不同时录屏、不常驻采截图、不高频调 `dumpsys`。内存快照用 [`full_space_memory_snapshot.py`](../../scripts/full_space_memory_snapshot.py) 的 `--local -s`：Android 16 的非 local 进程详情可能主动 `Runtime.gc()`；Stage 查询也有 Main 成本，仅在动作边界或稳定段外进行。无权限、字段缺失或宿主 PID 已退出分别标未知/不可用/已退出，不按零占用处理。

## 3. 场景、预算和判断

A 为改前、B 为本分支 Debug。优先同固件、同配置/工具链可追溯产物；现存改前 APK 已做本地字节快照，不能仅凭 APK 在修改前存在就断言对应分支基点。记录安装包 SHA、签名、源基点/改动状态、设备已装资源 split、环境供给、场景、Guest/Host 窗口及实际像素尺寸。不能证实版本间仅有本轮差异时标为版本对照，不报告因果收益；需要受控归因时从同一基点同工具链构建对照。按版本集中采集、最多一轮基线和一轮修订；不每项来回装包。覆盖安装仅 Debug、保留数据，换包会结束当前会话，待用户工作已保存后才换；签名不匹配、资源版本不一致、需清数据或更改用户环境即停。最后保留 B。

|项|谁操作 / 采样时间 / 预算|实际动作、观察与可否继续|
|---|---|---|
|S0 预检和参照|Agent；无新窗口，15 秒|记录电源/热状态、实际 Hz、固件、资源和 PID 树；固定环境、刷新率及其它应用状态，不改频率。校验 Windows 通道、meminfo 数值和实际帧轨道；无可比基线可做定位但不出百分比。|
|S1 首入和空闲|Agent；默认 45 秒，进一次 Full|从已就绪 Shared 留 5 秒参照，进 Full，首帧后观察至少 30 秒；记录冷/暖手势档案、静默准备是否结束、Stage 首次更新、分配等待及 GC。稳定段另报，不能把首次加载平均进日常 FPS。若平台要求亲手确认进入，仅该操作改为单独 ask。|
|S2 多窗阶梯|Agent；内存 90 秒，最多 3 个自有业务窗|复用内置 Host 界面；依次用正常入口打开固定尺寸的安静 Linux 窗，然后同类第二窗，再加入一个不同应用以区分窗口和进程。每次等首帧及队列稳定、至少 8 秒再变更，记开前/每级后/关闭态，并记录同进程还是新 PID；已有自有窗算入上限。用生命周期计数、PSS/RSS、Graphics、可用内存算每增加一窗的增量，不用不同内容平均推出线性上限。|
|S3 尺寸、遮罩、退役|Agent；默认 40 秒，复用 S2|`model_workspace_resize` 对真实自有窗 `begin`→`preview`（width/height）→`end`，同窗小→大→稳定；随后变更尺寸后立刻最小化，再恢复。对比 Host/Guest `active/candidate/awaitingRetirement`、首个正确尺寸帧、GPU fence/swap、输入和遮罩旧态；可控的重叠/分离用现有桌面命令，真实射线/双眼另见 H1。|
|S4 驻留、冻结、退出|Agent；内存 90 秒，不加窗|`model_workspace_desktop` 的 minimize/restore、切换可见成员；一次切换中反向，等事务完成；按自有 ID 关闭并退出 Full。t=0/5/30/60 秒快照和 1 Hz 曲线。区分过渡峰值、warm/模态/播放保护、业务未退出、已退役和驱动延迟。单次高水位不叫泄漏；同状态一次受控复验仍增长且所有者/FD 对应才追引用。|
|S5 更新面积和解码|Agent；默认 40 秒，复用一窗|同一尺寸静帧→受控局部更新→全窗滚动或已准备的固定片段，之后暂停/最小化。分别看 Smithay 导入、内容重绘、present、GPU/CPU 和恢复最新帧；媒体用同编码、尺寸、路径，区分原生直配与 Guest V4L2，不把两者作为同一自变量。若 Guest/媒体不是问题来源，不另开整套播放矩阵。|
|S6 大位图、照片和缓存|Agent；按触发分开预留 30/90 秒，不增加业务窗|仅用合成 PNG/透明像素和自有照片夹具：现有 `image_decoder_gate` 检查隔离与最终 Bitmap；对照同图同尺寸生成深度/全景、加载自产环境一次、退出恢复，按文件维度/解码像素验证输出等价而非只看成功。用同一文件选择器打开/关闭验证通用图标、默认项与复用。无需用户提供个人照片、剪贴板、目录或新装环境；素材或入口不可用则记缺口。|
|F1 原生帧正确性|Agent；默认 30 秒，复用一自有测试窗|用可识别帧序与透明边角验证 L0/L1、resize 与同尺寸新 Surface 后的首次帧及冻结；在具备可控 producer fence 的诊断夹具上使根或子面 fence 晚于 5 ms 且不再提交，核对未就绪时不产生新回执、就绪后重试同一 commit、呈现新序号。没有可控 fence 时自然事件只能作观察，不把普通播放通过当作延期覆盖，不在产品里伪造 fence。|
|H1 实际拖动与点击|用户；默认 30 秒，两个自有窗|准备好后正视两窗，约 5 秒保持、15 秒缓慢拖一窗横穿另一窗、放手并点重叠处前窗，然后保持。用户只做手柄动作并指出是否卡/穿透/黑；Agent 对齐 hit、mask、排序/提交和两眼显示。|
|H2 便签玻璃与头动|用户；默认 30 秒，只加一个自有便签|先由 Agent 记录同环境无便签参照；本项面向带玻璃便签，5 秒静止、15 秒小幅左右转头、最后回正静止。比较同窗 GPU、头动时的捕捉与静止恢复，目视闪烁/滞后。多便签仅在出现与数量相关的未解释增长时追加，不降低 MSAA 充当修复。|
|H3 透明覆盖与正背面|用户；默认 30 秒，用现有平面|安全站/坐姿，不要求绕实体行走；可用现有窗口旋转使正面→侧面→背面，各停约 6 秒并回正。记录可见性、透明/排序、双目缺失及帧尾；无法安全调整则跳过。这个版本的正背面对照不能证明改为 BACK 的收益；仅在热点支持时单独做 NONE/BACK 单变量诊断，不混入其它改动。|

执行顺序为 S0→S1→S2 建立自有窗口组，S3/S5/F1 复用；需要人工的 H1/H2/H3 使用同组，在关窗前按热点选择；S4 最后统一退场。S6 是独立资源峰值实验，不把环境生成/模型推理混入稳态帧样本。S0 首轮即检查系统 Trace 元数据范围；默认预设可能带进程名/命令行等系统元数据，只在不含私人会话的测试环境采集，原始 Trace 保持本机私有，不导出这些字段或公开上传。

S 项由 Agent 执行，不让用户代点菜单、查 PID 或抄日志。H 项每项分别用 `ask`：说明只需做的动作、窗口、时长、是否录制、结束姿态，以及“不方便/暂停”选项；默认选**尚未准备**，不因超时开始。用户答“准备完毕”后的下一次工具调用就是该项目已准备好的 Windows `start`，不再查帮助、等待二次确认或更换场景。动作前几秒保持原位，给 start/daemon 留真实前导；重叠区不够时标无效，不猜测时点。记录系统 uptime 和动作边界，按预算定时 `stop`，先检查数据再决定下一项。用户离开/取消立即停，清理只针对自建资源；保留原窗口与设置。

### 3.1 Shared Space 独立对照

Shared 的 Linux 窗是系统 Planar WindowContainer 内的 SurfaceView，不经过 Full 的网格、背面剔除、羽化和 Stage 拾取。[PICO 容器与空间状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)区分系统和应用的责任。它仍经过 Guest→Smithay L0/L1→每窗合成纹理→EGL 输出。原 S1 的 5 秒只是进场参照，不能用于 Shared 的帧率或内存结论。SD 项安排在 S0 后、S1 前；同一组自有窗跨模式复用，是否已有端点以实际状态为准，不重开来凑数。

源码已减少的工作：`SpatialApplication` 保持防误触、默认锁定和拖动滚动三个设置 Flow 的身份，不缓存设置值；`LinuxContainerActivity` 的就绪及拖动状态只消费本窗有效变化，候选面板和缩放订阅跟随实际使用，保留键盘借焦。`WindowLabel` 只在标签输入变动时处理字符串；指针坐标复用暂存、普通键不再构造修饰键过滤列表；无效尺寸重复上报不再复制 sizing。未更改系统容器、帧率、像素格式、媒体队列或 Surface 回执。不据这些改动给 FPS 或图形内存收益。

|项|执行人、样本与操作|比对和停止线|
|---|---|---|
|SD0 系统与 Host 空闲|Agent，默认 30 秒，无新业务窗。保持 Shared 主窗口、环境及其它应用状态固定；分开记录首帧和静置。|对齐应用 Main/ViewRoot/RenderThread、SurfaceFlinger 和 PICO runtime 的实际轨道，记刷新率、热状态和基准内存。系统重复呈现不能算 Guest 新帧；无 GPU 时间戳则不报告 GPU 执行毫秒。|
|SD1 多窗与回收|Agent，内存 90 秒，最多与 S2 共用三个自建窗。开一个静态 Linux 窗、同类第二窗、再一个不同应用；每级至少等 8 秒并确认就绪。采集开前、每级后及关闭后的 0/5/30/60 秒；60 秒尾样可留在录制后。|对照业务注册数、实际 SurfaceView 端点、有效缓冲像素、Host/Guest PID 和 PSS；窗口移除不代表 Guest 或系统队列已释放。保留 SD2/SD3 所需两窗，仅关多出的第三窗观察边际回落；测全退场则在同模式补最后尾样。跨到 Full 时如仍有保留窗，标为带窗切换，不与 S1 的空窗段合并。不动用户窗口。|
|SD2 同窗更新、焦点与恢复|Agent，默认 40 秒，复用一个业务窗；同内容和尺寸：静止→固定局部更新或滚动→静止；复用第二个自有窗切换焦点或正常前后台，不用 debug 强钉可见级别。若只能获得焦点变化，不冒充隐藏。|按实际 visible/focused/hidden 分段，记录提交、L1 等待/上传、内容重绘、EGL swap 和系统合成；再在 Full 用同内容复测。无可比频率/更新面积就拆成独立场景。固定画面没有新提交不算掉帧，失焦仍可见不等于应停更。|
|SD3 多窗输入与状态隔离|Agent，定向正确性 30 秒，复用两窗。在自有编辑器切焦，输入固定测试拼音夹具、开关 PC 键盘或恢复已有候选；另一窗改标题/退出时核对本窗就绪与标签，恢复焦点后继续操作。|确认候选及按键投递给正确窗口、同名标签只在实际改变时更新、已有内容不被加载层重新遮住。平台未产生真实触摸板历史事件时不声称覆盖该输入；不采用户输入正文。|
|SH1 系统边框拖动/缩放|仅需真实系统手柄操作时才由用户执行；30 秒、复用一窗：先静止 5 秒，用 Shared 的系统边框放大再缩回一次，松手静止，观察闪烁、黑边、正文恢复及输入。预先准备 Windows 参数，逐项 `ask`，收到“准备完毕”后紧接着 `start`。|区分 WindowContainer/View 外框、SurfaceHolder 缓冲和 Guest 提交尺寸；固定分辨率应用只改变外观时不应按 Guest 重分配归因。结合窗口 resize/重建、首个正确像素、队列峰值与稳定后回落；不能用应用内模拟 resize 替代系统动作。|

使用第 2 节同一 Windows `pico-cli perf` 入口，场景 ID 换为 `SD0`、`SD1`、`SD2`、`SH1`；结果仍在项目 `tmp/full-space-perf/`。修订 Debug 在阶段边界以 `python3 scripts/full_space_memory_snapshot.py "$session/shared-after.json" --serial "$SERIAL" --shared` 读取注册数、逐端点 View 尺寸及有效 SurfaceHolder 像素，不解析标题、输入或截图；注册数是业务窗口数，不等同于活动 Surface 数。没有该 Debug 接口的改前包只采双方共有的系统轨道及无选项内存快照，新字段记缺失；不为对照启动 Full 的 Stage 探针。此前 [Shared 固定分辨率游戏的实际拖框记录](../research/wine-capability-delivery.md)也说明三种尺寸不能混为一谈。

**区分空会话和窗口残留。** 同一版先采集空窗，再经正常入口启动 Smithay/SRT、不打开 Linux 窗，记录 Graphics PSS、Native Heap 和实际端点。随后同一 PID 跑 SD1，全关但保留会话采 0/5/30/60 秒，最后单独停止本轮运行时再采。不能把停会话后的下降全归给旧纹理。开窗与退场按实测热状态分组；稳定热态可以做所有权、生命周期和同热态诊断，不与冷态混算或承诺正常温度的帧率。系统实际进入临界保护或终止负载时不绕过保护。

不因 Shared 失焦就统一降帧，不假定完全遮挡能从应用侧可靠获知；系统合成、持续重绘、上传带宽或常驻目标哪项占主导，由本项数据决定。若 L1 或 Guest GPU 确占主导，才推进[厂商 Vulkan 与呈现桥的可行性实验](../research/technical-route-analysis.md#android-厂商-vulkan-能否用于-guest)，不与本分支其它改动混做一个 A/B。

## 4. 分析、取舍与停止线

- 帧：按真实显示 Hz 取 `1000/Hz` 毫秒预算；分别给 Stage 主线程、RenderThread、Smithay、Runtime/compositor 与 GPU 的 P50/P95/P99、超预算帧/有效样本、最长慢帧的 running/runnable/sleeping、同窗对应的 GC/Binder/fence。把 fast-perf 的应用 FPS、显示端补帧和派生 GPU 指标分列；SDK `endSpatialFrame` 睡眠不直接判为 GPU 执行，View `gfxinfo` 不能代表整套 Full。
- 内存：稳定段区间/中位数、动作峰值/发生时点、关闭后回落和每个已知进程、每个窗口的边际值。Perfetto `process_stats` 为 RSS 类，不是 PSS；`--local` 内存快照给 PSS/RSS，不把 Graphics 加到总 PSS、不把 memfd 的多个 fd/mmap 当多张纹理。硬件允许才读进程级 GPU、dma-buf 导出者和可见 inode/size 去重；全系统占用、应用归属和 Surface 的逻辑像素分别列。拿不到驱动计数就报告不可见，不刷 root、不按帧数猜三缓冲、不把 RSS 或预算写成 VRAM。
- 安全与有效性：采性能元数据，不收标题、URI、输入或文件正文；验证场景是否真实呈现时，在计时窗口之外单独取自有测试场景的图像，仅留本机。刷新率或热状态变化时分段，缺轨道标未知；一次 A/B 无法与正常波动区分的收益标“不确定”。尊重平台温控、内存保护和用户中止，不以“不能对比冷态”代替对已授权功能与资源回收的实测。
- 决策顺序：先看相同场景的 P95/超预算帧和退场曲线，再按异常时间窗确定负责层。GPU 片段受限再试透明覆盖/遮罩保守裁剪；上传占主导先补可靠 damage 历史及 stride/同步证据；稳定多窗出现与非活动目标等比的常驻，再针对资源所有者缩短寿命。收益与画质/命中/首帧/恢复同时成立才考虑默认启用；没有证据不全局降画质或缩队列。

依据：[PICO 6.2.8 SceneCapture 抗锯齿](https://developer.picoxr.com/spatial-api/6.2.8/spatialpack/core/com.pico.spatial.core.ecs/-scene-capture-component/anti-aliasing-mode.html)、[Perfetto 内存计数](https://perfetto.dev/docs/data-sources/memory-counters)、[GPU 数据源](https://perfetto.dev/docs/data-sources/gpu)、[Android 16 服务端内存命令](https://android.googlesource.com/platform/frameworks/base/+/android-16.0.0_r1/services/core/java/com/android/server/am/ActivityManagerService.java)、[ActivityThread 进程内详情](https://android.googlesource.com/platform/frameworks/base/+/android-16.0.0_r1/core/java/android/app/ActivityThread.java)、[ORT Java 张量及直接缓冲](https://onnxruntime.ai/docs/api/java/ai/onnxruntime/OnnxTensor.html)、[历史 Full 长帧对照](../research/full-stage-frame-pipeline.md)、[首次 Full 与 GC 的既有设备记录](../research/device-validation-phase6.md#full-进场后手势档案加载与-gc-卡顿)。

## 5. 跨模块静态性能一轮

目标是减少可证明重复、且可按原输出局部比对的工作；不以改输入时机、跳过就绪检查、降画质或调整缓冲回执换收益。按[帧时间合同](../design/SPATIAL-SHELL.md#full-窗口的帧时间与图形内存)先对照稳定状态与变化过程；历史真机证据只约束相同固件、场景和路径。

|落地项|覆盖与边界|验证|
|---|---|---|
|Full 的优先级快照、自由窗稳定叠层|仅排序输入变动才重建快照；没有容器策略、交叉淡入且次序等同时不重新对齐列表。距离、吸附组、遮挡和置顶变更仍按原顺序处理。|比较稳定多窗的主机分配；回归吸附组、置顶变更、反向淡入、快照并发读与撤窗。|
|Shared 的输入法候选层|编辑坐标、候选和键盘会话读取限制在独立候选子组合，不改变原生侧栏、候选位置或输入协议。|编译、样式与候选布局/键盘路由规格；实际候选浮层单独复验。|
|Guest 混音频谱|仅实际收到全零 PCM 且有频谱订阅时跳过傅里叶变换；保持原静音发布、恢复、反相立体声与输出播放。|比较逐频段相等的静音和非静音输出，检查空闲与分块读。|

仅在决定是否改变帧合并、驻留或探测周期时才采最小真机证据。Windows `pico-cli perf spatial-trace` 使用 Windows ADB，经 WSL 互操作；所有 Trace、统计及派生报告只存于项目 `tmp/`，不使用 Windows 落盘中转。未采到同版本、同场景的数据，不报告头显 FPS、PSS 或体感收益。

本轮 7 个测试类的 64 项 JVM 规格、模块边界、Shared 相关 SpatialUI 样式及 Debug 打包通过。主机局部 A/B 隔离层序分配及频谱处理，不含 SDK/GPU；固定 PCM 样本各频段输出逐位一致。原始结果在 `tmp/static-perf-pass/`。Swan 6.4.0 可达，常亮但应用未运行时热等级已为 3；保留数据覆盖安装，未启动或开窗、未采集 Trace。安装回执不证明出窗、候选输入或实际帧时间。

### 后续取证顺序

|范围|静态审计决策|会改变决策的最小证据|
|---|---|---|
|Full 帧循环与输入|优先分离 `ModelHitPlanes` 在签名早退前的几何采样和真正的重建；`ImmersiveScene` 的鼠标事件与帧时钟还会重复生成悬停排序、附件分组。只复用不变的数据，不降低跟手频率。|同一窗组静置和移动的 `ss.hit.tick`、命中签名的命中率、鼠标事件数；[历史三窗记录](../research/device-validation-phase6.md#有界-cpu驻留采样与缺失的帧证据)只用来排优先级。失焦/模态期间的按键配对另作功能核查，不夹在性能重构里。|
|Shared 容器与切换|键盘真实开关及侧栏 Adaptive 子窗的提交属于交互成本；首帧、窗口焦点、热区及恢复机制保持。不能用加驻留延迟或留下透明大窗代替优化。|复用当前窗口，一次键盘开关及一次侧栏展开。区分申请→attach、真实 Surface 提交和焦点交还；同坐标的 `RectF` 已按 Android 的坐标相等语义比较，不再加第二层检查。|
|Wayland、Native 合成与 L1|根窗与子面在同一批有多个有效提交时可能重复执行整棵树；只把“按根合并同批”列入验证，不动 L1 全帧刷新、缓存容量或 fence。|一个稳定带 popup 的窗口：对同一根统计有效 commit、FBO 重绘、`swap` 及首帧回执；有 Fence 等待或缓存抖动才分别查 `l1_fence_wait_us`、`l1_allocations`/`l1_refreshes`。|
|环境、透视与小组件|静止开口复用已提交的网格；开合动画仍在 Main 重建开口网格，多个开口还更新模型遮罩的描述符纹理。照片羽化复用原纹理但多提交一份穹顶；不能据此断言片元开销翻倍。场景接触索引在入场完成前构建；桌板点阵仅在拖动和有效候选时重建。|先对同一开口比较动画与静止，分开计网格构建、纹理上传和 GPU；分别核对内置场景、照片局部羽化及多个开口的双眼边缘。只有进场耗时受索引影响才改加载时序，保留首次拖动的实际接触。声环调色成本单列。|
|PRoot / Linux / PipeWire|单 PRoot、单 Smithay 已满足；既有真机数据表明密集文件调用的低层成本主要是 ptrace 停点，不凭理论再改 syscall。D-Bus 与音频冷启存在重复启动短探针，但不能缓存掉已要求的真实认证。|只在同一冷启里数探针进程并记录认证延迟；若应用提交走 L1，PSS 与上传时间单独观察，不把前两者归为 Guest 初始化。|
|Windows 应用 / XWayland|当前供给 `261204` 沿用 QEMU linux-user → Wine WoW64 → DXVK/Turnip，直接进 Wayland；不启动 XWayland，不以 Box64/FEX 参数调不存在的路径。前缀准备与业务退出码仍分开。|实测一个相同前缀和内容的启动，按 QEMU、Wine、DXVK、Wayland 分段；任何 WineD3D/EGL 环境问题须用 x86_64 入口独立证实，不改既有发布制品。|
|应用中心与冷启动|目录刷新可重复扫描 desktop 与 pacman，本地服务不是后台定时扫描；优先单次合并本地索引。分卷已校验的完整归档再复制到第二位置并读取，应审查能否把同一归档交给解包，不减少任何摘要覆盖或破坏续传/并发。|同一个临时测试目录，用本地小样核对文件读取/写入量、校验失败、取消、重复缓存与索引输出；无需为此抓 GPU Trace。安装中断恢复的主线程目录清理另外测试，不挪动现有锁和恢复时序。|
|文件、媒体、隔离解码与服务端|媒体队列复用、图像的最终 Bitmap 直接写入、服务端流式下载已经存在。隔离解码的输入摘要是否是热点需与实际拒绝缓存收益、共享缓冲和失败语义一起对照。|同合规图像分辨率、同隔离进程配置，分开测摘要、实际解码及结果交接；不记录图像/剪贴板正文，不降低已有保护。|

## 6. 本轮菜单取证与既有线索复核

优先验证已经报告的[空间管理菜单](NAVIGATION-QUICK-CONTROLS-PLAN.md#空间管理菜单的逐帧开销)。Stage 帧钟驱动开合，二级常规翻页时长 280ms；没有找到该菜单的独立帧率限制。报告的卡顿仍不能仅从代码归因。Trace 区分点击同步工作、选窗候选、布局/绘制、Stage/命中、合成器和最终显示帧，首开与重复打开分列。

跨版本复核：稳定窗族快照、自由窗叠层、Shared 候选层隔离和全零 PCM 优化仍在。Full 命中规则加入物品深度判定，旧三窗分位不代表新版；未变签名早退仍晚于几何采样。Wayland 子面提交/整树重绘链未改；透视静态复用及开合重建仍在，物品材质变动后需要重新测；默认 GitCode 下载改版后分卷整包复制及目录重复扫描仍存在，I/O 先用本地小样分析。旧真机数字只能排序调查，不当作当前基线。

首轮在同一环境复用 Vim 和两个终端，由用户操作，Windows `pico-cli perf` 负责开停；采集和派生数据只存项目 `tmp/full-space-perf/`。新增一轮时优先保留同一窗口数量、环境和设置，单独记录进入选窗、实际点击确认及随后真实窗口过渡；不将没走到确认的静置或启动烟测拿来比较。热等级为 3 或两组状态不一致时不作帧耗 A/B。

三终端实测见[真机记录](../research/device-validation-phase6.md#三终端的-full-空间管理翻页-trace)。先去除碰撞实例的重复变换、视点重复投影和中间分割分配；外框缩放时菜单页固定按最终尺寸测量，保留实际玻璃命中与裁切。为新的确认阶段新增 `ss.nav.members.confirm`，用于区分请求／提交与随后实际三窗位姿过渡，不将它冒充后续动画的完整帧时间。

同轮收敛的独立路径：Shared 候选层单独读焦点，侧栏只订阅实际需要的开关；Wayland 借用已解析的表面和窗口归属，不修改批处理、首帧发布或 fence；媒体 FFT 查表跨订阅共享，运行时 IPC 和 PipeWire/MPRIS 读取复用暂存；重用未变化的透视描述符和声环顶点计算；应用中心刷新共享 pacman 枚举，未订阅校验进度时不反复查询文件长度。保持应用包下载摘要覆盖和恢复副本，保留 SRT 会话、麦克风和目录更新语义。

本地文件分发的同一请求共享最终路径状态，用于保留符号链接拒绝、普通文件判断及区间响应大小；ETag、目录快照、公开 OTA 摘要与既有流式输出不改。

APK 的 Wine 启动入口对未变化的 DXVK 所有权标记不重复原子写回，保留实际 DLL 修复、初始化返回值以及别名转换时的真实写回。沿用当前受管前缀保护和完整补丁，不重制已发布成品。

旧版检查：五模块 213 项专项 JVM 用例、本地 HTTP 与 Wine 前缀文件样例通过。扩大检查中输入法 Main Looper、原布局控制器规格和包内错误版本断言仍有失败，未修改契约或测试。旧版终端出窗不证明新版性能。

2026-12-14 对照新版：保留多边形遮挡、跨深度缩放角优先级、自由窗和小组件菜单规则；操作层按实际玻璃高度生成轮廓，纵坐标仍相对固定画布。先检查模块边界、受影响规格编译、定向样式及 Debug 打包，干净安装后由用户检查初装、选窗翻页、三窗确认和遮挡交互。未作同条件帧耗对照。
