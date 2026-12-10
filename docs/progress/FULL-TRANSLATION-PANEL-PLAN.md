# Full翻译面板修订Plan

依据[空间Shell附件设计§9](../design/SPATIAL-SHELL.md#accessories)及[实现映射](../design/SPATIAL-SHELL-IMPLEMENTATION.md)。2026-11-17用户复验上一版：离开源窗焦点翻译即隐藏，面板内自定义右下角缩放严重卡顿且左边框抖动。用户纠正Full必须复用普通窗口外角，附着时仅右上/右下两角、左边固定、上下对称增长；展开后持续存在，关闭/分离才结束本次附着显示。原故障未解决，本轮运行待用户复验。

实施顺序：取消翻译挂载的焦点条件及OPTIONAL_TOOL选中曝光条件；将ShellWindowFrame的既有角标、热区、hover/绘制/遮挡和捕获用于附件，角集合为右上/右下；沿ModelGesturePlane和ModelResizeMotion计算固定左边及中线的空间尺寸草稿，拖动仅更新原GPU灰色预览与外角，不改变Compose实际尺寸，UP只提交最终宽高并等待实际尺寸帧；删除FullTranslationPanel内自定义pointerInput/线标/灰色Spacer及其专用参数，原320×600dp/20°折角/分离尺度保持；完成Debug及规格源码编译、模块边界、样式/TODO/差异静态检查，保留数据仅安装不启动。

机制调查：Full翻译同时受WindowModelActions的focused提前返回与OPTIONAL_TOOL管理成员selected曝光约束；旧缩放每MOVE改变Compose尺寸，移动中的面板局部坐标参与下一次计算，造成布局/目标替换开销和左边抖动风险。改为固定起始空间平面，左侧铰链及中线是几何不变量；只在最终提交重测正文，保留原宽高限制、模态/实际帧/窗口交互检查，不新增业务拒绝条件。官方[6.1.9 Augment](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)与既有真机外框/拖动证据复用，BOM仍6.1.9；不扩展Shared行为或额外开窗验证。

空白展开补充：用户同时报告空白时展开卡一下，源码确认首次创建Android编辑器和GPU栅格，进入动画此前先于真实内容帧计时；TranslationSpeech初始stop即使从未朗读仍初始化音频对象并调用abandonAudioFocusRequest。改为真实首帧后开始进入，音频首次朗读时再初始化且只配对释放实际持有的焦点；未使用源窗只观察existingModel，避免移除focused条件后预建全部会话。依据[Android音频焦点合同](https://developer.android.com/reference/android/media/AudioManager#abandonAudioFocusRequest(android.media.AudioFocusRequest))与既有Host首帧路径；无运行Trace，不声称这是唯一根因或体感已通过。

交付状态：最终Debug/窗口规格源码编译及模块边界317任务通过，样式0错误/0警告、244项TODO及本轮差异静态通过；已保留数据--no-launch仅安装成功。未获本轮Agent测试授权，不运行单测或设备测试，Release不在范围。用户手测：切到别窗仍保留翻译；右侧两个外角与普通窗口样式一致、面板内无角标；拖动左边固定、上下对称、松手仅一次正文恢复，草稿/结果/滚动/选区保持；关闭重开、源最小化/恢复、分离及当时版本的回附正常（回附现已移除，见下文独立窗口简化）。编译/安装不能证明卡顿或抖动已消除。

## 松手恢复、角标与输入焦点修订

2026-11-18用户报告外角缩放松手后长时间才恢复、恢复后角标消失，并报告点击输入框后物理键仍进入源窗。只读现存状态：当前进程及Full场景仍存活，crash缓冲区无记录，本次快照中翻译已关闭，不能据此声称排除历史崩溃或已经复现原操作。

源码确认ModelPanelResize.canResize错误地在事务结束后仍用released阻挡新缩放；WAITING_FRAME又以包含panelVisible的framePrepared确认真实内容，把可见性与帧完成混在一起，且最终提交没有显式请求绘制。修订沿普通窗口canBegin/事务忙态恢复角标，以已有contentFrameCommitted和精确目标像素确认实际GPU内容帧，提交后请求所属raster绘制，不修改8秒错误期限或降低尺寸/真实帧条件。增加一次超时摘要供后续定位，不能用超时冒充完成。

输入修订复用HostTextInput：Full编辑上下文在同一活动Stage/所属源焦点内保留编辑租约，实际编辑框指针点击重新建立其本地InputConnection/会话，不仅依赖一次onFocusChanged及SDK代理原生Window焦点；真实失焦/暂停/源切换仍释放。翻译显式打开的焦点请求消费同一租约，缩放不自动重新聚焦或把字符转发给Guest。补精确规格源码，完成Debug、静态及仅安装后交用户手动复验；不自动运行单测或设备操作。

本次静态交付：Debug及窗口规格源码编译/模块边界317任务通过，样式0错误/0警告、244项TODO及本轮差异静态通过；已保留数据--no-launch仅安装成功。未启动或运行测试，Release不在范围，按本节三项用户反馈原位复验。

## 同一源窗口的候选互斥

2026-11-18用户报告翻译输入时翻译与源Linux窗口同时出现候选，怀疑两套应用无法互斥。源码确认附属翻译复用源WindowId，ModelGuestCandidates仅用该ID匹配全局候选而没有排除HostTextInput会话；现有ChineseInputController.bindHost已经单路接管key/preedit/commit，不支持“重复候选即两边同时收字”的结论。

依据[统一输入设计§3](../design/UNIFIED-INPUT-METHOD.md#3-编辑候选与坐标合同)，Guest端点的有效编辑、cursor及keyboardControl统一排除当前Host会话；保留真实Guest元数据，实际点击回正文后沿原流程恢复。候选附件退出即时完成，不让淡出残影造成双候选；旧Guest图标回调检查同一会话归属，不清除输入数据或伪造Guest光标。完成静态/Debug/规格源码编译、模块边界与仅安装后交用户复验；未授权自动测试，Release不在范围。

本次交付：Debug及窗口模块规格源码编译/模块边界317任务、244项TODO及本轮差异静态通过；补现有桌面规格缺失的JUnit导入。已保留数据--no-launch仅安装成功，未启动或执行测试，双向切换及候选单次上屏待用户手动复验。


## 关闭翻译后交还 Linux 输入法

用户反馈在 Linux 输入框使用内置输入法后，从侧栏打开附属翻译，将焦点置于翻译输入框，再从侧栏关闭，源窗只能收到原始按键，Shift 无法切换中英文。根据[统一输入设计§3](../design/UNIFIED-INPUT-METHOD.md#3-编辑候选与坐标合同)，由公共输入控制器保留合成器报告的 Guest 焦点与编辑状态，Host 暂时占用引擎，结束时退役自己的组合和待投递工作。用规格覆盖同一 ID 交接、Shift 配对、Host 占用期间的真实 Guest 失焦或禁用及迟到的旧编辑器释放，再编译 Debug 并保留数据仅安装。

公共控制器已完成交接调整。Debug 构建、窗口规格源码编译、模块边界及保留数据仅安装通过，原侧栏操作待用户手测。见[交付记录](../research/device-validation-phase6.md#关闭附属翻译后恢复-linux-输入法)。

## 独立窗口简化

按用户要求落实[Shell设计§9](../design/SPATIAL-SHELL.md#9-附件关系与业务连续性)：删除独立翻译自定义顶部标题及四种策略控件，移除策略声明、关系记录、逐帧跟随、回附、源窗关闭与显隐联动及专用调试入口。保留分离时实际尺寸/位姿种子、既有会话移交和失败恢复；会话表自身可观察，原面板在移交后结束呈现，独立窗使用普通窗口框架。保持其它窗口吸附与管理布局。

交付顺序：删除策略专用实现及测试，更新全部调用者和有效文档，静态核对并编译 Debug、检查模块边界，仅安装不启动。待用户手测分离后顶部无额外区域、草稿及结果保留、原窗移动/收纳/关闭不影响独立窗、原窗再次打开翻译形成独立新会话，以及独立窗正常移动、缩放和关闭。

最终交付：Debug 编译打包及模块边界检查317任务通过，定向SpatialUI样式检查0错误/0警告，差异静态检查通过；最终APK保留数据仅安装成功，未启动或运行测试，等待上述用户手测。

## 翻译服务卡片收展响应

用户报告点击服务旁折叠按钮总会先卡一下才显示内容。沿[翻译动画合同](../research/translation.md#动画设置下拉与剪贴板图片)，源码明确外层animateContentSize重复缓动内层TranslationExpand逐帧产生的高度。删除卡片外层尺寸动画，仅在展开区域内部真实翻译结果尺寸变化时保留原高度动画；Full沿已有ModelPresentationFrame提交箭头和内容动画帧。保持240ms高度和140ms淡入淡出、选区、复制/朗读及按需请求语义；不增加预加载、网络请求或改变空间窗口尺寸。未取得性能Trace，不把静态发现标成唯一实测根因。

静态与Debug仅安装后，用户在任一原有翻译窗中有结果时反复折叠和展开服务、另开未请求服务检查加载状态和返回结果，确认点击即开始过渡、箭头与正文同步、无明显停顿，原功能保持。

交付：Debug 编译打包及模块边界318任务通过，定向SpatialUI样式0错误/0警告、差异静态通过；保留数据仅安装成功。未启动或执行测试，待用户手测原停顿。

## 设置独立语言选择器

依据[设置入口设计](../design/SPATIAL-DESKTOP.md#entry-points)，保留源/目标的已有语言集合、默认值与原子保存，拆分为设置标准对齐行和等宽按钮，设置专属玻璃下拉使用ManagementButton选中态及列表滚动。将既有文件弹窗的通用运输和过渡提为WorkspaceAnimatedPopup，原调用保留原素材和输入合同；设置不再消费TranslationLanguageDropdown，翻译窗及文件菜单视觉不变。沿用现有弹窗点外/返回关闭规格，静态样式、Debug组装和仅安装；用户手测两空间下拉布局、选中状态及保存。

2026-12-10 交付：差异、定向SpatialUI样式（0错误/0警告）、模块边界与Debug组装（318项任务）、保留数据仅安装通过。Shared下拉沿系统玻璃，Full使用管理面板同款材质，共用已有PicoTheme、管理按钮和运输动画；未新增校验、未启动或运行测试，实际风格、菜单选择与点外关闭待用户手测。

按用户补充要求在源语言、目标语言上方增加「翻译语言」小标题，复用原ManagementSubheading，与快捷键和服务选择同级，中英文同步；其他排版和交互不变。

交付：定向样式0错误/0警告、差异、模块边界、Debug组装及保留数据仅安装通过，未运行测试，待用户查看。
