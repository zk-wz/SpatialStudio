# 窗口边框、距离与缩放角（2）

[指针、射线与窗口拖动](README.md)

## Full Stage拖动随动与缩放透明修订

2026-11-02，PICO Swan、PICO OS6.2.0（设备build display为6.2.0）、Android16/API36、Spatial SDK BOM6.1.9；APK为Debug versionName1.0/versionCode1、targetSdk36，供给清单1.0.56与APK版本分别记录。用户确认上一版移动轨迹接近原生，但快速停止缺惯性；Mousepad、Firefox等Linux路径符合部分预期，首页/内置文件管理器/内置播放器缩放时正文不退、结束后不能点击，终端角标缺失，并要求薄平面热区、悬停放大及Full导航/分类栏动效。用户中途允许必要动态测试，现已明确停止；以下设备结果均在停止前取得，之后仅静态整理，不追加设备操作、主机运行测试或安装。Android Release不在范围。

移动中保持原55ms位置lerp/旋转slerp响应；指针停止25ms或松手后，保留显示速度，以20rad/s、阻尼比0.55的弹簧越过目标后衰减收敛，不继续外推目标。四项新增JVM覆盖移动随动、按住急停越过目标、释放保留速度及停止后继续拖动；与6项缩放、7项面板测试合计17项通过。参数为本项目调校，不把[固件局部静态参考](../../research/input/full-stage-native-motion.md)解释为已恢复完整原生曲线，实际头显惯性手感仍待用户确认。

Host与Linux使用不同显示链。静态确认代理Entity的opacity不能直接代表SDK原生面板内容显隐；最终Host在GraphicsLayer中持续记录真实正文并按alpha回放，移除零尺寸sentinel，只有已记录当前正文draw尺寸/revision/ticket后所属根的硬件帧才允许恢复。V2 ViewLink与Stage共用根，legacy ViewAttachment可有独立根；当前设备日志出现legacy路径，不能混为一谈。正文使用稳定Attachment key及自适应测量，文件管理器Model、编辑器、滚动及播放器会话保留；未采用会重建正文的按尺寸替换key路径。

设备明确测得首页逻辑目标2400×1520而未适配的实际Host正文只有2400×1440，等待1520高帧不可能完成。最终将逻辑/空间几何和Host栅格分开：实际Stage像素预算决定统一缩放系数，正文与附属面板同步LocalDensity，栅格几何保留精确物理宽高，SDK挂载及Popup/输入换算消费实际像素与对应密度；不改变Linux纹理路径，不使用CPU上传或软件呈现。Debug的GraphicsLayer截图是显式GPU读回诊断，不进入产品显示主路径，也不等于PICO最终光学合成截图。

| 受影响路径 | 停止前最终Debug设备结果 | 证据边界 |
|---|---|---|
| 首页初始像素预算 | 逻辑2400×1520、实际2273×1440、densityScale约0.947，真实内容帧到达 | 证明实际Host正文尺寸与帧门控，不证明最终光学清晰度 |
| 首页放大与还原 | 逻辑3000×2000以2160×1440渲染；恢复2200×1300后栅格1:1，均回IDLE/alpha1、可交互；正文初始化次数始终1 | 使用产品同一缩放事务，未用实体鼠标射线执行3D拖角 |
| 首页显隐 | 真实记录图层缩放前/后可见，预览图像全部像素alpha=0 | 灰色预览是独立GPU模型，最终半透明光学观感仍待头显确认 |
| 缩放后的导航 | 实际面板点击可切应用中心并出现260×904分类栏，再返回首页；Tab标签hover后高度112→160→112 | 注入真实View鼠标事件，未替代实体光标/手眼命中验收 |
| 内置文件管理器 | 1200×800→1360×890，实际尺寸帧恢复IDLE，正文初始化1；预览记录图层全透明，恢复后实际工具栏点击进入多选，界面出现复选框 | 没有选中、修改或删除文件，未扩展文件业务矩阵 |
| 内置视频播放器 | 已准备的BBB视频正常出图，1920×1080→2080×1170后继续播放，正文初始化1；预览记录图层全透明，恢复后点击画面显示播放控制条与进度 | 验证TextureView实际图像和恢复交互，不扩展媒体性能/编码矩阵 |
| 内置终端 | 正常首页入口产生2148×1200真实内容帧，GPU目标经历3次分配后canResize=true、两个角标实体启用 | 修复目标首帧后遗漏重新布局；实体角标最终外观/热区仍待头显确认 |

