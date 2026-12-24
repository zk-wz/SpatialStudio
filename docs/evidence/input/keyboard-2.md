# 沉浸空间内置键盘与物理输入（2）

[文字输入、键盘与手势](README.md)

## Full虚拟键盘用户验收与物理键盘输入反馈

2026-11-17用户明确确认“当前沉浸模式下虚拟键盘的相关行为已经通过验收”。本次据此记录Full虚拟键盘用户验收，不扩展为Agent运行测试、Shared/Release/GPU Gate或全部异常矩阵。用户随后报告物理键盘在Linux应用无法正常输入：第一次字母出现内置候选，之后只保持单字母且不再更新；并要求虚拟键盘展开后实际转用物理键盘时自动收起。物理路径目前属于新故障，不能随虚拟验收标已解决。

静态核对差异：自有软键直接调用scene.key，而主Window物理事件在该调用前受activity.currentFocus.onCheckIsTextEditor判定阻断；实际编辑归属已经由scene.focused/HostTextInput.session维护，这份Android原生焦点不能代表Linux业务编辑目标。原有ModelRasterScope也没有附件根的统一键盘预览；键盘/候选附件获取原生焦点后事件存在不同入口。以上是源码确认的断点，尚无真机事件链证明它们是本次首字冻结的唯一原因。

本轮把主Window与既有栅格附件根接到同一场景路由；实际Host会话通过原previewKey负责一次投递，原生编辑器raw回投期间直接交编辑器，不重复经过场景/Fcitx。真实Guest业务窗口按原有效性、模态和按键配对规则直接送原sink，不再受全局Android编辑器标志阻断。桌面/翻译快捷键、Back/系统按钮、旧焦点和Activity生命周期检查保留，原生平台回退在同一事件最多调用一次。未改Fcitx引擎、候选线程或Guest协议，不用重置候选掩盖断流。

物理来源沿原Host/Guest规则统一：ACTION_DOWN、真实非虚拟设备、SOURCE_KEYBOARD、非SOFT_KEYBOARD且非Back/系统键。Host真实编辑端点先标记physicalTyping再通知键盘收起；Guest先记当前物理代际、随后在真实已解析按键投递前收起。仅关闭键盘显示/运动/未发修饰键，不blur业务编辑器、不结束Fcitx组合，不改布局/位姿/入口偏好；仅连接、释放、系统按钮及自发虚拟按键不收起。原入口持续抑制到新的实际放置光标/编辑代际，候选刷新不恢复。

