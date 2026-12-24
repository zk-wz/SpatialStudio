# 内置翻译的实现与验证边界

[应用与系统工具](README.md)

## Full Space 设置的 DeepSeek 输入框配色

2026-11-24 用户报告设置「功能」中的 DeepSeek API Key 输入框为黑色。锁定版 SpatialUI 的 TextField 默认底色和聚焦底色分别使用 `fillTertiary` 和 `fillSecondary`，在 Full Space 的离屏渲染中需要普通 RGBA 角色。输入框沿用现有 `workspaceComponentColors` 路径传入默认、聚焦、文字及错误颜色，Shared 使用 SDK 默认配置。输入、脱敏和保存保持原有流程。[TextField 6.1.9](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-text-field.html) · [Full 离屏颜色依据](../graphics/full-stage-raster-colors-animation.md)

## 功能与设计依据

翻译是APK内置能力，不安装Pot桌面程序、不创建Linux会话。用户给出的页面和状态规格为设计依据：右侧贴边附属面板，初始宽320dp、最大宽450dp、高为源窗80%，垂直中心与源窗对齐，绕左边缘向使用者折入20°，右下角直接在主体绘制缩放线标调整宽高；正文与控件指标整体为原80%，三服务首次均折叠，实际提交后展开结果；上方输入文字/框选图片，中间源语言默认“自动检测”、目标默认“自动选择”，中文译英文、英文及其它语言译中文；下方按DeepSeek、Bing、Google显示带品牌图标的独立圆角卡片，可折叠为单行；输入和结果左下角提供朗读、复制图标。按用户提供的Pot参考图使用白色背景、浅灰卡片与深一档灰色标题栏，复用文件/截图的原生控件，PicoTheme原生颜色角色不变。面板没有键盘入口或翻译按钮，输入框Enter提交，Ctrl+Enter在当前选区换行；软键盘发送动作也提交。

默认Alt+1划词翻译、Alt+2打开/关闭当前应用翻译面板、Alt+3框选后仅识字、Alt+4框选后识字并翻译。呼出范围为SpatialStudio持有的内容窗口，不拦截其它Android应用或整个PICO系统；首页及全部管理页不挂载翻译面板、不处理翻译快捷键；设置只负责配置。保持管理页截图排除规则。设置→功能的截图下方保存总开关、源/目标默认语言、翻译快捷键小标题及四项快捷键、服务选择小标题及三个服务开关；快捷键支持录入、移除、恢复默认，并与截图双向拒绝冲突。三个服务默认全开；识字模式初始全部收起，不请求翻译，展开一家才请求该服务，已完成结果收起再展开不重复请求。DeepSeek Key直接位于DeepSeek开关下方，启用才显示；输入仅限制512字符，异步加密保存不鉴权，隐藏/刷新不取消保存或清空已存值。编辑时显示首尾四位及中间星号，重进只显示脱敏预览，无校验按钮；仅真实翻译时检查空值、请求头格式及服务鉴权，DeepSeek卡片分别提示去设置填写或Key错误。

2026-10-30读取[官方中文llms索引](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)，语料声明OS6.1，项目BOM6.1.9、目标固件OS6.2.0。项目未发现.pico-env.json，不使用全局知识图谱代替项目版本证据。[Subwindow 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-subwindow.html)规定高度始终随父窗；因此使用现有侧边控制栏采用的公开Augment与WindowSizeBehaviors.Adaptive，锚点(1,0.5,0)、CenterLeft对齐及零纵向偏移在所有尺寸下保持垂直居中，由requiredSize更新尺寸，不宣称全局置顶能力。默认320dp宽、高随源窗80%；拖柄宽300～450dp、高240～1200dp，拖拽后不再自动随父窗高度。主体内右下角使用公开DialogWindowProvider取得主SDK对话窗，以精确Window.Callback接收角落触摸，避免Compose重排中断手势；只拦截拖柄开始的手势，退役或根脱离时精确恢复仍属于自己的委托，不向DecorView添加子View；DOWN记录实际显示尺寸与右/底抓取间距，MOVE使用事件局部坐标加固定间距约束新边缘，不使用rawY或当前root.height，也不对Y差显式乘二；SDK保持竖直中点，实际空间上下对称；MOVE实时提交目标尺寸；最终提交才等待空白、透明内容及完整内容帧，不在每个MOVE上阻塞等待。

