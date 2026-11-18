# Phase 6：离线终端、窗口集成、输入与媒体验证

## 三个窗口布局入口静态交付

2026-11-18 Full 空间桌面首页按顺序提供自由多窗、弧形穹幕、无限多轨三个等宽入口，聚焦窗口入口和占位提示已移除。标题复用原模式名称映射，布局标识、偏好和窗口事务沿用既有逻辑。见[实施Plan§41](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#41-三个布局入口与模式命名)。

中英文资源、按钮顺序、SpatialUI 样式及 Debug 与模块边界检查通过，共315项 Gradle 任务。沿当前 Debug/testing 供给保留数据仅安装，APK 为99974890字节，SHA-256 为 `c697fe3bde6b75c794682da571d7205231819f021f6adfa65d8f70e3ea546f35`。应用未启动，实际界面待用户手测。Release 不在本轮范围。

## Full 窗口显示与视野外召回静态交付

2026-11-18按[产品设计](../design/SPATIAL-DESKTOP.md#full-窗口召回)和[实施Plan§40](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#40-full-窗口显示与视野外召回)统一控制面板与窗口管理的显示及恢复入口。键盘原矩形舒适视锥提取为共同规则，普通窗口默认启用，视野边缘及之外以同一距离和缩放直接放到正前方，键盘使用前下方25°。自由窗由恢复事务在显露前提交位姿，无限多轨成员经所属轨道揭示，管理成员归属保留。控制面板取消翻译入口，业务窗侧边工具栏及快捷键可继续打开翻译。

通过 HTTPS 读取了 PICO 中文6.2索引及坐标空间转换页，项目复用官方6.1.9 Entity 的局部与世界坐标转换，与[既有键盘等距召回实现](spatial-keyboard-drag.md#首次距离与输入触发的等距召回)交叉核对。样式检查0错误0警告，Debug、窗口规格源码编译和模块边界共317项任务通过。沿当前 Debug/testing 供给保留数据仅安装，APK 为99909134字节，SHA-256 为 `08dd0dd7c76b5fbc1d12c9affc99507a9b2b2cf9315d7dd2cb22f41621185351`。资料为[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)和[6.1.9 Entity API](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/index.html)。

应用未启动，规格仅编译。待用户手测视野内原地显示、将头转离后从控制面板显示、最小化后转头再恢复，并观察首个可见位置和呈现大小。再确认管理成员仍在所属布局、键盘召回仍在前下方、侧栏翻译可打开。Release 和设备 Gate 本轮未验证。

## Full 进场后手势档案加载与 GC 卡顿

2026-11-18，用户授权 Perfetto 采集并亲自操作。设备为 PICO Swan B3110、Android 16/API 36、固件 build 20261113034845，Debug 主包沿本地 testing 供给。首段 45 秒采集在 Full 已经运行时开始，只用于辅助判断。重采通过项目 ADB 先让 Perfetto 确认启动，用户从 Shared 进入 Full，未启用窗口管理模式，拖动管理及控制面板并确认明显卡顿，用户通知停止后结束采集。第二段长 82.882 秒，记录进场前至恢复后。未清档、改代码、安装或由 Agent 操作窗口，无 Release 专项。

第二段 trace 第 9.515 秒启动 Full Activity，第 9.796 秒进入首个 Stage 更新。首帧后 30 秒出现 15 个超过 100ms 的 Stage 更新，主线程 21 段分配等待 GC 合计 13.119 秒。最长 Stage 更新为 3712.026ms（slice 749207），其中 3066.419ms 为四段分配等待，另 629.965ms 为该线程执行分配触发的并发标记压缩 GC。后续 15 秒 Stage 平均 5.887ms。设备日志显示 Java 堆从进场前约 12 MiB 升至 255/256 MB，随密集 GC 结束回落。命中平面更新包住最长帧中的 GC 等待，不能将其总时长归入碰撞计算或 GPU。

右手开关无已保存设置，使用默认关闭。设备四组个人录制合计 64,356,881 字节。进场初始化 HandGestureProfiles，IO 线程全量读 JSON 并保留解码后的帧和关节对象。Trace 记录该线程加载 GestureProfileCodec 及 JIT 编译 readCase，同窗有持续分配和 GC。全量反序列化是最符合现场的分配来源，未采 Java 分配调用栈或做单变量对照。14:49 的重训包保留了此前积累的 49 条个人录制，安装后再次启动触发已有加载路径；证据不足以把该加载实现归到最近半小时的某个提交。证据保留在项目忽略目录 `tmp/full-regression-1118/`，装置上的本轮临时 trace 已清理。

修订版已将环境显示帧、权重和档案索引准备、常驻控制窗创建接续，并把实时指形处理与全关节诊断采集分开。Debug 构建和模块边界检查通过，已保留数据仅安装。主机索引与回放结果见[实施Plan](../progress/HAND-GESTURE-ENTRY-PERFORMANCE-PLAN.md)。修订版头显运行和 GC 对照仍待验证。

## Full 控制面板窗口选择区静态交付

2026-11-18用户报告 Full 控制面板勾选时列表被下移。静态确认计数行和列表内批量动作均在窗口条目前随选择插入。修订复用“空间桌面”选择窗口页的复选行、计数样式和按钮，列表下方按操作区实际高度预留空间，勾选后才放置操作控件，继续使用原工作台命令。见[产品设计§3.2](../design/SPATIAL-DESKTOP.md#32-窗口底栏与容器菜单操作入口)和[实施Plan§39](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#39-full-控制面板窗口选择区)。

SpatialUI 样式检查0错误0警告，Debug 构建和模块边界检查通过，共315项任务。沿当前 Debug/testing 供给使用 `./scripts/install-linux.sh --configuration Debug --no-launch` 保留数据安装成功。构建 APK 为99805791字节，SHA-256 为 `30648bea4af3a20d2eef3bc0ddde0bdb074e9209ef35855fec8867a581af8fc0`。

头显运行待用户手测。进入 Full 控制面板的“窗口”页，勾选、取消末项和清除时对照原窗口行及底部快捷按钮位置。有长列表时滚到末尾再重复，确认最后一项能完整显示。在无限多轨下确认“加入当前工作区”显示于列表下方。Release 和设备 Gate 本轮未验证。

## 左手44条训练时序模型静态交付

2026-11-17按用户要求完成[控制设计§19](../design/HAND-GESTURE-CONTROL.md#19-左手轨迹训练模型)/[训练Plan](../progress/LEFT-HAND-TRAINED-MODEL-PLAN.md)的v16/校准13/schema16。只读提取当前LEFT44和历史NO_INTENT，无删除/改写设备个人数据；当前LEFT启用为true，不沿用上次关闭的过时现场判断。SDK6.1.9、目标API36及Debug配置保持，无Release专项。

主机离线算法测试沿当前会话明确授权：实际生产入口回放44/44、错误0；按录制4折内部验证36/44，训练与验证分别报告，详见[分析§27](HAND-GESTURE-TRACE-ANALYSIS.md#27-左手44条训练时序模型v16)。150项相关JVM通过，Debug assemble及checkModuleBoundaries325任务成功；通过scripts/install-linux.sh --configuration Debug --no-launch保留数据仅安装，主APK包含数值模型与小清单。未启动/重启头显应用、Guest或窗口，未注入输入、截图或运行设备测试；此前其他主题的设备Gate不据此提升。

待用户手动启动进入Full后确认原个人计数保留并自动重算；按原习惯连续做左手四方向、途中开手/收指及主动作收回，观察每笔单次方向反馈和无界导航；再主动无意图记录鼠标/捏合拖窗，报告不一致ID。检查新增/单方向清空能结束参数更新且另一手不变，右手原动作保持。退出/后台后的回收及真实响应、日常误触仍未验证，不能用44条拟合满分代替这组验收。

## 右手横挥v14正式连续性修订静态交付

2026-11-17用户再次报告重录全部失败，确认此前§23仅主机临时规则未部署，设备仍v13；用户已清旧组，仅新RIGHT-LEFT7条/默认参数、匹配0，右手启用。按[设计§16](../design/HAND-GESTURE-CONTROL.md#16-右手横挥横向范围衔接与开手采样连续性)/[Plan](../progress/RIGHT-HORIZONTAL-CONTINUITY-PLAN.md)实施正式v14/校准v10/schema14：右手H未触发前段有界保留，主段须经过中央，右45°/左挥出65°及120ms前段落地；明确展开后沿实际有效主峰确认，H投影路程区分前后抖动/反向，V/左手来源、强捏合/未知/真实中断和共享回收保持。

130项相关主机规格通过，当前新7从默认参数5/7、错误0（约941.2ms），旧108/108、合计115例113匹配无错，见[研究§24](HAND-GESTURE-TRACE-ANALYSIS.md#24-v14正式实施与清空后七条重录)。未恢复用户已清旧数据；两条仍未匹配，一条主段持续捏合/收指，另一条实际missing跨过主位移，约198ms超过原追踪150ms，不补造。旧无意图同参数运动回放仍12事件，缺头部位置不宣称扩区后的完整误触率。

Debug/模块、APK DEX正式v14标记/无临时probe开关、脚本/空白/差异与TODO静态通过，沿现有Debug/testing供给install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用/Guest/窗口、输入/截图或执行设备/Release测试，固件build未重读；用户重开确认现有7条自动重算结束、LEFT及收手，另录正常鼠标/拖窗严格无意图。实际可用性/误触平衡与性能待验证，不提升Gate。

## 右手横挥下方范围与展开过程v13静态交付

2026-11-17按用户新增六次右手左挥漏判反馈和明确实施要求，完成[控制设计§15](../design/HAND-GESTURE-CONTROL.md#15-右手横挥下方范围与展开过程修订)/[Plan](../progress/RIGHT-HORIZONTAL-GESTURE-PLAN.md)：v13/校准v9/schema13，右手H下方45°起手/65°挥出，左右/上方及左手/V保持35°/50°，两轴来源不串、V超外框不拼接。弱SDK尾部须明确拇食分离/三指展开，短前段不跨未知/闭合或平掌，回收小抖动不重开反向；真实手别贯穿评分/文件与脚本，原数据/启用/22默认保持。

121项相关主机规格通过，当前46例联合拟合46/46、约94.5ms，新增六条LEFT各唯一正确且收手无RIGHT/DOWN；同一参数直接96/96、错误0，当前/默认起步亦通过（约190.2/260.6ms），见[研究§22](HAND-GESTURE-TRACE-ANALYSIS.md#22-右手横挥下方范围与展开过程v13实施)。旧50例缺头部位置，仅运动证据；旧无意图同最终参数旧v12/新v13均12事件，原线上11事实不改写，不能宣称新范围真实误触率或新动作准确率。

Debug/模块、脚本/空白/差异及TODO静态通过，沿现有Debug/testing供给执行install-linux.sh --configuration Debug --no-launch保留数据安装成功；未启动应用/Guest/窗口、输入/截图或执行设备/Release测试，固件build未重读。用户重开确认后台自动重算完成，复验右手左右/连续收手、上下/左手边界，另录正常放鼠标/拖窗的严格无意图记录；实际可用性/误触平衡及性能待验证，不提升Gate。

## 手势校准完成性与调试窗精简静态交付

2026-11-17用户反馈新下挥/右挥漏判和更新迟迟不结束。只读35条右手个人数据（18条新严格记录），旧模型生产回放33/35、错误0；电脑旧搜索2.7秒可35/35，未复现头显无限循环。按[设计§14](../design/HAND-GESTURE-CONTROL.md#14-校准可终止性与已录评分复用)/[Plan](../progress/HAND-GESTURE-CALIBRATION-COMPLETION-PLAN.md)实施校准v8：初始完整评分、有限探索及全匹配早停、同模型逐例复用，当前修订+Job提交，失败/取消收口且不再显示更新中。先尝试短距离/速度联动，历史录制参数仅作完整验证候选；核心v12/22参数/固定视野及原捏合回收保持。新调试窗默认880×640dp，删除第二/第三排及孤立上下诊断路径，保留首排/八项真实反馈和个人四方向记录。

112项相关主机JVM规格通过；35例拟合35/35（约129.4ms）、从34新增时复用34评分（约3.1ms），85条联合当前/默认起步均85/85、错误0（约290.2/293.6ms），旧67条当前/默认亦67/67，见[研究§20](HAND-GESTURE-TRACE-ANALYSIS.md#20-新个人样本漏判与校准完成性)。历史50例缺头部参照，只能评估运动；35例全为右手，新右挥9例离线可匹配，现场漏判原因未证明，不宣称新动作准确率、左手效果或头显耗时。

Debug/模块、69键双语/格式、样式0错误/0警告、差异/空白及244项TODO静态通过，沿现有Debug/testing供给执行install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用/Guest/窗口、注入输入/截图或执行设备/Release测试，固件build未重读；用户重开后确认旧样本自动重算结束、连续下/右挥、新增/清空及时完成、正常鼠标/拖窗无意图记录及大窗首排/八项反馈。现场更新卡住是否解除与实际漏判/误触平衡仍待手测，不提升Gate。

## 中央起手与挥出v12静态交付

2026-11-17用户反馈v11后几乎不能识别，当前只能确认代码把25°/20°作为全程硬边界、越界即清整笔的设计过严；只读新归档/个人文件没有v11新录制，不编造实际手位或恢复比例。按[控制设计§13.1](../design/HAND-GESTURE-CONTROL.md#131-v11过度截断修订当前生效)/[修订Plan](../progress/HAND-GESTURE-CENTRAL-VIEW-PLAN.md#v11过度截断回归修订)同轮修订：35°中央起手/50°同笔挥出，内框越界不再抹掉有效运动、闭拳展开、短转掌或延迟水平确认；候选须有中央来源，纯外区不冷启动，超外框/缺参照仍中断。原回收、捏合、断档、22参数及开关/八组样本保持，v12/校准v7重算，schema12补策略和外框状态，无新UI/SDK订阅或输入拦截。

104项相关JVM规格（核心55、校准26、视野14、手形3、姿态3、路由3）通过，专门覆盖正常挥出内框后的四方向/张手/转掌/确认与严格录制回放；旧67例从当前/默认参数仅运动回放均67/67、错误0，缺头部参照仍不能评估中央范围效果，见[研究§19](HAND-GESTURE-TRACE-ANALYSIS.md#19-v11识别可用性回退与内外区修订)。Debug/模块边界、Python语法、空白/差异与244项TODO静态通过；已沿现有Debug/testing供给用install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用/Guest/窗口、输入/截图或执行设备/Release测试，固件build未重读；用户带记录复验正常挥动、张手、放鼠标和拖窗，真实可用性/误触平衡待验证，不提升Gate。

## 中央视野手势v11静态交付

2026-11-16用户报告正常放手到鼠标时多次下挥，并明确建议排除视野边缘。只读c3c0937c约80.94秒无意图记录，RIGHT的DOWN10/RIGHT1均为误触；旧数据没有头部参照，不能用世界坐标猜测其屏幕角度或宣称已过滤比例。依据[控制设计§13](../design/HAND-GESTURE-CONTROL.md#13-视野中央识别范围与放手误触当前合同)/[中央范围Plan](../progress/HAND-GESTURE-CENTRAL-VIEW-PLAN.md)同轮实施：原SDK6.1.9 HMD与Hand全球坐标转换为头部局部点，两手四方向限制在前方左右各25°/上下各20°，无有效参照不触发。区域外不拼候选、准备/展开缓存或延迟横向提交，仍沿真运动推进旧笔回收和捏合观察；没有新增追踪Provider、眼动权限、UI或输入拦截。

v11/校准v6保留原个人八组、启用及22运动参数，新个人记录显式要求中央范围，整条缺头部数据也不进入旧兼容模式；schema11帧记录相对手位置、范围内外及拒绝原因，不存原始头/眼位姿，不写日常日志。98项相关JVM规格（核心55、校准25、视野9、手形3、姿态3、路由3）通过，含真实SDK平移/yaw/pitch数学、中央四方向、边缘/无参照、候选/回收/捏合及新旧语义；旧67例仅运动回放保持67/67、旧无意图运动回放仍11事件，两者都不能评估完整中央效果，见[研究§18](HAND-GESTURE-TRACE-ANALYSIS.md#18-无意图下挥误触与视野中央范围修订)。

Debug/模块边界、Python语法/完整旧归档分析、空白/差异及244项TODO静态通过；UI未改。已沿现有Debug/testing供给用install-linux.sh --configuration Debug --no-launch保留数据安装成功，未启动应用/Guest/窗口、输入/截图或执行设备/Release测试，固件build未重读。用户新录中央意图和正常用鼠标/拖窗的无意图记录，按ID复核view位置与实际事件；当前中央范围适用性、真实误触减少和左手上下仍待用户复验，不提升Gate。

## Full Space打开Thunar失败的只读排查

2026-11-16，用户报告Full Space打开Thunar报错。本轮仅通过仓库ADB入口读取已有日志、会话输出、包信息与环境文件元数据并对照源码，未启动、重启或重试应用，未注入输入、截图、清数据或执行运行测试。现场Android16、固件incremental为20261113034845，rootfs20260815、通用环境261115、Thunar4.20.10-1。读取时APK为Debug1.0、targetSdk36，安装时间为23:05:17；故障发生在此前宿主进程，不能用读取时APK身份代替故障APK的精确构建身份，Release不在本轮范围。

已有日志的北京时间顺序：22:58:56执行Thunar标准入口，22:58:57～58收到同一窗口创建及尺寸更新，仅证明启动到窗口层，不代替画面验收。23:02:02会话报4006、guest control socket closed，随后前台服务停止，控制通道关闭原因未知。23:03:01新会话进入RUNNING，D-Bus与音频存活检查成功、凭据服务就绪，但23:03:05和23:03:39两次用户应用请求在公共准备阶段报4008、font_defaults_unavailable，未进入目标执行。失败事件没有目标argv，不能仅凭日志逐一绑定到Thunar；应用归属依据用户报告，不补造复现。

GuestAppLauncher.launchUserApplication把字体、语言和编解码环境置于同一个try，任一普通异常均转换为font_defaults_unavailable，且丢弃异常类型与失败环节。因此只确认公共启动准备异常，不能据错误名认定字体缺失。现场linux.fontSize为MEDIUM，字体环境函数只返回倍率；系统语言zh-Hans-CN使用的zh_CN.utf8三项完整性文件均存在，修改时间仍为11月15日。HostCodecBroker.environment在首次或关闭后重建LocalServerSocket，SpatialApplication在会话停止时关闭该桥；服务恢复后的socket重建为后续核查点，现有日志不能确认其抛错或地址占用，也未完全排除字体/语言的历史瞬时异常。

分层结论：直接失败在共享Guest启动准备、窗口呈现之前，尚无证据指向宿主权限、PRoot系统调用限制、Thunar自身或Full Space专属路径。会话输出的Thunar缩略图服务缺失警告属于此前已出窗请求，不能解释此次执行前失败。不改配方、不补删字体、不绕过启动检查；后续应先区分准备环节并记录脱敏异常类型，再据实际失败处理生命周期。原故障复验及会话断开原因保持待定位，应用审核和设备Gate不提升。

## 四方向个人校准与上下导航静态交付

2026-11-16按用户要求及[控制设计§12](../design/HAND-GESTURE-CONTROL.md#12-四方向个性化录制与上下导航当前合同)/[实施Plan](../progress/HAND-GESTURE-FOUR-DIRECTION-CONTROL-PLAN.md)实施：两手UP/DOWN复用原无界MOVE_UP/MOVE_DOWN，上下与左右同一确认/导航路径及每手启用；自由/聚焦不执行，菜单/调试显隐不影响。每手四方向、八组独立录制/清空和单份计数，灰色全窗2秒准备/3秒动作，样本变更后联合快速回放重算，原actor/代际/动作边界保持。v10/校准v5退役旧水平枚举，保留原LEFT/RIGHT文件、样本ID/原录制模型身份、开关及22参数；默认值保持v9，拆开上挥入口与下挥角度的隐性耦合，schema10保持。

沿本会话既有主机回放/算法测试授权，同一生产核心联合67条右手用例（LEFT10/RIGHT7/UP27/DOWN23），当前参数及默认起步拟合均67/67、错误0；86项相关JVM规格通过，见[研究§17](HAND-GESTURE-TRACE-ANALYSIS.md#17-四方向个性化联合评分与上下绑定)。旧上下50条只在主机生成评分用例，没有导入设备个人目录，未恢复清空数据；拟合不冒充新动作准确率。Debug/模块边界、71键资源/格式、样式0错误/0警告和静态通过，已沿现有Debug/testing供给使用install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用/Guest/窗口、输入/截图或执行设备/Release测试，固件build未重读；真实两手上下导航、个人录制/清空/恢复及拖窗负例交用户手测，不提升Gate。

## 握拳张手v9静态交付与主机回放

2026-11-16用户指出握拳起步、边挥边张手易漏，按[Plan§9](../progress/HAND-GESTURE-FOUR-DIRECTION-PLAN.md#9-握拳起步并在挥动中张手修订v9)直接实施。只读a1879310共21条v8记录（UP16、DOWN5），原在线11条正确、10条无事件；捏合/姿态边界切掉真实前半段，部分SDK位置重复不能作为新运动或插值补造。v9从原关节计算三指伸展，同一核心保留闭拳主动作，观察展开/释放后确认；持续捏合拖拽、候选过期、姿态未知/无效及追踪中断不因此绕过，回收和业务导航保持。

同一生产模型回放新21/21、旧上下29/29及水平17/17，准备/主动作/收手整窗唯一正确；80项相关JVM规格（核心54、校准17、手形3、姿态3、路由3）通过，见[研究§16](HAND-GESTURE-TRACE-ANALYSIS.md#16-握拳起步挥动中张手的21例与v9修订)。旧诊断仅精确手别/sample_ns对应的原关节经过生产计算器生成特征，不修改原日志；旧个人样本缺关节仍未知。模型v9/校准v4保留原22参数、样本和启用，schema10与个人帧可选尾部记录新证据；无新SDK、权限、UI或上下业务绑定。

Debug/模块边界、脚本语法/差异/空白及TODO静态通过，已沿现有Debug/testing供给使用install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用/Guest/窗口、输入/截图或执行设备/Release测试，未清数据，固件build未重读；用户复验握拳起步上下挥、准备/收手和真实拖窗松手，左手上下与新无意图负例待实录，已录拟合不冒充泛化准确率或设备Gate。

## 第三批上挥v8静态交付与主机回放

2026-11-16用户新增右手上挥数次漏识别，按[Plan§8](../progress/HAND-GESTURE-FOUR-DIRECTION-PLAN.md#8-第三批上挥漏识别修订v8)同轮实施。只读3d646bef共8例，6个UP中第1/5/6无事件、另3个UP与2个DOWN正确；连续消费间隔未达断档。v8以更严格30°提交姿态接纳10cm/1.1m/s短UP，原快UP、DOWN参数及共享回收保持，22参数兼容旧数据/启用、v7模型，校准v4随模型版本重算；UI/SDK和业务绑定未改。

沿既有主机回放/算法测试授权，同一生产拟合模型对新8/8、旧上下21/21和水平17/17整窗唯一正确；68项JVM规格通过，详见[研究§15](HAND-GESTURE-TRACE-ANALYSIS.md#15-第三批右手上挥漏识别与v8修订)。Debug/模块边界、脚本/差异/空白及TODO静态通过；已沿现有Debug/testing供给使用install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用/Guest/窗口、输入/截图或执行设备/Release测试，未清数据，固件build未重读；连续上挥、下挥前抬手/回收、左手上下和日常拖窗负例交用户复验，已录拟合不冒充泛化准确率或设备Gate。

## 第二批下挥v7静态交付与主机回放

2026-11-16用户再次录制右手下挥后反馈常漏，已按[Plan§7](../progress/HAND-GESTURE-FOUR-DIRECTION-PLAN.md#7-第二批右手下挥漏识别修订v7)直接实施v7。只读取数显示新8例旧在线3个DOWN、1个LEFT、4个无事件，主动作低于首批速度/距离，部分处在继承回收等待。UP条件保持，轻DOWN结合真实抬手准备、开放手部与独立8cm/0.75m/s/55°/260ms；更新慢转掌竞争、按钮释放排除、回收和小反弹处理。校准v4有限联动搜索，旧12/17参数与原样本/启用保留为20参数，UI/SDK/Stage不变，原左右绑定保持。

沿本会话既有电脑端回放/算法测试授权，最终同一生产拟合模型新DOWN8/8、旧UP/DOWN13/13及水平17/17，无准备/收手额外事件；64项相关JVM规格全通过。旧在线记录与缓存事实不改写，窗口外状态未知，半程回收的重置另以生产规格覆盖，见[研究§14](HAND-GESTURE-TRACE-ANALYSIS.md#14-第二批右手下挥8例与v7修订)。Debug/模块边界、脚本语法/源文件空白/差异及TODO静态通过；已install-linux.sh --configuration Debug --no-launch保留数据安装成功，沿现有Debug/testing供给。未启动应用/Guest/窗口、截图/输入或执行设备/Release测试，固件build未重读；未清数据或部署额外测试资源。连续手势、自然抬放手/拖窗负例和左手上下交用户复验，不提升Gate。

## 四方向手势v6静态交付与主机回放

2026-11-16用户明确要求修改就直接实施后，已交付[四方向设计§11](../design/HAND-GESTURE-DEBUG.md#11-四方向统一识别与上下指示)/[Plan§6](../progress/HAND-GESTURE-FOUR-DIRECTION-PLAN.md#6-实施与交付)的v6单核心：上下/左右共享仲裁及回收，修复抬手顶点横段竞争，UP采用持续速度及掌面证据；八项真实反馈、录制覆层目标手四项及schema9沿原Stage Host路径。个人数据/启用保持，旧12参数迁入17参数、校准v3重算，原样本模型身份保留；上下尚不执行业务导航，原左右绑定保持。

沿本会话已获准的主机离线回放及相关算法测试范围，最终同一拟合模型对当前右手水平17/17、上下13/13完整记录唯一正确，三次原LEFT错向和下挥前UP误触无；57项JVM规格通过。数值/边界见[研究§13](HAND-GESTURE-TRACE-ANALYSIS.md#13-四方向v6实施与联合回放)，不将空状态的记录窗口回放冒充连续在线或独立准确率。Debug/模块边界、样式0错误/0警告、67键资源/脚本语法/差异和TODO静态通过，已scripts/install-linux.sh --configuration Debug --no-launch保留数据安装成功；使用本机Debug及现有testing供给。未自动启动/操作应用、Guest、窗口、输入或截图，未执行设备测试/Release，当前固件build未重新读取。真实提示/灯光/恢复、左手上下、自然抬放手/拖窗负例和新动作仍交用户手测，HF不因本轮安装而标全部通过；未清理或创建额外设备测试资源。

## 上下手势首轮采样静态交付

2026-11-16按用户明确实施要求及[设计§10](../design/HAND-GESTURE-DEBUG.md#10-上下手势首轮诊断采样)/[Plan§6](../progress/HAND-GESTURE-VERTICAL-CAPTURE-PLAN.md#6-实施与静态交付)，在原手势调试窗增加左右手各自上/下录制。灰色根覆层48sp提示手别/准备/方向，沿2秒准备和cue组合后3秒截止，ID/保存状态真实更新，四项水平反馈继续可见。schema8/vertical-capture-v1仅标注上下探索，目标手全部SDK关节位置/旋转及既有姿态/捏合/时序入原私有诊断，停用仍采集；不重置水平状态、不更改个人四组样本/参数/开关或原无界左右导航，不新增权限/Provider/时钟。追踪源沿现有SDK6.1.9；没有新上下实录或可声称的上下识别率。

最终:app:assembleDebug及checkModuleBoundaries通过；定向SpatialUI样式0错误/0警告，63键双语XML/格式、Python语法、源码空白/差异及244项TODO静态检查通过。已使用install-linux.sh --configuration Debug --no-launch保留数据安装并确认安装成功，APK为本机Debug构建、沿现有本地testing供给，不使用Release。未自动启动/重启应用、运行Guest、操作窗口/输入/截图、提取记录或执行JVM/设备测试，设备当前系统build未重新采集；不外推此前系统记录为本轮运行证明。HV-01～06提示/计时/保存、停用采样、旧协议/原识别和生命周期由用户手测，第一批上下样本待用户录制后分析。正常退出/关窗中断保留文件，未创建额外测试资源或执行数据清理。

## 无界手势导航静态交付

2026-11-16用户明确要求按[设计§11](../design/HAND-GESTURE-CONTROL.md#11-无界操作菜单与手势导航绑定)及[导航Plan](../progress/HAND-GESTURE-NAVIGATION-PLAN.md)实施。现已将两手启用从控制页移到无界四方向操作面，沿本机原enabled/参数/样本；“管理手势控制”复用DOCK_ID控制窗并直接切手势页，原窗口尺寸保持，首页MANAGEMENT_ID不参与。真实HandGesture只在识别确认点一次回调，当前TILED下左挥走原左旋转NEXT_WINDOW、右挥走原右旋转PREVIOUS_WINDOW，沿同一Navigate校验/捕获/动画路径，无跨模式等待队列或轮询半秒点亮重复提交。

区域sync选择0.46m×0.34m无界操作面或原0.46m×0.18m聚焦操作面，各有固定像素尺寸/附件key；当前Surface描述、AttachmentPanel、锚点、组件身份/可见与命中/遮挡共用该布局，退役key显式隐藏，不用旧小面认证新大面。原滚轮导航带仍只覆盖四方向，新管理/开关区域不扩大热区。模型仍v5/校准v2，手势权限、追踪、诊断及四组个人数据没有修改。

最终:app:assembleDebug、:spatial-window-host:compileDebugUnitTestKotlin和checkModuleBoundaries通过，新增两条方向兼容/非无界作用域规格只编译未运行。定向SpatialUI样式0错误/0警告，52键双语资源一致、差异/空白及244项TODO通过，APK静态含导航、页面状态、管理入口及新布局key；已通过install-linux.sh --configuration Debug --no-launch保留数据安装。首轮构建曾等待工作区ModelKeyboard类补齐，最终成功；没有回退或另行实现该键盘工作。

本轮未启动应用/Guest/窗口、执行JVM/设备/性能测试、注入输入、截图、提取新轨迹、拟合参数、清用户数据或构建Release。GN-01～08真实手势方向、操作面可读性/命中、管理入口复用、关闭菜单后导航、两手停用、模式/暂停恢复及原录制/调试共存仍待用户手测；识别质量与导航路由分别验收，不把编译/安装写成实际体验或GC/HG/桌面/性能Gate通过。


## Full Space 四向手势调试静态交付

2026-11-16面板精简和对照退役：按用户明确指令改两手标题、单份统计、移除清空说明，个人录制由常驻控制窗正文根灰色全窗48sp大字提示；手势调试入口迁至手势控制标题行，原底部调试区与Host/Linux对照界面/Activity/注册/启动/Guest源码/部署/编译打包全部删除，原两GPU探针保留。Debug assemble、相关规格源码编译及模块边界通过，定向样式0错误/0警告、52键XML、Bash语法/差异及244项TODO通过；当前APK静态无旧类/Activity/Guest资产且有录制覆层。已保留数据--no-launch安装；本次未启动应用/Guest/窗口或执行JVM、UI/设备、性能测试，未截图或清用户数据，Release不在范围。灰色覆盖/大字时序、入口复用和实际输入待用户手测，不重记上一轮算法回放为UI通过，见[Plan§10](../progress/HAND-GESTURE-CONTROL-PLAN.md#10-面板精简和旧渲染对照退役静态交付完成)。


2026-11-16个性化首轮修订：用户右手左挥多录后仍差，只读个人档案并在本轮明确授权下进行主机生产回放/相关算法测试，原参数左4/9、右5/6被复现。校准v2扩大捏合释放和腕部退出容差，联合种子/逐坐标搜索，保留v5结构与默认；元数据版本使旧样本保留并自动重算。最终已录回放左9/9、右6/6，准备零事件、动作恰好一次正确方向；45项主机规格和Debug/模块边界/静态检查通过，已保留数据--no-launch安装。未启动设备应用/Guest/窗口或运行真机/性能测试、未做Release；结果是校准集证据，新动作与拖窗负例仍待用户手测，不提升GC/HG/Gate。根因、参数及限制见[研究§10](HAND-GESTURE-TRACE-ANALYSIS.md#10-个性化首轮右手左挥漏识别与校准器v2)，以下保留首版交付及旧轮次事实。


2026-11-16用户确认既有模型/默认参数在其多次独立尝试成功，随后明确实施[左右手个性化](../design/HAND-GESTURE-CONTROL.md)。现按[实施Plan§7](../progress/HAND-GESTURE-CONTROL-PLAN.md#7-实际实施与静态交付)完成应用级两手参数/四组样本、Stage共享双手运行、与环境平级的控制栏目、顶部清空模式复用四录制按钮、每次录制/清空后台快速校准与分方向/汇总匹配数，以及调试左手两项/小窗滚动。默认仍取v5，不自动导入旧用户诊断或绑定桌面动作；组代际隔离已清数据，参数/匹配按手别数据代际提交，重启未完成校准会重算。schema7无意图诊断含双手证据及手别/启用/实际参数，右手意图诊断保持原范围。

本轮Debug assemble、42项相关规格源码编译及模块边界通过；8项新增校准/编解码规格和34项既有识别/几何规格均未运行。UI定向样式0错误/0警告、58键双语资源一致、Python语法、差异及244项TODO格式通过；APK静态DEX含产品档案/校准/栏目/共享运行类，最终Debug已保留数据--no-launch安装。未启动应用/Guest/窗口、未运行JVM测试/主机轨迹回放/设备或性能测试，未取新日志、截图、清数据或构建Release。四组录制/独立清空、恢复与竞争、开关/四项反馈、真实左手/拖窗负例和设备校准速度均待用户手测，GC/HG/性能/Release Gate不提升。

工具环境只读doctor报告CLI 0.6.1、插件0.6.1、知识6.1，未配置PICO_HOME且其Primer未发现Android SDK，未执行修复/更新/模拟器或依赖该环境的操作；项目既有Linux Gradle工具链及scripts/adb-linux.sh安装路径已实际成功，不将CLI全链环境称为健康。以下保留此前独立方向入口和旧批次真实证据。

2026-11-16意图入口拆分：按用户采集右挥数据的要求，原统一开始入口改为左挥意图测试/右挥意图测试，可连续重复同一方向；方向显式贯通提示与expected，删除交替计数，schema6/direction-cue-v1记录来源为按钮。准备2秒/动作3秒/ID/无意图记录与模型v5保持，旧协议仍可读取。Debug、34项既有规格源码编译、模块边界、双语资源、样式0错误/0警告、差异及244项TODO静态检查通过，APK静态DEX确认新协议，已保留数据--no-launch安装。未启动/执行测试、读取新日志或调模型，实际连续右/左采样与画面提示待用户验证，见[Plan§16](../progress/HAND-GESTURE-DEBUG-PLAN.md#16-左右意图入口拆分)，不提升HG/发布Gate。

2026-11-16第三轮捏合拖拽与短右挥：按用户报告只读提取4f369f3f，编号1正常使用166.720秒/5次误触，编号2～11意图9/10，漏掉编号3右挥。v5保留普通16cm，增加10cm/均速≥0.9m/s/方向主导2.5的短快路径，两批23条旧姿态/轨迹回放均单次正确且段外零事件；新增SDK有效捏合强度优先/真实指尖分离后备的右手排除，捏合不累计、释放新段，未拦截系统/窗口输入。schema5补捏合有效性/强度/来源、两个指尖/比例、匹配类型与空间拖动上下文。精确事实见[研究§9](HAND-GESTURE-TRACE-ANALYSIS.md#9-第三轮4f369f3f捏合拖窗与短右挥)。

最终Debug assemble、模块边界及34项规格源码编译通过，规格未运行；最终生产回放与脚本语法、差异及244项TODO静态检查通过，APK静态DEX含v5/捏合/短快/新特征，已保留数据--no-launch安装。旧schema4无SDK捏合/指尖，实际回放仍有5次误触，因此23/23只证明可观测的姿态/轨迹条件，不是完整捏合模型或日常误触验收。SDK/几何新阈值及拖拽排除待用户录新无意图日志；未启动应用/Guest、运行设备/完整JVM套件、截图或新录制，没有新增权限/SDK或清数据，不提升HG/性能/发布Gate。实施见[Plan§15](../progress/HAND-GESTURE-DEBUG-PLAN.md#15-第三轮捏合拖拽误触与右挥漏识别)，以下保留历史事实。

2026-11-16第二轮校准与无意图日志：用户报告13条中1/2/5/9/11/13漏识别，其余识别；只读提取批次55bf8646的13条完整schema3（11365有效掌心/姿态回调、5563消费帧），生产基线回放7/13与用户/在线事件一致。24组比较后v4选择16cm、1.75倍方向主导、60°进入/45°退出、75%直线性，保留回收状态；最终默认代码回放13/13动作段恰好一次正确方向，段外零事件。原因及逐条证据见[研究§8](HAND-GESTURE-TRACE-ANALYSIS.md#8-第二轮55bf8646完整姿态校准)，本批为校准集，不是独立准确率或日常误触率验证。

按用户新增无意图日志按钮，点击开始持续至再次点击，不重置识别，任何左右事件均为误触并计数/保存ID；schema4区分模式/expected=NONE，交替方向不受无意图条数影响。活动Full Space内跨调试窗最小化/停放/关闭继续，重开可停止，Stage隐藏/退出/退役或失败结束未完成；保持同一提供者/tick/私有写盘，无新增后台权限、服务、普通日志位姿或录屏。

最终Debug assemble、模块边界及29项相关规格源码编译通过，规格未执行；最终默认13条回放、定向样式0错误/0警告、脚本语法、双语资源、差异及244项TODO静态检查通过，APK静态DEX含新模型/无意图协议和持续消费路径，已保留数据--no-launch安装。除只读提取旧记录和授权主机回放外，未启动设备应用/Guest、运行设备/完整JVM测试、截图、新录制、改权限/SDK、删除用户数据或构建Release。新的实际识别、无意图持续/计数、关闭重开停止与后台中断待用户手测，不提升完整HG/性能/发布Gate，实施见[Plan§14](../progress/HAND-GESTURE-DEBUG-PLAN.md#14-第二轮13条实录校准与无意图记录)。以下为历史版本事实。

2026-11-15交替提示试验修订：按用户要求收敛为开始日志记录及右手左挥/右挥三个按钮，移除左手在线调试和手动方向结束；点击即录制并重置本条状态，准备默认2秒，随后按编号交替左/右提示，Compose观察提示后计3秒自动停止，显示完整ID及真实保存状态。schema3保存准备/cue/截止/中断边界及原姿态/轨迹，提示方向不传给识别器，准备段和动作段分开汇总；旧文件保留可读。

初始规则模型upright-trajectory-v3为16cm/2.5倍横向主导，保留原时序、姿态滞回与回收分段；当前要求授权的主机离线校准调用生产识别代码，对旧6条显式旁路缺失姿态比较10组参数，9/12/14收手及13准备误触改善，10/11仍未全部正确，完整结果见[分析§7](HAND-GESTURE-TRACE-ANALYSIS.md#7-交替提示试验与初始模型离线校准)。旁路仅存在主机诊断，不进入应用；不能补造旧掌面姿态或宣称完整模型已通过。

最终Debug、模块边界及26项相关规格源码编译通过，规格未执行；定向UI样式0错误/0警告，脚本语法、双语资源、差异及244项TODO静态检查通过，APK静态DEX含自动试验协议/模型，已保留数据--no-launch安装。只运行上述已要求的旧数据主机回放，没有启动设备应用、执行设备测试/截图/新录制或完整JVM套件；3秒实际呈现、状态/计时生命周期、姿态精度和下一批识别效果待用户手测，不提升HG/性能/Release/Gate。实施见[Plan§13](../progress/HAND-GESTURE-DEBUG-PLAN.md#13-三按钮交替提示试验与初始模型校准)，以下保留历史版本证据。

2026-11-15用户授权仅竖直掌面挥动并以轨迹变化处理收手误触，已完成[Plan§12](../progress/HAND-GESTURE-DEBUG-PLAN.md#12-竖直掌面与轨迹回收实施)：右手由腕/食指根/小指根求掌面倾角，60°进入/50°退出，平放/未知不累计候选；触发后持续跟踪挥出与回收，8cm离轨只进入回收，不直接重新准备。回收再次转向出手，或回到起始侧停稳后准备下一笔；完整保留转折后的实际连续样本和路程，左手原规则保持。主动trace schema2记录三个关节点、法线/倾角、姿态与动作阶段及重新准备原因，旧schema1保留可读但无姿态。

最终Debug assemble、窗口规格源码编译和模块边界通过；25项相关规格仅编译未运行，脚本语法、差异/空白及244项TODO静态检查通过，APK静态DEX包含新算法/姿态/阶段字段，已保留数据`--no-launch`安装。未启动、执行JVM/设备测试、截图、读取新轨迹、修改权限/SDK或清理旧记录，没有Release操作；平放鼠标、转掌即挥、挥后回收、连续再挥及实际姿态精度待用户手测，不据此标原误触已解决或提升HG/性能/Gate。以下为旧版本证据。

2026-11-15用户实际完成14条记录并报告第9～14次的低位、举手和收手误触，已只读提取私有文件并离线分析。六条有5485个有限掌心回调和2634个STARTED/SUPPORTED消费帧，最大SDK回调间隔15.450ms、消费间隔44.681ms，无缺手/无新鲜样本判定；实际自动事件共16条。第9/12/14次明确由8cm高度变化重新准备后，将回收右向位移提交为新指令；准备右挥与真正左挥的局部位移特征也可非常接近，低位鼠标活动同样满足当前条件。事件时序、轨迹归因与未证明项见[独立分析](HAND-GESTURE-TRACE-ANALYSIS.md)及[Plan§10](../progress/HAND-GESTURE-DEBUG-PLAN.md#trace-rounds-9-14)。本轮确认真实保存/提取和分析链路，未改识别器、安装、启动、注入或新做设备测试，设备原件保持；完整交互、异常写盘、性能及Release/Gate不提升。

2026-11-15用户确认右手修订比初版明显改善，但仍有漏识别，明确要求主动轨迹记录供后续按失败编号分析。已在原面板增加开始记录、本次左挥/右挥、批次码/开始顺序编号与保存历史；标注意图和自动事件分离。用户主动期间复制原始右手掌心回调、实际消费/水平参考和识别判定，应用持有的后台写入器保存私有noBackup JSONL，普通路径不保存、Release工厂为空；结束/中断、部分文件和失败分别标记，退场不取消已接受的保存，未添加时长/次数准入或改变识别门限。旁路观察不重置识别器，标注按钮动作仍在结束前轨迹中，不自动等同于目标挥动成功。

本轮Debug、窗口规格源码编译、模块边界、定向样式0错误/0警告、提取/分析脚本语法及244项TODO静态检查通过，14项规格仅编译未运行；APK静态DEX确认含存储/工厂与记录字段，已保留数据--no-launch安装。新增脚本仅复制该私有目录和离线按批次/编号汇总，不自动启动或清理设备文件；本轮未运行录制、提取、分析、注入、截图、JVM或设备测试，未采集用户手部数据，没有Release操作。HG-09～12的真实保存/退出/读取和失败轨迹结论待用户生成记录，详见[Plan§9](../progress/HAND-GESTURE-DEBUG-PLAN.md#9-多次主动轨迹记录)。此前改善反馈仅属于用户手测的右手版本，以下保留各版静态证据。

2026-11-15用户手测反馈：初版识别不佳，抬手后静止约一秒多再挥更容易识别，明确要求先调右手。静态确认650ms完整历史的唯一起点及整段路程混入抬手竖直运动，另有事件后稳定250ms重新准备；源码没有初次抬手后固定一秒等待。该机制能够解释用户体验，不证明系统自身存在或不存在追踪恢复延迟，Agent未复现或采集实体手轨迹。

右手修订已交付：同一识别器改为查找以当前样本结尾的近期横挥子段，事件后高度相对触发点变化8cm也可重新准备；左手旧策略及16cm/80ms/2倍方向/75%路程、150ms断档、500ms反馈保持。Debug assemble、窗口规格源码编译及模块边界通过，12项规格只编译未执行，差异与244项TODO静态检查通过；94310476字节APK静态DEX含新策略并已保留数据仅安装。未启动、测试、注入、截图、读取运行数据或新增权限，原体验问题保持待用户复验，详见[Plan§8](../progress/HAND-GESTURE-DEBUG-PLAN.md#8-右手抬起直接横挥修订)；以下初次交付记录只证明初版静态范围。

2026-11-15，用户要求实施[手势调试设计](../design/HAND-GESTURE-DEBUG.md)及[Plan](../progress/HAND-GESTURE-DEBUG-PLAN.md)。Full Space控制窗现有调试区增加“手势调试”，使用独立HOST_GESTURE_DEBUG身份沿标准Host内容/注册/恢复/关闭路径打开单个560×360dp面板；两列文字按钮按右手左挥、右手右挥、左手左挥、左手右挥排列，识别后点亮500ms，按钮点击不生成手势。入口随现有Debug调试区可用，不在应用中心注册或启动Guest。

手部来源归ShellHandTracking唯一订阅，近手视觉继续消费原掌心/食指尖规则；新增识别按左右手分别消费本订阅真实新样本，在既有Stage tick处理掌心轨迹，起始头向定义水平右轴。当前候选为650ms内16cm水平净位移、至少80ms、方向主导2倍及净位移/路程75%，发布后须在2.5cm内稳定250ms重新准备；150ms断档、手消失、隐藏/后台/关闭均重置，恢复丢弃暂停前样本。没有读取相机、注入/消费pointer、绑定桌面动作、保存位姿/轨迹或新增系统权限；无数据、缺权和不支持如实显示，不把原有STARTED/SUPPORTED记录外推为本轮已有实体手样本。

静态交付：Debug assemble、app/窗口模块compileDebugUnitTestKotlin及checkModuleBoundaries通过，8项新增识别规格只编译未执行；定向UI样式0错误/0警告、差异和244项TODO检查通过。新面板沿用PicoTheme、WorkspaceButton、已有Stage背景与显式ModelPresentationFrame，没有替换ColorScheme或新增渲染时钟。仅清理工作区已有的desktop_move_up/down重复资源定义，保留原文案；并发Kotlin缓存缺失经编译器回退后最终构建成功，不将中间失败写作未完成的最终结果。

成品Debug APK94310476字节，DEX静态确认包含HandGestureDebugPanelKt、HandGestureDebugSession、HandSwipeRecognizer及ShellHandTracking；沿当前本地testing及既有补丁/场景清单，`install-linux.sh --configuration Debug --no-launch`保留数据安装成功。本轮未启动应用/Guest、注入、截图、运行JVM测试、设备测试或采集新系统build，未卸载、清数据或执行Release操作。真手四种动作、重复挥动/回位误触、左右手交叉、实际点亮/恢复、隐藏重开及原点击/拖动/近手共存均待用户手测，HG验收、DESK/ARCH和G0～G6不提升；操作入口见[指南](../guides/SPATIAL-SHELL.md#full-space-手势调试)。

## 沉浸窗口管理中央容器静态交付

2026-11-15左右/层内居中/一格间距修订：用户实测左右反向、缩小高度贴顶及应用过疏。静态定位按钮仍按前后索引命名、正式/预览从层顶打包、留白仍包含已隐藏边角和空槽。现左右按内容运动纠正；真实内容/控件占用居中，正式/预览/实际落点同源；无界名义清距与可见格同源0.08m，剔除隐藏frame/corner与槽宽padding，观察方向仍防交叠，不改变其它模式默认间隔或层pitch。Debug、规格源码编译、模块边界、样式零错误/零警告及差异/链接/244项TODO静态检查通过，保留数据--no-launch安装成功；未启动、运行JVM/设备测试、注入或截图。左右旋转、缩小居中、同列/横向一格及松手/首帧连续性仍待用户实测，不提升Gate，见[Plan§14](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#14-左右内容运动层内居中与一格间距)。

2026-11-15操作面板/常态操控修订：用户报告上移/下移相反，要求整理改操作、只留四方向及删除其余专用逻辑，并默认允许成员拖缩、取消选中常显边角。现操作独立0.46×0.18m附件仅四按钮，上移NEXT_CONTEXT/下移PREVIOUS_CONTEXT；arranging/overview和旧专用操作、Debug/快捷键/助手清理，菜单只保留参数与添加。成员frame/corner常态按原就绪/捕获/模态认证，管理窗只显示鼠标接近的一个角或抓取角，原草稿/网格/吸附/松手真实尺寸及Tiled预挂载候选保持。Debug、规格源码编译、模块边界、差异/链接/244项TODO静态检查通过，样式零错误、两项设置页原有提示，保留数据--no-launch安装成功。未启动、执行JVM/设备测试、输入注入或截图；方向、四按钮、默认拖缩、单角及真实首帧仍待用户复验，Gate不提升，见[Plan§13](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#13-操作面板与常态直接操控)。

2026-11-15移出落点/焦点修订：用户实测退出窗跑远且未正对用户；静态确认走舒适视野左上扫描、参考方向固定且焦点返回离开窗。现局部退出按剩余实际显示包络求原侧外部位置，保留源高度/观察半径、自由尺寸/距离基线，一次朝向当前用户；旧自由窗只作占用，末成员按唯一空容器尺寸。Remove目标改为区域，真实就绪后归还成员输入，空态无假业务窗；容器前景组同时驱动draw/input/occlusion，明确自由焦点撤销，不写持久pin。Debug及7项相关新增规格源码、模块边界、差异/链接/TODO静态检查通过，保留数据--no-launch安装成功；未启动或运行JVM/设备测试、注入或截图。双窗左右移出、空态/高度/尺寸/当前用户朝向、层级与回到自由焦点均待用户复验，未提升设备Gate，详见[Plan§12](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#12-移出落点与容器焦点修订)。

2026-11-15，用户明确要求普通点击无界左右成员不触发旋转，导航改为直白文字，标题栏统一到每窗下方并收放，置顶改移出且删除单窗管理入口。静态确认原memberConfirmed会排队Center，Select在整理时也生成居中计划；现删除点击导航队列/恢复/日志，无界选择为state-only，明确导航保留。成员使用普通底栏的完整几何、短柄GPU及原时间线，Remove按钮走原预检/Apply和真实首帧事务；专用单窗菜单、状态/挂载/组件分支、图标与无消费者资源删除，列高/聚焦包络同步。Debug、受影响规格源码编译、模块边界、定向样式零错误/零警告及244项TODO静态检查通过，保留数据--no-launch安装成功；未启动、执行JVM/设备测试或截图。正文/整理点击不转、明确导航、底栏收放与按钮命中、移出自由及末成员空态仍待用户手测，未提升Gate，见[Plan§11](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#11-无界点击与底部标题栏统一)。

2026-11-15用户继续反馈9m容器、窗口变得过小，明确要求远近属性复用普通窗口函数。静态确认此前中央参考scale=1，普通窗口实际使用`(.8*d+.1)`归一化曲线；现共享原函数，1.75m基准下9m比例约4.8667，中央参考同时携带深度/scale，局部投影眼距除以该比例。空态、菜单/整理、成员、预览/网格与输入变换同步，Tiled拖动换算局部增量，聚焦候选保留比例；自由移出读取独立自由基线。未改普通窗口曲线、Guest像素或网格跨度，见[Plan§10](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#10-普通窗口距离补偿关系接入)。用户问题与静态修订分别记录，未由Agent复现或采集画面，实际效果仍待原步骤手测。

该修订Debug打包、app/窗口规格源码编译、模块边界、差异、链接及244项TODO静态检查通过，已保留数据仅安装。新增五项规格只编译未运行；没有启动、Guest操作、输入注入、截图或动态量测，原9m可读性、菜单调距/命中及成员拖缩/移出交接待用户复验，Release及运行Gate不提升。

2026-11-15后续用户反馈容器可见但出现过近，明确先试9m。默认及区域预绑定位姿统一改为9m，设置/菜单/读取范围同步扩至0.9～9m；旧近距离偏好切换该基线，后续手动保存仍记忆。Debug、app/窗口规格源码编译、模块边界、差异及244项TODO静态校验通过，UI样式无错误、两项原有collectAsState提示；已保留数据仅安装，没有启动或执行测试，距离/观感及恢复待用户手测，Release不在范围。详情见[Plan§9](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#9-中央容器初始距离9米试用)，不据“容器可见”外推完整模式验收。

2026-11-15用户首次复测：未选择任何窗口，进入无界多窗并应用即闪退。只读既有crash缓冲确认19:11:30主线程异常`IllegalStateException: duplicate component instance: region-bar-1`，调用链为ShellRegionBar→rememberModelHostRaster→ModelHostRaster构造→ShellComponents.register；Agent没有启动或复现。静态核对发现区域容器和Host栅格以同一barKey重复注册，menuKey也存在同类冲突，影响首次创建聚合控制面而非仅零成员。原交付未通过运行验收，处理及复验状态见[Plan§8](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#8-零选应用闪退修订)。

本次修订删除区域容器的两份重复登记及无消费者的曝光/租约副本，实际Host栅格唯一负责bar/menu/empty注册与退役，原重复检查不变。Debug构建、模块边界、规格源码编译、差异及244项TODO静态检查通过；修订版已保留数据仅安装成功，没有自动启动或重放原操作，状态为修订待用户复验，Release仍不在范围。

2026-11-15，按用户已确认设计及“进行构建实施”要求完成[窗口管理重设计Plan](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md)：管理面板三模式首页、独立窗口选择、完整集合与增量添加分离、零成员中央容器、末成员离开仍保持模式、正常菜单仅参数/添加及整理中的导航/成员管理。区域以Stage中央原点及原环境入场眼高为基准，距离只沿中央轴调整；整体抓手的实体/碰撞/GPU租约与鼠标/远距/近手搬运链已删除，重定位动作、快捷键和Debug模式切换入口一并退役。自由窗口与成员原有拖缩、真实业务身份/会话及其它尺寸/输入/版本/首帧约束保持。

Debug打包、模块边界、受影响规格源码编译、定向UI样式（零错误零警告）、差异及244项TODO静态检查通过；APK静态扫描包含ShellModeControlsKt和ShellEmptyRegion新呈现。经项目安装器保留数据`--no-launch`安装成功，没有启动、Guest会话、窗口操作、注入、截图、JVM测试或探针。本轮未读取新固件build，平台基线仅复用最近6.3.0记录和锁定BOM6.1.9，不能当作本版运行证据；Release不在本轮范围，不提升DESK/ARCH/G0～G6。

待用户手动检查：默认自由及三个模式选项、选择取消/长列表/同模式重选、零选无界空容器→菜单添加首窗→关闭或移出末成员、切模式仅整合所选且原自由未选不动、头动/平移及成员焦点不移动中央根、参数/整理/导航可达。聚焦公共入口/归属已迁移，任务架、冻结交接、光学/物理手势、长稳和性能仍分别待验证，不能由本轮构建或安装认定完成。

## 应用中心安装进度提示原位更新

2026-11-15，用户手动安装应用时观察到主窗口应用中心的底部消息栏随每次进度文案更新反复弹出/收起，期望首次弹出后保持同一消息。静态确认StoreSnackbar把phase/message/error及检查/刷新状态列为LaunchedEffect键，每次变化取消现有show协程并再次dismiss/show；Full的ModelSnackbar随取消清空当前消息，ModelPanel因此重新挂载并重播进入动画。

按[Compose副作用合同](https://developer.android.com/develop/ui/compose/side-effects#rememberupdatedstate)修订：提示归属只由包事务/启动反馈及其request编号决定，内容通过rememberUpdatedState读取最新状态。同次事务的进度、阶段、检查状态和终态原位更新，包事务终态4.5秒/启动结果3.5秒的既有独立收起逻辑保留；检查/取消/刷新按钮直接执行原业务操作，不先结束消息自身。Shared和Full共用调用方修复，不改变包事务生命周期，也没有新增或调整操作准入校验。

用户继续指出Shared提示位于窗口内，Full却显示在窗口外。静态确认Full的WorkspaceSnackbarHost使用BOTTOM外接锚点，中心Y为-parentHeight/2-height/2-bottomGapM，整个消息位于窗口底边外。现仅为Full消息设置既有ModelPanelPlacement：父窗Bottom与消息BottomCenter对齐，按当前密度向内偏移16dp；Scene继续按实时父窗与消息测量尺寸计算，阶段换行及窗口尺寸变化无需重开消息。保留面板动画、输入及退役路径，其余外接工具栏仍使用原BOTTOM契约。实现复用锁定BOM 6.1.9中的公开类型；2026-11-15读取的[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)属于6.2语料，[Augment合同](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)仅用于核对锚点/自身对齐/偏移语义，不作为固件动态结果。

Debug打包、模块边界及app/spatial-window-host回归源码编译通过，未执行测试；定向样式检查零错误、一项原有collectAsState警告，244项TODO及差异检查通过。94310556字节Debug经项目安装器保留数据`--no-launch`安装成功。Agent未启动应用、发起安装事务或注入输入；待用户手动检查Shared/Full连续下载与安装进度不重播弹出动画，Full消息留在主窗口内部底部、换行和调整窗口尺寸后仍向内留边，阶段及按钮变化原位显示，取消结果与完成/失败提示按既有计时收起。运行未验证，Release及完整安装/索引Gate不提升。

## Full原生界面提交与无遮罩根复用静态交付

2026-11-15，用户报告Full主窗口/控制窗口响应明显慢于Linux界面，要求按Host刷新与提交方向优化，并允许必要日志采集、交互由用户手动执行。移除FRAME_DROPPED额外Compose刷新，无遮罩/旧遮罩/边缘渐隐且目标、源图层、密度与方向保持时复用最终根；每次仍真实同步子树，羽化与代际恢复继续完整重录。增加输入、源录制、队列、根复用、同步标志和提交回调Trace，指标不包含正文或位姿，机制及官方合同见[渲染分析](full-stage-frame-pipeline.md#2026-11-15-原生界面提交与无遮罩根复用)。

`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过，定向样式检查零错误零警告，TODO校验244项及差异检查通过；94310556字节Debug经项目安装器保留数据`--no-launch`安装成功。Agent未启动应用、Guest或窗口，未运行测试、注入或截图；本版尚无交互、Trace或量测收益证据。用户手动检查滚动/悬停/切页的更新与响应，并复核缩放及羽化恢复；必要时协调约30秒日志，仅复用现有界面，Release/G0～G6不提升。

用户随后手动反馈相比之前流畅很多，记录为该版本的主观改善确认；只读当前Debug进程gfxinfo累计10918帧、Janky为0、P95/P99为5ms直方图档位，高输入延迟计数3，结构化日志973条中无host_ui_raster失败。该统计为进程累计View绘制，含其它界面阶段，不能代替Full自建Surface/Stage的端到端时延或优化前后同场景比较；零帧窗口的4950ms占位值不参与结论。新增ss.host细分计数只在系统Trace启用时记录，本次没有对应Trace，不能追溯根复用率、提交排队或提升百分比。Agent只读取日志与现存统计，没有启动、重放交互、重置统计或执行测试。

## 沉浸工作区实验模块移除交付

2026-11-15，按用户要求删除工作台实验页面、Debug欢迎页快捷入口、沙盘几何/卡通面板/运动模拟及实例管理五个专用源码文件，移除对应中英文资源、专用捕获身份与回归用例，并从场景/工作区删除其焦点、手柄、拖动、返回键和生命周期分支；普通窗口及环境继续使用既有路径。

静态结果：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过，定向SpatialUI样式检查零错误零警告，TODO校验244项通过；源码无该模块符号引用，APK的154个DEX/资源/资产文件无其类名、入口或文案。94310556字节Debug APK经项目安装器保留数据`--no-launch`覆盖安装成功。未运行JVM测试、未启动应用或Guest、未注入输入或截图，Release及运行Gate未提升。

待用户手动进入沉浸模式确认工作台页面及普通窗口聚焦、拖动、缩放和返回；不清数据验证欢迎页，不追加实验模块用例。

## Shell整理用户反馈与主线整合交付

2026-11-14，Shell单工作区整理与第二轮换位/拆列、固定对角缩放、标题线框及局部网格的两次提交已push，用户本轮总体反馈基本符合预期；未逐项确认的手势、光学及Gate不据此补记通过。此前各节的构建、测试、安装和取证仅属于其原版本。

2026-11-14，按授权将`origin/master` 6297701合入`refactor/spatial-shell`。模型保持独立Entity根及实例身份，不创建平面窗口或Shell成员；实际Down/Up复用统一指针入口与点击分类，模型捕获按实例/指针进入`ShellInteraction`，窗口/区域/内容互斥，SDK拖动只推进已捕获模型。工作台保留当前桌面结构并增加Debug模型页；焦点变化不取消持有的整理手势，模型焦点不发Guest/IME事件。下载/Wine保留主线参数化、共享队列与补丁摘要合同，同时保留Shell诊断。

主机验证：`:app:assembleDebug`及`checkModuleBoundaries`通过，原生arm64 JNI导出43项通过。窗口模块652项首轮650项通过，两项失败分别暴露真实拆列边界优先级与重复成员夹具；修订后仅定向复跑两项通过。下载29项、目录88项、额外能力2项通过；包管理78项首轮两项旧摘要合同失败，环境97项首轮两项旧摘要合同失败，迁移合同并增加一项字体缓存边界后，分别定向复跑2项和3项通过，环境覆盖总计98项。不把此前634项结果冒充本版。245项TODO与本轮UI样式检查通过；实验接口通用扫描器不识别Gradle插件alias而误指向library manifest，已复用其校验函数核对实际消费app的实验开关为1，无新增实验接口。

Debug APK 96883069字节，经项目安装器保留数据`--no-launch`覆盖安装成功。本轮没有启动应用或Guest、注入输入、截图、创建沙盘或运行设备测试；仅证明构建、本地主机回归与安装，不证明模型/窗口跨目标隔离、物理手势、光学或长期性能通过。Release及G0～G6保持原边界，本次合并仅本地提交、未再次push。步骤入口与手动项见[当前进展](../progress/progress.md)。

## 空间桌面二轮交互反馈与只读取证

2026-11-10 21点，用户继续手动测试Full Stage：拖动空间工作台后首次点击首页最近应用无响应，成功一次后后续可用；文件管理器先进入无界、终端再预览加入时，已有文件管理器未让位且出现重复灰色候选；选中终端后区域底条难以拖动，切回Host文件管理器后可拖；单排不同尺寸成员出现不同俯仰；管理菜单在右侧受邻窗遮挡、成员缺少直观边角尺寸入口。用户要求这轮只深入调研、修订设计并形成完整实施Plan，另授权经USB和Windows ADB读取现有日志；Agent没有重放操作、启动/停止应用、注入输入、截图、构建或安装。

只读Windows ADB确认当前应用进程存在，并读取已有私有结构化JSONL。当前进程记录在本地21:00:47.339首页ready、21:00:47.340沉浸切换completed，21:00:57.586开始Guest会话；不能据此证明首次失败的点击曾送达。21:03:04～21:10:10共13组Linux主键按下/抬起全部配对，排除了“这些已记录Linux点击普遍缺Up”的说法，但日志没有Host首次点击、区域抓取拒绝原因或捕获释放轨迹，仍不能证明原两种输入故障同因。21:02:51 Host准备1175×783、21:04:34 Linux准备1566×951、21:10:23 Host准备1790×783均记录accepted与PREVIEW；accepted不代表首帧或转换成功。

采集时logcat的约21:17:39短窗口持续出现SDK `Entity ConvertPositionTo`及`TriangleHitInfo: The object is invalid`，记录与用户原失败时刻不重合，不能直接认定是首次点击/底条故障根因，也不以压制日志修复输入。未重新读取安装包摘要、系统build或完整性能数据；SDK以工程BOM6.1.9为准，目标系统沿既有6.3.0记录，不补造当前固件或APK身份核验。

正式交互合同与逐文件静态调查、根因证据等级、实施顺序及用户手测矩阵见[二轮可用性Plan](../progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)。本轮只完成文档设计，不标输入、光学、动画、尺寸或性能通过；Release、G0～G6和已有阶段退出边界不变。临时导出仅存项目忽略的tmp，不记录输入正文、眼手位姿或业务文件内容。

同一既有JSONL的IME生命周期还记录该Linux窗在21:01:01～21:10:10多次`connection purpose=13`、`cursor-target`及`cursor-anchor windowFocus=true`；这证明该窗有文本输入链路活动，但没有与区域拒绝逐操作关联，不证明当时正在组合或软键盘可见。`editor-ready accepted=false`不能解读为正文GPU未就绪；本轮未为此追加现场操作或重采。

静态终审另确认`controlPointer`的非拖动窗口控制Up只清controlPress，而同分支区域Up会finish捕获，窗口捕获依赖受handled分支约束的Final兜底；这是需补齐的原路终态缺口，尚不能据此断言用户首击现场就是租期残留。纯导航计划当前还把未变尺寸的正文一并置为preparing，新点击居中需在保留真实帧认证的前提下拆开纯位姿与内容准备，避免新增连续点击路径吞输入；本轮均未改代码或重放。

同日按[二轮Plan](../progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)完成代码实施：上述两处缺口已修（控制Up按原指针/窗口结束捕获；同尺寸纯视口变化不再生成正文准备集合），另实施区域位姿门拆分、抓手自身就绪、确认点击居中、真实成员让位、底栏与下方菜单、区域三面拆分、直立投影、统一首次尺寸、连续边角草稿与眼动阻尼。`:app:assembleDebug`、`checkModuleBoundaries`、窗口host主源码与单测源码编译通过；APK 96125069字节，SHA-256 `cae669c5…`，经既有Windows ADB桥保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；实体pinch、光学直立、菜单可读性、拖角手感、眼动缓动及首次点击仍待用户手测，不因构建/安装提升Gate。

用户随后复测：文件管理器在前时点击后面的首页无反应，拖动首页后可点；打开Firefox、无界预览后点应用即闪退。只读crash缓冲确认`FATAL EXCEPTION: main`（PID10302，22:21:00.965）为`java.lang.IllegalStateException: duplicate component instance: region-bar-1`，栈顶`ShellComponents.register`←`ModelHostRaster.<init>`←`ShellRegionBar`；崩溃前750ms刚记录Firefox加入的`desktop_content_preparation`（1566×1231），与模式提交后区域底栏首次组合一致。原因是新区域底栏/菜单组件键与Host raster自注册键同名，已改`region-bar-component-*`/`region-menu-component-*`。

首页点击在现有JSONL中没有`input_rejected`，未走到raster/捕获拒绝；`ModelHostedSurface`的手势以`blocked`为key，正文就绪/模态/resize阶段变化会重启手势并取消刚按下的点击。现手势key只保留`(scene, window.id)`，`blocked`逐事件读取；被该门消费时记录`host_body_blocked`（modal/phase/ready/visible），并补`content_capture_busy`、`content_surface_unattached`。首页原故障仍待用户复现一次由日志确认，不标已解决。修复后Debug/模块边界/单测源码编译通过，APK 96126701字节、SHA-256 `0b8990dc…`，保留数据不启动安装；未运行测试或设备操作。

## Full场景渐变放慢与沉浸度锁定静态评估

2026-11-05，P6-040-I07/I08。用户要求透视稳定后锁定、虚拟环境前解锁，并判断是否因切锁卡顿；同时认为前版360ms渐变过快。本轮仅修改环境渐隐/渐显时长，由每段360ms改为650ms，曲线、显示帧时钟、候选准备/挂载、取消及旧景恢复不变；摘要新增fade_duration_ms。静态逐字归一比对确认该源码除时长及诊断字段外无行为变化，未实现或假装实现系统动态锁定。

知识图谱匹配资料后核对官方Stage声明指南、StageImmersionManager和StageParamsUpdater；Immersion的默认/上下限须声明时设置，SDK6.1.9公开接口只有比例/范围读取和监听。锁定SDK内部buildStageParams也仅处理上肢模式change=8，其通用更新名称不代表支持沉浸度锁。不能用应用Compose enabled、修改本地Manager或延后回调当成原生按钮锁定。来源与当前需求边界见[当前SDK写入边界](full-stage-environment-mode.md#切回透视恢复100的接口边界)。

REA/IDA对用户原固件libworldspace.so（SHA-256 b2fb7a7eef0ce947d382d9a9b05b5c1049f48ce6e0ffd87e859eb94c27953bda）的两项静态分析：Stage::updateContainerInfo@0x2e4da4处理容器信息、上肢及透视效果；BaseContainer::updateContainerInfo@0x25e428主要替换共享信息指针。所检查函数体未见显式Stage开关或模型加载，说明原地参数变化不必然意味着Stage重建；它们不是已证明的锁定路径，不能据此推断锁定一定不卡、普通UID可调用或当前SDK具备该入口。Evidence为ev_c1b23cb8159115e8217e46fae12eefa8951cfe372092400432daa9311a454a94及ev_bb5fbf2657b1fff367ec24f63edb8537a566bedec6210a22a337d7635f6e0661，完整导出到本轮tmp后已关闭自有分析会话。没有执行目标程序、设备切锁或性能采样。

Debug assembleDebug和checkModuleBoundaries通过，TODO223项及差异空白检查通过，未运行单元/规格或设备测试。固定APK为tmp/full-stage-environment/slower-transition/spatialstudio-slower-fade-debug.apk，94240558字节，SHA-256为70c93b9ab6ff56897b4aa37f0aa25db6199c2a9399826693956f002b5f0f18e4；实际DEX中渐变常数为650000000ns，并含fade_duration_ms及650摘要，APK无环境/rootfs/补丁负载。未因本次时长调整改变Stage策略、窗口或退出事务，亦不提升性能Gate。

install-linux.sh --configuration Debug --apk固定快照 --no-launch已保留数据覆盖安装，仅用pm path与base.apk摘要确认一致。未启动、重启、操作Guest/窗口、取图、注入或动态测试；Android Release、G0～G6不提升，不提交或推送。渐变观感、往返闪景、Portal最终画面仍待用户手测；I08在SDK6.1.9公开能力范围标受限，动态锁定未实现，实际切锁帧耗时未证明。未来若有原地锁入口，再按用户提出的透视就绪后锁/虚拟显示前解锁时序做受影响验证，不以固定等待代替真实就绪。

## Full底部拖动栏悬停展开回归静态修订

2026-11-05，P6-049。用户报告所有Full窗口底部细柄在鼠标接近时不再放大/展开。本会话提交aa7707f新增的标题备用组及逐帧绑定属于回归范围；此前只确认上传与绑定标记，没有取得底栏展开验收，不能用这些标记证明交互正常。

提交差异与此前保存状态显示：备用标题在绑定窗口时清空Source及framed，再等待新提交后绑定后续分区；已出现Title已绑定但始终未提交、左右分区未绑定的状态。原控制动画在chromeProgress>0时把细柄比例固定为1，同时titleDragReady为false又保留细柄并不显示标题，形成接近后仍只看到小条的回归路径。输入命中、首帧等待与实际显示没有被此前性能统计完整覆盖，静态责任范围明确，不把它扩写成所有设备状态已复现。

本批撤回标题备用组和跨帧补绑，删除ModelChromeAttachments；三个分区按实际ModelWindow在创建时固定owner与稳定key，保留每窗内容函数缓存，仅由成员/placed/minimized决定声明；不把chromeProgress读入根声明。ModelHostRaster.owner恢复不可变，移除清空Source/framed后重新分配owner的路径，保留真实提交、关闭隔离及两帧目标退役。Scene共享显示/控制Mesh、三套控制目标有界准备、所属标题订阅与窗口列表行隔离保留。可能重新承担正常标题宿主初次创建成本，本批优先恢复已要求的展开行为，不宣称新窗轻顿已解决。

Debug assembleDebug、checkModuleBoundaries及既有规格源码compileDebugUnitTestKotlin通过；未运行测试。实际PicoTheme入口及标题条定向样式检查通过，静态引用确认没有备用组、晚绑定或owner重分配残留。固定Debug SHA-256为a5e4a36391852198ac9340fab959097352c71f489c853d49f5ab7c9e4193af70，94240418字节，经install-linux.sh --configuration Debug --apk固定快照 --no-launch保留数据仅安装。本轮未启动应用、Guest、窗口或进行截图/输入/Trace，按用户停止实测要求保持运行未验证；鼠标接近展开及收回待用户自行确认，不再请求Agent复验，Release不在范围。此次修订独立提交，不改写aa7707f历史。

## Full常驻Stage透视与场景渐变静态交付

2026-11-05，P6-040-I05/I06/I07。用户明确接受常驻Progressive Stage及透视时原生调节仍可用；现删除WorkspaceEnvironmentMode、EnvironmentStageLaunchers及管理Activity交接，选择、清除和换景不再关闭/重开Stage。两个入口统一Progressive100、原生0～100；仅预检并预约透视背景，保存场景在Full内透视下异步恢复，首页真实帧就绪不再依赖整个环境加载。原switchConfirmed及restartLauncher与本轮前快照逐字一致，Back/Shared确认分支保持。

PassthroughBackdrop使用公开6.1.9实验性PortalComponent PASSTHROUGH背景，Application已声明所需实验开关。一个32米半径双面球体Portal和兄弟PortalWorld都保持Stage单位变换；环境挂目标世界，应用窗口/控制/输入保持原Scene owner。Portal及环境沿背景远处参考排序，只有环境专属父节点OpacityController参与渐变；PortalMaterial不受该alpha影响。官方知识图谱已匹配并读取Portal/Opacity/实验接口指南，联网同版API及锁定公开签名核对；中文llms不可达，托管生成入口未接受输入合同，其结果不作为验证。该实验标记不满足官方PICO Store上架要求，Android Release未构建或测试。

资源准备开始时旧景按显示帧360ms平滑渐隐到透视；已核验候选串行完成预载、完整Entity加载、计数、交互剥离、眼高及排序，在目标世界零alpha挂载，交还显示帧后360ms渐显，完成且ticket匹配才applied/写选择。没有公开逐模型GPU完成fence，挂载后等显示帧只证明应用提交顺序。部分显示候选由Scene寿命保留，改选后先渐隐再释放；准备Mutex覆盖取消中的IO清理，取消/加载或清除失败恢复保留旧景。Stage退出释放Portal根、Mesh/Material、排序及环境Bundle，不改变固定GitCode字节或统一缓存。

Debug assembleDebug与checkModuleBoundaries通过，定向样式0错误/3条既有collectAsState建议，TODO223项、差异空白及源码契约检查通过；未运行主机单元/规格、设备或性能测试。固定APK为tmp/full-stage-environment/smooth-transition/spatialstudio-persistent-portal-debug.apk，94254698字节，SHA-256为f66cba870612e0a680ebb0aae83bc43f18688074b230cacc685b41db0102ae05。最终DEX含persistent-stage-passthrough-fade-v1及PassthroughBackdrop，前版重建协调器/Activity交接类已移除；合并Manifest实验开关为1，无环境Bundle、rootfs或补丁归档负载。其余并行修改保留，验证绑定此固定产物，不提交或推送。

install-linux.sh --configuration Debug --apk固定快照 --no-launch保留数据覆盖安装成功，仅以pm path及base.apk摘要确认与快照一致。未启动、重启、复现、操作窗口/Guest、截图、注入、清日志或改变设备调试开关；本轮没有新增设备运行证据，G0～G6及Android Release不提升。Portal全视野真实背景、目标世界坐标/IBL、环境与窗口最终层序、实际渐变及是否彻底消除闪景均待用户手动验收；I07/I06/I05保持待验证，I04黑屏及I02高度仍开放，旧I03确认不自动覆盖新的Portal路径。

手动检查初次透视和保存场景加载期间始终可见真实环境及首页，透视↔虚拟、虚拟↔虚拟往返均留在Full且没有Shared背景闪现，快速改选/取消和下载失败能平滑回旧景，清除后重开仍为透视，窗口与输入保持，透视下原生调节可用及系统0%仍影响全部Stage实体的既有限制。应用层环境alpha与原生沉浸度是不同控制，不将这次改动写成选择性沉浸度能力通过。

## Full场景双向切换的真实Activity交接静态修订

2026-11-05，P6-040-I05/I06。用户复验前台交接v1后明确报告透视→虚拟、虚拟→透视均失败；前版2c203c51eb9b04918adecbcd3509310349ceb6c86da82f3ca7a1a7a1e2b798e4不作为成功证据。本轮只读已有crash缓冲、应用结构化事件及原操作对应系统窗口日志，没有主动复现或清日志。两个操作分别在2026-11-05T11:26:40.842Z及11:27:31.473Z被本应用open_stage/bridge_lost阻断，尚未提交目标Stage打开；另一次11:27:07.991Z在bridge_foreground超时。系统记录原LaunchActivity已经恢复、窗口可见且没有停止/销毁，回退分支随后重复创建管理窗口。当前crash缓冲没有包匹配FATAL，只支持这一保留范围，不能据此排除其它崩溃。

静态确认v1将Compose LocalContext解绑及窗口焦点用于全局前台判定，与真实Activity存活不同。现由实际LaunchActivity在onCreate注册独立弱引用租约、onResume确认进入前台、onStop/onDestroy撤销，失焦/暂停不撤销；旧实例释放仅删除自身，不影响新实例，Compose快捷键绑定恢复原责任。准备完成后复用可用管理Activity，否则打开既有launcher；等待真实恢复并让onResume回调结束，再退旧Stage。旧presenter解绑及ON_DESTROY后交还Main消息执行权，避免从销毁回调内部同步重开；随后从仍存活的launcher调用公开Context.openStage，不再使用退役Stage持有的导航器。新Stage就绪后收起本次临时入口，失败复用可见入口而不重复创建。实际SDK销毁时序及往返效果仍须用户验收，不以yield或生命周期登记冒充渲染成功。

SpatialUI6.1.9公开Context.openStage的签名与字节码确认接收实际Context并传给SDK管理器；编译无需内部访问抑制或反射。core SpatialContainerManager在JVM可见但Kotlin为internal，因此没有将其误作新增公开入口。中文llms及core候选API网页仍不可达，保持该资料限制；Android可见/暂停窗口及BAL依据见[模式研究](full-stage-environment-mode.md)。原Back/Shared退出分支没有修改，switchConfirmed及restartLauncher与本轮前快照逐字相同，Guest、registry与环境资源租约沿原实现。

Debug assembleDebug与checkModuleBoundaries通过；定向UI样式0错误/2条Main既有建议、TODO223项及差异空白检查通过，未运行单元、规格或设备测试。固定APK为tmp/full-stage-environment/bidirectional-failure/spatialstudio-activity-handoff-debug.apk，94251498字节，SHA-256为031db42f8da2ca9f6dcecd30e04d6420b7f7f7430a13c759de07740e274e7175。DEX含activity-owned-stage-handoff-v2及实际Activity登记方法，前版v1策略已移除，无环境Bundle、rootfs或补丁负载。源码时序、公开入口及不变退出事务的检查与既有证据保存在同一忽略目录。

install-linux.sh --configuration Debug --apk固定快照 --no-launch保留数据覆盖安装成功；仅以pm path和base.apk摘要确认与交付一致，没有启动或重启应用、操作窗口、运行Guest、截图、输入注入或更改设备开关。Android Release、G0～G6及性能Gate不在本轮范围，不提交或推送。待用户手动检查透视→虚拟后仍在Full且系统沉浸度可用、虚拟→透视后仍在Full且窗口保留、重复往返及失败重试；I06仍待验证，原I04加载黑屏及I02高度不随本次静态修改关闭。

## Full透视切换被后台启动限制拦截静态修订

用户随后复验本节v1仍为双向失败，当前修订及失败定位见[真实Activity交接](#full场景双向切换的真实activity交接静态修订)，本节交付不作为往返通过证据。

2026-11-05，P6-040-I06。用户复验首项透视版后报告点击即退出Full，并要求检查崩溃。本轮没有自行复现：只读已有crash缓冲、应用结构化日志及原操作时段系统日志。对应包未找到匹配FATAL；原操作进程随后仍记再次进入，不能据此排除其它时段崩溃，但已明确此事件是模式转换失败及回退。前版b8274c6dedc46b572b37b615afec12af0c2a229cd39d16b2de4fe9198da47bf6不作为透视往返通过证据。

既有JSONL在2026-11-05T10:50:57.883Z记passthrough_saved；对应系统窗口日志随后明确Background activity launch blocked、callingUidHasVisibleActivity=false、BAL_BLOCK及START结果102，目标为ImmersiveWorkspaceActivity。恢复LaunchActivity也被同样拒绝，之后应用记recreate_failed/IllegalStateException和stage_change_failed。旧实现先closeStage并等待解绑，把唯一可见Activity退掉，再从Application任务打开目标；Foreground Service不能替代可见Activity。异常被捕获且内部模式设Shared，恢复窗口又遭拦截，最终表现为回系统桌面，并非已成功回Mixed。只记异常类名及将OpenStageResult压成Boolean，导致应用摘要丢失具体拒绝步骤；同版SDK和Android依据见[模式转换](full-stage-environment-mode.md#已有失败证据与诊断)。

修订复用已有launcher作为真实可见的前台交接。准备新场景后先openWindowContainer原管理窗口，SpatialWindowHost仅以该Activity的真实RESUMED、Window焦点及未退役状态确认前台；没有确认前不关旧Full。随后关闭旧Stage，等待旧presenter解绑及实际ON_DESTROY，再检查管理窗口前台并打开目标Mixed/Progressive。新Stage首页真实GPU帧、环境及端点恢复就绪后才关闭管理入口；中途失败保留已有可见入口，不依赖失去前台后的再次拉起。原Back/Shared分支及销毁式switchConfirmed、restartLauncher源码逐字保持，不改targetSdk、权限、前台服务或Guest会话。

Application Main任务覆盖旧组合销毁，来源租约及模型预约按原寿命释放；Activity观察者在finally移除，launcher暂停/停止/销毁/解绑清除焦点状态。透视无candidate ticket，错误状态解除本次尝试记忆，允许用户再次点透视重试，错误期间不自动循环。转换记录prepare、bridge_foreground、close_stage、retire_stage_activity、open_stage，失败附固定phase/outcome、SDK code及异常类；不保存SDK原始错误正文、文件路径、用户输入或位姿，清理异常按阶段单独记录，不能假装转换成功。

最终Debug assembleDebug及checkModuleBoundaries通过，定向样式0错误/2条Main既有collectAsState建议，TODO、差异空白、相关引用及源码时序检查通过；未执行主机/设备或规格测试。固定APK为tmp/full-stage-environment/passthrough-failure/spatialstudio-visible-handoff-final-debug.apk，94234898字节，SHA-256为2c203c51eb9b04918adecbcd3509310349ceb6c86da82f3ca7a1a7a1e2b798e4。DEX含visible-launcher-stage-handoff-v1、awaitLauncherForeground、retire_stage_activity及首项透视标记；不含环境Bundle、rootfs或补丁归档。并行渲染修改保留，不提交或推送。

install-linux.sh --configuration Debug --apk该固定快照 --no-launch保留数据安装成功，pm path与已装base.apk摘要一致。未启动、重启、复现、运行Guest、开关窗口、注入或截图，也未清日志或更改设备开关；只分析用户已触发记录，未重新读取设备build。Android Release、G0～G6及性能Gate保持。用户手动在虚拟场景点透视，检查管理窗口短暂交接后回Full的Mixed、全部窗口可用且系统调节禁用，再选虚拟场景确认反向转换；前台交接实际时延、重接、失败重试及I04/I02仍待复验，不以安装标已解决。

## Full新窗瞬时轻顿真机定位与有界准备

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

## Full场景列表首项透视静态修订

用户后续复验点击透视会退出Full，此版未通过；已有BAL证据及当前修订见[前台交接](#full透视切换被后台启动限制拦截静态修订)，以下保留当时静态交付事实。

2026-11-05，P6-040-I06。用户指出场景列表没有首项透视，无法从虚拟场景切回；静态确认clearSelection与回Mixed协调器虽已存在，列表没有调用入口。本轮是既有面板的局部UI修订，保持原Stage/Activity及窗口模型，不新增容器或退出路径，用户原反馈与实现边界见[模式转换](full-stage-environment-mode.md)。

ModelEnvironmentPicker在下载场景items之前固定添加内置“透视”，使用同款WorkspaceButton及Current状态，内置key含冒号以避免与固定目录合法ID冲突。点击clearSelection取消候选并原子移除选择，成功后沿既有协调器回Mixed，保持模型窗口显示及透视下系统调节禁用；再次进入Full由无选择进入Mixed。透视不进入下载目录、不需要资源Bundle，不用Progressive0隐藏全部实体；已有虚拟场景下载时可选它取消，Saving或模式转换期间所有场景行禁用，失败允许重试。

改动仅涉及该列表及中英文本；下载、偏好和模式重建实现、Back/Shared退出分支保持。incremental_patch沿原组件/颜色/单Stage结构，定向SpatialUI样式0错误/0警告，Debug assembleDebug与checkModuleBoundaries通过，TODO及相关差异/引用/中英资源键静态检查通过。源码顺序和APK检查确认内置行早于环境目录，DEX含builtin:passthrough与既有WorkspaceEnvironmentModeKt，resources.arsc含透视资源名，无环境Bundle或rootfs/补丁归档；未执行测试用例或动态验证。

固定Debug为tmp/full-stage-environment/passthrough-entry/spatialstudio-passthrough-choice-debug.apk，94206426字节，SHA-256为b8274c6dedc46b572b37b615afec12af0c2a229cd39d16b2de4fe9198da47bf6；通过install-linux.sh --configuration Debug --apk该固定快照 --no-launch保留数据安装，pm path及base.apk摘要一致。未启动、重启、运行Guest、开关窗口、注入、截图或采集运行日志，Android Release及性能Gate不在范围；并行修改保留，本轮不提交或推送。

用户手动确认列表首项始终为透视、初始Current正确，从虚拟场景选透视后窗口仍显示且系统调节禁用，退出重进仍透视；再选虚拟场景后可自动启用调节。下载中选透视应取消候选，保存/转换期间不接受重复点击，资源无需重制。I06及I05往返效果待复验，原I04黑屏/I02高度继续开放，不以编译安装标故障解决。

## Full首次选景自动启用渐进沉浸静态修订

2026-11-05，P6-040-I05。用户反馈首次Full为透视时系统调节禁用正常，但随后选择虚拟场景仍不可调。静态确认旧实现只替换Entity，Stage保持Mixed；本轮补齐自动模式转换，I05待用户复验，不据此关闭I04黑屏、I02高度或实体豁免限制。SDK6.1.9官方明确活跃style不可修改；中文llms不可达，使用同版公开API及锁定Navigator/StageScope公开字节码，依据见[模式转换](full-stage-environment-mode.md)。

新增app侧WorkspaceEnvironmentMode，以Stage bundle的实际入口模式、场景接入及成功保存、首页ready和事务状态决定转换；不是按变化后的选择猜当前样式。两个普通入口与自动入口都携带相同模式metadata。Mixed成功选景后，在Application Main.immediate任务预载新实例、保持来源租约，再通过既有保留registry/Guest的recreateEnvironmentStage关闭旧Stage、等待旧presenter解绑、以同一ID打开Progressive；使用原100%及0～100声明。新首页GPU帧及环境接入后重接保留窗口，原场景切换时的模型生命周期和后台文件IO保持。

已有Progressive内换景不重建Stage，不重置当次比例；清除选择接口也覆盖回Mixed的模式判定，本轮没有新增清除按钮。转换期间禁止重复选景/取消并显示状态，失败不循环重试同ticket，仍有错误的当前场景允许重新选择。候选ticket、pending及错误状态隔离迟到反馈；准备失败保留原Stage，退役后失败沿既有恢复入口保留registry及Guest数据。来源租约与预约在Main finally释放，不调用销毁式switchConfirmed、forceStopApplication或closeWindow。

ModelWindow在环境重建期复用首页Placement，createManagement已有位置时不再无条件前置；其它窗口继续既有位置、缩放基准、最小化和置顶恢复。实际跨Stage世界位置、Host局部组合/媒体状态及端点重接尚未真机验证，不宣称全部UI状态零损失或无黑帧。静态逐字比对本轮前快照确认switchConfirmed与Scene Back/close原方法未改；Scene仅增加首页已定位判断，既有Shared返回分支保持，并行渲染及初始化修改沿工作区保留。

最终Debug assembleDebug及checkModuleBoundaries通过，定向样式0错误/2条Main中既有collectAsState建议，TODO与本轮差异/文档引用静态检查通过；未执行单元、规格、主机或设备测试。快照为tmp/full-stage-environment/mode-transition/spatialstudio-progressive-mode-final-debug.apk，94203330字节，SHA-256为415eee1bd2d92ecf3f33f1678a4cbb1863f616ec29d309147ee7321bb8fa07ed。DEX包含WorkspaceEnvironmentModeKt、workspace.environment.progressive、stage_change_failed及既有背景排序标记，APK不含环境Bundle或rootfs/补丁归档。

通过install-linux.sh --configuration Debug --apk该固定快照 --no-launch保留数据安装成功；pm path与base.apk摘要核对一致。未启动、重启、运行Guest、开关窗口、注入、截图、采集运行日志或动态测试，未读取新设备build；Android Release、G0～G6与性能Gate保持。用户手动从无保存场景的Full透视选择场景，确认无需退出即可调节系统沉浸度、已有Guest继续运行及窗口恢复；再在Progressive调到中间比例换景，确认比例保留。失败、快速重选、窗口内容及短暂过渡仍待手测，0%对全部Stage实体的既有限制不在本轮改动范围。

## Full新窗瞬时轻顿控件初始化静态交付

2026-11-05，P6-039/P6-049。用户复验单窗更新范围收窄后确认卡顿明显减弱，但新窗出现瞬间仍轻顿；原故障保持开放，没有残余轻顿的新Trace。本批继续静态减少创建路径：拖动条与两角标借用Scene持有的两张精确尺寸Mesh，独立Surface/材质保持，每窗口不再重复创建三张控制平面；私有HardwareRenderer和RenderNode在原串行队列首次实际绘制时构造并在同队列退役，Host共享Compose节点仍由Main捕获/提交。依赖、关闭前未绘制路径及未证明项见[实现依据](full-stage-frame-pipeline.md#新窗瞬时轻顿的控件初始化修订)。

加载Linux工具链与Java代理，assembleDebug、checkModuleBoundaries及spatial-window-host的compileDebugUnitTestKotlin通过；首次dex中间目录删除失败后，确认没有并行Gradle包装进程并重试成功，没有清数据或启动应用。javap静态确认绘制器/私有节点的构造在render方法，控件构造及关闭方法不再分配/释放Mesh；统一尺寸常量保持原显示和碰撞规格。规格只编译，未执行JVM或设备测试，本批没有编辑Compose UI或视觉样式。

最终Debug APK SHA-256为797a367f05ad2faaa6e09beef4ce68d75a5930cb18e4d7a2d132cadb5ae8d580，94198238字节；经固定快照scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch保留数据安装成功，设备操作沿scripts/adb-linux.sh。未主动启动应用、Guest或窗口，未采Trace、截图、注入输入或运行测试；此前一次动态授权不扩展到本次。运行与性能待用户手测：按原入口开窗时的剩余轻顿、拖动条与角标首次显示、控制反馈及原羽化保持。实际增益未量化，不写故障已解决；Release及G0～G6不变。

## Full单窗更新范围收窄静态交付

2026-11-05，P6-039/P6-049。按[动态定位](#full新窗全局卡顿动态定位)的App Main重组/遍历证据，用户要求实施收窄单窗变化的影响范围。本批根组合只观察附件成员与显隐结构，尺寸/阶段/Popup/动画布局依赖改由SDK update读取；现有正文、标题分段、附属面板复用稳定内容函数，所属标题文本单独投影去重，按钮及Host阻塞状态按窗口派生。挂载继续完整计算布局，只写实际改变的实体变换/显隐和父节点绑定，并仅对变更叶立即同步；原Main线程捕获、真实commit、GPU/fence、精确命中及Stage逐帧同步保持。实现、官方依据与缓存清理见[静态实施](full-stage-frame-pipeline.md#单窗更新范围收窄的静态实施)。

加载scripts/lib/linux-common.sh并配置Java代理后，bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries :spatial-window-host:compileDebugUnitTestKotlin --console=plain通过；规格只编译，未运行JVM测试。四份改动Compose源码的定向SpatialUI样式检查0错误/0警告，TODO及diff检查通过；没有新增视觉、颜色、材质或组件规格。SDK为BOM6.1.9，工程未提供.pico-env.json，中文llms读取失败后使用版本匹配的公开API文档及编译核对。

固定Debug APK SHA-256为8b697d871762728802359e0aad3d4e43965dc54fba81ad03b368d14236954520，94196202字节。使用scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch保留数据安装成功，设备操作沿scripts/adb-linux.sh；供给沿用当前Debug本地testing与已发布固定环境成品清单，本批没有变更Linux环境或应用包。此前授权的一次动态复现已完成，本次未主动启动应用、Guest或窗口，未注入输入、采Trace、截图或执行主机/真机测试；Android Release不在范围。

待用户手测：在Full保留可观察的已有窗口，经正常应用中心打开Firefox，确认原新窗加载时其它窗口的停顿是否减轻、新窗正文和标题完整；按正常使用检查缩放后内容/输入恢复、最小化再恢复，以及所属菜单或附属面板的定位和淡入淡出。不要求批量开窗或追加完整矩阵。仅编译及安装成功不代表原卡顿已解决；运行行为、实际像素和性能均待验证，Release及G0～G6保持原状态。

## Full新窗全局卡顿动态定位

2026-11-05，P6-039/P6-049。用户报告Shared打开Firefox正常，Full新窗刚加载时其它窗口一起卡顿；本会话授权一次动态测试后，Agent在已运行Full/单PRoot/Smithay中，经应用中心原StoreController启动Firefox一次并有效采集30秒，用户确认“看到了明显卡顿”。设备为Swan/B3110、PICO OS6.2.0、Android16/API36，固件build为20261030112520，Spatial BOM6.1.9；Debug APK SHA-256为563b42b47579bf3330c32c917bbab75a89991d2c2bd941b367e45d4637e931ee。没有Shared同期对照、应用重启、清数据、Release或额外开窗矩阵。采集准备阶段前台perfetto进程就绪判断错误，产生一段未开窗录制；修正为查询真实服务状态后才执行唯一一次Firefox复现，准备段没有用于归因。

有效Trace SHA-256为aef542c097c1f060be65b40c0d501510ee7108b05ec55da1211b048e6cabd106，218886284字节，时间范围13525881070256～13555821644307ns。正常打开请求在设备uptime13530.16s发出；调用回执为Command:TimedOut，但采集结束时同一新窗已有真实contentFrame、1973×1350目标及targetsCreated=2，不能把该回执写成未出窗或单独证明失败。用户实际确认本次原故障出现。Trace同时有7次真实鼠标释放，不能把整段所有慢帧归为开窗，也不能推导Firefox或任一应用的固有性能。

手工按upid3/utid7绑定当前App Main，排除嵌套resynced doFrame后，外层2023帧平均7.413ms、最长96.627ms，37帧超13.89ms；20个有工作区composition的帧平均60.061ms、19帧超预算，其它2003帧平均6.887ms。代表帧495807从13534542501398ns开始，持续96.627344ms，其中Running73.291ms、Sleeping18.598ms、Runnable合计4.737ms；Recomposer重组18.742ms、后续traversal65.351ms，后者含15次View绘制、11次measure和10次layout。另一开窗附近279190帧92.251ms，重组15.412ms、traversal64.293ms。父子耗时不重复相加，draw计数不等于独立窗口数量，也未证明全部旧附件均被重建。

当前主要已量测机制是共用Main上的工作区/附件UI更新放大，Stage tick也在该线程，足以牵连已有窗口的场景更新；具体是哪项状态反复触发仍未单独干预确认。已沿Binder flow核对WMS服务端，代表调用约1～2ms，最长帧23次Binder共5.081ms，未见服务拥堵；相关GC暂停重叠最大0.044ms、最长单段Runnable0.380ms，不足以解释主要长帧。ss.host.sync全段峰8.915ms，在37个超预算Main帧内仅一次0.404ms，没有支持它主导本次70～96ms帧的证据。建议优先静态收窄窗口/面板观察范围及Attachment更新事务；不据此修改Guest、保护配置、画质、fence或RenderNode Main所有权。

工具边界：复用PICO CLI0.6.1/public、Profiler0.2.1及既有Trace Processor；doctor仍报告全局PICO_HOME/SDK发现缺项，项目ADB实际可用，未repair或更新。自动Spatial probe因缺OpenXRClientSpatialDetailFrameTime失败；复用其已加载会话通过pico-cli perf trace query核对身份、Main帧、服务端、GC及调度，纳秒字段CAST为TEXT，未直调trace_processor或伪造诊断表。实际无Spatial track_event切片、OpenXRClientSpatialFrames及gpu_slice，不能认定唯一最终根因或排除并存GPU/Runtime压力；PerformanceKB未暴露，没有KB交叉核验。Trace stats没有error/data_loss条目。报告包含App、Spatial、Binder、Memory及CPU调度五项同窗分析和机器分类，完整结论保留上述缺证据边界。

收尾：测试窗仅按本次稳定ID经正常xdg close请求关闭，保留其它现有窗口；没有停止用户会话或清除数据。全部设备命令经scripts/adb-linux.sh，分析只操作本轮CLI会话，不关闭其它会话或共享daemon；远端自有Trace精确清理。未改产品代码、构建或安装，本轮为故障定位而非修复验收；后续修订及复验仍开放，Release及G0～G6状态不变。长期依据及修复方向见[渲染链路](full-stage-frame-pipeline.md#新窗口加载期间的全工作区卡顿排查)。

## Full Stage最远距离调整为15米静态修订

2026-11-05，P6-039。用户要求窗口最远距离由8米调整为15米。ModelWindowLimits.MAX_DISTANCE_M统一改为15f，鼠标拖动、按住移动柄滚轮调距、手势径向推拉、释放惯性、超限Placement首次恢复及距离尺寸补偿均沿已有公共上限生效；最小距离.45m、默认生成距离1.75m、固定基准距离尺寸曲线和现有切向惯性保持，未修改用户拖动条样式。既有外界碰撞测试的起点改用公共上限，避免仍在8米处测试外界；历史8米版本Trace结果保留，不作为15米版运行证据。

已完成Debug assembleDebug、checkModuleBoundaries、spatial-window-host的compileDebugUnitTestKotlin及TODO/diff静态检查；本轮只编译规格，不执行JVM或设备测试。固定Debug APK SHA-256为563b42b47579bf3330c32c917bbab75a89991d2c2bd941b367e45d4637e931ee，94165022字节。通过scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch保留数据安装成功，设备操作沿scripts/adb-linux.sh；未自动启动、开窗、采Trace、注入输入或运行Guest，Android Release及G0～G6不在本轮范围。

Spatial SDK保持BOM6.1.9，无新增SDK接口或依赖；官方中文llms.txt本轮网络读取失败，复用已有版本匹配的项目实现及固件证据。本项是产品距离策略变更，不宣称系统原生上限为15米。运行未验证，交用户手动打开后确认鼠标、手势及柄上滚轮能越过原8米范围并到达15米；远处尺寸/命中同步、松手滑动自然且不超新边界，拉近后恢复原尺度。旧版重复拖动获验收不代替本版极远处或多窗/长稳验证。

## Full Stage重叠角标与拖动条优先静态修订

2026-11-05，P6-051。用户报告Full Space鼠标或视线接近多个下角缩放控件时同时高亮，且角标覆盖拖动条反馈；要求拖动条优先，以及从窗口A正文或附近进入重叠区域时只突出A。Agent仅静态分析、修改、Debug编译及保留数据安装，没有启动应用、Guest、开关窗口、注入输入、截图或运行主机/设备测试。

原实现逐窗口独立计算接近状态，角标遍历还会覆盖DRAG选择；现由ModelControlHover在Scene统一选择当前来源的一项控件，拖动条优先、重叠角标沿进入窗口归属保持，鼠标每个被接受的实际样本更新、获权注视沿现有显示帧更新。失选角标同帧清除视觉淡出残留并退出实际碰撞，拒绝失选角标迟到事件；按下即保留控件，已捕获拖缩不被其它接近目标抢占。移出、来源切换及生命周期清理短期ID状态，不记录位置轨迹。规则、官方依据和未验边界见[控制反馈设计](full-stage-control-input-coverage.md#拖动条优先与重叠角标的进入归属)。

加载scripts/lib/linux-common.sh及Java代理后，bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain通过；git diff --check及python3 scripts/check_todos.py通过。最终Debug APK为SpatialStudio/app/build/outputs/apk/debug/app-debug.apk，SHA-256为563b42b47579bf3330c32c917bbab75a89991d2c2bd941b367e45d4637e931ee，经./scripts/install-linux.sh --configuration Debug --no-launch保留数据安装成功，未授权清数据或Release。有效供给仍为既有Debug本地testing及固定环境成品清单，本轮不改供给、Guest环境或软件包。

待用户手动启动：分别从A、B窗口内部移入同一重叠角标区，确认仅所进入窗口角标亮且操作一致；进入拖动条范围立即关闭全部角标高亮；移出再从另一窗口进入能重选，静止不跳选；缩放按下后越过其它窗口仍操作原窗；鼠标/眼手切换、最小化和关闭目标无残留，单窗左右角、原拖动及缩放后正文恢复保持。运行行为与性能未验证，原置顶层序及距离例外仍按既有待验范围交接，Android Release及G0～G6状态不变。

## Full Stage鼠标边界惯性与松手长帧动态修复

2026-11-05，P6-039/P6-049。用户明确授权动态推动确认，并两次确认准备好；本轮仅两次约30秒Trace，首次定位、修复后一次同范围复验，用户通过正常入口手动打开并拖动现有Full Stage主窗口。Agent未自动启动、注入输入、截图、创建Guest窗口或清数据；复验用户反馈“这一次好像没有出现卡顿问题，我连续操作了十几次都是有效的”，达到停止线后不追加测试。现有拖动条样式保持。

目标为PICO Swan，Android16/API36、PICO OS6.2.0，fingerprint为Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/20261030112520:user/release-keys；Spatial SDK BOM6.1.9。首次诊断Debug APK SHA-256为bac7b367162b1f21d61441c5569d0ff378c8bc98fecad9e06aeb23a593efb167；最终固定Debug为560cce3c830a6ad681b7a9afd38b27adaa6c051104538bceb0d8d8d495d08754、94125962字节，安装后及复验中核对已安装包SHA一致。身份与会话机器状态只保留于项目忽略的tmp，不进入Git。

首次保留9个End均启动惯性，速度12.154～20m/s（原始快照最高49.522m/s，经20m/s上限处理）；6次约60～145ms后以BOUNDARY停止、2次自然衰减、1次下次抓取前未结束，无取消或释放低门槛。源码确认旧硬界任何裁剪都全速清零，球面纯切向第一步也被截停；原生固件是软界SmoothTo回归。产品保留.45～8m，只消除指向禁区的法向速度、保留切向.9衰减，完全阻塞或低于.01才停，2m/s不再对触界剩余速度重判。这是硬边界适配，不宣称原生软界完整复刻。

另有9次End后100ms内35.080～53.111ms的App doFrame，主要为Running中的重组/布局；同窗stage.tick约3.27～3.76ms、endSpatialFrame约.46～.90ms，不支持把共性问题直接归为GPU或SDK帧尾。现将mouseControl指针图标读移到Modifier.composed，补PicoTheme内容组合计数，限定高层重组传播。固件、公式、官方Compose依据和证据分层见[鼠标专项](full-stage-mouse-native-motion.md#两轮动态定位与修复)。

最终Trace保留8个End均成功启动；5次自然衰减、3次被后续抓取或Trace尾截断，无BOUNDARY/取消/低门槛。7/8次释放窗口最大帧6.688～7.088ms，1次仍为70.238ms，含重组/布局、销毁及约9ms HWUI同步等待，具体对象及下游等待未闭合。新增边界计数均0，未实际触界，不能据无BOUNDARY终止宣布真机8m切向滑动通过；前后速度及初始窗口距离不同，也不能把改善唯一归因于Modifier隔离。

两次Trace使用32MB环形缓冲，overwritten bytes分别56688640和65273856，并有discarded chunks/patches；9/8是保留窗口内标记数，不是完整30秒总操作数，不能与用户所述最初几次按序对应。完整Runtime/OpenXR/GPU诊断表未具备，性能KB未暴露，仅以实际SQL及源码作有范围结论。HTML报告已从专题与汇总生成，概览指标因缺少OpenXRClientSpatialFrames留空，不伪造总体Late/Miss。报告及原始SQL保留项目tmp/fullstage-mouse-boundary/的本轮时间戳目录，第一次数据归档到其performance-data/before-run/。

检查：授权内定向JVM共28项（边界7、原拖动10、速度采样11）全部通过；assembleDebug及checkModuleBoundaries通过。部署使用scripts/install-linux.sh --configuration Debug --apk <固定快照> --no-launch，保留数据成功；设备采集、拉取、身份核对及精确删除自有远端Trace均经过scripts/adb-linux.sh；现有pico-cli perf会话仅本地SQL分析，结束关闭两个自有会话，不停止共享daemon。没有Release构建/安装或全窗口矩阵，G0～G6与其它任务保持原状态。用户重复拖动体验本轮已通过；实际8m触界、独立70ms峰值、多窗/长稳和Shared同期对照保留待验证。

## Full Stage置顶统一层序与近距离例外静态修订

2026-11-05，P6-051。用户报告置顶仍被普通窗覆盖，要求先保证通常置顶优先，再允许普通窗明显更近时遮挡，并双向渐隐/渐显。旧版默认置顶没有通过该反馈；Agent本轮未自行复现或采集设备数据。当前底条动画及交互模式要求保持，不扩大为已验收。

静态确认旧普通/置顶显示叶分别使用欧氏归一和投影抵消，置顶槽按层数减半；整family从15%渐显还会在过渡中透出普通背景。现由ModelWindowLayers统一全部实际GPU叶的正投影槽和线性安全间距，结合叶中心范围处理异步头部轴误差；环境参考同帧最大虚拟距离，不移动真实窗口。普通层带保留物理远近及原聚焦羽化，置顶继续不发送/接收羽化。

普通窗只有同时近至少0.8米且距离不超过置顶60%才获例外，距离差不足0.55米或超过70%退出；这些是待调校产品初值。多个置顶按聚焦顺序保留，只连续跨过满足距离条件的层，不跨受保护置顶层。输入的跨层差集在过渡中点跟随前景，同带普通差集及已有捕获不改派，避免看见与点击不一致。

ModelWindowStack保留base层序，用引用原网格/材质及实时SurfaceRenderTexture的零输入视觉子叶320ms渐显，完成再提交层序，退出例外时以置顶窗渐显覆盖普通窗；反向从当前贡献继续。正文、标题、附件及控件共同使用，不建立新Surface、截图、Guest呈现或CPU像素路径。尺寸目标替换同步refresh过渡组件、保留旧目标两显示帧退役；隐藏/关闭/暂停释放相应过渡和引用。只影响显示与跨层命中，单PRoot、Smithay及GPU主路径、返回、底条拖动和系统模式门控保持。

资料、投影界限、保守多置顶规则及完整边界见[窗口层序设计](full-stage-window-stacking.md)。SDK BOM6.1.9不变；官方中文索引本轮返回HTML、直接中文页面不可用，复用精确版本公开排序/Video/Model API及既有固件静态证据，没有查询未选定的全局知识版本、升级SDK或改系统设置。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，41项JNI导出一致；十三项相关规格仅编译未执行，覆盖默认保护、双阈值、滞回、无效距离、多置顶无环、普通深度、双向/反向/取消置顶过渡、成员退役及投影安全余量。TODO223项与diff静态检查通过，APK含新层序类且旧整family渐显类已移除。最终固定Debug快照94152762字节，SHA-256为6dc12560c92be4be0d949dc5914f5cfa4d069fc44718331a43f86f2116f0cfd2，install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch保留数据仅安装成功，返回INSTALL OK；沿用当前Debug本地testing供给。未启动应用/Guest/窗口、注入、截图或运行主机/设备测试，未清数据；Android Release及G0～G6不在本轮范围。

用户手动复验先确认默认：普通窗与置顶窗距离相近（如2.8/3米），即使普通窗更近、聚焦/拖动、新建、正文持续滚动或视频更新，都应保持置顶在前，正文、标题、菜单/附件和实际点击一致。再将普通窗移至约1.1米、置顶约2米，观察普通渐显覆盖；退至约1.45米时应由置顶渐显恢复。阈值附近缓慢来回、快速反向及持续拖动不能闪切、重启动画或丢捕获。双置顶互换焦点应平滑且不漏出普通背景；存在受保护置顶层时不得越层。另检查缩放/最小化恢复/关闭/退出、环境层序及半透明边缘的过渡叠加观感。真实排序、最终像素、舒适度和新增过渡绘制成本均未验证，故P6-051继续开放。

## Full Stage首次羽化准备静态修订

2026-11-05，P6-045/P6-048/P6-049。用户报告少数新窗口第一次羽化轻微停顿，随后顺滑；此前连续羽化修复的验收保持。本次曾允许一次信息收集，尚未执行采集即按用户最新要求取消，改为静态排查和实施；没有采集动态日志、启动/重启应用、开窗、注入、截图或运行主机/设备测试。

已加入Scene共享最多16个未分配碰撞备用叶，每空闲显示帧补1个；分配后保持同一成员身份直至销毁，不跨主体回收UUID；超容量仍完整精确拆分。占用shader按renderer复用；共享遮罩四个真实GPU pass按空闲请求逐步准备，使用evaluation同一个在途Job与原fence，真实结果优先发布，实际caster覆写scratch时重置未完成准备。已有真实caster结果直接持有其图像，不重复准备；额外持有最多一张256×224 FP16图像，Scene关闭释放。

Host保留原业务GraphicsLayer和现有显示目标，每目标最多3次真实中性saveLayer/DstOut合成及3种常用程序准备。中性投影z恒0，擦除量恒0；已真实提交首帧、可见、无待绘制且无实际羽化时才提交，同一目标只允许一个准备commit在途。所有录制/提交/退役仍在Main，不发业务onCommit、不改变appliedEffect或内容就绪，不新增Surface/窗口。捕获、拖动、惯性、缩放、标题条或羽化过渡、暂停/切换期间停止追加，准备失败停止可选准备，正常效果走原路径。Linux HB导入保留线程已current的同一EGLContext及Surface，未持有时才用原pbuffer；真实图像代际缓存和GL状态恢复保持。完整约束见[首用分析与实现](full-stage-feather-pipeline-review.md#新窗口首次羽化的初始化成本)。

SDK BOM保持6.1.9、Android16/API36、arm64；复用匹配SDK Main约束、Android HardwareRenderer/RuntimeShader官方说明以及固定Smithay0.7源码，未新增SDK或协议。羽化触发、优先级、精确投影、轮廓、扩边/模糊核和720ms过渡未改，两个Debug对照窗口仍只手动打开。

Debug assembleDebug、checkModuleBoundaries、窗口compileDebugUnitTestKotlin通过，规格只编译未执行；本轮Rust文件rustfmt与TODO/diff检查通过，41项JNI导出一致，APK签名及新增实现标记检查通过。全workspace格式检查曾被其它会话handlers.rs格式差异挡住，未改写该文件。最终固定项目内Debug快照94122038字节，SHA-256为5d35449768325d35858488ef676586a8c1e7ec704149785dac3f71ae2183524f，通过install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch保留数据安装成功，安装器返回INSTALL OK；沿用当前Debug本地testing供给，未改rootfs、补丁清单或签名方式。

这是静态交付，首次停顿的耗时占比和实际改善未量测，不能标故障已解决或全部首帧无停顿。请用户比较新建后第一次羽化、同窗后续羽化、关闭再开另一窗口的首用；检查羽化仍快速响应、整组形状与过渡保持，以及切换/关闭后无残留。用户立即拖动、备用未补齐、罕见多来源程序及新HB导入仍可能需要首次工作，不通过冻结输入或减少遮挡精度掩盖。未重新读取设备build，Android Release和G0～G6状态保持。

## Full Stage鼠标原生释放边界静态修订

2026-11-05，用户确认上一轮修订无效，并澄清“按住时顺滑，松手后突然停住”。这是本轮症状边界，原故障未解决；不将其误记为按住阶段普遍掉帧或恢复已通过。用户随后询问动态测试是否必要，此时未明确授权Agent采集、启动或运行测试。

复用同摘要WorldSpace的REA/IDA/IDAPython证据及SDK6.1.9字节码，静态确认End直接读取已存速度，不按末包年龄衰减，也不以UP位置重做onDragging。产品上一轮两项处理均不符：90Hz的5m/s快照经20ms额外年龄制动约降至1.79m/s，随后低于2m/s直接清零；变化UP也可能重算为低速度。已移除这两项，真实Move的速度快照与显示追赶仍分离，仅补尚未显示的真实Move，后续按既有帧dt积分。按住轨迹、当前标题条/细柄、材质、按钮和命中形状保持，依据见[释放对比与诊断](full-stage-mouse-native-motion.md#重复鼠标拖动偶发失去惯性)。

SDK静止包可能被Node层过滤，不能靠“没有回调”确认真实静止。当前仅在本次实际root显示位移进入原生float epsilon时清空旧快照，使用实际步长而非目标残差，避免远离原点时浮点ULP使收敛判定永久失败。原生2/20门槛及.9/.01衰减、产品.45～8m和取消/暂停/滚轮清理保留。新增停止原因只读属性及Trace标记，开启系统Trace才记录raw/used速度大小、样本年龄、取消及停止分支，不记录指针位置、输入或文件正文，不写逐帧日志。

最终Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过；十一项相关规格仅编译未执行。中途模块编译产物引用缺失，在重编spatial-window-host后完成全套最终检查；未以该失败结果标完成。APK静态确认主包com.zkwz.spatialstudio、新诊断计数、StopReason与当前标题条类存在，自定首惯性帧截断函数已移除。最终固定快照94027958字节，SHA-256为bac7b367162b1f21d61441c5569d0ff378c8bc98fecad9e06aeb23a593efb167；install-linux.sh --configuration Debug --apk <本轮最终快照> --no-launch保留数据仅安装成功，应用数据、供给及rootfs未改。

未启动/重启应用、运行Guest、开窗、注入、截图、执行主机/设备测试或采集本轮Trace，没有重读设备build；G0～G6及Android Release范围保持。已在项目忽略目录准备30秒单窗Trace配置及具体采集计划，尚未执行。建议用户手动做3次快拖松手及1次停稳松手，Agent在获明确授权后只采集并关联释放速度门槛、Cancel、边界/自然衰减与现有stage帧时间；一次定位、修复后至多一次同范围复验。真实停止分支、主观平滑度、静止包频率与Shared等价仍未证明。

## Full Stage底条统一动画与连续抓取静态修订

2026-11-05，P6-051。用户确认当前模式逻辑正确，但眼手展开动画不明显、整体过快，要求适当放慢，并确保细柄、过渡和展开后都可拖动。该确认限现有模式互斥行为，不扩大为置顶、其它模式或输入/恢复Gate通过；Agent没有自行复现或执行测试。

前版眼手展开为25ms指数响应，鼠标为55ms，静态存在两套速度；现统一ModelChromeMotion为320ms展开/200ms收起、三次缓出，离开550ms保持不变，没有新停留或点击门槛。原生按下即锁定当前值，HELD/拖动及底条按钮捕获期间暂停进度，松开/取消后从当前值续播，反向连续，模式退出/暂停重置旧时间线。模式通知和仅眼手获权注视门控完整保留，没有鼠标注视例外。

前版从细柄owner切到标题显示叶作为DRAG目标，首帧/低透明度及按下到正式拖动之间存在换目标路径；现只注册一个永久DRAG owner及其命中身份。细柄GPU叶和真实标题GPU显示叶均归该owner，只有视觉叶交叉淡入淡出；标题不再另建碰撞或二维输入，输入仍沿原ModelSpatialDrag。初始热区13×3.2cm，展开中央热区复用224dp标题物理尺寸，左右按钮互不重叠。按下冻结进度使捕获中热区不改，整个owner不设opacity=0或原生hover缩放；标题GPU帧未就绪时仍保留细柄视觉，不以空白输入盒代替可见内容。

ModelHostRaster标题显示叶使用永久owner父空间转换，排序仍用Stage绝对点；标题继承family透明度一次，避免与Pinned渐显叠乘。解绑先把显示叶移回Stage owner并禁用，再销毁ModelWindow根，避免组合延迟退役时访问已销毁子实体。UP、取消、失焦、最小化和销毁配对解除按下锁。现有共享PRoot、窗口身份、Guest呈现、羽化和模式来源保持。接口按锁定SDK6.1.9的[InteractableComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-interactable-component/index.html)及现有下角owner/视觉子叶模式核对，未引入新的私有SDK或系统调用；具体头显抓取仍待复验。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，41项JNI导出一致；定向样式检查0错误/0警告，TODO223项及diff静态校验通过。新增四项动画规格覆盖中间帧/时长、过渡按下冻结、收起抓取保持及反向/重置；只编译未执行。固定项目内Debug快照94027958字节，SHA-256为bac7b367162b1f21d61441c5569d0ff378c8bc98fecad9e06aeb23a593efb167，使用install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch保留数据仅安装，安装器返回INSTALL OK；沿用当前Debug本地testing供给。未启动应用/Guest/窗口、截图或运行主机/设备测试；Android Release和G0～G6状态不变。

用户手动复验：鼠标靠近及系统眼手注视时应看到相同、稍慢的展开/收起，模式互斥保持；分别在细柄、刚展开、展开一半和完全展开时按下并拖动，窗口应立即跟随，动画保持当时状态，松手后续播，不因目标替换丢失。检查连续按下/取消、失焦再回来、关闭/最小化恢复无冻结状态；左右按钮和标题拖动不冲突。实际帧动画、眼手/鼠标连续抓取及生命周期未验证。

## Full Stage鼠标重复拖动惯性静态修订

2026-11-05，用户报告相同鼠标拖动有时顺滑且带惯性、有时突然停死，并明确保留已改标题条/细柄样式。已按同摘要WorldSpace固件重新核对REA/IDA及IDAPython：移动事件保存位移/帧间隔速度，结束只应用原生2/20m/s门槛，逐帧.9衰减。静态确认产品逐帧重放缓存点以及同帧End额外追赶会覆盖速度，不能把显示补间视为新输入；原生函数、证据及未证明项见[鼠标分析](full-stage-mouse-native-motion.md#重复鼠标拖动偶发失去惯性)。

真实鼠标包现保存时间和当前显示状态的只读下一步速度快照，显示追赶不覆盖；不维护另一套可能落后的滤波位置。相同时间/位置去重，同毫秒不同末点替换同一采样区间快照，旧时间拒绝；UP保留最终位置并计入真实静止间隔。末显示只补剩余帧比例，首个惯性帧只积分释放后时间，取消/暂停/最小化及滚轮清除旧速度；眼手算法、原生参数、距离尺寸及产品边界保持。原标题条/细柄视觉、材质、按钮、展开和置顶逻辑不作本轮改动，Debug现有探针只适配时间参数，未运行它。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过；十项新增规格仅编译未执行。APK静态确认新速度采样/首帧计时类与函数及当前标题条类存在。固定项目内Debug快照94023882字节，SHA-256为754c1f7f3f1f55a9e4e575884b99231e2c084ca237d682ce63d8675065820e95；install-linux.sh --configuration Debug --apk <本轮固定快照> --no-launch已保留数据仅安装成功。沿用当前Debug供给和环境/场景清单，未改rootfs、补丁、发行配置或签名方式。

SDK BOM仍为6.1.9，缺少项目知识选择器，继续使用匹配官方中文llms/空间手势页面和锁定SDK证据；PICO CLI0.6.1的Doctor未识别现有项目工具链，报告自身PICO_HOME/SDK发现缺项，未安装第二套工具或修改配置。实际项目全局Linux工具链已完成Debug构建，部署遵循仓库设备脚本；CLI诊断不是应用运行或设备Gate证明。

未启动/重启应用、运行Guest、开窗、注入、截图、采集本轮运行轨迹或执行主机/设备测试，没有重读设备build；Android Release及G0～G6状态保持。交用户在细柄与展开标题两种入口重复快速横拖/斜拖并立即松手，检查惯性是否稳定；同时检查显示追赶后局部反向松手、按住停稳再松手、滚轮调整后继续拖动及取消/最小化无残余滑动。Shared逐包/实际帧率一致性、SDK偶发Cancel与全部急停唯一根因仍未证明，原故障保持待用户复验。

## Full Stage系统模式限定注视静态修订

2026-11-05，P6-051。用户明确报告上一版在鼠标模式下看向控制条也会展开，要求仅进入眼手模式时响应注视；此前绕过模式门控是Agent修订错误，不能解释为用户允许底条例外。保持眼手无需点击和25ms响应，但恢复整条反馈的严格模式互斥。未自行运行设备或复现。

已静态恢复目标固件WorldSpace/SpatialRuntimeService的真实模式信号：Settings.Global.spatial_interaction_model；3为gaze_pinch眼手、6为mouse，完整来源、方法、地址和摘要见[模式证据](full-stage-control-input-coverage.md#系统交互模式与注视互斥)。当前新增只读ContentObserver，进入/恢复读当前值，系统通知直接切换来源和提供者；已知模式覆盖残留输入来源，避免鼠标后必须先点击才能恢复眼手。仅眼手且获权时启动眼动，底条/正文/导航统一受限；鼠标及其它/未知模式禁止，切出眼手即时清除纯注视展开和保持计时，已有真实操作捕获保留。权限、暂停/退出清理及日志隐私沿原合同。

源码不写系统设置，不依赖鼠标静止、眼睛位置或固定超时猜模式。新增四项模式边界规格覆盖鼠标对旧Spatial事件的优先级、进入眼手无需按下、其它模式与未知值禁止注视；只编译未执行。最终Debug assembleDebug、checkModuleBoundaries及窗口compileDebugUnitTestKotlin通过，41项JNI导出一致，TODO/diff静态校验通过。最终APK SHA-256为d292aa46c0eeace25295bd41d38b5b7c742c4d8c33ffc9a46dc1c759baeb7066，从本轮Debug固定快照以install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK；供给沿用当前Debug本地testing。未启动应用、Guest、窗口、截图或运行主机/设备测试，未清除数据，Android Release及G0～G6状态不变。

用户手动复验两条边界：鼠标模式下把鼠标停在底条之外，扫视底条不得展开，普通按钮也不能响应眼动；切到系统眼手模式后不点击应用，直接看向底条应展开；再切回鼠标应清除纯注视展开。当前固件普通UID的键可读性、通知到达与真实模式切换效果尚未验证，不能据静态恢复及安装宣称通过。


## Full Stage羽化动态定位与命中池修复

用户验收：2026-11-05，用户在最新版本实测后明确确认“现在确实不再卡顿了”。本轮报告的首页/控制面板交叠羽化及周期性长停顿已获用户确认修复；该反馈不扩展为全部附件、Linux、多窗口或长稳性能Gate通过，也不独自解释入口HMD就绪超时。

2026-11-05，P6-045/P6-049。用户确认目标为主Debug包及当前PICO Swan、单次30秒Perfetto，并明确授权自主修复与动态运行；复现为拖动首页在其它区域顺滑，一出现控制面板羽化即卡顿。首个修订后用户继续报告一段顺滑、一段卡顿，故按新证据追加最小回放；未启动应用矩阵或两个Demo。设备B3110、Android16/API36、OS6.2.0 build20261030112520；SDK6.1.9/SpatialUI1.2.5，Debug/testing及单PRoot/Smithay/GPU主路径保持，无环境包事务或清数据，Release及G0～G6不在本轮。

原30秒真实用户操作Trace中，616次ss.hit.mesh_upload累计4084.068ms、峰14.955ms，其中约3753.448ms为Sleeping。759278686376ns锚点处于29.958ms主帧，初始同步Binder事务0.049ms、服务reply0.018ms已返回，Main随后Sleeping13.981ms，下一Runtime空间帧回调App Binder线程才唤醒；支持应用同步等待资源完成，不证明服务端拥堵、CPU多边形运算或GPU模糊为唯一原因。Host同步提交原累计780.890ms，异步遮罩评估不能与Main耗时直接相加。

命中修复：保留原投影、优先级、差集和四分之一像素签名，将剩余凸片三角化后按最长边高精确分为直角三角形；Scene只创建一次六顶点凸三棱柱，成员复用碰撞叶池，边界变动只写正缩放/旋转/平移。输入只将实际命中叶归一到自己的注册主体，不跨窗口改派，不暂停命中或降频。2项JVM测试涵盖2000组随机面积/边界和退化输入；真机初轮回放294次主体射线零差错，运行期Mesh上传已消失。

周期性停顿修复：池化版仍测到约16ms重组及28～33msmeasure/layout/draw。将chromeVisible变为派生布尔后，工作区重组降至9次，但显隐切换仍有74～91ms帧；进一步从ModelWindowLayout移除显隐观察，固定挂载标题条的可见性在Stage tick内更新，再同步可见叶/真实命中，逐帧opacity和原动画保持。最终30秒回放2158个呈现回调，861帧存在控制面板mask/previousMask，522次窗口主体射线检查零差错，错误计数0；Main depth0帧2154个，平均6.420ms、峰24.237ms，7帧超过72Hz约13.89ms预算。运行期Mesh上传及整工作区composition提交均为0；Recomposer常规回调最大0.353ms，无原显隐周期的70～90ms长帧。此为本轮机制复验，不是所有实体操作或所有负载无卡顿的保证。

最终最长24.237ms帧中Stage tick4.642ms、hit tick1.571ms，SDK Choreographer#endSpatialFrame19.022ms，其中Main Sleeping18.379ms后由Runtime Spatial_Main唤醒；该帧没有同窗Binder长事务，不能将此额外等待写为模糊GPU瓶颈。最终6次GC SuspendAll累计0.117ms、峰0.051ms，不足解释原长停顿；后台遮罩评估峰69.818ms仍可形成迟滞，P6-048/050继续开放。gpu_slice为空，没有逐pass GPU执行闭环；Runtime派生GPU平均时间不能替代此证据。

构建与安装：assembleDebug、checkModuleBoundaries、2项几何测试及静态检查通过，最终性能采样核心版Debug APK SHA-256为ea96a625a30ba2bd8647ab0609985f2642817e5b821da1310b7f390e7ac3f525，以install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据安装，采样后设备base.apk摘要一致；当前进程限定日志未见ERROR。随后按本轮明确授权正常启动、从首页与确认框进入Full，复用两个现有面板进行固定30秒鼠标目标/释放惯性回放并恢复原变换，不创建Linux/第三方窗口；池化首轮曾有用户额外打开的Host窗口共存，后两轮只有两面板，故总体数字不作等负载收益百分比。每秒主体射线审核本身有诊断负载，回放不是实体鼠标或手势自动验收。

采集及分析命令类别：经项目adb-linux.sh的pico-cli perf trace record --duration 30 --pbtx default、pico-cli perf trace load/query、本包Debug状态及有界回放入口；全部本轮证据位于项目忽略目录tmp/session-output-20261105-013347，含原Trace、每条SQL/JSON、分专题及HTML报告。CLI日志缓冲及后台perfetto客户端生命周期曾导致两次协调未启动回放，相应Trace明确只记静止、不算通过；最终同进程启动采样/回放，并由六个ss.probe.phase实证覆盖。空间截图含无关远程桌面正文，检查后删除，不分享或入库。临时设备截图精确清理，所有回放已结束并恢复位置。

最后交付只追加Debug回放收尾释放引用：结束时只保留JSON元数据，释放旧Scene/Activity引用，并跳过已注销窗口的变换恢复；渲染和输入修复不变。Debug/模块/2项几何测试及静态检查再次通过，94,010,970字节APK SHA-256为d7d629215c23846ff7e0bb00de26eff63a063363ec932e041c7836f4aeadc555，已保留数据--no-launch安装。该最终版本正常入口复查遇到HMDTrackingProvider PENDING/SUPPORTED且无样本，8秒后回到Shared，未进入回放；只读设备为Awake/亮屏，尚不能证明实际佩戴或追踪链路就绪，已询问用户并停止原样重试。性能采样结果属于上述同渲染核心版本，不能把最后Debug收尾版的入口复查写为通过；不使用零初始姿态或降低就绪门槛绕过。

调试入口独立复核：Debug Provider仍受既有DUMP保护，不进Release；固定30秒只选择现有首页/控制面板，不接受任意位姿、文件正文或窗口创建，只有显式请求才启动，无启动钩子，保留元数据及射线计数。作为后续同场景回归入口维护，常规安装不触发。Trace标记只在Android Trace启用时生效，名称固定，不写逐帧磁盘日志；入口追踪诊断最多4次元数据，不记录头/眼位姿。入口曾因hmd_sample超过8秒超时，后续同诊断版一次正常约3.9秒进入；不据此宣称日志导致或已永久修复追踪就绪问题。

后续验收：原羽化卡顿已获用户确认修复；附件、手势、多窗口及长稳继续待验，羽化范围/显隐曲线与指针实际平面仍遵守原契约。本轮确认应用侧两条长停顿机制，尚有少量SDK帧尾等待与后台遮罩新鲜度成本，不把有限回放写为完全达到原生Shared。


## Full Stage底条注视无需点击静态修订

2026-11-05，P6-051。用户报告眼睛看向底条响应仍不及时，似乎需要先点击一次才出现，明确要求手眼模式只看过去即可展开；未确认前版注视修订通过。本轮不自行复现、启动、截图或采集设备数据。

静态路径明确：workspaceInputSource在Pointer后只接受明确空间按下/拖动切回SPATIAL，syncEyeTracking同时在Pointer停掉提供者，而底条tick也按同一来源丢弃视线。这让纯视觉接近继承了点击切换门槛，实际设备是否还存在其它追踪因素待复验。现获权且Full前台即保持EyeTrackingProvider真实回调，读数继续核对STARTED/SUPPORTED；底条空闲纯视觉接近独立于输入来源锁存，无点击或停留门槛。注视展开指数响应从55ms改为25ms，鼠标、收起及550ms离开保持不变。

普通按钮/导航/缩放角仍使用当前输入来源；底条注视只改变自身视觉状态，不将来源改成Spatial、不抢焦点、不点击或向Guest注入鼠标。UI按压、Guest、模型拖动或触控板有捕获时暂停该独立注视入口；暂停、失权、退出移除监听并清理样本，眼睛位姿不记录或持久化，不用头部朝向替代。权限请求仍沿用原流程，没有新增弹窗。该版引入了错误的底条模式例外，用户后续明确否定；当前以[系统模式限定修订](#full-stage系统模式限定注视静态修订)为准。

资料复用本会话已联网读取的官方[视线追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_视线追踪.md)及[DataProvider状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_追踪_dataprovider-使用说明.md)；BOM6.1.9/SpatialUI1.2.5不变。只在已授权、支持且有效样本存在时计算真实视线，不承诺权限未允许或追踪不可用时也展开。当前合同见[组件设计](immersive-workspace.md#底部标题条与置顶)。

最终Debug assembleDebug、checkModuleBoundaries与窗口compileDebugUnitTestKotlin通过，当前41项JNI导出一致，TODO/diff静态校验通过；未执行主机或设备测试。最终APK SHA-256为8866575572c13b33a5277cf0b50b30945e644c8112516d5fa629d056dd452f07，从本轮Debug产物固定快照，以install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK。应用供给沿用当前Debug本地testing，未启动应用或Guest、未截图、未清数据。Android Release及G0～G6状态不变，既有置顶/拖动/切页修订保留而未据此记为复验通过。

用户手动检查：已授权情况下启动进入Full，手和鼠标不点击，直接看向底条应迅速展开；用过鼠标后，松开全部按钮并看向底条也无需先点一次。普通按钮不因鼠标模式下的扫视同时高亮；正在拖动/点按/触控板操作时，扫视其它窗口底部不应抢占当前操作。实际时延、捕获边界和整体开销仍待用户确认。

## Full统一面板样式增强静态交付

2026-11-05，P6-039。用户确认前版轻透材质方向正确，并要求增强、整体替换同类组件及形成可调用的统一样式。材质实现移至窗口模块公共层WorkspacePanelStyle.kt：公开Modifier.workspacePanelBackground(shape)及rememberWorkspacePanelBrush()，所有既有管理主板、侧栏/确认框、默认弹层、消息、恢复/环境面板和标题条继续经同一入口；自绘导航也改用公共画刷入口，不再直接构造材质。

背景alpha从242改为230/255，约9.8%透色；上/中/下颜色为#E6D9E0E6、#E6CAD2DA、#E6BFC9D2，以45%高度作平滑过渡，并加入峰峰1.5/255的固定局部像素颗粒。每面板remember RuntimeShader/ShaderBrush和尺寸缓存，颜色使用layout(color)/setColorUniform，结果按alpha预乘；Android16官方RuntimeShader源码已联网核对。颗粒没有时间输入，程序无纹理采样、循环或三角函数，没有新增Surface、离屏pass、场景渲染或刷新时钟；只绘制背景，不改文字、点击和原整组羽化/opacity。此为近似，不是实时背景模糊或系统Vibrant等价。

Debug assembleDebug、checkModuleBoundaries、主机Skia144.1的shader静态编译及定向样式检查通过，样式0错误、2条既有Main.collectAsState警告；Skia只编译程序，没有绘制或创建GPU上下文。固定Debug成品93,986,898字节，SHA-256为1b1ca28395eb1155b3b6411e3be89acc7099236d41210c48c8a79e8ca48da433，APK静态核对包含公共样式入口；经install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据仅安装，未启动、重启、截图、注入或执行主机/设备测试。供给沿用Debug/testing，未触发下载或环境初始化；Release及G0～G6不在范围。

待用户手测：在同一虚拟环境对照主面板、分类/设置侧栏、确认框、导航和标题条，检查约10%透色、柔和层次及细颗粒是否合适，确认文字可读、圆角干净、移动时颗粒不过分显眼且原羽化正常。前版“方向正确”不证明本增强版的观感、闪烁或运行成本通过。公共调用及以后复现组件的规则见[样式指南](../guides/SPATIAL-PANEL-STYLE.md)，算法范围见[材质说明](full-stage-system-glass.md#当前轻量材质)。

## Full面板轻透材质静态交付

2026-11-05，P6-039。用户明确不再为少数内置面板重建系统玻璃输入，要求简单、略透明的相似观感。Full管理页、导航、分类/设置侧栏、详情返回浮窗、对话框、默认Popup及消息底板、恢复/环境面板和展开标题条统一采用WorkspacePanelMaterial：#F2D2D8DE至#F2C6CDD4纵向浅灰渐变，背景alpha242/255，约5.1%透色。此为静态磨砂观感近似，不是真实背景模糊或动态Vibrant；Shared原生分支及应用正文配色不改。

画刷按面板remember，不在不同尺寸间共享ShaderBrush缓存；复用原背景绘制、Surface、排序及整组羽化/opacity，没有新增背景捕获、场景渲染、Vibrancy图、离屏pass或刷新时钟。固定业务底色、明确关闭材质及显式消息背景继续按调用方配置。静态工作量较小，GPU时间和实际观感没有测量，不承诺毫秒、帧率或与系统逐像素一致；依据见[材质说明](full-stage-system-glass.md#当前轻量材质)。

最终Debug assembleDebug和checkModuleBoundaries通过；定向样式检查0错误、2条既有Main.collectAsState警告，新材质没有新增警告。固定成品93,976,858字节，SHA-256为44474a835ccda43dcf1a0f858f0d0511c5eb1d0bfa9e17c63542309cc3ad687e，APK静态确认包含材质类与画刷方法；经install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据安装并返回INSTALL OK。供给沿用当前Debug/testing配置，未触发下载、初始化或环境更新；未启动、重启、截图、注入或执行主机/设备测试。Android Release及G0～G6不在本轮验证范围。

待用户手测：进入Full查看管理页及应用中心/设置侧栏是否仍过白，确认约5%透色、文字对比度和圆角；按正常操作打开确认框、默认浮层及标题条，核对色调一致和既有羽化。切回Shared及恢复Full后确认面板正常，实际相似度与流畅度保持待验证，不要求批量开窗。

## Full Stage置顶投影排序与标题拖动静态修订

2026-11-05，P6-051。用户确认当前置顶羽化隔离符合预期并要求保留，但双置顶窗A/B中聚焦并拖动A后，释放仍被B覆盖；要求交叠换序有渐隐渐显。另报告展开底条只能鼠标拖动、眼手无法拖动，以及首页点击顶部导航切页会让底条短暂展开。以上为用户实际反馈，Agent未自行复现或采集设备数据，前版对应项目不能记为通过。

静态核对SDK6.1.9官方排序API与[既有固件证据](full-stage-environment-layering.md)：排序先沿sortingForward投影，前版以欧氏距离抵消偏置在离轴拖动时不成立。现仅对置顶叶使用当前HMD前向投影抵消原深度，按同一持久优先级分配正投影槽及子层偏置，所有参考保留在观察点前，真实位姿不变；捕获期间拒绝其它窗迟到激活，正常释放后保留被拖动窗口的激活顺序。该数学问题是确定的静态差异，但用户设备层序故障是否全部来自它仍需原操作复验。官方[SortAsUIElementComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)只承诺偏置及直接实体作用域，不据此宣称所有运行时排序已验证。

置顶隔离合同保留。新前景与原前景窗口投影相交时，新增220ms平滑渐显，从15%至完整，重叠处旧前景贡献随新前景透明度平滑淡出；旧窗自身保持完整，不让未交叠部分闪退或最终保持半透明。非交叠和同一已置顶前景重复聚焦不触发，进行中的反向切换不重置该窗进度，隐藏/取消置顶/退出清理。进度共用于Linux正文/控件根和Host真实显示叶，仅写已有opacity，不回到羽化组、不生成新遮罩或重新呈现Guest。15%起点用于保持眼手目标仍可见，参数及实际观感待用户确认。

展开条改为左88dp、标题224dp、右88dp三个稳定附着面板，视觉拼成原400×48dp圆角条。原细柄在完全展开时opacity为0，原生眼手选择与鼠标物理命中并不等价；现由标题的真实可见GPU实体注册原生DRAG，排除二维ModelUiInput运输，直接复用原ModelSpatialDrag，左右按钮使用互不重叠的原生命中范围。标题真实GPU首帧就绪后停用细柄热区；若已从细柄开始抓取，保持它的视觉、实体和命中至释放，再允许展开，不在手势中更换目标。没有新建WindowContainer或全场输入盒。

底条展开保持原来把所属窗口任意UI捕获都计入，首页顶部导航按下即可触发；现只接受底条自身按钮捕获或真正窗口拖动，正文、导航及缩放角不承担展开触发。鼠标接近位置只由真实进入/移动/滚动更新，按下/释放不覆写，以免局部点击样本被当成新空间位置。授权视线及鼠标来源互斥、权限和生命周期保持。

最终Debug assembleDebug、checkModuleBoundaries及窗口compileDebugUnitTestKotlin通过，当前41项JNI导出一致；定向SpatialUI样式0错误/0警告，TODO与diff静态校验通过。新增四项规格覆盖离轴拖动投影深度、头显轴/正深度、重复聚焦动效及隐藏清理，只编译不执行。未运行主机/设备测试、启动应用或开窗；Android Release及G0～G6不在本轮验证范围。

最终Debug APK SHA-256为a8c3e12b2b20bf0e84adccecaa47b02a6a0b89d4831342c6f18204a6bd5166bf，由本轮assembleDebug产物固定快照，通过install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK。应用供给沿用当前Debug本地testing配置；未清除数据或改变用户环境，不把编译/安装成功记为层序或眼手问题已解决。

用户手动复验仅需本轮受影响路径：两个置顶窗交叠，分别点击/拖动A和B至离轴位置再释放，最近操作窗应保持在前，输入目标与显示一致；切换时旧前景平滑让位、新前景渐显，快速反向切换不闪跳，原羽化隔离保持。分别用眼手及鼠标抓住展开标题，确认移动/推拉/释放与按钮互不冲突；从细柄抓取也不应中断。首页顶部导航连续切页、点击正文及窗口缩放不应再无故撑开底条，真正靠近底条仍正常展开。实际效果、输入及持续稳定待用户确认。

## Full Stage羽化链路分离与共享轮廓静态交付

用户随后实测反馈羽化卡顿仍未解决；该批优化不得记为性能通过，用户本次运行成品完整摘要及分段耗时未提供。进一步静态判断与优先级见[瓶颈排序](full-stage-feather-pipeline-review.md#用户复验后的瓶颈排序)，没有新设备采集或Agent复验。

2026-11-05，用户要求实施[全链路审查](full-stage-feather-pipeline-review.md)中的渲染组织改造。Host保持原Compose宿主和真实正文drawWithContent，Stage效果帧复用GraphicsLayer，最终节点录制前合并最新请求，整体alpha由可见叶opacity承担。Linux使用v5共享caster代际/FP16 HB/行主序投影矩阵，Native跨接收者及新旧态复用EGLImage，常见路径省去接收mask烘焙；当前/旧态每侧超过三个来源时仍完整GPU聚合为identity样本，不丢来源。补来源租约和等价描述释放，防止缓存退役关闭仍需发送的HB。

Stage在推进遮挡后统一发送本帧效果；Calloop控制消息本批只安排一次idle，合并每窗口最新状态呈现，纯效果不等待独立16ms维护timer。Guest frame callback、后台节流、真实内容FBO及首帧/尺寸确认语义保持；命中几何、触发阈值、扩边、模糊核与过渡曲线未改。直接投影去掉一次接收栅格的重采样，细微边缘数值差异未验。四pass真实fence、整批GPU关系发布及整窗输出仍存在；最终Stage ShaderGraph纯GPU遮罩接入未闭合，未承诺达到原生流畅度。

已通过Debug assemble、checkModuleBoundaries、窗口模块规格源码编译、定向Rust格式和diff检查；JNI导出完整性由APK构建检查。GLSL100正文/无alpha/调试/外部纹理四种实际shader变体经Khronos glslang16.2.0静态编译通过，没有创建GPU上下文或运行绘制。成品90,729,571字节，SHA-256为af4c688185dcf357a5714f3f0fd7ecaea199768d3942b476e968fbb2159e3779；以install-linux.sh --configuration Debug --apk <本轮固定成品> --no-launch保留数据安装，返回INSTALL OK，未启动、重启、截图、注入或执行主机/设备测试。Release与G0～G6不在本轮验证范围。

待用户手测：在控制面板手动打开两个动画对照窗，分别拖动Host/Linux使羽化持续变化，观察拖动响应与正文动画；切换前后优先级核对生成/消失过渡、整体透明与实际鼠标平面；检查首页及播放器正文/附件、暂停后的静止内容和滚轮/悬停；按正常使用需要检查多来源、缩放/最小化恢复及退出重进，不要求短时批量开窗。用户确认该批未解决原卡顿；实际像素、时序及持续稳定仍未补证。

## Full Stage注视底柄与置顶羽化隔离静态修订

2026-11-05，P6-051。用户确认鼠标接近底柄会展开，但手眼模式下眼睛看向底柄没有放大，并要求最小化改为下划线；置顶调整为完全脱离羽化，多个置顶窗按最近聚焦直接遮挡。该反馈不能据前版编译或安装记作注视通过。本轮没有自行复现、启动或采集设备数据。

静态确认底柄的chromeNear原已包含授权视线，但hoveredControl只消费鼠标，手眼来源缺少同一悬停放大状态；现二者统一消费当前来源位置。EyeTrackingProvider改用当前会话DataListener样本，逐显示帧按STARTED/SUPPORTED读取，暂停/失权/切换Pointer/退出解除监听并隔离迟到回调，不模拟鼠标或使用头部朝向。官方中文6.1的视线追踪和DataProvider页已联网核对：Full Space允许实时读取，但仍需要运行时授权且数据可用；不能承诺所有状态始终有有效眼睛数据。用户原来的注视故障是否完全来自悬停状态或数据启动路径仍待复验。

置顶family及全部附属成员从羽化/整窗半透明评估快照中排除，既不生成caster也不作为receiver。切换同步清除本组遮罩/整窗透明及其他成员对该来源的旧效果，扁平过渡保留来源family集合，防止过渡历史遗留；进行中的旧GPU结果按revision拒绝。显示与真实命中保留独立置顶层序，普通窗保持原羽化关系；多个置顶窗只按最近明确聚焦直接遮挡，取消后重新参与普通评估。机制与权限来源见[当前设计](immersive-workspace.md#底部标题条与置顶)。

最终Debug assembleDebug、checkModuleBoundaries及窗口compileDebugUnitTestKotlin通过，当前工作区41项JNI导出校验通过；定向SpatialUI样式0错误/0警告，TODO与diff静态校验通过。新增两项回归规格覆盖置顶内部焦点顺序与退出效果组时清除旧遮罩/取消渐变，只编译、不运行。工作区同期羽化JNI与GPU链路修改已一并编译，不据本轮构建扩大其运行或性能结论；没有绕过JNI检查。Android Release不在范围，原G0～G6及性能/稳定性状态不变。

最终Debug APK SHA-256为543d97f06b22c7b46ba94d255c0cf0ae386f573192cac1627f40a1dc464fb0e6，从本轮assembleDebug产物建立项目内固定快照，通过install-linux.sh --configuration Debug --apk指定快照 --no-launch保留数据安装，安装器返回INSTALL OK。有效应用供给沿用当前Debug本地testing配置；未启动应用、Guest或窗口，未截图、注入输入、清除数据或运行主机/设备测试。

待用户手动检查：最小化为单条横线；明确切回手眼输入且已授权后，仅看向底柄就展开/放大，移开后收起，鼠标操作不受眼睛扫视抢占；置顶窗及附件完整显示，既不被普通窗羽化也不令普通窗羽化；两个置顶窗交叠后，最后明确聚焦者直接显示在上方且命中一致，不产生羽化或整窗半透明；快速置顶/取消及过渡中切换没有旧遮罩残留，普通窗口原效果继续工作。

## Full Stage底部标题条与置顶静态交付

2026-11-05，P6-051。用户提供展开与未聚焦两张参考图，要求替换蓝色拖动按钮及两侧按钮。现为默认半透明浅灰细横条，当前鼠标或授权视线靠近后显示圆角浅灰标题条；中间真实窗口标题单行省略并保留原生拖动，左侧后退/最小化，右侧置顶/关闭。组件尺寸、动画、返回策略和输入边界见[设计与实现](immersive-workspace.md#底部标题条与置顶)。

统一family优先级加入置顶组，普通创建/激活保持低于置顶组；显示叶采用仍在观察点前的虚拟排序距离，原生碰撞及遮挡复用同一顺序，置顶标志纳入进程内Placement快照。操作条复用一个稳定AttachmentPanel及GPU栅格，隐藏后停用完整条的显示/碰撞，只保留细柄小热区；中央拖动与两侧按钮沿原来的两条输入路径处理，未使用回调重选目标。普通下两角缩放继续保留，热区与标题条分离。

项目Spatial SDK BOM6.1.9/SpatialUI1.2.5不变；本轮联网读取PICO官方中文6.1索引、空间悬停及透明度页面，复用已有目标设备输入/排序依据，没有采集新的设备运行证据。最终Debug assembleDebug、checkModuleBoundaries通过；三个相关Compose文件连同既有PicoTheme宿主的定向SpatialUI样式检查0错误/0警告，未提供设计JSON，因此未运行JSON视觉保真检查；沿用现有工作区色值，无新增全局主题。TODO及diff静态校验通过。没有执行单元测试、主机回归、smoke或设备实验。

最终普通Debug APK为SpatialStudio/app/build/outputs/apk/debug/app-debug.apk，SHA-256为6e1326b683cb2c5ea960bf48b95d61e5682582d9971f2d67a953dd1f3510bfd5；通过./scripts/install-linux.sh --configuration Debug --no-launch保留数据安装，安装器返回INSTALL OK。有效应用供给沿用当前Debug本地testing配置，环境/应用版本与本轮安装来源不因控件改动改变。未主动启动或重启应用、Guest或窗口，没有截图、输入注入、动态验证或数据清除。Android Release不在本轮范围，G0～G6及既有性能/稳定性状态不变。

待用户手动确认：默认细柄、靠近展开与离开收起；在当前鼠标/空间输入来源下分别确认悬停与授权注视，不应相互抢来源；长标题尾部省略、中央拖动和四个按钮命中不冲突；后退按应用声明导航、最小化从常驻列表恢复、关闭允许保存确认；Host与Linux窗口交叠时，置顶窗在新建或聚焦普通窗后仍显示在上层且输入一致，取消置顶恢复普通顺序；拖动、左右下角缩放及重建恢复保持。实际画面、眼动权限、命中、叠放与持续稳定仍待验证，P6-051保持进行中。

## Full Stage羽化模糊合并采样静态交付

2026-11-05，P6-048。用户确认程序复用版仍存在卡顿，要求进一步处理。本批静态核对6.1.9文档：static mesh不宜动态物体，但convex mesh创建本身也昂贵，因此未实施逐帧多个凸体替换或其它碰撞表示改造；命中代码保持。当前独立修改GPU纵横模糊采样，保留上一批程序owner复用与全量输入绑定，算法依据及边界见[采样优化](full-stage-feather-update-optimization.md#等价模糊采样)。

原43点对称R核及22个系数字面值逐字保持，半径21、纵横两个pass、横向pow(R,2.5)及256×224 FP16输出保持。同侧相邻两点以权重和及加权位置进行一次线性采样；中心及±21尾项独立，两点都在纹理内才合并，否则逐点零填充。非边界像素每方向的采样调用从43次减为23次，减少的是调用与算术，不代表底层纹素读取、带宽或帧耗时减少同样比例；浮点/FP16插值舍入不保证逐位相同。扩边仍NEAREST，只有模糊输入LINEAR。

G深度在源轮廓与十二方向扩边保留；当前全部可见接收者只读取模糊图.r，Linux接收raster也先由ModelMaskShader构造，故两个模糊pass不再进行未被消费的G加权/计数。这只适用于本项目现有链路，不是原生系统深度通道删除结论。ModelMaskShader全类、扩边、GPU draw/fence/引用计数与关闭代码对照一致；ModelOcclusion、ModelHitPlanes、ModelControlVisual及ModelOcclusionProjection与提交基线逐字一致，优先级、触发、淡入淡出、刷新预算、输入实体和拖动逻辑均未更改。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过；新增43点系数重建及224/256长度边缘/脉冲/密集信号回归规格仅编译，未执行。实际Kotlin生成的纵/横shader均通过主机Skia144.1 RuntimeEffect静态编译，无GPU执行或图片生成；这不能替代目标Android驱动编译及像素确认。APK DEX确认新pairAt程序且无自动开窗钩子，环境清单与负载排除校验通过。APK为87772210字节，SHA-256为fc27c3d36dba47c345a836ed8a1649a1e59845ec85a0c176000a56c72d5ed59a，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。

未主动启动应用、Guest或窗口，未注入输入、截图、采集运行日志或执行动态/主机测试，Android Release不在范围。用户手动从控制面板开对照窗，连续交叠拖动并切换焦点，确认原整窗半透明、局部羽化范围/渐变保持，尤其遮挡移至纹理四边与角落时无亮边或范围跳变；再比较拖动流畅度和羽化响应。主线程网格创建、GPU完成往返和长期稳定仍开放，不能以静态采样减少宣称原卡顿已解决。


## Host滚动动效统一静态交付

2026-11-05，P6.1-019。用户反馈首页应用中心滚动缺少动效、手感生硬，并要求同类滚动区域统一改善；未自行复现。静态核对项目Spatial SDK BOM6.1.9，其替换的Compose foundation-android 1.2.5已带基础鼠标平滑，不能把原现象归因于完全没有动画；Full独立栅格需要显式请求动画画面，实际卡顿归因及体验仍待用户确认。

共享workspaceScrollMotion接入首页、应用网格/详情、窗口管理、下载占位、高级、设置，以及内置文件列表/选择弹窗、播放器设置、翻译正文、输入法横向候选和Full恢复/环境列表。按Android滚轮像素系数累计真实距离，用显示帧驱动65ms时间常数的指数收敛；连续输入合并，反向清除旧余量，按下取消缓动，到真实边界停止，系统动画倍率为零时直接投递。使用ScrollableState.scroll的UserInput互斥，触摸拖动、原有惯性、可访问性及位置滑块仍用原状态；横向尊重RTL。Full在真实滚动期间沿既有requestFrame提交，结束或离开组合取消，不改变窗口模型、Guest协议或渲染底座；固定Host/Linux对照场景保持原实现。

一手资料已联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)和[Spatial UI主题与组件](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_spatial-ui-主题和组件.md)，语料为OS6.1；项目无.pico-env.json，未查询全局图谱。距离/方向参考[Android官方输入支持](https://developer.android.com/codelabs/large-screens/add-keyboard-and-mouse-support-with-compose)及已解析依赖的AndroidConfig/ScrollConfig字节码，不升级SDK或替换主题。

普通Debug assembleDebug与checkModuleBoundaries通过；新增滚动实现连同既有Main主题入口的定向SpatialUI样式检查0错误，2项警告均为Main原有collectAsState建议；git diff与TODO静态检查通过。APK为87772214字节，SHA-256为bd62411eac5cf095dd0f2f4a3a8c2f0484d0d4d9f099dcd925e861c59d43a390，经install-linux.sh --configuration Debug --no-launch保留数据安装成功。未启动应用、运行Guest、开关窗口、注入输入、截图或执行主机/设备测试，Android Release不在本轮范围。

待用户手动检查：在Shared及Full中，用应用中心连续滚轮、快速反向、按下中止和上下边界确认减速自然且无重复滚动；触控板及眼手拖动仍跟手，松手惯性正常，Full减速期间画面持续变化；任选一个设置/详情长页及文件列表确认相同手感，切页/关闭后无迟到滚动。未取得头显证据前不把顺滑度、持续稳定或原故障记为通过。

## Full Stage羽化接收程序独立复用静态交付

2026-11-04，P6-043。已按用户要求将本会话基线提交568f079并推送origin/master，随后继续羽化优化；用户最新反馈为羽化刷新及交叠拖动仍远低于Shared流畅度。当前不恢复旧组合优化，只在ModelContourRenderer内按实际receiver key复用ModelMaskShader，并为过渡快照保留独立owner；沿用其既有最多8种程序缓存，按prune及关闭释放。此次后续改动保持未提交。

每次调用仍完整绑定所有纹理、矩阵及size/erase/blend。静态逐字核对ModelMaskShader整类、caster、filter/fence与扩边/模糊生成代码保持；ModelOcclusion、ModelHitPlanes、ModelControlVisual、ModelOcclusionProjection与推送基线一致。未改优先级、关系、触发阈值、渐变、范围、刷新预算、命中表示、图像所有权或GPU完成依赖，未增加线程；细节见[当前优化范围](full-stage-feather-update-optimization.md)。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行测试；APK环境清单与负载排除校验通过，静态DEX确认接收程序缓存存在、自动开窗钩子及旧独立fence线程不存在。APK为87750450字节，SHA-256为b41d5cbd38e224255fbb0c69b908f3584ce7d14f01f346f38758ab9b6a252475，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功；未主动启动、开窗、注入输入、截图、采样或执行动态/主机测试，Release不在范围。

实际效果保持、快速交叠响应及持续稳定待用户手测，不以源码等价或构建成功证明运行通过。用户可从控制面板手动开Host/Linux对照窗，按原方式形成/移除遮挡及切换焦点，先确认整窗透明、局部羽化和生成/消失动画保持，再比较拖动时响应。该项只减少重复程序创建，主线程部分命中网格及GPU多pass等待仍是下一步重点，尚未量化各项占比，原卡顿不关闭。


## Full Stage对照窗口改为手动打开与会话提交

2026-11-04，P6-041。按用户要求删除Main的RenderComparisonAutoOpen调用及Debug自动启动协程，Release同名空实现一并移除。启动应用、进入或重新进入Full都不自动开对照窗；常驻控制面板的Host/Linux手动入口、现有窗口恢复及首页同级48卡片场景保留，不在应用中心注册。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行测试；APK环境清单与负载排除检查通过。APK为87749350字节，SHA-256为c11bad956562e2a71039364ae9eeb5c5d5841b6a6e97eea0d5e0c6542a575b52，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功；未启动应用、Guest或窗口，未注入输入、截图或执行动态测试，Release不在范围。用户手动确认进入Full无两个自动弹窗，控制面板仍可分别打开。

本会话提交归纳为对照窗放大及密集卡片、自动打开移除、切换与Host绘制线程修正、羽化组合优化回归撤回及未验边界记录。羽化四个文件保持优化前实现，实际稳定性与原交叠卡顿继续开放；并行环境加载与层序的独立改动不纳入本次提交。


## Full Stage环境解除首页纹理等待静态修订

2026-11-04，P6-040-I04。用户复验入口预载版后明确反馈“没有任何反应变化”，打开仍长时间黑屏、之后才可能显示环境；前版未解决，I04保持开放，不把安装/资源加载成功标为画面修复。未主动复现或读取运行日志，本轮只按静态分析、Debug构建与仅安装执行。

静态确认前版仍把环境眼高采样、入口预约领取和实际挂载放在scene.presentationReady后；该条件除了定位还要求首页home_frame及home_texture。因此模型即使在Shared预载完，进入Progressive100后仍会被首页纹理阻塞；系统直接恢复Stage、没有入口预约时，还会连模型加载也延迟到首页就绪。它是可确定的多余依赖，与用户现象一致，但未证明全部等待来自此处，不能据此排除资源首次GPU提交或其它初始化。

现由ImmersiveScene在SpatialView接入后按本次STARTED/SUPPORTED真实HMD样本冻结一次眼高，首次附着和原有tick维护，不增加Provider、权限或持久化。ImmersiveEnvironment只以候选ticket触发准备：立即领取预载实例或开始异步加载，然后只等有效环境原点，再设置原高度外层及背景绘制组并启用。候选不再以presentationReady为前提或因其变化重启；首页真实GPU帧门控和workspace入口确认继续独立保留，环境自身高度/排序、旧景资源寿命及Main清理语义保持。

本轮只改环境依赖及原点采样，不改Back/Shared返回分支、不增加容器、不重开Stage或伪造沉浸度设值。SDK6.1.9的Resource.valid和ModelComponent公开属性没有最终GPU可见回执，StageImmersionManager仍只读；没有把挂载当成头显像素，也没有声称系统直接恢复已能自动透视过渡。官方页面及边界见[加载策略](full-stage-environment-loading.md)。attached摘要增加预约复用、加载至挂载耗时和当时首页就绪布尔值，不记录位姿/眼高/正文/路径，不运行采样。

Debug assembleDebug及checkModuleBoundaries通过，定向样式0错误/1条既有collectAsState建议；TODO220项、差异空白、相关文档引用和源码依赖静态检查通过。APK固定快照为tmp/full-stage-environment/early-attachment/spatialstudio-early-environment-debug.apk，87749350字节，SHA-256为7fbe158774107eb7b653e81a5bfc8a8a75d2a09e50cca0e38c36ebbffdc74099，DEX含environment-before-home-frame-v2及既有background-draw-order-anchor-v2，APK不含环境Bundle或rootfs/补丁归档。保留并行Host线程归属修订，没有还原其他工作区修改。

install-linux.sh --configuration Debug --apk该项目内固定快照 --no-launch保留数据安装成功，pm path与已装base.apk摘要核对一致。未启动、重启、运行Guest、开关窗口、注入、截图、采集运行日志或执行主机/设备测试；Android Release、G0～G6及性能Gate保持。用户手动检查已保存阳朔首进/再次进入的黑屏时长、环境是否可先于首页出现、Full内换景旧景保留、环境高度与遮挡；结果仍待复验，不写已解决。

## Full Stage持续使用后原生绘制崩溃静态修订

2026-11-04，P6-039/P6-049。用户报告沉浸模式使用一段时间后再次闪退。本轮只读导出其已经触发的crash缓冲及该进程既有WARN/ERROR记录，不清日志、不启动或重启应用、不复现。新记录为主线程SIGSEGV/SEGV_MAPERR，地址0x4，顶帧RecordingCanvas.onDrawRect，经BaseRecordingCanvas、Compose BackgroundNode及GraphicsLayerOwnerLayer.updateDisplayList进入，process uptime字段962秒；该字段不等于实测Full持续使用时长。设备记录build为20261030112520、Android16/arm64，libhwui BuildId为ad3073c96795874c1f964db45e05748d；与上次Dispatchers.IO清理Entity的Java异常是不同故障。

静态核对Android16 RenderNode线程合同及锁定Compose1.10.4的ui/ui-graphics官方sources.jar：UI共享图层在录制时持有可变Canvas/DrawScope，RenderNode必须在所属UI线程使用。原ModelHostRaster在Main录制含Compose子节点的RenderNode，却交独立host-raster线程setContentRoot/syncAndDraw及destroy/discard，提交与下一次UI录制可能重叠；单工作队列不覆盖UI生产者。这是明确的线程契约风险，但既有崩溃栈尚不能证明该竞态为唯一根因，未将其记作已解决。

当前只修改Host提交与退役的线程归属：保留ModelHostedSurface/modelOcclusionLayer的原业务捕获、逐UI失效、原SurfaceRenderTexture/VideoMaterial及全部输入；每面板一项执行/一项最新待帧通过所属Main Handler提交，renderer创建/销毁、节点退役、Surface及SDK资源清理在同一UI线程。GPU继续由Android内部RenderThread执行，未改为CPU绘制/读回，没有嵌套Compose宿主或帧末捕获改造。当前root仍到后继真实commit/销毁后才释放，尺寸旧目标仍延后两个显示帧，不清空在用根。

ModelContourMask、ModelOcclusion、ModelHitPlanes、ModelControlVisual四个羽化文件继续与优化前快照逐字一致；原投影、触发、主体优先级、羽化范围、渐变、刷新预算和Linux呈现均未改。入口Main修正继续保留。syncAndDraw迁回UI可能增加主线程等待，持续动画、复杂交叠和实际收益待用户确认，不宣称性能优化或原生等效；资料与当前有效链路见[帧管线](full-stage-frame-pipeline.md)。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未运行测试；编译字节码确认Host提交与清理使用Handler.post、源码无hostRasterExecutor，APK环境清单和负载排除校验通过。固定APK为87748550字节，SHA-256为86de6f533f1b85aadd6fb51dd0964557d0e95dc6cb092e8b415e396cc11e381d，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。

未自行启动应用或Guest、开窗、注入输入、截图、日志轮询或执行动态/主机测试，Android Release不在范围。用户手动按原使用习惯持续操作Full，覆盖两类对照动画、应用中心滚动、窗口交叠/聚焦、关闭及退出；先确认不再出现原生绘制崩溃，再评价流畅度及羽化保持。长期稳定、唯一崩溃根因与性能Gate继续待验证。


## Full Stage切换清理线程导致闪退静态修订

2026-11-04，P6-039。用户报告羽化撤回版打开时直接闪退。本轮未自行复现，只通过项目adb-linux.sh只读导出设备已有crash缓冲，未清日志或启动应用；既有异常为IllegalStateException，提示DefaultDispatcher-worker-2不得访问要求Android Main Thread的SDK方法。首个业务栈为PreparedEnvironment.close→Reservation.close→WorkspaceStageEntry.close→WorkspaceModeButton的finally；该记录证明切换清理存在后台线程违规，不证明所有启动或渲染问题都具有相同根因。

Application appScope默认Dispatchers.IO，入口直接launch继承IO；EnvironmentPreparation.reserve内部withContext(Main)结束后，调用方恢复IO，finally在IO执行Entity.valid/destroy及预约释放。PICO BOM固定6.1.9，锁定SDK字节码确认Entity.isValid首先调用checkIsMainThread。修正为Application作用域launch(Main.immediate)，同时WorkspaceController.switchConfirmed在Main.immediate执行事务；保留Application生命周期、原文件校验/预载IO路径及正常/失败/取消清理，不吞异常或清数据。原四个羽化文件继续与优化前快照逐字一致；根因及官方资料边界见[切换清理线程](full-stage-frame-pipeline.md#切换与清理线程)。

普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行测试；编译字节码核对入口getMain/getImmediate及事务withContext，APK环境清单和负载排除校验通过。固定APK为87749802字节，SHA-256为c30e7726b3c29166f6f6376adc257800da1e3f4f317ab9b3c90d5c0b61620d8d，通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。

未主动启动或重启应用、Guest或窗口，未注入输入、截图、轮询日志或执行动态/主机测试；只分析用户已触发的既有崩溃，不将安装成功写成不再闪退。Android Release不在范围。用户手动检查普通启动、已有场景进入Full、返回Shared；同时确认原整窗透明和局部羽化恢复。该入口问题待验证，羽化更新卡顿继续开放。


## Full Stage加载前保留原画面静态修订

用户随后复验仍长时间黑屏，前版未解决；当前解除首页等待的修订及边界见[后续修订](#full-stage环境解除首页纹理等待静态修订)。以下只保留当时实现与交付事实。

2026-11-04，P6-040。用户确认当前环境遮挡已解决，I03按用户反馈闭合；随后反馈进入Full时背景黑屏数秒后才出现环境，记录I04待验证。静态发现Progressive100已打开后才开始校验/解析及模型创建；精确SDK6.1.9不支持存活Stage改style，沉浸度接口也没有主动设值，不能用Mixed→Progressive原地切换或Progressive0冒充常显透视，依据与范围见[加载与画面保留](full-stage-environment-loading.md)。

两个入口改为先在原Shared画面下完成文件校验、Bundle资源预载、完整Entity实例化、禁用候选及模型/灯光数量核对，再打开原Progressive Stage；显式切换的准备回调在销毁旧应用窗口之前执行，失败不先关掉原画面。Stage消费同一预约模型，不再加载第二遍；无保存选择仍Mixed。首页定位/真实GPU帧与所选环境挂载分别确认，候选完成眼高及背景排序后才确认入口，避免首页先就绪导致来源窗口及预约提前释放；没有添加固定等待时长冒充渲染完成。

Full内换景保留旧根及其Bundle，候选准备期间禁用，完整接入并确认ticket仍有效后再启用、释放旧景及保存选择；取消、失败和迟到请求只释放候选，同ticket暂停恢复不重复创建。预载资源有明确预约及模型所有者，先销毁实例再releaseModel/close。保留既有层序修订、窗口材质/羽化、系统沉浸比例和缓存来源，不重制、上传或强制重新下载场景，也不自动重建Stage。

Debug assembleDebug及checkModuleBoundaries通过，定向SpatialUI样式0错误/3条既有collectAsState生命周期建议，TODO220项及本轮空白/引用检查通过。最终交付保留并行的入口Main.immediate及事务线程修订，避免Entity清理回到Application的IO线程。静态比对确认Scene的Back与close方法、模式按钮的Shared返回分支保持，准备回调只作用于IMMERSIVE入口；没有执行主机/设备测试、规格用例、smoke或性能采样。

最终快照为tmp/full-stage-environment/loading/spatialstudio-prepared-environment-final-debug.apk，87749802字节，SHA-256为c30e7726b3c29166f6f6376adc257800da1e3f4f317ab9b3c90d5c0b61620d8d；DEX含prepared-before-stage-entry及既有background-draw-order-anchor-v2，APK未含环境Bundle、rootfs或补丁归档。install-linux.sh --configuration Debug --apk该项目内快照 --no-launch已保留数据安装主应用，pm path及已装base.apk的sha256sum与快照一致。

未启动、重启、运行Guest、开关窗口、注入、截图、调整沉浸度或读取运行日志，未重读设备build；G0～G6及Android Release状态保持。入口模型确认是加载及挂载确认，不是GPU fence或最终头显像素回执；驱动首次提交、系统直接恢复Stage Activity、加载中断及真实延迟未证明。用户手动检查已保存阳朔首进/再次进入时的原画面保留、Full内换景及取消后旧景保持、系统沉浸调节、遮挡修订及退出；I04和原高度I02继续待用户复验，不以静态构建或安装标已解决。

## Full Stage遮挡羽化更新优化静态交付

2026-11-04，P6-039及P6-043/044/045/048。用户确认放大后的Host/Linux对照动画及普通拖动流畅，但交叠羽化变化卡顿；本轮组合优化版随后获用户明确反馈“所有的羽化和遮挡效果全部都消失了”。这是用户原操作结果，优化失败，不能根据编译或静态数学比对记录为效果保持、性能改善或故障解决；细节与后续边界见[遮挡更新优化](full-stage-feather-update-optimization.md)。

已撤回ModelContourMask、ModelOcclusion、ModelHitPlanes及ModelControlVisual的本轮优化，逐字恢复到修改前保存的源码快照。撤回内容包括新增shader/绑定缓存、评估跳过及投影复用、矩形命中快路、控制叶绘制复用和独立CPU fence等待线程；其它窗口、环境和对照应用改动保留。组合改动中的具体失效环节尚未静态确认，不将某一项写成唯一根因。原主体优先级、投影、整窗渐隐与局部轮廓羽化均沿恢复前基线；运行显示仍需用户确认，原卡顿继续开放。

恢复版普通Debug assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过，未执行规格测试；APK环境清单与负载排除校验通过。固定交付APK为87749498字节，SHA-256为5c9806a469c29c3b360e1507d2ebb04d95603e694964c743c2a954c0e24fc005；通过install-linux.sh --configuration Debug --apk指定项目内快照并带--no-launch保留数据安装成功。未主动启动应用、Guest或窗口，未注入输入、采集画面/运行日志或执行主机/设备测试，Android Release不在范围。

用户手动启动并重复原遮挡操作，先确认整窗半透明及局部羽化重新出现、生成/消失动画和优先级切换恢复，再确认高优先级窗口显示与鼠标平面一致。确认恢复前不叠加后续性能改造；后续每次只改一类可独立撤回的机制并交用户确认。源码恢复、构建与安装不等于原故障已通过复验，P6-039和专项任务保持开放。

## 阳朔环境遮挡的排序参考静态修订

2026-11-04，P6-040-I03。用户明确复验前版在阳朔仍遮挡全部窗口，因此ec98d399718d88b1f180fd51c66df39a715c74c8821ac4393117886a2241985a版本的深度/公共偏置修订无效；用户反馈是失败证据，本轮未自行复现。静态继续核对精确SDK6.1.9及同一20261001固件，发现原偏置跨观察点后仍被投影距离平方处理，且环境DrawOrderGroup使用独立参考；不能把负数距离假设当作层级保证。原始位置、编码公式、工具回退和限制见[层序依据](full-stage-environment-layering.md)。

第二版撤掉窗口的跨观察点公共偏置，保持全部显示材质关闭场景深度测试及原family/子层排序。新增EnvironmentDrawOrder，为原环境模型和粒子的每个绘制组设置零透明、无输入的Model参考节点；原成员组内顺序保留，无有效原组的实体独立分组。参考节点以order0提供大于最大窗口根距离加20米的排序参考，可见环境不移动、材质及眼高补偿保持；参考距离余量按反三角不等式检查，至少5米余量内不逐实体写Transform。原始数量核对先完成，再添加辅助节点；失败/取消不替换旧根，换景和退出按环境生命周期释放注册及辅助节点。

八套原始Bundle的静态清点通过，阳朔含50个模型、21个绘制组组件及1个容器，组件的原始group字段有2种资源ID，其中含零ID，不能把序列化ID当成运行时有效组；代码以公开isValid判断无效组并独立处理。湖边别墅6个和黑独山1个粒子实体也纳入，不只改远山或按阳朔名称特判。原资源及GitCode直链不重制，已有下载缓存继续复用。

最终Debug assembleDebug及checkModuleBoundaries通过；样式检查0错误/1条既有collectAsState生命周期建议，TODO220项及本轮空白/引用静态检查通过。未执行规格、主机/设备测试或性能采样。最终固定快照为tmp/full-stage-environment/yangshuo-layering/spatialstudio-background-anchor-debug.apk，87735874字节，SHA-256为61472009af066265d70e79e63485241edb0f1088975548d2ab22858a69429383；DEX包含background-draw-order-anchor-v2，移除workspaceSortOffset，APK无环境Bundle。

通过install-linux.sh --configuration Debug --apk该项目内固定快照 --no-launch保留数据安装主应用，pm path及已装base.apk的sha256sum与快照一致。没有启动、重启、打开/关闭窗口、运行Guest、调整沉浸度、注入、截图、采集运行日志或执行动态测试；未重读设备build，G0～G6及Android Release状态保持。其它并行修改沿工作区保留，本轮不暂存或提交。

交用户正常重开主应用进入阳朔，确认Host主面板、Linux窗、常驻恢复面板、菜单及拖动/缩放控件，在失焦、重叠、缩放重建和换景后是否不再被遮挡；同时观察环境云、植被、水面及含粒子场景的层次。零透明参考节点的目标固件行为、最终合成和新增绘制组的实际开销仍未证明，P6-040-I03保持待验证，不宣告故障已解决，也不恢复沉浸度豁免实验。

## Full Stage对照窗口放大与密集卡片静态交付

2026-11-04，P6-041。用户确认此前Host/Linux两个动画窗口显示非常流畅，要求扩大至首页同级并增加大量可交互应用窗格。该反馈只描述原轻量场景的主观表现，不据此关闭密集UI、滚动、输入或性能Gate；本轮未自行启动或复现。

Host初始规格复用首页880×600dp并按当前空间密度传像素尺寸；Linux初始请求1760×1200，继续接受普通窗口框架及尺寸上限约束。两版共用880×600逻辑坐标，四列48张固定应用卡片，ALL显示全部，WORK/MEDIA/TOOLS各16张；卡片支持连续预览、整卡悬停、图标变化、按压及选中反馈，滚轮浏览后续卡片，切分类回到顶部。原扫描、光点、Pulse/Pause/Speed保留，OPEN只演示选中和脉冲，不启动真实应用。控制面板入口及进入Full自动打开保持，应用中心不列条目。

Host使用现有Compose懒网格与WorkspaceButton，沿原ModelHostedSurface及帧请求显示，滚动偏移显式请求所属纹理；卡片/绘制结构不引入新业务宿主。Linux仅批绘可见行卡片及文字，静态字体VBO只在标签/分类改变时更新，卡片状态以有界几何属性传GPU；不逐像素遍历48卡片，不上传像素状态图，不CPU读回，不增加Guest会话或合成器。两者工具包、字体、滚动物理及GPU工作量不同，不能以主观比较当成等负载benchmark。

实现核对[Android懒列表与网格](https://developer.android.com/develop/ui/compose/lists)和锁定SDK6.1.9的[Button合同](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-button.html)，中文llms入口本轮不可访问，按有界回退使用官方同版API及实际依赖编译。复用项目Full离屏反馈适配，Shared仍由SDK控件提供原生hover。

普通Debug assembleDebug、checkModuleBoundaries、spatial-window-host规格源码编译通过，规格未执行；本轮两个UI文件的SpatialUI样式0错误/0警告，TODO220项及改动空白检查通过。全模块样式扫描另有既有文件22项错误和5条警告，不作为本轮已修复范围；当前新增UI的定向扫描通过，不声称全模块样式全绿。C交叉编译只有common.h已有未使用函数警告；目标GPU的GLSL编译、最终像素和手感未运行验证。构建助手改为工具缺失时才安装隔离构建依赖，避免已齐备工具链仍依赖远程仓库数据库；未更改固定版本或签名准入。

APK为87723270字节，SHA-256为21ad33d6448143f0318df43e7ab05bd5225c6498fd6d582651ecdb468fc25fd6；内含AArch64 guest-render-demo为77744字节、SHA-256为19c8c2bd39e487e0b9603076e940951d9e466b10760d6265caca6b77eb65be46，与本轮交叉编译产物一致，DEX含新卡片实现，环境清单与负载排除检查通过。已通过install-linux.sh --configuration Debug --apk指定项目内固定快照并带--no-launch保留数据安装，未启动、开窗、注入输入或执行主机/设备测试，Android Release不在范围。

用户手动重新打开主应用后进入Full或使用控制面板打开两窗，确认默认大小接近首页；分别连续划过多张卡片、停留、按压/释放、切分类并滚动到底，再暂停主动画比较静态卡片反馈。旧进程/旧窗口若仍在，请通过正常退出后重新进入或关闭旧对照窗再由控制面板打开，避免继续观察旧程序状态；Agent不操作现有窗口或Guest。

## Full Stage环境始终位于窗口之后静态修订

用户后续明确复验该版在阳朔仍遮挡全部窗口，此版修订无效；以下构建与安装事实保留，当前实现及待验范围以[排序参考第二版](#阳朔环境遮挡的排序参考静态修订)为准。

2026-11-04，用户反馈环境山体覆盖窗口，要求全部环境内容处于窗口之后，记P6-040-I03待验证。静态确认Linux/Host的非最高family内容仍开启场景深度测试，可能被环境几何裁切；只改聚焦窗或环境位置不能覆盖所有窗口。SDK6.1.9公开VideoMaterial深度接口及SortAsUIElementComponent支持本轮使用的控制，源资源内部排序与依据见[层序分析](full-stage-environment-layering.md)。

全部Linux/Host正文、附属面板的新Surface目标统一关闭depthTest及depthWrite，删除激活/失焦和最高family重新开启深度测试的入口；拖动柄、缩放角标、预览和指针保持相同的既有材质策略。实际可见叶追加相同的公共前景排序偏置，保留family根距离差和子层偏置，用于尝试防止透明环境后绘制覆盖窗口；场景原模型、内部材质/DrawOrderGroup、粒子、光照和眼高补偿保持，窗口间羽化、输入命中、Back/关闭/退出未改。

Debug assembleDebug及checkModuleBoundaries通过，编译提示既有INVISIBLE_REFERENCE文件抑制警告，没有新增私有SDK接口；TODO220项及本轮差异检查通过。三份底层显示文件单独运行样式检查会因不含PicoTheme入口而报R1；补入未修改的ImmersiveWorkspace主题入口作为检查上下文后，0错误/0警告。未运行主机或设备测试、规格用例或性能采样。

固定快照为tmp/full-stage-environment/layering/spatialstudio-environment-layering-debug.apk，87683514字节，SHA-256为ec98d399718d88b1f180fd51c66df39a715c74c8821ac4393117886a2241985a；DEX包含公共前景排序及原眼高标记，APK未包含环境Bundle。install-linux.sh --configuration Debug --apk该项目内快照 --no-launch保留数据安装主应用成功，pm path及已装base.apk的sha256sum与快照一致。使用已有下载清单与缓存，不重制或上传资源。

未启动或重启应用、运行Guest、开窗、调整沉浸度、注入、截图或采集运行日志；未重读设备build，G0～G6和Android Release状态保持。用户手动检查山体前的Host/Linux窗口在激活、失焦后都可见，常驻面板/菜单/控件不被遮住，尺寸重建及换景继续保持；窗口间层序/羽化和环境自身遮挡应保持。最终合成、透明特效排序和原故障是否消除仍未证明，不以编译/安装成功标已解决。

## 工作区剩余改动归纳与Debug交付

2026-11-04，用户要求将剩余未提交修改统一归纳、构建并提交。本轮覆盖Full场景目录/选择/缓存及首次眼高定位，共享资源缓存、初始化更新确认与十秒清理确认，261103升级排除补丁及场景发布工具；已有Full显示/输入、原生运动和渲染对照提交保留。系统沉浸度对纯Stage窗口的选择性显示问题仍开放，停止的Volume诊断只保留源码与依据，不作为产品实现或本轮部署对象。

普通Debug的assembleDebug、checkModuleBoundaries及app/spatial-window-host/artifact-download规格源码编译通过，规格仅编译未执行；220项TODO、Python/Bash/JSON/XML语法和改动空白检查通过。APK中的八场景目录与versions/spatial-environments.json一致，未携带Bundle、rootfs或补丁归档；普通APK保持元数据供给，不制作、下载或重发已发布成品。

交付APK为87684614字节，SHA-256为76efa0b4698aa1c71666c1d569151e2935e7b88dc3310f4a39d6272a01d6f435；通过install-linux.sh --configuration Debug --apk指定项目内固定快照并带--no-launch保留数据安装成功。未启动应用、初始化Guest、开窗、注入输入、采集画面/运行日志或执行主机/设备测试；运行效果及性能Gate待用户手动确认，Android Release不在本轮范围。

用户手动检查Full场景选择、换景后的固定高度和退出；文件权限返回后缓存区域、开关与占用/清理；已有环境更新确认、“稍后”和十秒清理确认，拒绝/取消不应执行更新或删除。不得为本轮验收清空现有Linux环境；独立初始化验证包此前记录继续有效，但本轮仅部署主应用。

整理时将旧程序生成的GLB/PNG和固定官方IBL移入被忽略的downloads/full-stage-procedural-demo，保留生成脚本、固定来源/摘要及归属声明；不提交二进制下载缓存。libandroid-shmem工作区与仓库已有0001补丁在临时副本展开后的内容逐字一致，按上游约定保留已应用补丁，不向submodule提交或更改gitlink。

## Full Stage环境观察点高度静态修订

2026-11-04，用户要求停止沉浸度豁免的更多尝试，改处理进入Full后人在场景很高处，并确认所有场景相同，记P6-040-I02待验证。原挂载直接把官方模型放到identity Stage owner，未见重复负向偏移；源资源组合变换后的极简黑水平面Y=-1.6000m、黑独山近地范围约-1.7910～-1.6386m、别墅原点地毯约-1.3382～-1.3359m。与Stage脚下原点不匹配、额外叠加素材负高度的推断符合现象，但没有恢复全部WorldSpace父坐标链或完成真机复验，不认定唯一根因。

ImmersiveEnvironment在首页呈现ready后用已有真实placementPose取得位置，通过公开owner转换冻结一次眼高；完整加载的环境模型加入独立父Entity，父节点Y为该值，不改原资源内部变换、比例、水平位置和朝向。换景复用当前Stage的高度，正常抬头/蹲下及暂停不跟随，下次Stage重新取样；无有效定位时等待，没有固定1.6m或全场最低包围盒补偿。实际眼高不写日志/偏好，附加日志只记录固定stage-entry-eye-height标记。原模型计数、缓存、选择、取消/失败、销毁及Stage样式保持，详见[源证据、推断与限制](full-stage-environment-placement.md)。

本轮只修改环境挂载与对应文档。Main、WorkspaceModeButton、WorkspaceController、ImmersiveScene和ImmersiveWorkspace与本轮前置快照摘要一致，没有修改窗口位置、尺寸、输入或Back/关闭/退出通路，没有继续Volume或选择性沉浸度实验。REA Android适配器缺失后用已有SDK静态工具核对Java，原生加载回调用REA/Ghidra与NDK反汇编交叉核对，Evidence和边界见专项记录；这些均未执行目标程序。

Debug app:assembleDebug与checkModuleBoundaries通过；相关样式静态检查0错误、1条原有collectAsState生命周期建议，未新增UI。TODO及本轮diff检查通过。固定快照tmp/full-stage-environment/placement/spatialstudio-environment-placement-debug.apk为87684614字节，SHA-256为76efa0b4698aa1c71666c1d569151e2935e7b88dc3310f4a39d6272a01d6f435；静态核对为主应用com.zkwz.spatialstudio、targetSdk36及arm64-only，DEX包含高度对齐标记，APK无环境Bundle。当前rootfs/补丁/场景供给不变，使用已有下载缓存，不上传或重制素材。

install-linux.sh --configuration Debug --apk该项目内快照 --no-launch已保留数据安装主Debug成功，pm path及已装base.apk的sha256sum确认摘要一致。没有启动或重启应用、运行Guest、开窗、调整系统沉浸度、注入、截图、采集运行日志或执行主机/设备测试；未重新读取设备build，G0～G6与Android Release状态保持。

交用户手动进入Full检查之前偏高的场景，再切换一套比较观看高度；低头/蹲下和移动时环境应固定，重进Stage时重新取基准，普通窗口及退出行为应保持。坐姿/站姿进入的实际感受、近地几何与真实地面关系和原故障是否消除均未证明；素材本身观看高度不同，不承诺每套地面都在同一数值。P6-040-I02仍待用户复验，不以静态构建或安装成功标已解决。

## 纯Stage工作区要求与Volume对照拒绝

2026-11-04，用户明确指出新版虽自建模型但仍挂系统WindowContainer，且底下有系统拖拽条，要求与SpatialStudio现有实现相同的纯Stage自建窗口和控制柄。因此两版分离容器Demo都不满足目标，用户此前“可做到”的反馈不能记作该目标通过；停止将其列为待执行的产品可行性测试。SDK6.1.9公开接口尚未找到Stage内按实体排除系统沉浸度的机制，分根和UI排序不能据此保证豁免，具体约束见[修正后的研究范围](full-space-container-immersion-demo.md)。

本轮只核对源码、匹配版本公开资料并纠正文档，没有改主程序、构建/安装新APK、启动、读取设备状态或执行动态测试；现有独立Demo未卸载或清数据，产品退出通路未改。原功能与纯Stage Demo目标均未完成，不替换为自制滑块，也不继续交付已知依赖WindowContainer的版本；既有安装摘要与静态检查事实按原记录保留，G0～G6和Release状态保持。

## Full Stage键盘触控板滚动静态修订

2026-11-04，用户澄清Full比Shared慢的是PICO键盘触控板滑动，而非普通鼠标滚轮。结合既有蓝牙触控板真机记录和当前源码，确认Full遗漏Shared已实现的双指触摸流、gesture距离轴、历史采样和触控板速度设置；只比较H/V滚轮刻度不足以定位本问题。来源与适配边界见[触控板分析](full-stage-control-input-coverage.md#pico键盘触控板滚动路径)。

新增ModelTouchpadScroll复用decodePointerAxis与withTouchpadSpeed，距离优先、比例回退；Window/Stage在普通点击前处理已分类手势，按device/pointer/downTime固定起始实际命中及锚点，逐历史时间/轴转发。零轴DOWN/UP/CANCEL及无有效命中不会生成点击；结束、隐藏、退役和暂停清理，Window已处理的接触包在Stage去重。Linux使用内容像素和既有速度设置，以FINGER及独立motion/axis帧发送；Host按自身栅格密度和目标View滚轮系数转换为本地SCROLL消费，保留设备ID，不用整张Stage视口缩小单窗口滚动。普通滚轮、眼手和窗口拖动算法保持。

Debug assembleDebug、checkModuleBoundaries、spatial-window-host:compileDebugUnitTestKotlin通过，规格仅编译未执行；TODO220项及本轮差异检查通过。全量git diff --check提示其他范围app-catalog/AGENTS.md已有末尾空行，本轮未修改该文件。APK SHA-256为b45af3c88689f60b8451f16b0feb452893305b94112bf678abddd57bbef09425，install-linux.sh --configuration Debug --no-launch保留数据安装成功；环境与场景供给沿用当前Debug清单，不变更rootfs或发行配置。

未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，没有重读设备build；G0～G6及Android Release状态保持。交用户用同一PICO键盘比较Full/Shared纵横双指滚动、短慢滑/长快滑、Linux速度设置、抬指不误点及滚动期间不换窗；Host惯性、附属层比例和最终速度一致性待头显确认，原速度问题不标已解决。

## Full Space自定义GPU模型Demo静态交付

2026-11-04，用户确认上一版分离容器Demo“确实是可以做到的”，但指出原生窗口和控件不能证明SpatialStudio自定义模型可用，要求改为完全自定义模型。该反馈仅作为初版容器分离的用户结果，不推定每档沉浸度的纯色模型、GPU纹理与输入均已独立验收。此前禁止Agent动态测试的要求保持，本轮未自行启动、开窗、调节沉浸度、注入、截图、读取运行日志或运行主机/设备测试，也未重新读取设备build；G0～G6和Android Release范围保持。

独立包仍为com.zkwz.spatialstudio.environmentdemo，名“Full Stage 环境 Demo”；默认Volume改为1600×1000×800dp，关闭系统背景与交互底板，标题栏使用公开自动隐藏模式。删除原生Button/Text和旧纯色平面，改为A/B两个自建Entity模型族，正文、环境开关、计数按钮和拖动柄均用MeshResource、SurfaceRenderTexture、VideoMaterial、VideoComponent显示，HardwareRenderer/RenderNode向Surface提交GPU画面，frame commit后显现。点击经实体碰撞与目标手势，拖动修改对应Entity根节点，不调用系统窗口移动/缩放。Stage仍只放原始黑独山环境，读取真实系统沉浸度，具体结构及步骤见[专项记录](full-space-container-immersion-demo.md)。

此版底层仍是透明Volumetric WindowContainer，未证明原Stage内模型豁免，也未直接复用完整ModelWindow/ModelHostRaster对象、Guest纹理或Host Compose捕获。只验证与产品相同的公开GPU承载原语和自定义实体；有界XY移动不等于产品无界推拉、惯性、遮挡和附件。实际显示、纹理更新、实体点击和移动分别待用户手动验证，不能把本次静态构建标为已通过。

Debug assembleDebug和checkModuleBoundaries通过，样式检查0错误0警告，TODO220项和本轮范围diff检查通过；全库另有并行会话文件的空白提示，未改他人文件。本轮源码编辑只限独立Demo及相关文档，产品Main/WorkspaceModeButton/WorkspaceController/ModelWindow未改；工作区ImmersiveScene、ImmersiveWorkspace、ModelHostRaster出现并行变化，保留并记录，不以全产品文件摘要未变作为本版证据。Demo与普通Debug并行构建时产物输出被移除，已重新构建后立即复制固定快照；未安装缺失或身份未核对的文件。

APK静态核对独立Application及唯一Launcher、透明Volume元数据、默认背景0/底板1/标题自动隐藏1、目标SDK36及arm64-only，DEX含DemoModelWorkspace、DemoModelTexture和custom-model-textures-2，旧EnvironmentDemoPlane不存在。显示源码无原生Button/Text/AttachmentPanel/AndroidView调用；官方Bundle仍为ZIP_STORED，87247084字节、SHA-256为53574e2cb6709be24787cabf48be7da21f58e44fdfef63c2ff6eefe8eda3d95e。

固定快照tmp/full-stage-environment/custom-model-demo/spatialstudio-custom-model-demo-debug.apk为171441495字节，SHA-256为dd08bf22127d1deacea2bc3a45e5d328b19aa7da7e9a299313d3efac0636e8e8；install-linux.sh --configuration Debug --apk该快照 --no-launch保留数据安装成功，pm path及已装base.apk的sha256sum确认摘要一致。未安装普通主应用或清除数据，未启动Demo。交用户检查A/B独立计数/颜色与拖动，在100%/50%/0%确认全部自定义模型、更新和实体输入，再关闭环境检查透视恢复。

## Full Stage两类动画对照应用静态交付

2026-11-04，用户确认可见路径恢复版“相对而言确实比较好了、流畅度很接近原生”，要求按分析继续优化，但先制作可持续追踪的专门TODO，并提供Host同类窗口与Linux调试应用，用持续动画和悬停/点击反馈主观比较；入口由控制面板提供，不列应用中心，进入沉浸自动打开沿原要求保留。该反馈作为用户体验基线，不扩展为实测FPS/GPU预算或全部设备Gate通过。

先建立[专项TODO](../progress/phases/phase-6-rendering.md)，P6-041负责两类对照、P6-042～P6-050保留回调/缓存/几何/采样/录制/GPU依赖/所有权/替代出口等计划；根AGENTS、README及阶段入口已索引“优化full stage的渲染策略”。本次只交付对照，后续优化没有开始，本轮未改动既有正文捕获和GPU提交过程，工作区其它输入修订保持。

Host RenderComparisonBody使用相同原Compose宿主、ModelHostedSurface和SDK按钮；Shared可用普通Planar容器打开。Linux为本轮从native/gpu-probes/render_demo.c交叉编译的真实AArch64 glibc Wayland EGL/GLES客户端，普通GUI启动沿原GPU环境、Zink→Turnip、单PRoot/Smithay，不走CPU像素绘制或用Host画面冒充Linux。固定逻辑场景960×640、扫描周期4秒、正弦光点/起伏条及PULSE/PAUSE/SPEED反馈相似；不同字体、圆角和工具包不构成等负载benchmark。Linux明确拒绝软件renderer，实际驱动及shader执行仍未运行验证。

两类入口由Debug组合根通过RenderComparisonControls提供给Full常驻控制面板，按钮为“Host 对照”和“Linux 对照”，显示打开中状态、同类窗口已存在时恢复；不注入应用目录或desktop入口，应用中心不给出两个条目。Host使用类型化HOST_RENDER_DEMO，Linux固定argv复用普通受监督GUI/GPU准备，不下载软件包、不改变驱动/rootfs版本。Release控制器和自动打开为空，Linux二进制只归Debug资产；没有构建Android Release。正常用户启动后的离线供给按原GuestProvisioner核验/stage可选文件，APK安装不运行Guest。

Stage启动钩子等待真实首页ready与切换完成，每次间隔2.5秒顺序打开，按实际WindowId映射后尝试在真实HMD两侧定位；不持续跟头移动，不修改普通默认摆放。窗口可暂停、移动、最小化和关闭，关闭后当前Stage不循环拉起，重新进入再安排；退出取消未完成启动。Linux暂停且无反馈变化时进入事件等待，读事件/关闭/release用200ms有界poll，frame callback在swap前注册；不增加全场输入盒或输入注入。操作详见[对照指南](../guides/FULL-STAGE-RENDER-COMPARISON.md)。

Debug assembleDebug、checkModuleBoundaries、spatial-window-host:compileDebugUnitTestKotlin及app-catalog:compileTestKotlin通过，测试源码只编译未执行。新增Host/主题入口样式0错误/2条Main既有生命周期提示，TODO220项和本轮diff/Bash语法静态检查通过，APK无Demo desktop ID或目录注入方法；238个外部成员/90个类型及最终APK依赖DEX访问核对通过。APK内assets/guest-bin/guest-render-demo为77080字节，ELF machine=AArch64，字节与交叉编译成品一致、动态依赖检查通过；没有执行该ELF或shader。

固定Debug快照87681222字节，SHA-256为7149c944a194420898c5c0f288b89b6a8ba7b120baee2af2d498446d6dbdbd73；install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装成功，设备base摘要与快照一致。未启动/重启应用、运行Guest、开窗、注入输入、取图、采集运行日志或执行主机/设备测试；没有新读取设备build，G0～G6保持原证据。

待用户手测：应用中心是否没有两个条目，控制面板按钮能否单独打开/恢复，进入Full后两类窗口是否顺序显示并摆放两侧，主运动是否连续，鼠标停留是否持续高亮及按下/释放是否反馈，PULSE/PAUSE/SPEED是否有效；关闭后不立即重开、退出再进是否正常。实际像素、GPU驱动、输入/摆放与体验保持待验证，P6-041不勾完成。

## Full Space环境与窗口分离Demo静态交付

2026-11-04，用户报告系统沉浸度降低时环境与全部应用模型窗口一起消失，要求先用最小Demo验证分离容器。沿用禁止Agent动态测试的边界：本轮只静态修改、Debug构建和仅安装，未启动应用、开窗、调沉浸度、注入、截图、读运行日志或执行主机/设备测试；没有重读设备build，G0～G6与Android Release状态保持。

独立包com.zkwz.spatialstudio.environmentdemo仍名“Full Stage 环境 Demo”，targetSdk36、minSdk35、arm64-only。默认根改为800×720×400dp的Volumetric WindowContainer，包含SDK原生计数UI和真实ModelComponent平面；用户点击“开启官方环境”才打开同应用非默认Progressive Stage，初始100、范围0～100，沿用原始黑独山Bundle。窗口显示真实Stage沉浸度及环境加载状态，点击计数更新模型材质；关闭环境按钮只关闭该诊断Stage。结构、资源与用户步骤见[专项记录](full-space-container-immersion-demo.md)，没有迁移产品窗口或修改主应用退出通路。

以-PfullStageEnvironmentDemo=true执行app:assembleDebug和checkModuleBoundaries通过；SpatialUI样式静态检查0错误0警告，TODO220项和diff检查通过。APK静态确认唯一Launcher与Application为Demo、默认根为WindowContainer、非默认Stage Activity非导出、模型平面及控制器类和separate-containers-1修订存在；Bundle为ZIP_STORED，87247084字节、SHA-256为53574e2cb6709be24787cabf48be7da21f58e44fdfef63c2ff6eefe8eda3d95e，与既有固件资源一致。Main、WorkspaceModeButton、WorkspaceController、ImmersiveScene及ImmersiveWorkspace在本轮前后源码摘要一致。

固定快照tmp/full-stage-environment/container-demo/spatialstudio-environment-demo-debug.apk为171581215字节，SHA-256为4e477ec9340c830f947d8014ebc214cf8c78d540fd184548d6ed0b1affa8dec6；install-linux.sh --configuration Debug --apk该项目内快照 --no-launch保留数据安装成功，pm path和已装base.apk的sha256sum确认摘要一致，不执行启动。未修改主应用已装APK、rootfs、补丁、缓存权限或正式供给。

运行未验证。交用户先在无Stage时确认原生UI、计数及模型颜色，再开启环境并用系统调100%、50%、0%，分别确认原生UI、模型平面和点击更新；调回100后关闭环境，确认透视恢复及计数保留。0%时若两者消失即记录失败，不自动重试；原生UI保留而模型消失也不能算模型窗口方案通过。此Demo即使通过仍不替代真实Linux纹理、多窗口、拖缩、遮挡、附件及性能验收；CLI/托管工具限制见专项记录。

## Full Stage鼠标拖动显示节奏静态修订

2026-11-04，用户确认鼠标轨迹接近原生，但拖拽过程明显卡顿，而眼手拖拽流畅；用户判断更像鼠标处理而非渲染问题。本轮保留其轨迹认可，只定位鼠标调度，不改Surface、纹理队列或眼手算法，也未自行启动复现或采样性能。

静态确定上一版只有Move回调调用motion.point及写入Entity，按住阶段显示tick不推进跟随；SDK鼠标onDrag虽未提交轨迹，仍执行重复坐标转换、光标更新和遮挡失效。鼠标包与显示帧节奏不同会使窗口在没有新包的帧停住，符合本次现象；没有测量实际包率，不能宣称这是全部卡顿的唯一根因或全面排除呈现因素。

鼠标Move现只保存最新有效绝对位置，已有withFrameNanos显示循环逐帧推进同一.3跟随；同帧多包合并，输入间隙沿最后目标继续收敛，速度使用同一显示dt，不外推未知鼠标位置，也不向系统伪造Move事件。SDK鼠标onDrag在坐标转换/光标/遮挡失效前直接返回。松手前补交尚未消费的最后样本，取消丢弃待样本，暂停/最小化清理；滚轮先提交待样本再改深度。眼手、轨迹几何、跟随系数及释放速度衰减保持，具体边界见[鼠标依据](full-stage-mouse-native-motion.md)。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，规格仅编译未执行；TODO210项及diff检查通过。最终APK SHA-256为43e87d490525471f1bbcd96596f5712d60aa0c2183b9c1986b26745e1157afc0，install-linux.sh --configuration Debug --no-launch已保留数据安装成功；沿用现有Debug本地供给和环境/场景清单，未改分发配置。

未启动/重启应用、运行Guest、开窗、注入、截图或执行主机/设备测试，没有重读设备build；G0～G6及Android Release状态保持。交用户手测连续横拖和斜拖的流畅度、按住急停、反向及快慢松手；确认已认可的轨迹不变、眼手仍流畅、滚轮后继续拖动正常。运行流畅度与Shared对照待复验，鼠标卡顿尚不标已解决；其余呈现恢复与正文滚动问题独立开放。

## Full Stage鼠标原生跟随与急停静态修订

2026-11-04，用户报告鼠标拖柄跟随、急停和轨迹僵硬，要求继续查系统算法。REA/IDA及ARM64/SDK字节码恢复与核对：WorldSpace公共底柄消费者只过滤POKE，不排除鼠标；未发现鼠标专用参数覆盖。已确认产品首包可能重复累计位移，以及raw只写pointer、SDK回调才提交target的双流耦合。来源、枚举降级边界、入口、Evidence及未闭合节奏见[鼠标依据](full-stage-mouse-native-motion.md)。

鼠标改为真实Move绝对点立即进入ModelSpatialDrag，SDK保留开始/结束/取消和消费，不叠同包delta；采用原生每事件.3跟随、PLANAR抓取锚点与角度权重，松手速度2～20m/s及逐显示帧.9衰减。不再调用产品55ms显示滤波、固定中心半径和时间slerp。真实零位移Move到达时可继续原生跟随，不按计时器伪造事件；滚轮保留显式产品远近调整和后续输入深度offset，不注入释放速度；手部径向适配及.45～8m产品边界保持。

Debug assembleDebug、checkModuleBoundaries与spatial-window-host:compileDebugUnitTestKotlin通过，新增首包/静止样本规格仅编译未执行；TODO210项及diff静态检查通过。最终APK SHA-256为08f7e774053ddb006a04253c231e7fb4622f7822427be55290cc7b5be7e3be8b，install-linux.sh --configuration Debug --no-launch已保留数据安装成功，沿用当前Debug本地供给及环境/场景清单，没有改资源分发或系统设置。

未启动/重启应用、运行Guest、开窗、注入、截图或执行主机/设备测试，没有重新读取设备build；G0～G6及Android Release状态保持。交用户手测首包不跳、连续横拖/反向/持续按住急停、慢停松手与快甩松手、滚轮后继续拖动及取消/最小化无残余滑动。SDK位置与native location3DGlobal逐包等价、急停后重复drag事件频率及真实Shared对照未证明，不能标故障已解决或原生1:1；原呈现恢复与滚动卡顿等问题独立保留。

## Full Stage持续透明与呈现路径恢复

2026-11-04，用户再次确认上一版仍失败：进入沉浸只有拖动条可见，其它元素全透明，正文区域似有碰撞且鼠标可落在平面。记录为前两次修订均未通过用户复验；命中存在不证明正文已绘制，之前关于PICO View根标记的静态判断不能作为已确认唯一根因。本轮停止叠加捕获假设，优先恢复本次流畅度改造前的显示路径。

ModelHostRaster、ModelHostedSurface、ModelUiRendering和ModelFeatherPainter逐字恢复至改造前源码快照，静态逐文件比对一致；移除本轮新建ModelUiSourceView和ModelHostFrames，Scene恢复原Host单队列并适配恢复显现请求，清焦和输入返回原Compose宿主。原业务drawWithContent/GraphicsLayer捕获、最终Canvas效果、每面板最新待帧及当前root保留边界恢复；没有回退窗口摆放、优先命中、手势、场景选择、缓存或其它模块，也不卸载/清数据。当前架构和保留的性能/线程风险见[呈现边界](full-stage-frame-pipeline.md)。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，测试源码只编译未执行；样式检查0错误/3条既有生命周期提示。JVM访问核对234个外部成员/87个类型，最终APK对应依赖DEX公开标记通过，并直接确认两项被撤回的项目类不在APK中，源码无残留引用。TODO与本轮diff静态检查通过。固定项目内Debug快照84494806字节，SHA-256为5cb4653078a923e1b14a84fd69bf3ed68ad3bf1a3f5129a2887e3a81c32e18b4；install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装成功，设备base摘要与快照一致。

未启动/重启应用、运行Guest、开窗、注入输入、取图、采集运行日志或执行主机/设备动态测试；未新读取设备build，G0～G6和Android Release保持原证据。请用户先确认首页与常驻控制面板的正文是否恢复，再检查退出重新进入；原滚动卡顿和原生流畅度优化独立保持开放，不能把恢复旧路径写成性能改善，也不能在实际复验前标透明已解决。

## Full Stage首页与控制面板透明静态修订

用户随后再次复验失败，只有拖动条可见、正文仍透明；当前处理见[呈现路径恢复](#full-stage持续透明与呈现路径恢复)，本节构建安装不构成故障通过。

2026-11-04，用户报告进入沉浸后首页面板和控制面板均完全透明，询问是否由前轮流畅度改动导致。按公共Host呈现回归处理，前版未通过用户复验；不归因于环境选择、用户数据或Guest应用，也不将其它会话的首帧日志视为本版显示成功。本轮没有启动/重启应用、取图、采集日志或执行动态测试。

静态核对发现前轮ModelUiSourceView通过super.dispatchDraw捕获内部整个Compose View根；匹配SpatialUI1.2.5构造会调用PICO的setIsAndroidComposeView标记。普通离屏renderer消费这一View根与先前业务GraphicsLayer捕获不同，且已有source_recorded/gpu_committed只能证明遍历和提交，不能证明实际正文已捕获或最终像素可见。捕获层级差异确定，PICO标记是否为全部透明的唯一原因未由动态像素证明，见[当前捕获边界](full-stage-frame-pipeline.md#回归处理)。

现由自有源直接调用内部已布局View的公开draw，在业务边界用持久GraphicsLayer.record/drawLayer捕获并回放内容，绕过父drawChild记录空间View根。确认本次源的正文捕获回调已发生后才发布源帧，继续核对尺寸/revision/ticket与真实GPU提交；该回调门控不伪装成非透明像素检测。所属源失效、Stage时钟合并、持久source/output及效果/正文分离继续保留。修改统一覆盖首页、常驻控制面板及其它Host UI，没有按应用特判、清数据、改退出通路或增加窗口。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，测试源码只编译未执行；含主题入口的本轮UI样式检查0错误/2条Main既有生命周期提示。包含新增捕获lambda的静态JVM核对224个外部成员/84个类型，最终APK依赖DEX访问标记通过，TODO和diff静态检查通过。固定项目内Debug快照87548642字节，SHA-256为34c98acdda47ca4b4e563c0bf3bda147b5393be0f5ceedd4a655c71162967190；install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装成功，设备base摘要与快照一致，没有自动启动。

交用户手动检查：进入Full后首页和常驻控制面板是否恢复可见，退出再进入是否正常；恢复后确认应用中心滚轮、导航持续hover及窗口羽化仍能更新。原透明故障、最终像素和性能均待用户复验，P6-039保持进行中；没有新读取设备build，G0～G6与Android Release维持原证据。

## Full Stage动画帧管线静态实施

2026-11-04，用户报告Full应用中心滚动及窗口动画明显比Shared卡顿，要求评估现有路线并实施。没有自行复现、启动应用或采集trace；静态事实是业务列表共用，但外层drawWithContent不能保证覆盖子RenderNode属性动画，输入入口单次请求不足以持续提交，且逐帧root录制在工作队列合并之前发生。路线保留GPU纹理承载以维持既有深度/羽化/命中语义，替换帧驱动和节点所有权，依据及未验上限见[帧管线评估](full-stage-frame-pipeline.md)。

现用原Attachment内自有ModelUiSourceView接收所属子View/Compose绘制与图层失效，现有Stage时钟在UI遍历后合并脏源。持久source/output RenderNode复用，内容变化同步既有树，羽化/alpha只录末端合成；源节点及renderer同步同在UI线程，传Stage帧时间、不等待present，取消Host工作队列跨线程访问活跃UI节点。源内AndroidComposeView持有输入和清焦，业务组合/主题/稳定ID保留；真实正文宽高、revision、ticket、目标实例及GPU首帧确认继续有效。没有降低刷新率、轮询全窗、改变滚动物理、复制业务页面或改变Guest主路径。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，测试源码只编译未执行。JVM访问核对222个外部成员/83个类型，AbstractComposeView受保护onAttachedToWindow仅由自身子类合法调用，其余检查成员公开；最终APK的83个依赖类型DEX访问标记通过，不引用包内PointerInputChangeEventProducer。当前范围样式0错误/3条既有生命周期提示，TODO静态校验通过。安装成品87231010字节，SHA-256为f748aaec228db3cc501752e627de2a461b3d355ea886d1fd49a4763733e25414；install-linux.sh --configuration Debug --no-launch保留数据安装成功，pm path与设备base摘要一致。

未自动启动/重启应用、运行Guest、开窗、注入输入、截图、采集运行日志或执行主机/设备测试；没有重读设备build，G0～G6和Android Release保持原证据。嵌套UI宿主与UI线程渲染同步的实际生命周期、GPU回压和额外纹理开销仍需用户确认，不能由构建安装宣称原生等效或故障已解决。

交用户手测：应用中心连续滚轮及停止后的滚动动画与Shared对照；导航持续hover/停留展开；弹窗和文本焦点/输入；正文静止时切换优先级的羽化生成/消退；视频更新、缩放后画面恢复及退出再进入首页。若仍卡顿，应据实际帧链证据区分UI、RenderThread、GPU与Stage消费，再决定下一步，P6-039保持开放。

## Full未选场景恢复Mixed入口静态修订

2026-11-04，用户要求只做静态分析和修改，禁止动态测试，明确不改退出通路。前版Progressive0并未通过用户复验，不能把此值当作Mixed透视工作区。匹配官方指南说明Mixed始终渲染虚拟实体，Progressive0不渲染虚拟实体；公开Stage6.1.9说明Immersion声明只对Progressive生效。修订范围为进入Full时的样式选择，不为未证明的100%黑屏根因做保证。

两个入口共用workspaceStageStyle：等待后台目录ready，无有效保存场景时返回Mixed，有成功保存且在目录内的场景时返回Progressive。Stage声明100/0/100仅作用于后者，Mixed保持透视及实体UI；目录读取不启动场景传输。首次在Mixed内选景先加载模型预览，重新进入Full才启用场景IBL及系统渐进，活跃Stage不原地修改样式；已有Progressive内换景不改变比例。中英文提示和使用指南已同步此限制，来源与状态见[研究](full-stage-system-environments.md#按场景选择状态修正full入口)。

静态哈希对照确认WorkspaceModeButton退出请求处理与Shared退出分支、WorkspaceController、ImmersiveScene和ImmersiveWorkspace源码与本轮开始一致；Back、关闭、确认、定位及原窗口销毁事务未修改。Debug assembleDebug和checkModuleBoundaries通过，相关UI入口样式0错误/2个既有警告；APK八景目录存在且不含.bundle。固定快照84524746字节，SHA-256为0cab1f29cfc2b2351eee67e33c3fa6da0d8e2f83bff932beaf4869b41fe1308d，已通过install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据仅安装，设备主APK摘要一致。

本轮未启动、重启、取图、注入、运行Guest、读取运行日志或执行主机/设备动态测试；只做静态检查、构建及安装确认，没有重读设备build。原黑屏、透视与模型面板是否实际恢复待用户手测，有保存场景时的Progressive和首次预览同样未验；旧现场和GPU提交不替代本版实图。G0～G6、Android Release及P6-040-I01保持原范围，未标已解决。

## Full未选择场景时默认透视修订

2026-11-04，用户复验仍全黑，并明确澄清“进入了沉浸模式，没有选择沉浸场景，默认来讲应该是透视模式”。触发范围是进入Full后的空环境，不是普通Shared启动自动进入Stage。只读已有日志显示本次普通启动后才记录Full切换请求，首页和常驻面板均出现source_recorded/gpu_committed，首页ready且切换完成，无场景准备/挂载；这些事件不证明最终头显看见面板，前轮首帧修订未通过用户复验，不标原故障已解决。

已确认Stage无条件声明Immersion(default=100,min=0,max=100)，两个Full入口都用Progressive；尚未选择任何场景也关闭透视，留下空黑背景。修订为初始0%、系统可调0～100，默认保留透视，界面明确加载后通过系统调节沉浸度查看；换景不重开Stage或重置当次比例，场景选择记忆和下载校验保持。默认Shared启动与显式Full确认入口保持，未修改未证明有错的启动容器，也未调用内部沉浸度setter或伪造系统能力。SDK6.1.9公开StageImmersionManager在核对范围内只提供读取和监听，依据见[研究记录](full-stage-system-environments.md#未选择场景时默认透视)。

Debug assembleDebug及checkModuleBoundaries通过；编译MainKt字节码确认公开Immersion工厂实参为0/0/100，入口样式静态检查0错误/2个既有collectAsState警告。APK八景目录存在且没有.bundle负载；固定快照84488106字节，SHA-256为6a31fc5956d46220a650d5436786c40b409f790144366c7551b7de40e68780fe。已通过项目install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装，设备主APK摘要一致，无卸载或清数据。

未自动启动/重启、运行Guest、截图、注入或执行主机/设备运行测试，未重读设备build；G0～G6及Android Release状态保持。交用户复验仅本次入口：进入Full且不选场景时是否透视、首页/常驻面板是否实际可见；随后选择场景、用系统调节虚实比例及退出再进记忆。修订已构建安装，原黑屏及面板可见性仍待用户确认，不由静态字节码或安装推断运行通过。

## Full Stage全黑与面板首帧修订

2026-11-04，用户反馈“打开后场景是纯黑的，所有面板也都没有出现”，P6-040-I01待验证。只读读取已有结构化日志、空的logcat/crash缓冲、历史进程退出信息及场景选择文件状态；没有保存的场景选择或场景准备/挂载事件。既有最后会话记录Full切换完成，随后进程因另一次安装更新退出，当前安装摘要已不同于上次交付；这些证据不足以确认本次黑屏唯一根因，不把旧会话完成事件算作当前版本运行通过。未启动应用或自动复现。

静态发现Host纹理提交要求已有source绘制列表，但首次录制依赖已禁用SDK代理的dispatchDraw；子层失效也可能只提交旧树。修订让纹理消费端在源已挂载、具有效尺寸且首次/失效时主动调用同一recordContent，挂载/尺寸/恢复明确请求内容帧，录制中再失效保留到下次；纯效果沿用持久源，仍为UI线程和原Stage时钟，无全窗轮询、CPU读回、新窗口或Guest。没有解除真实GPU首帧门控；新增workspace_presentation状态转换、首次源录制及GPU提交日志，不记录姿态或正文。依据与未证明项见[场景研究](full-stage-system-environments.md#产品版全黑与面板缺失反馈)和[帧管线](full-stage-frame-pipeline.md)。

Debug assembleDebug、checkModuleBoundaries通过，相关UI源及主题根静态样式0错误/0警告，TODO210项与diff静态检查通过；主APK仍为八景目录且没有.bundle负载。最终快照87527310字节、SHA-256为6f75ed2911f39cee0aa56dddadd68f71102a978c5a7b9063ce001f4adc68e005，已用install-linux.sh --configuration Debug --apk <项目内Debug快照> --no-launch保留数据安装，设备主APK摘要一致。使用项目内快照避免并行构建替换待部署成品，没有卸载、清数据或重新初始化。

未自动启动/重启应用、运行Guest、截图、注入或执行主机/设备运行测试，未重读当前build；G0～G6与Android Release结论保持，原故障未复验，不能标已解决。交用户手测：进入Full能否看到首页和常驻面板，首次从“沉浸场景”选择黑独山后的导入/真实画面、系统半透视及退出再进；已有记录缺失时背景为空，不自动选择/下载任意环境。若仍黑屏，新日志可区分HMD样本、摆放、源录制和GPU首帧停点，但日志不替代头显实图。

## Full Stage官方场景选择静态交付

2026-11-04，用户明确反馈固件黑独山独立Demo“已验证可用”，要求将官方环境集成到SpatialStudio的Full常驻操作面板，并指定与当前rootfs/补丁完全相同的缓存机制。本轮已完整提取八套原始Bundle，检查全部成员CRC、模型名/组件数及依赖闭包；发布GitCode scenes-2026-11-04，全部附件匿名完整下载大小/SHA-256通过，目录固定在versions/spatial-environments.json，来源与权利边界见[环境研究](full-stage-system-environments.md)。

app持有目录、校验、私有缓存及成功选择持久化，窗口层使用公开AssetBundle FROM_STORAGE/Entity接口，在完整组件检查后替换当前环境；失败/取消保留原场景，最新请求胜出。常驻原面板新增场景页，保留管理及应用入口，无新增窗口容器。Debug复用“SpatialStudio 调试缓存”无代码base和静态asset splits，选择时导入后加载；不运行时追加资源，不新增Provider或存储授权。初始100%、Progressive允许0～100，换场景不重开Stage；未找到公开Shared全局沉浸度读取接口。

Debug assembleDebug及checkModuleBoundaries通过；新增场景页、面板及主题根的样式检查0错误/0警告；Python编译与209项TODO静态校验通过。主APK仅包含与源目录字节一致的清单，不含.bundle或Demo场景负载，大小87227318字节，SHA-256为8d9af339287243bcaa55f9cef8f56156a2a1745060a537f3b5e3c01be8e7847b。11份本机成品的大小与完整SHA-256全部通过；保留数据安装资源包base及11个归档split，再仅安装正确主应用，设备主APK摘要与成品一致，缓存完整APK摘要由部署器逐一核对。

未自动启动/重启应用、运行Guest、注入输入、取图或执行主机/设备运行测试，未重读设备build；当前固件识别和G0～G6保持原证据，Android Release不在范围。待用户手测：Full常驻面板选择黑独山后自动加载、系统半透视、重复使用缓存、准备中改选/取消、失败保留原场景、退出再进恢复，以及其余七景与实际窗口共存/内存性能；安装和静态检查不代表产品运行通过。

## Full Stage默认位置与尺寸静态修订

2026-11-04，用户报告Full Stage首页初始距离很远且大小不同于Shared，要求统一应用默认生成规则。已恢复指定OTA中普通无caller/placement/special窗口的生成链：沿当前真实HMD完整前向1.75m，初始朝向使用原生pitch/roll权重；初始物理宽高来自实际像素×基础像素米制比例×S(1.75)，Spatial SDK应用不另乘Android第三方普通应用的.8缩放。原制品摘要、地址、SDK公开转换与Evidence见[默认生成依据](full-stage-initial-placement.md)。

产品ModelWindowPlacement统一距离和初始倍率，既有identity owner下的公开convertPosition差分取得当前Stage基础米/px，避免硬编码机器比例；新应用保留各自逻辑尺寸/宽高比，不再全部1.2m宽。首页改为Shared WindowContainerSpecs.LAUNCHER的880×600dp并同步上下界，移除1200/760分母；不再混用旧首页的scale/像素密度，普通已摆放窗口继续恢复。未取得真实位姿前禁用root，首页就绪仍关联真实可见GPU首帧，没有增加源PICO窗口、计时假就绪或动态复现。

Debug assembleDebug、checkModuleBoundaries及spatial-window-host:compileDebugUnitTestKotlin通过，新增规格仅编译未执行；TODO207项及diff静态检查通过。最终APK SHA-256为3859a4dee266327a4cfc650f247394893b99177dcd2976be35242b3fd885f0f1。install-linux.sh --configuration Debug --no-launch在30秒内未发现ADB设备而失败，随后同项目adb-linux.sh devices -l仍为空；本版尚未安装，待连接后继续保留数据仅安装，不卸载或清数据。

未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，没有重新读取设备build；G0～G6及Android Release状态保持。恢复连接并安装后交用户手动对照：首页初始距离和880×600dp布局、不同应用初始尺寸及比例、抬头/低头进入时的落点、拖远拉回的尺寸连续性和已摆放普通窗恢复。系统caller相邻排布、实际C/默认距离覆盖值、绝对头显标定及性能未证明，P6-039保持进行中。

## 固件系统环境定位与独立StageDemo

2026-11-04，用户确认前版自制环境加官方样例IBL有效，但素材粗糙，要求检查SDK默认环境并从指定20261001固件提取Shared Space成品。公开6.1.9 API未发现直接继承/选择当前系统环境的入口；REA定位system.img内/system/priv-app/SpatialSystemEnv/SpatialSystemEnv.apk，包名com.picoxr.systemenv，APK SHA-256为24ab81b7ea0affa7157f74cd19c5c38892d3febc47686eef7cbfb5634dcb11fd。REA归档清单与普通DEX静态分析已将八套包内环境、系统注册列表、WorldSpace回调及原生加载链关联，证据范围与完整路径见[系统环境研究](full-stage-system-environments.md)。

完整提取HeiduMountain、CoastalRetreat及MinimalistBlack的原Bundle和预览，逐成员CRC及源APK字节一致。独立Debug使用未改字节的黑独山87247084字节Bundle，真实模型名heidushan_0411，包含45实体、14模型及自带环境光；不调用内部系统环境服务，不改系统环境选择。通过公开AssetBundle/Entity加载，保留材质、纹理、shader、IBL和变换，初始100%且支持系统0～100调节。

Debug构建及模块边界通过；APK静态核对独立包名、targetSdk36、Bundle不压缩及原始摘要，170980218字节APK SHA-256为300613eed8f6cf6153ea6048eb56d2c8d789f1a59f1050aea6fb80909b2bcd3b。首次安装因30秒内未发现ADB设备失败；用户恢复连接并要求安装新版后，已保留数据仅安装正确独立Demo，设备APK摘要与上述成品一致。未自动启动、开窗、取图或运行测试，未取得当前设备build；源固件版本不替代当前固件识别。用户随后明确反馈“已验证可用”，据此记录黑独山独立Demo的用户验证；未提供加载计数、性能或其它场景证据，不更新整体Gate或Release结论。

## Full Stage进入无界面静态修订

2026-11-04，用户报告有时进入沉浸后眼前没有任何UI，刚触发一次；没有固定步骤、画面或堆栈。Agent未启动应用或自行复现，按静态启动链路修订，不宣称已确认此次故障唯一根因。

静态发现呈现器attach后立即markReady，早于定位/挂载和首帧；首页又以eye.y小于0.25m拒绝位姿，且SDK latestData有初始零位姿占位，单靠高度不能区分真实采样。默认入口在模式提交后可能重复openStage，眼动授权原先也可能提前打断启动。现通过公开DataListener接本次会话采样，按STARTED/SUPPORTED与有限位姿判断，去掉绝对高度门限；回调只写volatile引用，主线程定位，暂停移除监听并隔离迟到数据。没有读取内部timestamp、固定高度回退或按经验草稿强加采样延迟。

首页已placed、未最小化、根启用、正文真实hostFrames大于零且当前bodyRaster可见后才发布就绪；暂停/解绑撤销，恢复等待新采样。显式进入清旧ready，原Shared窗口在整个事务成功后才关闭，超时关闭本次Stage并保留入口及失败状态；默认入口已有就绪呈现器则不重复打开，恢复失败保留入口，不自动销毁保留的应用。首次眼动授权延后到首页就绪与切换完成，既有授权/provider边界保持。原理与未知项见[进入就绪与空白边界](immersive-workspace.md#进入就绪与空白边界)。

Debug assembleDebug、checkModuleBoundaries与compileDebugUnitTestKotlin通过，规格只编译未执行；本轮范围样式0错误，Main保留2条既有collectAsState生命周期提示，未标全范围零警告。扩展追踪/数学及模型访问范围后核对201个外部成员/73个公开类型，最终APK DEX标记通过；TODO与本轮diff通过。APK SHA-256为e4ba4c38449700153d019159afb2de9c535175a26bdac513797b9a3ebed381a2，已按install-linux.sh --configuration Debug --no-launch保留数据安装，pm path和已安装APK摘要一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认正常进入、退出再进入及坐姿/重新定位后的首页显现与位置；若启动失败，原入口应保留可操作并显示失败状态。首次眼动授权前应已有首页，允许/拒绝后都能继续操作；既有滚轮、连续点击稳定性和拖缩仍按原问题待验。延迟recenter、完整系统恢复及真实可见性/性能没有新运行证据，P6-039与设备Gate保持开放。

## Full Stage手势推拉径向静态修订

2026-11-04，用户报告距离尺寸补偿后推拉更费力，最近到最远需要反复抬手，Shared Space较省力。已记录为P6-039未解决用户反馈；没有自行启动复现。源码/SDK没有把窗口scale除入dragAmount的路径，REA/IDA恢复按ClientSceneMarker分发的两套输入轨迹及其默认：球面距离项1+4r、速度约1.88～2；线性距离项1+2r，速度项另有配置且逐轴计算。当前设备实体枚举和运行属性未读取，不能据此断言Stage没有增益或根因已完全确认；制品摘要、地址及Evidence见[径向依据](full-stage-native-motion.md#推拉费力的径向修订)。

产品新增ModelSpatialDepth，用公开InputDevicePose的手位置、HMD局部(0,-.02,+.08)m参考点和恢复的adaptive filter独立积分球面径向，替换SDK事件原半径，继续使用SDK角向和WorldSpace下游抓取锚点/0.3跟随/松手惯性，避免重复增益。初始尺度、距离尺寸曲线与8m上限保持；跟踪缺失冻结半径，恢复及迟到首样本重新建基准，不积分空档。完整球面角向参考帧、启动死区、事件/显示帧节奏及运行属性未闭合，不标原生全链路一致。

最终Debug assembleDebug、checkModuleBoundaries、spatial-window-host:compileDebugUnitTestKotlin通过，新增规格仅编译未执行；TODO/diff静态检查通过。APK SHA-256为`e4ba4c38449700153d019159afb2de9c535175a26bdac513797b9a3ebed381a2`，install-linux.sh --configuration Debug --no-launch已保留数据仅安装成功；有效供给沿用三份已校验Debug静态资源缓存，目标环境清单261103。未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，没有重读设备固件build；G0～G6及Android Release状态保持。

交用户手动检查：从近处向远处一次舒适推手的覆盖范围，再连续拉回及反向调整；慢推与快速推拉是否可控、停手和松手惯性是否合适；远近尺寸是否保持预期，反复抓取及手跟踪恢复是否跳位。原推拉费力问题、Shared手感对照及性能均待复验，P6-039保持进行中。

## Full Stage原生距离尺寸曲线静态修订

2026-11-04，用户报告窗口拖远后比Shared Space小很多。本轮REA/IDA静态恢复WorldSpace的WindowContainerRoot::calculateDynamicScale：S(d)=(.8×max(d,.5)+.1)/C，普通平面AUTOMATIC在创建时解析为DynamicScale；C默认约.839且可覆盖。已核对距离到root倍率写入链，现有远拖入口没有漏调用，原平方根补偿强度不足；原始制品摘要、函数地址、Evidence及模式解析见[距离尺寸依据](full-stage-orbit-projection.md#距离尺寸补偿与固件证据边界)。

ModelDistanceScale改为同一曲线相对生成基准的比值，正系数C相消；保留已有初始尺寸、用户手动缩放与8m产品上限，.45～.5m尺寸保持原生平台段。手势、释放惯性与鼠标滚轮继续共用root统一倍率，正文/附件/Host栅格/输入及遮挡继承同一世界变换，不重配buffer或把倍率折入基础pixelsPerMeter；重复抓取不重设基准，不累积放大。

最终Debug的assembleDebug、checkModuleBoundaries与spatial-window-host:compileDebugUnitTestKotlin通过，规格仅编译未执行；TODO与diff检查通过。APK SHA-256为`96a352848be4c29833182143f3b5e36711023d8d558061e968c99cd5d4ef5e43`，install-linux.sh --configuration Debug --no-launch保留数据仅安装成功；有效供给沿用三份已校验Debug静态资源缓存，目标环境清单261103。未启动/重启应用、运行Guest、开窗、截图、注入或执行主机/设备测试，也未重读设备固件build；G0～G6及Release状态保持，Android Release不在范围。

待用户手测：近/中/远拖动是否按Shared Space程度保留尺寸、拉回及反复抓取是否恢复原尺度、用户手动缩放后再推拉是否保留选择、Linux与Host正文/控件的尺寸及命中是否同步。距离关系与默认模式已静态恢复，绝对物理标定、实际视角、运行属性和性能未证明；P6-039及原故障继续开放。

## Full Stage滚轮与连续点击静态修订

2026-11-04，用户确认鼠标悬停开始有效，但滚轮仍未映射，应用中心普通点击多次后闪退；用户明确并非只点击一下，未提供固定最后一项或堆栈。本次仅按用户反馈记录改善与故障，不扩大为其它控件/注视/设备Gate已通过；Agent未自行启动复现、采集日志或运行测试。

静态确认Window入口没有ACTION_SCROLL，Linux独立被动输入只送移动而无滚动轴。现Window/Stage统一接收滚轮，Host向实际所属二维View发送真实ACTION_SCROLL并保留轴；Linux真实命中独立送WHEEL及frame，含捕获的原路径统一复用公共androidScrollToWayland。SDK scrollDelta横轴取原AXIS_HSCROLL、纵轴已取反，因此先还原再用项目公共转换，保持分数刻度及Shared的单位/方向；模型拖动与Guest捕获旁路Window运输，避免距离双调。无新目标的滚轮只用同一指针最后有效位置重求当前碰撞，不按优先级改派，不注入按钮或聚焦，详见[滚轮与清理分析](full-stage-control-input-coverage.md#滚轮转发与连续点击的取消重入)。

连续点击审阅发现输入清理重入风险：旧cancel/leave先向View回调后才清状态，内层send又无条件清掉外层dispatching；回调若触发焦点/端点退役，可能再次处理旧事件。现先解除所属状态再回调，事件由取出它的操作在finally独占回收，leave用独立副本；Up在onClick前释放捕获，Enter回调已取消则不恢复旧hover，反馈节点退役后不invalidateDraw。未吞异常、未对应用名称特判，缺少堆栈仍不能确认这是本次实际闪退根因或宣称闪退已解决。

Debug assembleDebug、checkModuleBoundaries与compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive及模式入口样式0错误/0警告，140个外部成员/45个公开类型访问核对及最终APK DEX标记通过，TODO和本轮diff通过。最终APK SHA-256为96a352848be4c29833182143f3b5e36711023d8d558061e968c99cd5d4ef5e43，已按install-linux.sh --configuration Debug --no-launch保留数据安装，pm path和已安装APK摘要一致。未启动应用、Guest、开窗、输入注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认：在应用中心列表/详情及内置文件列表上滚动，再检查Linux窗口纵向/横向滚轮和分数刻度；普通正文滚轮不改变窗口距离，按住底柄再滚轮只调整一次距离。原持续悬停、点击和菜单归属保持；在应用中心重复正常分类、详情返回及按钮操作，观察闪退是否再次出现。滚轮实效与连续点击稳定性仍待用户复验，P6-039及设备Gate开放。

## Full Stage系统底柄轨迹与松手惯性静态修订

2026-11-04，用户报告手势拖底柄的移动与惯性仍明显不同于Shared Space。依据用户指定20261001 OTA，已用REA/IDA及原ARM64指令定位WorldSpace的CaptionBar→DragComponent真实消费者；恢复每事件0.3跟随、PLANAR抓取锚点、空间角度权重，以及松手2m/s门槛、20m/s速度上限、逐显示帧0.9衰减和.01m/s停止值。输入稳定器与头部跟随未混作窗口惯性；来源摘要、函数地址、Evidence编号与未知范围见[固件依据](full-stage-native-motion.md)。

产品ModelSpatialDrag直接消费既有SDK拖动事件位置，不再从raw手部位置重建输入球面和重复施加增益；按真实平面抓取offset及当前scale定位root，输入回调立即写Entity。松手独立积分速度，不再用手势55ms显示差距冒充惯性；朝向按系统窗口组dragType=1的角度权重处理。鼠标继续原固定半径及55ms响应；产品.45～8m硬边界碰界停止，未照搬系统6/6.5m越界回归。取消、后台与最小化停止空间惯性并重置呈现时钟，不累计暂停时间。

最终Debug的assembleDebug、checkModuleBoundaries与spatial-window-host的compileDebugUnitTestKotlin通过，相关规格只编译未执行；TODO及diff静态检查通过。APK SHA-256为`8d0bdd0721ac53507ba528e2fb261be50ad44a1a52ba2f75564545cb43483801`，install-linux.sh --configuration Debug --no-launch已保留数据安装；有效供给为Debug静态资源缓存的三份已校验归档，目标环境清单261103。本轮未启动/重启应用、开窗、运行Guest、注入、截图或执行主机/设备测试；没有读取设备新固件build，原G0～G6及Release状态保持，Android Release不在本轮范围。

交用户手动确认：手势拖底柄横移和推拉是否接近Shared、慢拖与快甩后松手是否有对应停下/单向滑动、持续按住急停是否不回拉；从柄的不同位置抓取与远近缩放不应跳位，普通高度应保持较直立而高低角度逐渐仰俯。惯性中重新抓取应立即接管，取消/最小化/后台后恢复不应甩远，8m边界及鼠标固定半径继续有效。Stage输入轨迹配置、最终手感和实际帧率未证明，P6-039保持开放。

## Full Stage鼠标退出与持续状态静态修订

2026-11-04，用户明确复验上一版完全无改善：仍只有鼠标移动时有反馈，静止后无效果，点击可用。此前来源可观察性、指针归属和重复包保护没有解决问题，持续悬停保持失败/待修状态；Agent未自行启动复现或采集事件日志。

静态核对仍有同源HOVER_EXIT无条件leave的分支，缺失/退化空间样本也可被当作未命中；动画没有鼠标停留超时，所属纹理的动画提交与当前RenderNode保留路径本轮未修改。已将被动Exit改为核对该包的真实Stage射线：仍命中当前可见、可交互raster且位于自身范围内时保留状态，不发送Exit或清理接近位置；有效离开才退出，Exit不先进入新目标。无效/退化射线及无法投影的被动包保留最后有效状态，真实Window失焦会取消输入，隐藏/销毁/暂停等原清理继续保留。详情及未知边界见[持续悬停分析](full-stage-control-input-coverage.md#鼠标停留状态与事件流归属)。

本轮没有合成空闲MOVE、固定刷新任务、全场输入盒、按帧碰撞查询或额外羽化计算；只在实际退出包及原有无目标被动包上查询已有碰撞体，反馈静止后靠持有的状态维持。未取得实际包序列，不能把静态分支称作已证明的唯一运行根因，也不能据代码表达的预期声称用户效果通过。

Debug assembleDebug、checkModuleBoundaries与compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive与模式按钮样式0错误/0警告，140个外部成员/45个公开类型访问核对及最终APK DEX标记通过，TODO及本轮diff通过。最终APK SHA-256为7f0e0dff7c45effe16c05a629e3e52d9f3dae4a30b1c4b470aea358fc8c9838d，install-linux.sh --configuration Debug --no-launch已保留数据安装，pm path与安装包摘要一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认：鼠标停在首页按钮中心数秒应保持高亮，顶部导航静止停留后应展开；移到另一按钮、窗口空白或系统区域时原高亮应消退且不残留。再检查点击后停留、窗口隐藏/切页、原点击和拖缩，以及鼠标使用中不被注视抢占。实际效果仍未复验，P6-039与设备Gate开放。

## Full Stage虚拟环境Demo静态交付

2026-11-04，用户要求先以简单Demo确认Full Stage虚拟环境与部分透视效果。新增独立Debug包`com.zkwz.spatialstudio.environmentdemo`，最小Application使用DefaultStage，Manifest声明Progressive、默认50和0～100范围；静态天空/远山、地面网格及参照柱由GLB加载，同景色立方体KTX提供Stage环境IBL。未改变产品工作区Mixed入口，不创建AppGraph或Guest，详细依据、源码、构建与手测步骤见[环境Demo](full-stage-environment-demo.md)。

首版Debug构建、模块边界、GLB/KTX结构与APK素材一致性检查通过；合并Manifest确认独立Application、唯一Launcher及沉浸参数。84363426字节APK，SHA-256=`c5de7f3140492d5a93184fca200ccb15b4ceea623ecc1e778cd18973ca57f52d`，经仅安装入口交付。用户随后确认官方沉浸度可调，但环境全黑；只读已有Logcat取得`scene_load_failed`及`ResourceLoadingException`。这确认首版资源加载失败，不能据编译或系统调节宣布环境显示可用。

静态确认首版GLB/KTX以Deflate打包，未满足不压缩资产契约；现已按Demo构建配置补齐noCompress及分步骤的私有rolling日志。并行普通构建曾覆盖共享输出，检查失败后Shell未停止，发生一次普通Debug保留数据仅安装，未启动或清数据；已隔离Demo构建目录，并在后续安装前核对独立包名、ZIP_STORED及素材字节。最终Demo为84163590字节，SHA-256=`d69582bfc715782c9857b23df2b851190cd75ecdc742f42df100323f8c0e7889`，Debug及模块检查通过，正确独立包已保留数据仅安装成功。未主动启动Demo、开Guest窗口、运行测试或取图，显示修复、部分透视边界及退出恢复待用户复验；未重新读取固件build，不改变G0～G6、阶段状态或既有工作区问题结论，Android Release不在本轮范围。

用户复验不压缩修订后仍无画面。只读现有私有JSONL与同进程SDK日志确认geometry_loaded，随后lighting阶段对自制environment.ktx报ResourceLoadingException、INVALID_CONTENT及Unable to decode texture（资源码7），未到attach；GLB成功不等于已显示。已移除自制KTX生成，改用同版PICO Welcome Space固定提交的原始IBL，8386912字节及SHA-256与Git LFS一致，来源及CC BY 4.0归属随APK保存；场景日志修订official-ibl-1并保留公开资源错误枚举。Debug/模块及APK包名、不压缩/素材字节检查通过，最终APK92550776字节，SHA-256=26e9e12c0ec52c98c196efddcdd7a5d8c0dacdb8d3cba0f3605de015486d92ae，已保留数据仅安装；未主动启动或执行运行测试。实际解码、显示、沉浸边界和退出待用户复验，不标故障已解决，官方成品不代表目标设备Gate通过。

## Full Stage鼠标持续悬停静态修订

2026-11-04，用户报告鼠标进入首页按钮只瞬间高亮，停留后消失，但点击正常；本节交付随后被用户复验为完全无改善，持续hover未通过。静态确认高亮动画没有停留超时，而来源普通字段未被derivedStateOf观察、非鼠标/无目标包可leave、Window与Stage重复包没有归属判断，Stage被动路径未启用已有真实rayCast回退。这些可达路径与现象吻合，未采集运行事件或复现，不宣称已证明唯一根因，详见[持续悬停分析](full-stage-control-input-coverage.md#鼠标停留状态与事件流归属)。

来源现为Compose可观察状态；Window/Stage统一明确Pointer与空间来源分类，非鼠标被动包不清鼠标hover。记录当前hover的设备/指针及已处理Window样本的来源/时间/动作，忽略非所属退出、同源重复或旧Stage包；动作不同的同毫秒真实退出仍处理。Stage有效被动包沿现有真实碰撞求目标；鼠标静止保留最后局部位置，真正移出、换目标、明确空间接管及隐藏/销毁/暂停正常清理，没有周期假MOVE或全场轮询。点击捕获、原Shape内反馈及原业务回调保留。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive与模式按钮样式0错误/0警告，扩展输入包访问范围后静态核对140个外部成员/45个公开类型，最终APK DEX确认这45个依赖类型公开，TODO与本轮diff通过。APK SHA-256为42a46b8076ef216a1eb2fca9bdfb71ee4a159b0d5a4782e9651b28b4c60d54e4，已通过install-linux.sh --configuration Debug --no-launch保留数据安装，pm path与安装包摘要确认一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动检查：首页按钮上停住鼠标应持续高亮，移开后平滑消失；顶部导航停留应保持并展开；跨按钮/窗口、移到空处和点击后再停留应正确切换且不残留。鼠标使用中扫视其它控件不应抢走高亮，真实空间操作切回后注视按授权恢复；原点击、切页和拖缩保持。实际效果与性能未复验，P6-039及设备Gate保持开放。

## Full Stage输入互斥与原按钮高亮静态修订

2026-11-04，用户确认前版整体明显改善，但使用鼠标时注视按钮仍亮，应用安装按钮的高亮与可见尺寸/轮廓不一致。静态确认旧区域将鼠标/注视直接取或，且反馈在原控件外固定16dp圆角、缩放/抬起，与Native Button自己的Shape并非同一出口。业务和布局共用不等于附加反馈呈现相同；原反馈仍未通过本次复验，范围和依据见[输入来源与原按钮轮廓](full-stage-control-input-coverage.md#输入来源互斥与原按钮轮廓)。

现由WorkspaceController持有输入来源，从Shared模式入口/确认的真实事件继承到Stage。鼠标接管即清除注视并停止本会话eye provider，只有明确空间按下/拖动才恢复，鼠标静止、移出或键盘不自动触发切回。区域只消费当前来源，捕获期间不被其它悬停流抢占；既有原始HandInputPolicy处理6.2手射线，不盲信SOURCE_MOUSE。授权和provider生命周期保持，没有记录或持久化位姿/输入正文。

Button/IconButton改用原控件内部LocalIndication。SDK字节码确认BasicButton设置同一graphicsLayer的Shape及clip后才安装自身clickable/indication，IconButton委托同一实现；Full反馈不另测量Box、不硬编码圆角、不加透明命中层或缩放，Shared继续原LocalIndication。其它自有表面的外层额外缩放/抬起也已移除，沿业务clip绘制。新node随attach/detach管理动画，只请求所属raster重绘；真实帧率、像素和性能未取证，不声称完整原生1:1。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive及模式按钮样式0错误/0警告，静态核对89个外部成员/29个公开类型，最终APK DEX确认这29个依赖类型公开，TODO及本轮diff通过。最终APK SHA-256为40b62e83a49f5cb985e659f0b9982d3850a06d233328456152cfa24ecfab4013，已按install-linux.sh --configuration Debug --no-launch保留数据安装，pm path与安装包摘要确认一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动确认：用鼠标进入沉浸，移动/点击/静止时扫视其它按钮不产生注视高亮或角标；真实空间操作切回后，在已授权时注视恢复。安装按钮、刷新/返回、禁用和不同大小/文字状态的高亮应覆盖整个原控件且与命中一致；应用卡片和子按钮不重复缩放；原颜色、切页、窗口优先命中和拖缩继续保持。具体效果未复验，P6-039与设备Gate开放，不据总体改善批量关闭既有问题。

## Full Stage应用导航色域闪退静态修订

2026-11-04，用户报告进入后点击顶部“应用”即闪退，前版不能标通过。静态确定公共rasterColor对所有非纯Vibrant颜色无条件withVibrant(None)，但SDK强调色interaction及部分状态色为Display P3，Vibrant编码明确仅接受sRGB，否则抛IllegalStateException。应用页安装筛选开关在创建时即解析checkedTrackColor，未选中也会执行此路径，触发时序吻合；未采集设备堆栈或自行复现，不称唯一运行根因。

已按Unspecified、纯Vibrant、含Vibrant标记的sRGB、普通/广色域四种情况处理。只有已编码的sRGB才去标记，普通及Display P3颜色原样返回，保留色域及alpha，不捕获异常跳过控件或强制改成sRGB。修订后字节码确认非sRGB分支不能到达withVibrant；依据见[配色契约分析](full-stage-control-input-coverage.md#点击应用导航闪退的色域边界)。

Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，规格只编译未执行；公共immersive样式0错误/0警告，86个外部成员/27个公开类型访问检查通过，TODO及本轮diff检查通过。最终APK SHA-256为5684d72623ab47bd06528f2ef19be126c240557831be31b3703023429b831714，install-linux.sh --configuration Debug --no-launch已保留数据安装，部署确认的安装包摘要一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试；Android Release不在范围。

交用户手动重新进入沉浸，点击顶部“应用”，确认页面可持续显示，再切换安装筛选、使用刷新/搜索及进入设置；原黑块、鼠标/注视反馈及正文材质的验收继续保持开放。原闪退未复验，P6-039及设备Gate不关闭。

## Full Stage公共控件与被动输入静态修订

2026-11-04，用户报告应用中心安装筛选开关未选中时发黑、刷新图标发黑，鼠标移动和眼睛扫过控件仍完全无动画；上一版hover不能标通过。静态扫描将18个内容文件40处按钮/图标/开关/勾选/滑块调用统一委托WorkspaceControls，按SDK字段解析纯Vibrant并保留原RGBA和alpha；管理页更新/恢复弹窗同样覆盖。现有自有可交互表面补齐可录制反馈，Shared继续原配置，没有替换全局主题。覆盖清单及边界见[控件与输入分析](full-stage-control-input-coverage.md)。

鼠标入口补充明确Pointer的无按键MOVE及touch/generic两入口；被动包无UI实体时用公开Scene.rayCast查询同一真实碰撞几何，不重选优先窗口。SDK原指针检测器只在按下时建立目标，Linux现另将被动纯移动交既有sink，不发送按键、不activate。眼动复用既有授权provider，每显示帧至多一次真实命中查询，目标局部视觉状态驱动控件高亮和展开，不模拟输入、持久化或记录眼动；退役眼动目标不取消其它窗口的鼠标捕获。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行；JVM静态核对85个外部成员及27个公开类型，最终APK DEX确认这27个依赖类型均PUBLIC，未恢复包内producer引用。公共immersive路径样式0错误/0警告；扩大到18个业务文件仍有12项既有扫描错误（11项播放器固定色标注、1项最近文件边框）及34项建议，未为了扫描改动既有设计，也不称整范围样式通过。TODO及本轮diff检查通过。

最终APK SHA-256为6bede84b5d08b16cc20c239ff7c59e79248d33b4d8920a3b82af217a67ffc7af，按install-linux.sh --configuration Debug --no-launch保留数据安装；仅查询pm path及已安装APK摘要确认一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行主机/设备测试，Android Release不在范围。

交用户手动检查安装筛选两状态、刷新/返回、设置开关及其它控件颜色；鼠标不按下扫过Host控件与Linux正文时的反馈；已授权眼动下Host导航/控件高亮和停留展开；进入/退出、重叠区光标及点击、拖缩和Shared视觉。真实事件包、可见像素、性能和正文玻璃材质仍待复验，P6-039及设备Gate保持开放。

## Full Stage进入即闪退静态修订

2026-11-04，用户报告点击进入沉浸模式后应用直接退出。静态检查发现前版ModelUiInput在Scene初始化时跨包构造SpatialUI 1.2.5的PointerInputChangeEventProducer；SDK及最终APK确认该类无PUBLIC标记。Kotlin可见性抑制不能改变JVM访问权限，这条初始化路径存在确定的IllegalAccessError缺陷；未读取运行日志或自行复现，不能冒充已取得崩溃堆栈或证明唯一根因。依据和修订见[输入适配分析](full-stage-raster-colors-animation.md#进入沉浸即闪退的静态修订)。

已删除该字段、构造及clear调用，改用JVM公开类型和成员建立hover元数据封装，再关联原MotionEvent；不新增另一套手势识别，不改跨窗命中或隐藏错误。Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格仅编译未执行；APK DEX静态核对替代类型公开且ModelUiInput无包内producer引用，TODO及本轮diff检查通过。最终APK SHA-256为8a06bba521cdf66254127d6415975a1fad36a58417f88e31a77c3414d26fbd0b，按install-linux.sh --configuration Debug --no-launch保留数据安装，部署确认的已安装APK摘要一致。

未启动应用、Guest、开窗、注入输入、截图、采集运行日志或执行主机/设备测试，Android Release不在范围。交用户手动点击首页进入沉浸，确认不退出、首页/常驻面板正常出现，再检查鼠标移入高亮、停留展开与退出切换；进入闪退尚未复验，正文材质/字体采样和其它P6-039验收仍开放。

## Full Stage鼠标悬停入口与正文外观边界

2026-11-04，用户复验确认前版高亮/停留展开仍完全缺失，模式按钮错误出现在所有栏目，并新增正文颜色、纹理及字重观感与Shared不同的反馈；前版动画不能标通过。静态修订增加Stage Window级真实鼠标hover入口，在Compose空间命中路径过滤前恢复SDK元数据，仍只交给实际entityUUID所属UI；window坐标用Global、modifier用Local。模式入口仅HOME可见，其它栏目仍组合返回退出监听。移除raster整页默认黑色前景覆盖，Full正文显式复用PicoTheme，Shared菜单/搜索恢复默认组件配色；没有重写ManagementPage或调整字体字重。

已确认Shared默认Material.Regular与Full固定FileManagerColors.Surface灰底/独立纹理不是同一种背景；二维颜色回退不包含原生Vibrant混色。正文外观差异仍未解决。Host栅格收敛可能影响字体采样，但没有像素证据证明粗细变化的唯一原因；未贸然增加所有窗口的GPU预算。入口、官方资料、SDK静态证据及限制见[分析记录](full-stage-raster-colors-animation.md)。

Debug assembleDebug、checkModuleBoundaries、compileDebugUnitTestKotlin通过，规格只编译未执行。样式整范围扫描为1错误/16警告，唯一错误是ManagementPage.RecentFileRow在HEAD已存在的border，不属于本轮修改；保留现有页面设计，没有为消除扫描结果顺带改边框，不能称整范围样式通过。TODO与本轮diff检查通过。最终APK SHA-256为9b518ad3ff67861215281d223f8ecaf59049bb12d53ea7fc645c42b52e645358，install-linux.sh --configuration Debug --no-launch已保留数据安装，部署确认只读取pm path及已安装APK摘要且一致。未启动应用、Guest、开窗、注入、截图、采集运行日志或执行任何测试；Android Release不在范围。

用户手动检查：首页独占模式入口，其它栏目返回退出确认保持；导航/菜单移入高亮、停留展开、按下释放动画及切页后持续响应；优先命中平面和角标接近不回退。正文仍应对照Shared检查颜色、材质、字重和清晰度；事件包、真实帧率及性能未证明，P6-039和设备Gate保持开放。

## Full Stage离屏配色与动画提交静态修订

2026-11-03，用户复验仍见首页菜单、搜索框和常驻面板发黑，导航/菜单可点击但无高亮、停留展开或按压动画，前版未通过本次复验。静态确认设备PicoTheme存在纯Vibrant角色，普通离屏纹理不能按基础RGBA资源理解；子节点动画失效也不保证独立HardwareRenderer重新提交。现通过控件颜色API读取SDK原生二维配色，统一ModelRasterScope及动画帧请求，补齐导航/菜单/搜索/管理按钮的可记录反馈，并修订未裁剪范围和Pointer交互器识别。没有改写全局主题或点击目标，证据与边界见[分析记录](full-stage-raster-colors-animation.md)。

Debug构建、模块边界和规格源码编译通过，未执行测试；样式0错误/1项既有生命周期建议，TODO207项及本轮diff检查通过。APK SHA-256为140f0d06bc4fafe24f900393b6952906f041e50cb968563f2a3ab5e0d7b08195，按install-linux.sh --configuration Debug --no-launch保留数据安装并核对安装包摘要；未启动应用或动态测试，Android Release不在范围。

交用户手动复验各菜单/搜索/常驻面板可读，移入高亮、停留展开/放大、按下释放反馈连续，切页后不停止，搜索输入和窗口优先命中保持正确。具体运行根因、真实帧率和GPU预算仍未证明，不关闭P6-039或设备Gate。

## Full Stage顶部导航原生组件静态修订

2026-11-03，用户反馈首页导航进入正文、选中项黑块、移入无动效以及点击后消失。静态对照当前SDK TabBar字节码及固件View分发，确认顶部-88dp偏移被取反、替代Button/前景颜色与原生不符，以及原空间RenderNode hover不能自动作用于独立GPU raster。已恢复TopFront/TopCenter/-88dp，使用原生选中前景角色与固定88dp画布内裁剪/alpha，实际命中位置驱动即时高亮及延迟展开；应用中心/设置侧栏接入同类可录制反馈，通用Full附件改为可读浅色底板。旧动态高度造成反复GPU目标分配是可确认风险，尚未证明是点击消失的唯一原因；原生材质、参数和边界见[组件分析](full-stage-native-tabbar.md)。

Debug构建、模块边界和规格源码编译通过，未执行测试；样式0错误/0警告、TODO207项及本轮文件检查通过。APK SHA-256为d5b5f254cd0fbf3784d925f1252afcc0a5abd8584a1c4b84ac4b2a5b31b1f782；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功，设备base.apk摘要一致；未启动或执行动态测试，Android Release不在范围。

交用户手动确认导航处于主窗上方、选中首项可读、移入即高亮且停留展开、移出收起、反复切页后导航不消失，以及分类/设置侧栏和弹窗文字可读。实际hover包、黑块与消失复验、材质外观及性能均未证明，P6-039保持开放。

## Full Stage羽化过渡与缩放角接近显示

2026-11-03，用户要求暂时移除Full Stage左侧操作按钮、补齐焦点改变时羽化的生成/消失动画，并让左右下角缩放角默认隐藏，仅鼠标或视线接近时显示。静态实现已加入新旧遮罩交叉渐变、反向中断连续处理、第三关系的一次GPU快照及v4标量进度通道；普通动画不重新模糊或导入遮罩。缩放角保留局部发现命中面，靠近渐显、拖动保持、离开渐隐；视线通过系统EYE_TRACKING运行时授权，未授权仍可用鼠标，位姿不保存或记录。局部720ms复用既有整窗曲线，不称为原生局部常数，依据和预算见[实现记录](full-stage-feather-transitions.md)。

Debug构建、模块边界、40项JNI导出和规格源码编译通过，未执行测试；Rust格式、样式0错误/0警告及TODO207项通过。APK SHA-256为c3ad99d10373185c535af56ec2b6669114202714cdb9bb50ebe084525d7da014；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功，未启动应用、Guest、开窗、注入、截图或运行测试。Android Release不在范围。

交用户手动确认左右角标初始隐藏、鼠标/视线靠近与离开动效、缩放保持及左侧面板消失；Host与Linux窗口相互聚焦和快速反向/三主体切换时羽化平滑连续。真实权限交互、遮罩执行、光标所在平面、显示流畅度及性能仍未证明，P6-039保持开放。

## Full Stage原生命中平面静态修订

2026-11-03，用户确认前版 APK a7ab40f51e80ee1043f0c7080532b302f2d1e3c176626bde3e7fd92594e14886 已能点击选中A，但系统鼠标仍落在物理前方B的平面，点击后改派方案不符合要求。本轮目标改为悬停阶段即命中A的实际平面；以上为用户事实，Agent没有动态复现，Android Release不在范围。

已新增ModelHitPlanes统一注册窗口主体及附属叶的真实Stage碰撞面，按持久主体优先级及同组层序做观察点投影差集；无覆盖保留简单shape，完整覆盖撤去碰撞，部分覆盖用单份1mm剩余static mesh，状态/几何签名未变不重建，资源两显示帧退役。停用旧Attachment代理原生命中并分离逻辑显隐，业务ComposeView与GPU记录保留。删除ModelPriorityInput和聚焦回调拦截，ModelUiInput只从原生实际命中UUID向自己的UI运输事件；Linux/手柄拖缩沿用原路径。SDK/固件依据、主线程网格成本、HMD投影和旧代理原生命中缓存的未验边界见[实现记录](full-stage-native-hit-plane.md)。

最终Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，规格源码只编译未执行；SpatialUI样式0错误/0警告，本轮文件diff及TODO207项通过。静态APK检查确认包含ModelHitPlanes/ModelUiInput且旧ModelPriorityInput已不在DEX中。最终APK SHA-256为`35fb31563e6aa4c63663bb2b24e4097fedc3d90dc68a9a20634a31647d50bcc0`；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功。未启动应用、初始化Guest、开窗、输入注入、截图、日志采样或执行测试。

交用户手动确认：不点击而只悬停时，A优先且处于B之后的覆盖区域应使系统鼠标落在A平面；B未覆盖部分仍可正常操作。随后检查点击/菜单/滚轮与落点一致，首页/播放器持续出图及视频更新，移动柄/缩放角和手势可用，连续移动重叠窗口没有明显卡顿。真实落点、旧代理排除、持续出图及资源开销均未证明，P6-039与完整Gate保持开放。

2026-11-03的[网络初始化Debug仅安装](network-initialization-20261103.md)：最终Debug为83965349字节，构建、模块边界、下载清单及负载排除检查通过；保留数据覆盖安装，已安装APK摘要匹配。未执行应用启动、初始化、Guest或运行测试，固定镜像下载与补丁链由用户手动验收；Release不在本轮范围。

## Full Stage优先点击实际入口静态修订

2026-11-03，用户对前版Debug（APK摘要d55ccd5277f90b775bf179b7b67331511a20c7ba0073244442ea794f3817f519）复验仍失败：A视觉在前但物理在B后，点击A的重叠区域会聚焦B。本轮没有Agent动态复现，Android Release不在范围，原问题保持待验证。

静态复核确认SDK实际Initial事件的当前/历史位置属于接收Modifier局部坐标，原MotionEvent仍为owner原事件；此前将Activity事件XYZ当作Stage Global的前提不充分。已将选择入口接到每个真实Host面板和Stage，使用源局部位置及实际平面重建射线；旧来源的聚焦/弹层处理尊重消费和本次归属，旧Linux指针/控制叶回调不能重复提升B。正确源附件保留SDK原流，跨附件才路由，避免同ComposeView重入保护吞掉点击；可见高优先级区域暂不可交互也不下漏。Window.Callback仅对已重路由Host捕获流保持虚拟设备身份，固件保留设备头但只复制当前样本的边界已记录；回调是否被绕过并未证明，不作为既定根因。

最终Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过，后者只编译规格源码；本轮文件diff检查、SpatialUI样式0错误/0警告及TODO207项通过。最终APK SHA-256为`a7ab40f51e80ee1043f0c7080532b302f2d1e3c176626bde3e7fd92594e14886`，install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功。未启动应用、初始化Guest、打开窗口、注入输入、截图、日志采样或运行任何测试。

本版待用户手动复验：先聚焦物理靠后的A，在与B重叠处点击A正文及控件，应投递给A且B不被提升；再覆盖Host/Host、Host/Linux、Linux/Host和Linux/Linux，以及菜单、右键、滚轮、按住跨重叠区和移动柄/缩放角标。只需按实际使用场景确认，不以静态构建或安装替代原故障复验。源码机制、固定SDK边界及其他未验项见[当前说明](full-stage-priority-input-host.md)。

## Full Stage优先点击与Host图层静态修订

2026-11-03，用户报告优先窗口可见但重叠区点击落到物理前窗、系统播放器局部羽化失败/大遮挡透明、菜单及Augment被父正文盖住、常驻管理面板黑屏，并要求常驻面板可移动且不能关闭/最小化。以上为用户事实；本轮没有运行复现，Android Release不在范围。

静态定位到显示/输入排序分离、当前RenderNode在自身commit后被清空、TextureView帧通知为空和Video显示叶缺少同组层序。现增加持久主体优先输入与真实完整流捕获、Host本地二维组件路由、Linux原sink及鼠标控制叶复用；最终硬件Canvas统一羽化/alpha，保留当前root至后继提交，真实视频帧驱动提交；Video叶使用公开SortAsUIElement归一同组距离并按子层偏置排序。常驻列表改为独立可移动persistent主体，Scene与模型入口禁止关闭/最小化且固定尺寸。手势/控制器的位置识别保持SDK路径；固定SDK输入适配器及运行未证边界见[实现依据](full-stage-priority-input-host.md)。

最终Debug assembleDebug、checkModuleBoundaries、39项JNI导出及compileDebugUnitTestKotlin通过；后者仅编译规格源码，没有运行测试。SpatialUI样式0错误/0警告、TODO203项和diff静态检查通过。最终APK SHA-256为`d55ccd5277f90b775bf179b7b67331511a20c7ba0073244442ea794f3817f519`；install-linux.sh --configuration Debug --no-launch已确认保留数据安装成功。APK使用本地testing供给及环境配方261102-1，没有启动应用、Guest初始化、开窗、输入注入、截图、日志采样或性能测试。

用户手动确认重叠区的点击/右键/滚动与按住跨窗归属，文件菜单/播放器Augment显示和点击，播放器播放/暂停、大小遮挡及缩放后羽化/视频恢复，常驻列表静止显示及移动柄、普通鼠标和手势拖缩、文本编辑与首页恢复。此版本的优先点击已获用户复验失败：A视觉在前但物理在B后，点击仍聚焦B；其他项目未获新增结果，未标已解决或Gate通过，后续入口修订见本页最新记录。

## Full Stage八米随帧羽化与Host材质静态修订

2026-11-03，用户要求最远8米与原生同类顺滑刷新，报告首页/系统播放器聚焦后仍透明截断，左侧操作按钮也可能被裁。上述为用户事实；本轮没有重新运行复现，禁止Agent动态测试，Android Release不在范围。

静态确认原生运动/dirty后连续30个视图更新可走扩边模糊，不存在200ms固定门控；现删除5Hz，随显示帧合并最新请求，缓存未变占据轮廓和接收图像，单任务不积压。鼠标、手势、滚轮、显示边界和尺寸补偿共用8米，旧位置首次检查后收敛，静置不跟随头移动。ignoreFeathering实际仅豁免depth-easing receiver，不是深度开关；现Host正文与全部附件由实际GraphicsLayer提交GPU Surface、独立Stage VideoMaterial显示，最高family统一depthTest，SDK保留布局与输入，帧确认关联彩色Surface实际commit，旧目标两帧退役。

Debug构建、模块边界、39项JNI导出、更新后的测试源码编译与样式/TODO/diff静态检查通过，未执行测试。最终Debug APK SHA-256为`52a49cb5f04b93f6d7231aecdf6a34480f43bbc04f41631f711e9811c1116dcf`，install-linux.sh --configuration Debug --no-launch确认保留数据安装成功，详情见[本版记录](full-stage-eight-frame-host.md#静态交付与用户手测)；未启动应用、开窗、注入输入、截图或性能采样。整幅Host UI与视频、hover/命中、缩放恢复、羽化实际FPS和资源开销待用户确认，未标截断已解决或完整Gate通过。

## Full Stage轮廓模糊与Host羽化静态修订

2026-11-03，用户要求弃用单圆，改用原生整组轮廓固定扩边再模糊，报告急停明显回弹及Host自制应用聚焦后被截断透明。以上为用户提供事实，Agent未自行复现；当前禁止所有动态测试，Android Release不在范围。

已接入每caster共享256×224 GPU轮廓、十二方向4～28纹素扩边、纵横43tap/21半径与pow(R,2.5)，明确GPU pass和scratch复用，无CPU像素回读；完整透视采样用于正文和附件，Linux v3 HB引用最终blit、控件64×64 GPU视觉叶保持原命中。欠阻尼弹簧已删除，急停按既有55ms响应单调收敛；该值不是固件停止常数。HandleRayPoseStabilizer默认3帧及0.6°/8°每秒/5mm/0.12m每秒已恢复，窗口级停止参数仍未知。Host真实离屏层用限定SDK6.1.9的internal适配器屏蔽系统额外羽化，不冒称公开API。

本轮Debug/模块边界、39项JNI导出、更新规格源码编译、Rust格式/样式及文档静态检查通过，最终APK SHA-256为`0bd791569cc0f812a1885c9466f5a762b39b32c91f151334b5e320de6232ebd5`；install-linux.sh --configuration Debug --no-launch确认保留数据安装成功，见[当前记录](full-stage-contour-feather.md#静态交付与手动确认)。没有启动应用、执行测试、截图或性能采样；实际AGSL/硬件纹理导入、方向、Host截断原故障、控件图像与帧率待用户手动确认。真实FOV和应用内容alpha孔洞未恢复，不把同类普通模式实现标为完整原生1:1，也不改变P6-039或GPU Gate状态。

## Full Stage主体优先级与整组羽化静态修订

2026-11-03，用户报告附件不随正文羽化、离开焦点即撤销、多Augment产生密集小圆、首页初始过低/短时间不能操作及手势需要多次推拉。以上为用户事实，本轮未自行复现；禁止动态测试，Android Release不在范围。

已改为创建/明确激活提升主体family持久排序，点击拖动柄即激活，悬停移出不重置关系；一个来源family完整轮廓合成一个带最小半径与宽过渡的圆，映射到正文、关闭/最小化、拖动柄、侧栏和缩放角标。关系按几何/成员/priority失效后至多5Hz后台计算并保留。首页与未保存位置的新窗按头显水平朝向、眼睛高度前方2.2m生成，有效位姿前不挂载首页附件。静态固件恢复手势径向默认距离×速度增益并接入，保留鼠标固定半径与11m上限；原生羽化是整组轮廓固定扩边/模糊，产品单圆仍为近似。

Debug assembleDebug、checkModuleBoundaries、39项JNI导出及compileDebugUnitTestKotlin通过；新增7项规格仅编译未执行，样式0错误/0警告、Rust格式及TODO/diff静态检查通过。最终APK SHA-256为`e1331fca70289f0e051a1ae2ec224b815ce3dacce3ff3e33af32db9f7ae4b16b`，install-linux.sh --configuration Debug --no-launch确认保留数据安装成功，未启动应用、运行测试、截图或性能采样。输入坐标、初始点击原故障、整组图像连续性、手感与帧率待用户手动确认，P6-039及完整Gate保持开放；公式地址、参数及限制见[当前说明](full-stage-family-priority.md)。

## Full Stage鼠标球面与视线投影静态修订

2026-11-03，用户反馈第三方应用缩放原画面区缺灰色预览、鼠标横拖距离不断增加、距离尺寸缺补偿，以及聚焦后方A时前方分离B未羽化。用户当前禁止动态测试；本轮仅本地静态分析、修改、Debug构建和保留数据安装，未启动应用、运行测试或收集设备运行证据。

已改为固定半径的鼠标球面拖动及惯性投影；遮挡使用观察点射线与窗口平面的等价二维截面，羽化前方遮挡者，不要求物理相交；保守圆覆盖全部截面顶点。灰色缩放层前移并关闭深度测试，frameReady不能隐藏仍在进行的预览。距离尺寸为固定生成基准的平方根近似，固件最终函数未恢复，不宣称1:1；详细机制与静态调查见[修订说明](full-stage-orbit-projection.md)。

Debug构建、checkModuleBoundaries、39项JNI导出匹配及compileDebugUnitTestKotlin通过；新增8项回归规格只编译，未运行。SpatialUI样式0错误/0警告；最终APK SHA-256为`2c6386cfbd3e02ece7d914058f2d2ccebc7cd8ed1f3022001850b4efcf44c596`，install-linux.sh --configuration Debug --no-launch确认安装成功。实际鼠标/手势输入、灰色预览、遮挡图像及帧率均待用户手测，P6-039与完整Gate状态不因构建安装改变。

## Full Stage遮挡卡顿的用户反馈与静态边界

2026-11-03，用户报告窗口遮挡后拖动严重卡顿，要求整窗面积透明与相交局部羽化、窗口/Augment统一关系及父子同组排除；随后明确允许尽可能贴近系统直接实施，并要求11m拖放及首页初始正对用户。用户随后明确要求安装，最终Debug已通过install-linux.sh --configuration Debug --no-launch保留数据仅安装；未启动应用、运行主机/设备测试或性能采样，没有新的运行结论。

现已实施5Hz场景统一注册/后台网格评估、35%/30%整窗渐隐及宽软圆近似；删除动态凸碰撞重建，Linux v2参数按窗口合并并只重放匹配的内容FBO，Host在实际图层隔离局部效果。普通窗口与附属组件同family不互相遮挡，子组件整窗alpha与父窗取较小值。拖放目标及惯性显示位置上限11m，移动柄按住时滚轮调远近；首页等待有效HMD位姿，在前方2.2m生成并朝向观察点。具体参数、固件差异、资源/输入边界见[当前实现](full-stage-native-occlusion.md#当前产品实现)。

Debug assembleDebug、checkModuleBoundaries及compileDebugUnitTestKotlin通过；JNI导出检查39个方法匹配，新增3项滞回/反向动画/11m回归规格仅编译未执行。 最终Debug APK SHA-256为`c553fcf267f134bfdb932240a1ac78110ffb5730b12227ff71aead1a9000736c`。样式、TODO与diff为静态检查；最终Debug已保留数据仅安装，安装入口确认成功，未启动或运行测试。原遮挡卡顿、圆形软羽化观感、父子命中、滚轮远近和首页生成位置由用户手测，不标已解决或Gate通过，P6-039仍进行中。

## Full Stage拖动随动与缩放透明修订

2026-11-02，PICO Swan、PICO OS6.2.0（设备build display为6.2.0）、Android16/API36、Spatial SDK BOM6.1.9；APK为Debug versionName1.0/versionCode1、targetSdk36，供给清单1.0.56与APK版本分别记录。用户确认上一版移动轨迹接近原生，但快速停止缺惯性；Mousepad、Firefox等Linux路径符合部分预期，首页/内置文件管理器/内置播放器缩放时正文不退、结束后不能点击，终端角标缺失，并要求薄平面热区、悬停放大及Full导航/分类栏动效。用户中途允许必要动态测试，现已明确停止；以下设备结果均在停止前取得，之后仅静态整理，不追加设备操作、主机运行测试或安装。Android Release不在范围。

移动中保持原55ms位置lerp/旋转slerp响应；指针停止25ms或松手后，保留显示速度，以20rad/s、阻尼比0.55的弹簧越过目标后衰减收敛，不继续外推目标。四项新增JVM覆盖移动随动、按住急停越过目标、释放保留速度及停止后继续拖动；与6项缩放、7项面板测试合计17项通过。参数为本项目调校，不把[固件局部静态参考](full-stage-native-motion.md)解释为已恢复完整原生曲线，实际头显惯性手感仍待用户确认。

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

新增WorkspaceAugment/TabBar/Toolbar/Subwindow/SpatialPopup/AlertDialog/Snackbar接口及统一面板动效，导航复用原图标、文字与SDK公开度量；Popup沿用源面板位置计算器，嵌套归属和点外/Back规则不再固定成右侧面板。SDK Snackbar依赖窗口上下文，Full改为自有队列与超时/操作回执；其opaque Duration不读取私有字段，使用独立可读契约。接口、边界与测试判据见[组件契约](immersive-window-components.md)。

新增6项缩放和5项面板生命周期定向JVM已通过，Debug编译及模块检查通过，新增沉浸UI样式0错误/0警告。受控源码工作流已完成源码校验，首次构建因SDK同名System遮蔽java.lang.System产生nanoTime解析错误而失败；已显式限定Java时钟并经项目正常入口编译成功，不改写工作流的失败状态。普通管理入口及无Linux窗口确认后，已按正常按钮和确认进入Full。首次Host专项在预览期保留旧buffer、显示新几何，但最终等待超时；Activity实测Stage根View为2560×1440，目标附着面板为2560×1600，证实LocalView尺寸不是该面板尺寸，原确认条件不可能成立。已改为面板实际draw尺寸与后续Stage硬件帧提交关联，并保留revision/尺寸拒绝迟到回调；用户停止测试后没有复验；该修正仍待验证，不以固定延时冒充提交。弹层最终位置/命中、实体操作与光学体验未标通过。

停止设备操作后，静态修订补齐源附着面板LayoutCoordinates坐标、dp动效密度换算、外部尺寸排队、原生焦点清理、最小化保持附属组合状态及几何/展示配置更新不重建弹层条目；展示配置改用原位状态，保留入退场及嵌套组合，模态转换单次清焦点。两条新增定向用例只编译未执行。最终源码经Debug编译、模块边界及测试源码编译通过，新增沉浸UI样式0错误/0警告，TODO203项及diff检查通过；APK SHA-256为965926f22be898f92714a914bf4a4965b863684980a8546df470b04ca6988040。未执行新增测试，未安装此最终静态版本，设备仍为停止前版本。之前11项JVM属于停止前结果，不代表这些后续修订已运行验证。

## 沉浸工作区交互故障与常驻窗口列表

2026-11-02，用户在上一轮安装的Debug中反馈：首页无法鼠标点击，拖动和缩放无效，首页/应用中心/设置导航未显示；要求拖动柄旁直接提供最小化/关闭，并提供不可关闭的恢复列表。这是用户实际反馈，不将上一轮编译成功或旧Demo成功当作本版运行通过。当前仅静态定位，尚未证明具体运行根因，不执行启动、输入注入、截图或其它测试。

静态发现原生AttachmentPanel被自建CollisionComponent/InteractableComponent覆盖，原生内容使用自适应尺寸而模型按预期像素尺寸缩放，附属面板的测量尺寸也只在SDK回调中读取。上述做法有输入路由、可见区域及挂载更新不一致的风险；尚未证明哪一项是目标设备故障的运行根因。依据同版官方面板挂载说明，当前改为明确像素尺寸/居中对齐、正文填满实际缓冲，并在Compose中捕获各窗几何、最小化状态和附属面板测量尺寸，再驱动挂载更新。未测量完成的附属面板停用命中，禁止作为透明占位参与交互。

原生Host界面由SDK处理真实点击，正文只观察按下以激活所属模型，不生成映射点击；Stage空间指针只监听自有Linux内容碰撞，拖缩识别器只监听可见柄/下角。移除Host面板自建碰撞及透明多边形裁切，保留自然不透明面板和SDK输入，不再声称Host已完成精确遮挡/软羽化；Linux平面仍保留原两步位置映射及局部遮罩。管理正文固定显示六项导航，管理缩放下限复用主窗口最小可用尺寸；这些修改仍需复验原故障。

每窗（含管理窗）在蓝柄两侧各有一个独立小面板，分别最小化和正常关闭，未铺跨过柄或角标的透明操作条。常驻窗口列表直接归Stage owner所有，不属于可关闭/最小化的ModelWindow；列表能重新打开主窗口、进入真实应用中心及恢复/激活运行窗口。真正关闭的Linux应用遵守正常关闭及保存提示语义，从列表中的应用中心重新启动，不保存失效WindowId伪装恢复。最小化保留Host正文组合状态并停用原生面板，关闭才解除挂载；移除焦点窗先清理焦点及输入，列表在所有模型窗关闭后仍保留。

最终Debug的assembleDebug及checkModuleBoundaries通过（283项，13项执行）；新增沉浸组件样式检查0错误/0警告，TODO203项及diff空白检查通过。扩展扫描Main/ManagementPage时仍有既有的管理页border规则1错误及15项状态收集建议，已对照Git基线确认，不作为本轮全量样式通过。APK SHA-256为00525557f510806c42e6943d957ed50314892a50762dbc5198e23ebd932c73be；已由Debug/no-launch入口保留数据安装，部署摘要核对一致。未启动应用、运行Guest、测试或截图，原故障及新增按钮/恢复列表行为仍待用户手测，Android Release不在本轮范围。

## 沉浸工作区组件静态构建与仅安装

2026-11-02，按用户本轮要求由Demo进入正式组件实现；目标为PICO Swan/OS6.2.0、Android16/API36，工程BOM6.1.9。当前会话没有授权Agent测试，因此本轮只静态分析、Debug编译打包、模块/样式检查与仅安装，不启动应用、Guest或探针，不截图、不执行单元测试/smoke/设备测试；旧Demo确认不继承为新版功能通过。

主窗口提供Shared/沉浸切换及明确的销毁窗口确认；默认Shared不变，确认后关闭原Linux实例/Host窗口并等待注册表清空，再切换Stage与主入口。Full直接持有LinuxGPU目标与输入，管理面板也使用同一ModelWindow；下方仅拖动柄和左右下角圆角L形缩放指示，侧栏提供功能操作。Stage重建先退役旧呈现器再接受新Surface，关闭幂等，后台释放输入；实体行为仍待手测。

局部遮挡采用头显投影后的实际凸交集，Linux最终GPU blit执行窄范围alpha羽化，最大12mm且不超过18像素；同一交集的可见补集生成薄凸碰撞片。Host精确裁切和命中覆盖曾进入首版，但用户报告交互故障后已移除，当前不承诺Host同等软羽化；最新限制见上方交互故障记录。所有路径通过版本1、稳定WindowId、Surface handle和尺寸约束传输，不记录姿态/正文。实际光学遮挡、注视角标、隐藏区穿透、动态resize映射与性能均未验证。

文件管理正文从原Activity提取为FileManagerBody，两种模式共用业务；Host媒体复用原解码控制器/正文，翻译/图片及通用Augment、确认框、文件弹层和提示已有模型挂载。应用中心沿用正式目录与启动业务。常用挂载能力已编译不等于系统IME、截图工具及全部复杂弹窗已迁移验收；完整待测清单见[组件说明](immersive-workspace.md#8-本轮检查与用户手测)。

受控场景工作流run-e9188cea-7020-4ff4-8db3-3d099f49d614的源码与assembleDebug构建模块完成，但总交付Gate因direct_linux_models/reusable_components缺少行为验收证据而blocked；没有降低原验收要求或为通过Gate启动测试。另按项目入口完成Debug构建和checkModuleBoundaries，JNI导出/签名/资产等构建必需校验通过；新增UI样式静态检查0错误0警告。工作流状态不作为安装阻碍，也不把构建成功改写为功能通过。

收尾版本补充Stage旧呈现器先退役、就绪后才允许主入口交接及幂等清理，媒体源失效显示错误而不在组合时抛出异常，并补齐Back/平台返回去重、父窗弹层优先关闭及冻结能力策略。最终按项目入口assembleDebug和checkModuleBoundaries再次通过，APK SHA-256为1a5db55898dc0e7b0be7e56bec7df98b5df3e7709a3e03e7e9e1129ff070c900；新增UI样式静态检查0错误0警告。已通过install-linux.sh的Debug/no-launch入口保留数据安装，随后仅为确认部署读取已安装APK摘要，与上述最终产物一致；没有启动应用或确认运行效果，Release、完整G0～G6及Git提交/push不在本轮范围。

## 侧栏箭头点击展开与手眼入口

2026-11-02，用户接受手眼额外捏合一次展开，并报告能看见箭头却点不到。源码确认收起箭头只有Image和原生悬停效果，没有clickable；展开只监听指针Enter/Move/Exit。WindowHandGuard只拦源Activity，Augment本来独立，故本轮在公共侧栏补完整箭头点击层，不关闭防误触或更改全局输入设置。

沿用Spatial BOM6.1.9、单透明Adaptive Augment及实际24×40dp收起尺寸。箭头原生Highlight和clickable仅在小尺寸实际到位、箭头完全显示且没有缩放/移位时挂载；手眼捏合经过正常点击后再真实扩窗。正向手眼事件不进入鼠标悬停门控，避免按下期间尺寸变化；点击展开保持打开，扩窗/鼠标Exit不关闭，底部向左箭头明确收回，移位清除保持。鼠标仍移入展开、移出收回。底部收起入口复用原箭头旋转180°，48dp热区、24dp可见图标，与功能按钮同样8dp间隔；自然高度包含该48dp入口及8dp间隔，宽64dp保持。扩/缩窗两侧透明硬件帧提交和早按晚放拒绝继续保留，未采用大画布裁切、注视回调或定时猜测。

最终Debug构建、模块边界及窗口198项JVM通过；新增状态回归覆盖点击展开跨Exit保持、明确关闭、小帧后无需移动可再点开、移位解除保持及鼠标原关闭行为。相关三文件样式检查0错误/0警告，继续由外层PicoTheme提供原生主题；白#FFFFFF/蓝#409CFF为既有应用控件色，Augment关闭材质且无新增底板。最终APK SHA-256=09f7fd1d4d2c6e8f89d6b3abc9f6c0d14a221dd4cdb597a68e80c1d31b8d103a，保留数据安装，设备安装摘要一致，未使用Android Release。

最终包正常应用中心入口打开自有空播放器，不载入图片/媒体/用户文件；当前只显示滚动、键盘和翻译，缺少锁入口时没有擅自启用保护偏好。真实Android触摸分发证明：小根48×80px且箭头可点；点箭头实际扩为128px宽并等到controlsReady；点击展开跨悬停Exit保持；滚动按钮能改变状态并精确恢复；点底部收起入口恢复48×80px，保持标记解除。展开View截图为128×464px并确认原图标和向左收起箭头；View截图未执行系统原生hover，圆环可见性不能据此判断。另在一个自有源窗验证鼠标Enter加真实位置移动能展开、Exit能恢复小根，当前进程crash buffer未见FATAL EXCEPTION/Fatal signal。

首轮夹具假定锁入口存在，已在未操作功能前停止并关闭自有窗口；第二轮手眼等价触摸链通过，但鼠标夹具只生成初次Enter，未满足收起后新移动的规则，未记鼠标通过。按已有门控证据改为明确Enter加位置变化，单独复验鼠标项通过，不重跑已通过的触摸链。所有本轮自有窗口均按各自稳定WindowId关闭，设备捕获和本地临时源码/图像/日志精确清理，用户窗口、数据和全局设置保留。

以上证明最终Debug的Android触摸/鼠标点击链、应用像素和真实根尺寸；实际眼手注视命中、捏合操作、独立按钮圆环及最终空间碰撞仍待用户头显确认，未标完整眼手验收通过。P6-031继续进行中，不扩大G0～G6、应用审核或Android Release范围。复现使用Debug hand_protection_state确定唯一自有sidePanels.rootId，hand_protection_click的button=handle/collapse默认投递触摸；button=scroll改变当前滚动状态，必须恢复原值；side_panel_hover的enter/move/exit仅生成鼠标事件，不能冒充目光。


## 侧栏原生剪裁独立实验

2026-11-02，用户要求验证主窗右侧Augment经原生剪裁实现注视展开时，收起区域是否仍参与相邻窗口碰撞。本轮最终独立Debug包com.zkwz.spatialstudio.clipprobe版本3：普通不透明主窗880×600dp；Augment锚定右侧中点、CenterLeft、向右偏移8dp，真实画布640×600dp，收起原生clipShape显示24×40dp箭头，注视展开完整可见观察区域，移开收回。只有Augment参与裁切，主窗不裁切；四个诊断按钮沿用产品图标、48dp热区、24dp图标、白/蓝状态和原生细圆环，仅改变实验状态。

Spatial BOM6.1.9及6.1知识线，依据[官方中文空间悬停说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)与[同版Augment API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)。原生空间悬停是提交给系统的效果描述，不能作为客户端注视回调驱动真实窗口尺寸。实验关闭Augment材质背景，不读取目光或以隐藏View推导系统状态。

最终Debug构建、样式检查0错误/0警告；APK SHA-256=81b98f2d8c570259f5eea8d95b4d706388ffa4740cb273839705f63090568f2a。目标固件6.2.0，独立包覆盖安装Success、冷启动Status=ok；最终640×600dp版不继承前版64×232dp附属根的WindowManager测量记录。用户头显反馈：裁剪时碰撞体积始终存在，未展开时没有减小，不符合要求；这是用户实际观察，本轮未采集最终空间像素或完整输入矩阵。

结论：否决固定大画布加原生裁切的产品方案，不能用视觉收起冒充真实碰撞缩小。用户已明确结束实验，不再构建、开窗或补测。独立实验包已卸载，所属主窗与Augment随之关闭，本轮tmp/gaze-clip-probe源码/APK/报告及侧栏编译临时日志已清理；不重装或修改普通SpatialStudio和用户数据。产品保留真实24×40dp收起、展开才增大Augment的约束；已完成的原生注视反馈加捏合展开实现见[后续产品证据](#侧栏箭头点击展开与手眼入口)，仅注视即真实扩窗在当前公开接口下仍无已验证实现。P6-031继续进行中，不扩大G0～G6，Android Release不在本轮范围。

## PICO输入法与Fcitx侧车互斥

2026-11-02，用户报告选择PICO系统输入法后仍偶发Fcitx候选框；本轮现场读回hidden/system/100%，尚无Linux窗口和输入法侧车，未直接复现该偶发现象。修改范围是ChineseInputController与GuestImeSession，不更改PICO系统输入法、窗口模型、单PRoot/Smithay及冻结a1；Android Release不在本轮范围。

代码审查确认：旧控制器可以因全功能键盘标志自行覆盖system选择，模式切换只清空候选及重置上下文，已排队的按键仍会送往Fcitx；设置页发现引擎另走并发IO且不回收侧车。这些是可确认的隔离缺口，不能据此宣称每次偶发弹框都已定位到同一触发条件。运行时现在只消费设置层已经归一化的输入法选择，在执行及应用响应前核对模式、编辑焦点和epoch，切换立即清空候选并配对释放原始键；发现引擎与输入共用串行队列，system/english在完成发现后关闭临时侧车。

关闭由监督器按正式启动记录中的精确argv及稳定LaunchId执行stopLaunch，等待退出确认，再检查旧socket不可连接并删除残留socket；reset和stop不启动新引擎。重新选择builtin后按需启动原冻结组件。首轮诊断发现本地helper源码修改不会进入已冻结a1，原APK携带旧助手，向其发送新增stop操作被拒绝；本轮最终不改助手或旧补丁摘要，使用现有监督器的进程组终止合同。首轮自有诊断进程组已精确清理，该中间版失败不记为通过。

主机验证：窗口模块194项、运行时108项、app130项JVM及Debug构建、模块边界通过；新增回归覆盖切system后迟到响应/排队按键不再提交或生成候选、键盘标志不覆盖system、引擎发现后关闭临时进程及快速切回builtin不被旧关闭请求打断。真机验证仅使用一个自有Mousepad空白窗口；PICO没有持续交付该窗口的编辑焦点，实际候选及输入连接切换尚未证明。修订后的Debug同签保留数据安装成功，随后工作区出现另一组全功能键盘适配改动，设备偏好变为full/builtin且窗口列表为空；原测试窗口已随换装消失，未清用户数据。第二次侧车检查没有建立Guest运行前置条件，未启动侧车，因此不能证明退出成功。为避免同时改动同一设备，已停止设备写入并请求确认另一项验证结束；最终进程组退出、恢复内置输入及原故障头显复验仍待设备空闲后执行，不标已解决。

资料依据：[Fcitx5 5.1.23 D-Bus输入上下文](https://github.com/fcitx/fcitx5/blob/5.1.23/src/frontend/dbusfrontend/dbusfrontend.cpp)确认Reset/FocusOut/DestroyIC仅管理上下文，按键可重新获得焦点；项目现有stopLaunch合同负责关闭侧车进程组。PICO官方中文llms索引本轮联网读取失败，未使用新PICO API，也未将OS6.1资料推定为OS6.2真机事实；工具预检识别CLI/插件0.6.1、知识6.1、SDK no-project，PICO_HOME/SDK工具配置未通过，沿项目已有Linux工具链和scripts/adb-linux.sh执行，未更改工具环境。

## 系统更新后全功能键盘不可用定位

2026-11-02，用户要求区分全功能键盘的私有通信入口被关闭、协议变更与客户端问题。目标固件PICO OS6.2.0、build incremental为20261030112520，Android16/API36；当前选中且启用的系统输入法仍为com.bytedance.pico.inputmethod/.PicoIME，SpatialStudio实际安装为Debug、targetSdk36，项目BOM6.1.9。此轮只读检查产品、提取当前系统APK并运行一个独立普通UID的Debug诊断窗口；没有修改、重建或换装SpatialStudio，没有修改产品键盘偏好、输入法选择或用户数据，没有启动Guest或完整开窗矩阵，Android Release不在范围。

结论：当前故障由客户端旧实现白名单拒绝新版PicoIME直接触发；本次所用PC布局及私有按键通信入口仍对普通应用可用。PicoIME对外版本名未变，内部versionCode、大小与SHA-256均已变化，不能只按版本名判断。定位时产品尚未适配此版本，独立诊断通过不代表产品修复已复验。

| 项目 | 旧版已验证身份 | 当前真机身份 |
|---|---|---|
| PicoIME版本名 | 1.2.8 | 1.2.8 |
| PicoIME versionCode | 1035146364 | 1035919215 |
| PicoIME APK字节数 | 594642673 | 594669807 |
| PicoIME APK SHA-256 | 5ad0bb3781361bf11ec7252185721235e281210ba6d8f9c7c140548c1f800a91 | 7c7801b5f7bc08bd539e4ba0f4c5f3f1da4d587ebbcfa8db0c492bdc2c32cc28 |
| 互联版本 | 20.6.0（2006000000） | 20.6.2（2006002000） |
| 互联APK SHA-256 | 780306a42a07413ccd9999ee5d030d4e2dec8e0afb75cc746ddb1311a97e543e | c8d91b698293ff4649be72f76fe680aff54558171d534b0d68ed68ca353bed25 |

客户端原因：PicoPcKeyboardSupport.isAvailable只接受旧版准确versionCode、APK大小及完整摘要，当前设备在版本号条件即返回false；SettingsRepository.saveLinuxKeyboardMode(FULL)因此报告full_keyboard_unsupported且拒绝保存，SpatialApplication.linuxKeyboardMode对已持久化full同样先核验并在运行时回退hidden。当前API、选中/启用IME及系统应用标记均符合旧合同，无需推测系统权限变化即可确定该拒绝路径。此轮不调用带mode参数的设置诊断接口，不为复现确定性拒绝而改变偏好。

新版静态核对：互联RemoteDisplayPageKt.v0仍为Mac写inputType25、其它平台写26，InteractiveView沿Android输入连接承接；RemoteDisplayPageKt$e.performPrivateCommand仍读取整数keyCode、keyEvent，并以keyEvent=0代表按下。新版PicoIME的com.android.inputmethod.latin.utils.h.e/y仍识别精确25/26及PcKeyboardForMac/PcKeyboardForWin；com.bytedance.pico.utils.n仍通过InputConnection.performPrivateCommand发送keyCodeCommand及keyCode/keyName/keyEvent。上述选择与回调字段和旧证据一致，没有看到该路径删除、改名或改为系统签名专用的证据；不由此推断整个输入法实现完全未变。

动态证据：独立诊断包com.zkwz.keyboarddiagnostic使用普通Activity与原生View、targetSdk36，不声明权限或sharedUserId，EditorInfo精确inputType26并禁用个性化学习；仅一次showSoftInput请求，不注入按键，不读取或保存输入文字、keyName、私有Bundle正文或周边文本。首次采样connected/requested/showAccepted/visible/everVisible/privateCommand/fieldsValid/f1Down/f1Up均为true；Android同时报告mInputShown=true、mImeWindowVis=3。诊断没有生成F1事件，收到的真实IME回调确认F1按下与释放通过原字段返回到普通UID。后续采样visible=false而everVisible与F1两个布尔仍为true；卸载独立诊断包后pm path为空、mInputShown=false、mImeWindowVis=0，系统输入法选择保持。取得一次成功证据后停止，未继续测试其它键位或重复开窗。

产品静态状态（2026-11-03整理核对）：PicoPcKeyboardSupport现只检查当前选中且启用的IME，不再按包名、版本或APK指纹拒绝；前提满足仅允许请求输入。Linux/Host连接严格解析私有回调并在按下及释放均成功投递后标记pcKeyPairVerified，新连接和未配对输入保持未验证。新增Debug规格覆盖旧连接、失败投递及配对状态；本轮整理只做静态检查，未新增构建、安装或运行验证。独立诊断证据不代替最终Debug的原设置选择、Linux/Host入口、完整键位、重建及头显复验，P6-028保持进行中。

官方资料核对：[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)仍声明OS6.1语料，[TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)仅描述常规keyboardOptions/keyboardActions，不能替代当前OS6.2真机的私有协议证据。PICO工具预检为CLI0.6.1/public、插件0.6.1、知识6.1、SDK识别no-project、Emulator/Editor未安装；项目实际嵌套Gradle声明为BOM6.1.9。预检因工具自身PICO_HOME及SDK未配置未通过，未修复或更改工具环境，未使用全局知识选择器替代项目版本；通过项目已有Linux Android工具链与scripts/adb-linux.sh完成诊断，联网原文经有界HTTPS读取。

只读身份复核命令如下；独立诊断包、临时Java源码、APK、DEX、反汇编、工具预检与在线资料临时副本在记录结论后清理，未提交或push。

```bash
./scripts/adb-linux.sh shell settings get secure default_input_method
./scripts/adb-linux.sh shell dumpsys package com.bytedance.pico.inputmethod | rg 'versionCode=|versionName=|pkgFlags='
./scripts/adb-linux.sh shell stat -c %s /system/priv-app/PicoIME/PicoIME.apk
./scripts/adb-linux.sh shell sha256sum /system/priv-app/PicoIME/PicoIME.apk
```

## 独立初始化进度Debug仅安装

2026-11-02，初始化验证使用独立包com.zkwz.spatialstudio.initialization.progress。初始化配方提供15项操作分段，签名本地安装与后置检查、文件原子替换及rootfs使用权保持；主机测试、构建与设备运行分别验收。当前版本规则及构造检查见[实现记录](initialization-progress-20261102.md)。本轮格式调整不新增设备初始化或图形验证结论，Release不在范围。

## 清空数据后的冷构建Debug仅安装

2026-11-02，用户授权清空旧SpatialStudio及数据后要求从零构建，随后明确限定只编译安装、运行由用户测试。主包、初始化验证包和仪器测试包均清数据卸载；原rootfs、Linux HOME和已装Guest软件未恢复。最终正常包名Debug为Android版本1.0（1），应用中心选择1.0.56，APK为2074045576字节，SHA-256为9aea308f583867422e945cf76f9874b62928fc9ed16d25118ca7016ba25dc985。

完整冷构建重试、768项JVM、213项供给检查（7跳过）、最终APK固定载荷/签名检查通过，使用--no-launch安装成功。安装后的首次静态检查为stopped=true、notLaunched=true且进程不存在；交接前复查进程已出现、这两个标记已为false。本轮没有执行启动命令，没有停止或干预后续进程；没有执行rootfs初始化、Guest命令、图形操作或GPU运行验证。使用与环境可用性由用户后续测试，Android Release不在范围。

本地testing来源initial-a1-20261102-r1含24个合集，APK公钥/来源、实际a1基线和签名目录匹配；目录/HTTPS服务均ready=true。仅通过系统curl经USB反向端口取得健康状态、签名安装信息与HTTPS包Range 206/1字节，不启动SpatialStudio。旧供给保留，新供给采用独立本机目录信任和数据根；真实包依赖规划通过不代表应用功能已审核。清理、问题修正及复用命令见[冷构建记录](clean-build-install-20261102.md)。

## 全沉浸模型Demo结束与最终结论

2026-11-01，PICO Swan B3110、PICO OS6.2.0、Android16/API36、Spatial SDK BOM6.1.9、客户端1.0.56，仅Debug。用户明确认为当前效果作为Demo已足够，要求停止所有实验、关闭试验并总结未来迁移计划；本轮已结束，不继续构建、启动应用、输入注入或补齐未测矩阵。当前有效方案与算法见[全沉浸调研总结](model-window-feasibility.md)。下文早期失败版本仅界定当版证据，不代表最终映射仍失败，也不是继续实验安排。

最终有效架构为纯DefaultStage先就绪，再由正常GuestAppLauncher直接启动Linux应用；Stage持有SurfaceRenderTexture和VideoComponent，LinuxSurfaceSink/CompositorHost直接输出，模型输入按WindowId进入既有输入桥。实际PICO开窗次数为0、源SurfaceView为0，Activity仅LaunchActivity，无LinuxContainerActivity，不保留PICO源窗口或其输入映射。默认生产Shared实现未替换，正式设置和跨模式迁移未实现。

画板原故障已闭合：用户先确认长按靶心落点偏移，且偏移随窗口移动和缩放变化；修正View位置被误作位移后，用户明确确认“当前这个版本终于修好了，现在一切点击都正常”。修正路径为View Local像素位置→identity owner下完整米制位置→plane.convertPositionFrom→当前Surface像素；点击时不减转换后的原点，完整模型逆变换处理父级位姿与scale。原位中心往返误差0，两侧2.9802322e-8米，旧路径同次0.64079946米；数学检查与实体确认分别成立，不以单个计数或后端注入替代物理命中。

同一直接Stage路径实际显示Mousepad。启动恢复提示选择保留恢复，后续实际FOV可见编辑器及About对话框；原生拓扑确认Window为HostContainer、其Dialog为ParentEmbedded且已呈现。HostContainer在这里是统一模型枚举，不表示打开PICO容器。用户已明确“顶层独立，弹窗依附父窗”；菜单/popup/subsurface及明确父关系的dialog留在父平面，不为每个弹窗创建独立模型。换装启动面板前关闭About，并请求该自有Mousepad正常关闭，窗口表为空；未代选丢弃用户文档。系统性文件选择、另存为、未保存提示及各工具包矩阵未完成，不再补测。

应用启动面板版由根运行run-34b309d5-119d-47f1-af98-5b55ba1b62f2完成，Debug APK SHA-256为f224795c6307f4613cdfc933e9c6eeb721bdc51a00ca2e82e5ab9ac45bb2bfa2，保留数据安装。面板复用CatalogStore/StoreLibrary/StoreController及图标，提供每页6项、翻页/刷新、收起、启动反馈和运行窗口恢复；Host文件管理器/播放器尚未接入模型，入口明确禁用。app侧接口注入窗口宿主，不反向依赖；应用级启动作用域不随面板收起取消。

用户通过面板实际打开4个模型，读取的spaceState=FULL_SPACE、picoWindowOpenAttempts=0、sourceSurfaceViews=0。4个独立WindowId各有唯一toolbarId和独立位置槽位；前三窗真实按下/松开分别9/9、4/4、2/2，dragMoves分别40、38、261，第四窗尚无输入，读取时pointerCaptureWindow为空。实际FOV可见启动面板和真实Linux模型。该证据支持多窗独立呈现与用户自行启动，不表示所有应用、每窗关闭/最小化隔离及长期性能均通过。固定环绕槽位只是Demo初始摆放，正式产品仍需可见位置生成及召回设计。

新增启动业务6项JVM检查通过：2项用例覆盖Host专属入口拒绝及过期/未安装/不可启动/忙状态，4项ViewModel检查覆盖刷新、精确desktop启动、分页边界、空列表/失败及指定窗口恢复/收起；checkModuleBoundaries通过，Debug构建通过。新增UI样式验证0错误0警告；场景源检查无违规，两条通用建议不作为运行通过证据。

内容平面、蓝色圆柄及可见操作栏承担交互，owner/windowRoot/body分组无碰撞，不叠加透明正文命中层。操作栏保留图标和文字；常驻LookAt已删除，代码仅在拖拽时转换头显位置并写朝向，结束固定完整位姿。拖动/实体键盘有用户确认；独立的松手转头体验、完整鼠标捕获边界、所有姿态及稳定性矩阵未完成，不扩写通过。

收尾通过scripts/adb-linux.sh执行force-stop和install -r，保留rootfs、Linux home与应用数据；普通Debug回装后已安装base.apk SHA-256为db835778ece4cff7966b56d34a83ac4773292b7f7931a7dfe9e8665de4cc8f4c，与实验前保存产物一致，其静态manifest为普通launcher且dex无ModelStageResearch。只核对安装摘要、进程/Activity未运行及自有文件清理，没有重新打开普通应用或执行smoke。67个自有请求ID对应缓存、20个自有截图名称、画板脚本/几何诊断/隔离GI依赖及设备中转文件按名称清理；3个实验submodule linked worktree、主隔离worktree和本地专用临时目录已移除，未改其它会话的上游修改。

未证明项包括正式双模式切换与失败回滚、冷启动偏好、IME/剪贴板、Host业务Augment/文件管理/播放器、系统Back/Home/暂停恢复、所有应用兼容及完整GPU/性能Gate。后续仅在用户重新安排迁移时继续，P6-038保留未闭合验收并延期；Android Release、完整G0～G6、提交和push均不在本轮范围。

## 纯Full Stage直接Linux输出与画板定位

本节记录纯Stage的关键诊断版本；最终实体确认和清理以[Demo结束结论](#全沉浸模型demo结束与最终结论)为准，原画板偏移已解决。坐标公式与错误机制见[总结第4节](model-window-feasibility.md#4-光标映射保留位置原点再做完整逆变换)。

纯Stage首版由根运行run-0a6eb007-7d3e-45ad-87ae-53cf91c12787构建，Debug APK SHA-256为831be0c6ccd80a52def6cef3fbffcf9920019575b107afcaa5cd91e6c7e89347。DefaultStage就绪后启动一个自建Mousepad，实际为FULL_SPACE、PICO开窗和源SurfaceView均0、无LinuxContainerActivity。该版仍有单击无效、双击选中文本和画面不稳；一次采样207次Mouse/Pointer回调、63次越界，不足以证明落点正确，也不能把透明物体遮挡当唯一根因。

画板及文字操作栏版由根运行run-dc2be86b-cdb3-4564-a86e-8502ca1b30f9构建，Debug APK SHA-256为62213eaaea123e27dbeb18a6ae3753f03ac6e2c5fae697e2bd57d5c4072ee761。删除常驻LookAt，HMDTrackingProvider为STARTED/SUPPORTED，仅拖拽时写朝向；可见操作栏包含复位、缩放、最小化与关闭。实际原生Linux GTK画板有网格、绿色靶心、单击编号点和连续线，buffer为1375×1210，有两次模型目标重建；一次后端点击只作为画板检查，不计实体命中通过。

画板初次启动缺少Python gi和xlib typelib；只从已有、上游签名验证通过的缓存包中隔离取出必要绑定，未改pacman数据库。python-gobject3.58.1-1的SHA-256为49b8991906522d676aafc7588c6a1760dfe5b2316e3c4168ac8a62ea01bf7d1f，gobject-introspection-runtime1.86.0-2为fe0d6a936340bf8b6752d96f198f130ad0fdbc39521dd71257346f297a0287ae。画板和依赖仅服务诊断，结束已清理，不作为产品运行依赖。

坐标诊断版根运行run-17edb689-9506-487a-9680-0cd63e386764，Debug APK SHA-256为22035874844a57767a96b6e4ee5836c0e9c10960e0b56ef577955aefc7245008。用户复现移动/缩放改变偏移后，有限几何样本与公开往返检查确认旧center-pixels路径三个点均误差0.64079946米，直接一次转换到子实体的另一旧写法误差2.4413111米；这证明这些写法在本轮上下文不正确，不把错误归为应用行为。

两步位置修订根运行run-77f78705-0d5e-46ae-a615-c0040e84b580，Debug APK SHA-256为2961ca0ce5571f58c85fa9ff48352363808e9ab9a2f5bac26f1bfe022d61c96d。保留View位置原点，再显式执行Entity完整逆变换；中心往返0、两侧2.9802322e-8米，同次旧写法仍0.64079946米。随后用户确认当前一切点击正常，原画板实体映射故障据此已解决，不再保留“待复验”作为最新状态。

设备操作均通过scripts/adb-linux.sh，类别为Debug保留数据安装、启动自己的Stage入口、DUMP保护Provider状态/有限几何读取、正常GuestAppLauncher启动自有应用和空间截图；没有在纯Stage版本先启动Shared Linux窗口。原始画面和有限诊断不入Git，实验专用源码/APK/依赖/截图已清理，没有保留可继续调用的探针入口。

## 模型圆柄自由拖动与正文命中续测

本节为已终止的源窗口转接版本证据；不进入未来产品方案，最终直接Stage结果见本页首节。

2026-11-01，用户明确要求继续模型测试并指出集成探针缺少任意拖动。目标仍为B3110/PICO OS6.2.0/API36、Spatial SDK6.1.9、客户端1.0.56的Debug。只使用自建Mousepad，默认Shared保持，未加入正式设置；之前停止的翻译动态对照没有恢复。

第三版在独立验证worktree构建，主工作区的Kotlin、manifest与探针资源已还原，未覆盖其它会话的构建配置修改。前期构建被共享guest-base并发写入、受控进程Cargo入口和隔离初始化依赖阻断，修正后由公开Scene Builder运行run-960a843b-7070-43ac-8f13-224f9b2b0e55完成assembleDebug及源证据。此类主机构建不算头显测试轮数。隔离目录复用同一实验前Debug的rootfs/overlay配对，原rootfs来源摘要与当前声明一致；只复制公开信任材料，未复制或生成私钥，没有清除设备数据或重装Guest。

第三版Debug SHA-256为344b8356e91f2b019e02b916db3a70d49755417e394e43879449e3b63914da4b，保留数据安装。Stage使用公开minimizeWindowContainer收起原Linux窗口及launcher，SDK返回FULL_SPACE、sourceHidden=true、launcherHidden=true；Activity本地租约阻断原端点Surface/输入/焦点sink回调，记录sourceCallbacksBlocked=8。实际空间FOV只见真实Mousepad模型、蓝色圆柄及附属操作区，原官方PICO窗口不再盖在模型前。

圆柄是ModelComponent球体、CollisionComponent及InteractableComponent；独立detectSpatialDragGesture把View局部增量两点转换到identity owner后相减，更新整组位姿，滚轮沿模型当前朝向调整深度。LookAtComponent以POSITIVE_Z朝向使用者并保持世界竖直，按钮与模型同根跟随。用户明确反馈“拖动正常，键盘输入正常，但是鼠标还是没办法点击屏幕”；因此拖动与本轮实体键盘链已获确认，正文鼠标仍失败，朝向是否完全等价官方窗口不额外扩写。

结束时记录dragMoves=391、keyEvents=115、rawEvents=1284、bodyEvents=0、buttonDowns=0、missingMetadata=0、fixtureClicks=0；没有通过Debug夹具制造模型拖动或按键成功。原代码正文计数在目标身份/坐标过滤之后，零计数不能单独判定SDK完全没回调，也不能据此断定VideoComponent无法交互。

退出记录spaceState=SHARED_SPACE、sourceRestored=true、launcherRestored=true，同WindowId和同Guest peer保留；原Surface实际PixelCopy成功，先显示GTK另存为，再经取消回到原1056×636内容和正常保存提示。1504×1233的中间尺寸对应另存为显示，不将其写成无损尺寸热切换Gate。换装前只关闭本轮自建草稿并在正常保存提示中选择不保存，确认窗口表为空，没有关闭用户其它窗口。

第四版只针对正文：保留已确认的拖动与键盘，增加视频前方0.003米的同尺寸ModelComponent薄命中面，使用0.1%白色透明材质，视频及命中面共用body变换；TargetEntity限定命中后不再做重复对象身份拒绝，另在过滤前记录spatialCallbacks、targetIdentityDifferences、outsideHits和missingMetadata。它是3D模型命中对照，不是之前失败的透明Android View；不能预设其一定解决问题。公开Scene Builder运行run-dff368aa-94d0-492d-aba9-e68af37c6d78构建通过，Debug SHA-256为d0167e16ed586a4154fa7ab16e2e72766ddd9c5ed4969063b413364138d7517c，放置源检查通过；第四版实际得到168次正文回调且全部坐标越界，用户仍确认不能点击并否决透明命中面；该分支已终止。

本轮设备操作仍统一经scripts/adb-linux.sh及既有Debug Provider，使用正常launch-guest-app-linux.sh mousepad --disable-server；没有主动运行图形矩阵、安装Release或提交/push。第三至六版的源窗口转接分支已停止，自建草稿正常关闭；后续改用本页前述纯DefaultStage路径，该画板实验也已按首节结束清理，不再使用旧架构。

## 可选Full Space的真实Linux模型平面

本节为前两版源窗口转接探针的范围和失败记录，已被用户否决并清理；不得作为当前架构或未来实验安排。

2026-11-01，PICO Swan B3110、PICO OS6.2.0、Android16/API36、Spatial SDK6.1.9、客户端1.0.56，仅Debug与本地testing。用户接受默认Shared不变、未来可选Full模型工作区；本轮只做调研集成探针，没有正式设置、默认Stage或产品迁移。正式设计与常用Augment清单见[双模式评估](model-window-feasibility.md#3-建议保留的架构)。Android Release与完整G0～G6不在范围。

首次集成版本在spatial-window-host的Debug源集注册非默认Mixed Stage，选择明确的自建Mousepad稳定WindowId；将其既有LinuxSurfaceSink输出从原SurfaceView换为1056×636的SurfaceRenderTexture，并在1.2米宽模型平面用VideoMaterial/VideoComponent显示。没有新PRoot、Smithay、Guest进程或CPU上传图像。原Activity与有效Surface保留作为恢复目标，同一应用的官方窗口仍可能显示，故这不是“所有窗口壳已移除”的证据，也未验证旧端点退役。

设备SDK返回FULL_SPACE，实际空间画面和用户确认均显示真实Mousepad内容。用户确认通用附属按钮、20°倾斜和最小化/恢复正常，但正文点击无效、光标不变。首次SpatialView pointerInput方案未通过，不能据独立模型按钮成功或后端注入成功证明真实模型点击。键盘导致内容更新只证明相应键事件链，不等于鼠标或系统IME已通过。

先记录上述失败，再进行一次受影响输入对照：GPU内容路径不变，在同一windowRoot的前方0.003米放置等尺寸透明AttachmentPanel及Android View，继承同一旋转和scale，收到的真实MotionEvent按View局部比例映射到原SurfaceView后交原LinuxContainerActivity；保留事件来源、buttonState、actionButton和轴，不用合成左键替代真实鼠标。第二版Debug构建通过，SHA-256为7a1662141f7dedd741f835b97fa5794f75a869e7906908041fedc0211a8dbe3d；保留数据安装并正常启动，SDK为FULL_SPACE、同身份Guest保留、目标绑定有效，实际FOV已检查。用户最终明确确认正文点击仍无光标，键盘输入有时成功、有时无效，因此该对照同样失败。

用户反馈后读取退出时保存在原SurfaceView上的结果：Stage外层rawReceived=1512，nativeMotionEvents/nativeDowns/nativeUps均为0，fixtureClicks=0；rawReceived在每次await前递增，含等待计数，不能称为1512次有效模型命中。该证据说明外层有持续指针活动，透明View路径却未取得事件，断点在到达Linux输入之前；未定位具体命中分发原因。源码另确认原LinuxContainerActivity的ON_PAUSE、空间容器状态与onWindowFocusChanged仍可提交失焦，而Stage按键路径也提交聚焦，两个呈现端都在写同一sink的焦点；这是实现缺口和键盘间歇失效的候选原因，未取得逐事件因果证据，不标已修复。

退出记录SDK返回SHARED_SPACE、restoredSource=true、sourceSurfaceValid=true，证明退出回调执行了原Surface重新绑定。后续读取时该自有Mousepad已不在窗口表，capture-window返回target_unavailable，不能宣称同一窗口退出后的实际画面及连续输入已经验证。回装前窗口表为空，没有关闭或重建用户窗口；没有新增第三版或继续让用户重复输入复测。

两次集成Debug构建对应成功的Scene Builder运行run-9440b86e-7ab4-4504-ad8d-442bd6374208与run-77590741-989b-499a-98a5-877dbacfbaa7；构建只证明源码可编译。每版仅创建一个自有Mousepad；第一次重装前先请求其正常关闭，在原生保存提示中丢弃本轮测试草稿并确认窗口表为空。没有卸载主应用、清除rootfs/home、运行翻译旧对照或额外应用矩阵。

前两版探针已结束：恢复原ContainerRegistrar、DeviceDebugProvider和Debug manifest，删除Debug/release探针类及专用资源；普通Debug的SHA-256为db835778ece4cff7966b56d34a83ac4773292b7f7931a7dfe9e8665de4cc8f4c，保留数据回装并正常启动。APK实际manifest及全部dex均不含ModelStageResearch，已安装APK与本地产物摘要一致；11项只读设备检查通过，rootfs仍READY及20260815，未新建Linux窗口或注入正文输入。此收尾证明普通APK及持久状态恢复，不补记模型输入或同窗切换通过。后续续测状态见本页“模型圆柄自由拖动与正文命中续测”。

设备操作统一经scripts/adb-linux.sh，命令类别为install -r保留数据更新、am start自己的platform.LaunchActivity、既有launch-guest-app-linux.sh以正常GuestAppLauncher打开mousepad --disable-server、DUMP保护Provider选择稳定WindowId打开/读取Stage、screencap --spatial --size 1920x1080取空间证据。没有自动向模型正文注入点击。设备端自有结果及截图、项目内临时源码/快照/APK/图片按本轮范围精确清理，原始空间画面不入库；没有提交或push。双模式仍停留在调研，真实正文输入和焦点Gate未通过，常用业务Augment未实际迁移。


## 自有模型窗口最小探针

2026-11-01，PICO Swan B3110、PICO OS 6.2.0、Android16/API36；本机BOM6.1.9、Kotlin2.0.0、JDK21.0.12、BuildTools36.0.0，全部为独立arm64 Debug。用户进一步要求普通应用共存且完全没有系统底部按钮；单个或大Volumetric仍保留外层控件，已被用户否决，当前未找到同时满足条件的公开方案。未安排生产迁移，也不改主应用、rootfs或用户Linux窗口。设计与官方依据见[模型窗口可行性](model-window-feasibility.md)。G0～G6及生产验收不继承本探针结果，Android Release不在本轮范围。

先前Stage探针使用独立包com.zkwz.spatialstudio.modelprobe，GPU平面、附属UI与圆柄实际显示，Adreno840的EGL window surface提交成功。用户明确确认“能点击，拖动”，同时指出平面朝向固定；这是原实现仅更新position的真实缺口。回调检查只证明计数/菜单/位姿与GPU标记更新，不冒充物理输入；设备另收到Pointer拖动314次及非自动调用产生的后续点击。用户提出共存要求后，该分支已停止，不再主动打开；朝向修订的Stage版本仅编译、未部署，不能写成已修复。该独立Stage安装和临时源码/APK按结束分支清理，生产应用及数据保持。

独立包com.zkwz.spatialstudio.volumeprobe由本机CLI的volumetric模板创建，未打开Stage；一个系统容器内只有GPU平面、AttachmentPanel正文及圆柄三个子实体。manifest明确style=2、defaultsize=1.8x1.2x0.6、unit=meters、WorldScale.Fixed、隐藏体积底座；内部父组原点为(0,0,0)。通过公开convertPosition从View局部角点转换到米制SpatialView坐标，实测半宽0.9、半高约0.6、半深约0.3，不能将这些局部尺寸当成全部世界缩放/光学尺寸的证明。

最终Volumetric Debug APK SHA-256为ba5c57d4f4930ed2e086e405b095ab8c99f8039d49ac9a716fd6724867a98dd8，安装及冷启动成功。SDK正式context.getSelfSpaceState()返回SHARED_SPACE；GPU日志vendor=Qualcomm、renderer=Adreno(TM)840，首帧eglSwapBuffers=true。1920×1080有效空间FOV实际显示模型平面、正文及底部圆柄，同时显示原有PICO串流窗口，证明模型呈现时没有强制进入Full Space；没有通过shell启动其它应用或用特权任务重排代替普通用户操作。

平面由1280×720 SurfaceRenderTexture、VideoMaterial与VideoComponent组成，producer用GLES直接绘制角标及随点击更新的标记，无CPU像素上传；首个Stage已验证点击后提交新GPU帧，Volumetric的首帧和同一路径显示已验。600×320dp附件只对UI实体统一缩放到目标范围，避免默认字号过小。纯模型网格与附件的getVisualBounds联合查询在本轮只返回圆柄0.07m尺寸，不能作为视频平面或UI的完整包围盒；后续吸附/裁剪需要按真实内容范围定义几何证据。

Volumetric的局部左移0.15米与归位通过Debug回调检查，模式始终为SHARED_SPACE；这不代表移动系统外层容器。圆柄拖动期已接LookAtComponent.setViewerAsTarget并保持Y向上，结束移除该组件并尝试保留最后姿态；本轮程序化开始/移动/结束时Kotlin回读yaw仍为0，尚不能证明实际旋转或最终姿态冻结。真实鼠标的Volumetric点击、拖动朝向、裁剪边界以及其它应用同时可操作仍待用户确认，不能沿用Stage的确认覆盖新容器，也不能把LookAt接口调用成功写为PICO窗口行为等价。

本轮预算为先前单Stage场景及一次字号修正重开，随后按用户新要求关闭Stage并创建一个Volumetric；没有批量探针、多Linux窗口或生产仪器矩阵。Volumetric实际仍显示外层系统底部按钮，用户明确否决；一个大容器容纳多个平面的结构只核对文档，仍有整个工作区的系统按钮，没有追加该多模型实验。两个独立实验安装及临时源码/APK均已清理，本轮自有设备端PNG已精确删除，不入库用户画面。没有转为生产实现。

本轮所有设备操作通过scripts/adb-linux.sh：使用install安装独立Debug、am start启动自己的LaunchActivity、DUMP保护的content call读取getSelfSpaceState和调用隔离回调、按标签读取INFO日志，screencap --spatial --size 1920x1080取证。结束仅force-stop/uninstall本轮独立包及删除自有截图，不操作其它应用。原复现安装已经清理，不能继续调用旧包名冒充可运行入口；重新实验须用同版CLI模板重建并重新限定范围。


当前配置、构建、安装及后续实验统一使用Debug APK和本地testing来源；未获用户当轮明确要求，不进入Android Release专项或交接换装命令。已有用户明确安排且实际执行过的Release事实保持其原验证范围。

> 实现基线：单 APK、离线 rootfs/overlay、单 PRoot/Smithay。真机证据须按软件版本和固件使用。

## 干净目录系统初始化与只读文件覆盖

2026-11-01，客户端1.0.56、Spatial SDK6.1.9、目标B3110/PICO OS6.2.0/Android16/API36，仅Debug。新源码目录不带已有downloads、tools、rootfs/overlay或初始快照，复用全局工具链和标准缓存；自行下载官方rootfs并转码，完成guest-base真实包事务、共享字体和三款默认应用的公开合集下载及初始化资源生成。无关工具链、源码、补丁和发布包校验保持，仅取消系统初始化对原开发机产物的固定字节约束。

独立`initialization.coldinit`包从ABSENT/IDLE经正式RootfsInstallWorkflow进入INSTALLING，约13秒后以4002失败，会话仍STOPPED；正常应用未改动。失败定位到guest-base覆盖`usr/bin/dhcpcd`时Permission denied。归档核对基础镜像与升级包中的该文件均为0555；解包器只替换末端软链接，普通文件仍直接File::create截断，因而无法覆盖只读旧文件。主机回归已复现同样的EACCES；替换旧inode后11项提取器检查通过，真机复验已进入READY/RUNNING。随后默认应用真实安装成功，但GPU依赖事务因显式请求旧仓库systemd-libs262-1而降级已安装262.1-1，破坏systemd的精确依赖并进入PREPARE_FAILED；初始化前已增加pacman -T查询，只将缺少的运行依赖传入完整签名-Syu事务，常规GPU入口、Mesa配方/资产和既有marker不变；3项新JVM用例覆盖已安装项保留、缺失项选择及未知/失败查询拒绝，最终同一初始化用例重新从ABSENT/IDLE开始，已完整返回SUCCEEDED/READY/RUNNING。

依赖查询依据[pacman官方手册](https://man.archlinux.org/man/pacman.8.en)，未关闭ALPM依赖检查或包签名验证。Rust官方[File::create](https://doc.rust-lang.org/std/fs/struct.File.html#method.create)说明其会以写方式打开并截断既有文件，[remove_file](https://doc.rust-lang.org/std/fs/fn.remove_file.html)在Unix对应unlink。修复在既有路径与祖先检查后替换普通文件或软链接，保留归档权限；不能全局放宽权限、吞掉错误或按程序名称特判。独立安装仅由本轮创建记录清理，Release及完整图形应用审核不在范围内。

最终14项只读检查通过：foot、git、GCC、yay、AppStream、三套Noto字体、Firefox/imv/Mousepad、GPU供给标记、初始化完成标记及base-devel安装数据库均齐备；覆盖后的只读程序权限仍为555。独立安装已按本轮创建记录精确卸载，正常应用与个人数据未清除。最终普通Debug总构建、3项初始化依赖JVM、11项提取器Rust检查及11项初始化资源检查通过；213项服务检查通过（7跳过），TODO与本轮文档相对路径检查通过。没有主动打开Linux图形应用，不宣告图形应用审核、头显体验或新的G0～G6结论。

复现只使用独立Debug包；cleanup只卸载同标识且有本轮创建记录的验证应用：

```bash
source scripts/lib/linux-common.sh
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug -PinitializationGate=true -PinitializationGateId=initialization.coldinit --console=plain
python3 scripts/initialization_gate.py --id initialization.coldinit prepare --apk SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
python3 scripts/initialization_gate.py --id initialization.coldinit cleanup
```

## 应用中心仅保留普通卸载

2026-11-01，目标B3110、PICO OS6.2.0、Android16/API36，默认客户端1.0.56及Debug。已删除数据清理/重置和卸载并清理的UI、确认状态、事务分支、APK生成策略、Debug入口、HOME清理工具和配方字段；只保留固定包服务的普通卸载，不新增用户数据处理。85项目录、78项包管理、128项app与82项rootfs共373项JVM、213项供给/服务（206通过、7项宿主条件跳过）、23项配置检查、Debug构建和模块边界通过；样式检查0错/3条既有生命周期提示。

最终Debug保留数据安装，已安装APK摘要0c5f9a64f75fe16fd15d5b2af3b24d8a25ed63b65aa4dab68ed563db627922f0与构建产物一致。通过既有管理Activity的导航状态进入已安装imv详情，PixelCopy实际图像1736×1200显示唯一“卸载”按钮，清理、卸载并清理、重置按钮均消失；没有执行卸载或新建Linux窗口，未读取用户文件正文，近期崩溃缓冲未见本应用新崩溃。图像为绑定管理视图的证据，不代表头显光学体验或完整卸载故障矩阵，后者继续按P6.1-008维护。

设备实际Tabby包为1.0.238-5，主ELF与本机已签标准包一致；当前24合集及独立Typora已上传GitCode，Blender排除，见[发布核对](../../AppCenterServer/docs/gitcode-release-audit-20261101.md)。数据清理字段不参与Linux构建输入，移除后所有现有主包输入摘要不变；公共平台分离为已固定的后续方向，当前v4仍保留数据库一致性校验。PAT、签名密钥和TLS统一采用.secrets持久路径，未重新生成或替换原签名信任。Android Release不在本轮范围。

## 应用服务空仓启动与错误反馈

2026-11-01，本轮默认客户端清单1.0.56、Debug及本地testing来源；APK条目保持固定，版本/包缺失与服务访问失败分开反馈，访问失败统一为“尝试访问应用服务失败”。78项包管理、133项app JVM测试、完整Debug构建和模块边界通过；服务器空仓、逐行警告、GitCode仅下载imv及原进程提供新增目录/HTTPS Range通过，详见[主机证据](../../AppCenterServer/docs/bootstrap-validation.md)。

本轮计划仅覆盖安装前的缺包和服务不可达反馈及恢复，不需要创建Linux应用窗口。执行项目标准入口`scripts/adb-linux.sh devices`报告当前配置ADB服务不可达，未获取设备build、安装新APK、操作应用中心或采集新崩溃/画面证据；设备运行未验证，P6.1-030保持进行中。没有修改设备数据或既有窗口，Android Release不在本轮范围。


## Thunar首选终端关联

2026-11-01，PICO Swan（型号B3110、系统build6.2.0、Android16/API36），Debug与本地testing，rootfs20260815、Thunar4.20.10-1、exo4.20.0-2、foot1.28.0-2。实际原菜单验证及收尾时的已装APK SHA-256为7aba500ff6f1b878315a2cbecdb68d6263bd838a9ce5c4114f5634f366d248ae，冻结副本单独保存；验证期间另一会话也在构建/部署，不能用随后变化的构建目录APK替代该已装版本。Android Release不在本轮范围，G0～G6、其它功能及应用整体审核不扩展。

用户在Thunar右键文件夹选择“在此处打开终端”，报无法启动TerminalEmulator的首选应用。只读核查确认foot和exo-open真实存在，xfce4-terminal、xfce4-mime-helper、系统及HOME的helpers.rc和foot helper均不存在。对照[Thunar4.20默认菜单](https://github.com/xfce-mirror/thunar/blob/thunar-4.20.0/plugins/thunar-uca/uca.xml.in)与[exo4.20源码](https://github.com/xfce-mirror/exo/blob/exo-4.20.0/exo/exo-execute.c)，此精简环境走exo直接读取HOME配置、查找终端程序的路径；原配置没有候选终端。证据支持公共桌面默认值缺失，无需修改宿主权限、PRoot、合成器或Thunar程序。

公共TerminalDefaults已接入RootfsManager的安装、已有环境恢复及应用准备，在独立的usr/local/share注册foot标准Xfce helper，并只补系统及HOME缺失的TerminalEmulator=foot。名称同时匹配真实二进制和helper ID，不修改上游包，不为Thunar另写固定命令；系统/用户已有选择、其它首选项、自定义helper和原文件权限保留，拒绝链接重定向与过大配置。只补系统配置不能满足当前exo路径，HOME补缺原因及后续完整Xfce兼容见[桌面集成](phase6-desktop-integration.md#首选终端)。

主机87项rootfs-manager Debug单测、Debug构建和模块边界通过，其中新增7项检查覆盖重复准备、已有选择、其它配置、空值、自定义helper及重定向/大小拒绝。覆盖安装后没有手工补配置，设备自动生成系统/HOME关联与helper；rootfs和持久HOME的目录inode前后保持，无卸载或清数据。

最初验证请求被另一组仪器测试的安装及start/finish instrumentation进程重建打断，另一次服务请求被Android后台启动规则拒绝，均未取得菜单操作结果，不记为产品故障复现。按用户要求等待几分钟，确认无活动仪器测试后，通过正常GUI启动路径打开一个自有Thunar窗口；实际Surface显示测试文件夹，右键选中含中文和空格的子目录，菜单中点击原Open Terminal Here。由该菜单创建的foot实际Surface正常，终端内输入pwd并回车，画面显示当前目录准确等于所选路径；无原首选应用错误，不以窗口枚举或标题代替工作目录验证。额外读取内核proc children接口返回不存在，未据此推断终端失败或继续扩展诊断，最终工作目录依据实际pwd画面。

达到停止线后使用正常Ctrl+D和Ctrl+Q关闭本轮终端与Thunar，收尾Linux窗口0；仅用rmdir移除本轮空测试目录和精确清理自有Debug请求/截图，没有关闭其它应用或改变用户首选项。原始菜单与终端Surface、实际窗口元数据、安装/收尾摘要保存在项目忽略的本轮证据目录；临时上游源码及诊断脚本收尾清理。P6.3-003-I06标已解决，完整Thunar操作与头显体验仍按原任务验收。

## 翻译面板缩放始终垂直居中

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Debug及本地testing。最终已装APK SHA-256为83a9538047eac907ce7d08cb68b737b0678dffeeaaf47d4c2d03e0d5ec3fd8eb，与本轮冻结安装副本一致；覆盖安装保留应用数据、rootfs和Linux home。Android Release不在本轮范围，G0～G6和应用审核不扩展。

用户指出放大时顶边不动，要求翻译面板竖直方向始终居中主窗口。原因是此前为规避坐标反馈，首次DOWN保存topDp并固定左上角，把“初始居中”错误地替代了“所有尺寸始终居中”。现删除topDp及pinTop状态与消费者，使用同版公开Augment的CenterLeft、源窗锚点(1,0.5,0)及零offsetY；上、下边缘随高度对称变化，工具栏Y恒为0，X/Z继续跟随折入20°的主体右缘外8dp。关闭/分离、输入和右下缩放仍在同一个附属主窗口，未新增输入子窗或透明扩展。

居中缩放时，右下角向下移动d使高度增加2d；宽度仍按水平位移一比一。DOWN读取实际已显示尺寸，MOVE按对应已显示高度换算相对固定中点的坐标。每次尺寸更新等待真实目标宽高及硬件frame-commit，期间不再计算下一尺寸，之后拒绝早于该提交时刻的排队旧事件；超时停止当前手势的尺寸计算，继续消费到UP，不将超时当成帧已就绪。该门控保留同窗完整触摸流，避免简单恢复旧高度反馈公式；对应原故障机制与边界见[缩放分析](translation.md#缩放抽搐的原因与修复)。

主机验证：窗口181项JVM均无失败、错误或跳过；Debug、androidTest和模块边界构建通过，TranslationPanel样式0错误/0警告。更新中心坐标/静止指针回归与侧栏中点断言，内容替换仍保留手动宽高和语言；没有为居中改变独立翻译窗口的系统摆放或缩放。

真机目标用例为TranslationResizeDeviceTest.resizingCommitsEachSizeAndHoldingPointerCannotOscillate，参数translationChecks=center，只使用一个自有文件源窗及其附属翻译面板，不分离、不创建Guest窗口或开窗矩阵。首轮7.352秒在测试选窗前置条件超时，未进入缩放阶段：SDK附属根的LifecycleOwner不是Activity，新增的精确所有者筛选没有解析ContextWrapper。修正测试按生命周期/Context共同确定自有根，产品代码未因该测试问题增加全局选窗或跳过断言；最终4.422秒、OK(1 test)。

| 实际面板像素尺寸 | 验证结果 |
| --- | --- |
| 初始640×896 | 实际SpaceWindowAttributes为anchor=[1,0.5,0]、alignment=[0,0.5]、offset=[0,0,0] |
| 微移642×900 | 等待真实硬件帧；注入旧时间戳、旧局部高度的MOVE没有回退尺寸，三次固定父坐标停住均保持相同尺寸 |
| 放大720×996 | 原面板/按钮/缩放根保持，源窗高度不变，原生锚点/对齐/零偏移保持 |
| 缩小630×880 | 松手后仍保持中点对齐，工具栏Y=0；随后Alt+2清空输入且同一窗口、尺寸和居中配置保持 |

检查最终630×880的自有View图，正文、顶部两键及主体内缩放线标布局保持。该图不是PICO最终光学合成；原生实际参数、尺寸和硬件提交证明SDK居中路径，合成触摸与旧事件用例不扩大为实体鼠标/射线全部时序或最终头显手感。测试结束只请求关闭自有源窗、恢复临时语言默认，清理自有测试文件及冻结APK，保留tmp/translation-centered-*脱敏结果和几何日志。

## 系统Dock召回窗口的实际路径与权限

2026-10-31，目标只读复核为PICO Swan、ro.build.display.id=6.2.0、Android16/API36；项目BOM6.1.9保持。本轮不构建/安装APK、不启动或关闭窗口、不模拟点击、不改系统设置、权限或调试属性，窗口预算0；Android Release、G0～G6和应用审核不在本轮范围。问题是查明系统导航栏召回已运行应用与SDK复用开窗为何不同，成功证据为当前固件的调用链、选项传递和服务端权限边界；最终空间重算条件单独区分。

只读读取当前SystemUI及相关系统JAR，在项目tmp内作定向DEX检查。SystemUI为com.picoxr.systemui、versionName=1.6.17、versionCode=1035919219；导航栏Dock属于此组件，不是单凭Launcher包名判断。仅保存独立事实和校验摘要，不把系统APK/JAR、反编译源码或机器枚举入Git。

| 当前文件 | SHA-256 |
| --- | --- |
| SystemUI APK | b5166107216629a1bae9f9645ebb1389bf01906098b896fb7f03584ce947e5fc |
| pico-ext-framework.jar | 37ba0238235440fb42720930bf938d18d74d19c65e0266f0deb443220010e6d7 |
| pico-ext-services.jar | 31e96f9d8860a0b19aca3efc99863708109a1648a0c30ab9aefcfd8b51bdfb40 |
| services.jar | d3b5128eb638eeffa545668408711ffbae236b7a753bbb09d5ee3ad9c2773c87 |

已确认的调用链：DockViewModel在应用有既存容器时，从运行容器信息选中实例，读取其taskInfo.taskId，创建ActivityOptions.makeBasic，使用android.app.SpaceActivityOptions.setCallerTaskId写入Dock自己的Activity任务ID，再调用android.app.SpaceActivityManager.startActivityFromRecents(targetTaskId, options)。长按菜单打开指定容器共用此入口。没有既存容器或该调用失败时才回退普通启动Intent；因此不能把新启动分支的enter_from=click_dock当作已运行窗口召回的通用开关。当前APK混淆后的关键定位分别为ci.l0（应用打开）、ci.m0（指定容器打开）、ch.e.f（容器调起）；仅作本文件hash范围内的查找线索。

系统扩展SpaceActivityManager把options.toBundle传给ActivityTaskManager的startActivityFromRecents Binder入口。当前services.jar的ActivityTaskManagerService.startActivityFromRecents在操作任务之前强制检查android.permission.START_TASKS_FROM_RECENTS；当前设备dumpsys package permissions报告该权限保护级别为signature|privileged|recents。只读UID分类确认SystemUI运行在系统UID，SpatialStudio为普通应用UID，项目没有该权限授予；普通APK添加uses-permission不会自动得到此授权。本轮没有尝试调用受保护入口、申请系统角色或绕过权限，不能声称已获得普通UID调用的运行成功或拒绝回执。

2026-10-31按用户“普通应用可用才实施”的条件继续确认实际权限：先由dumpsys package -h发现正式check-permission入口，再执行下列只读查询。SpatialStudio的START_TASKS_FROM_RECENTS返回-1（PERMISSION_DENIED），同一包的INTERNET正对照返回0（PERMISSION_GRANTED），证明查询链有效；包状态为普通应用、非SYSTEM/PRIVILEGED且没有该权限授予。Android16[权限定义](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/res/AndroidManifest.xml)也标为signature|privileged|recents及隐藏SystemApi；缺少平台签名、受信任特权安装或系统Recents身份时，普通用户安装APK不能通过uses-permission或运行时弹窗取得。条件不成立，不改Manifest、不实现该系统调用，不为权限查询重装/启动应用或创建窗口，结果保留tmp/dock-permission-check.json。

```bash
./scripts/adb-linux.sh shell dumpsys package check-permission android.permission.START_TASKS_FROM_RECENTS com.zkwz.spatialstudio 0
./scripts/adb-linux.sh shell dumpsys package check-permission android.permission.INTERNET com.zkwz.spatialstudio 0
```

SystemUI/Launcher的包级check-permission也返回-1；不能把此包级授予结果解释为系统UID不能调用。前述Dock路径与系统UID身份已独立核实；包权限授予、Binder调用者身份检查和Recents特殊授权属于不同判断。本轮不使用shell权限身份冒充应用调用结果，不以adb查询成功声称普通APK能调用受保护入口。

服务端任务恢复路径在moveTaskToFrontLocked前调用扩展updateContainerCaller。SpaceActivityTaskSupervisorImpl读取选项内callerTaskId，找到真实调用任务，再由SpaceTaskImpl/SpatialContainer.updateCaller将其转成callerContainerId与callerPkg，随容器信息传递。因此Dock路径确实附带调用来源，区别于仅凭目标ID及tag复用开窗。定向方法中已确认上述操作；ActivityTaskSupervisor的常规反编译未完整重建复杂控制流，补用simple模式核对调用顺序，不以错误输出的伪方法体作运行证据。

本轮日志缓冲区没有匹配的RecalcTransform/NormalContainerRecenterNeeded点击事件，未要求用户重新点击；实际移动差异仍引用[既有管理页对照](#spatialstudio管理页面)：Dock触发RecalcTransform=true、NormalContainerRecenterNeeded=true，普通任务调前保留原坐标。当前静态结果证明调用及权限不同，没有证明callerTaskId是重算的唯一条件，也没有定位最终引擎的全部视野/遮挡/距离判断。需精确对应一次操作时，可围绕用户对同一既存窗口的一次Dock点击采集DockViewModel、ContainerMgr、任务调前、callerContainerId/callerPkg及重算标志，并比较窗口身份、尺寸和实际空间位置；没有新证据时不重跑普通调前变体或开窗矩阵。

当前停止线已达到：Dock使用受保护的系统任务恢复入口，当前普通APK不能直接套用，Shared Space公开召回能力仍受限。公开SDK边界及后续所需PICO支持见[桌面集成调研](phase6-desktop-integration.md#shared-space窗口召回视野的sdk边界)。结束清理本轮系统APK/JAR、临时源码及工具下载，保留脱敏调查摘要；系统与产品运行状态没有更改。

## 独立翻译窗口四项快捷键与输入焦点

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Debug及本地testing。专项实际运行APK SHA-256为2547e255e1b51ab3262e35a4c515e076f132c8b9255c0d4640bd2b857a9a397a，设备base.apk与当前构建一致；覆盖安装保留应用数据、rootfs和Linux home。Android Release不在本轮范围，G0～G6和应用审核不扩展。

用户反馈分离后四项快捷键不能正常工作。代码确认独立Activity只创建无capture回调的TranslationWindow，Alt+3/4被明确拒绝；输入编辑器也没有显式快捷键焦点请求，仅唤回容器不能证明光标进入编辑器。独立窗现复用WindowScreenshot的PixelCopy、框选、触摸和生命周期，直接在现有独立窗显示截图控件，不挂载第二个翻译面板。Alt+2、读取完实际选区及确认裁图后生成一次输入焦点请求，原生编辑器等真实窗口获焦点且可见后requestFocus并放置末尾光标；输入、服务结果和布局变化不会重复抢焦点，退役清理监听。独立窗截自身内容时先保留原画面，确认裁图后才替换正文；截图中的Escape/Back优先取消截图。

主机验证为窗口181项、app134项、translation11项JVM，均无失败或跳过；Debug、androidTest及模块边界构建通过，TranslationPanel样式0错误/0警告。新增状态回归覆盖显式操作焦点序号、读取/框选期间不抢焦点、编辑/缩放不重复请求和关闭重开。

真机只使用一个自有文件源窗及其分离窗，不创建Guest应用或图形矩阵。TranslationDetachedShortcutsDeviceTest目标方法4.816秒、OK(1 test)：实际原生选区的非空文字由源窗Alt+1填入原独立窗，编辑器hasFocus/hasWindowFocus均为true，直接派发普通字母成功进入编辑器；源窗和独立窗Alt+2均清空原输入并保留光标。源窗Alt+3/4、独立窗Alt+1/3/4都执行实际动作；四次截图均经过PixelCopy、真实拖选及本地OCR，识别出固定夹具文字，Alt+3保持ocrOnly=true，Alt+4为false。同一独立DecorView、稳定ID及单个新增独立窗保持，源窗没有新附属面板。

初次测试把普通字母的两个按键边沿也断言为必须handled，而Android正常编辑不要求两个边沿都返回true，导致测试失败；修正测试为断言真实输入结果，产品代码未因该测试失败增加吞键。测试临时关闭在线服务并在finally恢复原提供商、快捷键和总开关，因此本轮不证明在线译文、全部服务或账户鉴权；Linux PRIMARY生产路径未修改，已有Linux证据保持其版本范围，本轮实际非空选区来自Host原生夹具。源窗再次获得系统焦点的旧前置超时场景、真实实体键盘和头显空间遮挡/最小化仍不由本专项替代。测试结束只关闭自有窗口，清理固定夹具和本轮冻结APK，保留tmp/translation-shortcuts-*脱敏日志。

## Tabby普通启动失败的分层诊断

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK6.1.9，Debug客户端1.0.56与本地testing供给；Tabby实际包为1.0.238-5，官方主ELF SHA-256为1632f6728c74ab8cf81eadee8965e0c1fb806eda7d42ed10bbf1eec2adc08eef，与固定制品一致，内含Electron43.7.0、Chromium150.0.7871.250。结论：SpatialStudio选择的ANGLE OpenGLES启动后端不适配本机无DRM的KGSL环境，造成首帧之前初始化失败；不是最小化状态损坏或Tabby业务配置问题。修复APK后普通应用中心入口已通过，包内旧desktop/CLI的签名更新仍阻塞，不能合并宣称所有入口修复。

失败现场为configure_acked=true、surface_ready=true、has_buffer=false、presented=false、lifecycle=Creating；早期两次GPU子进程均报Failed to get system egl display和EGL_NOT_INITIALIZED，最终存活的是use-gl=disabled后备进程。宿主持续显示加载占位，是尚未收到客户端内容buffer，不能用显示/恢复窗口请求补造首帧。

按Chromium150.0.7871.250的[DEPS](https://raw.githubusercontent.com/chromium/chromium/150.0.7871.250/DEPS)核对ANGLE commit c5bf49e78850a5335a8fa2a7bfb53b559fbfc927；其[FunctionsEGL](https://raw.githubusercontent.com/google/angle/c5bf49e78850a5335a8fa2a7bfb53b559fbfc927/src/libANGLE/renderer/gl/egl/FunctionsEGL.cpp)在系统display初始化失败后返回上述错误。Chromium的[WaylandGLEGLUtility](https://raw.githubusercontent.com/chromium/chromium/150.0.7871.250/ui/ozone/platform/wayland/gpu/wayland_gl_egl_utility.cc)在WAYLAND_GBM构建中直接添加EGL_PLATFORM_ANGLE_NATIVE_PLATFORM_TYPE_ANGLE=EGL_PLATFORM_GBM_KHR；本设备无可用DRM render node，现有主路径是Turnip/KGSL。

临时LD_PRELOAD诊断只记录库身份、受控环境字段、display类型及真实返回码，保留errno，不额外消费EGL错误；宿主和ARM透传检查先通过。实际GPU进程使用ANGLE OpenGLES0x320E、native platform GBM0x31D7、空native display，managed EGL vendor、Turnip ICD及zink环境均存在，系统libEGL.so.1和项目libEGL_mesa.so确已加载；ANGLE eglInitialize返回false，调用方取得0x3001。此前默认/显式surfaceless对照成功并不覆盖这个参数组合，不能据其否定平台启动适配缺陷。

无窗口精确对照在同一Guest普通用户环境下使用官方包内ANGLE：GBM空显示失败0x3001，surfaceless、默认display及ANGLE Vulkan均初始化EGL1.5成功。每个子命令12秒预算，不创建toplevel或伪造GBM设备。随后仅改变后端为ANGLE Vulkan的诊断实例交出1414×959首帧，真实GPU进程加载libvulkan_freedreno.so，无use-gl=disabled或disable-gpu，支持修正共享启动配置；未改应用JS、串口黑名单、图形缓存、设备权限或沙箱范围。

产品修复将ChromiumLaunch默认和RootfsManager托管/etc配置改为use-angle=vulkan，同时修正Tabby的APK execOverride中显式遗留的gles。disable-features=Vulkan继续限制Chromium独立的原生Vulkan/Skia路径，不是关闭ANGLE Vulkan。显式用户参数及用户自有配置保留，managed旧配置在会话启动时幂等升级；新增回归覆盖该迁移与用户配置保留。Tabby包内desktop及/usr/bin/tabby仍属于已签1.0.238-5，未直接改写包文件；候选1.0.238-6及1.0.57清单已准备，但项目包签名目录缺失，签名/发布/CLI复验未完成，默认客户端仍1.0.56。

最终冻结Debug APK SHA-256为ae6aa7095dd7dec5eabda0543fdefb1b551c45f113e79d01af3fcf5349d76a2e，ZIP全量校验、覆盖安装及设备摘要一致，保留rootfs、home与原配置。实际app_center_open经StoreController普通入口启动，Tabby交出1414×959内容帧；Command:TimedOut只表示长驻命令等待超时，功能结论来自真实buffer、PixelCopy及后续输入。最终GPU进程使用use-angle=vulkan，映射libvulkan_freedreno.so，无禁用GPU参数、无诊断预加载库或软件ICD。传输仍为wl_shm/L0，不能将GPU渲染成功写成L1导入、零拷贝、性能或完整GPU Gate通过。

在该正常实例点击真实Tabby原生“−”后，Activity RESUMED→CREATED、可见性2→0，管理页显示入口恢复同WindowId/tag/generation/peer及同一taskId，尺寸保持；恢复后点击设置按钮，实际工具栏像素变化及设置hover提示通过，仅保留右上260×90控件裁图，不保存终端正文。所有临时诊断库、脚本与设备缓存已清理，普通Tabby实例保留供用户使用，其它会话和Zotero窗口未关闭。85项catalog及80项rootfs Debug JVM、Debug构建、模块边界及35项配方检查通过；厂商命令初轮12项有1项发现VSCode冻结CLI仍为gles；将回归改为分别核对已签旧版本的固定后端及新Tabby候选的GUI/CLI一致性，13项通过。旧CLI行为和待更新事实保持，不以测试调整宣称其已修复。Android Release、完整应用审核和其它窗口矩阵不在本轮范围。

## Zotero密钥环解锁提示识别

2026-10-31，用户报告每次打开Zotero都要求密码，并询问是否与包签名密钥相同。只读检查既有窗口确认Zotero与独立gcr-prompter同时存在，提示框640×360；仅检查顶部150像素，实际标题为Unlock Keyring、说明为Authentication required，未捕获密码输入区域、未输入密码或点击对话框。它是Linux凭据密钥环解锁界面，与开发机缺少的OpenPGP包签名文件无关，亦不能据此认定为Zotero账户密码。

该次只读识别没有确定请求方和解锁生命周期；未读取密钥环条目/秘密、未删密钥环、未设空密码或关闭凭据保护。后续定位与修复以[自动解锁复验](#凭据密钥环初始化与自动解锁)为准。

## 凭据密钥环初始化与自动解锁

2026-11-01，PICO Swan、Android16/API36、固件6.2.0、Spatial SDK BOM6.1.9、客户端清单1.0.56；本轮使用Debug与本地testing，Android Release不在范围内，G0～G6和应用整体审核不变。[设计及接口](credential-keyring.md)记录固定GNOME Keyring51.1、GCR3.41.2与libsecret0.21.8.2依据；APK离线私有组件约1.1MiB，不修改冻结底座或包数据库。

原故障在共享总线上取证：默认密钥环Locked=true，正常应用中心启动Zotero后捕获Unlock(default)和Prompt(空窗口标识)，请求连接的真实PID与新Zotero窗口peer一致。监听仅匹配解锁与提示方法，没有监听秘密读写或捕获密码输入；独立提示窗来自gcr-prompter。GNOME原接口可接收父窗口标识，但此次调用为空，不能按应用名或当前焦点猜父关系。PRoot共享D-Bus未接入登录解锁，关闭提示不会使保险箱解锁；本轮没有证明旧版本每次重锁的所有可能机制。

实现由Host在noBackupFilesDir封存每次安装独立的随机密钥，Android Keystore执行AES256/GCM，固定SKR1同UID连接交付内存密钥；Guest经libsecret加密会话创建/解锁本机保险箱。初始化正式准备、会话RUNNING及普通GUI使用同一入口，密钥不在镜像、argv、环境、日志或Guest明文文件中。旧默认锁定时明确返回LEGACY_LOCKED并保持默认；正常解锁后复制并核验条目、检查源变化，再切换默认，原保险箱保留。

105项runtime-supervisor JVM（含4项版本/状态/截断/密钥记录边界）、4项初始化脚本安全检查、Debug构建与模块边界通过。独立测试UID的真实Keystore检查通过：重建对象可恢复同一密钥，96字节封存记录不含明文随机密钥，篡改密文和丢失Keystore密钥均失败且保留原密文；首轮测试运行器缺失未执行，补齐依赖后实际运行通过。

独立Debug验证安装从ABSENT执行正式rootfs和初始应用事务，未覆盖既有验证安装或用户环境。初轮PREPARE_FAILED暴露创建调用的完整D-Bus接口名错误，并核对libsecret在默认别名缺失时返回NULL的语义；两处修正后，只重置本轮尚无凭据的空保险箱并升级验证APK，正式prepareExisting进入SUCCEEDED且实际READY，不重跑无关大包事务。该范围证明修正后的空保险箱创建与初始化准备恢复，不将初轮记为一次性冷初始化通过。

`python3 scripts/keyring_device_gate.py --id initialization.credentials`在同一独立验证安装通过16项无图形窗口检查：标准libsecret写入/读取固定假凭据，锁定旧保险箱时不切默认，解锁假旧保险箱后迁移及读回，原有受管凭据保留，实际强停并重启本轮验证会话后自动解锁，两类凭据继续可读，源加密保险箱保留，无gcr-prompter窗口，固定假凭据清理通过。未枚举或输出用户秘密；验证安装与Keystore测试包已卸载，既有验证安装保持。

最终正式包名Debug APK SHA-256为3f77a8493b62b5570d019d4829403ca79ceb1c3df5e50f31943964100dce356a，覆盖安装保留原rootfs、HOME与配置。部署后原默认真实返回LEGACY_LOCKED，正常Zotero入口再次产生原解锁框；用户在头显完成最后一次旧密码解锁后，实际返回READY且提示窗消失，新旧两份加密保险箱均保留。最终版本重建会话也记录credential_keyring_ready。旧环境复开验证期间，同包被并行覆盖安装并多次因start/finished instrumentation强停；最终APK的Zotero已走真实启动命令，但首帧观察被并行仪器测试中断，原应用无提示复开尚未闭合，不把独立假凭据检查冒充原故障已解决。已有环境的后台检查不再主动新开会话，首次安装复用原准备会话，后续实际会话和GUI启动仍强制准备。用户随后要求交手动验证，本轮不再追加开窗；交接目视操作为正常关闭重开Zotero及重启Linux会话后再次打开，确认均无密钥环提示。

## 原生最小化转接系统窗口

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9、客户端清单1.0.56，使用Android Debug及既有本地testing供给；未清应用数据、rootfs、Linux home或Tabby配置，Android Release不在本轮范围，G0～G6及应用审核状态不变。

用户报告应用原生最小化后窗口残留且无法点击，随后明确为Tabby，并报告后续打开持续加载。共享合成器原先未覆盖Smithay的minimize_request，标准xdg_toplevel.set_minimized被默认忽略；这确认了协议桥缺口，不能独自证明Tabby后续加载故障的根因。临时GTK标准标题栏旧版对照中，“−”按钮未收起PICO窗口；Mousepad空白窗口只有关闭按钮，未作为原故障复现证据，两者均无私人内容。

实现通过wayland-core→native-bridge→CompositorListener→CompositorHost→SpatialWindowHost传输已提交显示根的WindowId及presentationRevision，回到同一主线程队列核对仍存活的Linux端点；嵌入对话框归实际父根，其它独立窗口保持各自身份。Shared Space使用对应独立任务根Activity的moveTaskToBack(false)，不缩小Guest geometry/buffer、不发close、不销毁Guest；生命周期和容器真实回调负责失焦、Surface与渲染节流，恢复复用原非空tag。未知WindowId、关闭中、恢复中、旧显示版本及失效Activity拒绝；最小化返回值只代表系统请求结果，不提前伪造隐藏状态。

官方[6.1.9最小化API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/minimize-window-container.html)要求已有Stage，固定SDK实现亦检查该条件；不能用于本项目Shared Space。Android[任务后台接口](https://developer.android.com/reference/android/app/Activity#moveTaskToBack(boolean))保留任务内Activity顺序；[Wayland协议](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)将set_minimized交给合成器，客户端没有对应的unset_minimized请求。中文llms.txt入口本次返回HTML，直接相关中文Markdown和6.1.9 API已核对；未复制动态语料。宿主最近任务列表不能稳定枚举每个PICO独立任务，最初加入的appTasks查找已移除，保留精确端点和isTaskRoot校验。

最终固定Debug APK SHA-256为b038ba14bf6b799a2c240e0707960faf9c5786a752d2ebc350efb9a55ba6f72d，覆盖安装保留数据。GTK真实“−”按钮经实际Wayland请求成功触发系统后台：目标Activity由RESUMED进入CREATED，可见性2→0，未退出；管理页显示入口恢复原WindowId/tag/generation/peer及同一Android任务，尺寸800×509不变，真实Surface已重新创建。恢复后点击固定测试按钮，客户端回执及PixelCopy实际图像均确认文字变为Restored input works；旧显示版本及未知WindowId拒绝。早期检查被另一instrumentation结束时的系统进程重启打断，未计为功能通过；后续按用户要求间隔两分钟再补受影响项，不操作其它会话或运行整套开窗矩阵。临时GTK源码、标记及自有窗口已清理。

Tabby原位及普通入口诊断中，Host记录OPEN但contentReady=false，Android Window截图为宿主旋转占位，Guest Surface截图全透明；“显示窗口”请求复用原端点并取得真实焦点，仍未取得内容帧。新增无标题正文的原生拓扑事实确认configure_acked=true、surface_ready=true、has_buffer=false、presented=false、lifecycle=Creating、visibility=Focused。原串口serial黑名单仍存在，窗口配置的保存尺寸有效且无minimized字段；官方固定版本只保存边界及maximized，尚无依据重置配置或归因于最小化持久状态。最小化桥不能自行补造客户端尚未提交的内容帧。

限定诊断只在当前Tabby1.0.238-5的普通参数后追加一次--disable-gpu，保留原profile与全部保护配置，实际很快取得1414×959内容帧；在该诊断实例的真实Tabby“−”按钮验证系统隐藏及同WindowId/tag/generation/peer恢复后继续有内容帧。仅截取右上窗口控件，未保存终端正文。该结果说明首帧等待与图形启动路径相关，不证明GPU驱动的具体失败点，也不把软件模式作为GPU Gate通过或自动写入产品默认值。

为区分图形缓存与图形执行路径，停止诊断实例后，将GPUCache、DawnGraphiteCache、DawnWebGPUCache原目录原位移至本轮私有备份，保持其它配置不动；普通入口在30秒观察内仍无首帧。停止该实例后删除本轮新缓存并精确移回三个原目录，备份目录已移除，原配置未改。官方构建未开放--inspect本机端口，限定调试未取得应用内部状态；对应实例已结束，临时ADB forward已移除。普通入口已按上节修正ANGLE后端并复验，未将软件设置写入默认值；I02与I06的已解决结论来自最终普通入口，包内CLI更新及审核独立开放。

主机完整scripts/build-linux.sh --skip-bootstrap已通过（含Rust/JVM、Debug、模块边界、JNI导出、包分页与19项Mesa等待边界），相关窗口/合成器182项JVM通过。后续移除不可靠任务枚举及补充无标题正文的原生拓扑事实后，相关Debug构建、格式与模块检查通过；固定副本经ZIP全量校验，规避共享APK被并发重写时的一次安装解析失败，失败时未清数据。最终冻结APK与设备base.apk摘要一致，专项后crash buffer为空；最终普通Tabby实例的原生按钮收起/同身份恢复/设置点击也已通过，见上节；系统自身最小化/恢复入口的佩戴体验、嵌入子窗及其它应用完整矩阵仍未证明。

## 翻译分离后再次呼出与恢复默认摆放

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Debug APK SHA-256为831b765def9343b137202300110c0173758fc79994c6fa038b19a795f3ef6fbc，覆盖安装保留应用数据、rootfs和Linux home，专项前后设备base.apk与冻结包一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户报告源应用Alt+2→分离后，再按Alt+2无法呼出；并明确反馈相对右侧摆放仍不准确，要求评估鼠标定位，可靠性不足则恢复原行为。代码发现独立窗复用后的显现受Activity.hasWindowFocus门控，Android焦点为true时完全跳过SDK调前请求，这不能作为空间可见/遮挡的可靠判断；另补强源模型缓存的归属不变量，已经迁移到独立WindowId或已关闭的ViewModel不能被误判为源窗的可见附属面板。当前每次明确快捷键选中独立翻译窗，都按原名称/非空tag发一次restoreWindow，不循环重试、不重建或重新设置尺寸；源窗仍按既有附属→独立→新附属优先级响应。多个独立窗选择最近激活/显式唤回者，不再按可能滞后的Activity焦点标志排序。

对照同版[Placement工厂](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-companion/index.html)、[Orientation](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-orientation/index.html)与中文窗口声明，当前公开入口仅提供相对窗口四向/间距且系统决定朝向，没有可验证的鼠标世界点任意位置创建参数。Host局部XY没有世界深度；Stage/Entity变换不能代替Shared Space Planar窗创建。结论限定本项目当前版本和公开API，不以未测的量化精度声称系统全局不具备该能力。按用户明确选择删除Placement.right、动态放置尺寸回调、单飞交接与锚点缓存/诊断类，translation容器不配置placement，恢复系统默认初始摆放；继续保留原有尺寸传递和首次创建resize。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :spatial-window-host:testDebugUnitTest checkModuleBoundaries`，窗口174项JVM无失败/跳过（删除旧放置两项，新增源缓存迁移/关闭归属回归）；Registrar与Panel样式0错误/0警告。首轮编译发现旧Debug诊断字段仍引用已删除函数，已清理引用后重建通过，没有跳过来源或模块检查。

真机只运行现有目标方法的`-e translationChecks reuse`分支一次，3.313秒、OK(1 test)，仅一个自有文件源窗及分离产生的一个独立窗；不重复缩放和原source Activity获焦点前置用例。

| 操作 | 最终Debug证据 |
|---|---|
| 源应用Alt+2→分离 | 真实左上按钮坐标触摸分离，独立窗保留原草稿 |
| 分离后再次Alt+2（两次） | 每次先写入有区别的固定草稿，再从同一个源Activity投递Alt+2；独立输入清空，Activity/DecorView/WindowId及实际宽高不变；源窗没有创建重复附属面板 |
| 显式显现请求 | 目标稳定WindowId对应的container_restore_request精确两条，均result=requested、mode=reuse-tag，证明每次快捷键均实际走SDK调前路径，未被Android焦点条件吞掉 |
| 独立窗关闭后再次Alt+2 | Escape关闭独立窗并等到Activity销毁；原源Activity再次Alt+2，重新出现自身附属翻译、关闭/分离标记同主根，Host已无旧独立记录 |
| 默认摆放 | Registrar无自定义placement，放置交接/锚点类及Debug字段已删除；未增加鼠标坐标推算或Stage调用 |

结束仅关闭自有窗口、恢复临时语言默认值、清理测试APK、远端图片、冻结安装副本和临时官方文档；保留脱敏结果及这两条显现事件。上述证据证明本次按键处理、显式SDK请求和重新附属呼出，不将其扩大为系统UI占焦点时保证强制抢焦点、物理键盘全部输入场景或世界坐标精确摆放；上轮source Activity重新获焦点前置超时没有直接重跑，仍按其原证据范围记录。

## 翻译分离窗口相对源窗右侧摆放

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Debug APK SHA-256为793ea04b7bf391ce035f230b285cbaf9b0f8b9482e8213bb0262b90743295c71，覆盖安装保留应用数据、rootfs和Linux home，设备base.apk在专项前后与冻结包一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户要求独立窗尽量出现在原附属翻译面板所在区域。已核对同版[WindowContainer.placement](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)、[Placement.right](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-companion/index.html)、[ContainerProperties.defaultSize](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-container-properties/index.html)及[中文声明文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)。公开接口支持相对源WindowContainer在四个方向及dp间距摆放；独立窗朝向仍由系统决定，没有该接口下的任意XYZ/旋转继承，故不承诺与20°子窗逐像素或全姿态重合。

分离现采用源窗稳定WindowId→登记containerName/实例tag→PlacementContext.containers精确匹配，返回Placement.right(anchor,0.dp)，不选可能已变化的临时focused容器。只在首次创建消费一次单飞交接，失败/绑定/关闭按目标ID清理；复用已有tag不重放位置。动态ContainerProperties先提供实际含frame尺寸再摆放，避免按固定默认宽高初始化后又调整；源窗缺失会记录not_applied并退回系统默认，不把未应用记成功。产品SDK调用仍只在SpatialWindowHost适配器，未使用Stage或私有坐标接口。

首次完整构建被并行Tabby启动契约v1/v2与签名供给不一致阻止，保持来源校验且未修改对方工作；模块先独立编译/测试。对方恢复当前1.0.56一致契约后，正常入口重新构建通过：`:app:assembleDebug :app:assembleDebugAndroidTest :spatial-window-host:testDebugUnitTest checkModuleBoundaries`。窗口175项JVM无失败/跳过，新增两项覆盖创建单飞/一次性消费、读取初始请求不消费、迟到旧目标不能清除新目标；Registrar与实际渲染Body合并样式检查0错误/0警告。未重复其它模块全套测试。

真机只运行现有方法的`-e translationChecks placement`分支一次，3.293秒、OK(1 test)，一个自有file-manager源窗及其分离翻译窗，不重跑缩放或上轮未闭合的焦点回归。结果如下：

| 检查 | 最终Debug证据 |
|---|---|
| 实际SDK放置回调 | translation_detach_placement为INFO/requested，sourceWindowId与本次确切源窗相同，side=right、offsetDp=0；未出现not_applied |
| 源实例归属 | 分离Activity按稳定目标ID读取Host诊断状态，其placementAnchorWindowId等于源窗ID，不依赖日志解析驱动产品行为 |
| 内容和生命周期 | 左上真实按钮坐标触摸分离成功，草稿原样保留；显式关闭源窗后独立窗未销毁、原生编辑器仍显示原草稿；Escape关闭独立窗正常 |
| 保留UI约定 | 顶部左分离/右关闭、32dp正文避让、两键/输入/缩放同主窗及无右侧扩展的初始化断言继续通过，分离窗没有自定义顶部按钮 |

该证据证明目标固件实际执行SDK回调并收到正确源实例及右侧零间距配置，独立窗真实显示和源窗关闭隔离通过；没有捕获两个窗口的世界坐标或最终头显光学图，不能据此认定绝对世界位置误差、20°折角或手动改高后的垂直位置完全保持。最终摆放仍受系统朝向/布局与透明frame影响，原源窗口再聚焦回归仍按上一分册记录未闭合，没有用本次成功覆盖它。

结束关闭仅本轮自有窗口、恢复临时默认语言、卸载测试APK并清理远端图片、冻结安装副本及本轮临时SDK符号检查产物；保留脱敏构建/测试与放置事件。没有卸载主应用或修改用户窗口、AppCenter签名供给及全局PICO配置。

## 翻译主面板顶部左右按钮

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing不变。最终Debug APK SHA-256为bd4273425f771807ab32909513cd619ae826c6b042d5e42729a0524855e6a009，覆盖安装保留应用数据、rootfs和Linux home，两项专项前后设备base.apk与冻结包摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

按用户新要求移除右上按钮专用Augment，在主面板内部增加32dp固定顶部留白，分离位于左上、关闭位于右上；每个按钮24dp，左右距边8dp、上下4dp，无额外底板。正文和滚动区域下移32dp，按钮不滚动；关闭、分离、输入框及右下缩放均在同一个主SDK窗口内完成布局和硬件画面提交，消除按钮窗口独立更新导致的错位。主体默认仍320dp宽、高为源窗80%，完整圆角且没有右侧透明扩展，侧栏位置不变；独立翻译窗口仍无自定义顶部两键。

通过`:app:assembleDebug :app:assembleDebugAndroidTest checkModuleBoundaries`，TranslationPanel样式0错误/0警告。本轮仅布局与窗口结构变动，未重复上轮315项JVM；更新现有设备用例，直接断言同窗身份、顶部坐标、正文避让和缩放时右侧按钮随宽度更新。

首轮目标方法11.342秒，在source Activity重新取得焦点的既有回归前置条件处超时（restoreWindow已发出同tag请求），整项结果为失败，不能记全部通过。超时之前以下改动范围已逐项通过：

| 检查 | 首轮结果 |
|---|---|
| 同窗与布局 | 关闭、分离、输入和缩放标记均为同一个640×896px SDK根；源Activity没有56×112按键窗或45×45缩放窗 |
| 顶部位置 | 分离中心(40,32)px、关闭中心(600,32)px，符合左右8dp边距/24dp按钮/上下4dp；输入原生View位于64px顶部区域以下 |
| 缩放同步 | 微移2/2px为642×898，停住三次保持；放大80/50为720×946，缩小−10/−8为630×888。每次同时断言关闭中心X=主窗宽−40px及两键仍同主窗，等待真实硬件frame-commit；主窗offset固定(0,−448,0)px，UP不重居中，正文/草稿保持 |
| 分离 | 左上按钮实际坐标触摸成功，独立窗保留草稿且没有额外顶部按键或缩放附属根 |
| 聚焦回归 | 调前源窗后未在6秒内获得预期Activity焦点；本轮未闭合，未修改聚焦产品逻辑或自动反复抢焦点 |

随后只补验本次布局涉及的两个按钮：同一个既有方法增加`-e translationChecks controls`分支，跳过已通过的缩放和已记录失败的后续聚焦回归；实际点击右上关闭后断言面板退役，再呼出一次以验证左上分离，最后Escape关闭独立窗。3.516秒、OK(1 test)。这是必要的两键功能验证，不把此结果用于覆盖首轮失败或声称聚焦已恢复；没有开窗矩阵、压力循环或额外Guest应用。首轮各用一个自有源窗及其分离窗，补验也仅使用同样必要窗口。

已检查最终630×888px主窗View图：顶部左分离/右关闭、正文留白协调，右下缩放直接在主体；无按钮浮窗或右侧透明列。焦点诊断期间观察到其它Tabby窗口创建及焦点变化，当前系统UI也曾持有焦点，但不足以证明超时原因，故保留聚焦回归待定位，不归因于本次布局或外部操作。原聚焦历史证据仍只对应其旧APK范围。

结束关闭本轮自有窗口、恢复临时语言默认值，清理测试APK、远端/本地图片与冻结APK，保留脱敏测试日志和结果。已验证本次布局、两键点击和同窗缩放；源窗口再聚焦、头显最终光学/射线及完整语言服务仍未闭合。

## 翻译右上按钮条独立抬高与移除透明扩展

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing不变。最终Debug APK SHA-256为db7fff799d919fa80e432769b329ed364dbde7c64b29640ad0f3ea61fec0caee，覆盖安装保留应用数据、rootfs与Linux home，专项前后设备base.apk摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

按用户调整后的要求，把右上关闭/分离从主窗提取为一个独立28×56dp Augment，四角8dp，内部两按钮仍各24dp且上下排列、白底深色；不创建两枚分开的圆片。按钮条沿主体旋转平面的朝观察者法线抬高4dp、左缘向主体内叠6dp，顶边上移4dp，保持20°朝向；采用同版公开Augment.offset/rotation3D，关闭玻璃且focusable=false，设置见[当前实现](translation.md#紧凑布局外部按钮与分离)。主面板恢复完整10dp圆角，实际宽度等于主体宽度，彻底移除右侧27dp透明扩展；缩放绘制/热区/输入仍全部留在主面板，左上固定及一比一缩放逻辑保持。独立翻译窗口仍不额外挂载两键。

通过`:app:assembleDebug :app:assembleDebugAndroidTest checkModuleBoundaries`，TranslationPanel样式0错误/0警告。本轮为布局和SDK窗口结构调整，未重复上轮315项JVM；使用现有目标Android用例核对窗口身份、真实像素/尺寸与系统3D偏移、按钮点击和受影响的缩放/分离路径。

只运行一次TranslationResizeDeviceTest目标方法，8.005秒、OK(1 test)，一个自有文件源窗及其分离窗，无图形矩阵或开关循环。

| 检查 | 最终Debug结果 |
|---|---|
| 主窗无透明扩展 | 初始SDK根640×896px，等于320dp主体宽；中部最右像素为白色，右上角恢复圆角透明裁切，实际主窗View图确认完整圆角矩形 |
| 独立按钮窗口 | 关闭/分离标记同属另一个56×112px根，与输入根不同；实际按钮条View图已检查 |
| 空间偏移 | 主窗offset=(0,−448,0)px，按钮条=(587,−456,222)px；符合X=2[(320−6)cos20°−4sin20°]、Y=−448−8、Z=2[(320−6)sin20°+4cos20°]的像素量化，朝观察者法线分量为4dp且上移4dp |
| 箭头位置 | 仍为offset=(616,0,224)px，按主体右缘外8dp定位，未受按钮窗或移除扩展影响 |
| 主体内缩放 | 输入框/缩放同一个主根，源Activity无45×45px独立缩放根；微移2/2px为642×898，停住三次保持，放大80/50为720×946，缩小−10/−8为630×888，真实硬件frame-commit及固定主窗offset通过，松手不重居中 |
| 按键与会话 | 缩放后按按钮根内实际图标坐标触摸分离成功，独立翻译窗无动作附属根；附属优先、尺寸复用、遮挡后聚焦和空选区静默继续通过 |

测试结束关闭仅自有窗口、恢复临时语言默认值、清理测试APK、远端/本地图片与冻结安装副本，保留脱敏日志。窗口尺寸、身份和系统偏移已证明，最终头显层次感/遮挡及空间射线手感仍需实际体验；本轮未扩大网络服务、性能或完整设置验收范围。

## 翻译右下缩放输入并入主体

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing不变。最终Debug APK SHA-256为a940208f202a6b1761808d4cec4daa45c20568a3631f6c23ff03ca68f90e0f8a，覆盖安装保留应用数据、rootfs和Linux home，专项前后设备base.apk摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户明确要求右下缩放不再属于另一个subwindow。本轮已删除TranslationResizeHandle及其独立Augment：缩放绘制、22.4dp命中节点、输入框和右上两键均属于唯一主翻译Augment。通过主SDK Window.Callback仅捕获从主体角落实际boundsInWindow开始的手势，不再创建透明输入窗；非角落手势仍交给原委托。与同版官方Augment的公开TopLeft/offset及Android MotionEvent.getX/Y视图局部坐标契约对照，首次DOWN将当前顶边锁存到会话topDp，后续固定主窗左上角，宽高按位移一比一改变，UP不再重新居中；尺寸变化不再改变接收事件的局部原点。原因及正式接口链接见[当前缩放分析](translation.md#缩放抽搐的原因与修复)。

默认面板仍居中、向使用者折入20°；用户手动调整后保留固定顶边和宽高，替换内容/配置重建不复位，真正关闭才重置。侧栏X/Z继续按主体右缘外8dp定位，Y跟随手动调整后的主体中心。27dp透明扩展及顶边齐平的右上两键保持同窗，独立翻译窗仍由系统窗口控制缩放。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :translation:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`，translation11项、窗口173项、app132项，共315项JVM无失败/跳过。回归覆盖一比一缩放、固定输入原点、侧栏纵向中心和快捷键保留topDp、关闭清理topDp；TranslationPanel及WindowSideControls样式0错误/0警告。

真机只运行一次既有TranslationResizeDeviceTest目标方法，6.329秒、OK(1 test)，使用一个自有文件源窗及其分离翻译窗，未增加图形矩阵或开关循环。输入、关闭、分离和缩放标记得到同一个WindowInspector根，源Activity没有45×45px独立根；角落热区实际44.8×44.8px。初始外窗694×896px，主体640px、右侧透明扩展54px，实际侧栏初始offset=(616,0,224)px不变。

| 操作 | 主面板外窗实际px | 主窗offset与输入归属 |
|---|---|---|
| 微移dx=2、dy=2 | 696×898 | (0,−448,0)px，同一主窗口 |
| 同坐标停住三次 | 始终696×898 | 主窗offset不变 |
| 放大dx=80、dy=50 | 774×946 | 主窗offset不变 |
| 缩小dx=−10、dy=−8 | 684×888 | 主窗offset不变 |
| 松手 | 保持684×888 | 主窗offset仍不变，不重新居中 |

每项等待真实目标外窗尺寸及硬件frame-commit，编辑器持续显示且草稿不变，原父窗高度不变；最终实际View图已检查，缩放线标直接位于白色主体右下角。两键顶边连续、下方扩展透明、空选区静默、触摸分离、尺寸复用、附属优先及独立窗聚焦同一用例继续通过。结束仅关闭自有窗口、恢复临时语言默认值，清理测试APK、远端/本地图片与冻结安装副本，保留脱敏日志。证据证明主体内输入和固定原点，不扩大为全部头显实鼠/射线光学手感、网络服务或性能验收。

## 翻译右上凸出区域顶边齐平

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Debug APK SHA-256为1a8e983a22b4012ddcf57100764697601f1295685ea946527fd706ed3de7a605，覆盖安装保留应用数据、rootfs和Linux home，真机专项前后base.apk摘要一致。Android Release不在本轮范围，G0～G6及应用审核状态不变。

按用户明确要求删除两键区域的10dp顶部偏移，将凸出区域顶边与主面板顶边对齐；同时把附属主体相接处的右上角改为平直，避免原主体圆角在顶边连接处留下凹口。外侧圆角、独立窗口原圆角、27dp透明扩展和侧栏8dp位置不变。

`:app:assembleDebug :app:assembleDebugAndroidTest checkModuleBoundaries`通过，TranslationPanel样式0错误/0警告。仅运行一个既有Android目标方法，参数`-e translationChecks routing`跳过已通过的缩放注入；一个自有源窗及其分离窗，4.938秒、OK(1 test)。同一个SDK根的顶部y=0、主体/按钮连接两侧均为白色，右侧窄条从y=112px（56dp）起逐像素透明；实际694×896px View图确认凸出区域与主体齐平且没有凹口。按钮坐标触摸分离、实际箭头原offset、空选区静默及窗口复用/聚焦继续通过，不重跑服务网络或缩放矩阵。

结束关闭本轮自有窗口、恢复临时语言默认值、移除测试APK、远端/本地图片及冻结APK副本；用户数据保留。证据为产品实际View像素与系统位置，头显最终光学/射线范围沿既有未证明项，不将其扩大为全部体验验收。

## 翻译主体扩展透明区与内嵌按键

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56及本地testing供给不变。最终冻结APK SHA-256为55d085e39a115fc405a8c37cb9237ec4c07fcca1f6616e7d986d77c10151626a，覆盖安装后与设备base.apk一致；保留应用数据、rootfs及Linux home，没有卸载主应用。Android Release不在范围内，G0～G6及应用审核状态不变。

用户要求删除无选区提示，并将右上两个按钮从独立Augment改为主翻译子窗的一部分。现已删除中英文提示资源和NO_SELECTION错误类型；划词没有有效内容时保留空输入，仍显示所选翻译目标，既不设置错误，也不发送翻译请求。主翻译Augment实际外宽为主体宽+27dp，默认347dp；320dp主体内容及边距不变，28×56dp两键区域与主体重叠1dp，距顶边10dp，按钮下方的右侧窄条完全透明。按钮不再创建独立SDK窗口，主Augment关闭玻璃及系统圆角，主体和按钮各自在同一透明画布绘制白色圆角，共用旋转与帧更新。

侧栏定位继续只用会话中的主体宽度及8dp间距，不包含27dp扩展；右下缩放图形仍位于主体边缘，固定透明输入面保持45×45px。硬件frame-commit目标改为包含27dp扩展的实际SDK尺寸，避免因尺寸不匹配等待超时。重新读取官方中文llms索引（声明OS6.1）及同版[Augment接口](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)，采用其公开Adaptive尺寸、关闭玻璃和cornerRadius参数，未引入私有输入区域API；目标固件结果如下。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :translation:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`，translation11项、窗口173项、app132项，共315项JVM无失败/跳过；TranslationPanel样式检查0错误/0警告。更新空选区静默回归和实际共享根、透明像素、箭头偏移检查，没有增加镜像实现的测试。

本轮只运行一次TranslationResizeDeviceTest.resizingCommitsEachSizeAndHoldingPointerCannotOscillate，5.312秒、OK(1 test)，用一个自有文件源窗及其分离得到的一个独立翻译窗；没有开闭循环或图形矩阵。

| 检查 | 最终Debug结果 |
|---|---|
| 共用窗口 | 输入框、关闭、分离三个标记返回同一个实际SDK根；初始外宽694px、主体640px，仅扩54px |
| 透明与接缝 | 初始图中按钮下方y≥132px、x在最右54px范围逐像素alpha=0，主体/按钮相接两侧均为白色；实际主窗684×880px图已检查，呈右上凸出两键、下方透明的轮廓 |
| 箭头位置 | WindowManager实际offset=(616,0,224)px，与原320dp主体+8dp经20°旋转的位置一致；不按347dp外宽计算，没有将箭头移远 |
| 缩放与帧提交 | 微移2/2px外窗696×900；固定坐标三次保持；放大80/50为774×996；缩小−10/−8为684×880。45×45px输入根尺寸及系统offset全程不变，真实硬件frame-commit及正文持续显示通过 |
| 按键与复用 | 从主体内按钮坐标触摸分离正常，独立窗不再带两键；重复Alt+2保留根/尺寸，附属优先、独立复用和遮挡后聚焦继续通过 |
| 空选区 | Alt+1清空旧内容但failure为null，界面不再出现无选区提示；语言和尺寸保留 |

结束仅关闭本轮自有窗口、恢复临时语言默认值，清理测试APK、远端与本地图片及冻结安装副本，保留脱敏日志。上述像素与系统位置证明主体合成及箭头间距，未替代头显最终光学/空间射线命中验收；最小化后唤回、长结果滚动和全部语言服务仍按既有未证明范围维护。

## 翻译快捷键复用、贴边按键与语言默认值

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1、客户端目录1.0.56、本地testing供给不变。首轮冻结APK SHA-256为fad8b40a1758061311426f3fa94ba650098472adb2d6d64b83a9c95283041eaf，覆盖安装保留应用数据、rootfs与Linux home。收尾时共享工程的另一次改动更新了构建产物及设备包，本轮保留该更新；最终设备base.apk与当前构建均为841798d38f12055663ab729e35a41a8994058279bd3033641e8ec6f1796057c6，补测前后摘要一致。Android Release不在范围内，G0～G6及应用审核状态不变。

用户指出重复快捷键会清空整份UI状态并重置尺寸，要求优先当前附属翻译、其次已有独立翻译、最后新附属翻译；独立窗被遮挡或缩小后需要显现。本轮把创建窗口与替换翻译内容分开：清空旧输入/图像/结果并取消旧任务，保持已开会话可见、尺寸和语言选择；独立窗显现复用原id/tag的正式restore路径，不产生新的WindowId或resize调用。划词读取后、框选完成后才请求聚焦，迟到图片核对实际会话归属。官方中文打开/关闭WindowContainer页面明确非空tag为复用/调回前台，当前语料OS6.1，版本与目标设备边界见[实现依据](translation.md#快捷键复用与语言默认值)。

缩放线标已直接绘制于主体右下角，原固定输入Augment保持透明，完全不画圆片；冻结位置/尺寸和硬件frame-commit逻辑沿用。关闭与分离改为一个28×56dp白底圆角贴边矩形，内部两个24dp按钮上下排列，关闭在上；距主体顶边10dp并重叠主体1dp，颜色与主体一致，独立窗口仍无额外关闭按钮。语言下拉与设置默认方向提供自动及20种语言，缺省两项自动（中英互译）；服务代码、DeepSeek目标及朗读voice随选择变化，未扩大中文/拉丁OCR能力。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :translation:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`；translation11项、窗口173项、app132项，共315项JVM无失败/跳过。新增用例覆盖尺寸/语言保留、选区先读后显现、旧任务取消、语言code/方向/DeepSeek指令、默认值兼容/原子保存失败。样式校验0错误、3条既有设置collectAsState生命周期建议，不引入Material控件。

真机范围为一个自有文件源窗和分离产生的一个独立翻译窗；三项串行专项均使用同一个目标Android测试方法，未运行图形矩阵或开关循环。首轮完整缩放与复用5.568秒、OK(1 test)；发现尚需实际转移焦点证据后，仅补聚焦路径4.871秒、OK(1 test)，通过`-e translationChecks routing`跳过已通过的缩放注入，不重复该范围。随后发现安装包被共享工作更新，仅在最终841798d3包补一次相同routing检查5.458秒、OK(1 test)且前后包摘要不变，没有覆盖安装回旧包；缩放微移数值证据来自首轮fad8b40a包，最终包的透明输入、贴边按键、尺寸保留及遮挡后聚焦均重新通过。

| 检查 | 最终Debug证据 |
|---|---|
| 固定输入与缩放 | 输入根45×45px、系统offset在DOWN→UP不变；微移2/2px为642×900，固定坐标三次停住保持同尺寸，放大80/50为720×996，缩小−10/−8为630×880；每项真实硬件frame-commit，输入和草稿持续显示 |
| 主体标记与贴边按键 | 主体630×880px实际View图右下可见线标，卡片左/上/右各16px；输入根整图alpha逐像素均为0；两键共享同一个56×112px根，实际按钮坐标触摸分离通过，独立窗无额外附属动作根 |
| 当前附属复用 | Alt+2清空旧草稿，原主面板根对象和630×880px尺寸保持；未重新挂载 |
| 独立窗复用与聚焦 | 分离保留草稿；主动将源窗调前并断言源窗有焦点、独立窗无焦点，再从源窗触发Alt+2，原独立Activity/DecorView/WindowId和尺寸保持，草稿清空且实际hasWindowFocus变true |
| 附属优先 | 独立窗已有草稿时，通过源窗工具栏真实业务回调建立自身附属翻译，Alt+2只清空该附属输入，独立草稿保持；此处不作为空间射线命中证据 |
| 划词复用 | 没有有效源选区时Alt+1清空原独立草稿并给出NO_SELECTION，尺寸/语言保持；有效选区填充及过期取消由本轮JVM和既有PRIMARY专项覆盖，本轮未重跑Linux选区 |
| 默认语言 | 临时保存ja→fr，新附属图实际显示日语/法语，分离及多次复用保持；finally恢复原默认。设置codec/失败不发布由JVM覆盖，未逐一点击所有语言菜单或联网验证所有语言 |

测试结束关闭仅本轮自有源窗和独立窗，恢复默认方向，卸载本轮测试APK并清理远端/本地图片、冻结APK与临时脚本；保留脱敏结果和几何日志。实际最小化后的唤回、原头显鼠标/射线及系统hover最终形状、贴边矩形空间接缝、所有语言网页服务/voice与完整设置交互仍待验；已证明被遮挡后的真实焦点恢复，不将其扩大为全部头显体验或网络服务通过。

## 翻译面板缩放反馈与紧凑控件修正

2026-10-31，沿用PICO Swan、Android16/API36、PICO OS6.2.0、SDK BOM6.1.9、客户端目录1.0.56及本地testing。最终Android Debug APK SHA-256为7add493a198d8ca5f15370ba85e25db8412aea0df46bd2bf8a21aa082e1b139f，已与设备base.apk一致性核对，覆盖安装保留应用数据、rootfs及Linux home；没有卸载主应用。Android Release不在本轮范围，G0～G6及应用审核状态不变。

用户报告微移或长按时缩放抽搐，要求恢复左右语言按钮各自高亮、消除过大的右边距、缩小并贴近附属按钮、独立窗去掉额外关闭。代码检查定位到旧输入换算读入正在变化的主面板root.height：事件与布局不同步时，固定坐标可导致H_next=C−H_current的两点回跳。此前合成输入每次按最新布局修正坐标，未覆盖该不同步条件；本轮没有用户原始射线事件的逐帧记录，不能认定这是唯一可能原因。确定性反馈项、数值例子和Android官方坐标契约见[实现分析](translation.md#缩放抽搐的原因与修复)。

修复将22.4dp圆形拖柄放入独立Augment。DOWN冻结该输入窗相对源窗的位置和真实尺寸，MOVE只用固定局部坐标计算主面板目标，UP/CANCEL后才跟随新右下角；尺寸合并与硬件frame-commit保留，面板内容持续显示，没有加入拖动期间隐藏UI的降级。独立窗口的尺寸边界通过正式WindowContainerScope.windowConstraints下发，与300～900dp宽/240～1200dp高的内容限制及透明frame一致，删除额外Compose sizeIn层。

样式同步改为：附属关闭/分离24×24dp、距顶边2dp、白底深色图标，关闭系统玻璃；独立窗口不再挂载额外关闭按钮，保留系统窗口关闭和Back/Escape。语言栏左右各自使用独立圆角hover，输入整卡仍按原生组高亮；内容左/上/右统一10个内容dp，滚动条只覆盖既有右侧留白，不额外占一列。

通过`:app:assembleDebug :app:assembleDebugAndroidTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`，窗口171项/app131项JVM全部通过；样式检查0错误/0警告。只执行一个目标Android用例TranslationResizeDeviceTest.resizingCommitsEachSizeAndHoldingPointerCannotOscillate，4.177秒、OK(1 test)、无跳过；没有附加开关循环或图形矩阵。自有file-manager源窗通过已注册Host入口打开，Alt+2呼出后以实际Mouse MotionEvent投递固定拖柄，分离再产生一个独立翻译窗；结束清理全部自有源窗/附属窗/独立窗和测试APK，没有关闭用户窗口。

| 操作 | 主面板实际尺寸px | 拖柄实际尺寸/系统位置 |
|---|---|---|
| 起点 | 640×896 | 45×45，记录初始WindowManager offset |
| 微移dx=2、dy=2px | 642×900 | 45×45，offset与起点完全相同 |
| 同坐标停住再投递3次 | 四次观测均为642×900 | 45×45，offset每次相同 |
| 放大dx=80、dy=50px | 720×996 | 45×45，offset相同 |
| 缩小dx=−10、dy=−8px | 630×880 | 45×45，offset相同；UP后才解除冻结 |

每项等待实际尺寸并取得真实硬件frame-commit，父窗高度不变，编辑器一直isShown且草稿一致；实际主面板View图已检查，630×880px抓图中卡片左/上/右白边均为16px。两枚附属按钮实际宽48px，新分离按钮触摸正常；独立窗口没有关闭/分离/拖柄附属根，保留原草稿，Escape正常关闭。当前证据证明移除了代码尺寸自反馈且真机注入的微移、停住和双向缩放稳定；原头显实鼠/射线的全过程、原生hover最终形状、外部按键光学配色及大段结果下的滚动体验仍待用户复验，不扩大为全部抖动或性能问题已解决。临时图片、设备缓存、冻结安装副本和测试脚本均已清理，保留脱敏构建/测试结果。

## 紧凑翻译面板、外置按钮与独立窗口

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9，Android Debug versionName=1.0/versionCode=1，客户端目录1.0.56及本地testing供给未变。最终冻结APK SHA-256为c90a15eb21cb3075b3ab758df4244fe1dae8aaa45cb176f48cdde1846347938f，已与设备base.apk核对一致；覆盖安装保留应用数据、rootfs和Linux home，没有卸载或换签。Android Release不在本轮范围，G0～G6及其它应用审核状态不变。

用户报告滚动条侵入卡片且太短、输入/语言/拖柄高亮形状不协调、侧栏翻译按钮再次点击不能关闭，并要求默认缩小、服务默认折叠、右上外置关闭与分离。现将默认面板改为320dp宽/源窗80%高，内容尺寸、字体和图标同步缩至原80%；三服务首次均折叠，实际提交后展开结果。滚动条独占右侧20个内容dp的留白，使用原生scrollingMarkSize至少72个内容dp且随视口加长；输入整卡及语言栏用原生Trigger/Responder统一圆角高亮，服务标题先裁圆角，拖柄hover/命中同为22.4dp圆形。侧栏翻译按钮明确开/关切换，Alt+2仍执行输入翻译。实现与版本化官方接口见[翻译设计](translation.md#紧凑布局外部按钮与分离)。

关闭与分离各为32×32dp的独立SDK Augment，位于面板右上方，不占内容区；分离通过新的translation Planar容器/TranslationActivity及HOST_TRANSLATION身份接管同一ViewModelStore。输入、图像、已得结果及进行中请求不经Bundle复制或重发；源窗关闭不会释放独立会话。成功打开后解除源Activity引用，失败同步迁回，独立窗关闭清理会话；旧源Activity退役不能释放新端点。窗口管理支持该来源，未新增应用中心卡片或Guest会话。

主机通过`:app:assembleDebug :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`：窗口171项、app131项，共302项JVM，无失败/跳过；样式检查0错误/0警告。新增用例覆盖工具栏开/关、初始320dp/默认折叠、整store转移保留进行中请求、关闭源窗隔离、旧端点释放拒绝及独立会话取消。

真机范围限定为一个文件源窗及分离产生的一个独立翻译窗，附属翻译和两枚按键为必要SDK小窗。首次专项在工具栏第二次悬停时，合成Move被Compose归为Enter，命中既有“缩窗后必须新移动”门控，检查在分离前停止并清理；未改产品门控，按真实新移动补齐注入后只补一次针对性验证。最终经应用中心正常打开文件管理器，逐项得到：

| 检查 | 最终Debug结果 |
|---|---|
| 初始尺寸与折叠 | 源窗1200×1120px，附属翻译640×896px，对应320×448dp；三服务expanded为空，实际View图显示三条收起标题 |
| 右上独立按键 | 两个64×64px独立窗口，系统材质为1、20°/Y负轴，顶部offset.y=−464px；内容面板材质为0、20°/左缘，侧栏offset=(616,0,224)px |
| 侧栏开/关 | 实际按钮坐标触摸第一次打开，真实新移动重新进入后第二次点击关闭，visible/attached均false；随后用Alt+2打开供分离 |
| 分离保留内容 | 输入固定19字符测试草稿，不发网络请求；实际分离按钮触摸后，源窗附属面板退役，独立窗沿用原草稿与折叠状态 |
| 独立存活与输入 | 独立主窗688×944px，含24px透明边框，内容320×448dp；关闭源窗后独立编辑器仍可接收23字符固定草稿 |
| 独立关闭 | 实际外置关闭按钮触摸后Activity退役、独立记录移除；本轮全部源窗/附属窗均清理，无用户窗口关闭 |

已检查紧凑附属面板及独立窗口的实际View画面，临时图片与设备抓图缓存已清理。该范围没有重新验证三家网络、OCR或朗读，也没有在此次专项证明溢出内容下滚动条的实际滑块、原生系统高亮或最终光学合成；滚动条右侧布局/长度与高亮组/圆角已按官方接口实现，最终头显协调感、真实射线拖柄和连续缩放仍待验，不能由普通View抓图推导通过。

## 翻译面板折角与侧栏跟随

2026-10-31，PICO Swan、Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9；实际Android Debug versionName=1.0/versionCode=1，客户端目录仍为1.0.56、本地testing供给未变。最终APK SHA-256为702bb393185769adb2ecf2f95d4f6d99f3264133a2f62580dba41dfbb236eb73，已与设备base.apk核对一致。覆盖安装保留应用数据、rootfs、Linux home和Key，没有换签或卸载；Android Release不在本轮范围，既有G0～G6状态不变。

翻译Augment通过公开rotation3D绕左边缘向使用者折入20°；侧栏从同一源Activity的可见性和实时宽度计算X/Z偏移并采用相同朝向。用户报告初版仍复用原窗口12dp内嵌距离、箭头被不透明面板遮挡，现改为沿面板右缘向外8dp；关闭翻译后恢复原窗口−12dp/0深度。侧栏新增翻译工具，复用Alt+2的TranslationAction.INPUT，打开时高亮；总开关关闭时隐藏入口，点击继续检查总开关及快捷键录入隔离。Host窗口点击时才创建原有控制器，不要求先按快捷键；最多四项工具共用原生hover与点击就绪门控。实现及固定版本的官方接口、图标许可见[翻译设计](translation.md)。

最终通过`:app:assembleDebug :spatial-window-host:testDebugUnitTest checkModuleBoundaries`，168项窗口JVM全部通过，样式检查0错误/0警告；几何用例覆盖20°方向、右侧8dp间距、关闭复位、增宽后的空间距离及四项工具尺寸。本次动态验证使用三个串行自有源窗：初版折角一次；新增按钮首次检查发现Host控制器延迟创建、入口缺失，在呼出前停止并修复；最终版本一次针对性复验。未做反复开关或其它图形矩阵，全部自有源窗及附属窗均已清理，未关闭用户窗口。

最终复验经正常应用中心StoreController打开一个内置文件窗口，以实际侧栏hover/就绪和按钮坐标投递Android触摸，翻译面板从隐藏变为已附着；工具active从false变为true。只增宽一次、Escape关闭一次，再关闭源窗；关闭后active=false。`dumpsys window windows`读取系统已提交的SpaceWindowAttributes，density=2时得到：

| 状态 | 翻译实际尺寸px | 翻译旋转 | 侧栏系统offset px与旋转 |
|---|---|---|---|
| 点击翻译工具打开 | 800×1120 | angle=20、rotAxis=(0,−1,0)、rotPivot=(0,0.5) | (767,0,279)，同为20°/左边缘 |
| 拖柄增宽后 | 916×1252 | 仍为20°/左边缘 | (876,0,319)，仍为20°/左边缘 |
| Escape关闭后 | 已退役 | 无 | (−24,0,0)，0° |

源窗保持1200×1120；翻译状态从400dp宽变为458×626dp，侧栏箭头真实48×80px窗口跟随。初版实际View画面已检查白底/卡片、品牌图标及拖柄，临时图片与设备抓图缓存已删除；最终侧栏PixelCopy未取得有效图片，不补记图标像素或最终光学验证。系统属性和Android注入不能替代Shared Space最终光学合成：8dp是否彻底消除头显遮挡、20°舒适度、真实射线命中/拖动、连续放大/缩小/停指仍待用户确认。不从一次增宽推导原连续缩放故障已解决，完整翻译网络、总开关动态交互和其它Host窗口仍未重验。

## 翻译面板样式与缩放修订

2026-10-31，沿用Android16/API36、PICO OS6.2.0、Spatial SDK BOM6.1.9及1.0.56 Debug。按用户Pot参考图重做白底/浅灰圆角输入与结果卡片，删除面板键盘入口和翻译按钮；输入Enter提交、Ctrl+Enter换行，服务标题仅品牌图标与名称，可收为单行，输入和输出左下角均为朗读/复制图标。首页及全部管理页撤除翻译挂载和快捷键，仅内容窗口支持；设置保留普通Key标签、标准TextField与校验按钮，成功验证后显示首四位/八星号/末四位，不提供长说明、常驻未配置提示或移除按钮。

已取得的设备证据：一个自有内置文件窗口内，实际EditText的Enter取得DeepSeek和Bing译文；Ctrl+Enter令长度11→12、实际行数1→2且不发翻译请求。Google仍为当前网络NETWORK。Bing网页语音返回MP3并进入MediaPlayer真实playing状态，再次停止后active/playing均false，未证明头显听感。Alt+3真实框选识出16个中英字符，含图片、ocrOnly=true、expanded和results均为空；真实点击Bing栏仅该服务展开/返回，DS与Google没有结果，点击收起正常。服务卡片及输入/朗读/复制图标实图已检查。

Key专项两项Android测试真实执行、非跳过：原有加密文件逐字节保留，既有Key脱敏回填与离开/重入一致；固定无效测试Key被拒绝且不替换原Key。首页Alt+2不再打开附属编辑器的专项通过。上述结果来自终版输入回调改动之前的Debug，相关业务代码保持；不能据此声称终版全部设备验证通过。

缩放诊断发现Compose拖拽在首次窗口重排后不再消费后续MOVE。DirectDecor原生端点原型曾取得800×1120→820×1160→860×1200→900×1240→860×1200的连续实际尺寸，停住三次MOVE保持900×1240、父窗尺寸不变；但它的退出用例触发SDK getParentDepthMeasureSpec的AttachInfo异常。AndroidView原型仍有重排中断/尺寸反馈，均未作为交付验证通过。终版改为公开AndroidX DialogWindowProvider的所属Window.Callback，只接管本面板右下角开始的完整触摸流；没有新增DecorView子View，退役/根脱离时精确恢复仍属于自己的委托。锚点为CenterLeft/(1,0.5,0)，固定父窗中心坐标按两倍垂直位移改变高度，合并目标并等待实际尺寸硬件frame-commit。

此前样式修订因用户指出反复呼出/关闭干扰使用而停止动态用例，307项JVM及Debug构建通过；当前Window.Callback实现已随上节折角修订部署，并取得一次实际增宽证据，连续放大/缩小/停指、居中光学效果、面板/父窗关闭及完整设置操作仍未闭合。不能把局部增宽写成连续缩放已修复。测试APK与旧临时图片、冻结安装副本已清理，未触碰用户参考图；旧安装期间一次流式传输超时后，非流式覆盖成功，应用数据和原Key保留。Android Release不在本轮范围，既有G0～G6及其它应用审核状态不变。

## 内置翻译与可调整的右侧附属面板

2026-10-30，目标固件ro.build.display.id=6.2.0、Android16/API36、arm64，SDK BOM6.1.9、客户端1.0.56 Debug，本地testing供给不变。新增translation模块及源窗附属Augment，设计、服务来源、模型许可及边界见[内置翻译](translation.md)。常规回归不附加开窗矩阵；先用一个自有内置文件窗口，修正首次高度计算后关闭并复建同一场景一次，再串行使用一个独立foot终端验证PRIMARY。只显式清理本轮自有窗口，安装保留rootfs、Linux home与设置；结束时Linux窗口计数0，测试夹具、临时图片及Android测试APK已清理。

构建通过完整scripts/build-linux.sh --skip-bootstrap、模块边界与38项JNI导出断言；最终相关JVM为app131、窗口161、translation5项全部通过，其中新增11项覆盖语言方向、分段响应、Bing会话解析、独立服务失败、旧响应隔离、关闭/禁用、快捷键往返/冲突及旧截图绑定优先。生产PRIMARY读取的3项真实管道测试覆盖分段UTF-8/EOF、非法编码/64KiB上限及1.5秒超时。样式检查0错误、3项collectAsState生命周期建议（含原共享文件面板），没有替换PicoTheme原生ColorScheme。

最终翻译窗口代码真机证据：通过正常应用中心打开内置文件管理器，Alt+2按键链显示独立SDK附属根；父根1200×1120像素，初始翻译根800×1120，首次高度包含父窗透明frame。真实右下角触摸拖拽使偏好452.343×587.343dp、实际附属根905×1175像素，父窗不变。初版按截图内容区计算得到1072像素，已修正并以1120像素复验，不沿用初版高度证据。像素画面已确认输入、自动检测↔自动检测、三服务顺序、复制入口和右下拖柄，头显右侧贴合与层距仍待目视。

固定中英测试文字经真实EditText及Ctrl+Enter提交，Bing英文→中文、中文→英文实际返回且像素可见；未配置DeepSeek显示KEY_REQUIRED。Google主机POST成功，但目标设备当前网络请求最终为NETWORK，独立显示连接失败且不影响Bing；每个请求总时限35秒，未改变设备网络或配置代理，不推断具体网络阻断原因。

Alt+3/Alt+4经生产WindowScreenshot的PixelCopy与拖拽选区处理，在同一源窗的临时中英文字夹具上分别完成识字、识字后翻译。两个入口均显示选区图片，实际识别出16个字符，包含预期中英文字；仅识字模式ocrOnly=true、服务结果集合为空；截图翻译模式ocrOnly=false并取得Bing结果，DeepSeek缺Key及Google网络错误独立保留。关闭面板后visible=false、image=null、结果清空，随后移除源窗夹具。

PRIMARY验证使用正常GuestAppLauncher.launchApp的结构化argv启动foot --hold和固定printf内容，不经shell或诊断GPU路径；真实Surface画面确认后，拖选11字符并经Alt+1读取到对应当前窗口选区，Bing返回成功。新增zwp_primary_selection_device_manager_v1只在用户显式调用时读取文本，不模拟复制键或写剪贴板。foot在随后点击空白处仍保留该PRIMARY声明，不能把点击空白当作选区已清除的证据；只承诺按应用实际声明的PRIMARY读取，不根据画面猜测。其它应用是否提供PRIMARY及密码字段保护的实际交互范围未覆盖。

DeepSeek凭据的Android专项以临时非真实Key验证AndroidKeyStore AES/GCM、磁盘文件不含明文、跨实例可读和精确删除，1项通过；已有Key会跳过并保留，测试不发送网络请求。另1项Android专项从正常启动的管理Activity真实Window.Callback派发Alt+2，确认附属编辑器实际出现、根高度与父窗一致，并以Esc精确移除；没有通过产品截图捕获管理页面。两个Android用例分别通过，临时测试APK随后卸载。设置页实图确认翻译位于截图下方及四项默认Alt绑定。未提供真实Key，不证明DeepSeek账户鉴权、余额或真实译文。设置迁移只在内存避让既有截图快捷键，加载不写盘；实体快捷键录入、实际Key录入、媒体/贴图窗口完整交互及头显验收仍开放。Android Release不在本轮范围。


## 首页最近文件固定宽度卡片

2026-10-29，按用户最终要求将首页最近文件改为固定500dp宽卡片，窗口缩放不改变宽度。默认主面板880dp，扣除左右各24dp及滚动条末端12dp后内容宽820dp，3/5为492dp，取整数500dp。卡片使用ManagementSurface背景、ManagementOutline的1dp细边框、10dp圆角和12dp横向/10dp纵向内边距；clickable与该卡片共用同一尺寸和裁切边界，右侧剩余空白不接入打开操作。

文件名单行使用TextOverflow.MiddleEllipsis，保留首尾；目录及时间仍为末尾省略，不截断真实guestPath，不改变既有GIO默认应用打开流程。依据[Android官方TextOverflow合同](https://developer.android.com/reference/kotlin/androidx/compose/ui/text/style/TextOverflow)，中间省略在Android只支持单行或maxLines=1，当前实现显式使用maxLines=1；复用现有Compose依赖，无新增包。当前实际条目均能在500dp内显示，本轮未构造超长个人文件名或改写XBEL，因此中间省略的实现检查与实际超长文件头显观感分别记录。

Debug构建、124项app JVM测试及模块边界通过，同签覆盖安装保留应用数据、rootfs与home。复用主面板正常首页，仅查看当前文件卡片，没有点击文件、打开私人文件或新增Linux/媒体测试窗口，完整矩阵0次。目标设备Spatial density2.0，实际PixelCopy在默认1760×1200px、最小1560×960px和最大3840×2160px下，卡片左右边界均为x=48～1048px，含边框宽1000px，即500dp；三种尺寸背景和边界均已目视。默认尺寸下在首张卡片外x=1300、y=655点击一次，前后PNG字节一致、Linux窗口集合不变、无新增Linux窗口。随后保留首页并恢复默认880×600dp。

本次实际采样设备APK SHA-256为0ab137ac6c42386ba09d4aee588a44ede440df0953f7d9c9415b76fe014f4f2e；收尾本地标准输出APK摘要为e366da6f247f7a948e753154967375cdd968b43829f24f4afb5e271c47877f44，二者不一致，未将后者计为本轮已验证产物或为追平摘要再次覆盖设备。尺寸JSON、卡片外点击布尔结果及构建记录保留在忽略目录tmp/recent-file-cards；包含文件名的临时首页截图与设备截图缓存已精确清理，未保留文件正文或改写最近记录。G0～G6、其它应用审核及引导验收保持原范围，Android Release未构建、安装或验证。

## 主面板尺寸边界与搜索控件右对齐

2026-10-29，用户报告放大主面板后搜索框随剩余空间无限拉长，并要求搜索及“已安装”整体靠右、最窄两列与最宽五列应用。原布局给搜索容器weight(1f)，筛选紧跟标题；现将weight留白移到标题之后，筛选、固定240dp搜索框及刷新保持原顺序并靠右，搜索不随窗口拉伸。

计算沿用现有等宽瀑布流：卡片最大360dp、列间距16dp、管理页左右各24dp及滚动条末端12dp，n列最大窗口宽为48＋12＋360n＋16(n－1)。两列上界796dp、五列上界1924dp，向内取整为最小780dp与最大1920dp，对应卡片352dp与359.2dp；默认880dp为三列。高度取480～1080dp，默认880×600dp保持。边界集中于WindowContainerSpecs，主容器ContentSize与DefaultWindowContainer根节点windowConstraints共同约束实际窗口，不影响普通Linux首窗或非主面板窗口。

本会话无可用PICO专项skill；通过HTTPS读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[声明WindowContainer](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)，核对当前BOM6.1.9：windowConstraints是容器scope成员扩展，ContentMinSize仅采纳最小值，ContentSize才同时采纳最大值。实现使用公开scope接口，没有增加低层边界重试或独立窗口管理器。

Debug构建、模块边界及236项JVM检查通过（app124、spatial-window-host112，零失败/错误/跳过），同签覆盖安装未清应用数据、rootfs或home。真机PICO OS6.2.0、Android16/API36、Spatial density2.0：默认1760×1200px三列、最小1560×960px两列、最大3840×2160px五列的实际PixelCopy均已查看，筛选与固定搜索框靠右。最大窗请求4200×2400px后仍为3840×2160px；在同一新主面板Activity中，最小窗请求1400×800px后仍为1560×960px，证明上下界生效。中间曾被并行切页/缩放和主面板重建打断的采样未当作最小窗证据，仅补齐受影响检查，没有要求用户停止使用头显。

检查仅复用主面板，经既有Debug management_tap/capture及新增shell限定management_resize调用同一PICO尺寸API，没有新建Linux或媒体测试窗口，没有运行完整窗口/GPU矩阵。结束恢复默认880×600dp并显示应用中心；设备与本地APK SHA-256均为6b4e160e9dc232fd1996af2b2b0099ff7034afdf3b3d19742f67f305257ae03b。设备截图缓存精确清理，忽略目录保留脱敏尺寸JSON、实际PNG和构建记录；头显拖动手感与光学观感仍由用户确认，G0～G6及其它应用审核状态不变，本轮不含Android Release。

## 应用中心已安装筛选与默认上锁开关

2026-10-29，应用中心标题栏在搜索框左侧增加标准PICO Switch“已安装”，在分类和搜索之后按StoreItemSnapshot.installed过滤，不按可启动性、包名或来源推断安装状态。StoreController仅用Application内存StateFlow保存，切页及Activity重建保留，新Application默认false，不进入SettingsRepository或SavedState。设置→输入→防误触的“默认上锁”从选中按钮改为与“防误触模式”相同的文字加Switch行，仍通过原Repository保存。

本会话未提供PICO专项skill，已读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[Switch API](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_switch.md)，复用BOM6.1.9的checked/onCheckedChange/enabled合同。Debug assemble、122项app JVM测试和模块边界通过；并发构建期间曾出现DEX转换目录删除失败，旧安装产物另有SpatialWindowHost类缺失启动崩溃，最终产物已核验该类定义并实际正常启动，保留数据覆盖安装且未清rootfs/home。

真机1760×1200px管理主窗实图确认开关位于搜索左侧：关闭时包含未安装的LibreOffice三入口，开启后这些卡片隐藏，已安装的Thunar、Firefox、Evince等保留；切到首页再返回仍为开启且保持筛选。设置输入页实际显示两个同款Switch，点击“默认上锁”后Repository返回true，再点恢复原false，防误触原true保持；没有更改键盘模式、滚动速度或候选设置。检查使用既有Debug management_capture/tap/swipe与hand_protection_settings入口，截图后精确清理设备缓存，不新开Linux应用，不运行完整矩阵。最终本地与设备APK SHA-256均为`2997175ebb550aa00efca264ae6011aee5b215d4318396bb76e737066260162b`，clientVersion为1.0.51；测试结束恢复“已安装”为关闭。

当前还有两个运行窗口，按窗口保护约定未强制关闭或重启应用；新进程恢复未选中和Activity重建保留仅完成实现检查，未作本轮真机复验，头显观感仍待用户确认。G0～G6整体状态不变，Android Release不在本轮范围；有效供给仍为既有Debug本地testing配置。本次经用户明确授权暂缓环境迁移，不删除迁移文档或修改工具链配置。

## 第三方应用打开浏览器的统一环境入口

2026-10-29，用户报告微信公众号文章选择系统默认浏览器后Firefox标签崩溃，并质疑新应用反复绕过既有修复。首次只读检查保留原微信、文章、Firefox及Zotero窗口：Firefox主进程的父进程确为`xdg-open`，再上层为微信文章辅助程序；实际调用为`/usr/sbin/xdg-open`，不能仅靠PATH前置的新包装入口覆盖。微信、Firefox和Zotero都已继承同一个会话总线地址，本次不是此前缺少共同D-Bus的浏览器复用故障。

当前Firefox157.0.1-4主进程没有五项有效MOZ_DISABLE配置，却有五个变量名带开头双引号、值带结尾双引号的错误环境项。APK生成的标准desktop将环境放在带引号的`env`参数中，GIO按Desktop Entry规范解析时正常；设备xdg-utils1.2.1-2的generic分支却用shell空白切分Exec，不去除这些引号，导致同一desktop在该路径失效。已有公共desktop覆盖因此不等于所有调用方都实际获得了适配；首页GIO修复仅覆盖首页，Codex默认浏览器选择与Zotero会话总线修复各自处理了其它机制，不能继承为本问题通过。

修复位于共享DesktopIntegration的目标程序环境入口：将清单拥有的环境移到版本绑定的可执行启动器，所有主Exec和Action只引用该启动器并保留原argv及占位符；既有GIO和绝对路径xdg-open均消费同一目标配置，不按来源应用名称加例外，不改变用户默认浏览器、Firefox资料、包载荷或保护范围。空调用返回64，不输出环境；真实子程序失败原样返回，参数不交给eval，环境中的空格、单双引号、反斜杠、百分号、美元及反引号保持字面值。包卸载、版本不匹配或清单移除时撤销自身desktop及启动器，拒绝链接重定向和非托管同名文件。该合同覆盖标准desktop启动，不能将同UID程序直接执行其它绝对二进制声称为已强制拦截。

依据[Desktop Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)，实现应在传参前撤销引号；设备原`xdg-open`的SHA-256为7d759d54f0d4ce1beeb34ee62c587985b5042374e8de237b0dcb8cd47aa698cf，实际generic分支与该行为存在差异。本轮直接读取设备已安装脚本核对版本，不把在线主干行为代替目标版本；[xdg-open手册](https://man.archlinux.org/man/xdg-open.1.en)亦明确调用结果依赖底层打开器，[GIO启动文档](https://docs.gtk.org/gio/method.AppInfo.launch_uris.html)说明启动回执不能证明被启动程序持续正常运行。

主机78项rootfs测试与模块边界通过，其中9项DesktopIntegration测试覆盖主入口/Action、generic真实exec、字面值、真实失败、空调用、过期撤销及重定向/冲突拒绝。Debug构建成功，APK SHA-256为8cc97d2fdd1317ae23c1ec2b13c141e3386d886c929d658fe3b31067de59bf15，使用当前客户端1.0.51及既有testing供给同签覆盖，dataReset=false；设备APK摘要一致，rootfs/home目录身份与用户mimeapps.list摘要保持。

最终Debug在现有单PRoot中以普通uid1000做一次无窗对照，隔离的临时XDG目录使用同一个固定探针URI与替身目标程序，不写HOME关联、不打开浏览器、不读取文章/聊天或登录链接。原带引号env的desktop经设备`/usr/sbin/xdg-open`得到0项有效及5项畸形环境；新desktop引用实际产品Firefox启动器，经同一xdg-open及GIO分别得到5项有效、0项畸形，URI逐字一致，两侧opener均返回0。这同时证明旧回执0不能代表目标环境正确。

正常应用中心入口重新打开微信；通过原绝对`/usr/sbin/xdg-open`打开公开普通网页补充真实程序检查，只创建一个自有Firefox窗口。实际主进程及子进程五项有效配置齐全、畸形项为0，继承共同会话总线；PixelCopy的2151×1286实际画面显示完整Example Domain网页，非Tab crash reporter，保留既有内部沙箱降级提示，没有增加或隐藏保护选项。图像SHA-256为a8a7a5e8c6b66d947afd259e512534f3f43833b5af1dc83bd3d28b1698a0bed1；公开页在原profile中恢复了已有同站标签，未清除浏览器状态。已请求用户在微信文章中执行原菜单操作，本轮尚未收到该操作结果，不能将公开网页通过写成公众号原故障已解决；两条应用问题均为待验证。

本轮Guest临时XDG目录、替身脚本及主机提取的desktop/xdg脚本已清理，原用户终端和微信保留，未运行完整矩阵、媒体、Cloudflare登录或应用审核。Android Release及G0～G6不在本轮范围；后续只需原文章菜单一次复验，不重复泛用矩阵。

### 调用方旧修复审计与切换默认浏览器回归

2026-10-29，用户要求核对Codex、Zotero此前的浏览器修复是否仍有调用方特判，并验证切换浏览器不重新丢失公共合同。核对两款当前配方、版本锁、共享封装器、rootfs及runtime代码：Codex修订3、Zotero修订1均无浏览器调用源码补丁，没有BROWSER覆盖、按调用方选择Firefox/Chromium或调用方专用xdg-open包装；共享运行代码中的相关名称仅出现在应用图标映射。Codex当时修正的是用户的标准默认关联，并未写进配方形成Chromium强制策略；Zotero的重复调用问题由普通GUI与终端统一共享会话总线处理，旧GTK私有总线已从产品wrapper移除。AppCenterServer协作说明中仍写“独立D-Bus会话”的失效文字已同步为共享会话。

Firefox的既定内部沙箱配置、Chromium的Wayland/ANGLE及既定内部沙箱参数分别属于目标浏览器自身的运行合同，不是Codex、Zotero或微信的打开浏览器特判；本轮不扩大或删除已验证的目标程序运行条件。WebBrowser安装初始化使用同一公共脚本，只补缺并保留有效选择与专用协议；DesktopIntegration也不按浏览器名称选择，消费相同清单中的环境和目标身份。

本轮预算为Debug原安装版本上的Firefox、Chromium各一次冷启动及同窗第二次链接转交，完整矩阵零次，两款串行且最多一个浏览器测试窗口。临时修改普通用户三项标准默认关联，测试后按原字节、权限与SHA精确恢复；不清profile，不提交账号、不测试人机挑战，不触碰其它专用协议。首次夹具将同时出现的其它专项testprobe误计为额外浏览器窗口而停止，默认关联已恢复；这是检查范围错误，不是浏览器失败。修正为按真实浏览器身份筛选后，复用已创建的同一Firefox窗口继续，不重跑冷启动、不操作其它专项窗口。

当前默认HTTP/HTTPS/HTML均为firefox.desktop；真实uid1000无BROWSER覆盖，已接入共享会话总线。设备Codex主ELF、Zotero主ELF及启动脚本、原xdg-open逐项SHA与固定输入一致，未发现任何调用方专用本地命令包装。Firefox经原绝对xdg-open冷启动及第二次转交保持相同窗口/peer，真实2151×1286画面为公开网页，正常关闭。Chromium三项默认切换与xdg解析均正确，第二次调用返回0并保持同一窗口/peer；1712×963截图却全部RGBA=0，不能通过实际网页Gate。该截图SHA-256为c24b5bbbb72b565adc7c514ebf5441269bc78154a54514708e5e6ab4ef784767。正常关闭测试窗并按原字节、权限、SHA恢复默认关联，Guest临时目录已删除。

时序核对见Chromium主窗映射约1.6秒后出现gcr-prompter，主窗在提示窗取得焦点时转tier0、sighted=false，随后没有新的frame_presented；未取得崩溃或配置引号失效证据，不能将全透明直接归为同一浏览器启动故障，也不能仅凭进程名确定密钥环提示的具体操作。本轮据此仅追加一次正常应用中心Chromium启动，最多主窗和其必需提示窗两个，查看提示后停止，不追加参数、不关闭密钥存储保护、不输入或记录口令；该对照用于区分来源路径和目标应用交互条件。

正常应用中心入口同样出现“Choose password for new keyring”，要求用户为Default Keyring创建并确认密码；两输入框当时均为空，提示窗879×360，已查看后删除图片。该对照证实当前Chromium画面检查还需完成普通密钥环初始化，并非只有跨应用路径才失败。已请用户在头显自行设置，密码不得发给Agent；不自动设空密码、不改password-store、不取消保护或另建无资料profile作为修复。主窗及提示窗临时保留供用户完成初始化，原默认Firefox已恢复，后续只在同一窗口确认实页，不继续开窗。当前记录为路由与同实例转交通过、Chromium实页待验，Codex/Zotero原登录按钮及账号认证均未在本轮复验。

本轮设备APK SHA-256为752263f77d3207c30ccbdd5c13b153731ffe05c4275ddbd5b6882eda8199988b，当前客户端1.0.51、Firefox157.0.1-4及Chromium153.0.8010.36-7，未构建、换装或清数据。已删除Guest夹具与临时默认关联备份；应用中心正常入口不依赖本轮临时配置。源代码审计没有发现可删除的调用方浏览器分支，因此本轮没有为声称“清理”而撤回共同会话总线、公共XDG入口或目标浏览器必要运行条件；只清理失效的私有总线说明，并把既有问题记录修正为当前公共责任。Android Release、G0～G6及应用审核结论不变。

## 应用中心本地服务与设备连接恢复

2026-10-29，用户从应用中心安装微信时提示未连接服务器。首次检查目录与HTTPS文件服务均未就绪，两份PID记录对应进程均不存在，目标设备已连接但ADB reverse列表为空。当前Debug使用开发机本地供给，APK编译清单可离线显示，不能据此判断安装服务在线；本轮先恢复既有服务和端口映射，不修改应用、信任或签名，不清数据、不换装APK。

诊断与验证预算为一次前置状态检查、恢复后一次微信安装路径检查，完整矩阵零次，最多复用一个管理窗口、不新开Linux应用窗口；原故障通过或出现新的确定性错误即停止同配置重试。目标设备固件6.2.0，现有Debug客户端清单1.0.51，供给为`pdf-readers-20261028-r1`，微信4.1.13.26-2；客户端开始检查为未安装。

恢复执行`python3 AppCenterServer/scripts/service.py start`及`python3 AppCenterServer/scripts/device.py`，后者按既有配置恢复Windows回环透传与双端口reverse，不改防火墙、TLS、目录或包签名。目录服务很快就绪，文件服务需逐个校验84个保留合集、合计约51.1GiB，超过启动脚本45次轮询的等待窗口；脚本报未就绪时，文件进程仍正常计算SHA-256，未重复启动或绕过校验，随后两项health均返回`ready=true`。首次PID记录不能证明进程何时或为何退出，不能把WSL重启写成本轮已查明原因；开发机环境重启和USB/ADB断开均需分别恢复服务或映射。

通过现有Debug的`app_center_install`调用相同StoreController安装路径，仅提交一次微信安装请求。目录服务记录一次安装链接请求，HTTPS服务发送785515412字节，与签名清单的微信完整合集大小一致；客户端最终返回`phase=Completed`、`appInstalled=true`、`error=null`及`catalogError=null`，原安装连接失败已复验解决。探针结果文件已精确删除，服务与设备连接保留供用户使用；rootfs、home及既有应用数据未清除，未打开微信或读取聊天内容，微信其它功能与管理员审核不因本轮安装通过而完成。Android Release不在本轮范围，既有G0～G6不变；恢复入口见[应用中心指南](../guides/APP-CENTER.md#检查与维护)。

## 普通用户HOME与账户数据库统一

2026-10-29，P6-032；用户报告普通用户显示为alarm，环境HOME为`/home/spatialdesktop`，而账户数据库仍指向`/home/alarm`。固定20260815官方Arch Linux ARM归档实际包含`alarm:x:1000:1000::/home/alarm:/bin/bash`，安装器另追加同UID/GID的spatialdesktop条目；因此环境变量与UID查询会给出不同HOME。依据[passwd字段定义](https://man7.org/linux/man-pages/man5/passwd.5.html)及[getpwuid接口](https://man7.org/linux/man-pages/man3/getpwuid.3.html)，修复归rootfs身份供给，不改用户名、UID/GID、登录shell或PRoot绑定。

RootfsManager在安装READY前及已有环境每次新会话启动时，只将alarm与spatialdesktop条目的第六字段统一为`/home/spatialdesktop`；按原权限原子发布，已一致则不重写，畸形条目或链接拒绝继续，不吞失败。本地模拟器从APK导入的独立初始化流程同步相同字段规则。持久HOME和旧`home/alarm`文件均保留，不建立旧路径别名、不自动搬移或覆盖内容；官方归档的三个shell初始文件仍在原目录，但没有旧HOME字符串，也不再由账户记录选择该目录。

已搜索项目源码、脚本、文档及配方工具，并流式扫描rootfs与guest-base归档全部普通文件内容：修改前源码没有`/home/alarm`硬编码；官方rootfs仅`etc/passwd`含该字符串，guest-base没有引用。运行时HOME、工作目录、PRoot绑定、测试素材和应用供给原已使用`/home/spatialdesktop`，无需替换；`[alarm]`软件仓库名及alarm系统函数不是目录引用。冻结rootfs及overlay内容、hash保持不变，修正由解包后供给承担；未扫描不可达设备内的用户自建配置，不能声称这些文件均无旧路径。

主机验证：`source scripts/lib/linux-common.sh`、`configure_java_proxy`后执行`bash SpatialStudio/gradlew -p SpatialStudio :rootfs-manager:testDebugUnitTest :runtime-supervisor:testDebugUnitTest checkModuleBoundaries --console=plain`，75项rootfs和90项supervisor测试及模块边界通过；覆盖含出厂alarm的新安装、已有双账户升级、无末尾换行、其它字段/用户/权限和文件保留、幂等不换inode、链接与畸形条目拒绝。`bash -n scripts/benchmark-emulator-linux.sh`通过，抽取实际初始化Python代码，以官方passwd运行后核验两账户、其它字段、重复执行不重写和错误输入拒绝通过；没有重置或运行用户模拟器。

`bash scripts/build-linux.sh --skip-bootstrap`完整Debug构建及后置Gate通过，产物为`SpatialStudio/app/build/outputs/apk/debug/app-debug.apk`。目标真机入口`bash scripts/adb-linux.sh devices`失败，配置的ADB服务不可达；未安装、未启动会话、未清除数据或创建空间窗口。后续仅需一次新安装/升级身份检查，核验普通用户`$HOME`、`getent passwd alarm`、`getent passwd spatialdesktop`、`getent passwd 1000`及Bash的`~alarm`/`~spatialdesktop`和实际持久目录一致；如需终端画面检查最多一个自有窗口一轮，不跑完整矩阵，达到证据即停止。当前运行未验证，G0～G6状态不变，Android Release不在本轮范围。

## 应用窗口防误触与侧边控件

2026-10-29，P6-031；目标PICO OS6.2.0、Android16/API36、arm64，BOM6.1.9及Spatial UI1.2.5。当前实现仅在Linux应用和Host播放器显示右侧控件，SpatialStudio管理面板不显示锁。设置→输入提供“防误触”分组、“防误触模式”开关；开启后显示“默认上锁”选择按钮，只决定随后创建的应用窗口，不改变既有窗口。两项偏好均默认false，单飞、串行AtomicFile提交成功才发布，失败保持原值和文件；关闭总开关解除所有既有锁定。

锁在键盘上方、间距12dp，按钮组居中，仅一项时独立居中。两个按钮分别使用独立圆形Augment，避免一个长容器让悬停区覆盖两个按钮；增加/移除采用淡入淡出及缩放，偏移220ms过渡。未锁为48dp圆按钮，锁定且无悬停时显示白色10dp圆点；眼动或鼠标悬停后平滑放大为48dp闭锁图标，移开缩回，点击解锁。锁使用稳定48dp圆形交互位，组布局预留展开尺寸，避免悬停时移位、目标变动或覆盖相邻键盘；全功能键盘实际展开后入口仍缩为10dp，关闭恢复。不能以显示请求成功冒充真实展开。

一手资料为[交互方式的切换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_输入与交互_交互方式的切换.md)、[自定义空间交互事件](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_自定义空间交互事件.md)、[Augment](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)及[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)，结合锁定SDK制品和目标framework核对；中文索引声明OS6.1，不代替OS6.2实测。本机没有可用PICO skill，网页访问失败后从同一官方HTTPS站点有界直读。系统播放器com.picoxr.videoplayer3.1.0、versionCode1035239818、APK SHA-256为8f930fb3758806fe98e006d8a6e6827648e7d1776d43bdb2624c050b3d9a3932；只读确认PlaybackLockButton/LockButtonAugment用应用自有isLocked状态决定播放区手势行为，没有据此宣称存在公开通用窗口锁定SDK。

用户指出此前白点可点击但注视和鼠标均不展开，原因是只改了布局尺寸，没有提交展开效果。当前采用官方SpatialHoverEffectGroup为白点及闭锁图标共享独立悬停状态，spatialHoverEffect同时控制缩放和透明度；稳定圆形点击层保留交互，图标层不单独接管点击，键盘不加入锁的悬停组。官方空间悬停文档明确由系统在客户端外评估且支持所有交互器，因此不使用眼动回调或采样来驱动界面。最新Debug已保留数据安装，侧边真实触摸分发验证点击解锁及再次上锁通过；眼动/鼠标实际展开和移开收回仍待用户头显确认，客户端截图不能证明系统执行的悬停效果。

内容点击在Activity的Window.Callback中过滤，先于LinuxSurfaceSink、截图与宿主UI分派。通过SDK的getSpacePointerInfo读取原始interactionKindExtra枚举名，包含OS6.2新增而Spatial UI1.2.5转换会丢失的HAND_RAY_SELECT/HOVER；HAND_/HMD_/HEAD_/GAZE_按眼手处理，GAZE_HANDLE_、HANDLE_、POINTER_继续放行。无空间标记时仅触屏finger归手，SOURCE_MOUSE触控板finger保留；不能将SOURCE_MOUSE或POKE一概归手。反射仅读取原始枚举，不记录输入正文、视线或空间样本。

空间悬停由系统在应用外处理，单纯拦截点击不能消除高亮；当前对主内容及其弹层应用官方disableSpatialHoverEffect(locked)，锁定时同时关闭内容区空间悬停效果。弹层在指针Initial阶段额外消费眼手事件；侧边锁点和键盘入口不加此修饰，保留交互。这是关闭内容区空间悬停效果，不是全局关闭设备眼动追踪；头显最终高亮是否完全消失仍待目视确认。

锁定仅取消已送达手势并配对释放手势按钮，残留UP消费至结束，不释放鼠标拖拽或键盘修饰键。状态按稳定WindowId和SavedState保存，首次等待两个偏好加载后采用默认状态，不能由初始false覆盖重建值；默认开关改变不重新锁定现有窗口。销毁恢复原Window.Callback并清理事件，侧边Augment保留自己的回调以便解锁。

既有Debug设备验证：217项JVM、模块边界及构建通过，APK SHA-256为c7348cb916440faa3f225f838ff03c33f4275ed0726afbb32a6ad2bdd604d9d5，同签覆盖且dataReset=false。11项真实Android MotionEvent/Window.Callback检查通过，包含原字段可读、禁用直通、锁定取消、迟到抬起、手势中途解锁、鼠标/触控板/手柄来源放行及鼠标拖拽保持。正常GuestAppLauncher启动的自有foot固定计数夹具证明未锁三类来源累计3/3；侧边真实触摸锁定后，手指保持3/3、鼠标4/4、手柄来源5/5；重建保留锁定，关闭功能恢复手指。夹具只保存计数，不记录文字或坐标，已精确关闭并删除Guest夹具和结果。手柄来源注入不等于实体XR手柄验收，旧布局结果不冒充新独立Augment的完整回归。

后续Debug已在目标设备观察到播放器持有真实HostPcInputView输入连接，full=true、connection=true、原生View及Window均实际聚焦，固定F1私有协议按下/释放被接收；两个控件具有独立root，density2下锁为96×96px、键盘真实展开后为20×20px。初次尝试只创建Compose平台会话，出现键盘已显示但工厂未产生输入连接，已改用真实AndroidView编辑端点。当前路径栏使用HostPcEditText保留原生编辑、选区及Go动作；非编辑区域由独立原生端点接收控制键，Space暂停/继续、方向键前后5秒，Windows VK先转换Android命名空间；失焦、连接替换、模式关闭配对释放并拒绝旧连接，不复用Linux evdev值。

最终Debug SHA-256为858ac174aa2390a09dface33fd4e3a441bc147b80ae1ef75e445726376839163，219项JVM（app122、window-host97）、模块边界及assembleDebug通过。2026-10-29部署曾因Windows ADB冷启动被项目包装器旧2秒上限截断而失败；延长首次启动等待后设备正常枚举。脚本已改为首次最多8秒、全部恢复共用12秒截止时间，低于发现调用15秒预算，22项配置/路由测试通过，包含真实3秒延迟启动回归；未修改防火墙或本机连接配置。

该制品经项目设备入口同签覆盖安装，dataReset=false，设备APK摘要与本地完全一致，rootfs/home及应用数据未清除。正常应用中心入口只创建一个自有Host播放器，临时将“默认上锁”设为true，创建后实际locked=true，随即恢复用户原false且既有窗口仍锁定；通过真实Augment DecorView→Compose点击分发解除锁定，再次点击恢复锁定。两个侧边root独立，density2下锁的稳定交互位96×96px，键盘入口96×96px；锁点可见尺寸由系统空间效果控制，不能以Native View尺寸冒充最终可见尺寸。管理面板没有锁的回调或入口，11项真实Android输入过滤检查通过，主播放器PixelCopy画面正常，截图私有缓存已精确删除。测试播放器保留为锁定供用户观察，键盘full、防误触开启及默认上锁false保持。

眼动/鼠标悬停展开闭锁图标、移开缩回、内容高亮消失和按钮动画仍待用户头显确认；此前修复的路径栏Ctrl+A/字符/删除及旧连接、原生播放快捷键尚未完成本版专项动态验证，不因本次锁控件检查而标通过。新版未运行完整应用/GPU/媒体矩阵，历史P6-028的62/62及用户键位结果保持原版本范围，G0～G6整体和Android Release不在本轮范围。后续仅在同一自有窗口检查受影响行为，不关闭用户窗口，不记录路径正文、视线、候选或按键正文。真机复现使用Debug的hand_protection_test/state/settings/click/pointer、host_pc_focus_path/editor_test/key/close及既有键盘/媒体入口；只读系统APK、DEX、framework和反汇编均已清理。


## PICO互联的系统全功能键盘调研

2026-10-28，目标设备PICO OS6.2.0、Android16/API36、arm64；项目BOM为6.1.9。本轮仅调研及一次独立Debug探针，不修改、构建或换装SpatialStudio，不改变现有键盘偏好，不运行完整矩阵或Android Release。普通UID探针targetSdk36，无系统签名、特权权限或共享UID；共一个测试窗口、一次显示请求，用户随后点击系统键盘图标及按键，取得回调后停止并卸载探针，产品数据未清除。

结论：互联20.6.0（com.picovr.picostreamassistant，versionCode2006000000）的远程桌面全功能键盘由系统PicoIME1.2.8提供，并非互联自行绘制。公开Spatial SDK6.1.9文档及core/platform/foundation/design源码制品未找到PC布局选择接口；当前固件实际使用Android输入连接承载的PICO私有约定，不能将本轮结果扩大为跨固件稳定SDK合同。[官方TextField](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)提供常规keyboardOptions/keyboardActions；[官方键盘追踪](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_环境感知（混合现实）_pico-键盘追踪.md)针对实体键盘和触摸板，不提供此虚拟键盘。官方中文索引声明OS6.1语料；本机无匹配项目选择器和可调用的PICO知识库MCP，本轮结合官方在线文档、准确版本制品和OS6.2真机核验。

从目标设备只读提取APK，PICOConnect SHA-256为780306a42a07413ccd9999ee5d030d4e2dec8e0afb75cc746ddb1311a97e543e，PicoIME为5ad0bb3781361bf11ec7252185721235e281210ba6d8f9c7c140548c1f800a91。用Android apkanalyzer/dexdump定位调用，不保存输入文字、组合文字、周边正文或完整系统日志；本轮临时APK、DEX和反汇编文件在结论落档后清理。

| 环节 | 当前版本代码证据 |
|---|---|
| 显示键盘 | 互联RemoteDisplayPageKt调用z3.d.a，获取InputMethodManager并调用showSoftInput(view,0)，隐藏也调用同一Android管理器 |
| 选择PC布局 | RemoteDisplayPageKt.v0为Mac设置inputType=25（0x19），其它平台设置26（0x1a）；InteractiveView.onCreateInputConnection原样写入EditorInfo |
| 系统选择布局 | PicoIME的com.android.inputmethod.latin.utils.h.e/y识别精确值25/26；KeyboardStyle切为PC_MAC/PC_WIN，标签分别为PcKeyboardForMac/PcKeyboardForWin |
| 返回按键 | PicoIME的PcKeyboardEventHandler经InputConnection.performPrivateCommand发送action=keyCodeCommand，Bundle带keyCode、keyName、keyEvent；keyEvent=0为按下、1为释放 |
| 互联接收 | RemoteDisplayPageKt的BaseInputConnection重写performPrivateCommand，将PC键码及按下/释放状态转成远端InputDeviceEvent |

Android公开的[performPrivateCommand](https://developer.android.com/reference/android/view/inputmethod/InputConnection#performPrivateCommand(java.lang.String,%20android.os.Bundle))提供应用与输入法的私有通信载体，并不定义上述PICO协议或PC键码含义。Windows布局的键码是PC命名空间，例如F1=112；Android的112是Forward Delete、F1是131，不能直接交给当前LinuxKeycodes的Android键码转换。接入需独立映射Windows PC键码到Linux evdev，并维护修饰键、按下/释放配对、失焦和旧连接隔离。

独立Debug探针使用inputType=26，真实Android输入连接建立，showSoftInput返回true。初次采样mInputShown=false，单凭显示请求成功不足以证明键盘已展开；用户随后点击后，探针实际收到keyCodeCommand、keyCode/keyEvent字段，以及至少一组控制键的完整按下/释放。回调只记录字段存在性、控制键布尔分类和down状态，不记录具体输入正文。后置采样时输入法已隐藏，无键盘Surface；没有取得展开时像素或与互联并列的头显画面对照，不把后置隐藏状态写成呼出失败，也不补记像素验证通过。真实回调证明普通APK可进入当前系统PC键盘路径，不是仅设置字段或静态反汇编推断。

调研时的SpatialStudio仅设置标准文本/数字/密码类型，尚未承接PC私有回调；接入不能只把输入类型改为26，还需补PC键码桥接及连接生命周期处理。原调研不扩大P6-004/P6-016的既有完成范围，后续产品实施与证据见下一节。

## 系统全功能键盘接入与静默检查

2026-10-29补充故障：用户报告所有滚轮变为Ctrl＋滚轮缩放，发生范围尚待区分头显Linux、头显其它应用与Windows。当前Debug APK SHA-256为f251fcdd8b889344d13227badda60e38d470db5ed58e892dcc65b9cf119f224a；只读Android输入状态采样的20个设备、全局或近期修饰字段均未报告左右Ctrl按下。该结果不能代表Guest的Smithay键盘状态，也不能代表Windows状态。当前键盘模式为full，尚未取得Guest修饰状态；未注入释放事件、重启应用或修改输入实现。静态检查显示物理按键路径会同步修饰状态，滚轮路径不进行同类同步；这是可能保留既有状态的路径，不能单独证明松开事件丢失。下一步先确认故障范围，再核对左右Ctrl按下/松开后的原滚轮行为；本问题待定位，历史配对释放检查不替代本次原故障验证。

2026-10-28，按用户要求实施P6-028，沿用PICO OS6.2.0、Android16/API36、BOM6.1.9与系统PicoIME1.2.8。设置在“隐藏虚拟键盘入口”下增加“使用全功能键盘”，普通显示和隐藏选择保留；新linux.keyboardMode保存hidden/standard/full，旧布尔偏好无损迁移，未知模式回退隐藏。保存单飞，检查与磁盘操作在Application级IO任务执行；先检查、再写入、写入成功才发布。失败显示“当前功能不支持”，原偏好及持久文件保持。运行窗口消费同一模式流，进入/退出PC协议先完成当前组合、释放PC键并退役旧连接；显示/隐藏标准入口不重复重建组合连接。

静默检查采用已验证实现的保守识别：当前选中且启用的PicoIME、Android API、系统应用标记、准确版本与完整APK SHA-256须匹配上一节真机实现，不打开键盘、不注入按键、不更换输入法。未知实现即使版本号相同也拒绝，不能用包存在性冒充兼容；已验证系统APK的不可变文件身份可缓存，当前选择和启用状态每次重查，首次哈希最多8秒。持久full在新进程重新检查，无法确认时运行窗口先隐藏软键盘入口，保留已存选择和标准物理IME连接，不向未知输入法发送私有类型。

全功能模式使用应用窗口右侧外部圆按钮发起系统键盘显示请求，EditorInfo使用精确26并关闭个性化学习；LinuxInputConnection只接受当前连接的keyCodeCommand和整数keyCode/keyEvent，拒绝未知动作、键码、事件及旧连接。Windows VK单独映射Linux evdev，包括字母、数字、标点、导航、F1～F12、数字区、Ctrl/Shift/Alt/Meta等；按下/释放不经过Android键码解释。Activity按稳定窗口和代次投递当前焦点应用，物理键与PC键分别持有、合并投递；失焦、连接替换、模式切换和关闭释放PC键，重复按下幂等。不记录具体按键、私有Bundle正文或输入文字。

相关JVM194项（app112、spatial-window-host82）、模块边界、Debug构建通过；负向单测覆盖静默检查等待期间不写入、不支持与异常不切换并置弹窗状态、保存失败保留原值、旧布尔迁移、无效新值隐藏。初版Debug的真实Android输入连接29项通过，包括PC合同、Ctrl/F1、无效协议、重复按下、连接替换释放、旧连接隔离、失焦及模式切换；这类未挂载View检查不代替头显键盘和真实Linux输入。

Debug同签覆盖安装未清数据；真实静默核验与full保存成功，首次包含ADB请求的耗时约1.97秒。完整Debug smoke使用--full --quick --loop-count 1，62/62通过、195.8秒，无数据重置。终端端到端用例只保存F1、Ctrl+A、上方向键是否到达的布尔结果；首次验证窗被后续APK覆盖安装打断，未取得输入结果，不能归因为键盘失败。核对当前设备与最新工作区Debug SHA-256一致后，仅补一次独立终端，真实1588×976 Surface像素已查看，最终输入及设置入口头显结果待补。Android Release未构建、安装或验证，原rootfs/home与应用数据保留。

用户随后操作设置与测试终端，确认弹出全功能布局；Guest结果F1、Ctrl+A、上方向键三项均为true，证明实际系统键盘经Host私有协议到当前焦点Linux程序的链路通过。同时用户报告点击窗口即直接展开，没有先点击键盘图标，入口行为不符合需求；本问题独立开放，不能因按键链路通过而标记P6-028完成。设置按钮按用户修正改为“使用全功能键盘”，位于“隐藏虚拟键盘入口”下方；该自动展开问题由下面的常驻外部按钮方案替换原入口，并独立复验。

用户进一步调整为所有Linux应用均可主动打开全功能键盘，不再要求文本编辑焦点。当前实现通过SpatialActivityDelegate承载原SurfaceView和透明编辑器，用公开Augment作为右侧外部附属控件：右侧中心锚点、16dp间距、不获取编辑焦点，48dp圆形键盘按钮与展开后10dp圆点参考系统播放器3.1.0的锁控件尺寸；没有复制系统播放器实现。原Surface、GPU输出、WindowId和PRoot会话不变；实际IME可见回调控制缩点，不能以showSoftInput返回值冒充展开。FULL维持原始按键连接，Guest text-input disable不再关闭该连接，退出全功能模式或Activity销毁仍释放并退役。

依据为[官方Augment接口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)、[官方附属控件设计](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_组件_action-&-menu_augment.md)及锁定6.1.9的foundation/platform官方源码制品。系统PicoIME当前对精确PC输入类型强制完整布局，不能依赖showSoftInput标志获得普通小入口；外部按钮由应用维护，键盘及按键生成仍由系统负责。新Augment动态验证与旧版62/62、旧版用户按键结果分别记录，不能互相替代。

新方案的Debug构建、模块边界及194项JVM通过，实际Android输入连接32项通过，新增无Guest文本焦点、text-input disable保留原始按键连接、端点销毁释放并拒绝旧连接检查。目标设备density2.0：非文本四色窗口Guest text-input未启用时外部按钮仍可见，默认96×96px且系统键盘隐藏；经Augment实际DecorView→Compose→Android View触摸分发打开系统PC键盘后缩为20×20px，WindowInsets.Type.ime()真实可见回调驱动状态，调用公开隐藏接口后恢复96×96px。HIDDEN移除按钮并撤销无文本时的编辑端点，重新选择FULL通过静默检查后重建入口，未自动展开。

独立“Keyboard verification”终端经正常GuestAppLauncher/foot/Python入口运行，真实窗口触摸入口成功；对当前产品InputConnection发送固定F1、Ctrl+A、↑控制序列，Guest三项结果均为true，仅保存布尔标记，随后关闭键盘并观察入口恢复。该用例证明新外部入口与当前焦点Linux收键链路；真实PicoIME产生控制键已由前述用户操作独立证明。没有把固定控制注入写成用户再次手动输入。另一次补测在显示后约1.6秒发生空间/Android失焦，固定按键被拒绝，日志证明失焦发生在拒绝之前；这是焦点隔离的有效行为，没有修改焦点保护以绕过。随后只补缺失的Activity重建用例：WindowId保留、Surface实际换代、新按钮仍96px，真实触摸可展开至20px且关闭恢复；不依赖Guest文本焦点。最终同一Debug的共享窗口/GPU回归62/62通过、188.3秒（--full --quick --loop-count 1），包含真实GPU路径、实际像素、全屏、尺寸、父子、多顶层、popup/subsurface及正常/强制关闭；本轮没有数据重置。

最终设备APK SHA-256与本轮独立Debug制品一致：327d5434db450e12f03df20270534efeafec5488d0ab4438585a6ee357b21c87，当前偏好仍为full且协议可用。正常rootfs/home及已安装应用保留；自有测试窗口、Guest固定控制脚本与布尔结果、提取的系统APK/DEX/反汇编及临时Debug副本已清理。按钮空间位置、圆形观感与用户手动关闭动作的头显体验待确认，自动状态/触摸/像素不能替代这一范围；Android Release不在本轮范围。

复验使用最终Debug的设置→输入→“使用全功能键盘”，在任意Linux应用的非编辑区域查看右侧入口，点击打开后关闭键盘观察恢复；另以真实Android连接检查和窗口回归核对共享行为：

```bash
bash SpatialStudio/gradlew -p SpatialStudio assembleDebug :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries --console=plain
./scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

当前限制：PICO私有协议不具备官方跨版本承诺，未知APK默认拒绝；PC模式的密码无学习和空周边文本已覆盖连接合同，完整中文候选/实体键盘组合、所有PC布局键位和长时切窗仍未验。真实不兼容固件的系统交互未执行，负向设置事务由自动测试覆盖，不把测试桩失败路径写成该固件实测。

## 设置紧凑侧栏与键盘联动

2026-10-28，设置与应用中心共用ManagementNavigationPanel以及同一个左侧Augment，130dp宽、按内容自然高度，行宽104dp、图标20dp、内边距及选中/悬停反馈一致。设置导航为通用、引导、输入、文件、关于；通用合并语言和文字大小，正文短距淡入/滑动切换，离开收起、返回保留选择。固定中文页面、分组、导航及弹窗标题检查35项，均不超过四字；文件访问、候选大小、管理权限等已缩短，动态应用名不截断。

本会话无可用PICO专项skill，已按有界回退通过HTTPS读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[Augment](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)与[SideNavigation](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_sidenavigation.md)，并核对锁定BOM6.1.9制品；在线语料声明OS6.1，实际目标为OS6.2.0/Android16/API36。设置入口复用已验证应用中心的左侧锚点、16dp间距和20dp圆角，不另建Linux会话或容器。

真机管理窗口为1760×1200px，应用中心侧栏260×904px、设置侧栏260×592px，即设置130×296dp；两页切换实际复用同一附属视图根并按条目数缩高。实际点击输入/关于改变正文，回首页侧栏消失，返回设置保持关于，最终停在通用；PixelCopy确认通用同时包含语言和文字大小，顶部SegmentControl已移除。附属视图截图为View树来源，主窗为PixelCopy，均不扩大为头显最终光学合成或实体悬停审核。

键盘和输入法共用InputMethodSettings策略，UI禁用、保存拒绝和旧配置读取一致，切换键盘与输入法写入同一事务，失败保留原值；读取旧standard+内置/英文归一化为系统且不自动写文件。

| 键盘选项 | 可选输入法 | 切换处理 |
|---|---|---|
| 显示虚拟键盘入口 | 仅系统 | 原内置或英文自动转系统，两者禁用 |
| 隐藏虚拟键盘入口 | 系统、内置、英文 | 保留当前选择 |
| 使用全功能键盘 | 内置、英文 | 原系统转内置，系统禁用，显式英文保留 |

新增3项事务/旧配置/失败回退检查，本轮app120与window-host93共213项JVM、Debug构建和模块边界通过。最终Debug在设备实际验证内置→普通入口、英文→普通入口均成为system-only，内置/英文保存请求被拒绝且原值不变；全功能默认内置且拒绝系统，隐藏入口三项均可选。测试结束恢复原standard/system、候选大小100%，未改字体中档125%。同签覆盖安装未清数据，设备base.apk与本地产物SHA-256一致：dc1f7d28a59ebebe4393cba16d8056ca4d230c71ada0235c83c7cc677d1f7024。未重复完整窗口矩阵，未执行Release；实体悬停和头显观感由用户确认。

## 设置层级与主窗口正文样式

2026-10-28，用户要求管理窗口统一标题位置、文字层级与灰色正文，简化设置说明和成功反馈；后续指出原修改仍遗漏最高级标题，明确要求页面标题纯黑加粗且大于子页标题。本轮统一六个页面的最高级标题栏：同一24dp窗口内边距、56dp固定行高，标题32sp/40sp行高、纯黑Bold；首页也显示“首页”，高级页去掉重复“高级”。应用列表搜索与详情状态均不改变标题栏高度或左侧位置。

ManagementTypography、ManagementBody、ManagementSectionHeading和ManagementSubheading集中定义分组24sp/32sp行高、小标题18sp/26sp、正文16sp/24sp及统一ManagementCaption灰色，覆盖首页、应用中心/详情、窗口管理、下载更新、设置和高级。按钮与导航标签保留组件的选中/禁用色，不继承正文固定颜色；错误/危险操作保留原语义。截图的透明背景不包含系统毛玻璃材质，不把PNG显示背景当成头显实际底色。高级页的运行架构、主要能力、主要限制、Guest root与联系均归分组层级，直接复用设置子页的ManagementSectionHeading（24sp半粗体），不再使用18sp小标题。

输入页依次为键盘、输入法、触控板，触控板下以“滚动速度”为小标题。候选大小与滚动速度共用减小/数值/增大/恢复默认行；候选每次10%、50%～200%，滚动每次10%、10%～200%。候选大小和Ctrl＋空格Tips仅选择内置输入法时渲染，选择系统或英文时整段移除；删除键盘长说明、候选大小解释与重复的触控板说明，保留全功能禁选系统的简短原因。

SettingsRepository成功提交只发布新偏好并清除旧错误，不保存“已保存”消息；实际文字大小变化通过无重放事件短暂提示“重启应用后生效”，重复点击当前值、加载和失败不提示，失败仍保留错误。新增JVM覆盖实际值变化、重复保存、普通设置静默、失败不发成功事件和加载不重放；本轮app117与window-host93共211项通过，Debug构建和模块边界通过，同签覆盖安装未清数据。

真实管理窗口已观察字号大档切换成功、出现304×112px临时通知层并自行移除，随后恢复中档125%；不把已消失通知层的晚到抓图错误当成产品失败。输入页实际点击全功能后偏好为full/builtin且systemSelectable=false。最终标题版在设备实际窗口截图确认纯黑标题像素，首页标题字形边界为(52,75)～(170,132)px；六页共用固定标题栏是当前实现合同，不把单页截图扩大为六页头显审核。最终Debug与设备base.apk的SHA-256一致：7109a3079f06a5613c01320aa9043fe814e26b224243558d9e6e5a08bf67658f，保留rootfs/home及偏好；最终32项Android输入连接检查通过。

高级分组修正版仅调整公共标题组件调用，Debug构建及模块边界通过，同签保留数据安装；设备实际打开高级页，截图确认运行架构/主要能力/主要限制使用同一24sp分组样式，正文保持公共16sp灰色。设备base.apk与本地产物SHA-256一致：f46838b771b9b8a659104992a2432583e1b1d49aad1e404eae15f1113c62d39a。本次纯标题样式修改未重复单测或窗口矩阵。

验证期间管理页多次被切到其它页面，已暂停坐标点击并请求一分钟操作窗口，未将候选按钮/条件隐藏/滚动调节记为实际交互通过。候选专项的Mousepad先出现恢复提示，选择恢复保留既有资料后，指定空白测试文档已就绪且有真实光标，但Android窗口焦点始终不在该测试窗；没有绕过焦点保护注入文字，因此本轮8dp候选间距尚无新的运行几何证据。源码已从16dp改为8dp，原输入引擎证据保留，头显按钮交互、六页观感及新间距仍开放。未重复完整窗口矩阵；Android Release不在本轮范围。

## 全功能键盘中文候选浮层

2026-10-28，用户要求真实中文候选附属于聚焦应用、跟随真实光标，点击选词不夺取编辑焦点；已确认紧凑版相对位置和内容正确；用户反馈32px下移偏低，要求适当上移并保留光标下方间距。当前采用光标下沿再向下8dp（目标density2时16px），保持水平跟随，不在底边翻至光标上方，允许外延。空间z浮起由SDK固定SpatialPopup层承担，不把二维下移宣称为自定义z距离。目标为OS6.2.0、Android16/API36、BOM6.1.9及Debug，保持单PRoot/Smithay。

采用固定官方Arch Linux ARM Fcitx5 5.1.23-1、fcitx5-chinese-addons 5.1.15-2、libime 1.1.17-1与python-gobject 3.58.1-1，精确源/hash/签名/许可在scripts/guest-ime/packages.json；原始ARM签名逐项经项目可信ALARM keyring验证。APK只携带实际核心、D-Bus前端、拼音/标点插件、词库模型和私有Gio绑定，放在独立组件前缀，通过子进程局部环境指定路径，不覆盖Guest系统库或修改pacman数据库。一个受监管的普通Guest UID侧车复用现有PRoot，不启动额外桌面或合成器。

输入框架使用Fcitx公开D-Bus输入上下文与ClientSideInputPanel，候选由真实引擎生成；Host串行处理组合、候选及提交。按稳定WindowId和编辑epoch隔离，切窗/换编辑区先释放已转发的原始修饰键并使旧回调失效；正文不输出日志。候选SpatialPopup不抢焦点，锚点与CursorAnchorInfo共享Wayland cursor rectangle→View变换。拼音提示为空时回退客户端preedit，显式行高及按光标像素确定的字号避免Spatial主题把面板撑大，完整候选行可横向滚动。

一手依据为[官方SpatialPopup](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_spatialpopup.md)、[Fcitx D-Bus输入上下文](https://github.com/fcitx/fcitx5-qt/blob/master/qt5/dbusaddons/interfaces/org.fcitx.Fcitx.InputContext1.xml)、[ClientSideInputPanel](https://github.com/fcitx/fcitx5/blob/master/src/lib/fcitx-utils/capabilityflags.h)、[固定5.1.23控制接口](https://github.com/fcitx/fcitx5/blob/5.1.23/src/modules/dbus/dbusmodule.cpp)与[中英文切换语义](https://github.com/fcitx/fcitx5/blob/5.1.23/src/lib/fcitx/instance.cpp)。在线Spatial语料声明OS6.1，实际编译核对锁定6.1.9制品，显示效果以目标真机为准。

正常应用中心入口的Mousepad已通过实际PICO全功能键盘连接生成7个候选，真实触摸首项后实际Surface出现已提交中文、候选关闭且焦点保持。用户反馈首版848×208px位置/内容/大小错误后，紧凑版521×62px完整候选行经头显确认相对位置和内容正确。上一版拼音提示版测得587×89px，光标左28、上113、下138px，弹层偏移(28,170)px，证明下移间距32px；这些为Android popup几何与View截图，不扩大为最终光学观感结论。

PRoot虚拟化同会话peer UID，Guest root探针被严格UID检查拒绝，最终Host原生LocalSocket与Guest服务均核对真实Android UID后可正常通信。原始Gio缺失通过固定验签私有绑定解决；keyboard静态插件声明、拼音拆字/扩展词典与公开/org/freedesktop/portal/inputmethod入口已补齐。

本轮新增输入法选择：默认系统输入法（PICO）、内置输入法（Fcitx5 拼音）、英文输入法。内置项由已安装Fcitx引擎的稳定ID和实际名称发现，不固定为单个条目；其它框架接入不在当前实现中。选择全功能键盘时禁止系统输入法，原为系统时同事务默认内置；保留用户显式英文选择。失败事务不发布新偏好。候选大小通过缩小/放大/恢复默认调整50%～200%、步长10%，默认100%，即时缩放内置候选文字和面板。

内置输入法由真实引擎处理Ctrl＋空格切换中英文，Host保存返回状态跨焦点恢复，英文选项直接投递原始输入。普通软键盘的ASCII提交也可交给内置引擎；引擎生成的中文直接送Wayland，不再进入过滤器。诊断发现早期配置只剩拼音、缺keyboard-us回退项，因此State报告英文而仍产生拼音候选；现已在新建上下文前确保keyboard-us位于组首并保留选定引擎，修复既有配置而非强制每次Activate。

上一轮Debug构建、模块边界及299项相关JVM检查（app116、window-host93、runtime90）通过；同签覆盖安装未清数据，设备base.apk与本地产物SHA-256一致：ce38de92a87f3e162d961bf9833522311e7048e7da73381413c316e27f15e81a。最终版本在独立Mousepad测试文档验证：真实候选点击提交中文；Ctrl＋空格转英文后固定字母直接上屏、无候选；Activity重建及重新聚焦后继续保持英文，再切回可重新产生7候选；独立英文选项直通，普通键盘commitText经内置引擎生成候选并可选词。候选100%实测587×89px，140%为831×125px，二者下沿间距均为32px，恢复100%后即时回到原尺寸。普通键盘可选系统输入法，切全功能后原子转内置且拒绝系统选项；非法0%拒绝并保留100%。最终32项真实Android InputConnection检查全部通过，保留全功能/内置/100%及真实候选供头显观察。

此前候选共享窗口路径的完整smoke为62/62通过，本轮仅执行受影响输入专项，不将旧矩阵冒充新版全量结果。测试窗口通过正常GuestAppLauncher的Mousepad独立实例打开固定空白测试文档，未修改用户文档；启动短暂空窗会被最终文档窗替换，验证必须等目标文档窗稳定后再操作。其它已安装引擎的实际扩展安装、设置页按钮的头显交互及最新16px间距的遮挡改善尚待验证；Android Release不在本轮范围。

## 应用中心侧栏悬停与等宽瀑布流

2026-10-26，应用中心保留PICO Spatial SDK BOM6.1.9的原生SideNavigationItem与TabBar。分类即时弹性悬停已由用户确认可见；TabBar公开入口没有悬停时长参数，按用户要求保留原生等待时长，不复制SDK组件或修改全局动画token。

已读取[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[空间悬停](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_为-2d-内容添加空间效果_空间悬停.md)与[SideNavigation](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_sidenavigation.md)，访问日期2026-10-26；索引声明OS6.1语料，不能据此认定OS6.2实际观感。本会话无可用PICO专项skill，直接核对官方文档与锁定6.1.9制品公开API。

分类通过SDK的spatialHoverEffect与spring即时缩放到104%、上移2dp，退出后恢复。卡片按稳定条目ID分别持有SpatialHoverEffectGroup，卡片整体缩放到101.5%、上移2dp；图标响应同一卡片的悬停组，额外缩放到106%、上移4dp，使图标比文字和按钮浮得更高。进入无额外等待，退出回到原位；不影响布局占位或安装/打开操作。

列表使用Compose原生LazyVerticalStaggeredGrid；卡片最大布局宽度360dp，保留16dp横纵间距及12dp右侧滚动条预留，按可用宽度向上取整列数，不再限定三列。各列等宽、纵向独立衔接，维持自然卡片高度；1280dp网格可用宽度为四列、1673.5dp为五列，属于布局公式核对，并非真机多宽度画面验收。共享滚动条消费瀑布流可见条目位置，首尾位置由真实可滚动状态约束。布局依据为[Android Compose瀑布流文档](https://developer.android.com/develop/ui/compose/lists#lazy-staggered-grid)。

最终Debug构建、105项app JVM测试、模块边界与本轮代码差异空白检查通过，应用清单1.0.47及既有冻结guest-base供给保持。默认构建证书与设备不一致时，使用已有匹配Debug证书重新签名，706项非签名ZIP成员摘要前后一致；未卸载、未清数据。最终APK SHA-256为fb6db5593d70bf1b00fea01447316178bb62a0586329dc881835e55a38846451，设备安装摘要一致，rootfs与home目录inode/修改时间保持，原rootfs READY状态保留。此前不含卡片分层动效和宽度上限的安装版取得2026×1224及3347×1542应用列表画面，显示不同高度卡片列内衔接；不将其作为最终增列或动效验收。

针对性检查只使用现有管理窗口，不创建Linux测试应用，不跑完整应用矩阵；安装与启动不替代目标功能验收。尝试通过受限Debug语义入口切换窗口外TabBar，返回tab_control_unavailable；补查同token的Android窗口仍无法识别后停止，临时导航扩展已删除，未通过任意坐标点击绕过。最终版已安装启动；实际宽屏增列、卡片/图标分层悬停及移出恢复仍待头显确认。分类悬停的用户确认不扩展为卡片验收；G0～G6及应用审核状态不变，Android Release不在本轮范围。

复现构建：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
bash SpatialStudio/gradlew -p SpatialStudio -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.47.json -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db :app:assembleDebug :app:testDebugUnitTest checkModuleBoundaries --offline --console=plain
```

## 共享PNG拒绝缓存与元数据支持修复

2026-10-26，用户确认当前问题已解决；确认范围为本节PNG拒绝与根目录缩放额外等待，不据此补记尺寸回流原场景或应用完整审核。

2026-10-26，用户明确要求统一实施，不按应用、目录或标题特判。范围为共享image-decoder隔离解析及Host失败处理；通过有界内容摘要关联实际输入后补齐PNG元数据语义，不移除隔离、FD封印、输出/CPU/内存限制或未知颜色/动画保护。失败缓存命中仍显式返回同一拒绝，不伪造解码成功。

Host输入通过既有封印/32MiB校验后，以不移动FD偏移的pread计算SHA-256，连同kind和输出尺寸组成键；最多32项LRU，只记录确定性的无效图像、不支持特征、禁止外部资源三类拒绝，超时、进程死亡、绑定、预算、封印及未知错误仍重试原路径。隔离进程Binder协议独立使用v2正式状态字段，Guest socket维持v1；不从日志或异常文本推断控制状态。错误摘要仅经shell受限Debug入口按需读取，不写图像正文或输入路径。

预算：诊断摘要Debug一次、最终修复Debug一次；每次同签覆盖安装保留数据。原故障在单个正常文件管理器窗口复验，无窗口PNG/SVG隔离、封印、错误和像素Gate独立执行，不跑完整GPU/窗口矩阵；达到资源关联及原故障证据后停止，不扩展为其它应用专项审核。最终Debug已完成下述主机与真机针对性复验，完整GPU/窗口矩阵和Android Release均不在本轮范围。

实际请求摘要已确认：Adwaita16×16软链接角标PNG为`8abb9f80da3ad9951a1c4be95b1ecd53e163fffa133ccbb2a28aa14f6bf8dd16`，首页位置PNG为`f0bfd45a7129a8951fc33d3cde06c03fa247cc2927d6cbcca4f090dfcc29d7d3`；两者在诊断修订均返回Unsupported，前者随后命中拒绝缓存5次。资源指纹来自真实请求，经公开系统图标哈希关联，未把图像正文纳入日志或Git。

依照[PNG第三版eXIf规范](https://www.w3.org/TR/png-3/#eXIf)实现有界TIFF解析：支持II/MM字节序、主图八种Orientation，先实际变换RGBA和alpha再缩放；支持不含方向且声明sRGB的Exif子目录元数据。最多1MiB元数据、16个目录、4096个字段，检查偏移、长度、循环和主图方向；读取IDAT后的eXIf并严格校验附属块CRC。ICC/cICP、未知颜色转换、16位、APNG及SVG内嵌Exif PNG仍拒绝，不把忽略元数据当作支持。固定png0.18.1及现有依赖未升级，未新增第三方解析库或放宽原进程预算。

最终Debug沿用SDK6.1.9、客户端清单1.0.47与现有冻结Guest基线，同签覆盖安装，rootfs/home保留；本地与设备APK SHA-256一致，为`b84d14af4bb51ff0ce896b85a3505abcd2f41a1870d9dd2c79608788b581a451`。17项Rust图像测试、3项拒绝缓存JVM测试、102项app JVM测试、模块边界及Debug构建通过。真机无窗口Gate共33项通过：12项解析/像素/隔离与缓存检查、11项socket传输/包含与拒绝恢复、11项崩溃/超时/复用回收检查；其中覆盖八方向实际隔离进程像素、封印、pread不移动借入FD偏移、缓存按尺寸区分、损坏后恢复、32次请求回收及10秒空闲退出，超时约5307ms明确失败并退出。保护未降级。

最终版本从正常应用中心入口创建一轮Thunar4.20.10-1，原home位置图标及根目录/bin、/lib、/sbin三个软链接角标均显示真实图像。根目录同窗1472×967→1280×800缩放一次，复用相同只读/proc采样每5ms、6秒：1170个ppoll样本、7个running、1个readlinkat，没有futex样本，主线程3个10ms tick、PRoot1个tick。修复前相同操作三段389/338/342ms的futex等待未再出现；从本次正常应用窗口创建至最终检查没有image_decode_failed，生产拒绝缓存没有PNG条目，也未新增拒绝项，排除仅由缓存隐藏原失败的解释。宿主尺寸请求至Surface仍约129ms，此次未把普通空间窗口响应延迟或头显主观流畅性宣称为零。

原故障PNG拒绝及相关根目录额外等待按I03/I05标已解决；尺寸回流I04的头显原操作、整体Thunar审核及其它性能问题独立保持开放。输入监听未恢复；临时只读采样器、设备侧采样/捕获/请求结果精确清理，保留当前根目录窗口供用户体验。证据原件位于忽略目录`tmp/shared-png-fix/`，复现使用既有shell受限`image_decoder_gate`、`image_decoder_transport`、`image_decoder_failures`及按需`image_decoder_rejections`，不设常驻输入或图像监听。

## Thunar根目录缩放延迟与权限排查

2026-10-26，用户报告同一Thunar在根目录/缩放需要等待零点几秒，在/tmp等目录不明显；本次目标为区分权限拒绝/重试、同步元数据调用与界面布局/绘制耗时，保持原Android权限、PRoot与应用配置，不读取目录内文件正文。当前Debug及Thunar4.20.10-1沿用既有已安装供给；根目录问题不先按名称或权限假设改应用。

已完成最小普通Guest UID1000检查：对根目录项及/tmp执行stat、GIO权限/挂载点属性查询，对已标记挂载点执行Thunar图标角标路径使用的g_file_find_enclosing_mount，并对/与/tmp查询文件系统容量。20个路径合计约25.19毫秒；每次stat约0.07～0.48毫秒，属性约0.30～0.67毫秒，挂载点查找约1.72～2.53毫秒；/与/tmp文件系统信息约0.19/0.25毫秒，均成功，没有权限错误。该结果证明这批元数据操作没有单次零点几秒阻塞，不能替代Thunar实际主线程调用轨迹，也不证明Android/sys目录可读或应用没有其它访问。

已读取[官方4.20.10源码](https://archive.xfce.org/src/xfce/thunar/4.20/thunar-4.20.10.tar.bz2)，归档SHA-256为a5a32b51028dc821155e44cdec025fe70398bae193c619ae6ba8b1babf6f49f1：图标绘制读取缓存权限信息，挂载点角标会同步查找所属挂载；状态栏文件夹信息走任务。该版本GitHub镜像最高4.20.9，未将其它版本当作当前源码。原窗口已经被PRoot跟踪，未附加第二个ptrace跟踪器；使用run-as身份读取现有进程的/proc syscall/stat，每5毫秒采样一次、每组6秒，只记录系统调用编号、状态及CPU计数，不记录参数或正文。


同一存活窗口在/tmp与/下均从1472×967缩至1280×800，各一组；/tmp主线程CPU约3个10ms tick，PRoot约2 tick，约1150个样本为ppoll，无长futex等待；根目录CPU与PRoot用量相同，但有三段futex等待，分别约389、338、342毫秒。根目录这三段结束时，Host恰好分别记录kind=1 PNG的image_decode_failed，elapsedMs=379、336、339，code=-15，随后释放工作进程，requests=0、cpuMs=0。/tmp同期没有相应三段等待。两个目录缩放后宿主首个呈现分别约24.7/8.9毫秒，因此根目录额外等待没有表现为更重的Host绘制；可见性在样本后段切换过，数据只用于阻塞归因，不作为纯性能基准。

当前证据把根目录延迟定位到共享PNG解码拒绝及逐次重建隔离工作进程，而不是本次检查的目录权限/文件系统元数据调用；-15来自image_decoder::Error::Unsupported，修复前PNG解析会拒绝16位、动画、ICC/cICP/Exif及未承诺的色彩元数据，不是EACCES。每次失败都释放工作进程，使重绘再次遇到同一不可解码资源时重复付出约0.3～0.4秒的绑定/解码失败等待。后续真实请求摘要已关联到软链接角标，公共Exif修复与原场景复验见上节。

只读检查发现系统Adwaita/16x16/emblems/emblem-symbolic-link.png含sRGB与eXIf，8位RGBA、16×16，SHA-256为8abb9f80da3ad9951a1c4be95b1ecd53e163fffa133ccbb2a28aa14f6bf8dd16；IFD0只有Exif子目录指针，没有Orientation。Thunar上游绘制软链接时加载该类角标，根目录含/bin、/lib、/sbin三个软链接；后续通过正式拒绝状态与内容摘要确认实际资源。首次有界FD元数据观察未获得指纹，未扩大为读取未知文件正文；最终实施保持隔离、封印、资源预算和颜色/方向语义。

初次只读排查未改权限、应用配置或产品代码，也未重装APK、新建Linux窗口或恢复输入监听；临时探针均已清理。后续实施与最终Debug复验见上节，不能将PNG问题I03及根目录额外等待I05的解决扩展为尺寸回流、全部卡顿或完整Thunar审核完成。

## Thunar窗口宽高反复变化

2026-10-26第二次现场：用户再次维持异常并报告操作明显卡顿；只读日志再次确认640×1080与728×1086交替，逻辑512×864与582×869，尺寸请求到Surface约0.12～0.14秒，结束configure约120毫秒后发出，反向geometry提交晚约0.57秒。代码当前只在resize_settle_deadlines存在或geometry等于当前目标时阻止回流，没有将响应提交关联到已发送的resize configure序号；这是待验证的迟到响应误判缺口。已实现按实际提交configure序号识别迟到响应的公共修复，保留客户端真正自主resize；现场原协议序号未被记录，最终因果与头显原场景仍需复验。卡顿与不断重建尺寸的关联已观察到，输入延迟的独立成因未证明。

2026-10-26，用户报告当前Thunar窗口宽高持续变化。沿用移除输入监听后的Debug与既有单PRoot/Smithay；本次只读观察当前存活窗口及已有结构化日志，没有注入输入、关闭/重建窗口、安装APK或重新加入监听，新增窗口及完整矩阵均为0。

已确认真实Surface尺寸变化：一段2026-10-26T05:25:17.551658Z～05:25:47.305247Z的29.75秒记录包含31次Surface尺寸回调，初段有若干过渡尺寸，后段在640×1140和839×886之间交替，各出现8次。最后12次回调均交替这两个尺寸，间隔约0.8～1.2秒；每次存在client_geometry_resize_requested、Host resize_requested、实际Surface变化及新的Wayland configure。对应逻辑尺寸为512×912与671×709，倍率为125%；Host外沿再加两侧各24px透明frame。这证明尺寸协商链路反复触发，不能只凭事件名断定Thunar自主请求是最初原因。

采样过程首个快照703×1144，随后640×1140、839×886；后续6个快照及05:26:51Z末次查询均为839×886且Surface有效。最后实际Surface变化发生在05:25:47Z，因此本次记录同时包含异常片段及随后暂时稳定，不能写成整个观察期持续变化或已经修复。需要进一步区分客户端迟到geometry提交、Host/Wayland configure回流和此前交互触发；与触控板滚动修复的因果关系未证明。首次采样仅观察并记录，未修改产品代码，后续修复范围见下；Android Release不在范围。


修复采用项目固定Smithay0.7.0/a166cf4c的XdgToplevelSurfaceData.current_serial（实际成功commit对应的配置），每次发送resize configure保存序号。已提交配置早于最新resize时，不把geometry差异再次发送给Host；最新/更新序号的真实客户端自主resize、现有min/max与物理目标刷新保持。32位序号回绕、迟到/重复旧响应、结束resize取代中间响应、后续激活配置及正常自主geometry均有生产纯模型回归。依据为[固定Smithay源码](https://github.com/Smithay/smithay/blob/a166cf4c/src/wayland/shell/xdg/mod.rs)及[xdg-shell协议](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)的ack/commit关联；freedesktop官方站本次访问被Anubis拒绝，未更改上游。

Debug修复版SHA-256为4a800fa0943b67c0a970d724323b6281ba4b1290ac9e46f006371106a09439ff，设备base.apk一致；同签覆盖安装保留数据，SDK6.1.9、1.0.47清单、本地testing来源及冻结overlay保持。70项window-model、78项Host窗口JVM、Rust格式及模块边界通过。一次独立geometry探针真实调整到1920×1080，恰好一次自主尺寸请求，正常关闭无升级；随后从正常应用中心入口重开Thunar，串行请求640×1080、728×1086、1100×700，末次之后7次实际Surface采样均1100×700且有效，PixelCopy文件列表与工具栏完整。该轮没有自主尺寸反向请求，也没有触发迟到序号拒绝日志，因此只证明正常路径和定向缩放稳定，尚不能独自证明原迟到分支已在真机命中或实体卡顿消失。

本次完整矩阵0次、自主geometry探针1个且已关闭，之后保留重开的Thunar供用户原场景复验，最多同时1个测试窗口。没有恢复输入监听或操作正文记录；暂不把操作迟缓全部归因于尺寸循环，等待头显原缩放与点击/滚动确认。

## 蓝牙触控板滚动诊断

2026-10-26，按用户要求在设置的“输入”（原KEYBOARD导航身份）加入触控板滚动速度减慢/加快/恢复默认按钮，中英文显示当前百分比，范围10%～200%、步长10%，默认100%。SettingsRepository沿用schemaVersion1，以linux.touchpadScrollPercent整数存储，旧配置不改写、非法类型/越界/非步长值按100读取；单飞及Mutex串行提交，保存失败不发布新倍率，保留未知字段和其它偏好。Application通过Provider Flow注入每个存活LinuxContainerActivity，在主线程缩放finger双轴连续距离，覆盖历史样本与旧比例轴，wheel/点击/拖动及锚点不变。没有输入监听器、额外Linux会话或应用特判。

主机105项app、79项window-host JVM及模块边界/Debug构建通过，覆盖设置并发、重开、非法值、失败保持和finger/wheel换算。最终真机预算：一次单Linux窗口与既有管理页配合验证按钮和实际滚动，完整窗口/GPU矩阵0次；只对必要Debug诊断入口修订后补覆盖安装，不清数据。PICO外部设置导航无法通过宿主窗口像素/Compose树访问，需用户先打开输入页面，再由现有shell受限管理页入口实际点击按钮；产品没有新增PICO接口或依赖，官方中文llms索引本次网络读取失败，复用6.1.9既有ManagementButton及SegmentControl。最终Debug已同签覆盖安装、保留rootfs/home，设备与本地APK SHA-256一致：fb6db5593d70bf1b00fea01447316178bb62a0586329dc881835e55a38846451。设置快照及一个正常应用中心入口打开的Linux窗口均实际读取到默认100%，有效Surface画面已确认。首次应用启动在目录尚未就绪时被拒绝；目录就绪后一次重试出窗，不以此故障修改输入代码。外部设置导航在普通Window截图及Compose树均不可达，已请求用户在头显打开“设置→输入”；当前页面按钮、非默认值实时应用和实际滚动距离尚未真机验证，保持待验证。默认100%未改，不以安装、字段值或主机测试代替页面/滚动验证；无完整矩阵或Release结论。shell受限touchpad_settings仅按需读取应用/窗口已应用百分比，touchpad-scroll仅为有界单次合成滚动，无输入样本监听。设备端自有请求与捕获文件已精确清理，测试原件仅在忽略目录tmp/touchpad-speed，普通文件管理器窗口保留供后续复验。

2026-10-26，用户确认触控板滑动问题已解决，同时反馈速度偏快。当前设备使用像素距离轴，Host仅按Surface/View尺寸换算，Native再换算Linux逻辑坐标，独立速度倍率等效1.0；尚无用户可调入口。传统滚轮的8单位/格不用于该触控板路径。本轮只核对参数并记录反馈，未改速度、重装或恢复监听；单击/按住拖动/滚轮扩展验收仍按原范围保持。

2026-10-26，用户报告蓝牙键盘触控板上下滑动在Linux应用中成为长按鼠标拖动。设备为PICO Swan、Android16/API36、PICO OS6.2.0，当前Debug及Spatial SDK BOM6.1.9；按用户本轮确认暂缓开发环境迁移，沿用既有可构建工具。不涉及Android Release。

原故障已定位：Android原生调试区用户确认可滚动，记录302条原始事件和702次Android滚动位置变化，位置最终为2869；同一EK810蓝牙键盘经过PICO虚拟设备投递为SOURCE_MOUSE、TOOL_TYPE_FINGER、classification=3（TWO_FINGER_SWIPE）、buttonState=0、pointerCount=1。双指滚动的DOWN没有轴值，MOVE携带AXIS_GESTURE_SCROLL_Y_DISTANCE及历史采样，UP/CANCEL可以没有轴值。正的滚动距离对应Android内容视口向下，与Wayland同号；合成触摸坐标向上移动，不能当作真实鼠标拖动位置。

用户随后在Thunar正常窗口复现拖拽，采集到10次classification=3的DOWN及72次MOVE；其中一组DOWN的eventTime=12046386，下一条实际转发为button=272、pressed=true，同一轮没有任何轴转发。既有代码在dispatchTouchEvent中只排除SOURCE_TOUCHPAD，直接把DOWN/MOVE翻译为BTN_LEFT及鼠标移动；手势解码只在dispatchGenericMotionEvent中调用，因此遗漏触摸分支中的已分类滚动。该证据确认公共Host输入路径的根因，不需要Thunar专属规则。

修复在触摸分支优先识别明确的两指滚动分类或滚动轴，并按deviceId/downTime追踪完整手势，轴为空的开始/结束也不会生成左键；滚动目标固定在手势开始位置，逐项转发历史时间与轴，motion/frame和axis/frame仍分开发送。Android像素滚动距离直接采用内容方向并换算为当前buffer单位；旧比例手指位移轴保持反向换算，普通鼠标滚轮保持刻度策略。实体点击/拖动与其它设备事件不继承滚动状态，失焦清理状态。用户随后确认滚动修复起效，同时报告明显卡顿；点击/拖动与鼠标滚轮扩展范围未单独确认，卡顿是否由监听造成尚未证明。最终修复版Debug SHA-256为258a1b561f49f56dee23382e66a0f916eebb5366b176738cc237e8f93c6d57ac，设备base.apk逐字节摘要相同；同签覆盖安装未卸载或清数据，Thunar经正常应用中心入口重新打开并取得800×646有效Surface与文件系统实际像素。该入口命令回执为TimedOut，但实际进程及画面已确认，不将命令回执单独作为启动结果。当前固件incremental为20261022070807，系统显示版本6.2.0。

官方依据：[Android MotionEvent](https://developer.android.com/reference/android/view/MotionEvent)定义CLASSIFICATION_TWO_FINGER_SWIPE、滚动距离轴及历史采样；[InputDevice](https://developer.android.com/reference/android/view/InputDevice)明确触控板事件通常仅携带SOURCE_MOUSE，不能仅凭来源区分点击与手势。2026-10-26读取[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)与[窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)，语料声明OS6.1；本轮会话未提供PICO专项skill，窗口沿用项目已有Planar自定义Activity注册方式，不从语料推导OS6.2实际输入行为。

诊断阶段曾使用独立Android原生滚动区和有界Debug监听，在主线程采集原始事件并记录实际转发；1920×1200实际PixelCopy与实体事件采集通过。诊断版SHA-256为ceec11948aa0caa895aa24ea84053e5e545ad7289b358fd1dd6c04118053fe72，含监听的修复版构建、429项Android JVM测试（含4项手势状态回归）及模块边界通过；均匹配现有1.0.47清单、tabby-profile-20261026-r1本地testing与冻结overlay，不替换应用包。

按用户要求移除监听后自行体验，已删除本轮调试Activity、容器、Provider入口、全部原始/转发观察回调，以及LinuxContainerActivity逐事件指针诊断日志；保留两指手势识别、固定滚动目标、历史采样、方向和坐标换算修复。监听具有逐事件轴枚举、JSON序列化及界面刷新开销，但未做性能归因或量化对照。无监听Debug构建、78项窗口模块JVM测试、模块边界、TODO与差异检查通过；最终DEX无诊断Activity、监听器与调试Provider方法字符串。APK SHA-256为2c643791fb45339657bb7257166fa42d7d0def0ab7c81d77a551572a37f9bfb7，设备base.apk摘要一致，同签覆盖安装并启动管理页，未卸载或清数据。本轮没有自动操作Linux窗口或进行输入/性能复测，流畅性由用户体验，不能把监听移除或主机检查写为性能通过。

本轮预算：完整窗口矩阵0次、独立调试窗口最多1个；先一次实体手势复现，定位后一次针对性复验，独立应用用例按就绪/操作/取证/清理串行进行。达到证据阈值即停止；不得以注入模拟替代蓝牙触控板原故障复验。

## Tabby安装默认配置的真实事务

2026-10-28，用户明确要求将serial黑名单追加放入安装包，并已保存关闭原Tabby。新修订1.0.238-5仅增加声明式用户默认配置、固定助手和libalpm安装/升级后钩子，不改官方程序、JavaScript或原生依赖文件；硬件串口功能默认关闭，本地终端及SSH保留。具体供给与策略见[安装默认配置](../../AppCenterServer/docs/tabby-validation.md#修订5的安装默认配置)，不是PRoot过滤或伪造设备结果。

正常Debug客户端1.0.50、签名供给tabby-defaults-20261028-r1已通过真实应用中心update安装，事务Completed且reindexFailed=false。APK SHA-256为b7a5a0f2bf6829037a95865c90d54f5fc6a718ee5d719bfda355dccc65a876b7，签署前后1155项非签名成员一致，沿用现有Debug证书。原rootfs/home目录inode、主程序与三份JS摘要保持；实际包版本1.0.238-5、共享入口1.0.50-1、python-yaml6.0.3-2及libyaml0.2.5-3核对，安装助手hash与版本锁一致。

没有手工追加当前配置。真实PostTransaction动作后，原config.yaml的serial黑名单恰好一项，其它黑名单与非目标配置指纹保持，一次性标记由应用UID拥有；只在忽略目录保留整体指纹和布尔断言，不导出配置/凭据正文。普通Guest UID1000进一步使用已安装生产助手，在独立临时HOME验证新配置、合并、私有权限及用户重新启用后的保留，共9项全通过；临时文件已精确清理。主机8项配置、20项厂商、35项配方及3项共享浏览器检查通过，浏览器另7项因环境跳过，不作为ARM证据。

正常应用中心入口打开同一原配置，单个2085×1350 Tabby窗口Focused、Surface有效且contentReady，启动观察未发现udevadm；修正后的被动观察按实际进程名归一化并持续覆盖后续按钮操作。用户真实“＋/配置与连接”回执待验，P6.3-039-I05仍开放，P6-026的公共性能研究不因应用默认功能取舍而完成；完整应用审核、GPU、硬件串口与Android Release不在本轮范围。证据保留于忽略目录tmp/tabby-enumeration-origin，未提交或push。

## 启动恢复误清理新建会话

2026-10-27，性能诊断后的环境准备出现PREPARE_FAILED，应用中心返回Rejected:SESSION。新增只读核对确认，连续多轮日志顺序为session_state starting→RUNNING→supervisor_recovery(prevState=RUNNING)，之后模型报告STOPPED而实际PRoot仍被当前进程持有。InitialApplications的清单与主机测试通过，平台完成标记尚未产生；没有删除标记或伪造准备成功，也未修改应用包。

根因在SpatialApplication新增自动准备与异步onAppStartRecovery并发：前者可以先启动Linux，后者重新读取已经被新会话覆盖的持久化状态，误当成旧进程遗留，执行onStopped及控制socket清理。接着startSession因已有进程而拒绝重建，会话模型、进程和socket不一致，阻塞环境准备和新应用启动。该竞态有真机顺序与代码共同证据，不能用它代替独立确认的19秒udev查询成本。

修复由RuntimeSupervisor及状态机承担：actor在首次prepareStartLocked前执行启动恢复；恢复在当前进程中仅处理一次，已拥有进程时不清理；异步迟到的启动回调不再重读新会话的状态文件。JVM覆盖三种旧活动状态、当前STARTING/RUNNING句柄、重复回调及STOPPED/FAILED启动；模块回归已通过。Debug增加shell受限session_recovery_probe用于最终实机验证重复回调不会改变状态、控制socket或PRoot，Release不含该入口。

最终正常Debug已同签保留数据安装，APK SHA-256为b5949afa53bdebf2ab5ff919e3e0f8f80aa2b8f7d17900f7c6cb7bf98fe77804，签署前后1155项非签名成员一致；环境准备SUCCEEDED、rootfs READY，应用中心正常打开官方Tabby，单个2085×1350窗口Focused、Surface有效且contentReady。两次迟到恢复均保持RUNNING，Guest数不变，同一PRoot PID和控制socket inode；rootfs/home目录inode及官方Tabby主程序、三份JS摘要均保持。90项runtime-supervisor JVM及最终普通Guest的50项ARM生命周期通过，P6-027完成。

最终PRoot源码与全部登记补丁1～11匹配，完整ELF SHA-256仍为358ed1b6640871b06e94acb7620bf1cbed2fbaa3f2d6a8c64c608b65862dad57，实际运行ELF与APK匹配；所有本轮信号、等待、性能提示、采样和固定地址gate已移除，未携带实验预加载库。无其它udevadm时，最终原命令仍19.938秒、退出1、相同343条错误，原卡顿P6-026/I05独立开放；不能用此启动修复或出窗宣称查询提速。设备专有探针与结果已精确清理，取证材料在忽略目录tmp/proot-sysfs-accelerator/final；Android Release不在本轮范围。

## 设备枚举调用数量来源

2026-10-27，用户要求先解释为何新建标签涉及约54万次追踪，继续保持官方Tabby1.0.238-1及最终正常Debug不变。需区分三个量：此前542283次恢复/停点来自独立原命令的一轮目标进程，不是直接测得一次按钮的总量；应用静态调用链、独立命令调用来源与真实单击创建的扫描次数分别取证，不将前两者替代第三者。

核对原官方payload摘要后，只读确认顶部加号的ButtonProvider.click调用TerminalService.openTab()，未传profile时getDefaultProfile()先等待ProfilesService.getProfiles()；其默认includeBuiltin=true，通过Promise.all等待所有启用的provider。串口provider等待SerialService.listPorts()，bindings-cpp11.0.3的linuxList执行原命令udevadm info -e，随后在输出解析中筛选串口；getProfiles本身没有请求合并或结果缓存。该流程解释新建默认终端为何带入全设备查询，但静态代码不能证明当前实体点击仅执行一次处理器，也不能推断每次设置操作都会触发扫描。应用包、配置、依赖和交互保持原样。

官方[systemd v262枚举实现](https://github.com/systemd/systemd/blob/v262/src/libsystemd/sd-device/device-enumerator.c)扫描/sys/bus与/sys/class，创建设备并补充父设备；[sd-device实现](https://github.com/systemd/systemd/blob/v262/src/libsystemd/sd-device/sd-device.c)为设备路径、父对象及uevent属性进行路径核实；[chase实现](https://github.com/systemd/systemd/blob/v262/src/basic/chase.c)在需要返回规范路径时逐段打开O_PATH FD、调用statx并处理链接/父目录，多个设备会重复走共同祖先。[xstatx_full实现](https://github.com/systemd/systemd/blob/v262/src/basic/stat-util.c)一次调用statx，失败即返回负错误，没有在此处进行超时重试。上述资料通过官方固定tag下载到项目tmp核对；浏览工具缓存失败未作内容证据。

在现有单会话、普通Guest下进行两次独立只读诊断，无新GUI、APK覆盖或产品代码修改。第一轮仅给独立udevadm子命令设置自有计数库，statx透传原参数/结果/errno；FD目标只在内存分类与哈希计数，不保存路径、枚举正文或输入。125155次statx全部为空路径FD查询，mask均20745，约11211个不同目标、4207个目标被重复访问，最大单目标20020次；其中/sys为20020次、/为16315次、/sys/devices为16310次。全部调用来自已安装libsystemd-shared-262-1.so的xstatx_full。与前样本125125次的微小差异不据此判断回归，设备树可能动态变化；5065次EACCES及原343条错误分类保留。为获取分类额外逐次读取FD链接，35.668秒含显著探针成本，不能作为产品耗时或提速对照。

第二轮只采样每128次statx的调用栈，不读取FD链接；共125155次调用、978个样本。设备初始路径解析383个、父设备查找281个、uevent/子系统读取313个、配置路径1个，均经过chaseat→xstatx_full。此轮22.573秒、退出1、相同343条错误；抽样不是精确分项总数。结合前轮PRoot停点，openat入口125656、statx入口/出口250250、close入口125561共501467次，占542283次约92.47%，其余主要为faccessat与readlinkat。数量主要由设备枚举的逐段路径解析及共同祖先重复访问产生，目前没有证据将它归因于PRoot异常重放循环或固定超时重试。

真实单击关联的初版进程观察无效：目标Android的ps把不可读命令行回退为带方括号的进程名，旧逻辑仅匹配udevadm而漏掉[udevadm]；不得将旧结果当作没有查询。用户在旧窗口结束后回复已新建，未取得这次单击对应的扫描次数。现已归一化名称并与6个Tabby进程的/proc/comm校准，再启动一个已知独立udevadm诊断子进程、3秒后只结束该自有子进程，采样成功捕获相同PID、info/-e参数和无Tabby的父链。修正观察仅记录数字PID、祖先角色、已知参数及调度计数，等待实体单击；已知诊断PID必须从按钮计数排除。独立诊断结束后清理专有缓存，不向正常Tabby注入库。后续仍须确认一次实体操作创建几轮查询，保留应用原字节，再决定公共运行时修复；本轮只定位调用数量来源，不将当前约20秒卡顿或P6-026/I05标为解决。Android Release、串口权限及完整图形审核不在范围内，详细计数与工具仅留在忽略目录tmp/tabby-enumeration-origin。

## 串口发现功能取舍与适配可行性

2026-10-27，用户进一步要求评估重查询的用途、修改应用包或SpatialStudio按应用跳过是否可行。本轮范围是方案分析，没有更改应用包、用户配置、系统库或运行时过滤，既有卡顿仍开放；此前禁止擅改应用的约束不据此扩展为已批准任一功能损失。

固定官方[串口provider](https://github.com/Eugeny/tabby/blob/v1.0.238/tabby-serial/src/profiles.ts)的getBuiltinProfiles把listPorts结果转换为自动发现的串口连接卡片；串口配置页和未指定端口的串口连接亦可调用listPorts。本地终端和SSH不消费这些硬件枚举结果，默认配置获取却通过所有启用provider间接等待它。禁用这项发现不会消除PRoot固有成本，而是让普通终端/SSH路径不再发起不相关扫描；即时响应仍须实际按钮测量，不从微基准推算承诺。

原版[插件管理组件](https://github.com/Eugeny/tabby/blob/v1.0.238/tabby-plugin-manager/src/components/pluginsSettingsTab.component.ts)提供disablePlugin，将plugin.name加入pluginBlacklist、保存并要求重启；FORCE_ENABLE只含核心、设置、Electron/Web及插件管理器，不含tabby-serial。插件解析将tabby-前缀剥离，serial是对应标识；core.enabledServices依同一黑名单排除provider。因而无需串口时可通过原版设置→插件禁用serial，保留本地终端与SSH模块，代价是Tabby串口连接功能不可用；此结论来自已校验官方payload与固定tag代码，尚未在用户配置中应用或完成此项按钮复验。

需要保留串口时，应用侧可评估两类补丁：一是把扫描移到明确进入串口选择/刷新时，普通新建终端及通用配置列表不等待硬件枚举，明确调整自动发现卡片出现的时机；二是让串口发现只查询tty子系统，保留真实udev和原解析器，并验证其接受的端口类别、属性、热插拔和权限结果。[udevadm官方语义](https://www.freedesktop.org/software/systemd/man/latest/udevadm.html)支持export-db的subsystem-match；此前目标设备独立tty限定命令约0.619秒属于可行性证据，不代表当前原包已修复或实体串口可用。只优化本地getDefaultProfile仍不能解决通用配置选择器等待，不能作为两处原故障的完整方案。

SpatialStudio层面可以设计显式、可撤销且按稳定应用/版本身份匹配的兼容配置，通过应用已有开关禁用不需要的串口功能；当前尚无该项产品配置。直接按进程名截断statx或全设备查询无法识别应用的功能意图，会影响同进程其它文件操作或其终端中用户手动发起的同名命令；拒绝执行仍需明确功能状态和真实错误，不能伪造成功或设备列表。应用层配置能表达串口功能取舍，比系统调用层猜测更精确；本轮未增加特判、默认禁用或应用修订，后续取舍须对应本地/SSH与串口的独立实际验证。

## PRoot高频停点与调度复核

2026-10-27，继续排查官方Tabby1.0.238-1“配置与连接”长等待，单PRoot/Smithay，未修改应用、udevadm、依赖或交互。目标内核实测为6.12.58-android16-6-maybe-dirty-4k；同族[AOSP android16-6.12等待实现](https://android.googlesource.com/kernel/common/+/refs/heads/android16-6.12/kernel/exit.c)区分按PID的直接查找与全局孩子/ptrace任务遍历，但源码结构不能单独证明目标固件的具体耗时占比。

新增按PID、调用种类及入口/出口的1/128 CPU采样，保留次数、数字PID、公开系统调用名称与CPU，不记录参数、路径或内容。原命令18.903秒、退出1、同343行权限错误；目标约542283次恢复、542279次寄存器读取，其中openat入口125656次、close入口125561次、statx入口/出口各125125次、faccessat入口10919次、readlinkat入口/出口各9023次。采样估计openat翻译1.981秒、close处理0.470秒（内含管道检查0.368秒）、statx入口0.298/出口0.375秒、恢复3.206秒及寄存器读取0.538秒。函数成本有嵌套且采样/频率影响估计，不能直接相加或作为稳定性能结论；管道检查不是整个长等待的主因。

无其它udevadm时，nice=0与仅诊断期间将PRoot/查询调至-4分别26.612/26.206秒，结果和错误类别相同，未取得明显收益并恢复原值。另一次26.737秒查询的子进程CPU7.354秒、运行队列等待3.842秒；PRoot主线程同期CPU14.812秒、运行队列等待3.403秒。两者运行队列等待可能重叠，PRoot计数也包括同时期其它Guest任务，不能相加为目标净开销；证据仍支持实际执行成本主导，不能将全部墙钟解释为某个固定超时。

独立亲和性对照仅固定PRoot至允许CPU之一需29.337秒，两者同核18.208秒；均退出1且343行错误，精确恢复原掩码。没有证明全局绑核是安全默认值，也不能忽略其它Linux工作负载。实际Host所有线程与PRoot均为foreground、允许CPU0～3、uclamp 0～1024；尝试扩大PRoot掩码至online范围后有效掩码仍为0～3，受系统范围约束，随后恢复。对PRoot性能下限512的诊断请求返回EPERM，未修改系统策略；[内核uclamp文档](https://docs.kernel.org/scheduler/sched-util-clamp.html)描述机制，不代表本UID有设置权。

用户确认持续佩戴且窗口可见后，前后PICO均报告Visible，原命令仍19.002秒、相同343行错误；查询CPU5.205秒，PRoot同期CPU11.650秒，Host/PRoot的foreground组和CPU0～3一致。此前后台样本的较长耗时不能直接用作前台性能基准，本次没有发现Host已提升而PRoot遗漏的证据；源码与计数也不能把旧0～3的受控微基准限制误当作未受控的CPU分配事实。

为验证全局waitpid扫描是否值得优化，独立诊断候选通过SIGCHLD提示按PID读取状态，并按毫秒级预算清扫合并信号遗漏的待处理状态，空闲时不周期唤醒；未改变Guest信号或内核拒绝。完整主机保护回归及三种模式各50项生命周期通过，新增32休眠线程、8个同步退出子进程、并发系统调用与64轮IPC的115项公平性夹具亦通过。真机原查询仍21.973秒；等待函数抽样CPU约5.841微秒，相较此前3.770微秒没有取得净收益，候选已撤回且不登记产品补丁。日志恰好滚动过，计数依据按顺序过滤合并三份会话日志，不能将当前文件缺失的全局行当作零调用。

Android performance_hint服务存在。首次性能提示探针过早发送SIGPWR，导致诊断PRoot退出158，该次作废；加相同PID的处理器就绪回执后补测一次，公开NDK API成功创建/关闭自身主线程会话，preferredUpdateRate为16666666ns。修复下述独立启动竞态并待默认环境准备成功后，关闭/开启/关闭对照分别21.320/21.444/22.138秒，均退出1、相同343条错误、无其它查询；有效频率和uclamp未见提升。三次窗口可见状态不同，不能作严格统计基准；至少没有观察到提速，不据会话创建或2122次成功报告宣称收益，候选撤回。会话关闭、nice/亲和性恢复，所有信号、采样与提示代码已从产品源码撤回。

独立FD查询原型进一步验证减少停点的因果效果：只在独立诊断udevadm子进程使用自有实验库，未向Tabby注入库，未改应用、系统库或查询参数。仅对已打开sysfs FD的AT_EMPTY_PATH statx调用，从固定诊断stub执行原生调用，并保留虚拟身份处理；PRoot仅该stub的statx不请求追踪，其它宿主/客户端内核过滤器仍由内核裁决，设计依据见[seccomp过滤叠加语义](https://docs.kernel.org/userspace-api/seccomp_filter.html)与[statx FD查询](https://man7.org/linux/man-pages/man2/statx.2.html)。独立ARM夹具9项通过，包括字段逐字节比较、非法flags/mask/FD以及客户端按FD参数拒绝和保留数据的SIGSYS；2000次查询普通0.131867秒、4000次主动切换，实验路径0.009127秒、零主动切换。

同一诊断版本的完整原命令观察/加速各一轮分别19.400/13.374秒，约31%下降；总statx均125125次、适用108803次、成功120061次、EACCES5064次、目录116101次，退出1及343条权限错误分类完全一致。这是单轮因果可行性证据，不是稳定产品收益或原按钮复验，仍有约13秒成本；固定地址stub和libc包装尚未形成正式共享ABI，未覆盖所有扩展、绑定与IP相关客户端策略，故不登记产品补丁或默认LD_PRELOAD。实验库仅在子命令独立环境生效，结束后子命令退出、设备专有缓存删除，过滤器诊断改动已撤回，最终正常Debug保留既有补丁1～11及会话恢复修复。

原卡顿与应用审核继续开放；当前诊断仅收敛成本与候选，不写为修复完成。正常Debug中的CPU采样、实验等待与提示代码已清理，最终复核见启动恢复修复，调用数量来源见上一节；材料位于忽略目录tmp/proot-syscall-profile，完整GPU/窗口矩阵和Android Release仍不在本轮范围。

## PRoot逐进程计数与退出对象回收优化

2026-10-27，继续定位原Tabby“配置与连接”及新建标签长等待，保持官方1.0.238-1主程序、三份公开JS和依赖不变。当前锁定termux/proot v5.1.107.90；依据[PRoot官方机制说明](https://proot-me.github.io/)和现有三方对照，继续在共享运行环境分解CPU，而非改变应用设备发现、交互或权限结果。预算为同一窗口内逐进程采样、一个候选对照及最终无计数Debug复核；未启动额外诊断GUI或完整GPU/窗口矩阵。

临时计数仅在SIGURG起止窗口启用，以约1/128抽样的CLOCK_THREAD_CPUTIME_ID测量回收、PID查找、事件处理、翻译、恢复和waitpid。每行只含数字PID、次数、CPU与固定角色白名单；角色来自tracee->exe，未记录真实路径、命令正文、输入或终端内容。含子调用的事件处理/翻译不能相加，抽样时钟及频率变化也会影响估计，不能视为精确CPU账单。外部/proc/PID/exe指向Guest loader，不能用它识别实际Guest程序；该识别方法未用于结论。

未改回收逻辑的两次原命令分别23.705/23.195秒后退出1，均为相同343行脱敏权限错误。目标进程每次约542285个事件；会话分别1266351/1203280个事件，另有同属udev白名单组的进程产生约50万次、或合计约58万次事件。该组包括udevadm/systemd-udevd；数字证明存在大量并发udev负载，不据此推定各个后台进程的完整参数或来源。第二次所谓稳态前的1.5秒样本仍有88973个事件，实际并不空闲，因此不能将整会话CPU当作目标查询净开销，也不能用这两次差值计算修复收益。

发现的确定冗余位于free_terminated_tracees：无论是否有退出对象，每个事件后都遍历所有tracee。扫描前后约86～89个对象时，回收检查平均抽样CPU约1.26～1.52微秒，按事件数估计会话累计约1.51～1.92秒。补丁0011仅在terminate_tracee置位后才执行原安全点回收，并在遍历前清除标志，确保析构回调产生的新退出会重新触发；对象析构、Guest ptrace僵尸通知、内核结果与调度优先级保持。标记写入只发生在主事件处理路径，不从信号处理器修改，不引入缓存、忙轮询或应用名称特判。

带采样候选在约113～119个对象时，回收检查平均约0.587微秒，649361个事件估计累计0.381秒，证明此热路径避免了逐事件全表遍历。目标查询仍20.971秒、退出1、343行错误，约542283个目标事件；会话并发负载少于前两次，查询子进程CPU也变化，故不能将墙钟差值归因于补丁或宣称原卡顿解决。后续白名单参数观察只保留info/-e/--debug标记，当时仅目标查询仍存活；未扩大为读取用户命令或连接配置。

完整主机保护回归通过，包含SIGSYS、namespace、memfd、statx、目录FD与宿主/客户端过滤语义；新生命周期夹具在原生、加速与纯ptrace分别50项通过，覆盖线程、fork、信号退出、exec和Guest ptrace退出通知。初版停止后由父进程发送信号的夹具在旧版本也不符合假设，未作为本补丁回归或修复证据；信号退出现以子进程自行SIGKILL独立检查，不把该诊断变化宣称为另一个产品问题解决。

最终无计数Debug已同签覆盖安装，保留rootfs/home；APK SHA-256为0cac06f7f8c6039132e4cd45b46074b7ca84154559c6a0ded1faaddb8e792354，1155项非签名成员在签署前后相同。正式PRoot完整ELF SHA-256为358ed1b6640871b06e94acb7620bf1cbed2fbaa3f2d6a8c64c608b65862dad57、Build ID为19641398795ceacc2e58ae52061c39dd213adfa7；设备实际运行ELF与APK内剥离产物摘要一致。主机源码与全部登记补丁一致，临时头文件、CPU计时、SIGURG切换与PROOT_COST/PROOT_TIMING字符串已从有效源码和APK移除；设备临时入口、脚本、二进制与结果目录精确清理，未更改亲和性、nice、cgroup、权限或Tabby包。

最终普通Guest UID1000运行相同ARM生命周期夹具，50项全部通过。应用中心正常入口启动官方Tabby后，等待已有udevadm进程全部结束约39.51秒，再执行一次原命令；查询前后其它udevadm数均为0，仍22.158秒后退出1、相同343行权限错误，子进程CPU为用户0.520/系统6.824秒。这个结果排除了持续并发udevadm是唯一原因，但不证明剩余每个事件已最优；原长等待仍未解决，不能把回收检查提速或窗口contentReady当作原操作通过。

进一步核对停点来源：当前核心open/openat默认只需入口，兼容旧内核的kompat扩展不是产品启动参数；不能靠删除它的退出请求解决当前问题。close入口用于auxv描述符生命周期追踪，statx退出用于真实字段及虚拟身份/硬链接处理；直接删停点会破坏已有语义，未据此改过滤器、绕过保护或伪造返回。这次只交付已验证的回收冗余修复，安全减少主要系统调用成本仍待进一步实现与原按钮复验。

最终设备Tabby主程序和三份公开JS摘要全部与原官方载荷匹配，单个2085×1350窗口Surface有效、contentReady；结束时不可见，未声称本轮完成头显按钮体验。诊断材料仅保留忽略目录tmp/proot-process-cost；原卡顿及应用审核保持开放，完整GPU/窗口矩阵与Android Release不在本轮范围。

## PRoot目录FD单叶项原生打开

2026-10-27，保持原版Tabby1.0.238-1及清单1.0.46，继续排查设备发现长等待。一次独立只读观察只在诊断udevadm --debug info -e进程转发open/open64/openat/openat64，捕获108884次目录FD相对打开，全部带O_PATH、其中8760次带O_DIRECTORY；1/128的FD基路径深度采样只保留数字。仍为相同343行脱敏权限错误；观察增加了元数据查询，不当成无观察性能样本，未向Tabby加载库或改动调用。

实际确认一项PRoot实现缺陷：它把相对FD路径重新展开，从根检查祖先，祖先搜索权限撤销时错误地阻止仍合法的目录FD操作。按[openat契约](https://man7.org/linux/man-pages/man2/openat.2.html)和[路径解析规则](https://man7.org/linux/man-pages/man7/path_resolution.7.html)，内核应从传入FD开始。旧目标Debug的14项检查失败1项，正是已打开目录FD下普通文件的合法打开；不是缺少内核权限，也不应靠改应用处理。

有效补丁0010-preserve-nofollow-dirfd-leaf.patch仅在完整翻译报EACCES、ENOENT或ENOTDIR时，尝试恢复严格限定的非root、单叶项、O_PATH与O_NOFOLLOW目录FD调用。所有扩展必须显式允许，并检查当前绑定仍指向同一原生目标；未知扩展、点/点点、多级/跟随路径、绑定重定向及既有特殊文件路由继续使用完整翻译。没有通用默认快路径、元数据缓存、应用名称特判或结果替换；成功恢复后仍由内核执行真实openat并返回结果。恢复函数标记cold/noinline，正常翻译成功时不进入。

HOST_PATH/TRANSLATED_PATH及硬链接/挂载信息重定向保留；普通路径无法检查时，硬链接检查才借助/proc中的当前目录FD锚定路径。隐藏硬链接链已识别却无法解析时退回原完整算法，不能泄漏为普通软链接FD。回调上下文只在一次同步通知内有效，不跨关闭、进程或FD复用保存。虚拟root保持原算法；root与隐藏硬链接同时遇到祖先权限撤销的旧类型差异未修复，root模式不纳入该新增非root断言，不能据本补丁宣称全部FD错误语义闭合。

曾试验把该路径作为常规优化，但未证实净收益，已撤回这一默认用法。两次原命令基线22.100/21.665秒，候选各版仍约19.9～24.1秒并保留相同343行权限错误；查询子进程CPU虽从约7.5秒降至约4.5～5.0秒，带/proc查询版本的PRoot整体CPU增量约18～20秒。不同窗口未控制频率、温度及其它Guest活动，不能量化成本转移或稳定回退比例；足够明确的是没有证明能消除长等待，因此不把它发布为性能修复。

新增主机59项覆盖原生、加速、普通ptrace、虚拟root回退、文件/目录绑定、软硬链接、坏FD、非目录FD、点与多级路径及真实EACCES/ENOSYS；原有信号、namespace、memfd、客户端/宿主策略与61项statx回归均通过。最终收窄版目标Debug15项全通过，旧14项中祖先路径失败消失；原命令仍需20.417秒后退出1，保留343行相同权限错误，查询子进程CPU4.675秒、整个PRoot的CPU增量19.15秒。PRoot计数包含同会话其它Guest活动，不能与该子进程直接求和作为目标命令净开销，也不作相对基线的统计提速结论。P6-024仅闭合已证实的FD语义修复，原卡顿I05继续开放，不重复要求用户确认已知长等待。

构建还遇到既有媒体脚本的ELF管道校验误判：真实AArch64文件被报成架构错误；保留llvm-readelf入口别名的40次对照中旧管道4次退出74，新完整读取header后匹配成功，架构与对齐断言保留，最终Debug构建通过。早期解析工具symlink后改变argv0的20次对照无效，已作废，不用于结论。媒体源码、配置与应用包未改，这项构建修复不算运行时性能收益。

交付Debug APK SHA-256为93f255ac204a556994df5b98cd6ea828d12f8fc9280dad112b963cae81a987ca，既有证书签署前后707份非签名成员保持，保留数据覆盖成功；106项app、82项目录及模块边界通过。PRoot未剥离产物SHA-256为a3b2807d9c05221ec76e9c5c386019b7d6f80e27569245d57459413dee906769，BuildId为77c070844db41c9c89796fae2052cb71c9103436；设备实际运行ELF与APK内剥离产物摘要一致，单PRoot已核对。补丁SHA-256为b3b38e6ff33483e498ab6d40fb88d1a4c0470c8ad7b28aad077ea0cb95537386。原Tabby主程序及三份JS再次逐项匹配官方，正常入口唯一2085×1350窗口contentReady；不据此升级GPU或完整应用审核结论。

本轮为必要候选及交付版逐次覆盖Debug并从正常入口恢复原Tabby，最多一个正常应用窗口，没有诊断GUI或短时批量开窗；保留单PRoot/Smithay、rootfs、home和用户配置。设备观察库与LD_PRELOAD仅属独立诊断进程，结束后精确清理。完整GPU/窗口矩阵、长稳功耗及Android Release未安排。

## Tabby文件查询的原生与最小追踪对照

2026-10-27，按用户要求实施同一真机、真实应用UID及SELinux域下的耗时判断，保持官方Tabby1.0.238-1及原签名供给，未修改应用、依赖或交互。新增Debug专用syscall_cost/syscall_cost_ptrace入口与scripts/proot_syscall_cost_gate.py，将同一C源码分别编为Android与静态Linux AArch64程序，通过原单PRoot会话运行Guest版本；最小追踪器只是一个有界对照程序，不建立第二个PRoot会话。所有循环仅执行固定只读系统调用，不输出文件正文、查询路径或用户输入；临时CPU范围限制只作用于独立探针进程，其退出后结束，不修改宿主、PRoot或其它Guest的亲和性。

首样实际UID/SELinux相同，但CPU范围不同；补齐范围控制后又发现短时top-app与foreground差异，这两组均没有作为有效耗时倍率。最终入口逐项核对真实UID、SELinux、允许CPU、nice、cpu/cpuset分组及全部成功/错误结果，任一不一致即失败，不自动重跑。最终三个对照均为相同top-app组、nice0及相同四个允许CPU；这只是一个诊断窗口内的因果对照，未控制温度/频率，也未覆盖长稳或其它应用共存，不作为统计性能Gate。

最小追踪器只在openat/close进入时停止，在statx进入/退出时停止，读取寄存器及成功statx缓冲区后原样恢复执行，不翻译路径、不替换返回值、不关闭保护。最终每项20000次的结果如下；最小追踪器共140008个停点，循环外的8个停点属于探针自己的元数据读取。

| 调用 | 原生秒 | 最小ptrace秒 | PRoot秒 | 最小/PRoot主动切换数 |
|---|---:|---:|---:|---:|
| getpid | 0.0042 | 0.0066 | 0.0058 | 0/0 |
| openat目录→statx空路径FD→close | 0.0489 | 2.6110 | 3.1670 | 80000/80000 |
| 同一已打开目录FD的statx | 0.0098 | 1.2274 | 1.3352 | 40000/40000 |
| 打开受限uevent，原样返回EACCES | 0.1406 | 0.7900 | 1.6999 | 20000/20000 |

前一有效窗口的目录组合为原生0.0396秒、最小追踪2.1254秒、PRoot2.2277秒；单FD查询为0.0074/1.0193/0.9714秒。跨窗口变动说明不能把单次PRoot与最小追踪差值当成稳定可优化比例；两个窗口都支持大量停顿/唤醒是高频目录FD查询的主要额外成本。getpid不被过滤，未出现相应停顿，不能据此认定seccomp加速整体失效。受限读取在三个版本都为20000次真实EACCES，权限错误与耗时分别成立。ptrace机制依据[Linux官方手册](https://man7.org/linux/man-pages/man2/ptrace.2.html)，statx空路径FD依据[statx契约](https://man7.org/linux/man-pages/man2/statx.2.html)。本轮未取得完整原版udevadm的无PRoot基线，不能把该微基准倍率直接乘成原扫描的净额外时间。

额外候选仅尝试在完整翻译及扩展通知之后，对字节完全相同的路径省去栈复制与寄存器改写；主机完整安全/语义回归通过。但真实原命令基线25.513秒、候选24.847秒，同为343行权限错误，子进程CPU6.859/7.039秒、PRoot13.56/13.82秒，没有支持有效CPU收益。微基准也未显示一致改善，候选已从有效源码、补丁目录及设备PRoot撤回，诊断差异只留忽略目录。不以这不到一秒的单次差值宣称优化成功。

当前保留的产品PRoot仍为补丁0001～0009，未剥离构建产物SHA-256为87b7a932c0ad5f8830fdb2ab912e29316f003f5039892cb83b78a42e75e756cc；APK内经AGP剥离后的SHA-256为875ed8f210b3f87aef48b8af6b5145f49e86dcb06a3a42ee6bf89dbfc10611e9，两者BuildId同为bac5c3b9252cf2d1a8f5498950206a88a38fbcf9。最终Debug APK SHA-256为06630d89258f330cdd53ba59556daac460f9f784111b521b04145e9ee62662fc，既有Debug证书及707份非签名成员核对、保留数据覆盖安装、105项app/82项目录测试和模块边界通过。新增诊断程序只进入Debug，固定命令、固定次数、30秒子进程上限，只允许shell显式调用；没有默认监控、事件监听或运行时采样开销。

复现入口为python3 scripts/proot_syscall_cost_gate.py，执行一次三方对照，无Linux图形窗口；结果写入忽略的tmp/proot-syscall-cost目录，设备夹具与本地临时源码/二进制在finally清理。最终统一入口已通过，原Tabby主程序与三份JS在候选扫描后仍逐项匹配官方；数据、权限及签名供给保持，Android Release未安排。

收尾从应用中心正常打开原版Tabby，观察到唯一2085×1350窗口及contentReady；主程序与三份JS再次全部匹配官方。没有注入用户窗口、记录SSH正文或重设配置；这只证明正常入口与内容就绪，不代表原长等待消失。

结论：此前statx语义缺陷已修复，但尚未找到能消除原长等待的新增实现修复；大量设备扫描调用被ptrace机制放大的证据已经成立。性能责任仍由SpatialStudio共享运行环境继续跟踪，不能把全部开销直接判为额外超时、Host可见性错误或Tabby代码问题；进一步优化须证明能安全减少追踪/翻译成本，并通过原操作复验。原卡顿及应用审核仍开放，不把本轮测量完成写成问题已解决。

## PRoot statx结果保留与重复路径查询修复

2026-10-27，继续核对高频调用后确认了PRoot实现缺陷，而非只停留在架构耗时判断：固定源码的handle_statx_syscall在普通statx返回任意错误后再次执行stat/lstat，能把非法flags或保留mask的EINVAL改成成功；成功目录的FD查询也在内核完成后重新解析路径，AT_FDCWD加空路径会被错误反查为FD并报EBADF。目标设备原版16项契约检查实际失败4项，涵盖路径非法flags、保留mask、目录相对非法flags和空路径当前目录。补充原生Linux对照确认，带AT_EMPTY_PATH的非法flags可能被内核FD快速路径忽略，不能套用相同EINVAL断言；有效失败用例使用非空路径，早先FD空路径观测不作为独立缺陷证明。

修复由SpatialStudio所用PRoot统一承担，补丁0009-preserve-native-statx-results.patch固定SHA-256为09644edd57a4123f13a050ee9c6d00fa689e348ac6cd575b56e6acd61b10156f。已完成的普通statx内核错误直接保留，不再用另一个查询替代；成功结果保留真实字段，目录仍经过虚拟UID/GID回调，但不再为link2symlink反查路径，普通文件使用进入阶段已翻译的路径并保留硬链接计数。显式SIGSYS兼容路径独立保留，校验非法参数、支持AT_FDCWD空路径，stat无法提供的出生时间不再以ctime伪造，设备号依据真实stat数据填写。真实权限、内核seccomp和既有保护不改变，不按应用名称特判。依据为[statx手册](https://man7.org/linux/man-pages/man2/statx.2.html)的真实返回值、错误和有效字段契约。

主机完整PRoot回归通过：原生、加速、普通ptrace的信号、namespace、memfd及策略检查，继承宿主策略与TRAP优先级均通过；新增statx用例在原生/加速各16项、ptrace14项、宿主陷阱兼容15项，共61项通过，覆盖虚拟身份、错误保留、目录FD、当前目录空路径、软硬链接和删除后FD。测试失败日志现在在清理前输出，避免set-e直接删掉唯一失败证据。ARM64同一生产契约程序在最终设备从16项中4项失败变为16项全通过，seccomp EACCES/ENOSYS仍真实拒绝；宿主陷阱降级字段检查来自主机，不冒称已在ARM陷阱环境覆盖。

清单1.0.46的Debug构建、105项app、82项目录和模块边界通过；既有证书签署前后706份非签名成员保持，最终APK SHA-256为8cd15c2e916d1e59b67739ac1cc6e900c3e29eb826bbdc499af55dfdad574cf5。保留数据覆盖与16.7秒基础smoke通过，未重装rootfs/home。PRoot主程序SHA-256为87b7a932c0ad5f8830fdb2ab912e29316f003f5039892cb83b78a42e75e756cc，BuildId为bac5c3b9252cf2d1a8f5498950206a88a38fbcf9；loader字节保持，完整版本锁见manifest。此次版本清单变化触发了既有宿主媒体依赖的重建，没有修改其源码/配置，不据此补记播放器Gate。

原始设备扫描没有取得明显提速：最终无计数udevadm --debug info -e仍需23.705秒后退出1，查询子进程CPU7.037秒、PRoot13.12秒，仍为相同343行脱敏权限错误；与此前19.720秒基线并非频率/温度受控的统计A/B，不将差值当成修复收益或稳定回退。该结果证明不能将本次语义修复等同于原卡顿修复。原Tabby1.0.238-1主程序和三份JS在最终设备再次逐项与官方DEB一致，应用包、依赖库及交互行为未改。

为区分剩余调用数量，额外一次独立原命令只读观察仅在该诊断进程加载计数库，原样转发statx返回和errno，不注入Tabby、不记录路径或输入正文。总125113次statx全部使用空路径FD，120049成功、5064次EACCES；成功对象为116089目录、251普通文件、3709软链接。该调用以21.898秒和原343行错误结束，不作为无观察器性能样本。此证据说明主要对象确为大量目录FD，而非统计误把其它查询算进来；对应目录反查已移除，仍需承担系统调用停点和其它打开/关闭成本，不能凭一个函数修复宣称全部开销消失。

一次独立同核因果对照只在无Linux窗口时，将当前PRoot与诊断命令放在同一允许CPU，原查询15.704秒后仍权限失败；在finally恢复两者原亲和性并核对成功。它表明调度位置影响耗时，但不是受控长稳统计，不把全局绑核写入产品默认值或作为修复。run-as域的亲和性查询被拒绝，实际同UID应用域内的普通sched API检查与对照成功，未提升权限或改变CPU/cgroup系统策略。

最终从应用中心正常打开一个原版Tabby，实际2085×1350 Surface/contentReady及PixelCopy通过；窗口自然可见和隐藏采样时，Android宿主与PRoot均处于相同foreground组、相同允许CPU集合，尚无宿主已提升而PRoot遗漏的调度证据。没有强制Visible、重启用户窗口或向隐藏窗口注入操作；用户随后确认在头显点击“配置与连接”仍需长时间等待，原故障复验未通过，完整UI与持续体验不提升。此次底层契约修复由P6-023记录，Tabby卡顿I05及审核继续开放，硬件枚举权限、GPU和Android Release范围保持。

Android标准性能提示服务检查显示支持会话、首选报告间隔约16.67毫秒；仅查询能力，没有创建会话或上报工作耗时。[官方NDK契约](https://developer.android.com/ndk/reference/group/a-performance-hint)要求目标线程属于调用进程的线程组，并以有真实周期和实际耗时的工作为主要模型。不能在Host直接给PRoot子进程传TID并宣称有效，也不能为非周期扫描伪造帧工作报告；若后续评估原生进程内接入，仍须独立验证会话创建、真实工作边界、系统效果和热/功耗，本轮不实施这一未证明优化。

设备端诊断脚本、静态测试程序、只读计数库及对应结果目录均精确清理；没有LD_PRELOAD、观察库、CPU亲和性变更、输入/图像监听或计数信号遗留。全程保留单PRoot与单Smithay，期间无额外诊断GUI窗口；唯一正常Tabby窗口保留供用户体验，不恢复已撤回的应用补丁。

## Tabby原始设备查询的实际耗时分解

2026-10-27，按用户要求判断超时是否属于SpatialStudio实现问题，保留官方Tabby1.0.238-1、客户端清单1.0.46及tabby-original-20261027-r1本地签名供给。全程无新GUI窗口，单PRoot/Smithay；诊断不修改应用、udevadm、设备列表、权限或保护参数。先做一个空闲计数窗口，再做原命令基线和计数对照，最后撤销计数并复核一次；不是完整应用或GPU/窗口矩阵。

目标普通Guest UID1000执行udevadm --debug info -e，stdout丢弃，stderr只记录脱敏类别和计数。无计数基线19.720秒后退出1，查询子进程用户/系统CPU为0.590/6.368秒，PRoot累计CPU增加12.67秒；开始/结束使用同一存活PID和设备100Hz进程时钟，PRoot计数范围包含短时Python诊断启动及收尾，因此不是逐PID精确归因。空闲1.5秒对照没有Guest翻译、路径或内存传递调用，说明本次未被其它Guest活动明显污染。两个进程的CPU总量接近墙钟耗时，证据支持CPU/系统调用处理主导，而非等待一个固定20秒计时器；子进程CPU不能当成无PRoot的原生执行时间。

临时计数对照19.738秒后同样退出1，查询子进程CPU为6.985秒、PRoot为12.76秒。计数只测函数总耗时与调用次数，不记录路径、文件正文、寄存器或用户输入。计数器均为包含子调用的累计墙钟，不能把下表相加；会话范围包含探针启动，非udevadm逐PID计数。该对照与基线仅差约18毫秒，但不是多轮统计性能结论。

| 项目 | 次数 | 累计秒 | 判断 |
|---|---:|---:|---|
| 主循环waitpid | 543422 | 11.572 | 含Guest执行、停止/唤醒和调度等待，不能当成额外超时或全算PRoot CPU |
| translate_syscall | 532481 | 5.828 | 包含路径、寄存器和内存传递，是主要处理链 |
| translate_path | 145968 | 2.413 | 属于上述翻译链，包含规范化与FD反查 |
| canonicalize | 146226 | 1.522 | 包含逐分量检查，不能再与父项相加 |
| substitute_binding_stat | 521336 | 1.375 | 路径分量与映射检查 |
| readlink_proc_pid_fd | 249163 | 0.781 | FD实际路径反查 |
| handle_statx_syscall | 125113 | 0.921 | 大量FD元数据请求的处理，包含内存操作 |
| read_string/read_data/write_data | 824455 | 1.057 | 跨进程内存传递总计，包含在其它父项中 |
| ptrace写入stub回退 | 0 | 0 | 未触发，不能归因为该回退 |
| F2FS访问检查 | 667298 | 0.040 | 本次不是长等待来源 |
| shadow pipe回收 | 543422 | 0.034 | 本次不是长等待来源 |
| seccomp SIGSYS处理入口 | 10921 | 0.028 | 本次不是20秒的单点处理耗时，不改变保护策略 |

[Linux ptrace手册](https://man7.org/linux/man-pages/man2/ptrace.2.html)定义的停止、寄存器/内存处理和恢复机制，与当前固定PRoot的event/translate_syscall路径及计数吻合。实际宿主/sys访问失败另由上一节343行脱敏权限拒绝证据支持：250次uevent、74次目标、16次目录、2次扫描子项与最终扫描失败。失败原因与耗时必须分别判断：宿主未授予完整设备枚举权限，而当前扫描产生大量需要PRoot中介的调用；不能以改应用查询范围、提前弹框、延长Host等待或伪造空设备表作为底层修复。

责任判断：约64%的实测两进程CPU时间消耗在SpatialStudio采用的PRoot层，故产品性能调查属于共享运行环境/PRoot，而非Tabby包修改。这次基线计数未定位具体实现缺陷，F2FS/pipe也不是主要耗时；后续独立契约检查已确认并修复statx错误保留和冗余查询，见上节。整体扫描仍慢，尚未确认固定超时逻辑缺陷；性能优化空间与宿主能力限制分别保持，原卡顿仍开放。

设备系统simpleperf因perf_harden权限拒绝、debuggerd因非root拒绝，未改系统设置；直接原生glibc loader的最小版本查询未成功，未取得同UID/同域无PRoot的udevadm基线，因此不能把PRoot CPU数值写成相对原生的净额外时延。改用独立临时计数补丁，仅在显式SIGURG窗口启用，全部源码/产物和设备版本在收尾恢复；临时补丁、头文件和计时信号逻辑已从有效源码及APK删除，诊断材料仅留项目忽略目录。

最终Debug APK SHA-256恢复为c4f0ba6ec31b0efce2d6ee73f2cf86ea79a725efd94f199fa7b15a55cca5cb3c，与诊断前逐字节相同；现有证书覆盖、706份签署前后非签名成员及16.2秒基础smoke通过，原rootfs/home保留。最终无计数查询19.939秒后退出1，子进程CPU为7.012秒，仍为同一343行权限错误；设备官方主程序和三份JS摘要再次全部匹配，Linux窗口数0。设备临时脚本、结果目录及上传入口精确删除；没有调试转发、计数监听、SSH或系统保护设置变更遗留。未修改应用包或提交推测性修复，Android Release未安排。

## Tabby应用补丁撤回与平台排查

2026-10-27，用户明确要求不得修改应用安装包。已撤回三份应用JS补丁及其清单，恢复原tabby-terminal1.0.238-1程序；Debug清单1.0.46保留数据覆盖，真实签名update的Completed/reindexFailed=false及原始主程序、三份JS摘要校验通过。分发只更新签名元数据为tabby-original-20261027-r1，引用原合集字节，防回退与签名校验保持。下文修订2～4的结果属于已撤回的应用层尝试，不能作为SpatialStudio底层故障已解决的证据。

同一普通Guest UID1000执行原udevadm info -e的有界debug采样，19.988秒后退出1；脱敏错误计数显示250次uevent、74次目标和16次目录访问被拒绝，最终扫描Permission denied。子进程用户/系统CPU为0.449/4.571秒，PRoot观察区间累计CPU约增加16秒，11次采样反复见statx与ptrace停点；其它会话活动未隔离，不能把全部PRoot耗时归给该命令。当前确认原扫描失败和处理成本，尚未证明具体可修复的慢路径。

RuntimeSupervisor原样绑定宿主/sys；Android侧同UID的run-as读取已知uevent同样失败，但runas_app域与实际应用进程域不同，不将该对照单独视为确切SELinux归因。访问能力受限与PRoot性能必须分开处理，不通过隐藏设备表、吞错误或改应用行为验收。本轮无新增GUI窗口，临时脚本及结果采样在项目忽略目录，设备夹具已清理；GPU、硬件串口、完整应用审核及Android Release未提升。有效版本、签名和复现入口见[平台排查](../../AppCenterServer/docs/tabby-validation.md#应用补丁撤回与平台排查)。

## Tabby默认配置等待修复与间歇失灵

2026-10-26，目标设备与本分册Debug基线相同。Tabby1.0.238-1顶部加号的固定长等待已定位：官方TerminalService.getDefaultProfile调用全量ProfilesService.getProfiles，串口provider以bindings-cpp11.0.3运行udevadm info -e；同一Guest的有界计时为22.619秒后失败，丢弃全部枚举正文。独立固定Visible对照仍需23.99秒创建shell，临时pin已撤销并取得回执，自建空白标签及其shell已关闭。不能将该等待归因于隐藏暂停或L0绘制耗时；固定官方[默认配置源码](https://raw.githubusercontent.com/Eugeny/tabby/v1.0.238/tabby-local/src/services/terminal.service.ts)和[全量发现源码](https://raw.githubusercontent.com/Eugeny/tabby/v1.0.238/tabby-core/src/services/profiles.service.ts)支持上述调用链。

1.0.238-2只让已保存配置和启用local provider中的精确默认ID直接返回；其它动态配置与失效ID保留原发现/回退，串口能力与SSH保护保持。公开JS文本补丁按完整前后hash及唯一片段应用，通用厂商构建器扩展支持opt内同等约束的文本文件；官方主ELF、原生模块及app.asar字节保持。6项生产模块选择回归、173项服务检查（7项环境跳过）、82+102项JVM、模块边界与Debug构建通过。

本轮Debug APK SHA-256为337c6488b911c353c10d01f80ce14f3bfb0f83e1c8358dde2612b233f0e638fc，客户端清单1.0.47、来源tabby-profile-20261026-r1、冻结overlay及SDK6.1.9保持。正常关闭旧Tabby后同签覆盖安装，基础smoke16.3秒通过；应用中心真实更新Completed、实际版本/来源/图标审计与设备JS摘要通过，rootfs/home和用户资料保留。详细包/合集摘要及层级依据见[供给与诊断](../../AppCenterServer/docs/tabby-validation.md#修订2部署与剩余间歇问题)。

用户第一次真实加号松开到新shell出生约106毫秒，按设备uptime与100Hz进程时钟关联，非光学显示时延；采集器误将此前聚焦点击合并出的1481毫秒已剔除。用户随后更正为设置及多次新建/关闭后再次失灵，当前整体问题未解决。剩余现场有配置选择器模态框，取消后截图从3标签跳到10标签并出现多份shell；原故障是否由弹窗、可见性/回调或其它输入状态造成尚未证明，不因取消或短暂恢复判通过。按过期布局坐标的检查不计入新建结果。

UTC04:39:40，系统明确记录另一次PACKAGE UPDATED，宿主被覆盖安装结束；随后快照无Linux窗口，不能继续使用旧窗口取证。新装APK SHA-256为ceec11948aa0caa895aa24ea84053e5e545ad7289b358fd1dd6c04118053fe72，与本轮产物不同。保留现有新构建，等待协调安装并固定环境后复现剩余序列；没有追加重启、回滚或新窗口，也未跑完整GPU/窗口矩阵或修订2 SSH/头显完整验收。当前应用仍unverified，P6.3-039-I05保持处理中，Android Release不在范围内。

### 配置与连接限定串口枚举

2026-10-26，用户明确剩余卡顿发生在新建旁的“配置与连接”。在同一宿主和已安装Tabby1.0.238-2中，以独立临时空配置创建一个诊断实例，普通用户配置保持；仅loopback CDP及有界事件/方法耗时，不采集终端、连接配置或设备枚举正文。先固定Visible完成设置与两轮新建/关闭，默认配置仍约25毫秒取得；随后同一实际按钮在原串口查询下，pointerup至selector.show为22792.2毫秒，串口provider耗时22790.4毫秒。仅对诊断实例的udevadm调用追加--subsystem-match=tty后，相同按钮为678.3毫秒；同UID独立命令618.7毫秒、退出0、无stderr。干预撤销、可见性pin撤销回执、诊断实例正常关闭及临时profile/ADB forward/截图清理通过。

当前udevadm为systemd262，匹配供给原已固定systemd262-1；[官方文档](https://www.freedesktop.org/software/systemd/man/latest/udevadm.html)定义export-db的子系统过滤自255提供。bindings-cpp11.0.3原解析器只识别tty和rfcomm串口，[Linux RFCOMM实现](https://github.com/torvalds/linux/blob/v6.12/net/bluetooth/rfcomm/tty.c)同样注册tty设备；不需要扫描无关子系统，该过滤能缩短应用调用，但不足以排除宿主权限或PRoot性能问题；该应用补丁现已撤回。修订3只改变公开linux-list.js的一行查询参数，保留原设备解析、错误、其它provider、SSH与图形路径。11项锁定模块、174项供给工具检查（7项按环境跳过）通过，1534份程序文件对比仅该依赖JS变化；最终签名供给、Debug安装和原操作复验进行中，完整GPU/窗口矩阵、实体串口和管理员审核不在此对照结论内。详见[构建与原按钮证据](../../AppCenterServer/docs/tabby-validation.md#配置与连接的全设备枚举等待)。

### 修订3部署及及时响应反馈

2026-10-27，tabby-serial-20261026-r1及清单1.0.48已完成380包/20合集/22入口供给；最终Debug APK SHA-256为31bdf4f48f95f0914b28aa853439e759bba658e5bf0bcdd34f53e77010869c92，706个非签名成员在匹配既有Debug证书重签时摘要保持。Debug构建、105项app及82项目录JVM和模块边界通过；同签保留数据安装、16.7秒基础smoke、真实app_center_update的Completed/reindexFailed=false通过。实际主ELF、默认配置及串口查询JS均与版本锁一致，正常入口取得1431×1080实际Surface；目标已有安装/来源/版本与图标校验通过。全目录audit的所有应用均已安装前提不满足，未扩大范围或把该断言记为通过。Android Release未安排。

用户确认修订3没有之前的严重卡顿，但响应仍不够及时；原选择框即使串口发现已缩至约0.7秒，仍等待发现完成才显示。修订4调整为同步展示真实已保存/最近配置、手动连接和Loading状态，再补齐真实发现；取消不等待，迟到结果不能更新新请求，搜索和选中项保留。20项锁定生产模块回归和175项供给工具检查（7项环境跳过）通过；相对修订3的1534份程序文件只有tabby-core公开JS变化，原/native模块保持。精确文本构建器另修复CRLF字节保留，15项边界检查通过。修订4供给、部署及定向按钮复验已完成，头显持续体验待确认，见下节和[选择框及时响应](../../AppCenterServer/docs/tabby-validation.md#选择框及时响应)。


### 修订4最终部署与按钮复验

2026-10-27，Tabby1.0.238-4与清单1.0.49的本地完整签名供给、HTTPS目录和真实应用中心update完成，保留数据。Debug最终APK SHA-256为6e4cbd1824fe61797a41ec3e2c4e23d67da30c9f26f5e07a1839d0a69f2d4187，基础smoke17.3秒及目标版本/来源/图标通过；设备主程序和三份公开JS与锁定产物一致。20项生产JS、175项供给工具（7项环境跳过）、105项app、82项目录及模块边界通过。

一个独立配置诊断窗口直接加载最终设备代码，自然visibility=1，无pin；实际按钮pointerup到选择器调用2.2毫秒、初始选项处理23.1毫秒，已知配置立即可用，发现约865毫秒后补齐。实际Surface标题画面和Escape取消通过；第二轮选择隔离本地配置后9.6毫秒进入启动，早于约1.14秒的发现完成，frontend/session就绪。只记录时序和布尔状态，不记录输入正文或连接配置；这些数值不是最终头显光学时延或长稳统计。

自有诊断窗口、独立profile和唯一ADB forward均精确清理，随后通过正常应用中心入口恢复原配置，实际2085×1350 Surface及顶部标签画面就绪；该时刻visibility=0，未向隐藏用户窗口注入操作。用户头显持续体验仍待确认，I05保持待验证，应用unverified；GPU、硬件串口、当前修订SSH完整回归及管理员审核未提升，Android Release不在范围内。完整制品、操作和清理说明见[最终部署](../../AppCenterServer/docs/tabby-validation.md#修订4最终部署与按钮复验)。

## 合并版Debug构建与真机覆盖安装

2026-10-26，合并提交cc63c54及本地未提交改动共同构建，PICO Swan B3110、Android16/API36、PICO OS6.2.0；APK为Debug、versionName=1.0、versionCode=1、targetSdk36、arm64-v8a，PICO Spatial SDK BOM6.1.9。应用中心仍使用客户端清单1.0.46、tabby-20261022-r1本地testing供给和SHA-256为9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db的匹配冻结overlay，不将清单版本当作APK版本。本轮未构建或安装Android Release。

Ubuntu本机构建沿用既有项目工具及经schema校验的本机配置，未完成或宣称全局工具链/插件迁移；具体兼容准备见[开发环境](development-environment.md#ubuntu合并版构建兼容验证)。远程新增的两项SDK/NDK选择测试清空环境后隐式依赖系统javac，已在测试setUp创建独立JDK目录并显式传入JAVA_HOME，21项配置测试通过，不修改产品JDK解析语义。重建宿主PRoot/talloc、迁移已有ARM sysroot及数据库到新约定位置，并补齐项目内autotools、Meson1.11.2后继续编译；目标包更新曾输出ARM hook的SIGILL，未把这些hook当作宿主运行通过，后续交叉编译与检查正常完成。

主机结果：Rust格式与工作区测试、18项生产Guest生命周期、PRoot seccomp、窗口关闭、4项有界剪贴板、7项renderer同步及7项stop barrier通过；Debug assemble、529项JVM测试和模块边界通过。后置生产libalpm分页/缓存/事务检查、19项实际Mesa等待函数边界、37项JNI声明/导出、AArch64、16KiB LOAD对齐及APK离线资产检查通过。前置与Android/后置部分在同一源码和匹配输入下分段执行，未重复已通过的前置套件。

最终APK SHA-256为933cf70c8fbe680ec3b4ed5d57cdc4ab7a452cadb94965ea89400c86c1660f3c，大小863563542字节。复用设备既有Debug证书签署，706个非签名ZIP成员逐项SHA-256保持；设备base.apk的SHA-256与本机最终产物一致。经统一ADB执行一次基础smoke并覆盖安装，16.0秒完成，dataReset=false；未卸载、清数据或重装rootfs，rootfs与home目录身份保持。targetSdk、arm64-only、Debug探针、rootfs20260815 READY、foot/yay/AppStream离线组件及无设备pacman -Syu检查通过。

当前PID的Logcat确认SpatialSDK Version Name为6.1.9，onboarding-ui收到visible=true、focus=true，所属SpatialStubActivity处于resumed并reportedDrawn；本次采样无FATAL EXCEPTION、UnsatisfiedLinkError或NoClassDefFoundError。引导完成标记仍不存在，未自动点击或越过首次引导。实际引导像素、完整流程/音效、新管理页交互与头显观感待用户体验；本轮未新建Linux测试窗口、未跑GPU/窗口矩阵，不继承旧版完整Gate、应用审核或性能结果。本地目录与HTTPS文件服务已启动，USB反向端口按本机配置恢复。

```bash
bash scripts/smoke-device-linux.sh --configuration Debug
```

## foot终端提交限流导致退出

2026-10-23，PICO Swan / Android16/API36 / PICO OS6.2.0，固件build为20261013025840；设备APK为Debug、versionName=1.0、versionCode=1、targetSdk36，未用应用中心清单版本代替APK版本。已安装foot与foot-terminfo均为1.28.0-2，rootfs目录为20260815。用户报告终端闪退后启动被动监控，由用户触发一次故障；初始监控未创建、关闭或重建用户窗口，后续温和限流修复及安装范围见下文。本轮不涉及Android Release。

通过Debug当前窗口快照确认目标为内置终端，peer PID12425；持续采集应用JSONL、native JSONL、supervisor session stderr、相关Logcat及每5秒一次的同UID进程状态，不采集终端PTY、屏幕正文或按键正文。ADB最初查询超时，随后包装器启动服务成功，预检和四条日志流确认生效后才通知用户触发；不能把初次超时当作USB未连接的证据。

本次退出链路使用UTC时间，避免设备Logcat与开发机时区差异：

| 时间 | 直接证据 |
|---|---|
| 07:45:56.311 | 目标Host Surface销毁，native随后记录surface_detached；提交仍继续 |
| 07:46:11.213 | native发出client_protocol_error，错误码5004，detail为commit rate exceeded |
| 07:46:11.219 | 同一PID的client_disconnected明确记录wl_surface对象27的ProtocolError |
| 07:46:11.259 | supervisor记录目标guest_cmd_exit，exitCode=230；session stderr报Wayland Protocol error |
| 07:46:11.303 | Host关闭目标空间容器；同一宿主、PRoot与guest-init继续存活，另一foot及其SSH进程仍在运行 |

直接终止原因已确认：故障版本的合成器提交限流触发协议错误，断开该终端的Wayland连接，随后终端退出。退出后的Hangup属于后续日志，不能据此归因为SSH断联。旧策略把该客户端已归属窗口的toplevel、popup和subsurface提交合并计数，滑动一秒窗口超过600次即post_error；不是按显示帧数计数，也不是会话累计次数。原始监控没有逐次提交、surface构成或限流计数快照，尚未证明具体突发来源，也不能仅凭先前Surface销毁断定其造成提交突发。用户补充触发场景为持续输出或滚动终端。

[Wayland官方协议](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface)将frame回调定义为绘制与提交时机提示，wl_display.error为致命错误；600次阈值来自本项目自身策略，不能把合法提交突发当作协议错误。当前[commit处理](../../native/crates/wayland-core/src/handlers.rs)保留完整协议状态及Smithay缓冲管理，已呈现窗口的超额重绘仅按根目标去重，由现有pacing timer读取最新surface树；首帧、关闭、隐藏、恢复及真实协议校验继续各走原有路径，帧回调仍完整归并并按节奏返回。[CommitRateLimiter](../../native/crates/window-model/src/lib.rs)最多保留601个最新时间戳，每客户端限流诊断至多每秒一次，提交频率下降后自动恢复；不按应用名称放行，不再为超额提交发送post_error。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前运行架构 | 宿主与Linux主会话在目标退出后继续运行 |
| PRoot | 不改：本次证据不支持修改调用或信号语义 | Wayland协议错误与客户端退出有直接关联 |
| Linux公共环境 | 不改：不调整SSH或终端环境 | 另一终端及SSH继续存活，Hangup出现在错误之后 |
| 共享平台 | 修复：超额重绘合并到调度帧，保留连接 | 1201次提交、完整回调及最终像素通过 |
| 应用自身 | 不改：保留原版终端 | 合法提交突发不应被归为致命协议错误 |

采集入口为device_debug.py的preflight、windows与collect，以及经scripts/adb-linux.sh运行的被动日志流和进程快照；原始材料保留在本地tmp/spatial-device-debug/，不作为提交内容。达到一次复现的停止线后已停止监控并清理本轮诊断tail进程。随后用户要求改用温和策略并明确授权安装；覆盖安装会重启宿主及中断既有终端和SSH，不把初始监控的保留窗口范围当作后续安装事实。

修复版Debug使用客户端清单1.0.46、tabby-20261022-r1本地testing供给及匹配的冻结overlay，SHA-256为9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db。默认资产及默认清单与该供给不匹配时构建按合同拒绝，显式选择匹配冻结输入后assembleDebug、全部JVM测试及模块边界通过，共948项JVM与65项window-model测试；后者覆盖十万次突发的内存上限、诊断频率和静默后恢复。复用原安装证书对应的既有Debug密钥重新签署，非签名APK业务成员摘要逐项保持。最终APK与设备base.apk的SHA-256均为4acfa6acadb7eb52e776f5a954f8972aa5c47741abdae960ab527e02ffdb0d46，未卸载、清除数据或重装rootfs，普通终端启动与已有环境仍可用。

定向验证逐项执行，最多一个自有测试窗口：

- 新增guest-window-probe的commit-burst模式，在实际Surface就绪后点击发送1200个合法frame-only提交，再用独立缓冲提交最后一帧及回调，总计1201次；native明确记录client_commit_throttled、action=coalesce_render，未发生该客户端协议错误或断连，1201个回调全部返回。2151×1210的实际PixelCopy画面从四象限变为完整青色，最终PNG SHA-256为184b2db1fcd13bfc40f519a402f84164e27c2402e3211691d313f058ef32c4a5；稍后再次点击收到recovered回调，探针正常关闭。运行前按既有smoke流程将APK内同摘要探针部署到已有rootfs，避免旧探针缺少新模式。
- 通过正常launchTerminal入口启动foot，执行30秒合成持续输出，期间滚动，结束后Ctrl+C。六次进程采样均存活，2148×1200实际画面可见输出、终止标记及恢复的shell提示符，PNG SHA-256为1228c7bc0e38a5cae4b41fe8884eeb24669f67f0e620453d930207a2ef50c6e8；该窗口没有client_protocol_error，随后正常关闭。此场景未触发新限流诊断，超额分支由前一项独立证明；不把30秒合成输出等同于长时SSH或头显体验验收。

共享GPU与窗口回归未通过。复用当前安装包，未重复安装；rootfs、单PRoot、Smithay socket及Mesa rev17资产检查通过，但新探针没有获得有效Surface，Vulkan、EGL、方向和全屏映射检查失败，233.8秒后中止，未到后续完整窗口和开闭循环验证。日志有container_opened及container_size_requested，缺少surface_attached/toplevel_mapped；旧入口的失败重试累计了未映射申请，随后出现window_cap_reached。期间没有对应client_commit_throttled或client_protocol_error，不能将前置失败写成GPU、像素或新限流分支通过，也尚未证明具体宿主原因。

按本轮自有WindowId逐项停止9个探针，进程确认退出；恢复管理Activity前台后仅补一次方向探针准备检查，取得有效Surface，但该目标同时有window_cap_reached，随后准备关闭检查缺少正常收敛证据。补测立即停止，未再次执行整套矩阵；恢复前台不足以证明前次失败根因已解决。确认同UID只剩宿主、PRoot、guest-init和PulseAudio后，重启宿主清理本轮残留准入状态，保留持久数据。此问题保留在P6-011共享回归范围，不计为终端限流修复验收。

修复状态与终端完整审核分开，P6.3-001保持开放，长时SSH输出及管理员当前版本体验待确认；本轮不安排Android Release，不扩大既有G0～G6通过范围。原始专项材料及报告保留在本地tmp/commit-throttle-fix/，不提交。

## Tabby ARM64安装与SSH自检

2026-10-22，PICO Swan / Android16/API36 / PICO OS6.2.0；Debug客户端1.0.46、targetSdk36、rootfs20260815、runtimeId为arch-arm-20260815-overlay-v1。官方Tabby1.0.238 ARM64重封装为tabby-terminal1.0.238-1，应用中心开发分类可见，validation保持unverified；来源、许可、启动参数和完整签名供给见[供给记录](../../AppCenterServer/docs/tabby-validation.md)。本轮不涉及Android Release，G0～G6状态不变。

统一供给为tabby-20261022-r1，380包、20完整合集及22下载入口。服务器172项检查通过、7项环境跳过，客户端82项目录测试、102项app测试及模块边界通过；首次APK签名冲突被拒后，复用与设备匹配的既有Debug密钥重新签署，全部非签名业务成员摘要保持，最终覆盖安装成功，未卸载、清除数据或重装rootfs。

通过实际应用中心安装请求完成HTTPS单合集下载及签名事务，最终Completed；目录来源、实际版本、512×512 APK图标和本地列表审计通过。设备主ELF SHA-256为1632f6728c74ab8cf81eadee8965e0c1fb806eda7d42ed10bbf1eec2adc08eef，与官方包一致。正常入口产生1000×750原生Wayland窗口，欢迎页、中文控件、四边及本地shell提示符实际可见；Command:TimedOut只表示命令持续运行，不替代画面证据。

第一次正常启动核对界面，自检配置从未挂载目录移到实际独立home后，再进行一次定向正常入口启动；最多一个Tabby窗口，内部使用本地终端和SSH两个标签页。SSH主机指纹与受控服务公钥摘要一致，保留主机校验并用临时Ed25519密钥认证成功，终端输入由服务端返回预期标记。逐键慢速调试注入触发重复，改为同一ADB请求内快速按下/释放后收发通过，未修改产品输入。实际终端PixelCopy PNG为1000×750，SHA-256为9ad3d4cd505208ae005c0e106d5939b2dd1e73357afef6eef060c343d08cd426；此证据不证明头显最终合成或实体键鼠。

ANGLE系统EGL显示初始化失败并退出GPU进程，frame_presented明确为L0；本轮没有添加软件渲染参数，不能通过GPU Gate。glasstron可选窗口特效初始化访问不存在的X11显示并报错，普通窗口与SSH仍通过；不扩展X11架构或伪造显示。SFTP、端口转发、密码/密钥环保存、实体输入、IME、性能长稳及管理员头显体验未验。

临时转发在等待主机确认时因30秒空闲限制中断，修正测试前提后同窗重连通过；所有自检窗口、连接配置、主机信任、设备与开发机密钥、SSH服务及专用ADB reverse已清理，标准应用中心目录/HTTPS服务和USB转发保持。用户其它配置、rootfs和Linux home保持，应用审核仍需管理员确认当前版本。

复查当前安装与正常入口：

```bash
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.46.json --mode install --app tabby
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.46.json --mode open --app tabby
```


### Tabby顶部加号与隐藏暂停诊断

2026-10-22，沿用Debug1.0.46与Tabby1.0.238-1，用户报告顶部“＋”卡顿；复用现有窗口，没有新开空间窗口、重装或清数据。初始界面为模板选择弹层，Escape可取消；设置页点加号创建本地shell。随后本地终端点加号、再点设置标签，截图持续相同，宿主已完整投递按下/释放，进程存活；不能由futex等待或静止画面认定线程死锁。

同窗当时visibility=0，宿主为focused=false、onstage=true、sighted=false，公共合成器对隐藏窗口暂停帧回调并发送Suspended。通过既有Debug入口短暂固定Visible，未增加点击，先前新增标签和设置页一起可见；PNG SHA-256为ddd43da0c877bfc2d4f2af648b1d2c899ad38221c78210b8a63abaf14eb01af1。固定在finally中精确撤销，后续正常可见状态画面亦显示结果；两个自建本地测试标签随后正常关闭，恢复原有标签与设置页，用户连接和配置保留。本对照只能解释此次Debug静止画面，正常头显可见状态下的原操作仍需同步证据，用户报告保持待定位，未修改产品代码、应用包或GPU默认配置。

本次访问[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[容器生命周期和状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)，访问日期2026-10-22，索引声明PICO OS6.1语料，项目使用SDK BOM6.0.0与设备OS6.2.0。官方分别定义焦点、完整可见及部分可见；文档不能独自证明本固件瞬时状态及其与用户卡顿的因果关系。详细分层建议见[应用运行记录](../../AppCenterServer/docs/tabby-validation.md#顶部标签按钮卡顿)，G0～G6及应用审核未提升。

## Blender参考模型素材部署

2026-10-17，按用户要求下载Khronos官方样例库固定提交`edc7c9e67c639d230715049ee31f9a96a6babbbe`中的BoxVertexColors、Avocado和BarramundiFish，均为CC0-1.0，分别含12、682及3864个三角形。来源、作者、许可、原始大小及SHA-256见[素材说明](../../test-cases/models/blender-reference/README.md)和[锁定来源](../../test-cases/models/blender-reference/sources.json)。原始GLB全部自包含，Box小文件纳入Git，其余大文件登记.remote-files，完整数据仅留生成目录。

使用已构建的Blender5.2.2 LTS在开发机QEMU后台导入，保留原始GLB，额外生成同名.blend；派生文件使用父对象居中缩放，添加相机和区域光并设置材质预览。3个工程保存重开成功，各1个网格；牛油果与鱼均检查3张贴图内嵌，方块使用顶点颜色。生成脚本拒绝覆盖已有工程，不执行下载模型中的脚本。

按测试集指南运行`./scripts/push-test-case-linux.sh device diff`补充缺失路径，保留同名文件和目标独有内容，不重新初始化或整体替换测试集。真机的`/home/spatialdesktop/SpatialStudioTestCases/models/blender-reference/`共12个素材和说明文件、43,150,697字节，逐文件SHA-256与本地一致；设备副本位于现有Debug应用私有Linux home。QQ及其它用户窗口未关闭，没有重装APK。该结果只证明模型准备和复制，不代表真机Blender运行或GPU材质显示已通过。

## Blender供给与客户端更新准备

2026-10-17，PICO Swan、PICO OS6.2.0、Android16/API36。Blender5.2.2-1 ARM64签名包已发布至本地testing批次`blender-20261017-r1`，匹配Debug客户端清单1.0.44及冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`。APK固定入口为`/usr/lib/blender/blender --gpu-backend opengl`，应用审核保持unverified；来源、构建和合集身份见[供给核验](../../AppCenterServer/docs/blender-validation.md)。

用户授权更新后，通过既有重启确认流程安全结束原会话，正式观测确认窗口归零；同签名覆盖安装Debug并保留数据，刷新USB转发。准备APK的SHA-256为`fe11ec4a45436b520e348f6b7d75db800fc07c7cd282e1c971e136871e59c611`，102项app Debug单测与模块边界通过。随后并行更新的设备APK与项目内产物SHA-256均为`24ca0759b29ef57b59cdf951a347b0f0e455cfbeaa26a5db530b7bd96e8f85eb`；上述主机检查不能代替其他会话变更的回归。

首次安装下载完整合集并进入Committing，期间被另一轮APK覆盖更新终止，Android记录为PACKAGE UPDATED。包服务日志只有入口包1.0.43-1升级至1.0.44-1，没有事务完成记录；随后安装计划返回7002，不能按成功处理或原样反复重试。现场残留空db.lck；确认原宿主进程已退出，唯一PRoot和包服务均晚于锁创建，且无其他包管理写进程后，按[Arch官方说明](https://wiki.archlinux.org/title/Pacman#%22Failed_to_init_transaction_(unable_to_lock_database)%22_error)核对文件身份并改名隔离，不删除活动事务锁，不结束后来打开的QQ。

隔离旧锁后，完整性检查返回7007：本地blender-5.2.2-1目录缺少desc及files。已保存本地元数据备份，在开发机只读副本上复用产品完整性检查及真实libalpm，确认其余543个包有效，且没有其他包拥有候选的5个专属路径。恢复时持有独占的临时维护锁，将未完成条目及本次已解包文件精确移到隔离目录；随后释放自身维护锁，通过正常PackageService完整签名事务重装成功。没有重建伪造元数据、覆盖文件冲突、关闭检查或修改用户home。安装确认后删除本轮隔离的旧文件及陈旧锁，元数据备份仅留项目忽略目录。

实际应用中心返回Completed、reindexFailed=false、appInstalled=true，版本5.2.2-1、软件版本5.2.2，全部及图像分类均显示打开，未归其他应用；使用说明为空，不提供未经核实的数据清除功能。宿主后续重启后仍识别已安装，原7002与中断残留问题已解决。

经正常应用中心入口启动一次，命令等待返回TimedOut，但真实窗口继续运行并显示Blender5.2.2 LTS界面，Surface为2151×1210；没有因等待超时重启或重开应用。现有窗口随后读入测试集Avocado.blend，PixelCopy可见牛油果选中轮廓及Compiling EEVEE engine shaders，部分界面文字和侧栏缺绘，不能据此认定最终材质画面正确。未注入编辑、另开测试窗口或覆盖当前工程。下一次采样时宿主已退出并重启，Android记录EXIT_SELF、状态0，当前无有效Surface；退出链已由后续系统GPU超时记录补足，见下节；具体缺绘及卡住的GPU命令仍待定位，不原样重跑。

后续真机查询已确认实际OpenGL/Zink/Turnip硬件后端，见下节；完整材质显示、建模、保存重开及渲染仍未通过，主机生成工程的成功不能替代这些结果。构建范围为原生Wayland/OpenGL与CPU Cycles，未提供CUDA、OptiX、HIP、oneAPI、OSL或OIDN。管理员审核和头显体验开放，G0～G6保持既有状态；Android Release不在本轮范围。

## Blender牛油果点击退出与GPU路径诊断

2026-10-18，PICO Swan、Android16/API36、PICO OS6.2.0，Spatial SDK BOM6.0.0，沿用Debug客户端清单1.0.44、APK SHA-256 `24ca0759b29ef57b59cdf951a347b0f0e455cfbeaa26a5db530b7bd96e8f85eb`及Blender5.2.2-1。牛油果工程SHA-256仍为`2c7bccf65a1980a2d93027789d7694717c0ac57d60ce0bd4a8c281802dba8f91`，与上传时一致，包含1个网格、682个三角形和3张内嵌贴图。本轮没有重新构建APK、改应用配方或更换GPU制品。

用户补充的触发条件为静置加载不退出，鼠标点击窗口后多个应用进程一起被结束。前一轮静置诊断未再次触发，系统历史证据已独立确认两批GPU超时和多进程退出；后续经用户授权完成一次同步采集，结果见本节末。之前只查看SpatialStudio的EXIT_SELF记录不能解释完整原因，不能再把它单独理解为用户正常关闭或Blender仅自身退出。

系统DropBox的GPU_NO_RETIRE记录归属于KGSL，以下均明确记录kill_attempted=1、kill_success=1及exit_confirmed=1。表中时间是设备本地UTC+8的归档时间，可能晚于退出通知，不用归档先后推导精确GPU命令顺序。

|时间（2026-10-17）|进程|记录|
|---|---|---|
|16:48:34|Blender，PID28301，与首轮窗口peer一致|GPU_NO_RETIRE|
|16:48:47|PICO Spatial Runtime|GPU_NO_RETIRE|
|16:49:00|PICO OpenXR Runtime|GPU_NO_RETIRE|
|16:53:09|Blender，PID31858，与第二轮窗口peer一致|GPU_NO_RETIRE|
|16:53:21|PICO OpenXR Runtime|GPU_NO_RETIRE|
|16:53:34|PICO Spatial Runtime|GPU_NO_RETIRE|

Android退出记录还显示空间环境、桌面及其它系统服务在同一时段退出，包含系统请求结束与信号9；与用户所述多应用退出相符。直接故障类别已定位为GPU命令未完成及系统恢复波及其它GPU客户端，不是仅凭窗口消失推断应用崩溃。具体哪条命令、着色器或同步导致卡住仍未确定，不能仅从NO_RETIRE归因于Blender、Zink、Turnip或固件中的某一方，也不能据此宣称宿主没有硬件能力。

在无现存Linux窗口时，经正常应用中心入口创建一次自有Blender窗口。启动前先等客户端安装索引就绪；首次索引未就绪的请求未创建窗口，不计为图形重跑。通过同窗Python控制台的独立诊断脚本读取GPU信息，再以load_ui=True、use_scripts=False加载固定牛油果工程，不修改工程或用户首选项。实际查询结果如下，映射中同时存在libgallium-26.2.2及libvulkan_freedreno；不是llvmpipe或softpipe。

|项目|真机结果|
|---|---|
|Blender|5.2.2 LTS|
|GPU backend|OPENGL|
|Renderer|zink Vulkan 1.4(Adreno (TM) 840 (MESA_TURNIP))|
|OpenGL version|4.6 (Core Profile) Mesa 26.2.2|
|Vendor|Mesa|
|当前场景引擎|BLENDER_EEVEE|
|工程读取|约0.036秒返回，后续GPU工作异步进行|

静置诊断的18个应用内采样覆盖加载后5～175秒，报告始终为同一硬件后端，宿主和Blender存活；外部48个采样覆盖启动及加载约289秒。Blender常驻内存峰值约618MiB，系统可用内存最低约1413MiB，没有本轮低内存退出记录；内核压力接口和dmesg被权限拒绝，未取得GPU专用内存或历史故障瞬时压力。该数据不支持本轮单纯CPU/RAM过载，但不能替代历史点击瞬间的负载证据，也不能排除某GPU任务过长。

实际2151×1210 Surface可见牛油果选中轮廓和Compiling EEVEE engine shaders；后续静置截图逐字节相同，最终材质画面未取得。定时采样仍响应，不能把这段静置状态写为进程崩溃；编译提示本身也不证明CPU持续繁忙。对应窗口记录448个L1呈现及1个初始L0事件，桥接中包含cpu_mmap；L1含CPU同步与上传开销，不是零拷贝，也不能把该桥接CPU工作等同为Guest软件光栅化。短fence轮询有ready及timeout，timeout本身不足以作为GPU挂起根因。

代码与一手资料区分：当前[Blender固定源码的EEVEE入口](https://github.com/blender/blender/blob/v5.2.2/source/blender/draw/engines/eevee/eevee_instance.cc)在必要着色器未就绪时显示编译提示；[着色器实现](https://github.com/blender/blender/blob/v5.2.2/source/blender/gpu/intern/gpu_shader.cc)有异步编译与完成同步。[Mesa Zink说明](https://docs.mesa3d.org/drivers/zink.html)证明其以Vulkan实现OpenGL，不证明某条工作负载在当前A840上正确。CPU Cycles与EEVEE、视口是不同路径，本工程使用EEVEE，不能以未构建CUDA等Cycles后端判断整个程序在软件渲染；切换原生Vulkan或增加Cycles后端都尚无修复依据。

PICO官方资料访问日期2026-10-18，[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)声明覆盖PICO OS6.1；[容器生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)及[性能与调试总览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_总览.md)不提供当前6.2固件GPU恢复策略的保证。多应用退出的依据来自上述本机系统记录，不从普通焦点回调文档推导。

|层级|建议|依据|
|---|---|---|
|宿主限制|待查：有权限的设备维护方导出GPU快照|两轮均生成快照，普通ADB读取被权限拒绝|
|PRoot|不改：不伪造调用或信号结果|当前没有PRoot调用错误与GPU卡住的因果证据|
|Linux公共环境|不改：保留现有硬件驱动及包完整性保护|实际renderer为Adreno840，工程读取成功|
|共享平台|待查：定位未完成批次内部指令及同步|实时记录无外部等待，GPU完成序号停在上一批|
|应用自身|待查：关联视口选择阶段与批次内操作|点击后批次含绘制与计算，尚不能指定故障指令|

前一轮历史取证达到故障类别的证据阈值后撤销了危险单击计划，通过精确windowId停止唯一自有诊断进程，确认窗口数归零、宿主PID未变；该轮前后DropBox均为9条GPU_NO_RETIRE，没有静置诊断PID。设备临时脚本、定时采样输出及本地临时探针源码已清理，忽略目录保留日志和Surface证据，原工程及用户配置未改。Blender问题保持未解决，管理员审核、完整GPU Gate和Android Release均未授予通过。

随后用户明确授权一次新的同步诊断，并约定由用户操作触发。沿用上述Debug和Guest版本，经正常应用中心入口只创建一个Blender进程；空间端初始未产生Surface，通过同一窗口的显示操作恢复，确认windowId、generation、peer与tag均未变化，没有再次启动Guest。实际2151×1210 Surface显示默认场景和启动页，原有Avocado.blend在最近文件中。本轮不注入点击或按键，不改工程、首选项、GPU保护及产品配置。

持续采集在通知用户操作前就绪：外部ADB流记录系统图形与输入分发状态、进程退出事件，轮询应用Kotlin/native JSONL、相关session输出、Blender进程状态与系统可用内存，保留GPU_NO_RETIRE与宿主退出历史基线。用户随后确认已触发，并补充最后点击在三维视图的模型或空白处；本轮仅发生一次系统故障，没有Agent注入输入、重新启动Guest或修改图形配置。原始证据与SHA-256清单仅在忽略目录`tmp/spatial-device-debug/blender-click-20261018/`。

下表统一使用设备logcat的UTC时间（2026-10-17；设备本地时间加8小时），不混用开发机采样时钟或DropBox归档时间。事后校时显示设备比开发机快约9.8秒，无法把开发机采样时间直接当作同一秒的设备事件。

|设备UTC时间|直接证据|
|---|---|
|15:50:58.525～58.622|最后一次左键按下、松开，Host去重后Guest各收到一次|
|15:50:58.573|采集到的最后一次L1呈现；不代表新GPU工作已经完成|
|15:51:07.232|Spatial报告渲染冻结，最后渲染时间不再前进|
|15:51:08.648～08.652|stabd因GPU_NO_RETIRE向Blender、OpenXR和Spatial发送SIGKILL|
|15:51:08.650|KGSL记录Blender上下文连续10000ms无进展，同时GMU报告Preemption Fault|
|15:51:08.914～09.431|SpatialStudio先记录IPC断开，随后宿主进程退出|

内核记录明确指向Blender上下文：提交timestamp=2235、sop=2235、eop=2234，说明该提交已经开始而未记录完成；同时GPU busy=99%、频率902MHz、inflight=29。紧邻日志为Adreno gen8 GMU的抢占故障，随后其它空间GPU上下文也无进展；两者是同一故障窗口的事实，尚不能确定哪个先造成另一个，也不能把busy=99%单独解释为正常高负载。系统恢复服务明确发出信号9，解释了多个应用同时退出；不是依据单个EXIT_SELF记录作判断。

故障前91个宿主/Blender同存活采样中，系统可用内存最低约1.11GiB；末6个采样仍约2.84～2.91GiB，Blender常驻内存峰值约658MiB，后段有约256MiB换出。没有把缓存或VmSize当作实际常驻内存；这些数据不支持本次因内存耗尽而批量退出，明确退出原因来自GPU恢复信号，仍不能排除过长或错误的GPU任务。最后一次点击按下和松开均只向Guest投递一次，不支持该次被重复投递，但不据此授予完整输入矩阵通过。

DropBox从9条增至13条，新增Blender及相关系统GPU进程记录；进程事件独立确认同秒多进程退出。系统持久化了约7MB的KGSL快照，普通ADB读取持久文件及sysfs快照均被权限拒绝，devcoredump临时data已不存在；未取得快照内容或具体着色器、GPU指令，不能宣称指令级根因已定位。Android自动恢复宿主Activity的进程重建来自系统日志，Agent没有重开Blender。外部采集在旧宿主退出后继续约75秒，结束后确认Blender进程已不存在。

静态核对固定Mesa26.2.2官方源码与[Turnip调试说明](https://docs.mesa3d.org/drivers/freedreno.html#gpu-hang-debugging)：KGSL队列创建使用默认上下文类别及抢占样式，故日志ctx_type=unknown不表示软件渲染；是否需要不同提交或抢占契约仍待验证。官方文档列出preempt_optimize，但该版本的tu_autotune仅在可直接选择性能计数器时支持此项，KGSL设置is_perf_cntr_selectable=false，因此不能把该环境变量当作当前可用修复。官方RD采集入口也不能直接套用DRM/MSM前提；KGSL路径的具体捕获能力须单独核实。优先方向是视口选择/重绘提交、Zink/Turnip同步及KGSL抢占兼容，尚无依据修改Blender为“开启硬件渲染”、关闭系统恢复或加入软件回退；产品补丁及原故障复验均未完成。

### 独立实时采集链准备

2026-10-18，继续实施GPU故障定位，沿用Debug1.0.44、Blender5.2.2-1及Mesa26.2.2/gpu-rev-17。新增[scripts/gpu-trace](../../scripts/gpu-trace/README.md)作为独立诊断工具，使用固定Mesa归档头文件、项目ARM sysroot及glibc工具链构建，不修改Blender二进制、Mesa源码或制品、APK、应用中心清单和正常启动配置；依赖的[Khronos Loader接口](https://github.com/KhronosGroup/Vulkan-Loader/blob/main/docs/LoaderLayerInterface.md)已核对，实际采用接口版本2。没有安装隐式层，诊断环境只随本次Guest进程生效。

采集库串联Vulkan命令缓冲区编号、部分绘制/查询/屏障计数、提交与等待开始/结束，以及KGSL上下文、提交timestamp、同步依赖和现有查询的完成进度；同线程嵌套编号把Vulkan提交关联到KGSL。Blender脚本仅添加视口CPU阶段与硬件后端心跳，不执行操作器、注入输入、改首选项或读取工程正文。每类JSONL最多3个约4MiB轮转文件；同步写入及CPU回调会扰动时序，未覆盖的API不能当作零工作量，没有命令、着色器或纹理正文，仍不能仅凭这些元数据确定具体GPU指令。

主机检查通过参数及返回值透传、错误码保持、不可读ioctl参数、未支持入口返回NULL、命令关联、私有输出拒绝和三文件轮转；ARM Guest无GPU自检确认PRoot中可读取同进程参数。首次正常启动因诊断层接口协商错误而只取得KGSL数据，已修正接口版本与全局函数查询，先用无GPU命令的实例/枚举探针核实实际加载，再精确停止唯一自建默认场景窗口并启动最终采集版本。该次补验针对诊断工具自身，不是再次复现牛油果；原始快照及系统GPU保护保持。

最终真机Blender进程同时记录vulkan_instance及vulkan_device；正常启动的32次Vulkan提交全部关联到KGSL，全部argReadable=1且提交返回成功，原有进度查询与等待可见。定时心跳持续报告OPENGL、Zink/Turnip/Adreno840及BLENDER_EEVEE，实际1920×1080 Surface显示默认立方体、相机与灯，非黑帧；只验证Android Surface像素，不代替头显最终合成。诊断入口沿用单PRoot、单Smithay与用户身份，但绕过普通应用音频启动约束；原故障Surface为2151×1210，不能以当前默认场景和几何下未失败推定问题已修复。

用户明确授权新增一次手动触发后，重新确认相同Blender进程、有效Surface及外部采集在线；该次触发及后续取证现已完成，结果见下节。原始证据仅在忽略目录`tmp/spatial-device-debug/gpu-trace-20261017163952/`，诊断库不进入应用供给。

### 实时采集定位到未完成提交

2026-10-18本地时间，沿用上述Debug、Blender及GPU版本；用户在原窗口加载牛油果并手动触发，Agent未注入点击或按键。下表统一使用设备UTC日期2026-10-17，不与开发机接收时间混排；开发机时钟约慢9.8秒，资源记录同时保留设备时间。诊断窗口初始Surface为1920×1080，原先无进程内采集的故障为2151×1210；本轮复现说明故障也能在当前诊断配置出现，不代表所有尺寸或正常商店入口已验证。

|设备UTC|证据|
|---|---|
|17:01:27.046|Blender加载完成标记，场景为BLENDER_EEVEE|
|17:02:50.645|KGSL序号1961提交；之后的完成查询证明该批已完成|
|17:02:52.857／52.954|故障前最后一次左键按下／松开，Guest各接收一次|
|17:02:52.962|Vulkan提交29370与KGSL上下文72、序号1962关联，两个接口均返回成功|
|17:02:52.963～17:03:02.968|已有完成查询持续返回1961，未到1962|
|17:03:02.968|内核报告该上下文10000ms无进展，同时GMU抢占故障；系统恢复结束Blender及空间运行时|

外部采集完整保留1962组Vulkan和KGSL提交开始／结束，全部成功、全部可读参数且逐组关联，无无效JSON行。最后提交的Vulkan调用耗时约0.211ms；这只证明提交接口返回，不证明GPU完成。其后上下文72的98,667次已有完成查询均成功返回retired=1961，覆盖约10秒；内核同时给出submitted=1962、sop=1962、eop=1961，支持新批次已经开始而没有完成。GPU busy=99%、频率902MHz、inflight=27，仍不能单靠忙碌率区分过长任务与死锁。上一批完成排除了“所有提交都未执行”的解释。

最后提交的元数据如下；命令缓冲区编号由诊断层生成，计数只覆盖已拦截入口，不代表完整GPU工作量。

|批次内对象|绘制|计算分派|屏障|图像读回／查询|
|---|---|---|---|---|
|命令缓冲区29295，先提交|0|0|6|0／0|
|命令缓冲区29294，后提交|1|3|41|0／0|

提交的两个Vulkan批次等待信号量均为0，第二批只发出1个信号；KGSL同步依赖数也为0，因此降低了本次提交等待外部信号未到的可能性。内部屏障、命令处理器等待、着色器行为、资源依赖及抢占问题仍未排除。上一条已完成的1961也记录1次绘制和3次计算，不能凭相同数量指定哪个调用有错，或宣称任务负载很轻；当前没有每条命令的顺序、分派规模、管线编号或GPU执行位置。

固定Blender源码的[选择结果读取](https://github.com/blender/blender/blob/v5.2.2/source/blender/draw/engines/select/select_instance.hh)包含存储屏障、异步读回与读取；选择片元通过32位原子操作写选择结果。结合三维视图点击，选择路径是后续关联重点，但现有元数据尚未直接映射到该函数或某个着色器。下一步诊断目标是为最后批次补充有序API元数据和受限的静态阶段标记，区分绘制、3次计算及屏障，再按实际责任修复Blender或Zink/Turnip；在取得该证据前不增加全局flush、修改抢占策略或关闭保护。若需要GPU指令级快照，应由具备权限的设备维护方导出，本轮普通ADB读取约7MB的新快照仍被拒绝，不继续重复尝试同一权限边界。

故障前最后资源采样为17:02:59.337，宿主和Blender均在，系统MemAvailable为2,818,064KiB，约2.69GiB。该轮没有独立采集Blender常驻内存峰值，不能套用前轮658MiB；明确退出链仍为GPU恢复而非内存耗尽。DropBox从13条增至17条GPU_NO_RETIRE；宿主进程由Android自动重建，Agent未重开Blender。外部采集在旧宿主退出后继续约75秒完成，之后确认无Blender进程，逐字节核对设备残留GPU及视口日志与开发机副本一致，再精确删除两次自建诊断缓存目录；原工程、用户配置和共享环境保留。

忽略目录内保留`capture-verification.json`、`key-gpu-evidence.jsonl`、`last-submit.json`、`cleanup-verification.json`及原始系统／进程／资源／轮转日志，SHA-256清单用于后续复核。新增的一次故障授权已使用，不自动扩展触发次数。当前定位到未完成提交及其命令缓冲区，尚未定位具体指令或确认责任层；产品修复、原故障修复复验、完整GPU Gate及Android Release均未完成，应用保持unverified。

### 自动捕获与无窗口重放

2026-10-18，用户要求先处理GPU提交超时，并获取可脱离Blender重放的工作负载，避免每次人工打开工程与点击。新增[scripts/gpu-replay](../../scripts/gpu-replay/README.md)，使用固定GFXReconstruct SDK1.4.363.0、commit `4401228c791b11fb7ea15b93795cbd1e938307c0`，依赖commit、工具来源和许可见`inputs.json`；项目glibc ARM64工具链已完成捕获层、重放、结构检查和转换工具构建。没有更新APK、Blender、Mesa制品或默认启动配置，仍为Debug1.0.44及原硬件路径。

该诊断与仅记录元数据的gpu-trace分开：按用户获取重放样本的明确要求，GFXReconstruct保存固定CC0牛油果工程所需的Vulkan调用、着色器和资源状态；只对自建Blender进程启用，不记录其它应用或用户作品。样本保存在权限受限且被Git忽略的目录，不上传。采用page_guard跟踪CPU映射更新，会改变内存映射及执行时序；捕获结果必须实际验证，不能推定与未插桩现场完全等价。默认逐包flush降低故障时丢失尾部的风险，不延长GPU超时或关闭系统恢复。

首轮自动流程启动时直接打开固定工程，确认1920×1080真实Surface后，以一次性控制文件调用三维视图选择操作器，不经过Host输入、不保存原工程。选择完成约48ms并正常退出；实际Surface可见牛油果及明显材质噪点，不能授予材质正确或应用审核通过。捕获为42,260,595字节、65帧，SHA-256 `1e7b53f8f44adc8234badff6b91aca1f765c47281f064d7039c8bda72d43b4ce`；结构检查返回0，包含119个图形管线、43个计算管线及88次设备内存分配。原始证据在忽略目录`tmp/spatial-device-debug/gpu-replay-20261017174343/`。

同设备独立gfxrecon-replay进程以offscreen交换链重放65帧，约3.06秒完成，不启动Blender或创建Linux窗口，宿主未退出；捕获及重放各记录247次KGSL实际提交。重放保留真实fence查询，不跳过失败调用或移除不支持特性；offscreen适配和pipeline cache数据计数调整仍须在判断等价性时考虑，末尾记录1个管线对象未销毁警告。该结果证明可重放链路，不是原超时已修复或故障样本已取得。

原故障是在已打开默认场景的进程中再加载工程，且末两次点击相隔约2.3秒；首轮启动即加载工程的自动样本不完全覆盖该顺序。当前准备reload场景，在同一窗口先加载工程，再按现场间隔自动执行两次选择，单轮上限180秒、每文件3GiB，失败不自动重试。首轮正常退出按Blender默认行为写了Guest临时恢复文件，原工程及首选项未保存；后续诊断将TMPDIR隔离到本轮私有缓存。具体超时指令和产品修复仍待证据，不以正常样本替代故障复现。

### 无窗口重放定位到同一GPU抢占故障

2026-10-18，沿用Debug1.0.44、Blender5.2.2-1及Mesa26.2.2/gpu-rev-17，在`reload`场景完成第二次自动捕获和同设备独立重放；原始证据仅在忽略目录`tmp/spatial-device-debug/gpu-replay-20261017174804/`。捕获为54帧、50,129,090字节，SHA-256 `9b87482c99a82aba9ec21cafad52a0ecfe61a44fcd9af5a0c61478813af0cce8`；GFXReconstruct 1.0.5-unknown(4401228)，Vulkan1.4.363。Blender实际渲染器为Zink Vulkan1.4 Adreno840 MESA_TURNIP，场景为BLENDER_EEVEE牛油果，1920×1080。

|设备UTC|证据|
|---|---|
|17:49:27|捕获开始；17:51:27.477 Spatial报告渲染冻结|
|17:51:28.369|GMU记录`Preemption Fault`，KGSL记录Blender ctx75 ts197、`Fault id:2`，status `00FE5707/00FC1306/00FC1346/00880004`；持久化约7MB快照|
|17:51:28|捕获中最后一条`vkQueueSubmit`（capture index 191391，命令缓冲区454/453）返回`VK_ERROR_DEVICE_LOST`；其后3次present均返回同一错误|
|17:53:25.398|独立`gfxrecon-replay --swapchain offscreen`重放最后一条KGSL提交ts197进入队列|
|17:53:35.416|内核`hwsched stuck watchdog`记录ctx75 ts197、`no_progress=10008ms`、`sop=197/eop=196`、`count=1`、`busy=99%`、`gpu_fault=0x0`；同时GMU抢占故障，status与捕获完全相同|
|17:53:35.415～36.575|stabd按`GPU_NO_RETIRE`结束gfxrecon、OpenXR、Spatial运行时和透视服务；SpatialStudio宿主pid789退出并由Android重建为pid16236|

捕获与重放使用不同进程、不同交换链和826/902MHz两档频率，仍在同一提交序号和同一组GPU状态寄存器上失败；这排除了宿主窗口、Surface、Blender界面路径及随机/热因素。重放日志进一步显示只有Turnip上下文为`sop=197/eop=196`且`gpu_fault=0x0`，OpenXR、Spatial运行时和透视服务均为`sop=eop`、`gpu_fault=0x2`，属于同一GPU被占用后的连带无进展；多进程退出来自PICO的GPU恢复策略，不是内核panic或设备重启，日志中的up时间与boot目录均未重置。

最后一条提交等待信号量为0，不含外部时间线等待；其两个命令缓冲区包含3次1×1×1计算分派和19次小规模绘制（顶点数16/3/6/20/24/26/10/1812等），没有超大draw。捕获时该提交本身返回`VK_ERROR_DEVICE_LOST`，重放时同一ts197进入队列后永不退休，因此触发点在GPU执行或抢占路径，而不在Host侧。3次计算分派与此前点击现场的提交特征一致，选择/读回路径仍需作为重点关联；具体是Turnip命令流的抢占安全点、Zink/Turnip同步，还是A840固件抢占实现，现有证据仍不能唯一确定，逐指令/着色器结论需要GPU快照或驱动侧分析。

设备内核为5.10.162-00573-g41a79e63154（2026-09-29构建），使用厂商KGSL；普通ADB读取`/data/vendor/gpu_snapshot`和sysfs快照均被拒绝，devcoredump临时数据已不存在，因此未取得IB/寄存器内容。公开的A8xx/A840 drm/msm抢占支持在2026年才提交并同样设置10秒抢占watchdog，但本设备为厂商KGSL，不能直接套用该实现；Turnip的KGSL后端仍以默认上下文类别提交，是否需要显式抢占契约尚未证明。下一步是把`commands.gfxr`及本页时间线交给Mesa/Turnip或设备维护方，并可用`TU_DEBUG=sysmem`做一次GMEM/系统内存对照；该对照会再次触发GPU恢复，须用户另行授权。产品、APK、Mesa制品和系统恢复配置均未修改，原故障未修复，Blender审核保持unverified。

### 真机与x86_64模拟器重放对照

2026-10-18，用户要求在同一捕获上分别对真机和Windows启动的PICO模拟器重放。真机沿用`gpu-replay-20261017174804`的捕获与工具，经Debug `RuntimeProbeService`的`LAUNCH_ARGV`诊断路径启动；证据在忽略目录`tmp/spatial-device-debug/replay-confirm-20261018051518/`。远端`emulator-5554`为`swan_x86_64`/`pico_spaceos_emulator_x86_64`，Android16/API36，`ro.hardware.egl=emulation`、`ro.hardware.vulkan=ranchu`，无`/dev/kgsl-3d0`与`/dev/dri`；其`20260815` Guest rootfs无`/opt/spatial-gpu`和GPU供给标记，`/usr/lib`也没有Vulkan loader/ICD。

|目标|结果|
|---|---|
|真机PB3310PGL7140011B|重放进程`gfxrecon-replay`运行约10秒；内核`hwsched stuck watchdog ctx=71 ts=197 no_progress=10004ms busy=99% gpu_fault=0x0 sop=197/eop=196`，GMU `Preemption Fault`，status仍为`00FE5707/00FC1306/00FC1346/00880004`，`Fault id:2`；stabd按`GPU_NO_RETIRE`结束gfxrecon、Spatial运行时、透视服务、QQ与OpenXR，宿主pid10371退出并由Android重建为pid1095。|
|模拟器emulator-5554|同一`commands.gfxr`（SHA-256一致）和`gfxrecon-replay`已暂存并由同一`LAUNCH_ARGV`诊断入口请求；Guest会话在Houdini下启动失败`code=4006 hello timeout after 5000ms`，随后`guest_cmd_launch code=4008 outcome=NotRunning`，未生成`replay.stdout`，没有任何GPU提交。|

真机第二次重放把上下文号从75变为71，但提交timestamp、`sop/eop`、10秒阈值、GMU抢占故障和四个status寄存器与首次完全一致，说明故障指纹与上下文编号无关。模拟器宿主侧的合成器实际渲染器为`Android Emulator OpenGL ES Translator Adreno (TM) 740 (ANGLE (NVIDIA GeForce RTX 5090 D v2)))`，`wayland_core::run`明确报告`kgsl_opened=false kgsl_chip_id=0`；因此模拟器既没有真实Adreno 840，也没有厂商KGSL，且ARM64 Guest在x86_64 Houdini下连会话握手都未完成。该结果只能证明模拟器不能执行同一Turnip/KGSL路径，不能反证捕获命令流安全或故障与GPU无关。模拟器暂存缓存已按精确路径删除；产品、APK、Mesa制品和系统恢复配置未改，原故障未修复，Blender审核仍为unverified。后续同类GPU故障测试只安排真机重放，模拟器不作为验证目标，除非明确只需要宿主UI检查。另：2026-10-18用一个不依赖SpatialStudio/Blender/Turnip的最小Android APK（仅GLES 3.2长计算着色器）在真机复现了同一类`GPU_NO_RETIRE`：约10秒后stabd杀死PoC及OpenXR、Spatial运行时、systemui、QQ等，空间栈重启；该Activity被系统作为top-activity重建后可再次触发，force-stop/卸载后停止。最小制品与源码仅在忽略目录`tmp/gpu-dos-poc/`，不提交、不分发；这证明该DoS类别不限于Turnip路径，安全影响与修复需按平台级本地DoS另行评估。

## Guest KGSL应用级早停实验失败

2026-10-18，曾针对确定性未退休提交实现通用实验候选，不按Blender名称、窗口、画面变化或工作量特征判断。实验Mesa补丁仅在显式设置`TU_KGSL_HANGCHECK_MS`时启用；每个Turnip KGSL队列在成功提交后由CPU线程读取该上下文真实`KGSL_TIMESTAMP_RETIRED`，连续无进展到阈值后记录context、submitted、retired并向当前launch独立进程组发送`SIGKILL`。该机制能观察退休进度和结束进程，但不能撤回已经提交的命令，也没有KGSL按上下文复位能力。

锁定Mesa26.2.2从干净归档应用0001～0009补丁并完成1317个目标的ARM64交叉编译；GPU制品SHA-256为`6b11189241dec876fdcaa8f6ca125e6e7fb00e73e04b45141d344378dbf6c0dc`，补丁SHA-256为`81d9074ef24264188c431e6d69d3c69e244fafe901a2616b78065db7fcd975fd`，GPU修订为`gpu-rev-18-mesa-26.2.2-kgsl-hangcheck`。19项源码等待边界、3项Mesa升级一致性、runtime-supervisor 86项及app 102项Debug JVM测试、模块边界和完整Debug构建当时通过；这些只证明实现和普通窗口没有立即失败，不证明GPU故障已被隔离。

第一次危险复验使用固定reload capture，ctx78的ts197停在retired196后约4.10秒记录`submitted=197 retired=196 no_progress_ms=4000 action=kill_launch`，重放进程退出且短观察窗内宿主进程与DropBox计数未变。当时据此写出的“没有新的GMU抢占故障、该路径已受控”结论是错误的：后续检查持久化内核日志发现UTC07:41:20仍出现GMU `Preemption Fault`并归因到同一gfxrecon ctx78 ts197。进程退出、15秒内DropBox未增加和宿主PID暂时不变不足以证明GPU恢复路径没有启动；offscreen重放也不能替代实际Blender交互入口。原始证据保存在忽略目录`tmp/spatial-device-debug/gpu-replay-20261018074026/`，不提交或上传。

用户随后通过正常应用入口手动打开牛油果工程，给出了决定性反证。UTC07:48:49启动的`launch-cf9fa8f9-b887-45c2-9818-938490d0023f`运行`/usr/lib/blender/blender --gpu-backend opengl`，Blender pid11533加载工程后，保护在ctx78上记录`submitted=58 retired=57 no_progress_ms=4000 action=kill_launch`，证明环境变量确实到达实际Blender且进程组结束逻辑被执行；约到UTC07:49:11，内核仍记录10秒无进展、GMU `Preemption Fault`和`Ack aborted for context unregister seq: 1598 ctx:78 ts:58 fault:0x2`，责任仍归因`blender[11533]`。随后SpatialStudio pid27916退出并由pid27918重建，DropBox新增OpenXR、Spatial Runtime、透视服务和QQ的GPU_NO_RETIRE处置记录；系统没有内核重启，但PICO空间栈和共享GPU上下文被平台恢复波及。只读取证保存在忽略目录`tmp/spatial-device-debug/20261018-165013-505072-collect/`。

该结果证明4秒用户态早停不能把此故障限制在单个应用：命令在早停前已经使GPU/固件进入无法由进程退出恢复的状态，连context unregister确认都失败。PRoot的独立进程组和`SIGKILL`按预期工作，因此这不是“PRoot没杀掉应用”；普通应用UID也没有公开的按上下文GPU复位接口。失败的rev18 Mesa补丁、制品清单、产品配置、运行器环境过滤和后续看门狗设计均已撤销，GPU供给恢复普通rev17路径；SpatialStudio不再观察GPU退休进度、判断应用卡死或据此关闭Guest应用。

撤销后的Debug APK曾使用客户端清单1.0.44与冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`完成构建，APK SHA-256为`3f4dfd68666f809d5d77d0ca7f46d2cbd057d8ab49efa16fce9fc6b415330503`；工程资产和APK内嵌Mesa均为rev17锁定SHA-256 `ec20e954b95daa8b6011ec268e290216916f8abb589e92755accf7829aa7c80d`。设备原安装与该Debug签名不一致，按授权卸载重装，SpatialStudio应用数据、rootfs、Linux home、已装Linux应用与设置因此被清除；从设备回读的base.apk与本地APK SHA-256一致，随后默认smoke `20261018-172126`在不创建Linux/GPU测试窗口的范围内验证targetSdk36、arm64-only、rootfs READY和guest-base AppStream overlay，报告位于忽略目录`tmp/smoke-device-20261018-172126/report.md`。该smoke只证明当时恢复了rev17基础环境，不证明Blender安全，也没有重新执行已用完预算的危险故障操作。

PICO官方中文资料访问于2026-10-18，[索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)声明PICO OS6.1语料；[性能与调试总览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_总览.md)、[常见性能瓶颈](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_排查常见性能瓶颈与问题.md)和[空间容器与空间状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_了解空间容器-&-空间状态.md)描述多任务资源调度、帧率/负载排查及容器模型，但没有公开普通应用可调用的单GPU上下文复位或隔离接口。目标设备为OS6.2.0，不能用6.1公开语料证明6.2内部没有未公开能力；当前可实现边界仍以普通UID权限和真机系统记录为准。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不实现用户态GPU看门狗或按判断关闭应用 | 普通UID无按上下文复位接口，Host退出不能保证KGSL context注销 |
| PRoot | 独立进程组继续用于生命周期，不承担GPU恢复 | `setpgid`与`SIGKILL`已生效，但context unregister仍失败 |
| Linux公共环境 | 完全撤销修订18及运行器过滤，恢复普通rev17 | 退休监控不能阻止已提交命令卡死GPU |
| 共享平台 | 请求驱动/固件提供可抢占边界、按上下文恢复或故障隔离 | 实际Blender与原生Android PoC都能触发全局恢复 |
| 应用自身 | Blender从应用中心及本地应用列表下架，仅保留命令行操作 | 当前产品无法保证打开该工程不波及设备空间栈 |

不再自动或手动复验该危险故障。实际Blender原故障操作失败，应用级爆炸半径没有受控；Android Release不在本轮范围。后续等待Turnip/KGSL/固件或PICO平台提供并经真机证明的按上下文抢占/复位隔离，SpatialStudio侧不继续设计用户态早停方案。

## 高级说明页与管理窗口统一滚动条

2026-10-15，PICO Swan、Android16/API36、PICO OS6.2.0，Debug应用中心清单1.0.38，沿用deepseek-harness-20261015-r3与冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`。最终APK SHA-256为`42d49fb0671be426acf8189c327441854857a7354e6325aa7d98c5675263ac2a`，同签名覆盖安装且未清数据；不修改应用包、Guest身份、PRoot启动或已有GPU路径。

主窗口新增“高级”标签，采用用户审核的中文文案，配套英文资源：介绍PRoot/Arch Linux ARM与Wayland架构、分行编号的三项能力和限制、Guest root的`su -`/初始密码/`passwd`/`exit`操作，以及应用提议、PR贡献说明和独立的邮箱/GitHub占位文字。页面仅展示说明，点击不执行命令或切换身份，不生成虚假联系链接；本轮没有执行su或修改Guest密码。

公共`ManagementScrollbar`统一覆盖首页、应用中心分类/网格/详情、窗口列表、下载更新、高级、设置左右栏和顶部横向导航。样式为4dp圆角位置滑块、28dp最小滑块长度，滚动时显示，停止900ms后以180ms动画淡出；内容没有溢出时隐藏，绘制层不捕获输入。首页与下载更新同时具备纵向滚动容器；运行列表支持LazyListState，应用网格支持LazyGridState，其余正文与侧栏使用ScrollState。顶部标签为横向样式，并对齐最右侧设置标签下划线。

主机验证：最终Debug构建、99项app JVM测试、模块边界、23项中英文新增资源一一对应与XML解析通过；已有导航测试自动覆盖ADVANCED的保存/恢复与非应用详情约束。包含公共滚动条的前一份APK基础smoke用时17.6秒，targetSdk/ABI/Debug入口/rootfs/overlay检查通过；最终只调整设置标签的8dp对齐，重新构建/单测并保留数据安装，未重复完整GPU/窗口矩阵。

真机实际画面：1760×1200管理窗口中，中文高级页介绍、运行架构、三项能力/限制、root命令区及底部联系占位可读，段落自动换行。高级ScrollState、应用LazyGrid和分类侧栏都取得滚动中及静止后的PixelCopy；滑块所在列的最大alpha由189变为0，静止后该列非透明像素由854变为0。最终APK的应用网格滚动、分类侧栏滚动、设置页面及顶部标签对齐已取证。空窗口列表和未溢出的设置栏无滚动条；不额外创建Linux窗口来制造溢出。

证据范围：高级正文、命令/联系区和普通ScrollState的画面来自同轮前一份APK `671f165a5a4e5eb25bccf4f28b4d5d3b64fb6720508ce78539d1541b3220c517`，该部分代码与最终版相同；最终版补验网格/分类侧栏及设置导航。现场页面后续发生切换，且主窗口曾返回`Window doesn't have a backing surface!`，恢复前台后继续取证；英文切换未取得可靠运行证据，不记通过，不继续干扰现场界面。英文资源已编译检查，窗口列表溢出、顶部横向溢出、头显实体手感及最终光学观感未覆盖；Android Release不在本轮范围。

通过Debug既有`management_capture`、`management_tap`和`management_swipe`在当前管理Activity内串行取证，设备JSON/PNG在拉回后逐项清理。原始透明PNG及为阅读而叠加浅底的`*-on-light.png`保存在忽略目录`tmp/advanced-page-session/`；浅底图是分析视图，不是PICO Shared Space最终合成。没有新建Linux测试窗口、安装Linux包、修改文件授权或执行root操作。

构建使用项目内工具链与匹配的供给输入：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :app:testDebugUnitTest checkModuleBoundaries -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.38.json -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db --console=plain)
bash scripts/install-linux.sh --configuration Debug
```

## Blender应用中心下架与普通运行路径恢复

2026-10-18，按最终处置撤销全部用户态GPU早停实现和产品设计。`GuestAppLauncher`恢复普通环境合并，不再过滤或识别`TU_KGSL_HANGCHECK_MS`；对应测试、Mesa修订18补丁、制品清单及构建期临时防护均不存在，GPU供给保持rev17。静态检索确认SpatialStudio、scripts、upstream及版本清单没有该实验符号；未增加其它GPU进度监控、自动归因或按判断关闭Guest应用的替代实现。

客户端清单1.0.45基于已提交的1.0.42正式基线，官方应用列表、推荐顺序和展示资源均不含Blender；`blender.desktop`仅作为`manualOnly`隐藏入口进入共享策略，使手动安装不回落到“其他应用”。`no-blender-20261018-r1`由不含Blender的冻结基线生成，完整desktop审查46项通过；最终包含376个包、19个合集、21个下载应用，总大小12,323,325,725字节，目录SHA-256为`59400ecf6a0c6f5f94b25b7b62501b18666f509747a5a97e74f43a548914c672`，统一合集核验通过且没有Blender合集。Blender配方和已签完整合集独立保留，只供文档中的显式命令行安装、卸载与启动。

匹配Debug构建生成21个应用入口，app、app-catalog测试及模块边界随362个Gradle任务通过；APK SHA-256为`bc4d56fd065c84044c263b12f04fc98879b47a956bf66c8390b5cfc78b956e65`。同签名覆盖安装到目标真机，没有清除rootfs、Linux home或已装应用；Debug只读状态报告`clientVersion=1.0.45`、“全部”22项、“其他应用”4项、已安装6项，完整JSON中没有`blender`。本轮没有启动任何Guest图形应用、Blender、GPU探针或重放，不构成厂商问题修复或GPU安全验证；Android Release不在范围。

## Linux内容圆角抗锯齿

2026-10-15，PICO Swan、Android16/API36、PICO OS6.2.0；Debug客户端清单1.0.37，供给deepseek-harness-20261015-r2，APK SHA-256为`77f02349d2e5462f8db46df625dd654184b3b8c3ee8ff4f57c6be0e28c35735c`。同签名覆盖安装、未清数据，沿用与签名供给匹配的冻结guest-base `9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`，未变更应用包、首窗比例、透明frame或圆角半径。

问题与证据：现有Chromium实际Surface为1577×1102，左上与右下24×24区域的alpha只有0/255，放大可见逐行阶梯。原`rounded_corner_cutouts`以每行整数矩形清除圆外像素，没有亚像素覆盖率。非launcher的12dp透明frame用于避开系统32dp外框裁切，可见内容另设8dp圆角；粗糙来自内部裁切，不能通过继续扩大透明frame解决。

修复：移除FBO的整像素scanline清除，在既有最终GPU blit上使用高精度圆形距离计算一个物理像素宽的alpha覆盖率；预乘RGB与alpha同步衰减，保持内部像素清晰且避免暗边。四角共用`content_rect`与半径，保持外部popup/transient、原有纵向翻转、每帧透明clear及radius=0矩形路径，不增加CPU读回或上传。

实际像素：1920×1080方向探针的四角逐像素镜像一致，16px半径获得`0,14,45,60,92,139,155,204,236,253,255`共11档alpha；四象限红/绿/蓝/白及中心蓝正确，半透明边界的PNG原色保持饱和（误差≤2），未见暗边；重复呈现的alpha完全一致。新方向FNV hash为`15729397130852663693`，在这些像素断言通过后同步更新smoke参考；旧版本hash失败事实不改写。

正常入口终端取得2148×1200实际画面，缩放到1400×900后实际字符网格内容约1393×893；Activity重建及重复采样均保持连续alpha，正常关闭通过。终端自身保留透明顶行，缩放纹理边缘存在约1级量化差异，检查扣除透明余量并容许2级误差；不能把字符网格余量误判为圆角不同。共享Turnip/Vulkan与Zink/OpenGL的L1固色实际四角、中心RGB(16,32,48)及真实L1路径通过；popup配置/提交/像素变化/外点关闭、subsurface叠放像素与各窗口正常关闭通过。原始报告为`tmp/rounded-corners-session/render-regression.md`，专项57项断言通过，不等同完整矩阵。

主机67项window-host JVM、7项renderer同步检查、模块边界、Rust格式与Android原生交叉编译通过。一次正常终端开闭及五项共享渲染用例串行执行，只关闭本轮自有窗口，不跑完整smoke或额外压力循环；本地像素、对比图与报告位于`tmp/rounded-corners-session/`，PixelCopy设备临时文件已清理。此项不改变P6-011整体回归状态，内置媒体播放器仍使用原Android圆角路径，未在本轮重测。

官方核对：2026-10-15访问[中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[窗口圆角FAQ](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_视频_视频常见问题_能否修改窗口圆角或创建方角窗口？.md)，当前索引声明6.1语料，FAQ说明WindowContainer圆角为固定32dp且无修改API；本项目BOM仍为6.0.0，不据6.1语料推导新版API兼容性。本次只修改既有GLES内部内容裁切，无SDK变更。PixelCopy证明提交给Android的像素，PICO Shared Space最终合成和头显光学观感仍待用户目视确认；Android Release不在本轮范围。

复现构建与观察入口（首次构建需先按README准备项目内工具链，设备操作遵守scripts窗口预算）：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :spatial-window-host:testDebugUnitTest checkModuleBoundaries -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.37.json -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db --console=plain)
bash scripts/install-linux.sh --configuration Debug
python3 scripts/device_debug.py windows
python3 scripts/device_debug.py capture --window-id <刚列出的目标windowId>
```

## AVF可行性结论

2026-10-12，PICO Swan、Android16/API36、PICO OS6.2.0，固件增量20260929123621。当前固件提供Gunyah且仅支持受保护VM；在保持现有固件、普通应用运行域和可信启动链的条件下，AVF暂不作为替代PRoot运行自定义Arch Linux的产品路线。重新评估须先取得固件认可的镜像签名或厂商提供的合法自定义客体启动支持。

### AVF受保护虚拟机最小演示

Debug真机已验证：独立应用通过开发管理权限导入受保护Microdroid，执行自行编译、由开发密钥签名的原生任务，完成vsock随机挑战响应并以退出码0结束，无需root或厂商为任务代码单独签名。这证明自有任务代码可在系统提供的客体中运行，不证明自定义内核、完整Linux、GPU或硬解可用。

### AVF运行Arch Linux ARM内核

官方linux-aarch64 7.2.9-1包的PGP签名及自有AVB封装本地核验通过，但真机pvmfw拒绝该AVB公钥，返回`Public key used to sign data rejected`并复位。阻断发生在Linux获得控制权之前，Arch内核本身的兼容性未验证；有效签名不等于启动固件信任该签名者。已达到当前范围的停止线，临时探针、镜像、密钥、APK及实例均已清理。

接口与引导合同依据：[Android16 AVF API](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/android16-release/libs/framework-virtualization/README.md)、[pVM镜像签名](https://android.googlesource.com/platform/packages/modules/Virtualization/+/refs/heads/android16-release/guest/pvmfw/README.md)。上述Debug证据不替代Android Release验收，也不证明AVF在其它固件或受支持签名条件下普遍不可行。

## 应用数据清除与重置

2026-10-09，PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815；最终同签名Debug客户端1.0.15覆盖安装，未清除Android应用数据、rootfs或Linux home。应用构建/部署skill及默认prompt已同步数据归属核实、确认与测试规则；14入口/12款软件逐款审计，8款固定版本策略覆盖10入口，Thunar、Mousepad、Remmina、QQ未启用，该数据清理策略现已取消，当前规则见[普通卸载与合集契约](../../AppCenterServer/docs/bundle-contract.md)。

本功能依赖已验证的结构化事务基线及固定数据策略，复用现有P6.1-008包移除/索引实现；该任务的完整共享依赖变更回归仍按原范围开放，不因本功能通过而勾选。

客户端使用APK固定的版本/desktopId/软件包身份及明确HOME相对路径，普通卸载保留数据；新增两项操作使用现有对话框组件和一次性确认，关闭详情取消待确认请求，过期或重复确认不执行。重置保留安装且不自动打开，LibreOffice三个入口共同生效。运行窗口、启动请求及真实Host UID后台进程检查在清理之前执行；共享文件系统实现使用SecureDirectoryStream及NOFOLLOW_LINKS，拒绝重定向根/祖先和共享数据库，内部软链接只解除链接。卸载成功才清数据，失败/未知不清理，清理失败单独报告，重索引不重复删除。

| Debug验证 | 实际结果与范围 |
|---|---|
| 主机模块 | 目录80项、rootfs42项、app99项共221项通过；服务器122项通过，覆盖版本/身份/套件、共享路径及其子路径、链接、后台helper、取消/重复、失败和重索引 |
| Android实际文件系统 | 自有app-cache夹具11项通过，8条策略逐一清除声明路径并保留自有文档；重定向根不删除任何目标、共享数据库拒绝及当前产品UID进程扫描通过 |
| imv重置 | 自建配置经取消与过期确认保留；新确认后Completed，三个声明位置不存在，5.0.1-4安装保留；通过正常应用中心入口启动 |
| 运行中拒绝 | 自有imv窗口存在时确认重置返回Failed，自建marker保留；仅关闭本轮窗口后继续 |
| imv清除卸载 | 取消保留marker，新确认后包卸载Completed、三个声明位置不存在、dataCleanupFailed=false；正常签名安装流程恢复5.0.1-4 |
| 普通卸载 | 另一次普通卸载/缓存重装中自建配置marker及文档正文保持，完成后精确删除自有夹具；不递归清理其他资料 |
| 实际像素 | 恢复安装后经正常入口及imv原生IPC打开480×300自建图片，等待解码尺寸后实际查看1600×900 Surface：红、绿、蓝、黄四块正确，比例居中；两次顺序开窗，无完整矩阵 |
| 恢复与清理 | 最终已安装应用及版本与本轮开始一致，GIMP个人sessionrc与先前已核实摘要一致；自有窗口、配置、文档及ADB staging清理完成，rootfs/home保留 |

本地目录和HTTPS文件服务本轮发现未运行，已启动并通过两项healthz、统一USB reverse及客户端catalogAvailable核验；恢复安装使用同签名目录和已核实缓存。没有变更分发身份、包签名或放宽来源校验。设备操作通过scripts/adb-linux.sh，临时脚本和证据仅位于tmp/app-data-management/及tmp/spatial-device-debug/；可复用的Debug入口为application_data_gate及application_data_request/cancel/confirm/state，只允许现有受控Debug调用者。

验证证明共享清理实现及代表性产品流程，不等于逐款登录后的全部资料实机重置，也不改变应用审核/GPU状态。PICO最终合成和头显中按钮布局/点击未作目视确认；APK Release不在本轮范围。

## LibreOffice恢复弹窗裁切与输入诊断

2026-10-16，用户报告当前LibreOffice弹窗无法点击；复用现有Debug窗口取证，未关闭用户窗口或清除配置。PixelCopy实际805×360画面显示文档恢复对话框，右侧说明与底部按钮被裁掉；这不证明应用主线程卡死。当前唯一有效Surface的peer仍为同一办公进程，恢复子窗口已通过显式parent迁入父容器。

事件显示父窗自然尺寸805×295、宿主最小高度360；子窗请求923×543后以临时溢出扩展父Surface至923×543，随后container_interactive重新应用父窗805×360边界，实际Surface缩回805×360。精确点击恢复列表复选框后，实际画面更新为未勾选；随后再次点击恢复原勾选，未执行恢复或丢弃，证明当前应用仍处理输入。共享宿主的迟到交互回调覆盖临时边界是已确认缺陷；修复后的实体点击与头显恢复流程已由用户确认正常。Android Release不在本轮范围。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前权限与窗口接口 | 现有容器可扩展至子窗所需尺寸 |
| PRoot | 不改：暂不修改调用和信号语义 | 当前没有Guest独有系统调用失败证据 |
| Linux公共环境 | 不改：保留套件及恢复数据 | 实际恢复界面已绘出 |
| 共享平台 | 修复：保留窗口所属的临时边界状态 | 溢出扩展后被交互回调恢复旧边界 |
| 应用自身 | 不改：不跳过文档恢复 | 尚未证明应用自身无响应 |

共享窗口层将自然约束与临时子窗目标分别保存在窗口所有者中，焦点回调、重复自然尺寸更新和Activity重建均消费当前有效边界；旧Surface尺寸与普通父窗resize不取消子窗扩展，只在合成器明确恢复时撤销。72项窗口模块单测（含三个临时尺寸事件顺序回归）、模块边界及Debug构建通过，匹配本机既有供给的客户端清单为1.0.42；修复APK SHA-256为a8b238b5ad93ebc5759f410bc88dbabd5064a75c4a239c74a17bfbb5a9ca84b5，用户授权后已同签名覆盖安装，dataReset=false，未清除Linux环境、配置或恢复数据。可复现入口为`python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.42.json --app libreoffice-writer --mode open`；共享回归为`bash scripts/smoke-device-linux.sh --apk tmp/libreoffice-dialog/app-debug.apk --full --quick --loop-count 1`。正常应用中心Writer入口重现恢复流程：先请求805×360，再为显式子窗扩展到923×543；迟到container_interactive仍应用923×543边界，当前Surface快照确认扩展尺寸保持。实际鼠标在12:40:16.777Z和12:40:17.874Z产生正常按下/松开事件，宿主与合成器按键去重均保留成对投递；随后恢复流程退出并进入正常Writer，期间未注入调试点击。恢复窗和Writer在抓取像素前均已由现场操作关闭，未取得本轮对应PNG；用户随后明确确认头显恢复弹窗已能正常点击并继续进入文档，原故障标已解决，不扩大为完整办公审核。最终固定APK的一轮完整Debug回归62/62通过，用时182.7秒，覆盖rootfs/overlay、单PRoot/Smithay、Mesa26.2.2 Turnip/Zink L1、方向、全屏、自然尺寸、显式parent、popup、subsurface及关闭，开闭循环为1；两次覆盖安装均未清数据，结束后实时窗口快照为空，自建窗口均已收敛。

2026-10-16联网读取[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[尺寸接口](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_调整-windowcontainer-的尺寸与材质背景.md)及[生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)，索引声明PICO OS6.1语料，项目SDK仍6.0.0。官方资料只证明像素尺寸接口和交互生命周期，不证明OS6.2.0实际回调排序；本次排序与裁切结论来自当前Debug真机事件和PixelCopy。未新增或替换SDK接口。

## LibreOffice启动链与历史配置复核

2026-10-14，按用户要求实施启动修复，先在Debug客户端1.0.30及供给libreoffice-startup-20261014-r1完成签名升级，后与微信部署合入Debug客户端1.0.32及供给wechat-center-20261014-r2；LibreOffice26.8.0-3（主程序仍为26.8.0.3）、GTK3 1:3.24.52-1、Glycin2.1.5-8、入口包1.0.30-1和rootfs20260815。同签名覆盖未清数据，安装记录保持；应用中心标准签名升级Completed且reindexFailed=false。用户接受此前必需的内部沙箱关闭，当前PNG/SVG后端未恢复原namespace依赖，也未替换系统bwrap。正常办公验证范围在本节末尾维护。

历史成功配置来自Git中的24b4cfc预检及8376585的父版本：早期26.2.5-2和后来26.8.0-2均选择`SAL_USE_VCLPLUGIN=gtk3`、`GDK_BACKEND=wayland`，普通Guest UID1000，中文环境`zh_CN.UTF-8`。Writer、Calc、Impress分别传`--writer`、`--calc`、`--impress`，包装器直接执行`/usr/lib/libreoffice/program/soffice.bin`，收到退出81时至多重试一次。旧公共Glycin包装替换bubblewrap并直接执行loader，跳过其namespace隔离；这不是LibreOffice自身的`--no-sandbox`参数。当前GTK3/Wayland和三个入口参数仍保留，10月7日兼容复核部署撤回了直启及旧图像沙箱绕过；Git在8376585中保存该变更。

| 检查 | 初始26.8.0-2诊断结果 | 结论范围 |
|---|---|---|
| 应用中心目标包装器 | `/usr/local/bin/lowriter`、`localc`、`loimpress`均不存在，主包已安装 | 初始结构化入口指向缺失程序；修复后正常入口另见后文 |
| 上游入口及实际文件 | `/usr/bin/libreoffice`为指向Guest绝对路径的软链接；目标soffice脚本6621字节，主程序67720字节 | 宿主`test -f`跟随该链接失败，不是Guest主程序缺包 |
| 原启动器版本查询 | `/usr/bin/libreoffice --version`退出1，报`/proc not mounted` | 还未到办公界面、图像解码和空间呈现 |
| 不显示启动图的版本查询 | 增加`--nologo`仍退出1，报告同一错误 | 该参数不能修复挂载检查 |
| 主程序版本查询 | `soffice.bin --version`退出0，输出26.8.0.3 | 仅证明主程序可加载和查询版本，不证明GUI可用 |
| 同一真实UID的宿主与Guest对照 | 两侧均拒绝`/proc/version`；Guest stat为EACCES/13；两侧`/proc/self/stat`元数据可访问 | 拒绝不是PRoot单独产生，不能靠虚拟root补权限 |
| 真实procfs检查 | 宿主和Guest的`statfs(/proc)`均成功，类型`0x9fa0` | `/proc`真实挂载；单个受限节点不能代表未挂载 |

包装器丢失归公共供给检查：`GuestProvisioner.stageAppWrapper`在宿主对拼接的Guest路径使用`File.isFile`和长度检查；改为检查`/usr/bin/libreoffice`后，其Guest绝对软链接被按宿主根目录解释，检查失败后删除小包装器。修复按Guest根目录解析真实目标并处理链接边界，保留卸载后清理和存在检查。当前公共检查通过GuestProgramPath解析绝对/相对链接及PRoot本rootfs链接，拒绝循环、越界、缺失和不可执行目标；以非空可执行文件替代4KiB体积阈值。五项路径回归与完整supervisor模块单测通过，最终Debug三个包装器均存在且版本查询退出0。

原启动器的第二处错误归LibreOffice检查语义。[26.8.0.3上游start.c](https://raw.githubusercontent.com/LibreOffice/core/libreoffice-26.8.0.3/desktop/unx/source/start.c)用`stat("/proc/version")`判断proc挂载，所有失败都报告未挂载并退出；检查位于启动主程序前，`--nologo`和`--headless`不抑制它。补丁以真实procfs类型检查替代该节点存在检查，保留检查失败、非procfs和真实权限错误的反馈，以及原启动器的Java初始化、单实例转发、信号转发和退出码重启。这是应用源码的机制修复，不需要伪造`/proc/version`、在PRoot吞EACCES或只提供直启参数；该补丁已编译、签名并经标准事务安装；实际检查函数的有效挂载、缺失、拒绝和错误类型四项主机检查通过，最终Debug仍拒绝version节点但三个上游包装均成功查询版本。

沙箱问题单独判断：旧配置关闭的是Glycin loader保护；当前2.1.5-8已为PNG/SVG配置真实宿主隔离后端，其共享验证见[公共隔离解码](#公共隔离解码与运行边界)。最终Debug的三入口已显示实际界面与工具栏图标，Impress模板缩略图也正常，没有恢复旧bwrap直执行shim；其它格式和完整办公功能仍按各自证据判断。若实际仍依赖此前的沙箱关闭，按本轮用户接受范围恢复并记录具体作用域；不能误套Electron的`--no-sandbox`，也不能把保护状态改变当作已补足宿主namespace能力。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不从普通应用授予受限proc或namespace权限 | 宿主和Guest同样拒绝version节点，procfs真实存在 |
| PRoot | 不改：不伪造version节点的元数据或成功 | 原生同UID对照复现拒绝，无Guest独有错误 |
| Linux公共环境 | 不改：保留已安装套件及共享解码供给 | 主包存在，主程序版本查询成功 |
| 共享平台 | 修复：按Guest语义核验启动软链接目标 | 宿主检查失败删除三个实际入口包装器 |
| 应用自身 | 修复：用真实procfs类型判断挂载 | 上游将单节点EACCES等同未挂载 |

源码归档固定官方26.8.0.3，SHA-256为42116e256933aa575974e420ffa04f7cd7096f4b7ca5d0907ddeaf2a07f68f94；编译器为aarch64-linux-gnu-gcc16.1.0-1，仅重编同版本上游oosplash并保留Java、pagein及启动图。安装包SHA-256为aa44902c4a9fac2456eb4a787e4f8986aa1f37cfbadb7e2d98db965db9361efa；与原包逐成员比较，11663个文件或链接不变，仅启动器、包元数据和构建记录改变。最终设备oosplash摘要1fcef39d8fa13e2e15965515a4acb334a97cdda512d8a1f2677dad34e859cd9f与构建产物一致，bubblewrap仍为真实ELF。

初次1.0.30 Debug APK SHA-256为43cc1ba3de84a246a9d55f405c916e14bc973534c9888f356d01598b42c24473；构建243项任务与模块边界通过。供给包含372包、16个完整依赖合集和18个下载入口；CLI仍由普通Guest UID1000执行，三个包装器退出0。HTTPS文件服务启动校验343个历史合集约205GB，初始健康等待未就绪，未重启或跳过校验，完成后两个服务健康及标准USB转发通过。

三个正常应用中心入口的调试同步回执均为Command:TimedOut，随后仍创建有效Surface；不将等待超时当作启动失败。Writer在1.0.30完成独立测试文档编辑、ODT保存、新进程重开及PDF导出；ODT含测试标记，PDF头尾及8568/12387字节文件检查通过。1.0.32正常Writer入口、中文样本呈现、保留中文并追加合成标记后另存为均通过，未覆盖共享原始测试素材。用户明确所有现有输入均为可关闭的测试内容。

临时版本检查脚本、Guest回执及ADB staging已清理；初始诊断结果位于项目tmp/libreoffice-startup-analysis，当前编译、供给和运行证据位于tmp/libreoffice-fix。所有本轮办公窗口均已关闭，独立测试文档目录、临时输入脚本及重复源码子集已清理；未清套件配置、rootfs或原始共享测试集。版本查询、安装和共享消费者证据不扩大为完整办公审核。

最终1.0.32 APK SHA-256为fe8c98f87fa823217e595d65c8b6c31ce73b5196dfddd5c007f0bc34d1560e90；已安装oosplash摘要保持，三个包装器仍可执行，bubblewrap仍为真实ELF。Calc初次启动检查受到并行同签名部署重启影响，只补本入口启动一次；最终正常入口、19+23=42及ODS保存通过，实际ZIP内同时保存公式和数值42。Impress正常入口、图像模板选择及ODP另存通过；播放窗初次采样时目标消失，未将该次写为通过；补核保存后的ODP，新进程显示中文页面，F5播放的1249×789实际Surface正确，Esc返回编辑窗通过。后台visibility=0时PixelCopy曾取到旧帧，通过既有窗口管理显示Writer后当前中文页面更新正确；未把旧帧当作文档加载失败。Calc重开后实际1120×660 Surface显示42；最终受影响工作流取证完成。

本轮只覆盖上述受影响工作流，没有完整窗口/GPU、安全或性能矩阵；中文IME完整流程及头显最终合成待单独验收，三个入口保持unverified，未安排Android Release。用户随后明确继续自行操作并停止功能检查，此后不再执行设备操作；上述取证和自建测试清理均已在该回复前完成。

## 公共图像隔离实现与验证

2026-10-08，PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815。当前公共PNG/SVG后端在Android isolatedProcess内解析，GIMP3.2.6-2正常启动、图标及绘画已在真机观察，管理员确认正常使用。应用问题只保留[新建对话框父子关系](#gimp-新建图像对话框的迟到父子关系)。

共享隔离边界独立维护：宿主未提供user/PID namespace，原生unshare user为EINVAL，mount/PID/network为EPERM，不能由PRoot虚拟身份补齐。当前PNG/SVG使用明确的Android隔离合同，原bubblewrap保留给其它格式；不替换bwrap、不选择NotSandboxed、不伪造封印或删除接收检查。这是当前平台实现和真实能力边界，不列为GIMP现存故障或额外兼容目标。

上游依据：[Glycin2.1.5沙箱编排](https://raw.githubusercontent.com/GNOME/glycin/2.1.5/glycin/src/sandbox.rs)、[bubblewrap0.13.0](https://github.com/containers/bubblewrap/blob/v0.13.0/bubblewrap.c)、[Android真实隔离进程属性](https://developer.android.com/guide/topics/manifest/service-element#isolated)。

### PRoot过滤语义与共享内存验证

同源Android原生和Guest动作对照确认：原生ERRNO拒绝、TRAP(0)和TRAP(85)分发实际SIGSYS，KILL_PROCESS终止子进程；旧Guest在ERRNO、TRAP(0)及叠加规则下仍模拟创建共享对象，带标记TRAP和KILL则保留。具体缺陷是tracee/event.c把零si_errno作为宿主来源，sysvipc扩展随后模拟并写回成功；普通ptrace的SYSCALL_ENTER_START也可在内核过滤前产生副作用。RET_DATA不是来源身份，内核按动作优先级选择TRAP而非较弱ERRNO；不能强行改成errno来兼容。[Linux seccomp说明](https://docs.kernel.org/userspace-api/seccomp_filter.html)。

PRoot0008让内核先对原始调用号、架构、参数和指令地址作决定，再执行公共模拟；拒绝路径不进入扩展。跟踪prctl/seccomp安装结果、fork/线程/exec及TSYNC；安装在途保守关闭零标记兼容，缺少安全中介的旧次序或NO_SECCOMP返回EOPNOTSUPP，不假成功、不使用用户态BPF解释器。无法判断来源的TRAP保留真实信号；这不产生namespace，也不承诺所有ALLOW可模拟。

主机原生与PRoot各18项通过，覆盖两个安装入口、零/非零标记、叠加、条件参数、exec、TSYNC及listener；真正启动前继承的宿主TRAP也保持较强动作。ARM64产品会话18项均完成且无残留对象，普通Linux期望10/18通过；其余8项受Android外层TRAP影响，不能记绿。实际失败项调用194、tag=0、处理器1次、errno=EPERM且无创建副作用，符合内核优先级。当前已安装PRoot ELF SHA-256为c110d9baa9cc9bb0aae3d70555d8d49ae5532a6e701ac54ce4f7671e9752ed33。

libandroid-shmem0001修复实际无界等待：原库在无权写入的/data/local/tmp反复创建key链接，PRoot阻塞等回复。修复改用已有可写临时目录、传播真实错误并限制竞争重试，恢复IPC_CREAT/EXCL及尺寸语义，避免持锁连接自身死锁。Android直接链接库的11项检查和产品会话18项完成，无卡死；不能将此共享库缺陷归因于过滤器或靠放宽规则解决。

### 公共隔离解码与运行边界

当前配置为Debug1.0.13、Glycin2.1.5-8和入口包2.0.5-8；本轮同签名覆盖保留rootfs/home。共享XML包含及CSS优先级修复后，GIMP3.2.6-2经正常应用中心入口打开，2151×1219实际Surface的工具箱和面板图标恢复；新建1920×1080画布及画笔操作出图，用户反馈基本使用正常。Thunar800×646工具栏图标恢复，进入Downloads并点击后退返回home通过。GIMP当前只保留新建对话框父子关系问题。

当前候选图像解析只在真实Android isolatedProcess中执行，不初始化应用图、PRoot或空间窗口。Binder仅接受同应用真实UID，0600 SOCK_SEQPACKET端点校验真实SO_PEERCRED；不传路径或命令，输入输出必须有四项内核封印及准确长度、尺寸、步长。Host私有文件内容及元数据、网络/Unix、向父进程发信号和继承FD边界通过，服务缺失、崩溃、超时或合同拒绝失败关闭。实际身份与[bindIsolatedService实例规则](https://developer.android.com/reference/android/content/Context#bindIsolatedService(android.content.Intent,int,java.lang.String,java.util.concurrent.Executor,android.content.ServiceConnection))均由目标设备验证，不能当作原namespace机制完整等价。

Guest代理是受原seccomp限制的单线程Tokio字节传输，避免实际触发TRAP的glibc set_robust_list调用99；此处没有单独区分每个拒绝过滤器的来源，不概括为内核缺少该调用。PRoot虚拟化Guest对端UID时，代理用内核对端PID的宿主procfs有效UID锚定实际身份，不用虚拟root或硬编码UID。Parent检查封印、RGBA8布局和确切长度后只读映射并复制到应用私有缓冲，保留上游转换；明确存在CPU复制，不宣称零拷贝。

FD协议v1支持静态8位PNG、无外部文件/网络资源的SVG、RGBA8及有界缩放；不能表示的ICC/HDR/方向元数据、动画、16位PNG、裁剪和未实现包含操作明确拒绝。SVG增加UTF-8 base64 XML data URI的XInclude子集，仅parse=xml、完整根元素及嵌套包含，保留命名空间、外层CSS和内层SVG视口；不支持文件/网络引用、XPointer、fallback或文本包含，抑制xml:base/lang修正。累计原始及包含字节32MiB、展开结果32MiB、累计节点100000、包含深度8、最终XML深度128；输入/输出封印和工作进程保护保持。其它格式仍用原始loader和保护，缺宿主能力时失败关闭。依赖固定为png0.18.1、resvg/usvg0.48.1、roxmltree0.21.1、base640.23.1；usvg固定公开crate及通用作者CSS优先级补丁，由manifest和准备脚本管理，不编辑注册表缓存。

Guest默认PNG/SVG像素已通过；Parent临时故障配置返回未封印FD或错误长度均拒绝，恢复签名代理后成功。该接收检查在库8中保持；临时故障配置结束后清理。原语和传输不能替代应用可用性。

当前生命周期修复将隔离worker限定为至多32次请求、累计CPU达到1秒、空闲10秒或任何失败即回收。内核CPU软3秒/硬4秒和额外地址空间256MiB仅安装一次，不因复用提高或重置。代理等待D-Bus断开并设置父线程死亡信号；Glycin8在真实Guest独立配置中正常PNG/SVG后退出及父进程SIGKILL两项均确认无代理残留。GIMP纹理PNG、画笔SVG及Adwaita缺图SVG三种已安装图标实际加载成功且代理退出，这些是共享模块的定向验证；Debug1.0.13有界复用后的保护11项、传输6项及异常/生命周期11项均通过；33次真实PNG解码487ms，前32次同PID后回收，实际内核CPU3/4秒和地址空间硬限制不变，约5235ms超时、崩溃、空闲回收及恢复通过。以上26项为既有隔离与生命周期证据，本轮未重复全套；新包含操作继续受同一保护约束，不新建隔离架构。

缺图机制落到GTK3.24.52的gtk_icon_info_load_symbolic_svg：它用XInclude data:text/xml包装原SVG并施加主题CSS，原实现忽略包含内容，等价包装在真实Guest返回透明成功；画笔原图72个非零alpha像素，旧包装为0。该包装由上游机制构造，未截取实际GIMP请求；本轮进一步通过真实gtk_icon_info_load_symbolic调用验证，避免把等价输入当成所有实际图标的直接证据。[GTK上游](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gtk/gtkicontheme.c)、[XML包含规则](https://www.w3.org/TR/xinclude/)。缺口归SpatialStudio共享解码实现，并非宿主缺少权限。按命名空间及数据字节展开后再交SVG库解析；同时修正usvg将同一作者来源的important规则错误反序的问题，不重排输入样式或按图标名特判。主机11项像素/预算检查通过；真机产品socket11项通过，含真实调色像素及封印、外部包含/DTD/损坏XML/过深嵌套拒绝和拒绝后恢复。

真实Guest使用已安装的标准库8，通过GTK API加载画笔、橡皮和Adwaita后退三个符号图标，两套绿色/红色前景共6种结果均success、symbolic=true，分别72/91/62个非零alpha像素且每个可见像素颜色正确；stderr为空。画笔原图与等价包装均72个非零alpha像素，包装不再透明。临时程序只提供正常产品Wayland环境及明确测试颜色，不覆盖库、主题配置或保护；结果在tmp/glycin-device/xinclude-gtk-result.json。GIMP正常实际工具箱及Thunar工具栏截图补足真实消费者证据。

供给修复包括共享入口包同名不同字节的防护：2.0.5-7仓库包与旧缓存SHA不同，Guest GPG认可仓库包，PackageService对旧缓存返回7004，拒绝正确；改用2.0.5-8并在构建检查全部已发布快照，未关闭签名或删除错误。候选真机复验另揭示嵌套crate补丁被上层Git工作区静默跳过，构建已改为独立Git根及正反检查，新增复现此目录情形的回归；未通过候选不作为正常安装或运行证据。

正常签名Glycin8包SHA-256为51272886cdabc7db3674b88b832309945559fca87438f84ee18e8d9787f9a855；客户端1.0.13匹配目录SHA-256为553f0475e4ab141e1ede94c203cff2a7b36c93ddd784ee03b707e212c7eb7221。本轮Debug APK SHA-256为69bdb2c82e8b323c7023c4b91faa3dafea58148172c7e61b4cde8e0179fbb0a1，APK原生库经同一NDK strip后与当前产物一致，SHA-256为42695b0053b9c67abbc4133826a87c752db83c320342a06397c4dd78621a3a80；已安装库和代理摘要仍匹配修订8。构建及模块边界检查通过，新增解析主机11项、产品传输11项及GTK六种调色通过；原隔离/复用26项复用既有证据，本轮未重跑完整GPU/窗口矩阵。

GIMP证据为tmp/spatial-device-debug/20261008-180701-153343-capture/的工具箱、180902新建对话框、180925画布、181027画笔及181032-454753-collect/的日志；Thunar证据为181417工具栏、181706目录及182154-541977-capture/后退采样。本轮GIMP、Thunar各正常打开一次，GIMP最多主窗与一个必要对话框；看到用户绘画后停止干预GIMP，不丢弃用户内容，18:11:35随后收到窗口关闭且启动包装退出码0。本轮创建的Thunar窗口及Guest临时程序结束后按自有路径清理，应用默认配置及正式供给保持；该共享实现不授予原namespace能力，APK Release未安装。

Android Release未在该范围验证，当前实验使用Debug。



## Release换签清数据与应用中心空列表

2026-10-08，用户执行本会话交接的Release构建、带`--allow-data-reset`的安装及静态smoke；安装输出明确报告签名冲突卸载重装。Android删除同包私有数据，包含rootfs、Linux home、已装Linux应用、私有下载缓存及管理页设置。该选项确实允许此行为；默认交接附带该选项且正式来源尚未就绪，是本次交接缺陷，不是GIMP、PRoot或Gradle弃用警告导致的环境损坏。

用户报告已重装Linux基础环境，但应用中心没有任何应用。本轮首次ADB只读检查确认安装为非DEBUGGABLE的Release；已存在目录和文件服务的USB reverse。随后检查期间设备被换装为Debug；最新APK摘要与已验证Debug产物一致，本轮未执行该换装。构建出的Release APK不含assets/appcenter/，Debug APK包含config.json及两个公开信任文件；app/build.gradle.kts仅为debug变体生成这些资产，SpatialApplication仅在BuildConfig.DEBUG为真时创建ProjectRepository。因此Release的下载目录为空，APK注册表本身不授予安装资格；重装rootfs/overlay只恢复基础环境，不能恢复已删除的应用。当前Debug日志确认rootfs20260815及guest-base达到READY。用户报告下载列表仍为空，本轮实际状态为catalogAvailable=false、discoverCount=0，USB reverse为空，本地目录和文件服务健康；用户明确USB一直连接。按本机配置运行AppCenterServer/scripts/device.py恢复两个USB转发后，调用同一StoreController刷新，catalogAvailable=true、catalogError=null、clientVersion=1.0.13及全部14个下载项恢复。再执行一次Mousepad正常安装流程，真实HTTPS文件服务发送约508MB合集、签名事务Completed、appInstalled=true、reindexFailed=false；实际包版本、封闭来源、卡片图标和14项分类检查通过。目录及下载安装现已恢复，此前home、全部旧应用及应用自身功能恢复仍未证明。

用户smoke报告位于tmp/smoke-device-20261008-203742/report.md，只有APK/targetSdk/ABI及Release静态断言；其中数据重置False只指smoke再次覆盖安装同签名APK的这一步，不否定此前install已清除数据。脚本现明确报告此范围与重置所属步骤，安装入口也在执行前说明换签删除范围；交接默认安装命令不再附带清数据授权。

已有tmp/vscode-release/linux-home-and-settings.tar.gz及backup-check.json，记录为此前10月7日换签准备的home/设置备份，不包含最新完整rootfs或后续修改。它不能承诺恢复本次清除前的数据；只能在明确目标环境和恢复路径后按备份实际内容恢复。未发现本次换签前的完整环境备份；已删除且未备份的内容目前无恢复证据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不同签名不能保留私有数据覆盖 | 安装报告签名冲突，明确执行卸载重装 |
| PRoot | 不改：不是运行时语义错误 | Linux环境位于被Android卸载删除的私有目录 |
| Linux公共环境 | 恢复：基础环境与应用、home分别处理 | rootfs/overlay不包含此前下载安装的应用 |
| 共享平台 | 修复：恢复USB连接及目录，落实安全交接 | Debug转发丢失；Release来源尚未实现 |
| 应用自身 | 不改：不逐款增加安装或启动绕过 | 下载列表为空发生在共享来源创建之前 |

恢复原Debug本地应用中心需要Debug环境及匹配签名目录，签名再次切换仍会删除当前Release私有数据，不能作为无损恢复命令执行。保留当前Release则需接入固定签名来源和有效HTTPS信任，再同正式签名覆盖升级并验证目录、下载与安装；当前正式来源未实现，不通过移除Debug限制或继承开发CA绕过。最新设备为Debug，基础环境、14项下载目录和一次真实应用安装恢复已有直接证据；当前本地服务通过USB reverse访问，ADB服务重启或USB重连会清除临时映射，不能由线缆仍插着推断映射存在。出现该条件时重新运行AppCenterServer/scripts/device.py并刷新目录；不以重复换签或重装rootfs处理网络连接。原失败与恢复状态在tmp/appcenter-restore/before.json及refreshed.json，签名安装和图标/列表复验在tmp/appcenter-device-20261008-210530/。此次恢复无APK换装或数据清除，保留已装应用；完整用户数据恢复与正式供给仍开放。

## Debug应用中心固定发布路由恢复

2026-10-08，用户报告应用不在分发服务中。本轮初始Debug应用中心返回catalogAvailable=false、discoverCount=0，USB目录和文件reverse均存在。GIMP尺寸修复交付APK固定glycin-owner-r8-20261008；目录服务已选择vscode-nosandbox-r6-20261008，实际HTTP检查旧固定catalog为404、新固定catalog为200，旧已签目录与12个合集仍在且可验签。服务入口只加载配置选中的单个发布，因此切换默认批次会撤销仍被客户端固定引用的路由；不是安装包被删除，也无需修改PRoot或应用启动配置。

服务从同一公开信任下加载最多64个保留的已签发布，各自继续提供固定catalog及精确应用版本install路由；/v1/testing/别名才跟随当前配置。启动完整验签和元数据核对，坏签名、符号链接、超限及不存在的选定发布拒绝；未知ID或版本仍404。客户端的固定ID、签名、有效期、本地身份和HTTPS校验未变，不改用最新别名，不跨发布混合依赖。

本轮未执行APK换装或数据清除。当前设备实际为Debug1.0.13，APK SHA-256为beda1242e8cd57c5108e1379399844241a53a08a2de42b878539ee1c1421785e，内置来源vscode-nosandbox-r6-20261008；GIMP修复APK与当前APK来源分别核对，不凭同名clientVersion推断为相同构建。只重启catalog进程，文件进程及USB映射保留。设备刷新恢复14个可下载入口，再经正常StoreController安装一次imv5.0.1-4：HTTPS实际传输491601700字节，签名事务Completed、appInstalled=true、reindexFailed=false，未打开应用测试窗口。旧、新两个发布各30个固定元数据路由及12个合集的HTTPS HEAD/大小/ETag通过，19项服务HTTP/签名/路径/切版测试通过。证据在tmp/appcenter-debug-repair/before.json、before-endpoints.json、installed-config.json、after-endpoints.json、installed.json、result.json及service-tests.log。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：设备网络映射及Debug访问能力正常 | 两个USB映射存在，刷新及真实下载通过 |
| PRoot | 不改：错误发生在Host目录请求阶段 | 旧固定目录HTTP404，未进入Guest安装事务 |
| Linux公共环境 | 不改：不重装rootfs或逐款补包 | 已签目录和完整合集仍保留 |
| 共享平台 | 修复：保留已签版本的固定服务路由 | 单发布加载在切版时撤销旧固定路径 |
| 应用自身 | 不改：保留原安装与启动契约 | imv正常签名安装完成，其他应用接口可访问 |

当前所有开发、诊断及安装实验使用Debug和本地testing来源，9个项目skill及其默认prompt、根规范与脚本规范已同步；自动Release换装交接要求与未执行的交接模板已删除。已实际执行的历史Release事实保持原范围，Android Release不在本轮验证和授权范围。本次不证明各应用完整功能或头显最终显示；只验证目录、合集可访问及一次真实签名安装。

## GIMP重装后的初始窗口尺寸

2026-10-08，当前Debug1.0.14、GIMP3.2.6-2、MEDIUM125%。用户保留的小窗口实际Surface899×614，PixelCopy已查看，工具箱和面板正常但编辑区窄。设备系统/etc/gimp/3.0/sessionrc已经是1720×976，SHA-256为f8c51790c5ef5e70cf7a0a897a2982a789d0501df96d8be571176dd3aeba5e1f；实际HOME为/home/spatialdesktop，没有GIMP3_DIRECTORY或XDG_CONFIG_HOME覆盖，个人.config/GIMP/3.2/sessionrc仍保存单窗口719×454。卸载重装保留HOME，个人会话优先使小尺寸继续生效。不是当前APK遗漏系统默认，也不是PRoot或父子关系缺陷。

GIMP3.2.6上游[系统sessionrc](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/etc/sessionrc)为单窗口800×600，2770字节，SHA-256为97fcaa1cdac0ef83feee4b4b1e8940e5c58a657d7c227c1e72acf056a652ff26；[session_init](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/gui/session.c)先读个人会话，不存在时读取系统默认；[官方窗口管理说明](https://docs.gimp.org/3.0/en/gimp-prefs-window-management.html)规定退出时保存位置和大小。访问日期2026-10-08。“全新配置首次启动”和“保留旧个人配置的卸载重装”必须分别判断，前者通过不能证明后者已恢复正常尺寸。

客户端RootfsManager只采用摘要匹配的原厂系统配置，将单窗口默认改为1720×976，其余工具箱、面板和记忆行为保留；个人会话与定制系统配置不自动覆盖。采用原子文件发布，启动和包安装后的公共GUI准备调用，覆盖先开终端再装GIMP的情况。窗口模型仍按自然尺寸及用户字号统一缩放和限幅，没有GIMP名称特判。该默认实现的Debug1.0.13制品SHA-256为bbc326ba4137b3dfbb7a9c6d896738149e474bdf7e0d863706fbea312fab85a2，37项rootfs-manager检查和模块边界检查通过；无个人会话的新profile首启2150×1266、调整后重开1800×1000，验证证据在tmp/gimp-size-restore/。这项默认配置仍有效，不将其宣称为旧个人配置迁移。

本次按用户要求修正实际已有尺寸：先保留个人sessionrc备份，再只把单窗口(size 719 454)改为(size 1720 976)，原子发布且保持文件权限，逐字节核对其余内容未变，包括左/右面板宽188/261和位置。同步经公共resize入口将原有GIMP窗口调整为2150×1266，使当前窗口尺寸与后续保存一致；用户窗口保持打开。此次没有产品代码或APK变更，没有删除个人配置、清数据、重装应用或修改其他应用设置。实际个人文件摘要由ed1f48026cf2405c87e0972c47ddfde0d521aef6da3eb48227a08a5c50d2ddbb变为00618b05f1c59adff00ad3d155c953d0e8d54f6dea5f87ce084ffc9d094484c5。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：宿主已支持目标尺寸 | 原窗口2150×1266实际出图 |
| PRoot | 不改：没有调用或权限兼容错误 | 实际个人配置719×454被正常读取 |
| Linux公共环境 | 不改：系统首次默认继续1720×976 | 当前系统文件及摘要确认已生效 |
| 共享平台 | 不改：使用现有resize和统一缩放 | 原窗口与启动副本均正确显示 |
| 应用自身 | 修复：按用户要求一次调整已保存的尺寸 | 个人会话覆盖默认，其余配置保持 |

动态复验一轮：先查看原窗口放大后的PixelCopy；再将修正后的实际个人sessionrc原样复制到独立临时profile，通过上游支持的GIMP3_DIRECTORY及正常GuestAppLauncher打开唯一自有测试实例，不在启动后调整它。该实例一打开实际Surface即2150×1266，PixelCopy已查看，工具箱、面板及欢迎内容正常。测试实例正常关闭，临时profile清理；再次读取实际个人配置仍是修正后的完整内容，原用户窗口仍2150×1266且有效。本轮验证的是当前保留会话文件的启动尺寸，不宣称已关闭并重开用户原窗口，也不覆盖其它个人偏好的迁移或PICO最终光学合成。

证据在tmp/gimp-current-size/result.json、windows.json、personal-sessionrc、system-sessionrc、resized-window.json、retained-start-window.json和final-windows.json；实际截图为tmp/spatial-device-debug/20261008-224451-231546-capture/（原窗口）、20261008-225101-890143-capture/（调整后的原窗口）、20261008-225146-601800-capture/（保留会话副本启动）。复查使用Debug窗口快照命令，再按实际返回的windowId调用同skill的capture；已有成功证据不重复开窗。此尺寸以当前125%字号档为准，其他字号沿用共享缩放，用户后续手动修改仍正常记忆。

```bash
python3 scripts/device_debug.py windows
```

本轮只验证Debug；Android Release不在本轮范围，默认不交接换装命令。

## GIMP 新建图像对话框的迟到父子关系

2026-10-09，PICO Swan、Android16/API36、PICO OS6.2.0，GIMP3.2.6-2、GTK3.24.52。本项只处理文件→新建的父子呈现；其它GIMP功能沿用管理员已确认范围，不新增图标或性能问题。本轮使用Debug，Android Release不在范围。

共享层仍支持迟到的真实父关系。窗口模型分开保存协议parent_id与实际presentation_parent_id，以presentation_revision处理迁移；目标根合成帧成功后退役旧显示端点，不关闭Guest对象或启动窗口丢失恢复。2026-10-08的63项模型、64项Host窗口JVM及单轮设父/换父/清父、resize/recreate实际像素通过；GIMP新建表单迁入主窗及一次取消后主窗保持出图也通过。这证明收到父关系后的迁移有效，不能证明对话框从未独立显示。固定[Wayland协议](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)允许映射后修改父关系，共享支持不能撤回。

本次核对设备libspatial_native.so与既有Debug构建摘要一致，已包含presentation_migrated实现；正常应用中心入口启动GIMP一次，按实际截图操作文件→新建，产生一个新建对话框。03:05:03.389 UTC创建，03:05:03.472独立容器打开，03:05:03.516映射；03:05:10.972才收到准确window_parent，03:05:10.975嵌入迁移完成，03:05:10.977旧容器退役。约7.5秒内合成器仍处理475帧，最大单帧27.846毫秒、相邻帧日志最大间隔111毫秒，没有render_failed；不是合成线程整体阻塞。2150×1266主Surface实际截图确认表单最终合入，实时Surface列表无独立新建对话框。原始证据在tmp/gimp-parent-regression/native-version.json、collect-created-dialog.txt指向的20261009-120507-428156-collect及20261009-120501-981898-capture。

第二个原因是应用未在显示前声明已知关系。[GIMP3.2.6对话框工厂](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/widgets/gimpdialogfactory.c)持有调用方传入的父窗口，但Linux分支只有dock_window_hint为KEEP_ABOVE时才设置transient_for；[配置默认值](https://raw.githubusercontent.com/GNOME/gimp/GIMP_3_2_6/app/config/gimpguiconfig.c)是UTILITY。当前个人及系统gimprc均无显式覆盖，因此走漏报已知父关系的默认路径；新建构造函数本身未提前显示顶层。[GTK3.24.52 Wayland实现](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gdk/wayland/gdkwindow-wayland.c)先把无父GtkDialog登记为orphan，收到非对话框窗口的focused configure后才补其父关系，因此等待长度取决于实际焦点事件，而非固定超时。以上固定版本上游源码访问日期2026-10-09。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：支持真实父子合成及独立端点退役 | 关系收到后5毫秒内完成嵌入及退役 |
| PRoot | 不改：未涉及调用、权限或路径失败 | 实际父关系正常通过Wayland到达 |
| Linux公共环境 | 不改：保留GTK的无父对话框焦点补偿 | GIMP持有准确父窗口却未提前声明 |
| 共享平台 | 不改：保留已生效的迟到父关系迁移 | 本次部署摘要及迁移时序均确认有效 |
| 应用自身 | 修复：采用上游窗口策略使已知父关系提前声明 | 保持在上方策略调用transient_for |

客户端RootfsManager对固定原厂系统etc/gimp/3.0/gimprc采用上游(dock-window-hint keep-above)默认选项，在GUI准备和会话启动持有本树使用权时原子发布。原包配置37763字节，SHA-256为e199a8c38fa877e6a0bea9e46d61ac8032740c287d7bbfc7cd8ea2bb7d217232；只采用完全匹配的普通文件，读取上限64KiB。定制系统配置和全部个人gimprc/sessionrc保持，个人偏好仍优先；既有系统sessionrc的首次尺寸配置独立保留。此选项也作用于GIMP浮动工具窗口的上层策略，不改变其它应用、隔离或PRoot，不用标题、PID、应用名称或等待时间猜测父关系，应用二进制保持上游。

最终Debug客户端清单1.0.16、APK SHA-256为079e0c284c266cfd80c1561fe3ad210ed324e3ae53f2fc046fc38bbd41d47867，设备已安装制品摘要完全一致。同签名覆盖安装未清数据；rootfs-manager的42项测试通过，包含定制系统及个人配置保留。本项交付沿用已安装APK与已签分发来源匹配的guest-base摘要9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db，目录来源vscode-cli-clean-r7-20261008；底座、注册表、目录及合集匹配校验全部保留，未把尚无匹配供给的新生成底座混入此包，开发目录原生成文件完整保留。系统gimprc采用后摘要c36c6c9be20583299603b0e9540f6e6a9aa069cb5f146d83d5902d45c9672491，当前个人配置无窗口策略覆盖，原尺寸2150×1266保持。

通过正常应用中心入口启动、按实际截图点击文件→新建，唯一新建对话框03:27:03.701747 UTC声明准确父WindowId，03:27:03.747首次映射，父声明提前约45毫秒；全程没有该子WindowId的container_opened，未经过独立显示或迟到迁移。主Surface的2150×1266实际截图已查看，表单直接显示在主窗中，实时Surface列表只有GIMP主窗及其它会话窗口。一次点击取消后03:27:59.503 Guest正常销毁子窗，主Surface继续有效并恢复编辑界面，实际截图已查看；随后正常关闭本轮自有GIMP，未关闭其它会话的Chromium窗口。本轮一次最小复现、一次有效新建复验；复验启动曾被同摘要APK再次覆盖安装中断，只恢复启动补齐操作，没有重复新建或全套矩阵。

最终证据为tmp/gimp-parent-regression/final-result.json、build-result.json、installed-apk.json、default-adoption.json、final-dialog.png、final-cancel.png及20261009-122813-134019-collect。原故障在上述固定版本及默认配置下通过，I06标已解决，不补记整个应用审核或无关Gate通过。用户以后显式改回其它窗口策略时其个人配置仍优先；共享迟到关系支持保持。PixelCopy只证明实际Android Surface，不能证明PICO最终光学合成。

## 多应用启动失败的现场区分

2026-10-08，最终Debug1.0.13、Glycin2.1.5-8、rootfs20260815，目标PICO Swan/API36。此前Thunar两次450/555ms后退出134、Firefox1.23秒后崩溃，首个致命链均为GTK主题图标经原bubblewrap提前退出并断言。当前共享签名库8正常安装且Parent/代理实际摘要匹配，独立正常入口串行验证：Thunar出窗并通过菜单打开Downloads，实际800×646 Surface目录变化正确，未重现旧致命链；本轮共享包含修复后的再次正常入口验证，工具栏图标恢复且后退有效；此运行段另有三次PNG kind=1、code=-15拒绝，未关联具体资源，不能据此猜测ICC或位深；缩略图D-Bus服务未安装的警告仍在，实际缩略图功能未验。未完成全部文件操作，不标完整应用可用。

Firefox157.0-2正常入口创建1600×1215浏览器Surface，工具栏实际可见，原图标断言未重现；新标签内容为空且子进程反复signal31退出，PRoot报告调用99、data=0、SIGSYS-blocked=0，VideoBridge IPC异常关闭。调用99为arm64 set_robust_list；拒绝具体来源尚需区分浏览器自身与继承过滤器，不能仅凭该信号宣称缺少内核功能，不放宽过滤或假成功。该路径独立于图像加载和封印适配，网页/媒体未通过。达到失败证据阈值后关闭本次自有窗口，未继续点击播放或反复启动。

VS Code修订5既有真实启动在setuid_sandbox_host.cc:166致命退出，约704ms、signal5；当前普通宿主UID、PRoot虚拟root和缺少user namespace不能满足真实SUID/root隔离。保留该保护配置的受限状态，解除条件为真实宿主隔离后端或用户明确接受限定降级，不自动改架构或追加关闭沙箱参数。图像修复不覆盖此问题。其余已测GTK消费者复用共享库与合同，但未逐款执行正常入口，不能把共享原语或上述应用结果推广为全部可用。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：原namespace/SUID隔离标受限 | 缺user/PID namespace，虚拟root无宿主权限 |
| PRoot | 待查：Firefox调用99的真实拒绝来源 | 子进程signal31，未伪造成功或吞掉信号 |
| Linux公共环境 | 修复：共享签名库8供给及代理退出 | 真实摘要匹配，三种安装图标及生命周期通过 |
| 共享平台 | 修复：有界复用和内嵌XML解析及CSS优先级 | 既有26项、新增11项及两款真实图标通过 |
| 应用自身 | 不改：不按应用关闭检查或切换主题 | Thunar/Firefox已越过旧图标断言，限制仍可见 |

本次证据位于tmp/glycin-device/及tmp/spatial-device-debug/：GIMP新建画布和笔点Surface、原图/包含包装像素对照、最终Thunar目录切换Surface、Firefox空内容Surface与调用99日志。独立应用入口串行验证，完整窗口/GPU矩阵未重跑；本轮GIMP及Thunar完成符号图标复验。自有测试窗口及临时Guest库/配置、Parent故障配置与FIFO转发已清理，标准本地服务USB reverse保留；其它应用审核及APK Release分别维护。

## 已测应用兼容改动复核与暂时回退

2026-10-07～08，PICO Swan、Android16/API36、PICO OS6.2.0、固件20260929123621、rootfs20260815；Debug客户端1.0.7，供给compatibility-audit-20261007，共享入口包2.0.5-6。按用户要求复核GIMP、Chromium、QQ、LibreOffice、VS Code及其它已测入口的初始错误、历史改动和当前实现；[完整复核](application-compatibility-audit.md)保存逐款判断及上游链接。

|范围|当前证据|
|---|---|
|撤回部署|真实bwrap恢复，SHA-256为3016d82c88481eeb15c1145ea82a591b11890faa6e957635b75bc148a1701e45，与当前包mtree匹配；compat/local direct-exec shim删除。浏览器默认关闭沙箱/忽略黑名单与Firefox content/sealing禁用撤回，LibreOffice恢复原始启动器，mkinitcpio exit0替代删除|
|实际程序|PackageService完整签名事务Completed、reindexFailed=false；code1.140.0-5、imv5.0.1-4及共享入口包2.0.5-6实际安装。code CLI不存在no-sandbox/disable-gpu-sandbox/ignore-gpu-blocklist，保留Wayland配置。CLI SHA-256为9c554a9e5c8c81095d7cffec04a5ff4fbd7b0b2b1577f457d8a3e28eb0abee3b，imv-wayland为2afbe18f1c28864a677f1ee7c764e14925677e774144b34b24093a2b1867c1f2，均匹配已验签包payload；源代码锁不应用imv倍率补丁|
|真实namespace|旧setns(-1)及unshare mount/net曾返回0，但对象不变且仍能访问原网络。0006撤回后setns无效FD为EBADF，unshare user为EINVAL，mount/PID/network为EPERM；ARM64五项namespace回归和七项SIGSYS回归通过，核对父进程完成标记|
|真实memfd|0007撤回Qt/PHP/apk名称特判；ARM64四种名称均创建与封印成功，封印后pwrite被EPERM拒绝；普通及Qt名称共享RX mmap成功。内核能力存在，不能笼统写PRoot不支持封印；Firefox只读重开/父子判据问题见独立根因节|
|LibreOffice原启动器|--version因/proc/version stat EACCES退出1。保留实际失败，不替换helper、不fake root权限或关闭保护|
|共享供给校验|旧客户端仅检查一个合集，拒绝完整升级计划中的另一应用；只读原计划精确为code5、imv4和入口包6。修正后只重验同一签名目录下精确版本的已缓存合集，核对重叠成员/摘要，原PackageService完整事务通过；缺缓存/未知包/目录漂移仍拒绝，未实现未缓存跨应用合集自动准备，任务P6.1-024开放|
|主机及构建|原生/PRoot加速/普通ptrace三路径的SIGSYS、namespace及memfd检查通过；包缓存校验包含缺缓存、损坏、版本错误、取消和目录漂移的Debug/Release单测通过。runtime迁移、目录/启动参数、窗口分数滚轮、app及模块边界检查通过；此处Release单测不代表Release真机安装|
|数据与预算|三次成功Debug覆盖各对应不同源码改动（保护回退、memfd语义、共享供给校验），均同签名且未卸载或清数据。一次构建未沿用项目Debug签名导致安装被拒绝，修正环境后覆盖，不用卸载处理。完整窗口矩阵0次，图片测试应用0次；新增memfd后不重跑已通过的namespace/SIGSYS，最后只核验包文件|

最终Debug APK SHA-256为b33bea34342122685628e910e2120f1f06fcfe1cdbee65edfdc33c505c18944a；PRoot0005/0006/0007原始构建SHA-256为338dc106def699cca0563357bdd81f914045fbfccbf7e899f984aaef4e8e1fee，BuildID为ed461a5462b78de74d04a7a151d8f54e741ede14。项目pacman配置实读不含DisableSandbox且签名Required。rootfs/home/现有应用数据保留，临时Guest探针及结果文件精确清理；脱敏结果在忽略的tmp/application-compatibility-audit/，不保存用户文件正文或凭据。

未证明：恢复保护后的各款实际功能、QQ未安装情况下厂商其余代码、完整namespace与安全隔离、Chromium实际GPU、Firefox剩余SIGSYS/图形及封印后端保护等价、实体滚轮完整单位与v120微小输入、Moonlight闪白/硬解、Remmina互联阻断机制、长稳、头显与Release。受影响启动profile重新标unverified；旧配置人工确认不授予新配置通过。当前普通应用UID未获得namespace能力，PRoot路径/fake UID不能授予真实内核权限，0006仅如实反馈；确切内核配置或拒绝规则仍不能仅凭errno断定。

Android Release未在该范围验证，当前实验使用Debug。



## 应用使用说明清空

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，VS Code 1.140.0-4、imv 5.0.1-3。按用户要求清空这两个配方的usageInstructions，并删除imv英文说明；默认说明留空，仅在用户明确指定该应用的说明内容时准备文案及翻译。已有详情逻辑只在说明非空时显示章节，未改安装包版本、启动规则或应用审核状态。

|检查|本次证据|
|---|---|
|主机|Debug构建、23项配方测试、78项目录测试、模块边界与skill/TODO校验通过；所有客户端版本生成的VS Code/imv说明为空|
|APK|clientVersion=1.0.6，两个入口usageInstructions均为空，翻译资源无残留说明；沿用项目内Debug密钥，签名与16K对齐通过，重新签名前后所有非签名成员hash一致|
|安装与数据|同签名覆盖安装成功，没有卸载或数据重置；rootfs/overlay 20260815为READY，AppStream元数据存在，未执行pacman -Syu|
|实际目录|一次app_center_refresh回执catalogAvailable=true；已安装和发现列表中的com.microsoft.VSCode.desktop与imv.desktop均为usageInstructions=""，版本分别为1.140.0-4和5.0.1-3|
|基础smoke|16.2秒通过，断言targetSdk 36、arm64-only、Debug probe及离线环境；完整GPU/窗口矩阵0次，Linux测试窗口0个|

安装APK的SHA-256为1068e996c942b2f1f9aeb1962fa76f827c96834da991467678e7e3fd621b2fb5。构建、APK核验及脱敏目录字段保存在忽略的tmp/usage-instructions-install/；设备上的本次Provider结果文件已删除。Debug复现从仓库根目录执行：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.6.json assembleDebug :app-catalog:test checkModuleBoundaries --console=plain)
bash scripts/smoke-device-linux.sh --configuration Debug --loop-count 1
```

本次未运行Release，也未佩戴头显检查中英文详情；用户仍需确认两款应用详情不再显示使用说明标题和正文。



## Chromium 网页视频全屏立即退出

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，Chromium 153.0.8010.36-1，Smithay 0.7（仓库锁定a166cf4c及已有补丁）。用户报告哔哩哔哩视频点击全屏立即回到普通网页。停止线为确认协议原因、修复同一空间平面的全屏状态、验证实际网页及共享窗口回归，不扩张GPU、硬解或PICO Full Space能力。

官方依据为[Smithay XdgShellHandler](https://smithay.github.io/smithay/smithay/wayland/shell/xdg/trait.XdgShellHandler.html)及[上游实现](https://smithay.github.io/smithay/src/smithay/wayland/shell/xdg/mod.rs.html)。本地锁定版本的`XdgShellState::new`默认声明Fullscreen能力，而`fullscreen_request`默认仅调用`send_configure`、不设置Fullscreen，`unfullscreen_request`为空。本项目此前没有覆盖这两个回调，普通窗口状态回执与客户端全屏请求冲突；这是共享合成器的功能缺口，不能按网站或浏览器特判修复。

通用处理现明确设置/清除Fullscreen并立即发送、flush configure；尺寸使用窗口现有逻辑内容区域，保留用户空间平面大小。resize、可见性及Surface重建沿用同一Smithay状态；进入/退出不创建新PRoot、合成器或PICO容器。`window_fullscreen_configure`只证明服务端回复，网页DOM与实际Surface像素另验。

|检查|当前证据|
|---|---|
|构建与主机|Debug构建、370项现有JVM测试结果及模块边界通过；100项Rust主机workspace测试与fmt通过，含63项window-model。没有把Android compositor的主机排除项写为单测通过|
|真实网页按钮|独立临时Chromium profile打开哔哩哔哩视频，按实际Surface截图确认全屏按钮位置，再经精确windowId注入点击；网页`document.fullscreenElement`进入全屏，后续独立复验连续16秒为真且播放时间推进|
|进入/退出|同一真实网页两轮进入/退出及第三次进入，DOM状态均匹配；不只观察服务端日志|
|缩放与重建|全屏中将内容Surface调至1400×900，重建Activity/Surface后仍为全屏；后续三次间隔采样共约36秒，视频时间18.8→30.8→42.8秒且未暂停|
|真实像素|重建后PixelCopy为1400×900，视频占当前窗口内容区域、地址栏/标签栏/网页侧栏隐藏；Chromium既有不支持启动标记提示条仍可见。PixelCopy不证明最终头显合成或空间位置|
|协议回归|`guest-window-probe fullscreen`每次重复两次相同请求；最终Debug完整矩阵64/64通过，184.5秒；含客户端实际接收/ack、重复请求、两轮进入/退出、Surface前后像素及尺寸严格一致、Turnip/Zink L1、parent/popup/subsurface和关闭两轮循环|

全屏回归另发现透明边缘的重复呈现问题：1920×1080静态四象限探针重复两轮配置时，前后Surface尺寸和全部RGB通道一致，只有圆角16px范围内7个像素的alpha变化1～3；原生全帧hash和PNG签名因此变化。最终FBO→EGL Surface的blit此前没有透明clear，alpha混合沿用旧swapchain内容；修复为每次最终blit也全窗透明clear。依据[EGL 1.5 §3.10.1](https://registry.khronos.org/EGL/specs/eglspec.1.5.pdf)，未声明保留的swap后缓冲不能依赖旧内容；前后实际像素检查保留严格签名，不增加容差，也不修改原有方向/GPU断言。该边缘问题与缺失Fullscreen回执是两处独立缺陷，补齐最终blit透明clear后，PixelCopy前后差异为0像素，完整64项回归通过；最终回归结果见上表。

本轮Debug同签名覆盖安装，无卸载、数据清除或rootfs重装。临时profile仅用于诊断，已关闭独立浏览器进程并删除profile；临时ADB forward已移除，调试端口随该进程关闭。截图、DOM状态样本及日志只留在忽略的`tmp/chromium-fullscreen/`和`tmp/spatial-device-debug/`，不提交页面正文或设备枚举。

未证明：头显实体鼠标/手柄多次点击、持续长时间播放与最终PICO合成、其他网站/应用的全屏、Chromium GPU/硬解及Release。本轮不改Chromium已记录的L0/GPU/沙箱限制。



Release smoke仅检查targetSdk、arm64、非DEBUGGABLE与无probe receiver等静态边界；用户仍须佩戴头显点击视频全屏，观察保持播放、退出、缩放及窗口重建。该Release流程本轮未运行。

## Firefox 缺包却显示已安装

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0；Debug客户端1.0.6，供给Firefox 157.0-1。用户报告应用中心Firefox打不开且卸载报错。本轮停止线为核实实际安装状态、修复目录判断、恢复Firefox并完成一次卸载/重装和一次实际打开；完整窗口/GPU矩阵执行零次，最多同时一个Firefox窗口。

修复前实际`/usr/bin/firefox`、`/usr/lib/firefox`、`firefox.desktop`和pacman local的Firefox记录均不存在，应用中心仍报告`appInstalled=true`。启动输出为`env: "/usr/bin/firefox": 没有那个文件或目录`，卸载`plan_remove`返回7007及`unexpected error`。这是缺包后的错误已安装状态；现有证据不证明软件何时或由哪次操作被移除，不能推断为Firefox本身崩溃或包数据库损坏。

根因为APK精选入口的`execOverride`以`/usr/bin/env`开头，目录将argv首项自动当作TryExec，在没有真实desktop时仍以通用env存在判定应用已安装。[Desktop Entry 1.5的TryExec定义](https://specifications.freedesktop.org/desktop-entry/latest/recognized-keys.html)检查的是应用执行文件；通用env的存在不能证明其后目标应用存在。通用修复要求APK精选入口有实际desktop才列为已安装，保留env与wrapper的合法启动参数、用户入口及实际包所有权规则；缺入口时恢复安装动作并拒绝旧卡片启动，不按Firefox名称特判，不删除或改写pacman数据库。

|检查|结果|
|---|---|
|主机|app-catalog 78项测试通过，含env启动入口在未安装、实际安装、卸载及旧卡片启动时的回归；Debug构建与模块边界通过|
|覆盖安装|同签名Debug覆盖，未卸载APK、清除应用数据或重装rootfs；浏览器home不作清理|
|缺包状态|修复包刷新后`appInstalled=false`，恢复可安装入口|
|恢复与卸载|通过实际StoreController恢复安装；一次卸载返回Completed且`appInstalled=false`，随后重装返回Completed且`appInstalled=true`，错误字段为空；原有其他应用条目保持|
|实际程序|`/usr/bin/firefox`与pacman local的157.0-1记录恢复|
|实际打开|应用中心打开一次，出现单个Firefox空间窗口；PixelCopy为1600×1215，浏览器栏和语言欢迎页实际可见。`Command:TimedOut`仅表示长驻进程未退出，不单独作为出图证据|

本轮证据只留在忽略的`tmp/firefox-repair/`与`tmp/spatial-device-debug/`；Provider结果及PixelCopy设备缓存已按入口清理。Firefox窗口保留给用户使用，不新增测试profile或图片探针。Firefox原有内容沙箱/共享内存保护降低的适配保持，GPU、其他网页及完整浏览器功能不因本轮打开成功而扩大验证状态。

未证明：本次头显实际点击与最终空间合成、Firefox完整功能和Release。



本轮未构建或安装Release，也未运行Release smoke。

## Firefox 哔哩哔哩 HTML5 提示诊断

2026-10-07，PICO Swan、Android 16/API 36、PICO OS 6.2.0，Debug客户端1.0.6、Firefox 157.0-1、rootfs 20260815。HTML5提示的直接触发是AAC/Opus能力缺失，视频H.264声明仍可用；根因已定位并修复于SpatialStudio的PRoot信号兼容层，不修改Firefox、FFmpeg或网站检测。内容沙箱禁用提示是另一项仍保留的启动适配，不能将音频修复写为该限制已解除。

Firefox默认Linux音频在Utility进程解码，禁止Utility外音频。[默认偏好](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/modules/libpref/init/StaticPrefList.yaml)、[音频路由](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/ipc/RemoteMediaManagerChild.cpp)及[内容进程PDM](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/platforms/PDMFactory.cpp)表明media.allow-audio-non-utility=true可开放内容进程本地解码，不能描述为仅RDD回退。平台不再注入此偏好，当前用户默认profile中此前添加的确切true行已移除，其余偏好、标签页与数据保留。

### 两处PRoot根因与修复边界

1. PRoot将所有SYS_SECCOMP SIGSYS作为宿主拒绝处理，openat被返回ENOSYS。Firefox的[seccomp dispatcher](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/chromium/sandbox/linux/seccomp-bpf/trap.cc)却依靠带正数RET_DATA编号的SIGSYS调用文件broker；处理器未执行导致Utility的libmozavutil.so、libmozavcodec.so和libavcodec.so.63动态加载报Function not implemented。最小C程序在旧PRoot下同样handler次数0、errno=38，排除网站/包缺失判断。
2. 仅投递带编号信号仍不够。glibc fork/线程准备阶段会屏蔽信号；被屏蔽的宿主SIGSYS由Linux强制产生时，会清除已安装处理器并解除屏蔽，即使ptrace最后吞掉该信号也保留副作用。C fork子进程查询证实处理器变为SIG_DFL，第一次客户端陷阱杀死子进程；[Linux 6.12 force_sig_info_to_task](https://raw.githubusercontent.com/torvalds/linux/v6.12/kernel/signal.c)说明此行为。

[PRoot补丁0005](../../upstream/patches/proot/0005-deliver-tagged-seccomp-sigsys.patch)按[seccomp TRAP语义](https://man7.org/linux/man-pages/man2/seccomp.2.html)保留客户端siginfo、原始参数和内核的调用后PC，交由客户端处理器给出结果；跟踪成功rt_sigaction、fork/CLONE_SIGHAND、exec及SA_RESETHAND。仅对PRoot已吞掉且处理器丢失的陷阱，用原始内核ABI恢复处理器及原屏蔽位；无编号兼容和fake-root avoider保持，不移除过滤器或重执行被拒绝调用。恢复路径目前覆盖原生AArch64/x86_64及支持PTRACE_GET_SYSCALL_INFO的内核，不声称支持全部架构或所有过滤器。客户端自身的被屏蔽陷阱仍按内核规则终止。

此修复按信号来源和内核状态工作，无Firefox名称、网站、codec或窗口判断；使用同类带编号SIGSYS协议的其它应用可受益，但未证明所有应用、无编号客户端过滤器、多线程全部竞态或全部沙箱安全。内容沙箱、共享内存sealing、GPU及性能限制不能由本次信号回归消除。

### 验证与当前有效配置

|检查|证据与范围|
|---|---|
|主机回归|锁定PRoot源码及全部五个补丁，原生、PRoot加速与普通ptrace路径均通过父进程完成标记；覆盖原始参数、指定结果/errno、重复、fork/线程、无handler终止、被屏蔽客户端陷阱终止、无编号ENOSYS、fake-root结果、被屏蔽宿主陷阱后的处理器与屏蔽状态恢复|
|ARM64真机|相同七组检查全部PASS，PROOT_SECCOMP_SIGNAL_COMPLETE failed=0；无GUI探针|
|默认音频隔离|新临时profile显式allow-audio-non-utility=false、Utility enabled，内容沙箱未禁用；2秒H.264/AAC样本loadedmetadata/loadeddata/playing/ended，时间2秒、24帧、error=null；AAC/Opus与组合MP4声明probably、MSE=true|
|解码进程|Utility与RDD分别实际加载FFmpeg/FFVPX；该受控样本的内容进程未加载这两组解码库。默认路由禁止RDD音频和内容音频，结合实际AAC样本及Utility支持证据，证明Utility路径工作；不将RDD加载库误写为RDD音频|
|内容沙箱边界|前次用户默认profile在撤除内容沙箱参数后真实网页崩溃，最终恢复原有MOZ_DISABLE_CONTENT_SANDBOX=1；独立profile等级6成功的反例、共享内存崩溃根因及剩余SIGSYS见下节，不能将前次失败扩大为全部网页或PRoot必然不支持沙箱|
|最终网页|最终用户默认profile、原视频BV1fYay6gEVt：关闭网站登录弹层并单次点击播放后，同一Surface的两次间隔约54秒截图显示不同实际视频内容及进度推进，未出现HTML5不支持；沙箱禁用提示仍显示。当前profile无临时音频偏好，播放期间RDD与Utility均加载FFmpeg/FFVPX，进程环境只保留原content/shmem两项，不新增RDD/Utility禁用项；实际网页另有内容进程加载libmozavcodec，不凭库映射断言其承担AAC或所有内容解码均不存在；头显声音未验|
|构建/安装|全Gradle单测、assembleDebug及模块边界通过；PRoot改动后基础Debug smoke通过，最后两次仅启动元数据改动不重复完整矩阵。四次同签名Debug覆盖安装，rootfs/home/应用包保持，无卸载或清数据；最终APK SHA-256 4fb2950a209ddbe24f48a728434d4b42dd4ed146bafb0295ac198b16554c69b9|

媒体信号修复验证的Debug客户端1.0.6启动为/usr/bin/env MOZ_SHM_NO_SEALS=1 MOZ_DISABLE_CONTENT_SANDBOX=1 /usr/bin/firefox，RDD和Utility不新增禁用项，默认禁止Utility外音频。RootfsManager不生成spatialstudio.js，不写用户媒体偏好。PRoot产物BuildID为d75df8903e5d3ec024f34ac7eea1626a02ad87c5，补丁及未strip产物hash锁定于[版本清单](../../versions/manifest.json)；APK中的同BuildID产物经AGP strip后hash不同。构建缓存现按真实源码、补丁与依赖hash决定重建，避免修改C文件却打包旧PRoot。

本轮图片测试应用和完整窗口矩阵均0次；实际Firefox窗口验证两次，第一次检查撤除内容沙箱参数的边界失败，第二次使用最终配置。不同阶段的无GUI根因实验仅回答信号分发、fork/线程状态和默认音频解码问题，达到相应证据阈值后停止。临时脚本、profile、loopback服务与自建样本已清理；脱敏结果与实际网页PixelCopy留在忽略的tmp/firefox-root-cause/和tmp/spatial-device-debug/，不提交用户profile内容或机器枚举。

### 复现与Release未证明项

主机无GUI回归命令：

```bash
bash scripts/test-proot-seccomp-linux.sh
```

当前版本应用审核范围保持；新的PRoot修复没有补写应用完整矩阵、安全或GPU Gate通过。头显声音、硬解/GPU、长期播放、全部网站/codec、内容沙箱真实网页崩溃、sealing及正式Release仍未证明。本轮未构建或安装Release，后续实验仍使用Debug。

Android Release未在该范围验证，当前实验使用Debug。



## Firefox 共享内存崩溃根因与沙箱边界

2026-10-08，用户已授权按根因分析实施共享内存源码修复。范围为Firefox真实memfd只读交付，不扩展为完整namespace兼容；保持默认内容沙箱、真实系统调用结果和接收端安全检查。前次诊断的因果证据如下，源码整包构建与实际网页验证单独记录。

### 版本与已定位范围

Firefox 157.0-1、Arch ARM rootfs 20260815、Android 16/API 36、PICO OS 6.2.0。前次内容沙箱采样使用Debug客户端1.0.6与PRoot BuildID d75df8903e5d3ec024f34ac7eea1626a02ad87c5；本轮设备已被并行兼容复核更新为包含0006的Debug产物，实读PRoot BuildID a0259a06685b9919dc014bafbb6eb6e79c4a01bc。两种基线的退出信号不能合并归因；当前启动契约与审核状态按[兼容复核](application-compatibility-audit.md)及Phase 6.3维护。

本轮确认的是撤除MOZ_SHM_NO_SEALS后出现的共享内存IPC校验失败及SIGSEGV（signal 11）。前次保留该参数时出现的SIGSYS（signal 31）、前次用户默认profile的失败现场仍未取得触发syscall和实际崩溃栈，不能声称已由本次根因全部解释。

### 可复现的致命调用链

|证据层|实际结果|判断|
|---|---|---|
|原始配置Firefox|独立无界面profile，不设内容沙箱禁用或共享内存封印禁用；父进程记录read-only dup failed (权限不够); not using memfd|父进程的HaveMemfd检测退回POSIX共享内存|
|子进程校验|紧接着记录shm is shrinkable??和IPDL protocol error: Shared memory PlatformHandle is not safe to map；已观察的退出进程为Web Content，signal 11|子进程仍按memfd封印标准校验父进程提供的普通共享内存，触发IPC致命错误|
|过滤器时序|多个已观察崩溃内容进程Seccomp_filters=2；成功启用Firefox沙箱的进程为3|这些内容进程在第三层Firefox过滤器安装前已失败，不能解释为内容seccomp策略拒绝后正常杀进程|
|Guest最小系统调用|memfd_create flags=3或11成功；ftruncate 4096成功；/proc/self/fd/N只读重开返回EACCES（13）；F_ADD_SEALS大小封印成功，F_GET_SEALS分别为6或38；fstat大小4096|实际memfd和封印能力存在；失败的是只读重开权限，不能称内核不支持memfd或封印|
|普通共享内存对照|shm_open对应fd通过/proc/self/fd/N只读重开成功；F_GET_SEALS返回EINVAL（22）|普通后端能够工作，但不提供memfd封印；父、子进程使用不一致的能力判据|
|因果干预|仅在临时无界面Firefox及其子进程加载诊断库，让memfd_create一致返回ENOSYS，均选择既有POSIX后端；未设置MOZ_SHM_NO_SEALS或MOZ_DISABLE_CONTENT_SANDBOX；有效等级6、seccomp/TSYNC=true、user namespace=false|原来的共享内存校验错误及signal退出均未出现；同一B站视频time=21.73、652帧、paused=false、readyState=4、error=null。仍有SWGL默认帧缓冲映射错误，不作为真实图形/GPU通过|

[Firefox 157.0 SharedMemoryPlatform_posix.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/SharedMemoryPlatform_posix.cpp)的HaveMemfd只在父/GPU进程验证DupReadOnly；该函数通过/proc/self/fd重新打开只读fd，源码明确指出Android SELinux可能拒绝。父进程检测失败后使用shm_open，子进程未执行相同重开检测而仍认为MemfdCanSeal成立；IsSafeToMap因接收到的普通fd缺少F_SEAL_SHRINK返回false。[SharedMemoryHandle.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/SharedMemoryHandle.cpp)的FromMessageReader据此调用FatalError；[ProtocolUtils.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/ipc/glue/ProtocolUtils.cpp)在子进程执行MOZ_CRASH_UNSAFE。此处是由实际日志与锁定源码还原的触发链，不是取得了core/minidump的现场栈。

归因是Firefox共享内存能力判据与Android宿主权限边界的兼容缺陷；PRoot没有把这里的真实memfd替换为成功支持封印的假对象。锁定PRoot的proc路径处理保留/proc/PID/fd魔术链接，最小调用也实际获得可查询封印的memfd。只读重开EACCES与Firefox上游描述的Android SELinux限制吻合；本轮可访问的Android日志未提供对应AVC，因此具体拒绝的SELinux规则仍属于推断，不以它作为已经实测的策略结论。namespace可用性与这条失败链分别评估。

### 可解决性与保护要求

|目标|证据与可行路线|尚未证明|
|---|---|---|
|消除这条IPC崩溃|一致备用后端干预证明后端判据是原因；实施选择保留memfd，以强制写入封印替代被拒绝的只读重开，父子仍遵循相同大小封印判据|完整Firefox整包及真实网页待验证；临时ENOSYS库不能作为产品修复|
|保留真实封印保护|内核封印原语及下述主机/ARM64跨进程安全合同已通过；交付前检查实际FD模式并验证全部必需封印，不依赖forkserver继承的全局模式|可信生产者原有可写映射属于上游合同；不能声称任意进程的旧映射均被撤销或整体沙箱攻击面已经审计|
|原生namespace完整隔离|旧PRoot模拟unshare/setns成功及剥离CLONE_NEW*不能证明隔离；当前0006撤回假成功，Firefox仍报告user namespace=false|宿主内核配置、真实应用UID权限及SELinux边界未在本轮完整核验；不能通过伪造成功或降低安全校验完成此目标|
|剩余SIGSYS|旧无界面日志至少能确认一次Utility进程在解码器初始化后因signal 31退出；旧独立GUI样本也有两条signal 31，新GUI样本未复现|缺少实际syscall、si_errno、信号屏蔽状态及栈，未定位为同一根因，也不能再归为仅图形路径；当前一次不复现不等于修复|

[F_ADD_SEALS/F_GET_SEALS文档](https://man7.org/linux/man-pages/man2/F_ADD_SEALS.2const.html)说明封印由内核对同一inode的所有fd执行；F_SEAL_FUTURE_WRITE禁止后续write与新共享可写映射，允许已有映射继续写。备用POSIX后端没有同样的大小封印保证；关闭封印、返回假成功、宽松接收缺少封印的fd或全局禁用memfd均不作为保持保护的最终方案。用户已授权实施下述写入封印路径；namespace隔离和整体沙箱安全仍分别评估，不以提示消失或视频成功替代安全证明。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不伪造重开权限，以真实内核封印保护句柄 | 只读重开被拒，内核封印及其写入约束实测可用 |
| PRoot | 不改：沿用真实系统调用结果与信号修复 | 当前构建返回真实memfd及封印结果，未制造本次后端差异 |
| Linux公共环境 | 不改：不注入全局共享内存替代库 | 普通fd与库加载可用，后端差异来自浏览器角色判据 |
| 共享平台 | 不改：保留窗口、GPU与包事务职责 | 崩溃发生在IPC句柄校验，尚未进入实际窗口验证 |
| 应用自身 | 修复：以强制写入封印交付只读memfd | 父子能力判据不一致触发拒绝，接收检查应保留 |

### 源码修复实施状态

[Firefox 157.0-2补丁](../../AppCenterServer/apps/firefox/patches/README.md)在只读重开失败时先验证内核强制写入封印，再保留memfd能力；复制句柄留在FreezableHandle内，Freeze按句柄实际访问模式选择保护，避免forkserver继承全局模式的初始化次序依赖；必须成功添加并读回F_SEAL_FUTURE_WRITE、F_SEAL_SHRINK、F_SEAL_GROW、F_SEAL_SEAL才允许交付。普通Linux原只读重开路径保持，IsSafeToMap没有放宽。完整源码、补丁及构建脚本锁定，完整程序与签名整包已构建，发布目录及客户端1.0.8生成完成；Debug客户端1.0.8及Firefox整包已部署，未修改用户profile；实际网页由用户手动确认。

主机和ARM64 Debug Guest的同一[安全合同测试](../../AppCenterServer/apps/firefox/tests/memfd-readonly.cpp)均PASS：flags=3/11、接收进程在生产者创建映射前启动、SCM_RIGHTS传递及接收端再次复制；pwrite、扩缩容、打洞、新建共享可写mmap均EPERM，只读映射mprotect提升写权限EACCES，私有映射不能改变共享数据，已有可信生产者映射仍可写。不能添加封印的memfd、注入F_ADD_SEALS失败与F_GET_SEALS失败均拒绝。该测试检查共享内存交付契约，不证明任意进程不能继承旧可写映射或全部Firefox沙箱攻击面已经审计。

本轮真机实读PRoot BuildID ed461a5462b78de74d04a7a151d8f54e741ede14，包含并行兼容复核的0007真实memfd结果修复；没有把前次a025基线与本轮产物混为同一构建。当前实际网页、旧SIGSYS、头显声音/GPU和Release仍待确认；本轮安装核验新增GUI窗口0个，完整矩阵0次，安全测试一次即停止，用户接手播放测试。

### 交付制品与部署状态

当前Firefox157.0-2完整源码构建签名包大小79411068字节，SHA-256为4e512914b0b4b07fd9b9bb3a41b935d21351e2a0e2f74b7a3487166f3db15e2a；原包Arch验签、新包项目验签，完整资源树及厂商入口保留。封印适配及跨进程保护检查已通过，libxul摘要508a1b6ed393310da65cc291b23e4c52253c85d0998a775a0113cecaab5fb86c；这些结果不代表网页或媒体通过。

当前客户端1.0.13、供给glycin-owner-r8-20261008、Glycin2.1.5-8与入口包2.0.5-8正常PackageService签名事务Completed，reindexFailed=false，rootfs/home保留。最终Debug APK摘要及共享库实际文件核验见[公共运行边界](#公共隔离解码与运行边界)。Windows回环至WSL通过既有标准device.py建立USB反向，透传原HTTP/TLS；临时Guest FIFO连接已撤回并清理，不作为产品依赖。一次下载在243728384/563085927字节后ProtocolException，标准Range续传后完整摘要、签名及安装通过；断线根因尚未确证，不宣称转发长期稳定。转发仅记录目标端口、关闭原因、错误码和双向字节数，不记录URL或正文。

最终正常入口Firefox已越过GTK公共图标断言并显示浏览器工具栏，但新标签内容为空、多个子进程SIGSYS、调用99及VideoBridge IPC异常关闭，详见[多应用现场](#多应用启动失败的现场区分)。启动图标故障已解决；SIGSYS、网页、媒体、完整保护等价仍开放，Firefox不标可用。已结束本次失败验证并关闭自有窗口，不自动停用内容保护或强行进入播放测试。

正常开发连接使用以下入口；安装Debug须按本轮改动执行，不因文档读取而重跑。

```bash
python3 AppCenterServer/scripts/service.py status
python3 AppCenterServer/scripts/device.py
```

Android Release未在该范围验证，当前实验使用Debug。



### 复现、验证预算与清理

在已运行的Debug Guest终端中，下面命令使用独立临时profile且保持产品与用户配置；原始配置错误可以在about:blank启动阶段出现，无需联网或反复打开B站。12秒timeout及5秒强制退出边界用于限制Firefox自动重建崩溃子进程。结束后仅删除本命令建立的profile。

```bash
mkdir -p /tmp/spatial-firefox-shm-diag
timeout --signal=TERM --kill-after=5s 12s /usr/bin/env -u MOZ_SHM_NO_SEALS -u MOZ_DISABLE_CONTENT_SANDBOX MOZ_LOG=SharedMemory:5 MOZ_SANDBOX_LOGGING=1 /usr/bin/firefox --headless --no-remote --profile /tmp/spatial-firefox-shm-diag about:blank
rm -rf /tmp/spatial-firefox-shm-diag
```

本轮完整矩阵0次、图片测试应用0次、自有图形Firefox窗口1轮（播放21.55秒、647帧，等级6，保留MOZ_SHM_NO_SEALS，仅证明该诊断配置）、无界面Firefox3个不同采样条件；最小C探针先确认调用返回值，再补封印约束和普通fd对照，各1次。原始配置自动化在崩溃后未返回结果文件，已保存其致命日志，并用无自动化、只开about:blank的SharedMemory日志定位；不将自动化超时算作另一个已定位产品缺陷。子进程多次自动重建属于同一Firefox采样中的失败行为，不是Agent重复创建测试窗口。因果干预与原语证据达到停止线后停止补测。

只终止本轮自有进程，临时profile、诊断库/源码、编译物和设备脚本精确清理；脱敏结果留在忽略的tmp/firefox-crash-deep/。本轮没有修改用户profile、清数据、重启PRoot或安装APK。头显音频、实际GPU/空间合成、长稳、旧SIGSYS、原配置完整隔离及源码修复均未证明；本轮未产生新的Release制品，后续实验使用Debug，头显验收仍由用户完成。

## 离线与应用供给

foot由APK离线资产提供，额外应用由本地签名目录及独立HTTPS文件服务提供固定版本。
当前服务与应用版本见下方对应供给记录；共享入口规则包随客户端版本锁定。
管理员确认十一个下载入口及内置foot可用，Firefox 157.0-1与QQ 3.2.34-53644完成可用性确认；自动矩阵、GPU/安全/性能
和Android Release按实际范围分别维护。当前版本、安装与图标证据见
[应用中心验收](appcenter-direct-links-validation-20261004.md)。

## 预装 foot 默认启动尺寸

2026-10-05：本轮交付Debug APK SHA-256
`d3100f5ab317f8094e0cb3a1a76b3e5a3746fcd456a6467bde4b637692c3c767`；
同一PICO Swan / Android16 API36 / OS6.2.0 / incremental `20260929123621`，
rootfs `20260815`。已装foot为Arch Linux ARM aarch64 `1.28.0-2`、MIT，
本轮不增加包或依赖，不要求用户下载终端。

`RootfsManager.FOOT_INI_BODY`随APK编译，主配置加入
`initial-window-size-pixels=1280x800`，字体保持14pt。安装provision及会话启动的
`ensureIdentityDefaults`写入受管`/etc/xdg/foot/foot.ini`；既有托管/确切旧出厂配置
可更新，用户自有系统配置和HOME配置保留。只指定初始尺寸，foot仍按字符网格重排，
Wayland/Host承接实际geometry及原min/max，不在compositor中按应用名称强制尺寸。

|属性|定义者|传输|消费者|更新/恢复|证据|
|---|---|---|---|---|---|
|终端初始尺寸|APK内RootfsManager常量|受管foot.ini→foot窗口geometry|统一Wayland/WindowHost/Surface|新安装及新会话刷新；foot保持普通resize|主机旧配置升级/覆盖保留、真机窗口快照及PixelCopy|

主机assembleDebug、所有Gradle单测和模块边界通过；rootfs-manager的Debug/Release
JVM各37项通过，覆盖新安装、旧托管/出厂配置更新、重复准备及HOME覆盖保留。
覆盖安装无换签、无数据重置；已核对设备APK与交付副本hash一致。Debug基础smoke
16.3秒通过，rootfs/overlay READY、AppStream、arm64/targetSdk及未运行pacman升级通过。

显式Debug `LAUNCH_TERMINAL`调用统一产品launcher：实际Surface为1270×778，
与请求1280×800的差异来自foot字符网格取整；PixelCopy与窗口快照尺寸一致。
截图中标题栏、四边、圆角及终端文本完整清晰，无拉伸、裁切或黑帧。受管配置已含
新尺寸，主共享存储授权仍allow。仅关闭本轮新建的空终端，截图设备副本已清理。

同一APK的并行完整smoke报告157.4秒，54项通过、方向hash及popup configure/commit
两项失败；不能把基础/终端尺寸成功提升为完整G3/G5全绿。失败范围继续归P6-011，
本轮不修改renderer或参考hash消除失败。

构建/安装/基础smoke及终端复验：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
scripts/adb-linux.sh shell am startservice -n com.zkwz.spatialstudio/.supervisor.RuntimeProbeService -a com.zkwz.spatialstudio.action.service.LAUNCH_TERMINAL
python3 scripts/device_debug.py windows
# 基于刚列出的目标windowId执行capture；不要使用历史ID。
```

参数依据为[foot官方配置](https://codeberg.org/dnkl/foot/raw/branch/master/doc/foot.ini.5.scd)，
2026-10-05经Linux HTTPS核对；像素请求受output scaling和字符网格约束。
未证明：头显物理大小/舒适度、所有用户字体/缩放组合、实际手动resize体验及当前Release。
当前实验使用Debug；实际窗口尺寸、文字清晰度及授权/文件操作仍需对应动态和头显证据。

## 窗口与输入

Linux 容器严格承载 xdg window geometry，透明 CSD 不进入内容边缘。
自主 geometry 变化通过 Rust/JNI/Host 更新尺寸；自然尺寸、自由 resize、固定对话框
约束和媒体比例分别处理。明确 parent transient 在父 Surface 合成，临时扩展 root 后
恢复；popup 渲染、hit-test 和外点关闭使用一致坐标。

低于 PICO 下限的固定窗口保持 geometry 居中与输入逆变换；内容四角小圆角 alpha 裁切
独立于 Android 透明 frame。所有非 launcher 路径须实际消费中央契约。
实际图片、Calc 对话框、Impress 菜单和 GIMP resize 有 PixelCopy/操作验证。
实体拖动、完整目视、佩戴长稳与当前候选版本复验仍开放。

IME/text-input、双向文本剪贴板与 Pulse → FIFO → Android AudioTrack 已实现。
Chromium/mpv 通用音频自动链通过，头显实听未验收；中文/密码框 IME 全矩阵待验。
Back 由能力注册表/desktop 显式声明；Swan 重复投递按同一输入去重，不穿透其它窗口。
Thunar Alt+Left、Chromium BrowserBack 与默认 GIMP 窗口回退有真机验证，实体鼠标侧键及
最新 Release 尚未验收。键盘/剪贴板正文不入日志。

## 系统关闭后恢复窗口的空间位置

2026-10-09用户要求在PICO系统关闭未保存文档后，保存确认继续承载于关闭前的位置。GIMP3.2.6-2及当前窗口策略由管理员确认完成，当前客户端清单1.0.16标记verified，停止该应用专项测试；本项属于共享宿主恢复，不重新开放GIMP审核。

当前SpatialWindowHost在非配置重建的Activity销毁后保存Linux窗口模型、尺寸和父子关系，发送正常关闭，700毫秒后为仍存活的Guest窗口创建新generation的PICO容器。WindowContainerRegistry同时变更容器tag；现有记录没有空间位姿字段，打开使用既有模板的初始放置。用户报告与该实现边界一致，空间位置是否可恢复尚待当前SDK及普通应用UID验证，不把Surface像素当空间位置证据。

官方中文llms索引2026-10-09读取成功，语料声明PICO OS6.1；项目冻结Spatial BOM6.0.0，设备OS6.2.0。[窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)的placement只定义相对存活锚点的方向及偏移，新窗口朝向由系统决定；[打开关闭](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)的同名非空tag复用承接仍存在的窗口，不能单凭该说明推断销毁后会保存绝对位姿。项目冻结的 Spatial SDK 6.0.0 `WindowContainerProperties` 只提供 `beforeSettingPlacementConfiguration`，其 `PlacementConfiguration` 是锚点窗口、方向和偏移量；`SpatialContainerManager` 对外提供打开、按 tag 复用、恢复前台、关闭和尺寸调整，没有面向普通应用的绝对位姿读取或写回接口。设备实际加载的 `/system/framework/spatial-sdk-foundation.jar` 与项目 BOM 6.0.0一致；本轮只读检查未发现可用于保存/恢复关闭前空间位置的公开接口。官方文档也没有把销毁后同tag重开定义为位姿恢复，因此不能把 bundle 中自定义字段当作有效位置协议。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 受限：当前普通UID无位姿读写能力 | SDK公开接口只有锚点方向偏移 |
| PRoot | 不改：窗口位置不在Guest协议内 | Wayland只传窗口内容和父关系 |
| Linux公共环境 | 不改：应用不能提供PICO绝对位姿 | 恢复位置由宿主容器管理 |
| 共享平台 | 待PICO提供接口后实现位置快照 | 当前恢复只保存尺寸和身份 |
| 应用自身 | 不改：保存提示与文档恢复已正常 | 与GIMP或具体应用无关 |

因此本问题当前不能通过合法的应用配置或共享层启发式解决；不写入伪造坐标，也不把关闭前屏幕像素、窗口尺寸或标题当空间位姿。保留现有恢复机制，窗口会在系统默认位置重建；已达到当前设备和SDK能力边界，停止本范围兼容尝试。若未来SDK提供容器位姿快照/恢复接口，再在P6-018中实现“关闭前读取→新generation打开时写回”，并对用户接受的空间定位语义做一次Debug真机复验。

## 容器关闭与未保存文档

2026-10-05，PICO Swan / Android16 API36 / OS6.2.0，固件构建20260929123621，
冻结Spatial BOM 6.0.0。供给`note-apps-catalog-20261004`：Mousepad 0.7.0-1、
LibreOffice fresh 26.8.0-2。通用关闭方案已接入Debug，P6-003按管理员决定完成当前阶段任务；本节实际交互证据与Release未证明项分别保留。

### 当前关闭契约

- 正常关闭及默认Back只发`xdg_toplevel.close`，保留父模型、Surface、输入与client；
  保存、文件选择或取消交互没有强退倒计时。正常退出由guest销毁窗口后收敛资源。
- PICO系统叉号在本固件绕过finish/Back，不能由onDestroy否决原容器销毁。Host先detach
  旧Surface并保留同一Linux窗口，发正常close；700ms后若guest仍在，新建一次容器。
  稳定WindowId、进程、父子关系和中央透明frame/小圆角保留，generation隔离旧端点回调。
  普通客户端已退出时取消重建，不因每次正常关闭闪回窗口。
- 新端点等待Surface没有退出期限。休眠/后台期间显示未就绪不能授权丢弃未保存文档。
  SDK创建失败或尚未就绪的端点再次销毁只记录失败、保留文档，不自动循环；运行列表
  “显示窗口”允许显式重试。恢复不承诺原容器或空间位置保持。
- 运行列表独立“强制退出”要求确认整个实例、其它窗口及未保存内容的影响；不发正常
  close。native从已校验同UID的Wayland socket取得`SO_PEERPIDFD`，TERM并断开client，
  两秒后仍活才KILL，以pidfd poll确认真实退出；待退出身份独立于模型和关闭票。
  无pidfd时只可回退supervisor已登记launchId，不按应用名或数值PID猜进程。
- 全部Linux应用共用此流程；正常关闭一份Office文档不能终止同实例其它文档。

### Debug真机证据

同签名覆盖安装保留app数据、rootfs/home。只编辑本轮临时文档，用户已有文档不用于
自动强退实验；Thunar/imv等其它窗口保留至覆盖安装重启会话。Release未安装。

|场景|已验证范围|未证明范围|
|---|---|---|
|Mousepad容器丢失后重新承载|两次同WindowId、同peer恢复，旧容器销毁至新Surface约767/802ms；实际PixelCopy显示保存提示|最终空间位置与连续高频关闭|
|Mousepad保存交互|实际点击取消可回编辑器；再次关闭可重现提示；Save进入真实GTK文件选择，等待超50秒仍在；取消选择可回编辑器；Don't Save正常退出|文件落盘复验待完成|
|Writer容器丢失|同WindowId、同peer恢复约761ms，正文及Save Document提示实际出图，Debug点击Cancel返回|ODT保存、共享文档与首次重启复验待完成|
|用户实际PICO系统叉号|用户确认Writer和Mousepad均先消失约一秒、随后重新出现保存提示|回复未明确确认实体鼠标保存/取消按钮，不能将出图写为完整交互验收|
|受信任进程身份|真机Linux6.12内核日志`client_process_identity.pidfd=true`；主机真实Unix socket子进程身份、SIGKILL与退出测试通过|其它设备不在本次验证范围|
|暂时没有Surface|主机generation/显式重试/终态竞态单测通过；没有Surface的等待不会在产品中转为强退|最新APK未补测休眠→唤醒交互|

JVM两构建类型单测、模块边界及窗口契约检查通过，非Android依赖Rust workspace测试
通过。按用户要求暂停设备补测、不扩展异常场景；最新Debug完整smoke及文件保存尚未
完成。基础smoke已通过rootfs/overlay、
API36/arm64与Debug入口。测试程序临时文件/隔离Office profile在验证结束后清理，
私有日志和PixelCopy仅留项目tmp，不提交正文或机器身份。

### 复验入口与边界

```bash
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
python3 scripts/device_debug.py windows
python3 scripts/device_debug.py capture --window-id <本轮临时文档窗口ID>
```

正常交互从运行列表“请求关闭”或应用内关闭进入；系统X需在头显实际点击。仅用临时
文档验证保存/不保存/取消、两级文件选择与等待、共享实例的一窗正常退出、明确强退及
同会话首次重启。静态smoke不覆盖这些交互，也不证明空间位置或最终实体鼠标体验。
Android Release不在该验证范围，当前实验使用Debug。
P6-003按管理员决定已完成当前阶段任务；逐款应用审核独立维护，本节不证明完整Office发布验收。

资料于2026-10-05通过Linux HTTPS核对：PICO中文llms索引声明OS6.1语料；
[容器生命周期](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)、
[打开/关闭容器](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
及本地6.0.0 AAR没有确认可取消系统关闭的前置接口；真机OS6.2实际叉号走销毁通知。
[Android onDestroy](https://developer.android.com/reference/android/app/Activity#onDestroy())是清理通知；
[xdg-shell](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)
允许close后询问保存或忽略，没有独立保存/取消回执。
[Linux6.6 socket UAPI](https://raw.githubusercontent.com/torvalds/linux/v6.6/include/uapi/asm-generic/socket.h)
定义SO_PEERPIDFD，目标内核实际支持与权限以真机日志/信号和退出证据判断。

## 整体界面缩放与首窗尺寸上限

2026-10-07：设置“常规 → 文字大小”提供大150%/中125%/小100%，统一放大
文字、图标、按钮、侧栏和自然窗口。普通root首窗外沿上限小880×600dp、
中1100×750dp、大1320×900dp，管理主窗口仍为880×600dp。Host读取LAUNCHER
小档基准、运行时Spatial density及中央child frame，经启动JSON传递小档内容预算与
initialWindowTransparentEdgePx单侧frame；UiScale先放大外沿再扣除固定frame并
转换为逻辑configure。当前density2、每侧12dp frame，三档外沿上限
1760×1200/2200×1500/2640×1800px，内容预算1712×1152/2152×1452/2592×1752px。
之后可以手动扩大；client min/max和固定窗口要求优先，不用限幅裁切固定对话框。
基准是声明的默认尺寸，不跟随用户手动改大的主窗口。文档格式、系统IME和PICO外框
独立；无倍率修订字段的旧MEDIUM150%迁为LARGE150%，旧EXTRA_LARGE也读取为大，
新设置写入linux.uiScaleRevision=2，偏好保留未知字段。退出应用进程重开后消费设置。

2026-10-06重启功能证据的Debug APK SHA-256
`449d9d2799e7557e69da2d64bd221e62980938a4a53dac27b4ba797eb02130f0`。
`assembleDebug testDebugUnitTest checkModuleBoundaries`通过：351项JVM无失败/错误/跳过；
window-model 61项、StopBarrier 7项通过；窗口共同frame契约静态检查通过。APK包含并行
会话的关闭/恢复实现，本轮验证不作为那些功能的独立验收。基础Debug smoke全部8项、18.2秒通过，
rootfs/overlay READY，同签名覆盖安装，未清app/rootfs/home。完整矩阵本轮未重跑，
上次EGL映射/进程退出失败保持开放。
Android16/API36、PICO OS6.2.0、arm64-only、rootfs20260815、GPU_PROVISION_REV8；
GTK3 `1:3.24.52-1`、LibreOffice `26.8.0-2`、foot `1.28.0-2`、Chromium `153.0.8010.36-1`。

当前固件的预装应用对照只检查安装清单及实际Window尺寸，未检查私人浏览内容或改系统设置：

|应用|版本|声明的默认尺寸|有效Android窗口frame(px)|
|---|---|---|---|
|系统浏览器|5.0.0|1440×896dp|主面板2880×1792，另有2880×148顶栏|
|文件管理器|1.0.0|960×600dp|1920×1200|
|系统设置|6.0.0|旧size/minsize/maxsize 1800×1200|两个面板1320×1200与480×1200|
|SpatialStudio应用管理中心|当前Debug|880×600dp|1760×1200|

系统应用没有统一的默认尺寸。产品按用户指定的本项目主窗口参考，预装浏览器不再作为
预算定义。dp是官方尺寸声明机制；官方索引声明OS6.1，冻结BOM6.0.0。面板设计dp由
系统映射为距离无关的角度单位dmm，Automatic当前等同Dynamic，推远时增大实际尺寸以
维持近似固定FOV；Fixed才固定世界物理大小。项目launcher和Linux容器均未覆写
Automatic，本轮未引入SDK接口或改变空间摆放。实际推拉角视场、清晰度及舒适度仍需
头显在相同距离/朝向比较，Surface像素不能证明最终空间合成。资料见
[PICO面板单位](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-design_基础_单位.md)。

### 按字号放大的首窗上限

2026-10-07，PICO Swan / Android16/API36 / OS6.2.0，clientVersion1.0.5、
Spatial density2、单侧透明frame24px。最终Debug APK SHA-256
`4facee95d9703ab94fa72b72751b2d03a65d01d3e9f1809f1c60368d0cd9f868`。
`assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries`通过：
447项JVM无失败/错误/跳过；window-model63项通过，覆盖三档外沿、frame开/关、
不同density、自然比例及client最小/固定尺寸。APK包含工作区并行实现，不能将本轮范围
扩大为那些功能的独立验收。首窗三档实测来自同实现的前序Debug
`da32e5c0dce2c09f92f6f9586631fcfeff578e259c20313065fa172ed7a6aaf9`；
最终APK另修复Activity重建时重新读取旧Intent初始尺寸的问题。

公共launcher逐档启动独立foot，使用`--window-size-pixels=2400x1600`保证自然窗口
触发首窗限幅；不修改用户foot配置。DebugProvider只读取当前有效Surface。

|字号|外沿上限(dp)|内容上限(px)|实际内容(px)|实际外沿(px)|
|---|---|---|---|---|
|小100%|880×600|1712×1152|1712×1132|1760×1180|
|中125%|1100×750|2152×1452|2151×1423|2199×1471|
|大150%|1320×900|2592×1752|2592×1713|2640×1761|

foot按字符网格取整，三档除以各自倍率后的布局空间均不小于小档。应用自然尺寸小于
上限时不强制填满；这里只改变普通root首次configure建议，不重写xdg永久min/max。
管理主窗口仍880×600dp。最终APK的小档foot手动请求3000×2000px后，真实Surface为
3000×2000；Activity/Surface重建和同tag显示后仍为3000×2000，windowId与peer保留。
重建读取Host按WindowId/generation保存的当前尺寸，实际Surface变化同步更新快照；
不再回到旧Intent中的1712×1132首窗。PixelCopy检查3000×2000实际像素，终端标题、
测试行、光标及四角正常；这不能证明PICO最终光学合成。
测试只关闭本轮空白终端；三档与重建检查结束均恢复原MEDIUM125%偏好。
证据位于`tmp/font-window-cap/`及`tmp/spatial-device-debug/20261007-014134-267168-capture/`。

本轮因设备已换成Release，按根约定的Debug验证授权卸载并重装Debug，清除了app数据、
rootfs和Linux home。rootfs/guest-base overlay已重装并验证READY20260815；Vulkan loader
及GPU_PROVISION_REV8标记已恢复。旧home/设置备份未回写。GIMP3.2.6-2经现有签名合集
重新安装，事务Completed、appInstalled=true。完整Debug回归186.3秒、51/54通过；Vulkan/Turnip与EGL/Zink
均实际Mesa26.2.2/L1，EGL确定性中心像素、正常关闭无升级、限时窗口收敛三项失败，
矩阵结束后当前Surface列表为空。方向/自主resize/多窗口/parent/popup/subsurface、
强退进程退出和单次开闭循环均通过。不把尺寸专项扩大为完整GPU Gate或所有旧应用/
个人文件已恢复。完整报告为`tmp/smoke-device-20261007-014146/report.md`。
收尾时并行工作已覆盖为Debug `8fbb13b4df1a5eaa401d3d164f1462525f3654c9cdad6fa3e568b45d66e0a522`，
静态确认包含新首窗预算字段与当前尺寸入口；上述完整回归和重建像素仅证明固定的
`4facee95…`测试APK，不扩大为后续APK的独立验收。

2026-10-07补查管理员“打开时仍为880×600dp”的反馈：设备安装包仍为上述
`8fbb13b4…`，应用中心返回clientVersion1.0.6，检查时偏好为MEDIUM125%。
未覆盖安装APK、未重启会话、未修改字号偏好，保留已有Remmina与Moonlight窗口。
同一安装包上的实际GIMP3.2.6-2结果如下：

|启动路径|实际倍率|Surface内容(px)|含透明frame的外沿(px/dp)|
|---|---|---|---|
|应用中心正式打开路径，使用当前中档偏好|1.25|2151×1219|2199×1267 / 1099.5×633.5|
|公共launcher启动独立GIMP，进程环境显式指定150%|1.5|2592×1469|2640×1517 / 1320×758.5|

两次均核对当前Surface、native的`window_ui_scale`与Host的`container_opened`，
并查看PixelCopy：GIMP欢迎界面、工具栏、侧栏和四角正常。外沿宽度已随倍率放大，
高度按自然窗口比例保留，未强制填满750/900dp上限。大档检查只证明新进程采用150%
后的限幅链，不等于已复验用户在设置中选大并重启的操作；未新建或保存画布。
两个本轮空白GIMP实例均正常关闭，原用户窗口和MEDIUM偏好保留。
证据位于`tmp/window-cap-followup/`与本轮`tmp/spatial-device-debug/`。
管理员随后明确确认“现在比例已经正常”；按当前实际使用确认记录，不推断前一次
880×600dp反馈的根因，也不扩大为全部档位、画布工作流或所有应用验收。管理主窗口
保持880×600dp，已启动进程的倍率不会随偏好热切换。Release未补验。

复现构建、安装与完整Debug矩阵：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
bash scripts/install-linux.sh --configuration Debug
bash scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release换签会卸载重装并清除app数据/rootfs/home，须重新准备离线环境和应用。
Release smoke只核对targetSdk/ABI、无probe receiver、非DEBUGGABLE等静态项；不覆盖
头显三档尺寸舒适度、实体拖动/远近清晰度或输入；这些属于平台尺寸策略的独立验收。

主窗口预算的foot证据来自前序Debug
`82d53f7abe45379a0a82b4f03106985c70d034efff9696fd040cd8958eb91d5b`的200%倍率，
公共launcher首窗Surface1712×1048，
实际容器1760×1096，宽度符合主窗口外沿预算、保留自然长宽比例；PixelCopy确认标题、
终端文字及四角正常。随后经同一Host resize入口扩大至2200×1400，Surface实际跟随，
没有重新套用首窗上限。测试只操作本轮空白终端，不输入私人内容。

|属性|定义者|传输|每个消费者|恢复/清理|实际证据|
|---|---|---|---|---|---|
|界面倍率|GuestFontSize及持久偏好|公共launcher环境快照→同UID Wayland peer，有界读取单字段|UiScale；Host请求尺寸/min/max；renderer树及popup/subsurface；pointer/finger轴逆变换；IME锚点正变换|root parent共用倍率，Surface重建保留，真正关闭清理|前序GTK/Thunar/Chromium像素及点击；当前foot125%|
|高清buffer密度|当前会话最高需求向上取整1或2|wl_output整数scale与物理mode同步|GTK/Chromium原生buffer及Smithay采样|会话内只升不降，逻辑桌面1920×1080，分窗呈现比例独立|前序GTK bufferScale2；当前1.25尺寸正确；前序1.5和小档尺寸正确|
|首窗上限|Host小档默认dp、实际density与单侧frame；UiScale按字号放大外沿|启动JSON initialWindowMaxWidth/Height及initialWindowTransparentEdgePx→第一次OpenContainerRequested→逻辑configure及物理Host请求|UiScale按自然比例限幅；应用布局；中央frame/圆角、Host实际Surface|预算不设永久max、不用于嵌入child；Activity重建使用当前尺寸，Surface变化更新快照；后续resize不重套首窗策略|2026-10-07 foot三档尺寸及3000×2000 resize/重建/显示；frame开/关及density变更的主机预算测试|

以下三档及应用对照像素来自2026-10-05先行Debug
`f5dadd5f5d8cd3af25598ceb1e9964341117ddcda3e456fb978d768f07b9297b`，当时首窗内容
预算1805×1026；只能证明倍率链，不能作为当前首窗尺寸。通用缩放机制保留，当前档位改为100/125/150%；这些旧截图不能证明2026-10-07按字号放大的首窗上限。
Writer1742×1026空白profile画面来自Debug
`6ed80f2d2be130659c54cf73991e1944fc2ba0d60ce72d4c5d5c9e3f0a8114cf`；
菜单来自Debug `21c100f1182cdba9d4ab6b44ba1f775c80a7f9b1517fecb883754918ea99aa46`：
popup按实际root可见区域及多级parent坐标由Smithay执行flip→slide→resize，实测configure
逻辑320×513、位置0×0并出现GTK滚动控件；尾项滚动操作仍需头显复验。

实际PixelCopy逐个定位当前进程持有的精确windowId，检查画面后才注入控件点击。
受控GTK3布局中的侧栏逻辑宽度均为200，三档实际像素如下；未修改应用字体或CSS字号：

|档位|Surface(px)|侧栏宽度(px)|
|---|---|---|
|小100%|900×657|200|
|前序中150%（当前大档倍率）|1350×986|300|
|前序大200%（当前无此档）|1404×1026|400|

小档在同会话输出密度2下仍保留原布局比例。大档初始configure触发自然内容重排，四角和
控件未出现非等比拉伸。Thunar独立配置中侧栏小档约170px、大档约340px，设备标签完整，
标题、菜单、按钮及图标同步放大。按大档截图点击“File System”后，路径变为`/`并正确选中。
经同一Host resize入口放大至2200×1300后，图标重新排列，侧栏仍340px，无初始上限钳制。
这些PixelCopy证明Surface像素与一次输入命中，不能替代头显最终合成和物理拖动体验。

Chromium使用独立临时profile和本地测试页，不添加force-device-scale-factor。大档实际
Surface1000×1026，标签/地址栏和页面按钮同步放大；160×40 CSS像素按钮呈现320×80，
点击后文字由“Input test”变为“Clicked”。已有GPU初始化失败/L0限制仍存在，不能据缩放
截图提高浏览器的产品审核级别。Writer独立空白profile启动尺寸1742×1026，实际截图确认标题/菜单/工具栏/状态文字和图标同倍率；文档仍12pt、100%缩放，格式未被设置改写。

### 保存确认后立即重启

文字大小页面单独提供“重启应用”。弹窗提示保存文档并结束后台任务，确认按钮为
“确认重启”；取消不会执行任何退出。设置保存锁同步取得，重启等待写入完成，
写入失败不退出；重启期间禁用设置/启动，包维护事务或rootfs/provision受保护写入忙时拒绝。
确认令牌一次性消费，旧令牌、重复确认不会触发额外重启，不持久化或自动重试。

使用现有RuntimeSupervisor独占停止入口，确认已保存时传递discardWindows=true，允许
尚有窗口角色的会话进入StopBarrier；普通停止仍要求空角色，不改变应用正常关闭的保存等待。
必须观察PRoot真实退出并完成compositor清理，再关闭全部Linux/终端及Host媒体容器。
最后使用Android makeRestartActivityTask重新创建默认launcher，等待新的Activity绑定成功。
Android Application进程可保留，Linux会话和主界面重新创建；不自动重开旧应用，不清rootfs/home。

当前APK真机通过Debug-only provider触发同一生产工作流：

- 中125%已保存；空白foot、独立sleep后台任务和可接受的MP4媒体窗口同时存在。
- 取消后foot和sleep仍存活，旧确认令牌不能启动；再次请求确认及重复确认仅执行一次重启。
- 结果FINISHED/RESTARTED；两个旧guest PID消失，nativeObservation=EMPTY，Linux注册窗口0，
  dumpsys仅保留新launcher实例，旧Linux与媒体Activity均退出；INFO app_restart仅一组started/ok。
- 重启后仍为MEDIUM125%，重新启动foot得到新peer，Surface有效1588×973，实际PixelCopy确认
  标题、正文及四角正常（1588×973截图SHA-256
  `0a9e7ed0b9a014fc0320b51612d2d2c6e638757a7576ce0ac6ddfa93cdaa7beb`）。
  旧应用未自动恢复；此后正常关闭本轮空白终端。

此验证覆盖真正的生产停止/容器关闭/launcher重建链，未通过头显实点弹窗，不能证明弹窗
位置、清晰度和按钮物理命中。失败/忙、保存等待及重复请求有JVM测试；未人为中断rootfs
安装来做破坏性真机实验。资料为[Android重建任务入口](https://developer.android.com/reference/android/content/Intent#makeRestartActivityTask(android.content.ComponentName))及
[PICO打开/关闭容器](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)；
官方索引OS6.1、项目冻结BOM6.0.0与真机OS6.2的验证范围分别记录，不引入SDK升级。

上述2026-10-05版本完整矩阵在Vulkan L1/中心像素/Mesa26.2.2/正常关闭通过后，EGL窗口虽然创建但未取得
有效Surface，最终Android进程退出、后续service被背景限制拒绝；原版重复同类失败。
系统exit-info记录UNKNOWN/status0、缓存态，无唯一崩溃/外部操作根因，不能归因字体、
不能宣称本轮完整G3/G5通过。明确diagnostic=true后native记录managed=false/scale1、
首窗1920×1080，仍出现该失败，普通首窗政策不是完整解释。当前版本完整矩阵尚未
跑通；P6-011保留开放，与另一会话关闭/恢复验证分别核实。
缩放后popup/parent、重建、连续输入、IME锚点与物理拖放
完整矩阵仍须单列，既有scale1底座通过不能替代三档的所有工具包。P6-013保持进行中，
设置页及舒适度仍待用户头显操作；Release未构建、安装或运行。

前序guest临时源码/ELF及独立profile已从`/tmp/ui-scale-validation`和
`/tmp/font-three-browser`删除。本轮空白foot及自建MP4媒体窗口均已关闭，
自建媒体测试目录和临时调用/测试可执行文件已清理；未改用户文档或浏览器配置。系统应用对照只启动原有Activity、读取
尺寸；本地APK副本已删除。当前APK、重启/进程/Activity证据在`tmp/ui-restart/`，系统对照在
`tmp/system-window-reference/`，像素证据在
`tmp/ui-layout-scale/`及`tmp/spatial-device-debug/`，不提交私有图片/log。没有清app数据。

复验（仓库根，先保存文档）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
```

在设置选大150%/中125%/小100%后，点击旁边“重启应用”：先取消确认核对窗口保留，
再保存全部工作并点“已全部保存，重启”，检查全部旧窗口退出、应用中心重开和设置保留。
随后重新开Thunar、Writer、Chromium和终端：检查侧栏/图标/菜单
同步变化、首次窗口不超过参考范围（client固定/最小尺寸除外），再手动扩大并检查点击。
当前实验使用Debug；脚本不覆盖头显大小、清晰度、物理点击/拖动和IME观感。

资料核对（2026-10-05）：[GTK3.24.52 Wayland窗口](https://github.com/GNOME/gtk/blob/3.24.52/gdk/wayland/gdkwindow-wayland.c)
确认整数buffer scale与逻辑坐标分离；Chromium来源及机制见
[界面设计](application-management-and-terminal.md#整体界面大小与首窗尺寸)。
[PICO官方窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)
区分初始尺寸与永久resize边界；索引声明OS6.1、冻结BOM6.0.0，设备实际OS6.2，接口语义
不能冒称当前固件全范围验证。本轮未引入新SDK API。popup约束同时核对固定Smithay源码
`PositionerState::get_unconstrained_geometry`和`get_popup_toplevel_coords`；
[上游xdg-shell规范](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/stable/xdg-shell/xdg-shell.xml)
网页访问受防护拒绝，当前实现以项目锁定的上游代码/API和真机菜单验证为依据。

## 文件剪贴板触发的 ANR

2026-10-06：用户报告打开任意Linux窗口即无法点击，随后SpatialStudio无响应；确认此前
在设备上复制过文件。实际安装APK为上一轮Debug SHA-256
`449d9d2799e7557e69da2d64bd221e62980938a4a53dac27b4ba797eb02130f0`，两次系统
ANR分别发生于设备时间00:44:41与00:45:19，LaunchActivity及LinuxContainerActivity均
输入派发超时。DropBox保存的两份应用主线程栈均为
`onWindowFocusChanged → offerAndroidClipboard → ClipData.Item.coerceToText → StringBuilder.append → AllocateInternalWithGc`，
出现134250504/268501000字节分配失败、256MiB堆上限及数秒阻塞GC；不是只依据窗口看似
无响应推断。native compositor线程当时在epoll等待，没有出现在主线程阻塞链。

直接触发路径为Android→Linux剪贴板同步在UI焦点回调中转换文件URI。
[Android官方ClipData.Item](https://developer.android.com/reference/android/content/ClipData.Item#coerceToText(android.content.Context))
说明coerceToText会尝试打开URI提供者的文本流并读入String，不是仅返回已经携带的文字。
该调用自提交`204ef94`（2026-08-21）存在；本轮字体/重启提交没有引入此调用，前一轮
交付版本仍包含此缺陷。没有读取或记录用户剪贴板/文件正文、具体URI或私有文件大小；
具体文件的提供者转换实现未单独分析。两次ANR直接栈证据不能排除其它独立稳定性问题。

修复统一ClipboardBridge：只接受首项inline text，跳过Linux origin、空值、URI-only与
Intent-only，不调用coerceToText、不解引用文件、不把URI路径当文字。最多64KiB UTF-8，
先检查CharSequence长度再toString，随后检查有界UTF-8字节数，超限整体拒绝；系统
剪贴板不清空、不替换。文件传输继续使用既有文件授权/标准拖放，与文字剪贴板分别处理。

修复APK SHA-256 `42a450cb6a690ef94950bb6a269a4471356d4c91d3644692b2c8d27330f0b26d`，
`assembleDebug testDebugUnitTest checkModuleBoundaries`通过，354项JVM无失败/错误/跳过，
共同窗口frame检查通过。同签名覆盖安装，未清app/rootfs/home；已核对设备实际包hash。
Debug-only clipboard_contract通过6项真实ClipData测试：普通中文、URI-only、声明text/plain
但只有URI、Intent-only、Linux origin和超限文字。方法不修改系统剪贴板，只输出类型/数量/
inline长度/是否接受；主机另外验证超限CharSequence未发生正文访问/复制，以及中文/emoji
UTF-8边界。实际终端Surface1588×973与Mousepad空白页783×641有效，逐一查看PixelCopy，
确认标题/正文/四角正常；新终端与Mousepad窗口保留供用户原文件复制后实体操作复验。
基础Debug smoke 8项、17.8秒通过；完整smoke尝试在已绑定socket、RUNNING与GPU资产
校验后，首个Vulkan探针启动被系统以background UID拒绝，27.3秒退出。系统记录相应
Android进程UNKNOWN/status0、importance400，无ANR trace，完整矩阵保持失败；不能
将这项既有生命周期问题归因剪贴板或宣称G3/G5全绿。

当前设备clipboard查询没有取得原文件URI，不能把上述固定ClipData测试或PixelCopy
冒称用户原文件复制后的实体输入回归；需要用户再次复制同一文件并在多应用窗口点击操作。
Release未构建、安装或运行，当前实验使用Debug；脚本不覆盖头显鼠标点击、跨窗焦点及系统剪贴板交互。
诊断证据保存在项目`tmp/anr-investigation/`及`tmp/spatial-device-debug/`，不提交原始系统
ANR/日志/图像。Debug provider受现有DUMP和shell UID约束，Release无此入口。

## 中文输入法与候选框

2026-10-05：已在统一 Host 输入桥实施候选显示修复尝试，沿用设备系统
`com.bytedance.pico.inputmethod/.PicoIME` 1.2.8，不按 Linux 应用名适配。用户原始对照为：
Shift 可切中文，提交内容来自 Android 输入法；同一输入法在其它一体机应用中候选可见，
在 SpatialStudio 内不可见。本轮用户按已准备的 Writer 空白页流程切中文、输入 `nihao`，
目视确认候选框已显示；这证明该 Writer 场景恢复，不扩大为候选选择、其它应用或完整输入矩阵通过。
修复同时补齐数个桥接缺口，尚不能唯一归因到某个单一改动。

Debug APK SHA-256 `d3100f5ab317f8094e0cb3a1a76b3e5a3746fcd456a6467bde4b637692c3c767`；
目标 Android 16/API36、PICO OS6.2、arm64。设备安装包 hash 已与本地 APK 核对一致，
同签名覆盖安装及 smoke 均无数据重置，rootfs/overlay READY，既有 home 和应用供给保留。
默认 IME 与 `show_ime_with_hard_keyboard=0` 未变，没有新增 Fcitx/IBus/Rime。
系统预装输入法与 APK 自带 Linux 引擎是不同边界；该设置不能单独解释其它应用正常的对照。

统一修复维护有界当前组合区 Editable、Android UTF-16 选区、batch 与 extracted-text
反馈，Wayland preedit 使用 UTF-8 偏移。finish 保留已输入组合文字；旧连接 close/write/key
及旧 Activity detach 不得操作新连接。重复点击仅请求显示，有效连接不反复 restartInput；
透明编辑器保留正常 View alpha，透明度由像素提供。候选列表和候选 View 仍由系统 IME 管理。

|属性|定义者|传输|消费者|更新/恢复|证据|
|---|---|---|---|---|---|
|编辑区启停/类型|text-input-v3 已提交 enable/content type/generation|Smithay→JNI→Host 主线程，稳定 owning WindowId|LinuxImeTarget/InputConnection|同窗重 enable 也识别为新编辑区；disable/leave/destroy/stop/fatal 清理|Android 16 项连接检查；Writer/Mousepad 实际 enable|
|光标锚点|text-input-v3 cursor rectangle|renderer 同源 root/embedded/popup/subsurface 原点→buffer 矩形及尺寸→JNI|LinuxImeView→CursorAnchorInfo，frame 由 View 全局矩阵计入一次|layout/resize 重发；Host 快照补发 late attach/recreate|5 项几何/UTF-8 JVM测试；Writer connection/cursor-target/cursor-anchor 日志；缩放/重建候选目视待验|

验证：assembleDebug、337 项 JVM、主机 Rust suite、模块边界与窗口契约通过；
Smithay 补丁在锁定 vanilla 文件上应用及重复应用通过。Debug `ime_connection_test`
在真实 Android Editable 上 **16 项通过**，覆盖组合区/UTF-8光标、选区/extracted、
newCursorPosition、batch、finish/单次提交、旧连接关闭/写入/按键隔离、密码禁学习及
大段提交不缓存文档；测试 View 未挂载，不控制用户输入，也不输出正文。

完整 Debug `--full --quick --loop-count 2` 为 **54/56**，157.4 秒；方向全帧 hash 与
popup configure/commit 失败，不能写成完整 G3/G5 全绿。方向探针等待映射稳定后定向
复验 hash/中心像素通过；popup 两次有 configure 和 outside dismiss，但复验未观察到
commit/present。前次同窗日志显示 focused/sighted 均 false、tier=Hidden，正常呈现节流
与失败同时存在；仅此不能断言唯一根因，也不通过强制可见或修改参考 hash 消除失败。
P6-004按管理员决定已完成当前阶段任务，完整设备回归仍归P6-011；下述实际验证与未证明范围保持独立。

已打开 Writer 空白文档和 Mousepad，Writer 真实 Surface 抓图确认空白页/工具栏完整。
Writer 曾在 Android windowFocus=true 时产生 connection/show-request/cursor-anchor；
用户随后确认 Writer 候选可见，尚未逐项验收选择/位置与其它编辑器。闲置 IME 隐藏状态
不代表故障组合态。用户反馈后脱敏快照为 inputShown/inputViewStarted=true、IME vis=3，
实际 Writer 光标矩形宽1、高31～35；candidatesViewStarted 仍 false，与目视候选可见并存，
不能用该标准标志判定系统自定义候选 UI。PixelCopy 只看
Linux Surface，不能证明系统候选 UI 或头显最终合成。用户测试步骤：

1. 在头显中点击 Writer 空白页，用实体键盘按 Shift 切中文，输入 `nihao`，暂不提交，
   确认候选可见、位置合理；选第二个候选，确认只提交一次。
2. 组合输入中点击原编辑区，确认候选/拼音不中断；切 Mousepad 重复，切回 Writer，
   确认没有串窗、重复字符或 Shift/Ctrl 粘连。缩放窗口后再次输入，检查候选跟随。
3. 若仍隐藏，保持组合态回复；再用应用中心现有搜索框作为原生 PICO SearchField 对照。
   它属于同 APK 的 launcher Planar，不是同一个 Linux 容器；不能把它的结果扩大为同模板 EditText 验证。

未知项：Writer 已确认流程以外的候选可见/选择/空间位置、物理与软键盘差异、切窗/resize/recreate/密码框
完整矩阵及实际故障时序。Android/PICO 失焦仍正常释放按键、清 Wayland 焦点并隐藏 IME；
候选 UI 是否导致误失焦未证明，未以持续保留 guest 焦点规避。Host 当前只镜像组合区，
未导入 guest 周边文档；跨已提交文本自动纠正/重组合、代码点删除不假装支持，原有
surrounding-delete 的 Unicode 语义仍需验证。showSoftInput=true 仅表示请求已发送。

复现与清理（仓库根目录、Debug）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
ime_request_id="ime-check-$(date +%s)"
scripts/adb-linux.sh shell content call --uri content://com.zkwz.spatialstudio.device-debug --method ime_connection_test --extra "request_id:s:$ime_request_id"
sleep 1
scripts/adb-linux.sh shell run-as com.zkwz.spatialstudio cat "cache/device-debug/$ime_request_id.json"
scripts/adb-linux.sh shell run-as com.zkwz.spatialstudio rm -f "cache/device-debug/$ime_request_id.json"
scripts/launch-guest-app-linux.sh lowriter --norestore --nofirststartwizard
scripts/launch-guest-app-linux.sh mousepad
```

证据位于项目忽略目录 `tmp/ime-analysis/` 与本轮 `tmp/spatial-device-debug/`，只导出
连接检查名称/布尔值、几何/焦点/长度；IME/键盘正文不入日志。输入检查 JSON、截图的
设备副本已清理，测试编辑窗口留给用户；结束后正常关闭并选择不保存测试文字。
Release未构建、安装或测试，当前实验使用Debug；中文候选、键鼠、切窗、窗口缩放和头显目视需要独立动态证据。

资料访问2026-10-05：[Android 候选 UI](https://developer.android.com/reference/android/inputmethodservice/InputMethodService)、
[BaseInputConnection Android16](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/core/java/android/view/inputmethod/BaseInputConnection.java)、
[CursorAnchorInfo](https://developer.android.com/reference/android/view/inputmethod/CursorAnchorInfo)、
[InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection#requestCursorUpdates(int))、
[显示请求语义](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))。
PICO 中文官方索引当前声明 OS6.1，TextField 页未提供导出候选列表或嵌入候选 View 接口；
其声明不证明目标 OS6.2 头显的物理键盘候选可见性。

## Linux软键盘入口设置

2026-10-07：设置“常规 → 键盘”提供“显示虚拟键盘入口”和“隐藏虚拟键盘入口”，缺省隐藏。说明为“点击应用窗口时是否显示虚拟键盘图标，使用物理键盘时建议选择隐藏。”已有保存选择保留；缺省和非法类型均回退隐藏。布尔偏好linux.softKeyboardOnClick通过Application级SettingsRepository原子保存，成功后即时发布给各LinuxContainerActivity；已有、新建及重建窗口消费同一偏好，加载前不主动显示。关闭时仍建立编辑焦点、InputConnection和text-input桥，仅停止点击/enable后的showSoftInput与WindowInsets显示请求，并使用SOFT_INPUT_STATE_ALWAYS_HIDDEN；不在每次点击时hide或restartInput，不修改默认IME及全局硬键盘设置。管理页搜索框等Host原生输入区不属于此Linux窗口开关的范围。

资料访问2026-10-07：[PICO官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)当前声明6.1语料，项目BOM保持6.0.0，目标设备为Android16/API36、PICO OS6.2、arm64；[TextField页](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_textfield.md)提供keyboardOptions/keyboardActions，没有给出本项目可直接使用的键盘入口图标控制项。[Android焦点时软键盘显示](https://developer.android.com/reference/android/widget/TextView#setShowSoftInputOnFocus(boolean))与[显示请求](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))支持将编辑连接与显示请求分开处理，不能据此直接证明PicoIME自定义图标或候选UI的头显效果。

入口功能验证Debug APK SHA-256为37f35f6f2c51213641dc5e0e46127d6c584ef1dad120c06c85f24d4181a1a9ca，设备安装hash核对一致。同签名覆盖安装DATA_RESET=false，rootfs/overlay20260815 READY，home与应用数据保留；默认IME仍为com.bytedance.pico.inputmethod/.PicoIME，show_ime_with_hard_keyboard仍为0。当前设备已安装本轮Debug并选择隐藏入口；Release未构建/安装/验证。

验证：370项Debug JVM及模块边界通过；新增持久化/非法类型回退/单飞/保存失败保持旧值检查通过。真机真实Android Editable/InputConnection检查19项通过，包括关闭入口后编辑器及组合/选区保留、切换后原连接继续使用、UTF-8光标、单次提交、旧连接隔离与密码禁学习；该测试使用未挂载View，不能证明实际系统候选UI。实际诊断foot窗口取得Android焦点，开关即时将softInputMode从48变为51，两种状态下editorActive/editorFocused/windowFocused均为true；Activity重建后Surface恢复且隐藏偏好、编辑器和焦点保持。重启进程后偏好false也保留，最终基础smoke17.4秒通过。

完整Debug窗口/GPU矩阵为39/46通过、174.3秒；方向hash/像素、自主resize、双toplevel、parent、popup真实提交/像素/外点关闭、subsurface及两轮开闭通过，GPU供给修订/资产与vk/egl映射等7项失败。设备缺少完整GPU供给，不能把本轮写成完整G3/G5通过，也不能据此判定输入法改动导致GPU故障。固定最终APK新增的仅Debug窗口模式快照入口已单独核验，完整矩阵运行于相同产品实现的前一个Debug构建。验证期间另一次设备安装覆盖了APK，已重新安装固定本轮APK并核对hash，未用覆盖后的版本继承本轮结果。

文案和默认策略更新Debug APK SHA-256为a8e67cad6b65bcea223387eef8f19f48fea73f516e86ccc9aa802cb4c0602815，设备安装hash核对一致；370项JVM、模块边界、19项真机输入连接及17.5秒基础smoke通过，无清数据。缺省/非法字段隐藏与已保存true保留由主机检查覆盖；本轮未重跑GPU完整矩阵；用户已测试当前设置并确认有效，采纳简短文案及默认隐藏策略。

用户头显已确认“键盘图标不出现，中文候选框正常”，并在文案及默认策略更新后确认有效、采纳修改，证明当前设置及点击Linux应用与物理键盘中文输入场景达到需求。未证明：手柄/眼手专项、实际候选选择及物理键盘最终提交的单次性、点击组合态/切窗/resize恢复矩阵、没有物理键盘时的体验、头显设置排版和Release。头显验收时选择隐藏入口，点击Writer或终端编辑区，使用实体键盘切中文并输入未提交拼音，确认无键盘图标且候选可见；选择候选并确认只提交一次，重复点击和切窗后再次检查。恢复显示入口后核对能再次从图标唤起软键盘。P6-016按本轮实现、主机/Debug及用户头显确认完成；扩展矩阵和Release保持独立未证明项。

Debug复现（设备选择通过本机配置，临时请求文件用后删除，不导出输入正文）：

```bash
scripts/smoke-device-linux.sh --configuration Debug --quick
keyboard_request_id="keyboard-check-$(date +%s)"
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell content call --uri content://com.zkwz.spatialstudio.device-debug --method keyboard_settings --extra "request_id:s:$keyboard_request_id" --extra show_on_click:s:false
sleep 1
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell run-as com.zkwz.spatialstudio cat "cache/device-debug/$keyboard_request_id.json"
scripts/adb-linux.sh -s "$(python3 scripts/lib/project_config.py get device.serial)" shell run-as com.zkwz.spatialstudio rm -f "cache/device-debug/$keyboard_request_id.json"
```

Android Release未在该范围验证，当前实验使用Debug。



## 媒体自然尺寸的桌面对照环境

2026-10-05：保留现有 Debug APK/rootfs/home 与用户窗口，未安装 APK、重置数据或修改
窗口尺寸配置。现有本地 AArch64 QEMU/PRoot + Weston 桌面已启动，1920×1080，
软件图形；Thunar 测试目录与 imv 的 1280×720 样例经桌面窗口像素确认，mpv
通过同一 Wayland GUI 会话完成160×90样例首帧解码并报告`gpu-next` VO；
未抓取mpv媒体像素，不以VO日志代替最终呈现证据。
用户在该模拟器实测反馈：低分辨率视频使mpv窗口非常小，底部播放控制条难以操作；
高分辨率视频窗口很大，疑似可能超出桌面。此为用户目视证据，未采集逐文件几何值，
不能将“疑似超出”写为测量结论；也不代表所有Linux桌面环境。
与mpv0.41.0默认auto-window-resize及未设置autofit的源码机制一致；该低分辨率
现象不作为SpatialStudio独有窗口缺陷，因此本轮保留尺寸策略。镜像可间接改变mpv
版本/配置、桌面合成器及输出缩放，应用可用autofit-smaller/autofit-larger调整自动
尺寸，Wayland合成器也可通过configure_bounds参与大窗口限制。
依据：[mpv手册](https://mpv.io/manual/stable/#options-autofit-smaller)、
[0.41.0窗口几何](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/win_state.c#L85)、
[Wayland区域处理](https://github.com/mpv-player/mpv/blob/v0.41.0/video/out/wayland_common.c#L3775)。

两端共同目录为 `/home/spatialdesktop/SpatialStudioTestCases/window-size-comparison`。
含9个6秒/8fps/无音轨的H.264 MP4、同尺寸18张PNG/JPEG及原始160×90 AVI，
横屏尺寸为160×90、320×180、640×360、960×540、1280×720、1920×1080、
2560×1440、3840×2160，另含720×1280竖屏。媒体约30.53MiB；全部28个媒体的
尺寸/编码/首帧解码通过，包含说明与manifest的30个文件在模拟器与真机均通过
SHA-256校验。样例及生成/校验脚本保存在本地测试目录和 `tmp/window-size-analysis/`，
不属于APK发布资产。

本地/真机mpv分别为`1:0.41.0-5`/`1:0.41.0-6`，imv均为`5.0.1-2`，Thunar分别为
`4.20.9-1`/`4.20.10-1`；上游mpv版本相同，包修订和图形环境并非逐字节相同。
未设置geometry/autofit/autofit-smaller或控制条缩放；图片测试必须显式选择相同
查看器，避免默认关联不同。逐个关闭旧播放器后直接打开，再比较空闲窗口拖入；
不先手动缩放。记录默认尺寸、控制条可操作性、大图约束与媒体比例。

复用/传输命令：

```bash
scripts/local-emulator-linux.sh gui
scripts/local-emulator-linux.sh gui-exec /usr/bin/dbus-run-session -- /usr/bin/thunar /home/spatialdesktop/SpatialStudioTestCases/window-size-comparison
scripts/push-test-case-linux.sh device window-size-comparison
```

真机已有Thunar保持运行；本轮自动新窗命令未观察到新的container事件，不能据此声称
真机目录已打开，用户在现有Thunar中按Ctrl+L输入共同目录。当前Weston默认小窗口
及控制条困难已由用户确认；逐文件两端geometry、imv对照、其它桌面合成器的bounds
效果及Release仍未证明，P6-007整体保持开放。此轮未更换APK，Release构建/换签/静态断言及头显
手测命令仍按[现有验证说明](appcenter-direct-links-validation-20261004.md)。

## 本机文件授权与文件系统视图

2026-10-05：PICO Swan / Android16 API36 / PICO OS6.2.0，固件 incremental
`20260929123621`；Debug APK1.0/code1 SHA-256
`6fef3e93779c92092d92265bc1e401b96a5d1ef534160aab0b53568ad32d80f8`，
rootfs基线`20260815`及当前本地应用供给环境；冻结Termux PRoot commit
`894e5789cd982e53d644bb3a13332f1d35e907ac`。本轮覆盖安装，无卸载/清数据。

产品会话增加 `-b /:/mnt/android`，`/mnt/shared` 为指向 `/mnt/android/sdcard` 的
客体软链接。Android根目录仅在独立入口呈现，Linux自身rootfs/home不替换；实际操作
由同一APK真实UID的Android权限决定。宿主绝对软链接经同一根绑定转换；不增加第二个
非对称storage绑定。已有非托管`/mnt/shared`保留并拒绝启动准备，不覆盖用户文件。

系统授权使用公开`ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION`，目标固件解析到
`com.picovr.settings/com.picovr.fragments.ManageAllFilesDialogActivity`，缺失时尝试公开的
全应用授权设置页。启动页及设置“本机文件访问”复用该入口；用户已报告点击授权，
产品`Environment.isExternalStorageManager()`查询为true。状态不保存为偏好，Activity恢复
重新查询；无入口或查询失败给出反馈，拒绝广泛访问不阻止使用已有Linux私有文件。

`test-file-access-linux.sh`通过显式Debug Service和统一GuestAppLauncher运行合成文件Gate，
不是run-as直接运行的旁路PRoot。已验证：

- `/mnt/android/system`、`/mnt/android/etc`可访问；`/mnt/android/data/system`列举被拒绝。
- Documents中ADB创建的合成文件被Linux读取；Linux编辑后的文件从Android侧按hash复核。
- Documents、Download、Pictures之间创建、追加编辑、复制、移动、删除，以及复制到Linux home通过；包括中文和空格文件名。
- `/mnt/shared`与`/mnt/android/sdcard`、`/mnt/android/storage/self/primary`、`/mnt/android/storage/emulated/0`读取同一文件，绝对软链接未落回错误的guest路径。
- `appops ignore`时产品API报告false，读取/追加修改其它来源既有文件返回EACCES；恢复allow后实际操作通过。撤销广泛权限仍可能允许APK创建自身文件，这是Android自身权限范围，不作为越权。
- 强停并重新启动产品会话后，映射及共享文件/Linux副本保留。Gate恢复用户原allow状态，产品API为true；自身共享目录、Guest脚本/副本/回执均已清理。

前置为已有当前候选环境的`/usr/bin/python`；Gate不下载依赖，也不重装APK/rootfs。
操作会临时改变授权并重新进入前台，且显式重启进程，运行前保存/关闭用户应用。
构建、安装和复验命令：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/test-file-access-linux.sh
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
```

主机所有Gradle单测/模块边界通过，包括授权拒绝/变化/入口失败和软链接碰撞不覆盖。
同签名覆盖安装后原allow授权保留，无数据重置；文件专项Gate在上述APK通过。
完整Debug smoke运行144.7秒，G0、Vulkan/Turnip及Zink L1/中心像素、geometry、
多顶层/parent/popup/subsurface、正常关闭/升级及两次开闭循环通过；方向探针指定像素
通过，但全帧hash为`1701418549612244941`，不匹配脚本参考
`13130542287972177165`，因此整体smoke退出1，P6-011未验收。未改参考值来消除失败。

未证明：当前Thunar头显实际浏览/拖放/撤销返回交互、USB/SD挂载及热插拔、SAF-only或云
provider、其它用户/工作资料、权限变化时已打开FD/正在写入的行为、共享存储chmod/chown/
硬链接、当前Release。普通文件管理器若具有额外系统特权，其权限不会自动授予本APK。
所有guest共享真实APK UID；本机映射不是应用间沙箱，也不能替代Android系统隔离。

当前Debug复验在设置授权后，于内置终端进入/mnt/shared及/mnt/android，以可丢弃文件验证读写、复制、移动、重命名和删除。
Thunar可用性按管理员确认维护；当前本地来源仅在Debug提供，Android Release来源与交互分别待验。
检查拒绝授权、授权返回、重启以及同签名更新后的状态；Release静态smoke不执行此文件Gate。

## Debug 控制入口与回归范围

目标OS6.2的`dumpsys activity broadcasts`已明确记录CLOSE_WINDOW、READBACK等请求
被`mBroadcastConsumerDeferApply`延迟。完整smoke的关窗、读回、输入、窗口上限和GPU
供给统一走显式RuntimeProbeService，以实际回执和像素断言交付，不依赖广播返回文本。
所有WindowHost操作排到主线程；没有改SDK接口或产品窗口关闭语义。

2026-10-05核对PICO官方[全球英文索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)
（语料声明PICO OS6.1）与[WindowContainer生命周期](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_spatial-container_manage-windowcontainers_manage-the-lifecycle-and-state-of-a-windowcontainer.md)。
中国大陆中文/全球中文及中国大陆英文索引本轮工具访问失败，全球英文索引可读；生命周期
页面经Linux HTTPS读取。文档描述生命周期与空间焦点/可见性是不同状态，但不能证明
OS6.2的广播交付。本轮延迟结论来自真机，工程BOM保持6.0.0，不进行SDK升级。

方向探针的独立PixelCopy复核为1920×1080，四象限颜色/分界与16px圆角完整。
与独立生成的RGBA参考逐像素比较，仅7个圆角边界像素有alpha254/1等取整差异，
其余2073593像素一致；这是Surface截图证据，不能等同于原始GL读回。
推断全帧hash差异可能与边界采样有关，实际GL差异来源和可复现参考仍待核实，
不宣称完整G3/G5当前回归全绿。仅向本轮新建方向探针发送关闭请求，未向其它窗口发送关闭请求。

## 媒体与性能

Guest mpv 是 Turnip/Vulkan Wayland L1 路径。Host media-bridge 是独立 Android 能力：
Debug 使用 libmpv，Release 使用 framework MediaPlayer；不透明接管其它 Linux 应用。
Host 视频 fit-center、decoder buffer 与布局 resize 解耦，32 次连续 resize 无额外
surfaceChanged；PixelCopy/reference、暂停/Surface 重建/关闭已有 Debug 验证。

framework AVC 最小 Gate、无窗口 Codec2 1080p60 decode-only、HEVC/AAC/reference/共存
稳态分别通过各自基线，不能当作当前 Debug libmpv 的性能结论。
libmpv 的短时 AVC、软件解码、外置字幕和暂停重建已验证；各种格式、实时同步/长稳及
头显仍开放。Guest 60fps 共存性能未达标，驱动采样及限制见 [Phase 4](device-validation-phase4.md)。

当前功能任务在 [Phase 6](../progress/phases/phase-6.md)，逐款审核在
[Phase 6.3](../progress/phases/phase-6.3.md)，不以出窗或单次截图替代完整应用验收。

## 跨空间拖放：系统前置与实现边界

2026-10-05 在 Android 16/API36、PICO OS6.2.0、Spatial SDK BOM6.0.0 上，用独立
Debug APK 的两个 Planar WindowContainer / ComponentActivity / Android View 验证。
APK SHA256：`e772511e0b7f055c559ff66a4a1d042509f646c488b6331be5c25bc4d29fe8b0`。
探针复用产品中央透明frame源码并实际裁切内容，安装未替换产品APK、未重启既有Linux
进程、未改rootfs/home；这是系统输入前置实验，不是Linux应用功能或Release验收。

用户选择鼠标并反馈测试有效；10次启动均获系统接受，9次目标接收，其中同窗3次、
A→B与B→A各3次。跨窗日志包含源EXIT、目标ENTER/LOCATION/DROP与双方ENDED，
拖动期间源/目标焦点可反复切换。一次离开窗口后无DROP，双方ENDED仍为true：
不能用Android `DragEvent.result` 推断Wayland目标已接收。10次系统接管均先发送
原触摸流ACTION_CANCEL，该事件不能在有效拖放会话中提前释放guest按钮。
额外120ms选项没有start_scheduled记录，不能把用户整体反馈当作该路径的日志证明。

实现路线：guest标准data_device请求→稳定dragId/源窗口→Android全局拖放→目标窗口局部
坐标→Smithay MIME/动作协商与FD传输。Android只携带本会话不透明token，不向系统空白处
发布guest文件URI；接收仍由应用决定，不按应用名称或应用中心名单适配。
保护范围只覆盖有效拖放会话；普通失焦继续释放键鼠，真正取消/销毁/断线必须终止并收敛。
正式桥已接入全部Linux窗口，契约见[guest-drag v1](../../protocol/guest-drag-v1.md)。
单seat租约在native started到达时建立，主线程开启系统拖放；DROP/CANCEL只转发一次，
源/当前目标Surface销毁、窗口关闭、会话停止和故障清理均收敛，旧token不能覆盖新会话。
客户端wl_shm图标限制512×512/10Hz并等比显示，不可读的可选图标使用通用文件图形。
JNI使用局部frame，坐标复用去透明frame后的Surface→buffer及native geometry命中变换。

当前产品Debug APK为837540860字节，SHA256
`297becd3865f36ea9c3d95a86927df9220fccd2ffb602dcb7086243dd7133916`。
实现提交`2837a37`；当前APK已核对设备SHA256。
本轮138项JVM测试（包含3项拖放状态回归）、61项Rust window-model/runtime-ipc测试、
JNI导出、模块边界与共同窗口契约检查通过。核心功能版本完整Debug smoke **54项通过**（146.7秒，
`--full --quick --loop-count 1`）：包含Vulkan/Turnip与OpenGL/Zink L1/中心像素、方向hash、
geometry/parent/popup/subsurface、关闭升级及开闭循环。首次运行的popup枚举/关闭升级
两项失败在完整矩阵复跑中通过，不据此宣称已定位其间歇根因。
当前APK只补充启动分阶段诊断日志，安装smoke **8项通过**（15.9秒）；未重复完整GPU/窗口矩阵。
安装未换签、未清除rootfs/home/本机文件授权。
Debug服务在实际Thunar注入pointer按下/移动后，已观测真实client的data_device请求和
native→Host started upcall；Host未接受启动，随后validated=false正常收敛，未伪造成功。
该注入没有物理Android按下流，尚不能确定拒绝发生在源所有权检查还是系统startDragAndDrop，
只证明客户端请求与失败取消链路；物理鼠标系统接管及数据消费仍待测试。
测试后关闭并恢复本轮Thunar窗口，没有批量关闭用户应用。

测试目录`~/SpatialStudio-DnD-Test`只含新生成的AVI；在Thunar中将其拖到空闲mpv，
再到窗口外松开并确认后续点击，用于验实际数据消费和取消恢复。测试文件暂留供用户手测；
结束后只删除该测试目录。临时系统前置探针已卸载并删除源码/APK，取证摘要仅留项目tmp。

Thunar→mpv、其它工具包、异步启动、实际窗口销毁/重建期间拖放、客户端图标最终空间反馈、
手柄/手势和Release仍未证明；上述系统前置与单测不能替代产品数据传输验收。
当前实验使用Debug，用户仍需同一鼠标实测及头显图标/命中确认。

官方依据：[PICO拖放](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_拖放-ui-组件.md)
与[Android View拖放](https://developer.android.com/develop/ui/views/touch-and-input/drag-drop/view)。
访问于2026-10-05；PICO索引声明OS6.1语料，当前OS6.2行为以上述Debug实测为准。

## 复验与 Release

Debug 真机入口（拖放实现验证同时遵守[应用接入规则](../../AGENTS.md#72-应用接入与部署)）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug :compositor-host:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1
```

Android Release未在该范围验证，当前实验使用Debug。



换签卸载重装会清除应用数据、rootfs 与 Linux home，需要重新安装离线环境。
Release smoke 主要断言 ABI/SDK、无 Debug probe、非 DEBUGGABLE；不覆盖头显画面、
实际输入、编辑保存、音频同步和长稳。机器配置及原始日志只留项目忽略目录。

## 空间窗口应用名称

2026-10-05，B3110 / PICO OS6.2.0 / Android16/API36，Spatial SDK BOM6.0.0，
rootfs20260815、Mesa26.2.2；最终独立构建Debug APK大小835672933字节，SHA-256
`6daa3629dc030bfd44fe256d5ba8cc0cfafd09588c99ef4ff00d7f09e5f1a96b`。
正式实现见本地提交`7aebfc7`。未换签、未清除应用数据/rootfs/home，测试只删除自己的desktop/script和新建窗口。
APK为本轮窗口命名独立构建，未包含共享工作区仍在编写的拖放改动；冻结libmpv及本地公开Debug来源资产复用已有版本。

### 接口与真机事实

- [Activity.setTitle](https://developer.android.com/reference/android/app/Activity#setTitle(java.lang.CharSequence))
  与 [setTaskDescription](https://developer.android.com/reference/android/app/Activity#setTaskDescription(android.app.ActivityManager.TaskDescription))
  是Android公开接口。2026-10-05读取PICO中文官方索引（语料声明OS6.1）及
  [容器声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)，
  同版本SDK6.0.0公开接口未发现专用rename能力，不能据captionBar显隐字段推断改名。
- 实际Swan每个Linux容器为独立Task。同一终端的两个窗口分别保持`终端 · Name-A`、
  `终端 · Name-B`的TaskDescription label；焦点切换、SDK tagged restore、关闭互不覆盖。
  当前固件SystemUI实现读取TaskDescription label并处理变更；其制品只在本轮忽略目录分析，
  没有复制进Git。Task及系统实现证据仍不能代替头显导航栏最终光学显示。
- 客户端晚设置app_id、三次连续标题的最终值、用户home NoDisplay desktop的名称匹配，
  均经当前Provider及实际Task断言。Activity重建回执等待新的有效SurfaceView出现，
  随后相同WindowId、标题和Task名称保留；resize到1280×720后仍正确。
- Android侧受管PRoot peer的`/proc/<pid>/exe`实际是`libspatial_proot_loader.so`。
  该loader以首个NUL之前的argv[0]保留实际程序名；只读取这一字段并在前后校验stat starttime。
  真实peer可执行文件匹配本地Exec通过；不扫描/proc、不读取后续参数/环境，不沿进程树命名。
- Mousepad由真实StoreController启动并得到应用名；Terminal=true的Vim得到显式`Vim`名。
  终端派生且无desktop的Wayland测试程序使用自己的标题，不继承父终端名称。
  名称关联没有赋予额外关闭、parent或输入能力；这些事实不提升Vim或其它候选的兼容等级。

### 共享字段消费

|属性|定义者|传输|消费者|恢复点|证据|
|---|---|---|---|---|---|
|app_id/title/peerPid|Wayland模型与socket peer|同APK JNI回调→注册表|IO WindowNameController；标题250ms有尾更新|首次真实buffer后补发、app_id_changed与timer|晚到app_id/最终标题/实际peer Gate|
|applicationName/nameSource|本地目录、直接启动元数据、peer程序名|稳定WindowId注册表StateFlow|Linux/媒体Activity共用title与TaskDescription绑定；运行中列表|暂停态仍观察，重建重新消费快照，缩放不改名|Linux独立Task/重建/resize/restore Gate；媒体消费者代码审核，未单独做媒体名真机Gate|

### 验证与复现

隔离构建通过253项JVM单测、2项Rust元数据调度测试、模块边界与JNI导出校验。
最终APK完整Debug `--full --quick --loop-count 2` **56项通过**（144.2秒）：
包含G3 Vulkan/Turnip与OpenGL/Zink L1、方向hash/像素、geometry、parent、popup、subsurface、
关闭升级及开闭循环。本轮没有改GPU、frame或参考hash；前序其它APK曾有方向hash差异，
不能将这次通过解释为该差异根因已解决。GPU呈现没有升级为L2。
窗口命名专项 **18项通过**；本轮回归前已有2个窗口，专项保留，未批量停止既有会话。
原始报告保存在项目忽略tmp目录，不复制设备序列号或私有路径进Git。

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 2
python3 scripts/window_names_gate.py
# 独立构建的Debug产物可用项目内路径显式选择：
scripts/smoke-device-linux.sh --configuration Debug --apk tmp/window-names/app-debug.apk --full --quick --loop-count 2
```

专项使用现有guest-window-probe的metadata模式，首次使用前完整smoke负责stage最新probe。
头显最终导航栏名称/截断、实际系统最小化、Host媒体名称及Release尚未证明，P6-012继续开放。
当前保留Mousepad、Thunar窗口供用户查看应用名与标题。

Android Release未在该范围验证，当前实验使用Debug。



换签安装需卸载重装，`--allow-data-reset`授权脚本处理签名冲突并清除应用数据/rootfs/home，
之后重新安装离线环境。Release smoke仅做ABI/SDK、无Debug probe receiver、非DEBUGGABLE等
静态项；不会证明导航栏实际文字、头显清晰度、最小化/恢复、输入、保存、音频或长稳。

## 应用版本配方与 imv 供给

2026-10-06，PICO Swan / OS6.2.0 / Android16，Debug、targetSdk36、arm64-only。
imv上游5.0.1，项目包5.0.1-3，已通过管理员验证；当前供给见[单应用合集](#单应用完整依赖合集安装)。
APK安装保留应用数据、rootfs及home；当前管理页APK、构建与smoke结果见[管理页面](#spatialstudio管理页面)。
应用展示display随APK生成，含简短描述、详情简介、独立版本与空说明；
在线/离线消费同一本地配置，本机包版本读取通过。空使用说明不渲染标题或正文，头显目视与Release未验。

Gradle与服务器使用同一版本列表；当前配方、入口和冻结成员见
[当前供给](appcenter-direct-links-validation-20261004.md#当前供给)。
imv签名安装样本的目录准确字节、成员hash及base/overlay核对通过，
主机检查、构建与设备结果分别记录在[安装与呈现证据](appcenter-direct-links-validation-20261004.md#安装与呈现证据)。

imv仅在鼠标分支使用`pow(1.04, -dy * 0.05)`，直接调用浮点缩放接口；键盘和公共Host输入
不改。补丁结构、git apply正反检查、真实AArch64、项目OpenPGP包/仓库签名均通过。
独立包89344字节，SHA-256 `9892c9917de5617fa107d6d1728952cdc4889b977e50ae0f4ed1ad4156fb96a2`。
实际设备imv-wayland与workspace构建ELF逐字节相同，ELF SHA-256
`c9dc28cc1e5e546d766423362f8d0ea588ba4c7164723f2eec6ea39fa92c1b3f`。
编译工具：GCC16.1.0、Meson1.12.0、Ninja1.13.2、wayland-protocols1.49-1；冻结运行依赖
由本机配置的验签快照提供，工具版本与补丁回执随包记录。

客户端安装/启动/卸载规则固定在APK，当前按应用ID和精确版本下载唯一完整依赖合集；
安装、缓存与来源切换证据见[单应用合集](#单应用完整依赖合集安装)。

通过现有RuntimeProbeService结构化argv打开雪山JPEG，当前4032×2268图像在1600×900
Surface有真实像素；截图SHA-256 `6962c8a84dcdc05814badcb0a8558d49084e4c6aa03557111f22754b081cffbc`。
PixelCopy只证明Android实际Surface内容，不证明头显最终合成、完整缩放范围或鼠标舒适度。
管理员确认imv当前鼠标缩放灵敏度0.05已解决突然放大过快的问题，当前版本通过验证；反控偶发单格无可见缩放为管理员接受的当前使用表现。
当前供给应用及其版本的确认范围见[应用验收表](appcenter-direct-links-validation-20261004.md#当前应用验收)。
本节自动构建、安装与像素证据保持各自实际范围；Release另行验收。

复现：

```bash
AppCenterServer/apps/imv/build.sh 5.0.1
# 发布时在本机配置选未使用的新release ID，保持同一版本列表与冻结输入：
python3 AppCenterServer/scripts/build-release.py
scripts/build-linux.sh --skip-bootstrap
scripts/install-linux.sh --configuration Debug
python3 AppCenterServer/scripts/device.py
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --app imv --mode cycle
scripts/launch-guest-app-linux.sh /usr/bin/imv <guest可读测试图片>
```

应用源/编译/sysroot/包在 `AppCenterServer/apps/imv/workspace/5.0.1/`，APK在标准Debug输出，
局域网配置与证书私钥只在项目忽略目录；目录/文件服务和已安装应用保留供使用。
Release未构建或安装，当前实验使用Debug。

## Chromium普通简介与独立红字提示

2026-10-14，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only。匹配wechat-center-20261014-r2签名供给及客户端清单1.0.32，最终Debug APK 842343657字节，SHA-256 `1ea8b843aead5054e28f1caf1651c55d63a457ee9409352b5124a0be27810d1a`；同签名覆盖安装并保留rootfs、home、账号和偏好，未重编或发布Linux应用合集。Chromium包153.0.8010.36-5及既有启动/审核状态保持。

普通description依[Chromium官方介绍](https://www.chromium.org/Home/)归纳为开源网页浏览器的用途和安全、快速、稳定的目标，不混入特供解码能力。按用户指定文案，在简介下方独立显示“特供版提升了解码能力，支持硬件解码”；中英文通过display.notice及客户端翻译同步。notice为有界可选文本，配方生成、APK解析、精确desktop/包身份合并及本地翻译完整传递，空值不显示；本地无关入口不继承官方提示，离线已安装入口保留本地文案。

详情使用与Slack社区客户端说明相同的StoreDetailNotice组件，字号14sp、颜色#925D60。最终Debug从正常应用中心工具分类进入Chromium详情，1760×1200的管理窗口PixelCopy确认普通简介与下方独立红字按序呈现；同一管理窗口进入Slack详情核对社区客户端红字样式保持。实际app_center_refresh输出确认Chromium的summary仍为网页浏览器，description与notice独立，全部20项包含19个下载入口及内置播放器。

31项配方测试、84项目录测试、99项app单测、模块边界及Debug构建通过；额外检查notice生成及256字符/类型边界，展示变化不改变软件包构建输入摘要。只复用管理窗口，未启动Chromium/Slack或执行播放、卸载、重置，不将展示更新作为新硬解/性能/GPU证据；本轮不安排Android Release。普通简介的资料访问2026-10-14，红字能力依据既有[特供版硬解验证](#chromium特供版商城供给与硬解完成)。

本轮截图、目录结果、构建/安装日志只留在忽略的tmp/chromium-store-notice，设备cache副本已精确清理，管理页返回全部。PixelCopy证明实际Android窗口像素，头显最终合成仍由用户体验确认。

## 应用中心搜索单行与播放器文案

2026-10-14，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only。本机签名供给libreoffice-startup-20261014-r1匹配客户端清单1.0.30，使用冻结guest-base构建Debug；最终APK 839507384字节，SHA-256 `d59988effa0621cf7fac55893039737d6cf198cc2714ef4cdd48d4c70426d9b4`，按该固定副本同签名覆盖安装，未卸载、清除数据或切换服务来源。目录仍为18个下载入口及内置播放器，共19项全部，自装程序仍独立归其他应用。

SearchField的输入区域已为单行，原占位Text没有行数约束，170dp侧栏内显示“搜索应用”时发生换行。现设置maxLines=1、softWrap=false及Ellipsis，侧栏扩为210dp以完整呈现中文占位文字；内容列表保留两列及滚动条。最终Debug正常入口的1760×1200管理窗口PixelCopy画面确认“搜索应用”完整显示在一行，播放器卡片仍可见，没有触发Linux应用窗口。

按用户指定用途修订播放器卡片简介为“SpatialStudio 默认播放工具”，详细介绍为“SpatialStudio 默认的视频播放工具，用于浏览和播放本地视频。”配方display、中英文翻译及内置入口的离线回退共用该用途描述；不再展示硬件解码措辞，播放器实现、版本1.0.0与unverified审核状态保持。设备app_center_refresh核对实际文本，正常卡片点击进入详情后的PixelCopy画面确认新简介和详细介绍可见；未执行播放、卸载或重置。

访问2026-10-14的[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)声明PICO OS6.1语料，[SearchField组件](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_searchfield.md)明确placeholder与textStyle独立配置；冻结SDK6.0.0的Maven类签名及BasicTextField调用确认输入区域本来使用singleLine。官方说明及字节码不能代替设备画面，上述单行占位文字由最终Debug截图证明。

Debug构建及模块边界检查通过，复用一个管理窗口取证，未重跑Linux应用或共享GPU矩阵。截图与目录结果留在忽略的tmp/appcenter-search-single-line，本轮设备cache副本已清理；本轮不安排Android Release，头显最终合成仍由用户体验确认。

## 应用中心全部列表滚动条与播放器SVG图标

2026-10-14，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only，客户端清单1.0.29及既有签名testing供给，最终Debug同签名覆盖安装，未卸载或清除数据。APK 839005240字节，SHA-256 `29a7830a10cef76872295cdb83ec75d6003a9917a2cd1c74387b796be5bc542a`；播放器版本仍为1.0.0，应用审核保持unverified。

原“全部”筛选只接受DOWNLOAD来源，内置播放器虽已注册并归影音，仍因BUILTIN来源被排除。现由APK的builtinApps显式登记内置商店入口，StoreLibrary汇总所有官方可下载入口及这些内置应用；终端继续归开发且不进入全部，自装程序只归其他应用，内置来源和安装方式保持独立。

最终Debug目录实测：18个官方可下载入口及1个内置播放器，共19项全部；未安装Remmina仍有安装卡片，已安装项保持打开动作；本机vim.desktop只归其他应用，两集合不重叠，终端不进入全部。正常管理页点击应用中心后，PixelCopy实际窗口画面可见播放器卡片及新图标。

播放器图标由项目原创SVG绘制，使用蓝绿色底、白色播放键及两层窗口轮廓，没有生图、渐变、光效或纹理。管理员审核预览并明确通过后才替换；源文件位于SpatialStudio/app/src/main/assets/store-icons/spatialstudio-player.svg，经项目Arch构建域rsvg-convert导出512×512 PNG，源与输出摘要写入sources.json。真机图标审计确认固定资源store_spatialstudio_player、512×512且实际有494种像素，卡片及详情实际截图与审核图案一致。

应用列表、分类栏和详情右侧使用随滚动显示的滑块，停止900ms后以180ms淡出；内容不超出视口时不绘制。滑块按当前位置及可见比例计算，绘制不接管触摸输入。一次列表滚动截图可见滑块及位移，静止截图同一右缘892个采样像素全部透明；分类栏滚动可见滑块和其他应用条目；Firefox详情正常入口滚动可见右侧滑块和此前视口外的底部操作，无卸载或重置操作。

目录84项和app99项单测、模块边界及Debug构建通过。设备操作仅复用一个管理窗口，未启动Linux测试应用。Debug的management_capture、management_tap和management_swipe仅接受ADB shell，取已绑定管理Activity并校验存活及坐标，PixelCopy只证明该Android窗口实际像素，不代表头显最终合成或实体手感；本轮不安排Android Release。复现入口为scripts/adb-linux.sh的content call，须先截图确认管理页坐标再执行点击/滑动；不得把管理页像素坐标当PICO全局射线坐标。

截图、目录结果及构建/安装日志只存于忽略的tmp/appcenter-all-scrollbar，设备本轮cache副本已清理。界面回到应用中心全部；应用账号、rootfs与Linux home保留。头显最终颜色、清晰度及实体滚动体验交由用户确认，不扩大播放器功能审核或GPU Gate。

## SpatialStudio管理页面

2026-10-06，PICO Swan / OS6.2.0 / Android16 / targetSdk36 / arm64-only，Debug同签名覆盖安装，
应用数据、rootfs和Linux home保留。APK836054152字节，SHA-256
`9ebf2a8bd8acfbcc293502a9f076ab1e2b1ca405d1b44ba96dfb3801dbe56268`，设备安装副本一致。

主窗口由ManagementPage呈现SpatialStudio标题和五标签，顶部为透明黑色加粗文字，
以细下划线标明选中；AppCenter仅处理应用列表。左侧搜索及应用分类；
分类为透明圆角图标条目，选中浅底深色；全部仅列官方可下载应用，内置终端归开发，本机未收录入口独立归其他应用。
应用列表顶部不展示目录服务状态文案。卡片采用半透明中性底色；操作按钮为浅色圆角，保留SDK交互和禁用处理。
详情左侧独立圆形返回，右侧顶行图标、名称/简短描述/分类与主操作；正文按简介、
非空说明、含版本的详细信息和卸载排列。简介由本地配置生成，引用仅作编辑依据。
安装/卸载均单次点击自动准备并提交实际libalpm计划；没有二次确认或计划弹窗，包锁、保护包和运行窗口检查保持。
详情按desktopId更新安装状态，卸载完成后仍停留原页；离线说明快照不保留失效操作资格。
事件提示在底部单行覆盖，不参与页面高度；启动结果3.5秒、包事务终态4.5秒自动隐藏，
取消/恢复必要操作保持可达。计时不取消实际任务。窗口显示/关闭/强退及强退确认操作间距为12dp。

窗口关闭沿用正常关闭意图，强退仍需确认。“显示窗口”经StoreController和window-host，
使用原容器名称/非空tag调用openWindowContainer；Linux使用当前尺寸/父关系/generation，
媒体保留原始打开参数，参数私有复制并在关闭时释放。未知或关闭中窗口拒绝，
请求失败使用底部自动收起反馈，不释放正在启动的入口占用；迟到启动结果不覆盖新反馈。
显式失败恢复沿用generation隔离。返回true只表示请求已发出，不能冒称头显实际可见。
[官方打开窗口说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_打开或关闭-windowcontainer.md)
支持同名称及非空tag复用窗口并调回前台；资料访问2026-10-06，语料OS6.1，冻结SDK6.0.0。

89项app单测及Debug构建通过；事务覆盖自动下载与提交、
重复请求互斥、准备/下载期间取消、释放失败保留计划、未知提交恢复及迟到回调隔离。
最终Debug16.4秒基础smoke八项通过，无清数据，rootfs READY 20260815，APK安装副本hash一致。
实际StoreController的imv离线卸载一次请求Completed，恢复服务后一次安装请求直接Completed，
其它应用/内置终端、入口版本和实际图标保留；此循环验证缓存安装，未重新验证完整下载流量。

空间调回面前未通过：用户确认只有最小化窗口能恢复，恢复仍位于原位置；已打开且位于
视野外的窗口没有回到面前。系统导航栏“问题反馈”窗口对照已由用户完成，系统日志显示
`reason moveTaskToFront findTaskToMoveToFront`，Dock为调用者，视野外时
`RecalcTransform=true`、`NormalContainerRecenterNeeded=true`。同设备对本应用窗口的
公开任务调前请求已进入位置判断，但视野外仍为`RecalcTransform=false`，保留坐标。
这证明Android焦点或进入位置判断不等于实际调回视野；不能将该项标为完成。
当前产品每次显示均请求原tag复用；要实现导航栏效果仍须明确PICO对普通应用的Shared Space
重新定位接口。没有保留临时任务调前入口、权限或系统反编译文件。

[Android任务调前接口](https://developer.android.com/reference/android/app/ActivityManager#moveTaskToFront(int,%20int))
要求普通`REORDER_TASKS`权限，其声明只保证任务前台，不声明PICO空间位置。
当前官方WindowContainer打开/恢复文档及SDK6.0.0接口未提供与系统Dock等价的Shared Space
重新定位调用；资料访问2026-10-06，当前更新说明为6.1.9，此结论不代表未来SDK或设备接口不可支持。
未证明：头显页面/按钮布局与底部提示时序、媒体窗口显示专项及Release。
完整GPU/窗口矩阵未在本轮重跑，popup限制归P6-011。Release未构建或安装，当前实验使用Debug；静态smoke不证明头显空间位置或页面点击体验。

窗口管理与下载更新统一标题24sp、占位正文16sp；
下载更新显示“待解锁”。设置左右两栏，左侧按常规/文件/关于显示分组与功能项，
右侧显示选中内容，选择可保留到Activity重建；文字大小大150%/中125%/小100%纵向各一行，
默认中，已保存值保留，重启按钮独立。文件访问读取系统授权状态，按行说明设备位置与Linux路径；
版本分别显示主程序和应用中心配置。首次无rootfs时首页可准备环境，已有环境无设置重装入口。

Debug客户端1.0.0，发布目录`note-firefox-20261006`，入口规则包2.0.2-1。
构建选择和本机配置在项目忽略目录。
官方及内置入口的summary/description/usage来自APK生成字段；空使用说明不渲染章节。
全部列表顺序/分类与终端开发的11入口基线保持。完整矩阵当前失败范围见本节。
这些证据不证明头显页面布局、物理按钮可达、底部自动隐藏视觉时序或实际保存流程；
头显逐页操作和Release仍交用户验收。

复现：按[Debug构建与安装](appcenter-direct-links-validation-20261004.md#复现与清理)生成
Debug并安装；运行`python3 scripts/appcenter_device_gate.py --app imv --mode cycle`核对直接卸载
与缓存重装。打开SpatialStudio检查顶部和详情，卸载后核对停留原页/安装按钮、底部提示不挤布局
及完成后自动隐藏；设置和窗口关闭用实体输入验收。编辑app.json的display后重编客户端可修改文案。

官方资料（2026-10-06，索引OS6.1，项目SDK BOM6.0.0、设备OS6.2）：
[Spatial UI概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_spatial-ui-概览.md)、
[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)。
本实现沿用DefaultWindowContainer与PicoTheme/Button/Text，通过ButtonDefaults.buttonColors
调整操作按钮，没有新增SDK窗口或生命周期调用；资料不代替当前固件头显布局验收。

## Firefox 供给与验收

2026-10-06，Firefox 157.0-1已部署到本地HTTPS应用中心并由管理员确认可用、百度访问成功，
客户端validation=verified，P6.3-011完成。审核适用于该版本及以下有效启动配置，
自动功能矩阵、GPU/安全/性能与Android Release分别记录。

|项目|值|
|---|---|
|来源|[Arch Linux ARM官方包](https://archlinuxarm.org/packages/aarch64/firefox)，aarch64、MPL-2.0，官方OpenPGP签名通过|
|标准包|71804732字节，SHA-256 `3087f45d5bd9dbc5df31c242ce79e03cb7cad7d84177b440a5ca92c107dec126`|
|安装体积|PKGINFO 291730943字节（约278MiB），设备实际占用未测|
|部署|note-firefox-20261006，runtime arch-arm-20260815-overlay-v1，profile firefox-wayland-v1|
|依赖集合|326包，新增Firefox/mailcap 2.1.54-3，共享入口包2.0.2-1；应用/运行库版本保持冻结|
|窗口链|复用Guest Wayland及现有窗口/输入/生命周期消费者，无新增Host呈现路径|

本地结构化启动argv：

```text
/usr/bin/env MOZ_SHM_NO_SEALS=1 MOZ_DISABLE_CONTENT_SANDBOX=1 /usr/bin/firefox
```

配置限定于Firefox，保留上游二进制及RDD/Utility默认沙箱；内容沙箱与sealing限制保持。当前PRoot信号根因修复、Utility默认音频验证与真实网页边界见[HTML5提示诊断](#firefox-哔哩哔哩-html5-提示诊断)，不能将本地样本通过扩大为内容沙箱全部兼容。
上游[SharedMemoryPlatform_posix.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/main/ipc/glue/SharedMemoryPlatform_posix.cpp)
提供变量影响sealing的代码依据；main源码只作机制参考，157.0精确源码对应未核实。
统一launcher提供Wayland、独立D-Bus及受管GPU环境；GPU变量存在不证明浏览器实际GPU加速。

|证据项|结果与范围|
|---|---|
|主机|供给/服务48项、app/catalog/package-manager 291项检查，Debug构建及模块边界通过|
|安装|实际StoreController签名事务新增2包、升级1包、移除0包，版本/入口匹配，其它已装应用保留|
|服务|独立HTTPS发送72102105字节，目录安装请求增加1|
|图标/描述|512×512实际绘制、11942种像素值，简介与生成字段一致|
|适配Debug|基础smoke21.5秒，rootfs/overlay READY 20260815，无签名冲突或数据清除|
|网页|用户使用临时独立profile确认百度可访问；实际Android Surface含中文正文与图片|
|收录客户端|verified及上述argv已打包并同签名覆盖安装；当前默认profile媒体验证见上方HTML5根因诊断，审核范围与GPU/安全/Release分别判断|
|渲染|捕获到L0帧；成功网页实际GPU路径、WebGL及硬解未核实|
|窗口|共享frame/圆角静态消费者检查通过；完整四角、resize和头显光学矩阵未运行|

网页Surface为1515×1151，SHA-256
`7f66063348b288e951d6e467f88aa7c9f5502edd7c9478acc27868f06b3c99f9`。
像素与日志保留项目忽略目录。默认profile和用户文档保留；临时测试profile已在无进程使用时清理。
管理员确认是当前版本可用性来源，媒体、保存、完整输入/自动矩阵及长稳没有独立通过证据。

构建、服务、安装与可选Debug复现命令见[应用中心验证](appcenter-direct-links-validation-20261004.md#复现与清理)
及[本地操作](../../AppCenterServer/docs/local-testing.md)。应用实验按用户指定范围执行。
Android Release未安装或运行，当前实验使用Debug。

## QQ Linux 安装验证

2026-10-14，目标PICO Swan B3110、Android 16/API 36、PICO OS 6.2.0、Arch ARM rootfs 20260815，使用Debug客户端1.0.28与本地testing签名发布`qq-nosandbox-20261013-r2`。QQ为Guest Linux应用，应用中心归社交；当前安装`linuxqq 5:3.2.34_53644-3`，入口`qq-wayland-unsandboxed-v4`，审核仍为unverified，等待管理员确认当前版本的登录后使用。

### 来源、供给与安装

[AUR linuxqq固定配方](https://raw.githubusercontent.com/archlinux/aur/986e89bfd4e1b1f969c1f0097696c5657e1b00e9/PKGBUILD)封装[腾讯ARM64 Debian二进制](https://qqdl.gtimg.cn/qqfile/QQNT/9.9.36/beta/9ee04bef/linuxqq_3.2.34-53644_arm64.deb)，厂商版本3.2.34-53644、渠道vendor-beta；不修改或编译QQ源码。厂商Deb为207538924字节，SHA-256为`181b895cb573548e396e54bb0548cca92ffdc1b1a4b018fa4551bb062385fdca`，SHA-512与所选AUR锁值一致，未取得腾讯独立签名。主程序`/opt/QQ/qq`为AArch64 ELF，SHA-256为`082bbf35eba9d6d348ed83b042c3bcefca2e9a772495b88fead57ef58a941da6`；许可证为LicenseRef-QQ。

[应用配方](../../AppCenterServer/apps/linuxqq/app.json)、[版本锁](../../AppCenterServer/apps/linuxqq/versions/3.2.34-53644-3.json)与[客户端选择](../../AppCenterServer/apps/client-versions/1.0.28.json)固定程序、依赖和入口。标准包`linuxqq 5:3.2.34_53644-3`为214382720字节，SHA-256为`671924556db4444063c021435de558e6d111935f6317a064fc959c0d275c7536`；项目OpenPGP签名，四个额外Arch依赖`gjs`、`js140`、`libdicom`、`openslide`均使用锁定hash及Arch官方包签名。标准包保留厂商payload、内置库和qq.desktop，添加pacman元信息，不执行Deb维护钩子。

签名发布包含372个固定包、18个应用入口和16个单应用完整依赖合集；`verify-bundles.py`逐项核对公开合集、签名目录、统一仓库数据库与成员后返回`ok`。Debug客户端同签名覆盖安装未清除应用数据，应用中心刷新显示`clientVersion=1.0.28`、`catalogAvailable=true`；QQ签名更新事务返回`Completed`，之后客户端识别本地安装版本为`5:3.2.34_53644-3`。

### 沙箱降级与启动复验

原始保护的`qq-wayland-v2`在Debug客户端1.0.25下两次从应用中心启动均于约0.75秒和0.59秒退出，未创建QQ窗口；会话输出包含`FATAL:sandbox/linux/suid/client/setuid_sandbox_host.cc:166`，要求`/opt/QQ/chrome-sandbox`由真实root持有且权限4755。目标文件实际属于Android应用UID、权限0755，当前普通UID及已验证的PRoot环境没有可用user/PID namespace；改文件模式或fake-root无法建立真实隔离。[Chromium SUID沙箱说明](https://chromium.googlesource.com/chromium/src/+/e93cf0b8/docs/linux_suid_sandbox_development.md)要求root所有权及4755，[Electron沙箱说明](https://www.electronjs.org/docs/latest/tutorial/sandbox/)说明`--no-sandbox`关闭内部进程沙箱。

用户明确接受仅QQ恢复早期无沙箱方案。中间验证确认只加入`--no-sandbox`已消除SUID致命错误，但当时共享`--use-angle=gles`入口报`EGL_NOT_INITIALIZED`且未产生窗口；同一Debug设备上的QQ专用参数对照一次性采用早期组合`--no-sandbox`、`--disable-gpu-sandbox`、`--use-angle=opengles`、`--ignore-gpu-blocklist`后创建640×575窗口并显示登录界面。由于这组图形参数作为组合测试，没有把单个参数认定为唯一原因；共享启动层仍补齐Wayland、ANGLE和禁用Vulkan参数，不对其它应用关闭沙箱或忽略GPU黑名单。

最终版本`qq-wayland-unsandboxed-v4`由应用中心正常入口启动，QQ主进程实收上述四个专用参数和共享Wayland/ANGLE参数；进程持续运行，640×575 Surface有效，PixelCopy在加载后显示完整QQ扫码登录界面。`Command:TimedOut`是启动命令三秒等待到期且程序继续运行，不代表退出；窗口、进程和像素共同证明原来的秒退故障在当前配置下已解决。Android宿主UID/SELinux隔离保留，但QQ内部沙箱已关闭，不将其记为安全隔离已通过。

当前只验证安装更新、正常入口、进程存活及登录窗口实际像素；未采集账号、聊天或文件内容。登录后聊天、文件、音视频、真实GPU加速与性能、长稳、完整窗口矩阵及头显最终合成仍需各自证据，审核保持unverified；Android Release不在本轮范围。包状态可在高级终端用`pacman -Q linuxqq`与`pacman -Qk linuxqq`复核。

## 测试集上传验证

2026-10-06，PICO Swan / Android16 API36 / OS6.2.0，固件incremental
`20260929123621`；使用设备已有Debug APK，SHA-256
`8b4ee79cf56f47a5488b73fd3c520bfdc498a62e56a7f1bb4842128042748a3c`，
versionName 1.0、versionCode 1、targetSdk 36。本轮只修改主机测试集工具，不构建或安装APK。

具体问题是三种复制模式是否符合数据边界：`all`只删除目标测试集，`diff`只补相对路径
缺少的名称且保留同名及目标独有文件，指定路径只替换该子树。以实际文件存在性和内容
断言为停止线；不启动测试应用，也不扩张为窗口、GPU或性能Gate。
实现依据为[Android ADB官方说明](https://developer.android.com/tools/adb#shellcommands)
的shell参数引用规则和[Python tarfile官方说明](https://docs.python.org/3.11/library/tarfile.html)
的归档类型。源只接受普通文件和目录，执行前检查目标父目录，避免跟随符号链接。

主机Python 3.11.5 / Bash 5.3.9 / GNU tar 1.35，12项复制与初始化回归、18项本机配置检查通过。
覆盖旧文件删除、同名文件保留、目标独有文件保留、指定文件/目录替换、中文/空格及shell
特殊字符、隐藏文件、空目录、源路径越界/符号链接、目标父目录符号链接、未初始化拒绝，
以及下载SHA失败返回非零和临时文件清理。归档仅为本次传输的临时载体，不作为Git供给输入。

Debug通过统一ADB和`run-as`在app-private Linux home的独立临时测试目录运行生产复制逻辑：
整体复制后写入目标同名修改和独有文件，补缺确认修改保留并新增缺少文件，指定目录替换
确认该目录的独有文件删除而其它目录保留，再整体替换确认旧树清除。中文/空格、隐藏文件
和空目录通过。临时测试树、传输归档和脚本均清理；未卸载、未清APK数据/rootfs/Linux home。

实际`device diff`补充23个缺少的文件，`local diff`补充55个；已存在文件按名称保留。
本地模拟器移除仓库测试目录的直接PRoot绑定，使用持久home副本；客体`exec`确认UTF-8文本
及默认MP4存在；独立临时夹具在客体改写后，模拟器home内容改变而本地源不变，夹具已清理。
设备内默认文本/MP4存在性也通过。这里只证明文件复制和可访问性，不声明对应应用出窗或媒体播放通过。

初始化的真实网络核验：三张图片及155471534字节的4K源由初始化脚本下载并校验通过，
默认14423025字节MP4独立直连下载及校验通过。629402840字节WebM直连开始下载且有实际数据，
约180KB/s时停止重复下载；本轮没有重新完整下载这个文件。原有完整WebM以及其它五个
远程素材均按当前`.remote-files`的大小/SHA-256核对通过。迁移保留本地额外生成素材，
Git归档供给及可编辑源的独立中间目录已删除；用户之后运行初始化仍按脚本删除本地生成目录。
未证明：新机器全量初始化的一次性网络完成时长和低速网络恢复体验；复制功能验收不依赖
再次下载相同的完整素材。下载器不设置大文件总时限，连续60秒低于1024字节/秒时失败重试。

复验命令（初始化删除本地生成目录，all删除所选目标旧测试集，按需选择）：

```bash
python3 scripts/test_push_test_cases.py
python3 scripts/test_project_config.py
./scripts/init-test-cases.sh
./scripts/push-test-case-linux.sh device diff
./scripts/push-test-case-linux.sh local diff
./scripts/push-test-case-linux.sh device text/utf8-sample.txt
./scripts/push-test-case-linux.sh local images
./scripts/local-emulator-linux.sh exec /bin/sh -c 'test -f /home/spatialdesktop/SpatialStudioTestCases/text/utf8-sample.txt'
```

Android Release未安装或运行；`run-as`上传只支持Debug，Release不开放同一ADB私有目录写入。
正式keystore构建、换签安装及静态smoke命令见
[Release用户验证](appcenter-direct-links-validation-20261004.md#release-用户验证)；
换签会清app数据/rootfs/home，需重新准备环境。静态smoke仅断言无probe receiver及非DEBUGGABLE，
不验证上传、文件打开、窗口、像素或头显目视体验。

## Moonlight 启动闪屏与硬解诊断

### 当前设备启动与缩放日志

升级前2026-10-08的moonlight-qt6.1.0-7日志记录刚打开约2～3秒及拖动缩放闪屏，固件build为20260929123621。以下UTC区间保留公共同步缺陷的直接证据；当前版本与原故障复验结果见[弹窗根因及验证](#moonlight-手动添加计算机弹窗闪屏)。

| 范围 | 直接证据 | 判断边界 |
|---|---|---|
| 04:24:16.820～04:24:21.208的前次窗口 | Surface始终1608×791；258次L1 fence检查，46次未就绪并保留上一帧 | 启动时确有同步超时；没有反复重建Surface的证据 |
| 当前窗口04:27:08.353起的前三秒 | 137次呈现，42次fence未就绪均保留上一帧 | 没有逐帧闪白像素与fence的对应关系 |
| 04:27:28.843～04:27:31.600缩放段 | 127次呈现、116个新dma-buf；13次fence未就绪，7次保留上一帧、6次仍上传新纹理 | 同步缺口已落实到代码和执行路径；白帧因果尚未实验证明 |
| 当前窗口稳定截图 | Surface1768×1064，硬解警告、灰色背景与控件完整可见 | 单张截图不覆盖启动或缩放瞬态 |

升级前共享实现的具体缺口位于`native/crates/host-renderer/src/tree.rs`的L1导入：上一张完整纹理必须与新buffer尺寸一致，否则被过滤；fence等待5ms未就绪且没有匹配纹理时仍继续上传。缩放段在04:27:29.101、29.180、30.525、30.906、31.183、31.413出现这条路径，紧随其后的呈现均为`l1_allocations=1`，单帧耗时约24～38ms。`linear.rs`的`sync_start/sync_end`还忽略同步调用结果，现有日志不能判断这些调用是否成功。不能因为随后调用CPU缓存同步就认定GPU已完成；[Linux 6.6官方dma-buf契约](https://kernel.org/doc/html/v6.6/driver-api/dma-buf.html)明确区分缓存一致性与设备完成同步，调用者仍须等待buffer可读。本轮联网核对日期为2026-10-08。

当前共享L1已修正首帧/新尺寸同步、缓存同步错误和纹理历史合同，具体实施与动态证据见[弹窗诊断](#moonlight-手动添加计算机弹窗闪屏)。升级前六次未就绪上传证明该合同缺口存在；这些公共修复单独不能消除源附件残留，当前A840清屏分支修复后的原弹窗已复验通过。

升级前应用启动输出包含VAAPI初始化失败、VDPAU不支持Wayland、缺少Vulkan视频解码扩展及H.264最终选择yuv420p；这是硬解能力自检失败。[Moonlight 6.1.0自检实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/systemproperties.cpp)在隐藏SDL测试窗口检查解码器后销毁它，[主界面实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/main.qml)依据结果打开警告。日志中的多次渲染器初始化不能等同实际串流或Qt主窗反复换renderer；缩放时也会闪屏，不能将缺硬解认定为闪白根因。`guest_cmd_launch`的pending/TimedOut仅表示停止等待命令退出，窗口已正常映射；前次退出码0，未见该次Moonlight崩溃证据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：不以硬解缺失解释主界面闪白 | 缩放也触发；Surface未反复销毁 |
| PRoot | 待查：仅有真实同步调用差异时再修 | 本轮未取得PRoot误传证据 |
| Linux公共环境 | 不改：保持当前签名依赖和GPU配置 | 自检错误不能证明公共包缺失 |
| 共享平台 | 修复：新尺寸就绪与纹理保留合同 | 公共同步缺陷及最终模块回归分别有证据 |
| 应用自身 | 不改：保持正常材质 | 当前源帧根因在芯片清屏分支，原弹窗已复验 |

本轮证据在本机`tmp/spatial-device-debug/`，不入库。复核入口为`scripts/device_debug.py windows`、按实时windowId执行`capture`及`collect`；用上述UTC区间筛选events.jsonl与events-native.jsonl，并对照session-output.log。本节保留升级前日志证据，当前同步返回值与弹窗像素证据见下述诊断；启动/缩放与头显逐帧对应、Release仍未证明。

### 当前设备硬解能力与接入条件

2026-10-08按管理员要求分析硬解可行性。本轮只读取设备`dumpsys media.player`、复用前述启动输出与既有宿主媒体证据，并核对官方源码；不启动播放、不开关窗口、不重启会话、不安装APK，完整矩阵零次。设备仍为Swan/Android16、固件build `20260929123621`，Moonlight Linux包 `6.1.0-7`。结论为：宿主具备硬解能力与已有实际使用基线，当前Linux入口缺少调用宿主硬解的后端；不能将Linux警告解释为整台设备没有硬件解码器。

| 格式 | 当前固件实际登记的非secure解码器 | 声明范围 | 实际验证边界 |
|---|---|---|---|
| H.264/AVC | `c2.qti.avc.decoder`及`.low_latency`变体 | vendor=1、software-only=0、hw-accelerated=1；Baseline/Main/High | 既有宿主AVC与1080p60解码基线保持；本轮未新解码 |
| H.265/HEVC | `c2.qti.hevc.decoder`及`.low_latency`变体 | 同上；Main/Main10及HDR profile | 既有宿主HEVC播放基线保持；Moonlight/HDR串流未验 |
| AV1 | `c2.qti.av1.decoder`及`.low_latency`变体 | 同上；Main8/Main10及HDR profile | 本轮仅枚举；实际解码及串流未验 |

三类解码器均声明Surface输出，能力点包含1920×1080且高于60fps；因此1080p60的AVC/HEVC宿主接入具有依据。但能力点、厂商hardware属性及max-concurrent-instances均不等同实际帧率、并发保障或头显时延，不能直接承诺4K/高刷/HDR。已有实际宿主范围见[媒体与性能](#媒体与性能)，当前Debug libmpv与旧framework成绩仍分别维护。[Android MediaCodecInfo](https://developer.android.com/reference/android/media/MediaCodecInfo)也说明hardware属性由厂商提供；具体可用性仍须真实码流、实际codec与输出帧证明。

低延迟变体的能力记录含`feature-low-latency=0`，此处不是运行时开关或“不支持”：[Android16能力解析](https://github.com/aosp-mirror/platform_frameworks_base/blob/android-16.0.0_r1/media/java/android/media/MediaCodecInfo.java)将存在的feature登记为supported，值大于0才登记required。[KEY_LOW_LATENCY](https://developer.android.com/reference/android/media/MediaFormat#KEY_LOW_LATENCY)是独立的解码配置请求；该请求能否生效及实际时延须配置返回值和码流验证，不能只按变体名称或能力字段验收。

关于“警告前尝试硬解是否造成闪屏”：[Moonlight6.1.0的getDecoderInfo](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/session.cpp)会依次测试HEVC Main10、AV1 Main10、普通HEVC及H.264，并可能尝试软件HDR渲染；[自检入口](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/backend/systemproperties.cpp)在Wayland专用线程里创建隐藏SDL窗口并等待测试完成，[主界面](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/main.qml)随后根据结果显示警告。[FFmpegVideoDecoder](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/video/ffmpeg.cpp)的test-only使用测试帧初始化并验证解码，不是远端串流。自检确实可能通过图形资源建立/销毁或GPU负载间接诱发呈现异常，但本轮没有取得自检区间与白帧的严格时序对应；警告尚未可见不表示自检仍在执行。升级前日志未成功调用Android解码器，缩放在自检完成后仍闪屏；当前桥自检已真实出帧并释放，持续频闪另由清屏分支修复及原弹窗复验证明，不能以获得硬解代替显示根因修复。

升级前Linux入口的VAAPI初始化失败，VDPAU不支持当前Wayland路径，Turnip未提供所需Vulkan视频解码扩展，最终选择yuv420p。Android的QTI codec通过MediaCodec/Codec2体系访问，并非安装普通Linux驱动或强制硬解选项就能获得；PRoot的路径映射/fake UID不创建该接口。Android NDK的[libmediandk](https://developer.android.com/ndk/guides/stable_apis#media)及[FFmpeg MediaCodec后端](https://github.com/FFmpeg/FFmpeg/blob/n8.0/libavcodec/mediacodecdec.c)证明Android原生路径存在，不证明Arch glibc程序可以直接加载Android Bionic库或已经打通本项目跨域接口。

| 路线 | 可行性判断 | 尚缺工作 |
|---|---|---|
| 保持现有Linux包，仅切选项/装依赖 | 当前证据不支持获得硬解 | 没有可用的宿主解码调用与帧输出契约 |
| 为Linux入口接入宿主硬解桥 | 有依据，属于新增平台能力 | 压缩码流IPC、codec适配、输出Surface/窗口身份、音画与关闭恢复 |

当前Linux应用通过独立`codec-bridge`接入通用MediaCodec后端，首版回传紧密YUV420而非RGBA，保留Guest GPU颜色转换与L1窗口呈现；此路线有CPU复制，是否满足帧率须实际连续输出验证。宿主Surface直接输出属于后续优化，`media-bridge`宿主播放器不冒充此协议。推荐最小目标为单路1080p60 SDR AVC/HEVC，验明实际QTI实例、连续输出、低延迟效果及空间缩放/重建后再扩张。串流协议、音频、输入、网络抖动和PICO最终呈现会影响端到端体验，不能以解码吞吐独自完成串流验收；不重启已闭死的Guest-owned L2路线。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：利用公开MediaCodec接口 | 当前固件登记三类QTI硬解，已有宿主基线 |
| PRoot | 不改：不以虚拟身份或路径模拟解码接口 | Guest缺后端，不是已证调用转译错误 |
| Linux公共环境 | 不改：不以安装通用驱动冒充宿主接入 | 现有VAAPI/Vulkan检测失败 |
| 共享平台 | 修复：共享MediaCodec协议与有界原生帧复制 | 正式APK输出真实AVC/HEVC帧 |
| 应用自身 | 修复：私有FFmpeg添加真实硬解后端 | 原程序不具备宿主跨域调用 |

本轮官方资料读取日期2026-10-08。PICO中文索引工具访问失败，采用中国大陆英文索引，语料声明OS6.1；[视频概览](https://developer-cn.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_video_video-overview.md)区分内置播放器与第三方Surface接入，不能证明当前OS6.2的码流性能，也不是现有Planar路径转ECS的决定。证据本地保存在`tmp/spatial-device-debug/`，不入库。当前共享桥与私有FFmpeg已通过正式Debug本机硬解及正常入口自检，硬解弹窗消失，保持unverified；AV1、Main10/HDR未开放，低延迟实际生效、Moonlight串流、高刷/共存、头显与Release仍未证明。管理员本轮已授权实施及必要验证，不重复无关完整矩阵。

### Guest 硬解实测与实施边界

2026-10-08，升级前Guest为FFmpeg n9.0.2/libavcodec63.1.102；固定H.264码流实测VAAPI无法创建设备、VDPAU无法打开X11 display、V4L2 M2M报Permission denied，Guest未见video或DRI节点。Vulkan缺少VK_KHR_video_decode_queue，命令exit0来自软件回退；系统FFmpeg未含可用MediaCodec后端。当前固件及运行架构不能向这些后端提供真实接口，停止该范围的兼容尝试，不以安装库、fake UID或放宽保护代替能力。

宿主公开MediaCodec在同一APK真实UID下已输出AVC/HEVC实际测试帧，证明受控跨域接入可行。AV1的Moonlight测试帧在已检查配置下未出帧，不能据枚举宣称可用，也不能据此否定所有AV1码流；AV1和Main10/HDR不纳入当前产品支持范围。不另建Android版应用、直接Surface呈现或替代运行架构，本轮只完成已授权的8bit AVC/HEVC共享协议与正常入口复验。

### Moonlight 硬解桥实施与验证

2026-10-08按更新故障流程复核范围：宿主公开接口有真实硬解输出，Guest缺少跨域调用是具体机制，共享桥属于管理员明确授权且实机可行的本轮目标；不改固件、权限、PRoot隔离或窗口架构。闪白只保留证据和待定位状态，本轮执行一次无窗口协议/性能检查及一次正常入口开闭，最大一个测试窗口，完整矩阵零次；达到本机硬解与弹窗证据后停止。

最终Debug客户端清单1.0.12，Moonlight标准包6.1.0-9，私有FFmpeg9.0.2/libavcodec63。APK SHA-256为575b169837eefc00420522f54ef4463a1cc34dcd5fa149cbfea5b0de10329067；同Debug签名覆盖安装，dataReset=false，未清应用数据、rootfs或Linux home。正常PackageService签名update为Completed、reindexFailed=false，实际安装版本6.1.0-9，既有已装入口及内置终端保留。目录签名、客户端身份及12合集/14入口统一数据库契约通过；本地开发USB转发仅改变配置端口，不改变TLS、签名或权限。

[codec-bridge模块](../../SpatialStudio/codec-bridge/AGENTS.md)及[协议v1](../../SpatialStudio/codec-bridge/PROTOCOL.md)由启动器注入端点与真实UID；Host只选非secure硬件AVC/HEVC，双方校验peer UID，尺寸、长度、等待与双连接预算有界，断开、异常或会话停止释放codec。宿主Image由NDK函数按真实crop、rowStride、pixelStride和buffer边界收拢为I420，Guest复制进AVFrame，明确为cpu_yuv_copy；保留单PRoot、既有Guest GPU颜色转换与L1呈现，不宣称零拷贝。

[FFmpeg源码补丁与构建](../../AppCenterServer/apps/moonlight/patches/README.md)固定来源/hash及工具链，附加库仅安装到usr/lib/spatialstudio-codec，本包ELF通过RUNPATH使用，不替换系统FFmpeg。Moonlight原程序、测试帧、自检和警告条件保留；原FFmpeg缺少Android公开接口的跨域消费者，PRoot不应虚构此接口。诊断工具匹配该私有库的源码、头文件和ABI，不将私有LD_LIBRARY_PATH注入其它系统应用。

| 正式Debug检查 | 实际结果 | 证明边界 |
|---|---|---|
| AVC/HEVC测试帧 | 各输出1280×720 I420共1382400字节，与软件参考逐字节一致 | 真实解码与plane收拢正确，不等同网络串流 |
| 1080p60素材，各120帧 | AVC 838.97ms、143.03fps；HEVC 826.57ms、145.18fps | 单次无窗口吞吐，不能承诺端到端60fps或头显延迟 |
| flush、EOS、close | AVC/HEVC均在flush后出帧，PTS12345/23456正确，正常释放 | 当前协议基本生命周期通过 |
| 不支持codec、10bit、越界尺寸、超长packet | 四项返回负状态并关闭 | 已检查的拒绝条件通过，非完整安全矩阵 |
| 正常应用中心入口 | Moonlight选择hevc_spatial，实际c2.qti.hevc.decoder.low_latency输出1帧后释放 | 原应用自检通过，非单纯枚举 |
| 实际Surface | 1608×791，计算机列表完整，无硬解缺失弹窗 | 自检完成后的PixelCopy，不覆盖全部启动瞬态 |
| 管理员目视 | 本次启动没有闪屏 | 一次启动改善；拖动缩放、重复启动及闪白因果未证 |

日志关键证据为07:18:33.045Z的guest_codec_open（hardware=true、HEVC、1280×720），07:18:33.165Z的guest_codec_close（frames=1、peer_closed）；session output记录Spatial MediaCodec hardware decoder及Chose SdlRenderer for codec hevc_spatial。原AV1/Main10尝试和VAAPI失败日志仍可能出现，随后8bit HEVC自检成功；不能将前面的不支持格式日志解释为全部硬解失败。[Moonlight6.1.0上游实现](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/streaming/video/ffmpeg.cpp)允许注册实际硬件FFmpeg decoder并以测试帧验证。本机证据保存在tmp/moonlight-codec-work及tmp/spatial-device-debug，不入Git。

AVC/HEVC本机硬解与缺失弹窗问题已解决；应用仍为unverified，管理员尚未配对，网络串流、音画同步、实际低延迟效果、高刷/共存、AV1、Main10/HDR未验证或未开放。当前Debug版本的清屏根因、窗口回归及原弹窗头显复验见[弹窗根因及验证](#moonlight-手动添加计算机弹窗闪屏)，不能将本机硬解通过继承为网络串流验收。

本轮自建Moonlight窗口、Guest临时协议/解码工具、码流与原始YUV、ART探针和候选临时库已精确清理；保留产品模块、签名包、最终Debug与脱敏结果。



### Moonlight 手动添加计算机弹窗闪屏

2026-10-09最终Debug客户端1.0.15、Moonlight6.1.0-9、Qt6.11.2、Guest Mesa26.2.2/GPU rev16，Host为Android16/PICO OS6.2、Spatial BOM6.0.0。APK SHA-256为1fcd9ef28f61e96785ab4c09f4dc4cc258b7c9d0f6c4f302b5f6b7b208e3f78d；同Debug签名覆盖安装，dataReset=false，未清应用数据、rootfs或Linux home。APK、GPU供给标记及实际加载库摘要一致；最终正常应用中心入口的添加计算机弹窗已打开并获得焦点，管理员确认“不再频闪”。该故障在当前版本及配置下复验通过，应用保持unverified，串流尚未配对。

根因的可观察机制位于Guest Turnip A840清屏分支：应用请求完整清屏后，实际附件仍保留旧底色，半透明模态遮罩继续混合形成反复变亮。[Moonlight6.1.0对话框](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/gui/NavigableDialog.qml)复用ApplicationWindow内容树；[Qt6.11.2 Material Dialog](https://github.com/qt/qtdeclarative/blob/v6.11.2/src/quickcontrols/material/Dialog.qml)使用模态遮罩，[暗主题遮罩](https://github.com/qt/qtdeclarative/blob/v6.11.2/src/quickcontrols/material/qquickmaterialstyle.cpp)为0x99fafafa。RGB48底色正常混合一次约为169，再次混合得到218、237；源FBO在提交Host前已出现清屏残留，完整写掩码、scissor关闭、GL错误为零。焦点保持且硬解自检已释放，持续频闪期间未重建解码器。GPU内部失效究竟涉及固件执行、缓存还是其它状态尚未唯一证明。

直接根因修复为[0007](../../upstream/patches/mesa/0007-a840-use-gpu-blit-clears.patch)：仅在已识别Adreno840芯片的GPUProps设置has_generic_clear=False，使用Turnip既有GMEM/sysmem GPU blit清屏。保持真实GPU、图形API及正常材质，不按应用名称配置。发布时重建Mesa制品、更新manifest摘要并提升GPU_PROVISION_REV；当前标记为gpu-rev-16-mesa-26.2.2-a840-gpu-blit-clears。补丁选择的机制与独立对照一致，但有限采样及一次头显复验不证明全部工作负载或长期稳定性。

| 检查 | 实际结果 | 证明边界 |
|---|---|---|
| 修复前原弹窗Surface | 1608×791内容完整，背景169、218、237交替 | 源像素异常，PixelCopy不代表头显最终合成 |
| generic clear默认路径 | rev14缩放前后94个源样本中32个异常，验证层错误0 | 零报错不等于颜色正确 |
| GPU blit独立对照 | 同版实际Turnip，缩放前后94/94正常，清屏后均48，正常关闭 | 已有GPU路径的因果干预，不代替产品默认验收 |
| rev16产品默认路径 | 缩放前后94/94源帧均169，清屏后均48，实际验证层错误0，正常关闭 | 映射验证层且安装回调；没有进程芯片覆盖或替代ICD |
| 最终完整quick回归 | 178.5秒、单轮开闭，全部脚本断言通过 | Vulkan/Turnip及OpenGL/Zink真实L1像素、方向、全屏、自然缩放、双顶层/parent/popup/subsurface、正常及强制关闭 |
| 正常Moonlight原弹窗 | 正常入口实际出窗，添加弹窗Surface完整，底色169，管理员确认不再频闪 | 当前版本原触发操作通过；未扩大为全部头显场景 |
| 当前本机硬解 | 03:01:09.617Z hardware=true，QTI HEVC解码；03:01:09.746Z输出1帧后正常释放，应用选择hevc_spatial | 真实本机自检，不是网络串流验收；AVC独立通过证据见下述链接 |

既有共享同步、完整纹理刷新及透明输出修复保留。[内核dma-buf合同](https://docs.kernel.org/driver-api/dma-buf.html)要求先等待GPU完成，再以START/END包围CPU访问；错误和超时不能当成就绪。同步失败时保留同尺寸last_good，没有有效旧图的新尺寸整帧延期，最长1秒，不呈现缺失元素的树。[Smithay0.7.0损伤](https://github.com/Smithay/smithay/blob/v0.7.0/src/backend/renderer/utils/wayland.rs)相对于renderer上次看到的surface commit，而纹理缓存属于不同wl_buffer槽位；没有逐缓存图像的损伤历史时采用完整刷新，上传量可观测。这些公共合同修复单独不足以消除原频闪。

另有两项实际日志错误已独立修复，不能全部归为上述清屏根因。0005修复Kopper提前复用呈现信号量：绘制timeline不保证呈现等待完成，交换链图像重新获取后的等待才允许复用；异步回调完成后退休资源，保持已有未扩展WSI的QueueWaitIdle约定，依据[Khronos复用规则](https://docs.vulkan.org/guide/latest/swapchain_semaphore_reuse.html)。0006在最终附件准备处覆盖延迟及最终深度/模板CLEAR，并用完整读写访问掩码生成一次屏障，避免GENERAL路径分拆屏障后省略清屏写同步。最终Debug缩放前后94个源帧的实际验证层错误0，完整窗口回归通过；呈现VUID-vkQueueSubmit-pSignalSemaphores-00067及SYNC-HAZARD-WRITE-AFTER-WRITE未再出现。

交付构建还修复了公共缓存失效规则：重新解包锁定tarball恢复旧头文件mtime，移除结构字段后Ninja复用旧布局对象，曾导致GPU堆错读为1字节。源码布局检查得到新dev_info大小792、heap偏移8272；旧大小796、heap偏移8280，新heap.flags也位于8280，值为1，解释了错位读取。脚本现比较源码包、补丁、脚本及编译模式摘要，输入变化时清理对象缓存；rev16完整重建后真实堆分配、实际GL/Vulkan出图及完整回归通过。该构建问题与原弹窗清屏问题分别归因，不解释为宿主硬件能力缺失。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：维持当前权限与窗口架构 | 已有实际GPU输出及公开硬解接口 |
| PRoot | 不改：没有新增调用转译错误证据 | 异常在GPU清屏与混合路径 |
| Linux公共环境 | 修复：芯片清屏分支选择与附件同步 | 同版generic clear异常，GPU blit对照及产品正常 |
| 共享平台 | 修复：保留同步与纹理历史合同修正 | 公共缺陷独立成立，最终模块回归通过 |
| 应用自身 | 不改：维持正常材质与输入行为 | 源附件在正确清屏请求之后仍残留旧色 |

当前正常入口回执为Command:TimedOut，表示前台程序未在命令等待预算内退出；实际成功运行依据真实窗口、Surface、peer及交互证据，而非回执。目标进程只加载默认/opt/spatial-gpu库和ICD，没有LD_PRELOAD、验证层、芯片覆盖或替代驱动。焦点使用管理页同一“显示窗口”产品路径核对。[PICO官方窗口状态文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)区分focused、onstage与sighted；2026-10-08官方索引声明OS6.1语料，设备OS6.2状态及最终体验以实测为准。

本机硬解缺失弹窗已解决，AVC/HEVC输出、拒绝条件和协议生命周期证据见[硬解桥验证](#moonlight-硬解桥实施与验证)。最终Debug原弹窗频闪已解决；实际网络串流、端到端60fps及共存、AV1、Main10/HDR和清屏实现的性能差异未验证。Release不在本轮范围。自有诊断窗口、Guest读回库、验证层副本、缓存/等待开关及RD副本已精确清理，正常Moonlight保留供用户使用；原始证据仅保存在本机忽略目录，不入Git。

### 既有像素对照与硬解边界

通用输出密度修复保持：在Wayland client身份校验后、insert/registry dispatch前初始化output密度，提交/销毁同步surface树的output enter/leave，不按应用名特判。修复前Qt首绑scale1、随后才更新scale2，buffer_scale未同步，实际主界面被裁切；修复后首绑scale2、buffer_scale2、逻辑geometry1286×633与完整Surface布局已真机证明。完整布局通过不等于闪屏解决，当前状态见[弹窗诊断](#moonlight-手动添加计算机弹窗闪屏)。

升级前Moonlight6.1.0-7、Qt6.11.2与Mesa26.2.2的启动段密集PixelCopy取得以下证据：默认GPU180/180张、单项完整上传178/180张、单项Host blit透明clear179/180张均仍有背景169↔218或近白跳变；软件Qt177/180张在弹窗出现后保持169，未获头显确认。每轮180请求、缩略输出256×125、原Surface1608×791且没有resize。这排除了“末段稳定截图就证明启动无闪白”的说法，但没有证明具体责任层。软件路径未进入产品，也不计GPU Gate通过；当前完整刷新依据缓冲纹理历史合同、Host clear依据透明输出合同保留，各自修复范围与原频闪分开判断。

VAAPI/VDPAU及Turnip Vulkan视频扩展的宿主限制保持；图形GPU出图不等于硬件视频解码。升级前入口未接入Host解码，当前AVC/HEVC实际硬件输出及缺失弹窗已解决，见[硬解桥验证](#moonlight-硬解桥实施与验证)。网络串流、音画同步与实际时延不由本机解码或弹窗消失推导。

官方依据为[Wayland输出与surface合同](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_surface)、[Qt6.11.2 Wayland窗口实现](https://github.com/qt/qtbase/blob/v6.11.2/src/plugins/platforms/wayland/qwaylandwindow.cpp)、[Moonlight6.1.0主程序](https://github.com/moonlight-stream/moonlight-qt/blob/v6.1.0/app/main.cpp)及[EGL交换语义](https://github.com/KhronosGroup/EGL-Registry/blob/main/sdk/docs/man/eglSwapBuffers.xml)；这些合同不能独自证明当前频闪根因。当前Debug构建与未证明范围统一见上述弹窗诊断。

## VS Code、Moonlight 与 Remmina VNC 安装

目标为 Guest Linux 原生 Wayland 应用；成功证据为固定版本签名事务完成、实际 pacman
元信息及程序/依赖存在、应用中心入口与代表性主界面。远程连接与串流、GPU/解码、
头显光学效果及 Android Release 分别记录，不由安装成功推导。

来源与供给：

|应用|版本与来源|当前适配|
|---|---|---|
|Visual Studio Code|微软官方ARM64 Deb 1.140.0-1790759479，当前封装为code 1.140.0-4|保留payload和许可，不执行Deb维护钩子；包内CLI及既有ChromiumLaunch提供Wayland/ANGLE与no-sandbox，Electron沙箱隔离降低|
|Moonlight|Arch Linux ARM签名moonlight-qt 6.1.0-7|qt6-wayland作为必需附加运行包随主包安装，沿用统一Wayland/音频/GPU环境|
|Remmina VNC|Arch Linux ARM签名remmina 1:1.4.43-3|libvncserver随主包安装；只作为VNC客户端，不启动服务端|

上游依据：[微软Linux安装](https://code.visualstudio.com/docs/setup/linux)、
[固定下载版本接口](https://code.visualstudio.com/docs/supporting/faq)、
[Moonlight ARM包与构建要求](https://github.com/moonlight-stream/moonlight-qt)、
[Moonlight ARM包](https://archlinuxarm.org/packages/aarch64/moonlight-qt)、
[Remmina ARM包及VNC可选依赖](https://archlinuxarm.org/packages/aarch64/remmina)、
[Remmina VNC说明](https://remmina.org/remmina-vnc/)。来源、hash及许可由各款版本锁维护。

配方extraPackages冻结供给；installExtraPackages指定其中必需运行组件，由生成的APK
注册表传到CandidateProfiles.installationPackages，再进入StoreController/PackageService的
完整签名事务。已有仅供给的extraPackages不改变安装目标；服务端不下发执行命令。
2026-10-06，Swan/Android16/PICO OS6.2 Debug：clientVersion 1.0.3，
实际APK SHA-256 `c1632817f5c917f004ce9dd5aa9d1e740bcfed37ea79a1c74e94f79a2f7136f7`。
签名发布`vscode-moonlight-remmina-r2-20261006`含361包/724成员，入口规则2.0.5-1；
保留原326包输入的非策略包版本及字节。三款真实客户端事务Completed，实际pacman版本、
受管file来源、主入口及512px APK图标一致；最终完整列表16入口审核通过。
qt6-wayland 6.11.2-1及libvncserver 0.9.15-1随主包实际安装，Qt平台插件libqwayland.so、
Remmina VNC插件与libvncclient.so存在。53项供给测试、完整Gradle构建/单测、模块边界及
最终Debug基础smoke15.8秒通过。三款仍unverified，待管理员确认指定版本及有效配置。

以下代表性内容检查中的VS Code版本为1.140.0-2；当前修订4的安装及CLI项目树证据见[终端命令入口](#vs-code-终端命令入口)。

代表性内容的PixelCopy证据：

|应用与内容|实际Surface|截图SHA-256|
|---|---|---|
|VS Code打开main.c，并在集成终端make/运行成功|1500×1000|`66b5f0596c24e294ffe6b1a23f508738b85147c4d585997531c035defef9eaec`|
|VS Code经Open Folder打开c-hello，显示项目树与Makefile/README|1500×1000|`589caff1237415ce81eeea6a4226a529f025d263bdedce6954760496050ca548`|
|Moonlight Computers主界面|1608×791|`2a29613fe91ecfb34c9abab7b6e6cc46fdce82738c56fc609afce36c5dc1381a`|
|Remmina主界面默认VNC协议，地址为空|841×559|`1efdba765b744b87f54ea475fd0c0f987b2f182fe4291b111b27505c79233044`|

Moonlight实际显示未检测到可用硬件视频解码器；启动能力自检中VAAPI初始化失败、
Turnip设备缺少VK_KHR_video_decode_h264/h265/av1，FFmpeg H.264最终选择yuv420p。
这证明当前探测未获得硬解，不证明串流帧率/时延或Android MediaCodec路径。
未提供远端服务，未建立Moonlight串流或VNC连接，未使用任何连接凭据。
VS Code扩展安装/智能补全/调试、GPU路径及性能、完整共享窗口矩阵和头显输入/光学效果未证明。

临时窗口均正常关闭，源码保留，生成二进制及临时runner清理；未清app数据/rootfs/home。
一次早期覆盖安装前置检查失败而命令继续执行，运行窗口曾中断；随后改为失败即停止，
覆盖安装与换源均要求无Linux窗口且受管会话已停止，最终检查没有遗留测试窗口。

Debug复现（匹配当前1.0.5供给与配置；前述代表性内容证据仍按实际版本记录）：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app vscode
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app moonlight
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --mode install --app remmina
```

Android Release未在该范围验证，当前实验使用Debug。



正式keystore必须存在；Debug与Release签名冲突需卸载后重装，会清除app数据、rootfs及
Linux home，需恢复rootfs/overlay和应用。Release smoke只断言无probe receiver及非
DEBUGGABLE等静态项，不覆盖三个应用的实际功能、远程连接/串流、空间位置、透明边缘、
清晰度或头显输入体验。

## VS Code 终端命令入口

2026-10-07，Swan / Android 16 / PICO OS 6.2.0，Debug、arm64、rootfs/overlay
20260815。客户端清单为1.0.5，发布源为`vscode-cli-20261007`，实际包为
`code 1.140.0-4`及`spatialdesktop-app-entries 2.0.5-3`。
本轮独立保存并在安装后及CLI验证后核对设备APK SHA-256：
`4276779bdeabaab79908f74bc11277eb65ee1a086ca0923dc9ea41e6f5e7264b`。

微软Deb将命令链接创建放在postinst；当前重封装仅保留payload并不执行Deb维护脚本，
因此旧包含`/usr/share/code/bin/code`却缺少`/usr/bin/code`。
[上游CLI说明](https://code.visualstudio.com/docs/configure/command-line)规定Linux终端通过PATH使用`code`。
修订包通过版本锁声明目标与hash，直接提供由pacman管理的`/usr/bin/code`包装入口，
调用原厂CLI并带上现有ChromiumLaunch的Wayland/沙箱/ANGLE适配参数。
用户显式同名选项优先，argv和`--`后的文件参数保持。无需修改shell配置。

已验证：

- 主机66项服务端测试通过，包括真实Deb重封装、安装包内容、PATH运行、argv/选项覆盖、
  目标hash与路径拒绝、冻结依赖及同版本不可覆盖。Gradle `test testDebugUnitTest checkModuleBoundaries`
  与Debug构建通过。2602个原厂payload文件的内容及mode保持，仅增加`usr/bin/code`；
  相对前一部署发布，359个其它包及签名字节不变。
- 全部12个完整依赖合集的成员、hash、gzip及统一签名数据库核验通过。
  同签名Debug覆盖安装未清除应用数据，基础smoke16.5秒通过：arm64/targetSdk 36、
  Debug探针、rootfs READY及离线底座；未执行完整GPU/窗口矩阵。
- 已安装条目的install探针不执行升级，因此通过真实StoreController卸载旧主包、
  重启会话切换发布源后安装新包，签名事务Completed。实际包版本、受管本地来源、
  入口规则包、列表及图标检查通过。保留Linux home、测试项目和`.config/Code`。
- 新建foot终端运行bash，普通用户UID=1000。`command -v code`输出`/usr/sbin/code`
  （Arch的bin/sbin合并路径），`pacman -Qo /usr/bin/code`确认归属`code 1.140.0-4`。
  `code --version`输出1.140.0、commit `07f806f999227108933c2e30515b26eecc1fda74`、arm64；
  `code --help`输出使用说明。进入`~/SpatialStudioTestCases/development/c-hello`执行
  `code .`退出0并创建新的VS Code窗口；这条bash子命令未经过Host的Chromium argv适配。
- PixelCopy实图：foot 1588×973可见命令路径、包归属、版本及退出0；
  VS Code 1500×1000可见c-hello项目树、include/src/Makefile/README和编辑器。
  两张图均有实际内容、四边完整，没有全黑；不据此宣称头显合成或完整GPU Gate通过。
  原厂CLI仍输出`/proc/version`权限提示和Chromium选项转交提示，本次命令及项目启动成功。
- 已关闭本轮两个探针窗口并删除三份专属缓存脚本/日志，修订后的VS Code保留供用户使用。
  原始证据仅留项目忽略目录`tmp/vscode-cli-fix/`与`tmp/spatial-device-debug/`。

复验命令：

```bash
python3 -m unittest discover -s AppCenterServer/tests -v
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app vscode --mode install
```

已安装旧包时须从应用中心卸载后重装；切换发布源前关闭窗口并停止Linux会话。
安装检查不会把已安装条目自动升级，也不能在活跃包服务中修改发布源。
终端手测为`command -v code`、`code --version`、`code --help`、在目标目录执行`code .`。

管理员对修订4的应用验收尚未确认，保持unverified；扩展、远程开发、完整GPU/性能、
头显目视及Release中的应用功能未证明。Release安装与静态smoke见[Release构建与安装](#vs-code-修复版本的-release-构建与安装)。



Debug与Release签名冲突需卸载重装，会清除app数据、rootfs及Linux home，须先备份并重新安装环境。
Release smoke只检查ABI/SDK、无Debug探针和非DEBUGGABLE等静态项；不会验证VS Code下载、
终端命令、项目编辑或头显画面/输入，以上仍须用户在Release实际操作确认。

## VS Code 修复版本的 Release 构建与安装

2026-10-07，用户明确要求执行Release构建、安装和smoke。本轮使用已提交且通过Debug验证的
`63f7cdd4c57a230ec26b8a41eac4cceb74ad22f6`建立独立worktree，未纳入工作区正在修改的
输入/应用分类代码。选择清单为`AppCenterServer/apps/client-versions/1.0.5.json`，APK固定候选
注册表锁定`code 1.140.0-4`。独立源码与构建目录已清理，签名APK及回执留项目忽略目录。

已验证：

- `assembleRelease checkModuleBoundaries`成功，Release构建包含原生组件、离线rootfs与guest-base，
  使用既有`scripts/gen-keystore.sh`生成的项目持久RSA2048密钥签名；密钥/配置权限0600且被Git忽略。
  `apksigner verify`成功，APK签名证书hash与该keystore导出公钥证书一致，未使用默认Android Debug签名。
- Release APK SHA-256：`76edabbe0401d01696765ecc416cfe51d8acd988b5e13ecc59f057427de33f55`；
  文件大小815133028字节。构建资产中存在离线底座与rootfs，候选版本与1.0.5清单一致。
- 换签前在停止应用后完整备份Linux home和管理页设置，并实际遍历gzip/tar核验归档可读。
  备份仅保存在忽略目录`tmp/vscode-release/linux-home-and-settings.tar.gz`，不提交个人数据。
- Debug→Release签名冲突实际触发卸载后重装，清除应用数据、rootfs、已安装应用及Linux home。
  安装后和smoke后均核对设备base APK hash与本轮签名制品一致。
- Release静态smoke通过，耗时15.0秒：targetSdk 36、arm64-only、无RuntimeProbeReceiver、
  DevProbeReceiver和BackgroundVideoBenchmarkService、非DEBUGGABLE。APK及实际设备均无DeviceDebugProvider。

边界与恢复：

当前真机为Release，Linux环境尚未重装，备份未回写。
在管理页首页点击“准备应用运行环境”并确认可重新安装离线环境；rootfs READY、foot/yay、
用户文件恢复及Release头显目视尚未验证。换签清除不会由静态smoke自动恢复。
当前代码仅在Debug创建本地测试ProjectRepository并注入配置/开发CA，Release不包含该配置，
因此当前Release不能通过本地测试应用中心重新安装VS Code；公网可信来源接入仍待实现。
本轮没有验证Release的`code`命令、项目编辑、GPU/媒体、输入或空间窗口画面，
前述Debug CLI实图证据不能替代这些功能验收，应用继续保持unverified。

复现命令（使用记录的已提交源码版本及本地正式签名配置）：

以下命令仅在用户再次明确要求该历史Release专项时用于复现，当前Debug实验不执行。

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleRelease checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release
```

当前keystore需保留以继续使用同一签名更新；缺少正式签名配置时安装入口拒绝回退到Debug签名。
安装与smoke报告、签名校验、制品hash和备份回执均在`tmp/vscode-release/`。

## C源码测试项目与工具来源

2026-10-06，使用项目测试集skill按差量上传六个小文件及Makefile更新，保留已有素材和home。
Guest UID下GCC 16.1.1、GNU Make 4.4.1编译两个C源文件，运行输出：

```text
Hello, SpatialStudio!
19 + 23 = 42
```

readelf确认ELF64/AArch64；主机make run也得到相同输出。Guest测试借助统一启动器和foot
执行，PixelCopy终端截图确认实际内容（1588×973，SHA-256
`91ae84034d32d2c3ddd36f374c78d101794fc98be553320e4fe3f083c58ff61b`）。
临时测试窗口正常关闭，测试runner、日志和生成二进制已精确清理，六份源码留在测试目录。
随后在VS Code实际打开main.c和完整c-hello目录，并在集成Bash终端执行make与./build/hello，
得到相同两行输出；截图见[三款应用](#vs-codemoonlight-与-remmina-vnc-安装)。
未安装C/C++扩展，智能补全/调试与头显输入未证明。

复现：在终端执行以下命令；源码说明与直接gcc编译命令见
[测试项目README](../../test-cases/development/c-hello/README.md)。

```bash
cd /home/spatialdesktop/SpatialStudioTestCases/development/c-hello
make
./build/hello
make clean
```

来源核对：固定官方rootfs包含Vim/OpenSSH/gcc-libs，没有gcc编译器、make、git、base-devel；
项目guest-base显式安装base-devel和git，GCC/Make由该包组引入。CLI管理边界见
[工具与示例设计](application-management-and-terminal.md#常用终端工具与开发示例)。

## 应用中心打开能力、全部顺序与文件选择对话框

2026-10-06，PICO Swan Android 16/API36、PICO OS 6.2.0、Arch rootfs 20260815，
客户端1.0.4 Debug APK SHA256为
`17f285636c47b105b00487f65007fbfff6a71afa80241d7dc949d12356b0f29f`。
同签名覆盖安装前确认无Linux窗口、生产停止结果STOPPED；安装后核对设备APK hash，
未清app数据/rootfs/home。Linux包与直链release保持vscode-moonlight-remmina-r2-20261006，
本次只修改APK动作/展示配置，不重编Linux包或覆盖已发布签名。

客户端storeOpenPolicies按desktopId及包身份独立控制中心打开能力，imv卡片与详情
显示禁用的“打开”；未安装项同时保留安装操作。策略不更改图形应用文件关联、启动argv、
窗口识别或审核状态。基础终端命令保留在系统环境，未收录有效desktop归其他应用。

已验证：

- 服务/配方54项测试、catalog 71项单测、客户端构建/JVM测试与模块边界检查通过。
  覆盖安装能力保留、离线策略、精确包身份、旧卡片拒绝及文件/窗口目录独立。
- Debug基础smoke16.7秒通过；当前完整16入口及全部图标实际解码/绘制核对通过。
- 真机实际libraryItems顺序以Thunar、Firefox开头，以QQ、Moonlight、Remmina结尾。
  imv为openFromCenter=false、launchable=false、action=NONE；调用实际StoreController.open
  返回Rejected:ENTRY，未创建Linux窗口。原有六个C源码测试文件保留。
- 原imv desktop保留Exec=imv %F及image MIME声明，文件关联未修改。本轮没有重新运行
  Thunar图片点击流程，沿用此前imv实图验证范围。
- 设备包及desktop枚举仅发现Thunar 4.20.10-1作为独立文件管理器，GTK3为1:3.24.52-1。
  未安装Nautilus/Nemo/Dolphin/PCManFM/Caja等其它文件管理器，也未安装xdg-desktop-portal。
  VS Code通过Electron原生文件/目录选择对话框接口打开文件夹，不是独立预装文件管理器；
  [Electron说明](https://www.electronjs.org/docs/latest/api/dialog)及
  [VS Code调用](https://github.com/microsoft/vscode/blob/main/src/vs/platform/dialogs/electron-main/dialogMainService.ts)
  支持接口关系。GTK具体后端由现有安装状态推断，本轮未追踪其内部调用栈。

当前无遗留测试窗口，不更改预装边界。头显卡片/详情中禁用按钮外观、未安装双按钮布局、
点击手感与图片“打开方式”完整操作仍待用户确认；Release未构建、安装或执行。

Debug复现（运行窗口正常关闭、会话安全停止后安装）：

```bash
source tools/activate-host.sh
source scripts/lib/linux-common.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.4.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.4.json --mode audit --app imv
```

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release签名冲突需要卸载重装，会清除app数据、rootfs和Linux home，须重新准备
rootfs/overlay及应用。Release smoke仅断言无probe receiver、非DEBUGGABLE等静态项，
不覆盖实际打开/安装/卸载、文件关联、空间位置、透明边缘、清晰度或头显交互。


## 单应用完整依赖合集安装

2026-10-07，PICO Swan / PICO OS 6.2.0 / Android 16/API36、arm64-only；Debug clientVersion 1.0.5。
当前签名目录schema v4，每应用或套件一个含应用名/版本/内容修订的tar.gz，14个下载入口共12个合集。
LibreOffice三个入口共用一个套件包，内置foot不下载。合集针对APK真实rootfs/overlay基线，包含主包、
递归依赖、基线升级、GPU运行包、共享入口包以及签名DB；不是任意Linux发行版离线安装包。
客户端整体size/SHA校验、安全平面USTAR解包与成员核验后，交固定file仓库的PackageService求解安装；
提交前仅检查本地成员，无逐依赖网络回退。外部文件服务仅提供tar.gz，旧公开散包和旧目录已清理。
共享入口包2.0.5-3；同版本字节变化的构建拒绝检查防止旧缓存与新签名冲突。
切换来源须先停止旧会话/受管包服务；切换后仅清理旧release的受管repo/bundle缓存，不触及home和已安装文件。

供给66项主机检查、当前工作区package-manager 72项、app 93项、runtime-supervisor 68项、
模块边界及Debug构建通过；最终基础smoke 17.1秒通过，rootfs/overlay READY 20260815，覆盖安装保留数据。
Debug实际imv单合集安装Completed，HTTPS文件服务只传输490729542字节；入口包2.0.5-3及16入口/实际图标检查通过。
目录离线卸载与恢复目录后的缓存重装均Completed，文件服务累计字节前后均490729542，新增制品流量为0；其它入口及终端保留。
当前来源vscode-cli-20261007；旧驻留包服务拒绝切换后，正常停止受管会话，再从已下载合集安装成功。
设备已安装APK为838211572字节，SHA-256 `9ddc8378bf7731f686b692e85f8ad03c1244cb78df2407f0c8474e759eab9ce4`。
完整合集安装证据、制品hash与服务传输字节见[应用中心验证](appcenter-direct-links-validation-20261004.md#安装与呈现证据)。
当前应用审核不因运输格式变化重新授予GPU、功能矩阵或Release结果。

复现：

```bash
python3 AppCenterServer/scripts/verify-bundles.py
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --selection AppCenterServer/apps/client-versions/1.0.5.json --app imv --mode cycle
```

Android Release未在该范围验证，当前实验使用Debug。



换签需卸载重装，会清除app数据、rootfs和Linux home；重新安装离线环境。
当前测试来源与开发CA仅进入Debug，Release不继承；Release smoke仅做无probe receiver、非DEBUGGABLE等静态断言。
脚本不覆盖头显安装进度、布局、清晰度、空间交互或实际应用功能；公网供给配置完成后才能另验Release安装链路。


## 管理页语言与Guest系统语言

> 验证：2026-10-07；PICO Swan / Android 16 / API 36 / PICO OS 6.2.0；Debug versionName=1.0，clientVersion=1.0.4，rootfs=20260815，glibc=2.43+r22+g8362e8ce10b2-2。

管理页语言通过`app.language`选择zh/en，缺省跟随系统：所有zh脚本/地区归中文，其余语言归英文。Android默认资源为英文，`values-zh`保存中文；设置显示“跟随系统 / 中文 / English”，提交成功才发布新快照，未知schema只读、未知字段保留。独立Compose资源Context只覆盖管理页，不调用全局Locale更新，不重建Linux会话。目录展示文案以稳定desktopId和语言为键，刷新时重算，安装/启动/审核身份不随语言改变。英文搜索占位为`Search`。

Linux GUI/终端每次启动从Application的系统配置独立读取语言；glibc localedef在受保护供给命令中按需生成UTF-8目录，成功后原子发布并复用。应用接收`LANG`、`LANGUAGE`和`LC_MESSAGES`，子进程继承；诊断及包服务保持C.UTF-8。中文保留CN/TW/HK/SG地域，脚本Hant缺地域时使用TW，Hans使用CN，其他语言以rootfs实际提供的源数据选择。未知源或生成失败记录`guest_locale_unavailable`，回退UTF-8与语言优先列表；这不证明对应应用已经安装翻译包。应用自行保存的语言偏好仍可能覆盖环境，已运行进程需重新打开。

### 已验证

- 主机覆盖zh、zh-CN/TW/HK、zh-Hant/Hans及非中文的缺省选择；偏好保存、写失败保留旧值、恢复系统与未知字段/语言；目录刷新中英转换不改变身份；locale编译复用、系统快照变化、失败不发布目录、Hant海外地区与Latin变体选择。176对中英资源的位置参数一致，442项全工程Debug/目录JVM检查、Android资源编译及模块边界通过。
- 临时Debug入口检查真实附着Compose语义树：英文导航、首页欢迎、应用中心分类/卡片名称与简介、窗口页、更新页、设置语言选项可见；英文偏好重启保留，中英切换后显示对应文字。最终Search文本已在附着Compose树中读取；这不是排版像素或头显光学验收。
- 系统`zh-Hans-CN`、管理页偏好`en`时，普通产品launcher启动的Python进程得到`LANG=zh_CN.UTF-8`、`LANGUAGE=zh_CN:zh`、`LC_MESSAGES=zh_CN.UTF-8`、倍率125%；`locale.setlocale(LC_ALL, "")`成功返回zh_CN.UTF-8。证明应用语言环境与管理页选择隔离，不由root/诊断路径代替。
- 最终Debug覆盖安装保留app数据、rootfs和Linux home，基础smoke17.4秒通过：targetSdk36、arm64-only、Debug入口、rootfs READY及guest-base AppStream均通过；未执行完整GPU/窗口矩阵。临时Compose语言入口、源码、Guest验证脚本/输出和设备cache结果已清理，正式APK不含该入口；运行时生成的有效locale作为正常缓存保留。

### 复现与未证明范围

从仓库根目录使用项目内宿主状态和同一签名：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew :app:assembleDebug testDebugUnitTest :app-catalog:test checkModuleBoundaries --console=plain)
scripts/install-linux.sh --configuration Debug
scripts/smoke-device-linux.sh --configuration Debug --quick
```

头显检查“设置→语言”：在中/英/跟随系统间切换，逐页检查导航、Search、分类、详情、文件设置、状态提示及按钮的单行/换行与点击；重开后确认偏好保留。将系统实际切为英文或繁体后，恢复跟随系统，检查管理页默认值，并重新打开支持该语言的Linux应用/终端。非中文/繁体默认策略与locale选择有主机证据，本轮没有更改设备系统语言；不同GUI工具包及应用翻译包的实际界面、终端派生子进程和头显排版仍待验。未修改已有应用的个人语言配置。

Android Release未在该范围验证，当前实验使用Debug。



Debug↔Release换签必须卸载重装，会清除app数据、rootfs和Linux home，需重新准备rootfs/overlay与应用。本轮使用匹配Debug签名覆盖，没有清数据。Release smoke仅断言无probe receiver、非DEBUGGABLE等静态项，不覆盖语言切换、Linux实际语言、空间排版、输入与头显目视。

### 上游依据

调研停止线是确认管理页能独立读取双语资源、偏好持久与Linux的可用UTF-8语言环境，不扩展为Android/PICO系统语言设置器。按2026-10-07读取的[Android Compose资源文档](https://developer.android.com/develop/ui/compose/resources)使用stringResource及位置参数；该页更新于2026-10-01，工程保持AGP8.13.2/Kotlin2.0.0及现有PICO依赖。[GNU gettext语言环境规则](https://www.gnu.org/software/gettext/manual/html_node/Locale-Environment-Variables)与[LANGUAGE优先列表](https://www.gnu.org/software/gettext/manual/html_node/The-LANGUAGE-variable)说明LANG/分类变量与消息语言列表的分工；locale是否可用由本轮目标rootfs实际编译和glibc加载独立证明。

## 官方供给与其他应用分类

当前规则：全部仅列官方可下载入口；未收录本地desktop只列其他应用，按精确desktopId及实际pacman包所有权判断收录，同包辅助入口不继承官方分类。内置终端保留首页/开发，不计入全部。Vim的专门展示/图标/动作策略已移除，原始desktop与终端命令保留。

2026-10-07：最终Debug客户端1.0.5、targetSdk36、arm64，rootfs/overlay20260815，PICO OS6.2.0。主机Debug/JVM468项、Release JVM364项、服务端66项及模块边界通过；TODO133项与两个应用skill结构校验通过。Release JVM测试不证明Release APK或头显行为。

设备实际catalogAvailable=true，全部14个官方可下载入口，其他应用仅vim.desktop；内置终端为BUILTIN/DEVELOPMENT且不进入全部。官方下载及内置入口实际图标解码/绘制核对通过，Vim消费上游desktop图标，不再使用APK专门图标。临时用户desktop命名Firefox并声明Office/Graphics/Development，扫描结果仍为LOCAL/OTHER，未进入全部；随后精确删除并刷新，其他应用恢复仅Vim。最终基础smoke16.5秒通过，未运行共享窗口/GPU完整矩阵；同签名覆盖安装DATA_RESET=false，rootfs与home保留。

全部客户端版本清单核对：1.0.0/1.0.1各11个官方入口，1.0.2～1.0.5各14个，额外展示入口均只为平台内置终端；没有其它外部应用专门展示规则。生成器拒绝将无内置配方的本地入口添加为visibleEntries，且按精确desktopId及包身份消费分类、文案与动作策略；共包辅助入口不继承另一入口的审核或分类。构建审查将未匹配入口记为local-application；既有签名安装包与目录保持原字节，本轮未重新生成或发布Linux安装包。

头显中英文分类布局、搜索、详情返回及点击操作仍待用户目视；不授予应用新审核状态。原始证据保留在项目tmp/appcenter-source及tmp/appcenter-device-20261007-010804，临时desktop、设备请求缓存、验证脚本与固定APK副本已清理。

Debug复现：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
configure_java_proxy
(cd SpatialStudio && GRADLE_USER_HOME="$TOOLS_DIR/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.5.json assembleDebug test testDebugUnitTest checkModuleBoundaries --console=plain)
bash scripts/install-linux.sh --configuration Debug
python3 scripts/appcenter_device_gate.py --mode audit --selection AppCenterServer/apps/client-versions/1.0.5.json
bash scripts/smoke-device-linux.sh
```

Android Release未在该范围验证，当前实验使用Debug。



Debug与Release换签需卸载重装，会清除应用数据/rootfs/home并重新准备环境；Release smoke只检查非DEBUGGABLE及无probe等静态边界，不覆盖佩戴头显查看全部/其他应用、中英文分类布局、搜索、详情返回与打开操作。

## Remmina 连接 Windows 的协议与网络诊断

2026-10-07，Swan B3110 / Android 16 / API 36 / PICO OS 6.2.0；Debug versionName 1.0、targetSdk 36、clientVersion 1.0.6，rootfs 20260815，Remmina 1:1.4.43-3，FreeRDP 2:3.32.1-1，libvncserver 0.9.15-1。本轮目标是解决本地RDP插件加载失败及“无法准备图形环境”的启动阻塞；成功证据是同一产品Guest内实际加载RDP/VNC、普通launcher启动和窗口像素，不以插件文件存在或编译选项代替运行可用。

上游[Remmina RDP](https://remmina.org/remmina-rdp/)与[Remmina VNC](https://remmina.org/remmina-vnc/)是不同协议；Windows设置的远程桌面提供RDP，VNC需要远端另设服务。[Arch Linux ARM Remmina](https://archlinuxarm.org/packages/aarch64/remmina)把freerdp列为RDP可选依赖，原供给只安装libvncserver，导致rdp插件报libfreerdp-client3.so.3缺失。当前配方把freerdp和libvncserver纳入同一PackageService签名安装事务，应用名为Remmina，简介明确RDP/VNC；管理员确认与真实连接尚未完成，保持unverified。

### 当前供给与真机结果

- 版本锁固定FreeRDP 2:3.32.1-1、fuse3/fuse-common 3.18.3-1、sdl3_ttf 3.2.2-3、libcbor 0.14.0-1、libfido2 1.17.0-1、numactl 2.0.19-1的官方包与原始签名hash、架构/体积/许可证。新来源remmina-rdp-20261007保留原360个非入口包及其签名字节，只新增上述七包；共享入口包2.0.5-5与客户端1.0.6一致。未修改Mesa、GPU补丁、GPU_PROVISION_REV或私有驱动资产。
- 服务端78项测试通过；Debug构建、目录/全工程JVM检查与模块边界通过；14个下载入口的12个完整依赖合集通过整包hash、清单/数据库一致性和内部成员核验。Remmina合集206个包、414个成员、544310677字节，SHA-256为e8652b8a0c8446e4845cc90b51f72baf0c87af10bd03a4b50443091265cf8b67。
- 真机通过实际应用中心下载并安装Remmina与FreeRDP，事务Completed、入口重索引成功；受管来源、实际包版本、共享入口包及图标检查通过。同一单PRoot会话内remmina --full-version列出RDP/RDPF/RDPS，实际Running with libfreerdp 3.32.1，RDP plugin 1.4.43；VNC/VNCI 1.4.43同时保留。其它未供给协议/密钥环插件的缺库提示不作为RDP成功证据，也不声明支持这些能力；H.264 Yes仅为运行库功能声明，未验证实际远程解码。
- 普通产品打开Thunar与Remmina均成功取得实际Surface像素。Thunar为800×646，SHA-256为5be162dbad65a979c56d87d2e5481bc6100cf68ec30847a29a2cb1db157f5375；Remmina为841×559，SHA-256为d83695f2cb28a7d1bf6af0201f54b23984af7740fd97693d25c2fcc1275d75a0。已查看PNG：标题、菜单、控件可见，Remmina快速连接协议显示RDP，没有全黑或错误裁边；PixelCopy只证明Android Surface像素，不代替头显最终合成。
- 本轮同签名Debug覆盖未清app数据/rootfs/home；基础smoke16.3秒通过，检查targetSdk36、arm64-only、Debug入口、rootfs READY和guest-base元数据。没有重跑完整共享窗口/输入/性能矩阵。
- 独立运行既有GPU Gate的gpu_suite：单Smithay/PRoot、供给marker及Mesa版本、Turnip/Zink资产、Vulkan与OpenGL实际Mesa 26.2.2、L1路径、确定性中心像素、正常关闭与窗口收敛全部通过。未运行window_suite，不能把该专项写成完整GPU/窗口矩阵通过；结束后重新普通打开Remmina供管理员检查。

### 图形环境准备故障

故障设备APK提前指向尚未完成发布的应用源，受管来源与私有GPU前缀未就绪；日志为gpu-provision/error、6003、pacman gpu packages failed，阻塞发生在驱动依赖准备阶段。先恢复已发布来源与GPU供给，再完成新来源签名发布、切换服务并安装匹配Debug；最新gpu-provision为ok，普通应用与Remmina已实际出图。该错误由提前切换来源触发，不能写成GPU驱动二进制损坏；固定原有包字节与实际GPU结果限定本轮修复范围。

### 远端限制与复现

2026-10-07 06:54 UTC，只读复查确认当前Windows局域网地址与WSL默认网关均可连接TCP 3389，并返回有效X.224 Connection Confirm和RDP_NEG_RSP，selectedProtocol=0x00000002（PROTOCOL_HYBRID/CredSSP），证明Windows已形成可响应RDP协商的服务。协议字段依据见[微软RDP协商响应](https://learn.microsoft.com/en-us/openspecs/windows_protocols/ms-rdpbcgr/b2975bdc-6d56-49ee-9c57-f2ff3a0b6817)。原目标地址连接被拒绝，当前Windows地址由配置中的ipconfig只读查询确认；Remmina后续连接须使用当前局域网地址。WSL采用Python socket.create_connection发送RDP协商请求，未发送凭据、未进行认证或建立桌面会话；未读取Windows注册表、服务状态，也未修改配置或重启服务，不能据此确定监听恢复原因。

2026-10-07，头显重新连接ADB后，Remmina session output报ERRCONNECT_CONNECT_FAILED、freerdp_tcp_default_connect及transport_connect；头显shell连接当前Windows TCP 3389超时，实际产品Guest同样在8.02秒超时，而WSL仍收到RDP协商响应。只读网络查询确认头显与Windows当时处于不同网段，Windows RDP TCP入站规则已启用、覆盖全部profile且RemoteIP=Any；管理员确认头显连错Wi-Fi。切换到与Windows相同网络后，头显shell TCP检查返回0，同一产品Guest连接成功并收到RDP_NEG_RSP，selectedProtocol=0x00000002。当前网络建连阻塞已解除；Remmina 1.4.43实际运行FreeRDP 3.32.1及VNC 1.4.43再次核对通过，未改客户端、Windows设置、防火墙或网络转发，未关闭用户窗口、未清除数据；临时Guest检查输出已清理。

2026-10-07 07:18～07:21 UTC，按管理员要求在建立RDP连接时现场核验。实时枚举检测到Remmina连接窗口、有效Surface及visibility=2；临时PixelCopy核对到实际Windows桌面，Surface为1510×1179。为避免保留远程编辑器正文，完整PNG查看后立即删除，仅保留窗口/截图元信息与脱敏输入事件。当前连接记录包含61条native pointer接收样本、48条native key接收样本及68条pointer_button_detail；这些是限速日志样本，不是实体操作总次数。Android pointer_dispatch、中央pointer_button_route及native按钮按下/释放均关联同一稳定WindowId，grabbed_before/after在按下与释放后正常收敛。管理员在本次连接确认头显鼠标与键盘均可控制Windows，实际连接、远程画面及基础远程输入通过。

管理员随后确认前次输入失效的共存条件：头显与Windows仍通过PICO互联保持连接时，Remmina菜单可操作，但鼠标和键盘无法操作RDP内的Windows画面；建立RDP连接后，原有PICO互联窗口全部消失，但互联连接仍保持，只有真正断开PICO互联后RDP键鼠才恢复。该开启/断开对照由管理员确认，Agent本轮已核验可用RDP会话与native输入到达，未独立重跑PICO互联共存矩阵；记录为PICO互联与RDP共存的输入兼容限制，不推断具体输入捕获、重定向或Windows会话机制。当前有效使用配置为先完全断开PICO互联，再建立Remmina RDP连接；不能以互联窗口消失判断已经断联。

本轮未修改Remmina、Windows、焦点策略或产品输入实现；基础远程控制的可用配置由管理员确认，不能写成产品代码修复。07:21 UTC仅停止临时观察进程并清理观察脚本与临时上游源码，未切换Windows会话、断开RDP、关闭用户窗口或清除数据。

2026-10-07按pico-spatial-sdk读取官方中文llms.txt，索引声明PICO OS 6.1语料、SDK升级文档覆盖6.0.0至6.1.9；[窗口生命周期与状态](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_管理-windowcontainer-的生命周期和状态.md)区分可见与获得焦点。官方资料不代替OS6.2目标设备证据；本轮焦点范围以当前窗口快照与实际输入记录为准。PICO互联共存的底层输入阻断机制与Agent独立对照、完整快捷键/中文输入/滚轮矩阵、音频、帧率、H.264解码、持续连接、正式应用审核与Release仍待验，保持unverified。Windows地址与原始状态仅保存在忽略的tmp中；不读取、记录或保存凭据、按键正文与连接profile。

Guest终端运行remmina --full-version检查协议与运行库版本；先完全断开PICO互联；应用中心打开Remmina后，在左上协议选择RDP，再使用远端实际监听地址和端口。启动VNC不能访问仅提供RDP的Windows电脑。原始版本、事务、窗口、像素与smoke证据位于忽略的tmp；临时Guest版本输出和本次设备cache结果已清理，Thunar测试窗按精确ID关闭，未关闭用户窗口。

Android Release未在该范围验证，当前实验使用Debug。



Debug与Release换签会清除app数据、rootfs和Linux home，安装后需重新准备离线环境。当前本地测试来源与CA仅进入Debug，Release远端供给配置另验；Release smoke只断言非DEBUGGABLE、无probe等静态边界，佩戴头显打开普通应用、选择RDP、连接远端、显示/输入/音频与持续串流仍需用户验收。

## Chromium 启动配置与 GPU 实现

当前有效供给为Chromium特供版`153.0.8010.36-2`，默认r9，应用中心入口`chromium-spatial-codec-r9-v1`使用标准`/usr/bin/chromium --no-sandbox`包装器，保持原`chromium-host-codec-r2`登录profile；Debug1.0.18已通过签名事务更新。原官方`153.0.8010.36-1`仅作为软件解码基线，不再是当前商城版本。设备缺少普通UID可用的user/PID namespace，浏览器内部沙箱关闭；Android UID/SELinux隔离仍有效。硬解完成范围及标准包摘要见[商城交付](#chromium特供版商城供给与硬解完成)。

受管启动参数为原生 Wayland、`--use-gl=angle`、`--use-angle=gles` 和 `--disable-features=Vulkan`。这些参数只选择浏览器的显示后端，不伪造 GPU 能力。Guest 的 Turnip/Zink L1 共享窗口路径已经可用，但浏览器多进程 Wayland 窗口 GPU 仍需要真实 GBM/DRM 设备和 GPU 侧 Wayland 连接；目标设备的 DRM render node 打开被拒，Mesa 设备枚举也没有可用 GBM 设备。因此浏览器 GPU 进程初始化失败，窗口使用软件呈现。共享窗口 GPU、浏览器窗口 GPU 和视频解码是三个独立能力，不能由其中一个能力推导另外两个。

Chromium 153 的上游实现可参见 [Wayland 平台初始化](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/ui/ozone/platform/wayland/ozone_platform_wayland.cc)、[Wayland SurfaceFactory](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc) 与 [VA-API 封装](https://raw.githubusercontent.com/chromium/chromium/153.0.8010.36/media/gpu/vaapi/vaapi_wrapper.cc)。这条证据说明缺少的是标准设备和权限契约，单独修改 EGL 参数或 Chromium 启动开关不能补齐它。

### Chromium 视频硬解接入条件

目标设备 Host 侧的 Android MediaCodec 可以输出硬件 H.264，但原版 Chromium 在 Linux 上寻找的是 VA-API、V4L2 或 DRM/GBM 媒体路径。Guest 没有可用的 `/dev/video*`、DRM render node 和 VA display；PRoot 的 Guest UID 也不能把 Android MediaCodec API 直接变成 glibc 进程可见的 Linux 驱动。当前共享 Host MediaCodec 桥是私有 Unix socket、CPU I420 复制协议，只被已明确接入的消费者使用，不能通过 `--enable-accelerated-video-decode`、libva 配置或普通环境变量让官方 Chromium 使用。

一次性 Debug 真机验证使用设备本地公开 H.264 High 1920×1080、60 fps 文件 `bbb-1080p60-60s.mp4`，通过应用中心正常入口在官方 Chromium 内打开；没有使用哔哩哔哩作为这次编解码测试。Surface 为 1141×1273，视频无错误，Chromium Media 事件报告 `FFmpegVideoDecoder`，`kIsPlatformVideoDecoder=false`。30 秒墙钟区间内解码计数为 874 帧，约 29.1 fps，丢帧 102；`requestVideoFrameCallback` 回调计数为 151，视频时间推进约 14.62 秒。源文件预期为 60 fps，因此软件路径未达到源帧率；回调数与解码计数属于不同统计边界，不能相加作为总帧数。该结果同时显示软件呈现/排队存在额外压力，但不能把所有丢帧单独归因于驱动。

本地证据保存在忽略目录 `tmp/stock-chromium-local-test.json`；测试窗口、临时 profile、flags 和媒体副本均已清理。没有为了这次判断重复开设视频窗口，也没有再用网站码流推断设备硬解能力；网站编码会随内容协商变化，不能作为固定性能基准。

|层级|当前结论|处理范围|
|---|---|---|
|宿主与权限|受限|Android MediaCodec 可用，但普通 Guest UID 没有 Linux VA-API/V4L2/DRM 设备合同；不伪造权限或设备节点|
|PRoot|保持现状|不把 fake UID 或系统调用翻译当成硬解驱动，不吞掉真实拒绝|
|Linux 公共环境|保持现状|Turnip/Zink 只负责图形，不承担视频解码队列；Mesa/ANGLE 参数不能替代媒体接口|
|共享平台|可评估的平台任务|若要跨应用复用，应建设 Host-backed 的标准 VA-API/V4L2/DRM 适配器，定义缓冲、同步、重置、错误和权限语义后再验证真实出帧|
|应用自身|原版可用但硬解受限|官方 Chromium 保持原包和 FFmpeg 软件回退；不在应用配方中加入专用解码源码|

标准Host-backed适配器只有与消费者已编译的后端、设备发现和帧内存合同一致时才能复用；2026-10-10核对固定ALARM Chromium 153.0.8010.36-1配方，其关闭VA-API并启用V4L2，因此通用libva后端不能直接服务该官方包。此为官方构建资料结论，运行时后端可达性尚未新增真机验证，来源与分步决策见[标准硬解规划](linux-standard-video-decode-plan.md)。较轻量的 GStreamer/FFmpeg 插件只能覆盖明确支持插件选择的应用，Chromium 的媒体实现是嵌入式的，仍需标准接口被其探测并正确消费。已立项P6-019并完成接口规划，下一步先核对固定包设备/输出合同，再做单一Host-backed出帧探针；取得标准语义、合法GPU内存与真实60fps证据后再决定接入，不修改Mesa或编译Chromium来绕过前置条件。

Android MediaCodec 的稳定接口范围见 [Android NDK stable APIs](https://developer.android.com/ndk/guides/stable_apis)；Linux VA-API 后端契约见 [libva `va_backend.h`](https://github.com/intel/libva/blob/master/va/va_backend.h)，GStreamer 插件能力声明见 [GStreamer element checklist](https://gstreamer.freedesktop.org/documentation/application-development/appendix/checklist-element.html)。这些资料支持“标准共享适配器可复用”的方向，但不证明当前设备已经具备该适配器。

Android Release 不在本轮范围。

## VS Code 关闭内部沙箱配置的部署与验证

2026-10-08用户明确接受当前PRoot环境下为VS Code添加`--no-sandbox`，要求同步供给并标记可用。原故障为Electron的SUID沙箱初始化致命退出；宿主普通Android UID及缺失user namespace不能提供原隔离。该配置关闭Electron内部沙箱，未补齐宿主隔离能力；作用域是VS Code配方的GUI结构化入口与包内`/usr/bin/code`命令。Electron对该参数的含义见[官方sandbox说明](https://www.electronjs.org/docs/latest/tutorial/sandbox)。

当前配方为code1.140.0-6，启动profile为vscode-wayland-v3，客户端清单为1.0.14，共享入口数据包为2.0.5-9，签名发布为vscode-nosandbox-r6-20261008。GUI及CLI均使用`--no-sandbox`与Wayland/ANGLE参数；CLI的ANGLE枚举同步为`gles`。微软主ELF摘要为3000558521bd2a69d27f7635a2f7ab19496202ebe2c129ba06074fd760b38e3b，原厂CLI脚本摘要为160a47a7a6a97c94b87eb614bc4f060d8d2252306a19122ee06159fff217c2e3，原程序及脚本保持。

主机验证：7项命令包装检查及25项配方检查通过，实际新包中的命令参数与两项payload摘要核验通过。发布包含368包、12个完整依赖合集、14下载入口；相对glycin-owner-r8-20261008仅code及共享入口数据包改变，其余366包及签名字节保持。运行验证预算为一轮应用中心正常启动、同一窗口项目树及源码、集成终端编译运行；不执行完整共享矩阵。Debug客户端已同签名覆盖安装，未清数据；18.6秒基础smoke通过。实际应用中心事务Completed，安装code1.140.0-6及入口包2.0.5-9，目录与已安装身份匹配。正常“打开”创建一个1500×1000的VS Code窗口，欢迎页、项目树及main.c语法高亮实际Surface通过；CLI由虚拟普通UID1000执行，版本、帮助及复用同一窗口打开项目退出0。集成Bash中通过实际键鼠操作执行make run，生成AArch64 ELF并输出Hello, SpatialStudio!及19 + 23 = 42，进程与窗口持续存活。用户要求按该接受配置收录，当前清单validation=verified，P6.3-024完成。

本地证据位于tmp/vscode-nosandbox，包含构建、发布、客户端生成、包内摘要和保留范围检查；临时功能素材限定为本轮创建的应用私有cache项目，验证结束后核对原素材摘要并精确清理；CLI脚本、帮助、设备日志及编译产物均删除。同一窗口已经出现用户扩展操作，保留当前VS Code窗口与扩展数据，未关闭或重开窗口。

运行证据：应用中心安装结果在tmp/vscode-nosandbox/center-install-9bb29d7c.json，CLI结果在同目录cli-result.log，终端实际ELF检查在terminal-elf.json，APK安装摘要在apk-install.json。欢迎页Surface见tmp/spatial-device-debug/20261008-215327-022857-capture，项目树与源码见20261008-215751-835911-capture，终端编译及执行输出见20261008-220850-117544-capture。实际Android Surface像素与头显最终合成分别判断；扩展市场现场已显示内容，但未验证Remote-SSH连接、扩展调试、GPU性能、长稳或完整Electron内部隔离。

自动按键验证须在一次ADB传输中连续提交同一按键的按下与释放；逐次跨WSL传输会拉长按住时间并触发重复输入。修正测试节奏后，同一终端的编译运行通过；没有为此修改产品键盘路径，也没有重开VS Code窗口。

本轮未安装或验收Android Release。用户可在正式keystore已配置的项目Linux环境中执行以下交接命令；换签卸载会清除rootfs、Linux home、已装应用及设置，先按现有备份流程保存数据。Release不启用Debug本地应用中心来源，这些命令的静态smoke只断言targetSdk/ABI及无probe、非DEBUGGABLE，不能替代VS Code的Release来源准备、重新安装、实际功能或头显目视。

```bash
source tools/activate-host.sh
(cd SpatialStudio && GRADLE_USER_HOME="$PWD/../tools/gradle-home" bash ./gradlew -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.14.json assembleRelease --console=plain)
scripts/install-linux.sh --configuration Release --allow-data-reset
scripts/smoke-device-linux.sh --configuration Release --loop-count 1
```

## VS Code 正常命令的额外提示

用户报告Debug1.0.14、code1.140.0-6下运行`code .`显示`/proc/version`权限错误，以及use-gl、use-angle、disable-features未知参数提示。已直接核对锁定官方Deb中的shell入口与cli.js：前者只为检测WSL读取宿主受限文件，后者选项表缺少三项实际传给Chromium的字符串选项；正常GUI入口绕过CLI解析，因此不显示这组提示。权限拒绝不是PRoot文件翻译错误，CLI提示也不证明Electron拒绝了参数。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：使用真实uname信息代替受限文件 | 普通应用UID不能读取宿主内核版本文件 |
| PRoot | 不改：不全局伪造内核版本或权限 | 此读取只服务于应用自身WSL检测 |
| Linux公共环境 | 不改：包与依赖不缺失 | 原CLI已能启动、显示并运行终端 |
| 共享平台 | 不改：保持既有显示参数及窗口路径 | 误报来自CLI参数表，不是GPU执行错误 |
| 应用自身 | 修复：替代WSL信息来源并补齐选项类型 | 已定位两个具体CLI文本片段 |

参数传递链为用户`code .`→受管`/usr/bin/code`补默认参数→微软shell脚本→Electron以ELECTRON_RUN_AS_NODE运行cli.js→CLI以原始argv启动Electron GUI→Chromium解释显示开关。use-gl=angle选择ANGLE，use-angle=gles选择其OpenGL ES后端，disable-features=Vulkan禁用Chromium的Vulkan功能；最后一项不关闭Guest Zink→Turnip底层Vulkan。

候选code1.140.0-7仅对两个厂商文本文件作锁定修订：WSL检测改为`uname -r -v | grep -qi Microsoft`，保持确认、root保护和远程CLI流程；cli.js已知参数表补齐三个string选项，继续保留原始argv转发、未知参数及空值提示。补丁与原始/结果文件SHA256均锁定，主ELF保持3000558521bd2a69d27f7635a2f7ab19496202ebe2c129ba06074fd760b38e3b；不使用stderr过滤或全局/proc版本替身。

2026-10-09主机11项厂商入口/补丁检查及25项配方检查通过。完整签名发布vscode-cli-clean-r7-20261008包含368包、12合集和14下载入口；相对修订6仅code及共享入口包变化，其余366包和签名字节保持。新包仅改变两项文本，其余2601个文件字节保持。设备Debug客户端1.0.15的数据已与清单匹配，本轮未重复安装APK或清数据；实际应用中心签名更新为Completed、reindexFailed=false，已安装code1.140.0-7及入口包2.0.5-10。安装期间观测过本地包文件缺失和无事务的遗留数据库锁；确认包服务Idle、无pacman进程且无恢复标记后仅清理该孤立锁，正常签名更新通过，未以该恢复宣称公共包管理缺陷已修。

真实虚拟普通UID1000执行版本、帮助、code .和复用源码命令，均退出0；版本/帮助stderr为0，正常启动与源码命令stdout/stderr均为0字节。故意未知参数仍输出一条116字节提示。设备三个文件摘要与版本锁一致，WSL检查使用真实uname，原内核权限及三项未知参数提示已消失。原沙箱降级仍按用户此前接受的配置执行，未增加保护降级或显示开关。

本轮完整矩阵0次，先执行一次CLI启动；进程重启打断画面采集后仅补一次源码窗口，不重复版本/帮助检查，最多同时一个VS Code测试窗口。两次均有1500×1000的原生与Host出窗请求，采集时当前进程均无Linux Surface；Android前台为PICO互联StreamingGameActivity，期间Host进程两次重启。当前证据不能确定重启与串流、并发诊断或应用自身的因果关系，不把无提示、进程或逻辑出窗当作实际画面通过。达到两次停止线后不再追加开窗，图形画面与头显复验待合适设备状态下完成；旧修订6的项目/集成终端证据仅适用于其记录范围。

## 鼠标滚轮8单位与原版imv测试

2026-10-09按用户要求把公共鼠标滚轮连续距离从48改为8，轴符号保持转换，分数格不设下限，触摸板分支独立。Native同步按8连续单位换算一格120的v120计数；这项调整不保证使用格数的应用同步减速，极小分数的整数舍入仍未解决。协议依据为[Wayland指针轴说明](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_pointer)；上游没有规定一格必须为8，该值是本次用户指定的试用策略。

imv使用5.0.1-4、配方5.0.1-audit1，版本锁与构建回执的patches均为空。固定源码归档SHA-256为8949c1df4b933b1d324e02ce49f1834a4b73dd25fa8103579e0ed105149e080e；构建源码目录中的imv.c、viewport.c及wl_window.c与归档逐字节一致，未应用0.05鼠标缩放补偿。内部签名包SHA-256为29f01f9c16a57b3c29e4413dd2163fa122806f735e116b5b52f9cc25814c06b2；设备imv-wayland SHA-256为2afbe18f1c28864a677f1ee7c764e14925677e774144b34b24093a2b1867c1f2，与无补丁制品一致。无需生成新包或覆盖已发布字节。

最终Debug客户端选择1.0.15，使用本地testing供给vscode-cli-clean-r7-20261008；APK SHA-256为5d7e16a0dbb795b92def3e5a520e32f544a6844a0d2a24e5111ba5ffd1194276，安装后再次核对一致。保留原有9个Host媒体库，APK中的媒体字节与冻结的现有产物一致。窗口模块64项测试、模块边界及Debug构建通过；全库Rust格式检查存在其它既有改动的格式差异，本轮两处轴换算按格式器建议调整。覆盖安装未清数据，最终22.1秒基础smoke通过，rootfs/overlay仍READY。无补丁imv经应用中心完整签名重装事务返回Completed、已安装且索引成功；棋盘渐变测试图已按单文件方式上传。

动态验证未通过：当前应用中心空入口及显式测试图片启动均未取得有效图片Surface。最终Debug的显式图片启动已创建Wayland顶层，并收到Host的container_opened；45秒内当前Surface列表仍为空，未采集实际图片像素。清理时出现Android后台UID拒绝服务，测试脚本恢复前台后补一次检查，仍没有有效图片Surface；不能把后台拒绝、并行换装或启动的Command:TimedOut单独认定为图形故障根因。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 待查：区分后台限制与内容Activity未建Surface | 已创建容器，但当前Surface列表为空 |
| PRoot | 不改：没有错误系统调用或权限拒绝证据 | Guest已连接Wayland并创建顶层 |
| Linux公共环境 | 不改：保留无补丁签名包及原配置 | 实际二进制与原始构建摘要一致 |
| 共享平台 | 待查：核对容器请求至Activity的当前链路 | 请求成功不能代替实际Surface |
| 应用自身 | 不改：不恢复鼠标缩放补偿 | 公共滚轮参数已按请求修改 |

达到本轮停止线后结束补测；普通文本滚动未执行，整格/分数缩放、实体鼠标手感及完整输入Gate仍未验证。imv保持unverified，未证明可用或图片问题已解决；头显与Release未验，Release不在本轮范围。

本轮证据位于忽略的tmp/wheel8-imv/，包含独立测试APK、构建/安装回执、上游源码与字节码比对、当前窗口快照和启动日志。所有ADB调用经过scripts/adb-linux.sh；已对本轮两个测试顶层的精确WindowId请求正常关闭及显式强制停止，日志确认客户端断连，首个测试peer已退出；不处理其它任务的窗口。未使用的自有长文本夹具已按摘要核对后从设备与本地删除，保留已上传的标准棋盘测试图供后续测试。

## VS Code 视频解码路径现场监控

2026-10-12用户在已打开的VS Code内播放测试视频，报告整体流畅但画面和音频偶发卡顿。本轮只读监控现有窗口、进程、日志、库映射及Android媒体资源，不开测试窗口、不改变启动参数、不重启应用、不替换媒体库。设备固件20260929123621，已安装APK为DEBUGGABLE、targetSdk36；实际包数据库确认code1.140.0-7。当前VS Code窗口Surface1800×1125有效，窗口peer为5049，Host为13763；用户播放期间出现包含Media和VideoFrameCompo线程的媒体renderer10702。

当前播放没有使用共享Android硬解桥，运行证据指向软件解码：媒体renderer10702和GPU进程5524实际映射libffmpeg.so的SHA256均为24cba20c9c2b0ed6ef059313a22f22ff912e1dacf19ef845d198d03fe0934888，与原厂供给库一致；当前会话s-5a9d67db-0107-41f0-8b6d-bcd6a4187e90没有guest_codec_open等codec事件。可读的Android媒体资源管理器快照没有上述进程、当前Host或项目包的codec资源；两个Guest进程分别有32/19个可读FD链接，均无video/DRM/KGSL设备。GPU进程曾加载libva，但加载库不等于成功建立硬解会话。没有直接取得Electron内嵌媒体的decoderName或视频codec属性，不将具体FFmpegVideoDecoder、VPx等名称写成已实测；不以CPU负载或画面流畅程度单独判断软硬解。

同一播放区间，媒体renderer在30秒墙钟内累计47秒CPU时间；Host窗口实际走L0，30秒附近样本包含517次frame_presented，Host渲染P50/P95/最大为6.687/21.825/32.656毫秒。这是窗口提交和Host渲染耗时，包含视频及界面更新，不能称为视频独立帧率、解码吞吐或头显光学FPS；软件解码、页面软件绘制与音频偶发卡顿的具体因果仍待定位。当前应用没有现成远程媒体调试端口，本轮未为读取帧率重启或改造用户应用。

用户进一步确认：视频暂停或关闭后拖动页面分割线仍卡顿，视频解码不是该故障的必要触发条件。当前主程序请求ANGLE/gles，但GPU进程5524实际参数包含--use-gl=disabled及--type=gpu-process，与本次启动EGL初始化失败、后续L0输出一致；普通窗口Host GPU呈现不能证明应用自身在GPU绘制。窗口受管scale=1.25、整数输出buffer_scale=2，未取得应用实际DPR，不将输出整数密度直接等同客户端绘制密度。固定VS Code源码的[Sash鼠标移动](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/base/browser/ui/sash/sash.ts)、[SplitView尺寸布局](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/base/browser/ui/splitview/splitview.ts)和[编辑器组布局](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/workbench/browser/parts/editor/editorGroupView.ts)说明拖动持续触发布局及编辑器更新；当前软件绘制是首要优化候选，但没有拖拽专属主线程/栅格化trace，尚不能认定唯一瓶颈或按名称修改输入。UTC11:42:21前60秒没有有效抓取态pointer_motion样本，13次窗口提交的Host P95约4.923毫秒不作为拖拽性能证据；输入排队、PRoot和应用布局责任仍待分段定位。优先评估[共享GPU候选](electron-performance-adaptation.md#候选一原厂-electron-的-wayland-egl-gpu-路径)，不把视频硬解或降低全局清晰度当作分割线修复。

预检回读另发现较早一轮VS Code2322在UTC11:21:30.742939报告Fatal Wayland communication error，约13毫秒后共享会话报告guest control socket closed；随后恢复的当前Host和会话分别核对，不将旧故障归为本次持续播放崩溃。监控还记录到派生进程退出，未取得它们异常崩溃的证据；应用崩溃根因、音频缓冲及长稳未证。原始有界脱敏证据位于忽略目录tmp/spatial-device-debug/的electron-monitor样本、baseline-summary.json、decoder-evidence.json与splitter-evidence.json，不保存视频、文件正文、输入正文或原始命令行。监控进程只采集现存状态，Android Release不在范围。

## VS Code 集成终端字体诊断

2026-10-27用户报告宽体字复现并要求修正安装流程及补装当前环境。最终Debug（客户端清单1.0.46）、PICO OS6.2.0/Android16/API36、rootfs20260815已完成一次性Fontconfig标准规则迁移，34条链接及目标全部有效；普通UID1000的中英文匹配、实际字宽及VS Code1.140.0-7集成终端画面通过，`P6.3-024-I05`恢复已解决。APK SHA-256为`f6a04def6a567dbf716ca45ff6a940f202039d81af408aede970aa81e4007f38`，同签覆盖安装，dataReset=false；rootfs状态（含原安装时间）及rootfs/home目录inode前后一致。

根因是当前仍使用SHA-256为`9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`的旧冻结guest-base，归档的`etc/fonts/conf.d`只有README。10月9日已修设备及离线构建脚本，但冻结输入未包含此项调整，重新安装会复现；未取得VS Code主动删除规则的证据。此次修复前fontconfig2:2.18.3-2、DejaVu2.37+18+g9b5d1b2f-8、文泉驿0.2.0_beta-12的字体文件齐全，`zh_CN.UTF-8`的`monospace`及`Droid Sans Mono`误选比例字体Noto Sans CJK SC，C/en_US环境回退Adwaita Mono；显式DejaVu及Liberation等宽字体正常。

rootfs-manager新增`FontconfigDefaults`，在新安装READY前和已有环境会话启动前，由`ensureFontEnvironment`补齐包hook原本应生成的链接。从已安装的`usr/share/fontconfig/conf.default`读取清单，验证源、guest绝对/相对链接和祖先目录后，只创建缺少的`/etc/fonts/conf.d/<名称>`→`/usr/share/fontconfig/conf.default/<名称>`；已有规则、用户覆盖及禁用链接均保留。完成后原子写入`etc/fonts/.spatialstudio-defaults-v1`，之后不因用户主动删除某规则而重新启用。源缺失、目录重定向或标记无效则安装/启动失败，不吞错误。此项补偿属于离线环境初始化，后续包更新继续由正常hook管理，不改冻结归档及hash，不增加应用字体特例。机制对照设备已安装包的`40-fontconfig-config`及[Fontconfig配置手册](https://man.archlinux.org/man/fonts-conf.5.en)。

rootfs-manager59项、runtime-supervisor84项JVM测试及模块边界、Debug构建通过。新增覆盖旧布局补齐、已有guest绝对链接、保留自定义和禁用规则、完成后不重启用户禁用项、中断续补、源缺失/逃逸/目录重定向/标记链接拒绝，以及新安装READY前供给和失败阻断。新rootfs路径由实际RootfsManager安装状态机的假提取器测试覆盖；本轮没有清数据重新安装真机rootfs。

最终Debug在已有rootfs首次启动时自动生成34条规则，无手动推字体或执行fc-cache。C.UTF-8及en_US.UTF-8的`monospace`/`Droid Sans Mono`返回DejaVu Sans Mono，zh_CN.UTF-8返回文泉驿等宽微米黑。文泉驿该匹配的`spacing`字段为空，故不依赖该字段单独判等宽；通过FreeType在16px测量i/W/M/0/9，三种语言及三种字体请求的九组结果均为10px，原比例字体对照有不同字宽。默认终端字体设置下，独立VS Code测试profile实际输出的i/W/数字列尾对齐、中文正常，1500×1000 Surface截图SHA-256为`a8b7a9de492f3ab262d5a281d4a51592b26ab124474cf8f17d42d9109d0cb606`；未指定fontFamily、调整letterSpacing或更改用户现有profile来掩盖问题。原用户profile的现场设置及最终头显观感未单独验收，不扩大到应用整体、GPU或性能通过。

本轮完整矩阵0次，测试开闭1轮，同时测试窗口最多1个。安装后直接启动后台Service被Android拒绝，先从正常宿主入口进入前台后完成验证；初次仅按spacing元数据的诊断断言不适用文泉驿，改为实际glyph advance后通过；测试profile首启登录引导拦截快捷键，检查Surface后在同一窗口关闭引导，集成终端正常。测试窗口已正常关闭，自有profile、设备暂存和探针脚本已清理。忽略目录`tmp/vscode-font-20261027/`保留构建日志、before/after状态、`verified.json`、`gui-result.json`及`terminal.png`脱敏证据；不保存用户输入或文件正文。Android Release不在本轮范围。

10月9日的前次诊断也曾确认34条标准规则缺失，普通中文环境把monospace错误匹配到比例字体文泉驿微黑；设备调用原装hook补齐后，用户确认终端错位消失。离线delta只有基线ALPM数据库、没有ARM shell，宿主x86无法执行chroot安装hook；当时在构建脚本中补运行上游纯Bash规则生成步骤，未重建冻结资产。此历史修复范围不能替代上述当前Debug初始化及升级复验。

## SpatialStudio播放器4K60软硬解对照与默认内置

2026-10-10：目标设备PICO OS 6.2.0、Android 16/API 36，Debug客户端1.0.17同签名覆盖安装，未清除rootfs、home或应用数据；播放器1.0.0作为APK内置Host应用注册到应用中心“影音”，默认已安装，可离线直接打开，不依赖Linux可执行文件，也不伪造desktop Exec。下载项保持14入口/12合集；“全部”仍只汇总官方可下载入口。新播放器保持unverified，管理员确认和完整审核尚未完成。

素材为Big Buck Bunny/Sunflower原生H.264 High 3840×2160、60/1 fps、634.533333秒，CC BY 3.0；相对路径`videos/bbb-resolution-fps/bbb-source-2160p60.mp4`，155471534字节，SHA256 `c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6`，已单文件上传到Debug Linux home测试集。来源、准备与复现见[素材说明](../../test-cases/videos/bbb-resolution-fps/README.md)。

实验使用现有Host libmpv/OpenGL播放器，硬解设置`hwdec=mediacodec`并禁止静默软件解码回退，软件组设置`hwdec=no`；两组相同`vo=gpu`、`gpu-api=opengl`、`gpu-context=android`和BALANCED呈现配置，从源视频30秒处开始，预热5秒，采样约30秒，各3次，以硬/软、软/硬、硬/软顺序串行执行。保留现有用户窗口，最多一个实验窗口，关闭后间隔5秒；这是Host视频输出探针，不是Guest标准硬解适配器验收。

|样本|硬解GPU输出更新fps|软件解码GPU输出更新fps|
|---|---:|---:|
|1|59.9821|7.9981|
|2|60.0073|7.9998|
|3|59.9914|7.9937|
|中位数|59.9914|7.9981|

两组实际`currentVo=gpu`，硬解`hwdecApi=mediacodec`，软件组为`no`，错误和意外回退均为0；系统codec记录观察到`c2.qti.avc.decoder`。六个样本的热状态均为Severe（3），电池温度45.0°C。此环境中GPU输出更新率中位数提高约7.50倍，证明设备原生硬解链路对本素材有明显收益；差异包含解码和帧交付/拷贝路径，不能解释为GPU计算性能提高7.50倍。

指标使用单调时间内TextureView接收GPU输出的`surfaceUpdates`增量，不能等同独立视频帧、完整解码帧数或头显光学帧率。两组decoder/VO报告丢帧均为0，但软件组仅约8次更新/秒，故这些丢帧计数不能用于宣称完整60帧播放。未证明冷机性能、功耗、长时间稳定性、其它编码格式、全部PICO环境共存或头显最终合成。Chromium源码与启动契约未变，结果不证明Chromium或Guest VA-API/V4L2/DRM接口可获得60 fps，也不证明私有CPU帧桥能保持该性能。

最终应用中心正常入口打开媒体库，实际点击选择该视频后播放，日志确认3840×2160、mediacodec与GPU输出，无错误/回退；正常入口约30秒区间为59.9944次更新/秒。暂停帧从实际TextureView抓取，参考帧相关系数0.999975、RGB MAE 0.318，视频画面有效；布局截图不包含TextureView内容，不能把其黑色占位当作真实黑帧。外框与内容角透明检查通过，未替代最终头显目视验收。选定媒体路径保存到Activity实例状态，最终构建通过、同签名覆盖安装并再次由应用中心选片播放，确认mediacodec/GPU和有效输出；实例状态恢复的完整动态矩阵未验。

复现入口`python3 scripts/video_decode_ab.py --seconds 30 --samples 3`；本次原始证据保存在不入库的`tmp/video-decode-ab/run/`，正常入口与实际帧证据在同级目录。程序拒绝错误后端、静默回退、计数重置和采样期间Surface重建。实验窗口已精确关闭，设备临时抓帧已清理，4K素材保留供用户使用。构建复用与现有签名目录匹配的冻结guest-base资产，未部署另项Fontconfig新资产，构建后恢复该项已生成资产供后续任务使用；模块单测、窗口契约、模块边界和目录生成检查通过。Android Release不在本轮范围。

接口语义参考[mpv官方手册](https://mpv.io/manual/stable/)及[Android MediaCodecInfo](https://developer.android.com/reference/android/media/MediaCodecInfo)，官方接口支持说明与上述目标设备运行事实分别判断。

## Linux标准硬解首轮实施与Guest出帧

2026-10-10按照P6-019实施最小探针，使用当前已安装Debug客户端1.0.17、单PRoot与原有codec-bridge v1，不换装APK、不修改Chromium或其它应用、不创建空间窗口，也不关闭用户窗口。采用临时AArch64 glibc C程序，经RuntimeProbeService结构化argv由真实Guest进程运行；工具链接现有Moonlight私有FFmpeg9.0.2及真实h264_spatial后端，属于私有协议功能验证，不是标准消费者验收或新通用驱动交付。

程序在Android `untrusted_app` 域内运行，Guest逻辑UID1000不等于新增宿主权限。真实open结果为`/dev/cuse` ENOENT（2），`/dev/fuse`、`/dev/video0`及`/dev/dri/renderD128` EACCES（13）。run-as预查与真实Guest结果分别判断，最终结论以实际进程为准；不从单次errno推断内核未编译V4L2/FUSE，也不推断所有潜在虚拟设备方案不可能。

相同探针使用FFmpeg9.0.2已有标准`h264_v4l2m2m`后端初始化固定H.264素材，返回`decoder_open=-13`、Permission denied，未成功配置解码器。它证明当前真实设备合同不能被该标准客户端直接消费，不证明整个Host-backed接口永远不可实现；对应官方Chromium还需要其已记录的GPU帧池/DRM导入合同。仅加入VA-API驱动不能服务关闭该后端的固定官方包。

私有链路输入为[原生4K60素材](../../test-cases/videos/bbb-resolution-fps/README.md)，SHA256 `c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6`。从30秒处向前seek到关键帧，丢弃30秒前输出，再预热300个视频帧，采集1800帧。真实Host事件为`c2.qti.avc.decoder.low_latency`、hardware=true、3840×2160、cpu_yuv_copy；最终连接释放事件2254帧包含关键帧预滚与预热，不能把其与采样1800帧相加。

|指标|首轮功能样本|范围|
|---|---:|---|
|Guest采样交付帧|1800|真实I420 AVFrame，3840×2160|
|采样墙钟|26.631066秒|预滚及300帧预热不计入|
|解码与CPU交付吞吐|67.590235帧/秒|无播放限速、无GPU上传或显示|
|PTS跨度|29.983333秒|1800帧，零相邻重复、零倒退|
|GPU/头显呈现|未测试|不能继承原生播放器或共享GPU成绩|

此为一个约30秒视频片段的功能/吞吐探针，非三样本standard基准，也未满足规划中60秒端到端GPU呈现验收。初筛曾包含关键帧预滚，结果300个采样帧/6.806713秒不能用于稳态比较；预热后样本按正确边界单独记录。热状态Severe（3）、电池温度45.0°C，不推断冷机或长稳性能。硬件帧已跨Bionic/glibc进入Linux，CPU复制并非必然无法达到60帧交付，但剩余GPU上传/格式转换和标准接口开销尚未计入。

独立内容检查取得源码时间35秒、PTS2100000、timebase1/60000的一张3840×2160实际硬解亮度图；用固定FFmpeg7.0.2对相同源时刻`extractplanes=y`生成参考图。8294400个像素逐像素一致，亮度MAE=0、最大差=0、相关系数1.0；只证明该帧亮度平面，未核验色度、GPU画面或头显合成。单帧抓取输出的速率不属于性能样本，首次主机取回参数错误的无效抓帧记录保留，修正后仅补一个有效帧。

本轮结论：第一关的当前真实V4L2设备及Chromium GPU合同受限；第二关证明私有CPU路径真实出帧及短片段交付吞吐，GPU呈现部分仍未通过；第三至第五关未实施，不将现有h264_spatial补丁称作通用Linux标准硬解。当前不安装未经验证的libva/V4L2/DRM替身，不创建设备节点、不改宿主保护、不降低素材规格，也不以复制共享内存冒充dma-buf。真正的平台设备兼容层与合法图像导入需要独立机制证据，不能由上述设备访问失败直接判定已实现或绝对不可行。

原始结果、输出图像、构建日志和探针输入摘要位于不入库的`tmp/linux-codec-plan/`；复现类别为固定FFmpeg标准后端初始化、私有Host协议出帧和指定源时刻亮度对照，临时probe不是产品命令。自建Guest程序与抓帧已精确清理，Host连接均peer_closed正常释放，本地临时源码/程序及构建入口按停止线删除；4K源素材及既有应用不变。没有交付新标准驱动或改变应用审核状态，Android Release不在本轮范围。下一步边界见[标准硬解规划](linux-standard-video-decode-plan.md)。


## 用户态V4L2队列与真实dma-buf消费

2026-10-10在当前已安装Debug客户端1.0.17、Android 16/API36、PICO OS6.2.0上实施[用户态队列候选](../../native/v4l2-codec/README.md)，未换装APK、修改Chromium源码或安装包。单PRoot、单Smithay保持；测试使用自行编译的glibc Linux视频消费者，FFmpeg9.0.2只负责MP4解复用和h264_mp4toannexb，不使用h264_spatial或FFmpeg解码器。适配库直接连接真实codec-bridge v2，核验Host UID；主机mock合同检查通过，不能代替真机硬件证据。

消费者以V4L2结构执行OUTPUT/CAPTURE多平面协商、MMAP、QBUF/DQBUF和STREAMON/OFF；目前经显式sv4l2调用调度，没有/dev/video设备或普通系统调用接入。真实解码器为c2.qti.avc.decoder.low_latency，输入为固定SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6的3840×2160 H.264 60fps素材，源30秒起点。Host CPU I420经socket交付后复制并转换到NV12，不能称为零拷贝。

当前真实Guest UID用O_RDWR打开/dev/dma_heap/system返回EACCES；O_RDONLY打开后DMA_HEAP_IOCTL_ALLOC请求O_RDWR缓冲成功，四个真实dma-buf可CPU映射。生产者使用DMA_BUF_IOCTL_SYNC写同步，VIDIOC_EXPBUF返回实际dma-buf FD；消费者按Chromium153队列导出的O_CLOEXEC方式取得FD，将NV12两色彩平面同FD/不同offset及pitch交给EGL_LINUX_DMA_BUF_EXT，再用external texture绘制。GPU fence等待完成后才重新QBUF，失败不回退CPU纹理上传。没有创建伪设备、memfd冒充dma-buf或改变宿主保护。该成功是Guest EGL图像导入，不改变既有Guest→Host L2/G4受限结论。

|样本|交付帧|GPU交换|首交换后墙钟|GPU交换速率|源PTS跨度|
|---|---:|---:|---:|---:|---:|
|CPU纹理上传诊断30秒|1807|1804|29.890364秒|60.320444次/秒|30.050000秒|
|真实dma-buf/EGL功能30秒，含抓帧|1688|1686|29.918098秒|56.320426次/秒|28.083333秒|
|真实dma-buf/EGL最终60秒，无抓帧|3268|3265|59.995797秒|54.403811次/秒|54.400000秒|

各组均零相邻重复及倒退PTS；输入提交包含关键帧预滚，不能与交付或交换数混用。交换计数在Wayland frame callback及GPU fence完成后增加，速率采用交换数减一除首交换后墙钟，既非完整解码吞吐也非头显光学帧率。最后样本提交3450个包，60秒墙钟仅推进54.4秒内容，功能可行但未达到实时4K60及规划至少59fps目标；不能当作源帧丢失率已通过。三组是不同边界的单功能样本，没有三样本交错统计，差值不能独自定位性能瓶颈。最终热状态Severe（3）、电池44.0°C，不证明冷机、长稳或其它PICO环境共存性能。

图形路径为Zink→Turnip，真实GL_RENDERER为zink Vulkan1.4 Adreno840；EGL导入扩展存在且四张真实图像创建成功。30秒功能检查取得1920×1080 GPU首帧读回及2151×1210 Android Surface PixelCopy，均目视核对为正确视频内容、颜色正常；后者来自实际窗口而非仅Bundle/JNI传参。60秒最终检查省略GPU readback/PixelCopy，保留同一真实消费路径；不是头显目视验收。原始构建、帧、窗口及结果保存在不入库tmp/v4l2-codec与本轮tmp/spatial-device-debug抓帧目录。

固定版本合同核对来源为[Chromium153 V4L2队列](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_queue.cc)、[Linux EXPBUF](https://docs.kernel.org/userspace-api/media/v4l/vidioc-expbuf.html)及[Linux6.12 dma-heap自测](https://github.com/torvalds/linux/blob/v6.12/tools/testing/selftests/dmabuf-heaps/dmabuf-heap.c)；官方结构及接口与上述UID上的实际结果分开判断。自行编译消费者使用相同队列与dma-buf/EGL消费形式，但未覆盖Chromium完整stateful状态机、GPU初始化或帧池路径，不能称为未修改的标准应用已经可用。

此显式库样本尚未覆盖普通设备发现及open/ioctl/mmap/poll、跨进程FD、source-change、完整drain/flush/seek和分辨率变化；最新分队列释放、普通libc调用与标准FFmpeg证据见[后续标准消费检查](#普通libc调用与ffmpeg标准后端硬解)。导出FD访问模式合同仍未补齐。最终加入非有限范围颜色拒绝及资源清理后，补一个5秒受影响路径smoke：四个真实dma-buf/EGL图像创建，297次交换、零PTS重复/倒退且无错误；短smoke不用于替换60秒性能结果。候选源码及构建入口保留供下一步实现；所有测试连接正常关闭，测试窗口自然退出，设备临时消费者、库及抓帧精确清理，4K素材与既有应用保留。P6-019继续进行，Chromium审核与硬解状态不变，Android Release不在本轮范围。


## 普通libc调用与FFmpeg标准后端硬解

2026-10-10在现有Debug 1.0.17、Android 16/API36、PICO OS6.2.0上验证native/v4l2-codec的可选libc诊断入口。使用原有单PRoot/Smithay、官方Chromium153.0.8010.36-1与设备已安装的Arch FFmpeg 2:9.0.2-1；未改Chromium包、源码或启动配置，未换装APK。固定素材为既有BBB 3840×2160、60fps H.264，SHA256为c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6；本轮不新增素材或上架诊断程序，Android Release不在范围内。

可选libspatial-v4l2-posix.so仅在SPATIAL_V4L2_DIAGNOSTIC=1与LD_PRELOAD同时设置时为/dev/video-spatialstudio-decoder提供open/ioctl/mmap/poll调用；未创建内核设备节点或更改Guest默认环境。真实/dev在当前UID下opendir返回EACCES，诊断目录视图仅枚举自身逻辑入口，不改变宿主权限。逻辑FD内核载体为eventfd，raw ioctl仍返回ENOTTY；该机制是有界兼容实验，不是完整V4L2驱动，也不能自动被Chromium的数字/dev/videoN扫描发现。

本轮补齐独立OUTPUT/CAPTURE分配、REQBUFS(count=0)释放与新存储重分配、未知尺寸TRY_FMT的占位协商、带溢出检查的负PTS、STOP/drain及LAST/EPIPE、EOS订阅、五秒连接续期、同进程FD别名和混合poll。每open一个worker独占媒体IPC，socket收发与NV12转换期间释放队列锁，格式/释放/停止操作等待事务结束后再修改存储。fork前等待事务结束，子进程关闭继承的底层连接，对旧逻辑FD明确返回EOPNOTSUPP，须重新打开；本机mock另覆盖子进程重新打开后再次fork。未实现完整SOURCE_CHANGE、seek/分辨率变化、跨进程FD、raw系统调用或编码合同。

|检查|实际结果|证明范围|
|---|---|---|
|自编译标准libavcodec消费者|使用未修改h264_v4l2m2m，源30..35秒取得300帧NV12；PTS30000000..34983333微秒，重复/倒退均0，drain到EOF|标准FFmpeg后端经普通libc调用消费真实硬解|
|设备原版/usr/bin/ffmpeg|标准h264_v4l2m2m输出300帧，progress=end，单样本墙钟6.14秒|原版CLI可用；无GPU呈现，不作为4K60性能验收|
|缓冲与连接持有|第一帧持有16秒哈希不变；子进程退出后父进程继续，最终300帧及EOF通过|超过Host十五秒空闲租期仍正常续期，未提前复用持有帧|
|软件参考|源30秒首帧Y平面8294400像素与固定FFmpeg7.0.2软件参考逐字节相同，MAE=0、max=0|该素材亮度正确，不代表其它profile/色彩或所有帧|
|普通FD→GPU→实际Surface|四张真实dma-buf经EXPBUF/EGL导入，Zink/Turnip显示；1920×1080 GPU首帧及2151×1210 Android PixelCopy画面均正常|实际窗口内容成立，不替代头显光学验收或Guest→Host L2/G4|
|无抓帧60秒GPU检查|提交3121、交付2940、GPU交换2939；首交换后59.995159秒，48.970618fps，源时间推进48.966667秒；PTS重复/倒退均0|功能可行但低于实时4K60及至少59fps目标，未通过源丢失率Gate|

Host记录真实c2.qti.avc.decoder.low_latency且hardware=true。路径仍含Host I420交付与CPU I420→NV12复制，再写入实际system dma-heap缓冲；不是零拷贝。锁等待优化后原版CLI累计callerWaitMs为0.384，60秒GPU为7.712，worker累计57041.768毫秒；这些是不同执行区间累计量，不能直接相加或当作GPU耗时。热状态Severe（3），未做冷机三样本、其它PICO窗口/高质量环境共存、长稳或编码测试。

20秒画面检查包含PixelCopy及首帧读回，780次交换、39.19fps并出现约六秒停顿，仅作为功能取证；随后独立60秒禁用抓帧取得上表48.97fps。此前显式sv4l2消费者的54.40fps属于另一调用边界，不能把不同运行样本当作严格性能对照。GPU交换在Wayland回调及fence完成后计数，既不是码流包数，也不是头显光学帧率。成功的帧间PTS顺序不能独自证明源帧丢失率通过。

初始诊断已定位并修正：目录枚举受限、FFmpeg零尺寸TRY_FMT初始化、seek预滚的负PTS及媒体IPC持锁等待。修正后的标准消费者、原版CLI、持帧/fork及GPU路径实际复验通过；对未支持的格式、控制和真实权限继续返回错误，不隐藏软件回退。完整标准设备/stateful/GPU前置条件缺口见[候选模块合同](../../native/v4l2-codec/README.md)与[标准硬解规划](linux-standard-video-decode-plan.md)。

可复现入口为native/v4l2-codec/build-in-arch.sh与tests/run_device.py，命令见[构建与检查](../../native/v4l2-codec/README.md#构建与检查)。本机mock只证明队列/错误/生命周期合同，不证明硬件；真机standard --hold、stock、posix-gpu --surface和独立posix-gpu --seconds 60 --no-capture串行执行。原始日志与参考位于不入库tmp/v4l2-posix/device-final-source、device-stock-final、device-gpu-final、device-gpu-steady及对应帧比较文件；实际Surface位于本轮tmp/spatial-device-debug目录。测试连接和窗口已退出，设备临时库/消费者精确清理，既有素材、播放器和应用保留。

固定接口来源为[Linux stateful解码器规范](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html)、[Chromium153 V4L2设备发现](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_device.cc)及[FFmpeg上游V4L2后端](https://github.com/FFmpeg/FFmpeg/blob/n7.0.2/libavcodec/v4l2_m2m.c)，源码核对与目标设备结果分开。此阶段完成一个原版标准消费者的诊断接入，不代表GStreamer、原版Chromium、Linux编码或完整设备兼容已可用。P6-019与P6.3-010继续进行。


## 无root条件下的Chromium最小接入关口

2026-10-10按用户明确边界执行：单一SpatialStudio及其Guest、普通应用UID、无root、不改固件/内核/SELinux/设备权限、不改固定官方Chromium153.0.8010.36-1源码、包和启动契约。本轮先核对上游固定版本，再构建自编译无窗口消费者检查必要初始化接口；不安装APK、不运行Chromium或重复既有GPU/DRM拒绝检查，不把接口元数据检查当硬解性能或画面验收。当前Debug环境及上一节已验证FFmpeg硬解/GPU结果保持，Android Release不在范围内。

固定官方配方use_v4l2_codec=true、use_vaapi=false；对应media/base/decoder.cc在仅编译V4L2时选择该后端。media_switches.cc的Linux硬解总开关实际名称为AcceleratedVideoDecoder，在没有USE_VAAPI时默认关闭；GPU媒体客户端在该开关关闭时返回Unknown，不因适配器存在就自动启用。此为固定源码与配方判断，未在本轮执行原版二进制验证feature有效值，也未改变当前配置。编译存在、运行开关和可初始化/可呈现是不同条件。

V4L2Device与v4l2_utils枚举/dev/video0..255，按输入fourcc判断stateful：H264而非H264_SLICE可选择V4L2StatefulVideoDecoder。后者先S_FMT OUTPUT H264、width=height=0、sizeimage=4MiB（超过1080p），申请16个H.264输入槽并开启OUTPUT，再订阅SOURCE_CHANGE；驱动需从码流确定输出尺寸后通知。当前候选固定已知尺寸、四槽和EOS订阅只满足已验证FFmpeg用法，不满足这些初始化条件；不能把TRY_FMT零尺寸占位当作真正stateful初始化已实现。

新增tests/consumer_preflight.c只调用普通open/ioctl/close，使用候选自己的逻辑路径，不冒充Chromium数字设备发现。经build-in-arch.sh编译、tests/run_device.py --mode preflight在现有Debug实际运行；六项中两项支持、四项不支持，程序正常完成并输出initContract=UNSUPPORTED、chromiumExecuted=0、gpuVerified=0、hardwareDecoded=0。原始日志位于不入库tmp/v4l2-posix/device-preflight/preflight.log，Host codec事件为空，未创建解码会话或视频窗口；临时消费者与库已精确清理。

|必要初始化检查|实际结果|责任|
|---|---|---|
|M2M多平面/streaming及H264输入格式|支持|已有用户态队列合同|
|SOURCE_CHANGE订阅|EINVAL|候选未实现，属于可在应用内补的软件语义|
|零尺寸S_FMT OUTPUT|EINVAL|候选未实现码流驱动尺寸初始化，不能硬填素材尺寸|
|H264输入16槽|申请16返回4，未满足客户端最低数量|候选资源模型需重新核定预算；不是设备要求root|
|可见区域G_SELECTION/CROP|ENOTTY|候选未实现crop/selection及相应布局|
|CAPTURE DMABUF导入（可选路径）|EINVAL|候选仅MMAP；不据此断言所有Chromium路径必需该模式|

关键更正：Linux VideoDecoderPipeline::PickDecoderOutputFormat在V4L2未提供自定义allocator且有可直接呈现的输出格式时，可释放main_frame_pool并由解码器分配MMAP缓冲。故“Chromium总是必须先由GBM分配CAPTURE帧池”不成立；是否需要DMABUF导入取决于真实分支，不作为本轮强制扩展项。

当前NV12仍有独立呈现阻断：GPU媒体客户端在GL路径仅当supports_nv12_gl_native_pixmap为真才把NV12纳入直接可呈现格式，否则仅列AR24/BGR4；当前适配器只输出NV12。Wayland的SupportsNativePixmaps/IsFormatSupportedForTexturing依赖GBM设备，MaybeCreateGbmDevice要求可用drm_render_node_fd；既有目标设备证据为该节点访问被拒、Chromium窗口GPU初始化失败并使用软件呈现。CreateNativePixmapFromHandle的无GBM分支可以包裹已有dma-buf，但不能由此推导NV12 GL能力或实际SharedImage呈现成立。自行播放器直接EGL导入绕开了Chromium的格式选择合同，因此其真实GPU画面不能代替此条件。

本轮结论为当前NV12候选与固定官方包/现有启动契约尚不兼容，不宣称任何用户态方案绝对不可能。四项初始化缺口可以在SpatialStudio内实现，但仅补这些仍不能满足浏览器GPU格式条件；按第一关停止线，当前不扩展数字设备/syscall/跨进程FD中介、不以创建假设备、开启测试fake GBM或绕过保护取得成功。先有浏览器可呈现格式与真实GPU上下文的合法机制证据再推进Chromium专属必要合同；已经验证的FFmpeg标准诊断消费继续保留，不要求root或设备控制修改。GStreamer、VA-API、编码及更多格式不是此最小接入关口的必需任务。

固定一手来源为[Linux后端选择](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/decoder.cc)、[运行开关](https://github.com/chromium/chromium/blob/153.0.8010.36/media/base/media_switches.cc)、[GPU媒体客户端](https://github.com/chromium/chromium/blob/153.0.8010.36/media/mojo/services/gpu_mojo_media_client_linux.cc)、[stateful初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/v4l2/v4l2_stateful_video_decoder.cc)、[输出格式与MMAP分支](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/chromeos/video_decoder_pipeline.cc)、[Wayland格式支持](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)及[GBM初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_buffer_manager_gpu.cc)。下载至项目tmp/linux-codec-plan，contract-sources.json记录URL/SHA256；不复制上游源码入Git。stateful源码SHA256为b18de68f5f1fae37da5db74612fea17f6182db22046fa2e1fa9bdab1aefd0ac3，pipeline为0e43d78b9491354857f4beccddbbc30cfcd43544158d19ec62d3c3bc9914eae5，Wayland工厂为bfbfe57c74314fe66037860aa9618b35feb066aaf38c3d47e2964011d75ef4e8；源码合同与真机元数据、此前GPU事实及本轮未验证项分开记录。P6-019继续维护共享候选，Chromium硬解保持受限，应用审核不因本轮检查完成。


## 初始stateful硬解与SharedImage边界

2026-10-10～11在既有Debug 1.0.17、Android16/API36、PICO OS6.2.0及普通应用UID下继续实现公共V4L2候选；Chromium153.0.8010.36-1包、源码与启动配置未改，无root、不改系统权限/固件/内核、不换装APK，Android Release不在范围内。本轮数据流仍为Host真实MediaCodec→CPU I420→Guest NV12复制→实际dma-heap，GPU消费为既有Zink/Turnip→Wayland→Host Surface；没有新增零拷贝或Guest→Host L2/G4能力。

首先核对固定版本SharedImage工厂：shared_image_factory.cc仅在Ozone运行属性supports_native_pixmaps为真时注册OzoneImageBackingFactory；ozone_platform_wayland.cc在GPU侧由WaylandSurfaceFactory::SupportsNativePixmaps设置此属性，后者仍要求可用GBM且不是软件GL。CreateNativePixmapFromHandle能够包装已存在dma-buf不等于对应工厂已注册；GLTextureImageBackingFactory只接受EMPTY_BUFFER等自身合同，不能自动消费NATIVE_PIXMAP。故在当前浏览器软件窗口/无可用GBM情况下，单把NV12改成AR24/BGR4不能证明解决原版Chromium消费，不再做无依据的格式试错。来源为[SharedImage工厂注册](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/shared_image_factory.cc)、[Wayland运行属性](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/ozone_platform_wayland.cc)、[GL纹理工厂](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/gl_texture_image_backing_factory.cc)与[Ozone图像导入](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/ozone_image_backing_factory.cc)。这是固定源码合同与既有GPU证据的组合判断，未在本轮运行Chromium验证新路径。

公共候选补齐上一关四项初始化缺口：OUTPUT允许H264 width=height=0，输入最多16槽、捕获最多8槽；有界解析单包内完整Annex-B SPS的8bit 4:2:0逐行可见尺寸以配置Host。真实首帧到达、长度/尺寸/色彩验证完成后，才设置CAPTURE格式并发布初始SOURCE_CHANGE；解析到SPS或创建codec不算事件成功。首帧独立存储，在消费者订阅事件、G_FMT/G_SELECTION及分配CAPTURE后交付，不因新映射覆盖而丢失。Host已经按真实Image crop收拢输出，Guest选择区域为实际紧密图像全幅；输入停止时丢弃内部待交付首帧。输出dma-heap只按请求的实际capture数量分配，输入虚拟映射上限64MiB、capture映射上限128MiB并保持资源有界。

新增h264_dimensions.c不执行软件解码，按[固定Chromium H264解析语义](https://github.com/chromium/chromium/blob/153.0.8010.36/media/parsers/h264_parser.cc)与[Linux stateful初始化](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html)核对宏块尺寸、4:2:0 crop、位深与逐行条件；未知/不支持的语法明确失败。跨包SPS、运行时分辨率变化、完整seek/flush恢复、其它色彩/profile、标准能力枚举及真实跨进程设备合同仍未完成。中途发现不同尺寸SPS返回ENOTSUP，不把旧帧布局冒充新配置。

新增tests/stateful_consumer.c仅用FFmpeg解复用与Annex-B过滤；设备配置、队列、poll和事件全部为普通libc/V4L2调用。它不从MP4填写设备宽高，也不调用sv4l2或私有解码器。以16个零尺寸OUTPUT槽启动，等待真实SOURCE_CHANGE，读取3840×2160 NV12与可见区域，再配置6个CAPTURE槽、检查源30..35秒300帧及LAST。最终真机为300帧、PTS30000000..34983333微秒、重复/倒退0、初始事件1次、drain=1，最终交付复验墙钟3.841860秒；这是含预滚的无GPU功能样本，不作为显示帧率。Host实际c2.qti.avc.decoder.low_latency、hardware=true，交付456帧包含预滚，最终peer_closed。

最终首帧Y平面8294400像素与固定FFmpeg7.0.2软件参考逐字节相同，MAE/max均0。原版设备/usr/bin/ffmpeg 2:9.0.2-1标准h264_v4l2m2m回归输出300帧、progress=end、无解码错误，CLI单样本墙钟3.92秒；不把CLI打印76fps当作GPU或光学帧率。既有普通POSIX混合poll、负PTS、FD别名、持有/续期、fork及释放重分配mock回归通过。独立构造SPS覆盖64×64、1920×1080裁切、3840×2160、4096×2160、拒绝高位深/隔行/非法尺寸/短输入及5000个有界随机输入，UBSan检查通过；这些主机结果不证明所有码流或真机1080p格式矩阵。

受影响GPU路径只开一个15秒功能窗口，四张真实dma-buf/EGL图像正常，922次交换、PTS重复/倒退0，首交换后14.881785秒、61.887736次/秒。该样本包含GPU首帧读回及Android Surface PixelCopy，仅作为功能证据；2151×1210实际Surface画面为正常BBB树木/草地、颜色正常，SHA256为6b681672b83242b3e1e37c9d58c4d0b14cff0db2bb7c03a203ee5ae2e3d6200f。GPU首帧1920×1080，实际GL_RENDERER为zink Vulkan1.4 Adreno840。源内容推进15.35秒，播放器按消费能力尽快提交，不代表影音时钟/音画同步已验；不是头显目视验收。

独立60秒无GPU读回/Surface抓帧样本完成3748次GPU交换，首交换后59.991631秒、62.458712次/秒，源内容推进62.45秒、相邻重复/倒退PTS均0；Host正常关闭，热状态Severe（3）。该单样本超过至少59次/秒阈值，但没有三样本、受控软硬解对照或影音时钟限速，不标记完整4K60性能验收通过，也不据此前48.97fps样本推断队列改动的独立收益。原始结果保存在不入库tmp/v4l2-posix/device-stateful-delivery、device-stateful-final、device-stock-stateful、device-gpu-stateful、device-gpu-stateful-steady，实际Surface位于本轮tmp/spatial-device-debug目录。无窗口硬解检查及两个GPU窗口串行完成，窗口自然关闭、最终窗口清单为空，临时消费者/库精确清理。构建与Debug入口见[候选模块](../../native/v4l2-codec/README.md)，新增stateful模式不进入应用供给或默认环境。原版Chromium硬解、设备/syscall/跨进程FD中介、SharedImage前置条件、长稳、头显与Release仍未通过，P6-019继续进行。


## 同FD播放恢复与标准控制查询

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下，以固定4K60 H.264素材验证公共适配器；没有root、权限/固件/内核改动、APK换装、Chromium修改或运行，Android Release不在范围内。设备与Host版本、CPU I420→NV12复制及诊断调用边界沿用上一节；本轮不创建视频窗口、不重复性能采样，也不把无窗口解码速度当GPU显示帧率。

按照[Linux stateful Seek合同](https://docs.kernel.org/userspace-api/media/v4l/dev-decoder.html#seek)，自编译普通libc/V4L2消费者新增--restart：同一FD先播放30秒起120帧，在仍有输入/捕获背压的状态停止OUTPUT及CAPTURE，保留16个输入和6个捕获映射；确认旧队列DQBUF均EAGAIN，重新排队捕获缓冲并恢复两条队列，再从40秒前的关键帧开始解码。消费者没有重开设备、重新分配映射或调用私有解码API；两队列停止后候选关闭旧Host连接，恢复时创建新的真实codec会话。它不证明仅停止OUTPUT而保持CAPTURE、非关键帧恢复、分辨率变化或跨进程generation合同。

候选新增VIDIOC_QUERYCTRL及VIDIOC_G_EXT_CTRLS，为已经实现的V4L2_CID_MIN_BUFFERS_FOR_CAPTURE提供统一只读整数值4；这是适配器固定队列要求，不是虚构Host硬件能力。支持当前值/默认值、用户控制类及单控制NEXT_CTRL枚举；批量读取先检查所有元素，失败不部分修改值，error_idx指出失败项。只读控制S_CTRL/S_EXT_CTRLS/TRY_EXT_CTRLS返回EACCES，未知项返回EINVAL，媒体request返回EACCES，批量上限128。未新增Host profile/level、尺寸范围或QUERY_EXT_CTRL能力声明。语义依据[扩展控制](https://docs.kernel.org/userspace-api/media/v4l/vidioc-g-ext-ctrls.html)与[控制枚举](https://docs.kernel.org/userspace-api/media/v4l/vidioc-queryctrl.html)；控制数组/指针仍属于显式libc诊断边界，不等于内核copy_from_user或全局设备实现。

最终构建一次无窗口复验：第一段120帧，PTS30000000..31983333微秒，未drain；第二段300帧，PTS40000000..44983333微秒，drain=1。两段相邻重复/倒退均0，只有初始SOURCE_CHANGE一次，旧槽清空、第二段无前一30..35秒内容，sameFd=1、retainedMappings=1。真实硬解器两次均c2.qti.avc.decoder.low_latency；第一段墙钟2.357075秒、第二段2.614671秒，不作性能指标。控制查询值4、批量原子拒绝、只读写入拒绝及request拒绝在同一实际消费会话验证。

第一段首帧与既有FFmpeg7.0.2的30秒软件参考一致；第二段首帧与项目Arch工具链FFmpeg n9.0.1的40秒软件参考一致。两张3840×2160 Y平面各8294400像素均逐字节相同，不声明色度/光学画面或新GPU Gate。显式队列主机mock、POSIX混合poll/FD别名/负PTS/续期/fork拒绝/重分配回归通过，新增控制检查覆盖批量错误、只读、默认值、NEXT_CTRL、过大数组及空指针；主机检查不证明硬件。

原始日志、Host事件及两张PGM位于不入库tmp/v4l2-posix/device-stateful-restart-final，软件参考位于tmp/v4l2-posix/reference-40s.pgm；设备临时消费者和库已精确清理，两次Host会话均结束，没有新增测试窗口。命令见[模块指南](../../native/v4l2-codec/README.md)。完整seek/flush、跨包SPS、运行时格式切换、标准设备/跨进程中介仍未完成，原版Chromium继续受SharedImage/GPU前置条件限制，P6-019保持进行中。


## 媒体FD替换与活动会话保留

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下继续实现公共libc诊断候选；不使用root、不改系统权限/内核/固件、不换装APK、不改或运行Chromium，Android Release不在本轮范围。窗口预算为0，一次最终自编译标准消费者用例，复用4K60固定素材和此前软件参考，不重跑GPU性能或窗口矩阵。

posix_diagnostic.c新增dup2/dup3媒体FD支持：由真实内核执行原子替换，注册表锁与fork_gate保护同进程别名发布；成功后增加源对象引用并移除目标旧引用，旧对象等待最后别名或在途调用完成后停止worker及释放Host连接。失败不修改注册表或目标；媒体→普通、媒体→媒体及普通→媒体均支持，普通FD路径继续实际内核行为。dup2同FD只验证存在、不改变CLOEXEC；dup3同FD/非O_CLOEXEC flag返回EINVAL，非法FD返回EBADF；新增别名需预留128项预算，满时返回EMFILE而保留目标，覆盖既有媒体别名不需要额外槽。dup/F_DUPFD/F_DUPFD_CLOEXEC同步到同一fork门，继承逻辑FD仍拒绝消费。合同核对[Linux v6.12原子FD替换实现](https://github.com/torvalds/linux/blob/v6.12/fs/file.c)；此来源不用于声称目标设备内核版本或raw syscall已被拦截。

主机mock覆盖：普通FD被媒体别名替换、媒体对象被另一媒体替换并释放、普通FD覆盖媒体后不再执行虚拟ioctl、两种CLOEXEC行为、同FD、非法源/flag、128别名满额与既有别名覆盖、失败保留目标、关闭源后继续使用队列。原有混合poll、负PTS、续期、EOS/LAST、fork拒绝及释放/重分配仍通过；这些检查不声明硬件或完整多线程FD竞态覆盖。直接系统调用、SCM_RIGHTS、exec继承和epoll保持原有不支持边界。

最终真机自编译stateful消费者在真实Host首帧到达并配置16个输入/6个捕获映射后，dup2到普通FD，关闭原描述符，再dup3到另一个尚未开codec的媒体对象并关闭中间FD。被覆盖对象释放有独立零调用计时摘要，实际Host解码会话继续；随后通过新FD取得源30秒起120帧，在途停止两队列并保留映射恢复至40秒段，取得300帧及LAST。输出dup2=1、dup3=1、sourceClosed=1、cloexec=1；两段PTS30000000..31983333及40000000..44983333微秒，相邻重复/倒退0，旧槽/旧段帧0、初始SOURCE_CHANGE一次。两次真实c2.qti.avc.decoder.low_latency均hardware=true，分别276/318帧包含预滚及背压，均peer_closed；别名替换没有额外创建硬解会话。

两段3840×2160首帧Y平面各8294400像素，与既有30秒/40秒FFmpeg软件参考逐字节一致。墙钟3.611149及4.029248秒只保存功能样本，不作为GPU帧率或独立性能对照；没有新增GPU窗口、实际Surface或头显证据。源码通过AArch64构建（共享GPU探针头保留原有三处unused警告）、诊断库与主机客户端-Werror、Python/Bash检查及TODO校验。

原始结果位于不入库tmp/v4l2-posix/device-aliases-final，含stateful.log、两张PGM、Host事件及热状态；设备临时消费者、库和产物已精确清理，Host会话均结束。复现入口为[模块指南](../../native/v4l2-codec/README.md)中的stateful --restart --aliases。本轮补齐同进程FD替换，仍是显式诊断入口；完整标准设备/跨进程中介、动态格式、完整seek与Chromium SharedImage/GPU前置条件继续开放，P6-019与P6.3-010未完成。


## 原版Chromium硬解实测与链接边界

2026-10-11在既有Debug1.0.17、Android16/API36、PICO OS6.2.0普通应用UID下直接核对官方Chromium153.0.8010.36-1；不使用root、不改权限/固件/内核、不换装APK或浏览器包，Android Release不在范围内。一次独立浏览器窗口，私有临时profile、本地固定4K60 H.264素材和CDP元数据采样；不重复此前标准消费者或GPU性能矩阵。

设备实际/usr/lib/chromium/chromium为325782488字节，SHA256为8dee915b6acdd643cdb4198666c29c96e5ffec0ba39bd3338be3d49884eddf13，与版本锁官方安装包中同一文件完全一致；安装包SHA256为9ce0132a90ab76641e79a8fc07207fde472daab51a1a2702e982f96a35dcf228。ELF中可见V4L2StatefulVideoDecoder/V4L2VideoDecoder标识，仅证明包含标识，不能独自证明后端已运行；固定ALARM配方use_vaapi=false、use_v4l2_codec=true保持有效。

独立诊断沿用原生Wayland、ANGLE/gles、disable-features=Vulkan和已接受no-sandbox，仅追加--enable-features=AcceleratedVideoDecoder,AcceleratedVideoDecodeLinuxGL请求硬解。不修改默认启动契约，不注入候选V4L2库；此检查定位GPU及平台解码选择前置条件，不是完整适配器接入测试。视频为既有bbb-source-2160p60.mp4，3840×2160、60fps、H.264 High；本地HTML静音自动播放并跳转30秒，素材SHA256为c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6。

CDP Media报告kVideoDecoderName=FFmpegVideoDecoder、kIsPlatformVideoDecoder=false；SystemInfo报告video_decode=disabled_software、gpu_compositing=disabled_software、opengl=disabled_off，videoDecoding能力列表为空，GL实现(gl=none,angle=none)。浏览器日志实际出现Failed to initialize drm render node handle、EGL_NOT_INITIALIZED及Exiting GPU process due to errors during initialization。auxAttributes中的inProcessGpu=true是浏览器实际回退状态，本轮未设置in-process-gpu或single-process。请求硬解功能并未让原版浏览器使用硬件解码。

12.009718秒采样期间视频时间31.832630→43.743481秒，totalVideoFrames增加715、droppedVideoFrames增加401，差值314约26.15次/秒；两次paused=false、error=null。该差值是浏览器视频质量计数中的未丢弃帧，不能当作实际GPU交换、光学显示或完整解码帧率。未取得本轮Android Surface PixelCopy或头显画面，不声明像素/GPU Gate；单样本也不是受控软硬解对照。

实际ELF DT_NEEDED没有libavcodec/libavformat/libavutil/libffmpeg，目录未发现独立FFmpeg库，动态符号中没有avcodec/avformat/avutil公开入口。由此，替换Guest系统FFmpeg或预加载其公开avcodec接口不能改变该浏览器嵌入媒体栈。设备补充只读查询因Android拒绝后台启动RuntimeProbeService而未完成，已精确清理临时文件；随后在本地从同一官方包提取二进制，重新确认其SHA256与设备一致，用readelf核对全部动态符号。OpenH264仅有WelsCreateSVCEncoder/WelsDestroySVCEncoder两个未定义导入，没有WelsCreateDecoder；不能通过替换该编码器依赖为浏览器视频解码增加入口。提取文件检查后删除，不重复开窗。

固定版本源码中FFmpegVideoDecoder按codec ID调用avcodec_find_decoder，并通过自身帧池及get_buffer2管理三平面输出；没有通用V4L2设备选择入口。Wayland DRM render-node初始化还调用drmGetVersion验证真实FD，不能仅把KGSL FD传给GBM作为等价DRM节点。MailboxVideoFrameConverter为DMABUF帧创建NativePixmap SharedImage；当前SharedImage注册前置条件与此前结论一致，没有通过换RGB或软件帧宣称原版V4L2硬解完成。

进一步核对固定版本WaylandSurfaceFactory：CreateNativePixmapFromHandle确实有无GBM时包装真实dma-buf的局部分支，但SupportsNativePixmaps仍要求GetGbmDevice非空，并对软件GL明确返回false；SharedImageFactory据此决定是否注册OzoneImageBackingFactory。因此，单看dma-buf导入函数存在或让SwiftShader能显示窗口，都不足以证明平台硬解帧可以实际进入浏览器SharedImage路径。该源码核对没有新增真机GPU通过证据。

官方核对：[WaylandSurfaceFactory](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/gpu/wayland_surface_factory.cc)、[SharedImageFactory](https://github.com/chromium/chromium/blob/153.0.8010.36/gpu/command_buffer/service/shared_image/shared_image_factory.cc)、[固定ALARM配方](https://github.com/archlinuxarm/PKGBUILDs/blob/3d45100a45e945ac14f0fbb0c6e67c5540f9e6c9/extra/chromium/PKGBUILD)、[FFmpegVideoDecoder](https://github.com/chromium/chromium/blob/153.0.8010.36/media/filters/ffmpeg_video_decoder.cc)、[DRM render-node初始化](https://github.com/chromium/chromium/blob/153.0.8010.36/ui/ozone/platform/wayland/common/drm_render_node_handle.cc)、[Mailbox帧转换](https://github.com/chromium/chromium/blob/153.0.8010.36/media/gpu/chromeos/mailbox_video_frame_converter.cc)。

| 层级 | 当前建议及依据 |
|---|---|
| Host | 保留现有UID权限；GPU初始化失败，禁止改设备控制。 |
| PRoot | 不伪造设备或成功；libc候选尚不能提供跨进程设备合同。 |
| Linux公共环境 | 系统FFmpeg已有硬解证据；替换它不能接管浏览器媒体栈。 |
| 共享平台 | 先寻找现有权限内真实NativePixmap/GPU路径，尚无完成证据。 |
| 应用 | 保持官方包及默认启动，平台硬解本次未生效。 |

原始installed.json、package-comparison.json、runtime-result.json、linkage.json及openh264-linkage.json保存在不入库tmp/chromium-standard-goal；浏览器正常退出、临时profile/HTML/设备脚本精确清理，最终Linux窗口清单为空。没有新产品代码或默认环境变更。P6-019与P6.3-010仍未完成；下一步须先解决合法GPU帧消费前置条件，继续补V4L2控制项或更换系统FFmpeg不能代替该证据。


## Chromium Host硬解源码候选

2026-10-11用户授权修改Chromium源码并使用专用服务器编译，本轮只做视频硬件解码。固定上游153.0.8010.36、commit507c6ee3e2f3b2ca0e660547e5b9ea4820c67f4c，0001新增Host v2/CPU帧后端，0002补Linux解码沙箱显式日志头；补丁及输入/结果hash检查通过。完整Wayland ARM64浏览器已编译成功（24路、关闭LTO/PGO/符号），ELF SHA256为69ce9e6894e9cbf04b24cc0b99dae0e82b98ab46734bb54bbf296994106480ac。独立POSIX客户端7项真实socket主机mock、正反补丁检查与ARM64后端编译证据保持；主机检查不能替代设备运行。

在当前Debug1.0.17、Android16/API36及普通应用UID下，将导出的独立运行目录部署到Linux用户home，并建立chromium-host-codec.desktop本地入口（“Chromium 硬解候选”，归其他应用），使用独立配置目录。归档与设备ELF摘要核验通过，应用中心正常打开该本地入口；官方pacman包153.0.8010.36-1、原入口及用户资料不变，未发布新签名供给、换装APK或进入Android Release。本轮属于源码候选的本地运行验证，不把用户目录部署记录成PackageService签名安装事务。

固定既有BBB H.264素材3840×2160/60fps（SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6）。浏览器Media域报告MediaCodecVideoDecoder、kIsPlatformVideoDecoder=true与3840×2160，Host guest_codec_open对应真实c2.qti.avc.decoder.low_latency、hardware=true、protocol_version=2及cpu_yuv_copy；同一会话关闭摘要记录1,704帧。暂停、seek到20秒及恢复播放均运行，未记录Media域错误；这证明Chromium源码候选实际消费了Host硬件解码，不能推导原版浏览器或通用Linux接口已支持。

自动测试时呈现检查未通过：启动结果Command:TimedOut不是成功回执；只读observe-windows报告PRESENT/registeredLinuxWindows=1，实际Surface列表为空，系统Activity快照没有本应用的Linux内容Activity，因此没有实际PixelCopy或头显画面证据。恢复应用前台后仍无Surface，具体原因待定位，不按应用名绕过PICO窗口合同，也不以视频元素可播放冒充空间窗口可用。自有测试窗口内30秒样本totalVideoFrames增加1,058、droppedVideoFrames增加777、requestVideoFrameCallback增加242（约8.07次/秒），视频时钟只前进18.02秒；这不是正常可见窗口的性能验收，既不能宣称60fps，也不能据此比较最终显示软硬解收益。CPU复制与软件合成限制继续存在，后续同条件软硬解对照与实际像素见下节；长稳及头显最终合成未验。

测试结束通过CDP关闭自有浏览器，删除临时ADB forward、调试端口参数、测试页面和本轮独立测试profile，保留运行目录及正常本地入口供用户使用；未关闭用户窗口或清除原Chromium资料。导出归档、摘要与原始证据仅保存在该应用workspace和项目tmp，补丁及复现入口见[源码候选](../../AppCenterServer/apps/chromium/patches/README.md)。P6.3-010-I05的当前供给与完成范围见[商城供给](#chromium特供版商城供给与硬解完成)，有效诊断见[分段诊断](#chromium硬解分段诊断与性能修复)；P6-019标准适配不因应用补丁完成。低延迟WebCodecs/WebRTC、加密、Main10/HDR、AV1、视频编码及浏览器窗口GPU未在本轮证明。

2026-10-11用户从头显打开本地候选后，只读当前窗口快照取得有效1971×1378 Android Surface，窗口身份为候选入口；最新同一浏览器渲染进程的Host日志再次记录真实c2.qti.avc.decoder.low_latency、1920×1080、hardware=true和protocol_version=2。此前自动测试时无Surface的状态已恢复，不改写当时样本；本次未干预用户网页、未抓取页面像素或完成同条件软硬解帧率对照，故不能宣称Chromium显示帧数提高或达到60fps。

## Chromium硬解分段诊断与性能修复

2026-10-11针对硬解消费路径性能低于软件解码的现象，用户授权编译媒体诊断版Chromium并在当前设备复验。本轮继续使用Debug1.0.17、普通应用UID、单PRoot/Smithay与既有BBB 3840×2160/60fps H.264；没有root、固件、权限或Android APK变更，Android Release不在本轮范围。固定Chromium153.0.8010.36源码与原GN配置不变，媒体/Viz trace及每2秒的有界累计诊断不记录页面内容或码流；不是将整浏览器改成低优化Debug构建。源码候选新增批量IPC、真实背压等待、8槽帧池及受控软件纹理缩放，未完成正式签名供给或管理员审核。

实际调用分段证明存在两处不同成本。r3旧传输有效出帧区间中，每帧接收约21.07ms、分配约7.16ms，约79.92次poll；批量头与先非阻塞读写、遇EAGAIN再等待将poll降至约14.49次，但仍需分配，因此仅改传输没有稳定播放收益。r4在最后VideoFrame所有者释放后才复用8槽I420内存，活跃2秒区间的接收中位11.20ms、分配约0.000285ms，旧路径分别约17.84ms及6.10ms；这些区间吞吐不等于整段实际60fps。回调排队约0.26ms、帧包装约0.035ms，没有证据支持将其列为主要瓶颈。所有权、generation、格式校验、Host两连接限制、超时、EOS与真实flush保持。

另一处独立瓶颈是Viz的SoftwareRenderer::DrawTextureQuad：原始4K纹理缩放到当前窗口，每次绘制约80～86ms；这发生在真实硬解之后，不能靠MediaCodec名称或额外解码速度消除。0003仅加trace；0004在显式SPATIAL_VIDEO_SOFTWARE_PRESCALE=1下，对边界精确的整数子区域、不透明、无颜色过滤且轴对齐缩小的BGRA纹理，先用libyuv双线性缩放至物理目标像素，再由Skia按像素对齐绘制。其它格式、非整数裁切、透明、颜色变换和旋转沿原路径。解码自然尺寸仍3840×2160，Android Surface仍1920×1080，不是降低源视频分辨率，也不是GPU/零拷贝。软件解码纹理实际高2178、可见高2160；最终实现对精确整数裁切提供同样缩放，避免仅优化完整硬解纹理造成不公平对照。官方依据：[软件绘制](https://github.com/chromium/chromium/blob/153.0.8010.36/components/viz/service/display/software_renderer.cc)、[媒体资源更新](https://github.com/chromium/chromium/blob/153.0.8010.36/media/renderers/video_resource_updater.cc)。

缩放像素改为受图像最后引用保护的有界所有权池。早期暂停黑帧与停更同时受空间可见性影响，不能仅以单点截图归因内存复用；最终采用SkData租约释放后才归还缓冲，避免依赖借用可变像素的生命周期。独立快照质量复验中，同一媒体时间戳20.000秒的暂停/seek画面取得真实1920×1080 PixelCopy，优化与原绘制的固定视频区域（x205..1715、y230..950）平均绝对差0.556/255、95%差≤1、99%差≤2、最大差4、PSNR50.37dB；目视内容、颜色与比例正常。最终r8直接写入8槽所有权池，由SkData::MakeWithProc的释放回调持有租约，RasterFromData发布不可变图像；最后引用释放后才复用，既省去二次复制又避免逐帧分配。质量结果覆盖本素材、时间戳和窗口尺寸，不能替代所有网页、格式、缩放或头显验收。

最终r8 ARM64 ELF SHA256为a193c517dc6e8eca3327c7ababf40bdf95e376bc901963e640c2ef094eeddfad，完整运行归档SHA256为42688406bbb2f181ae081445b07011923b4d60211ee1333650a56d12205f3837；完整增量编译、固定源码/补丁正反适用检查、设备ELF摘要通过。独立POSIX传输与内存池9项检查在快速及旧传输模式分别通过，覆盖完整12,441,600字节4K帧、分片与背压、8槽上限、指针复用、跨线程归还及最后所有者释放；主机测试不替代真机播放。

采样必须区分Android Surface存在、网页可见和PICO空间可见。实际日志记录focused=false、onstage=true、sighted=false、tier=0时，平台按既有Hidden合同停止帧回执；浏览器仍可解码及增加totalVideoFrames，但Viz的DrawAndSwap和视频回调可为0，PixelCopy重复最后画面。该行为未证明解码或缩放代码故障。未连续约束空间状态的早期对照只能作为分段定位线索，不能把计数中位数作为持续可见视频帧率。2026-10-11已核对官方全球英文索引（语料PICO OS6.1）及[WindowContainer状态](https://developer.picoxr.com/llmstxt/document/spatial/en/spatial-sdk_spatial-container_manage-windowcontainers_manage-the-lifecycle-and-state-of-a-windowcontainer.md)；官方定义焦点、完整入视野和部分入视野，不证明当前PICO OS6.2设备的具体时序，实际隐藏与回执以本轮日志为准。

最终性能实验仅在每个自有临时窗口使用当前Debug已有SET_VISIBILITY探针固定native合成回执为Focused，排除头显视线变化；官方、r8软件及r8硬解各3个30秒样本，r8关闭缩放优化另取1个控制样本，实际Surface1920×1080、viewport1536×721、同素材、同启动参数与预热。不改变产品可见性策略或后台节流，不伪造GPU/硬解；计数、media/viz trace及实际PixelCopy同时检查。每个条件finally执行UNPIN_VISIBILITY，正常运行恢复真实PICO状态。该对照属于固定回执节奏的Debug渲染实验，不是用户正常注视、其它空间窗口共存或头显最终显示验收。

| 条件 | 样本数 | 保留帧中位（fps） | 视频回调中位（次/秒） | 首样本Viz提交（次/秒） | 30秒视频时钟中位（秒） | Guest CPU中位（核） |
|---|---|---|---|---|---|---|
| 官方软解 | 3 | 25.70 | 34.36 | 26.13 | 29.99 | 2.30 |
| r8软解＋缩放池 | 3 | 50.46 | 48.16 | 47.52 | 29.99 | 2.41 |
| r8硬解＋原绘制 | 1 | 19.79 | 20.56 | 11.50 | 30.06 | 1.29 |
| r8硬解＋缩放池 | 3 | 49.15 | 53.72 | 48.16 | 30.02 | 1.24 |

硬解的真实后端为c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、Host v2/cpu_yuv_copy，同一测试解码会话累计7,522帧；Media域保持MediaCodecVideoDecoder与平台解码=true，没有回退或播放错误。官方及r8软件组为FFmpegVideoDecoder。单样本原绘制控制中，纹理绘制中位74.50ms、DrawAndSwap77.27ms；启用缩放池后，硬解纹理7.75ms/合成9.95ms，软件纹理7.62ms/合成9.72ms。单样本控制说明当前绘制成本，不能作为三样本中位或独立统计显著性。

对照证明修复绘制后，源码硬解候选的保留帧较官方约提高91.3%，但改版软解也明显改善；同r8硬解49.15与软解50.46fps接近，不证明硬解有显著独立显示帧率优势。硬解Guest CPU中位1.24核，软解2.41核，下降约48.5%；统计只包含PID集合稳定的Chromium进程，不含Android Host桥，不能据此宣称总系统功耗或CPU减半。全部热状态3；固定回执、顺序及未控制系统共存负载的限制保持。浏览器媒体保留帧/回调、Viz提交、Host GPU输出及头显最终显示是不同指标；尚未达到持续60fps、浏览器GPU或零拷贝Gate。

固定回执条件下，软硬解优化与原绘制同一20.000秒画面均取得实际PixelCopy，视频区域差异MAE0.556/255、PSNR50.37dB，95%≤1、99%≤2、最大4；截图检查色彩、比例和内容正常。官方、软件/硬件对照、原绘制控制均使用不同临时profile；结束精确撤销每个窗口的visibility pin并关闭自有浏览器，删除ADB forward、HTML及测试profile。

交付将现有chromium-host-codec.desktop（Chromium 硬解候选）指向r8，并显式设置SPATIAL_VIDEO_SOFTWARE_PRESCALE=1；用户既有r2配置目录和官方包/入口保留。通过该精确本地入口、独立测试profile再次取得真实4K画面与30秒播放，保留帧48.29fps、回调53.16次/秒；1280×720→1920×1080缩放、暂停/seek/恢复、实际视频进出全屏及PixelCopy通过。撤销诊断pin后重新显示同窗口，保留相同window/generation/peer/tag，正常5秒播放增加230次视频回调，证明正常可见路径仍更新；该短样本不充当长期性能或头显验收。交付入口没有诊断计数开关、CDP端口、测试URL或visibility pin。官方签名供给未替换，管理员确认、完整网页格式矩阵、长稳及头显验收开放。

本轮临时r3～r7运行目录与r3～r8诊断desktop入口已清理；应用中心只保留官方Chromium及既有Chromium硬解候选。r2运行目录保留作回退，用户配置未清除。最终自有测试窗口为空，全部visibility pin按对应windowId撤销；原始trace、采样、像素及构建归档保存在本应用workspace和项目tmp，不进入Git；公共源码锁与补丁按配方维护。


## Chromium B站实际视频播放诊断

2026-10-11用户以[指定B站视频](https://www.bilibili.com/video/BV13ehE6DE6L/)报告Chromium硬解候选1080P60播放及全屏卡顿。本轮使用Debug1.0.17、已部署r8、既有普通应用UID及单PRoot/Smithay；没有修改Chromium、Android APK、产品窗口策略或设备权限，Android Release不在本轮范围。候选入口仍指向r8并启用软件纹理缩放池，原用户配置保留；隔离登录配置副本仅在app私有目录用于测试，结束删除，没有导出凭据或用户配置。

未登录的新profile默认自动选择640×360；该次目视流畅不能证明1080P60表现，用户随后明确其卡顿来自应用中心Chromium硬解候选1080P60，并确认本轮新开1080P60窗口内目视流畅、点击全屏后明显卡顿。首次诊断中Guest控制连接关闭、会话FAILED/4006及Wayland通信错误使自有与原有浏览器窗口一起退出；该次没有有效完整帧率样本，不能归因硬解或诊断缓冲。原窗口不是测试脚本主动关闭。恢复时首次Guest重启出现字体默认配置不可用，随后重启Debug应用与会话恢复正常；没有清用户数据，退出根因仍未定位。

登录配置副本的初次正常30秒采样实际H.264/1920×1080、MediaCodecVideoDecoder、平台解码=true，保留帧51.94fps、视频requestVideoFrameCallback回调37.62次每秒，丢242帧，视频时钟前进30.04秒，缓存领先约70秒；普通可见性条件、页面负载及用户交互未固定，不能作为持续显示60fps。随后用户全屏交互与空间状态混入另一采样，末5秒回调降到约5.79次每秒；该段trace缓冲在约21秒填满，未覆盖末段，不用前段绘制耗时解释末段。后一次自动续播靠后内容的计数约30fps，退出全屏还触发其它视频连播，恢复段不能当作同视频对照。

最终停止线为一个自有窗口内固定同一片段的网页内/全屏各1个15秒采样：两组均seek到20秒、预热约5秒后测约25～40秒，实际输入计数约60fps，Surface2151×1183。只对该测试窗口使用既有Debug SET_VISIBILITY固定native回执Focused，排除空间注视节流；结束精确UNPIN_VISIBILITY，不改变产品可见性。页面视频CSS区域网页内862×485、全屏1721×890，devicePixelRatio均为2；包含图像缩放与回执诊断、Media/Viz trace和实际PixelCopy。该样本回答本页全屏的瓶颈，不是头显最终显示、长期稳定性或其它窗口共存Gate。

| 条件 | 输入计数（fps） | 保留帧（fps） | 视频回调（次/秒） | 丢帧 | 纹理绘制中位/P95（ms） | Viz绘制提交中位（ms） | 帧接收中位（ms） |
|---|---|---|---|---|---|---|---|
| 同片段网页内 | 60.01 | 56.36 | 50.13 | 55 | 3.43 / 4.45 | 5.99 | 0.308 |
| 同片段全屏 | 60.12 | 13.65 | 7.86 | 698 | 104.82 / 123.12 | 107.74 | 0.300 |

两组Media域均MediaCodecVideoDecoder、平台解码=true，H.264 high/BT709/未加密/1920×1080；Host对应真实c2.qti.avc.decoder.low_latency、hardware=true、v2/cpu_yuv_copy。每组视频时钟随约15秒墙钟正常前进，readyState=4，采样区间没有waiting或stalled，缓存领先约70秒，没有媒体错误；播放初始化/seek前的等待不计为采样区间网络卡顿。热状态3未改变，未测Host功耗，仍不证明系统全部成本。

已定位的主瓶颈在解码后的CPU纹理放大。r8的0004补丁显式要求destination宽、高都小于源子区域，网页内命中软件缩放池；全屏在DPR2下的物理绘制范围扩大并超过1080P源尺寸，两个缩小条件不再满足，PrescaleOpaqueTexture事件消失，原SoftwareRenderer::DrawTextureQuad回退成本从3.43升到104.82ms。60fps每帧预算16.67ms，当前全屏绘制明显超预算；帧接收中位约0.3ms及真实硬解证据不能消除该瓶颈。较早30fps片段同机制取得152.21ms绘制与3.19次每秒回调，说明不能把不同媒体区间混成一个性能值。先前BBB4K全屏仍是缩小、因此通过不覆盖本页1080P放大，全屏功能可用也不代表全屏性能通过。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留普通应用权限与当前CPU帧桥 | 真实QTI硬解可用，未具备通用GBM/DRM消费 |
| PRoot | 待查：单独保留首次会话退出问题 | 本轮没有定位退出原因，不能与全屏绘制混同 |
| Linux公共环境 | 不改：不调整全局DPI或降低视频清晰度 | 同片段网页内和全屏编码、解码器一致 |
| 共享平台 | 不改：保留实际窗口尺寸与可见性合同 | 固定native回执后仍复现昂贵纹理绘制 |
| 应用自身 | 修复：扩展受控纹理重采样覆盖放大 | 当前候选缩小条件使全屏回退原软件绘制 |

该结论解释已复现的全屏卡顿；用户此前普通网页内卡顿的完整状态没有保留，不能断言所有历史卡顿只有同一个原因，也不能将临时新进程较流畅归因重新登录、缓存或某个未控制因素。下一步针对通用纹理放大重采样补齐源码路径，维持源分辨率、颜色、比例和图像租约，再按本页同片段复验；本轮仅定位，尚未修复该项，不标应用审核或硬解/GPU性能完成。

证据为项目tmp中的本轮采样、trace、Host/native数值日志与PixelCopy；最终同片段目录diagnostic-20261011-183233，早期正常采样diagnostic-20261011-182621，30fps片段诊断diagnostic-20261011-182918。结束关闭自建浏览器，撤销所有测试visibility pin，移除临时ADB forward、测试profile及HTML，恢复精确原候选desktop并刷新应用目录；用户原配置和r8运行目录保留。真实PixelCopy全屏画面已检查，证明Android Surface内容与比例，不证明头显最终合成帧率。

2026-10-11用户再次反馈通过其他应用中的硬解候选正常入口打开，网页内仍比隔离诊断窗口卡顿，全屏也严重卡顿。只读复核当前desktop确实指向r8、启用SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，设备ELF摘要与交付一致；配置目录名称r2是保留的用户资料，不代表二进制版本r2。诊断与正常入口条件并不完全一致：正常入口使用原配置且历史首窗1971×1378，诊断使用配置副本、独立进程、2151×1183窗口及静音；最终对照额外固定Debug回执，不能替代正常入口性能验收。复核时当前没有有效Linux Surface，不能核实此前用户窗口的实际进程、环境、编码、回执与绘制分支；入口文件正确不证明全部运行消费已一致。下一次应在精确正常入口与原配置复现并核对实际进程及窗口几何，不清用户资料，也不把profile/缓存差异先当作根因。

## Chromium正常入口放大修复与r9交付

2026-10-11用户要求应用中心候选与诊断窗口实际能力一致，重新打开原窗口后，本轮在当前Debug1.0.17只读核实真实进程argv为r8、原r2用户配置，SPATIAL_VIDEO_SOFTWARE_PRESCALE=1与Host codec环境均存在，设备ELF摘要与r8交付一致。问题不是入口指向旧程序：原窗口Surface1971×1378、网页video区域1100×619 CSS像素、DPR2，约2200×1238纹理绘制已超过1080P源尺寸；原诊断窗口的862×485 CSS像素仍是缩小。实际原配置同片段trace证明r8网页内和全屏都没有命中缩放池，因而普通播放也卡。此结论替代“正常入口差异尚未定位”，不能将所有历史卡顿统一归因同一机制。

修复在Chromium共享Viz的0004补丁移除仅缩小条件，让相同受控不透明BGRA整数子区域、颜色约束和正向轴对齐变换使用libyuv双线性重采样完成放大、缩小或等尺寸输出。固定Chromium153.0.8010.36源码、Host解码后端、内存租约、原始不支持情形回退、4096×2160目标上限及8槽所有权池保持；没有降低视频源分辨率、强制修改用户窗口、全局DPI、后台可见性或保护配置。已核对固定源码中的libyuv ScaleARGBBilinearUp实现；补丁hash、正反适用及实际渲染池上限/租约/跨线程检查通过，服务器16项增量编译122.13秒完成ARM64链接与运行资源导出。

r9完整运行归档SHA256为8c6290f9329da87b0c76a9dcd4c7fca7031a332ed12a0e0f81ebb1e3cfef428e，ELF为8bf47bfce23785bfac632669f0263e2d2bd2692a29e89e8dd038789f06ff6f2d，设备安装后摘要匹配。现有chromium-host-codec.desktop从r8切至r9，原/home/spatialdesktop/.config/chromium-host-codec-r2用户配置、登录资料与安装的官方Chromium保留；r8运行目录留作回退，不创建新的应用卡片。

必要重启当前候选浏览器后，通过精确应用中心候选入口使用原用户配置、原1971×1378窗口、原声音设置，对指定B站H.264/1080P60同约25～40秒片段分别采样网页内和全屏各15秒；只临时附加本地CDP诊断端口，没有配置副本、强制静音、SET_VISIBILITY固定或窗口尺寸调整。采样前seek并预热，网络等待仅在seek初始化阶段，测量区间缓存充足、媒体时间随墙钟正常前进，没有媒体错误。r8/r9串行样本没有控制真实PICO注视和系统共存负载；r8记录普通/全屏末状态分别为可见性1/0，r9为2/2，保留帧与回调的前后差值不是严格受控统计增幅，绘制分支与每次成本有直接因果证据。

| 版本与状态 | 保留帧（fps） | 视频回调（次/秒） | 15秒丢帧 | 纹理绘制中位（ms） | Viz提交中位（ms） |
|---|---|---|---|---|---|
| r8原配置网页内 | 17.53 | 10.69 | 649 | 66.38 | 72.86 |
| r8原配置全屏 | 12.98 | 5.86 | 709 | 134.38 | 137.24 |
| r9原配置网页内 | 52.83 | 44.65 | 106 | 4.57 | 8.00 |
| r9原配置全屏 | 46.87 | 40.28 | 200 | 7.25 | 9.42 |

r9网页内与全屏均持续命中PrescaleOpaqueTexture，目标分别2200×1238及保持视频比例的全屏物理尺寸，证实实际消费者使用了新路径。Media域为MediaCodecVideoDecoder、平台解码=true、H.264 high/BT709/1920×1080；运行窗口与全屏实际PixelCopy已打开检查，视频内容、比例与颜色正常。目视检查不替代精确像素误差矩阵，也不宣称全部缩放/编码质量或头显最终显示通过。尚有丢帧，实际回调未达到稳定60fps；硬解、CPU纹理绘制、Viz提交与头显最终GPU显示不能混为一个指标。

原正常入口性能故障的昂贵放大回退已在最终Debug使用路径复验消除，P6.3-010-I06保留“已解决”摘要；完整应用审核、正式签名供给、持续60fps、GPU/零拷贝、其它格式、长稳与头显验收保持开放。结束恢复候选desktop为仅r9与既有优化开关/启动参数、原配置，不保留CDP端口、测试URL、强制静音或可见性固定；刷新应用目录并再次从正常入口打开，检查实际进程和环境，不清用户数据。临时HTML、ADB forward按本次归属删除，本轮没有Android Release或设备权限修改。

原配置前后证据分别为项目tmp的diagnostic-20261011-192208与diagnostic-20261011-192439，完整归档在应用workspace/diagnosis-r9/export，最终正常启动证据final-deployment-r9.json；机器信息与配置副本不入Git。

## Chromium r9剩余帧率与延迟分析

2026-10-11用户确认r9在小屏和全屏均很流畅，询问未稳定60fps的原因与继续优化价值。本轮复用最终原配置trace与样本，不开窗、不重启、不改源码或产品配置；仅分析已有数据，管理员反馈不自动完成供给、长稳或应用全部审核。证据为diagnostic-20261011-192439中的媒体/Viz trace、采样与新增latency-analysis.json。

| 分段指标 | 网页内 | 全屏 |
|---|---|---|
| 解码输出OnFrame频率（次/秒） | 60.08 | 60.31 |
| 解码输出相邻间隔P95（ms） | 56.33 | 55.91 |
| 视频软件资源创建中位/P95（ms） | 1.14 / 3.54 | 1.58 / 4.11 |
| 纹理绘制中位/P95（ms） | 4.57 / 5.70 | 7.25 / 8.54 |
| Viz绘制提交中位/P95（ms） | 8.00 / 10.37 | 9.42 / 11.16 |
| Viz提交频率，含网页UI（次/秒） | 56.49 | 47.80 |
| Viz相邻提交间隔中位/P95（ms） | 17.06 / 27.01 | 20.19 / 27.90 |
| 已采集的视频脚本回调频率（次/秒） | 44.65 | 40.28 |

硬解输出平均吞吐已约60fps，不能将剩余帧率直接归因为QTI解码器算力不足。60fps理想间隔16.67ms，现有软件合成的全屏相邻提交间隔约20.19ms、P95约27.90ms；平均单次绘制低于16.67ms并不保证整条流水线按时就绪。输出帧本身呈突发节奏，OnFrame相邻间隔中位8.53ms/P95约55.91ms，平均60fps不等于均匀60fps。这既可能来自码流重排、Host消费、IPC或线程调度，也可能与下游背压有关；trace没有贯通每个PTS的Host内部阶段，尚不能把这些候选归为某个已证明根因。

已证明的剩余成本主要在CPU帧消费与调度：Host出帧仍打包I420、socket传递、Guest建立软件视频资源并转换RGB，之后对全屏约3154×1774 BGRA纹理双线性放大、合成，再进入共享Host呈现。仅1080P60 I420帧有效数据约178MiB/s；全屏若达到60fps，仅目标BGRA写入约1.25GiB/s，不含源读取、转换和其它复制，这是尺寸推导的目标成本而不是实测带宽。Core当前5ms延迟Pump、非阻塞接收查询，约186次Receive/秒但真实出帧约60次/秒，存在空查询；可以作为优化候选，不能断言删除5ms等待即可解决55ms尾间隔，忙轮询还会增加CPU争用。帧包装OnFrame本身中位约0.012ms，当前没有证据支持优先优化它。

必须修正统计口径：此前44.65/40.28是JavaScript收到的requestVideoFrameCallback次数，不是已测头显显示FPS。官方[video-rvfc定义](https://wicg.github.io/video-rvfc/)说明主线程忙时可能漏收回调，应结合metadata.presentedFrames判断；本轮旧采样仅累加回调数，没有保存该字段，因此不能精确还原遗漏多少合成帧。全屏保留帧46.87、Viz提交47.80与脚本回调40.28本就不同；Viz还含网页UI，所有指标均不能独立证明最终显示47.8或40.3fps。已有丢200帧/15秒证明仍有真实丢帧，但回调漏收也会低估更新频率，不能把两者混成一个损失。

回调processingDuration中位网页内79.6ms/全屏78.1ms，根据官方定义包括同PTS编码包提交至解码帧准备就绪及相关处理，不是QTI硬件本身的执行时间，也不是每帧占用一个线程80ms。异步重排/排队存在时平均延迟可大于帧间隔；各trace有嵌套和并行，不能将Decode、Receive、Drain、纹理绘制、Viz以及Host时长直接相加。当前热状态3、真实注视和系统负载未严格控制，也未采集频率对照，不能独立归因热降频。

可以进一步优化，建议先补齐每帧PTS贯通的Host排队/出帧/打包、Guest读取/回调与呈现时间，以及回调metadata.presentedFrames和呈现回执；只做一次相同正常入口短采样定位延迟贡献，避免继续凭中位FPS改代码。随后优先验证空查询与提交/接收串行等待、重复转换/复制、出帧与合成调度，保持帧池上限、seek/EOS与真实背压；以P95间隔和丢帧改善为停止线，不牺牲清晰度或功能。当前目视已流畅，可以安排一轮有界低风险优化，但没有证据要求立即扩大为新的GPU/零拷贝架构；若目标升级为长稳持续60fps、4K网页或降低整机功耗，才评估更深层GPU消费与Host成本。该分析不是进一步优化已完成或持续60fps承诺。


### Chromium剩余出帧延迟诊断与r10采样

2026-10-11用户确认r9小屏和全屏均流畅并授权继续定位剩余60fps差距。本轮媒体诊断r10保持r9播放/渲染算法，仅增加generation/PTS关联的提交与收帧、worker排队、输出回调排队和5ms Pump实际延迟trace；增加视频回调presentedFrames、presentationTime、expectedDisplayTime与clock标记。完整优化编译15步143.9秒通过，POSIX传输9项通过；不是全量is_debug浏览器，不改变Android Debug1.0.17，不修改Host协议、权限、DPI、窗口尺寸、帧池上限或轮询周期。r10未替换正常入口，临时测试后恢复r9并刷新应用中心缓存、移除r10设备运行目录、临时desktop参数、CDP forward及测试HTML，原登录资料保留；服务器和应用workspace保留可复现诊断制品。

首轮diagnostic-20261011-201028通过video.requestFullscreen进入Chromium原生VIDEO全屏；PixelCopy中原生控件可见，约107个quad/次绘制、主要为TiledContent，视频纹理7.15ms之外总Viz绘制24.45ms。该轮普通/原生全屏解码帧通常比估计截止提前106/94ms，约905个接收帧中估计晚就绪7/0个；说明该样本的解码突发可被缓冲覆盖。原生控件全屏不是用户点击B站全屏的同一路径，该数据仅说明不同控件/图层能显著改变软件绘制负担，不当成B站实际全屏性能。此前r9也用VIDEO全屏取样，因此其40.28次脚本回调不能当成B站播放器按钮全屏的精确FPS。

受影响路径复测在同一个正常应用中心入口窗口进行，使用原登录profile、原尺寸、B站1080P60 H264/BT709流，未静音、未固定可见性、未隐藏网页控件。点击真实bpx-player-ctrl-full按钮，确认fullscreenElement为DIV/bpx-player-container而非VIDEO；PixelCopy可见B站1080P60与全屏控制栏，画面内容/比例/颜色正常。每段预热5秒并采15秒，证据为diagnostic-20261011-201628的windowed/fullscreen JSON、media/viz/wayland trace、latency-analysis、wayland-analysis及PixelCopy。

| 指标 | 网页内 | B站播放器全屏 |
|---|---|---|
| 解码输出OnFrame（次/秒） | 60.33 | 61.78 |
| 视频非丢弃计数增量（帧/秒） | 38.80 | 36.11 |
| 视频脚本回调（次/秒） | 32.76 | 33.38 |
| metadata.presentedFrames增量（次/秒） | 48.90 | 50.01 |
| Viz绘制提交（次/秒） | 35.75 | 35.84 |
| 视频纹理绘制中位/P95（ms） | 5.60 / 9.96 | 8.72 / 14.24 |
| Viz绘制提交中位/P95（ms） | 11.74 / 22.25 | 12.74 / 26.08 |
| Viz提交间隔中位/P95（ms） | 25.57 / 46.80 | 26.33 / 44.61 |
| wl_frame创建到回调中位/P95（ms） | 10.20 / 24.39 | 10.95 / 21.71 |
| 解码worker排队中位/P95（ms） | 0.14 / 11.03 | 0.12 / 7.98 |
| 解码输出回调排队中位/P95（ms） | 0.14 / 1.87 | 0.14 / 1.82 |
| 5ms Pump额外延迟中位/P95（ms） | 1.00 / 31.86 | 0.82 / 25.55 |

真实B站全屏约14个TiledContent/次提交，显著少于原生video全屏的约107个；视频有硬解但网页及纹理仍走SoftwareRenderer/CPU，最终共享Host路径仍L0 wl_shm。60fps预算16.67ms，软件绘制P95已超过预算；Wayland回调往返以及媒体Pump/worker的尾延迟也实测存在。这些是wall time，包含计算、系统调用和被抢占时间，不等同纯CPU执行时间，不能把嵌套并行段直接相加或将frame回调11ms单独归为合成器固定11ms等待。固定上游wayland_frame_manager.cc确认wl_frame_callback参与连续帧提交，正常回调驱动及背压不能为提高数字而关闭。当前共享层Focused及Visible默认都16ms，样本末可见性1不构成主动33ms节流证据；此前诊断中的未聚焦猜测已撤回。

复测中解码输出平均约60fps、提交至接收中位76.68/77.19ms，多数帧仍比估计呈现截止提前85.63/88.16ms；但worker排队最大140.20/68.39ms、Pump额外延迟最大130.30/90.53ms，约908/929个接收帧中估计晚就绪192/110个，负载下确有媒体线程调度尾延迟。该截止以回调expectedDisplayTime与PTS中位校准估计，遇到播放时钟调整不等同真实逐帧drop归因；不宣称所有晚帧或丢帧已精确定位。两轮热状态均3、网络缓冲充足，采样内无错误或网络waiting；未采系统频率/各线程CPU调度，不能归因解码器算力、热降频或某个进程争用。第二轮多段耗时同步增大，短采样差异不用于宣布r10退化或r9持续60通过。

统计以各层原始计数并列，metadata.presentedFrames按[回调规范](https://wicg.github.io/video-rvfc/)是交给合成的帧数，其增量约50而脚本仅33，证明脚本回调遗漏明显；它还可能包括尚未完成Viz/Host显示的帧，不等同头显真实新帧。下一阶段要精确显示FPS需贯通PTS与Wayland/Host实际新帧呈现回执，不能用该50或Viz36互相替代。

本轮完成有界延迟定位，正常入口保留用户确认流畅的r9，r10仅为可复现诊断。明确可优化范围是减少CPU帧转换/复制和缩放成本、压低媒体/呈现调度尾延迟；当前证据不支持先缩短5ms Pump、扩大帧池、关闭Wayland背压或强制隐藏播放器控件。持续60fps/长期功耗要求才值得继续做按PTS关联的线程CPU调度与Host出帧/呈现跟踪，再对单个有证据的成本作对照；本轮没有上线未经验证的调度优化，持续60fps、签名供给、长稳、头显最终合成及应用完整审核仍开放，Android Release不在范围。


### 最新r9与Host播放器4K60软硬解复测

2026-10-11用户要求停止当前优化源码修改，核对最新Chromium软硬解和自行编译SpatialStudio播放器的高清播放差异。本轮保持默认r9及Debug1.0.17/Host播放器1.0.0，不编译、不安装、不改产品源码或配置。复用原生BBB H264 High 3840×2160/60fps素材，155471534字节、SHA256 c2a51c74d405fd9e2dfbdbf1796156b520312b258a40190e1ed37e51a617cad6；不下载8K、插帧或转码。当前热状态3，测试保留系统与用户其它窗口，不严格控制CPU频率/系统负载，短时结果不替代长稳、共存矩阵或头显光学FPS。

Chromium软硬解都使用r9同一ELF、Wayland/ANGLE配置及SPATIAL_VIDEO_SOFTWARE_PRESCALE=1；软解仅在独立测试进程撤去Host codec环境变量，实际FFmpegVideoDecoder；硬解实际MediaCodecVideoDecoder、平台标志true，Host记录c2.qti.avc.decoder.low_latency/hardware=true、3840×2160、v2/cpu_yuv_copy，同一连接累计7,521帧含预滚、seek和预热。每种模式一个临时profile/自有窗口，先软件后三个片段再硬件三个片段；每段从源30/55/100秒开始，预热5秒、采30秒。独立Debug对照Surface固定1920×1080、合成器level2回执固定，均在结束精确撤销；实际网页DPR2，不能把Surface1920×1080当作软件纹理也只有该大小。无media/Viz trace和累计媒体诊断扰动；固定回执/尺寸与静音仅为测试条件，不改用户入口。

| Chromium r9指标 | 软解，3样本中位 | 硬解，3样本中位 |
|---|---|---|
| 视频非丢弃计数增量（帧/秒） | 31.98 | 40.46 |
| metadata.presentedFrames增量（次/秒） | 52.63 | 52.41 |
| JavaScript视频回调（次/秒） | 44.21 | 47.58 |
| 30秒区间droppedVideoFrames增量 | 799 | 588 |
| 约30秒墙钟内视频时钟推进（秒） | 29.35 | 29.89 |
| 浏览器Guest进程CPU平均占用（核） | 2.01 | 0.99 |

三个软件非丢弃计数分别31.98/30.66/34.66fps，硬件41.45/40.46/38.52fps。采样前后浏览器PID集合一致，CPU为SystemInfo累计CPUTime差，不含Android Host桥或系统codec；本轮Guest CPU中位约降低50.6%，不能宣称全系统CPU/功耗减半。droppedVideoFrames增量在本轮硬解更少，但非丢弃计数与presentedFrames明显不一致；前者按totalVideoFrames减droppedVideoFrames计算，后者按视频提交合成元数据增量计算，不是头显最终显示新帧。不能挑选40.46/31.98比值将其包装成已经证明显示帧率提高26.5%；送合成次数约52.4/52.6基本持平，独立实际显示FPS与具体计数差异未贯通归因。软件/硬件20.000秒暂停时刻PixelCopy整张PNG字节一致，播放采样无错误、无后端回退；不据一张静态帧宣布完整色彩/媒体矩阵完成。

这组为当前r9同版复测，不能沿用旧r8的49.15/50.46fps作为最新数值，也不能凭与旧数值不同宣称r9回归或硬解芯片变慢；版本、热/负载、采样片段及计数口径应分别核对，当前实验固定顺序非交错随机对照，未隔离独立因果收益。原始证据为diagnostic-20261011-203308的两组样本、latest-summary.json、媒体属性、实际像素、Host codec日志及final-cleanup.json。

自编译播放器指当前APK内置SpatialStudio Host libmpv/OpenGL播放器，不是Guest标准V4L2消费探针。复用既有video_decode_ab入口，在同素材源30秒开始、预热5秒、硬解及软解各一个自有窗口，各采约30秒；均vo=gpu/gpu-api=opengl/gpu-context=android、BALANCED配置，硬解hwdec=mediacodec并禁止静默软解回退，软解hwdec=no。实际模式、后端、错误、回退和Surface generation均通过脚本断言。

| SpatialStudio Host播放器指标 | 软解，复测1样本 | 硬解，复测1样本 |
|---|---|---|
| TextureView GPU输出更新（次/秒） | 7.39 | 59.63 |
| 采样墙钟（秒） | 30.05 | 31.08 |
| GPU输出更新数 | 222 | 1853 |
| 输出丢帧计数增量 | 155 | 0 |
| 视频时钟推进（秒） | 29.98 | 30.97 |

本次输出更新率约8.07倍，方向与前次各3样本中位59.99/8.00、约7.50倍一致。TextureView更新不是完整解码总数、独立视频新帧或头显光学帧数；不能把约8倍播放路径差异说成纯解码芯片吞吐提升8倍，也不能与Chromium送合成次数作同口径性能排名。原始证据为tmp/video-decode-ab/latest-r9-comparison的样本、模式断言、热/codec摘要及summary；两种模式均无错误或意外回退，热状态3、电池39.0°C。

结论：设备Android硬解在原生Host GPU消费路径上有明显播放收益，当前Chromium Host硬解＋CPU传帧＋软件合成没有证明同等的显示帧率收益，不能把“选择了硬解”“解码输出约60”或“视频源60fps”混成最终播放60fps。60fps视频在正常时钟播放下即便软硬解都足够快也不会凭空显示120fps；若要比较纯解码上限，需要同码流、同输出合同、取消播放限速的独立吞吐对照，本轮未进行该项。已有4K60已足以揭示两个应用消费链差异，8K/更高码率还会加大CPU原始帧搬运/合成负担或触及codec支持边界，不作为本轮必要追加验证。Android[MediaCodec输出合同](https://developer.android.com/reference/android/media/MediaCodec)区分Surface与ByteBuffer输出，mpv[硬解手册](https://mpv.io/manual/stable/)说明mediacodec的Android GPU消费要求；资料语义与本设备实际样本分别记录。按用户要求停止性能源码修改，默认保持r9及原登录profile，临时desktop、HTML/profile、forward和visibility pin精确清理，应用中心缓存刷新；签名供给已完成，长稳、持续60fps与完整审核仍开放，Android Release不在范围。

## Chromium特供版商城供给与硬解完成

2026-10-11：Chromium硬解已完成，限定当前r9视频解码后端、已验证H.264 SDR及正常商城入口。Debug客户端1.0.18使用匹配的项目内Debug签名覆盖安装，未卸载或清除数据。商城只提供“Chromium特供版”，描述为“Chromium特供版提升了视频解码能力，支持使用PICO Space Pro的硬件解码能力。”；当前固定版本153.0.8010.36-2、启动配置chromium-spatial-codec-r9-v1，位于官方应用目录，不在“其他应用”。标准包装器使用原生Wayland、ANGLE/GLES、Vulkan禁用、已接受的no-sandbox与SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，沿用原r2登录profile。

当前本地供给chromium-spatial-r9-20261011-r2包含标准Arch签名包、完整依赖合集及入口修订2.0.5-12。签名事务Completed，pacman版本与目录一致；标准包SHA-256为c11a6f46db457509cb65f877e217de3057e28c69c8aab529c99caf1fa8bc5161，实际/usr/lib/chromium/chrome的SHA-256为8bf47bfce23785bfac632669f0263e2d2bd2692a29e89e8dd038789f06ff6f2d，与服务器r9导出一致。旧入口修订2.0.5-11缓存的包及签名与新摘要不同，libalpm正确拒绝；以新修订生成不可变供给后解决，未关闭签名或覆盖旧同名缓存。

最终Debug正常app_center_open入口测试使用已有4K60 H.264素材，不设诊断visibility pin或固定Surface尺寸；普通窗口、进入视频全屏、Esc退出后持续播放均无媒体错误，PixelCopy核对实际画面，最终窗口清单为空。Host协议v2日志报告c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、cpu_yuv_copy，匹配本轮会话关闭时frames=2545。PRoot下/proc/PID/exe可能显示libspatial_proot_loader.so，不能仅凭该路径否定实际浏览器；安装版本、锁定ELF摘要、正常入口与真实出帧证据共同核对。证据在忽略目录tmp/chromium-server/store-review-20261011-221758，属于运行复验，不另行宣称显示60fps。

源码适配及构建方法已同步[商城配方](../../AppCenterServer/apps/chromium/patches/README.md)：固定上游153.0.8010.36与四个默认补丁、payload/hash、GN参数、完整运行资源树、源码检查、compile入口及锁定产物导入；第五补丁仅为可选延迟采样，不进入默认r9。既有服务器完整编译与本轮导入包一致，新固定depot_tools的整套源码编译流程尚未独立重跑。独立chromium-codec-r9清单可核验单浏览器配方；完整1.0.18清单同时引用其他已存在应用配方，不据此将这些应用的并行修改纳入本次提交。

清理了独立chromium-host-codec.desktop及旧r2/r8/r9私有运行树，保留.config/chromium-host-codec-r2登录资料与标准包；测试HTML和自有窗口已删除。先前未控制可见性的4K对照记录已判无效并删除，不提交临时探针、原始测试产物、APK或本机参数。

完成的是修改后Chromium的Host硬解消费及商城交付；共享桥不是通用Linux驱动，用户态V4L2局部能力独立维护，VA-API/跨进程设备/编码未完成。浏览器仍软件Viz与L0 wl_shm，CPU YUV复制不是零拷贝；持续60fps、完整媒体矩阵、GPU、长稳及头显最终合成仍开放，Android Release不在本轮范围。

## Chromium小红书视频卡顿待定位

2026-10-12 r12（153.0.8010.36-4）全量编译、导出及标准包签名完成，完整商城供给和正常入口已验证。独立候选已在Debug真机复用原登录资料复测；恢复时现存会话为一个小红书标签页，不清数据、不修改设备权限。P6.3-010-I08保持待定位，短时指标与正常入口通过不替代头显体验、长稳及所有网页验收。

真实小红书视频此前已确认MediaCodecVideoDecoder及平台解码属性，Android端有QTI硬件解码配置；硬解并非仅用于B站。此前720×1271视频在10.5秒墙钟内仅推进约2.86秒，存在缓冲，不能将其约8.9次非丢弃帧/秒当作解码吞吐上限。当前卡顿现场无video元素，说明整页卡顿还涉及媒体解码之外的路径。

r9非官方优化构建虽然is_debug=false，固定版本build/config/dcheck_always_on.gni仍默认启用DCHECK_ALWAYS_ON及EXPENSIVE_DCHECKS。细分计时的真实页面12秒样本中，图层划分约0.83秒，图层内容更新约4.40秒；ContentLayerClientImpl在每次更新中无条件构建绘制块及display-item调试JSON。临时图层合并参数和动画提示未证明产品收益，不进入正式配置。

固定本地页面的对照具有相同612个DOM节点、506个绘制块、6个输出图层、相同窗口和DPR；原诊断基线与去除逐帧调试JSON开销的候选分别采样12秒。图层内容更新总耗时6.256/0.493秒，渲染进程CPU约0.993/0.547核，页面生命周期更新P95约13.96/5.59毫秒。该对照证明无用快照序列化带来显著开销，不代表真实网页或头显显示已经稳定60fps。

r11最终有效实现为0006-verbose-paint-chunk-debug-data.patch：保留原即时调试快照，只在本模块VLOG级别达到3时收集，未收集时省略paintChunkContents字段；绘制失效、显示列表、几何和重叠判定及断言保留，不保存旧绘制缓存引用，不识别站点，不关闭页面动画。已固定源码与补丁摘要、正反适用检查，并接入新增配方版本的源码检查器和编译/导入入口。完整r11编译、导出及标准包签名完成；原四层硬解/呈现补丁保持，0005媒体诊断和临时SpatialPAC计时均未进入该产物。

用户当前小红书首页的r11样本具有1192个DOM节点、69张图片及一个动画，无视频元素。12秒内TaskDuration约10.71秒、ScriptDuration约1.08秒、样式与布局阶段约4.12秒；生命周期更新P95约14.35毫秒，BeginMainFrame P95约18.18毫秒，脚本长任务最大约339毫秒。实际切换视频分类的EventTiming记录响应约592毫秒，click排队约77.7毫秒、处理约414.9毫秒；该指标截至浏览器呈现边界，不含PICO最终合成。网页类别切换会改变资源及DOM，不用于与旧页面做严格帧率比较。详细源级采样仍不足以确定剩余开销的主要函数；普通UID下simpleperf因perf_harden拒绝，未修改设备属性或申请root。

r12采用上游面向用户的构建配置显式设置dcheck_always_on=false、enable_expensive_dchecks=false，保留CHECK、编译器加固、Host身份/长度/格式校验及既有沙箱支持边界。对应153.0.8010.36-4配方、args-r12.gn、compile-r12及导入脚本已锁定；独立Consumer全量构建约9351秒，归档SHA-256为0b4f6dc2e19ed61ea95c717e2fe858397c2e37a5030157af1440c460a058ad0e，ELF为f0dcb2efa6d8b6368fedf6fa121d9cd63687753ace2099bef428336852e2589a。APK仍为Debug；Android Release、设备系统控制、root及头显最终合成不在本轮范围。

同机r11/r12真实小红书推荐页12秒采样分别为1194/1188个DOM节点、67张图片，无视频；TaskDuration为9.774/2.631秒，生命周期更新P95为13.16/2.22毫秒。同一推荐→视频分类的原生Debug点击EventTiming为576/200毫秒，click排队60.8/7.5毫秒、处理369.5/129.1毫秒。网页资源存在少量动态差异，不能作为固定负载严格benchmark；指标直接表明本次现场主线程与点击响应改善，不证明所有页面或最终显示帧率。数值证据位于忽略目录tmp/chromium-server/xhs-20261012-145930、xhs-20261012-150318，未保存原始trace或页面正文。

r12候选真实小红书视频为1280×720 H.264 High SDR，Media属性为MediaCodecVideoDecoder、kIsPlatformVideoDecoder=true。18.752秒内媒体时间推进18.752秒，总计558帧、丢21帧、非丢弃28.64帧/秒，readyState=4且无错误；源约30fps，该样本不能用作60fps证据，也未与r11同视频做解码吞吐对照。实际Surface已查看，诊断截图及含私有地址的元数据及时删除。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留当前普通UID及可用硬件接口 | 未修改CPU调度、perf属性或系统权限 |
| PRoot | 待查：仅在有具体调用差异后评估 | 暂无本轮特定调用错误的因果证据 |
| Linux公共环境 | 不改：保留原包依赖及资源基线 | 页面可以加载，故障主要在浏览器运行阶段 |
| 共享平台 | 待查：浏览器修复后核对实际呈现延迟 | 浏览器EventTiming不覆盖最终空间合成 |
| 应用自身 | 修复：减少绘制诊断开销并重编优化配置 | 快照与优化构建现场指标改善，正常入口待验 |

补丁正反摘要检查、真实源码准备检查器集成、两版客户端资源生成及6项源码打包测试通过，相关目录/包管理单元测试通过；供给配方测试29项中一项既有断言失败，来源为原chromium-codec-r9精简清单缺少终端展示入口，未因本轮新增清单引入。TODO校验146项通过；本轮改动未提交，既有暂存改动保留。

数值证据仅保存在项目忽略的tmp/chromium-server/有界汇总，不入库原始trace、网页正文、输入或私有URL查询。临时样式/动画改动已恢复，旧测试标签页已清理；本轮恢复的是设备现存一个用户小红书标签页，登录资料保留，并按用户要求为该profile启用恢复上次会话。候选诊断已优雅关闭保存会话，连接与forward清理；正常商城入口已交付，临时本地调试端口不进入默认配置。

最终Debug客户端1.0.20使用项目原Debug密钥同签覆盖，未卸载或清数据；签名密钥不匹配的首次安装被拒绝后，核对项目内ANDROID_USER_HOME并重新构建，同签安装成功。供给chromium-spatial-r12-20261012-r1包含368包、12完整合集；Chromium合集653646994字节，SHA-256为ec2b8c9777ddffcd921764bd9fbad733c43df803963d5d984b07d32c1df21452。商城app_center_update签名事务Completed，实际pacman版本153.0.8010.36-4；正常app_center_open后实际/usr/lib/chromium/chrome摘要匹配r12，SPATIAL_VIDEO_SOFTWARE_PRESCALE=1，原profile及会话恢复，未带remote-debugging、vmodule或图层合并参数。启动回执Command:TimedOut但进程、Surface与功能已实际成功，不能单凭回执判启动失败。

最终正常入口1971×1378实际Surface有正确视频内容；本轮Host v2配置c2.qti.avc.decoder.low_latency、hardware=true、1280×720、cpu_yuv_copy，关闭该视频时frames=1877。原生Debug点击关闭视频、推荐→视频分类并检查实际页面改变通过；截图已查看后删除。正常运行不启用诊断连接，旧r11/r12独立运行目录和过期DevToolsActivePort已精确删除，保留商城用户窗口。新版本validation保持unverified，I08待用户头显复验；软件Viz/L0、内部沙箱、长稳、稳定60fps及Android Release边界未改变。本轮未提交或push。

2026-10-12用户复验r12仍有明显网页动画与点击延迟，视频不是当前主要故障。现存小红书无视频、三个CSS动画；12秒TaskDuration约2.633秒、生命周期P95约2.66毫秒，但10秒有5个181～224毫秒长任务，动画回调最长间隔200毫秒。LoAF归因到公开脚本c4a1036f72a59a66faa6f3db3ef2377c.js的同一回调（offset20613），脚本耗时177～246毫秒，forcedStyleAndLayoutDuration=0；此证据不等于已定位浏览器底层缺陷，也不以屏蔽站点脚本为修复。普通刷新及临时HTTP缓存绕过都仍有该类长任务，绕过样本153～182毫秒；未删除Cookie、站点存储或磁盘缓存，缓存开关已恢复。

分类点击的浏览器trace显示DirectRenderer::DrawFrame单帧最长503.5毫秒；另一分类切换的DoDrawQuad聚合显示普通瓦片1714次共343.89毫秒（最长2.40毫秒），RenderPass图层43次共1800.30毫秒（最长61.47毫秒）。两次网页资源不同，不混作同一严格基准；均说明静态主线程均值不能代表过渡动画和点击送画成本。下一项为有界软件RenderPass候选：保留滤镜、遮罩、混合、裁剪和原始颜色，细分计时并只对无滤镜/遮罩图层比较直接图片绘制与原shader路径；成功证据为同窗口原操作延迟降低且实际像素正确，失败则回退，不新增站点特判或关闭动画。官方libyuv接口已核对，固定Chromium/Skia源码依据153.0.8010.36源锁及服务器匹配摘要；网页原始正文和trace不保存。候选未验证，不替换商城或标已解决。

背景滤镜细分候选（默认仍执行原算法）在同页分类切换确认所有慢RenderPass均有背景模糊：56次amount=85，另4次约14.86；BackdropFilter总耗时1998.66毫秒，Capture仅42.16毫秒，DrawFrame最长561.77毫秒。因此无滤镜直接绘制及零模糊跳过均不覆盖原故障，未发布。用户进一步确认滚动、悬停、按钮及详情动画都卡顿，按同一I08继续处理。

固定Skia版本4f574af2444846ceca4d277a8095c5d4229d175f的Raster8888BlurAlgorithm支持FilterResult::rescale，原maxSigma=135；本轮有界ARM64候选比较中间阈值，保留实际blur参数、裁剪、采样、透明及原窗口/DPR。固定自有8区域页面的原阈值/32阈值DrawFrame P95约722.80/500.47毫秒，仍明显慢；静态1971×1378内容区域像素通道MAE约0.0503，P99=1，最大差异2/255。该候选未达到流畅停止线，继续比较较小中间阈值，不作为完整修复或头显验收。实际页面Script长任务另行保留，未屏蔽站点脚本或修改缓存/登录数据。

中间阈值方案未达到停止线：环境变量8及编译期ARM64常量8的固定页面DrawFrame P95约469.72/463.67毫秒，BackdropFilter P95约74.18/60.84毫秒，仍有明显慢帧；各次进程、后台网页及调度状态不同，不能把此前32样本的差值作为已证明的稳定因果收益。原r12绘制路径和固定Skia源码已恢复，临时优化不进入商城。当前页面DPR=2而实际窗口与CSS宽度比约1.25，共享wl_output为整数2且尚无分数缩放协议；下一项仅以诊断缩放参数回答额外绘制密度是否改变瓶颈，窗口几何、字号和实际像素必须一起核对，不以降清晰度或改变网站内容冒充修复。

共享分数缩放复验：强制Chromium DPR=1.25的独立试验产生内容缩小及黑边，性能数字无效，参数已撤回。当前Debug共享合成器接入标准wp_fractional_scale_v1并沿用wp_viewporter，旧客户端整数wl_output保持兼容；r12未改启动参数，实际可见小红书页面DPR=1.25、逻辑视口1578×959，PixelCopy 1971×1378铺满且未见黑边。分类点击有界采样DirectRenderer::DrawFrame P95=182.06毫秒、最大187.94毫秒；此前整数密度采样约500毫秒，各次内容和调度不同，不能视为稳定同条件倍率收益，当前慢帧仍明显超出流畅预算。Debug编译及64项window-host、9项compositor-host单元检查通过；详情、旧客户端及resize/recreate输入回归尚未完成，I08保持待定位，不宣称动画卡顿已解决。复测后Surface失效，详情采样未取得有效画面，不将该轮计入性能证据；登录和用户标签页保留，Release不在本轮范围。

最终应用中心正常入口已重新出图，1971×1378内容铺满；最后快照为用户新标签页状态，未继续注入操作或改动用户输入。独立诊断参数和临时Guest绘制候选目录已移除，正常窗口不启用远程调试。剩余详情/旧客户端/重建回归及网页脚本阻塞、CPU背景模糊优化仍未完成。

### Chromium 本地动画复现素材

用户已接受动画体验并取消继续优化，自有动画素材、对应标签页和采样器已清理；未确认其完全等价于真实站点卡顿，不继续提出布局或绘制补丁。期间发现的共享窗口缩放和Android后台CPU退出问题按平台职责保留，不作为Chromium附加代码。

系统退出证据：ApplicationExitInfo记录两次宿主退出reason=9 EXCESSIVE RESOURCE USAGE、subreason=7 EXCESSIVE CPU USAGE、importance=400，描述为子进程CPU过高，检查区间约300秒；不能再把所有窗口消失归因于Surface隐藏。共享runtime-supervisor已增加specialUse前台服务候选，在真实PRoot启动前申请，仅在确认进程不存在/退出后释放，FAILED或未知退出保留；启动被拒绝时明确失败，不吞错误或修改系统CPU策略。依据Android [服务类型](https://developer.android.com/develop/background-work/services/fgs/service-types#special-use)和[启动规则](https://developer.android.com/develop/background-work/services/fgs/launch)，Debug编译通过，runtime-supervisor的76项单元测试无失败；同签名安装保留数据，真机服务记录isForeground=true、specialUse类型及TOP状态启动许可。跨检查区间负载存活与停止恢复仍待验证；当前用户窗口存在，未为恢复诊断连接而停止会话。诊断配置DevTools连接失效，后续本地复测尚未产生有效新样本。PICO官方索引全球英文入口可读，语料声明OS6.1；具体生命周期页面联网失败，本次不新增PICO API或推断其Android进程优先级。

### Chromium 公共图形适配只读复核

2026-10-12按用户要求暂停新增浏览器优化代码，通过Debug1.0.20正常应用中心入口实际启动。受管chromium-flags.conf为Wayland、ANGLE/GLES和禁用Vulkan，未包含disable-gpu；本次启动日志出现多次eglInitialize OpenGLES failed / EGL_NOT_INITIALIZED，说明配置选择不等于GPU初始化成功。libgbm.so.1及其目标文件实际存在，stack trace的缺失路径提示不能直接作为库未安装根因。现有固定版本Ozone/GBM能力边界继续有效；GPU初始化失败的具体EGL调用与驱动分派还需独立定位，不新增Chromium渲染补丁。

本次启动窗口的72条Host frame_presented均为L0，Host呈现调用耗时P95 7.484 ms、最大57.874 ms；这是包含初始化的短片段，不是小红书动画区间，不能推导持续FPS或排除Host尾延迟。随后Chromium与VS Code的Wayland连接在同一毫秒附近关闭，Host记录Guest发起关闭，宿主仍存活；没有证据确认断开起因，不能当作后台CPU终止或用户主动关闭。窗口消失后的RUNNING状态和残留进程不能作为应用正常可用证据。本轮不清数据、不重启用户会话、不新增产品代码，下一步先获得有效窗口并核对EGL初始化、共享连接与帧回执，再进行本地动画时序对照；Release不在范围。

本轮继续只读复核：新正常入口进程的实际argv为Wayland、ANGLE/GLES、禁用Vulkan；实际environ含受管EGL vendor JSON、Zink override与Turnip ICD，无LIBGL_ALWAYS_SOFTWARE或LD_LIBRARY_PATH。独立无窗口Python ctypes探针在同一Guest启动环境使用系统libEGL.so.1：默认display与显式EGL_PLATFORM_SURFACELESS_MESA均eglInitialize成功（EGL1.5，EGL_SUCCESS），选择GLES2配置、创建上下文并surfaceless make-current均成功，glGetString实际renderer为zink Vulkan1.4 Adreno840 MESA_TURNIP。因此不能把ANGLE失败概括为Mesa/设备GPU不可用；尚未执行draw/readback或Chromium窗口GPU呈现，不能据此通过GPU Gate。探针脚本和设备临时上传均已精确清理，不新增产品补丁。

固定153源码读取进一步定位ANGLE错误在FunctionsEGL::initialize获取底层display及初始化/设备回退全部失败后返回；DisplayEGL使用libEGL.so.1和native-platform属性，而Chromium GetPlatformANGLEDisplay保留传递EGL平台的TODO。该差异是下一步对照对象，尚未取得浏览器真实native-platform值或GPU进程动态库映射，不能宣布唯一根因。尝试直接加载安装目录libEGL.so的诊断因其不导出所需EGL函数停止，没有对其库文件做替换或将诊断失败当作产品损坏。

系统ApplicationExitInfo补充：旧宿主pid13763后来退出为USER REQUESTED / STOP APP（importance125），当前宿主pid31757。该记录与更早连接断开的时间不同，不证明Wayland断开起因；也不能将此退出误归为CPU限制。新的正常Chromium窗口Surface有效但采样时visibility0，未将其计入动画性能成绩。

独立本地信息流诊断窗口的CDP SystemInfo确认glImplementationParts=(gl=disabled,angle=none)、gpu_compositing/rasterization=disabled_software；这是窗口图形能力状态，不代替Host Codec后端的视频解码证据。临时LD_AUDIT仅捕获动态库和符号绑定，确认初始化进程实际加载受管libEGL_mesa.so、libgallium-26.2.2.so、libvulkan_freedreno.so，未捕获真实EGL调用参数；不能据此认定平台参数错传。去掉审计后仅在独立诊断profile设置EGL_PLATFORM=surfaceless，仍重复Failed to get system egl display / EGL_NOT_INITIALIZED并回退软件合成，因此这一环境变量不是有效修复。用户随后接受当前动画体验并停止该专项，不再继续ANGLE探针或新增浏览器优化；上述初始化差异保留为未定位边界。诊断窗口已关闭，独立profile、设备审计库和本次ADB forward均清理；原用户窗口仍存在、Surface有效且Visible，登录资料未清理。无产品代码或默认配置修改，未宣称卡顿解决；Release不在范围。

### Chromium 最小硬解修订

用户接受当前网页动画体验并要求停止继续优化，保留最小视频硬解支持。新配方153.0.8010.36-5只应用0001 Host VideoDecoder及0002日志头文件编译修复；移除软件纹理重采样、绘制trace及绘制快照门控补丁，保持消费者优化GN参数与同一用户profile。服务器对已知媒体、软件Renderer、Skia blur及Blink诊断改动涉及文件先备份，再从固定官方源码归档恢复，仅重新应用两项补丁；不以混杂的诊断输出打包。共享全屏、分数缩放和runtime生命周期正确性不属于浏览器附加优化，保持当前有效实现。

主机9项实际Unix传输/帧池检查通过，配方输入及Python语法检查通过；服务器源码恢复、固定摘要检查及88项增量编译完成，编译516秒，导出r13。候选真机使用独立profile和相同4K60固定素材，Surface1141×1273、真实前台visibility2，无trace或固定可见性；21秒小窗/全屏硬解帧回调55.96/54.77次每秒、非丢弃统计58.50/57.17次每秒，丢31/59帧，媒体时间正常推进。软件FFmpeg对照小窗48.66次回调/秒、非丢弃53.97次/秒、丢120帧；单样本不证明稳定60fps、头显光学帧率或相对r12严格性能回归。Media域确认硬解MediaCodecVideoDecoder/platform=true、软件FFmpegVideoDecoder/platform=false；Host真实c2.qti.avc.decoder.low_latency、hardware=true、3840×2160、v2/cpu_yuv_copy，关闭时累计3715帧。实际窗口像素内容/比例正常，seek100秒、暂停/恢复和全屏进入/退出通过；诊断窗口、profile和forward已清理，原用户窗口保留。签名标准包153.0.8010.36-5已生成，商城最终入口安装复验和清理结果见下文；首次启动异常仍保留回退来源，不清账号资料或其他应用工作区。Release不在本轮范围。

Debug1.0.21已同签覆盖安装，数据/rootfs/home未清理；客户端与签名testing来源匹配，商城更新事务Completed，正常入口chrome ELF摘要匹配r13。实际argv保持Wayland/ANGLE及既有chromium-host-codec-r2用户profile，未开启remote-debugging或重采样。正常窗口1971×1378的首次自动播放连接在1243帧后transport_error，原因未确定；重新播放后真实QTI连接累计8925帧，期间实际内容和全屏进入/退出正常，暂停后连接仍续期，关闭自有标签页时peer_closed释放。连接存活时长包括暂停/隐藏，不换算持续FPS；未连续前台的样本不作为性能成绩。窗口回执已关闭不等于会话完整落盘，重开仍出现恢复提示；原标签页随后可见，取消的两个自有测试标签页已精确关闭，未清账号profile或关闭用户网页。

源码当前只保留0001、0002，旧绘制补丁/生成器、旧源码配方、动画素材与诊断采样器已删除；本机清理约25.19GB重复产物，设备自有r13测试执行树/页面已删除，服务器旧诊断补丁和导出副本已清理。已签旧发布路由保持，另留一份r12 Debug APK/标准包作为首次启动异常的回退来源，不把其余旧代码重新纳入默认。当前最小源码和构建方法完整，真实出帧与功能复验范围明确；首次启动异常、完整应用审核/长稳及头显最终体验未闭合，Release不在本轮范围。

管理员随后确认当前r13浏览器基本体验可接受，接受相对Swan系统浏览器的响应损耗，明确不继续投入响应优化；独立Chromium清单标记verified，联合客户端验证记录保持同一支持范围。首次自动播放异常作为已知待定位记录保留，不因管理员体验确认改写为已定位；完整能力、长稳、头显最终合成及Android Release仍按独立Gate维护。

## Chromium与VS Code并发启动失效

2026-10-13，Debug客户端1.0.21、Chromium153.0.8010.36-5与code1.140.0-7。用户报告浏览器尚未打开完成时启动编辑器，出现不可交互、不可关闭的残留窗口；用户保留现场，本轮先只读取证。目标仍为Android16/API36、PICO OS6.2.0，内核6.12.58-android16；Release不在本轮范围。

产品日志确认首次两请求间隔约1.7秒。系统日志10:48:00.109、10:51:19.837及10:54:55.695均明确记录ActivityManager因Trimming phantom processes杀掉libspatial_proot.so，前台宿主仍存活；现场guest-init成为孤儿，TracerPid=0，浏览器主进程为僵尸，编辑器部分进程残留。其后出现Wayland通信ENOSYS及控制连接关闭。原RUNNING状态与有效Surface只是残留，不能证明应用仍运行或可交互。

固定[AOSP Android16 PhantomProcessList](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/services/core/java/com/android/server/am/PhantomProcessList.java)核对：子进程超过全设备上限时按宿主优先级排序，同优先级较老进程优先清退；前台服务不豁免数量限制。[ActivityManagerConstants](https://raw.githubusercontent.com/aosp-mirror/platform_frameworks_base/android16-release/services/core/java/com/android/server/am/ActivityManagerConstants.java)默认32，读取activity_manager命名空间max_phantom_processes。现场dumpsys确认32，故不是应用中心并发按钮或GPU初始化报错独自导致此次失效；不以按应用名串行启动绕过根因。

用户明确接受将上限调至256并重启验证，设备配置写入与dumpsys实效256已核对，未关闭子进程监控，不改浏览器或编辑器保护配置，不清rootfs/home。此为设备级资源预算调整，普通APK UID不能自行提供该权限；它不证明默认32条件下双应用可用，也不证明无限进程、后台长稳或重启后配置持续有效。恢复默认使用`scripts/adb-linux.sh shell 'device_config delete activity_manager max_phantom_processes'`；缩回上限前应先正常关闭应用，避免再次清退运行中子进程。

共享运行层已增加独立PRoot存活观察，不等待Guest控制socket或输出EOF；确认退出才进入FAILED并结束待处理启动，未知观察保留状态，旧进程观察不得影响新会话。该变化不恢复被系统杀掉的程序或未保存内容，不伪造子树退出；异常恢复与孤儿回收仍按Phase6.2独立维护。79项运行层单测通过，包括独立退出观察、未知状态保留和取消。最终Debug同签覆盖，无卸载或清数据；APK SHA256为41705fc951fb1818fb75e39fb36b00780c897062d18395bd5de3ca2d7698edbf。无Linux窗口的独立退出实验确认：强制结束当前已核实身份的PRoot后，不到一秒观察到FAILED，日志明确exitCode=137；随后强停并重开APK清理该自有实验会话。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 修复：按用户接受范围将资源上限调至256 | 系统明确因数量清退PRoot，默认上限32 |
| PRoot | 不改：不伪造调用或隐藏子进程 | tracer已被系统杀掉，非已证PRoot调用缺陷 |
| Linux公共环境 | 不改：保留软件包与用户配置 | 当前证据没有依赖缺失或包事务故障 |
| 共享平台 | 修复：独立观察PRoot退出并报告会话失败 | 控制连接存活时原状态仍为RUNNING |
| 应用自身 | 不改：保留已接受启动配置 | 两应用子进程共同触发全设备资源限制 |

最终Debug从正常app_center_open产品入口相隔约1.7秒打开两应用，启动回执均为Command:TimedOut，只代表请求仍在运行；随后实际出窗、PRoot及两应用的TracerPid关联和进程存活确认通过。Chromium实际新标签页与菜单展开/收起正常；编辑器恢复既有项目及终端，File菜单点击响应正常，PixelCopy实际像素已检查。两窗口共存约三分钟后分别发送正常关闭，均收敛为空窗口清单，会话保持RUNNING，未强退图形应用、编辑文档或清理个人资料。本轮仅一轮双窗口产品复验、一次无窗口退出实验，不跑完整GPU/窗口矩阵；长稳、设备重启后的配置持续性、实体头显体验及Release未在本轮证明。两个问题按此限定配置标已解决，不改变应用审核或GPU状态。

复现类别：从应用中心打开Chromium，在其尚未就绪时打开VS Code；系统取证使用scripts/adb-linux.sh读取logcat、dumpsys activity settings及当前Guest进程状态。原始有界证据保存于忽略目录tmp/spatial-device-debug/20261013-115148-893733-collect，仅保留相关PRoot清退行，删除系统日志洪泛产生的大文件；本轮未创建额外探针或测试profile。

## Firefox当前标签崩溃与继承过滤冲突

2026-10-13，Debug客户端1.0.21、Firefox157.0-2、glibc2.43、PRoot现有0001～0008补丁，目标Android16/API36、PICO OS6.2.0。应用中心实际启动日志05:11:12.781UTC，主程序及Wayland窗口已创建，标题为Tab crash reporter；随后内容及媒体子进程反复调用99、data=0、SIGSYS-blocked=0，退出信号31。Linux会话保持RUNNING，父程序TracerPid仍对应存活PRoot，设备实效子进程上限256。本次故障已与前次数量清退PRoot区分，不是尚未发送启动命令。当前libxul.so摘要508a1b6ed393310da65cc291b23e4c52253c85d0998a775a0113cecaab5fb86c，与已签157.0-2构建payload一致。

固定[Firefox157 SandboxFilter.cpp](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/linux/SandboxFilter.cpp)对set_robust_list明确Allow；本轮直接联网取得文件SHA256为5e0d66aeed0fa8551ada38d27c99f073dd7ba72133f2b0f1676b9bce69b062eb，与配方官方源码树一致。其[Trap分发](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/chromium/sandbox/linux/seccomp-bpf/trap.cc)只把正数RET_DATA视为自身回调编号，零标记不是有效回调编号；不能把零标记直接解释为Firefox拒绝此调用。Android16的[Bionic调用表](https://raw.githubusercontent.com/aosp-mirror/platform_bionic/android16-release/libc/SYSCALLS.TXT)及[应用附加允许表](https://raw.githubusercontent.com/aosp-mirror/platform_bionic/android16-release/libc/SECCOMP_ALLOWLIST_APP.TXT)均未包含该接口，但这些上游表独自不能证明目标固件行为，下面以同UID会话实际对照为依据。

最小ARM64静态程序通过现有Debug诊断入口，在同一PRoot及普通Guest UID内运行一次，无GUI、额外会话或安装事务。三个子进程串行使用自身robust_list_head；程序只记录返回值、errno、信号编号和标记，不访问用户资料。独立诊断处理器把真实拒绝返回为ENOSYS，不冒充内核成功，不注入Firefox或产品配置。预定停止线是区分继承过滤与自身过滤，三项完成后停止。

| 对照 | 实际结果 | 判断范围 |
|---|---|---|
| 未加应用过滤器 | 调用失败，errno38，诊断处理器次数0 | 现有PRoot将宿主拒绝转成ENOSYS |
| 添加允许全部调用的过滤器 | 调用失败，处理器收到99、data0，次数1 | 自身允许仍触发继承拒绝，排除该测试策略自身拒绝 |
| 添加显式TRAP85过滤器 | 调用失败，处理器收到99、data85，次数1 | 自身拒绝仍按真实标记交付 |

三项子进程均正常结束，ROBUST_ORIGIN_COMPLETE failed=0。AArch64调用99为set_robust_list；未测宿主内核在其它UID或无继承过滤器时的能力，因此不能写成内核缺少该功能。现有PRoot加速过滤器使用RET_TRACE；对照自身过滤器为ALLOW，故观察到的RET_TRAP来自更早继承规则。真实应用日志与固定允许策略共同指向该宿主限制和PRoot分流兼容冲突；仍未直接转储Firefox每个线程的实际BPF，也未通过产品修复证明所有网页、媒体或其它后续限制已消失。

具体共享机制位于tracee/event.c的SIGSYS分支：guest_seccomp_may_apply为真时，零标记也保守交付给客户端；tracee/seccomp.c现有宿主兼容路径对set_robust_list返回ENOSYS，仅在没有客户端过滤风险时采用。这项保护避免吞掉真实客户端TRAP0，却不能辨别客户端Allow、宿主TRAP0的组合。不能因本次宿主来源已证，就把所有data0改为吞掉；[Linux过滤器规则](https://docs.kernel.org/userspace-api/seccomp_filter.html)规定按动作优先级组合，RET_DATA不携带过滤器身份，同优先级使用较新规则的数据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：记录当前UID对调用99的真实拒绝 | 允许全部调用的独立策略仍收到继承TRAP0 |
| PRoot | 待查：实现按完整客户端策略识别继承拒绝 | 当前仅记录存在过滤器，不能区分来源 |
| Linux公共环境 | 不改：保留glibc与现有依赖 | 固定程序摘要一致，未证缺包导致本次退出 |
| 共享平台 | 不改：不重启会话或更改开窗串行策略 | 会话、PRoot、宿主及其它浏览器仍存活 |
| 应用自身 | 不改：保留现有沙箱与封印检查 | Firefox允许99，未证其规则遗漏 |

建议优先评估共享PRoot的安全兼容修复：保存并准确评估成功安装的客户端过滤规则，覆盖架构、原始参数、过滤叠加、线程同步、fork及exec继承。只有完整客户端策略允许该原始调用且能证明拒绝来自继承宿主规则时，才使用已有宿主失败转换，返回真实不支持的ENOSYS；客户端TRAP0、带编号TRAP、ERRNO、KILL等拒绝必须保留，未知来源仍保守失败。规则快照必须与实际安装字节一致，解决并发修改和TSYNC的观察边界，不能只靠已知调用编号、过滤器存在位或应用名特判。此为候选方法，未实现、未证明足以恢复完整Firefox；不要求为本次分析扩展系统固件或替代架构。

原默认保护配置网页不可用。用户已明确要求Firefox与其它浏览器一样关闭内部沙箱，当前已按Firefox专属启动身份部署内容、RDD、Utility、Socket及GMP配置；共享内存封印及接收检查保持。该接受范围不授予真实namespace能力或完整安全隔离，既有来源诊断保留，当前部署与视频类型见[关闭沙箱部署](#firefox关闭内部沙箱配置与视频解码验证)。

本轮零次新建应用窗口、一次无窗口三项对照。采集现有Firefox Surface时目标已不在当前快照，未重新打开、未取得新的PixelCopy证据，不用早先的有效Surface状态补写本次画面通过。用户窗口和其它应用未由Agent关闭或重启；未换装APK、重装Firefox、修改用户profile、关闭保护或调整系统配置，Release不在范围。原始证据保存于忽略目录tmp/spatial-device-debug/20261013-141209-126553-collect及tmp/firefox-current-diagnosis的结果与来源摘要；临时诊断源码、二进制和设备目录已精确删除。

## Firefox关闭内部沙箱配置与视频解码验证

2026-10-13用户明确要求关闭Firefox内部沙箱，并要求在完成后判断实际视频播放是硬解还是软解。适用Firefox157.0-2、firefox-wayland-unsandboxed-v3，仅限Firefox及其子进程。启动使用官方MOZ_DISABLE_CONTENT_SANDBOX、MOZ_DISABLE_RDD_SANDBOX、MOZ_DISABLE_UTILITY_SANDBOX、MOZ_DISABLE_SOCKET_PROCESS_SANDBOX及MOZ_DISABLE_GMP_SANDBOX；不关闭Android宿主隔离，不改变PRoot的通用信号语义，不设置MOZ_SHM_NO_SEALS，不注入允许Utility外音频解码的偏好。

最终Debug客户端1.0.22已同签覆盖安装，APK SHA256为b1904c2a2259e0fc5ad8b1f5198638214f40ff22874ac54447069b1d45dd03e6；rootfs、home、Firefox profile及登录数据未清除。设备实际clientVersion=1.0.22，主程序环境确认五个关闭变量均为1，无MOZ_SHM_NO_SEALS。Firefox二进制及157.0-2签名包保持原字节，本次只调整启动契约及共享入口版本1.0.22-1；新固定已签本地来源firefox-unsandboxed-20261013-r1包含368包和12个完整依赖合集，元数据摘要a097bd88852c75c7f13598eaa56d606fadc09feefbbc77010c98669be33efd03，目录与文件服务均就绪，旧固定路由保留。

从正常应用中心入口创建一个自有Firefox主窗口，实际Google网页加载、地址栏输入、标签切换及视频播放控件响应通过。此前崩溃留下的Restore Session页能显示，未重置profile或删除会话恢复资料。主程序31689、RDD31860及对应内容进程在采样期间未观察到调用99/SIGSYS退出。正常xdg关闭后Guest在348ms完成close_ticket_closed，主程序和RDD均退出，窗口快照为空，无强制终止。一次辅助命令行远程导航因未接入同一D-Bus会话产生独立profile锁定对话框，已正常关闭；此诊断命令不进入产品启动配置。

视频使用本地H.264/AAC、1920×1080、60fps、30秒样本，SHA256为badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6；Guest ffprobe核对格式。只在about:logging临时启用FFmpegVideo:4及MediaFormatReader:4，未注入解码偏好、独立浏览器profile或额外调试服务。实际Surface出现不同视频画面，第一次截图time=4.383312、frames=265、dropped=80、paused=false、error=null；后续样本循环后time=2.345895、累计frames=1941、dropped=303、error=null。时间回到开头是30秒视频loop，累计帧数继续增长。此为播放及像素证据，有丢帧，不是60fps流畅度或头显声音验收。

| 实际观测 | 结果 |
|---|---|
| FFmpegVideo初始化 | Using preferred software codec h264；Codec AV_CODEC_ID_H264 is not accelerated；IsHardwareAccelerated=false |
| MediaFormatReader视频 | codec=h264；description=ffmpeg video decoder (RDD remote)；process=rdd；hw=false；conversion=AVCC |
| 音频选择 | ffmpeg audio decoder (Utility Generic remote)，未改用Utility外解码偏好 |
| 解码判断 | 本次实际H.264播放为CPU软件解码，不是Android硬件解码；不外推未测的HEVC、VP9、AV1、DRM或具体网站 |

固定[FFmpegVideoDecoder源码](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/dom/media/platforms/ffmpeg/FFmpegVideoDecoder.cpp)在Init记录实际IsHardwareAccelerated，Android MediaCodec分支受MOZ_WIDGET_ANDROID约束；当前包是Linux GTK/Wayland构建，现有宿主Codec服务没有Firefox接入。关闭内部沙箱解决当前过滤冲突，不会自动建立硬解通道。如需Firefox硬解，应另行评估Gecko Linux平台解码器与现有宿主媒体服务的接入、帧传输及生命周期合同；不能只设置启用加速偏好或把GPU合成算作硬解。本轮没有实现硬解，既有宿主权限限制保持。

主机启动/配方/入口/来源49项和app-catalog JVM81项检查通过，最终Debug构建及正常运行检查通过。应用审核保持unverified，管理员对新配置的完整工作流、网站HTML5提示、WebGL、声音及头显最终显示尚未确认；本地样本不自动关闭既有网站问题。该配置属于用户接受的内部隔离降级，不作为宿主能力修复、完整安全或GPU Gate通过，真实namespace限制仍受限；Release不在本轮范围。

本轮完整矩阵0次，正常主窗口开闭1轮，同窗网页与视频采样；辅助锁定对话框1个并已关闭，未关闭其他用户窗口。about:logging已停止，当前模块None；自有视频标签关闭，导航about:blank后正常关闭浏览器。设备上本轮9个精确命名日志、临时页面及视频已删除，未改持久媒体偏好；本地临时控制脚本和逐帧日志已清理，仅保留解码器摘要、关闭事件及Surface证据。忽略目录tmp/firefox-unsandboxed-check/decoder-result.log、window-events.json及tmp/spatial-device-debug/20261013-145343-304623-capture、20261013-145411-558598-capture、20261013-145521-547428-capture、20261013-145625-426596-windows保存本次证据。

## Electron新应用接入

2026-10-13按用户要求接入Discord、Postman、Obsidian、Slack，仅Debug本地testing供给。用户明确接受与Chromium/VS Code同类的内部沙箱关闭配置；当前Android UID下user/PID/mount namespace与真实setuid不可用，复用已有真机证据，不再反复测试保护失败。Electron官方说明其进程沙箱沿用Chromium且--no-sandbox关闭整个内部沙箱；保留Android宿主UID/SELinux，不能视为Linux浏览器内部隔离已实现。

官方Postman12.32.1提供Linux ARM64 tar.gz，Obsidian1.14.4提供ARM64 tar.gz；主程序摘要与e_machine=183已核验。Obsidian包内btime/get-fonts两个.node为e_machine=62，此上游包差异未修改，当前测试笔记库可打开，涉及这两个模块的功能仍未验证。Discord下载页ARM64选项属于Windows，Linux入口未提供已确认ARM64；Slack Linux下载未提供已确认ARM64。用户已明确接受两款使用标注非官方的ARM64 Electron客户端；Discord采用Vesktop1.6.7社区Deb，Slack采用Slacky1.0.0社区ARM64网页封装，原始Deb版本1.0.0-39。两者保留社区程序，不安装x86主程序，不冒充厂商原版。

新tar.gz封装保持原始资源树及锁定主ELF，映射至包内固定usr/lib目录，提供有界结构化命令和desktop，不执行下载脚本或安装脚本；来源URL/hash、主程序hash、包版本和启动profile入配方。固定根映射、越界/重复及外部链接拒绝主机3项通过。使用说明留空，数据清理策略未核实因此不启用。

上游依据：[Postman官方ARM64下载](https://www.postman.com/downloads/)、[Obsidian官方发行](https://github.com/obsidianmd/obsidian-releases/releases/tag/v1.14.4)、[Discord官方平台下载](https://discord.com/download)、[Slack Linux下载](https://slack.com/downloads/linux)、[Electron进程沙箱](https://www.electronjs.org/docs/latest/tutorial/sandbox)。本轮只做每款一次顺序正常入口检查，最大一个自建测试窗口，确认实际Surface及启动页后关闭自建窗口；明确失败先定位，不进行完整窗口矩阵，不清用户数据或登录。APK Release与账号功能验收不在本轮。

社区来源：[Vesktop1.6.7](https://github.com/Vencord/Vesktop/releases/tag/v1.6.7)、[Slacky1.0.0](https://github.com/andirsun/Slacky/releases/tag/v1.0.0)。两款主ELF已核对e_machine=183及固定摘要，GPL-3.0-only/MIT许可随配方保留；应用中心标题分别为Discord、Slack，简介使用正式产品描述，详情简介下以独立的柔和红色文字标示“该应用为社区客户端”。Slacky仍为网页封装，来源记录在配方元数据而不混入标题或简介。两款采用现有Deb封装，不引入自建浏览器或新的通用Electron运行时。

当前供给electron-apps-20261013-r3与客户端1.0.25匹配，372个冻结包、16个完整合集、18个下载入口。verify-bundles检查签名目录、合集大小/hash、成员表、gzip CRC及统一DB通过，合计9667338022字节；服务器129项、客户端目录/模块边界、app与package-manager单元测试及Debug assembleDebug通过。同签名Debug APK覆盖安装成功，未卸载、未触发数据重置，原有安装记录及登录资料保留。四款应用的商店简介已按正式产品文案核对；真机目录报告Discord/Slack正式名称，图标审计确认Discord、Obsidian、Postman、Slack及新绘制的SpatialStudio播放器均由APK图标资源解码，其中播放器图标为独立原创资源，不再复用mpv。未生成或安装Android Release。

首次从旧版同时升级Vesktop和Slacky时，目标Vesktop合集已完整下载但安装前失败；计划还含Slacky升级，而原校验器仅接受同目录已缓存的其它应用合集。package-manager现于提交前按签名安装回执补齐计划涉及的其它应用完整合集，仍校验目录版本、大小、SHA和成员一致性；主机测试覆盖双应用升级、损坏缓存修复和错误签名回执拒绝。最终Debug从Vesktop更新入口完成同一签名事务，Vesktop1.6.7-2、Slacky1.0.0-2均已安装。两款升级后各从应用中心正常入口打开一次，实际Surface有效且PixelCopy有非单色像素；自建测试窗口逐一关闭。调试同步启动回执仍为Command:TimedOut，不能据此否定实际出图。社区客户端提示的排版由Compose实现并经客户端测试覆盖字段流转，头显颜色与最终合成仍由用户目视验收；账号功能未在本轮读取或验证。

正常入口顺序验证，每款一次安装和打开，最大两个实际Surface：Vesktop关闭首窗后后台再次弹出窗口，与Slacky检查短暂重叠；已按精确窗口ID关闭本轮全部测试窗口。Postman真实Surface显示登录页，点击“Continue without an account”后显示轻量API Client的GET请求编辑界面；Obsidian真实Surface显示中文首次启动页，点击“快速开始”后产生测试Obsidian Vault并显示欢迎笔记及关系图；Vesktop首次设置完成后先显示ERR_CONNECTION_RESET，session output显示https://discord.com/app连接重置，同一进程随后自行显示Discord中文登录页；Slacky真实Surface显示Slack中文工作区登录页。四次调试open同步回执均为Command:TimedOut，但各自创建了有效Surface且实际画面可见，不能把此回执单独判为启动失败。首次Discord连接重置原因未定位，未改网络或应用；账号登录、Postman实际请求、Obsidian扩展与两个x86模块、Discord聊天/语音、Slack消息/通知及头显最终合成均未验证。四款测试窗口关闭后无Surface；稍后另有Thunar窗口出现，未干预。Debug登录资料及Linux文件未主动清理。

| 层级 | 当前处理 | 依据 |
|---|---|---|
| 宿主限制 | 保留现有Android网络与隔离，不作设备控制修改 | 四款主程序均有实际Surface，Discord后续可加载登录页 |
| PRoot | 暂不改 | 未取得可归因于PRoot的失败系统调用 |
| Linux公共环境 | 暂不改 | Postman与Slacky在线页面可见，Discord自行恢复 |
| 共享平台 | 记录调试启动回执超时，按实际窗口判断启动 | 四次回执超时但窗口均显示，原因为未定位 |
| 应用自身 | Vesktop暂不改；登录后功能由用户验证 | 首次连接重置后同进程加载登录页 |

## Firefox现有窗口新网页连接停滞

2026-10-13用户报告Firefox突然不能联网，Chromium仍正常，并保留Firefox窗口。首次检查时设备Android16/PICO OS6.2.0，运行中的Debug客户端为1.0.22，Firefox157.0-2使用firefox-wayland-unsandboxed-v3；进程14721由存活PRoot31647跟踪，五个Firefox内部沙箱关闭变量在主进程及Socket子进程14870均生效，Android原有隔离仍在。最小验证复用用户原Firefox窗口win-7479c176-0967-4287-876f-372ea77ba6f2，只在该窗口临时增加诊断标签，未由诊断操作重启、换装或改动用户profile。

原哔哩哔哩首页Surface可见且轮播图改变；这些像素不能证明新网络请求成功。在同窗新标签访问https://www.baidu.com/，地址栏持续显示加载状态，页面停留New Tab，超过一分钟未取得新内容；Firefox控制台SearchSuggestionController另有HTTP request timeout，但该错误不单独证明百度主请求失败点。相同Guest会话、相同Android应用UID的curl访问百度返回HTTP 200；Android Wi-Fi显示VALIDATED，默认及IPv4 curl均成功，IPv6单独请求报无法解析该域名。当前Firefox about:networking的DNS Lookup返回百度IPv4地址182.61.200.108及182.61.200.110，HTTPS RR显示NS_ERROR_UNKNOWN_HOST；nsHostResolver短时日志同时显示原生A记录解析成功、TRR未启用。HTTP和Sockets表在采样时为空，Socket进程存活且只见2个socket FD，未直接证明套接字创建调用失败。现有profile未见用户自定义network.proxy、network.trr或network.http偏好；当前浏览器运行时状态仍可能不同于磁盘配置。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持现有网络权限与Wi-Fi设置 | 同UID Guest curl HTTPS返回200 |
| PRoot | 待查：仅在取得具体socket调用差异时修复 | Firefox未见有效连接，curl共用PRoot成功 |
| Linux公共环境 | 不改：当前DNS及TLS基线可工作 | Guest curl成功，Firefox A记录已解析 |
| 共享平台 | 待查：区分窗口生命周期与浏览器网络 | 页面停滞时Surface有效，后因不可见分离 |
| 应用自身 | 待查：定位连接调度及Socket进程 | Firefox DNS成功但HTTP/Socket列表为空 |

首次诊断未取得Firefox主请求具体失败的系统调用或网络错误码。随后设备上的SpatialStudio更新并重启至Debug1.0.25，原进程和窗口已不存在；Firefox157.0-2从应用中心重新打开为新窗口win-4a22214f-0901-478d-826b-7e9dd96c46fd，原用户会话显示“Restore Session”恢复页，未点击“Start New Session”或“Restore Session”。仅在新标签访问同一https://www.baidu.com/，浏览器成功显示百度首页和当前热搜内容，随后关闭自建标签并保留恢复页窗口。此结果证明新进程当前可联网，不能证明旧进程停滞的根因已修复，也不能区分进程重启和客户端更新的影响；问题保持待定位，不修改产品代码。原窗口消失前曾因PICO可见性变为0而Surface分离，当时Firefox主进程及Socket子进程仍存活，未取得浏览器崩溃证据。首次诊断的短时nsHostResolver/nsSocketTransport日志及其临时文件已在进程结束后清理；忽略目录tmp/spatial-device-debug/20261013-151310-506302-capture、20261013-151857-150346-capture、20261013-152036-465816-capture、20261013-154657-018776-windows、20261013-222343-920413-capture、20261013-222525-690609-capture及20261013-222611-896849-capture保存画面/窗口证据，不进入Git。本轮未执行Android Release验证。


## Firefox157.0.1供给与软件版本展示

2026-10-14按用户要求保持Firefox当前正式软件版本，并核对其它应用的官方版本身份。取证时设备Firefox的application.ini为Version=157.0，pacman已安装包为157.0-2；1.0.29是SpatialStudio客户端清单版本，从未作为Firefox包版本。上游Arch Linux ARM已提供157.0.1-1，Mozilla正式源码及发布说明为157.0.1；来源为[Arch Linux ARM包页](https://archlinuxarm.org/packages/aarch64/firefox)、[Mozilla发布说明](https://www.firefox.com/en-US/firefox/157.0.1/releasenotes/)及[固定官方源码](https://archive.mozilla.org/pub/firefox/releases/157.0.1/source/firefox-157.0.1.source.tar.xz)。不把更新版本写成旧网络停滞的根因修复；用户已确认当前联网正常，原故障原因未明。

157.0.1源码SHA256为483bedee9059df2479e4531c443b1073c6ebaed3570bda0c164eb562ee241c4c，现有封印补丁在应用前后均通过检查，完整源码编译与Mozilla打包通过。上游157.0.1-1包的Arch Linux ARM签名通过，usr/lib/firefox之外的成员、文件内容及链接与固定157.0-1基包完全相同；新适配包仍用固定基包和冻结依赖，替换完整Firefox程序资源树。项目签名包157.0.1-2包含Version=157.0.1，包SHA256为960211e2119679b9d3eb16d7321e55138073c24de104c642a451162b74c323ef；属于官方源码加项目共享内存补丁的适配包，不是未经修改的官方二进制。仅Firefox专属五项内部沙箱配置沿用用户已接受范围，Android宿主边界与封印检查保持。

客户端清单1.0.29保留1.0.28的其它应用版本，仅Firefox升级为157.0.1-2，共享入口包为1.0.29-1。固定本地testing来源firefox-157001-20261013-r1包含372包、16合集及18入口，目录SHA256为f0659fe29aa7da9413f6eb5fe27a37156dc56d9ec05e8741b76ed8f7f0abf020；16合集的签名目录、大小/hash、成员、gzip CRC及统一DB核验通过，总计9667368947字节。源码供给区分上游构建基包与最终适配包版本；显式厂商更新要求可验签的历史来源及相同base/overlay/runtime/架构，依赖仍由原冻结成员和锁定签名核对。目录与HTTPS服务最终均就绪；HTTPS重载时校验历史合集超过启动脚本短时等待预算，没有重新启动或跳过校验。

应用中心此前显示完整pacman包版本，包含epoch和发行包/项目修订；没有使用SpatialStudio客户端版本替代软件版本。现在display.softwareVersions按经核实的精确包版本映射实际上游软件版本，APK中的presentation携带映射，CatalogStore解析，StoreMerger按实际已安装版本或未安装供给版本选择，详情页显示softwareVersion；原version字段继续绑定下载、事务、审核与数据策略。未知版本或非匹配入口保持实际包版本，不能借用新版或其它包的映射。社区客户端采用其真实客户端软件版本，平台播放器采用项目自有版本；下表只描述当前固定供给，不代表这些应用都是各自上游最新发行。

| 应用 | 软件版本 | 精确安装包版本 | 版本归属 |
|---|---|---|---|
| Firefox | 157.0.1 | 157.0.1-2 | Mozilla官方源码，项目适配 |
| Chromium | 153.0.8010.36 | 153.0.8010.36-5 | Chromium官方源码，项目适配 |
| VS Code | 1.140.0 | 1.140.0-7 | Microsoft官方ARM64 payload |
| QQ | 3.2.34-53644 | 5:3.2.34_53644-3 | 腾讯官方ARM64 payload |
| Mousepad | 0.7.0 | 0.7.0-1 | Arch Linux ARM官方包 |
| Thunar | 4.20.10 | 4.20.10-1 | Arch Linux ARM官方包 |
| GIMP | 3.2.6 | 3.2.6-2 | Arch Linux ARM官方包 |
| mpv | 0.41.0 | 1:0.41.0-6 | Arch Linux ARM官方包 |
| imv | 5.0.1 | 5.0.1-4 | 官方源码，项目适配 |
| LibreOffice三入口 | 26.8.0 | 26.8.0-2 | Arch Linux ARM官方包 |
| Moonlight | 6.1.0 | 6.1.0-9 | 官方主程序及项目媒体适配 |
| Remmina | 1.4.43 | 1:1.4.43-3 | Arch Linux ARM官方包 |
| Postman | 12.32.1 | 12.32.1-1 | 官方ARM64 payload |
| Obsidian | 1.14.4 | 1.14.4-1 | 官方ARM64 payload |
| Discord卡片 | 1.6.7 | 1.6.7-2 | Vesktop社区客户端，不是Discord官方客户端版本 |
| Slack卡片 | 1.0.0 | 1.0.0-2 | Slacky社区客户端，不是Slack官方客户端版本 |
| SpatialStudio播放器 | 1.0.0 | 无Guest安装包 | 项目自有Host应用 |

服务器141项、app-catalog 83项和app 99项单测通过，Debug assembleDebug及模块边界通过。最终APK内部注册表明确Firefox包版本157.0.1-2、软件版本157.0.1及客户端1.0.29；APK SHA256为1de5c5f08e13271889f74c8d20a259f6a85a8f6f37b86fa31816ff8f62f9714d。设备重连后先确认无Linux窗口，再同签名覆盖安装该固定APK并恢复本地服务反向端口；未卸载、重置或清除home。app_center_refresh返回clientVersion=1.0.29且catalogAvailable=true，app_center_update沿用正常签名安装路径，事务Completed、error=null；设备application.ini为Version=157.0.1，pacman本地记录firefox-157.0.1-2，安装与目录条目均返回softwareVersion=157.0.1。

本轮完整矩阵0次，仅从app_center_open正常入口创建1个Firefox测试窗口，截图1600×1215显示新标签页，点击其百度入口后实际Surface显示HTTPS百度首页，地址栏、页面正文和动态内容正常；正常请求关闭后Firefox窗口已移除，另有QQ窗口保留未操作。启动结果仍为Command:TimedOut，与此前浏览器长驻命令的超时行为一致，实际窗口出图、点击导航和关闭成功，不能以命令超时单独判断启动失败。设备回执及实际像素验证了当前正常访问；旧网络停滞根因仍未定位，不宣称升级修复该根因。详情UI消费的软件版本已由真机目录状态核对，头显详情目视、新版媒体解码与完整审核未验；旧157.0-2的H.264软解证据不代替新版实播。Android Release不在范围。忽略目录tmp/firefox-upgrade-20261013保存构建、签名、合集、固定APK及部署回执，实际Surface取证在tmp/spatial-device-debug，不进入Git。

## 微信 Linux 部署验证

2026-10-14，PICO Swan B3110、Android 16/API 36、PICO OS 6.2.0、Arch ARM rootfs 20260815，使用现有Debug APK、本地testing基线及单PRoot/Smithay会话。微信为Guest Linux应用，初始应用中心未提供；本轮检查官方ARM64程序能否复用QQ的厂商Deb封装供给。

[腾讯官方Linux页面](https://linux.weixin.qq.com/)显示4.1.13并提供ARM Deb；实际下载包身份为wechat 4.1.13.26、arm64，2026-10-12生成，大小211858460字节，SHA-256为`374732eda88a6f3a7e4eb315e64e5fac73ef17923d504d242964f19ed1b80c75`。链接为可变化的最新版入口，构建以固定hash拒绝上游替换；未取得腾讯独立包签名。许可证按厂商服务条款记录LicenseRef-WeChat。主程序`/opt/wechat/wechat`为AArch64 ELF，SHA-256为`71e22a172018bf250b7b70493382bf55024727144eb7f13cf9b312cdf02e5bbc`，RUNPATH为ORIGIN；主程序内置Qt 5.15.14及Wayland实现，不需要当前尚未实施的XWayland。

最小诊断将原payload放入Guest临时目录，HOME和XDG配置/缓存/数据目录单独指定，以`-platform wayland`启动，未添加QQ的`--no-sandbox`、`--disable-gpu-sandbox`或忽略黑名单选项。实际进程创建640×380有效Surface，PixelCopy显示完整扫码登录界面；点击自身关闭按钮结束测试。登录窗周围透明区域仍占内容尺寸，属于厂商Qt布局的现象，头显舒适度未验。

附属进程日志出现udev monitor、inotify配置读取、DRM render node权限及ANGLE EGL初始化错误；这些非致命日志未阻止登录窗出现，但不能据此证明内置浏览器、音视频或真实GPU加速可用，也不能从未显式关闭沙箱推断实际内部隔离成功。未登录或采集账号/聊天/文件内容；扫码图像只用于私有瞬时检查，不进入Git。Android Release不在本轮范围。

[应用配方](../../AppCenterServer/apps/wechat/app.json)与[版本锁](../../AppCenterServer/apps/wechat/versions/4.1.13.26-2.json)保留厂商payload，不执行Deb维护钩子；共享封装工具按锁定主程序hash创建`/usr/bin/wechat`相对软链接。配方依赖Qt动态使用的Wayland、字体、GL及官方运行库，标准包wechat 4.1.13.26-2为263548008字节，SHA-256为`44c05adab8c45c48edbd3c126a8f31fbe5bb22f11affcdf08a9b7361a7cc3b65`，已通过项目OpenPGP签名验证；CJK字体复用固定基线的文泉驿微黑，避免新增不在冻结输入中的Noto字体包。厂商命令/归档20项、配方31项及应用目录84项主机检查通过，本地签名发布`wechat-center-20261014-r2`完成373个包、19个下载入口和17个完整合集；全部合集及内部成员核验通过。微信合集为771791847字节，SHA-256为`e783848b2f4c88954675c821a983f29bd8c780e3c0380f233d9a9467c93725b5`，含143个包、288个文件成员；配套[客户端1.0.32清单](../../AppCenterServer/apps/client-versions/1.0.32.json)同时保留LibreOffice26.8.0-3，未回退其它应用版本。

最终Debug1.0.32构建、模块边界检查和同签名安装通过，应用数据保留。应用中心正常包事务完成微信签名安装，列表核验确认category=SOCIAL、来源DOWNLOAD、安装后操作OPEN，固定官方图标512×512；数据清理操作未启用。安装Gate修正为分别读取候选目录与精选目录，并仅检查本次目标图标；全目录审计仍检查全部图标，本轮不声称其它应用图标均达标。正常应用中心入口创建中文登录窗，随后用户已打开登录后的公众号文章；账号数据库、凭据与消息正文不进入日志或Git，主窗私有截图检查后删除；应用审核保持unverified。

### 文章滚动花屏：独立复现指向公共GPU链路

2026-10-15，微信4.1.13.26-2、文章进程WeChatAppEx的版本串Chrome144.0.7559.236，主程序Qt5.15.14；两者不能混同。GPU供给为Mesa26.2.2的A840 GPU blit清屏修订，实际驱动SHA-256为`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`。实际EGL上下文GL_RENDERER为`ANGLE (Qualcomm, Vulkan 1.4.354 (Adreno (TM) 840 (0x44050A31)), turnip Mesa driver-538.2.2)`，ANGLE版本为2.1.26681、厂商hash e3a9eb7146c8，确认文章使用ANGLE→Vulkan。厂商原始可执行文件不作产品补丁，应用审核保持unverified。

用户报告启动及滚动后仍异常；原文章1143×1105连续12帧与28次短滚动，第3～11帧持续整窗块状错位，包含正文、工具栏和底栏。实际为L0共享内存提交，不能从L1计数为零推断生产端未使用GPU。此前静态画面及短采样正常遗漏了异常，不能判定已修复；共享FBO尺寸检查也未被证明是文章故障的根因。

严格同帧宿主诊断APK SHA-256为`3cb98a159a745e9ec00113313a926697ff80a5e461fe794ef318565701cc675a`。源图在Host导入前复制，同次GPU输出在绘制完成、swap前读回，再复读源图；只持有WlBuffer对象，不额外持有Smithay缓冲释放引用。源图ARGB8888、1153×1115、stride4612、offset0、scale1；16帧中索引2/6/8/10导入前已损坏，同次输出对应损坏，全部源图前后逐字节一致。清理宿主诊断后的Debug仍复现；损坏不是由此次Host导入或绘制新引入，不能凭此单独归责厂商应用。

函数边界诊断进一步捕获GL读回刚返回的损坏图。实际为glReadPixels、BGRA/UNSIGNED_BYTE、1153×1115，pack row length0、skip0、无PBO、默认读framebuffer；直接写入Chromium共享映射。完整采样16张中索引8/13损坏，236次调用全部无PBO、未见GLES映射，排除该轮由切换PBO触发的假设。对应Vulkan图像到缓冲拷贝使用GENERAL布局、offset0、rowLength1153、imageHeight1115，尚未发现这些实参越界。

同帧对照分别覆盖CPU输出行跨度、实际GPU拷贝宽度及独立GPU目标，附加输出不用于显示，各组结束恢复所触及的GL状态；重复紧密读回作为时间控制。

| 对照 | 有效结果 | 限制 |
|---|---|---|
| 原始、紧密重复、1280像素CPU行跨度、再次紧密 | 16组全部逐字节一致，索引6/14损坏 | 实际Vulkan拷贝宽度仍1153，只改变CPU输出打包 |
| 原始1153宽、紧密重复、1152宽、再次紧密 | 16组公共像素全部一致，索引1/5/9/13损坏 | Vulkan确认对照行距改为64字节对齐，不支持未对齐读回假设 |
| 原始、紧密重复、blit到独立1280宽RGBA8目标、再次紧密 | 蓝色区域16组全部一致，索引8损坏；目标均完整、源GPU图像身份不同 | 支持源GPU图像已损坏，尚不能区分绘制指令与驱动执行错误 |

独立目标组使用Debug APK `076cb3bb09e23bc16089fea9bcd08f0dee004a0145036ea91e74273c9369d4b8`、宿主PID24553。第一批位于文章下方且16组全正常，没有用于证明花屏来源；返回蓝色区域一次PageUp立即捕获严重损坏，随后仅经pidfd核验重启GPU子进程、保留文章位置后取得上述有效损坏组。原始读回始终来自同一GPU图像，不能从较早的四组周期推断轮换图像故障。该损坏帧SHA-256为`bedda06a4401866ce1050de237167f7d8927db4b7333e1e36e21e5f361085765`。

使用锁定Mesa26.2.2已有的[TU_DEBUG_FILE运行时诊断](https://docs.mesa3d.org/drivers/freedreno.html#runtime-toggling-of-tu-debug-options)，在同一宿主PID24553、文章PID10410、GPU进程10445、同一蓝色区域内切换模式，各组16帧及64个平衡上下键，不重开文章。该文件只由临时AppEx入口声明，不改变其它应用或默认环境。启动日志确认专用文件监听；该产物编译掉了mesa_logd运行时变化日志，未把日志缺失当作开关无效。以设备同hash ELF的变量读取及通知函数指令核对tu_env.debug位置，只读取其8字节状态、不修改内存，直接核验每组标志及结束后的0x1默认值。

| 同进程绘制模式 | 实际标志 | 花屏帧/采样帧 |
|---|---|---|
| 默认，切换前 | 0x1 | 5/16 |
| 系统内存绘制 | 0x9 | 0/16 |
| 恢复默认 | 0x1 | 4/16 |
| 强制GMEM | 0x1001 | 8/16 |
| GMEM及3D附件载入 | 0x201001 | 11/16 |
| GMEM及禁用硬件分箱 | 0x1005 | 8/16 |
| GMEM及全缓存同步 | 0x1201 | 5/16 |

默认→系统内存→默认的可逆对照支持故障与GMEM相关绘制路径有关；系统内存模式仍由GPU绘制。这不是修复验收，也不能单独证明某条驱动指令错误或排除ANGLE发出的附件/同步操作问题。3D载入、禁用分箱及全缓存同步均未消除花屏，不采用这些开关作产品补偿；未将强制系统内存模式写入微信配方或全局环境。

既有明确生效的disable-partial-raster和noubwc对照仍花屏；早期sysmem正常而恢复默认也正常的跨进程采样不构成因果证据，已由上述同进程对照取代。临时1280源宽仅减轻大图异常，没有消除故障，已撤回。独立普通应用UID检查中，Zink→Turnip及ANGLE→OpenGL的清屏、纹理、BGRA/PBO及非默认打包布局检查均通过；实际ANGLE→Vulkan的三宽度读回72帧、原文章图片完整纹理绘制24帧均正确。强制GMEM下有CPU预期像素的完整图片与非零偏移局部绘制再各24帧通过，尚未独立复现文章的实际调用序列；不能据此宣称GMEM整体正确或应用已修复。

同进程GMEM对照后的部分独立检查曾被宿主退出打断，没有执行的多次绘制及模板附件探针不记为失败或通过。随后在Debug APK `b25b31834c9f5b3c9c01ef68b2026b99b419dc6d1d7841aff575d4ed0de22e10`、宿主PID28410下补完RGBA8及STENCIL_INDEX8附件、强制GMEM、非零偏移局部绘制，24帧与CPU预期一致，GL错误0。单个正确原语不能覆盖真实文章的调用组合。

使用缓存的Arch Linux ARM官方Khronos验证层1.4.363.0-1，重新核验签名有效；CURRENT-VALIDATION-ENABLED明确包含核心与同步检查。Debug APK `9a2321926b78c4ada9650db1e8dd598ce63845d7b21f54dd1756b97a34c695db`、宿主2680、文章GPU29763中确认实际映射该层，同窗32组平衡上下键及16帧PixelCopy采样，索引3/8/9/12/13/14/15花屏，宿主在本组内不变；日志未报告同步hazard，但同步检查存在覆盖限制，不能据此证明所有同步正确。

实际文章报`VUID-VkRenderingAttachmentInfo-None-12256`：动态绘制启用multisampledRenderToSingleSampled时，单采样颜色及模板附件storeOp为STORE，resolveMode仍为NONE，不符合[Khronos附件规则](https://docs.vulkan.org/refpages/latest/refpages/source/VkRenderingAttachmentInfo.html)。同一错误也出现在24帧完全正确的独立4倍采样程序中；两项设备创建VUID同样出现在正确程序中，均未认定为花屏原因。只读转发记录进一步确认：4倍采样实际用于32×64/64×64的R8小图及模板附件，1153×1115主图为RGBA8单采样、未启用该扩展，典型一帧14次索引绘制。记录限每进程3000行，只含附件、区域和绘制元数据，不含纹理、shader或正文。

准备转发取证时旧宿主2680因PACKAGE UPDATED退出，Android记录为installPackageLI；身份断言阻止了向旧PID发送信号。本轮未换装宿主。更新后的Debug APK为`77f02349d2e5462f8db46df625dd654184b3b8c3ee8ff4f57c6be0e28c35735c`、宿主15951，重新核对现存文章后通过pidfd只重建GPU3802，保留文章3422与窗口。替换GPU10609下取得上述元数据，同窗8帧暂正常；不与旧APK合并为同版本回归，也不记录为故障改善。

针对实际主图构造不出窗的GLES独立程序：1153×1115、BGRA纹理采样至RGBA8目标，每帧清屏后14次索引矩形绘制，逐次更新顶点缓冲，以CPU计算完整预期像素；没有运行微信页面、聊天或空间窗口合成。固定驱动仍为上述SHA-256，普通应用UID、同一PRoot会话、GPU主路径。下表均已检查原始像素，错误图呈现与文章一致的整图条块错位。

| 独立程序及条件 | 有效失败 | 错误图SHA-256 |
|---|---|---|
| 厂商ANGLE→Vulkan，验证层及监听器、无逐绘制转发 | step0/1正确，step2有1024531个错误像素，GL错误0 | `15e8841a9df1374e3907b08fa0ecbd2a750e5dc6f4b706c7321a26f1f52f6e02` |
| 厂商ANGLE→Vulkan，移除验证层、转发器和监听器，启动标志0x1001 | step0～2正确，step3有1030693个错误像素，GL错误0 | `77f7f7b19c7a247222106c4d0bab77a716e786284aab93785811ea770b33e09e` |
| Mesa EGL/Zink→Turnip，同样移除诊断层及监听器，启动标志0x1001 | step0～7正确，step8有905834个错误像素，GL错误0 | `2cc044198a1a9474205687caf214f5abcd6495fc8c77034e18b731b770f9fbc5` |

Zink程序实际报告GLES3.2 Mesa26.2.2、zink Vulkan1.4 Adreno840 MESA_TURNIP。因此微信页面逻辑、Host窗口显示和厂商ANGLE独有实现都不是复现的必要条件，排查收窄至两条前端共用的Turnip/KGSL及公共运行链路；尚未定位具体驱动指令、缓存或资源复用错误，不能将层级收窄写成已修复。

后续样本显示故障具有间歇性：带Host等待及不带Host等待的两套同进程GMEM/GMEM加unaligned_store/恢复GMEM/系统内存对照各64帧均正确，标志分别0x1001/0x5001/0x1001/0x9且退出前恢复0x1；原二进制单独开启unaligned_store及恢复gmem也均24帧正常，缺少恢复后的失败基线，不能证明存回开关有效，已停止该开关尝试。无纹理坐标颜色24帧正常也不能单独证明纹理上传有错。首次失败后才读取输入纹理与目标的变体24帧、循环滚动量的256帧，以及保留原二进制的退出回调24帧均未触发失败分支，输入纹理完整性和目标复读在独立程序中仍未取得证据；不把未执行的诊断分支记为通过。

最小复现的ANGLE与Zink源码SHA-256分别为`7772d8a8c0ec0d43abae2d5b471032fd6925a5b2e21b760b09496657373afaa3`、`c0970b38df0fc457d4eb675f30bf44435f94cb42e13fc20b6dbfa3460495bd1a`，二进制分别为`2c18e0f3a71f92bb4ad39885cfa95f847f492a55380a5774cd0e1ee81b6996bc`、`7d84a3b6cb7b7ae320e363201f557b019cfaebb919641c04a94692a4cf016236`，仅保留在忽略缓存tmp/wechat-cause供未结束的驱动定位复用，不进入产品或应用供给。公开参考BGRA为1153×1115，SHA-256 `1cbe68f00e18c6aace7963076da15628e3898c14429fbe5bfebffcf75333cdd9`；每次独立采样有24帧和30秒停止线，延长采样仅用于上述后置读取变体。

收尾已恢复厂商原始入口SHA-256 `5b7d8e57c5c5b55664699e9896e578c1189614156fd62d6497b9d720ce4ce3e3`。当前文章Surface已无效，但诊断GPU仍驻留，随后仅结束该文章3422/GPU10609进程树并确认两者退出；宿主15951保留，未清微信账户或用户数据。设备本轮37项Guest诊断文件及3项暂存文件已清理，包括验证层、转发器、预加载库、探针、像素和驱动控制文件；未改变微信厂商payload、应用配方、GPU供给或全局默认，当前没有保留实验开关。下一步应以独立负载定位共享GPU错误，原文章与主窗问题仍开放。

继续独立定位的离线结果：三张既有错误图采用8像素连续块唯一匹配，ANGLE无诊断层图有20292个错误匹配，全部保留横向32像素块内坐标，20262个保留逆滚动后的纵向8行块内坐标；Zink图17256个错误匹配两项全部保留。横向错位常按96像素步进，与A840分块宽度对齐一致，支持检查输出分块布局或步幅，但该规律不能独自证明GMEM寄存器错误。

随后使用完全由程序生成的逐像素坐标纹理，仍采用14次索引绘制，独立取得两次新的失败现场；不需要打开微信或读取文章内容。1152/1153/1248/1249/1344/1345宽度序列中，1152宽4帧正确，1153宽step2有1157612个错误像素，GL错误0；目标再次读回逐字节相同，SHA-256为`20007f9004be616eddb5aee3bbdd9cf3f1f4b4edcdb238e67c1b56cf4875f23f`，立即读取输入纹理则所有像素正确、FBO完整。后置CPU命令取证程序在首种1152宽step20有1156608个错误像素，重复读回SHA-256为`eefd140ac04e53ca3568db5080172ca62dfaeb9713ebcb1928e95d3ad3f3a8e6`，输入纹理同样完整。因此输入上传损坏及尺寸切换均不是这两次复现的必要条件，早期未执行的输入检查已由这些有效失败现场补足。

1152宽失败现场的三次提交中，相关BO仍映射、CPU命令解析无缺失；GRAS_SC_BIN_CNTL、RB_CNTL、SP_BIN_SIZE、TPL1_BIN_SIZE、TPL1_A2D_BIN_SIZE、全部RB_MRT_GMEM_DIMENSION及RB_RESOLVE_CNTL_3均编码1152×1120，未发现CPU提交尺寸错误。该记录不等于绘制期间的GPU执行状态。普通UID只读KGSL属性为GMEM18MiB、highest_bank_bit16；抢占计数接口返回EOPNOTSUPP，不能据此推断是否发生抢占。失败原图、元数据和源码保存在忽略目录tmp/wechat-cause/root-independent。

版本边界：宿主15951在2026-10-15设备时间20:12:44被PACKAGE UPDATED/installPackageLI终止，1152宽step20失败发生于20:12:09，本轮未安装APK。此后检查属于Debug APK `38d6e94e33f31ed97bdca5ff150d61d5c12cf3ae61c393a0af6097ccb2aa4678`、宿主16068，实际GPU库hash不变。更新后的各组未捕获新失败，不能把不同APK、不同背景负载的结果合并为回归或修复证明。

| 后续独立诊断 | 有效结果及边界 |
|---|---|
| 原始程序、坐标纹理、两个Guest尺寸并行、原厂GLES与Guest无窗口共存 | 短组各24帧正确；长组原厂512帧及Guest192帧正确；未形成失败对照 |
| 相同13个分块寄存器值的CRB/PKT4/恢复CRB写法 | 各64帧及各512帧均正确；替换次数和解析完整性已核实，不能证明包形式是根因，已停止干预 |
| 单context ringbuffer抢占粒度 | 默认组192帧正确，缺少失败基线；粒度修改组与恢复组未执行 |
| 提交末尾8个寄存器快照 | 192帧、576次提交正确；哨兵核验输出槽已写入，但提交末尾不代表绘制中的状态 |
| 只读同步调用元数据 | 192帧正确，576次提交、551次时间戳等待、583次退休时间戳查询、poll调用0；未证明源码可疑poll分支参与故障 |
| 临时上下文优先级对照 | 原厂512帧、Guest192帧均正确；Guest接受15，原厂请求1被内核改回8，未证明发生预期跨ring抢占，已停止干预 |
| 去拦截基线与单个subsurface空间窗口共存 | 分别192帧正确；自建窗口按30秒超时退出并解除Debug可见性固定，未关闭其它窗口 |

本地锁定Mesa26.2.2源码复核：Gallium的fd6_gmem.cc与Turnip的tu_cmd_buffer.cc均用上下文寄存器批量包写入上述A8xx分块尺寸，不能仅凭命令包类别推断错误；临时包形式对照也未提供因果证据。kgsl_syncobj_wait_any的poll返回判断与时间戳选择方向仍是独立源码疑点，没有原故障调用证据，不作为本问题根因或修复依据。后续逐像素分析已确认下面的布局错配机制，尺寸状态失配的具体来源仍未定位。

用户要求限制诊断侵入程度后，暂停新增进程注入、GPU命令改写、上下文参数干预、换装与重启；后续先分析已有证据和本地源码，仅做必要只读真机核验。此前关于“不允许显示”提示由某类操作触发安全风控的说法缺少直接证据，不作为设备或平台事实。已逐项确认并精确删除本轮31项Guest和4项宿主私有临时文件，复查匹配项为0；本地复现源码、二进制和证据保留，可重新生成这些临时文件。未修改微信payload、用户数据、GPU供给或产品默认；文章与主窗问题、具体根因及最终修复验证仍开放，Android Release不在本轮范围。

#### 离线逐像素重建：绘制与存回布局不一致

2026-10-15继续定位完全在本地进行，没有连接或操作设备，没有新增注入、GPU命令或运行参数干预。保留原始hash的五张失败图由tmp/wechat-cause/root-independent/analyze_store_layout.py离线核验，结果为同目录store-layout-report.json；源码模型只生成预期像素并比较，不修改原图。新增坐标图用于推导，先前公开参考图的独立Zink失败用于交叉验证。

模型将绘制布局宽度按A840的96像素对齐，将存回布局宽度设为1344，写入区域高度设为832；区域外沿用紧邻上一帧。两张坐标图及原始Zink图均逐像素完全匹配，包含清屏白色填充、32像素块内位置、96像素组、8行位置和跨组旋转。该结果确认这几张图存在绘制与存回布局不一致的可观察机制，不能再只概括为随机GPU损坏。

| 保留失败样本 | 实际图像尺寸 | 模型中的绘制分块宽度 | 模型中的存回跨度与区域 | 核验结果 |
|---|---|---|---|---|
| 坐标纹理，1153宽step2 | 1153×1115 | 1248 | 跨度1344，前832行更新 | 1285595像素，差异0 |
| 坐标纹理，1152宽step20 | 1152×1115 | 1152 | 跨度1344，前832行更新 | 1284480像素，差异0 |
| 原始Zink，step8 | 1153×1115 | 1248 | 跨度1344，前832行更新 | 1285595像素，差异0 |
| 无验证层ANGLE，step3 | 1153×1115 | 1248 | 跨度1152，最右一列未更新 | 已知1188790像素差异0，排除96805个未知填充像素 |
| 含验证层ANGLE，step2 | 1153×1115 | 1248 | 跨度1152，最右一列未更新 | 已知1188790像素差异0，排除96805个未知填充像素 |

三个Zink样本中，从第832行起与紧邻上一帧逐字节一致；两张ANGLE图最右一列与上一帧一致。存回跨度改为相邻的96像素候选后，已知区域均出现大量差异。832是由旧帧残留边界得到，1344是从错位寻址规律得到，两者不是CPU图像rowLength，也未被直接测量为硬件寄存器值。ANGLE未知填充区域明确排除，不能将其计为完整重建。

模型的坐标关系如下；W是实际图像宽度，R是模型中的存回跨度，Hclip是模型中的写入高度，q为分块组索引，(sx,ry)为绘制空间坐标。颜色来自对ry应用该帧滚动量后输入纹理的(sx,sy)，输入可见范围外在三个Zink样本中为白色；写入范围外取上一帧。所有除法为整数除法，mod取非负余数。

```text
P = ceil(W / 96)
q = (2 * floor(y / 32) + (floor(y / 8) mod 2)) * (R / 96) + floor(x / 96)
t = floor(q / P)
ry = 32 * floor(t / 2) + 8 * (t mod 2) + (y bitand 16) + (y mod 8)
lane = (floor(x / 32) mod 3 + floor(y / 32) - floor(ry / 32)) mod 3
sx = 96 * (q mod P) + 32 * lane + (x mod 32)
```

源码核对包括[锁定版本的分块尺寸写入](https://gitlab.freedesktop.org/mesa/mesa/-/blob/mesa-26.2.2/src/freedreno/vulkan/tu_cmd_buffer.cc#L933)及[GMEM附件存回](https://gitlab.freedesktop.org/mesa/mesa/-/blob/mesa-26.2.2/src/freedreno/vulkan/tu_clear_blit.cc#L5916)：前者设置常规分块尺寸，后者区分事件存回与CP_BLIT路径。CPU失败现场已编码正确尺寸，仅凭这些值不能唯一指定有效GPU状态。此前仅替换13个寄存器包形式的对照不覆盖所有存回状态；后续同尺寸复现与可逆对照已将独立同类故障定位到A8xx存回模式默认值遗漏，见下文，不以全局sysmem降级作为修复。

#### 原文章自动复现与布局模型对照

2026-10-16继续定位，Debug APK SHA-256为`fd856f71a837d58a924dc3664b5c39e2e1b3f90d011f5ba7756d7366e7b05527`，Turnip库仍为`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`。原文章取证与第一批独立程序均在宿主26029完成；后续宿主28833使用同一APK与驱动，按新会话单独记录。本轮没有换装APK、修改微信payload或更改全局GPU配置，Android Release不在范围内。

用户确认普通滚动即可触发并恢复原窗口可见后，复用同一文章窗口自动投递16次滚轮事件，前8次向下、后8次向上，单次Wayland轴值8对应120刻度；同时采集8帧，预算30秒、实际约20秒，无新文章窗口。滚动前一帧正常，采样第0、2、3帧严重条块错位，第4至7帧与第3帧哈希相同；第1帧正常，因此结果是7/8坏帧，不能写成全程坏帧或问题消失。停止输入后坏帧保留。后续只在已核对的工具栏位置点击一次刷新，截图哈希未变，未将其计为恢复成功或新一轮触发。原文章自动操作与下述脱离微信的同尺寸独立复现分别取证。

原始截图及事件时间线保存在`tmp/spatial-device-debug/20261016-001920-482888-wechat-live-scroll/`，正常参考图SHA-256为`75fb65b66f374007e24530fc1d169c278eba18bb7d10e777e3b145971003b585`，重复坏帧为`3bd835e2c9124538dac3ec93f3c1c2945811f9324002b59041826b758f8568f7`。自动脚本`tmp/wechat-cause/stable_live_scroll.py`要求显式传入当次有效windowId，目标丢失即停止；不重开微信、不跨窗重试、不输入正文，退出解除临时可见性固定并清理设备截图副本。

同一窗口日志独立确认源缓冲1153×1115、125% UI缩放、逻辑geometry起点(4,4)及可见区域914×884；Android目标为1143×1105。每边4个逻辑像素对应5个物理像素，因此截图是源缓冲去掉客户端阴影后的区域，不能直接把截图尺寸作为应用FBO尺寸，也不能把这10像素差异认定为花屏根因。源缓冲上传量5052060字节与1153×1115×4一致。

离线以两张正常截图建立唯一16像素行片段索引，再对真实坏帧验证此前独立ANGLE坏帧的布局模型：完整源1153×1115、四边裁去5像素、绘制布局宽1248、存回布局宽1152。下表为精确匹配的移动片段，内容纵向偏移由片段匹配推断，不是硬件寄存器读数。

| 坏帧 | 移动片段数 | 横坐标不吻合 | 主要内容纵向偏移 | 相邻存回跨度负对照的横坐标不吻合 |
|---|---|---|---|---|
| 第0帧 | 14961 | 8 | 149像素，12394段 | 1056跨度14929段；1248跨度14959段 |
| 第2帧 | 22632 | 25 | 450像素，11270段 | 1056跨度22191段；1248跨度21949段 |
| 第3帧 | 14208 | 0 | 0像素，14205段 | 1056跨度14043段；1248跨度13775段 |

第3帧中，能从正常参考取得输入的1157553个像素，1125361个精确符合“模型变换像素或原位置参考像素”之一；允许每通道差2时为1148405个。这只是坏帧构成描述，尚有未匹配像素及未知阴影/填充，不能称为真实文章全图零差异重建，也不能单独据此唯一指定旧帧保留、寄存器或固件行为。该对照建立真实文章与独立坏帧的布局联系，具体初始化缺陷由后续干预实验定位。离线程序不连接设备：

```bash
python3 tmp/wechat-cause/root-independent/analyze_actual_layout.py
```

为寻找稳定触发条件，独立程序只使用常规EGL/GLES或自有Chromium页面，公开TU_DEBUG=gmem仅作用于相应自有进程，退出即失效；没有进程注入、GPU命令改写、优先级调整或全局保护开关。以下正常样本均不能替代原文章复验或证明已修复：

| 独立检查 | 范围与结果 | 限制 |
|---|---|---|
| 默认FBO、纹理坐标插值及896×288交错绘制 | 1143×1105厂商ANGLE程序，默认与GMEM各72帧正常 | 截图尺寸与真实源缓冲不同，未覆盖完整微信绘制序列 |
| Android原厂GLES与Guest同时绘制 | 原厂1344×832共48帧，Guest ANGLE共72帧，普通并行均正确 | 不修改或强制抢占，未证明所有执行中状态交接正确 |
| 旧坐标边界程序 | 1152/1153/1248/1249/1344/1345各4帧，原文章仍花屏时全部正常 | 旧程序曾取得坏帧，当前条件下未达到稳定触发 |
| 两种4倍抗锯齿遮罩 | 32×64及64×64的R8纹理/S8模板，按EXT多重采样自动解析规则交错小图和1153×1115主图；24帧正确、FBO完整、GL错误0 | 只重建已观察到的尺寸、格式和切换，不等同于完整Skia状态 |
| 自有浏览器逐步与连续滚动 | Adreno840上的ANGLE/Vulkan，GPU合成及光栅化启用；各24张图坐标区域精确正确 | 使用Chromium自身截图，不能替代PICO最终合成或证明与微信状态完全相同 |
| 自有浏览器125%缩放 | 922×892逻辑视口、1153×1115截图，连续滚动24帧；每帧约84万内部采样像素在通道容差2内无错位 | 正常缩放有一像素采样偏移及编码跳变边界差异，校验排除相应边界，不声称全图字节相等 |
| 同进程交替调用Mesa与厂商ANGLE | 单PID中分别建立1344×832及1153×1115的EGL/GLES上下文，按各自库句柄取函数、显式解除上一上下文；各12帧全图正确、GL错误0 | 微信进程映射两套库不证明两者都在执行；本检查未复现，也不覆盖所有交错或执行中抢占 |
| 同进程双线程同时提交 | 上述两套上下文分配到两个普通线程，用一次起始屏障同时开始，各12帧正确、GL错误0、EXIT0 | 未修改优先级或抢占粒度，不能证明已覆盖真实故障发生时的交错 |
| 原厂公开分块接口与Guest并行 | 原厂48帧调用QCOM_tiled_rendering的开始/结束接口，Guest ANGLE72帧，均正确且GL错误0 | 该扩展不提供硬件分块尺寸查询，原厂未暴露AMD性能监视扩展，不能声称测得实际1344×832分块或排除全部状态交接问题 |

125%检查在宿主28833进行：初次Guest命令返回NotRunning，未执行绘图，已清理自有暂存；后台启动Debug服务被Android拒绝后，经应用正常入口进入前台，标准单PRoot/单合成器启动成功，再执行一次有效用例。控制端因过严appId断言提前退出，但已匹配自有浏览器父PID；浏览器继续完成24帧并正常EXIT0，之后只补采集和离线校验，没有重跑GPU。自有浏览器已退出、设备临时目录精确清理，最终未遗留新增Linux窗口。截图库和控制端限制分别保留，不把控制端错误当成GPU失败或GPU通过。

遮罩调用依据[Khronos EXT_multisampled_render_to_texture修订7](https://registry.khronos.org/OpenGL/extensions/EXT/EXT_multisampled_render_to_texture.txt)，原厂接口依据[QCOM_tiled_rendering修订1.6](https://registry.khronos.org/OpenGL/extensions/QCOM/QCOM_tiled_rendering.txt)，浏览器GPU配置依据[Chromium官方GPU说明](https://chromium.googlesource.com/chromium/src/+/HEAD/docs/gpu/using-gpu-hardware-in-headless-chrome.md)并检查实际renderer和featureStatus。当前安装的Chromium未编译headless显示后端，相关启动失败不计图形测试；有效用例均使用已有Wayland入口。源码和输出保留在`tmp/wechat-cause/root-independent/`的faithful-passes、overlap、mask-passes、browser、dual及tiled-overlap系列，实际图片不进入Git。后续只围绕尚未覆盖的具体条件继续诊断，不按正常样本数量宣布修复，不恢复侵入诊断。

#### 同尺寸自有窗口重新取得独立失败

2026-10-16在同一Debug宿主28833、同一Turnip库`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`上，新增自有wl_shm窗口与厂商ANGLE绘制程序共存，不启动微信，不注入进程、不改写GPU命令、不调整调度优先级。窗口源缓冲1153×1115，通过viewport映射到922×892逻辑尺寸，geometry为(4,4,914,884)，按普通启动契约设置本进程SPATIAL_UI_SCALE_PERCENT=125，实际PixelCopy尺寸核验为1143×1105，与原文章一致。窗口以30Hz更新完全自有图案，独立ANGLE使用普通EGL/GLES与本进程TU_DEBUG=gmem，先绘制两个896×288附件再进行14次主图索引绘制，预算24帧、单测试窗、30秒停止线。

前5帧正确，第6帧1259087个错误像素、GL错误0；目标第二次读回逐字节相同，源纹理读回全部正确、FBO完整。坏帧与重复图SHA-256均为`2d5f542ac82ce93fd0abd3627157a961a113444e9ae0f379f09d2f58b8f80901`。本地证据在tmp/wechat-cause/root-independent/shadow-case-125-first/，源码为shadow-window.py、shadow-angle.c和run_shadow_coexist.py。此前同一窗口未携带125%偏好时实际Surface为914×884、24帧正常；该差异尚不足以单独证明倍率或尺寸就是唯一触发条件。默认FBO需要先按1115高上下翻转坐标再应用旧布局公式，随后还原方向；此时1248绘制宽、1152存回跨度模型核验1188790个可确定像素，差异0，其余GMEM填充未知，不补写来源。

随后在一个新建的同尺寸自有窗口内保持同一ANGLE进程、源纹理和主绘制序列，取消两个辅助附件，按“窗口30Hz更新—窗口暂停更新—恢复30Hz更新”各24帧进行对照。第0组在step2和step8损坏，第1组24帧全部正确，第2组在step22再次损坏，GL错误始终0；所有失败后源纹理读回仍完全正确。两组保存的坏图SHA-256为`8ed0fcbecde793aca22cb81b5e4b5bddd310468fe55424778346a90d4205a329`及`3793041bbf4a3e56ac19d8d2f8f57635e8f3c064883ab6deccbf7aa01c83e515`，按同一默认FBO坐标翻转及1248/1152布局模型，各1188790个可确定像素差异0。该对照将故障触发收敛到并发宿主渲染与Guest GMEM存回状态失配；不再以“独立用例未再次失败”概括当前结果，也不把暂停绘制视为产品修复。阶段日志与源码为sequence-angle.txt、shadow-sequence.c和run_shadow_sequence.py，自有窗口及临时文件均已退出、清理。

只读源码复核发现Turnip没有显式设置A8xx的RB_RESOLVE_GMEM_BUFFER_CNTL及RB_RESOLVE_GMEM_DIMENSION，而上游XML存在FULL_IN_GMEM模式及专用尺寸。此处遗漏随后由下面的单变量与等长空操作对照验证，不能再仅凭字段名作为假设，也不将正常阴影裁边归为错误。各自有窗口已自然退出、设备临时文件和可见性固定已清理，宿主PID未变，Linux窗口无残留。

#### A8xx GMEM存回模式默认值遗漏的因果对照

2026-10-16已将独立同类花屏的软件侧缺陷定位到Mesa26.2.2 Turnip的tu6_init_static_regs：A8xx没有显式恢复RB_RESOLVE_GMEM_BUFFER_CNTL的FULL_IN_GMEM关闭状态。该函数既在命令缓冲初始化时使用，也用于分块上下文恢复前导；Turnip本身没有使用整帧GMEM存回模式，却未建立其已知默认值。实际错误像素符合1248宽绘制、1152跨度存回，1152正好对应1143宽宿主FBO的96像素对齐宽；已知CPU编码尺寸正确，未恢复的模式状态可解释为什么只核对常规分块尺寸没有发现错误。原文章与独立用例的布局指纹、损坏阶段及共同Turnip路径对应；本轮没有让原微信进程加载诊断驱动，仍须在产品修复后完成原文章针对性复验。

诊断补丁仅位于upstream/patches/mesa/diagnostics/0008-reset-unused-full-gmem-mode.patch，不在产品自动应用列表、不登记为产品GPU供给；从锁定tarball干净解包、应用现有0001～0007及该独立补丁后构建，未复用旧ABI对象。自有测试进程通过私有ICD文件加载临时驱动，不替换/覆盖/卸载现有GPU库，不更改微信、账户、产品启动参数或全局环境，不改运行中进程的命令流。补丁只有一个语义变化：本进程SPATIAL_DIAG_RESOLVE_DEFAULTS启用时，在上述正常初始化位置显式写RB_RESOLVE_GMEM_BUFFER_CNTL=0；对照模式nop发出同为2个dword的空操作，用于排除单纯命令长度变化。

两次实验各使用一个自有1143×1105宿主窗口，始终30Hz更新；同一ANGLE进程保持1153×1115默认FBO、同一源纹理和14次索引绘制，按三组各48帧切换本进程诊断配置。第一次是原行为、恢复默认值、原行为；第二次是等长空操作、恢复默认值、等长空操作。每次144帧、最多一个空间测试窗、30秒停止线，无优先级、抢占粒度、全局保护或系统权限干预。

| 对照 | 第1组坏帧 | 恢复默认值组坏帧 | 第3组坏帧 | GL错误与输入 |
|---|---|---|---|---|
| 原行为—恢复默认值—原行为 | 5/48 | 0/48 | 7/48 | GL错误全部0，失败后源纹理全图正确 |
| 等长空操作—恢复默认值—等长空操作 | 3/48 | 0/48 | 8/48 | GL错误全部0，失败后源纹理全图正确 |

两次恢复组共96帧，每帧1285595个像素均与生成的坐标图精确一致；这只证明独立用例的因果对照，不代替微信或完整GPU回归。四张保留坏帧各1188790个可确定像素均符合1248/1152布局模型、差异0；96805个未知GMEM填充像素排除。连续坏帧时最后一列保留的是最后正常帧，而非紧邻上一帧，离线模型已依据日志选择最后正常step。两组最后坏帧的重复读回均逐字节一致，源纹理全图精确正确。

首次诊断库SHA-256为`c6f26aafa5c953a24b50929928adf72a8476d850fe36eaf47bfdedf3da4cc832`，等长对照库为`7200409936db9c286e4f66c084cd65024e301dcafe43966f384f03ceda2e7fb9`；后者测试程序SHA-256、逐帧结果、各坏图hash及像素断言见本地tmp/wechat-cause/root-independent/resolve-causal-controls.json。可复核源码为resolve-defaults.c、resolve-control.c、shadow-window.py及对应run_resolve_*.py；离线验证命令如下，不连接设备：

```bash
python3 tmp/wechat-cause/root-independent/analyze_shadow_layout.py
python3 tmp/wechat-cause/root-independent/analyze_resolve_controls.py
```

单变量恢复与等长负对照确认该初始化遗漏对独立同类故障具有因果作用；精确的跨上下文寄存器保存/恢复过程、故障瞬间FULL_IN_GMEM硬件读数，以及哪个原厂提交留下该状态并未直接观测，不能进一步宣称已定位某版固件代码错误。修复责任在所带Guest Turnip公共驱动的状态建立/恢复，不需要修改微信公众号内容或按微信名称特判；原微信实测修复、主窗另一问题及完整GPU Gate仍未完成。本轮仅完成定位，诊断补丁没有推广产品默认。

所有自有Guest程序、ICD、临时驱动、控制文件、截图缓存和ADB暂存均已精确删除，空间测试窗自然退出且解除固定；宿主28833与产品驱动hash保持不变。Android Release不在本轮范围。

#### 公共驱动修复与修订17复验

2026-10-16用户授权实施修复后，将已取得因果证据的状态恢复转为upstream/patches/mesa/0008-restore-a8xx-gmem-resolve-mode.patch，SHA-256为`163d60cc94597e2f4912c14d0a246ef74a4f2f2fc5d517753a9dc2f5dce4cb4b`。补丁在A8xx正常静态初始化及分块恢复前导中显式写RB_RESOLVE_GMEM_BUFFER_CNTL=0，不含诊断开关、空操作、微信特判或系统内存绘制降级。GPU_PROVISION_REV上调至gpu-rev-17-mesa-26.2.2-a8xx-gmem-resolve-mode，版本清单记录补丁与制品hash。

完整GPU制品从锁定Mesa26.2.2源码重新解包并构建，摘要为`ec20e954b95daa8b6011ec268e290216916f8abb589e92755accf7829aa7c80d`，内含Turnip库SHA-256为`6aaba86008015a0ff6727b548956e11c7219bfe1e5576460f8048e4265f67cbd`；补丁两次应用、ELF与依赖检查、3项Mesa升级一致性、19项真实源码等待边界及84项runtime-supervisor单元测试通过。最终Debug APK SHA-256为`39912f7bfe3eae955276368289e63ef73052d0db8aa0bbd3bddd6f3353e1cadc`，构建及模块边界检查通过，内嵌GPU资产hash已核对。真机覆盖安装后，供给标记为修订17、Turnip库hash与上述制品完全一致。原APK及修订16驱动制品仅在项目tmp中保留回退依据；本轮不清微信数据、不安排Android Release。

最终Debug完成一次完整quick公共GPU/窗口回归，62项断言全部通过，用时192.4秒，dataReset=false；覆盖真实Vulkan/Turnip与OpenGL/Zink身份、L1实际像素、方向、两轮全屏切换、自然尺寸变化、双顶层、parent、popup、subsurface、正常关闭及自有拒退客户端退出。报告位于tmp/smoke-device-20261016-172121/report.md，没有因单项成功重复整套矩阵。

随后在同一宿主11485、产品修订17上运行此前有正样本的独立用例：自有Host窗口1143×1105与厂商ANGLE默认FBO1153×1115，Host活动、暂停、恢复各24帧，合计72帧、每帧1,285,595像素全部正确，GL错误0。只有该自有Guest进程选择GMEM诊断路径，使用设备正常产品驱动，没有加载私有诊断ICD或恢复开关。两次Host Surface捕获尺寸相符且像素hash变化，程序自然退出、解除固定、自有窗口与临时文件清理均通过；证据位于tmp/wechat-fix/product-repro/pixel-verdict.json及sequence-coexist-state.json。微信经应用中心正常入口启动后需手机确认登录，Agent未自行完成原文章采样；用户随后明确确认当前花屏问题已顺利解决，因此公众号问题I02标已解决，原场景通过来源为用户确认，不补写为Agent滚动取证通过。

构建显式选择现有testing发布匹配的1.0.38客户端清单与冻结guest-base：覆盖资产hash为`9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db`。工作区另一套基础资产配方及默认客户端选择与该发布不匹配，前置校验已拒绝错误组合，未改写既有签名发布或放宽校验。直接Gradle首次使用了另一把默认Debug密钥，安装被拒绝且数据保留；补齐项目Linux构建环境后，使用设备原Debug证书完成覆盖安装，未卸载。以下是有效构建入口，所有路径均在项目内：

```bash
source scripts/lib/linux-common.sh
source tools/activate-host.sh
GRADLE_USER_HOME="$PWD/tools/gradle-home" bash SpatialStudio/gradlew -p SpatialStudio assembleDebug checkModuleBoundaries -PguestBaseSnapshot=downloads/guest-base/frozen/9e848155e69abeeff89446c438a788774b3039580c321b309ebce2387483b8db -PappCenterSelection=AppCenterServer/apps/client-versions/1.0.38.json --no-daemon --console=plain
```

#### 普通上下文轮换与上游修复核对

2026-10-15继续使用普通EGL/GLES绘制定位，Debug APK SHA-256为`42d49fb0671be426acf8189c327441854857a7354e6325aa7d98c5675263ac2a`，宿主8934在两组前后均不变，实际Turnip库仍为`438e57b15e140a431f4fa2ba4fa9de85595da70439573865a4529a3ea4c96159`。本轮没有换装、重启或更改产品配置，不与旧APK失败现场合并为回归。

每组仅24帧、每端12帧、30秒停止线，完整矩阵0次、新空间窗口0个；单PRoot会话，普通应用UID。A绘制1344×832坐标图，B绘制1152×1115滚动坐标图，以管道保证每次A完整读回后才绘制B。Guest仅对自有测试进程设置Mesa公开TU_DEBUG=gmem，保证诊断选择分块路径，退出即失效；没有LD_PRELOAD、验证层、GPU命令改写、调度优先级或抢占粒度修改，不访问微信账号或文章内容。

| 检查 | 实际前端 | 有效结果 | 不能推导的结论 |
|---|---|---|---|
| 两个Guest进程轮换 | 两端均为Mesa26.2.2 Zink→Turnip | 各12帧全图正确、GL错误0、EXIT0 | 不能证明执行中抢占或全部状态恢复正确 |
| 原厂与Guest轮换 | A为Android原厂Adreno840 GLES，B为Zink→Turnip | 各12帧全图正确、GL错误0、EXIT0 | 未直接测量原厂每个pass的实际分块参数，不能证明两驱动所有交接都正确 |

两组未复现故障，达到预算后停止，没有追加压力或原样重复。结果没有支持“普通完成后的上下文切换必然遗留1344×832尺寸”的假设；执行中抢占、状态生效时机及其它背景条件仍未证明。第一组控制端在EXIT0后误尝试采集不存在的失败图，程序输出及24帧核验有效；采集分支已改为仅在失败时运行，没有为修正控制端重跑GPU。两组程序都已退出，二进制、日志与两条私有FIFO等自有设备临时文件已精确清理，复查匹配项为0。本地源码和输出保留于tmp/wechat-cause/root-independent的completed-switch及mixed-switch系列；后者Guest/原厂二进制SHA-256分别为`2030269439869e22242eb575d2590a03a57788cde5b7819b927d5c16599fac36`与`f0b88de9637d29c234b9e0b2ca3af53ffae495566f5caf99833654a9efb18eed`。

只读查询Mesa官方仓库提交与问题记录后，以下候选按具体前提分别处理，不升级或应用无因果证据的补丁：

| 上游候选 | 当前核对结果 | 对本问题的判断 |
|---|---|---|
| [动态渲染恢复时重发附件状态，5cb6e8cb8885](https://gitlab.freedesktop.org/mesa/mesa/-/commit/5cb6e8cb8885) | 锁定26.2.2源码已包含恢复分支及附件重发 | 不能把已存在的修复重复用作本问题修复 |
| [固件IB地址跨4GB预取回绕，118ec7f45b13](https://gitlab.freedesktop.org/mesa/mesa/-/commit/118ec7f45b13) | 上游要求命令缓冲跨地址边界且在高位段被抢占；锁定源码未见该标志，旧失败记录未留相应地址 | 保留为未证候选，不从CPU命令正确直接断言是该固件问题 |
| [A840命令存储回收RFC，MR44888](https://gitlab.freedesktop.org/mesa/mesa/-/merge_requests/44888) | 草案针对opcode0故障，作者明确其底层根因未定；本问题无对应故障证据 | 不采用未合并缓存绕过，也不把该草案当已证根因 |

这两组早期正常样本及CPU元数据不能定位具体状态来源，也没有有效GPU状态或IB地址证据支持某个固件预取缺陷。当前软件侧因果定位以本分册A8xx存回模式默认值遗漏的可逆及等长空操作对照为准；不将早期正常样本作修复证明，不恢复运行中GPU命令改写或关闭保护。原文章产品修复复验及主窗问题仍开放。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：没有缺少真实GPU或显示能力的证据 | 同GPU的系统内存模式可正常产图 |
| PRoot | 待查：必要时核对GPU提交语义 | 尚无其具体错误证据，读回后共享图稳定 |
| Linux公共环境 | 优先查Turnip/KGSL公共GPU链路的GMEM相关操作 | 独立ANGLE与Zink均复现，同进程路径切换可逆改变文章异常 |
| 共享平台 | 不改：不以Surface尺寸或全量上传补偿文章 | 独立GPU目标仍有同样损坏 |
| 应用自身 | 不按微信名称特判，不把厂商ANGLE当作唯一故障源 | 无微信页面的Zink程序已复现相同像素损坏 |

私有像素、逐帧哈希及元数据保存在忽略目录tmp/wechat-cause与tmp/wechat-scroll；账号凭据、聊天及文件正文不进入日志或Git，主窗私有PNG检查后删除。完整应用矩阵0次，主窗I03、聊天、文件、音视频、小程序、中文输入、长稳、头显最终合成及管理员审核仍开放。Android Release不在本轮范围。

### 微信组合符号昵称缺字

2026-10-16用户报告当前群成员的特殊昵称全为方框，并提供可复制文本；诊断只保留字符机制，不记录昵称或聊天正文。当前Debug宿主11485、微信4.1.13.26-2、GPU修订17；1093×800实际Surface中，成员资料与消息昵称呈连续方框，而普通中文、图片及其它区域正常。截图SHA-256为`0b92ff8166fd8175c566e14da5ed3f6a4affbae9db4f296a6f3889a8a495a036`，私有PNG仅临时检查。

提供文本由常见汉字与U+20DE交替组成；[Unicode符号组合附加符号表](https://www.unicode.org/charts/PDF/U20D0.pdf)定义该字符为COMBINING ENCLOSING SQUARE，类别为Me。已补齐的Emoji字体不能单独证明该组合或其字体回退可用。本轮复用现有窗口、完整GPU矩阵0次、开窗0个；先以普通Guest UID检查已安装字体与码点覆盖，再决定是否补齐公共字体，不重启微信、不读取账户数据或聊天数据库。

普通Guest UID1000的无窗口检查确认Fontconfig2:2.18.3-2、FreeType2.14.3-1、DejaVu2.37+18+g9b5d1b2f-8及文泉驿0.2.0_beta-12。`fc-list :charset=<码点>`枚举实际注册字形：四个基础汉字均由文泉驿覆盖，U+20DE由Adwaita Sans与DejaVu Math TeX Gyre覆盖，Noto Color Emoji已注册并覆盖U+1F4E2及U+20E3。已有字体均未同时覆盖“基础汉字+U+20DE”，而“拉丁字母A+U+20DE”有Adwaita及DejaVu Math覆盖；`fc-match`对汉字与组合符号的联合请求返回缺少该组合符号的文泉驿，因此不能把匹配成功误当字形齐全。

初次检查排除Emoji字体未安装以及该符号在所有注册字体中完全缺失；当时覆盖存在组合层面的缺口，但不能单凭没有同一字体覆盖全部码点就定位微信为何全为方框。[Qt5.15公共字体回退源码](https://raw.githubusercontent.com/qt/qtbase/5.15/src/gui/text/qfontengine.cpp)包含逐字符查找其它字体的路径，说明跨字体渲染能力还取决于应用选择的引擎及排版方式。初次诊断未对运行中的微信注入、挂接或读取文字排版内部状态，也未完成替换字体因果对照；不宣称随意添加符号字体即可修复。随后用户要求扩展初始字体，已补齐同字体覆盖并部署，原昵称仍待视觉复验，I04现为待验证，见[供给与实际验证范围](#扩展初始中文与符号字体供给)。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持当前设备字体与权限 | Guest已能枚举所需单个码点 |
| PRoot | 不改：不对字符或应用增加特判 | 普通UID字体枚举与匹配成功 |
| Linux公共环境 | 待查：验证同字体覆盖组合的回退候选 | 当前汉字与组合符号分属不同字体 |
| 共享平台 | 不改：当前无GPU或Surface改动依据 | 普通文字与图片正常，仅该文本成框 |
| 应用自身 | 待查：核对实际字体选择与组合排版 | 单字形存在仍整段缺字，尚无内部证据 |

初次只读诊断没有改变字体资产、系统字体优先级或微信入口。设备自有检查脚本、结果、日志及传输暂存已精确删除，采集器已清设备截图缓存；本地私有PNG检查后删除，只保留无昵称、群内容及聊天正文的补齐前字体记录tmp/wechat-font/expanded/before-font-coverage.json。该次用户窗口与登录保持；后续字体部署和重启范围独立记录。

### 主窗口缩小留空

2026-10-14用户报告正常打开主窗口即异常。本轮复用唯一现存窗口，PixelCopy为1100×800，实际内容只占左侧中部小块，其余透明/空白，不记录聊天正文。窗口初始Surface2151×1210，随后自然尺寸与实际Surface变为1100×800；原生首帧上传统计10410840字节恰为2151×1210×4，后续3520000字节为1100×800×4，L0路径。截图SHA-256为`d145486f32138cdf866f3aa8f7b237941c10f712319e5699d325529f510d8308`，私有图像检查后删除。

修复前共享renderer仅在显式resize移除FBO；SurfaceReady重新attach改变实际目标尺寸却保留旧FBO，render_tree又只检查缓存是否存在。临时Surface上首帧创建的2151×1210纹理可被1100×800后续帧继续复用，绘制投影与最终纹理采样尺寸不一致。已在每帧渲染边界核对缓存纹理实际尺寸与目标尺寸，不一致才重建；相同尺寸继续复用。此改动属于共享目标缓存生命周期，不更改微信倍率或损伤上传策略；下述像素检查仅覆盖当次正常入口和尺寸变化。用户随后报告无变化，不能将缓存校验视为两种故障的已证因果，主窗问题I03与文章问题I02均保持处理中。

主窗图形共享对象元数据可读，直接读取FD内容被宿主拒绝，未扩大权限或读取用户数据库。此入口失败不证明源图损坏，也不能代替应用内渲染边界检查。

2026-10-15前次缓存校验Debug APK SHA-256为`02534b339ea3303930fdd8fb59b1add924d8a2666ae9f6855fc49409baba3483`，客户端清单仍为1.0.32，供给仍为wechat-center-20261014-r2；同签更新保留数据，无清除/重装rootfs。正常应用中心入口初次因本地目录服务离线失败，恢复目录、HTTPS文件服务及ADB反向端口后仅补一次打开，成功进入中文登录窗并以现有账号进入主界面；未更换账号或读取数据库。

主界面最终1098×800，实际Surface布局完整，无此前缩小留空。渲染日志分别记录临时目标2151×1210与收敛目标1098×800的FBO分配，截图SHA-256为`d39fa5ce9a7356c7ce03e3ccdb2839719f3f8faabb007bc30c875512db937789`，点击进入原公开链接所在列表后布局仍完整；所有主窗私有PNG检查后删除。本次结果证明该构建的正常入口及尺寸收敛正确，不将缓存校验单独视为公众号花屏的已证因果。

共享检查仅创建一个checker窗口，在1920×1080与1143×800两种实际Surface尺寸取证，分别1947和840个方格中心采样点与已知RGBA完全一致，零错色/错位。图片SHA-256分别为`517f5ed372c527fe8131f0677f24bf31d0ce7a703478998bf362f69714c19447`与`27fcd6613db2d032f0ab2c2c6681a166cbda3d8afa6336b3ac705aad863a747d`。当前容器丢失入口触发正常关闭，窗口与Guest均退出；没有完成恢复，不能据此标记Surface重建通过。仅关闭本轮自建测试窗口，所有临时可见性覆盖已解除。

从微信内打开用户原公开文章链接一次，独立文章窗口1143×1105，静态和一次16脉冲短滚动截图均正常。渲染日志显示临时2151×1210纹理随实际尺寸切换为1143×1105；截图SHA-256为`fb8d41a5a93d39ba8a935ec1743463ac7808941a32fee487c1a494ad5cb928b4`和`4f4d6565a56e180e7a136588010c1b95521a407737ab46a9b6b8efe82291818d`。本页主要为大幅图文，未捕获用户新报告的打开瞬间异常；不能用单次正常采样关闭文章花屏问题。保留微信及文章窗口供用户复现，未发送消息或改动账号数据。完整矩阵0次，未验证头显最终合成、Surface恢复与Android Release。

## Chromium启动耗时分段诊断

2026-10-14，用户报告点击应用中心Chromium或点击超链接后等待出窗很久，要求区分应用启动、设备容器延迟与定时开窗。本轮只分析并采样，不修改运行代码、启动参数、PRoot、GPU、应用供给或设备系统设置；Debug客户端现场为1.0.29、Chromium实际安装153.0.8010.36-5，PRoot会话已RUNNING约160秒，浏览器首次启动前没有存量Chromium窗口，PulseAudio尚未在本会话注册。完整矩阵0次，正常app_center_open入口1轮，确认链接来源后补1轮浏览器未运行时的xdg-open及同窗口的已运行转交/直接调用对照；两组串行、最大1个自建窗口，不重启或关闭用户窗口。

下表从同一设备日志的事件时间计算；零点为ADB诊断请求前取得的设备时间，入口首段包括ADB调度，不能视为精确手柄点击计时。Surface轮询直到12.37秒才观察到目标，这包含采样工具开销；真正Host首帧由frame_presented日志定位在9.407秒，不能用轮询完成时间夸大产品延迟。

| 事件 | 相对请求秒数 | 说明 |
|---|---:|---|
| 音频启动命令发送 | 1.172 | 之前有入口解析与离线环境准备；各项占比未细分 |
| 音频等待结束 | 4.173 | 常驻命令等待Exit，精确3000ms后TimedOut |
| Chromium启动命令发送 | 4.180 | 在音频等待后才执行 |
| Wayland顶层角色创建 | 7.082 | 尚无首块图像，不能称窗口内容已就绪 |
| 首次图像提交触发容器请求 | 9.219～9.220 | native container_size_requested与Host请求相邻 |
| 容器打开调用返回 | 9.260 | open请求span约38ms；不等同头显最终合成 |
| Android Surface创建/attach | 9.369～9.370 | 首次图像后约150ms |
| Host首帧呈现 | 9.407 | 首次图像后约187ms |

事实：Chromium命令已发出后约2.90秒创建Wayland顶层角色，再约2.14秒提交可呈现图像；应用命令至首图合计约5.04秒。此时序支持延迟主要在前置音频与应用初始化，未显示拿到可呈现图像后又长时间等待设备容器。不能据此拆出PRoot、动态链接、字体/资源读取、浏览器服务或软件渲染的成本，也不能宣称5秒不可优化。本轮是已有会话内的新浏览器进程，不是清系统文件缓存的冷启动基准，没有P50/P95或重启首会话统计。采样后Android宿主PID发生变化且测试窗口消失，PixelCopy未取得该目标；未重开凑截图，窗口内容、头显出窗时刻和最终合成未直接目视证明。已有首帧/Surface日志属于对应证据，不能代替最终像素。

代码责任链为StoreController.open→resolveInstalledLauncher→prepareStoreLaunch→GuestAppLauncher→RuntimeSupervisor；首次开窗来自wayland-core handlers.rs的真实buffer commit→on_window_request→CompositorHost主线程post→SpatialWindowHost.openLinuxWindow，无定时开窗。当前等待首图是为了应用自然尺寸、父子关系及首次配置，并非等待整个浏览器或网页加载完成。自然尺寸调整后的500ms settle只约束后续resize处理，不延后此处容器请求；SpatialWindowHost的postDelayed用于已有容器恢复，非首次启动。

GuestAppLauncher的launchArgvResult统一等命令Exit最多3000ms，超时不杀进程；ensureAudioSidecar先同步调用此接口，PulseAudio使用--daemonize=no，因此首次音频启动会占用3秒前置预算。已注册音频时直接返回，本项不是每次点击都必然发生；服务真实就绪时间尚未测量，优化节省量不能直接承诺完整3秒。Chromium自身同样等Exit3秒，但窗口事件独立派发，此等待主要控制请求反馈和starting状态，不额外串联在首帧后。当前Started仅证明fork取得PID，并非exec成功或Pulse socket可用，不能直接以Started取代实际服务就绪验证。

每次应用中心点击重新刷新本地desktop/包目录，ensureProvisioned也重复读取APK中的guest程序字节并与安装目标全量比较，检查应用默认配置和marker；已存在的keyring与GPU marker只是本地检查，本轮没有下载、重装或密钥初始化记录。重复准备应按APK资产版本、rootfs版本和会话生命周期缓存，执行前仍验证实际入口身份及关键文件；不能跳过签名校验或把失效入口当成功。应用内部通过xdg-open或desktop Exec打开链接通常直接进入Guest默认浏览器，不经过StoreController的上述Host点击准备；同实例同profile能否复用、默认浏览器是否正确、是否丢失激活请求须核对实际链接来源。用户已确认链接来自Linux应用；实际xdg-mime查询http/https的默认处理器均为chromium.desktop。补测xdg-open调用已完成，下列对照不经过StoreController；从自有Guest脚本中的时间开始计算，排除Debug launcher准备脚本时的音频等待。仍未直接操作用户VS Code/QQ里的原链接，不能把音频3秒等待归为全部超链接慢的原因。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：本轮不调整固件或资源限制 | 首图到Host首帧约0.19秒，无多秒容器瓶颈证据 |
| PRoot | 待查：分离启动文件访问与系统调用跟踪成本 | 会话已运行，浏览器命令至首图约5秒 |
| Linux公共环境 | 修复：用实际音频服务就绪代替等待命令退出 | 首次音频前置精确等满3000ms，未实施 |
| 共享平台 | 修复：按版本和生命周期复用准备结果 | 每次点击重复目录刷新与程序字节比较，未实施 |
| 应用自身 | 待查：采集初始化与同实例转交的内部阶段 | 首图仍需约2秒，已运行直接转交也约2秒 |

Linux链接补测使用同一个浏览器配置和公开百度HTTPS测试地址，未操作用户页面或恢复提示。Debug客户端仍为1.0.29，正常产品环境的Guest脚本直接调用/usr/bin/xdg-open；浏览器未运行时，脚本调用至Wayland角色创建约3.406秒、首图提交约5.226秒、Surface约5.373秒、Host首帧约5.403秒。实际PixelCopy已查看，百度页面正常，右上角显示此前宿主重启留下的未正常关闭恢复提示，未点击恢复、清数据或更换profile。

浏览器已运行时再次xdg-open，同一windowId与peerPid保持，无新toplevel_created/container_open，脚本结束时原浏览器窗口仍存活；转交命令exit=0的实际Guest日志耗时约3.151秒，之后同窗帧更新约3.280秒。为了区分默认处理器查找与浏览器转交，再在同窗直接执行/usr/bin/chromium加同一公开URL，exit=0约2.014秒、随后帧约2.371秒，仍无新容器。两次是顺序单样本、环境负载未严格控制，因此只能支持默认应用路径和新浏览器调用本身都有成本，不把约1.14秒差值视为xdg查找的精确因果耗时或保证收益；Host frame_presented不直接证明具体网页已完成加载或头显焦点成功。Chromium调用诊断同时记录大量stack_trace_posix文件打开警告，初次还有GPU初始化退出错误，属于进一步归因候选，不能按错误数推导耗时占比或通过隐藏日志代替修复。

链接对照结束正常关闭唯一自建窗口，窗口清单确认无Chromium，最初xdg-open命令正常exit=0；精确移除14个自有查询/计时脚本与输出，没有清用户配置、浏览记录或系统缓存。冷/热链接元数据与清理回执保存在忽略目录，不保存用户URL或正文。本轮给出诊断与候选，不修改运行实现或宣称优化已通过复验。

优化优先级：先消除音频前置固定退出等待，保持失败可观测和音频能力；再按代次缓存重复离线准备，保持入口和维护互斥语义；最后在固定配置下对浏览器启动做有界CPU/文件访问归因。常驻预热浏览器可能降低重复链接的冷启成本，但占内存/CPU并改变进程寿命，尚未作为产品默认。提前显示占位只能改善等待反馈，不能缩短首帧计算；已按后续需求在真实首个空提交时实现旋转占位，并保留自然尺寸和明确父子关系，见[旋转占位](#linux窗口旋转占位与首帧切换)。

2026-10-14联网读取PICO官方中国大陆中文索引与生命周期页失败，全球中文及中国大陆英文索引也失败；全球英文[llms索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)可读，声明PICO OS6.1语料，实际目标设备为OS6.2。由索引进入生命周期与打开/关闭WindowContainer页面均不可读，本轮不宣称新的官方容器时序保证，不更改PICO接口；以上耗时依据真机日志和当前实现。忽略目录tmp/chromium-startup-20261014保存脱敏事件、版本和测量脚本，无页面正文、输入正文、链接参数或凭据。无Android Release验证，问题P6.3-010-I11保持待定位。

## 普通Arch桌面与空间窗口启动时序对照

2026-10-14按用户要求补充普通Arch Linux桌面基线，范围为原生Wayland应用在KDE Plasma/KWin和Sway中的映射时机，对照现有Debug1.0.29的Chromium153.0.8010.36-5启动证据。本轮仅阅读上游协议与实现并复用前次采样，没有新增设备窗口、改启动代码或构建APK；不是同硬件原生Arch速度测试，不能给出启动慢多少倍、净多多少毫秒或浏览器初始化5秒不可优化的结论。Arch发行版不单独决定窗口时机，桌面合成器与Wayland/X11路径须分别判断，不把此结论推广到X11窗口首次装饰或占位显示。

[Wayland官方xdg-shell协议镜像](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)规定：角色建立后先无buffer commit，收到并确认初次configure，之后提交buffer才满足mapped条件；映射允许显示，不保证当下可见。页面首次配置的宽高为0表示客户选择自然尺寸，并非本项目特殊等待。[KWin上游xdgshellwindow.cpp](https://raw.githubusercontent.com/KDE/kwin/master/src/xdgshellwindow.cpp)的handleCommit先核对isConfigured和surface buffer，再markAsMapped；[Sway上游xdg_shell.c](https://raw.githubusercontent.com/swaywm/sway/master/sway/desktop/xdg_shell.c)在map事件执行view_map，而非收到new_toplevel就把没有内容的窗口当作已显示。来源为访问当日上游main/master，实现对照不替代目标Arch已安装桌面版本与真实时延。官方GitLab协议入口不可读，使用协议仓库镜像；Arch Wiki的Wayland/PipeWire页被访问保护拦截，没有据其失败页面推断具体配置。

普通Arch Wayland可见内容的链为应用创建角色→初次配置/确认→应用绘制并提交首buffer→已有桌面合成器映射/绘制→输出。SpatialStudio在相同的首buffer条件之后，增加JNI上行→Android主线程→PICO容器打开→Activity/SurfaceView的Surface创建→JNI回传→Host EGL目标绑定/绘制→Android/PICO输出。普通桌面可以在收到角色时就建立窗口管理对象，这与实际内容可见是不同事件；该采样版本的SpatialStudio也在new_toplevel建立原生模型，但把PICO容器创建放在首buffer之后以取得自然尺寸和明确父子关系；后续已实现[旋转占位](#linux窗口旋转占位与首帧切换)，此处保留改动前的耗时基线。因此此前角色创建到首buffer约2秒是应用产图阶段，不能当作普通Wayland桌面已经显示而本项目额外扣住窗口的2秒。

| 阶段 | 普通Arch Wayland桌面 | 当前SpatialStudio | 优化判断 |
|---|---|---|---|
| 启动入口 | 桌面解析入口并启动进程 | 刷新包/desktop目录，重复离线文件核验 | 当前额外准备可按版本与代次复用 |
| 音频前置 | 音频由会话服务及客户端连接机制承担 | 首次音频等常驻命令Exit满3秒 | 退出等待不代表就绪，优先改实际就绪检查 |
| 进程初始化 | 原生系统调用、库/资源及图形初始化 | 额外PRoot跟踪，当前Chromium还有GPU失败回退 | 跟踪、资源和GPU成本尚未分开，不承诺倍数 |
| 可映射时机 | 初次配置确认且首buffer提交 | 同样等首buffer；不等网页加载完成 | 此门槛无凭空额外定时等待 |
| 首buffer之后 | 已有合成输出中映射并绘制 | 新建PICO/Android承载和Surface，再绑定绘制 | 当前约0.18～0.19秒整段，有并行准备候选 |
| 首窗尺寸收敛 | 首次配置与窗口管理规则决定，必要时再配置 | 自然尺寸首buffer后可能按空间预算追加resize configure | 评估更早传递建议边界，尊重客户尺寸与父子契约 |

前次普通入口首buffer到Surface约150ms、到Host首帧187ms，Linux链接入口对应147/177ms；这是当前链路整段实测，不是与普通Arch相减后的净差值，也不是PICO最终头显显示时延。典型桌面会使用已有显示输出，不需为每个Linux顶层窗另行创建Android Activity/SurfaceView，因此当前首次出图有真实新增串行承载步骤。若合法的非可见准备接口及稳定尺寸/父关系允许，可评估把容器/Surface部分准备与应用绘制并行；目前尚未证明PICO该准备方式，不能默认开启空窗、复用错误尺寸或破坏窗口身份来获得提前出窗。

另一个候选是首窗预算更早沟通：协议configure_bounds允许在初次configure之前发送建议边界，仍由应用选择适合的自然尺寸；当前new_toplevel的state.size=None，首buffer决定目标，超预算时send_resize_configure可能多一次布局和绘制。它不是每个首窗必然额外握手，也不阻止已有首buffer绘制；本次日志未量化其单独成本。只有核对Chromium/GTK实际消费及固定/父子窗行为后才决定实现，不能直接把所有首窗强行改固定大小。

目前优化顺序仍是音频固定退出等待、重复准备与链接转交、浏览器首buffer生成成本；约0.18秒的宿主承载优化属于较小项。若要比较一般Arch的绝对秒数，应使用真实原生Arch桌面，记录桌面/协议、CPU/GPU、浏览器版本与构建、配置/扩展、缓存冷热及同一测试地址，分别测角色创建、首buffer和实际呈现；本地WSLg/PRoot模拟器、跨架构浏览器或与头显不同硬件不能作为同条件净成本证明。问题P6.3-010-I11仍待定位，优化尚未实施。


## Linux窗口旋转占位与首帧切换

2026-10-14～15按用户要求实现无文字旋转占位，使用PICO Swan、Android16/API36、PICO OS6.2.0与Debug客户端清单1.0.32。保留单PRoot会话、单Smithay及既有GPU主路径；正常Chromium仍为153.0.8010.36-5，未改变其启动参数、个人配置或应用供给。占位只改善应用建立窗口后的等待反馈，不消除音频前置等待、PRoot或浏览器初始化成本，P6.3-010-I11继续待定位。已运行浏览器接收链接而未创建新toplevel时，不另建占位。

实现依据[Wayland官方xdg-shell协议镜像](https://raw.githubusercontent.com/wayland-mirror/wayland-protocols/main/stable/xdg-shell/xdg-shell.xml)：首个空commit可确认真实xdg_toplevel已开始配置，初次configure后客户确认并提交真实buffer才满足映射条件。窗口角色刚建立时app_id、标题、parent仍可能随后声明，因此以首个空提交请求占位，而非在点击入口或角色建立瞬间猜测未来窗口。占位是Host的等待界面，不向Guest提交假buffer，也不把它标作已映射。此前读取PICO中国大陆中文索引失败，全球中文/中国大陆英文回退也失败；全球英文[llms索引](https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt)声明OS6.1语料，直接容器/生命周期页面未能读取。本次复用既有open/resize/自定义Activity接口，以OS6.2真机验证行为，不宣称新增官方时序保证。

wayland-core在真实root的首个空提交经on_window_request(preparing=true)打开容器；已声明parent的窗口继续在父树内合成，不创建独立占位。Android LinuxLoadingView在原内容区域绘制深色圆角背景和浅色旋转弧，无“加载中”文字，动画只负责绘制。首buffer取得自然geometry及min/max后用同一WindowId和presentationRevision更新尺寸与约束，不关闭重开容器。应用等待或退出遵循原角色/关闭状态机，无定时模拟完成；诊断探针的10秒延迟仅用于稳定观察，未进入产品启动路径。

真实内容成功交换到当前Android Surface后，Native经独立onWindowFrameSubmitted传WindowId、不透明SurfaceHandle和presentationRevision；CompositorHost在主线程核对现存handle，再由WindowContainerRegistry核对generation/revision置contentReady。Activity根据该状态隐藏动画，同一窗口呈现真实Linux画面；Surface丢失和重建复位等待，旧端点回执不能使新端点提前完成。清屏、readback、容器OPEN与固定超时均不能代替真实首帧。Debug默认capture-window仍读取Linux Surface；新增显式capture-window-ui用Android Window PixelCopy读取等待UI，两种来源独立标记，依据[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)与[SurfaceView](https://developer.android.com/reference/android/view/SurfaceView)，不可把UI截图当作Linux像素，也不可把任一截图当作PICO最终光学合成。

初验发现临时1712×963目标切到1920×1080时，逻辑尺寸已等于新尺寸，handle_window_resize提前返回导致EGL仍持有旧尺寸；现将物理目标resize与逻辑configure去重分开，首个临时Surface不反向配置客户自然尺寸。另一路并行工作补齐FBO实际尺寸校验，最终构建包含该公共修复。回归又发现客户紧接首帧从1600×900增长到1920×1080时，较早排队的自然尺寸覆盖了后来的resize；现统一在主线程按回调顺序更新/派发/清理pendingClientResizes，保留最新请求。两项均属于公共尺寸与异步请求语义，不按应用名称特判。

2026-10-14的Debug制品SHA256为2e3334396268a61cdf852221f5eaa1de639d2d9bb85cd23b809cc2b28ee527d3。该版本受控loading用例实际Android UI两帧可见不同弧角、无文字；同一WindowId从contentReady=false切至true，Linux Surface为1920×1080且四象限交界精确位于960/540，无比例失真；Activity重建后同窗恢复真实内容。loading-exit用例在未提交buffer时销毁角色，占位自动消失，窗口清单确认无残留。Chromium经应用中心正常入口实际1971×1378 Surface可见新标签页，等待UI在就绪后完全透明；保留原浏览器恢复提示，未恢复旧标签或清profile。该制品的证据不冒充后续版本全部复验。

2026-10-15回归基线制品02534b339ea3303930fdd8fb59b1add924d8a2666ae9f6855fc49409baba3483（同清单1.0.32，包含上述FBO修复）方向hash/像素、两轮全屏状态ack及前后Surface一致通过；自主几何测试确实检测到请求覆盖错误，立即停止矩阵并保留失败，不按原配置重复运行。修正后最终Debug制品SHA256为a4a2cb6a39b261002cae1c190f3b9cfe3c248d13c4cf686ab0908e71de5a6ba2，该构建含请求排序修复；安装后被并行微信会话的诊断Debug替换，因此不冒充已在a4a2制品完成全部动态复验。

后续复用并行微信会话的138793e1118d461ba68f84d511efd0638fb45964d6927aa2f8ed7820c47441b3诊断Debug，该版本包含同一占位与请求排序修正，另含显式按目标arm的临时shm源对照；本轮不设置该诊断标记、不覆盖安装或操作微信窗口。当前138793诊断Debug的loading用例再次取得两帧不同旋转弧、1920×1080四象限自然尺寸及同窗重建恢复；loading-exit在首buffer前退出后无残留，两项起止APK摘要一致，保留两个微信窗口；自主geometry resize与无反馈循环、单进程双顶层、显式parent单容器、popup真实像素变化/外点关闭、subsurface层级、stubborn显式强退及单轮多窗开闭全部通过。方向/全屏复用02534b基线证据，未在当前诊断版重复完整矩阵，不宣称同一最终制品完整smoke全绿。晚到父关系另以必要的三个测试顶层顺序完成设父、换父、清父、再设父和销毁，端点数量按3→2→2→3→2→2收敛；清父后保留相同WindowId/Guest，真实帧使重新独立的窗口退出占位，关闭后无残留。该小几何探针的640×360 Surface中，300×200圆角以外仍有buffer颜色；最小平面内的几何裁剪保持P6-007待核对，本项只通过端点/首帧状态，未宣称该截图的全部裁剪正确。

Chromium最终通过应用中心正常打开，真实app_id为chromium-browser，Surface1971×1378、contentReady=true；同一WindowId仅一次container_opened，约2.01秒后收到隐藏等待UI的事件，此数仅为单次开窗至内容回执间隔，不等于全启动耗时或保证收益。测试脚本原按chromium精确匹配而未找到目标，读取实际窗口身份后复用原窗完成检查，未重启重开。实际Surface浏览器控件截图已查看，完整页面仅在内存采样、不保留页面正文，随后正常关闭自建窗口。

主机检查：Rust格式及可在Host运行的workspace测试通过，保留一项原有ignored；Android合成器模块9项、窗口模块67项通过（含3项contentReady代次/关闭/重建测试），JNI导出、Debug构建及模块依赖检查通过。设备更新均同Debug签名覆盖安装，无卸载或清数据，rootfs/home保留；前次微信主入口恢复通过；本次更新后的恢复请求又被并行会话换装中断，当前微信窗口由该会话继续排查，不承诺文章子窗口的现场恢复。Release未安排，头显最终合成及实体操作体验仍开放。忽略目录tmp/window-loading-20261014保留本次有界测试报告、脱敏事件与像素，设备端本次截图/查询缓存按请求清理；只关闭本轮测试窗口。


## Codex官方桌面应用兼容核验

2026-10-15，PICO Swan、Android16/API36，固件增量20261013025840，现有Debug APK、Arch Linux ARM 20260815、单PRoot与Smithay运行域。官方Linux桌面应用当前名为ChatGPT并包含Codex，ARM64 Deb版本26.1007.71326；固定来源、下载hash、主ELF及新增libusb依赖见[配方版本锁](../../AppCenterServer/apps/codex/versions/26.1007.71326-2.json)。官方[Linux桌面说明](https://learn.chatgpt.com/docs/linux/linux-app)明确支持ARM64与Arch，原生Wayland仍为实验性支持；这些上游支持不等于Android普通应用UID可用。

### 实际启动与命令隔离

完整官方资源树在独立临时目录经现有Debug的结构化LAUNCH_ARGV入口、Guest uid1000启动，参数为原生Wayland及独立临时用户目录。主进程约501毫秒后以信号5退出，明确报`No usable sandbox!`，并有DRM枚举权限拒绝；未产生可供核验的应用画面。先前精简夹具只报告缺少Electron应用资源，已补齐后才得到上述有效启动结论，不能将精简夹具结果作为兼容判断。

独立执行包内`codex sandbox linux -- /usr/bin/true`，返回`error building bubblewrap command: cannot establish app-server socket mount isolation`，未执行目标空操作。该错误证明此版本的命令隔离准备失败，尚未定位其具体调用及根因，不将其单独解释为内核未编译某能力。官方[沙箱说明](https://learn.chatgpt.com/docs/sandboxing?surface=app)要求Linux bubblewrap或具备非特权user namespace的辅助程序；[已有宿主隔离核验](application-compatibility-audit.md#底层对照与可解决性)来自先前固件，应区分证据版本。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留真实权限边界，原图形配置受限 | 原程序明确报沙箱不可用，已有运行域未提供相应隔离 |
| PRoot | 不改：不伪造namespace或setuid成功 | 路径和身份虚拟化不能授予宿主内核权限 |
| Linux公共环境 | 不改：保留原命令链接及签名依赖 | 原主程序已运行至图形沙箱检查 |
| 共享平台 | 不改：现有证据不指向窗口或输入错误 | 失败发生于出窗之前，未取得Surface |
| 应用自身 | 修复：按接受范围仅关闭本应用图形沙箱 | 用户已接受，图形启动不代表命令隔离恢复 |

### 当前交付边界

[配方](../../AppCenterServer/apps/codex/app.json)保持原程序、现有chatgpt命令链接及原生Wayland，仅按2026-10-15用户明确授权在图形入口关闭Electron沙箱，Codex命令保护保持；[客户端清单1.0.33](../../AppCenterServer/apps/client-versions/1.0.33.json)新增一个开发分类入口，名称为“ChatGPT”，unverified，使用说明为空。本地testing供给codex-center-20261015-r1包含375固定包、20下载入口及18完整合集，全体签名、依赖、基线与成员校验通过，细节见[供给核验](../../AppCenterServer/docs/codex-validation.md)。

最终Debug构建、模块依赖检查、应用模块99项与目录模块84项测试通过；同签名覆盖安装、API36/arm64/Debug入口及rootfs基础检查通过，dataReset=false，未清rootfs、home或已装应用。应用中心真实下载1052519430字节合集并完成签名安装，实际软件包26.1007.71326-2；安装状态、开发分类、APK收录身份及512×512图标核对通过。正常产品入口实际出窗，早期仅显示加载标志，随后现有同一窗口进入登录页；登录页PixelCopy为1363×950、SHA-256为`4d4242a7bb3228d04562ef286d2137571a03afb04303267f9c24d88def2ca274`。早期账号路由查询超时不再作为持续启动阻塞，未证明其最初超时原因。

### 登录按钮与默认浏览器

用户报告点击登录未跳转；当前Guest uid1000中，HTTP、HTTPS和默认网页浏览器查询均意外返回chatgpt.desktop。有效用户HOME为独立绑定的files/linux/home，其mimeapps.list仅显式设置codex回跳，缺少网页默认项；官方desktop又声明HTTP/HTTPS处理能力，未配置默认浏览器时回退选中ChatGPT自身。外部登录链接因此重新启动未带应用中心图形参数的原始入口，日志再次出现沙箱不可用。既有Chromium脚本与配方摘要一致，已具备被接受的Wayland及图形参数，本次无需改浏览器程序或增加保护降级。XDG默认选择规则见[默认应用规范](https://specifications.freedesktop.org/mime-apps/latest/default.html)。

当前用户执行`xdg-settings set default-web-browser chromium.desktop`成功，随后HTTP与HTTPS默认均为chromium.desktop，codex回跳仍为chatgpt.desktop。此项是当前用户的持久配置修复，未修改公共rootfs默认值，未证明新建空HOME的浏览器选择。修复后在当前登录界面点击一次Continue to sign in，既有Chromium窗口新增认证标签，实际PixelCopy确认请求已到达OpenAI认证服务。1971×1378截图SHA-256为`7b40c04e6ab96c54ad9f2119da5f2491d3b5e00bddae5ee41154e49491a501b1`；页面返回`unsupported_country_region_territory`及`Country, region, or territory not supported`。浏览器未打开的问题已解决；当前认证受服务区域限制，未完成账号登录或回跳，不把网络策略拒绝当作应用启动故障。本文不记录认证链接参数或凭据。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保留现有Android权限和网络边界 | 浏览器已收到认证服务的明确响应 |
| PRoot | 不改：保持现有路径与进程语义 | 标准默认浏览器查询和设置成功 |
| Linux公共环境 | 修复：当前用户网页默认设为Chromium | 原默认误选ChatGPT，修复后按钮实际跳转 |
| 共享平台 | 不改：保持正常窗口与输入路径 | 同一窗口点击后认证标签正常显示 |
| 应用自身 | 不改：保持官方认证和回跳处理 | 当前剩余失败由认证服务明确返回 |

本轮最小原配置启动及命令隔离检查各一次，按接受配置正常入口启动一次，登录修复后单次点击复验，复用用户现有Codex和Chromium窗口，未运行完整矩阵或关闭用户窗口。临时原程序、诊断目录与传输文件按精确路径清理；固定来源、构建回执及脱敏证据保留在忽略的应用workspace和项目tmp。登录完成、本地项目修改、命令隔离、GPU、头显与管理员审核仍未验证，Android Release不在本轮范围；不扩大为关闭Codex命令保护。

## ChatGPT启动加载耗时分段诊断

2026-10-27，用户报告打开ChatGPT加载过久。本轮在PICO Swan、Android16/API36、固件增量20261022070807上读取既有Debug日志，并通过应用中心产品入口单次启动已安装的26.1007.71326-3；客户端目录版本1.0.49，profile为`chatgpt-wayland-unsandboxed-v1`。沿用既有单PRoot/Smithay会话及用户已接受的图形配置，未换装APK、升级包、修改代理、清理应用数据或改变保护。本轮不含Android Release、完整窗口/GPU矩阵或应用审核。

### 本轮启动时间线

以下时间为UTC，计时从实际`guest_cmd_launch`开始；不同进程内的启动计时起点不同，不能把应用内部span直接等同于用户点击至可用时间。

| 时间 | 距命令启动 | 证据与含义 |
|---|---|---|
| 02:56:46.283 | 0秒 | 实际启动官方主程序 |
| 02:56:49.287 | 3.00秒 | Debug命令观察返回TimedOut，子进程继续运行；不代表应用启动失败 |
| 02:56:54.362 | 8.08秒 | 官方窗口ready-to-show与Host的container_opened一致 |
| 02:56:55.493 | 9.21秒 | 本地stdio后端初始化成功，握手152毫秒 |
| 02:56:55.796 | 9.51秒 | 官方Host启动关键阶段完成，内部startupElapsedMs=3350 |
| 02:57:02.498 | 16.22秒 | 主窗口账号查询成功 |
| 02:57:04.537 | 18.25秒 | durable远端WebSocket报ETIMEDOUT，初始化前关闭并安排重试 |
| 02:57:07.443 | 21.16秒 | 应用内部app_start为13306.2毫秒，backgroundDurationMs=0 |
| 02:57:08.388 | 22.10秒 | 重试后的远端初始化成功，握手318毫秒 |
| 02:57:08.802 | 22.52秒 | 主窗口路由挂载，renderer内部计时14968毫秒 |

约启动56秒后单次PixelCopy确认1718×1249的已登录主界面，未操作对话或发送输入；截图仅用于判断界面状态，随后删除，不留存个人列表。该检查证明此时已显示主界面，不把路由挂载或截图时刻写成精确首次可交互时间。本轮没有复现持续数分钟的启动，实际点击至可用仍需头显体验确认。

### 既有长等待与持续失败

设备保留的2026-10-26日志中，15:39:43.507启动、15:39:52.135创建窗口，本地后端15:39:51.740已握手成功。随后出现workspace routing unavailable、远端WebSocket超时/重置及重连；主窗口账号查询直到15:42:33.100才报告成功，15:42:43.767出现renderer挂载169611毫秒，15:43:02.441记录app_start=189650毫秒。同一条span的backgroundDurationMs=144575，Host期间也记录失焦及sighted=false；因此约190秒不能全部归因于网络，也不能从后台计时独自断言PRoot或渲染线程被冻结。

另一次16:06:57启动、16:06:58.326出窗后，16:07:51.839的主窗口账号查询明确失败：failureType=accounts_request_failed、accountsHttpStatus=0，16:08:09.270才恢复成功。同一进程日志共有37条远端open_timeout关闭事件，并出现ETIMEDOUT、ECONNRESET、会话目录同步超时及遥测10秒超时；这是分布在整个保留区间的计数，不是单次启动的重试数。网络初始化和后台状态均与长等待相伴，但具体代理、DNS、TLS、远端服务或后台调度的责任比例尚未隔离。

本轮首次远端失败后约4秒完成重试，本地主程序、stdio后端和同一窗口均继续运行，说明启动耗时存在波动，不能把历史故障视为已经修复。当前会话已显示登录后的主界面，不重演2026-10-15的地区拒绝，也不据此验收登录流程、命令隔离或应用功能。

另有两个独立问题：`primary_runtime_update_poll_failed`持续返回`Failed to download primary runtime manifest (404 )`，已证明对应资源请求失败，未证明是版本过期、服务发布缺项或启动的关键阻塞；02:56:48.714～02:56:49.373的三个GPU子进程因EGL_NOT_INITIALIZED退出，出窗后真实frame_presented为L0并有CPU frame_upload。GPU初始化失败和软件路径已确认，其启动耗时占比尚未测定，不能把软件呈现写成GPU Gate通过。

### 分层判断与后续范围

| 层级 | 当前判断与建议 | 依据与未证明项 |
|---|---|---|
| 宿主限制 | 保持现有权限与网络配置，先对照前台可见状态及目标连接 | 原窗口能出图；失焦/可见性变化不能单独证明系统挂起 |
| PRoot | 暂无依据修改公共会话或伪造能力 | 实际主程序及本地stdio后端初始化成功，未取得异常系统调用证据 |
| Linux公共环境 | 后续核对应用实际继承的网络路径及共享EGL初始化 | 远端超时与EGL失败均存在，尚未定位具体环境项 |
| 共享平台 | 保留当前窗口生命周期与真实L0报告 | 约8秒出窗；现有证据不足以将后续数分钟等待归因于窗口创建 |
| 应用自身 | 继续核对账号初始化依赖、远端重连及运行时清单404 | 原厂日志直接记录失败；不通过跳过账号检查、关闭命令保护或吞错误缩短等待 |

官方[Linux桌面说明](https://learn.chatgpt.com/docs/linux/linux-app)仍将原生Wayland标为实验支持；该说明不能解释本次网络错误，也不替代真机时间线。停止线为取得一次当前入口、实际画面及能区分本地启动与联网等待的证据；本轮已达到，未重复开窗或扩展为完整性能测试。后续若复现，应在同一前台窗口同步核对账号请求、远端握手与后台时间，先区分网络等待和调度影响，再决定修复层级。

复现入口为当前Debug的`DeviceDebugProvider.app_center_open`、app_id=codex；按唯一request_id读取回执，以windowId关联Host事件，再对照`~/.local/state/codex/logs/YYYY/MM/DD/`的原厂日志。只提取时间、事件、错误码和时长，不导出账号标识、URL参数、对话或配置正文。单次截图及本轮Provider回执精确清理，正常请求关闭本轮测试窗口，保留用户已有会话和窗口。P6.3-034-I04重新开放，清单404及GPU失败分别单列；本轮仅诊断，尚未修复。

## 浏览器安装后的默认关联与设置页切换

2026-10-15，PICO Swan、Android16/API36，固件增量20261013025840、Arch Linux ARM20260815，保持单PRoot与Smithay。用户要求当前及未来浏览器安装包自带缺省默认浏览器初始化，并允许浏览器设置页重新选择。当前最终供给Chromium153.0.8010.36-7、Firefox157.0.1-4、客户端1.0.35；供给、输入锁及规则见[安装后策略](../../AppCenterServer/docs/browser-defaults-validation.md)。两款主ELF与既有版本一致，未扩大既有内部沙箱降级。

### 安装身份与明确默认项

两款新包携带各自的标准PostTransaction钩子，公共算法检查XDG明确默认项，缺省才初始化，不把临时回退到ChatGPT当作用户选择。HTTP、HTTPS与HTML已有有效项保留，仅补缺；专用协议不改。Chromium包装设置CHROME_DESKTOP=chromium.desktop，修正上游chromium-browser.desktop与实际Arch入口不一致，依据为[匹配版本源码](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/common/channel_info_posix.cc)。

Debug1.0.34的真实签名升级完成，两款版本6/3及两个ALPM钩子执行记录均核实，当前用户Chrome默认保持；但独立复验发现钩子按UID反查先命中Arch的alarm账户，错误HOME写入失败。此前只检查切换后UID1000，不能证明用户和HOME正确。修订7/4改为按spatialdesktop查询并核对UID1000、/home/spatialdesktop，再runuser执行；修复源码的真机root入口返回preserved，实际桌面用户Firefox选择保持。最终Debug1.0.35已完成真实签名升级，实际版本为7/4；两项ALPM安装后钩子执行记录已取得。复验实际已安装的两个root入口均返回preserved及成功终态，用户名、UID与HOME为spatialdesktop:1000:/home/spatialdesktop，原Chrome默认与codex关联保留。

### 功能与原生改选

Arch构建域11项检查通过，使用真实xdg-utils覆盖空默认、已有选择、部分配置、失效入口、系统默认、GIO关联和手动改选后的保留；包内钩子生成与锁定亦通过。设备独立配置中，Chromium和Firefox各自初始化HTTP/HTTPS/HTML成功；随后调用另一款规则仍保留原选择，codex专用关联不变。普通用户配置检查与root安装入口分别取证，不互相替代。

Debug1.0.34正常入口取得Firefox画面；用户开始使用该窗口后予以保留。独立Firefox临时profile打开设置页，实际点击Make default后，桌面用户三项默认均变为firefox.desktop。设置页前后1600×1215 PixelCopy SHA-256分别为`e5d10d89259e75e80cabf0b80c07b04dfacc7505e176ba8f03e5f7143968fb68`与`c1ec3cd318e71bb97366e20e5c06237531d69d0783111d348f201faf06580c67`。临时窗口已正常关闭，图形检查期间保留用户正在使用的原窗口；后续必要Debug覆盖重启会话，HOME及个人资料保留。

Chromium独立配置取得正常画面及原生设置页，随后当前全部窗口Surface暂不可用，按钮目视操作停止。改用Chromium自身make-default-browser入口，返回0，HTTP/HTTPS/HTML实际恢复为chromium.desktop，codex仍为chatgpt.desktop；原生入口直接调用SetAsDefaultBrowser，依据为[同版本实现](https://github.com/chromium/chromium/blob/153.0.8010.36/chrome/browser/chrome_browser_main.cc)。此项证明原生设置默认动作，不能写成Chromium按钮目视验收；最终修订的主程序与包装相同，安装路径另行验证。

最终本地供给browser-defaults-20261015-r2包含375固定包、20下载入口及18完整合集；全体公开合集的签名、整体/成员、数据库与基线核验通过，目录与文件服务均ready=true。Debug1.0.35构建、模块依赖及183项应用/目录测试通过，同签名覆盖dataReset=false，rootfs20260815与HOME保留；原生设置动作证据来自相同主ELF及包装的1.0.34，最终安装策略在1.0.35单独复验。最终已安装版本的两款空配置初始化与交叉保留再次通过；临时profile、脚本与本轮查询缓存已精确清理。Chromium按钮目视仍未完成，Android Release与完整GPU/媒体矩阵不在范围。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：沿用当前UID与权限 | 标准用户默认配置可正常读写 |
| PRoot | 不改：保留原进程和路径语义 | 按明确桌面用户切换已实际通过 |
| Linux公共环境 | 修复：包内仅补缺，并使用正确桌面HOME | 原始alarm与桌面用户共享UID1000 |
| 共享平台 | 不改：沿用统一签名包事务 | 包内标准安装后钩子承担安装策略 |
| 应用自身 | 修复：Chromium声明实际desktop身份 | 原生设置动作已选中正确入口 |

## DeepSeek Harness官方源码桌面端接入

2026-10-15，目标固件20261013025840、Android API36、arm64-v8a，使用Debug1.0.37及deepseek-harness-20261015-r2本地testing供给；同签名覆盖安装dataReset=false，rootfs20260815与Linux home保留。固定官方0.2.1-alpha.3源码适配包0.2.1.alpha3-2完成376固定包、21下载入口、19完整合集核验，应用中心真实签名更新及全部22项通过；183项客户端单测和模块边界检查通过，当前应用保持unverified。

原开启图形沙箱的入口和标准4755权限对照均在辅助程序归属检查阶段退出；普通Guest中的文件uid1000无法提供真实root归属，对照结束恢复0755。用户随后授权现有及未来应用有沙箱开关、且开启无法正常使用时使用关闭参数，无需逐款确认；修订2据此固定--no-sandbox及Wayland参数，应用中心与包内desktop统一经过专属启动器。原图形隔离仍受限，未伪造能力。

最终正常应用中心入口实际显示750×958中文欢迎页，应用名称为DeepSeek Harness；添加API Key进入配置页，空输入时保存禁用，返回登录入口可见。欢迎页实际Surface SHA-256为4c0d01cd5fd86683b87493777b0d991df8bdb063d4e21b9764f4a996b00ee4c4，配置页为7da1d1b44da3c2675196dff487a30a69e61df4b14e7da55d6715ccd355c2d49a。未输入或读取凭据，登录、模型请求及实际智能体任务未验证。

普通Guest uid1000下，Node24.21.0、Koffi及node-pty模块加载通过；捆绑Python3.12.14、NumPy2.3.5和Pandas3.0.1导入及数值运算通过。修订2将运行时移出虚拟ASAR路径，官方模块默认路径的隔离探测返回full，原ENOTDIR路径错误已解决；这不代表命令执行已通过。

按上游只读与工作区写入配置分别启动shell，均返回125和exec failed: Permission denied；相同UID不经隔离启动器的同一shell返回0。未执行到文件操作，未证明读写边界通过；实际拒绝位置待定位，不能据此认定内核没有Landlock。PRoot加载器来自APK原生库目录，其与授权路径的兼容关系仅是待核实方向。完整来源、签名和分层建议见[适配记录](../../AppCenterServer/docs/deepseek-harness-validation.md)。

ChatGPT名称修订3保持，当前已安装版本26.1007.71326-3；修订3与修订2的4128个非.PKGINFO成员类型、权限、链接及摘要一致，仅更正名称和包元信息。本轮未重测ChatGPT登录及任务。

原带沙箱入口及权限对照各一次；本轮两次误用前台服务调用触发Android超时，crash日志明确为ForegroundServiceDidNotStartInTimeException，修正为项目既有普通startservice后完成参数检查一次及最终正常入口一次。诊断调用错误导致过宿主退出，未作为应用故障修复或能力结论。窗口串行取证，自有检查窗口和临时目录已清理，用户profile保留；头显目视、完整GPU矩阵及Android Release不在本轮范围。

### 主页面连接状态反复切换

2026-10-15，修订2及Debug1.0.37下，用户报告左下角连接状态循环；固定源码确认该提示对应界面与本地后台的Connection状态。稳定后台上30秒观察有30次WebSocket异常关闭，码1006、无关闭原因，约每2000毫秒成对发生。短时底层观察进一步记录EFAULT，没有应用主动终止或WebSocket协议错误。

独立普通Guest对照使用同一Electron内嵌Node24.21.0：本地连接单写2字节、合并写2字节与1字节分别成功收到2和3字节，合并写2字节与空Buffer报EFAULT，Node错误字段syscall=write。同版ws空载荷Ping同样失败，1字节Ping收到Pong。结合上游每2000毫秒的空载荷心跳实现，确认空缓冲写入失败导致连接关闭与自动重连；尚无内核调用追踪，Electron/Node、PRoot与宿主的责任边界待定位，当前安装包未修复。完整对照与分层建议见[连接诊断](../../AppCenterServer/docs/deepseek-harness-validation.md#主页面本地连接反复重连)。

原窗口采样被一次APK覆盖更新中断，该事件晚于用户报告；之后正常入口补充一次取证。一次错误字段诊断脚本的变量引用错误另外导致后台退出，已停止该诊断并恢复正常入口，新后台运行已确认。检查器已关闭，自有测试进程与设备临时目录清理；未读取凭据、消息或用户画面，未修改供给或启动参数。图形沙箱与受保护命令结论保持独立，本轮未构建安装APK或执行Android Release。

### 空WebSocket帧发送修复与复验

2026-10-15，修订3及Debug客户端1.0.38采用与原供给一致的冻结Linux基线，实际覆盖安装dataReset=false，rootfs20260815、Linux home及用户配置保留。应用中心执行0.2.1.alpha3-2至0.2.1.alpha3-3签名升级，结果Completed且重建索引成功；实际包数据库及已安装壳归档摘要核对通过。供给deepseek-harness-20261015-r3的376包、19完整合集和21入口核验通过，公开目录SHA-256为19474e0cbde1bb9a81f710ae6d1f408ccd7588e8ed29c17c72b30a220ff2851b；原32批次保留，扩容后实际服务加载33批次。

修复覆盖后台ws8.22.0及桌面壳ws8.21.3，空载荷只发送完整帧头，保留空消息、Ping/Pong和Close的协议字节与回调；不改变两秒心跳、超时检测、认证或命令保护。两份依赖各20组协议检查、31项配方检查、20项服务检查及183项客户端单测通过，最终壳归档和生产运行时完整性均核验通过；来源、固定摘要和打包目录处理见[修订3记录](../../AppCenterServer/docs/deepseek-harness-validation.md#修订3空帧发送修复)。

正常应用中心入口打开原工作区，窗口一次；后台同一PID上只读观察60秒，2条连接保持存活，58次Pong、0次关闭、0次底层错误。独立真实双向空Ping/Pong、双方各两条空消息及空Close均通过；关闭码1005表示正常未携带状态码，未见1006或EFAULT。图形启动器实际保留--no-sandbox，原反复重连问题已解决，命令权限问题和应用审核仍开放。

设备恢复前台后取得1600×1025有效Surface；实际左下角区域没有重连提示，稳定连接时上游隐藏指示。PixelCopy原图SHA-256为c1609d32c932a401f18efebccfc4fd441053eaec39ef8a3a397b6a7cce928d87，仅核对状态区域，原图和临时区域图已删除。观察器、检查器端口、自有进程及设备临时目录已清理，用户应用保持打开；未读取凭据或网络正文。未扩展模型任务、完整GPU矩阵、头显目视或Android Release验证。

## Discord部分表情显示为空框

2026-10-15用户报告部分图标呈长方形空框，而相似图标在其它位置正常。本轮仅诊断当前已打开的Discord（Vesktop1.6.7-2）Debug窗口，不安装、不重启、不改变字体或启动参数；完整矩阵0次，新建图形窗口0个。一次PixelCopy取得2045×1148实际Surface，频道名及窗口内标题的部分Unicode表情为空框，铃铛、普通按钮图标、消息反应的彩色表情和图片正常；无整窗几何错位、分块花屏或裁切迹象。截图SHA-256为`57b9e2117cd5f53d899531eb72b49c0b4b265d8b18097cfb366bf7f2edcb390b`，不保留截图、频道名、用户资料或消息正文。

同一PRoot会话通过既有普通应用启动入口运行一次无窗口只读检查，实际UID1000；未读取Discord账户配置或聊天数据。Fontconfig2:2.18.3-2、DejaVu2.37+18+g9b5d1b2f-8、文泉驿0.2.0_beta-12已安装，另有Adwaita及Liberation字体。`fc-list :charset=<十六进制码点> --format='%{family}\n'`枚举全部注册字体，不以fc-match返回了某个字体就认定其包含字形。

| 字符 | 全部注册字体的覆盖结果 | 对照意义 |
|---|---|---|
| 📢 U+1F4E2 | 无 | 现场标题同字符为空框 |
| 👍 U+1F44D、💻 U+1F4BB、区域指示符 U+1F1E8 | 均无 | 当前字体覆盖存在公共缺口 |
| 🔔 U+1F514 | Adwaita Mono | 现场频道中的铃铛可以显示 |
| 😀 U+1F600 | DejaVu Sans | 部分普通字体包含少量表情 |
| ✔ U+2714 | 多个普通字体 | 符号支持随字形而异 |

`fc-list`无任何Emoji专用字体，`pacman -Q noto-fonts-emoji`确认该包未安装；`fc-match emoji`与sans-serif均回退到文泉驿微黑，不能提供上述缺失字形。`/etc/fonts/conf.d`已有34条标准规则，与此前VS Code缺失规则的故障不同。公共底座的`scripts/guest-base/build-in-wsl.sh`默认包清单只有DejaVu与文泉驿两项字体，未声明Emoji字体，和设备现状一致。Android字体不会因宿主能显示某表情而自动成为Guest Fontconfig的字体输入。

已确认的事实是字体供给缺口及现场缺字符号相符；最有依据的根因是文字位置缺少Emoji回退字体。消息反应中的彩色表情能显示，与Discord在这些位置使用独立图片资源的机制一致；本轮未附加渲染器调试器读取DOM，因此不把截图内每个正常表情都断言为已核验的img节点。没有证据表明SpatialStudio不支持该类图标或GPU拷贝遗漏特定字符；首次诊断未实施修复，随后补齐字体后的正常入口因果复验已通过，见下节。

Chromium的[Linux表情回退实现说明](https://chromium.googlesource.com/chromium/src.git/+/671511b00e2d6c374a3079c1c379d2d0dfad32fe%5E%21/)明确通过Fontconfig寻找可用Emoji字体，并警告将Emoji字体全局置顶可能改变数字等普通文字；[Noto Emoji官方说明](https://raw.githubusercontent.com/googlefonts/noto-emoji/main/README.md)提供Unicode彩色表情字体及Linux支持说明。建议在共享Linux字体供给补齐固定版本、签名及许可的Emoji字体，保留标准字体回退规则；同时处理存量环境升级和新环境底座，避免给Discord单独替换字符、覆盖CSS或禁用GPU。本轮未生成字体包、未部署此建议，也未证明所有彩色字体格式或所有应用都可用。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：保持现有权限和显示接口 | 当前Surface能显示文字、图标及彩色图片 |
| PRoot | 不改：不增加字符或应用特判 | 同UID字体枚举正常返回，缺少实际字形 |
| Linux公共环境 | 修复：共享字体供给补齐Emoji字体 | 无专用字体，多个缺字符号覆盖为空 |
| 共享平台 | 不改：当前不调整窗口或GPU链路 | 现象与缺字覆盖相符，无传输损坏证据 |
| 应用自身 | 不改：保留当前页面与入口 | 尚无应用资源或文字内容错误证据 |

已达到本轮分析停止线，用户窗口保持打开；设备临时脚本、传输文件和只读检查结果已精确删除，本地截图及含窗口标题的JSON已删除，只保留无用户正文的字体枚举和尺寸/hash摘要。初次诊断未清用户数据、未做字体补齐前后对照；后续修复与复验见下节，头显最终合成和Android Release仍不在本轮范围。

## 共享Emoji字体自动供给与复验

2026-10-15用户要求环境初始化自动获得Emoji字体。实现沿用APK离线基础环境供给：构建阶段自动下载并校验固定版本字体，设备新rootfs安装时写入，已有环境每次会话启动前检查并补齐；设备首次使用无需联网请求字体。独立APK管理目录不受旧冻结overlay覆盖，也不改pacman包拥有的字体文件或ALPM数据库，因此保留当前应用合集与签名基线，未重签或覆盖历史供给。

来源为Google官方[Noto Emoji v2.051](https://github.com/googlefonts/noto-emoji/releases/tag/v2.051)，commit`8998f5dd683424a73e2314a8c1f1e359c19e8742`，OFL-1.1；固定输入见`scripts/fonts/noto-color-emoji.json`。`NotoColorEmoji.ttf`为10673480字节，SHA-256为`72a635cb3d2f3524c51620cdde406b217204e8a6a06c6a096ff8ed4b5fd6e27b`；随附许可4301字节，SHA-256为`6a73f9541c2de74158c0e7cf6b0a58ef774f5a780bf191f2d7ec9cc53efe2bf2`。原始官方字体不做子集化、字形修改或格式转换。

Gradle preBuild调用`scripts/fetch-shared-fonts-linux.sh`及`scripts/fonts/prepare.py`，校验缓存或下载文件的固定大小和摘要后原子发布APK资源；有界重试三次，失败阻止构建。资源与许可一起进入APK。RootfsManager在新安装的provision中调用SharedFontProvisioner，RuntimeSupervisor在启动已有PRoot前调用同一实现，由app组合根注入资源流；目标为`/usr/local/share/fonts/spatialstudio/NotoColorEmoji.ttf`及同目录`LICENSE.txt`。目录及目标文件拒绝符号链接，资源大小和摘要再校验，同目录临时文件fsync后原子替换；已匹配文件不重写，失败清理临时文件并保持旧文件，安装或会话不会伪报成功。会话下次启动可重试，不另建PRoot、后台下载服务或应用名称特判。

保留34条标准Fontconfig规则；没有把彩色字体全局强制置顶，没有改中文、英文、等宽字体、用户CSS或Discord启动参数。字体以共享资源供所有使用标准字体回退的Linux应用发现；不保证应用内置字体引擎、全部组合序列或未来新增字符都自动可用。

主机RootfsManager与字体供给共48项、RuntimeSupervisor84项测试通过，合计132项；新增检查覆盖首次安装在READY前执行供给、已有目录补齐与幂等、错误摘要保留旧文件并重试、目标/祖先链接拒绝及清单路径越界。Debug构建和模块边界检查通过；新rootfs首次安装路径由FakeExtractor单测覆盖，本轮未清设备数据重装整个rootfs。

最终Debug APK SHA-256为`fd856f71a837d58a924dc3664b5c39e2e1b3f90d011f5ba7756d7366e7b05527`，同签名覆盖安装成功，未卸载、dataReset=false，rootfs20260815、Linux home、Discord登录及原频道保留。应用中心clientVersion1.0.38与`deepseek-harness-20261015-r3`供给保持。通过实际应用中心打开Vesktop1.6.7-2一个窗口，启动前共享供给已自动完成；设备目标字体摘要与最终APK资源及上游锁一致。

普通UID1000复查`fc-list`，此前缺失的U+1F4E2、U+1F44D、U+1F4BB、U+1F1E8均有Noto Color Emoji覆盖；U+1F514、U+1F600、U+2714也有该字体覆盖，原有字体仍可枚举。`fc-match emoji`返回Noto Color Emoji，无需专属配置或额外手工执行fc-cache。最终2045×1148实际Surface中原先空框的公告喇叭、电脑及多个频道分类表情恢复为彩色，铃铛、普通图标、中文和布局正常；截图SHA-256为`88d4bfc12e12a638d8086491a97c376ef70cbe5c3461f775fc29f8f41e9d537d`。字体补齐前后的同版本应用画面与覆盖差异完成因果复验，`P6.3-029-I03`标已解决；不改变应用整体审核状态。

本轮只进行一次最终Debug部署和正常入口图形复验，完整窗口/GPU矩阵0次；初始化网络独立性由资源内置与实现路径证明，未额外断网重装设备。窗口保留打开；设备两次无窗口字体检查脚本、传输文件和结果，以及本地包含频道内容的截图、裁片和窗口快照均已精确删除，只保留字体、版本、尺寸与摘要等无用户正文记录。头显最终合成、全部Emoji、语音功能及Android Release不在验证范围。

## Postman卸载后的目录与下载连接恢复

2026-10-16，用户反馈在应用中心普通卸载Postman后条目消失，无法重新下载。设备为既有Debug客户端清单1.0.38，供给deepseek-harness-20261015-r3，Postman包12.32.1-1及原启动配置未变；本轮不构建或安装APK，不清除应用数据，Android Release与应用功能审核不在范围。

故障时设备USB reverse为空，本地目录服务健康检查失败。实际客户端刷新得到catalogAvailable=false、discoverCount=0、installedCount=22，Postman不在已安装列表；APK仍登记Postman，已签服务目录包含21个下载入口及Postman精确身份。共享目录不可达时，客户端仅保留本地已安装入口；因此普通卸载后该入口不再显示，不能据此判断应用下架或不允许下载。未证明本次连接丢失由卸载触发，USB/ADB重连与开发机进程停止的具体时间未取证。

恢复本地目录服务并通过既有device.py建立配置中的USB reverse及Windows回环relay后，客户端真实刷新catalogAvailable=true、discoverCount=21，精确集合与1.0.38客户端清单一致；全部列表恢复21个下载入口及内置播放器。Postman恢复为DOWNLOAD来源、installed=false、action=INSTALL。文件服务冷启动需读取历史471个合集共267.66GiB计算hash，管理脚本45秒健康等待先于实际监听结束，不能将该脚本的超时独自判为文件进程退出；等待原进程完成，不反复重启。

本轮预算为一次故障状态检查、一次恢复刷新及一次Postman重装，零Linux测试窗口，不重跑完整矩阵；达到下载/安装及入口恢复证据后停止。底层建议：该故障属于开发供给服务与连接，暂无PRoot、Linux公共环境或应用补丁依据；保留签名、TLS及目录唯一安装来源，使用现有服务和设备配置入口恢复。

复现与恢复入口（从项目根目录执行）：

```bash
python3 AppCenterServer/scripts/service.py start
python3 AppCenterServer/scripts/device.py
python3 AppCenterServer/scripts/service.py status
```

文件服务完成冷启动后，双服务健康检查通过。对当前全部19个完整合集逐个执行验证证书的HTTPS HEAD，均返回200，Content-Length及ETag分别匹配签名目录的size与sha256，并声明Range支持；这些合集覆盖21个下载入口。通过现有Debug入口调用产品StoreController.requestInstall一次重装Postman，文件服务实际传输676537704字节，与Postman签名合集大小完全相等；签名包事务Completed、error=null、reindexFailed=false，刷新后installed=true、action=OPEN、discoverCount=21、installedCount=23。原故障的目录/下载/安装范围已解决，未打开Linux测试窗口、未清除个人资料；账号、请求工作流与头显体验仍未复验，不授予应用审核完成。

本次仅恢复现有本地开发供给，不修改客户端或服务代码，不切换目录或制品版本。开发机服务与USB/ADB转发仍为当前来源的必要条件；断开后按上述入口恢复，不能把本次恢复描述为已部署独立远端服务。TODO结构校验通过；临时证据与检查脚本位于项目忽略的tmp，设备端调试回执已由公共入口取回并删除。

## 扩展初始中文与符号字体供给

2026-10-16用户要求初始环境提供更多字体，复用共享Emoji字体的APK离线供给路径，新增Noto Sans CJK SC 2.004与Noto Sans Symbols 2 2.008。前者锁定notofonts/noto-cjk commit`523d033d6cb47f4a80c58a35753646f5c3608a78`，后者锁定Google Fonts commit`7b6724ac7ececc713e9ba93af309f7520c9a80a3`；两者均为OFL-1.1，各自完整许可随字体进入APK和Guest，固定来源、大小及摘要分别见[scripts/fonts/noto-sans-cjk-sc.json](../../scripts/fonts/noto-sans-cjk-sc.json)与[noto-sans-symbols2.json](../../scripts/fonts/noto-sans-symbols2.json)。没有修改上游字体、做子集或复制宿主机器的字体。

Noto Sans CJK SC为16,437,364字节、SHA-256为`2c76254f6fc379fddfce0a7e84fb5385bb135d3e399294f6eeb6680d0365b74b`；Noto Sans Symbols 2为1,233,128字节、SHA-256为`7d5fb73b7ca67a6798101741f5d280a3d016a56a197afcd4199dbb57b4b82a21`。新增字体合计17,670,492字节，另加8,684字节许可，原Noto Color Emoji版本及摘要不变。中日韩字体含44,810个Unicode映射，符号字体含2,955个；这些是各字体映射数量，不能相加为新增独立字符数，也不代表覆盖全部Unicode。

候选字体静态核验发现Noto Sans CJK SC同时包含原昵称基础汉字、U+20DD及U+20DE，U+20DE有实际非空轮廓，填补此前同一字体联合覆盖为空的缺口；还包含部分CJK扩展字，例如U+20BB7。没有选用字形更粗糙的Unifont候选，也没有为微信指定字体或把Emoji全局置顶；保留标准Fontconfig规则、用户字体及包管理器字体。

构建准备脚本对三份固定字体清单先校验commit及字体/许可文件的名称、大小、摘要和来源，再生成六项资源的合并manifest；Gradle把三份清单纳入输入。SharedFontProvisioner继续按固定允许名称、大小和摘要离线写入原目录，新rootfs首次安装及已有环境每次会话启动都会执行，原Emoji文件匹配时不重写；缺少任一新增字体或许可、重复名称、重定向目录、错误摘要仍拒绝成功。

最终Debug的rootfs-manager单元检查50项通过，含7项共享字体供给检查；新增旧Emoji环境升级及不完整/重复清单拒绝，既有新rootfs在READY前供给、摘要错误保留旧文件、祖先/目标链接拒绝等边界保持。Debug构建与模块边界通过，APK SHA-256为`1d76f3b67537d5f88458617370efb3e536612e62514c853e828168b9723fdfb7`，六项字体/许可的APK内字节与锁定摘要全部匹配。

普通同签名覆盖安装成功、dataReset=false；仅通过应用中心正常入口打开微信，已有rootfs20260815启动后六项资源自动落盘，逐项hash与APK一致，没有手工推送字体、重装rootfs或执行fc-cache。普通UID1000复查显示Noto Sans Symbols 2及原Noto Color Emoji均已注册，原来联合覆盖为空的“汉字+U+20DE”现在由Noto Sans CJK SC覆盖，联合匹配也返回同一字体。新rootfs的首次安装路径由单元测试覆盖，本轮没有清数据重新安装新rootfs。证据摘要位于tmp/wechat-font/expanded/build-result.json、device-fonts.json及before/after-font-coverage.json。

同一APK内GPU资产仍为`ec20e954b95daa8b6011ec268e290216916f8abb589e92755accf7829aa7c80d`，设备Turnip仍为修订17、库hash为`6aaba86008015a0ff6727b548956e11c7219bfe1e5576460f8048e4265f67cbd`。本轮完整GPU矩阵0次、独立测试窗口0个，只打开一个微信登录窗；正常入口取得有效640×475实际Surface，点击登录后微信提示手机确认。原昵称视觉复验当前等待该认证，I04保持待验证，不以字形覆盖枚举替代实际微信显示；应用整体审核、全部Unicode与Android Release未授予通过。

## 应用中心静态清单与按需下载

2026-10-16按用户明确要求调整应用中心列表与服务的职责。Debug客户端清单1.0.39使用相同21个官方应用、原包版本与deepseek-harness-20261015-r3供给；APK SHA-256为aa8a335af77135c50ed76fc847c04c47eeb51a2cca4bf668a369c065169b836f。同签名覆盖安装保留rootfs、Linux home及用户应用资料，本轮不涉及Android Release或新增应用审核。

官方身份、分类、网站、许可与文案由配方选择清单生成并编译到APK；初始快照在本地扫描前就提供21个下载入口及内置播放器。后续只扫描实际desktop/包所有权合并安装动作，未知用户应用动态归其他应用；环境替换清除旧安装资格时仍保留静态官方卡片。浏览、搜索和刷新不请求服务器；点击安装后才由统一包管理路径取得并验证签名目录、精确版本直链和合集。目录或文件连接失败显示“服务连接失败，请检查网络连接后重试”，签名/版本等元数据错误显示“应用中心下载信息校验失败”；失败不移除卡片、不创建包提交。静态展示不授予远端下载信任，原签名、TLS及完整升级校验保持。

主机验证：82项目录、74项包管理、101项app单元测试及模块边界通过；32项配方检查通过，覆盖编译身份/网站/许可与下载注册表匹配、首次未扫描列表、无Linux环境、卸载后卡片保留、用户入口动态增删、旧卡片拒绝启动、环境替换与连接失败后重试。Debug构建通过，不重编Linux制品或改写已签供给。

真机验证预算为零Linux测试窗口、一轮Postman普通卸载/离线安装失败/恢复重装，不清个人资料；最终快照初始化补充后只针对最终APK做离线冷启动及未安装Remmina的一次失败反馈，不重复卸载和重装。实际客户端刷新前后目录服务健康计数完全相同，证明浏览未请求目录。移除配置中的目录USB reverse后，Postman普通卸载Completed，21个官方入口、22个全部条目及原其他应用列表保持；Postman动作恢复INSTALL。离线安装Failed且返回固定连接失败提示，列表与安装状态不变；恢复原转发后通过同一StoreController签名安装Completed、reindexFailed=false，Postman恢复OPEN。

最终APK在目录转发断开时同签覆盖并冷启动，首次只读state在本地扫描前即返回21个下载入口、22个全部条目，随后扫描正确恢复Postman已安装状态；未安装Remmina点击安装返回同一连接失败提示，官方与其他列表不变、服务器计数无变化。测试后由既有device.py精确恢复转发，Postman保持安装，未安装Remmina未被修改。最终管理窗口1760×1200实际PixelCopy显示应用中心全部列表、开发分类及Postman卡片，文字、图标和分类布局保持；此像素仅证明Android窗口内容，不能代替头显最终合成。设备回执已由公共入口取回并删除，临时报告与截图留项目忽略的tmp。

历史1.0.38及以前的“目录不可达时未安装官方卡片消失”行为不再适用于当前实现；早先服务恢复记录仅说明该次供给链路，不能替代本节的客户端修复。G0～G6、应用审核、账号功能、头显最终合成及Android Release范围均不因列表修复而改变。

## 播放器Spatial UI与绝对定位进度条

2026-10-16按用户要求重构内置播放器，目标为真实PICO侧窗、简洁图标控件、小窗口可操作及本地媒体设置，不更换既有GPU视频输出路线。目标仍为Swan、Android16/API36、PICO OS6.2.0；本轮冻结Spatial SDK BOM6.0.0、libmpv0.41.0，仅使用Debug客户端1.0.40及既有本地testing供给，同签名覆盖安装保留rootfs、Linux home和应用资料。APK SHA-256为`f41f2bf89043a6a8087ed1fc30767bdce9dc7ddcfc1557ce7c8ebd58c1427300`，未新增Linux制品或修改既有应用审核。

调研于当日联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，其声明语料覆盖OS6.1；Web读取失败后以有界curl取得同一官方页面。直接核对[自定义Activity](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_自定义空间容器的-activity.md)、[Subwindow](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_subwindow.md)、[Button](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_button.md)、[SegmentControl](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_segmentcontrol.md)及项目解析的同版AAR签名。官方要求自定义Activity以SpatialActivityDelegate设置Spatial内容，Subwindow固定360dp且与主窗等高；本轮用一个右侧Subwindow切换文件/设置内容，不复用Android PopupMenu或独立左侧窗。菜单和悬停使用Spatial UI Menu/tooltip；动态语料没有整套复制入库。文档只证明API声明，实际布局与交互另取真机证据。

播放控制栏为约50%不透明度的深色底、白色图标与细进度轨道；播放/暂停、文件夹、更多、返回上级和关闭均为代码绘制符号，文字文件行与选项使用统一浅色小圆角按钮。解码器只显示“自动/硬件解码/软件解码”，没有实际解码状态或字幕自动加载说明。播放中无操作4秒渐隐，画面点击切换显隐，拖动或侧窗打开时保持可操作；侧窗高度不足时可滚动，底栏文件名可省略。

文件浏览只列当前Linux home目录下的文件夹及对应媒体类型，默认过滤点文件/目录，以显式开关开启；有界后台读取不跟随符号链接。播放后及字幕浏览从当前视频目录开始。目录和Activity保存路径统一canonical后再算相对路径，避免Android私有目录别名产生越界相对路径。异步刷新使用不可变列表快照，修复旧LazyColumn布局在列表清空期间空指针闪退；最终版本需逐项复验I03/I04，不以编译成功标解决。

控制协议升级为v3：类型化倍速、三档渲染质量、解码请求、字幕开关和音频偏移；实际decodePath继续单独记指标，硬解模式不允许软件回退，自动模式保留回退。字幕默认开启并加载同目录同名srt/ass/ssa/vtt，菜单包含内嵌及同目录外部字幕，长名省略并由SDK悬停显示完整名称；其它字幕选择复用侧窗。声音包含音轨、音量和±10秒偏移。Surface恢复保留媒体位置、暂停、音量、倍速、质量、解码、音轨、外部字幕及字幕开关；framework只报告实际支持的能力，不借Debug libmpv结果授予Release通过。属性语义核对[mpv官方手册](https://mpv.io/manual/stable/)，同时读取固定v0.41.0源码选项说明。

用户报告的两项进度条故障属于Host交互定位：SDK Slider的相对拖动在越界后回移过早，空白处起拖仍按原滑块位置累计。产品进度条改用绝对局部坐标，按下即定位，按轨道两端限制显示值但不累计clamped delta；鼠标仍在外侧时保持端点，回到轨道内才改变。提交seek后短暂保持用户选择位置直到引擎快照跟上，避免旧播放位置造成闪回。音量仍使用SDK Slider，不引入任意mpv属性或CPU视频上传。

主机验证：media-bridge13项、spatial-window-host67项、app102项单元检查、模块边界及Debug构建通过，合计182项；新增隐藏文件显式开关、目录与符号链接边界、字幕同名优先及类型化状态恢复覆盖。构建与主机测试不代替实际播放、空间位置或头显体验。

真机最终APK只开一轮自有播放器，复用同窗执行各项；完整媒体/共存/性能矩阵0次。主窗口1968×1128，文件和设置侧窗720×1128；文件切换到更多时侧窗rootId完全相同，内容替换，未额外保留文件窗。默认隐藏样例点文件/目录，显示开关后两者出现并可进入；目录刷新与上级返回无异常，播放后重新浏览及其它字幕选择均从视频目录开始。早期刷新空指针和路径别名故障按I03/I04修复，最终APK相同原操作复验通过。

最终UI交互代码与同轮前版相同：原位拖动实际帧显示右端轨道约x1843，指针1950→2200→2100→1990时滑块均停在1843，回到1800时才到1800；左端约x125，指针30→−200→−100→60时停在125，回到250才到250。空白处按下x600和1500时第一张帧的滑块立即分别到600和1500；松开后也保留选择位置，未闪回旧位置。该证据来自精确存活播放器root上的单次完整指针序列和每步View树图片，不是纯函数或坐标累计模型测试。最终APK还检查640×360内容（含透明frame为688×408）：底栏三个图标、文件名和双端时间均完整，进度条仍有可操作宽度；720×408侧窗内容可实际滚动，恢复1920×1080后布局恢复。SDK固定360dp侧窗可能比缩小后的主窗宽，属于官方窗口约束，不强行压缩侧窗控件。

实际播放使用20秒1920×1080 H.264、双AAC音轨和三份自有字幕样例。默认同名字幕自动加载；下拉可改选长名字幕，省略标题可见；“选择其它字幕”在同一侧窗进入视频目录，再进入子文件夹并选择srt，回到字幕页。最终TextureView真实帧显示所选子文件夹字幕，原同名字幕也取得实际像素证据；未把引用帧当作播放器输出。音轨下拉从Original切换到Alternate，音频偏移按钮后实际快照100ms且界面+0.1s。倍速1.25、质量省电/高质量均通过实际类型化控制，最终重建使用高质量。

I05根因为运行时直接改mpv hwdec后视频链可丢失：音频位置继续但width/height为0、current-vo与hwdec-current为空，不能按设置项值宣称硬解成功。责任在Host媒体会话；现由同一owner线程停止旧producer，在原Surface重新创建相同backend，并携带当前快照和新模式，不切framework、不伪造视频指标。最终AUTO→SOFTWARE→HARDWARE及恢复另一字幕后SOFTWARE→HARDWARE均恢复1920×1080；真实指标分别为FFMPEG_SOFTWARE/hwdec=no和MEDIACODEC/hwdec=mediacodec，currentVo=gpu、错误0。显式软件选择不再被日志误记为自动回退。

最终Surface故障注入一次，保留暂停9秒、1.25倍、高质量、硬解、100ms偏移、备用音轨和三份字幕，恢复后真实纹理帧仍显示所选外部字幕。像素与状态分别核对；具体generation及显隐检查见同节收尾结果。日志不记录视频或字幕正文、完整私有路径；自有媒体只用于本轮tmp及设备私有测试目录。

证据边界：Spatial UI拆分RenderNode/材质，主窗PixelCopy及侧窗View树不包含完整空间合成；TextureView.getBitmap证明实际视频及字幕，不证明最终光学观感。旧媒体整窗alpha/参考帧组合断言在新承载中未通过（原native根View画布不含完整Spatial内容，字幕也使无字幕参考帧相关度变化），不能借本轮contentPass授予完整媒体像素Gate。SDK长名tooltip已接入，普通ADB hover未取得可确认的完整浮窗像素，实体鼠标悬停、侧窗空间位置、半透明最终观感、实听/同步、完整媒体矩阵与佩戴长稳仍需头显验证；Android Release不在本轮范围。P6-020与应用审核保持开放，G0～G6不因本轮专项改写。

收尾：最终Surface generation1→2、destroyedCount0→1，9秒暂停位置及上述设置保持，硬解GPU输出恢复、错误0。播放中静置后底栏隐藏；暂停态连续两次画面点击分别显示/隐藏，底栏采样alpha依次128→0，避免采样耗时跨过4秒自动隐藏造成误判。精确关闭自建播放器后存活root为空，已删除本轮设备私有样例目录及调试回执/PNG，用户视频、字幕、Linux home与应用资料保持；本轮不提交、不push。

## 播放器固定深色浮窗与初始控制栏

2026-10-16按用户进一步要求，Debug客户端1.0.41将等高侧窗改为固定360×400dp浮窗，统一深色配色，并在未选片时常驻底栏。APK SHA-256为`8b87209fa6ae523242d674fc86d8c93aaca35dac4e21fcf0eec4037b5ba93c71`；同签名覆盖安装保留rootfs、Linux home和应用资料，client selection仅提高客户端版本，包版本、签名供给与应用审核不变。

当日重新读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[Subwindow](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_subwindow.md)、[SpatialPopup](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_spatialpopup.md)、[主题](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_主题.md)。语料仍声明OS6.1，项目BOM6.0.0、目标设备OS6.2.0；同版AAR确认Subwindow强制360dp宽且主窗等高，无法满足此次固定高度要求。改用官方SpatialPopup的自定义PopupPositionProvider及固定尺寸，PopupProperties禁止屏幕裁剪，允许部分覆盖主窗口并超出右边缘；未使用文档中较新而6.0.0签名不存在的disableMaterialBackground参数，也未复制SDK内部窗口实现。官方API只证明声明，下面的尺寸与布局值来自目标真机。

面板始终位于物理右侧：右边缘比主窗口右边缘外凸24dp，下沿距离实测底栏上沿12dp，宽高固定360×400dp；默认主窗下顶部留44dp。定位消费底栏实际高度，错误提示使底栏变高时同步避让。缩小主窗不会压缩面板，为保持底栏露出，固定面板可向主窗口上方延伸；这是固定高度与底栏可用同时满足时的布局选择，不将面板裁在缩小后的主窗内。文件与更多在打开期间共用一个浮窗，初始选片和播放使用同一定位器，不是两个位置不同的弹窗。

底栏只保留上方20dp圆角，下方为直角；此设置仅改变产品底栏，不改变PICO系统外框圆角。底栏沿用半透明深色，浮窗、列表按钮、分段控件与下拉使用同一深色色系和白色内容。I06来自Spatial UI的LocalContentColor仍继承黑色，而只改ColorScheme不足以覆盖Text默认色；现在显式提供白色LocalContentColor，最终截图确认标题、路径、标签及启用选项均可读，禁用选项保留弱化颜色。未选视频时也绘制完整底栏，播放/拖动禁用，点击画面或静置均不隐藏；打开浮窗时底栏保持显示。

主机检查为spatial-window-host69项、app102项，共171项，模块边界及Debug构建通过；新增几何检查覆盖尺寸变化后的固定外凸、底栏避让及物理右侧不随文字方向翻转。此前媒体协议和解码复验保持，本轮没有修改媒体引擎或重跑完整矩阵。

真机预算为一个自有播放器加其浮窗，完整媒体/性能矩阵0次；发现I06后仅针对最终版本复验主题、布局和正常播放。初始页面实际PixelCopy显示底栏，画面点击后静置5秒仍在；中心选择按钮打开720×800浮窗。默认主窗1968×1128时浮窗布局坐标为(1296,88)，右缘2016，相对主窗外凸48px；下沿888，底栏上沿912，相隔24px。文件切换更多后rootId不变，白字深色页面及下拉菜单均取得实际View树像素。

最终APK同窗正常入口选择1920×1080 H.264视频并暂停9秒，1.25倍切换生效；实际指标为MEDIACODEC、hwdec=mediacodec、currentVo=gpu、错误0。播放页面浮窗仍为720×800及(1296,88)，与初始选片一致。缩小为640×360内容、含frame688×408后，浮窗仍为720×800，位置变为(16,−632)，右缘736，仍外凸48px；面板下沿168，底栏上沿192，仍相隔24px。恢复1920×1080后回到默认位置。以上实测density为2，24dp对应48px；没有按窗口百分比缩放面板或间距。

尺寸、布局参数、Android像素和TextureView视频分别取证，不扩大为PICO最终光学合成。固定面板超出缩小主窗的部分虽有未裁剪布局及完整800px高View树截图，最终空间位置、近场/射线触达、世界空间整体缩放、悬停及光学观感仍待头显确认；此前完整媒体像素Gate未通过的边界不因本轮布局专项改变。Android Release不在本轮范围，P6-020与应用审核保持开放。

收尾已查看最终TextureView真实视频帧，内容正常；精确关闭自建播放器后root列表为空，设备自有样例目录及本轮抓图回执已删除，rootfs与用户媒体未清理。171项本轮单元检查、模块边界、TODO结构与差异空白检查通过；本轮保持未提交、不push。

## 播放器底栏继承主窗口小圆角裁切

2026-10-16用户指出1.0.41底栏取消自身下方圆角后，直角仍覆盖了主窗口的小圆角透明区。旧版实际PixelCopy在左下(24,1103)及右下(1943,1103)均为alpha128，证实不是仅有措辞差异。问题属于Host控件绘制边界，未发现媒体解码、PRoot或Guest合成器修改依据。

Debug1.0.42将底栏放入按共同edgePx/cornerPx构建的内容viewport，先保留透明frame，再以主窗口的小圆角裁切整个底栏。底栏自身仍只定义上方20dp圆角，下方轮廓由共同内容8dp圆角裁切得到，不额外设计一组底栏下角，也不以直角填满透明frame。浮窗仍在独立SpatialPopup，不受底栏viewport裁切。内边距按内容边界与底栏间距共同计算，避免非默认frame宽度时底栏越界；浮窗避让消费相同实际底部距离。复用当日[官方主题文档](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_主题.md)的clip组合方式，SDK仍为BOM6.0.0、设备OS6.2.0；没有新增窗口协议或改变视频GPU路径。

APK SHA-256为`1a1818d4c4f888dd39724a0d9e156932f63f9edc3eabd749d67dc7e583710993`，客户端选择1.0.42仅调整版本，Linux包与签名供给保持。spatial-window-host69项单元检查、模块边界及Debug构建通过；同签名覆盖安装保留rootfs、Linux home和用户资料。

真机原故障复验：初始页1968×1128的上述左右两点及相邻原溢出点全部恢复alpha0，弧线内底栏保留正常颜色；初始页背景与控件完整。正常入口选取本轮自有H.264文件，实际1920×1080、MEDIACODEC及gpu输出、错误0；9秒暂停态主窗1968×1128及缩小后688×408（内容640×360）左右下角安全区采样均透明，底栏内部仍可见，三枚图标及进度条完整。恢复默认尺寸后取得TextureView真实视频帧，没有以空白帧代替出图证据；未改原生视频裁切或重跑完整媒体矩阵。

本轮最大一个自有播放器及其选片浮窗。首个初始页取证窗口随后已退役，精确root查询为空，未向其他窗口投递输入；无新崩溃记录，仅另开一次窗口完成播放与缩小范围。此像素修复证明Android控件不再填充内容圆角外区域，不能扩大为头显最终光学验收；此前浮窗空间触达、悬停与完整媒体像素Gate的未证明项保持，Android Release不在本轮范围。

收尾：初始、播放默认尺寸和缩小状态各检查84个下角弧线外安全采样点，最大alpha均为0；弧线内底栏保留，未通过整体隐藏控件消除越界。自建窗口已关闭，设备自有测试视频及调试图像回执已清理，用户资料保留；TODO与差异检查通过，本轮未提交或push。

## Typora ARM64安装与试用核验

2026-10-17，PICO Swan B3110、Android 16/API36、PICO OS6.2.0，使用Debug客户端1.0.43及typora-20261017-r1本地testing供给。用户明确接受试用后付费；官方来源、许可及完整合集见[供给核对](../../AppCenterServer/docs/typora-validation.md)，本轮不购买、激活或重置试用，不安排Android Release，G0～G6原状态保持。

### 来源、部署与主机检查

官方ARM64 Deb为typora1.14.9-1，包SHA-256与官方仓库索引一致；415个原厂普通文件及软链接在重封装后逐项保持。服务器运行169项检查，7项跳过，其余通过；app-catalog82项、app102项及模块边界通过。功能检查所用Debug APK SHA-256为ee9b8514a22b76dc794b81e945bd2b58b367b7c9b7cf894e56ed1ac687df06b2；补齐图标出处后同版Debug APK SHA-256为f7bc1cc885340f884fe01fefba2d258e7a571a6a20911d156ec278cd85ff5019。两次均同签名覆盖安装，未卸载或清数据，原rootfs/overlay保持READY；最终版Typora注册表与前次功能配置字节一致，实际商店刷新及512×512图标解码通过，未重复图形启动。

统一供给包含377个签名包、20个完整合集和22个下载入口；共享入口包为1.0.43-1。目录及独立HTTPS文件服务均就绪；文件进程启动时校验保留批次，等待结束后再安装，未跳过验签或完整性检查。应用中心实际下载、签名事务Completed、版本/来源/图标检查通过；已安装主ELF SHA-256为69bea39dea90541a262433311dc449b255303347f0f734dd77dc4bab4ae04fd8，与官方一致。

### 正常入口与功能范围

只启动一次Typora实例，正常应用中心入口的Command:TimedOut表示启动命令仍存活，初次快照早于内容就绪。同一进程随后出现1000×875编辑器，中文菜单、文本及底栏可见；未重复启动或修改程序。保存对话框和许可窗口按顺序操作，最多同时两个窗口。

在自有空白文档中输入受控ASCII文本，通过原生保存对话框保存到Guest临时目录；实际4字节文件与输入一致，SHA-256为9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08。编辑器像素SHA-256为28a5e8d4c9c68fb9f12b285e77e7ccf104933001fc516d4791d83f9d9e355e1f；保存对话框实际1539×1186，文件名修改及保存按钮有效。此范围不包含中文IME、复杂Markdown、导出、文件重开及长稳审核。

底栏实际显示“未激活”，点击后出现640×473官方许可窗口，明确显示“激活Typora”“购买”“以后再说”“输入序列号”；许可窗口像素SHA-256为06349ff805606a7a1d2a8f7f81aacdb75eb0a30ea162ed191e3f61ea78fefb42。未输入凭据或许可证，点击“以后再说”返回。该版本可在未激活状态编辑保存，但不满足完全不显示激活提示的要求，不能推导永久免费或无限试用。

### 图形限制与审核

本次保持原生Wayland及既有ANGLE参数，仅按用户既有授权关闭应用内部沙箱，未追加关闭GPU或强制软件渲染参数。实际ANGLE初始化报告无法取得系统EGL显示，GPU进程退出；本窗口frame_presented为L0软件呈现。图形加速原因仍待定位，不能把L0当成L1、GPU Gate或兼容修复通过；未修改公共GPU、PRoot或窗口路径。

应用已安装并加入本地测试商店，validation保持unverified；管理员对该版本及配置的可用性确认、GPU路径、头显最终合成与完整功能审核仍开放。测试编辑器、保存和许可窗口均正常关闭，最终快照无Linux Surface；自有临时文档、输入脚本及重复解包已精确清理，应用配置与试用状态保留。

```bash
python3 scripts/appcenter_device_gate.py --mode install --selection AppCenterServer/apps/client-versions/1.0.43.json --app typora
python3 scripts/appcenter_device_gate.py --mode open --selection AppCenterServer/apps/client-versions/1.0.43.json --app typora
```

## QQ截图快捷键与后端诊断

2026-10-17，目标固件与前节相同，Debug1.0.43、QQ3.2.34-53644修订3、入口qq-wayland-unsandboxed-v4；沿用用户已接受的沙箱与图形参数，QQ原厂程序、启动配置与供给包保持；本轮Android共享截图实现见下节，不安排Android Release。用户修正观察：透明窗口可能是QQ退出后的残留，并未确认属于截图窗口。当前只能记录Ctrl+Alt+A未得到有效截图，以及曾见透明框；截图入口是否触发、QQ是否异常退出、透明框归属与退出因果关系均待确认。不能由透明框判定截图取像失败。

复用用户现有QQ窗口，直接PixelCopy已取得1200×800正常主面板；更多菜单没有截图入口，未打开聊天或发送内容。一次定向Wayland Ctrl+Alt+A投递未出现新Surface，这条路径绕过Android实体键盘处理，不能否定用户对实体快捷键的确认。早期对退役或未就绪Surface取得的全透明PNG不作为截图窗口空白证据；尚未取得透明框的对应Surface与像素，也未将其与截图入口关联。末次快照已无Linux窗口，未重新启动用户QQ，也未关闭或清理其窗口和资料。

本轮仅补查既有日志与当前窗口快照，没有新建窗口、重新启动QQ或投递输入。日志UTC07:06:54.497及07:07:07.152，两次normal_close_requested后，同一个QQ主窗口分别在约0.74秒内完成container_lost/recovered；恢复附近出现host-renderer的NoSurface错误。该错误指Android宿主输出Surface尚未挂接，不能解释成QQ截图后端返回了空图。UTC07:07:11.243记录force_process_signal TERM与强制关闭升级，约1.11秒后确认进程退出，07:07:12.584完成toplevel_closed，07:07:12.585宿主Activity销毁；当前Debug快照没有Linux窗口。关闭重建时间关系支持将透明框归属纳入排查，但未证明头显中见到的框对应哪一个窗口，也不能证明Ctrl+Alt+A造成退出。

另一QQ会话UTC07:01:46.480的guest_cmd_exit记录exitCode=0、signal为空，但treeExited=false，不能扩展为整个进程树正常退出，也不能仅因QQ窗口消失认定崩溃。上述两条退出路径均未关联到截图请求。下一轮应在QQ正常显示时仅执行一次实体Ctrl+Alt+A，保留窗口，比较输入前后进程、Wayland新建窗口及宿主重建记录；不能把定向Wayland注入代替实体快捷键链路验证。

官方包major.node的SHA-256为faaf321436fa0a33b11816d4282f7a8a82155e357888d7b4f3d052fb7eef6dbb，包含向org.gnome.Shell.Screenshot及org.kde.KWin发送桌面截图请求的命令。静态字符串只证明该版本包含这些后端，尚不能证明本次选择哪一分支。当前Wayland主线没有桌面截图portal、screencopy或image-copy-capture实现；存在公共取像能力缺口，但尚未取得本次QQ调用的服务名、错误返回及同一会话总线证据，问题保持待定位。

[GNOME官方接口](https://github.com/GNOME/gnome-shell/blob/main/data/dbus-interfaces/org.gnome.Shell.Screenshot.xml)将Screenshot定义为整屏PNG捕获；[XDG Screenshot官方接口](https://flatpak.github.io/xdg-desktop-portal/docs/doc-org.freedesktop.portal.Screenshot.html)定义交互请求及结果URI。不能把当前一个应用窗口冒充完整桌面，也不能仅按QQ窗口标题猜测父关系并嵌入截图浮窗。此轮未改PICO窗口策略，PICO中文在线资料访问失败，不由此新增空间叠加能力结论。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 待查：区分应用像素与整个空间取像范围 | 正常QQ的Surface可读取；整空间捕获未证明 |
| PRoot | 不改：暂不修改系统调用或权限反馈 | 尚无本次截图操作失败的调用证据 |
| Linux公共环境 | 待查：确认同一会话实际截图服务与错误 | QQ包内含GNOME及KDE截图请求 |
| 共享平台 | 待查：确定取像协议及窗口覆盖合同 | 退出残留及截图接口需要分别核对 |
| 应用自身 | 不改：不按标题归并窗口或补偿背景 | 未证明问题属于QQ自身实现 |

现有退出与窗口关闭证据已取得；截图触发若经下一次定时操作证实，再检查实际截图请求与失败返回，不重复完整功能矩阵。若证实目标协议在当前架构缺失，记录具体限制并停止原样重试，按共享截图能力范围安排实现。共享宿主截图已进入实现与复验，见下节；QQ原生截图的触发与兼容仍未确认，两者分别维护。QQ审核保持unverified，G0～G6状态不变，临时QQ像素副本已清理。

## 当前应用原窗框选截图与PNG剪贴板

2026-10-17，按用户既定Ctrl+Alt+A实现共享宿主截图；QQ原生截图服务的触发与兼容状态独立记录，不以宿主能力冒充QQ原生功能修复。固定依赖沿用Android API36 PixelCopy、ClipData与AndroidX FileProvider，及项目固定Smithay0.7.0数据选择接口，没有增加桌面、PRoot会话或新空间窗口。官方依据为[PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)及[复制粘贴](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)。

WindowScreenshot在当前Activity内容范围捕获真实Surface/Window，冻结后在原树内添加按内容圆角裁切的遮罩与选区；鼠标松开以原始帧裁切PNG，不包含遮罩或操作提示。Esc、右键、失焦、尺寸变化或销毁取消；进入前释放Guest已按下输入，选区期间消费输入，保护透明frame及窗口身份。Linux应用与内置播放器均接入，外部Android应用及整个PICO空间不在捕获范围。

PNG编码与文件写入离开主线程，上限16MiB、最多2000万源像素；私有cache最多保留最近8张，以仅覆盖screenshots目录的FileProvider URI提供Android图像剪贴板。Wayland使用image/png不可变offer快照，文本与图片按请求MIME发送，所有offer共享最多4个后台写入、每次5秒超时；取消或失败关闭本次FD，不阻塞合成器，不记录像素或剪贴板正文。原有外部URI不读取与64KiB文字桥约束保持。

主机验证：窗口模块74项、合成器宿主9项检查、模块边界和窗口契约通过；有界传输4项覆盖512KiB数据、停滞读端超时、旧offer快照、MIME拒绝及并发上限。JNI37个声明与导出匹配，Debug构建通过。最终APK SHA-256为24ca0759b29ef57b59cdf951a347b0f0e455cfbeaa26a5db530b7bd96e8f85eb，使用当前blender-20261017-r1供给、客户端1.0.44及匹配冻结overlay；同签名覆盖安装保留rootfs、Linux home与应用资料，无Android Release。

已取得QQ正常入口1200×800主面板的原窗遮罩与蓝色选区实际Window像素；没有额外截图顶层，QQ进程与同一窗口保持。选区生成350×250 PNG、2239字节，SHA-256为3362b454b83699164669aeba6d264fe403cd4a4c699c7b12471cbcbc6a735297；只选取无聊天正文的主面板右侧。该次通过Debug向Activity分发组合键与拖拽，验证产品处理路径，不能替代实体键盘与头显最终光学验收。最终版正常入口复验取得相同PNG；另一GTK应用经标准image/png原始选择读取350×250、2239字节，SHA-256及全部字节与宿主PNG一致。Android剪贴板元数据确认单个URI项、无内联文字，原文字桥不误读该图片；其6项URI/文字契约检查通过。Esc取消后可再次进入并完成框选，QQ同一主窗口与进程保持。实体键鼠、QQ聊天框实际粘贴及Android跨应用粘贴仍由对应体验确认，不补写通过。

GTK验证程序的高层request_image触发既有gly-loader保护边界，不能据此认定剪贴板没有PNG；未关闭其保护，改用标准image/png原始选择读取核验传输，解码器兼容属于P6-017范围。内置播放器经正常应用中心入口创建，首次空视频区取得600×300纯黑PNG；后续两次在窗口不可见及请求恢复后均报告宿主Surface不可用，未取得控件或视频实图，不将空区域当作完整播放器截图通过，播放器路径保持待验证。此处没有新增PICO接口或窗口策略，也不推断固件缺少截图能力。独立验证窗口串行操作、最多QQ与一个探针/播放器共存；GTK与播放器自有窗口、Guest临时脚本/结果及本地QQ完整像素已精确清理，QQ留作用户体验验证，私有图片剪贴板缓存按产品有界保留。QQ原生截图审核、G0～G6及Release状态保持。

收尾快照仅保留原QQ稳定窗口与进程，当前visibility=0、Surface无效且contentReady=false；一次正常显示请求保留同一身份，但未取得恢复后的实图，不据此判定QQ退出或截图功能失败，也不补写窗口恢复通过。有效截图与跨应用传输证据来自此前该最终Debug版的活动Surface，头显重新聚焦后的实体操作仍待体验确认。

## QQ关闭后的透明窗口诊断

2026-10-17，Debug1.0.44及QQ3.2.34-53644修订3，沿用现有入口与图形配置。用户明确报告关闭QQ后出现透明框；本轮仅复用现场只读取证，没有重启、再关闭QQ或安装APK，没有触碰另一会话的Blender安装恢复及包管理锁。

当前快照确认透明框属于本轮已有QQ主窗口：稳定WindowId与Wayland peer进程均未改变，进程comm仍为qq；宿主记录OPEN、Surface有效且contentReady=true，appId从QQ变为空。PixelCopy实际1200×800、PNG SHA-256为57f3cec2cbfd64a86ebecfbee5dbd85870cb5ef5baedf02927edd4c5f2c6472c，全部960000像素alpha为0。因此不是QQ进程已退出后遗留一张旧画面，也没有证据把它归为截图窗口。

UTC08:39:49.769/49.851有原窗口鼠标按钮事件，49.876元数据appId变空并完成最后一次呈现，之后仍保留同一窗口；此处无toplevel_closed、client_disconnected、normal_close_requested、container_lost或container_recovered事件。此前多次Surface销毁/再创建都保持同一generation=0，属于不同时间的宿主Surface可用性变化。本次不能归因为700ms容器恢复自动重开；直接可见故障是应用内容已不可见，空间窗口未撤下。

代码检查确认共享处理缺口：handlers.rs在Smithay更新实际buffer状态后，仅当has_buffer=true调用on_buffer_committed；false分支没有解除映射事件。已呈现且隐藏时还会在更新该事实前提前返回。ToplevelModel没有buffer移除入口，has_buffer只会置true；因此应用撤下内容后，模型和Host仍可能保持已映射、内容就绪及OPEN。renderer对空内容树清为透明，与现场像素一致。该缺口不依赖QQ名称、截图快捷键、GPU参数或PRoot权限。

项目固定[Smithay0.7.0官方源码](https://raw.githubusercontent.com/Smithay/smithay/v0.7.0/src/wayland/shell/xdg/mod.rs)明确：顶层附加NULL buffer是解除映射，解除映射后不应显示，重新映射需要初始configure流程。本次尚未记录QQ实际NULL attach/commit或当前renderer buffer快照，故“关闭到后台后解除映射”是与直接证据和缺口一致的主要机制判断，不能把用户是否设置关闭到托盘、NULL提交细节或QQ异常退出写成已证明事实。

PICO中国大陆中文及全球中文、中国大陆英文索引访问失败，全球英文索引成功，语料声明PICO OS6.1；目标设备仍为OS6.2.0、工程BOM6.0.0。英文窗口生命周期及开闭页面未取得可读正文，本轮只复用固定本地实现与真机事件，不新增PICO接口或权限能力结论。索引为https://developer.picoxr.com/llmstxt/document/spatial/en/llms.txt。

| 层级 | 建议 | 依据 |
|---|---|---|
| 宿主限制 | 不改：无须增加权限或终止QQ进程 | 当前普通UID已能读取全透明Surface |
| PRoot | 不改：保留现有进程与会话 | QQ进程存活，无退出或系统调用失败证据 |
| Linux公共环境 | 待查：仅核对应用实际隐藏提交 | 托盘配置与NULL提交尚未直接取证 |
| 共享平台 | 修复：补齐解除映射与空间呈现撤下 | 模型只记录buffer存在，不处理移除 |
| 应用自身 | 不改：不按QQ名称强退或特判隐藏 | 解除映射属于公共窗口协议语义 |

修复范围应为公共map/unmap状态与宿主呈现生命周期：协议确认解除映射时撤下空间呈现，保留仍存活的Guest角色和进程；再次映射正常重建呈现，旧回调不得触发错误恢复；保留真正取消关闭、未保存对话框及父子窗口行为。不能以透明像素、标题或等待时间猜测应用选择，也不能把所有关闭一律强退。P6-003因新增未覆盖场景重新开放，既有保存与取消验证保持；本轮按用户要求只分析，未修改产品运行代码、未构建或安装，问题未标已解决，QQ审核及G0～G6保持。原始PNG已在分析后精确删除，仅保留元信息与结论。

## 管理页底部反馈改为官方 Snackbar

2026-10-17，安装、启动和事务结果的底部提示从自定义 Row/圆角底改为官方 `SnackbarHost`/`LocalSnackbarHostState`：进度使用 leading `CircularProgressIndicator`，结果使用默认 Snackbar 玻璃底和系统动画，取消/检查/重试作为 trailing action。PICO Emulator 6.1 实际画面确认启动失败提示显示在管理窗口底部、无自定义深色条；安装进行中的进度 Snackbar 与真实取消操作仍需在下一轮实际安装中复核。`assembleDebug`、JVM、模块边界与 design-style 校验通过。

## 首次引导与首页最近使用（PICO Emulator 6.1）

2026-10-17，按用户要求实现首次引导和首页最近使用，验证环境仍为 PICO Emulator 6.1.0 bundle（x86_64、API 36），Debug APK 同签名安装；用户当前没有真机，本节只记录模拟器证据。首次启动关闭默认管理窗口，打开一个关闭材质背景、标题栏自动隐藏的非默认 WindowContainer `onboarding-ui` 作为文字层；不做 Stage、skybox、IBL 或压暗，文字和按钮直接叠在环境上，没有面板底色或标题栏。未接入手势、眼动或任何校准/权限。

引导为欢迎页、三段说明页和完成页。欢迎页点击“开始”之前不会启动 rootfs 安装；点击后才开始解压运行环境，并在底部以正文大小显示转圈和“正在准备运行环境”。转圈文字从上方下沉到底部，随后进入说明页；说明页分三页展示应用、文件互通和一次准备，每页点击“继续”前进；翻页时旧页向左滑出、新页从右侧滑入，底部准备状态保持不动。环境在引导途中完成时，底部只显示小号绿色对勾和“运行环境已就绪”，不播放音效；走完引导时环境已就绪，在完成页显示对勾、“一切就绪”和“开始使用”，此时播放一次 `SpatialSoundEffect.StateSuccess`；走完引导但环境未完成时，转圈从底部移到屏幕中央并放大，完成后在中央显示绿色圆圈对勾和音效。环境失败时显示重试。

完成“开始使用”后关闭 Stage 并重新打开 `launcher` 窗口进入管理页；设置页新增“引导”分段和“重新播放引导”按钮，只把引导标记写为未完成并重新打开 Stage，不删除应用、设置或 rootfs，用于重复预览；`files/onboarding-completed` 写入后，force-stop 再启动直接进入管理页，不再显示引导。首页只保留“最近应用”和“最近文件”两个区块，整页 LazyColumn 可滚动；应用为小胶囊（20dp 图标+名称，最多 8 个），文件行显示图标、文件名、目录和相对时间。最近应用只记录用户在应用中心或首页手动打开的成功启动，最多 8 条；最近文件只解析 Guest 的 `~/.local/share/recently-used.xbel`，限定 `/home/spatialdesktop` 与 `/mnt/shared`，过滤隐藏目录、日志/临时/配置文件，最多 8 条，不扫描文件系统、不监听变化。模拟器中写入一条 foot 最近应用和一条 Documents PDF 记录后，胶囊与文件行均正确显示；空数据时显示对应空状态。

`verify-design-style.sh` PASS、`:app:compileDebugKotlin`、`:app:testDebugUnitTest`、`checkModuleBoundaries` 通过；模拟器画面确认欢迎页、说明页、底部状态、完成页、最终对勾和首页；文字直接叠在模拟器房间上，无面板底色、无压暗、无 Stage。唤醒/推进通过 ADB TAB/DPAD_CENTER 完成，未注入空间射线。未验证：真机/头显上的实际叠加观感、系统成功音的实际音量、首页文件点击的 `xdg-open` 路径、真实应用启动后的最近应用落盘、英文界面、TabBar hover、关闭默认窗口后画面底部出现的小蓝图标（疑似系统最小化/最近窗口标识）以及 Release。完成页音效最初没有声音：原因不是模拟器静音，而是自定义 WindowContainer 没有注入 `LocalAudioEffectPlayer`，默认的 `InvalidSpatialAudioEffectPlayer` 只打印 “None SpatialAudioEffectPlayer provider”。改为在 WindowContainer 内注入 SDK 的 `SpatialAudioEffectPlayerImpl` 后，logcat 确认实际类为 `SpatialAudioEffectPlayerImpl`，不再走空实现；模拟器上仍无法确认实际可听音量。设置页“引导”分段与“重新播放引导”按钮已显示；模拟器空间输入无法直接点中按钮，重播通过将引导标记写回未完成后重启验证，按钮调用同一 reset。探针结论：Stage 默认面板的 Compose 内容不渲染；AttachmentPanel 的 ViewLink 带默认浅色面片，清除 ComposeView 背景无效；最终改用 `enableMaterialBackground=false`、`CaptionBarType.AutomaticHide` 的 WindowContainer，文字层无底色和标题栏。临时探针代码已移除，未进入最终 APK；截图与 seed 文件已清理，未提交。

## PICO Emulator 6.1 管理页窗口化导航

2026-10-17用户要求管理页按PICO窗口模型重构并根据实际画面迭代。六个模块由窗口外TabBar（默认仅图标，hover展开标签，supportContent；图标固定24dp、文字固定字号/行高）；六个官方分类由窗口外左侧无标题Augment（130dp，SideNavigation内容）常驻展示，左侧12dp/右侧6dp内边距，条目104dp并加spatialHoverEffect，标签默认可见；刷新按钮位于应用中心标题行搜索框右侧，使用等宽描边圆形箭头并在点击时旋转600ms；刷新按钮容器使用fillTertiary（与搜索框同级底色），安装等主按钮使用SpatialUI默认主色，设置SegmentControl选中项使用fillPrimary/labelPrimaryLight；详情返回为窗口上方左对齐的圆形IconButton Augment（透明容器，透出Augment玻璃），不再占用左上缩放角；应用中心搜索并入窗口标题行；底部Toolbar移除；应用卡片补充分类与版本并改为三列；“其他应用”分类标签缩短为“其他”。官方Subwindow宽度固定360dp且高度随主窗，无法满足“更窄、常驻、无标题”的要求，因此分类面板改用Augment。

验证环境为PICO Emulator 6.1.0 bundle（x86_64、API 36），Debug APK同签名安装。`adb exec-out screencap`仅得到空间背景，不含空间合成窗口；视觉核对使用宿主窗口PrintWindow捕获：应用中心确认左侧分类Augment（无标题）、标题行搜索与刷新、三列卡片；详情页确认左上返回Augment；设置页确认顶部SegmentControl与单列内容。TabBar仍使用supportContent的hover展开；模拟器内未能稳定取得展开过程画面，拉伸问题保留待真机复核。临时默认页/详情探针只用于对应截图，随后恢复首页默认。

`verify-design-style.sh`（app源码，传入5个app自有颜色）无错误；`:app:assembleDebug`、`:app:testDebugUnitTest`与`checkModuleBoundaries`通过。TabBar悬停展开动画、头显射线/近场交互、英文界面、列表/横向溢出与Release均未验证，不能由模拟器画面扩大为真机或头显验收。

截图与浏览器依赖沙箱只保留在项目忽略的`tmp/`，未提交。

## VS Code Remote SSH扩展签名校验失败

2026-10-27，用户报告打开SSH入口时自动安装扩展失败。设备为PICO Swan、Android16/API36，固件增量20261022070807、rootfs20260815、Debug APK、code1.140.0-7；设备日志为UTC2026-10-26、当地2026-10-27。保留原窗口、rootfs、home与用户设置，没有构建或换装APK，Android Release不在本轮范围。

原sharedprocess.log显示Remote SSH0.128.0、SSH配置编辑0.87.0和Remote Explorer0.5.0均取得Manifest并进入安装，随后签名校验返回`UnknownError`、`Internal Code: 137`、`Executed: true`，持续约44～185ms；renderer报告`SignatureVerificationInternal`。故障发生在扩展签名校验阶段，未进入SSH连接或远端Server安装。

在既有单PRoot会话经Debug RuntimeProbeService执行原厂校验器，帮助命令也返回137，stderr明确为`GC heap initialization failed with error 0x8007000E`与`Failed to create CoreCLR`。仅为该进程设置`DOTNET_GCHeapHardLimit=10000000`后，帮助命令进入正常参数处理并返回3；随后对上述三个缓存扩展及各自原签名逐项执行verify，全部返回0。对独立副本修改一个字节后，原厂verify返回30并拒绝该副本。该因果对照确认校验器.NET GC初始化配置触发本次失败；未追踪失败mmap，不能认定物理内存耗尽或进程被系统杀死。

微软[同码问题记录](https://github.com/microsoft/vscode/issues/249427)确认此错误可来自GC初始化失败；[GC配置文档](https://learn.microsoft.com/en-us/dotnet/core/runtime-config/garbage-collector#heap-hard-limit)说明该变量按十六进制解释，为进程初始化时生效的GC堆及簿记提交上限，本次值为256MiB。宿主权限和PRoot没有修改，公共Guest环境没有设置全局.NET限制；目前证据支持先对该校验工具作局部运行配置适配，无需修改签名判定或伪造/proc信息。正式供给尚未加入此适配，不能把本次安装恢复推导为普通GUI安装和后续更新已经修复。

本次通过原厂CLI安装Remote SSH，变量只存在于该CLI及其子进程，不写入shell配置、用户设置、全局启动器或产品默认值。安装命令退出0，cli.log逐项记录三个扩展的`Success`、`Internal Code: 0`、`Executed: true`及`Extension installed successfully`，扩展注册清单和安装目录均存在且版本正确。未关闭扩展签名验证；CLI依照[固定版本安装路径](https://github.com/microsoft/vscode/blob/07f806f999227108933c2e30515b26eecc1fda74/src/vs/code/node/cliProcessMain.ts)调用原扩展管理服务。

复现类别为当前Debug的正常SSH入口安装；以下为Guest命令类别，原厂校验工具位于`/usr/share/code/resources/app/node_modules.asar.unpacked/@vscode/vsce-sign/bin/vsce-sign`。校验对照只操作自有临时目录及既有公开扩展缓存，CLI使用当前用户的Code配置与扩展目录。

```bash
/usr/share/code/resources/app/node_modules.asar.unpacked/@vscode/vsce-sign/bin/vsce-sign --help
env DOTNET_GCHeapHardLimit=10000000 /usr/share/code/resources/app/node_modules.asar.unpacked/@vscode/vsce-sign/bin/vsce-sign verify --package <扩展包> --signaturearchive <原签名归档>
env DOTNET_GCHeapHardLimit=10000000 /usr/bin/code --user-data-dir=/home/spatialdesktop/.config/Code --install-extension ms-vscode-remote.remote-ssh@0.128.0
```

诊断结束后删除自有临时副本、探针输出与下载的诊断归档，保留已安装扩展。实际远端SSH连接和扩展激活未验证；若运行中的窗口尚未识别扩展，先保存工作再重启VS Code。原故障的当前扩展安装已恢复，普通GUI安装/更新的正式适配仍开放，应用审核与其它Gate不变。

本机构建前置检查执行`./scripts/build-linux.sh --skip-bootstrap`，配置及早期检查通过后因缺少全局Zig停止；`pico-cli knowledge list`和`graphify --version`均为command not found。迁移未通过，保留MIGRATION.md及引用；本轮未清理已有构建缓存或开展客户端代码修改。

## 内置播放器的Linux文件关联

2026-10-27用户报告Thunar“打开方式”无法发现内置播放器，并要求覆盖Linux home及头显共享存储。根因是播放器仅注册在APK应用中心，Guest既无标准desktop/MIME入口，也无真实Host启动桥；原播放器的Activity、浏览器和引擎还只接受Linux home。现已补齐通用XDG注册及独立Guest→Host文件启动协议，`P6.3-028-I08`标已解决；应用整体审核、其它媒体格式/控制、头显体验与Release范围保持开放。

客户端rootfs-manager在安装READY前及已有会话启动前，由HostApplications供给`/usr/local/share/spatialstudio/host-apps/applications/spatialstudio-player.desktop`及同源mimeinfo.cache。该独立XDG数据目录加入统一Guest的XDG_DATA_DIRS，保留系统目录和标准用户覆盖；不写mimeapps.list、不覆盖pacman应用缓存，不修改Thunar。声明MP4/M4V/MKV/WebM/MOV五类MIME，Exec使用真实`spatial-host-open com.zkwz.spatialstudio.player %f`；helper是guest-init静态ELF的独立argv[0]模式，普通UID1000运行，不依赖额外解释器或伪造Linux安装包。正常desktop-file-utils重建本目录缓存后即使没有托管注释，后续会话仍可按声明重新生成；缓存属于可重建产物，desktop和启动器仍拒绝链接重定向或未知同名文件。

独立[Host启动协议v1](../../protocol/host-open/v1.md)使用私有0600 Unix socket，Host校验实际Android peer UID、8KiB帧、UTF-8、版本和读取总预算，拒绝意外FD；只激活APK注册的播放器，不接受任意命令或Intent。CLI通过独立argv及本地file URI接收文件，真实canonicalize后发请求；Host只翻译已知home/Android/共享存储绑定，再经MediaSourceAccess验证根、格式与实际可读权限。Activity、两种引擎、选片/字幕浏览与恢复共用同一来源策略，扩展为Linux home及Android系统已挂载共享存储；不复制视频、不提升权限或静默换引擎。accepted只表示窗口请求被接收，实际播放另取证。依据为[Desktop Entry的Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)、[MIME关联规范](https://specifications.freedesktop.org/mime-apps/latest/associations.html)、[StorageVolume目录API](https://developer.android.com/reference/android/os/storage/StorageVolume#getDirectory())及[Android所有文件访问边界](https://developer.android.com/training/data-storage/manage-all-files)。

主机350项JVM（rootfs62、runtime87、media16、window-host79、app106）、19项Rust、18项guest-init真实进程生命周期测试，模块边界及Debug构建通过。覆盖注册/缓存一致性、正常缓存重建、用户默认文件保留、目录重定向和未知启动器拒绝、home/共享路径与字幕浏览、越界/重定向home拒绝、帧长度/UTF-8/版本及包含中文、空格和shell特殊字符的路径。新rootfs由实际安装状态机假提取器覆盖，本轮未清数据重装真机rootfs。

目标PICO OS6.2.0、Android16/API36、rootfs20260815；客户端清单1.0.46，最终Debug APK SHA-256为`d55bb588b7c8e5a3e5aa7c8d4dfc3e30d60dc67740f76682a0e92f2c20bc9146`。本轮冻结独立APK并匹配设备原Debug签名后同签覆盖安装，未卸载、dataReset=false；rootfs状态（含安装时间）、home/rootfs目录inode及原用户mimeapps.list摘要保持。最终文件为忽略目录`tmp/host-player-association/final-debug.apk`，不依赖共享构建输出路径后续变化。

普通Guest UID1000的GIO查询确认五类MIME均列出播放器；Thunar实际右键菜单显示“用SpatialStudio播放器打开”。测试使用独立XDG配置/数据/缓存目录，不改变用户默认打开方式。已准备的30秒1920×1080 H.264测试片SHA-256为badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6，按既有测试集入口补充上传，在home及共享Movies下各建一份自有夹具，文件名含中文、空格、`$`、`;`及字面`%f`。首版home及最终版共享存储均由Thunar菜单实际启动原Host播放器，进入PLAYING、LIBMPV_ANDROID且无初始化回退；独立mediaId证明共享来源未误开home副本。实际TextureView帧与同时间参考帧比对均通过，home相关系数0.999885，共享0.999899，不把窗口存在或IPC回执当作播放通过。媒体来源逻辑在缓存兼容修订中未改变；其它容器/codec的实际播放及最终头显光学合成未在本轮扩张验证。

最终Debug另在UID1000执行五项无窗口IPC反例：未知版本、未知应用、授权根外文件、超长帧和意外FD均被拒绝。正常MIME缓存再生成兼容由单测覆盖；本轮没有为此再重复开视频窗口。完整媒体/性能矩阵0次，初版与最终版各一个Thunar测试窗口，home与共享各一个实际播放窗口，最大同时两个自有窗口；共享首次输入前Surface不可用且随后ADB通道中断，该次未激活播放器，不记为产品文件打开失败。Windows ADB服务请求一度超时，入口补有界恢复且使用配置端口；恢复后设备列表曾为空，经用户重新建立USB连接/授权后继续，不把该过程归为播放器崩溃。

收尾精确关闭自有播放器和Thunar，清除自有home/共享Movies夹具、Thunar测试配置、设备探针及PNG；run-as域删除共享目录被拒绝，改由普通Guest的实际应用运行路径完成清理，没有更改权限。原用户视频、Linux home、rootfs、默认关联及标准测试集源保留。脱敏证据位于`tmp/host-player-association/`的prepare-result、home/shared-playback、negative-result、cleanup-result和菜单/真实帧图片；过期APK副本与临时脚本清理，最终APK独立保留。本轮没有Android Release构建或运行，不提交、不push。


## 初始环境默认软件与旧环境补装

2026-10-27，用户要求环境准备后默认具备Thunar、Firefox、imv、Mousepad以及原生播放器。播放器已具备上一节的标准desktop/MIME和实际Host桥；其余四款由客户端1.0.46声明精确包版本，使用原有适配与签名包，不添加按窗口标题或应用现象判断的兼容规则。

APK另带去重的222包/446成员离线仓库，保持原rootfs及guest-base冻结基线。首次准备先完成基础树，再以包写租约执行真实pacman最低版本检查、完整签名Syu及GPU供给，最后检查desktop并刷新目录。已有READY环境补缺不重新提取rootfs，完成记录按desktop保存；较新版本、个人资料和主动卸载选择保留，未来默认名单增加应用也不重新安装已主动卸载项。首次欢迎页仍须点击开始，不能据rootfs READY提前显示整体成功。

主机262项相关JVM、45项供给/配方检查及模块边界通过，最终Debug已构建；空APK基线254包的四软件组合计划为219包，全部位于固定快照，证明离线依赖闭包，不代表ARM实际提交或图形运行。资产核对逐一验证446个成员，固定快照与供给说明见[默认软件供给](../../AppCenterServer/docs/initial-apps-validation.md)。pacman依赖/脚本语义依据[官方手册](https://man.archlinux.org/man/pacman.8.en)，标准desktop/MIME仍按[默认应用规范](https://specifications.freedesktop.org/mime-apps/latest/default.html)处理，不覆盖既有用户关联。

既有环境已通过真实签名事务补齐imv及Mousepad，并保留Tabby、rootfs/home和个人MIME配置；具体文件入口复验见下节。首次准备链另用独立Debug私有目录从空白安装验证，最终结果见[全新初始化](#全新初始化的默认程序验证)，没有清除原应用数据或要求用户关闭Tabby。本轮未安排Android Release。


## Firefox文件关联入口绕过启动环境

2026-10-27，用户报告当前Firefox“Tab crash reporter”窗口，怀疑点击JPG触发，同时图片/视频默认打开方式落到Firefox。本轮先处理此问题；没有重启SpatialStudio或PRoot，没有换装APK、清除Firefox profile、崩溃记录或会话恢复资料，也未关闭用户Tabby。

当前失败窗口确为Firefox157.0.1-4；其主进程环境没有APK精选入口已声明的五项MOZ_DISABLE_*配置，原厂`firefox.desktop`的主入口和三个Action均直接执行`/usr/lib/firefox/firefox`。同段日志反复出现`syscall=99 data=0 SIGSYS-blocked=0`；这是已定位的宿主继承过滤冲突重新暴露于未带既有配置的文件启动路径，不是本轮取得的新minidump栈，也不将所有Firefox崩溃归为此因。原先的配置只在应用中心execOverride生效；Thunar/GIO遵循标准desktop，绕过了该入口。

改为从同一版本清单的结构化启动环境生成标准desktop覆盖：绑定真实包名/精确版本和原始desktop，保留本地化字段、MIME和文件占位符，主入口及全部Action统一带声明环境，D-Bus激活不能绕过配置。目录复用现有APK管理的XDG数据路径；不改pacman包载荷或用户desktop，不向整个Linux会话导出Firefox配置。安装前、会话准备和包事务后更新；包卸载或版本不匹配时只撤销自身覆盖。依据[Desktop Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)及[Firefox157沙箱入口](https://raw.githubusercontent.com/mozilla-firefox/firefox/FIREFOX_157_0_RELEASE/security/sandbox/linux/Sandbox.cpp)，沿用用户已接受的Firefox内部沙箱范围，不新增共享内存或宿主权限降级。

原用户mimeapps.list仅明确配置网页、部分协议，没有图片/视频项；imv和Mousepad尚未安装。Firefox原厂desktop声明JPEG/PNG/WebP、WebM/Ogg等多类媒体能力，缺省时桌面系统会选择已安装的候选，并非用户配置中把所有媒体显式写为Firefox。MP4不在该Firefox文件的声明中，因此不能由“全都”推断所有具体MIME都已实测选到Firefox。新增清单级defaultHandlers，从目标desktop实际MimeType推导图片→imv、受支持视频→内置播放器、文本→Mousepad、目录→Thunar、网页→Firefox；系统`/etc/xdg/mimeapps.list`仅补缺，用户及系统已有明确选择优先，不按扩展名冒充解码能力。当前播放器仍声明MP4/M4V/MKV/WebM/MOV，其他容器没有扩大支持结论。标准优先级见[MIME默认应用规范](https://specifications.freedesktop.org/mime-apps/latest/default.html)。

已通过现有Debug StoreController执行imv5.0.1-4及Mousepad0.7.0-1的真实签名安装，随后以本轮生产JVM模块、同一APK生成策略和设备实际包元数据生成并补充标准配置。补配中曾把缺失文件读取的错误输出误作原配置，导致GIO忽略格式错误文件；已仅移除该次引入的错误行，校验配置格式并复验，同时加入拒绝畸形系统配置的回归。仅以`xdg-mime`输出判断会漏掉此问题：两者对错误和配置位置的行为不同，最终以GIO和真实Thunar操作共同取证。

正常关闭原崩溃窗口后，标准GIO desktop入口创建的新Firefox主进程实际带齐五项既有配置，4032×2268测试JPEG加载完成，Surface截图显示完整雪山图，不再是崩溃页。首次误用尚未上传的测试路径只显示找不到文件页，按测试集指南补传后在同一窗口刷新并取得实图，没有清profile。随后在Thunar选中该JPG并激活，默认启动imv并显示同一图，未打开Firefox；调试按键回执延迟曾造成同次激活额外创建图片窗，已按本轮精确窗口与测试文件清理，没有据此重复应用矩阵。

视频同一Thunar窗口的菜单显示“用SpatialStudio播放器打开”，激活后对应30秒1080p60样片真实完成播放，记录为LIBMPV_ANDROID、MEDIACODEC、ANDROID_OPENGL_SURFACE，1746次Surface更新、playingMs30190、errors0、droppedFrames0；播放器窗口随后已关闭，未为截图重复创建，未新增该轮视频像素或完整媒体Gate结论。最终GIO与xdg-mime的JPEG/PNG、MP4/WebM默认一致，文本为Mousepad、目录为Thunar，用户Firefox网页默认保留。

源码与安装代码已同步，当前环境通过真实包事务与生产模块生成的配置生效，用户MIME配置SHA保持；本节记录热补配置和原故障操作，未替换正在使用的正常APK。此前宿主缺少bison的构建阻塞已在后续授权安装中解除，完整Debug构建、最终空白安装及正常文件入口结果见[全新初始化验证](#全新初始化的默认程序验证)。测试窗、临时查询脚本和视频链接已清理，官方JPG素材保留。没有Android Release验证。

## 全新初始化的默认程序验证

2026-10-27，用户要求确认首次准备即可获得正确软件和默认文件入口。目标为PICO Swan、Android16/API36、PICO OS6.2.0、Arch Linux ARM20260815、客户端清单1.0.46，使用Debug及本地testing供给；本轮没有Android Release。已按授权补齐宿主bison/autotools/flex及Python venv，将用户级Meson更新至1.11.0，完整Debug原生产物与APK构建成功，相关342项JVM和模块边界通过。

为保留用户正在使用的Tabby及原rootfs/home，使用Debug专用applicationId后缀`.initialization`建立独立Android UID、私有目录和窗口；每个安装仍为单PRoot、单Smithay。该验证入口只允许ABSENT/IDLE触发正式RootfsInstallWorkflow的request/confirm，不预放软件包数据库、完成标记、HOME配置或包装脚本；安装失败保留现场，不自动重装。该方法依据[Android构建变体说明](https://developer.android.com/build/build-variants)，验证包不进入Release，清理入口拒绝普通应用、无本轮所有权或已清理记录。

普通无参数Debug构建现在读取`AppCenterServer/apps/defaults.json`，共同锁定当前客户端清单和guest-base摘要，避免沿用历史公开下载批次1.0.42而遗漏新初始化策略。最终普通APK SHA-256为`42e7ae95770f42d2c2f028de7e42786bab69f2b40ff4121bd73460de8e5d8bfd`，独立验证APK为`f77b3d1b8f881bf2734475426e0390e43e1ca4007ad7b63c07ca1b2fa0e5db96`；两者574个assets/native条目逐项摘要完全一致。该记录绑定已冻结产物，不以共享构建输出后来发生的变化替代证据。

首次空白实验暴露了旧环境热补无法发现的问题：包安装和MIME查询虽然成功，但Thunar与Mousepad所依赖的公共启动脚本尚未准备。已把既有ensureProvisionedWithLease公共环境准备纳入初始软件完成标记之前；已有完成环境也先校验该公共准备。修复复用共享GTK/D-Bus/Wayland供给，不添加按应用现象判断的新规则。修正后卸载自有验证安装，从新的ABSENT/IDLE再次走完整流程；最终产物因共享PRoot更新补一轮同样检查，未重复无关GPU或完整应用矩阵。

最终空白环境依次经过INSTALLING、PREPARING、REFRESHING并达到SUCCEEDED；签名离线仓库真实完成完整pacman事务，随后GPU、公共启动脚本、desktop覆盖和MIME准备完成。没有手动补包、复制旧HOME或在查询前修正默认项。Thunar4.20.10-1、Firefox157.0.1-4、imv5.0.1-4、Mousepad0.7.0-1均可执行，foot1.28.0-2、初始软件/GPU完成标记和34条Fontconfig规则亦存在。

| 类型 | xdg-mime与普通Guest GIO实际默认 |
|---|---|
| JPEG、PNG、WebP | imv.desktop |
| MP4、M4V、MKV、WebM、MOV | spatialstudio-player.desktop |
| text/plain | org.xfce.mousepad.desktop |
| inode/directory | thunar.desktop |
| HTML、HTTP、HTTPS | firefox.desktop |

以上13项两套查询全部一致；仅设置目标desktop真实声明的MIME，HOME及系统已有明确选择仍优先。通过初始化并不把所有文件扩展名、codec或应用整体审核自动标为通过。

实际文件用标准测试集上传入口提供，逐项通过`/usr/bin/gio open <测试路径>`打开，测试未指定目标应用argv或单独注入启动环境。按文件夹、JPEG、UTF-8文本、本地HTML和MP4串行开窗，取得实际Surface图像：Thunar显示文件列表，imv显示4032×2268雪山图，Mousepad显示中英文文本，Firefox显示测试网页且主进程带齐五项既有启动配置，未出现崩溃页；内置播放器进入PLAYING，暂停后实际Texture帧与同时间参考内容核对通过，亮度相关系数0.999955。每项完成后关闭自有窗口，不以出窗、IPC回执或MIME查询替代图像和播放证据。共享存储路径沿用前节已核实桥接，本轮冷初始化实际视频来自Linux home。

真实完整事务包含冻结官方基线的kernel/firmware依赖，mkinitcpio的post-transaction钩子在Android普通应用UID下报告/sys访问受限；没有屏蔽钩子、替换程序或伪造成功。包事务返回及桌面应用检查通过不代表PRoot可以控制宿主内核或执行裸机启动；[ALPM钩子手册](https://man.archlinux.org/man/alpm-hooks.5.en)说明事务钩子的执行语义。本轮结论限于已测桌面环境准备和默认入口，不新增裸机、systemd、硬件权限或完整GPU/媒体Gate结论。

复现先构建专用Debug，再从不存在该验证包的设备执行以下入口；prepare只负责真实空白准备，之后逐项检查上表默认和实际内容。测试素材仍使用既有上传流程，不增加归档方式。

```bash
bash SpatialStudio/gradlew -p SpatialStudio -PinitializationGate=true :app:assembleDebug --console=plain
python3 scripts/initialization_gate.py prepare --apk SpatialStudio/app/build/outputs/apk/debug/app-debug.apk
python3 scripts/initialization_gate.py state
./scripts/push-test-case-linux.sh device images/checker-gradient.png --package com.zkwz.spatialstudio.initialization
python3 scripts/initialization_gate.py cleanup
```

最终仅卸载本轮自有验证包，原应用、Tabby窗口、rootfs/home目录身份和用户mimeapps.list摘要均保留；正常应用没有被本轮替换或重启。新普通Debug已构建并冻结，初始化结论来自其同资产独立安装；当前用户环境的既有补包/文件关联修复保持。凭据没有写入代码、日志或配置。初始化、默认查询、实际图像及清理证据留在被忽略的本轮目录；宿主检查另有47项供给/配方、17项验证隔离/上传安全检查通过，应用管理员审核、头显光学体验及Android Release不在本轮范围。

## 全部列表加入内置终端并安装新Debug

2026-10-28，按用户最新要求，“全部”同时包含官方可下载应用与平台内置播放器、终端；终端排在列表末尾，仍归开发且保留首页入口。此前按单独标记排除终端的条件已移除，使用已有BUILTIN来源统一纳入，顺序由当前客户端1.0.46的recommendationOrder配置；未收录的本地程序仍只归其他应用，终端没有新增下载、卸载或应用数据清理能力。

相关280项JVM、35项配方检查、模块边界与Debug构建通过。使用包含当前启动恢复修复及默认环境准备的源码构建并冻结APK，SHA-256为`240bc7e11b2b7cef03bc5adb76febc27c6ac56a85f9fc2589d575b73b98e5586`；目标仍为PICO Swan、Android16/API36、PICO OS6.2.0、rootfs20260815及本地testing来源。本轮同签覆盖安装dataReset=false，设备base.apk摘要与冻结产物一致，没有卸载应用或重新提取rootfs。

实际CatalogStore刷新后，供给和内置全部共24项，末项为spatialdesktop-terminal.desktop；该项实际为BUILTIN、DEVELOPMENT、OPEN、launchable=true、installed=true，且不进入其他应用。通过应用中心相同StoreController.open路径启动一个新终端，真实窗口contentReady且Surface图像显示正常Shell提示符；长驻命令回执为Command:TimedOut，不把回执本身当作成功或失败，实际画面与窗口状态独立确认。随后精确关闭本轮测试窗口，未运行完整GPU/窗口矩阵或新增应用功能审核。管理页PixelCopy确认首页终端入口仍在；应用中心的外置PICO导航及列表末项头显目视体验不由本次目录状态检查代替。

覆盖安装前后rootfs/home目录inode及用户mimeapps.list摘要相同，个人资料保留。覆盖后的生产自动准备达到SUCCEEDED、rootfs READY；13项GIO/xdg默认关联再次全部通过，Firefox/imv/Mousepad/Thunar/foot实际程序、初始软件与GPU标记及34条Fontconfig规则均存在，未手工补配置。本轮没有Android Release、公开供给上传或Git提交。

## DeepSeek Harness商店圆角图标

2026-10-28，用户报告商店图标为直角。原APK素材来自固定官方源码的`apps/desktop/resources/icon.png`，白色底板本身无圆角；现改用同一commit的[官方Windows圆角版](https://raw.githubusercontent.com/deepseek-ai/deepseek-harness/2fbf4359b82fb94c03dcce0b831660d87f12ea5c/apps/desktop/resources/icon-windows.png)。原1024×1024透明PNG随APK原样保留，商店drawable以Lanczos等比例缩放至512×512；原始SHA-256为`12064ff340e65872715cb18e56cfa9d3afe294fed98c81807d39e230a030d972`，输出为`f6f48f1e28a1bc0fde00fc04a861115c0492d6204be11c8666cc17b3bf2d955e`，来源及许可同步到sources.json和NOTICES.md。仅改APK商店素材，不变更已锁定的Linux应用包及签名供给。

主机执行`:app:assembleDebug :app:testDebugUnitTest checkModuleBoundaries`通过，112项app JVM测试无失败；最终APK实际打包的drawable为512×512，四角透明、白色底板圆角像素检查通过。按默认1.0.50客户端清单构建，Android包versionName仍为1.0，Debug APK SHA-256为`a269129601548bba56b0068f59d8b87706c1a49cc433fcbadba92b7c2b7c1833`。使用`./scripts/install-linux.sh --configuration Debug`同签覆盖安装到PICO OS6.2.0，设备APK摘要与本地相同；未卸载、未清数据，rootfs及Linux home目录inode前后一致。

验证预算为一次既有管理窗口检查、零Linux窗口、零完整矩阵。Debug目录检查成功，DeepSeek商店条目存在；当前为未安装下载项，现有icon_audit只绘制已安装项，因此未把该调用算作DeepSeek图标实际绘制通过。管理页PixelCopy成功但停在首页，窗口外PICO导航不在截图及现有调试入口可达范围，已请用户切到应用中心；DeepSeek卡片实际像素及头显圆角观感待验证。应用审核、命令隔离限制及G0～G6状态保持，Android Release不在本轮范围。设备端本轮请求JSON和捕获PNG已精确删除。

## 首页最近文件的默认打开路径

2026-10-28，用户报告首页点击最近图片和视频均启动Firefox，且窗口为标签崩溃状态。目标为PICO Swan、Android16/API36、PICO OS6.2.0、默认客户端清单1.0.50，沿用单PRoot/Smithay。实际软件为glib2 2.88.3-1、xdg-utils1.2.1-2、file5.48-1，诊断及交付均使用Debug，没有Android Release。

真机按MIME查询的默认关联正确：JPEG/PNG→imv、MP4/WebM及Matroska别名→内置播放器、文本→Mousepad、目录→Thunar；GIO和xdg-mime一致。首页使用xdg-open，当前无完整桌面环境，进入generic分支；其xdg-mime文件类型查询调用file，后者对实际可读的近期JPEG/MKV输出非MIME的no read permission文字且退出0，因此无法选中默认desktop，随后按浏览器候选直接启动Firefox。当前Firefox主进程确实没有五项已声明MOZ_DISABLE_*环境；该路径绕开既有desktop覆盖，重新暴露已知运行域限制。本轮没有取得新minidump栈，不把所有Firefox崩溃归为同一原因。

权限最小对照没有读取或记录文件正文：Guest uid1000的实际open成功，os.access与GIO均确认可读，包含home内600权限及共享存储文件；不能将file输出当作真实UID缺少文件权限。file自身启用沙箱时失败，单次独立`file -S --brief --dereference --mime-type`对照返回image/jpeg。依据[file5.48源码](https://raw.githubusercontent.com/file/file/FILE5_48/src/file.c)，该选项影响其沙箱路径；本轮只定位到此组合，不声称已区分Landlock、seccomp和PRoot的具体调用边界，未修改file、PRoot、权限或产品保护。此对照仅诊断一次，达到因果阈值即停止，没有把-S写入产品默认值。

修复位于首页共享打开入口StoreController.openGuestPath，改用独立argv执行`/usr/bin/gio open -- <guestPath>`，沿用原有GUI准备、启动反馈与准入。GIO是已有glib依赖，使用标准MIME/desktop机制，未新增依赖、完整桌面或后台服务；它遵循用户默认选择和已有desktop环境，不按文件扩展名指定程序，也不以浏览器回退冒充成功。依据为[GIO默认应用API](https://docs.gtk.org/gio/type_func.AppInfo.launch_default_for_uri.html)、[GIO命令行实现](https://github.com/GNOME/glib/blob/main/gio/gio-tool-open.c)和[Desktop Exec规范](https://specifications.freedesktop.org/desktop-entry/latest/exec-variables.html)。没有修改个人默认关联、Firefox profile或签名软件包；第三方自行调用原xdg-open的file沙箱限制仍未修复，不扩大为整个Linux环境的兼容通过。

`:app:assembleDebug :app:testDebugUnitTest checkModuleBoundaries`通过，使用`./scripts/install-linux.sh --configuration Debug`同签覆盖安装，未卸载或清数据。已验证设备包SHA-256为`53384ec9c0fd47a530f8dfaa3d5cffcb2389918ac37330da35468c208ad56af8`，设备实际DEX包含修复入口，DeepSeek圆角商店素材保持。共享构建输出随后发生变化，不作为本轮已验证制品；设备实际包另保留在忽略目录的verified-debug.apk。rootfs及Linux home目录inode保持，用户主MIME配置SHA-256仍为`7e8c8513728bde16a5f9bd0010844c55f6ec356cabf9c45454fe880e39e397c7`。

验证预算为图片和视频各一次首页实际点击，串行执行、同时最多一个测试内容窗口，完整矩阵0次。先对既有管理页PixelCopy确定坐标，点击最近文件中的公开雪山JPEG，实际创建imv窗口，1600×900 Surface截图显示完整图片，随后通过正常关闭入口结束；再点击首页原有共享存储MKV，实际进入内置播放器PLAYING，2560×1440 HEVC、LIBMPV_ANDROID/MEDIACODEC/ANDROID_OPENGL_SURFACE，播放40206ms、964次Surface更新、errors0、droppedFrames0。未创建Firefox窗口，实播结束后媒体根与Linux窗口均为空。

视频帧抓取第一次在播放中被既有入口以requires_paused_valid_surface拒绝；按要求暂停前窗口已结束，未重复打开视频，因此本轮不声称取得独立视频像素截图，也不推导完整媒体、性能或头显Gate通过。播放状态、持续Surface更新和原首页选择行为与图片实图分别记录。自有Guest诊断脚本、结果、设备端PixelCopy文件和包含用户文件名的首页临时截图均已精确清理，未写入最近文件、默认程序或用户视频；脱敏诊断及公开图片证据留在忽略目录tmp/recent-file-defaults。P6.1-027其余引导与头显范围、各应用审核及G0～G6状态保持。

## 播放器文件选择器的路径栏与根目录导航

2026-10-28，用户要求文件选择路径可编辑、长路径前省略、右侧主目录按钮，并允许从主目录向上直到根目录。原MediaBrowser把单个来源的授权根同时用作导航根，UI据此禁用上级按钮；初始无源窗口因此困在Linux home。现新增MediaFileBrowser分离导航命名空间与实际来源授权，`/`列出home、mnt、sdcard和storage等来源入口及祖先，主目录为`/home/spatialdesktop`；兼容`~`、相对路径、`/mnt/shared`、`/sdcard`、`/storage/self/primary`和Android已挂载共享存储路径。目录读取仍逐层有界、拒绝符号链接，未开放rootfs系统树或其它Host私有目录。

路径栏使用标准BasicTextField，单行、关闭自动纠正，点击可编辑完整值，回车或字段右侧前往箭头提交；非编辑态使用StartEllipsis，保留末尾，文本宽度受权重约束，不挤走最右侧主目录图标按钮。主目录按钮清除未提交草稿并返回home，上级按钮仅在`/`禁用；不存在或不属于可用来源的路径显示无法打开此文件夹，旧列表及选择回调清空，可直接返回主目录。选片弹层允许焦点供标准输入连接使用；目录名及输入正文不进入日志。文件和字幕选择最终统一走MediaSourceAccess.resolve，不再被上一次来源的browser锁住，解码器和来源权限策略保持。

资料核对使用[Android Compose输入文档](https://developer.android.com/develop/ui/compose/text/user-input)及[InputConnection接口](https://developer.android.com/reference/android/view/inputmethod/InputConnection)，当前Compose1.10.4、PICO SDK6.1.9。宿主未提供PICO专项skill，官方中文llms索引及TextField页本次访问失败；复用已验证SpatialPopup/按钮和标准Compose输入，不据文档推导PICO系统软键盘或头显最终合成通过。Debug补充media_ui_path_input，只允许ADB shell对精确播放器WindowId/rootId中已聚焦、IME_ACTION_GO的真实编辑器执行有界InputConnection替换，可调用实际编辑动作或留给可见前往按钮；不直接修改产品目录状态、跳过来源校验或输出输入正文。最初全局键盘注入受到其它当前编辑目标干扰，不能算作路径输入通过；最终以窗口绑定的真实连接和实际按钮共同取证。

主机19项media-bridge、87项window-host单测、app单测、模块边界及Debug构建通过；新增3项导航回归覆盖home到根、共享存储别名与跨来源选择、相对路径、无效位置、隐藏项、字幕及符号链接拒绝。使用同签Debug覆盖部署，不卸载或清数据。完整检查包SHA-256为`67c3b0bee1151dbb3c0b320728975bf11a597f48c9771946abe14f67f12c5d95`；设备随后被更新为`e238b6fc8986b6e4845b2b469bc9f6702b2a9a0d6a38a2b7820a040dc095cd35`，APKAnalyzer核对导航、来源校验、播放器内容、控件及Activity五类反编译代码逐字节相同，并在该实际安装包补做路径输入、根目录和主目录界面检查。两个包及脱敏对照留在忽略目录tmp/player-file-picker，不把共享构建输出后来变化作为已测包。收尾时另一部署再次换包为`9d4ecdbe1e336c6c2324ede0ad541bc9692f220fc86a27c2470bee3f801a82d7`，本轮没有反复覆盖该包或重复验收；以上设备成绩严格绑定已列明版本，最新并行部署包不自动继承。

最终同一播放器内确认：home的上级按钮可进入`/home`，再进入`/`后禁用；主目录按钮从根和错误路径返回home；输入`/mnt/shared`实际列出共享目录，输入`/sdcard/Movies/<自有夹具>`后，既有可见前往按钮和编辑动作均可跳转；长路径截图显示前省略且完整保留末尾path-tail-visible-20261028。错误路径只显示无法打开此文件夹，不复用旧文件列表。720×800选片浮窗与1968×1128主窗使用既有同一定位器，未新增内容窗口或Surface路径。

跨来源选片从初始home窗口出发，在共享目录列表实际点击sample.mp4，进入LIBMPV_ANDROID的PLAYING并显示1920×1080元数据。样片复用既有测试集的30秒Big Buck Bunny，SHA-256为`badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`；暂停后TextureView实际帧为正确片头，参考相关系数0.999976、RGB MAE0.881，referencePass=true。帧探针整体结果仍为error：整窗内部采样alpha为0，contentInteriorOpaque/contentPass=false；独立主窗PixelCopy未含视频区域内容，具体采样/合成原因未定位，新增I10独立保留，不把解码帧匹配或选片成功扩张为完整媒体、窗口透明度或头显Gate通过。

开发修订及设备后续更新共使用四个串行自有播放器窗口，最大同时一个，最终完整检查在单窗内完成，未运行完整矩阵或追加开闭压力循环。公开样片与字幕仅复制到本轮唯一home/共享Movies夹具，结束后由同一普通Guest路径精确删除，两处清理均确认成功；原测试集、个人媒体、默认关联、rootfs/home和输入偏好保留。自有播放器关闭，设备端请求JSON、PNG、诊断脚本及夹具已清理；原始设备序列号、私有路径和输入正文未进入永久记录。P6.3-028-I09标已解决，应用审核、完整媒体与头显体验保持开放，Android Release不在本轮范围，G0～G6状态不变。

## PDF阅读器与Zotero接入

2026-10-28，PICO Swan、PICO OS6.2.0、Android16/API36，Debug客户端清单1.0.51与本地HTTPS供给pdf-readers-20261028-r1。四款经应用中心真实下载、签名安装和精确版本/512×512图标审计；固定来源、许可、完整依赖与服务核验见[供给记录](../../AppCenterServer/docs/pdf-readers-validation.md)。审核均保持unverified，管理员尚未确认，不勾选逐款应用TODO。

| 应用与包版本 | 本轮实际通过 | 剩余范围 |
|---|---|---|
| Evince 1:48.4-1 | 正常入口及文件选择、嵌入与无嵌入中文、搜索定位第二页、翻页、缩放、文本批注另存与正常关闭 | 双文档关闭旧窗后的输入现象待定位，管理员确认开放 |
| Okular 26.08.1-1 | 正常入口及Qt文件对话框、中英文三页PDF、搜索跳页、缩放、读取Evince保存的批注与正常关闭 | 自身新增批注保存及管理员确认未验 |
| Papers 50.3-1 | 正常入口出窗，标准文件参数入口显示中英文三页PDF、缩略图、文本搜索及缩放，阅读窗口正常关闭 | 文件选择器路径输入/关闭待定位，自身批注保存及管理员确认未验 |
| Zotero 10.0.6-1 | 正常入口资料库、实际文件对话框导入PDF、内置阅读器中英文、搜索跳页、翻页、缩放、创建批注及附件/批注数据库落盘 | 备注完整文字保存因换包中断；账号、同步、采集、引用及管理员确认未验 |

测试预算按应用串行，基本操作各一轮；Evince字体样本对照和Papers文件入口对照短时各有两个自有窗口，随后精确清理，没有完整GPU/窗口矩阵或压力循环。已有其它终端窗口未操作。操作使用正常应用中心打开、标准desktop文件参数入口，以及当前Debug已有的定向键鼠、PixelCopy、正常关闭/精确强退探针。不会把出窗、签名安装或渲染器名称推导成GPU、性能或头显体验通过，G0～G6状态不变，Android Release不在本轮范围。

Debug总构建、模块边界及21.0秒基础smoke通过，同签覆盖部署未卸载或清数据；本轮部署APK SHA-256为8aff55422c16d27ad7b071450c6398e4597ef1e65ecaa97a39fd97014f1e12df，设备摘要一致，home/rootfs目录身份及当时原始测试PDF摘要保持。Evince与Okular结果绑定该包。Papers测试期间宿主重建且设备APK变为107d3bbe6030c3f325531b24bd62acb681917e8c01cb0f70fcfb4ddb1879ac90，应用目录、供给配置和PRoot载荷与当前构建对应字节一致；其后Papers文件入口与Zotero阅读绑定该后续包。Zotero备注输入期间宿主再次重建，设备APK为c7348cb916440faa3f225f838ff03c33f4275ed0726afbb32a6ad2bdd604d9d5，未覆盖后续部署或把被中断步骤记为通过；最新包不自动继承前两包完整动态成绩。

阅读素材位于[test-cases/pdf](../../test-cases/pdf/README.md)，包含嵌入Noto CJK子集的三页Cairo PDF及无嵌入STSong-Light/UniGB-UCS2-H样本，搜索标记为READER-AUDIT-1～3。初次手工样本的Type0 DescendantFonts和CID FontDescriptor误指向其它对象，独立渲染亦错误；修正为实际对象12和11后，原无嵌入样本在Evince正常显示中文，未修改产品字体、沙箱或渲染器。错误临时副本已删除，正确正式样本按测试集入口上传。

Evince单窗创建PDF-AUDIT文本批注，通过真实另存对话框保存，落盘3092字节、SHA-256为5ea03736649c85d998d62f8e00729f266d8c088bece80489345425880365c90c；Annots、Text类型与UTF-16标记均存在，Okular可读取该批注。双文档对照关闭旧窗后，剩余进程/Surface仍有效而画面未响应输入，同时出现GTK未realize事件警告；根因未定，后续新建单窗全部操作通过不覆盖该现象，保留P6.3-012-I02。

Papers文件选择器中定向路径输入只保留部分字符，取消及正常关闭未及时移除该对话窗口；在后续包上仍有此现象，不能单归因于第一次换包。标准`gio launch /usr/share/applications/org.gnome.Papers.desktop <PDF>`可实际阅读同一文档；对话窗口最终通过既有精确强退入口清理，阅读窗口正常关闭。日志有无会话D-Bus警告，但没有足够证据建立根因；没有新增关闭保护或替代渲染配置。一次临时可见性固定请求因宿主重建返回target_unavailable，已明确撤销，不作为因果结论，保留P6.3-040-I01。

Zotero保留官方ARM64程序和原始启动脚本，没有新增沙箱关闭选项；实际导入公开自建PDF并在第三页创建文本便笺。换包后通过同一Guest的只读SQLite查询确认精确测试附件1条、对应批注1条，完整PDF-AUDIT备注标记未保存，故只确认批注对象落盘。未复制资料库或记录文件正文，未登录账号及安装浏览器扩展；保留明确命名的自建PDF示例条目供后续体验，不清除整个profile。只读核验脚本/结果、设备端抓图及临时可见性配置均精确清理，脱敏结果与公开素材画面留在项目忽略目录。

收尾在后续安装包重新读取四款实际pacman版本，并从产品目录审计结果确认全部为OFFICE/DOWNLOAD、installed=true、OPEN，四份APK图标均为512×512且非占位。完整audit命令的全供给已安装断言未过，原因是设备没有安装所有既有应用，不作为本轮四款失败；四款定向断言单独通过。当前只剩其它工作创建的终端窗口，自有阅读器窗口均已结束；本地目录和文件服务ready。

## Zotero网页登录的Cloudflare验证失败

2026-10-28，用户报告Zotero10.0.6-1登录调用Firefox后，zotero.org登录页的Cloudflare验证长时间等待并失败；只保留域名与路径，不保存用户提供的会话参数。该范围此前没有登录通过证据，资料库与PDF阅读成绩不代表账号可用。

当前Debug APK摘要为c7348cb916440faa3f225f838ff03c33f4275ed0726afbb32a6ad2bdd604d9d5，设备保留Zotero及文件管理器窗口，没有现存Firefox顶层窗口。先核对固定官方程序中的登录实现、Firefox配置及普通Guest网络；完整矩阵0次，必要时一次公开无会话登录页观察，最大一个自建浏览器窗口，不操作人机挑战、不提交账号。原因未定前不修改保护、用户代理、默认浏览器或用户profile。

固定10.0.6官方程序的preferences_account.js明确调用startLoginSession，使用系统默认浏览器打开服务器给出的loginURL，并通过订阅和轮询取得结果；轮询等待上限10分钟，旧会话不适合反复重用。[Zotero新版官方说明](https://www.zotero.org/blog/zotero-9/)亦说明改为浏览器登录。当前跳出Firefox本身符合上游流程，不作为启动错误。

用户补充关闭头显代理后Firefox仍认证失败；同一普通Guest只读检查中，www.zotero.org/login与challenges.cloudflare.com主域均成功解析、TLS验证并返回HTTP200，耗时约1.23和0.71秒。该检查没有执行挑战JavaScript，不能证明挑战子请求、浏览器指纹、服务端判定或最终登录通过。现存Firefox主进程及内容进程具备五项既定入口环境，近期有界日志计数没有发现沙箱失败、Firefox崩溃、DNS、连接重置或TLS错误，不能据此排除没有输出到该日志的浏览器网络异常。

只检查Firefox少量明确的隐私/网络配置项与扩展元数据，没有记录完整profile、浏览历史、Cookie、口令、账号或登录URL。发现五个内置扩展与一个New Tab扩展，没有确证拦截扩展为根因；没有清除用户数据、修改默认浏览器或增加保护关闭项。[Cloudflare官方排障](https://developers.cloudflare.com/cloudflare-challenges/troubleshooting/challenge-solve-issues/)将网络、配置、扩展与误判列为可能原因，不支持只凭PRoot或一次超时判因。

按单窗预算通过已有标准desktop入口打开Chromium的公开无会话登录页，留给用户手动对照人机验证，未自动操作挑战、提交账号或复用先前会话。Firefox与Zotero原窗口保留，诊断脚本和Guest结果已清理；错误码及另一浏览器对照结果待用户反馈，根因和修复状态保持待定位，PDF阅读成绩不覆盖网页登录范围。

### 认证现场采集与关闭后的运行中提示

2026-10-28用户要求在认证中记录日志，随后报告关闭Firefox、从Zotero再次发起时出现already running but is not responding。采集仅保留UTC、脱敏错误枚举、进程计数和窗口状态，不保存浏览器协议日志、Cookie、登录会话或页面正文。当前轮APK为a7691ee4abf6abc94c42a34c36b1ba77550a1806e10dade06100ce1d95e9525b，与上一轮不同，不能混用包版本动态成绩。

13:23:42 UTC首次采样见Firefox PID965、Zotero PID714，窗口可见且Surface有效；13:23:57 Firefox元数据尚存在但进程stat已不可读；13:24:11后相关窗口全部移除。随后同Guest未发现Firefox/Zotero进程，已有.parentlock通过真实fcntl(F_GETLK)检查为未占用，无锁属主PID。该文件存在本身不代表锁冲突，未删除锁、未强退未知进程或清除profile；既往输出中的通用NS_ERROR_FAILURE没有充分时序和调用栈，不能判为本次Cloudflare根因。准备一次正常入口启动复验，不操作人机挑战。

13:26:56 UTC，一次标准Firefox desktop入口打开无会话公开登录页，产生PID4950、94线程且可见/内容就绪的窗口；下一次采样窗口已移除，是否由用户手动关闭待确认，未标为崩溃或修复通过。旧窗结构化事件有正常container_close_request和container_closed，不能据此解释新窗口。后续采样时没有活跃浏览器窗口；持续记录设10分钟硬上限，不追加开窗或改动用户配置。尚未取得Cloudflare明确错误码或浏览器网络请求级证据，普通应用日志不能替代该层诊断。

### 精确报错对应的Turnstile错误族

2026-10-29，用户确认当前Zotero网页登录仍失败，完整提示为“Security check failed. Please try refreshing or using a different browser.”。上一轮有界采集已于2026-10-28 13:33:38 UTC完成600秒、40次状态采样，只取得一条通用NS_ERROR_FAILURE，没有Cloudflare数字错误码；采集结束不代表认证恢复。

直接核对当前公开登录页引用的[官方captcha回调脚本](https://www.zotero.org/static/js/captcha-callbacks.1777573333.js)，3831字节，SHA-256为4d952af95953240f4ee0ded528e1cb9c1418a685efa5aed41f5e7ebdd4a065f0。turnstileErrorMessage按Math.floor(Number(code)/1000)分类，该完整文案只对应300和600两族；验证脚本未加载、超时和浏览器不支持均使用其它提示。结合用户文案，可将当前现象缩小到Turnstile挑战执行/校验失败，仍不能从通用文案得出具体数字码、服务端判定原因或确认PRoot/Firefox为根因。

[Cloudflare错误码说明](https://developers.cloudflare.com/turnstile/troubleshooting/client-side-errors/error-codes/)与[错误回调](https://developers.cloudflare.com/turnstile/troubleshooting/client-side-errors/)支持该分类。当前Zotero错误回调没有消费返回真值，按官方契约浏览器控制台应进一步输出原始警告码；未取得同回合控制台数字码，不把普通logcat、基础HTTP200或脚本源码检查当作原故障通过。

当前ADB检查失败，无法继续读取头显上Firefox的控制台或执行新的动态对照。已询问同头显同网络下Chromium的实际结果：另一浏览器通过才继续收敛Firefox特有路径，两者均失败则继续核对共同网络/设备及站点判定；这些是待执行的诊断分支，尚未形成结果。保持用户profile、默认浏览器与既有保护配置，不采用伪装用户代理、屏蔽验证或伪造成功作为修复，应用审核及登录状态仍未通过。


### Cloudflare具体错误码与独立资料目录对照

2026-10-29继续分析认证，当前设备Debug APK SHA-256为`f251fcdd8b889344d13227badda60e38d470db5ed58e892dcc65b9cf119f224a`，实际PRoot剥离后摘要仍为`86fc5d1f2523657fde2316ffdd374c135badaec396871d9a2647a8ced0f2334b`，前述会话复用/真实netlink修复保持。用户原Firefox25182和Zotero24331窗口不关闭；新建自有诊断窗口串行，完整矩阵0次，不提交账户、不操作挑战、不修改默认浏览器或用户profile。

首轮独立Firefox资料目录只开启`devtools.console.stdout.content`，公开Zotero登录页观察90秒没有数字码，仅取得WebGL日志计数；正常关闭、退出0、临时目录清理通过。此日志入口只覆盖console API，不能据此宣布挑战成功或排除未打印的页面异常。随后查固定Firefox157.0.1源码，在独立诊断进程启用`MOZ_LOG=PageMessages:5`捕获nsConsoleService页面异常，stdout/stderr只经内存白名单过滤，未落原始日志、URL、Cookie、token、账户或输入正文，也未启用WebDriver/远程自动化。

Cloudflare官方[兼容性检查页](https://debug.challenges.cloudflare.com/)在同一设备与网络中约63.9秒回调错误`300010`，临时资料目录同样失败；实际页面显示Privacy Tool Interference Detected及Graphics Information Appears Fake。直接核对官方检查页的detectWebGLSpoofing源码，其可疑字符串列表包含Mesa，该函数片段SHA-256为`663d2803501d80adebd35a0b28c54a62d9d3e5ff775bed7be9688525cef3a70b`。这是检查页对图形字符串的启发式判断，不能单独证明本环境伪装了GPU，或认定该字符串就是生产挑战拒绝的完整原因；不修改身份、伪造GPU信息或屏蔽校验。

同一普通Firefox实例先读取本地公开能力探针，再通过原Firefox profile远程转交公开Zotero登录页：navigator.webdriver=false，安全上下文、Wasm验证/真实导出执行、SubtleCrypto摘要和重复Canvas读取均通过；WebGL1/2均能创建、getError=0。实际WebGL公开信息为vendor Mesa、renderer Adreno (TM) 650, or similar，不能把这个Gecko公开值当作物理GPU型号或据此改写既有A840证据。固定源码SanitizeRenderer.cpp会将600及以上Adreno归并为650，webgl.sanitize-unmasked-renderer默认true；这是Gecko原有信息归并，未在本轮关闭，也未以图形字符串替换作为认证修复。随后Zotero原站页面异常在约17.4秒明确报告`600010`，原网址转交返回0，正常关闭退出0，未触发强退或遗留自有子进程。基础浏览器能力存在，缺少JS/Wasm/WebGL或用户旧资料目录损坏均不能作为已证根因；同机Chromium153.0.8010.36-7以原包装器、独立XDG配置及仅输出日志的参数对照，未启用自动化或改变保护；本地能力页能执行，但WebGL1/2未建成。随后公开登录页长期处于加载，同时出现系统gcr-prompter密钥环窗口；已请求用户自行完成设置或解锁，不输入或记录密码、不改password-store、不把取消保护作为修复。该对照暂不能判断Cloudflare通过与否，已按预算正常关闭临时Chromium，退出0、无强退，临时profile与自有子进程清理通过；用户原Firefox/Zotero窗口保持。密钥环仍需用户在正常使用时完成，未把无回复当作同意或已完成。

Android当前默认网络精确解析为WIFI、未标VPN，非全量dumpsys中任意VPN字样推断；全局HTTP代理两项未配置，设备时钟相对开发机约快17.3秒（往返约0.29秒）；未修改网络或时间，尚不能由此排除独立VPN或站点出口策略。官方[错误码说明](https://developers.cloudflare.com/turnstile/troubleshooting/client-side-errors/error-codes/)将300/600列为通用挑战失败，不能从末尾数字自行推断封禁理由；官方[排障说明](https://developers.cloudflare.com/cloudflare-challenges/troubleshooting/challenge-solve-issues/)亦明确PAT401及特定测试子域DNS失败可能正常。本轮未将这些现象单独判为根因，验证码保护与原问题状态保持。

头显自带浏览器com.picoxr.browser在同一网络打开官方检查页，用户反馈检查通过；已有WebLayer调试接口的只读检查取得navigator.webdriver=false、Turnstile隐藏响应非空，但检查页仍有Turnstile Failed Despite Passing All Checks的失败卡片，不能据单项状态写成全部诊断成功。读取只返回布尔值及固定提示，不读取凭据内容、不启用自动化或修改页面；新建ADB forward在finally精确移除。Android VR页面未暴露uiautomator树，未抓取整个头显画面或其它应用内容。

随后在同一原生浏览器打开不带会话的Zotero公开登录页，只读DOM显示登录表单存在、Turnstile响应为空、按钮disabled=true、captcha-feedback为Security check failed对应文案；不读取表单值。原生浏览器亦未完成原站验证，因此此前仅据检查页把范围收窄到Linux浏览器的判断已修正；当前仍需区分共同网络/站点判定与两种浏览器环境的影响，不能宣布Firefox专有根因或提供已验证的原生浏览器登录替代方案。用户明确暂不处理密钥环，不继续该项配置。

原生浏览器先确认表单无输入后，采集一次父页刷新75.2秒：Zotero主文档和9项静态资源、Turnstile api.js及已覆盖挑战资源均返回200，原站仍有安全失败反馈、响应为空、按钮禁用。再补齐相关iframe的只读Network/Runtime观察85.5秒，取得原生浏览器的300010、3个子框架及25条脱敏事件；可见响应均200，5项ERR_ABORTED伴随挑战框架替换，未以此单独认定网络根因；没有获得完整worker内部验证流的覆盖，不能将部分200写成所有挑战网络正常。只记录来源类别、状态/错误枚举、缓存标志和Ray ID，不记录完整URL、请求/响应正文、headers、Cookie或凭据。所有ADB forward按本次端口精确清理；只读调试也可能影响挑战时序，因此后续网络对照要求在调试连接断开后由用户手动刷新，不把诊断配置的失败扩大为所有普通使用场景。

官方检查服务api/check本轮服务器时间相对开发机约快17.0秒，头显相对开发机约快17.3秒，二者基本对齐；没有修改时钟。CloudflareRayID已保存在忽略目录的脱敏结果中，可供用户后续向站点支持提供，但Agent未主动发送反馈或消息。用户按手机热点、VPN/代理保持关闭及自带浏览器手动刷新Zotero公开登录页完成对照，随后明确更正为热点下最终成功，只是页面加载和验证都等待很久；先前“热点下仍失败”不作为最终结果。该结果来自用户头显目视，未记录精确时长；说明当前环境能够完成挑战，网络出口或连接质量可能参与，但没有原网等长等待、切回复验及完整验证流证据，不能宣布原网络被封或所有延迟均由网络导致。已暂停进一步认证开窗，按用户随后报告优先检查Ctrl状态异常。

Zotero10.0.6-1固定程序preferences_account.js的客户端会话等待上限为10分钟，旧等待须先取消再发起新的登录会话；热点下浏览器验证通过不自动等于原Firefox入口、账号关联或同步已通过。浏览器与Zotero间通过服务端订阅/轮询完成关联，账号输入及最终确认仍由用户完成，不调整该上限或记录会话链接。本轮没有产品代码改动、换装APK、清用户资料或新增保护降级，Android Release不在范围。收尾最初两窗的稳定ID已不在，但同一Firefox/Zotero应用有新PID与窗口；Agent没有对用户两窗发出关闭或重启指令，变化原因未核对，不以此推断数据清理。



### 重复登录的浏览器复用路径

2026-10-29用户明确优先解决首次登录能打开Firefox、再次登录提示already running but is not responding，Cloudflare验证暂缓。当前尚未取得该重复操作的进程、配置锁与D-Bus同回合对照，不能把早先进程退出后的空闲锁推导为本次没有活跃持锁者。

固定Firefox源码的toolkit/components/remote/nsRemoteService.cpp在GTK/DBus构建中选用nsDBusRemoteClient，后者在G_BUS_TYPE_SESSION上调用已有profile实例的OpenURL；初次启动可独立完成，后续远程请求失败才可能继续走真实profile锁冲突。既有[2026-10-13真机记录](#firefox关闭内部沙箱配置与视频解码验证)已经观察到辅助命令未接入同一D-Bus会话时出现相同锁定对话框。这证明一种可复现机制，不自动证明当前用户触发属于同一原因。

故障版本的公共GuestAppLauncher没有为普通GUI/终端提供会话DBUS_SESSION_BUS_ADDRESS，Thunar、Mousepad、GIMP的旧wrapper各自使用dbus-run-session；Zotero和Firefox入口保留原程序。缺少总线或继承不同私有总线因此按下节真实远程服务与profile锁对照核验；当前产品已由同一Guest会话管理共享总线，GTK wrapper不另建私有总线，不给每次Firefox创建独立profile、删锁或强退仍在使用的实例。最终产品普通网址复用及切换默认浏览器的范围见[调用方旧修复审计](#调用方旧修复审计与切换默认浏览器回归)，原登录按钮与Cloudflare成绩仍独立维护。

当前项目ADB入口的配置目标与本地回环目标均未连通Windows ADB服务器，已执行原入口有界恢复并询问用户实际确认连接的入口。设备证据恢复前不把上述代码核对标为已解决，也不据此实施未经设备对照的全局启动行为变更。

### 普通网址复现与同总线对照

2026-10-29项目ADB恢复后，目标Debug APK为858ac174aa2390a09dface33fd4e3a441bc147b80ae1ef75e445726376839163，测试在原PRoot与实际Firefox profile进行。初始无Firefox进程，fcntl配置锁未占用，旧兼容锁链接指向已退出PID；没有删锁。正常应用中心打开Zotero后，其进程20233没有DBUS_SESSION_BUS_ADDRESS。

使用同一标准GIO/desktop HTTP入口打开公开普通网址：第一次创建Firefox主程序20925，真实文件锁和兼容锁都归该进程，主程序/内容进程均无会话总线；第二次调用创建另一个主程序21637及921×360错误对话框，PixelCopy实图与用户报告的already running but is not responding完全相同，原锁继续归20925。两次调用没有使用登录会话或提交账号，因此故障可独立于Cloudflare复现。

正常关闭自建错误框及首个浏览器，确认进程已退、锁空闲后，在同一PRoot、同一profile通过既有dbus-run-session创建独立诊断总线；真实ListNames回应成功。第一调用的Firefox25044在该总线上注册org.mozilla.firefox远程服务，第二次调用返回0，仍为同一主程序/持锁PID、同一窗口和总线身份，没有新增错误框；真实远程服务继续存在。该对照支持缺少共同会话D-Bus导致重复打开无法转交已有实例，修复应在公共启动环境承担。

本机Snap Firefox157.0的临时headless对照两侧都出现提示，未隔离出总线影响，不作为设备结论；临时profile和进程已清理。目标独立对照有时间上限，后续PixelCopy返回target_unavailable，故未补写该独立对照第二网址的像素导航通过；仅保留真实同进程/总线服务及错误框消失证据。公共修复现已部署，产品普通网址同实例与实页结果见[调用方旧修复审计](#调用方旧修复审计与切换默认浏览器回归)，不能继承为Zotero原登录按钮或账号认证通过。


### Zotero原登录入口的共享总线复验

2026-10-29，在Debug修复APK `7d55c7be90c2fb6e30bf08ff532a143177f2e19bd7dd5bb54958d2a179e0c091`上，Zotero31832与Firefox1168均继承固定`unix:path=/run/spatialdesktop/session-bus.sock`，单一受监督dbus-daemon31796提供真实认证Ping与远程服务。通过Zotero设置的Account/Login第一次打开Firefox，取消等待后再次点击Login，仍为同一Firefox进程与窗口；只采D-Bus消息头的独立计数取得一次`org.mozilla.firefox.OpenURL`真实调用，未采消息正文、登录URL或账户内容。该结果证明原按钮重复调用可转交已有实例，不能据此宣称Cloudflare挑战或账号登录成功。

公共修复由GuestAppLauncher在普通GUI/终端启动前确保单一UID1000会话总线，确认监督注册身份及真实Ping；取消或未知交付不创建第二个daemon，失败明确返回`session_bus_unavailable`。只在旧PRoot确认退出后清理本会话固定socket；GTK wrapper继承共同总线，Fcitx专用总线保持原用途。没有删除Firefox profile锁、创建用户资料替代品、按Zotero特判或增加保护关闭项。daemon启用`--syslog-only`，避免D-Bus激活argv将登录链接写入Guest stdout。

98项runtime JVM测试含8项新增会话总线并发、取消、身份变化与清理边界检查，Debug完整构建与后置Gate通过。原修复版本基本smoke通过，同签覆盖前后rootfs/home目录身份保持；后续共同环境版本`8cc97d2fdd1317ae23c1ec2b13c141e3386d886c929d658fe3b31067de59bf15`从实际APK核对控制器、启动地址、清理与GTK wrapper，执行一轮既有GPU/窗口回归55项通过、0失败，未重装或重启用户窗口。其它并行专项随后部署的新APK不自动继承这次动态验证，Android Release不在本轮范围。

### Firefox认证页关闭后的退出阻塞

同一轮随后发现另一种真实故障：收到正常关闭请求并移除窗口后，Firefox主程序仍可能存活几十秒，期间真实profile文件锁保持占用；公开普通网页曾在1.023秒自然退出，因此不能把所有关窗均判为进程未退出。用户继续使用头显，后续只对Agent创建的独立临时诊断profile及自有窗口进行退出取证，不修改用户资料或要求暂停使用。

隔离诊断窗口win-74f71dce-3cfe-427d-a356-d8fe617895aa的正常关闭在native事件中依次取得normal_close_requested、toplevel_closed和close_ticket_closed，进程仍存活超过31秒。另一次公开Zotero登录页诊断，主程序4324在正常关窗后停留于futex等待，退出阶段仅取得quit-application已完成及后续blocker注册日志，最终88.189秒以SIGSEGV退出；没有强制结束主程序。最后一条TrackingDBService注册日志不证明它是阻塞来源。该第二问题仍在定位，不能因共享总线复用通过就宣布“关闭后立即重开”已解决。

临时诊断只启用AsyncShutdown日志并白名单保留内部阶段、blocker名、PID/起始时间和统计；没有保存原始stdout或页面数据。后续采样器经FIFO在内存解析，只输出脱敏调用栈；首轮FIFO读取不完整导致采样数据不可用，不计为调用栈证据。诊断profile在自有主程序和子进程退出后精确清理，用户正在使用的浏览器不强退。


第四轮有界采样取得主线程与Socket Thread各最后500个一致样本；原始采样JSON只经FIFO在内存解析，没有写盘。主线程在`nsObserverService::NotifyObservers profile-change-net-teardown`内等待`nsHttpConnectionMgr::Shutdown`。Socket Thread反解固定157.0.1-2同载荷ELF符号后，栈为`stun_getaddrs_filtered → nr_stun_get_addrs → NrIceCtx::GetStunAddrs → StunAddrsRequestParent`；其真实接收syscall207在Unix socket136上阻塞，flags为02、无O_NONBLOCK，内核wchan为`__skb_wait_for_more_packets`。Firefox需要PF_NETLINK/SOCK_RAW/NETLINK_ROUTE，却实际取得Unix socket；正常关闭请求无法使网络线程处理已排队的关闭事件，最终看门狗保存采样后以SIGSEGV退出。

固定PRoot上游原实现会先探测网络配置写权限，失败即把所有NETLINK_ROUTE替换为AF_UNIX/SOCK_DGRAM，合成接口、地址与成功ACK；假回复耗尽后让recv进入始终空的Unix接收队列。Firefox固定源码的STUN枚举使用RTM_GETADDR及NLM_F_ROOT，而不是原生桌面前提下可假定成功的操作。此处问题由PRoot承担，修复0012完整撤除替换、合成与相关FD记账，保留真实内核返回，不修改Firefox/WebRTC保护、用户profile、关闭时限或Cloudflare判断。宿主无权执行的网络操作仍为受限，不能把错误吞掉或伪造空接口当作成功。协议依据见[Linux netlink](https://man7.org/linux/man-pages/man7/netlink.7.html)，Android平台权限约束参见[Android16应用策略](https://android.googlesource.com/platform/system/sepolicy/+/android16-release/private/app_neverallows.te)，实际支持范围仍须以本机普通UID结果为准。

主机新增外层真实seccomp ERRNO策略，在原生/PRoot加速/普通ptrace三条路径分别拒绝netlink创建与只读发送，21项断言通过；实际描述符保持AF_NETLINK、EACCES不转成功、接收不生成回复、其它Unix socket可创建。原有完整PRoot回归通过，最终部署及原故障复验见下文。


最终Debug1.0.51 APK SHA-256为`6a51a578be2fdc2e19fc9b74aaf40753874ba60623ca03d3819d81c61895e78b`，同签覆盖、dataReset=false，设备摘要一致，rootfs20260815与home目录inode均保持。固定PRoot主制品SHA-256为`9ca2dece8ef804204dc6c9476c17a2fe7a12e2c77ac5a5550f0ecf8da6f7a159`、Build ID为`efe382445497bab69cfc1f8691e92bacd88e8588`；APK按AGP剥离符号后的SHA-256为`86fc5d1f2523657fde2316ffdd374c135badaec396871d9a2647a8ced0f2334b`，与固定制品经同一llvm-strip处理逐字节相同。实际DEX再次核对公共总线控制器、继承地址、会话清理和GTK wrapper，未因其它并行专项丢失修复。

最终版本普通UID1000最小RTM_GETADDR请求在0.1499秒取得真实AF_NETLINK描述符（SO_DOMAIN=16）、发送24字节并接收7条RTM_NEWADDR消息，不保存接口名、地址或数据正文。此固件支持该只读请求，旧实现因配置写权限探针而替换全部NETLINK_ROUTE的判断不成立；不能据此推断普通UID取得CAP_NET_ADMIN或任意网络配置权限。Firefox157.0.1-4及Zotero10.0.6-1均保持原包，无Firefox源码/偏好修改。

正常应用中心启动Zotero28334，经Edit末项Settings进入Account/Login，Firefox29364建立原profile持锁实例。取消等待后再次点击Login，消息头计数取得1次真实OpenURL，仍为同一主程序与窗口，没有新错误框。收到正常关闭请求后，观察到normal_close_requested、toplevel_closed、close_ticket_closed，0.85秒内原PID消失、真实锁释放，无force_process_signal；随即通过同一原按钮重新打开Firefox31573，真实锁归新PID，窗口及内容就绪，没有already running对话框。之后标准GIO公开网页转交同一新实例，2151×1286 PixelCopy显示完整Example Domain页；该图不含会话登录URL，既有内部沙箱提示保持，不据此宣称Cloudflare认证成功。设置页一次早期截图全透明，未作为画面成功证据。

624项JVM、Rust及PRoot主机检查、Debug构建与模块边界通过；构建脚本执行期间被其它专项增补前部行，已运行的Bash在Gradle成功后发生文件读偏移并报st command not found，未修改正确的现有脚本。使用当前脚本的固定后置部分单独补齐libalpm页/锁/事务检查、19项实际Mesa源码边界、37项JNI导出、ABI/16K/资产断言并通过，没有重复整套主机测试或把中断当完整脚本退出成功。最终同一安装版本完成一轮共享GPU/窗口回归，56项通过、0失败、254.1秒，覆盖单PRoot/Smithay、Turnip/Zink L1与实际像素、全屏/resize、双顶层/parent、popup/subsurface、强退与单轮关闭收敛，结束再次核对APK摘要一致；测试及应用自有窗口均已正常收尾。只故障注入用例包含预定强退，不将其归于实际Firefox关闭。Android Release、Cloudflare账号认证与四款应用管理员审核不在该通过范围。

## 原窗截图编辑与独立空间贴图

2026-10-29，在当前原窗截图上增加Snipaste核心操作：Ctrl+Alt+A冻结当前内容，OpenCV识别矩形候选，悬停预选、滚轮选择包含区域或拖拽框选；松开后进入PhotoEditor，支持画笔、矩形、椭圆、直线、箭头、文字、颜色、粗细与撤销重做，再复制、保存或生成独立空间贴图。当前仅识别可见矩形边界，不宣称获取任意Linux工具包的控件树，也不截取其它Android应用或整个PICO空间。

目标设备为PICO Swan、Android16/API36、PICO OS6.2.0，固件指纹Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/20261022070807:user/release-keys；工程BOM6.1.9，沿用既有单PRoot、单Smithay及L1显示主路径。本轮使用Debug及既有本地testing供给，截图编辑/贴图及63项共享回归版本APK SHA-256为752263f77d3207c30ccbdd5c13b153731ffe05c4275ddbd5b6882eda8199988b；播放器取像修正版在本节下文单独记录。最终截图/播放器取像、Back及鼠标去重版Debug APK SHA-256为f251fcdd8b889344d13227badda60e38d470db5ed58e892dcc65b9cf119f224a，覆盖安装没有卸载或重建rootfs/home，设备与本地APK摘要完全一致，rootfs20260815保持READY；Android Release不在本轮范围。

开源复用固定为[PhotoEditor3.0.2](https://github.com/burhanrashid52/PhotoEditor/tree/v.3.0.2)与[OpenCV4.12.0](https://github.com/opencv/opencv/tree/4.12.0)。PhotoEditor提供实际绘制、文字、图层撤销重做及位图导出；捕获、工具栏、剪贴板、保存、空间窗口和生命周期由Host适配。没有安装额外Linux桌面或截图应用。两个Maven AAR的URL/hash/许可锁定在versions/manifest.json，MIT、Apache及OpenCV第三方许可随APK的screenshot-licenses资源分发。上游PhotoEditor AAR约148KB，OpenCV AAR中的arm64原生库约23.47MB、压缩约9.34MB；Android最终仍只打包arm64。OpenCV在显式截图后才加载，分析最长边1024像素的样本，最多检查4096个轮廓并保留256个区域加整窗；不连续观察屏幕，不引入常驻抓屏服务或新显示renderer。

官方依据包括[PhotoEditor构建与接口](https://github.com/burhanrashid52/PhotoEditor/tree/v.3.0.2)、[OpenCV Android接入](https://docs.opencv.org/4.12.0/d5/df8/tutorial_dev_with_OCV_on_Android.html)、[轮廓层级](https://docs.opencv.org/4.12.0/d9/d8b/tutorial_py_contours_hierarchy.html)、[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)及[MediaStore](https://developer.android.com/training/data-storage/shared/media)。PICO中文索引与直接相关页面未取得可读正文，英文索引声明OS6.1；本轮复用固定SDK中已验证的Planar声明、Activity委托及带tag开闭路径，新增贴图能力以本次目标真机事实为准，不由网络失败推断系统能力。

编辑视图按原始选区像素布局，显示空间不足时只应用View显示变换；导出不包含遮罩、工具栏或缩放后分辨率。PhotoEditor的透明裁边选项会裁掉末行/末列，适配层显式禁用该裁边，保留原始RGBA尺寸。截图编码、轮廓分析、文件和MediaStore写入离开主线程；单次PNG最多16MiB、源帧最多2000万像素。复制使用最近8张私有缓存与窄FileProvider URI，并同步Wayland image/png；显式保存通过IS_PENDING事务写入共享Pictures/SpatialStudio，失败删除本次未完成行，不申请新的全盘权限。

框选失焦、尺寸变化、销毁及Esc/右键会取消；选区已进入编辑时视为未保存稿，PICO注视或IME导致的焦点切换保留内容，窗口尺寸变化或销毁仍结束本次编辑。源码既有失焦即取消在用户继续使用头显时中断了最初两次复验，未将这些中断记为通过；最终按连续手势进入编辑后，标注及输出完成。输入仅分发到本次编辑View树，Guest按键在捕获前释放；主键触摸与generic鼠标事件去重为单次完整手势，失焦或取消时清除按下状态；三项序列测试覆盖重复、非主键与取消恢复。Android Back由应用级BackInputCoordinator去重，取消截图后或关闭贴图后不把同一次平台回调传给底层应用。

贴图使用独立screenshot-pin容器、HOST_IMAGE来源、稳定WindowId与Host文件所有权。原始PNG独立于源应用窗口，显示按比例fit，支持窗口移动/resize、图片缩放、透明度、复制和保存；最多16张且合计6400万源像素。Activity配置重建恢复原WindowId、文件、缩放与透明度，迟到旧端点不能注销新端点。关闭精确清理本图，进程退出后不承诺恢复贴图；已显式保存的文件不随关闭删除。贴图复制另建剪贴板缓存，不能把即将删除的贴图文件URI交给Android剪贴板。

主机验证：完整Debug构建管线、627项JVM测试、模块边界、窗口/剪贴板/PRoot/renderer与后置JNI检查通过；最终鼠标事件去重与Back修正后，101项窗口与122项app测试及完整Debug管线再次通过。一次并行Gradle检查污染了增量DEX产物，初始APK缺少实际宿主类；隔离该缓存后串行重建，确认DEX含类定义并完成后续真机验证。OpenCV与媒体共享选定NDK的libc++，合并任务逐字节检查实际选入库，避免依赖顺序静默换掉媒体运行时。

真机专项通过：固定800×600嵌套矩形正确识别内外区域及整窗，候选数量受限；正常应用中心终端入口完成600×400框选，矩形绘制、撤销和重做后的PNG包含6068个红色标注像素，全部选区尺寸保持。另一张600×400 PNG含箭头与固定SpatialStudio文字，实际通过MediaStore写入共享目录并读取验证；没有将截图工具栏写进图像。矩形结果SHA-256为ee7fd8d10338a094b712cc709c313831b23f465beae7bbdee50d71669b3c249d。

同一源窗口创建600×400独立贴图，缩放125%、透明度50%及Activity重建后的值均保留；688×448宿主Window的PixelCopy取得真实箭头图像，外缘alpha0、内容中心alpha127。关闭源终端后贴图继续存在并可复制，关闭贴图后复制缓存仍逐字节可读。独立GTK客户端随后通过标准GdkClipboard image/png原始流读取600×400 PNG，4654字节，SHA-256为15f8f32979b87acc221c38ccec8f155805769bf12fc7a8223fd59ddc6e6e62fd；未绕过共享图片解码器保护或宣称所有应用高层粘贴均已审核。

截图编辑/贴图版本执行一次完整共享回归，63项断言通过，覆盖Turnip/Zink L1与实际驱动、方向/全屏像素、自然尺寸变化、双顶层、parent嵌入、popup、subsurface、强制退出与一轮关闭收敛。使用下列命令校验已安装APK摘要后跳过重装，保留用户正在使用的窗口；本轮未重复矩阵。

```bash
./scripts/smoke-device-linux.sh --configuration Debug --skip-install --full --quick --loop-count 1
```

播放器专项先从正常应用中心打开空播放器，再通过实际选择文件按钮、路径编辑/Go与可见列表选择既有公开Big Buck Bunny样片。第一版框选虽导出600×400 PNG，但RGBA全零，不记通过；视频位于独立TextureView，单独Window PixelCopy不能证明取得视频。修正版以原窗口像素保留控件，再通过既有TextureView.getBitmap读取实际视频帧，按真实窗口位置补在控件下方，保留黑边及内容小圆角；未有真实Surface更新或取像失败时明确失败，不生成空帧冒充成功。

修正版同一正常文件入口确认LIBMPV_ANDROID、1920×1080播放，定位公开片段后取得600×400真实视频截图，184043字节、4736种RGBA值、非空alpha，SHA-256为b0e1daa7619ec85123e7403ee47c8740a692331c88547097e2ee8fb04ed02de5。该变更只补截图读像，未替换播放、GPU或窗口模型；完整共享矩阵未重复，修正版针对播放器及Linux截图路径复验。共享smoke另补--skip-install摘要断言与探针所有权过滤：仅操作新增且实际appId为固定测试探针的根窗口及其明确嵌入子窗口，排除历史事件和用户应用；3项身份边界测试纳入主机总入口。

最终安装版本再次验证自有foot窗口的600×400标注PNG及6068个红色像素，截图Back按键与平台回调只取消编辑，源窗仍OPEN；贴图Back关闭后，将同一次平台回调投向源Linux窗口也保持源窗OPEN。同版播放器也通过Back按键/平台回调取消截图且保留播放器，随后重新框选取得600×400实帧PNG，185596字节、4881种RGBA值，SHA-256为986ca7022c3b14459fdd4eb644ad4cd1efa789e96960cf9da2674e493d64253a，人工查看为公开样片云层画面。所有测试窗口按记录的稳定ID关闭，没有遍历关闭用户应用。共享存储的本轮导出样图在读取字节验证后，按准确名称和MediaStore行ID删除；已知设备端PixelCopy捕获文件逐项删除，既有公开视频及用户文件保留。

实体键鼠手感、头显世界位置/光学观感、更多真实工具包控件吸附覆盖及QQ原生截图仍独立待验；不把本次图像边界识别、宿主像素或63项回归扩展为所有G0～G6与应用审核通过。

## 截图选区持续调整、精简贴图与快捷键设置

2026-10-29，用户反馈首次框选后及标注后都不能调整选框、常驻说明和贴图工具栏冗余、粗细滑块难操作、重做缺少反馈、文字不能调整大小或角度；要求默认F1截图、F3贴图、Shift+F3关闭全部贴图，以及设置→功能中的默认开启总开关、快捷键设置/删除/恢复默认。上述属于宿主交互与编辑模型，不归因于Guest应用或GPU；原P6-021范围按本节更新，头显观感仍单独确认。

实现保留整张冻结帧和同一PhotoEditor实例，裁切成为独立视口：蓝色选框四角及四边中点共八个手柄始终可调，选区工具可拖动范围，缩小再扩大不丢原始像素和标注。手柄重叠时选最近点，移动与边界约束由纯函数覆盖；导出时在整帧标注完成后裁最终选区。工具栏改用与管理页一致的中性浅色、深色图标与圆角，按选区定位且限制宽度，删除常驻说明；粗细改为有数值的加减档位。文字在选区中心创建，按用户补充要求直接在画面中拖动文本框四角缩放、上方圆形手柄连续旋转，不用固定角度/倍率按钮；文本本身可拖动，长按再次编辑文字，变换纳入撤销/重做；撤销与重做按有效历史启用，空历史明确变灰。

贴图保留图片与系统窗口操作，移除底部工具栏和透明度滑块；Ctrl+C直接复制并短暂提示“图片已复制”，Ctrl+S保存，Esc关闭，鼠标滚轮/双指缩放保留。编辑稿F3输出当前选区和标注，无编辑稿时F3显式读取剪贴板PNG或inline文字生成贴图；PNG URI只在该显式操作中有界读取，使用Application注入的既有HostImageDecoder隔离解码、密封输入/输出与同一保护，不在焦点回调读取文件，也不扩大为JPEG/WebP支持。关闭所有贴图只匹配正式HOST_IMAGE来源，不改变源应用窗口与用户文件。

ScreenshotPreferences经SettingsRepository原有单飞、Mutex和AtomicFile事务提交，缺省绑定为F1/F3/Shift+F3，显式null表示删除，保存成功立即生效，冲突拒绝且保留旧值；恢复默认在一次事务恢复三项快捷键并保留总开关。功能页复用Management控件，实际按键录入期间暂停产品快捷键，不记录按键正文。快捷键的修饰键精确匹配，跨窗口按下/释放由SpatialWindowHost持有同一状态，避免F3创建贴图后的抬键泄漏；主窗口通过既有bindLauncherContext委托Window.Callback并在解绑时校验所有权。

一手资料复核固定[PhotoEditor3.0.2](https://github.com/burhanrashid52/PhotoEditor/tree/v.3.0.2)的GraphicManager、DrawingView和Text实现，编辑/历史继续使用该MIT组件，未更换依赖或修改上游源码；显式读取图片剪贴板遵循[Android复制粘贴契约](https://developer.android.com/develop/ui/views/touch-and-input/copy-paste)，PNG保护沿用既有共享解码证据。没有新增PICO容器、Surface路径或Guest会话，空间主路径和SDK版本保持。

验证安排为自有foot编辑、播放器及设置页三个专项，独立用例串行，批量贴图同时最多两张，最终执行一次共享窗口矩阵。设备与固件、SDK及单PRoot/Smithay/L1主路径保持前节基线；仅Android Debug，覆盖安装没有清除数据。完整Debug管线、640项JVM测试（窗口112、app124）、模块边界与37项JNI导出通过；本轮专项及完整回归的Debug APK SHA-256为e366da6f247f7a948e753154967375cdd968b43829f24f4afb5e271c47877f44，验证时设备与本地产物完全一致，rootfs20260815保持READY。

最终编辑专项取得740×500选区：四角/四边中点的纯几何与小选区命中覆盖通过；真机在标注前拖左上角、标注后拖右下角扩大，选区外恢复的像素与原帧一致。矩形红色像素3036→撤销0→重做3036；粗细加减按钮通过。文字在画面中拖角缩放到1.299998倍、拖上方圆点连续旋转至37.50001度，撤销旋转恢复0度、重做恢复原角度，原位蓝色文本框及手柄的实际Window像素确认；导出不含选框、手柄和工具栏。F3生成740×500独立贴图，Ctrl+C输出同尺寸PNG且按钮数始终0，Esc关闭贴图。此前同实现的剪贴板F3和两张贴图Shift+F3关闭已通过；最终版再次成功从PNG剪贴板创建贴图，但第二次触发时Android明确记录UID失焦拒绝读取，保留该系统限制，不用后台权限或缓存冒充当前剪贴板。

同一最终版本正常应用中心进入LIBMPV_ANDROID、1920×1080公开样片播放；列表IO未完成和路径框失焦的尝试不算文件选择通过。截图专项随后使用既有Debug服务固定同一已授权视频来源，按Window实际蓝色边框定位右边中点，将600×400扩大为660×400。正在输入的文字无需先点添加，F3直接提交并生成贴图；从贴图Ctrl+C读取真实PNG206124字节、5545种RGBA值及文字标注，SHA-256为46a98b6a1b45343285d585481d2336fac371e78b9056ce81c00228f4005fd851。此项证明截图/编辑/输出路径，不扩大为播放器选片UI或完整媒体Gate。

设置通过正式保存导航器进入“功能”，Window PixelCopy确认总开关、截图F1、贴图F3、关闭所有贴图Shift+F3、各行删除和末尾恢复默认；检查图仅以统一浅色底呈现，原PNG不包含系统毛玻璃，不能替代头显光学合成。实际点截图快捷键，弹窗接收原生F2按键并显示F2，点确定后持久值为132:0；实际删除后为null，实际恢复默认同时恢复131:0/133:0/133:1；实际关闭再开启开关通过。最终保持开启和三项默认值。Debug导航只绑定自身View上的弱引用/回调，继续经过真实UI触摸和按键，不替换产品设置状态。

最终同版执行一轮共享窗口回归，63项通过、0失败、261.1秒，包含GPU/驱动、全屏/resize像素、双顶层、parent、popup、subsurface、强退和一轮正常开闭收敛；仅操作正式探针身份的新窗口，测试自有窗口按稳定ID精确关闭。原始临时截图与探针源码清理，不保留意外进入自有终端的输入正文；固定公开样片、用户文件、配置和其它窗口保留。实体键鼠手感、PICO世界中的最终光学观感及QQ原生入口仍独立待验；没有Android Release或应用管理员审核结论。


交接核对时，另一项同工作区任务已将本地和设备更新为02c4c7b34df0779874610c1e64e71a789f5b87a0f1047110249081449bc7b620；保留该更新，不反向覆盖。当前APK的DEX类定义及带实现方法确认仍包含ScreenshotEditor的拖拽/文本手柄/导出、连续文字变换、快捷键匹配与贴图Ctrl+C/Esc实现，设置仍为开启及F1/F3/Shift+F3；窗口模块编译产物与本轮验证时保持同一构建时间。该项是组件和设置核对，本会话没有对后来更新的包再次执行整套回归；上述640项与63项结果严格归属于本轮验证版本。

## 眼手与手柄滑动滚动

2026-10-29，用户报告Linux应用中眼手捏合移动或手柄长按扳机移动变成鼠标拖选文字。代码事实为LinuxContainerActivity将DOWN/MOVE/UP转为BTN_LEFT及pointer motion，足以解释该语义；原实体来源和最终手感仍须独立验证。用户比较方案后明确选择“滑动滚动”，优先解决拖选，不要求本轮提供真实触屏事件。

问题与停止线：确定空间拖动的输入类型、增加独立按窗按钮，并以真实应用滚动及不误选文字取证；不改应用、不升级SDK、不增加多点触控或平板桌面。固定Spatial BOM6.1.9，项目知识选择6.1，官方知识包6.1.2；使用PICO Spatial skill及匹配知识包，当前会话未提供PICO知识MCP工具。在线中文llms和直接页面未取得有效正文，按有界回退停止，不将新固件输入行为标为已证明。

一手依据：[Wayland核心输入协议](https://wayland.freedesktop.org/docs/html/apa.html#protocol-spec-wl_touch)区分pointer button/motion、axis和touch，finger滚动结束发送axis_stop。[GTK3.24 ScrolledWindow](https://docs.gtk.org/gtk3/class.ScrolledWindow.html)支持触屏拖动与惯性滚动；[Qt触屏事件](https://doc.qt.io/qt-6/qtouchevent.html)要求控件接受触屏且默认可能转为鼠标事件，[QScroller](https://doc.qt.io/qt-6/qscroller.html)须应用接入。因此不能假定所有桌面应用都有可外部切换的平板模式。本轮采用Host连续滚动兼容路径，名称为“滑动滚动”。[Android手势移动规范](https://developer.android.com/develop/ui/views/touch-and-input/gestures/movement)的touch slop用于区分轻点抖动与拖动；匹配PICO知识包的体感交互说明捏合移动为拖动，不代表Linux会自动收到滚动。

当前产品使用“拖动滚动”名称，提供功能缺省开启、启动滚动缺省关闭、应用记忆缺省关闭，入口与鼠标扩展见[统一窗口工具](#鼠标拖动与统一窗口工具)。轻点松手发一次点击，超过系统移动阈值后只发起点锚定的finger连续双轴距离，保留历史时间与双通道去重。失焦、尺寸变化、切换、取消及销毁停止滚动且不补点击，保留尾事件令牌。Finger双零经既有JNI转为axis_stop，不声明wl_touch；滚轮与触控板保留原路径，使用文本拖选、滑块和拖放时关闭本模式。以下650项与653项均为各自首版APK的证据，不证明新收纳组件或最新空间交互通过。

加入总开关前的Debug1.0.51保留数据安装至Swan PICO OS6.2.0/Android16/API36，设备与本地APK SHA-256均为02c4c7b34df0779874610c1e64e71a789f5b87a0f1047110249081449bc7b620。完整Debug构建、650项JVM（窗口122项，含11项新增专项）、模块边界、Rust及后置Gate通过；基础smoke13.9秒通过，rootfs/overlay20260815保持READY，无数据重置，未运行图片/视频或完整GPU窗口矩阵。

定向真机使用原Mousepad程序、正常Guest启动链及独立XDG测试配置。默认关闭和原拖选、实际按钮切换通过；恢复显示后，眼手来源合成拖动使文本滚动且无选区。另8项全部通过：手柄来源合成拖动改变114620个内容像素且无选区；鼠标拖选保留109599个选区像素；取消手势不变更选区；轻点清为0个选区像素；关闭模式恢复眼手拖选；真实Surface/Activity重建；重建保持开启；三个独立圆控件均96×96px（density2下48dp）。11项真实Android MotionEvent/Window.Callback保护回归通过，未改保护偏好。合成输入证明Android→Host→Wayland→实际GTK应用链，不代替实体眼手/扳机手感、其它工具包或头显光学合成验收。

取证与清理：普通配置首窗出现既有会话恢复询问，未选择恢复或丢弃，精确结束本轮独立进程后改用隔离配置；顺序共启动两次，最多一个自有窗口。初轮截图停留在未聚焦/不可见时的旧Surface画面，已通过正常“显示窗口”入口恢复并读取实际像素，未调整产品可见性策略。最后仅丢弃本轮临时文档改动，关闭自有窗口，删除测试文件、独立配置及设备抓图缓存；保留用户原恢复数据、rootfs、home与应用配置。另一个会话同时维护截图任务，保留其代码和证据范围；本任务功能未提交，迁移指南清理按独立要求提交。

待验：用户实体眼手/手柄的滚动方向、速度及空间按钮观感，真实物理鼠标/触控板并用、其它工具包及长期使用。应用自行解释滚动距离与惯性，不宣称固定一比一拖动或原生多点触屏；不扩张G0～G6、应用审核或Release成绩。

### 设置功能总开关

window.dragScroll控制功能可用性与入口，沿现有单飞、Mutex与AtomicFile保存，写入失败不发布，未知字段保留；Application只在偏好就绪后发布，LinuxActivity未加载前不可用。关闭取消现有手势、退出滚动并隐藏按钮，重新启用只恢复入口。设置就绪前或隐藏入口时，旧SavedState也不能提前开启输入转换。用户随后明确拆分三项设置，当前缺省值为true/false/false，记忆仅记录主动选择，以稳定appId恢复且优先于启动默认，详见[最新验证](#鼠标拖动与统一窗口工具)。下列653项和默认关闭操作为11ebd994版证据，不能视为当前缺省配置。

完整Debug构建、653项JVM（app126、窗口123）、模块边界及后置Gate通过；新增设置测试覆盖默认/非法值、持久化、未知字段、单飞和保存失败。最终Debug保留数据安装，设备与本地APK SHA-256一致，为11ebd99456f650c1e4b0f94009df3852c801c8f1598a7e7bfa48b6b6cde2033e。真机仅正常启动一个自有终端窗口，沿真实功能页Switch和窗口侧边按钮完成11项检查：缺省关闭且无按钮、功能页开启即时显示、磁盘重载保持开启、窗口切换可用、开启状态与窗口模式重建恢复、关闭隐藏按钮并退出已开启模式、重载保持关闭、重新开启不恢复旧模式、关闭状态重建不出现入口、交付状态保持关闭；另校验安装摘要一致。

实际设置页PixelCopy确认中文标题“滑动滚动”、开关“启用滑动滚动”和简短按钮说明，开启与关闭状态均取证；不以宿主Window图替代PICO毛玻璃或光学合成。测试只关闭本轮终端，临时截图及设备缓存已清理；总开关最终关闭，截图、键盘和防误触偏好保留。前节650项JVM及原手势/基础smoke成绩仍归其明确APK，本轮不重复图片/视频或完整GPU矩阵；实体手感、头显观感及Release范围保持前节边界。

## 主页面排除截图与选区下方独立工具浮层

2026-10-29，用户要求主页面排除截图，并将编辑控制栏放到选区下方的SDK独立浮层，略高于目标图层，避免大选区时控制栏遮挡图片；随后明确组件应与内置播放器文件选择相同，不必名为Subwindow。问题和停止线为：默认/自定义截图键不能捕获管理页，Linux及播放器编辑工具始终跟随选区下沿且可越过父窗，文字、历史和关闭路径保持可用；不扩展任意PICO应用截图，不重复演示图片/视频和完整共享矩阵。

固定Spatial BOM6.1.9与项目知识选择6.1，使用spatial-sdk-guideline及现有窗口证据；当前会话没有可用PICO知识MCP。官方中文llms未取得有效正文，按有界回退使用官方精确版本API和本地同版制品核对。[Subwindow6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-subwindow.html)仅提供左右侧栏；[SpatialPopup6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)支持相对锚点定位并使用固定空间前景偏移，正是现有播放器文件选择的组件。本轮复用该组件和SDK默认层级，不声称另设了可调景深或已经证明头显中的最终层距。

管理窗bindLauncherContext只保留贴图/关闭贴图的按键委托，不创建WindowScreenshot；捕获动作按调用方能力过滤，默认和自定义绑定均拒绝，录入快捷键仍走原暂停机制。Linux和播放器通过Compose状态持有编辑稿，工具与文字输入移至独立SpatialPopup；位置使用同一父窗口像素坐标，锚定选区下沿加8dp，clippingEnabled=false，选区触底时不翻转到图像上方。浮层按工具/文字行调整高度，非文字时不抢键盘焦点；文字输入使用自身窗口令牌管理IME，按精确编辑稿所有者路由按键，取消、resize及源窗销毁同时退役浮层，不改变单PRoot/Smithay或GPU读像路径。

完整Debug构建、模块边界及后置37项JNI检查通过；最终增量构建再次通过126项窗口和126项app JVM测试。新增纯函数覆盖整窗选区下方越界、选区扩大跟随、窄窗宽度及文字行向下增长；快捷键测试覆盖无捕获能力时默认/自定义排除。最终Debug保留数据覆盖安装，本地和设备APK SHA-256均为8cc5ef1941bd2846ab0f591c551d17dfe7046e75e4aae659ae78eb7d8c7ce63c，应用数据未清除。前节640项/63项共享矩阵保持各自APK范围，本轮没有重复完整矩阵或播放演示素材。

真机主页面通过正式设置导航进入功能页，默认F1及临时自定义F2均未产生SelectionView或ScreenshotEditor，随后恢复原快捷键。自有空白foot通过正常Guest启动链取得600×400编辑稿，工具栏1192×112px，实际原生根与源窗不同，位置(104,520)等于预期；矩形工具扩展后1192×208px。拖蓝色左上/右下手柄扩大为2148×1200整帧，浮层位置更新为(24,1240)，实际WindowManager坐标与预期相同，已超出源图下沿。源窗口实际PixelCopy人工查看保留选框和矩形标注，控制栏没有嵌入图像；排除选框边缘后的下部内容区域浅色控制像素为0。

随后只从正常应用中心打开一个空播放器，不加载图片或视频；同类浮层独立根、实际(80,496)与预期位置一致。点击浮层按钮完成矩形、撤销后重做可用、重做后历史恢复；打开文字行后高度112→224px且锚点不变，固定文字经实际输入框与添加按钮进入画面。Esc取消后编辑稿结束，原生浮层rootId也从已附着根集合消失，源播放器保留，随后仅关闭本轮播放器。

诊断中首次检查因Debug工具仍反射旧screenshot字段而触发NoSuchFieldException，已改为带Debug门控的类型化访问，并在上述最终版复验；没有将这次崩溃记为通过。另一次编辑在检查前被复制结束，未记为浮层完成证据；后续不再主动show-window，以减少和用户并行使用输入相互影响。像素检查初版把选框底边手柄的100个白色内部像素计入工具栏，实际位置均位于最后5行；改为排除边框后在同一已保存图像复核为0，没有重开窗口重跑已通过的整帧用例。

所有本轮自有源窗口按稳定ID关闭，源窗口PixelCopy缓存和临时探针/图像逐项清理；原有用户窗口和文件保留。最终设置保持开启及F1/F3/Shift+F3，恢复前后值一致。实体键鼠、头显中具体层距/触达观感、QQ原生截图入口和Android Release不在本轮通过范围；G0～G6及应用审核不扩大。

## 鼠标拖动与统一窗口工具

2026-10-29，用户要求鼠标主键拖动也进入滚动模式，原锁/滚动/键盘合并成边缘箭头收纳的紧凑附属窗口，目光/光标悬停展开、移出收回并有动画，按钮实际开启统一蓝底，单按钮停留提示。设置明确为提供功能默认开启、启动默认滚动默认关闭、按应用记忆默认关闭；记忆优先于默认值，未知应用使用默认值。

固定BOM6.1.9及6.1知识线不变。PICO官方知识包说明Subwindow模板固定360dp且匹配主窗高度，6.1.9制品检查确认它调用AugmentImpl并使用MatchContainerHeight；本轮使用同一公开Augment底层机制构造88dp紧凑附属窗口，不复制360dp模板。系统SpatialHoverEffectGroup与clipShape/spring驱动折叠24×40dp箭头和展开，退出延迟150ms，各按钮系统tooltip提供停留提示；不在客户端采集视线。中文在线llms与页面未取得有效正文，按已有匹配官方包与固定制品回退，不扩大官网或固件事实。

主机设置与窗口检查通过。真机首轮确认三个按钮共享一个176×352px附属窗口及三项提示；向未展开的内容按钮做分开的合成点击未改变状态，鼠标仍拖选、应用记录未产生，不能算滚动/记忆通过。收纳裁切运行在系统进程，普通Android合成事件不携带系统空间悬停命中状态；分开的点击也会超过箭头点击的短时展开。后续区分真实View功能回调验证与系统空间命中验证，不以布局、提示或编译成功替代二者。另补点击展开状态的显式Compose读取，确保状态变更重新发布系统效果。

2026-10-29用户头显实测反馈：深色工具栏不符合主体白色、略透明的产品样式，目光移入出现反复展开/收回，鼠标悬停一个按钮时三个提示同时显示。前述布局/功能回调不构成这三项验收通过。现有所有节点使用默认TriggerAndResponder组且组状态传入tooltip，说明存在提示广播；裁切动画与命中状态相互影响及150ms退出缓冲不足为抖动候选，未凭代码推断具体固件时序。先停止当前空播放器检查并关闭该自有窗口，修正同一公共收纳组件后最小复验。

修正使用同组单向Trigger按钮与Responder面板：按钮只向面板传递保持展开，不接收其它按钮的悬停状态，tooltip仅按自身悬停触发。小箭头移为动画裁切以外的固定兄弟节点，取消箭头旋转，避免展开改变自身命中区域；进入延迟180ms，离开延迟700ms，临界阻尼弹簧避免回弹。面板改为约86%白色透明度和浅描边，普通按钮为低透明中性色底/深色图标，实际激活仍统一蓝底白图标。修正前用户报告的抖动与提示联动保持待复验，不能由参数或构建直接标为解决。

功能与状态验证分开记录：样式修正前同一Debug沿真实Mousepad程序和隔离测试配置完成13项检查，包括单附属窗/三提示文案、实际滚动与锁定按钮回调、蓝底像素、配对鼠标事件滚动无选区、Linux真实全功能键盘蓝底、关闭重开以稳定appId恢复true、显式false落盘及退出模式恢复36188个选区像素；开启滚动改变75268个内容像素且选区为0。另一个自有终端完成5项：无记录应用采用启动默认true、关闭提供功能即时退出且隐藏滚动按钮、重新提供不重置当前窗、Activity重建保持关闭且仅一个附属窗、启动默认恢复false。这些按钮检查显式通过真实View.performClick只证明产品回调，不算系统空间命中通过。

空播放器从普通应用中心打开，仅一个176×240px的双按钮附属窗，防误触蓝底和解锁通过；键盘点击后系统窗口焦点始终false，实际IME连接未建立、图标未变蓝，正常显示请求仍未取得焦点，因此不计Host键盘通过、不伪造expanded或绕过焦点保护。用户反馈后关闭本轮空播放器，未加载图片/视频。

修正版完整编译、模块边界及最终258项相关JVM（app128、窗口130）通过；所有模块现有662项JVM结果均无失败，未重复完整GPU窗口矩阵。保留数据安装Debug至Swan PICO OS6.2.0/Android16/API36，设备和本地APK SHA-256均为1d83fc2d66ed358ef8b44d2a5c7cdd4e7af9796a5a7bc54252b04115f7d5dc72。最终单个自有Mousepad窗口7项检查全部通过：一个三按钮附属窗、半透明白色面板与深色普通图标的真实像素、配对鼠标拖动改变101345个内容像素且选区0、锁/滚动双蓝底、实际Linux全功能键盘蓝底、退出后关闭模式。附属窗176×352px，实际开启的两个按钮取得12728个蓝色像素；面板图像明确是Android View绘制、尚未经过系统hover裁切的像素，不能替代空间展开、收回、提示和光学合成证据。

交付设置为提供功能true、启动滚动false、应用记忆false；精确移除本轮Mousepad测试记录，保留其它应用记录及未知设置，防误触和键盘偏好未改。自有窗口串行关闭，清理测试文本、隔离XDG配置及设备抓图，未清除rootfs/home或打开演示图片/视频。已向用户提供一次修正版头显复验入口，尚未取得修正后的实体反馈：反复开合、单提示及空间白色透明观感保持待验证，不能声称已解决。Android Release、其它工具包、完整矩阵及G0～G6不在本轮通过范围。

### 输入来源与透明按钮的再次修正

2026-10-29用户实测继续报告：使用键鼠时眼睛仍触发展开；展开后残留箭头及其占位；高亮出现长方形区域；静止按钮仍有底色。以上为原故障未解决的新事实，上一版7项只证明其明确像素/回调范围，不能证明当前产品要求。修正目标为键鼠/手柄操作不接受目光展开，只有眼手路径启用系统空间悬停；展开仅保留均匀排列的功能图标，普通按钮底色透明，自绘圆形悬停反馈而不使用矩形默认高亮。固定Spatial BOM6.1.9与知识线6.1保持；匹配官方知识包的输入方式切换说明系统自动切换，但本轮未找到匹配SDK中可用的全局模式订阅，不能把最后输入来源宣称为系统模式查询。

## 截图模式灰色反馈、双击复制与贴图缩放上限

2026-10-29，用户反馈F1后整窗没有变灰、框选后缺少双击快速复制，并要求贴图滚轮不能继续放大；进一步确认允许缩小后恢复至初始大小。问题属于Host截图交互：原SelectionView虽先绘制半透明黑色遮罩，却会把整窗吸附候选的完整原图重新绘制，遮罩被全部覆盖；原编辑输入没有双击输出，贴图zoom上限为8。停止线为同一空白源窗实际遮罩像素、直接双击吸附/标注后双击的PNG、贴图原生滚轮上限及恢复通过，不运行演示素材或完整GPU窗口矩阵。

整窗候选保留灰色遮罩与蓝色轮廓，局部候选及拖拽区域仍可高亮。WindowScreenshot在既有触摸/generic去重后的单一事件流使用Android GestureDetector，首击从框选转入编辑仍保留双击识别；第二击释放时复制，拖动、取消和失焦清除候选，文字和选框手柄保留自身操作。官方[OnDoubleTapListener契约](https://developer.android.com/reference/android/view/GestureDetector.OnDoubleTapListener)明确onDoubleTap发生于第二次按下，而onDoubleTapEvent包含其后续移动/释放，本轮依该语义避免按下即输出。最早一次直接双击专项因编辑器首轮布局尚未完成而没有输出，不计通过；修复后导出先等待真实布局完成并post到布局栈结束，期间busy防止重复，关闭后的回调由disposed拒绝。

贴图滚轮和双指zoom统一限制在0.25～1.0，正向滚轮可恢复但最高为初始显示大小；水平或零垂直轴不改变缩放，重建读取的旧值与非有限值也有界归一。初始显示大小是相对当前窗口fit的100%，系统窗口resize保留原有适配行为，缩放不修改PNG像素，不引入额外工具栏或确认框。

专项Debug构建、模块边界与262项相关JVM测试通过（窗口134、app128，均0失败）；保留数据覆盖安装，该轮专项APK SHA-256为3191a978a24775ffa498aa9022cb8d6ea8b6b67c42fc4c1daacb99a5cff55425。仅Android Debug，本轮不重复完整共享矩阵；前节63项及浮层测试保持其原APK证据范围。

最终真机只用一个正常Guest启动链的自有空白foot和一张由其编辑稿生成的贴图。源Surface与截图模式Window PixelCopy同坐标像素RGB(36,36,36)→(16,16,16)，证明整窗候选变暗；编辑后的选区外同点保持(16,16,16)。F1后直接双击吸附窗口生成2148×1200 PNG，像素恢复源亮度，SHA-256为4c5616f85e12f43e18062bfdef157d01d155ce71a2d518bacdb855efff8b2348；600×400框选加矩形后双击输出包含3036个红色标注像素，非标注点与原Surface逐像素一致，SHA-256为6a39acef8d3ff2ac9a38b881fed1ad2aa8b8643c66517324c91d8f73e1af836f。源窗结构化日志恰有两次copied及各自尺寸，输出未包含灰色遮罩、蓝框或浮层。

同版600×400贴图初始zoom1，实际Activity原生鼠标滚轮事件向上仍为1，向下为0.9090909，水平事件保持不变；Activity重建后保持0.9090909，向上恢复1，再继续向上仍为1。以上走实际ImageView的generic motion分发，不直接修改zoom。测试只关闭精确稳定ID的自有源窗和贴图，没有操作用户贴图或关闭全部窗口；本轮临时PixelCopy及本地探针/图像逐项清理，当前测试PNG复制缓存按原产品寿命保留以维持有效剪贴板URI，设置未改动。实体双击手感和头显合成观感仍由用户确认，不扩大G0～G6、QQ原生入口、应用审核或Release结论。

收尾时同工作区另一会话更新窗口侧栏并换装Debug，当前设备与本地APK为ad20581d817d223a0a81936c60e198affff9fd492b076e564da6b10375d629e4。等待其定向窗口脚本结束后，额外只开一个自有空白foot及其贴图，复验当前包的整窗RGB36→16遮罩、F1直接双击的2148×1200原亮度PNG、贴图滚轮1→0.9090909→1且向上不超1；全部通过，检查前后安装摘要一致，PNG SHA-256为dc188d2dc257dfa530deb094d59795dcd55a2da20dacfb29673d3b3c8f6570ef。两窗及捕获缓存均按本轮ID精确清理；标注3036像素与Activity重建的详细检查仍归前述3191版本，不把补测扩展为完整矩阵或其它会话的侧栏验收。

用户在本轮继续确认三个提示仍同时出现，不能将早先单向组改动记为解决；并指出86%白色遮罩仍像实心。最终改为View级Material.Thin和约16%白色调，普通图标背景完全透明，折叠只显示透明底箭头。匹配spatial-ui-ability的background-material说明，Thin仅用于View层，Augment整窗仍不设置材质，以免折叠后残留整块背景。键鼠路径移除按钮全部共享悬停组与原生tooltipText注册，改为一个宿主可观测的SpatialPopup提示槽，停留700ms只显示当前按钮，切换时替换；没有三份提示实例。眼手路径提示使用同一个GraphicsLayer发布Standalone组行为与SpatialTooltipInfo，避免仅在外层套Trigger仍继承面板Responder；该组行为与私有序列化符号以固定6.1.9制品核对并编译，实际系统目光表现保持待验。

中间版实际鼠标悬停已观察到三个按钮依次各有一个匹配的提示根，原“三个说明同出”在该指针路径没有复现；但像素比较发现第一按钮旧的Android isHovered/Ripple状态残留，和当前键盘按钮同时出现底色，不能记为圆形反馈全部通过。最终将鼠标命中、提示和底色统一由侧栏根的一个当前目标驱动，纯圆形命中排除矩形四角及按钮间隙；不再依赖各AndroidView残留hover状态，并将Ripple限定为按下态、关闭View自动焦点高亮和状态动画。几何命中新增主机覆盖，原空间悬停仍独立待验。

眼手分支进一步移除祖先Responder下的额外高亮子层，将圆形裁切、Standalone组行为、Highlight及SpatialTooltipInfo放在同一个按钮graphicsLayer，避免提示隔离后仍留下组联动高亮；指针分支不使用这些系统效果。一次最终像素检查取到已随真实指针移出而折叠的基线，未将其记为透明度或隐藏箭头失败的产品结论；验证前置修正为每次基线先显式移入并确认展开，不重复开窗碰运气。

最终Debug完整编译、264项相关JVM（app128、窗口136）及模块边界通过；保留数据安装，设备与本地APK SHA-256均为cab677f3cb6b4a832195552d54ae6ad0fd19f1a346ebcee80be37d081d526ab9。最终单个自有Mousepad窗口13项通过：128×352px单胶囊、三按钮同列等间距、浅白色调实际alpha41/255且非实心填充、展开无箭头、逐个悬停时唯一提示根及对应文案、变化像素仅在当前圆形内、移出后折叠并销毁提示、折叠背景透明、隐藏按钮区域不展开、正常进入事件序列再次展开、经真实附属窗事件派发切换滚动、内容鼠标事件恢复指针路径、静置不自动抢回眼手。没有用View.performClick替代这次按钮派发。最初只发一个Enter的再进入合成检查未展开，补齐Enter/Move序列后在最终包通过；不能以该协议补齐声称已证明所有实体指针或眼手行为。薄玻璃由系统渲染，View抓图只证明alpha/布局，实际透明观感及原生眼手单提示/圆形高亮待头显复验，系统全局模式切换订阅未实现，键鼠切回眼手需一次明确捏合。未重复完整GPU矩阵或Android Release。

收尾只关闭自有窗口，未清除rootfs/home，三项滚动偏好及应用记录与本轮开始一致（true/false/false）。本轮因连续产品反馈与实际高亮残留修正共串行打开五次自有文本窗口，最多一个，不打开演示图片/视频；一个中间窗口在后续观察时已关闭，不将该中断记为提示通过。最终关闭曾被未保存编辑拦住，未读取正文；发送取消确认/保存键序列后窗口已关闭，但文件摘要仍等于生成模板，不能确认编辑已落盘。隔离配置中保留了两份自动恢复快照，因此完整复制到Linux home的`~/.cache/spatialstudio-sidebar-recovery-20261029/`并核对两份快照复制摘要一致，原文件和隔离配置也保留；不以强退或删除快照完成清理。临时主机脚本/PNG/SDK检查副本及未编辑的设备上传文件清理，验证元数据和构建日志留在忽略的tmp目录；代码未提交。


## 截图浮层左端锚定与精确拖拽命中

2026-10-29，用户要求截图工具浮层不受目标窗口左右边界与宽度限制，进一步明确左端固定在选区左沿再向左突出约一个多按钮，之后向右展开；另反馈蓝色选框的可交互范围明显超出可见图形，确认保留内部拖动整个选框，只收紧边线与手柄的命中范围。停止线为窄窗原生浮层尺寸、固定左端、越界按钮及实际蓝边/命中同坐标验证，不扩展完整GPU或媒体矩阵。

ScreenshotPanelPlacement取消frameWidth依赖与横坐标coerceIn，左端为内容原点加crop.left减56dp（44dp按钮宽再加12dp），选区宽度变化不会重新居中；浮层按自身工具排布宽596dp、纵向仍为选区下沿加8dp，左右与下边缘均可越出父窗。固定Spatial BOM6.1.9，同版制品确认SpatialPopup外层会追加以父窗大小为上限的sizeIn；仅扩大内部AndroidView时，640px内容窗的原生根仍只有688px，按钮会被裁掉，此状态未记通过。最终按播放器文件选择已有的SDK用法，在SpatialPopup自身设置requiredSize，内部AndroidView.fillMaxSize，保持clippingEnabled=false与原SDK层级/生命周期；没有新增WindowContainer、手动接管Window或修改SDK源码。[Compose约束与requiredSize](https://developer.android.com/develop/ui/compose/layouts/constraints-modifiers)说明普通尺寸受父约束影响、requiredSize可指定确切尺寸，本轮核对同版SDK的modifier顺序后实施。

选框手柄按可见方块命中，半宽4dp；边线只在1dp范围命中，覆盖手柄之间的真实细边。最近手柄优先使小选区的八个点仍可区分；框外临近空白不调整大小，内部临近边框但未命中线/手柄时仍移动整个选区。文字缩放/旋转手柄热区同步收紧到6dp。WindowScreenshot的Activity事件先减root.getLocationInWindow，再减内容边界，修正内容居中偏移时显示与鼠标坐标不一致；归一化去重、失焦取消、双击输出和文字拖动保持原责任。

Debug构建、模块边界与窗口模块138项JVM测试通过，0失败；新增/更新几何回归覆盖左右越界、窄窗不压缩、左端不随选区宽度改变、细边命中和可见手柄外的空白拒绝。最终Debug APK SHA-256为7b1a95f967542621227f29c51c54dda76014032d7f034d80c35406c37761dc88，保留数据覆盖安装，定向检查前后安装摘要一致。前节截图/贴图及共享63项回归保持其原APK范围，本轮未运行演示素材、完整共享矩阵或Android Release。

最终真机使用一个正常Guest启动链的自有空白foot，缩到640×400内容区域。200×200选区左沿为30px，源内容Window原点为24px；浮层实际原生根1192×112px，左端-58px、上沿320px，左端与选区实际左沿相差112px=56dp，左右均越过窄父窗。原生Window属性宽也为1192px，非仅绘制超宽子控件；将选区右沿230→250使宽200→220，浮层左端仍为-58px。

实际Window PixelCopy中(30,130)蓝边为RGBA(52,140,242,255)，框外(12,180)为灰色(16,16,16,255)，框内(44,180)为原亮度(36,36,36,255)。从框外临近边线和角点拖动，选区不变；从框内靠边处拖6px，选区左端30→36而宽保持200；居中拖20×10，整体平移且尺寸不变。拖实际细左边和左上手柄分别把宽200→190、宽高200→190，再反向恢复，实际可见蓝边与合成指针位置一致。

越过父窗右沿的文字添加按钮经原生弹层触摸分发成功，输入固定SpatialStudio后进入画面；Esc结束编辑且原生浮层rootId从附着根集合移除。之后同窗重新框选，双击仍输出560×320 PNG，SHA-256为b4d4b682aacce33c7fa232b89bf4a83a9633961316f66edeb21aa4c03bf1134a；没有将命中收紧扩大为取消内部移动或更改复制规则。最终只关闭本轮稳定ID的自有窗口，捕获缓存及本地临时源码/制品逐项清理，当前测试复制PNG按原产品缓存寿命保留以维持有效URI，用户文件、窗口和设置保留。

诊断中的框选失焦取消、会话启动前置未就绪、原尺寸上限和坐标偏移均未记为通过；修正后只重验受影响范围，所有轮次最多一个自有源窗并在同窗复用宽/窄状态。用户后续确认保留内部移动已反映在最终代码和上述真机证据中。头显实体指针手感、最终光学层距、QQ原生入口与Release仍独立待验，不扩大G0～G6或应用审核。

交接核对时，另一并行工作已将设备和本地Debug更新为7b1a95f967542621227f29c51c54dda76014032d7f034d80c35406c37761dc88，未反向覆盖该包。APK内DEX确认仍包含0x29FFFFFF、Material.Thin、同层Standalone/Highlight/tooltip、setPointerHovered与唯一SidePointerHint；本轮侧栏源码未在该包生成后再改。随后仅从正常应用中心打开一个空播放器，在该当前包完成6项复核：鼠标展开单收纳窗、薄白色调alpha、无箭头列、锁/键盘逐项唯一匹配提示、移出隐藏提示并收回；自有空播放器已关闭，未加载媒体。前述13项仍严格归cab677版，当前7b1a版不冒记重复完整矩阵；原生眼手和玻璃光学观感继续待验。

## 侧栏单窗口基础重写

2026-10-30用户明确要求收起时真实附属窗口仅覆盖箭头，移入后才放大，避免遮挡相邻应用；展开区域必须包含箭头区域，左侧移出不能因碰到另一块箭头区域重新展开；按钮和悬停圆环只允许在完全展开后交互/出现。先前固定最大画布加原生裁切版虽曾收到基础展开确认，随后被本轮反馈否定尺寸、左出重开及隐藏圆环，不能继续视为满足当前要求。旧版应用注入、源码分组和历史成绩不继承为本版通过。

按spatial-sdk-guideline检查项目Spatial BOM6.1.9（SpatialStudio/gradle/libs.versions.toml），联网读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[Augment说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_augment.md)、[同版Augment API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)及[同版空间悬停API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.hover/spatial-hover-effect.html)。Augment支持Adaptive内容尺寸；标准Subwindow保持父窗高度，不适合此紧凑入口。原生hover在系统进程执行，应用不能观察其状态，裁切声明不能改成应用可消费的真实布局回调。项目没有.pico-env.json；全局知识库6.1与BOM主次版本相同，仅作为检索线索，以同版公开API及编译核对为准。根doctor仍有已知Linux Primer误报，加载项目工具链后的knowledge doctor实际SUCCESS，MCP查询已返回Adaptive/hover相关索引；没有修改SDK或另装工具链。

当前保留同一个透明、不抢焦点的Augment，明确WindowSizeBehaviors.Adaptive：收起真实24×40dp，指针移入立即扩为64dp宽和自然高度（每按钮48dp、间距8dp、上下各8dp）。CenterLeft配合主窗右侧中点锚点保持左边和纵向中心不变，收起矩形完整包含在展开矩形内。真实窗口仅在展开开始、收回结束各改一次尺寸，内部以220ms非弹簧动画完成箭头左移淡出、按钮从左淡入和反向收回，不逐帧重配系统窗口，也不保留常驻最大画布。内容超出收起裁切时明确按左侧居中放置，不使用requiredSize的隐式水平居中偏移。

按钮交互同时要求真实内容已测量为展开大小、动画值为1且动画已结束；条件不满足时，Compose树中没有按钮点击层、原生hover Trigger或圆环。退出立即移除它们，收回动画结束才缩小窗口；进入动画前按下、到位后松开也不能触发。每个按钮只使用自己的原生Trigger/Responder组，整栏不再有祖先原生hover组；圆环180ms渐显和94%→100%缩放、1.5dp白/蓝描边，无填充和提示。布局展开依据实际指针事件，被动目光不触发真实尺寸变化；没有读取目光或通过隐藏View alpha推导系统状态。真实IME端点继续按原所有者附着/解除。

目标为PICO Swan、固件build 6.2.0；最终Debug构建、269项JVM（app128、窗口141，0失败）、模块边界及本轮三个相关源文件的样式检查通过。第一次样式调用只扫描面板文件，缺少外层PicoTheme及共享色值；全模块扫描又包含无关现存错误，均不记通过。按实际组合扫描NativeWindowSidePanel、WindowSideControls和SideControlShortcut后为0错误/0警告，普通白色#FFFFFF和激活蓝色#409CFF保持既有应用色值，未覆盖PicoTheme原生ColorScheme。APK SHA-256为7b800ed361fb023de69e5ac8322833ff97d843f131399628cd8890aa52c465b7，保留数据安装并核对设备安装摘要；使用现有testing供给和默认客户端selection，没有修改供给。Android Release不在本轮。

本轮不运行完整矩阵，不截图；正常应用中心入口仅打开一个自有空播放器，不加载用户媒体或文件。最终Debug对这个根执行side_panel_transition，经真实Android鼠标hover/press分发和异步根布局采样取得11项通过：收起48×80px即24×40dp、收起禁点、窗口先扩为128×240px再启用按钮、完全展开才ready、早按晚放不触发、到位后鼠标点击实际切换锁、恢复原锁状态、退出立即禁点、收回后真实恢复48×80px、左侧外部移动不重开。展开及收回过程中只观测到小/大两种实际根尺寸；圆环是否创建由同一ready条件控制，但Android根采样不能证明系统进程里的圆环观感。专项后只关闭本轮自有播放器，未清数据或更改键盘偏好。实体鼠标连续移入/移出、最终相邻应用遮挡和独立原生圆环动画仍待头显确认，不扩大G0～G6或应用审核。

复现使用项目Debug构建/安装入口；通过hand_protection_state取本轮自有窗口的唯一sidePanels.rootId，再调用side_panel_transition并检查11项checks和samples中的真实width/height。该入口只生成鼠标事件并采样根布局，不是空间光标注入、被动目光或最终光学取证；不得将direct业务回调、隐藏View或原生圆环不可观察状态写成目视通过。

### 侧栏透明底、移出防反弹与键盘开关

2026-10-30当前要求为透明底、小尺寸收起、正常移出不反弹，键盘蓝色按钮再次点击即可关闭。用户实际反馈移出后功能区会闪现；原测试只覆盖外部坐标移动，没有覆盖收回期间或缩窗后重新进入事件。源码确认旧入口在收回时仍将大窗口范围内任意Enter/Move改成展开目标，能反向驱动同一个动画；这属于应用交互控制缺口，不将原11项结果扩大为完整动画通过。透明背景保持，未增加系统材质、填充或新空间窗口。

新增SidePanelHoverGate：收回期间不接受重新展开；收起布局到位后忽略单独Enter、静止及旧时间的移动，仅新的实际鼠标移动到箭头可重开。悬停历史按同一左边/纵向中心锚点比较位置，窗口从48×80px改为128×240px不会被当成鼠标移动。首轮门控专项的前12项通过，但再次移入没有打开，故没有将该版记为完成；恢复入口改为比较连续悬停样本，补充中心锚点在尺寸变化时的坐标不变及真实水平/垂直移动测试。收回结束先留出完全隐藏的绘制帧，再缩小实际根，避免缩窗与最后一帧隐藏争用同一帧。按钮/圆环仍只在展开完全到位后挂载，真实小尺寸和业务状态约定保留。

键盘按钮由统一WindowSideControls通过rememberUpdatedState读取最新实际expanded状态选择打开/关闭，由LinuxContainerActivity及HostPcKeyboardController各自执行所属窗口的IME操作。Linux取消待焦点恢复的打开请求、释放PC修饰键，hideIme递增请求epoch使旧post不能重新show；Host取消showRequested及截止时间、释放修饰键，再通过当前编辑端点隐藏IME。Linux在show请求后又建立连接的时序已从日志观察到，按[Android官方可见性前提](https://developer.android.com/develop/ui/views/touch-and-input/keyboard-input/visibility)，仅为尚未完成的显式打开在连接就绪后补一次show；关闭、失焦及旧连接均会退役这次请求。两条关闭路径均保留编辑焦点及全功能模式，不自行把状态改成未打开；实际WindowInsets/连接状态继续决定蓝白图标，辅助描述随状态切换为打开/关闭。

目标PICO Swan、固件6.2.0、Spatial BOM6.1.9、Debug；构建、窗口模块150项JVM（新增9项）、模块边界及相关三文件样式检查0错误/0警告。最终APK SHA-256=c68d391b1323bc67b83b6a63491f71eb31aa12cadfb12df9ee31e57e4c86adaa，保留数据安装；采用现有testing供给及默认selection，没有修改发布配置。未运行完整矩阵、截图或Android Release。

最终正常应用中心入口的自有空播放器通过13项侧栏专项：包括原11项、收回中注入Enter/Move不反向、缩窗后Enter与静止Move不重开、再次实际移动到箭头能够打开。此证据为真实Android事件分发及异步根布局采样，不能冒充实体空间鼠标或最终光学动画。相同窗口另通过7项Host键盘检查：真实全功能连接/蓝色状态、蓝色按钮关闭并恢复白色、无延迟重新打开、白色按钮可重开、外部关闭恢复白色及小根保留；关闭后真实编辑端点仍聚焦且连接存活。Linux自有foot通过8项：正常入口/有效内容Surface、白色按钮打开/变蓝、真实IME可见且连接存在、蓝色按钮关闭/保留编辑焦点及全功能模式、无延迟重开、白色重开、外部关闭同步和小根保留。首轮窗口焦点晚于打开等待期限，随后发现连接就绪时序和关闭点击取证缺口，均未计通过；最终补齐实时回调与合成事件的屏幕/窗口坐标，实际完成上述复验，不将各个改动单独扩大成已隔离的因果证明。

两个正常入口串行复核，单个自有窗口内完成开关状态，不加载媒体或用户文件；结束后只关闭本轮自有窗口，键盘偏好保持full，未清应用数据。13项侧栏与两条键盘专项不替代实体鼠标连续操作、最终光学动画、相邻应用遮挡或原生圆环观感；这些仍待头显确认，不扩大G0～G6或应用审核。

### 侧栏箭头与缩窗帧提交

2026-10-30用户再次指出移出工具栏时箭头会突然放大弹动。前版c68d391b1323bc67b83b6a63491f71eb31aa12cadfb12df9ee31e57e4c86adaa的13项事件/根布局专项仍只证明各自范围，不能把视觉问题记为已解决。源码确认箭头使用alpha=1-progress，功能区收回到progress=0时箭头已完全可见，真实根却仍为大尺寸；此前withFrameNanos等待只隐藏了功能区，没有隔离箭头或取得缓冲提交回执。用户现象与窗口尺寸/画面交接错配相符，但未取得最终光学帧，不将PICO缓冲缩放机制记为已隔离的根因。

保持同一个Adaptive Augment、透明底及固定左边/纵向中心。箭头独立使用固定24×40dp和单独alpha/水平位移动画，不执行scale。展开先80ms淡出箭头，提交全透明小尺寸帧后扩窗；实际大根布局及透明大帧提交后，功能区220ms展开，到位后才挂载按钮/圆环。收回保持箭头透明，功能区220ms隐藏后等透明大帧提交，再恢复24×40dp真实根；透明小帧提交后才120ms淡入箭头。尺寸变化期间两个区域均透明，不将可见箭头带过大小窗口交接；小尺寸、按键禁点、重新移入及键盘开关保留。

依据[Android公开frame-commit API](https://developer.android.com/reference/android/view/ViewTreeObserver#registerFrameCommitCallback(java.lang.Runnable))，提交回调在内容已绘制并进入swap chain后触发；它不保证最终显示已经发生。SidePanelFrameCommit在精确附属根的匹配实际宽高绘制中注册回调，硬件端点不可用或根退出则取消等待，未退回软件显示路径。取消和detach经缓存的所属UI Handler移除OnDraw/commit/attach监听，避免已脱离View的post队列延后清理；旧回执不能推进新窗口。withFrameNanos仅用于让Compose应用透明状态，不冒充提交完成，也不添加固定延时或截图取证。该API自Android29提供，与本项目Android36/Spatial BOM6.1.9兼容并已编译、真机调用。

最终Debug APK SHA-256=3ee244a52d5a97a75b4a0b9ff4660fac6a8602f1376a35f0956d161aabc50527，保留数据安装，设备安装摘要一致；窗口模块150项JVM、模块边界和相关三文件样式检查0错误/0警告。正常应用中心入口的一个自有空播放器完成18项专项（前13项加5项帧交接检查），81个异步样本只出现48×80px与128×240px两种真实根；两次开合收到8次实际硬件帧提交回执，hardwareAccelerated=true。新增检查覆盖扩窗前箭头已透明、大帧提交后才启用按钮、缩窗前透明帧已提交、小帧提交后才显示箭头，以及所有样本中箭头alpha>0时根均为48×80px。按钮早按晚放拒绝、到位点击、收回重入防反向及新移动重开仍通过；只关闭自有窗口，未加载媒体/用户文件或清应用数据。

本轮未运行完整矩阵、截图或Android Release。以上是目标设备Android绘制提交、应用alpha与根布局证据，不等于最终PICO空间合成或头显光学像素；箭头放大弹动、相邻遮挡和独立原生圆环的最终观感仍需用户实际确认，不扩大G0～G6或原应用审核。键盘业务未在本轮修改，其先前Linux8项/Host7项开关证据按原版本范围保留。

## 截图尺寸提示覆盖吸附、拖拽与编辑

2026-10-29，用户反馈只有整窗选中预览能看到尺寸，要求任意大小、手动框选过程中及自动吸附预览均显示；样式为选区左上方的独立SDK浮层、半透明黑底白字与直角。原实现只在SelectionView.onDraw绘制宽×高，确认后切换ScreenshotEditor便没有尺寸组件；不是只允许整窗尺寸，而是缺少跨状态的共享显示。停止线为整窗/局部吸附、拖拽/编辑尺寸更新、真实浮层样式、无焦点/输入干扰和输出不包含该浮层。

固定Spatial BOM6.1.9，复用既有SpatialPopup；[官方同版API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)支持cornerRadius与disableMaterialBackground，样式设置为0dp圆角、关闭材质底、RGBA黑色alpha179及白色13sp文字。文本实测宽度加内边距决定独立根尺寸，requiredSize设置在SpatialPopup外层，允许越过父窗边界。锚点为内容Window原点加选区左沿，上方留4dp间距，不按父窗翻转或只对整窗生效。PopupProperties明确NOT_FOCUSABLE、NOT_TOUCHABLE、LAYOUT_NO_LIMITS并继承安全策略，不建立新的Guest会话或WindowContainer。

吸附候选area改为Compose可观察状态，编辑继续读同一可观察crop；两种状态共用ScreenshotSizeBadge与原始像素坐标，移除旧Canvas内文字。弱根引用按精确overlay所有者附着/解除，旧所有者不能覆盖后续截图；取消、尺寸变化和销毁与编辑控制栏共同结束。Debug仅新增所属窗口的尺寸根元数据与原生Window PixelCopy，不暴露文件或输入正文，Release不包含该检查入口。

Debug构建、模块边界及268项相关JVM测试通过（窗口140、app128，0失败）；定位测试覆盖整窗上方负坐标、任意非零原点及内容大小变化时左端/底沿不漂移。最终Debug保留数据安装，APK SHA-256为1f682c49178b029ee7978b477374463bc55b71c9adafdc8b82bbbd848485ce61，以下两段专项在同一安装摘要完成，检查前后版本一致；没有Android Release或完整共享矩阵结论。

首段正常Guest启动链的自有foot只绘制固定ANSI色块，不打开图片/视频。实际OpenCV候选含421×170内框、844×395外框及2148×1200整窗；整窗和局部自动吸附的独立尺寸根均显示，内框位置(299,232)与选区原点/上方间距相符。手动拖动尚未释放时显示600×400，原生PixelCopy为145×50，四角均RGBA(0,0,0,179)，429个白色高不透明度像素；确认后编辑阶段的浮层图像逐像素保持一致。原生flags同时具有NOT_TOUCHABLE和NOT_FOCUSABLE，选择阶段没有因显示尺寸浮层而取消。

首轮跨多次ADB调用调整尺寸时，实际选区为664×400、左上(153,122)，未达到预设660×460的固定手势断言，因此没有将该手势记通过；当时尺寸根的数值与锚点仍与实际选区一致，不据此推断输入干扰的具体来源。后续只复验尺寸变更、输出和清理：另一自有空白foot以一次主线程事件序列把600×400调整为24×24。尺寸浮层从145×50缩为117×50，锚点(680,422)对应选区(656,456)加内容原点(24,24)并上移高度与4dp间距；四角仍alpha179，白色像素284，证明真实文字与宽度同步更新，而非只修改状态字段。

通过实际复制按钮输出24×24 PNG，SHA-256为f5e45507a9d7811691ed57e12ad7d7975d0b78c06a6c2de6b97865c5c9a04cee，RGBA逐像素等于原始Surface对应裁切，尺寸提示和控制栏未写入图像。输出后两者的原生rootId均从附着根集合消失，源窗继续存在，随后仅按各自稳定ID关闭本轮窗口。捕获缓存与临时脚本清理，当前复制PNG按既有缓存寿命保留以维持有效URI，原用户文件、应用与设置保留。头显实体操作/最终光学观感、QQ原生入口、G0～G6和应用审核不扩大。

## 截图提示气泡层级、越界与画面内文字输入

2026-10-29，用户要求编辑按钮的悬停提示高于截图选框、只使用必要的前景层距，并跟随越界按钮而不夹在父窗内；随后要求文字直接在选区落点输入，不能向工具栏插入输入行。目标为PICO Swan、PICO OS6.2.0、Android16，保持单PRoot/Smithay，仅使用Debug；停止线为左右提示定位及真实原生层级、输入与确认时工具栏稳定、已有文字变换保留和PNG输出。

固定Spatial BOM6.1.9，按[官方SpatialPopup API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)复用既有SDK空间浮层。移除Android tooltipText，以Editor所有的单一延迟悬停状态驱动工具栏的同级SpatialPopup，未嵌套浮层或增加z偏移。提示按按钮真实Window坐标水平居中、上方留4dp，requiredSize放在Popup自身，不使用父窗宽度夹紧；NOT_FOCUSABLE/NOT_TOUCHABLE/LAYOUT_NO_LIMITS及继承安全策略保留。按钮切换、点击、失焦、导出及销毁清理提示。原生ISpaceWindowAttributes.getSpaceLayerDepth实测源窗为0、工具栏与提示均为32；这是固件的层级数值，不将其解释为32dp或固定米数，最终光学层距仍由头显体验确认。

文字按钮只选择文字工具，在选区点击后直接向原ScreenshotEditor添加EditText，工具栏不再包含文字输入行，始终不抢键盘焦点。Enter或点击图像空白提交，导出也提交当前输入；已有文字原位输入时保留缩放与旋转，临时隐藏旧文字避免重复绘制，确认后恢复。输入控件不进入PhotoEditor导出树，最终文字继续交给PhotoEditor和原撤销历史；输入与确认使用相同字形起点，不重建截图或标注。

Debug构建、模块边界及270项相关JVM通过（窗口142、app128，0失败），最终APK SHA-256为0decbdec25bdc853250bdf668560f7e11b09aa8a231164a2d38f09a416d108ca，保留数据安装。首轮后台直接启动Linux被ForegroundServiceStartNotAllowedException拒绝，改用正常前台入口后启动成功；测试夹具的跨窗鼠标事件补齐raw/window坐标关系，文字夹具移除同一主线程内重复点击文字工具造成的延迟空稿提交。未把这些夹具失败解释为用户操作或产品通过；文字测试另一次等待错误地要求已移除控件仍有宽度，按实际状态修正后只补导出路径，已通过项目未重复。

同一最终摘要的640×400自有空白foot中，84×50原生提示左侧x=-74、右侧x=742，均在父窗之外并保持按钮锚点，白色字形像素228；旧Android tooltipText计数为0。切换目标只保留当前提示，点击后旧提示根从附着集合消失，编辑稿保留。最终定位检查使用实际按钮长按触发同一提示，前一Debug摘要另有鼠标悬停延迟显示及移开销毁证据；不将长按检查写成最终实体鼠标悬停验收。

文字在图像点(200,180)出现440×72原生输入框，工具栏始终为(-88,440)、1192×208，图像内输入有1756个红色字形像素；Enter确认前后的红色字形位置逐像素重合，交并比1.0。通过真实旋转手柄的一次原子手势转至90°，原位再次编辑、确认后仍为单个文字对象且保持90°与工具栏位置。补验复制输出640×320 PNG，1754个红色字形像素，SHA-256为4cb604359c87140d225b69f67da49c719b53b37dc5ef74c6465b6da246023e09；输出后编辑器、提示和尺寸根均不再报告附着。各段只串行打开自有空白窗口，未打开图片/视频，结束按稳定ID关闭本轮窗口并精确清理原生抓图缓存；复制PNG按既有URI寿命保留。

临时测试脚本与SDK反编译缓存清理，产品与文档未提交。实体键鼠/IME手感、头显最终层距、QQ原生入口、完整共享矩阵、G0～G6及Android Release不在本轮通过范围。

## 截图导出响应与空间另存为

2026-10-30，用户反馈复制/保存完成提示慢，要求选择目录及文件名，并明确保存面板应使用与内置播放器文件选择同类的SDK空间浮层，显示在编辑控制栏前方。目标为PICO Swan、PICO OS6.2.0、Android16/API36、Spatial BOM6.1.9；保持单PRoot/Smithay与GPU路径，只构建Debug。停止线为原窗存活、真实PNG、取消保留稿、同名替换确认、贴图共用及原生层级/尺寸，不重复完整共享矩阵。

导出沿用PhotoEditor公开View树直接绘入最终选区尺寸Bitmap，保留原始像素和标注，移除整窗中间Bitmap；现有界面没有滤镜入口。PNG在worker直接写入有界文件，复制时才读取字节。完成消息改为独立、不可触摸且不抢焦点的短暂SDK提示，同一窗口替换旧消息，避免系统Toast队列。基线摘要fdba6de06ba93c2a743085ca1a0080e20ce6e1a11124267c3d7c9ebe964cbb36的自有空白窗中，600×400复制39ms、2148×1200复制216ms，未复现数秒等待；改进摘要8365b66832ac0d6f1679a1b47aa7d04a34484391706ac386374629a60cf2fe35分别130/253ms，裁切绘制10→1ms、17→12ms，整窗完成后68ms提示附着。样本不足以证明总耗时下降，不将这些数字视为用户原场景性能修复。

保存现复用播放器路径栏、目录行、按钮及深色浮窗样式，在原Activity内选择Linux主目录或实际已挂载共享存储及PNG文件名；不启动系统文件管理器、不另建WindowContainer。准备PNG与用户选择并行，后台写入前重查授权根、目录及目标，拒绝文件名改目录和符号链接越界；目标目录内暂存后原子替换，同名先明确确认。取消保留编辑稿，已接受的写入仅持有应用Context与缓存，不依赖源Activity对象；路径/文件名不进入诊断。贴图Ctrl+S复用同一控制器，原始PNG保持不变。4项新增文件浏览单测覆盖真实home/共享、越界、符号链接及既有PNG不被提前改写。

用户报告的打开应用即闪退确为本轮新增回归。故障Debug摘要8535e9e9bde0a490a20879239f242d19110cc6b9079bad3dbaa51d29b2643e89的crash buffer显示LinuxContainerActivity与MediaPlayerActivity在构造ScreenshotSave时，经ScreenshotSaveBrowser读取filesDir，Context尚未attach而抛NPE，导致宿主进程退出。责任在共享截图控制器初始化，已将浏览器改为lazy，初始路径为不访问Context的逻辑路径；没有按应用名绕过。修复摘要9facc233cad6ffed71f4f59a9a6b611851cdef98c38223d00ea4b7d65186b500已通过正常应用中心空播放器、Linux应用和贴图实际打开，原窗口关闭问题不能归因为用户操作。早先系统DocumentsUI方案已经移除。

该修复摘要还通过实际保存面板的路径/文件名输入、Esc取消保留标注、同名提示取消不改文件及确认替换、贴图保存PNG逐像素一致。自有600×400红框PNG有3036个红色像素，SHA-256为6a39acef8d3ff2ac9a38b881fed1ad2aa8b8643c66517324c91d8f73e1af836f；源Surface及测试前已有窗口全程保持。保存浮层960×880，但当时与控制栏同为原生深度32，随后按用户要求提高。

[官方同版SpatialPopup API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)提供固定空间前景浮窗，未暴露层级参数；核对固定6.1.9制品的实现，设计层SpatialPopup使用foundation的SpatialDialogAsPopup及Level23，而BasicAlertDialog使用Level3。普通BasicAlertDialog虽得到深度64，在688×448小贴图上原生根被父窗裁成688×448、按钮不可见，该方案未记通过且未保留。最终直接复用SDK同一SpatialDialogAsPopup机制并指定Level3、原popup动画/材质与no-limits属性，内容固定480×440dp，不追加z位移。internal API依赖固定SDK版本与本模块既有可见性约定，升级必须重验。层级32/64是固件数值，不解释成dp或固定物理距离；本轮未取得可用知识图谱查询，依据同版API、制品与真机事实。

最终Debug摘要45eb45954967bd56da93aebb4560bf8d695945527369afb73389c2ccd693ca34，270项相关JVM（窗口142、app128）、模块边界和新增保存面板样式检查通过；同签覆盖安装，未卸载或清除rootfs/home。最终仅一轮自有空白foot与其贴图专项，检查前后设备APK摘要一致：控制栏原生深度32、保存窗64；普通源窗和688×448小贴图的保存根均960×880，完整按钮可交互；两者实际保存的600×400红框PNG字节相同，摘要同上。贴图保存后继续存活，Esc仅取消保存、保留贴图；源Surface及所有测试前已有窗口全程保持。该轮没有打开演示图片/视频，结束只关闭自建源窗/贴图、删除自建保存目录和临时验证工具。

原窗口闪退、保存路由及最终层级/小窗尺寸的原故障已复验；用户原有复杂内容下的等待、实体键鼠/IME体验和头显最终层距仍待体验确认。未重跑完整共享矩阵，G0～G6、应用审核及Android Release不扩大。


## Zotero PDF滚动性能诊断

2026-10-30，用户报告Zotero内置PDF阅读器经手柄或侧边拖动滚动明显卡顿；当时包数据库记录10.0.6-1，但没有同步核对运行资源，后续发现内置更新可令程序版本与包记录分离，因此该性能采样不绑定为官方10.0.6的版本结论。本轮为PICO Swan、PICO OS6.2.0、Android16/API36、工程BOM6.1.9及6.1语料线；两轮有效采样的Debug APK SHA-256均为c286d20a4763b932fa9be58976ad3bde323abccb3ac35114f64900cb31b15248。复用同一进程、同一PDF和单PRoot/Smithay，不重启应用、不换装APK、不清数据、不改profile、保护配置或默认渲染器，Android Release不在范围。

问题与停止线：区分应用产帧CPU、PRoot停点、宿主处理及PICO合成等待；完整矩阵0次、自建应用窗口0个。第一次采样没有恢复目标前台，虽接收输入但没有实际PDF出帧，只作为无效复现记录，不用于卡顿归因。通过现有正常restore入口恢复同一窗口后，手柄等价拖动已实际产生持续新帧，随后只做原尺寸与缩小尺寸各一次30秒对照；首轮工具配置缺少write_into_file时尚未发送手势，补齐后执行，没有将工具失败当作应用故障。两个有效用例各10段固定拖动，经既有Debug drag_scroll_gesture从Activity输入路径发送，每段8步、间隔60ms；面积对照的位移随窗口尺寸调整，不改产品输入倍率。

| 同轨迹统计 | 原窗口2059×1350 | 实际缩小1159×730 |
|---|---:|---:|
| 轨迹时长 | 29.977秒 | 29.977秒 |
| 轨迹内frame_presented数 | 333 | 876 |
| 连续相邻帧区间样本数 | 330 | 873 |
| 出帧间隔中位/P95 | 80/87ms | 25/37ms |
| 区间内Renderer CPU运行中位/P95 | 76.286/80.895ms | 22.521/27.805ms |
| 区间内SwComposite CPU运行中位 | 10.930ms | 2.723ms |
| 区间内Renderer等待CPU中位/P95 | 3.138/5.655ms | 0.979/2.247ms |
| 区间内Renderer ptrace停止中位/P95 | 0.052/0.165ms | 0.091/0.719ms |
| 宿主收到帧后的处理中位/P95 | 6.857/10.109ms | 2.883/3.876ms |
| 实际Buffer路径 | 全部L0 | 全部L0 |

相邻帧区间按实际frame_presented的毫秒墙钟，经同轨迹REALTIME/BOOTTIME快照映射至纳秒时轴，与thread_state取交集；只统计0～200ms的连续区间，排除两个手势间的静止长间隔，不把整个30秒帧数直接换算为连续滚动帧率。线程及阶段可流水并行，上表各项不能相加为一帧总延迟。原尺寸内容更新的典型间隔约等于12.5次/秒，缩小后约40次/秒；这不是头显显示刷新率或到光子的延迟。像素量降至30.44%，Renderer实际CPU运行降至29.52%，出帧间隔降至31.25%；软件合成与宿主成本同时下降。请求1029×675时客户端约束实际落在1159×730，按真实尺寸比较，结束已核实恢复2059×1350。

原尺寸轨迹中，Zotero Renderer线程2380/utid893实际运行21.1045秒、Runnable合计1.0293秒、ptrace停止25.08ms；PRoot主线程运行1.1406秒，Zotero主线程实际运行2.7213秒，Android主线程仅57.12ms。Renderer单次Runnable最大1.910ms，区间耗时主要是实际运行，未见长时间等CPU或ptrace停止主导；这不等于无PRoot净成本为零。缩小后PRoot CPU总量升至1.5202秒而内容间隔显著下降，也不支持把原问题主要归于停点数量。Host、PRoot和Guest当时均在top-app、允许CPU0～5；未改变亲和性或调度组，CPU0～5缺少有效频率轨迹，不作温度/降频排除。

宿主Rust合成线程为2203/utid36，原尺寸eglSwapBuffers平均约0.12ms、最大5.21ms；关键线程仅4次零时长异步Binder记录，没有已观测的同步Binder阻塞。Runtime Eng-Render的markSubmitFrame有2157个间隔，平均13.889ms、最大19.485ms，不能解释Zotero内容80ms的典型间隔；没有把其它应用的SpatialFrameCallback当成Zotero帧。未观测到与该绘制链建立依赖的GC/STW/reclaim或音频异常，不从缺少未插桩Gecko数据推导这些机制在所有场景均不存在。

当前最强结论是应用侧CPU像素绘制吞吐主导卡顿，软件WebRender为最符合证据的具体路径。两侧均实际L0，Zotero存在SwComposite，主进程映射没有EGL、GL、Vulkan或Mesa驱动，唯一相关DSO为libxul；Socket子进程亦未加载图形驱动。进程正常继承MOZ_ENABLE_WAYLAND=1、GDK_BACKEND=wayland、MESA_LOADER_DRIVER_OVERRIDE=zink，没有LIBGL_ALWAYS_SOFTWARE等强制软件覆盖，用户图形偏好白名单亦未发现覆盖。不能仅凭Zink环境已设置就认为Zotero用了GPU，也不能据此认定Zotero在正常硬件加速Linux上天生同样慢；软件回退的具体触发条件、内部最热函数及现有权限下是否可恢复硬件后端仍未证明。

调研依据为当前官方ARM64包application.ini声明的Gecko140范围、[Gecko ESR140 RenderCompositor选择逻辑](https://raw.githubusercontent.com/mozilla/gecko-dev/esr140/gfx/webrender_bindings/RenderCompositor.cpp)、[SWGL实现](https://raw.githubusercontent.com/mozilla/gecko-dev/esr140/gfx/webrender_bindings/RenderCompositorSWGL.cpp)、[Perfetto调度取证](https://perfetto.dev/docs/data-sources/cpu-scheduling)及[官方PICO瓶颈排查](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_性能与调试_排查常见性能瓶颈与问题.md)。官方中文llms.txt及相关页已通过HTTPS核对，其“先确保窗口焦点、区分应用与空间引擎”的要求用于采样前提，不将官方一般机制冒充当前GPU故障证据。

工具与证据边界：PICO CLI0.6.1/Profiler0.2.1环境检查报告未配置PICO_HOME、未识别全局SDK、Plugin/Editor/Emulator未配置及Trace Processor缺失；项目ADB仍可用，未运行安装SDK或环境repair。仅在项目工具目录取得官方固定Perfetto v53.0二进制并校验SHA-256 ad41bda12a862bc6ad560d3bc99d9381c34a28bd5fec8e9a94f6fb1d1380ad60，所有设备命令经过scripts/adb-linux.sh。自动Spatial诊断缺少OpenXRClientSpatialDetailFrameTime表，因此正常SQL经pico-cli现有会话查询，并单独记录现场PID/TID与手工probe；CLI整数纳秒字段存在截断，已用SQL CAST为TEXT读取后校对边界，没有使用截断值。FrameTimeline有190条解析提示，相关指标未使用；未见ftrace overrun/lost，末尾未flush提示保留。raw_syscalls未出现在实际轨迹中，不编造调用编号分布；此前真机simpleperf受perf_harden限制的事实已复用，未更改系统保护。PerformanceKB未暴露，不宣称知识库交叉核验或完整Spatial/GPU结论。

两轮有效轨迹SHA-256、命令与脱敏计时、SQL结果、三主题分析、路由状态及HTML报告保留在项目忽略的诊断目录；原尺寸轨迹SHA-256为9f7635b146c5345e392972b7cf242b4ea21e70d5e059ac3c6111df7a497f313d，缩小轨迹为1653dcc20d5c21e7511078bf70c1f1b7768ea6e11f30b66f8e643cb15e737438。临时查看图及设备截图缓存已精确删除，未保留PDF正文、资料库、账户或输入正文；原用户窗口与数据保持。下一项有判别力的测量是通过Zotero公开开发工具只读取得GfxInfo的compositor/features/decisionLog，以区分默认软件策略、驱动识别或实际初始化失败，再决定由共享图形环境还是应用自身承担修复。本轮未实施产品性能修复，问题保持待定位，不改变G0～G6或应用审核状态。


## Zotero设置窗父关系迟到

2026-10-30，用户报告Zotero经编辑→设置先独立显示（原包记录10.0.6-1，运行资源版本边界见后续更新漂移记录），约几十秒后才合入主窗。最初诊断复用已有Debug原故障日志；用户随后授权修复，本节后续记录实施、供给与原入口复验。设备与上一节相同，应用审核及Android Release范围不变。

| 原故障事件 | UTC时间 | 含义 |
|---|---|---|
| 设置顶层创建 | 04:18:40.329 | 新建xdg_toplevel |
| 独立容器已打开 | 04:18:40.347 | 此时尚无协议父关系 |
| 设置窗映射 | 04:18:40.396 | 已独立呈现 |
| 主窗变为不可见 | 04:19:10.341907～.342 | PICO状态回调触发visibility与suspension更新 |
| 父关系到达/子窗定位 | 04:19:10.344～.345 | 准确父WindowId第一次出现 |
| 父内迁移完成 | 04:19:10.348 | presentation_migrated，embedded=true |
| 独立容器退役 | 04:19:10.3526 | 没有销毁Guest窗口 |
| 原独立Activity销毁 | 04:19:10.6994 | 宿主端点正常退役完成 |

已验证事实：映射至父关系约29.95秒，父关系收到后约4毫秒完成迁移、约8毫秒发出独立容器退役。不能把这30秒描述成宿主合并算法耗时，也不能把该现象归入前节CPU滚动绘制瓶颈。当前共享策略只有精确xdg_toplevel.set_parent才允许父内合成；缺少关系时独立显示符合现有合同，不能用PID、appId、标题、时间或尺寸猜父窗口。

固定官方10.0.6 ARM64包app/omni.ja的utilities_internal.js中，openPreferences已持有mainWindow并调用mainWindow.openDialog，但features只有chrome,titlebar,centerscreen,resizable=yes，未声明dependent。platform.ini将运行时固定为Gecko140.17.0、SourceStamp bd396a1cf6b78bbba84520688be5dc9118e6bf4f。[该提交的nsAppShellService.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/xpfe/appshell/nsAppShellService.cpp)仅当CHROME_DEPENDENT存在时把调用方作为原生父窗口；[AppWindow.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/xpfe/appshell/AppWindow.cpp)再把父widget交给[nsWindow.cpp](https://hg.mozilla.org/releases/mozilla-esr140/raw-file/bd396a1cf6b78bbba84520688be5dc9118e6bf4f/widget/gtk/nsWindow.cpp)，GTK Dialog有父widget时才设置transient_for。因此JavaScript有opener不等于Wayland已声明父关系；这是创建阶段未取得预期归属的明确源码依据。

[GTK3.24.52的Wayland实现](https://raw.githubusercontent.com/GNOME/gtk/3.24.52/gdk/wayland/gdkwindow-wayland.c)把无transient的dialog登记为orphan，之后收到非dialog窗口的focused configure才调用update_dialogs补父关系；并非在此处存在固定30秒的合并计时器。下载的当前原始源码确有该分支，SHA-256为57510d508c3871ed00d88f21d235640418630444c31a75dbe2e69f804392ec92；同URL的网页解析缓存未包含该分支，结论采用实际HTTPS原始文件及固定版本，不采用过期网页解析内容。

另发现当前共享实现的激活状态合同缺口：new_toplevel给每个窗口初始设置Activated，SeatHandler.focus_changed只同步剪贴板焦点和日志，handle_focus/ensure_keyboard_focus亦未同步设置或清除各顶层的Activated；sync_suspension后续发送configure时保留旧值。上述原故障恰在主窗隐藏、发送suspension配置后约3毫秒出现父关系，符合GTK把旧Activated当作新focused配置后补关系的机制。但本轮未补采原始configure状态或做受控因果干预，这段“为何恰在30秒后触发”的责任链仍标为源码与时序支持的推断，不将它写成已完成真机因果证明。

| 层级 | 当前判断与后续动作 | 依据/边界 |
|---|---|---|
| 宿主限制 | 已有精确父关系迁移能力，不增加猜测合并 | 收到关系后数毫秒完成 |
| PRoot | 没有本故障路径/权限/停点失败依据，不按应用绕过 | 协议父关系最终正常到达 |
| Linux公共环境 | 保留GTK既有语义，不全局把无父dialog强挂到任意窗口 | orphan补关系依赖focused configure |
| 共享平台 | 已实现Activated随真实焦点同步，客户端实际configure通过下述回归 | 原实现固定初始Activated；原现场协议状态未独立取证 |
| 应用自身 | 由持有准确mainWindow的创建者提前声明依附关系 | 原openPreferences没有dependent，不由合成器猜父关系 |

修复必须分别验证两件事：共享层激活状态正确，且设置窗在首次映射前声明准确父窗口。只修旧Activated可能消除错误触发而仍保留独立设置窗；只改应用flags则不能替代共享激活合同修复。应采用一个有界Debug设置窗原入口复验，证明没有独立container_opened、首次映射前已有准确父关系，以及正常关闭设置不影响原主窗。本轮实现与复验状态按下述记录更新；仅源码或构建通过不能标解决。

脱敏原时序保留于忽略的诊断目录；固定Gecko三个源码文件均由上述SourceStamp原始链接读取，其SHA-256依次为7c36681dd48d1b3c81e46d8a9c60e69b8cf9e4b6f710c3539a278fd997e59304、0874c9e0e3fcaf266f1a0f06fbc30d0cb20bcdedacb396b37b34bcf8074a5163、3cb28cc448c62d4a738d3395d7248781a60fbafc11389d775d3258e7cb312d93。没有记录设置内容、账号或PDF正文；用户后续自行调整的主窗尺寸保持，不用前节采样尺寸覆盖新的用户状态。

2026-10-30修复首轮复验：Debug已同步真实键盘焦点的Activated，并经签名应用中心安装10.0.6-2；设备文件hash确认omni.ja已含dependent。05:29:26.776 UTC设置顶层仍无父创建，16毫秒后打开独立容器，未出现parent事件；该轮未通过，不标已解决。随后一次-purgecaches诊断同样独立显示，但后续核对发现原生更新器已把程序资源改成10.0.7：application.ini的Version=10.0.7、BuildID=20261029202059，omni.ja=d66db21fe8ea8db70a21540b51fe2a8fbbedf5bb237951aa9a332670f73fd5bb，与官方10.0.7归档一致，而pacman仍记录10.0.6-2；因此安装前hash不能证明这两轮打开设置时仍在运行修补资源，不能把结果作为缓存或dependent补丁失效的证据。后续临时元数据探针在写入前因原文件hash不符拒绝，未改设备资源。当前转为官方10.0.7-1锁定供给，并由Gecko包级策略把程序更新交给应用中心，另使用真实适配构建BuildID使已有10.0.7缓存自然失效。

当前修复实现：共享SeatHandler.focus_changed按回调携带的真实surface解析顶层，设置新焦点Activated并清除其它顶层，只在变化时发configure；初始顶层不伪报Activated，回调内不重取Smithay键盘锁。Zotero10.0.7-1在准确openDialog调用上增加dependent，App BuildID=20261030054256使已有资源缓存自然失效；Gecko原生DisableAppUpdate策略只交接程序更新给签名应用中心，保留同步、扩展及其它保护。版本选择提升为1.0.53，旧发布不覆盖。7497个ZIP成员仅目标JS正文变化，主程序与Gecko二进制保持官方；194项供给检查通过（7项环境跳过），更新策略路径与覆盖/链接边界另4项通过。最终Debug原入口与动态复验见下；软件路径、滚动及完整审核独立维护。

最终Debug原入口复验：已同签覆盖安装并经正常应用中心将Zotero与入口包更新为10.0.7-1/1.0.53-1。首次菜单级自动点击未命中设置，第二次菜单级键盘序列又被PICO失焦销毁popup中断，两次均没有设置顶层创建；改为同一菜单内原子发送Up/Enter后，首个实际设置顶层在06:12:51.141 UTC创建并于同一毫秒收到准确主窗父关系，06:12:51.175首次映射，父声明早于映射34毫秒；独立container_opened为0。Surface像素捕获已确认父内设置常规页，临时截图随即删除；使用设置自身Ctrl+W关闭后，仅设置顶层关闭，主窗及1085×1350尺寸保留。运行前后omni.ja、App BuildID、主ELF和更新策略摘要一致；home与文献数据库inode均保留，未卸载或清数据。随后最终共享动态回归66项全部通过，详见下述记录。

最终交付Debug APK SHA-256=1690fafc0df364aaf9203a0a2f55a90b9b1a95fba2814a6aa6c72e402199578c，清单1.0.53，实际签名供给zotero-parent-20261030-r2；Zotero合集639023268字节、SHA-256=1be3ff24b0d5bcb16bb201e5cc0df75064e9b03587f08272f8c1b4381909b329。完整build-linux Debug Gate及673项JVM通过，24个签名合集校验通过；最终一次共享回归使用`scripts/smoke-device-linux.sh --configuration Debug --apk tmp/zotero-fix/final-debug.apk --skip-install --full --quick --loop-count 1`，261.8秒、66项全部通过。新增三项直接读取客户端xdg configure：双窗初始均未激活；分别点击WinA/WinB后仅该窗Activated，另一窗状态清除。Vulkan/Turnip及OpenGL/Zink实际Mesa26.2.2 L1、确定像素、全屏两次状态切换、方向、自主resize无循环、父内单容器、popup/subsurface和正常/强制关闭均通过；末尾再核对安装APK摘要相同，自建探针窗口剩余0，原Zotero主窗保留。

本问题标已解决，P6.3-041-I04滚动与软件路径问题仍开放；旧30秒触发链的具体GTK因果仍保留源码与原时序支持的推断边界。共享既有Gate只在本轮覆盖范围回归，不据此扩大G0～G6、完整应用审核、实体手柄或头显最终体验。Android Release不在本轮范围，没有卸载、清理rootfs/home或修改账号保护。

## Zotero辅助窗口归属复查

2026-10-30，用户确认工具→插件仍作为独立空间窗口显示；此前设置入口通过及66项共享回归仅证明对应覆盖，不能当作统一辅助窗口问题已解决。当前先记录用户现场失败，不关闭用户窗口或重复开窗。固定10.0.7资源显示，该菜单调用Zotero.openInViewer，后者统一调用nsIWindowWatcher.openWindow(null, basicViewer.xhtml, null, chrome,dialog=yes,resizable,centerscreen,menubar,scrollbars, arg)，显式没有父窗口；已安装的设置入口dependent补丁不影响此路径。插件管理器并未实现提前准确父声明，不能把该失败归于用户操作或继续标统一归属已解决。

归属边界已由用户确认：主动新建的主窗口保持独立，设置、插件等明确辅助窗口合入准确父窗。共享Host已有显式父关系合成能力；PRoot没有对应失败依据。GTK最小探针能取得dialog角色，但Gecko分派时gtk_get_current_event为空，不能据此还原来源，已停止此路径并移除临时模块；没有用活动窗口、焦点、PID或时序补猜。责任放在仍持有创建上下文的Gecko运行时。

当前实现为apps/tools/gecko/SpatialWindowContext.sys.mjs共享模块，由厂商与源码构建共用的hash锁定集成器加载。仅对同时声明CHROME_OPENAS_CHROME和CHROME_OPENAS_DIALOG的窗口补CHROME_DEPENDENT；已有父对象优先，缺父时只能使用仍在分派的可信chrome事件所属窗口，经docShell.treeOwner取得原生nsIWebBrowserChrome。事件结束即失效，有界弱引用不保存输入正文；dialog=no主窗、原生取消、异常和模态性保持。Zotero10.0.7-3撤销此前菜单补丁，全部业务界面脚本与官方相同，仅公共启动入口与共享模块变化；App BuildID更新使旧缓存自然失效，包级受管更新策略保留。

主机验证已通过13项运行时边界、5项归档集成及全部200项供给检查（7项环境跳过）。隔离profile原型已证明插件/设置在首映前20/16毫秒声明父，第二主窗独立且其辅助窗归第二主窗；原型使用独立临时数据，后续设备宿主变动结束进程，不能替代最终供给正常profile验收。当前生产模块固定SHA-256=3d1bb5a3ebac0db58a8baa8dc62b152e310890f26f4afad478531b491e4f5951；签名发布及最终Debug原入口验证已完成，当前结果见本节末尾。

适用边界：这是可复用的固定Gecko运行时集成，当前由Zotero供给启用，不是自动修复所有工具包。无类型、无显式父且无有效同步事件来源的窗口仍不可推断归属；未声称任意异步窗口或所有Linux应用已解决。接口与固定版本依据见[集成说明](../../AppCenterServer/apps/zotero/patches/README.md)。

2026-10-30最终生产模块首轮复验失败：冻结Debug d8138087e78d7a6af7b8ba916c3a17cb0a101de60114940f8e8ac5122530004b及签名供给已构建，隔离资源确认使用03f09模块；Tools→Plugins实际创建独立容器，没有父关系事件。未将该包升级原用户环境，未记解决。原型与生产模块的差异集中于事件监听生命周期，正在最小取证，不覆盖已发布版本。

最小生命周期探针已直接确认生产模块失败原因：Gecko依次发installed、主窗create、domwindowopened，然后发生unload closed=false；监听因此在原界面就绪前被删除，后续插件创建contexts=0。修复使用nsIWindowWatcher标准domwindowclosed通知退役监听，不在初始文档unload清理；新增初始导航与实际关窗两项回归，13项运行时边界及200项供给检查通过（7项环境跳过）。固定nsIWindowWatcher.idl明确通知主题为domwindowopened/domwindowclosed。

修正模块3d1bb5a3ebac0db58a8baa8dc62b152e310890f26f4afad478531b491e4f5951在相同冻结Debug的隔离资源复验通过：插件/设置/第二主窗辅助在首映前30/19/6毫秒声明准确父关系，独立容器均0；第二主窗自身有独立容器，辅助归第二主窗而非第一个。中立辅助窗实际父Surface像素已确认，临时图像立即删除；普通退出后自有诊断窗口0。此模块转入不可变新包10.0.7-3、清单1.0.55及gecko-window-context-20261030-r2，原用户profile最终复验结果见本节末尾。

独立阅读器边界另核对官方10.0.7资源：ReaderWindow使用window.open(reader.xhtml,空名,chrome,resizable)，openMainWindow明确dialog=no；固定SourceStamp的nsWindowWatcher::CalculateChromeFlagsForSystemCaller只在显式dialog或对话框API默认语义下设置OPENAS_DIALOG，普通window.open不会仅因chrome变为辅助窗。源码链接见上述集成说明，取回nsWindowWatcher.cpp SHA-256=bb04061871f9bcdf072579fa1fdf4ef5a4b34e4b9c0247278775f3ab35163656。该核对不替代最终正常入口与头显体验。

最终供给已发布为gecko-window-context-20261030-r2，清单1.0.55、Zotero10.0.7-3与入口包1.0.55-1；24个完整合集、26个入口验签与全部内容校验通过，537个包仅Zotero及入口包变化，rootfs与冻结overlay摘要保持。Zotero合集639024141字节，SHA-256=7c1df66402313e93027cd5b5b9037723a8c406aa9dcc20d7f5bb1a2f6b41571f。正常应用中心refresh/update完成，实际omni.ja=817b09ee35533dbefd0fb563f25ec17be16e2ca4a4c8fbccebd104d89ac7d71a、App BuildID=20261030080328、主ELF与更新策略均和固定供给一致；没有通过调试服务替换原用户程序资源。

本轮构建Debug SHA-256=810fae42d12ed9feba5cad832500b3d356c25f8db4c5e9eda1d481fe2171a725，完整build-linux Gate及682项JVM无失败；其24个DEX和合成器二进制与修正模块隔离用例对应宿主完全相同。设备随后被另一轮Debug换装、原进程结束；最终原菜单验证采用当时实际安装的Debug 3ee244a52d5a97a75b4a0b9ff4660fac6a8602f1376a35f0956d161aabc50527，已冻结副本并核对DEBUGGABLE、清单选择10.0.7-3、合成器SHA-256=59d545f1d3706ab07ec6054baf2a87bf99c63e62fd8860d926183eca817d1ace与已验证版本一致。本轮没有把810f的全部JVM或旧66项矩阵写成对3ee重新执行；最终实际运行结论仅覆盖下述原入口与资源/数据检查。

在正常用户profile经应用中心启动后，原工具→插件实际顶层于09:05:37.982 UTC创建并同毫秒声明准确父关系，09:05:38.007首次映射，提前25毫秒；独立container_opened为0。原编辑→设置实际顶层于09:11:52.015 UTC创建并同毫秒声明父关系，09:11:52.059首次映射，提前44毫秒；独立container_opened为0。两次均捕获父Surface实际像素，分别确认Plugins Manager及设置常规页在原主窗内，临时图像随即在设备和本地删除。两次使用各自Ctrl+W正常关闭，仅对应辅助顶层关闭，原主窗及Surface持续存活，未强制退出用户应用或关闭其它应用窗口。

菜单自动化曾在初始化及popup未就绪时没有创建目标顶层，没有把这些输入未命中记成产品通过或父关系失败；最终用原菜单键盘导航，并在打开编辑菜单后给popup就绪时间，完成实际设置创建。该等待仅在临时验证脚本中，不进入产品父归属逻辑、超时或应用倍率。原主窗从1085px被插件撑宽至1250px，关闭后原生先请求恢复868逻辑宽，最终配置/geometry为927逻辑宽、Host1159px；本轮确认存活与正确归属，不宣称原像素宽度完全恢复，不强行覆盖用户当前尺寸。独立主窗与第二主窗辅助归属仍引用前述同一修正模块的隔离用例，不冒充本次正常profile新建了两个文献主窗。

原菜单验证结束再次核对当前安装APK、程序归档、INI、原ELF与更新策略摘要均相同，home与文献数据库inode保留。GTK临时模块、隔离应用/资源/profile/数据及诊断文件已清理，自有诊断窗口为0；当前真实文献主窗保留。P6.3-041-I05/I06在上述窗口归属范围标已解决；滚动L0/CPU绘制、完整应用与管理员审核、头显体验及任意未声明/异步窗口均未由此判为通过。Android Release不在本轮范围。


## 共享文件管理组件与默认文件管理器

2026-10-30，按用户要求将截图另存为、播放器选视频/字幕及默认文件管理器合并为APK内置公共能力；视觉沿用截图工具栏的浅色表面和深色文字。实现及接入说明见[共享组件](shared-file-manager.md)。固定Spatial BOM6.1.9，目标Swan为OS6.2.0、Android16/API36、arm64；目录客户端1.0.56，文件管理器内置版本1.0.0，仍为unverified，Android Release不在本轮范围。

问题与停止线为：两种原文件选择不再各自维护目录访问和界面，公共子窗实际可操作、取消保留原窗口、保存真实PNG；内置入口能浏览和管理文件并按标准默认应用打开，新的初始环境没有Thunar而有内置目录处理器。独立用例串行，最多两个本轮自有内容窗口；随后启动的一轮公共矩阵因连续图形窗口打扰用户而被明确停止，未宣告该矩阵通过；按用户要求移除常规回归中的批量开窗，不以改名或调整参数继续执行。

调研读取官方中文[llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，语料声明OS6.1；同版[Subwindow API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-subwindow.html)明确其高度随父窗，不能作为小贴图中的固定保存面板。公共FileManagerSubwindow复用原已验证的SpatialDialogAsPopup/Level3，固定540×480dp、无窗口材质并允许越过父窗；独立应用使用file-manager Planar容器，实际默认1600×1120像素，透明边缘及小圆角保留。共享组件的PicoTheme不覆盖原生ColorScheme。

工具预检为CLI0.6.1、插件0.6.1、SDK6.1.9、知识6.1，Emulator/Editor未配置；doctor仍报告Linux PICO_HOME及Android SDK未识别，项目既有全局工具链、Gradle及ADB包装器实际可用。未修改SDK、插件配置或安装另一套工具链。

FileRepository统一Linux home与已授权共享卷的虚拟路径、目录列表、类型/隐藏过滤及文件操作；MediaFileBrowser只转换媒体选择，ScreenshotSaveBrowser只补PNG目标策略。新增HOST_FILES、标准desktop/MIME注册与真实Guest到Host目录启动桥；初始快照只选择Firefox、imv和Mousepad，212包/426成员中不含Thunar。旧安装与用户明确默认选择保留，仅迁移自身托管的精确Thunar目录默认。

最终相关JVM共469项、原生Host启动协议2项、配方35项及离线快照4项通过；完整Linux Debug构建Gate和模块边界通过，同签保留数据部署。没有卸载正常应用、重装其rootfs或清空Linux home。正常内置入口取得浅色实际画面；实际创建目录、复制字节一致、重命名、同home移动、删除确认取消及文件/目录删除通过。确认期间下层浏览与打开动作禁用，目标由不可变请求固定，原来源文件保留。

移动初测在同home返回失败且未删除源文件；官方[Android16实现](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixFileSystemProvider.java)证明getFileStore统一抛SecurityException，不是内核缺少移动能力。已改为[SecureDirectoryStream原子移动](https://android.googlesource.com/platform/libcore/+/refs/heads/android16-release/ojluni/src/main/java/sun/nio/fs/UnixSecureDirectoryStream.java)，最终Debug实际移动与重命名通过。删除也使用不跟随链接的目录句柄；跨文件系统移动明确失败并保留源文件，不伪报完成。

默认文本打开从内置文件管理器执行原GIO链，实际Mousepad显示本轮sample.txt；测试曾因先前部署中断的本轮moved.txt缓存出现正常恢复提示，选择恢复保留数据后确认目标内容，随后只丢弃该已核实的临时稿并正常关闭。未改Mousepad默认、保护或用户文档。共享存储根取得真实目录画面；run-as域直接访问sdcard被拒绝不作为应用能力结论，媒体验证使用shell准备临时公共素材，再由实际应用UID打开。

播放器从正常内置入口，经新浅色面板分别选择home及共享存储视频，实际解码内容与同时间点reference匹配。首个开场白底帧的content启发式未过但reference已匹配，改用15秒实际场景后两项均通过；未以该开场帧宣布解码失败。字幕面板只列external.srt，选择后实际设置显示该外部字幕；实际Android Back关闭文件子窗并保留播放器。完整媒体性能、头显光学合成及旧整窗alpha问题不因此完成。

截图保存的共享面板实际1080×960像素，取消保留编辑稿、重新打开、写入600×400真实PNG、同名确认替换及原子替换均通过。关闭与迟到detach按实际根身份解绑，重复取消不撤销已接受写入。小贴图中的公共保存窗也实际为1080×960像素，全部按钮位于该独立根内，实际写出600×400 PNG并保持原图尺寸，贴图及播放器均已正常关闭。第三次框选在窗口交接中按原规则因失焦取消，随后使用既有select-fixture完成实际框选与贴图验证，未更改失焦策略；媒体的show-window.focused诊断只检查Linux/贴图，不能用其false值判断播放器真实焦点。未验证部分不继承旧版本结论。

全新环境使用本轮独立Debug包名，保留设备既有的初始化验证安装及正常应用；ABSENT/IDLE起经正式签名包事务到SUCCEEDED，三款可执行程序齐备、Thunar程序及已安装身份均不存在、内置文件管理器有已安装身份。系统目录默认精确指向spatialstudio-files.desktop，真实GIO打开主目录后取得1600×1120浅色文件窗口，并通过共享UI真实新建目录、关闭及根退役。结束仅卸载本轮独立验证包，正常应用与原验证包均保留。

复现命令类别为普通Debug构建/同签安装、app_center_open、files_ui_*真实按钮及InputConnection、media_ui_*选择/画面、RuntimeProbeService媒体命令/实际帧、screenshot-action及window-screenshot-input；JSON回执和PNG仅在本轮忽略的tmp目录，均不代表PICO最终头显光学合成。临时文件、捕获缓存和本轮窗口结束时精确清理；不操作用户其它窗口，不记录正文或凭据。

组件开发P6.1-029按上述实际范围完成，操作说明见[真机应用指南](../guides/DEVICE-APPS.md#内置文件管理器与文件选择)；应用管理员审核、头显观感、跨存储移动及播放器既有alpha问题各自保留原范围，不扩大通过结论。收尾仅核对既有证据和文档，没有重复已通过的开窗用例。

## 常规回归取消批量图形窗口

2026-10-30，用户明确要求回归脚本不再连续弹出图片窗口。本轮共享矩阵在subsurface用例创建前中止，实时Linux窗口快照为空；不继续未完成用例，不以局部证据宣告整套通过。此前实际文件管理器、播放器及截图保存专项证据保留。

smoke_device.py已删除GPU图形、方向、全屏、几何、多窗口、父子、popup/subsurface及开闭循环的执行代码；所有模式只读取安装摘要、ABI、持久化rootfs状态和已有文件。--full只增加静态GPU供给检查，旧--loop-count/--quick/--skip-install不能恢复开窗；缺少环境明确失败，不执行安装、启动、输入、会话准备或供给。主机严格只读替身覆盖默认、旧完整参数、环境缺失、摘要不符及拒绝清数据，相关11项检查通过。

最终正常Debug在Swan OS6.2.0/API36上执行旧命令形态`bash scripts/smoke-device-linux.sh --configuration Debug --full --quick --loop-count 1`，只读12项全部通过、6.8秒；APK摘要匹配，rootfs、overlay及GPU供给静态文件齐备，未创建窗口、启动应用或执行Guest命令。此结果不代表GPU动态渲染或头显体验通过。

## 文件管理器的桌面交互、打开方式与快捷访问

2026-10-30，用户指出文件管理器缺少滚动条和打开方式、按钮密集、宽度/边距不适、隐藏开关无记忆及快捷访问缺失；随后要求宽度从400dp增加一半至600dp，以及真正的双击打开、空白取消选择、隐藏开关与导航同排。组件开发按此重新打开，最终仍使用Spatial BOM6.1.9及客户端1.0.56，Swan OS6.2.0/API36/arm64；内置组件保持unverified，Android Release不在本轮范围。

最终独立窗口600×560dp，实际1200×1120像素；DSL从统一Spec读取尺寸，已修正注册处遗留800dp常量，避免只有配置数字变化。主窗口实际像素确认12dp统一内容边距、透明上级图标、小路径前往箭头、无应用内关闭大按钮、四项导航/显示隐藏文件同排及右侧常驻滚动条。滚动条采用公开BasicScrollIndicator；默认两侧6dp内边距会挤掉12dp区域，已显式设置横向2dp、纵向4dp并核对真实显示。

原生菜单使用公开Menu，打开方式使用公开Subwindow，宽360dp并跟随父窗高度；共用选择和保存使用公开SpatialPopup，360×480dp、实际720×960像素，SDK自行处理空间层级，移除旧SpatialDialogAsPopup/手动Level3。官方中文索引经HTTP回退读取，并核对固定6.1.9的API页面，链接见[组件接口](shared-file-manager.md)；没有为本轮变更升级SDK或依据未确认的全局知识选择器推导兼容性。滚动状态工厂的Compose实验性标注已显式opt-in，未引入ExperimentalSpatialApi。

完整Linux Debug管线、最终增量构建、模块边界及相关471项JVM通过；样式校验0错误、1条既有collectAsState生命周期建议。最终APK SHA-256为c27125a19b9a7b0561d68222c7106abd2b53ee411cf3b36dba76b5dd4df899fb，同签覆盖安装且未清数据；只读smoke确认设备摘要一致、12项通过、6.0秒，不启动应用或创建窗口。

最终原生输入专项11项通过：1200×1120实际窗口；单击只选中不进入；空白取消目录和文件选择；80ms间隔的真实双击手势进入目录及用Mousepad打开临时文本；右键弹出菜单；从14个真实安装入口生成打开方式列表；720×1120的原生侧窗；实际选择Mousepad再次打开文本；完成后自有窗口退役。长按与右键共用同一菜单生成器，本轮较早的长按实际弹窗也通过。不可用操作不进入菜单，底部只在选中文件夹时提供加入快捷访问；新建、粘贴和刷新位于目录菜单。

快捷访问实际添加、持久保存、只按文件夹名称列出及右侧叉号移除通过，移除没有切换当前目录或删除目录。显示隐藏文件实际写入统一设置，覆盖安装后新窗口恢复开启并列出隐藏目录；关闭后列表过滤更新。设置主机测试同时覆盖跨仓库重建、去重/删除、非法路径、保存失败不发布及未知字段保留。该存储与回调在最后双击/布局修订中未改变。打开方式只接受固定desktopId，点击时再次扫描精确已安装入口，经原GIO公共启动路径处理，不修改默认关联。

最终另用一个空播放器复用窗口检查共用面板：正常选择文件的720×960子窗及关闭保留播放器通过；实际截图进入编辑，公共保存窗尺寸、取消保留稿、重新打开及600×400 PNG落盘通过。父窗和子窗串行检查，最大两个自有内容窗口，没有批量图片/色块矩阵、压力循环或重复媒体性能测试。测试中未获Android前台/键盘焦点时的请求被正常拒绝；通过正常Launcher恢复前台并复用请求窗口后完成相关操作，未修改焦点或前台服务保护。

应用中心的基础组件卡片按BUILTIN来源隐藏卸载入口，操作层同时按来源及保留包身份拒绝卸载；没有对真实用户软件执行卸载试验。正常rootfs/home、默认关联和其它应用数据保留。临时目录、PNG及本轮窗口精确清理，结束时本轮文件/播放器/Linux测试窗口均为空；设置恢复原始关闭状态且测试快捷记录已移除。主窗PixelCopy用于布局和滚动条，SDK原生菜单的View树黑图不作像素通过证据；整体头显光学观感和管理员应用审核保持开放，G0～G6不扩大通过范围。


## 截图工具栏适度缩小

2026-10-30，用户反馈当前截图功能偏大，要求适度缩小。范围限定为原窗截图编辑工具栏，沿用现有Planar窗口及SpatialPopup；不改变选区原始像素坐标、标注字号、框选手柄、截图分辨率、贴图尺寸或共享保存面板。目标PICO Swan、PICO OS6.2.0、Android16/API36、Spatial BOM6.1.9，只构建Debug。停止线为最终工具栏完整显示、真实按钮操作及原窗保留，预算一次专项、一个自有空白播放器窗口，不运行批量开窗或完整矩阵。

宽度596→544dp（缩小8.7%），按钮44→40dp（缩小9.1%），图标及颜色圆点24→22，行高48→44dp；单排56→52dp、双排104→96dp，粗细文字保留14sp。布局与浮层定位共同消费ScreenshotToolbarSize，左端仍按一个按钮加12dp向外突出，随按钮改为52dp，选区下方8dp间隔保持；按钮padding同步10→9dp，保证22dp图标完整显示。[官方6.1.9 SpatialPopup API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)确认固定尺寸及最小尺寸参数，复用已有越界浮层真机证据；中文llms.txt请求返回网站HTML而非语料，未作为版本事实来源。本轮不新增SDK机制或依赖。

主机验证使用既有全局工具链加载脚本，执行`:spatial-window-host:testDebugUnitTest :app:assembleDebug checkModuleBoundaries`，154项测试零失败/跳过，构建及模块边界通过；更新已有定位测试的尺寸断言，没有新增只复写实现的测试。通用插件doctor报告CLI/插件0.6.1、知识库6.1、Node24.20.0/npm11.19.0；其默认环境未识别全局Android SDK且PICO_HOME未配置，没有修复或升级工具链。实际构建和设备操作使用项目授权入口，不执行会绕过adb-linux.sh并额外安装启动的插件通用验证器，未宣告其完整工作流Gate通过。

已通过项目入口同签覆盖安装且未清除rootfs/home。专项结束后设备APK SHA-256为1e88681ff55a9f5fd800170b2525d7d6a2e228401e307d608ae7e1bf2db1c8c3；并行任务也在构建部署，测试前未固定设备摘要，因此不把脚本结束时读取的本地包摘要作为已测设备版本。真机从正常应用中心入口打开一个自有空白播放器，600×400原始选区保持；单排实际原生根1088×104px、双排1088×192px（density2），位置与期望一致，所有主操作及粗细控件完整，实际按钮间距80px。View树抓图人工核对两排图标、圆点和文字无裁切；该抓图不是头显最终合成证据。通过实际按钮选择矩形、绘制、撤销、重做及取消，取消只结束截图并保留源窗；15项检查全部通过，已有窗口ID保留，结束精确关闭自建播放器并清理设备抓图/请求缓存。

交接时保留并行任务部署的新Debug APK，摘要f11aff2cc7d877ce8ee31f457b95316a24964e9087e90a32f9f95c8a90a54e36。从设备拉取并核对实际DEX，ScreenshotToolbarSize及布局消费者仍为40dp按钮、44dp行高、544dp宽和52dp偏移，图标构造仍使用22dp；本轮不对后来更新的整个APK补记动态回归通过。未重测图像导出、贴图和保存路径，沿用各自原范围记录；头显下的最终大小与可点击手感待用户体验确认，G0～G6、应用审核和Android Release不扩大。

## 文件管理器指针菜单与多选

2026-10-30，PICO Swan / Android16 / PICO OS6.2.0，Spatial SDK BOM6.1.9；最终Debug APK SHA-256为`35a79be91d99cfe337a7eace907a01f1e01285e89de558abb16b2242a2e458d2`，保留rootfs、Linux home和既有安装部署。170项相关JVM（文件访问9、窗口161）、模块边界和构建通过；文件组件样式检查0错误、1项既有collectAsState警告；最终安装摘要匹配的12项只读smoke通过、4.8秒。Release不在本轮范围。

主窗实际1200×1120，背景像素为RGB221/225/229；普通文件不再从名称或未知后缀截取字母标记。长路径实测前省略从0开始、省略162字符，末尾目录可见；非编辑显示与完整编辑内容独立。输入框的SDK Highlight注册到完整圆角外框，左右内边距包含在同一范围，内部编辑视图取消重复悬停；最终系统悬停观感仍待头显确认。

文件与多选、共用选择专项在Debug `5643c3d9…`上通过；最终版补齐返回状态收拢后，单独复验实际Esc先退出多选、清空选择且保留当前目录和窗口，再次Esc才进入父目录，底部子窗同步关闭；自有窗口与空文件夹具精确清理。后续只重测受影响动作与安装摘要，不重复批量文件操作。

顶部直接显示多选、新建文件夹、新建文件和刷新，省略号入口移除。空白右键实际菜单左上角为860/880，长按为900/950；文件行右键菜单跟随550/522等实际按下点，不再固定到行左边。空白长按改用列表内真实命中区域，行高测量后补齐自然剩余空间且至少96dp；短目录无多余滚动，长列表到底保留可操作空白，底部750/1000右键菜单通过。新建目录、创建0字节文件及刷新外部创建项目通过。探针EditorAction回执曾返回false，未认定回车创建通过；最终均以真实确认按钮完成取证。

多选实际显示圆钮和右移后的文件名，顶部变为普通“完成／全选”；选择29项时仅一个424×112的底部SDK Augment子窗，调用方以父窗底部中点及TopCenter对齐表达位置，不按项目创建窗口。四个图标操作分别为创建副本、拷贝、剪切和红色删除；零选择隐藏该子窗。两个副本的命名和正文相符、原件保留，29项全选及完成清选通过；两文件拷贝到目标目录并保留源，剪切到另一个目录并移除源通过。删除确认冻结的路径精确对应两个自有测试文件，真实确认后目录为空，部分失败计数和保留失败选择由模型实现，未把批量操作声明为原子事务。

共用面板最终调用复验：播放器父窗1968×1128，选择子窗720×800，左上角1296/104，右沿超出父窗48像素；关闭选择后播放器保留。此前同一定位实现的缩放专项在Debug `c4805f59…`上验证父窗1328×768时子窗仍720×800、左上角656/-256，相对右下角按钮偏移不变。文件管理器截图快捷键实际进入600×400编辑，保存子窗720×960，以保存按钮边界812/508/892/588定位到892/-468，符合右上方及16像素间隔；取消保存保留编辑，关闭截图保留文件窗。文件管理器和播放器右侧滚动按钮实际切换与恢复通过，文件列表鼠标拖动有前后实图。

菜单采用比灰色主窗更亮的独立表面，打开方式侧窗沿用一致标题、边距、圆角及零额外间隔。SDK弹窗根的PixelCopy返回代码3，未将软件黑图或主窗截图冒充子窗真实像素；子窗已取得几何和实际操作证据，最终空间位置、菜单观感及系统悬停保留头显验收。主窗、多选和底部留白的真实Window PixelCopy及结构化回执保留在本轮`tmp/files-multi-device/`，按钮锚点证据在`tmp/files-anchor-device/`。

仅按必要UI场景串行验证，没有运行批量图形矩阵、图片应用开闭循环或压力测试。早期误用仅枚举Linux窗口的探针，额外打开一个自有文件窗，已精确关闭；后续按模块根和稳定WindowId选择目标，版本修复后只复验受影响项。最终自有文件窗与播放器均关闭，临时测试目录在逐项核对文件名和正文后清理，不清用户新增或修改的文件。

验证快捷访问删除时误点了用户新添加的一条快捷记录，未删除任何文件或目录；该记录的恢复等待用户提供目录信息。后续测试清理改为shell门控的精确路径设置事务，仅移除已知自有测试快捷记录，不按共享列表的位置清理或回滚整份用户偏好。管理员应用审核继续开放。


## 截图工具栏再次缩小与尺寸提示上移

2026-10-31，用户体验上轮544dp工具栏后仍认为偏大，且左上像素提示遮住截图框，要求继续缩小并上移。沿用原Planar窗口、SDK SpatialPopup、单PRoot/Smithay和GPU路径；本轮只调整截图工具栏与共享尺寸提示的几何，不新增SDK机制或依赖，复用同版6.1.9官方API及既有浮层证据。

工具栏544→492dp（再缩小9.6%），按钮40→36dp、图标及颜色圆点22→20，行高44→40dp；单排52→48dp、双排96→88dp，按钮padding9→8dp、粗细标签52→48dp宽，粗细文字仍为14sp。左端按按钮加12dp保持外伸，52→48dp。尺寸提示由共享screenshotSizeBadgePlacement统一定位，尺寸框下沿到选区上沿的间隔4→16dp，整体上移12dp，避开蓝框与角点手柄；吸附、拖拽和编辑共用此规则，保留左端对齐、越界显示、13sp字及不可触摸/不抢焦点属性。选区坐标、导出像素及标注字号保持原值，提示没有进入图片。

主机执行`:spatial-window-host:testDebugUnitTest :app:assembleDebug checkModuleBoundaries`，167项窗口JVM零失败/跳过，构建与模块边界通过；更新既有定位测试并覆盖尺寸提示高度变化后仍保留32px间隔。最终Debug APK SHA-256为060cc3cc92f3956f826a5b758bb97d0f8d24dec1cf669ba0501008dee606ea62，先冻结本轮APK快照再经项目ADB包装入口同签覆盖安装，未卸载或清除rootfs/home；专项前后设备摘要均与快照一致。目标PICO Swan、PICO OS6.2.0、Android16/API36、Spatial BOM6.1.9，Android Release不在本轮范围。

预算原为一个自有播放器窗口。首轮已记录selecting后受到一次右键输入，实际结果cancel_pointer，没有取得工具栏证据；已关闭该测试窗，保留取消语义，按瞬态干扰仅补一次。两个自建窗口串行且均已关闭，没有运行图形矩阵、压力或开闭循环。补测从正常应用中心入口进入同一截图编辑路径，600×400原始选区保持，单排真实根984×96px、双排984×176px，按钮间距72px；尺寸提示下沿与选框上沿实际相隔32px（density2，即16dp），左端仍对齐选区，NOT_FOCUSABLE/NOT_TOUCHABLE生效。View树抓图人工核对单排、双排及尺寸提示，图标、文字和圆点完整，绘制/撤销/重做及取消正常；取消退役尺寸提示并保留源窗，18项检查通过，设备抓图和请求缓存精确清理。

真机本轮验证尺寸提示的编辑状态；拖拽等待因首轮右键取消没有取得动态证据，共享定位函数及既有测试不能替代该状态的独立动态证明。图像导出、贴图、共享保存路径未重测，沿用原记录。View树像素和原生窗口坐标不能替代头显最终合成，用户所见遮挡及最终按钮手感仍待体验确认；本轮不扩大G0～G6或应用审核。


## 文件管理图标与前景操作浮窗

2026-10-31，PICO Swan / Android16 / PICO OS6.2.0，Spatial SDK BOM6.1.9。修订新建文件、创建副本的同族24×24居中矢量图标；多选操作条改为底部前景浮窗，打开方式改为紧凑菜单并显示实际应用图标；补充完整常见后缀标识。沿用单PRoot、单Smithay和GPU主路径，没有更改SDK、默认文件关联或Guest启动机制。官方中文llms/API本轮网络读取失败，复用同版已安装公开API引用与既有真机窗口证据，未引入新的隐藏生产SDK调用。

最终Debug APK SHA-256为`eb57b0195939435c34b7b4ca1562e36acc860d5cff41dc2c8ddac7d7a3520a4f`，通过项目安装入口同签覆盖部署，保留rootfs、Linux home、既有安装及用户偏好；最终只读smoke摘要匹配，5.0秒通过。Gradle的`:app:assembleDebug :file-manager:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries`通过，311项JVM（文件12、窗口167、app131）无失败或跳过；文件组件样式检查0错误、1项既有collectAsState警告。Android Release不在本轮范围，未运行完整Linux总Gate或图形矩阵。

主窗实际1200×1120，真实Window PixelCopy检查新建文件图标与其它工具栏图标垂直对齐；文件标识使用完整大写后缀，白名单覆盖581个单后缀和10个复合后缀，含文档、媒体、归档、代码、配置、字体、三维/CAD、数据和机器学习模型。实际GLB、MP4、PNG、TXT、PDF显示后缀，`.viminfo`、`.bash_history`、未知后缀和README留空，未更改隐藏文件偏好；JVM覆盖大小写、TAR.GZ、D.TS和长后缀不截断。其余后缀由明确白名单和纯函数测试支持，未逐项创建581个文件或打开对应应用。

多选条通过公开SpatialPopup呈现，424×112px，左上角388/1029；主窗可见底边1096，因此67px即59.8%高度在主内容内。实际空间depth父窗0、操作条32，使用SDK前景层级；非模态、不抢焦点，直接再次点击父窗同一行可清空选择并关闭操作条。创建副本图标真实点击产生自有空文件副本，零选择退役子窗，Esc退出多选正常。定位单测同时覆盖父窗尺寸变化、RTL和只读单按钮宽度；本轮设备未重复缩放主窗，不能将该单测写为新的真机resize证据。

打开方式由原全高侧窗改为280×360dp即560×720px菜单，以本次真实右键点500/606作为左上角，空间depth32，关闭保留文件窗。列表仍来自当前安装desktop扫描；图标复用应用中心主题/AppStream文件解析和解码缓存，目标96px，实际位图96或128px，再按24dp显示；可信收录应用可回退内置品牌图标，缺少可读取图标才使用通用图标。真机识别14个应用，14项均取得实际图标、通用回退0。未点击选择任何应用，精确desktopId的实际打开沿用此前已通过证据；本轮不宣称所有外部主题格式均已验证。

文件管理共用FileManagerPopup保留原生根直到退出完成，菜单、管理对话框、打开方式、多选条及视频/保存选择采用统一淡入、轻弹缩放和上移，退出淡出缩退；只变换内容，不逐帧调整窗口尺寸/定位。每项采集24个Choreographer状态样本，新建文件、多选条、打开方式和截图保存均观察到进入、稳定及退出状态，退出后根已移除，最终尺寸保持稳定。状态和几何证明动画生命周期，不能替代头显所见的流畅度或最终合成像素。

文件窗内原截图流程进入600×400编辑；保存子窗720×960，保存按钮父窗边界740/508/812/580，实际位置812/-468，仍符合按钮右上方和16px间隔。取消保存保留编辑稿，退场后根移除，随后取消截图保留文件窗。另以一个空播放器串行检查共用选择：未打开时没有720×800原生根，点击文件按钮后出现720×800、1296/104的面板，关闭后播放器保留；未播放媒体或启动图片应用。SDK弹窗PixelCopy此前返回ERROR_SOURCE_NO_DATA(3)，本轮没有用黑图或父窗截图冒充弹窗像素，应用图标记录为实际位图与布局证据，弹窗最终光学样式仍待用户确认。

测试复用自有文件窗口完成操作，另一个空播放器用例在文件窗关闭后执行；没有批量弹图、重复开闭循环或快捷访问删除测试。截图检查脚本两次等待使用错误状态键导致超时，读取实际状态后继续同一弹窗并取消，未重复创建该弹窗；原生点击和上述有效结果分别取证，超时不计通过。自有测试窗口全部关闭，精确核对文件名、普通空文件类型及大小后移除自有目录，没有修改用户快捷记录。上轮误删的快捷记录仍等待用户目录信息才能恢复，管理员应用审核及最终空间悬停/光学体验继续开放。小型JSON、主窗PNG与日志保留在本轮`tmp/files-toolbar-polish/`，临时验证脚本已清理。


## 文件夹打开方式、重名复制与路径编辑

2026-11-01，PICO Swan / Android16 / PICO OS6.2.0，Spatial SDK BOM6.1.9，targetSdk36、arm64、Debug及本地testing。三个问题分别来自目录菜单与Host打开路由排除目录、共享复制层直接拒绝重名、路径栏展示覆盖层及聚焦跳尾。目录与文件共用已安装desktop扫描和精确入口重查；复制层按Copy后缀及编号独占复制，不合并覆盖目录，剪切冲突保持明确失败。路径栏改为固定文件夹图标、常驻单行编辑器和固定前往按钮，取消展示覆盖层与聚焦改选区，失焦保留草稿。

早轮Debug已通过实际目录右键打开方式、14个真实应用候选及Firefox显示自有目录和example.txt的Surface实图；同窗粘贴生成folder - Copy及folder - Copy (2)，粘贴到已有同名目录也独立创建副本。核对五个自有空文件、原目录及目标existing.txt保留，随后精确删除夹具和关闭两个自有窗口，没有修改用户快捷访问。相关14项文件JVM通过。此后用户新增路径问题，早轮结果不代替最终路径专项。

路径首次点击的两个落点在中间Debug通过，但首次拖选仍停在按下点。根因边界：展示层与聚焦跳尾已删除；Android16的Editor.prepareCursorControllers依据宿主WindowManager类型决定是否创建选区控制器，原生鼠标拖选依赖该控制器；这是解释差异的机制依据，本轮没有读取设备私有控制器状态来证明具体分支。路径专用编辑器在首按请求保留整个鼠标手势，先委托原生选择；原生没有产生选区时使用公开getOffsetForPosition、setSelection与bringPointIntoView补齐选区，触摸和正常输入连接保持原协议，失焦/取消/销毁清理鼠标锚点。未读取隐藏Editor字段或修改窗口类型。官方依据：[Android16 Editor](https://android.googlesource.com/platform/frameworks/base/+/refs/heads/android16-release/core/java/android/widget/Editor.java)、[TextView坐标与选区接口](https://developer.android.com/reference/android/widget/TextView)。PICO中文llms/API本轮网络不可达，复用已冻结BOM及已有公开菜单/Planar证据，没有新增SDK调用。

用户要求先完成静态工作、最后集中测试后，停止分散安装。最终代码、测试用例、共享组件及模块合同同步后统一构建；最终Debug的两个首击落点、正反向首次拖选、地址控件宽度不跳变、长路径滚动后首击及Enter导航均通过，真机Instrumentation为1项组合用例、3.235秒；通过后不再改产品代码。Android Release、完整Linux总Gate、外接卷、实体键鼠及头显最终光学体验不在本轮已证明范围。


工具验证边界：PICO CLI为0.6.1(public)，插件pico-spatial-agentic-tools@0.6.1，Doctor概览SDK为no-project、知识6.1、Emulator与Editor未安装；项目实际BOM6.1.9与知识主次版本匹配。Doctor因未配置PICO_HOME及其SDK探测失败，未修复或安装第二份工具链；项目自有全局工具发现、Linux构建与adb入口可用。插件整体验证在独立库模块的root_match停止，不能据此改造组合根；定向样式检查0错误、1项既有collectAsState警告，完整插件流水线不记通过。两次早轮只读smoke因构建目录产物与安装摘要不一致在第一道断言停止，不记为运行故障或通过；最终集中验证使用固定APK快照断言版本。


最终APK固定快照SHA-256为`2aff507c8a05cf7d9cfc9426ede23cbb8faf8d5be0e6d1a6b3b203677c4c718b`，经项目公共安装入口同签覆盖，未清数据、rootfs、Linux home或快捷访问。`:file-manager:testDebugUnitTest :spatial-window-host:testDebugUnitTest :app:testDebugUnitTest checkModuleBoundaries :app:assembleDebug :app:assembleDebugAndroidTest`通过，321项JVM（14/175/132）零失败/错误/跳过；定向样式0错误、1项既有生命周期收集警告，TODO检查通过。固定快照的只读smoke为11项通过、4.5秒，摘要与设备一致。

最终界面检查另用一个正常应用中心入口的自有文件窗：1200×1120主窗PixelCopy确认地址栏左文件夹图标、可见原生路径和固定右箭头；目录菜单进入打开方式并加载14项真实应用，Esc取消保留原窗；实际菜单复制后在同目录粘贴生成folder - Copy，完成1项/失败0项。没有再启动Firefox或重复编号矩阵；早轮实际外部目录打开和编号、最终JVM边界与本轮菜单粘贴分别取证。自有三个空文件的源/目标保护及精确清理通过，自建文件窗关闭；没有修改用户快捷访问。SDK浮窗PixelCopy未取得有效像素，不使用父窗画面冒充菜单像素；最终路径专项的可选原生抓图也未产出，图像证据来自随后正常入口主窗PixelCopy。证据保留于本轮`tmp/files-path-check/final/`，临时脚本和重复APK清理；实体键鼠、头显最终观感及管理员应用审核保持开放。

## 翻译本窗快捷键设置图片粘贴与失焦

2026-11-01，目标沿用本册Swan/Android16/PICO OS6.2.0，PICO BOM6.1.9；仅Debug，本地testing，Android Release及头显光学体验不在本轮。新增要求为快捷键只操作当前应用附属会话、锚定语言下拉与Key延后鉴权、显式图片粘贴后Enter识字翻译、点击主窗/切换窗口停掉光标及完整UI过渡；取消跨窗独立翻译复用要求。

静态：translation11项及spatial-window-host175项JVM、最终Debug/AndroidTest构建、模块边界、设计样式（0错误/0警告）、TODO与diff检查通过。Key编辑仅限长并串行加密保存，隐藏DeepSeek字段不取消保存；不发起/models预校验，真实翻译检查空值/请求头安全及实际服务鉴权。PNG复用封印FD/隔离解码，不在主进程解析；其它格式仅接受提供者输出PNG转换。

中间Debug `b43e6a510d084b334f78c26be9392dc5d94cfb29a6742b74466820ca92e1ba06` 的本窗路由、源主窗点击取消光标、布局后不抢回、原生失焦通知、图片预览等待Enter、本地OCR及源/独立窗自身四项快捷键通过；其中原生失焦通知由应用输入注入，不能代表实体跨窗点击。设置2项通过脱敏预览、重进、DeepSeek开关显隐保留密文、两个语言下拉外部关闭。

统一Debug `c8f29ab00ea6def40c03ca3d5f2e445f9f3b414a8cff461bc5ba573e73985df5` 保留数据安装后4项检查中设置2项通过；动画加载至长结果高度断言失败，源主窗点击/调整布局后再次Alt+2恢复光标超时。安装前后摘要一致，未被其它安装打断；不将这两项记为完成。此前逐帧检查已确认完整面板从负640px经多个中间位置至0，卡片展开也有中间尺寸；早期遍历所有视图的采样过慢及一次并行包更新中断均不计通过。

针对失败的静态修正：卡片容器使用animateContentSize，采样改为实际绘制bounds，避免把内部内容目标高度当作显示高度；原生失焦仅取消当时请求，明确主窗点击另行阻止未挂载端点的旧操作，新快捷键解除阻止，避免重排失焦污染下一次显式请求。用户要求先完成静态、等待几分钟再集中验证；随后 `1c67890a2f664b7a36ff587cc1205282de9fabd2814a2ae0a3d492433978b9f7` 的两项定向复验仍失败（卡片展开显示边界断言、Alt+2再聚焦），前后安装摘要一致，保留失败，不以构建通过覆盖。用户随后明确只做静态排查修复，设备操作停止。


## 文件管理器实时路径输入、目录读取与默认关联

2026-11-01，用户实际反馈证明旧路径专项只检查松手后的选区，不能证明拖动中高亮实时呈现；P6.3-042-I13重新开放，不以旧轮321项JVM或松手后选区断言继续标为修复。用户同时报告目录读取提示闪烁、未知类型留空、默认应用缺少标记/设置、已安装imv遗漏以及VS Code打开文件/目录无响应。按先静态全部完成、最后集中安装验证执行；中途仅针对实际失败修正实现和测试入口，最终证据以下述固定Debug快照为准。

静态责任已确认：路径栏曾混用AndroidView与手写选区补偿，已撤回并改为标准Foundation BasicTextField及TextFieldValue，同一组件处理文本、选择与绘制；PC键盘通过公开InterceptPlatformTextInput包装原InputConnection，不引入第二份隐藏文本模型。读取状态原先立即替换列表为提示，现保留不可变旧列表与视口、禁用旧条目交互，持续两秒才显示读取提示；完成或导航取消会退役计时器。无后缀和未知类型统一显示FILE。三项虚拟时间单测覆盖快速读取、慢读取阈值及旧请求退役。

文件处理器查询与启动菜单可见性已分离：NoDisplay且声明有效MIME的desktop可参加打开方式，保留Hidden、OnlyShowIn/NotShowIn、TryExec、真实文件与后端校验；没有按imv名称加白名单。旧打开路径只执行gio launch，客户端中心另使用已接受的execOverride，两者静态确实不一致；现由目录层提供统一结构化文件启动计划，已配置入口复用相同argv及环境、独立追加路径，普通本地desktop保留GIO标准占位符处理。原GIO请求未保留可归因的Guest错误输出，不能补写具体退出码；统一链路后的文件及目录原操作已取得完整界面，确认本轮行为恢复。

默认关联通过已有UID1000会话调用GIO查询实际standard::content-type与默认，GIO设置用户级MIME默认后读回确认；响应以私有、有界v1元数据原子发布，不解析session日志，也不记录文件正文。默认应用在现有安装列表置顶并标注，文件菜单新增设置默认入口，选择应用于同类型文件，单次打开不改默认。规范依据：[NoDisplay与Hidden](https://specifications.freedesktop.org/desktop-entry/latest/recognized-keys.html)、[XDG默认关联](https://specifications.freedesktop.org/mime-apps/latest/default.html)、[GIO命令](https://docs.gtk.org/gio/tool-gio.html)。PICO中文llms/API本轮网络不可达，API签名依据已安装冻结SDK公开类；未升级SDK或复制SDK制品入库。

最终Debug SHA-256为`79f24c1f41575312dd34932493b67087e9cfc12242b36ef13120b02295de1170`，目录清单1.0.56、数据保留。515项相关JVM、模块边界、Debug主包/测试包构建通过；样式检查0错误、1项既有collectAsState生命周期建议。三项真机instrumentation合计35.725秒全部通过，未执行批量窗口矩阵。中途有外部并发安装导致PACKAGE UPDATED终止instrumentation，已识别为版本干扰，没有将其记录为功能通过或产品崩溃。

路径专项使用同一自有文件窗口：两个首次点击定位随实际位置变化，正反两个方向在ACTION_MOVE且按钮尚未释放时检查非空选区、对比Window PixelCopy的实际变化；最终实图为浅灰输入底及蓝色选区，没有SDK TextField的黑色聚焦底。SDK6.1.9 TextField试用时在有效FULL模式复现拖选断言失败，因此改用公开Foundation BasicTextField，而非新增指针补偿；外框仍使用SpatialUI Highlight。PC连接校验按Provider实际有效模式执行，不以保存的FULL偏好推定当前模式可用，不更改输入法或键盘设置；不扩大为PC私有协议专项Gate。空后缀README与unknown.obscure实际均显示FILE，子目录往返导航通过；两秒阈值和取消竞态另由三项虚拟时间测试精确覆盖。

关联专项通过实际菜单Provider核对imv.desktop存在、已有默认置顶；仅在自有诊断XDG_CONFIG_HOME中把自有文本文件类型依次设置为VS Code和Mousepad，并各自查询读回，最后删除隔离配置，没有更改用户MIME默认。设置入口和默认标签的UI接线有静态检查，本轮没有改用户默认来做额外菜单点击。

打开方式专项由正式openManagedFileWith入口串行请求自有note.txt及child目录，等待VS Code窗口标题包含精确目标并有有效实际Surface后抓图，文件页有note.txt标签与空编辑器，目录页的Explorer显示child，逐张目视确认。早先仅等待contentReady抓到空框架，未将那两张首帧判为成功；最终目标标题和完整内容证据保留于项目忽略目录tmp/files-expanded-final。每个窗口用本轮新建的稳定WindowId正常关闭后再开下一项。

最终固定快照只读smoke核对安装SHA、targetSdk36、arm64、Debug入口及持久化rootfs/guest-base；自有空文件/目录、隔离关联配置及设备像素缓存已精确清理，用户文件、默认应用、rootfs与Linux home保留。Release、头显最终光学体验及应用管理员审核均未在本轮验收，G0～G6和其它阶段范围保持。

### 翻译退出箭头与文件输入样式的静态修复

用户新增报告：翻译关闭后箭头部分遮挡，点击才恢复；Alt+2应作为打开/关闭开关；文件管理器地址栏高亮不完整，文字右键复制粘贴菜单不统一。静态定位到面板退出快照只在SideEffect被动清理、箭头按visible过早回位，以及侧栏位移后仍保留旧悬停状态；新增持续退出观察、原生退场禁触摸、attach/layout/detach占位和位移后的帧提交/悬停复位。地址栏以整条圆角表面响应悬停，路径及文件名文字菜单共用FileManagerMenu。

本轮按用户明确要求只完成代码、JVM、Debug及AndroidTest编译、模块边界、样式、TODO和diff检查；未安装或运行新设备测试，头显仍是前版。此前两项失败及完整服务/实体体验未变为通过；最新Alt+2语义已改，后续设备用例同步为关闭/重开并核对实际detach后箭头占位释放。

### 并行修订的安装与验证边界

2026-11-01，同日并行修订曾按用户要求保留数据安装Debug `cf594b45…`，安装及base.apk摘要一致，当时没有开展其新增功能验证。随后本节文件管理专项以最终`79f24c1f…`快照交付，包含退出占位/箭头、Alt+2开关及文字菜单的静态改动，文件管理路径与关联检查范围见上；翻译退出/箭头、Alt+2及文字菜单各条目没有追加动态复验，先前相应失败和头显体验仍待验证。应用数据、rootfs和Linux home保留，Android Release不在范围。

## 翻译缩放固定输入平面与松手提交

后续状态：用户已明确否决固定原生窗/松手才改变大小的交互；以下仅为旧APK验证事实，当前实现与交接见[实时纯色缩放](#翻译实时纯色缩放与图片识别交接)。

2026-11-01，用户在最新安装版再次实测右下拖拽抽搐，旧时间戳/单帧门控不能视为原故障已解决。目标为同本册Swan/Android16/PICO OS6.2.0，BOM6.1.9；本轮仅Debug，Android Release不在范围。未找到能证明当前Planar子窗几何、射线局部坐标与应用buffer同步的公开事务接口；SDK文档明确SpatialPointerInfo为视图坐标，不能仅改用通用拖拽回调即宣称问题消失。

实现选择固定按下至松手阶段的原生子窗及输入平面，MOVE只更新目标尺寸，不读变化中的root.height。内容保持原布局及快照并停止绘制，显示白色主体、目标尺寸提示与原角标；UP取最后位置一次提交最终尺寸，先确认目标空白硬件帧再恢复最新内容/确认内容帧；CANCEL不提交，超时如实记录并按实际几何恢复。单一Augment、主体内角标、20°折角与CenterLeft竖直居中保留，未新增输入窗/透明最大画布/产品GPU回读。交互明确为“拖动预览、松手生效”，不等同于实时原生缩放已解决。

静态：translation11项及spatial-window-host183项JVM、Debug和AndroidTest、模块边界通过，样式0错误/0警告，TODO/diff通过。最终Debug SHA-256为`c819b01011dde2befdf86bc2498aae4cdbf6aafedbcd73969e0e3debdb0dcd8d`，通过项目ADB入口install -r保留数据安装，安装前后主APK/测试APK摘要与冻结产物一致，没有并行安装覆盖；未清除应用数据、rootfs或Linux home。

定向设备用例使用一个自有文件源窗及其附属面板，translationChecks=center，3.693秒/1项通过：按下后实际原生宽高固定；四个画面采样位置为白色，内容不随MOVE拉伸；微移/保持/大幅预览均不改变原生窗大小；UP故意使用不同于最后MOVE的位置，最终宽度=初始−10px、高度=初始−16px，原文本/同一编辑器及SDK中点参数保留；再预览后CANCEL不改变尺寸。结束关闭自建窗口并恢复默认语言配置，清理自有缓存图；未追加其它窗口矩阵或重复服务验证。

范围：这是目标真机的应用输入注入、实际布局、应用取像与硬件帧提交证据；没有实体鼠标或射线光学手感验收，用户对松手生效的交互取舍仍待确认。后续筛选logcat的辅助读取15秒超时，未据此宣称无帧超时事件，也未重装或重跑测试。此前动画/再聚焦失败仍按原范围开放。

## 文件管理对话框、剪贴交互与GIO缓存

2026-11-01，按用户要求将打开方式、创建、重命名及删除改为居中持久对话框，失去焦点或点击其它窗口不取消；统一16dp内边距、12dp间距及右下操作按钮，打开方式420×360dp、命名与删除宽360dp且按内容确定高度。移除独立设置默认菜单，在打开方式左下提供复选项，确认后由GIO设置、读回，再打开；单击只选择，双击直接打开。未选应用、只读目录及其它条件不符时保留禁用条目，不隐藏动作。

重复入口已由本地固定Okular26.08.1-1包核实：15个格式desktop注册中多项使用相同本地化名称、图标和Exec=okular %U，NoDisplay=true及MIME类型声明不同；这属于格式入口注册，不是运行中的查看器创建重复进程。合并严格比较原始Exec及字段码、真实argv/环境、工作目录、D-Bus/窗口身份和名称/图标；同名不同参数、用户入口和依赖自身desktopId的启动方式不合并。默认的精确desktopId优先保留，启动仍逐项重新授权，不按Okular名称加规则。

原加载链每次创建shell及多条gio命令，还会重新扫描和解码全部图标。现用34KiB的APK固定原生GIO元数据进程，在已有PRoot普通UID1000中复用GAppInfo/GAppInfoMonitor、实际content-type和默认查询，断连退出；Host有界v1连接与双方真实Android UID校验，不读日志或文件正文。目录及位图按变更缓存，GIO变更generation同时退役Host目录缓存，真正启动强制重新核验。参考[Thunar应用选择模型](https://github.com/xfce-mirror/thunar/blob/master/thunar/thunar-chooser-model.c)与[GIO查询](https://docs.gtk.org/gio/type_func.AppInfo.get_all.html)、[AppInfoMonitor](https://docs.gtk.org/gio/class.AppInfoMonitor.html)；这些API在目标GLib2.88.3可用，不升级Guest基线或另打包GLib。

主机原生测试链接生产C源码与真实宿主GIO，隔离XDG目录后完成两次默认设置/读回、外部desktop新增触发缓存失效、真实UID拒绝和断连退出；十次缓存查询合计1.5ms，只代表主机，不作为真机时延结论。521项相关JVM及模块边界通过，样式0错误、1项既有建议。动态范围与用户停止要求以下述交接为准。

本轮原生GIO查询、菜单Provider中的imv候选/默认排序，以及隔离XDG_CONFIG_HOME中的VS Code/Mousepad默认设置与读回已在真机通过；没有更改用户默认。查询日志只包含操作、结果和耗时，不包含路径、正文或凭据。进程连接首次查询记录210ms，已建立连接的查询记录70ms；这不代表整个打开方式弹窗的端到端加载时间，列表首开/再次打开的完整计时尚未取得。

文件交互已取得同轮Debug局部证据：Ctrl+C/V实际同目录复制且保留源，Ctrl+X/V实际移到自有目标目录并退役剪贴状态；剪切45%半透明有实际主窗口PixelCopy。多选复制/剪切后退出，以及双项副本完成后退出均通过；插入与删除的行位置分别取得564→606→637→645→647→648、648→606→580→568→565→564等中间帧。复制提示已从UI移除。只使用自有空文件及目录，失败检查未补记为通过。

最终保留数据安装的Debug SHA-256为`7456e0bd96ad0ea4d192bdba394ab9636946fa4850bd43a00b850f64f8314418`，安装及收尾只读摘要一致，没有清除rootfs或Linux home。最终按内容高度的删除框实测720×266px，命名框的右下取消/确认及其失焦切换后仍保留通过；布局截图来源为真实View树，主列表截图来源为Window PixelCopy。本次SDK弹窗根的PixelCopy返回ERROR_SOURCE_NO_DATA，不能据此推断整个固件的捕获能力，也不把View树截图写成最终光学合成证据。

验证期间发生其它部署覆盖快照，已核对摘要并等待后重试；后续快照的检查前后摘要保持一致。发现元数据启动误走普通应用音频/密钥环链路后，已改用固定元数据侧车，只在新建连接时准备文件环境；另修正Android LocalSocket.isClosed不受支持的调用。部分界面检查还曾被测试入口、取图来源和空只读目录的等待条件中断；记录仅按实际到达的操作计算，没有宣称整项动态用例通过。

用户明确要求停止继续动态验证并改由其手动确认；已停止，不再打开测试窗口。打开方式的居中/失焦保留、单击后打开/双击、勾选默认后的联合打开，禁用菜单视觉及最终头显动效留给用户确认，不追加动态用例或完整矩阵。自有文件夹已清理，设备缓存截图/证明文件已移到项目忽略目录tmp/files-dialog-final并移除设备副本；Release、管理员审核、其它应用及G0～G6不在本轮新增结论中。

## 翻译实时纯色缩放与图片识别交接

2026-11-01，目标沿用Swan/Android16/PICO OS6.2.0、BOM6.1.9；仅Debug。用户明确否决固定原生窗/松手才生效，并要求只做静态检查与安装、交手动确认；本轮未运行仪器测试、未主动打开窗口，未安装测试APK，Android Release不在范围。

实现：拖动期冻结正文布局并停止绘制，纯白实际子窗随MOVE改变大小，保留主体内原缩放线标；以事件自身getRawY避免新root.height与旧事件混算，保持源窗竖直居中及20°折角。松手包含最终坐标，确认最终空白帧后布局透明内容并240ms渐显，CANCEL回到按下尺寸。图片粘贴立即进行本地OCR且不翻译，Enter才翻译文字，识别中的Enter忽略；空结果显示“未识别到文字”，Enter不发请求、不覆盖提示；移除回车识别提示，预览右上增加清除按钮，保留已识别文字并隔离取消后的迟到识别结果。

静态：translation 11项及spatial-window-host 183项JVM通过，Debug及AndroidTest编译、模块边界通过；样式0错误/0警告，TODO和diff检查通过。最终Debug SHA-256为`7456e0bd96ad0ea4d192bdba394ab9636946fa4850bd43a00b850f64f8314418`，通过项目ADB包装入口install -r安装成功，并核对已安装base.apk摘要一致；保留应用数据、rootfs及Linux home。只安装主APK一次，没有启动应用、调用instrumentation或运行smoke。

待用户手动确认：纯色面板实时大小与停住时稳定性、松手渐显、预览清除、图片自动识字后回车翻译及无文字时阻止提交。上述为实现与静态/安装事实，未将实体鼠标抽搐标为已解决；此前其它动画及再聚焦失败仍按原范围开放。

## 翻译拖动期卸载正文与图片清除按钮

2026-11-01，用户复报纯白版本仍然抽搐，要求只静态分析/修复并安装，动态体验自行确认。静态发现上一版TranslationPanelBody仍无条件保留，drawWithContent不调用drawContent加alpha=0只屏蔽绘制，原生编辑器、卡片、动画和hover节点未移除；MOVE仍调用model.resize，发布完整UiState到源窗。上述为代码确认的额外开销，不据此宣称它们是空间抖动的唯一原因。

修复为DRAGGING/SETTLING时以条件分支真正卸载正文整棵组合树，仅保留纯白实际子窗及原缩放线标，原生编辑器销毁、内容动画和hover随正文退役；MOVE只更新子窗内部目标，松手才写ViewModel宽高，源窗竖直中点与20°折角不变。滚动及选区偏移保存在UI外层，文字/结果保留在原会话；最终尺寸空白帧确认后重新挂载正文、等待挂载与内容帧后240ms渐显；已有图片/错误重建不再重新展开。清除图片改24dp圆形、Header灰底#DDDDDD区别于输入卡片#EEEEEE，深色叉号。

静态：窗口模块183项JVM、Debug构建、现有AndroidTest编译及模块边界通过，样式0错误/0警告，TODO及diff检查通过；现有设备用例更新为检查拖动时无原生编辑器及顶部按键，但未执行。最终Debug SHA-256为`72fbce40a3ebb5ac909e4629f73095a94ae5f376d54357031e29495a59b4cb32`，install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs及Linux home。本轮未安装测试APK、未运行仪器测试或smoke、未主动开窗，Android Release不在范围。

待用户手动确认：纯白面板拖动/停住是否仍抽搐、松手渐显及滚动/选区保持、圆形清除按钮可见性。原实体鼠标缩放问题仍待验收，未标已解决。

## 文件管理粘贴定位与软链接交接

2026-11-01，按用户明确要求仅静态分析、Debug构建和安装，未启动应用、未运行仪器测试或动态功能验证。普通文件菜单移除加入快捷访问；粘贴按实际目的路径高亮全部成功项，刷新后仅在首个新增条目不完全可见时滚动定位；软链接显示名称、括号目标及链接图标，显式打开解析授权内目标，循环、断链或越界如实失败。写入和递归修改仍不跟随链接。

Debug构建与模块边界、TODO及diff静态检查通过；主APK经项目ADB包装器保留数据安装一次，安装摘要与本地固定产物一致：`3034cae2fcef6f2ebec3af57da551b7318f0618feb9ac81c7f16814b8163cf67`。未卸载、未清除rootfs或Linux home，未主动开窗；体验交用户手动确认，问题I27～I29保持处理中，Release及应用审核不在本轮范围。

## 文件管理短暂提示与链接自身删除

2026-11-01，用户复报操作提示常驻、删除SpatialStudioTestCases/temp软链接失败及进入链接后路径被替换。静态定位：上一版只新增链接显示与打开，删除入口和递归预检仍拒绝符号链接；导航回调直接使用解析后的路径。本轮反馈改用既有SDK提示气泡，约1.8秒自动消失，新消息替换旧消息，不抢焦点或接收触摸，长文本有界换行；操作错误不再常驻列表或打开方式对话框。

删除以授权内真实父目录定位末级条目，NOFOLLOW_LINKS属性与安全目录流只移除链接本身；递归删除把链接当叶子，不遍历目标，断链与越界链接亦可仅移除链接。列表与导航保留逻辑路径，进入链接和子目录后不改写为目标路径，返回上级沿逻辑父目录；真实IO仍逐段检查授权目标，复制移动不跟随末级链接，粘贴返回逻辑目的路径保持高亮。

仅静态审查、Debug构建、模块边界、TODO及diff检查；更新了自有夹具测试源码但未运行。通过项目ADB包装器保留数据安装一次，已安装base.apk与固定主APK摘要一致：`1b6867a98ec2d3b17e6e7971c25777b0465da32fcc0d83d420cbf8bdb85afcd3`。未启动应用、未执行用户链接删除、未运行动态测试、仪器测试或smoke，rootfs与Linux home保留；I30～I32交用户手动确认，Release与G0～G6不新增结论。

## 翻译缩放期卸载工具栏与准备门控

2026-11-01，用户确认卸载正文后仍抽搐，要求继续静态降低subwindow开销，缩放时隐藏旁边功能框、确认大小后再显示，动态验证由用户执行。本轮同Swan/Android16/PICO OS6.2.0、BOM6.1.9，仅Debug，不运行仪器测试或开窗。

静态确认原链路为翻译主体OnLayout→TranslationPanelLifecycle发布每次实际宽度→工具栏placementKey变化→NativeWindowSidePanel重启重定位、箭头动画及帧提交等待。这是确定的额外开销；没有实测证据将其标为抽搐根因。现缩放开始按精确主根发布resizing，WindowSideControls条件移除整个工具栏Augment与NativeWindowSidePanel，保留防误触/锁定业务状态，缩放期间冻结对外宽度通知，主窗layout仅内部保留最新实际尺寸，不再逐次触发工具栏跟随。

新增PREPARING：原生手势先保留最新目标，不修改尺寸；等待正文退出组合、编辑器/顶部按键从真实View树移除、工具栏原生根实际detach及初始尺寸白色硬件帧提交后，才回放最新目标并开始实时改尺寸。提前UP/CANCEL也等待同一准备结果，最终位置不丢。准备失败恢复并记录stage=prepare，不在未经确认的情况下开始改尺寸。松手最终几何/正文重建/渐显及内容帧完成后才发布最终宽度并重建工具栏；取消/关闭/配置重建按精确端点清理，旧token不能提前显现新一次缩放的工具栏。

窗口模块186项JVM、Debug构建、现有AndroidTest编译及模块边界通过；新增测试覆盖宽度通知冻结/最终发布、多原生工具栏根detach及旧缩放token隔离。样式0错误/0警告，TODO/diff通过。官方中文llms索引本次读取失败，使用同版[Augment 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)及现有原生attach/detach约定核对，不改SDK版本或全局知识环境。

最终Debug SHA-256为`25bc5ca729cbbf6d8dac41c811df33f430b99c814ec587de1049a6d82d8a4190`，经项目ADB包装install -r一次成功，核对已安装base.apk摘要一致；未清除应用数据、rootfs及Linux home，未安装测试APK、未调用instrumentation或smoke、未主动开窗，Android Release不在本轮。缩放真实稳定性、准备阶段延迟、工具栏退役/恢复与最终光学体验交用户手动确认，原抽搐未标已解决。

## 文件管理目录切换条目重叠

2026-11-01，用户保留逐层进入/mnt/shared/Download与返回上级后的叠画现场，并明确只有文件列表条目重叠。仅只读枚举现有文件窗、读取模型及对主窗口做一次PixelCopy：当前目录正确、busy=false、failed=false、无对话框，一个1200×1120主窗口及一个48×80侧栏；窗口自身像素快照当时未捕获叠影。通过项目ADB包装器取得一次1920×1080空间FOV，当前视野未包含文件窗，不能证明空间合成没有叠画；未切换目录或注入输入重现。主机证据在tmp/files-double-ui，设备自有缓存副本已精确移除。

静态定位到所有目录共用同一LazyColumn与animateItem状态，目录整体替换也作为批量增删处理。增加快照listingPath，等待读取时保留旧快照及所属目录，提交新目录时整体替换列表组合、释放旧条目动画层；同目录内增删动效继续保留，并对列表视口显式裁剪。此为列表叠画的针对性修订，不能由正常单帧快照证明是现场唯一根因。

Debug构建、模块边界、TODO与diff静态检查通过；未运行单测或仪器测试。现场取证后按既有只安装约定保留数据安装主Debug一次，已安装base.apk与固定产物SHA-256一致：`ab3cc560df898cdefd933468f4f848f747f8885d7a1a0e53402f5b1b491d0f01`。未主动启动应用、未追加目录切换动态复验，由用户手动确认；I33保持处理中，Release及G0～G6不新增结论。

## 文件管理Delete删除快捷键

2026-11-01，文件管理器的物理键盘与既有全功能键盘非编辑事件共用fileShortcut，无修饰Delete（KEYCODE_FORWARD_DEL）首次按下复用request(delete)，单项、多选及粘贴后高亮项均进入现有确认框；不直接执行删除。忙碌、已有对话框、只读与无选择由原入口拒绝；路径与文件名编辑器保留文字删除，重复按下与抬键不再发起确认。

静态审查、Debug构建、模块边界、TODO及diff检查通过；经项目ADB包装器保留数据安装主Debug一次并核对已安装base.apk，SHA-256为`6a1ad40a328e6bcf64a97b2073812e61eece2fca548c66f0437aea8d1984492d`。按用户既有要求未启动应用、未注入删除或运行动态测试，rootfs和Linux home保留；I34交用户手动确认，Release不在本轮范围。

## 翻译白屏最小绘制与SDK缩放方案核对

2026-11-01，用户复报卸载正文/工具栏后仍抖，并指出角标始终存在，要求关注实际开销并核对SDK方案。本轮仅静态审查/构建/安装，目标仍Swan/Android16/PICO OS6.2.0、BOM6.1.9，Android Release和动态验证均不在范围。

修复：拖动白屏分支现为单个Spacer叶节点加一次drawRoundRect，不再创建子布局、角标、两层裁切、内容graphicsLayer、hover或Compose指针循环；正常态角标仅负责起始命中，完整MOVE/UP由已捕获的主Window.Callback继续接收。原生目标按实际像素量化，postOnAnimation每显示帧最多提交一次最新尺寸，UP直接计算最终目标并取消排队预览；正文/工具栏卸载与准备帧门控沿用，最终内容恢复后重建。

SDK核对：实际com.pico.spatial.ui:foundation:6.1.9的DialogLayout按内容测量并调用Window.setLayout，DialogWrapper确为Gravity.CENTER；Compose fork 1.2.5并非该类所属制品，研究说明已纠正。公开Augment Adaptive支持内容尺寸驱动，故requiredSize使用路径有SDK依据；但右下自绘拖柄、Window.Callback及坐标换算是应用实现，不能称为系统原生缩放。resizeCurrentWindowContainer针对所属主容器，不能直接拿来缩放Augment；设计Subwindow强制父窗高度也不符合当前独立宽高要求。通用detectSpatialDragGesture仍使用当前/上一view位置差，不提供连续子窗resize与输入映射同步保证，未盲目替换。

此前Gravity.CENTER推导rawY为空间不变坐标的结论撤回：Android raw坐标属于显示，不等于PICO世界或不变输入平面，SDK position3D亦明确为view坐标。尺寸接口路径合规不能证明当前自定义手势稳定；原生窗口测量、Surface尺寸调整及空间输入映射的成本/同步仍存在，不能用白屏证明总开销最小或原抖动已解决。官方依据及具体边界见[翻译实现说明](translation.md#缩放抽搐的原因与修复)。中文llms读取失败，按同版公开API和本地实际制品有界核对，未查询版本失配的全局知识图谱或修改全局环境。

Debug及现有AndroidTest编译、模块边界、样式0错误/0警告、TODO及diff检查通过；本轮未重复JVM或设备测试。最终Debug SHA-256为`6a1ad40a328e6bcf64a97b2073812e61eece2fca548c66f0437aea8d1984492d`，经项目ADB包装install -r一次成功且已安装base.apk摘要一致；保留应用数据、rootfs及Linux home。未安装测试APK、未调用instrumentation/smoke或主动开窗。实体鼠标缩放、像素量化/帧合并响应和系统侧实际开销仍待用户手动确认，抽搐保持待验证。

## 翻译纵向停鼠持续增高的边缘约束修正

2026-11-01，用户补充实际现象为上下拖动时鼠标停止后窗口仍不断增高，水平正常。此为用户真机反馈，尚无该批真实MotionEvent坐标记录；不能用先前白屏或JVM成功覆盖。仍为Swan/Android16/PICO OS6.2.0、BOM6.1.9，Debug，本轮按要求仅静态/本地检查及安装，无动态验证或主动开窗。

静态建立可复现机制：旧H_next=H0+2(y−y0)，若投递坐标包含居中顶边上移，y=y0+d+(H_n−H0)/2，则H_next=H_n+2d；物理鼠标停在仅下移2px的位置，每次窗口重定位产生的事件仍继续加4px。水平左边固定，没有相同的纵向原点反馈。该模型与现象一致，但不声称已记录证明所有PICO事件的具体变换。

修复将新宽高直接约束为事件localX/localY加按下时固定rightInset/bottomInset，移除rawY及显式两倍Y差，不读取当前root.height；不是把最新尺寸与鼠标位移反复相加。SDK CenterLeft/offsetY=0继续保持竖直居中，顶边移动自然进入后续局部样本，新边缘约束的自身反馈系数为1/2，固定鼠标时收敛。正文与工具栏卸载、单叶节点/一次drawRoundRect、准备帧门控、像素量化/每帧最多一次目标、UP最后坐标及取消/恢复渐显均保留。

本地回归实际执行：模拟物理位移2px后停住，旧规则20次事件使高度560→640，新规则32次后稳定564；另覆盖−100/−2/+50/+200px、整数像素误差≤1px及最后12次事件尺寸不变，宽度保持。窗口模块188项JVM、Debug构建、现有AndroidTest编译及模块边界通过，TODO/diff通过。现有设备用例已更新为模拟固定物理点下的局部原点变化，未运行；没有额外设备开窗、instrumentation或smoke。

最终Debug SHA-256为`d44ce955a33c9c6ee9f3384f40df6dfa74e195fbc8985f358b313daf5dd42eef`，项目ADB包装install -r一次成功，已安装base.apk摘要一致；保留数据、rootfs及Linux home，未安装测试APK、未主动启动应用。真实鼠标纵向停住、双向连续拖动及松手几何仍交用户确认，原故障保持待验证；Android Release不在本轮。公式与证据边界见[缩放机制](translation.md#缩放抽搐的原因与修复)。

## 翻译左边缘横向缩放原点一致性

2026-11-01，用户在d44ce955a33c9c6ee9f3384f40df6dfa74e195fbc8985f358b313daf5dd42eef版本确认纵向终于不再抖动；新增横向问题经文字确认是翻译面板左边缘反复抽动，非侧边工具栏或源应用侧栏。此为用户真机验收反馈，纵向底边间距公式保留，横向仍未验收。

本轮静态核对BOM6.1.9实际制品：DialogWrapper只在构造时将Android重力设为CENTER；PICO平台的AugmentPositionProvider返回二维零偏移，空间anchor/alignment通过独立属性配置。当前空间CenterLeft固定左边缘，但原生水平CENTER仍有随宽度改变二维原点的因素。不能直接断言它就是空间左缘抽动根因；也不能声称重复去掉纵向乘二能解决横向，因为横向已使用固定右间距。

定向修复仅对翻译主SDK对话窗，在DialogWindowProvider绑定后调用公开Window.setGravity，将水平位设为物理LEFT并清除相对方向位，保留CENTER_VERTICAL及其它重力位；空间anchor=(1,.5,0)、CenterLeft、offsetY=0及20°Left旋转不变。设置一次，不在MOVE改位置或追加宽度补偿；退出仅在该gravity仍归当前绑定时恢复原值，不影响源Activity/工具栏或独立翻译窗。依据见[Android Window.setGravity](https://developer.android.com/reference/android/view/Window#setGravity(int))及[Augment 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)。中文llms读取失败，沿用同版公开页面与实际SDK制品核对，不使用失配的全局知识环境。

窗口模块190项JVM、Debug及现有AndroidTest编译、模块边界通过；新增覆盖水平原点/竖直及其它gravity位保留、RTL物理左侧、幂等和固定原点下横向重复事件，已有纵向反馈回归继续通过。设备用例仅补充原生LEFT断言并编译，未执行；样式0错误/0警告，TODO/diff通过。

最终Debug SHA-256为`e107f8ef4af1993612ba1369a676dd14b1fc7d9312b91c54d7ca7e699f7d62f0`，项目ADB包装install -r一次成功，核对已安装base.apk摘要一致；保留应用数据、rootfs及Linux home。本轮按用户要求未动态验证、未主动开窗/启动应用，未安装测试APK、未运行instrumentation或smoke，Android Release不在范围。待用户确认横向左缘稳定性及整体位置，原左缘抽动未标已解决；用户已确认的纵向结果不因本次静态推断改写。

## 翻译恢复完整UI实时缩放

2026-11-01，用户确认主要问题来自此前坐标计算，并要求恢复缩放期间全部UI，取消白屏。沿用用户已确认有效的纵向事件局部Y+固定底间距公式，横向固定右间距及Android物理LEFT/CENTER_VERTICAL、空间CenterLeft/offsetY=0/20°折角保留；不回退到rawY、显式两倍Y差或混读当前root.height。

实现已删除白屏、正文卸载/冻结、PREPARING/RESTORING、白色帧/工具栏detach等待和松手后重建渐显。TranslationPanelBody无条件保持同一组合位置，原生编辑器、图片、服务卡片/结果、顶部两键、滚动条及缩放线标始终显示并实时布局；MOVE像素量化并每帧最多更新一次局部尺寸，UP只保存最终宽高及等待真实内容帧，CANCEL回到按下尺寸。既有面板入退场、卡片收展/结果/图片动画保留，移除缩放专用透明度资源及准备状态。

工具栏整个Augment持续挂载，实际主体OnLayout实时发布宽度，缩小时不被旧请求宽度卡住；resizing仅保持工具栏当前显隐终态并暂停hover切换/按钮点击，不逐像素重启位置变化的隐藏/显示动画。结束恢复普通交互，普通翻译关闭仍按实际主子窗detach释放占位，不影响先前箭头关闭修复。删除已无用途的工具栏原生detach跟踪/接口传递和冻结通知用例，生命周期回归改为验证实时宽度及缩小跟随。

静态/本地：窗口模块189项JVM、Debug构建、现有AndroidTest编译及模块边界通过，样式0错误/0警告，TODO/diff通过；现有设备用例改为断言拖动时编辑器/顶部控件/缩放标记持续挂载及松手保持同一编辑器，但未执行。过程中一次AndroidTest编译因旧透明度资源引用失败，修正对应旧用例后最终构建通过，未安装失败产物。官方同版Augment Adaptive与现有真实占位/帧提交路径复用，不改SDK版本；中文llms本次仍不可读。

最终Debug SHA-256为`597ec4dc470233968db2ff305ef6dd1c238998314a186b13bd94519a425a7caa`，项目ADB包装install -r一次成功，已安装base.apk摘要一致；保留应用数据、rootfs及Linux home。按用户要求未运行动态验证、instrumentation或smoke，未安装测试APK、未主动开窗/启动应用，Android Release不在范围。完整UI下的连续双向缩放、工具栏跟随及光学手感由用户手动确认，未把静态成功等同于真机验收。

## 文件管理多选矢量图标修订

2026-11-01，按用户要求替换多选入口与行前选择标记。入口采用双行列表勾选线标；行前使用18×18可见轮廓的圆角方形，未选为空框、选中为实心与真实透明勾形，画布24×24，统一2dp线宽。原始SVG在design-assets/icons，Android VectorDrawable保留相同路径，由SpatialUI Icon着色；入口显示22dp、行标记20dp。整行仍负责Checkbox语义、hover和选择，不创建新的交互控件或修改多选流程。

SVG/XML路径一致性与24×24视口静态检查、Debug构建、模块边界、TODO和diff检查通过；仅通过项目ADB包装器保留数据安装主Debug一次并核对已安装base.apk，SHA-256为`496ed972d30e5df2d89489ffa33d1d3a15e1c74c9c7c0858a6b342aa4d21af22`。未运行动态测试或主动打开窗口，rootfs与Linux home保留；I35交用户手动确认，Release不在范围。

## 翻译横向快速缩放的串行提交

2026-11-01，用户在完整UI版597ec4dc470233968db2ff305ef6dd1c238998314a186b13bd94519a425a7caa确认横向仍反复抽动，鼠标移动越快越明显；此前原生水平LEFT设置未解决该原故障。纵向公式修复和完整UI要求保持。此为用户真机反馈，未采集本批实时输入/空间合成时序；本轮按要求只静态/本地检查及安装，无动态测试或主动开窗，目标及Debug/Release边界沿用本册。

静态：宽度公式W=x_event+(W0−x0)没有读取当前W_n或重复累加当前宽度，未发现与旧两倍Y差相同的代数自反馈。原路径只限制postOnAnimation每帧发布一次目标，直到UP才等实际尺寸帧，因此上一几何尚在布局/渲染时即可覆盖下一目标；快速移动时新旧宽度差更大，这是明确的应用侧时序缺口，尚未证明它就是PICO左缘抽动根因。

改为TranslationResizeQueue单消费者/单个在途几何：每次目标写入子窗后，等待实际根宽高与硬件frame-commit才提交下一个，期间继续计算输入但只保留最新待提交目标；UP/CANCEL标记终止且拒绝晚到预览覆盖最终位置。保持固定右/底间距、原生LEFT/竖直居中/空间折角以及完整正文/工具栏持续显示；没有缩放倍率补偿、白屏或内容重建。resize没有透明视觉准备，直接观察尺寸帧，普通工具栏透明转场保留原有预热帧默认行为。帧失败清掉旧手势等待项、按实际布局恢复并消费旧触摸尾部，之后新手势可用。

按MotionEvent.eventTimeNanos拒绝比已接受样本更早的事件，等时间戳样本允许，未按上一提交时刻粗暴忽略全部移动。模块192项JVM、Debug及现有AndroidTest编译、模块边界通过；新增测试覆盖延迟首帧/快速多目标/最大在途为1/保留最新UP、晚预览拒绝、失败退役与新手势、时间戳倒序不撤销较新尺寸，纵向回归继续通过。样式0错误/0警告、TODO/diff通过。Android帧回执只证明应用缓冲提交，并非PICO空间变换或输入映射的原子事务，未据此宣称真实坐标已同步或原故障已解决。

最终Debug SHA-256为`496ed972d30e5df2d89489ffa33d1d3a15e1c74c9c7c0858a6b342aa4d21af22`，项目ADB包装install -r一次成功，已安装base.apk摘要一致；保留应用数据、rootfs及Linux home。未安装测试APK、未运行instrumentation/smoke或主动启动应用/开窗，Android Release不在本轮；快速双向横拖、左缘稳定性和响应延迟交用户手动确认。

## 文件管理多选取消文案

2026-11-01，多选顶部的“完成/Done”改为“取消/Cancel”，复用原退出并清空选择回调。Debug编译及TODO/diff静态检查通过，项目ADB包装器保留数据安装主Debug一次，已安装摘要与固定APK一致：`f176f136d0fa5ce39ff03ff782d844175b1d2cfc4781e2ee85456fb9133e6b98`；未启动应用或运行动态测试，Release不在范围。


## 翻译原生窗口尺寸统一提交

2026-11-01，用户确认串行提交版496ed972横向仍抽，要求重审SDK契约及长宽提交机制。本轮按用户要求仅静态分析、本地测试、构建和安装；没有启动应用、开窗或运行设备测试。目标设备、Debug和Release边界沿用本册；纵向已获用户确认的固定边缘公式及完整UI实时显示保持。

核对BOM6.1.9及实际foundation/platform/design制品：公开[Augment](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)只有内容自适应或匹配父轴模式，没有专用固定像素resize(width,height)。同版DialogLayout.internalOnLayout按测量调用Window.setLayout，不超过Context.resources.configuration屏幕dp换算像素时选WRAP_CONTENT，否则选精确像素；该类属于foundation6.1.9，不能误归为Compose fork1.2.5。SpatialPopup仍使用同一SpatialDialogAsPopup/DialogLayout，替换组件名不会替换提交链。resizeCurrentWindowContainer作用于主容器，不用于本附属窗；设计Subwindow强制父高也不满足自由宽高。中文llms索引本轮不可读，已以同版官方API及本地实际依赖交叉核对，不据此声称厂商已保证自绘连续resize。

旧链路为“Compose requiredSize→SDK测量及自动尺寸模式→原生窗口”；串行化入口仍不能消除尺寸由内容反推。现以TranslationWindowSizeOwner作为本子窗唯一像素宽高来源：目标先记录，再通过公开[Window.setLayout](https://developer.android.com/reference/android/view/Window#setLayout(int,%20int))提交完整宽高，Compose只按相同目标排版；本子窗Window.Callback.onWindowAttributesChanged将SDK后续WRAP_CONTENT/MATCH_PARENT或旧测量尺寸归一到目标，空间锚点/朝向/层级/焦点/材质及flags全部透传。默认父窗高度变化、配置重建及超时恢复走同一路径，相同目标不重复提交，退出精确释放并拒绝迟到请求。未修改SDK私有实现、未新建窗口、未操作源Activity的尺寸；完整UI、固定抓取间距、原生LEFT及单在途/最新目标队列保留。

这是在SDK对话窗上使用公开Android接口的应用侧适配，不是PICO新增的官方固定尺寸API。自动尺寸模式及内容反推是静态确认的机制差异，尚无真机时序证据证明其为横向抽动唯一根因；Android硬件frame-commit也不等同于PICO空间/输入映射原子事务。不得将本地通过写为原故障解决。

窗口模块195项JVM通过（0失败/错误/跳过），新增测试覆盖同步属性回调前已有目标、自动模式/旧测量归一、重复目标不提交及释放后拒绝迟到更新；Debug构建、现有AndroidTest编译、模块边界通过，样式0错误/0警告，TODO/diff检查通过。设备用例新增原生attrs宽高等于实际根尺寸的断言，仅编译未执行。

固定Debug为tmp/translation-native-size-owner-debug.apk，SHA-256为`79e5a8b935c9423ab3da85aa13e68d7146aaa753cde896c9fa83e760d90a81d3`；通过项目ADB包装install -r一次成功，已安装base.apk摘要一致。保留应用数据、rootfs及Linux home；未安装测试APK、未运行instrumentation/smoke或启动应用，Android Release不在范围。快速双向横拖、左缘稳定性、停鼠及居中交用户手动确认，未追加动态验证。


## 翻译左缘固定要求与定位证据边界

2026-11-01，用户确认原生尺寸owner版79e5a8b935c9423ab3da85aa13e68d7146aaa753cde896c9fa83e760d90a81d3仍横向抽动，要求实际左边缘严格不动。该原故障保持未解决；纵向停鼠增长已获用户确认的事实不改。本轮只有静态SDK核对及文档修正，没有修改运行代码、构建或重复安装，没有启动应用/开窗/动态测试，原Debug安装保持，Release不在范围。

纠正此前推断：foundation6.1.9 DialogWrapper构造的Gravity.CENTER随后会被AugmentDefaults.AugmentWindowParamsModifier覆盖为START|TOP（8388659）；不能只看构造器就认定Augment由Android水平居中造成左缘移动。因此之前原生LEFT修订不具有已证明的根因依据，用户也已证明该修改未解决问题。

当前公开Augment契约将alignment归一化点对齐到源窗anchor；产品实参anchor=(1,.5,0)、alignment=(0,.5)、offset.x=0及rotation pivot.x=0均未随宽度变化，PICO分支二维position provider恒为0。应用声明的左边约束固定，并不证明空间渲染的实际左缘稳定；现有本地公式、attrs和Android硬件frame-commit不能替代该空间证据。公开API核对尚未找到保证实际左边界并原子提交size/pose的事务，不能承诺应用侧已完全控制每个空间帧，也不能据此断言故障属于SDK。

停止线：不继续无依据地叠加X补偿、改倍率或重复部署相同机制。后续需要同一次用户真实横拖中的内容左缘、原生窗口几何和空间位置证据，以确定是内容在窗内移动、原生帧不一致还是空间姿态移动；当前静态证据不能区分这三者。用户禁止Agent动态验证的边界继续有效，不为此自行开窗或录制。


## 翻译瞬间越界的目标布局与绘制门控

2026-11-01，用户补充左右拖动时整个内容及subwindow会瞬间越过左侧约束、向两侧跳动后恢复，产生闪烁抽动。此为用户真实操作反馈；既有原生尺寸owner版79e5a8b9未解决原故障，不能继承本地成功作为空间稳定证据。本轮仍仅静态/本地验证、Debug构建及保留数据安装；不启动应用、开窗、录制或运行动态测试，设备和Release边界沿用本册。

静态确认：旧实现在发布Compose目标前先调用Window.setLayout，且LaunchedEffect也立即写入原生目标，允许原生几何先变、内容下一次排版才跟上的错配阶段。官方[Compose尺寸说明](https://developer.android.com/develop/ui/compose/modifiers#size)还明确requiredSize可违反父约束，框架默认将不服从约束的子节点居中；原根只有requiredSize，没有明确的溢出左对齐。这两处均是代码/接口契约可确认的缺口，与用户描述一致，但尚未证明它们是PICO空间抽动的唯一原因。

改为先准备目标布局，再提交原生尺寸：TranslationWindowSizeOwner.prepare只记录待布局目标，期间SDK属性回调继续归一为已提交尺寸；Compose外层wrapContentSize(AbsoluteAlignment.TopLeft,unbounded=true)后requiredSize，固定物理左上排版而不随父约束临时居中。onGloballyPositioned直接记录完整正文的实际像素宽高及positionInWindow；本子窗公开[OnPreDrawListener](https://developer.android.com/reference/android/view/ViewTreeObserver.OnPreDrawListener)只在记录等于目标且左上原点=(0,0)时调用Window.setLayout提交宽高，并取消本次绘制等待下一次原生布局。下一次正文、原生根与目标尺寸全部相同且原点为0才允许绘制；错配帧不提交，上一完整内容缓冲继续保留。完整UI/编辑器/图片/卡片/按键/角标/工具栏仍常驻，手势公式、左折角及源窗竖直居中不变，没有白屏、透明隐藏、偏移倍率补偿或新的输入窗口。

初始化与超时恢复可立即重置已提交尺寸并清除待布局目标，关闭/原生detach精确移除OnPreDraw、清空记录和拒绝旧请求。手动及默认父窗尺寸变化均经prepare，同一时刻仍只有一个在途尺寸；只有实际目标硬件帧完成才处理最新待提交目标。Android取消绘制及帧回执的公开契约不等于PICO空间姿态/输入映射与缓冲的原子事务，不能据此保证真实光学左缘已完全不动。

窗口模块199项JVM通过（0失败/错误/跳过），新增测试覆盖新内容/旧原生根及旧内容/新原生根拒绘、目标布局就绪前不改原生几何、正文左右越界及顶部偏移拒绝、快速大小交错、取消/恢复/退役与待布局目标替换；Debug构建、现有AndroidTest编译及模块边界通过。设备用例追加正文零原点、正文与原生宽高一致断言，仅编译未执行；样式0错误/0警告、TODO/diff通过。实际拖动中瞬间越界、左缘稳定性及响应延迟交用户手动确认，原故障保持待验证。

固定Debug为tmp/translation-layout-first-debug.apk，SHA-256为`7b1e6f079a77387e87d4ed55006b85374b0cb7df2f3b3c3085275b667fd705bd`；项目ADB包装install -r一次返回Success，保留应用数据、rootfs及Linux home。安装后的只读摘要核对脚本先因包装器shell返回字符串的处理错误中止；修正后ADB已离线，已安装base.apk摘要尚未核对，没有重复安装或尝试重启/修复设备连接。未安装测试APK、未运行instrumentation/smoke或启动应用，Android Release不在本轮；最终运行及空间效果未验证。


## 翻译恢复官方Adaptive内容尺寸路径

2026-11-01，用户确认绘制门控版7b1e6f07无改善，且瞬间超宽时内容有横向拉伸；明确拒绝固定底层大画布，要求保持真实原生窗口随拖动变化，并要求使用官方Adaptive。当前SDK BOM6.1.9及设备基线不变，本轮只静态/本地验证、Debug构建和安装，不运行动态测试、启动应用或主动开窗，Release不在范围。

按同版官方[Augment契约及内容尺寸示例](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)实施单一内容驱动：WindowSizeBehaviors.Adaptive下，根Box通过Modifier.size(panelSize.width.dp,panelSize.height.dp)声明状态宽高，Compose在SDK约束内测量，SDK负责原生窗口宽高与空间摆放。应用删除Window.setLayout、LayoutParams宽高回写拦截、TranslationWindowSizeOwner、OnPreDraw取消绘制和自定义原生gravity覆盖，也不再使用requiredSize强制溢出或wrapContentSize无界测量；SDK允许的WRAP_CONTENT/精确测量值均原样保留。默认父窗高度、配置恢复、拖动和超时恢复都只改变内容状态，不创建固定透明画布或单独输入窗。

保留固定右/底抓取间距公式、像素量化/事件时间去重、每帧最新目标以及串行内容更新；队列只更新Compose状态并观察实际宽高/硬件帧，不接管或阻断SDK布局和绘制。空间anchor=(1,.5,0)、CenterLeft、offset=0及左折入20°保持；完整正文/编辑器/图片/按键/角标与工具栏常驻，按实际尺寸重排和跟随。Window.Callback仅消费从主体右下角开始的完整触摸流，关闭禁触摸逻辑保留，不写原生几何。

本地窗口模块191项JVM通过（0失败/错误/跳过），删除8项仅针对已移除owner/原生gravity覆盖的测试；有效纵向/横向公式、事件排序及队列测试继续通过。Debug构建、现有AndroidTest编译、模块边界、样式0错误/0警告、TODO与diff检查通过；设备用例改为接受SDK原有START|TOP和Adaptive的WRAP_CONTENT/精确宽高，只编译未执行。静态检索确认翻译代码无Window.setLayout、宽高属性拦截、setGravity或OnPreDraw阻断。早期Adaptive使用经历不等于当前有效公式下纯官方路径已通过真机验收，当前横向抽动/瞬时拉伸及头显观感仍待用户手动确认。

固定Debug为tmp/translation-sdk-adaptive-debug.apk，SHA-256为`f1ed35e36e74bcef8f5d3ad33cb413dbc683a1e39d3f4ee7dea1a594e9b97af8`；通过项目ADB包装install -r一次返回Success，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行instrumentation/smoke或启动应用/开窗，Android Release不在本轮；运行及空间稳定性未验证，交用户手动确认。


## 官方Adaptive缩放期纯色与真实UI卸载

2026-11-01，用户确认缓慢拖动仍会明显左缘抽动，明确停止尺寸限速任务（该任务尚未加入代码），要求缩放期卸载所有内容UI、改为随真实尺寸变化的纯色面板，最终尺寸确定后才恢复；同时要求分析横纵差异。本轮仅静态/本地验证、Debug构建及安装，无动态测试或主动启动应用/开窗，目标设备/SDK与Release边界沿用本册。

TranslationPanel在resizePreview存在时不组合整个TranslationPanelBody，因此原生EditText、顶部关闭/分离、图片预览、服务卡片、滚动、角落缩放标记及其AndroidView/hover全部退役；只有一个Spacer叶节点，Modifier.size声明当前宽高、一次drawRoundRect绘制白色10dp圆角。没有覆盖白层、保留正文alpha=0或drawWithContent跳过绘制；底层Augment/Window.Callback及最少尺寸状态仍保留，以继续接收已捕获触摸并让真实原生窗口经官方Adaptive缩放。首次目标尺寸写入前等待空组合的SideEffect及原尺寸纯色硬件帧；准备超时如实恢复并消费手势尾部，不抛出未处理异常或强行继续。

WindowSideControls在resizing期间直接退出，整个工具栏Augment、NativeWindowSidePanel及原生hover/按钮从组合销毁；TranslationPanelLifecycle仍记录实际宽度，但缩放和恢复期不逐次发布宽度，避免隐藏工具栏触发源窗重组。UP/CANCEL最终尺寸纯色硬件帧提交后才清除预览、重建正文，白色底继续保留，等待重建内容首帧后240ms渐显；完成后解除缩放标志、一次发布最终实际宽度并重建工具栏。编辑器会重新创建，文字/图片/结果由原ViewModel保留，滚动与选区对象位于条件分支之外，旧光标/IME/朗读随UI释放，重建不再次主动聚焦。关闭/销毁仍清理缩放/恢复与真实占位，不回退手动原生setLayout/宽高拦截、额外输入窗或固定大透明画布。

横纵差异：当前竖向固定源窗中点，顶部/底部各随高度变化一半；横向固定左侧中点，只有右边扩展。绕左边折入20°时，宽W的几何中心相对左锚点为(Wcos20°/2,0,Wsin20°/2)，故改宽同时改变中心X及Z，而改高保持中心不动。若中心采用W_new、画面范围采用W_old，可推得瞬时左缘误差ΔX=(W_new−W_old)cos20°/2、ΔZ=(W_new−W_old)sin20°/2。这是与用户“竖向稳定、横向左缘瞬时越界且UI拉伸”相符的几何推断，尚无真实空间帧证据证明SDK实际混用尺寸，不标为已定位根因；应用固定的anchor/alignment/rotation pivot不变，不加入宽度相关X补偿。

窗口模块191项JVM通过（0失败/错误/跳过），生命周期测试改为验证缩放冻结对外宽度、结束发布最终实际值，既有手势公式/事件排序/单在途队列继续通过；Debug构建、AndroidTest编译、模块边界、TODO/diff及样式0错误/0警告通过。设备用例改为断言缩放期旧编辑器detach、无输入/顶部控件/角标AndroidView及无SidePanelHandle，最终帧后恢复新编辑器并保留文字，仍同一原生子窗；仅编译未执行。实际UI树/原生工具栏detach时序、纯色跟手尺寸、恢复渐显及横向左缘效果交用户手动确认，本轮不采集动态证据，原故障未标解决。

固定Debug为tmp/translation-sdk-empty-resize-debug.apk，SHA-256为`9df427e7fe84bdf39396a010ce4c20addf0424717805a9f96947dbeb89a0565d`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行instrumentation/smoke或启动应用/开窗，Android Release不在本轮；真实UI卸载和空间效果未动态验证，交用户手动确认。


## 翻译0度平面对照

用户最终反馈：0°平面同样存在左缘跳动，该对照已结束；按用户要求恢复20°、保留拖拽纯色，不再安排此类测试，恢复记录见下节。

2026-11-01，用户确认9df427e7纯色真实卸载版的左缘仍跳，要求去掉当前20°折角并由用户再次测试。本轮对照问题仅为“去除旋转及折后景深变化是否影响左缘跳动”；预算一次主Debug安装，不启动应用、开窗或动态测试，用户比较后结束本轮对照；Release不在范围，不据此修改产品长期验收结论。

模块build.gradle.kts添加Debug专属TRANSLATION_FOLD_DEGREES=0，默认角度配置20仍独立保留；共享translationFoldDegrees读取该生成常量。0°主Augment显式传rotation3D=null，侧边工具栏的folded=false、rotation3D=null、X=主体实际宽度+8dp、Y=0/Z=0，避免主面板平面但工具栏仍使用20°投影或景深。生成的Debug BuildConfig静态核对为0f；未改SDK BOM6.1.9、Adaptive内容尺寸、左侧中点锚定/垂直居中、有效手势公式、纯色单叶/真实UI与工具栏卸载、最终帧恢复渐显及宽高边界。

窗口模块191项JVM通过（0失败/错误/跳过），既有侧栏测试覆盖0°时右缘X=W+8/Z=0/无旋转标记，同时保留20°配置的已有数值断言；Debug构建、AndroidTest编译、模块边界、样式0错误/0警告及TODO/diff检查通过。设备测试中的角度预期改读当前配置，只编译未执行；普通纯色拖动及左缘空间效果由用户手动确认，未标原问题解决。

固定Debug为tmp/translation-flat-panel-debug.apk，SHA-256为`21ba106a2b9cabc6e5859955fbeec1ed24ede1ec4175bb277743b90b9851cd36`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行instrumentation/smoke或启动应用/开窗，Android Release不在本轮；0°实际画面及左缘稳定性待用户手动确认。


## 平面对照结束与恢复20度折角

2026-11-01，用户确认0°平面对照21ba106a仍有同样的左缘跳动，要求不再安排此类测试、恢复20°折角，拖拽变白继续保留。该反馈支持折角不是故障出现的必要条件，不能再将20°旋转当作已证根因；原横向跳动仍未解决，不改变已确认的纵向公式结果。

已清理模块build.gradle.kts的临时Debug角度配置及相关0°分支/预期，translationFoldDegrees恢复20f；主Augment恢复Rotation3D(20f,-Y,Left)，侧栏恢复相同朝向及(W+8)cos20°/(W+8)sin20°右缘偏移。拖动期真实卸载正文/输入框/控件/角标/hover及工具栏Augment、单叶纯色随真实尺寸变化、最终纯色尺寸帧后重建渐显/恢复工具栏、官方Adaptive及有效手势公式均保留。

本轮只执行Debug构建、模块边界及TODO/diff静态检查，全部通过；没有新增或运行对照、单元测试、Android instrumentation/smoke、应用启动或开窗。只安装主Debug并保留应用数据，Release不在本轮，不要求用户再做角度对照。

固定Debug为tmp/translation-fold-restored-debug.apk，SHA-256为`d61d2c482e1c1d49dfff61cc8e395d35eac6e1e51d9db8cc6ae6c2340f40ed64`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs及Linux home。已删除临时0°对照APK，保留其摘要与安装日志；未安装测试APK、未运行动态验证或启动应用。


## 翻译最大宽度减半与全项目待上传改动整理

2026-11-01，按用户要求将翻译可拖动最大宽度从900dp减为450dp。TranslationResizeSession、TranslationViewModel.resize和独立窗口的SDK windowConstraints共用translationMaxWidthDp=450f；默认320dp、最小300dp及高度240～1200dp保持，图片预览900像素采样上限不属于窗口宽度限制。20°折角、官方Adaptive、拖动期纯色真实卸载及最终帧恢复保持；原左缘跳动仍未解决，不因宽度限制标已通过。

用户同时要求整理并推送整个项目所有尚未上传代码，范围覆盖其他会话及未推送提交。核对时主分支与origin/master无领先/落后提交，主仓库共有162个待整理文件；upstream/libandroid-shmem工作树与已跟踪的0001补丁逐字节一致，沿用仓库补丁流程，不向上游子模块另建提交。新增内容已检查无私钥、API Key字面值、本机绝对路径或带凭据URL；不纳入缓存、下载、APK、用户数据或本机配置。

全项目整理的当前内容包括：翻译面板/独立会话/本窗快捷键、语言与Key设置、剪贴板图片本地OCR和输入失焦；文件管理统一菜单/对话框/多选/路径编辑/链接处理及GIO默认关联缓存；Host凭据加密封存、共享GNOME密钥环自动解锁及保留旧保险箱迁移；默认终端关联、共享ANGLE Vulkan启动；Wayland最小化经JNI转接Android任务及诊断脱敏；Tabby候选修订6/1.0.57清单与许可记录。Tabby签名发布仍受原OpenPGP密钥缺失限制，提交代码不表示已发布制品或完成应用审核。

626项JVM测试、126项Rust主机测试通过；Rust按仓库构建入口排除Android平台专属crate，有1项既有忽略项。Rust格式、13项厂商命令测试、4项初始化脚本测试、Debug构建、App及runtime-supervisor设备测试代码编译、模块边界、TODO/diff检查通过。没有运行设备测试、smoke、角度对照或启动应用/开窗，Release不在本轮；交付仅主Debug安装及代码整理，已有各模块设备证据不扩大为本轮动态通过。

固定Debug为tmp/translation-width-450-debug.apk，SHA-256为`09162584bf56f439d74827c8cdf83ca90e6a27299a1a2fb8b84da898da1d7b33`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行动态验证或启动应用；最大450dp的头显体验未在本轮取证，原横向故障不标解决。

## 应用中心USB访问链路恢复与启动检查

2026-11-03，用户报告从应用中心安装Thunar 4.20.10-1显示“尝试访问应用服务失败”。此前只读检查确认目录和HTTPS文件服务均ready=true，所选a1来源包含Thunar且合集存在、大小匹配；客户端配置的两个origin均为设备回环地址，ADB reverse列表为空，Windows回环转发进程存在。恢复映射后只确认映射记录，没有重试安装，不能记为故障已解决。用户确认电脑与头显不在同一局域网，保留本地调试USB访问，要求服务启动时验证设备实际可达性并自动修复失效链路。

本轮授权仅检查和修复USB应用服务链路，不启动客户端或Guest应用、不代用户安装Thunar；无需开窗。受影响检查为目录健康、签名目录及版本安装响应、HTTPS合集的有界Range读取；修复后执行一次故障恢复检查，达到证据立即停止。Android Release不在本轮范围。

实现：service.py start/restart先检查主机，再调用device.py恢复映射和Windows回环，并从目标头显的系统curl执行实际请求；status只检查不修复，host-only明确只管主机。启动失败返回非零并保留USB守护等待恢复。守护通过项目锁保持单实例，失败退避，映射存在但网络不通时只重建一次本项目链路；TLS/HTTP业务错误不会反复作为USB故障重试。未改APK、URL、目录签名、包字节或信任，未开放网络防火墙。

检查：13项USB恢复与启动路由回归、24项目录/HTTPS传输检查及测试供给脚本路由检查通过。真实头显获取HTTP目录及HTTPS健康、当前签名目录和版本安装响应通过，返回字节与已验签本机发布一致；可用合集Range返回206、1字节和匹配总大小。随后仅删除本项目两个反向端口并停止自有Windows回环转发，未重跑修复命令；守护在40秒预算内自动生成新转发进程、重建双端口，并再次通过头显HTTP/HTTPS及供给检查。其它转发与用户窗口未操作，临时公开CA已清理，服务和自动恢复守护保持运行。此次模拟链路丢失证明自动恢复，不等于已拔插实体USB测试，也不证明Android普通应用UID安装事务；Thunar原安装操作仍交用户确认。

依据：[ADB官方命令说明](https://android.googlesource.com/platform/packages/modules/adb/+/refs/heads/main/docs/user/adb.1.md)定义reverse的列举、创建及按端口移除；映射记录和主机health不能独自证明端到端可达，本轮以头显真实HTTP/HTTPS响应为准。清理守护用python3 AppCenterServer/scripts/service.py stop；该命令停止本项目服务，不清理用户应用数据。

2026-11-04，用户再次报告尝试安装应用时显示“尝试访问应用服务失败”，未指定应用。只读检查确认目录、HTTPS文件服务及USB守护均未运行，两个主机端口未监听；旧服务进程记录早于本次主机启动。由此判断当前直接阻塞为主机重启后本地供给未恢复；此前守护恢复USB映射的证据不包含主机重启自动启动，也不能证明本次具体进程的退出方式。已执行service.py start --host-only恢复双服务，启动就绪响应均为ready=true；按现有validated配置恢复Windows回环转发和本项目两个USB映射，保留environment-261103-20261103签名目录、证书及应用数据。未启动USB请求守护，未从头显发起HTTP/HTTPS请求、未启动应用或Guest、未执行安装或主机/设备测试；端到端连接和原安装操作待用户手动复验，故障保持待验证。主机重启自动启动及长期稳定仍未实现，不形成新的设备Gate结论，Android Release不在本轮范围。

## 环境版本兼容与Debug仅安装

2026-11-03，日期环境版本261102-1、基础镜像版本20260815；Debug内应用供给配置选择environment-261102-1-20261103，目录schema v5及合集schema 2使用版本字段兼容，不再使用本机生成归档摘要。APK静态资产、Debug构建及模块边界通过，执行install-linux.sh --configuration Debug --no-launch保留数据安装成功。

本轮未启动或重启应用、未运行Guest、未初始化环境、未开窗或执行主机/设备测试；公开下载核验及包签名/依赖构造属于发布检查。应用中心原下载、安装和使用由用户手动确认；未新增运行Gate结论，Android Release不在本轮范围。

## 初始化离线安装与顺序失败停止

2026-11-03，当前环境配方261102-1，Debug APK由当前工作区构建；本轮仅静态修改、构建和保留数据安装，未启动应用、初始化rootfs或运行主机/设备测试，未重新采集固件信息，不形成新的运行结论；Android Release不在本轮范围。

初始化预装应用及GPU依赖安装改为pacman -S --needed，只读取APK直接复制并核对大小/摘要的本地签名同步数据库及唯一file仓库；删除-Syu、仓库刷新及下载超时参数，包源配置不匹配或缺包时停止。包密钥环配置no-auto-key-retrieve、auto-key-locate clear及disable-dirmngr，仅导入随APK提供的公钥，不向远程取钥。语义依据为[pacman官方手册](https://man.archlinux.org/man/pacman.8.en)与[GnuPG配置文档](https://www.gnupg.org/documentation/manuals/gnupg/GPG-Configuration-Options.html)；当前固定输入的GnuPG包为2.4.9-3。

删除rootfs安装备份切换、旧版本自动恢复、启动overlay重放、构造sysroot时的previous备份及recovery.json；进度仍按15项逐条完成，失败后不继续，不自动回滚、降级或补偿。单文件原子替换、签名验证、依赖检查和实际命令终态保护保持；中断的未发布staging清理后记FAILED，不自动启用旧目录。

静态检查包括TODO一致性、git diff --check、补丁归档不含recovery配方及APK当前离线代码标识/15项分段检查；已静态检索离线包中的39项安装脚本和hook，没有执行这些脚本。assembleDebug与checkModuleBoundaries通过，rootfs-manager/runtime-supervisor的compileDebugUnitTestKotlin通过，测试未执行；install-linux.sh --configuration Debug --no-launch成功，未清数据或启动应用。

尚未证明项为断网条件下完整初始化、依赖/签名缺失时停止及中断后表现，由用户手动验证。已有guest-base固定负载仍声明替换77项旧包记录，本轮未重制；应用中心的alpm_sync_sysupgrade也未在本轮修改，因此不能声明原始rootfs包版本完全固定或商店已收敛系统升级。

## 应用中心安装后排除常规系统升级

2026-11-03，当前客户端清单1.0.56。用户要求仅应用中心显式安装事务可以升级其目标，常规系统升级跳过商店应用，终端用户显式强制修改由用户管理。本轮没有启动应用、运行Guest、执行包事务或主机/设备测试，Android Release不在范围；没有修改设备上的实际排除名单。

机制采用标准IgnorePkg与Include，依据[pacman.conf官方手册](https://man.archlinux.org/man/pacman.conf.5.en)、[pacman-conf官方手册](https://man.archlinux.org/man/pacman-conf.8.en)和[libalpm忽略选项](https://man.archlinux.org/man/libalpm_options.3.en)。Guest包服务每次计划与提交用pacman-conf只读解析默认配置的IgnorePkg/IgnoreGroup，保留Include、通配符和用户规则，再交libalpm执行；句柄重载保留名单，确认期间名单变化使planHash失效。常规sysupgrade没有放行目标，商店只有本次明确选择的应用及显式适配包可越过忽略规则，准备结果牵连其他被忽略应用时拒绝，依赖不兼容不强行处理。

安装ALPM事务成功后确认显式目标实际存在，再检查并向/etc/pacman.d/spatialstudio-ignore.conf补缺少的真实包名，默认和项目配置均通过options中的Include读取；已被用户规则覆盖的不重复添加，普通卸载保留名单。保留原配置与注释，不把全部传递系统依赖加入名单；写入失败返回7007并说明包已安装，保留实际结果，不自动回滚。仓库切版不再整体覆盖用户默认pacman.conf，只更新项目spatial仓库的旧Server行。

核心版本Debug构建、模块边界和APK内AArch64包服务/代码标识静态检查通过，已用install-linux.sh --configuration Debug --no-launch保留数据仅安装。C生产源码及扩展的数据库规格源码经受控Arch构建域以-Wall -Wextra -Werror -fsyntax-only检查通过，Python规格准备脚本语法通过，测试未执行。当前源码已随[网络初始化Debug交付](network-initialization-20261103.md)完成构建、模块边界及APK检查，并保留数据仅安装；此安装结果不代替上述升级行为的运行验证。

增量环境补丁261103按客户端1.0.56的包身份补齐已装应用、显式附加包、入口包、定制glycin和pacman；预装应用及已有商店应用无需再次安装即可补名单，不改其程序或用户数据，不按标题猜测安装来源。名单和实现随补丁成品交付，默认与项目配置均核对Include及有效IgnorePkg；20480字节成品已发布并匿名完整核验，未在Guest执行，详见[发布与静态范围](network-initialization-20261103.md)。

待用户手动确认：执行增量补丁后pacman-conf IgnorePkg包含实际已装的上述身份；商店后续成功事务继续补真实目标；常规升级计划跳过受保护包；安装另一应用不顺带改变它们；显式商店目标允许更新；重复操作保留用户规则。glycin排除保护共享定制图片后端，pacman排除保护当前libalpm.so.16提供包；其余传递系统库没有因此全部被冻结。编译、发布和仅安装不代替升级行为验证。

## 初始化共享缓存被PICO关联启动策略拒绝

2026-11-04｜用户在独立Debug“SpatialStudio 初始化验证”手动打开后报告准备失败；只读JSONL显示根环境ABSENT、IMAGE立即失败，系统ProcessIntercept明确因第三方启动开关关闭拒绝该包调用debugcache的Provider。Shell可以读取组件不能证明调用方可启动组件；加包名查询不是根因修复。没有运行Guest、初始化或额外启动界面。

改为无代码资源包及三个公开归档asset splits，调用方经公开资源API在自身进程读取，资源包不注册Provider，不改系统开关或授权。Debug构建、模块边界、APK环境及Python静态检查通过，正确验证包与资源包已保留数据仅安装；base/split整体摘要匹配，验证包UID通过静态文件读取完整核对三份归档SHA-256。产品资源API导入和初始化仍待用户手动复验，不标运行问题已解决；Android Release及G0～G6不在本轮范围，详见[交付与官方API](network-initialization-20261103.md#pico关联启动拦截与静态资源缓存)。


## 可写共享资源缓存静态交付

2026-11-04，用户要求rootfs、补丁与虚拟环境下载后写回、跨调试包复用及设置释放。已在统一下载器接入用户授权SAF目录，增加首次开始前目录选择、设置占用、现有材料共享、按项及本地/共享/全部范围确认释放，保护本机安装与在用场景。Debug与Release共用main实现，旧资源APK只作可选Debug预置；不改固定rootfs、补丁版本、单PRoot或已安装Linux数据。实现、官方来源及待用户测试项见[设计与交付](writable-resource-cache.md)。

普通及独立初始化Debug、模块边界及相关规格源码编译通过；9项新增规格只编译未执行，样式0错误、19条既有生命周期提示，Python安装器语法、APK清单/负载及TODO静态检查通过。两个APK均经install-linux.sh --configuration Debug --apk <固定成品> --no-launch保留数据安装，当时已安装摘要分别为普通版2105affcd25ed8fc1cdd9f1caef0ea09fdc5029e696a63b0db6dd5b65c30284e和初始化版f3ca5a88379870abf6acd5ebffeb62baa6d1224dbb1a6bf005e3ae9e8a599073，后续授权联动交付见下节。未启动或重启应用、Guest、目录选择器、迁移或删除缓存，未授予权限、未执行主机或设备测试；跨包读写、低空间及实际初始化保持待用户手测，G0～G6和Android Release状态不变。


## 本机文件访问联动与自动迁移静态交付

2026-11-04，用户要求资源共享复用“设置→本机文件访问”的一次授权，授权后展开管理并移动已有材料，核验后删除空闲本地副本，并可关闭。已改为MANAGE_EXTERNAL_STORAGE实时检查及Documents/SpatialStudio/Resources-v1统一目录，无新增目录选择授权；默认开启的cache.sharedEnabled沿既有AtomicFile设置提交。授权、重新启用及下载/安装/场景空闲触发迁移，新消费者可等待迁移；复制或校验失败、关闭及撤权保留未迁移材料，当前安装和场景文件延后清理，不删除Linux、HOME或凭据。

普通Debug及独立初始化Debug、模块边界和相关规格源码编译通过；新增10项规格只编译未执行。设置与欢迎页样式0错误、19条既有生命周期提示，最终APK真实包名、功能类、持久开关键、环境/场景清单及下载负载排除检查通过。两个应用经install-linux.sh --configuration Debug --apk <固定成品> --no-launch保留数据安装，当时普通版摘要e9ec1941e922e7aae55ddf6d63a8ab4f16ae8623cfd4d903eda70a0c5f722746，初始化版摘要edee8c8cb63c911c35ce915cd99e956acd368dc02e0d9b9308c509a26421d332。没有主动启动应用、Guest或授权页面，没有授予权限、触发迁移、清理资源或运行主机/设备测试；实际权限返回、占用变化、关闭/恢复及跨包复用交用户手测，Android Release和G0～G6未重新验证。


## 下载资源缓存界面精简与启动中断恢复

2026-11-04，用户指出授权前仍显示缓存标题/开关，设置长说明与内部共享措辞不符合产品风格，并要求开启时在启动核对缓存、清理中断残留后重建。现将控件放入FileAccessSetting已授权分支，组件自身再次检查授权；只保留“下载资源缓存”文字加Switch、已用空间与清理按钮，移除解释段、目录、文件列表及预置/共享信息。欢迎页未授权时仅提供原文件访问按钮，场景进度统一使用“正在缓存”。

启动或重新启用时，后台核验已发布副本大小/SHA，删除损坏副本及可证明空闲的新版临时副本，从保留的完整本地文件重建；写入/核验/发布全程持锁，活跃写入不自动清理。旧无锁协议临时文件保留供显式清理，不凭时间推断；网络断点保持续传。静态发现并修正文件名正则过度转义，否则会漏检受管缓存。

两个Debug、模块边界、相关规格源码及APK环境/场景清单与负载检查通过；四项新增恢复规格只编译未运行。样式0错误、19条既有生命周期提示，静态文案检查确认无共享/迁移/预置术语。两个应用均保留数据以--no-launch安装，当时普通版完整SHA为ea3360a4999d2b74f42b8f0d8ad779b0a23dcdfc8a2892710d7cad49f9fe35dc，初始化版为5689455a4846af4bb586c5ee5705d45961ce88735f452360236a9ba251c12bda。未启动应用、授权、触发恢复或运行主机/设备测试；未授权隐藏、最终观感、中断重建及跨进程锁行为待用户手测，Release与G0～G6状态不变。


## 下载资源缓存标题说明与隐藏进度修订

2026-11-04，用户要求恢复功能标题及简短用途，并删除缓存过程展示。已恢复“资源缓存”标题与“保留已下载资源，避免重复下载。”，下方继续保留下载资源缓存开关、占用及清理，未授权整块隐藏保持。移除设置/欢迎页缓存进度及场景专用缓存进度，缓存发布进度不再转发到初始化/场景UI；正常下载和安装进度及后台核验恢复逻辑保持。

两个Debug与模块边界构建通过，样式0错误、19条既有生命周期提示，APK环境/负载检查通过，保留数据以--no-launch仅安装并核对完整摘要，成品见[最终交付](writable-resource-cache.md#静态交付)。未主动启动、截图或运行测试；标题、说明及无缓存过程展示待用户手动确认，Release与G0～G6状态不变。


## Spatial Shell破坏性重构与定向验证

2026-11-05｜用户授权在当前 Debug 与 Windows adb USB 连接上对 PICO Swan B3110（Android 16/API 36，PICO 固件 6.3.0，incremental 20261029154357；SDK BOM 6.1.9、SpatialUI 1.2.5，应用 versionName 1.0/code 1）执行定向验证，检查应用级窗口管理破坏性重构后的实际运行、附件绑定、Stage 重建与主线程开销。安装未清数据，未执行 Release、卸载、资料重置或 rootfs 重置，未使用模拟器或为模拟器改代码。

### 实现范围

逻辑窗口由 ShellWorkspace/Controller 持有，SceneController 只承担实例与呈现，逻辑层不持有 ViewModel/Surface 的逻辑职责；窗口与组 ID 稳定，支持 FREE/SPLIT/FOCUS/STACK/ARC。四边移动、四角固定对角缩放，使用独立小碰撞面而非整窗大透明遮罩；内容、窗口与组抓取共用同一捕获所有权并幂等取消；30 秒无拥有输入租约用于失联安全清理，不是追踪丢失延迟。组锚点取首成员并以单位 scale 呈现；Focus 辅窗 0.82 缩放、后移 0.16m；ARC 向内 yaw 上限 120°。捕获中间呈现姿态才转 FREE，完整预设整组移动保留策略；活动成员与主窗分离；最小化/收起只改呈现。目标布局切换为 280ms smoothstep 加四元数 slerp，重定向从当前呈现姿态继续，减弱动效立即生效。眼动仅使用已授权的真实 EyeSamples，250ms 过期隐藏，无伪造零姿态或眼动日志。附件绑定 VM 独立：FLEX 相对源实际呈现，DETACHED 独立，ANCHORED 仅 Stage 坐标锚定、不冒充房间持久锚，FIXED 回附；源关闭不删工具，回附禁止覆盖源现有非空或可见会话。

### 运行验证

真实管理停靠栏按钮选择 2 个窗口、建组、Split 与收起成功；五种布局目标与呈现收敛，Linux targets 保持 2。普通 activate 不改变 Focus 主次与 targets，promote 才切换主次。组收起后两窗 minimized 且隐藏 Host 输入拒绝；恢复后 target 不变、HostBody init1、Linux targets 2；detach/dissolve 合法并保持锚点。Host resize 960×640→1056×704：preview 不分配，结束 IDLE、alpha1、content1056×704、init1；Linux 1440×960→1536×1024：preview targets2，结束仅增到 3，并有真实内容帧。

真实 GPU 面板截图已观察管理栏、分组选中、组 detail、收起架、附着翻译与最终单行脱离工具；它们只代表应用输出的面板本身，不是整幅头显光学空间画面。原生碰撞查询 Host/Linux 各 10 项（内容、拖动、4 边、4 角）共 20/20 命中；最终 Stage 重建后 STACK 重叠并分别 activate，再次 20/20；未注入手柄或手势，不据此宣称真实眼手/手柄操控通过。

翻译：实际列表翻译按钮可打开源 640×509 面板；Window.Callback 共享 INPUT 快捷键 off→on→off 且 Down/Up 均 consumed。固定非联网测试草稿 19 字（Debug 固定 fixture，不记用户正文/机密/本机序列号）。真实测量的脱离按钮转移同一 VM identity/draft，工具 640×509 并显示实际 host 帧；Follow 按钮为 FLEX，源组 SPLIT 移动后工具相对 offset 前后在 1e-7 内一致；组收起/恢复同步隐藏与恢复 FLEX 工具，Host/Tool 各 init1；ANCHORED 后源 FOCUS 重排，工具实际 pose 不变；源新开非空/可见会话时旧工具回附被拒绝且旧 draft 保留；关闭源附着面板后回附按钮回到原 VM/draft 且工具消失。最终追加验证：新单行工具实际 GPU 图、真实 Follow 按钮 FLEX；ARC 组真实 Activity.recreate 后应用 PID 未变、全部窗口 ID 未变、组 ID/ARC/members 保持，绑定 FLEX、同一 VM identity 与 19 字保持，新 scene attached、各窗 IDLE 且 contentFrame 为 true，Host/tool 有真实提交帧；STACK 重叠碰撞 20/20。单独 minimize 源时源与 FLEX 工具均隐藏；关闭该自有源后工具恢复显示、owner 绑定清除、草稿/VM 保持，无主回附被拒绝。

### 主线程对照与采样边界

两次对照均使用同一 Host 加 Linux 连续内容动画、静止几何与头显，各 30 秒；指标是应用主线程 Choreographer.doFrame 回调，不是头显 FPS、最终 GPU 完成或运动中全矩阵。交付 trace 边界 277832246117926..277862244277393，29.998159467 秒；本地报告为 `tmp/session-output-20261104-215034/report.html`，原 trace 为同目录 `performance-data/delivery.perfetto-trace`。报告包含 App、Spatial Engine、Binder、CPU 调度、内存五份六节分析与独立根因分类；实际浏览器渲染通过，五项内容完整、2692 个完整回调/21 个超预算样本与原始查询一致，页面无 JavaScript 错误。

|指标|旧已插桩未缓存版|交付采样|
|---|---|---|
|完整帧|1948|2692|
|Choreographer.doFrame avg|13.683717805 ms|8.288908917 ms|
|p95|42.4535836 ms|10.7806143 ms|
|max|—|15.002448 ms|
|>11.111111 ms 帧|973|21|
|ss.hit.geometry avg / p95|4.6793069 / 32.635273 ms|.324814641 / .4536641 ms|
|ss.host.depth avg / p95|1.9342266 / 2.48265 ms|.833882185 / 1.07336725 ms|
|ss.host.pose avg / p95|1.6741509 / 2.14301 ms|.582527265 / .77657285 ms|
|ss.host.submit avg / p95|.6414684 / 2.0847896 ms|.437055577 / 1.0051772 ms|

交付采样 21 帧超过 11.111111ms；最坏 8 帧合计 101.338803ms，其中 Running 66.750935ms、S 27.660468ms、R 5.837504ms、R+ 1.089896ms。每个锚点约 1 次 requestNextVsync、约 .03ms，没有运行时服务同步阻塞主因的证据。6 次后台并发 GC 平均 60.276ms，不是 STW；ScopedPause 平均 .753ms、最大 1.125ms，21 个慢帧仅 1 帧与其相交 .724ms；FullSuspendCheck 触及 1 帧 3.507ms，范围重叠不能相加。没有 GC 风暴、OOM、GPU 饱和或服务竞争结论；GPU 末端 fence 归属与实际光学帧节奏不可观测。

静态场景缓存已在 capture 前建好，30 秒内 ss.hit.clip/ss.hit.apply 为 0；不能据此推断拖动或头转同样无裁剪，也不覆盖更长运动与共存矩阵。采样 APK SHA-256 为 cdb84613664ca272d8caf961a0260540ad64f5d797248d8ad8cd670e2c0d6848；后续 UI/调试入口小修与列表顺序收敛不在该采样 hash 内。最终 Debug 构建成功，最终 APK 与设备 base.apk 的 SHA-256 同为 1c02215f56c0e9102bfce4cfcaf5ebf84579d0277b57290a3aa922da09f346a9，已保留数据安装。最终包经正常 Shared 入口和真实确认进入 Full，Host/Linux 串行自动打开、均 IDLE 且具有真实内容帧；GPU 输出列表按 Host→Linux 注册顺序稳定排列，逐窗“翻译”按钮实际打开源面板。关闭自有工具和对照窗后，通过 Full 主窗口的真实退出确认恢复 Shared，场景已分离且无残留应用窗口；性能证据仍只对应采样版本。

### 自动检查与证据边界

337 项单测/49 套件 0 失败/错误/跳过；多次 Debug assemble 与 checkModuleBoundaries 成功。theme verifier 0 error、1 项旧警告（ImmersiveEnvironment.kt collectAsState）；placement 5 files 0 violation、2 advisory（containment）。这些检查不构成手势、光学、跨复杂窗口性能或 Release 验收。20/20 为原生 entityOnRay 碰撞查询，真实 GPU 截图为应用面板输出，二者均不替代真实眼手/手柄或整幅光学观感；条件性眼动能力边界与降级未被本轮覆盖。

### 清理与剩余判据

本轮保留数据安装，未卸载、未清应用数据、未重置 rootfs；自有对照窗与工具卡已关闭，设备恢复 Shared 空工作区。已精确删除并分批核验本轮 195 个私有诊断 JSON/PNG，清除自有 simpleperf 数据，设备无 profiler 录制残留；perf daemon/分析会话已关闭。报告标签页释放后浏览器进程仍遗留，直到后续用户反馈时才按核实的实例关闭，不能把释放标签页记为进程退出。本地 trace、报告、功能证据和 GPU 输出截图保留于被忽略的 `tmp/`。四边/四角/组框/眼手切换、布局与动画、PICO 窗口共存光学观感仍待集中验收；Release 与 G0～G6 不在本轮。


## Spatial Shell点击路由与拖动失效修订

2026-11-05｜用户反馈应用商店顶栏无法切换、应用卡片无法操作，注视点可见但点击无响应；底柄与四边均可拖动，但过程卡顿。同时用户确认 Guest 应用与 Linux GPU 的流畅度接近，该改善作为保留基线，不扩张为整套渲染回退。用户上班前关闭常亮，允许有限调试和修复后安装；本轮 Windows adb USB 只读确认在线、`mWakefulness=Asleep`，SpatialStudio 进程不存在，不唤醒、不改常亮、不模拟佩戴或创建窗口。

### 公共输入与动态几何修补

应用商店仍是管理窗口的原业务内容，顶栏为同 owner 的独立附属栅格，二者共用 ModelUiInput。静态检查发现按下缺少 drag target 元数据时不走射线命中，且重建 MotionEvent 不携带 PICO SpacePointerInfo：已让真实选择包使用现有最近 Stage collider 回退，将空间 pressed 转换或按钮选择编码为标准 touchscreen/finger Down/Move/Up，捕获保留空间来源；原生 Up/Cancel 优先于迟到的 pressed 元数据，多指 action index 与真实鼠标事件保持。继续执行原 modal、隐藏、就绪和统一所有权门控，不借用视觉注视点、不按应用名称或层序猜目标。以上修补已静态与主机验证，但没有设备原生捏合样本，不能声称用户现场唯一根因已完全闭环。

手拖路径原先同一 sample 重复 invalidate、重复转换 viewer，且单窗移动递增全局几何 revision，导致无关窗口和平面也重采样。已去掉重复失效，复用同一 viewer，避免同值 Transform 写入；窗口、缩放与附属面板只标脏自身 family，纯视觉轮廓和边框透明度只使遮挡失效。成员/结构变化与 owner 重定位保留完整路径，当前 viewer、精确成对裁剪、原精度和两帧退役不变。没有调整拖动增益、0.3 跟随系数或惯性，没有降低分辨率/频率，没有修改 GPU 生产和提交链；设备息屏，未取得真实拖动 trace，不复用上轮静态 30 秒数据宣称本轮动态收益。

### 无图形验证与息屏交付

最终 Debug assemble、checkModuleBoundaries 与窗口模块 344 项单测/50 套件通过，0 失败/错误/跳过。无图形 JVM 烟测实际调用编译后的输入解码器，检查空间接触 Down/Move/Up、原生 Up/Cancel 终态优先及真实鼠标保留，通过；它不构成 Android View 点击、真实捏合或光学性能验收。SDK 仍为 BOM 6.1.9、SpatialUI 1.2.5；CLI doctor 的 PICO_HOME/Android SDK error 与项目已记录的 Linux Primer 预检缺口一致，未自动 setup、更新插件或安装第二份 SDK，编译和部署复用项目现有全局工具链及 Windows adb。

最终 APK 与设备 base.apk 的 SHA-256 同为 `f8a51d9ea81596adc362c136fb52977b4ebd0b7098fac67c1932b5cb7f4b2c20`。通过 Windows adb 保留数据仅安装，未启动应用；安装后仍为 Asleep，应用进程仍不存在。未卸载、清数据、重置 rootfs/Linux home 或执行 Release。应用商店顶栏与应用卡片的真实注视点击，以及底柄/四边的拖动手感，均保留待用户下班后复验，不标已解决或 Gate 通过。

### 浏览器环境纠正

上轮报告浏览器使用已有图形包装器启动，实际命令没有无头参数；工具释放标签页后该进程仍在。本轮按已核实的独立浏览器实例发送终止并确认 PID 消失，未批量终止用户浏览器。宿主 pacman 日志最后事务为 2026-10-28，项目内浏览器库与包装器亦早于本轮；未发现上轮新增系统图形库，本轮未安装或删除图形库。后续自动浏览器验证显式 `headed: false`，禁止有界面回退，关闭后核对本轮进程退出；规则已写入根 AGENTS。

## Spatial Shell主线整合与输入租期根因复验

2026-11-06｜用户再次反馈pinch极低概率触发、首次进入Full闪退及拖动卡顿，要求按Shell规格整合持续更新的主线，并授权常亮USB真机调试；中途不请求人眼配合，光学项目集中交接。工作分支为`refactor/spatial-shell`，master整合至`5bcb0fe`，保持ShellWorkspace/Controller与Stage呈现分离、单PRoot/Smithay及GPU主路径。设备Swan B3110、Android16/API36、OS6.3.0、增量build20261029154357；BOM6.1.9/SpatialUI1.2.5，官方中文索引语料仍标OS6.1，不把版本差异抹平。

### 整合范围与输入因果链

迁入主线共享凸三棱柱/碰撞实例池、窗口预备、48卡片对照、滚轮缓动、永久DRAG owner三段标题条、置顶/近距例外、常驻透视与650ms场景渐变。碰撞直接采用主线完整成员/优先级/观察点/几何快照，删除旧family显式失效、geometryRevision、独立宽相缓存及hostSortBias；视觉层使用统一ModelWindowLayers，纯轮廓/光标不改变真实命中几何。共享Compose节点记录、提交及退役保持Main Handler，隐藏边框目标惰性创建，Paint/Shader缓存。

修复前真实空间碰撞Down已经被业务View消费，但约2ms后Scene.tickFrame的expired→cancelInput→releasePointerOperations发送Cancel，按钮没有有效Up。根因为ShellInteraction.refresh第三参数原为nowNanos，Host/Guest等调用却传pointerId，立即被30秒租期判过期；不是仅凭点击没变化猜测手势识别。现签名显式要求owner/window/pointer并严格匹配，单调时钟独立采样，触控板换指保留原租期pointer，移除旧重载并迁移全部消费者。临时调用栈探针已从源码移除；局部MotionEvent不重复携带屏幕偏移或PICO空间坐标。

修复后Debug夹具从真实Scene collider进入生产spatialContact，Down保持到35ms后，Up在pressed仍为true且目标/坐标缺失时仍被接受并释放：capturedAfterDown/capturedBeforeUp=true、upAccepted=true、capturedAfterUp=false。正常Dock按钮展开、应用中心入口、原生顶栏设置、设置侧栏“功能”、实际Switch及“稍后”均触发真实业务变化；这证明碰撞/运输/捕获/View点击链，不证明实体手势识别器的到达率或物理pinch成功率。

### 最终Debug运行与GPU像素

最终APK与设备base.apk摘要均为`99ca83cdcfa9af63734f3020dfa40334692c8ab6e3edcdbf693bb86edda5b810`，versionName1.0/versionCode1、targetSdk36。Windows adb保留数据安装时关闭自动启动，随后在本轮授权范围通过正常LaunchActivity→Shared入口→实际销毁式切换确认进入Full，首次进入成功。Debug assemble/checkModuleBoundaries成功；窗口模块378项/57套件与app139项/15套件全部通过，0失败/错误/跳过。不是Release构建或验收。

最终包通过Dock正常启动Linux GPU对照，实际内容首帧就绪、targetsCreated=2；Debug对自己管理的Surface执行PixelCopy得到2570×1752真实GPU输出，画面含正常动画、按钮、分类与48卡片。Host设置/应用中心也从已提交GPU Surface取得1760×1200输出；应用中心“文件管理器→打开”真实新建一个Host窗口，1200×800、body初始化1次、已提交4帧，再关闭该自有窗口。前一版Host对照真实连续提交与最新48卡片画面亦有独立截图。旧capture-window只支持原窗口路径，在Full ECS目标报错，未冒充截图通过；已增加仅Debug的实际Guest目标复制路径并在最终包验证，生产呈现没有回读/CPU上传。

注视开关通过真实设置UI写入schemaVersion1的`shell.gazeCursorEnabled=false`；同一进程Stage.recreate后PID和Main/Dock稳定ID保持、配置仍为false，再由实际UI恢复原true。Stage重建后分类页重置到通用设置，重新选择“功能”才能操作注视开关，未按旧页面坐标盲点。滑窗为64槽/160ms、至少80ms真实新样本，稳定后临界阻尼移动；不让显示帧重复读旧样本增加置信，不影响点击目标。实际64×64光标GPU纹理中心RGBA为12/14/18/255，白边/小光晕、透明四角；边线端部透明渐变及平面柔光有像素证据。HandTrackingProvider实测STARTED/SUPPORTED，但当前无新鲜实体手样本，不能把订阅成功写成近手hover通过。

### 动态性能与诊断时序

授权40秒Trace包含30秒现有Main/Dock重叠、分离和跟随/惯性回放，不额外弹出矩阵窗口；采样APK摘要为`e8159636914ce79a6b93e9aec6b0d183cbbc09f75174dc108b14a2a5e907e8a9`，后续仅Debug取证改动不伪称同一采样hash。3553个完整正dur doFrame平均7.570821ms、p9510.742385ms、最大17.451614ms，72个超过11.111111ms；末尾dur=-1帧剔除。Trace有8192字节被覆盖，记录6095 buffer chunks、585 chunks及1131 patches丢弃，局部完整帧不等于所有子事件完整，不宣称无损。

可见self预算以Stage未细分工作约3.222ms/帧、hit约1.473ms/帧为主，Shell求解约36.3微秒/帧，Host record平均约283.7微秒/次（995次）；父子不重复相加，self含等待/未插桩工作，不全部等同纯CPU。无动态ss.hit.mesh_upload。两条尾帧有4.058/4.963ms FullSuspendCheck及3.728/4.580ms App睡眠，同窗HeapTaskDaemon工作；约65ms并发GC不是65ms STW，也没有泄漏/OOM/GC风暴结论。

Binder已沿flow配对Runtime binder:5428_B，reply仅23～45微秒且全程Running，无服务队列/锁主因证据；Top3帧Runnable最长149微秒，总等待不足0.6ms，没有调度饥饿证据。XR表3595帧归属com.pico.spatial.runtime，观测16 Miss/75 Early；Top3 App慢帧与Runtime Miss零重叠，全部72个慢帧中8个与6个Miss相交，仅相关、不推出APK GPU饱和或头显FPS。Stage未细分函数、分配调用栈、最终显示归属与真实头动仍缺证据，后续沿既有渲染专项，不新增平行优化清单或猜测性降画质。

回放最初出现3/663射线差异，均在同一帧移动后沿：Debug诊断在ECS位姿更新后、碰撞实例完成提交前比较了不同帧状态。只将诊断投递到完整帧提交后，点位/频次/精度不变，生产碰撞不加特判；最终回放2678帧、1070重叠帧、663次原生射线零差错。这不是实体pinch、移动头显或其它PICO窗口共存光学验收。

### 崩溃、证据与清理

用户原首次进入崩溃的既有记录为2026-11-05 20:38:24、PID18892、RenderThread SIGSEGV/SEGV_MAPERR，栈含SkiaDisplayList::updateChildren、RenderNode::deleteDisplayList和DrawFrameTask；与另一条主线RecordingCanvas主线程崩溃不混为同一事件。已迁入共享Compose Main所有权及入口/清理Main.immediate契约，后续正常进入、重建及限定回放未观察新应用崩溃；旧原生SIGSEGV唯一根因和长期稳定仍未证明。PID10763的后续退出为SystemUI USER REQUESTED/FORCE STOP，不当作另一条原生崩溃。

本地功能证据位于`tmp/shell-integration-20261105-204729/`：`lease-failure-before.log`、`ray-committed-replay.json`、`final-apk-normal-entry.json`、`final-apk-linux-state.json`、`final-linux-gpu-output.png`、`final-gaze-setting-off.png`、`final-app-center.png`、`final-apk-settings-stage-recreate.json`及`final-apk-app-center-launch.json`。性能完整Trace、报告数据、五主题输出/路由、独立根因分类和HTML位于`tmp/session-output-20261106-011933/`；SQL原始JSON在其`performance-data/performance-data/`，非历史输出的复用。PerformanceKB专用后端未暴露，按不可用回退使用当前Trace证据，不伪造KB检索或完整门控。

使用已有WSL→Windows工具runner及项目内忽略的配置调用Windows adb，未改Linux USB授权。261105更新提示只点“稍后”，既有261103环境、rootfs/Linux home和用户数据未更新、卸载、清除或重置。自有Host/Linux对照与文件管理器均关闭，最终仅保留Full主窗/停靠栏，输入捕获已释放，注视开关恢复原true；328个自有诊断请求对应656个精确JSON/PNG候选路径全部核验不存在，设备自有Trace删除，分析会话及自有perf daemon关闭，本地证据保留于tmp。浏览器未重新打开，未安装宿主图形库。

集中手测只保留实体pinch的页签/应用启动成功率、开关/延迟光标与近手局部柔光观感、四边四角/组布局/工具卡的真实操作与非线性动画、首次进入及持续使用稳定和复杂PICO窗口共存。自动运输、射线、局部像素及限定回放分别限定结论；Release、G0～G6和Shell最终头显验收不因此关闭。

## Spatial Shell光标节奏与外壳点阵静态交付

2026-11-06｜用户实测总体认可上一版，要求光标稍大、稳定后滑动更慢，四边外移并与圆角缩放标分离，间隙增加局部稀疏发光点阵。用户已出门且设备休眠，本轮不唤醒、不模拟佩戴、不启动应用或运行Guest；球面平铺及多窗口焦点区域只做调研/讨论，不实现或改写现有ARC/FOCUS语义。

### 实现与保护

光标平面由16mm改为20mm，黑点/白描边/小光晕同比放大25%；滑窗160→240ms、最少稳定停留80→160ms、临界阻尼ω20→9。64槽、真实新样本去重、250ms失效、噪声门限及点击链不变，不让视觉延迟改变真实输入位置。编译后的真实运动烟测中，目标于210ms从0变0.4m，300ms仍保持原点，500/700/900/1500ms呈现约0.0410/0.2713/0.3673/0.3997m，无过冲；这是主机模拟时间线，不是头显跟随体验。

四边线基准距正文50mm，局部发现带60mm，四角命中80mm、独立64mm视觉平面，连续圆角半径18mm；内容、四边、四角及底部控件保持互不占用。角标独占高亮时相邻线段立即清除淡出残影，视觉不再按hover缩放而破坏对齐。每个局部最长18cm线段与两排共12个稀疏点阵共用原64px纹理及遮罩，正常透明；点阵有小范围平面光晕，不创建逐点Entity或3D灯光。画笔、路径及Shader缓存，不变控制帧不重复分配请求对象，DstOut隔离及现有资源队列保持。

底部标题条/短柄同步移至正文下方125mm，保证窄窗展开条也不压到外移角标；实际标题面板、永久DRAG owner和发现区域消费同一间距。近手候选改为对实际边框/角标/底条测距，不再只测旧正文周长；仍使用物理9.5cm阈值、150ms新鲜样本及原root尺度，不记录手部位姿或伪造持续hover。

### 已执行检查与部署

窗口模块380项/57套件单测通过，0失败/错误/跳过；覆盖正文/边/角/窄窗工具栏互不重叠、圆角可点击及外侧对齐、点阵光晕不合并、外移近手候选、扫视保持/缓慢收敛和取消失效。另用临时Java入口直接调用编译后的ShellFrameLayout、ModelContours与ShellGazeMotion，60组尺寸/固定策略、1380次命中矩形不相交检查通过，导出真实轮廓和运动值；临时入口在验证后移除。几何预览不包含Android HardwareRenderer、光学合成或真实追踪，不冒充实机画面验收。

最终Debug assemble与checkModuleBoundaries通过；保留项目已记录的Gradle弃用/Debug签名配置警告，未构建Release。通过既有Windows adb桥执行保留数据、关闭自动启动的安装，本地与设备base.apk SHA-256同为`e0122aa6cb7ddf88e08716a20111fbe3d2e3a38497771fcb325f47111909f614`，无数据清除。部署前后mWakefulness=Asleep，应用前台进程不存在，未下载/安装环境补丁或初始化rootfs。

### 设计与未验范围

球面滚动平铺、整数列带、有限视口/park、多窗口焦点任务及无键鼠入口的有效目标见[空间桌面设计](../design/SPATIAL-DESKTOP.md)和[可行性依据](spherical-workspaces.md)。本节交付时这些能力尚未实施；现有逻辑/呈现分离可复用，但无限平铺与系统级手势仲裁不是SDK现成能力，不以有限ARC或隐藏全部窗口冒充完成。设计后续收敛不改变本节静态交付与未运行的证据范围。

新版本运行未验证；光标大小/节奏、注视与近手点阵、四角对齐、远移底条的发现与抓取均交用户集中手测。不继承上一版GPU像素、663次射线或定向进入的通过结论；物理眼手、持续稳定、复杂共存、Release及G0～G6保持原验收边界。用户提出上班期间暂停子代理后未再启动或复用，协作规则已写入根AGENTS。

## Spatial Shell三状态桌面集成与首轮调试

2026-11-07｜用户授权常亮设备 ADB 调试，目标是把三状态空间桌面的统一集成推进到可运行的 Debug 闭环。设备实测 `ro.build.display.id=6.3.0`、Android 16/API 36、fingerprint `Pico/swan/swan:16/BQ2A.260122.002-BP2A.250705.008/20261029154357:user/release-keys`，Spatial BOM 6.1.9；根 `AGENTS.md` 与路线图记载的 PICO OS 6.2.0 是历史平台基线，本节不改写历史，6.3.0 结论不外推。只使用 Windows 端既有 ADB 桥，保留数据，不清数据、不卸载、不构建或安装 Release；本轮调试授权内的业务窗口预算为最多三个自有窗（H=Host 对照、L=Linux 对照、F=Host 文件管理器），未改变用户自有窗口，未执行 rootfs 更新。

### 主机测试、构建与安装

最终干净源码执行 `:spatial-window-host:testDebugUnitTest`、`:app:testDebugUnitTest`、`:app:assembleDebug` 与 `checkModuleBoundaries`，实际 XML 为窗口 510 项 + app 139 项 = 649 项，0 失败/错误/跳过，JNI 导出 41 项；显式 Adb 注入相关 13 项既有脚本测试另计。最终 APK 为 95053118 字节，SHA-256 `b0f4ab67158f8408fb8f2f0fb46b4119c18862b1f2748487ce42a7564693828d`，Windows ADB 保留数据安装、未清数据/自动启动，拉回的 base.apk 摘要一致。随后按本会话授权从正常入口启动，真实 resize 到 1286×615，取得并检查 `host-gpu-output-pixelcopy`，content/instance ready 均成立；临时键盘探针和未经证实的输入/捕获修改全部撤回。构建/安装不代替下述有限运行证据，也不构成完整 DESK/ARCH 或 Release Gate。

### 真实运行与首轮证据

正常 Shared 首页启动后，经现有销毁式确认进入 Full，首次进入成功。Shared 快照 `desktopSchemaVersion=1`、`mode=FREEFORM`、`revision=0`、`transition.phase=IDLE`，`desktop.windows=[]`、`rows/tasks/residency=[]`，各类计数全 0。Full 快照 `stageMode=IMMERSIVE`、`attached=true`，`desktop.windows` 仍为空（没有业务成员），顶层计数 `windows=2`/`panels=2`/`componentLeases=29` 对应 `workspace-management` 与 `workspace-recovery` 常驻控制面：`region:1` 的 `REGION_NAVIGATION`/`REGION_HANDLE` 为 `NONE`，管理面 `BODY`/`WINDOW_HANDLE` 为 `VISUAL_ONLY`，恢复面板 `BODY`/`REQUIRED_PANEL` 为 `INTERACTIVE`。HMD 跟踪为 `STARTED`/`SUPPORTED`，回调样本有效（frames=90）。

Dock 用 Debug `model_workspace_host_capture` 从 Host GPU 输出复制到 680×720 像素，`captureSource=host-gpu-output-pixelcopy`；Shared 主窗另有 `window-pixelcopy` 1760×1200。Shared 确认弹层旧辅助路径返回的 `augment-view` 1160×351 只是 CPU 坐标检查，不能当 GPU 通过；另外两个 augment 仅枚举到尺寸，没有取图。

真实射线经 `model_workspace_spatial_input` 先点击 Dock“调试”开关 `(587, 658)`，实际 GPU 图出现 Host/Linux 按钮；再点击 Host 入口 `(178, 593)`。两份输入回执均 `accepted=true`、`visible/attached/inputEnabled=true`、`capturedAfterDown/capturedBeforeUp=true`、`arbiterAfterDown=CONTENT_HOST`、`upAccepted=true`、`capturedAfterUp=false`。这只证明落点、捕获与配对释放；第二次点击随即触发了下述崩溃，崩溃修复后 Host 已从正常入口重新打开成功，见下节。

### Host 首开崩溃的修复与有限复验

Host 对照窗口首次启动曾使应用进程崩溃：11-07 16:34:17.350 AndroidRuntime 抛出 `IllegalArgumentException: MutableState containing false cannot be saved using current SaveableStateRegistry`，栈位于 `SaveableHolder.register/onRemembered`。源码定位为 `HostContentSessions.safeUiValue` 的自写纯值白名单拒绝了 Compose 包装状态；对照公开[SaveableStateRegistry](https://developer.android.com/reference/kotlin/androidx/compose/runtime/saveable/SaveableStateRegistry)的默认 Bundle 规则后，改为复用平台父 registry 的 `canBeSaved` 合同，未吞异常或全量放行。崩溃后新进程回到 Shared、注册表为空的事实保留为当时结果。

修复后经原正常 Dock 入口重新打开 Host 对照成功：真实 `host-gpu-output-pixelcopy` 为 1760×1200，HMD 跟踪为 `STARTED`/`SUPPORTED` 且 `callbackSample=true`。Host 内真实空间射线操作 `WORK` 分类切换、暂停、选中 `APP07` 与 `SPEED2X` 均成功，输出图像确认 WORK 绿色 16 panes、PLAY、APP07 绿色选中与 SPEED2X；没有使用 `performClick` 或二维 tap 绕过 XR。该复验只覆盖 Host 对照窗口的启动及上述控件，不覆盖三状态桌面、整理/导航、驻留、会话或性能。

### Linux 内容就绪修订与真实像素

上一版 Linux 对照已存在真实像素，但 `contentReady=false`；根因是同尺寸 resize 通知仍增加逻辑 geometry revision，而复用真实 Surface 后 native 就绪被错误绑定到逻辑修订号。修复为同尺寸不再增加 geometry，native 准备条件改用真实当前帧、无 pendingTarget 及实际像素尺寸；上游 Surface handle、实例、presentation revision/generation 检查保持。

最新安装版 Linux 对照的 `contentReady`/`instanceReady`/`instanceFrame`/`prepared` 均为 true，`geometryRevision=contentRevision=3`、`targetsCreated=2`，真实 `guest-gpu-output-pixelcopy` 为 2570×1752。该证据证明 Linux 对照的首帧出图与就绪判定，不证明模式转换、停放/恢复或性能。

### Debug 辅助修正与当前限制

Debug 顶层 `minimized` 的 Elvis/`==` 优先级错误已修正，实际最小化后快照与事实一致；快照补充逻辑/内容修订、真实 prepared、正文与标题生产者就绪、呈现实例及实际租约。统一 GPU 捕获支持 Host、Guest 和指定附件，管理面可通过原 Scene 最小化以排除其对焦点正文的实际遮挡，不把遮挡后的透明 PixelCopy 误报为渲染失败。`model_workspace_spatial_input` 只支持 Host raster，Linux 请求的 `no_raster` 是测试适配器限制，不是业务原生输入故障，也不据此声称 Linux 输入通过。

临时驱动曾误传 `window_id` 而接口要求 `windowId`，由此出现的 Host/F 取图 `IllegalStateException` 不属于 GPU 或生命周期故障；纠正字段后同尺寸真实 GPU 取图成功，试探性的捕获生命周期改动已撤回。键盘检查的绑定 `22:7` 与候选 NEXT_WINDOW、捕获/IME/模态/录制门控均正常，但当前 ADB 组合键未取得生产分派回调证据，不能写成真实快捷键通过，也不能据此认定系统或应用已定位故障；相关 attachment 试探与临时探针全部移除，物理键盘分发待验。

### 三状态、实际尺寸与角色

通过正常 Dock 桌面入口完成取消预览与应用无界：取消保持自由态与修订号，应用只加入显式选择的 H，L/F 不被顺带移动；随后通过同一公共控制器加入 L、显式上下文/窗口导航和列宽调整。H 的真实目标为 1734×1119，L 从真实 2237×1119 改为 2181×1119，内容与逻辑修订同步推进、prepared 与输入门控成立，均有实际 GPU 输出。普通 Host 正文控件点击没有移动画布。

无界→聚焦把宽列带拆为两个可读任务，切换任务并分别保持原 ID；H 的连续位置与 1670×1055 真实内容目标经预览/提交与 GPU 输出闭环。聚焦→无界恢复原 31/39 格列带，无界→自由恢复 H 1760×1200、L 2570×1752。自由→聚焦同时选择 H/L 因 L 当前可读高度超出焦点包络被明确拒绝为 `NO_FEASIBLE_LAYOUT`，源自由状态、修订和尺寸未变；仅选择 H 可成功，L 保持自由，之后可返回自由。该拒绝遵守自由→聚焦不拆任务、不偷缩当前尺寸的设计，不作为故障修补。六个有向转换已有对应操作证据，但不覆盖全部布局/约束组合。

管理成员曾出现真实正文已就绪、标题已有 448×96 GPU 输出而控制仍为 `VISUAL_ONLY` 的循环依赖：公共组件把正文 ready 绑定到标题可见，标题 drawable 又依赖尚未启用的永久 drag owner。现分开正文与 handle readiness；标题以自身已提交帧、绑定和 panel 可见判定生产者就绪，不拿父命中开关反向认证像素，持有中的 handle 租约仍保持到释放，模态阻塞优先。定点复验正文真实射线、标题帧与两个 handle 的 `INTERACTIVE` 成立，完成后不再显示永久“等待界面就绪”。物理抓柄、旧热点命中矩阵与连续拖缩手感未被该快照替代。

最终干净 APK 另用 H/F 完成同列叠放、公共列宽 23 格及共享高度边界：真实内容分别为 1286×615（11 格）和 1286×447（8 格），prepared/输入及业务 ID 保留；F 跨至新工作区再回原列，行数确实从 1→2→1。转聚焦形成一个包含 H/F 的双窗口任务，解散后恢复自由态与 H 1760×1200、F 1200×800 原尺寸，身份均不变。H 的对应 1286×615 实际 GPU 图在最终 APK 已检查；F 该叠放尺寸的独立 GPU 图及物理共列位置/间隙仍未单独取证，不扩大为整套拖放验收。

### 真正 park、业务状态与 Stage 所有权

三业务 ID 保留、暖预算为 2 时，实际淘汰 H 的 ModelWindow/呈现实例，再恢复同一个 ID。最初复验暴露对照状态回到 ALL/播放/1X：Compose 反向销毁顺序使保存 effect 晚于子 provider 注销。现将业务 UiMemory 的保存 effect 放在内容之后，活动 registry 只保留弱引用，并继续使用父平台的保存策略；新增三个真实 Compose runtime/默认 `rememberSaveable` 生命周期回归覆盖替换、重叠旧实例迟到销毁与会话隔离，不复制保存算法。设备恢复 GPU 图保留 WORK、暂停的 PLAY、APP07 选择和 SPEED2X。F 也发生真实 park/恢复并保留 Downloads 蓝色选择；目录导航操作没有取得成功证据，不能写成已进入测试目录。

真实 `Activity.recreate` 首次曾失败为 `PRESENTATION_UNAVAILABLE`：旧/未 attach 的 Stage 已有帧回调，冷恢复在有效 presenter 接管前执行。统一 tick 入口现要求 active、实际 content 已 attach 且自身仍是唯一当前 presenter，不加延时或重试。定点复验返回 `surfaceRecreated=true`，新 scene/新实例、原 H/L 身份、FOCUS 状态和真实首帧成立；隐藏本应用管理面后，H 1760×1200 GPU 图仍为 WORK/PLAY/APP07/SPEED2X。旧回调隔离另由主机回归覆盖，未在真机随机注入追踪丢失或崩溃。

### 媒体业务会话与显式 ADB 传输

关闭本轮 F 后才打开 M，业务窗始终最多三个。设备缺少指定样例时，仅按既有清单下载和校验 14423025 字节的 30 秒 Big Buck Bunny，SHA-256 `badb5340b91a89f7b9910dc42f507bb2afdf857e054012c100d56ea3bde775a6`；给现有 `push_test_cases.sync` 增加可选显式 Adb 注入，复用原差量同步与 finally 清理，CLI 默认不变。13 项既有保留/路径测试通过，实际单文件 diff 上传并核对设备摘要，没有初始化或覆盖用户测试树。

Full 媒体曾收到控制 Service 回执却不暂停/Seek，根因是 `controlMediaPlayer` 只查 Shared Activity 端点。现按实际工作区模式路由：Shared 保留原端点，Full 使用已有 HostContentSessions 的业务控制器，Close 关闭原业务记录，不为操作重建 UI/播放器。最终媒体修订版实际播放，播放保护原因为 `MEDIA_PLAYBACK`，最小化时保持暖驻留；服务 Pause/Seek 到 10000ms 后，使 M 成为被预算实际淘汰的实例，业务快照仍为 PAUSED/10000ms。恢复同 ID 后真实 1920×1080 GPU 图为暂停的 0:10/0:30，随后 Routed Close 确实删除 M 业务记录。声音、光学和 Surface 持续播放体验未证明；文件夹按钮射线被接收但未出现文件 modal，不按该回执宣称弹窗流程通过。

### 有界 CPU/驻留采样与缺失的帧证据

采样 APK 为 `0c5920a87e2fe27488b5217deff3dcf59cbe88ee6f7689456b2d34fe576232ef`（95052246 字节），H/L/F 初始真实内容统一为 1734×1119、2181×1119、1175×783，清晰度/密度及既有 GPU 路径不降级；同一应用内容与设备设置，稳定 5 秒后各采 30 秒自由态与无界态。无界态保留三业务身份，但按真实视口策略减少活跃呈现，不能把该工作负载差当成同功能渲染器提速。改前版本没有获授权前的同条件数据，因此不存在“改前提升百分比”。

首轮 8 MiB 非流式 ring buffer 覆盖超过 62 MB、只剩不足一秒且缺失 App 身份，保留为采集失败证据，不用于统计。按 [Perfetto 缓冲说明](https://perfetto.dev/docs/concepts/buffers)保留同一内存容量并每秒落盘，只做一组定点修正：有效 trace 边界分别为 29.960s、29.985s，通过 pico-cli 离线 daemon/query 分析；App 身份由真实设备 PID、主线程和 trace 的 upid 对照，不依赖 Tiled 缺失的 process.name。自由样本仍报告 7 个 sequence packet loss；无界没有同类丢失，两份均有 `config_write_into_file_no_flush` 提示，不宣称零丢包完整帧证据。

|CPU section|自由 p50/p95/max（ms）|无界 p50/p95/max（ms）|
|---|---|---|
|`ss.stage.tick`|7.213 / 9.985 / 18.355|4.745 / 6.074 / 14.536|
|`ss.desktop.prepare`|0.051 / 0.117 / 0.586|0.052 / 0.229 / 3.604|
|`ss.hit.tick`|1.755 / 4.620 / 9.976|0.620 / 0.980 / 3.426|
|`ss.host.record`|0.105 / 0.169 / 0.392|0.101 / 0.243 / 0.895|
|`ss.host.sync`|0.368 / 0.564 / 1.061|0.377 / 1.266 / 7.078|

两份 `ss.stage.tick` 有效 section 数为 1923/2476，超过 10ms 的 CPU section 为 94/5，不是头显长帧或丢帧计数。无界中规定的一次 NEXT/PREVIOUS_WINDOW 往返和一次 H 列宽 31→32 在主机开始后的 1.00s/8.64s/16.13s 发出，均等到真实 IDLE；没有设备端运动区间精确锚点，因此只交付全段分位与最大值，不把静止稀释后的数值当作纯运动峰值验收。

采样结束真实驻留数从自由的 3 到无界的 1，scheduler targets 为 6/4，component leases 为 65/39，frame hit/occlusion/draw 各为 36/10，residencyFailures 均为 0；但进程总 PSS 从自由采样前 499831 KiB 到无界采样后 519167 KiB，不能宣称内存下降或长期无泄漏。两份 FrameTimeline 均为 0，PICO Spatial diagnose 缺少 `OpenXRClientSpatialDetailFrameTime`，只使用普通离线模式：未证明 GPU/合成器帧时、真实 FPS、热稳、长期泄漏、复杂环境共存或 ARCH-09；后续仅键盘诊断修订也未重复采样。

### 主机纯模型规模证明

临时入口用真实生产类装入 10,000 个冷窗口：`coldWindows=10000`、`initialProjected=1`、`revealedProjected=2`；选中远端 `targetRectX=12399.359999998193` 减 `viewportX=12398.97417962828` 后 Double 重基为 `0.3858203699128353`；`neighborhoodSize=4`、`factsReads=4`、`baseReads=3`、`factsScans=0`、`baseScans=0`，目标 `interactive=true/preview=false/comfortable=true`，10,000 个身份全部保留。临时单例 JUnit 0 失败，0.201s 仅是本机纯模型执行时长，不是设备帧成本；该证明限制在局部选取/投影算法，不扩展为 10,000 真窗或驻留 Gate。

### 证据、清理与未验边界

本轮设备截图、快照、按请求 ID 的回执、原始 trace、可复现 SQL、主题/汇总/HTML 报告与未定根因分类只保留在被忽略的 `tmp` 证据目录，不进入 Git；设备序列号、本机绝对路径、机器配置与截图负载不写入仓库，未记录用户正文。结束时仅关闭本轮自有业务窗并确认注册表为空，恢复本应用管理面；只删除摘要仍匹配的本轮上传样例，保留其父目录和用户测试树。未卸载、未清数据、未覆盖或重置 Linux home、未改用户窗口，未安装环境更新或构建 Release。

HTML 已由性能 skill 的正式生成器产出，元数据/主题、未知帧值与 JavaScript 语法已静态检查；只修正本轮报告中模板把“证据不足”标为 Medium、缺失帧数默认 0 的显示，不改宿主 skill。无头 Chromium 启动失败（进程记录为 failed(127)、无 PID），没有标签页或本轮浏览器进程遗留；未安装宿主图形库、未切有界面回退，HTML 浏览器视觉核验未完成，不影响上述 Android 真机 GPU 证据。

已覆盖上述三状态转换/拒绝、有限整理/导航、实际 park/恢复、一次 Stage 重建、Host 会话与媒体控制和短样本 CPU/驻留观察；不是完整合同全通过。物理捏合、拖缩/重排连续手感、曲面舒适/遮挡与文字可读性、区域入口完整无键鼠流程、真实键盘分发、文件目录导航/媒体文件 modal、Linux 输入适配器、完整 GPU/合成器帧时及热/长稳仍待相应证据；不提升 Release、G0～G6 或未覆盖 DESK/ARCH 合同。

## Spatial Shell整理菜单与固定边缘点阵修复

### 用户事实与根因

2026-11-08，用户报告点击“整理”后右侧菜单文字极小、无法阅读，窗口边缘点阵像是随视线平移；要求点阵原本固定在边缘，视线只激活附近的点。这两项按用户实测事实记录，没有重新运行旧版来确认，也不以此前视觉成品或整合验证覆盖本次反馈。

菜单根 Column 只声明 fillMaxWidth，却由入口强制设为 0.46m，未给附件内容明确宽度；本次改为 340dp 实际测量，按所属 contentGeometry 的每像素米制呈现，复用已有 Full 面板背景、原 PicoTheme 文字和 SDK 按钮，不放大全局字号。Frame reveal 原先将整块点阵贴片中心连续赋为注视/近手落点；本次让显示贴片仅在窗口固定格距的整数位置切换，首尾限位也保持同一相位，视觉点的窗口坐标不因激活点变化而平移。四条真实边缘命中域、角标、注视光标及输入所有权不变；仍复用原每边 64px 目标，不增加逐点实体或 GPU 目标。

接口沿用 Spatial SDK 6.1.9 的 [SpatialView](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html) 和 [AttachmentPanel](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/-attachment-panel.html)，不改 Stage、公开输入 API 或附件生命周期。中文站根 llms.txt 本次返回首页，未把首页作为接口依据，改核对版本匹配的官方 API 页面。

### 构建、安装与有限运行

设备只读属性为 PICO OS 6.3.0、Android 16。本次 Debug APK 为 95053782 字节、SHA-256 `22d52433cc55887dc0586e2b9c19edb6ace87cc81bb5480cb270cdbe1ced388c`；经既有 Windows ADB 入口保留数据覆盖安装，start=false，已装 base APK 摘要相同。覆盖安装按 Android 常规结束旧应用进程；安装前有一张用户 Guest 业务窗，没有通过清窗命令、卸载或数据重置处理它，运行检查只在更新后业务注册表为空时进入 Full，不以用户窗口做测试资源。

执行 `source scripts/lib/linux-common.sh && bash SpatialStudio/gradlew -p SpatialStudio :spatial-window-host:testDebugUnitTest :app:assembleDebug checkModuleBoundaries --console=plain`，513 项窗口测试、0 失败、0 忽略，Debug 和模块边界通过；本轮未重跑 app 的 139 项旧整合测试。新增三项行为回归覆盖同一格内不移动、跨显示邻域仍为同一组窗口坐标格点、极窄/长边和两端限位仍不失相位或侵入角区。UI 样式检查将两个修改组件与实际 PicoTheme 父层 ModelPanels 一同检查，0 错误、0 警告；单独只扫组件曾因缺少祖先而报 R1，未通过添加重复主题绕过。

运行预算为一张自有 Host 对照窗，无 Linux 新开窗、无矩阵重跑。正常启动、稍后入口和空业务状态下 Shared→Full 就绪后，从 Dock 的既有 Host 入口开窗；首次等待使用了不属于 windows 节点的 contentReady 字段而超时，读取真实 prepared=true 后修正检查条件，没有再开窗或重试原动作。以既有桌面命令将该窗纳入无界桌面，取得常驻标题；通过实际 Stage 碰撞几何接触 fixture 点击所属“整理”按钮，菜单稳定后 PixelCopy 真实 GPU 输出为 680×476，标题、作用域说明和按钮均可辨识且未裁切。该接触 fixture 证明所测目标的运输/绘制，不证明实体捏合识别。

从实际菜单“取消”退出，确认所属面板退役，再恢复原自由多窗，仅关闭本轮唯一自有窗并收起 Dock 调试控件；结束业务注册表为空，Stage 保持 Full。PNG 与去除头眼位姿的结果摘要只保留在被忽略的 tmp 证据目录，不进入 Git；未点击环境更新、启动额外 Guest、卸载、清数据或构建 Release。

### 未证明项

GPU 像素不等于头显光学字号验收，固定格点回归不等于实际眼动/近手观感。待用户在最终安装版确认：整理菜单同距离阅读是否舒适；沿边缘移动视线时原格点不平移、只有邻近点被激活；四边拖动及四角缩放是否维持原手感。局部亮度切换、遮挡共存、性能/热稳与 Release、G0～G6 均不因本次有限检查提升状态。


## 空间桌面可用性反馈与重构审计

### 用户事实与本轮边界

2026-11-08，用户实测聚焦桌面选择小面板不能滚动，应用较多时无法选全；文件管理器与 Firefox 设置聚焦后只有一窗可见；加入聚焦后无法正常拖动。用户要求管理面复用正常窗口的容器、底栏与边框，后台任务以缩小动画收到左侧纵列，展示不持续刷新的低分辨率冻结缩略图；管理成员的移动/尺寸入口必须可发现且能操作，不能把旧外壳直接全删。无界桌面也未达到预期，目前没有更具体的用户复验步骤，不据此改掉已确认的无界列带/曲面设计。

用户另要求注视附近有高亮边线和固定点阵；系统确认 pinch 抓握后，不依赖继续注视，亮度、光晕和高亮邻域都增强；近手直接抓取需足够容错。要求评估模拟器是否适合调试，由 Agent 依实际能力选，不强制使用。以上报告作为失败事实，不重新操作用户两窗来确认。

### 只读现场与源码事实

本轮仅通过既有 Windows ADB 读取当前 Debug 结构，不启动、切换、缩放、关闭或重新分组用户窗口。快照为 FOCUS、revision=10、活动任务5；两张业务窗分别属于任务5和14，各含一名成员，后台成员保留业务记录但没有当前呈现实例，转换ID14处于IDLE且无失败。这说明当前实际不是两成员同一任务；不能从末态快照反推出用户当时点击序列，也不能据此把用户报告归为误操作。

正常窗口页 ModelWindowList 的选择按钮统一发 SwitchMode，而 ShellDesktopController 在目标模式等于当前模式时直接 Unchanged；因此“已在聚焦时选择多个窗再点聚焦”不是合并为一个任务，属于入口语义缺口。真正 CreateTask 与加入当前任务是其它入口，当前页面没有把这种差别交代清楚。ShellFocusLayout 对一个活动任务会投影全部非用户最小化成员，本轮未证明它在同一任务内漏投一窗。

ShellDesktopPresentation 只创建预览候选和无界边缘卡，未创建聚焦后台任务的左侧空间架；FocusIndex/FocusRegionBody 仅在控制面内显示文字索引。ShellSceneController 的收纳目标只作小幅左移及淡出，未设置缩小目标或对齐真实任务架槽位；背景正文变为冷条目后没有卡片替代，不能称为已实现台前调度式收纳。

ShellDesktopControls、FocusIndex、ShellRegionControls 把多组动作放在固定高度列表之外，列表仅分剩余 weight，必须重新审计最小视口和完整输入链，不能因为存在 LazyColumn 就认定能滚动。本次读到恢复面 prepared=false、hostFrames=0、uiView=0，以及可见管理成员 titleFrameReady=false、仅一项 Frame hit lease；这只是当前就绪快照，不单独证明用户操作时滚动/拖动失败的唯一根因。

管理成员保留 WINDOW_HANDLE 的策略，但实际新抓取还依赖真实标题帧；FOCUS 标题拖动只构造受区域约束的 MoveFocusMember 预览，TILED 标题拖动只寻找其它成员接收位置，不能等同自由位姿拖动。区域另有专用抓手，但它不是成员抓手，不能把“存在内部命令/区域柄”当作用户能移动成员的证据。

当前 head/hand provider 均为 STOPPED/NOT_IN_FULL_SPACE，无有效回调样本；逻辑 StageMode=IMMERSIVE/attached 不等于系统此刻仍在有效 Full Space。因此没有继续动态复验、造样本或唤醒设备，标题/工作台就绪末态也不能解释为用户在前台操作时的唯一故障原因。本轮只读了现有 native 轮转日志的事件名称统计（846行，含frame_presented/frame_upload/window_visibility），没有记录正文或窗口像素；产品没有完整的桌面命令操作日志，不能由这些事件还原建组点击序列。

ShellHandProximity 明确只采掌心/食指尖做视觉接近，没有独立 pinch 识别或输入派发；生产拖动沿 SDK 实际 targetEntity/SpatialDragValue。当前 Frame 的 TARGETED/GRABBED 主要共用同一画笔，只提高 alpha，边缘 focusGain=1，且 GRABBED 取决于拖动而非完整确认按压状态；因此不能据此声称已有独立近手抓握、扩大高亮范围和更强 Bloom。

### 调试载体与未证明项

Linux CLI doctor 读取 BOM6.1.9、知识选择6.1、CLI0.6.0；其 Linux PICO_HOME 未配置，不能据此认定项目全局 SDK 不存在。项目构建由 linux-common.sh 独立发现 SDK/JDK；本轮未 setup、安装第二份工具或运行依赖该缺项的 CLI 模拟器/MCP。Windows ADB 既有桥单独返回 version1.0.41，现场读取沿该链，不走 Linux 客户端。

Linux doctor 概览原值为 CLI=`0.6.0 (public)`、Plugin=`null`、SDK=`found/6.1.9`、PICO development knowledge=`6.1`、Emulator=`null`、Editor=`null`；Node v24.21.0/npm12.2.0 可用，整体 FAILED 由 PICO_HOME/Primer 环境检查产生，版本最新性未刷新。这不枚举或否定 Windows 已有工具，不自动 repair；未把 Linux CLI 的未配置状态写成真机不可调试。

主代理亲审 Host 的 GraphicsLayer→Main RenderNode/HardwareRenderer→SurfaceRenderTexture 和 native 每窗FBO/最终blit：现有共享VideoMaterial仍是实时源，Debug PixelCopy/Bitmap不能直接变成冻结缩略图。Guest的tree.rs/linear.rs明确含CPU mmap与纹理上传，之后才GPU合成/输出；已修正协作规则里“L1 GPU copy”的误导简称，不据路径名宣称GPU-only或零拷贝，也未把这项调查扩成导入路线重写。新冻结方案必须从已有合成结果一次GPU降采样，源帧认证、fence、取消/退役与预算留在实际生产者边界；尚无低清冻结成品，不能标为已实现。

调试载体选择真机。既有[Windows PICO模拟器记录](#pico-emulator-61-管理页窗口化导航)记录x86_64/无KGSL、空间screencap不含合成窗口和Stage默认面板不渲染；[本地模拟器](../guides/LOCAL-EMULATOR.md)只运行QEMU/PRoot/Weston Guest，不运行Android/PICO宿主，不能代验Full。此处依据已有版本记录，未枚举当前Windows模拟器或假定新版永远不支持；由于真机已有实际GPU取图入口，本轮不下载/启动模拟器碰运气。光学、近手和最终动画仍必须目标真机取证，静图不证明连续运动。

官方[台前调度说明](https://support.apple.com/zh-cn/guide/mac-help/mchl534ba392/mac)确认一个群组的多个App共同展开、其它组在左侧；冻结低清图是本项目用户要求，不假称Apple采用同一实现。已读[PICO中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)（语料OS6.1）、[空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)和[HandTrackingProvider API6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/trackingpack/tracking/com.pico.spatial.tracking.hand/-hand-tracking-provider/index.html)：关节姿态不等于确认pinch，直接近手需要核对真实SDK事件及目标，不用接近推断抓握。

本轮未改产品代码、未构建或安装新APK，没有宣称故障已解决。正式规格、当前实现/指南、进展和路线图已同步；执行由[可用性实施Plan](../progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)在新会话组织。后续相关调研合并一个Scout、已定执行合并一个Sonic工作包，主代理亲自审计与验证；本次已启动的两个只读Scout已结束，未再加开、复用或派审计代理。


本轮文档静态检查：TODO校验235项通过，11份修改/新增文档的772条本地路径与锚点全部存在；未运行产品测试、Gradle构建或安装，未生成临时探针/驱动。代码与设备故障状态保持未解决，下一步严格按已保存Plan在新会话实施。

## 空间桌面可用性重构静态交付

### 范围与实现

2026-11-08，按[可用性Plan](../progress/SPATIAL-DESKTOP-USABILITY-PLAN.md)实施上述用户反馈。本轮主代理审计状态、算法、GPU/资源与输入所有权；只派一个Scout合并SDK/平台事实调查、一个Sonic批量迁移UI和中英文资源，没有审计子代理。本轮未执行单元测试、启动应用、进入Full、开业务窗、运行Guest、截图或注入输入；只构建和保留数据不启动安装，不把此前授权或旧版证据移作本版运行通过。

- 工作台复用普通ModelWindow/Host栅格/Frame/toolbar/resize，保留不可关闭和最小化的恢复角色；有界Lazy视口承载列表与编辑项，跨页共用选择。CreateTask与MergeTask明确区别于全局SwitchMode，同模式多选不再被模式无变化吞掉；容量不足提出合法真实尺寸预览，保存原自由尺寸，不暗拆任务或拉伸正文贴图。
- Host从原GraphicsLayer经HardwareBufferRenderer生成GPU源，等待真实fence后，以硬件Bitmap在独立SurfaceRenderTexture绘制一次全尺寸过渡帧和低清图；共享节点仍由Main录制/提交/销毁。Guest在原compositor线程从认证FBO之后GPU复制，保留方向、圆角与alpha，异步轮询fence，不重导入窗口树、不改变原L1路径、不CPU读回。
- 左侧任务架使用稳定任务身份与固定参考，可见最多3卡，滚动/翻页访问其它任务；后台图不订阅源更新。统一调度器将独立全尺寸冻结帧缩小到实际卡槽，再由低清图接替；恢复先认证正文再展开并交还输入。快速反向保留原轨道值/速度；出架起点使用原页槽，入架使用目标页槽，翻页只重定向相关在途轨道。
- 管理成员保留真实可抓标题及就绪前底柄，拖动显示合法预览；整体底柄按曲面实际包络定位。无界整理态共享宽高分隔有自己的真实命中，拖动只预览，松手应用一次，取消不提交。正文滚动、导航带和任务架滚动分开。
- SDK6.1.9实际事件含DirectPinch、pressed和targetedEntity，沿原确认/捕获链使用，不以接近或视线推断捏合；局部Frame/区域/分隔命中厚度8cm，正文仍为薄平面，不跨主体改派。确认按压即增强亮度、halo和激活邻域；窗口格距/相位固定，缓存画笔/Shader，不建逐点实体或全场Bloom。

低清长边384px、保持比例，输出队列上限2；低清缓存预约32MiB、包含全尺寸过渡与Host源scratch的合计预约96MiB，按RGBA和256字节行对齐计算。此为有界预约而非vendor实际buffer分配；Debug标记allocationMeasured=false。失败保留旧拓扑并拒绝交接，不重试或改CPU路径；关闭、替换、取消和Stage退出释放所属代际，退役显示图延后两显示帧，不把缓存图当业务正文。

接口依据为[PICO空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)、实际BOM6.1.9公开事件/输出类及[Android HardwareBufferRenderer](https://developer.android.com/reference/android/graphics/HardwareBufferRenderer)、[SyncFence](https://developer.android.com/reference/android/hardware/SyncFence)。frame-commit仅表明输出入队，消费栅栏另由Android处理；不宣称公开SDK已保证停止生产后SRT永久保留最后一帧，该实际显示仍待目标设备证据。

### 实际静态检查与安装

执行以下编译/静态任务成功；compileDebugUnitTestKotlin仅编译回归源码，没有执行测试。新增消费者行为用例覆盖同模式建任务、自由/管理混选合并、合法尺寸保留自由偏好、固定轴无解及冻结交接失败不提交；原固定格点回归按实际绘制贴片几何维护，不据未执行的源码声称通过。

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

arm64 native与Kotlin编译、42项JNI导出和模块边界检查成功。六个修改UI文件及实际PicoTheme父层的skill样式检查为0错误、0警告；不新增主题或覆盖原生色表。早期编译发现的GLES实参和局部变量重复已修正，最终上述任务成功；未构建Android Release。

最终Debug APK为96009190字节、SHA-256 `fd1648ac37bd18356c958a31ce809b68bddd271006cfc568c15a95346dd394ad`；沿既有Windows ADB桥调用项目安装助手，Debug、allow_data_reset=false、start=false，返回data_reset=false，设备base APK摘要与成品一致。覆盖安装可能结束旧进程，未调用卸载、清数据、清窗、环境重置或应用启动。构建仍用既有发布清单及本地testing供给，不触发rootfs/补丁安装或修改SDK；设备系统/build未在本轮重新取证，最近已知版本范围见前述审计与集成记录。

### 交用户手动检查

1. 正常进入Full，将工作台缩到最小合法尺寸，滚到列表末项；在已有聚焦状态选文件管理器与Firefox，确认预览/应用后为一个任务且两份正文同时可见。
2. 建另一任务后切换一次再切回：观察实际缩小/入左架/展开，无突然消失；后台画面冻结、方向比例正确，翻页及中途反向不跳到其它槽位。
3. 检查成员标题拖动、聚焦位置与尺寸预览/取消、整体底柄，以及无界共享宽高分隔和导航带；正文滚动不搬画布，取消不提交。
4. 检查整理菜单与工作台阅读大小；沿边注视时格点固定，只激活邻域；不注视而近手pinch时可抓，确认后更亮、光晕更宽且移走视线仍保持，释放/取消正常。

上述运行、真实GPU冻结像素/SRT停止生产后的显示、实际buffer占用、实体近手/远手、光学、性能/热稳、Release和G0～G6均未在本轮证明。模拟器不启动，沿用既有无KGSL/Guest与空间截图限制的载体判断，不能用模拟器或编译代替目标真机。

本轮文档静态校验：TODO235项通过；12份相关文档的784条本地路径/锚点均存在，0断链。没有新增临时驱动、探针或测试运行产物；已有工作区修改、用户数据及Windows桥配置保留，未提交或push。

## 边缘渐隐亮度基准与pinch触发修订

### 用户事实与范围

2026-11-08，用户认为当前窗口管理器整体不符预期，要求暂停，待其与其他AI讨论后提供完整调整方案；既有代码保留，不继续按旧Plan扩展桌面。用户确认已看到抓握后增强，但发现态被压暗，原本应有的边线/点阵“两端渐隐、中间亮”缺失；补充纯手势不易触发，单根手指Poke也能抓取，应仅拇指与食指pinch触发。以上作为实测失败事实记录，未重跑旧版确认。

### 源码修订与边界

ModelControlPaint原渐变按扩大后的整张贴片计算，发现态裁出的中段接近全亮，点阵列强度也未按可见范围衰减；现按实际显示起止重建并缓存渐变，边线与点阵共用两端衰减。ShellWindowFrame去掉发现态额外0.68压暗，保留原描边Bloom/点阵halo基准；抓握另提高描边、点芯和halo亮度/范围，不改格距、相位、真实命中或新增Surface/离屏层。

控制按压与SDK拖动入口此前只认pressed，未区别Poke与pinch。现仅DirectPinch/GazePinch/RayBasedPinch及鼠标Pointer可抓，Poke/Unknown不能启动窗口/区域控制；ModelUiInput与Guest正文原触碰语义不变。近手DirectPinch确认即沿原ShellInteraction/ModelWindow接管，消费所属指针的实际position3D位移，不额外等待拖动识别阈值或套远距射线深度重建；消耗所属事件避免SDK重复驱动，Final pass按实际Up/Cancel结束，暂停/移除/输入源切换仍走原清理。不用视觉接近或关节距离猜pinch，不将无目标事件改派给邻窗；原8cm局部厚度容错保留。实际平台未派发DirectPinch或无真实target时，不伪造成功。

依据为项目Spatial BOM6.1.9（SpatialStudio/gradle/libs.versions.toml）、[官方空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)、[SpatialPointerInfo API6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/-spatial-pointer-info/index.html)和[拖动API6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.gesture/detect-spatial-drag-gesture.html)。沿用已确认的Linux CLI环境缺项边界，未调用MCP/CLI、升级SDK、setup或启动模拟器。

### 实际检查与交付

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin :app:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

构建与模块边界成功，42项JNI导出核对通过；窗口及app回归源码只编译，未执行测试，新增来源边界用例不当作实机手势证据。改动路径及实际PicoTheme父层的skill样式检查0错误、0警告；不改主题、正文色表、容器或桌面布局。

最终Debug APK96012874字节、SHA-256 `7b1fa32fa6070ad463a926dfd0a001f95c0d6ea3025c13368561fbf5e2de0837`，经既有Windows ADB桥复用项目安装助手，allow_data_reset=false/start=false，设备base摘要相同，未重置数据。未启动应用、重开Full、操作用户窗、截图、注入输入、运行Guest或动态测试；未构建Release或push。用户要求的Commit按本分支相关可构建改动整理，无关libandroid-shmem子模块内部修改不纳入。

### 待用户确认

仅检查本轮边缘：发现态原亮度/Bloom是否恢复，边线和点阵两端渐隐且格点不移动，确认pinch后继续加亮/扩光晕；单指戳边缘不能拖缩，不注视时近手捏合能抓，移动/松开/取消正常，正文和按钮触碰不回退。实际手势成功率、近手命中、光学亮度和GPU画面均未由本轮运行证明，窗口管理器其它体验暂停，不再要求按旧清单补全验收。

文档收口：补齐产品§9、架构§10、实现映射“输入与动画”、指南“操控窗口”的渐隐/亮度基准/pinch-only合同，Plan、进展、路线图与Shell任务注明窗口管理器暂停；修正仍写“未实施”的源码状态，不改历史验证事实。235项TODO、14份相关文档的821条本地路径/锚点及Git差异空白检查通过；完整文档用途清单在本轮对话交接。

## 无界与聚焦正文显隐恢复缺陷

### 用户事实与只读观察

2026-11-08，用户报告进入无界与聚焦后完全看不到窗口，并出现预览准备失败或缺帧类提示，原始文案未保留。该报告作为真实失败，不重放旧版本确认；窗口管理器其它设计仍暂停，只调查本次阻断问题。

读取既有Debug状态与私有滚动日志，未启动、切换模式、操作窗口、截图、注入输入或运行Guest。快照为FOCUS，转换IDLE且failure为空，活动Guest实例prepared/contentFrame均为true；但Stage当前presentationReady=false、跟踪STOPPED/NOT_IN_FULL_SPACE，根实体关闭不能单独证明原故障原因。冻结缓存/在途数均为0，也不能据此认定GPU捕获失败。现有日志未保留对应转换或冻结失败，不能恢复用户所见提示的准确原因。

### 源码结论与最小修正

确定缺陷位于ModelWindow.applyBodyExposure：正文曝光变为NONE时关闭plane/preview/cursor并退役租约，恢复为可见曝光时却只重新登记租约，未恢复plane.enabled。ShellSceneController的正文曝光会随预览角色及实际可见性变化；ModelWindow.tick在无resize、待退役target或尺寸请求时提前返回，不会为静止窗口补开平面，只有新内容帧或尺寸事务可能偶然将它恢复。因此“内容已就绪”与“实际平面仍关闭”可以并存；这是源码确定缺陷，但尚未证明用户本次所有提示都由它引起。

修正只在曝光变化回可见时，根据既有contentAlpha及Host/Guest真实帧事实恢复平面并更新预览，继续复用原Surface与已提交内容。没有伪造首帧、放宽revision/handle/尺寸认证、删除失败提示、强制Guest重绘或增加逐帧轮询、拷贝和离屏资源。

核对相关生产链：Host光栅恢复曝光会requestFrame，其draw在NONE判断前观察redraw状态；native Surface重绑由WindowModel产生Mapped/Remapped，再调用render_current，不依赖下一次Guest主动damage。以上为源码核对，不替代设备像素证据，未据此修改其它生产路径。

### 实际交付与未证明项

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

Debug构建、窗口测试源码编译、模块边界及42项JNI导出检查通过，未执行测试。最终APK96012930字节、SHA-256 `3f5060d0cf60357cb8aaf553f18e4908b823b1ac32acf404f0253340f67876f8`，经既有Windows ADB桥调用项目安装助手，allow_data_reset=false/start=false，设备base摘要一致。未启动或重启应用、未重开Full、未清数据；Release、模拟器、动态测试及G0～G6均不在本轮范围。不为本次真实GPU/生命周期故障另开模拟器，模拟器截图不能证明目标设备路径。

原故障保持待验证：用户手动进入无界/聚焦，确认活动窗口正文可见，静止窗口经过预览返回或离开/恢复后不必操作应用才能重新显示；若原缺帧提示仍在，应按发生时的准确文案和对应转换状态继续定位，不能把本修订写成全部故障已解决。其它窗口管理体验不恢复旧Plan范围。

## 自由窗外壳与无界多窗可用性审计

### 用户失败事实与调查边界

2026-11-08，用户在本轮手动测试中报告：自由foot终端反复缩放、移动后底栏中段黑缺、不能拖动且边缘不再出现；发现态边线/点阵及发光模糊，沿边出现“弱强弱强弱”而非两端弱中间强；无界整体拖动条同样模糊且与唯一正面窗口不平行；预览只有模糊边框/文字，要求固定纯点阵背景、无网格线/注视高亮、清楚的灰色目标面；旧终端加入无反馈，新终端加入后Firefox消失。无变化与看不到窗口是用户事实，“因此没有首帧”是待核实解释，不能直接当根因。用户只测无界，聚焦仅检查共享代码风险，不补其运行结论。

本轮由主代理亲自审计，未派Scout、Sonic或审计代理；未修改运行代码、运行测试、构建或安装，未启动应用/模拟器、切模式、操作用户窗口、截图、注入输入或运行Guest。只经既有Windows ADB桥读取当前Debug快照、既有Kotlin/native滚动日志、设置中的桌面配置存在性及已装APK摘要；仍为96012930字节、SHA-256 `3f5060d0cf60357cb8aaf553f18e4908b823b1ac32acf404f0253340f67876f8`，Spatial BOM6.1.9。其它桌面重设计继续暂停，不把旧Plan重新当成实施授权。

### 只读设备事实

快照为TILED、revision3、转换IDLE/id10/failure为空；同一工作区有29格与40格两列，各一名20格高成员，viewportX为1.7779854727354496。原管理成员仍为OPEN/非用户最小化，但已无呈现实例；新foot终端为管理成员、已有真实内容，旧foot终端仍为自由窗、已有真实内容。两终端逻辑/内容尺寸匹配，revision分别49/49、7/7，未残留输入捕获。Stage当前presentationReady=false、跟踪STOPPED/NOT_IN_FULL_SPACE；暂停后的根实体、底栏不可见与标题就绪值不能还原此前故障瞬间。

native既有日志中，旧foot终端六次Surface接入后，下一条非effect_only的frame_presented分别在26、12、24、11、10、17ms后出现；当前正文也为prepared/contentFrame=true。这只证明native曾提交，不证明Host回执、实际控件或头显像素正确，但不支持“终端从未取得正文帧”的归因。既有日志没有保留该次无反馈操作的桌面命令及拒绝状态，不能从当前IDLE推导当时没触发、被拒绝或准备失败中的哪一种。

原管理成员在加入第二窗后仍留在拓扑，native先有正常提交，随后收到Host的visibility_level=0并发生surface_detached；未见这个业务窗口被关闭的对应证据。当前没有PREVIEW组件/边缘卡，原成员也不在resident集合，说明仅确认注册表“不丢ID”不足以保证用户仍看得到它。

### 按责任层的审计结论

1. **自由终端外壳：直接触发点仍待定位，不能标已解决。** ModelWindow的内容认证、ShellComponents的输入曝光、ShellWindowFrame的命中开关与ModelHostRaster的显示父节点互相牵连。TITLE光栅经bind挂到dragHandleEntity下面，窗口未就绪且已无捕获时，WINDOW_HANDLE变为VISUAL_ONLY，frame.setExposure会关闭该命中父实体；左右动作光栅不走同一父节点。由此存在“只关闭输入却连标题画面一起关闭”的结构风险，与中段缺损相符，但本轮没有故障瞬间的父实体/像素证据，因果保持[INFERENCE]。

2. **控制图层就绪标准不一致。** ModelControlVisual.render在syncAndDraw后直接drawn=true，不检查返回状态，也没有真实frame commit回执；该值通过dragHandlePrepared进入handleReady。ModelHostRaster.Target则等待真实commit后才promote/framed，两条路径对“prepared”的定义不同。提交返回不能独自证明控件像素已可用；这是源码风险，不把它直接认作本次黑缺已证明的原因，也不以更宽松布尔门控修复。

3. **缩放失败结束状态不完整。** ModelWindow在8秒失败分支恢复committedGeometry并将运动推进到淡入，但pendingTarget只会在真实frameReady或实例关闭时退役；只要新帧始终不来，pendingTarget仍阻止canResize/currentContentPrepared/下一次prepareDesktopSize。外层可以回到IDLE而内容准备仍被旧请求占住。此为确定代码路径；当前快照已就绪且没有对应超时证据，不能声称用户这次必然经过该分支。修订需统一真实目标所有权和可观察失败状态，不能伪造旧帧认证、强制重绘、自动反向resize或无声重试。

4. **边线/点阵清晰度：采样不足确定，多段明暗的全部成因未证明。** ModelControlTarget固定64×64，边缘扩大到0.282857m仍用64个长轴像素；6.4mm点阵光斑仅约1.448像素，0.33比例亮芯仅约0.478像素，格距约5.818像素。把更大的激活范围塞进同一低分辨率纹理后，亮芯落入亚像素采样。ModelControlPaint还对闭合轮廓叠加多档宽描边和halo，扩大光晕不能修复亮芯采样。源码纵向包络是两端渐隐、中部平台，没有主动定义两个亮峰；最终“弱强弱强弱”仍需实际像素区分采样、遮罩与叠绘贡献，不能假报已从渐变常量解释全部现象。

5. **发光不是全场Bloom，修正不能靠加模糊。** 当前是有界平面上的GPU录制、多档描边和缓存径向渐变，状态/遮罩未改变时ModelControlVisual不重新提交；没有全屏后处理或3D灯光。共享区域拖动条也使用该64×64目标，30cm长轴每纹素约4.6875mm，强制把整个胶囊设为GLOW_CORNER，普通发现态已经叠宽描边。应分清清晰主体、中心亮芯和低频光晕，按实际物理足迹分配有界采样，不能只把所有目标升成大纹理、每点建Entity或声称已获性能收益。本轮未采性能/GPU耗时。

6. **无界共享拖动条角度：两套计算不一致确定。** ShellRegionPresentation.sync用成员投影角点求left/right/bottom，但最终desired直接使用plan.reference；成员在ShellCurvedViewport.project中另外按曲面位置计算yaw/pitch。单成员仍可能因最小滚动和标题包络偏移不位于局部零点，控制条没有采用同一阅读方向，故不保证平行；聚焦共享该区域呈现代码，但不能凭此称聚焦已经实测同样失败。修正应明确共享控制面的几何参考与所属可见工作集，而不是每帧追头或逐应用加角度补偿。

7. **预览画面与要求不符是实现事实。** GhostCardBody只画透明底上的轮廓与文字，无灰色目标面、无点阵背景；shellDesktopCardPixels把长边上限512同时用于整个槽位及文字，没有区分低清任务缩略图和必须清晰的候选标识。窗口resize的既有占位反而用独立灰色Unlit平面，不能把“已有灰色resize占位”写成“管理预览已完成”。用户新要求为固定纯点阵、无网格线/注视高亮、清晰边界/文字及有面积的灰色目标，不在本次调查中擅自实现新桌面方案，也不承诺真实背景模糊已经实现。

8. **加入新窗使旧窗消失：主因链路不是缺首帧。** Join显式reveal新成员；ShellTilingLayout.reproject只保留完整包络通过外层角度检查的投影，ShellCurvedViewport把任一角超55°的成员排除；publish随后隐藏/停放非interactive成员。shellDesktopCardSpecs又只从已投影条目中生成边缘卡，被整窗剔除的近邻连带回卡也没有。原成员确实被Host退呈现且没有可见卡，和这条链一致；列表里仍有记录不能代替可见交接。

### 源码数值演算与未证明项

设备设置schema为1且没有shell.desktop，按当前codec取默认距离1.75m、横向曲率1、纵向0.35。依快照29/40格列宽、20格高度和实际viewportX，使用源码公式在无额外附件包络假设下离线演算：旧成员最外角约57.693°，越过55°外层界；新成员最外角约32.000°，恰好进入舒适域。新成员相对reference还带约−7.270°yaw与1.715°pitch，而共享抓手仍用reference朝向。此为有明示假设的[INFERENCE]计算，不是运行项目用例、PICO实际像素、HMD姿态回放或设备Gate。

修正优先顺序：先把自由窗口真实内容/尺寸事务、控件显示、输入捕获和真实控件commit的责任分清，避免一个resize/就绪失败撤掉整个外壳；再修可见集变化与有界带回入口的闭合，加入新窗不得无声消灭旧成员的可见存在；然后统一控制面朝向与候选预览语义；最后在主体保持清晰的前提下调整单峰渐隐、亮芯和光晕。保持真实尺寸、原GPU主路径、有限驻留和唯一输入/位姿所有者，不用放宽55°、强塞两窗、暗中缩正文或保活全部后台Surface当临时解法。是否让这两个大窗口同时完整展开属于用户尚待提供的整体布局方案，不能静默替用户决定。

本轮只完成调查与证据归档，没有新APK或“已修复”结论，不要求用户重跑旧验收矩阵。自由终端失控的现场触发、原加入操作未提交的原因、多段明暗的最终像素及聚焦模式实际影响仍未证明；后续修订必须针对这些边界，不再以单个显隐补丁或构建成功替代端到端结果。

## 自由外壳与无界可用性修复交付

### 范围与实现

2026-11-08，用户在前述审计后明确要求“请执行修复并commit”。本轮只修这组缺陷，整体窗口管理器新方案继续暂停；架构、尺寸事务、算法与最终代码由主代理审定，Sonic只承担合并后的平面视觉实现工作包，不另开审计代理。沿用Spatial BOM6.1.9、Android16/arm64和单PRoot/Smithay/GPU主路径，未升级SDK或另开模拟器。

自由窗口：尺寸超时保留FAILED及最后已提交画面，不再以旧frame伪造IDLE；显式新resize/prepare精确退役失败候选并重新认证真实附着目标，同尺寸失败也须重新准备。自由外壳的已提交几何与正文新帧分离，永久DRAG父节点在VISUAL_ONLY保留TITLE显示，只撤命中租约；modal及进行中的交接仍约束输入。控制叶改认真实HardwareRenderer commit，Surface失效可诊断，丢帧交原Stage后续绘制，不添后台重试循环。

无界呈现：正文仍按原完整包络及安全边界裁剪，左右最近隐藏成员按卡片自身小包络独立生成带回入口，更多远端成员仍从索引访问；不删除ID、暗缩正文、放宽55°或唤醒整批后台Surface。共享条改用中央可见成员阅读方向及完整可见包络，单成员法向应一致；整组移动仍保持原固定参考的平移语义。

绘制：边线使用开放单中心线与单峰渐隐，固定点阵保留相位，发现态沿用原亮度/halo，确认抓握再扩域增亮；主体/亮芯与光晕分开，胶囊不再套角标宽描边。目标按形状有界取样，注视点不一并升采样。候选有固定纯点阵背景、灰色半透明目标面、内缩完整描边及独立清晰标签预算；背景由缓存AGSL一次绘制，正确预乘alpha，无网格线/注视高亮/输入/逐点Entity。灰面只是现有resize占位的近似，不是真实背景模糊；更高取样不算性能改善证据。

API依据：[Android RuntimeShader（API33起）](https://developer.android.com/reference/android/graphics/RuntimeShader)要求透明输出为预乘alpha，绘制使用现有Android硬件Canvas路径。PICO官方中文llms入口本轮返回首页HTML、备用入口为空，未据此作新的平台能力结论；区域位姿与生命周期复用仓库锁定版本及既有真机合同，不把构建当新SDK能力证明。

### 实际静态交付

```bash
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin :app:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
python3 scripts/check_todos.py
```

最终Debug构建成功，窗口与app回归源码编译、模块边界、42项JNI导出及235项TODO格式检查通过，最终UI样式检查0错误/0警告。回归源码覆盖FAILED后新票据、自由外壳/正文门控、同尺寸失败重新准备、单成员共享朝向及29/40格成员整窗被裁剪后仍有带回卡；只编译，未运行任何测试，不计入历史测试通过数。

最终APK96035950字节，SHA-256 `abb161d1abd9f8e1631598dc7029da3d03c108fef7ba9022f9b6ddc5af5caded`；经既有Windows ADB桥调用项目安装助手，`allow_data_reset=false/start=false`，未清数据，设备base摘要与成品一致。仅确认安装结果，没有启动/重启应用、切模式、打开或关闭窗口、输入、截图、运行Guest或初始化rootfs；Release、模拟器与G0～G6不在本轮范围。保留无关子模块修改，不push。

### 待用户验证与停止线

原故障仍标待验证，不把上述修订写成现场触发已证实或端到端通过。最小手动复验：自由终端缩放后再移动，标题中段、细柄、边框及动作仍可用；Firefox与终端先后加入同一无界工作区，旧成员有实际正文或明确带回卡且可恢复；单成员共享条与正文平行；候选灰面/点阵/标签及边线/固定点阵清晰、两端弱中间强、确认pinch后进一步增亮扩域。聚焦共享路径也需按实际使用确认，不附整套新窗口矩阵。

原自由外壳失控的瞬时触发、旧终端加入无反馈的准确拒绝原因、多段明暗最终光学来源、真实手势成功率、动画、驻留内存和帧成本尚未证明；再次失败按准确提示和发生时状态继续定位，不以宽松就绪、自动补偿或新增PRoot会话掩盖。

## 无界初始朝向抓拖与全窗展开修复

### 用户事实与只读调查

2026-11-09，用户明确要求直接解决：Firefox首次从自由窗进入无界后不面对当前人位，共享拖动条样式/朝向不对；人换位后再次抓拖不随原生规则转向；foot自身菜单加入报首帧类失败，而改从桌面选择可加入；加入后只剩一个正文、另一个被改成带回入口。用户明确否定当前工作区主动隐藏正文的设计，要求所有成员展开。网络已由用户解决，本轮不追加网络排查、初始化、清数据或环境改造。

本轮主代理亲自审计架构、几何、输入、Wayland反馈和资源所有权，未开审计/实现子代理。只读取现存JSONL和一次`model_workspace_state`，不重放用户操作；快照是SHARED/FREEFORM、revision0、无窗口/成员、转换IDLE，不能用它否定此前故障。Android日志没有桌面准备事务的失败细节，但native日志保留了下述真实尺寸反馈链。

2026-11-08T13:57:00.540Z，终端`win-12b56468-3bcc-49bc-91bc-18340885a1e0`收到configure serial11，逻辑目标1253×761；00.588Z提交同serial的合法取整geometry1248×759，前一geometry1270×781。该提交被记成`client_geometry_resize_requested`，Android随后记录`client_geometry_resize_dispatched`的物理目标1560×949；00.926Z又发serial12，把宿主目标改成1248×759。原目标对应FBO1566×951，反向请求后改成1560×949。13:57:13.757Z另一次configure serial13重新请求1253×761。原生每次Surface接入后都有GPU提交，终端相关首次提交约10ms；这些是GPU呈现事件，不能直接认证Kotlin目标Surface的新内容已就绪。

这确认了尺寸反馈覆盖链：客户端响应宿主configure时取整，被误判成自主改变窗口大小，反向重建宿主目标，桌面仍等原目标的真实帧。源码`client_geometry_resize`在前后geometry相同时不再回报，也解释了重复操作可能不再触发这条反馈；“两个入口本身使用不同准备规则”未被证明。旧事务具体失败阶段和提示未保留，不能补造当时的Kotlin状态，但不再把原生已有帧说成完全没有出帧。

协议依据：[Wayland官方stable xdg-shell](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/raw/main/stable/xdg-shell/xdg-shell.xml)的`xdg_toplevel.configure`尺寸为建议值，客户端以`ack_configure`关联响应，不保证字节级等于提示尺寸。保留真实geometry与宿主目标的不同责任，不能按应用名特判、强迫客户端假报尺寸或放宽Surface认证。PICO侧复用[官方空间手势](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_空间手势.md)的坐标/输入合同与既有[原生运动研究](full-stage-mouse-native-motion.md)；BOM仍为6.1.9，官方中文索引覆盖OS6.1，不升级SDK或宣称新固件能力。

### 修订范围与真实边界

- 初次管理转换读取当前有效追踪采样，单次规划只采一个参考；无界主要成员明确居中，候选与确认共用原参考。新增现有工作区成员不重置参考。自由窗和区域抓取都复用原生朝向算法及当前追踪缓存，确认抓取即更新朝向，位置跟随、惯性和距离补偿参数不重写。
- 区域抓取通过现有DIRECT租约把成员和工作参考作同一刚体变换；不是仅平移，也不让每个成员各自追头。距离边界相对当前观察位置，取消/拒绝恢复原批次；释放重定位不再附带另一次画布导航。普通头动不搬桌面。
- 共享胶囊视觉为18cm×2.2cm，复用正常清晰抓手画法与256×64目标，原30cm×6cm命中容错保留；不改边缘发现态、固定格点或抓握增强基准。
- 当前无界工作区全部非用户最小化成员投影为正常正文和输入，不因32°/55°视域改成预览或停放。曲面保持逻辑x/y间隔、前向深度渐近有界，不绕回或丢掉远列；精确完整包络碰撞前增加保守范围扫描。移除无界EDGE卡、旧行邻域索引及专属资源/调用；后台工作区和聚焦任务架、用户最小化、真实约束仍保留。
- Wayland `ResizeFeedback`记录待应用的configure响应：旧serial不消费待响应状态，首个应用当前serial的root提交照常更新真实geometry，但不反向改变宿主目标；后续同serial的真实自主尺寸变化仍允许。渲染就绪的旧serial隔离不变，未延长超时、伪造frameReady、自动回滚或更改Guest渲染路径。
- `desktop_content_preparation`与`desktop_transition_repair`记录事务ID、目标/实际尺寸、生产源、待附着/活动端点状态、revision及明确失败分支；只在请求/失败/晚帧修复边界写入，不逐帧刷日志，不记录正文、位姿或原始Surface句柄。Debug只读状态增加同类诊断字段，accepted仍不等于完成。

当前工作区完整展开意味着其实际正文资源随活动成员增加；后台冷状态仍复用索引并按原保护规则回收。没有本轮设备帧成本、内存或热样本，不把去掉隐藏或增加采样说成性能改善。

### 静态检查与安装

```bash
source scripts/lib/linux-common.sh && cargo check --manifest-path native/Cargo.toml -p window-model --tests --offline
rustfmt --check native/crates/window-model/src/resize_feedback.rs
source scripts/lib/linux-common.sh && configure_java_proxy && bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin :app:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain
```

上述检查通过：Rust协议回归源码编译、Debug/arm64原生与Kotlin、窗口/app回归源码编译、模块边界及42项JNI导出通过，测试没有执行。首次构建发现后台工作区的文案还引用旧带回资源，已迁到现有“显示”文案，后续完整Debug构建成功；未通过恢复废弃EDGE路径消除编译错误。

Debug APK91432481字节，SHA-256 `9890cb61acf335f52a48b9e75ba72e13add8d0e71c44af409f70e1e9c592b40d`；通过既有Windows ADB桥及项目安装助手，以`allow_data_reset=false/start=false`保留数据安装，设备base摘要一致。安装后未启动应用界面、切模式、开关窗口、输入、截图或运行Guest/测试；没有Release、模拟器或新G0～G6验收。保留用户无关子模块和其它既有修改，不push。

### 待用户手动复验

1. 从当前人位把Firefox转为无界，正文和细抓手面对自己且平行；换位置再次确认抓拖，整组连续转向，松手无回跳，普通转头不搬桌面。
2. 从foot自身菜单加入当前工作区，再从桌面内选择其它窗口加入；均完成真实帧交接，Firefox和终端同时保留正文，不再用带回卡替代其中一窗。失败时保留准确提示和本轮事务诊断，不清数据重试。
3. 明确最小化、恢复及切换工作区保持原意图；按实际使用检查自由窗和聚焦共享抓取路径，不附整套开窗矩阵。

原故障在最终成品上的操作结果、共享条光学清晰度、真实手势成功率及性能仍待用户确认。代码修订、原生日志与构建/安装不是端到端故障已解决的证据。

## 整理菜单遮挡、手柄拖动与光标入口修复（静态交付）

2026-11-09，用户报告 Full Stage 三项体验问题：进入后能看到注视光标但找不到关闭入口；初次进入首页应用点不动，打开一个应用后才恢复；从 Firefox 底部“整理”→“无界桌面”→“应用”后，整理菜单继续浮在工作台上，管理条被半黑渐变遮罩压暗、左右各多出一块半透明空白玻璃，pinch 有高亮但不能拖动；取消菜单后遮挡消失但拖动条问题仍在。

### 只读证据

读取设备最新 `files/logs/events-0.jsonl`（上一安装版本，非本轮新 APK）。Firefox 的 `desktop_content_preparation` 记录：`target_width=2125`、`target_height=1119`、`content_width=2151`、`content_height=1210`、`first_content_frame=true`、`surface_attached=true`、`resize_phase=FADING_OUT`。目标与实际内容不一致，`ModelWindow.contentPrepared` 的精确相等门控不会就绪；8 秒超时后 repair 只重解计划，未把 `ModelWindow.geometry` 改成真实 committed 尺寸，导致 handle 永久停在 `VISUAL_ONLY`。这解释了“pinch 有高亮但拖不动”和过渡期正文淡出造成的发暗观感。

整理菜单停留在工作台之上，是因为“应用”只调用 `applyPreview()`，没有关闭菜单；菜单作为 `WINDOW_ACTIONS` 面板仍以默认 `caster=true` 注册到 occlusion，后面的工作台 family 被压到 0.5 alpha 并生成羽化遮罩。管理条左右两块空白来自固定 476dp 三段 chrome：LEFT 164dp、RIGHT 88dp，管理成员/常驻工作台没有对应按钮但空白玻璃仍绘制。`WINDOW_HANDLE` 对管理成员使用正文 `ready` 作为门控，正文 resize 未完成时视觉高亮但 hit lease 已关闭。

### 修订

- 整理菜单在“应用”被接受后关闭；窗口从自由变为管理成员时也关闭。菜单底部“取消”改为主操作，“关闭窗口”降为次要操作。
- `WINDOW_ACTIONS` 面板注册 occlusion 时 `caster=false`，保留 receiver，不再压暗工作台。
- 新增角色度量：自由窗口保持 164/224/88dp；管理成员收缩为 68/224/68dp；常驻工作台隐藏左右空段，只保留全宽标题/拖动条。`ShellFrameLayout.titleRect`、chrome 附件尺寸/位置与拖动命中共用同一度量。
- `WINDOW_HANDLE` 就绪改为 `frameReady && dragHandlePrepared`；`ShellComponents` 对 handle 直接使用 `handleReady`，正文仍按自己的像素就绪。
- 尺寸事务允许 2px 合法 configure 取整；真实 committed 尺寸与目标差异更大时立即以 `INVALID_CONSTRAINTS/content_size_mismatch` 失败并 repair。repair 在重解前调用 `adoptCommittedGeometry`，把逻辑几何、sizing 与真实内容对齐。
- 初次 Stage 切换在首页纹理真实可见后允许内容输入，不再仅因 `switching` 丢弃首页点击。
- 工作台底部新增“注视光标”开关，与设置→功能→空间交互共享同一持久化值。

### 静态检查与安装

```bash
bash SpatialStudio/gradlew -p SpatialStudio :spatial-window-host:testDebugUnitTest --console=plain
bash SpatialStudio/gradlew -p SpatialStudio :app:assembleDebug checkModuleBoundaries --console=plain
./scripts/install-linux.sh --configuration Debug --no-launch
```

窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96069038 字节，SHA-256 `6032d6bdc2e19247e83353e18e346ff9db0aeacc6934942a6932a217545a407f`，通过既有 Windows ADB 桥保留数据不启动安装。未启动应用、切模式、开窗、输入、截图或运行 Guest/测试；没有 Release、模拟器或新 G0～G6 验收。

### 待用户手动复验

1. 工作台底部“注视光标”关闭/打开，确认黑点即时消失/恢复，重启后保持；设置页同一开关仍可用。
2. 初次进入后立即点击首页应用，确认不再需要先打开一个应用；若仍失败，读取首次按下的 target/raster/exposure/`switching` 诊断。
3. 打开 Firefox 与文件管理器，从窗口“整理”→“无界桌面”→“应用”，确认菜单自动关闭、工作台不再被半黑遮罩压暗、管理条紧凑且可见条可拖动；取消后不再出现左右两块空白玻璃。
4. 回归无界初次朝向、换位抓拖、当前工作区全展开及最小化/恢复；失败时读取 `desktop_content_preparation`/`desktop_transition_repair`，不清数据重试。

原故障在最终成品上的操作结果、菜单遮挡是否消失、管理条光学与实体 pinch 成功率仍待用户确认。本轮代码修订、单测、构建和安装不是端到端故障已解决的证据。

## 工作台输入、外壳几何与桌面尺寸准备修复

2026-11-10，目标 Swan 真机、Debug APK、PICO OS 6.2.0。用户报告 Full Stage 工作台页签/底栏和首页最近应用无响应、常驻工作台拖动条变方且左右有半透明凸起、管理成员标题不均匀、整理菜单与工作台形成两套管理面、注视点与高亮偏移、终端加入无界准备超时。本轮先按共享路径定位，再同时覆盖无界与聚焦。

根因与修订：

1. `ModelHostedSurface.blocked` 从普通 getter 读取 `contentInteractive`；Host 正文栅格首帧可见性不是 Compose 状态，首次组合时 `blocked=true` 后不会失效，`pointerInput` 永久消费全部触点。现以 `ModelWindow.hostBodyVisible` 和 `ImmersiveScene.managementBodyVisible` 作为可观察状态，在窗口 tick/首帧提交后刷新；`acceptsContentInput` 在首页纹理真实可见后即允许内容输入。
2. SDK 附件尺寸只在创建时生效。自由→管理把 chrome 从 164/224/88dp 改成 68/224/68dp 后，标题附件仍保持旧 224dp 栅格并被拉伸，左右按钮按新宽度布局，形成不均匀竖条和错位。现自由/管理统一 164/224/88dp 稳定几何；管理角色只换透明动作层和单一实底标题胶囊；常驻工作台标题 Host 绘制全宽胶囊，`WINDOW_HANDLE` 只在 hover/grab 高亮，不再随 `chromeProgress` 淡出。
3. 窗口整理菜单原含 `DesktopStatus`、预览计数和另一组应用/取消，与工作台重复；`dismissOnOutside` 与只开不关的按钮使再次点击收不回。现菜单只保留局部动作，产生预览即关闭，由工作台唯一预览/提交；按钮改为开关，菜单不再被同一次外部按下 dismiss 后重开。
4. `prepareDesktopSize` 原用 `resizeMotion.begin` 淡出到 alpha 0 并关闭正文平面，终端在 prepare 阶段失去 frame callback，8 秒超时后才由 repair 恢复。现 `beginDesktop` 在 `PREVIEW/WAITING_FRAME` 保持 alpha 1，真实目标帧到达后直接 IDLE；超时仍保留最后真实呈现并进入 FAILED。
5. 注视光标原追窗口均值，固定注视时落后于真实 gaze 高亮；现稳定后以最新样本为目标，保留临界阻尼平滑，不改变真实点击目标。

设备操作与结果：

- 通过 Debug `model_workspace_state` 确认工作台/管理窗口 `hostBodyVisible=true`、`contentInteractive=true`、`blocked=false`、`bodyInputEnabled=true`、`bodyInputAttached=true`。
- `model_workspace_spatial_input` 在工作台 `(560,202)` 注入一次 Debug 空间接触，页签从“窗口”切到“空间桌面”；截图确认选中态变化。该结果证明生产空间命中与 Host 输入路径，不是实体 pinch。
- `model_workspace_host_input` 在首页最近应用 `(180,300)` 打开文件管理器，`(620,300)` 打开 Firefox；证明首页 Host 正文输入恢复。未使用实体 pinch。
- `chrome-left-foot` 注入“整理”，菜单面板出现且只含局部动作；再次注入同一按钮后面板消失，证明开关生效。菜单截图无重复 `DesktopStatus`/应用/取消。
- `chrome-title-foot` 捕获为 448×96 的均匀 224dp 胶囊（当前密度约 2），无左右色段；`chrome-title-workspace-recovery` 捕获为 952×96 的全宽胶囊，无方形面板或左右凸起；两者都是 Host 栅格 PixelCopy，不是头显最终合成。
- foot Linux 窗口 `win-5012662a-e55c-4dda-b134-576ce84ef5f1` 经 Debug 命令加入无界：预览目标 1566×951，应用后真实内容 1566×951，转换 IDLE、无 repair；应用日志 `desktop_content_preparation` 的 `resize_phase=PREVIEW`，不再 FADING_OUT。随后切到聚焦同样完成 1566×951 提交，转换 IDLE。
- 未使用实体 pinch、已取得工作台全宽胶囊的 Host 栅格但未取得头显最终光学合成、未验证注视光标实际观感、未走完自由窗菜单的完整预览/应用路径；这些仍待用户手测。

构建与安装：窗口 host 全量 JVM 测试、Debug assemble、模块边界通过；APK 96071826 字节，SHA-256 `67672d364e14d2416910904421f60fc0af95379a3fab7b5d1a14e72d678500c9`，通过既有 Windows ADB 桥保留数据不启动安装。设备证据只保留在忽略的 `tmp/device/`；未清除用户数据、rootfs 或其它应用窗口。Release、模拟器和完整 G0～G6 不在本轮。

## 整理态拖动 AGSL 色值 uniform 崩溃与修复

2026-11-12，目标 Swan（PB331XPGL6150029G）、Debug APK、PICO OS 6.3.0。用户报告两端合并后的无界桌面进入整理时拖动成员闪退，且吸附网格未出现。当时设备未连接，无法取栈；设备重新连接后读取 `logcat -b crash -d`，确认崩溃发生在旧包的吸附网格 AGSL：

```text
java.lang.IllegalArgumentException: attempting to set a color uniform using the non-color specific APIs: dotColor 10
  at android.graphics.RuntimeShader.setColorUniform(RuntimeShader.java:332)
  at com.zkwz.spatialstudio.windowhost.ShellDesktopPreviewKt.ShellSnapGridContent$... (ShellDesktopPreview.kt:157)
```

这是旧包 `RuntimeShader` 的 `dotColor` uniform 类型与 `setColorUniform` 不匹配，发生在第一张 `SNAP_GRID` 卡绘制时，因此用户先看不到网格即闪退；不是 PRoot、Guest 或窗口内容故障。随后代码已移除该 `RuntimeShader`，改为 `drawWithCache` 内缓存 `FloatArray` 点批，一次 `drawPoints` 画基准点、一次画高亮带；同时补齐拖动 GHOST 的不可投影槽位/geometry 空值保护。当前 APK 96357261 字节、SHA-256 `a1389325de5533de12d726b3cdbd3c83371fad8c6544db60b79da23bc93566e1`，已保留数据不启动安装，安装时间 2026-11-12 22:45:19。

未启动应用、未注入输入、未截图，当前修复后的焦点边框、焦点切换、拖动换位与网格光学仍待用户手测；旧栈只证明旧包崩溃根因，不证明新包已验收。Device 的相机服务同期 tombstone 与本应用无关，不纳入本结论。

2026-11-12 23:18，继续用同一 Debug/设备复测整理拖动。应用侧 `desktop_gesture` 记录 `span`/`move` 在约 80–125ms 后以 `cancelled` 结束；同一时间窗系统日志出现 `notifyWindowInfoChanged: state: added/removed` 的 `1024×896` 空间窗口和窗口焦点切换，而手指的 `ViewRootImpl` 指针仍按下到之后约 0.5s。该窗口尺寸对应拖动时首次创建的 `SNAP_GRID`/GHOST `AttachmentPanel`：卡片创建本身改变了系统焦点，输入被取消，因此表现为“捏合仍未松开但拖动断开”，网格也来不及稳定呈现。该轮尚未安装带取消栈的版本，窗口新增/移除与卡片创建的因果由尺寸、时序和代码路径共同确认，不是 PRoot/Guest 或手势未捏住。现已改为进入整理时预建可见列的受限网格/落点卡，手势期只切换 alpha/active 可见性，不在拖动路径创建 AttachmentPanel；新包待用户复测。

## osu! Linux ARM64首次安装与启动尝试

2026-11-11，PICO Swan固件20261022073002、Android16/PICO OS6.2.0，复用现有Debug APK、targetSdk36、客户端1.0.56及固定rootfs20260815。用户选择ARM64原生源码路线并授权运行尝试；未换装APK、未清数据或升级系统包，Android Release不在本轮范围。固定官方2026.1005.0-lazer的.NET10自包含构建、27个AArch64 ELF及九项动态依赖检查通过，独立home目录部署并经标准desktop/StoreController.OPEN启动。Wayland、Zink→Turnip/OpenGL4.6、BASS及Realm初始化成功，但BASS为No sound；一个原生toplevel和已接受的PICO容器请求不等于实际显示，宿主Surface尚未出现。设备前台为串流，SpatialStudio主Activity不可见，等待用户确认前台及佩戴状态；未取得游戏画面，不标可用或Gate通过。来源、命令、问题边界与清理范围见[详细记录](osu-linux-arm64.md)。

## osu! 游戏分类图标与前台实际画面复验

2026-11-12，已保留数据安装本轮Debug APK（SHA-256 63bf61714fea05fa3d9509bdab1c850c19d63c8b0a0aa6a7f1cdecae6c16c507），未换装Android Release。osu-arm64-trial.desktop经localLaunchers显式Game注册，设备实际确认GAMES/全部、无其他应用条目，官方1024×1024原图通过APK图标渲染审计。恢复SpatialStudio前台并从应用中心标准入口启动一次，实际Surface1706×960、OPEN、contentReady=true；PixelCopy直接显示中文首次启动设置，游戏日志进入MainMenu。此前无Surface旧会话的唯一根因、后台恢复、音频No sound及完整游玩仍未证明，不把本次出窗写成完整可用或阶段Gate通过。现有窗口交用户继续，无额外开窗；详细版本、图像摘要、方法与限制见[复验记录](osu-linux-arm64.md#游戏分类官方图标与正常出窗复验)。

## osu! 低帧率测量与L1延期候选

2026-11-12，用户报告严重卡顿。复用Debug教程窗口测得29.995秒内新内容约14.50fps、窗口提交29.80fps及459次fence超时，明确区分新图与重复旧图。修正公共L1超时旧纹理误按成功收敛的路径，改为FBO清空前延期并在pending时保留同root回调背压；同步校验、5ms等待及GPU主路径保持。定向rustfmt、Debug构建和模块边界通过，冻结候选b65e7306a0fb9e1eab5c86790b6ffb6cc0151f172ed1022a80ce33d30cc37839已保留数据安装；正常入口只开一个osu!窗，初始有真实Surface，但后续Surface消失，后测尚未完成。未把候选修改或窗口初始可用写成FPS改善，等待用户保持显示后复验；音频和Android Release不在本项通过范围。有效trace约24.319秒、自动Spatial表缺失及CPU/PRoot候选等限制见[详细证据](osu-linux-arm64.md#低帧率测量与共享同步延期候选)。

## osu! 窗口模式失焦、帧率及坐标对照

2026-11-12，同一Debug候选及同一osu!实例；用户澄清是失焦自动最小化，Host仍存活，日志确认Guest最小化请求。通过标准Alt+Enter切到Windowed后，切到既有管理页仍保持游戏Surface有效，恢复仍为同window/peer/generation/tag；单次失焦最小化问题在窗口模式下通过。菜单最后29.996秒新内容92.71fps、提交105.88fps，游戏绘制计数截图116～121fps；此前14.5fps来自教程且为Fullscreen，不能单独归因于同步修订或外推完整游玩/头显光学刷新。物理点(427,240)光标位置及中心(854,480)菜单点击实际响应通过，实体鼠标前段及游玩输入待用户确认；不改Sensitivity、相对输入、GPU同步保护或权限。详细样本边界及来源见[对照记录](osu-linux-arm64.md#失焦自动最小化窗口模式与输入对照)。

用户随后明确确认当前流畅程度已验证，当前配置的卡顿问题按用户实测验收关闭，代码单独收益的归因限制仍保持，本轮不追加帧率测试。

## osu! ALSA到PulseAudio音频恢复

2026-11-12，PICO OS 6.2.0、Android 16/API 36、Debug宿主。无窗口诊断确认共享Pulse正常而BASS默认设备初始化失败、错误3；独立ALSA Pulse插件及配置对照使初始化成功。一次离线事务仅新增alsa-plugins和pulseaudio-alsa 1:1.2.12-6/aarch64，78/4个文件后置检查0缺失；不更新其它包、固定rootfs或环境版本，不改用户配置。清除独立诊断覆盖后正常环境初始化仍成功，再经正常入口只打开一个osu!窗口，runtime确认Device=Default。单个游戏播放流未静音、未暂停，5.028秒monitor聚合480000样本中475496非零，峰值9028、RMS1771.24；不保存PCM正文。Android宿主AudioTrack为started、48000Hz双声道、mutedState=none，输出设备2。临时诊断及安装材料精确清理，用户随后确认头显声音有效，音频问题关闭；专项断续或节奏延迟未测，Android Release不在范围。音频修复本身没有Android代码修改或APK换装；详情及固定输入见[音频复验](osu-linux-arm64.md#alsa接入共享pulseaudio与游戏音频复验)。

## osu! 正式供给与Debug仅安装

2026-11-12，用户确认当前流畅且有声并授权正式打包发布。新增2026.1005-2 ARM64原生完整合集，展示版本2026.1005，GitCode已发布，应用中心提供正常Game下载条目。89个包的依赖求解、安全归档结构及固定来源通过；当前testing目录实际HTTP/HTTPS健康、osu安装元数据及新合集1字节Range/总长度通过，未下载完整包到头显或执行Guest安装。Debug构建、模块边界和APK内包版本/分类/短版本映射检查通过，已保留数据--no-launch安装；仅将内容精确匹配的受管试用快捷方式移到备份目录，旧程序和游戏数据保留。正式安装入口仍待用户手动验收，Release不在本轮范围。配方、成品及边界见[正式供给记录](osu-linux-arm64.md#20261005正式安装包与应用中心供给)。

## Wine当前能力验证

2026-11-12，当前维护链路为QEMU/Wine/DXVK/Turnip，普通Debug的Wine261112-3及融合版4.1-1经用户完整验证通过；GPU同步、原缓冲下的音频主循环和TLS配置修订均为当前采用内容。未采用的执行/纹理/编译候选及历史采样工具不进入维护树；启动与场景加载性能、LOW_MEMORY及完整矩阵仍开放。事实与复现范围见[当前能力](wine-windows-compatibility.md)和[干净安装及配置修订](device-validation-phase8.md#wine独立实例干净安装及配置窗abi修订复验)。

## Full工作区模型应用与沙盘交互

2026-11-09的历史版本在同一个Full Stage中承载独立Entity沙盘、原生卡通面板和整根拖动，用户确认位置、面板及拖动效果；双实例/普通窗口输入隔离、后台/断连与退出矩阵没有逐项证据，原游戏资源及完整战斗未移植。该记录只属于当时版本，不能作为当前成品验收。

2026-11-15，用户要求完全移除该实验模块及相关代码，工作台、欢迎页和场景中的全部接入已删除，不再保留其操作入口或待验矩阵。本轮静态检查、Debug构建和保留数据仅安装结果见[移除交付](#沉浸工作区实验模块移除交付)，运行未验证。

## 2026-11-15 固件九景目录静态交付

用户指定6.3.0-202611131156固件的系统环境提取与更新：七景完整Bundle摘要未变，保留旧目录；新增海滩剧院并替换夏塔古道为261113-1，仅两份完整Bundle发布scenes-2026-11-15。提取器支持新二进制场景元数据，归档/声明依赖检查及上传/匿名可访问性通过，详见[来源与逐景差异](full-stage-system-environments.md#2026-11-15-更新630固件场景)。

提取/发布脚本语法及差异静态检查、244项TODO、Debug assemble及模块边界通过；94310556字节APK内九景目录与固定清单一致、无Bundle负载，已通过统一安装入口保留数据--no-launch安装。未主动启动应用、进入Full、截图或运行动态测试；实际设备固件及加载器版本未在本轮另行枚举，静态提取来源不等同于当前设备版本。Android Release不在本轮范围，既有Gate不提升。

待用户手测：九景入口、新海滩剧院完整画面和二进制格式兼容性、新夏塔古道模型/材质/光照、既有选择恢复、换景/失败恢复及与应用窗口共存；未将旧七景或独立Demo确认扩展为新版验收。

## 沉浸模式文件编辑与中文候选缺失

2026-11-15，用户报告进入沉浸模式后文件管理器输入没有光标和成功输入，切换任何输入法都看不到候选；要求Full默认使用内置输入法，候选等浮层保持Shared中相对真实光标的位置。此为用户操作事实，尚未由Agent复现，本轮不启动或运行测试。静态定位：Full未挂载ChineseCandidatePopup；Linux一像素编辑端点的View坐标不能代表实际窗口；Host编辑器只有系统/PC协议，没有绑定内置引擎，Activity默认按键路径也未显式投递到附件编辑端点。焦点缺失的唯一现场原因仍未证明。

本轮修复范围为已有输入链路：Full的SYSTEM偏好临时映射BUILTIN，保留英文直通与Shared持久偏好；单引擎按编辑会话路由Host或Guest，旧连接退役；实际正文/弹层的编辑坐标进入同源候选定位，候选不抢焦点且下沿间距8dp。SDK保持BOM6.1.9，无项目.pico-env.json，不使用未对齐知识图；联网读取[中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[2D面板挂载](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_内容布局与呈现_将-2d-面板挂载至-3d-实体.md)，当前语料标6.2，仅复用工程已有6.1.9挂载与变换接口，不据资料声称固件输入通过。Debug打包、模块边界及既有窗口模块规格源码编译通过，未运行规格/JVM或设备测试；保留数据`--no-launch`安装成功。未启动应用，不涉及Release或数据清除。

实现使用Stage所属ModelTextInput连接真实Compose/Android编辑器，应用内处理按键与组合，不向系统IME启动输入会话；源附件与编辑代际约束返回结果，关闭/切窗/暂停释放旧连接和修饰键。文件路径改用同一Foundation编辑器的TextFieldState及公开ScrollState，候选锚点从真实文字布局扣除横向滚动，再转到源附件；保留4096长度、空字符/换行拒绝和原剪贴板菜单限制，仅迁移既有输入约束，不新增或放宽检查。Native名称/翻译编辑器以Android Layout、选区、padding和scroll提供光标坐标；Guest按实际buffer到正文geometry换算，不使用1×1View的坐标；两者均走已有面板、层序和命中。公开[BasicTextField接口](https://developer.android.com/reference/kotlin/androidx/compose/foundation/text/BasicTextField.composable)用于核对状态与滚动接口，工程锁定依赖实际编译通过，不升级Compose/SDK。

样式复核：复用`com.pico.spatial.ui.design.Text`及现有PicoTheme，原生ColorScheme与hover路径保持。Shared候选关闭其Popup系统材质后使用原暗色正文；Full只复用Stage附件及同一正文，不创建WindowContainer或Augment。原候选四个颜色提为ChineseCandidateColors命名值：Surface=#F0202228、Preedit=#FF9DC8FF、Selected=#FF3E6092、Label=#FFADB4C2，文字/翻页继续白色；本轮没有新设计配色。定向样式扫描0错误、1条既有collectAsState警告，244项TODO及差异空白检查通过。

待用户手测：手动启动Debug进入Full，路径框和新建/重命名框的光标、实体键盘中英文与选词（数字键及点击）；长路径左右滚动/移动插入点后的候选相对位置；移动、转向和缩放原窗口后的候选跟随；切窗/关闭编辑子窗后旧词不投往新窗口；Guest编辑器候选；退出回Shared保留原输入法偏好及原候选。原故障仍为待验证，不把构建安装当作已解决，唯一现场焦点原因及最终空间光学未证明。

## Shared内置输入法仍出现PICO候选

2026-11-15，用户明确要求先解决Shared，确认问题出现在Linux应用，选择Linux内置输入法后仍显示PICO候选。本轮仅只读提取设备设置的三个输入字段，当前为hidden/builtin/fcitx5:pinyin，证明选择已保存；未启动应用、注入输入或自行复现。此前Full和Host文件管理器修订不作为本轮故障的修复证据，Full暂停推进。

静态定位：LinuxImeView在隐藏入口且选内置时仍声明Android文字编辑器，并建立普通InputConnection；IME_FLAG_FORCE_ASCII仅请求ASCII能力，不承诺禁止系统组合，PICO仍可先消费实体键盘，再把已组合文字提交。LinuxContainerActivity的实体按键已有完整的焦点、修饰键、释放及CompositorHost→ChineseInputController路由，不缺第二条按键转发。依据为Android官方[EditorInfo标志](https://developer.android.com/reference/android/view/inputmethod/EditorInfo#IME_FLAG_FORCE_ASCII)及[View输入连接](https://developer.android.com/reference/android/view/View#onCreateInputConnection(android.view.inputmethod.EditorInfo))；工程BOM6.1.9和既有SpatialPopup不变，不引入新PICO接口。

修订限定为Linux窗口的hidden/builtin组合：不向Android提供文字输入连接，切换/重新取得编辑焦点时隐藏旧系统输入并重新协商连接；保留View真实键盘焦点及Guest文本输入/光标回调，候选沿原内置引擎和光标浮层呈现。全功能键盘继续TYPE=26原始按键协议，system和english保持原行为；不修改偏好归一化、引擎、窗口布局或沉浸模式，不新增防御性校验。Debug打包、模块边界、既有窗口规格源码编译、244项TODO及差异空白检查通过；已保留数据`--no-launch`安装。未启动应用或执行主机/设备测试，原故障保持待验证。手动复验只需在原Shared Linux应用编辑区，保持hidden/builtin输入拼音并选词，确认仅内置候选出现；切system确认PICO恢复，再切builtin确认旧系统组合和候选退出。Full及Host Android编辑器不据此补记通过。

## Shared中文候选浮起距离缩至三分之一

2026-11-15，用户报告Shared候选框离主窗口浮起过高，在主窗口位于高处时遮住文字栏，明确要求缩至原浮起距离的1/3；本轮限定Shared候选窗的空间层距，不调整光标下沿8dp二维间距、候选尺寸或Full。该反馈只证明候选已被用户看到，不代替上一项输入法切换、选词和完整恢复验收。

查阅[固定6.1.9 SpatialPopup API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)及[中文说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-ui_空间窗口类_spatialpopup.md)，确认公共组件固定浮起高度；项目BOM6.1.9且无.pico-env.json，未使用未对齐知识图。锁定SDK制品确认Level23调用目标系统getLayerDepthBaseX2，DialogLayout实现AndroidX DialogWindowProvider，SDK每次更新窗口属性都会重写层距。既有真机[提示浮层记录](#截图提示气泡层级越界与画面内文字输入)曾读到系统源窗0、默认popup32，这些是原生层级数值，不作为dp或米解释。

实施使用原SpatialPopup、同一窗口及DialogWindowProvider，在候选所属窗口的属性提交回调中只将SDK默认层距除3并按平台整数精度四舍五入；原生默认32时为11，约为1/3。每次均从系统默认值求目标，不把已缩短的值再次除3；SDK重组或布局更新后仍保持目标。按精确窗口安装/撤销回调，其余属性、定位、动画、背景、焦点及触摸继续由SDK处理；不使用二维位移、缩放正文或另开窗口替代空间层距。此处调用PICO平台层接口，与锁定SDK使用的接口相同，升级SDK/固件时须复核；不声称属于可配置的公开SpatialPopup参数。不新增防御性校验或权限。定向样式扫描0错误、1条既有collectAsState警告，244项TODO及差异空白检查通过。构建遇到并发桌面接口/资源修改和Kotlin增量缓存损坏，按用户要求等待后重试，未改动另一会话源码；最终使用非增量Kotlin编译完成`:app:assembleDebug checkModuleBoundaries`并保留数据`--no-launch`安装。额外规格源码编译曾因旧桌面测试未同步失败，未记为通过；未运行主机/设备测试、未启动应用，最终头显高处窗口遮挡及候选点击仍待用户手测。

## 应用中心7002遗留锁与确认修复

2026-11-15，用户反馈当前任意应用安装均报7002，先要求只读定位，随后明确要求出错弹窗询问修复、确认后采用默认方式释放锁。只读取得的实际plan_install失败分别在北京时间18:38:23、18:38:49，错误详情为database snapshot unavailable or locked；不是另一条transaction busy分支。rootfs的var/lib/pacman/db.lck为空普通文件，修改/创建记录为16:47:44；定位时应用同UID及pacman、PRoot、包服务均无运行进程，文件仍存在。因此本次阻断的直接原因是遗留锁，而不是正常执行中的安装任务。

源码显示libalpm不只在prepare/commit中持锁，现有list/search/details及计划快照读取也通过alpm_trans_init短持同一数据库锁，响应后调用alpm_trans_release。16:47:40启动包服务，16:47:43只结束了等待常驻进程退出的Launch等待，TimedOut不是进程结束；16:47:44文件记录随后出现。锁无PID正文，现有输出无法唯一归属到读快照或游戏计划的具体调用，不能把该TimedOut当作杀进程的证据。后续应用/会话多次退出重启；Android退出历史只保留最近记录，未覆盖16:47后的首次中断，具体残留触发仍未证明。普通锁文件不会随持有进程退出自动删除；突然终止可能让正常释放路径来不及执行，这解释其长期阻断机制，但不是本次退出原因的已证结论。

修复责任放在既有应用中心错误协调和PackageService：7002进入应用级确认弹窗，确认才发固定repair_lock，无路径或Shell参数。沿用服务busy保护，按同UID进程实际打开的锁inode判断是否仍被使用；仍有占用或无法读取占用信息时保留锁并提供稍后重试。没有使用者时按[ArchWiki默认方法](https://wiki.archlinux.org/title/Pacman#%22Failed_to_init_transaction_(unable_to_lock_database)%22_error)只释放libalpm当前db.lck，锁已消失时幂等返回；释放前核对仍为同一个文件，避免把期间替换的锁当旧锁。未提交计划经既有generation机制失效，已有7006恢复态保持。UI成功只提示锁已释放、重新执行原操作，不自动重发提交、不伪称安装成功，不清rootfs、包数据库或用户文件。确认/重复确认/取消及失败重试均以原request绑定，切页不取消任务。设计与维护计划见[设计§5.1](../design/APP-CENTER-INSTALL-REQUIREMENTS.md#51-包数据库遗留锁的确认修复)及[实施Plan§6](../progress/APP-CENTER-INSTALL-REQUIREMENTS-PLAN.md#6-7002遗留锁恢复维护)。

验证边界：本轮只读诊断已执行，当前锁未删除，修复RPC未调用；新增状态规格、客户端RPC规格与原生打开文件/释放规格只做编译，不执行主机或设备测试。Shared/Full弹窗、取消无副作用、确认后实际释放、占用中保留锁、失败重试及重新安装均待用户手测；Release不在范围。整体构建遇到既有空间桌面两处编译错误，仅将ButtonDefaults.Medium改为已有Regular，并用括号使既有Elvis覆盖完整分支表达式，无新增判断条件或桌面交互。

本项交付：原生服务与最终Debug、app/package-manager规格源码、模块边界编译通过，原生锁规格仅编译对象；主题/交互静态扫描零错误及三项既有警告，244项TODO与差异检查通过。Debug增量主类缓存不完整时以命令级关闭增量重新生成成功，未修改构建规则。最终APK包含修复RPC实现，保留数据--no-launch安装成功，安装后只读核对原锁大小/时间未变。未启动、未解锁、未执行测试，问题保持待用户验证。

## Shared英文选项直通与候选层距改为二分之一

2026-11-15，用户实测候选层距1/3过近，明确改为原始默认层距1/2；同时报告选英文后仍弹PICO输入框并产生中文，要求英文选项直接输入英文。本轮只读设置确认为hidden/english/fcitx5:pinyin，未改写设置、启动应用或复现输入。当前Shared Linux原始按键在英文模式已绕过ChineseInputController，但LinuxImeView仅为hidden/builtin停止Android文字连接，hidden/english仍交PICO先做组合，故设置保存不等于阻断系统中文组合。

修订将hidden/builtin与hidden/english统一为实体按键直通的连接策略：前者仍进Fcitx，后者沿CompositorHost直接交Guest；不建立普通PICO文字InputConnection，切换时退役旧连接并隐藏系统输入。英文保留Shift/Caps、标点与Ctrl等快捷键，不按字符删改已有文本、剪贴板或文件内容，也不改Guest用户自己的应用配置；system和全功能PC协议保持。候选层距直接从原始SDK默认除2（默认32时为16），不是把已缩到1/3的值再减半；光标下沿8dp和Full保持。本轮不新增校验，未扩大到尚待实施的Host Android统一输入桥接。Debug打包及模块边界通过；定向样式0错误、1条既有collectAsState警告，244项TODO及差异空白检查通过。已保留数据`--no-launch`安装，没有启动应用或运行主机/设备测试；英文原故障和新层距仍待用户手测。手动复验在原Shared Linux应用输入字母、Shift/Caps及标点应直接上屏，无PICO/Fcitx中文候选；内置→英文应关闭旧候选，再切回内置恢复Fcitx；候选距离按新的原始1/2观察高处文字栏遮挡及选词点击。

### 修复按钮未释放的权限误判

用户在新Debug点击修复仍失败。2026-11-15北京时间19:10:09、19:10:13留存RPC日志均为repair_lock返回7002；同一Guest输出为database lock is in use or owner unavailable，errno=13 Permission denied。这证明修复中遇到权限问题，不能据该统一提示认定确有锁持有者。只读检查现有宿主进程发现/proc描述符链接可读，而若干无关socket/anon_inode及普通目标的stat失败；没有读取用户正文、执行包事务或删除锁。

上一版package_lock_users对全部同UID进程的每个FD直接fstatat，任意非消失错误就返回7002，是误把无关FD权限扩大为数据库锁占用的实现缺陷。修订为用O_PATH定位锁并取得内核路径，按readlinkat读取FD链接比较，只匹配目标；定位引用从扫描中排除，不改变锁的0000权限。持有者未知时仍报告真实读取错误，文件变更/实际占用保护保留。删除权限失败、占用读取失败、实际占用、锁替换、服务不可达和7006恢复分别交前端显示原因，原通用失败文案不再隐藏这几类情况。

原生规格增加socket、匿名FD、设备同时存在的场景，并沿用本进程/子进程持锁与遗留释放；前端规格覆盖全部错误类别及重试时清理旧原因。仅做规格源码编译，不运行测试。目标设备实际释放、保持活动事务锁及Shared/Full提示待用户复验；本轮没有调用修复RPC、停止应用或清理锁，Release不在范围。

该权限误判修订已完成原生/Debug与规格源码编译、模块边界、资源XML、样式零错误及244项TODO检查，并保留数据仅安装；原生规格只编译对象、未执行。静态核对本项目PRoot的readlink/readlinkat统一出口及proc描述符路径规则，没有改动上游。安装后原锁大小与时间未变，未启动、未调用修复或运行测试。用户原失败保持待复验，不把构建和安装当作锁已释放。

## 全功能键盘入口未见的只读排查

2026-11-15，用户报告选择全功能键盘后未见打开键盘的小图标。只读设置确认为full/builtin；Shared Linux源码在full时向WindowSideControls传入keyboardEnabled，NativeWindowSidePanel把键盘按钮放在右侧收纳栏，初始仅显示箭头，鼠标移入或点击展开后显示键盘图标；设置页本身不挂该Linux窗口入口。尚未确认用户观察的是未展开侧栏、箭头也缺失或展开后缺按钮，因此未认定代码根因。当前未取得存活应用进程，未主动启动、切窗、展开侧栏、截图或输入测试，未修改产品代码；已向用户说明入口位置并询问观察状态。此记录只证明持久选择与静态显示条件，不证明设备实际侧栏可见或全功能键盘可打开。

## Shared光标旁全功能键盘入口实施

2026-11-15，按[统一输入法设计§1.1](../design/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)及[Plan优先切片](../progress/UNIFIED-INPUT-METHOD-PLAN.md#2-优先切片shared光标键盘入口)实施Shared Linux入口。用户明确授权实施，未授权Agent运行测试；本轮未启动应用、Guest、打开键盘、注入输入或截图，宿主Android统一输入桥接仍为后续切片。

LinuxContent把真实candidateCursor、窗口焦点和FULL模式投影为光标入口；与已有候选共享同一SpatialPopup，在光标下沿8dp，Shared维持默认1/2层距。按钮36dp、键盘图形20dp，未按候选字体大小缩放；无候选甚至无内置引擎对象时仍可显示，不以输入引擎就绪冒充打开键盘的前提。新按钮沿原openFullKeyboard/closeFullKeyboard操作，不另建IME连接或打开状态；普通/隐藏模式没有新入口。有效光标入口存在时原侧栏不重复显示键盘按钮，无真实光标时仍保留原备用；其他侧栏功能及Host现有入口保持。

复用原ic_full_keyboard图标与WorkspaceIconButton（SDK IconButton/Icon），透明结构内使用组件自身的暗色容器，前景沿原白色/蓝色窗口控件语义，Popup根补齐原生PicoTheme，不覆盖ColorScheme、不增加新配色或手写悬停动画。候选仍保持原配色/字号及handProtectedContent，键盘按钮沿原侧栏键盘控制可操作语义，不新增输入锁。按钮与候选共用非焦点Popup，不叠加另一张空间浮窗或透明大命中面；交互组件不取得Compose编辑焦点。

输入enable/disable、模式切换、失焦和销毁推进本地编辑代际；每次新编辑enable撤旧光标，按钮按代际退役按压状态，点击回调继续限定原编辑器、代际、窗口焦点与FULL模式，旧界面不能操作新的编辑目标。这些是设计已确认的输入所有权，不新增产品准入或校验限制。连接ready、真实Insets可见、焦点和现有needsRestart共同决定蓝色状态；退休/关闭只撤所属连接，旧close不能清掉新连接，show请求本身不置蓝。已有输入法选择、PC协议、输入长度、身份及密码等检查保持。

FullKeyboardShortcut保留同一窗口的诊断端点，光标按钮和侧栏实际命中矩形分别发布到端点；Debug读取与点击仍走真实Popup/Augment根，不以零尺寸标记或performClick冒充命中。诊断增加cursor/sidebar来源，旧端点销毁仍按对象身份清理，未实际调用这些测试入口。

工程BOM仍为6.1.9，无项目.pico-env.json；本轮核对同版[SpatialPopup API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)及已有原生输入证据，未升级SDK、未查询未对齐知识图。按incremental_patch复用窗口/布局和已确认设计；只有样式、静态差异、Debug打包及模块边界检查，没有运行skill中的启动/单测/设备Gate，依根目录当前会话授权边界交用户手测。定向样式0错误，2条既有collectAsState警告；前期应用中心并发接口/资源未接齐时按用户要求等待重试，没有修改另一会话源码，最终assembleDebug及checkModuleBoundaries通过。随后通过install-linux.sh --configuration Debug --no-launch保留数据安装成功；未启动应用或追加运行检查。

待用户手测U9/U10：在Shared Linux已支持text-input的编辑区点出真实光标，不展开右侧栏即可看到键盘图标；一次点击打开，实际展开后蓝色，再点关闭且选区/组合保留；英文无候选时图标独立存在，内置拼音时同一浮层同时显示图标和候选且选词有效；移动光标、滚动、缩放及切编辑区正确跟随；切窗、离开全功能模式及关窗撤掉旧入口，无光标应用仍可从侧栏打开。未运行前不标相应设备验收通过。

## 应用中心错误按阶段恢复静态交付

2026-11-15，用户确认按前轮审查做合适处理，不为所有错误增加修复弹窗。静态发现7001准备失败被误归未知提交、7005混合空间/忽略应用冲突、列表刷新按钮处于不可能显示的条件，以及7007可能在包已安装后产生。本轮在现有安装链维护，按[设计§5.2](../design/APP-CENTER-INSTALL-REQUIREMENTS.md#52-安装错误的具体恢复动作)与[Plan§7](../progress/APP-CENTER-INSTALL-REQUIREMENTS-PLAN.md#7-按阶段提供错误处理维护)实施，不新增下载、版本、摘要、签名或权限准入。

提交前7001显示重新连接、7003重新计划、空间失败提示释放空间；7009单独表达现有依赖/文件及忽略应用冲突，拒绝条件不改。准备阶段alpm_trans_prepare没有commit，按实际失败返回而不一律标7006；提交阶段可能部分写入仍保护原状态。未知提交继续只查询原tx，原计划不存在的服务恢复只读取recovery详情，不认领其他事务；接收结果同时沿用原同tx/非busy合同。

收尾失败由服务保留一份有界原tx与显式目标，get_tx返回PostProcessingFailed；客户端解析/连接恢复及新retry_postprocessing同步支持，只补规则写入，不重发安装。新plan或服务重启丢失记录时明确报原记录不可用，不猜目标；重复的同tx已完成收尾幂等返回。普通列表刷新从inFlight条件中移出；失败/收尾/刷新警告可见至处理或关闭，正常成功/取消保留计时。

下载/归档问题按类型呈现，确认重下载只清本任务失败安装包、对应私有分卷并重走原准备；正常网络中断保留续传。重下载仍格式失败时明确检查来源，不承诺能修好源包。实际包安装、home、用户配置及无关下载不清除。扩展失败展示网络、空间、版本记录及进度步骤原因，不把失败统一显示为升级需求。原锁确认修复沿用，不调用来跳过其他错误。

相关规格源码覆盖准备失败重连、不认领其他提交、计划重建、清理前确认与取消、收尾只补写不重装、故障原因及仅目标缓存清理；C规格检查收尾请求身份、busy、状态保留和重复结果。规格仅编译，不执行主机/设备测试。当前目标真机没有构造这些故障，实际通知/按钮、重下载范围、原事务收尾、未知提交和列表刷新仍待用户手测，Release不在本轮范围。

本项实际交付结果：原生服务、Debug、app/package-manager/artifact-download/runtime-supervisor-api相关规格源码及模块边界编译通过；原生两份规格只交叉编译对象，未运行。资源XML/唯一名称、样式零错误（三项既有警告）、244项TODO及差异检查通过。最终APK静态含原tx收尾入口和状态，保留数据--no-launch安装成功；未启动、未注入故障、未调用恢复/缓存清理或执行测试，实际设备行为保持待用户验证。

## Shared键盘展开后隐藏光标图标

2026-11-15，用户手测确认光标旁键盘图标已正确出现，但展开后仍显示不符预期；用户明确要求展开后隐藏且不保留选中状态。此事实只证明图标出现，不提升原U9/U10整体验收。按[设计§1.1](../design/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)修订Shared Linux入口，未扩展Host或Full。

LinuxContent区分有效光标入口和当前显示：沿原窗口实际连接/Insets可见状态，键盘展开后条件卸载按钮及其真实点击区，没有候选时卸载整个Popup，有候选时继续保留候选。收起且有效光标仍在时恢复入口，打开请求本身不隐藏，失败可继续点击。有效光标仍抑制侧栏重复键盘按钮；原无光标备用和Host侧栏蓝色开关保持。CursorKeyboardControl只保留打开动作，移除expanded、关闭提示及蓝色分支，Debug展开状态改读同一窗口所有者，不以已退役按钮判断键盘关闭。未改变已有校验、协议、编辑连接或输入内容，未新增校验。

复用现有SDK IconButton/Icon、PicoTheme及组件暗色容器/原白色前景，原生悬停保持；没有新图标、颜色、背景、窗口或布局根，也未改ColorScheme。按incremental_patch定向样式检查，不运行skill中的测试/启动步骤；Debug assemble及checkModuleBoundaries通过，定向样式0错误/2条既有collectAsState警告，244项TODO与差异检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功。没有启动、输入、截图或运行测试。

待用户手测：点击光标按钮展开后图标及热区消失，候选仍可正常选词；从键盘自身收起后当前光标旁图标恢复，英文无候选时同样工作；打开失败仍能重试，文字/选区/组合及原无光标备用保持。Release不在范围。

## Shared工具栏键盘按钮保留与激活修正

2026-11-15，用户指出展开后只应隐藏主窗口内的光标旁键盘图标，工具栏的键盘按钮必须保留并激活。源码确认此前把工具栏keyboardEnabled绑定为FULL且无有效光标，导致有光标就整项移除；这不是原工具栏收纳动画问题。上节及初版中“光标可用则抑制工具栏”的规则现由本节修正，不再作为有效交互。

按[设计§1.1](../design/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)恢复工具栏keyboardEnabled仅由FULL决定，继续使用原keyboardExpanded激活蓝色状态，并按原WindowSideControls动作点击收起；光标按钮仍只在未展开时显示。工具栏自身的展开/收纳和计时保持。拆开光标与工具栏的界面引用，分别按对象身份退役，已有fullKeyboardShortcut诊断getter优先光标、否则工具栏；共享同一窗口键盘状态/连接，光标入口销毁不能清除工具栏引用。候选、真实编辑焦点、输入协议及所有既有校验保持，无新增校验。

沿用既有Workspace/SDK按钮、图标、PicoTheme、白色与蓝色组件状态，没有新增UI颜色、hover、窗口或根背景。仅改现有Linux窗口入口显隐及引用，按incremental_patch检查，不扩展Host桥接或Full。Debug assemble及checkModuleBoundaries通过；按实际入口与Popup/工具栏主题根联合定向检查，样式0错误/2条既有collectAsState警告，244项TODO及差异检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功；未启动应用、Guest或键盘，未注入输入、截图或运行测试，Release不在范围。

待用户手测：在Shared Linux有真实光标时展开工具栏仍能看到键盘按钮；点击光标旁按钮打开后，只有光标旁图标消失，工具栏按钮激活；点击工具栏激活按钮可收起键盘、恢复未激活，光标旁图标恢复；无光标应用的工具栏打开/收起及候选选词保持。

## Shared原生编辑器统一输入静态交付

2026-11-15，用户反馈Shared Linux键盘已正常，但原生风格应用完全无法使用Fcitx5拼音或英文。用户反馈是当前原故障事实，未额外授权Agent动态测试。源码确认HostPcComposeInput原Shared路径只在FULL时包装PC协议，FileTextField/TranslationInput只读取键盘模式，没有把Shared真实编辑连接绑定到ChineseInputController；Host按需Linux准备也尚缺失，属于此前[统一输入Plan§3](../progress/UNIFIED-INPUT-METHOD-PLAN.md#3-宿主与guest统一输入实施范围)的未交付范围。

已将原Stage的编辑会话/坐标合同提升为公共HostTextInput/HostEditorContext，ModelEditorContent只保留Full呈现与来源坐标；不建第二引擎、会话或旁路。Shared按真实字段的父窗口稳定WindowId创建端点，文件管理器BasicTextField地址、原生创建/重命名、播放器共用选片/字幕框、截图保存及翻译输入接同一内置/英文偏好。HIDDEN内置/英文不建立PICO文字连接；内置键由唯一引擎处理，英文交真实编辑器。FULL仍用TYPE=26既有协议，原始按键同路分流。正文、过滤器、选区、剪贴板及Go/Done/翻译Enter规则保持。

BasicTextField使用真实内部连接，previewKey只在本端点取得原始键时转交，重投期间不再次过滤；原生EditText使用自己的EditableInputConnection，内部同步创建期间允许TextView自身的onCheckIsTextEditor判断，对Android/PICO的隐藏路径仍返回无编辑器/连接。切方法撤旧系统连接并重新协商，内容保持相同组合位置；窗口失焦、关闭及编辑目标切换清理旧所属，已转发修饰键成对释放。预编辑UTF-8位置转UTF-16后设置实际选区，空预编辑只结束已有组合，不删除原选区。

Shared候选继续ChineseCandidatePopup，位于真实编辑器光标下方8dp、原Shared默认1/2层距；BasicTextField以实际文字布局减水平ScrollState，EditText以布局、padding及滚动计算所属原生窗口坐标。Popup挂于字段实际子窗，候选不抢焦点，没有额外全窗透明命中面；切目标后旧候选结果仍由唯一输入代际隔离。Host光标键盘按钮本轮未新增，Linux已确认的按钮隐藏/工具栏激活规则保持。

Host内置键在唯一输入队列等待应用组合根准备：复用RuntimeSupervisor.withRuntimeUse、原startSession启动gate与实际RUNNING结果，不隐式初始化、下载、重置rootfs或打开Linux窗口。准备后回Main重核原编辑代际；运行时停止/失败先重置在途输入再断开侧车，旧队列不能因停止后恢复而重启会话。只新的实际内置输入可请求准备，英文、浏览和仅修改设置不触发。原GuestImeSession、侧车协议及组件保持，无新增依赖、持久字段、权限或校验；已有长度、密码、协议与窗口身份检查保留。

资料核对：Android公开[InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection)及[InterceptPlatformTextInput](https://developer.android.com/reference/kotlin/androidx/compose/ui/platform/package-summary)用于真实编辑连接、选择与拦截语义；Android16的[TextView源码](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-16.0.0_r1/core/java/android/widget/TextView.java)确认onCreateInputConnection会调用虚拟onCheckIsTextEditor，故内部构造与外部声明分开而不自造正文连接。SDK仍为6.1.9，复用前述同版Popup及既有真机层距事实，未使用未对齐知识图、升级SDK或启动工具设备工作流。

新增两项ChineseInputController规格源码覆盖Host准备期间换目标以及停止Linux后的旧队列隔离；仅编译源码，未运行测试。Debug assemble、模块边界、窗口规格源码编译通过，定向样式0错误/1条原有collectAsState警告，差异及244项TODO静态检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功。现有PicoTheme、SDK按钮、Popup及原候选配色/hover复用，不加颜色或根背景、不改窗口/Surface/GPU模型。未启动应用、Guest、键盘，未注入输入、截图或执行主机/设备测试；Release不在范围。

待用户手测U2～U8：Shared文件管理器地址和新建/重命名选择Fcitx拼音、数字/空格/点击候选只上屏到当前字段；英文模式直接英文且无PICO中文候选，系统模式及FULL原协议保持；播放器选片/字幕、截图保存、翻译使用同一偏好；横向长路径/多行滚动及子窗候选正确跟随；先不启动Linux，从Host输入触发既有单会话准备，不多开应用窗，准备期间切字段/关闭及停止Linux后旧输入不复活。剪贴板、选区、确认及播放保持；编译/安装不能替代这些运行结论。

## Shared Linux物理输入隐藏光标键盘入口

2026-11-15，用户实测FULL且设备连接物理键盘，点击Linux编辑区会正确显示光标键盘图标，但开始物理打字后图标仍与候选并存；用户要求物理输入后隐藏主窗口光标图标，直至再次放置/出现编辑光标。侧边工具栏键盘保留及真实展开激活的既有要求保持。源码当前仅以FULL、窗口焦点、真实光标及键盘未展开决定入口，未区分本编辑代际是否已收到物理输入；此为用户故障事实与静态原因，未主动复现或运行测试。

实施按[设计§1.1](../design/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)及[Plan§9](../progress/UNIFIED-INPUT-METHOD-PLAN.md#9-shared-linux物理输入时隐藏光标键盘入口)。本轮不扩展Host/Full、输入引擎或键盘协议；只调整Shared Linux光标入口显隐，候选与工具栏继续各自消费已有实际状态。构建与安装结果见下文。

实现仅在LinuxContainerActivity保存已物理输入的editorEpoch，光标按钮组合条件据此卸载，不新增连接、时间器或设置。物理按下在实际LinuxImeView.onKeyPreIme和Activity原键分发处只做观察：当前FULL真实编辑区、SOURCE_KEYBOARD、实际非虚拟设备及非软键盘事件触发；不消费事件或改变按下/释放。仅借Android[InputDevice.isVirtual](https://developer.android.com/reference/android/view/InputDevice#isVirtual())及[KeyEvent元数据](https://developer.android.com/reference/android/view/KeyEvent)区分来源，不枚举设备/记录标识，不把PICO私有PC回调、系统键或截图编辑作为Guest物理打字。输入观察回调随原编辑器销毁清理。

普通文字/候选更新不推进编辑代际，所以打字、退格、选词或箭头移动不能令入口重现；原编辑启用/禁用、失焦及键盘模式变化已推进代际，自动采用新编辑状态。触摸、鼠标主键、眼手/手柄和拖动滚动中的真实轻点共用已有forwardPointerButton主键路径清除抑制；悬停、滚动及释放不恢复。图标仍要求真实光标且键盘未展开，不把点击位置冒充编辑锚点。候选Popup、字体/8dp/1/2层距、工具栏keyboardEnabled和实际展开激活均不变，无新UI颜色/图形/窗口、无新增或改动准入校验；仅执行用户要求的可见规则。

Debug assemble及checkModuleBoundaries通过，定向样式0错误/2条原有collectAsState警告，244项TODO及差异检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功。未运行JVM或设备测试，未启动应用/Guest、打字、截图或注入输入，Release不在范围。待用户手测：连接物理键盘，点击Shared Linux输入框先看到图标，开始打字后仅保留候选，持续拼音/选词/退格不重现；再次点击放置光标或切到新编辑框恢复，继续物理输入再隐藏；全英文无候选时整条光标入口移除，工具栏键盘始终存在且仍可展开/收起。

## Shared Space键盘适配用户确认通过

2026-11-15，用户在最终物理键盘入口修订安装后明确反馈“现在在shared space下的各个操作已经通过”，并要求先提交及总结。本条将本轮Shared Space键盘适配记录为用户手动确认通过；不是Agent新增自动测试或逐项故障注入证据。最终Debug已完成assembleDebug/checkModuleBoundaries、相关窗口规格源码编译和定向样式检查，并以--no-launch保留数据安装；本次汇总没有重新启动、输入、截图或执行测试。

已交付并获本轮整体确认的体验：Linux应用与内置文件管理器/播放器共用文件框等原生编辑界面按所选Fcitx5或英文路径输入；HIDDEN不让PICO先组合中文，FULL保留PC原始协议。候选沿真实光标下方8dp和Shared默认1/2浮起层距显示，文本/选区、选词及焦点归属保持。Linux全功能模式的光标按钮只负责打开，实际展开后隐藏；工具栏键盘始终保留并按真实展开激活、可再次点击收起。连接物理键盘不会提前隐藏入口，实际物理输入后隐藏到再次点击放置光标/新编辑代际，候选刷新不令入口重现。

公共Host桥接复用单Fcitx队列和单PRoot；实际内置输入可准备已初始化的既有Linux会话，英文不启动引擎，不自动初始化或另开Linux窗口。用户本条未逐项列出未初始化/维护失败、准备中切目标、停止会话及重建竞态等异常场景，因此这些合同保留实现/规格源码状态，不单独宣称已有故障注入通过；不外推Full Space、Android Release、性能或完整阶段Gate。Host光标旁键盘图标尚未交付，现有Host工具栏入口保持，不以整体Shared反馈补造该能力。

本次本地提交仅包含本会话键盘实现、公共输入桥接及必要Full调用者适配、设计/Plan/指南和用户确认记录；并行应用中心、沉浸桌面、手势调试等改动保留在工作区，不提交或推送。简明操作总结见[Shared Space键盘适配](../guides/SHARED-SPACE-KEYBOARD.md)。

## Full Space系统输入可行性只读核对

2026-11-15，用户要求Full Space先分析并优先支持PICO系统输入法/普通键盘与全功能系统键盘。本轮只读getprop/pm path/pull核对当前PICO OS6.3.0和PicoIME1.2.8（versionCode1037055306），BOM仍6.1.9；只检查系统制品、SDK和源码，没有启动Stage、请求键盘、输入、截图、构建或安装。源码主动强制隐藏、SYSTEM临时转内置、应用内会话阻断系统请求；这些是临时产品策略，不是系统拒绝证据。

SDK标准输入链、PicoIME标准服务/提取文本及PC入口、固件独立IME容器/定位分支提供接入基础，但尚不能证明本工程Stage中两种键盘可见、回输及关闭可用。普通系统组合与TYPE=26全功能原始按键必须分开证明，不以Shared或Unity案例外推。详见[调研](full-space-system-ime.md)、[设计§1.2](../design/UNIFIED-INPUT-METHOD.md#12-full-space系统输入优先适配)和[Plan§11](../progress/UNIFIED-INPUT-METHOD-PLAN.md#11-full-space系统输入优先切片)；按仓库流程在新实施会话先交原生最小Debug纵向路径，默认仅安装后交用户手测。无新增Full Gate或Release结论，无产品默认/系统设置/权限变更，Shared基线fb85d194保持。

## Full Space原生系统输入与全功能键盘静态交付

2026-11-15，用户在Full系统输入分析/设计/Plan后明确“进行实施”。范围为[设计§1.2](../design/UNIFIED-INPUT-METHOD.md#12-full-space系统输入优先适配)及[Plan§11.1](../progress/UNIFIED-INPUT-METHOD-PLAN.md#111-原生最小切片实施)的Host原生最小纵向切片，Shared已确认基线fb85d194保持；当前目标PICO OS6.3.0/PicoIME1.2.8和工程BOM6.1.9沿前条只读核对，本轮不重新启动或做运行取证。

普通系统输入：Stage来源附件用同一个公共HostPlatformTextInput开放下游真实EditorInfo/InputConnection；HostTextInput保留编辑所有者而不绑定/过滤Fcitx，不改TYPE=26，不用应用候选冒充PICO候选。全功能模式：Stage持有单一HostPcKeyboardController，复用TYPE=26、keyCodeCommand、既有连接身份/实际焦点与PC按下释放校验；当前tick同步真实连接和IME可见状态，未用show请求标记展开。原生实际光标下沿8dp共用36dp按钮/20dp图形和候选浮层，展开卸载按钮，实际物理输入后抑制到重新点击放置光标/新编辑代际，虚拟PC键不触发。

Compose和HostPcEditText保留原字段正文、选区、布局、Go/Done/Enter及原验证；原生普通模式恢复软键盘请求。Full所属系统编辑会话在系统界面焦点交接期间保留逻辑编辑与光标，仍释放原始按键；真正字段失焦、目标/模式切换、卸载和Stage暂停/退出取消待打开请求、释放修饰键并退役旧连接。Shared保留原会话/焦点逻辑；没有放宽PC校验、增加能力门槛/权限或另建PICO源窗/Stage/Linux会话。Linux仍保留原HIDDEN和SYSTEM临时内置过渡路径，待原生显示/回输闭环确认后再迁移，未宣称全部Full目标已可用。

静态交付：assembleDebug、checkModuleBoundaries和spatial-window-host:compileDebugUnitTestKotlin通过（仅编译规格源码），定向spatial-ui-design-style检查0错误/1条既有警告，244项TODO及差异检查通过；使用项目内Debug APK快照，经install-linux.sh --configuration Debug --no-launch --apk安装成功，保留应用数据。构建/样式/安装日志分别在Git忽略的tmp/full-host-ime-build.log、tmp/full-host-ime-style.log、tmp/full-host-ime-install.log；安装后的临时APK副本清理，正式Debug产物保留。没有运行JVM/设备测试、启动应用或Guest、请求键盘、注入输入或截图；Release和完整Full Gate不在范围。

待用户手测：在Full文件管理器路径或创建/重命名字段，选择普通键盘+PICO系统输入，确认实际键盘/中文候选可见，选词、删除、确认返回原字段，收起后原窗口/选择保持；切全功能+英文，确认真实光标旁入口可打开真实PC布局，展开后图标消失，字母、Shift和退格作用于原字段，收起后入口恢复；可再切内置确认同一字段Fcitx候选与选词。物理键盘开始输入应隐藏入口，重新点击字段恢复，持续候选刷新不恢复。检查切字段/关闭子窗/返回Shared后旧输入和修饰键不残留。首先确认上述普通与全功能实际闭环，Linux专项尚待下一切片。

## 无界多窗统一球面静态交付

2026-11-16用户确认先体验人在球心，前方保持9米。按[设计](../design/SPHERICAL-WORKSPACE.md)及[Plan§15](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#15-人在球心的统一球面)，用共同经纬球面替代逐层折叠；逻辑行只保存纵向区间，正式排布、吸附网格、候选、逆坐标和上下运动同源。独立横纵曲率执行字段和控件删除，旧未知设置保留；距离补偿与像素/整数容量、输入/模态/版本/首帧及资源预算保持，不新增准入。

Debug打包、app/窗口规格源码编译及模块边界通过（319项任务），差异、244项TODO及UI样式静态检查通过；样式仅有设置页两项原有collectAsState提示。新增或更新球面、接缝、逆坐标、9米/距离比例、动画中间帧/重定向、逻辑焦点、冷行与网格规格，未执行。沿用锁定SDK6.1.9既有接口，官方中文索引与数学API页面本轮不可达，未新增SDK调用或外推运行结论。

最终Debug已保留数据--no-launch安装成功；没有启动/重启应用或Guest、运行JVM/设备测试、输入、截图或清数据。当前供给沿用本地testing及已有环境/场景清单，未重制资源或应用包。人在球心的9米可读性、多层曲率、四方向及快速切换、点击不导航、拖缩/落点/首帧、空态添加与调距均待用户手测；本记录不证明实际几何/光学/流畅度通过，Release不在本轮范围，原Gate不提升。

## Full Linux浏览器系统键盘未弹出反馈与定位

2026-11-16，用户反馈Full中未见PICO普通/全功能键盘或PICO候选，始终只有Linux内置候选；随后明确测试对象为浏览器，要求先适配浏览器这类Linux应用。此前原生最小切片没有覆盖此目标，不能把本次结果认作Host链路已测或平台拒绝；Full系统键盘仍未通过。

静态根因明确为Guest路径仍保留的三项应用策略：ImmersiveWorkspace固定HIDDEN并将SYSTEM传成BUILTIN，ChineseInputController全局setImmersive再次把SYSTEM转成BUILTIN，ModelImeEndpoint的appManaged标志令LinuxImeView不请求Android输入。ModelGuestCandidates只有内置候选，没有独立全功能打开入口；Scene.openKeyboard没有对应的Full Linux可见调用者。因此所测Linux路径确实无法请求所选系统键盘，不能用此结果判定PICO OS不支持。原生入口先有系统连接才创建编辑会话的潜在环节不属于本次已确认故障，暂不扩大修改。

本次按用户明确的Linux优先范围修复公共Guest输入，不按浏览器名称特判；恢复实际设置→现有LinuxImeView→系统输入链，撤除系统临时转内置，Full光标入口复用同一编辑代际和候选行，实际连接/可见与打开请求分别处理。继续静态/Debug/仅安装，不自行启动、复现、输入、截图或运行测试；普通系统输入与PC布局在Stage实际显示/回输仍待用户复验。

静态实施结果：Full Linux现按实际键盘模式与输入法配置，撤掉SYSTEM全局/Guest两层转换和appManaged禁止请求策略；不再通过旧soft布尔临时改键盘协议。原LinuxImeView连接保留存活、焦点、代际、协议及PC配对检查，新增连接日志仅含模式/输入法/输入类型等元数据，不记录正文。Stage窗口按模式设置软键盘自动显示策略并保持ADJUST_NOTHING，打开全功能仍需真实入口请求。已有Guest真实光标和候选ModelPanel共用ChineseCandidateRow，英文无候选时也显示打开按钮，不依赖系统先创建连接；实际连接与Insets可见后隐藏，物理输入抑制到再次点击/新代际。切目标先释放原PC键，暂停退役端点及请求，恢复按合成器已有编辑状态重建同一目标端点；没有改GPU、业务窗/Stage结构或新增Guest会话。

assembleDebug、checkModuleBoundaries、窗口规格源码编译、244项TODO、定向样式（0错误/0警告）和差异检查通过；最终Debug使用项目内APK快照保留数据--no-launch安装成功，临时APK副本随后清理。未启动应用/Guest、唤键盘、输入、截图或运行JVM/设备测试；未扩大Release/Gate状态。待用户在同一Full浏览器输入框先测普通键盘+PICO系统输入，检查键盘/系统候选与选词上屏，不应再被转成Fcitx；再测全功能+英文，检查真实光标旁图标、实际键盘显示、英文/Shift/退格和收起。最后可测全功能+内置，其中文候选按既有规则仍应是Fcitx；检查物理输入隐藏入口、重新点击恢复，以及切窗/暂停/返回Shared后无旧按键残留。浏览器上原故障尚待本版复验，原生链路未由本次反馈证明。

## Full系统候选再次失败与键盘能力划界

2026-11-16，用户反馈Full Linux浏览器修订后仍无PICO系统候选，提出候选可能依赖Shared窗口、若不可用应Full禁用，并询问自有入口唤系统键盘。此条记录系统候选的用户复验仍失败；本条没有新的全功能布局显示/回输通过或失败报告，不能外推其结果。

本轮静态核对工程BOM6.1.9、已有WorldSpace/framework制品及官方资料：系统光标携带容器/窗口token/图层实体，编辑附着与完整软键盘有不同呈现路径；当前Activity 1×1编辑端点不代表实际Linux GPU窗口锚点，是结构性缺口，尚无系统侧运行结果证明它为唯一根因。自有光标入口已存在，但仍只调用原Android showSoftInput；官方Unity空间/全局键盘说明独立路线存在，不能外推为Kotlin Stage已可调用。结论与产品建议见[调研§9](full-space-system-ime.md#9-候选附着与独立系统键盘的重新划界)。

建议Full系统候选暂按未支持显式禁用、保留Shared偏好，Fcitx/英文继续；系统虚拟键盘先找到适用于现有Stage的独立接入链，再做实现与手测。这是本轮分析建议，未修改产品默认、设置或校验，未编译、安装或运行任何测试/探针；不将候选失败标成整个PICO平台Full受限，不扩大Release/Gate。

## Full禁用PICO输入法与指定固件键盘链路静态交付

2026-11-16，用户明确Full中PICO输入法直接置灰不可用、默认Fcitx5，并要求专门分析用户指定OTA能否不用PICO原图标、由自定义按钮唤键盘。实施按[统一输入设计§1.2](../design/UNIFIED-INPUT-METHOD.md#12-full-space系统输入优先适配)和[Plan§11.4](../progress/UNIFIED-INPUT-METHOD-PLAN.md#114-full直接禁用pico输入法与指定固件键盘调研)，不再把灰显行为写为未执行建议。

设置中的PICO按钮已按Full状态禁用；WorkspaceSnapshot为每次Full会话持有默认Fcitx5拼音及可选英文/其他既有内置引擎，实际Provider与ChineseInputController均读取该来源。Full输入法选择不回写Shared输入法，退出恢复Shared、再次进入默认拼音；Full普通布局不再由Shared STANDARD联动强制回系统，直接物理键交Fcitx/英文，FULL仍保留原TYPE26协议。用户明确禁用对应唯一新增模式拒绝规则，Shared与其他现有校验保持；没有关闭Android全局输入法服务或增加权限。

指定ota-20261001的system.img为OS6.2.0/API36，PicoIME1.2.8静态链中，ComponentIME.onShowInputRequested/onEvaluateInputViewShown会进入HardKeyboardViewModel.setEvaluateInputViewShown，inputType25/26明确forceSoftKeyboardForPcInputType，不以前置点击原PICO悬浮图标为条件。原图标则直接调用同进程switchToSoftKeyboard，更新私有偏好；无需模仿点击或读取私有状态。PicoKeyboard包不是该标准IME入口，未导出主界面，公开OPEN_EDIT为物理快捷键配置；没有据该组件名建立伪唤起。完整方法、权限和版本边界见[专项分析§10](full-space-system-ime.md#10-指定ota中自定义按钮唤系统键盘的静态结论)。

因此自定义按钮发标准TYPE26请求有明确固件路线依据；当前Full代码已有这类请求，剩余应查真实View/Window焦点、连接被系统接受和空间呈现，不把添加按钮或重复show参数当修好。固件OS6.2.0不能仅因IME版本名相同当作当前OS6.3.0字节证明；本轮不调用隐藏API、不执行固件、不申请特权或更改系统IME设置。

assembleDebug、checkModuleBoundaries、app/spatial-window-host的compileDebugUnitTestKotlin（仅源码编译）通过，定向样式0错误/20条页面collectAsState提示，通过差异与244项TODO检查。最终Debug保留数据仅安装成功，未启动应用/Guest、打字、截图、运行JVM/设备测试或键盘探针；临时APK及固件反编译材料在结论整理后精确清理。待用户手测Full设置直接灰显PICO、默认拼音及切英文的实际输入，返回Shared选择保持；系统虚拟键盘的Full可见/点击/回输仍未验证，Release及整体Gate不变。

## Full Linux自有PICO键盘入口静态交付

2026-11-16，用户明确Full选择PICO键盘且未隐藏入口时，点击输入框先显示自制图标，再点击图标展开键盘。按[设计§1.2](../design/UNIFIED-INPUT-METHOD.md#12-full-space系统输入优先适配)和[Plan§11.5](../progress/UNIFIED-INPUT-METHOD-PLAN.md#115-full-linux显示入口后点击自有图标请求pico键盘)实施，首先覆盖用户指定Linux浏览器，不扩大原生普通入口范围。

Full的STANDARD/FULL均复用真实Guest光标辅助浮层，前者新增自有入口；Stage可呈现且当前编辑有真实光标时显示，不等待Android连接或窗口焦点才绘制按钮。点击沿原LinuxImeView请求系统键盘，实际连接与IME可见后隐藏；物理按下隐藏至重新放置光标，隐藏模式无图标且不自动show。Android焦点/附着/连接/编辑代际及PC配对校验继续用于真实请求和回输，Shared系统默认呈现策略保持。请求/就绪的INFO仅含元数据，不记录输入内容。

指定OS6.2.0/PicoIME1.2.8进一步确认25为Mac、26为Windows协议，Full显示入口与全功能均走既有26，不能把两个值解释为普通/全功能布局；分析与OS6.3.0未证明边界见[§11](full-space-system-ime.md#11-full-linux自有入口与pc协议选择)。PICO输入法Full直接灰显、默认Fcitx以及英文选择保持，系统键盘仅作为按键输入设备。

最终assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过（317项Gradle任务），定向样式0错误/0警告，差异与TODO静态检查通过。通过项目安装入口保留数据--no-launch安装成功，未启动应用/Guest、运行JVM/设备测试、注入输入或截图；供给继续复用当前本地testing及既有环境清单。待用户在Full浏览器手测显示入口→点字段只见图标→点图标实际弹键盘→Fcitx/英文回输与展开隐藏，并复核隐藏入口及物理键盘抑制。没有把静态show路线或安装成功写成Full键盘可用，Release及整体Gate不提升。

## Full普通键盘与入口延迟修订静态交付

2026-11-16，用户复验上版Full Linux：选择普通PICO键盘却弹全功能；鼠标点字段不见入口，物理键盘打字后才与Fcitx候选一起出现。此前STANDARD也走26为实现错误；本次反馈证明该场景PC键盘实际可见，普通布局与正确入口行为仍未通过，不能把两种布局合并验收。按[设计§1.2](../design/UNIFIED-INPUT-METHOD.md#12-full-space系统输入优先适配)与[Plan§11.6](../progress/UNIFIED-INPUT-METHOD-PLAN.md#116-普通键盘误用pc布局与入口延迟修订)修订。

普通选项恢复真实文本/数字/URI协议，仅FULL使用26；Full普通连接在点击入口后建立，收起或模式切换退役，没有使用全功能回退或伪造密码字段。编辑激活改Compose可观察，配置刷新不清已有光标，CompositorHost沿同目标快照补发，真正结束仍清理；入口不再依赖候选首次变化才刷新。物理输入抑制绑定Guest文本编辑会话，Android窗口焦点交接仍退役旧请求，却不能让同一字段重新显示入口；点击/新字段按原规则恢复。未新增拒绝规则或权限，旧焦点、连接、代际、长度及PC配对校验保持。

指定固件的KeyboardStyle明确普通ALPHA_NORMAL与PC_WIN/MAC不同；普通显示还取决于系统硬键盘配置及IME私有软硬偏好，ASCII提示也不保证中文组合旁路。完整方法、版本与未解决边界见[分析§12](full-space-system-ime.md#12-普通键盘布局错误与入口延迟反馈)。不把协议修正宣称为已能在物理键盘共存时强制打开普通PICO键盘，也不以普通文字连接证明Fcitx/英文一致性。

最终assembleDebug、checkModuleBoundaries及spatial-window-host/compositor-host规格源码编译通过（319项Gradle任务），差异与TODO静态检查通过；保留数据--no-launch安装成功，供给仍用当前本地testing和既有清单。未启动/重启应用或Guest、唤键盘、运行JVM/设备测试、输入或截图。待用户手测：Full浏览器点字段即见入口、物理输入后只留候选且不因焦点变化恢复、再次点击恢复；普通选项不得弹PC布局，需单独确认普通键盘实际展开及Fcitx/英文回输，全功能选项仍为PC布局。原故障保持待验证，Shared与Release/Gate不提升。

## Full应用级输入端点与键盘交接静态交付

2026-11-16用户确认入口显示正确，普通PICO键盘仍一次未见、PC全功能偶弹后经常消失；明确要求审视系统Full准入和应用接收后转发Guest的整体输入链。入口故障的用户确认只覆盖及时性/显示，不提升普通布局或PC保持及回输。按[设计§1.2](../design/UNIFIED-INPUT-METHOD.md#12-full-space系统输入优先适配)和[Plan§11.7](../progress/UNIFIED-INPUT-METHOD-PLAN.md#117-full应用级输入所有权与系统键盘交接审视)实施。

本次只读当前系统包与显示版本：OS6.3.0、PicoIME1.2.8/1037055306，包摘要3009692e137d…与指定OS6.2.0固件415fc475fde4…不同。以当前包静态核对ComponentIME、f7.f/f7.u和q8.l1，普通软键盘按独立系统空间UI/类型4设置，所查路径无宿主Stage禁用分支；普通显示仍受物理键盘及IME私有软硬偏好控制，只有25/26强制PC软布局，当前私有命令未见普通切软接口。Full一律禁止不能成立为本轮结论，普通实际可见及普通UID强制展开仍未证明；完整来源、方法与边界见[审视§13](full-space-system-ime.md#13-full应用级ime所有权与突然消失审视)。未执行系统APK、修改系统设置或申请新权限。

原链已由Full Activity的Android输入连接承接再经CompositorHost/单Smithay路由，并未直接焦点绑定Linux进程；问题在于按Guest重建View、Stage失焦使PC连接需重启、Insets不可见反向hide/restart、输入设置反复写ALWAYS_HIDDEN、Guest切换无条件调用共享Activity令牌的Host关闭，以及ON_PAUSE立即销毁端点。本轮保留稳定Activity编辑View，目标变化先退役旧连接/释放旧按键再换路由；PC在同一Guest窗口的文本启停保持原始连接，普通文字仍受字段有效性约束。系统空间焦点交接保留有效连接，显示请求仍等真实Window焦点；Insets只观测，一次挂载UNCHANGED，Host只关闭自己所属目标，短暂停顿释放按键/手势而真实ON_STOP关闭。旧连接、编辑/目标代际、输入长度及PC配对校验保持，没有新准入、源PICO窗、循环重弹或额外Linux会话。

最终assembleDebug、checkModuleBoundaries及spatial-window-host/compositor-host规格源码编译通过（319项Gradle任务），定向样式0错误/0警告，差异与244项TODO静态检查通过；保留数据--no-launch安装成功，供给复用当前本地testing与既有清单。没有Agent启动/重启应用或Guest、点击键盘、注入输入、截图、运行JVM/设备测试；系统包读取只作为静态分析材料。待用户手测Full浏览器PC连续输入/收起再开/切Guest后的保持和正确回输、旧窗口不收新输入、退出或实际后台关闭；普通键盘单独观察实际展开及Fcitx/英文一致性，不能以PC可见代替。没有故障时刻运行日志证明唯一消失原因，原键盘故障保持待验证，Shared与Release/Gate不扩大。

## Full显式键盘请求单次交接静态交付

2026-11-16用户要求继续实施，核对上轮稳定Activity端点、Guest路由及关闭责任改动已在当前源码，本轮补齐[设计§1.2](../design/UNIFIED-INPUT-METHOD.md#12-full-space系统输入优先适配)和[Plan§11.8](../progress/UNIFIED-INPUT-METHOD-PLAN.md#118-full显式打开请求在连接就绪后消费一次)的单次显示交接，不把已完成改动重复写成新建模块。

原Full点击在restartInput后先show、连接回调再show，pending直到可见才清，可让失败的旧请求在后续焦点变化再次执行。现Full每次点击推进请求代际，只在当前连接就绪、按原附着/焦点/身份及请求条件通过后，从统一出口发一次show并先消费该请求；连接就绪按已有needsRestart合同判断。普通字段结束、目标/模式变化和关闭取消旧请求，系统未展开时保留入口供新点击，观测不可见不重新触发。Shared保留原显示策略，PC配对、长度、真实字段和旧连接隔离保持，无新权限、准入规则、系统设置写入或循环重试；普通PICO物理键盘共存边界未因该请求修订而解除，机制见[§13.5](full-space-system-ime.md#135-显式显示在连接就绪后消费一次)。

最终assembleDebug、checkModuleBoundaries及spatial-window-host/compositor-host规格源码编译通过（319项Gradle任务），包含待重启连接不show的补充检查；期间另一会话ShellTrack接口迁移造成整包编译失败，等待接口补齐后重新完成全量任务，未覆盖对方修改或绕过检查。差异与244项TODO静态检查通过，供给继续使用当前本地testing及既有清单。最终APK保留数据--no-launch安装；未启动应用或Guest、运行JVM/设备测试、注入输入或截图。待用户在Full浏览器复验点击一次打开、连续输入/切Guest保持、收起后不自行重弹、失败后可再次点击，以及普通模式不误弹PC。系统实际显示和原消失故障仍待验证，Shared及Release/Gate不扩大。

## 球面方格与平面窗口切层修订静态交付

2026-11-16用户手测报告上移后窗口间出现巨大三角缝隙，随后明确容器应由小正方形组成，每窗n×m格且窗口模型始终为平面矩形。上一版只验证锚点满足球面方程，不能据此证明间隙或平面窗口铺排符合预期；此前把“贴合”理解为弯曲正文是错误解释，未实施该方向。

按[当前设计](../design/SPHERICAL-WORKSPACE.md)及[Plan§16](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#16-上下切层后的三角形缝隙反馈)改共同保角方格投影：同位置横纵使用同一比例，完整占位取整数基本格；列间距在共同中性参考按原实际分离规则求解，不随层数重排。上下等价于整套格窗绕球心旋转，左右按所属行共同格原点重投影，动画/逆坐标/网格/实际落点与真实厚包络共同消费同源完整尺度。原平面Mesh、Surface、真实像素输入及普通距离补偿保持，未新增准入或新SDK功能。

Debug、app/窗口规格源码及模块边界通过（319项任务），差异及244项TODO静态检查通过，相关数学/布局/运动规格仅编译未运行。已通过项目安装入口保留数据--no-launch安装；未启动/重启应用或Guest、运行JVM/设备测试、输入或截图，无清数据/提交/push。供给仍为现有本地testing和环境/场景清单；实际三角缝隙变化、平面阅读、上下/左右/快速导航/空层、点击、拖缩和首帧交接待用户手测，Release及原Gate不提升。

## Full容器起拖参考框与跨行网格静态交付

2026-11-16用户反馈标题拖动不能立刻看到参考框、无法跨行，以及操作网格只显示当前层；要求整个容器共用一片连续格面。静态确认旧反馈依赖有效候选、落点只检查源行，baseKey及高亮取activeRow。按[正式设计§5](../design/SPHERICAL-WORKSPACE.md#5-拖动起始反馈跨行落点与整体网格)及[Plan§17](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#17-起拖参考框跨行拖动及容器整体网格)迁移：来源视觉快照使抓取即有框；共同格坐标先选目标行，跨行按横向位置插入独立列并沿原Move/真实尺寸事务，保持视口及合法活动空行；整体参考Mesh覆盖原可呈现行范围并含空行/完整行高度，目标高亮取真实归属，缩放局部辅助平面同时保留。

Debug、app/窗口规格源码和模块边界通过（319项任务），差异及244项TODO静态检查通过，定向SpatialUI样式零错误/零警告。规格涉及起拖来源框无需事务、上下行/空行/不同焦点、原外沿接收范围、预览与取消不改归属、合法唯一活动空行、跨度保持、隐藏目标纯几何框、连续网格/网格预算及近距离行高完整；仅编译未执行。无新SDK功能或UI颜色，沿用SDK6.1.9既有Entity/Mesh/完整变换与PicoTheme/GHOST外观，冷窗口不因网格或落点框被唤醒。

最终Debug已保留数据--no-launch安装成功；未启动/重启应用或Guest、运行JVM/设备测试、输入、截图或清数据。当前本地testing和既有环境/场景清单保持，没有重制资源、应用或补丁，无提交/push。原用户反馈是否改善，以及起拖、跨行/取消/提交、完整容器网格与缩放辅助面的共存、首次GPU帧和退出清理均待用户手测；Release及原Gate不提升。

## 无界多窗撤销球面与恢复多层轨道静态交付

2026-11-16用户明确撤销完整球面容器，要求各层恢复过去独立轨迹函数，放大/缩小只显示平面网格。按[多层轨道设计](../design/MULTI-TRACK-WORKSPACE.md)和[Plan§18](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#18-撤销球面并恢复多层轨道)恢复逐层连接边界/深度/统一俯仰、各层横向轨迹及局部逆变换；上下插值轨道边界和俯仰，删除共同球面投影、专用比例、球面运动状态和整体曲面参考Mesh。平面矩形正文不改，缩放网格以固定对角为原点；标题起拖框、跨行/空行及取消保留，接收轨道按实际空间位置确定。9米初始距离和普通距离补偿、中央固定根及真实尺寸交接保持；原有限几何、角度、分离和资源预算检查按恢复算法保留，无新准入。

Debug、app/窗口规格源码及模块边界通过（319项任务），定向SpatialUI样式零错误零警告，差异及244项TODO静态检查通过；规格仅编译未运行。SDK6.1.9既有数学、Mesh及Entity接口复用，无新SDK能力。最终APK经项目脚本保留数据--no-launch安装成功，供给为现有本地testing及既有环境/场景清单；没有启动/重启应用或Guest、执行JVM/设备测试、输入、截图、卸载或清数据，无提交/push。

运行未验证，待用户检查多层旧轨道观感、上下/左右及快速导航、标题起拖参考框、跨轨道和已有空行的取消/提交、缩放固定对角平面网格与真实首帧、9米/调距和自由移出。此前球面设计及其记录保留为已撤销历史；静态交付与安装不证明原视觉反馈解决，不提升Release或DESK/ARCH/Gate。

## Full键盘隐藏归属修订静态交付

2026-11-16用户再次反馈完全未见虚拟键盘。仅只读已有操作的应用日志、系统输入历史与Activity事件：普通及PC点击均已建立连接，系统show后约0.18秒hide，原始隐藏调用栈已滚出，不能宣称已确定唯一运行根因；事实与Android枚举依据见[分析§14](full-space-system-ime.md#14-再次未见键盘已有操作的只读证据与关闭所有权)。未启动应用、注入输入或运行测试，未采集输入正文。

已修订Full键盘设置所有权：ImmersiveScene统一接收并发布模式/引擎，所有正文及附件仅读取，不再各自从HIDDEN初值驱动同一个Host控制器；Host只在当前Host窗口或真实Host编辑会话拥有输入时发hide，包含Guest附属翻译。Shared控制器默认作用域、身份/代际/焦点/PC配对校验保持。新增无正文INFO标记Linux主动隐藏原因、系统关闭当前连接及Host隐藏归属，不增加权限、自动重弹或准入校验；不把此静态缺陷认定为这次故障唯一运行原因。

最终Debug assemble、模块边界、窗口与合成器规格源码编译通过（319任务），244项TODO及diff空白静态检查通过；成功产物快照已按Debug --no-launch保留数据安装，安装退出码0，不自动启动。构建/安装日志在本轮忽略目录。待用户分别用Full Linux浏览器的普通PICO与全功能选项点击输入框和自有图标，确认实际弹出、保持及回输；若仍不弹，本版日志可区分应用显式hide、未拥有输入的Host尝试及系统连接关闭。Shared用户验收范围和Release/Gate不扩大。

## 无界缩放阅读列偏斜与跨行拖放静态交付

2026-11-16用户报告同层窗口缩放后中间窗口没有立即居中而呈斜向，再次要求标题拖动可迁入其它行。静态确认完整plan/previewSpan重算弧距但沿用旧focusU，只有轨道/偏好重投影会换算；标题跟手从已投影显示位置累计增量，会逐包丢弃剖面法向分量。未由Agent运行复现或收集设备证据。

依[正式设计](../design/MULTI-TRACK-WORKSPACE.md)及[Plan§19](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#19-缩放后的阅读列居中与跨行拖动修复)，两条尺寸路径统一保持原阅读位置，已提交几何与缓存是否可复用分开；完整重建也能保持阅读列中央和正向。标题改用原始Stage累计位移再求轨道接收，保留Transfer/Move/keepViewport、起拖来源框、取消/提交及真实首帧交接。既有容量/尺寸/捕获/模态/版本/首帧条件保持，无新准入或新SDK接口。

Debug、app/窗口规格源码及模块边界通过（319项任务），差异静态检查通过；相关缩放/位姿及实际上下行迁入提交规格仅编译未运行。APK保留数据--no-launch安装成功；没有启动/重启应用或Guest、执行JVM/设备测试、输入、截图、卸载或清数据。供给为现有本地testing及既有环境/场景清单，未重制资源，无提交/push。运行未验证，待用户手测中央/侧列宽高变化后的居中正向、连续预览与真实首帧、上下行和空行迁入/取消；Release及既有Gate不提升。

## Full键盘瞬现与原生附件焦点切换只读分析

2026-11-16用户再次反馈普通不弹、全功能仅瞬现且不可用。本轮只读已有操作的应用日志、系统logcat/输入历史及当前OS6.3.0固件，未启动应用/Guest/键盘、注入、截图、运行测试、构建或安装。15:37:33系统接收TYPE26显示后，焦点从主Activity窗口切到同Activity的Sys2996原生附件，随后关闭原连接并启动TYPE0空会话，旧连接即使仍保留View也已失效；普通15:37:30亦有相同空会话替换。连接关闭前未见本应用主动hide诊断，前轮Host关闭修订不能写作本次故障已解决。

当前固件ViewAttachment真实Window类型2996、默认可聚焦，精确SDK6.1.9附件内容有独立Android宿主；Linux编辑端却挂Activity主根。具体语义附件与焦点变化的因果触发尚未关联，不猜测一定是候选/工具栏。全功能的实际瞬现只证明Full显示，稳定可点击/回输尚未成立；普通完整布局仍未确认，所查输入法/服务方法未发现Full一律拒绝，物理键盘下普通软硬选择另有约束。研究方法、完整时间线、官方合同及部分反编译限制见[研究§15](full-space-system-ime.md#15-full键盘瞬现后的实际连接切换与支持边界)。原始日志只保留无正文元数据；临时系统APK/JAR与反编译材料精确清理，不入Git。

下一步以同Stage真实原生编辑附件分开验证普通/PC保持、键盘实际点击和原目标上屏，再决定Linux宿主迁移；这项基线未执行，Shared与Release/Gate维持原边界。本轮仅文档，TODO/差异静态检查通过不替代运行能力证据。

## 无界纵向小偏角与两层展开静态交付

2026-11-16用户反馈+1开始窗口之间三角缝隙过大，要求水平曲率不变、纵向接近圆柱并提供调试条；只展开0/+1，-1/+2只显示低矮起始提示。按[当前设计§5](../design/MULTI-TRACK-WORKSPACE.md#5-接近圆柱的纵向偏角与两层展开)及[Plan§20](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#20-纵向小偏角调试与两层展开)，纵向改为每层偏角乘相对行号并沿共享边界递推，默认2°、菜单0°～20°、0°为圆柱；保留旧有限/前向/75°及其它真实约束，不新增准入。横向投影、9米及普通距离补偿、缩放阅读位置保持。

偏好字段贯通存储和各轨道调用者，WorkspaceSlider拖动走Configure临时预览，松手Apply/保存，关闭只清自己持有的草稿；调参不隐式Reveal侧窗。真实正文仅0/+1投影，删除原-1/+2的半层正文渐隐，控制栏跟0。两侧存在时分别在最近起始边界显示2.5cm基准高度渐变GPU条，不含应用像素/标题/控件或碰撞，不创建Surface、附件、业务窗口或额外会话，资源固定并随Stage释放；两侧身份固定，不随另一侧提示有无而交换。

最终Debug、app/窗口规格源码及模块边界通过（319项任务），定向SpatialUI样式零错误零警告、提示条placement源码检查零违规/建议，差异/文档链接/244项TODO静态检查通过；规格仅编译未执行。SDK6.1.9现有公开数学/Entity/Mesh及材质路径复用，公开MeshModel页核对成功，中文llms读取失败，不扩展平台结论。最终APK保留数据--no-launch安装成功，供给为既有本地testing及环境/场景清单；未启动/重启应用或Guest、运行JVM/设备测试、注入输入、截图、卸载或清数据，无提交/push。

运行未验证，用户手测0°/2°等小偏角的三角缝隙、0/+1两层与-1/+2低矮提示、边缘无轨道及空轨道、快速切层、实时预览/保存/关闭撤销、缩放居中和跨行拖放。没有Agent实际光学或输入证据，不提升Release、DESK/ARCH或已有Gate。

## 无界默认10度与15米整数距离静态交付

2026-11-16用户明确将偏角改为10°，距离调试每步1米且按整数变化，上限15米、9米仅默认。按[设计§5](../design/MULTI-TRACK-WORKSPACE.md#5-接近圆柱的纵向偏角与两层展开)及[Plan§21](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#21-偏角10度与距离整数步长及15米上限)修改公共默认/范围、菜单步进与显示，旧偏角一次性采用10°后保留后续编辑；原0.9米通用下界、既有小数存档和普通距离补偿保持，无新增整数准入。旧小数第一次向相应整数档移动，已在下界的旧小数减小不反向增大。

Debug、app/窗口规格源码和模块边界通过（319项任务），定向SpatialUI样式零错误零警告，差异/文档链接/244项TODO静态检查通过；相关偏好/迁移规格仅编译未执行。最终APK保留数据--no-launch安装成功，供给为既有本地testing及环境/场景清单；未启动或运行JVM/设备测试、输入、截图、卸载或清数据，无提交/push。用户手测10°基线及后续保存、9～15米逐米变化/上下界、旧小数过渡及15米视觉补偿；运行未验证，Release及既有Gate不提升。

## Full内置平面键盘静态交付

2026-11-16用户明确不再强求系统PICO虚拟键盘，要求自有可点击/可拖动平面键盘、普通PICO参考布局及键面/键缘按下亮度。已按[设计](../design/SPATIAL-KEYBOARD.md)与[实施Plan](../progress/SPATIAL-KEYBOARD-PLAN.md)实现：Full光标入口打开自有普通/全功能键面、下横柄独立抓取、保留Stage内位置，虚拟键配对到原Linux/Fcitx/英文及Host真实编辑路由，收起/返回先关闭键盘。移除Full根部系统IME端点和PC控制器，附属翻译也不另启系统键盘；同Activity附件焦点交接保留当前自有接触，真正生命周期/输入源/目标退役仍清理。Shared系统键盘与支持检查保持，Full按用户替换设备决定不再依赖PICO支持检查；没有新增其它准入。

指定OTA镜像抽取库与分析缓存摘要匹配，键盘专用距离0.3～1.0米、俯仰20/5/-5/-20及松手参考距离已有静态依据，复用公共跟随/深度/释放计算，原窗口默认参数保持。首次前下方25°放置和显示帧采样为产品实现选择，不冒充原生全部布局/调度已恢复；提供器限制与证据见[逆向](spatial-keyboard-drag.md)。公共3D工作流入口拒绝当前工具契约，未创建Run或启动Editor；本轮复用已有Stage代码面板，不生成外部模型资产，沿项目有效Linux工具链完成。

最终Debug构建、窗口及合成器规格源码编译与模块边界通过，空间UI静态检查0错误/0警告、244项TODO和差异静态检查通过。成功APK快照保留数据--no-launch安装成功，未自动启动、注入、截图或运行设备/JVM测试，未做Release。本节只证明静态与部署，实际显示、英文/拼音/Host回输、按下光亮、鼠标/手部拖拽及近似原生手感待用户验收，Shared/设备Gate不扩大。临时抽取APK及反编译源已精确清理，REA证据包仅留本轮忽略目录，不入Git。

## Full默认键盘样式与关闭入口修订

本节版本已被用户下一轮否定，样式及右上关闭由后续“Full键盘按参考图及横柄左侧关闭修订”替代；仅保留当时构建/安装的事实，不构成原生外观通过。

2026-11-16用户否定首版平面键盘的任意外观，明确要求PICO默认样式仅去掉立体效果，并反馈没有可发现的关闭方法。按[设计§1](../design/SPATIAL-KEYBOARD.md#1-操作与布局)和[实施Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#复刻默认键盘样式与明确关闭入口)重做普通默认主面：五排行列与功能底排比例、24dp圆角、普通/功能键不同底色、白色按下及独立选中态、矢量功能图标。PC附加键放到单独页，每页右上常驻“× 关闭键盘”真实按钮，返回仍先收起；不重写已有拖动和输入路由。

指定OTA的PicoIME版本/摘要、资源与Compose证据、旧预览资源差异及平面化尺寸选择见[样式研究](spatial-keyboard-style.md)。主机静态布局预览只检查排布，不作为应用截图、头显观感或真机验收。Debug构建、相关既有规格源码编译和模块边界通过（319项任务），SpatialUI定向样式0错误/0警告，成功APK快照已保留数据--no-launch安装，安装退出码0；供给复用当前本地testing及既有清单。没有启动应用/Guest、执行规格或设备测试、注入输入或截图；没有卸载、清数据、提交或push。

待用户在Full浏览器及原生输入中复验默认PICO样式的平面观感、按下/松开键面与边缘亮度、右上关闭/再次打开/返回、移动后关闭，以及Fcitx/英文输入；外观及关闭问题保持待验证，不提升Shared、Release或既有Gate。

## 无界换层同步透明度与延后隐藏静态交付

2026-11-16用户报告换行先把离场成员隐藏完才滑动，恢复成员又先完整闪现再移动。静态确认prepareHandoff等待离场alpha归零，trackMembers只含新可见成员、scheduler逐帧硬设其alpha为终值，真正minimize/park还可能同帧处理多窗；这是源码时序和用户现象的对应关系，未采集本轮Trace，不能证明唯一性能根因或实际帧预算。

依[正式设计§6](../design/MULTI-TRACK-WORKSPACE.md#6-换层位移与透明度同时交接)和[Plan§22](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#22-换层同步淡入淡出与延后后台隐藏)，只对同一Tiled成员集合的换层取消预先淡出等待，真实内容/尺寸/版本/捕获/模态检查保持。所有实际入场、保持及离场成员由同一个轨道进度计算位姿和整组alpha；恢复时先设起点/透明度再启用root，冷端点从ModelWindow构造和scheduler绑定起就保持透明。稳定行身份对齐实际运动剖面与边缘空行，反向/暂停/恢复及减少动效沿同一时钟。完全透明且运动结束后，每空闲显示帧最多一次实际隐藏或端点停放，运动期几何重算合并到结束；不新增时钟、线程、Surface、GPU读回或资源准入，原保护原因/驻留合同保持。

最终Debug、app/窗口规格源码及模块边界通过（319项任务），差异、文档链接及244项TODO静态检查通过；相关同步动画、入场alpha、反向/暂停/减少动效、空行对齐、交接范围和后台预算规格仅编译未执行。复用SDK6.1.9已有OpacityControllerComponent层级透明度和公共位姿路径，公开API合同核对成功，中文llms读取失败。没有运行性能采样、应用/Guest启动、输入、截图、卸载或清数据，Release/Gate不提升，无提交/push。

最终APK经项目安装脚本保留数据--no-launch安装成功，复用当前本地testing及环境/场景清单，没有重制应用或资源。运行仍未验证，待用户检查上下滑动同步淡出/渐显、隐藏恢复不先闪现、快速反向及边缘空行、暂停/恢复与减少动效、运动结束后的后台逐项收尾；没有Agent光学或帧耗时证据，不量化收益或认定原故障已解决。

## 无界管理面板固定位置与层序静态交付

2026-11-16用户反馈上下切层时管理面板上下移动，且聚焦的自由窗口仍被管理面板遮挡。源码发现控制面板按当前行成员实际下沿定位，区域sync持续提升优先级，绘制栈又无条件将区域放在最前；焦点切离容器时先提升新窗后解除前景组，会保留错误的普通焦点顺序。以上为源码与用户反馈，未采集本轮运行画面。

按[正式设计§7](../design/MULTI-TRACK-WORKSPACE.md#7-管理面板固定位置与普通层序)及[Plan§23](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#23-管理面板固定锚点与解除永久置顶)，控制条/菜单/操作以模式固定名义高度锚在中央参考，不再受切层、窗口尺寸、偏角或空态影响；明确距离调节继续沿公共位姿和距离补偿更新。区域只在启用时登记优先级，实际区域焦点再提升；删除无条件绘制置顶，激活自由窗先退出旧临时前景组再提升目标。真正pin、距离例外、统一绘制/羽化/命中及资源/首帧校验保持，无新增准入。

最终Debug、app/窗口规格源码和checkModuleBoundaries通过（319项任务）；固定锚点、空态/成员尺寸/活动行/偏角、明确距离参考变化、聚焦任务及公共层序/焦点规格仅编译未执行。差异与244项TODO静态检查通过；定向位置扫描无违规，既有滚动导航带contains触发一条通用建议，已核对其所属面板局部矩形，与本次固定位置无关且保持。复用SDK6.1.9既有Transform与排序路径，没有新SDK接口或依赖；已核对公开TransformComponent主线程/米制局部变换合同，中文llms读取失败。

最终APK通过项目安装脚本保留数据--no-launch安装成功（退出码0），供给沿用当前本地testing和既有环境/场景清单。未启动/重启应用或Guest、执行JVM/设备测试、注入输入、截图、卸载或清数据，未做Release、提交或push。待用户复验上下/快速反向切层时共享条和展开面板固定、缩放/空态位置不跳、聚焦自由窗覆盖时画面和按钮命中一致，以及聚焦容器后恢复临时前景组和真正置顶窗口的原规则；运行和Gate保持待验证。

## Full键盘按参考图及横柄左侧关闭修订

2026-11-16用户再次否定前版外观，提供PICO实际键盘图片，并明确关闭应位于拖拽条左侧且看向横柄时才显示。已依据[设计§1](../design/SPATIAL-KEYBOARD.md#1-操作与布局)和[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#按用户参考图修订与横柄关闭)修订：浅色键面、18sp小字、顶部地球/窄麦克风/设置图标、空格语言标签、中/En指示及符号图形；删除主体右上文字关闭及宽厚横柄，换单根浅色细线和左侧圆形×。

关闭沿既有获权真实注视/鼠标悬停显示，从横柄移向关闭保留200ms，拖动或按住关闭时保持；隐藏时从ModelPanel组合移除，切来源/取消/眼手样本失效清理，不模拟点击、聚焦或新增系统输入连接。运动及输入桥保持，麦克风图形未启用，不新增录音权限/语音服务；图片未清楚展示展开横柄，尺寸选择不冒充原生实测。参考图、前轮固件推断的废止范围及配色/布局边界见[研究](spatial-keyboard-style.md)。

最终Debug构建、窗口/合成器既有规格源码与模块边界通过（319项任务），SpatialUI以11项照片配色检查0错误/0警告，中英文13项键盘资源及244项TODO/差异检查通过；规格未运行。最终成功APK快照通过项目入口保留数据--no-launch安装，退出码0，供给复用当前本地testing及既有清单。未启动应用/Guest、执行JVM或设备测试、注入输入、截图、卸载或清数据，没有提交/push/Release操作。主机预览只作排布示意，不是应用或头显证据。

待用户复验参考图对应的平面外观、无需点击即可注视展开左侧关闭、横柄到关闭的交接/离开隐藏、关闭再开/返回、拖动及Fcitx/英文输入；外观和原故障保持待验证，不把编译、样式工具或安装成功写成原生复刻已通过，Shared与既有Gate保持。

## 无界新增居中与鼠标跨行静态交付

2026-11-16用户反馈行内新增窗口偏离中央，标题跨行没有目标虚线框及松手迁入；补充确认仅试过鼠标且从未触发跨行。静态发现居中换算仅接受完全同序的成员列表，Join只reveal不center；Window全局鼠标桥在modelDragActive时退出，而managedPointer仍依赖局部Stage包；无输入GHOST又可能被管理临时前景组盖住且目标运动滞后。这些是源码缺口，没有采集本轮输入Trace或头显画面，不声明唯一运行根因。

依据[轨道设计§8](../design/MULTI-TRACK-WORKSPACE.md#8-插入后的阅读位置与跨行落点反馈)及[Plan§24](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#24-新增成员居中与跨行落点修复)，菜单Join明确居中首个新窗，结构求解按共同存活成员ID换算阅读位置；全局鼠标位置复用既有MotionEventAdapter和Global→owner变换，交原managedPointer累计器/closestTrack/Transfer→Move，已运输包在Stage移动路径去重。原SDK捕获/松手/取消保持，未伪造输入或新建识别器。目标虚线框继续复用预挂载无输入key，立即到实际落点，活跃期间在公共feedback层绘制于正文/容器前景组之前；结束后撤销临时层序，不改变管理面板普通层序、pin或0/+1正文/后台策略。

最终Debug、窗口/app规格源码及模块边界通过（319项任务），相关前/中/末插入、几何复用开关、Join居中预览与Apply、真实标题偏移及9米比例下多包跨行、可见/隐藏接收行与实际提交同落点、临时反馈层规格仅编译未执行；差异和244项TODO静态检查通过。复用SDK6.1.9及既有真实元数据/坐标路径，无新接口或依赖；官方中文llms与手势页读取失败，引用已有[鼠标路径研究](full-stage-mouse-native-motion.md)，不以编译代替当前固件运行证明。原容量、尺寸、模态/捕获、版本和首帧校验保持，无新准入。

最终APK通过项目脚本保留数据--no-launch安装成功（退出码0），供给复用当前本地testing及既有环境/场景清单，7份文档相对链接静态通过。未启动/重启应用或Guest、执行JVM/设备测试、注入输入、截图、卸载或清数据，无Release、提交或push。待用户手测菜单添加首窗正对中央、已有阅读列在插入/尺寸变化后正向、鼠标标题拖到上下其它行/空行出现清楚虚线框、停留及松手落点一致、取消/无候选不改归属、隐藏行落下后通过切层查看、自由窗口及管理面板原层序保持；运行及既有Gate不提升。

## 无界单行拖出相邻新行静态交付

2026-11-16用户对上一安装版复验明确反馈跨行仍完全没有效果，任意拖动只吸附回当前行，故§24不能认定解决。静态进一步确认接收轨道和Transfer都只接受已提交workspace；容器只有一行时没有任何第二行候选，亦没有从拖动创建新行的提交路径。此前补全全局鼠标运输和虚线框层序未覆盖这一条件，本轮无Agent运行或新事件Trace。

依[轨道设计§9](../design/MULTI-TRACK-WORKSPACE.md#9-单行也可拖出相邻新行)及[Plan§25](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#25-单行拖出相邻新行的缺失路径)，抓取时用原偏角/距离/轨道函数生成首尾边界各一个相邻接收带；ShellTiledRowTarget区分现有行和待创建行，ShellTrackHit以同一有限轨道距离选择，不引入伪造workspace ID。新行候选通过WorkspaceEdge及原Move流程获得真实行/列身份、跨度及目标几何，keepViewport按稳定边界行身份插入上下行序并保留原活动行，只保留允许的活动空行。已有行仍直接接收，取消不落拓扑；原预挂载GHOST显示真实新行/隐藏行位置，不唤醒整行。尺寸、容量、结构、模态/捕获、版本、首帧及几何有效性条件保持，没有新增准入或SDK能力。

规格源码覆盖单行上下接收、已有行不被新行替代、唯一/非唯一成员、上/下新行序、原活动行及跨度、取消再预览、真实提交与虚线框一致；只编译，不运行。构建/安装结果另补；途中并发手势分支/可空参数编译未完成，未改写其业务文件，之后共享HIT_OPAQUE_ALPHA被栅格引用但companion仍private导致编译错误，本轮仅开放internal类的companion可见性使原引用成立，阈值及命中条件不变。

待用户用单行窗口标题向上/向下拖入相邻行带，确认目标虚线框、松手新增该行并迁入、取消无新增、移走唯一成员后活动空行合法，以及已有其它行直接接收。原0/+1显示策略保持，因此移入下方隐藏行后正文仍隐藏，可切层查看；此项区别于回到原行。未授权Agent启动/运行测试、输入或截图，Release及既有Gate不提升。

本节最终Debug、app/窗口规格源码和checkModuleBoundaries通过（319项任务），差异、8份文档相对链接及244项TODO静态检查通过；所有相关规格仅编译未执行。最终APK经项目脚本保留数据--no-launch安装成功（退出码0），供给复用当前本地testing和既有环境/场景清单。没有启动/重启、JVM/设备测试、输入、截图、卸载或清数据，无Release、提交或push，实际单行拖出新行及既有跨行仍待用户复验。

## Full键盘普通窗口拖动与统一遮挡静态交付

2026-11-16用户确认参考图版外观较首版改善，但反馈拖动很差、左侧关闭过大且键盘始终被普通窗口遮挡/羽化；要求直接用普通窗口拖动，最远先7米，顶部原设置位改关闭，未支持语音不保留。该确认仅覆盖外观改善，不等于键盘整体验收。按[设计§1～3](../design/SPATIAL-KEYBOARD.md#2-拖拽与位置)及[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#普通窗口拖动7米上限与统一遮挡)修订。

现复用普通自由窗ModelSpatialDrag、ModelMouseDragVelocity、spatialFacing和ModelDistanceScale，真实空间点进入控制器；鼠标按显示帧消费最新MOVE，手部按事件delta，终止包不产生新移动或速度，取消沿原捕获结束，抓取滚轮沿普通步长调深度。原键盘1米上限、专用俯仰及松手补偿删除，用户指定的7米同时约束中心及手部深度映射，0.3米近端和普通窗口范围保持。进一步删除以Compose重组推进位姿的路径，由键盘唯一实体根逐帧直接提交，主体/横柄是固定局部子面板，普通距离缩放共同作用；关闭记位置，Stage退役在附件/租约收尾后释放根。

原绘制/命中归通用控制层、遮挡却将主体/横柄各当独立组，且栈无其正式成员。本次统一为稳定非置顶键盘组，绘制、输入、双向遮挡用同一身份与物理深度；打开/实际点击只提升显示交互目标并解除原管理容器临时前景，原业务编辑器与输入目标保留，切回普通应用沿原规则恢复。横柄与普通窗横柄一样只接收效果，不让透明热区投射遮挡；半透明命中复用普通窗口0.75界限，常量只移公共位置，普通窗行为保持。没有永久置顶、全局关闭羽化、伪造显示或额外系统IME请求；根因与边界见[研究](spatial-keyboard-drag.md#普通窗口拖动复用与遮挡归属修订)。

原顶部设置位替换为同尺寸透明底小×，所有页可关闭；左侧大圆形关闭、注视显隐/保持、语音占位及设置页删除，全功能页通过左侧键盘图标保留。定向SpatialUI样式11项照片配色0错误/0警告，中英文11项资源、244项TODO/差异及最终Debug/窗口与合成器规格源码/模块边界通过（319任务），规格未执行。并行修改的临时编译缺口等待收敛后重建，最终成功APK快照保留数据--no-launch安装退出码0；供给沿当前本地testing及既有清单。未启动应用/Guest、运行JVM或设备测试、注入输入、截图、卸载或清数据，未提交/push或执行Release。

待用户手测鼠标/近手/远手拖动及释放、滚轮/推拉至7米及反向、关闭再开位置、普通/置顶/管理窗口交叠及交替聚焦后的羽化/半透明/命中、右上关闭/返回、Fcitx/英文及原生输入回输。原运动及遮挡故障仍待复验，不把编译/安装当作跟手性或光学证据，不提升Shared、Release或既有Gate。

## 无界来源行移出后居中静态交付

2026-11-16用户反馈移走窗口后来源行未居中。静态确认上一版共同存活成员映射仍把旧focus作为外推/插值依据，原中央成员离开或只剩一列时保留了空阅读位置，导致剩余窗口偏斜。依据[轨道设计§10](../design/MULTI-TRACK-WORKSPACE.md#10-来源行移出后的居中)及[Plan§26](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#26-移出来源行后的剩余窗口居中)，成员离开来源行时直接选择旧阅读位置最近的未最小化剩余成员作为新阅读锚点，等距优先右侧，使用该列新弧距；原中央列存活保持它，只有一列则该列居中。

规则位于共同ShellTilingLayout，Move到已有/相邻新行、Remove及关闭重排同源，拖动预览和最终提交一致，取消沿原计划恢复；没有按入口补不同居中特判。纯插入和尺寸调整仍按原阅读位置换算，显式导航优先；原活动行、空行、跨度/像素、容量、捕获/模态、版本、首帧与显示策略保持，无新准入或SDK/资源变化。规格源码覆盖首/末/中央/多成员移出、原中央列存活、仅余一列、跳过最小化及几何复用开关，并覆盖已有行/新上行/新下行/移出容器的预览、取消和Apply；只编译未执行。

最终Debug、app/窗口规格源码及模块边界通过（319项任务），差异、7份文档相对链接及244项TODO静态检查通过；最终APK已保留数据--no-launch安装成功（退出码0），供给沿用当前本地testing和既有环境/场景清单。没有启动/重启应用或Guest、运行JVM/设备测试、注入输入、截图、卸载或清数据，无Release、提交或push。待用户复验跨行移走原中央窗口后来源行最近剩余列正对中央、仅余一列居中、移走侧窗保留原中央列、预览/取消/松手连续，以及接收行和新行落点不退化；运行及原Gate不提升。

## Full键盘固定大小与移除擅加按钮静态交付

2026-11-16用户反馈键盘体积过大，并明确否定顶部第二个按钮。静态确认上轮把普通窗口距离缩放连同拖拽移入键盘：0.45米参考基线下，3米时0.5米主体扩大到2.5米，7米时扩大到5.7米；顶部第二按钮是Agent自行增加的PC功能页入口，不能以用户要求普通键盘拖动为该额外UI授权。按[设计§1～2](../design/SPATIAL-KEYBOARD.md#1-操作与布局)和[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#固定大小与删除擅加功能页)删除距离缩放，恢复0.5米固定宽、根scale=1，并删除额外按钮、扩展页、专属状态/资源，不转移到别处或增加替代入口。物理键盘修饰输入不属于该虚拟扩展页，原路径保持。

原逐帧实体根、公共拖动/7米中心上限、原生输入桥、右上关闭和统一层序/遮挡保持；无新增校验，原身份/焦点及配对条件不变。Debug assemble和模块边界通过（315任务），SpatialUI定向11项配色检查0错误/0警告，中英文10项键盘资源及244项TODO/差异检查通过。最终成功APK快照通过项目入口保留数据--no-launch安装，退出码0；供给继续复用当前本地testing及既有清单。未启动应用/Guest、运行JVM或设备测试、注入输入、截图、卸载或清数据，未提交/push/Release。

待用户在头显确认键盘固定大小、前后拖动不膨胀、顶部只有语言/返回与关闭，兼顾原点击/关闭和输入；实际大小和故障尚待复验，不以静态/安装成功宣称运行问题已解决，Shared及既有Gate不提升。

## Full键盘恢复距离保持与基础等比缩小静态交付

2026-11-16用户明确纠正：键盘太大应等比缩小窗口，不应删除拖拽时视觉大小基本不变的属性。前轮将物理米制大小增长误认为视觉放大，未经要求取消了距离补偿；固定0.5米/scale=1方案撤回，不能列作用户认可。按[设计§1～2](../design/SPATIAL-KEYBOARD.md#1-操作与布局)及[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#恢复距离保持并等比缩小基础尺寸)恢复同一ModelDistanceScale，首次定位capture实际参考距离，只设基础base=0.7；后续距离因子不改曲线或逐帧重设参考。主体、按键、关闭、横柄及实际命中共享同一根变换，在同一距离下为原来70%，参考约0.45米位置键面宽约0.35米。70%为本轮暂用参数，不记为用户已验收尺寸。

额外功能按钮/页面继续删除；原拖动、7米中心上限、右上关闭及统一遮挡没有另行改动，无新增校验或输入准入。Debug assemble及模块边界通过（315任务），244项TODO与差异静态通过；未新增或运行测试。最终成功APK快照经项目入口保留数据--no-launch安装退出码0，供给沿当前本地testing及既有清单。未启动应用/Guest、执行JVM或设备测试、注入输入、截图、卸载或清数据、提交/push或执行Release。

待用户确认参考位置的缩小尺寸、向远/近拖动仍基本保持视觉大小、整组比例与实际命中、关闭再开及顶部无额外按钮。没有头显观感证据，大小与距离保持仍待复验，不提升Shared或既有Gate。

## 无界拖动三分区与管理控制组内层序静态交付

2026-11-16用户要求中央A/右B场景下，B在A右侧落下应让B居中、A左移，越至A左侧交换，仅A中央附近可上下叠放；同时报告切层时控制被成员羽化，明确控制只需高于本容器成员，自由窗仍能遮挡。依据[轨道设计§11](../design/MULTI-TRACK-WORKSPACE.md#11-标题拖动的居中叠放和交换区域)、[§12](../design/MULTI-TRACK-WORKSPACE.md#12-管理控制的组内层序与换层遮挡)和[Plan§27](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#27-目标窄区叠放侧边居中与管理控制内部层序)，已调整纯候选和公共组内排序/遮罩政策。

Stack仅在中央窄区（完整目标宽约20%、半宽最多原10cm）使用原迟滞/上下插入缝，近来源侧Center保持列序/跨度及活动行并将拖动成员居中，远侧Swap沿原单成员交换；预览/Apply/取消共用真实布局。ModelContainerPolicy将成员排列在控制后，保留控制相对全部自由family的原顺序，priority/stack及命中共同使用，不恢复全局置顶。整family离场立即停止发送遮挡，隐藏行入场到共享alpha精确到1才恢复；成员永不向区域控制发送效果。策略更新清旧mask/previousMask及渐隐，priority revision让旧GPU异步结果被原版本条件拒绝；正文、标题和附件共用资格，不等minimize或新增独立时钟。尺寸/容量、模态/捕获、版本、真实首帧及资源所有权检查保持，用户指定的触发区/遮挡语义之外没有新增准入或SDK/Surface/依赖变化。

最终Debug、app/窗口规格源码及模块边界通过（319项任务）；左右镜像区域、迟滞/不可叠放、Center预览/取消/Apply及尺寸不变、五family全排列的内部顺序与自由相对顺序、基态/过渡及真正free pin、共享alpha端点/发送资格及异步版本规格仅编译未运行。差异、9份文档相对链接和244项TODO静态检查通过；最终APK通过项目脚本保留数据--no-launch安装成功（退出码0），供给复用当前本地testing和既有环境/场景清单。未启动/重启应用或Guest、运行JVM/设备测试、注入输入、截图、卸载或清数据，无Release、提交或push。实际三分区手感、让位和松手、上下切层的控制稳定与羽化、自由窗遮挡及真实按钮命中仍待用户复验，Gate不提升。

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

## Full键盘首次距离与等距视角召回静态交付

2026-11-16用户要求首次键盘距离加倍、范围内关闭再开继续记位；打开后转头再点编辑目标，以及收起转头再展开，若键盘到视野边缘/外则移回当前前方，保留到人的实际距离。用户明确确认总FOV80°×70°，即左右各40°、上下各35°。按[设计§2](../design/SPATIAL-KEYBOARD.md#2-拖拽与位置)和[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#首次09米与超视角等距召回)实现首次0.9米；保留旧0.45米补偿参考、0.7基础比例及同一距离曲线，没有以改初始位置再次删掉大小保持。

只在真实编辑交互或显式open时记录当前目标的位置请求；Guest启用/活动输入光标交互、Host会话/放置光标均已接入，默认Shared回调为空。Scene显示帧按真实HMD局部坐标检查中心±40°/±35°，范围内不移动，范围外以召回前当前径向距离放到新朝向前下方，保持scale与补偿基准、结束旧惯性、保留原正文输入目标。关闭/换目标清旧请求，纯扭头/候选/光标几何刷新不生成召回，隐藏时不自动打开。几何、来源及边界见[研究](spatial-keyboard-drag.md#首次距离与输入触发的等距召回)；不将用户舒适FOV当作设备实际投影值。

最终Debug、窗口模块既有及新增三项几何规格源码与模块边界编译通过（317任务），244项TODO/差异静态通过；规格未执行。最终成功APK快照经项目入口保留数据--no-launch安装退出码0，沿当前本地testing及既有清单。未启动应用/Guest、运行JVM或设备测试、注入输入、截图、卸载/清数据、提交/push或Release。

待用户手测首次0.9米、范围内关闭再开记位、展开后转头点击Linux/原生编辑器的召回、关闭转头再展开的召回、左右/上下边界及后方、召回前后距离和整组大小保持，以及单纯扭头不跟随。运行未验证，未宣布几何/焦点交接已在头显通过，Shared、Release与既有Gate不提升。

## 无界按住事件重复冻结让位预览静态交付

2026-11-16用户反馈B移动到A左右侧但未松手时，让位动画有时正常、有时不启动。源码发现持续controlPointer包都会调用pauseNavigationForPress，而旧navigationFrozen仅在找到运动后置true：初按静止未锁定，候选让位开始后下一HELD会冻结它；同候选/feedback保持导致不会重发动画。初按已有运动时反而先锁定，因此不复现同一停动路径。这是源码条件分析，未采集本轮输入Trace，不宣称唯一运行根因。

按[轨道设计§13](../design/MULTI-TRACK-WORKSPACE.md#13-一次按下只冻结一次原导航)与[Plan§29](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#29-持续按住错误冻结让位预览)，ShellPressMotion按实际ShellInteraction.Capture生命周期消费一次暂停，空运动也消费，后续HELD不碰候选动画；同设备/指针的新Capture仍重新处理，无需空闲帧。已有原导航用现有scheduler租约和直接呈现精确停位，再沿原alpha通道收敛，避免普通动效偏好覆盖reduced批次。既有DIRECT/RESIZE/ACCESSORY写权、候选迟滞/变化与Apply/Cancel、版本/模态/捕获/尺寸和真实首帧条件保持；不每帧重发计划、不新建时钟或伪造MOVE。

最终Debug、app/窗口规格源码及模块边界通过（319项任务），差异和244项TODO静态检查通过；无原导航/有原导航、单次预览提交后连续HELD、精确停位/普通动效偏好、alpha与直接写权、新捕获快速重复的规格只编译未运行。没有新增SDK接口、依赖、资源或准入条件。最终APK已由项目脚本保留数据--no-launch安装成功（退出码0），复用当前本地testing及既有环境/场景清单；7份文档相对链接静态通过。未启动/重启应用或Guest、执行JVM/设备测试、输入、截图、卸载或清数据，无Release、提交或push；静止画面起拖与导航未结束时起拖的预览持续性、左右反复/停住/松手/取消及快速再次拖动仍待用户复验，Gate不提升。

## Full键盘紧密矩形键与点击音效静态交付

2026-11-16用户要求现有圆形键改为紧密排布、小圆角长方形分隔，按击变色并有键盘点击音效。按[设计§1](../design/SPATIAL-KEYBOARD.md#1-操作与布局)和[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#紧密矩形键与点击音效)将键角27→4dp、单侧间距4→1dp、正常分隔边线1dp，Shift/退格填两侧原空隙，键区共用实现覆盖数字/字母/符号/表情和底排。实际按下浅蓝、松开/取消恢复；补原GPU栅格的pressed/selected变化通知，避免只改状态未提交纹理。有效onClick一次系统标准键盘音效后走原键行为，不在悬停/取消/拖动播放，不改整体大小、距离补偿/召回、拖动、遮挡和输入所有权。

官方单参数AudioManager接口与UI音效设置关系已核对，未新增声音开关、权限、音频文件、播放器或音频焦点，未写系统音量/设置；具体来源与边界见[样式研究](spatial-keyboard-style.md#紧密矩形键与按键音效)。最终Debug/模块边界通过（315任务），SpatialUI按11项配色检查0错误/0警告，244项TODO/差异静态通过；主机布局示意只作键形/排布/按压配色检查，不是应用截图或真机验证。成功APK快照经项目入口保留数据--no-launch安装退出码0，沿既有本地testing及清单。未启动应用/Guest、执行JVM/设备测试、输入或试听、截图、卸载/清数据、提交/push/Release。

待用户确认密排小矩形及分隔线、按下/松开/取消颜色、连续快速点击每次只响一次、空格/退格/回车/功能与表情键，以及系统音效设置和音量下的实际听感。运行未验证，不把编译/安装当作已听见声音或显示通过；Shared和既有Gate不提升。

## Full键盘缩小半键错列与圆角修订静态交付

2026-11-16用户反馈键盘/单键仍过大、相邻行不应竖直排列，明确要求真实键盘的半键错列、键角加倍及普通内置面板外框圆角。旧数字/Q行同起点、ASDF/ZXCV相差整数列，实际有多处相邻行键中心对齐；前轮边框任务改Shift/退格宽度和间隙超出当时要求，不能把那次交付当用户认可的新排布。按[设计§1](../design/SPATIAL-KEYBOARD.md#1-操作与布局)及[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#缩小半键错列与圆角修订)只做本轮明确修订。

整组基础比例0.7→0.56（再等比缩小20%），单列距72→68dp；数字/Q/A/Z起点0/0.5/1/1.5键，相邻首键中心依次34/68/102/136dp，连续半列错位，不增加按键或更换键序。键角4→8dp，外框32dp替换为现有内置面板共用ShellDockAppearance.RootCorner=16dp。距离曲线/首次0.9米/等距召回、运动/遮挡和按压变色/声音路径保持；无新增校验。证据与旧排布边界见[样式研究](spatial-keyboard-style.md#半键错列缩小及内置面板圆角)。

最终Debug assemble/模块边界通过（315任务），SpatialUI按11项明确配色检查0错误/0警告，244项TODO/差异静态通过；成功APK快照经项目入口保留数据--no-launch安装退出码0，沿既有本地testing及清单。主机示意只核对半键错列/键角/外角，不是应用截图或头显证据。未启动应用/Guest、执行JVM或设备测试、注入输入、截图/试听、卸载/清数据、提交/push或Release。

待用户头显复验整体及按键尺寸、数字与各字母行半键错位、8dp键角和普通内置面板外角、点击命中与既有变色/音效；本轮只完成静态和部署，未把大小/排布写成已验收，不提升Shared或既有Gate。

## 无界合并高度与预览松手接续静态交付

2026-11-16用户报告中央A与左B上下合并后留在左侧、堆叠正文过短且中缝多格、拆开仍短；随后报告B拖至A左侧让位预览已结束，松手重播整行滚动。静态定位分别为Stack未请求居中、底栏占用外再加网格间隙/自动分高套用手动步长、部分脱离堆叠入口保留旧短高度，以及publish从旧focus重建行标量。没有自行启动或复现，用户观测与代码推断分别保留。依据[设计§14/15](../design/MULTI-TRACK-WORKSPACE.md#14-合并居中共享竖向间隙与解除合并)，交付记录见[Plan§30/31](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#30-合并列居中竖向留白与拆分恢复高度)。

合并结果列显式居中，容量/完整摆放/连续预览共同使用底栏及附件与名义间隙共享的规则；自动分高使用基础整数格，手动拖角步长保持，实际控制与应用尺寸约束继续保留。同排拆列及跨已有/新行移动统一识别解除堆叠，来源余窗与独立新列重新填满自身可用高度，真实resize仍走原首帧事务。匹配已Apply候选的publish继续逐窗目标/速度，不再从旧focus重建刚性行运动；真正导航保持原路径，完成预览保持原位、未完预览接续，被拖窗只从实际手持位置落点。没有新增用户准入检查，原版本/模态/捕获/内容首帧等限制保持。

Debug assemble、app/窗口规格源码编译和模块边界通过（319项任务）；差异、文档相对链接及244项TODO静态检查通过。最终APK经项目脚本保留数据--no-launch安装成功，沿用当前本地testing与既有环境/场景清单。未启动/重启应用或Guest、执行JVM/设备测试、注入输入、截图、卸载/清数据、Release或提交/push。待用户复验左右镜像合并居中、堆叠间隙/高度、同排及跨已有/新行拆分后两侧高度，以及左右候选在预览完成/仍进行时松手无重播；本轮为静态修改与部署，不将实际观感或既有Gate写成通过。

## 无界侧边拖动单列步进静态交付

2026-11-16用户报告A中央、B右一、C右二，C拖到B右侧后直接居中C造成跨两列旋转；要求任意一次侧边移动最多旋转一格，此例应B中央/A左一/C右一。代码静态确认近侧Center候选无条件center被拖窗，没有相邻列上限；本轮未自行启动或复现，不把代码推断写成设备验证。依据[轨道设计§16](../design/MULTI-TRACK-WORKSPACE.md#16-侧边拖动最多旋转一列)将旧候选/命令替换为Step/StepTiledRow，stepToward在共同投影路径按原几何focus最近列向被拖列最多走一列；selected与预览后画面不作为累计起点。几何复用及完整求解同源，预览/目标框/Apply一致且接续现有轨迹，正常center、叠放、交换及原尺寸/首帧/版本/捕获/模态检查保持，无新增准入。

Debug assemble、app/窗口规格源码编译及checkModuleBoundaries通过（319项任务），补充三列左右镜像/选中偏离阅读列/反复候选/取消/Apply/GHOST，以及五列不等宽的左右远侧和复用/重建投影规格，仅编译未执行。差异、244项TODO及9份文档相对链接静态通过；最终APK经项目入口保留数据--no-launch安装成功，沿用本地testing与原环境/场景清单。未启动或重启应用/Guest、运行主机/设备测试、注入输入、截图、卸载/清数据、Release或提交/push。待用户复验此三列场景及镜像只转一格、候选停留/反复切换/取消、松手接续，以及原窄区叠放和远侧交换，运行体验与既有Gate保持待验证，见[Plan§32](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#32-侧边拖动从原阅读列最多前进一列)。

## Full键盘原生音效与记忆全功能布局静态交付

2026-11-16用户反馈通用键盘音效不符要求，指定复用所提供固件的点击音；要求把顶部左侧语言按钮改为全功能布局入口，按新参考图展开并记忆，Shift/Ctrl/Alt/Win先预选，普通键触发一次组合并全部复位，重复点同修饰键发送一次独立点击。属于用户操作与需求证据，不能写为本轮运行通过。

静态核对指定OS6.2.0 PicoIME 1.2.8/1032906770的SoundPool创建与音效映射，复制两段普通、退格和空格四个原始OGG，逐字节对照一致，共19495字节；保留单流、媒体通道、原始增益/速率，不再调用FX_KEYPRESS_STANDARD。Stage一次预载/退役释放，不使用私有空间化接口，无录音/音频焦点/正文日志。来源摘要及反编译类见[样式研究](spatial-keyboard-style.md#原生按键音频与全功能布局2026-11-16)。

新增1192×390dp六排PC布局，含F区/主键/三列导航/方向键，中英文入口保留末排；扩展实际面板宽及横柄相对底部位置，保持同一中心/根scale/距离补偿/7米拖拽和双向遮挡。顶部左键可切回普通，布局选择保存应用私有偏好，关闭/重启恢复，预选不持久化。修饰键第一次点击不发送、再次点击自身配对、多个预选在普通键点击时按序Down/键Down-Up/逆序Up后全部复位；关闭/转移目标/切布局清除未发预选，Caps/Scroll按真实锁定键投递。公共键码表补Scroll Lock/Pause并修复F11/F12非连续evdev映射，无应用特判。

最终Debug打包、模块边界和规格源码编译成功（317任务），五项新增规格仅编译未运行，覆盖Ctrl+Shift+A事件及meta、重复修饰键点击、已有右Shift的隐含符号Shift去重、双侧Shift释放及PC键码。样式检查0错误/0警告，244项TODO及差异静态检查通过。成功Debug APK快照经项目脚本保留数据--no-launch安装成功、退出码0；未启动应用/Guest、执行JVM或设备测试、注入输入、截图、试听、Release、提交或push。安装仅证明部署，不证明声场/布局/输入已通过。

待用户手测：普通/退格/空格音效及快按；左上展开PC并关闭再开、退出重进的记忆；英文Shift→A、Ctrl→Shift→A、第二次Shift独立点击及左右修饰键高亮/复位；F11/F12、导航/方向、Caps/Scroll、中文候选与普通输入；展开/缩回尺寸及关闭/拖拽/距离补偿仍符合预期。Shared维持原已确认范围，本轮未动态复验。

## 无界十一格行高与独立成员宽度静态交付

2026-11-16用户再次反馈上下两窗间距未严格一格，要求一行最大正文高度11个可见格，以5格正文＋1格缝＋5格正文均分；另报告缩放A宽度同时使B变窄。静态定位底栏外沿把中心偏移加了整个高度、容量重复扣正文之外占用，列级宽度使真实提交对整列申请同宽。未自行启动/复现；前次仅名义一格且必要包络例外的实现不代表已满足此次严格要求。依据[轨道设计§17](../design/MULTI-TRACK-WORKSPACE.md#17-十一格正文行高严格一格竖缝与成员独立宽度)和[Plan§33](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#33-十一格正文高度严格一格竖缝与成员宽度独立)完成修订。

正文容量22基础格/11可见格，仅扣内部每条严格一格竖缝，外置控制另占轨道保留的一格；普通双窗10＋2＋10基础格，对应可见5/1/5。标题栏真实位置/样式保持，包络外沿按中心偏移＋半高计算。ShellSlot独占每窗宽度/锁定，列只持有结构并由真实成员派生最大横向包络；完整/连续布局、缩放范围/目标/命令、合并/拆列/跨行及记忆恢复共用独立宽度，删除共享宽度交集与列级副本。Debug schema2宽度字段移到members；原逐窗应用/固定轴/锁定及版本/捕获/模态/真实首帧限制保持，无新增准入。修正真实标题占用也用于原自由/聚焦事实包络，实际控件姿态不变。

Debug assemble、app/窗口规格源码及模块边界通过（319项任务）；相关规格覆盖精确5/1/5、标题实际位于缝内、上下成员分别改宽且邻窗尺寸/位姿不变、取消/单窗唯一resize、不同约束宽度的合并/恢复/拆列及连续/完整布局一致，仅编译未执行。差异、244项TODO及10份文档相对链接静态通过，最终APK经项目脚本保留数据--no-launch安装成功，沿用本地testing与原环境/场景清单。未启动/重启应用或Guest、运行主机/设备测试、注入输入、截图、卸载/清数据、Release或提交/push；严格间距、11格上限、独立改宽/取消及合并/拆分/跨行/记忆的实际体验交用户复验，不提升运行Gate。

## 无界合并列外侧持续拆分静态交付

2026-11-16用户报告A/B合并在中央后，拖任意成员向左到最外仍不能拆开。静态发现splitGap把行左右外沿也设为中心±8cm的有限窄带，越过外沿16cm或快速单包跳过窄带会撤销候选；本轮未自行启动或复现，不能把代码推断写成已验证的设备根因。依据[轨道设计§18](../design/MULTI-TRACK-WORKSPACE.md#18-合并成员向行外侧拖出时持续接收拆列)将最左/最右可见列外沿之外改为持续接收Split，保留原回入迟滞、内部窄缝、行/有限坐标/纵向及单成员限制。原Split/GHOST/Apply负责拆分，窗口独立宽度、双方高度恢复和真实首帧检查保持，未新增准入。

Debug assemble、app/窗口规格源码和模块边界通过（319项任务）；规格覆盖上下成员/左右镜像、从无候选单包跳过旧窄带、继续拖远/保持/回入，以及原轨道反算→落点→预览/GHOST→取消/Apply的同源路径，仅编译未执行。差异、244项TODO和9份文档相对链接静态通过，最终APK经项目入口保留数据--no-launch安装成功，沿用本地testing与原环境/场景清单。未启动/重启应用或Guest、运行主机/设备测试、注入输入、截图、卸载/清数据、Release或提交/push。待用户复验中央组合向左右/快慢拖出持续有虚线框、松手拆列和高度/宽度、回入/取消及原跨行/重排；运行体验和既有Gate保持待验证，详见[Plan§34](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#34-合并成员拖过左右外沿后保持拆分候选)。

## Full键盘入口与输入法设置收口静态交付

2026-11-16用户反馈进入Full后设置仍未同步自有键盘：要求键盘仅显示/关闭虚拟键盘入口，输入法仅内置/英文，关闭入口后无键盘图标。本轮未执行运行复现，用户反馈是操作证据，不补写设备通过。

Full设置页按usesImmersiveInput显示两个键盘按钮，移除系统全功能键盘选项；输入法仅列Fcitx5拼音/英文，不再显示PICO按钮或系统全功能限制提示。新私有偏好shell.keyboardEntryVisible沿原SettingsRepository键盘单飞、串行持久化与提交后发布；旧偏好缺少字段时只继承原linux.keyboardMode.showsShortcut，新值显式保存后独立于Shared。不会修改Shared模式/输入法或请求系统IME能力，既有Shared检查保持。普通/全功能布局继续由键盘内部开关及原布局记忆负责。

Application Provider在Full按新偏好统一派生STANDARD/HIDDEN，进入Full期间亦使用该状态。Linux光标入口的ModelImeEndpoint及Host光标入口的ModelEditorContent原本都消费同一scene.keyboardMode.showsShortcut；隐藏时两者撤除，configureIme沿现有隐藏语义收起已展开键盘，Fcitx候选及物理输入路由保留。没有另建入口状态或改键盘模型。

Debug、app规格源码编译及模块边界成功（317任务）；两项新增规格仅编译未运行，覆盖独立保存/重开/未知字段保留/不调用系统能力检查，以及旧值继承/显式值优先。样式核对为0错误、23项collectAsState生命周期建议警告；本轮没有扩展修改其它设置页。244项TODO及差异静态检查通过。成功Debug APK快照经项目脚本保留数据--no-launch安装退出码0，未启动应用/Guest、执行JVM或设备测试、注入输入、截图、Release、提交或push。

待用户手测：Full设置的两个键盘和两个输入法选项；关闭入口后Linux及内置文件管理器/播放器编辑框均无键盘图标，重新显示后按真实编辑规则恢复；Fcitx5/英文仍可物理输入；退出/重进及应用重启后入口选择保持，Shared原三模式及输入法选择保持；内部PC布局记忆不受入口开关影响。

## 无界拆列保留原列阅读锚点静态交付

2026-11-16用户报告中央上下组合向左拆出后，被拖成员反而居中，要求其留在左、余窗保持中央。静态定位原同列成员重复弧距在拆分后映射成两个坐标：同序时列表换算可选末成员，顺序改变时保持旧弧距又可选中新列。未自行启动/复现；按[轨道设计§19](../design/MULTI-TRACK-WORKSPACE.md#19-拆出侧窗时阅读位置跟随原列)及[Plan§35](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#35-拆列时原列保留中央阅读位置)修订共同布局。

remapFocus使用原几何对应拓扑及目标稳定workspace/column归属，在原列仍有可读余窗时优先换算其阅读锚点，覆盖上下成员/左右方向及不同顺序；中央余窗保持中央，被拖新列留在对应侧，侧列拆分仍保持其它阅读列。原整列消失并入、行内交换和真实移出行保持原分支；预览与Apply共同求解，不额外发松手导航。原窗口独立宽度/拆后高度、版本/模态/捕获/容量和真实首帧条件保持，无新增准入。

Debug assemble、app/窗口规格源码及模块边界通过（319项任务）；补充轨道反算→Split→GHOST→Apply中余窗x=0及被拖窗在左右侧断言，侧列拆分保持原中央其它列/几何复用与重建、整列并入不套拆列锚点的规格，仅编译未执行。差异、244项TODO及9份文档相对链接静态通过，最终APK经项目入口保留数据--no-launch安装成功，沿用本地testing和原环境/场景清单。未启动/重启应用或Guest、运行主机/设备测试、注入输入、截图、卸载/清数据、Release或提交/push。待用户复验上下成员分别向左右拆列的中心/侧边位置、取消及预览与松手一致、侧列拆分不抢中心、原宽高保持，运行及既有Gate不提升。

## Full键盘距离上限与公共置顶静态交付

2026-11-16用户认为键盘允许距离过远容易遮挡窗口，要求以普通默认打开距离前0.5米作为试用上限，并赋予与自由置顶窗口相同的属性：自身及其它应用互不羽化，普通窗口明显更靠近才允许遮住。本轮只有用户反馈和源码证据，未执行运行复现。

普通新窗ModelWindowPlacement.DISTANCE_M为1.75米，ModelKeyboard.MAX_DISTANCE改为引用该值减0.5米，即1.25米，替代7米；原ModelSpatialDrag统一在手部/鼠标、深度推拉、滚轮及释放惯性使用此上限，普通窗0.45～15米不改。键盘0.3米近端、首次0.9米、基础比例0.56、距离补偿、会话位姿记忆与超视角等距召回保留；上限约束原拖动路径，不引入跟头自动拉回。距离上限是用户本轮明确指定的边界调整，未新增其它准入或改已有输入检查。

键盘整组角色标记pinned=true，Scene构造ModelWindowStack.Window时消费该标记；主体/横柄沿原family注册后调用公共occlusion.setPinned，立即清理该组及关联旧遮罩/过渡，并由注册表统一排除羽化发送/接收和整窗半透明。注册退役沿旧lease清理，重开重新登记pin；原绘制叶、实际碰撞、遮挡身份及正文输入目标保持，键盘界面不增置顶按钮。

复用自由窗口的排序及命中，不创建键盘专用最前层：普通窗同时近至少0.8米且距离不超过键盘60%时进入越层例外，差不足0.55米或超过70%退出；其它置顶按明确聚焦顺序，320ms视觉交换及50%命中交接、已有容器临时前景组均保持。实现依据见[公共置顶规则](full-stage-window-stacking.md)。

Debug打包、模块边界和相关规格源码编译成功（317任务），244项TODO及差异静态检查通过；本轮未改Compose键面，无新增运行测试。成功Debug APK快照已通过项目脚本保留数据--no-launch安装退出码0，未启动应用/Guest、运行JVM/设备测试、注入输入、截图或安排Release，无提交/push。静态接入和安装不证明头显遮挡/命中体验已通过。

待用户手测：手部/鼠标将键盘推远、滚轮推拉及松手惯性均止于约1.25米；首次距离与等比大小/拖动手感；键盘覆盖普通窗时双方不羽化，正常覆盖处仍能点键；普通窗明显更近时沿原例外遮住并命中；与其它置顶窗的聚焦顺序、关闭重开及普通/全功能切换后仍置顶；Full入口开关和业务编辑焦点保持。

## 无界无布局差异拖动松手回位静态交付

2026-11-17用户反馈A中央/B右侧时A拖到B靠左侧，松手停在释放处，期望列序不变且A回中央。静态定位Step候选目标确实不变，但affectedPlanWindows仅比较计划目标，未将已由DIRECT改变实际位姿的A纳入publish集合；本轮未自行启动/复现。依据[轨道设计§20](../design/MULTI-TRACK-WORKSPACE.md#20-布局不变的拖动松手仍归还窗口位置)及[Plan§36](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#36-原阅读列侧边拖动松手返回目标位置)，Scene将直接操控成员的瞬时呈现影响传入控制器，只并入同一候选affected，不改几何失效、真实尺寸或目标；原Apply/coordinator检查及DIRECT释放后的publish/scheduler完成回位，无独立补偿动画或候选重算，未变化邻窗不重播。原版本/捕获/模态/真实尺寸首帧条件保持，无新增准入。

Debug assemble、app/窗口规格源码及模块边界通过（319项任务），规格覆盖左右邻窗镜像、逻辑不变与直接呈现影响、原coordinator→真实scheduler租约交接、A回位/B不动/无行标量及无resize，只编译未执行。差异、244项TODO与9份文档相对链接静态通过；最终APK经项目入口保留数据--no-launch安装成功，沿用本地testing与既有环境/场景清单。未启动/重启应用或Guest、运行主机/设备测试、注入输入、截图、卸载/清数据、Release或提交/push。用户手测A松手回中央、B位置不变及左右镜像/重复/取消，原旋转/合并/拆分保持待复验，不提升运行Gate。

## Full虚拟键盘用户验收与物理键盘输入反馈

2026-11-17用户明确确认“当前沉浸模式下虚拟键盘的相关行为已经通过验收”。本次据此记录Full虚拟键盘用户验收，不扩展为Agent运行测试、Shared/Release/GPU Gate或全部异常矩阵。用户随后报告物理键盘在Linux应用无法正常输入：第一次字母出现内置候选，之后只保持单字母且不再更新；并要求虚拟键盘展开后实际转用物理键盘时自动收起。物理路径目前属于新故障，不能随虚拟验收标已解决。

静态核对差异：自有软键直接调用scene.key，而主Window物理事件在该调用前受activity.currentFocus.onCheckIsTextEditor判定阻断；实际编辑归属已经由scene.focused/HostTextInput.session维护，这份Android原生焦点不能代表Linux业务编辑目标。原有ModelRasterScope也没有附件根的统一键盘预览；键盘/候选附件获取原生焦点后事件存在不同入口。以上是源码确认的断点，尚无真机事件链证明它们是本次首字冻结的唯一原因。

本轮把主Window与既有栅格附件根接到同一场景路由；实际Host会话通过原previewKey负责一次投递，原生编辑器raw回投期间直接交编辑器，不重复经过场景/Fcitx。真实Guest业务窗口按原有效性、模态和按键配对规则直接送原sink，不再受全局Android编辑器标志阻断。桌面/翻译快捷键、Back/系统按钮、旧焦点和Activity生命周期检查保留，原生平台回退在同一事件最多调用一次。未改Fcitx引擎、候选线程或Guest协议，不用重置候选掩盖断流。

物理来源沿原Host/Guest规则统一：ACTION_DOWN、真实非虚拟设备、SOURCE_KEYBOARD、非SOFT_KEYBOARD且非Back/系统键。Host真实编辑端点先标记physicalTyping再通知键盘收起；Guest先记当前物理代际、随后在真实已解析按键投递前收起。仅关闭键盘显示/运动/未发修饰键，不blur业务编辑器、不结束Fcitx组合，不改布局/位姿/入口偏好；仅连接、释放、系统按钮及自发虚拟按键不收起。原入口持续抑制到新的实际放置光标/编辑代际，候选刷新不恢复。

依据：工程BOM6.1.9不变，公开[AttachmentPanelBuilder 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)核对既有附件模型；中文llms.txt本轮不可读，未扩展语料或升级SDK。Android官方[Compose按键预览及消费](https://developer.android.com/develop/ui/compose/touch-input/keyboard-input/commands)和[KeyEvent](https://developer.android.com/reference/android/view/KeyEvent)用于现有输入根拦截和设备/软键语义。增加的Box仅作为已有附件内容的按键祖先，传递原最小约束，不新增focusTarget、编辑器、Surface或窗口。

最终Debug打包、规格源码编译及模块边界通过（317任务），三项物理来源规格只编译未执行，覆盖真实字母/修饰键、虚拟/软键排除、释放/系统按钮不接管；样式静态0错误/0警告，244项TODO与差异检查通过。中间一次构建遇到另一会话HandGestureProfiles临时类型不匹配，等待接口收敛后已重新构建通过，未修改其实现。成功APK快照经项目脚本保留数据--no-launch安装退出码0；未启动应用/Guest、注入输入、运行JVM或设备测试、截图/录制或Release，本轮无提交/push。

待用户手测：Full Linux浏览器等编辑区连续输入多字母拼音、候选持续更新、空格选词/退格/回车，以及英文连续输入；虚拟键盘展开后首次有效物理按下即收起、候选和当前编辑继续，原生编辑器同样接管；连接设备/释放/音量和虚拟键自身按击不误收起；物理输入期间入口不随候选刷新重现，真实重放光标后恢复；Shift/Ctrl组合、焦点在候选或键盘附件后的连续输入、返回及既有快捷键。首字候选冻结的最终根因与实际修复效果仍待原故障操作复验，未标已解决。

## Full窗口透明四边拖动热区退役

2026-11-17用户确认原网格圈装饰虽已删除，空白四边仍可抓取移动，明确要求删除整圈透明交互，仅保留标题栏和四角。静态确认上一轮仍创建MOVE_TOP/BOTTOM/LEFT/RIGHT的四个无视觉Part，经FREE_FRAME登记真实碰撞、发现候选及近手距离，故视觉删除不等于交互退役。本轮按[产品§9](../design/SPATIAL-DESKTOP.md#chrome)、[架构§8](../design/SPATIAL-SHELL.md#components)和[外框Plan](../progress/FULL-SPACE-WINDOW-FRAME-PLAN.md)移除上述四边控制和全部消费者，不以关闭显示或返回隐藏状态代替删除。

ModelControl只保留CONTENT、DRAG及四个resize角；ShellFrameMetrics不再携带edges，ShellWindowFrame仅为底栏/角创建实体并注册原命中/捕获，近手距离只计算角和底栏。FREE_FRAME及其专用曝光分支、Debug四边查询、旧规格一起退役；固定窗口只保留底栏，不为旧边带保留侧向包络。四角尺寸/外移/形状和标题位置/收起细柄及永久DRAG身份保持，正文自己的点击/滚动和无界缩放辅助网格保持。除删除四边控制的专用分支外，既有就绪、模态、捕获、固定尺寸、版本/代际和真实首帧检查保持，没有新增校验、SDK接口或依赖。

当前Debug assemble、window-host规格源码编译和模块边界通过（317任务），空白边缘无控制矩形/近手发现、只有DRAG可移动、固定窗仅底栏及四角/标题原几何规格只编译未运行。244项TODO及差异静态检查通过；固定本轮Debug APK并保留数据--no-launch仅安装成功，99670896字节、SHA-256 36349b2b46a1ee4e8c07a5f60e852b56372fbee21f82b95ea8bc6b2eb01c4928。APK的ModelControl实际枚举只含CONTENT、DRAG及四个resize，ShellComponentKind实际枚举已无FREE_FRAME；此为静态制品证据，不代表真实鼠标/手部命中已验证。未启动/重启应用或Guest、操作窗口、注入、截图或运行测试，无Release、提交或push。待用户确认空白边缘不能抓取或挡住后方控件，标题/细柄移动和四角缩放保持，运行Gate不提升。

## 四模式横向入口与无限多轨名称静态交付

2026-11-17按用户要求，现有管理模式页改为一行四个等宽按钮，顺序为自由窗口、自由穹幕、聚焦窗口、无限多轨。原无界多窗显示名称在中英文模式、选择/区域菜单与设置说明统一调整；自由穹幕与聚焦窗口点击只显示开发中，不发模式命令、不改变窗口归属。未新增布局策略、容器、SDK API、依赖或防御性校验，保留原FOCUS内部实现及记忆。设计与执行见[产品§3.1](../design/SPATIAL-DESKTOP.md#31-全局空间桌面入口)和[Plan§37](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#37-四模式横向入口与无限多轨命名)。

实际完成：样式检查0错误/0警告、资源XML/模式键一致、244项TODO及差异静态通过；Debug assemble、window-host/app规格源码编译及模块边界通过（319任务），最终Debug保留数据--no-launch仅安装成功。未执行规格、启动应用、Guest、窗口操作或设备测试。待用户手动核对四按钮同排、第二项自由穹幕、两个占位不改变已选实际模式/成员，以及无限多轨完整选择、零选空容器和回自由流程；运行未验证，不提升历史Gate，无Release、提交或push。


## Full物理键盘复验失败后的焦点与候选刷新修订

2026-11-17用户确认上一版仍无法连续物理输入、候选卡住，并补充英文模式在鼠标切换光标后有时连续输入、有时卡住。该事实说明故障不局限于Fcitx；上一轮统一主Window/附件按键路由没有消除原故障，不能标已解决。按[设计§3.1](../design/SPATIAL-KEYBOARD.md#31-物理键盘接管)与[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#物理键盘再次失败后的原生焦点与候选刷新修订)继续修订。

源码确认两个缺口：Guest点击原只更新场景/Wayland逻辑焦点，没有建立明确的Android物理键接收View；候选Compose内容变化也没有请求它自己的独立HardwareRenderer提交新帧。英文偶发失效不能由候选刷新单独解释，以上仍是静态定位，尚无逐键真机链路证明是唯一根因。同窗附属Host编辑结束返回Guest时，逻辑WindowId未变，原激活早退也可能漏恢复Guest编辑元数据。

现Stage主内容持有唯一透明、非编辑的原生按键View，仅在Guest拥有业务输入时可聚焦；真实Guest点击清理旧Host编辑并接回原生焦点，Host编辑交互释放该View，退出Stage解除引用。View不创建InputConnection、不请求系统IME、不新建Window/Surface，按Android官方[View按键与Pre-IME接口](https://developer.android.com/reference/android/view/View)接入既有场景路由，Back/系统键保留平台处理。按键最终仍经单一sink/Fcitx/Wayland路径，不新增Linux会话或输入协议。

同窗Host→Guest交接恢复合成器缓存的真实编辑元数据，重复同窗同敏感类别的编辑配置不再清组合；真实disable、新编辑代际及原敏感输入限制保持。候选实际所在栅格内按完整候选状态、光标、缩放和入口代际请求自身GPU帧，包含等长正文变化；Shared不新增该栅格请求。物理输入收起虚拟键盘的上轮行为保持。没有新增拒绝正常操作的校验，原模态、身份、生命周期和响应有效性检查保持。

新增DEBUG限频累计事件input_method_flow，记录原生焦点/端点回调、收到/未激活/排队/过期/回复/应用/提交请求/候选帧请求及重置、失败计数和标量状态；不含键码、输入正文、候选内容或设备身份。端点计数是回调次数，不是唯一物理键数量；帧计数仅代表请求，不证明真实GPU提交或头显可见，提交计数也不代表应用已接收。只读现存日志缺少本次逐键关联；查询时应用进程已退出，未启动重现、调用可启动进程的诊断入口或执行动态测试。

待用户手测：先用Full Linux浏览器英文连续输入，反复鼠标放置光标、切字段后继续输入，确认不再偶发卡住；再切内置拼音连续输入、退格、空格选词并确认候选随每次操作更新。展开虚拟键盘后转物理输入应只收起显示并保留编辑/组合，候选交互后可继续物理输入；同窗翻译等Host字段与Linux正文往返后也需继续输入。原故障操作通过前物理路径保持待验证，Full虚拟键盘既有用户验收不回退也不扩展。

最终Debug assemble、window-host规格源码编译和模块边界通过（317项任务）；重复编辑配置不清组合且既有候选选择保持有效的规格仅编译未执行。定向样式0错误/0警告，244项TODO及差异静态检查通过。首次最终构建遇到另一会话Canopy接口尚未接齐，等待后重试成功，未代改其桌面逻辑。成功APK快照经项目入口保留数据--no-launch仅安装退出码0；未启动应用/Guest、运行JVM或设备测试、注入输入、截图或执行Release，无提交/push，实际运行待用户复验。

## 自由穹幕球面网格与平面窗口静态交付

2026-11-17按用户要求新增自由穹幕调试版，用户明确选球面片：默认半径9米，固定场景阅读参考为球心，左右/上下同一函数；格线常驻，零成员也可进入。每个成员保存二维整数位置及m×n跨度，25点采样最小二乘拟合正交平面矩形，正文不弯曲。共用无限多轨原灰色/透明度/线宽与GPU Mesh呈现及普通窗口距离补偿，固定可展开管理栏位于网格下缘，保留添加及距离参数；轨道导航不进入穹幕操作面。正式范围见[设计](../design/FREE-CANOPY-WORKSPACE.md)与[实施Plan](../progress/FREE-CANOPY-WORKSPACE-PLAN.md)。

源码贯通完整/零选、同模式重选、增量添加、标题格位拖动、原生拖角真实尺寸提交后的自身占位更新、移出/关闭及退出。窗口ID、内容与原事务不重建；未变邻窗不自动旋转或改大小，退出释放穹幕网格。沿用既有尺寸/首帧、模态/捕获与版本协议，未新增SDK调用或依赖；未引入新的窗口数量准入门槛。数学及拓扑三项、控制器一项回归规格仅编译未执行。

实际完成：最终Debug assemble、window-host/app规格源码编译与模块边界通过（319任务）；样式0错误/0警告，114键双语XML/资源键、244项TODO、差异及新设计/Plan链接静态通过。最终Debug保留数据--no-launch仅安装成功；沿用本地testing与既有资源供给。未启动或重启应用/Guest、操作窗口、注入、截图或运行测试，无Release、提交或push。待用户手动从第二入口零选进入观察常驻灰色球面格线，再加入窗口检查平面矩形/偏侧偏上拟合、标题拖动/缩放、固定管理栏和增量添加/移出/退出；运行未验证，不提升既有Gate。


## Full入口出现导致物理断流的附件焦点隔离

2026-11-17用户提供新的开关对照：关闭虚拟键盘入口时英文物理输入正常，开启后每次入口图标出现即不能输入。该证据把排查收敛到入口附件显示与键盘焦点；按钮自身原已设置Compose canFocus=false，但ModelGuestCandidates经默认ModelPanel创建独立SDK附件，公共路径未设置原生窗口不可聚焦，故仅修按钮或主Activity接收View不足。此前一轮的原生接收端/候选刷新不作为本次原故障已解决证据，本次修改效果仍需用户手测。

按[键盘设计§3.1](../design/SPATIAL-KEYBOARD.md#31-物理键盘接管)、[Shell输入合同](../design/SPATIAL-SHELL.md#10-输入焦点与坐标合同)与[Plan](../progress/SPATIAL-KEYBOARD-PLAN.md#虚拟入口附件与业务键盘焦点隔离)增加ModelPanelPresentation/Entry的receivesKeyboardInput属性，默认false，与modal、指针捕获及显示前景分开。所有栅格附件经公共ModelRasterScope落实：标题/工具栏、键盘主体/拖条、入口/候选、区域控制与预览默认不接键盘；应用正文、附属翻译及业务对话框显式启用，Popup沿其显式focusable声明。非编辑附件不再额外建立Host编辑上下文；点击和虚拟键投递仍走原实际命中与原编辑会话，不让键盘按钮成为新的编辑器。

公共绑定只对其所属SDK附件根的WindowManager.LayoutParams设置或清除FLAG_NOT_FOCUSABLE，保留其余flag、SDK窗口类型、尺寸/布局、指针点击、模态阻挡、Surface和业务身份。附着及真实布局回调维持同一声明，只有bit变化才updateViewLayout；无每帧抢焦点、延时requestFocus、私有ViewAttachment接口或新窗口。卸载移除监听，退出动画中的旧附件不重新启用焦点，SDK复用宿主时由新模型重新应用自己的属性。WorkspaceAugment未指定focusable时Shared保留原true、Full模型默认false，显式值继续传递；Shared已验体验不据此重写。

依据：工程[Spatial BOM](../../SpatialStudio/gradle/libs.versions.toml)仍6.1.9，项目无匹配.pico-env.json，不冒用全局知识版本；官方中文llms.txt不可读，精确版本[AttachmentPanelBuilder](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)可读但无焦点构造参数，精确SDK符号亦无公开附件焦点setter。采用Android公共[FLAG_NOT_FOCUSABLE](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_FOCUSABLE)和[WindowManager.updateViewLayout](https://developer.android.com/reference/android/view/ViewManager#updateViewLayout(android.view.View,%20android.view.ViewGroup.LayoutParams))，键盘焦点与触摸禁止是不同标志；不通过反射取得PhoneWindow，也不修改Stage主窗口。既有原生附件2996焦点事实仍见[系统IME研究§15](full-space-system-ime.md#15-full键盘瞬现后的实际连接切换与支持边界)。

Debug打包、window-host既有规格源码编译及模块边界通过（317任务，16执行），未执行规格；定向样式0错误/0警告、244项TODO及差异静态通过。固定成功APK快照经项目入口保留数据--no-launch仅安装退出码0；未启动应用/Guest、注入输入、读取本次运行现场、截图或执行设备/JVM测试，无Release、提交或push。只调整用户明确要求的附件键盘能力范围，其他已有输入有效性/生命周期/模态校验保持。

待用户手测：Full英文保持入口开启，点击Linux输入框让图标出现后直接连续物理输入，多次改光标/切字段仍可输入；内置拼音在入口出现后连续组合、退格、选词并继续输入；点图标展开虚拟键盘、鼠标/手部点键及拖动仍可用，再转物理输入正常收起；翻译与内置文件字段可获得编辑焦点，候选或工具栏显示/点击不夺走该焦点。以原入口开关对照通过为本次核心验收，静态和安装不等于故障已解决。

## 自由穹幕曲面边框与调试窗口静态交付

2026-11-17用户反馈管理栏过低、拖缩缺少m×n模拟区域，并要求临时快捷生成常规大小窗口免应用启动。已按[设计§5](../design/FREE-CANOPY-WORKSPACE.md#5-曲面占位边框与临时调试窗口)及[实施Plan修订](../progress/FREE-CANOPY-WORKSPACE-PLAN.md#管理栏与曲面编辑反馈修订)，恢复与无限多轨相同的管理栏位置；移动和缩放从起拖开始显示曲面四边占位，无填充，最终正文仍拟合为平面。CANOPY角落接入共同SpanEdit、固定对角、灰色草稿、候选及真实首帧交接，删除并行连续原生resize路径；仅临时反馈置于正文前，不修改窗口置顶。

Debug菜单新增添加调试窗口，创建默认14×10格的真实Host内容及稳定窗口ID，经原Host/桌面事务自动加入空闲位置，无m/n输入框、不启动Guest。新增来源覆盖显示名/窗口列表、冷恢复及原关闭链路；待加入状态由Scene单队列持有，模式离开/场景退役清理，不把Mesh冒充可拖缩应用窗。没有新增SDK接口/依赖，原真实尺寸/首帧、模态/捕获和版本保护保留，没有新增窗口数量或数据准入门槛。

实际完成：最终Debug打包、window-host/app规格源码编译及模块边界通过（319任务）；样式0错误/0警告，117键双语资源XML/键一致、差异与244项TODO静态通过；新增曲面四边无填充、四角固定对角及管理栏同锚点规格只编译未运行。已保留数据--no-launch仅安装，未启动/重启应用、Guest、打开窗口、注入、截图或执行测试，无Release、提交或push。待用户手动核对同位置管理栏、连续快捷添加、移动/缩放起拖即有曲面边框、固定对角/预览与松手一致、正文保持平面，以及取消/移出/最小化/关闭；运行未验证，不提升历史Gate。


## Shared自有平面键盘试用静态交付

后续用户明确否定本节所述Augment依附应用路线，要求独立、唯一的键盘窗口及当前光标输入目标；该附件实现已删除，不是当前有效设计。后续实现与验证状态见[独立窗口交付](#shared独立键盘窗口与唯一编辑目标静态交付)，本节构建/安装仅保留历史事实，不构成用户验收。

2026-11-17用户要求分析并尝试把Full自有键盘用于Shared，仅去除底部拖动条；进一步明确选择新增“内置键盘”选项并保留现有PICO路径。根据[键盘设计§3.2](../design/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)与[Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md)实施，不能把上文Full或Shared旧键盘的验收扩展到这项新能力。

可行性依据：工程BOM6.1.9不变，精确版本公开[Augment](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)支持WindowContainer周边附件、内容自适应、关闭材质及focusable参数；本工程Shared候选/窗口工具附件已有实际使用和历史用户确认。Full的Stage根Entity及拖动运动不能直接当作Shared根场景使用，但键盘自身是平面Compose键面，能够复用到上述原生附件，无需新Stage、Volumetric容器或固件私有模型接口。中文llms.txt本轮仍不可读、项目未配置匹配的.pico-env.json，未使用全局知识版本代替精确资料；SDK签名/编译与历史附件点击不等于本键面已通过Shared真机交互。

本次提取SpatialKeyboardInput作为Full/Shared共用的布局偏好、Caps/Scroll、修饰键预选、字符/虚拟按键生成和音效所有者；原键面/完整PC布局只改接收状态类型，配色、键尺寸、行错列、圆角、按压反馈与原始四段音效不重做。Full空间根/宽高换算、距离补偿、置顶、拖动/惯性、召回和横柄留在原ModelKeyboard；Shared用同一键面、原16dp角与下方64dp间隔的非聚焦Augment，不创建横柄或新的编辑会话。音效随所属键盘实例释放，不为旧PICO模式额外创建自有键面。

Shared新增持久模式builtin及中英文设置文案，旧standard/hidden/full不改协议；内置模式沿现有输入法联动仅Fcitx5/英文可选，默认系统→内置、已有英文保持，不走PICO PC静默前提检查，旧系统FULL检查完整保留。新增设置规格覆盖无PICO PC能力仍可选择自有模式、原子保存/重读及英文保留，仅编译未执行。Shared来源窗口各自持有键盘显示；Linux光标和工具栏入口复用已有焦点/代际与Activity分发，Host按真实编辑会话及InputConnection回输，并保留光标候选。两类均实际物理输入后收起显示，候选不恢复入口；失焦/模式变化撤除显示，关闭不blur业务编辑。没有全局按键注入、输入正文日志或额外Guest会话，未删除已有校验；新增模式的引擎约束来自本次确认设计。

Debug assemble、window-host及app规格源码编译、模块边界通过（319任务）；规格未运行。定向样式0错误/21警告，警告均为设置页既有collectAsState生命周期建议，本次未扩展改写；新增资源中英文一致、244项TODO及差异静态通过。本轮按默认静态/Debug/保留数据仅安装交付，未启动应用/Guest、切换设备空间模式、运行JVM/设备测试、注入输入、截图或Release，也未保存设备上的键盘选择；不能标记Shared显示/点击/回输成功，仍待用户头显实测。

待用户手测：Shared选择内置键盘，Linux英文输入框出现光标入口→点击后只显示同一键面无横柄→连续点字母、退格、回车确认原字段变化；切Fcitx5连续拼音并确认候选刷新/点击选词及继续输入；原生文件管理器路径或重命名字段执行同样操作。切完整布局验证Ctrl/Shift预选组合、关闭再打开布局保持，点击键面不会结束组合或夺走源窗焦点；转物理输入应收起，重新放光标恢复入口。旧PICO路径及Full原横柄/拖动行为分别保持既有合同，不凭本轮编译重新宣称通过。


## Shared独立键盘窗口与唯一编辑目标静态交付

2026-11-17用户否定上一版键盘依附应用，明确要求独立窗口、同一时间最多一个，输入进入当前光标所在应用。上一版Augment并非用户要求，不能以“可显示”或构建成功证明设计正确。按[键盘设计§3.2](../design/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)、[Shell输入合同](../design/SPATIAL-SHELL.md#10-输入焦点与坐标合同)和[Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md)撤除应用附件实现。

现注册独立Planar SharedKeyboardActivity容器，无应用父子关系、无Stage及自有拖动横柄；普通/PC键面、色彩、按键反馈、原音效和右上关闭共用原实现。窗口按实际布局声明内容约束，切完整布局同时更新真实容器尺寸，不在初始小窗里裁剪完整键盘；采用标准Shared透明边框，系统窗口位置由Shared管理。键盘不登记为业务应用，不出现在应用/桌面成员集合；原PICO选项和Full原场景模型保持各自路径。

SpatialWindowHost注入唯一SharedKeyboardController，固定容器名与会话tag，打开/已打开/关闭中共用同一状态；重复打开不另建窗口，关闭未绑定的打开请求在实际绑定后关闭，关闭后立即再开只记请求，等待原生DecorView真实脱离再开下一代，不把onDestroy回调开始当成旧窗口已经消失。旧实例/旧代际回调不能退役新窗口；系统原生关闭不自动重开，配置重建不再请求第二个容器。系统隐藏后的显式恢复复用原tag和代际，展开状态随原生Start/Stop维护，不长期将隐藏窗口标为展开；生命周期日志只证明请求/绑定/脱离，不证明头显像素。

各应用删除自有键盘键面与展开状态，入口读取同一全局状态。全局只持有当前有效编辑端点，由真实放置光标/激活编辑器更新；独立键盘自己不注册编辑器，点击/hover/打开窗口不改目标。Linux沿原Activity/稳定窗口代际及Fcitx/Wayland路径回输，Host沿实际InputConnection会话回输。切另一应用或同窗Host/Guest只切端点，不跟随应用移动或重建键盘；旧端点退役采用引用租约，Guest释放收到替代owner，同WindowId转入Host时不会用迟到Guest失焦清掉新Host组合。无有效编辑目标时键盘保留但不向旧应用输入。

键盘Activity从创建时设置公开FLAG_NOT_FOCUSABLE而保留触摸，显示目标与输入目标分开；键盘内部交接期间保留当前业务编辑会话，其余实际源退役/模式/空间切换与旧有效性检查保持。物理输入只收起全局键盘，不释放当前组合；原生/应用内关闭清除未发送修饰预选，布局持久记忆继续共用，并监听同一偏好以同步Full/Shared的最后布局选择，不保存头手姿态或输入正文。没有系统全局按键注入或新Guest会话；新增身份/终态处理用于用户明确要求的唯一窗口与当前编辑目标，未放宽旧PICO PC协议校验、Linux显示版本或输入方法限制。

依据为工程BOM6.1.9及精确版本公开[WindowContainer](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)独立Activity/容器合同、现有Shared独立窗口同名同tag显式复用路径，以及Android公开[FLAG_NOT_FOCUSABLE](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_FOCUSABLE)。本轮中文llms.txt仍不可读，未改SDK或使用未匹配的全局知识选择器。公开签名和编译不替代PICO最终焦点/触摸行为，最终仍需头显复验。

最终Debug打包、window-host和app规格源码编译及模块边界通过（319任务），定向新窗口/入口/注册样式0错误/0警告，244项TODO和差异静态通过。七项新增规格只编译未执行，覆盖重复打开、隐藏复用、打开中关闭、关闭中再开与旧代际、系统关闭/重建、同窗替代owner及当前光标路由/旧租约退役；没有将模型规格编译称为真机单窗性通过。成功APK快照经项目入口保留数据--no-launch安装，未启动应用/Guest、打开或移动设备窗口、注入输入、截图或运行JVM/设备测试，无Release、提交或push。

待用户手测：Shared选择内置键盘，A应用输入框打开后应为独立窗口，移动A不带动键盘；保持键盘打开，点击B应用输入框，连续英文及Fcitx拼音/退格/选词进入B且键盘位置不变。A/B入口反复点击、关闭立刻再开及系统隐藏恢复仍最多一个；同一Linux窗口正文与附属原生编辑框往返后可继续输入，关闭当前源后不向旧源投递，新源光标可接管同一键盘。验证物理输入收起、重放光标恢复入口、布局记忆，以及Full原横柄/移动和旧PICO路径。实际独立显示、焦点保持、空间点击与回输仍待用户复验，不标已通过。

## Shared四类键盘设置与固定侧边入口静态交付

2026-11-17用户反馈独立键盘已接近要求，要求Shared键盘按顺序显示“PICO默认键盘”“PICO全功能键盘”“内置键盘”“物理键盘”，物理类别隐藏光标键盘入口，侧边槽始终打开内置键盘；输入法保持三类、改名“PICO输入法”，仅默认/物理类别可选。用户另确认：侧边手动打开时保持键盘选择，临时使用内置输入路径。该反馈不等于所有独立窗口异常边界通过。有效目标见[设计§3.3](../design/SPATIAL-KEYBOARD.md#33-shared设置分类与固定侧边入口)及[Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md#四类设置与固定侧边内置入口)。

已调整中英文资源和顺序，保持原standard/full/builtin/hidden存储值及已有输入法准入；PICO全功能/内置继续灰显PICO输入法，默认键盘原仅PICO约束保持。Linux、文件管理和播放器侧边槽统一控制全局独立内置窗口及实际激活状态，旧随偏好打开PICO的侧栏分支删除；光标入口仍按保存类别工作，物理类别不新增入口。Full设置与场景键盘不变。

独立窗口请求与临时语言属于同一状态流；组合根引擎、Provider和来源编辑器读取有效路径，设置继续显示保存偏好。侧边先收起系统键盘，PICO临时映射Fcitx5，原内置/英文沿用，PC传输临时退出系统连接以接应用键事件，关闭恢复原协议；不同引擎/协议沿已有组合退役规则，不伪造跨引擎预编辑连续。临时中英文不写回原偏好，内置类别自身语言仍保存。Linux端点按当前有效直通链路接受输入，不再仅以保存类别是否内置判断；Host沿实际编辑连接回输。物理类别原生文本框不自动请求软件键盘，保留PICO物理输入连接或Fcitx/英文直通，依据Android公开[KeyboardOptions](https://developer.android.com/reference/kotlin/androidx/compose/foundation/text/KeyboardOptions)及既有EditText显示开关；原身份、代际、协议及连接校验保持，未新增系统全局输入或第二会话。

最终Debug打包、两模块规格源码编译及模块边界成功（319任务），三项新增源码规格覆盖临时语言/传输、关闭恢复/下次清除临时语言、PICO启用矩阵，七项原单窗/路由规格保留，均只编译未执行。定向样式0错误，设置页已有21条collectAsState提示保留；244项TODO、资源XML及差异静态通过。固定成功APK快照经项目入口保留数据--no-launch安装成功，未启动应用或Guest、操作窗口、注入输入、截图或运行测试，无Release、提交或push。

待用户手测：核对四类名称/顺序及PICO灰显矩阵；物理类别点击和重新放置光标无键盘图标、物理输入及候选继续可用；四类侧边按钮均只打开同一个独立内置键盘，展开/收起激活正确，设置选择不变。默认/物理PICO下手动打开后连续拼音/英文和切应用回输正确，临时语言不改原保存值，收起后恢复原路径；PICO全功能光标入口仍打开PICO全功能键盘，侧边入口打开内置，两者不会并存。实际焦点/交互与恢复仍待用户验收。

## 内置键盘音量与Shared尺寸微调静态交付

2026-11-17用户反馈内置键盘按键音偏响、Shared显示偏大，Full当前大小正好。按[键盘设计](../design/SPATIAL-KEYBOARD.md)与[Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md#音量与shared尺寸微调)，原始PicoIME OGG不改，只将播放增益统一乘0.8（普通0.5→0.4，空格/退格1.0→0.8），Shared与Full共用较低音量，不修改系统音量。Shared键面单独等比缩至80%，普通与全功能都采用局部LocalDensity测量，文字、圆角、间距和实际点击区域同步缩小，默认容器及动态真实约束消费同一尺寸定义，12dp透明边沿保持；Full模型大小、距离补偿、拖拽及输入路由未改，未增加校验。

核对BOM6.1.9及精确版本官方[WindowContainer](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)尺寸接口，沿既有ContentSize和windowConstraints，不引入新PICO API；中文llms.txt仍不可访问且无匹配的本地知识选择器，不依赖全局知识或升级SDK。最终Debug打包与模块边界315任务成功，定向样式0错误/0警告，244项TODO及差异静态通过。成功APK快照保留数据--no-launch安装成功，无启动、设备交互、截图、运行测试、Release或提交。待用户手测音量、Shared两种布局大小及边缘键点击/布局切换，并确认Full大小与拖动体验保持；编译安装不代表头显大小或听感已验收。

## 自由穹幕浅弯等边网格与移动保尺寸静态交付

2026-11-17用户确认以竖直圆柱等距点阵为基础，保持横排圆弧，通过总纵弯约10°的浅圆弧平移形成大范围曲面，容许16格与中央差异不超过1/16；要求网格常显，窗口移动只改坐标和旋转，不能改大小。按[正式设计§4/6](../design/FREE-CANOPY-WORKSPACE.md#4-浅弯圆柱网格与拟合规则)实施：点函数与反解替换原球面经纬生成，弦长标点使横纵相邻边均等长，区域改用25点三维协方差拟合平面；曲面边框、固定控制、Debug快捷窗和唯一尺寸事务保持。移动及未编辑轴保留实际像素，包含自然尺寸不是整格的情况，参考尺度不按成员实际距离变化。没有新增SDK API、依赖或误差准入检查，原约束/捕获/版本/真实首帧保持。

独立数学复核使用当前9米公共距离补偿及整格外包范围：50列/93格高、横向123.94°、角落上72.21°/下48.72°、总纵弯10.195°；2730个完整16×16整数落点横纵边长不变，对角线最大相对差约3.85%，连续保守界5.81%，低于6.25%。这里只是数学几何计算，不能替代头显观感、窗口实际像素或运行证据。

最终Debug assemble、window-host/app规格源码编译及checkModuleBoundaries通过（319任务）；源码放置0违规/0提示、244项TODO及差异静态通过。新增/修订等边、坐标反解、视场、小纵弯、16格/对角线、平面性及移动无resize/尺度不变规格，仅编译未执行。Debug经仓库脚本保留数据--no-launch仅安装成功，未启动/重启应用、Guest、操作窗口、注入、截图或执行产品测试；运行未验证，不提升历史Gate，无Release、提交或push。

待用户手测：零选进入即见大范围灰色网格；快捷添加的平面窗口在中央与上下/左右/四角移动时实际宽高和显示比例保持，只有位置/旋转变化；起拖即出现曲面占位边框，拖角仍能独立改变跨度，固定管理栏、取消、移出、关闭及切回自由窗口正常。

## 手势APK内置参考与联合校准静态交付

2026-11-17用户主动录制并授权内置当前右手四方向各4例，共16条v14完整视野输入；另显式合并schema4/10的两个右手无意图完整旧会话。沿[设计§17](../design/HAND-GESTURE-CONTROL.md#17-apk内置参考集与个人记录联合校准)/[Plan](../progress/HAND-GESTURE-REFERENCE-PLAN.md)实施，模型核心/SDK保持v14/6.1.9、校准v11/参考revision1。资源去原个人UUID、绝对运行时间/全局原点和机器信息，缺头部参照不补造、右手不镜像左手；私有个人文件/启用与8组清空保持，内置不写入用户档案。

按本会话已授权的离线回放/算法测试，最终Gradle生产类与APK资源验证当前个人16/16、内置16/16、正例错误0；两者来自同16次采集不称32次独立实验。参考+实际每手个人共同拟合，清空个人的主机路径仍参考16/16、个人0/0；没有为验证而清空设备。初始参数约束使旧运动无意图14→5事件，仍缺头部位置，不能代表新FOV/日常零误触。未纳入参考的历史108例在此更保守参数86匹配、错误0，对照录制前当前个人参数99匹配/错误1，真实泛化并未证明；旧专用参数108/108只是历史对照，没有恢复已清组。

136项相关JVM测试、Debug assemble/模块边界325任务通过，APK ZIP核实18个记录与22参数初始方案，约1.16MB压缩负载。原始坐标和最小化负例同样5事件，增量合并重复来源不增加案例。静态脚本/TODO/差异通过，使用项目install-linux.sh --configuration Debug --no-launch保留数据仅安装成功；应用供给沿当前Debug本地testing配置，本轮没有包事务/新增供给或Release操作。未启动应用/Guest/窗口或执行设备测试，未新增固件/设备性能结论，不提升Gate。

用户手动启动后检查：当前用户已录/匹配仍仅四方向各4；重算结束且动作/回收正常；以后逐项清空时仅相应个人计数减少，全部清空后仍可从内置参数识别；新增个人录制再次联合重算。左手实际录制、普通鼠标/拖窗及连续上下左右识别交用户测试，主动记录新完整视野负例后可用显式开发合并工具增量进入下版APK。日志只在主动录制，普通运行不自动保存/上传；本轮数据按用户明确授权长期保留为内置资源，其余临时主机产物留ignored tmp，未清理用户设备日志或存档。

## 自由穹幕竖向曲率调试滑条静态交付

2026-11-17用户反馈约10°纵弯看似垂直，要求自由调节竖向曲率。按[设计§7](../design/FREE-CANOPY-WORKSPACE.md#7-竖向曲率调试)在原Debug菜单增加0～6倍/0.01步长滑条，1倍保持原浅弯，0倍使用竖直圆柱精确极限。新增独立canopyVerticalCurvature及原设置读写字段，Configure实时预览、松手保存，基准网格范围保持，默认1倍之外的视域及区域贴合误差随曲率变化；常驻格线和占位框缓存键共同包含倍率，窗口真实像素与显示比例保持，只拟合位姿。无限多轨偏角、原应用约束/内容首帧/捕获和旧设置校验不变，没有新增误差拒绝或配置准入检查。

最终Debug assemble、window-host/app规格源码编译及checkModuleBoundaries通过（319任务），新增精确圆柱/多倍率等边反解、调参无resize及独立设置往返规格仅编译未执行。源码放置0违规/0提示，实际主题根下样式0错误/0警告、120键双语资源XML/键、244项TODO及差异静态通过。Debug保留数据--no-launch仅安装成功，未启动/重启应用、Guest、操作窗口、截图、注入或运行产品测试；待用户手测0/1/较大倍率观感、常显格线与占位框同步、窗口尺寸保持、保存恢复及取消，运行未验证，不提升历史Gate，无Release、提交或push。

## Shared键盘前景激活与源编辑保留静态交付

2026-11-17用户要求修复Shared独立键盘被应用羽化、点击键盘无法提升前景的问题。修改前依据为[遮挡调查](SHARED-KEYBOARD-OCCLUSION.md)：键盘NOT_FOCUSABLE与系统窗口焦点→WorldSpace focus/moveToFront链相冲突，指定固件静态机制与用户现象高度吻合，当前系统最终因果未由Agent运行复现。现按[有效键盘设计§3.2](../design/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)、[Shell输入合同](../design/SPATIAL-SHELL.md#10-输入焦点与坐标合同)及[实施Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md#独立键盘空间激活与源编辑焦点分离)实施。

SharedKeyboardActivity清除NOT_FOCUSABLE，采用普通原生可激活窗口，不声明文字编辑器；系统焦点不替换全局当前业务编辑端点。窗口显示与来源输入租约保持独立，租约覆盖OPENING/OPEN/CLOSING至真实Decor退役，旧代际和失败打开按原终态处理；没有每键restore源应用、内部渲染priority注入或永久置顶系统其它应用。

Linux来源失去原生窗口焦点时，仅当前独立键盘服务的directHardwareInput端点保留编辑代际，PC旧连接及原身份/代际校验保持。Host原生EditText沿既有preserveWindowFocus保留，Compose在来源子树内为当前真实端点提供逻辑WindowInfo焦点，保留字段编辑/光标并转发原窗口其它属性，不改Android/PICO实际焦点观测；源销毁、实际端点更换和旧租约释放仍沿原规则。依据AndroidX官方[TextFieldDecoratorModifier](https://github.com/androidx/androidx/blob/androidx-main/compose/foundation/foundation/src/commonMain/kotlin/androidx/compose/foundation/text/input/internal/TextFieldDecoratorModifier.kt)的LocalWindowInfo焦点消费及工程实际Compose1.10.4接口编译，未外推该主线源码的所有分支到当前依赖。

键盘Activity收到真实物理按键后沿同一当前端点回输；原物理接管回调在这一次同步分发结束后执行收起，避免处理首键中途先失去服务租约。关闭前捕获当前有效来源；仅当键盘真实持有原生焦点且仍在稳定Shared时，关闭请求完成后用既有同tag Shared路径恢复一次来源，原恢复有效性检查保持，不在按键过程中循环提升来源。Back键与迟到平台返回通过进程既有协调器去重，避免键盘关闭后误关来源。显式粘贴的Linux剪贴板同步要求来源或它当前服务的键盘原生窗口实际持有焦点，保留其它后台访问限制；没有监听剪贴板或记录正文。

最终Debug打包、窗口规格源码编译及模块边界成功（317任务），定向样式0错误/0警告、244项TODO与差异静态通过。新增一项关闭中保持来源租约直至真实退役、旧代际不能释放新租约及打开失败回收的规格，只编译未执行。固定成功APK快照保留数据--no-launch安装成功，未启动应用/Guest、打开或移动窗口、注入输入、截图、运行测试或执行Release；未提交或push。Shared先前缩小/音量参数与Full尺寸、距离补偿、运动及焦点附件策略保持。

待用户手测：把Shared内置键盘与当前应用重叠后点击键盘，确认系统前景/羽化关系可正常改变；连续虚拟英文和Fcitx拼音/候选/退格进入原输入框，原生文件字段及翻译字段不因键盘激活失去会话。键盘保持打开时切另一应用输入框再输入，仍只有一个独立窗口且目标正确；键盘持有焦点时开始物理输入，首键/修饰组合及随后连续输入正常，虚拟键盘收起且光标入口保持物理抑制。核对Ctrl+V、右上关闭、Back只收起键盘、关闭恢复不打断组合及四类设置临时路径；系统羽化效果与跨引擎关闭边界保持待复验，不因编译/安装标已解决。

## 自由穹幕竖向总弯折角100至1000度静态交付

2026-11-17用户明确选择整片曲面总弯折角100°～1000°、步长10°，已知超过360°会绕回重叠。按[设计§7](../design/FREE-CANOPY-WORKSPACE.md#7-竖向曲率调试)替换原0～6倍参数：独立canopyVerticalBendDegrees默认100°，旧倍率字段不再消费且历史键按未知字段保留；滑条和加减按钮均每次10°，总角除以固定行数确定角步长，再由共用格长反算纵向半径。格线/占位框/平面拟合/指针反解共用同一曲面，移动沿候选行、缩放沿该笔上一坐标展开多圈角度；真实像素宽高与参考尺度不变。未新增重叠/角度准入门槛，不改变原应用约束/首帧/捕获/设置校验。

最终Debug assemble、window-host/app规格源码编译和模块边界通过（319任务）；真实连续切线总角累计、多圈反解/等边、设置独立往返及调参保尺寸规格仅编译未执行。样式0错误/0警告、120键双语资源XML/键、244项TODO及差异静态通过，放置源码0违规，两项既有缓存/眼高参照启发提示已审阅。Debug保留数据--no-launch仅安装成功，未启动/重启应用、Guest、操作窗口、注入、截图或运行产品测试；待用户手测100°/每次10°/最大1000°实际观感、多圈移动/缩放、尺寸保持及保存恢复，不提升Gate，无Release、提交或push。

## Shared键盘布局扩展尺寸交接静态修订

2026-11-17用户报告Shared小键盘展开为全功能键盘时等待较长，首次点击先出现半边显示失败，随后才完整。该反馈属于待修问题，不能把此前编译/安装或前景修订视为布局切换已通过；未由Agent启动应用或复现时序。按[键盘设计§3.2](../design/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)及[Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md#普通与全功能布局的原生尺寸交接)处理。

静态核对工程BOM6.1.9与精确版本官方[ContentSize](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.resize/-container-resize-type/-content-size/index.html)、[WindowContainer](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)，并读取该版平台AAR的WindowContainerConstraintsScopeImpl公开字节码：windowConstraints提交窗口父数据并追加sizeIn，窗口边界异步更新，不能把Compose偏好切换当成原生窗口已扩宽。当前键面立即改宽且与注册器分别消费布局状态，具备先在旧窄窗口内测量/显示新键面的路径；未采集性能时间线，不把全部长卡顿归为这一机制或宣称已量化提速。

现由SharedKeyboardActivity同一内容根读取布局并生成尺寸，注册器只提供SDK约束修饰函数；目标尺寸通过原windowConstraints及真实requiredSize测量提交。尺寸交接期间仅保留透明目标尺寸内容节点，旧键面及点击区实际卸载，先让扩窗请求/硬件帧完成，再构建完整新键面，不在旧边界显示半幅键面。复用既有硬件帧提交等待，新键盘调用仅要求真实窗口足以容纳目标，兼容SDK给更大尺寸；原工具栏和翻译调用默认仍精确匹配，原连接/绘制端点检查与清理保持。没有固定等待时长、最大透明大画布、手动Window.setLayout、OnPreDraw取消绘制、额外原生窗口或改变Full布局/尺寸/运动。关闭/目标布局再次变化会取消旧帧等待并清理监听，首次打开已记忆的全功能布局也先完成同一交接；单键盘身份、位置、当前编辑租约、音量与80%Shared尺寸保持。

Debug打包、窗口规格源码编译与模块边界成功（317任务），定向样式0错误/0警告、244项TODO和差异静态通过，没有运行JVM/设备测试。实际首次展开速度、是否完全消除半幅、连续展开/收回及关闭重开后的输入需用户手测；硬件帧元数据和编译不代表PICO最终像素或性能通过，当前系统焦点/羽化也不随本项扩大验收。

本次成功APK固定快照经项目入口保留数据--no-launch安装成功，未启动应用/Guest、打开窗口、注入输入或截图；无Release、提交或push。待用户手测首次小→全、全→小→全、关闭重开保持全布局时的完整显示与响应，并确认目标应用连续输入及Shared前景操作保持。

## Shared全功能修饰键预选与组合投递静态修订

2026-11-17用户反馈Shared全功能键盘的命令/修饰键不能按要求保持预选，并在点击其它键时组成命令。原约定见[键盘设计§3.2](../design/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)及[Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md#shared修饰键预选与组合投递)。已询问普通字母能否输入及Linux/原生来源，交付时未取得补充；未由Agent复现或收集该次运行日志，不能把以下静态问题宣称已证明是全部运行原因。

静态发现SpatialKeyboardInput.modifier在第一次只改变本地意图时也要求enabled，而Shared的enabled包括当前编辑端点可投递；来源交接尚未就绪时，点击会直接返回、不记录预选。此外Shared控制器在第一次null→有效端点交接时也清除已有预选。现Shared预选只要求键盘实际展开；Ctrl/Shift/Alt/Win可同时保持预选，不发送目标按下事件；第二次点击同一修饰键需要有效投递，否则保留待选状态，准备好后再点只发送一次按下/释放。普通键仍沿已有有效目标规则生成组合并清空预选，未就绪不会吞掉原预选。Full默认仍用原enabled作为预选准入，不扩张到非编辑目标或改它的用户合同。

首次取得来源时保留先前本地预选，已有来源切换/退役仍按原规则清除；关闭、布局变化及原取消逻辑保持。Shared一次虚拟组合先捕获当前有效来源目标，再向同一目标派发完整事件列表，避免逐个事件改选新窗口或重查编辑可用状态使尾部释放被丢弃；来源自身原身份/代际及会话校验保持，不让无效目标接收事件。Full继续原逐事件场景路由；模型修饰状态仍为唯一所有者，未改键面、声音、大小、布局记忆或空间前景。

Debug打包、窗口规格源码编译及模块边界成功（317任务），244项TODO及差异静态通过；两项新增规格覆盖来源未就绪时多修饰预选不发送、再次点击未就绪保留及就绪后单次点击，既有组合顺序/右Shift/释放状态规格保持，均只编译未执行。没有Agent启动应用/Guest、设备输入或运行测试，无Release、提交或push。待用户手测Shift→A是否大写并清选，Ctrl→Shift→A是否两个修饰键依次保持选中、按A后只发一组命令并全部清选，单Shift再次点击是否完成一次点击，以及窗口切换和连续输入不残留修饰。普通字母原位输入与具体来源类型的补充仍用于后续定位，实际故障保持待复验。

成功APK固定快照已经项目入口保留数据--no-launch安装完成，未启动或执行测试；本轮两项新增规格只编译，不作为修饰键运行通过证据。

## 自由穹幕菜单命中与1至200度静态修订

2026-11-17用户报告菜单上方添加调试窗可点、下面参数间歇性不可点，并要求曲率总角1°～200°/10°调节。静态确定公共射线固定16米会截断远距离菜单下缘，而上缘仍可进入；现场当时距离和完整因果未运行确认。ModelHitPlanes现按实际交互面四角及厚度缓存owner坐标覆盖，entityOnRay按当前眼位继续原SDK最近命中；不扩大碰撞体、不改派目标或置顶菜单，原遮挡/捕获保持。总角默认100°，滑条和加减共用1、10、20……200档位，旧超范围值仅按用户指定范围归一该字段，其他设置校验保持；窗口实际宽高及显示比例不变。正式依据见[设计§8](../design/FREE-CANOPY-WORKSPACE.md#8-菜单可达性与1至200度调节)。

Debug assemble、window-host/app规格源码编译和模块边界通过（319任务）；新增远菜单/完整倾斜面及移动眼位覆盖、端点/双向档位与设置范围规格仅编译未执行。样式0错误/0警告、120键双语资源XML/键、244项TODO与差异静态通过；放置源码0违规，四项原裁剪/场景参照启发提示已审阅，不据此改有效旧逻辑。Debug保留数据--no-launch仅安装成功，未启动/重启应用、Guest、操作窗口、注入、截图或运行产品测试，无Release、提交或push。待用户复验默认及远距离下菜单下部连续点击/滑条、1°/200°端点与10°档位、保存恢复及窗口尺寸保持；未证明现场问题全部消除，不提升Gate。

## Shared Firefox Ctrl+A复验失败后的应用按键目标修订

2026-11-17用户复验上一版明确仍失败：Shared全功能Ctrl亮起后无法解除，Firefox中一次Ctrl+A也不成功，而Full同操作可用。上一版仅修饰预选与整组投递修订未解决原故障；本条替代其“来源补充尚未取得”的调查状态，不将旧Debug/安装当通过。原失败操作未由Agent重新执行。有效目标与顺序见[键盘设计§3.2](../design/SPATIAL-KEYBOARD.md#32-shared-space自有键盘试用)及[Plan](../progress/SHARED-SPATIAL-KEYBOARD-PLAN.md#firefox-ctrla复验失败后的应用键盘目标修订)。

静态对比Full ModelKeyboard→ImmersiveScene.key与Shared SpatialKeyboardInput→SharedKeyboardTargets→LinuxContainerActivity.dispatchKeyEvent，二者最终都走同一CompositorHost.onKey→内置过滤或nativeKey。Full按实际业务焦点窗口投递，不要求存在IME文本编辑；Shared却在窗口有效/直接输入传输之外继续要求LinuxImeView.inputActive，而且在记录当前应用目标时也先检查完整可投递性。应用没有启用该文本编辑协议时，即便它是合法的键盘焦点窗口，组合仍被Shared前置条件挡住；上一版canSend=false又保留Ctrl已选状态，造成再次点击不能取消。该静态差异与用户报告相符；未收集当前操作的运行状态，不将其外推为所有Firefox输入故障唯一原因。

现在Guest按键端点在真实应用原生激活及真实Guest左键点击时记录，允许先记录后等待传输就绪；实际投递继续要求当前有效来源、窗口/呈现代际仍有效、Activity未退役及directHardwareInput传输。只将文本输入启用条件从通用按键资格移至literalAvailable，表情/文本直接提交继续受原inputActive限制；Host编辑器原可用性约束保持，实际光标、候选和光标入口仍依真实文本元数据。没有按Firefox名称/标题特判，不创建Guest会话、不绕过Android/PICO权限或原PC协议/源身份检查。Shared应用命令通过原Activity按键转换及同一sink进入Guest，物理接管也覆盖当前独立键盘服务的合法应用端点，不再等文本编辑启用才收起。

已选Ctrl/Shift等再次点击始终移除本地预选；有效目标时附带一组单次按下/释放，无目标时只取消意图、不发送。第一点击仍只预选，普通键仍按有效目标生成组合并清空预选。Full默认canSend=true且预选仍受原enabled控制，原已工作语义与场景路由保持；没有改变键盘外观、音量、大小、布局/位置记忆或系统前景。

新增两项来源模型规格覆盖无文本编辑的合法应用可取得按键目标、literal仍不提交、来源失效后拒绝，以及命令回调捕获原目标、不随中途当前目标变化改送；同步修订无目标重复点击为取消预选的规格，原组合顺序和修饰释放规格保留。Debug打包、窗口规格源码及模块边界317任务成功，244项TODO及差异静态通过；规格只编译未执行，无Agent启动应用/Guest、注入输入、打开窗口或运行测试，无Release、提交或push。

待用户原位复验：Shared在Firefox页面及实际文本框分别点击Ctrl→A，应完成对应全选并清除预选；Ctrl第二次点击应熄灭且不残留按下，Ctrl→Shift→A和Shift→A保持组合顺序，重复命令后普通字母不带上次修饰。再确认页面未编辑时命令可用、切换应用后不投给旧来源、真实物理输入接管收起及Full原Ctrl+A保持。未复验前本故障继续待验证，不能将仅安装写成已解决。

本轮成功APK固定快照经项目入口保留数据--no-launch安装完成，未启动或执行动态验证；Firefox原位Ctrl+A仍待用户验收。

## 自由穹幕固定76乘32格边界静态交付

2026-11-17用户要求以当前最高/最低窗口边缘限制高度，左侧取最左外沿、右侧镜像，并去掉超界网格；补充默认纵向总角100°。已按授权通过原Debug只读状态入口取得7个穹幕成员的整数占位，最高19、最低−13、最左−38，现有最大右沿28，因此固定x∈[−38,38]、y∈[−13,19]，76×32格可覆盖全部当时成员；没有启动/关闭/移动窗口，诊断结果文件读取后精确清理，原始ID不进入Git。读数只证明当时拓扑，不证明修改后交互已验证。正式依据见[设计§9](../design/FREE-CANOPY-WORKSPACE.md#9-固定76乘32格边界)。

实现由ShellCanopyBounds提供唯一范围，常驻网格/占位框外缘线宽也在边界内，删除旧FOV范围推导；默认100°按32行分配，窗口始终平面且实际像素/参考尺度不变。移动候选夹边并沿受限坐标反解，连续草稿/缩放候选共同受固定对角剩余格数限制，原应用约束不放宽；添加/完整选择/记忆恢复有限寻位，过大或无空位拒绝加入并保留来源，菜单可见原失败文案，容器不自动扩展或随成员变化收缩。新边界导致近乎平行切向时，指针改用连续初值的带阻尼局部最小二乘，无指针拒绝新门槛。

最终Debug assemble、window-host/app规格源码编译及checkModuleBoundaries通过（319任务）；边缘保尺寸移动、固定对角限位、满额/过大及应用约束拒绝、裁剪格线与32行总角规格只编译未执行。样式0错误/0警告、120键双语资源XML/键、244项TODO与差异静态通过，放置源码0违规，四项整数包含/既有场景参照启发提示已审阅。Debug保留数据--no-launch仅安装成功；除上述授权只读布局外，未启动/重启应用、操控窗口、注入、截图或运行交互测试，无Release、提交或push。固定范围、默认100°、四边拖动/缩放、空态与满额添加，以及自由窗口不受限仍待用户手测，不提升历史Gate。

## 自由穹幕正交参考网格重布线交付

2026-11-17按用户最新要求以[设计§10](../design/FREE-CANOPY-WORKSPACE.md#10-正交参考网格与尺寸独立)替代等边平移及整数适配；初始76×32视域保留，采用旋转曲面等温网格与平滑纵向转角分配，默认总角100°及1°～200°调节保持。连续二维参考坐标、自然尺寸加入、像素精度拖角和移动/调参保大小共同接入原事务；公共网格/参考框/布局/反解复用同一缓存母线，Debug参考尺寸文案改浮点格式，原应用/首帧/捕获及边缘限制保持。

本轮只执行用户要求的独立数学计算：半格遍历5445个16×10区域，默认100°四角83.96°～96.04°、中央宽高差最大6.91%/7.84%，其他形状及200°限制见[计算报告](canopy-reference-grid.md)。这是独立数值分析，不是设备画面、交互、性能或窗口可用性证据；没有启动/重启应用、Guest、操作窗口、注入、截图或执行产品测试。Debug assemble、两模块规格源码编译与模块边界通过319任务，120键双语XML/格式一致，244项TODO及差异检查通过；放置源码0违规，三项启发提示已核对分别为初始坐标范围/旧缓存/眼高参照，样式0错误/0警告。已通过项目脚本以Debug、保留数据、--no-launch仅安装成功，运行/观感仍待用户手测，Release不在本轮范围，无提交或push。

## 自由穹幕参考中心与边缘方向吸附交付

2026-11-17用户反馈自由穹幕移动虽有参考框，但松手后缺少贴合、窗口看似始终竖直。静态核对确认旧布局已计算旋转、预览/提交也传递完整位姿，不能把反馈直接写成旧代码从未旋转；另有确定遗漏：Window元数据持续鼠标标题输入仅覆盖TILED，CANOPY离开局部标题命中后缺少同一路径。当前按[设计§11](../design/FREE-CANOPY-WORKSPACE.md#11-参考区域中心与边缘方向吸附)将CANOPY接入原鼠标持续位置流，保留样本时间去重、SDK捕获/Up/Cancel与原聚焦/自由路径；唯一regionPose改为参考参数中心定位、四角对边平均方向求横向朝向与俯仰，删除25点PCA/特征迭代及包络中心。已认可网格函数与材质、真实宽高/像素/模型尺度不改，没有新准入校验。

项目精确BOM6.1.9；当前PICO知识6.1的公开数学API确认轴角构造输入弧度、EulerAngles输入度，本轮复用原Quat轴角及rotateVector，未混用单位或引入新SDK接口。官方中文llms联网不可读，使用知识返回的对应公开API说明；项目实际Debug编译另行通过。新增区域中心、上下俯仰、侧边/斜角边缘轴、200°回勾方向与松手保留候选/自然像素的规格源码，仅编译未执行。Debug assemble、两模块规格源码编译与模块边界通过319任务，放置源码0违规/0提示，244项TODO及差异静态通过；已通过项目脚本以Debug、保留数据、--no-launch仅安装成功。未启动/重启应用、Guest、操作窗口、注入、截图或执行产品测试，实际贴合/输入/松手行为待用户手测，Release不在本轮范围，无提交或push。

## 自由穹幕参考框恢复整格吸附

2026-11-17用户指出参考窗口错误变成自由移动；根因是前次将“正文不强制适配网格”误扩展为“参考位置与跨度连续”。按[设计§12](../design/FREE-CANOPY-WORKSPACE.md#12-参考框始终吸附网格)恢复参考原点最近格点、跨度向上整格归整，共同覆盖加入/恢复/标题移动/原生尺寸更新与拖角候选，边界不产生小数落点；真实拖角像素通过原EditCanopyMember/布局/尺寸事务独立传递，不以取整跨度反算像素。原应用最小/最大与固定轴、当前容量/边缘、输入捕获、内容首帧、五点位姿和已认可网格保持，无新增拒绝条件。

Debug assemble、两模块规格源码编译与模块边界通过319任务，244项TODO和差异静态通过；放置源码0违规，一项包含启发提示由ShellCanopyBounds明确固定参考范围及布局实际尺寸共同提供合同，未为提示修改有效校验。现有规格补充临界半格、四边、旧小数参考恢复、整格框与非整格实际像素独立及原松手候选一致性，仅编译未执行。已通过项目脚本以Debug、保留数据、--no-launch仅安装成功；未启动/重启应用、Guest、操控窗口、注入、截图或执行产品测试，逐格参考/边缘/松手及正文大小仍待用户复验，Release不在本轮范围，无提交或push。

## Full Space首页与控制面板固定初始位置静态交付

2026-11-17用户报告首页/控制面板随进入Full瞬间头部朝向生成，要求固定为水平正视场景前方进入时的初始位置。静态确认两者共用ModelWindow.placeInFrontOfViewer，控制窗另可恢复旧变换；没有自行启动复现。按[产品§2.1](../design/SPATIAL-DESKTOP.md#21-full-space首页与控制面板的初始位置)及[Plan§38](../progress/IMMERSIVE-WINDOW-MANAGEMENT-PLAN.md#38-full-space首页与控制面板固定初始位置)，ModelWindow.placeInitially改为两面板消费同一environmentEyeHeight与固定场景轴：首页中心(0,h,−1.75)m、控制中心(−0.9,h,−1.75)m，朝向复用原生求解但参照固定正视方向；旧变换不恢复，像素密度及尺寸路径保持。初建和逐帧补放统一入口，主动呼回仍走当前用户，普通应用的默认头向/已有位置恢复保持。无新增校验或拒绝条件。

工程Spatial BOM6.1.9，未找到项目.pico-env.json，本轮未使用pico-cli、knowledge MCP、Editor或模拟器。中文llms与容器页联网读取失败，采用[官方6.1.9 TransformComponent](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-transform-component/index.html)确认父局部米制变换，沿现有identity场景owner和环境眼高；不改变Stage、场景自身坐标或首次真实追踪/真实纹理就绪条件。

Debug assemble和checkModuleBoundaries通过，315项任务（11执行、304复用）；放置源码0违规、四项启发提示，人工核对本次不涉及包络容纳或前景细节深度补偿，未为提示增加防御校验。APK为99877917字节，SHA-256为20af768ed066c9f38624036112dbfc4a7a08a4ad731ffeaec2460322c17146f5；通过项目install-linux入口以Debug、保留数据、--no-launch仅安装成功，沿用既有本地testing供给。未启动/重启应用或Guest、运行主机/设备测试、注入、截图、卸载、清数据，Release不在本轮范围；无提交/push，不提升Gate。

待用户手测：正视/左右转头/抬低头进入再回场景正前方，两面板位置和旋转相同；手动移动后退出重进恢复固定初始位置，入场后转头不带动面板；拖缩和明确呼回控制面板仍正常，同一Stage换景不重置。只完成源码/构建/部署，原反馈的运行效果待验证。

同日用户复验要求两面板更远且向两侧分开，初始位置已调为首页(0.35,h,−2.25)m、控制面板(−1.2,h,−2.25)m；相对上一版两者深度增加0.5m、首页右移0.35m、控制面板再左移0.3m。只改唯一初始偏移，眼高/物理尺寸及原生朝向求解保持，普通应用/主动呼回不变，无校验变更。Debug assemble与模块边界315项任务通过（9执行、306复用），244项TODO及差异静态通过；最终APK为99885861字节、SHA-256 b979ffafa65cf9321b674cda1fe8f4e37df7aee923444a75304f628d915703f1，已保留数据--no-launch仅安装成功。未启动应用或执行测试，当前试用位置的距离/间距/可读性待用户手动确认，Release不在范围，无提交或push。

## 左手16条v15识别适配静态交付

2026-11-17按用户左手难匹配反馈，只读取得LEFT四方向各4条、RIGHT现17与参数。左手enabled=false，原回放3/16；关闭开关只解释实时无事件，不解释算法分数。按[设计§18](../design/HAND-GESTURE-CONTROL.md#18-左手实录适配与参数作用域)/[Plan](../progress/LEFT-HAND-GESTURE-PLAN.md)实施v15/校准v12/schema15：左手范围、同笔经过中央、抬手主轴竞争与开放DOWN收指尾部，真实手别与独立参数，共用核心；右手原规则保持。内置同手与个人联合，另一手数据仅供资源先验；22参数、文件/启用保持，不自动复制LEFT16进APK或清空个人组。

本会话既有主机回放/算法测试授权内，最终Gradle生产类/本轮APK对应代码LEFT13/16、错误0，四方向分别4/4、3/4、3/4、3/4；从空个人集按录制修订逐条模拟，前七条均匹配且约4～157ms，最终13/16，余下不完全匹配的步骤约600～1106ms。没有为模拟清空设备，主机耗时不承诺头显时限。三条保留未匹配：RIGHT主位移伴捏合收指、UP主段缺合格中央经过、DOWN末段三项开放证据消失；个人数据的静止/跳变不能唯一证明SDK故障，详细数据见[分析§26](HAND-GESTURE-TRACE-ANALYSIS.md#26-左手16条与从空集录入的v15修订)。

原实际参数RIGHT17保持16/17、错误0；原RIGHT参考16/16，新联合仍参考+个人32/33无错。旧108用原专用对照参数108/108，不能改写先前保守先验下86/108事实。两段旧RIGHT无视野负例在同一内置先验仍2+3=5事件，不证明新LEFT实际误触率。141项JVM、Debug/模块325任务、244项TODO及源码/差异静态通过；部署使用install-linux.sh --configuration Debug --no-launch成功，保留数据，供给仍Debug本地testing，无包事务或Release。

未启动应用、Guest或窗口，未执行设备测试，不提升Gate。用户手动重新进入Full后等待已有16条自动重算，并在无界操作面开启左手（当前关闭），检查四方向指示/导航及正常操作误触；继续主动记录LEFT失败/无意图以验证泛化，不能把训练回放成绩宣称成新动作准确率或全部解决。

## 自由穹幕上下视觉边距均衡交付

2026-11-17用户反馈靠近顶部的窗口下边越出参考框较多、上边留白较多；原参数中点不能直接代表观察视角下的参考视觉中心。按[设计§13](../design/FREE-CANOPY-WORKSPACE.md#13-按固定观察视角均衡上下边距)保留整格参考与边缘朝向，取容器中央固定观察点，将上下边各五点配对投影到窗口平面，以对称余弦平方权重求上下偏差最小的平面内竖向位移；生产表达式消元避免逐点掠射相除，不增加拒绝/阈值或实时头位驱动。真实像素、宽高、模型尺度、平面法向距离和原应用/捕获/内容首帧保护保持。

独立数学脚本直接用射线/平面相交验证，没有调用产品函数：默认100°、16×10上方（−8,9）与斜上方（22,9）应沿窗口up平移约0.153912世界米，原加权上下余量差约0.307825米；下方（−8,−13）位移约−0.090590米。选定目标下修正后的独立Double偏差接近零，不能代替Float/GPU或头显观感；1°/200°也另列于[计算报告](canopy-reference-grid.md#6-上下视觉边距的投影均衡)。Debug assemble、两模块规格源码编译及模块边界通过319任务，新增/修改规格只编译未执行，244项TODO与本轮差异静态通过。放置0违规，一项深度启发提示实际为中央参考观察点计算，不是前景细节Z偏置，未为清提示改实现。已通过项目脚本以Debug、保留数据、--no-launch仅安装成功；未启动/重启应用、Guest、操控窗口、注入、截图或执行产品测试。上/下/斜角及大小不变、整格参考与松手现场效果待用户手测，Release不在本轮范围，无提交或push。

## 自由穹幕局部置顶与无重叠推让交付

2026-11-17用户要求容器成员间特殊置顶、外部正常羽化，整格参考框不得交叠，拖动连锁推开，边界无法容纳则松手不换位，且参考框和推让使用无限多轨式动画。按[设计§14](../design/FREE-CANOPY-WORKSPACE.md#14-容器内互不羽化无重叠推让与连续动画)新增ModelContainerPolicy成员成对互不羽化/暗化及局部成员槽位排序；挂起成员自由pin的有效性但保留记忆，离开恢复，切换清理旧遮罩且使异步priority版本失效，外部窗口仍走原正常效果。

Canopy布局先保留真实尺寸并归整参考格，再由ShellCanopyPacking按源顺序的方向扫过和连锁推让求最终无重叠目标；大指针包不会穿过中间成员，失败不改来源、清理上一合法预览并平滑回源，不把最后合法目标提交。加入/恢复用原有限寻位处理旧重叠，增长按编辑方向推让；不缩小邻窗、不加手动强制间距，其他原边缘、应用、尺寸/内容、捕获规则保持。直接租约复用原ShellMotion追踪合法目标，邻窗继续原调度器批次；参考框使用同一阻尼与帧时钟沿曲面插值，稳定后整格，松手接续/取消回源，暂停/退役释放同一观察者。

SDK精确BOM6.1.9，按当前6.1知识提供的公开MeshResource.replaceWithMeshModel动态Mesh文档及API实施并以精确BOM编译；中文llms联网失败，不依赖私有SDK或Editor。只对正在动画的小边框更新原Mesh，常驻大网格不逐帧重建；公开文档的动态更新示例不等于真机性能证据。Debug assemble、两模块规格源码编译与模块边界通过319任务，新增/修改连锁/扫过/镜像/上下/取消/真实像素、局部羽化及外部/记忆、直接租约接续、参考框终态规格，仅编译未执行。244项TODO及本轮差异静态通过；放置源码0违规，一项整数参考包含提示由ShellCanopyBounds提供明确范围合同。已通过项目脚本以Debug、保留数据、--no-launch仅安装成功；未启动/重启应用、Guest、操作窗口、注入、截图或执行产品测试，内外羽化、ABC链式推让/反向/边界取消与动画流畅度待用户手测，Release不在本轮范围，无提交或push。

## Full翻译面板折角缩放与分离标题栏静态交付

2026-11-17用户报告Full打开翻译缺少20°折角、右下角不能缩放、初始高度偏小且不一致、分离后标题栏极小。静态确认Full原ModelPanel没有placement旋转或缩放输入，高度依源窗且物理宽始终固定；分离把源root缩放烘入正文pixelsPerMeter后强制根缩放1，固定米制chrome未继承源尺度。这是源码机制分析，未执行本轮设备因果复验。

按[正式附件设计](../design/SPATIAL-SHELL.md#accessories)及[修订Plan](../progress/FULL-TRANSLATION-PANEL-PLAN.md)统一320×600dp首次尺寸、沿左侧20°折角和仅右下角缩放，中线以CenterLeft锚定。缩放期间正文卸载为灰色预览，草稿/结果/滚动/选区保留，UP提交最终尺寸、取消恢复；分离种子保留源root scale并相应还原正文pixelsPerMeter，实际正文位姿连续，标准标题/四角继承同一尺度。现有会话所有权、模态/首帧及尺寸边界保持。

BOM6.1.9；[官方Augment API](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)可读，中文llms索引不可达且项目未配置.pico-env.json，未用全局语料替代。Debug、窗口模块规格源码编译及模块边界317任务通过，样式0错误/0警告、244项TODO与本轮差异静态通过，保留数据--no-launch仅安装成功。未运行单测、启动应用、截图或执行设备测试，无本轮固件/运行结果声明；Release不在范围。待用户检查不同源窗初始高度/折角、右下角缩放及中线、取消/关闭重开、草稿与滚动保持，以及分离正文连续性/标准标题大小和独立四角交互，未标故障已解决或Gate通过。

## 自由穹幕接触方向与越过回位修订

2026-11-17用户反馈B左拖越过原始A后A仍一直左移，以及上方B下拖时A被横向挤动。静态确认旧ShellCanopyPacking使用历史左右顺序/扫过约束，并按相对整笔起点的累计位移选择轴；按[设计§15](../design/FREE-CANOPY-WORKSPACE.md#15-当前接触推让与越过后回位)移除这两项旧规则，仅求当前参考框相交的接触链。原位已空出的邻窗回位；方向采用上一参考候选到当前候选的变化，同幅按当前相对方位，接触侧与最近链采用实际呈现位置。Scene将真实窗口变换投影到参考坐标并减去既有视觉居中偏差，ShellCanopyDragSample仅随当前命令传递、不存元数据或第二位置状态。

保留参考整格、最终无重叠、边界失败整笔取消及全部原应用/捕获/内容/尺寸检查；窗口真实大小、容器内外羽化和原阻尼/松手接续不改。旧“大位移不得越过”规格替换为越过原位回归，并补充累计横移后的下推、反向不跳侧、实际呈现侧、竖向越过回位及命令到布局的传递规格，全部只编译未执行。Debug assemble、两模块规格源码编译与模块边界通过319任务，244项TODO和本轮差异静态通过；放置0违规，一项整数参考包含提示由ShellCanopyBounds合同提供。工作区并行翻译面板文件写入期间首次构建曾引用缺失，后续文件齐备的完整构建已通过，未改动该范围。已通过项目脚本以Debug、保留数据、--no-launch仅安装成功；未启动/重启应用、Guest、操控窗口、注入、截图或运行产品测试，原位越过回位/下推/反向/边界与动画实际效果待用户复验，Release不在本轮范围，无提交或push。

## Full翻译持续显示与普通外角缩放修订

2026-11-17用户复验上一版：翻译在焦点离开时消失；面板内右下缩放严重卡顿、左边框抖动；空白展开也卡一下。用户明确Full附着翻译应持续显示，采用普通窗口外侧右上/右下两角，左边固定、上下对称增减。以上为用户现场事实，上一版静态交付不能当作原故障已解决。

静态根因范围：WindowModelActions原focused提前返回会卸载附件，OPTIONAL_TOOL曝光又随管理成员selected变化；旧缩放逐MOVE更新Compose尺寸及灰色Spacer，运动的面板局部坐标继续参与尺寸计算。空白面板也要创建Android编辑器及GPU栅格，其进入动画原先在实际内容帧之前计时；初始LaunchedEffect调用TranslationSpeech.stop，即使未朗读仍初始化音频对象并调用系统abandonAudioFocusRequest。没有当前Trace/设备复现，不能断言空白卡顿唯一根因或性能改善幅度。

按[正式附件设计§9](../design/SPATIAL-SHELL.md#accessories)及[修订Plan](../progress/FULL-TRANSLATION-PANEL-PLAN.md)移除焦点及选中隐藏，保留源窗最小化/收纳/关闭的真实附件生命周期。Full正文内缩放线标、独立pointerInput和灰色Spacer删除，ModelPanelResize直接复用ShellWindowFrame的两个右侧角标/热区/hover/GPU绘制/遮挡及原Stage捕获；ModelHit区分源窗与附件的同方向角标，源窗四角不误接附件捕获。ModelGesturePlane固定按下平面，实际左侧铰链为唯一位置参考，高度中心不移；ModelResizeMotion拖动期只改原灰色预览的GPU几何，正文和编辑器保持挂载，UP一次尺寸提交，等待本目标真实像素帧恢复。分离尺度、320×600dp初始尺寸及20°折角保持。

空白展开使用真实内容首帧后开始进入，首次显示仍真实创建编辑器和GPU资源，不以空帧冒充正文或预建所有源窗会话；音频对象改首次朗读时初始化，只释放实际申请成功的音频焦点。官方[AudioManager焦点合同](https://developer.android.com/reference/android/media/AudioManager#abandonAudioFocusRequest(android.media.AudioFocusRequest))支持申请/释放配对；BOM仍6.1.9，中文llms本轮不可达，未引入新SDK接口或依赖。源码检查、Debug及窗口规格源码编译/模块边界317任务通过，样式0错误/0警告、244项TODO及本轮差异静态通过，最终保留数据--no-launch仅安装成功。未启动、截图、跑单测或设备测试；Release不在范围，故障与性能保持待用户复验。


## Full截图与独立贴图静态交付

2026-11-18，P6-021，用户要求Full支持F1截图和悬浮。静态确认此前Full未接WindowScreenshot，只有HOST_IMAGE简单呈现，Shared已有完整截图业务；本轮未启动应用、自行复现、注入输入或运行任何单元/设备测试，用户要求是需求依据，不是Full通过证据。目标设备本轮仅执行保留数据Debug安装，未读取固件build；SDK BOM仍6.1.9，Release不在范围。

按[有效设计](../design/SPATIAL-SHELL.md#full-screenshot)与[Plan](../progress/FULL-SCREENSHOT-PLAN.md)接入FullWindowScreenshot：Linux直接从原Surface按已提交viewport复制到截图自有位图，Host从原GPU输出复制；原WindowScreenshot负责吸附、拖框、标注、文字、复制、保存与F3导出。模态编辑附件及工具栏/气泡用原ModelPanel、局部坐标和真实源尺寸，截图时释放原输入并持有驻留保护，焦点切换保稿/取消和源尺寸变化沿原语义；保存模型按WindowId分开，退役不释放仍存活的翻译业务。物理键、附件与Full内置键盘经统一入口，按下/抬起和Back继续原去重。贴图仍经HOST_IMAGE/原缓存所有权，源关闭不影响独立窗口；增加Full Ctrl+C/S、Esc及25%～100%滚轮/双指缩放，共用原导出事务和保存组件。

检查结果：`:app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain`317任务通过，只有编译规格源码，未执行测试；定向样式（含原PicoTheme根、截图端点、Host图片和通知）0错误/0警告，放置源码扫描0违规，244项TODO及git diff --check通过。原通知深色配色保持并标明继承，不修改主题或系统玻璃。既有截图开关、录入隔离、源帧/交互、PNG大小/像素、贴图数量/累计像素及文件检查保留，没有新增业务拒绝条件。最终APK为100034222字节，SHA-256为7b2a1e6fe055a2521243deb478775b2daad56fba9916dae70830c77896e4a3e5；`./scripts/install-linux.sh --configuration Debug --no-launch`返回INSTALL OK，未清数据、未启动。构建/安装不能证明实际画面、输入、卡顿或光学结果。

资料：2026-11-17官方[中文llms](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)经直接HTTPS读取，分组已为6.2；接口仍核对项目[6.1.9 SpatialView/AttachmentPanel](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html)及[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)。项目无.pico-env.json，未查询未对齐知识图谱。CLI通用doctor未识别项目脚本使用的全局工具链并报告PICO_HOME/SDK配置问题，不以其顶层失败覆盖实际Debug构建及项目ADB安装成功；未安装或更新工具。

待用户手测：Full Linux/文件管理器/播放器聚焦F1，吸附/拖框、尺寸提示、工具栏/气泡位置及标注文字；Ctrl+C/双击复制、Ctrl+S保存和取消保稿；编辑中F3及剪贴板图片/文字贴图，Shift+F3只关贴图；贴图Ctrl+C/S、Esc、25%～100%缩放、关闭源窗后保持；切窗、源缩放、Back不误关窗，重新截图及Shared原行为。常规呈现仍GPU主路径，显式截图读回不是整个Stage/头显光学合成证据。P6-021保持进行中，不提升设备Gate或发布验收。

## 自由穹幕按参考框相对方位择轴

2026-11-18用户复验横向推让时鼠标稍作上下移动，邻窗突然跳到上/下，明确要求轴由推动参考框与被推参考框的相对位置决定。按[设计§16](../design/FREE-CANOPY-WORKSPACE.md#16-按两参考框的相对方位选择推让轴)删除最近/累计鼠标位移择轴及正文动画位置择侧，采用当前推动候选与邻窗上一有效预览的归一化中心分离量；同幅/重合按前一两框几何、来源两框几何连续打平，完全无区分才按稳定身份排序。实际呈现采样只保留为最近接触链选择，不参与轴或侧。参考/真实尺寸、原位腾出回位、边界整笔取消、内外羽化与原阻尼保持，没有新增拒绝/抖动阈值或锁定时钟。

新增/修改左右接触上下微动、上下接触左右微动、不同宽高比例、中心重合、动画滞后不翻侧及原连锁/越过回位规格，仅编译未执行。Debug assemble、两模块规格源码编译与模块边界通过319任务，244项TODO及本轮差异静态通过；放置0违规，一项整数参考包含提示由ShellCanopyBounds合同提供。已通过项目脚本以Debug、保留数据、--no-launch仅安装成功；未启动/重启应用、Guest、操控窗口、注入、截图或运行产品/设备测试，原鼠标微动换轴及上下/越过/边界的实际行为待用户复验，Release不在本轮范围，无提交或push。


## Full贴图默认置顶与复制提示修订

2026-11-18，P6-021，用户要求F3新建贴图默认置顶，并报告“图片已复制”提示特别大、位置不对；这是用户观察，本轮未主动复现。静态确认贴图创建未写窗口置顶选项，Full截图结束后的提示固定0.4米宽并通过BOTTOM锚点放到源窗外，测量文字被整体放大。

处理：共用贴图入口在注册WindowId后、打开呈现前写原窗口元数据pinned=true，覆盖截图导出与剪贴板F3，手动取消后恢复/模式切换仍保留用户选择；Full提示改按源窗实际内容密度及自然像素大小，使用现有窗内底边16dp居中定位，不改1800ms寿命。置顶层序、距离例外、family羽化/命中均沿原公共规则，未变更任何校验。有效设计及验证边界见[Plan补充](../progress/FULL-SCREENSHOT-PLAN.md#复制提示尺寸与位置修订)。

交付状态：Debug组装及模块边界315任务通过，定向样式0错误/0警告、放置源码0违规、244项TODO及差异静态通过，已保留数据--no-launch仅安装。APK为100035982字节，SHA-256为26a487f3f3add2e6a49ab4e22be76c904d27c419544d33530b403a493b7ca038。运行未验证；没有本轮Agent测试授权，未运行单测、启动应用/Guest、注入输入或截图。待用户复验：F3贴图初始置顶、切普通窗仍遵守置顶规则、取消置顶后恢复/重进Full保持；截图复制及贴图Ctrl+C提示自然大小、源窗内底部居中且按时消失。Release不在范围，P6-021保持进行中。

## Full翻译松手恢复角标与输入焦点修订

2026-11-18用户报告外角缩放松手后长等待、正文恢复后角标消失，并报告点击翻译输入框后物理键仍进入源应用。Agent只读当前现存日志和一次状态快照，没有启动/重启、开关窗口、注入输入或执行测试；当前crash缓冲为空且进程/Full场景仍存活，固件6.3.0，快照中翻译已关闭。此证据不能排除历史崩溃，也不能作为原操作的动态复现。

源码确认角标永久失效由ModelResizeMotion.released在事务结束后仍为true，而ModelPanelResize.canResize无条件要求!released造成，正常恢复和失败恢复都可能锁住下一次缩放。修订只在仍忙的已松手事务阻止再次开始，IDLE/FAILED沿原canBegin恢复；保留源窗就绪/模态等已有条件。WAITING_FRAME此前以framePrepared确认目标，而该属性包含panelVisible，现改为既有contentFrameCommitted与完全相同的精确目标宽高检查；最终model.resize后显式requestFrame，保留8秒失败期限，超时只打印一次目标/实际宽高与内容帧布尔，不以超时冒充通过。此为源码修订，没有Trace证明长等待唯一根因或最终耗时。

输入沿HostTextInput与真实本地InputConnection修订：Full编辑上下文在活动Stage且源焦点匹配时保留编辑租约，不因SDK代理原生Window的焦点交接取消；实际翻译输入框指针点击可重新绑定已丢失的编辑会话，显式打开的焦点请求使用同一租约。切换源、暂停/停止、退役仍沿原释放，不自动把字符发送Guest或记录输入正文。依据[正式附件设计](../design/SPATIAL-SHELL.md#accessories)、[实现映射](../design/SPATIAL-SHELL-IMPLEMENTATION.md)及[修订Plan](../progress/FULL-TRANSLATION-PANEL-PLAN.md#松手恢复角标与输入焦点修订)，BOM仍6.1.9，无新增依赖。

Debug及窗口模块规格源码编译/模块边界317任务通过，样式0错误/0警告、244项TODO及本轮差异静态通过，已保留数据--no-launch仅安装成功。未启动或运行单测/设备测试，Release不在范围。待用户原位手测：连续两次缩放松手后的及时恢复与右侧两角继续可用；缩放前/后点击翻译输入，字符只进入翻译；点击回源窗后恢复源应用输入。原故障保持待验证，不将只读检查、编译或安装当作问题已解决。


## Full截图贴图源窗右侧初始位置静态交付

2026-11-18，P6-021，用户要求截图后点“悬浮”的图片位于源应用右边，避免与主窗重叠。此前共用贴图创建没有来源位置，Full使用普通新窗头前默认位置；本轮没有主动复现或运行测试。按[有效设计](../design/SPATIAL-SHELL.md#full-screenshot)及[Plan](../progress/FULL-SCREENSHOT-PLAN.md#截图导出贴图初始放到源窗右侧)，截图编辑PIN导出传稳定source WindowId，Full呈现端点读取源窗实际geometry、内容栅格/物理比例及完整ShellPose，按源/目标半宽和32dp间距组合局部右侧位置，竖直中心、朝向、所在平面及scale沿源窗，保存Stage reference。新窗记忆在首次创建前写入，继续由原调度器呈现；不建立跟随/附件关系，贴图保持独立与默认置顶，后续可自由移动，剪贴板F3无截图来源及Shared系统初始放置保持。PNG、路径、尺寸、贴图数量、窗口/元数据及位姿原校验保持，没有新增拒绝条件。

Debug组装、窗口规格源码编译及模块边界317任务通过，244项TODO和差异静态通过；放置源码0违规，两项既有源码完整性提示分别来自ModelWindow的容器import和首页固定眼高路径，未以其改变既有实现。APK为100039702字节，SHA-256为b1eb1bc4d04bea4ab9bf8440794d53751dec4931d0ca591c3c95f96d840bfc64，已保留数据--no-launch仅安装；未运行单测、启动应用/Guest、注入输入或截图，未读取目标固件build，Release不在范围。

待用户手测：普通及已旋转/缩放源窗的F1→选区→悬浮，宽图/小图均从首帧位于源窗右侧且留间距；源窗在管理容器中时新贴图仍独立出现；贴图默认置顶、可独立移动，源窗后续移动/关闭不带动或关闭图片；无编辑剪贴板F3维持原位置。源窗与目标在相同局部平面且几何边缘不重叠是实现目标，不代替真实头显首帧/光学证据，P6-021仍进行中。

## Full翻译与同源Linux候选互斥静态修订

2026-11-18用户报告聚焦翻译输入时翻译和主Linux窗口同时出现候选，怀疑Host/Guest独立导致不能互斥。源码确认附属翻译保留源WindowId，Host侧ModelEditorContent按实际HostTextInput.Session呈现候选，Guest侧ModelGuestCandidates却只匹配全局候选的WindowId并读取仍有效的Guest cursor，因此同一份Host候选可被挂到两个位置。ChineseInputController.bindHost已有单路key/preedit/commit接收端切换；没有本轮字符双投递证据，应用自行绘制的旧光标可见不等于同时输入。

按[统一输入设计§3](../design/UNIFIED-INPUT-METHOD.md#3-编辑候选与坐标合同)与[修订Plan](../progress/FULL-TRANSLATION-PANEL-PLAN.md#同一源窗口的候选互斥)，ModelImeEndpoint的有效编辑/cursor/keyboardControl及旧图标回调统一排除当前Host会话，Guest真实编辑/光标元数据保留；实际点击回Linux正文沿原Host blur与Guest focus恢复。既有Guest候选0ms退出保持，互斥交接不保留淡出残影，不清数据、不改变Guest光标或新增第二套输入引擎。

Debug及窗口模块规格源码编译/模块边界317任务、244项TODO及本轮差异静态通过；补现有ShellDesktopControllerTest缺失的assertNotEquals导入，未执行单测。已保留数据--no-launch仅安装成功，未启动、开窗或执行运行验证，Release不在范围。用户手测：在Linux编辑框与附属翻译之间往返输入，只在当前编辑框下显示一份候选；选词只上屏一次；切回源正文后候选和键盘图标正常恢复。不能把静态/编译或安装结果当作原故障已解决。


## Full右侧截图贴图普通新窗朝向修订

2026-11-18，P6-021，用户确认右侧位置正确，并明确纠正贴图不应与源应用同朝向，应按普通新窗口朝向创建且保留间距。上轮ShellPose组合同时继承源旋转属于实现理解偏差；用户确认仅覆盖位置，不据此提升截图完整交互验收。

本轮保留已确认的源窗局部右侧中心位置、32dp边缘间距及显示比例，仅将新图初始旋转改为对实际贴图中心调用原scene.spatialFacing；其与普通placeAt共用ModelSpatialDrag.facing，包含原俯仰/roll权重及观察者方向，不复制源旋转、不改成纯yaw、不持续跟随头部。首帧前位置记忆、默认置顶及独立移动/寿命保持；未更改任何校验，详见[Plan](../progress/FULL-SCREENSHOT-PLAN.md#右侧贴图朝向改用普通新窗规则)。

验证状态：Debug组装及模块边界315任务、放置源码0违规、244项TODO和差异静态通过；已保留数据--no-launch仅安装成功，APK为100040230字节，SHA-256为84496651ceefcafb46fee5a06dc87f95c1d08ee68760e0f90fc08f405c6bc5d2。没有本轮Agent测试授权，未运行单测、启动应用/Guest、注入输入或截图。用户手测：从已旋转源窗截图悬浮，仍在原右侧且留间距，朝向按普通新窗规则面向当前观察者，不随源旋转；创建后转头不持续追随、手动移动与默认置顶保持。实际新朝向待用户复验，Release不在范围。

## 自由穹幕边界阻塞保持拖动交付

2026-11-18用户报告接触链推到边界时尚未松手却像被中断。源码确认CANOPY当前落点NO_FEASIBLE_LAYOUT走立即cancelPreview及回源路径；原始捕获虽未显式释放，合法预览和邻窗推让被撤销，造成拖动突然回退。依据[设计§17](../design/FREE-CANOPY-WORKSPACE.md#17-边界阻塞不结束按住中的拖动)，该失败现在只记录最新落点不可提交，保留最后合法预览、指针捕获、直接位姿租约及原始累计；按住回到合法区域正常续拖，仍受阻松手才取消并平滑回源，不能应用旧候选。真实取消及其他原失败/模态/生命周期保护不变，不放宽边界或无重叠。

验证状态：Debug assemble、window-host/app规格源码编译与模块边界通过319任务；规格只编译未执行。244项TODO及本轮差异静态通过，放置源码0违规，缓存containsKey及既有眼高参照两项启发提示已核对。已保留数据--no-launch仅安装成功；未启动/重启应用、Guest、操作窗口、注入输入、截图或执行运行测试，Release不在范围。待用户手测：合法拖动推到边界后不松手，窗口与参考框保留最后合法预览，退回后直接继续且松手提交；仍受阻松手才回到原布局；第一步即阻塞时仍可退回继续，其他模式不受影响。实际故障修复待用户复验，未提升运行Gate。

## 仅右手连续挥动采集重置交付

2026-11-18依据[控制设计§20](../design/HAND-GESTURE-CONTROL.md#20-仅右手连续松拳挥动采集重置)/[实施Plan](../progress/RIGHT-HAND-CAPTURE-RESET-PLAN.md)完成。删除旧LEFT时序模型和RIGHT规则/校准/参考及左手入口；普通左手指针/捏合保持。schema17采集真实RIGHT关节和连续运动，当前没有新模型，不输出挥动导航，不把无事件算漏判或零误触；后续等用户新日志建模。

沿本会话已有主机算法测试授权完成10项相关JVM及3项解析测试，Debug assemble/checkModuleBoundaries325任务通过，UI样式0错误/0警告。原通用patch扫描器因库模块无应用容器根及既有SDK通配导入报告阻塞；未以更换容器/删无关导入绕过，正式源码编译/模块通过。APK检查无hand-gesture旧资源、HandSwipeRecognizer/LeftGestureModel或left-sequence-v2数值制品。

通过scripts/install-linux.sh --configuration Debug --no-launch安装成功；在用户本轮明确“旧模型和trace全部清空”授权下，仅run-as删除no_backup/hand-gesture-profiles与hand-gesture-traces，并复核无旧手势目录。项目tmp中68项hand-gesture旧分析/轨迹缓存与当前旧资源/夹具/专用模型工具同步移除；用户备份、其它应用数据、rootfs/Linux home及无关在途工作保持。新代hand-gesture-right-capture-v1不会被后续加载当作旧目录清除。

未启动/重启应用、Guest/窗口或执行头显动态测试，无截图/输入注入和Release。待用户手动启动进入Full：控制/无界操作无左手入口；调试五按钮，四方向全窗灰底右手·准备→方向，覆层上无按钮/指示/hover；自动停止显示ID、多次编号及无意图开始/再次停止/同Stage关窗继续；个人四方向独立计数/清空、后台中断和其它窗口输入保持。实际显示和日志质量待用户复验，不提升原设备Gate。

## 自由穹幕受阻松手提交预览

2026-11-18用户明确修正上一轮受阻松手整笔取消：已有预览就应采用当前预览为最终布局。依据[设计§17](../design/FREE-CANOPY-WORKSPACE.md#17-边界阻塞不结束按住中的拖动)，保留原NO_FEASIBLE_LAYOUT求解/合法预览，删除canopyDropBlocked及正常松手的额外取消分支，松手共用原Apply提交被拖窗口和邻窗的最后合法候选，接续现有动画；没有合法预览才保持来源，真实取消、版本/模态/生命周期及原边界/无重叠保护保持。

Debug assemble、window-host/app规格源码编译及模块边界通过319任务；规格只编译未执行。244项TODO及本轮差异静态通过，放置0违规，两项原缓存包含/眼高参照启发提示已核对。已保留数据--no-launch仅安装成功，未启动应用/Guest、注入输入、截图或执行运行测试，Release不在范围。待用户手测：合法预览后继续推到边界，松手保留当前预览及邻窗让位，正文/边框不先回原位或重播；按住退回仍可更新预览；第一步就阻塞且无预览保持原布局，真实取消仍回位。原故障与动画观感待用户复验，不提升运行Gate。

## 自由穹幕网格仅拖动显示

2026-11-18用户要求结束常驻网格调试，平时不可见、仅拖拽时显示。依据[设计§18](../design/FREE-CANOPY-WORKSPACE.md#18-网格仅在窗口拖动期间显示)，ShellSceneController从原CANOPY标题移动/拖角草稿提供只读显示状态，ShellDesktopPresentation将其纳入缓存判定，ShellGridMeshPresentation在复用原几何/材质的同时控制可见性；起拖即显示整片网格，受阻按住仍显示，松手/取消即隐藏，不跟随参考边框余动画延长。空态、管理面板与外部自由窗口不触发；原参考边框、受阻松手提交、像素及其他模式保持，无新增准入检查。

Debug assemble、window-host/app规格源码编译和模块边界通过319任务，未执行单测；244项TODO及本轮差异静态通过。三份源码放置0违规，原缓存containsKey及眼高参照两项启发提示已核对。已保留数据--no-launch仅安装成功；未启动/重启应用、Guest、操作窗口、注入、截图或运行测试，Release不在范围。待用户手测：正常/空态无网格，移动/缩放开始立即显示，按住受阻仍显示，松手/取消立即隐藏，管理面板及自由窗口拖动不显示；拖动和受阻松手布局保持原行为。实际观感待用户复验，不提升运行Gate。

## 自由穹幕参考反馈与独立焦点修订

2026-11-18用户报告移动/缩放参考框松手后久不消失、网格切换突兀，以及外部C在成员A前时点击成员B反而使A羽化C。源码确认两类机制：参考框在手势后仍从dragFeedback取值，且OutlineMotion等待运动停止才退休；焦点把全部成员放入foreground，局部排序还跨自由窗口交换成员槽位。此前静态交付不构成上述故障已解决的证据。

依据[设计§19](../design/FREE-CANOPY-WORKSPACE.md#19-参考边框及时撤除与网格渐变)/[§20](../design/FREE-CANOPY-WORKSPACE.md#20-成员点击不联动其他成员的外部层级)，边框仅跟当前移动/缩放手势，结束即清除，正文尺寸交接仍走原准备/首帧路径；整片网格在原帧时钟140ms渐显/160ms渐隐，重抓续接当前透明度、减弱动画即时，几何/材质复用。ModelContainerPolicy统一声明CANOPY独立焦点组及连续成员段排序，ImmersiveScene消费策略，点击B只更新B，未点击A与C的相对关系保留；TILED/FOCUS前景组、内部互不羽化、管理栏和有效pin保持，无新增业务准入检查。

Debug assemble、window-host/app规格源码编译与模块边界通过319任务，未运行单测；244项TODO与本轮差异静态通过。四份源码放置0违规，SceneController缓存containsKey/既有眼高及ImmersiveScene既有包含/深度启发提示共四项已核对，未改有效坐标/场景合同。已保留数据--no-launch仅安装成功；未启动/重启应用、Guest、操作窗口、注入、截图或运行测试，Release不在范围。待用户手测：移动/缩放松手参考框立即撤除且正文交接正常；网格短渐变、快速反向重抓不跳闪，受阻松手提交保留预览不回退；C遮挡A时点击B，A/C关系保持，直接点击A或C沿各自原焦点规则更新，其他管理模式正常。实际修复与观感待用户复验，不提升运行Gate。

## Full模态附件本体选中修订

2026-11-18用户报告：Full系统播放器点击选择文件后，播放器本体不能点击选中，只能点击弹出的文件面板。事实来自用户操作反馈；本轮未启动应用、开窗、截图或执行主机/设备测试，不宣称已复现或解决原故障。

源码因果链为MediaPlayerContent的选视频/字幕→FileManagerSubwindow的focusable=true→WorkspaceSpatialPopup映射modal→ShellComponents将整个BODY改VISUAL_ONLY→ModelWindow正文命中谓词关闭。播放器更多使用focusable=false，不触发此链；问题不属于视频解码、文件授权或PRoot。按[正式设计§8](../design/SPATIAL-SHELL.md#components)和[Plan](../progress/FULL-MODAL-OWNER-FOCUS-PLAN.md)，中央BODY新增FOCUS_ONLY保留原真实命中及遮挡裁剪，Host鼠标/空间输入只激活所属family，并用原CONTENT_HOST捕获消费完整手势；Guest截图源窗复用CONTENT_LINUX捕获但不发送Guest事件。更深模态阻挡的截图编辑器/翻译父面板沿同一选择路径；切换、取消和退役配对清理，模态关闭也不把已经按住的选中手势转成正文点击。正文操作、拖缩、就绪、最小化、真实像素、文件路径和权限等检查保持，仅按用户指定范围分离模态正文限制与本体选中。

静态盘点如下，同源不等于每个入口均已有真机故障证据，公共修订的实际效果仍待用户验证。

| 窗口/应用 | 触发入口 | 源码依据与边界 |
|---|---|---|
| SpatialStudio播放器 | 选视频、选字幕 | MediaPlayerContent→FileManagerSubwindow，用户报告选文件故障；两入口共用 |
| 内置文件管理器 | 打开方式、新建文件夹/文件、重命名、删除确认 | FileManagerBody两处FileManagerSubwindow；均focusable=true |
| 共用文件浏览器 | 快捷访问/右键菜单 | FileManagerPanel的FileManagerMenu默认focusable=true；点击外部按原规则关闭菜单，原故障只存在菜单展开期 |
| 截图贴图及截图编辑源窗 | 保存图片 | ScreenshotSavePanel→FileManagerSubwindow；截图编辑覆层占满源窗时，实际命中的是被保存窗阻挡的父附件，同样只选中 |
| 附属/独立翻译 | 源语言、目标语言下拉菜单 | TranslationLanguageDropdown→FileManagerMenu默认focusable=true；普通翻译面板不因此成为模态 |
| 管理首页/应用中心/设置 | 退出Full确认、附加环境能力安装、重下、包锁修复、环境更新/失败恢复、快捷键录制、资源缓存释放确认 | WorkspaceAlertDialog→modal ModelPanel；仅相应对话框展开期间 |

FileTextMenu明确focusable=false，播放器更多也为false，不属于同源模态问题。Linux应用自身打开/保存对话框走Wayland父子和modal协议；native pointer_focus_at可阻止Guest正文操作，但Host的窗口选中仍先于Guest投递，不经上述Host附件关闭BODY命中路径。因此不能据本次源码盘点声称Firefox、LibreOffice等都有同样选中故障；本轮未逐应用运行验证。

工程保持Spatial BOM6.1.9，无项目.pico-env.json，本轮没有查询未对齐的知识图。网页读取失败后一次直接HTTPS读取[官方中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)及[3D基础交互](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)成功；索引当前标6.2，交互资料仅支持CollisionComponent与InteractableComponent的通用边界，不能证明固定SDK或当前固件的运行效果。本轮未新增SDK接口、依赖、窗口或布局。

最终Debug、窗口模块规格源码编译和模块边界317任务通过，未执行单测；已用install-linux.sh --configuration Debug --no-launch保留数据仅安装成功，未启动应用，Android Release不在范围。用户手测：Full播放器打开选择文件，切去另一窗后点击播放器露出画面，应立即选中并提升播放器及文件面板，文件选择保持；本次点击不播放/暂停、不改变进度，不向正文编辑目标送事件。按住本体移到文件面板再松开不能误选文件；取消/Back后普通正文操作恢复。选字幕、独立贴图保存、文件管理确认和翻译语言菜单作为同源检查，均未标设备Gate通过。

## 自由穹幕内外遮挡与收起条

2026-11-18用户报告穹幕窗口对自由窗口表现为置顶，要求自由窗口照常遮挡及羽化，并区分收起菜单条和展开面板。源码发现穹幕成员的局部排序虽已按外部窗口分段，随后的管理栏排序仍可能将成员跨外部窗口重排。另外收起条和展开面板共用羽化轮廓。

按[设计§21](../design/FREE-CANOPY-WORKSPACE.md#21-自由窗口遮挡与收起菜单的局部优先级)调整局部排序。穹幕管理栏与成员仅在外部窗口分隔的连续段内排序。对穹幕成员进行遮挡评估时保留展开面板的局部优先级，并从用于投影和 GPU 羽化的轮廓排除收起条。外部窗口按原深度、点击优先级和置顶关系评估。切换模式后清理受轮廓变化影响的旧遮罩。

Debug 组装、两模块规格源码编译及模块边界通过，共319任务。差异静态检查和244项TODO检查通过。保留数据以 --no-launch 仅安装成功。设备交互待用户手测，覆盖自由窗压过穹幕窗或收起条、收起条覆盖穹幕窗时不触发羽化、展开菜单对穹幕窗正常羽化，以及点击另一成员时相对层序保持。

## Full截图框选后本体选中修订

2026-11-18用户补充：截图画框完成并显示操作栏时也存在本体无法点击选中，不仅是保存图片窗口。此为用户故障事实，上一轮只隔离模态正文操作并保留本体选中，未明确截图主面接管本体输入，不能声称已经覆盖该故障。

源码显示主截图面和操作栏都作为ModelPanel附件呈现，截图面还注册独立碰撞，而源窗正文保留自己的命中及模态曝光。这形成原正文命中与编辑正文命中两条路径；本轮没有设备射线/命中日志，未证明现场具体是哪一个命中端点失效。按[有效截图设计](../design/SPATIAL-SHELL.md#full-screenshot)与[修订Plan](../progress/FULL-MODAL-OWNER-FOCUS-PLAN.md#截图画框后操作栏出现时的本体选中)，改为截图主面声明replacesBodyInput，复用所属窗口原正文碰撞，解析当前同owner且未退役的编辑目标，真实画面提交且可见后沿原鼠标/空间运输送达编辑器。主面只保留原GPU绘制，不重复注册正文碰撞；操作栏保持实际局部命中，窗口选中和原框选/标注交互在同次操作内继续。没有跨窗口改派、全场透明输入面或新捕获驱动；保存窗打开仍走公共blocked及仅选中手势，取消截图/退役即撤去替代，原Guest/Host正文恢复。

补充注册表规格源码覆盖：操作栏出现不替换截图正文owner，深层保存窗仍阻挡编辑动作但不改变正文归属，其它窗口不借用该编辑器，退役后没有旧目标。最终Debug/窗口规格源码编译及模块边界317任务通过；未执行单测、未启动应用或运行设备测试。已通过install-linux.sh --configuration Debug --no-launch保留数据仅安装成功，Android Release不在本轮范围。BOM保持6.1.9，本轮只调整项目输入归属，无新增SDK接口或依赖，复用本会话已核对的官方交互资料边界。

待用户手测：Full按F1画框、松开显示操作栏，切到其它窗后点击截图画面，应立即选中所属窗并保持编辑稿，不必点击操作栏；原拖动选框、画笔/文字、双击复制与工具按钮保持。打开保存窗口后点击截图画面只能选中，不能移动选框/新增标注；取消保存后编辑恢复，退出截图后原应用正文恢复，不泄漏Guest按键或指针。不把编译/安装结果记为原故障解决或设备Gate通过。


## 自由穹幕管理菜单重叠命中修订

2026-11-18用户报告有窗口叠在菜单下方时，菜单按钮和展开窗口无法点击。源码确认原命中裁剪仅按家族排序判断优先级。外部家族分隔菜单与成员时，成员可能获得更高家族排序，进而把菜单的有效碰撞区裁掉。按[设计§22](../design/FREE-CANOPY-WORKSPACE.md#22-管理菜单与成员重叠时的命中)让穹幕管理控件和成员在重叠命中时采用局部优先级，外部窗口继续走原命中规则。

Debug 组装、模块边界及窗口模块回归规格源码编译通过，共317任务。差异及244项TODO静态检查通过。已保留数据仅安装，未启动应用。待用户手测菜单收起及展开时，成员放在菜单后仍可操作菜单，自由窗口挡在前方时仍按普通遮挡响应。


## Full空白点击后F3与截图稿全局路由修订

2026-11-18，P6-021，用户明确实测剪贴板有图片时，鼠标最后点击空白/无选中窗口则F3不能出贴图；同时报告F1框图后F3不能迅速响应，并推断没有消费窗口。用户操作与结果是故障事实，Agent未复现或运行测试；静态发现原focusHardwareKeyboard仅在已选中Linux窗时保留原生接收焦点，以及局部截图导出只查询focused窗口，两者能够解释相关断路，但尚未证明为现场唯一原因。

按[设计](../design/SPATIAL-SHELL.md#full-screenshot)及[Plan](../progress/FULL-SCREENSHOT-PLAN.md#full无选中窗口的全局贴图快捷键)修复：原Stage非编辑键盘接收View独立于业务选择，空白/非编辑表面Up/Cancel、窗口焦点恢复、可见状态及截图编辑交接同步一次焦点；真实Host编辑会话、确实持有原生窗口焦点的文本编辑和快捷键录入保留原接收者。全局贴图/关闭全部先经原ScreenshotShortcutKeys处理，优先当前选中源截图稿，否则最近实际编辑/点击的存活稿，均不存在再用剪贴板；仅记录稳定WindowId而不复制图像，取消/销毁后的稿不再被导出，源退役清目标。原窗口截图、普通字符、Back、配置开关/精确修饰键/连发与按下抬起所有权保持，顺带去除重复执行的同一截图失焦清理，不改变其取消/保稿语义。没有新增业务拒绝校验或系统权限，没有全局输入钩子、第二接收窗口或轮询。

Android官方[View.requestFocus](https://developer.android.com/reference/android/view/View#requestFocus())说明它申请View焦点；[hasWindowFocus/onWindowFocusChanged](https://developer.android.com/reference/android/view/View#hasWindowFocus())区分窗口和View焦点。这里全局是SpatialStudio当前Full前台工作区的快捷键，沿原Android/PICO分发，不声称读取其它应用后台键盘或已证明空白点击后系统实际投递。BOM仍6.1.9，未引入新Spatial接口或升级。

静态/交付：Debug组装、窗口规格源码编译和模块边界317任务通过，定向样式0错误/0警告、244项TODO及差异静态通过；最终Debug已保留数据--no-launch仅安装成功；APK为99776055字节，SHA-256为1e1044acc106a4a998e1e4b12ec4a53ee392e2266a7481a1430307fc90f42cc9。指针终态后只投递一次主线程焦点同步，让真实编辑会话先建立；没有定时抢焦点。未运行单测、启动/重启应用、Guest、注入输入、截图或运行设备验证，Release不在范围。待用户复验：剪贴板图片/文字→点击空白→F3，无须先选中窗口；F1画框→立即F3及画框后点击空白→F3，导出最近选区而非旧剪贴板；切另一个窗口后仍可导出未取消的最近稿，多个稿时当前选中稿优先；取消/关源后F3退回剪贴板；Shift+F3、长按/重复、配置绑定及快捷键录入保持，真实Host和截图文字输入不被夺焦点。原故障保持待验证，不提升P6-021或运行Gate。

## Full整窗半透明后露出区域命中修订

2026-11-18用户报告：前窗B覆盖后窗A大部分面积后，A不做局部羽化而整体半透明，鼠标只能在B的平面移动，不能点击A切换焦点。故障事实来自用户，本轮未自行复现、启动应用或采集设备射线/画面，不将静态定位写成真机复验通过。

源码因果链明确：ModelOcclusionVisual.coverage在遮挡覆盖率达到35%后将视觉alpha渐变至0.5，低于30%退出；ModelWindow.hitMask原来把desktopAlpha与occlusion.alpha相乘，并在小于0.75时返回EMPTY，因而把A整张窗口及露出区域一起从碰撞中移除。ModelHitPlanes在SDK raycast前裁剪原几何；正文、Host附件、标题及角标共享所属窗口mask，因此不是仅光标绘制错误，靠点击后改派目标不能恢复实际命中。

按[产品可见域规则](../design/SPATIAL-DESKTOP.md)及[架构§8](../design/SPATIAL-SHELL.md#components)、[本轮Plan](../progress/FULL-MODAL-OWNER-FOCUS-PLAN.md#大面积遮挡后整窗半透明的本体命中)，只将该阈值恢复为对desktopAlpha比较，遮挡occlusion.alpha不再参与命中资格。保留原0.75呈现阈值、边缘渐隐矩形、优先级/实际投影差集、置顶及穹幕局部规则、模态、就绪、捕获与键盘独立透明度策略；原50%半透明、覆盖率/滞回、羽化/GPU渲染均未改动。A露出的区域可由原真实碰撞参与鼠标/空间选择，A/B重叠处继续命中实际前景，不透过B改派A或增设透明输入面。这是按用户当前要求调整已有遮挡命中限制，没有新增拒绝检查，也未放宽其它校验。

最终Debug组装与模块边界315任务通过，244项TODO和差异静态通过；已用install-linux.sh --configuration Debug --no-launch保留数据仅安装成功。未运行单元测试、smoke、设备交互或Android Release；本次是一处命中资格修订，没有新增SDK接口/依赖或性能结论，复用本会话已读取的官方碰撞/交互边界。

待用户手测：让B覆盖A大部分面积、A进入整窗半透明，从B移动到A露出的正文边缘/标题应能落到A平面并点击选中；B仍覆盖的区域按原前后关系命中，反复切回B不串窗。播放器/文件管理器等Host与Linux正文共用该mask，可按实际当前两个窗口复验，无需批量开窗。原管理布局退场/隐藏、边缘渐隐带、模态选中与截图编辑保持原隔离，不将A的重新可选等同于所有窗口Gate通过。

## 右手握拳松开模型交付

2026-11-18按[控制设计§21](../design/HAND-GESTURE-CONTROL.md#21-右手握拳松开时序模型)/[Plan](../progress/RIGHT-HAND-GESTURE-MODEL-PLAN.md)只读提取本代31条完整记录：四方向29、两段NO_INTENT合计56.140638秒。经用户明确“对于明显错误的案例做排除”排除16/17两条方向标签/主要运动冲突，原档不删除/改标签；新27正例与两段负例用于训练right-fist-open-v1，不恢复旧样本或LEFT模型。SDK6.1.9/API36/Debug保持，主机算法测试沿当前会话已有授权。

实际生产二进制与同一识别器回放27/27、准备/回收错误0，两段完整无意图0；按录制/整会话4折内部验证25/27、未参加训练的两段负例0，不混作独立最终测试/现场误触率。17项相关JVM/4项解析及Debug/模块325任务、244项TODO/差异检查通过，受影响UI及实际主题owner样式0错误/0警告；原始归档可逐字节复现权重，金向量跨语言一致。四方向控制变量和800ms停顿/连续重复回放属于合成干预，不是新增用户真机记录。

仅安装使用scripts/install-linux.sh --configuration Debug --no-launch，右手启用偏好和新代日志保持；安装后只读枚举确认仍31条jsonl，无数据清理。APK包含523,514字节数值模型和清单，不含完整私有训练记录。未启动/重启应用、Guest/窗口或执行头显动态测试，不注入输入或截图，Release不在范围。

待用户手动启动：在无界操作面按需启用右手，连续四方向分别用停顿后/运动中张开两种习惯，核对每笔单次正确导航；再录正常鼠标/捏合拖窗/收手，观察真实事件。调试五入口/全窗2+3秒提示保持，历史显示实际方向，关闭调试仍按启用识别；未启用可采集但线上评分null，不能视为识别失败/零误触。内部留出18/19问题不伪造通过，最终全量模型对两条已匹配，新的现场效果仍待用户复验，不提升运行Gate。


## Full鼠标边缘与标题栏间隙静态交付

2026-11-18用户报告鼠标略微移出窗口平面即落到后方窗，正文与标题栏之间尤为明显。源码中正文命中止于实际边缘，标题栏或细柄的独立平面位于下方，两者之间有空档。本轮根据反馈和静态几何修订，设备指针轨迹待复验。

正文鼠标余量初始为窗局部4毫米。底部通道按正文与当前展开栏或收起细柄的水平重合范围延伸至控件中心，加入原1毫米薄碰撞处理，支撑面在原正文平面之后1毫米。当前已就绪正文、标题准入与既有可见性规则继续决定是否提供鼠标支撑。真实表面继续参与原投影差集和最近命中，支撑面只接收差集裁剪。命中通道保持标题栏接近，指针经可见按钮、标题和角标后由原交互接收。沿用SDK 6.1.9已有的碰撞API。联网核对的官方中文索引为6.2，用于核对通用碰撞与交互关系，实际版本以项目构建为准。[官方交互说明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_交互_3d-物体的基础交互.md)

Debug、窗口模块规格源码编译及模块边界共317任务通过。244项TODO及差异静态检查通过。Debug保留数据仅安装成功。单测与头显运行尚未执行。用户可用两个已有窗口，先在前窗正文各边轻微越界，再从正文缓慢穿过缝隙至展开标题和收起细柄。复验光标持续沿前窗移动，移远可切到后窗。点标题按钮时由按钮正常接收，点缝隙时不会触发应用或抓取。规格与执行范围见[实施Plan](../progress/FULL-SPACE-WINDOW-FRAME-PLAN.md#正文边缘和标题栏之间的鼠标过渡)。


## 自由穹幕展开菜单前景与距离交付

2026-11-18用户要求允许穹幕展开菜单覆盖穹幕外自由窗口，同时保持收起条的局部层级。按[设计§23](../design/FREE-CANOPY-WORKSPACE.md#23-展开菜单前景与穹幕距离)给穹幕展开菜单单独的呈现家族，实际栅格就绪后进入前景。碰撞重叠使用同一前景优先级，关闭时撤除菜单和受其影响的羽化遮罩。穹幕距离独立保存，范围5～12米、默认9米，沿现有参考姿态和距离缩放驱动布局。

Debug 组装、两模块规格源码编译及模块边界319任务通过，样式0错误0警告，差异及244项TODO检查通过。已通过 --no-launch 保留数据仅安装。待用户手测外部自由窗重叠时展开菜单可以看到并点击，收起后恢复正常外部遮挡，穹幕距离5米与12米端点、9米默认以及切回无限多轨后的距离保持。

## 右手手势调试指示灯恢复

按[设计§22](../design/HAND-GESTURE-CONTROL.md#22-右手识别指示灯)恢复右手四方向反馈。实际事件点亮对应方向约半秒，绘制沿原 Stage 帧循环和调试窗 Surface 请求。灰底引导分支移除整套普通正文，非引导无意图录制可观察真实触发。静态和 SpatialUI 样式检查通过，Debug 构建及模块边界共315任务通过，已用 --no-launch 保留数据安装。亮灭和全窗覆盖待用户手测。


## Full关闭截图后恢复源窗焦点

2026-11-18 用户报告 Full 按 F1 打开截图并关闭后，再按 F1 不响应，观察到焦点没有回到源窗。静态确认关闭截图只清理编辑状态，模态会等 Compose 退役，业务焦点与键盘接收端没有显式交接。设备原生事件先后仍待用户复验。

关闭时按本次截图呈现同步退役其模态附件及子附件，清理最近截图稿指向。仍可交互且未被别窗取得焦点的源窗口由现有激活和键盘接收路径接回。普通取消及复制或保存成功走交接，成功贴图维持新窗焦点。连续打开使用原附件实例重新登记，避免旧退场和子附件继续阻挡 F1。Android View 与窗口焦点各有真实回调，项目仍使用 6.1.9 的原附件接口。参见[实施 Plan](../progress/FULL-SCREENSHOT-PLAN.md#关闭截图后恢复源窗焦点)、[Android View 窗口焦点](https://developer.android.com/reference/android/view/View#onWindowFocusChanged(boolean))及[PICO SpatialView 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html)。

Debug 构建、窗口规格源码编译、模块边界、定向样式与 TODO 静态检查通过，已保留数据仅安装。新增规格覆盖同一附件立即重新登记与旧子模态退役。应用未启动，未执行 JVM 或真机测试。关闭截图后立即再按 F1 和切窗时的焦点交接待用户复验，P6-021 仍进行中。


## Full模态附件打开时主窗拖缩静态交付

2026-11-18用户报告附加窗口打开后主窗正文可选中，底部标题和缩放角仍不能操作，无法拖动整窗。源码显示模态同时关闭了外壳命中、标题接近、原生手势准入和管理成员提交。

主窗标题、收起细柄和四角在模态期间复用原命中与捕获，鼠标经过正文到标题的缝隙继续保持接近。已打开的附件沿既有所属窗口锚点随移动或重新定位。正文依旧只选中，底栏动作按钮与被阻挡的附属工具仍受模态约束。管理拖缩复用原候选和提交，只允许保持可见且可交互的手势主窗携带自身的附加模态窗口。其它受影响窗口的模态、独立从属窗口和原事务检查仍然生效。截图源尺寸变化沿原规则结束截图。详见[正式设计](../design/SPATIAL-SHELL.md#components)和[实施Plan](../progress/FULL-MODAL-OWNER-FOCUS-PLAN.md#模态附件打开时移动和缩放主窗)。

Debug、窗口模块规格源码编译及模块边界共317任务通过，244项TODO与差异静态检查通过。Debug已保留数据仅安装，单测和设备运行未执行。待头显手测播放器选文件及字幕时，点击标题选中，按住标题或细柄移动整组，拖角完成一次真实缩放，然后继续使用原文件选择窗。管理成员如有其它受影响的模态窗口，确认原事务仍有约束。截图移动与源尺寸变化依照各自原来的生命周期。


## Full框选后F3与贴图接缝修订

2026-11-18 用户复验报告 Full 中 F1 拖框松手后直接按 F3 无响应，再点一次窗口才可以贴图。生成的贴图明显比主窗靠后，邻边不齐。该反馈确认前一版工作区焦点调整未覆盖此操作。没有 Agent 现场复现或原生事件追踪。

静态确认截图附件有自己的 Android View 树。截图根消费指针流，框选确认时旧代码只申请 Stage 根 View 焦点，从截图附件收到的键盘包仍依赖其焦点和 Compose 预览。这版让截图根在所属原生窗有焦点时接收键盘，窗口获焦和截图编辑交接沿现有工作区分发，保留文字子 View 的焦点及按压去重。普通窗朝向与中心原先分别求解，源窗横轴不等于贴图横轴时内侧边缘会偏离源窗平面。这版从源窗右边缘中点沿源窗横轴留出 32dp，按贴图实际半宽及旋转横轴反推中心，普通新窗朝向在候选中心上有限次求解，沿现有初始位姿路径提交。两窗倾角不同时以相邻边缘中点为对齐基准。参见[实施 Plan](../progress/FULL-SCREENSHOT-PLAN.md#框选后直接按-f3-与贴图接缝对齐)、[Android ViewGroup 按键分发](https://developer.android.com/reference/android/view/ViewGroup#dispatchKeyEvent(android.view.KeyEvent))与[PICO 6.1.9 向量旋转](https://developer.picoxr.com/spatial-api/6.1.9/spatialfoundation/foundation/com.pico.spatial.core.math/-quat/rotate-vector.html)。

Debug 构建、窗口规格源码编译与模块边界 317 任务通过，定向样式零错误零警告，放置源码零违规，244 项 TODO 和差异静态通过。已保留数据仅安装，应用未启动，JVM 及真机行为待手动复验。覆盖 F1 拖框后不再点击直接 F3，普通及已旋转主窗的贴图邻边，截图文字焦点及关闭后再按 F1。


## 自由穹幕关闭菜单羽化渐退

2026-11-18用户报告展开菜单关闭时，只有菜单遮挡的羽化立即消失。同时有穹幕窗遮挡时，自由窗先完全恢复，再逐渐出现穹幕窗的羽化。源码确认上一轮关闭菜单时将该菜单标为必须立即清理的遮挡源，接收窗口的合成遮罩和整窗淡化状态也被清空。按[设计§23](../design/FREE-CANOPY-WORKSPACE.md#23-展开菜单前景与穹幕距离)删除该特殊分支。菜单从源集合退出后，原有计算重新合成剩余遮挡，并从当前效果渐变到新结果。

Debug 组装、模块边界315任务、差异与244项TODO静态检查通过。已保留数据仅安装。待用户手测菜单单独羽化后关闭时渐退，以及菜单和穹幕窗共同羽化自由窗时关闭菜单，穹幕窗的羽化在整个交接中持续可见。


## 自由穹幕展开菜单接收自由窗羽化

2026-11-18用户报告展开菜单无法被自由窗口羽化。源码确认已就绪菜单在整个展开期间享有前景家族优先级，普通自由窗即使获得焦点，羽化排序也低于菜单。现在打开或实际点击菜单时借用原管理区域焦点进入临时前景，自由窗激活后菜单继续显示并与自由窗按普通优先级参与羽化、绘制和碰撞。穹幕控件的局部优先级及关闭时的遮罩渐变退场保留。见[设计§23](../design/FREE-CANOPY-WORKSPACE.md#23-展开菜单前景与穹幕距离)。

Debug 组装、窗口规格源码编译及模块边界共317任务通过，差异和244项TODO静态检查通过。已保留数据仅安装。待用户手测打开菜单后覆盖自由窗，通过外部自由窗未重叠区域点击切换焦点并观察菜单羽化，从可见区域再点击菜单使其回到前面，以及关闭时菜单羽化逐渐退场。


## Full移动主窗时附加窗口的组内层序

2026-11-18用户反馈打开文件选择窗后，拖动主窗经常会遮住选择窗。现场事实来自用户。源码显示正文与附件已共享窗口组排序，附件在正文之上，但组内仅有小于0.4米的固定偏置。实际叶中心分离时，应用和PICO运行时使用的前向样本差可改变两叶相对排序。还有两处静态缺口。缩放灰色预览优先级高于业务附件。SDK附件挂载更新可能晚于显示循环设置的绘制偏置。没有设备同步采样证明三者各自贡献了多少。

沿原ModelWindowLayers按实际叶中心间距分配组内排序余量，并扩大跨窗口组及半槽过渡间隔。灰色预览改到附件下方。晚发生的附件变换发布后重同步同一批真实几何的排序和命中。保留原附件锚点、命中优先级与外部窗口组层序。锁定的PICO SDK 6.1.9公开接口说明距离偏置只影响排序，实际投影依据来自已有固件静态记录。在线中文索引当前为6.2。本轮无SDK升级、私有接口或新输入面。见[SDK接口](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-sort-as-u-i-element-component/index.html)及[排序推导](full-stage-window-stacking.md#默认排序修订)。

头显待验。打开播放器选择文件，保持与正文重叠，拖标题横移并快速转头。选择窗应持续在主窗前方，停止移动后可直接点击文件列表，露出的主窗仍可选中。可在缩放恢复后检查附件仍在正文上方。切换其它窗口时保持所在窗口组的原有外部层序。

Debug、窗口规格源码编译和模块边界317任务通过，244项TODO和差异静态通过，已保留数据仅安装。单测和头显交互未执行。构建时将手势会话的两处旧关节录制调用接到工作区已有的手指伸展值接口，该接线仅做编译核对。


## 自由穹幕与无限多轨共用遮挡策略交付

2026-11-18用户要求无限多轨采用自由穹幕已认可的层级、遮挡、羽化和管理菜单行为。两模式由同一个模式属性选用局部层级，使用同一个ModelContainerPolicy及展开菜单呈现家族，成员焦点独立，收起条仅局部优先，展开菜单随焦点切换前景并沿现有遮罩流程渐退。多轨离场立即停用遮挡资格，入场沿原完成条件恢复。见[共用设计](../design/SPATIAL-SHELL.md#共用的管理窗口遮挡策略)。

Debug 组装、模块边界及窗口规格源码编译317任务通过，差异及244项TODO静态检查通过。以 --no-launch 保留数据仅安装成功。头显待用户手测，两模式分别检查成员与自由窗、收起条与外部窗、菜单与自由窗交替取焦及关闭羽化，在无限多轨额外检查切行过程。


## Full候选断流的共享根焦点修订

2026-11-18用户复验Full Linux内置输入法物理键盘两次后无法继续输入，再点击源窗恢复；原入口焦点修复仍未验收。已读现场现成input_method_flow聚合及精确SDK6.1.9/既有OTA ViewLink证据，未启动或注入重现。确认旧适配把V2附件的共享Stage根当独占根修改窗口标志；引擎已入队事件能够回复，汇总不足以定位每次具体抢焦点的语义附件，详见[分析§16](full-space-system-ime.md#16-full附件键盘能力与v2共享根修订)。

已将全部模型AttachmentPanel声明统一经过默认不接收键盘的能力适配，应用正文及真实编辑面板显式启用；非编辑对象阻断各自ComposeView子树聚焦，保持鼠标/射线点击；V2不写共享Stage的窗口标志，Legacy独立根保留NOT_FOCUSABLE。不再由栅格层逐附件更改根策略，Shared独立键盘语义保持。Debug、既有窗口规格源码编译及模块边界317任务通过，成功APK快照保留数据--no-launch仅安装退出码0。仅完成静态和交付，未启动应用/Guest、运行JVM/设备测试或Release，未提交/push。

待用户手动复验：Full Linux输入框启用入口，以物理键盘连续输入中文拼音、空格选词及退格，候选持续更新且不需重点击；英文持续输入；候选和入口出现/消失、点选候选和打开/关闭虚拟键盘不改变源目标；Host文件管理/翻译原生编辑仍可输入，Shared独立键盘仍可交互。实际运行未验证，不标故障已解决。


## 关闭附属翻译后恢复 Linux 输入法

2026-11-18 用户报告源应用原本能用内置输入法，侧栏打开翻译并聚焦其输入框后再从侧栏关闭，源应用仍收字符，但 Fcitx 与 Shift 中英文切换失效。源码确认翻译结束时输入控制器会同时清空复用同一 WindowId 的 Guest 焦点和编辑状态，Full 的源窗未发生逻辑切焦，Wayland 也无需为原输入框重发编辑启用。

公共控制器现在独立接收 Guest 焦点及编辑状态，Host 释放时只退役当前 Host 组合、按键及在途代际，继续用仍有效的 Guest 状态处理下一个按键。Debug、输入规格源码编译、模块边界及静态检查通过，已保留数据仅安装。新增规格源码覆盖恢复路由、Shift 配对、旧回复、敏感字段和真实失焦，尚未运行测试。用户手测原侧栏操作，关闭后直接输入拼音、按 Shift 切换后继续输入，确认无需重新点选源框。

## Shared 与 Full 贴图等比放大及固定分辨率

2026-11-18，用户在 Shared 和 Full 都观察到贴图外框拉宽或拉高后出现大片留白。静态确认两路旧呈现均独立调整外框宽高，图片以原比例居中，源 PNG 本身不随布局改变。Shared 以前重新布局原位图，Full 松手后按尺寸提交新的 Host 栅格，后者增加栅格像素时仍只从同一张原图采样。

按[有效设计](../design/SPATIAL-SHELL.md#window-aspect-and-render-resolution)及[实施 Plan](../progress/FULL-SCREENSHOT-PLAN.md#两种空间的贴图等比放大与固定分辨率)，两路独立贴图创建时注册正文比例与固定渲染像素。Shared 内容所有者调整尺寸后恢复 SDK 原生等比限制，透明边框按同比例计算，ImageView 固定为原图像素布局，整体变换到新视口。Full 拖角、无界及自由穹幕预览、布局和最终呈现共同约束比例，固定栅格像素沿真实 GPU 帧事务提交，并按新物理尺寸显示。分辨率跟随窗口的 Full Host 内容继续按实际目标重新绘制。现有贴图准入及 PNG 检查保持。

项目 BOM 为 6.1.9。中文资料索引分组为 6.2，已分别核对[中文窗口调整指南](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_调整-windowcontainer-的尺寸与材质背景.md)、[6.1.9 原生等比限制](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.resize/-container-resize-restriction/index.html)及[6.1.9 运行时限制更新](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-window-container-params-updater/index.html)。项目没有对应的知识选择器，未查询未对齐的知识库。

Debug 打包、模块边界及窗口规格源码编译通过，共 317 项任务。差异与 TODO 静态通过，已保留数据仅安装。未启动应用或执行测试。待用户启动后分别用宽图与高图复验两种空间的外框拖动、图片居中和放大观感，核对极窄图的平台尺寸边界、内容缩放与普通窗口原行为。


## 原生窗口与 Linux 窗口之间的输入交接

2026-11-18 用户反馈附属翻译关闭后的输入已恢复，但文件管理器打开且获得焦点后，点击回 Linux 仍无法用内置输入法，关闭文件管理器才恢复。用户另报文件管理路径栏无法输入，新建文件名弹窗能输入。只读已有 Shared 日志：12:08:28 与 12:08:31（UTC）Linux 的空间与 Android 焦点均重新取得，后续引擎汇总回到 active=true，received/applied 仍停在 14。该时间段表明输入链可能在引擎之前中断，日志没有证明 PICO 拦截了每个键，也不能代表 Full 同一操作的运行证据。

Shared 的内置输入和英文直通模式以 Android 窗口焦点及已有独立键盘租约为真实座席来源，PICO 空间回调继续驱动显示层级及系统输入法原路径。LinuxImeView 收到的实体键按下和释放在系统输入法之前走原 Activity 分发，消费后不再重复走正常分发。Full 先切换业务窗口焦点再清理原编辑器，后台编辑回调不能接管会话，当前 Linux 窗口可以接回 Stage 物理键盘。公共引擎按 Guest 路由和精确 Host 编辑会话分别接收按键，旧会话的释放不会改变新目标。此处未重现用户输入，也未采集按键内容。

路径栏和文件名弹窗分别使用 Compose BasicTextField 和 HostPcEditText。核对 [Compose Foundation 1.10.4 源码](https://dl.google.com/dl/android/maven2/androidx/compose/foundation/foundation-android/1.10.4/foundation-android-1.10.4-sources.jar) 中 TextFieldDecoratorModifier.startInputSession，关闭 showKeyboardOnFocus 也会推迟连接创建。路径字段改为在本地编辑模式下聚焦即启动连接，公共平台文本拦截器负责拦住系统键盘请求，保留字段原行为。接口依据见 [Android Compose 平台输入拦截](https://developer.android.com/reference/kotlin/androidx/compose/ui/platform/InterceptPlatformTextInput.composable) 与 [PICO 6.1.9 附件 API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)。

Debug 构建、相关规格源码编译、模块边界和静态检查通过，已保留数据仅安装。应用未启动，未执行规格或设备测试。待用户复验同开两个窗口，路径栏输入及前往，再点击回 Linux 连续拼音和 Shift 切换，来回切换时文件管理器保持打开。Shared 与 Full 分别记录真实结果。


## 文件管理器路径栏候选未显示

2026-11-18 用户确认路径栏已能输入，仍看不到候选。读取既有日志，12:25:12 到 12:25:13 UTC，Host 内置编辑会话活跃、已应用按键从 125 增至 129，候选数量为 7，候选帧请求仍为 61。这里只记录已有汇总，日志未标记具体字段。

源码中路径栏把焦点、布局、选区和滚动全部放在 SideEffect 中读取，字段更新不会因此调度负责发布锚点的组合。现在路径栏在组合中读取这些状态，提交后把实际光标矩形交给原 Host 编辑上下文。已有候选面板继续使用当前编辑会话和所属坐标。Compose 组合副作用与坐标转换依据见 [SideEffect](https://developer.android.com/develop/ui/compose/side-effects#sideeffect) 及 [LayoutCoordinates](https://developer.android.com/reference/kotlin/androidx/compose/ui/layout/LayoutCoordinates)。

Debug、窗口规格源码编译、模块边界和静态检查通过，已保留数据仅安装，应用未启动。路径栏的候选出现、跟随横向滚动和鼠标选词待头显复验。
