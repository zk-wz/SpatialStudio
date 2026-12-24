# 布局、真实内容与交互实现

[沉浸空间（Spatial Shell）：源码映射与演进](README.md)

### 既有实现与交付

2026-11-15，Host输出移除FRAME_DROPPED额外刷新，无遮罩且源/密度/方向和目标保持时复用最终绘制根，子树仍真实同步；所有羽化和边缘渐隐继续完整重绑，Main及真实commit所有权不变。新增Trace只用于用户手动操作的分段观察，构建/安装与性能证据分别记录于[渲染分析](../../../research/graphics/frames/windows.md#2026-11-15-原生界面提交与无遮罩根复用)，不据静态复用认定卡顿解决。

2026-11-10 21点反馈已形成[二轮可用性Plan](../../../plans/desktop/usability/README.md)，本轮只读调研与文档修订，未实施运行代码。下文“普通输入焦点不导航、管理成员只保留紧凑标题、所有候选灰色、右侧管理面”等是当前源码事实，不是继续实施的目标；目标现改为确认点击终态后的无界居中、成员菜单/整理/关闭底栏、下方菜单、已有成员真实让位、新成员灰候选、直立姿态和连续缩放释放吸附。不要将下面历史交付段落作为新语义验收依据。

新调查确认`ShellRegionPresentation.visibleManagedMembers`仍把`ModelImeEndpoint.active→LinuxImeView.inputActive`当作整组位姿移动阻塞，后者实际是Guest文本输入enable；该静态语义错配与用户Host/Linux焦点差异吻合，但缺现场拒绝状态，唯一运行根因未证明。首页首击仍待定位；本轮Windows ADB只读证据与未证明项见[分册](../../../evidence/desktop/workspaces.md#空间桌面二轮交互反馈与只读取证)。新实现必须同步本映射、调用者及指南，不能只改UI文案或删像素/捕获认证。

三状态桌面及配套的元数据、策略、转换、调度、组件、驻留、Host 会话、区域界面、设置与 Debug 桌面入口已按新职责写入代码；同一 `WindowId` 在自由、无界、聚焦与停放之间保持业务身份，桌面只拥有拓扑，不复制注册表事实。

统一集成、核心架构/算法主审、主机回归、Debug 构建与保留数据安装已完成；按当轮授权取得下表有限真机证据。具体成品、失败/修复、运行步骤与清理边界只在[本轮真机记录](../../../evidence/desktop/states.md#spatial-shell三状态桌面集成与首轮调试)维护，不把实现、主机测试或局部运行合并成完整合同通过。

旧五预设、`ShellWorkspace`、`ShellLayout`、`ShellSnap`、`ShellWorkspaceOverlay`及其专属测试已删除，不保留兼容别名。历史验证记录保留当时版本事实，不作为当前入口说明。

2026-11-15无界交互修订：删除点击居中队列/恢复及其日志，Select对无界只发布编辑选择，不旋转或切换活动工作区；明确Navigate/Center仍复用原行级投影。管理导航文案为左旋转/右旋转/上移/下移。自由/成员共享底部400dp三段标题栏、GPU细柄及原展开时间线，左侧返回/最小化，右侧成员将置顶替换为移出容器；常驻工作台476dp独立胶囊保持。移出按钮沿Remove→原预检计划→Apply与真实首帧事务执行，不改变已有校验。删除ShellDesktopWindowMenu、局部菜单状态/挂载/组件分类、专用模式图标和失效资源。布局的底部/横向包络覆盖完整底栏，列高容量与聚焦包络使用同一事实；成员点击分类仅保留整理选择，捕获及静态规格继续保留。见[专项Plan§11](../../../plans/desktop/management/entry.md#11-无界点击与底部标题栏统一)。

2026-11-15移出落点修订：保留管理模式的局部退出不再走ShellFreeLayout的左上扫描，ShellDetachedLayout用提交后可见成员的真实目标内容/底栏/附件包络求左右角边界；保持源高度及观察者到源窗的阅读半径，恢复各窗自由尺寸/距离曲线，落点一次朝向本次用户位置。原自由窗仅作为占用，零成员复用唯一空容器尺寸；全体退出到FREEFORM仍沿原批量布局。Remove取消自动reveal，并把预览/应用后的目标设为ShellTargetId.Region；Scene将交互焦点目标与键盘输入窗口分开，真实就绪后归还可用成员输入，空态无伪造业务身份。容器前景组同时进入ModelFamilyPriority与ModelWindowStack，使实际显示/命中/遮挡一致；显式自由窗激活撤回，不写持久pin。见[Plan§12](../../../plans/desktop/management/tracks.md#12-移出落点与容器焦点修订)，运行仍待手测。

2026-11-15操作面板与常态拖缩修订：删除arranging/overview字段、Arrange/Overview/Center及面板专用步进/解散/重排列命令和Debug入口，DesktopAction仅保留四方向。ShellRegionPage仅拥有Menu/Operations互斥显隐，独立operationsKey/anchor/0.46×0.18m面板只显示四按钮，上移NEXT_CONTEXT、下移PREVIOUS_CONTEXT；旧成员树、状态/预览行及增减助手删除。成员FREE_FRAME/MEMBER_RESIZE在常态共享原几何/捕获/模态/首帧认证，不依赖selected；WindowFrame移除持续边角基线，管理窗与自由窗共用四角发现与抓取反馈，不绘制已撤销边线，鼠标、授权注视或近手接近单角即可显现，拖动缩放草稿/网格/松手事务保持。Tiled候选从模式启用时稳定预挂载，不在抓取中创建宿主。见[Plan§13](../../../plans/desktop/management/tracks.md#13-操作面板与常态直接操控)，运行待用户手测。

2026-11-15左右旋转/层内居中/一格间距修订：ShellOperation左右改为NEXT/PREVIOUS_WINDOW，基础索引不改；ShellTilingLayout正式与连续预览共用centeredColumnTop，按真实像素高+footer/附件打包在本层居中，整数跨度只负责容量/记忆。无界独立TILED_GAP_M=SNAP_STEP_M=0.08m，不改变自由/聚焦默认间隔；可见横向包络排除隐藏frame/corner，固定窄窗不再被纯槽宽撑开；中切平面求一格清距，三个观察方向保留不交叠，不各附一份名义留白。SpanTarget读取同一成功计划的实际尺寸/跨度/位姿，GHOST显示真实落点，手中灰替身及固定对角保持；松手沿原事务连续到新布局。见[Plan§14](../../../plans/desktop/management/tracks.md#14-左右内容运动层内居中与一格间距)，运行待用户手测。

## 架构决策

Shared Planar WindowContainer 仍是默认，Full Stage 是非默认沉浸工作区；不更换容器声明、SDK 或 Linux 架构。Shell 管理稳定窗口身份、桌面拓扑与呈现，不创建第二个 SRT/Smithay，不合并 Linux 内容纹理。

已经发出的 Linux 启动可能在 Shared/Full 切换过程中才提交首窗。合成器宿主保留该窗口的最新有效呈现请求，切换结束后在实际生效的空间创建窗口。占位与真实首尺寸、元数据和客体尺寸调整按同一 WindowId 交接。客体关闭、退回父窗内嵌或会话停止时清理尚未呈现的请求。切换前已存在窗口按[窗口交接](../shell/presentation.md#shared-与-full-的窗口交接)更换呈现端。

|实现|责任与约束|
|---|---|
|SpatialWindowHost / WindowContainerRegistry|业务窗口、内容生命周期、generation、presentationRevision、contentReady 与端点版本；WindowId 不随模式或停放变化，映射迭代保留首次注册顺序|
|WorkspaceController|Shared/Full 模式切换与进程内桌面所有权；显式 Shared/Full 切换保留业务，三种桌面互转不更换空间|
|ShellSceneController|Stage 编排：把桌面计划与预览落到窗口目标/尺寸/输入开放，暴露命令结果、预览、转换阶段与驻留；普通输入焦点不导航也不换布局|
|WindowMetadataStore / WindowMetadataKey|按 WindowId 的类型化纯记忆：呈现基准、自由布局、平铺槽位、聚焦任务位置、最小化/置顶意图；revision 整批提交，非法项不部分写入，真实关窗才清除；常驻 Dock/控制锚使用独立 Stage 控制状态|
|ShellDesktop / ShellDesktopSnapshot|唯一拓扑真源：工作区/列/槽位与任务，成员唯一归属，selected/arranging/overview；不持有 Entity、Surface、会话或帧状态，状态未变不发布|
|ShellDesktopController|唯一命令入口 `request(ShellDesktopCommand)`；生成预览、应用/取消、拒绝原因；正常 UI、键鼠与 Debug 均调用它，不直接改状态表|
|ShellTilingLayout / ShellFocusLayout / ShellCurvedViewport / ShellDesktopPlan|纯策略与投影：独立整数跨度、窗口实际包络、按列拆任务、曲面局部映射与舒适域。结构求解后由 `ShellTiledGeometry` 和 `ShellFocusGeometry` 缓存，`ShellProjectedWindows` 覆盖本次投影。|
|ShellTransitionCoordinator|预检→内容准备→单一提交→协调运动→输入开放；等待本次真实尺寸与首帧，提交前再等来源呈现的真实退出（非计时），失败可诊断并只修复真实发生的尺寸变化，迟到帧不能提交旧拓扑|
|ShellFrameScheduler / ShellMotion|Stage 唯一最终位姿写者与帧时钟；Window/Region 目标、DIRECT/RESIZE/ACCESSORY/DESKTOP 租期与 epoch；解析临界阻尼轨道保存当前值与速度，暂停/恢复不跳时|
|ShellComponents|按角色与 kind 解析 NONE/DISCOVERY/VISUAL_ONLY/INTERACTIVE，驱动既有绘制、命中、遮挡与资源绑定；登记即应用初始结果（含 NONE），租约按登记实例身份退役，重复 key 明确拒绝|
|ShellResidency|VISIBLE/WARM/PARKED 与保护原因（捕获、模态/IME、Guest 拖放、内容准备、运动、截图、播放媒体）；普通 warm 至多 2 个，冷窗不参与帧扫描|
|HostContentSessions|文件管理 ViewModelStore、媒体控制器/快照/Surface 交接、可保存 UI 状态；不持有 Activity/View/Compose 树，真实关窗才释放会话|
|TranslationSessions|翻译 ViewModelStore 与端点所有权；会话转移只更换 Owner，forgetEndpoint 只清端点|
|ImmersiveScene / ShellRegionPresentation|区域拥有独立语义 id、目标、root/控制锚/把手与面，先于窗口接收区域事件；停放只退役本次呈现，业务注册与会话保留|
|ShellInteraction|正文、滚动、Window Frame 与 Region Frame 的单一输入捕获及配对释放；真实空间接触、鼠标与触控板保持各自协议|
|ModelWindow / ModelResizeMotion|既有 GPU target/ticket/revision、真实首帧、预览与最终尺寸事务；唯一最终位姿出口为 `applyPresentedPose`，成熟提交与栅栏协议不重做|
|ModelHitPlanes / ModelOcclusionRegistry / ModelWindowStack / ModelWindowLayers|真实碰撞精确裁剪、GPU 羽化、置顶与近距离例外；所有实际显示叶共享层序|
|ModelHostRaster / ModelWindowToolbar|Host 主线程硬件录制与真实 commit；自由窗口保留三段底部操作条与永久拖动 owner，管理成员只有紧凑标题、不显示局部整理/关闭动作（成员操作由工作台与区域控制面承担）；按钮叶与拖动叶分离|
|ModelWindowList / ShellDesktopControls|常驻窗口索引、桌面入口、模式选择与预览、工作区/列/成员或任务/成员索引、窗口整理菜单；列表来自注册表并复用原业务入口，不另造应用中心|

窗口整理菜单以 340dp 明确测量内容宽度，使用所属窗口实际 contentGeometry 的每像素米制和原 LocalDensity，不把默认宽画布强制压成固定米宽；背景复用 workspacePanelBackground，保留 PicoTheme 文字角色及原按钮。关闭/外部取消仍沿同一 ModelPanelEntry 生命周期。

## 三状态桌面：当前实现

自由多窗不持有管理拓扑；新开业务窗口默认自由。无界桌面使用 `ShellDesktopRow → ShellColumn → ShellSlot` 的稳定 id，工作区与显示序号分离；每个窗口最多属于一处，`membership` 由当前拓扑一次重建，不从帧循环或冷窗扫描推导。聚焦桌面使用 `ShellTask → ShellTaskMember`；任务关闭与成员关闭分开，空任务收敛，最后一个成员离开后回自由。

无界策略以应用真实 min/max、固定能力与每窗 pixelsPerMeter 求整数跨度：列内共同宽度、成员整数高度、显式编辑的高度保持、余数按原顺序分配，放不下时给出新列/其它工作区或明确拒绝。自由策略在参考面安全域内按阅读顺序做有界、无交叠展开；空间不足返回可观察的拒绝/受限结果并保留窗口，不把所有窗堆到同一点。

聚焦策略使用连续尺寸与稳定分区，不继承整数格；多轨每列一个窗口，超宽横带按列边界形成多个任务；显式 `CreateTask` 容量不足时拒绝并给可调整预览。TILED↔FOCUS 优先恢复仍有效的记忆，否则按确定顺序生成对方拓扑；单列本身无法放入时明确报告具体成员，不静默缩小或遗漏。

普通输入焦点只改焦点与层序，不触发导航或重排。导航仅在明确命令、区域控制或导航带滚动时执行；已完整处于舒适域时不移动，超大正文无法完整纳入舒适域时仍可明确居中，不因此隐藏或拒绝真实正文。首次从自由窗转换时采样当前追踪参考并居中主要窗口，预览和确认共用该采样；已有桌面加入成员不重置参考。区域抓拖复用原生朝向规则并同时携带成员与参考的完整刚体变换，不缩放网格尺寸，释放保留同一参考。

### 冷几何与当前工作区完整投影

无界结构求解一次就落地为`ShellTiledGeometry`：每行保存成员顺序、槽位矩形和窗口→位置表；聚焦的`ShellFocusGeometry`保存真实尺寸与包络冷条目。计划通过`ShellProjectedWindows`覆盖层叠加活动行及纵向邻域的全部非用户最小化正文，远处工作区继续保持不持有呈现资源的冷条目；总览、驻留和受影响集合读取同一覆盖层，不复制全量后台窗口表。

导航、居中、重定位、设置重投影与无尺寸失效的恢复在源拓扑、已应用拓扑和几何有效时复用`reproject`。槽位减去所在行的Double原点后再转换Stage浮点；不再按32°/55°域过滤正文，也不创建无界EDGE或带回卡。参考重定位只变换现有布局，不附带最小导航偏移，避免抓拖释放后窗口重新滚动。

曲面使用保留逻辑x/y间隔、前向深度渐近有界的开放曲面；零曲率退化为平面，远列不绕回或静默丢失。阅读朝向仍对固定阅读参考，舒适角只影响明确导航。完整标题、附件与厚度包络仍执行OBB相交判定，先按保守横向包围范围排序扫描并剔除远邻，避免所有活动窗口无条件两两做精确碰撞。真实相交返回包含成员ID的明确拒绝，不能以去掉成员冒充成功。后台聚焦任务保持冷条目，不读其事实。

成员约束或实际面板包络变化经`geometryChanged`置脏，仅在无进行中转换、预览、抓取与捕获且成员不忙时重新求解；普通选择与焦点只发布状态。当前工作区全部展开会保留其全部正文资源，后台回收与用户最小化不变；几何和资源改变尚无本轮设备性能证据。

当前入口只使用三状态桌面与显式整理；普通自由拖动掠过区域不会加入，成员移出必须经过明确命令与预览。

## 输入与动画

空间事件使用SDK detectSpatialPointerEvent及实际Stage collider；窗口控制只接受DirectPinch/GazePinch/RayBasedPinch或鼠标Pointer，不以Poke/Unknown的pressed作为抓握。近手DirectPinch从确认按压即启动原操作，消费所属指针的实际view-local position3D增量，沿原ModelWindow/区域操控和唯一调度器呈现，不额外套远距射线深度重建；Final pass负责Up/Cancel。SDK拖动识别器仅驱动远距pinch/鼠标，其回调不重复驱动或结束近手操作。四边/四角仍从当前显示值接管，缩放松手只提交一次；鼠标原显示帧采样、增益、惯性和15m边界保持。

Host 正文、顶栏和工具面板共用 ModelUiInput。空间输入统一由无目标谓词的公开 detectSpatialPointerEvent 返回 SpatialPointerInfo，按 targetedEntity、view-local position3D 和 pressed 建立捕获；不使用 getRuntimeDragData、视觉光标或二次射线猜首次 pinch。首个已按住样本建立 Down，同一 pointer 后续为 Move；Up 即使目标/坐标缺失或 pressed 迟到也释放，Final pass 补齐丢失终态，Cancel 不转换为点击。鼠标 hover、滚轮及触控板保留独立原生元数据桥和精确碰撞查询，所有权由 ShellInteraction 决定。

Hover、视觉注视点与选中轮廓不激活窗口，不注入正文点击，不改变布局。捕获固定 owner/window/pointer，刷新必须完全匹配；同一物理操作只有一个 owner。显式新输入源选择先终止旧操作，悬停不抢占；SDK Cancel、暂停、失焦、移除和模式切换统一清理。30 秒无所属输入的租期是丢失终态的安全回收，不是手部跟踪失效检测时延。真实空间接触转换成所属 ComposeView 的局部 2D MotionEvent，不将屏幕偏移或 PICO 空间元数据再次套用到本地坐标。

眼动仅在 Full 前台、系统眼手模式、运行时权限允许且 provider 可用时订阅真实样本；250ms 未收到新样本便移除视觉点。设置→功能→空间交互提供“注视光标”持久化开关，未保存时默认关闭，只控制视觉，不改变点击目标。ShellGazeMotion 以固定 64 槽、240ms 滑窗和至少 160ms 停留评估角度 RMS/前后半窗中心漂移，稳定后以临界阻尼和 0.2° 死区跟随；黑点、白描边、小光晕使用 20mm 无碰撞平面。外壳线基准在正文外 50mm，四角以同一基准绘制连续圆角；局部最长 18cm 线段与两排稀疏点阵共用一个 64px 平面和羽化，不使用 3D 光源。点阵格距与相位固定在窗口局部坐标；有界显示贴片只按整数格距切换被激活的格点，首尾限位仍保持相位，同格内不更新位置，不增加逐点实体、GPU 目标或逐帧网格上传。参数与物理眼手观感仍待集中头显验收。

边线渐变与点阵列强度按实际显示的起止范围计算，不能在扩大贴片上渐变后裁出接近全亮的中段；发现态不再乘额外0.68，原描边Bloom与点阵halo基准保留。确认态使用更宽、更亮的描边和缓存halo，并提高点芯亮度、扩大激活邻域；不改变格距、相位或实际命中。渐变Shader仅在显示范围改变时重建，不新增Surface、离屏层或逐点Entity。物理可读性与亮度尚待用户确认。

桌面运动由 ShellFrameScheduler 按 Stage 帧时钟采样：同一目标不重启，重定向先采样当前值与速度再改目标，暂停冻结呈现时刻，恢复不吞入停顿时长；平移、尺度与 alpha 共用解析采样，旋转用最短弧并保持切向速度连续。减少动态效果直接到目标但保留内容准备与真实首帧。业务动画、原生手势滤波、环境渐变和 GPU commit 各自协议不变，只由桌面出口合成一次 alpha。

需要角色交接的转换在目标真实内容准备完成后，先以同一帧时钟收起来源呈现，再联合提交拓扑与元数据、完成隐藏位姿运动、展开目标并开放输入；不以定时器假定首帧，也不让旧角色和新角色在不同位置同时接收输入。减少动态效果省略中间运动，不省略内容与版本校验。

交接闸门读取调度后的实际呈现alpha而不是计时：`prepareHandoff` 用 DESKTOP 轨道把受影响机身淡到 0，只有全部 `desktopAlpha` 降到 0.001 以下才继续提交；减少动态效果或本次没有拓扑与参考变化时直接通过，等待期间保持 COMMITTING 且不设超时或重试。取消预览只清预览并用 `restoreTargets` 把已提交计划的位姿与 alpha 交回调度器，源拓扑从未改变，因为提交只发生在闸门通过之后；modal、依赖面板或 Guest 拖放在转换中出现时同一帧取消预览并中断本次计划。该门控不是GPU像素或光学验收证据。

失败与迟到帧按来源恢复：失败保留源拓扑和源 `freeLayout`（成员首次进入时观测的内存尺寸），只对真实提交尺寸发生变化的成员 repair。放弃的本次交接把它自己渐隐的窗口集合作为唯一来源事实：无尺寸变化时按真实状态交还 alpha 1，自由来源从当前位姿续接，仍属管理桌面的成员回到已提交目标，已最小化、先前隐藏、正在关闭或准备期新建的窗口不弹出；有变化时以 `allowResize=false` 按真实提交尺寸重解，并把本次渐隐且仍存活、确实可见的窗口并入受影响集合，避免几何未变却停在 alpha 0；平铺拆开不兼容列、聚焦拆开任务，仍无解才把受影响成员移出为自由并写入最小化意图，无关自由窗不动、不做补偿或假回滚。失败后到达的旧 Surface 首帧只更新真实尺寸事实，不复活已失效计划。

## 工具附件

FullTranslationPanel只声明业务正文、尺寸和分离动作，不再拥有面板内缩放线标或pointerInput。ModelPanelResize连接现有ShellWindowFrame：附件只创建右上/右下两个实际外角，沿同一绘制、碰撞、hover及Stage捕获路径；ModelHit以所属面板区分同一源窗的角标，不能让附件捕获点亮/结束源窗相同方向的角标。缩放用ModelGesturePlane固定按下平面、ModelResizeMotion复用灰色GPU预览和真实帧恢复；从实际挂载变换求左侧铰链，宽度右移半差、高度中心不移并按拖动竖向位移的两倍对称变化。拖动不更新Compose尺寸、不卸载正文、编辑器或滚动状态，UP只提交一次model.resize，按目标实际像素帧恢复；关闭/退役/Stage销毁精确释放外角、预览及捕获。翻译展开挂载不依赖focused，曝光走REQUIRED_PANEL而非OPTIONAL_TOOL的selected分支；未使用的源窗只观察existingModel，不因保持全窗挂载而预建全部会话。320×600dp/20°折角及accessorySeed的root scale/pixelsPerMeter分离保持。

附属翻译松手后按精确目标像素和所属raster的contentFrameCommitted确认真实GPU帧，不把panelVisible/交互曝光当作帧提交条件；最终尺寸提交显式请求绘制，8秒失败期限保持，失败只记录一次尺寸/帧状态摘要。released只阻挡仍忙的已松手事务，恢复IDLE/FAILED后沿canBegin允许重新缩放，不能永久丢失外角。Full Host编辑上下文保留当前活动Stage/所属焦点内的编辑租约，真实指针点击可重新绑定已经丢失的本地会话；虚拟键盘/物理键仍进入同一HostTextInput，切换源/暂停及销毁沿原释放路径，不依赖代理Window取得原生焦点才承接实际点击。

空白展开同样需要Android编辑器及GPU栅格实际首帧；附属翻译的空间进入动画从所属真实内容帧就绪开始计时，不能让冷布局/首次输出耗掉动画时间。TranslationSpeech只在用户首次朗读时初始化AudioManager/AudioAttributes/AudioFocusRequest，仅释放实际申请成功的焦点，空白面板初始stop不再触发音频系统调用；没有Trace证明唯一卡顿根因或已完全消除。

翻译沿用既有会话和 ViewModelStore，通过实际测量尺寸及完整位姿种子在首次显示前完成移交；不复制正文，不以默认尺寸伪装连续分离。Full 为每个源窗复用一个 TranslationWindow 委托，窗内面板与原翻译窗共用这套按键、返回、划词读取和分离命令，不另写第二套面板逻辑；分离工具接管同一 TranslationSessions 会话，只把 Owner 换到工具 WindowId，不复制正文。侧边工具栏的翻译按钮走 toggleTranslation，沿原窗口显示与焦点交接打开面板。ImmersiveWorkspace 的 Window.Callback 在 dispatchKeyEvent 先把“打开／关闭翻译”“划词翻译”等按键交给 scene.translationKey，命中后由同一 translationShortcutPresses 归属按下与抬起，未命中才回落到原分派和编辑器。Full截图端点同时提供该TranslationWindow的capture回调，截图翻译/识字使用同一窗口抓帧与框选，详见[Full截图Plan](../../../plans/navigation/FULL-SCREENSHOT-PLAN.md)。

分离后不保存源窗ID或相对位姿关系，不注册后续跟随驱动，不提供策略切换或回附。独立窗口直接使用 TranslationPanelBody 占满正文区；普通窗口框架及其输入、尺寸、显隐和布局路径不变。

会话记录在 TranslationSessions 的 WindowId→Owner 表中，所有权变化直接驱动 Compose 对所属会话的读取。Stage Activity 重建、窗口退役和 scene.close 只调用 forgetEndpoint：端点置空，ViewModelStore、草稿、图片和结果保留；真正关闭容器才按自身 WindowId 结束会话并清 store。源窗关闭只结束自己的会话，已分离工具不受影响。模态对话框及 popup 仍遵守原父窗约束。

---

[上一节：当前实现与窗口管理改动](status.md) · [下一节：热路径、首帧与可用性检查](render.md)
