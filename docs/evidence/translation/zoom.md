# 翻译缩放与图片识别

[窗口翻译与输入焦点](README.md)

## 翻译本窗快捷键设置图片粘贴与失焦

2026-11-01，目标沿用本册Swan/Android16/PICO OS6.2.0，PICO BOM6.1.9；仅Debug，本地testing，Android Release及头显光学体验不在本轮。新增要求为快捷键只操作当前应用附属会话、锚定语言下拉与Key延后鉴权、显式图片粘贴后Enter识字翻译、点击主窗/切换窗口停掉光标及完整UI过渡；取消跨窗独立翻译复用要求。

静态：translation11项及spatial-window-host175项JVM、最终Debug/AndroidTest构建、模块边界、设计样式（0错误/0警告）、TODO与diff检查通过。Key编辑仅限长并串行加密保存，隐藏DeepSeek字段不取消保存；不发起/models预校验，真实翻译检查空值/请求头安全及实际服务鉴权。PNG复用封印FD/隔离解码，不在主进程解析；其它格式仅接受提供者输出PNG转换。

中间Debug `b43e6a510d084b334f78c26be9392dc5d94cfb29a6742b74466820ca92e1ba06` 的本窗路由、源主窗点击取消光标、布局后不抢回、原生失焦通知、图片预览等待Enter、本地OCR及源/独立窗自身四项快捷键通过；其中原生失焦通知由应用输入注入，不能代表实体跨窗点击。设置2项通过脱敏预览、重进、DeepSeek开关显隐保留密文、两个语言下拉外部关闭。

统一Debug `c8f29ab00ea6def40c03ca3d5f2e445f9f3b414a8cff461bc5ba573e73985df5` 保留数据安装后4项检查中设置2项通过；动画加载至长结果高度断言失败，源主窗点击/调整布局后再次Alt+2恢复光标超时。安装前后摘要一致，未被其它安装打断；不将这两项记为完成。此前逐帧检查已确认完整面板从负640px经多个中间位置至0，卡片展开也有中间尺寸；早期遍历所有视图的采样过慢及一次并行包更新中断均不计通过。

针对失败的静态修正：卡片容器使用animateContentSize，采样改为实际绘制bounds，避免把内部内容目标高度当作显示高度；原生失焦仅取消当时请求，明确主窗点击另行阻止未挂载端点的旧操作，新快捷键解除阻止，避免重排失焦污染下一次显式请求。用户要求先完成静态、等待几分钟再集中验证；随后 `1c67890a2f664b7a36ff587cc1205282de9fabd2814a2ae0a3d492433978b9f7` 的两项定向复验仍失败（卡片展开显示边界断言、Alt+2再聚焦），前后安装摘要一致，保留失败，不以构建通过覆盖。用户随后明确只做静态排查修复，设备操作停止。

## 翻译缩放固定输入平面与松手提交

