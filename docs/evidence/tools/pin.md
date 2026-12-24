# 沉浸空间截图与焦点恢复

[文件、剪贴板与截图](README.md)

## Full截图与独立贴图静态交付

2026-11-18，P6-021，用户要求Full支持F1截图和悬浮。静态确认此前Full未接WindowScreenshot，只有HOST_IMAGE简单呈现，Shared已有完整截图业务；本轮未启动应用、自行复现、注入输入或运行任何单元/设备测试，用户要求是需求依据，不是Full通过证据。目标设备本轮仅执行保留数据Debug安装，未读取固件build；SDK BOM仍6.1.9，Release不在范围。

按[有效设计](../../design/desktop/shell/presentation.md#full-screenshot)与[Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md)接入FullWindowScreenshot：Linux直接从原Surface按已提交viewport复制到截图自有位图，Host从原GPU输出复制；原WindowScreenshot负责吸附、拖框、标注、文字、复制、保存与F3导出。模态编辑附件及工具栏/气泡用原ModelPanel、局部坐标和真实源尺寸，截图时释放原输入并持有驻留保护，焦点切换保稿/取消和源尺寸变化沿原语义；保存模型按WindowId分开，退役不释放仍存活的翻译业务。物理键、附件与Full内置键盘经统一入口，按下/抬起和Back继续原去重。贴图仍经HOST_IMAGE/原缓存所有权，源关闭不影响独立窗口；增加Full Ctrl+C/S、Esc及25%～100%滚轮/双指缩放，共用原导出事务和保存组件。

检查结果：`:app:assembleDebug :spatial-window-host:compileDebugUnitTestKotlin checkModuleBoundaries --console=plain`317任务通过，只有编译规格源码，未执行测试；定向样式（含原PicoTheme根、截图端点、Host图片和通知）0错误/0警告，放置源码扫描0违规，244项TODO及git diff --check通过。原通知深色配色保持并标明继承，不修改主题或系统玻璃。既有截图开关、录入隔离、源帧/交互、PNG大小/像素、贴图数量/累计像素及文件检查保留，没有新增业务拒绝条件。最终APK为100034222字节，SHA-256为7b2a1e6fe055a2521243deb478775b2daad56fba9916dae70830c77896e4a3e5；`./scripts/install-linux.sh --configuration Debug --no-launch`返回INSTALL OK，未清数据、未启动。构建/安装不能证明实际画面、输入、卡顿或光学结果。

资料：2026-11-17官方[中文llms](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/llms.txt)经直接HTTPS读取，分组已为6.2；接口仍核对项目[6.1.9 SpatialView/AttachmentPanel](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html)及[Android PixelCopy](https://developer.android.com/reference/android/view/PixelCopy)。项目无.pico-env.json，未查询未对齐知识图谱。CLI通用doctor未识别项目脚本使用的全局工具链并报告PICO_HOME/SDK配置问题，不以其顶层失败覆盖实际Debug构建及项目ADB安装成功；未安装或更新工具。

待用户手测：Full Linux/文件管理器/播放器聚焦F1，吸附/拖框、尺寸提示、工具栏/气泡位置及标注文字；Ctrl+C/双击复制、Ctrl+S保存和取消保稿；编辑中F3及剪贴板图片/文字贴图，Shift+F3只关贴图；贴图Ctrl+C/S、Esc、25%～100%缩放、关闭源窗后保持；切窗、源缩放、Back不误关窗，重新截图及Shared原行为。常规呈现仍GPU主路径，显式截图读回不是整个Stage/头显光学合成证据。P6-021保持进行中，不提升设备Gate或发布验收。

## Full贴图默认置顶与复制提示修订

2026-11-18，P6-021，用户要求F3新建贴图默认置顶，并报告“图片已复制”提示特别大、位置不对；这是用户观察，本轮未主动复现。静态确认贴图创建未写窗口置顶选项，Full截图结束后的提示固定0.4米宽并通过BOTTOM锚点放到源窗外，测量文字被整体放大。

处理：共用贴图入口在注册WindowId后、打开呈现前写原窗口元数据pinned=true，覆盖截图导出与剪贴板F3，手动取消后恢复/模式切换仍保留用户选择；Full提示改按源窗实际内容密度及自然像素大小，使用现有窗内底边16dp居中定位，不改1800ms寿命。置顶层序、距离例外、family羽化/命中均沿原公共规则，未变更任何校验。有效设计及验证边界见[Plan补充](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#复制提示尺寸与位置修订)。

交付状态：Debug组装及模块边界315任务通过，定向样式0错误/0警告、放置源码0违规、244项TODO及差异静态通过，已保留数据--no-launch仅安装。APK为100035982字节，SHA-256为26a487f3f3add2e6a49ab4e22be76c904d27c419544d33530b403a493b7ca038。运行未验证；没有本轮Agent测试授权，未运行单测、启动应用/Guest、注入输入或截图。待用户复验：F3贴图初始置顶、切普通窗仍遵守置顶规则、取消置顶后恢复/重进Full保持；截图复制及贴图Ctrl+C提示自然大小、源窗内底部居中且按时消失。Release不在范围，P6-021保持进行中。

## Full截图贴图源窗右侧初始位置静态交付

2026-11-18，P6-021，用户要求截图后点“悬浮”的图片位于源应用右边，避免与主窗重叠。此前共用贴图创建没有来源位置，Full使用普通新窗头前默认位置；本轮没有主动复现或运行测试。按[有效设计](../../design/desktop/shell/presentation.md#full-screenshot)及[Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#截图导出贴图初始放到源窗右侧)，截图编辑PIN导出传稳定source WindowId，Full呈现端点读取源窗实际geometry、内容栅格/物理比例及完整ShellPose，按源/目标半宽和32dp间距组合局部右侧位置，竖直中心、朝向、所在平面及scale沿源窗，保存Stage reference。新窗记忆在首次创建前写入，继续由原调度器呈现；不建立跟随/附件关系，贴图保持独立与默认置顶，后续可自由移动，剪贴板F3无截图来源及Shared系统初始放置保持。PNG、路径、尺寸、贴图数量、窗口/元数据及位姿原校验保持，没有新增拒绝条件。

Debug组装、窗口规格源码编译及模块边界317任务通过，244项TODO和差异静态通过；放置源码0违规，两项既有源码完整性提示分别来自ModelWindow的容器import和首页固定眼高路径，未以其改变既有实现。APK为100039702字节，SHA-256为b1eb1bc4d04bea4ab9bf8440794d53751dec4931d0ca591c3c95f96d840bfc64，已保留数据--no-launch仅安装；未运行单测、启动应用/Guest、注入输入或截图，未读取目标固件build，Release不在范围。

待用户手测：普通及已旋转/缩放源窗的F1→选区→悬浮，宽图/小图均从首帧位于源窗右侧且留间距；源窗在管理容器中时新贴图仍独立出现；贴图默认置顶、可独立移动，源窗后续移动/关闭不带动或关闭图片；无编辑剪贴板F3维持原位置。源窗与目标在相同局部平面且几何边缘不重叠是实现目标，不代替真实头显首帧/光学证据，P6-021仍进行中。

## Full右侧截图贴图普通新窗朝向修订

2026-11-18，P6-021，用户确认右侧位置正确，并明确纠正贴图不应与源应用同朝向，应按普通新窗口朝向创建且保留间距。上轮ShellPose组合同时继承源旋转属于实现理解偏差；用户确认仅覆盖位置，不据此提升截图完整交互验收。

本轮保留已确认的源窗局部右侧中心位置、32dp边缘间距及显示比例，仅将新图初始旋转改为对实际贴图中心调用原scene.spatialFacing；其与普通placeAt共用ModelSpatialDrag.facing，包含原俯仰/roll权重及观察者方向，不复制源旋转、不改成纯yaw、不持续跟随头部。首帧前位置记忆、默认置顶及独立移动/寿命保持；未更改任何校验，详见[Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#右侧贴图朝向改用普通新窗规则)。

验证状态：Debug组装及模块边界315任务、放置源码0违规、244项TODO和差异静态通过；已保留数据--no-launch仅安装成功，APK为100040230字节，SHA-256为84496651ceefcafb46fee5a06dc87f95c1d08ee68760e0f90fc08f405c6bc5d2。没有本轮Agent测试授权，未运行单测、启动应用/Guest、注入输入或截图。用户手测：从已旋转源窗截图悬浮，仍在原右侧且留间距，朝向按普通新窗规则面向当前观察者，不随源旋转；创建后转头不持续追随、手动移动与默认置顶保持。实际新朝向待用户复验，Release不在范围。

## Full截图框选后本体选中修订

2026-11-18用户补充：截图画框完成并显示操作栏时也存在本体无法点击选中，不仅是保存图片窗口。此为用户故障事实，上一轮只隔离模态正文操作并保留本体选中，未明确截图主面接管本体输入，不能声称已经覆盖该故障。

源码显示主截图面和操作栏都作为ModelPanel附件呈现，截图面还注册独立碰撞，而源窗正文保留自己的命中及模态曝光。这形成原正文命中与编辑正文命中两条路径；本轮没有设备射线/命中日志，未证明现场具体是哪一个命中端点失效。按[有效截图设计](../../design/desktop/shell/presentation.md#full-screenshot)与[修订Plan](../../plans/desktop/FULL-MODAL-OWNER-FOCUS-PLAN.md#截图画框后操作栏出现时的本体选中)，改为截图主面声明replacesBodyInput，复用所属窗口原正文碰撞，解析当前同owner且未退役的编辑目标，真实画面提交且可见后沿原鼠标/空间运输送达编辑器。主面只保留原GPU绘制，不重复注册正文碰撞；操作栏保持实际局部命中，窗口选中和原框选/标注交互在同次操作内继续。没有跨窗口改派、全场透明输入面或新捕获驱动；保存窗打开仍走公共blocked及仅选中手势，取消截图/退役即撤去替代，原Guest/Host正文恢复。

补充注册表规格源码覆盖：操作栏出现不替换截图正文owner，深层保存窗仍阻挡编辑动作但不改变正文归属，其它窗口不借用该编辑器，退役后没有旧目标。最终Debug/窗口规格源码编译及模块边界317任务通过；未执行单测、未启动应用或运行设备测试。已通过install-linux.sh --configuration Debug --no-launch保留数据仅安装成功，Android Release不在本轮范围。BOM保持6.1.9，本轮只调整项目输入归属，无新增SDK接口或依赖，复用本会话已核对的官方交互资料边界。

待用户手测：Full按F1画框、松开显示操作栏，切到其它窗后点击截图画面，应立即选中所属窗并保持编辑稿，不必点击操作栏；原拖动选框、画笔/文字、双击复制与工具按钮保持。打开保存窗口后点击截图画面只能选中，不能移动选框/新增标注；取消保存后编辑恢复，退出截图后原应用正文恢复，不泄漏Guest按键或指针。不把编译/安装结果记为原故障解决或设备Gate通过。

## Full空白点击后F3与截图稿全局路由修订

2026-11-18，P6-021，用户明确实测剪贴板有图片时，鼠标最后点击空白/无选中窗口则F3不能出贴图；同时报告F1框图后F3不能迅速响应，并推断没有消费窗口。用户操作与结果是故障事实，Agent未复现或运行测试；静态发现原focusHardwareKeyboard仅在已选中Linux窗时保留原生接收焦点，以及局部截图导出只查询focused窗口，两者能够解释相关断路，但尚未证明为现场唯一原因。

按[设计](../../design/desktop/shell/presentation.md#full-screenshot)及[Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#full无选中窗口的全局贴图快捷键)修复：原Stage非编辑键盘接收View独立于业务选择，空白/非编辑表面Up/Cancel、窗口焦点恢复、可见状态及截图编辑交接同步一次焦点；真实Host编辑会话、确实持有原生窗口焦点的文本编辑和快捷键录入保留原接收者。全局贴图/关闭全部先经原ScreenshotShortcutKeys处理，优先当前选中源截图稿，否则最近实际编辑/点击的存活稿，均不存在再用剪贴板；仅记录稳定WindowId而不复制图像，取消/销毁后的稿不再被导出，源退役清目标。原窗口截图、普通字符、Back、配置开关/精确修饰键/连发与按下抬起所有权保持，顺带去除重复执行的同一截图失焦清理，不改变其取消/保稿语义。没有新增业务拒绝校验或系统权限，没有全局输入钩子、第二接收窗口或轮询。

Android官方[View.requestFocus](https://developer.android.com/reference/android/view/View#requestFocus())说明它申请View焦点；[hasWindowFocus/onWindowFocusChanged](https://developer.android.com/reference/android/view/View#hasWindowFocus())区分窗口和View焦点。这里全局是SpatialStudio当前Full前台工作区的快捷键，沿原Android/PICO分发，不声称读取其它应用后台键盘或已证明空白点击后系统实际投递。BOM仍6.1.9，未引入新Spatial接口或升级。

静态/交付：Debug组装、窗口规格源码编译和模块边界317任务通过，定向样式0错误/0警告、244项TODO及差异静态通过；最终Debug已保留数据--no-launch仅安装成功；APK为99776055字节，SHA-256为1e1044acc106a4a998e1e4b12ec4a53ee392e2266a7481a1430307fc90f42cc9。指针终态后只投递一次主线程焦点同步，让真实编辑会话先建立；没有定时抢焦点。未运行单测、启动/重启应用、Guest、注入输入、截图或运行设备验证，Release不在范围。待用户复验：剪贴板图片/文字→点击空白→F3，无须先选中窗口；F1画框→立即F3及画框后点击空白→F3，导出最近选区而非旧剪贴板；切另一个窗口后仍可导出未取消的最近稿，多个稿时当前选中稿优先；取消/关源后F3退回剪贴板；Shift+F3、长按/重复、配置绑定及快捷键录入保持，真实Host和截图文字输入不被夺焦点。原故障保持待验证，不提升P6-021或运行Gate。

## Full关闭截图后恢复源窗焦点

2026-11-18 用户报告 Full 按 F1 打开截图并关闭后，再按 F1 不响应，观察到焦点没有回到源窗。静态确认关闭截图只清理编辑状态，模态会等 Compose 退役，业务焦点与键盘接收端没有显式交接。设备原生事件先后仍待用户复验。

关闭时按本次截图呈现同步退役其模态附件及子附件，清理最近截图稿指向。仍可交互且未被别窗取得焦点的源窗口由现有激活和键盘接收路径接回。普通取消及复制或保存成功走交接，成功贴图维持新窗焦点。连续打开使用原附件实例重新登记，避免旧退场和子附件继续阻挡 F1。Android View 与窗口焦点各有真实回调，项目仍使用 6.1.9 的原附件接口。参见[实施 Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#关闭截图后恢复源窗焦点)、[Android View 窗口焦点](https://developer.android.com/reference/android/view/View#onWindowFocusChanged(boolean))及[PICO SpatialView 6.1.9](https://developer.picoxr.com/spatial-api/6.1.9/spatialui/foundation/com.pico.spatial.ui.foundation.content/-spatial-view.html)。

Debug 构建、窗口规格源码编译、模块边界、定向样式与 TODO 静态检查通过，已保留数据仅安装。新增规格覆盖同一附件立即重新登记与旧子模态退役。应用未启动，未执行 JVM 或真机测试。关闭截图后立即再按 F1 和切窗时的焦点交接待用户复验，P6-021 仍进行中。

## Full框选后F3与贴图接缝修订

2026-11-18 用户复验报告 Full 中 F1 拖框松手后直接按 F3 无响应，再点一次窗口才可以贴图。生成的贴图明显比主窗靠后，邻边不齐。该反馈确认前一版工作区焦点调整未覆盖此操作。没有 Agent 现场复现或原生事件追踪。

静态确认截图附件有自己的 Android View 树。截图根消费指针流，框选确认时旧代码只申请 Stage 根 View 焦点，从截图附件收到的键盘包仍依赖其焦点和 Compose 预览。这版让截图根在所属原生窗有焦点时接收键盘，窗口获焦和截图编辑交接沿现有工作区分发，保留文字子 View 的焦点及按压去重。普通窗朝向与中心原先分别求解，源窗横轴不等于贴图横轴时内侧边缘会偏离源窗平面。这版从源窗右边缘中点沿源窗横轴留出 32dp，按贴图实际半宽及旋转横轴反推中心，普通新窗朝向在候选中心上有限次求解，沿现有初始位姿路径提交。两窗倾角不同时以相邻边缘中点为对齐基准。参见[实施 Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#框选后直接按-f3-与贴图接缝对齐)、[Android ViewGroup 按键分发](https://developer.android.com/reference/android/view/ViewGroup#dispatchKeyEvent(android.view.KeyEvent))与[PICO 6.1.9 向量旋转](https://developer.picoxr.com/spatial-api/6.1.9/spatialfoundation/foundation/com.pico.spatial.core.math/-quat/rotate-vector.html)。

Debug 构建、窗口规格源码编译与模块边界 317 任务通过，定向样式零错误零警告，放置源码零违规，244 项 TODO 和差异静态通过。已保留数据仅安装，应用未启动，JVM 及真机行为待手动复验。覆盖 F1 拖框后不再点击直接 F3，普通及已旋转主窗的贴图邻边，截图文字焦点及关闭后再按 F1。

## Shared 与 Full 贴图等比放大及固定分辨率

2026-11-18，用户在 Shared 和 Full 都观察到贴图外框拉宽或拉高后出现大片留白。静态确认两路旧呈现均独立调整外框宽高，图片以原比例居中，源 PNG 本身不随布局改变。Shared 以前重新布局原位图，Full 松手后按尺寸提交新的 Host 栅格，后者增加栅格像素时仍只从同一张原图采样。

按[有效设计](../../design/desktop/shell/presentation.md#window-aspect-and-render-resolution)及[实施 Plan](../../plans/navigation/FULL-SCREENSHOT-PLAN.md#两种空间的贴图等比放大与固定分辨率)，两路独立贴图创建时注册正文比例与固定渲染像素。Shared 内容所有者调整尺寸后恢复 SDK 原生等比限制，透明边框按同比例计算，ImageView 固定为原图像素布局，整体变换到新视口。Full 拖角、无界及自由穹幕预览、布局和最终呈现共同约束比例，固定栅格像素沿真实 GPU 帧事务提交，并按新物理尺寸显示。分辨率跟随窗口的 Full Host 内容继续按实际目标重新绘制。现有贴图准入及 PNG 检查保持。

项目 BOM 为 6.1.9。中文资料索引分组为 6.2，已分别核对[中文窗口调整指南](https://developer-cn.picoxr.com/llmstxt/document/spatial/zh/spatial-sdk_空间容器_管理-windowcontainer_调整-windowcontainer-的尺寸与材质背景.md)、[6.1.9 原生等比限制](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.resize/-container-resize-restriction/index.html)及[6.1.9 运行时限制更新](https://developer-cn.picoxr.com/spatial-api/6.1.9/spatialui/platform/com.pico.spatial.ui.platform.containers/-window-container-params-updater/index.html)。项目没有对应的知识选择器，未查询未对齐的知识库。

Debug 打包、模块边界及窗口规格源码编译通过，共 317 项任务。差异与 TODO 静态通过，已保留数据仅安装。未启动应用或执行测试。待用户启动后分别用宽图与高图复验两种空间的外框拖动、图片居中和放大观感，核对极窄图的平台尺寸边界、内容缩放与普通窗口原行为。

---

[前篇：原窗截图、标注与贴图（3）](screenshot-3.md)
