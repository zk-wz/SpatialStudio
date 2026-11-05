# Full Stage控件配色与鼠标、注视反馈

## 拖动条优先与重叠角标的进入归属

2026-11-05，用户报告眼睛或鼠标接近多个窗口下角时角标同时高亮，无法辨别操作目标，并要求拖动条优先、从窗口A移入重叠角标时只高亮A。静态确认原ModelWindow.hoverControl逐窗口独立投影，遍历角标又覆盖先前的DRAG选择，且角标同时保留独立原生HoverEffect。用户报告是故障依据，本轮未自行复现或运行测试。

现由Scene的ModelControlHover统一选择当前来源的一个控件。全部候选中先取拖动条；没有拖动条时，优先保留尚未离开接近区的已有角标，再取最近经过窗口的角标，最后按投影中心的角距离选择。没有控制候选时，以射线投影距窗口矩形的角距离更新最近接近窗口，只接受矩形外18cm内的邻域，等距按现有前后层序打破平局。鼠标每个被接受的实际包更新，避免同一显示帧内经过正文再到角标时丢失归属；注视仍沿已有获权采样和显示循环更新。离开接近区重新选择，不因静止超时换窗；只保留当前窗口/控件ID，不存位置数组，不记录或导出眼动位姿。

失选角标立即清零reveal及缩放，避免旧淡出和新高亮叠加；新选中仍走已有平滑显现。取消独立原生HoverEffect，反馈统一由现有GPU视觉叶呈现。有效来源存在时，未选中的角标退出ModelHitPlanes真实碰撞集合，迟到的失选角标事件被拒绝，不把命中B再转投A；按下即锁定控件直到释放/取消，原拖动和缩放捕获继续保留。没有可用接近来源时保留原手射线直接命中路径；普通正文与family层序未改派。系统模式互斥、失权/无样本、隐藏/退役/暂停/退出继续清理。

