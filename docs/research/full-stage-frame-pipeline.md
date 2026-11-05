# Full Stage动画流畅度与Host呈现边界

## 底部拖动栏展开回归与直接绑定恢复

2026-11-05，P6-049。用户报告所有Full窗口底部细柄在鼠标接近时不再放大/展开。本会话提交aa7707f新增的标题备用组及逐帧绑定属于回归范围；此前只确认上传与绑定标记，没有取得底栏展开验收，不能用这些标记证明交互正常。

提交差异与此前保存状态显示：备用标题在绑定窗口时清空Source及framed，再等待新提交后绑定后续分区；已出现Title已绑定但始终未提交、左右分区未绑定的状态。原控制动画在chromeProgress>0时把细柄比例固定为1，同时titleDragReady为false又保留细柄并不显示标题，形成接近后仍只看到小条的回归路径。输入命中、首帧等待与实际显示没有被此前性能统计完整覆盖，静态责任范围明确，不把它扩写成所有设备状态已复现。

本批撤回标题备用组和跨帧补绑，删除ModelChromeAttachments；三个分区按实际ModelWindow在创建时固定owner与稳定key，保留每窗内容函数缓存，仅由成员/placed/minimized决定声明；不把chromeProgress读入根声明。ModelHostRaster.owner恢复不可变，移除清空Source/framed后重新分配owner的路径，保留真实提交、关闭隔离及两帧目标退役。Scene共享显示/控制Mesh、三套控制目标有界准备、所属标题订阅与窗口列表行隔离保留。可能重新承担正常标题宿主初次创建成本，本批优先恢复已要求的展开行为，不宣称新窗轻顿已解决。

Debug assembleDebug、checkModuleBoundaries及既有规格源码compileDebugUnitTestKotlin通过；未运行测试。实际PicoTheme入口及标题条定向样式检查通过，静态引用确认没有备用组、晚绑定或owner重分配残留。固定Debug SHA-256为a5e4a36391852198ac9340fab959097352c71f489c853d49f5ab7c9e4193af70，94240418字节，经install-linux.sh --configuration Debug --apk固定快照 --no-launch保留数据仅安装。本轮未启动应用、Guest、窗口或进行截图/输入/Trace，按用户停止实测要求保持运行未验证；鼠标接近展开及收回待用户自行确认，不再请求Agent复验，Release不在范围。此次修订独立提交，不改写aa7707f历史。

## 新窗口加载期间的全工作区卡顿排查

