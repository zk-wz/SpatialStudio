# 布局入口、选择与工作区实验（1）

[桌面引擎、窗口管理与导航](README.md)

## 三个窗口布局入口静态交付

2026-11-18 Full 空间桌面首页按顺序提供自由多窗、弧形穹幕、无限多轨三个等宽入口，聚焦窗口入口和占位提示已移除。标题复用原模式名称映射，布局标识、偏好和窗口事务沿用既有逻辑。见[实施Plan§41](../../plans/desktop/management/stacking.md#41-三个布局入口与模式命名)。

中英文资源、按钮顺序、SpatialUI 样式及 Debug 与模块边界检查通过，共315项 Gradle 任务。沿当前 Debug/testing 供给保留数据仅安装，APK 为99974890字节，SHA-256 为 `c697fe3bde6b75c794682da571d7205231819f021f6adfa65d8f70e3ea546f35`。应用未启动，实际界面待用户手测。Release 不在本轮范围。

## Full 窗口显示与视野外召回静态交付

2026-11-18按[产品设计](../../design/desktop/experience/navigation.md#full-窗口召回)和[实施Plan§40](../../plans/desktop/management/stacking.md#40-full-窗口显示与视野外召回)统一控制面板与窗口管理的显示及恢复入口。键盘原矩形舒适视锥提取为共同规则，普通窗口默认启用，视野边缘及之外以同一距离和缩放直接放到正前方，键盘使用前下方25°。自由窗由恢复事务在显露前提交位姿，无限多轨成员经所属轨道揭示，管理成员归属保留。控制面板取消翻译入口，业务窗侧边工具栏及快捷键可继续打开翻译。

通过 HTTPS 读取了 PICO 中文6.2索引及坐标空间转换页，项目复用官方6.1.9 Entity 的局部与世界坐标转换，与[既有键盘等距召回实现](../../research/input/spatial-keyboard-drag.md#首次距离与输入触发的等距召回)交叉核对。样式检查0错误0警告，Debug、窗口规格源码编译和模块边界共317项任务通过。沿当前 Debug/testing 供给保留数据仅安装，APK 为99909134字节，SHA-256 为 `08dd0dd7c76b5fbc1d12c9affc99507a9b2b2cf9315d7dd2cb22f41621185351`。资料为[PICO 中文索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)、[坐标空间转换](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间数学_坐标空间转换.md)和[6.1.9 Entity API](https://developer.picoxr.com/spatial-api/6.1.9/spatialpack/core/com.pico.spatial.core.ecs/-entity/index.html)。

应用未启动，规格仅编译。待用户手测视野内原地显示、将头转离后从控制面板显示、最小化后转头再恢复，并观察首个可见位置和呈现大小。再确认管理成员仍在所属布局、键盘召回仍在前下方、侧栏翻译可打开。Release 和设备 Gate 本轮未验证。

## Full 控制面板窗口选择区静态交付

2026-11-18用户报告 Full 控制面板勾选时列表被下移。静态确认计数行和列表内批量动作均在窗口条目前随选择插入。修订复用“空间桌面”选择窗口页的复选行、计数样式和按钮，列表下方按操作区实际高度预留空间，勾选后才放置操作控件，继续使用原工作台命令。见[产品设计§3.2](../../design/desktop/experience/navigation.md#32-窗口底栏与容器菜单操作入口)和[实施Plan§39](../../plans/desktop/management/stacking.md#39-full-控制面板窗口选择区)。

SpatialUI 样式检查0错误0警告，Debug 构建和模块边界检查通过，共315项任务。沿当前 Debug/testing 供给使用 `./scripts/install-linux.sh --configuration Debug --no-launch` 保留数据安装成功。构建 APK 为99805791字节，SHA-256 为 `30648bea4af3a20d2eef3bc0ddde0bdb074e9209ef35855fec8867a581af8fc0`。

头显运行待用户手测。进入 Full 控制面板的“窗口”页，勾选、取消末项和清除时对照原窗口行及底部快捷按钮位置。有长列表时滚到末尾再重复，确认最后一项能完整显示。在无限多轨下确认“加入当前工作区”显示于列表下方。Release 和设备 Gate 本轮未验证。

## 沉浸窗口管理中央容器静态交付

2026-11-15左右/层内居中/一格间距修订：用户实测左右反向、缩小高度贴顶及应用过疏。静态定位按钮仍按前后索引命名、正式/预览从层顶打包、留白仍包含已隐藏边角和空槽。现左右按内容运动纠正；真实内容/控件占用居中，正式/预览/实际落点同源；无界名义清距与可见格同源0.08m，剔除隐藏frame/corner与槽宽padding，观察方向仍防交叠，不改变其它模式默认间隔或层pitch。Debug、规格源码编译、模块边界、样式零错误/零警告及差异/链接/244项TODO静态检查通过，保留数据--no-launch安装成功；未启动、运行JVM/设备测试、注入或截图。左右旋转、缩小居中、同列/横向一格及松手/首帧连续性仍待用户实测，不提升Gate，见[Plan§14](../../plans/desktop/management/tracks.md#14-左右内容运动层内居中与一格间距)。

2026-11-15操作面板/常态操控修订：用户报告上移/下移相反，要求整理改操作、只留四方向及删除其余专用逻辑，并默认允许成员拖缩、取消选中常显边角。现操作独立0.46×0.18m附件仅四按钮，上移NEXT_CONTEXT/下移PREVIOUS_CONTEXT；arranging/overview和旧专用操作、Debug/快捷键/助手清理，菜单只保留参数与添加。成员frame/corner常态按原就绪/捕获/模态认证，管理窗只显示鼠标接近的一个角或抓取角，原草稿/网格/吸附/松手真实尺寸及Tiled预挂载候选保持。Debug、规格源码编译、模块边界、差异/链接/244项TODO静态检查通过，样式零错误、两项设置页原有提示，保留数据--no-launch安装成功。未启动、执行JVM/设备测试、输入注入或截图；方向、四按钮、默认拖缩、单角及真实首帧仍待用户复验，Gate不提升，见[Plan§13](../../plans/desktop/management/tracks.md#13-操作面板与常态直接操控)。

2026-11-15移出落点/焦点修订：用户实测退出窗跑远且未正对用户；静态确认走舒适视野左上扫描、参考方向固定且焦点返回离开窗。现局部退出按剩余实际显示包络求原侧外部位置，保留源高度/观察半径、自由尺寸/距离基线，一次朝向当前用户；旧自由窗只作占用，末成员按唯一空容器尺寸。Remove目标改为区域，真实就绪后归还成员输入，空态无假业务窗；容器前景组同时驱动draw/input/occlusion，明确自由焦点撤销，不写持久pin。Debug及7项相关新增规格源码、模块边界、差异/链接/TODO静态检查通过，保留数据--no-launch安装成功；未启动或运行JVM/设备测试、注入或截图。双窗左右移出、空态/高度/尺寸/当前用户朝向、层级与回到自由焦点均待用户复验，未提升设备Gate，详见[Plan§12](../../plans/desktop/management/tracks.md#12-移出落点与容器焦点修订)。

2026-11-15，用户明确要求普通点击无界左右成员不触发旋转，导航改为直白文字，标题栏统一到每窗下方并收放，置顶改移出且删除单窗管理入口。静态确认原memberConfirmed会排队Center，Select在整理时也生成居中计划；现删除点击导航队列/恢复/日志，无界选择为state-only，明确导航保留。成员使用普通底栏的完整几何、短柄GPU及原时间线，Remove按钮走原预检/Apply和真实首帧事务；专用单窗菜单、状态/挂载/组件分支、图标与无消费者资源删除，列高/聚焦包络同步。Debug、受影响规格源码编译、模块边界、定向样式零错误/零警告及244项TODO静态检查通过，保留数据--no-launch安装成功；未启动、执行JVM/设备测试或截图。正文/整理点击不转、明确导航、底栏收放与按钮命中、移出自由及末成员空态仍待用户手测，未提升Gate，见[Plan§11](../../plans/desktop/management/entry.md#11-无界点击与底部标题栏统一)。

2026-11-15用户继续反馈9m容器、窗口变得过小，明确要求远近属性复用普通窗口函数。静态确认此前中央参考scale=1，普通窗口实际使用`(.8*d+.1)`归一化曲线；现共享原函数，1.75m基准下9m比例约4.8667，中央参考同时携带深度/scale，局部投影眼距除以该比例。空态、菜单/整理、成员、预览/网格与输入变换同步，Tiled拖动换算局部增量，聚焦候选保留比例；自由移出读取独立自由基线。未改普通窗口曲线、Guest像素或网格跨度，见[Plan§10](../../plans/desktop/management/entry.md#10-普通窗口距离补偿关系接入)。用户问题与静态修订分别记录，未由Agent复现或采集画面，实际效果仍待原步骤手测。

该修订Debug打包、app/窗口规格源码编译、模块边界、差异、链接及244项TODO静态检查通过，已保留数据仅安装。新增五项规格只编译未运行；没有启动、Guest操作、输入注入、截图或动态量测，原9m可读性、菜单调距/命中及成员拖缩/移出交接待用户复验，Release及运行Gate不提升。

2026-11-15后续用户反馈容器可见但出现过近，明确先试9m。默认及区域预绑定位姿统一改为9m，设置/菜单/读取范围同步扩至0.9～9m；旧近距离偏好切换该基线，后续手动保存仍记忆。Debug、app/窗口规格源码编译、模块边界、差异及244项TODO静态校验通过，UI样式无错误、两项原有collectAsState提示；已保留数据仅安装，没有启动或执行测试，距离/观感及恢复待用户手测，Release不在范围。详情见[Plan§9](../../plans/desktop/management/entry.md#9-中央容器初始距离9米试用)，不据“容器可见”外推完整模式验收。

2026-11-15用户首次复测：未选择任何窗口，进入无界多窗并应用即闪退。只读既有crash缓冲确认19:11:30主线程异常`IllegalStateException: duplicate component instance: region-bar-1`，调用链为ShellRegionBar→rememberModelHostRaster→ModelHostRaster构造→ShellComponents.register；Agent没有启动或复现。静态核对发现区域容器和Host栅格以同一barKey重复注册，menuKey也存在同类冲突，影响首次创建聚合控制面而非仅零成员。原交付未通过运行验收，处理及复验状态见[Plan§8](../../plans/desktop/management/entry.md#8-零选应用闪退修订)。

本次修订删除区域容器的两份重复登记及无消费者的曝光/租约副本，实际Host栅格唯一负责bar/menu/empty注册与退役，原重复检查不变。Debug构建、模块边界、规格源码编译、差异及244项TODO静态检查通过；修订版已保留数据仅安装成功，没有自动启动或重放原操作，状态为修订待用户复验，Release仍不在范围。

2026-11-15，按用户已确认设计及“进行构建实施”要求完成[窗口管理重设计Plan](../../plans/desktop/management/README.md)：管理面板三模式首页、独立窗口选择、完整集合与增量添加分离、零成员中央容器、末成员离开仍保持模式、正常菜单仅参数/添加及整理中的导航/成员管理。区域以Stage中央原点及原环境入场眼高为基准，距离只沿中央轴调整；整体抓手的实体/碰撞/GPU租约与鼠标/远距/近手搬运链已删除，重定位动作、快捷键和Debug模式切换入口一并退役。自由窗口与成员原有拖缩、真实业务身份/会话及其它尺寸/输入/版本/首帧约束保持。

Debug打包、模块边界、受影响规格源码编译、定向UI样式（零错误零警告）、差异及244项TODO静态检查通过；APK静态扫描包含ShellModeControlsKt和ShellEmptyRegion新呈现。经项目安装器保留数据`--no-launch`安装成功，没有启动、Guest会话、窗口操作、注入、截图、JVM测试或探针。本轮未读取新固件build，平台基线仅复用最近6.3.0记录和锁定BOM6.1.9，不能当作本版运行证据；Release不在本轮范围，不提升DESK/ARCH/G0～G6。

待用户手动检查：默认自由及三个模式选项、选择取消/长列表/同模式重选、零选无界空容器→菜单添加首窗→关闭或移出末成员、切模式仅整合所选且原自由未选不动、头动/平移及成员焦点不移动中央根、参数/整理/导航可达。聚焦公共入口/归属已迁移，任务架、冻结交接、光学/物理手势、长稳和性能仍分别待验证，不能由本轮构建或安装认定完成。

## 沉浸工作区实验模块移除交付

2026-11-15，按用户要求删除工作台实验页面、Debug欢迎页快捷入口、沙盘几何/卡通面板/运动模拟及实例管理五个专用源码文件，移除对应中英文资源、专用捕获身份与回归用例，并从场景/工作区删除其焦点、手柄、拖动、返回键和生命周期分支；普通窗口及环境继续使用既有路径。

静态结果：`:app:assembleDebug`、`:spatial-window-host:compileDebugUnitTestKotlin`、`checkModuleBoundaries`通过，定向SpatialUI样式检查零错误零警告，TODO校验244项通过；源码无该模块符号引用，APK的154个DEX/资源/资产文件无其类名、入口或文案。94310556字节Debug APK经项目安装器保留数据`--no-launch`覆盖安装成功。未运行JVM测试、未启动应用或Guest、未注入输入或截图，Release及运行Gate未提升。

待用户手动进入沉浸模式确认工作台页面及普通窗口聚焦、拖动、缩放和返回；不清数据验证欢迎页，不追加实验模块用例。

## Shell整理用户反馈与主线整合交付

2026-11-14，Shell单工作区整理与第二轮换位/拆列、固定对角缩放、标题线框及局部网格的两次提交已push，用户本轮总体反馈基本符合预期；未逐项确认的手势、光学及Gate不据此补记通过。此前各节的构建、测试、安装和取证仅属于其原版本。

2026-11-14，按授权将`origin/master` 6297701合入`refactor/spatial-shell`。模型保持独立Entity根及实例身份，不创建平面窗口或Shell成员；实际Down/Up复用统一指针入口与点击分类，模型捕获按实例/指针进入`ShellInteraction`，窗口/区域/内容互斥，SDK拖动只推进已捕获模型。工作台保留当前桌面结构并增加Debug模型页；焦点变化不取消持有的整理手势，模型焦点不发Guest/IME事件。下载/Wine保留主线参数化、共享队列与补丁摘要合同，同时保留Shell诊断。

主机验证：`:app:assembleDebug`及`checkModuleBoundaries`通过，原生arm64 JNI导出43项通过。窗口模块652项首轮650项通过，两项失败分别暴露真实拆列边界优先级与重复成员夹具；修订后仅定向复跑两项通过。下载29项、目录88项、额外能力2项通过；包管理78项首轮两项旧摘要合同失败，环境97项首轮两项旧摘要合同失败，迁移合同并增加一项字体缓存边界后，分别定向复跑2项和3项通过，环境覆盖总计98项。不把此前634项结果冒充本版。245项TODO与本轮UI样式检查通过；实验接口通用扫描器不识别Gradle插件alias而误指向library manifest，已复用其校验函数核对实际消费app的实验开关为1，无新增实验接口。

Debug APK 96883069字节，经项目安装器保留数据`--no-launch`覆盖安装成功。本轮没有启动应用或Guest、注入输入、截图、创建沙盘或运行设备测试；仅证明构建、本地主机回归与安装，不证明模型/窗口跨目标隔离、物理手势、光学或长期性能通过。Release及G0～G6保持原边界，本次合并仅本地提交、未再次push。步骤入口与手动项见[当前进展](../../progress/progress.md)。

## 空间桌面二轮交互反馈与只读取证

2026-11-10 21点，用户继续手动测试Full Stage：拖动空间工作台后首次点击首页最近应用无响应，成功一次后后续可用；文件管理器先进入无界、终端再预览加入时，已有文件管理器未让位且出现重复灰色候选；选中终端后区域底条难以拖动，切回Host文件管理器后可拖；单排不同尺寸成员出现不同俯仰；管理菜单在右侧受邻窗遮挡、成员缺少直观边角尺寸入口。用户要求这轮只深入调研、修订设计并形成完整实施Plan，另授权经USB和Windows ADB读取现有日志；Agent没有重放操作、启动/停止应用、注入输入、截图、构建或安装。

只读Windows ADB确认当前应用进程存在，并读取已有私有结构化JSONL。当前进程记录在本地21:00:47.339首页ready、21:00:47.340沉浸切换completed，21:00:57.586开始Guest会话；不能据此证明首次失败的点击曾送达。21:03:04～21:10:10共13组Linux主键按下/抬起全部配对，排除了“这些已记录Linux点击普遍缺Up”的说法，但日志没有Host首次点击、区域抓取拒绝原因或捕获释放轨迹，仍不能证明原两种输入故障同因。21:02:51 Host准备1175×783、21:04:34 Linux准备1566×951、21:10:23 Host准备1790×783均记录accepted与PREVIEW；accepted不代表首帧或转换成功。

采集时logcat的约21:17:39短窗口持续出现SDK `Entity ConvertPositionTo`及`TriangleHitInfo: The object is invalid`，记录与用户原失败时刻不重合，不能直接认定是首次点击/底条故障根因，也不以压制日志修复输入。未重新读取安装包摘要、系统build或完整性能数据；SDK以工程BOM6.1.9为准，目标系统沿既有6.3.0记录，不补造当前固件或APK身份核验。

正式交互合同与逐文件静态调查、根因证据等级、实施顺序及用户手测矩阵见[二轮可用性Plan](../../plans/desktop/usability/README.md)。本轮只完成文档设计，不标输入、光学、动画、尺寸或性能通过；Release、G0～G6和已有阶段退出边界不变。临时导出仅存项目忽略的tmp，不记录输入正文、眼手位姿或业务文件内容。

同一既有JSONL的IME生命周期还记录该Linux窗在21:01:01～21:10:10多次`connection purpose=13`、`cursor-target`及`cursor-anchor windowFocus=true`；这证明该窗有文本输入链路活动，但没有与区域拒绝逐操作关联，不证明当时正在组合或软键盘可见。`editor-ready accepted=false`不能解读为正文GPU未就绪；本轮未为此追加现场操作或重采。

静态终审另确认`controlPointer`的非拖动窗口控制Up只清controlPress，而同分支区域Up会finish捕获，窗口捕获依赖受handled分支约束的Final兜底；这是需补齐的原路终态缺口，尚不能据此断言用户首击现场就是租期残留。纯导航计划当前还把未变尺寸的正文一并置为preparing，新点击居中需在保留真实帧认证的前提下拆开纯位姿与内容准备，避免新增连续点击路径吞输入；本轮均未改代码或重放。

同日按[二轮Plan](../../plans/desktop/usability/README.md)完成代码实施：上述两处缺口已修（控制Up按原指针/窗口结束捕获；同尺寸纯视口变化不再生成正文准备集合），另实施区域位姿门拆分、抓手自身就绪、确认点击居中、真实成员让位、底栏与下方菜单、区域三面拆分、直立投影、统一首次尺寸、连续边角草稿与眼动阻尼。`:app:assembleDebug`、`checkModuleBoundaries`、窗口host主源码与单测源码编译通过；APK 96125069字节，SHA-256 `cae669c5…`，经既有Windows ADB桥保留数据不启动安装。未运行JVM测试、未启动应用、未注入输入或截图；实体pinch、光学直立、菜单可读性、拖角手感、眼动缓动及首次点击仍待用户手测，不因构建/安装提升Gate。

用户随后复测：文件管理器在前时点击后面的首页无反应，拖动首页后可点；打开Firefox、无界预览后点应用即闪退。只读crash缓冲确认`FATAL EXCEPTION: main`（PID10302，22:21:00.965）为`java.lang.IllegalStateException: duplicate component instance: region-bar-1`，栈顶`ShellComponents.register`←`ModelHostRaster.<init>`←`ShellRegionBar`；崩溃前750ms刚记录Firefox加入的`desktop_content_preparation`（1566×1231），与模式提交后区域底栏首次组合一致。原因是新区域底栏/菜单组件键与Host raster自注册键同名，已改`region-bar-component-*`/`region-menu-component-*`。

首页点击在现有JSONL中没有`input_rejected`，未走到raster/捕获拒绝；`ModelHostedSurface`的手势以`blocked`为key，正文就绪/模态/resize阶段变化会重启手势并取消刚按下的点击。现手势key只保留`(scene, window.id)`，`blocked`逐事件读取；被该门消费时记录`host_body_blocked`（modal/phase/ready/visible），并补`content_capture_busy`、`content_surface_unattached`。首页原故障仍待用户复现一次由日志确认，不标已解决。修复后Debug/模块边界/单测源码编译通过，APK 96126701字节、SHA-256 `0b8990dc…`，保留数据不启动安装；未运行测试或设备操作。

## 工作区剩余改动归纳与Debug交付

2026-11-04，用户要求将剩余未提交修改统一归纳、构建并提交。本轮覆盖Full场景目录/选择/缓存及首次眼高定位，共享资源缓存、初始化更新确认与十秒清理确认，261103升级排除补丁及场景发布工具；已有Full显示/输入、原生运动和渲染对照提交保留。系统沉浸度对纯Stage窗口的选择性显示问题仍开放，停止的Volume诊断只保留源码与依据，不作为产品实现或本轮部署对象。

普通Debug的assembleDebug、checkModuleBoundaries及app/spatial-window-host/artifact-download规格源码编译通过，规格仅编译未执行；220项TODO、Python/Bash/JSON/XML语法和改动空白检查通过。APK中的八场景目录与versions/spatial-environments.json一致，未携带Bundle、rootfs或补丁归档；普通APK保持元数据供给，不制作、下载或重发已发布成品。

交付APK为87684614字节，SHA-256为76efa0b4698aa1c71666c1d569151e2935e7b88dc3310f4a39d6272a01d6f435；通过install-linux.sh --configuration Debug --apk指定项目内固定快照并带--no-launch保留数据安装成功。未启动应用、初始化Guest、开窗、注入输入、采集画面/运行日志或执行主机/设备测试；运行效果及性能Gate待用户手动确认，Android Release不在本轮范围。

用户手动检查Full场景选择、换景后的固定高度和退出；文件权限返回后缓存区域、开关与占用/清理；已有环境更新确认、“稍后”和十秒清理确认，拒绝/取消不应执行更新或删除。不得为本轮验收清空现有Linux环境；独立初始化验证包此前记录继续有效，但本轮仅部署主应用。

整理时将旧程序生成的GLB/PNG和固定官方IBL移入被忽略的downloads/full-stage-procedural-demo，保留生成脚本、固定来源/摘要及归属声明；不提交二进制下载缓存。libandroid-shmem工作区与仓库已有0001补丁在临时副本展开后的内容逐字一致，按上游约定保留已应用补丁，不向submodule提交或更改gitlink。

---

[后篇：布局入口、选择与工作区实验（2）](workspaces-2.md)
