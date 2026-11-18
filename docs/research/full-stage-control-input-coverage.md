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

## 2026-11-15 标题栏悬停收起与细柄闪烁

用户确认前轮薄碰撞调整后的边缘显示正确，同时报告两个问题：鼠标停在已展开的底部标题栏时它仍会收起；鼠标在下方网格移动时，收起细柄不断闪烁。本轮未启动应用或自行复现，源码缺陷与用户反馈分别记录，修订后仍待用户手测。

ModelWindow.animateControls的展开条件只读中央DRAG发现带、真实按压/拖动与底栏按钮捕获，没有读取ModelUiInput已有的真实鼠标悬停。左右按钮区虽然持续保有hovering，却不属于中央DRAG矩形，故550ms等待到期后仍会收起。修订新增只读hoversChrome查询：当前实际鼠标悬停叶须属于同一窗口的chrome、可见且仍可交互，沿既有显示帧更新保持时间及展开目标；中央标题继续使用原DRAG发现带。该条件不取得捕获、不冻结320ms展开动画、不扩大拖动热区，也不伪造周期MOVE；真实离开、源切换、隐藏/退役与暂停仍由原生命周期清理，原550ms等待和200ms收起保留。

另有原生标题/细柄的局部Exit缺口：原先只在当前UI raster仍被真实射线命中时保留hover，原生DRAG不属于UI raster，因此同一真实控制叶上的局部路径退出也会清掉approachMouse。现在在原PointerSample中同时记录本次真实rayHit的稳定UUID；Exit仅在设备/指针归属相同、当前rayHit仍为同一UUID且scene.isControl确认仍可交互时保留原接近样本，不生成新的Enter/MOVE，也不从Exit转到另一控制。查询复用该包已有raycast，没有新增逐窗射线、定时器或位姿历史。

ShellWindowFrame.tick存在独立的细柄亮度缺陷：只要距细柄9.5cm内有网格接近点，DRAG就进入TARGETED并直接用strength覆盖常态alpha=.62；弱接近strength趋近零时反而压暗细柄，离开接近域后又恢复.62。onlyCorner分支还会把发现角标之外的全部部件（包括细柄）隐藏。修订令DRAG发现亮度至少为自身常态亮度，角标高亮仅压制其它边框/角标、不压制细柄；真实确认其它控件时的独占、标题/细柄交叉淡化、最小化与退役保留。该问题是现有显示逻辑的确定缺陷，但本轮没有取得原故障逐帧证据，不把源码修订直接标为原闪烁已解决。

