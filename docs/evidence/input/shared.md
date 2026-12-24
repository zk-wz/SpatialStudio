# 共享空间独立键盘与修饰键（1）

[文字输入、键盘与手势](README.md)

## Shared自有平面键盘试用静态交付

后续用户明确否定本节所述Augment依附应用路线，要求独立、唯一的键盘窗口及当前光标输入目标；该附件实现已删除，不是当前有效设计。后续实现与验证状态见[独立窗口交付](#shared独立键盘窗口与唯一编辑目标静态交付)，本节构建/安装仅保留历史事实，不构成用户验收。

2026-11-17用户要求分析并尝试把Full自有键盘用于Shared，仅去除底部拖动条；进一步明确选择新增“内置键盘”选项并保留现有PICO路径。根据[键盘设计§3.2](../../design/input/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)与[Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md)实施，不能把上文Full或Shared旧键盘的验收扩展到这项新能力。

可行性依据：工程BOM6.1.9不变，精确版本公开[Augment](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)支持WindowContainer周边附件、内容自适应、关闭材质及focusable参数；本工程Shared候选/窗口工具附件已有实际使用和历史用户确认。Full的Stage根Entity及拖动运动不能直接当作Shared根场景使用，但键盘自身是平面Compose键面，能够复用到上述原生附件，无需新Stage、Volumetric容器或固件私有模型接口。中文llms.txt本轮仍不可读、项目未配置匹配的.pico-env.json，未使用全局知识版本代替精确资料；SDK签名/编译与历史附件点击不等于本键面已通过Shared真机交互。

本次提取SpatialKeyboardInput作为Full/Shared共用的布局偏好、Caps/Scroll、修饰键预选、字符/虚拟按键生成和音效所有者；原键面/完整PC布局只改接收状态类型，配色、键尺寸、行错列、圆角、按压反馈与原始四段音效不重做。Full空间根/宽高换算、距离补偿、置顶、拖动/惯性、召回和横柄留在原ModelKeyboard；Shared用同一键面、原16dp角与下方64dp间隔的非聚焦Augment，不创建横柄或新的编辑会话。音效随所属键盘实例释放，不为旧PICO模式额外创建自有键面。

Shared新增持久模式builtin及中英文设置文案，旧standard/hidden/full不改协议；内置模式沿现有输入法联动仅Fcitx5/英文可选，默认系统→内置、已有英文保持，不走PICO PC静默前提检查，旧系统FULL检查完整保留。新增设置规格覆盖无PICO PC能力仍可选择自有模式、原子保存/重读及英文保留，仅编译未执行。Shared来源窗口各自持有键盘显示；Linux光标和工具栏入口复用已有焦点/代际与Activity分发，Host按真实编辑会话及InputConnection回输，并保留光标候选。两类均实际物理输入后收起显示，候选不恢复入口；失焦/模式变化撤除显示，关闭不blur业务编辑。没有全局按键注入、输入正文日志或额外Guest会话，未删除已有校验；新增模式的引擎约束来自本次确认设计。

Debug assemble、window-host及app规格源码编译、模块边界通过（319任务）；规格未运行。定向样式0错误/21警告，警告均为设置页既有collectAsState生命周期建议，本次未扩展改写；新增资源中英文一致、244项TODO及差异静态通过。本轮按默认静态/Debug/保留数据仅安装交付，未启动应用/Guest、切换设备空间模式、运行JVM/设备测试、注入输入、截图或Release，也未保存设备上的键盘选择；不能标记Shared显示/点击/回输成功，仍待用户头显实测。

待用户手测：Shared选择内置键盘，Linux英文输入框出现光标入口→点击后只显示同一键面无横柄→连续点字母、退格、回车确认原字段变化；切Fcitx5连续拼音并确认候选刷新/点击选词及继续输入；原生文件管理器路径或重命名字段执行同样操作。切完整布局验证Ctrl/Shift预选组合、关闭再打开布局保持，点击键面不会结束组合或夺走源窗焦点；转物理输入应收起，重新放光标恢复入口。旧PICO路径及Full原横柄/拖动行为分别保持既有合同，不凭本轮编译重新宣称通过。

## Shared独立键盘窗口与唯一编辑目标静态交付

2026-11-17用户否定上一版键盘依附应用，明确要求独立窗口、同一时间最多一个，输入进入当前光标所在应用。上一版Augment并非用户要求，不能以“可显示”或构建成功证明设计正确。按[键盘设计§3.2](../../design/input/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)、[Shell输入合同](../../design/desktop/shell/focus.md#10-输入焦点与坐标合同)和[Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md)撤除应用附件实现。

现注册独立Planar SharedKeyboardActivity容器，无应用父子关系、无Stage及自有拖动横柄；普通/PC键面、色彩、按键反馈、原音效和右上关闭共用原实现。窗口按实际布局声明内容约束，切完整布局同时更新真实容器尺寸，不在初始小窗里裁剪完整键盘；采用标准Shared透明边框，系统窗口位置由Shared管理。键盘不登记为业务应用，不出现在应用/桌面成员集合；原PICO选项和Full原场景模型保持各自路径。

SpatialWindowHost注入唯一SharedKeyboardController，固定容器名与会话tag，打开/已打开/关闭中共用同一状态；重复打开不另建窗口，关闭未绑定的打开请求在实际绑定后关闭，关闭后立即再开只记请求，等待原生DecorView真实脱离再开下一代，不把onDestroy回调开始当成旧窗口已经消失。旧实例/旧代际回调不能退役新窗口；系统原生关闭不自动重开，配置重建不再请求第二个容器。系统隐藏后的显式恢复复用原tag和代际，展开状态随原生Start/Stop维护，不长期将隐藏窗口标为展开；生命周期日志只证明请求/绑定/脱离，不证明头显像素。

各应用删除自有键盘键面与展开状态，入口读取同一全局状态。全局只持有当前有效编辑端点，由真实放置光标/激活编辑器更新；独立键盘自己不注册编辑器，点击/hover/打开窗口不改目标。Linux沿原Activity/稳定窗口代际及Fcitx/Wayland路径回输，Host沿实际InputConnection会话回输。切另一应用或同窗Host/Guest只切端点，不跟随应用移动或重建键盘；旧端点退役采用引用租约，Guest释放收到替代owner，同WindowId转入Host时不会用迟到Guest失焦清掉新Host组合。无有效编辑目标时键盘保留但不向旧应用输入。

键盘Activity从创建时设置公开FLAG_NOT_FOCUSABLE而保留触摸，显示目标与输入目标分开；键盘内部交接期间保留当前业务编辑会话，其余实际源退役/模式/空间切换与旧有效性检查保持。物理输入只收起全局键盘，不释放当前组合；原生/应用内关闭清除未发送修饰预选，布局持久记忆继续共用，并监听同一偏好以同步Full/Shared的最后布局选择，不保存头手姿态或输入正文。没有系统全局按键注入或新Guest会话；新增身份/终态处理用于用户明确要求的唯一窗口与当前编辑目标，未放宽旧PICO PC协议校验、Linux显示版本或输入方法限制。

依据为工程BOM6.1.9及精确版本公开[WindowContainer](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)独立Activity/容器合同、现有Shared独立窗口同名同tag显式复用路径，以及Android公开[FLAG_NOT_FOCUSABLE](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_FOCUSABLE)。本轮中文llms.txt仍不可读，未改SDK或使用未匹配的全局知识选择器。公开签名和编译不替代PICO最终焦点/触摸行为，最终仍需头显复验。

最终Debug打包、window-host和app规格源码编译及模块边界通过（319任务），定向新窗口/入口/注册样式0错误/0警告，244项TODO和差异静态通过。七项新增规格只编译未执行，覆盖重复打开、隐藏复用、打开中关闭、关闭中再开与旧代际、系统关闭/重建、同窗替代owner及当前光标路由/旧租约退役；没有将模型规格编译称为真机单窗性通过。成功APK快照经项目入口保留数据--no-launch安装，未启动应用/Guest、打开或移动设备窗口、注入输入、截图或运行JVM/设备测试，无Release、提交或push。

待用户手测：Shared选择内置键盘，A应用输入框打开后应为独立窗口，移动A不带动键盘；保持键盘打开，点击B应用输入框，连续英文及Fcitx拼音/退格/选词进入B且键盘位置不变。A/B入口反复点击、关闭立刻再开及系统隐藏恢复仍最多一个；同一Linux窗口正文与附属原生编辑框往返后可继续输入，关闭当前源后不向旧源投递，新源光标可接管同一键盘。验证物理输入收起、重放光标恢复入口、布局记忆，以及Full原横柄/移动和旧PICO路径。实际独立显示、焦点保持、空间点击与回输仍待用户复验，不标已通过。

## Shared四类键盘设置与固定侧边入口静态交付

2026-11-17用户反馈独立键盘已接近要求，要求Shared键盘按顺序显示“PICO默认键盘”“PICO全功能键盘”“内置键盘”“物理键盘”，物理类别隐藏光标键盘入口，侧边槽始终打开内置键盘；输入法保持三类、改名“PICO输入法”，仅默认/物理类别可选。用户另确认：侧边手动打开时保持键盘选择，临时使用内置输入路径。该反馈不等于所有独立窗口异常边界通过。有效目标见[设计§3.3](../../design/input/SPATIAL-KEYBOARD.md#33-shared设置分类与固定侧边入口)及[Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md#四类设置与固定侧边内置入口)。

已调整中英文资源和顺序，保持原standard/full/builtin/hidden存储值及已有输入法准入；PICO全功能/内置继续灰显PICO输入法，默认键盘原仅PICO约束保持。Linux、文件管理和播放器侧边槽统一控制全局独立内置窗口及实际激活状态，旧随偏好打开PICO的侧栏分支删除；光标入口仍按保存类别工作，物理类别不新增入口。Full设置与场景键盘不变。

独立窗口请求与临时语言属于同一状态流；组合根引擎、Provider和来源编辑器读取有效路径，设置继续显示保存偏好。侧边先收起系统键盘，PICO临时映射Fcitx5，原内置/英文沿用，PC传输临时退出系统连接以接应用键事件，关闭恢复原协议；不同引擎/协议沿已有组合退役规则，不伪造跨引擎预编辑连续。临时中英文不写回原偏好，内置类别自身语言仍保存。Linux端点按当前有效直通链路接受输入，不再仅以保存类别是否内置判断；Host沿实际编辑连接回输。物理类别原生文本框不自动请求软件键盘，保留PICO物理输入连接或Fcitx/英文直通，依据Android公开[KeyboardOptions](https://developer.android.com/reference/kotlin/androidx/compose/foundation/text/KeyboardOptions)及既有EditText显示开关；原身份、代际、协议及连接校验保持，未新增系统全局输入或第二会话。

最终Debug打包、两模块规格源码编译及模块边界成功（319任务），三项新增源码规格覆盖临时语言/传输、关闭恢复/下次清除临时语言、PICO启用矩阵，七项原单窗/路由规格保留，均只编译未执行。定向样式0错误，设置页已有21条collectAsState提示保留；244项TODO、资源XML及差异静态通过。固定成功APK快照经项目入口保留数据--no-launch安装成功，未启动应用或Guest、操作窗口、注入输入、截图或运行测试，无Release、提交或push。

待用户手测：核对四类名称/顺序及PICO灰显矩阵；物理类别点击和重新放置光标无键盘图标、物理输入及候选继续可用；四类侧边按钮均只打开同一个独立内置键盘，展开/收起激活正确，设置选择不变。默认/物理PICO下手动打开后连续拼音/英文和切应用回输正确，临时语言不改原保存值，收起后恢复原路径；PICO全功能光标入口仍打开PICO全功能键盘，侧边入口打开内置，两者不会并存。实际焦点/交互与恢复仍待用户验收。

## 内置键盘音量与Shared尺寸微调静态交付

2026-11-17用户反馈内置键盘按键音偏响、Shared显示偏大，Full当前大小正好。按[键盘设计](../../design/input/SPATIAL-KEYBOARD.md)与[Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md#音量与shared尺寸微调)，原始PicoIME OGG不改，只将播放增益统一乘0.8（普通0.5→0.4，空格/退格1.0→0.8），Shared与Full共用较低音量，不修改系统音量。Shared键面单独等比缩至80%，普通与全功能都采用局部LocalDensity测量，文字、圆角、间距和实际点击区域同步缩小，默认容器及动态真实约束消费同一尺寸定义，12dp透明边沿保持；Full模型大小、距离补偿、拖拽及输入路由未改，未增加校验。

核对BOM6.1.9及精确版本官方[WindowContainer](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)尺寸接口，沿既有ContentSize和windowConstraints，不引入新PICO API；中文llms.txt仍不可访问且无匹配的本地知识选择器，不依赖全局知识或升级SDK。最终Debug打包与模块边界315任务成功，定向样式0错误/0警告，244项TODO及差异静态通过。成功APK快照保留数据--no-launch安装成功，无启动、设备交互、截图、运行测试、Release或提交。待用户手测音量、Shared两种布局大小及边缘键点击/布局切换，并确认Full大小与拖动体验保持；编译安装不代表头显大小或听感已验收。

## Shared键盘前景激活与源编辑保留静态交付

2026-11-17用户要求修复Shared独立键盘被应用羽化、点击键盘无法提升前景的问题。修改前依据为[遮挡调查](../../research/input/SHARED-KEYBOARD-OCCLUSION.md)：键盘NOT_FOCUSABLE与系统窗口焦点→WorldSpace focus/moveToFront链相冲突，指定固件静态机制与用户现象高度吻合，当前系统最终因果未由Agent运行复现。现按[有效键盘设计§3.2](../../design/input/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)、[Shell输入合同](../../design/desktop/shell/focus.md#10-输入焦点与坐标合同)及[实施Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md#独立键盘空间激活与源编辑焦点分离)实施。

SharedKeyboardActivity清除NOT_FOCUSABLE，采用普通原生可激活窗口，不声明文字编辑器；系统焦点不替换全局当前业务编辑端点。窗口显示与来源输入租约保持独立，租约覆盖OPENING/OPEN/CLOSING至真实Decor退役，旧代际和失败打开按原终态处理；没有每键restore源应用、内部渲染priority注入或永久置顶系统其它应用。

Linux来源失去原生窗口焦点时，仅当前独立键盘服务的directHardwareInput端点保留编辑代际，PC旧连接及原身份/代际校验保持。Host原生EditText沿既有preserveWindowFocus保留，Compose在来源子树内为当前真实端点提供逻辑WindowInfo焦点，保留字段编辑/光标并转发原窗口其它属性，不改Android/PICO实际焦点观测；源销毁、实际端点更换和旧租约释放仍沿原规则。依据AndroidX官方[TextFieldDecoratorModifier](https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/input/internal/TextFieldDecoratorModifier.kt)的LocalWindowInfo焦点消费及工程实际Compose1.10.4接口编译，未外推该主线源码的所有分支到当前依赖。

键盘Activity收到真实物理按键后沿同一当前端点回输；原物理接管回调在这一次同步分发结束后执行收起，避免处理首键中途先失去服务租约。关闭前捕获当前有效来源；仅当键盘真实持有原生焦点且仍在稳定Shared时，关闭请求完成后用既有同tag Shared路径恢复一次来源，原恢复有效性检查保持，不在按键过程中循环提升来源。Back键与迟到平台返回通过进程既有协调器去重，避免键盘关闭后误关来源。显式粘贴的Linux剪贴板同步要求来源或它当前服务的键盘原生窗口实际持有焦点，保留其它后台访问限制；没有监听剪贴板或记录正文。

最终Debug打包、窗口规格源码编译及模块边界成功（317任务），定向样式0错误/0警告、244项TODO与差异静态通过。新增一项关闭中保持来源租约直至真实退役、旧代际不能释放新租约及打开失败回收的规格，只编译未执行。固定成功APK快照保留数据--no-launch安装成功，未启动应用/Guest、打开或移动窗口、注入输入、截图、运行测试或执行Release；未提交或push。Shared先前缩小/音量参数与Full尺寸、距离补偿、运动及焦点附件策略保持。

待用户手测：把Shared内置键盘与当前应用重叠后点击键盘，确认系统前景/羽化关系可正常改变；连续虚拟英文和Fcitx拼音/候选/退格进入原输入框，原生文件字段及翻译字段不因键盘激活失去会话。键盘保持打开时切另一应用输入框再输入，仍只有一个独立窗口且目标正确；键盘持有焦点时开始物理输入，首键/修饰组合及随后连续输入正常，虚拟键盘收起且光标入口保持物理抑制。核对Ctrl+V、右上关闭、Back只收起键盘、关闭恢复不打断组合及四类设置临时路径；系统羽化效果与跨引擎关闭边界保持待复验，不因编译/安装标已解决。

## Shared键盘布局扩展尺寸交接静态修订

2026-11-17用户报告Shared小键盘展开为全功能键盘时等待较长，首次点击先出现半边显示失败，随后才完整。该反馈属于待修问题，不能把此前编译/安装或前景修订视为布局切换已通过；未由Agent启动应用或复现时序。按[键盘设计§3.2](../../design/input/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)及[Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md#普通与全功能布局的原生尺寸交接)处理。

静态核对工程BOM6.1.9与精确版本官方[ContentSize](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.resize/-container-resize-type/-content-size/index.html)、[WindowContainer](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)，并读取该版平台AAR的WindowContainerConstraintsScopeImpl公开字节码：windowConstraints提交窗口父数据并追加sizeIn，窗口边界异步更新，不能把Compose偏好切换当成原生窗口已扩宽。当前键面立即改宽且与注册器分别消费布局状态，具备先在旧窄窗口内测量/显示新键面的路径；未采集性能时间线，不把全部长卡顿归为这一机制或宣称已量化提速。

现由SharedKeyboardActivity同一内容根读取布局并生成尺寸，注册器只提供SDK约束修饰函数；目标尺寸通过原windowConstraints及真实requiredSize测量提交。尺寸交接期间仅保留透明目标尺寸内容节点，旧键面及点击区实际卸载，先让扩窗请求/硬件帧完成，再构建完整新键面，不在旧边界显示半幅键面。复用既有硬件帧提交等待，新键盘调用仅要求真实窗口足以容纳目标，兼容SDK给更大尺寸；原工具栏和翻译调用默认仍精确匹配，原连接/绘制端点检查与清理保持。没有固定等待时长、最大透明大画布、手动Window.setLayout、OnPreDraw取消绘制、额外原生窗口或改变Full布局/尺寸/运动。关闭/目标布局再次变化会取消旧帧等待并清理监听，首次打开已记忆的全功能布局也先完成同一交接；单键盘身份、位置、当前编辑租约、音量与80%Shared尺寸保持。

Debug打包、窗口规格源码编译与模块边界成功（317任务），定向样式0错误/0警告、244项TODO和差异静态通过，没有运行JVM/设备测试。实际首次展开速度、是否完全消除半幅、连续展开/收回及关闭重开后的输入需用户手测；硬件帧元数据和编译不代表PICO最终像素或性能通过，当前系统焦点/羽化也不随本项扩大验收。

本次成功APK固定快照经项目入口保留数据--no-launch安装成功，未启动应用/Guest、打开窗口、注入输入或截图；无Release、提交或push。待用户手测首次小→全、全→小→全、关闭重开保持全布局时的完整显示与响应，并确认目标应用连续输入及Shared前景操作保持。

## Shared全功能修饰键预选与组合投递静态修订

2026-11-17用户反馈Shared全功能键盘的命令/修饰键不能按要求保持预选，并在点击其它键时组成命令。原约定见[键盘设计§3.2](../../design/input/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)及[Plan](../../plans/input/SHARED-SPATIAL-KEYBOARD-PLAN.md#shared修饰键预选与组合投递)。已询问普通字母能否输入及Linux/原生来源，交付时未取得补充；未由Agent复现或收集该次运行日志，不能把以下静态问题宣称已证明是全部运行原因。

静态发现SpatialKeyboardInput.modifier在第一次只改变本地意图时也要求enabled，而Shared的enabled包括当前编辑端点可投递；来源交接尚未就绪时，点击会直接返回、不记录预选。此外Shared控制器在第一次null→有效端点交接时也清除已有预选。现Shared预选只要求键盘实际展开；Ctrl/Shift/Alt/Win可同时保持预选，不发送目标按下事件；第二次点击同一修饰键需要有效投递，否则保留待选状态，准备好后再点只发送一次按下/释放。普通键仍沿已有有效目标规则生成组合并清空预选，未就绪不会吞掉原预选。Full默认仍用原enabled作为预选准入，不扩张到非编辑目标或改它的用户合同。

首次取得来源时保留先前本地预选，已有来源切换/退役仍按原规则清除；关闭、布局变化及原取消逻辑保持。Shared一次虚拟组合先捕获当前有效来源目标，再向同一目标派发完整事件列表，避免逐个事件改选新窗口或重查编辑可用状态使尾部释放被丢弃；来源自身原身份/代际及会话校验保持，不让无效目标接收事件。Full继续原逐事件场景路由；模型修饰状态仍为唯一所有者，未改键面、声音、大小、布局记忆或空间前景。

Debug打包、窗口规格源码编译及模块边界成功（317任务），244项TODO及差异静态通过；两项新增规格覆盖来源未就绪时多修饰预选不发送、再次点击未就绪保留及就绪后单次点击，既有组合顺序/右Shift/释放状态规格保持，均只编译未执行。没有Agent启动应用/Guest、设备输入或运行测试，无Release、提交或push。待用户手测Shift→A是否大写并清选，Ctrl→Shift→A是否两个修饰键依次保持选中、按A后只发一组命令并全部清选，单Shift再次点击是否完成一次点击，以及窗口切换和连续输入不残留修饰。普通字母原位输入与具体来源类型的补充仍用于后续定位，实际故障保持待复验。

成功APK固定快照已经项目入口保留数据--no-launch安装完成，未启动或执行测试；本轮两项新增规格只编译，不作为修饰键运行通过证据。

---

[前篇：沉浸空间内置键盘与物理输入（2）](keyboard-2.md) · [后篇：共享空间独立键盘与修饰键（2）](shared-2.md)
