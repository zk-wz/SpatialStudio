# 注视、鼠标悬停与控件反馈

[指针、射线与窗口拖动](README.md)

## Full Stage系统模式限定注视静态修订

2026-11-05，P6-051。用户明确报告上一版在鼠标模式下看向控制条也会展开，要求仅进入眼手模式时响应注视；此前绕过模式门控是Agent修订错误，不能解释为用户允许底条例外。保持眼手无需点击和25ms响应，但恢复整条反馈的严格模式互斥。未自行运行设备或复现。

已静态恢复目标固件WorldSpace/SpatialRuntimeService的真实模式信号：Settings.Global.spatial_interaction_model；3为gaze_pinch眼手、6为mouse，完整来源、方法、地址和摘要见[模式证据](../../research/input/controls/hover.md#系统交互模式与注视互斥)。当前新增只读ContentObserver，进入/恢复读当前值，系统通知直接切换来源和提供者；已知模式覆盖残留输入来源，避免鼠标后必须先点击才能恢复眼手。仅眼手且获权时启动眼动，底条/正文/导航统一受限；鼠标及其它/未知模式禁止，切出眼手即时清除纯注视展开和保持计时，已有真实操作捕获保留。权限、暂停/退出清理及日志隐私沿原合同。

源码不写系统设置，不依赖鼠标静止、眼睛位置或固定超时猜模式。新增四项模式边界规格覆盖鼠标对旧Spatial事件的优先级、进入眼手无需按下、其它模式与未知值禁止注视；只编译未执行。最终Debug assembleDebug、checkModuleBoundaries及窗口compileDebugUnitTestKotlin通过，41项JNI导出一致，TODO/diff静态校验通过。最终APK SHA-256为d292aa46c0eeace25295bd41d38b5b7c742c4d8c33ffc9a46dc1c759baeb7066，从本轮Debug固定快照以install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK；供给沿用当前Debug本地testing。未启动应用、Guest、窗口、截图或运行主机/设备测试，未清除数据，Android Release及G0～G6状态不变。

用户手动复验两条边界：鼠标模式下把鼠标停在底条之外，扫视底条不得展开，普通按钮也不能响应眼动；切到系统眼手模式后不点击应用，直接看向底条应展开；再切回鼠标应清除纯注视展开。当前固件普通UID的键可读性、通知到达与真实模式切换效果尚未验证，不能据静态恢复及安装宣称通过。

## Full Stage底条注视无需点击静态修订

2026-11-05，P6-051。用户报告眼睛看向底条响应仍不及时，似乎需要先点击一次才出现，明确要求手眼模式只看过去即可展开；未确认前版注视修订通过。本轮不自行复现、启动、截图或采集设备数据。

静态路径明确：workspaceInputSource在Pointer后只接受明确空间按下/拖动切回SPATIAL，syncEyeTracking同时在Pointer停掉提供者，而底条tick也按同一来源丢弃视线。这让纯视觉接近继承了点击切换门槛，实际设备是否还存在其它追踪因素待复验。现获权且Full前台即保持EyeTrackingProvider真实回调，读数继续核对STARTED/SUPPORTED；底条空闲纯视觉接近独立于输入来源锁存，无点击或停留门槛。注视展开指数响应从55ms改为25ms，鼠标、收起及550ms离开保持不变。

普通按钮/导航/缩放角仍使用当前输入来源；底条注视只改变自身视觉状态，不将来源改成Spatial、不抢焦点、不点击或向Guest注入鼠标。UI按压、Guest、模型拖动或触控板有捕获时暂停该独立注视入口；暂停、失权、退出移除监听并清理样本，眼睛位姿不记录或持久化，不用头部朝向替代。权限请求仍沿用原流程，没有新增弹窗。该版引入了错误的底条模式例外，用户后续明确否定；当前以[系统模式限定修订](#full-stage系统模式限定注视静态修订)为准。

资料复用本会话已联网读取的官方[视线追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)及[DataProvider状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_dataprovider-使用说明.md)；BOM6.1.9/SpatialUI1.2.5不变。只在已授权、支持且有效样本存在时计算真实视线，不承诺权限未允许或追踪不可用时也展开。当前合同见[组件设计](../../research/workspace/immersive-workspace.md#底部标题条与置顶)。

最终Debug assembleDebug、checkModuleBoundaries与窗口compileDebugUnitTestKotlin通过，当前41项JNI导出一致，TODO/diff静态校验通过；未执行主机或设备测试。最终APK SHA-256为8866575572c13b33a5277cf0b50b30945e644c8112516d5fa629d056dd452f07，从本轮Debug产物固定快照，以install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK。应用供给沿用当前Debug本地testing，未启动应用或Guest、未截图、未清数据。Android Release及G0～G6状态不变，既有置顶/拖动/切页修订保留而未据此记为复验通过。

用户手动检查：已授权情况下启动进入Full，手和鼠标不点击，直接看向底条应迅速展开；用过鼠标后，松开全部按钮并看向底条也无需先点一次。普通按钮不因鼠标模式下的扫视同时高亮；正在拖动/点按/触控板操作时，扫视其它窗口底部不应抢占当前操作。实际时延、捕获边界和整体开销仍待用户确认。

## Full Stage进入无界面静态修订

2026-11-04，用户报告有时进入沉浸后眼前没有任何UI，刚触发一次；没有固定步骤、画面或堆栈。Agent未启动应用或自行复现，按静态启动链路修订，不宣称已确认此次故障唯一根因。

静态发现呈现器attach后立即markReady，早于定位/挂载和首帧；首页又以eye.y小于0.25m拒绝位姿，且SDK latestData有初始零位姿占位，单靠高度不能区分真实采样。默认入口在模式提交后可能重复openStage，眼动授权原先也可能提前打断启动。现通过公开DataListener接本次会话采样，按STARTED/SUPPORTED与有限位姿判断，去掉绝对高度门限；回调只写volatile引用，主线程定位，暂停移除监听并隔离迟到数据。没有读取内部timestamp、固定高度回退或按经验草稿强加采样延迟。

首页已placed、未最小化、根启用、正文真实hostFrames大于零且当前bodyRaster可见后才发布就绪；暂停/解绑撤销，恢复等待新采样。显式进入清旧ready，原Shared窗口在整个事务成功后才关闭，超时关闭本次Stage并保留入口及失败状态；默认入口已有就绪呈现器则不重复打开，恢复失败保留入口，不自动销毁保留的应用。首次眼动授权延后到首页就绪与切换完成，既有授权/provider边界保持。原理与未知项见[进入就绪与空白边界](../../research/workspace/immersive-workspace.md#进入就绪与空白边界)。

Debug assembleDebug、checkModuleBoundaries与compileDebugUnitTestKotlin通过，规格只编译未执行；本轮范围样式0错误，Main保留2条既有collectAsState生命周期提示，未标全范围零警告。扩展追踪/数学及模型访问范围后核对201个外部成员/73个公开类型，最终APK DEX标记通过；TODO与本轮diff通过。APK SHA-256为e4ba4c38449700153d019159afb2de9c535175a26bdac513797b9a3ebed381a2，已按install-linux.sh --configuration Debug --no-launch保留数据安装，pm path和已安装APK摘要一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认正常进入、退出再进入及坐姿/重新定位后的首页显现与位置；若启动失败，原入口应保留可操作并显示失败状态。首次眼动授权前应已有首页，允许/拒绝后都能继续操作；既有滚轮、连续点击稳定性和拖缩仍按原问题待验。延迟recenter、完整系统恢复及真实可见性/性能没有新运行证据，P6-039与设备Gate保持开放。

## Full Stage鼠标持续悬停静态修订

2026-11-04，用户报告鼠标进入首页按钮只瞬间高亮，停留后消失，但点击正常；本节交付随后被用户复验为完全无改善，持续hover未通过。静态确认高亮动画没有停留超时，而来源普通字段未被derivedStateOf观察、非鼠标/无目标包可leave、Window与Stage重复包没有归属判断，Stage被动路径未启用已有真实rayCast回退。这些可达路径与现象吻合，未采集运行事件或复现，不宣称已证明唯一根因，详见[持续悬停分析](../../research/input/controls/routing.md#鼠标停留状态与事件流归属)。

来源现为Compose可观察状态；Window/Stage统一明确Pointer与空间来源分类，非鼠标被动包不清鼠标hover。记录当前hover的设备/指针及已处理Window样本的来源/时间/动作，忽略非所属退出、同源重复或旧Stage包；动作不同的同毫秒真实退出仍处理。Stage有效被动包沿现有真实碰撞求目标；鼠标静止保留最后局部位置，真正移出、换目标、明确空间接管及隐藏/销毁/暂停正常清理，没有周期假MOVE或全场轮询。点击捕获、原Shape内反馈及原业务回调保留。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive与模式按钮样式0错误/0警告，扩展输入包访问范围后静态核对140个外部成员/45个公开类型，最终APK DEX确认这45个依赖类型公开，TODO与本轮diff通过。APK SHA-256为42a46b8076ef216a1eb2fca9bdfb71ee4a159b0d5a4782e9651b28b4c60d54e4，已通过install-linux.sh --configuration Debug --no-launch保留数据安装，pm path与安装包摘要确认一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动检查：首页按钮上停住鼠标应持续高亮，移开后平滑消失；顶部导航停留应保持并展开；跨按钮/窗口、移到空处和点击后再停留应正确切换且不残留。鼠标使用中扫视其它控件不应抢走高亮，真实空间操作切回后注视按授权恢复；原点击、切页和拖缩保持。实际效果与性能未复验，P6-039及设备Gate保持开放。

## Full Stage输入互斥与原按钮高亮静态修订

2026-11-04，用户确认前版整体明显改善，但使用鼠标时注视按钮仍亮，应用安装按钮的高亮与可见尺寸/轮廓不一致。静态确认旧区域将鼠标/注视直接取或，且反馈在原控件外固定16dp圆角、缩放/抬起，与Native Button自己的Shape并非同一出口。业务和布局共用不等于附加反馈呈现相同；原反馈仍未通过本次复验，范围和依据见[输入来源与原按钮轮廓](../../research/input/controls/routing.md#输入来源互斥与原按钮轮廓)。

现由WorkspaceController持有输入来源，从Shared模式入口/确认的真实事件继承到Stage。鼠标接管即清除注视并停止本会话eye provider，只有明确空间按下/拖动才恢复，鼠标静止、移出或键盘不自动触发切回。区域只消费当前来源，捕获期间不被其它悬停流抢占；既有原始HandInputPolicy处理6.2手射线，不盲信SOURCE_MOUSE。授权和provider生命周期保持，没有记录或持久化位姿/输入正文。

Button/IconButton改用原控件内部LocalIndication。SDK字节码确认BasicButton设置同一graphicsLayer的Shape及clip后才安装自身clickable/indication，IconButton委托同一实现；Full反馈不另测量Box、不硬编码圆角、不加透明命中层或缩放，Shared继续原LocalIndication。其它自有表面的外层额外缩放/抬起也已移除，沿业务clip绘制。新node随attach/detach管理动画，只请求所属raster重绘；真实帧率、像素和性能未取证，不声称完整原生1:1。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive及模式按钮样式0错误/0警告，静态核对89个外部成员/29个公开类型，最终APK DEX确认这29个依赖类型公开，TODO及本轮diff通过。最终APK SHA-256为40b62e83a49f5cb985e659f0b9982d3850a06d233328456152cfa24ecfab4013，已按install-linux.sh --configuration Debug --no-launch保留数据安装，pm path与安装包摘要确认一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认：用鼠标进入沉浸，移动/点击/静止时扫视其它按钮不产生注视高亮或角标；真实空间操作切回后，在已授权时注视恢复。安装按钮、刷新/返回、禁用和不同大小/文字状态的高亮应覆盖整个原控件且与命中一致；应用卡片和子按钮不重复缩放；原颜色、切页、窗口优先命中和拖缩继续保持。具体效果未复验，P6-039与设备Gate开放，不据总体改善批量关闭既有问题。

## Full Stage应用导航色域闪退静态修订

2026-11-04，用户报告进入后点击顶部“应用”即闪退，前版不能标通过。静态确定公共rasterColor对所有非纯Vibrant颜色无条件withVibrant(None)，但SDK强调色interaction及部分状态色为Display P3，Vibrant编码明确仅接受sRGB，否则抛IllegalStateException。应用页安装筛选开关在创建时即解析checkedTrackColor，未选中也会执行此路径，触发时序吻合；未采集设备堆栈或自行复现，不称唯一运行根因。

已按Unspecified、纯Vibrant、含Vibrant标记的sRGB、普通/广色域四种情况处理。只有已编码的sRGB才去标记，普通及Display P3颜色原样返回，保留色域及alpha，不捕获异常跳过控件或强制改成sRGB。修订后字节码确认非sRGB分支不能到达withVibrant；依据见[配色契约分析](../../research/input/controls/routing.md#点击应用导航闪退的色域边界)。

Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive样式0错误/0警告，86个外部成员/27个公开类型访问检查通过，TODO及本轮diff检查通过。最终APK SHA-256为5684d72623ab47bd06528f2ef19be126c240557831be31b3703023429b831714，install-linux.sh --configuration Debug --no-launch已保留数据安装，部署确认的安装包摘要一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动重新进入沉浸，点击顶部“应用”，确认页面可持续显示，再切换安装筛选、使用刷新/搜索及进入设置；原黑块、鼠标/注视反馈及正文材质的验收继续保持开放。原闪退未复验，P6-039及设备Gate不关闭。

## Full Stage公共控件与被动输入静态修订

2026-11-04，用户报告应用中心安装筛选开关未选中时发黑、刷新图标发黑，鼠标移动和眼睛扫过控件仍完全无动画；上一版hover不能标通过。静态扫描将18个内容文件40处按钮/图标/开关/勾选/滑块调用统一委托WorkspaceControls，按SDK字段解析纯Vibrant并保留原RGBA和alpha；管理页更新/恢复弹窗同样覆盖。现有自有可交互表面补齐可录制反馈，Shared继续原配置，没有替换全局主题。覆盖清单及边界见[控件与输入分析](../../research/input/controls/README.md)。

鼠标入口补充明确Pointer的无按键MOVE及touch/generic两入口；被动包无UI实体时用公开Scene.rayCast查询同一真实碰撞几何，不重选优先窗口。SDK原指针检测器只在按下时建立目标，Linux现另将被动纯移动交既有sink，不发送按键、不activate。眼动复用既有授权provider，每显示帧至多一次真实命中查询，目标局部视觉状态驱动控件高亮和展开，不模拟输入、持久化或记录眼动；退役眼动目标不取消其它窗口的鼠标捕获。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行；JVM静态核对85个外部成员及27个公开类型，最终APK DEX确认这27个依赖类型均PUBLIC，未恢复包内producer引用。公共immersive路径样式0错误/0警告；扩大到18个业务文件仍有12项既有扫描错误（11项播放器固定色标注、1项最近文件边框）及34项建议，未为了扫描改动既有设计，也不称整范围样式通过。TODO及本轮diff检查通过。

最终APK SHA-256为6bede84b5d08b16cc20c239ff7c59e79248d33b4d8920a3b82af217a67ffc7af，按install-linux.sh --configuration Debug --no-launch保留数据安装；仅查询pm path及已安装APK摘要确认一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试，Android Release不在范围。

交用户手动检查安装筛选两状态、刷新/返回、设置开关及其它控件颜色；鼠标不按下扫过Host控件与Linux正文时的反馈；已授权眼动下Host导航/控件高亮和停留展开；进入/退出、重叠区光标及点击、拖缩和Shared视觉。真实事件包、可见像素、性能和正文玻璃材质仍待复验，P6-039及设备Gate保持开放。

## Full Stage进入即闪退静态修订

2026-11-04，用户报告点击进入沉浸模式后应用直接退出。静态检查发现前版ModelUiInput在Scene初始化时跨包构造SpatialUI 1.2.5的PointerInputChangeEventProducer；SDK及最终APK确认该类无PUBLIC标记。Kotlin可见性抑制不能改变JVM访问权限，这条初始化路径存在确定的IllegalAccessError缺陷；未读取运行日志或自行复现，不能冒充已取得崩溃堆栈或证明唯一根因。依据和修订见[输入适配分析](../../research/graphics/full-stage-raster-colors-animation.md#进入沉浸即闪退的静态修订)。

已删除该字段、构造及clear调用，改用JVM公开类型和成员建立hover元数据封装，再关联原MotionEvent；不新增另一套手势识别，不改跨窗命中或隐藏错误。Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格仅编译未执行；APK DEX静态核对替代类型公开且ModelUiInput无包内producer引用，TODO及本轮diff检查通过。最终APK SHA-256为8a06bba521cdf66254127d6415975a1fad36a58417f88e31a77c3414d26fbd0b，按install-linux.sh --configuration Debug --no-launch保留数据安装，部署确认的已安装APK摘要一致。

未启动应用、Guest、开窗、注入输入、截图、采集运行日志或执行主机/设备测试，Android Release不在范围。交用户手动点击首页进入沉浸，确认不退出、首页/常驻面板正常出现，再检查鼠标移入高亮、停留展开与退出切换；进入闪退尚未复验，正文材质/字体采样和其它P6-039验收仍开放。

## Full Stage鼠标悬停入口与正文外观边界

2026-11-04，用户复验确认前版高亮/停留展开仍完全缺失，模式按钮错误出现在所有栏目，并新增正文颜色、纹理及字重观感与Shared不同的反馈；前版动画不能标通过。静态修订增加Stage Window级真实鼠标hover入口，在Compose空间命中路径过滤前恢复SDK元数据，仍只交给实际entityUUID所属UI；window坐标用Global、modifier用Local。模式入口仅HOME可见，其它栏目仍组合返回退出监听。移除raster整页默认黑色前景覆盖，Full正文显式复用PicoTheme，Shared菜单/搜索恢复默认组件配色；没有重写ManagementPage或调整字体字重。

已确认Shared默认Material.Regular与Full固定FileManagerColors.Surface灰底/独立纹理不是同一种背景；二维颜色回退不包含原生Vibrant混色。正文外观差异仍未解决。Host栅格收敛可能影响字体采样，但没有像素证据证明粗细变化的唯一原因；未贸然增加所有窗口的GPU预算。入口、官方资料、SDK静态证据及限制见[分析记录](../../research/graphics/full-stage-raster-colors-animation.md)。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行。样式整范围扫描为1错误/16警告，唯一错误是ManagementPage.RecentFileRow在HEAD已存在的border，不属于本轮修改；保留现有页面设计，没有为消除扫描结果顺带改边框，不能称整范围样式通过。TODO与本轮diff检查通过。最终APK SHA-256为9b518ad3ff67861215281d223f8ecaf59049bb12d53ea7fc645c42b52e645358，install-linux.sh --configuration Debug --no-launch已保留数据安装，部署确认只读取pm path及已安装APK摘要且一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行任何测试；Android Release不在范围。

用户手动检查：首页独占模式入口，其它栏目返回退出确认保持；导航/菜单移入高亮、停留展开、按下释放动画及切页后持续响应；优先命中平面和角标接近不回退。正文仍应对照Shared检查颜色、材质、字重和清晰度；事件包、真实帧率及性能未证明，P6-039和设备Gate保持开放。

## Full Stage顶部导航原生组件静态修订

2026-11-03，用户反馈首页导航进入正文、选中项黑块、移入无动效以及点击后消失。静态对照当前SDK TabBar字节码及固件View分发，确认顶部-88dp偏移被取反、替代Button/前景颜色与原生不符，以及原空间RenderNode hover不能自动作用于独立GPU raster。已恢复TopFront/TopCenter/-88dp，使用原生选中前景角色与固定88dp画布内裁剪/alpha，实际命中位置驱动即时高亮及延迟展开；应用中心/设置侧栏接入同类可录制反馈，通用Full附件改为可读浅色底板。旧动态高度造成反复GPU目标分配是可确认风险，尚未证明是点击消失的唯一原因；原生材质、参数和边界见[组件分析](../../research/workspace/full-stage-native-tabbar.md)。

Debug构建、模块边界和规格源码编译通过，未执行测试；样式0错误/0警告、TODO207项及本轮文件检查通过。APK SHA-256为d5b5f254cd0fbf3784d925f1252afcc0a5abd8584a1c4b84ac4b2a5b31b1f782；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功，设备base.apk摘要一致；未启动或执行动态测试，Android Release不在范围。

交用户手动确认导航处于主窗上方、选中首项可读、移入即高亮且停留展开、移出收起、反复切页后导航不消失，以及分类/设置侧栏和弹窗文字可读。实际hover包、黑块与消失复验、材质外观及性能均未证明，P6-039保持开放。

---

[前篇：鼠标跟随、惯性与滚动（2）](mouse-2.md) · [后篇：优先命中与平面坐标](hit.md)