SDK仍为gradle/libs.versions.toml中的BOM 6.1.9，项目未设置.pico-env.json知识选择器，本轮未查询未对齐的MCP语料。联网读取[官方中文入口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)确认语料为PICO OS 6.1，并核对[官方空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)关于全部交互器与系统独立施加效果的边界；首次网页工具访问失败后经一次直接HTTPS读取成功。进入路径仲裁是本项目交互规则，不声称来自固件默认行为。Debug构建、模块边界及仅安装结果见[交付记录](device-validation-phase6.md#full-stage重叠角标与拖动条优先静态修订)。

待用户手测：鼠标和眼手模式分别从A、B正文移到同一重叠角标区，始终仅对应角标高亮；进入任意拖动条范围时角标立即消失；移出再从另一窗口进入可换归属；停留、缩放按下后跨过其它角标不被抢占；隐藏/关闭目标和模式切换不留残影；原拖动、单窗左右角缩放及最终正文恢复保持。运行结果和性能未证明。

2026-11-04，P6-039，SDK BOM 6.1.9 / SpatialUI 1.2.5。用户报告应用中心未选中的安装筛选开关和刷新图标发黑，鼠标移动及眼睛扫过控件仍完全没有动画；之前的局部补色和hover入口修订未通过用户复验。本轮只静态分析、编译和保留数据安装，不启动应用或执行测试；不能把静态覆盖数量称为已证明的黑块数量。

## 公共控件入口

离屏纹理不能直接消费纯Vibrant颜色。前版只替换部分导航/搜索的颜色，仍有直接调用SDK默认开关、图标和按钮的内容；即使点击可用，也不代表颜色与原生空间反馈能进入独立纹理。现用WorkspaceControls统一委托原SDK控件，所有现用业务调用经别名进入适配层，保留原布局、启用状态、切换语义、回调及自定义配色。

| 控件入口 | 已迁移调用位置 | 处理 |
|---|---:|---|
| WorkspaceButton | 21 | 解析背景和前景，并接入可录制反馈 |
| WorkspaceIconButton | 8 | 包括刷新、返回及媒体/文件/翻译图标 |
| WorkspaceSwitch | 9 | 检查选中/未选中的thumb与track四种颜色 |
| WorkspaceCheckbox | 1 | 检查背景、前景和边缘色 |
| WorkspaceSlider | 1 | 检查轨道、进度、高亮、thumb、分段点及符号色 |

共18个内容文件、40处调用，覆盖管理页、设置、文件管理、播放器、翻译、常驻面板，以及管理页可弹出的更新/恢复/初始化进度内容。搜索、分类和顶部导航继续使用各自已有的公共适配入口；应用卡片、最近文件、文件行、地址栏、翻译输入卡和播放器分段项补齐同一Full反馈。独立新手页不在Full路径，其原入口不因此改造。此清单不把Linux应用内部控件替换成Android控件。

纯Vibrant用SDK公开的isPureVibrant识别，并按该控件原SDK默认的语义字段读取defaultColorScheme二维回退；只有包含Vibrant标记的sRGB色才去标记，普通sRGB和Display P3等广色域色原样保留，alpha及色域保留。颜色通过组件colors接口传入，没有替换PicoTheme/LocalColorScheme或修改全局Vibrant配置。播放器的白字上下文改为LocalContentColor/LocalTextStyle，不再为文字复制整套ColorScheme。Shared继续使用原控件配置；新增适配函数不创建窗口或额外背景，Full固定底板与Shared系统玻璃的整体外观差异仍按[已有边界](full-stage-raster-colors-animation.md#正文外观与模式入口)保持开放。

## 鼠标移动的两处缺口

原Window入口只识别HOVER_ENTER/MOVE/EXIT，不能覆盖明确Pointer交互器以无按键ACTION_MOVE送达的情况。现同时在Stage的touch与generic入口识别这种被动移动，只有原source/toolType或明确Pointer交互器证实其为鼠标、没有按钮且未捕获时才运输；实际点击/拖动继续保留原路径。送到目标二维UI的被动事件明确为Mouse HOVER，不把无按键MOVE送成touch拖动，也不把手或眼动统改为鼠标。

优先使用事件实际entityUUID；被动包不能映射UI时，以Scene.rayCast查询现有真实碰撞几何，仍使用已扣除优先覆盖部分的同一几何，不新造窗口排序或点击改派。全程按Window的Global或modifier的Local进入Stage，再逆变换到目标自身平面。对照[官方射线命中说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)与本版本SDK字节码，射线归一化、默认碰撞组、16m上限、referenceEntity=owner；未更改系统光标平面。

Linux此前还依赖detectSpatialPointerEvent；SDK字节码确认它仅在changedToDown建立目标，之后跟踪该已按下指针，不能承担被动hover。现将真实命中的Linux正文纯移动直接交既有onPointerMotion/onPointerFrame，保持窗口平面坐标及modal/resize/capture门控，不发送任何按钮、不activate、不提升键盘焦点。Host仍只运输到自己所属ComposeView；没有按窗口标题或应用名特判。source原始移动包是否真的由当前固件逐个送达，尚无运行取证；不据新增入口声称事件实测通过。

## 注视与反馈呈现

[官方空间悬停说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)明确系统可在不通知客户端的情况下施加hover。独立VideoMaterial不会继承原RenderNode的系统效果。前版已有授权EyeTrackingProvider，但其数据只驱动缩放角接近，没有驱动控件区域，因此不能宣称正文已经支持注视反馈。

当前仅在系统眼手模式且获权/Full前台时启动EyeTrackingProvider，每显示帧最多一次普通控件视线查询，将位置投到所属Host raster；底条及普通控件均受同一系统模式门控，鼠标模式没有独立注视例外。切回眼手由系统模式通知直接恢复，不依赖应用点击，合同见[系统交互模式](#系统交互模式与注视互斥)。控件区域只消费当前交互来源的位置，驱动高亮和TabBar停留展开；鼠标和注视不能取或，普通反馈不额外缩放或抬起；不模拟眼动MotionEvent、不向Linux注入眼动鼠标、不点击或改变焦点。权限未允许、provider不可用、窗口隐藏、退出、暂停、退役及拖缩时清理状态。眼睛位姿不持久化、不记录、不导出，目标局部位置只作为当前视觉状态。

内置控件继续保留自己的native hover声明，不再叠加第二份native声明；Full增加可进入纹理的绘制反馈，Shared不添加这一反馈。Button/IconButton当前通过原生clickable内部的LocalIndication消费反馈，复用原图形层的实际尺寸和Shape裁剪，不在外层另画固定圆角。禁用控件不响应高亮或按压。ModelPresentationFrame只在动画值变化时请求所属raster提交，鼠标在同一区域内移动不强制所有纹理逐包重绘；注视查询不重建碰撞体、不重算羽化轮廓、不增加遮挡关系更新频率。仍使用单串行GPU提交及最新帧合并，未测量真实CPU/GPU耗时，不称与系统同开销或完全1:1。

## 静态交付与手动检查

构建、最终APK访问权限核对、样式范围及安装摘要见[Phase 6交付记录](device-validation-phase6.md#full-stage公共控件与被动输入静态修订)。新公共路径静态核对85个外部成员及27个公开类型，不再直接引用包内PointerInputChangeEventProducer。既有业务边框/固定色扫描项不作为借口修改用户原设计，也不把全业务样式标为通过。

交用户手动检查：安装筛选开关两个状态、刷新/返回图标、设置开关、文件选择勾选和播放器音量均可读；鼠标不按下扫过导航、搜索、菜单、按钮和文件行时有反馈，停留后导航展开；Linux应用鼠标不按下移动也能触发其自身悬停；已允许眼动权限时扫过Host导航/控件也有反馈。再检查进入/退出沉浸、禁用控件、窗口重叠区的光标平面和点击、按住跨窗及拖缩；Shared视觉不回退。原黑块、鼠标与眼动反馈、真实帧率和整体材质仍待用户复验，P6-039及设备Gate保持开放。

## 点击应用导航闪退的色域边界

2026-11-04，用户报告刚进入后点击顶部“应用”即退出。静态定位前版rasterColor在非纯Vibrant分支无条件调用withVibrant(None)。当前SDK ColorSchemeKt的interaction、error、alert和passable默认色使用asDisplayP3，而ColorVibrantEncoder.encodeVibrantToColor遇到非sRGB会直接抛IllegalStateException（Only sRGB color can be encode to Vibrant color）。WorkspaceSwitch创建时解析全部四个状态字段，checkedTrackColor来自interaction；即使开关初始未选中，这条路径也会执行。该路径与应用页首次创建安装筛选开关的时序吻合；Agent未采集崩溃日志或自行复现，不将此静态异常路径冒充已取得的真机堆栈或唯一崩溃原因。

已把颜色转换分为Unspecified回退、纯Vibrant回退、带标记sRGB去标记、普通/广色域原样返回。没有通过捕获异常跳过控件、关闭全部Vibrant或把P3强制改成sRGB掩盖问题；同一公共转换覆盖按钮、图标、开关、勾选及滑块。修订后的编译字节码已确认非sRGB直接跳到原值返回，不能到达withVibrant；SDK访问权限核对不等于参数契约检查，两者均须核对。最终构建、安装与用户复验见[交付记录](device-validation-phase6.md#full-stage应用导航色域闪退静态修订)。

## 输入来源互斥与原按钮轮廓

2026-11-04，用户确认前版整体明显改善，但鼠标使用中注视扫过的按钮仍同时亮，安装按钮的高亮未覆盖整个可见按钮、显示与实际尺寸不一致。静态确认旧ModelHoverRegion直接将hoverPosition和gazePosition取或，provider始终在获权且前台时启动；旧workspaceControlFeedback又在原控件外层固定16dp圆角并叠加4%缩放/2dp抬起及按压缩放，未复用Native Button实际Shape。业务组件共用不能证明这层附加呈现与Shared一致，前版反馈仍未通过本次用户复验。

WorkspaceController保留事件输入来源，Shared入口记录真实PointerEvent；Full注册系统模式观察者，已知模式覆盖旧事件锁存，切回眼手无需按下。进入鼠标模式清除注视高亮、纯注视展开及保持计时并停止提供者；其它及未知模式也不开放眼动反馈。底条不再有模式例外，模式缺失/拒读时仅保留普通事件路由，不用被动眼动、鼠标静止、键盘或计时猜测模式；按下/拖动捕获保持所属目标。优先使用原生交互器及既有HandInputPolicy识别6.2新增手射线，不单靠SOURCE_MOUSE判断手的真实归属。来源只存本会话内存，不持久化事件/位姿；这是项目明确互斥策略，不声称已还原系统全部输入仲裁参数。

Button/IconButton移除外层反馈modifier，在Full提供ModelButtonIndication。实际SDK BasicButton先设置graphicsLayer.clip=true和传入Shape，再读取LocalIndication交给自身clickable；IconButton同样委托BasicButton。因此高亮和按压覆盖位于原控件内部，使用同一原生测量区域、圆角和裁剪，覆盖背景与内容，未增加Box、透明热区、固定圆角、缩放或Surface。当前版本已具备IndicationNodeFactory/DrawModifierNode公共接口，对照[Compose交互反馈说明](https://developer.android.com/develop/ui/compose/touch-input/user-interactions/handling-interactions)及项目实际字节码核对；新node始终drawContent，使用原interactionSource处理press/release/cancel，协程随节点退役取消。

其它自有表面保留现有业务clip内的颜色反馈，移除额外的外层缩放和抬起，不再固定16dp圆角；例如应用卡片会沿原CardShape覆盖，而不会把里面的按钮再次放大。动画只请求所属raster重绘，不创建额外实体、不更改真正命中几何或业务onClick。Shared不替换LocalIndication，继续由原SDK呈现；Full仍存在既有离屏颜色/玻璃边界，不能据共用业务代码宣称两模式最终像素完全一致。

具体构建、安装与手动检查见[交付记录](device-validation-phase6.md#full-stage输入互斥与原按钮高亮静态修订)。用户应在鼠标移入和静止时扫视其它按钮，确认它们不响应眼动；再用真实空间交互切回并在已授权时确认注视恢复。检查安装按钮、刷新/返回、大小/禁用状态及改文字后，高亮覆盖完整原按钮并与命中位置一致；卡片与子按钮不重复缩放。实际视觉、输入切换和性能仍待复验，不关闭P6-039。


## 鼠标停留状态与事件流归属

2026-11-04，用户报告鼠标进入首页按钮时只短暂高亮，停留后不再反馈，但点击可以触发；增加来源可观察性、指针归属和重复包防护后，用户复验仍完全无变化，明确为鼠标移动时有反馈、静止后无效果。上一版未解决持续悬停，不能据构建安装写成通过。

ModelButtonIndication的高亮只由区域状态驱动，没有停留超时；ModelTabBar的停留展开用已有Compose动画，ModelPresentationFrame和indication逐动画值请求所属纹理提交，不依赖下一个鼠标MOVE。静态核对现有持有的当前RenderNode不会在自身提交后清空；本轮没有增加帧轮询或重写动画参数。尚无实际事件序列/纹理取证，不能由静态核对排除其它运行问题。

先前修订仍留下一个直接清理分支：同一设备/指针的HOVER_EXIT会无条件leave，即使退出的只是SDK代理或局部Compose路径、射线仍落在实际Stage叶上；这也会在scene.raw中清掉角标接近状态。无效或退化的空间样本同样可能被当作“未命中”清理。前一版的归属和重复包保护不能覆盖这些情况；这是确定的可达代码分支，是否对应本机鼠标静止后的实际事件仍未动态证明。

当前HOVER_EXIT先用该包有效空间射线查询现有Stage碰撞体；仅在仍命中当前同一个raster、目标可见/可交互且投影落在自身范围内时保留局部悬停，不向所属UI发送退出，也不让scene.raw清理接近状态。不同目标或有效射线未命中时退出；Exit不会先给另一个目标发送Enter。非有限或长度小于0.00001m的退化射线，以及无法投影到平面的被动包，不作为物理离开的证据，保留最后有效状态、等待后续有效样本或生命周期清理。没有周期合成MOVE，也没有利用窗口优先级改派目标。

WorkspaceController输入来源保持Compose可观察，Window与Stage统一Pointer及空间来源分类；鼠标静止不会切回注视，非所属退出和已处理Window的重复/旧Stage包仍被排除。真正换目标、有效射线离开、明确空间接管及隐藏/销毁/暂停都会清理；新增Stage Window失去焦点时取消输入，避免保留旧控件状态。对外不记录事件正文、眼手位姿或运行日志，状态仅在本会话内存中。

[Compose输入派发说明](https://developer.android.com/develop/ui/compose/touch-input/pointer-input/understand-gestures)区分逐次hover命中和按下捕获；[MotionEvent退出语义](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)定义的是对应View边界，不能直接推导独立Stage可见叶也已离开。PICO官方中文索引本轮未能读取，复用会话内已读取的官方悬停说明及锁定SpatialUI 1.2.5制品，不推测系统新增协议。额外真实射线查询只发生在退出包和原有无目标被动包，不在静止时按帧查询、不重建碰撞、不重算羽化或持续重绘。

最终构建、安装及手测项目见[本轮交付](device-validation-phase6.md#full-stage鼠标退出与持续状态静态修订)。持续高亮、停留展开、移出至空处/系统区域不残留，以及原点击与拖缩仍待用户复验，P6-039保持开放。


## 滚轮转发与连续点击的取消重入

2026-11-04，用户确认鼠标悬停开始有效，但滚轮未映射，应用中心多次普通点击后闪退；用户补充并非固定单次点击触发，没有明确最后一项或崩溃堆栈。只据此确认鼠标响应改善，不扩大为全部反馈、注视/几何和设备Gate通过；闪退保持未定位，Agent没有采集日志或自行复现。

静态确认Window入口白名单遗漏ACTION_SCROLL；Linux的独立被动命中只发送onPointerMotion/onPointerFrame，SDK自身按下后建立目标的探测器不能保证接到空闲滚轮。现Window与Stage共用被动鼠标/滚轮运输，Host通过自身二维View的dispatchGenericMotionEvent接收ACTION_SCROLL；复制PointerCoords时保留真实VSCROLL/HSCROLL轴和小数值，仅归一化已识别Pointer的source/toolType，不把滚轮改成触摸移动或注入按钮。无新空间目标的滚轮用同一设备/指针最后有效位置查询当前碰撞几何，不按窗口优先级挑另一个目标；缓存只在会话内保存一个位置，退出/取消/空间接管清理。

Linux空闲滚轮沿同一真实命中进入既有onPointerAxis(WHEEL)/onPointerFrame，捕获中的旧入口也消费同一单位契约。SpatialUI 1.2.5 MotionEventAdapter字节码对AXIS_HSCROLL直接取值，对AXIS_VSCROLL取反后产生scrollDelta；本模块将其还原到项目公共androidScrollToWayland再转Wayland表面距离，保持Shared的8单位滚轮策略及分数刻度，不重复反转。原始Host轴不走该转换，由其Compose处理。实际Scroll/Up完成后请求所属raster重绘一次；后续Compose内部动画覆盖仍开放，通用源改造因透明回归已撤回，见[帧管线](full-stage-frame-pipeline.md)。没有以固定频率刷新维持输入。

按住模型底柄时滚轮仍只调距离，Guest已捕获的流保持原Stage路径；Window入口在这两种状态下直接旁路，避免先raw一次再交回Stage重复调整。未按下的普通正文滚动不activate、不抢键盘焦点，也不触发拖动距离。

连续点击的静态审阅发现输入清理可重入：原cancel在向View发送Cancel后才清capture/last，leave在向View发送Exit后才清hover；嵌套send又把外层dispatching无条件置false。若焦点/退役回调在其中重入，就可能再次操作旧事件/状态。现先取出并解除所属状态，再通知View，原事件只由本次清理在finally回收；leave持有独立Exit副本，send恢复进入前的重入标记，Up在onClick前结束捕获，Enter回调取消后不恢复已退役hover。按钮反馈仅在节点仍attached时请求draw，迟到动画不能触碰脱离的节点。没有吞异常、捕获崩溃后继续或按应用名特判。

这些是静态可见的生命周期缺陷及修订，缺少堆栈不能据此断言就是用户本次闪退原因。对照[Android滚轮事件和轴定义](https://developer.android.com/reference/android/view/MotionEvent#ACTION_SCROLL)及项目锁定SDK制品，PICO中文索引读取仍失败，复用已有官方资料；未改变SDK版本或采用隐藏系统接口。最终构建、安装及人工检查见[交付记录](device-validation-phase6.md#full-stage滚轮与连续点击静态修订)。

## PICO键盘触控板滚动路径

2026-11-04，用户澄清慢于Shared的输入是PICO键盘触控板滑动。已有[Shared真机记录](device-validation-phase6.md#蓝牙触控板滚动诊断)确认双指手势编码为SOURCE_MOUSE、TOOL_TYPE_FINGER、CLASSIFICATION_TWO_FINGER_SWIPE，通过dispatchTouchEvent的DOWN/MOVE携带AXIS_GESTURE_SCROLL_Y_DISTANCE和历史采样，开始/结束可以无轴；不能仅看鼠标滚轮HSCROLL/VSCROLL或ACTION_SCROLL。该记录是既有设备证据，本轮没有重跑或更新设备build。

静态确认Shared Linux路径已有触控板距离轴优先、旧比例轴回退、逐历史采样、固定起始目标和linuxTouchpadScrollPercent；Full此前只读取Compose.scrollDelta并送WHEEL，Window旁路又只接收hover/move/scroll而不接收完整触控板触摸手势，导致距离轴、历史和速度设置遗漏。此前鼠标刻度8单位的对比不能排除这条根因。

新增ModelTouchpadScroll以同一个decodePointerAxis解析gesture距离及比例轴；ModelUiInput在普通点击/hover运输前认出双指流，按device/pointer/downTime保存初始命中的Host栅格或Linux窗口和锚点。零轴DOWN、结束及取消均只归所属滚动流，无有效命中也不落为点击；手势中不重新挑窗口。Window已处理的触控板包在Stage入口去重，隐藏、退役、暂停及取消清理状态，事件仍由各自运输者回收。

Linux以窗口内容像素读取距离，旧比例轴按该窗口buffer尺寸解码，复用withTouchpadSpeed并以FINGER发送；motion/frame与axis/frame保持分开。整张Stage视口不是单窗口的输入表面，不能拿其宽高作分母压缩滚动量。速度设置沿现有provider Flow同步，不新建一套偏好或任意倍率。普通鼠标刻度仍走既有8单位规则。

Host使用窗口当前hostDensityScale把逻辑内容像素映射到自身栅格像素，再除目标ViewConfiguration的水平/垂直滚轮系数，转换为该实际UI可消费的ACTION_SCROLL；垂直轴反向、横轴同号，原deviceId保留。后续SDK仍乘同一目标系数，避免把距离像素当作滚轮刻度再次缩小或放大。此为Full本地触控板事件适配，不向系统注入鼠标点击，也不宣称其fling和Shared触摸流完全相同；附属层栅格比例及绝对手感仍待头显确认。

依据：[Android MotionEvent距离轴与分类](https://developer.android.com/reference/android/view/MotionEvent#AXIS_GESTURE_SCROLL_Y_DISTANCE)、[ViewConfiguration滚轮系数](https://developer.android.com/reference/android/view/ViewConfiguration#getScaledVerticalScrollFactor())、SDK BOM6.1.9/PICO UI1.2.5已核对的轴转换及AndroidConfig。已有PICO中文语料已联网复查；新逻辑只复用Android公开轴/系数与现有Shared解码，不访问新的隐藏SDK接口。

本轮Debug构建、模块边界及规格源码编译通过，规格未执行；最新安装与摘要见[交付记录](device-validation-phase6.md#full-stage键盘触控板滚动静态修订)。待用户用同一PICO键盘比较Full/Shared纵向、横向、短慢滑/长快滑、Linux速度设置及抬指不误点；历史采样的实际到达与所有内置面板、惯性和性能均未运行验证。


## 系统交互模式与注视互斥

2026-11-05，P6-051。用户否定鼠标模式下眼睛扫过底条也会展开；该行为来自上一版为消除点击门槛而增加的错误例外，并非用户要求。当前以系统真实模式统一门控采样、底条、正文和导航，眼手模式无需点击，鼠标模式仅响应鼠标。

静态来源为同一20261001目标固件：WorldSpace.apk SHA-256 c722d1dd6b6443865a5ae28fa3efaf3f124ec8264536a8a1b69a59deb93dd8fa，SpatialRuntimeService.apk为ceb6f12eb369e64778fadad6f53f408ca296995d98c8ac10f79dae77a279b9b9，libspatial-runtime.so为c14b48ee51b404231d5c2976ad19d0c8af1ea299a69f68904aac2e06e1612233。REA Android入口不接受JAR，APK入口所需JADX MCP未配置；未更改连接或安装工具，使用已有Android dexdump、LIEF及Capstone只读分析，以下为普通静态工具证据，不是REA Evidence或设备执行结果。

WorldSpace的SettingsObserver静态初始化为spatial_interaction_model调用Settings.Global.getUriFor，init注册ContentObserver，onInteractionModelChange经getGlobalSetting读取Int再原样调用GlobalParamsSetting.interactionModelChange。其APK内libworldspace.so与提取件SHA-256同为b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda；JNIExport::GlobalParamsSetting::interactionModelChange位于0x3ee4ec，直接把传入整数写到全局交互模式，不做重编号。SpatialRuntimeService的RenderUtils.setInteractionModel(I)V直接将整数写入同名Settings.Global项。

libspatial-runtime.so导出getInteractionDeviceName(INTERACTION_MODEL)位于0x850c44，按mode减1索引0x10a4da8七项字符串表，静态对应如下；这是锁定固件合同，不是Spatial SDK公开稳定常量。

| 值 | 固件名称 | 应用注视策略 |
|---|---|---|
| 1 | hmd | 禁止眼动反馈 |
| 2 | gaze_controller | 禁止眼手反馈 |
| 3 | gaze_pinch | 眼手：获权后允许 |
| 4 | controller | 禁止眼动反馈 |
| 5 | hand | 禁止眼手反馈 |
| 6 | mouse | 鼠标：禁止眼动反馈 |
| 7 | hmd_pinch | 禁止眼动反馈 |
| 缺失或其它 | 未知 | 禁止眼动反馈，仅保留普通事件路由 |

应用仅使用公开Settings.Global.getInt/getUriFor及ContentResolver.registerContentObserver读取和监听，不写设置、不调用固件私有方法、不模拟输入；进入/恢复先注册再读，回调走Main Handler，暂停/关闭注销且忽略迟到通知。来源已知时系统模式优先于残留事件，离开眼手即清除眼动样本、UI注视和纯注视展开；实际捕获不被清理为另一目标。只在模式变化记录workspace_input_mode状态，不记录视线位姿、目标或输入正文。Android接口参照[Settings.Global](https://developer.android.com/reference/android/provider/Settings.Global)和[ContentResolver](https://developer.android.com/reference/android/content/ContentResolver)。

用户随后确认当前模式逻辑正确，该确认限现有鼠标/眼手互斥反馈；具体读取/通知时序、其它模式及恢复尚未独立取证，没有用ADB读取状态或运行实验。未知/读被拒绝时不启用眼动，不用超时或鼠标静止补成眼手。静态构建、仅安装和当前未验范围见[交付记录](device-validation-phase6.md#full-stage系统模式限定注视静态修订)。
