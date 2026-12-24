# 显示帧管线、线程与测量

[Full Stage动画流畅度与Host呈现边界](README.md)

## 新窗剩余轻顿的真机分段定位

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

## 既有持续更新验收范围

用户验收：2026-11-05，用户在最新修复版实测后确认“不再卡顿”；确认范围为本次羽化更新导致的拖动停顿和周期性卡顿，不扩展为原生Shared等效或全部性能Gate通过。

2026-11-04，P6-039，SDK BOM6.1.9 / SpatialUI1.2.5 / Android API36。用户先报告应用中心滚动明显比Shared卡顿；通用帧桥改动后报告首页和控制面板完全透明，捕获层级修订后再次确认仍失败，只有拖动条可见、正文区域仍可被鼠标命中。两次修订均未通过用户复验，不能以构建、碰撞存在或GPU commit推断内容已显示。本轮仅静态修改、Debug构建及保留数据安装，不启动应用或执行测试。


2026-11-05用户已授权动态诊断；最新运行证据确认同步命中网格上传等待及标题条显隐驱动整组Attachment布局，已分别改为共享精确碰撞实例与Stage tick显隐。最终30秒Main平均6.420ms、峰24.237ms，7/2154帧超预算，522次主体射线零差错；原显隐周期70～90ms帧未再现，但仍有SDK帧尾等待和后台遮罩延迟，详见[动态定位](../../../evidence/scene/feather.md#full-stage羽化动态定位与命中池修复)。
## 回归处理

业务UI仍在原SDK Attachment对应的Compose宿主内组合。ModelHostedSurface与modelOcclusionLayer的drawWithContent用持久GraphicsLayer记录实际正文与附属UI，ModelHostRaster把该层录制进RenderNode并施加隔离的DstOut与整体alpha；原SDK代理不重复输出彩色UI，独立SurfaceRenderTexture和Stage VideoMaterial承担可见呈现。呈现路径没有为捕获新增嵌套AndroidView/AbstractComposeView，没有主动调用View.draw或dispatchDraw取代业务绘制，也没有透明底板、CPU读回或第二套业务界面。

录制结果统一投递所属Main Handler；共享Compose RenderNode的录制、提交、完成退役与renderer销毁不再跨线程。每面板只有一项执行、一项最新待帧，被替换的未提交节点丢弃，当前root保留到后继提交或销毁；commit使用缓存main executor完成framed/hostFrameReady并校验目标实例、尺寸、revision和resize ticket。旧尺寸目标仍延后两个Stage显示帧释放；首页ready等待真实HMD摆放与正文首帧。Main上的syncAndDraw有真实等待成本，不能为移出UI线程再次违反共享节点所有权。

羽化发生时的完整生产、同步、导入及最终呈现审查见[羽化全链路审查](../feather/README.md)，后续实施顺序以该分析及专项TODO为准；本文保留当前捕获/线程边界和既有回归依据。

## 当前显示路径

业务UI继续在原SDK Attachment对应的Compose宿主内组合；ModelHostedSurface和modelOcclusionLayer的drawWithContent使用持久GraphicsLayer记录实际正文/附属UI，并在最终硬件Canvas回放及施加隔离的DstOut；整体alpha由独立Stage显示叶opacity承担。原SDK代理不重复输出彩色UI，独立SurfaceRenderTexture和Stage VideoMaterial承担可见呈现。没有嵌套AndroidView/AbstractComposeView，没有主动调用View.draw或dispatchDraw取代业务绘制，也没有增加透明底板、CPU读回或第二套业务界面。

ModelHostRaster在UI绘制时保存实际正文记录，效果状态由Stage帧单独读取，Main队列先合并最新请求再记录最终RenderNode；提交、节点退役、renderer销毁及Surface/SDK资源释放同属Main Handler；每面板仍只保留一项执行/一项最新待帧，不积压历史待帧。当前renderer root保留至后继提交或销毁，未提交的被替代待帧才丢弃；尺寸旧目标仍延后两个Stage显示帧退役。Surface真实commit继续关联目标实例、正文尺寸、revision与resize ticket，首页ready仍等待真实HMD摆放与正文首帧。没有以空View遍历、经过时间或碰撞就绪代替内容确认。

命中直接采用ModelHitPlanes完整成员、优先级、观察点、平面几何及owner基底快照，不保留旧family显式失效、全局geometryRevision或第二套宽相缓存。精确投影差集使用Scene共享凸三棱柱的成员私有实例，只更新正缩放/旋转/平移，不逐帧上传Mesh；纯视觉轮廓/光标不改变热区。观察点0.5mm、平面1e-5米等原精度保持，GPU遮挡失效与实际碰撞快照分别负责。

排序每帧读取当前头显viewer与窗口根的直接位置；root是owner直接子节点，其局部位置即owner空间原点。panel成员或order未变时不重建偏移，当前viewer每帧都可能变化，不能跨帧缓存。


锁定Compose制品中，NodeCoordinator.invalidateLayer可在自身OwnedLayer结束传播，图层属性更新使原AndroidComposeView失效，却不保证外围drawWithContent再次捕获；滚轮经异步Channel/动画在输入回调之后继续变化，单次Scroll/Up通知及人工枚举控件动画不保证完整覆盖。当前已将待请求合并前移到最终节点录制之前，效果状态不再使正文捕获失效；原Compose捕获入口、显式GPU内容请求和线程所有权保持。源子层动画覆盖、实际收益及未消除的整窗输出仍待用户确认，不据此伪造掉帧数。

2026-11-04，用户先报告应用中心滚动明显比Shared卡顿；通用帧桥改动后报告首页和控制面板完全透明，只有拖动条可见、正文区域仍可被鼠标命中，捕获层级修订后再次确认失败。两次修订均未通过用户复验，不能以构建、碰撞存在或GPU commit推断内容已显示。该轮仅有静态修改、Debug构建及保留数据安装，不启动应用或执行测试。该轮撤回新增的嵌套ModelUiSourceView和ModelHostFrames及消费者主动遍历View、持久source/output图，ModelHostRaster、ModelHostedSurface、ModelUiRendering、ModelFeatherPainter逐字恢复到流畅度改造前的快照，输入与清焦回原Compose宿主。窗口摆放、拖缩、优先命中、轮廓羽化、Shared业务和场景选择保持当前实现。此后性能专项只在恢复后的可见路径上增加执行器缓存、位姿与命中几何缓存，不回退也不会重新引入上述被撤回的捕获宿主。

“PICO给AndroidComposeView添加空间标记，所以捕获整个View根导致透明”仍是静态风险推断；用户两次反馈不支持把它写成已定位的唯一根因。当前可见路径恢复版已被用户确认为明显改善、流畅度接近原生，但唯一透明根因及额外并行修改的影响没有新的运行证据，交付历史见[可见路径恢复](../../../evidence/scene/comparison.md#full-stage持续透明与呈现路径恢复)。

锁定Compose制品中，NodeCoordinator.invalidateLayer可在自身OwnedLayer结束传播，图层属性更新使原AndroidComposeView失效，却不保证外围drawWithContent再次捕获；滚轮经异步Channel/动画在输入回调之后继续变化，单次Scroll/Up通知及人工枚举控件动画不保证完整覆盖。当前先在UI线程录制再交给单槽合并提交，合并不能消除已发生的分配/录制，效果变化也会重复捕获正文；这些静态差异继续作为后续优化依据，不据此伪造掉帧数。

## RenderNode线程所有权

[Android RenderNode线程约束](https://developer.android.com/reference/android/graphics/RenderNode)明确节点非线程安全。主线568f079已修正共享Compose子树跨线程提交/退役，Shell整合保留Main Handler及真实commit。2026-11-05用户首次进入时仍报告闪退，既有20:38:24记录为RenderThread在SkiaDisplayList::updateChildren/RenderNode::deleteDisplayList发生SIGSEGV；先前Shell工作副本尚未包含该主线修正。已按已知线程契约迁入，但唯一根因和长稳不能由一次进入成功证明；其余输入/羽化优化不绕过这一约束。

## 采样结果与边界

Shared与Full共用ManagementPage与LazyVerticalStaggeredGrid业务，Full的独立纹理呈现仍增加GPU绘制、同步与采样成本，当前没有原生等效、固定FPS或毫秒预算的证明；用户对接近原生的评价是主观基线，不是滚动卡顿Gate。2026-11-04交付版对照为30秒同一Host加Linux连续内容动画、静止几何与头显，指标是应用主线程Choreographer.doFrame，不是头显FPS、最终GPU完成或运动中全矩阵。交付采样2692完整帧，avg8.288908917ms、p9510.7806143ms、max15.002448ms，21帧超过11.111111ms；同段trace约29.998s。静态场景缓存已在capture前建好，30秒内ss.hit.clip与ss.hit.apply均为0，不能推断拖动或头转也无裁剪。更早的已插桩未缓存版本为1948完整帧、avg13.683717805ms、p9542.4535836ms，973帧超阈；两次采样版本不同，不能当作同构建AB。

剩余21个长帧中最坏的8个共101.338803ms，其中Running 66.750935ms、S 27.660468ms，不是长时间调度饥饿的证据；每锚点仅1个requestNextVsync约0.03ms，没有运行时服务同步阻塞主因的证据。6次后台并发GC平均60.276ms但不是STW，ScopedPause最大1.125ms且21个慢帧仅1帧相交，FullSuspendCheck只触及1帧3.507ms；没有GC风暴、OOM、GPU饱和或服务竞争结论。完整统计、trace和APK摘要不复制到本页，见[真机分册](../../../evidence/desktop/shell.md#spatial-shell破坏性重构与定向验证)。

2026-11-05用户确认Guest应用与Linux GPU流畅度接近，同时反馈底柄及四边拖动卡顿。当前Shell已迁入master 5bcb0fe的完整命中快照与共享凸三棱柱实例，删除旧family显式失效和geometryRevision；动态只更新精确碰撞实例变换，不逐帧上传Mesh。隐藏边框资源惰性创建，Paint/Shader缓存，视觉hover不修改真实几何；未降低分辨率/频率、拖动增益或遮挡精度。

2026-11-06授权40秒采样包含30秒Main/Dock运动，3553个完整正dur doFrame平均7.570821ms、p9510.742385ms、最大17.451614ms，72帧超过11.111111ms；末尾dur=-1帧剔除。Stage未细分self约3.222ms/帧、hit self约1.473ms/帧，Shell求解约36.3微秒/帧，Host record平均约283.7微秒/次（995次）；独占段仍包含等待与未插桩工作，不能全部等同纯CPU函数开销。

两条尾帧含4.058/4.963ms FullSuspendCheck及3.728/4.580ms线程睡眠；并发GC整段约65ms不是STW。Binder已配对至Runtime服务且reply仅23～45微秒，Runnable最长约149微秒，不支持服务争用或调度饥饿主因。XR帧属于Runtime而非APK，Top3 App慢帧与Runtime Miss零重叠，不据此认定GPU饱和或头显FPS。

这条Trace有buffer/patch丢弃，不是与旧静态30秒、不同APK或Host/Linux光学同屏的AB。提交后30秒几何回放663次射线零差错；之前3处差异来自诊断在同帧实例提交前比对新位姿，改为完整提交后验证，未放松精确命中。完整身份、原始证据及报告见[本轮真机分册](../../../evidence/desktop/shell.md#spatial-shell主线整合与输入租期根因复验)；真实手感、头动、共存与持续稳定继续开放。

## 优化专项与固定对照入口

用户已确认可见路径恢复版明显改善、流畅度接近原生，作为后续用户主观比较基线；没有新增帧率或GPU耗时测量。完整优化任务、顺序和风险以[专项TODO](../../../work/rendering.md)为唯一清单，先交付两类固定动画应用，再逐项优化；窗口使用及差异见[对照指南](../../../work/rendering.md)。本次新增对照未改动既有正文捕获或GPU提交过程。

用户反馈遮挡更新组合优化版全部羽化/遮挡消失后，已撤回组合修改；当前独立复用接收者/快照程序且仍全量绑定输入，随后在保留43点核/半径与边缘补零的前提下合并模糊采样并省略未消费G计算。布局/投影缓存、矩形命中快路和独立fence线程未恢复；用户反馈程序复用版仍卡顿，最新采样修订效果和收益待手测，每批只改一类机制，见[遮挡更新优化](../full-stage-feather-update-optimization.md)。

## 切换与清理线程

用户随后反馈打开时闪退；只读设备既有崩溃缓冲发现IllegalStateException：DefaultDispatcher-worker在PreparedEnvironment.close访问Entity.valid，违反SDK主线程要求。调用链为WorkspaceModeButton的finally→WorkspaceStageEntry.close→Reservation.close→PreparedEnvironment.close；Application appScope默认Dispatchers.IO，reserve内部切换Main只影响该挂起调用，不会改变调用方恢复后的线程。异常清理又在finally抛出，导致进程直接退出；仅撤回羽化优化无法修复这条入口路径。

WorkspaceModeButton仍由Application作用域持有，显式launch(Main.immediate)执行整个切换与finally清理；WorkspaceController.switchConfirmed本身也将事务切入Main.immediate，覆盖窗口/Stage调用及未来不同线程调用者。两个层次分别约束入口清理和事务内部，文件校验、下载及AssetBundle预载仍由原IO实现承担。正常、失败及取消沿同一Main清理，不捕获并忽略线程异常、不清用户数据。

锁定6.1.9 SDK字节码确认Entity.isValid入口调用checkIsMainThread；[Android协程指南](https://developer.android.com/kotlin/coroutines/coroutines-best-practices)说明withContext只切换所包围的工作及外部作用域可保留Application生命周期。官方中文llms本轮仍无法读取，不把其它版本语料当本项目合同。记录与恢复版摘要见[切换清理线程修订](../../../evidence/scene/comparison.md#full-stage切换清理线程导致闪退静态修订)；只分析用户已触发的记录，未重新启动或测试，入口和羽化恢复仍待用户确认。

---

[上一节：窗口更新与首用停顿](windows.md)
