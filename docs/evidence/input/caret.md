# 共享空间的光标入口与键盘

[文字输入、键盘与手势](README.md)

## 全功能键盘入口未见的只读排查

2026-11-15，用户报告选择全功能键盘后未见打开键盘的小图标。只读设置确认为full/builtin；Shared Linux源码在full时向WindowSideControls传入keyboardEnabled，NativeWindowSidePanel把键盘按钮放在右侧收纳栏，初始仅显示箭头，鼠标移入或点击展开后显示键盘图标；设置页本身不挂该Linux窗口入口。尚未确认用户观察的是未展开侧栏、箭头也缺失或展开后缺按钮，因此未认定代码根因。当前未取得存活应用进程，未主动启动、切窗、展开侧栏、截图或输入测试，未修改产品代码；已向用户说明入口位置并询问观察状态。此记录只证明持久选择与静态显示条件，不证明设备实际侧栏可见或全功能键盘可打开。

## Shared光标旁全功能键盘入口实施

2026-11-15，按[统一输入法设计§1.1](../../design/input/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)及[Plan优先切片](../../plans/input/ime/shared.md#2-优先切片shared光标键盘入口)实施Shared Linux入口。用户明确授权实施，未授权Agent运行测试；本轮未启动应用、Guest、打开键盘、注入输入或截图，宿主Android统一输入桥接仍为后续切片。

LinuxContent把真实candidateCursor、窗口焦点和FULL模式投影为光标入口；与已有候选共享同一SpatialPopup，在光标下沿8dp，Shared维持默认1/2层距。按钮36dp、键盘图形20dp，未按候选字体大小缩放；无候选甚至无内置引擎对象时仍可显示，不以输入引擎就绪冒充打开键盘的前提。新按钮沿原openFullKeyboard/closeFullKeyboard操作，不另建IME连接或打开状态；普通/隐藏模式没有新入口。有效光标入口存在时原侧栏不重复显示键盘按钮，无真实光标时仍保留原备用；其他侧栏功能及Host现有入口保持。

复用原ic_full_keyboard图标与WorkspaceIconButton（SDK IconButton/Icon），透明结构内使用组件自身的暗色容器，前景沿原白色/蓝色窗口控件语义，Popup根补齐原生PicoTheme，不覆盖ColorScheme、不增加新配色或手写悬停动画。候选仍保持原配色/字号及handProtectedContent，键盘按钮沿原侧栏键盘控制可操作语义，不新增输入锁。按钮与候选共用非焦点Popup，不叠加另一张空间浮窗或透明大命中面；交互组件不取得Compose编辑焦点。

输入enable/disable、模式切换、失焦和销毁推进本地编辑代际；每次新编辑enable撤旧光标，按钮按代际退役按压状态，点击回调继续限定原编辑器、代际、窗口焦点与FULL模式，旧界面不能操作新的编辑目标。这些是设计已确认的输入所有权，不新增产品准入或校验限制。连接ready、真实Insets可见、焦点和现有needsRestart共同决定蓝色状态；退休/关闭只撤所属连接，旧close不能清掉新连接，show请求本身不置蓝。已有输入法选择、PC协议、输入长度、身份及密码等检查保持。

FullKeyboardShortcut保留同一窗口的诊断端点，光标按钮和侧栏实际命中矩形分别发布到端点；Debug读取与点击仍走真实Popup/Augment根，不以零尺寸标记或performClick冒充命中。诊断增加cursor/sidebar来源，旧端点销毁仍按对象身份清理，未实际调用这些测试入口。

工程BOM仍为6.1.9，无项目.pico-env.json；本轮核对同版[SpatialPopup API](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-spatial-popup.html)及已有原生输入证据，未升级SDK、未查询未对齐知识图。按incremental_patch复用窗口/布局和已确认设计；只有样式、静态差异、Debug打包及模块边界检查，没有运行skill中的启动/单测/设备Gate，依根目录当前会话授权边界交用户手测。定向样式0错误，2条既有collectAsState警告；前期应用中心并发接口/资源未接齐时按用户要求等待重试，没有修改另一会话源码，最终assembleDebug及checkModuleBoundaries通过。随后通过install-linux.sh --configuration Debug --no-launch保留数据安装成功；未启动应用或追加运行检查。

待用户手测U9/U10：在Shared Linux已支持text-input的编辑区点出真实光标，不展开右侧栏即可看到键盘图标；一次点击打开，实际展开后蓝色，再点关闭且选区/组合保留；英文无候选时图标独立存在，内置拼音时同一浮层同时显示图标和候选且选词有效；移动光标、滚动、缩放及切编辑区正确跟随；切窗、离开全功能模式及关窗撤掉旧入口，无光标应用仍可从侧栏打开。未运行前不标相应设备验收通过。

## Shared键盘展开后隐藏光标图标

2026-11-15，用户手测确认光标旁键盘图标已正确出现，但展开后仍显示不符预期；用户明确要求展开后隐藏且不保留选中状态。此事实只证明图标出现，不提升原U9/U10整体验收。按[设计§1.1](../../design/input/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)修订Shared Linux入口，未扩展Host或Full。

LinuxContent区分有效光标入口和当前显示：沿原窗口实际连接/Insets可见状态，键盘展开后条件卸载按钮及其真实点击区，没有候选时卸载整个Popup，有候选时继续保留候选。收起且有效光标仍在时恢复入口，打开请求本身不隐藏，失败可继续点击。有效光标仍抑制侧栏重复键盘按钮；原无光标备用和Host侧栏蓝色开关保持。CursorKeyboardControl只保留打开动作，移除expanded、关闭提示及蓝色分支，Debug展开状态改读同一窗口所有者，不以已退役按钮判断键盘关闭。未改变已有校验、协议、编辑连接或输入内容，未新增校验。

复用现有SDK IconButton/Icon、PicoTheme及组件暗色容器/原白色前景，原生悬停保持；没有新图标、颜色、背景、窗口或布局根，也未改ColorScheme。按incremental_patch定向样式检查，不运行skill中的测试/启动步骤；Debug assemble及checkModuleBoundaries通过，定向样式0错误/2条既有collectAsState警告，244项TODO与差异检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功。没有启动、输入、截图或运行测试。

待用户手测：点击光标按钮展开后图标及热区消失，候选仍可正常选词；从键盘自身收起后当前光标旁图标恢复，英文无候选时同样工作；打开失败仍能重试，文字/选区/组合及原无光标备用保持。Release不在范围。

## Shared工具栏键盘按钮保留与激活修正

2026-11-15，用户指出展开后只应隐藏主窗口内的光标旁键盘图标，工具栏的键盘按钮必须保留并激活。源码确认此前把工具栏keyboardEnabled绑定为FULL且无有效光标，导致有光标就整项移除；这不是原工具栏收纳动画问题。上节及初版中“光标可用则抑制工具栏”的规则现由本节修正，不再作为有效交互。

按[设计§1.1](../../design/input/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)恢复工具栏keyboardEnabled仅由FULL决定，继续使用原keyboardExpanded激活蓝色状态，并按原WindowSideControls动作点击收起；光标按钮仍只在未展开时显示。工具栏自身的展开/收纳和计时保持。拆开光标与工具栏的界面引用，分别按对象身份退役，已有fullKeyboardShortcut诊断getter优先光标、否则工具栏；共享同一窗口键盘状态/连接，光标入口销毁不能清除工具栏引用。候选、真实编辑焦点、输入协议及所有既有校验保持，无新增校验。

沿用既有Workspace/SDK按钮、图标、PicoTheme、白色与蓝色组件状态，没有新增UI颜色、hover、窗口或根背景。仅改现有Linux窗口入口显隐及引用，按incremental_patch检查，不扩展Host桥接或Full。Debug assemble及checkModuleBoundaries通过；按实际入口与Popup/工具栏主题根联合定向检查，样式0错误/2条既有collectAsState警告，244项TODO及差异检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功；未启动应用、Guest或键盘，未注入输入、截图或运行测试，Release不在范围。

待用户手测：在Shared Linux有真实光标时展开工具栏仍能看到键盘按钮；点击光标旁按钮打开后，只有光标旁图标消失，工具栏按钮激活；点击工具栏激活按钮可收起键盘、恢复未激活，光标旁图标恢复；无光标应用的工具栏打开/收起及候选选词保持。

## Shared原生编辑器统一输入静态交付

2026-11-15，用户反馈Shared Linux键盘已正常，但原生风格应用完全无法使用Fcitx5拼音或英文。用户反馈是当前原故障事实，未额外授权Agent动态测试。源码确认HostPcComposeInput原Shared路径只在FULL时包装PC协议，FileTextField/TranslationInput只读取键盘模式，没有把Shared真实编辑连接绑定到ChineseInputController；Host按需Linux准备也尚缺失，属于此前[统一输入Plan§3](../../plans/input/ime/shared.md#3-宿主与guest统一输入实施范围)的未交付范围。

已将原Stage的编辑会话/坐标合同提升为公共HostTextInput/HostEditorContext，ModelEditorContent只保留Full呈现与来源坐标；不建第二引擎、会话或旁路。Shared按真实字段的父窗口稳定WindowId创建端点，文件管理器BasicTextField地址、原生创建/重命名、播放器共用选片/字幕框、截图保存及翻译输入接同一内置/英文偏好。HIDDEN内置/英文不建立PICO文字连接；内置键由唯一引擎处理，英文交真实编辑器。FULL仍用TYPE=26既有协议，原始按键同路分流。正文、过滤器、选区、剪贴板及Go/Done/翻译Enter规则保持。

BasicTextField使用真实内部连接，previewKey只在本端点取得原始键时转交，重投期间不再次过滤；原生EditText使用自己的EditableInputConnection，内部同步创建期间允许TextView自身的onCheckIsTextEditor判断，对Android/PICO的隐藏路径仍返回无编辑器/连接。切方法撤旧系统连接并重新协商，内容保持相同组合位置；窗口失焦、关闭及编辑目标切换清理旧所属，已转发修饰键成对释放。预编辑UTF-8位置转UTF-16后设置实际选区，空预编辑只结束已有组合，不删除原选区。

Shared候选继续ChineseCandidatePopup，位于真实编辑器光标下方8dp、原Shared默认1/2层距；BasicTextField以实际文字布局减水平ScrollState，EditText以布局、padding及滚动计算所属原生窗口坐标。Popup挂于字段实际子窗，候选不抢焦点，没有额外全窗透明命中面；切目标后旧候选结果仍由唯一输入代际隔离。Host光标键盘按钮本轮未新增，Linux已确认的按钮隐藏/工具栏激活规则保持。

Host内置键在唯一输入队列等待应用组合根准备：复用RuntimeSupervisor.withRuntimeUse、原startSession启动gate与实际RUNNING结果，不隐式初始化、下载、重置rootfs或打开Linux窗口。准备后回Main重核原编辑代际；运行时停止/失败先重置在途输入再断开侧车，旧队列不能因停止后恢复而重启会话。只新的实际内置输入可请求准备，英文、浏览和仅修改设置不触发。原GuestImeSession、侧车协议及组件保持，无新增依赖、持久字段、权限或校验；已有长度、密码、协议与窗口身份检查保留。

资料核对：Android公开[InputConnection](https://developer.android.com/reference/android/view/inputmethod/InputConnection)及[InterceptPlatformTextInput](https://developer.android.com/reference/kotlin/androidx/compose/ui/platform/package-summary)用于真实编辑连接、选择与拦截语义；Android16的[TextView源码](https://android.googlesource.com/platform/frameworks/base/+/refs/tags/android-16.0.0_r1/core/java/android/widget/TextView.java)确认onCreateInputConnection会调用虚拟onCheckIsTextEditor，故内部构造与外部声明分开而不自造正文连接。SDK仍为6.1.9，复用前述同版Popup及既有真机层距事实，未使用未对齐知识图、升级SDK或启动工具设备工作流。

新增两项ChineseInputController规格源码覆盖Host准备期间换目标以及停止Linux后的旧队列隔离；仅编译源码，未运行测试。Debug assemble、模块边界、窗口规格源码编译通过，定向样式0错误/1条原有collectAsState警告，差异及244项TODO静态检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功。现有PicoTheme、SDK按钮、Popup及原候选配色/hover复用，不加颜色或根背景、不改窗口/Surface/GPU模型。未启动应用、Guest、键盘，未注入输入、截图或执行主机/设备测试；Release不在范围。

待用户手测U2～U8：Shared文件管理器地址和新建/重命名选择Fcitx拼音、数字/空格/点击候选只上屏到当前字段；英文模式直接英文且无PICO中文候选，系统模式及FULL原协议保持；播放器选片/字幕、截图保存、翻译使用同一偏好；横向长路径/多行滚动及子窗候选正确跟随；先不启动Linux，从Host输入触发既有单会话准备，不多开应用窗，准备期间切字段/关闭及停止Linux后旧输入不复活。剪贴板、选区、确认及播放保持；编译/安装不能替代这些运行结论。

## Shared Linux物理输入隐藏光标键盘入口

2026-11-15，用户实测FULL且设备连接物理键盘，点击Linux编辑区会正确显示光标键盘图标，但开始物理打字后图标仍与候选并存；用户要求物理输入后隐藏主窗口光标图标，直至再次放置/出现编辑光标。侧边工具栏键盘保留及真实展开激活的既有要求保持。源码当前仅以FULL、窗口焦点、真实光标及键盘未展开决定入口，未区分本编辑代际是否已收到物理输入；此为用户故障事实与静态原因，未主动复现或运行测试。

实施按[设计§1.1](../../design/input/UNIFIED-INPUT-METHOD.md#11-全功能键盘的光标悬浮入口)及[Plan§9](../../plans/input/ime/shared.md#9-shared-linux物理输入时隐藏光标键盘入口)。本轮不扩展Host/Full、输入引擎或键盘协议；只调整Shared Linux光标入口显隐，候选与工具栏继续各自消费已有实际状态。构建与安装结果见下文。

实现仅在LinuxContainerActivity保存已物理输入的editorEpoch，光标按钮组合条件据此卸载，不新增连接、时间器或设置。物理按下在实际LinuxImeView.onKeyPreIme和Activity原键分发处只做观察：当前FULL真实编辑区、SOURCE_KEYBOARD、实际非虚拟设备及非软键盘事件触发；不消费事件或改变按下/释放。仅借Android[InputDevice.isVirtual](https://developer.android.com/reference/android/view/InputDevice#isVirtual())及[KeyEvent元数据](https://developer.android.com/reference/android/view/KeyEvent)区分来源，不枚举设备/记录标识，不把PICO私有PC回调、系统键或截图编辑作为Guest物理打字。输入观察回调随原编辑器销毁清理。

普通文字/候选更新不推进编辑代际，所以打字、退格、选词或箭头移动不能令入口重现；原编辑启用/禁用、失焦及键盘模式变化已推进代际，自动采用新编辑状态。触摸、鼠标主键、眼手/手柄和拖动滚动中的真实轻点共用已有forwardPointerButton主键路径清除抑制；悬停、滚动及释放不恢复。图标仍要求真实光标且键盘未展开，不把点击位置冒充编辑锚点。候选Popup、字体/8dp/1/2层距、工具栏keyboardEnabled和实际展开激活均不变，无新UI颜色/图形/窗口、无新增或改动准入校验；仅执行用户要求的可见规则。

Debug assemble及checkModuleBoundaries通过，定向样式0错误/2条原有collectAsState警告，244项TODO及差异检查通过；已通过install-linux.sh --configuration Debug --no-launch保留数据安装成功。未运行JVM或设备测试，未启动应用/Guest、打字、截图或注入输入，Release不在范围。待用户手测：连接物理键盘，点击Shared Linux输入框先看到图标，开始打字后仅保留候选，持续拼音/选词/退格不重现；再次点击放置光标或切到新编辑框恢复，继续物理输入再隐藏；全英文无候选时整条光标入口移除，工具栏键盘始终存在且仍可展开/收起。

## Shared Space键盘适配用户确认通过

2026-11-15，用户在最终物理键盘入口修订安装后明确反馈“现在在shared space下的各个操作已经通过”，并要求先提交及总结。本条将本轮Shared Space键盘适配记录为用户手动确认通过；不是Agent新增自动测试或逐项故障注入证据。最终Debug已完成assembleDebug/checkModuleBoundaries、相关窗口规格源码编译和定向样式检查，并以--no-launch保留数据安装；本次汇总没有重新启动、输入、截图或执行测试。

已交付并获本轮整体确认的体验：Linux应用与内置文件管理器/播放器共用文件框等原生编辑界面按所选Fcitx5或英文路径输入；HIDDEN不让PICO先组合中文，FULL保留PC原始协议。候选沿真实光标下方8dp和Shared默认1/2浮起层距显示，文本/选区、选词及焦点归属保持。Linux全功能模式的光标按钮只负责打开，实际展开后隐藏；工具栏键盘始终保留并按真实展开激活、可再次点击收起。连接物理键盘不会提前隐藏入口，实际物理输入后隐藏到再次点击放置光标/新编辑代际，候选刷新不令入口重现。

公共Host桥接复用单Fcitx队列和单PRoot；实际内置输入可准备已初始化的既有Linux会话，英文不启动引擎，不自动初始化或另开Linux窗口。用户本条未逐项列出未初始化/维护失败、准备中切目标、停止会话及重建竞态等异常场景，因此这些合同保留实现/规格源码状态，不单独宣称已有故障注入通过；不外推Full Space、Android Release、性能或完整阶段Gate。Host光标旁键盘图标尚未交付，现有Host工具栏入口保持，不以整体Shared反馈补造该能力。

本次本地提交仅包含本会话键盘实现、公共输入桥接及必要Full调用者适配、设计/Plan/指南和用户确认记录；并行应用中心、沉浸桌面、手势调试等改动保留在工作区，不提交或推送。简明操作总结见[Shared Space键盘适配](../../guides/desktop/SHARED-SPACE-KEYBOARD.md)。

---

[前篇：系统输入、中文与候选窗（3）](ime-3.md) · [后篇：沉浸空间的系统输入](system.md)
