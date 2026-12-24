# 平台约束与候选附着

[Full Space系统输入法与键盘可行性](README.md)

> 路线已替代：2026-11-16用户要求自有平面键盘，当前实现以[自有键盘设计](../../../design/input/SPATIAL-KEYBOARD.md)为准，以下系统键盘调查保留为历史证据，不继续作为Full显示/回输主路线。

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

原始PC校验未放宽，焦点交接仅保留Stage所属的存活系统编辑会话；切字段/目标、暂停、模式变化及退出仍配对释放和退役。Debug与静态检查/仅安装及手测范围见[交付记录](../../../evidence/input/system.md#full-space原生系统输入与全功能键盘静态交付)。没有新的键盘运行证据，§1/§6的显示/提交/关闭证明仍待用户手动完成。

## 8. Full Linux浏览器反馈与路径修复

2026-11-16，用户确认上轮未弹PICO/全功能键盘、只有内置候选的测试目标是Linux浏览器，明确先适配此类Linux应用。此前Host最小切片没有覆盖该对象，不能据本次结果认定Host已复验或系统拒绝Full输入；实施顺序按用户要求转为Linux优先。

本轮撤去ImmersiveWorkspace的固定HIDDEN和SYSTEM转BUILTIN、ChineseInputController的全局沉浸转换，以及只服务于旧Stage策略的LinuxImeView.appManaged禁止请求标记。Guest仍使用原LinuxImeView与单合成器，普通系统按当前mode发真实请求，FULL继续TYPE=26/keyCodeCommand，内置/英文按实际偏好分流；既有存活、焦点、代际、PC协议和校验保持。Full Linux真实光标的已有候选面板补共用打开按钮，无候选也可显示，实际连接且IME可见后隐藏，物理输入后抑制到新光标点击/编辑代际；现有Stage tick只同步真实Insets，不增加时钟或伪展开。

切目标先配对释放旧PC键，暂停退役编辑View及请求，恢复按同一Guest状态重建编辑端点，不重建Stage或另开PICO源窗。普通模式只由系统绘制PICO候选；不将Fcitx候选重命名或重画成系统UI。SDK仍6.1.9，中文llms入口本轮不可用，精确版本TextField及官方空间状态文档仍不承诺本工程实际Stage显示；§6的运行证明继续待用户。Debug/静态和仅安装结果见[Full Linux反馈与定位](../../../evidence/input/system.md#full-linux浏览器系统键盘未弹出反馈与定位)。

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

---

[下一节：键盘入口、焦点与连接寿命](focus.md)
