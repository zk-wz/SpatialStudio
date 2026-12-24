# 键盘入口、焦点与连接寿命

[Full Space系统输入法与键盘可行性](README.md)

## 12. 普通键盘布局错误与入口延迟反馈

2026-11-16用户实际反馈：Full Linux选择普通PICO键盘，点击入口弹出全功能；鼠标点编辑框不显示图标，物理键盘敲击后才与Fcitx候选一起出现。该反馈只证明Full PC键盘在此次操作中确实可见，不证明普通布局、PC配对回输或整体Full Gate通过。§11把STANDARD也接26的实施是布局错误，已被本节纠正，不能继续作为普通键盘支持依据。

继续只读指定OS6.2.0/PicoIME1.2.8：KeyboardStyle（com.bytedance.pico.ui.keyboard.d.f）将InputTypeUtils.e分类9/10映射PC_MAC/PC_WIN，普通文本落入ALPHA_NORMAL；utils.o/n中25/26确实同时决定PC平台协议和PC布局。此前只强调Mac/Windows而忽略PC布局，导致普通选项被改成全功能。修订后只有FULL可发送26，STANDARD使用真实字段的普通文本/数字/URI类型；Fcitx/英文的普通连接仅由入口点击建立，实际收起或模式切换退役，未点击时物理输入仍走原Guest/Fcitx通道，不伪造密码类型以强迫英文、不改变系统IME语言或全局软硬键盘设置。

普通唤起仍有独立边界：ComponentIME.onEvaluateInputViewShown使用系统配置和HardInputManager.k(true)评估，后者同时读取物理键盘和输入法私有pref_key_is_show_hardKeyboard。TYPE25/26有强制软布局分支，普通类型没有；原PICO按钮调用同进程switchToSoftKeyboard并写私有偏好。现有分析没有找到普通UID可直接调用的同等公开IPC，不能把PC强制分支当普通键盘能力，也不能承诺有物理键盘时标准show就一定展开普通布局。[Android EditorInfo](https://developer.android.com/reference/android/view/inputmethod/EditorInfo#IME_FLAG_FORCE_ASCII)明确ASCII标志只是请求而非保证，不能据它证明PICO不会组合中文；普通键盘与Fcitx/英文的一致性仍待用户复验。工程BOM6.1.9未变，中文llms仍不可用；精确版本[TextField](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-text-field.html)描述标准编辑接口，不保证上述固件行为。

入口延迟的静态原因有两处：LinuxImeView.active原为普通布尔，ModelGuestCandidates在首次未激活时短路返回，尚未读取可观察cursor，后续原生光标通知不能使这段组合重组，直到Fcitx候选流变化才重读；现改为Compose可观察激活状态，独立于候选刷新。另一个问题是onImeEnable无条件清光标，而Native仅配置改变时发送enable、相同矩形不重发，现配置刷新保留实际光标并由CompositorHost按已有同窗口快照补发；真正disable及关闭仍清除。未使用鼠标位置、虚构光标或定时轮询。

物理输入后仍见入口还存在代际混用：原抑制绑定editorEpoch，但Android窗口失焦也递增它，系统交接可使同一Guest字段的物理抑制立刻失效。现仅抑制绑定textInputEpoch，真正Guest启用/结束推进，普通配置刷新和Android窗口焦点不会当成新字段；重新点击、模式切换及端点关闭按原流程重置。实际请求和旧按钮仍用原editorEpoch/连接身份校验，没有放宽PC协议或输入有效性。实现与静态/安装结果见[本轮交付](../../../evidence/input/system.md#full普通键盘与入口延迟修订静态交付)，原故障仍待复验。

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

未取得Android窗口焦点的显式打开请求保留到真实焦点回调，仍用原请求代际校验；不是定时重试，也不会因一次观测不可见主动弹回。新增INFO仅报告窗口焦点、可见和连接就绪布尔状态，不记录键值正文。静态/Debug/仅安装交付见[本轮记录](../../../evidence/input/system.md#full应用级输入端点与键盘交接静态交付)。普通键盘实际展开、PC保持和原目标回输均保持待用户验证，Shared用户确认与Release/Gate不扩大。

### 13.5 显式显示在连接就绪后消费一次

2026-11-16用户继续要求实施；上一轮应用端点、路由与关闭责任改动已在源码，本轮补齐显示请求交接。旧路径在restartInput后立即show，并在onCreateInputConnection中再次show；pending直到观测可见才清，未弹成功时后续焦点/offer还可能再次执行同一旧意图。现Full每次打开推进请求代际，所有显式show只从当前已创建连接的回调出口发出，原焦点/附着/连接身份和请求代际条件保留，在发出前消费pending；多个已排队的ready/focus回调不会重复show。系统拒绝或未真正展开时，入口仍按真实状态保留，用户新点击再新建请求，不自动重试或靠Insets清理来控制请求寿命。

普通字段结束取消旧待请求，目标/模式变化、关闭继续退役；PC同窗非编辑区能力与Shared原显示策略保持。本轮不新增防御性拒绝、权限、计时器或系统设置写入，也没有新发现普通PICO强制软布局接口；普通布局及物理键盘共存仍按§13.2边界，显示请求可靠性修订不等于实际呈现已通过。交付见[记录](../../../evidence/input/system.md#full显式键盘请求单次交接静态交付)。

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

---

[上一节：平台约束与候选附着](platform.md)
