# 热路径、首帧与可用性检查

[沉浸空间（Spatial Shell）：源码映射与演进](README.md)

## 沉浸窗口重建时的首帧

共享窗口退场时可将 Linux 窗口置为隐藏。沉浸空间为同一窗口重建显示表面后，在最小化和初始焦点确定时主动同步当前可见等级。未抢焦点的普通窗口、跟随窗口和待呈现的管理成员也需要获得真实帧。后台、最小化或教学挂起时保持隐藏，正常可见时按原有节奏绘制，只有焦点窗口使用焦点等级。表面连接和可见等级更新都不能替代真实首帧提交。

## 热路径与正确性边界

ModelHitPlanes 使用主线完整快照：成员实例、可见几何、优先级、0.5mm量化观察点及1e-5米平面基底共同决定精确差集更新；不再保留旧 family 显式失效或 geometryRevision 兼容接口。部分可命中区域以共享凸三棱柱的独立碰撞实例承接，仅调整实例正缩放/旋转/平移，不逐帧上传 Mesh。实际碰撞叶只归一到同一个注册主体；注册、隐藏、退役与重建仍准确释放，视觉边线移动不更改命中热区。

主线5bcb0fe的窗口预备、密集卡片夹具、公共滚轮缓动、三段标题条、置顶/近距例外、常驻透视与场景渐变已迁入。ModelWindowLayers 统一正文、工具栏、附件及 Shell 视觉叶，旧 hostSortBias 与独立排序器已移除；真实位姿和输入仍由原窗口负责。Host 内容/效果分离，单位共享 Mesh 承接实际显示；共享 Compose 节点的记录、提交及退役均在 Main Handler，缓存 main executor，保留真实 commit 与 target/revision/ticket。独立控制叶不共享 Compose 节点，仍使用串行离屏 GPU 队列，DstOut 始终隔离；隐藏边框按需创建 GPU 目标，画笔与光晕着色器不在逐帧绘制时重建。

宿主业务会话与呈现分离：文件管理器 ViewModelStore、媒体源/控制器/快照、翻译输入及对照窗口的类别/选择/滚动/播放状态归 HostContentSessions，控制器使用 Application context。UiMemory 使用平台父保存策略，保存 effect 在子内容之后声明以遵守反向销毁顺序，活动 registry 只持弱引用，不保留 Activity/View/Compose 树。媒体复用公开 `attachSurface(surface,onDetached)` 交接；Shared 命令走原 Activity 端点，Full 命令直接路由已有业务会话，Close 才关闭业务身份；暂停媒体允许呈现退役，播放媒体保持暖驻留且不静默暂停。Stage 只恢复目标驻留集，以新实例/epoch 等待真实首帧，旧回调不点亮新端点。

### 内容就绪与 Stage 端点

转换与组件门控只认本次呈现的真实像素：Host 内容继续要求 `hostConfirmedRevision` 等于当前 `geometry.revision` 且逻辑尺寸一致；Linux 内容要求本实例已收到真实当前帧、`attachedTarget===activeTarget`、没有 pendingTarget，且该帧的实际像素尺寸与当前内容尺寸一致，同尺寸 resize 不推进逻辑 geometry revision、native 就绪不绑定逻辑修订号；上游 Surface handle、实例及 presentation revision/generation 检查仍保留。注册表 `contentReady` 与该实例判定必须同时成立，Provider accepted、计时和上一实例的帧都不算。`prepareDesktopSize` 只推进逻辑 geometry 与既有 resize 票据，`contentGeometry` 和 Host 光栅保持已提交帧，转换按真实边界比较。

Wayland的configure尺寸是建议值，客户端首个应用该serial的提交可合法取整。`ResizeFeedback`将这个首个响应与后续自主尺寸变化分开：真实客体geometry照常更新，首个响应不反向重建宿主Surface或覆盖桌面目标；旧serial仍被隔离，后续同serial自主变更仍走普通尺寸路径。正文就绪继续要求目标Surface的真实提交，不把GPU已经画过旧内容、收到ACK或合法取整本身当作新目标帧认证。