角标图形现在共享一个视觉组，局部64×64mm、厚1mm的透明碰撞平面包裹约38mm的L形图案；热区不跟随视觉缩放，悬停/按住平滑放大到112%。只有固定尺寸约束才隐藏角标，首帧或GPU目标准备状态只限制交互。Full附属层加入独立透明度和轻阻尼缩放/位移，条目使用SDK spatialHoverEffect，顶部标签由真实Enter/Exit驱动展开；初次版本在hover描述回调写状态引发通知循环，已移至输入事件并在最终版本正常进入Full和交互，不把该失败版本记为通过。

最终Debug的assembleDebug、checkModuleBoundaries及上述17项JVM通过，沉浸目录SpatialUI样式0错误/0警告；静态TODO和diff检查通过。最终APK SHA-256为`78e2ebc76f8847fc3dff35c1c40a2a9201658a256c6e37c79f2066bce0679d71`，已保留数据安装。停止前自建终端、文件管理器和播放器均正常关闭，最后已取得的状态仅保留Full首页；最终进程crash buffer为空，这不等于完整稳定性通过。未清数据、未重新初始化rootfs，测试中未调整全局屏幕/电源或持久系统设置。

本地原始元数据与诊断PNG留在项目tmp的本轮fullstage文件中，设备端对应临时JSON/PNG已在停止前清理，不入Git、不记录文件正文。用户现已禁止后续动态测试；剩余惯性手感、薄平面角标实体命中、分类栏空间悬停/进退场观感、跨面板捕获与生命周期保持待用户手测。P6-039保持进行中，G0～G6与现有Release范围不因这些定向结果改变。

## 沉浸组件接口与缩放事务

2026-11-02，用户确认初版已证明有效性，并要求恢复顶部导航原有外观、提供现用窗口组件的Full对应实现及动画，解决缩放卡顿/偶发消失。此前允许最小动态专项；用户随后明确“之后不要再进行真机测试，只静态运行”，已停止设备操作，后续仅静态分析、检查与编译，不再测试或安装。

源码确认连续缩放反复创建Surface/材质/mesh并等待首帧；现分离逐帧轻量预览与最终内容提交。正文120ms渐隐，最终一次尺寸提交并匹配当前目标及实际configure内容commit后180ms渐显；Host保持旧buffer直到最终布局并等待匹配revision/尺寸的硬件帧。用户确认原生保留半透明或毛玻璃底板；当前Host/Linux共用单层58%不透明度模型预览，未实现真实模糊，预览无碰撞。操作柄由窗口自身持有，缩放期移除自有正文命中，最终真实几何后恢复；原生面板仍由SDK管理输入。原生浏览器具体白名单机制尚无独立证据，不把Full模式解释为拥有系统特权。

新增WorkspaceAugment/TabBar/Toolbar/Subwindow/SpatialPopup/AlertDialog/Snackbar接口及统一面板动效，导航复用原图标、文字与SDK公开度量；Popup沿用源面板位置计算器，嵌套归属和点外/Back规则不再固定成右侧面板。SDK Snackbar依赖窗口上下文，Full改为自有队列与超时/操作回执；其opaque Duration不读取私有字段，使用独立可读契约。接口、边界与测试判据见[组件契约](../../research/workspace/immersive-window-components.md)。

新增6项缩放和5项面板生命周期定向JVM已通过，Debug编译及模块检查通过，新增沉浸UI样式0错误/0警告。受控源码工作流已完成源码校验，首次构建因SDK同名System遮蔽java.lang.System产生nanoTime解析错误而失败；已显式限定Java时钟并经项目正常入口编译成功，不改写工作流的失败状态。普通管理入口及无Linux窗口确认后，已按正常按钮和确认进入Full。首次Host专项在预览期保留旧buffer、显示新几何，但最终等待超时；Activity实测Stage根View为2560×1440，目标附着面板为2560×1600，证实LocalView尺寸不是该面板尺寸，原确认条件不可能成立。已改为面板实际draw尺寸与后续Stage硬件帧提交关联，并保留revision/尺寸拒绝迟到回调；用户停止测试后没有复验；该修正仍待验证，不以固定延时冒充提交。弹层最终位置/命中、实体操作与光学体验未标通过。