2026-11-05，用户报告Shared Space正常打开Firefox，而Full新窗刚加载出来时其它窗口一起卡顿。获本会话一次动态测试授权后，通过原StoreController入口启动Firefox一次并采集30秒，用户确认本次出现明显卡顿。已定位本次App侧主要预算损失在共用Main上的工作区重组和批量UI遍历；具体失效状态与完整Spatial/GPU责任仍未闭合，不把此前持续羽化验收扩展为本项通过，详见[动态记录](device-validation-phase6.md#full新窗全局卡顿动态定位)。


本次有效Trace的外层Main帧为2023个，平均7.413ms、最长96.627ms，37帧超过13.89ms；嵌套resynced doFrame已排除重复计数。20个含工作区composition的帧平均60.061ms，其中19帧超预算；其它2003帧平均6.887ms。这是同份采样中的观察分组，不是受控优化收益；Trace也含7次真实鼠标释放，不能将所有慢帧都归为开窗。

代表帧在13534542501398ns开始，持续96.627344ms：Main实际Running73.291ms、Sleeping18.598ms、Runnable合计4.737ms；重组18.742ms与后续traversal65.351ms为相邻、不重叠阶段。遍历中有15次View绘制、11次measure、10次layout，分别累计29.689/12.418/8.187ms；不能再与父traversal重复相加，也不能把15次draw写成15个独立窗口。另一开窗附近92.251ms帧同样包含15.412ms重组与64.293ms遍历。Window/Attachment通过同一Activity的Main调度，而Stage tick也依赖Main，因此单窗加载相关事务可以牵连已有窗口更新；当前证据支持批量UI工作放大，不足以证明每次都销毁重建全部旧附件。

WMS事务已从caller经flow追至system_server的relayoutWindow、Surface创建及focus；代表单次约1～2ms，服务端主要Running，未见长排队。96.627ms帧内23次Binder共5.081ms；相关GC暂停重叠最大0.044ms；最长单段Runnable0.380ms，均不足以解释主要长帧。ss.host.sync全段峰8.915ms，37个超预算Main帧内仅一次0.404ms；短RenderThread fence等待仍存在，不能将这次主要停顿写成已证的整窗Surface反压或羽化shader瓶颈。没有GPU执行轨迹和完整Spatial诊断表，不据此排除并存下游压力。

已按本次主线程证据实施[单窗更新范围收窄](#单窗更新范围收窄的静态实施)，Debug构建及保留数据仅安装完成；尚未主动启动或复验，旧Trace不作为新版性能证据。下表保留仍需区分的源码依赖和未证明范围。

| 环节 | 当前源码事实 | 能解释的影响范围与待补证据 |
|---|---|---|
| 主线程创建窗口及SDK资源 | SpatialWindowHost的IMMERSIVE分支同步调用ImmersiveScene.open，构造ModelWindow后立即start；构造时创建拖动条及两个角标的ModelControlVisual，纹理/材质私有、控制Mesh现由Scene共享，私有HardwareRenderer由原队列初始化；start仍创建Linux正文的SurfaceRenderTexture/材质/平面并接入sink | 主线程也是Stage tick、输入、Host最终提交的执行者；创建或SDK资源等待若超预算，会使全Stage姿态与交互迟到。需实际创建切片、Main线程状态及对应服务完成链，不能套用旧Mesh上传耗时 |
| 窗口集合变化与SDK附件布局 | ImmersiveWorkspace现在只按派生成员声明同一个SpatialView的attachments，布局值由SDK update回调读取；每个可见非persistent窗口仍有LEFT/TITLE/RIGHT三个AttachmentPanel，分别持有ModelHostRaster并在首次有效draw创建自己的纹理/材质/平面 | 一个普通Linux窗的分配路径可形成正文1、控制视觉3及标题栅格3，共7项SurfaceRenderTexture目标；这是代码分配项计数，不是同帧实际分配量、驱动pass数、拷贝次数或证明其它附件被重建。需区分新增附件首次布局与旧附件共同measure/layout/draw；原显隐故障的74～91ms只证明该共享布局曾形成长帧，不能直接归因本次 |
| 共享RenderThread与Surface消费 | ModelControlVisual在model-contour-mask执行器提交syncAndDraw，ModelHostRaster在Main提交syncAndDraw；它们创建不同HardwareRenderer仍共享Android渲染线程 | Android官方明确自定义Surface消费不及时可阻塞其它HardwareRenderer；需新窗创建期间RenderThread的dequeue/swap/fence等待、目标Surface身份及Main同步依赖，才能认定反压实际发生。Host/控件停顿不自动证明所有Linux正文也停止生产 |
| 新窗首帧后的共享更新 | ModelWindow.frameReady启用真实正文；注册/激活及首帧使命中、层序和遮挡集合更新；空闲准备仍由同一Stage tick调用，Host中性绘制也经过Main的syncAndDraw | 即使出现时没有可见羽化，窗口创建和标题附件首次工作仍存在；需将真实首帧、命中实例扩容、遮挡评估、准备工作与慢帧对齐。后台评估总延迟不能直接加到Main，也不能用预热存在推定首用已消除 |
| 公共Linux提交线程 | CompositorNative.nativeSurfaceReady取得GlobalRef并发送ControlMsg，实际EGL target attach在单Smithay事件循环处理，不是此JNI函数直接同步创建EGLSurface | 公共compositor若在attach/import/swap阻塞会牵连其它Linux窗，但Shared也复用该层；需不同Surface消费者下的同窗对照。不能因Full特有症状直接排除公共层，也不能把异步消息发送写成Main在JNI等待EGL |
| 注册表通知放大 | ModelWindowTitle现仅订阅所属窗口的标题/应用名字符串并去重，左右按钮不订阅注册表；窗口恢复列表仍按其职责展示全列表 | 用户已反馈整体卡顿明显减弱，仍有窗口出现瞬间轻顿；没有新版分段量测，不能从Flow去重推定整个SDK布局已无成本 |

本次Main关键路径已沿重组、遍历、线程状态及服务端事务核对；没有将后台遮罩评估总延迟加到Main。当前静态修订收窄应用侧UI更新，SDK资源初始化、单Smithay及GPU贡献仍不能凭源码排除；后续若有直接同窗证据再调整主因排序，不自动追加动态采集。

动态定位范围：有效复现一次、Firefox启动一次、30秒；未做Shared对照、重启、清数据或批量开窗。采集准备阶段另有一段未开窗录制，未用于归因；实际有效Trace已确认包含本次新窗。测试窗按稳定ID经正常xdg close请求关闭，其它窗口保留。定位轮没有产品代码变更，后续静态实施和新版交付独立记录。

资料范围：工程固定Spatial BOM6.1.9，项目未发现.pico-env.json，未使用全局MCP语料代替项目版本；中文[llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及纹理正文网络读取失败，锁定版本的[SurfaceRenderTexture](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-surface-render-texture/index.html)页面可读取，确认Surface目标及所有权。Android [HardwareRenderer资源与生命周期](https://developer.android.com/reference/android/graphics/HardwareRenderer)明确共享渲染线程及消费反压；这些资料提供机制边界，不证明当前设备已发生该等待。本轮已有原故障动态复现和App长帧定位，没有修复或性能验收通过结论，Release及G0～G6状态不变。

## 单窗更新范围收窄的静态实施

2026-11-05，P6-049。用户要求实施收窄单窗变化的影响范围。窗口类型、可见控制、附件父子关系与生命周期沿用现有模型；本批修改Compose观察、内容回调身份及已有布局事务的写入范围，没有新增Surface路径或工作线程。此前一次动态测试授权已用于定位，本批不追加运行测试。

ImmersiveWorkspace使用带structuralEqualityPolicy的派生状态，只把窗口成员、Host正文/标题附件是否应存在以及面板有序成员交给SDK声明；尺寸、contentAlpha、resizePhase、popup锚点、视口和面板动画值在SpatialView.update调用的Scene.mount中读取，SDK继续按这些实时依赖更新，避免把它们提前读进整个根组合。操作面板集合拆成独立组合域，焦点按窗口派生布尔读取。已有窗口正文、三个标题分段、面板及恢复列表复用同一个内容函数；函数缓存只属于当前Scene的组合，窗口/面板退出后按对象身份清理，重复ID的新实例不会复用旧对象闭包。

Scene.mount仍读取全部实际布局依赖并执行原位置、缩放、PopupPositionProvider及遮挡几何计算，没有按旧尺寸或旧签名跳过必要恢复。对SDK实体只写实际改变的位置、比例、旋转、代理enabled及可见性；附属面板先算最终比例，一次比较写入，避免先恢复基础比例再乘动画比例而产生两次无效写入。相同SDK实体与父节点不重复addChild；真正的实体/父节点更替仍更新绑定，退役清理父节点记录。挂载事务只对变更叶立即syncPose，Stage逐显示帧的全量姿态同步仍承担真实移动。新增ss.attachments.mount及ss.attachments.changed系统Trace标记，仅在Trace开启时生效，不写逐帧磁盘日志或窗口内容。

ModelWindowTitle仅将所属记录投影为当前标题/应用名字符串并distinctUntilChanged，保持原省略、颜色和语义；左右按钮不再订阅整个注册表，仅跟随全局switching和所属modal状态。Host正文及附属面板也按所属窗口派生阻塞、owner与geometry，非所属变化在派生结果相同时不继续传播；面板透明度在真实效果消费时读取，保留与正文同组渐隐。Host缩放阶段显式观察resizePhase，避免移除根动画依赖后丢失输入阻塞更新。

已核对[SpatialView 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html)中update按其读取的Compose状态更新的合同，以及[AttachmentPanelBuilder 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)的稳定id/内容函数接口；Android[收窄状态读取](https://developer.android.com/develop/ui/compose/performance/bestpractices)和[组合生命周期](https://developer.android.com/develop/ui/compose/lifecycle)提供作用域依据。中文llms及相关页面本轮网络读取失败，版本以工程BOM6.1.9及编译为准，未引入其它版本接口。

assembleDebug、checkModuleBoundaries和compileDebugUnitTestKotlin通过，定向样式检查0错误/0警告，TODO与diff静态检查通过；规格仅编译、未运行测试。Debug APK SHA-256为8b697d871762728802359e0aad3d4e43965dc54fba81ad03b368d14236954520，94196202字节，经固定快照保留数据--no-launch安装成功。未启动应用、Guest或窗口，也未采Trace、注入输入或执行主机/设备测试；实际首开流畅度、内容显示、缩放/最小化恢复及附属面板效果仍待用户手动确认，不以旧96.627ms样本写作新版本收益。

## 新窗瞬时轻顿的控件初始化修订

2026-11-05，P6-049。用户复验上一轮单窗更新收窄后反馈“卡顿效果明显减弱了”，但窗口出现瞬间仍有轻微卡顿；这确认前版方向有效，不能写成首开问题已解决。没有取得新版残余轻顿的Trace，首次纹理/正文接入、SDK附件初次布局及其它GPU工作仍是未排除候选。本轮不追加动态测试。

源码确认每个ModelWindow仍重复创建拖动条及两个角标的相同平面网格，且三个私有HardwareRenderer/setSurface与RenderNode构造发生在Main。现由ModelResources在Scene初始化时持有拖动条与角标两张精确尺寸的共享全局MeshResource，所有控制叶只借用、独立材质/Surface仍私有；窗口关闭不释放共享Mesh，全部窗口退役后由Scene统一close。ModelControlDimensions统一原尺寸，显示叶、命中/遮挡描述使用同一常量；不复用尺寸各异的正文网格。Scene内后续每次开窗由三次控制平面创建降为零，不表示全部开窗资源或GPU成本为零。

私有HardwareRenderer及RenderNode改为在原model-contour-mask串行队列首次实际render中构造；它们的绘制和销毁继续属于同一队列，关闭发生在首次绘制前时不创建无用绘制器。没有新增线程、Surface、延时或空白首帧；SDK纹理/材质及Entity操作保持Main。该私有节点只画控制图形，不持有Compose/View共享子树，不能将此改动推广为把Host捕获/提交移离Main。真实syncAndDraw和GPU依赖保持；这次是减少源码可确认的重复与Main初始化，不是已确认剩余轻顿根因或量测收益。

依据为SDK6.1.9的[toGlobal生命周期](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs.resource/-resource/to-global.html)及项目已有Scene共享preview/cursor Mesh路径；Android [RenderNode线程合同](https://developer.android.com/reference/android/graphics/RenderNode)允许私有节点在单一所属线程创建和使用，[HardwareRenderer](https://developer.android.com/reference/android/graphics/HardwareRenderer)仍共享渲染线程，因此移出构造调用不等于隔离GPU争用。精确API以BOM6.1.9及编译核对。

Debug、模块边界及既有规格源码编译通过，未执行测试。首次打包因dex中间目录删除失败，确认没有并行Gradle包装进程后原任务重试通过，未清除共享构建域或用户数据。javap静态核对私有绘制器构造位于render而非构造函数，ModelControlVisual不再分配/关闭Mesh。最终Debug APK SHA-256为797a367f05ad2faaa6e09beef4ce68d75a5930cb18e4d7a2d132cadb5ae8d580，94198238字节，固定快照保留数据--no-launch安装成功；未启动应用、Guest或窗口，没有新Trace、截图、输入或主机/真机测试。窗口出现瞬间的改善、控制图形/首次悬停和原羽化仍待用户手测；Release及G0～G6不变。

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


2026-11-05用户已授权动态诊断；最新运行证据确认同步命中网格上传等待及标题条显隐驱动整组Attachment布局，已分别改为共享精确碰撞实例与Stage tick显隐。最终30秒Main平均6.420ms、峰24.237ms，7/2154帧超预算，522次主体射线零差错；原显隐周期70～90ms帧未再现，但仍有SDK帧尾等待和后台遮罩延迟，详见[动态定位](device-validation-phase6.md#full-stage羽化动态定位与命中池修复)。
## 回归处理

本轮撤回新增的嵌套ModelUiSourceView和ModelHostFrames，以及消费者主动遍历View、持久source/output图和其配套提交方式；ModelHostRaster、ModelHostedSurface、ModelUiRendering、ModelFeatherPainter逐字恢复到本次流畅度改造前的源码快照。Scene恢复原Host串行队列，输入与清焦恢复原Compose宿主，恢复显示请求接回原requestFrame。只撤回这轮绘制改造，窗口摆放、拖缩、优先命中、轮廓羽化、Shared业务和场景选择保持当前实现。

“PICO给AndroidComposeView添加空间标记，所以捕获整个View根导致透明”仍是静态风险推断；用户两次反馈不支持把它写成已定位的唯一根因。停止在该假设上继续叠加修订，恢复此前可显示的整条内容捕获和提交路径，再由用户确认本版是否恢复。实际头显可见性、唯一透明根因及额外并行修改的影响没有新运行证据，交付记录见[可见路径恢复](device-validation-phase6.md#full-stage持续透明与呈现路径恢复)。

羽化发生时的完整生产、同步、导入及最终呈现审查见[羽化全链路审查](full-stage-feather-pipeline-review.md)，后续实施顺序以该分析及专项TODO为准；本文保留当前捕获/线程边界和既有回归依据。

## 当前显示路径

业务UI继续在原SDK Attachment对应的Compose宿主内组合；ModelHostedSurface和modelOcclusionLayer的drawWithContent使用持久GraphicsLayer记录实际正文/附属UI，并在最终硬件Canvas回放及施加隔离的DstOut；整体alpha由独立Stage显示叶opacity承担。原SDK代理不重复输出彩色UI，独立SurfaceRenderTexture和Stage VideoMaterial承担可见呈现。没有嵌套AndroidView/AbstractComposeView，没有主动调用View.draw或dispatchDraw取代业务绘制，也没有增加透明底板、CPU读回或第二套业务界面。

ModelHostRaster在UI绘制时保存实际正文记录，效果状态由Stage帧单独读取，Main队列先合并最新请求再记录最终RenderNode；提交、节点退役、renderer销毁及Surface/SDK资源释放同属Main Handler；每面板仍只保留一项执行/一项最新待帧，不积压历史待帧。当前renderer root保留至后继提交或销毁，未提交的被替代待帧才丢弃；尺寸旧目标仍延后两个Stage显示帧退役。Surface真实commit继续关联目标实例、正文尺寸、revision与resize ticket，首页ready仍等待真实HMD摆放与正文首帧。没有以空View遍历、经过时间或碰撞就绪代替内容确认。

输入目标、hostUiView、inputOrigin及焦点使用原Compose宿主，ModelRasterScope只提供局部输入和帧请求上下文。原鼠标来源互斥、持续hover、滚轮转发和取消重入保护保留；ModelPresentationFrame及TextureView生产者继续显式请求所属捕获更新。未增加静止MOVE、全窗轮询、设备输入注入或测试入口。

## 流畅度评估仍开放

Shared和Full共用ManagementPage与LazyVerticalStaggeredGrid业务，Full独立纹理呈现增加GPU绘制、同步和采样成本，当前没有原生等效、固定FPS或某个毫秒预算的证明。复原可见路径不代表先前滚动卡顿已解决，也不将被撤回的通用源失效、帧末合并、持久输出和效果/正文分离列为现有效果。

锁定Compose制品中，NodeCoordinator.invalidateLayer可在自身OwnedLayer结束传播，图层属性更新使原AndroidComposeView失效，却不保证外围drawWithContent再次捕获；滚轮经异步Channel/动画在输入回调之后继续变化，单次Scroll/Up通知及人工枚举控件动画不保证完整覆盖。当前已将待请求合并前移到最终节点录制之前，效果状态不再使正文捕获失效；原Compose捕获入口、显式GPU内容请求和线程所有权保持。源子层动画覆盖、实际收益及未消除的整窗输出仍待用户确认，不据此伪造掉帧数。

用户随后报告Full使用一段时间后闪退；既有记录显示主线程RecordingCanvas.onDrawRect的SIGSEGV，经Compose图层更新进入，与原入口IO异常不同。锁定Compose1.10.4源码及[Android RenderNode线程约束](https://developer.android.com/reference/android/graphics/RenderNode)确认View节点需要UI线程所有权；原Host队列虽串行，仍把UI录制的共享子树交到另一线程提交和销毁。当前撤掉该Host工作线程，沿原捕获路径统一Main提交及清理，不移动业务宿主或改羽化数学；这是已知线程契约修正，尚不能证明为此次原生崩溃的唯一原因。syncAndDraw可能增加UI线程等待，稳定性、持续动画及实际开销仍待用户复验，不能称为原生等效或性能改善，见[原生绘制崩溃修订](device-validation-phase6.md#full-stage持续使用后原生绘制崩溃静态修订)。

## 优化专项与固定对照入口

用户已确认可见路径恢复版明显改善、流畅度接近原生，作为后续用户主观比较基线；没有新增帧率或GPU耗时测量。完整优化任务、顺序和风险以[专项TODO](../progress/phases/phase-6-rendering.md)为唯一清单，先交付两类固定动画应用，再逐项优化；窗口使用及差异见[对照指南](../guides/FULL-STAGE-RENDER-COMPARISON.md)。本次新增对照未改动既有正文捕获或GPU提交过程。

用户反馈遮挡更新组合优化版全部羽化/遮挡消失后，已撤回组合修改；当前独立复用接收者/快照程序且仍全量绑定输入，随后在保留43点核/半径与边缘补零的前提下合并模糊采样并省略未消费G计算。布局/投影缓存、矩形命中快路和独立fence线程未恢复；用户反馈程序复用版仍卡顿，最新采样修订效果和收益待手测，每批只改一类机制，见[遮挡更新优化](full-stage-feather-update-optimization.md)。

## 切换与清理线程

用户随后反馈打开时闪退；只读设备既有崩溃缓冲发现IllegalStateException：DefaultDispatcher-worker在PreparedEnvironment.close访问Entity.valid，违反SDK主线程要求。调用链为WorkspaceModeButton的finally→WorkspaceStageEntry.close→Reservation.close→PreparedEnvironment.close；Application appScope默认Dispatchers.IO，reserve内部切换Main只影响该挂起调用，不会改变调用方恢复后的线程。异常清理又在finally抛出，导致进程直接退出；仅撤回羽化优化无法修复这条入口路径。

WorkspaceModeButton仍由Application作用域持有，显式launch(Main.immediate)执行整个切换与finally清理；WorkspaceController.switchConfirmed本身也将事务切入Main.immediate，覆盖窗口/Stage调用及未来不同线程调用者。两个层次分别约束入口清理和事务内部，文件校验、下载及AssetBundle预载仍由原IO实现承担。正常、失败及取消沿同一Main清理，不捕获并忽略线程异常、不清用户数据。

锁定6.1.9 SDK字节码确认Entity.isValid入口调用checkIsMainThread；[Android协程指南](https://developer.android.com/kotlin/coroutines/coroutines-best-practices)说明withContext只切换所包围的工作及外部作用域可保留Application生命周期。官方中文llms本轮仍无法读取，不把其它版本语料当本项目合同。记录与恢复版摘要见[切换清理线程修订](device-validation-phase6.md#full-stage切换清理线程导致闪退静态修订)；只分析用户已触发的记录，未重新启动或测试，入口和羽化恢复仍待用户确认。
