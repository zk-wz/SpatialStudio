# Full Space系统输入法与键盘可行性

> 路线已替代：2026-11-16用户要求自有平面键盘，当前实现以[自有键盘设计](../design/SPATIAL-KEYBOARD.md)为准，以下系统键盘调查保留为历史证据，不继续作为Full显示/回输主路线。

> 当前结论更新见§15：全功能有瞬时呈现证据，但系统在切到同Activity原生附件后关闭连接并启动TYPE0空会话，稳定回输未成立；普通完整布局仍未确认。前几轮静态交付不等于平台可用性已确认。

> 历史反馈（2026-11-16）：用户在Full Linux选择普通PICO键盘，实际弹出全功能键盘；点击输入框不立即显示入口，物理键盘输入后入口才与Fcitx候选一起出现。§11将STANDARD也接TYPE26的实现不符合普通键盘语义，不能据此宣称已适配。当前分别调查普通布局的真实连接/唤起条件、Guest编辑与光标状态的Compose订阅，以及物理输入后不应恢复入口的问题；原故障尚未复验通过。

> 后续反馈（2026-11-16）：用户确认入口图标已正确，普通PICO键盘仍一次未弹，全功能偶尔可弹但会突然消失。用户要求审视Full应用级IME焦点与Guest窗口转发的整体流程，当前调查系统Full准入、端点所有权、窗口焦点交接、IME可见观测与主动隐藏、Guest编辑启停及Activity生命周期；不把入口通过扩大为键盘通过。

> 2026-11-15；用户要求Full Space优先分析并支持PICO系统输入法、普通系统键盘和全功能键盘。Shared验收基线为fb85d194。本轮只有源码、文档、制品及只读设备核对，未启动Stage、唤起键盘、输入、截图或运行测试。

## 1. 结论与证据层级

当前用户在解除Guest屏蔽后仍未看到Full Linux浏览器的PICO系统候选，故本工程该能力仍未支持；不能宣称标准输入连接已接通就等于系统空间呈现可用，也不能据此判定PICO平台全部Full场景均不支持。最新静态复核发现光标还依赖系统空间容器/窗口及图层实体锚点，现有Activity 1×1编辑View没有表达Linux GPU窗的这套关联；详见§9。系统虚拟键盘按独立能力调查，自绘入口可以复用，但系统唤起及回输仍需适用于当前Stage的链路，不能继续靠同一showSoftInput请求反复试交付。

|对象|已知证据|尚未证明|
|---|---|---|
|PICO系统中文输入法|当前设备PicoIME继承标准输入法服务，包含真实编辑连接、预编辑/提交及提取文本处理；Shared已用户验收|当前应用Stage中的系统候选/组合、真实原编辑器上屏及关闭恢复|
|PICO普通虚拟键盘|SDK6.1.9的Compose输入服务仍调用Android标准键盘显示/隐藏及光标更新；系统有独立输入法容器及软/硬键盘样式处理|本工程Stage目标实际显示、点击命中及完整返回连接|
|系统全功能虚拟键盘|Shared的TYPE=26和keyCodeCommand按下/释放协议已有既有真机与用户确认；当前PicoIME仍有此布局/协议入口|Stage中该布局是否真实显示、是否保留同一PC回调和按下/释放，以及收起/切目标|
|PICO或第三方物理键盘|与虚拟键盘呈现分开，经Android真实键盘事件投递；官方键盘追踪只是位姿/状态能力|不能用追踪或物理按键证据替代系统虚拟布局/候选的Full可见性|

全功能键盘是按键布局/传输方式，不等于PICO拼音引擎。TYPE=26原始按键路径继续由Fcitx或英文接收，不能据此保证PICO中文组合；普通系统输入法使用自己的文字连接，两条路径不能同时消费同一次输入。本文将用户的“全系统键盘”按此前全功能系统虚拟键盘理解；实体PICO键盘另列，不与系统虚拟界面混淆。

## 2. 首次调研时的主动屏蔽点

工程锁定Spatial BOM6.1.9，声明在SpatialStudio/gradle/libs.versions.toml。项目没有.pico-env.json，不把全局知识选择器当作本项目语料证明。

ImmersiveWorkspace进入Stage后调用setImmersive(true)，把系统选项临时变成内置；同时将实际键盘模式固定为HIDDEN、soft=false。ModelImeEndpoint把LinuxImeView标为appManaged，LinuxImeView.offerIme因此直接退出，不建立系统焦点或发出显示请求。Host的ModelEditorContent拦截平台文本会话，仅持有应用内真实编辑连接后挂起，不调用下游系统输入启动；原生编辑器也按该所属关系关闭系统文字入口。以上是首次调研时的产品临时策略，而非目标固件拒绝IME的已验证事实；这些Guest屏蔽已在§8撤除，不能继续用于解释用户最新反馈。

现有Scene.openKeyboard最终只调用Linux端点，且没有完成全功能模式在Stage编辑目标与实际入口之间的接通；不能只撤掉一个return，就认为Host和Guest、普通布局和PC布局已一同支持。还需统一当前编辑端点、系统连接、实际键盘可见状态、目标切换和旧回调退役。

## 3. 官方资料核对