停止设备操作后，静态修订补齐源附着面板LayoutCoordinates坐标、dp动效密度换算、外部尺寸排队、原生焦点清理、最小化保持附属组合状态及几何/展示配置更新不重建弹层条目；展示配置改用原位状态，保留入退场及嵌套组合，模态转换单次清焦点。两条新增定向用例只编译未执行。最终源码经Debug编译、模块边界及测试源码编译通过，新增沉浸UI样式0错误/0警告，TODO203项及diff检查通过；APK SHA-256为965926f22be898f92714a914bf4a4965b863684980a8546df470b04ca6988040。未执行新增测试，未安装此最终静态版本，设备仍为停止前版本。之前11项JVM属于停止前结果，不代表这些后续修订已运行验证。

## Full自由缩放异常只读排查

2026-11-16用户报告自由排布拖角后四角停在新位置、正文却超出框栏，并明确是最近出现。用户先答内置也受影响，随后再次确认只有Linux窗口、内置正常，以最后确认作为范围；新窗第一次手动拖角也会触发。首轮分析只凭11月11日Git历史便把旧缺陷当现场解释，证据不足；引入时间不等于首次触发或用户可见回归时间，不能把本次故障日期定为11月11日，也不能按Git作者归责具体Agent会话。

本会话外框删除只涉及四边视觉Entity、轮廓、画笔、跟随状态和GPU目标；metrics、titleRect、anchorShift/contentOffset、四角轮廓与保留画笔逐段不变，ModelWindow仅删横/纵边预备资源，未直接修改尺寸提交。此前设备20:51:36另有安装，晚于本会话外框包20:47安装记录；工作区和安装来自共享输出，不能据此保证现场只包含本会话改动或反过来归责其它会话。最近哪个具体改动使问题开始高频触发尚不能证明。

### 现场状态与尺寸事务

本轮在已有进程中仅调用一次Debug的model_workspace_state读取状态，不启动、拖动、缩放、截图或注入。工作区快照为TILED，不能把整个快照说成正在自由模式；其中一个Linux窗口外壳2528×810、geometryRevision40，正文1588×976、contentRevision3，阶段IDLE且prepared=true、targetsCreated2。其余两个Linux窗口只有允许的1px内容取整，工作台/首页Host几何与正文一致。异常窗口的外壳已经结束草稿、正文仍留在旧代，直接支持用户所述尺寸脱节；该状态不是Agent自动复现。

同一窗口的既有native记录只有初始container_size_requested（逻辑1270×781，buffer1270×755，geometry原点0/-26）及初始内容布局，随后没有对应手动新尺寸的window_resize_configure。Host的1.25物理比例将1270×781转为1588×976，正是仍在显示的旧正文目标；targetsCreated2表明打开时已经经历一次自动尺寸/Surface交接。因此“第一次手动拖角”不等于内部第一次尺寸事务，可以在第一次手动操作时撞上此前自动请求的残留，而不是必须手动连续缩放多次。

实际代码链：resize把自动目标留在requestedGeometry，Linux frameReady/promoteCommitted完成新Surface后不消费它；previewLatest独立把geometry更新成指针草稿，tick松手提交又优先取残留目标。该目标与activeTarget相等时直接使用同尺寸分支进入FADING_IN/IDLE，不发新resize、不把外壳收敛回已提交边界，于是第40代框栏包着第3代正文。只有Linux的成功帧路径遗漏清理，Host的hostFrameReady已有消费逻辑，与用户最终确认的Linux专属范围一致。该路径的具体代码缺陷和观察到的状态相互支持；仍未主动操作复现或在修复版上进行运行验证。

