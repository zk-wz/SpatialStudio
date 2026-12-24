# 悬停、边缘与角标

[Full Stage控件配色与鼠标、注视反馈](README.md)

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

用户随后确认当前模式逻辑正确，该确认限现有鼠标/眼手互斥反馈；具体读取/通知时序、其它模式及恢复尚未独立取证，没有用ADB读取状态或运行实验。未知/读被拒绝时不启用眼动，不用超时或鼠标静止补成眼手。静态构建、仅安装和当前未验范围见[交付记录](../../../evidence/pointer/hover.md#full-stage系统模式限定注视静态修订)。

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

---

[上一节：公共控件、输入互斥与点击](routing.md) · [下一节：拖动、滚轮与控件状态](details.md)