2026-10-31核对同版[Augment.rotation3D](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)与[Subwindow旋转示例](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design.windows/-subwindow.html)，右侧面板使用Rotation3D(20f, -RotationAxis3D.Y, NormalizedPoint3D.Left)，作用于整个SDK子窗而非内容绘制层。侧栏订阅源窗UI生命周期的逻辑打开状态、实际子窗占位和实时宽度，打开时以(w+8)cos20°和(w+8)sin20°设置X/Z偏移，并绕自身左边缘采用相同朝向；8dp沿旋转后的主体右缘向外留白，计算同时保留实际原生子窗宽度，不受面板内顶部按钮影响；源窗未打开翻译时仍保留原12dp内嵌距离，展开按钮与箭头共享这一附属窗。关闭或禁用时，逻辑关闭立即禁用编辑/拖拽及原生窗口触摸；退出动画结束并移除SDK子窗，确认原生根脱离后才恢复原−12dp/0深度位置；Linux内容、内置文件和播放器共用该路径。侧栏翻译按钮在隐藏时执行空白输入翻译，已打开时再次点击关闭；Alt+2与工具栏共用togglePanel开关语义，不再清空已开面板后保持打开；面板打开时图标高亮，关闭翻译总开关时入口隐藏，点击仍核对总开关和快捷键录入隔离。工具栏最多四项（防误触、拖动滚动、全功能键盘、翻译），共用原生hover与点击就绪门控。官方中文llms索引仍声明OS6.1；项目无.pico-env.json，本次CLI检查的全局PICO_HOME/知识数据未就绪，未查询知识图谱或修改全局环境，使用同版官方接口及Debug编译核验，目标固件光学结果独立验收。

## 紧凑布局、外部按钮与分离

2026-10-31按用户要求调整：内容子树通过LocalDensity的80%密度统一缩放Compose尺寸、字体与图标，原生EditText同步使用12.8sp；外层面板真实默认宽320dp、高为源窗80%，手动拖拽限制不变。内容的左、上、右边距统一为10个内容dp；滚动条覆盖既有右侧10个内容dp的白色留白，不再额外挤出20dp空列，原生[ScrollIndicator](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/design/com.pico.spatial.ui.design/-scroll-indicator.html)只占留白，scrollingMarkSize至少72个内容dp，并按视口30%加长，关闭默认大交互padding，避免滑块覆盖卡片。输入整卡由圆角父层Responder与编辑子节点Trigger驱动同一原生高亮，语言栏左右两半各自使用裁切后的独立高亮；不再给编辑矩形追加默认高亮。服务标题先裁圆角，主体右下角绘制三条缩放线标，使用仅改变透明度的原生hover，不绘制圆片或矩形高亮；22.4dp主体内热区与缩放线标使用同一个窗口，不创建额外SDK输入窗；原生高亮由系统进程绘制，应用View抓图不能证明最终高亮形状。

附属模式的关闭与分离直接放入主面板顶部32dp固定留白，不再创建按钮专用Augment：分离位于左上角，关闭位于右上角，按钮各24×24dp，左右距边8dp、上下4dp，无独立白色底板或描边。顶部控件不随正文滚动，输入及滚动区域整体下移32dp；按钮、正文与右下缩放共享一个实际窗口、同一布局和同一硬件画面帧，避免独立窗口跟随尺寸更新时分离。主面板仍为完整10dp圆角、实际默认320dp宽，保持没有右侧透明扩展。独立翻译窗口不显示此自定义顶部区域，仍使用系统窗口控制。两种窗口均在原文输入框底部操作行左侧显示播放和复制，最右侧显示快捷键提示，弹层右缘与提示按钮对齐。分离按钮使用固定Google Material Icons的open_in_new原始路径，许可与hash沿用同一来源清单。点击分离后，通过同版[WindowContainer](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-window-container.html)注册translation Planar容器及非导出TranslationActivity，身份为HOST_TRANSLATION，出现在窗口管理但不新增应用中心卡片；独立窗使用中央透明frame及白色内容，不再创建额外关闭按钮，用户通过系统窗口控制关闭、移动和调整大小；大小边界经WindowContainerScope.windowConstraints传给SDK，与附属模式300～450dp宽、240～1200dp高的内容限制一致，加上当前透明frame。