另核实native回执为left/top/width/height，但旧代码将其直接作为IntRect(left,top,right,bottom)，非零原点会少算宽高；此语义已对照[Android官方IntRect](https://developer.android.com/reference/kotlin/androidx/compose/ui/unit/IntRect)。现场旧目标原点为0，故它是顺带修复的独立历史错误，不冒充本次主要原因。

### 修复与静态交付

用户明确要求分析实际问题并一并修复旧错误后，ModelWindow在手动resize开始时退役旧目标，松手在最终previewLatest后把本次geometry明确作为请求；Linux成功Surface提交仅消费属于该target的请求，不误清尚未完成的新请求。同尺寸复用分支同步采纳真实activeTarget的正文/可见矩形/已提交几何，再沿原真实帧完成语义收尾，不能只让动画结束而保留无关指针草稿。两处回执矩形共用modelContentViewport，正确以left+width、top+height定义右下角，并新增两项非零原点/位置独立规格。原尺寸约束、capture、revision/ticket、内容合法性和真实首帧检查保持，没有新增准入校验、依赖或SDK接口；四角、底栏与外框特效删除结果保持。

Debug assemble、window-host规格源码编译和模块边界通过（317任务），新增规格只编译未运行。最终固定本轮APK再以--configuration Debug --apk及--no-launch保留数据安装成功，99544829字节，SHA-256 a5c51df5f70ecf2e3c351939d90cc3840ac446bd4b118a4e8e5a40b1ba01eab4；使用当前本地testing与既有环境清单，未构建Release。未启动/重启应用或Guest、操作窗口、注入、截图、运行单测或动态复验，未清数据、提交或push。

提交整理时另将仅含本会话修改的窗口模块源码和资源投影到独立目录，以原HEAD接口编译该提交快照；compileDebugKotlin、compileDebugUnitTestKotlin及模块边界通过（54任务），没有运行规格或设备测试。未将其它会话的窗口管理、输入法及手势改动纳入提交。

当前状态为已修复代码、运行待用户复验：新开Linux窗口第一次缩小/放大、随后反复拖角、松手后正文与四角/底栏一致；四角保持固定对角语义，内置窗口保持原行为。如仍超框，按实际新窗口状态继续定位，不能只凭编译或安装标原故障已解决。

## Full窗口透明四边拖动热区退役

2026-11-17用户确认原网格圈装饰虽已删除，空白四边仍可抓取移动，明确要求删除整圈透明交互，仅保留标题栏和四角。静态确认上一轮仍创建MOVE_TOP/BOTTOM/LEFT/RIGHT的四个无视觉Part，经FREE_FRAME登记真实碰撞、发现候选及近手距离，故视觉删除不等于交互退役。本轮按[产品§9](../../design/desktop/experience/continuity.md#chrome)、[架构§8](../../design/desktop/shell/attachments.md#components)和[外框Plan](../../plans/desktop/frame/README.md)移除上述四边控制和全部消费者，不以关闭显示或返回隐藏状态代替删除。

ModelControl只保留CONTENT、DRAG及四个resize角；ShellFrameMetrics不再携带edges，ShellWindowFrame仅为底栏/角创建实体并注册原命中/捕获，近手距离只计算角和底栏。FREE_FRAME及其专用曝光分支、Debug四边查询、旧规格一起退役；固定窗口只保留底栏，不为旧边带保留侧向包络。四角尺寸/外移/形状和标题位置/收起细柄及永久DRAG身份保持，正文自己的点击/滚动和无界缩放辅助网格保持。除删除四边控制的专用分支外，既有就绪、模态、捕获、固定尺寸、版本/代际和真实首帧检查保持，没有新增校验、SDK接口或依赖。

当前Debug assemble、window-host规格源码编译和模块边界通过（317任务），空白边缘无控制矩形/近手发现、只有DRAG可移动、固定窗仅底栏及四角/标题原几何规格只编译未运行。244项TODO及差异静态检查通过；固定本轮Debug APK并保留数据--no-launch仅安装成功，99670896字节、SHA-256 36349b2b46a1ee4e8c07a5f60e852b56372fbee21f82b95ea8bc6b2eb01c4928。APK的ModelControl实际枚举只含CONTENT、DRAG及四个resize，ShellComponentKind实际枚举已无FREE_FRAME；此为静态制品证据，不代表真实鼠标/手部命中已验证。未启动/重启应用或Guest、操作窗口、注入、截图或运行测试，无Release、提交或push。待用户确认空白边缘不能抓取或挡住后方控件，标题/细柄移动和四角缩放保持，运行Gate不提升。

---

[前篇：窗口边框、距离与缩放角（1）](resize.md) · [后篇：鼠标跟随、惯性与滚动（1）](mouse.md)