后续状态：用户已明确否决固定原生窗/松手才改变大小的交互；以下仅为旧APK验证事实，当前实现与交接见[实时纯色缩放](#翻译实时纯色缩放与图片识别交接)。

2026-11-01，用户在最新安装版再次实测右下拖拽抽搐，旧时间戳/单帧门控不能视为原故障已解决。目标为同本册Swan/Android16/PICO OS6.2.0，BOM6.1.9；本轮仅Debug，Android Release不在范围。未找到能证明当前Planar子窗几何、射线局部坐标与应用buffer同步的公开事务接口；SDK文档明确SpatialPointerInfo为视图坐标，不能仅改用通用拖拽回调即宣称问题消失。

实现选择固定按下至松手阶段的原生子窗及输入平面，MOVE只更新目标尺寸，不读变化中的root.height。内容保持原布局及快照并停止绘制，显示白色主体、目标尺寸提示与原角标；UP取最后位置一次提交最终尺寸，先确认目标空白硬件帧再恢复最新内容/确认内容帧；CANCEL不提交，超时如实记录并按实际几何恢复。单一Augment、主体内角标、20°折角与CenterLeft竖直居中保留，未新增输入窗/透明最大画布/产品GPU回读。交互明确为“拖动预览、松手生效”，不等同于实时原生缩放已解决。

静态：translation11项及spatial-window-host183项JVM、Debug和AndroidTest、模块边界通过，样式0错误/0警告，TODO/diff通过。最终Debug SHA-256为`c819b01011dde2befdf86bc2498aae4cdbf6aafedbcd73969e0e3debdb0dcd8d`，通过项目ADB入口install -r保留数据安装，安装前后主APK/测试APK摘要与冻结产物一致，没有并行安装覆盖；未清除应用数据、rootfs或Linux home。

定向设备用例使用一个自有文件源窗及其附属面板，translationChecks=center，3.693秒/1项通过：按下后实际原生宽高固定；四个画面采样位置为白色，内容不随MOVE拉伸；微移/保持/大幅预览均不改变原生窗大小；UP故意使用不同于最后MOVE的位置，最终宽度=初始−10px、高度=初始−16px，原文本/同一编辑器及SDK中点参数保留；再预览后CANCEL不改变尺寸。结束关闭自建窗口并恢复默认语言配置，清理自有缓存图；未追加其它窗口矩阵或重复服务验证。

范围：这是目标真机的应用输入注入、实际布局、应用取像与硬件帧提交证据；没有实体鼠标或射线光学手感验收，用户对松手生效的交互取舍仍待确认。后续筛选logcat的辅助读取15秒超时，未据此宣称无帧超时事件，也未重装或重跑测试。此前动画/再聚焦失败仍按原范围开放。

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

## 翻译缩放期卸载工具栏与准备门控

2026-11-01，用户确认卸载正文后仍抽搐，要求继续静态降低subwindow开销，缩放时隐藏旁边功能框、确认大小后再显示，动态验证由用户执行。本轮同Swan/Android16/PICO OS6.2.0、BOM6.1.9，仅Debug，不运行仪器测试或开窗。

静态确认原链路为翻译主体OnLayout→TranslationPanelLifecycle发布每次实际宽度→工具栏placementKey变化→NativeWindowSidePanel重启重定位、箭头动画及帧提交等待。这是确定的额外开销；没有实测证据将其标为抽搐根因。现缩放开始按精确主根发布resizing，WindowSideControls条件移除整个工具栏Augment与NativeWindowSidePanel，保留防误触/锁定业务状态，缩放期间冻结对外宽度通知，主窗layout仅内部保留最新实际尺寸，不再逐次触发工具栏跟随。

新增PREPARING：原生手势先保留最新目标，不修改尺寸；等待正文退出组合、编辑器/顶部按键从真实View树移除、工具栏原生根实际detach及初始尺寸白色硬件帧提交后，才回放最新目标并开始实时改尺寸。提前UP/CANCEL也等待同一准备结果，最终位置不丢。准备失败恢复并记录stage=prepare，不在未经确认的情况下开始改尺寸。松手最终几何/正文重建/渐显及内容帧完成后才发布最终宽度并重建工具栏；取消/关闭/配置重建按精确端点清理，旧token不能提前显现新一次缩放的工具栏。

窗口模块186项JVM、Debug构建、现有AndroidTest编译及模块边界通过；新增测试覆盖宽度通知冻结/最终发布、多原生工具栏根detach及旧缩放token隔离。样式0错误/0警告，TODO/diff通过。官方中文llms索引本次读取失败，使用同版[Augment 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)及现有原生attach/detach约定核对，不改SDK版本或全局知识环境。

最终Debug SHA-256为`25bc5ca729cbbf6d8dac41c811df33f430b99c814ec587de1049a6d82d8a4190`，经项目ADB包装install -r一次成功，核对已安装base.apk摘要一致；未清除应用数据、rootfs及Linux home，未安装测试APK、未调用instrumentation或smoke、未主动开窗，Android Release不在本轮。缩放真实稳定性、准备阶段延迟、工具栏退役/恢复与最终光学体验交用户手动确认，原抽搐未标已解决。

## 翻译白屏最小绘制与SDK缩放方案核对

2026-11-01，用户复报卸载正文/工具栏后仍抖，并指出角标始终存在，要求关注实际开销并核对SDK方案。本轮仅静态审查/构建/安装，目标仍Swan/Android16/PICO OS6.2.0、BOM6.1.9，Android Release和动态验证均不在范围。

修复：拖动白屏分支现为单个Spacer叶节点加一次drawRoundRect，不再创建子布局、角标、两层裁切、内容graphicsLayer、hover或Compose指针循环；正常态角标仅负责起始命中，完整MOVE/UP由已捕获的主Window.Callback继续接收。原生目标按实际像素量化，postOnAnimation每显示帧最多提交一次最新尺寸，UP直接计算最终目标并取消排队预览；正文/工具栏卸载与准备帧门控沿用，最终内容恢复后重建。

SDK核对：实际com.pico.spatial.ui:foundation:6.1.9的DialogLayout按内容测量并调用Window.setLayout，DialogWrapper确为Gravity.CENTER；Compose fork 1.2.5并非该类所属制品，研究说明已纠正。公开Augment Adaptive支持内容尺寸驱动，故requiredSize使用路径有SDK依据；但右下自绘拖柄、Window.Callback及坐标换算是应用实现，不能称为系统原生缩放。resizeCurrentWindowContainer针对所属主容器，不能直接拿来缩放Augment；设计Subwindow强制父窗高度也不符合当前独立宽高要求。通用detectSpatialDragGesture仍使用当前/上一view位置差，不提供连续子窗resize与输入映射同步保证，未盲目替换。

此前Gravity.CENTER推导rawY为空间不变坐标的结论撤回：Android raw坐标属于显示，不等于PICO世界或不变输入平面，SDK position3D亦明确为view坐标。尺寸接口路径合规不能证明当前自定义手势稳定；原生窗口测量、Surface尺寸调整及空间输入映射的成本/同步仍存在，不能用白屏证明总开销最小或原抖动已解决。官方依据及具体边界见[翻译实现说明](../../research/apps/translation.md#缩放抽搐的原因与修复)。中文llms读取失败，按同版公开API和本地实际制品有界核对，未查询版本失配的全局知识图谱或修改全局环境。

Debug及现有AndroidTest编译、模块边界、样式0错误/0警告、TODO及diff检查通过；本轮未重复JVM或设备测试。最终Debug SHA-256为`6a1ad40a328e6bcf64a97b2073812e61eece2fca548c66f0437aea8d1984492d`，经项目ADB包装install -r一次成功且已安装base.apk摘要一致；保留应用数据、rootfs及Linux home。未安装测试APK、未调用instrumentation/smoke或主动开窗。实体鼠标缩放、像素量化/帧合并响应和系统侧实际开销仍待用户手动确认，抽搐保持待验证。

## 翻译纵向停鼠持续增高的边缘约束修正

2026-11-01，用户补充实际现象为上下拖动时鼠标停止后窗口仍不断增高，水平正常。此为用户真机反馈，尚无该批真实MotionEvent坐标记录；不能用先前白屏或JVM成功覆盖。仍为Swan/Android16/PICO OS6.2.0、BOM6.1.9，Debug，本轮按要求仅静态/本地检查及安装，无动态验证或主动开窗。

静态建立可复现机制：旧H_next=H0+2(y−y0)，若投递坐标包含居中顶边上移，y=y0+d+(H_n−H0)/2，则H_next=H_n+2d；物理鼠标停在仅下移2px的位置，每次窗口重定位产生的事件仍继续加4px。水平左边固定，没有相同的纵向原点反馈。该模型与现象一致，但不声称已记录证明所有PICO事件的具体变换。

修复将新宽高直接约束为事件localX/localY加按下时固定rightInset/bottomInset，移除rawY及显式两倍Y差，不读取当前root.height；不是把最新尺寸与鼠标位移反复相加。SDK CenterLeft/offsetY=0继续保持竖直居中，顶边移动自然进入后续局部样本，新边缘约束的自身反馈系数为1/2，固定鼠标时收敛。正文与工具栏卸载、单叶节点/一次drawRoundRect、准备帧门控、像素量化/每帧最多一次目标、UP最后坐标及取消/恢复渐显均保留。

本地回归实际执行：模拟物理位移2px后停住，旧规则20次事件使高度560→640，新规则32次后稳定564；另覆盖−100/−2/+50/+200px、整数像素误差≤1px及最后12次事件尺寸不变，宽度保持。窗口模块188项JVM、Debug构建、现有AndroidTest编译及模块边界通过，TODO/diff通过。现有设备用例已更新为模拟固定物理点下的局部原点变化，未运行；没有额外设备开窗、instrumentation或smoke。

最终Debug SHA-256为`d44ce955a33c9c6ee9f3384f40df6dfa74e195fbc8985f358b313daf5dd42eef`，项目ADB包装install -r一次成功，已安装base.apk摘要一致；保留数据、rootfs及Linux home，未安装测试APK、未主动启动应用。真实鼠标纵向停住、双向连续拖动及松手几何仍交用户确认，原故障保持待验证；Android Release不在本轮。公式与证据边界见[缩放机制](../../research/apps/translation.md#缩放抽搐的原因与修复)。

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

---

[前篇：翻译控件、工具与快捷键（2）](buttons-2.md) · [后篇：折角与原生窗口尺寸](geometry.md)