正文就绪与 handle 就绪分开：正文只要求自己的真实内容与转换交接条件，不依赖标题输入开关；标题生产者以已提交 GPU 帧、绑定和 panel 可见认证，不把其父永久 drag owner 的 effective enabled 反向作为像素就绪前提。标题和缩放角复用原配对捕获。ShellComponents只让主窗自身的标题和四角在附加模态窗口打开时继续响应。管理成员的候选只允许可见且可交互的手势主窗带着附加模态窗口提交，独立从属窗口及其它受影响模态窗口继续按原事务保护。Full模态BODY由ShellComponents给FOCUS_ONLY，原正文命中租约继续按真实geometry/遮挡裁剪；ModelUiInput只选中所属family并沿原捕获吃完整手势，被更深模态阻挡的父附件也走同一选中路径。Guest截图源窗复用CONTENT_LINUX捕获但不发送Guest事件，不增加第二个输入面或正文驱动，见[Plan](../../../plans/desktop/FULL-MODAL-OWNER-FOCUS-PLAN.md)。

永久DRAG父实体在VISUAL_ONLY时保留显示，输入由真实hit lease退役，不因碰撞关停使TITLE子图黑缺。`frameReady`只认证最后已提交外部几何且没有进行中的交接/resize，允许失败正文替换后的自由移动/窗口动作；BODY仍要求自己的真实像素，modal保持最高优先级。ModelControlVisual只在HardwareRenderer真实commit回调后置prepared，丢帧交给原Stage下一次绘制，失效Surface明确记录失败，不伪造就绪或启动后台重试循环。

ModelResizeMotion超时保留FAILED并恢复已提交画面的透明度，不用frame回执假装完成；ModelWindow分别保存实际附着目标与已提交显示目标。新明确resize/prepare可退役旧失败候选，重新取得真实端点；同尺寸但失败的端点也必须重新准备，立即发布本次准备阶段。旧候选的迟到回调继续由既有handle/实例/代际校验隔离，不自动反向配置Guest尺寸。

鼠标出边余量与标题通道使用两个同窗薄平面，在真实命中面之后1毫米。原遮挡差集可以裁剪它们，它们不会从其它表面扣除命中。命中通道由现有鼠标样本保持所属标题接近。两处复用正文就绪及可见性，旁路应用事件、布局占用和渲染。

ModelWindowLayers按同窗真实叶中心间距分配子层偏置，父正文、灰色尺寸预览及底栏绘制在业务附件下方。窗口组间隔包含最大子层跨度，并供既有置顶过渡及环境排序参考消费。附件挂载变换若在Stage tick后更新，则在挂载路径同步同一批几何的绘制排序与命中。

整窗遮挡半透明与命中独立：ModelWindow.hitMask只对管理呈现desktopAlpha和边缘渐隐做原矩形裁剪，occlusion.alpha不再导致整窗EMPTY。原命中平面按优先级和实际投影扣除前窗覆盖，露出区域保留正文/标题/附件/角标输入，不经点击后改派或新增输入层恢复聚焦；遮挡视觉覆盖率、50%alpha及羽化保持。