TranslationSessions由SpatialWindowHost持有，每个稳定WindowId对应一个ViewModelStore。附属面板按源窗归属创建/释放，配置重建复用；分离同步迁移整个store到新的独立WindowId，不序列化/复制输入和结果，不取消或重新发送进行中的请求。SDK接受打开后源窗换为新的隐藏会话并解除旧Activity引用；同步打开失败时迁回原store。源窗关闭只释放自己的store，独立窗关闭或总开关关闭才清理独立会话及图像/请求；迟到旧端点不能释放新端点。Android进程被系统终止后不恢复未保存翻译正文，独立Activity若没有当前Host记录则退役，不创建空的伪恢复结果。

## 分离窗口的初始位置

当前已按用户反馈取消相对源窗右侧的特殊放置，translation WindowContainer不再配置placement回调，使用系统默认初始位置；同时删除放置交接、单飞限制、锚点缓存及诊断字段。保留原有实际尺寸和会话迁移，SDK接受创建后按原路径设置宽高，不猜测鼠标对应的世界坐标，不持续重定位已有窗口。

2026-10-31重新核对项目BOM6.1.9和官方[Placement工厂](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-companion/index.html)、[Orientation](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.dsl/-placement/-orientation/index.html)及[中文窗口声明](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_声明-windowcontainer.md)。该公开放置入口提供相对锚点窗口的上/下/左/右和一个dp间距，独立窗朝向仍由系统旋转至面向使用者；它不是任意XYZ/完整姿态的创建接口，也不能精确对齐鼠标射线落点或原20°子窗。现有Host鼠标MotionEvent属于窗口局部坐标，单独用XY无法确定世界深度；即使另外获得三维点，当前公开WindowContainer创建参数仍不能直接接受它。未找到与本项目Shared Space/Planar模型兼容、可验证的“按鼠标点几乎任意位置创建独立应用窗”接口；Stage/Entity/WorldAnchor的变换能力不能代替Shared Space窗口摆放。本结论限定当前版本与公开API，不声称系统内部或其它引擎绝对没有该能力。

用户实际反馈相对右侧规则仍乱飞，而上轮只证明SDK收到了正确锚点配置，没有世界坐标/最终光学重合度证据，不能把回调成功解释成定位精确。故不继续根据鼠标做未经验证的推算，恢复系统默认位置；不引入SDK升级、私有系统参数或Full Space改造。

## 快捷键复用与语言默认值

2026-11-01按用户最新要求，快捷键只处理当前源应用：Alt+1/3/4已有附属翻译则复用同一会话，否则新建该应用自己的附属面板，不枚举、选择、唤回或修改空间内的独立翻译窗。独立翻译Activity内的快捷键只操作自己。源窗缓存ViewModel每次仍核对WindowId归属，迁移后的旧引用不能拦截再次呼出；这是生命周期校验，不能删除。Alt+2未打开时显示空白输入，已打开时关闭当前会话；按下/释放沿既有按键归属去重，长按不反复切换；Alt+1读取当前源窗选区后填入并翻译，没有选区时安静显示空输入；Alt+3/4框选后识字/识字翻译。Alt+1/3/4复用已有面板并保留尺寸、居中和语言，不通过关闭再打开刷新；Alt+2是真正关闭，下一次打开按新会话默认值初始化；工具栏再次点击关闭自身附属面板。

划词先读取真实选区/Wayland PRIMARY，再请求输入焦点；截图完成源窗框选后才请求焦点，迟到图片仍按源WindowId与实际会话归属拒绝并回收。删除跨窗口独立翻译搜索、最近激活排序及快捷键显现逻辑，不改变用户从窗口管理主动召回的既有功能。