依据：工程BOM6.1.9不变，公开[AttachmentPanelBuilder 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)核对既有附件模型；中文llms.txt本轮不可读，未扩展语料或升级SDK。Android官方[Compose按键预览及消费](https://developer.android.com/develop/ui/compose/touch-input/keyboard-input/commands)和[KeyEvent](https://developer.android.com/reference/android/view/KeyEvent)用于现有输入根拦截和设备/软键语义。增加的Box仅作为已有附件内容的按键祖先，传递原最小约束，不新增focusTarget、编辑器、Surface或窗口。

最终Debug打包、规格源码编译及模块边界通过（317任务），三项物理来源规格只编译未执行，覆盖真实字母/修饰键、虚拟/软键排除、释放/系统按钮不接管；样式静态0错误/0警告，244项TODO与差异检查通过。中间一次构建遇到另一会话HandGestureProfiles临时类型不匹配，等待接口收敛后已重新构建通过，未修改其实现。成功APK快照经项目脚本保留数据--no-launch安装退出码0；未启动应用/Guest、注入输入、运行JVM或设备测试、截图/录制或Release，本轮无提交/push。

待用户手测：Full Linux浏览器等编辑区连续输入多字母拼音、候选持续更新、空格选词/退格/回车，以及英文连续输入；虚拟键盘展开后首次有效物理按下即收起、候选和当前编辑继续，原生编辑器同样接管；连接设备/释放/音量和虚拟键自身按击不误收起；物理输入期间入口不随候选刷新重现，真实重放光标后恢复；Shift/Ctrl组合、焦点在候选或键盘附件后的连续输入、返回及既有快捷键。首字候选冻结的最终根因与实际修复效果仍待原故障操作复验，未标已解决。

## Full物理键盘复验失败后的焦点与候选刷新修订

2026-11-17用户确认上一版仍无法连续物理输入、候选卡住，并补充英文模式在鼠标切换光标后有时连续输入、有时卡住。该事实说明故障不局限于Fcitx；上一轮统一主Window/附件按键路由没有消除原故障，不能标已解决。按[设计§3.1](../../design/input/SPATIAL-KEYBOARD.md#31-物理键盘接管)与[Plan](../../plans/input/SPATIAL-KEYBOARD-PLAN.md#物理键盘再次失败后的原生焦点与候选刷新修订)继续修订。

源码确认两个缺口：Guest点击原只更新场景/Wayland逻辑焦点，没有建立明确的Android物理键接收View；候选Compose内容变化也没有请求它自己的独立HardwareRenderer提交新帧。英文偶发失效不能由候选刷新单独解释，以上仍是静态定位，尚无逐键真机链路证明是唯一根因。同窗附属Host编辑结束返回Guest时，逻辑WindowId未变，原激活早退也可能漏恢复Guest编辑元数据。

现Stage主内容持有唯一透明、非编辑的原生按键View，仅在Guest拥有业务输入时可聚焦；真实Guest点击清理旧Host编辑并接回原生焦点，Host编辑交互释放该View，退出Stage解除引用。View不创建InputConnection、不请求系统IME、不新建Window/Surface，按Android官方[View按键与Pre-IME接口](https://developer.android.com/reference/android/view/View)接入既有场景路由，Back/系统键保留平台处理。按键最终仍经单一sink/Fcitx/Wayland路径，不新增Linux会话或输入协议。

同窗Host→Guest交接恢复合成器缓存的真实编辑元数据，重复同窗同敏感类别的编辑配置不再清组合；真实disable、新编辑代际及原敏感输入限制保持。候选实际所在栅格内按完整候选状态、光标、缩放和入口代际请求自身GPU帧，包含等长正文变化；Shared不新增该栅格请求。物理输入收起虚拟键盘的上轮行为保持。没有新增拒绝正常操作的校验，原模态、身份、生命周期和响应有效性检查保持。

新增DEBUG限频累计事件input_method_flow，记录原生焦点/端点回调、收到/未激活/排队/过期/回复/应用/提交请求/候选帧请求及重置、失败计数和标量状态；不含键码、输入正文、候选内容或设备身份。端点计数是回调次数，不是唯一物理键数量；帧计数仅代表请求，不证明真实GPU提交或头显可见，提交计数也不代表应用已接收。只读现存日志缺少本次逐键关联；查询时应用进程已退出，未启动重现、调用可启动进程的诊断入口或执行动态测试。

待用户手测：先用Full Linux浏览器英文连续输入，反复鼠标放置光标、切字段后继续输入，确认不再偶发卡住；再切内置拼音连续输入、退格、空格选词并确认候选随每次操作更新。展开虚拟键盘后转物理输入应只收起显示并保留编辑/组合，候选交互后可继续物理输入；同窗翻译等Host字段与Linux正文往返后也需继续输入。原故障操作通过前物理路径保持待验证，Full虚拟键盘既有用户验收不回退也不扩展。

最终Debug assemble、window-host规格源码编译和模块边界通过（317项任务）；重复编辑配置不清组合且既有候选选择保持有效的规格仅编译未执行。定向样式0错误/0警告，244项TODO及差异静态检查通过。首次最终构建遇到另一会话Canopy接口尚未接齐，等待后重试成功，未代改其桌面逻辑。成功APK快照经项目入口保留数据--no-launch仅安装退出码0；未启动应用/Guest、运行JVM或设备测试、注入输入、截图或执行Release，无提交/push，实际运行待用户复验。

## Full入口出现导致物理断流的附件焦点隔离

2026-11-17用户提供新的开关对照：关闭虚拟键盘入口时英文物理输入正常，开启后每次入口图标出现即不能输入。该证据把排查收敛到入口附件显示与键盘焦点；按钮自身原已设置Compose canFocus=false，但ModelGuestCandidates经默认ModelPanel创建独立SDK附件，公共路径未设置原生窗口不可聚焦，故仅修按钮或主Activity接收View不足。此前一轮的原生接收端/候选刷新不作为本次原故障已解决证据，本次修改效果仍需用户手测。

按[键盘设计§3.1](../../design/input/SPATIAL-KEYBOARD.md#31-物理键盘接管)、[Shell输入合同](../../design/desktop/shell/focus.md#10-输入焦点与坐标合同)与[Plan](../../plans/input/SPATIAL-KEYBOARD-PLAN.md#虚拟入口附件与业务键盘焦点隔离)增加ModelPanelPresentation/Entry的receivesKeyboardInput属性，默认false，与modal、指针捕获及显示前景分开。所有栅格附件经公共ModelRasterScope落实：标题/工具栏、键盘主体/拖条、入口/候选、区域控制与预览默认不接键盘；应用正文、附属翻译及业务对话框显式启用，Popup沿其显式focusable声明。非编辑附件不再额外建立Host编辑上下文；点击和虚拟键投递仍走原实际命中与原编辑会话，不让键盘按钮成为新的编辑器。

公共绑定只对其所属SDK附件根的WindowManager.LayoutParams设置或清除FLAG_NOT_FOCUSABLE，保留其余flag、SDK窗口类型、尺寸/布局、指针点击、模态阻挡、Surface和业务身份。附着及真实布局回调维持同一声明，只有bit变化才updateViewLayout；无每帧抢焦点、延时requestFocus、私有ViewAttachment接口或新窗口。卸载移除监听，退出动画中的旧附件不重新启用焦点，SDK复用宿主时由新模型重新应用自己的属性。WorkspaceAugment未指定focusable时Shared保留原true、Full模型默认false，显式值继续传递；Shared已验体验不据此重写。

依据：工程[Spatial BOM](../../../SpatialStudio/gradle/libs.versions.toml)仍6.1.9，项目无匹配.pico-env.json，不冒用全局知识版本；官方中文llms.txt不可读，精确版本[AttachmentPanelBuilder](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-attachment-panel-builder/index.html)可读但无焦点构造参数，精确SDK符号亦无公开附件焦点setter。采用Android公共[FLAG_NOT_FOCUSABLE](https://developer.android.com/reference/android/view/WindowManager.LayoutParams#FLAG_NOT_FOCUSABLE)和[WindowManager.updateViewLayout](https://developer.android.com/reference/android/view/ViewManager#updateViewLayout(android.view.View,%20android.view.ViewGroup.LayoutParams))，键盘焦点与触摸禁止是不同标志；不通过反射取得PhoneWindow，也不修改Stage主窗口。既有原生附件2996焦点事实仍见[系统IME研究§15](../../research/input/system-ime/focus.md#15-full键盘瞬现后的实际连接切换与支持边界)。

Debug打包、window-host既有规格源码编译及模块边界通过（317任务，16执行），未执行规格；定向样式0错误/0警告、244项TODO及差异静态通过。固定成功APK快照经项目入口保留数据--no-launch仅安装退出码0；未启动应用/Guest、注入输入、读取本次运行现场、截图或执行设备/JVM测试，无Release、提交或push。只调整用户明确要求的附件键盘能力范围，其他已有输入有效性/生命周期/模态校验保持。

待用户手测：Full英文保持入口开启，点击Linux输入框让图标出现后直接连续物理输入，多次改光标/切字段仍可输入；内置拼音在入口出现后连续组合、退格、选词并继续输入；点图标展开虚拟键盘、鼠标/手部点键及拖动仍可用，再转物理输入正常收起；翻译与内置文件字段可获得编辑焦点，候选或工具栏显示/点击不夺走该焦点。以原入口开关对照通过为本次核心验收，静态和安装不等于故障已解决。

---

[前篇：沉浸空间内置键盘与物理输入（1）](keyboard.md) · [后篇：共享空间独立键盘与修饰键（1）](shared.md)