已尝试官方中文llms.txt及直接相关中文页面，部分返回不可用或仅站点外壳；已有中文索引是6.2分组，不将其示例当作当前6.1.9契约。精确版本[TextField](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-text-field.html)说明标准编辑、选区及IME组合接口，但未明确保证本工程自定义Stage附件的系统键盘链路。公开[空间容器与空间状态](https://developer.picoxr.com/document/spatial-sdk/learn-about-spatial-containers-and-space-states/)只说明Stage独占空间及普通外部窗口隐藏，不能将普通应用窗口规则直接套到系统IME容器。

[Unity System Keyboard](https://developer.picoxr.com/document/unity/system-keyboard/)提供Unity的系统键盘和焦点交接说明，属于不同运行时，不能据此宣称Kotlin Stage已通过。Android[InputMethodManager](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager)的showSoftInput请求返回值也不等于键盘实际可见或文本已回到原编辑器，必须分别观察。

官方键盘追踪接口处理实体键盘/触摸板位姿，不是系统虚拟键盘的打开API，不能用它替换输入法接入。本轮不升级Spatial SDK、引擎、固件或输入法，不尝试额外系统权限或改系统默认IME。

## 4. 只读目标与制品核对

经scripts/adb-linux.sh只读getprop得到当前PICO OS6.3.0；pm path及pull读取系统PicoIME，包名com.bytedance.pico.inputmethod，版本1.2.8、versionCode1037055306、compileSdk35/minSdk34。只读提取和解析没有启动输入法服务或改变系统设置。版本信息不替代Stage运行证明；未记录设备标识、输入正文或私有文件正文。

当前PicoIME的PicoIME.onStartInput/onStartInputView委托标准输入服务，保留提取文本和PC样式处理；精确SDK6.1.9的InputMethodManagerImpl使用Android输入服务和SoftwareKeyboardControllerCompat，未发现该层面统一禁止Stage的依据。既有固件WorldSpace的InputMethodHelper按style/targetToken交接软/硬键盘并通过独立InputMethodInfo/KeyboardTransformComponent计算位置；这些静态分支只证明存在系统呈现/定位架构，不能证明本次Stage调用被系统接受、界面可见或可输入。

REA的Android工具因未配置调用方JADX后端返回capability_unavailable；未安装或修改工具配置，转用既有Android dexdump、aapt2、javap和项目内已有固件解析文本作有界静态核对。临时系统APK、DEX和SDK副本在记录独立结论后清理，不入Git，不将反编译代码复制进产品。

## 5. 工具环境记录与执行边界

pico-env-doctor只读概览为CLI0.6.1(public)、插件pico-spatial-agentic-tools@0.6.1(configured)、SDK no-project/version=null、PICO development knowledge6.1、Emulator=null、Editor=null；手工读取实际工程BOM仍为6.1.9。该CLI从仓库外层识别不到嵌套Gradle工程，且其独立配置没有PICO_HOME/Android SDK记录，doctor结果FAILED；这不推翻本工程既有全局工具链、Debug构建及安装事实。知识数据路径未检查，未查询知识图，也未运行setup/update/fix或安装Editor/Emulator。

本轮没有新的设备运行证据。下一实施会话默认完成静态修改、Debug及--no-launch安装后交用户手测；若用户另行明确授权Agent测试，按scripts/AGENTS.md预算执行同一自有Stage内的最小用例，不碰用户业务窗口。

## 6. 最小可观察证明与停止线

先保留同一个Stage，在一个自有原生编辑框中验证普通PICO键盘：真实输入连接成立、系统界面在Full实际可见、用户键入与选词返回原字段、收起后原字段/Stage保持。再验证全功能布局：真实布局可见，普通键及一个修饰/功能键的按下/释放由原PC链路到同一目标，关闭/切焦点释放旧键。按原用户默认由用户手动完成，不能用show请求成功、Insets单点、存在连接、物理键盘可用或Shared通过代替。

Host最小闭环通过后再迁移Linux目标与编辑子窗，最终检查原目标切换、关闭、取消及Shared返回。若系统明确拒绝或无法在真实目标显示，保留具体错误/所选模式与结果，不隐式改为Fcitx或伪造键盘展开；转为受限并停止该系统范围，不重建Stage、伪造PICO源窗口、申请系统签名或以自绘键盘冒充支持。不能仅据未弹出或超时就认定平台不支持。

## 7. 原生最小切片代码交付

2026-11-15，用户授权实施后，ModelEditorContent按当前偏好向公共HostPlatformTextInput开放普通系统会话，原生系统编辑不再进入Fcitx；全功能会话由Stage唯一HostPcKeyboardController复用TYPE=26/PC协议。真实原生/Compose编辑器保留正文、选择和编辑动作，真实光标提供打开入口，连接且实际可见后隐藏；物理输入抑制入口、重新点击恢复。当前Linux的强制隐藏/系统临时内置仍留在Guest过渡路径，未将Host接通宣称为全部Full适配。

原始PC校验未放宽，焦点交接仅保留Stage所属的存活系统编辑会话；切字段/目标、暂停、模式变化及退出仍配对释放和退役。Debug与静态检查/仅安装及手测范围见[交付记录](device-validation-phase6.md#full-space原生系统输入与全功能键盘静态交付)。没有新的键盘运行证据，§1/§6的显示/提交/关闭证明仍待用户手动完成。

## 8. Full Linux浏览器反馈与路径修复

2026-11-16，用户确认上轮未弹PICO/全功能键盘、只有内置候选的测试目标是Linux浏览器，明确先适配此类Linux应用。此前Host最小切片没有覆盖该对象，不能据本次结果认定Host已复验或系统拒绝Full输入；实施顺序按用户要求转为Linux优先。

本轮撤去ImmersiveWorkspace的固定HIDDEN和SYSTEM转BUILTIN、ChineseInputController的全局沉浸转换，以及只服务于旧Stage策略的LinuxImeView.appManaged禁止请求标记。Guest仍使用原LinuxImeView与单合成器，普通系统按当前mode发真实请求，FULL继续TYPE=26/keyCodeCommand，内置/英文按实际偏好分流；既有存活、焦点、代际、PC协议和校验保持。Full Linux真实光标的已有候选面板补共用打开按钮，无候选也可显示，实际连接且IME可见后隐藏，物理输入后抑制到新光标点击/编辑代际；现有Stage tick只同步真实Insets，不增加时钟或伪展开。

切目标先配对释放旧PC键，暂停退役编辑View及请求，恢复按同一Guest状态重建编辑端点，不重建Stage或另开PICO源窗。普通模式只由系统绘制PICO候选；不将Fcitx候选重命名或重画成系统UI。SDK仍6.1.9，中文llms入口本轮不可用，精确版本TextField及官方空间状态文档仍不承诺本工程实际Stage显示；§6的运行证明继续待用户。Debug/静态和仅安装结果见[Full Linux反馈与定位](device-validation-phase6.md#full-linux浏览器系统键盘未弹出反馈与定位)。

## 9. 候选附着与独立系统键盘的重新划界

2026-11-16，用户反馈Full Linux路径修订后仍看不到PICO系统候选，提出其可能依赖Shared窗口、若不能使用则Full应禁用系统输入法，并询问自有光标入口点击弹系统键盘是否可行。本轮只做资料、工程和既有固件制品的静态核对；未改产品代码、构建、安装、启动或测试。

### 9.1 候选依赖的是系统空间编辑锚点

既有pico-ext-framework制品的SpaceInputMethodManagerImpl.adjustCursorAnchorInfo会补充CursorAnchorLayerId、CursorAnchorWindowToken、CursorWindowSize、CursorContainerId、IsNormalWindow和RelativeLayerEntityId，后者来自真实SurfaceControl关联实体；其中还区分isViewAttachment/isExtensionWindow。WorldSpace的InputMethodHelper在STYLE_HARD_KEYBOARD路径按targetToken设置DynamicAttachableTargetSlotComponent、计算附着变换，在STYLE_SOFT_KEYBOARD路径清除该附着并显示独立键盘容器。此静态事实支持“编辑附着浮层与完整软键盘是不同呈现路径”；HARD样式与用户具体所见候选的逐层运行对应未采集，不仅凭命名补造证明。

当前ModelImeEndpoint给Linux挂的是Activity根中的1×1 LinuxImeView；浏览器正文由独立GPU网格/Surface呈现，所报告的Android窗口和图层实体不是该浏览器空间网格的真实编辑锚点。结合用户仍无候选的反馈，空间锚点缺口是明确的结构性待解项；但尚未采集本次请求的实际系统拒绝/附着结果，不能把它单独写成已证明的唯一根因。框架会处理ViewAttachment，说明问题不能简单概括为“Full绝不允许系统候选”或“只有Shared状态可用”。

### 9.2 自绘入口可以承载请求，不能创造系统能力

Full Linux现有代码已具备真实光标旁的CursorKeyboardControl，点击最终仍走LinuxImeView.openFullKeyboard→InputMethodManager.showSoftInput；因此建议中的自有入口并非完全缺失，缺口在其后的系统空间宿主/调用链。Android[InputMethodManager](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,%20int))明确要求View与所属Window均有焦点，返回true只说明请求发给系统，不证明界面显示；入口点击本身不会补出空间容器或正确图层关联。

PICO官方[交互示例](https://developer-cn.picoxr.com/document/unity/pico-interaction-sample/)明确列出UnitySpatialKeyboard场景的空间键盘和全局键盘，[系统键盘](https://developer.picoxr.com/document/unity/system-keyboard/)描述VR输入框点击唤键盘并说明应用会失去输入焦点。该证据说明系统有独立VR键盘路线，不能据Shared候选附着失败一并否定；它属于Unity Integration，不能直接当作本工程Spatial SDK6.1.9的可调用接口。当前精确SDK制品没有找到可直接引用的独立全局键盘公开入口，本项目也没有匹配的.pico-env.json；本轮未查询知识图，不将全局知识选择器当作6.1.9接口依据。中文llms入口不可用、直接页面部分仅外壳，以上官方正文采用搜索索引可读内容并保留该限制。

### 9.3 产品与下一步建议

建议当前产品把Full Linux的PICO系统候选能力按暂未支持处理，Full设置显式不可用并说明原因；保留用户Shared偏好，Full使用Fcitx/英文，退出后恢复Shared选择。这是本轮建议，尚未修改设置或自动切换实现，不写成已执行决定或平台永久能力缺失。系统虚拟键盘独立维护：真实输入框→自有图标→适用于当前Stage的系统键盘入口→同一Guest输入目标，PC键仍由Fcitx/英文处理，PICO候选不作为该路径前置条件。

调查停止线改为先取得“无需额外PICO业务源窗、可供普通应用使用的Full系统键盘接入链及精确版本依据”；得到后再做有界Debug实现与用户手测，不继续只改showSoftInput参数/重复图标后发布。真正显示、点击交互、回输以及失焦/收起恢复必须分别证明，未获当轮测试授权仍默认仅安装交用户操作。当前尚不能承诺该系统键盘在本工程Stage中可弹，也不据接口未找到宣称平台不存在该能力。

## 10. 指定OTA中自定义按钮唤系统键盘的静态结论

2026-11-16，用户明确要求Full下PICO输入法直接置灰不可选、默认Fcitx5，并指定ota-20261001提取目录，要求专门分析不使用PICO原虚拟键盘图标、由自定义按钮触发弹出的方式。该要求已取代§9.3的待定建议；Full输入法策略已实施，系统键盘研究结论如下，不再把“上轮尚未找到接口”表述成“不能自定义按钮触发”。

### 10.1 来源、版本与方法

只读检查用户指定提取目录的system.img，复用既有dump.erofs抽取PicoIME/PicoKeyboard，读取二进制AndroidManifest及DEX；使用用户已有JADX1.5.6 JAR、全局Linux JDK/Android aapt2/dexdump做有界反编译与调用交叉核对，未执行APK或固件代码、安装系统组件、改固件或全局工具配置。REA Android提供器仍未配置其专用JADX MCP JAR，返回capability_unavailable；直接复用已有CLI，无工具修复或下载。反编译材料只在Git忽略的临时目录，结论整理后精确清理，不把上游代码复制入库。

该OTA的build.prop为Android16/API36、PICO OS6.2.0、incremental20260929123621；PicoIME版本1.2.8。它不是上一轮只读识别的当前设备OS6.3.0，因此以下是指定固件的静态证据，不能仅因IME版本名相同宣称本机当前字节及全部行为一致。本工程仍Spatial BOM6.1.9，未升级SDK。

### 10.2 找到不依赖PICO原图标的完整键盘分支

在PicoIME中，ComponentIME.onShowInputRequested通过onEvaluateInputViewShown决定显示；除暂态空输入会话等既有边界外，该评估会调用HardKeyboardViewModel.setEvaluateInputViewShown（DEX类e7.q.V0）。后者明确检查EditorInfo.inputType为25或26，并执行forceSoftKeyboardForPcInputType：将目标设为完整软键盘、更新硬/软布局状态；即使检测到物理键盘，也不要求先点击硬键盘候选栏的圆形入口。onEvaluateInputViewShown正常路径返回true，再沿标准InputMethodService显示链处理。此分支没有要求原图标已被点击的前置条件。

因此确有普通应用可发起的路线：应用自绘按钮→当前有焦点的真实Android编辑View→系统建立TYPE=26 InputConnection→InputMethodManager.showSoftInput→PicoIME选择完整PC软键盘→原连接接收keyCodeCommand。客户端不需取得BIND_INPUT_METHOD；该权限约束的是谁能直接绑定输入法服务，普通客户端由Android系统代管。当前Shared的TYPE=26/PC按下释放已有用户验收，固件再次提供该模式独立于PICO原图标的静态依据。这个结论是“原图标不是必需条件”，不是“当前Full Stage已实测弹出”。

现有Full代码其实已使用TYPE=26和showSoftInput，但编辑端点仅是Activity根中的1×1 View。故剩余问题应定位在Full请求的真实View/Window焦点、系统是否创建并接收该连接，以及PICO的系统空间宿主/呈现，而不是重新实现另一枚按钮或把TYPE=26重复当作新修复。尚未采集这些运行事实，不能据静态分支独自宣称当前Full已可显示。

### 10.3 原PICO图标与其他组件为何不是独立客户端接口

PicoIME的HardKeyboardBubble（DEX k7.p.l/m）按钮直接调用同进程HardKeyboardViewModel.switchToSoftKeyboard（e7.q.p），更新硬/软布局状态并写输入法自己的pref_key_is_show_hardKeyboard。这是输入法内部回调，不是要求宿主点击的公共协议；TYPE=26的强制软布局分支可以避开此依赖。ComponentIME.showInputWindow另由其按键处理触发，内部requestShowSelf也不是普通宿主可直接调用的对象方法。

已核查PicoIME manifest、动态ReceiverManager及onAppPrivateCommand：公开私有命令处理为语音控制，相关广播/提供器多有签名或系统权限，未发现独立公开的“替原圆形图标点击”IPC。不能据名称拼接未实现的命令，也不需要为正确TYPE=26标准路径增加权限。

PicoKeyboard是另一个包com.picoxr.picokeyboard。KeyboardSilkActivity/KeyboardExtendActivity未导出；导出的OPEN_EDIT/KeyboardExtEditActivity读取keyboard_target_app_id并进入键盘快捷键配置，不是向当前Linux输入框投递文字的虚拟键盘入口。应用还初始化物理键盘/外设ConfigService并使用系统输入权限，不能把该包名或其配置Activity冒充可供普通应用唤虚拟键盘的API。

### 10.4 本轮产品实施与未证明项

已按用户明确要求在Full设置直接禁用PICO输入法按钮，默认选中Fcitx5拼音。WorkspaceSnapshot持有本次Full选择及内置引擎ID，设置高亮、Provider实际模式及ChineseInputController均消费同一来源；可切英文/其他既有内置引擎，不回写Shared输入法偏好；退出恢复Shared，下次进入Full默认拼音。Full普通键盘偏好不再把内置/英文强制回PICO，非PC模式直接走物理键/Fcitx，PC模式仍保留原系统键盘连接协议。用户明确的Full禁选是本轮新增模式限制的依据，其余已有校验保留。

Debug assemble、模块边界、app/窗口规格源码编译及定向样式检查通过，已保留数据仅安装，未启动或测试；实际灰态、默认Fcitx、切英文及Shared选择恢复由用户手测。自定义按钮的系统键盘请求路线有上述固件依据；当前Full实际显示、点击、PC按下释放回传仍未验证，不能把置灰交付算成虚拟键盘已修好。后续应先确认实际系统接收/焦点/空间呈现链，不再把PICO原入口图标当成必需组件。

## 11. Full Linux自有入口与PC协议选择

2026-11-16用户确认“显示入口→点击真实输入框→自有图标→点击请求PICO键盘”的交互，首先覆盖Linux浏览器。继续对同一指定OTA静态核对：com.bytedance.pico.utils.o.d将inputType25设为a、26设为b；utils.n.s将a映射MAC、b映射WINDOWS，n.c0通过InputConnection.performPrivateCommand发送keyCodeCommand及keyCode/keyName/keyEvent。25/26是平台按键协议差异，不能拿25表示普通布局、26表示全功能布局；既有客户端使用Windows VK，故Full自有入口的STANDARD与FULL均沿26原始按键连接，由Fcitx/英文处理输入。

LinuxImeView以创建时的呈现策略区分Shared系统入口和Full光标按钮；Shared默认策略及TYPE26配对保持，Full STANDARD不自动show，点击自有入口才请求。STANDARD仅真实编辑启用时提供连接；FULL原有非编辑区原始按键能力保留。隐藏模式不显示按钮、不请求软键盘；协议切换继续结束组合、退役旧连接及释放按键，同协议布局切换取消旧显示请求。没有新建Stage、业务窗口、源PICO窗或Guest会话。

入口可见性改由实际Stage呈现、Guest编辑焦点与光标决定，不先要求用于请求IME的Android窗口取得焦点或连接，以免按钮本身等待尚未发起的系统交接；这是用户指定入口流程的Full UI调整。真正show及回输的原Android附着/窗口焦点、连接身份和编辑代际校验全部保留。键盘连接就绪后跟进一次当前显式请求，仍由实际IME可见与有效连接决定图标消失；物理输入隐藏到再次放置光标。新增INFO只记录请求/焦点/连接/系统接收布尔状态，不含输入正文，后续用户若仍失败可据此分辨请求尚未就绪或系统呈现未证。

本轮Debug和静态交付不能证明当前OS6.3.0实际弹出系统键盘。手动验收应在Full Linux浏览器选“显示虚拟键盘入口”，点击输入框先看自有图标，点击后看PICO键盘、Fcitx或英文回输及展开后图标消失；再检查隐藏入口和物理键盘抑制。原生编辑器的普通入口未在本切片扩张，Shared、Release及整体Full Gate保持原证据范围。

## 12. 普通键盘布局错误与入口延迟反馈

2026-11-16用户实际反馈：Full Linux选择普通PICO键盘，点击入口弹出全功能；鼠标点编辑框不显示图标，物理键盘敲击后才与Fcitx候选一起出现。该反馈只证明Full PC键盘在此次操作中确实可见，不证明普通布局、PC配对回输或整体Full Gate通过。§11把STANDARD也接26的实施是布局错误，已被本节纠正，不能继续作为普通键盘支持依据。

继续只读指定OS6.2.0/PicoIME1.2.8：KeyboardStyle（com.bytedance.pico.ui.keyboard.d.f）将InputTypeUtils.e分类9/10映射PC_MAC/PC_WIN，普通文本落入ALPHA_NORMAL；utils.o/n中25/26确实同时决定PC平台协议和PC布局。此前只强调Mac/Windows而忽略PC布局，导致普通选项被改成全功能。修订后只有FULL可发送26，STANDARD使用真实字段的普通文本/数字/URI类型；Fcitx/英文的普通连接仅由入口点击建立，实际收起或模式切换退役，未点击时物理输入仍走原Guest/Fcitx通道，不伪造密码类型以强迫英文、不改变系统IME语言或全局软硬键盘设置。

普通唤起仍有独立边界：ComponentIME.onEvaluateInputViewShown使用系统配置和HardInputManager.k(true)评估，后者同时读取物理键盘和输入法私有pref_key_is_show_hardKeyboard。TYPE25/26有强制软布局分支，普通类型没有；原PICO按钮调用同进程switchToSoftKeyboard并写私有偏好。现有分析没有找到普通UID可直接调用的同等公开IPC，不能把PC强制分支当普通键盘能力，也不能承诺有物理键盘时标准show就一定展开普通布局。[Android EditorInfo](https://developer.android.com/reference/android/view/inputmethod/EditorInfo#IME_FLAG_FORCE_ASCII)明确ASCII标志只是请求而非保证，不能据它证明PICO不会组合中文；普通键盘与Fcitx/英文的一致性仍待用户复验。工程BOM6.1.9未变，中文llms仍不可用；精确版本[TextField](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-text-field.html)描述标准编辑接口，不保证上述固件行为。

入口延迟的静态原因有两处：LinuxImeView.active原为普通布尔，ModelGuestCandidates在首次未激活时短路返回，尚未读取可观察cursor，后续原生光标通知不能使这段组合重组，直到Fcitx候选流变化才重读；现改为Compose可观察激活状态，独立于候选刷新。另一个问题是onImeEnable无条件清光标，而Native仅配置改变时发送enable、相同矩形不重发，现配置刷新保留实际光标并由CompositorHost按已有同窗口快照补发；真正disable及关闭仍清除。未使用鼠标位置、虚构光标或定时轮询。

物理输入后仍见入口还存在代际混用：原抑制绑定editorEpoch，但Android窗口失焦也递增它，系统交接可使同一Guest字段的物理抑制立刻失效。现仅抑制绑定textInputEpoch，真正Guest启用/结束推进，普通配置刷新和Android窗口焦点不会当成新字段；重新点击、模式切换及端点关闭按原流程重置。实际请求和旧按钮仍用原editorEpoch/连接身份校验，没有放宽PC协议或输入有效性。实现与静态/安装结果见[本轮交付](device-validation-phase6.md#full普通键盘与入口延迟修订静态交付)，原故障仍待复验。

## 13. Full应用级IME所有权与突然消失审视

### 13.1 当前反馈和实际系统来源

2026-11-16用户确认入口图标现在正确，普通PICO键盘一次未弹，PC全功能有时能弹但经常突然消失；要求分析Full准入并按应用承接、内部路由的原则修订。入口及时性已获该反馈确认；PC可见只证明当次系统界面出现，普通布局、长期保持与回输没有通过。

本次通过项目ADB入口只读当前系统PicoIME，不启动应用或输入法、不读用户输入或运行探针。设备display.id为6.3.0；当前包为com.bytedance.pico.inputmethod、1.2.8/1037055306、target34、compile35，APK摘要3009692e137d…；指定OS6.2.0 OTA的包摘要415fc475fde4…，字节不同，不能仅凭相同版本名套用。以当前包有界反编译ComponentIME、PicoIME、f7.f/f7.u及q8.l1，指定旧固件WorldSpace和既有框架仅作辅助架构证据，不冒充当前系统服务字节。临时APK/反编译源只留本轮忽略目录，结论后清理。

JADX对当前PicoIME/f7.u整类输出分别报告2/1处错误；本节只使用实际完整输出的显示评估、软硬切换、普通窗口布局及私有命令等方法，不把整类反编译当作全部方法恢复成功或调用图穷尽。未找到公开强制接口的表述限定在已检查的客户端入口，不能据此证明固件所有组件绝不存在其他协议。

### 13.2 普通PICO键盘是否被Full一律禁止

当前q8.l1.r0的普通软键盘路径调用f0，将自身SpatialContainerInfo.isSpaceSystemUI设true，并使用空间窗口类型4/标志8、普通软布局尺寸；该路径不检查宿主Stage/Shared状态，也不以Guest WindowContainer为软键盘布局前提。普通和PC是键盘布局/协议选择；指定固件WorldSpace把输入法作为独立类别管理，软样式清除硬候选的动态附着。因此所查代码没有提供“普通键盘因Full而一律拒绝”的依据；用户PC实际可见也证明系统键盘类UI可以与本工程Full共存。但这不是普通布局在当前操作中已显示的运行证据，不外推为所有系统服务准入均已排除。

当前ComponentIME.onEvaluateInputViewShown仍把系统配置与f7.f.k(true)的物理键盘/私有软硬偏好共同用于显示评估，f7.u.i1仅对25/26强制软布局。普通类型在物理键盘连接且原软键盘偏好未切换时，可能被选为硬键盘候选/入口界面；它与用户想要的完整普通软键盘不同。原按钮f7.u.p在IME进程内切软布局并写私有偏好；当前PicoIME.onAppPrivateCommand只见语音控制，没有发现可由普通宿主直接要求该私有切换的公开命令。标准show请求不等价于点原PICO按钮，改成PC布局只会重现§12的错误。当前仍不能承诺物理键盘共存时自有按钮必定强制拉起普通布局，也不据无接口下永久平台结论。

PICO官方[系统键盘](https://developer.picoxr.com/document/unity/system-keyboard/)说明键盘显示时应用失去输入焦点；这是Unity接口说明，不能代替本工程Kotlin6.1.9准入，但其焦点交接语义与当前代码审视直接相关。工程BOM仍6.1.9，中文llms入口不可用，精确版本TextField只说明标准编辑，不保证本应用Stage呈现。

### 13.3 原输入链及不合理的关闭责任

原链已经先进入Full Activity自己的1×1 LinuxImeView及InputConnection，再由LinuxImeSink/CompositorHost转给单Smithay，目标为scene.focused的稳定WindowId；没有把系统键盘直接绑定到独立Linux进程，也没有通过Shared LinuxContainerActivity回传。用户提出的应用级接收方向正确，但旧端点按Guest重建，系统连接和Guest编辑生命周期仍被混在一起。

|原处理|实际问题|本次修订|
|---|---|---|
|Guest切换时close并移除Android编辑View|更换内部路由同时失去系统served View|同一Activity端点保留，先退役旧连接/按键再改目标|
|Stage窗口失焦递增请求代际并标needsRestart|系统键盘取空间焦点后，已建立PC回调被拒绝|Stage保留已服务连接，显示请求仍要求真实窗口焦点|
|普通IME的Insets回报不可见后主动hide/restart|显示过程的观测被反向变成关闭命令|Insets仅更新可见状态及配对释放，不发hide/restart|
|每次输入设置变化重新写ALWAYS_HIDDEN|焦点/设置交接包含额外隐藏策略|Activity挂载一次UNCHANGED，不自动显示，仍由按钮请求|
|Guest切换也调用Host键盘close|两个控制器共用Activity窗口令牌，未拥有的Host路径可关Guest键盘|只有离开真实Host目标才调用Host关闭|
|Activity ON_PAUSE立即销毁键盘端点和Guest焦点|可见系统覆盖交接也会丢接收端|ON_START/STOP管理可见，PAUSE只释放已按键及手势，真正STOP关闭|

这些是可直接读到的错误责任边界和消失路径，尚无本次故障时刻系统日志与生命周期关联，不能把任一项单独写成唯一运行根因。Full窗口失焦不再等同于字段失效，属于用户明确要求的焦点所有权修订；Shared的旧焦点/生命周期和输入校验保持。

### 13.4 修订后的接收、转发与退役

```mermaid
flowchart LR
    B[光标入口按钮] --> V[Full Activity稳定编辑View]
    V --> I[Android系统IME连接]
    I --> P[PC原始按键或普通文字回调]
    P --> R[应用桥接与当前WindowId]
    R --> F[Fcitx或英文路由]
    F --> W[单Smithay与目标Guest]
```

键盘的空间交互焦点可交系统UI，Android连接仍服务本应用编辑View；Guest目标、真实光标和文本启停分别维护。PC原始键经keyCodeCommand解码、配对并进入sink.onKey，普通布局通过commitText/setComposingText/deleteSurroundingText或sendKeyEvent返回，不保证每个软键都生成KeyEvent；普通ASCII提交沿已有filterCommit送Fcitx，英文沿既有路径，ASCII标志仍不保证PICO引擎旁路，普通布局与内置/英文一致性仍需实测。

ModelImeEndpoint变为Guest状态适配器，复用同一Android View，切目标先使旧InputConnection无效并向原目标释放按键，再更换路由；旧回调不能借动态目标写新窗口。PC模式同一窗口内Guest文本启停不结束原始按键会话，普通文字连接仍跟随真实编辑代际退役，无活动字段不得提交文字。目标转Host或清空、键盘模式切换、显式关闭、Activity停止和Stage销毁继续真正关闭。连接身份、Guest编辑有效性、长度与PC配对校验保留，没有添加新拒绝规则、权限、系统偏好改写、源PICO窗口、轮询重弹或额外Guest会话。

未取得Android窗口焦点的显式打开请求保留到真实焦点回调，仍用原请求代际校验；不是定时重试，也不会因一次观测不可见主动弹回。新增INFO仅报告窗口焦点、可见和连接就绪布尔状态，不记录键值正文。静态/Debug/仅安装交付见[本轮记录](device-validation-phase6.md#full应用级输入端点与键盘交接静态交付)。普通键盘实际展开、PC保持和原目标回输均保持待用户验证，Shared用户确认与Release/Gate不扩大。

### 13.5 显式显示在连接就绪后消费一次

2026-11-16用户继续要求实施；上一轮应用端点、路由与关闭责任改动已在源码，本轮补齐显示请求交接。旧路径在restartInput后立即show，并在onCreateInputConnection中再次show；pending直到观测可见才清，未弹成功时后续焦点/offer还可能再次执行同一旧意图。现Full每次打开推进请求代际，所有显式show只从当前已创建连接的回调出口发出，原焦点/附着/连接身份和请求代际条件保留，在发出前消费pending；多个已排队的ready/focus回调不会重复show。系统拒绝或未真正展开时，入口仍按真实状态保留，用户新点击再新建请求，不自动重试或靠Insets清理来控制请求寿命。

普通字段结束取消旧待请求，目标/模式变化、关闭继续退役；PC同窗非编辑区能力与Shared原显示策略保持。本轮不新增防御性拒绝、权限、计时器或系统设置写入，也没有新发现普通PICO强制软布局接口；普通布局及物理键盘共存仍按§13.2边界，显示请求可靠性修订不等于实际呈现已通过。交付见[记录](device-validation-phase6.md#full显式键盘请求单次交接静态交付)。

### 14. 再次未见键盘：已有操作的只读证据与关闭所有权

2026-11-16用户反馈上一轮仍完全未见虚拟键盘。仅通过项目ADB入口读取已有操作日志、输入服务历史与Activity事件，不启动应用、注入输入或运行测试；读取时仅输出时间、类型、焦点/连接布尔值与所属窗口，不保存正文。15:06:55普通模式和15:07:01全功能模式均已有shortcut-request、有效连接及accepted=true，Insets随后短暂报告可见；系统SoftInputShowHideHistory分别在15:06:55.489/15:07:01.152记录SHOW_SOFT_INPUT，约0.19/0.18秒后为同一Full Activity记录HIDE_SOFT_INPUT。窗口失焦发生在其间，未见这两个交接片段内Stage停止；15:07:01稍后的进程结束不能解释此前隐藏。Insets可见不能证明用户实际看到空间键盘。

旧系统logcat及ImeTracker原时刻记录已滚出，SoftInput历史中的requestClient与窗口属于本应用，但不能单凭它区分本应用主动hide与IME/系统代当前目标收起，尚不能宣布唯一运行根因。源码另有确定的所有权问题：每个ModelEditorContent独立从HIDDEN初值收集设置并SideEffect修改全局Host控制器；新候选/按钮面板可让Host模式短暂回退，setMode(false)和close均用同Activity窗口令牌隐藏，未区分当前实际服务的Guest。后续修订收拢为场景单一设置源，Host只在Host目标拥有输入时发隐藏；补齐Guest隐藏原因和系统连接关闭、Host隐藏归属的无正文诊断，以便下一次实际反馈精确关联。该代码缺陷与本次系统历史相关，但仍不把静态路径认定为已复现的唯一根因。

[Android的隐藏原因定义](https://android.googlesource.com/platform/frameworks/base/+/b6ad99651e5f/core/java/com/android/internal/inputmethod/SoftInputShowHideReason.java)区分HIDE_SOFT_INPUT（客户端hideSoftInputFromWindow）与HIDE_SOFT_INPUT_FROM_IME（输入法requestHideSelf），支持优先排查客户端隐藏；当前固件内部调用栈仍缺失，不能仅从枚举映射排除PICO改写。[Android API](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager)亦说明target36的显示/隐藏API布尔返回不能当作实际呈现证据，本轮以系统历史与Insets时间线限定结论，不用accepted=true证明已出键盘。

## 15. Full键盘瞬现后的实际连接切换与支持边界

2026-11-16用户反馈普通PICO仍完全不弹、全功能仅一瞬间出图且无法操作，要求确认两种布局是否支持Full显示并向Full应用输入。本轮只读已有操作的应用JSONL、系统logcat、输入历史及当前固件制品，未启动应用/键盘、注入输入或执行真机测试，未改业务源码或安装新包。项目仍Spatial BOM6.1.9，声明在SpatialStudio/gradle/libs.versions.toml；项目缺少匹配.pico-env.json，不以全局知识选择器代替版本合同。官方中文llms入口仍不可用，精确版本官方AttachmentPanelBuilder与TextField参考可读。

### 15.1 新增运行证据：同一Activity内换了原生输入窗口

以下为用户已执行操作产生的日志，设备本地时间15:37:33对应JSONL UTC07:37:33，此次应用进程与此前15:06的旧进程分开；只提取类型、焦点、连接及系统窗口元数据，不保存输入/EditorInfo正文。

|本地时间|证据|含义|
|---|---|---|
|15:37:33.385～.389|应用ready-show-request；系统记录TYPE26的SHOW_SOFT_INPUT，目标主Activity窗口|PC协议与显示请求已进入系统，不证明持续可用|
|15:37:33.487|应用Insets报告可见且连接就绪；用户反馈全功能瞬时出图|Full有PC实际呈现证据，不能升级为可交互/回输通过|
|15:37:33.547|WindowManager/ContainerManager焦点从该Activity主窗口切到同Activity的Sys2996窗口，原生Window身份不同|Activity身份相同不代表Android输入窗口相同|
|15:37:33.584～.587|原View窗口失焦，仍有View焦点；随后connection-closed，keyboardRequested仍true|系统关闭当前连接，应用保存同一个View不能保住已失效的系统会话|
|15:37:33.593～.607|PicoIME启动inputType0的新会话；系统.604记录HIDE_SOFT_INPUT，新EditorInfo为0且softInputMode从STATE_UNCHANGED变为STATE_UNSPECIFIED|新的非编辑输入窗口替换原TYPE26会话，键盘随后收起|
|15:37:33.710|Insets报告不可见且无连接|与瞬现后消失一致|

同一用户序列还在15:37:35～39重复出现失焦→连接关闭→不可见。普通模式15:37:30亦是TYPE131073显示请求、.447可见回报、.555失焦、.557连接关闭、.574的TYPE0隐藏、.679不可见。以上片段在连接关闭前未出现本应用新增的hide-request或Host隐藏事件；此前修订的主动关闭路径不能据此当作这次故障已解决。普通Insets可见不能证明用户实际看到的是完整普通布局；维持其实际未弹的用户事实。系统历史的HIDE_SOFT_INPUT不定位到具体SDK/框架调用栈，但它发生在新空会话后，不能再将关闭连接归为本应用字段disable或Host主动hide。

[Android closeConnection合同](https://developer.android.com/reference/android/view/inputmethod/InputConnection#closeConnection())说明这是系统通知应用连接即将失效；[InputMethodManager合同](https://developer.android.com/reference/android/view/inputmethod/InputMethodManager#showSoftInput(android.view.View,int))按具体View和所属Window判断焦点。因而“Full应用是唯一业务owner”仍正确，但“把输入View留在Activity根就等于系统会话稳定”不成立，忽略关闭或反复show不会恢复原连接。

### 15.2 当前固件与精确SDK的对应结构

只读当前OS6.3.0的PicoIME及pico-ext-framework/pico-ext-services，PicoIME字节摘要仍为3009692e137dde1771749035e6308b2eb8cbe188d038617957a8ada160b3b764，与指定旧OTA区分。REA Android提供器前轮未配置，本轮沿用已有Linux JDK与JADX1.5.6 CLI，不执行固件代码或安装/修复分析工具。分析临时APK/JAR和反编译源在本轮忽略目录内，结论后清理；不复制上游源码入Git。

当前android.app.ViewAttachment构造真实PhoneWindow，窗口类型2996、默认可聚焦，使用所属Activity token；可选bundle的view_attachment_not_focusable才加NOT_FOCUSABLE。所见Sys2996对应原生附件类型，而非PICO输入法自身窗口，也不等同于一个新业务Activity。精确SDK6.1.9的SpatialUIAttachmentPanel把自己的ComposeView作为附件content；AttachmentPanelLegacyDelegate及V2 AttachmentPanelComponent均有独立附件承接路径。项目的LinuxImeView却只挂在Activity android.R.id.content根，和当前接管焦点的附件窗口不是同一个Android输入宿主。具体是哪一个语义附件造成此次切换，现有窗口日志未携带本工程语义key，保持待定位，不能假定一定是候选条或工具栏。

[官方6.1.9 AttachmentPanelBuilder](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)公开签名只有id/size/alignment/content，没有上述固件私有bundle选项；[TextField](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-text-field.html)提供标准编辑及IME接口。固件中存在NOT_FOCUSABLE选项不意味着本SDK已公开提供，也不能据此直接采用隐藏接口或改所有附件标志。

本次核对完整的方法限定为ComponentIME.onShowInputRequested/onEvaluateInputViewShown、f7.u.i1、q8.l1.f0/r0、SpaceWindowManagerServiceImpl.resolveImeClientFocus及SpatialContainer.updateImeTarget/updateInputMethodInfo：普通软布局按空间系统UI及软样式管理，PC25/26强制软布局，所查方法无Full/Stage一刀禁用；当前framework也有ViewAttachment光标/目标信息适配。ComponentIME/Layout/客户端框架与Window服务小类输出成功；f7.u、SpatialContainer及部分扩展服务整类各有JADX错误，本结论仅引用实际完整输出的上述方法，不宣称恢复所有分支或排除系统所有准入策略。

### 15.3 可回答的结论与停止线

|问题|当前结论|
|---|---|
|Full能否出现全功能键盘|用户实际瞬现、系统TYPE26和可见时间线提供肯定的显示证据；这不是稳定可操作证据|
|全功能是否已经能持续向本工程Full应用输入|否，当前连接被同Activity的非编辑附件空会话替换，尚未实现稳定回输；不能写成平台禁止|
|普通PICO是否被Full一律禁止|所查当前固件路径没有这种依据；普通布局仍受物理键盘及输入法私有软硬偏好约束|
|普通PICO能否在当前条件下完整展开并持续回输|尚未确认，用户事实仍是未弹，不用PC路径或Insets代替完整普通布局证明|
|是否可以只聚焦Full Activity，再任意转给Guest|业务上由Activity统一路由，但Android层必须先有持续存活的真实编辑Window/View与有效InputConnection，Activity名相同本身不够|

下一步先以同一Stage中的原生真实编辑附件做最小平台基线，普通布局与TYPE26分别验证显示保持、实际可点击输入及回到原编辑器；普通模式额外区分物理键盘共存的软硬选择，不用TYPE26冒充普通。基线通过后，Linux转发复用同一实际编辑宿主，候选/图标显示变化不得改变系统served窗口，普通/PC回调继续按原稳定WindowId及编辑代际路由。只增加请求延时、忽略系统连接关闭或再次修改show参数不再作为有效修复路线。若基线本身失败，再据其系统目标/权限/Full准入证据划定受限范围；当前未执行此基线，不承诺两种布局均已支持。


## 16. Full附件键盘能力与V2共享根修订

2026-11-18用户反馈内置输入法物理按键仍短暂输入后停住，重点击应用恢复。此前§15的Sys2996窗口事实只证明Legacy/独立原生窗口确实存在，不能外推所有SDK附件都有独立ViewRoot。再次核对项目BOM6.1.9、AttachmentPanelComponent.a(View)及f/g分支：V2采用ViewLink，Legacy才使用独立窗口。既有OTA的ViewLink.link实际以Activity.addContentView挂载内部FrameLayout，附件ComposeView属于Stage同一DecorView。旧ModelAttachmentKeyboardBinding无条件通过view.rootView改NOT_FOCUSABLE，因此在V2会误改Stage根；编辑正文和候选等附件在同一次全局布局中可能反复覆盖相同标志。这是代码与静态固件证据确认的缺陷，尚未用本轮头显运行证明它覆盖了全部用户断流原因。

本轮已有日志10:34:59Z显示累计received/queued/replies/applied均140，物理接收endpoint_down74/endpoint_up54且focus_in154/focus_out153；10:35:01Z再收到事件后四段均146。该汇总支持入队引擎未冻结、焦点多次转移，不能据此指定某一语义候选为每次断流的唯一来源。只读取现成日志，未启动重现；临时保留的取证仅聚合计数，不含输入或候选正文。

实现将receivesKeyboardInput默认false收口到所有AttachmentPanel声明入口，独立于GPU栅格。对附件自己的ComposeView禁用原生聚焦及FOCUS_BLOCK_DESCENDANTS，业务正文/真实编辑面板显式启用；当root与Stage相同绝不改Window flags，确有独立根才同步NOT_FOCUSABLE。共享根不挂全局布局回写，不轮询抢焦点，不改Shared独立键盘Activity的可聚焦策略。参考[精确6.1.9附件接口](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)、[Android子树焦点策略](https://developer.android.com/reference/android/view/ViewGroup#FOCUS_BLOCK_DESCENDANTS)及[独立窗口标志](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_FOCUSABLE)；中文llms入口本轮不可达，未声称知识库或新真机实验证明。