源/目标下拉均提供自动及20种语言：简体中文、繁体中文、英语、日语、韩语、法语、德语、西班牙语、俄语、葡萄牙语、意大利语、阿拉伯语、印地语、泰语、越南语、印度尼西亚语、土耳其语、马来语、荷兰语、波兰语。列表可滚动；设置→功能保存默认源/目标，不再显示“默认语言方向”标题或“中英互译”预设。旧配置、缺失或未知code回到自动，不在读取时写配置；保存沿用Mutex/AtomicFile，失败不发布新值。新开会话使用默认值，已打开会话保留当前选择。

独立Activity也由同一个WindowScreenshot承载按键、PixelCopy、框选和触摸，不再创建缺少capture回调的TranslationWindow；其ControlsPanel关闭附属翻译挂载，直接复用已转移的会话。源窗触发时仅填入自己的附属面板；在独立窗自身触发时读取其当前原生选区或截图其自身内容，截图前不清空被捕获的正文。截图中的Escape/Back先取消截图，避免直接关闭整个翻译会话。

输入光标由显式操作的inputFocusRequest驱动，等待真实原生Window焦点和可见性后调用[Android View.requestFocus](https://developer.android.com/reference/android/view/View#requestFocus())；文本、结果或布局变化不重复抢焦点。即使编辑端点尚未挂载，源主窗点击也会阻止旧操作随后申请焦点；新的明确快捷键或粘贴操作才解除阻止。原生[窗口失焦通知](https://developer.android.com/reference/android/view/ViewTreeObserver.OnWindowFocusChangeListener)及源主窗的明确主键点击均取消待执行请求、clearFocus、隐藏caret并释放编辑键盘端点；重新得到Window焦点不能单独恢复旧请求，再次点击编辑框或新快捷键可正常聚焦。UI控制器只弱引用对应编辑端点，不将View放入保留的ViewModel，销毁时解除监听。

Bing使用zh-Hans/zh-Hant，Google使用zh-CN/zh-TW，其余语言使用各服务代码；DeepSeek指令明确使用实际目标语言，不把所有非中文目标硬编码为英文。代码映射核对[Microsoft语言列表](https://learn.microsoft.com/en-us/azure/ai-services/translator/language-support)、[Google语言列表](https://docs.cloud.google.com/translate/docs/languages)、[Speech voice列表](https://learn.microsoft.com/en-us/azure/ai-services/speech-service/language-support?tabs=tts)及[DeepSeek请求契约](https://api-docs.deepseek.com/api/create-chat-completion/)。官方付费API的语言表仅作为映射依据，未逐一证明当前网页端点/voice可用；服务失败仍明确提示。自动源语言传给服务自身检测，本地脚本判断只决定自动目标及自动朗读voice，不能分辨所有拉丁字母语言或纯汉字日文。新增语言不扩大现有中文/拉丁OCR模型能力。

## 缩放抽搐的原因与修复

当前只创建一个翻译Augment，输入框、顶部按钮、正文与主体内22.4dp缩放热区同根；不创建独立拖柄窗。空间锚点保持anchor=(1,.5,0)、CenterLeft、offset=(0,0,0)，与源窗竖直中点对齐；翻译面板和工具栏均恢复绕Left折入20°，工具栏按主体右缘更新X/Z偏移。大小变化只改变内容尺寸状态，不按宽度追加X偏移或改空间锚点。

按用户要求恢复官方[Augment 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)的内容自适应路径：windowSizeBehaviors=WindowSizeBehaviors.Adaptive，根内容用Modifier.size(panelSize.width.dp,panelSize.height.dp)声明状态宽高，Compose在SDK约束内测量，SDK根据实际测量更新原生窗口尺寸。应用不再调用Window.setLayout、改LayoutParams.width/height、拦截onWindowAttributesChanged宽高或设置原生gravity；移除TranslationWindowSizeOwner、OnPreDraw取消绘制、requiredSize强制溢出和相关测试/标记。不是固定大透明画布或仅改变可见区域；真实Augment仍随内容大小变化。源窗默认高度、配置恢复、拖动和超时恢复均只改变同一内容状态。

手势仍由应用计算，通过公开DialogWindowProvider取得精确SDK对话窗，以Window.Callback仅接管从角落开始的完整触摸流，不干预SDK属性回调或改DecorView层级。DOWN记录实际宽高与局部坐标形成固定右/底抓取间距，MOVE约束W=x_event+(W0−x0)、H=y_event+(H0−y0)，不使用rawY/变化中的root.height或显式两倍局部Y差。宽300～450dp、高240～1200dp，实际像素量化、每显示帧最多发布一次最新目标，按eventTimeNanos拒绝比已接受样本更早的旧事件，等时间戳仍允许。

TranslationResizeQueue只串行更新resizePreview目标状态，SDK自动测量/布局不被应用阻断；观察实际根宽高及硬件frame-commit后再处理最新目标，等待只保留最新待处理尺寸。UP读取最终目标、取消待发布预览并保存最终宽高；CANCEL恢复按下尺寸。超时丢弃待处理目标、将实际宽高恢复到内容状态并消费旧手势尾部，不额外调用原生尺寸接口。Android帧提交仍不等同于PICO空间/输入映射的原子事务，不以本地检查承诺真实空间稳定。

用户在d44ce955版本确认纵向不再抖动：旧H_next=H0+2(y−y0)在居中顶边移动时会产生H_next=H_n+2d的正反馈；当前固定抓取间距模型在固定鼠标时系数为1/2并收敛。本地回归保留旧规则560→640、新规则稳定564、上下位移及整数像素误差≤1px。此用户确认与公式修订保留，不因尺寸路径调整撤销。

用户确认原生LEFT、串行版496ed972、原生owner版79e5a8b9与绘制门控版7b1e6f07均未解决横向原故障，且补充整窗瞬间越界、UI横向拉伸。此前DialogWrapper构造CENTER会被AugmentDefaults覆盖为START|TOP，不能把构造值当作Augment实际水平居中的根因；原生owner与取消绘制也没有真机改善证据，现均移除。早期用过Adaptive不等于当前公式下的纯官方路径已通过有效真机验收，当前仍待用户手测；用户明确选择保持原生窗口随拖动变化，不采用固定画布/透明区穿透方案。

按用户最新指令停止限速任务（未加入限速代码），恢复真实卸载的纯色缩放：resizePreview存在时，整个TranslationPanelBody不参与组合，输入框/图片/卡片/顶部按键/滚动条/缩放角标及其AndroidView与hover全部销毁；仅保留同一Adaptive Augment内一个Modifier.size驱动的Spacer叶节点，一次白色圆角绘制随真实尺寸变化。不是覆盖白层、隐藏透明度或保留内容树跳过绘制。原生Window.Callback保留已捕获手势，MOVE/UP无需被移除的角标View。首次尺寸更新前等待空组合应用及原尺寸纯色硬件帧，之后按已有队列更新真实尺寸；UP/CANCEL最终纯色尺寸帧提交后才重建正文，底层保持纯色并等重建首帧，240ms渐显后再恢复工具栏。正文、图片、结果仍由ViewModel持有，滚动与选区对象在条件分支之外，重建不重新抢焦点。侧边工具栏的整个Augment也从组合移除，生命周期仅记录内部实际宽度，缩放/恢复阶段不发布逐次宽度或创建工具栏；恢复完成才一次发布最终宽度。原生attach/detach仍负责真实占位，关闭禁触摸及原箭头退场门控保留。

横纵差异仍为竖向中心固定、横向左侧中点固定；几何上宽度改变会改变中心X位置，20°时还会改变中心Z，而高度改变保持中心不动。此前将横向跳动归因于折角相关中心/画面不同步的解释没有实测证明。用户已确认0°平面同样跳动，因此20°折角不是出现此故障的必要条件，不能继续将其当作已证根因；不据此推导其它层已被定位或原故障已解决。


2026-11-01用户确认平面对照21ba106a同样存在左缘跳动，要求结束此类测试并恢复20°，拖拽纯色保留。临时Debug TRANSLATION_FOLD_DEGREES配置及0°分支/预期已清理，共享translationFoldDegrees恢复20f，主面板Rotation3D绕左边折入20°、侧栏恢复相同旋转和(W+8)cos20°/(W+8)sin20°偏移；只构建/安装，不新增对照或动态测试。纯色真实卸载、有效手势公式、官方Adaptive及左侧中点锚定均保持，当前左缘跳动仍未解决。

## 输入、识字与服务边界

划词使用[Wayland PRIMARY上游协议](https://gitlab.freedesktop.org/wayland/wayland-protocols/-/blob/main/unstable/primary-selection/primary-selection-unstable-v1.xml)与锁定Smithay的PrimarySelectionState，只保存来源及稳定WindowId，显式触发才读取；校验当前焦点和选区所属窗口，不模拟Ctrl+C、不读取旧剪贴板、不按应用名分支。FD读取离开合成器线程，最多64KiB/1.5秒，同时一个；不支持协议或没有有效选区时保留空输入，不再展示无选区提示；Host原生编辑框读取实际选区。

OCR按[ML Kit Android官方文档](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)使用text-recognition-chinese:16.0.1打包模型，支持中文与拉丁文字，不依赖GMS动态下载。版本、AAR摘要和ML Kit Terms of Service记入versions/manifest.json；非开源模型依赖提供离线识字，每次显式框选才创建识别器，完成关闭，不上传图片。最终APK内按mlkit/ocr/tflite名称匹配的28个原生库与模型资产合计13,555,104字节、ZIP内6,644,717字节，不含DEX开销；没有持续识字循环，网络服务最多三个工作线程。图像只在面板内存持有，关闭及替换清理；识字失败时可改用文字输入，不把失败冒充空白成功。

DeepSeek依据[当前模型说明](https://api-docs.deepseek.com/quick_start/pricing/)和[Chat Completions](https://api-docs.deepseek.com/api/create-chat-completion/)调用deepseek-flash，关闭thinking、只返回译文。Key由AndroidKeyStore AES/GCM加密，以AtomicFile写入noBackupFilesDir，不进入普通偏好、备份、SavedState或日志，不回填明文。仅限制最大输入长度并保存，不发起/models预校验；仅实际翻译检查格式及鉴权；UI状态只保留脱敏预览，临时草稿不进SavedState。仅显式翻译或展开识字结果的某个服务时向所选服务发送文字；编辑、关闭及新请求取消旧任务并隔离迟到结果，各服务独立报告错误。

Bing、Google使用网页服务，不保证官方付费API的稳定性。参考[Pot服务目录](https://github.com/pot-app/pot-desktop/tree/master/src/services/translate)核对端点，未引入其源文件或代码依赖；主机请求确认Google的translate_a/single接受POST，Pot旧Edge授权端点返回404；Bing改从cn.bing.com/translator取得当次会话参数，再POST同源ttranslatev3。两个当前路径主机请求均成功，不据此认定真机网络可达。请求有超时、1MiB响应上限、三线程与有界队列；禁止自动跳转泄露鉴权，日志不含正文、图像、凭据或带文字的URL。

朗读仅由小喇叭按钮显式发起，使用Bing网页tfettts与当前会话参数，按当前所选语言映射voice及locale，例如中文XiaoxiaoNeural、英文AriaNeural、日文NanamiNeural；结果朗读使用实际目标语言，自动输入仅按文字脚本推断voice；设备没有Android TTS服务，不能仅提供无效系统TTS入口。按不超过800字符且不切断代理对的片段顺序朗读，MP3响应上限2MiB，在MediaDataSource内存中交给MediaPlayer，无临时音频文件。再次点击同一按钮停止，换文本、后台或关闭面板取消并释放播放器与瞬时音频焦点；失败短提示，不自动改用其它服务。

侧栏翻译图标使用Apache-2.0许可的[Google Material Icons固定提交](https://github.com/google/material-design-icons/tree/10ecc14790612ca8fd164e3f4ffe9c16fc50d5b7)，保持原始24×24路径，来源/hash与许可证置于translation-icons资产目录，运行时沿用侧栏白/蓝语义着色。品牌图标来源为MIT许可的[lobehub/lobe-icons固定提交](https://github.com/lobehub/lobe-icons/tree/8b7bbc433d38437fa2b0cca58ae896917162b812)，保留许可证与来源/摘要，SVG转Android VectorDrawable；Bing采用单色标识，Google与DeepSeek保留品牌色。朗读、复制、折叠与交换语言为原生向量图标。

## 验证要求

必需验证为最终Debug面板、输入与中英方向、两个框选入口、仅识字不请求翻译、选区归属、拖柄、设置提交/冲突/失败及取消隔离。先复用一个自有窗口；PRIMARY若需Linux源窗，串行切换并记录预算。主机编译与端点请求不替代目标设备证据。头显层距、实体键盘及Android Release未证明；设备结果统一写入应用与窗口真机分册。

## 动画、设置下拉与剪贴板图片

附属面板保留固定SDK窗口与居中姿态，在真实完整透明首帧提交后才开始280ms左侧滑入及淡入，关闭180ms反向退出；初次布局/图标初始化不占用入场时间。卡片展开、折叠、服务显隐、图片预览及识别状态采用240ms高度/140ms透明过渡，结果加载、文本、错误用AnimatedContent淡变及展开区域内部animateContentSize调整实际内容高度，卡片外层不再重复缓动收展高度；箭头与展开动画同步，Full通过已有画面请求逐帧提交；不逐帧改变系统窗口尺寸。出场快照保留预览位图引用，不能提前recycle正在绘制的旧图。

设置删除“默认语言方向”和“中英互译”两行；源/目标默认选择仍可保存，缺省均auto。设置和面板共用FileManagerMenu/SpatialPopup，下拉锚定当前按钮右下方，点外部或Back关闭，不使用居中对话框。

原生编辑框显式Ctrl+V或粘贴菜单通过[TextView粘贴入口](https://developer.android.com/reference/android/widget/TextView#onTextContextMenuItem(int))分流单张content图片；纯文本保持Android原生粘贴，不监听剪贴板、不在焦点变化时读取。PNG最多16MiB/2000万像素，经已有封印FD及共享隔离解码器；其它image MIME仅在提供者可通过[openTypedAssetFileDescriptor](https://developer.android.com/reference/android/content/ContentResolver#openTypedAssetFileDescriptor(android.net.Uri,%20java.lang.String,%20android.os.Bundle))输出PNG时接收，不在主进程解析不可信图像。粘贴显示有界预览并立即进行本地OCR，不发翻译请求；识别期间Enter/软键盘发送忽略，识别完成后Enter才翻译文字，Ctrl+Enter仍换行，不显示回车识别提示。空白OCR结果显示“未识别到文字”，回车保持该提示且不翻译。预览右上提供24dp圆形清除按钮，使用比输入框#EEEEEE更深的#DDDDDD底色及深色叉号；识别中清除取消任务并隔离迟到结果，已识别或编辑文字保留，原图由OCR所有者回收，退场预览快照自然释放，失败明确提示。

## 退出占位与箭头恢复

2026-11-01静态定位：此前关闭只更新visible，箭头立即回源窗右缘，而面板仍在180ms退出；退出清理放在SideEffect读取isIdle，动画在子级更新时父级不一定重组，透明且吞指针的子窗可能长时间残留。最新改为LaunchedEffect/snapshotFlow持续等待退出完成，再撤下SDK Augment；退场时设置所属原生Window的FLAG_NOT_TOUCHABLE并停用焦点/缩放，不只把像素透明。

TranslationPanelLifecycle仅保存UI逻辑状态和原生占位宽度，不保存正文；TranslationPanelAttachment按真实attach/layout/detach更新，Composition销毁不提前宣称原生子窗消失。关闭期间侧栏保持在尚存子窗右缘，真实detach后才回位，旧窗口迟到detach不能清除新窗口占位。侧栏位移变化清除旧悬停/展开状态，等待新位置的实际帧提交后显示箭头，必须有新的鼠标移动才重开，避免点击一下才更新。本轮按用户要求仅静态检查和Debug构建，不安装或真机复验；此前动画和再聚焦的失败记录不改为通过。

