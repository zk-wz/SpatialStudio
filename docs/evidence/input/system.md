# 沉浸空间的系统输入

[文字输入、键盘与手势](README.md)

## Full Space系统输入可行性只读核对

2026-11-15，用户要求Full Space先分析并优先支持PICO系统输入法/普通键盘与全功能系统键盘。本轮只读getprop/pm path/pull核对当前PICO OS6.3.0和PicoIME1.2.8（versionCode1037055306），BOM仍6.1.9；只检查系统制品、SDK和源码，没有启动Stage、请求键盘、输入、截图、构建或安装。源码主动强制隐藏、SYSTEM临时转内置、应用内会话阻断系统请求；这些是临时产品策略，不是系统拒绝证据。

SDK标准输入链、PicoIME标准服务/提取文本及PC入口、固件独立IME容器/定位分支提供接入基础，但尚不能证明本工程Stage中两种键盘可见、回输及关闭可用。普通系统组合与TYPE=26全功能原始按键必须分开证明，不以Shared或Unity案例外推。详见[调研](../../research/input/system-ime/README.md)、[设计§1.2](../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)和[Plan§11](../../plans/input/ime/full.md#11-full-space系统输入优先切片)；按仓库流程在新实施会话先交原生最小Debug纵向路径，默认仅安装后交用户手测。无新增Full Gate或Release结论，无产品默认/系统设置/权限变更，Shared基线fb85d194保持。

## Full Space原生系统输入与全功能键盘静态交付

2026-11-15，用户在Full系统输入分析/设计/Plan后明确“进行实施”。范围为[设计§1.2](../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)及[Plan§11.1](../../plans/input/ime/full.md#111-原生最小切片实施)的Host原生最小纵向切片，Shared已确认基线fb85d194保持；当前目标PICO OS6.3.0/PicoIME1.2.8和工程BOM6.1.9沿前条只读核对，本轮不重新启动或做运行取证。

普通系统输入：Stage来源附件用同一个公共HostPlatformTextInput开放下游真实EditorInfo/InputConnection；HostTextInput保留编辑所有者而不绑定/过滤Fcitx，不改TYPE=26，不用应用候选冒充PICO候选。全功能模式：Stage持有单一HostPcKeyboardController，复用TYPE=26、keyCodeCommand、既有连接身份/实际焦点与PC按下释放校验；当前tick同步真实连接和IME可见状态，未用show请求标记展开。原生实际光标下沿8dp共用36dp按钮/20dp图形和候选浮层，展开卸载按钮，实际物理输入后抑制到重新点击放置光标/新编辑代际，虚拟PC键不触发。

Compose和HostPcEditText保留原字段正文、选区、布局、Go/Done/Enter及原验证；原生普通模式恢复软键盘请求。Full所属系统编辑会话在系统界面焦点交接期间保留逻辑编辑与光标，仍释放原始按键；真正字段失焦、目标/模式切换、卸载和Stage暂停/退出取消待打开请求、释放修饰键并退役旧连接。Shared保留原会话/焦点逻辑；没有放宽PC校验、增加能力门槛/权限或另建PICO源窗/Stage/Linux会话。Linux仍保留原HIDDEN和SYSTEM临时内置过渡路径，待原生显示/回输闭环确认后再迁移，未宣称全部Full目标已可用。

静态交付：assembleDebug、checkModuleBoundaries和spatial-window-host:compileDebugUnitTestKotlin通过（仅编译规格源码），定向spatial-ui-design-style检查0错误/1条既有警告，244项TODO及差异检查通过；使用项目内Debug APK快照，经install-linux.sh --configuration Debug --no-launch --apk安装成功，保留应用数据。构建/样式/安装日志分别在Git忽略的tmp/full-host-ime-build.log、tmp/full-host-ime-style.log、tmp/full-host-ime-install.log；安装后的临时APK副本清理，正式Debug产物保留。没有运行JVM/设备测试、启动应用或Guest、请求键盘、注入输入或截图；Release和完整Full Gate不在范围。

待用户手测：在Full文件管理器路径或创建/重命名字段，选择普通键盘+PICO系统输入，确认实际键盘/中文候选可见，选词、删除、确认返回原字段，收起后原窗口/选择保持；切全功能+英文，确认真实光标旁入口可打开真实PC布局，展开后图标消失，字母、Shift和退格作用于原字段，收起后入口恢复；可再切内置确认同一字段Fcitx候选与选词。物理键盘开始输入应隐藏入口，重新点击字段恢复，持续候选刷新不恢复。检查切字段/关闭子窗/返回Shared后旧输入和修饰键不残留。首先确认上述普通与全功能实际闭环，Linux专项尚待下一切片。

## Full Linux浏览器系统键盘未弹出反馈与定位

2026-11-16，用户反馈Full中未见PICO普通/全功能键盘或PICO候选，始终只有Linux内置候选；随后明确测试对象为浏览器，要求先适配浏览器这类Linux应用。此前原生最小切片没有覆盖此目标，不能把本次结果认作Host链路已测或平台拒绝；Full系统键盘仍未通过。

静态根因明确为Guest路径仍保留的三项应用策略：ImmersiveWorkspace固定HIDDEN并将SYSTEM传成BUILTIN，ChineseInputController全局setImmersive再次把SYSTEM转成BUILTIN，ModelImeEndpoint的appManaged标志令LinuxImeView不请求Android输入。ModelGuestCandidates只有内置候选，没有独立全功能打开入口；Scene.openKeyboard没有对应的Full Linux可见调用者。因此所测Linux路径确实无法请求所选系统键盘，不能用此结果判定PICO OS不支持。原生入口先有系统连接才创建编辑会话的潜在环节不属于本次已确认故障，暂不扩大修改。

本次按用户明确的Linux优先范围修复公共Guest输入，不按浏览器名称特判；恢复实际设置→现有LinuxImeView→系统输入链，撤除系统临时转内置，Full光标入口复用同一编辑代际和候选行，实际连接/可见与打开请求分别处理。继续静态/Debug/仅安装，不自行启动、复现、输入、截图或运行测试；普通系统输入与PC布局在Stage实际显示/回输仍待用户复验。

静态实施结果：Full Linux现按实际键盘模式与输入法配置，撤掉SYSTEM全局/Guest两层转换和appManaged禁止请求策略；不再通过旧soft布尔临时改键盘协议。原LinuxImeView连接保留存活、焦点、代际、协议及PC配对检查，新增连接日志仅含模式/输入法/输入类型等元数据，不记录正文。Stage窗口按模式设置软键盘自动显示策略并保持ADJUST_NOTHING，打开全功能仍需真实入口请求。已有Guest真实光标和候选ModelPanel共用ChineseCandidateRow，英文无候选时也显示打开按钮，不依赖系统先创建连接；实际连接与Insets可见后隐藏，物理输入抑制到再次点击/新代际。切目标先释放原PC键，暂停退役端点及请求，恢复按合成器已有编辑状态重建同一目标端点；没有改GPU、业务窗/Stage结构或新增Guest会话。

assembleDebug、checkModuleBoundaries、窗口规格源码编译、244项TODO、定向样式（0错误/0警告）和差异检查通过；最终Debug使用项目内APK快照保留数据--no-launch安装成功，临时APK副本随后清理。未启动应用/Guest、唤键盘、输入、截图或运行JVM/设备测试；未扩大Release/Gate状态。待用户在同一Full浏览器输入框先测普通键盘+PICO系统输入，检查键盘/系统候选与选词上屏，不应再被转成Fcitx；再测全功能+英文，检查真实光标旁图标、实际键盘显示、英文/Shift/退格和收起。最后可测全功能+内置，其中文候选按既有规则仍应是Fcitx；检查物理输入隐藏入口、重新点击恢复，以及切窗/暂停/返回Shared后无旧按键残留。浏览器上原故障尚待本版复验，原生链路未由本次反馈证明。

## Full系统候选再次失败与键盘能力划界

2026-11-16，用户反馈Full Linux浏览器修订后仍无PICO系统候选，提出候选可能依赖Shared窗口、若不可用应Full禁用，并询问自有入口唤系统键盘。此条记录系统候选的用户复验仍失败；本条没有新的全功能布局显示/回输通过或失败报告，不能外推其结果。

本轮静态核对工程BOM6.1.9、已有WorldSpace/framework制品及官方资料：系统光标携带容器/窗口token/图层实体，编辑附着与完整软键盘有不同呈现路径；当前Activity 1×1编辑端点不代表实际Linux GPU窗口锚点，是结构性缺口，尚无系统侧运行结果证明它为唯一根因。自有光标入口已存在，但仍只调用原Android showSoftInput；官方Unity空间/全局键盘说明独立路线存在，不能外推为Kotlin Stage已可调用。结论与产品建议见[调研§9](../../research/input/system-ime/platform.md#9-候选附着与独立系统键盘的重新划界)。

建议Full系统候选暂按未支持显式禁用、保留Shared偏好，Fcitx/英文继续；系统虚拟键盘先找到适用于现有Stage的独立接入链，再做实现与手测。这是本轮分析建议，未修改产品默认、设置或校验，未编译、安装或运行任何测试/探针；不将候选失败标成整个PICO平台Full受限，不扩大Release/Gate。

## Full禁用PICO输入法与指定固件键盘链路静态交付

2026-11-16，用户明确Full中PICO输入法直接置灰不可用、默认Fcitx5，并要求专门分析用户指定OTA能否不用PICO原图标、由自定义按钮唤键盘。实施按[统一输入设计§1.2](../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)和[Plan§11.4](../../plans/input/ime/full.md#114-full直接禁用pico输入法与指定固件键盘调研)，不再把灰显行为写为未执行建议。

设置中的PICO按钮已按Full状态禁用；WorkspaceSnapshot为每次Full会话持有默认Fcitx5拼音及可选英文/其他既有内置引擎，实际Provider与ChineseInputController均读取该来源。Full输入法选择不回写Shared输入法，退出恢复Shared、再次进入默认拼音；Full普通布局不再由Shared STANDARD联动强制回系统，直接物理键交Fcitx/英文，FULL仍保留原TYPE26协议。用户明确禁用对应唯一新增模式拒绝规则，Shared与其他现有校验保持；没有关闭Android全局输入法服务或增加权限。

指定ota-20261001的system.img为OS6.2.0/API36，PicoIME1.2.8静态链中，ComponentIME.onShowInputRequested/onEvaluateInputViewShown会进入HardKeyboardViewModel.setEvaluateInputViewShown，inputType25/26明确forceSoftKeyboardForPcInputType，不以前置点击原PICO悬浮图标为条件。原图标则直接调用同进程switchToSoftKeyboard，更新私有偏好；无需模仿点击或读取私有状态。PicoKeyboard包不是该标准IME入口，未导出主界面，公开OPEN_EDIT为物理快捷键配置；没有据该组件名建立伪唤起。完整方法、权限和版本边界见[专项分析§10](../../research/input/system-ime/platform.md#10-指定ota中自定义按钮唤系统键盘的静态结论)。

因此自定义按钮发标准TYPE26请求有明确固件路线依据；当前Full代码已有这类请求，剩余应查真实View/Window焦点、连接被系统接受和空间呈现，不把添加按钮或重复show参数当修好。固件OS6.2.0不能仅因IME版本名相同当作当前OS6.3.0字节证明；本轮不调用隐藏API、不执行固件、不申请特权或更改系统IME设置。

assembleDebug、checkModuleBoundaries、app/spatial-window-host的compileDebugUnitTestKotlin（仅源码编译）通过，定向样式0错误/20条页面collectAsState提示，通过差异与244项TODO检查。最终Debug保留数据仅安装成功，未启动应用/Guest、打字、截图、运行JVM/设备测试或键盘探针；临时APK及固件反编译材料在结论整理后精确清理。待用户手测Full设置直接灰显PICO、默认拼音及切英文的实际输入，返回Shared选择保持；系统虚拟键盘的Full可见/点击/回输仍未验证，Release及整体Gate不变。

## Full Linux自有PICO键盘入口静态交付

2026-11-16，用户明确Full选择PICO键盘且未隐藏入口时，点击输入框先显示自制图标，再点击图标展开键盘。按[设计§1.2](../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)和[Plan§11.5](../../plans/input/ime/full.md#115-full-linux显示入口后点击自有图标请求pico键盘)实施，首先覆盖用户指定Linux浏览器，不扩大原生普通入口范围。

Full的STANDARD/FULL均复用真实Guest光标辅助浮层，前者新增自有入口；Stage可呈现且当前编辑有真实光标时显示，不等待Android连接或窗口焦点才绘制按钮。点击沿原LinuxImeView请求系统键盘，实际连接与IME可见后隐藏；物理按下隐藏至重新放置光标，隐藏模式无图标且不自动show。Android焦点/附着/连接/编辑代际及PC配对校验继续用于真实请求和回输，Shared系统默认呈现策略保持。请求/就绪的INFO仅含元数据，不记录输入内容。

指定OS6.2.0/PicoIME1.2.8进一步确认25为Mac、26为Windows协议，Full显示入口与全功能均走既有26，不能把两个值解释为普通/全功能布局；分析与OS6.3.0未证明边界见[§11](../../research/input/system-ime/platform.md#11-full-linux自有入口与pc协议选择)。PICO输入法Full直接灰显、默认Fcitx以及英文选择保持，系统键盘仅作为按键输入设备。

最终assembleDebug、checkModuleBoundaries及spatial-window-host规格源码编译通过（317项Gradle任务），定向样式0错误/0警告，差异与TODO静态检查通过。通过项目安装入口保留数据--no-launch安装成功，未启动应用/Guest、运行JVM/设备测试、注入输入或截图；供给继续复用当前本地testing及既有环境清单。待用户在Full浏览器手测显示入口→点字段只见图标→点图标实际弹键盘→Fcitx/英文回输与展开隐藏，并复核隐藏入口及物理键盘抑制。没有把静态show路线或安装成功写成Full键盘可用，Release及整体Gate不提升。

## Full普通键盘与入口延迟修订静态交付

2026-11-16，用户复验上版Full Linux：选择普通PICO键盘却弹全功能；鼠标点字段不见入口，物理键盘打字后才与Fcitx候选一起出现。此前STANDARD也走26为实现错误；本次反馈证明该场景PC键盘实际可见，普通布局与正确入口行为仍未通过，不能把两种布局合并验收。按[设计§1.2](../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)与[Plan§11.6](../../plans/input/ime/full.md#116-普通键盘误用pc布局与入口延迟修订)修订。

普通选项恢复真实文本/数字/URI协议，仅FULL使用26；Full普通连接在点击入口后建立，收起或模式切换退役，没有使用全功能回退或伪造密码字段。编辑激活改Compose可观察，配置刷新不清已有光标，CompositorHost沿同目标快照补发，真正结束仍清理；入口不再依赖候选首次变化才刷新。物理输入抑制绑定Guest文本编辑会话，Android窗口焦点交接仍退役旧请求，却不能让同一字段重新显示入口；点击/新字段按原规则恢复。未新增拒绝规则或权限，旧焦点、连接、代际、长度及PC配对校验保持。

指定固件的KeyboardStyle明确普通ALPHA_NORMAL与PC_WIN/MAC不同；普通显示还取决于系统硬键盘配置及IME私有软硬偏好，ASCII提示也不保证中文组合旁路。完整方法、版本与未解决边界见[分析§12](../../research/input/system-ime/focus.md#12-普通键盘布局错误与入口延迟反馈)。不把协议修正宣称为已能在物理键盘共存时强制打开普通PICO键盘，也不以普通文字连接证明Fcitx/英文一致性。

最终assembleDebug、checkModuleBoundaries及spatial-window-host/compositor-host规格源码编译通过（319项Gradle任务），差异与TODO静态检查通过；保留数据--no-launch安装成功，供给仍用当前本地testing和既有清单。未启动/重启应用或Guest、唤键盘、运行JVM/设备测试、输入或截图。待用户手测：Full浏览器点字段即见入口、物理输入后只留候选且不因焦点变化恢复、再次点击恢复；普通选项不得弹PC布局，需单独确认普通键盘实际展开及Fcitx/英文回输，全功能选项仍为PC布局。原故障保持待验证，Shared与Release/Gate不提升。

## Full应用级输入端点与键盘交接静态交付

2026-11-16用户确认入口显示正确，普通PICO键盘仍一次未见、PC全功能偶弹后经常消失；明确要求审视系统Full准入和应用接收后转发Guest的整体输入链。入口故障的用户确认只覆盖及时性/显示，不提升普通布局或PC保持及回输。按[设计§1.2](../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)和[Plan§11.7](../../plans/input/ime/full.md#117-full应用级输入所有权与系统键盘交接审视)实施。

本次只读当前系统包与显示版本：OS6.3.0、PicoIME1.2.8/1037055306，包摘要3009692e137d…与指定OS6.2.0固件415fc475fde4…不同。以当前包静态核对ComponentIME、f7.f/f7.u和q8.l1，普通软键盘按独立系统空间UI/类型4设置，所查路径无宿主Stage禁用分支；普通显示仍受物理键盘及IME私有软硬偏好控制，只有25/26强制PC软布局，当前私有命令未见普通切软接口。Full一律禁止不能成立为本轮结论，普通实际可见及普通UID强制展开仍未证明；完整来源、方法与边界见[审视§13](../../research/input/system-ime/focus.md#13-full应用级ime所有权与突然消失审视)。未执行系统APK、修改系统设置或申请新权限。

原链已由Full Activity的Android输入连接承接再经CompositorHost/单Smithay路由，并未直接焦点绑定Linux进程；问题在于按Guest重建View、Stage失焦使PC连接需重启、Insets不可见反向hide/restart、输入设置反复写ALWAYS_HIDDEN、Guest切换无条件调用共享Activity令牌的Host关闭，以及ON_PAUSE立即销毁端点。本轮保留稳定Activity编辑View，目标变化先退役旧连接/释放旧按键再换路由；PC在同一Guest窗口的文本启停保持原始连接，普通文字仍受字段有效性约束。系统空间焦点交接保留有效连接，显示请求仍等真实Window焦点；Insets只观测，一次挂载UNCHANGED，Host只关闭自己所属目标，短暂停顿释放按键/手势而真实ON_STOP关闭。旧连接、编辑/目标代际、输入长度及PC配对校验保持，没有新准入、源PICO窗、循环重弹或额外Linux会话。

最终assembleDebug、checkModuleBoundaries及spatial-window-host/compositor-host规格源码编译通过（319项Gradle任务），定向样式0错误/0警告，差异与244项TODO静态检查通过；保留数据--no-launch安装成功，供给复用当前本地testing与既有清单。没有Agent启动/重启应用或Guest、点击键盘、注入输入、截图、运行JVM/设备测试；系统包读取只作为静态分析材料。待用户手测Full浏览器PC连续输入/收起再开/切Guest后的保持和正确回输、旧窗口不收新输入、退出或实际后台关闭；普通键盘单独观察实际展开及Fcitx/英文一致性，不能以PC可见代替。没有故障时刻运行日志证明唯一消失原因，原键盘故障保持待验证，Shared与Release/Gate不扩大。

## Full显式键盘请求单次交接静态交付

2026-11-16用户要求继续实施，核对上轮稳定Activity端点、Guest路由及关闭责任改动已在当前源码，本轮补齐[设计§1.2](../../design/input/UNIFIED-INPUT-METHOD.md#12-full-space输入与自有键盘)和[Plan§11.8](../../plans/input/ime/full.md#118-full显式打开请求在连接就绪后消费一次)的单次显示交接，不把已完成改动重复写成新建模块。

原Full点击在restartInput后先show、连接回调再show，pending直到可见才清，可让失败的旧请求在后续焦点变化再次执行。现Full每次点击推进请求代际，只在当前连接就绪、按原附着/焦点/身份及请求条件通过后，从统一出口发一次show并先消费该请求；连接就绪按已有needsRestart合同判断。普通字段结束、目标/模式变化和关闭取消旧请求，系统未展开时保留入口供新点击，观测不可见不重新触发。Shared保留原显示策略，PC配对、长度、真实字段和旧连接隔离保持，无新权限、准入规则、系统设置写入或循环重试；普通PICO物理键盘共存边界未因该请求修订而解除，机制见[§13.5](../../research/input/system-ime/focus.md#135-显式显示在连接就绪后消费一次)。

最终assembleDebug、checkModuleBoundaries及spatial-window-host/compositor-host规格源码编译通过（319项Gradle任务），包含待重启连接不show的补充检查；期间另一会话ShellTrack接口迁移造成整包编译失败，等待接口补齐后重新完成全量任务，未覆盖对方修改或绕过检查。差异与244项TODO静态检查通过，供给继续使用当前本地testing及既有清单。最终APK保留数据--no-launch安装；未启动应用或Guest、运行JVM/设备测试、注入输入或截图。待用户在Full浏览器复验点击一次打开、连续输入/切Guest保持、收起后不自行重弹、失败后可再次点击，以及普通模式不误弹PC。系统实际显示和原消失故障仍待验证，Shared及Release/Gate不扩大。

## Full键盘隐藏归属修订静态交付

2026-11-16用户再次反馈完全未见虚拟键盘。仅只读已有操作的应用日志、系统输入历史与Activity事件：普通及PC点击均已建立连接，系统show后约0.18秒hide，原始隐藏调用栈已滚出，不能宣称已确定唯一运行根因；事实与Android枚举依据见[分析§14](../../research/input/system-ime/focus.md#14-再次未见键盘已有操作的只读证据与关闭所有权)。未启动应用、注入输入或运行测试，未采集输入正文。

已修订Full键盘设置所有权：ImmersiveScene统一接收并发布模式/引擎，所有正文及附件仅读取，不再各自从HIDDEN初值驱动同一个Host控制器；Host只在当前Host窗口或真实Host编辑会话拥有输入时发hide，包含Guest附属翻译。Shared控制器默认作用域、身份/代际/焦点/PC配对校验保持。新增无正文INFO标记Linux主动隐藏原因、系统关闭当前连接及Host隐藏归属，不增加权限、自动重弹或准入校验；不把此静态缺陷认定为这次故障唯一运行原因。

最终Debug assemble、模块边界、窗口与合成器规格源码编译通过（319任务），244项TODO及diff空白静态检查通过；成功产物快照已按Debug --no-launch保留数据安装，安装退出码0，不自动启动。构建/安装日志在本轮忽略目录。待用户分别用Full Linux浏览器的普通PICO与全功能选项点击输入框和自有图标，确认实际弹出、保持及回输；若仍不弹，本版日志可区分应用显式hide、未拥有输入的Host尝试及系统连接关闭。Shared用户验收范围和Release/Gate不扩大。

## Full键盘瞬现与原生附件焦点切换只读分析

2026-11-16用户再次反馈普通不弹、全功能仅瞬现且不可用。本轮只读已有操作的应用日志、系统logcat/输入历史及当前OS6.3.0固件，未启动应用/Guest/键盘、注入、截图、运行测试、构建或安装。15:37:33系统接收TYPE26显示后，焦点从主Activity窗口切到同Activity的Sys2996原生附件，随后关闭原连接并启动TYPE0空会话，旧连接即使仍保留View也已失效；普通15:37:30亦有相同空会话替换。连接关闭前未见本应用主动hide诊断，前轮Host关闭修订不能写作本次故障已解决。

当前固件ViewAttachment真实Window类型2996、默认可聚焦，精确SDK6.1.9附件内容有独立Android宿主；Linux编辑端却挂Activity主根。具体语义附件与焦点变化的因果触发尚未关联，不猜测一定是候选/工具栏。全功能的实际瞬现只证明Full显示，稳定可点击/回输尚未成立；普通完整布局仍未确认，所查输入法/服务方法未发现Full一律拒绝，物理键盘下普通软硬选择另有约束。研究方法、完整时间线、官方合同及部分反编译限制见[研究§15](../../research/input/system-ime/focus.md#15-full键盘瞬现后的实际连接切换与支持边界)。原始日志只保留无正文元数据；临时系统APK/JAR与反编译材料精确清理，不入Git。

下一步以同Stage真实原生编辑附件分开验证普通/PC保持、键盘实际点击和原目标上屏，再决定Linux宿主迁移；这项基线未执行，Shared与Release/Gate维持原边界。本轮仅文档，TODO/差异静态检查通过不替代运行能力证据。

---

[前篇：共享空间的光标入口与键盘](caret.md) · [后篇：沉浸空间内置键盘与物理输入（1）](keyboard.md)