工程保持BOM6.1.9；本轮联网复查[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，索引已标6.2。[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)说明系统效果可在客户端之外执行，本轮没有据此新增眼动事件假设或SDK接口，仅复用工程现有鼠标运输和状态。用户手动检查标题、左右按钮各自静止停留，离开后正常收起，下边网格及两角往返时细柄保持可见；展开中的按钮悬停应继续完成展开，按下拖动/松开仍沿原捕获。构建及仅安装结果在当前进展与P6-051记录，未执行主机/设备测试或Android Release。

交付结果：`:app:assembleDebug checkModuleBoundaries`通过，差异静态检查及244项TODO校验通过；`install-linux.sh --configuration Debug --no-launch`保留数据安装成功。未启动应用、注入输入或截图，两项原故障保持待用户复验。

## 2026-11-15 角标接近与边缘高亮互斥

用户报告：沉浸窗口的边缘层跟随鼠标高亮，靠近角落时角标也会高亮，但有时已经很靠近角标，边缘仍同时变亮。该报告不等于上一轮底栏两项已通过，本轮未自行启动或复现。

源码确认ShellWindowFrame.reveal对边线和角标都使用距各自矩形9.5cm的三维发现范围；tick的onlyCorner却只认真实命中的角标或cornerAt的矩形内部。因此鼠标在角标热区外、9.5cm发现范围内时，角标和相邻边线都得到正strength，无法触发互斥。整理态还直接将onlyCorner设为空，跳过该互斥。边线读缓动视觉点、角标读实时点，使这份范围差异可能表现为靠近角标后邻边继续亮起；确定的是实现存在双亮路径，现场每次触发未取得逐帧证据。

修订统一矩形距离计算和发现半径常量，cornerAt支持在完整三维发现范围内按最近角标选取，实际命中的角标仍优先。tick使用实时接近点仲裁角标所有权，选中角标时清除其它边框的发现增强，不等待边线缓动/淡出。自由态隐藏其它边框反馈；整理态保留焦点成员边框与四角的常态展示，只撤掉竞争的发现增强。固定窗没有可缩放角标，不进入角标仲裁；底部细柄常态显示、真实确认抓握的独占、实际碰撞及点击/拖缩归属保持原路径，不把视觉接近当作resize命中。

回归规格覆盖四角矩形外、边线与角标发现范围重叠的点、平面外超范围及固定窗无角标；本轮只编译规格源码，不运行测试。用户手动沿四边移近四角、停留并来回移动，确认角标发光时邻边发现增强立即消失；整理态常态边框保留，离开角标后边线恢复，固定窗与底部细柄没有回退。构建与仅安装结果见当前进展，原故障待用户复验。

交付：`:app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries`通过，差异静态检查及244项TODO校验通过，Debug APK已保留数据`--no-launch`安装成功。未执行主机/设备测试，未启动应用、注入输入或截图；Android Release不在本轮范围。

## 2026-11-15 鼠标边框低延迟连续高亮

用户报告鼠标沿边框移动时反馈慢且不平滑，接受“鼠标短平滑、固定点阵上的连续亮度中心、缓存资源及显示帧合并”方案并要求实施。源码确认原路径对鼠标也使用90ms/4cm停留与omega=9的注视滤波；edgeSegmentCenter又按约2.57cm格距切换整个发光段。以上是明确的算法门槛与量化，不是本轮测得的端到端延迟或GPU瓶颈。

鼠标现在沿原Stage显示循环消费最新proximity，不再进入注视停留分支；位置和入场亮度采用20ms时间常数，离场边线采用70ms时间常数，250微米内吸附到真实目标，不外推或伪造输入。切换来源或无接近点时清除视觉跟随状态；注视继续90ms停留和原临界阻尼。20ms是滤波参数，不是输入到最终显示的延迟保证，现有命中后到下次视觉tick的帧间运输仍存在。

点阵分块仍按原格距移动，保证同一窗口格点相位不变；新增连续亮度中心，在每个分块内部改变渐变和点芯强度，跨块时以局部偏移补偿分块中心变化。中心按原512采样长轴取一纹素精度，位置收敛后相同请求复用已提交纹理；短边和两端按真实范围约束。Canvas纵轴向下，底/左边还各旋转180度，现统一上/左同向、下/右反向的纹理坐标，同时用于亮度中心和端部裁剪，避免纵边方向错误。回归规格包含四边方向、短/长边端部及跨格后世界亮度中心连续；仅编译规格源码，不执行测试。

每个ModelControlPaint缓存LinearGradient和Matrix，通过[Shader.setLocalMatrix](https://developer.android.com/reference/android/graphics/Shader#setLocalMatrix(android.graphics.Matrix))更新位置与跨度；网格、Path、Paint、Surface和纹理尺寸沿用，颜色及单峰包络不变。ModelControlVisual将glowCenter纳入原latest请求/相等性判断和单队列合并，没有新增线程、时钟、实体、Surface或CPU读回。仅亮度中心变化不使遮挡几何失效；原分块实际移位仍更新遮挡。角标互斥、底部细柄、真实碰撞/捕获及Guest正文不受视觉滤波驱动。

活动边缘的连续亮度变化会产生小纹理提交，不能称作零重绘，也不能由缓存渐变直接推导整体GPU/CPU成本下降；同时提交实际变少/变快、分块变换与纹理提交交界处的光学连续性及多窗共存均待用户确认。用户手动检查四边慢移/快移/折返、跨格与两端，静止后亮区稳定、角标仍独占、底栏不闪烁；本轮不运行动态或性能测试。构建与仅安装结果见当前进展。

本轮`:app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries`通过，差异静态检查及244项TODO校验通过；Debug APK已保留数据`--no-launch`安装成功。未执行主机/设备测试、启动应用、输入注入或截图，Android Release不在范围；性能与原故障保持待用户复验。

## 2026-11-15 边缘到角标的渐隐交接

用户手测连续高亮后报告：靠近角标时边缘突然消失、只剩角标，不自然；希望补退场渐隐并适当缩小边缘亮区到角落的间隔。源码确认上一轮discoverySuppressed直接令自由边框enabled=false及alpha=0，整理态也立即回到常态透明度，短路了原边线渐变。这是前轮为避免双亮采用的瞬时视觉互斥，不是本轮获得的GPU或设备时序证据。

按用户本次要求，显示交接替代前轮“立即清零”的规则：角标仍在原9.5cm发现范围取得视觉优先，邻边增强按实时点到角标热区矩形的距离作smoothstep递减，到6cm才完全让位；实际命中角标时直接选择让位目标。边缘透明度用35ms时间常数短渐隐，整理态只渐隐增强并保留原常态外壳，底部细柄不受影响。真实确认其它控件的独占、隐藏/退役及输入归属保持原规则，渐隐尾部没有新的捕获或命中身份；不长期同时保留两份完整高亮。

边线绘制与命中共用的端部预留从12mm减到6mm，每端向角落延伸6mm，极短窗口不超出正文边界，边缘和四角实际热区仍不交叠。没有单独延长可见标线却留下不可抓取的末端。连续亮度中心、端部裁剪、分块中心和边缘发现共用相同几何，点阵格距和相位不变，不改四角碰撞、窗口布局包络、正文尺寸或真实缩放操作。完整让位后冻结原亮区的位置/纹理，仅递减现有Entity透明度；原Stage显示循环推进，复用原资源，没有新增纹理、实体、线程或时钟。

回归规格新增发现边界/中点/完整让位的连续权重及长短边视觉留距，原碰撞不交叠、连续点阵规格保留；只编译源码，不执行测试。用户手动从四条边移近四角、停留、快速折返，检查无瞬间熄灭、完全靠近后边缘能退净、角标仍优先；检查整理态常态边框及底栏保持。本版手感、光学时长和性能未自行测量，构建及保留数据仅安装结果见当前进展。

交付：`:app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries`通过，差异检查及244项TODO校验通过，Debug APK保留数据`--no-launch`安装成功；未执行主机/设备测试或启动应用，Android Release不在本轮范围。

## 2026-11-15 单边发现与标题栏贴边细化

用户报告右下角附近下边和右边同时高亮，边/角交接仍生硬，展开标题栏与网格间存在拖拽空带，收起横条过粗且粗糙。本轮沿有界existing-panel补丁调整，继承当前Stage、窗口模型、SDK和业务布局；不生成新组件、场景或窗口。该报告不追认前轮四角/底栏全部待验项已通过。

双边增强的确定源码原因是reveal对四条边分别以9.5cm半径求强度，角标让位只把四边乘同一衰减系数，没有选唯一边。现在edgeAt在实时点处优先选真实命中的边，否则选最近矩形，8mm距离迟滞保留临界边身份；只有该边保有发现增强，切到另一边时清除旧边增强，整理态其它边只保留常态。有效接近点离开时原边沿原退场收敛，不激活第二条边；来源改变清除旧发现身份，真实按下仍走原命中/捕获。

前轮角标读原始强度、边线独立衰减，仍可能出现两条亮度曲线不同步。现在cornerMix以55ms时间常数跟随原距离权重，角标按mix增强，原选中边按1-mix减弱，二者共用一个交接量；角标离开后保留视觉身份直到该量退净，再反向恢复边缘，跨角/输入来源变化清理旧归属。边缘自己的跟随包络与角标交接分开，实际输入不等待显示进度。55ms是滤波参数，实际光学时长与平滑度待验。

自由窗标题栏中心距正文下沿由125mm改为FRAME_OUTSET+HEIGHT_M/2，约77.6mm，向上约47.4mm，上沿与下边框50mm外线相接。ModelWindowChrome.GAP_M、titleRect、永久DRAG、SDK附件位置、菜单锚点、ShellDesktopDefaults占用及近手采样共用该位置；收起热区与下边移动带有局部交叠，消除中央连续路径的空带。管理成员原有紧凑标题布局保留。极窄窗口的角标与标题可能重叠，角标显示/真实命中order从2调为3，高于按钮2；仍由统一命中差集裁剪，不跨控件改派点击，窄窗按钮可达性须用户确认。

自由窗细柄宽84mm保持，视觉高度22mm减至4mm，实际抓取仍为104×44mm；使用Canvas解析圆角实心绘制和抗锯齿，去除外围描边/光晕及内缩重叠，避免横条重新被撑粗。管理区域独立18cm胶囊保持原22mm高，不跟随应用细柄缩窄。没有新增纹理、Surface、实体、线程或时钟。

静态规格更新为边/角不交叠、连接移动带允许相接，新增右下角双边候选的唯一选择/迟滞、正文下沿到标题的连续可抓取路径、薄线与大热区分离。仅编译规格源码，不执行测试；用户手测四边临界切换、边/角正反交接、标题栏上沿尝试拖动和细柄观感，另在窄窗确认缩放角及按钮可达。PicoTheme与SDK控件沿用，定向样式检查0错误0警告；无新增设计颜色或design-spec，检查器对应设计颜色/JSON表面追踪项不适用，不声称全项目设计验收。

工程保持BOM6.1.9且无项目知识选择器，本轮未升级SDK或查询未对齐的知识图。网页工具读取失败后一次HTTPS读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[三维物体基础交互](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)成功，索引仍标6.2，仅作通用交互机制参考；使用的实体/绘制API来自现有工程及编译检查，不以新版资料证明当前固件行为。构建和保留数据仅安装结果见当前进展，运行与性能仍待用户确认。

交付：`:app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries`通过，定向样式0错误0警告、244项TODO和差异检查通过，Debug APK保留数据`--no-launch`安装成功。安装后的最终编译只更新测试规格，app打包任务保持UP-TO-DATE，应用代码产物一致；未执行测试、启动应用、注入输入或截图，Release不在范围。

## 2026-11-15 标题栏覆盖网格与捕获端点锁定

用户继续手测后要求标题栏再上移并盖住高亮网格，报告移开鼠标后很久才收起，以及快速接近后抓取时细柄和展开条同时显示。本轮未自行复现或采集运行证据，以下区分代码机制与待用户复验效果。

原参数确认为550ms离开等待与200ms收起，发现带还含25mm额外边距，鼠标虽离开可见条但仍可能续期。现在ModelChromeMotion统一LEAVE_NS=100ms、CLOSE_NS=140ms，展开仍320ms；鼠标DRAG发现边距统一改为4mm，收起/展开阶段一致，避免改变形态后丢掉自身接近条件。104×44mm实际细柄热区保留，左右按钮的真实悬停继续独立保持，眼手发现边距仍25mm。240ms只是等待加动画配置，不是本轮测得的最终显示延迟。

快速抓取的明确代码路径是ModelChromeMotion在captured时保持任意中间progress；细柄透明度1-progress、展开条progress会在拖动期固定为两者都非零。现在捕获时progress=0保持完整细柄，任意非零相位收敛到1、保持完整展开，释放再从端点续播。非零到1不改变chromeVisible，因此已建立的展开热区不重新布局；0到0也保留细柄热区，永久DRAG Entity与捕获对象不变。标题GPU帧未就绪时原细柄回退仍保留，不以端点状态伪造真实提交；首用/快速抓取的最终光学交接仍待用户确认。

ModelWindowChrome.TOP_INSET_M设为8mm，上沿由正文下方50mm移到8mm，继续上移42mm；GAP_M随条高计算为约35.6mm，显示、titleRect、碰撞、SDK附件、菜单锚点、近手采样与桌面占用继续共用该值。8mm上沿高于首排14mm点阵在确认抓取时约5.44mm的光晕内缘，覆盖网格的几何范围而不覆盖正文。角标/按钮原层序保持，窄窗可达性仍需手测；不新增遮罩、Surface、线程或时钟。

回归规格改为捕获中只保留端点、短收起配置、标题覆盖点阵且正文到标题连续可抓取；仅编译源码，不执行测试。用户手动检查展开后移开、快速接近立刻拖动、收起细柄直接拖动，以及慢速悬停后展开拖动，确认无持续双形态、无标题抖动且释放后及时收起。定向样式检查0错误0警告，构建/仅安装结果见当前进展；未启动应用、注入输入或截图，实际时延、首帧交接及原故障保持待验证。

交付：`:app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries`、244项TODO及差异检查通过，Debug APK保留数据`--no-launch`安装成功；未执行测试或Android Release。有效AGENTS与当前组件说明已同步端点锁定、位置和时序，历史交付章节保留各自版本事实。

## 2026-11-15 标题栏离开后悬停残留

后续用户反馈静止标题也循环展开/收起；本节无条件Window Exit清理假设已在[循环修订](#2026-11-15-静止标题悬停展开收起循环)撤回。本节仅保留当时版本事实，不再作为当前退出契约。

用户复验明确反馈：移开鼠标后标题栏仍长期不收起，上一版缩短等待没有解决原问题。本轮仅静态分析与部署，未自行复现；下面是发现并修订的代码路径，不把它们写成已抓到的设备事件序列。

ModelUiInput曾对Window.Callback收到的原生HOVER_EXIT与Compose局部路径Exit应用同一个“射线仍在旧叶则保留”规则；若Window退出包携带旧落点，原标题仍被判为接近，后续没有新包时每帧续期。现在所属设备/指针的Window级Exit在适配器、HMD与射线转换之前结束悬停，同时清除pointerSample、ImmersiveScene.approachMouse与旧UI悬停，并记入Window样本，阻止同时间戳的旧Stage包恢复它。Compose局部路径Exit仍核对真实叶，保留同叶保护以避免展开时误收起；按压捕获与真实拖动继续独立持有，不被悬停退出取消。

另一路明确缺陷是射线已切到不同UI叶，但新叶hit转换失败时仍保留旧hovering并跳过scene.raw，导致旧标题悬停与旧接近位置同时残留。现在不同目标先结束旧悬停，像素运输失败也不阻断有效鼠标位置更新；退化空间包仍按原合同保留，不据此伪造离开。全局取消也清除接近位置，避免失焦清理后下一显示帧以旧落点再次展开。不增加超时清除、合成MOVE、轮询或额外射线查询；100ms等待、140ms收起与常显设置保持。

Android官方[HOVER_EXIT契约](https://developer.android.com/reference/android/view/MotionEvent#ACTION_HOVER_EXIT)区分窗口/视图退出并说明事件发给此前目标；[Window.Callback](https://developer.android.com/reference/android/view/Window.Callback#dispatchGenericMotionEvent(android.view.MotionEvent))是原始窗口分发入口，不能把该终态一概当成局部路径切换。工程保持BOM6.1.9，本轮再次读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)确认当前语料6.2，未查询未对齐知识图、升级SDK或新增接口。具体目标固件的退出包行为仍需用户复验。

Debug打包、既有规格源码编译与模块边界检查通过；未执行主机/设备测试。用户手动检查：展开后移到正文、边框、窗口外空白及其他窗口均应及时收起；静止停在标题和按钮仍保持展开；快速接近抓取、松开再移开仍正常。244项TODO、差异和定向样式检查通过，Debug已保留数据`--no-launch`安装成功；未启动应用，设备效果保持待验证。

## 2026-11-15 展开标题覆盖区优先于网格

用户反馈展开标题与网格争抢，鼠标在条内移动时标题收起而网格激活，明确要求展开标题优先且覆盖区停止网格激活。此前窄窗角标优先于按钮的决定由本次要求替换；历史版本的交付记录保持，不冒充本次结果。本轮没有自行复现、注入或采集运行画面，以下为静态定位与代码修订。

旧发现路径ShellWindowFrame.sample只把中央DRAG作为标题接近候选，左右按钮依赖ModelUiInput成功运输后的hovering；与此同时，tick独立按9.5cm接近范围选择边角增强，未排除已展开标题的完整覆盖域。native DRAG碰撞仍在root的z=0，而标题/按钮显示面在z=8mm，controlSample也投影到z=0；斜视时可见标题与中央接近/命中足迹存在投影偏差。窄窗角标order=3又高于标题/按钮原1/2，因此视觉优先与发现、命中之间没有统一的标题覆盖所有权。

现在ShellFrameLayout.chromeRect从同一标题高度与实际条宽推导完整覆盖域，layout时缓存，条内接近候选只保留所属标题：中央区域保留DRAG，左右动作区以无拖动control的候选保持展开，ModelControlHover统一仲裁；不把按钮变成新的拖动面，也不扩大实际按钮碰撞。标题、按钮接近投影和中央DRAG命中共享ModelWindowChrome.PLANE_Z_M=8mm，与原显示面一致。展开TITLE_ORDER=4、ACTION_ORDER=5，高于网格-1及角标3，显示与真实命中使用同一优先关系；原生射线仍查询现有实体，不靠事件派发后把网格点击改投标题。

tick在实际标题命中、所属动作悬停或接近点位于覆盖域时抑制同窗边角发现视觉，整理态同样遵循；鼠标离开后恢复原单边/角标交接。已经按下的真实捕获仍锁定原对象，永久DRAG身份、捕获端点、100ms离开等待与140ms收起保持，不新增计时器、射线查询、Surface或纹理。覆盖域只在真实展开阶段存在，收起后恢复细柄及原网格发现。

工程BOM仍为6.1.9，未引入新SDK接口。本轮读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)确认当前语料6.2，并复查[射线命中说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_物理_基于射线的物体命中检测.md)关于真实CollisionComponent命中的要求，未查询未对齐知识图；几何和优先关系由工程现有转换/碰撞路径承担，当前固件实际交接仍待用户确认。

回归规格新增网格→标题→左右动作区反复移动→移出后恢复网格的所有权序列，几何规格覆盖完整条包含各分区且标题/按钮高于角标；仅编译源码，不执行测试。Debug打包、规格源码编译、模块边界检查通过，Debug已保留数据`--no-launch`安装；未主动启动应用、运行主机/设备测试或Android Release。用户手动检查标题和左右按钮内缓慢/快速横移不收起且无网格高亮、移到正文/窗口外后及时收起、窄窗覆盖区域优先及露出角标仍可缩放，以及中央拖动与按钮点击。

## 2026-11-15 静止标题悬停展开收起循环

用户在标题优先版本复验仍明确报告：鼠标只停在已展开标题上，标题反复展开、收起。上一轮未解决原故障。本轮未自行复现或采集设备输入序列，以下区分源代码确定的问题与尚待用户确认的最终效果，不再以编译通过替代原故障通过。

此前为处理长期不收起，ModelUiInput在Window.Callback入口对所属HOVER_EXIT直接清空pointerSample、UI悬停及approachMouse，尚未适配空间坐标或核对真实碰撞。标题出现会改变DRAG几何和邻边被裁剪部分；把经过Activity路径的退出一律解释为Stage语义离开，可撤销本来仍有效的标题接近，形成收起后重新命中的循环。仅仅提高标题层序不会消除此状态链。本轮撤回该无条件分支，Window与局部路径共用现有真实射线确认：仍命中原可交互控制，或从同窗原网格/正文进入当前展开标题时，保留实际接近；标题与左右按钮之间也按同窗语义连续，不因为替换了物理叶就收起。Exit只更新既有指针接近，不发新UI Enter，不把原网格点击重定向；真正命中别处或未命中、取消/失焦/暂停仍清理。

另一个确定的去重缺口是WindowSample原来只有二维UI消费handled=true才登记，原生标题/网格包虽然已计算实际鼠标位置却不登记；等时间戳又只拦相同action，Window Move后出现局部Exit仍能覆盖已接受的位置。现在登记所有Window已观察的被动鼠标包，ModelWindowPointerSample按设备/指针/source与时间排序，同一时间戳的局部不同hover action同样去重，更新包和其它来源仍处理。新目标像素转换失败不阻断有效位置更新的上一轮修复保留，不增加TTL、合成MOVE、额外轮询/射线或常驻绘制。

ModelWindowPointerSampleTest规格覆盖Window移动及等时局部Exit持续超过收起预算仍保持展开、更新离开可收起、跨设备/指针/source不误丢弃，以及网格→标题→按钮→标题连续与跨窗/移回网格离开；仅编译，不执行。显式Debug状态请求增加chromeState，含progress、near/gazeNear、pressed、dragging、collapsedHandleGrab、hostHover/hostCapture、alwaysVisible、persistent与managed，只在请求时读取，不记录输入坐标、标题文本或原始头眼数据，未调用该入口执行本轮动态诊断。

工程仍用BOM6.1.9及原转换/射线API，未升级依赖；本轮重新读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)确认语料6.2及[空间悬停说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)，该说明不保证Activity路径退出等于语义离开整个Stage，未查询未对齐知识图。退出策略归本项目现有Stage命中与语义所有权，不再声称此前对Window Exit的推断已获固件证据。

Debug打包、规格源码编译、模块边界、244项TODO、差异及定向样式检查通过，Debug已保留数据`--no-launch`安装。未启动应用、执行主机/设备测试或Android Release。交用户检查标题和各按钮静止停留、原网格展开交接及移到正文/其它窗口/空白后收起，最后检查中央拖动、按钮点击和露出边角仍正常；原故障保持待验证。

## 2026-11-15 收起细柄与网格外缘对齐

用户要求标题栏适当下移，收起细柄正好落在网格外缘线上，避免两条平行线。静态几何显示网格外线使用ShellFrameLayout.FRAME_OUTSET=50mm，细柄与标题中心原由8mm上沿加半条高得到35.6mm，两者相差14.4mm。

ModelWindowChrome.GAP_M改为直接引用FRAME_OUTSET，TOP_INSET_M由同一中心减半条高反推，成为约22.4mm。自由窗细柄视觉/抓取范围、展开标题及左右按钮、附件/菜单锚点、近手与鼠标接近采样、桌面占用沿现有共享常量共同下移，网格、角标与正文保持原几何。收起84×4mm细线与104×44mm热区保持，覆盖区优先、命中平面、捕获与悬停事件处理没有新增分支。本次位置要求替换此前上沿固定8mm并完整盖住两排点阵的调参目标，历史版本记录不改写；管理成员原紧凑标题位置保持其已有角色规则。

仅更新既有几何规格：收起视觉线中心、抓取中心及展开中心与网格外缘一致，并保留正文到标题连续可抓取的检查；不新增测试Gate，不执行测试。Debug打包、规格源码编译和模块边界通过；静态与仅安装结果见当前进展，未启动应用或执行运行测试。用户检查收起时单线对齐、展开/收起交接与抓取位置，原悬停循环和离开收起仍未由本轮样式修改证明通过。

## 2026-11-17 远距离菜单的射线覆盖

用户报告自由穹幕菜单上方添加调试窗可点击，下部距离/角度间歇性不可点。静态确认ImmersiveScene.entityOnRay将射线长度固定为16米，管理菜单固定在容器下方且随普通距离函数放大；14米工作距离下，名义菜单上缘仍在16米内、下缘已超过16米，属于确定的可达截断路径。用户现场当时的距离及是否还存在其他原因未做运行验证，不能把该静态反例写成完整真机因果结论。

修订由ModelHitPlanes复用原可见交互几何快照，在owner坐标缓存四角/厚度覆盖；每次查询按当前眼位加几何余量取得包含所有交互面的射线长度，继续原SDK最近命中、层序/遮挡差集和捕获，不改派点击，不把菜单置顶，不放大碰撞体。仅快照变化时重算覆盖，指针查询不新增逐窗几何计算。纯几何回归规格覆盖远菜单、倾斜面和移动眼位，只编译未执行；静态与Debug交付不代替用户复验。官方6.1.9 API页面本轮有界读取失败，复用项目已有公开rayCast及转换调用，没有使用新接口或私有语义。
