# 折角与原生窗口尺寸

[窗口翻译与输入焦点](README.md)

## 翻译横向快速缩放的串行提交

2026-11-01，用户在完整UI版597ec4dc470233968db2ff305ef6dd1c238998314a186b13bd94519a425a7caa确认横向仍反复抽动，鼠标移动越快越明显；此前原生水平LEFT设置未解决该原故障。纵向公式修复和完整UI要求保持。此为用户真机反馈，未采集本批实时输入/空间合成时序；本轮按要求只静态/本地检查及安装，无动态测试或主动开窗，目标及Debug/Release边界沿用本册。

静态：宽度公式W=x_event+(W0−x0)没有读取当前W_n或重复累加当前宽度，未发现与旧两倍Y差相同的代数自反馈。原路径只限制postOnAnimation每帧发布一次目标，直到UP才等实际尺寸帧，因此上一几何尚在布局/渲染时即可覆盖下一目标；快速移动时新旧宽度差更大，这是明确的应用侧时序缺口，尚未证明它就是PICO左缘抽动根因。

改为TranslationResizeQueue单消费者/单个在途几何：每次目标写入子窗后，等待实际根宽高与硬件frame-commit才提交下一个，期间继续计算输入但只保留最新待提交目标；UP/CANCEL标记终止且拒绝晚到预览覆盖最终位置。保持固定右/底间距、原生LEFT/竖直居中/空间折角以及完整正文/工具栏持续显示；没有缩放倍率补偿、白屏或内容重建。resize没有透明视觉准备，直接观察尺寸帧，普通工具栏透明转场保留原有预热帧默认行为。帧失败清掉旧手势等待项、按实际布局恢复并消费旧触摸尾部，之后新手势可用。

按MotionEvent.eventTimeNanos拒绝比已接受样本更早的事件，等时间戳样本允许，未按上一提交时刻粗暴忽略全部移动。模块192项JVM、Debug及现有AndroidTest编译、模块边界通过；新增测试覆盖延迟首帧/快速多目标/最大在途为1/保留最新UP、晚预览拒绝、失败退役与新手势、时间戳倒序不撤销较新尺寸，纵向回归继续通过。样式0错误/0警告、TODO/diff通过。Android帧回执只证明应用缓冲提交，并非PICO空间变换或输入映射的原子事务，未据此宣称真实坐标已同步或原故障已解决。

最终Debug SHA-256为`496ed972d30e5df2d89489ffa33d1d3a15e1c74c9c7c0858a6b342aa4d21af22`，项目ADB包装install -r一次成功，已安装base.apk摘要一致；保留应用数据、rootfs及Linux home。未安装测试APK、未运行instrumentation/smoke或主动启动应用/开窗，Android Release不在本轮；快速双向横拖、左缘稳定性和响应延迟交用户手动确认。

## 翻译原生窗口尺寸统一提交

2026-11-01，用户确认串行提交版496ed972横向仍抽，要求重审SDK契约及长宽提交机制。本轮按用户要求仅静态分析、本地测试、构建和安装；没有启动应用、开窗或运行设备测试。目标设备、Debug和Release边界沿用本册；纵向已获用户确认的固定边缘公式及完整UI实时显示保持。

核对BOM6.1.9及实际foundation/platform/design制品：公开[Augment](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)只有内容自适应或匹配父轴模式，没有专用固定像素resize(width,height)。同版DialogLayout.internalOnLayout按测量调用Window.setLayout，不超过Context.resources.configuration屏幕dp换算像素时选WRAP_CONTENT，否则选精确像素；该类属于foundation6.1.9，不能误归为Compose fork1.2.5。SpatialPopup仍使用同一SpatialDialogAsPopup/DialogLayout，替换组件名不会替换提交链。resizeCurrentWindowContainer作用于主容器，不用于本附属窗；设计Subwindow强制父高也不满足自由宽高。中文llms索引本轮不可读，已以同版官方API及本地实际依赖交叉核对，不据此声称厂商已保证自绘连续resize。

