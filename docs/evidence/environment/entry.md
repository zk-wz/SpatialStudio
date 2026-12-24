# 沉浸入场、跟踪与切换失败

[场景、透视与小组件](README.md)

## 合并后 Full 入场闪烁回归

2026-12-11 合并752446da后的Debug安装记录01:16:06，B3110、PICO OS 6.3.1、SDK6.2.8。只读用户已执行的12:42入口应用及系统日志：12:42:15.247请求切换，15.304创建Stage，16.236系统开启Stage动画，16.632应用记录entry_environment_frame，16.919记录onboarding_frame，16.958 Stage开启结束，17.250 ImmersionMonitor收到immersion:1.0/spatialStatus:2，17.270/17.280 SceneRecognize通知0.0/1.0，17.641切换提交，17.643 Shared首页开始关闭，17.946关闭动画结束。上次两个容器动画重叠已消除；这次原生沉浸度通知比Stage开启结束晚约292ms，不能证明某一通知帧就是闪屏帧。SDK6.2.8公开StageImmersionListener可监听实际系统变化，而currentImmersionLevel的初始值可能来自配置，本次仅使用事件调整交接节奏。未启动、录制或注入输入；修订后实际系统时间线及光学效果待用户复验。

13:12:09安装后的用户复验仍见闪烁。13:12:53.259请求，53.695附着；54.367系统WSAnimation关闭transition VST、54.368 MRService移除过渡VST客户端，54.370开启Stage系统动画，54.395系统重新开启transition VST、54.397添加客户端；54.719应用背景帧、54.727系统记录Stage已显示、54.965引导真实首帧；55.091 Stage动画超时结束，55.092系统再次关闭transition VST，55.404 ImmersionMonitor通知1.0，55.686提交和55.687旧Shared首页开始关闭。首帧到交接721ms说明新增沉浸度监听没有延长本次交接；与合并前源码相比，Stage入口、环境Portal、场景附着及首帧函数未因合并改变，旧720ms交接并未丢失。系统在应用首帧前存在约28ms原生过渡状态关闭→开启的窗口，这比首页退出时序更切合用户报告，但没有光学像素证据；不表示整个视频流一定关闭。公开SDK的Stage样式及沉浸度初始值在打开时确定；[官方容器说明](https://developer-cn.picoxr.com/document/spatial-sdk/learn-about-spatial-containers-and-space-states/)区分Mixed/Progressive/Full；不擅自改默认设置，不使用隐藏系统接口。只读已发生日志，未运行或代测。

## Full Space 入场瞬时闪烁的现场时间线

2026-12-11 用户报告每次进入沉浸模式时画面瞬间闪烁，授权本次取证。目标B3110、PICO OS 6.3.1，Debug安装记录00:25:45、SDK6.2.8。只读用户最近一次正常进入的应用与系统日志（头显当地时间）：00:28:43.920发起IMMERSIVE切换，44.333 Stage附着，44.987系统开始Stage开启动画（720ms超时），45.360 entry_environment_frame，45.639应用切换提交，45.640旧Shared launcher开始关闭动画，45.706系统开启动画超时并于45.707结束，45.953 launcher关闭动画结束；用户随后跳过引导，52.552开始载入马达加斯加岛，53.897渐入，54.592正式物品环境帧。说明两个系统容器动画实际重叠约66ms，不能仅凭此认定闪烁帧来源。原系统Stage仍Progressive、默认100，SDK6.2.8公开StageImmersionManager只读、StageParamsUpdater无公开更新方法。ADB screenrecord返回空MP4，系统日志明确Failed to create a mirror for screenrecord；该固件screencap未列空间捕获参数，已删除空录像和设备临时文件。未触发会关闭用户现有窗口的切换，未取得像素证据，未进行试探性改动或重新部署；待用户确认闪烁位于初始Stage切换还是跳过引导/场景渐入并提供系统录屏，再在对应层修复及最小复验。

用户确认闪烁发生在进入沉浸前、旧首页退出前。进一步只读用户设备事件显示00:21:47.642 Stage开始开启、48.196旧首页开始关闭、48.362开启超时（重叠166ms）；00:39:16.900、17.457、17.621同序（重叠164ms）。由此确定交接动画存在可重复的并行路径，不是环境渐显重叠；尚不证明闪烁的具体像素或系统唯一根因。产品修订见[入场定位与修复](../../plans/navigation/navigation/entry.md#入场瞬时闪烁定位)。00:42:56 Debug保留数据安装后，用户复验反馈效果明显改善；无实际录像或新的交接时间线，未断言完全消除。

## Full Space 入场头部追踪超时

2026-11-25 用户报告 Full Space 无法进入。只读头显现有 Debug 日志和 Android 退出记录。17:29 的入口完成，17:36:36 与17:36:49 两次入口均记录 `attached`、`hmd_sample`，随后约8秒记录 `workspace_switch failed/IllegalStateException`。首帧追踪状态分别为 PENDING/SUPPORTED 和 STARTED/SUPPORTED，均无当前会话回调。超时后的回退状态为 NOT_IN_FULL_SPACE，Stage 分别已运行680、704帧。崩溃缓冲区没有本次异常，17:37:05 进程退出原因为 PACKAGE UPDATED，当前安装后尚无新入口记录。目标设备当前显示版本为6.3.0。

源码确认失败停在首页定位前的真实头部样本等待，未进入首页首帧及就绪流程。模型选中角标及长按旋转依赖实际选中实例，入场时尚未创建或驱动这些视觉资源，追踪注册和入场门槛在本轮模型变更中未被修改。此前也记录过相同 HMD 无样本超时及后续成功入口，现有证据不能确定此次追踪缺失由哪次改动或设备状态导致。保留真实回调及首帧要求，未以占位位姿、延长超时或回退模型功能替代定位。当前最新安装待用户重新进入确认；本轮未启动或执行设备测试。[原入场就绪合同](../../research/workspace/immersive-workspace.md#进入就绪与空白边界) · [SDK 6.1.9 DataProvider.start](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking/-data-provider/start.html)

## Full Space 设置入场闪退

2026-11-24 用户报告进入 Full Space 即闪退。只读既有 `logcat` 崩溃缓冲区，确认 SpatialStudio 主线程报告 `Vertically scrollable component was measured with an infinity maximum height constraints`，调用链有两层竖向 `ScrollNode`。核对 SpatialUI 6.1.9 本地制品，`SideNavigation` 内部以传入的 `ScrollState` 调用 `verticalScroll`。新设置窗的左栏外层重复安装了纵向滚动，给内层传入无限最大高度。复验状态为待验证。[实施 Plan](../../plans/navigation/navigation/environment.md#设置居中入场)

设置左栏已去掉外层滚动，原 SDK 组件在左栏视口内滚动，滚轮缓动接同一状态。定向样式、模块边界、差异、TODO 和 Debug 构建通过，已保留数据仅安装到头显。原故障复验待用户手动执行。

## Full 进场后手势档案加载与 GC 卡顿

2026-11-18，用户授权 Perfetto 采集并亲自操作。设备为 PICO Swan B3110、Android 16/API 36、固件 build 20261113034845，Debug 主包沿本地 testing 供给。首段 45 秒采集在 Full 已经运行时开始，只用于辅助判断。重采通过项目 ADB 先让 Perfetto 确认启动，用户从 Shared 进入 Full，未启用窗口管理模式，拖动管理及控制面板并确认明显卡顿，用户通知停止后结束采集。第二段长 82.882 秒，记录进场前至恢复后。未清档、改代码、安装或由 Agent 操作窗口，无 Release 专项。

第二段 trace 第 9.515 秒启动 Full Activity，第 9.796 秒进入首个 Stage 更新。首帧后 30 秒出现 15 个超过 100ms 的 Stage 更新，主线程 21 段分配等待 GC 合计 13.119 秒。最长 Stage 更新为 3712.026ms（slice 749207），其中 3066.419ms 为四段分配等待，另 629.965ms 为该线程执行分配触发的并发标记压缩 GC。后续 15 秒 Stage 平均 5.887ms。设备日志显示 Java 堆从进场前约 12 MiB 升至 255/256 MB，随密集 GC 结束回落。命中平面更新包住最长帧中的 GC 等待，不能将其总时长归入碰撞计算或 GPU。

右手开关无已保存设置，使用默认关闭。设备四组个人录制合计 64,356,881 字节。进场初始化 HandGestureProfiles，IO 线程全量读 JSON 并保留解码后的帧和关节对象。Trace 记录该线程加载 GestureProfileCodec 及 JIT 编译 readCase，同窗有持续分配和 GC。全量反序列化是最符合现场的分配来源，未采 Java 分配调用栈或做单变量对照。14:49 的重训包保留了此前积累的 49 条个人录制，安装后再次启动触发已有加载路径；证据不足以把该加载实现归到最近半小时的某个提交。证据保留在项目忽略目录 `tmp/full-regression-1118/`，装置上的本轮临时 trace 已清理。

修订版已将环境显示帧、权重和档案索引准备、常驻控制窗创建接续，并把实时指形处理与全关节诊断采集分开。Debug 构建和模块边界检查通过，已保留数据仅安装。主机索引与回放结果见[实施Plan](../../plans/gestures/HAND-GESTURE-ENTRY-PERFORMANCE-PLAN.md)。修订版头显运行和 GC 对照仍待验证。

---

[前篇：便签本、撕页与首次放置](notes.md) · [后篇：常驻场景与沉浸度](immersion.md)
