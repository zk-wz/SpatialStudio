# 三窗显存、提交与局部更新（2）

[沉浸空间的绘制与层序](README.md)

## Full新窗瞬时轻顿控件初始化静态交付

2026-11-05，P6-039/P6-049。用户复验单窗更新范围收窄后确认卡顿明显减弱，但新窗出现瞬间仍轻顿；原故障保持开放，没有残余轻顿的新Trace。本批继续静态减少创建路径：拖动条与两角标借用Scene持有的两张精确尺寸Mesh，独立Surface/材质保持，每窗口不再重复创建三张控制平面；私有HardwareRenderer和RenderNode在原串行队列首次实际绘制时构造并在同队列退役，Host共享Compose节点仍由Main捕获/提交。依赖、关闭前未绘制路径及未证明项见[实现依据](../../research/graphics/frames/windows.md#新窗瞬时轻顿的控件初始化修订)。

加载Linux工具链与Java代理，assembleDebug、checkModuleBoundaries及spatial-window-host的compileDebugUnitTestKotlin通过；首次dex中间目录删除失败后，确认没有并行Gradle包装进程并重试成功，没有清数据或启动应用。javap静态确认绘制器/私有节点的构造在render方法，控件构造及关闭方法不再分配/释放Mesh；统一尺寸常量保持原显示和碰撞规格。规格只编译，未执行JVM或设备测试，本批没有编辑Compose UI或视觉样式。

最终Debug APK SHA-256为797a367f05ad2faaa6e09beef4ce68d75a5930cb18e4d7a2d132cadb5ae8d580，94198238字节；经固定快照scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch保留数据安装成功，设备操作沿scripts/adb-linux.sh。未主动启动应用、Guest或窗口，未采Trace、截图、注入输入或运行测试；此前一次动态授权不扩展到本次。运行与性能待用户手测：按原入口开窗时的剩余轻顿、拖动条与角标首次显示、控制反馈及原羽化保持。实际增益未量化，不写故障已解决；Release及G0～G6不变。

## Full单窗更新范围收窄静态交付

2026-11-05，P6-039/P6-049。按[动态定位](#full新窗全局卡顿动态定位)的App Main重组/遍历证据，用户要求实施收窄单窗变化的影响范围。本批根组合只观察附件成员与显隐结构，尺寸/阶段/Popup/动画布局依赖改由SDK update读取；现有正文、标题分段、附属面板复用稳定内容函数，所属标题文本单独投影去重，按钮及Host阻塞状态按窗口派生。挂载继续完整计算布局，只写实际改变的实体变换/显隐和父节点绑定，并仅对变更叶立即同步；原Main线程捕获、真实commit、GPU/fence、精确命中及Stage逐帧同步保持。实现、官方依据与缓存清理见[静态实施](../../research/graphics/frames/windows.md#单窗更新范围收窄的静态实施)。

加载scripts/lib/linux-common.sh并配置Java代理后，bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries :spatial-window-host:compileDebugUnitTestKotlin --console=plain通过；规格只编译，未运行JVM测试。四份改动Compose源码的定向SpatialUI样式检查0错误/0警告，TODO及diff检查通过；没有新增视觉、颜色、材质或组件规格。SDK为BOM6.1.9，工程未提供.pico-env.json，中文llms读取失败后使用版本匹配的公开API文档及编译核对。

固定Debug APK SHA-256为8b697d871762728802359e0aad3d4e43965dc54fba81ad03b368d14236954520，94196202字节。使用scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch保留数据安装成功，设备操作沿scripts/adb-linux.sh；供给沿用当前Debug本地testing与已发布固定环境成品清单，本批没有变更Linux环境或应用包。此前授权的一次动态复现已完成，本次未主动启动应用、Guest或窗口，未注入输入、采Trace、截图或执行主机/真机测试；Android Release不在范围。

待用户手测：在Full保留可观察的已有窗口，经正常应用中心打开Firefox，确认原新窗加载时其它窗口的停顿是否减轻、新窗正文和标题完整；按正常使用检查缩放后内容/输入恢复、最小化再恢复，以及所属菜单或附属面板的定位和淡入淡出。不要求批量开窗或追加完整矩阵。仅编译及安装成功不代表原卡顿已解决；运行行为、实际像素和性能均待验证，Release及G0～G6保持原状态。

## Full新窗全局卡顿动态定位

2026-11-05，P6-039/P6-049。用户报告Shared打开Firefox正常，Full新窗刚加载时其它窗口一起卡顿；本会话授权一次动态测试后，Agent在已运行Full/单PRoot/Smithay中，经应用中心原StoreController启动Firefox一次并有效采集30秒，用户确认“看到了明显卡顿”。设备为Swan/B3110、PICO OS6.2.0、Android16/API36，固件build为20261030112520，Spatial BOM6.1.9；Debug APK SHA-256为563b42b47579bf3330c32c917bbab75a89991d2c2bd941b367e45d4637e931ee。没有Shared同期对照、应用重启、清数据、Release或额外开窗矩阵。采集准备阶段前台perfetto进程就绪判断错误，产生一段未开窗录制；修正为查询真实服务状态后才执行唯一一次Firefox复现，准备段没有用于归因。

有效Trace SHA-256为aef542c097c1f060be65b40c0d501510ee7108b05ec55da1211b048e6cabd106，218886284字节，时间范围13525881070256～13555821644307ns。正常打开请求在设备uptime13530.16s发出；调用回执为Command:TimedOut，但采集结束时同一新窗已有真实contentFrame、1973×1350目标及targetsCreated=2，不能把该回执写成未出窗或单独证明失败。用户实际确认本次原故障出现。Trace同时有7次真实鼠标释放，不能把整段所有慢帧归为开窗，也不能推导Firefox或任一应用的固有性能。

手工按upid3/utid7绑定当前App Main，排除嵌套resynced doFrame后，外层2023帧平均7.413ms、最长96.627ms，37帧超13.89ms；20个有工作区composition的帧平均60.061ms、19帧超预算，其它2003帧平均6.887ms。代表帧495807从13534542501398ns开始，持续96.627344ms，其中Running73.291ms、Sleeping18.598ms、Runnable合计4.737ms；Recomposer重组18.742ms、后续traversal65.351ms，后者含15次View绘制、11次measure和10次layout。另一开窗附近279190帧92.251ms，重组15.412ms、traversal64.293ms。父子耗时不重复相加，draw计数不等于独立窗口数量，也未证明全部旧附件均被重建。

当前主要已量测机制是共用Main上的工作区/附件UI更新放大，Stage tick也在该线程，足以牵连已有窗口的场景更新；具体是哪项状态反复触发仍未单独干预确认。已沿Binder flow核对WMS服务端，代表调用约1～2ms，最长帧23次Binder共5.081ms，未见服务拥堵；相关GC暂停重叠最大0.044ms、最长单段Runnable0.380ms，不足以解释主要长帧。ss.host.sync全段峰8.915ms，在37个超预算Main帧内仅一次0.404ms，没有支持它主导本次70～96ms帧的证据。建议优先静态收窄窗口/面板观察范围及Attachment更新事务；不据此修改Guest、保护配置、画质、fence或RenderNode Main所有权。

工具边界：复用PICO CLI0.6.1/public、Profiler0.2.1及既有Trace Processor；doctor仍报告全局PICO_HOME/SDK发现缺项，项目ADB实际可用，未repair或更新。自动Spatial probe因缺OpenXRClientSpatialDetailFrameTime失败；复用其已加载会话通过pico-cli perf trace query核对身份、Main帧、服务端、GC及调度，纳秒字段CAST为TEXT，未直调trace_processor或伪造诊断表。实际无Spatial track_event切片、OpenXRClientSpatialFrames及gpu_slice，不能认定唯一最终根因或排除并存GPU/Runtime压力；PerformanceKB未暴露，没有KB交叉核验。Trace stats没有error/data_loss条目。报告包含App、Spatial、Binder、Memory及CPU调度五项同窗分析和机器分类，完整结论保留上述缺证据边界。

收尾：测试窗仅按本次稳定ID经正常xdg close请求关闭，保留其它现有窗口；没有停止用户会话或清除数据。全部设备命令经scripts/adb-linux.sh，分析只操作本轮CLI会话，不关闭其它会话或共享daemon；远端自有Trace精确清理。未改产品代码、构建或安装，本轮为故障定位而非修复验收；后续修订及复验仍开放，Release及G0～G6状态不变。长期依据及修复方向见[渲染链路](../../research/graphics/frames/windows.md#新窗口加载期间的全工作区卡顿排查)。

---

[前篇：三窗显存、提交与局部更新（1）](cost.md) · [后篇：羽化遮罩、投影与碰撞](feather.md)