旧链路为“Compose requiredSize→SDK测量及自动尺寸模式→原生窗口”；串行化入口仍不能消除尺寸由内容反推。现以TranslationWindowSizeOwner作为本子窗唯一像素宽高来源：目标先记录，再通过公开[Window.setLayout](https://developer.android.com/reference/android/view/Window#setLayout(int,%20int))提交完整宽高，Compose只按相同目标排版；本子窗Window.Callback.onWindowAttributesChanged将SDK后续WRAP_CONTENT/MATCH_PARENT或旧测量尺寸归一到目标，空间锚点/朝向/层级/焦点/材质及flags全部透传。默认父窗高度变化、配置重建及超时恢复走同一路径，相同目标不重复提交，退出精确释放并拒绝迟到请求。未修改SDK私有实现、未新建窗口、未操作源Activity的尺寸；完整UI、固定抓取间距、原生LEFT及单在途/最新目标队列保留。

这是在SDK对话窗上使用公开Android接口的应用侧适配，不是PICO新增的官方固定尺寸API。自动尺寸模式及内容反推是静态确认的机制差异，尚无真机时序证据证明其为横向抽动唯一根因；Android硬件frame-commit也不等同于PICO空间/输入映射原子事务。不得将本地通过写为原故障解决。

窗口模块195项JVM通过（0失败/错误/跳过），新增测试覆盖同步属性回调前已有目标、自动模式/旧测量归一、重复目标不提交及释放后拒绝迟到更新；Debug构建、现有AndroidTest编译、模块边界通过，样式0错误/0警告，TODO/diff检查通过。设备用例新增原生attrs宽高等于实际根尺寸的断言，仅编译未执行。

固定Debug为tmp/translation-native-size-owner-debug.apk，SHA-256为`79e5a8b935c9423ab3da85aa13e68d7146aaa753cde896c9fa83e760d90a81d3`；通过项目ADB包装install -r一次成功，已安装base.apk摘要一致。保留应用数据、rootfs及Linux home；未安装测试APK、未运行instrumentation/smoke或启动应用，Android Release不在范围。快速双向横拖、左缘稳定性、停鼠及居中交用户手动确认，未追加动态验证。

## 翻译左缘固定要求与定位证据边界

2026-11-01，用户确认原生尺寸owner版79e5a8b935c9423ab3da85aa13e68d7146aaa753cde896c9fa83e760d90a81d3仍横向抽动，要求实际左边缘严格不动。该原故障保持未解决；纵向停鼠增长已获用户确认的事实不改。本轮只有静态SDK核对及文档修正，没有修改运行代码、构建或重复安装，没有启动应用/开窗/动态测试，原Debug安装保持，Release不在范围。

纠正此前推断：foundation6.1.9 DialogWrapper构造的Gravity.CENTER随后会被AugmentDefaults.AugmentWindowParamsModifier覆盖为START|TOP（8388659）；不能只看构造器就认定Augment由Android水平居中造成左缘移动。因此之前原生LEFT修订不具有已证明的根因依据，用户也已证明该修改未解决问题。

当前公开Augment契约将alignment归一化点对齐到源窗anchor；产品实参anchor=(1,.5,0)、alignment=(0,.5)、offset.x=0及rotation pivot.x=0均未随宽度变化，PICO分支二维position provider恒为0。应用声明的左边约束固定，并不证明空间渲染的实际左缘稳定；现有本地公式、attrs和Android硬件frame-commit不能替代该空间证据。公开API核对尚未找到保证实际左边界并原子提交size/pose的事务，不能承诺应用侧已完全控制每个空间帧，也不能据此断言故障属于SDK。

停止线：不继续无依据地叠加X补偿、改倍率或重复部署相同机制。后续需要同一次用户真实横拖中的内容左缘、原生窗口几何和空间位置证据，以确定是内容在窗内移动、原生帧不一致还是空间姿态移动；当前静态证据不能区分这三者。用户禁止Agent动态验证的边界继续有效，不为此自行开窗或录制。

## 翻译瞬间越界的目标布局与绘制门控

2026-11-01，用户补充左右拖动时整个内容及subwindow会瞬间越过左侧约束、向两侧跳动后恢复，产生闪烁抽动。此为用户真实操作反馈；既有原生尺寸owner版79e5a8b9未解决原故障，不能继承本地成功作为空间稳定证据。本轮仍仅静态/本地验证、Debug构建及保留数据安装；不启动应用、开窗、录制或运行动态测试，设备和Release边界沿用本册。

静态确认：旧实现在发布Compose目标前先调用Window.setLayout，且LaunchedEffect也立即写入原生目标，允许原生几何先变、内容下一次排版才跟上的错配阶段。官方[Compose尺寸说明](https://developer.android.com/develop/ui/compose/modifiers#size)还明确requiredSize可违反父约束，框架默认将不服从约束的子节点居中；原根只有requiredSize，没有明确的溢出左对齐。这两处均是代码/接口契约可确认的缺口，与用户描述一致，但尚未证明它们是PICO空间抽动的唯一原因。

改为先准备目标布局，再提交原生尺寸：TranslationWindowSizeOwner.prepare只记录待布局目标，期间SDK属性回调继续归一为已提交尺寸；Compose外层wrapContentSize(AbsoluteAlignment.TopLeft,unbounded=true)后requiredSize，固定物理左上排版而不随父约束临时居中。onGloballyPositioned直接记录完整正文的实际像素宽高及positionInWindow；本子窗公开[OnPreDrawListener](https://developer.android.com/reference/android/view/ViewTreeObserver.OnPreDrawListener)只在记录等于目标且左上原点=(0,0)时调用Window.setLayout提交宽高，并取消本次绘制等待下一次原生布局。下一次正文、原生根与目标尺寸全部相同且原点为0才允许绘制；错配帧不提交，上一完整内容缓冲继续保留。完整UI/编辑器/图片/卡片/按键/角标/工具栏仍常驻，手势公式、左折角及源窗竖直居中不变，没有白屏、透明隐藏、偏移倍率补偿或新的输入窗口。

初始化与超时恢复可立即重置已提交尺寸并清除待布局目标，关闭/原生detach精确移除OnPreDraw、清空记录和拒绝旧请求。手动及默认父窗尺寸变化均经prepare，同一时刻仍只有一个在途尺寸；只有实际目标硬件帧完成才处理最新待提交目标。Android取消绘制及帧回执的公开契约不等于PICO空间姿态/输入映射与缓冲的原子事务，不能据此保证真实光学左缘已完全不动。

窗口模块199项JVM通过（0失败/错误/跳过），新增测试覆盖新内容/旧原生根及旧内容/新原生根拒绘、目标布局就绪前不改原生几何、正文左右越界及顶部偏移拒绝、快速大小交错、取消/恢复/退役与待布局目标替换；Debug构建、现有AndroidTest编译及模块边界通过。设备用例追加正文零原点、正文与原生宽高一致断言，仅编译未执行；样式0错误/0警告、TODO/diff通过。实际拖动中瞬间越界、左缘稳定性及响应延迟交用户手动确认，原故障保持待验证。

固定Debug为tmp/translation-layout-first-debug.apk，SHA-256为`7b1e6f079a77387e87d4ed55006b85374b0cb7df2f3b3c3085275b667fd705bd`；项目ADB包装install -r一次返回Success，保留应用数据、rootfs及Linux home。安装后的只读摘要核对脚本先因包装器shell返回字符串的处理错误中止；修正后ADB已离线，已安装base.apk摘要尚未核对，没有重复安装或尝试重启/修复设备连接。未安装测试APK、未运行instrumentation/smoke或启动应用，Android Release不在本轮；最终运行及空间效果未验证。

## 翻译恢复官方Adaptive内容尺寸路径

2026-11-01，用户确认绘制门控版7b1e6f07无改善，且瞬间超宽时内容有横向拉伸；明确拒绝固定底层大画布，要求保持真实原生窗口随拖动变化，并要求使用官方Adaptive。当前SDK BOM6.1.9及设备基线不变，本轮只静态/本地验证、Debug构建和安装，不运行动态测试、启动应用或主动开窗，Release不在范围。

按同版官方[Augment契约及内容尺寸示例](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.window/-augment.html)实施单一内容驱动：WindowSizeBehaviors.Adaptive下，根Box通过Modifier.size(panelSize.width.dp,panelSize.height.dp)声明状态宽高，Compose在SDK约束内测量，SDK负责原生窗口宽高与空间摆放。应用删除Window.setLayout、LayoutParams宽高回写拦截、TranslationWindowSizeOwner、OnPreDraw取消绘制和自定义原生gravity覆盖，也不再使用requiredSize强制溢出或wrapContentSize无界测量；SDK允许的WRAP_CONTENT/精确测量值均原样保留。默认父窗高度、配置恢复、拖动和超时恢复都只改变内容状态，不创建固定透明画布或单独输入窗。

保留固定右/底抓取间距公式、像素量化/事件时间去重、每帧最新目标以及串行内容更新；队列只更新Compose状态并观察实际宽高/硬件帧，不接管或阻断SDK布局和绘制。空间anchor=(1,.5,0)、CenterLeft、offset=0及左折入20°保持；完整正文/编辑器/图片/按键/角标与工具栏常驻，按实际尺寸重排和跟随。Window.Callback仅消费从主体右下角开始的完整触摸流，关闭禁触摸逻辑保留，不写原生几何。

本地窗口模块191项JVM通过（0失败/错误/跳过），删除8项仅针对已移除owner/原生gravity覆盖的测试；有效纵向/横向公式、事件排序及队列测试继续通过。Debug构建、现有AndroidTest编译、模块边界、样式0错误/0警告、TODO与diff检查通过；设备用例改为接受SDK原有START|TOP和Adaptive的WRAP_CONTENT/精确宽高，只编译未执行。静态检索确认翻译代码无Window.setLayout、宽高属性拦截、setGravity或OnPreDraw阻断。早期Adaptive使用经历不等于当前有效公式下纯官方路径已通过真机验收，当前横向抽动/瞬时拉伸及头显观感仍待用户手动确认。

固定Debug为tmp/translation-sdk-adaptive-debug.apk，SHA-256为`f1ed35e36e74bcef8f5d3ad33cb413dbc683a1e39d3f4ee7dea1a594e9b97af8`；通过项目ADB包装install -r一次返回Success，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行instrumentation/smoke或启动应用/开窗，Android Release不在本轮；运行及空间稳定性未验证，交用户手动确认。

## 官方Adaptive缩放期纯色与真实UI卸载

2026-11-01，用户确认缓慢拖动仍会明显左缘抽动，明确停止尺寸限速任务（该任务尚未加入代码），要求缩放期卸载所有内容UI、改为随真实尺寸变化的纯色面板，最终尺寸确定后才恢复；同时要求分析横纵差异。本轮仅静态/本地验证、Debug构建及安装，无动态测试或主动启动应用/开窗，目标设备/SDK与Release边界沿用本册。

TranslationPanel在resizePreview存在时不组合整个TranslationPanelBody，因此原生EditText、顶部关闭/分离、图片预览、服务卡片、滚动、角落缩放标记及其AndroidView/hover全部退役；只有一个Spacer叶节点，Modifier.size声明当前宽高、一次drawRoundRect绘制白色10dp圆角。没有覆盖白层、保留正文alpha=0或drawWithContent跳过绘制；底层Augment/Window.Callback及最少尺寸状态仍保留，以继续接收已捕获触摸并让真实原生窗口经官方Adaptive缩放。首次目标尺寸写入前等待空组合的SideEffect及原尺寸纯色硬件帧；准备超时如实恢复并消费手势尾部，不抛出未处理异常或强行继续。

WindowSideControls在resizing期间直接退出，整个工具栏Augment、NativeWindowSidePanel及原生hover/按钮从组合销毁；TranslationPanelLifecycle仍记录实际宽度，但缩放和恢复期不逐次发布宽度，避免隐藏工具栏触发源窗重组。UP/CANCEL最终尺寸纯色硬件帧提交后才清除预览、重建正文，白色底继续保留，等待重建内容首帧后240ms渐显；完成后解除缩放标志、一次发布最终实际宽度并重建工具栏。编辑器会重新创建，文字/图片/结果由原ViewModel保留，滚动与选区对象位于条件分支之外，旧光标/IME/朗读随UI释放，重建不再次主动聚焦。关闭/销毁仍清理缩放/恢复与真实占位，不回退手动原生setLayout/宽高拦截、额外输入窗或固定大透明画布。

横纵差异：当前竖向固定源窗中点，顶部/底部各随高度变化一半；横向固定左侧中点，只有右边扩展。绕左边折入20°时，宽W的几何中心相对左锚点为(Wcos20°/2,0,Wsin20°/2)，故改宽同时改变中心X及Z，而改高保持中心不动。若中心采用W_new、画面范围采用W_old，可推得瞬时左缘误差ΔX=(W_new−W_old)cos20°/2、ΔZ=(W_new−W_old)sin20°/2。这是与用户“竖向稳定、横向左缘瞬时越界且UI拉伸”相符的几何推断，尚无真实空间帧证据证明SDK实际混用尺寸，不标为已定位根因；应用固定的anchor/alignment/rotation pivot不变，不加入宽度相关X补偿。

窗口模块191项JVM通过（0失败/错误/跳过），生命周期测试改为验证缩放冻结对外宽度、结束发布最终实际值，既有手势公式/事件排序/单在途队列继续通过；Debug构建、AndroidTest编译、模块边界、TODO/diff及样式0错误/0警告通过。设备用例改为断言缩放期旧编辑器detach、无输入/顶部控件/角标AndroidView及无SidePanelHandle，最终帧后恢复新编辑器并保留文字，仍同一原生子窗；仅编译未执行。实际UI树/原生工具栏detach时序、纯色跟手尺寸、恢复渐显及横向左缘效果交用户手动确认，本轮不采集动态证据，原故障未标解决。

固定Debug为tmp/translation-sdk-empty-resize-debug.apk，SHA-256为`9df427e7fe84bdf39396a010ce4c20addf0424717805a9f96947dbeb89a0565d`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行instrumentation/smoke或启动应用/开窗，Android Release不在本轮；真实UI卸载和空间效果未动态验证，交用户手动确认。

## 翻译0度平面对照

用户最终反馈：0°平面同样存在左缘跳动，该对照已结束；按用户要求恢复20°、保留拖拽纯色，不再安排此类测试，恢复记录见下节。

2026-11-01，用户确认9df427e7纯色真实卸载版的左缘仍跳，要求去掉当前20°折角并由用户再次测试。本轮对照问题仅为“去除旋转及折后景深变化是否影响左缘跳动”；预算一次主Debug安装，不启动应用、开窗或动态测试，用户比较后结束本轮对照；Release不在范围，不据此修改产品长期验收结论。

模块build.gradle.kts添加Debug专属TRANSLATION_FOLD_DEGREES=0，默认角度配置20仍独立保留；共享translationFoldDegrees读取该生成常量。0°主Augment显式传rotation3D=null，侧边工具栏的folded=false、rotation3D=null、X=主体实际宽度+8dp、Y=0/Z=0，避免主面板平面但工具栏仍使用20°投影或景深。生成的Debug BuildConfig静态核对为0f；未改SDK BOM6.1.9、Adaptive内容尺寸、左侧中点锚定/垂直居中、有效手势公式、纯色单叶/真实UI与工具栏卸载、最终帧恢复渐显及宽高边界。

窗口模块191项JVM通过（0失败/错误/跳过），既有侧栏测试覆盖0°时右缘X=W+8/Z=0/无旋转标记，同时保留20°配置的已有数值断言；Debug构建、AndroidTest编译、模块边界、样式0错误/0警告及TODO/diff检查通过。设备测试中的角度预期改读当前配置，只编译未执行；普通纯色拖动及左缘空间效果由用户手动确认，未标原问题解决。

固定Debug为tmp/translation-flat-panel-debug.apk，SHA-256为`21ba106a2b9cabc6e5859955fbeec1ed24ede1ec4175bb277743b90b9851cd36`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行instrumentation/smoke或启动应用/开窗，Android Release不在本轮；0°实际画面及左缘稳定性待用户手动确认。

## 平面对照结束与恢复20度折角

2026-11-01，用户确认0°平面对照21ba106a仍有同样的左缘跳动，要求不再安排此类测试、恢复20°折角，拖拽变白继续保留。该反馈支持折角不是故障出现的必要条件，不能再将20°旋转当作已证根因；原横向跳动仍未解决，不改变已确认的纵向公式结果。

已清理模块build.gradle.kts的临时Debug角度配置及相关0°分支/预期，translationFoldDegrees恢复20f；主Augment恢复Rotation3D(20f,-Y,Left)，侧栏恢复相同朝向及(W+8)cos20°/(W+8)sin20°右缘偏移。拖动期真实卸载正文/输入框/控件/角标/hover及工具栏Augment、单叶纯色随真实尺寸变化、最终纯色尺寸帧后重建渐显/恢复工具栏、官方Adaptive及有效手势公式均保留。

本轮只执行Debug构建、模块边界及TODO/diff静态检查，全部通过；没有新增或运行对照、单元测试、Android instrumentation/smoke、应用启动或开窗。只安装主Debug并保留应用数据，Release不在本轮，不要求用户再做角度对照。

固定Debug为tmp/translation-fold-restored-debug.apk，SHA-256为`d61d2c482e1c1d49dfff61cc8e395d35eac6e1e51d9db8cc6ae6c2340f40ed64`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs及Linux home。已删除临时0°对照APK，保留其摘要与安装日志；未安装测试APK、未运行动态验证或启动应用。

## 翻译最大宽度减半与全项目待上传改动整理

2026-11-01，按用户要求将翻译可拖动最大宽度从900dp减为450dp。TranslationResizeSession、TranslationViewModel.resize和独立窗口的SDK windowConstraints共用translationMaxWidthDp=450f；默认320dp、最小300dp及高度240～1200dp保持，图片预览900像素采样上限不属于窗口宽度限制。20°折角、官方Adaptive、拖动期纯色真实卸载及最终帧恢复保持；原左缘跳动仍未解决，不因宽度限制标已通过。

用户同时要求整理并推送整个项目所有尚未上传代码，范围覆盖其他会话及未推送提交。核对时主分支与origin/master无领先/落后提交，主仓库共有162个待整理文件；upstream/libandroid-shmem工作树与已跟踪的0001补丁逐字节一致，沿用仓库补丁流程，不向上游子模块另建提交。新增内容已检查无私钥、API Key字面值、本机绝对路径或带凭据URL；不纳入缓存、下载、APK、用户数据或本机配置。

全项目整理的当前内容包括：翻译面板/独立会话/本窗快捷键、语言与Key设置、剪贴板图片本地OCR和输入失焦；文件管理统一菜单/对话框/多选/路径编辑/链接处理及GIO默认关联缓存；Host凭据加密封存、共享GNOME密钥环自动解锁及保留旧保险箱迁移；默认终端关联、共享ANGLE Vulkan启动；Wayland最小化经JNI转接Android任务及诊断脱敏；Tabby候选修订6/1.0.57清单与许可记录。Tabby签名发布仍受原OpenPGP密钥缺失限制，提交代码不表示已发布制品或完成应用审核。

626项JVM测试、126项Rust主机测试通过；Rust按仓库构建入口排除Android平台专属crate，有1项既有忽略项。Rust格式、13项厂商命令测试、4项初始化脚本测试、Debug构建、App及runtime-supervisor设备测试代码编译、模块边界、TODO/diff检查通过。没有运行设备测试、smoke、角度对照或启动应用/开窗，Release不在本轮；交付仅主Debug安装及代码整理，已有各模块设备证据不扩大为本轮动态通过。

固定Debug为tmp/translation-width-450-debug.apk，SHA-256为`09162584bf56f439d74827c8cdf83ca90e6a27299a1a2fb8b84da898da1d7b33`；项目ADB包装install -r一次成功，已安装base.apk摘要一致，保留应用数据、rootfs与Linux home。未安装测试APK、未运行动态验证或启动应用；最大450dp的头显体验未在本轮取证，原横向故障不标解决。

---

[前篇：翻译缩放与图片识别](zoom.md) · [后篇：沉浸翻译、焦点与分离](immersive.md)