截图主面以replacesBodyInput声明当前本体编辑职责；源窗原正文命中在同owner内解析到已提交且可见的编辑栅格，主编辑面不另注册碰撞租约。操作栏仍为局部附件，保存等更深模态仍由原blocked策略转为仅选中。取消/退役立即撤去输入替代，源正文栅格及Surface所有权不变，不把编辑帧当作原应用首帧，见[修订Plan](../../../plans/desktop/FULL-MODAL-OWNER-FOCUS-PLAN.md#截图画框后操作栏出现时的本体选中)。

正文曝光从NONE恢复为可见时，ModelWindow按既有contentAlpha与真实帧事实同步恢复plane并更新预览，不等待Guest新damage或resize去偶然点亮。内容就绪认证与实际实体显隐是两个条件；重新登记绘制租约不能替代恢复显示父实体，也不能因恢复显隐伪造新内容帧。暂隐继续复用原Surface，真正停放仍负责资源退役；本轮仅静态交付，见[显隐修订](../../../evidence/desktop/reorder.md#无界与聚焦正文显隐恢复缺陷)。

Stage 端点按 ID 重建而不重启业务：冷窗经 `recreateImmersiveEndpoint` 调用 presenter 的 `open`/`openTaggedContainer`，尺寸取 `linuxSizing` 或 bundle 记录；Host 附件按当前密度把最大尺寸截到 2048dp，真实最小值超过上限时报告不可呈现而不伪造缩放，失败以 `PRESENTATION_UNAVAILABLE` 拒绝且不自动重试。统一 tick 必须 active、真实 content 已 attach 且自身仍是当前 presenter，避免未接管的 Stage 执行冷恢复。除真实播放媒体保护外，冷启动不预实例化管理成员、用户最小化窗；目标按新 Stage 实际参考准备。

停放退役本次呈现（输入、附着、Surface、hit/occlusion/draw/GPU 与呈现 map），不触发 registry.onClosed、nativeCloseWindow 或关闭 Guest；注册表业务记录、桌面归属、元数据与会话保留。Scene 的窗口列表、任务与总览读取注册表与桌面，因此 parked 窗不会消失。`CompositorHost.onWindowFrameSubmitted` 仍先在 Main 队列校验 surfaceHandle，再由 Host 核对 presentationRevision；附着目标与首帧回调使用业务记录当前 generation，`LinuxSurfaceSink.hasActiveGuestDrag` 供驻留保护查询真实 Guest 拖放。

桌面与呈现不逐帧复制全量快照：只在逻辑发布时改变桌面状态，调度器复用轨道与observer快照，驻留增量维护，后台冷索引不进入帧、命中或挂载遍历。分配失败报告`PRESENTATION_UNAVAILABLE`，不无限重试或改CPU路径。旧10,000冷槽位证明只属于当时的局部投影合同，不能用于当前工作区全展开的性能结论；本轮无新设备性能样本。

`ss.*` Trace 标签只有阶段名，不含输入正文、头眼位姿或文件内容。常规呈现不使用 PixelCopy；用户显式窗口截图及Debug截图只复制已经提交的 GPU 输出，用于界面取证，不代表头显完整光学合成。

## Debug 合同

`model_workspace_desktop` 只接受类型化、白名单动作与显式解析的稳定 ID；`state.desktop.desktopSchemaVersion` 为 3，每个多轨列直接记录单窗身份和跨度，子对象列出 mode/revision、工作区/列/任务、成员唯一归属、整数跨度与实际尺寸、组件 role/exposure、转换阶段与失败、驻留保护原因、呈现实例就绪与真实租约计数。`accepted` 只表示命令已排队，临时驱动必须按 request_id 等待真实结果并等转换结束。

`model_workspace_host_capture`、`model_workspace_spatial_input`、`model_workspace_frame_hits` 保留实际 GPU 取证与射线分派，只随新 role/parked 状态适配。不记录逐帧 JSONL、输入正文、文件内容或本机路径。

## 可用性重构实现与未验边界

常驻工作台现复用普通ModelWindow、Host栅格、外壳和尺寸提交，不再单独固定画布；三个页面各有有界Lazy视口，跨页多选由ShellWorkbenchSelection持有，真实关闭才移除。全局SwitchMode、CreateTask和MergeTask分离；FOCUS内多选可明确创建一个任务或合入指定任务。容量不足时由ShellFocusLayout提出受应用约束与阅读下限限制的真实像素方案，不拆散所选成员，不缩正文贴图；预览保留原自由尺寸记忆。

ShellFrozenFrames独占冻结事务、低清LRU及短期全尺寸过渡租约；Host从原GraphicsLayer经HardwareBufferRenderer/fence和硬件Bitmap复制到独立SurfaceRenderTexture，Guest从已认证FBO在原渲染线程GPU降采样并等待非阻塞fence。没有CPU读回、磁盘图片或实时正文材质重绑；原L1导入不变。384px低清、2个输出buffer、32MiB冷缓存/96MiB合计预约有界，预约不冒充实际vendor分配。frame-commit与GPU完成/消费栅栏分开；失败拒绝交接，旧拓扑不提交。

ShellFocusRack提供固定参考左侧纵架，最多挂载3张任务卡，可翻页或滚动；卡片按组显示冻结成员。全尺寸独立冻结帧沿ShellFrameScheduler缩小到实际成员槽，再由低清图接替；恢复先准备真实目标正文，沿槽展开后启用输入。中途重定向复用原轨道保留值/速度，关闭、替换和Stage退役释放所属资源。管理成员保留紧凑可抓标题和整理尺寸操作，整体抓手按实际曲面包络放在底部；无界整理态有真实共享宽高分隔，松手只提交一次，取消不写尺寸。

区域共享抓手以中央成员阅读方向计算包络，单成员法向一致；真实抓取时通过统一调度租约携带整组位置与旋转，使用当前追踪采样，释放提交同一刚体变换后的工作参考。共享胶囊视觉为18cm×2.2cm，原30cm×6cm碰撞容错保留，视觉与命中分离。候选保留固定参考、无输入的GRID与灰色目标面GHOST，点阵使用缓存AGSL；GHOST最长边1536、GRID1024、聚焦RACK512，不再有无界EDGE卡，灰色面不是背景采集模糊。

控制叶不统一拉大：横边512×128、纵边128×512、胶囊256×64、角标128×128，注视点仍64×64，沿同一64单位画笔坐标采样并按实际纹理尺寸应用遮罩。边线用开放中心线和单峰包络，清晰芯最后绘制；点阵相位/格距固定，发现态保留既有亮度/halo，抓握再增亮扩域。胶囊使用独立清晰填充，不套角标宽描边。资源队列、Scene共享Mesh、有限备用目标与关闭顺序保持；更高采样不冒充实测性能收益。

窗口抓取要求真实pinch，Poke/Unknown不进入控制捕获，正文触碰不变；近手确认后立即启动并由同一指针推进，不依赖继续注视或移动阈值。Frame/区域/分隔保留局部8cm命中厚度，正文仍为原薄平面，不跨主体改派。边线/点阵按实际显示范围两端渐隐，恢复原发现态亮度，抓握在其上增强；格距/相位固定，画笔和Shader缓存。最新代码只静态交付，触发成功率、亮度、光学及性能未运行验证，见[本轮修订](../../../evidence/desktop/usability.md#边缘渐隐亮度基准与pinch触发修订)。

### 2026-11-09 整理菜单、成员手柄与光标入口修订

窗口整理菜单在预览应用被接受后立即关闭；窗口从自由变为管理成员时也关闭，避免旧菜单继续锚定并遮挡工作台。`WINDOW_ACTIONS` 面板不再作为 occlusion caster，只保留 receiver，因此菜单不会把后面的工作台压到 0.5 alpha 或生成羽化遮罩；菜单底部“取消”为主操作，“关闭窗口”为次要操作。

外壳按角色取稳定附件几何：自由与管理成员保持 164/224/88dp，管理成员左右段只保留透明动作层，可见标题仍为 224dp 胶囊；常驻工作台标题 Host 绘制全宽胶囊，外壳 handle 只在 hover/grab 叠加高亮，圆角与主窗口复用。`ShellFrameLayout.titleRect`、chrome 附件尺寸和位置共用同一组稳定度量，可见条与拖动命中范围一致；不再在自由/管理角色间改变附件宽度。

`WINDOW_HANDLE` 就绪改为 `frameReady && dragHandlePrepared`，不再要求正文像素 `ready`；`ShellComponents` 对 `WINDOW_HANDLE` 直接使用 `handleReady`。正文 resize 未完成时 handle 仍可抓取，正文自身仍保持独立像素认证。

尺寸事务允许 2px 的合法 configure 取整；应用真实提交的尺寸与目标差异更大时，协调器立即以 `INVALID_CONSTRAINTS/content_size_mismatch` 失败并进入 repair，不再空等 8 秒淡出。repair 在重解前调用 `adoptCommittedGeometry`，把窗口逻辑几何、sizing 与真实 committed 内容对齐，避免“目标 2125×1119、内容 2151×1210”导致 handle 永久不可用。

初次 Stage 切换在首页纹理真实可见后允许内容输入，不再仅因 `switching` 丢弃首页点击；工作台底部新增“注视光标”开关，与设置→功能→空间交互共享同一持久化值。

验证：窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96069038 字节，SHA-256 `6032d6bdc2e19247e83353e18e346ff9db0aeacc6934942a6932a217545a407f`，已保留数据不启动安装。运行、光学和实体 pinch 仍待用户手测，不把本轮构建或旧日志当作故障已解决。

### 2026-11-10 工作台输入、稳定外壳与桌面尺寸准备修订

工作台页签和底栏、首页最近应用此前整体无响应，根因不是命中丢失，而是 `ModelHostedSurface.blocked` 从普通 getter 读取 `contentInteractive`；Host 正文栅格的首帧可见性不是 Compose 状态，首次组合时 `blocked=true` 后不会失效，`pointerInput` 永久消费全部触点。现由 `ModelWindow.hostBodyVisible` 和 `ImmersiveScene.managementBodyVisible` 作为可观察状态，在窗口 tick/首帧提交后刷新；`acceptsContentInput` 在首页纹理真实可见后即允许内容输入，不再等整个 Stage 切换结束。工作台页签/底栏和首页最近应用共用该修复，聚焦桌面同样生效。

SDK 附件尺寸只在创建时生效。此前自由→管理把 chrome 从 164/224/88dp 改为 68/224/68dp，标题附件仍保持旧 224dp 栅格并被拉伸，左右按钮也按新宽度布局，形成不均匀竖条和错位。现自由与管理成员统一使用 164/224/88dp 稳定几何；管理角色只改变背景与动作，左右段透明，中间 224dp 标题使用单一实底加共享玻璃，避免应用内容透出形成色段。常驻工作台标题 Host 绘制全宽胶囊；`WINDOW_HANDLE` 在常驻角色只在 hover/grab 显示高亮，不再随 `chromeProgress` 淡出或叠加静止小胶囊，方条和左右两块半透明凸起由同一胶囊替代。

窗口整理菜单改为纯局部动作面：不再显示 `DesktopStatus`、预览计数或第二组应用/取消；动作产生预览后菜单关闭，由常驻工作台显示唯一预览与提交面。整理按钮改为开关，菜单不再因同一次外部按下被 dismiss 后又重开；自由与管理成员共用该菜单，聚焦任务编辑也走同一入口。

桌面尺寸准备改用 `ModelResizeMotion.beginDesktop`：`PREVIEW/WAITING_FRAME` 期间保持 alpha 1，不再先淡出到 0 并关闭正文平面。此前终端在 prepare 阶段失去 frame callback，8 秒超时后才因 repair 恢复；现在旧 committed 内容持续可见，真实目标帧到达后直接切到 IDLE。超时仍保留最后真实呈现并进入 FAILED，新调整是新事务。

注视光标不再追窗口均值，稳定后以最新样本为目标，保留临界阻尼平滑；视觉高亮仍按真实 gaze 命中，不改变点击目标。该调整只缩小固定注视时的光标滞后，实体眼动观感仍待真机确认。

验证：窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96071826 字节，SHA-256 `67672d364e14d2416910904421f60fc0af95379a3fab7b5d1a14e72d678500c9`，已保留数据不启动安装。设备侧通过 Debug spatial/host 注入验证工作台页签切换、首页最近应用打开、整理菜单打开/再次点击关闭、管理标题为均匀 224dp 胶囊、工作台标题为 952×96 全宽胶囊；foot Linux 窗口加入无界和切到聚焦均完成真实尺寸 1566×951 提交，转换 IDLE 且无 repair，日志为 `resize_phase=PREVIEW` 而非 FADING_OUT。未使用实体 pinch，未取得头显最终光学合成，未验证注视光标实际观感；这些仍待用户手测，不把 Debug 注入或局部主机测试写成完整设备通过。

---

[上一节：布局、真实内容与交互实现](engine.md) · [下一节：整理、底栏与曲面几何](interaction.md)
