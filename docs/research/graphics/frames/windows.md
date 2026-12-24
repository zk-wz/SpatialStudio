# 窗口更新与首用停顿

[Full Stage动画流畅度与Host呈现边界](README.md)

## 2026-11-15 原生界面提交与无遮罩根复用

用户报告Full模式主窗口、控制窗口的原生界面明显慢于Linux应用，要求沿Host刷新与提交方向优化，允许必要日志采集且交互由用户手动完成。本轮属于P6-042/047/049维护，不新建并行任务；目标是减少源码可确认的重复输出工作并补齐可量测分段，没有当前版本Trace证明唯一根因或收益。

当前主链仍为原Compose宿主内drawWithContent记录持久GraphicsLayer，经Main所属HardwareRenderer输出SurfaceRenderTexture，再由同Stage的VideoMaterial呈现。Android[HardwareRenderer合同](https://developer.android.com/reference/android/graphics/HardwareRenderer#SYNC_FRAME_DROPPED)明确FRAME_DROPPED已内部重调，故删除该标志触发的额外Compose刷新，仅保留REDRAW_REQUESTED。相同目标、相同GraphicsLayer及相同密度/布局方向、没有mask/旧mask/边缘渐隐时复用最终RenderNode，子节点变化仍按每次真实syncAndDraw同步；不重复setContentRoot，也不会在复用提交回调中discard仍在使用的同一个根。

遮罩shader在同一raster的活动/候选目标及中性准备中共享，不能仅按mask身份复用旧绑定；本轮所有带mask/旧mask/边缘渐隐的输出继续完整录制与重绑。源变化、密度/方向变化和Surface代际更替均重录，真实commit的目标实例、revision、resize ticket及旧目标两帧退役保持；提交异常不记已应用效果。GraphicsLayer记录、RenderNode提交/退役及renderer销毁遵守[Android线程约束](https://developer.android.com/reference/android/graphics/RenderNode#threading)，没有后台共享节点或CPU像素读回。

Trace只在系统采集开启时产生ss.host.input、ss.host.source、ss.host.queue_us、ss.host.root_reused、ss.host.sync_flags及ss.host.commit_callback_us，配合已有ss.host.record/sync区分同步输入派发、源录制、Main队列等待、包装根复用和提交回调等待。queue_us从最早未提交请求起算，合并请求不重置；commit_callback_us含Main回调排队，不代表GPU执行或头显显示时延。无逐帧磁盘日志，不记录正文、按键、标题或位姿。

本轮Debug打包、模块边界及规格源码编译通过，244项TODO及差异检查通过。初次样式扫描只含叶组件而缺少实际PicoTheme入口，补入ImmersiveWorkspace同范围核查后零错误零警告，没有增加嵌套主题或修改业务UI；94310556字节Debug已保留数据--no-launch覆盖安装成功。仅用户手动进行滚动、悬停、切页及必要尺寸/羽化恢复；如采集，先协调约30秒范围并复用已有界面，不自动启动、开关窗口或注入输入。未运行主机/设备测试，滚轮手感、分辨率、Shared、Linux正文生产及运行Gate不变。

用户随后手动反馈相比之前流畅很多，记录为该版本的主观改善确认；只读当前Debug进程gfxinfo累计10918帧、Janky为0、P95/P99为5ms直方图档位，高输入延迟计数3，结构化日志973条中无host_ui_raster失败。该统计为进程累计View绘制，含其它界面阶段，不能代替Full自建Surface/Stage的端到端时延或优化前后同场景比较；零帧窗口的4950ms占位值不参与结论。新增ss.host细分计数只在系统Trace启用时记录，本次没有对应Trace，不能追溯根复用率、提交排队或提升百分比。Agent只读取日志与现存统计，没有启动、重放交互、重置统计或执行测试。

## 底部拖动栏展开回归与直接绑定恢复

2026-11-05，P6-049。用户报告所有Full窗口底部细柄在鼠标接近时不再放大/展开。本会话提交aa7707f新增的标题备用组及逐帧绑定属于回归范围；此前只确认上传与绑定标记，没有取得底栏展开验收，不能用这些标记证明交互正常。

提交差异与此前保存状态显示：备用标题在绑定窗口时清空Source及framed，再等待新提交后绑定后续分区；已出现Title已绑定但始终未提交、左右分区未绑定的状态。原控制动画在chromeProgress>0时把细柄比例固定为1，同时titleDragReady为false又保留细柄并不显示标题，形成接近后仍只看到小条的回归路径。输入命中、首帧等待与实际显示没有被此前性能统计完整覆盖，静态责任范围明确，不把它扩写成所有设备状态已复现。

本批撤回标题备用组和跨帧补绑，删除ModelChromeAttachments；三个分区按实际ModelWindow在创建时固定owner与稳定key，保留每窗内容函数缓存，仅由成员/placed/minimized决定声明；不把chromeProgress读入根声明。ModelHostRaster.owner恢复不可变，移除清空Source/framed后重新分配owner的路径，保留真实提交、关闭隔离及两帧目标退役。Scene共享显示/控制Mesh、三套控制目标有界准备、所属标题订阅与窗口列表行隔离保留。可能重新承担正常标题宿主初次创建成本，本批优先恢复已要求的展开行为，不宣称新窗轻顿已解决。

Debug assembleDebug、checkModuleBoundaries及既有规格源码compileDebugUnitTestKotlin通过；未运行测试。实际PicoTheme入口及标题条定向样式检查通过，静态引用确认没有备用组、晚绑定或owner重分配残留。固定Debug SHA-256为a5e4a36391852198ac9340fab959097352c71f489c853d49f5ab7c9e4193af70，94240418字节，经install-linux.sh --configuration Debug --apk固定快照 --no-launch保留数据仅安装。本轮未启动应用、Guest、窗口或进行截图/输入/Trace，按用户停止实测要求保持运行未验证；鼠标接近展开及收回待用户自行确认，不再请求Agent复验，Release不在范围。此次修订独立提交，不改写aa7707f历史。

## 新窗口加载期间的全工作区卡顿排查

2026-11-05，用户报告Shared Space正常打开Firefox，而Full新窗刚加载出来时其它窗口一起卡顿。获本会话一次动态测试授权后，通过原StoreController入口启动Firefox一次并采集30秒，用户确认本次出现明显卡顿。已定位本次App侧主要预算损失在共用Main上的工作区重组和批量UI遍历；具体失效状态与完整Spatial/GPU责任仍未闭合，不把此前持续羽化验收扩展为本项通过，详见[动态记录](../../../evidence/scene/cost-2.md#full新窗全局卡顿动态定位)。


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

---

[下一节：显示帧管线、线程与测量](timing.md)
